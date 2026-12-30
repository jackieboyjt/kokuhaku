package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.entity.StudentEntity;
import com.kokuhaku.world.town.Town;
import net.minecraft.block.BlockState;
import net.minecraft.block.DoorBlock;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * The walk to school. You don't go alone: one or two people fall in beside
 * you, the camera walks you in, and you talk on the way. The clock keeps
 * running and the rest of the school is on the streets around you.
 */
public final class WalkScene {
    /** A strolling pace: slower than walking on your own, because you're talking. */
    private static final double BLOCKS_PER_TICK = 3.4 / 20, LONGEST_WALK = 240, BESIDE = 1.35, AHEAD = 0.8;
    /** How far ahead on the path someone walks when there's no room beside you, the second behind the first. */
    private static final double IN_FRONT = 2.7, NEXT_IN_LINE = 1.3;
    /** They look this far up the path, so they've dropped in front before the gap, not in it. */
    private static final double[] LOOK_AHEAD = {0, 0.75, 1.5};
    private static final double CLIMB_PER_TICK = 0.2, DOOR_REACH = 1.2, DOOR_CLOSES = 4, FLOATING = 0.4;
    /** How quickly someone drops in front of you, or comes back alongside, and how far from your height the ground under them can be. */
    private static final double DROPS_IN_PER_TICK = 0.05, LEVEL_WITH_YOU = 0.9, TUCK_IN = 0.1, BACK_STEP = 0.2, MOST_BACK = 0.8;
    private static final float PIVOT_FROM = 30f, PIVOT_PER_TICK = 16f, SIDLES = 35f;
    /** Going on ahead of you round a tight corner, someone turns with it in a step or two, not sidling round it. */
    private static final float SHARP_FROM = 50f, SHARP_PER_TICK = 36f;
    /** A step that goes this far the other way from where someone faces (as the cosine) is walking backwards. */
    private static final double BACKWARDS = -0.35;
    private static final float TURN_PER_TICK = 9f, MOST_NECK = 100f, NECK_PER_TICK = 11f;
    /** How far someone beside you drifts ahead or back of you, and in or out, as they walk; and how often, and for how long, they glance across at you. */
    private static final double DRIFT_ALONG = 0.35, DRIFT_ACROSS = 0.08;
    private static final int GLANCE_EVERY = 170, GLANCE_FOR = 28;
    private static final int STAY_IN_FRONT = 25, CLOCK_EVERY = 10;
    /** How much rather anyone walking to school stays on the pavement. */
    private static final double KEEP_TO_THE_PAVEMENT = 12;
    /** You stop this far short of the line, and how long a train can hold you up. */
    private static final double[] LOOK_FOR_TRAINS = {2, 4, 6, 8, 10};
    private static final int LONGEST_WAIT = 700;
    /** Out of your own door: how long they take to fall in beside you, how soon they say hello, and how far you'd double back for a point on the route. */
    private static final int JOIN_TICKS = 34, HELLO_AFTER = 4;
    private static final double DOUBLING_BACK = 0.5;
    /** Sent as a walk's text so the camera starts from your own eyes, with no fade: Cutscene.FROM_DOOR. */
    private static final String FROM_DOOR = "door";
    private static final int LEAVE_AT = 7 * 60 + 48, PLAYER_FOLLOWS = 10, GAP = 24, ANSWER_TICKS = 220;
    /** How far into a walk from your door the clock has caught up with the usual one. */
    private static final double CATCH_UP_BY = 0.6;

    /** One thing said on the way: by companion 0 or 1, with answers if it's a question. */
    public record Step(int speaker, String line, List<Answer> answers) {
    }

    public record Answer(String label, int speaker, String reply, int fondness, java.util.function.Consumer<ServerPlayerEntity> then) {
    }

