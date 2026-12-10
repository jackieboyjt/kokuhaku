package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.entity.StudentEntity;
import com.kokuhaku.world.town.Town;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;

import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Who she goes for, and when. Not anyone, at random: whoever's been getting your time. Lunch at your table, an
 * evening out, walking her home, talking to her day after day; she minds all of it, the recent most. But a girl
 * you're actually with tonight (walked to her door, out with you, under your roof, or you under hers) is a girl
 * she can't get to, and she'll wait. The first week she only watches. The second, someone doesn't come in. From
 * the third she knows you're looking, and from the fourth she's hunting.
 * <p>
 * Whether tonight's a night is drawn in the morning, so what she does in the daytime (Tells) can give it away.
 */
final class Jealousy {
    /** The first night anyone can die, and the night by which someone has. */
    static final int FIRST_NIGHT = 8, FIRST_BODY_BY = 9;
    /** How likely a night is, by difficulty, before the week has its say. */
    private static final float[] CHANCE = {0.28f, 0.36f, 0.44f, 0.5f};
    /** Of that: the second week, the third (she knows you're looking), the fourth (the hunt). */
    private static final float WEEK_TWO = 0.45f, WEEK_THREE = 0.7f, WEEK_FOUR = 0.9f;
    /** What each kind of day with you weighs with her, and how fast a day fades from her mind. */
    private static final float TALK = 1f, LUNCH = 2f, WALK = 2f, EVENING = 3f, FADES = 0.72f;
    /** How much more likely a girl is for each point of it. */
    private static final float PER_POINT = 2.5f, BOY = 0.5f;
    /** Walking her home: this close, for this many minutes of her way. */
    private static final double BESIDE = 7;
    private static final int WALK_MINUTES = 5;
    private static final String[] COUNT = {"", "once", "twice", "three times", "four times", "five times", "every day"};

    private static final Map<Integer, Integer> walking = new HashMap<>();
    private static int walkDay = -1;
    /** Developer testing only: who she goes for tonight, whatever the odds say. */
    private static int devGoesFor = -1;

    private Jealousy() {
    }

    /** This morning's line (RunState.because) and whether she was thwarted (RunState.thwarted) are kept with the run. */
    static void reset() {
        walking.clear();
        devGoesFor = -1;
        walkDay = -1;
    }

    private static int bit(int day) {
        return 1 << Math.min(30, Math.max(0, day));
    }

    private static boolean on(int[] days, int g, int day) {
        return g >= 0 && g < days.length && (days[g] & bit(day)) != 0;
    }

    private static void mark(RunState s, int[] days, int g) {
        if (g < 0 || g >= days.length || on(days, g, s.day)) return;
        days[g] |= bit(s.day);
        s.markDirty();
    }

    // ------------------------------------------------------------ what you did

    /** Sat at your table for lunch. */
    static void lunch(RunState s, List<Integer> girls) {
        for (int g : girls) if (g >= 0 && g < Roster.GIRLS && Roster.get(g).female()) mark(s, s.lunchWith, g);
    }

    /** An evening with her: out together, or a night under one roof. */
    static void evening(RunState s, int g) {
        mark(s, s.eveningWith, g);
    }

    /** How much of your time a girl's had lately, to her mind. */
    static float envy(RunState s, int g) {
        if (g < 0 || g >= Roster.GIRLS || s.mystery().isYandere(g)) return 0f;
        float sum = 0f, weight = 1f;
        for (int d = s.day; d >= 1 && d > s.day - 10; d--) {
            float that = (on(s.daysWith, g, d) ? TALK : 0) + (on(s.lunchWith, g, d) ? LUNCH : 0) + (on(s.walkedWith, g, d) ? WALK : 0)
                    + (on(s.eveningWith, g, d) || s.hungOutOn[g] == d ? EVENING : 0);
            sum += that * weight;
            weight *= FADES;
        }
        return sum + (s.dating == g ? EVENING : 0);
    }

    /** With you tonight: walked to her door, or out with you this evening. Under one roof is RunManager's to say. */
    static boolean withYouTonight(RunState s, int g) {
        return on(s.walkedWith, g, s.day) || on(s.eveningWith, g, s.day) || s.hungOutOn[g] == s.day && s.day > 0;
    }

    // ------------------------------------------------------------ the nights

    private static float week(int day) {
        if (day < FIRST_NIGHT) return 0f;
        if (day < Stalker.HUNT_DAY) return WEEK_TWO;
        if (day < 22) return WEEK_THREE;
        return WEEK_FOUR;
    }

    private static boolean ordinary(RunState s) {
        return !s.devoted && !Living.active(s) && !Kept.on(s);
    }

