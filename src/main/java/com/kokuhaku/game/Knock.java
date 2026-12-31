package com.kokuhaku.game;

import com.kokuhaku.Difficulty;
import com.kokuhaku.Kokuhaku;
import com.kokuhaku.ModSounds;
import com.kokuhaku.entity.StudentEntity;
import com.kokuhaku.game.Roster.Personality;
import com.kokuhaku.game.Roster.Student;
import com.kokuhaku.world.town.Town;
import net.minecraft.block.BlockState;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * Someone at your front door, of an evening, or in a storm: one of the girls,
 * soaked, asking to come in. Let her in, talk through the door, send her home,
 * or sit very still and wait for her to go.
 *
 * Most nights it's only a classmate caught in the rain, and what you do is
 * small: she likes you a bit more or a bit less, and she might tell you
 * something while she dries off. But sometimes it's her, and she isn't here to
 * shelter. She's come to see what you'll do. She wants to be let in, and to be
 * the only one who would be; she wants you careful, because you're hers to
 * keep safe; and she always knows when you're lying, because she's been
 * watching your window. Shut her out, lie to her, or tell her she's nobody
 * special, and one time in five she doesn't go home.
 *
 * Once every few days at most, never on the first, and only ever at one of
 * your doors at a time: the others in a party don't hear a thing.
 *
 * And when it was her, it isn't always over when she goes. Your phone rings,
 * and it isn't ringing right. Or there are three knocks again, later on, and
 * they aren't at the door: they're on the glass of your window, upstairs.
 */
final class Knock {
    private static final int FIRST_DAY = 2, DAYS_BETWEEN = 4, BEFORE_CURFEW = 20;
    /** One in this many minutes at home: in a storm, in the rain, of a dry evening. */
    private static final int STORM_ONE_IN = 60, RAIN_ONE_IN = 150, EVENING_ONE_IN = 320;
    /** How often it's her at the door, and how often a wrong answer is the last one. */
    private static final int HER_ONE_IN = 4, TAKEN_ONE_IN = 5;
    /** Minutes a visit can hang about unanswered before it's let go. */
    private static final int STALE_AFTER = 30;
    private static final Random RANDOM = new Random();

    /** Who's at the door, since when, and the girl herself out on the step, if she's anywhere to be had. */
    private static final class Visit {
        final int girl, day, minute;
        final StudentEntity e;
        final BlockPos door;
        /** She doesn't go. She stands there, at the door, in the dark. */
        boolean lingers;

        Visit(int girl, int day, int minute, StudentEntity e, BlockPos door) {
            this.girl = girl;
            this.day = day;
            this.minute = minute;
            this.e = e;
            this.door = door;
        }
    }

    /** How far out from the door she stands to knock, and how far down the street she comes from. */
    private static final double ON_THE_STEP = 1.15, COMES_FROM = 18, WALKS_OFF = 30;
    /** Ticks between knocking and the voice through the door. */
    private static final int THEN_SPEAKS = 14;
    /** How long she stands on your step, not knocking, when she's decided not to go. */
    private static final int STANDS_THERE = 45 * 75;

    /** Developer testing only: it's her at the door, and afterwards both the phone and the window. */
    static boolean devHer;

    /** Whoever's at your door right now, by player. Never saved: a Continue starts with nobody knocking. */
    private static final Map<UUID, Visit> calling = new HashMap<>();

    private Knock() {
    }

    static void clear() {
        for (Visit v : calling.values()) if (v.e != null && Visitors.holds(v.e)) Visitors.release(v.e);
        calling.clear();
    }

    /** Somewhere nobody would come knocking: anything else going on, or not in your own home. */
    private static boolean canAnswer(ServerPlayerEntity p, RunState s) {
        Town.Home room = Radio.homeOf(p);
        if (room == null || !RunManager.inHouse(p, room) || RunManager.frontDoor(p.getServerWorld(), room) == null) return false;
        return !Ward.isAdmitted(p) && !Accomplice.is(p) && !RunManager.inScene(p) && !Talk.waiting(p) && !RunManager.hushed(p)
                && !Chase.active(p) && !WalkScene.active(p) && Stalker.closeness(p) == 0 && !calling.containsKey(p.getUuid()) && !Overnight.active(p)
                && !WindowFace.watching(p);
    }

    private static boolean due(RunState s) {
        return s.started && s.status == RunState.Status.PLAYING && s.day >= FIRST_DAY && s.day <= Schedule.DAYS
                && (s.knockedOn == 0 || s.day - s.knockedOn >= DAYS_BETWEEN) && !Festival.on(s) && !s.devoted && !Living.active(s) && !Kept.on(s)
                && !RunManager.scenePlaying() && System.getenv("KOKUHAKU_STAGE") == null;
    }

