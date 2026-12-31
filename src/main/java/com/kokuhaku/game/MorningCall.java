package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.entity.StudentEntity;
import com.kokuhaku.game.Roster.Student;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Somebody's come to walk you in, and they're really out there: on your step, knocking, calling up at
 * your window, looking at the time, folding their arms and tapping a foot. Come down and out of the
 * door and they turn round, say hello and fall in beside you, and off you go from right there. Take too
 * long and they give up and go without you.
 */
final class MorningCall {
    /** How far out from the door they stand, and how far to one side a second one waits. */
    private static final double ON_THE_STEP = 1.15, BESIDE = 1.3, BEHIND = 0.5;
    /** How close you have to come, on the outside of the door, for them to see you. */
    private static final double MEETS_YOU = 2.9;
    /** You've gone off some other way entirely. */
    private static final double GONE_ELSEWHERE = 48;
    /** Ticks to come round to you before saying hello, and the most it waits for that. */
    private static final int TURNS_FOR = 14;
    /** How far down the street they go before the rest of the day takes over. */
    private static final double WALKS_OFF = 34;
    /** How many rounds of knocking and waiting before they give up, whatever the time. */
    private static final int ROUNDS = 3;

    /** One thing they do on the step, and how long it lasts. A knock lasts as long as the knock takes. */
    private enum Beat { KNOCK, CALL, WATCH, WAIT, IMPATIENT, HARD_KNOCK, SHOUT }

    private static final Beat[] FIRST = {Beat.WAIT, Beat.KNOCK, Beat.CALL};
    private static final Beat[] AGAIN = {Beat.WATCH, Beat.WAIT, Beat.IMPATIENT, Beat.HARD_KNOCK, Beat.SHOUT, Beat.WAIT};

    private static final class Call {
        ServerPlayerEntity player;
        StudentEntity caller, other;
        BlockPos door;
        Vec3d step, hall;
        int day, wait, beat, round, turning = -1;
        boolean opened, guest;
        /** Their "Are you coming or not?", while it's up: it goes when they do. */
        Talk.Option asked;
    }

    private static final Map<UUID, Call> calls = new HashMap<>();

    private MorningCall() {
    }

    static void clear() {
        for (Call c : new ArrayList<>(calls.values())) letGo(c);
        calls.clear();
    }

    static boolean active(ServerPlayerEntity p) {
        return calls.containsKey(p.getUuid());
    }

    /** They come up the path while you're still upstairs, and the knocking starts. False if there's nobody to come. */
    static boolean begin(ServerPlayerEntity p, RunState s, BlockPos door) {
        List<StudentEntity> people = System.getenv("KOKUHAKU_NOCALLER") != null ? List.of() : WalkScene.whoWalks(p, s);
        if (people.isEmpty() || door == null || s.minute >= RunManager.GIVE_UP_WAITING) return false;
        Call was = calls.get(p.getUuid());
        if (was != null) end(was, false);
        Call c = new Call();
        c.player = p;
        c.day = s.day;
        c.door = door;
        c.caller = people.get(0);
        c.other = people.size() > 1 ? people.get(1) : null;
        if (!placeOnStep(c)) return false;
        c.wait = 10;
        calls.put(p.getUuid(), c);
        Kokuhaku.LOG.info("{} is at {}'s front door", Roster.get(c.caller.getSkin()).firstName(), p.getGameProfile().getName());
        return true;
    }

    /** She stayed the night, and she's already gone down and out to wait for you on the step. */
    static boolean waitingOutside(ServerPlayerEntity p, RunState s, StudentEntity guest, BlockPos door) {
        if (door == null) return false;
        Call c = new Call();
        c.player = p;
        c.day = s.day;
        c.door = door;
        c.caller = guest;
        c.guest = true;
        ServerWorld world = p.getServerWorld();
        c.step = Visitors.step(world, door, ON_THE_STEP);
        c.hall = Visitors.hall(world, door);
        c.beat = FIRST.length;
        c.wait = 40;
        calls.put(p.getUuid(), c);
        return true;
    }

