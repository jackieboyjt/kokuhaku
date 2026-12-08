package com.kokuhaku.world.terrain;

import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.noise.SimplexNoiseSampler;
import net.minecraft.util.math.random.Random;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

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

    final SimplexNoiseSampler massifs, continent, hills, ridges, detail, coastLine, cliffs, stacks, strata, patches, paddies, kinds, cherries, bamboo, snowLine, rivers;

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
        rivers = new SimplexNoiseSampler(r);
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
    public double seaward(int x, int z) {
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

    /** The ground's height here, as a fraction of a block: the lie of the land, levelled where the hamlets and the paths are. */
    public double height(int x, int z) {
        return country().shape(x, z, baseHeight(x, z));
    }

    /** The ground's height as the land lies, before anyone levelled a yard or a path into it. */
    double baseHeight(int x, int z) {
        TownMask mask = TownMask.current();
        return meetTown(mask, x, z, mask.distance(x, z), natural(x, z));
    }

    private volatile Country country;

    /** The hamlets and the paths between them, for the town the land is round now. */
    public Country country() {
        Country c = country;
        TownMask mask = TownMask.current();
        if (c != null && c.mask == mask) return c;
        synchronized (this) {
            c = country;
            if (c == null || c.mask != mask) {
                c = new Country(this, mask);
                country = c;
            }
        }
        return c;
    }

    /** The height the land would have here if the town weren't there to meet. */
    private double natural(int x, int z) {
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
        // Rivers wind down out of the hills to the sea, at the sea's own level, in valleys of their own: wide and
        // gentle in the low ground, a gorge where they've cut down through a hill. They stay clear of the town and
        // of the mountains proper, so they rise out of the hills and end there.
        // Not everywhere: some stretches of country have a river and some don't.
        double reach = smooth(18, 44, d) * (1 - smooth(SEA + 50, SEA + 90, land)) * smooth(-0.15, 0.1, fbm(rivers, x / 700.0 + 500, z / 700.0, 2));
        if (reach > 0) {
            double river = riverDistance(x, z);
            // Full strength over nearly all its length, so it holds water the whole way, and only tails off at its head.
            double full = smooth(0.1, 0.35, reach);
            double bed = 3.5 + 1.5 * fine, valley = bed + 6 + 0.6 * MathHelper.clamp(land - SEA, 0, 80);
            land = MathHelper.lerp(0.95 * full * (1 - smooth(bed, valley, river)), land, SEA + 2 + fine);
            land = MathHelper.lerp(full * (1 - smooth(bed - 1.5, bed + 0.5, river)), land, SEA - 1 - 2.5 * (1 - smooth(0, bed, river)));
        }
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
        // Out at the edge of it all: islands in the bay, and the ring of mountains round the land.
        h = Horizon.islands(this, x, z, d, h, coast);
        h = Horizon.raise(this, x, z, d, h, coast);
        double ski = skiClear(x, z);
        if (ski > 0) h = MathHelper.lerp(ski, h, GRADE + 0.4 * fine);
        return h;
    }

    /** How gently the land comes away from the town's edge: blocks out for each block of height it has to make up. */
    private static final double BANK = 1.5, BANK_MAX = 88;
    /** How high each terrace is, where a bank's been terraced. */
    static final int TERRACE = 4;

    /**
     * The land coming away from the town. Where the map meets it, it's the map's own height there, so there's no step;
     * from there it takes as far as it needs to reach its own height, so where the map ends on a hill the hill runs
     * on out and down into the country as a bank. A high bank, and some lower ones, are stepped into terraces, each
     * held up by a stone wall.
     */
    private double meetTown(TownMask mask, int x, int z, double d, double h) {
        if (d >= BANK_MAX) return h;
        double edge = mask.edgeLevel(x, z);
        if (Double.isNaN(edge)) edge = GRADE;
        double gap = Math.abs(edge - h), reach = Math.min(BANK_MAX, BLEND + BANK * gap);
        double out = MathHelper.lerp(smooth(0, reach, d), edge, h);
        double terraced = terraces(x, z, gap) * (1 - smooth(0.7 * reach, reach, d));
        // A path out of town goes up and down the bank on a ramp, through the walls.
        if (terraced > 0) terraced *= smooth(2, 5, mask.trailDistance(x, z));
        if (terraced > 0) {
            // The walls follow the lie of the land, but not ruler-straight: each was built where the ground let it be.
            // Never by the town itself, though, which the top terrace always meets level.
            double drop = edge - out;
            drop += 1.8 * smooth(1, 4, Math.abs(drop)) * detail.sample(x / 21.0 + 50, z / 21.0 - 50);
            double step = TERRACE * Math.floor(drop / TERRACE + 0.5);
            out = MathHelper.lerp(terraced, out, edge - step);
        }
        return out;
    }

    /** 0 where a bank from the town is left to slope, 1 where it's stepped: all the high ones, and some lower. */
    private double terraces(int x, int z, double gap) {
        if (gap < 5) return 0;
        double some = smooth(-0.25, 0.15, cliffs.sample(x / 110.0 + 300, z / 110.0 - 200));
        return smooth(5, 10, gap) * Math.max(some, smooth(14, 22, gap));
    }

    /** How far to the middle of the nearest path out of town, in blocks. */
    public double trail(int x, int z) {
        return Math.min(TownMask.current().trailDistance(x, z), country().wayDistance(x, z));
    }

    /**
     * Whether here's on a bank between the town and the land round it, a real one, a few blocks high at the least:
     * there a drop is a stone wall rather than a crag.
     */
    public boolean townBank(int x, int z) {
        TownMask mask = TownMask.current();
        double d = mask.distance(x, z);
        if (d >= BANK_MAX || seaward(x, z) > -0.2) return false;
        double edge = mask.edgeLevel(x, z);
        if (Double.isNaN(edge)) return false;
        double gap = Math.abs(edge - natural(x, z));
        return gap >= 3 && d < Math.min(BANK_MAX, BLEND + BANK * gap);
    }

    private double riverNoise(double x, double z) {
        // Drawn out north to south, so they mostly run from the hills down to the sea rather than along it.
        return fbm(rivers, x / 480.0, z / 1000.0, 3) + 0.04 * fbm(detail, x / 60.0 + 40, z / 60.0, 2);
    }

    /** About how many blocks to the middle of the nearest river: the noise's distance from its zero, over how fast it's changing. */
    public double riverDistance(int x, int z) {
        double n = riverNoise(x, z);
        double gx = (riverNoise(x + 1.5, z) - riverNoise(x - 1.5, z)) / 3, gz = (riverNoise(x, z + 1.5) - riverNoise(x, z - 1.5)) / 3;
        return Math.abs(n) / Math.max(1e-5, Math.sqrt(gx * gx + gz * gz));
    }

    /** The top block's height: the land's own, or a paddy's level where the fields have been made. */
    public int top(int x, int z) {
        Field f = field(x, z);
        return f != null ? f.level() : (int) Math.floor(height(x, z));
    }

    /** The top block's height as the land lies, with its fields but before the hamlets and the paths between them. */
    int baseTop(int x, int z) {
        Field f = field(x, z, false);
        return f != null ? f.level() : (int) Math.floor(baseHeight(x, z));
    }

    /** 0 in a clearing, 1 in the thick of the woods: meadows open up here and there, more of them lower down. */
    public double woods(int x, int z, int y) {
        // The mountainsides are wooded nearly to the top; the clearings are lower down, by the fields.
        double open = fbm(patches, x / 140.0 + 300, z / 140.0, 2) - (y > 50 ? 0.2 : 0);
        return smooth(-0.35, 0.05, open);
    }

    int snowLine(int x, int z) {
        return 150 + (int) (12 * snowLine.sample(x / 90.0, z / 90.0));
    }

    /** Where paddies go: low gentle ground, not too near the town, not by the sea or a river. */
    boolean paddyLand(int x, int z, int top, double d) {
        if (d < 10 || d > 220 || top < GRADE || top > GRADE + 34) return false;
        if (seaward(x, z) > -0.3 || skiClear(x, z) > 0 || riverDistance(x, z) < 25) return false;
        return fbm(paddies, x / 95.0, z / 95.0, 2) > -0.05;
    }

    // ------------------------------------------------------------------ the paddy fields

    /** How far apart the middles of the fields are, in blocks. */
    private static final double FIELD = 15;

    /**
     * One paddy field, or the patch of ground where one might have been. The fields are cells round scattered
     * middles, so they come in all shapes, and each is dug level at the height of the ground in its middle,
     * so they step down a hillside in terraces.
     */
    private record Cell(double x, double z, boolean paddy, int level, int hash) {
    }

    /** What's at a spot in the fields: the level of the water (or of the top of the bank), and which field. */
    public record Field(int level, boolean bank, int hash, boolean walked) {
        public boolean rowsAlongX() {
            return (hash & 1) == 0;
        }

        /** Left to stand in water this year, with nothing planted. */
        public boolean fallow() {
            return Math.floorMod(hash >> 3, 7) == 0;
        }

        /** A bank people walk along, worn to a path. */
        public boolean path() {
            return walked || Math.floorMod(hash >> 6, 3) == 0;
        }
    }

    private final Map<Long, Cell> cells = new ConcurrentHashMap<>();

    private static int hash(int i, int j) {
        int h = i * 0x27d4eb2d ^ j * 0x165667b1 ^ 0x5bd1e995;
        h ^= h >>> 15;
        h *= 0x85ebca6b;
        h ^= h >>> 13;
        h *= 0xc2b2ae35;
        return h ^ h >>> 16;
    }

    private Cell cell(int i, int j) {
        long key = (long) i << 32 ^ j & 0xffffffffL;
        Cell c = cells.get(key);
        if (c != null) return c;
        int h = hash(i, j);
        double cx = (i + 0.5 + 0.85 * ((h & 0xff) / 255.0 - 0.5)) * FIELD, cz = (j + 0.5 + 0.85 * ((h >>> 8 & 0xff) / 255.0 - 0.5)) * FIELD;
        int x = (int) Math.floor(cx), z = (int) Math.floor(cz);
        double middle = baseHeight(x, z);
        boolean paddy = paddyLand(x, z, (int) Math.floor(middle), TownMask.current().distance(x, z));
        if (paddy) {
            // Only where the ground's gentle enough to level a field without a cliff at one end.
            double lo = middle, hi = middle;
            for (int[] o : new int[][]{{-8, 0}, {8, 0}, {0, -8}, {0, 8}, {-6, -6}, {6, 6}, {-6, 6}, {6, -6}}) {
                double v = baseHeight(x + o[0], z + o[1]);
                lo = Math.min(lo, v);
                hi = Math.max(hi, v);
            }
            paddy = hi - lo <= 6 && lo > SEA + 0.5;
        }
        c = new Cell(cx, cz, paddy, (int) Math.floor(middle), h);
        if (cells.size() > 60000) cells.clear();
        cells.put(key, c);
        return c;
    }

    /**
     * The field at a spot, or null off the fields. A field's edge is a bank a block above the higher of the two
     * fields it parts, all the way round, so the water stays where it is: a spot in the water is always more than
     * a block from any other field, so whatever is next to it is the same water or its own bank.
     */
    public Field field(int x, int z) {
        return field(x, z, true);
    }

    /** The field at a spot; with the hamlets and the paths between them, or as the land lay before them. */
    Field field(int x, int z, boolean settled) {
        double path = TownMask.current().trailDistance(x, z);
        if (settled) {
            Country c = country();
            if (c.settled(x, z, 3)) return null;
            path = Math.min(path, c.wayDistance(x, z));
        }
        int i = (int) Math.floor(x / FIELD), j = (int) Math.floor(z / FIELD);
        Cell best = null, second = null;
        double b = Double.MAX_VALUE, s = Double.MAX_VALUE;
        for (int di = -2; di <= 2; di++) {
            for (int dj = -2; dj <= 2; dj++) {
                Cell c = cell(i + di, j + dj);
                double dx = x + 0.5 - c.x(), dz = z + 0.5 - c.z(), dd = Math.sqrt(dx * dx + dz * dz);
                if (dd < b) {
                    second = best;
                    s = b;
                    best = c;
                    b = dd;
                } else if (dd < s) {
                    second = c;
                    s = dd;
                }
            }
        }
        if (!best.paddy()) return null;
        boolean bank = s - b < 2.4;
        // A path out of town crosses the fields on a bank of its own.
        if (!bank && path < 1.5) return new Field(best.level() + 1, true, best.hash(), true);
        if (!bank) return new Field(best.level(), false, best.hash(), false);
        int level = second.paddy() ? Math.max(best.level(), second.level()) : best.level();
        return new Field(level + 1, true, best.hash(), path < 1.5);
    }
}
