package com.kokuhaku.client.fx;

import com.kokuhaku.game.Fx;

/** One step of a screen effect as the client plays it: what the server sent, put on the client's own clock. */
final class FxStep {
    final int kind, duration, color, flags;
    final Fx.Ease ease;
    final float a, b, c;
    final double x, y, z;
    final String text;
    /** When it starts, on ScreenFx's clock (ticks). */
    final float start;
    /** For anything that wants its own random numbers: the same every frame, different for every step. */
    final long seed;

    /** Whatever it captured when it started: the fade's or the bars' starting point, the head's turn. */
    boolean started, suppressed;
    int fromColor;
    float fromAmount, fromYaw, fromPitch;

    FxStep(Fx.Step s, float base, long seed) {
        this.kind = s.kind();
        this.duration = Math.max(1, s.duration());
        this.color = s.color();
        this.flags = s.flags();
        this.ease = Fx.Ease.of(s.ease());
        this.a = s.a();
        this.b = s.b();
        this.c = s.c();
        this.x = s.x();
        this.y = s.y();
        this.z = s.z();
        this.text = s.text();
        this.start = base + s.start();
        this.seed = seed;
    }

    /** Ticks since it started, which may be less than nothing. */
    float time(float now) {
        return now - start;
    }

    /** 0..1 through it. */
    float progress(float now) {
        return Math.max(0f, Math.min(1f, (now - start) / duration));
    }

    boolean active(float now) {
        float t = now - start;
        return t >= 0f && t < duration;
    }

    float end() {
        return start + duration;
    }

    /** In over the first ticks and out over the last, smoothly; 0 outside it. */
    float envelope(float now, float in, float out) {
        float t = now - start;
        if (t < 0f || t >= duration) return 0f;
        float e = 1f;
        if (in > 0f) e = Math.min(e, t / in);
        if (out > 0f) e = Math.min(e, (duration - t) / out);
        e = Math.max(0f, Math.min(1f, e));
        return e * e * (3f - 2f * e);
    }
}