    private static boolean placeOnStep(Call c) {
        ServerWorld world = c.player.getServerWorld();
        c.step = Visitors.step(world, c.door, ON_THE_STEP);
        c.hall = Visitors.hall(world, c.door);
        Vec3d door = Vec3d.ofBottomCenter(c.door);
        // Somewhere you'd have seen them appear: no.
        if (Visitors.seenBy(c.player, c.step)) return false;
        Visitors.hold(c.caller);
        Visitors.put(c.caller, c.step, yaw(c.step, door));
        if (c.other != null) {
            Vec3d out = c.step.subtract(door).multiply(1, 0, 1).normalize();
            Vec3d side = new Vec3d(-out.z, 0, out.x);
            Vec3d at = c.step.add(side.multiply(BESIDE)).add(out.multiply(BEHIND));
            Double ground = WalkRoute.ground(world, at.x, at.z, at.y + 0.5, null);
            if (ground != null && WalkRoute.fits(world, at.x, ground, at.z)) {
                Visitors.hold(c.other);
                Visitors.put(c.other, new Vec3d(at.x, ground, at.z), yaw(at, door) + 25f);
            } else {
                c.other = null;
            }
        }
        return true;
    }

    private static float yaw(Vec3d from, Vec3d to) {
        return (float) (Math.toDegrees(Math.atan2(to.z - from.z, to.x - from.x)) - 90);
    }

    static void tick(RunState s) {
        for (Call c : new ArrayList<>(calls.values())) {
            ServerPlayerEntity p = c.player;
            // A morning that's somehow become another day (a skip, a jump in testing) has nobody left on the step.
            if (p.isRemoved() || c.caller.isRemoved() || s.status != RunState.Status.PLAYING || Ward.isAdmitted(p) || s.day != c.day) {
                end(c, false);
                continue;
            }
            if (c.turning >= 0) {
                if (++c.turning >= TURNS_FOR) setOff(c, s);
                continue;
            }
            if (Visitors.walking(c.caller)) continue;
            if (outToThem(c)) {
                meet(c);
                continue;
            }
            if (p.getPos().squaredDistanceTo(c.step) > GONE_ELSEWHERE * GONE_ELSEWHERE) {
                // Out some other way: whoever came is long gone by the time you'd think of them.
                Kokuhaku.LOG.info("Morning call: {} went off another way", p.getGameProfile().getName());
                end(c, false);
                continue;
            }
            if (--c.wait > 0) continue;
            if (s.minute >= RunManager.GIVE_UP_WAITING || c.round >= ROUNDS) {
                giveUp(c, s);
                continue;
            }
            beat(c);
        }
    }

    /** You're out of the door, on their side of it, and close enough to see. */
    private static boolean outToThem(Call c) {
        Vec3d at = c.player.getPos();
        return !Talk.waiting(c.player) && at.squaredDistanceTo(c.step) < MEETS_YOU * MEETS_YOU && at.squaredDistanceTo(c.step) < at.squaredDistanceTo(c.hall)
                && Math.abs(at.y - c.step.y) < 1.5;
    }

