package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.ModSounds;
import com.kokuhaku.entity.StudentEntity;
import com.kokuhaku.world.town.Town;
import net.minecraft.block.BlockState;
import net.minecraft.block.DoorBlock;
import net.minecraft.block.enums.DoubleBlockHalf;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * She's in the house. Late, at home on your own: footsteps on the floor above you (or below), crossing a
 * room, unhurried. They stop. Then a door you can't see opens, slowly, by itself. If you go and look, there's
 * nothing there: an open door and an empty room. Hardly ever, and more in the last week, she's at the end of
 * the hall when you get there, and she comes at you.
 *
 * Never in the first week, never two nights running, and never on top of anything else.
 */
final class InTheHouse {
    private static final int FIRST_DAY = 6, CHECK_EVERY = 20;
    /** Nights between one visit and the next, by week. */
    private static final int[] NIGHTS_BETWEEN = {99, 4, 3, 2};
    /** Ticks between her steps, the quiet before the door, how long you've got to go and look, how long she'll stand. */
    private static final int STEP_EVERY = 11, DOOR_AFTER = 34, WAITS = 20 * 45, STANDS = 36, COMES_FOR = 20 * 10;
    /** How near the door (or where the steps stopped) counts as having gone to look, where she stands in the hall, her pace. */
    private static final double LOOKED = 3.2, HALL_NEAR = 5, HALL_FAR = 12, CAUGHT = 1.4, PACE_FROM = 0.1, PACE_TO = 0.34;
    /** A floor away, and how far another player can be and still not count as being with you. */
    private static final int FLOOR = 3;
    private static final double COMPANY = 16;
    private static final Random RANDOM = new Random();

    private enum Stage { STEPS, LISTENING, HALL, OVER }

    private static final class Scene {
        final ServerPlayerEntity p;
        final List<Vec3d> steps;
        final BlockPos door;
        final Vec3d stopped;
        final boolean above, sameFloor;
        Stage stage = Stage.STEPS;
        int age, waited;
        StudentEntity her;
        Vec3d herAt;
        int herAge;

        Scene(ServerPlayerEntity p, List<Vec3d> steps, BlockPos door, boolean above, boolean sameFloor) {
            this.p = p;
            this.steps = steps;
            this.door = door;
            this.stopped = steps.get(steps.size() - 1);
            this.above = above;
            this.sameFloor = sameFloor;
        }
    }

    private static final Map<UUID, Scene> scenes = new HashMap<>();
    private static int lastDay = 0;

    private InTheHouse() {
    }

    static void clear() {
        for (Scene sc : scenes.values()) if (sc.her != null) sc.her.discard();
        scenes.clear();
        lastDay = 0;
    }

    /** Developer testing only: how it ends ("hall" or "empty"), set by a dev stage. */
    static String devEnding;
    private static final boolean DEV_GO = "1".equals(System.getenv("KOKUHAKU_HOUSEGO"));

    private static String forced() {
        return devEnding != null ? devEnding : System.getenv("KOKUHAKU_HOUSE");
    }

    /** Every tick: the scenes going on, and once a second, whether tonight's the night. */
    static void tick(RunState s, List<ServerPlayerEntity> living, boolean playing, int ticks) {
        if (!scenes.isEmpty()) {
            for (Scene sc : new ArrayList<>(scenes.values())) run(sc, s, playing);
        }
        if (!playing || ticks % CHECK_EVERY != 0 || !s.started || s.status != RunState.Status.PLAYING || forced() != null) return;
        if (lastDay > s.day) lastDay = 0; // a new run
        if (s.day < FIRST_DAY || s.devoted || Living.active(s) || Kept.on(s) || Festival.on(s)) return;
        if (lastDay > 0 && s.day - lastDay < NIGHTS_BETWEEN[Dread.week(s) - 1]) return;
        if (s.minute < Schedule.EVENING + 60 || s.minute >= RunManager.curfewOf(s) - 5) return;
        for (ServerPlayerEntity p : living) {
            if (!free(p, s, living) || RANDOM.nextFloat() >= Dread.chance(s, 0f, 1 / 500f, 1 / 300f, 1 / 180f)) continue;
            if (begin(p, s)) return;
        }
    }

