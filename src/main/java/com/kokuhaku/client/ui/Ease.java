package com.kokuhaku.client.ui;

/**
 * Easing curves: each takes how far through something is, 0 to 1, and gives
 * back how far along it should look. Anything outside 0 to 1 is clamped first,
 * so a progress that's overshot or not started yet is always safe to pass in.
 * The back and elastic ones go past 1 on purpose, for a little overshoot.
 */
public final class Ease {
    private Ease() {
    }

    /** A curve, so a tween can be handed whichever one it wants. */
    @FunctionalInterface
    public interface Fn {
        float at(float t);
    }

    public static final Fn LINEAR = Ease::linear, IN_QUAD = Ease::inQuad, OUT_QUAD = Ease::outQuad,
            IN_CUBIC = Ease::inCubic, OUT_CUBIC = Ease::outCubic, IN_OUT_CUBIC = Ease::inOutCubic,
            OUT_QUART = Ease::outQuart, IN_EXPO = Ease::inExpo, OUT_EXPO = Ease::outExpo, IN_OUT_EXPO = Ease::inOutExpo,
            IN_OUT_SINE = Ease::inOutSine, OUT_BACK = Ease::outBack, OUT_ELASTIC = Ease::outElastic,
            SMOOTH = Ease::smooth, OUT_BOUNCE = Ease::outBounce;

    public static float clamp(float t) {
        return t < 0f ? 0f : t > 1f ? 1f : t;
    }

    public static float linear(float t) {
        return clamp(t);
    }

    public static float inQuad(float t) {
        t = clamp(t);
        return t * t;
    }

    public static float outQuad(float t) {
        t = clamp(t);
        return 1f - (1f - t) * (1f - t);
    }

    public static float inCubic(float t) {
        t = clamp(t);
        return t * t * t;
    }

    public static float outCubic(float t) {
        float u = 1f - clamp(t);
        return 1f - u * u * u;
    }

    public static float inOutCubic(float t) {
        t = clamp(t);
        return t < 0.5f ? 4f * t * t * t : 1f - (float) Math.pow(-2f * t + 2f, 3) / 2f;
    }

    public static float outQuart(float t) {
        float u = 1f - clamp(t);
        return 1f - u * u * u * u;
    }

    public static float inExpo(float t) {
        t = clamp(t);
        return t == 0f ? 0f : (float) Math.pow(2, 10 * t - 10);
    }

    public static float outExpo(float t) {
        t = clamp(t);
        return t == 1f ? 1f : 1f - (float) Math.pow(2, -10 * t);
    }

    public static float inOutExpo(float t) {
        t = clamp(t);
        if (t == 0f || t == 1f) return t;
        return t < 0.5f ? (float) Math.pow(2, 20 * t - 10) / 2f : (2f - (float) Math.pow(2, -20 * t + 10)) / 2f;
    }

    public static float inOutSine(float t) {
        return (float) (-(Math.cos(Math.PI * clamp(t)) - 1) / 2);
    }

    /** Slow at both ends: smoothstep. */
    public static float smooth(float t) {
        t = clamp(t);
        return t * t * (3f - 2f * t);
    }

    /** Goes a touch past and settles back. */
    public static float outBack(float t) {
        t = clamp(t);
        float c1 = 1.70158f, c3 = c1 + 1f;
        float u = t - 1f;
        return 1f + c3 * u * u * u + c1 * u * u;
    }

    /** A spring: past, back, past a little less, still. */
    public static float outElastic(float t) {
        t = clamp(t);
        if (t == 0f || t == 1f) return t;
        return (float) (Math.pow(2, -10 * t) * Math.sin((t * 10 - 0.75) * (2 * Math.PI / 3)) + 1);
    }

    public static float outBounce(float t) {
        t = clamp(t);
        float n1 = 7.5625f, d1 = 2.75f;
        if (t < 1f / d1) return n1 * t * t;
        if (t < 2f / d1) return n1 * (t -= 1.5f / d1) * t + 0.75f;
        if (t < 2.5f / d1) return n1 * (t -= 2.25f / d1) * t + 0.9375f;
        return n1 * (t -= 2.625f / d1) * t + 0.984375f;
    }

    /** Up and back down again over the same 0 to 1: 0 at both ends, 1 in the middle. For a squash or a pulse. */
    public static float bump(float t) {
        return (float) Math.sin(Math.PI * clamp(t));
    }

    public static float lerp(float t, float from, float to) {
        return from + (to - from) * t;
    }
}
