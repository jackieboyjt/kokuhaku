package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.entity.StudentEntity;
import net.minecraft.server.network.ServerPlayerEntity;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

/**
 * Now and then a girl stops where she is and looks at you. Perfectly still; or her head going slowly over to one
 * side; or her arms round herself; or her fingers going; or a twitch. Sometimes she doesn't stop at all, and her
 * head just stays on you as she walks on past. Then she carries on as if nothing happened.
 *
 * It's any of them. Who it is is drawn from every girl near enough to see you, the one who loves you no more often
 * than anyone else, so nothing here is a clue: it's only the town getting under your skin. It starts rarely and
 * gets more often, and longer, and stranger, as the fortnight goes on.
 */
final class Fixation {
    private static final int CHECK_EVERY = 20, FROM_DAY = 2;
    /** One in this many checks something happens, by third of the fortnight. */
    private static final int[] ONE_IN = {420, 220, 120};
    /** How long it lasts, in ticks: the least and how much more, by third of the fortnight. */
    private static final int[] LEAST = {50, 70, 90}, MORE = {40, 70, 110};
    private static final double NEAREST = 4.5, FURTHEST = 18, BREAKS_OFF_AT = 2.6;
    private static final float NECK = 25f;
    /** Head on you as she walks: not a pose, so it isn't any of the DOING kinds. */
    private static final int WALKING_PAST = -1;
    private static final Random RANDOM = new Random();

    private static final class Fixed {
        final StudentEntity girl;
        final ServerPlayerEntity on;
        final int kind;
        int left;

        Fixed(StudentEntity girl, ServerPlayerEntity on, int kind, int left) {
            this.girl = girl;
            this.on = on;
            this.kind = kind;
            this.left = left;
        }
    }

    private static final List<Fixed> fixed = new ArrayList<>();

    private Fixation() {
    }

    static void clear() {
        for (Fixed f : fixed) release(f);
        fixed.clear();
    }

    private static void release(Fixed f) {
        if (f.girl.isRemoved()) return;
        if (f.kind != WALKING_PAST) {
            f.girl.setHeld(false);
            if (StudentEntity.isFixed(f.girl.doing())) f.girl.setDoing(StudentEntity.NOTHING);
        }
    }

    private static int third(RunState s) {
        return Math.min(2, Math.max(0, (s.day - 1) * 3 / Schedule.DAYS));
    }

    /** What she does with herself while she looks. Early on it's mostly a look as she goes by; later, all of it. */
    private static int kind(RunState s, boolean walking) {
        int third = third(s);
        if (walking && RANDOM.nextInt(third == 0 ? 2 : 4) == 0) return WALKING_PAST;
        int[][] kinds = {
                {StudentEntity.STILL, StudentEntity.STILL, StudentEntity.HELD_SELF, StudentEntity.DRUMMING},
                {StudentEntity.STILL, StudentEntity.TILTED, StudentEntity.HELD_SELF, StudentEntity.DRUMMING, StudentEntity.TILTED},
                {StudentEntity.TILTED, StudentEntity.TWITCHING, StudentEntity.STILL, StudentEntity.HELD_SELF, StudentEntity.DRUMMING, StudentEntity.TWITCHING}};
        int[] open = kinds[third];
        return open[RANDOM.nextInt(open.length)];
    }

    /** Free to stop and stare: a girl out and about, doing nothing in particular, near you and in sight of you. */
    private static boolean free(RunState s, StudentEntity e, ServerPlayerEntity p) {
        if (e.getPeek() != 0 || Townsfolk.isOne(e) || e.getSkin() >= Roster.GIRLS || !Roster.get(e.getSkin()).female()) return false;
        if (e.isSittingDown() || e.isChatting() || e.isSpeaking() || e.isTalking() || e.isHeld() || e.isKeptClose() || e.isStaring()
                || e.doing() != StudentEntity.NOTHING || e.isAiDisabled() || e.getSkin() == s.livingWith || e.hasVehicle()) return false;
        for (Fixed f : fixed) if (f.girl == e) return false;
        double d = e.distanceTo(p);
        return d >= NEAREST && d <= FURTHEST && p.canSee(e);
    }

    static void tick(RunState s, List<ServerPlayerEntity> living, boolean playing, int ticks) {
        Iterator<Fixed> it = fixed.iterator();
        while (it.hasNext()) {
            Fixed f = it.next();
            boolean over = --f.left <= 0 || f.girl.isRemoved() || f.on.isRemoved() || f.girl.isTalking() || f.girl.distanceTo(f.on) < BREAKS_OFF_AT
                    || f.kind != WALKING_PAST && f.girl.doing() != f.kind;
            if (over) {
                release(f);
                it.remove();
                continue;
            }
            f.girl.getLookControl().lookAt(f.on, NECK, NECK);
        }
        if (!playing || ticks % CHECK_EVERY != 0 || s.day < FROM_DAY || s.day > Schedule.DAYS || s.devoted || Living.active(s) || Kept.on(s) || Festival.on(s)) return;
        for (ServerPlayerEntity p : living) {
            if (RunManager.inScene(p) || RunManager.hushed(p) || Talk.waiting(p) || fixed.stream().anyMatch(f -> f.on == p)) continue;
            int third = third(s);
            if (RANDOM.nextInt(ONE_IN[third]) != 0 && !DEV) continue;
            List<StudentEntity> near = p.getServerWorld().getEntitiesByClass(StudentEntity.class, p.getBoundingBox().expand(FURTHEST), e -> free(s, e, p));
            if (near.isEmpty()) continue;
            start(s, p, near.get(RANDOM.nextInt(near.size())), -2);
        }
    }

    /** kind: one of StudentEntity's, WALKING_PAST, or -2 to pick. */
    private static void start(RunState s, ServerPlayerEntity p, StudentEntity girl, int kind) {
        int third = third(s);
        boolean walking = girl.hasRoute() && girl.getVelocity().horizontalLengthSquared() > 1e-4;
        if (kind == -2) kind = kind(s, walking);
        int lasts = LEAST[third] + RANDOM.nextInt(MORE[third]);
        if (kind != WALKING_PAST) {
            girl.setHeld(true);
            girl.getNavigation().stop();
            girl.setDoing(kind);
        }
        fixed.add(new Fixed(girl, p, kind, lasts));
        Kokuhaku.LOG.info("Fixation: {} stops to look at {} ({}, {} ticks)", Roster.get(girl.getSkin()).firstName(), p.getGameProfile().getName(), kind, lasts);
    }

    /** Developer testing only: every one of these at once, and they keep at it. */
    private static final boolean DEV = "fixation".equals(System.getenv("KOKUHAKU_STAGE"));

    /** Developer testing only: each girl here does one of the kinds, for a long time. */
    static void devAll(RunState s, ServerPlayerEntity p, List<StudentEntity> girls) {
        int[] kinds = {StudentEntity.STILL, StudentEntity.TILTED, StudentEntity.HELD_SELF, StudentEntity.DRUMMING, StudentEntity.TWITCHING, WALKING_PAST};
        for (int i = 0; i < girls.size(); i++) {
            StudentEntity g = girls.get(i);
            int kind = kinds[i % kinds.length];
            if (kind == WALKING_PAST) continue;
            g.setHeld(true);
            g.setDoing(kind);
            fixed.add(new Fixed(g, p, kind, 20 * 60));
        }
    }
}
