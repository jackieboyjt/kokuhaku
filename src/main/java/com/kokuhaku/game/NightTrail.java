package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.entity.StudentEntity;
import com.kokuhaku.net.Net;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.block.BlockState;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.Heightmap;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Once a run, out at the ski ground after dark, at the edge of the lamps: small footprints in the snow, leading away
 * from you into the dark. Not yours. You follow them, and the camera's behind you all the way, watching you go
 * (TrailScene, on the client). Where they stop, you stop, and there's someone standing further on, where there
 * aren't any prints at all. You turn round, and you're back in your own head, and then it's a race back to the lamps.
 * She doesn't hurry at first. Get back under the lights before she reaches you; if she does, it's a hand on your
 * shoulder in the dark, the same as after curfew.
 */
final class NightTrail {
    /** Kept in RunState.zonesSeen: it only ever happens once a run. */
    static final int TRAIL = 1 << 27;
    /** How long the trail is, and how far out past the yard's edge it has to take you. */
    private static final double SHORTEST = 14, LONGEST = 30, OUT_PAST = 15, FROM_THE_EDGE = 24, HER_BEYOND = 6.5;
    /** A slow walk, in blocks a second (TrailScene.PACE). */
    private static final double PACE = 2.45;
    /** Her stride, and how far apart her feet are. */
    private static final double STRIDE = 0.78, APART = 0.17;
    /** The scene, in ticks from its start: you start walking, stop, see her, turn, and come back into your own eyes. */
    private static final int WALK_FROM = 20, SEE_AFTER = 24, SHE_APPEARS = 12, LOOK = 48, TURN_BEFORE_FLY = 16, FLY = 32;
    /** Then the race: a moment before she moves, how fast she comes by difficulty, and how close is too close. */
    private static final int GRACE = 22, LONGEST_CHASE = 20 * 80, HEARTBEAT_EVERY = 80;
    private static final double[] HER_SPEED = {0.21, 0.225, 0.24, 0.255};
    private static final double CAUGHT = 1.3, KEEPS_UP = 18, CATCHING_UP = 1.6, HER_STEP = 1.1;
    /** In-game minutes before curfew it can still start: the whole of it, run included, takes most of an hour. */
    private static final int BEFORE_CURFEW = 70;

    /** Where you start, where the prints stop, where she is, and how much of the way is snow, 0..1. */
    private record Plan(Vec3d start, Vec3d end, Vec3d her, double snow) {
    }

    private static final class Run {
        ServerPlayerEntity p;
        Plan plan;
        StudentEntity her;
        int age, stop, seen, turn, fly, end;
        double walked;
        Vec3d lastStep;
        boolean testing;
    }

    private static final Map<UUID, Run> runs = new HashMap<>();

    private NightTrail() {
    }

    static void clear() {
        runs.values().forEach(r -> {
            if (r.her != null) r.her.discard();
        });
        runs.clear();
    }

    static boolean active(ServerPlayerEntity p) {
        return runs.containsKey(p.getUuid());
    }

    /** Out there at night, on your own, near enough the yard's edge for the prints to lead you out of it. */
    static boolean could(Zones.Ctx c) {
        RunState s = c.s();
        ServerPlayerEntity p = c.p();
        return c.night() && !c.seen(TRAIL) && !s.devoted && !s.mystery().yanderes.isEmpty() && s.minute < s.difficulty.curfew - BEFORE_CURFEW
                && s.minute >= 18 * 60 && !Accomplice.is(p) && !p.isTouchingWater() && padDistance(p.getX(), p.getZ()) <= FROM_THE_EDGE
                && Grab.alone(p, p.server.getPlayerManager().getPlayerList());
    }

    /** The zone's event: lay the trail and take you along it, if there's a way out of the lamps from here. */
    static void start(Zones.Ctx c) {
        start(c.p(), c.s(), false);
    }

