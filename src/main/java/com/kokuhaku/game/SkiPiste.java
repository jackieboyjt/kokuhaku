package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.LeavesBlock;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Heightmap;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.kokuhaku.game.SkiResort.FLOOR;
import static com.kokuhaku.game.SkiResort.box;
import static com.kokuhaku.game.SkiResort.hash;
import static com.kokuhaku.game.SkiResort.light;
import static com.kokuhaku.game.SkiResort.set;
import static com.kokuhaku.game.SkiResort.sign;
import static com.kokuhaku.game.SkiResort.snow;
import static com.kokuhaku.game.SkiResort.terrain;
import static com.kokuhaku.game.SkiResort.words;

/**
 * The run down Mt. Chinetsu, groomed. It leaves the summit by the top of the lift and comes down the south face in
 * long traverses with a hairpin turn at the end of each, the way a piste gets down a mountain that's too steep to
 * point your skis at: past the rest house on the fourth turn, out along the foot of the mountain under the lift,
 * and down through the trees to the plaza and the finish arch.
 * <p>
 * The snow's laid on it: hollows filled, bumps cut back, the whole thing smoothed and tilted no more than a little
 * across, blended out into the mountain on either side. Snow-laden conifers stand along both edges below the rocks,
 * orange and black flags mark the edges, red and blue gates the turns, and floodlights on poles light it all for the
 * night session.
 * <p>
 * The line itself is laid out by hand from a survey of the map's mountain, so it's the same every run.
 */
final class SkiPiste {
    /** The groomed width either side of the line, and how far beyond that it's blended back into the mountain. */
    static final double HALF = 9.5, NARROW = 5.5, BLEND = 6, SKI_HEIGHT = 1.5, MOST_TILT = 0.3;
    /** Where the line goes: off the summit, the switchbacks, along the foot, and in to the finish. */
    private static final int[][] LINE = {{-282, -618}, {-271, -613}, {-272, -601}, {-287, -590}, {-303, -584}, {-301, -569}, {-285, -555}, {-271, -548},
            {-274, -534}, {-286, -515}, {-302, -502}, {-295, -487}, {-280, -474}, {-289, -459}, {-311, -447}, {-345, -443}, {-380, -444}, {-405, -437},
            {-425, -411}, {-440, -381}, {-452, -354}, {-457, -336}};
    /** The rest house stands off the turn nearest here. */
    private static final int REST_X = -302, REST_Z = -502;
    /** Above this, the mountain's bare rock and snow; trees only below. */
    private static final int TREELINE = 212;
    private static final double GATE_HALF = 3.5, MARKER_EVERY = 16, LAMP_EVERY = 38, LIGHT_EVERY = 11;

    private SkiPiste() {
    }

    // ------------------------------------------------------------------ the line

    /** A line laid out by hand, as a point every block or so, round the corners. */
    private static List<double[]> centre(int[][] hand) {
        List<double[]> dense = new ArrayList<>();
        for (int i = 0; i + 1 < hand.length; i++) {
            int[] p0 = hand[Math.max(0, i - 1)], p1 = hand[i], p2 = hand[i + 1], p3 = hand[Math.min(hand.length - 1, i + 2)];
            for (double t = 0; t < 1; t += 0.02) {
                double t2 = t * t, t3 = t2 * t;
                double x = 0.5 * (2 * p1[0] + (-p0[0] + p2[0]) * t + (2 * p0[0] - 5 * p1[0] + 4 * p2[0] - p3[0]) * t2 + (-p0[0] + 3 * p1[0] - 3 * p2[0] + p3[0]) * t3);
                double z = 0.5 * (2 * p1[1] + (-p0[1] + p2[1]) * t + (2 * p0[1] - 5 * p1[1] + 4 * p2[1] - p3[1]) * t2 + (-p0[1] + 3 * p1[1] - 3 * p2[1] + p3[1]) * t3);
                dense.add(new double[]{x + 0.5, z + 0.5});
            }
        }
        int[] last = hand[hand.length - 1];
        dense.add(new double[]{last[0] + 0.5, last[1] + 0.5});
        List<double[]> out = new ArrayList<>();
        out.add(dense.get(0));
        double since = 0;
        for (int i = 1; i < dense.size(); i++) {
            since += Math.hypot(dense.get(i)[0] - dense.get(i - 1)[0], dense.get(i)[1] - dense.get(i - 1)[1]);
            if (since >= 1) {
                out.add(dense.get(i));
                since = 0;
            }
        }
        return out;
    }

    private static double[] smooth(double[] in, int reach) {
        double[] out = new double[in.length];
        for (int i = 0; i < in.length; i++) {
            double sum = 0;
            int n = 0;
            for (int k = Math.max(0, i - reach); k <= Math.min(in.length - 1, i + reach); k++, n++) sum += in[k];
            out[i] = sum / n;
        }
        return out;
    }

    private static double smoothstep(double t) {
        t = MathHelper.clamp(t, 0, 1);
        return t * t * (3 - 2 * t);
    }

    /** One of the line's points: where, which way across, how high the snow's laid, and how much it leans. */
    private record Point(double x, double z, double sx, double sz, double y, double tilt, double half) {
    }

    private static List<Point> points = List.of(), family = List.of();
    /** The family course, off the main run at the mountain's foot and round to the west, back in above the plaza. */
    private static final int[][] FAMILY = {{-372, -444}, {-398, -452}, {-428, -454}, {-456, -442}, {-476, -418}, {-485, -392}, {-480, -370}, {-468, -356},
            {-458, -347}};
    private static final double FAMILY_HALF = 8;

