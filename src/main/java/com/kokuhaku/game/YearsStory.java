package com.kokuhaku.game;

import com.kokuhaku.Difficulty;
import com.kokuhaku.Kokuhaku;
import com.kokuhaku.entity.StudentEntity;
import com.kokuhaku.game.Roster.Student;
import com.kokuhaku.world.town.Town;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.IntConsumer;

/**
 * A few of the first and third years, by name, and what the month does to them. They see things your year doesn't,
 * from the music room window and the landing of a block of flats, and say so carefully, because they're younger, or
 * older, and it isn't their business. What they saw is always true, and never more than a glimpse: a girl in your
 * year, her hair, or her glasses, as the clues have it, and the one the clues are about. Never a name.
 *
 * Kana Mizuno (1-A) runs for the athletics club and wants Daisuke Imai's (3-B) 400 metres record before he leaves
 * the club. Asuka Morimoto (3-B) plays the piano in the music room after school, and noticed something from its
 * window; after Kyoto she's frightened. Momo Kurata (1-A) has just moved into the flats in Minamidai with her mum,
 * who works nights, and saw somebody in the park at one in the morning. If nobody walks her home after that, she's
 * found on the canal path.
 *
 * And the clubs: after school, ask any of them who stays on whether you can join in. An hour on the field, the
 * courts, the gym, the music room or the library, and whoever from your year is in that club is there too.
 *
 * What's happened is kept in RunState.scenarios, from 2000 up: a beat seen (2000 + beat), how Momo's evening went
 * (2100 on), the day she told you (2200 + day), and each afternoon at a club (2300 + club * 40 + day).
 */
final class YearsStory {
    static final int KANA = 0, MOMO = 2, YUKI = 3, AIRI = 6, SORA = 9, MISAKI = 12, DAISUKE = 15, ASUKA = 18;

    private enum Beat { KANA_INVITE, MOMO_MEET, ASUKA_MEET, ASUKA_WARN, MOMO_SAW, ASUKA_AFRAID, MOMO_AFTER, KANA_RACE }

    private static final int BEAT = 2000, MOMO_WALKED = 2100, MOMO_ALONE = 2101, MOMO_FOUND = 2102, BAG_NEWS = 2103, BAG_FOUND = 2104, MOMO_TOLD = 2200, CLUB = 2300;
    /** The clubs they're in, by Years.CLUB_SPOTS: field, tennis, gym, music room, library. */
    private static final String[] CLUB_NAMES = {"athletics", "tennis", "volleyball", "music", "library"};
    private static final Traits.Club[] SAME_AS = {null, Traits.Club.TENNIS, null, Traits.Club.MUSIC, Traits.Club.LITERATURE};
    private static final int CLUB_MINUTES = 55, FOYER_NEAR = 11, APPROACH_UNTIL = 95, WALK_TIMEOUT = 20 * 9;
    private static final Random RANDOM = new Random();

    private static StudentEntity holding;

    private YearsStory() {
    }

    static void clear() {
        letGo();
        TunnelWalk.clear();
        Minamidai.clear();
    }

    private static boolean seen(RunState s, Beat b) {
        return s.scenarios.contains(BEAT + b.ordinal());
    }

    private static void mark(RunState s, Beat b) {
        s.scenarios.add(BEAT + b.ordinal());
        s.markDirty();
    }

    static boolean has(RunState s, int flag) {
        return s.scenarios.contains(flag);
    }

    /** The day Momo told you what she saw, or -1. */
    static int momoToldOn(RunState s) {
        for (int d = 1; d <= Schedule.DAYS; d++) if (s.scenarios.contains(MOMO_TOLD + d)) return d;
        return -1;
    }

    static boolean momoFound(RunState s) {
        return s.scenarios.contains(MOMO_FOUND);
    }

    static boolean momoWalked(RunState s) {
        return s.scenarios.contains(MOMO_WALKED);
    }

    private static int joins(RunState s, int club) {
        int n = 0;
        for (int d = 1; d <= Schedule.DAYS; d++) if (s.scenarios.contains(CLUB + club * 40 + d)) n++;
        return n;
    }

    /** Not at school: found on the canal path, or too frightened to come in. */
    static boolean absent(RunState s, int index) {
        if (index == MOMO) return momoFound(s);
        if (index == ASUKA) return seen(s, Beat.ASUKA_AFRAID) && s.day >= 26;
        return false;
    }

    // ------------------------------------------------------------------ who saw her

    /**
     * A glimpse of her, as somebody who didn't know her would put it: her hair, or her glasses. On Easy whichever;
     * harder, whichever she shares with the most girls still about. On Impossible nothing at all.
     */
    static String glimpse(RunState s, Random r) {
        if (s.difficulty == Difficulty.IMPOSSIBLE || s.mystery().yanderes.isEmpty()) return "";
        Student her = Roster.get(s.freeYandere());
        List<Traits.Phrased> options = new ArrayList<>(List.of(her.hair(), her.length()));
        if (her.glasses() == Traits.Glasses.YES) options.add(her.glasses());
        Traits.Phrased t = s.difficulty == Difficulty.EASY ? options.get(r.nextInt(options.size())) : s.mystery().trace(s, options, r);
        if (t instanceof Traits.Hair h) return "Her hair was " + h.label().toLowerCase() + ".";
        if (t == Traits.Length.SHORT) return "Her hair was short. Shorter than mine.";
        if (t == Traits.Length.LONG) return "Her hair was long, right down her back.";
        return "She had glasses on. They caught the light.";
    }

