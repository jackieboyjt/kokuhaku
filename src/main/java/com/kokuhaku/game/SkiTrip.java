package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.entity.StudentEntity;
import com.kokuhaku.game.Traits.Homeroom;
import com.kokuhaku.world.town.Town;
import net.minecraft.entity.Entity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * The second years' ski trip: one school day in the second week, 2-A and 2-B together, two teachers, and two
 * chartered coaches up to Mt. Chinetsu. Only the second years go; the other years have their own trips.
 * <p>
 * The coaches leave the school gate at twenty past eight. At the ski ground everyone gets off in the car park
 * and lines up in front of the inn by class, and Coach Iwata tells you how it's going to be. Then up on the quad
 * chair beside somebody, talking all the way; and down the long run with a handful of the class around you,
 * shouting to each other, someone coming past, someone going over. At the bottom they count heads, and one is
 * missing. Lunch at the inn, the afternoon on the slopes, and the coaches home for ten past four.
 * <p>
 * Everyone who goes is held out of the town's day while they're away (their AI off, so nothing else moves them)
 * and let go again at the school gate when the coaches get back.
 */
final class SkiTrip {
    /** The first day it can be: the second week, a school day, and not the festival. */
    private static final int FROM_DAY = 11;
    private static final int LEAVES = Schedule.HOMEROOM - 5, ARRIVES = 10 * 60, LUNCH = 12 * 60 + 10, HOME_AT = 16 * 60 + 10;
    private static final String TAG = "kokuhaku_ski_trip";
    /** Fade to black and back, and the coach ride up and back in the dark. */
    private static final int FADE = 14, RIDE = 230, CARD = 120;
    /** In front of the inn: where Coach Iwata stands, the rows, and the space between the two classes. */
    private static final double TEACHER_X = -479.5, TEACHER_Z = -319.5, FIRST_ROW = -475.5, ROW_APART = 1.8, ACROSS = 1.1, A_FROM = -323.5, B_FROM = -315.5;
    private static final int ROWS = 5, IN_A_ROW = 6;
    /** Your place: Two-A, the fourth row back, second in. */
    private static final int MY_ROW = 3, MY_PLACE = 1;
    /** Where you get off the coach, and how fast everyone walks over. */
    private static final Vec3d COACH_DOOR = new Vec3d(-483.5, SkiResort.FLOOR, -298.2);
    private static final double WALK_PACE = 3.2 / 20, BESIDE = 1.25;
    /** The chairlift for the class: slower than when you've paid for it on your own, so there's time to talk. */
    private static final double LIFT_PACE = 0.55, CHAIR_APART = 12;
    /** Down with the class: slower than flat out on your own, so you stay together. */
    private static final double SKI_PACE = 0.42;
    private static final int FOLLOW_EVERY = 10, CLOCK_EVERY = 10;
    private static final double WATCHED = 40;

    private enum Stage { NONE, RIDING_UP, LINING_UP, ON_THE_LIFT, SKIING, COUNTING, HOMEWARD }

    /** One beat of a scene: when (0..1), who says it (an entity, or -1), what they're called, the line, and any answers. */
    private record Beat(double at, StudentEntity by, String name, String line, Talk.Option... answers) {
    }

    private static Stage stage = Stage.NONE;
    private static int trip = 0, dayDone = -1, waitedOn = -1;
    /** Whoever the scene follows and answers for the group, and the rest of the party who made the coach with them. */
    private static ServerPlayerEntity player;
    private static final List<ServerPlayerEntity> along = new ArrayList<>();
    /** The coaches went without anyone from the party: the second years are up the mountain till they're due back. */
    private static boolean wentWithoutYou = false;
    private static int awayOn = -1;
    private static final List<StudentEntity> going = new ArrayList<>(), staff = new ArrayList<>();
    /** Each of them in the lines in front of the inn. */
    private static final Map<StudentEntity, Vec3d> places = new HashMap<>();
    private static StudentEntity coach, kuroda, missing;
    /** The scene on now: the way, how long, how far into it, and who's moved along it. */
    private static PathWalker way;
    private static int ticks, age;
    private static boolean held;
    private static final List<SkiCrew.Member> crew = new ArrayList<>();
    private static final Map<Integer, StudentEntity> crewBy = new HashMap<>();
    private static final List<StudentEntity> walkers = new ArrayList<>();
    private static final List<Beat> beats = new ArrayList<>();
    private static int nextBeat;
    private static StudentEntity speaking;
    private static int speakingFor;
    private static Random random = new Random();

    private SkiTrip() {
    }

    static void clear() {
        stage = Stage.NONE;
        trip++;
        dayDone = -1;
        waitedOn = -1;
        player = null;
        along.clear();
        wentWithoutYou = false;
        awayOn = -1;
        going.clear();
        staff.clear();
        places.clear();
        crew.clear();
        crewBy.clear();
        walkers.clear();
        beats.clear();
        coach = kuroda = missing = speaking = null;
        way = null;
    }

    // ------------------------------------------------------------------ when

    /** The day it falls on this run: the first school day from the second Thursday on. */
    static int day(RunState s) {
        String forced = System.getenv("KOKUHAKU_TRIP_DAY");
        if (forced != null) return Integer.parseInt(forced);
        for (int d = FROM_DAY; d < Schedule.DAYS - 2; d++) if (Schedule.isSchoolDay(d) && d != Festival.DAY) return d;
        return -1;
    }

    static boolean today(RunState s) {
        return s.day == day(s) && !Living.active(s) && !Kept.on(s) && !s.devoted;
    }

    /** No lessons once the coaches have gone: both second-year classes and their teachers are up the mountain. */
    static boolean schoolOff(RunState s) {
        return today(s) && s.minute >= LEAVES;
    }

    static boolean away() {
        return stage != Stage.NONE;
    }

    /** Only the second years go: 2-A and 2-B. Anyone in another year has their own trip. */
    static boolean secondYear(int id) {
        if (id < 0 || id >= Roster.TOTAL) return false;
        Homeroom room = Roster.get(id).homeroom();
        return room == Homeroom.A || room == Homeroom.B;
    }