    /** She isn't ready yet: the first week she only watches. Not in the other ways of playing, which keep their own time. */
    static boolean tooSoon(RunState s) {
        return ordinary(s) && s.day < FIRST_NIGHT;
    }

    /** Whether tonight's a night she means to, drawn from the seed and the day so the daytime can know it too. */
    static boolean tonight(RunState s) {
        boolean marked = s.livingVictim >= 0 && !s.dead.contains(s.livingVictim);
        if (!ordinary(s)) return marked || s.day >= 2 && new Random(s.seed ^ s.day * 0x4A45414CL).nextFloat() < CHANCE[s.difficulty.ordinal()] * 0.6f * Habits.killing(s) * Investigation.bolder(s);
        if (s.day < FIRST_NIGHT) return false;
        if (marked || s.thwarted || s.dead.isEmpty() && s.day >= FIRST_BODY_BY) return true;
        return new Random(s.seed ^ s.day * 0x4A45414CL).nextFloat() < CHANCE[s.difficulty.ordinal()] * week(s.day) * Habits.killing(s) * Investigation.bolder(s);
    }

    /** Whoever's had the most of you lately is the likeliest, but nobody's safe. */
    static int choose(RunState s, List<Integer> girls, Random random) {
        if (devGoesFor >= 0 && girls.contains(devGoesFor)) {
            int g = devGoesFor;
            devGoesFor = -1;
            return g;
        }
        float total = 0f;
        float[] weights = new float[girls.size()];
        for (int i = 0; i < girls.size(); i++) {
            // The boys are never what she minds most; any of them can still be the one.
            weights[i] = Roster.get(girls.get(i)).female() ? 1f + PER_POINT * envy(s, girls.get(i)) : BOY;
            total += weights[i];
        }
        float roll = random.nextFloat() * total;
        for (int i = 0; i < girls.size(); i++) {
            roll -= weights[i];
            if (roll <= 0f) return girls.get(i);
        }
        return girls.get(girls.size() - 1);
    }

    /** She went for someone who wasn't alone tonight. Nothing happens, this time, and she'll be back. */
    static void thwarted(RunState s, int girl) {
        s.thwarted = true;
        String name = Roster.get(girl).firstName(), their = Roster.get(girl).female() ? "her" : "his";
        Kokuhaku.LOG.info("Night {}: she went for {}, who wasn't alone", s.day, name);
        Shadow.saw(s, "She went to " + name + "'s house. " + name + " wasn't on " + their + " own tonight, so she stood across the road until the lights went out.");
        s.because = pick(s, girl,
                name + "'s mum says somebody stood across the road from their house half the night. She didn't go out to look.",
                "Somebody was outside " + name + "'s house last night. Just stood there. " + name + " doesn't know you know.");
    }

    /** Somebody died. Works out, for the morning, the plain thing that ties it back to you, without saying who. */
    static void died(RunState s, int girl, boolean marked) {
        s.thwarted = false;
        s.because = cause(s, girl, marked);
        s.markDirty();
        Kokuhaku.LOG.info("Night {}: {} died (envy {}). Morning: {}", s.day, Roster.get(girl).firstName(), String.format("%.1f", envy(s, girl)), s.because);
    }

    private static String cause(RunState s, int g, boolean marked) {
        if (!Roster.get(g).female()) return marked ? "He'd got too close to you, somehow. You can't think how." : "You hardly knew him. Nobody can say why him.";
        if (s.dating == g) return "She was your girlfriend. Everyone knew that.";
        if (s.warnedAbout.contains(g) && marked) return "You'd been asked to stay away from her. In writing.";
        // Marked for what she knew, not for you.
        if (marked && s.mystery().clues.stream().anyMatch(c -> c.witness() == g && c.kind() == Mystery.Kind.TRAIT && !s.found.contains(c.id()))) return "She'd been trying to tell you something. Nobody knows what.";
        int lunches = 0, walks = 0, evenings = 0, talks = 0, lastWalk = -1, lastEvening = -1;
        for (int d = Math.max(1, s.day - 6); d <= s.day; d++) {
            if (on(s.lunchWith, g, d)) lunches++;
            if (on(s.walkedWith, g, d)) {
                walks++;
                lastWalk = d;
            }
            if (on(s.eveningWith, g, d) || s.hungOutOn[g] == d) {
                evenings++;
                lastEvening = d;
            }
            if (on(s.daysWith, g, d)) talks++;
        }
        float best = Math.max(Math.max(evenings * EVENING, walks * WALK), Math.max(lunches * LUNCH, talks * TALK));
        if (best <= 0f) return marked ? "She'd got too close to you, somehow. You can't think how." : "You hardly knew her. Nobody can say why her.";
        if (best == evenings * EVENING) return "You'd spent " + Schedule.WEEKDAYS[Schedule.weekday(lastEvening)] + " evening with her. She'd told people about it.";
        if (best == walks * WALK) return "You walked her home on " + Schedule.WEEKDAYS[Schedule.weekday(lastWalk)] + ". Somebody must have seen the two of you.";
        if (best == lunches * LUNCH) return "She was the one who sat with you at lunch. " + capital(COUNT[Math.min(6, lunches)]) + " this week.";
        return talks >= 3 ? "You'd talked to her " + COUNT[Math.min(6, talks)] + " this week. More than to anyone." : "You'd stopped to talk to her. That was all.";
    }