    private static void beat(Call c) {
        Beat[] order = c.beat < FIRST.length ? FIRST : AGAIN;
        int at = c.beat < FIRST.length ? c.beat : (c.beat - FIRST.length) % AGAIN.length;
        Beat beat = order[at];
        c.beat++;
        if (c.beat > FIRST.length && (c.beat - FIRST.length) % AGAIN.length == 0) c.round++;
        StudentEntity e = c.caller;
        Student who = Roster.get(e.getSkin());
        Visitors.lookAt(e, Vec3d.ofCenter(c.door).add(0, 0.5, 0));
        switch (beat) {
            case KNOCK -> {
                e.setDoing(StudentEntity.KNOCKING);
                c.wait = StudentEntity.knockTicks(StudentEntity.KNOCKING) + 8;
            }
            case HARD_KNOCK -> {
                e.setDoing(StudentEntity.KNOCKING_HARD);
                c.wait = StudentEntity.knockTicks(StudentEntity.KNOCKING_HARD) + 6;
            }
            case CALL -> {
                // Up at your window.
                e.setDoing(StudentEntity.NOTHING);
                Visitors.lookAt(e, Vec3d.ofCenter(c.door).add(0, 6, 0));
                speak(e, 50);
                c.asked = Talk.leave("Coming!");
                Talk.say(c.player, "From the front door", "\"" + c.player.getGameProfile().getName() + "! Are you coming or not? I'm at the front door. We're going to be late!\"", e.getId(), c.asked);
                c.wait = 90;
            }
            case SHOUT -> {
                e.setDoing(StudentEntity.NOTHING);
                Visitors.lookAt(e, Vec3d.ofCenter(c.door).add(0, 6, 0));
                speak(e, 40);
                RunManager.announce(c.player, "", "From outside: " + shout(who), 0);
                c.wait = 70;
            }
            case WATCH -> {
                e.setDoing(StudentEntity.WATCH);
                c.wait = 70;
            }
            case IMPATIENT -> {
                e.setDoing(StudentEntity.IMPATIENT);
                Visitors.lookAt(e, (Vec3d) null);
                c.wait = 150;
            }
            case WAIT -> {
                e.setDoing(StudentEntity.NOTHING);
                c.wait = 60;
            }
        }
        if (c.other != null && beat == Beat.IMPATIENT) c.other.setDoing(StudentEntity.WATCH);
        else if (c.other != null && beat == Beat.WAIT) c.other.setDoing(StudentEntity.NOTHING);
    }

    /** Talking, with their hands, for a moment. */
    private static void speak(StudentEntity e, int ticks) {
        e.setWalkTalking(true);
        RunManager.later(ticks, () -> {
            if (Visitors.holds(e)) e.setWalkTalking(false);
        });
    }

    /** There you are. They turn round to you, and the knocking's forgotten. */
    private static void meet(Call c) {
        c.turning = 0;
        for (StudentEntity e : new StudentEntity[]{c.caller, c.other}) {
            if (e == null) continue;
            e.setDoing(StudentEntity.NOTHING);
            Visitors.face(e, c.player.getPos());
            Visitors.lookAt(e, c.player);
        }
        RunManager.answeredDoor(c.player);
    }

    private static void setOff(Call c, RunState s) {
        calls.remove(c.player.getUuid());
        Student who = Roster.get(c.caller.getSkin());
        List<StudentEntity> people = new ArrayList<>();
        people.add(c.caller);
        if (c.other != null) people.add(c.other);
        for (StudentEntity e : people) Visitors.handOver(e);
        String hello = c.guest ? guestHello(who) : c.round == 0 && c.beat <= FIRST.length + 1 ? quickHello(who) : hello(who);
        Kokuhaku.LOG.info("Morning call: setting off with {} after {} rounds", who.firstName(), c.round);
        if (!WalkScene.fromDoor(c.player, s, RunManager.town(), people, hello)) {
            // Back on their feet and under their own steam: not left floating through walls where they stood.
            for (StudentEntity e : people) Visitors.release(e);
            Kokuhaku.LOG.info("Morning call: no way to school from the door");
        }
    }

    /** They've had enough, and off they go. */
    private static void giveUp(Call c, RunState s) {
        Student who = Roster.get(c.caller.getSkin());
        Kokuhaku.LOG.info("Morning call: {} gives up waiting", who.firstName());
        speak(c.caller, 40);
        RunManager.announce(c.player, "", "From outside: " + (c.guest ? guestGoes(who) : goes(who)), 0);
        RunManager.answeredDoor(c.player);
        end(c, true);
    }