    static void minute(MinecraftServer server, RunState s, List<ServerPlayerEntity> living, Town town) {
        if (s.day == day(s) - 1 && s.minute == Schedule.AFTER_SCHOOL - 30 && !Living.active(s) && !Kept.on(s)) {
            for (ServerPlayerEntity p : living) RunManager.tell(p, "Tomorrow: the ski trip", "Second years only. The coaches leave the school gate at 8:20. Bring gloves.");
        }
        // Missed the coaches: everyone who went comes back down at the usual time, or by the next morning at the latest.
        if (wentWithoutYou && (s.day != awayOn || s.minute >= HOME_AT)) backWithoutYou(server);
        if (!today(s) || dayDone == s.day || away()) return;
        if (s.minute == Schedule.WAKE + 20) for (ServerPlayerEntity p : living) RunManager.tell(p, "The ski trip", "The coaches leave the school gate at 8:20. Don't be late.");
        if (s.minute >= LEAVES && (s.minute <= LEAVES + 20 || waitedOn == s.day)) depart(server, s, living, town);
    }

    // ------------------------------------------------------------------ setting off

    private static void depart(MinecraftServer server, RunState s, List<ServerPlayerEntity> living, Town town) {
        Vec3d gate = Vec3d.ofCenter(town.graph.pos(town.foyer));
        boolean last = s.minute >= LEAVES + 20;
        List<ServerPlayerEntity> there = new ArrayList<>(), late = new ArrayList<>();
        // Somebody's still on the walk in with a friend beside them: the coaches don't go mid-walk, even at twenty to nine.
        // They go the minute after the walk's done, so whoever was walking is at the gate by then.
        for (ServerPlayerEntity p : living) {
            if (RunManager.isGhost(p) || !WalkScene.active(p)) continue;
            if (last) waitedOn = s.day;
            return;
        }
        for (ServerPlayerEntity p : living) {
            if (RunManager.isGhost(p)) continue;
            if (p.getPos().squaredDistanceTo(gate) < 120 * 120 && !RunManager.inScene(p) && !Talk.waiting(p) && !WalkScene.active(p)) there.add(p);
            else late.add(p);
        }
        // The coaches wait for the whole party, but only till twenty to nine.
        if (there.isEmpty() || !late.isEmpty() && !last) {
            if (!last) return;
            dayDone = s.day;
            goWithoutYou(server, s);
            for (ServerPlayerEntity p : living) RunManager.tell(p, "The coaches have gone", "The second years are on the mountain without you. There are no lessons today.");
            return;
        }
        dayDone = s.day;
        for (ServerPlayerEntity p : late) RunManager.tell(p, "The coaches have gone", "The others made it. You didn't. There are no lessons today.");
        start(there.get(0), there.subList(1, there.size()), s, town);
    }

    /** Developer testing only: straight onto the coach. */
    static void dev(ServerPlayerEntity p, RunState s, Town town) {
        s.day = day(s);
        s.minute = LEAVES;
        RunManager.sendState(p, s);
        p.getServerWorld().setTimeOfDay(Schedule.worldTime(s.day, s.minute));
        p.getServerWorld().setWeather(12000, 0, false, false);
        dayDone = s.day;
        RunManager.later(40, () -> {
            if (p.isRemoved()) return;
            List<ServerPlayerEntity> others = new ArrayList<>();
            for (ServerPlayerEntity q : p.server.getPlayerManager().getPlayerList()) if (q != p && !RunManager.isOut(q) && !RunManager.isGhost(q)) others.add(q);
            start(p, others, s, town);
        });
    }

    /** Developer testing only: the coaches go without you, and twenty seconds later it's nearly ten past four, so they're back. */
    static void devMissed(ServerPlayerEntity p, RunState s) {
        s.day = day(s);
        s.minute = LEAVES + 20;
        p.getServerWorld().setTimeOfDay(Schedule.worldTime(s.day, s.minute));
        dayDone = s.day;
        goWithoutYou(p.server, s);
        RunManager.tell(p, "The coaches have gone", "The second years are on the mountain without you. There are no lessons today.");
        RunManager.sendState(p, s);
        RunManager.later(400, () -> {
            if (p.isRemoved()) return;
            s.minute = HOME_AT - 1;
            p.getServerWorld().setTimeOfDay(Schedule.worldTime(s.day, s.minute));
            RunManager.sendState(p, s);
        });
    }

    /** Everyone going up the mountain: the second years still about, and the two teachers. */
    private static void gather(MinecraftServer server, RunState s, ServerWorld world) {
        going.clear();
        staff.clear();
        coach = null;
        kuroda = null;
        // The teachers count as townsfolk to the rest of the game, so they're looked for on their own.
        for (StudentEntity e : world.getEntitiesByType(Kokuhaku.STUDENT, e -> Teachers.isOne(e) && !e.isAiDisabled() && e.getPeek() == 0)) {
            String name = e.getCustomName() == null ? "" : e.getCustomName().getString();
            if (name.equals("Coach Iwata")) coach = e;
            if (name.equals("Ms. Kuroda")) kuroda = e;
        }
        for (StudentEntity e : RunManager.studentsOf(server)) {
            if (Teachers.isOne(e) || Townsfolk.isOne(e)) continue;
            int id = e.getSkin();
            if (!secondYear(id) || s.dead.contains(id) || s.caught.contains(id) || id == s.livingWith || People.notInFirstThing(s, id) || e.hasVehicle()) continue;
            // Someone else's walk to school, or a guest at somebody's door: not this coach's to take.
            if (WalkScene.holds(e) || Visitors.holds(e)) continue;
            going.add(e);
        }
        going.sort(Comparator.comparingInt(StudentEntity::getSkin));
        if (coach != null) staff.add(coach);
        if (kuroda != null) staff.add(kuroda);
    }

    /** Nobody from the party made it: the coaches go anyway, and the second years and both teachers with them. */
    private static void goWithoutYou(MinecraftServer server, RunState s) {
        ServerWorld world = server.getOverworld();
        gather(server, s, world);
        if (going.isEmpty() && staff.isEmpty()) return;
        trip++;
        wentWithoutYou = true;
        awayOn = s.day;
        SkiResort.coaches(world, true);
        holdChunks(world, true);
        for (StudentEntity e : going) take(e);
        for (StudentEntity e : staff) take(e);
        lineUp(world);
        Kokuhaku.LOG.info("Ski trip: the coaches went without the party, {} second years and {} teachers on them", going.size(), staff.size());
    }

    private static void backWithoutYou(MinecraftServer server) {
        wentWithoutYou = false;
        backAtTheGate(server);
        Kokuhaku.LOG.info("Ski trip: back without the party, everyone let go at the school gate");
    }

