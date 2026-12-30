package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.ModSounds;
import net.minecraft.server.network.ServerPlayerEntity;

import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Just after a big scare, when you've let your breath out: the picture freezes. The sound stops. The window says it's
 * not responding, and Windows asks whether to close it. Three seconds of that, and then a face through all of it, and
 * you're back in the game.
 *
 * At most once a run for each player, never on Calm, not in the first week (the first few days on Insane), and only
 * sometimes even then: more likely on Insane, on a harder difficulty and later in the month. The client draws the
 * frozen frame and the dialog (client.insane.CrashScreen); the face comes from here, on the server's clock.
 */
final class FakeCrash {
    private static final int FROM_DAY = 8, FROM_DAY_INSANE = 5;
    /** Ticks from the crash starting to the face: the freeze, the not responding, three seconds of the dialog. */
    static final int FACE_AT = 100;
    /** After the scare's over, wait this long (and up to this much more) with nothing going on. */
    private static final int SETTLE = 50, SETTLE_MORE = 50;
    /** Give up if nothing's been quiet for this long. */
    private static final int GIVE_UP = 2400;

    private static final class Pending {
        final int settleFor, day;
        int waited = 0, quiet = 0;

        Pending(int settleFor, int day) {
            this.settleFor = settleFor;
            this.day = day;
        }
    }

    private static final Map<UUID, Pending> pending = new HashMap<>();
    /** Who's in one now, each with its own token, so a crash that was called off can't fire another one's face. */
    private static final Map<UUID, Object> playing = new HashMap<>();

    private FakeCrash() {
    }

    static void clear() {
        pending.clear();
        playing.clear();
    }

    /** A big scare has just played on this player. Maybe, once it's over, the game seems to give out. */
    static void afterBigScare(ServerPlayerEntity p, RunState s) {
        if (ScareDirector.calm(p) || pending.containsKey(p.getUuid()) || playing.containsKey(p.getUuid())) return;
        boolean insane = ScareDirector.insane(p);
        if (s.day < (insane ? FROM_DAY_INSANE : FROM_DAY) || s.day > Schedule.DAYS || SetPieces.done(p, s, "crash")) return;
        float chance = (insane ? 0.55f : 0.25f) * (0.8f + 0.2f * s.difficulty.ordinal()) * (ScareDirector.week(s) >= 4 ? 1.5f : 1f);
        if (SetPieces.RANDOM.nextFloat() >= Math.min(0.95f, chance)) return;
        pending.put(p.getUuid(), new Pending(SETTLE + SetPieces.RANDOM.nextInt(SETTLE_MORE), s.day));
        Kokuhaku.LOG.info("Fake crash: waiting for {} to settle", p.getGameProfile().getName());
    }

    static void tick(RunState s, List<ServerPlayerEntity> living, int ticks) {
        if (pending.isEmpty() || ticks % 5 != 0) return;
        Iterator<Map.Entry<UUID, Pending>> it = pending.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, Pending> e = it.next();
            Pending w = e.getValue();
            w.waited += 5;
            ServerPlayerEntity p = null;
            for (ServerPlayerEntity q : living) if (q.getUuid().equals(e.getKey())) p = q;
            boolean home = p != null && RunManager.isHomeNow(p, s);
            // Never into the next day, and never out of doors once curfew's come: she'd be taking them.
            if (p == null || SetPieces.gone(p) || RunManager.isOut(p) || w.waited > GIVE_UP || s.status != RunState.Status.PLAYING
                    || s.day != w.day || !home && s.minute >= RunManager.curfewOf(s)) {
                it.remove();
                continue;
            }
            // Not while running from her either (a frozen screen would cost them the run), or in her other scares at home,
            // or out of doors with curfew about to come: they'd be stood frozen while it did.
            boolean quiet = !RunManager.inScene(p) && !Talk.waiting(p) && !RunManager.inLesson(p) && !Chase.active(p) && !NightTrail.active(p)
                    && !Outage.hunting(p) && !InTheHouse.active(p) && !WindowFace.watching(p) && (home || s.minute < RunManager.curfewOf(s) - 5);
            w.quiet = quiet ? w.quiet + 5 : 0;
            if (w.quiet < w.settleFor) continue;
            it.remove();
            fire(p, s);
        }
    }

    /** Now. */
    static void fire(ServerPlayerEntity p, RunState s) {
        if (SetPieces.gone(p) || playing.containsKey(p.getUuid())) return;
        SetPieces.markDone(p, s, "crash");
        Object token = new Object();
        playing.put(p.getUuid(), token);
        RunManager.setBusy(p, true);
        Kokuhaku.LOG.info("Fake crash on {}", p.getGameProfile().getName());
        SetPieces.send(p, SetPieces.CRASH, buf -> buf.writeVarInt(FACE_AT));
        ScareDirector.fired(p, ScareDirector.Kind.SET_PIECE);
        RunManager.later(FACE_AT, () -> {
            // Called off: the client had a menu open and never showed it.
            if (playing.get(p.getUuid()) != token) return;
            // Taken, or a death or another scene started over it: no face, it would wipe what's on their screen now.
            if (SetPieces.gone(p) || RunManager.isOut(p) || RunManager.isGhost(p) || s.status != RunState.Status.PLAYING
                    || RunManager.scenePlaying() || Chase.active(p)) {
                end(p);
                return;
            }
            SetPieces.face(Fx.to(p).clearFirst().sound(ModSounds.STING_SCREECH, 1f, 1f).sound(ModSounds.STATIC_BURST, 0.8f, 0.7f), s, 22)
                    .shake(1f, 18).glitch(0.8f, 8).flash(0xFFB00010, 5).pulse(0.8f, 60)
                    .hold(22).fadeOut(1).hold(8).fadeIn(24).send();
        });
        RunManager.later(FACE_AT + 60, () -> {
            if (playing.get(p.getUuid()) == token) end(p);
        });
    }

    /** The client had a menu open, so there was no crash: no face either, and it may happen another time. */
    static void couldNot(ServerPlayerEntity p, RunState s) {
        if (!playing.containsKey(p.getUuid())) return;
        end(p);
        SetPieces.unmark(p, s, "crash");
        Kokuhaku.LOG.info("Fake crash on {}: a menu was open, so not this time", p.getGameProfile().getName());
    }

    /** Taken, or gone to bed: nothing waiting fires, and one that's playing stops without its face. */
    static void cancel(ServerPlayerEntity p) {
        pending.remove(p.getUuid());
        end(p);
    }

    /** Bedtime: a crash waiting for a quiet moment never lasts the night. */
    static void cancelPending() {
        pending.clear();
    }

    private static void end(ServerPlayerEntity p) {
        if (playing.remove(p.getUuid()) == null) return;
        RunManager.setBusy(p, false);
    }
}
