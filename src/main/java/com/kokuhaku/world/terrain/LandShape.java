package com.kokuhaku.world.terrain;

import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.noise.SimplexNoiseSampler;
import net.minecraft.util.math.random.Random;

/**
 * The shape of the land round Chinetsu, and nothing else: how high it is anywhere, where the sea starts, where the
 * snow lies. Kept apart from the blocks so it can be worked out, and looked at, without the rest of the game.
 */
public final class LandShape {
    static final int GRADE = ChinetsuTerrain.GRADE, SEA = ChinetsuTerrain.SEA;
    /** How far from the map the land takes to leave the map's level, in blocks. */
    private static final double BLEND = 14;
    /** The ski run down from the real mountains: kept clear and level where it crosses the new land. */
    private static final double SKI_TOP_X = -291, SKI_TOP_Z = -621, SKI_HUT_X = -462, SKI_HUT_Z = -204, SKI_HALF_WIDTH = 30;

    final SimplexNoiseSampler massifs, continent, hills, ridges, detail, coastLine, cliffs, stacks, strata, patches, paddies, kinds, cherries, bamboo, snowLine;

    public LandShape(long seed) {
        Random r = Random.create(seed);
        massifs = new SimplexNoiseSampler(r);
        continent = new SimplexNoiseSampler(r);
        hills = new SimplexNoiseSampler(r);
        ridges = new SimplexNoiseSampler(r);
        detail = new SimplexNoiseSampler(r);
        coastLine = new SimplexNoiseSampler(r);
        cliffs = new SimplexNoiseSampler(r);
        stacks = new SimplexNoiseSampler(r);
        strata = new SimplexNoiseSampler(r);
        patches = new SimplexNoiseSampler(r);
        paddies = new SimplexNoiseSampler(r);
        kinds = new SimplexNoiseSampler(r);
        cherries = new SimplexNoiseSampler(r);
        bamboo = new SimplexNoiseSampler(r);
        snowLine = new SimplexNoiseSampler(r);
    }


    static double fbm(SimplexNoiseSampler n, double x, double z, int octaves) {
        double sum = 0, amp = 1, norm = 0;
        for (int o = 0; o < octaves; o++) {
            sum += n.sample(x, z) * amp;
            norm += amp;
            amp *= 0.5;
            x *= 2.03;
            z *= 2.03;
        }
        return sum / norm;
    }

    /** Sharp crests and soft valleys: what mountain ridges look like from a distance. 0..1. */
    private static double ridged(SimplexNoiseSampler n, double x, double z, int octaves) {
        double sum = 0, amp = 1, norm = 0, weight = 1;
        for (int o = 0; o < octaves; o++) {
            double v = 1 - Math.abs(n.sample(x, z));
            v *= v * weight;
            weight = MathHelper.clamp(v * 1.6, 0, 1);
            sum += v * amp;
            norm += amp;
            amp *= 0.5;
            x *= 2.1;
            z *= 2.1;
        }
        return sum / norm;
    }

    static double smooth(double from, double to, double v) {
        double t = MathHelper.clamp((v - from) / (to - from), 0, 1);
        return t * t * (3 - 2 * t);
    }

    /** Above 0 is sea, and the further above, the deeper. The coast runs east to west a little south of the railway. */
    double seaward(int x, int z) {
        // Bays and points along it, and smaller coves in those.
        return (z - 200) / 110.0 + 0.3 * fbm(continent, x / 520.0, z / 520.0, 3) + 0.32 * fbm(coastLine, x / 150.0, z / 150.0, 3)
                + 0.1 * fbm(coastLine, x / 40.0 + 91, z / 40.0, 2);
    }

    double skiClear(int x, int z) {
        if (!TownMask.current().mountains) return 0;
        double vx = SKI_HUT_X - SKI_TOP_X, vz = SKI_HUT_Z - SKI_TOP_Z;
        double t = MathHelper.clamp(((x - SKI_TOP_X) * vx + (z - SKI_TOP_Z) * vz) / (vx * vx + vz * vz), 0, 1);
        double dx = x - (SKI_TOP_X + vx * t), dz = z - (SKI_TOP_Z + vz * t);
        return 1 - smooth(SKI_HALF_WIDTH * 0.6, SKI_HALF_WIDTH, Math.sqrt(dx * dx + dz * dz));
    }

