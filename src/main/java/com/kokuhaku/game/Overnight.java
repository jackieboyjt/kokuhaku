package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.block.FutonBlock;
import com.kokuhaku.block.ModBlocks;
import com.kokuhaku.entity.StudentEntity;
import com.kokuhaku.game.Roster.Personality;
import com.kokuhaku.game.Roster.Student;
import com.kokuhaku.world.town.Town;
import net.minecraft.block.BedBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.enums.BedPart;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * She's in. She takes her shoes off, comes through and sits down on your sofa, and when you sit down
 * beside her you talk: about your house, about the storm and what's been happening, about her. Then it's
 * late, and either she goes, under your umbrella, or she stays. With a spare bed she has that. Otherwise
 * she has yours and you have the futon, laid out beside it, or the sofa if there's no floor for one. In
 * the morning she's up before you, and waiting on the step.
 */
final class Overnight {
    /** How close to your end of the sofa, and for how long, before you sit; how close for talking stood up. */
    private static final double SITS_YOU_WITHIN = 1.4, TALKS_WITHIN = 3.2;
    /** Gone off and left her sat there: this far, for this long, and she sees herself out. */
    private static final double LEFT_HER = 24;
    private static final int SITS_YOU_AFTER = 14, LEFT_HER_FOR = 20 * 40, WAITS_FOR_YOU = 20 * 150, NOBODY_ANSWERS = 20 * 30;
    /** Ticks between one thing said and the next, a breath in a doorway, sat on the edge of a bed before lying down, and lying down. */
    private static final int BEAT_GAP = 16, IN_THE_HALL = 24, ON_THE_EDGE = 30, LIES_DOWN = 36;
    /** The top of a bed, a futon and a sofa seat, and how far below each the client puts a bed's top for you. */
    private static final double BED_TOP = 0.5625, FUTON_TOP = 0.1875, SEAT_TOP = 0.5;
    /** On a morning with no school, how long after you're up she goes home, and how far she walks before the day has her. */
    private static final int LIE_IN = 160, LIE_IN_SCHOOL = 20 * 60;
    private static final double WALKS_OFF = 30;
    private static final Random RANDOM = new Random();

    private enum Phase { COMING_IN, SAT, TALKING, LEAVING, TO_BED, IN_BED, UP }

    /** Where the night goes for whoever's not in your bed. */
    private enum Bedding { SECOND_BED, FUTON, SOFA }

    /** Where you sleep tonight instead of your own bed: its two ends, and where you stand beside it. */
    record Sleeper(Vec3d head, Vec3d foot, Vec3d stand, Vec3d centre) {
    }

    private static final class Guest {
        ServerPlayerEntity player;
        StudentEntity e;
        Student who;
        BlockPos door;
        Visitors.House house;
        Visitors.Seat hers, yours;
        Visitors.Bed yourBed, herBed, futon;
        Visitors.Seat[] sofa;
        Bedding bedding;
        Phase phase = Phase.COMING_IN;
        boolean wet;
        int near, away, waited, quiet, night;
    }

    private static final Map<UUID, Guest> guests = new HashMap<>();
    /** Futons left out after the morning, and whose: put away once nobody's looking. */
    private record Laid(ServerPlayerEntity player, BlockPos head, BlockPos foot) {
    }

    private static final List<Laid> laid = new ArrayList<>();

    private Overnight() {
    }

    /** Called as the game closes, while the world's still running (SceneCleanup), and again as the next one starts, by when it's empty. */
    static void clear() {
        try {
            for (Guest g : new ArrayList<>(guests.values())) {
                if (Visitors.holds(g.e)) Visitors.release(g.e);
                if (g.futon != null) laid.add(new Laid(g.player, g.futon.head(), g.futon.foot()));
            }
            guests.clear();
            for (Laid l : laid) putAway(l);
        } finally {
            guests.clear();
            laid.clear();
        }
    }

    static boolean active(ServerPlayerEntity p) {
        return guests.containsKey(p.getUuid());
    }

    /** She's lying down in her bed, or on her way to it. */
    static boolean inBed(ServerPlayerEntity p) {
        Guest g = guests.get(p.getUuid());
        return g != null && g.phase == Phase.IN_BED;
    }

    /** Developer testing only: sat down beside her the moment she's waiting for you. */
    static void devSit(ServerPlayerEntity p) {
        Guest g = guests.get(p.getUuid());
        if (g == null || g.phase != Phase.SAT) return;
        if (g.yours != null && !p.hasVehicle()) {
            // Walked over first, so the sitting down is the same as it would be.
            p.teleport(p.getServerWorld(), g.yours.front().x, g.yours.front().y, g.yours.front().z, g.yours.yaw() + 180f, 0f);
            sitYou(g);
        } else if (g.yours == null) {
            Vec3d by = g.e.getPos().add(Vec3d.fromPolar(0f, g.e.getYaw()).multiply(1.5));
            p.teleport(p.getServerWorld(), by.x, by.y, by.z, g.e.getYaw() + 180f, 0f);
        }
    }