    /**
     * How wide the run's groomed either side, all the way down: as wide as a whole class abreast wherever the
     * mountain gives it room, narrowing only on the switchbacks where the traverse below comes back close under the
     * one above, so the two never run into each other.
     */
    private static double[] widths(List<double[]> line) {
        int n = line.size();
        double[] half = new double[n];
        for (int i = 0; i < n; i++) {
            double clear = Double.MAX_VALUE;
            for (int j = 0; j < n; j++) {
                if (Math.abs(i - j) < 40) continue;
                clear = Math.min(clear, Math.hypot(line.get(i)[0] - line.get(j)[0], line.get(i)[1] - line.get(j)[1]));
            }
            half[i] = MathHelper.clamp(clear / 2 - BLEND / 2, NARROW, HALF);
        }
        double[] eased = smooth(half, 12);
        for (int i = 0; i < n; i++) eased[i] = Math.min(eased[i], half[i] + 1.5);
        return eased;
    }

    /** How wide the run's groomed either side at the point of it nearest here. */
    static double halfNear(double x, double z) {
        double best = Double.MAX_VALUE, half = HALF;
        for (Point p : points) {
            double d = (p.x - x) * (p.x - x) + (p.z - z) * (p.z - z);
            if (d < best) {
                best = d;
                half = p.half;
            }
        }
        return half;
    }

    /** How far a spot is out past the groomed edge of the run, nearest; less than nothing on it. */
    static double offPiste(double x, double z) {
        double best = Double.MAX_VALUE;
        for (Point p : points) best = Math.min(best, Math.hypot(p.x - x, p.z - z) - p.half);
        return best;
    }

    /**
     * Lays the run: works out the height of the snow all the way down, grooms it in, and gives back the way down
     * for the camera, a point every two blocks at the height you'd stand.
     */
    static List<Vec3d> lay(ServerWorld world) {
        long started = System.currentTimeMillis();
        List<double[]> line = centre(LINE);
        int n = line.size();
        double[] nat = new double[n], tilt = new double[n], sx = new double[n], sz = new double[n];
        for (int i = 0; i < n; i++) {
            double[] a = line.get(Math.max(0, i - 2)), b = line.get(Math.min(n - 1, i + 2));
            double dx = b[0] - a[0], dz = b[1] - a[1], len = Math.max(1e-6, Math.hypot(dx, dz));
            sx[i] = -dz / len;
            sz[i] = dx / len;
            double x = line.get(i)[0], z = line.get(i)[1];
            nat[i] = terrain(world, (int) Math.floor(x), (int) Math.floor(z));
            double left = terrain(world, (int) Math.floor(x - sx[i] * 6), (int) Math.floor(z - sz[i] * 6));
            double right = terrain(world, (int) Math.floor(x + sx[i] * 6), (int) Math.floor(z + sz[i] * 6));
            tilt[i] = MathHelper.clamp((right - left) / 12, -MOST_TILT, MOST_TILT);
        }
        // The snow's height down the line: the mountain smoothed, always going down, ending level with the plaza.
        double[] prof = smooth(nat, 7);
        for (int pass = 0; pass < 3; pass++) {
            for (int i = 1; i < n; i++) prof[i] = Math.min(prof[i], prof[i - 1] - 0.04);
            prof[n - 1] = FLOOR;
            for (int i = n - 2; i >= 0; i--) prof[i] = Math.max(prof[i], prof[i + 1] + 0.04);
            prof = smooth(prof, 4);
        }
        for (int i = 1; i < n; i++) prof[i] = Math.min(prof[i], prof[i - 1] - 0.02);
        tilt = smooth(tilt, 10);
        // Level across where it comes in to the plaza.
        for (int i = 0; i < n; i++) tilt[i] *= MathHelper.clamp((prof[i] - FLOOR) / 6, 0, 1);
        double[] half = widths(line);
        List<Point> pts = new ArrayList<>();
        for (int i = 0; i < n; i++) pts.add(new Point(line.get(i)[0], line.get(i)[1], sx[i], sz[i], prof[i], tilt[i], half[i]));
        points = pts;
        int columns = groom(world, pts, List.of());
        columns += family(world, pts);
        List<Point> both = new ArrayList<>(pts);
        both.addAll(family);
        points = both;
        List<Vec3d> way = new ArrayList<>();
        for (int i = 0; i < n; i += 2) way.add(new Vec3d(pts.get(i).x, pts.get(i).y + SKI_HEIGHT, pts.get(i).z));
        if ((n - 1) % 2 != 0) way.add(new Vec3d(pts.get(n - 1).x, pts.get(n - 1).y + SKI_HEIGHT, pts.get(n - 1).z));
        double length = 0;
        for (int i = 1; i < way.size(); i++) length += way.get(i).distanceTo(way.get(i - 1));
        Kokuhaku.LOG.info("Ski run laid: {} blocks long, {} columns of snow groomed, from {} down to {}, in {} ms", (int) length, columns, (int) prof[0], (int) prof[n - 1], System.currentTimeMillis() - started);
        return way;
    }