    static void minute(RunState s, List<ServerPlayerEntity> living) {
        // Whoever she came to see has left the game, or is out of it: she goes, rather than standing there held for good.
        calling.entrySet().removeIf(call -> {
            if (living.stream().anyMatch(p -> p.getUuid().equals(call.getKey()))) return false;
            Visit v = call.getValue();
            if (v.e != null && Visitors.holds(v.e)) walkOff(v.e);
            // Nor are they left in the middle of it, should they come back: not busy, and not still being asked.
            RunManager.setBusy(call.getKey(), false);
            Talk.forget(call.getKey());
            return true;
        });
        // A visit nobody's answering any more (the night came, or something else took over) is over.
        for (ServerPlayerEntity p : living) {
            Visit v = calling.get(p.getUuid());
            // A day late, she isn't still out there to ring or knock again: no phone, no window.
            if (v != null && !Talk.waiting(p) && (v.day != s.day || s.minute - v.minute > STALE_AFTER)) gone(p, v.day == s.day);
        }
        if (!due(s)) return;
        boolean storm = Rain.storm(s), wet = Rain.now(s);
        if (s.minute < (wet ? Schedule.AFTER_SCHOOL : Schedule.EVENING) || s.minute > RunManager.curfewOf(s) - BEFORE_CURFEW) return;
        if (RANDOM.nextInt(storm ? STORM_ONE_IN : wet ? RAIN_ONE_IN : EVENING_ONE_IN) != 0) return;
        List<ServerPlayerEntity> could = new ArrayList<>();
        for (ServerPlayerEntity p : living) if (canAnswer(p, s)) could.add(p);
        if (could.isEmpty()) return;
        Collections.shuffle(could, RANDOM);
        int girl = visitor(could.get(0), s);
        if (girl >= 0) knock(could.get(0), s, girl);
    }

    /** Who it is: her, now and then, while she's still free; otherwise any girl still alive. */
    private static int visitor(ServerPlayerEntity p, RunState s) {
        int her = -1;
        for (int y : s.mystery().yanderes) {
            if (!s.caught.contains(y) && !s.dead.contains(y)) {
                her = y;
                break;
            }
        }
        List<Integer> girls = new ArrayList<>();
        // Only the girls in this run (a smaller party has fewer), and none of them dead or taken away.
        for (int g = 0; g < Roster.girlsFor(Math.max(1, s.party.size())); g++) {
            if (Roster.get(g).female() && !s.dead.contains(g) && !s.caught.contains(g) && !s.mystery().isYandere(g)) girls.add(g);
        }
        // Someone who's about, so it's really her on your step and not only a voice.
        List<Integer> about = new ArrayList<>();
        for (int g : girls) if (Visitors.find(p.server, g) != null) about.add(g);
        if (!about.isEmpty()) girls = about;
        String forced = System.getenv("KOKUHAKU_VISITOR");
        if (her >= 0 && (devHer || "her".equals(forced))) return her;
        if ("other".equals(forced) && !girls.isEmpty()) return girls.get(RANDOM.nextInt(girls.size()));
        // After the fireworks she's happy, for now, and leaves you be.
        if (her >= 0 && !Festival.safeTonight(s) && (girls.isEmpty() || RANDOM.nextInt(HER_ONE_IN) == 0)) return her;
        return girls.isEmpty() ? -1 : girls.get(RANDOM.nextInt(girls.size()));
    }

    /** Developer testing only: someone knocks now, whatever the day. */
    static void devKnock(ServerPlayerEntity p, RunState s) {
        int girl = visitor(p, s);
        if (girl >= 0) knock(p, s, girl);
    }

    private static void knock(ServerPlayerEntity p, RunState s, int girl) {
        s.knockedOn = s.day;
        s.markDirty();
        RunManager.setBusy(p, true);
        Kokuhaku.LOG.info("{} knocks at {}'s door{}", Roster.get(girl).firstName(), p.getGameProfile().getName(), s.mystery().isYandere(girl) ? " (it's her)" : "");
        Town.Home room = Radio.homeOf(p);
        BlockPos door = room == null ? null : RunManager.frontDoor(p.getServerWorld(), room);
        StudentEntity e = door == null ? null : Visitors.find(p.server, girl);
        Visit v = new Visit(girl, s.day, s.minute, e, door);
        calling.put(p.getUuid(), v);
        if (e != null && upTheStreet(p, s, v)) return;
        Kokuhaku.LOG.info("Knock: only a voice ({})", door == null ? "no front door" : e == null ? "she isn't anywhere about" : "nowhere out of sight to come from");
        Visit voice = new Visit(girl, s.day, s.minute, null, door);
        calling.put(p.getUuid(), voice);
        // Nobody to see: only the knocking, and a voice.
        Vec3d at = door == null ? p.getPos() : Vec3d.ofCenter(door);
        Sfx.at(p, ModSounds.KNOCK_THREE, at, 1f, isHer(s, Roster.get(girl)) ? 0.92f : 1f);
        RunManager.later(32, () -> {
            if (calling.get(p.getUuid()) == voice) ask(p, s, Roster.get(girl));
        });
    }

