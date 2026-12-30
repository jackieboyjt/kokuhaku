package com.kokuhaku.game;

import com.kokuhaku.Difficulty;
import com.kokuhaku.Kokuhaku;
import com.kokuhaku.game.Mystery.Clue;
import com.kokuhaku.world.town.Town;
import net.minecraft.block.Blocks;
import net.minecraft.block.CandleBlock;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * The month has a shape. Every week something changes that doesn't change back, so day 26 can't feel like
 * day 3 with higher stakes. The first week she notices you. The second, the first body: the whole school out on
 * the field the morning after, and candles by the doors a day or two later. The third, she knows you're looking
 * (and the figure starts hunting, Stalker). The fourth, the hunt: your spare key, and then nobody answering.
 */
final class Turning {
    private static final int NOTICED = 3, FIGURE = Stalker.HUNT_DAY, KNOWS = 17, QUESTIONS = 18, KEY = 22, WITNESS = 26;
    /** The vigil: by the front doors after school, until they're sent home. */
    private static final int VIGIL_FROM = Schedule.AFTER_SCHOOL + 10, VIGIL_TO = 17 * 60 + 20, CANDLES = 9, CANDLE_REACH = 4;
    private static final double SEEN_FROM = 60;

    private static int doneOn = 0;
    private static String title = "", line = "";
    private static final List<BlockPos> lit = new ArrayList<>();
    private static boolean toldVigil = false;

    private Turning() {
    }

    static void reset() {
        doneOn = 0;
        title = line = "";
        lit.clear();
        toldVigil = false;
    }

    /** Someone alive who still knows something you never asked them about. */
    private static int witness(RunState s) {
        for (Clue c : s.mystery().clues) {
            // Only someone who could tell you today, so her message is never a dead end.
            if (c.kind() == Mystery.Kind.TRAIT && c.witness() >= 0 && c.day() <= s.day && !s.found.contains(c.id()) && !s.burned.contains(c.id()) && !s.atScene.contains(c.id()) && !s.dead.contains(c.witness())) return c.witness();
        }
        return -1;
    }

    /** The night the first of them died, or 0. */
    private static int firstNight(RunState s) {
        int first = 0;
        for (int d : s.diedOn) if (d > 0 && (first == 0 || d < first)) first = d;
        return first;
    }

    private static int firstDead(RunState s) {
        int first = firstNight(s);
        for (int i = 0; i < s.diedOn.length; i++) if (first > 0 && s.diedOn[i] == first) return i;
        return -1;
    }

    private static boolean ordinary(RunState s) {
        return !s.devoted && !Living.active(s) && !Kept.on(s);
    }

    /** The morning after the first body, if there's school: everyone out on the field before homeroom. Not a Monday; that one's already there. */
    static boolean specialAssembly(RunState s) {
        int first = firstNight(s);
        return ordinary(s) && first > 0 && s.day == first + 1 && Schedule.isSchoolDay(s.day) && Schedule.weekday(s.day) != 0 && !SkiTrip.today(s);
    }

    /** Ticks the head's words take in {@link #assembled}: the card waits for them, so the two don't sit on top of each other. */
    static final int SPEECH_TICKS = 510;

    /** What the head says at it, as you'd see it from the lines. Says it; doesn't write anything down. */
    static String assemblyLine(RunState s) {
        int g = firstDead(s);
        String name = g < 0 ? "a girl in the second year" : Roster.get(g).name();
        String said = "The head reads out " + name + "'s name. A policeman stands by the podium with his cap under his arm.";
        int w = witness(s);
        if (w < 0) return said;
        return said + " " + Roster.get(w).firstName() + " keeps looking round at you.";
    }

    /** Somebody was out there to see it: whoever kept looking round goes in the bag. Once. */
    static void assemblyNote(RunState s) {
        int w = witness(s), g = firstDead(s);
        if (w < 0) return;
        String note = "At the assembly for " + Roster.get(Math.max(0, g)).firstName() + ", " + Roster.get(w).firstName() + " kept looking round at you, as if there was something to say.";
        if (s.notes.contains(note)) return;
        s.notes.add(note);
        s.markDirty();
    }