    /** She's in this player's house just now. */
    static boolean active(ServerPlayerEntity p) {
        return scenes.containsKey(p.getUuid());
    }

    /** At home, on your own, and nothing else going on. */
    private static boolean free(ServerPlayerEntity p, RunState s, List<ServerPlayerEntity> living) {
        if (scenes.containsKey(p.getUuid()) || Accomplice.is(p) || Ward.isAdmitted(p) || RunManager.inScene(p) || Talk.waiting(p)
                || Knock.atTheDoor(p) || Overnight.active(p) || Chase.active(p) || WalkScene.active(p) || !Dread.ready(p, s)
                || WindowFace.watching(p) || !ScareDirector.mayFire(p, s, ScareDirector.Kind.SET_PIECE)) return false;
        if (!RunManager.inHouse(p, RunManager.homeFor(s, p))) return false;
        for (ServerPlayerEntity other : living) if (other != p && other.getWorld() == p.getWorld() && other.distanceTo(p) < COMPANY) return false;
        return true;
    }

    private static boolean sees(ServerPlayerEntity p, Vec3d at) {
        var ray = new RaycastContext(p.getEyePos(), at, RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, p);
        return p.getServerWorld().raycast(ray).getType() == HitResult.Type.MISS;
    }

    private static Vec3d floorOf(BlockPos cell) {
        return new Vec3d(cell.getX() + 0.5, cell.getY(), cell.getZ() + 0.5);
    }

    /** Where in the house she walks: a floor above or below if there is one, the next room if not. False if nowhere. */
    static boolean begin(ServerPlayerEntity p, RunState s) {
        ServerWorld world = p.getServerWorld();
        Town.Home home = RunManager.homeFor(s, p);
        Set<BlockPos> cells = Interior.cells(home);
        if (cells.isEmpty()) return false;
        int y = p.getBlockY();
        List<BlockPos> above = new ArrayList<>(), below = new ArrayList<>(), beyond = new ArrayList<>();
        for (BlockPos c : cells) {
            if (!RunManager.standable(world, c)) continue;
            int dy = c.getY() - y;
            if (dy >= FLOOR) above.add(c);
            else if (dy <= -FLOOR) below.add(c);
            else if (Math.abs(dy) <= 1 && c.getSquaredDistance(p.getBlockPos()) >= 49 && !sees(p, floorOf(c).add(0, 1.5, 0))) beyond.add(c);
        }
        boolean up = !above.isEmpty();
        List<BlockPos> where = up ? above : !below.isEmpty() ? below : beyond;
        if (where.isEmpty()) return false;
        // From one side of a room to the other: a start, and the furthest spot on the same level within a few steps.
        BlockPos from = where.get(RANDOM.nextInt(where.size())), to = from;
        double best = 0;
        for (BlockPos c : where) {
            double d = c.getSquaredDistance(from);
            if (c.getY() == from.getY() && d <= 81 && d > best) {
                best = d;
                to = c;
            }
        }
        Vec3d a = floorOf(from), b = floorOf(to);
        int count = Math.max(4, Math.min(9, (int) Math.round(a.distanceTo(b) / 0.9)));
        List<Vec3d> steps = new ArrayList<>();
        for (int i = 0; i < count; i++) steps.add(a.lerp(b, count == 1 ? 1 : i / (double) (count - 1)).add(0, 0.1, 0));
        BlockPos door = doorNear(world, home, cells, to);
        Scene sc = new Scene(p, steps, door, up, where == beyond);
        scenes.put(p.getUuid(), sc);
        lastDay = s.day;
        Dread.mark(p, steps.size() * STEP_EVERY + DOOR_AFTER + WAITS, ScareDirector.Kind.SET_PIECE);
        Kokuhaku.LOG.info("In the house: {} steps {} {} ({}), door {}", count, up ? "above" : where == below ? "below" : "next door to", p.getGameProfile().getName(),
                to.toShortString(), door == null ? "none" : door.toShortString());
        // The house going quiet the wrong way: something too low to hear, and the edges of things darkening.
        Fx.to(p).sound(ModSounds.RUMBLE_SUB, 0.45f, 0.85f).vignette(0.4f, steps.size() * STEP_EVERY + DOOR_AFTER + 160).send();
        return true;
    }

