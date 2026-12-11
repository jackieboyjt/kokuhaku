package com.kokuhaku.game;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The shape of a day. Times are minutes since midnight. Day 1 is a Monday;
 * there's school Monday to Friday and the weekend is yours. A run is a month:
 * four weeks, and the Monday and Tuesday after.
 */
public final class Schedule {
    public static final int DAYS = 30;
    /**
     * One in-game minute is four real seconds. Sleeping in your own bed after school
     * skips to the next morning.
     * Developer testing only: KOKUHAKU_FAST=n makes a minute pass every n ticks.
     */
    public static final int TICKS_PER_MINUTE = System.getenv("KOKUHAKU_FAST") != null
            ? Integer.parseInt(System.getenv("KOKUHAKU_FAST")) : 45;

    public static final int WAKE = 6 * 60 + 30;
    public static final int HOMEROOM = 8 * 60 + 25;
        /** Fifteen minutes between lessons, a minute of real time, to cross the school. */
    public static final int[] PERIOD_START = {8 * 60 + 45, 9 * 60 + 50, 10 * 60 + 55, 12 * 60, 13 * 60 + 40, 14 * 60 + 45};
    public static final int PERIOD_LENGTH = 50;
    /** You can still walk in this many minutes after a lesson starts. After that you're absent. */
    public static final int LATE_GRACE = 5;
    public static final int LUNCH = 12 * 60 + 50;
    public static final int AFTER_SCHOOL = 15 * 60 + 50;
    public static final int EVENING = 18 * 60;
    // Curfew depends on difficulty: see Difficulty.curfew.

    public static final String[] WEEKDAYS = {"Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday"};

    private static final List<List<String>> TIMETABLE = List.of(
            List.of("Japanese", "Mathematics", "English", "Science", "History", "PE"),
            List.of("Mathematics", "English", "Art", "Japanese", "Science", "Music"),
            List.of("English", "History", "Mathematics", "PE", "Japanese", "Home Economics"),
            List.of("Science", "Japanese", "Music", "Mathematics", "English", "History"),
            List.of("Mathematics", "PE", "Japanese", "English", "Art", "Class Meeting")
    );

    private static final Map<Long, List<List<String>>> WEEKS = new ConcurrentHashMap<>();

    private Schedule() {
    }

    /** Which of so many equal stretches of the month a day falls in: 0 for the first, stages - 1 for the last (and after). */
    public static int stage(int day, int stages) {
        return Math.min(stages - 1, Math.max(0, (day - 1) * stages / DAYS));
    }

    /** 0 = Monday ... 6 = Sunday. */
    public static int weekday(int day) {
        return (day - 1) % 7;
    }

    public static boolean isSchoolDay(int day) {
        return weekday(day) < 5 && !isSnowDay(day);
    }

    /**
     * The run's seed, for the snow: set by the server when a run is under way and by the
     * client when it hears about one. Zero means no run, and no snow.
     */
    public static volatile long snowSeed = 0;
    /** About one run in three gets a snow day, and some of those get two in a row. Never the first day or the festival. */
    private static final int SNOW_IN_100 = 35, SECOND_IN_100 = 30;

    /** It snowed in the night and the school's shut. Worked out from the seed, so everyone agrees. */
    public static boolean isSnowDay(int day) {
        String forced = System.getenv("KOKUHAKU_SNOW");
        if (forced != null) return Integer.toString(day).equals(forced);
        // Developer testing only: a stage gets the school day it asked for.
        if (System.getenv("KOKUHAKU_STAGE") != null) return false;
        long seed = snowSeed;
        if (seed == 0 || weekday(day) >= 5) return false;
        Random r = new Random(seed * 0x9E3779B97F4A7C15L ^ 0x534E4F57L);
        if (r.nextInt(100) >= SNOW_IN_100) return false;
        List<Integer> could = new ArrayList<>();
        for (int d = 2; d < DAYS; d++) if (weekday(d) < 5 && d != Festival.DAY && d != Festival.DAY - 1) could.add(d);
        int first = could.get(r.nextInt(could.size()));
        boolean second = r.nextInt(100) < SECOND_IN_100 && weekday(first + 1) < 5 && first + 1 != Festival.DAY - 1 && first + 1 < DAYS;
        return day == first || second && day == first + 1;
    }