    /**
     * Out on the field with everyone, as the head speaks: the colour goes out of the morning, something low starts
     * under it, and what the head says comes a word at a time. Your eyes go to the podium. Then it all comes back.
     */
    static void assembled(ServerPlayerEntity p, RunState s, Vec3d podium) {
        int g = firstDead(s);
        String name = g < 0 ? "one of our second years" : Roster.get(g).name();
        boolean she = g < 0 || Roster.get(g).female();
        String found = switch (s.difficulty) {
            case EASY, MEDIUM -> "\"" + name + " was found at home this morning. " + (she ? "She" : "He") + " died in the night.\"";
            case HARD -> "\"" + name + " didn't come home last night. The police are looking for " + (she ? "her" : "him") + ".\"";
            case IMPOSSIBLE -> "\"" + name + " won't be coming back to school.\"";
        };
        Fx.to(p).lookAt(podium, 50, Fx.Ease.SMOOTH)
                .desaturate(0.6f, 520, 90).vignette(0.3f, 520)
                .at(70).subtitle("\"I'm afraid I have some very sad news.\"", 100, 0xFFD8D4D6)
                .at(180).subtitle(found, 150, 0xFFD8D4D6)
                .at(345).subtitle("\"If anyone saw anything, or knows anything at all, you come to me. Or to the officer here.\"", 160, 0xFFD8D4D6)
                .send();
        // The place's own sound keeps off the speech, and its fade after: it'd send silence over this every so often.
        Atmosphere.hold(p, 520 + 140);
        Sfx.drone(p, "drone_dread", 0.35f, 100);
        RunManager.later(520, () -> {
            if (!p.isDisconnected()) Sfx.drone(p, null, 0f, 140);
        });
    }

    /** Developer testing only (KOKUHAKU_STAGE=v2assembly): a first death last night, and the head's words where you stand. */
    static void devAssembly(ServerPlayerEntity p, RunState s) {
        if (firstDead(s) < 0) {
            int victim = -1;
            for (int g : Roster.active(Math.max(1, s.party.size()))) if (victim < 0 && g < Roster.GIRLS && !s.mystery().isYandere(g)) victim = g;
            if (victim >= 0) {
                s.dead.add(victim);
                s.diedOn[victim] = Math.max(1, s.day - 1);
                s.markDirty();
            }
        }
        String line = assemblyLine(s);
        assembled(p, s, p.getEyePos().add(p.getRotationVec(1f).multiply(12)));
        RunManager.later(SPEECH_TICKS, () -> {
            if (!p.isDisconnected()) RunManager.tell(p, "Special Assembly", line);
        });
        assemblyNote(s);
        Kokuhaku.LOG.info("Assembly (dev): {}", line);
    }

    /** A school day or two after the first body: candles by the front doors, and the year stays behind. */
    static boolean vigilDay(RunState s) {
        int first = firstNight(s);
        if (!ordinary(s) || first == 0) return false;
        for (int d = first + 2; d <= Schedule.DAYS; d++) {
            if (!Schedule.isSchoolDay(d) || d == SkiTrip.day(s) || d == Festival.DAY) continue;
            return s.day == d;
        }
        return false;
    }

    /** Out by the doors with everyone else, if it's on now. */
    static boolean vigil(RunState s) {
        return vigilDay(s) && s.minute >= VIGIL_FROM && s.minute < VIGIL_TO;
    }

    private static void happen(RunState s) {
        doneOn = s.day;
        title = line = "";
        if (specialAssembly(s)) {
            title = "Special Assembly";
            line = "Everyone's to go straight out to the sports field before homeroom. Nobody's saying why.";
            s.markDirty();
            return;
        }
        switch (s.day) {
            case NOTICED -> {
                title = "Noticed";
                line = "Your shoes were by the door this morning, side by side, the laces tucked in. You didn't leave them like that.";
                Shadow.saw(s, "She let herself in while you slept and put your shoes straight. She'd been wanting to for days.");
            }
            case FIGURE -> {
                title = "After Dark";
                line = "A notice on every lamp post: go straight home. Something's been seen on the streets, and it doesn't just stand there now.";
            }
            case KNOWS -> {
                // She knows you're looking. If you've found anything at all, she's read it too.
                if (s.found.size() <= 1) break;
                title = "She Knows";
                line = "Someone's been through your bag. Nothing's missing. Everything you've written down is there, in a different order.";
                Shadow.saw(s, "She went through your bag while you were out of the room. She wanted to know how close you were.");
            }
            case QUESTIONS -> {
                if (s.dead.isEmpty() || !Schedule.isSchoolDay(s.day)) break;
                title = "Questions";
                line = "There's a police car at the school gate all day. One at a time, girls from your class are called out of lessons. They come back and don't say anything.";
            }
            case KEY -> {
                title = "The Spare Key";
                line = "Your spare key's gone. Your door won't keep anyone out tonight, unless you've got a chain on it.";
                s.lockBrokenOn = s.day;
            }
            case WITNESS -> {
                title = "Nobody Answers";
                // On Impossible every clue counts, so nobody is marked for knowing one.
                int w = s.difficulty == Difficulty.IMPOSSIBLE ? -1 : witness(s);
                if (w < 0) {
                    line = "The police have stopped coming. Nobody at school says why.";
                    break;
                }
                String name = Roster.get(w).firstName();
                line = "A message from " + name + ": \"I have to tell you something. Today. It can't wait until tomorrow.\"";
                s.livingVictim = w;
                Shadow.saw(s, Roster.get(w).firstName() + " knew. She read that message before you did.");
            }
            default -> {
            }
        }
        s.markDirty();
    }