    private static final class Scene {
        ServerPlayerEntity player;
        PathWalker path;
        int ticks, age, wait, speaker, waited;
        /** For each companion: how long to stay in front, how far they're alongside you (0 in front, 1 beside), where their feet are and which way they face. */
        final int[] holdFront = new int[2];
        final double[] beside = new double[2];
        double furthest;
        final Vec3d[] feet = new Vec3d[2];
        final float[] bodyYaw = new float[2], headYaw = new float[2];
        /** Off your own front step: where each of them was standing when you came out to them. */
        final Vec3d[] joinFrom = new Vec3d[2];
        boolean fromDoor;
        /** Out of your own door early: the minutes the usual walk would have skipped, and how many have gone by so far. */
        int owed;
        /** How far the walks had already run the clock on when this one set off. */
        long ranOnBefore;
        final List<BlockPos> doors = new ArrayList<>();
        int inWall, floating, crabbing, held, onLine, besideTrain;
        boolean holding, warned;
        final List<StudentEntity> people = new ArrayList<>();
        final Deque<Step> steps = new ArrayDeque<>();
    }

    private static final Map<UUID, Scene> scenes = new HashMap<>();
    /** Developer testing: where each tick that's counted against the walk happens. */
    private static final boolean WALK_LOG = System.getenv("KOKUHAKU_BOT") != null;
    /**
     * Every minute any walk has put on the clock, by jumping it to the usual time or running it on faster.
     * The clock is everyone's: in a party, what one walk has already put on counts towards the next one's.
     */
    private static long ranOn;

    private WalkScene() {
    }

    public static void clear() {
        scenes.clear();
    }

    public static boolean active(ServerPlayerEntity p) {
        return scenes.containsKey(p.getUuid());
    }

    /** Walking beside somebody this minute: nobody else gets to move her. */
    static boolean holds(StudentEntity e) {
        for (Scene scene : scenes.values()) if (scene.people.contains(e)) return true;
        return false;
    }

    private static List<Vec3d> route(ServerPlayerEntity p, RunState s, Town town) {
        int to = Festival.on(s) ? town.place("field") : town.foyer;
        List<Integer> path = town.graph.path(town.graph.nearest(p.getPos()), to, KEEP_TO_THE_PAVEMENT);
        List<Vec3d> points = new ArrayList<>();
        for (int n : path) {
            BlockPos b = town.graph.pos(n);
            points.add(new Vec3d(b.getX() + 0.5, b.getY(), b.getZ() + 0.5));
        }
        // Only the last stretch is shown, so it starts outdoors and never drags.
        double walked = 0;
        int from = points.size() - 1;
        while (from > 0 && walked < LONGEST_WALK) {
            walked += points.get(from).distanceTo(points.get(from - 1));
            from--;
        }
        // Your front door is where the walk begins, not your bedroom.
        var world = p.getServerWorld();
        while (from < points.size() - 3 && !world.isSkyVisible(BlockPos.ofFloored(points.get(from)).up())) from++;
        return new ArrayList<>(points.subList(from, points.size()));
    }

    /** Who you walk in with: seeded, so a replay of a morning isn't a different morning. */
    private static List<Integer> company(RunState s, MinecraftServer server) {
        if (Living.active(s)) return s.bonk ? List.of() : List.of(s.livingWith);
        if (Festival.on(s) && TrainRide.walkingWith >= 0) return List.of(TrainRide.walkingWith);
        Random r = new Random(s.seed ^ s.day * 31337L);
        List<Integer> free = new ArrayList<>();
        for (StudentEntity e : RunManager.studentsOf(server)) if (!People.notInFirstThing(s, e.getSkin())) free.add(e.getSkin());
        // Haruto shows the first of you round; he can only be in one place.
        if (s.day == 1 && free.contains(Roster.GIRLS)) return List.of(Roster.GIRLS);
        free.sort(Integer::compare);
        java.util.Collections.shuffle(free, r);
        int want = 1 + r.nextInt(2);
        List<Integer> chosen = new ArrayList<>(free.subList(0, Math.min(want, free.size())));
        // She waits for you at the end of the street.
        if (free.contains(s.dating)) {
            chosen.remove((Integer) s.dating);
            chosen.add(0, s.dating);
            if (chosen.size() > want) chosen.remove(chosen.size() - 1);
        }
        return chosen;
    }

    /** Starts the walk, if there's anywhere to walk from. */
    static boolean start(ServerPlayerEntity p, RunState s, Town town) {
        return begin(p, s, WalkRoute.fit(p.getServerWorld(), route(p, s, town), p), whoWalks(p, s), null);
    }

