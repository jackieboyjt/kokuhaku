package com.kokuhaku.game;

import com.kokuhaku.ModSounds;
import net.minecraft.server.network.ServerPlayerEntity;

/**
 * What goes over the curfew scenes, on top of the camera: the bars coming in, your own heart, the breath
 * behind you, then the strike, the red, the ringing in your ears and the black. Timed to the cutscenes the
 * client already plays (client/Cutscene BAT and NIGHT), so the two land together.
 */
final class NightScenes {
    /** Where the client's bat cutscene has the hit and the black, as a fraction of it (Cutscene.BAT_HIT, BAT_FINISH). */
    private static final float BAT_HIT = 0.24f, BAT_FINISH = 0.86f;
    /** And the night one: the step behind you, then black (Cutscene.NIGHT_STEP, NIGHT_HIT). */
    private static final float NIGHT_STEP = 0.7f, NIGHT_HIT = 0.76f;

    private NightScenes() {
    }

    /**
     * The bat, as a film: the bars come in, your heart, her breath behind you, the slow half-turn, then the hit.
     * Red, the world shaking and draining, the ringing. Then black, held until whatever comes next is ready.
     */
    static void bat(ServerPlayerEntity p, int length) {
        if (Dread.gone(p)) return;
        int hit = Math.round(length * BAT_HIT), black = Math.round(length * BAT_FINISH);
        Fx.to(p).clearFirst()
                .barsIn(24)
                .vignette(0.55f, hit + 4)
                .sound(ModSounds.HEARTBEAT_SLOW, 0.8f, 1f)
                .at(12).sound(ModSounds.BREATH_CLOSE, 0.75f, 0.9f)
                .at(hit - 16).sound(ModSounds.WHISPER, 0.55f, 0.85f)
                // The strike.
                .at(hit).sound(ModSounds.STING_SLAM, 1f, 0.9f)
                .flash(0xFFB00010, 6)
                .shake(1.2f, 14)
                .glitch(0.5f, 5)
                .pulse(0.9f, black - hit)
                .desaturate(0.85f, black - hit + 10, 30)
                .at(hit + 3).sound(ModSounds.TINNITUS, 0.75f, 1f)
                .at(hit + 40).sound(ModSounds.HEARTBEAT_SLOW, 0.6f, 0.8f)
                // On the ground, and the light going.
                .at(black - 3).fadeOut(3)
                .sound(ModSounds.TINNITUS, 0.5f, 0.9f)
                .barsOut(10)
                .at(length + 2).fadeIn(24)
                .send();
    }

    /** Out in the open after curfew: the wrong quiet, your heart, a breath, a step, and black. */
    static void caughtInTheOpen(ServerPlayerEntity p, int length) {
        if (Dread.gone(p)) return;
        int step = Math.round(length * NIGHT_STEP), hit = Math.round(length * NIGHT_HIT);
        Fx.to(p).clearFirst()
                .letterbox(30, hit - 30, 1)
                .vignette(0.6f, hit)
                .at(10).sound(ModSounds.HEARTBEAT_FAST, 0.85f, 1f)
                .at(step / 2).sound(ModSounds.WHISPER, 0.5f, 0.9f)
                .at(step - 22).sound(ModSounds.BREATH_CLOSE, 0.9f, 0.85f)
                .at(hit).sound(ModSounds.STING_SHORT, 1f, 0.8f)
                .shake(0.9f, 8)
                .fadeOut(1)
                .sound(ModSounds.TINNITUS, 0.6f, 1f)
                .at(length + 2).fadeIn(24)
                .send();
    }

    /** The last minutes before curfew, still out: the steps behind you, and as it gets close, a breath with them. */
    static void curfewStep(ServerPlayerEntity p, RunState s, int minutesLeft) {
        if (Dread.gone(p)) return;
        // A breath with the steps, twice (each lasts most of three minutes' worth of steps), nearer the second time.
        if (minutesLeft == 4 || minutesLeft == 1) Sfx.behind(p, ModSounds.BREATH_CLOSE, 1.2 + minutesLeft * 0.6, minutesLeft == 1 ? 0.7f : 0.45f);
        if (minutesLeft <= 3 && Dread.week(s) >= 3) Fx.to(p).vignette(0.35f + (3 - minutesLeft) * 0.12f, 50).send();
        if (minutesLeft == 8) Sfx.heartbeat(p, false);
        if (minutesLeft == 2) Sfx.heartbeat(p, true);
    }
}