    /** Which point of the line each column's nearest, and the snow's height there. */
    private static int groom(ServerWorld world, List<Point> pts, List<Point> keep) {
        double reach = HALF + BLEND;
        int r = (int) Math.ceil(reach) + 1;
        Map<Long, int[]> nearest = new HashMap<>();
        Map<Long, Double> best = new HashMap<>();
        for (int i = 0; i < pts.size(); i++) {
            Point p = pts.get(i);
            int cx = (int) Math.floor(p.x), cz = (int) Math.floor(p.z);
            for (int x = cx - r; x <= cx + r; x++) {
                for (int z = cz - r; z <= cz + r; z++) {
                    double dx = x + 0.5 - p.x, dz = z + 0.5 - p.z, d2 = dx * dx + dz * dz;
                    if (d2 > reach * reach) continue;
                    long key = BlockPos.asLong(x, 0, z);
                    Double was = best.get(key);
                    if (was == null || d2 < was) {
                        best.put(key, d2);
                        nearest.put(key, new int[]{x, z, i});
                    }
                }
            }
        }
        for (int[] c : nearest.values()) {
            if (onIt(keep, c[0] + 0.5, c[1] + 0.5)) continue;
            Point p = pts.get(c[2]);
            double dx = c[0] + 0.5 - p.x, dz = c[1] + 0.5 - p.z;
            double across = dx * p.sx + dz * p.sz, away = Math.sqrt(dx * dx + dz * dz);
            int natural = terrain(world, c[0], c[1]);
            double target = p.y + p.tilt * across;
            if (away > p.half) target = MathHelper.lerp(smoothstep((away - p.half) / BLEND), target, natural);
            column(world, c[0], c[1], natural, target, away <= p.half + 1.5);
        }
        return nearest.size();
    }

    /** Whether a spot's on the groomed part of any of these points' run. */
    private static boolean onIt(List<Point> run, double x, double z) {
        for (Point q : run) if (Math.hypot(q.x - x, q.z - z) < q.half + 1.5) return true;
        return false;
    }

    /**
     * The family course: a broad, easy way down for beginners, leaving the main run where it comes off the
     * mountain's foot and swinging out west through the trees in two long lazy turns before it comes back in above
     * the plaza. Never steep, and wide enough for a class learning to snowplough all at once.
     */
    private static int family(ServerWorld world, List<Point> main) {
        List<double[]> line = centre(FAMILY);
        int n = line.size();
        double[] nat = new double[n], sx = new double[n], sz = new double[n];
        for (int i = 0; i < n; i++) {
            double[] a = line.get(Math.max(0, i - 2)), b = line.get(Math.min(n - 1, i + 2));
            double dx = b[0] - a[0], dz = b[1] - a[1], len = Math.max(1e-6, Math.hypot(dx, dz));
            sx[i] = -dz / len;
            sz[i] = dx / len;
            nat[i] = terrain(world, (int) Math.floor(line.get(i)[0]), (int) Math.floor(line.get(i)[1]));
        }
        double top = nearestOn(main, line.get(0)), bottom = nearestOn(main, line.get(n - 1));
        double[] prof = smooth(nat, 9);
        for (int pass = 0; pass < 4; pass++) {
            prof[0] = top;
            for (int i = 1; i < n; i++) prof[i] = Math.min(prof[i], prof[i - 1] - 0.03);
            prof[n - 1] = bottom;
            for (int i = n - 2; i >= 0; i--) prof[i] = Math.max(prof[i], prof[i + 1] + 0.03);
            prof = smooth(prof, 6);
        }
        prof[0] = top;
        prof[n - 1] = bottom;
        for (int i = 1; i < n; i++) prof[i] = Math.min(prof[i], prof[i - 1] - 0.01);
        List<Point> pts = new ArrayList<>();
        double steepest = 0;
        for (int i = 0; i < n; i++) {
            pts.add(new Point(line.get(i)[0], line.get(i)[1], sx[i], sz[i], prof[i], 0, FAMILY_HALF));
            if (i >= 6) steepest = Math.max(steepest, (prof[i - 6] - prof[i]) / 6);
        }
        family = pts;
        int columns = groom(world, pts, main);
        Kokuhaku.LOG.info("Family course laid: {} blocks long, from {} down to {}, steepest {} in 10, {} columns groomed", n, (int) top, (int) bottom, Math.round(steepest * 100) / 10.0, columns);
        return columns;
    }

    /** The snow's height on a run at the point of it nearest here. */
    private static double nearestOn(List<Point> run, double[] here) {
        Point best = run.get(0);
        for (Point p : run) if (Math.hypot(p.x - here[0], p.z - here[1]) < Math.hypot(best.x - here[0], best.z - here[1])) best = p;
        return best.y;
    }

    /** One column of the run: trees and bushes off it, made up or cut down to the height, and snow on top. */
    private static void column(ServerWorld world, int x, int z, int natural, double target, boolean groomed) {
        int whole = (int) Math.floor(target);
        int layers = (int) Math.round((target - whole) * 8);
        if (layers >= 8) {
            whole++;
            layers = 0;
        }
        int top = Math.max(natural, whole);
        for (int y = Math.min(natural, whole); y <= top + 24; y++) {
            BlockPos at = new BlockPos(x, y, z);
            BlockState s = world.getBlockState(at);
            if (y < whole) {
                if (s.isAir() || SkiResort.growing(s) || !s.getFluidState().isEmpty()) set(world, at, Blocks.SNOW_BLOCK.getDefaultState());
            } else if (!s.isAir() && (y < natural || SkiResort.growing(s) || !s.getFluidState().isEmpty())) {
                set(world, at, Blocks.AIR.getDefaultState());
            }
        }
        // Whatever's left on top is snow, packed smooth on the run and lying loose on the blend.
        BlockPos under = new BlockPos(x, whole - 1, z);
        if (groomed || !world.getBlockState(under).isOf(Blocks.GRASS_BLOCK)) set(world, under, Blocks.SNOW_BLOCK.getDefaultState());
        else set(world, under, world.getBlockState(under).with(Properties.SNOWY, true));
        if (layers > 0) set(world, new BlockPos(x, whole, z), snow(layers));
        else if (!groomed) set(world, new BlockPos(x, whole, z), snow(1));
    }