    /** The same walk, along a way that isn't on the town's map. */
    static boolean startAlong(ServerPlayerEntity p, RunState s, List<Vec3d> way) {
        return begin(p, s, WalkRoute.fit(p.getServerWorld(), way, p), whoWalks(p, s), null);
    }

    /**
     * Setting off from your own front door with whoever came to call for you: from right where you're
     * both standing, the whole way, with no cut to the end of the street. They say hello as they turn
     * and fall in beside you.
     */
    static boolean fromDoor(ServerPlayerEntity p, RunState s, Town town, List<StudentEntity> people, String hello) {
        int to = Festival.on(s) ? town.place("field") : town.foyer;
        List<Vec3d> way = new ArrayList<>(WalkRoute.routeTo(p, town, to));
        // Never back past where you're already stood: straight on to the next point if that's no further.
        while (way.size() > 3 && way.get(0).distanceTo(way.get(2)) <= way.get(1).distanceTo(way.get(2)) + DOUBLING_BACK) way.remove(1);
        return begin(p, s, WalkRoute.fit(p.getServerWorld(), way, p), people, hello);
    }

    /** Who you'd walk in with this morning, if they're free: the ones not already walking someone else in. */
    static List<StudentEntity> whoWalks(ServerPlayerEntity p, RunState s) {
        // Whoever's already walking someone else in can't be beside you too: they'd be dragged along both ways at once.
        java.util.Set<StudentEntity> busy = new java.util.HashSet<>();
        for (Scene other : scenes.values()) busy.addAll(other.people);
        List<Integer> with = new ArrayList<>(company(s, p.server));
        with.removeIf(id -> busy.stream().anyMatch(e -> e.getSkin() == id));
        if (with.isEmpty() && !Living.active(s)) {
            Random r = new Random(s.seed ^ s.day * 7919L ^ p.getUuid().getLeastSignificantBits());
            List<StudentEntity> free = new ArrayList<>(RunManager.studentsOf(p.server));
            free.removeIf(e -> busy.contains(e) || People.notInFirstThing(s, e.getSkin()) || e.hasVehicle());
            free.sort(java.util.Comparator.comparingInt(StudentEntity::getSkin));
            if (!free.isEmpty()) with.add(free.get(r.nextInt(free.size())).getSkin());
        }
        List<StudentEntity> people = new ArrayList<>();
        for (int id : with) {
            for (StudentEntity e : RunManager.studentsOf(p.server)) {
                if (e.getSkin() == id && !busy.contains(e) && !people.contains(e)) people.add(e);
            }
        }
        return people;
    }

    private static boolean begin(ServerPlayerEntity p, RunState s, List<Vec3d> points, List<StudentEntity> with, String hello) {
        // Out on the water nobody walks you anywhere: the walk would lift you out of the boat and onto the road.
        if (points.size() < 2 || p.getRootVehicle() instanceof net.minecraft.entity.vehicle.BoatEntity) return false;
        Scene scene = new Scene();
        scene.player = p;
        scene.path = new PathWalker(points);
        scene.ticks = (int) (scene.path.length() / BLOCKS_PER_TICK);
        scene.fromDoor = hello != null;
        for (StudentEntity e : with) {
            if (scene.people.size() >= 2) break;
            e.getNavigation().stop();
            e.setAiDisabled(true);
            e.setNoGravity(true);
            e.noClip = true;
            if (scene.fromDoor) {
                // From wherever they're standing on the step, not from a place on the path.
                scene.joinFrom[scene.people.size()] = e.getPos();
                scene.bodyYaw[scene.people.size()] = e.getYaw();
            }
            scene.people.add(e);
        }
        if (scene.people.isEmpty()) return false;
        scene.steps.addAll(WalkTalk.script(s, scene.people.stream().map(StudentEntity::getSkin).toList(), scene.ticks));
        scene.wait = 50;
        if (scene.fromDoor) {
            // Hello instead of good morning: you've just come out of the door to them.
            scene.steps.poll();
            scene.steps.addFirst(new Step(0, hello, List.of()));
            scene.wait = HELLO_AFTER;
        }
        // Anything still waiting on an answer from before is stale now: the walk mustn't answer it for you.
        Talk.choose(p, -1);
        scenes.put(p.getUuid(), scene);
        Traffic.holdFor(p.getUuid(), points);
        if (!Living.active(s) && scene.people.stream().anyMatch(e -> s.mystery().isYandere(e.getSkin()))) Shadow.saw(s, "She walked right beside you, asking about your homework.");
        // Out of your own door it's the whole way in, and the clock was never stopped: no jump in the sky.
        // The time still has to come right, so it runs on faster while you walk instead.
        scene.ranOnBefore = ranOn;
        if (s.minute < LEAVE_AT && scene.fromDoor) scene.owed = LEAVE_AT - s.minute;
        if (s.minute < LEAVE_AT && !scene.fromDoor) {
            ranOn += LEAVE_AT - s.minute;
            s.minute = LEAVE_AT;
        }
        s.markDirty();
        p.getServerWorld().setTimeOfDay(Schedule.worldTime(s.day, s.minute));
        RunManager.setBusy(p, true);
        Kokuhaku.LOG.info("Walking to school with {} over {} blocks, {} ticks", scene.people.stream().map(e -> Roster.get(e.getSkin()).firstName()).toList(), (int) scene.path.length(), scene.ticks);
        RunManager.sendWalk(p, points, scene.ticks, scene.fromDoor ? FROM_DOOR : "");
        move(scene);
        return true;
    }

