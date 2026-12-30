package com.kokuhaku.client.fx;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.mixin.GlBlendStateAccessor;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.Framebuffer;
import net.minecraft.client.gl.GlBlendState;
import net.minecraft.client.gl.JsonEffectShaderProgram;
import net.minecraft.client.gl.PostEffectPass;
import net.minecraft.client.gl.SimpleFramebuffer;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL30;

/**
 * The effects that need the picture itself, in one pass over the finished world (before the HUD and any screen):
 * torn bands, colours pulled apart, blocks gone wrong, the colour drained out, the picture in negative.
 * Only runs while one of them's on. Same care with GL state as FilmLook, which runs just before it.
 */
final class FxPost {
    private FxPost() {
    }

    private static Framebuffer out;
    private static PostEffectPass pass;
    private static boolean broken = false;

    /** Values for this frame. All nothing means the pass is skipped. */
    static void render(float desat, float invert, float split, float tear, float blocks, float seed) {
        if (desat <= 0.002f && invert <= 0.002f && Math.abs(split) < 0.05f && tear <= 0.002f && blocks <= 0.002f) return;
        MinecraftClient client = MinecraftClient.getInstance();
        if (broken || !ready(client)) return;
        Framebuffer main = client.getFramebuffer();
        JsonEffectShaderProgram program = pass.getProgram();
        program.getUniformByNameOrDummy("Desat").set(desat);
        program.getUniformByNameOrDummy("Invert").set(invert);
        program.getUniformByNameOrDummy("Split").set(split * main.textureWidth / 640f);
        program.getUniformByNameOrDummy("Tear").set(tear);
        program.getUniformByNameOrDummy("Blocks").set(blocks);
        program.getUniformByNameOrDummy("Seed").set(seed);
        GlBlendState blendState = GlBlendStateAccessor.kokuhaku$getActive();
        int unit = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        boolean blend = GL11.glIsEnabled(GL11.GL_BLEND), depthTest = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        RenderSystem.enableBlend();
        RenderSystem.disableBlend();
        RenderSystem.enableDepthTest();
        RenderSystem.disableDepthTest();
        RenderSystem.resetTextureMatrix();
        pass.render(0f);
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

    private static boolean ready(MinecraftClient client) {
        Framebuffer main = client.getFramebuffer();
        int w = main.textureWidth, h = main.textureHeight;
        if (w <= 0 || h <= 0) return false;
        if (pass == null) {
            try {
                out = new SimpleFramebuffer(w, h, false, MinecraftClient.IS_SYSTEM_MAC);
                pass = new PostEffectPass(client.getResourceManager(), "kokuhaku_fx", main, out);
                pass.setProjectionMatrix(new Matrix4f());
            } catch (Exception e) {
                Kokuhaku.LOG.warn("Couldn't load the screen effects pass, so it's off until resources reload: {}", e.toString());
                close();
                broken = true;
                return false;
            }
        }
        if (out.textureWidth != w || out.textureHeight != h) out.resize(w, h, MinecraftClient.IS_SYSTEM_MAC);
        return true;
    }

    static void close() {
        if (pass != null) pass.close();
        if (out != null) out.delete();
        pass = null;
        out = null;
    }

    static void reload() {
        close();
        broken = false;
    }
}