    /**
     * She comes up the street to your door, soaked if it's raining, from somewhere you couldn't have
     * seen her start. False if there's nowhere out of your sight for her to come from.
     */
    private static boolean upTheStreet(ServerPlayerEntity p, RunState s, Visit v) {
        StudentEntity e = v.e;
        ServerWorld world = p.getServerWorld();
        Vec3d step = Visitors.step(world, v.door, ON_THE_STEP), knocks = Vec3d.ofBottomCenter(v.door);
        Visitors.hold(e);
        e.setWet(Rain.now(s));
        Visitors.put(e, step, yaw(step, knocks));
        List<Vec3d> street = Visitors.offDownTheStreet(e, COMES_FROM);
        int from = street.size() - 1;
        while (from >= 0 && Visitors.seenBy(p, street.get(from))) from--;
        if (from < 0 && Visitors.seenBy(p, step)) {
            Visitors.release(e);
            return false;
        }
        Runnable atTheDoor = () -> {
            Visitors.face(e, knocks);
            Visitors.lookAt(e, knocks.add(0, 1.5, 0));
            RunManager.later(8, () -> {
                if (calling.get(p.getUuid()) != v) return;
                int knock = Roster.get(e.getSkin()).personality() == Personality.SHY ? StudentEntity.KNOCKING_SOFT : StudentEntity.KNOCKING;
                e.setDoing(knock);
                RunManager.later(StudentEntity.knockTicks(knock) + THEN_SPEAKS, () -> {
                    if (calling.get(p.getUuid()) != v) return;
                    speak(v);
                    ask(p, s, Roster.get(v.girl));
                });
            });
        };
        if (from < 0) {
            atTheDoor.run();
            return true;
        }
        List<Vec3d> back = new ArrayList<>();
        for (int i = from - 1; i >= 0; i--) back.add(street.get(i));
        back.add(step);
        Vec3d start = street.get(from);
        Visitors.put(e, start, yaw(start, back.get(0)));
        Visitors.walk(e, back, Visitors.INDOORS * 1.2, atTheDoor);
        Kokuhaku.LOG.info("Knock: {} comes up the street, {} blocks", Roster.get(e.getSkin()).firstName(), (int) start.distanceTo(step));
        return true;
    }

    private static float yaw(Vec3d from, Vec3d to) {
        return (float) (Math.toDegrees(Math.atan2(to.z - from.z, to.x - from.x)) - 90);
    }

    /** Her voice through the door, and her hands going with it; then her arms back round herself, if she's wet. */
    private static void speak(Visit v) {
        if (v == null || v.e == null || !Visitors.holds(v.e)) return;
        StudentEntity e = v.e;
        e.setDoing(StudentEntity.NOTHING);
        e.setWalkTalking(true);
        RunManager.later(60, () -> {
            if (!Visitors.holds(e) || e.doing() != StudentEntity.NOTHING || Visitors.walking(e)) return;
            e.setWalkTalking(false);
            if (e.isWet()) e.setDoing(StudentEntity.HUGGING);
        });
    }

    // ------------------------------------------------------------ afterwards

    /** How long after she's gone the phone goes, and then the window, in ticks. */
    private static final int PHONE_AFTER = 20 * 25, WINDOW_AFTER = 20 * 70, WINDOW_REACH = 6;