    private static void start(ServerPlayerEntity p, List<ServerPlayerEntity> with, RunState s, Town town) {
        MinecraftServer server = p.server;
        ServerWorld world = p.getServerWorld();
        // Gone without anyone a moment ago (a developer stage on top of it): back first.
        if (wentWithoutYou) backWithoutYou(server);
        player = p;
        along.clear();
        along.addAll(with);
        int run = ++trip;
        gather(server, s, world);
        random = new Random(s.seed ^ s.day * 7717L);
        Kokuhaku.LOG.info("Ski trip: {} second years, {} of the party and {} teachers on the coaches", going.size(), riders().size(), staff.size());
        stage = Stage.RIDING_UP;
        RunManager.holdClock(true);
        String aside = s.mystery().yanderes.stream().anyMatch(y -> going.stream().anyMatch(e -> e.getSkin() == y) && !s.caught.contains(y))
                ? "Somebody has drawn a heart in the fog on the window by your seat. Nobody saw who."
                : "Someone starts a song at the back. By the tunnel the whole coach is singing it.";
        for (ServerPlayerEntity q : riders()) {
            RunManager.setBusy(q, true);
            Talk.choose(q, -1);
            RunManager.sendJourney(q, RIDE, "ちねつやま\nChinetsu-Yama\nMt. Chinetsu Ski Ground\nTwo coaches · 2-A and 2-B · " + (going.size() + riders().size()) + " students, 2 teachers\n" + aside);
        }
        // While it's dark: everyone off the street and into the lines in front of the inn, and the coaches parked.
        RunManager.later(40, () -> {
            if (run != trip) return;
            SkiResort.coaches(world, true);
            holdChunks(world, true);
            for (StudentEntity e : going) take(e);
            for (StudentEntity e : staff) take(e);
            lineUp(world);
            s.minute = ARRIVES;
            s.markDirty();
            world.setTimeOfDay(Schedule.worldTime(s.day, s.minute));
            for (ServerPlayerEntity q : riders()) RunManager.sendState(q, s);
        });
        RunManager.later(70, () -> {
            if (run != trip) return;
            for (ServerPlayerEntity q : riders()) q.teleport(world, COACH_DOOR.x, COACH_DOOR.y, COACH_DOOR.z, 0f, 0f);
        });
        RunManager.later(RIDE - 4, () -> {
            if (run == trip && player != null) linesScene(player, s, run);
        });
    }

    /** Everyone on the trip who's still here: whoever the scene follows first. */
    private static List<ServerPlayerEntity> riders() {
        List<ServerPlayerEntity> all = new ArrayList<>();
        if (player != null && !player.isRemoved()) all.add(player);
        for (ServerPlayerEntity q : along) if (!q.isRemoved() && !all.contains(q)) all.add(q);
        return all;
    }

    /** The whole party on the trip moves together. */
    private static void follow(ServerWorld world, Vec3d at, double dy) {
        for (ServerPlayerEntity q : riders()) {
            q.fallDistance = 0;
            q.teleport(world, at.x, at.y + dy, at.z, q.getYaw(), 0f);
        }
    }

    /** Whoever the scene was following has gone: the next of the party takes their place. */
    private static boolean promote() {
        along.removeIf(q -> q.isRemoved() || RunManager.isOut(q));
        if (along.isEmpty()) return false;
        player = along.remove(0);
        Kokuhaku.LOG.info("Ski trip: carrying on with {}", player.getGameProfile().getName());
        return true;
    }

    /** Off the street: nothing in town moves them while they're away. */
    private static void take(StudentEntity e) {
        e.getNavigation().stop();
        e.setAiDisabled(true);
        e.addCommandTag(TAG);
        e.standUp();
        e.setDoing(StudentEntity.NOTHING);
    }

    private static void let(StudentEntity e) {
        e.setAiDisabled(false);
        e.setNoGravity(false);
        e.noClip = false;
        e.getCommandTags().remove(TAG);
        e.setWalkTalking(false);
        e.setDoing(StudentEntity.NOTHING);
        e.standUp();
    }

    private static void holdChunks(ServerWorld world, boolean hold) {
        for (int cx = (SkiResort.PAD_WEST - 16) >> 4; cx <= (SkiResort.PAD_EAST + 16) >> 4; cx++)
            for (int cz = (SkiResort.PAD_NORTH - 16) >> 4; cz <= (SkiResort.PAD_SOUTH + 16) >> 4; cz++) world.setChunkForced(cx, cz, hold);
    }

    private static double snow(ServerWorld world, double x, double z) {
        return SkiGrounds.snowTop(world, x, z);
    }

    /** Their place in the lines, by class, and the teachers out in front. */
    private static void lineUp(ServerWorld world) {
        places.clear();
        int a = 0, b = 0;
        for (StudentEntity e : going) {
            boolean classA = Roster.get(e.getSkin()).homeroom() == Homeroom.A;
            int n = classA ? a++ : b++;
            // Yours is kept for you in Two-A.
            if (classA && n == MY_ROW * IN_A_ROW + MY_PLACE) n = a++;
            places.put(e, place(classA, n));
        }
        for (StudentEntity e : going) stand(world, e, places.get(e), 90f);
        if (coach != null) stand(world, coach, new Vec3d(TEACHER_X, 0, TEACHER_Z), -90f);
        if (kuroda != null) stand(world, kuroda, new Vec3d(TEACHER_X + 0.5, 0, A_FROM - 7.2), -60f);
    }

    private static Vec3d place(boolean classA, int n) {
        int row = Math.min(ROWS + 2, n / IN_A_ROW), across = n % IN_A_ROW;
        double x = FIRST_ROW + row * ROW_APART, z = classA ? A_FROM - across * ACROSS : B_FROM + across * ACROSS;
        return new Vec3d(x, 0, z);
    }

    private static Vec3d mine() {
        return place(true, MY_ROW * IN_A_ROW + MY_PLACE);
    }

    private static void stand(ServerWorld world, StudentEntity e, Vec3d at, float yaw) {
        double y = snow(world, at.x, at.z);
        e.setNoGravity(true);
        e.noClip = false;
        e.refreshPositionAndAngles(at.x, y, at.z, yaw, 0f);
        e.setBodyYaw(yaw);
        e.setHeadYaw(yaw);
    }

    // ------------------------------------------------------------------ in the lines

