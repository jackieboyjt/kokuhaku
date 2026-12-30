package com.kokuhaku.client.fx;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.BufferRenderer;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;
import org.joml.Matrix4f;

import java.util.Random;

/**
 * Drawing for the screen effects, in GUI units but not rounded to them, so a face rushing at you or a bar sliding in
 * moves smoothly at any window size. Two little textures of its own: a soft round vignette and a patch of snow.
 */
final class FxDraw {
    private FxDraw() {
    }

    private static final int NOISE_W = 160, NOISE_H = 90, VIGNETTE = 128;
    private static NativeImageBackedTexture noise, vignette;
    private static Identifier noiseId, vignetteId;
    private static final Random R = new Random();

    /** A plain rectangle in ARGB. */
    static void rect(Matrix4f m, float x0, float y0, float x1, float y1, int argb) {
        if ((argb >>> 24) == 0) return;
        RenderSystem.setShader(GameRenderer::getPositionColorProgram);
        BufferBuilder buf = Tessellator.getInstance().getBuffer();
        buf.begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR);
        int a = argb >>> 24, r = argb >> 16 & 255, g = argb >> 8 & 255, b = argb & 255;
        buf.vertex(m, x0, y1, 0).color(r, g, b, a).next();
        buf.vertex(m, x1, y1, 0).color(r, g, b, a).next();
        buf.vertex(m, x1, y0, 0).color(r, g, b, a).next();
        buf.vertex(m, x0, y0, 0).color(r, g, b, a).next();
        BufferRenderer.drawWithGlobalProgram(buf.end());
    }

    /** Part of a texture (u and v as shares of it), tinted ARGB. */
    static void tex(Matrix4f m, Identifier texture, float x0, float y0, float x1, float y1, float u0, float v0, float u1, float v1, int argb) {
        if ((argb >>> 24) == 0) return;
        RenderSystem.setShader(GameRenderer::getPositionTexColorProgram);
        RenderSystem.setShaderTexture(0, texture);
        BufferBuilder buf = Tessellator.getInstance().getBuffer();
        buf.begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_TEXTURE_COLOR);
        int a = argb >>> 24, r = argb >> 16 & 255, g = argb >> 8 & 255, b = argb & 255;
        buf.vertex(m, x0, y1, 0).texture(u0, v1).color(r, g, b, a).next();
        buf.vertex(m, x1, y1, 0).texture(u1, v1).color(r, g, b, a).next();
        buf.vertex(m, x1, y0, 0).texture(u1, v0).color(r, g, b, a).next();
        buf.vertex(m, x0, y0, 0).texture(u0, v0).color(r, g, b, a).next();
        BufferRenderer.drawWithGlobalProgram(buf.end());
    }

    /** Dark (or a colour, RGB) round the edges, clear in the middle. strength 0..1. */
    static void vignette(Matrix4f m, float w, float h, float strength, int rgb) {
        if (strength <= 0.003f) return;
        ensure();
        int a = (int) (Math.min(1f, strength) * 255);
        // A little past the edges, so the corners are as dark as they should be.
        tex(m, vignetteId, -w * 0.08f, -h * 0.08f, w * 1.08f, h * 1.08f, 0, 0, 1, 1, a << 24 | (rgb & 0xFFFFFF));
    }

    /** The snow, over the whole screen, a different part of the patch each time it's asked for. */
    static void noise(Matrix4f m, float w, float h, float alpha, long frame) {
        if (alpha <= 0.003f) return;
        ensure();
        Random r = new Random(frame * 341873128712L);
        float u0 = r.nextFloat() * 0.25f, v0 = r.nextFloat() * 0.25f;
        boolean flipU = r.nextBoolean(), flipV = r.nextBoolean();
        float u1 = u0 + 0.75f, v1 = v0 + 0.75f;
        int a = (int) (Math.min(1f, alpha) * 255);
        tex(m, noiseId, 0, 0, w, h, flipU ? u1 : u0, flipV ? v1 : v0, flipU ? u0 : u1, flipV ? v0 : v1, a << 24 | 0xFFFFFF);
    }

    /** A new patch of snow. Once a tick is plenty: each frame shows a different part of it anyway. */
    static void reroll() {
        ensure();
        NativeImage img = noise.getImage();
        if (img == null) return;
        for (int y = 0; y < NOISE_H; y++) {
            for (int x = 0; x < NOISE_W; x++) {
                int v = R.nextInt(256);
                // Mostly mid-grey, now and then a bright speck: snow, not salt and pepper.
                v = v < 230 ? 40 + v / 2 : 255;
                img.setColor(x, y, 0xFF000000 | v << 16 | v << 8 | v);
            }
        }
        noise.upload();
    }

    private static void ensure() {
        if (noise != null) return;
        MinecraftClient client = MinecraftClient.getInstance();
        noise = new NativeImageBackedTexture(NOISE_W, NOISE_H, false);
        noiseId = client.getTextureManager().registerDynamicTexture("kokuhaku_fx_noise", noise);
        vignette = new NativeImageBackedTexture(VIGNETTE, VIGNETTE, false);
        NativeImage img = vignette.getImage();
        for (int y = 0; y < VIGNETTE; y++) {
            for (int x = 0; x < VIGNETTE; x++) {
                float dx = (x + 0.5f) / VIGNETTE * 2f - 1f, dy = (y + 0.5f) / VIGNETTE * 2f - 1f;
                float d = (float) Math.sqrt(dx * dx + dy * dy);
                float k = Math.max(0f, Math.min(1f, (d - 0.42f) / 0.62f));
                int a = (int) (k * k * (3f - 2f * k) * 255);
                img.setColor(x, y, a << 24 | 0xFFFFFF);
            }
        }
        vignette.upload();
        vignette.setFilter(true, false);
        vignetteId = client.getTextureManager().registerDynamicTexture("kokuhaku_fx_vignette", vignette);
        reroll();
    }
}