    /**
     * When it was her at the door, she isn't finished. Some nights your phone rings, wrong, with nobody on it.
     * Some nights there are three knocks again, a while later, on the glass of your window upstairs.
     * More often as the month goes on, and on the harder difficulties.
     */
    private static void afterwards(ServerPlayerEntity p, Visit v) {
        RunState s = RunManager.state(p.server);
        if (s.status != RunState.Status.PLAYING || !s.mystery().isYandere(v.girl)) return;
        String forced = devHer ? "both" : System.getenv("KOKUHAKU_KNOCK_AFTER");
        boolean phone = "phone".equals(forced) || "both".equals(forced) || forced == null && RANDOM.nextFloat() < Dread.chance(s, 0.25f, 0.4f, 0.55f, 0.7f);
        boolean window = "window".equals(forced) || "both".equals(forced) || forced == null && RANDOM.nextFloat() < Dread.chance(s, 0.1f, 0.2f, 0.35f, 0.45f);
        // Only the same evening: gone to bed in between, and it's morning when they'd come.
        int day = s.day, sleeps = RunManager.sleeps;
        if (phone) Dread.later(p, PHONE_AFTER, () -> {
            if (s.day == day && RunManager.sleeps == sleeps && stillIn(p, s)) phone(p);
        });
        if (window) Dread.later(p, phone ? WINDOW_AFTER : PHONE_AFTER + 20 * 20, () -> {
            if (s.day == day && RunManager.sleeps == sleeps && stillIn(p, s)) window(p, s);
        });
    }

    /** At home, and nothing else going on: anything else and the moment's gone. */
    private static boolean stillIn(ServerPlayerEntity p, RunState s) {
        Town.Home room = Radio.homeOf(p);
        return s.status == RunState.Status.PLAYING && room != null && RunManager.inHouse(p, room) && !RunManager.inScene(p)
                && !Talk.waiting(p) && !calling.containsKey(p.getUuid()) && !Chase.active(p) && !Overnight.active(p);
    }

    /** The phone in your pocket, ringing the way no phone rings. Nobody's there. */
    static void phone(ServerPlayerEntity p) {
        Kokuhaku.LOG.info("Knock: the phone rings wrong for {}", p.getGameProfile().getName());
        Sfx.near(p, ModSounds.PHONE_RING_WRONG, 0.75f, 1f);
        Fx.to(p).hold(30).vignette(0.4f, 140).hold(120).sound(ModSounds.STATIC_BURST, 0.5f, 0.8f).send();
        Dread.later(p, 150, () -> RunManager.tell(p, "", "When you look, there's no missed call. There's nothing on the screen at all."));
    }

    /** Three knocks on glass, from your room upstairs. Your room is not on the ground floor. */
    static void window(ServerPlayerEntity p, RunState s) {
        Town.Home room = Radio.homeOf(p);
        if (room == null) return;
        Vec3d glass = windowOf(p.getServerWorld(), room);
        Kokuhaku.LOG.info("Knock: three on the window upstairs for {}{}", p.getGameProfile().getName(), glass == null ? " (no glass found, by the bed)" : "");
        Vec3d at = glass != null ? glass : RunManager.bedsideOf(p, room).add(0, 1.4, 0);
        Sfx.at(p, ModSounds.KNOCK_THREE, at, 1f, 1.3f);
        for (int i = 0; i < 3; i++) RunManager.later(i * 7, () -> Sfx.at(p, SoundEvents.BLOCK_GLASS_HIT, at, 0.8f, 0.7f));
        Fx.to(p).hold(4).sound(ModSounds.HEARTBEAT_SLOW, 0.7f, 1f).vignette(0.45f, 120).send();
        boolean below = p.getY() < room.a().getY() - 1.5;
        RunManager.tell(p, "", below ? "Three knocks. Not at the door. Upstairs, on the glass of your window." : "Three knocks, on the glass of your window. Your room is not on the ground floor.");
        RunManager.hush(p, 60);
    }

    /** A pane of glass in your bedroom's walls, if there is one: where someone outside would have to be. */
    private static Vec3d windowOf(ServerWorld world, Town.Home room) {
        BlockPos bed = room.bedHead();
        Vec3d best = null;
        double bestD = Double.MAX_VALUE;
        boolean debug = "1".equals(System.getenv("KOKUHAKU_WINDOWDEBUG"));
        java.util.Map<String, Integer> seen = new java.util.TreeMap<>();
        for (BlockPos at : BlockPos.iterateOutwards(bed.up(), WINDOW_REACH, 2, WINDOW_REACH)) {
            BlockState state = world.getBlockState(at);
            if (debug && !state.isAir() && !state.isOpaqueFullCube(world, at)) seen.merge(net.minecraft.registry.Registries.BLOCK.getId(state.getBlock()) + " (" + state.getBlock().getClass().getSimpleName() + ")", 1, Integer::sum);
            if (!(state.getBlock() instanceof net.minecraft.block.PaneBlock || state.getBlock() instanceof net.minecraft.block.AbstractGlassBlock)) continue;
            if (!world.isSkyVisible(at) && !opensOut(world, room, at)) {
                if (debug) seen.merge("REJECTED glass: no open sky beside it", 1, Integer::sum);
                continue;
            }
            double d = at.getSquaredDistance(bed);
            if (d < bestD) {
                bestD = d;
                best = Vec3d.ofCenter(at);
            }
        }
        if (debug) Kokuhaku.LOG.info("Knock window search round the bed at {} (reach {}): found {}; non-solid blocks: {}", bed.toShortString(), WINDOW_REACH, best, seen);
        return best;
    }