    private static Vec3d besideYou(Scene scene, int i, double progress) {
        Vec3d at = scene.path.at(progress), heading = scene.path.heading(progress);
        Vec3d right = new Vec3d(-heading.z, 0, heading.x);
        return at.add(right.multiply(i == 0 ? BESIDE : -BESIDE)).add(heading.multiply(AHEAD));
    }

    /** Whether there's clear ground beside you, here and for the next couple of blocks. */
    private static boolean roomBeside(Scene scene, int i, double progress) {
        double length = scene.path.length();
        for (double look : LOOK_AHEAD) {
            double ahead = Math.min(1, progress + look / length);
            if (!WalkRoute.reachable(scene.player.getServerWorld(), scene.path.at(ahead), besideYou(scene, i, ahead), scene.player)) return false;
        }
        return true;
    }

    /** Doors open as anyone reaches them, and shut again behind you. */
    private static void doors(Scene scene, Vec3d at, Vec3d heading) {
        ServerWorld world = scene.player.getServerWorld();
        List<Vec3d> near = new ArrayList<>(List.of(at.add(heading.multiply(DOOR_REACH))));
        for (StudentEntity e : scene.people) near.add(e.getPos().add(heading.multiply(DOOR_REACH)));
        for (Vec3d v : near) {
            BlockPos pos = BlockPos.ofFloored(v.x, v.y + 0.5, v.z);
            BlockState state = world.getBlockState(pos);
            if (state.getBlock() instanceof DoorBlock door && !door.isOpen(state)) {
                door.setOpen(null, world, state, pos, true);
                scene.doors.add(pos.toImmutable());
            }
        }
        scene.doors.removeIf(pos -> {
            if (pos.getSquaredDistance(at) < DOOR_CLOSES * DOOR_CLOSES) return false;
            shut(world, pos);
            return true;
        });
    }

    private static void shut(ServerWorld world, BlockPos pos) {
        BlockState state = world.getBlockState(pos);
        if (state.getBlock() instanceof DoorBlock door) door.setOpen(null, world, state, pos, false);
    }

