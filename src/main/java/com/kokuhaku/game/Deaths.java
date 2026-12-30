package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import net.minecraft.server.network.ServerPlayerEntity;

import java.util.List;
import java.util.Random;

/**
 * How it feels when she gets you, laid over the scenes that already show it: the
 * picture narrows to bars and drains of colour, your heart is all you can hear,
 * and her face is there for a moment before the hit. Then black, the ringing in
 * your ears, and one line, typed out in the dark, before the hall.
 *
 * Early in the month it's quick and almost kind. By the last week, or on the
 * harder settings, it's her mouth and not just her face, and it doesn't stop
 * when you're down. While friends are still out there you only ever see her
 * shape, never who she is. Everything goes to that one player alone.
 */
final class Deaths {
    /** Why it happened, for the line in the dark. */
    enum Cause { CAUGHT, CURFEW, NIGHT, DAY_31, THIRD_STRIKE, ANSWERED, CARRIED, ROAD }

    private static final Random RANDOM = new Random();
    private static final int BLACK = 0xFF000000, EPITAPH = 0xFFD8CCD0;
    /** Where the scenes hit, in ticks: the bat at 0.24 of 220, the dark at 0.76 of 170, the car at 0.16 of 70. */
    private static final int BAT_LENGTH = 220, BAT_HIT = 53, BAT_DOWN = 189;
    private static final int NIGHT_LENGTH = 170, NIGHT_HIT = 129;
    private static final int CAR_HIT = 11;
    /** How long the line has in the dark before the hall comes up. */
    private static final int EPITAPH_TICKS = 90;

    private Deaths() {
    }

    /** 0 the first week, 3 the last, and one more on Hard or Impossible. */
    static int dread(RunState s) {
        int week = Math.max(0, Math.min(3, (s.day - 1) / 7));
        return week + (s.difficulty.ordinal() >= 2 ? 1 : 0);
    }

    private static Fx.Face face(RunState s, boolean masked) {
        if (masked) return Fx.Face.SILHOUETTE;
        return dread(s) >= 3 ? Fx.Face.MOUTH : Fx.Face.PLAIN;
    }

    /** The bat, from behind: over the BAT scene. */
    static void bat(ServerPlayerEntity p, RunState s, boolean masked, Cause why) {
        int skin = s.freeYandere(), dread = dread(s);
        Kokuhaku.LOG.info("Death: the bat ({}, dread {})", why, dread);
        Sfx.drone(p, null, 0f, 30);
        Fx fx = Fx.to(p).clearFirst()
                .barsIn(28).desaturate(0.45f + 0.1f * dread, BAT_LENGTH + 40, 40).vignette(0.55f, BAT_HIT, 0x100004, 0f)
                .sound("kokuhaku:v2.heartbeat_fast", 0.9f, 1f)
                .at(22).sound("kokuhaku:v2.breath_close", 0.8f, 0.9f)
                // She's right there as you half turn. Just long enough to know it was her.
                .at(BAT_HIT - 4).face(skin, 5, face(s, masked)).sound("kokuhaku:v2.sting_slam", 1f, 1f).shake(1f, 12)
                .at(BAT_HIT).glitch(0.4f + 0.1f * dread, 5).pulse(0.9f, 90)
                .at(BAT_HIT + 2).sound("kokuhaku:v2.tinnitus", 0.75f, 1f);
        // Later in the month, she isn't finished when you're down.
        if (dread >= 2) fx.at(BAT_DOWN - 18).face(skin, 4, face(s, masked)).sound("kokuhaku:v2.static_burst", 0.7f, 0.8f).noise(0.6f, 6);
        // The third strike goes straight on to her room (which wakes from black, and has its own words after): only the
        // black here, held till the room takes it off. The line in the dark would be typed over her room.
        if (why == Cause.THIRD_STRIKE) fx.at(BAT_DOWN).fadeOut(2, BLACK).send();
        else epitaph(fx, BAT_DOWN, line(s, why));
    }

    /** Out in the open: you look left, you look right, and it all goes black. Over the NIGHT scene. */
    static void night(ServerPlayerEntity p, RunState s, boolean masked, Cause why) {
        int skin = s.freeYandere(), dread = dread(s);
        Kokuhaku.LOG.info("Death: in the dark ({}, dread {})", why, dread);
        Sfx.drone(p, null, 0f, 30);
        Fx fx = Fx.to(p).clearFirst()
                .barsIn(30).desaturate(0.5f + 0.1f * dread, NIGHT_LENGTH + 40, 50).vignette(0.6f, NIGHT_HIT, 0x050008, 0.8f)
                .sound("kokuhaku:v2.heartbeat_slow", 0.8f, 1f)
                .at(48).sound("kokuhaku:v2.whisper", 0.7f, 1f)
                .at(96).sound("kokuhaku:v2.heartbeat_fast", 1f, 1f)
                .at(NIGHT_HIT - 4).face(skin, 6, face(s, masked)).sound("kokuhaku:v2.sting_slam", 1f, 1f).shake(1f, 10)
                .at(NIGHT_HIT + 2).sound("kokuhaku:v2.tinnitus", 0.75f, 1f);
        if (dread >= 3) fx.at(NIGHT_HIT).glitch(0.6f, 6);
        epitaph(fx, NIGHT_HIT + 2, line(s, why));
    }