    /** Glass with the open air on one side of it: a window, not a cabinet. */
    private static boolean opensOut(ServerWorld world, Town.Home room, BlockPos at) {
        for (net.minecraft.util.math.Direction way : net.minecraft.util.math.Direction.Type.HORIZONTAL) {
            // Under the shutters and window boxes the town hangs over its windows, the sky's a step further out.
            if (world.getBlockState(at.offset(way)).isAir() && WindowFace.outdoors(world, room, at.offset(way), way)) return true;
        }
        return false;
    }

    /** Away down the street, back the way she came. */
    private static void walkOff(StudentEntity e) {
        if (!Visitors.holds(e)) return;
        e.setDoing(StudentEntity.NOTHING);
        e.setWalkTalking(false);
        Visitors.lookAt(e, (Vec3d) null);
        List<Vec3d> off = Visitors.offDownTheStreet(e, WALKS_OFF);
        if (off.isEmpty()) Visitors.release(e);
        else Visitors.walk(e, off, Visitors.AWAY, () -> Visitors.release(e));
    }

    /** One line in each girl's own voice. Her too: she sounds just like herself. */
    static String voice(Student who, String cheerful, String shy, String cold, String gossip, String polite, String sporty) {
        String line = switch (who.personality()) {
            case CHEERFUL -> cheerful;
            case SHY -> shy;
            case COLD -> cold;
            case GOSSIP -> gossip;
            case POLITE -> polite;
            case SPORTY -> sporty;
        };
        return line.replace("%n", who.firstName()).replace("%f", who.name());
    }

    /** Someone's on your step right now, or on her way up to it. */
    static boolean atTheDoor(ServerPlayerEntity p) {
        return calling.containsKey(p.getUuid());
    }

    static boolean isHer(RunState s, Student who) {
        return s.mystery().isYandere(who.id());
    }

    /** On the easier modes, something in how she says it isn't right. */
    private static String slip(RunState s, Student who) {
        if (!isHer(s, who)) return "";
        if (s.difficulty == Difficulty.EASY || s.difficulty == Difficulty.MEDIUM && RANDOM.nextFloat() < 0.3f) {
            return RANDOM.nextBoolean() ? " \"I saw your light come on. I always see it.\"" : " \"I knew you'd be in. You're always in by now.\"";
        }
        return "";
    }

    /** She gives herself away, but only where the game would let her: Easy and Medium. */
    static boolean shows(RunState s) {
        return s.difficulty.ordinal() <= Difficulty.MEDIUM.ordinal();
    }

    private static void ask(ServerPlayerEntity p, RunState s, Student who) {
        boolean wet = Rain.now(s);
        String says = wet
                ? voice(who, "Hiii, it's %n! I'm soaked, like, actually soaked through. Can I come in? It's pouring!",
                "...H-hello? It's %n. From class. I'm sorry. Can I come in? It's pouring, and I didn't know whose door...",
                "It's %n. Open up. It's pouring and I'm not standing out here all night.",
                "It's %n! Let me in, let me in, it's pouring, and you will not believe what I just heard.",
                "Good evening. It's %f. I'm so sorry to impose. Might I come in until it eases? It's pouring.",
                "Yo, it's %n! Got caught out on my run. Can I come in? It's pouring!")
                : voice(who, "Hiii, it's %n! I was passing. Okay, I wasn't passing. Can I come in for a bit?",
                "...It's %n. Sorry. I'm sorry, it's late. Can I come in? Just for a minute?",
                "It's %n. Don't make it weird. Can I come in or not?",
                "It's %n. I've got something you'll want to hear. Can I come in?",
                "Good evening, it's %f. I'm sorry to call so late. May I come in for a moment?",
                "Yo, it's %n. Was out running, saw your light. Can I come in a sec?");
        Talk.say(p, "At the front door", "Someone's knocking. Then a voice through the door: \"" + says + "\"" + slip(s, who),
                Talk.option("Let her in.", q -> letIn(q, s, who, wet)),
                Talk.option("Talk through the door.", q -> throughTheDoor(q, s, who)),
                Talk.option("Tell her to go home.", q -> sendHome(q, s, who, wet)),
                Talk.option("Don't answer.", q -> stayQuiet(q, s, who)));
    }

    // ------------------------------------------------------------------ let in