    private static boolean start(ServerPlayerEntity p, RunState s, boolean testing) {
        if (active(p)) return true;
        ServerWorld world = p.getServerWorld();
        Plan plan = plan(world, p.getPos());
        if (plan == null) {
            Kokuhaku.LOG.info("Night trail: no clear way out of the lamps from {}", p.getBlockPos().toShortString());
            return false;
        }
        s.zonesSeen |= TRAIL;
        s.markDirty();
        Run run = new Run();
        run.p = p;
        run.plan = plan;
        run.testing = testing;
        double length = plan.end().subtract(plan.start()).horizontalLength();
        int walk = (int) Math.ceil(length / PACE * 20) + 8;
        run.stop = WALK_FROM + walk;
        run.seen = run.stop + SEE_AFTER;
        run.turn = run.seen + LOOK;
        run.fly = run.turn + TURN_BEFORE_FLY;
        run.end = run.fly + FLY;
        runs.put(p.getUuid(), run);
        lay(world, plan);
        RunManager.setBusy(p, true);
        RunManager.hush(p, run.end + LONGEST_CHASE);
        PacketByteBuf buf = PacketByteBufs.create();
        for (Vec3d v : List.of(plan.start(), plan.end(), plan.her())) {
            buf.writeDouble(v.x);
            buf.writeDouble(v.y);
            buf.writeDouble(v.z);
        }
        buf.writeIntArray(new int[]{WALK_FROM, run.stop, run.seen, run.turn, run.fly, run.end});
        ServerPlayNetworking.send(p, Net.TRAIL, buf);
        Kokuhaku.LOG.info("Night trail: {} follows the prints from {} to {} ({} ticks)", p.getGameProfile().getName(), BlockPos.ofFloored(plan.start()).toShortString(),
                BlockPos.ofFloored(plan.end()).toShortString(), run.end);
        return true;
    }

    /** Her prints, there already, going away from you: from a step in front of you to where they stop. */
    private static void lay(ServerWorld world, Plan plan) {
        Vec3d from = new Vec3d(plan.start().x, 0, plan.start().z), to = new Vec3d(plan.end().x, 0, plan.end().z);
        Vec3d dir = to.subtract(from).normalize(), side = new Vec3d(-dir.z, 0, dir.x);
        float yaw = (float) Math.toDegrees(Math.atan2(-dir.x, dir.z));
        double length = to.subtract(from).length() + 0.9;
        int n = 0;
        for (double d = 1.6; d <= length; d += STRIDE, n++) {
            Vec3d foot = from.add(dir.multiply(d)).add(side.multiply(n % 2 == 0 ? APART : -APART));
            SkiGrounds.print(world, new Vec3d(foot.x, SkiGrounds.snowTop(world, foot.x, foot.z), foot.z), yaw);
        }
    }

    static void tick(RunState s) {
        for (Run run : new ArrayList<>(runs.values())) {
            ServerPlayerEntity p = run.p;
            run.age++;
            if (p.isRemoved() || !p.isAlive() || RunManager.isGhost(p)) {
                end(run);
                continue;
            }
            if (run.age < run.end) {
                scene(run, s);
                continue;
            }
            if (run.age == run.end) {
                RunManager.setBusy(p, false);
                // Yours again, and she's coming: the dread, all at once.
                Sfx.drone(p, "drone_dread", 0.8f, 12);
                // "Run." goes up on the screen the moment it's yours again: TrailScene puts it there itself, ahead of anything waiting.
                run.lastStep = run.her == null ? null : run.her.getPos();
                Shadow.saw(s, "At the ski ground after dark you followed small footprints out past the lamps. She was standing where they stopped.");
                continue;
            }
            chase(run, s);
        }
    }

    private static void scene(Run run, RunState s) {
        ServerPlayerEntity p = run.p;
        ServerWorld world = p.getServerWorld();
        if (run.age == run.stop + SHE_APPEARS) {
            StudentEntity her = Kokuhaku.STUDENT.create(world);
            if (her != null) {
                Vec3d at = run.plan.her();
                her.refreshPositionAndAngles(at.x, at.y, at.z, facing(at, run.plan.end()), 0f);
                her.setBodyYaw(her.getYaw());
                her.setHeadYaw(her.getYaw());
                her.setSkin(s.freeYandere());
                her.setPeek(StudentEntity.SILHOUETTE);
                her.setAiDisabled(true);
                her.setNoGravity(true);
                her.noClip = true;
                world.spawnEntity(her);
                run.her = her;
            }
        }
        // Where the prints stop, a word behind you. Then she's there, further on, where there aren't any prints.
        if (run.age == run.stop + 2) Frights.whisper(p);
        if (run.age == run.seen) {
            Zones.sound(world, run.plan.her(), SoundEvents.BLOCK_SNOW_STEP, 0.5f, 0.7f);
            Sfx.drone(p, "static_loop", 0.22f, 30);
            Frights.crackle(p, s, 0.3f);
        }
        if (run.age == run.turn) Sfx.heartbeat(p, false);
        if (run.age == run.fly + FLY / 2) Sfx.heartbeat(p, true);
        if (run.testing && (run.age - WALK_FROM) % 20 == 0 && run.age >= WALK_FROM) shot(p);
        if (run.testing && (run.age == run.turn + 8 || run.age == run.fly + 10 || run.age == run.fly + 22 || run.age == run.end - 1)) shot(p);
    }

