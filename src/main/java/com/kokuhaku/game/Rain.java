package com.kokuhaku.game;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;

import java.util.List;
import java.util.Random;

/**
 * It rains here. Worked out from the day, so everyone's plans can know: the
 * yard empties, tennis moves indoors, and nobody's at the beach. The middle of
 * some of those rainy spells is a thunderstorm (Storm), worked out the same way.
 */
final class Rain {
    private static final int RAINY_IN_100 = 30, FROM_HOUR = 6, HOURS_IT_COULD_START = 14, SHORTEST = 180, LONGEST_MORE = 420, HOLD = 24000, KEEP_IT_UP = 30;
    /** How many rainy days have thunder in them, and the shortest a storm can be. */
    private static final int STORMY_IN_100 = 40, SHORTEST_STORM = 60;
    private static boolean was = false, thundered = false;
    /** Developer testing only: a stage wants a storm, now. */
    private static boolean forced = false;

    private Rain() {
    }

    static void clear() {
        was = thundered = forced = false;
        Storm.clear();
    }

    /** Developer testing only: rain and thunder from now on, whatever the day. */
    static void devStorm() {
        forced = true;
    }

    /** Weather that keeps people under a roof: rain, or a snow day. */
    static boolean indoors(RunState s) {
        return now(s) || Schedule.isSnowDay(s.day);
    }

    /** When today's rain starts and how long it lasts, or null for a dry day. The festival and snow days keep their own weather. */
    private static int[] spell(RunState s) {
        if (Festival.on(s) || Schedule.isSnowDay(s.day)) return null;
        Random today = new Random(s.seed ^ s.day * 19937L);
        if (today.nextInt(100) >= RAINY_IN_100) return null;
        int from = (FROM_HOUR + today.nextInt(HOURS_IT_COULD_START)) * 60, length = SHORTEST + today.nextInt(LONGEST_MORE);
        return new int[]{from, length};
    }

    static boolean now(RunState s) {
        if (Festival.on(s) || Schedule.isSnowDay(s.day)) return false;
        if (forced || "1".equals(System.getenv("KOKUHAKU_RAIN"))) return true;
        int[] spell = spell(s);
        return spell != null && s.minute >= spell[0] && s.minute < spell[0] + spell[1];
    }

    /**
     * Thunder, in the middle half of some rainy spells. It's a roll of its own from
     * the seed, so the rain still falls on the days it always did, and a Continue or
     * a party gets the same storm.
     */
    static boolean storm(RunState s) {
        if (!now(s)) return false;
        if (forced || "1".equals(System.getenv("KOKUHAKU_STORM"))) return true;
        int[] spell = spell(s);
        if (spell == null || new Random(s.seed ^ s.day * 7919L ^ 0x7448554EL).nextInt(100) >= STORMY_IN_100) return false;
        int from = spell[0] + spell[1] / 4, length = Math.max(SHORTEST_STORM, spell[1] / 2);
        return s.minute >= from && s.minute < from + length;
    }

    static void minute(MinecraftServer server, RunState s, List<ServerPlayerEntity> living) {
        boolean wet = now(s), thunder = wet && storm(s);
        if (wet == was && thunder == thundered && s.minute % KEEP_IT_UP != 0) return;
        ServerWorld world = server.getOverworld();
        world.setWeather(wet ? 0 : HOLD, wet ? HOLD : 0, wet, thunder);
        for (ServerPlayerEntity p : living) {
            if (thunder && !thundered) RunManager.tell(p, "Thunder.", "A long way off, and then not so far.");
            else if (wet && !was) RunManager.tell(p, "", "It's started to rain.");
            else if (wet && thundered && !thunder) RunManager.tell(p, "", "The thunder's moving off. The rain isn't.");
        }
        was = wet;
        thundered = thunder;
    }
}
