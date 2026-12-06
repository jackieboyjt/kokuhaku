package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.world.town.Town;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.SnowBlock;
import net.minecraft.util.math.MathHelper;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Mt. Chinetsu, at the end of the line: a snow slope in the empty corner of the
 * island, with a lodge at the bottom. A run costs a little: the chairlift up, and
 * a minute or so carving down between the gates. It's the one place in town with
 * nobody around to watch you.
 */
final class SkiSlope {
    private static final int FLOOR = 22, TOP_Y = 52;
    private static final int BOTTOM_X = -462, TOP_X = -556, FLAT_TO_X = -450, NORTH = -258, SOUTH = -206, LAYERS = 8;
    private static final int HUT_WEST = -462, HUT_EAST = -454, HUT_NORTH = -204, HUT_SOUTH = -198, HUT_HEIGHT = 4;
    private static final int TREE_EVERY = 7, TREE_TRUNK = 5, GROVE_EVERY = 9, GROVE_FROM = 13, LIFT_FOLLOW_EVERY = 3;
    private static final Vec3d HIRE = new Vec3d(-452.5, FLOOR, -203.5);
    private static final double HIRE_REACH = 3.5, SWING = 16, BLOCKS_PER_TICK = 0.5, SWINGS = 3 * Math.PI;
    private static final int COST = 500, FADE = 14, POINTS = 70, MIDDLE_Z = (NORTH + SOUTH) / 2;
    /** Where to look for the top, how fine a search, and how the way down is found. */
    private static final double SKI_HEIGHT = 1.5, STEADY_DROP = 0.7;
    private static final int TREELINE = 120, SMOOTH = 5, FOLLOW_EVERY = 10, BARE_STEPS = 12, SNOW_FROM = 30, PEAK_X = -291, PEAK_Z = -621, MOST_STEPS = 600, CARVE_ANGLES = 5;
    private static final double SKI_STEP = 2.0, CARVE_STEP = 0.24, UPHILL = 12, STRAY = 0.35;
    /** The turns you make on the way down, either side of the fall line: how wide, and how far apart. */
    private static final double CARVE = 3.2, CARVE_WAVE = 34, CARVE_EASE = 20;
    /** The chairlift: how fast it carries you, and the shortest and longest the ride can be. */
    private static final double LIFT_SPEED = 1.1;
    private static final int LIFT_SHORTEST = 160, LIFT_LONGEST = 340;
    /** Where the lift starts: west of the lodge on the old slope, or out past it towards the mountain. */
    private static final Vec3d LIFT_BOTTOM = new Vec3d(-470.5, FLOOR, -214.5), OLD_LIFT_BOTTOM = new Vec3d(-467.5, FLOOR, -253.5), OLD_LIFT_TOP = new Vec3d(-551.5, FLOOR, -253.5);
    /** The way down, found once when the mountain's built and kept: gates and flags are put out along it. */
    private static List<Vec3d> way = null;
    /** What the client calls these walks (Cutscene.LIFT and Cutscene.SKI): carried up, and gliding down. */
    private static final String LIFT_SCENE = "lift", SKI_SCENE = "ski";
    private static final Set<UUID> asked = new HashSet<>();
    private static int askedOn = 0;
    /** Who's on the way down, and which run it is. A run that's been stopped doesn't move you any more. */
    private static final Map<UUID, Integer> runs = new HashMap<>();
    private static int nextRun = 0;

    private SkiSlope() {
    }

    static void clear() {
        way = null;
        asked.clear();
        askedOn = 0;
        runs.clear();
    }

    /** Caught: the mountain lets go, and stops moving you. You're not on the slope any more, so you're not busy on it. */
    static void stop(ServerPlayerEntity p) {
        if (runs.remove(p.getUuid()) != null) RunManager.setBusy(p, false);
    }

    /** Gone mid-run: put down at the bottom, so you come back on your feet and not halfway down a mountain. */
    static void leave(ServerPlayerEntity p) {
        if (runs.remove(p.getUuid()) == null) return;
        Vec3d bottom = bottom(null);
        p.fallDistance = 0;
        p.teleport(p.getServerWorld(), bottom.x, bottom.y + 0.5, bottom.z, p.getYaw(), 0f);
        RunManager.setBusy(p, false);
    }

