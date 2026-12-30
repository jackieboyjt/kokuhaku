package com.kokuhaku.client;

import com.kokuhaku.KokuhakuClient;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.systems.VertexSorter;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gl.Framebuffer;
import net.minecraft.client.gl.SimpleFramebuffer;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.BufferRenderer;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.client.render.WorldRenderer;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.sound.SoundEvent;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * The bedroom's left wall is a girl's wall: four posters under a string of fairy lights, and in the corner by the bed
 * two snapshots and a bit of red string. Every so often, while you're looking at it, it isn't: for a second the picture
 * breaks up and her real wall shows through, every inch of it you, photographs over photographs, string from pin to pin
 * and your name written over the top, and then it's the clean wall again as if it had never been anything else.
 *
 * All of it client side and drawn, nothing in the world: each of a party sees it on their own, at their own moment.
 * It never comes while she's taking the posters down, and it doesn't touch the picking: the posters stay where they are.
 */
public final class HerWall {
    private HerWall() {
    }

    private static final Identifier SNAPS = new Identifier(KokuhakuClient.MOD_ID, "textures/entity/poster/her_photos.png");
    private static final Identifier STRING = new Identifier(KokuhakuClient.MOD_ID, "textures/entity/poster/ball.png");
    private static final Identifier PIN = new Identifier(KokuhakuClient.MOD_ID, "textures/entity/poster/pin_red.png");
    private static final Identifier[] BOARDS = new Identifier[4];
    private static final SoundEvent GLITCH = SoundEvent.of(new Identifier(KokuhakuClient.MOD_ID, "wall_glitch"));

    static {
        for (int i = 0; i < BOARDS.length; i++) BOARDS[i] = new Identifier(KokuhakuClient.MOD_ID, "textures/block/photos_" + i + ".png");
    }

    /** The face of the wall, as the posters have it, and how far off it each layer of hers goes: under the posters, all of it. */
    private static final double WALL_X = -3.985, BACK_Z = -5.985, CEILING = 103.985, FLOOR = 100.0;
    private static final float SNAP_W = 0.24f, SNAP_H = 0.30f;

    // ------------------------------------------------------------------------------------------ when

    /** The glitch, in milliseconds: where her wall's showing, and how badly the picture's torn. Matches tools/her_wall_art.py's sound. */
    private static final int[][] SHOWS = {{0, 70}, {130, 190}, {240, 520}, {545, 820}, {870, 920}};
    private static final int[] TEAR_AT = {0, 70, 130, 190, 240, 520, 545, 820, 870, 920, 960};
    private static final float[] TEAR = {1.0f, 0.45f, 0.9f, 0.5f, 0.12f, 0.95f, 0.12f, 1.0f, 0.6f, 0.3f};
    public static final int LENGTH = 960;
    /** The first time, this long after the head's come round; after that, rarely, and never twice close together. */
    private static final int FIRST_MS = 3200, FIRST_SPREAD = 900, AGAIN_MS = 24000, AGAIN_SPREAD = 36000, SETTLE_MS = 4500;
    /** Developer testing only: KOKUHAKU_HERWALL_SLOW=n plays it n times slower, so a slow software renderer catches every part. */
    private static final float SLOW = Float.parseFloat(System.getenv().getOrDefault("KOKUHAKU_HERWALL_SLOW", "1"));

    private static final Random RANDOM = new Random();
    private static long startedAt = -1L, nextAt = -1L, arrivedAt = -1L;
    private static int count = 0;
    private static List<Item> items = List.of();

    /** Back as it was: it hasn't happened yet. */
    public static void reset() {
        startedAt = nextAt = arrivedAt = -1L;
        count = 0;
    }

    /** Developer testing only: now, whatever the clock says. */
    public static void force() {
        nextAt = System.currentTimeMillis();
        if (arrivedAt < 0) arrivedAt = nextAt - SETTLE_MS;
    }

    /** How far into it, in its own milliseconds, or -1 when the wall's only a wall. */
    public static float elapsed(long now) {
        return startedAt < 0 ? -1f : (now - startedAt) / SLOW;
    }

    public static boolean glitching() {
        return startedAt >= 0;
    }

