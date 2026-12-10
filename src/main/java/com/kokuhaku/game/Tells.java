package com.kokuhaku.game;

import java.util.Random;

/**
 * The small things on an ordinary day, there to be seen by anyone looking. The morning after one of her nights
 * she's in late, and now and then there's a bandage on her hand. On a day she means to, she eats on her own at
 * lunch, and isn't at her club after school. Every one of them happens to other girls too, for their own reasons,
 * a little less often: one proves nothing. The same girl, again and again, on the mornings after, is something.
 */
final class Tells {
    /** Hers, out of 100: in late after, the bandage after, alone at lunch on the day, missing from club on the day. */
    private static final int LATE = 75, BANDAGE = 50, APART = 55, SKIPS = 60;
    /** Anyone else's, out of 100, on any school day. */
    private static final int OTHERS_BANDAGE = 2, OTHERS_APART = 4, OTHERS_SKIP = 6;
    /** A bandage stays on for this many days. */
    private static final int BANDAGE_DAYS = 2;

    private Tells() {
    }

    private static boolean hers(RunState s, int id) {
        return id >= 0 && id < Roster.GIRLS && s.mystery().isYandere(id) && !s.caught.contains(id) && !s.dead.contains(id);
    }

    /** Developer testing only (KOKUHAKU_TELLS, or the "tells" stage): every one of hers comes up. */
    private static final boolean DEV = System.getenv("KOKUHAKU_TELLS") != null || "tells".equals(System.getenv("KOKUHAKU_STAGE"));

    private static int roll(RunState s, int day, int id, long what) {
        if (DEV && s.mystery().isYandere(id)) return 0;
        return new Random(s.seed ^ day * 0x7E11L ^ (id + 1) * 0x9E3779B97F4A7C15L ^ what).nextInt(100);
    }

    /** The night before last, or last night, somebody died. The night it was, or 0. */
    private static int killedNight(RunState s, int before, int within) {
        int latest = 0;
        for (int id = 0; id < s.diedOn.length; id++) {
            int d = s.diedOn[id];
            if (d > 0 && d < before && d >= before - within) latest = Math.max(latest, d);
        }
        return latest;
    }

    /** In late this morning, because of last night. Only ever her, only after. */
    static boolean inLateAfter(RunState s, int id) {
        if (!hers(s, id) || !Schedule.isSchoolDay(s.day)) return false;
        int night = killedNight(s, s.day, 1);
        return night > 0 && roll(s, night, id, 0x4C415445L) < LATE;
    }

    /** A bandage round her hand: hers for a couple of days after a night, anyone's now and then. */
    static boolean bandaged(RunState s, int id) {
        if (id < 0 || id >= Roster.GIRLS || s.dead.contains(id) || !s.started) return false;
        if (s.mystery().isYandere(id)) {
            if (s.caught.contains(id)) return false;
            int night = killedNight(s, s.day, BANDAGE_DAYS);
            return night > 0 && roll(s, night, id, 0x42414E44L) < BANDAGE;
        }
        // A kitchen knife in home ec, a fall at club: it lasts as long as hers does.
        for (int d = s.day; d > s.day - BANDAGE_DAYS && d >= 1; d--) if (Schedule.isSchoolDay(d) && roll(s, d, id, 0x42414E44L) < OTHERS_BANDAGE) return true;
        return false;
    }

    /** Eating on her own today, away from everyone she usually sits with. */
    static boolean apart(RunState s, int id) {
        if (id < 0 || id >= Roster.GIRLS || !Schedule.isSchoolDay(s.day) || s.day < 2 || id == s.dating || id == s.livingWith) return false;
        if (hers(s, id)) return Jealousy.tonight(s) && !Jealousy.tooSoon(s) && roll(s, s.day, id, 0x41504152L) < APART;
        return !s.mystery().isYandere(id) && roll(s, s.day, id, 0x41504152L) < OTHERS_APART;
    }

    /** Not at her club after school: off home at the bell. */
    static boolean skipsClub(RunState s, int id) {
        if (id < 0 || id >= Roster.GIRLS || !Schedule.isSchoolDay(s.day) || s.day < 2 || id == s.livingWith) return false;
        if (hers(s, id)) return Jealousy.tonight(s) && !Jealousy.tooSoon(s) && roll(s, s.day, id, 0x534B4950L) < SKIPS;
        return !s.mystery().isYandere(id) && roll(s, s.day, id, 0x534B4950L) < OTHERS_SKIP;
    }
}