    private static Vec3d bottom(List<Vec3d> way) {
        if (mountains()) return new Vec3d(HIRE.x - 6, FLOOR, HIRE.z - 8);
        List<Vec3d> points = way != null ? way : route();
        Vec3d end = points.get(points.size() - 1);
        return new Vec3d(end.x, end.y - SKI_HEIGHT, end.z);
    }

    private static boolean still(ServerPlayerEntity p, int run) {
        return !p.isRemoved() && Integer.valueOf(run).equals(runs.get(p.getUuid()));
    }

    private static double height(double x) {
        double up = Math.max(0, (BOTTOM_X - x) / (BOTTOM_X - TOP_X));
        return FLOOR + up * (TOP_Y - FLOOR);
    }

    /** A spruce standing in the snow beside the slope, its tiers weighed down with more snow. */
    private static void tree(ServerWorld world, int x, int z, int flags) {
        int foot = ground(world, x + 0.5, z + 0.5), trunk = TREE_TRUNK + Math.floorMod(x * 31 + z * 17, 4);
        for (int y = 0; y < trunk; y++) world.setBlockState(new BlockPos(x, foot + y, z), Blocks.SPRUCE_LOG.getDefaultState(), flags);
        BlockState leaves = Blocks.SPRUCE_LEAVES.getDefaultState().with(Properties.PERSISTENT, true);
        for (int y = 2; y <= trunk; y++) {
            // Tiers that narrow going up, like the real thing, not a ball.
            int reach = y == trunk ? 0 : Math.max(1, (trunk + 1 - y) / 2 + ((trunk - y) % 2 == 0 ? 1 : 0));
            for (int dx = -reach; dx <= reach; dx++) {
                for (int dz = -reach; dz <= reach; dz++) {
                    BlockPos at = new BlockPos(x + dx, foot + y, z + dz);
                    if (Math.abs(dx) + Math.abs(dz) <= reach + (reach > 1 ? 1 : 0) && world.isAir(at)) world.setBlockState(at, leaves, flags);
                }
            }
        }
        world.setBlockState(new BlockPos(x, foot + trunk + 1, z), leaves, flags);
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                int top = world.getTopY(net.minecraft.world.Heightmap.Type.MOTION_BLOCKING, x + dx, z + dz);
                BlockPos at = new BlockPos(x + dx, top, z + dz);
                if (world.getBlockState(at.down()).isOf(Blocks.SPRUCE_LEAVES) && world.isAir(at)) world.setBlockState(at, Blocks.SNOW.getDefaultState().with(SnowBlock.LAYERS, 2), flags);
            }
        }
    }

    /**
     * Snowy spruces either side of the run on the real mountain, which is bare up there: something to rush
     * past, so you can feel how fast you're going. Kept well back from the edge flags, and only on ground
     * flat enough for a tree to stand on.
     */
    private static void grove(ServerWorld world, List<Vec3d> way) {
        int planted = 0;
        double along = 0, next = GROVE_EVERY;
        for (int i = 1; i < way.size() - 1; i++) {
            Vec3d here = way.get(i), d = way.get(i + 1).subtract(way.get(i - 1));
            along += here.distanceTo(way.get(i - 1));
            if (along < next) continue;
            next += GROVE_EVERY;
            Vec3d side = new Vec3d(-d.z, 0, d.x).normalize();
            for (int s : new int[]{-1, 1}) {
                // Not all at the same distance out, or it looks planted.
                double off = GROVE_FROM + Math.floorMod(i * 7 + s * 3, 6);
                int x = (int) Math.floor(here.x + side.x * off * s), z = (int) Math.floor(here.z + side.z * off * s);
                int foot = ground(world, x + 0.5, z + 0.5);
                boolean level = Math.abs(ground(world, x + 1.5, z + 0.5) - foot) <= 1 && Math.abs(ground(world, x + 0.5, z + 1.5) - foot) <= 1;
                BlockState under = world.getBlockState(new BlockPos(x, foot - 1, z));
                if (!level || !under.isSolidBlock(world, new BlockPos(x, foot - 1, z)) || !world.isAir(new BlockPos(x, foot + 1, z))) continue;
                tree(world, x, z, Block.NOTIFY_LISTENERS);
                planted++;
            }
        }
        Kokuhaku.LOG.info("Ski run: {} snowy spruces planted beside it", planted);
    }

    private static void hut(ServerWorld world) {
        BlockPos sign = BlockPos.ofFloored(HIRE);
        SkiResort.lodge(world, sign.getX(), sign.getZ(), COST);
    }

    /** Whether the real mountains came with this copy of the game. Without them, there's the old slope. */
    static boolean mountains() {
        return java.nio.file.Files.isDirectory(net.fabricmc.loader.api.FabricLoader.getInstance().getGameDir().resolve("kokuhaku-map"));
    }

    private static int ground(ServerWorld world, double x, double z) {
        int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
        world.getChunk(bx >> 4, bz >> 4);
        return world.getTopY(net.minecraft.world.Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, bx, bz);
    }

    /**
     * Off the top of the nearest real peak and down the way the snow goes: each step the lowest
     * ground that's still roughly towards the hut, round the trees and never back uphill if it can help it.
     */
    private static List<Vec3d> mountainRoute(ServerWorld world) {
        // The top of the south ridge, found when the map was put together.
        int bestX = PEAK_X, bestZ = PEAK_Z, best = ground(world, PEAK_X, PEAK_Z);
        List<Vec3d> points = new ArrayList<>();
        Vec3d at = new Vec3d(bestX + 0.5, best, bestZ + 0.5);
        points.add(at);
        Vec3d hut = new Vec3d(HIRE.x - 6, FLOOR, HIRE.z - 8);
        // Down to where the snow runs out. From there it's a walk, and the run ends.
        int bare = 0;
        for (int step = 0; step < MOST_STEPS && at.squaredDistanceTo(hut.x, at.y, hut.z) > 9 && bare < BARE_STEPS; step++) {
            double toHut = Math.atan2(hut.z - at.z, hut.x - at.x), bestScore = Double.MAX_VALUE;
            Vec3d next = null;
            for (int a = -CARVE_ANGLES; a <= CARVE_ANGLES; a++) {
                double angle = toHut + a * CARVE_STEP;
                double x = at.x + Math.cos(angle) * SKI_STEP, z = at.z + Math.sin(angle) * SKI_STEP;
                int y = ground(world, x, z);
                // Downhill is good, uphill is very bad, and straying from the hut costs a little.
                // A piste, not a fall: a steady drop, across the face where it's steep. Uphill is very bad.
                double rise = y - at.y, score = (rise > 0 ? rise * UPHILL : Math.abs(-rise - STEADY_DROP)) + Math.abs(a) * STRAY;
                // Never back over where you've just been: that's how you get stuck in a hollow.
                for (int back = Math.max(0, points.size() - 25); back < points.size() - 1; back++) {
                    Vec3d was = points.get(back);
                    if ((was.x - x) * (was.x - x) + (was.z - z) * (was.z - z) < 4) score += 1000;
                }
                if (score < bestScore) {
                    bestScore = score;
                    next = new Vec3d(x, y, z);
                }
            }
            at = next;
            points.add(at);
            boolean snow = world.getBlockState(BlockPos.ofFloored(at.x, at.y - 1, at.z)).isIn(net.minecraft.registry.tag.BlockTags.SNOW) || world.getBlockState(BlockPos.ofFloored(at.x, at.y, at.z)).isOf(Blocks.SNOW);
            bare = snow || step < SNOW_FROM ? 0 : bare + 1;
            if (bare >= BARE_STEPS) Kokuhaku.LOG.info("Ski run: off the snow at {} {} {}", (int) at.x, (int) at.y, (int) at.z);
            if (at.y < TREELINE) break;
        }
        // The last of it back onto the snow.
        for (int i = 0; i < BARE_STEPS && points.size() > 2; i++) points.remove(points.size() - 1);
        // Bumps smoothed, so the camera rides the snow instead of every block of it.
        List<Vec3d> smooth = new ArrayList<>();
        for (int i = 0; i < points.size(); i++) {
            double y = 0;
            int from = Math.max(0, i - SMOOTH), to = Math.min(points.size() - 1, i + SMOOTH);
            for (int n = from; n <= to; n++) y += points.get(n).y;
            // Averaged, but never down into the mountain: over a ridge the average is under the snow.
            Vec3d here = points.get(i), next = points.get(Math.min(points.size() - 1, i + 1));
            double floor = Math.max(here.y, ground(world, (here.x + next.x) / 2, (here.z + next.z) / 2));
            smooth.add(new Vec3d(here.x, Math.max(y / (to - from + 1), floor) + SKI_HEIGHT, here.z));
        }
        smooth = carved(world, smooth);
        Kokuhaku.LOG.info("Ski run from {} {} {}, {} points", bestX, best, bestZ, smooth.size());
        return smooth;
    }

    /**
     * Turns either side of the line the snow takes, so you carve down it instead of going straight: easing in at
     * the top and out at the bottom, and never into anything that stands up out of the snow.
     */
    private static List<Vec3d> carved(ServerWorld world, List<Vec3d> line) {
        double total = 0;
        for (int i = 1; i < line.size(); i++) total += flat(line.get(i), line.get(i - 1));
        List<Vec3d> out = new ArrayList<>();
        double along = 0;
        for (int i = 0; i < line.size(); i++) {
            Vec3d here = line.get(i);
            if (i > 0) along += flat(here, line.get(i - 1));
            Vec3d a = line.get(Math.max(0, i - 2)), b = line.get(Math.min(line.size() - 1, i + 2));
            Vec3d side = new Vec3d(-(b.z - a.z), 0, b.x - a.x);
            if (side.lengthSquared() < 1e-6) {
                out.add(here);
                continue;
            }
            side = side.normalize();
            double ease = Math.min(1, along / CARVE_EASE) * Math.min(1, (total - along) / CARVE_EASE);
            double off = CARVE * Math.sin(along / CARVE_WAVE * Math.PI * 2) * ease;
            double x = here.x + side.x * off, z = here.z + side.z * off;
            double snow = ground(world, x, z), under = here.y - SKI_HEIGHT;
            // A rock or a trunk there: keep to the line.
            if (snow > under + 1.2) out.add(here);
            else out.add(new Vec3d(x, Math.max(here.y, snow + SKI_HEIGHT), z));
        }
        return out;
    }

    private static double flat(Vec3d a, Vec3d b) {
        return Math.sqrt((a.x - b.x) * (a.x - b.x) + (a.z - b.z) * (a.z - b.z));
    }

    /** The way down, worked out once. */
    private static List<Vec3d> way(ServerWorld world) {
        if (way == null) way = mountains() ? mountainRoute(world) : route();
        return way;
    }

    static void build(ServerWorld world) {
        int flags = Block.NOTIFY_LISTENERS;
        long started = System.currentTimeMillis();
        if (!mountains()) {
            for (int x = TOP_X; x <= FLAT_TO_X; x++) {
                double top = height(x);
                int whole = (int) top;
                int layers = (int) ((top - whole) * LAYERS);
                for (int z = NORTH; z <= SOUTH; z++) {
                    for (int y = FLOOR - 1; y < whole; y++) world.setBlockState(new BlockPos(x, y, z), Blocks.SNOW_BLOCK.getDefaultState(), flags);
                    world.setBlockState(new BlockPos(x, FLOOR - 1, z), Blocks.SNOW_BLOCK.getDefaultState(), flags);
                    if (layers > 0) world.setBlockState(new BlockPos(x, whole, z), Blocks.SNOW.getDefaultState().with(SnowBlock.LAYERS, layers), flags);
                }
            }
            for (int x = TOP_X; x <= FLAT_TO_X; x += TREE_EVERY) {
                tree(world, x, NORTH - 3, flags);
                tree(world, x + 3, SOUTH + 4, flags);
            }
        }
        hut(world);
        // The mountain's real now, if it came with the game: the run's down that, and the lift goes up it.
        List<Vec3d> down = way(world);
        Vec3d top = down.get(0), next = down.get(Math.min(down.size() - 1, 4));
        Vec3d bottom = mountains() ? LIFT_BOTTOM : OLD_LIFT_BOTTOM;
        Vec3d summit = OLD_LIFT_TOP;
        if (mountains()) {
            // Just below the start, off to one side of it, so the last tower isn't in your way as you set off.
            Vec3d back = new Vec3d(bottom.x - top.x, 0, bottom.z - top.z).normalize(), heading = new Vec3d(next.x - top.x, 0, next.z - top.z).normalize();
            Vec3d side = new Vec3d(-heading.z, 0, heading.x);
            summit = top.add(back.multiply(10)).add(side.multiply(9));
        }
        SkiResort.chairlift(world, bottom, summit, down);
        if (mountains()) grove(world, down);
        // On the real mountain a gate at the top of every turn, so you weave through them.
        SkiResort.dress(world, down, mountains() ? CARVE_WAVE / 2 : 16);
        SkiResort.startSign(world, down);
        Kokuhaku.LOG.info("Mt. Chinetsu: lodge, lift and run ready in {} ms ({})", System.currentTimeMillis() - started, mountains() ? "the real mountain" : "the old slope");
    }

    /** Stopped at the hut with money in your pocket, you get asked once a day. */
    static void tick(RunState s, List<ServerPlayerEntity> living, Town town) {
        if (Living.active(s) || s.devoted) return;
        if (askedOn != s.day) {
            askedOn = s.day;
            asked.clear();
        }
        // Too near curfew: the hut's shutting, and you'd still be up there when it comes.
        if (s.minute + 30 >= RunManager.curfewOf(s)) return;
        for (ServerPlayerEntity p : living) {
            if (RunManager.inScene(p) || p.getPos().squaredDistanceTo(HIRE) > HIRE_REACH * HIRE_REACH || !asked.add(p.getUuid())) continue;
            List<Talk.Option> options = new ArrayList<>(List.of(Talk.option("Go on then.", q -> run(q, s, town))));
            if (Story.runs() >= Story.BOOK_FROM) options.add(Talk.option("Can I see the visitors' book?", q -> {
                if (!s.notes.contains(Story.book())) s.notes.add(Story.book());
                s.markDirty();
                Talk.say(q, "The visitors' book", Story.book(), Talk.leave("..."));
            }));
            options.add(Talk.leave("Not today."));
            Talk.say(p, "Ski hire", "One run, top to bottom. ¥" + COST + ". Nobody else has been up there all week.", options.toArray(new Talk.Option[0]));
        }
    }

    private static List<Vec3d> route() {
        List<Vec3d> points = new ArrayList<>();
        for (int i = 0; i <= POINTS; i++) {
            double t = i / (double) POINTS, x = TOP_X + 4 + (BOTTOM_X + 2 - TOP_X - 4) * t;
            points.add(new Vec3d(x, height(x) + SKI_HEIGHT, MIDDLE_Z + Math.sin(t * SWINGS) * SWING * (1 - t * 0.5)));
        }
        return points;
    }

    /** Carried along with the camera, a step behind it, so the ground's loaded under you when you get there. */
    private static void follow(ServerPlayerEntity p, int run, List<Vec3d> line, int from, int ticks, boolean skiing) {
        PathWalker walker = new PathWalker(line);
        // Hanging under the chair you'd fall between one move and the next, and land hurt at the top: so it's
        // little and often up there, and the fall is forgotten every time.
        int every = skiing ? FOLLOW_EVERY : LIFT_FOLLOW_EVERY;
        for (int t = every; t < ticks; t += every) {
            double done = skiing ? PathWalker.glide(t / (double) ticks) : t / (double) ticks;
            RunManager.later(from + t, () -> {
                if (!still(p, run)) return;
                Vec3d here = walker.at(done);
                p.fallDistance = 0;
                p.teleport(p.getServerWorld(), here.x, here.y - (skiing ? 0 : 2), here.z, p.getYaw(), 0f);
            });
        }
    }

    /** Developer testing only (KOKUHAKU_STAGE=slopes): the hut and the run from below, then a run with photographs. */
    static void devTour(ServerPlayerEntity p, RunState s, Town town) {
        // A day off, so nobody calls you down for school in the middle of it, and a clear one.
        s.day = 1;
        while (Schedule.isSchoolDay(s.day) || s.day == Festival.DAY) s.day++;
        p.getServerWorld().setWeather(12000, 0, false, false);
        RunManager.later(2, () -> Talk.choose(p, 0));
        s.minute = Integer.parseInt(System.getenv().getOrDefault("KOKUHAKU_SKI_MINUTE", String.valueOf(16 * 60)));
        RunManager.sendState(p, s);
        p.getServerWorld().setTimeOfDay(Schedule.worldTime(s.day, s.minute));
        double[][] views = {
                {-446.5, 26, -190.5, 125, 8}, {-466.5, 30, -194.5, -158, 4}, {-486.5, 34, -200.5, -140, 12},
                {-430.5, 70, -250.5, 120, 25}};
        int end = DevViews.tour(p, 20, views);
        RunManager.later(end, () -> {
            p.getAbilities().flying = false;
            p.sendAbilitiesUpdate();
            devRun(p, s, town);
        });
        for (int i = 1; i <= 24; i++) RunManager.later(end + 40 + i * 50, () -> DevViews.shot(p));
    }

    /** Developer testing only. */
    static void devRun(ServerPlayerEntity p, RunState s, Town town) {
        s.yen += COST;
        run(p, s, town);
    }

    private static void run(ServerPlayerEntity p, RunState s, Town town) {
        if (s.yen < COST) {
            RunManager.tell(p, "", "You can't afford it.");
            return;
        }
        s.yen -= COST;
        s.markDirty();
        Shadow.saw(s, "You went up the mountain alone. She was already at the top.");
        List<Vec3d> way = way(p.getServerWorld());
        double length = 0;
        for (int i = 1; i < way.size(); i++) length += way.get(i).distanceTo(way.get(i - 1));
        int ticks = (int) (length / BLOCKS_PER_TICK);
        Vec3d top = way.get(0), bottom = bottom(way);
        int run = ++nextRun;
        runs.put(p.getUuid(), run);
        RunManager.setBusy(p, true);
        RunManager.sendBlack(p, town.homes.get(0), FADE * 2, "");
        // Up on the chair first, if the lift's there to take you.
        List<Vec3d> lift = SkiResort.lift();
        int ride = 0;
        if (lift.size() >= 2) {
            double up = 0;
            for (int i = 1; i < lift.size(); i++) up += lift.get(i).distanceTo(lift.get(i - 1));
            ride = MathHelper.clamp((int) (up / LIFT_SPEED), LIFT_SHORTEST, LIFT_LONGEST);
            int rideTicks = ride;
            Vec3d on = lift.get(0);
            RunManager.later(FADE, () -> {
                if (still(p, run)) p.teleport(p.getServerWorld(), on.x, on.y - 2, on.z, p.getYaw(), 0f);
            });
            RunManager.later(FADE * 2, () -> {
                if (still(p, run)) RunManager.sendWalk(p, lift, rideTicks, LIFT_SCENE);
            });
            follow(p, run, lift, FADE * 2, ride, false);
            RunManager.later(FADE * 2 + ride, () -> {
                if (still(p, run)) RunManager.sendBlack(p, town.homes.get(0), FADE * 2, "");
            });
            ride += FADE * 2;
        }
        int start = ride;
        float facing = (float) (Math.toDegrees(Math.atan2(way.get(1).z - top.z, way.get(1).x - top.x)) - 90);
        RunManager.later(start + FADE, () -> {
            if (!still(p, run)) return;
            p.fallDistance = 0;
            p.teleport(p.getServerWorld(), top.x, top.y + 1, top.z, facing, 0f);
        });
        RunManager.later(start + FADE * 2, () -> {
            if (still(p, run)) RunManager.sendWalk(p, way, ticks, SKI_SCENE);
        });
        // You go down with the camera, so the mountain below is there when you reach it.
        follow(p, run, way, start + FADE * 2, ticks, true);
        final int base = start;
        RunManager.later(base + FADE * 2 + ticks / 2, () -> {
            if (still(p, run)) RunManager.tell(p, "", "There's someone at the top of the mountain, where you were. They weren't there before.");
        });
        RunManager.later(base + FADE * 2 + ticks + 2, () -> {
            if (!still(p, run)) return;
            runs.remove(p.getUuid());
            p.fallDistance = 0;
            p.teleport(p.getServerWorld(), bottom.x, bottom.y + 0.5, bottom.z, p.getYaw(), 0f);
            RunManager.setBusy(p, false);
        });
    }
}
