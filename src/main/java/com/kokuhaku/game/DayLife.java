package com.kokuhaku.game;

import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.Vec3d;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The joins between the ordinary parts of a day, so none of them jolts: time spent on something passes in a soft
 * dip to black rather than the sky jumping, getting somewhere far out has a moment's title to it, and paying for
 * something sounds like paying for something.
 */
final class DayLife {
    /** The dip for time going by: out, held while the clock runs on, and back. In ticks. */
    private static final int OUT = 14, HOLD = 20, IN = 26;
    /** How far into the hold whatever comes after is shown, so it's there as the picture comes back. */
    private static final int THEN_AT = 16;
    /** The quickest spell of time that gets a dip: shorter than this, the sky hardly moves. */
    private static final int DIP_FROM = 10;
    /** Arriving somewhere: bars in, held, out; the title's on screen a little longer than the bars. */
    private static final int BARS_IN = 20, BARS_HOLD = 70, BARS_OUT = 24, TITLE = 96;

    /** Who's had which arrival today, so a place is only titled the first time. */
    private static final Set<String> arrived = new HashSet<>();
    private static long arrivedOn = 0L;
    /** Who's in a dip, and the server tick it ends on. A tick rather than a flag, so a reset mid-dip can't leave anyone stuck. */
    private static final Map<UUID, Long> dipUntil = new HashMap<>();

    private DayLife() {
    }

    /** A new world: the server's ticks start again from nothing, so a dip from the last one mustn't hang over this. */
    static void clear() {
        dipUntil.clear();
        arrived.clear();
        arrivedOn = 0L;
    }

    /**
     * Time spent on something, then whatever comes of it. On your own the clock's yours: the screen goes down, the
     * minutes go by while it's dark ("Two hours later" is told there), and it comes back up on what happened. In a
     * party the clock's everyone's, so that's left to the caller, as before: the minutes, then straight on.
     */
    static void passTime(ServerPlayerEntity p, RunState s, int minutes, Runnable then) {
        // Already in a dip (a second order slipped in somehow): no second dip over the first, just the time.
        if (s.party.size() > 1 || minutes < DIP_FROM || dipping(p)) {
            RunManager.skipMinutes(p.server, s, minutes, p);
            then.run();
            return;
        }
        UUID id = p.getUuid();
        int day = s.day;
        dipUntil.put(id, (long) p.server.getTicks() + OUT + HOLD + IN);
        // Held for the dip, the way a party's "Later." is: nothing walks into the dark, and nothing's walked off to.
        RunManager.setBusy(p, true);
        Fx.to(p).sound("kokuhaku:v2.ui_page", 0.35f, 0.85f).fadeOut(OUT).hold(HOLD).fadeIn(IN).send();
        RunManager.later(OUT, () -> {
            if (p.isRemoved() || s.status != RunState.Status.PLAYING) return;
            RunManager.skipMinutes(p.server, s, minutes, p);
            RunManager.later(THEN_AT, () -> {
                // Whatever came of it is dropped if something else had them while it was dark: a night, curfew, a scene, her.
                if (!p.isRemoved() && s.status == RunState.Status.PLAYING && !RunManager.isOut(p) && !RunManager.scenePlaying()
                        && s.day == day && s.minute < RunManager.curfewOf(s)) then.run();
            });
        });
        RunManager.later(OUT + HOLD + IN, () -> {
            dipUntil.remove(id);
            RunManager.setBusy(p, false);
        });
    }

    /** Somewhere in a dip for time going by, so nothing else can be started in the dark. */
    static boolean dipping(ServerPlayerEntity p) {
        Long until = dipUntil.get(p.getUuid());
        if (until == null) return false;
        long now = p.server.getTicks();
        // Further off than any dip lasts: left over from another world's clock.
        if (until > now + OUT + HOLD + IN) {
            dipUntil.remove(p.getUuid());
            return false;
        }
        return until > now;
    }

    /**
     * A cut from one spot to another, under a quick dip, for anyone moved who'd otherwise see the world jump. If
     * something else has moved them or sat them down while the screen was going, that wins and this doesn't happen.
     */
    static void cut(ServerPlayerEntity p, Runnable move) {
        Vec3d from = p.getPos();
        Fx.dip(p, 6, 4, 14);
        RunManager.later(6, () -> {
            if (!p.isRemoved() && !p.hasVehicle() && p.getPos().squaredDistanceTo(from) < 4 * 4) move.run();
        });
    }

    /** Out of town at last, and somebody's there: bars in, and the name of the place and the time, once a day. */
    static void arrive(ServerPlayerEntity p, RunState s, String place) {
        long today = s.seed * 31L + s.day;
        if (arrivedOn != today) {
            arrived.clear();
            arrivedOn = today;
        }
        if (!arrived.add(p.getUuid() + "@" + place)) return;
        String title = Character.toUpperCase(place.charAt(0)) + place.substring(1) + ". " + Schedule.WEEKDAYS[Schedule.weekday(s.day)] + ", " + Schedule.clock(s.minute) + ".";
        Fx.to(p).letterbox(BARS_IN, BARS_HOLD, BARS_OUT).hold(BARS_IN / 2).subtitle(title, TITLE).send();
    }

    /** Coins on a counter. */
    static void paid(ServerPlayerEntity p) {
        Sfx.near(p, SoundEvents.BLOCK_CHAIN_STEP, 0.45f, 1.7f);
        RunManager.later(3, () -> {
            if (!p.isRemoved()) Sfx.near(p, SoundEvents.BLOCK_CHAIN_STEP, 0.3f, 1.95f);
        });
    }

    /** Developer testing only: a Saturday evening, ten minutes before the cicadas start. Step outside to hear them. */
    static void devEvening(ServerPlayerEntity p, RunState s) {
        s.day = 6;
        s.minute = 16 * 60 + 10;
        p.getServerWorld().setTimeOfDay(Schedule.worldTime(s.day, s.minute));
        RunManager.sendState(p, s);
        RunManager.tell(p, "Evening", "Go outside. They start at 16:20, and stop when anything's wrong.");
    }

    /** Developer testing only: an hour goes by, then a place is arrived at, then coins. */
    static void dev(ServerPlayerEntity p, RunState s) {
        passTime(p, s, 60, () -> Talk.say(p, "Shop woman", "Ten to a box, still warm. You eat one on the bridge.", Talk.leave("Thank you.")));
        RunManager.later(160, () -> arrive(p, s, "the jetty at Hamaura"));
        RunManager.later(320, () -> paid(p));
    }
}