    private static String capital(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private static String pick(RunState s, int g, String... lines) {
        return lines[new Random(s.seed ^ s.day * 31L ^ g).nextInt(lines.length)];
    }

    /** The line for this morning, for each of you, or null. */
    static String morning(RunState s) {
        return s.because;
    }

    /** A new night: last night's line has been said. */
    static void nightFalls(RunState s) {
        s.because = null;
        s.markDirty();
    }

    // ------------------------------------------------------------ walking her home

    /** After school, keep beside a girl on her way home for a few minutes and you've walked her home. */
    static void minute(MinecraftServer server, RunState s, List<ServerPlayerEntity> living) {
        if (s.minute % 5 == 0) for (StudentEntity e : RunManager.studentsOf(server)) e.setBandaged(Tells.bandaged(s, e.getSkin()));
        if (walkDay != s.day) {
            walkDay = s.day;
            walking.clear();
        }
        if (!ordinary(s) || s.minute < Schedule.AFTER_SCHOOL || s.minute > RunManager.curfewOf(s)) return;
        Town town = RunManager.town();
        if (town == null) return;
        for (StudentEntity e : RunManager.studentsOf(server)) {
            int g = e.getSkin();
            if (g >= Roster.GIRLS || !Roster.get(g).female() || s.dead.contains(g) || on(s.walkedWith, g, s.day) || !e.hasRoute()) continue;
            if (!"home".equals(Routines.target(g, s, town).key())) continue;
            ServerPlayerEntity beside = null;
            for (ServerPlayerEntity p : living) {
                if (!p.hasVehicle() && !RunManager.isGhost(p) && !RunManager.inScene(p) && p.squaredDistanceTo(e) < BESIDE * BESIDE) beside = p;
            }
            if (beside == null) continue;
            int minutes = walking.merge(g, 1, Integer::sum);
            if (minutes < WALK_MINUTES) continue;
            mark(s, s.walkedWith, g);
            Whispers.talkedTo(s, g);
            String name = Roster.get(g).firstName();
            Kokuhaku.LOG.info("Walked {} home", name);
            Zones.murmur(beside, "You walk " + name + " home. She's glad of it, and doesn't say so.");
        }
    }

    // ------------------------------------------------------------ developer testing

    /** Developer testing only: a girl you've had lunch with three days running and talked to every day. */
    static void devSetUp(RunState s) {
        int g = -1;
        for (int i : Roster.active(s.party.size())) if (Roster.get(i).female() && !s.mystery().isYandere(i)) {
            g = i;
            break;
        }
        if (g < 0) return;
        for (int d = s.day - 2; d <= s.day; d++) {
            s.lunchWith[g] |= bit(d);
            s.daysWith[g] |= bit(d);
        }
        Kokuhaku.LOG.info("Dev: {} has had lunch with you three days running (envy {})", Roster.get(g).firstName(), String.format("%.1f", envy(s, g)));
    }

    /**
     * Developer testing only: after school on day 9, you keep beside the girl you've had lunch with all week until
     * you've walked her home, then straight to bed. She's the one she'd go for, and tonight she can't.
     */
    static void devWalkHome(ServerPlayerEntity p, RunState s) {
        Town town = RunManager.town();
        int g = -1;
        for (int i : Roster.active(s.party.size())) if (s.lunchWith[i] != 0) g = i;
        if (g < 0) return;
        // She's the likeliest by a distance, but likeliest isn't certain: for the test, certain.
        devGoesFor = g;
        s.minute = Schedule.AFTER_SCHOOL + 5;
        devSettle(p, s, town);
        devFollow(p, s, g, 0);
    }

    private static void devFollow(ServerPlayerEntity p, RunState s, int g, int ticks) {
        if (on(s.walkedWith, g, s.day)) {
            Kokuhaku.LOG.info("Dev: walked {} home at {}; to bed", Roster.get(g).firstName(), Schedule.clock(s.minute));
            RunManager.goToSleep(p.server, s);
            devAfterNight(p, s, s.day + 1, false);
            return;
        }
        if (ticks > 20 * 600) {
            Kokuhaku.LOG.info("Dev: never walked {} home", Roster.get(g).firstName());
            return;
        }
        StudentEntity e = RunManager.studentsOf(p.server).stream().filter(x -> x.getSkin() == g).findFirst().orElse(null);
        if (e != null) {
            Vec3d at = e.getPos().add(Vec3d.fromPolar(0f, e.getBodyYaw()).multiply(-2.5));
            p.teleport(p.getServerWorld(), at.x, e.getY(), at.z, e.getBodyYaw(), 10f);
        }
        RunManager.later(10, () -> devFollow(p, s, g, ticks + 10));
    }

    /** Developer testing only: once it's that day and you're awake, the morning after. */
    static void devAfterNight(ServerPlayerEntity p, RunState s, int day) {
        devAfterNight(p, s, day, true);
    }

    private static void devAfterNight(ServerPlayerEntity p, RunState s, int day, boolean pictures) {
        if (s.day < day) {
            RunManager.later(20, () -> devAfterNight(p, s, day, pictures));
            return;
        }
        if (pictures) RunManager.later(440, () -> devMorning(p, s));
        else RunManager.later(440, () -> Kokuhaku.LOG.info("Dev: morning of day {}: dead {}, \"{}\"", s.day, s.dead.stream().map(i -> Roster.get(i).firstName()).toList(), s.because));
    }

    /**
     * Developer testing only: the morning after. Out on the field for the assembly, then (once she's in, late) a
     * look at her hand, with a shot of each; and what every tell says today, in the log.
     */
    static void devMorning(ServerPlayerEntity p, RunState s) {
        Town town = RunManager.town();
        int her = s.freeYandere();
        // Keep the note, so it's out of the way of the pictures.
        if (Talk.waiting(p)) Talk.choose(p, 0);
        for (int g : Roster.active(s.party.size())) {
            if (Tells.inLateAfter(s, g) || Tells.bandaged(s, g) || Tells.apart(s, g) || Tells.skipsClub(s, g)) {
                Kokuhaku.LOG.info("Dev tells day {}: {}{} late {} bandaged {} apart {} skips club {}", s.day, Roster.get(g).firstName(), g == her ? " (her)" : "",
                        People.late(s, g), Tells.bandaged(s, g), Tells.apart(s, g), Tells.skipsClub(s, g));
            }
        }
        Kokuhaku.LOG.info("Dev: special assembly today {}, vigil today {}, she means to tonight {}", Turning.specialAssembly(s), Turning.vigilDay(s), tonight(s));
        net.minecraft.server.world.ServerWorld world = p.getServerWorld();
        s.minute = 7 * 60 + 58;
        world.setTimeOfDay(Schedule.worldTime(s.day, s.minute));
        devSettle(p, s, town);
        p.teleport(world, -514.5, 22, -62.5, -90f, 6f);
        RunManager.later(80, () -> net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.send(p, com.kokuhaku.net.Net.SHOT, net.fabricmc.fabric.api.networking.v1.PacketByteBufs.empty()));
        RunManager.later(200, () -> {
            s.minute = Schedule.PERIOD_START[1] + Schedule.PERIOD_LENGTH + 4;
            world.setTimeOfDay(Schedule.worldTime(s.day, s.minute));
            devSettle(p, s, town);
            RunManager.later(40, () -> {
                StudentEntity e = RunManager.studentsOf(p.server).stream().filter(x -> x.getSkin() == her).findFirst().orElse(null);
                if (e == null) return;
                // Out in the hall at the break: stood in front of her, a little to her left, looking at her hand.
                e.getNavigation().stop();
                e.setAiDisabled(true);
                RunManager.later(160, () -> e.setAiDisabled(false));
                // Whichever way round her there's a clear view from, her front first.
                net.minecraft.util.math.Vec3d at = e.getPos().add(Vec3d.fromPolar(0f, e.getBodyYaw()).multiply(2.4));
                for (int turn = 0; turn < 8; turn++) {
                    Vec3d dir = Vec3d.fromPolar(0f, e.getBodyYaw() + 45f * (turn % 2 == 0 ? turn / 2 : -(turn + 1) / 2));
                    boolean clear = true;
                    for (double k = 0.6; k <= 2.6; k += 0.3) {
                        BlockPos b = BlockPos.ofFloored(e.getPos().add(dir.multiply(k)).add(0, 1.5, 0));
                        if (!world.getBlockState(b).getCollisionShape(world, b).isEmpty() || !world.getBlockState(b.down()).getCollisionShape(world, b.down()).isEmpty()) clear = false;
                    }
                    if (clear) {
                        at = e.getPos().add(dir.multiply(2.4));
                        break;
                    }
                }
                float yaw = (float) (Math.toDegrees(Math.atan2(e.getZ() - at.z, e.getX() - at.x)) - 90);
                p.teleport(world, at.x, e.getY(), at.z, yaw, 12f);
                Kokuhaku.LOG.info("Dev: looking at {} at {} (bandaged {})", Roster.get(her).firstName(), e.getBlockPos().toShortString(), e.isBandaged());
                RunManager.later(40, () -> net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.send(p, com.kokuhaku.net.Net.SHOT, net.fabricmc.fabric.api.networking.v1.PacketByteBufs.empty()));
                RunManager.later(120, () -> devVigil(p, s));
            });
        });
    }

    /** Developer testing only: everyone straight to where they'd be now, with you out of the way so nobody has to walk there. */
    private static void devSettle(ServerPlayerEntity p, RunState s, Town town) {
        net.minecraft.util.math.Vec3d was = p.getPos();
        p.teleport(p.getServerWorld(), was.x, was.y + 120, was.z, p.getYaw(), p.getPitch());
        for (StudentEntity e : RunManager.studentsOf(p.server)) Routines.settle(e, s, town);
        p.teleport(p.getServerWorld(), was.x, was.y, was.z, p.getYaw(), p.getPitch());
    }

    /** Developer testing only: on to the vigil, by the front doors after school. */
    private static void devVigil(ServerPlayerEntity p, RunState s) {
        Town town = RunManager.town();
        int today = s.day;
        while (!Turning.vigilDay(s) && s.day < Schedule.DAYS) s.day++;
        if (!Turning.vigilDay(s)) {
            s.day = today;
            Kokuhaku.LOG.info("Dev: no vigil this run");
            return;
        }
        net.minecraft.server.world.ServerWorld world = p.getServerWorld();
        s.minute = Schedule.AFTER_SCHOOL + 30;
        world.setTimeOfDay(Schedule.worldTime(s.day, s.minute));
        devSettle(p, s, town);
        net.minecraft.util.math.BlockPos doors = town.graph.pos(town.foyer);
        List<StudentEntity> there = RunManager.studentsOf(p.server).stream().filter(e -> e.routeKey() != null && e.routeKey().startsWith("vigil")).toList();
        net.minecraft.util.math.Vec3d mid = Vec3d.ofBottomCenter(doors);
        if (!there.isEmpty()) mid = there.stream().map(StudentEntity::getPos).reduce(Vec3d.ZERO, Vec3d::add).multiply(1.0 / there.size());
        Kokuhaku.LOG.info("Dev: the vigil, day {}, at the doors {}: {} there, gathered round {}", s.day, doors.toShortString(), there.size(), BlockPos.ofFloored(mid).toShortString());
        // From behind whoever's furthest back, looking past everyone to the candles.
        Vec3d look = Vec3d.ofBottomCenter(doors);
        StudentEntity back = there.stream().filter(e -> e.getPos().distanceTo(look) < 9).max(java.util.Comparator.comparingDouble(e -> e.getPos().distanceTo(look))).orElse(null);
        there.stream().limit(8).forEach(e -> Kokuhaku.LOG.info("Dev: at the vigil {} at {}", Roster.get(e.getSkin()).firstName(), e.getBlockPos().toShortString()));
        Vec3d from = back == null ? look.add(0, 0, -4) : back.getPos().add(back.getPos().subtract(look).normalize().multiply(1.2));
        float yaw = (float) (Math.toDegrees(Math.atan2(look.z - from.z, look.x - from.x)) - 90);
        p.teleport(world, from.x, from.y, from.z, yaw, 18f);
        RunManager.later(160, () -> net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.send(p, com.kokuhaku.net.Net.SHOT, net.fabricmc.fabric.api.networking.v1.PacketByteBufs.empty()));
        RunManager.later(200, () -> {
            p.teleport(world, look.x, look.y, look.z, yaw + 180f, 15f);
            RunManager.later(40, () -> {
                Kokuhaku.LOG.info("Dev: vigil shot two");
                net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.send(p, com.kokuhaku.net.Net.SHOT, net.fabricmc.fabric.api.networking.v1.PacketByteBufs.empty());
            });
        });
    }
}