    private static void letIn(ServerPlayerEntity p, RunState s, Student who, boolean wet) {
        Visit v = calling.get(p.getUuid());
        String in = wet
                ? voice(who, "%n bursts in, shaking water everywhere. ", "%n stands just inside the door, dripping, like she isn't sure she's allowed any further. ",
                "%n wrings her hair out on your step before she comes in. ", "%n's looking round before her wet shoes are even off. ",
                "%n takes her shoes off and lines them up exactly, and apologises for the puddle. ", "%n shakes herself off like a dog. ")
                : voice(who, "%n bounces in. ", "%n stands just inside the door, like she isn't sure she's allowed any further. ",
                "%n comes in without looking at you. ", "%n's looking round before her shoes are even off. ",
                "%n takes her shoes off and lines them up exactly. ", "%n comes in still out of breath. ");
        if (v != null && v.e != null && Visitors.holds(v.e)) {
            // She's really here: in she comes, and the rest is said sat down.
            calling.remove(p.getUuid());
            Overnight.comeIn(p, s, v.e, v.door, wet, in.trim());
            return;
        }
        String asks = voice(who, "\"Thank you thank you thank you. Okay, real question, though. Do you just let anyone in?\"",
                "\"Th-thank you. ...Do you let everyone in? Or, um. Just...\" She doesn't finish.",
                "\"Do you let everyone in, or am I special?\"",
                "\"So this is where you live. Do you let just anyone in? I won't tell. I'll tell a few people.\"",
                "\"Thank you. You're very kind. Do you always open the door to whoever knocks?\"",
                "\"Thanks! You saved me. Do you let everyone in, though? Bit risky, these days.\"");
        Talk.say(p, who.firstName(), in + asks,
                Talk.option("Only you.", q -> onlyYou(q, s, who)),
                Talk.option(wet ? "Anyone would, on a night like this." : "Anyone would.", q -> anyone(q, s, who)));
    }

    private static void onlyYou(ServerPlayerEntity p, RunState s, Student who) {
        like(s, who, 1);
        String reply = voice(who, "\"Stoppp.\" She hides her face in the towel you gave her, but she's grinning. She stays till it eases off, and talks the whole time.",
                "She goes red to the ears and doesn't say anything for a long time. When she goes, she says thank you three times.",
                "\"Don't be weird.\" But she doesn't leave until it's eased off, and she says goodnight at the door.",
                "\"Oh, you're smooth. I'm telling everyone.\" She doesn't, as far as you ever find out.",
                "\"That's... very kind of you to say.\" At the door she bows a little lower than she needs to.",
                "\"Ha! Smooth.\" She punches your arm, not hard, and stays till it's dry enough to run home.");
        if (!isHer(s, who)) {
            done(p, who.firstName(), reply);
            return;
        }
        s.longed(1);
        Shadow.saw(s, "She came to your door to see if you'd let her in, and you told her she was the only one you would. She believed you.");
        right(p, who, reply + (shows(s) ? " She never once asks where the towels are, or the bathroom, or the light." : ""));
    }

    private static void anyone(ServerPlayerEntity p, RunState s, Student who) {
        String reply = voice(who, "\"Aw. Well, I'm glad it was me.\"",
                "\"Oh. Right. Of course.\" She sits on the very edge of a chair until it eases off.",
                "\"Then you're an idiot. Lock it after me.\"",
                "\"Mm. Not everyone, I hope.\"",
                "\"Do be careful. Not everyone who knocks is a friend, these days.\"",
                "\"Fair. I wouldn't leave a dog out either.\"");
        if (!isHer(s, who)) {
            done(p, who.firstName(), reply + gossip(s, who));
            return;
        }
        wrong(p, s, who,
                "She smiles. \"Anyone,\" she says, like she's trying the word out. She doesn't say much after that. When she goes, she takes the towel you lent her, and doesn't bring it back.",
                "\"Anyone,\" she says. She turns round and locks your front door from the inside, and puts the key in her pocket. \"Then it might as well be me.\"");
    }

    // ------------------------------------------------------- through the door

    private static void throughTheDoor(ServerPlayerEntity p, RunState s, Student who) {
        String asks = voice(who, "\"...Hello? You're not going to open it? It's me!\"",
                "A long pause. \"...You're not going to open it, are you. That's okay. I understand.\"",
                "\"You're really going to talk to me through a door.\"",
                "\"Oh, through the door. Very mysterious. Something going on in there?\"",
                "\"Of course. I understand. You needn't open it.\"",
                "\"Seriously? Through the door? Come on.\"");
        speak(calling.get(p.getUuid()));
        Talk.say(p, who.firstName() + ", through the door", asks,
                Talk.option("You can't be too careful, these days.", q -> careful(q, s, who)),
                Talk.option("I was asleep. Sorry.", q -> asleep(q, s, who)));
    }