    /**
     * Developer testing only: she's staying, and off to bed from the middle of your room, with the futon
     * out if that's how it falls. You stand at the foot of the bed to watch her lie down.
     */
    static void devBedtime(ServerPlayerEntity p, RunState s, int skin) {
        ServerWorld world = p.getServerWorld();
        Town.Home home = Radio.homeOf(p);
        BlockPos door = home == null ? null : RunManager.frontDoor(world, home);
        StudentEntity e = Visitors.find(p.server, skin);
        if (door == null || e == null) {
            Kokuhaku.LOG.info("Overnight test: no door or nobody to stay");
            return;
        }
        Guest g = new Guest();
        g.player = p;
        g.e = e;
        g.who = Roster.get(skin);
        g.door = door;
        g.house = Visitors.house(world, door, home);
        g.yourBed = new Visitors.Bed(home.bedHead(), home.bedFoot());
        g.night = s.day;
        guests.put(p.getUuid(), g);
        if (!plan(g)) {
            Kokuhaku.LOG.info("Overnight test: nowhere to sleep");
            guests.remove(p.getUuid());
            return;
        }
        if ("sofa".equals(System.getenv("KOKUHAKU_BEDDING"))) {
            g.bedding = null;
            g.futon = null;
            g.herBed = g.yourBed;
            for (Visitors.Seat a : g.house.seats()) for (Visitors.Seat b : g.house.seats()) {
                if (g.bedding == null && a != b && a.yaw() == b.yaw() && a.block().getY() == b.block().getY() && a.block().getManhattanDistance(b.block()) == 1 && kind(g, a).equals("sofa") && kind(g, b).equals("sofa")) {
                    g.bedding = Bedding.SOFA;
                    g.sofa = new Visitors.Seat[]{a, b};
                }
            }
            if (g.bedding == null) g.bedding = Bedding.SECOND_BED;
        }
        Kokuhaku.LOG.info("Overnight test: {} sleeps in {} to {}, you {}{}", g.who.firstName(), g.herBed.head().toShortString(), g.herBed.foot().toShortString(), g.bedding,
                g.futon == null ? "" : " at " + g.futon.head().toShortString());
        Visitors.hold(e);
        Vec3d mid = home.bedCenter();
        Visitors.Seat edge = edgeOf(world, g, g.herBed);
        Vec3d start = edge.front().add(edge.front().subtract(edge.hips()).multiply(1, 0, 1).normalize().multiply(1.5));
        Double ground = WalkRoute.ground(world, start.x, start.z, edge.front().y + 0.5, null);
        Visitors.put(e, ground == null ? edge.front() : new Vec3d(start.x, ground, start.z), edge.yaw() + 180f);
        if (g.bedding == Bedding.FUTON) layOut(g);
        // Across the room from the side she gets in, looking at the pillow.
        Vec3d pillow = Visitors.lyingAt(g.herBed, BED_TOP);
        Vec3d watch = edge.front();
        double best = Double.MAX_VALUE;
        for (BlockPos at : g.house.floor()) {
            Vec3d spot = Vec3d.ofBottomCenter(at);
            double far = spot.distanceTo(pillow);
            if (far < 1.8 || far > 4.5 || Math.abs(spot.y - pillow.y) > 1.2 || !world.getBlockState(at).isAir() || !world.getBlockState(at.up()).isAir()) continue;
            Vec3d eye = spot.add(0, 1.62, 0);
            if (world.raycast(new net.minecraft.world.RaycastContext(eye, pillow.add(0, 0.3, 0), net.minecraft.world.RaycastContext.ShapeType.VISUAL, net.minecraft.world.RaycastContext.FluidHandling.NONE, p)).getType() != net.minecraft.util.hit.HitResult.Type.MISS) continue;
            // Side on to the bed is best, a little towards the foot.
            Vec3d along = Vec3d.ofCenter(g.herBed.foot()).subtract(Vec3d.ofCenter(g.herBed.head())).normalize();
            double side = Math.abs(spot.subtract(pillow).normalize().dotProduct(along));
            double score = Math.abs(far - 2.6) + 2 * side;
            if (score < best) {
                best = score;
                watch = spot;
            }
        }
        Vec3d look = pillow.subtract(watch.add(0, 1.62, 0));
        float yaw = (float) Math.toDegrees(Math.atan2(look.z, look.x)) - 90f, pitch = (float) -Math.toDegrees(Math.atan2(look.y, look.horizontalLength()));
        p.teleport(world, watch.x, watch.y, watch.z, yaw, pitch);
        Kokuhaku.LOG.info("Overnight test: you watch from {}, she starts at {}, edge {}", watch, e.getPos(), edge.hips());
        RunManager.later(40, () -> toBed(g));
    }

    /** Whether she's at somebody's tonight: nothing happens to her while she's under your roof. */
    static boolean stayingOver(int skin) {
        return guests.values().stream().anyMatch(g -> g.who.id() == skin);
    }

    // ------------------------------------------------------------- coming in

    /** You've let her in. In she comes, out of the rain, and through to sit down. */
    static void comeIn(ServerPlayerEntity p, RunState s, StudentEntity e, BlockPos door, boolean wet, String in) {
        ServerWorld world = p.getServerWorld();
        Guest g = new Guest();
        g.player = p;
        g.e = e;
        g.who = Roster.get(e.getSkin());
        g.door = door;
        g.wet = wet;
        Town.Home home = Radio.homeOf(p);
        g.house = Visitors.house(world, door, home);
        g.yourBed = home == null ? null : new Visitors.Bed(home.bedHead(), home.bedFoot());
        Visitors.Seat[] two = Visitors.twoSeats(world, g.house, g.yourBed);
        if (two != null) {
            g.hers = two[0];
            g.yours = two[1];
        }
        guests.put(p.getUuid(), g);
        Kokuhaku.LOG.info("{} comes in: {} seats, {} beds in the house, sitting {}", g.who.firstName(), g.house.seats().size(), g.house.beds().size(),
                g.hers == null ? "nowhere" : g.hers.block().toShortString());
        e.setDoing(StudentEntity.NOTHING);
        Vec3d hall = Visitors.hall(world, door);
        Visitors.lookAt(e, (Vec3d) null);
        Visitors.walk(e, List.of(hall), Visitors.INDOORS, () -> {
            RunManager.announce(p, "", in, 0);
            // A look round the hall, dripping, before she goes any further.
            Visitors.lookAt(e, hall.add(hall.subtract(Vec3d.ofBottomCenter(door)).multiply(3)).add(0, 1.4, 0));
            RunManager.later(IN_THE_HALL, () -> {
                if (guests.get(p.getUuid()) != g) return;
                if (g.hers == null) {
                    g.phase = Phase.SAT;
                    Visitors.lookAt(e, p);
                    return;
                }
                Visitors.walkIndoors(e, g.house, g.hers.front(), Visitors.INDOORS, () -> sitDown(g));
            });
        });
    }