    /** Coming after you at a walk that's nearly yours. Get back under the lamps. */
    private static void chase(Run run, RunState s) {
        ServerPlayerEntity p = run.p;
        int since = run.age - run.end;
        if (run.testing && since % 20 == 12 && since < 200) shot(p);
        if (since % 20 == 0) p.addStatusEffect(new StatusEffectInstance(StatusEffects.SPEED, 50, 0, false, false));
        if (inTheLamps(p.getX(), p.getZ()) || p.hasVehicle() || since > LONGEST_CHASE) {
            end(run);
            Kokuhaku.LOG.info("Night trail: {} got back to the lamps", p.getGameProfile().getName());
            RunManager.later(10, () -> Zones.murmur(p, "Under the lamps, you look back. Nobody. Two lines of prints in the snow: yours, and small ones, right behind them."));
            Shadow.saw(s, "She came after you across the snow, right to the edge of the lamps, and no further.");
            return;
        }
        StudentEntity her = run.her;
        if (her == null || her.isRemoved()) return;
        Vec3d from = her.getPos(), to = p.getPos().subtract(from);
        double gap = to.horizontalLength();
        if (gap < CAUGHT && Math.abs(to.y) < 3) {
            Kokuhaku.LOG.info("Night trail: she caught {} in the snow", p.getGameProfile().getName());
            end(run);
            if (run.testing && System.getenv("KOKUHAKU_ZONE_GRAB") == null) {
                Frights.spunRound(p, s, "A hand on your shoulder. (Testing: let go.)");
                return;
            }
            // Her face, right up against yours, and then the dark.
            RunManager.setBusy(p, true);
            Frights.face(p, s, 16);
            RunManager.later(16, () -> {
                RunManager.setBusy(p, false);
                if (p.isDisconnected() || p.isRemoved() || RunManager.isOut(p) || s.status != RunState.Status.PLAYING) return;
                RunManager.caughtOutside(p, s);
            });
            return;
        }
        if (since >= GRACE && gap > 0.01) {
            double speed = HER_SPEED[s.difficulty.ordinal()] * (gap > KEEPS_UP ? CATCHING_UP : 1);
            Vec3d step = new Vec3d(to.x, 0, to.z).normalize().multiply(Math.min(gap, speed));
            from = from.add(step.x, 0, step.z);
            from = new Vec3d(from.x, stand(p.getServerWorld(), from.x, from.z, from.y), from.z);
        }
        float yaw = facing(from, p.getPos());
        her.refreshPositionAndAngles(from.x, from.y, from.z, yaw, 0f);
        her.setBodyYaw(yaw);
        her.setHeadYaw(yaw);
        // Her feet in the snow behind you, closer each time you hear them.
        if (run.lastStep != null && from.squaredDistanceTo(run.lastStep) > HER_STEP * HER_STEP) {
            run.lastStep = from;
            Zones.sound(p.getServerWorld(), from, SoundEvents.BLOCK_SNOW_STEP, 0.9f, 0.85f + Zones.RANDOM.nextFloat() * 0.1f);
        }
        // Your heart, a beat at a time: the sound's a few seconds long, so not too often.
        if (since % HEARTBEAT_EVERY == 0) Sfx.heartbeat(p, gap < 9);
        // Closing on you: the picture breaks up, worse the nearer she is.
        if (gap < 7 && since % 16 == 0) Frights.crackle(p, s, (float) (1 - gap / 7));
    }

    private static void end(Run run) {
        runs.remove(run.p.getUuid());
        if (run.her != null) run.her.discard();
        RunManager.setBusy(run.p, false);
        RunManager.hush(run.p, 0);
    }

    private static float facing(Vec3d from, Vec3d to) {
        return (float) (Math.toDegrees(Math.atan2(to.z - from.z, to.x - from.x)) - 90);
    }