    static void morning(ServerPlayerEntity p, RunState s) {
        if (!ordinary(s) || s.day > Schedule.DAYS) return;
        if (doneOn != s.day) happen(s);
        if (!title.isEmpty()) RunManager.tell(p, title, line);
    }

    // ------------------------------------------------------------ the vigil

    static void minute(MinecraftServer server, RunState s, List<ServerPlayerEntity> living) {
        if (!vigilDay(s)) {
            putOut(server);
            toldVigil = false;
            return;
        }
        Town town = RunManager.town();
        int g = firstDead(s);
        if (town == null || g < 0) return;
        String name = Roster.get(g).firstName();
        // Somebody organises it in the class chat first thing.
        if (s.minute == Schedule.WAKE + 45) {
            List<Integer> could = new ArrayList<>();
            for (int i : Roster.active(s.party.size())) if (i != g && !s.dead.contains(i) && !s.caught.contains(i)) could.add(i);
            if (!could.isEmpty()) Phone.classPost(server, s, "for " + name.toLowerCase() + ". after school, by the front doors. bring a candle if you've got one", could.get(new Random(s.seed ^ s.day).nextInt(could.size())));
        }
        if (vigil(s)) {
            if (lit.isEmpty()) light(server.getOverworld(), s, town);
            if (!toldVigil) {
                BlockPos doors = town.graph.pos(town.foyer);
                for (ServerPlayerEntity p : living) {
                    if (p.getPos().squaredDistanceTo(Vec3d.ofBottomCenter(doors)) > SEEN_FROM * SEEN_FROM) continue;
                    toldVigil = true;
                    Zones.murmur(p, "Candles by the front doors, for " + name + ". Nearly everyone's stayed behind. Nobody's saying much.");
                }
            }
        } else if (s.minute >= VIGIL_TO) {
            putOut(server);
        }
    }

    /** Among the flowers by the doors, on the floor where there's room. */
    private static void light(ServerWorld world, RunState s, Town town) {
        BlockPos doors = town.graph.pos(town.foyer);
        List<BlockPos> floor = new ArrayList<>();
        for (BlockPos at : BlockPos.iterateOutwards(doors, CANDLE_REACH, 1, CANDLE_REACH)) {
            if (world.isAir(at) && RunManager.standable(world, at) && at.getManhattanDistance(doors) >= 2) floor.add(at.toImmutable());
        }
        // The same draw SchoolLife makes for the flowers, so a candle never stands where a bunch has been laid.
        Collections.shuffle(floor, new Random(s.seed));
        int flowers = Math.min(10, s.dead.size());
        for (int i = 0; i < CANDLES && flowers + i < floor.size(); i++) {
            BlockPos at = floor.get(flowers + i);
            var candle = (i % 3 == 0 ? Blocks.WHITE_CANDLE : i % 3 == 1 ? Blocks.CANDLE : Blocks.RED_CANDLE).getDefaultState().with(CandleBlock.CANDLES, 1 + i % 3).with(CandleBlock.LIT, true);
            world.setBlockState(at, candle);
            lit.add(at);
        }
        Kokuhaku.LOG.info("Vigil: {} candles lit by the doors", lit.size());
    }

    private static void putOut(MinecraftServer server) {
        if (lit.isEmpty()) return;
        ServerWorld world = server.getOverworld();
        for (BlockPos at : lit) if (world.getBlockState(at).getBlock() instanceof CandleBlock) world.setBlockState(at, Blocks.AIR.getDefaultState());
        lit.clear();
    }
}