    /**
     * Once a frame, from the wall: whether the head's round at the wall, and whether she's taking the posters down.
     * Turned away, or with her at the wall, it stops at once and waits for the next time.
     */
    static void step(MinecraftClient client, long now, boolean there, boolean tearing) {
        if (tearing || !there || client.currentScreen instanceof com.kokuhaku.screen.BlackoutScreen) {
            if (startedAt >= 0) {
                startedAt = -1L;
                nextAt = now + AGAIN_MS + RANDOM.nextInt(AGAIN_SPREAD);
            }
            if (!there) arrivedAt = -1L;
            return;
        }
        if (arrivedAt < 0) {
            arrivedAt = now;
            // Never the moment you get there: give the wall a few seconds to be a wall.
            if (count == 0 && nextAt < 0) nextAt = now + FIRST_MS + RANDOM.nextInt(FIRST_SPREAD);
            else nextAt = Math.max(nextAt, now + SETTLE_MS + RANDOM.nextInt(4000));        }
        if (startedAt < 0 && nextAt >= 0 && now >= nextAt) start(client, now);
        if (startedAt >= 0 && elapsed(now) >= LENGTH) {
            startedAt = -1L;
            nextAt = now + AGAIN_MS + RANDOM.nextInt(AGAIN_SPREAD);
        }
    }

    private static void start(MinecraftClient client, long now) {
        startedAt = now;
        count++;
        // Never quite the same wall twice.
        items = layout(new Random(now ^ 0x5DEECE66DL));
        client.getSoundManager().play(PositionedSoundInstance.master(GLITCH, 0.95f + RANDOM.nextFloat() * 0.1f, 0.5f));
        com.kokuhaku.Kokuhaku.LOG.info("Her wall: glitch {}", count);
    }

    /** Whether her wall's the one you see this frame. */
    public static boolean showing(long now) {
        float e = elapsed(now);
        if (e < 0) return false;
        for (int[] s : SHOWS) if (e >= s[0] && e < s[1]) return true;
        return false;
    }

    /** 0..1: how torn the picture is this frame. */
    public static float tear(long now) {
        float e = elapsed(now);
        if (e < 0) return 0f;
        for (int i = 0; i + 1 < TEAR_AT.length; i++) if (e >= TEAR_AT[i] && e < TEAR_AT[i + 1]) return TEAR[i];
        return 0f;
    }

    // ------------------------------------------------------------------------------------------ what's up there

    /** The surfaces she's covered, as you see them from the wall: which way each one faces into the room. */
    private enum Face {
        LEFT(RotationAxis.POSITIVE_Y.rotationDegrees(90f)),
        BACK(new Quaternionf()),
        UP(RotationAxis.POSITIVE_X.rotationDegrees(90f)),
        DOWN(RotationAxis.NEGATIVE_X.rotationDegrees(90f));

        final Quaternionf turn;

        Face(Quaternionf turn) {
            this.turn = turn;
        }

        /** A point on it: u along it to the right as you look at it, v up it (or away from the wall, on the ceiling and floor), off out of it. */
        Vec3d at(double u, double v, double off) {
            return switch (this) {
                case LEFT -> new Vec3d(WALL_X + off, v, -u);
                case BACK -> new Vec3d(u, v, BACK_Z + off);
                case UP -> new Vec3d(-v, CEILING - off, -u);
                case DOWN -> new Vec3d(-v, FLOOR + off, u);
            };
        }
    }

    /** Something of hers on a surface: a board of photographs, a snapshot, a length of string, or a line of writing. */
    private record Item(Face face, double u, double v, double off, float tilt, int kind, int what, double u2, double v2, String text, float size) {
    }

    private static final int BOARD = 0, SNAP = 1, THREAD = 2, WRITING = 3;

