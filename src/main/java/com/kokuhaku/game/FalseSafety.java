package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.ModSounds;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Your own bedroom, in the last week, the one place left that feels safe. The light goes out. Nothing happens for a
 * long time: no drone, no house noises, nothing. Then, right behind you, close enough to feel, someone breathes in
 * and says your name.
 *
 * If you turn round in time, there's a face, for a moment. If you don't, the light comes back on and the room's empty.
 * Once a run (twice on Insane, on different nights), week four only, never on top of anything else.
 */
final class FalseSafety {
    private static final int FROM_DAY = 22;
    /** Seconds stood in your room before it can happen, and a second's chance of it after that. */
    private static final int SETTLED = 8;
    private static final float CHANCE = 1f / 140f;
    /** The scene, in ticks: the dark, the creaks, the breath, how long you have to turn, the light back. */
    private static final int CREAK_1 = 70, CREAK_2 = 112, BREATH = 150, TURN_WINDOW = 60, BACK = 40;
    /** How far you have to have turned from where you were facing when she spoke. */
    private static final float TURNED = 110f;

    /** Seconds each player's been in their own room. */
    private static final Map<UUID, Integer> settled = new HashMap<>();
    private static final Set<UUID> playing = new HashSet<>();
    private static final Set<String> nights = new HashSet<>();

    private FalseSafety() {
    }

    static void clear() {
        // RunManager.onStarted lets go of everyone's busy itself.
        playing.clear();
        settled.clear();
        nights.clear();
    }

    static void check(ServerPlayerEntity p, RunState s) {
        UUID id = p.getUuid();
        if (playing.contains(id)) return;
        if (!SetPieces.inOwnBedroom(p, s) || !SetPieces.night(s) || !SetPieces.ordinaryNight(s)) {
            settled.remove(id);
            return;
        }
        int in = settled.merge(id, 1, Integer::sum);
        if (s.day < FROM_DAY || in < SETTLED || nights.contains(id + ":" + s.day)) return;
        int most = ScareDirector.insane(p) ? 2 : 1;
        if (SetPieces.count(p, s, "safety") >= most) return;
        if (!SetPieces.roll(p, s, CHANCE) || !ScareDirector.mayFire(p, s, ScareDirector.Kind.SET_PIECE)) return;
        start(p, s);
    }

    static void start(ServerPlayerEntity p, RunState s) {
        UUID id = p.getUuid();
        if (playing.contains(id) || SetPieces.gone(p)) return;
        playing.add(id);
        nights.add(id + ":" + s.day);
        SetPieces.markCount(p, s, "safety");
        RunManager.setBusy(p, true);
        ScareDirector.fired(p, ScareDirector.Kind.SET_PIECE);
        Kokuhaku.LOG.info("False safety: the light goes out on {}", p.getGameProfile().getName());
        boolean insane = ScareDirector.insane(p);

        // The light: a click up by the ceiling, and the room gone dark at once. Everything else falls silent.
        Sfx.at(p, SoundEvents.BLOCK_LEVER_CLICK, p.getEyePos().add(0, 1.2, 0), 0.8f, 0.55f);
        Fx.to(p).clearFirst().fadeTo(3, 0xF2000000, Fx.Ease.EXPO_OUT).send();
        Sfx.drone(p, null, 0f, 8);
        // Then the long wait. Something on the boards behind you, further, then nearer.
        step(p, CREAK_1, () -> Sfx.at(p, SoundEvents.BLOCK_WOOD_STEP, Sfx.behindOf(p, 3.2).subtract(0, 1.4, 0), 0.22f, 0.7f));
        step(p, CREAK_2, () -> Sfx.at(p, SoundEvents.BLOCK_WOOD_STEP, Sfx.behindOf(p, 1.6).subtract(0, 1.4, 0), 0.32f, 0.65f));
        if (insane) step(p, CREAK_1 - 30, () -> Sfx.heartbeat(p, false));
        step(p, BREATH, () -> {
            Vec3d at = Sfx.behindOf(p, 0.55);
            Sfx.at(p, ModSounds.BREATH_CLOSE, at, 1f, 0.95f);
            Sfx.at(p, ModSounds.WHISPER, at, 1f, 0.85f);
            String name = p.getGameProfile().getName();
            Fx.to(p).hold(8).subtitle("\"" + name + ".\"", 70, 0xFFF08098).vignette(0.45f, TURN_WINDOW + 30).send();
            watchForTurn(p, s, p.getYaw(), 0);
        });
    }

    /** Runs later, unless they've gone or a real scene has started (bed, say), in which case it stops there. */
    private static void step(ServerPlayerEntity p, int delay, Runnable then) {
        RunManager.later(delay, () -> {
            if (!playing.contains(p.getUuid())) return;
            if (interrupted(p)) return;
            then.run();
        });
    }

    /** Gone, or something bigger has the screen: the dark lifts off whatever's there now, and it's over. */
    private static boolean interrupted(ServerPlayerEntity p) {
        if (!SetPieces.gone(p) && !RunManager.scenePlaying()) return false;
        if (!p.isDisconnected()) Fx.to(p).fadeIn(10).send();
        end(p);
        return true;
    }

    /** Every other tick after she speaks: have they turned round? */
    private static void watchForTurn(ServerPlayerEntity p, RunState s, float yawThen, int waited) {
        if (!playing.contains(p.getUuid()) || interrupted(p)) return;
        if (Math.abs(MathHelper.wrapDegrees(p.getYaw() - yawThen)) >= TURNED) {
            // She's right there, for a moment.
            Kokuhaku.LOG.info("False safety: {} turned round", p.getGameProfile().getName());
            // The dark lifts for the face, which brings its own.
            SetPieces.face(Fx.to(p).clearFirst().sound(ModSounds.STING_SLAM, 1f, 1f), s, 10).shake(0.8f, 10).flash(0xFFB00010, 4).pulse(0.6f, 40)
                    .hold(10).fadeOut(1).hold(14).sound("minecraft:block.lever.click", 0.8f, 0.6f).fadeIn(30).send();
            step(p, 60, () -> end(p));
            return;
        }
        if (waited >= TURN_WINDOW) {
            // They didn't. The light comes back, and there's nobody.
            Fx.to(p).sound("minecraft:block.lever.click", 0.8f, 0.65f).fadeIn(BACK, Fx.Ease.SMOOTH).send();
            step(p, BACK + 30, () -> {
                Sfx.heartbeat(p, true);
                end(p);
            });
            return;
        }
        RunManager.later(2, () -> watchForTurn(p, s, yawThen, waited + 2));
    }

    private static void end(ServerPlayerEntity p) {
        if (!playing.remove(p.getUuid())) return;
        RunManager.setBusy(p, false);
    }
}