    private static void careful(ServerPlayerEntity p, RunState s, Student who) {
        String reply = voice(who, "\"Ugh. True. My mum's put three locks on ours.\" She goes.",
                "\"No. You can't.\" You hear her go, quickly.",
                "\"Good. Most people round here are stupid about it.\" Her footsteps go.",
                "\"True. Did you hear someone's door got forced, over the river? Nobody's saying whose.\" She goes, still talking.",
                "\"Quite right. Lock it properly. Goodnight.\"",
                "\"Yeah, okay, fair. Night!\" She's off at a run.");
        if (!isHer(s, who)) {
            done(p, who.firstName() + ", through the door", reply);
            return;
        }
        s.longed(1);
        Shadow.saw(s, "She came to your door to see if you'd open it to anyone. You didn't. She was so proud of you.");
        right(p, who, reply + (shows(s) ? " And then, so close to the wood you'd think her lips were on it: \"Good. Don't open it for anyone. Not even if it sounds like me.\"" : ""));
    }

    private static void asleep(ServerPlayerEntity p, RunState s, Student who) {
        String reply = voice(who, "\"Your light's on, though.\" A pause. \"Okay. Night, I guess.\"",
                "\"Oh. I'm sorry. I'm sorry I woke you.\" She goes. You don't think she believed you.",
                "\"You were not.\" Her footsteps go, quickly.",
                "\"Asleep. Sure. With the light on. I'll remember that.\"",
                "\"I'm so sorry to have disturbed you.\" She says it very politely. She knows.",
                "\"Your light's on, liar.\" She laughs, but not much, and goes.");
        if (!isHer(s, who)) {
            like(s, who, -1);
            done(p, who.firstName() + ", through the door", reply);
            return;
        }
        wrong(p, s, who,
                "\"You weren't asleep.\" Quite gently. \"You were sitting on the end of your bed. You've been sitting there for an hour.\" Then her footsteps, going, and the gate, and nothing.",
                "\"You weren't asleep.\" The handle turns. You locked that. It opens anyway, and she steps in and shuts it behind her. \"You don't have to lie to me. I'm going to make it so you never have to again.\"");
    }

    // ------------------------------------------------------------- send home

    private static void sendHome(ServerPlayerEntity p, RunState s, Student who, boolean wet) {
        String reply = voice(who, wet ? "\"Oh. Okay! Okay. Sorry.\" Her voice goes up at the end. You hear her splash off into the rain." : "\"Oh. Okay! Okay. Sorry.\" Her voice goes up at the end.",
                "\"S-sorry. Sorry.\" You hear her go. She doesn't run.",
                "\"Fine.\" That's all.",
                "\"Wow. Okay. Noted.\" You'll be hearing about this at school.",
                "\"Of course. I'm sorry to have bothered you.\" She says goodnight to the door.",
                "\"Harsh! Okay, okay.\" She's off at a jog.");
        if (!isHer(s, who)) {
            like(s, who, -1);
            done(p, "At the front door", reply);
            return;
        }
        Visit v = calling.get(p.getUuid());
        if (v != null) v.lingers = true;
        wrong(p, s, who,
                "A long quiet. Then, right up against the door: \"Okay. I'll go home. You'll come round. Everyone comes round in the end.\" You don't hear her leave." + (wet ? " In the morning there are footprints on the step, facing the door." : ""),
                "\"No,\" she says, quite kindly, and the door opens. You locked it. You know you locked it.");
    }

    // ----------------------------------------------------------- stay quiet

    private static void stayQuiet(ServerPlayerEntity p, RunState s, Student who) {
        Visit v = calling.get(p.getUuid());
        if (v != null && v.e != null && Visitors.holds(v.e)) {
            // She waits. Knocks again, softly. Says your name. Then she makes up her mind.
            StudentEntity e = v.e;
            RunManager.later(70, () -> {
                if (calling.get(p.getUuid()) == v) e.setDoing(StudentEntity.KNOCKING_SOFT);
            });
            int knocked = 70 + StudentEntity.knockTicks(StudentEntity.KNOCKING_SOFT);
            RunManager.later(knocked + 40, () -> {
                if (calling.get(p.getUuid()) != v) return;
                speak(v);
                RunManager.announce(p, "", "From outside, not loudly: \"" + p.getGameProfile().getName() + "?\"", 0);
            });
            RunManager.later(knocked + 160, () -> {
                if (calling.get(p.getUuid()) == v) quietAfter(p, s, who, v);
            });
            return;
        }
        quietAfter(p, s, who, v);
    }