    private static void sitDown(Guest g) {
        if (guests.get(g.player.getUuid()) != g) return;
        Visitors.sit(g.e, g.hers);
        g.e.setDoing(StudentEntity.SOFA);
        Visitors.lookAt(g.e, g.player);
        g.phase = Phase.SAT;
        RunManager.announce(g.player, "", g.who.firstName() + switch (kind(g, g.hers)) {
            case "sofa" -> " sits down on the sofa, and pats the cushion next to her.";
            case "bed" -> " perches on the edge of your bed, and pats the space next to her.";
            default -> " takes a chair, and nods at the one next to it.";
        }, 0);
    }

    /** A length of sofa, an armchair, or the edge of a bed. */
    private static String kind(Guest g, Visitors.Seat seat) {
        BlockState state = g.player.getServerWorld().getBlockState(seat.block());
        if (state.getBlock() instanceof BedBlock) return "bed";
        return state.isOf(Blocks.CHIPPED_ANVIL) || state.isOf(Blocks.DAMAGED_ANVIL) ? "sofa" : "chair";
    }

    /** Sits you down in your place beside her: the camera eases you down into it. */
    private static void sitYou(Guest g) {
        if (g.yours == null || g.player.hasVehicle()) return;
        Seats.sitAt(g.player, g.yours.block(), g.yours.hips(), g.yours.yaw());
    }

    // ------------------------------------------------------------------ tick

    static void tick(RunState s) {
        for (Guest g : new ArrayList<>(guests.values())) {
            ServerPlayerEntity p = g.player;
            if (p.isRemoved() || g.e.isRemoved() || s.status != RunState.Status.PLAYING || Ward.isAdmitted(p)) {
                end(g);
                continue;
            }
            switch (g.phase) {
                case SAT -> waitForYou(g, s);
                case TALKING -> {
                    // The answer box went away without an answer: she waits, then lets it go.
                    if (Talk.waiting(p)) g.quiet = 0;
                    else if (++g.quiet > NOBODY_ANSWERS) leave(g, true);
                }
                case IN_BED -> {
                    // A school day, she's waiting for you on the step; any other, she goes home. Either way not before you're up,
                    // and not held up by whatever you're reading.
                    boolean school = Schedule.isSchoolDay(s.day) && s.day <= Schedule.DAYS;
                    if (s.day != g.night && !RunManager.scenePlaying() && ++g.waited > (school ? LIE_IN_SCHOOL : LIE_IN)) goHome(g, s);
                }
                default -> {
                }
            }
        }
        laid.removeIf(l -> {
            ServerPlayerEntity p = l.player();
            Vec3d at = Vec3d.ofBottomCenter(l.head());
            if (!p.isRemoved() && !WalkScene.active(p) && p.getPos().squaredDistanceTo(at) < 20 * 20 && canSee(p, l)) return false;
            putAway(l);
            return true;
        });
    }

    /** Sat there waiting for you to come and sit with her. */
    private static void waitForYou(Guest g, RunState s) {
        ServerPlayerEntity p = g.player;
        double far = p.getPos().distanceTo(g.e.getPos());
        if (far > LEFT_HER) {
            if (++g.away > LEFT_HER_FOR) leave(g, false);
            return;
        }
        g.away = 0;
        if (++g.waited > WAITS_FOR_YOU && !Talk.waiting(p)) {
            leave(g, false);
            return;
        }
        if (Talk.waiting(p)) return;
        if (g.yours == null) {
            if (far < TALKS_WITHIN) talk(g, s);
            return;
        }
        if (p.hasVehicle()) {
            if (far < TALKS_WITHIN) talk(g, s);
            return;
        }
        boolean there = p.getPos().squaredDistanceTo(g.yours.front()) < SITS_YOU_WITHIN * SITS_YOU_WITHIN && Math.abs(p.getY() - g.yours.front().y) < 1;
        g.near = there ? g.near + 1 : 0;
        if (g.near >= SITS_YOU_AFTER) {
            sitYou(g);
            g.near = 0;
        }
    }

    /** Right-clicking about the house with her in it. True if that was something to do with her. */
    static boolean use(ServerPlayerEntity p, RunState s, BlockPos pos, BlockState state) {
        Guest g = guests.get(p.getUuid());
        if (g == null) return false;
        if (g.phase == Phase.SAT && Seats.isSeat(state) && g.yours != null && g.house.floor().stream().anyMatch(f -> f.getSquaredDistance(pos) <= 2)) {
            sitYou(g);
            return true;
        }
        if (g.phase != Phase.IN_BED && g.phase != Phase.TO_BED) return false;
        boolean futon = state.isOf(ModBlocks.FUTON);
        boolean sofa = g.bedding == Bedding.SOFA && g.sofa != null && (pos.equals(g.sofa[0].block()) || pos.equals(g.sofa[1].block()));
        if (futon || sofa) {
            if (s.status == RunState.Status.PLAYING) RunManager.goToBed(p, s);
            return true;
        }
        if (state.getBlock() instanceof BedBlock && g.herBed != null && (pos.equals(g.herBed.head()) || pos.equals(g.herBed.foot()))) {
            RunManager.announce(p, "", g.bedding == Bedding.SECOND_BED ? "That's hers tonight. Yours is the other one." : "She's in it. " + (g.bedding == Bedding.FUTON ? "The futon's yours tonight." : "The sofa's yours tonight."), 0);
            return true;
        }
        return false;
    }

    // ------------------------------------------------------------- the talk

    /** Talking, with her hands, for about as long as it takes to say. */
    private static void speak(Guest g, String line) {
        StudentEntity e = g.e;
        e.setWalkTalking(true);
        int ticks = Math.max(30, Math.min(160, line.length() * 3 / 4));
        RunManager.later(ticks, () -> {
            if (Visitors.holds(e)) e.setWalkTalking(false);
        });
    }

    private static void say(Guest g, String line, Talk.Option... options) {
        Visitors.lookAt(g.e, g.player);
        speak(g, line);
        Talk.say(g.player, g.who.firstName(), line, g.e.getId(), options);
    }

    /** What she says, then a moment, then the next thing. */
    private static void reply(Guest g, String line, Runnable next) {
        say(g, line, Talk.option("...", q -> RunManager.later(BEAT_GAP, () -> {
            if (guests.get(q.getUuid()) == g) next.run();
        })));
    }

