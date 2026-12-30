package com.kokuhaku.world.terrain;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.StairsBlock;
import net.minecraft.block.WallSignBlock;
import net.minecraft.block.entity.SignBlockEntity;
import net.minecraft.block.entity.SignText;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtOps;
import net.minecraft.text.Text;
import net.minecraft.util.DyeColor;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.StructureWorldAccess;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The people of the country round Chinetsu: the hamlets out in it, and the paths that join them to each other and to
 * the town. Worked out once for the town the land is round, the same every run.
 *
 * Each hamlet sits on yards levelled into the hillside, a stone wall where one yard steps down to the next, and the
 * land eases back to its own lie round them. The paths are graded along their length the way a path worn over
 * years is: they smooth out the bumps, cut a little into a rise and build up a little over a dip, take a hillside
 * in stone steps where it's too steep to walk up, and cross a river on a bridge. Where one path meets another
 * there's a signpost.
 */
public final class Country {
    static final int SEA = ChinetsuTerrain.SEA;
    /** How far a path's grading reaches out to either side of it, and how wide its levelled bed is. In blocks. */
    private static final double WAY_REACH = 6, WAY_BED = 1.3;
    /** A path never climbs faster than this, blocks up for each along; where it climbs faster than STEEP it's steps. */
    private static final double MAX_GRADE = 0.9, STEEP = 0.42;
    private static final int CELL = 8;

    final TownMask mask;
    final LandShape land;
    final List<Pad> pads = new ArrayList<>();
    final List<Way> ways = new ArrayList<>();
    final List<Hamlets.Hamlet> hamlets = new ArrayList<>();
    private final Map<Long, int[]> wayIndex = new HashMap<>();
    private final Map<Long, int[]> padIndex = new HashMap<>();
    /** How long it took to lay everything out, in ms. */
    public final long millis;

    /** A yard levelled into the land: its top block is at level, and the land blends back from it over skirt blocks. */
    record Pad(int x0, int z0, int x1, int z1, int level, double skirt) {
        double outside(double x, double z) {
            double dx = Math.max(0, Math.max(x0 - x, x - (x1 + 1))), dz = Math.max(0, Math.max(z0 - z, z - (z1 + 1)));
            return Math.sqrt(dx * dx + dz * dz);
        }
    }

    /**
     * A path: its middle every block along, and at each of those the level of its top block (as a fraction, rounded
     * down for the block), whether it's on a bridge there, and whether it's steps.
     */
    static final class Way {
        final String name;
        final String fromSign, toSign;
        final double[] xs, zs, level;
        final boolean[] bridge, steep;
        final boolean signAtStart, signAtEnd;

        Way(String name, String fromSign, String toSign, double[] xs, double[] zs, boolean signAtStart, boolean signAtEnd) {
            this.name = name;
            this.fromSign = fromSign;
            this.toSign = toSign;
            this.xs = xs;
            this.zs = zs;
            this.level = new double[xs.length];
            this.bridge = new boolean[xs.length];
            this.steep = new boolean[xs.length];
            this.signAtStart = signAtStart;
            this.signAtEnd = signAtEnd;
        }

        int length() {
            return xs.length;
        }
    }

    Country(LandShape land, TownMask mask) {
        long started = System.currentTimeMillis();
        this.land = land;
        this.mask = mask;
        // Nothing to join up without the map's paths out, as in a world made some other way.
        if (!mask.trails().isEmpty()) {
            Hamlets.plan(this);
            Places.plan(this);
            for (Pad p : pads) index(padIndex, p.x0() - p.skirt() - 2, p.z0() - p.skirt() - 2, p.x1() + p.skirt() + 2, p.z1() + p.skirt() + 2, pads.indexOf(p));
            layWays();
        }
        millis = System.currentTimeMillis() - started;
        int length = 0;
        for (Way w : ways) length += w.length();
        LOG.info("Country laid out: {} hamlets on {} yards, {} paths {} blocks long, in {} ms", hamlets.size(), pads.size(), ways.size(), length, millis);
    }

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("Kokuhaku");
    /** Time spent building hamlets and paths into chunks, and in how many, for the log. */
    private static final java.util.concurrent.atomic.AtomicLong buildNanos = new java.util.concurrent.atomic.AtomicLong();
    private static final java.util.concurrent.atomic.AtomicInteger builtChunks = new java.util.concurrent.atomic.AtomicInteger();

