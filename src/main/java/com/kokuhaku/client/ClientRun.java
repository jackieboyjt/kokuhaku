package com.kokuhaku.client;

import com.kokuhaku.Difficulty;

import java.util.ArrayDeque;
import java.util.Deque;

/** What the client knows about the current run, kept up to date by the server. */
public final class ClientRun {
    public record Announcement(String title, String subtitle, int style) {
    }

    public static boolean active = false;
    public static int day = 1;
    public static int minute = 0;
    public static int guessesLeft = 0;
    /** Where you're meant to be, on the difficulties that tell you. */
    public static net.minecraft.util.math.BlockPos target = null;
    /** How close it all is, 0..100. */
    public static int dread = 0;
    /** How near she is to losing her patience, 0..100, or -1 if she isn't keeping count. */
    public static int temper = -1;
    /** What she did, ready for after the ending. It outlives the run, as the ending does. */
    public static String reel = null;
    /** Her month, night by night, for after the reel; null if there's none to show. */
    public static net.minecraft.nbt.NbtCompound recap = null;
    /** Messages you haven't read. */
    public static int unread = 0;
    /** Seconds left to get home with something behind you, or -1. */
    public static int chase = -1;
    public static boolean slowing = false;
    /** Called back from the room: nothing can touch you now, and nothing listens to you either. */
    public static boolean ghost = false;
    public static int yen = 0;
    /** How fed and watered you are, 0 to 1000. */
    public static int food = 1000, water = 1000;
    /** What you're carrying on a tray, if anything. */
    public static net.minecraft.item.ItemStack tray = null;
    public static int locker = 0;
    /** Picks your timetable for this run. */
    public static long week = 0;
    /** What you should be doing, as clearly as the difficulty will tell you. */
    public static String objective = "";
    /** How many started the run, and how many are still alive. */
    public static int party = 1, alive = 1;
    public static Difficulty difficulty = Difficulty.EASY;

    private static final Deque<Announcement> queue = new ArrayDeque<>();
    private static Announcement current;
    private static long currentStart;

    private ClientRun() {
    }

    public static void reset() {
        active = false;
        party = 1;
        alive = 1;
        com.kokuhaku.screen.BagScreen.forget();
        queue.clear();
        current = null;
        // The server sends these again when you come back; the tray it doesn't, so it goes.
        tray = null;
        food = water = 1000;
        chase = -1;
        temper = -1;
        ghost = false;
    }

    public static void announce(Announcement a) {
        queue.add(a);
    }

    /** Up on the screen now, ahead of anything waiting, and whatever's showing gives way to it. */
    public static void cutIn(Announcement a) {
        queue.addFirst(a);
        current = null;
    }

    public static long duration(Announcement a) {
        if (a.style() >= DayCard.DAY) return DayCard.duration(a.style());
        return a.style() == 1 ? 5500 : 4000;
    }

    /** The announcement on screen now and how far through it we are (0..1), or null. */
    public static Announcement current(long now) {
        if (current != null && now - currentStart > duration(current)) {
            current = null;
        }
        if (current == null && !queue.isEmpty()) {
            current = queue.poll();
            currentStart = now;
        }
        return current;
    }

    public static float progress(long now) {
        return current == null ? 0f : (now - currentStart) / (float) duration(current);
    }
}