    private static String voice(Student who, String cheerful, String shy, String cold, String gossip, String polite, String sporty) {
        return Knock.voice(who, cheerful, shy, cold, gossip, polite, sporty);
    }

    private static void talk(Guest g, RunState s) {
        g.phase = Phase.TALKING;
        Kokuhaku.LOG.info("Overnight: {} and {} sit and talk: she is at {} on {}, you at {} riding {}, at home {}", g.who.firstName(), g.player.getGameProfile().getName(), g.e.getPos(), g.hers, g.player.getPos(), g.player.hasVehicle(),
                RunManager.isHomeNow(g.player, RunManager.state(g.player.server)));
        Student who = g.who;
        String asks = voice(who, "\"Thank you thank you thank you. Okay, real question, though. Do you just let anyone in?\"",
                "\"Th-thank you. ...Do you let everyone in? Or, um. Just...\" She doesn't finish.",
                "\"Do you let everyone in, or am I special?\"",
                "\"So this is where you live. Do you let just anyone in? I won't tell. I'll tell a few people.\"",
                "\"Thank you. You're very kind. Do you always open the door to whoever knocks?\"",
                "\"Thanks! You saved me. Do you let everyone in, though? Bit risky, these days.\"");
        say(g, asks,
                Talk.option("Only you.", q -> onlyYou(g, s)),
                Talk.option(g.wet ? "Anyone would, on a night like this." : "Anyone would.", q -> anyone(g, s)));
    }

    private static void onlyYou(Guest g, RunState s) {
        Student who = g.who;
        Knock.like(s, who, 1);
        String line = voice(who, "\"Stoppp.\" She hides her face in the towel you gave her, but she's grinning.",
                "She goes red to the ears, and stares very hard at her knees.",
                "\"Don't be weird.\" But she doesn't move away from you, either.",
                "\"Oh, you're smooth. I'm telling everyone.\" She looks pleased about it, though.",
                "\"That's... very kind of you to say.\" She smooths her skirt, and doesn't look at you for a moment.",
                "\"Ha! Smooth.\" She punches your arm, not hard.");
        if (Knock.isHer(s, who)) {
            s.longed(1);
            Shadow.saw(s, "She came to your door to see if you'd let her in, and you told her she was the only one you would. She believed you.");
            if (Knock.shows(s)) line += " She never once asks where the towels are, or the bathroom, or the light.";
        }
        reply(g, line, () -> yourHouse(g, s));
    }

    private static void anyone(Guest g, RunState s) {
        Student who = g.who;
        if (Knock.isHer(s, who)) {
            Knock.wrong(g.player, s, who,
                    "She smiles. \"Anyone,\" she says, like she's trying the word out. She doesn't say much after that, and soon she gets up to go. She takes the towel you lent her, and doesn't bring it back.",
                    "\"Anyone,\" she says. She gets up, goes to your front door and locks it from the inside, and puts the key in her pocket. \"Then it might as well be me.\"");
            return;
        }
        String line = voice(who, "\"Aw. Well, I'm glad it was me.\"",
                "\"Oh. Right. Of course.\" She shifts to the very edge of her seat.",
                "\"Then you're an idiot. Lock it, at least.\"",
                "\"Mm. Not everyone, I hope.\"",
                "\"Do be careful. Not everyone who knocks is a friend, these days.\"",
                "\"Fair. I wouldn't leave a dog out either.\"");
        reply(g, line, () -> yourHouse(g, s));
    }

    /** The wrong answer, and she's let it go this time: she gets up and sees herself out. */
    static boolean wrongAnswerInside(ServerPlayerEntity p) {
        Guest g = guests.get(p.getUuid());
        if (g == null) return false;
        leave(g, false);
        return true;
    }

    /** She's going to be taken anyway: let her go, and the dark takes care of the rest. */
    static void takenFromInside(ServerPlayerEntity p) {
        Guest g = guests.remove(p.getUuid());
        if (g != null && Visitors.holds(g.e)) Visitors.release(g.e);
    }

    private static void yourHouse(Guest g, RunState s) {
        Student who = g.who;
        String seat = g.hers == null ? "chair" : kind(g, g.hers);
        String line = voice(who, "She looks all round the room. \"It's so quiet in here. Is it always this quiet? I'd go mad. I'd have the radio on all day.\"",
                "\"Your house is... nice. It smells nice. Sorry. Is that a weird thing to say?\"",
                "She looks round the room like she's marking it out of ten. \"It's cleaner than I thought it'd be.\"",
                "\"So this is where you live. I always wondered. Everyone wonders, you know. You never tell anyone anything.\"",
                "\"You keep it very nicely. My mother would approve, and she approves of nothing.\"",
                "She stretches her legs out and wriggles her toes in her " + (g.wet ? "wet " : "") + "socks. \"Comfy " + (seat.equals("bed") ? "bed" : seat) + ". I could sleep here. Kidding. Probably.\"");
        if (g.house.beds().size() > 1 && who.personality() != Personality.SPORTY) line += voice(who, " \"Two beds, though? Who else lives here?\"", "", " \"Why've you got two beds?\"", " \"Two beds. Interesting.\"", "", "");
        if (Knock.isHer(s, who) && Knock.shows(s)) line += " \"You moved the lamp,\" she says. \"It used to be on the other side.\"";
        say(g, line,
                Talk.option("It's alright, I suppose.", q -> reply(g, voice(who, "\"It's more than alright! I'm moving in.\" She doesn't mean it. Probably.",
                        "\"I like it,\" she says, quietly, like it matters that you know.",
                        "\"Mm.\"",
                        "\"Modest. That's a good look on you. I'll put it about.\"",
                        "\"You're too modest.\"",
                        "\"Alright? It's great. My brother's room smells like a gym bag.\""), () -> fears(g, s))),
                Talk.option("It's nicer with someone in it.", q -> {
                    Knock.like(s, who, 1);
                    if (Knock.isHer(s, who)) s.longed(1);
                    reply(g, voice(who, "She laughs and kicks her feet. \"Smooth! Okay, I'll stay a while, then.\"",
                            "\"Oh.\" She tucks her hair behind her ear, and then does it again, though it didn't need it.",
                            "She looks at you for a second too long. \"...Don't say things like that.\"",
                            "\"Ohh. Careful, I write these things down.\"",
                            "She covers her mouth when she laughs. \"You say the nicest things.\"",
                            "\"Aww. Softie.\" She bumps your shoulder with hers."), () -> fears(g, s));
                }));
    }