    /** Off the coach and over to your place in the lines with two of your class, and Coach Iwata's talk. */
    private static void linesScene(ServerPlayerEntity p, RunState s, int run) {
        ServerWorld world = p.getServerWorld();
        Vec3d slot = mine();
        List<Vec3d> points = new ArrayList<>();
        for (double[] c : new double[][]{{COACH_DOOR.x, COACH_DOOR.z}, {-474.5, -298.6}, {-471.6, -303.5}, {-470.6, -310}, {-468, -315.5}, {-466, -321.5}, {-465.5, slot.z}, {slot.x, slot.z}}) {
            points.add(new Vec3d(c[0], snow(world, c[0], c[1]), c[1]));
        }
        stage = Stage.LINING_UP;
        way = new PathWalker(points);
        ticks = (int) (way.length() / WALK_PACE);
        age = 0;
        held = false;
        // The two either side of you in the line walk over with you.
        walkers.clear();
        StudentEntity left = neighbour(-1), right = neighbour(1);
        if (left != null) walkers.add(left);
        if (right != null) walkers.add(right);
        beats.clear();
        nextBeat = 0;
        StudentEntity a = walkers.isEmpty() ? null : walkers.get(0), b = walkers.size() > 1 ? walkers.get(1) : a;
        if (a != null) {
            String an = name(a);
            beats.add(new Beat(0.06, a, an, "Fresh snow. Look at it. Nobody's touched it."));
            beats.add(new Beat(0.3, b, name(b), "Have you ever skied before?",
                    Talk.option("A bit.", q -> say(q, b, "Then you're with us. Don't let me fall off the lift.")),
                    Talk.option("Never.", q -> say(q, b, "It's fine. Bend your knees and lean forward. That's all anyone knows."))));
        }
        String coachName = coach == null ? "Coach Iwata" : name(coach), kurodaName = kuroda == null ? "Ms. Kuroda" : name(kuroda);
        int count = going.size() + 1;
        // Held at your place while he talks.
        beats.add(new Beat(0.97, coach, coachName, "Right! Two-A on my left, Two-B on my right. Eyes on me, not on the snow."));
        beats.add(new Beat(0.97, coach, coachName, "That's a four-seat chairlift. " + Numbers.spell(count) + " of you, so it takes a few goes. Queue in your groups, bar down, and nobody swings the chair."));
        beats.add(new Beat(0.97, coach, coachName, "Never skied? You're with Ms. Kuroda on the Family Course, the easy one round through the trees. Everyone else up the lift and down the long run, in your groups. Nobody goes off the piste. Nobody goes anywhere on their own."));
        beats.add(new Beat(0.97, kuroda, kurodaName, "We count heads at the bottom before lunch. Every head. Off you go."));
        for (ServerPlayerEntity q : riders()) RunManager.sendWalk(q, points, ticks, "");
        Kokuhaku.LOG.info("Ski trip: lining up, {} blocks, {} ticks, walking over with {}", (int) way.length(), ticks, walkers.stream().map(SkiTrip::name).toList());
    }

    /** Whoever's in the line next to your place: -1 the one before, 1 the one after. */
    private static StudentEntity neighbour(int side) {
        Vec3d slot = mine();
        StudentEntity best = null;
        double nearest = Double.MAX_VALUE;
        for (Map.Entry<StudentEntity, Vec3d> e : places.entrySet()) {
            Vec3d at = e.getValue();
            if (Math.abs(at.x - slot.x) > 0.1 || Math.signum(slot.z - at.z) != side) continue;
            double d = Math.abs(at.z - slot.z);
            if (d < nearest) {
                nearest = d;
                best = e.getKey();
            }
        }
        return best;
    }

    private static String name(StudentEntity e) {
        if (e == null) return "";
        if (e.getSkin() < Roster.TOTAL) return Roster.get(e.getSkin()).firstName();
        return e.getCustomName() == null ? "" : e.getCustomName().getString();
    }

    /** A reply to something you answered: said straight away, and the scene waits for it. */
    private static void say(ServerPlayerEntity p, StudentEntity by, String line) {
        if (p == null || by == null) return;
        Talk.say(p, name(by), line, by.getId());
        for (ServerPlayerEntity q : riders()) if (q != p) Talk.say(q, name(by), line, by.getId());
        speaking = by;
        speakingFor = hold(line);
    }

    private static int hold(String line) {
        return 50 + line.length();
    }

    // ------------------------------------------------------------------ every tick

    static void tick(MinecraftServer server, RunState s) {
        if (stage == Stage.NONE) {
            if (server.getTicks() % 200 == 0) strays(server, s);
            return;
        }
        ServerPlayerEntity p = player;
        if (p == null || p.isRemoved() || RunManager.isOut(p)) {
            if (!promote()) {
                abort(server, s);
                return;
            }
            p = player;
        }
        if (speakingFor > 0 && --speakingFor == 0 && speaking != null) speaking.setWalkTalking(false);
        switch (stage) {
            case LINING_UP -> linesTick(p, s);
            case ON_THE_LIFT, SKIING -> glideTick(p, s);
            case COUNTING -> countTick(p, s);
            default -> {
            }
        }
    }

    /** The next thing anyone says, when it's time and nobody's still talking or waiting on you. */
    private static boolean beat(ServerPlayerEntity p, double scene) {
        if (nextBeat >= beats.size() || speakingFor > 0 || Talk.waiting(p)) return false;
        Beat b = beats.get(nextBeat);
        if (scene < b.at) return false;
        nextBeat++;
        if (b.line.isEmpty()) return true;
        Talk.say(p, b.name, b.line, b.by == null ? -1 : b.by.getId(), b.answers);
        // The rest of the party hear it too. Only the one the scene follows answers.
        for (ServerPlayerEntity q : riders()) if (q != p) Talk.say(q, b.name, b.line, b.by == null ? -1 : b.by.getId());
        speaking = b.by;
        speakingFor = b.answers.length > 0 ? 30 : hold(b.line);
        if (speaking != null) speaking.setWalkTalking(true);
        return true;
    }