    private static long key(int cx, int cz) {
        return (long) cx << 32 ^ cz & 0xffffffffL;
    }

    private static void index(Map<Long, int[]> index, double x0, double z0, double x1, double z1, int value) {
        for (int cx = Math.floorDiv((int) Math.floor(x0), CELL); cx <= Math.floorDiv((int) Math.ceil(x1), CELL); cx++) {
            for (int cz = Math.floorDiv((int) Math.floor(z0), CELL); cz <= Math.floorDiv((int) Math.ceil(z1), CELL); cz++) {
                int[] old = index.get(key(cx, cz));
                int[] now = old == null ? new int[1] : java.util.Arrays.copyOf(old, old.length + 1);
                now[now.length - 1] = value;
                index.put(key(cx, cz), now);
            }
        }
    }

    void pad(int x0, int z0, int x1, int z1, int level, double skirt) {
        pads.add(new Pad(Math.min(x0, x1), Math.min(z0, z1), Math.max(x0, x1), Math.max(z0, z1), level, skirt));
    }

    // ------------------------------------------------------------------ the shape of the land

    /** The best yard here, and how much it holds the land to its level: [weight, level]. */
    private double[] padAt(int x, int z) {
        int[] near = padIndex.get(key(Math.floorDiv(x, CELL), Math.floorDiv(z, CELL)));
        if (near == null) return null;
        double best = 0, level = 0, cx = x + 0.5, cz = z + 0.5;
        for (int i : near) {
            Pad p = pads.get(i);
            double out = p.outside(cx, cz);
            double w = out <= 0 ? 2 : 1 - LandShape.smooth(0.6, 0.6 + p.skirt(), out);
            if (w > best) {
                best = w;
                level = p.level();
            }
        }
        return best <= 0 ? null : new double[]{Math.min(1, best), level};
    }

    /** The land as the hamlets have levelled it, before the paths. */
    private double padded(int x, int z, double h) {
        double[] p = padAt(x, z);
        return p == null ? h : MathHelper.lerp(p[0], h, p[1] + 0.5);
    }

    /** The ground's height with the hamlets' yards and the paths graded into it. */
    double shape(int x, int z, double h) {
        double[] p = padAt(x, z);
        double out = p == null ? h : MathHelper.lerp(p[0], h, p[1] + 0.5);
        Near n = near(x + 0.5, z + 0.5);
        if (n != null && !n.bridge) {
            double w = 1 - LandShape.smooth(WAY_BED, WAY_REACH, n.distance);
            if (p != null) w *= 1 - p[0];
            out = MathHelper.lerp(w, out, n.level);
        }
        return out;
    }

    /** Whether here's in or within so many blocks of a hamlet. */
    public boolean settled(int x, int z, int margin) {
        for (Hamlets.Hamlet h : hamlets) {
            if (x >= h.x0 - margin && x <= h.x1 + margin && z >= h.z0 - margin && z <= h.z1 + margin) return true;
        }
        return false;
    }

    /** The hamlet here, if any. */
    Hamlets.Hamlet hamlet(int x, int z) {
        for (Hamlets.Hamlet h : hamlets) {
            if (x >= h.x0 && x <= h.x1 && z >= h.z0 && z <= h.z1) return h;
        }
        return null;
    }

    /** Whether a drop here is a hamlet's stone wall between two yards, rather than the land's own. */
    boolean yardWall(int x, int z) {
        return padIndex.containsKey(key(Math.floorDiv(x, CELL), Math.floorDiv(z, CELL))) && settled(x, z, 6);
    }