    // ------------------------------------------------------------------ each tick

    static void tick(RunState s, List<ServerPlayerEntity> living, int ticks) {
        TunnelWalk.tick(s, living);
        if (ticks % 10 == 0) Minamidai.tick(s, living);
    }

    // ------------------------------------------------------------------ each minute

    /** After school, on the way out past the shoe lockers: one of them is waiting for you. One a day. */
    static void minute(MinecraftServer server, RunState s, List<ServerPlayerEntity> living) {
        if (living.isEmpty() || s.devoted || Living.active(s) || Kept.on(s) || s.day > Schedule.DAYS || !Schedule.isSchoolDay(s.day) || Festival.on(s) || SkiTrip.schoolOff(s)) return;
        int m = s.minute;
        // Not before the note in your pocket has turned up (at five past), so the two never talk over each other.
        if (s.kouhaiOn == s.day || m < Schedule.AFTER_SCHOOL + 6 || m > Schedule.AFTER_SCHOOL + APPROACH_UNTIL || holding != null) return;
        Town town = RunManager.town();
        if (town == null) return;
        BlockPos foyer = town.graph.pos(town.place("foyer"));
        for (ServerPlayerEntity p : living) {
            if (RunManager.inScene(p) || Talk.waiting(p) || WalkScene.active(p) || LunchScene.active(p) || p.hasVehicle() || RunManager.isGhost(p)) continue;
            double dx = p.getX() - foyer.getX(), dz = p.getZ() - foyer.getZ();
            if (dx * dx + dz * dz > FOYER_NEAR * FOYER_NEAR || Math.abs(p.getY() - foyer.getY()) > 4) continue;
            Beat b = due(s);
            if (b == null) return;
            s.kouhaiOn = s.day;
            mark(s, b);
            Kokuhaku.LOG.info("YearsStory: {} on day {}", b, s.day);
            play(p, s, b);
            return;
        }
    }

    private static boolean here(RunState s, int index) {
        return !Years.away(Years.year(index), s.day) && !absent(s, index);
    }

    /** What's waiting for you today, the most pressing first. */
    private static Beat due(RunState s) {
        int d = s.day;
        if (!seen(s, Beat.ASUKA_AFRAID) && seen(s, Beat.ASUKA_WARN) && d >= Years.KYOTO_TO + 1 && here(s, ASUKA)) return Beat.ASUKA_AFRAID;
        if (!seen(s, Beat.MOMO_SAW) && seen(s, Beat.MOMO_MEET) && d >= 10 && here(s, MOMO)) return Beat.MOMO_SAW;
        if (!seen(s, Beat.ASUKA_WARN) && seen(s, Beat.ASUKA_MEET) && d >= 8 && here(s, ASUKA)) return Beat.ASUKA_WARN;
        if (!seen(s, Beat.MOMO_AFTER) && momoWalked(s) && d >= momoToldOn(s) + 3 && here(s, MOMO)) return Beat.MOMO_AFTER;
        if (!seen(s, Beat.KANA_RACE) && seen(s, Beat.KANA_INVITE) && d >= 25 && here(s, KANA)) return Beat.KANA_RACE;
        if (!seen(s, Beat.KANA_INVITE) && d >= 2 && here(s, KANA)) return Beat.KANA_INVITE;
        if (!seen(s, Beat.MOMO_MEET) && d >= 3 && here(s, MOMO)) return Beat.MOMO_MEET;
        if (!seen(s, Beat.ASUKA_MEET) && d >= 4 && here(s, ASUKA)) return Beat.ASUKA_MEET;
        return null;
    }

    private static String who(int index) {
        return Years.name(index) + ", " + Years.formName(index);
    }

    private static String first(int index) {
        String n = Years.name(index);
        return n.substring(0, n.indexOf(' '));
    }