    // ------------------------------------------------------------------ dressing the run

    /** Trees and rocks along it, the rest house, the floodlights, the flags and gates, and the start and finish. */
    static void dress(ServerWorld world, List<Vec3d> way, double gateEvery) {
        if (points.isEmpty()) return;
        int trees = edges(world);
        restHouse(world);
        int lamps = floodlights(world);
        int[] marks = markers(world, way, gateEvery);
        finish(world, way);
        start(world, way);
        int fenced = fences(world);
        int boards = boards(world);
        Kokuhaku.LOG.info("Ski run dressed: {} trees, {} floodlights, {} gates, {} piste flags, {} blocks of snow fence on the turns, {} signs along the runs", trees, lamps, marks[0], marks[1], fenced, boards);
    }

    /** The main run's points, without the family course's. */
    private static List<Point> mainRun() {
        return points.subList(0, points.size() - family.size());
    }

    /**
     * Orange snow fence round the outside of every hard turn, a little past the groomed edge, on its stakes: what
     * stops a class of beginners who've lost it from going off into the trees.
     */
    private static int fences(ServerWorld world) {
        int built = 0;
        for (List<Point> run : List.of(mainRun(), family)) {
            int n = run.size();
            for (int i = 8; i + 10 < n; i += 2) {
                Point a = run.get(i - 8), p = run.get(i), b = run.get(i + 8);
                double h0 = Math.atan2(p.z - a.z, p.x - a.x), h1 = Math.atan2(b.z - p.z, b.x - p.x);
                double turn = MathHelper.wrapDegrees(Math.toDegrees(h1 - h0));
                if (Math.abs(turn) < 28) continue;
                // Turning towards +side means the outside's the other way.
                int out = turn > 0 ? -1 : 1;
                Point q = run.get(i + 2);
                double off = p.half + 2.2;
                Vec3d from = new Vec3d(p.x + p.sx * off * out, 0, p.z + p.sz * off * out), to = new Vec3d(q.x + q.sx * off * out, 0, q.z + q.sz * off * out);
                if (offPiste(from.x, from.z) < 1.2 || distanceToLift(from.x, from.z) < 4 || restArea((int) from.x, (int) from.z)) continue;
                BlockPos foot = SkiResort.onTheSnow(world, from.x, from.z), end = SkiResort.onTheSnow(world, to.x, to.z);
                double y0 = SkiGrounds.snowTop(world, from.x, from.z), y1 = SkiGrounds.snowTop(world, to.x, to.z);
                if (Math.abs(y1 - y0) > 2.5 || Math.abs(foot.getY() - end.getY()) > 3) continue;
                Vec3d mid = new Vec3d((from.x + to.x) / 2, (y0 + y1) / 2 + 0.55, (from.z + to.z) / 2);
                Vec3d d = new Vec3d(to.x - from.x, y1 - y0, to.z - from.z);
                float len = (float) d.length() + 0.05f;
                String key = "fence:" + (run == family ? "f" : "m") + ":" + i;
                box(world, key, mid, "minecraft:orange_stained_glass", SkiResort.along(d), new Vector3f(0.05f, 1.0f, len), new Vector3f());
                box(world, key + ":stake", new Vec3d(from.x, y0 + 0.6, from.z), "minecraft:stripped_spruce_log", new Quaternionf(), new Vector3f(0.1f, 1.3f, 0.1f), new Vector3f());
                built++;
            }
        }
        return built;
    }

    /** One sign along a run: on its post at the edge, facing whoever's coming down. */
    private static boolean board(ServerWorld world, List<Point> run, int i, int side, String... lines) {
        if (i < 0 || i >= run.size() - 3) return false;
        Point p = run.get(i), q = run.get(i + 3);
        double off = p.half + 1.4;
        BlockPos at = SkiResort.onTheSnow(world, p.x + p.sx * off * side, p.z + p.sz * off * side);
        if (!world.isAir(at) && !world.getBlockState(at).isOf(Blocks.SNOW)) return false;
        Vec3d facing = new Vec3d(p.x - q.x, 0, p.z - q.z);
        sign(world, at, Blocks.SPRUCE_SIGN.getDefaultState().with(Properties.ROTATION, SkiResort.facing(facing)), lines);
        return true;
    }