    // ------------------------------------------------------------------ the paths

    private record Near(double distance, double level, boolean bridge, boolean steep, Way way, int index, double along) {
    }

    private Near near(double x, double z) {
        int[] near = wayIndex.get(key(Math.floorDiv((int) Math.floor(x), CELL), Math.floorDiv((int) Math.floor(z), CELL)));
        if (near == null) return null;
        double best = Double.MAX_VALUE;
        Near out = null;
        for (int code : near) {
            Way w = ways.get(code >>> 20);
            int i = code & 0xfffff;
            if (i + 1 >= w.length()) continue;
            double ax = w.xs[i], az = w.zs[i], vx = w.xs[i + 1] - ax, vz = w.zs[i + 1] - az, len = vx * vx + vz * vz;
            double k = len == 0 ? 0 : MathHelper.clamp(((x - ax) * vx + (z - az) * vz) / len, 0, 1);
            double ox = x - ax - vx * k, oz = z - az - vz * k, d = ox * ox + oz * oz;
            if (d < best) {
                best = d;
                int j = k < 0.5 ? i : i + 1;
                out = new Near(0, MathHelper.lerp(k, w.level[i], w.level[i + 1]), w.bridge[j], w.steep[j], w, j, i + k);
            }
        }
        if (out == null) return null;
        double d = Math.sqrt(best);
        return d > WAY_REACH + 1 ? null : new Near(d, out.level, out.bridge, out.steep, out.way, out.index, out.along);
    }

    /** How far to the middle of the nearest path between the hamlets, in blocks; far, away from them. */
    public double wayDistance(int x, int z) {
        Near n = near(x + 0.5, z + 0.5);
        return n == null ? TownMask.FAR : n.distance;
    }

    /** Where the path out of town heading most nearly this way ends up after so many blocks, or null with no such path. */
    double[] trailPoint(double dx, double dz, double along) {
        TownMask.Trail best = null;
        double most = 0.7;
        for (TownMask.Trail t : mask.trails()) {
            double dot = t.dx() * dx + t.dz() * dz;
            if (dot > most) {
                most = dot;
                best = t;
            }
        }
        return best == null ? null : best.at(along);
    }

    /**
     * Lays a path through these points, curving smoothly between them, and grades it. The signs at its ends point
     * along it to what's at the other end.
     */
    void way(String name, String fromSign, String toSign, boolean signAtStart, boolean signAtEnd, double[]... points) {
        for (double[] p : points) if (p == null) return;
        // A curve through the points, sampled finely, then every block along it.
        List<double[]> fine = new ArrayList<>();
        for (int s = 0; s + 1 < points.length; s++) {
            double[] p0 = points[Math.max(0, s - 1)], p1 = points[s], p2 = points[s + 1], p3 = points[Math.min(points.length - 1, s + 2)];
            for (int k = 0; k < 24; k++) {
                double t = k / 24.0, t2 = t * t, t3 = t2 * t;
                double x = 0.5 * (2 * p1[0] + (-p0[0] + p2[0]) * t + (2 * p0[0] - 5 * p1[0] + 4 * p2[0] - p3[0]) * t2 + (-p0[0] + 3 * p1[0] - 3 * p2[0] + p3[0]) * t3);
                double z = 0.5 * (2 * p1[1] + (-p0[1] + p2[1]) * t + (2 * p0[1] - 5 * p1[1] + 4 * p2[1] - p3[1]) * t2 + (-p0[1] + 3 * p1[1] - 3 * p2[1] + p3[1]) * t3);
                fine.add(new double[]{x, z});
            }
        }
        fine.add(points[points.length - 1]);
        List<double[]> even = new ArrayList<>();
        even.add(fine.get(0));
        double carry = 0;
        for (int i = 1; i < fine.size(); i++) {
            double[] a = fine.get(i - 1), b = fine.get(i);
            double seg = Math.hypot(b[0] - a[0], b[1] - a[1]), pos = 1 - carry;
            while (pos <= seg) {
                double k = pos / seg;
                even.add(new double[]{a[0] + (b[0] - a[0]) * k, a[1] + (b[1] - a[1]) * k});
                pos += 1;
            }
            carry = seg - (pos - 1);
        }
        int n = even.size();
        double[] xs = new double[n], zs = new double[n];
        for (int i = 0; i < n; i++) {
            xs[i] = even.get(i)[0];
            zs[i] = even.get(i)[1];
        }
        Way w = new Way(name, fromSign, toSign, xs, zs, signAtStart, signAtEnd);
        grade(w);
        int id = ways.size();
        ways.add(w);
        for (int i = 0; i < n; i++) index(wayIndex, xs[i] - WAY_REACH - 1, zs[i] - WAY_REACH - 1, xs[i] + WAY_REACH + 1, zs[i] + WAY_REACH + 1, id << 20 | i);
    }