    private static void play(ServerPlayerEntity p, RunState s, Beat b) {
        Random r = new Random(s.seed ^ b.ordinal() * 0x5EEDL ^ s.day);
        switch (b) {
            case KANA_INVITE -> approach(p, s, KANA, id -> Talk.say(p, who(KANA),
                    "Senpai! You're not in a club, are you? I can tell. You go straight home. ...Sorry! I mean: athletics needs someone with a stopwatch. "
                            + "I'm going to beat Imai-senpai's four hundred before he leaves the club, and he won't time me properly because he doesn't want me to.",
                    id, Talk.option("I'll come and time you.", q -> joinClub(q, s, KANA)),
                    Talk.leave("Another day.")));
            case MOMO_MEET -> approach(p, s, MOMO, id -> Talk.say(p, who(MOMO),
                    "Um. Senpai? Sorry. Do you know if the foot tunnel to Minamidai is open after seven? We only just moved, to the flats by the park. "
                            + "Mum does nights at the hospital, so it's... it's just me in the evenings. Sorry. I don't know why I told you that.",
                    id, Talk.option("It's always open. Go home before dark.", q -> Talk.say(q, who(MOMO), "Before dark. Okay. Thank you, senpai.", id, Talk.leave("See you."))),
                    Talk.option("Lock the door, all right?", q -> Talk.say(q, who(MOMO), "Two locks and the chain. Mum made me promise. ...Thank you for saying it, though.", id, Talk.leave("See you.")))));
            case ASUKA_MEET -> approach(p, s, ASUKA, id -> Talk.say(p, who(ASUKA),
                    "You're the second year with the notes in your locker. Don't look like that, kouhai, everyone's heard. "
                            + "I play in the music room after school. It's the only room in the building you can hear yourself think in. Come and listen, if you want. Don't talk.",
                    id, Talk.option("I'll come up and listen.", q -> joinClub(q, s, ASUKA)),
                    Talk.leave("Maybe another day.")));
            case ASUKA_WARN -> {
                String glimpse = glimpse(s, r);
                Shadow.saw(s, "She saw Asuka Morimoto stop you at the shoe lockers, and how carefully she was speaking.");
                approach(p, s, ASUKA, id -> Talk.say(p, who(ASUKA),
                        "Kouhai. Over here, out of the way. I'm going to say this once, and then I didn't say it.\n\n"
                                + "The music room looks down on the gate. Every day at four there's a girl from your year in the corridor outside it. Not listening to the piano.",
                        id, Talk.option("Go on.", q -> Talk.say(q, who(ASUKA),
                                "She stands at the window. When you go out through the gate, she goes. Every day." + (glimpse.isEmpty() ? "" : " " + glimpse)
                                        + "\n\nI don't know her name. I didn't want to know it. I might be wrong. I'd very much like to be wrong.",
                                id, Talk.option("Thank you, senpai.", t -> {
                                    String note = "Asuka Morimoto (3-B), at the shoe lockers: a girl from your year watches you leave through the gate from the music room corridor, every day at four." + (glimpse.isEmpty() ? "" : " " + glimpse);
                                    if (!s.notes.contains(note)) s.notes.add(note);
                                    s.markDirty();
                                    Talk.say(t, who(ASUKA), "Don't thank me. Just don't stand by the gate.", id, Talk.leave("..."));
                                }),
                                Talk.option("Who is she?", t -> Talk.say(t, who(ASUKA), "I said I don't know. I meant it. Don't ask me again, kouhai. Not here.", id, Talk.leave("Sorry.")))))));
            }
            case MOMO_SAW -> momoSaw(p, s, r);
            case ASUKA_AFRAID -> {
                Shadow.saw(s, "While the third years were in Kyoto, she went into the music room and saw to Asuka Morimoto's sheet music.");
                approach(p, s, ASUKA, id -> Talk.say(p, who(ASUKA),
                        "Don't. Don't stand so close.\n\nSomeone was in the music room while we were in Kyoto. The piano was locked, and when I opened it, all my music was inside, lying on the strings. Torn into strips. Every page.",
                        id, Talk.option("...", q -> Talk.say(q, who(ASUKA),
                                "And on the stand, open, the book I keep at home. With a pencil line under the word \"window\".\n\nI didn't tell anyone what I said to you. Did you?",
                                id, Talk.option("No. I didn't tell anyone.", t -> Talk.say(t, who(ASUKA), "Then she was there. At the lockers. ...Don't come to the music room any more. Please. If you see me, don't say hello.", id, Talk.leave("I'm sorry, senpai."))),
                                Talk.option("I'll walk you to the station.", t -> Talk.say(t, who(ASUKA), "No. That's the worst thing you could do. Go home, kouhai.", id, Talk.leave("...")))))));
            }
            case MOMO_AFTER -> approach(p, s, MOMO, id -> Talk.say(p, who(MOMO),
                    "Senpai! I told the police about the girl on the bench. The lady said lots of girls look like that. She wrote it down, though. "
                            + "Mum's moved to day shifts. ...This is for walking me home. It's only from the konbini. It's the good pudding.",
                    id, Talk.option("Thank you, Momo.", q -> {
                        Body.eat(q, s, 160, 40);
                        Talk.say(q, who(MOMO), "If anyone's in the tunnel, I'll ring you. I mean, if that's okay. Bye, senpai!", id, Talk.leave("Bye."));
                    })));
            case KANA_RACE -> kanaRace(p, s);
        }
    }

    /** Momo saw someone from the landing, and asks you to walk her home. */
    private static void momoSaw(ServerPlayerEntity p, RunState s, Random r) {
        String glimpse = glimpse(s, r);
        s.scenarios.add(MOMO_TOLD + s.day);
        s.markDirty();
        Shadow.saw(s, "She saw the first year from Minamidai tell you something at the lockers. She'd seen that one on the landing, looking down.");
        approach(p, s, MOMO, id -> Talk.say(p, who(MOMO),
                "Senpai. Can I... From our landing, on the fifth floor, you can see down into the park. The other night I couldn't sleep, and at one o'clock there was a girl down there. "
                        + "In our uniform. A second year.",
                id, Talk.option("Go on.", o -> Talk.say(o, who(MOMO),
                "She was on the bench by the sandpit, not doing anything. Just looking up. At the flats. At our landing." + (glimpse.isEmpty() ? "" : " " + glimpse)
                        + "\n\nShe was there last night too. When I looked out, she stood up.\n\nWould you... walk me home? Through the tunnel? I don't like the tunnel any more.",
                id, Talk.option("I'll walk you home.", q -> {
                    s.scenarios.add(MOMO_WALKED);
                    String note = "Momo Kurata (1-A), who lives in the flats in Minamidai: a girl from your year sits on the bench in the park at one in the morning, looking up at the landings." + (glimpse.isEmpty() ? "" : " " + glimpse);
                    if (!s.notes.contains(note)) s.notes.add(note);
                    s.markDirty();
                    TunnelWalk.start(q, s);
                }),
                Talk.option("I can't today. Go before it's dark.", q -> {
                    s.scenarios.add(MOMO_ALONE);
                    String note = "Momo Kurata (1-A), who lives in the flats in Minamidai: a girl from your year sits on the bench in the park at one in the morning, looking up at the landings." + (glimpse.isEmpty() ? "" : " " + glimpse);
                    if (!s.notes.contains(note)) s.notes.add(note);
                    s.markDirty();
                    Shadow.saw(s, "Momo Kurata walked home through the tunnel on her own. She was waiting at the other end.");
                    Talk.say(q, who(MOMO), "Oh. No, that's fine! It's fine. It's light for ages yet. ...See you tomorrow, senpai.", id, Talk.leave("See you tomorrow."));
                })))));
    }