    /** Her real wall, laid out fresh: every inch of it. */
    private static List<Item> layout(Random r) {
        List<Item> out = new ArrayList<>();
        // Underneath, the wall the room used to have, a board in every block of it.
        for (int z = -6; z <= 1; z++) for (int y = 100; y <= 103; y++) out.add(new Item(Face.LEFT, -z - 0.5, y + 0.5, 0.001, 0f, r.nextInt(4), BOARD, 0, 0, null, 1f));
        for (int x = -4; x <= -2; x++) for (int y = 101; y <= 103; y++) out.add(new Item(Face.BACK, x + 0.5, y + 0.5, 0.001, 0f, r.nextInt(4), BOARD, 0, 0, null, 1f));
        // Over that, the newer ones, overlapping, crooked, pinned wherever there was room and wherever there wasn't.
        List<Item> snaps = new ArrayList<>();
        int n = 0;
        for (double u = -1.9; u < 5.9; u += 0.27) {
            for (double v = 100.2; v < 103.9; v += 0.31) {
                if (r.nextFloat() < 0.2f) continue;
                double off = 0.004 + (n++ % 40) * 0.00012;
                snaps.add(new Item(Face.LEFT, u + r.nextGaussian() * 0.06, v + r.nextGaussian() * 0.06, off, (float) r.nextGaussian() * 9f, r.nextInt(8), SNAP, 0, 0, null, 0.85f + r.nextFloat() * 0.4f));
            }
        }
        for (int i = 0; i < 22; i++) snaps.add(new Item(Face.BACK, -4 + r.nextDouble() * 3.2, 100.7 + r.nextDouble() * 3.2, 0.004 + i * 0.0002, (float) r.nextGaussian() * 12f, r.nextInt(8), SNAP, 0, 0, null, 0.9f + r.nextFloat() * 0.3f));
        for (int i = 0; i < 16; i++) snaps.add(new Item(Face.UP, -2.2 + r.nextDouble() * 8, r.nextDouble() * 1.8, 0.004 + i * 0.0002, r.nextFloat() * 360f, r.nextInt(8), SNAP, 0, 0, null, 1f));
        for (int i = 0; i < 10; i++) snaps.add(new Item(Face.DOWN, -4.5 + r.nextDouble() * 5, r.nextDouble() * 1.3, 0.003 + i * 0.0002, r.nextFloat() * 360f, r.nextInt(8), SNAP, 0, 0, null, 1f));
        out.addAll(snaps);
        // String from pin to pin, near ones mostly, and a few right across.
        for (int i = 0; i < 46; i++) {
            Item a = snaps.get(r.nextInt(snaps.size()));
            if (a.face() != Face.LEFT) continue;
            Item b = snaps.get(r.nextInt(snaps.size()));
            for (int tries = 0; tries < 8 && (b.face() != Face.LEFT || Math.abs(b.u() - a.u()) > (i < 6 ? 6 : 1.4) || b == a); tries++) b = snaps.get(r.nextInt(snaps.size()));
            if (b.face() != Face.LEFT || b == a) continue;
            // Over the top of everything, the posters too: she didn't stop for them.
            out.add(new Item(Face.LEFT, pinU(a), pinV(a), i < 6 ? 0.06 : 0.012, 0f, 0, THREAD, pinU(b), pinV(b), null, 1f));
        }
        // And over it all, your name, again and again, and what she'd say to you.
        String name = MinecraftClient.getInstance().getSession().getUsername();
        String[] lines = {name, "mine", name + " " + name + " " + name, "i'm right here", "look at me", name, "always", "don't look away"};
        for (int i = 0; i < lines.length; i++) {
            out.add(new Item(Face.LEFT, -1.6 + r.nextDouble() * 6.8, 100.3 + r.nextDouble() * 3.4, 0.016 + i * 0.0003, (float) r.nextGaussian() * 10f, 0, WRITING, 0, 0, lines[i], 0.016f + r.nextFloat() * 0.022f));
        }
        return out;
    }

    private static double pinU(Item s) {
        return s.u() - Math.sin(Math.toRadians(s.tilt())) * SNAP_H * s.size() * 0.45;
    }

    private static double pinV(Item s) {
        return s.v() + Math.cos(Math.toRadians(s.tilt())) * SNAP_H * s.size() * 0.45;
    }

    /** What's always there, by the bed: two snapshots and a bit of string between them, and one more under the posters. */
    private static final Item[] PINNED = {
            new Item(Face.LEFT, 4.42, 101.95, 0.006, -9f, 4, SNAP, 0, 0, null, 0.95f),
            new Item(Face.LEFT, 4.83, 101.36, 0.007, 7f, 2, SNAP, 0, 0, null, 0.85f),
            new Item(Face.LEFT, 0.96, 100.86, 0.006, 5f, 0, SNAP, 0, 0, null, 0.85f)};

    // ------------------------------------------------------------------------------------------ drawing it