    /**
     * Signs along the runs: the distance left every couple of hundred metres, slow-down boards above the hard turns
     * and where the two courses meet, the family course's own boards, and the way to it off the main run.
     */
    private static int boards(ServerWorld world) {
        List<Point> main = mainRun();
        int put = 0, n = main.size();
        double along = 0;
        int next = 100;
        for (int i = 1; i < n; i++) {
            along += Math.hypot(main.get(i).x - main.get(i - 1).x, main.get(i).z - main.get(i - 1).z);
            if (along < next) continue;
            next += 150;
            int left = (int) Math.round((totalLength(main) - along) / 10) * 10;
            if (left < 60) break;
            if (board(world, main, i, i % 2 == 0 ? 1 : -1, "山頂コース", "Summit Course", "ゴールまで " + left + "m", left + " m to the finish")) put++;
        }
        if (!family.isEmpty()) {
            int branch = 0;
            for (int i = 0; i < n; i++) if (Math.hypot(main.get(i).x - family.get(0).x, main.get(i).z - family.get(0).z) < Math.hypot(main.get(branch).x - family.get(0).x, main.get(branch).z - family.get(0).z)) branch = i;
            if (board(world, main, branch - 30, -1, "← ファミリーコース", "Family Course", "初級 · Beginners", "ゆっくり · Slow")) put++;
            if (board(world, main, branch - 30, 1, "山頂コース →", "Summit Course", "上級 · Experts", "")) put++;
            int f = family.size();
            if (board(world, family, 12, 1, "● ファミリーコース", "Family Course", "初級 · " + (int) totalLength(family) + "m", "ゆっくり滑ろう")) put++;
            if (board(world, family, f / 2, -1, "スピード注意", "Slow down", "初心者が", "Beginners about")) put++;
            if (board(world, family, f - 28, 1, "合流注意", "Runs join", "ゆっくり", "Slow")) put++;
            if (board(world, main, n - 60, -1, "合流注意 ←", "Family Course", "joins here", "ゆっくり")) put++;
        }
        return put;
    }

    private static double totalLength(List<Point> run) {
        double length = 0;
        for (int i = 1; i < run.size(); i++) length += Math.hypot(run.get(i).x - run.get(i - 1).x, run.get(i).z - run.get(i - 1).z);
        return length;
    }

    private static double distanceToLift(double x, double z) {
        Vec3d a = SkiResort.LIFT_BOTTOM, b = SkiResort.LIFT_TOP;
        double vx = b.x - a.x, vz = b.z - a.z;
        double t = MathHelper.clamp(((x - a.x) * vx + (z - a.z) * vz) / (vx * vx + vz * vz), 0, 1);
        return Math.hypot(x - (a.x + vx * t), z - (a.z + vz * t));
    }

    /** How far a spot is from the line, as the crow flies. */
    static double fromLine(double x, double z) {
        double best = Double.MAX_VALUE;
        for (Point p : points) best = Math.min(best, (p.x - x) * (p.x - x) + (p.z - z) * (p.z - z));
        return Math.sqrt(best);
    }

    private static boolean restArea(double x, double z) {
        return rest != null && Math.abs(x - rest.getX()) < 9 && Math.abs(z - rest.getZ()) < 9;
    }

    /**
     * Snow-laden conifers in a ragged double row along both sides below the rocks, kept clear of the lift line and
     * the rest house; above the trees, a boulder now and then with snow on it.
     */
    private static int edges(ServerWorld world) {
        int planted = 0;
        for (int i = 0; i < points.size(); i += 3) {
            Point p = points.get(i);
            for (int s : new int[]{-1, 1}) {
                for (int row = 0; row < 2; row++) {
                    int h = hash(i * 7 + row, s + 3);
                    if (row == 0 && h % 2 == 0 || row == 1 && h % 3 != 0) continue;
                    double off = p.half + BLEND + 1.5 + (row == 0 ? h % 3 : 5 + h % 6);
                    int x = (int) Math.floor(p.x + p.sx * off * s), z = (int) Math.floor(p.z + p.sz * off * s);
                    if (offPiste(x + 0.5, z + 0.5) < BLEND + 1 || distanceToLift(x + 0.5, z + 0.5) < 6 || restArea(x, z)) continue;
                    if (x >= SkiResort.PAD_WEST - 2 && x <= SkiResort.PAD_EAST + 2 && z >= SkiResort.PAD_NORTH - 2) continue;
                    int foot = terrain(world, x, z);
                    if (Math.abs(terrain(world, x + 2, z) - foot) > 3 || Math.abs(terrain(world, x, z + 2) - foot) > 3) continue;
                    BlockState under = world.getBlockState(new BlockPos(x, foot - 1, z));
                    if (!under.getFluidState().isEmpty() || !under.isFullCube(world, new BlockPos(x, foot - 1, z))) continue;
                    if (foot >= TREELINE) {
                        if (h % 4 == 0) boulder(world, x, foot, z, h);
                        continue;
                    }
                    if (!world.isAir(new BlockPos(x, foot + 2, z)) || !world.isAir(new BlockPos(x, foot + 5, z))) continue;
                    BlockPos at = new BlockPos(x, foot, z);
                    if (!world.isAir(at) && !world.getBlockState(at).isOf(Blocks.SNOW) && !SkiResort.growing(world.getBlockState(at))) continue;
                    SkiResort.conifer(world, x, foot, z, h);
                    planted++;
                }
            }
        }
        // Snow settled on the tops of the trees that were already there.
        int snowed = 0;
        for (int i = 0; i < points.size(); i += 4) {
            Point p = points.get(i);
            for (double off = p.half + BLEND; off <= p.half + 18; off += 1.5) {
                for (int s : new int[]{-1, 1}) {
                    for (int along = -2; along <= 2; along += 2) {
                        double x = p.x + p.sx * off * s - p.sz * along, z = p.z + p.sz * off * s + p.sx * along;
                        int top = SkiResort.ground(world, x, z, Heightmap.Type.MOTION_BLOCKING);
                        BlockPos at = BlockPos.ofFloored(x, top, z);
                        if (world.getBlockState(at.down()).getBlock() instanceof LeavesBlock && world.isAir(at)) {
                            set(world, at, snow(1 + Math.floorMod((int) (x * 7 + z * 3), 2)));
                            snowed++;
                        }
                    }
                }
            }
        }
        Kokuhaku.LOG.info("Ski run: {} conifers planted beside it, {} treetops snowed on", planted, snowed);
        return planted;
    }