    private static void linesTick(ServerPlayerEntity p, RunState s) {
        ServerWorld world = p.getServerWorld();
        // Stopped at your place until he's done.
        boolean waiting = age >= ticks - 24 && nextBeat < beats.size();
        if (waiting != held) {
            held = waiting;
            for (ServerPlayerEntity q : riders()) RunManager.sendWalkHold(q, held);
        }
        if (!held) age++;
        if (age % CLOCK_EVERY == 0) for (ServerPlayerEntity q : riders()) RunManager.sendWalkClock(q, age);
        double progress = Math.min(1, age / (double) ticks);
        Vec3d at = way.at(progress), heading = way.heading(progress);
        for (int i = 0; i < walkers.size(); i++) {
            StudentEntity e = walkers.get(i);
            Vec3d slot = places.get(e);
            double side = i == 0 ? BESIDE : -BESIDE;
            Vec3d along = way.at(Math.min(1, progress + 0.6 / way.length()));
            Vec3d beside = along.add(-heading.z * side, 0, heading.x * side);
            // Into their own places in the line over the last few steps.
            double into = MathHelper.clamp((progress - 0.82) / 0.16, 0, 1);
            Vec3d feet = slot == null ? beside : beside.lerp(new Vec3d(slot.x, beside.y, slot.z), into * into * (3 - 2 * into));
            Vec3d was = e.getPos();
            float yaw = into >= 1 ? 90f : (float) (Math.toDegrees(Math.atan2(feet.z - was.z, feet.x - was.x)) - 90);
            if (feet.squaredDistanceTo(was) < 1e-4) yaw = e.getYaw();
            e.refreshPositionAndAngles(feet.x, snow(world, feet.x, feet.z), feet.z, yaw, 0f);
            e.setBodyYaw(yaw);
            e.setHeadYaw(speaking == e ? yawTo(feet, at) : yaw);
        }
        // The lines look round at whoever's talking.
        if (speaking != null && (speaking == coach || speaking == kuroda) && age % 5 == 0) {
            for (StudentEntity e : going) {
                if (walkers.contains(e)) continue;
                float to = yawTo(e.getPos(), speaking.getPos());
                e.setHeadYaw(e.getBodyYaw() + MathHelper.clamp(MathHelper.wrapDegrees(to - e.getBodyYaw()), -70f, 70f));
            }
        }
        if (age % FOLLOW_EVERY == 0) follow(world, at, 0);
        beat(p, held ? 0.97 : progress);
        if (age >= ticks) {
            int run = trip;
            stage = Stage.ON_THE_LIFT;
            way = null;
            for (ServerPlayerEntity q : riders()) RunManager.sendBlack(q, RunManager.homeFor(q, s), FADE * 2, "");
            RunManager.later(FADE, () -> {
                if (run == trip && player != null) lift(player, s);
            });
        }
    }

    private static float yawTo(Vec3d from, Vec3d to) {
        return (float) (Math.toDegrees(Math.atan2(to.z - from.z, to.x - from.x)) - 90);
    }

    // ------------------------------------------------------------------ up on the chair

    /** Who you ride up with: her, if she's here and wants it enough, or one of the two you lined up with. */
    private static StudentEntity partner(RunState s) {
        StudentEntity her = yandere(s);
        if (her != null && (s.herFeeling() >= 0 || random.nextBoolean())) return her;
        for (StudentEntity e : going) if (e.getSkin() == s.dating) return e;
        return walkers.isEmpty() ? (going.isEmpty() ? null : going.get(0)) : walkers.get(walkers.size() - 1);
    }

    private static StudentEntity yandere(RunState s) {
        int y = s.freeYandere();
        if (s.caught.contains(y)) return null;
        for (StudentEntity e : going) if (e.getSkin() == y) return e;
        return null;
    }

    private static void lift(ServerPlayerEntity p, RunState s) {
        ServerWorld world = p.getServerWorld();
        List<Vec3d> line = SkiLift.line();
        if (line.size() < 2) {
            ski(p, s);
            return;
        }
        way = new PathWalker(line);
        ticks = (int) (way.length() / LIFT_PACE);
        age = 0;
        crew.clear();
        crewBy.clear();
        StudentEntity with = partner(s);
        List<StudentEntity> others = new ArrayList<>(going);
        if (with != null) others.remove(with);
        java.util.Collections.shuffle(others, random);
        // Your chair: you on the end, them beside you, and two more on the far side. Then the chairs ahead, full of the class.
        int k = 0;
        if (with != null) addCrew(with, SkiCrew.RIDER, -0.34, 0);
        double[] seats = {-1.01, -0.34, 0.34, 1.01};
        for (int c = 0; c < 6 && k < others.size(); c++) {
            double ahead = c == 0 ? 0 : c * CHAIR_APART;
            for (double seat : seats) {
                if (c == 0 && (seat == -1.01 || seat == -0.34)) continue;
                if (k >= others.size()) break;
                // Nobody on the near end of every other chair: they come up in threes as well as fours.
                if (c > 0 && seat == -1.01 && c % 2 == 0) continue;
                addCrew(others.get(k++), SkiCrew.RIDER, seat, ahead);
            }
        }
        beats.clear();
        nextBeat = 0;
        liftTalk(s, with);
        Vec3d on = way.at(0);
        follow(world, on, -2);
        RunManager.later(FADE, () -> {
            if (stage != Stage.ON_THE_LIFT || player == null) return;
            age = 0;
            for (ServerPlayerEntity q : riders()) RunManager.sendWalk(q, line, ticks, "lift|" + SkiCrew.encode(crew));
        });
        Kokuhaku.LOG.info("Ski trip: up on the chair with {}, {} more of the class on the chairs ahead, {} ticks", name(with), crew.size() - 1, ticks);
        placeCrew(world, 0);
    }

    private static void addCrew(StudentEntity e, int kind, double lane, double ahead) {
        addCrew(e, new SkiCrew.Member(e.getId(), kind, lane, ahead, ahead, 0, 0, random.nextDouble() * 6, -1));
    }

    private static void addCrew(StudentEntity e, SkiCrew.Member m) {
        crew.add(m);
        crewBy.put(m.id(), e);
        e.setNoGravity(true);
        e.noClip = true;
        e.setDoing(m.kind() == SkiCrew.RIDER ? StudentEntity.ON_THE_CHAIR : StudentEntity.SKIING);
    }

