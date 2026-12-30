package com.kokuhaku.client.ui;

import net.minecraft.util.Util;

/**
 * A value that moves from one number to another over a set time, on the real
 * clock rather than the game's ticks, so it's just as smooth at 30 frames a
 * second as at 240 and carries on while the game's paused.
 *
 * <pre>
 * Anim fade = Anim.of(0f).to(1f, 400, Ease.OUT_CUBIC);   // from now
 * float a = fade.get();
 * fade.to(0f, 250, Ease.IN_CUBIC);                        // from wherever it's got to
 * </pre>
 */
public final class Anim {
    private float from, to;
    private long start, duration;
    private Ease.Fn ease = Ease.OUT_CUBIC;

    private Anim(float value) {
        from = to = value;
    }

    /** The clock everything in the kit runs on, in milliseconds. */
    public static long now() {
        return Util.getMeasuringTimeMs();
    }

    /** Sitting still at this value. */
    public static Anim of(float value) {
        return new Anim(value);
    }

    /** Heads for {@code target} from wherever it is now, taking {@code ms}. */
    public Anim to(float target, long ms, Ease.Fn ease) {
        return toAfter(target, 0, ms, ease);
    }

    /** The same, but waits {@code delayMs} before it starts moving. */
    public Anim toAfter(float target, long delayMs, long ms, Ease.Fn ease) {
        from = get();
        to = target;
        start = now() + delayMs;
        duration = Math.max(1, ms);
        this.ease = ease;
        return this;
    }

    /** Jumps straight there. */
    public Anim set(float value) {
        from = to = value;
        duration = 0;
        return this;
    }

    /** Where it is now. */
    public float get() {
        if (duration == 0) return to;
        float t = (now() - start) / (float) duration;
        if (t >= 1f) return to;
        if (t <= 0f) return from;
        return from + (to - from) * ease.at(t);
    }

    /** How far through the current move, 0 to 1, before easing. */
    public float progress() {
        if (duration == 0) return 1f;
        return Ease.clamp((now() - start) / (float) duration);
    }

    public float target() {
        return to;
    }

    public boolean done() {
        return progress() >= 1f;
    }

    /** How far through something that began at {@code since} (on {@link #now()}) and lasts {@code ms}, eased. */
    public static float since(long since, long ms, Ease.Fn ease) {
        return ease.at((now() - since) / (float) Math.max(1, ms));
    }

    /**
     * A value that chases a target, closing a fixed share of the gap each
     * second whatever the frame rate: for hovers and anything that follows the
     * mouse, where the target keeps changing. Call {@link #update} once a frame.
     */
    public static final class Follow {
        private float value;
        private final float speed;
        private long last = 0L;

        /** speed: roughly how many times a second it closes most of the gap. 8 to 14 feels quick. */
        public Follow(float value, float speed) {
            this.value = value;
            this.speed = speed;
        }

        public float update(float target) {
            long now = now();
            float dt = last == 0L ? 0f : Math.min(0.1f, (now - last) / 1000f);
            last = now;
            value += (target - value) * (1f - (float) Math.exp(-speed * dt));
            if (Math.abs(target - value) < 1e-4f) value = target;
            return value;
        }

        public float get() {
            return value;
        }

        public void snap(float to) {
            value = to;
        }
    }
}
