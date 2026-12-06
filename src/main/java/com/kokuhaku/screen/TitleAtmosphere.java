package com.kokuhaku.screen;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.math.RotationAxis;

/**
 * What's drawn over her room behind the main menu: the cold of the moon from
 * the window, the warm flicker of the candle, dust turning in the light, a
 * few petals that have got in from somewhere, and the dark closing in round
 * the edges. Nothing here is stored: every speck's place is worked out from
 * the clock, so it costs nothing to keep and never runs out.
 */
final class TitleAtmosphere {
    private static final int DUST = 46, PETALS = 14;

    private TitleAtmosphere() {
    }

    /** A steady pseudo-random number from 0 to 1 for speck {@code i}, different for each {@code salt}. */
    private static float hash(int i, int salt) {
        long h = i * 0x9E3779B97F4A7C15L + salt * 0xC2B2AE3D27D4EB4FL;
        h ^= h >>> 31;
        h *= 0xBF58476D1CE4E5B9L;
        h ^= h >>> 29;
        return (h & 0xFFFFFF) / (float) 0x1000000;
    }

    /** The candle never burns quite even: a few waves on top of each other. */
    static float flicker(double t) {
        double f = Math.sin(t * 7.3) * 0.35 + Math.sin(t * 13.1 + 1.7) * 0.2 + Math.sin(t * 2.3) * 0.3;
        return (float) (0.8 + f * 0.25);
    }

    /** The light in the room: moonlight cold from the upper left, candlelight warm from the right. */
    static void light(DrawContext context, int width, int height, double t) {
        float candle = flicker(t);
        // The moon through the window, behind her.
        Ui.glow(context, width * 0.30f, height * 0.18f, width * 0.42f, height * 0.55f, 0x1C6E8CC8);
        // The candle on the desk.
        Ui.glow(context, width * 0.69f, height * 0.56f, width * 0.36f * (0.95f + candle * 0.05f), height * 0.55f,
                ((int) (0x30 * candle) << 24) | 0xFF8A3C);
        Ui.glow(context, width * 0.69f, height * 0.56f, width * 0.12f, height * 0.18f, ((int) (0x22 * candle) << 24) | 0xFFC070);
        // A dull red over everything at the bottom, as if the floor's soaking something up.
        context.fillGradient(0, height * 2 / 3, width, height, 0x00200008, 0x38200008);
    }

    /** Dust hanging in the air, drifting up slowly and catching the light now and then. */
    static void dust(DrawContext context, int width, int height, double t, float alpha) {
        for (int i = 0; i < DUST; i++) {
            float speed = 4f + hash(i, 1) * 7f;
            float x = (hash(i, 2) * width + (float) Math.sin(t * 0.3 + i) * 14f) % width;
            float y = height - (float) ((hash(i, 3) * height + t * speed) % (height + 20)) + 10;
            float twinkle = 0.5f + 0.5f * (float) Math.sin(t * (0.6 + hash(i, 4)) + i * 1.7);
            // Brighter over on the candle's side.
            float warm = Math.max(0f, (x / width - 0.4f) / 0.6f);
            int a = (int) ((18 + 70 * twinkle * (0.35f + 0.65f * warm)) * alpha);
            if (a < 4) continue;
            int color = Ui.lerpColor(0xFFC8D0E8, 0xFFFFD8A0, warm);
            int size = hash(i, 5) > 0.85f ? 2 : 1;
            context.fill((int) x, (int) y, (int) x + size, (int) y + size, (a << 24) | (color & 0xFFFFFF));
        }
    }

    /** A few pale petals, turning over as they fall and drifting with a draught from the window. */
    static void petals(DrawContext context, int width, int height, double t, float alpha, float scale) {
        var m = context.getMatrices();
        for (int i = 0; i < PETALS; i++) {
            float fall = 9f + hash(i, 6) * 10f;
            float cycle = (height + 40) / fall;
            double life = (t + hash(i, 7) * cycle) % cycle;
            float y = (float) (life * fall) - 20;
            float x = (hash(i, 8) * 1.2f - 0.1f) * width + (float) life * 11f + (float) Math.sin(life * 0.9 + i) * 18f;
            if (x < -10 || x > width + 10) continue;
            float spin = (float) (life * (40 + hash(i, 9) * 60) + i * 40);
            float turn = (float) Math.cos(life * (1.2 + hash(i, 10)) + i);
            float size = (0.6f + hash(i, 11) * 0.5f) * scale;
            // Fainter towards the bottom, so none of them pile up over the buttons.
            float fade = Math.min(1f, (float) life * 0.8f) * (1f - Math.max(0f, (y / height - 0.7f) / 0.3f));
            int a = (int) (150 * alpha * fade * (0.5f + 0.5f * Math.abs(turn)));
            if (a < 4) continue;
            m.push();
            m.translate(x, y, 0);
            m.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(spin));
            m.scale(size * Math.max(0.25f, Math.abs(turn)), size, 1f);
            // Long and narrow, pointed at both ends, with a deeper pink where it joined the flower.
            context.fill(-3, -1, 3, 1, (a << 24) | 0xF2B4C4);
            context.fill(-2, -2, 2, 2, (a << 24) | 0xF2B4C4);
            context.fill(-3, -1, -1, 1, ((a * 3 / 4) << 24) | 0xD87890);
            m.pop();
        }
    }
}
