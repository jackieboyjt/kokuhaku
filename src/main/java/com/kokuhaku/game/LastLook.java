package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;

import java.util.List;

/**
 * Found her, together. Before the words, a moment for it to land: the picture
 * drains and narrows, it's very quiet, and they take her out past all of you.
 * She comes up out of the dark and looks at each of you, once. You see her eyes
 * for a moment, and then it's over. (Alone, it's the room, and she looks at you there.)
 */
final class LastLook {
    private static final int LENGTH = 170, SHAPE_AT = 36, SHAPE_TICKS = 84, EYES_AT = 118, DARK_AT = 128;
    /** The clock's held and nobody can name anyone else while it plays. */
    private static boolean playing = false;

    private LastLook() {
    }

    static boolean busy() {
        return playing;
    }

    static void clear() {
        playing = false;
    }

    /** Plays it to everyone, then the ending. girl is the last one named. */
    static void party(MinecraftServer server, RunState s, int girl, String ending) {
        playing = true;
        RunManager.holdClock(true);
        List<ServerPlayerEntity> all = List.copyOf(server.getPlayerManager().getPlayerList());
        Kokuhaku.LOG.info("Found her, together: her last look ({} watching)", all.size());
        for (ServerPlayerEntity p : all) Sfx.drone(p, null, 0f, 40);
        Fx.to(all).clearFirst()
                .barsIn(30).desaturate(0.7f, LENGTH + 20, 60)
                .sound("kokuhaku:v2.heartbeat_slow", 0.8f, 0.9f)
                .at(16).subtitle("They take her out past all of you.", 80)
                // She comes up out of the dark, not rushing. She has all the time in the world.
                .at(SHAPE_AT).face(girl, SHAPE_TICKS, Fx.Face.SILHOUETTE)
                .at(SHAPE_AT + 10).sound("kokuhaku:v2.her_lullaby", 0.35f, 0.9f)
                .at(SHAPE_AT + 40).subtitle("She looks at each of you. Once.", 70)
                // Her eyes, for a moment. She's smiling.
                .at(EYES_AT).face(girl, 4, Fx.Face.PLAIN).sound("kokuhaku:v2.sting_short", 0.7f, 0.7f)
                .at(DARK_AT).fadeOut(30, 0xFF000000, Fx.Ease.SMOOTH)
                .send();
        RunManager.later(LENGTH, () -> {
            playing = false;
            RunManager.releaseClock(s);
            if (s.status == RunState.Status.PLAYING) RunManager.endGame(server, s, ending);
        });
    }
}