    private static void fears(Guest g, RunState s) {
        Student who = g.who;
        // The storm lines are about thunder: only with thunder going over. In plain rain she talks about the rest.
        boolean storm = Rain.storm(s);
        String line = storm
                ? voice(who, "Thunder goes over, and she grabs your arm, then pretends she didn't. \"I'm not scared of storms. I'm scared of the power going off. Which is different.\"",
                "When the thunder goes, she hugs her knees. \"Sorry. I've never liked it. At home I hide under the covers. Isn't that stupid?\"",
                "She watches the window. \"I hate this weather. You can't hear anyone coming.\"",
                "\"Do you know what they say about storms round here? Nobody goes out. So nobody sees anything.\"",
                "\"I'm sorry. I don't like storms. I didn't want to be out in it on my own. Not with everything that's happening.\"",
                "\"I got halfway home before it really came down. Thought I could outrun it.\" She grins. \"Couldn't.\"")
                : voice(who, "\"Can I tell you something? I don't really like walking home on my own any more. Since everything. Is that silly?\"",
                "\"Do you... lock your door? At night? I check mine three times.\"",
                "\"Everyone's acting like it's normal. Girls going missing. It isn't normal.\"",
                "\"Everyone's got a theory, you know. About the girls. Want to hear mine? Actually, no. Not tonight.\"",
                "\"My parents want me home before dark now. I said I was at the library.\"",
                "\"I run past the school at night. It's so dark there now. I've started going the long way.\"");
        int lost = -1;
        for (int d : s.dead) if (d != who.id()) lost = d;
        if (lost >= 0) line += " She's quiet for a bit. \"I keep thinking about " + Roster.get(lost).firstName() + ".\"";
        if (Knock.isHer(s, who) && Knock.shows(s)) line += storm ? " \"I don't mind storms, really,\" she says. \"Everybody stays in. Everybody's where they should be.\"" : " \"I'd never let anything happen to you,\" she says, as if that settles it.";
        say(g, line,
                Talk.option("You're safe here.", q -> {
                    if (who.personality() == Personality.SHY || who.personality() == Personality.POLITE) Knock.like(s, who, 1);
                    reply(g, voice(who, "\"I know.\" She smiles properly, for the first time since she came in.",
                            "\"...Yeah. I think I am.\" She lets her knees go.",
                            "\"Nowhere's safe.\" But she sits back, finally.",
                            "\"You'd say that to anyone.\" But she looks pleased.",
                            "\"Thank you. I believe you.\"",
                            "\"Ha. My hero.\" She means it more than it sounds."), () -> herself(g, s));
                }),
                Talk.option("Nobody's safe, these days.", q -> {
                    if (who.personality() == Personality.COLD || who.personality() == Personality.GOSSIP) Knock.like(s, who, 1);
                    reply(g, voice(who, "\"Wow. Thanks. Very comforting.\" She pulls her sleeves down over her hands.",
                            "She doesn't say anything. She just nods, and keeps nodding.",
                            "\"No. They're not.\" She looks at the door. \"At least you're not stupid about it.\"",
                            "\"See, that's what I keep saying, and nobody listens.\"",
                            "\"No. I suppose not.\"",
                            "\"Yeah.\" She cracks her knuckles. \"Let them try me.\""), () -> herself(g, s));
                }));
    }

    private static void herself(Guest g, RunState s) {
        Student who = g.who;
        String line = voice(who, "\"Okay, okay, serious question. If you could go anywhere after we graduate, where would you go?\"",
                "\"Can I ask you something? Do you... like it here? At school? I can never tell what you're thinking.\"",
                "\"Why did you really open the door?\"",
                "\"Okay. Do you want to hear something? You have to promise. Actually you don't, everyone knows already.\"",
                "\"May I ask something personal? Is there anyone you... Never mind. It's none of my business.\"",
                "\"Do you ever just want to run and run and not stop? Out of town. Just to see.\"");
        if (Knock.isHer(s, who) && Knock.shows(s)) line += " \"You don't have to tell me anything,\" she says. \"I already know. I know all of it.\"";
        say(g, line,
                Talk.option("You first.", q -> {
                    String told = voice(who, "\"Me? Somewhere loud. By the sea. And you can visit.\"",
                            "\"Me? There's... not much to tell. I like it better now than I did.\" She doesn't say what changed.",
                            "\"No. You first.\" She waits. You don't, and she very nearly smiles.",
                            "\"Fine, fine.\"",
                            "\"Me? I'm meant to be a doctor. That's what everyone says. I'd rather draw.\"",
                            "\"Me? I'd go and never look back. Except for, like, two people.\"");
                    reply(g, told + gossip(s, who), () -> late(g, s));
                }),
                Talk.option("(Change the subject.)", q -> reply(g, voice(who, "\"Okay, mystery person.\" ", "\"Oh. Sorry.\" ", "\"Fine.\" ", "\"Boring!\" ", "\"Of course. Forgive me.\" ", "\"Fair enough.\" ")
                        + "You talk about nothing much for a while: school, the teachers, " + (g.wet ? "the noise the rain makes on the roof." : "the noise your fridge makes."), () -> late(g, s))));
    }