    /**
     * They go where you go: a place on your own route, beside you where there's
     * room and just in front where there isn't. Your route's already clear all
     * the way, so nothing can hold them up, and they can't end up left behind.
     */
    private static void move(Scene scene) {
        double progress = scene.path.paced(scene.age / (double) scene.ticks), length = scene.path.length();
        Vec3d at = scene.path.at(progress), heading = scene.path.heading(progress);
        ServerWorld world = scene.player.getServerWorld();
        float yaw = (float) (Math.toDegrees(Math.atan2(heading.z, heading.x)) - 90);
        for (int i = 0; i < scene.people.size(); i++) {
            StudentEntity e = scene.people.get(i);
            if (!roomBeside(scene, i, progress)) scene.holdFront[i] = STAY_IN_FRONT;
            else if (scene.holdFront[i] > 0) scene.holdFront[i]--;
            boolean first = scene.feet[i] == null;
            double wantBeside = scene.holdFront[i] > 0 ? 0 : 1;
            if (first) scene.beside[i] = wantBeside;
            scene.beside[i] += Math.max(-DROPS_IN_PER_TICK, Math.min(DROPS_IN_PER_TICK, wantBeside - scene.beside[i]));
            // Nobody keeps exact step: each drifts a little ahead and back, in and out, at their own pace.
            double drift = DRIFT_ALONG * Math.sin(scene.age / 61.0 + i * 1.9), sway = DRIFT_ACROSS * Math.sin(scene.age / 27.0 + i * 2.6);
            Vec3d on, flat;
            double height, back = 0;
            while (true) {
                double ahead = AHEAD + drift * scene.beside[i] + (IN_FRONT + i * NEXT_IN_LINE - AHEAD) * (1 - scene.beside[i]) - back;
                double along = Math.min(1, progress + ahead / length);
                on = scene.path.at(along);
                Vec3d way = scene.path.heading(along);
                flat = on.add(new Vec3d(-way.z, 0, way.x).multiply((i == 0 ? BESIDE + sway : -BESIDE - sway) * scene.beside[i]));
                Double under = WalkRoute.ground(world, flat.x, flat.z, first ? on.y : scene.feet[i].y, scene.player);
                height = under != null && Math.abs(under - on.y) <= LEVEL_WITH_YOU ? under : on.y;
                // Falling in behind you past a post or a corner: they tuck in sooner, rather than walk through it.
                // Already in front and the corner's tight there: a step nearer you, where the way's been clear.
                if (WalkRoute.fits(world, flat.x, height, flat.z) || back >= MOST_BACK) break;
                if (scene.beside[i] > 0) scene.beside[i] = Math.max(0, scene.beside[i] - TUCK_IN);
                else back += BACK_STEP;
            }
            double from = first ? on.y : scene.feet[i].y;
            Vec3d was = first ? new Vec3d(flat.x, height, flat.z) : scene.feet[i];
            Vec3d next = new Vec3d(flat.x, first ? height : from + Math.max(-CLIMB_PER_TICK, Math.min(CLIMB_PER_TICK, height - from)), flat.z);
            if (first && scene.joinFrom[i] == null) scene.bodyYaw[i] = yaw;
            // Out on the step, they come away from where they were standing and fall in beside you over the first few strides.
            if (scene.joinFrom[i] != null && scene.age < JOIN_TICKS) {
                float t = (scene.age + 1) / (float) JOIN_TICKS, eased = t * t * (3 - 2 * t);
                Vec3d start = scene.joinFrom[i];
                next = new Vec3d(start.x + (next.x - start.x) * eased, start.y + (next.y - start.y) * eased, start.z + (next.z - start.z) * eased);
                if (first) was = start;
            }
            Float turnTo = null, pivotTo = null;
            // Facing the door, they turn round on the spot first, and only then step off: nobody sidles away from a door.
            if (scene.joinFrom[i] != null && scene.age < JOIN_TICKS) {
                Vec3d step = next.subtract(was);
                float toward = (float) (Math.toDegrees(Math.atan2(step.z, step.x)) - 90);
                if (step.horizontalLengthSquared() > 0.0004 && Math.abs(net.minecraft.util.math.MathHelper.wrapDegrees(toward - scene.bodyYaw[i])) > SIDLES) {
                    next = was;
                    turnTo = toward;
                }
            }
            // Nobody walks backwards to keep their place: dropped back behind a post or into a narrow way, they stand a
            // moment and let you come up, rather than stepping back through it.
            if (!first && turnTo == null && !(scene.joinFrom[i] != null && scene.age < JOIN_TICKS)) {
                Vec3d step = next.subtract(was);
                float body = scene.bodyYaw[i] * net.minecraft.util.math.MathHelper.RADIANS_PER_DEGREE;
                double len = Math.sqrt(step.horizontalLengthSquared());
                if (len > 0.02 && (step.x * -net.minecraft.util.math.MathHelper.sin(body) + step.z * net.minecraft.util.math.MathHelper.cos(body)) / len < BACKWARDS) next = was;
                else if (len > 0.02) {
                    // Round a tight corner, or dropping in front of you: they turn with it first, then step, as anyone
                    // does, rather than sidle off sideways.
                    float toward = (float) (Math.toDegrees(Math.atan2(step.z, step.x)) - 90);
                    if (Math.abs(net.minecraft.util.math.MathHelper.wrapDegrees(toward - scene.bodyYaw[i])) > SHARP_FROM) {
                        next = was;
                        pivotTo = toward;
                    }
                }
            }
            scene.feet[i] = next;
            scene.furthest = Math.max(scene.furthest, next.distanceTo(at));
            Vec3d moved = next.subtract(was);
            float facing = turnTo != null ? turnTo : pivotTo != null ? pivotTo : moved.horizontalLengthSquared() > 0.0004 ? (float) (Math.toDegrees(Math.atan2(moved.z, moved.x)) - 90) : yaw;
            // A body turns at an easy pace, but swings round quicker when the way you're going has changed a lot.
            float off = net.minecraft.util.math.MathHelper.wrapDegrees(facing - scene.bodyYaw[i]), most = pivotTo != null ? SHARP_PER_TICK : Math.abs(off) > PIVOT_FROM ? PIVOT_PER_TICK : TURN_PER_TICK;
            scene.bodyYaw[i] += Math.max(-most, Math.min(most, off));
            if (moved.horizontalLengthSquared() > 0.0004 && Math.abs(net.minecraft.util.math.MathHelper.wrapDegrees(facing - scene.bodyYaw[i])) > 40) {
                scene.crabbing++;
                if (WALK_LOG) Kokuhaku.LOG.info("Walk: {} sideways at {} (age {})", i, next, scene.age);
            }
            if (!WalkRoute.fits(world, next.x, next.y, next.z)) {
                scene.inWall++;
                if (WALK_LOG) Kokuhaku.LOG.info("Walk: {} in a wall at {} (age {}, you at {})", i, next, scene.age, at);
            }
            Double ground = WalkRoute.ground(world, next.x, next.z, next.y, scene.player);
            if (ground != null && next.y - ground > FLOATING) {
                scene.floating++;
                if (WALK_LOG) Kokuhaku.LOG.info("Walk: {} floating at {} (age {})", i, next, scene.age);
            }
            e.refreshPositionAndAngles(next.x, next.y, next.z, scene.bodyYaw[i], 0f);
            e.setBodyYaw(scene.bodyYaw[i]);
            // Whoever's talking glances at you, as far as a neck goes.
            // Whoever's talking looks round at you; the other one looks at them. Otherwise mostly where they're
            // going, with a glance across at you now and then.
            boolean talking = scene.wait > 0 && scene.speaker == i;
            boolean listening = scene.wait > 0 && scene.speaker != i && scene.speaker < scene.people.size() && scene.feet[scene.speaker] != null;
            Vec3d lookAt = null;
            if (talking || !listening && (scene.age + i * 83) % GLANCE_EVERY < GLANCE_FOR) lookAt = at;
            else if (listening) lookAt = scene.feet[scene.speaker];
            float wanted = scene.bodyYaw[i];
            if (lookAt != null) {
                float to = (float) (Math.toDegrees(Math.atan2(lookAt.z - next.z, lookAt.x - next.x)) - 90);
                wanted += Math.max(-MOST_NECK, Math.min(MOST_NECK, net.minecraft.util.math.MathHelper.wrapDegrees(to - scene.bodyYaw[i])));
            }
            if (first) scene.headYaw[i] = scene.bodyYaw[i];
            scene.headYaw[i] += Math.max(-NECK_PER_TICK, Math.min(NECK_PER_TICK, net.minecraft.util.math.MathHelper.wrapDegrees(wanted - scene.headYaw[i])));
            e.setHeadYaw(scene.headYaw[i]);
            e.setWalkTalking(talking);
        }
        doors(scene, at, heading);
        makeWay(scene, at, heading);
        if (scene.age % PLAYER_FOLLOWS == 0) {
            ServerPlayerEntity p = scene.player;
            p.teleport(p.getServerWorld(), at.x, at.y, at.z, yaw, 0f);
        }
    }