    /** Subjects for a weekday (0-4), or an empty list at weekends. Every seed makes a different week. */
    public static List<String> subjects(long seed, int weekday) {
        if (weekday >= 5) return List.of();
        return WEEKS.computeIfAbsent(seed, key -> {
            Random r = new Random(key);
            List<List<String>> days = new ArrayList<>();
            for (List<String> day : TIMETABLE) {
                List<String> shuffled = new ArrayList<>(day);
                Collections.shuffle(shuffled, r);
                days.add(shuffled);
            }
            Collections.shuffle(days, r);
            return days;
        }).get(weekday);
    }

    /** Twelve numbered rooms (see School): 01-04 and 09-12 classrooms, 05 the lab, 06 art, 07 music, 08 home economics. 0 = no room (the gym). */
    public static final int ROOMS = 12, HOMEROOM_2A = 9;

    /** Where 2-A has a subject. */
    public static int roomNumber(String subject) {
        return switch (subject) {
            case "Japanese" -> 1;
            case "Mathematics" -> 2;
            case "English" -> 3;
            case "History" -> 4;
            case "Science" -> 5;
            case "Art" -> 6;
            case "Music" -> 7;
            case "Home Economics" -> 8;
            case "PE" -> 0;
            default -> HOMEROOM_2A;
        };
    }

    /** Classes: each of 2-A and 2-B is split into three groups, spread round the rooms. You're in group 0. */
    public static final int GROUPS = 6;

    /** Where a group has a subject. Group 0 is in the room your diary says. */
    public static int roomFor(int group, String subject) {
        int room = roomNumber(subject);
        return room == 0 ? 0 : (room - 1 + group * 2) % ROOMS + 1;
    }

    /**
     * Where a group is in a period, with no two groups in one room: a group whose room
     * is already taken moves along to the next free one. Group 0 is where the diary says.
     */
    public static int roomFor(long seed, int weekday, int period, int group) {
        boolean[] taken = new boolean[ROOMS + 1];
        int room = 0;
        for (int g = 0; g <= group; g++) {
            room = roomFor(g, subjects(seed + g, weekday).get(period));
            if (room == 0) continue;
            while (taken[room]) room = room % ROOMS + 1;
            taken[room] = true;
        }
        return room;
    }

    public static int homeroomFor(int group) {
        return (HOMEROOM_2A - 1 + group) % ROOMS + 1;
    }

    public static String roomKey(int number) {
        return String.format("%02d", number);
    }

    /** PE goes back and forth: the pool one day, the court outside the next. */
    public static boolean swimming(int day) {
        return day % 2 == 1;
    }

    /** Every other Science and Home Economics is a practical: at the lab's benches, or at the stoves in the home economics room. */
    public static boolean practical(String subject, int day) {
        return day % 2 == 0 && (subject.equals("Science") || subject.equals("Home Economics"));
    }

    public static String practicalPlace(String subject) {
        return subject.equals("Science") ? "lab" : "kitchen";
    }

    public static String room(String subject, int day) {
        if (practical(subject, day)) return subject.equals("Science") ? "the lab, Room 05" : "the kitchen, Room 08";
        int n = roomNumber(subject);
        return n == 0 ? (swimming(day) ? "the pool" : "the court") : "Room " + roomKey(n);
    }

    public static String clock(int minute) {
        return String.format("%02d:%02d", minute / 60 % 24, minute % 60);
    }

    /** Money, written the same way everywhere: ¥2,000, or -¥500 in debt. */
    public static String yen(int n) {
        return (n < 0 ? "-¥" : "¥") + String.format(java.util.Locale.ROOT, "%,d", Math.abs((long) n));
    }

    /** Minecraft time of day for a clock time (0 ticks = 06:00). */
    public static long worldTime(int day, int minute) {
        return (day - 1) * 24000L + Math.floorMod((minute - 360) * 1000 / 60, 24000);
    }
}