    /** The time trial on the field: how she does is how often you came to time her. */
    private static void kanaRace(ServerPlayerEntity p, RunState s) {
        int timed = joins(s, 0);
        boolean beat = timed >= 3;
        approach(p, s, KANA, id -> Talk.say(p, who(KANA),
                "Senpai, senpai, now! Imai-senpai's doing the stopwatch himself today, it's my last go before he hands the club over. Come and watch the four hundred. Please?",
                id, Talk.option("Go on, then.", q -> {
                    String run = beat
                            ? "She goes off too fast, the way she always does, and you think she's done for on the last bend. She isn't. Imai-senpai looks at the stopwatch for a long time. "
                            + "Then he takes it off his neck and hangs it round hers. \"Fifty-nine eight. It's yours now. Don't let the first years cheat.\" She cries. So, a bit, does he."
                            : "She goes off too fast, and dies on the last bend, and crosses the line half a second down. Imai-senpai shows her the stopwatch. She laughs until she sits down on the track. "
                            + "\"Next year,\" he says. \"You'll have it next year. I'll come back and watch.\"";
                    // The clock's shared in a party: there it's a moment's dark, and nobody else loses the half hour.
                    if (s.party.size() == 1) {
                        RunManager.skipMinutes(q.server, s, 30, q);
                        Talk.say(q, who(KANA), run, -1, Talk.leave(beat ? "Well run." : "Next year."));
                    } else {
                        RunManager.sendBlack(q, RunManager.homeFor(q, s), 40, "Later.");
                        RunManager.later(36, () -> {
                            if (!q.isRemoved() && s.status == RunState.Status.PLAYING) Talk.say(q, who(KANA), run, -1, Talk.leave(beat ? "Well run." : "Next year."));
                        });
                    }
                }),
                Talk.leave("I can't today. Good luck.")));
    }

    // ------------------------------------------------------------------ coming over to you

    /**
     * She comes over to you: from where she is if she's near, or from somewhere behind you you can't see. Nobody
     * walks through a wall to do it. If there's nowhere for her to come from, she was already there.
     */
    private static void approach(ServerPlayerEntity p, RunState s, int index, IntConsumer scene) {
        ServerWorld world = p.getServerWorld();
        StudentEntity e = Years.find(p.server, index);
        boolean near = e != null && e.squaredDistanceTo(p) < 12 * 12 && clearBetween(world, e.getEyePos(), p.getEyePos());
        Vec3d from = near ? e.getPos() : behind(p);
        if (from == null) {
            scene.accept(-1);
            return;
        }
        if (e == null) e = Years.summon(world, index, from);
        if (e == null) {
            scene.accept(-1);
            return;
        }
        letGo();
        holding = e;
        StudentEntity her = e;
        Visitors.hold(her);
        if (!near) Visitors.put(her, from, 0f);
        // A couple of steps short of you, on the side she came from: she says your name, and you turn round.
        Vec3d toHer = from.subtract(p.getPos()).multiply(1, 0, 1);
        Vec3d stand = toHer.lengthSquared() < 4.5 ? from : p.getPos().add(toHer.normalize().multiply(2.1));
        if (!RunManager.standable(world, BlockPos.ofFloored(stand))) stand = from;
        boolean[] arrived = {false};
        int[] patience = {0};
        Runnable[] meet = new Runnable[1];
        meet[0] = () -> {
            if (arrived[0] || holding != her) return;
            // Something else has you (a note in your pocket, a phone call): she hangs back until it's done.
            if ((Talk.waiting(p) || RunManager.inScene(p)) && patience[0] < 20 * 40 && !p.isRemoved()) {
                if (patience[0] == 0) Visitors.lookAt(her, p);
                patience[0] += 20;
                RunManager.later(20, meet[0]);
                return;
            }
            arrived[0] = true;
            meetings++;
            Visitors.face(her, p.getPos());
            Visitors.lookAt(her, p);
            Vec3d eyes = her.getEyePos().subtract(p.getEyePos());
            float yaw = (float) Math.toDegrees(Math.atan2(eyes.z, eyes.x)) - 90f;
            float pitch = (float) -Math.toDegrees(Math.atan2(eyes.y, Math.sqrt(eyes.x * eyes.x + eyes.z * eyes.z)));
            p.networkHandler.requestTeleport(p.getX(), p.getY(), p.getZ(), yaw, pitch);
            if (Years.year(index) == 1) her.wave(30);
            scene.accept(her.getId());
            watchTalk(p, her, 0);
        };
        Visitors.walk(her, List.of(stand), Visitors.AWAY, () -> meet[0].run());
        RunManager.later(WALK_TIMEOUT, () -> { if (patience[0] == 0) meet[0].run(); });
    }

