package com.kokuhaku.game;

import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * What her night scares share: how hard they're allowed to hit, by the week and the difficulty, and the
 * spacing between one and the next, so they never come stacked on top of each other. The first week
 * hardly anything; by the last, she doesn't leave you alone for long.
 */
final class Dread {
    /** At least this long between one of the big night scares and the next, for the same player, by week. */
    private static final int[] GAP = {20 * 60 * 8, 20 * 60 * 5, 20 * 60 * 3, 20 * 60 * 2};
    /** How much harder (or softer) it all is, by difficulty. */
    private static final float[] BY_DIFFICULTY = {0.7f, 0.85f, 1f, 1.2f};

    /** Server tick each player's last big scare finished, or will. */
    private static final Map<UUID, Long> last = new HashMap<>();

    private Dread() {
    }

    static void clear() {
        last.clear();
    }

    /** The week of the month, 1 to 4 (the last couple of days count as the fourth). */
    static int week(RunState s) {
        return MathHelper.clamp((s.day - 1) / 7 + 1, 1, 4);
    }

    /** 0.7 on Easy up to 1.2 on the hardest. */
    static float difficulty(RunState s) {
        return BY_DIFFICULTY[MathHelper.clamp(s.difficulty.ordinal(), 0, BY_DIFFICULTY.length - 1)];
    }

    /** A chance, scaled: one number for each week, times the difficulty, never more than 0.95. */
    static float chance(RunState s, float... byWeek) {
        float base = byWeek[Math.min(byWeek.length, week(s)) - 1];
        return Math.min(0.95f, base * difficulty(s));
    }

    /** Whether this player's due another big scare: the quiet after the last one is over, and the gap for the week. */
    static boolean ready(ServerPlayerEntity p, RunState s) {
        if (gone(p) || RunManager.hushed(p)) return false;
        // The director's scares (the face at the window, the fake crash...) count too: one clock between them.
        if (!ScareDirector.gapOver(p, s, ScareDirector.Kind.JUMPSCARE)) return false;
        Long at = last.get(p.getUuid());
        return at == null || now(p) - at >= GAP[week(s) - 1] || now(p) < at - 20L * 60 * 60;
    }

    /** A big scare is happening to this player for the next forTicks: nothing else comes for a while after. */
    static void mark(ServerPlayerEntity p, int forTicks) {
        mark(p, forTicks, ScareDirector.Kind.JUMPSCARE);
    }

    /** The same, telling the director what size of scare it was, so its own pacing and budget count it. */
    static void mark(ServerPlayerEntity p, int forTicks, ScareDirector.Kind kind) {
        if (gone(p)) return;
        Long was = last.get(p.getUuid());
        // Only once a scare: a mark made in the middle of one that's still running (a later stage of it) isn't a new one.
        if (was == null || was <= now(p)) {
            ScareDirector.note(p, kind);
            RunState s = RunManager.state(p.server);
            com.kokuhaku.Kokuhaku.LOG.info("Night scare: {} on {} (day {})", kind, p.getGameProfile().getName(), s == null ? -1 : s.day);
        }
        last.put(p.getUuid(), now(p) + Math.max(0, forTicks));
        RunManager.hush(p, forTicks);
    }

    /** One of the director's scares has just played: the gap before the next night scare counts from now. */
    static void noteExternal(ServerPlayerEntity p) {
        if (gone(p)) return;
        last.merge(p.getUuid(), now(p), Math::max);
    }

    static long now(ServerPlayerEntity p) {
        return p.server == null ? 0 : p.server.getTicks();
    }

    /** Left the game, or been replaced (a respawn): nothing more should be done to this one. */
    static boolean gone(ServerPlayerEntity p) {
        return p == null || p.isRemoved() || p.isDisconnected();
    }

    /** Later, if they're still here to have it. */
    static void later(ServerPlayerEntity p, int ticks, Runnable then) {
        RunManager.later(ticks, () -> {
            if (!gone(p)) then.run();
        });
    }

    /** Just to one side of them, level with their head: where someone lying next to you would breathe. */
    static Vec3d beside(ServerPlayerEntity p, double distance, boolean right) {
        float yaw = (p.getYaw() + (right ? 90f : -90f)) * MathHelper.RADIANS_PER_DEGREE;
        return p.getEyePos().add(-MathHelper.sin(yaw) * distance, 0, MathHelper.cos(yaw) * distance);
    }
}
