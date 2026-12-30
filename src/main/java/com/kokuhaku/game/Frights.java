package com.kokuhaku.game;

import com.kokuhaku.ModSounds;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

/**
 * The pieces the scares out of town are built from, so the woods, the fields, the tunnel and the snow all frighten
 * you the same way: something whispered just behind you before anything's there, the picture going to static as she
 * gets close, your heart, and once in a while, at the very end, her face. Everything on screen goes through Fx, which
 * keeps to the player's scare and photosensitivity settings.
 *
 * How hard it all hits grows over the month, and with the difficulty: the first week is only ever a hint.
 */
final class Frights {
    private Frights() {
    }

    /** How hard things hit now, about 0.55 in the first week on Easy to 1.3 at the end on Impossible. */
    static float strength(RunState s) {
        return MathHelper.clamp(0.55f + Atmosphere.week(s) * 0.15f + s.difficulty.ordinal() * 0.06f, 0.5f, 1.3f);
    }

    /** The month's far enough on for the worst of it. */
    static boolean late(RunState s) {
        return Atmosphere.week(s) >= 2;
    }

    /** Someone breathing a word just behind you. Nothing there yet. */
    static void whisper(ServerPlayerEntity p) {
        if (p == null || p.isDisconnected()) return;
        Sfx.whisper(p);
    }

    /** The picture breaking up, for a moment: she's close. */
    static void crackle(ServerPlayerEntity p, RunState s, float how) {
        if (p == null || p.isDisconnected()) return;
        float k = MathHelper.clamp(how * strength(s), 0.05f, 1f);
        Fx.to(p).noise(0.2f + 0.4f * k, 6 + (int) (8 * k)).sound(ModSounds.STATIC_BURST, 0.25f + 0.35f * k, 0.9f + 0.2f * k).send();
    }

    /** The edges of your sight going dark, and your heart in your ears. */
    static void closing(ServerPlayerEntity p, RunState s, float how, int ticks) {
        if (p == null || p.isDisconnected()) return;
        float k = MathHelper.clamp(how * strength(s), 0f, 1f);
        Fx.to(p).vignette(0.25f + 0.55f * k, ticks, 0x0A0000, 0.6f + 1.2f * k).send();
        Sfx.heartbeat(p, k > 0.55f);
    }

    /**
     * A hand on your shoulder: breath at your ear, your head turned round to see, and her, right there, for a
     * moment. Then black, and nothing behind you. The line is said once the picture's back.
     */
    static void spunRound(ServerPlayerEntity p, RunState s, String after) {
        if (p == null || p.isDisconnected()) return;
        Sfx.behind(p, ModSounds.BREATH_CLOSE, 0.7, 1f);
        Vec3d behind = Sfx.behindOf(p, 3).subtract(0, 0.15, 0);
        float k = strength(s);
        int[] f = SetPieces.face(s);
        Fx.to(p).vignette(0.6f, 40, 0x000000, 0f)
                .hold(16).lookAt(behind, 7, Fx.Ease.EXPO_IN)
                .hold(7).sound(ModSounds.STING_SLAM, 1f, 1f).face(f[0], 12 + (int) (6 * k), SetPieces.faceStyle(f))
                .shake(0.7f + 0.3f * k, 14).glitch(0.4f + 0.4f * k, 8).flash(0xFFB00010, 4).pulse(0.7f, 36)
                .hold(12 + (int) (6 * k)).fadeOut(1).hold(10).sound(ModSounds.TINNITUS, 0.5f, 1f).fadeIn(26)
                .send();
        if (after != null) RunManager.later(60, () -> {
            if (!p.isDisconnected()) Zones.murmur(p, after);
        });
    }

    /** Her, for a heartbeat, before whatever comes next: the sting and the face and the picture tearing. */
    static void face(ServerPlayerEntity p, RunState s, int ticks) {
        if (p == null || p.isDisconnected()) return;
        float k = strength(s);
        int[] f = SetPieces.face(s);
        Fx.to(p).sound(ModSounds.STING_SLAM, 1f, 1f).face(f[0], ticks, SetPieces.faceStyle(f)).shake(0.6f + 0.4f * k, ticks)
                .glitch(0.5f * k, 6).flash(0xFFB00010, 4).pulse(0.8f, 30).send();
    }

    private static final int FACE_BEFORE_GRAB = 10;

    /**
     * Her face first, and only then her arms, so the face is gone before you have to fight her off. With a spray
     * you don't get the face at all: you spray behind you without looking, which is the point.
     */
    static void faceThenGrab(ServerPlayerEntity p, RunState s) {
        if (p == null || p.isDisconnected()) return;
        if (s.sprays > 0) {
            Grab.start(p, s);
            return;
        }
        float k = strength(s);
        // Nothing else may start on you in the beat between the face and the arms.
        RunManager.setBusy(p, true);
        int[] f = SetPieces.face(s);
        Fx.to(p).sound(ModSounds.STING_SLAM, 1f, 1f).face(f[0], FACE_BEFORE_GRAB, SetPieces.faceStyle(f))
                .shake(0.6f + 0.4f * k, FACE_BEFORE_GRAB).glitch(0.5f * k, 6).flash(0xFFB00010, 4)
                .pulse(0.8f, FACE_BEFORE_GRAB).send();
        RunManager.later(FACE_BEFORE_GRAB, () -> {
            RunManager.setBusy(p, false);
            if (p.isDisconnected() || p.isRemoved() || RunManager.isOut(p) || s.status != RunState.Status.PLAYING) return;
            Grab.start(p, s);
        });
    }
}