    /** In the world, from the wall's own drawing, under the posters. */
    static void render(MinecraftClient client, MatrixStack matrices, VertexConsumerProvider consumers, Vec3d cam, long now) {
        for (Item s : PINNED) draw(client, matrices, consumers, cam, s);
        Item a = PINNED[0], b = PINNED[1];
        string(client, matrices, consumers, cam, new Item(Face.LEFT, pinU(a), pinV(a), 0.012, 0f, 0, THREAD, pinU(b), pinV(b), null, 1f));
        if (!showing(now)) return;
        for (Item s : items) {
            if (s.what() == THREAD) string(client, matrices, consumers, cam, s);
            else draw(client, matrices, consumers, cam, s);
        }
    }

    private static void draw(MinecraftClient client, MatrixStack matrices, VertexConsumerProvider consumers, Vec3d cam, Item s) {
        Vec3d at = s.face().at(s.u(), s.v(), s.off());
        int light = lightAt(client, at, s.face());
        matrices.push();
        matrices.translate(at.x - cam.x, at.y - cam.y, at.z - cam.z);
        matrices.multiply(s.face().turn);
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(s.tilt()));
        switch (s.what()) {
            case BOARD -> quad(consumers.getBuffer(RenderLayer.getEntityCutoutNoCull(BOARDS[s.kind()])), matrices, -0.5f, -0.5f, 0.5f, 0.5f, 0f, 0f, 1f, 1f, light, 255);
            case SNAP -> {
                float w = SNAP_W * s.size(), h = SNAP_H * s.size();
                float u0 = (s.kind() % 4) / 4f, v0 = (s.kind() / 4) / 2f;
                quad(consumers.getBuffer(RenderLayer.getEntityCutoutNoCull(SNAPS)), matrices, -w / 2, -h / 2, w / 2, h / 2, u0, v0, u0 + 0.25f, v0 + 0.5f, light, 255);
                float p = 0.028f;
                matrices.translate(0, h * 0.45f, 0.003);
                quad(consumers.getBuffer(RenderLayer.getEntityCutoutNoCull(PIN)), matrices, -p, -p, p, p, 0, 0, 1, 1, light, 255);
            }
            case WRITING -> {
                TextRenderer font = client.textRenderer;
                float k = s.size();
                matrices.scale(k, -k, k);
                // Written by hand, hard, and not in a straight line: each letter its own lean, size and height.
                Random r = new Random(s.text().hashCode() * 31L + (long) (s.u() * 1000));
                float x = -font.getWidth(s.text()) / 2f;
                for (int i = 0; i < s.text().length(); i++) {
                    String c = s.text().substring(i, i + 1);
                    matrices.push();
                    matrices.translate(x, (float) r.nextGaussian() * 0.9f + (float) Math.sin(i * 0.7) * 0.8f, 0);
                    matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees((float) r.nextGaussian() * 9f));
                    float grow = 0.85f + r.nextFloat() * 0.4f;
                    matrices.scale(grow, grow + r.nextFloat() * 0.25f, 1f);
                    int ink = r.nextInt(4) == 0 ? 0xFF7E0A14 : 0xFFB0121E;
                    font.draw(c, 0, -4f, ink, false, matrices.peek().getPositionMatrix(), consumers, TextRenderer.TextLayerType.NORMAL, 0, LightmapTextureManager.pack(12, 0));
                    // Gone over twice, a hair to one side.
                    font.draw(c, 0.45f, -3.7f, ink, false, matrices.peek().getPositionMatrix(), consumers, TextRenderer.TextLayerType.NORMAL, 0, LightmapTextureManager.pack(12, 0));
                    matrices.pop();
                    x += font.getWidth(c) * (0.95f + r.nextFloat() * 0.25f);
                }
            }
            default -> {
            }
        }
        matrices.pop();
    }

    /** A length of red string between two pins, sagging a little. */
    private static void string(MinecraftClient client, MatrixStack matrices, VertexConsumerProvider consumers, Vec3d cam, Item s) {
        VertexConsumer vc = consumers.getBuffer(RenderLayer.getEntityCutoutNoCull(STRING));
        Matrix4f m = matrices.peek().getPositionMatrix();
        Matrix3f n = matrices.peek().getNormalMatrix();
        int light = lightAt(client, s.face().at(s.u(), s.v(), 0), s.face());
        double len = Math.hypot(s.u2() - s.u(), s.v2() - s.v());
        double sag = Math.min(0.12, len * 0.05);
        int steps = Math.max(2, (int) (len * 6));
        float thick = 0.007f;
        for (int j = 0; j < steps; j++) {
            double t0 = j / (double) steps, t1 = (j + 1) / (double) steps;
            Vec3d a = s.face().at(MathHelper.lerp(t0, s.u(), s.u2()), MathHelper.lerp(t0, s.v(), s.v2()) - sag * 4 * t0 * (1 - t0), s.off()).subtract(cam);
            Vec3d b = s.face().at(MathHelper.lerp(t1, s.u(), s.u2()), MathHelper.lerp(t1, s.v(), s.v2()) - sag * 4 * t1 * (1 - t1), s.off()).subtract(cam);
            // Thickened across the line, in the wall's plane.
            double du = b.z - a.z, dv = b.y - a.y, l = Math.max(1e-6, Math.hypot(du, dv));
            float oy = (float) (-du / l * thick), oz = (float) (dv / l * thick);
            float[][] pts = {{(float) a.x, (float) a.y + oy, (float) a.z + oz}, {(float) b.x, (float) b.y + oy, (float) b.z + oz},
                    {(float) b.x, (float) b.y - oy, (float) b.z - oz}, {(float) a.x, (float) a.y - oy, (float) a.z - oz}};
            for (float[] p : pts) vc.vertex(m, p[0], p[1], p[2]).color(168, 18, 30, 255).texture(0.5f, 0.5f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(n, 1, 0, 0).next();
        }
    }

    /** The light there, and never so dark you can't see it: the fairy lights are right over it. */
    private static int lightAt(MinecraftClient client, Vec3d at, Face face) {
        BlockPos pos = BlockPos.ofFloored(face == Face.LEFT ? at.x + 0.5 : at.x, face == Face.UP ? at.y - 0.5 : face == Face.DOWN ? at.y + 0.5 : at.y, face == Face.BACK ? at.z + 0.5 : at.z);
        int light = WorldRenderer.getLightmapCoordinates(client.world, pos);
        return LightmapTextureManager.pack(Math.max(8, LightmapTextureManager.getBlockLightCoordinates(light)), LightmapTextureManager.getSkyLightCoordinates(light));
    }

    private static void quad(VertexConsumer vc, MatrixStack matrices, float x0, float y0, float x1, float y1, float u0, float v0, float u1, float v1, int light, int alpha) {
        Matrix4f m = matrices.peek().getPositionMatrix();
        Matrix3f n = matrices.peek().getNormalMatrix();
        vc.vertex(m, x0, y0, 0).color(255, 255, 255, alpha).texture(u0, v1).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(n, 0, 0, 1).next();
        vc.vertex(m, x1, y0, 0).color(255, 255, 255, alpha).texture(u1, v1).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(n, 0, 0, 1).next();
        vc.vertex(m, x1, y1, 0).color(255, 255, 255, alpha).texture(u1, v0).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(n, 0, 0, 1).next();
        vc.vertex(m, x0, y1, 0).color(255, 255, 255, alpha).texture(u0, v0).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(n, 0, 0, 1).next();
    }

    // ------------------------------------------------------------------------------------------ the picture breaking up

    private static Framebuffer copy;

    /**
     * Over the finished world, before any screen: the picture split into its colours and torn sideways in bands,
     * with a few lines of snow. Only while it's glitching, and only behind the menu.
     */
    public static void screen() {
        MinecraftClient client = MinecraftClient.getInstance();
        long now = System.currentTimeMillis();
        // Photosensitive mode: the walls still change, but the picture never flickers and tears between them.
        if (!MenuScene.isActive() || !glitching() || GameSettings.photosafe) return;
        float g = tear(now);
        if (g <= 0f) return;
        Framebuffer main = client.getFramebuffer();
        int w = main.textureWidth, h = main.textureHeight;
        if (w <= 0 || h <= 0) return;
        if (copy == null) copy = new SimpleFramebuffer(w, h, false, MinecraftClient.IS_SYSTEM_MAC);
        else if (copy.textureWidth != w || copy.textureHeight != h) copy.resize(w, h, MinecraftClient.IS_SYSTEM_MAC);
        GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, main.fbo);
        GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, copy.fbo);
        GlStateManager._glBlitFrameBuffer(0, 0, w, h, 0, 0, w, h, GL30.GL_COLOR_BUFFER_BIT, GL30.GL_NEAREST);
        main.beginWrite(true);

        boolean blend = GL11.glIsEnabled(GL11.GL_BLEND), depthTest = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        RenderSystem.backupProjectionMatrix();
        RenderSystem.setProjectionMatrix(new Matrix4f(), VertexSorter.BY_Z);
        MatrixStack view = RenderSystem.getModelViewStack();
        view.push();
        view.loadIdentity();
        RenderSystem.applyModelViewMatrix();
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.colorMask(true, true, true, false);

        // A new tear every couple of frames, not every frame: it should stutter, not shimmer.
        Random r = new Random((long) (elapsed(now) / 34f) * 31L + startedAt);
        float split = (2f + 7f * g) / w * (r.nextBoolean() ? 1 : -1);
        split(copy, 0f, 1f, 0f, split);
        int bands = (int) (1 + g * 7);
        for (int i = 0; i < bands; i++) {
            float y0 = r.nextFloat(), y1 = Math.min(1f, y0 + 0.006f + r.nextFloat() * 0.07f * g);
            float shift = (float) r.nextGaussian() * 0.06f * g;
            split(copy, y0, y1, shift, split * (1.5f + r.nextFloat() * 2f));
        }
        // Snow and dropped lines.
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShader(GameRenderer::getPositionColorProgram);
        BufferBuilder buf = Tessellator.getInstance().getBuffer();
        buf.begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR);
        for (int i = 0; i < (int) (6 + 26 * g); i++) {
            float y = r.nextFloat(), hh = (1f + r.nextInt(3)) / h, x0 = r.nextFloat() * 0.7f, x1 = x0 + 0.05f + r.nextFloat() * 0.6f;
            int c = r.nextInt(3) == 0 ? 0 : 255, a = 30 + r.nextInt(90);
            rect(buf, x0, y, x1, y + hh, c, c, c, a);
        }
        BufferRenderer.drawWithGlobalProgram(buf.end());

        RenderSystem.colorMask(true, true, true, true);
        RenderSystem.depthMask(true);
        RenderSystem.defaultBlendFunc();
        if (!blend) RenderSystem.disableBlend();
        if (depthTest) RenderSystem.enableDepthTest();
        view.pop();
        RenderSystem.applyModelViewMatrix();
        RenderSystem.restoreProjectionMatrix();
    }

    /**
     * One horizontal band of the picture (0 at the top, 1 at the bottom), moved sideways by shift and its red pulled
     * apart from its green and blue by split, all as shares of the screen's width.
     */
    private static void split(Framebuffer from, float y0, float y1, float shift, float split) {
        RenderSystem.setShader(GameRenderer::getPositionTexColorProgram);
        RenderSystem.setShaderTexture(0, from.getColorAttachment());
        // Green and blue first, replacing what's there; then the red added on, a little to one side.
        RenderSystem.disableBlend();
        band(y0, y1, shift - split / 2, 0, 255, 255);
        RenderSystem.enableBlend();
        RenderSystem.blendFunc(GlStateManager.SrcFactor.ONE, GlStateManager.DstFactor.ONE);
        band(y0, y1, shift + split / 2, 255, 0, 0);
    }

    private static void band(float y0, float y1, float shift, int red, int green, int blue) {
        BufferBuilder buf = Tessellator.getInstance().getBuffer();
        buf.begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_TEXTURE_COLOR);
        float top = 1f - 2f * y0, bottom = 1f - 2f * y1, vTop = 1f - y0, vBottom = 1f - y1;
        buf.vertex(-1, bottom, 0).texture(-shift, vBottom).color(red, green, blue, 255).next();
        buf.vertex(1, bottom, 0).texture(1 - shift, vBottom).color(red, green, blue, 255).next();
        buf.vertex(1, top, 0).texture(1 - shift, vTop).color(red, green, blue, 255).next();
        buf.vertex(-1, top, 0).texture(-shift, vTop).color(red, green, blue, 255).next();
        BufferRenderer.drawWithGlobalProgram(buf.end());
    }

    private static void rect(BufferBuilder buf, float x0, float y0, float x1, float y1, int red, int green, int blue, int alpha) {
        float l = 2f * x0 - 1f, rgt = 2f * Math.min(1f, x1) - 1f, top = 1f - 2f * y0, bottom = 1f - 2f * y1;
        buf.vertex(l, bottom, 0).color(red, green, blue, alpha).next();
        buf.vertex(rgt, bottom, 0).color(red, green, blue, alpha).next();
        buf.vertex(rgt, top, 0).color(red, green, blue, alpha).next();
        buf.vertex(l, top, 0).color(red, green, blue, alpha).next();
    }
}