    /** A door of the house (not the way out) near where her steps stopped, shut: the one that opens. */
    private static BlockPos doorNear(ServerWorld world, Town.Home home, Set<BlockPos> cells, BlockPos near) {
        BlockPos front = RunManager.frontDoor(world, home), best = null;
        double bestD = 12 * 12;
        for (BlockPos c : cells) {
            if (Math.abs(c.getY() - near.getY()) > 1 || c.getSquaredDistance(near) > 12 * 12) continue;
            for (Direction way : Direction.Type.HORIZONTAL) {
                BlockPos at = c.offset(way);
                BlockState state = world.getBlockState(at);
                if (!(state.getBlock() instanceof DoorBlock door) || door.isOpen(state)) continue;
                if (state.get(DoorBlock.HALF) != DoubleBlockHalf.LOWER) at = at.down();
                if (at.equals(front) || front != null && at.equals(front.down())) continue;
                double d = at.getSquaredDistance(near);
                if (d < bestD) {
                    bestD = d;
                    best = at.toImmutable();
                }
            }
        }
        return best;
    }

    private static void end(Scene sc) {
        sc.stage = Stage.OVER;
        if (sc.her != null) sc.her.discard();
        sc.her = null;
        scenes.remove(sc.p.getUuid());
    }

    private static void run(Scene sc, RunState s, boolean playing) {
        ServerPlayerEntity p = sc.p;
        // Gone, or somewhere else, or something else has them now: it's over, and nobody's in the hall.
        if (Dread.gone(p) || !playing || s.status != RunState.Status.PLAYING || RunManager.inScene(p) || Talk.waiting(p) || Knock.atTheDoor(p)
                || !RunManager.inHouse(p, RunManager.homeFor(s, p))) {
            end(sc);
            return;
        }
        sc.age++;
        switch (sc.stage) {
            case STEPS -> steps(sc);
            case LISTENING -> listening(sc, s);
            case HALL -> hall(sc, s);
            default -> end(sc);
        }
    }

    private static void steps(Scene sc) {
        ServerPlayerEntity p = sc.p;
        int i = (sc.age - 1) / STEP_EVERY;
        if ((sc.age - 1) % STEP_EVERY == 0 && i < sc.steps.size()) {
            Sfx.at(p, SoundEvents.BLOCK_WOOD_STEP, sc.steps.get(i), 1f, 0.75f + RANDOM.nextFloat() * 0.1f);
            if (i == 2) Sfx.heartbeat(p, false);
        }
        int done = sc.steps.size() * STEP_EVERY;
        if (sc.age == done + 6) {
            RunManager.tell(p, "", sc.sameFloor ? "Footsteps, in the next room. Then they stop."
                    : sc.above ? "Someone's walking about upstairs. Then they stop." : "Someone's walking about downstairs. Then they stop.");
        }
        if (sc.age < done + DOOR_AFTER) return;
        // A door opens on its own, slowly. Everyone near enough hears that one: it really is open.
        ServerWorld world = p.getServerWorld();
        BlockState state = sc.door == null ? null : world.getBlockState(sc.door);
        if (state != null && state.getBlock() instanceof DoorBlock door && !door.isOpen(state)) door.setOpen(null, world, state, sc.door, true);
        else Sfx.at(p, SoundEvents.BLOCK_WOODEN_DOOR_OPEN, sc.stopped.add(0, 1, 0), 0.8f, 0.7f);
        Sfx.at(p, ModSounds.STING_REVERSE, sc.stopped.add(0, 1, 0), 0.25f, 0.8f);
        sc.stage = Stage.LISTENING;
        sc.waited = 0;
    }