    /** Off down the street, or simply back to their day if there's nobody to see. */
    private static void end(Call c, boolean walkOff) {
        calls.remove(c.player.getUuid());
        // Whoever was calling up has gone: so has the question, if it's still up unanswered.
        if (!RunManager.inScene(c.player)) Talk.closeIf(c.player, c.asked);
        for (StudentEntity e : new StudentEntity[]{c.caller, c.other}) {
            if (e == null || !Visitors.holds(e)) continue;
            if (!walkOff) {
                Visitors.release(e);
                continue;
            }
            List<Vec3d> way = WalkRoute.routeFor(e, RunManager.town(), RunManager.town().foyer);
            List<Vec3d> along = new ArrayList<>();
            double walked = 0;
            Vec3d last = e.getPos();
            for (Vec3d v : way) {
                along.add(v);
                walked += v.distanceTo(last);
                last = v;
                if (walked > WALKS_OFF) break;
            }
            if (along.isEmpty()) Visitors.release(e);
            else Visitors.walk(e, along, Visitors.AWAY, () -> Visitors.release(e));
        }
    }

    private static void letGo(Call c) {
        for (StudentEntity e : new StudentEntity[]{c.caller, c.other}) if (e != null && Visitors.holds(e)) Visitors.release(e);
    }

    private static String quickHello(Student who) {
        return switch (who.personality()) {
            case CHEERFUL -> "Oh! That was quick! Morning! Come on, come on.";
            case SHY -> "Oh. G-good morning. You came down really fast...";
            case COLD -> "Huh. You're actually ready. Walk.";
            case GOSSIP -> "There you are. Okay, walk and listen, because you will not believe this.";
            case POLITE -> "Good morning. I hope I didn't wake anyone. Shall we?";
            case SPORTY -> "Nice, you're quick! Let's go, I'll race you to the corner. Kidding. Mostly.";
        };
    }

    private static String hello(Student who) {
        return switch (who.personality()) {
            case CHEERFUL -> "Finally! Good morning, sleepyhead! I was about to climb in your window.";
            case SHY -> "Ah, there you are. Sorry for knocking so much. I just... didn't want to go on my own.";
            case COLD -> "About time. I nearly went without you. Walk faster than you get dressed.";
            case GOSSIP -> "Finally! Half the street heard me shouting, by the way. Walk and listen.";
            case POLITE -> "Good morning. I'm sorry for shouting like that. Shall we hurry a little?";
            case SPORTY -> "There they are! Come on, we'll jog the last bit if we have to.";
        };
    }

    private static String guestHello(Student who) {
        return switch (who.personality()) {
            case CHEERFUL -> "Morning! Your shower's tiny, by the way. Okay, school!";
            case SHY -> "Good morning. Um. Thank you again. For last night.";
            case COLD -> "Don't tell anyone I stayed. Walk.";
            case GOSSIP -> "Morning! Nobody saw me come out. I think. Probably.";
            case POLITE -> "Good morning. I folded everything away. Shall we?";
            case SPORTY -> "Morning! Best sleep I've had all week. Let's go!";
        };
    }

    private static String shout(Student who) {
        return switch (who.personality()) {
            case CHEERFUL -> "\"Hellooooo? Don't make me come up there!\"";
            case SHY -> "\"...Um. Are you still in there?\"";
            case COLD -> "\"I'm counting to ten.\"";
            case GOSSIP -> "\"I can hear you moving about! I'll tell everyone you overslept!\"";
            case POLITE -> "\"Excuse me! We really will be late!\"";
            case SPORTY -> "\"Come ON! Move it!\"";
        };
    }

    private static String goes(Student who) {
        return switch (who.personality()) {
            case CHEERFUL -> "\"Okay! I'm going! See you there, I hope!\"";
            case SHY -> "\"...I'll go on ahead. Sorry.\"";
            case COLD -> "\"Forget it.\"";
            case GOSSIP -> "\"Fine! I'm telling everyone you stood me up!\"";
            case POLITE -> "\"I'm terribly sorry, I have to go on ahead!\"";
            case SPORTY -> "\"I'm off! Run if you want to make it!\"";
        };
    }

    private static String guestGoes(Student who) {
        return "\"I'm going on ahead! Don't be late!\"";
    }
}