    /** The ground's height here, as a fraction of a block. */
    double height(int x, int z) {
        TownMask mask = TownMask.current();
        double d = mask.distance(x, z);
        double c = fbm(continent, x / 520.0, z / 520.0, 3);
        double hill = fbm(hills, x / 120.0, z / 120.0, 4);
        double fine = fbm(detail, x / 26.0, z / 26.0, 2);
        double ridge = ridged(ridges, x / 190.0, z / 190.0, 5);
        // Gentle round the town; the mountains stand back from it, but not so far you can't see them.
        double rise = smooth(6, 120, d), far = smooth(20, 230, d);
        // Where the mountains stand: whole massifs, with valleys between them, and more of them the further out.
        double bulk = smooth(0.32, 0.8, 0.5 + 0.5 * fbm(massifs, x / 320.0, z / 320.0, 3) + 0.12 * c + 0.22 * smooth(150, 650, d));
        // A massif rises in a body, and its ridges stand up sharp along the top of it.
        double peaks = bulk * (30 + 160 * bulk * (0.3 + 0.7 * ridge)) + (1 - bulk) * 14 * hill;
        double land = GRADE + rise * (6 + 10 * hill + 2.2 * fine) + far * peaks;

        double coast = seaward(x, z);
        double cliffy = smooth(-0.15, 0.35, fbm(cliffs, x / 150.0, z / 150.0, 2));
        // Headlands: the land lifts towards the edge where the coast is rocky, so it ends in a drop.
        land += cliffy * 16 * smooth(-0.4, -0.03, coast) * rise;
        double sea = SEA - 2 - 24 * smooth(0, 0.9, coast) + 2 * fine;
        double width = 0.2 - 0.17 * cliffy;
        double h = MathHelper.lerp(smooth(-width, width, coast), land, sea);
        if (coast > 0.03 && coast < 0.45 && cliffy > 0.2) {
            // Stacks: rock left standing when the cliff went back.
            // Broad and flat-topped, sheer-sided, a few of them, with grass on top where the gulls don't get it.
            // They rise off the sea floor, so the small ones are rocks awash and only the hearts of the big ones stand tall.
            double s = fbm(stacks, x / 60.0, z / 60.0, 3);
            if (s > 0.3) h = Math.max(h, h + (SEA + 6 + 9 * cliffy + fine - h) * smooth(0.3, 0.42, s));
        }
        double ski = skiClear(x, z);
        if (ski > 0) h = MathHelper.lerp(ski, h, GRADE + 0.4 * fine);
        return MathHelper.lerp(smooth(0, BLEND, d), GRADE, h);
    }

    int top(int x, int z) {
        return (int) Math.floor(height(x, z));
    }

    /** 0 in a clearing, 1 in the thick of the woods: meadows open up here and there, more of them lower down. */
    double woods(int x, int z, int y) {
        // The mountainsides are wooded nearly to the top; the clearings are lower down, by the fields.
        double open = fbm(patches, x / 140.0 + 300, z / 140.0, 2) - (y > 50 ? 0.2 : 0);
        return smooth(-0.35, 0.05, open);
    }

    int snowLine(int x, int z) {
        return 150 + (int) (12 * snowLine.sample(x / 90.0, z / 90.0));
    }

    /** Where paddies go: flat, low, not too near the town and not by the sea. */
    boolean paddyLand(int x, int z, int top, double d) {
        if (d < 8 || d > 150 || top < GRADE || top > GRADE + 30) return false;
        if (seaward(x, z) > -0.3 || skiClear(x, z) > 0) return false;
        return fbm(paddies, x / 95.0, z / 95.0, 2) > 0.14;
    }
}