    /** How far out to the side someone coming the other way steps to let you all by, and how fast. */
    private static final double MAKE_WAY = 2.6, STEP_ASIDE = 0.14;

    /**
     * Anyone else on the pavement steps out of the way to let the three of you by, instead of walking through you
     * (and through your eyes). Only where there's room to stand: otherwise they're left as they are.
     */
    private static void makeWay(Scene scene, Vec3d at, Vec3d heading) {
        ServerWorld world = scene.player.getServerWorld();
        net.minecraft.util.math.Box near = new net.minecraft.util.math.Box(at.x - 4, at.y - 1.5, at.z - 4, at.x + 4, at.y + 2.5, at.z + 4);
        for (StudentEntity e : world.getEntitiesByClass(StudentEntity.class, near, s -> !scene.people.contains(s) && !s.hasVehicle() && !s.isAiDisabled())) {
            Vec3d rel = e.getPos().subtract(at);
            double along = rel.x * heading.x + rel.z * heading.z, across = rel.x * -heading.z + rel.z * heading.x;
            if (along < -1.2 || along > 3.5 || Math.abs(across) >= MAKE_WAY) continue;
            double side = across >= 0 ? 1 : -1, step = Math.min(STEP_ASIDE, MAKE_WAY - Math.abs(across));
            Vec3d to = e.getPos().add(-heading.z * side * step, 0, heading.x * side * step);
            if (!WalkRoute.fits(world, to.x, to.y, to.z)) continue;
            e.refreshPositionAndAngles(to.x, to.y, to.z, e.getYaw(), e.getPitch());
        }
    }

