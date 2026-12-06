package com.kokuhaku.client;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.game.Schedule;
import com.kokuhaku.mixin.GlBlendStateAccessor;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.Framebuffer;
import net.minecraft.client.gl.GlBlendState;
import net.minecraft.client.gl.JsonEffectShaderProgram;
import net.minecraft.client.gl.PostEffectPass;
import net.minecraft.client.gl.SimpleFramebuffer;
import net.minecraft.util.Util;
import net.minecraft.util.math.MathHelper;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL30;

/**
 * The game's own look, laid over the world after it's drawn and before the HUD, so
 * menus and text stay exactly as they were. It works under Sodium without a shader pack.
 *
 * Four small passes: the bright parts are pulled out at half size and blurred twice
 * for the glow, then one pass does haze, glow, film shoulder, colour, vignette and grain.
 * About seven full-screen reads a frame in all, which costs a fraction of a millisecond.
 */
public final class FilmLook {
    /** How fast snow comes and goes in the grade, a share a frame. */
    private static final float SNOW_EASE = 0.02f;
    /** How many frames between asking Iris whether a shader pack's taken over. */
    private static final int IRIS_EVERY = 60;
    private static final boolean IRIS = FabricLoader.getInstance().isModLoaded("iris");

    private static Framebuffer depth, glowA, glowB, out;
    private static PostEffectPass down, blurAcross, blurUp, grade;
    /** Set when the shaders wouldn't load, so it doesn't try again every frame until the next reload. */
    private static boolean broken = false, packRunning = false;
    private static int irisIn = 0;
    private static float snow = 0f;

    private FilmLook() {
    }

    /** Whether there's a world to lay the look over this frame. The menu's backdrop keeps its own. */
    private static boolean wanted(MinecraftClient client) {
        if (GameSettings.visuals == GameSettings.Visuals.OFF || broken || client.world == null || MenuScene.isActive()) return false;
        if (IRIS && --irisIn <= 0) {
            irisIn = IRIS_EVERY;
            packRunning = GameSettings.shaderPackRunning();
        }
        // A real shader pack already grades the picture; two on top of each other would muddy it.
        return !packRunning;
    }

    /** At the end of the world, before the hand: keeps the world's depth, which the hand's drawing clears. */
    public static void worldDrawn() {
        MinecraftClient client = MinecraftClient.getInstance();
        if (!wanted(client) || !ready(client)) return;
        Framebuffer main = client.getFramebuffer();
        depth.copyDepthFrom(main);
        main.beginWrite(false);
    }