    /** Somewhere a few steps behind you, on the same floor, that you can't see from here and can walk straight to you from. */
    /** How many times someone has come over to you since the server started; the dev bot waits on it. */
    private static int meetings;

    private static Vec3d behind(ServerPlayerEntity p) {
        ServerWorld world = p.getServerWorld();
        Vec3d back = p.getRotationVector().multiply(-1, 0, -1).normalize();
        for (int tries = 0; tries < 40; tries++) {
            double turn = Math.toRadians((RANDOM.nextDouble() - 0.5) * 110);
            double far = 4 + RANDOM.nextDouble() * 5;
            Vec3d dir = new Vec3d(back.x * Math.cos(turn) - back.z * Math.sin(turn), 0, back.x * Math.sin(turn) + back.z * Math.cos(turn));
            Vec3d at = p.getPos().add(dir.multiply(far));
            BlockPos pos = BlockPos.ofFloored(at.x, p.getY(), at.z);
            if (!RunManager.standable(world, pos)) continue;
            Vec3d feet = new Vec3d(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
            if (!clearBetween(world, feet.add(0, 1.5, 0), p.getEyePos()) || !clearBetween(world, feet.add(0, 0.5, 0), p.getPos().add(0, 0.5, 0))) continue;
            Vec3d to = feet.add(0, 1.4, 0).subtract(p.getEyePos()).normalize();
            if (p.getRotationVector().dotProduct(to) > -0.1) continue;
            return feet;
        }
        return null;
    }

    private static boolean clearBetween(ServerWorld world, Vec3d a, Vec3d b) {
        return world.raycast(new RaycastContext(a, b, RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, (net.minecraft.entity.Entity) null)).getType() == net.minecraft.util.hit.HitResult.Type.MISS;
    }

    /** Back to her own afternoon once you've finished talking. */
    private static void watchTalk(ServerPlayerEntity p, StudentEntity her, int waited) {
        RunManager.later(20, () -> {
            if (holding != her) return;
            if ((Talk.waiting(p) || TunnelWalk.active()) && waited < 20 * 120 && !p.isRemoved()) {
                if (!TunnelWalk.active()) Visitors.lookAt(her, p);
                watchTalk(p, her, waited + 20);
                return;
            }
            letGo();
        });
    }

    private static void letGo() {
        StudentEntity e = holding;
        holding = null;
        if (e == null || e.isRemoved()) return;
        if (Visitors.holds(e)) Visitors.release(e);
    }

    /** The one being held for a scene, so the walk home can take her over. */
    static StudentEntity takeHeld() {
        StudentEntity e = holding;
        holding = null;
        return e;
    }

    // ------------------------------------------------------------------ clubs

    /** What you can say back to one of them: after school, at their club, whether you can join in. */
    static Talk.Option[] answers(ServerPlayerEntity p, RunState s, StudentEntity e, int index, Talk.Option leave) {
        if (!clubOpen(s, index) || e.routeKey() == null || !e.routeKey().startsWith("club:")) return new Talk.Option[]{leave};
        int club = index % CLUB_NAMES.length;
        if (s.scenarios.contains(CLUB + club * 40 + s.day)) return new Talk.Option[]{leave};
        String ask = club == 4 ? "Can I sit in with the library committee?" : "Can I join in with " + CLUB_NAMES[club] + " today?";
        return new Talk.Option[]{Talk.option(ask, q -> joinClub(q, s, index)), leave};
    }

    private static boolean clubOpen(RunState s, int index) {
        return Schedule.isSchoolDay(s.day) && !Festival.on(s) && s.minute >= Schedule.AFTER_SCHOOL && s.minute < Schedule.EVENING - CLUB_MINUTES && Years.staysForClub(index)
                && !s.devoted && !Living.active(s) && !Kept.on(s);
    }

    /** An hour at their club, and who from your year was there too. */
    static void joinClub(ServerPlayerEntity p, RunState s, int index) {
        int club = index % CLUB_NAMES.length;
        if (s.scenarios.contains(CLUB + club * 40 + s.day)) return;
        if (club == 3 && seen(s, Beat.ASUKA_AFRAID)) {
            Talk.say(p, "The music room", "The door's locked. Through the glass the piano's shut, and there's nobody at it. On the board, in a third year's handwriting: \"Practice cancelled until further notice.\"", Talk.leave("..."));
            return;
        }
        s.scenarios.add(CLUB + club * 40 + s.day);
        int times = joins(s, club);
        List<String> mates = new ArrayList<>();
        Traits.Club same = SAME_AS[club];
        if (same != null) {
            for (int g : Roster.active(Math.max(1, s.party.size()))) {
                if (s.dead.contains(g) || s.caught.contains(g) || s.mystery().clubs[g] != same) continue;
                mates.add(Roster.get(g).firstName());
                if (Roster.get(g).female()) s.fondness[g] = Math.min(5, s.fondness[g] + 1);
            }
        }
        s.markDirty();
        Kokuhaku.LOG.info("YearsStory: joined {} ({} times), with {}", CLUB_NAMES[club], times, mates);
        String text = clubScene(s, club, times) + (mates.isEmpty() ? "" : "\n\n" + together(mates) + " from your year " + (mates.size() == 1 ? "was" : "were") + " there too, and pleased to see you.");
        if (RANDOM.nextFloat() < 0.3f) Shadow.saw(s, "She watched you at the " + CLUB_NAMES[club] + " club from a window across the yard, the whole hour.");
        // Over there for the hour, and still there at the end of it.
        RunManager.sendBlack(p, RunManager.homeFor(p, s), 50, s.party.size() == 1 ? "" : "Later.");
        RunManager.later(20, () -> {
            Town town = RunManager.town();
            if (town == null || p.isRemoved()) return;
            BlockPos at = town.graph.pos(town.graph.wander(town.place(Years.clubSpot(index)), 2, RANDOM));
            p.teleport(p.getServerWorld(), at.getX() + 0.5, at.getY(), at.getZ() + 0.5, p.getYaw(), 5f);
        });
        // Alone, the hour goes by. In a party the clock's everyone's, so it's only the dark: nobody else loses the hour.
        if (s.party.size() == 1) RunManager.skipMinutes(p.server, s, CLUB_MINUTES, p);
        RunManager.later(46, () -> Talk.say(p, "After school, " + CLUB_NAMES[club] + " club", text, Talk.leave("See you.")));
    }

    private static String together(List<String> names) {
        if (names.size() == 1) return names.get(0);
        return String.join(", ", names.subList(0, names.size() - 1)) + " and " + names.get(names.size() - 1);
    }

    private static String clubScene(RunState s, int club, int times) {
        boolean dark = s.dead.size() >= 2;
        return switch (club) {
            case 0 -> times <= 1
                    ? "You hold the stopwatch on the bend while Kana Mizuno runs the four hundred into the wind, and Daisuke Imai of 3-B stands with his arms folded and tells her she went off too fast. She went off too fast. She runs it again. "
                    + "By the end you're shouting the splits as loud as anyone."
                    : times == 2 ? "Kana knocks another second off, and pretends she isn't pleased. Imai-senpai pretends he isn't either. You run the last two hundred with her to pace her, and lie on the grass afterwards with the first years, steaming."
                    : "You're part of the furniture now: the first years call you Stopwatch-senpai. Kana's nearly there. Imai-senpai has started writing her times down in a notebook he says he isn't keeping."
                    + (dark ? " They finish early these days. Kana's mum waits at the gate in the car." : "");
            case 1 -> "Airi Noguchi of 1-B has you picking up balls along the back fence while the first years practise serving into the net. Then they let you have a rally. You lose every point, and the court lights come on over the last of it.";
            case 2 -> "Misaki Tsuchiya of 3-A runs the volleyball like a general. You're put on the first years' side to make the numbers up, and spend the hour diving for balls you don't reach. She says you've got a good attitude, which means you're bad.";
            case 3 -> times <= 1
                    ? "Asuka Morimoto of 3-B plays while Yuki Arakawa of 1-A turns her pages, and you sit at the back by the window and don't talk, as instructed. "
                    + "From up here you can see the whole of the gate, everybody going home through it. Halfway through a nocturne she stops, looks out of the window, and starts again from the beginning."
                    : "Asuka-senpai plays the same nocturne again, all the way through this time. Yuki brings you a carton of tea from the machine without being asked. Nobody looks out of the window, carefully, for the whole hour.";
            default -> "Sora Uchida of 1-B is on the library committee and takes it terribly seriously. You help him shelve the returns and stamp the cards. "
                    + "The returns trolley has the same few poetry books on it every week, he says, borrowed and brought back the next day, as if somebody only wanted to know what was in them.";
        };
    }

    // ------------------------------------------------------------------ what they say

    /** What one of the named ones says to you today, if their month has got to something. Null for the usual. */
    static String line(RunState s, int index) {
        int d = s.day, dead = s.dead.size();
        switch (index) {
            case KANA -> {
                if (seen(s, Beat.KANA_RACE)) return joins(s, 0) >= 3 ? "Senpai! I've got the stopwatch. I'm timing everyone. I'm timing you walking. You're slow." : "Next year, senpai. I'll have it next year. Will you come and watch?";
                if (seen(s, Beat.KANA_INVITE)) return dead >= 3 ? "Mum picks me up after practice now. In the car. With the doors locked. ...I still run, though." : "Fifty-nine point nine. That's what I need. Come and time me, senpai!";
                return null;
            }
            case DAISUKE -> {
                if (seen(s, Beat.KANA_RACE)) return joins(s, 0) >= 3 ? "She beat it. Don't tell her I'm pleased. I'm going to get a desk job somewhere and never run again." : "Next year she'll have it. I'll come back for it. Somebody has to hold the watch.";
                if (seen(s, Beat.KANA_INVITE) && joins(s, 0) > 0) return "You're the one who times Mizuno. Good. Make her start slower. She won't listen to me.";
                return null;
            }
            case ASUKA -> {
                if (seen(s, Beat.ASUKA_AFRAID)) return "Please, kouhai. Not here. Not where anyone can see.";
                if (seen(s, Beat.ASUKA_WARN)) return d >= Years.KYOTO_FROM - 3 && d < Years.KYOTO_FROM ? "Kyoto next week. I've never wanted to see a temple so badly." : "I didn't say anything to you, kouhai. Remember that.";
                if (seen(s, Beat.ASUKA_MEET)) return "Music room, after school. Don't talk, and don't stand at the window.";
                return null;
            }
            case YUKI -> {
                if (seen(s, Beat.ASUKA_AFRAID)) return "Asuka-senpai doesn't play any more. She just sits in the third years' room at lunch with her back to the door. Did something happen, senpai?";
                return null;
            }
            case MOMO -> {
                if (seen(s, Beat.MOMO_AFTER)) return "Mum's on days now! We had dinner together. At a table. ...Sorry. That's not interesting. Hello, senpai.";
                if (momoWalked(s)) return "Senpai! Thank you for the other night. I go home with the Ishikawa girls from the second floor now.";
                if (seen(s, Beat.MOMO_MEET)) return "Hello, senpai. The tunnel's not so bad in the day.";
                return null;
            }
            case SORA -> {
                if (d >= 12) return "Somebody keeps borrowing the same poetry books you borrowed, senpai. The day after you. I'm not allowed to say who. I don't know, anyway. It's on the cards, and the cards are just numbers.";
                return null;
            }
            case MISAKI -> {
                if (momoFound(s)) return "A first year. A first year, kouhai. If you know anything, you go to the police, not to me.";
                return null;
            }
            default -> {
                if (Years.year(index) == 1 && momoFound(s) && d <= momoToldOn(s) + 6) return "Senpai... did you hear about Momo? From 1-A? They found her by the canal. Nobody in our class lives in Minamidai now. Everyone's parents have been on the phone.";
                return null;
            }
        }
    }

    /** What's said in homeroom about the month in Minamidai. Null if nothing. */
    static String news(RunState s) {
        int told = momoToldOn(s);
        if (momoFound(s) && s.day == told + 1) return s.difficulty.ordinal() >= Difficulty.HARD.ordinal()
                ? "Some of you will have heard about the first year in Minamidai. The police will be in the building today. If anyone saw her yesterday evening, you go and talk to them. ...We'll leave it there."
                : "A first year was found on the canal path in Minamidai yesterday morning. She's in hospital, and she's going to be all right. Nobody walks through that tunnel on their own. I mean it.";
        if (has(s, BAG_NEWS) && s.day == Minamidai.bagDay(s) + 1) return "Somebody's school bag was pulled out of the canal in Minamidai. Our badge, no name. If it's yours, the police have... well. It's been left where it was, apparently, for now. Don't go and look.";
        return null;
    }

    // ------------------------------------------------------------------ nights

    /** For the morning: what happened in Minamidai in the night. Empty if nothing. */
    static String night(MinecraftServer server, RunState s) {
        if (s.devoted || Living.active(s) || Kept.on(s)) return "";
        int told = momoToldOn(s);
        if (told == s.day && has(s, MOMO_ALONE) && !momoFound(s)) {
            s.scenarios.add(MOMO_FOUND);
            s.markDirty();
            Shadow.saw(s, "She waited for Momo Kurata in the foot tunnel, because Momo had seen her from the landing, and told you.");
            Kokuhaku.LOG.info("YearsStory: Momo was found on the canal path");
            return s.difficulty.ordinal() >= Difficulty.HARD.ordinal()
                    ? "A first year from Minamidai didn't come home last night. They found her at dawn in the canal, under the footbridge. Momo Kurata, 1-A. Her shoes were on the path, side by side."
                    : "A first year from Minamidai was found at dawn on the canal path, cold and soaked through, and hasn't said a word since. Momo Kurata, 1-A. Her shoes were on the path, side by side.";
        }
        if (s.day == Minamidai.bagDay(s) && !has(s, BAG_NEWS)) {
            s.scenarios.add(BAG_NEWS);
            s.markDirty();
            return "Somebody walking a dog in Minamidai found a school bag in the canal. Your school's badge on it. Nobody's said whose.";
        }
        return "";
    }

    static void bagFound(RunState s) {
        s.scenarios.add(BAG_FOUND);
        s.markDirty();
    }

    static boolean bagWaiting(RunState s) {
        return has(s, BAG_NEWS) && !has(s, BAG_FOUND);
    }

    // ------------------------------------------------------------------ developer testing

    static void shot(ServerPlayerEntity p) {
        net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.send(p, com.kokuhaku.net.Net.SHOT, net.fabricmc.fabric.api.networking.v1.PacketByteBufs.empty());
    }

    /**
     * Developer testing only (KOKUHAKU_STAGE=kouhai): after school by the shoe lockers on each day one of them has
     * something to say, the beats in order, with screenshots; then an hour at the music club.
     */
    static void dev(ServerPlayerEntity p, RunState s) {
        Town town = RunManager.town();
        BlockPos foyer = town.graph.pos(town.place("foyer"));
        String only = System.getenv("KOKUHAKU_BEATS");
        int[][] days = {{2, 0}, {3, 1}, {4, 2}, {9, 3}, {10, 4}, {19, 5}, {25, 7}};
        List<int[]> list = new ArrayList<>();
        for (int[] d : days) if (only == null || only.contains(Beat.values()[d[1]].name())) list.add(d);
        devBeat(p, s, foyer, list, 0);
    }

    /**
     * Developer testing only (KOKUHAKU_STAGE=canal): the morning after the bag and after Momo, at dusk on the canal
     * path in Minamidai, walking down it to the bag and on to the flowers.
     */
    static void devCanal(ServerPlayerEntity p, RunState s) {
        s.day = Minamidai.bagDay(s) + 1;
        s.minute = Schedule.EVENING - 20;
        s.scenarios.add(BAG_NEWS);
        s.scenarios.add(MOMO_FOUND);
        s.scenarios.add(MOMO_ALONE);
        s.scenarios.add(MOMO_TOLD + s.day - 1);
        s.markDirty();
        ServerWorld world = p.getServerWorld();
        world.setTimeOfDay(Schedule.worldTime(s.day, s.minute));
        RunManager.sendState(p, s);
        Vec3d at = Weekends.ground(world, -801.5, 22, 72.5);
        if (at == null) at = new Vec3d(-801.5, 22, 72.5);
        p.teleport(world, at.x, at.y, at.z, 180f, 12f);
        RunManager.later(60, () -> devStroll(p, 0));
    }

    private static void devStroll(ServerPlayerEntity p, int t) {
        if (t == 10 || t == 90) shot(p);
        if (Talk.waiting(p)) {
            shot(p);
            RunManager.later(40, () -> {
                Talk.choose(p, 0);
                RunManager.later(60, () -> devStroll(p, 1000));
            });
            return;
        }
        if (p.getZ() < 46) {
            RunManager.later(30, () -> {
                p.networkHandler.requestTeleport(p.getX(), p.getY(), p.getZ(), 200f, 25f);
                RunManager.later(20, () -> {
                    shot(p);
                    Kokuhaku.LOG.info("CANAL done: notes {}", s(p).notes);
                });
            });
            return;
        }
        p.networkHandler.requestTeleport(p.getX(), p.getY(), p.getZ() - 0.12, 180f, 12f);
        RunManager.later(1, () -> devStroll(p, t + 1));
    }

    private static RunState s(ServerPlayerEntity p) {
        return RunManager.state(p.server);
    }

    private static void devBeat(ServerPlayerEntity p, RunState s, BlockPos foyer, List<int[]> list, int i) {
        if (i >= list.size()) {
            Kokuhaku.LOG.info("KOUHAI done: notes {}", s.notes);
            return;
        }
        int[] d = list.get(i);
        Beat b = Beat.values()[d[1]];
        s.day = d[0];
        s.minute = Schedule.AFTER_SCHOOL + 7;
        for (Beat earlier : Beat.values()) if (earlier.ordinal() < b.ordinal() && earlier != Beat.MOMO_AFTER) mark(s, earlier);
        if (b == Beat.KANA_RACE) for (int k = 1; k <= 3; k++) s.scenarios.add(CLUB + k);
        s.markDirty();
        p.getServerWorld().setTimeOfDay(Schedule.worldTime(s.day, s.minute));
        RunManager.sendState(p, s);
        Years.settle(p.server, s, RunManager.town());
        p.teleport(p.getServerWorld(), foyer.getX() + 0.5, foyer.getY(), foyer.getZ() + 0.5, 90f, 5f);
        Kokuhaku.LOG.info("KOUHAI {} on day {}", b, s.day);
        s.kouhaiOn = s.day;
        int before = meetings;
        RunManager.later(40, () -> {
            s.kouhaiOn = s.day;
            mark(s, b);
            play(p, s, b);
            devAwait(p, s, foyer, list, i, b, before, 0);
        });
    }

    /** Anything else that pops up first (a note in your pocket, flowers on a desk) gets answered until she's there. */
    private static void devAwait(ServerPlayerEntity p, RunState s, BlockPos foyer, List<int[]> list, int i, Beat b, int before, int waited) {
        if (meetings == before && waited < 20 * 60) {
            if (waited % 60 == 50 && Talk.waiting(p)) {
                Kokuhaku.LOG.info("KOUHAI answering something else first");
                Talk.choose(p, 0);
            }
            RunManager.later(10, () -> devAwait(p, s, foyer, list, i, b, before, waited + 10));
            return;
        }
        int shot = 20 * 6;
        boolean twoPages = b == Beat.MOMO_SAW || b == Beat.ASUKA_WARN || b == Beat.ASUKA_AFRAID;
        RunManager.later(shot, () -> shot(p));
        int next = shot + 40;
        if (twoPages) {
            RunManager.later(next, () -> Talk.choose(p, 0));
            RunManager.later(next + 120, () -> shot(p));
            next += 160;
        }
        if (b == Beat.MOMO_SAW && "walk".equals(System.getenv("KOKUHAKU_MOMO"))) {
            RunManager.later(next, () -> {
                Talk.choose(p, 0);
                TunnelWalk.devMomo(p, 0);
            });
            return;
        }
        RunManager.later(next, () -> {
            if (Talk.waiting(p)) Talk.choose(p, b == Beat.MOMO_SAW ? 1 : 0);
        });
        RunManager.later(next + 120, () -> {
            shot(p);
            if (Talk.waiting(p)) Talk.choose(p, 0);
        });
        RunManager.later(next + 200, () -> devBeat(p, s, foyer, list, i + 1));
    }
}