    private static void boulder(ServerWorld world, int x, int y, int z, int h) {
        BlockState[] rock = {Blocks.TUFF.getDefaultState(), Blocks.DEEPSLATE.getDefaultState(), Blocks.CALCITE.getDefaultState()};
        set(world, x, y, z, rock[h % 3]);
        if (h % 3 == 0) set(world, x + 1, y, z, rock[(h / 3) % 3]);
        set(world, x, y + 1, z, snow(2 + h % 3));
        if (h % 3 == 0) set(world, x + 1, y + 1, z, snow(2));
    }

    private static BlockPos rest = null;

    /** Where the rest house stands, once it's built. */
    static BlockPos rest() {
        return rest;
    }

    /**
     * The rest house on the outside of the fourth turn: a timber hut on a stone footing a step above the snow, its
     * windows lit, a red tin roof under snow, a deck out to the run with a bench and skis stood up in the snow, and
     * the sign over the door.
     */
    private static void restHouse(ServerWorld world) {
        int at = 0;
        double best = Double.MAX_VALUE;
        for (int i = 0; i < points.size(); i++) {
            double d = Math.hypot(points.get(i).x - REST_X, points.get(i).z - REST_Z);
            if (d < best) {
                best = d;
                at = i;
            }
        }
        Point p = points.get(at), a = points.get(Math.max(0, at - 18)), b = points.get(Math.min(points.size() - 1, at + 18));
        double ox = p.x - (a.x + b.x) / 2, oz = p.z - (a.z + b.z) / 2, len = Math.max(1e-6, Math.hypot(ox, oz));
        ox /= len;
        oz /= len;
        int cx = (int) Math.floor(p.x + ox * (p.half + 7)), cz = (int) Math.floor(p.z + oz * (p.half + 7));
        int floor = (int) Math.round(p.y);
        rest = new BlockPos(cx, floor, cz);
        // Facing the run: the door on whichever side looks back at the line.
        boolean alongX = Math.abs(ox) < Math.abs(oz);
        Direction door = alongX ? (oz > 0 ? Direction.NORTH : Direction.SOUTH) : (ox > 0 ? Direction.WEST : Direction.EAST);
        int hx = alongX ? 3 : 2, hz = alongX ? 2 : 3;
        // A level footing out to the run, stone under the hut and the deck, the mountain cut back over it.
        for (int x = cx - hx - 2; x <= cx + hx + 2; x++) {
            for (int z = cz - hz - 2; z <= cz + hz + 2; z++) {
                int ground = terrain(world, x, z);
                for (int y = Math.min(ground, floor - 1); y < floor; y++) set(world, x, y, z, y == floor - 1 ? Blocks.SNOW_BLOCK.getDefaultState() : Blocks.COBBLED_DEEPSLATE.getDefaultState());
                for (int y = floor; y < Math.max(ground, floor) + 12; y++) set(world, x, y, z, Blocks.AIR.getDefaultState());
                set(world, x, floor, z, snow(2));
            }
        }
        for (int x = cx - hx; x <= cx + hx; x++) {
            for (int z = cz - hz; z <= cz + hz; z++) {
                set(world, x, floor, z, Blocks.POLISHED_DEEPSLATE.getDefaultState());
                boolean edgeX = x == cx - hx || x == cx + hx, edgeZ = z == cz - hz || z == cz + hz;
                for (int y = floor + 1; y <= floor + 3; y++) {
                    BlockState s;
                    if (edgeX && edgeZ || (edgeX && z == cz) || (edgeZ && x == cx)) s = Blocks.STRIPPED_DARK_OAK_LOG.getDefaultState();
                    else if (!edgeX && !edgeZ) s = Blocks.AIR.getDefaultState();
                    else if (y == floor + 2) s = Blocks.GLASS_PANE.getDefaultState().with(edgeX ? Properties.NORTH : Properties.EAST, true).with(edgeX ? Properties.SOUTH : Properties.WEST, true);
                    else s = y == floor + 1 ? Blocks.DARK_OAK_PLANKS.getDefaultState() : Blocks.WHITE_CONCRETE.getDefaultState();
                    set(world, x, y, z, s);
                }
            }
        }
        // The door, in the middle of the side facing the run.
        BlockPos doorAt = new BlockPos(cx + door.getOffsetX() * hx, floor + 1, cz + door.getOffsetZ() * hz);
        BlockPos doorSide = doorAt.offset(door.rotateYClockwise());
        set(world, doorSide, Blocks.AIR.getDefaultState());
        set(world, doorSide.up(), Blocks.AIR.getDefaultState());
        // Red tin roof, ridged along the long side, overhanging all round.
        int roofY = floor + 4;
        int half = Math.min(hx, hz) + 1;
        for (int k = 0; k <= half; k++) {
            for (int along = -(Math.max(hx, hz) + 1); along <= Math.max(hx, hz) + 1; along++) {
                for (int s : new int[]{-1, 1}) {
                    int across = s * (half - k);
                    int x = alongX ? cx + along : cx + across, z = alongX ? cz + across : cz + along;
                    Direction up = alongX ? (s > 0 ? Direction.NORTH : Direction.SOUTH) : (s > 0 ? Direction.WEST : Direction.EAST);
                    set(world, x, roofY + k, z, k == half ? SkiResort.half(Blocks.MANGROVE_SLAB, false) : SkiResort.stair(Blocks.MANGROVE_STAIRS, up, false));
                    if (k < half && hash(x, z) % 4 != 0) set(world, x, roofY + k + 1, z, snow(1));
                    // Fill the gable ends under the roof.
                    if (k > 0 && Math.abs(along) == Math.max(hx, hz)) for (int q = -(half - k) + 1; q < half - k; q++) {
                        set(world, alongX ? x : cx + q, roofY + k - 1, alongX ? cz + q : z, Blocks.WHITE_CONCRETE.getDefaultState());
                    }
                }
            }
        }
        for (int y = roofY; y < roofY + half; y++) set(world, cx, y, cz, Blocks.AIR.getDefaultState());
        set(world, cx, roofY - 1, cz, Blocks.LANTERN.getDefaultState().with(Properties.HANGING, true));
        set(world, cx, floor + 1, cz, Blocks.CAMPFIRE.getDefaultState().with(Properties.LIT, true).with(Properties.SIGNAL_FIRE, false));
        // Light spilling out on the snow, the bench and the skis outside.
        BlockPos out = doorSide.offset(door, 2);
        set(world, out.up(), light(12));
        BlockPos bench = doorAt.offset(door, 2).offset(door.rotateYCounterclockwise(), 2);
        set(world, bench, SkiResort.stair(Blocks.DARK_OAK_STAIRS, door.getOpposite(), false));
        set(world, bench.offset(door.rotateYCounterclockwise()), SkiResort.stair(Blocks.DARK_OAK_STAIRS, door.getOpposite(), false));
        Vec3d skis = Vec3d.ofBottomCenter(doorAt.offset(door, 2).offset(door.rotateYClockwise(), 3));
        box(world, "rest:ski:a", skis.add(0, 0.7, 0), "minecraft:blue_concrete", new Quaternionf().rotateX(0.07f), new Vector3f(0.08f, 1.8f, 0.13f), new Vector3f());
        box(world, "rest:ski:b", skis.add(0.25, 0.7, 0), "minecraft:blue_concrete", new Quaternionf().rotateZ(-0.07f), new Vector3f(0.08f, 1.8f, 0.13f), new Vector3f());
        // The sign over the door, read from the run.
        Vec3d face = Vec3d.ofCenter(doorAt).add(door.getOffsetX() * 0.53 + door.rotateYClockwise().getOffsetX() * 0.5, 1.6, door.getOffsetZ() * 0.53 + door.rotateYClockwise().getOffsetZ() * 0.5);
        float yaw = door.asRotation();
        words(world, "rest:sign", face, yaw, "休憩所", 0xFFFFFFFF, 0xFF7A1F1A, 2.0f);
        sign(world, doorAt.offset(door, 2).offset(door.rotateYClockwise(), -4).withY(floor), Blocks.DARK_OAK_SIGN.getDefaultState().with(Properties.ROTATION, SkiResort.facing(new Vec3d(door.getOffsetX(), 0, door.getOffsetZ()))),
                "レストハウス", "Rest house", "Hot drinks · Udon", "中級 ↓ 下山");
        Kokuhaku.LOG.info("Ski run: rest house at {}", rest.toShortString());
    }