    /** Something about somebody else, told close: gossips always, the rest now and then. */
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
            s.notes.add(who.firstName() + ", on your sofa: \"" + heard + "\"");
            s.markDirty();
        }
        return " Then she leans in close: \"" + heard + "\"";
    }

    /** It's late, and the question is whether she goes. */
    private static void late(Guest g, RunState s) {
        Student who = g.who;
        boolean wet = Rain.now(s);
        String line = wet
                ? voice(who, "\"Listen to it. It's worse. I'll drown before I get to the end of your street.\" She looks at you, hopefully.",
                "\"It's... still raining. I should go. I should, shouldn't I?\" She doesn't get up.",
                "\"It's not stopping.\" A pause. \"I'm not asking.\"",
                "\"Oh, it's biblical out there. Imagine if I stayed. Imagine what people would say.\" She seems to like the idea.",
                "\"I've taken up far too much of your evening. I really ought to go, rain or no rain.\"",
                "\"I could run it. Probably. It's only ten minutes. In a typhoon.\"")
                : voice(who, "\"Oh, look at the time! I should go. Should I go? I don't want to go.\"",
                "\"It's late. I should... I should probably go home.\"",
                "\"It's late.\" She doesn't move.",
                "\"Is it that late already? Ugh. My mum thinks I'm at a friend's. Technically true.\"",
                "\"Goodness, it's late. I'm sorry, I've kept you.\"",
                "\"Ah, it's late. Coach'll kill me if I miss the morning run.\"");
        String goes = wet ? "Lend her an umbrella." : "I'll see you out.";
        if (plan(g)) say(g, line, Talk.option("Stay the night.", q -> stay(g, s)), Talk.option(goes, q -> seeOut(g, s, wet)));
        else say(g, line + "\n\n(There's nowhere in the house for anyone else to sleep.)", Talk.option(goes, q -> seeOut(g, s, wet)));
    }

    private static void seeOut(Guest g, RunState s, boolean wet) {
        Student who = g.who;
        String line = voice(who, "\"Okay! Thank you for having me. Same time next storm?\"",
                "\"Thank you. Really. For letting me in.\"",
                "\"...Thanks. For tonight.\" She says it to the floor.",
                "\"This was fun. I'll tell you everything tomorrow. Well. Most things.\"",
                "\"Thank you for having me. I'll return it properly, I promise.\"",
                "\"Cheers! See you at school!\"");
        if (wet) {
            // Dry enough to want to stay that way: up goes your umbrella.
            g.e.setWet(false);
            line = voice(who, "\"You're a lifesaver! I'll bring it back. Probably.\" ", "\"I'll bring it back tomorrow. I promise.\" ", "\"...Fine. Thanks.\" ",
                    "\"Ooh, it's a nice one.\" ", "\"I'll bring it back first thing.\" ", "\"Legend.\" ") + line;
        }
        say(g, line, Talk.option("Goodnight.", q -> leave(g, false)));
    }

    // -------------------------------------------------------------- leaving

    /** Up she gets, out of the door and off down the street, and the rest of her evening is her own. */
    private static void leave(Guest g, boolean quietly) {
        if (g.phase == Phase.LEAVING) return;
        g.phase = Phase.LEAVING;
        StudentEntity e = g.e;
        ServerWorld world = g.player.getServerWorld();
        Kokuhaku.LOG.info("Overnight: {} goes home", g.who.firstName());
        RunManager.setBusy(g.player, false);
        Visitors.lookAt(e, (Vec3d) null);
        Vec3d hall = Visitors.hall(world, g.door), step = Visitors.step(world, g.door, 1.4);
        Visitors.walkIndoors(e, g.house, hall, Visitors.INDOORS, () -> Visitors.walk(e, List.of(step), Visitors.INDOORS, () -> {
            guests.remove(g.player.getUuid());
            Visitors.shutDoor(world, g.door);
            List<Vec3d> off = Visitors.offDownTheStreet(e, WALKS_OFF);
            if (off.isEmpty()) Visitors.release(e);
            else Visitors.walk(e, off, Visitors.AWAY, () -> Visitors.release(e));
        }));
        if (quietly) RunManager.announce(g.player, "", g.who.firstName() + " lets herself out.", 0);
    }

    // ---------------------------------------------------------------- night

    /** Where everyone sleeps, if she stays: false if there's nowhere for the one of you without a bed. */
    private static boolean plan(Guest g) {
        ServerWorld world = g.player.getServerWorld();
        if (g.yourBed == null) return false;
        for (Visitors.Bed bed : g.house.beds()) {
            if (bed.head().equals(g.yourBed.head()) || isSomeonesBed(g, bed)) continue;
            g.bedding = Bedding.SECOND_BED;
            g.herBed = bed;
            return true;
        }
        g.herBed = g.yourBed;
        Visitors.Bed futon = Visitors.futonSpot(world, g.yourBed, Radio.homeOf(g.player), g.house.floor());
        if (futon != null) {
            g.bedding = Bedding.FUTON;
            g.futon = futon;
            return true;
        }
        for (Visitors.Seat a : g.house.seats()) {
            for (Visitors.Seat b : g.house.seats()) {
                if (a == b || a.yaw() != b.yaw() || a.block().getY() != b.block().getY() || a.block().getManhattanDistance(b.block()) != 1) continue;
                if (!kind(g, a).equals("sofa") || !kind(g, b).equals("sofa")) continue;
                g.bedding = Bedding.SOFA;
                g.sofa = new Visitors.Seat[]{a, b};
                return true;
            }
        }
        return false;
    }

    /** Somebody else's bed in the town, which nobody's lending out. */
    private static boolean isSomeonesBed(Guest g, Visitors.Bed bed) {
        Town.Home mine = Radio.homeOf(g.player);
        for (Town.Home h : RunManager.town().homes) if (h != mine && h.isBed(bed.head())) return true;
        return false;
    }

    private static void stay(Guest g, RunState s) {
        Student who = g.who;
        Knock.like(s, who, 1);
        g.night = s.day;
        String line = voice(who, "\"Really? Sleepover! Okay. I'm not tired at all. I'm going to be so tired.\"",
                "\"Are you sure? I-I don't want to be a bother.\" She's already taking her socks off.",
                "\"Fine. Don't make a thing of it.\"",
                "\"Oh, scandalous. Nobody's going to hear about this. Much.\"",
                "\"That's very kind. I'll ring home and say I'm at a friend's. That's true, isn't it?\"",
                "\"Yes! Okay. Dibs on... whatever you give me.\"");
        String where = switch (g.bedding) {
            case SECOND_BED -> "You show her the spare bed.";
            case FUTON -> "She has your bed. You get the futon out of the cupboard and lay it out beside it, for you.";
            case SOFA -> "She has your bed. The sofa's yours tonight.";
        };
        if (Knock.isHer(s, who)) {
            s.longed(1);
            Shadow.saw(s, "She stayed the night at yours. It was the best night of her life.");
            if (Knock.shows(s)) line += " \"I've always wondered what it's like,\" she says, \"being on this side of your window.\"";
        }
        if (g.bedding == Bedding.FUTON) layOut(g);
        Kokuhaku.LOG.info("Overnight: {} stays, {}", who.firstName(), g.bedding);
        say(g, line + "\n\n" + where, Talk.option("...", q -> toBed(g)));
    }

    /** The futon out of the cupboard, flat on the floor beside your bed, head by its head. */
    private static void layOut(Guest g) {
        ServerWorld world = g.player.getServerWorld();
        Direction facing = Direction.getFacing(g.futon.head().getX() - g.futon.foot().getX(), 0, g.futon.head().getZ() - g.futon.foot().getZ());
        BlockState futon = ModBlocks.FUTON.getDefaultState().with(FutonBlock.FACING, facing);
        world.setBlockState(g.futon.foot(), futon.with(FutonBlock.PART, BedPart.FOOT), 3);
        world.setBlockState(g.futon.head(), futon.with(FutonBlock.PART, BedPart.HEAD), 3);
    }

    /** Whether you'd see it go: a clear line from your eyes to the top of it, or to the end of it. */
    private static boolean canSee(ServerPlayerEntity p, Laid l) {
        for (BlockPos part : new BlockPos[]{l.head(), l.foot()}) {
            Vec3d top = Vec3d.ofBottomCenter(part).add(0, FUTON_TOP + 0.05, 0);
            var hit = p.getWorld().raycast(new net.minecraft.world.RaycastContext(p.getEyePos(), top, net.minecraft.world.RaycastContext.ShapeType.VISUAL, net.minecraft.world.RaycastContext.FluidHandling.NONE, p));
            if (hit.getType() == net.minecraft.util.hit.HitResult.Type.MISS || hit.getBlockPos().equals(l.head()) || hit.getBlockPos().equals(l.foot())) return true;
        }
        return false;
    }

    private static void putAway(Laid l) {
        ServerWorld world = l.player().getServerWorld();
        for (BlockPos pos : new BlockPos[]{l.head(), l.foot()}) if (world.getBlockState(pos).isOf(ModBlocks.FUTON)) world.setBlockState(pos, Blocks.AIR.getDefaultState(), 3);
    }

    /** Off to bed: up, along, sat on the edge of it a moment, and then lying down and the covers up. */
    private static void toBed(Guest g) {
        g.phase = Phase.TO_BED;
        StudentEntity e = g.e;
        ServerWorld world = g.player.getServerWorld();
        Visitors.Seat edge = edgeOf(world, g, g.herBed);
        Visitors.lookAt(e, (Vec3d) null);
        RunManager.setBusy(g.player, false);
        Visitors.walkIndoors(e, g.house, edge.front(), Visitors.INDOORS, () -> {
            if (guests.get(g.player.getUuid()) != g) return;
            Visitors.sit(e, edge);
            RunManager.later(ON_THE_EDGE, () -> {
                if (guests.get(g.player.getUuid()) != g) return;
                float yaw = g.herBed.yaw();
                e.setWet(false);
                e.lieDown(yaw);
                Visitors.slide(e, Visitors.lyingAt(g.herBed, BED_TOP), yaw, LIES_DOWN);
                g.phase = Phase.IN_BED;
                g.waited = 0;
                Kokuhaku.LOG.info("Overnight: {} lies down at {}, facing {}", g.who.firstName(), Visitors.lyingAt(g.herBed, BED_TOP), yaw);
                RunManager.announce(g.player, "", switch (g.bedding) {
                    case SECOND_BED -> "She's in bed. Yours is the other one.";
                    case FUTON -> "She's in your bed. The futon's yours.";
                    case SOFA -> "She's in your bed. Go and get some sleep on the sofa.";
                }, 0);
            });
        });
    }

    /** The side of a bed you'd sit on to get in: floor beside it, as near the pillow as there is. */
    private static Visitors.Seat edgeOf(ServerWorld world, Guest g, Visitors.Bed bed) {
        List<Visitors.Seat> edge = Visitors.bedEdge(world, bed, g.house.floor());
        if (!edge.isEmpty()) return edge.get(edge.size() - 1);
        // Nothing but the end of it: sit on the foot, facing out of it.
        Direction out = Direction.getFacing(bed.foot().getX() - bed.head().getX(), 0, bed.foot().getZ() - bed.head().getZ());
        Vec3d hips = Vec3d.ofBottomCenter(bed.foot()).add(out.getOffsetX() * 0.22, BED_TOP - 0.06, out.getOffsetZ() * 0.22);
        return new Visitors.Seat(bed.foot(), hips, out.asRotation(), Vec3d.ofBottomCenter(bed.foot().offset(out)));
    }

    /** Where you sleep tonight, if not in your own bed. Null if it's your bed as usual. */
    static Sleeper yourBed(ServerPlayerEntity p) {
        Guest g = guests.get(p.getUuid());
        if (g == null || g.phase != Phase.IN_BED && g.phase != Phase.TO_BED || g.bedding == null || g.bedding == Bedding.SECOND_BED) return null;
        if (g.bedding == Bedding.FUTON) {
            Vec3d head = Vec3d.ofBottomCenter(g.futon.head()).add(0, FUTON_TOP - BED_TOP, 0), foot = Vec3d.ofBottomCenter(g.futon.foot()).add(0, FUTON_TOP - BED_TOP, 0);
            return new Sleeper(head, foot, besideFuton(g), head.lerp(foot, 0.5).add(0, BED_TOP + 0.04, 0));
        }
        Vec3d head = g.sofa[0].hips().add(0, -BED_TOP, 0), foot = g.sofa[1].hips().add(0, -BED_TOP, 0);
        return new Sleeper(head, foot, g.sofa[0].front(), head.lerp(foot, 0.5).add(0, SEAT_TOP + 0.1, 0));
    }

    /** Somewhere to stand by the futon: the floor on its far side from the bed, or past its foot. */
    private static Vec3d besideFuton(Guest g) {
        ServerWorld world = g.player.getServerWorld();
        for (BlockPos part : new BlockPos[]{g.futon.foot(), g.futon.head()}) {
            for (Direction way : Direction.Type.HORIZONTAL) {
                BlockPos at = part.offset(way);
                if (at.equals(g.futon.head()) || at.equals(g.futon.foot()) || g.yourBed.head().equals(at) || g.yourBed.foot().equals(at)) continue;
                if (RunManager.standable(world, at) && world.getBlockState(at).isAir()) return Vec3d.ofBottomCenter(at);
            }
        }
        return Vec3d.ofBottomCenter(g.futon.foot());
    }

    /**
     * The night, for someone with her under their roof: nobody comes for you with a guest in the house,
     * and what you remember is her. Null if nobody's staying.
     */
    static String night(ServerPlayerEntity p, RunState s) {
        Guest g = guests.get(p.getUuid());
        if (g == null || g.phase != Phase.IN_BED && g.phase != Phase.TO_BED) return null;
        Student who = g.who;
        if (Knock.isHer(s, who)) {
            Shadow.saw(s, "She stayed the night at yours, and she didn't sleep. She sat up and watched you, all night, and once she touched your hair.");
            return "You wake once, in the small hours. " + who.firstName() + " is sitting up in bed, watching you. When she sees you've seen, she lies back down, and smiles, and doesn't close her eyes.";
        }
        return voice(who, "%n talks in her sleep. Something about a test. She laughs at something, once.",
                "You hear %n turn over, and over. At some point she whispers goodnight, in case you're awake.",
                "%n sleeps like she's fighting someone. The covers are on the floor by morning.",
                "%n whispers \"are you awake?\" twice. You pretend you aren't. She tells you a secret anyway.",
                "%n sleeps perfectly still, flat on her back, like a doll put away.",
                "%n is asleep before you've turned the light off, and snores, a little.");
    }

    // -------------------------------------------------------------- morning

    /** You're up, and so is she: sat up in bed, a hello, and off downstairs to wait on the step. False if nobody stayed. */
    static boolean morning(ServerPlayerEntity p, RunState s, BlockPos door) {
        Guest g = guests.get(p.getUuid());
        if (g == null || g.phase != Phase.IN_BED || door == null) return false;
        getUp(g, voice(g.who, "\"Morning! I'm up, I'm up. I'll wait outside, hurry up!\"",
                "\"G-good morning. I'll... wait for you outside.\"",
                "\"You snore. I'll be outside.\"",
                "\"Morning! I'll wait out front. Don't let anyone see you letting me out.\"",
                "\"Good morning. Thank you for having me. I'll wait for you outside.\"",
                "\"Morning! I'll be out front. Warming up.\""), () -> {
            if (!MorningCall.waitingOutside(p, s, g.e, door)) Visitors.release(g.e);
        });
        return true;
    }

    /** No school today: she's up, says thank you, and goes home. */
    private static void goHome(Guest g, RunState s) {
        getUp(g, voice(g.who, "\"Morning! Thank you for having me! I'd better go before my mum sends out a search party.\"",
                "\"Good morning. Thank you. For everything. I'll go home now.\"",
                "\"I'm going. Thanks. Don't tell anyone.\"",
                "\"Morning! Right, I'm off before anyone sees me leave. Too late, probably.\"",
                "\"Good morning. Thank you so much for having me. I'll see myself out.\"",
                "\"Morning! Best sleep in ages. I'm off for a run. Thanks!\""), () -> {
            List<Vec3d> off = Visitors.offDownTheStreet(g.e, WALKS_OFF);
            if (off.isEmpty()) Visitors.release(g.e);
            else Visitors.walk(g.e, off, Visitors.AWAY, () -> Visitors.release(g.e));
        });
    }

    /** Sits up, swings round to the edge, says it, gets up and goes out of the front door; then whatever's next. */
    private static void getUp(Guest g, String line, Runnable outside) {
        g.phase = Phase.UP;
        StudentEntity e = g.e;
        ServerWorld world = g.player.getServerWorld();
        Visitors.Seat edge = edgeOf(world, g, g.herBed);
        Kokuhaku.LOG.info("Overnight: {} gets up", g.who.firstName());
        e.setDoing(StudentEntity.NOTHING);
        Visitors.slide(e, edge.hips(), edge.yaw(), LIES_DOWN);
        if (g.futon != null) laid.add(new Laid(g.player, g.futon.head(), g.futon.foot()));
        RunManager.later(LIES_DOWN + 6, () -> {
            Visitors.lookAt(e, g.player);
            speak(g, line);
            RunManager.announce(g.player, g.who.firstName(), line, 0);
        });
        RunManager.later(LIES_DOWN + 70, () -> {
            guests.remove(g.player.getUuid());
            if (!Visitors.holds(e)) return;
            Visitors.lookAt(e, (Vec3d) null);
            Vec3d hall = Visitors.hall(world, g.door), step = Visitors.step(world, g.door, 1.15);
            Visitors.walkIndoors(e, g.house, hall, Visitors.INDOORS, () -> Visitors.walk(e, List.of(step), Visitors.INDOORS, () -> {
                Visitors.shutDoor(world, g.door);
                outside.run();
            }));
        });
    }

    /** Whatever happened, she's not here any more. */
    private static void end(Guest g) {
        guests.remove(g.player.getUuid());
        if (Visitors.holds(g.e)) Visitors.release(g.e);
        if (g.futon != null) laid.add(new Laid(g.player, g.futon.head(), g.futon.foot()));
        RunManager.setBusy(g.player, false);
    }
}
