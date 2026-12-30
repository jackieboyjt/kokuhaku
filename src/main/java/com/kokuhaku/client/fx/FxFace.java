package com.kokuhaku.client.fx;

import com.kokuhaku.client.GameSettings;
import com.kokuhaku.client.StudentSkins;
import com.kokuhaku.game.Fx;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.util.Identifier;
import org.joml.Matrix4f;

import java.util.Random;

/**
 * Her face, the whole screen, rushing at you. The front of her head off her own skin, eight pixels square and blown up
 * without smoothing, in a dark red light: the eyes gone black with a pinprick of white in each, a jitter, a punch of
 * zoom as it arrives, and for a moment the picture of her tearing apart. The MOUTH one has her jaw dropped too far.
 *
 * Scares on Calm, or a SILHOUETTE step, and it's only the dark shape of a head with two points of light in it.
 * Photosensitive mode keeps all of it but the tearing, and lets it fade rather than cut.
 */
final class FxFace {
    private FxFace() {
    }

    /** Where the face and the hat layer are on a 64x64 skin. */
    private static final float FACE_U = 8f / 64f, HAT_U = 40f / 64f, FACE_V = 8f / 64f, PX = 1f / 64f;

    /** How long it takes to reach you, as a share of the step and at least this many ticks. */
    private static final float RUSH = 0.3f, RUSH_MIN = 3f;

    /** 0..1: how much the picture tears with her this frame, for the post pass. Nothing in Photosensitive mode. */
    static float glitch(FxStep s, float now) {
        if (ScreenFx.photosafe() || style(s) == Fx.Face.SILHOUETTE) return 0f;
        float t = s.time(now);
        if (t < 0f || t >= s.duration) return 0f;
        float rush = rush(s);
        boolean punch = t >= rush && t < rush + 3f;
        // Insane: it never quite holds together.
        boolean extra = GameSettings.scares == GameSettings.Scares.INSANE && new Random(s.seed + (long) (t / 2f) * 7919L).nextFloat() < 0.35f;
        return punch ? 0.8f : extra ? 0.5f : 0f;
    }

    private static Fx.Face style(FxStep s) {
        if (GameSettings.scares == GameSettings.Scares.CALM) return Fx.Face.SILHOUETTE;
        Fx.Face[] all = Fx.Face.values();
        return all[Math.floorMod(s.flags, all.length)];
    }

    private static float rush(FxStep s) {
        return Math.max(RUSH_MIN, s.duration * RUSH);
    }