    /**
     * Floodlights for the night session: a steel pole beside the run every so far, a lamp head leaning out over
     * it; and lights laid down the middle so the snow's lit all the way.
     */
    private static int floodlights(ServerWorld world) {
        int poles = 0;
        double along = 0, nextPole = LAMP_EVERY / 2, nextLight = 0;
        for (int i = 1; i < points.size(); i++) {
            Point p = points.get(i);
            along += Math.hypot(p.x - points.get(i - 1).x, p.z - points.get(i - 1).z);
            if (along >= nextLight) {
                nextLight += LIGHT_EVERY;
                BlockPos at = BlockPos.ofFloored(p.x, p.y + 3, p.z);
                if (world.isAir(at)) set(world, at, light(15));
            }
            if (along < nextPole) continue;
            nextPole += LAMP_EVERY;
            int s = poles % 2 == 0 ? 1 : -1;
            double off = p.half + BLEND - 0.5;
            int x = (int) Math.floor(p.x + p.sx * off * s), z = (int) Math.floor(p.z + p.sz * off * s);
            if (distanceToLift(x, z) < 4 || restArea(x, z)) continue;
            int foot = terrain(world, x, z);
            for (int y = foot; y < foot + 8; y++) set(world, x, y, z, Blocks.POLISHED_BLACKSTONE_WALL.getDefaultState().with(Properties.UP, true));
            Vec3d head = new Vec3d(x + 0.5, foot + 8, z + 0.5);
            Vec3d in = new Vec3d(-p.sx * s, 0, -p.sz * s);
            Quaternionf turn = new Quaternionf().rotateY((float) Math.atan2(in.x, in.z)).rotateX(0.5f);
            box(world, "flood:" + i + ":arm", head, "minecraft:gray_concrete", new Quaternionf().rotateY((float) Math.atan2(in.x, in.z)), new Vector3f(0.15f, 0.15f, 1.2f), new Vector3f(0, 0, 0.5f));
            box(world, "flood:" + i + ":head", head.add(in.multiply(1.1)), "minecraft:gray_concrete", turn, new Vector3f(0.9f, 0.6f, 0.3f), new Vector3f());
            box(world, "flood:" + i + ":lamp", head.add(in.multiply(1.1)), "minecraft:glowstone", turn, new Vector3f(0.75f, 0.45f, 0.32f), new Vector3f(0, 0, 0.03f));
            set(world, x, foot + 7, z, light(15));
            poles++;
        }
        return poles;
    }