    public static void tick() {
        for (Scene scene : new ArrayList<>(scenes.values())) {
            if (scene.player.isRemoved()) {
                finish(scene);
                continue;
            }
            boolean wait = trainInTheWay(scene);
            if (wait != scene.holding) {
                scene.holding = wait;
                RunManager.sendWalkHold(scene.player, wait);
                if (wait) Kokuhaku.LOG.info("The walk stops for a train at age {}", scene.age);
            }
            if (wait) {
                scene.held++;
                if (!scene.warned && !Talk.waiting(scene.player)) {
                    scene.warned = true;
                    StudentEntity by = scene.people.get(0);
                    Talk.say(scene.player, Roster.get(by.getSkin()).firstName(), "Hang on. Train.", by.getId());
                    scene.wait = 40;
                }
            } else {
                scene.age++;
            }
            // Your camera keeps real time and this doesn't: a moment's lag would leave them all behind you.
            if (scene.age % CLOCK_EVERY == 0) RunManager.sendWalkClock(scene.player, scene.age);
            catchUp(scene, Math.min(1, scene.age / (scene.ticks * CATCH_UP_BY)));
            move(scene);
            if (Railway.nearLine(scene.path.at(scene.path.paced(scene.age / (double) scene.ticks)).x)) {
                scene.onLine++;
                if (Railway.blocksCrossing(scene.path.at(scene.path.paced(scene.age / (double) scene.ticks)))) scene.besideTrain++;
            }
            if (scene.age >= scene.ticks) {
                finish(scene);
                continue;
            }
            if (scene.wait > 0) {
                scene.wait--;
                continue;
            }
            if (Talk.waiting(scene.player)) {
                // Nobody waits forever for an answer. Saying nothing is an answer.
                if (++scene.waited > ANSWER_TICKS) {
                    scene.waited = 0;
                    Talk.choose(scene.player, Talk.answers(scene.player) - 1);
                }
                continue;
            }
            next(scene);
        }
    }

    /** You stop short of the line until it's clear, like anyone. Once you're on it, you keep going. */
    private static boolean trainInTheWay(Scene scene) {
        double progress = scene.path.paced(scene.age / (double) scene.ticks), length = scene.path.length();
        if (Railway.nearLine(scene.path.at(progress).x) || scene.held > LONGEST_WAIT) return false;
        for (double ahead : LOOK_FOR_TRAINS) {
            if (Railway.blocksCrossing(scene.path.at(Math.min(1, progress + ahead / length)))) return true;
        }
        return false;
    }