    /** The level along a path: the land's, smoothed, never too steep, and carried over the water on a bridge. */
    private void grade(Way w) {
        int n = w.length();
        double[] src = new double[n];
        boolean[] wet = new boolean[n];
        for (int i = 0; i < n; i++) {
            int x = (int) Math.floor(w.xs[i]), z = (int) Math.floor(w.zs[i]);
            int top = land.baseTop(x, z);
            // Water, unless a yard's been made over it.
            double[] p = padAt(x, z);
            wet[i] = top < SEA && (p == null || p[0] < 0.5);
            src[i] = padded(x, z, top + 0.5);
            // On the map, the map's own ground.
            if (mask.kept(x >> 4, z >> 4)) {
                int g = mask.groundAt(x, z);
                if (g != Integer.MIN_VALUE) src[i] = g + 0.5;
            }
        }
        // Bridges: over water and a block onto either bank.
        for (int i = 0; i < n; i++) {
            if (!wet[i]) continue;
            for (int j = Math.max(0, i - 2); j <= Math.min(n - 1, i + 2); j++) w.bridge[j] = true;
        }
        double[] smooth = new double[n];
        for (int i = 0; i < n; i++) {
            double sum = 0, weights = 0;
            for (int j = Math.max(0, i - 6); j <= Math.min(n - 1, i + 6); j++) {
                if (wet[j]) continue;
                double k = 1 - Math.abs(j - i) / 7.0;
                sum += src[j] * k;
                weights += k;
            }
            smooth[i] = weights > 0 ? sum / weights : SEA + 1.5;
        }
        // Each end meets what it joins at its own level.
        for (int i = 0; i < Math.min(4, n); i++) {
            double k = i / 4.0;
            smooth[i] = MathHelper.lerp(k, src[0], smooth[i]);
            smooth[n - 1 - i] = MathHelper.lerp(k, src[n - 1], smooth[n - 1 - i]);
        }
        // Over each stretch of bridge, level from bank to bank at the higher bank.
        for (int i = 0; i < n; i++) {
            if (!w.bridge[i]) continue;
            int j = i;
            while (j + 1 < n && w.bridge[j + 1]) j++;
            double a = smooth[Math.max(0, i - 1)], b = smooth[Math.min(n - 1, j + 1)], deck = Math.max(Math.floor(Math.max(a, b)), SEA + 1) + 0.5;
            for (int k = i; k <= j; k++) smooth[k] = deck;
            i = j;
        }
        for (int i = 0; i < n; i++) if (!w.bridge[i]) smooth[i] = Math.max(smooth[i], SEA + 1.5);
        // Never steeper than a path can go: cut down into a rise from both ways.
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 1; i < n; i++) smooth[i] = Math.min(smooth[i], smooth[i - 1] + MAX_GRADE);
            for (int i = n - 2; i >= 0; i--) smooth[i] = Math.min(smooth[i], smooth[i + 1] + MAX_GRADE);
        }
        System.arraycopy(smooth, 0, w.level, 0, n);
        for (int i = 0; i < n; i++) {
            int a = Math.max(0, i - 3), b = Math.min(n - 1, i + 3);
            w.steep[i] = b > a && Math.abs(w.level[b] - w.level[a]) / (b - a) >= STEEP && !w.bridge[i];
        }
    }

    private void layWays() {
        Hamlets.ways(this);
        Places.ways(this);
    }

    // ------------------------------------------------------------------ what's built on the land

    /** The blocks, kept apart so the plan can be worked out without the game's blocks loaded. */
    private static final class B {
        static final BlockState STEP = Blocks.COBBLED_DEEPSLATE_STAIRS.getDefaultState(), WORN = Blocks.POLISHED_DEEPSLATE_STAIRS.getDefaultState(), DECK = Blocks.DARK_OAK_PLANKS.getDefaultState(),
                RAIL = Blocks.DARK_OAK_FENCE.getDefaultState(), PIER = Blocks.DARK_OAK_LOG.getDefaultState();
    }

    /** Writes only inside one chunk, so whichever chunk is made first, everything comes out the same. */
    public static final class Plot {
        final StructureWorldAccess world;
        final int x0, z0;

        Plot(StructureWorldAccess world, ChunkPos pos) {
            this.world = world;
            this.x0 = pos.getStartX();
            this.z0 = pos.getStartZ();
        }

        boolean in(int x, int z) {
            return x >= x0 && x < x0 + 16 && z >= z0 && z < z0 + 16;
        }

        boolean overlaps(int ax, int az, int bx, int bz) {
            return bx >= x0 && ax < x0 + 16 && bz >= z0 && az < z0 + 16;
        }

        void set(int x, int y, int z, BlockState s) {
            if (in(x, z)) world.setBlockState(new BlockPos(x, y, z), s, 2 | 16);
        }

        BlockState get(int x, int y, int z) {
            return in(x, z) ? world.getBlockState(new BlockPos(x, y, z)) : Blocks.AIR.getDefaultState();
        }

        /** A wall sign with its words on it, facing out. */
        void sign(int x, int y, int z, Direction facing, BlockState kind, String... lines) {
            if (!in(x, z)) return;
            BlockPos at = new BlockPos(x, y, z);
            world.setBlockState(at, kind.with(WallSignBlock.FACING, facing), 2 | 16);
            if (world.getBlockEntity(at) instanceof SignBlockEntity sign) {
                SignText text = new SignText().withColor(DyeColor.BLACK);
                for (int i = 0; i < Math.min(4, lines.length); i++) text = text.withMessage(i, Text.literal(lines[i]));
                // Through its saved form: setting the text directly tells the world, and there's no world yet.
                NbtCompound nbt = new NbtCompound();
                NbtElement saved = SignText.CODEC.encodeStart(NbtOps.INSTANCE, text).result().orElse(null);
                if (saved == null) return;
                nbt.put("front_text", saved);
                nbt.put("back_text", saved.copy());
                nbt.putBoolean("is_waxed", true);
                sign.readNbt(nbt);
            }
        }
    }

    /** The paths' steps, bridges, lanterns and signposts, and the hamlets, in one chunk. */
    public void build(StructureWorldAccess world, ChunkPos pos) {
        long started = System.nanoTime();
        buildIn(world, pos);
        long total = buildNanos.addAndGet(System.nanoTime() - started);
        int n = builtChunks.incrementAndGet();
        if (n % 1000 == 0) LOG.info("Country: hamlets and paths built into {} chunks, {} ms in all", n, total / 1_000_000);
    }

    private void buildIn(StructureWorldAccess world, ChunkPos pos) {
        Plot plot = new Plot(world, pos);
        for (Hamlets.Hamlet h : hamlets) {
            if (plot.overlaps(h.x0 - 2, h.z0 - 2, h.x1 + 2, h.z1 + 2)) h.build(plot);
        }
        for (Way w : ways) {
            for (int i = 0; i < w.length(); i++) {
                int x = (int) Math.floor(w.xs[i]), z = (int) Math.floor(w.zs[i]);
                if (Math.abs(x - (plot.x0 + 8)) > 14 || Math.abs(z - (plot.z0 + 8)) > 14) continue;
                if (w.bridge[i]) bridge(plot, w, i);
                else if (w.steep[i]) steps(plot, w, i);
                else lantern(plot, w, i);
            }
            signpost(plot, w, true);
            signpost(plot, w, false);
        }
    }

    /** Which of the four ways a path's heading at a point is nearest. */
    private static Direction heading(Way w, int i) {
        int a = Math.max(0, i - 2), b = Math.min(w.length() - 1, i + 2);
        return Direction.getFacing(w.xs[b] - w.xs[a], 0, w.zs[b] - w.zs[a]);
    }

    /** Stone steps up a slope, three wide, wherever the path rises a block. */
    private void steps(Plot plot, Way w, int i) {
        Direction along = heading(w, i);
        int a = Math.max(0, i - 2), b = Math.min(w.length() - 1, i + 2);
        Direction up = w.level[b] >= w.level[a] ? along : along.getOpposite();
        Direction side = up.rotateYClockwise();
        for (int s = -1; s <= 1; s++) {
            int x = (int) Math.floor(w.xs[i]) + side.getOffsetX() * s, z = (int) Math.floor(w.zs[i]) + side.getOffsetZ() * s;
            if (!plot.in(x, z) || hamlet(x, z) != null || mask.kept(x >> 4, z >> 4)) continue;
            int top = land.top(x, z), next = land.top(x + up.getOffsetX(), z + up.getOffsetZ());
            if (next != top + 1 || land.field(x, z) != null) continue;
            if (!plot.get(x, top + 1, z).isAir()) continue;
            // Rough stone, and here and there a dressed step put in later.
            plot.set(x, top + 1, z, ((x * 31 + z * 17) & 7) == 0 ? B.WORN.with(StairsBlock.FACING, up) : B.STEP.with(StairsBlock.FACING, up));
        }
    }

    /** A plank bridge, three wide, on posts down into the water, with a rail each side. */
    private void bridge(Plot plot, Way w, int i) {
        Direction along = heading(w, i), side = along.rotateYClockwise();
        int deck = (int) Math.floor(w.level[i]);
        int cx = (int) Math.floor(w.xs[i]), cz = (int) Math.floor(w.zs[i]);
        // Only over the water itself: where the land's been made up to the path, it's just the path.
        if (land.top(cx, cz) >= deck - 1) return;
        for (int s = -2; s <= 2; s++) {
            int x = cx + side.getOffsetX() * s, z = cz + side.getOffsetZ() * s;
            if (!plot.in(x, z) || hamlet(x, z) != null) continue;
            int ground = land.top(x, z);
            boolean edge = Math.abs(s) == 2;
            if (!edge) {
                plot.set(x, deck, z, B.DECK);
                for (int y = deck + 1; y <= deck + 3; y++) if (!plot.get(x, y, z).isAir() && y > ground) plot.set(x, y, z, Blocks.AIR.getDefaultState());
            } else {
                if (ground > deck) continue;
                plot.set(x, deck, z, Blocks.DARK_OAK_SLAB.getDefaultState().with(net.minecraft.block.SlabBlock.TYPE, net.minecraft.block.enums.SlabType.TOP));
                boolean post = Math.floorMod(i, 4) == 0;
                plot.set(x, deck + 1, z, post ? Blocks.STRIPPED_DARK_OAK_LOG.getDefaultState() : B.RAIL);
                if (post) for (int y = deck - 1; y > ground && y > deck - 12; y--) plot.set(x, y, z, B.PIER);
            }
        }
    }

    /** Now and then by a path, a stone lantern; and here and there a little stone Jizo with his red bib. */
    private void lantern(Plot plot, Way w, int i) {
        int h = Math.floorMod(w.name.hashCode() * 31 + i * 0x9E3779B1, 1000);
        if (Math.floorMod(i, 37) != 18 || h < 450) return;
        Direction along = heading(w, i), side = h % 2 == 0 ? along.rotateYClockwise() : along.rotateYCounterclockwise();
        int x = (int) Math.floor(w.xs[i] + side.getOffsetX() * 2.7), z = (int) Math.floor(w.zs[i] + side.getOffsetZ() * 2.7);
        if (!plot.in(x, z) || hamlet(x, z) != null || land.field(x, z) != null || mask.kept(x >> 4, z >> 4)) return;
        int y = land.top(x, z) + 1;
        if (Math.abs(y - 1 - Math.floor(w.level[i])) > 1) return;
        if (h < 760) {
            plot.set(x, y, z, Blocks.COBBLED_DEEPSLATE_WALL.getDefaultState());
            plot.set(x, y + 1, z, Blocks.STONE_BRICK_WALL.getDefaultState());
            plot.set(x, y + 2, z, Blocks.LANTERN.getDefaultState());
        } else {
            Hamlets.jizo(plot, x, y, z, side.getOpposite());
        }
    }

    /**
     * Where a path starts off another, or from the edge of the town: a post with a board on it for each way, the
     * names in kana with the reading under them.
     */
    private void signpost(Plot plot, Way w, boolean start) {
        if (start ? !w.signAtStart : !w.signAtEnd) return;
        int n = w.length();
        int i = start ? Math.min(n - 1, 4) : Math.max(0, n - 5);
        Direction along = heading(w, i);
        Direction side = along.rotateYClockwise();
        int x = (int) Math.floor(w.xs[i] + side.getOffsetX() * 2.6), z = (int) Math.floor(w.zs[i] + side.getOffsetZ() * 2.6);
        // Its boards stand a block either side of the post along the path, and either can be over a chunk's edge:
        // each chunk the post or a board is in puts in its own pieces, and the plot drops the rest.
        Direction toward = start ? along : along.getOpposite();
        Direction face = toward.getOpposite();
        boolean mine = plot.in(x, z) || plot.in(x + face.getOffsetX(), z + face.getOffsetZ()) || plot.in(x + toward.getOffsetX(), z + toward.getOffsetZ());
        if (!mine || hamlet(x, z) != null || mask.kept(x >> 4, z >> 4)) return;
        int y = land.top(x, z) + 1;
        plot.set(x, y, z, Blocks.STRIPPED_DARK_OAK_LOG.getDefaultState());
        plot.set(x, y + 1, z, Blocks.DARK_OAK_FENCE.getDefaultState());
        plot.set(x, y + 2, z, Blocks.DARK_OAK_FENCE.getDefaultState());
        // Read facing back down the path toward whoever's coming: where it goes on to, and where it came from.
        String[] ahead = (start ? w.toSign : w.fromSign).split("\\|"), behind = (start ? w.fromSign : w.toSign).split("\\|");
        // Pale boards: the kana come out thin and small, and dark wood swallowed them.
        BlockState board = Blocks.BIRCH_WALL_SIGN.getDefaultState();
        plot.sign(x + face.getOffsetX(), y + 2, z + face.getOffsetZ(), face, board, arrow(face, toward) + " " + ahead[0], ahead.length > 1 ? ahead[1] : "");
        plot.sign(x + toward.getOffsetX(), y + 2, z + toward.getOffsetZ(), toward, board, arrow(toward, face) + " " + behind[0], behind.length > 1 ? behind[1] : "");
        plot.set(x, y + 3, z, Blocks.DARK_OAK_SLAB.getDefaultState());
        if (plot.in(x, z)) LOG.info("Country: signpost for {} at {} {} {}", w.name, x, y, z);
    }

    /** The arrow on a board read from the side it faces, for a way that goes off in the given direction. */
    private static String arrow(Direction facing, Direction way) {
        if (way == facing.getOpposite()) return "↑";
        if (way == facing) return "↓";
        // Facing the reader: the reader's right is the board's left.
        return way == facing.rotateYCounterclockwise() ? "→" : "←";
    }
}