    /** Red and blue gates at the turns, orange and black flags along both edges. */
    private static int[] markers(ServerWorld world, List<Vec3d> way, double gateEvery) {
        double along = 0, nextGate = gateEvery / 2 + 30, nextFlag = MARKER_EVERY;
        int gates = 0, flags = 0;
        for (int i = 1; i < way.size() - 1; i++) {
            Vec3d here = way.get(i), d = way.get(i + 1).subtract(way.get(i - 1));
            along += here.distanceTo(way.get(i - 1));
            Vec3d heading = new Vec3d(d.x, 0, d.z).normalize(), side = new Vec3d(-heading.z, 0, heading.x);
            boolean nearEnd = i > way.size() - 12;
            if (along >= nextGate && !nearEnd) {
                nextGate += gateEvery;
                Block banner = gates++ % 2 == 0 ? Blocks.RED_BANNER : Blocks.BLUE_BANNER;
                for (int s : new int[]{-1, 1}) {
                    BlockPos pole = SkiResort.onTheSnow(world, here.x + side.x * GATE_HALF * s, here.z + side.z * GATE_HALF * s);
                    set(world, pole, banner.getDefaultState().with(Properties.ROTATION, SkiResort.facing(heading.multiply(-1))));
                }
            }
            if (along >= nextFlag) {
                nextFlag += MARKER_EVERY;
                for (int s : new int[]{-1, 1}) {
                    BlockPos flag = SkiResort.onTheSnow(world, here.x + side.x * (halfNear(here.x, here.z) + 0.6) * s, here.z + side.z * (halfNear(here.x, here.z) + 0.6) * s);
                    if (!world.getBlockState(flag).isAir() && !world.getBlockState(flag).isOf(Blocks.SNOW)) continue;
                    set(world, flag, (flags % 2 == 0 ? Blocks.ORANGE_BANNER : Blocks.BLACK_BANNER).getDefaultState().with(Properties.ROTATION, SkiResort.facing(side.multiply(-s))));
                    flags++;
                }
            }
        }
        return new int[]{gates, flags};
    }

    /** Two poles and a red and white banner across the bottom of the run, where it comes into the plaza. */
    private static void finish(ServerWorld world, List<Vec3d> way) {
        Vec3d end = way.get(way.size() - 1), before = way.get(Math.max(0, way.size() - 4));
        Vec3d heading = new Vec3d(end.x - before.x, 0, end.z - before.z).normalize(), side = new Vec3d(-heading.z, 0, heading.x);
        Vec3d at = end.subtract(heading.multiply(4));
        int top = 0;
        BlockPos[] poles = new BlockPos[2];
        for (int s = 0; s < 2; s++) {
            poles[s] = SkiResort.onTheSnow(world, at.x + side.x * 5 * (s * 2 - 1), at.z + side.z * 5 * (s * 2 - 1));
            top = Math.max(top, poles[s].getY() + 5);
        }
        for (BlockPos pole : poles) for (int y = pole.getY(); y < top; y++) set(world, pole.withY(y), Blocks.DARK_OAK_FENCE.getDefaultState());
        for (int s = -5; s <= 5; s++) {
            BlockPos beam = BlockPos.ofFloored(at.x + side.x * s, top, at.z + side.z * s);
            set(world, beam, (Math.floorMod(s, 2) == 0 ? Blocks.RED_WOOL : Blocks.WHITE_WOOL).getDefaultState());
        }
        sign(world, BlockPos.ofFloored(at.x, top - 1, at.z), Blocks.DARK_OAK_HANGING_SIGN.getDefaultState().with(Properties.ROTATION, SkiResort.facing(heading.multiply(-1))).with(Properties.ATTACHED, false), "", "ゴール", "FINISH", "");
    }

    /** At the very top, where you push off: the start gate, which way, and how hard it is. */
    private static void start(ServerWorld world, List<Vec3d> way) {
        Vec3d start = way.get(0), next = way.get(Math.min(way.size() - 1, 3));
        Vec3d heading = new Vec3d(next.x - start.x, 0, next.z - start.z).normalize(), side = new Vec3d(-heading.z, 0, heading.x);
        BlockPos at = SkiResort.onTheSnow(world, start.x + side.x * 4.5, start.z + side.z * 4.5);
        sign(world, at, Blocks.DARK_OAK_SIGN.getDefaultState().with(Properties.ROTATION, SkiResort.facing(heading.multiply(-1))), "上級 山頂コース", "Summit Course", "Expert · " + (int) totalLength(mainRun()) + " m", "↓ スタート");
        for (int s : new int[]{-1, 1}) {
            BlockPos pole = SkiResort.onTheSnow(world, start.x + side.x * 2.5 * s, start.z + side.z * 2.5 * s);
            set(world, pole, Blocks.DARK_OAK_FENCE.getDefaultState());
            set(world, pole.up(), Blocks.DARK_OAK_FENCE.getDefaultState());
            set(world, pole.up(2), Blocks.RED_WOOL.getDefaultState());
        }
    }
}