    private static void quietAfter(ServerPlayerEntity p, RunState s, Student who, Visit v) {
        if (!isHer(s, who)) {
            done(p, "At the front door", "She knocks again. Waits. Says your name, once, not loudly. After a while you hear her go.");
            return;
        }
        if (v != null) v.lingers = true;
        wrong(p, s, who,
                "The knocking stops. Nobody goes. Under the door you can see the shadow of two feet, not moving, for a very long time. Then, through the letterbox, softly: \"I know you're in. It's alright. I'm good at waiting.\"",
                "The knocking stops. Then a key in the lock. Your key: you'd know the sound anywhere. The door opens, and the hall light goes off.");
    }

    // --------------------------------------------------------------- endings

    static void like(RunState s, Student who, int change) {
        s.fondness[who.id()] = Math.max(-5, Math.min(5, s.fondness[who.id()] + change));
        s.markDirty();
    }

    /** What she tells you while she dries off: something about somebody else. Gossips always do; the rest, now and then. */
    private static String gossip(RunState s, Student who) {
        if (who.personality() != Personality.GOSSIP && RANDOM.nextBoolean()) return "";
        List<Integer> others = new ArrayList<>();
        for (int g = 0; g < Roster.girlsFor(Math.max(1, s.party.size())); g++) {
            if (g != who.id() && Roster.get(g).female() && !s.dead.contains(g) && !s.caught.contains(g)) others.add(g);
        }
        if (others.isEmpty()) return "";
        String heard = Gossip.fragment(s, others.get(RANDOM.nextInt(others.size())), RANDOM);
        // Only something odd goes in the bag: who's in which club, you'll have to remember.
        if (!Gossip.isFact(s, heard)) {
            s.notes.add(who.firstName() + ", sheltering at yours: \"" + heard + "\"");
            s.markDirty();
        }
        return "\n\nBefore she goes, she leans in: \"" + heard + "\"";
    }

    private static void done(ServerPlayerEntity p, String name, String line) {
        Talk.say(p, name, line, Talk.leave("..."));
        gone(p);
    }

    private static void right(ServerPlayerEntity p, Student who, String line) {
        Kokuhaku.LOG.info("The right answer at the door");
        done(p, who.firstName(), line);
    }

    /**
     * The wrong answer, to her. She doesn't like it, and you'll hear about it. One
     * time in five she comes in anyway, and it's the hall, the dark, and her room.
     */
    static void wrong(ServerPlayerEntity p, RunState s, Student who, String leaves, String takes) {
        s.longed(-1);
        if (RANDOM.nextInt(TAKEN_ONE_IN) != 0 && !"1".equals(System.getenv("KOKUHAKU_KNOCK_TAKE"))) {
            Kokuhaku.LOG.info("The wrong answer at the door; she lets it go");
            Shadow.saw(s, "She came to your door to see what you'd say, and you said the wrong thing. That time, she let it go.");
            done(p, "At the front door", leaves);
            return;
        }
        Kokuhaku.LOG.info("The wrong answer at the door: {} is taken", p.getGameProfile().getName());
        Shadow.saw(s, "She came to your door to see what you'd say, and you said the wrong thing. So she came in.");
        Talk.say(p, "At the front door", takes, Talk.option("...", q -> {
            Visit v = calling.remove(q.getUuid());
            if (v != null && v.e != null && Visitors.holds(v.e)) Visitors.release(v.e);
            Overnight.takenFromInside(q);
            if (s.status != RunState.Status.PLAYING || RunManager.scenePlaying()) {
                RunManager.setBusy(q, false);
                return;
            }
            RunManager.carriedOff(q, s);
        }));
    }

    /** She's gone, one way or the other, and the house is yours again. */
    private static void gone(ServerPlayerEntity p) {
        gone(p, true);
    }

    private static void gone(ServerPlayerEntity p, boolean sequels) {
        Visit v = calling.remove(p.getUuid());
        RunManager.setBusy(p, false);
        RunManager.hush(p, 0);
        if (sequels && v != null && !Overnight.wrongAnswerInside(p)) afterwards(p, v);
        if (Overnight.wrongAnswerInside(p) || v == null || v.e == null) return;
        if (!v.lingers) {
            walkOff(v.e);
            return;
        }
        // Stood quite still on your step, facing the door, for a long time.
        StudentEntity e = v.e;
        e.setDoing(StudentEntity.NOTHING);
        e.setWalkTalking(false);
        RunManager.later(STANDS_THERE, () -> walkOff(e));
    }
}