    static void render(Matrix4f m, FxStep s, float now, float w, float h) {
        float t = s.time(now);
        if (t < 0f || t >= s.duration) return;
        Fx.Face style = style(s);
        boolean safe = ScreenFx.photosafe(), shadow = style == Fx.Face.SILHOUETTE;
        boolean insane = GameSettings.scares == GameSettings.Scares.INSANE;
        float base = Math.min(w, h);
        float rush = rush(s), scale;
        if (shadow) {
            // Not rushing: coming up out of the dark, slowly, and stopping.
            scale = 0.35f + 0.4f * Fx.Ease.SMOOTH.apply(t / (s.duration * 0.8f));
        } else if (t < rush) {
            scale = 0.16f + (1.08f - 0.16f) * Fx.Ease.EXPO_IN.apply(t / rush);
        } else {
            float after = t - rush;
            // The punch: past where it should stop, back, and then the slow creep in.
            scale = 1.14f + 0.26f * (float) (Math.exp(-after * 0.45f) * Math.cos(after * 0.95f)) + 0.006f * after;
        }
        if (insane && !shadow) scale *= 1.12f;
        float size = base * 0.92f * scale;
        float px = size / 8f;

        // How it shows and goes: a hard cut either end, unless that's too much.
        float alpha = 1f;
        if (safe || shadow) alpha = Math.min(Math.min(1f, t / 4f), Math.min(1f, (s.duration - t) / 6f));

        // The jitter, once a tick (every three in Photosensitive mode), so it judders rather than blurs.
        long jolt = (long) (t / (safe ? 3f : 1f));
        Random r = new Random(s.seed * 31L + jolt);
        float shake = shadow ? 0.006f : safe ? 0.012f : insane ? 0.04f : 0.025f;
        float jx = (r.nextFloat() - 0.5f) * 2f * shake * size, jy = (r.nextFloat() - 0.5f) * 2f * shake * size;
        float cx = w / 2f + jx, cy = h / 2f + jy;
        boolean mouth = style == Fx.Face.MOUTH;
        float tall = mouth ? 10f : 8f;
        float x0 = cx - 4f * px, y0 = cy - tall / 2f * px;

        // The dark behind her, in at once.
        float back = Math.min(1f, (t + 0.5f) / 2.5f) * (shadow ? 0.7f : 0.9f) * alpha;
        FxDraw.rect(m, 0, 0, w, h, (int) (back * 255) << 24 | 0x050002);

        Identifier skin = StudentSkins.texture(s.a < 0 ? 0 : (int) s.a);
        int tint = shadow ? argb(alpha, 0x0C080A) : argb(alpha, 0xC84C4C);
        boolean tearing = !safe && !shadow && glitch(s, now) > 0f;
        if (tearing) {
            // Torn into rows, each slid its own way, with its red and its blue pulled apart.
            Random tr = new Random(s.seed + (long) (t / 1.5f) * 104729L);
            RenderSystem.blendFunc(GlStateManager.SrcFactor.SRC_ALPHA, GlStateManager.DstFactor.ONE);
            head(m, skin, x0 + px * 0.35f, y0, px, mouth, argb(alpha * 0.45f, 0xFF1020));
            head(m, skin, x0 - px * 0.35f, y0, px, mouth, argb(alpha * 0.35f, 0x20E0FF));
            RenderSystem.defaultBlendFunc();
            for (int row = 0; row < 8; row++) {
                float slide = tr.nextFloat() < 0.5f ? 0f : (tr.nextFloat() - 0.5f) * 2.2f * px;
                row(m, skin, x0 + slide, y0, px, mouth, row, tint);
            }
        } else {
            head(m, skin, x0, y0, px, mouth, tint);
        }

        // Her eyes: black right through, and a pinprick of white looking at you.
        if (!shadow) {
            int black = argb(alpha, 0x000000);
            FxDraw.rect(m, x0 + 0.85f * px, y0 + 4.6f * px, x0 + 3.15f * px, y0 + 7.1f * px, black);
            FxDraw.rect(m, x0 + 4.85f * px, y0 + 4.6f * px, x0 + 7.15f * px, y0 + 7.1f * px, black);
        }
        if (mouth) {
            // Her jaw dropped further than a jaw goes, and the corners pulled up.
            int black = argb(alpha, 0x000000);
            FxDraw.rect(m, x0 + 2.85f * px, y0 + 7.15f * px, x0 + 5.15f * px, y0 + 9.85f * px, black);
            FxDraw.rect(m, x0 + 3.3f * px, y0 + 7.7f * px, x0 + 4.7f * px, y0 + 9.4f * px, argb(alpha, 0x2A0004));
            FxDraw.rect(m, x0 + 1.7f * px, y0 + 6.95f * px, x0 + 3f * px, y0 + 7.3f * px, black);
            FxDraw.rect(m, x0 + 5f * px, y0 + 6.95f * px, x0 + 6.3f * px, y0 + 7.3f * px, black);
        }
        float pupil = (shadow ? 0.16f : 0.22f) * px;
        float wobble = insane ? 0.12f : 0.06f;
        Random pr = new Random(s.seed * 7L + jolt / 2);
        for (float ex : new float[]{2f, 6f}) {
            float ux = x0 + (ex + (pr.nextFloat() - 0.5f) * wobble) * px, uy = y0 + (5.95f + (pr.nextFloat() - 0.5f) * wobble) * px;
            FxDraw.rect(m, ux - pupil * 1.8f, uy - pupil * 1.8f, ux + pupil * 1.8f, uy + pupil * 1.8f, argb(alpha * 0.18f, 0xFFFFFF));
            FxDraw.rect(m, ux - pupil, uy - pupil, ux + pupil, uy + pupil, argb(alpha * (shadow ? 0.75f : 1f), 0xF8F2F2));
        }

        // Red round the edges, closing in.
        if (!shadow) FxDraw.vignette(m, w, h, 0.85f * alpha, 0x3A0004);
        FxDraw.rect(m, 0, 0, w, h, argb(alpha * (shadow ? 0.1f : 0.16f), 0x500008));
    }

    /** The whole head: the face, then the hat layer over it. In the MOUTH one the bottom row's stretched to three. */
    private static void head(Matrix4f m, Identifier skin, float x0, float y0, float px, boolean mouth, int tint) {
        for (int row = 0; row < 8; row++) row(m, skin, x0, y0, px, mouth, row, tint);
    }

    private static void row(Matrix4f m, Identifier skin, float x0, float y0, float px, boolean mouth, int row, int tint) {
        float top = y0 + row * px, bottom = top + (mouth && row == 7 ? 3f : 1f) * px;
        float v0 = FACE_V + row * PX, v1 = v0 + PX;
        FxDraw.tex(m, skin, x0, top, x0 + 8 * px, bottom, FACE_U, v0, FACE_U + 8 * PX, v1, tint);
        FxDraw.tex(m, skin, x0, top, x0 + 8 * px, bottom, HAT_U, v0, HAT_U + 8 * PX, v1, tint);
    }

    private static int argb(float alpha, int rgb) {
        return (int) (Math.max(0f, Math.min(1f, alpha)) * 255) << 24 | (rgb & 0xFFFFFF);
    }
}