    /** No scene to lay it over: she's simply there, and then nothing. The hall comes up out of the black. */
    static void snatched(ServerPlayerEntity p, RunState s, boolean masked, Cause why) {
        int skin = s.freeYandere(), dread = dread(s);
        Kokuhaku.LOG.info("Death: snatched ({}, dread {})", why, dread);
        Sfx.drone(p, null, 0f, 20);
        Fx fx = Fx.to(p).clearFirst()
                .face(skin, 7, face(s, masked)).sound("kokuhaku:v2.sting_slam", 1f, 1f).shake(1f, 10).flash(0xFFB00010, 3)
                .at(2).glitch(0.4f + 0.1f * dread, 5)
                .at(6).sound("kokuhaku:v2.tinnitus", 0.75f, 1f);
        epitaph(fx, 6, line(s, why));
    }

    /**
     * The car or the train: the colour going out of everything. The sting and the ringing after the hit are the
     * scene's own (client Cutscene CAR), which plays them whether you live or not: played here too, they doubled.
     */
    static void road(ServerPlayerEntity p) {
        Sfx.drone(p, null, 0f, 10);
        Fx.to(p).at(CAR_HIT).desaturate(0.8f, 70, 20).send();
    }

    /** Black from black, the line typed into it, the bars away, and then the picture back for the hall. */
    private static void epitaph(Fx fx, int from, String line) {
        fx.at(from).fadeOut(2, BLACK)
                .at(from + 14).subtitle(line, EPITAPH_TICKS, EPITAPH)
                .at(from + EPITAPH_TICKS - 10).barsOut(24)
                .at(from + EPITAPH_TICKS + 4).fadeIn(36, Fx.Ease.SMOOTH)
                .send();
    }

    private static String line(RunState s, Cause why) {
        List<String> lines = switch (why) {
            case CAUGHT -> List.of("A hand on your shoulder. You knew whose.",
                    "You ran. She never needed to.",
                    "You shouldn't have been out there on your own.");
            case CURFEW -> List.of("You should have been home by " + Schedule.clock(RunManager.curfewOf(s)) + ".",
                    "Out after dark. She'd asked you so nicely.",
                    "Nobody saw. Nobody was meant to.");
            case NIGHT -> List.of("You looked left. You looked right.",
                    "The street was empty. Then it wasn't.",
                    "Out after dark. She'd asked you so nicely.");
            case DAY_31 -> List.of("The thirty-first. She'd been so patient.",
                    "A whole month. She never once lost her temper.",
                    "It was always going to be today.");
            case THIRD_STRIKE -> List.of("Three times. She said there wouldn't be a fourth.",
                    "She gave you every chance. She counted them.",
                    "You were told the rules.");
            case ANSWERED -> List.of("You answered. She only wanted to know you were awake.",
                    "The door was never the problem. Your voice was.");
            case CARRIED -> List.of("Nobody heard a thing.",
                    "She's stronger than she looks. Everyone says so, afterwards.",
                    "The house was quiet again by morning.");
            case ROAD -> List.of("You didn't look.");
        };
        return lines.get(RANDOM.nextInt(lines.size()));
    }

    /** Developer testing only (KOKUHAKU_STAGE=v2deaths): each overlay on its own, ten seconds apart, with no dying. */
    static void dev(ServerPlayerEntity p, RunState s) {
        Kokuhaku.LOG.info("Deaths: the bat overlay");
        bat(p, s, false, Cause.CAUGHT);
        RunManager.later(BAT_DOWN + EPITAPH_TICKS + 80, () -> {
            if (p.isRemoved()) return;
            Kokuhaku.LOG.info("Deaths: the dark overlay");
            night(p, s, false, Cause.NIGHT);
        });
        RunManager.later(BAT_DOWN + NIGHT_HIT + 2 * EPITAPH_TICKS + 200, () -> {
            if (p.isRemoved()) return;
            Kokuhaku.LOG.info("Deaths: snatched");
            snatched(p, s, false, Cause.CARRIED);
        });
        RunManager.later(BAT_DOWN + NIGHT_HIT + 3 * EPITAPH_TICKS + 320, () -> {
            if (p.isRemoved()) return;
            Kokuhaku.LOG.info("Deaths: masked, as a party would see her");
            snatched(p, s, true, Cause.ANSWERED);
        });
    }
}