    private static void liftTalk(RunState s, StudentEntity with) {
        if (with == null) return;
        String n = name(with);
        boolean her = s.mystery().isYandere(with.getSkin());
        if (her) {
            Shadow.saw(s, "On the ski trip she counted the queue for the lift, so she'd be on your chair.");
            beats.add(new Beat(0.05, with, n, "I counted the queue. So I'd get this chair."));
            beats.add(new Beat(0.25, with, n, "It's quiet up here, isn't it? Nobody can get on or off till the top."));
            beats.add(new Beat(0.45, with, n, "My hands are cold. Would you hold the bar with me?",
                    Talk.option("Sure.", q -> {
                        RunState st = RunManager.state(q.server);
                        st.fondness[with.getSkin()] = Math.min(5, st.fondness[with.getSkin()] + 1);
                        st.markDirty();
                        say(q, with, "There. See? We fit.");
                    }),
                    Talk.option("You're fine.", q -> {
                        RunManager.state(q.server).longed(1);
                        say(q, with, "...Okay. I'm fine.");
                    })));
            beats.add(new Beat(0.75, with, n, "Look down there. Everyone's so small. You could pick any one of them up and put them somewhere else."));
            return;
        }
        beats.add(new Beat(0.05, with, n, "Don't look down. ...Okay, I looked down."));
        beats.add(new Beat(0.22, with, n, "Who are you going down with?",
                Talk.option("You, if you'll have me.", q -> {
                    RunState st = RunManager.state(q.server);
                    if (with.getSkin() < Roster.GIRLS) {
                        st.fondness[with.getSkin()] = Math.min(5, st.fondness[with.getSkin()] + 1);
                        st.markDirty();
                    }
                    say(q, with, "Deal. Don't leave me behind at the bottom.");
                }),
                Talk.option("Whoever's at the top.", q -> say(q, with, "Fair. It's a free country. Mostly."))));
        beats.add(new Beat(0.5, with, n, s.dead.isEmpty() ? "You can see the whole town from up here. It looks so small. Like you could put it in your pocket."
                : "Everyone's laughing today. Like nothing's happened. Is that wrong? I don't know if that's wrong."));
        beats.add(new Beat(0.78, with, n, "Bar up in a minute. If I fall off getting off, you didn't see it."));
    }

    /** Everyone where the scene has them this tick: on the chairs, or on the way down. */
    private static void placeCrew(ServerWorld world, double scene) {
        if (way == null) return;
        boolean skiing = stage == Stage.SKIING;
        java.util.function.DoubleUnaryOperator where = skiing ? PathWalker::glide : q -> q;
        for (SkiCrew.Member m : crew) {
            StudentEntity e = crewBy.get(m.id());
            if (e == null) continue;
            Vec3d flat = SkiCrew.flat(m, way, scene, where);
            float yaw = SkiCrew.yaw(m, way, scene, where);
            double y = m.kind() == SkiCrew.RIDER ? flat.y - 2.15 : snow(world, flat.x, flat.z);
            e.refreshPositionAndAngles(flat.x, y, flat.z, yaw, 0f);
            e.setBodyYaw(yaw);
            e.setHeadYaw(yaw);
            if (skiing && SkiCrew.fallen(m, scene) && e.doing() != StudentEntity.SKI_FALLEN) e.setDoing(StudentEntity.SKI_FALLEN);
        }
    }

    private static void glideTick(ServerPlayerEntity p, RunState s) {
        if (way == null) return;
        age++;
        double scene = Math.min(1, age / (double) ticks);
        placeCrew(p.getServerWorld(), scene);
        if (age % CLOCK_EVERY == 0) for (ServerPlayerEntity q : riders()) RunManager.sendWalkClock(q, age);
        if (age % (stage == Stage.SKIING ? FOLLOW_EVERY : 3) == 0) {
            Vec3d here = way.at(stage == Stage.SKIING ? PathWalker.glide(scene) : scene);
            follow(p.getServerWorld(), here, stage == Stage.SKIING ? 0 : -2);
        }
        beat(p, scene);
        if (age < ticks) return;
        int run = trip;
        Stage was = stage;
        way = null;
        Talk.choose(p, -1);
        for (ServerPlayerEntity q : riders()) RunManager.sendBlack(q, RunManager.homeFor(q, s), FADE * 2, "");
        RunManager.later(FADE, () -> {
            if (run != trip || player == null) return;
            for (SkiCrew.Member m : crew) {
                StudentEntity e = crewBy.get(m.id());
                if (e != null) e.setDoing(StudentEntity.NOTHING);
            }
            if (was == Stage.ON_THE_LIFT) ski(player, s);
            else count(player, s);
        });
    }

    // ------------------------------------------------------------------ down the mountain

    private static void ski(ServerPlayerEntity p, RunState s) {
        ServerWorld world = p.getServerWorld();
        List<Vec3d> run = SkiSlope.runWay(world);
        stage = Stage.SKIING;
        way = new PathWalker(run);
        ticks = (int) (way.length() / SKI_PACE);
        age = 0;
        StudentEntity with = crew.isEmpty() ? null : crewBy.get(crew.get(0).id());
        crew.clear();
        crewBy.clear();
        List<StudentEntity> pool = new ArrayList<>(going);
        if (with != null) pool.remove(with);
        StudentEntity her = yandere(s);
        // She doesn't come down with you: she's the one who isn't there at the bottom.
        if (her != null && her != with) pool.remove(her);
        java.util.Collections.shuffle(pool, random);
        StudentEntity sporty = take(pool, Roster.Personality.SPORTY), clumsy = take(pool, Roster.Personality.CHEERFUL), loud = take(pool, Roster.Personality.GOSSIP);
        StudentEntity leader = pool.isEmpty() ? null : pool.remove(0);
        if (with != null) addCrew(with, new SkiCrew.Member(with.getId(), SkiCrew.SKIER, 3.0, 2.5, 4.5, 0.6, 0.8, 0.5, -1));
        if (loud != null) addCrew(loud, new SkiCrew.Member(loud.getId(), SkiCrew.SKIER, -3.2, -1.5, 2.5, 0.2, 0.3, 2.1, -1));
        if (sporty != null) addCrew(sporty, new SkiCrew.Member(sporty.getId(), SkiCrew.SKIER, 4.6, -16, 20, 0.3, 0.42, 4.0, -1));
        if (clumsy != null) addCrew(clumsy, new SkiCrew.Member(clumsy.getId(), SkiCrew.SKIER, -4.4, 7, 7, 0, 0, 1.2, 0.56));
        if (leader != null) addCrew(leader, new SkiCrew.Member(leader.getId(), SkiCrew.SKIER, 0.6, 13, 10, 0.75, 0.9, 3.3, -1));
        beats.clear();
        nextBeat = 0;
        if (with != null) beats.add(new Beat(0.04, with, name(with), s.mystery().isYandere(with.getSkin()) ? "Stay where I can see you." : "Last one down buys the hot chocolate!"));
        if (loud != null) beats.add(new Beat(0.15, loud, name(loud), "Watch the edge on this bit! It drops right off!"));
        if (sporty != null) beats.add(new Beat(0.3, sporty, name(sporty), "On your right! Coming through!"));
        if (loud != null && sporty != null) beats.add(new Beat(0.37, loud, name(loud), name(sporty) + ", you show-off!"));
        if (with != null) beats.add(new Beat(0.44, with, name(with), "How are you this good?",
                Talk.option("I'm not.", q -> say(q, with, "Could've fooled me. Don't look, there's a turn.")),
                Talk.option("Practice.", q -> say(q, with, "Show-off. I'm telling everyone."))));
        if (clumsy != null) {
            beats.add(new Beat(0.56, clumsy, name(clumsy), "Wait wait wait—"));
            beats.add(new Beat(0.6, clumsy, name(clumsy), "I'm okay! I'm okay! Go on, I'll catch you up!"));
        }
        if (leader != null) beats.add(new Beat(0.74, leader, name(leader), "Nearly there! Tuck in, follow me!"));
        if (with != null) beats.add(new Beat(0.88, with, name(with), "I can see the inn! I can smell the curry from here!"));
        Vec3d top = run.get(0);
        follow(world, top, 1);
        placeCrew(world, 0);
        RunManager.later(FADE, () -> {
            if (stage != Stage.SKIING || player == null) return;
            age = 0;
            for (ServerPlayerEntity q : riders()) RunManager.sendWalk(q, run, ticks, "ski|" + SkiCrew.encode(crew));
        });
        missing = her != null && her != with ? her : clumsy;
        Kokuhaku.LOG.info("Ski trip: down the run, {} blocks, {} ticks, with {}", (int) way.length(), ticks, crewBy.values().stream().map(SkiTrip::name).toList());
    }

