package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.ModSounds;
import com.kokuhaku.world.town.Town;
import net.minecraft.server.network.ServerPlayerEntity;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * How the days open: the run's first morning, before it's light, and each morning's card (client.DayCard).
 * RunManager keeps when things happen; this is how they look and sound.
 */
public final class Scenes {
    /** Announcement styles for client.DayCard: the day's card, and the bigger one when a week turns. */
    public static final int DAY_CARD = 2, CHAPTER_CARD = 3;
    /** How long the opening holds the dark before the first morning, in ticks. */
    static final int INTRO_TICKS = 240;
    /** As client.Cutscene.INTRO: the night's text is the opening instead. */
    private static final String INTRO = "intro|";
    /** Where you are, a line at a time. The first line is the town's name; "!" is her colour. */
    private static final String OPENING = String.join("\n",
            "Chinetsu.",
            "A small town between the mountains and the sea.",
            "",
            "Someone in your class has been watching you.",
            "!For a long time now.");
    /** Whoever was in the party when the host pressed play, and hasn't had their opening yet. */
    private static final Set<UUID> introDue = new HashSet<>();

    private Scenes() {
    }

    /** The host pressed play: everyone starting the run gets the opening before their first morning. */
    static void runBegins(Collection<UUID> party) {
        introDue.clear();
        introDue.addAll(party);
    }

    /**
     * Before the first morning: the dark, where you are typed out on it, and her lullaby, faint, somewhere in the
     * house. Returns how long it holds back the waking scene, in ticks; 0 if there's no opening this time.
     */
    static int intro(ServerPlayerEntity p, RunState s, Town.Home home) {
        if (!introDue.remove(p.getUuid())) return 0;
        // She's already the start of it, in her house or in the room. And not in the middle of a developer's test.
        if (s.devoted || Living.active(s) || Kept.on(s)) return 0;
        String stage = System.getenv("KOKUHAKU_STAGE");
        if (System.getenv("KOKUHAKU_AUTOPLAY") != null && !"v2intro".equals(stage)) return 0;
        Kokuhaku.LOG.info("The opening, for {}", p.getGameProfile().getName());
        RunManager.sendCutscene(p, 2, home, INTRO_TICKS + 16, INTRO + OPENING);
        RunManager.later(30, () -> {
            if (!p.isDisconnected()) Sfx.near(p, ModSounds.HER_LULLABY, 0.16f, 1f);
        });
        return INTRO_TICKS;
    }

    /**
     * Waking, delay ticks from now: the colour comes back into the room as your eyes open, over the first
     * few seconds of the scene, as if you weren't quite awake yet.
     */
    static void wake(ServerPlayerEntity p, int delay) {
        Fx.to(p).at(delay).desaturate(0.85f, 140, 45).send();
    }

    /** Developer testing only: the opening and a waking, again. */
    static void devIntro(ServerPlayerEntity p) {
        introDue.add(p.getUuid());
    }

    /** Developer testing only: a week's card and a day's, as they'd come on the morning a week turns. */
    static void devCards(ServerPlayerEntity p, RunState s) {
        RunManager.announce(p, "The Fourth Week", "She has stopped hiding. She's hunting.", CHAPTER_CARD);
        RunManager.announce(p, "Day 22", "Monday  ·  8 days left", DAY_CARD);
        RunManager.later(300, () -> {
            if (p.isDisconnected()) return;
            RunManager.announce(p, "Day " + Schedule.DAYS, "Last day", DAY_CARD);
        });
    }
}