    /** After the world and the hand, before the HUD and any screen. */
    public static void render(float tickDelta) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (!wanted(client)) {
            if (GameSettings.visuals == GameSettings.Visuals.OFF) close();
            return;
        }
        if (!ready(client)) return;
        Framebuffer main = client.getFramebuffer();
        uniforms(client, tickDelta);
        // The HUD is drawn straight after, on whatever GL state the world left, so blending, the
        // depth test, the active texture unit and Minecraft's memory of the last blend all go back
        // as they were (see GlBlendStateAccessor for what happens otherwise).
        GlBlendState blendState = GlBlendStateAccessor.kokuhaku$getActive();
        int unit = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        boolean blend = GL11.glIsEnabled(GL11.GL_BLEND), depthTest = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        // On then off, so GL and Minecraft's own record of it agree whatever it really was.
        RenderSystem.enableBlend();
        RenderSystem.disableBlend();
        RenderSystem.enableDepthTest();
        RenderSystem.disableDepthTest();
        RenderSystem.resetTextureMatrix();
        float time = (Util.getMeasuringTimeMs() % 60_000L) / 1000f;
        down.render(time);
        blurAcross.render(time);
        blurUp.render(time);
        grade.render(time);
        // Straight back into the main buffer: a copy, not another pass.
        GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, out.fbo);
        GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, main.fbo);
        GlStateManager._glBlitFrameBuffer(0, 0, out.textureWidth, out.textureHeight, 0, 0, main.textureWidth, main.textureHeight,
                GL30.GL_COLOR_BUFFER_BIT, GL30.GL_NEAREST);
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, 0);
        main.beginWrite(true);
        if (blend) RenderSystem.enableBlend();
        if (depthTest) RenderSystem.enableDepthTest();
        RenderSystem.activeTexture(unit);
        GlBlendStateAccessor.kokuhaku$setActive(blendState);
    }

    /** Builds the passes the first time, and fits the buffers to the window whenever it's changed size. */
    private static boolean ready(MinecraftClient client) {
        Framebuffer main = client.getFramebuffer();
        int w = main.textureWidth, h = main.textureHeight;
        if (w <= 0 || h <= 0) return false;
        if (grade == null) {
            try {
                build(client, w, h);
            } catch (Exception e) {
                Kokuhaku.LOG.warn("Couldn't load the film look, so it's off until resources reload: {}", e.toString());
                close();
                broken = true;
                return false;
            }
        }
        if (out.textureWidth != w || out.textureHeight != h) {
            int hw = Math.max(1, w / 2), hh = Math.max(1, h / 2);
            depth.resize(w, h, MinecraftClient.IS_SYSTEM_MAC);
            out.resize(w, h, MinecraftClient.IS_SYSTEM_MAC);
            glowA.resize(hw, hh, MinecraftClient.IS_SYSTEM_MAC);
            glowB.resize(hw, hh, MinecraftClient.IS_SYSTEM_MAC);
            // Resizing puts the filter back to nearest, and the glow needs smooth.
            glowA.setTexFilter(GL30.GL_LINEAR);
            glowB.setTexFilter(GL30.GL_LINEAR);
        }
        return true;
    }

    private static void build(MinecraftClient client, int w, int h) throws Exception {
        Framebuffer main = client.getFramebuffer();
        int hw = Math.max(1, w / 2), hh = Math.max(1, h / 2);
        depth = new SimpleFramebuffer(w, h, true, MinecraftClient.IS_SYSTEM_MAC);
        out = new SimpleFramebuffer(w, h, false, MinecraftClient.IS_SYSTEM_MAC);
        glowA = new SimpleFramebuffer(hw, hh, false, MinecraftClient.IS_SYSTEM_MAC);
        glowB = new SimpleFramebuffer(hw, hh, false, MinecraftClient.IS_SYSTEM_MAC);
        glowA.setTexFilter(GL30.GL_LINEAR);
        glowB.setTexFilter(GL30.GL_LINEAR);
        var resources = client.getResourceManager();
        down = new PostEffectPass(resources, "kokuhaku_glow_down", main, glowA);
        blurAcross = new PostEffectPass(resources, "kokuhaku_glow_blur", glowA, glowB);
        blurUp = new PostEffectPass(resources, "kokuhaku_glow_blur", glowB, glowA);
        grade = new PostEffectPass(resources, "kokuhaku_grade", main, out);
        grade.addAuxTarget("GlowSampler", () -> glowA.getColorAttachment(), hw, hh);
        grade.addAuxTarget("DepthSampler", () -> depth.getDepthAttachment(), w, h);
        grade.addAuxTarget("HandDepthSampler", () -> client.getFramebuffer().getDepthAttachment(), w, h);
        Matrix4f none = new Matrix4f();
        for (PostEffectPass pass : new PostEffectPass[]{down, blurAcross, blurUp, grade}) pass.setProjectionMatrix(none);
        // A little wider than the plain kernel, which the second blur smooths over.
        blurAcross.getProgram().getUniformByNameOrDummy("BlurDir").set(1.5f, 0f);
        blurUp.getProgram().getUniformByNameOrDummy("BlurDir").set(0f, 1.5f);
    }

    /** What the sky's doing, for the grade: how much day, how near sunset, rain and snow. */
    private static void uniforms(MinecraftClient client, float tickDelta) {
        float sun = MathHelper.cos(client.world.getSkyAngleRadians(tickDelta));
        float day = MathHelper.clamp(sun * 2f + 0.5f, 0f, 1f);
        float dusk = MathHelper.clamp(1f - Math.abs(sun - 0.08f) / 0.3f, 0f, 1f);
        float rain = client.world.getRainGradient(tickDelta);
        boolean snowing = ClientRun.active && Schedule.isSnowDay(ClientRun.day);
        snow += ((snowing ? 1f : 0f) - snow) * SNOW_EASE;
        float[] fog = RenderSystem.getShaderFogColor();
        JsonEffectShaderProgram program = grade.getProgram();
        program.getUniformByNameOrDummy("Strength").set(GameSettings.visuals.strength);
        program.getUniformByNameOrDummy("Sky").set(day, dusk * day, rain, snow);
        program.getUniformByNameOrDummy("Air").set(fog[0], fog[1], fog[2]);
        program.getUniformByNameOrDummy("Planes").set(0.05f, client.gameRenderer.getFarPlaneDistance());
        program.getUniformByNameOrDummy("GlowStrength").set(MathHelper.lerp(day, 0.35f, 0.22f));
        // Lamps and windows glow at night; by day only the sun and white cloud.
        down.getProgram().getUniformByNameOrDummy("Threshold").set(MathHelper.lerp(day, 0.30f, 0.70f));
    }

    /** Lets go of the buffers and shaders: on a resource reload, or when it's switched off. */
    public static void close() {
        for (PostEffectPass pass : new PostEffectPass[]{down, blurAcross, blurUp, grade}) if (pass != null) pass.close();
        for (Framebuffer fb : new Framebuffer[]{depth, glowA, glowB, out}) if (fb != null) fb.delete();
        down = blurAcross = blurUp = grade = null;
        depth = glowA = glowB = out = null;
    }

    /** Resources reloaded: the shaders may have changed, so start again, and try again if they'd failed. */
    public static void reload() {
        close();
        broken = false;
    }
}
