package com.kokuhaku.game;

/**
 * Who owns which numbers in RunState.scenarios, and how a save from before they were moved apart is read.
 * <p>
 * Scenarios 0-99, Keepsakes 100-149 and 199 (the shrine's up), Nightmares 150-156, Weekends 700-1043 and their plans
 * dealt with from 3000, YearsStory 2000-2499. Nightmares used to share 100-106 with the keepsakes, and a weekend plan
 * dealt with used to be 700 + day * 4 + plan, on top of the lighthouse log, the souvenirs and the charms.
 */
final class ScenarioIds {
    /** Written with every save. A save without it is from before the numbers were moved apart. */
    static final int LAYOUT = 2;
    static final int NIGHTMARES = 150, PLAN_DONE = 3000;
    private static final int OLD_NIGHTMARES = 100, NIGHTMARE_COUNT = 7, OLD_PLAN_DONE = 700, PLANS_A_DAY = 4;

    private ScenarioIds() {
    }

    /**
     * An older save, read the way it was played: a nightmare is seen if its old number is there (it can't be told
     * from the keepsake with the same one, so nothing seen comes round again), and today's weekend plans keep what
     * happened to them. Earlier days' plans no longer matter, and a later day's can only have been a charm or a log.
     */
    static void upgrade(RunState s, int layout) {
        if (layout >= LAYOUT) return;
        for (int i = 0; i < NIGHTMARE_COUNT; i++) if (s.scenarios.contains(OLD_NIGHTMARES + i)) s.scenarios.add(NIGHTMARES + i);
        for (int plan = 0; plan < PLANS_A_DAY; plan++) {
            int old = OLD_PLAN_DONE + s.day * PLANS_A_DAY + plan;
            if (s.scenarios.contains(old)) s.scenarios.add(PLAN_DONE + s.day * PLANS_A_DAY + plan);
        }
    }
}