    // ------------------------------------------------------------------ where

    /** How far outside the snowed yard, and its lamps, a spot is: 0 inside it. */
    private static double padDistance(double x, double z) {
        double dx = Math.max(0, Math.max(SkiResort.PAD_WEST - x, x - SkiResort.PAD_EAST)), dz = Math.max(0, Math.max(SkiResort.PAD_NORTH - z, z - SkiResort.PAD_SOUTH));
        return Math.sqrt(dx * dx + dz * dz);
    }

    /** Well inside the yard, under the lamps: this far in from its edge. */
    private static final int IN_THE_LAMPS = 6;

    private static boolean inTheLamps(double x, double z) {
        return x >= SkiResort.PAD_WEST + IN_THE_LAMPS && x <= SkiResort.PAD_EAST - IN_THE_LAMPS && z >= SkiResort.PAD_NORTH + IN_THE_LAMPS && z <= SkiResort.PAD_SOUTH - IN_THE_LAMPS;
    }

    /** Where you'd be standing at x, z: on whatever's solid there, a snow layer's real top included. */
    private static double stand(ServerWorld world, double x, double z, double near) {
        int top = SkiResort.ground(world, x, z, Heightmap.Type.MOTION_BLOCKING_NO_LEAVES);
        for (int y = top; y >= top - 3; y--) {
            BlockPos at = BlockPos.ofFloored(x, y, z);
            BlockState state = world.getBlockState(at);
            VoxelShape shape = state.getCollisionShape(world, at);
            if (!shape.isEmpty()) return y + shape.getMax(Direction.Axis.Y);
        }
        return near;
    }

    /** Room for a body here, and nothing wet. */
    private static boolean room(ServerWorld world, double x, double y, double z) {
        if (!world.getFluidState(BlockPos.ofFloored(x, y + 0.2, z)).isEmpty()) return false;
        // Anything lower than a step up, you just walk onto.
        return world.isSpaceEmpty(new Box(x - 0.35, y + 0.55, z - 0.35, x + 0.35, y + 1.85, z + 0.35));
    }

    /**
     * The way out: straight, walkable, with nothing in the way, out of the lamps into the dark, and away from the
     * middle of the yard so that turning round faces you back to it.
     */
    private static Plan plan(ServerWorld world, Vec3d you) {
        double cx = (SkiResort.PAD_WEST + SkiResort.PAD_EAST) / 2.0, cz = (SkiResort.PAD_NORTH + SkiResort.PAD_SOUTH) / 2.0;
        Vec3d out = new Vec3d(you.x - cx, 0, you.z - cz).normalize();
        Plan best = null;
        double bestScore = -9;
        for (int k = 0; k < 36; k++) {
            double a = k * Math.PI * 2 / 36;
            Vec3d dir = new Vec3d(Math.cos(a), 0, Math.sin(a));
            double away = dir.dotProduct(out);
            if (away < 0.25) continue;
            for (double length = SHORTEST; length <= LONGEST; length += 2) {
                Vec3d end = you.add(dir.multiply(length));
                if (padDistance(end.x, end.z) < OUT_PAST) continue;
                Plan plan = walkable(world, you, dir, length);
                if (plan == null) {
                    if (System.getenv("KOKUHAKU_STAGE") != null) Kokuhaku.LOG.info("Night trail: not at {} degrees: {}", k * 10, why);
                    break;
                }
                // Straight out of the yard if it can, and not a step longer than it has to be.
                double score = away + plan.snow() - length / 100;
                if (score > bestScore) {
                    bestScore = score;
                    best = plan;
                }
                break;
            }
        }
        return best;
    }

    private static boolean snowy(ServerWorld world, BlockPos at) {
        return world.getBlockState(at).isOf(net.minecraft.block.Blocks.SNOW) || world.getBlockState(at).isOf(net.minecraft.block.Blocks.SNOW_BLOCK)
                || world.getBlockState(at.up()).isOf(net.minecraft.block.Blocks.SNOW);
    }

    /** Developer testing only: why the last way out was no good. */
    private static String why = "";

