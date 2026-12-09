package com.kokuhaku.world.terrain;

import net.minecraft.util.math.MathHelper;

/**
 * Where the country ends. Nothing is ever seen to stop: on the land sides the hills climb into a ring of high
 * mountains, cliff over cliff of bare rock with snow on top, and to the south the sea goes on past the last islands
 * into the haze. Somewhere out on the slopes of the ring, or out at sea, you're turned back; the ground itself does
 * most of it, since nobody can climb a cliff they can't jump up.
 *
 * Everything is measured from the map: how far a spot is from the nearest chunk of it, so the ring follows the map
 * round, whether the mountains came with it or not.
 */
public final class Horizon {
    /** Where the foothills of the ring start, in blocks from the map. Nothing else is built past this. */
    public static final double INNER = 400;
    /** How far it takes the ring to climb to its full height. */
    static final double RISE = 170;
    /** How far past the start of the ring you're told to go back, and how far before you're gently walked back. */
    public static final double TURN_BACK = INNER + 30, PUSH_BACK = INNER + 90;
    /** Out at sea, where the islands are, and where the water's too far out. */
    static final double ISLANDS_FROM = 90;
    public static final double SEA_TURN_BACK = INNER + 20, SEA_PUSH_BACK = INNER + 70;

    private Horizon() {
    }

    /** Whether here's well clear of the ring: anywhere this says yes has the land as it would have been without it. */
    public static boolean safe(int x, int z) {
        return TownMask.current().distance(x, z) < INNER - 20;
    }

    /** 0 short of the ring, rising to 1 where it's at its full height. */
    static double ring(double d) {
        return LandShape.smooth(INNER, INNER + RISE, d);
    }

    /**
     * The land with the ring over it. Only ever higher than it was. The ring's lower slopes are stepped into ledges a
     * few blocks high, every one a cliff, so there's no walking up it; the top is a jagged crest, high enough for
     * snow all year, with saddles here and there between the peaks.
     */
    static double raise(LandShape l, int x, int z, double d, double h, double coast) {
        double r = ring(d);
        if (r <= 0) return h;
        // It dies away where the land does: at the coast it ends in headlands, and leaves the sea open.
        double landward = 1 - LandShape.smooth(-0.32, -0.02, coast);
        if (landward <= 0) return h;
        double crest = 225 + 60 * ridgedSample(l, x, z) + 6 * l.detail.sample(x / 17.0, z / 17.0);
        double up = MathHelper.lerp(r * r * (3 - 2 * r) * 0.35 + 0.65 * r, h, Math.max(h, crest));
        // Ledges: each one a cliff, a little off level so they don't look laid out with a ruler.
        double step = 4.5 + 1.5 * l.detail.sample(x / 70.0 + 31, z / 70.0 - 17);
        double tilt = 2.2 * l.detail.sample(x / 45.0 - 13, z / 45.0 + 29);
        double q = Math.floor((up + tilt) / step) * step - tilt;
        double ledges = MathHelper.lerp(0.22, q, up);
        up = MathHelper.lerp(LandShape.smooth(0.04, 0.2, r), up, ledges);
        return Math.max(h, MathHelper.lerp(landward, h, up));
    }

    private static double ridgedSample(LandShape l, int x, int z) {
        double v = 1 - Math.abs(l.ridges.sample(x / 230.0 + 400, z / 230.0));
        double w = 1 - Math.abs(l.ridges.sample(x / 90.0 - 70, z / 90.0 + 300));
        return 0.7 * v * v + 0.3 * w * w;
    }

    /**
     * Islands out in the bay: a few high rocky ones, sheer to the water with pines on top, far enough out that they
     * stand in the haze. Above the sea floor's height wherever there's one, otherwise the sea floor as it was.
     */
    static double islands(LandShape l, int x, int z, double d, double h, double coast) {
        if (coast < 0.9 || d < ISLANDS_FROM) return h;
        double n = LandShape.fbm(l.stacks, x / 300.0 + 900, z / 300.0 - 400, 3) + 0.05 * l.detail.sample(x / 30.0, z / 30.0);
        // Fewer the nearer in, so the bay itself stays open.
        double rim = 0.5 + 0.12 * (1 - LandShape.smooth(ISLANDS_FROM, ISLANDS_FROM + 60, d));
        if (n < rim) return h;
        double body = LandShape.smooth(rim, rim + 0.05, n), top = LandShape.SEA + 14 + 70 * LandShape.smooth(rim, rim + 0.3, n);
        return Math.max(h, MathHelper.lerp(body, h, top + 3 * l.detail.sample(x / 11.0, z / 11.0)));
    }
}