    private static StudentEntity take(List<StudentEntity> pool, Roster.Personality kind) {
        for (StudentEntity e : pool) {
            if (Roster.get(e.getSkin()).personality() == kind) {
                pool.remove(e);
                return e;
            }
        }
        return pool.isEmpty() ? null : pool.remove(0);
    }

    // ------------------------------------------------------------------ the head count at the bottom

    private static void count(ServerPlayerEntity p, RunState s) {
        ServerWorld world = p.getServerWorld();
        stage = Stage.COUNTING;
        crew.clear();
        crewBy.clear();
        s.minute = 11 * 60 + 50;
        s.markDirty();
        world.setTimeOfDay(Schedule.worldTime(s.day, s.minute));
        for (ServerPlayerEntity q : riders()) RunManager.sendState(q, s);
        // Back in their lines, all but one.
        for (StudentEntity e : going) {
            e.noClip = false;
            if (e == missing) stand(world, e, new Vec3d(-474.5, 0, -347.5), 0f);
            else stand(world, e, places.get(e), 90f);
        }
        if (coach != null) stand(world, coach, new Vec3d(TEACHER_X, 0, TEACHER_Z), -90f);
        if (kuroda != null) stand(world, kuroda, new Vec3d(TEACHER_X + 0.5, 0, A_FROM - 7.2), -60f);
        Vec3d slot = mine();
        List<Vec3d> points = new ArrayList<>();
        for (double[] c : new double[][]{{-456.5, -333.5}, {-460.5, -328}, {-465.5, slot.z}, {slot.x, slot.z}}) points.add(new Vec3d(c[0], snow(world, c[0], c[1]), c[1]));
        way = new PathWalker(points);
        ticks = (int) (way.length() / WALK_PACE);
        age = 0;
        held = false;
        walkers.clear();
        beats.clear();
        nextBeat = 0;
        String coachName = coach == null ? "Coach Iwata" : name(coach), kurodaName = kuroda == null ? "Ms. Kuroda" : name(kuroda);
        // Everyone on the trip bar the one who's missing: the second years, and the party.
        int here = going.size() + riders().size() - 1;
        beats.add(new Beat(0.3, coach, coachName, "Lines! Same as this morning! I'm counting!"));
        beats.add(new Beat(0.97, coach, coachName, "..." + Numbers.spell(here - 1).toLowerCase() + ", " + Numbers.spell(here).toLowerCase() + ". " + Numbers.spell(here) + ". There should be " + Numbers.spell(here + 1).toLowerCase() + "."));
        beats.add(new Beat(0.97, kuroda, kurodaName, "Who's not here? Look along your row. Who's missing?"));
        StudentEntity tell = neighbour(-1);
        if (tell == null || tell == missing) tell = going.stream().filter(e -> e != missing).findFirst().orElse(coach);
        if (missing != null) {
            beats.add(new Beat(0.97, tell, name(tell), name(missing) + ". " + (missing.getSkin() < Roster.GIRLS ? "She" : "He") + " was on the lift behind us. I didn't see " + (missing.getSkin() < Roster.GIRLS ? "her" : "him") + " come down."));
            boolean her = s.mystery().isYandere(missing.getSkin());
            beats.add(new Beat(0.97, missing, name(missing), her ? "I'm here. Sorry. I came down through the trees. It was quieter. I could see you the whole way."
                    : "Here! I'm here! My ski came off and went down without me!"));
            if (her) Shadow.saw(s, "On the ski trip she was the last one down, out of the trees beside the run, not down the run itself.");
            beats.add(new Beat(0.97, coach, coachName, "Nobody leaves the piste! Inside, all of you. Lunch."));
        }
        for (ServerPlayerEntity q : riders()) RunManager.sendWalk(q, points, ticks, "");
    }

    private static void countTick(ServerPlayerEntity p, RunState s) {
        ServerWorld world = p.getServerWorld();
        boolean waiting = age >= ticks - 24 && nextBeat < beats.size();
        if (waiting != held) {
            held = waiting;
            for (ServerPlayerEntity q : riders()) RunManager.sendWalkHold(q, held);
        }
        if (!held) age++;
        if (age % CLOCK_EVERY == 0) for (ServerPlayerEntity q : riders()) RunManager.sendWalkClock(q, age);
        double progress = Math.min(1, age / (double) ticks);
        Vec3d at = way.at(progress);
        if (age % FOLLOW_EVERY == 0) follow(world, at, 0);
        // Whoever was missing comes out of the trees once they've noticed, and walks to their place.
        if (missing != null && nextBeat >= beats.size() - 2) {
            Vec3d to = places.get(missing), from = missing.getPos();
            if (to != null && from.squaredDistanceTo(to.x, from.y, to.z) > 0.3) {
                Vec3d step = new Vec3d(to.x - from.x, 0, to.z - from.z).normalize().multiply(0.13);
                Vec3d next = from.add(step);
                float yaw = yawTo(from, next);
                missing.refreshPositionAndAngles(next.x, snow(world, next.x, next.z), next.z, yaw, 0f);
                missing.setBodyYaw(yaw);
                missing.setHeadYaw(yawTo(next, at));
                missing.setNoGravity(true);
            }
        }
        if (speaking != null && age % 5 == 0) {
            for (StudentEntity e : going) {
                if (e == speaking || e == missing) continue;
                float to = yawTo(e.getPos(), speaking.getPos());
                e.setHeadYaw(e.getBodyYaw() + MathHelper.clamp(MathHelper.wrapDegrees(to - e.getBodyYaw()), -80f, 80f));
            }
        }
        beat(p, held ? 0.97 : progress);
        if (age < ticks) return;
        stage = Stage.HOMEWARD;
        way = null;
        int run = trip;
        String lunch = "Lunch in the great hall in the inn's annex: curry for " + Numbers.spell(going.size() + riders().size() + staff.size()).toLowerCase() + ", and the windows steamed up.\n\nThe afternoon on the slopes. Somebody builds a snowman with Coach Iwata's face.";
        for (ServerPlayerEntity q : riders()) RunManager.sendBlack(q, RunManager.homeFor(q, s), CARD, lunch);
        RunManager.later(CARD - 10, () -> {
            if (run == trip && player != null) homeward(player, s);
        });
    }