    /** Where you'd be, having gone to look: by the open door, or where the steps stopped, on that floor. */
    private static boolean looked(Scene sc) {
        Vec3d at = sc.p.getPos();
        Vec3d[] spots = sc.door == null ? new Vec3d[]{sc.stopped} : new Vec3d[]{Vec3d.ofBottomCenter(sc.door), sc.stopped};
        for (Vec3d spot : spots) {
            if (Math.abs(at.y - spot.y) <= 2 && Math.hypot(at.x - spot.x, at.z - spot.z) <= LOOKED) return true;
        }
        return false;
    }

    private static void listening(Scene sc, RunState s) {
        ServerPlayerEntity p = sc.p;
        if (++sc.waited > WAITS) {
            // You never went to look. It's quiet again. You'll never know.
            end(sc);
            return;
        }
        // Developer testing only: KOKUHAKU_HOUSEGO=1 goes to look, where the steps stopped, a while after the door.
        if (DEV_GO && sc.waited == 60) {
            Vec3d to = sc.door != null ? Vec3d.ofBottomCenter(sc.door) : sc.stopped;
            p.teleport(p.getServerWorld(), to.x, to.y, to.z, p.getYaw(), 0f);
            Kokuhaku.LOG.info("In the house (dev): went to look, at {}", BlockPos.ofFloored(to).toShortString());
        }
        if (!looked(sc)) return;
        boolean hall = "hall".equals(forced()) || !"empty".equals(forced()) && RANDOM.nextFloat() < Dread.chance(s, 0f, 0.12f, 0.25f, 0.4f);
        if (hall && standsInTheHall(sc, s)) return;
        // Nothing. An open door, an empty room, and the house's ordinary noises.
        Kokuhaku.LOG.info("In the house: {} went to look, and there was nobody", p.getGameProfile().getName());
        RunManager.later(25, () -> {
            if (!Dread.gone(p)) RunManager.tell(p, "", "There's nobody there.");
        });
        BlockPos door = sc.door;
        if (door != null && RANDOM.nextBoolean()) {
            // As you turn to go, it swings shut behind you.
            ServerWorld world = p.getServerWorld();
            RunManager.later(90, () -> {
                BlockState state = world.getBlockState(door);
                if (state.getBlock() instanceof DoorBlock d && d.isOpen(state)) d.setOpen(null, world, state, door, false);
            });
        }
        Dread.mark(p, 120);
        end(sc);
    }

    /** At the end of the hall, in plain sight, facing you. False if there's nowhere she'd be seen from. */
    private static boolean standsInTheHall(Scene sc, RunState s) {
        ServerPlayerEntity p = sc.p;
        ServerWorld world = p.getServerWorld();
        Vec3d eyes = p.getEyePos(), facing = p.getRotationVec(1f);
        BlockPos best = null;
        double bestScore = -9;
        for (BlockPos c : Interior.cells(RunManager.homeFor(s, p))) {
            if (Math.abs(c.getY() - p.getBlockY()) > 1 || !RunManager.standable(world, c)) continue;
            Vec3d at = floorOf(c);
            double d = at.distanceTo(p.getPos());
            if (d < HALL_NEAR || d > HALL_FAR) continue;
            if (!sees(p, at.add(0, 1.5, 0)) || !sees(p, at.add(0, 0.4, 0))) continue;
            // Best ahead of you and well down the hall.
            double score = facing.dotProduct(at.add(0, 1.5, 0).subtract(eyes).normalize()) + d / HALL_FAR * 0.5;
            if (score > bestScore) {
                bestScore = score;
                best = c;
            }
        }
        if (best == null) return false;
        StudentEntity e = Kokuhaku.STUDENT.create(world);
        if (e == null) return false;
        Vec3d at = floorOf(best);
        float yaw = (float) (Math.toDegrees(Math.atan2(p.getZ() - at.z, p.getX() - at.x)) - 90);
        e.refreshPositionAndAngles(at.x, at.y, at.z, yaw, 0f);
        e.setBodyYaw(yaw);
        e.setHeadYaw(yaw);
        e.setSkin(s.freeYandere());
        e.setPeek(StudentEntity.SILHOUETTE);
        e.setAiDisabled(true);
        e.setNoGravity(true);
        world.spawnEntity(e);
        sc.her = e;
        sc.herAt = at;
        sc.herAge = 0;
        sc.stage = Stage.HALL;
        Shadow.saw(s, "One night she was in your house, at the end of the hall, and she came at you.");
        Kokuhaku.LOG.info("In the house: she's at the end of the hall, {} blocks from {}", (int) at.distanceTo(p.getPos()), p.getGameProfile().getName());
        Fx f = Fx.to(p).sound(ModSounds.HEARTBEAT_FAST, 0.9f, 1f).vignette(0.7f, STANDS + COMES_FOR).desaturate(0.6f, STANDS + COMES_FOR, 10);
        // If she isn't in front of you, your head goes to her by itself.
        if (bestScore < 0.75) f.lookAt(at.add(0, 1.5, 0), 18, Fx.Ease.SMOOTH);
        f.send();
        Dread.mark(p, STANDS + COMES_FOR + 60);
        return true;
    }