    private static void next(Scene scene) {
        Step step = scene.steps.poll();
        if (step == null) return;
        ServerPlayerEntity p = scene.player;
        StudentEntity by = scene.people.get(Math.min(step.speaker(), scene.people.size() - 1));
        scene.speaker = step.speaker();
        scene.waited = 0;
        String name = Roster.get(by.getSkin()).firstName();
        if (step.answers().isEmpty()) {
            Talk.say(p, name, step.line(), by.getId());
            scene.wait = hold(step.line());
            return;
        }
        Talk.Option[] options = new Talk.Option[step.answers().size()];
        for (int i = 0; i < options.length; i++) {
            Answer a = step.answers().get(i);
            options[i] = Talk.option(a.label(), q -> {
                RunState s = RunManager.state(q.server);
                // Walking in with her and talking is talking to her.
                if (by.getSkin() == s.dating) Romance.talked(s, s.dating);
                if (a.fondness() != 0 && by.getSkin() < Roster.GIRLS) {
                    s.fondness[by.getSkin()] = Math.max(-5, Math.min(5, s.fondness[by.getSkin()] + a.fondness()));
                    s.markDirty();
                }
                if (a.then() != null) a.then().accept(q);
                String reply = a.reply();
                if (reply.isEmpty()) {
                    scene.wait = GAP;
                    return;
                }
                StudentEntity speaker = scene.people.get(Math.min(a.speaker(), scene.people.size() - 1));
                Talk.say(q, Roster.get(speaker.getSkin()).firstName(), reply, speaker.getId());
                scene.speaker = a.speaker();
                scene.wait = hold(reply);
            });
        }
        Talk.say(p, name, step.line(), by.getId(), options);
        scene.wait = 20;
    }

    private static int hold(String line) {
        return 45 + line.length();
    }

    /** The clock run on to where the usual walk would have it by now: this far through the minutes owed. */
    private static void catchUp(Scene scene, double through) {
        if (ranOn - scene.ranOnBefore >= scene.owed) return;
        RunState s = RunManager.state(scene.player.server);
        int due = (int) Math.round(scene.owed * through);
        boolean moved = false;
        // Whatever another walk has put on since this one set off is already paid.
        while (ranOn - scene.ranOnBefore < due) {
            if (!RunManager.hurryMinute(scene.player.server, s)) {
                scene.owed = 0;
                break;
            }
            ranOn++;
            moved = true;
        }
        if (moved) RunManager.sendState(scene.player, s);
    }

    private static void finish(Scene scene) {
        // Cut short or not, you're there when you'd have been there.
        catchUp(scene, 1);
        scenes.remove(scene.player.getUuid());
        Traffic.release(scene.player.getUuid());
        Talk.choose(scene.player, -1);
        scene.doors.forEach(pos -> shut(scene.player.getServerWorld(), pos));
        Kokuhaku.LOG.info("Walk done: {} ticks in a wall, {} floating, {} walking sideways, of {}; {} on the line, {} of them near the train, {} waiting; never more than {} blocks from you", scene.inWall, scene.floating, scene.crabbing, scene.age * scene.people.size(), scene.onLine, scene.besideTrain, scene.held, String.format("%.1f", scene.furthest));
        for (StudentEntity e : scene.people) {
            e.setAiDisabled(false);
            e.setNoGravity(false);
            e.noClip = false;
            e.setWalkTalking(false);
            e.settle();
            // Wherever they were headed was worked out from back on the street.
            e.replan();
        }
        ServerPlayerEntity p = scene.player;
        RunManager.setBusy(p, false);
        Vec3d end = scene.path.at(1);
        p.teleport(p.getServerWorld(), end.x, end.y, end.z, p.getYaw(), 0f);
        // Cut short: the camera's still walking, so tell it to stop.
        if (scene.age < scene.ticks && !p.isRemoved()) RunManager.sendWalkClock(p, -1);
    }

    /** You'd rather just get there. */
    public static void skip(ServerPlayerEntity p) {
        if (TrainRide.on(p)) {
            TrainRide.skip(p, RunManager.state(p.server), RunManager.town());
            return;
        }
        Scene scene = scenes.get(p.getUuid());
        if (scene == null) return;
        Whispers.skippedWalk();
        finish(scene);
    }
}