    // ------------------------------------------------------------------ home

    private static void homeward(ServerPlayerEntity p, RunState s) {
        int run = trip;
        for (ServerPlayerEntity q : riders()) RunManager.sendJourney(q, RIDE, "ちねつ\nChinetsu\nChinetsu Senior High\nThe coaches back down to school\nHalf the coach is asleep before the bottom of the mountain road.");
        RunManager.later(50, () -> {
            if (run == trip) home(p.server, s);
        });
    }

    /** Off the coaches at the school gate: everyone let go and the teachers back to the staff room. Gives the spots by the gate, nearest first. */
    private static List<Integer> backAtTheGate(MinecraftServer server) {
        Town town = RunManager.town();
        ServerWorld world = server.getOverworld();
        BlockPos gate = town.graph.pos(town.foyer);
        List<Integer> nodes = town.graph.nearestFew(Vec3d.ofBottomCenter(gate), going.size() + staff.size() + 4);
        int n = 0;
        for (StudentEntity e : going) {
            BlockPos at = town.graph.pos(nodes.get(Math.min(nodes.size() - 1, 2 + n++)));
            let(e);
            e.placeAt("", Vec3d.ofBottomCenter(at));
            e.replan();
        }
        for (StudentEntity e : staff) {
            BlockPos at = town.graph.pos(nodes.get(Math.min(nodes.size() - 1, 2 + n++)));
            let(e);
            e.placeAt("", Vec3d.ofBottomCenter(at));
            e.replan();
        }
        SkiResort.coaches(world, false);
        holdChunks(world, false);
        Kokuhaku.LOG.info("Ski trip: home, {} let go at the school gate", going.size() + staff.size());
        going.clear();
        staff.clear();
        places.clear();
        return nodes;
    }

    /** Home: everyone off the coaches, the party with them, and the clock going again. */
    private static void home(MinecraftServer server, RunState s) {
        Town town = RunManager.town();
        ServerWorld world = server.getOverworld();
        List<ServerPlayerEntity> back = riders();
        List<Integer> nodes = backAtTheGate(server);
        s.minute = HOME_AT;
        s.markDirty();
        world.setTimeOfDay(Schedule.worldTime(s.day, s.minute));
        Vec3d at = Vec3d.ofBottomCenter(town.graph.pos(nodes.get(0)));
        for (ServerPlayerEntity q : back) {
            q.teleport(world, at.x, at.y, at.z, q.getYaw(), 0f);
            RunManager.setBusy(q, false);
        }
        stage = Stage.NONE;
        trip++;
        player = null;
        along.clear();
        // The trip held the clock for everyone, party or not, so it lets go of it outright.
        RunManager.endHold();
        for (ServerPlayerEntity q : server.getPlayerManager().getPlayerList()) {
            RunManager.sendState(q, s);
            // Whoever missed the coaches: the day goes by, and the clock catches up with them.
            if (!back.contains(q) && !RunManager.isOut(q)) RunManager.sendBlack(q, RunManager.homeFor(q, s), 70, "Ten past four.\nThe coaches are back at the school gate.");
        }
    }

    /** Gone mid-trip: off the mountain to the school gate, so they're saved standing somewhere. The rest carry on without them. */
    static void leave(ServerPlayerEntity p) {
        if (stage == Stage.NONE || p != player && !along.contains(p)) return;
        along.remove(p);
        Town town = RunManager.town();
        if (town != null) {
            Vec3d gate = Vec3d.ofBottomCenter(town.graph.pos(town.foyer));
            p.teleport(p.server.getOverworld(), gate.x, gate.y, gate.z, p.getYaw(), 0f);
        }
        RunManager.setBusy(p, false);
        if (p != player) return;
        player = null;
        if (!promote()) home(p.server, RunManager.state(p.server));
    }

    private static void abort(MinecraftServer server, RunState s) {
        Kokuhaku.LOG.info("Ski trip cut short");
        home(server, s);
    }

    /** Anyone still marked as away with nobody on the trip (a Continue mid-trip): back to the town. */
    private static void strays(MinecraftServer server, RunState s) {
        Town town = RunManager.town();
        if (town == null) return;
        if (wentWithoutYou) return;
        List<? extends StudentEntity> left = server.getOverworld().getEntitiesByType(Kokuhaku.STUDENT, e -> e.getCommandTags().contains(TAG));
        if (left.isEmpty()) return;
        for (StudentEntity e : left) {
            let(e);
            if (e.getSkin() < Roster.TOTAL) e.placeAt("home", Routines.homePos(e.getSkin(), s, town));
            else e.placeAt("", Vec3d.ofBottomCenter(town.graph.pos(town.foyer)));
            e.replan();
        }
        SkiResort.coaches(server.getOverworld(), false);
        Kokuhaku.LOG.info("Ski trip: {} left at the ski ground sent home", left.size());
    }

    /** Numbers in words, the way a teacher counts heads out loud. */
    static final class Numbers {
        private static final String[] ONES = {"Zero", "One", "Two", "Three", "Four", "Five", "Six", "Seven", "Eight", "Nine", "Ten", "Eleven", "Twelve", "Thirteen", "Fourteen", "Fifteen",
                "Sixteen", "Seventeen", "Eighteen", "Nineteen"};
        private static final String[] TENS = {"", "", "Twenty", "Thirty", "Forty", "Fifty", "Sixty", "Seventy", "Eighty", "Ninety"};

        static String spell(int n) {
            if (n < 0) return String.valueOf(n);
            if (n < 20) return ONES[n];
            if (n < 100) return TENS[n / 10] + (n % 10 == 0 ? "" : "-" + ONES[n % 10].toLowerCase());
            return String.valueOf(n);
        }
    }
}