    /** She stands there. Then she comes, faster with every step, and doesn't stop. */
    private static void hall(Scene sc, RunState s) {
        ServerPlayerEntity p = sc.p;
        StudentEntity e = sc.her;
        if (e == null || e.isRemoved() || ++sc.herAge > STANDS + COMES_FOR || Math.abs(p.getY() - sc.herAt.y) > 2.5) {
            end(sc);
            return;
        }
        Vec3d to = p.getPos().subtract(sc.herAt);
        float yaw = (float) (Math.toDegrees(Math.atan2(to.z, to.x)) - 90);
        e.setHeadYaw(yaw);
        if (sc.herAge < STANDS) return;
        double flat = Math.hypot(to.x, to.z);
        if (flat < CAUGHT) {
            Kokuhaku.LOG.info("In the house: she reached {}", p.getGameProfile().getName());
            int[] f = SetPieces.face(s);
            Fx.to(p).sound(ModSounds.STING_SLAM, 1f, 1f).sound(ModSounds.STING_SCREECH, 0.6f, 1f)
                    .face(f[0], 16, SetPieces.faceStyle(f))
                    .shake(1.2f, 16).glitch(0.8f, 8).flash(0xFFB00010, 5).pulse(0.8f, 50)
                    .hold(16).fadeOut(1).hold(10).fadeIn(24)
                    .send();
            Dread.mark(p, 60);
            end(sc);
            return;
        }
        float t = Math.min(1f, (sc.herAge - STANDS) / 40f);
        double pace = PACE_FROM + (PACE_TO - PACE_FROM) * t * t;
        Vec3d step = new Vec3d(to.x, 0, to.z).normalize().multiply(Math.min(pace, flat));
        sc.herAt = sc.herAt.add(step);
        e.refreshPositionAndAngles(sc.herAt.x, sc.herAt.y, sc.herAt.z, yaw, 0f);
        e.setBodyYaw(yaw);
        if ((sc.herAge - STANDS) % Math.max(3, 7 - (int) (t * 4)) == 0) Sfx.at(p, SoundEvents.BLOCK_WOOD_STEP, sc.herAt, 0.9f, 0.8f);
    }

    /** Developer testing only: it starts now, wherever in the house you are. KOKUHAKU_HOUSE=hall or empty says how it ends. */
    static void dev(ServerPlayerEntity p, RunState s) {
        if (!begin(p, s)) {
            Kokuhaku.LOG.warn("In the house: nowhere in {}'s home for her to walk", p.getGameProfile().getName());
            RunManager.tell(p, "", "(Testing: nowhere in this house for her to walk.)");
        }
    }
}