    private static Plan walkable(ServerWorld world, Vec3d you, Vec3d dir, double length) {
        double y = you.y;
        Vec3d at = you;
        int snow = 0, steps = 0;
        // The camera starts behind you: room for it there, too.
        Vec3d back = you.subtract(dir.multiply(3));
        if (!world.isSpaceEmpty(new Box(back.x - 0.3, you.y + 1.6, back.z - 0.3, back.x + 0.3, you.y + 2.8, back.z + 0.3))) {
            why = "no room behind";
            return null;
        }
        for (double d = 0.5; d <= length + 0.01; d += 0.5) {
            Vec3d p = you.add(dir.multiply(d));
            double ground = stand(world, p.x, p.z, y);
            // A step you can walk up, or a short hop; nothing you'd fall down.
            if (ground - y > 1.05 || y - ground > 1.6) {
                why = "a drop or a climb at " + d;
                return null;
            }
            y = ground;
            if (!room(world, p.x, y, p.z)) {
                why = "in the way at " + d + " " + BlockPos.ofFloored(p.x, y, p.z).toShortString();
                return null;
            }
            at = new Vec3d(p.x, y, p.z);
            steps++;
            if (snowy(world, BlockPos.ofFloored(p.x, y - 0.05, p.z))) snow++;
        }
        double snowed = steps == 0 ? 0 : snow / (double) steps;
        // Her, further on where the prints don't go: somewhere she can stand, in line or near it.
        Vec3d side = new Vec3d(-dir.z, 0, dir.x);
        for (double beyond : new double[]{HER_BEYOND, HER_BEYOND - 1, HER_BEYOND + 1, HER_BEYOND - 2, HER_BEYOND + 2, HER_BEYOND - 3}) {
            for (double off : new double[]{0, 1.2, -1.2, 2.2, -2.2}) {
                Vec3d p = at.add(dir.multiply(beyond)).add(side.multiply(off));
                double ground = stand(world, p.x, p.z, y);
                if (Math.abs(ground - y) < 3 && room(world, p.x, ground, p.z)) return new Plan(you, at, new Vec3d(p.x, ground, p.z), snowed);
            }
        }
        why = "nowhere for her to stand";
        return null;
    }

    // ------------------------------------------------------------------ developer testing

    private static void shot(ServerPlayerEntity p) {
        ServerPlayNetworking.send(p, Net.SHOT, PacketByteBufs.empty());
    }

    /**
     * Developer testing only (KOKUHAKU_STAGE=trail): out at the ski ground at night, near the edge of the yard, and
     * the trail straight away, with screenshots all the way through. KOKUHAKU_CHASE_AT=x,z stands you somewhere else.
     */
    static void dev(ServerPlayerEntity p, RunState s) {
        ServerWorld world = p.getServerWorld();
        s.day = 5;
        s.scenarioDay = s.day;
        s.minute = 20 * 60 + 20;
        s.zonesSeen &= ~TRAIL;
        world.setTimeOfDay(Schedule.worldTime(s.day, s.minute));
        world.setWeather(12000, 0, false, false);
        RunManager.sendState(p, s);
        if (Talk.waiting(p)) Talk.choose(p, 0);
        // The first of these round the yard's edge with a way out into the dark.
        String spots = System.getenv().getOrDefault("KOKUHAKU_CHASE_AT", "-455.5,-343.5;-428.5,-349.5;-470.5,-341.5;-430.5,-344.5;-508.5,-344.5;-417.5,-300.5;-417.5,-336.5;-514.5,-272.5;-440.5,-270.5");
        double x = 0, z = 0;
        for (String spot : spots.split(";")) {
            String[] at = spot.split(",");
            x = Double.parseDouble(at[0].trim());
            z = Double.parseDouble(at[1].trim());
            world.getChunk(MathHelper.floor(x) >> 4, MathHelper.floor(z) >> 4);
            Vec3d here = new Vec3d(x, stand(world, x, z, SkiResort.FLOOR), z);
            if (plan(world, here) != null) break;
            Kokuhaku.LOG.info("CHASE no way out from {} {}", (int) x, (int) z);
        }
        p.teleport(world, x, stand(world, x, z, SkiResort.FLOOR), z, 180f, 10f);
        Kokuhaku.LOG.info("CHASE stage at {}", p.getBlockPos().toShortString());
        // A few seconds for the world round you to be drawn.
        RunManager.later(160, () -> {
            shot(p);
            if (!start(p, s, true)) Kokuhaku.LOG.info("CHASE no trail from here");
        });
    }
}
