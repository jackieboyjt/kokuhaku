package com.kokuhaku.client;

import com.kokuhaku.entity.StudentEntity;
import com.kokuhaku.game.Roster;
import com.kokuhaku.game.Roster.Personality;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.WeakHashMap;

/**
 * Nobody stands perfectly still. What people do with their hands when they're
 * doing nothing, how they carry themselves when they walk, how they sit through
 * a lesson. It's all worked out from who they are and the time, so there's
 * nothing to send over the network and no two of them move in step.
 */
public final class Mannerisms {
    private enum Gesture { NOTHING, PHONE, CROSSED, HIP, LOOK_ROUND, STRETCH, YAWN, FIDDLE, NECK, CHECK_WATCH }

    private enum Sitting { WRITING, CHIN, BOARD, WINDOW }

    private static final int IDLE_SLOT = 170, SEAT_SLOT = 130, CHAT_SLOT = 90, GLANCE_SLOT = 150, GLANCE_LENGTH = 26;
    private static final float WALK_STARTS = 0.04f, WALK_FULL = 0.26f, FADE = 0.16f;
    private static final float CHANGE_RATE = 7f, TURN_RATE = 9f, SHUFFLE_FROM = 45f, SHUFFLE_BELOW = 0.1f, STRIDE_RATE = 0.6662f;
    private static final float RIDING_ARM = 0.6283f;
    private static final float SIT_SECONDS = 1.5f, STAND_SECONDS = 0.6f, STEP_PART = 0.45f, SEAT_HEIGHT = 0.5f, OVER_THE_CHAIR = 0.42f, FURTHEST_STEP = 3.2f, STEP_RATE = 0.8f, STEP_SIZE = 0.42f;
    /** Startled: how close something has to come and how fast (blocks a tick); for a car, how near, how fast, and how close to hitting them its line runs; then how long it lasts and how long till the next. */
    private static final double STARTLE_REACH = 2.2, STARTLE_SPEED = 0.26, CAR_REACH = 4, CAR_SPEED = 0.35, CAR_MISS = 1.1;
    /** Come up behind someone: how close before they notice, how far to go before it can happen again, and what counts as behind (degrees off their face). */
    private static final double CREPT_REACH = 1.4, CREPT_GONE = 3.5, TELEPORTED = 2.5;
    private static final float UNSEEN_FROM = 110f;
    private static final long STARTLE_RISE_MS = 90, STARTLE_FADE_MS = 450, STARTLE_REST_MS = 6000, STARTLE_LOOK_MS = 150;
    /** Afraid or grieving: now and then they look at you, for a moment, from across the room. */
    private static final int WATCH_SLOT = 220, WATCH_LENGTH = 60;
    private static final double WATCH_REACH = 12;
    /** Out in the snow: how quickly the cold comes over them, and the stamping and shivering. */
    private static final float COLD_RATE = 1.5f;
    /** Breaths a second at rest and flat out, how quickly walking gets you puffing and how slowly it goes, and how far into a turn the eyes go first. */
    private static final float BREATH_REST = 0.24f, BREATH_PUFFED = 0.62f, PUFF_RISE = 0.35f, PUFF_FALL = 0.12f, TURN_LEAD = 0.28f, LEAD_RATE = 6f;
    /** How far behind the legs the arms swing (radians of the stride), and how far the forward swing comes across the body. */
    private static final float ARM_LAG = 0.3f, ARM_ACROSS = 0.16f;
    /** After a fright: how long until the hand goes to the chest, and when it's back down again. */
    private static final long RELIEF_FROM_MS = 650, RELIEF_UNTIL_MS = 3200;
    /** How quickly a visitor goes from one thing to the next, how long lying back and sitting up take, and how quickly the wet goes off. */
    private static final float ACT_RATE = 6f, LIE_SECONDS = 1.8f, SIT_UP_SECONDS = 1.4f, WET_RATE = 0.4f;
    /** On the sofa: how long each bit of fidgeting lasts. */
    private static final int SOFA_SLOT = 140;
    /** A knock: how far the arm goes back between raps (radians), and where it reaches to the door. */
    private static final float KNOCK_BACK = 0.26f, KNOCK_REACH = -1.62f;
    /** Drips off her while she's wet: one in this many ticks, and how near you have to be to hear a knock. */
    private static final int DRIP_ONE_IN = 3;
    private static final double KNOCK_HEARD = 28;
    private static final int LUNCH_SLOT = 120, HALL_FLOOR = com.kokuhaku.world.town.School.F1, HALL_WEST = com.kokuhaku.world.town.School.CAFE_X1,
            HALL_EAST = com.kokuhaku.world.town.School.CAFE_X2, HALL_NORTH = com.kokuhaku.world.town.School.HATCH_Z, HALL_SOUTH = com.kokuhaku.world.town.School.CAFE_Z2;

    /** Everyone goes from one thing to the next at their own pace, so each of them keeps track of how far they've got. */
    private static final class Easing {
        float sat, chat, speak, wave, turn, clock, lastTurn, lastMoved, cold;
        /** How out of breath they are (0..1), how far through the current breath, and which way they're turning (-1..1). */
        float puff, breath, lead;
        long last, lastFrame;
        /** When something last made them jump, when they last checked, and which way it came from (degrees). */
        long startledAt, lookedAt;
        float startleFrom;
        /** Who's close to them now, and so has already had their chance to make them jump. */
        final java.util.Set<java.util.UUID> crept = new java.util.HashSet<>();
        boolean wasSat;
        /** Where they last stood, and where they stepped off from to sit. */
        Vec3d stood, from;
        /** How far into each of the things a visitor does they are (see StudentEntity.doing), lying down, and wet through. */
        final float[] act = new float[StudentEntity.LAST_DOING + 1];
        float lie, wet;
        /** Stopped to look at you: how far into it, how far her head's gone over, and what she was doing last. */
        float fix, tilt;
        int fixKind;
        /** Which knock this is, when it started (ms), and how many raps of it have been heard. */
        int knockCount = -1, knockKind;
        long knockStart;
        int rapped;
        /**
         * Gone perfectly still (0..1), and how many ticks of her own she's lost to it: her clock stops while everyone
         * else's goes on, so whatever she was doing stops where it was. Where her head was when it took her.
         */
        float freeze, lag, frozenYaw, frozenPitch;
        boolean headCaught;
        /** Looking at you right now, 0..1, and how far it's held past where anyone would have looked away. */
        float eyeing, overdue;
    }

    private static final Map<StudentEntity, Easing> EASING = new WeakHashMap<>();

    /** Who's looked at their phone because yours went, and from when till when. Yours alone: nobody else sees it. */
    private static final Map<StudentEntity, long[]> BUZZED = new WeakHashMap<>();
    private static final Random BUZZ = new Random();

    private Mannerisms() {
    }

    /** Your phone goes, and a moment later somebody near you gets theirs out too. The class chat, and a few of them do. */
    static void buzz(boolean classChat) {
        MinecraftClient c = MinecraftClient.getInstance();
        if (c.player == null || c.world == null || !ClientRun.active) return;
        long now = System.currentTimeMillis();
        BUZZED.values().removeIf(b -> now > b[1]);
        List<StudentEntity> near = new ArrayList<>(c.world.getEntitiesByClass(StudentEntity.class, c.player.getBoundingBox().expand(20),
                e -> e.getPeek() == 0 && e.getSkin() < Roster.TOTAL && !e.isSittingDown() && !e.isSpeaking() && !e.isChatting()));
        Collections.shuffle(near, BUZZ);
        List<StudentEntity> chosen = new ArrayList<>();
        if (classChat) {
            for (StudentEntity e : near) if (chosen.size() < 4 && BUZZ.nextFloat() < 0.35f) chosen.add(e);
        } else if (!near.isEmpty()) {
            chosen.addAll(near.subList(0, Math.min(near.size(), BUZZ.nextFloat() < 0.5f ? 2 : 1)));
        }
        for (StudentEntity e : chosen) {
            long start = now + 150 + BUZZ.nextInt(551);
            BUZZED.put(e, new long[]{start, start + 2500 + BUZZ.nextInt(1501)});
        }
    }

    private static float toward(float now, float want, float rate, float seconds) {
        return now + (want - now) * (1f - (float) Math.exp(-rate * seconds));
    }

    private static Easing easing(StudentEntity e) {
        return EASING.computeIfAbsent(e, k -> {
            Easing s = new Easing();
            s.sat = k.isSittingDown() ? 1f : 0f;
            s.clock = s.sat;
            s.wasSat = k.isSittingDown();
            s.last = s.lastFrame = System.currentTimeMillis();
            return s;
        });
    }

    /** How far down into the seat they've got, 0..1. */
    static float sat(StudentEntity e) {
        return easing(e).sat;
    }

    /** Each frame, before anything's drawn: step into the seat first, then lower onto it. Getting up is quicker. */
    static void frame(StudentEntity e, Vec3d at) {
        Easing s = easing(e);
        long now = System.currentTimeMillis();
        if (now - s.lastFrame > 250) {
            // Not drawn for a while, so whatever they did happened out of sight: they're simply where they are now.
            boolean sit = e.isSittingDown();
            s.clock = sit ? 1f : 0f;
            s.wasSat = sit;
            s.from = null;
            if (!sit) s.stood = at;
        }
        float seconds = Math.min(0.1f, (now - s.lastFrame) / 1000f);
        s.lastFrame = now;
        boolean sitting = e.isSittingDown();
        if (HEAD_TEST && sitting) headTest(e, s);
        if (sitting && !s.wasSat) {
            // Too far to have walked it: they were put there, so they're simply sat.
            s.from = s.stood != null && s.stood.squaredDistanceTo(at) < FURTHEST_STEP * FURTHEST_STEP ? s.stood : null;
            s.clock = s.from == null ? 1f : 0f;
        }
        s.wasSat = sitting;
        if (sitting) s.clock = Math.min(1f, s.clock + seconds / SIT_SECONDS);
        else {
            s.clock = Math.max(0f, s.clock - seconds / STAND_SECONDS);
            s.stood = at;
            s.from = null;
        }
        s.sat = ease((s.clock - STEP_PART) / (1f - STEP_PART));
        int doing = e.doing();
        for (int i = 0; i < s.act.length; i++) s.act[i] = toward(s.act[i], i == doing ? 1f : 0f, ACT_RATE, seconds);
        // Lying back, and sitting up again, are slow: she's tired, and it's someone else's bed.
        s.lie = doing == StudentEntity.LYING ? Math.min(1f, s.lie + seconds / LIE_SECONDS) : Math.max(0f, s.lie - seconds / SIT_UP_SECONDS);
        s.wet = toward(s.wet, e.isWet() ? 1f : 0f, WET_RATE, seconds);
        // Stopped dead: quickly in, and out again as if nothing happened. Only stood or sat: not mid-stride, and not lying down.
        boolean freezing = (stillNow(e) || e.hasPresence(StudentEntity.FACING)) && e.limbAnimator.getSpeed() < STILL_BELOW && s.lie < 0.05f;
        s.freeze = toward(s.freeze, freezing ? 1f : 0f, freezing ? FREEZE_IN : FREEZE_OUT, seconds);
        if (s.freeze < 0.002f) {
            s.freeze = 0f;
            s.headCaught = false;
        }
        s.lag += seconds * 20f * s.freeze;
        if (s.lag > 100_000f && s.freeze == 0f) s.lag = 0f;
    }

    /** Into stillness and out of it (rates), and how still the legs have to be for it. */
    private static final float FREEZE_IN = 16f, FREEZE_OUT = 5f, STILL_BELOW = 0.05f;
    /** One of her still moments: how often there's a chance of one, how likely, and how long, in ticks. */
    private static final int STILL_SLOT = 420, STILL_LEAST = 70, STILL_MORE = 60;

    /** Whether she's in one of her still moments now, if she has them. Real time, not hers: her own clock stops in them. */
    private static boolean stillNow(StudentEntity e) {
        if (!e.hasPresence(StudentEntity.STILLS)) return false;
        int clock = e.age + Math.floorMod(e.getId(), 997) * 131;
        long slot = clock / STILL_SLOT;
        int roll = mix(slot, e.getId() * 29L);
        return roll % 3 == 0 && clock % STILL_SLOT < STILL_LEAST + roll % STILL_MORE;
    }

    /** How still she's gone, 0..1 (see presence in StudentEntity). */
    static float stillness(StudentEntity e) {
        return easing(e).freeze;
    }

    /** Her own time: the entity's age less what she's lost to standing still. */
    static float own(StudentEntity e, float age) {
        return age - easing(e).lag;
    }

    /** How far she's lain back, 0 sat up to 1 flat out, eased. */
    static float lying(StudentEntity e) {
        return ease(easing(e).lie);
    }

    /** How wet they are, 0..1. */
    static float wet(StudentEntity e) {
        return easing(e).wet;
    }

    /** Developer testing only: how often a seated head changes direction hard from one frame to the next. */
    private static final boolean HEAD_TEST = "lunchscene".equals(System.getenv("KOKUHAKU_STAGE"));
    private static int frames = 0, reversals = 0;

    private static void headTest(StudentEntity e, Easing s) {
        float turn = MathHelper.wrapDegrees(e.headYaw - e.bodyYaw), moved = turn - s.lastTurn;
        if (Math.abs(moved) > 2f && Math.abs(s.lastMoved) > 2f && Math.signum(moved) != Math.signum(s.lastMoved)) reversals++;
        s.lastMoved = moved;
        s.lastTurn = turn;
        if (++frames % 20000 == 0) com.kokuhaku.Kokuhaku.LOG.info("HEADS {} reversals in {} frames", reversals, frames);
    }

    /** Where they are on their way into the seat, from where they really are. A little up and over, so they don't go through the chair. */
    static Vec3d seatShift(StudentEntity e, Vec3d at) {
        Easing s = easing(e);
        if (!e.isSittingDown() || s.from == null || s.clock >= 1f) return null;
        Vec3d floor = at.add(0, -SEAT_HEIGHT, 0);
        if (s.clock >= STEP_PART) return new Vec3d(0, -SEAT_HEIGHT * (1f - s.sat), 0);
        float t = ease(s.clock / STEP_PART);
        return s.from.lerp(floor, t).add(0, MathHelper.sin(MathHelper.PI * t) * OVER_THE_CHAIR, 0).subtract(at);
    }

    private static float walkAmount(float limbSpeed) {
        return ease((limbSpeed - WALK_STARTS) / (WALK_FULL - WALK_STARTS));
    }

    private static int mix(long a, long b) {
        long h = a * 0x9E3779B97F4A7C15L + b * 0xC2B2AE3D27D4EB4FL;
        h ^= h >>> 29;
        return (int) (h & Integer.MAX_VALUE);
    }

    private static Personality kind(StudentEntity e) {
        return e.getSkin() < Roster.TOTAL ? Roster.get(e.getSkin()).personality() : Personality.POLITE;
    }

    private static float ease(float t) {
        t = MathHelper.clamp(t, 0f, 1f);
        return t * t * (3f - 2f * t);
    }

    /** Up, held, and back down again over a slot. */
    private static float held(float t) {
        return ease(t / FADE) * ease((1f - t) / FADE);
    }

    /**
     * One breath at phase t (in breaths), 0 all the way out to 1 all the way in. The draw in is
     * quicker than the letting go, and there's a moment's rest at the bottom before the next one.
     */
    static float breath(float t) {
        float p = t - MathHelper.floor(t);
        if (p < 0.36f) return ease(p / 0.36f);
        if (p < 0.86f) return 1f - ease((p - 0.36f) / 0.5f);
        return 0f;
    }

    /** The chest rises and the shoulders with it, the arms swing out a hair, and the head lifts. More of it the harder they're breathing. */
    private static void breathe(PlayerEntityModel<StudentEntity> m, Easing s, float amount) {
        float b = breath(s.breath) * (0.55f + 1.1f * s.puff) * amount;
        m.rightArm.pivotY -= 0.22f * b;
        m.leftArm.pivotY -= 0.22f * b;
        m.rightArm.roll += 0.03f * b;
        m.leftArm.roll -= 0.03f * b;
        m.head.pivotY -= 0.12f * b;
        m.head.pitch -= 0.025f * b;
    }

    private static void arm(ModelPart part, float weight, float pitch, float yaw, float roll) {
        part.pitch = MathHelper.lerp(weight, part.pitch, pitch);
        part.yaw = MathHelper.lerp(weight, part.yaw, yaw);
        part.roll = MathHelper.lerp(weight, part.roll, roll);
    }

    private static Gesture idleGesture(Personality kind, int roll) {
        Gesture[] mine = switch (kind) {
            case CHEERFUL -> new Gesture[]{Gesture.LOOK_ROUND, Gesture.PHONE, Gesture.STRETCH, Gesture.HIP};
            case SHY -> new Gesture[]{Gesture.FIDDLE, Gesture.FIDDLE, Gesture.NECK, Gesture.PHONE};
            case COLD -> new Gesture[]{Gesture.CROSSED, Gesture.CROSSED, Gesture.PHONE, Gesture.YAWN};
            case GOSSIP -> new Gesture[]{Gesture.PHONE, Gesture.PHONE, Gesture.HIP, Gesture.LOOK_ROUND};
            case POLITE -> new Gesture[]{Gesture.FIDDLE, Gesture.CHECK_WATCH, Gesture.LOOK_ROUND, Gesture.YAWN};
            case SPORTY -> new Gesture[]{Gesture.STRETCH, Gesture.NECK, Gesture.HIP, Gesture.YAWN};
        };
        // Often enough, nothing at all: that's most of what standing around is.
        return roll % 10 < 4 ? Gesture.NOTHING : mine[roll % mine.length];
    }

    private static void idle(PlayerEntityModel<StudentEntity> m, StudentEntity e, float clock, float age, float amount) {
        long slot = (long) (clock / IDLE_SLOT);
        float t = (clock % IDLE_SLOT) / IDLE_SLOT, w = held(t) * amount;
        // Feet turned out a little, the knee on the resting side gone soft, and eyes that don't stay in one place.
        float side = MathHelper.sin((age + Math.floorMod(e.getId(), 997) * 91f) * 0.017f);
        m.rightLeg.yaw += 0.07f * amount;
        m.leftLeg.yaw -= 0.07f * amount;
        m.rightLeg.pitch -= 0.08f * Math.max(0f, side) * amount;
        m.leftLeg.pitch -= 0.08f * Math.max(0f, -side) * amount;
        m.head.yaw += MathHelper.sin(clock * 0.013f) * 0.09f * amount;
        m.head.pitch += MathHelper.sin(clock * 0.019f) * 0.03f * amount;
        Gesture g = idleGesture(kind(e), mix(slot, e.getId()));
        if (e.getMood() == StudentEntity.GRIEVING && g != Gesture.NOTHING) g = Gesture.FIDDLE;
        switch (g) {
            case PHONE -> {
                arm(m.rightArm, w, -1.15f, -0.4f, 0f);
                arm(m.leftArm, w, -0.9f, 0.3f, 0f);
                m.head.pitch += 0.5f * w;
            }
            case CROSSED -> {
                arm(m.rightArm, w, -0.95f, -0.72f, 0f);
                arm(m.leftArm, w, -0.8f, 0.72f, 0f);
                m.head.yaw += MathHelper.sin(clock * 0.03f) * 0.35f * w;
            }
            case HIP -> arm(m.rightArm, w, -0.35f, 0.5f, 0.6f);
            case LOOK_ROUND -> {
                m.head.yaw += MathHelper.sin(clock * 0.05f) * 0.75f * w;
                m.head.pitch += MathHelper.sin(clock * 0.031f) * 0.14f * w;
            }
            case STRETCH -> {
                arm(m.rightArm, w, -2.95f, -0.15f, 0.12f);
                arm(m.leftArm, w, -2.95f, 0.15f, -0.12f);
                m.head.pitch -= 0.22f * w;
            }
            case YAWN -> {
                arm(m.rightArm, w, -2.05f, -0.55f, 0f);
                m.head.pitch -= 0.2f * w;
            }
            case FIDDLE -> {
                float fuss = MathHelper.sin(clock * 0.4f) * 0.06f;
                arm(m.rightArm, w, -0.55f + fuss, -0.42f, 0f);
                arm(m.leftArm, w, -0.55f - fuss, 0.42f, 0f);
                m.head.pitch += 0.28f * w;
            }
            case NECK -> {
                arm(m.rightArm, w, -2.55f, -0.1f, -0.4f);
                m.head.roll += 0.2f * w;
            }
            case CHECK_WATCH -> {
                arm(m.leftArm, w, -1.3f, 0.5f, 0f);
                m.head.pitch += 0.42f * w;
                m.head.yaw += 0.25f * w;
            }
            default -> {
            }
        }
    }

    /** The stride's own shape: the hips go round, the shoulders go the other way, and the head stays level. */
    private static void gait(PlayerEntityModel<StudentEntity> m, StudentEntity e, float limbPos, float limbSpeed, float amount) {
        float step = switch (kind(e)) {
            case SHY -> 0.72f;
            case COLD -> 0.84f;
            case SPORTY -> 1.06f;
            default -> 0.92f;
        };
        float phase = limbPos * STRIDE_RATE, turn = MathHelper.sin(phase) * 0.09f * amount;
        // The arms are only along for the ride: they trail the legs a little, rather than swinging in lockstep with them.
        float lag = (MathHelper.cos(phase + MathHelper.PI - ARM_LAG) - MathHelper.cos(phase + MathHelper.PI)) * limbSpeed * amount;
        m.rightArm.pitch += lag;
        m.leftArm.pitch -= lag;
        m.rightLeg.pitch = stride(m.rightLeg.pitch * MathHelper.lerp(amount, 1f, step), phase, amount);
        m.leftLeg.pitch = stride(m.leftLeg.pitch * MathHelper.lerp(amount, 1f, step), phase + MathHelper.PI, amount);
        // Feet turned out a touch, the way nobody walks with them dead straight.
        m.rightLeg.yaw += 0.06f * amount;
        m.leftLeg.yaw -= 0.06f * amount;
        m.body.yaw += turn;
        m.rightArm.pivotZ += MathHelper.sin(turn) * 5f;
        m.leftArm.pivotZ -= MathHelper.sin(turn) * 5f;
        // Arms swing further forward than back, and hang a little out from the hips rather than brushing them.
        m.rightArm.pitch = armSwing(m.rightArm.pitch, amount) - 0.07f * amount;
        m.leftArm.pitch = armSwing(m.leftArm.pitch, amount) - 0.07f * amount;
        m.rightArm.roll += 0.07f * amount;
        m.leftArm.roll -= 0.07f * amount;
        // Swinging forward, a hand comes in across the front a little; swinging back, it goes straight.
        m.rightArm.yaw -= ARM_ACROSS * Math.max(0f, -m.rightArm.pitch) * amount;
        m.leftArm.yaw += ARM_ACROSS * Math.max(0f, -m.leftArm.pitch) * amount;
        m.head.yaw -= turn * 0.6f;
        // Each foot coming down jars the head the smallest bit, and the neck catches it.
        m.head.pitch += Math.abs(MathHelper.cos(phase)) * 0.035f * amount;
    }

    /** A leg pushes back off the ground slowly and swings through quicker: weight on it, then none. */
    private static float stride(float pitch, float phase, float amount) {
        // Forward is negative. The swing through gets a little extra lift at its height, the push back a little less reach.
        float shaped = pitch < 0f ? pitch * (1f + 0.12f * Math.max(0f, MathHelper.sin(phase))) : pitch * 0.9f;
        return MathHelper.lerp(amount, pitch, shaped);
    }

    private static float armSwing(float pitch, float amount) {
        return MathHelper.lerp(amount, pitch, pitch < 0f ? pitch * 1.12f : pitch * 0.72f);
    }

    private static void walking(PlayerEntityModel<StudentEntity> m, StudentEntity e, float clock, float age, float amount, float speaking) {
        Personality kind = kind(e);
        float swing = switch (kind) {
            case SHY -> 0.45f;
            case COLD -> 0.22f;
            case SPORTY -> 1.2f;
            case CHEERFUL -> 1.05f;
            default -> 0.8f;
        };
        m.rightArm.pitch *= MathHelper.lerp(amount, 1f, swing);
        m.leftArm.pitch *= MathHelper.lerp(amount, 1f, swing);
        m.head.pitch += amount * switch (kind) {
            case SHY -> 0.24f;
            case COLD -> 0.08f;
            case SPORTY -> -0.04f;
            default -> 0.02f;
        };
        if (e.getMood() == StudentEntity.GRIEVING) m.head.pitch += 0.26f * amount;
        // By the third week, nobody walks anywhere without checking behind them.
        if (e.getMood() == StudentEntity.AFRAID) {
            long slot = (long) (clock / GLANCE_SLOT);
            float at = clock % GLANCE_SLOT;
            int roll = mix(slot, e.getId() * 31L);
            if (roll % 3 == 0 && at < GLANCE_LENGTH) m.head.yaw += (roll % 2 == 0 ? 1f : -1f) * 1.05f * held(at / GLANCE_LENGTH) * amount;
        }
        if (speaking > 0.01f) {
            arm(m.rightArm, 0.6f * speaking * amount, -0.65f + MathHelper.sin(age * 0.3f) * 0.3f, -0.2f, 0f);
            m.head.pitch += MathHelper.sin(age * 0.26f) * 0.04f * speaking * amount;
        }
    }

    /** At a table in the hall: picking at their food, talking with their mouth half full, watching whoever's speaking. */
    private static void atLunch(PlayerEntityModel<StudentEntity> m, StudentEntity e, float clock, float age, float amount, float speaking) {
        long slot = (long) (clock / LUNCH_SLOT);
        float t = (clock % LUNCH_SLOT) / LUNCH_SLOT, w = held(t) * amount * (1f - speaking);
        int roll = mix(slot, e.getId() * 13L);
        // Hands on the table to begin with: that's where they come back to.
        arm(m.rightArm, amount, -0.85f, -0.14f, 0f);
        arm(m.leftArm, amount, -0.8f, 0.14f, 0f);
        switch (roll % 5) {
            case 0, 1 -> {
                // A mouthful: down to the tray, up, and chew.
                float bite = Math.max(0f, MathHelper.sin(clock * 0.14f));
                arm(m.rightArm, w, MathHelper.lerp(bite * bite, -0.85f, -1.95f), -0.3f, 0f);
                m.head.pitch += (0.26f - 0.16f * bite) * w;
                m.head.pitch += MathHelper.sin(age * 0.85f) * 0.018f * w;
            }
            case 2 -> {
                arm(m.leftArm, w, -2.05f, 0.34f, 0f);
                m.head.pitch -= 0.26f * w;
            }
            case 3 -> m.head.yaw += (roll % 2 == 0 ? 0.65f : -0.65f) * w;
            default -> m.head.pitch += (0.2f + MathHelper.sin(clock * 0.1f) * 0.06f) * w;
        }
        if (speaking > 0.01f) {
            float talking = amount * speaking;
            arm(m.rightArm, talking, -1.05f + MathHelper.sin(age * 0.33f) * 0.3f, -0.25f + MathHelper.sin(age * 0.19f) * 0.18f, 0f);
            m.head.pitch += MathHelper.sin(age * 0.24f) * 0.05f * talking;
        }
    }

    private static boolean inLunchHall(StudentEntity e) {
        return e.getBlockY() >= HALL_FLOOR && e.getBlockY() <= HALL_FLOOR + 1 && e.getX() >= HALL_WEST && e.getX() <= HALL_EAST && e.getZ() >= HALL_NORTH && e.getZ() <= HALL_SOUTH;
    }

    private static void seated(PlayerEntityModel<StudentEntity> m, StudentEntity e, float clock, float age, float amount, float speaking) {
        if (inLunchHall(e)) {
            atLunch(m, e, clock, age, amount, speaking);
            return;
        }
        long slot = (long) (clock / SEAT_SLOT);
        float t = (clock % SEAT_SLOT) / SEAT_SLOT, w = held(t) * amount;
        int roll = mix(slot, e.getId() * 7L);
        Sitting what = Sitting.values()[kind(e) == Personality.SPORTY && roll % 2 == 0 ? 3 : roll % Sitting.values().length];
        switch (what) {
            case WRITING -> {
                arm(m.rightArm, w, -0.95f + MathHelper.sin(clock * 1.1f) * 0.04f, -0.25f + MathHelper.sin(clock * 0.45f) * 0.07f, 0f);
                arm(m.leftArm, w, -0.85f, 0.2f, 0f);
                m.head.pitch += 0.46f * w;
            }
            case CHIN -> {
                arm(m.leftArm, w, -2.05f, 0.5f, 0f);
                m.head.roll -= 0.14f * w;
                m.head.pitch += 0.08f * w;
            }
            case WINDOW -> m.head.yaw += (roll % 4 < 2 ? 0.7f : -0.7f) * w;
            default -> m.head.pitch += MathHelper.sin(clock * 0.02f) * 0.05f * amount;
        }
    }

    private static void chatting(PlayerEntityModel<StudentEntity> m, StudentEntity e, float clock, float age, float amount, float speaking) {
        long slot = (long) (clock / CHAT_SLOT);
        int roll = mix(slot, e.getId() * 11L);
        float talking = amount * speaking, listening = amount * (1f - speaking);
        if (talking > 0.01f) {
            float hands = (kind(e) == Personality.COLD || kind(e) == Personality.SHY ? 0.45f : 1f) * talking;
            arm(m.rightArm, hands, -0.6f + MathHelper.sin(age * 0.33f) * 0.34f, -0.25f + MathHelper.sin(age * 0.19f) * 0.2f, 0f);
            // The other hand joins in and drops out gently, not on the turn of the slot.
            float other = hands * held((clock % CHAT_SLOT) / CHAT_SLOT);
            if (roll % 3 == 0) arm(m.leftArm, other, -0.5f + MathHelper.sin(age * 0.27f + 1f) * 0.28f, 0.25f, 0f);
            m.head.pitch += MathHelper.sin(age * 0.24f) * 0.05f * talking;
        }
        if (listening > 0.01f) {
            // Listening: a nod now and then, and the odd laugh.
            float t = (clock % CHAT_SLOT) / CHAT_SLOT, w = held(t) * listening;
            if (roll % 3 == 0) m.head.pitch += MathHelper.sin(age * 0.42f) * 0.09f * w;
            if (roll % 7 == 1) m.head.pitch -= (0.2f + MathHelper.sin(age * 1.1f) * 0.05f) * w;
            m.head.roll += 0.07f * (roll % 2 == 0 ? 1f : -1f) * w;
        }
    }


    /** Whether it's raining on them, so the umbrella's in their right hand and they knock with their left. */
    private static boolean umbrellaHand(StudentEntity e) {
        return !e.isWet() && e.getWorld().isRaining() && e.getWorld().isSkyVisible(e.getBlockPos().up(2));
    }

    /** How far the knocking arm is drawn back from the door this moment: none at each rap, the most between them. */
    private static float knockBack(int kind, long since) {
        int raps = StudentEntity.KNOCKS[kind], gap = StudentEntity.KNOCK_GAP_MS[kind];
        long first = StudentEntity.KNOCK_RAISE_MS, last = first + (long) (raps - 1) * gap;
        if (since <= first - gap * 0.55f) return 1f;
        if (since <= first) return ease((first - since) / (gap * 0.55f));
        if (since >= last) return ease((since - last) / (gap * 0.4f));
        long into = (since - first) % gap;
        // Snapped forward onto the door, and drawn back more slowly ready for the next.
        float out = into / (gap * 0.35f), in = (gap - into) / (gap * 0.55f);
        return ease(Math.min(1f, Math.min(out, in)));
    }

    /**
     * What somebody does at your door and in your house. Knocking: the hand comes up to the door and
     * raps, each one in time with the sound. Looking at the time: the left wrist up and turned, head
     * down to it. Impatient: arms folded, a foot going, looking off down the street. Cold and wet: arms
     * wrapped round herself, shoulders up, shivering. On the sofa: hands in her lap, a hand through her
     * wet hair, the odd look round your room, and her hands going when she talks. Lying down: arms by
     * her sides and legs out straight, while the renderer lays the rest of her back.
     */
    private static void visiting(PlayerEntityModel<StudentEntity> m, StudentEntity e, Easing s, float clock, float age, float standing, long now) {
        float[] a = s.act;
        float hug = a[StudentEntity.HUGGING] * standing;
        float knocking = 0f;
        for (int k = StudentEntity.KNOCKING; k <= StudentEntity.KNOCKING_SOFT; k++) knocking += a[k];
        knocking = Math.min(1f, knocking) * standing;
        // Wet and cold, she shivers through everything else she does.
        float shiver = MathHelper.sin(age * 2.9f + e.getId()) * 0.03f * Math.max(hug, s.wet * standing * 0.6f);
        if (hug > 0.001f) {
            float rub = MathHelper.sin(age * 0.5f) * 0.08f;
            arm(m.rightArm, hug, -1.12f + rub, -0.88f, 0.1f);
            arm(m.leftArm, hug, -0.98f - rub, 0.9f, -0.1f);
            m.rightArm.pivotY -= 0.7f * hug;
            m.leftArm.pivotY -= 0.7f * hug;
            m.head.pitch += 0.28f * hug;
        }
        m.rightArm.roll += shiver;
        m.leftArm.roll -= shiver;
        m.head.roll += shiver * 0.7f;
        if (knocking > 0.001f) {
            boolean left = umbrellaHand(e);
            var hand = left ? m.leftArm : m.rightArm;
            boolean known = s.knockCount == e.doingCount() && StudentEntity.isKnock(s.knockKind);
            float back = known ? knockBack(s.knockKind, now - s.knockStart) : 1f;
            arm(hand, knocking, KNOCK_REACH + KNOCK_BACK * back, left ? 0.18f : -0.18f, 0f);
            m.head.pitch = MathHelper.lerp(knocking, m.head.pitch, 0.06f);
            // Leaning into it a touch, and the hard knocks with her weight behind them.
            m.body.pitch += 0.05f * knocking * (known && s.knockKind == StudentEntity.KNOCKING_HARD ? 2f : 1f);
        }
        float watch = a[StudentEntity.WATCH] * standing;
        if (watch > 0.001f) {
            arm(m.leftArm, watch, -1.38f, 0.62f, 0.1f);
            arm(m.rightArm, watch, -0.95f, -0.45f, 0f);
            m.head.pitch = MathHelper.lerp(watch, m.head.pitch, 0.5f);
            m.head.yaw = MathHelper.lerp(watch, m.head.yaw, 0.28f);
        }
        float impatient = a[StudentEntity.IMPATIENT] * standing;
        if (impatient > 0.001f) {
            arm(m.rightArm, impatient, -0.95f, -0.72f, 0f);
            arm(m.leftArm, impatient, -0.8f, 0.72f, 0f);
            // Tapping her foot, and every so often a look off down the street, or up at your window.
            float tap = Math.max(0f, MathHelper.sin(age * 1.15f)) * 0.16f * impatient;
            m.rightLeg.pitch -= tap;
            m.head.yaw += MathHelper.sin(clock * 0.045f) * 0.6f * impatient;
            m.head.pitch += (MathHelper.sin(clock * 0.031f) * 0.12f - 0.08f) * impatient;
        }
        float sofa = a[StudentEntity.SOFA] * s.sat;
        if (sofa > 0.001f) sofa(m, e, s, clock, age, sofa);
        float lie = ease(s.lie);
        if (lie > 0.001f) {
            // Out flat: legs straight down the bed, arms by her sides, head on the pillow.
            m.rightLeg.pitch = MathHelper.lerp(lie, m.rightLeg.pitch, 0f);
            m.leftLeg.pitch = MathHelper.lerp(lie, m.leftLeg.pitch, 0f);
            m.rightLeg.yaw = MathHelper.lerp(lie, m.rightLeg.yaw, 0.04f);
            m.leftLeg.yaw = MathHelper.lerp(lie, m.leftLeg.yaw, -0.04f);
            arm(m.rightArm, lie, -0.12f, 0f, 0.08f);
            arm(m.leftArm, lie, -0.12f, 0f, -0.08f);
            m.head.pitch = MathHelper.lerp(lie, m.head.pitch, -0.1f);
            m.head.yaw = MathHelper.lerp(lie, m.head.yaw, MathHelper.sin(clock * 0.004f) * 0.35f);
            m.body.yaw = MathHelper.lerp(lie, m.body.yaw, 0f);
        }
    }

    private enum Fidget { LAP, HAIR, LOOK_ROUND, FEET, HUG }

    /** Into a stare and out of it (a second, then quicker), and how slowly her head goes over to one side. */
    private static final float FIX_IN = 2.4f, FIX_OUT = 3.5f, TILT_RATE = 0.9f, TILT = 0.55f;
    /** A twitch: how often (ticks, roughly), and how long it takes to jerk and settle. */
    private static final float TWITCH_EVERY = 47f, TWITCH_TICKS = 4f;

    /**
     * She's stopped where she was to look at you. The server has her head on you already; this is the rest of
     * her. Arms straight down, feet together, and nothing moving, except the one thing: her head going slowly
     * over to one side and staying there, her arms wrapped round herself, her fingers going against her arm,
     * or her head jerking, now and then, as if something pulled it.
     */
    private static void fixated(PlayerEntityModel<StudentEntity> m, StudentEntity e, Easing s, float age, float standing, float seconds) {
        int doing = e.doing();
        boolean on = StudentEntity.isFixed(doing);
        if (on) s.fixKind = doing;
        s.fix = toward(s.fix, on ? 1f : 0f, on ? FIX_IN : FIX_OUT, seconds);
        s.tilt = toward(s.tilt, on && doing == StudentEntity.TILTED ? 1f : 0f, TILT_RATE, seconds);
        float w = s.fix * standing;
        float side = (e.getId() & 1) == 0 ? 1f : -1f;
        // Hers goes over further than anyone's could.
        if (s.tilt > 0.001f) m.head.roll += side * TILT * (e.hasPresence(StudentEntity.BENDS) ? BENT / TILT : 1f) * ease(s.tilt) * standing;
        if (w < 0.001f) return;
        arm(m.rightArm, w, 0.02f, 0f, 0.05f);
        arm(m.leftArm, w, 0.02f, 0f, -0.05f);
        m.rightLeg.yaw = MathHelper.lerp(w, m.rightLeg.yaw, 0f);
        m.leftLeg.yaw = MathHelper.lerp(w, m.leftLeg.yaw, 0f);
        m.rightLeg.pitch = MathHelper.lerp(w, m.rightLeg.pitch, 0f);
        m.leftLeg.pitch = MathHelper.lerp(w, m.leftLeg.pitch, 0f);
        switch (s.fixKind) {
            case StudentEntity.HELD_SELF -> {
                // Arms tight round herself, rocking very slightly from foot to foot.
                arm(m.rightArm, w, -1.12f, -0.88f, 0.1f);
                arm(m.leftArm, w, -0.98f, 0.9f, -0.1f);
                m.rightArm.pivotY -= 0.7f * w;
                m.leftArm.pivotY -= 0.7f * w;
                float rock = MathHelper.sin(age * 0.07f) * 0.045f * w;
                m.rightArm.roll += rock;
                m.leftArm.roll += rock;
                m.head.roll += rock * 0.6f;
            }
            case StudentEntity.DRUMMING -> {
                // One arm across her front, the other hand on it, and her fingers going: four quick taps, a rest.
                arm(m.leftArm, w, -0.85f, 0.7f, 0f);
                float bar = (age * 0.11f + e.getId() * 0.3f) % 1f;
                float tap = bar < 0.55f ? Math.max(0f, MathHelper.sin(bar / 0.55f * MathHelper.PI * 8f)) : 0f;
                arm(m.rightArm, w, -0.95f - 0.07f * tap, -0.6f, 0f);
            }
            case StudentEntity.TWITCHING -> {
                // Still, and then not: a jerk of the head that's gone again before you're sure you saw it.
                float into = (age + Math.floorMod(e.getId(), 13) * 7f) % TWITCH_EVERY;
                if (into < TWITCH_TICKS) {
                    float jerk = into < 1f ? into : 1f - (into - 1f) / (TWITCH_TICKS - 1f);
                    m.head.roll += side * 0.32f * jerk * w;
                    m.head.yaw += 0.14f * jerk * w;
                    m.rightArm.roll += 0.05f * jerk * w;
                }
            }
            default -> {
            }
        }
    }

    /** Sat on your sofa, talking. */
    private static void sofa(PlayerEntityModel<StudentEntity> m, StudentEntity e, Easing s, float clock, float age, float amount) {
        // Hands in her lap to begin with: that's where they come back to.
        arm(m.rightArm, amount, -0.62f, -0.38f, 0f);
        arm(m.leftArm, amount, -0.58f, 0.38f, 0f);
        m.head.pitch += 0.05f * amount;
        long slot = (long) (clock / SOFA_SLOT);
        float t = (clock % SOFA_SLOT) / SOFA_SLOT;
        int roll = mix(slot, e.getId() * 19L);
        Fidget[] mine = switch (kind(e)) {
            case SHY -> new Fidget[]{Fidget.LAP, Fidget.HUG, Fidget.HAIR, Fidget.LAP};
            case COLD -> new Fidget[]{Fidget.LAP, Fidget.LOOK_ROUND, Fidget.HUG};
            case SPORTY -> new Fidget[]{Fidget.FEET, Fidget.HAIR, Fidget.LOOK_ROUND};
            case GOSSIP -> new Fidget[]{Fidget.LOOK_ROUND, Fidget.LOOK_ROUND, Fidget.HAIR};
            case CHEERFUL -> new Fidget[]{Fidget.FEET, Fidget.LOOK_ROUND, Fidget.HAIR};
            case POLITE -> new Fidget[]{Fidget.LAP, Fidget.LAP, Fidget.HAIR};
        };
        Fidget f = mine[roll % mine.length];
        // Still wet, she keeps going back to her hair.
        if (s.wet > 0.5f && roll % 3 == 0) f = Fidget.HAIR;
        float w = held(t) * amount * (1f - s.speak);
        switch (f) {
            case HAIR -> {
                arm(m.rightArm, w, -2.55f + MathHelper.sin(age * 0.55f) * 0.12f, -0.2f, -0.25f + MathHelper.sin(age * 0.4f) * 0.08f);
                m.head.roll += 0.14f * w;
                m.head.pitch += 0.1f * w;
            }
            case LOOK_ROUND -> {
                m.head.yaw += MathHelper.sin(clock * 0.04f) * 0.7f * w;
                m.head.pitch -= 0.12f * w;
            }
            case FEET -> {
                float swing = MathHelper.sin(age * 0.32f) * 0.2f * w;
                m.rightLeg.pitch += swing;
                m.leftLeg.pitch -= swing;
            }
            case HUG -> {
                arm(m.rightArm, w, -1.05f, -0.85f, 0f);
                arm(m.leftArm, w, -0.95f, 0.85f, 0f);
                m.head.pitch += 0.2f * w;
            }
            default -> {
            }
        }
        float talking = amount * s.speak;
        if (talking > 0.01f) {
            float hands = (kind(e) == Personality.COLD || kind(e) == Personality.SHY ? 0.5f : 1f) * talking;
            arm(m.rightArm, hands, -0.8f + MathHelper.sin(age * 0.31f) * 0.3f, -0.3f + MathHelper.sin(age * 0.17f) * 0.22f, 0f);
            if (roll % 2 == 0) arm(m.leftArm, hands * 0.6f, -0.7f + MathHelper.sin(age * 0.26f + 1f) * 0.22f, 0.3f, 0f);
            m.head.pitch += MathHelper.sin(age * 0.23f) * 0.05f * talking;
        } else if (roll % 3 == 1) {
            // Listening: a nod now and then.
            m.head.pitch += Math.max(0f, MathHelper.sin(age * 0.4f)) * 0.08f * amount;
        }
        // Turned to you from the waist, not just the neck, when she's looking your way.
        float turn = MathHelper.clamp(m.head.yaw * 0.3f, -0.3f, 0.3f) * amount;
        m.body.yaw += turn;
        m.rightArm.pivotZ += MathHelper.sin(turn) * 5f;
        m.leftArm.pivotZ -= MathHelper.sin(turn) * 5f;
    }

    /**
     * Each tick: a rap of the knuckles on the door when the hand gets there, and drips off anyone who's
     * come in out of the rain. Done here and not as they're drawn, so a knock you can't see still sounds.
     */
    public static void tick(MinecraftClient c) {
        if (c.world == null || c.player == null || c.isPaused()) return;
        long now = System.currentTimeMillis();
        for (StudentEntity e : c.world.getEntitiesByClass(StudentEntity.class, c.player.getBoundingBox().expand(KNOCK_HEARD), x -> x.getPeek() == 0)) {
            Easing s = easing(e);
            int doing = e.doing();
            if (StudentEntity.isKnock(doing) && s.knockCount != e.doingCount()) {
                s.knockCount = e.doingCount();
                s.knockKind = doing;
                s.knockStart = now;
                s.rapped = 0;
            }
            if (StudentEntity.isKnock(s.knockKind) && s.knockCount == e.doingCount()) {
                int raps = StudentEntity.KNOCKS[s.knockKind];
                while (s.rapped < raps && now - s.knockStart >= StudentEntity.KNOCK_RAISE_MS + (long) s.rapped * StudentEntity.KNOCK_GAP_MS[s.knockKind]) {
                    s.rapped++;
                    float yaw = e.bodyYaw * MathHelper.RADIANS_PER_DEGREE;
                    double side = umbrellaHand(e) ? 0.3 : -0.3;
                    double x = e.getX() - MathHelper.sin(yaw) * 0.75 + MathHelper.cos(yaw) * side, z = e.getZ() + MathHelper.cos(yaw) * 0.75 + MathHelper.sin(yaw) * side;
                    float volume = s.knockKind == StudentEntity.KNOCKING_HARD ? 1f : s.knockKind == StudentEntity.KNOCKING_SOFT ? 0.45f : 0.75f;
                    c.world.playSound(x, e.getY() + 1.35, z, net.minecraft.sound.SoundEvents.BLOCK_WOOD_HIT, net.minecraft.sound.SoundCategory.NEUTRAL,
                            volume, 0.62f + BUZZ.nextFloat() * 0.08f, false);
                }
            }
            if (e.isWet() && BUZZ.nextInt(DRIP_ONE_IN) == 0) {
                double r = 0.28;
                c.world.addParticle(net.minecraft.particle.ParticleTypes.FALLING_WATER, e.getX() + (BUZZ.nextDouble() - 0.5) * 2 * r,
                        e.getY() + 0.4 + BUZZ.nextDouble() * (e.isSittingDown() ? 0.6 : 1.3), e.getZ() + (BUZZ.nextDouble() - 0.5) * 2 * r, 0, 0, 0);
            }
        }
    }

    /** A hand up, and a couple of waggles. */
    private static void waving(PlayerEntityModel<StudentEntity> m, float age, float amount) {
        arm(m.leftArm, amount, -2.75f, 0f, -0.2f + MathHelper.sin(age * 0.8f) * 0.3f);
    }

    /** Everything but the head, which the caller has already pointed at what they're looking at. */
    static void apply(PlayerEntityModel<StudentEntity> m, StudentEntity e, float age, float limbPos, float limbSpeed, boolean sitting) {
        // The id only staggers them, so keep it small: a float clock in the millions loses the part-ticks and steps.
        float clock = age + Math.floorMod(e.getId(), 997) * 173f;
        Easing s = easing(e);
        long now = System.currentTimeMillis();
        float seconds = Math.min(0.1f, (now - s.last) / 1000f);
        s.last = now;
        // Gone still, everything she does stops where it is: her own clock stands still while the world's goes on.
        age -= s.lag;
        clock -= s.lag;

        s.chat = toward(s.chat, e.isChatting() ? 1f : 0f, CHANGE_RATE, seconds);
        s.speak = toward(s.speak, e.isSpeaking() ? 1f : 0f, CHANGE_RATE, seconds);
        s.wave = toward(s.wave, e.isWaving() ? 1f : 0f, CHANGE_RATE, seconds);
        // Degrees a second over the last tick, which comes out the same however often they're drawn.
        float turning = Math.abs(MathHelper.wrapDegrees(e.bodyYaw - e.prevBodyYaw)) * 20f;
        s.turn = toward(s.turn, turning > SHUFFLE_FROM && limbSpeed < SHUFFLE_BELOW ? 1f : 0f, TURN_RATE, seconds);
        // Turning, the head goes first and the body comes round after it.
        float signed = MathHelper.clamp(MathHelper.wrapDegrees(e.bodyYaw - e.prevBodyYaw) * 20f / 180f, -1f, 1f);
        s.lead = toward(s.lead, sitting ? 0f : signed, LEAD_RATE, seconds);
        // Walking gets them breathing harder, and it takes a while to settle again. A fright does it all at once.
        float puffed = walkAmount(limbSpeed) * (kind(e) == Personality.SPORTY ? 0.35f : 0.7f);
        s.puff = toward(s.puff, puffed, puffed > s.puff ? PUFF_RISE : PUFF_FALL, seconds);
        s.breath += seconds * MathHelper.lerp(s.puff, BREATH_REST, BREATH_PUFFED) * (e.getMood() == StudentEntity.AFRAID ? 1.25f : 1f) * (1f - s.freeze);
        if (s.breath > 1000f) s.breath -= 1000f;

        // Sitting down and standing up go through the pose, not round it.
        float up = 1f - s.sat;
        if (up > 0.001f && m.riding) {
            m.rightLeg.pitch *= s.sat;
            m.leftLeg.pitch *= s.sat;
            m.rightLeg.yaw *= s.sat;
            m.leftLeg.yaw *= s.sat;
            m.rightArm.pitch += RIDING_ARM * up;
            m.leftArm.pitch += RIDING_ARM * up;
        }
        float walk = walkAmount(limbSpeed) * up;
        // On a sofa at someone's house, or in a bed, it's not a lesson: no writing, no chin in the hand.
        float home = s.act[StudentEntity.SOFA] + s.act[StudentEntity.LYING];
        if (s.sat > 0.01f) seated(m, e, clock, age, s.sat * (1f - Math.min(1f, home)), s.speak);
        if (walk > 0.001f) {
            walking(m, e, clock, age, walk, s.speak);
            gait(m, e, limbPos, limbSpeed, walk);
        }
        float still = (1f - walk) * up;
        if (still > 0.001f) {
            float busy = Math.min(1f, s.act[StudentEntity.KNOCKING] + s.act[StudentEntity.KNOCKING_HARD] + s.act[StudentEntity.KNOCKING_SOFT]
                    + s.act[StudentEntity.WATCH] + s.act[StudentEntity.IMPATIENT] + s.act[StudentEntity.HUGGING] + s.fix);
            idle(m, e, clock, age, still * (1f - s.chat) * (1f - busy));
            chatting(m, e, clock, age, still * s.chat, s.speak);
        }
        // Turning on the spot takes your feet with you.
        float stepping = sitting && s.from != null && s.clock < STEP_PART ? STEP_SIZE * MathHelper.sin(MathHelper.PI * s.clock / STEP_PART) : 0f;
        float shuffle = MathHelper.sin(age * 0.95f) * 0.32f * s.turn * up + MathHelper.sin(age * STEP_RATE) * stepping;
        m.rightLeg.pitch += shuffle;
        m.leftLeg.pitch -= shuffle;
        if (s.wave > 0.01f) waving(m, age, s.wave);
        visiting(m, e, s, clock, age, still, now);
        fixated(m, e, s, age, still, seconds);
        // Stopped to look at you, she hardly seems to breathe at all.
        breathe(m, s, (1f - 0.5f * ease(s.lie)) * (1f - 0.85f * s.fix));
        m.head.yaw += s.lead * TURN_LEAD;
        // In the snow, standing about out under the sky, the cold gets into them.
        boolean outInSnow = com.kokuhaku.game.Schedule.isSnowDay(ClientRun.day) && !com.kokuhaku.world.MenuRoom.holds(e) && e.getWorld().isSkyVisible(e.getBlockPos().up(2));
        s.cold = toward(s.cold, outInSnow ? 1f : 0f, COLD_RATE, seconds);
        if (s.cold > 0.01f) cold(m, e, clock, age, s.cold * still * (1f - s.chat), s.cold * walk);
        watching(m, e, clock, sitting);
        eyeing(m, e, s, clock, sitting, seconds);
        startled(m, e, s, now, sitting);
        // Theirs went when yours did, or they only thought it had: a look, and back in the pocket.
        long[] b = BUZZED.get(e);
        if (b != null) {
            if (now > b[1]) BUZZED.remove(e);
            else if (now >= b[0] && !sitting) {
                float w = ease((now - b[0]) / 250f) * ease((b[1] - now) / 300f);
                arm(m.rightArm, w, -1.15f, -0.4f, 0f);
                arm(m.leftArm, w, -0.9f, 0.3f, 0f);
                m.head.pitch += 0.5f * w;
            }
        }

        float bow = ease(s.act[StudentEntity.BOWING]) * still;
        if (bow > 0.001f) bow(m, bow);
        // Still, her head stays where it was when it took her, whatever she was looking at. Turned to you, it stays on you.
        if (s.freeze > 0.001f && !e.hasPresence(StudentEntity.FACING) && !headHeld(e)) {
            if (!s.headCaught) {
                s.headCaught = true;
                s.frozenYaw = m.head.yaw;
                s.frozenPitch = m.head.pitch;
            }
            m.head.yaw = MathHelper.lerp(s.freeze, m.head.yaw, s.frozenYaw);
            m.head.pitch = MathHelper.lerp(s.freeze, m.head.pitch, s.frozenPitch);
        }
        m.hat.copyTransform(m.head);

        m.jacket.copyTransform(m.body);
        m.rightSleeve.copyTransform(m.rightArm);
        m.leftSleeve.copyTransform(m.leftArm);
        m.rightPants.copyTransform(m.rightLeg);
        m.leftPants.copyTransform(m.leftLeg);
    }

    /** How far forward a bow goes at the front of the class, in radians: a proper one, not a nod. */
    private static final float BOW_DEPTH = 0.62f, WAIST = 12f, SHOULDER = 10f;

    /** From the waist, hands down by the thighs, eyes on the floor. The legs stay where they are. */
    private static void bow(PlayerEntityModel<StudentEntity> m, float w) {
        float a = BOW_DEPTH * w, cos = MathHelper.cos(a), sin = MathHelper.sin(a);
        m.body.pitch += a;
        m.body.pivotY = WAIST - WAIST * cos;
        m.body.pivotZ = -WAIST * sin;
        m.head.pivotY = m.body.pivotY;
        m.head.pivotZ = m.body.pivotZ;
        m.head.pitch = MathHelper.lerp(w, m.head.pitch, a + 0.25f);
        m.head.yaw *= 1f - w;
        float shoulderY = WAIST - SHOULDER * cos, shoulderZ = -SHOULDER * sin;
        m.rightArm.pivotY = shoulderY;
        m.rightArm.pivotZ = shoulderZ;
        m.leftArm.pivotY = shoulderY;
        m.leftArm.pivotZ = shoulderZ;
        arm(m.rightArm, w, a, 0f, 0.05f);
        arm(m.leftArm, w, a, 0f, -0.05f);
    }

    /**
     * Cold. Their free hand (the other one has the umbrella) hugged across their front, shoulders up and
     * chin down, a stamp of the feet now and then, and a shiver. Walking, they just keep their arms in.
     */
    private static void cold(PlayerEntityModel<StudentEntity> m, StudentEntity e, float clock, float age, float standing, float walking) {
        if (standing > 0.001f) {
            arm(m.leftArm, standing, -1.05f, 0.95f, 0f);
            m.head.pitch += 0.16f * standing;
            // A bout of stamping, then standing it out.
            float stamping = MathHelper.clamp((MathHelper.sin(clock * 0.045f + e.getId()) - 0.55f) * 4f, 0f, 1f) * standing;
            float stamp = MathHelper.sin(age * 0.7f) * 0.22f * stamping;
            m.rightLeg.pitch += stamp;
            m.leftLeg.pitch -= stamp;
            float shiver = MathHelper.sin(age * 2.6f + e.getId()) * 0.025f * standing;
            m.leftArm.roll += shiver;
            m.head.roll += shiver * 0.6f;
        }
        if (walking > 0.001f) {
            m.leftArm.pitch *= 1f - 0.6f * walking;
            m.leftArm.roll -= 0.08f * walking;
            m.head.pitch += 0.1f * walking;
        }
    }

    /** Your own player, if it's there to be looked at. */
    private static net.minecraft.entity.player.PlayerEntity you() {
        MinecraftClient c = MinecraftClient.getInstance();
        return c.player != null && ClientRun.active && !ClientRun.ghost ? c.player : null;
    }

    /** How far round to turn the head (radians, from the body) to face a point, as far as a neck goes. */
    private static float headToward(StudentEntity e, double x, double z) {
        float yaw = (float) Math.toDegrees(Math.atan2(z - e.getZ(), x - e.getX())) - 90f;
        return MathHelper.clamp(MathHelper.wrapDegrees(yaw - e.bodyYaw), -75f, 75f) * ((float) Math.PI / 180f);
    }

    /**
     * Scared, or grieving, they keep an eye on everyone, and that includes you: a look from across the
     * room, held a moment too long, and away again. Each of them on their own time.
     */
    private static void watching(PlayerEntityModel<StudentEntity> m, StudentEntity e, float clock, boolean sitting) {
        if (e.getMood() == StudentEntity.AT_EASE || e.isSpeaking() || e.isChatting() || e.isTalking()) return;
        var p = you();
        if (p == null || p.squaredDistanceTo(e) > WATCH_REACH * WATCH_REACH) return;
        long slot = (long) (clock / WATCH_SLOT);
        float at = clock % WATCH_SLOT;
        if (mix(slot, e.getId() * 53L) % 4 != 0 || at >= WATCH_LENGTH) return;
        float w = held(at / WATCH_LENGTH);
        m.head.yaw = MathHelper.lerp(w, m.head.yaw, headToward(e, p.getX(), p.getZ()));
        double down = p.getEyeY() - e.getEyeY(), across = Math.sqrt(p.squaredDistanceTo(e.getX(), p.getY(), e.getZ()));
        m.head.pitch = MathHelper.lerp(w, m.head.pitch, MathHelper.clamp((float) -Math.atan2(down, Math.max(0.5, across)), -0.6f, 0.6f));
    }

    /** An ordinary look at you: how often there's a chance of one, one in how many, how long, how near you are, and how far a neck turns. */
    private static final int GLANCE_YOU_SLOT = 330, GLANCE_YOU_ONE_IN = 8, GLANCE_YOU_LENGTH = 34;
    private static final double GLANCE_YOU_REACH = 10;
    private static final float NECK_LIMIT = 75f;
    /**
     * Hers, held a beat too long: how often, how long it takes to come round, how long anyone else would have held
     * it, how much longer she does, and how quickly it's dropped. Then how far her head goes over, past where a neck
     * goes, how long that takes, and how far round she'll turn her head to keep you in it.
     */
    private static final int LINGER_SLOT = 280, LINGER_ONE_IN = 4, LINGER_IN = 14, LINGER_NORMAL = 26, LINGER_OVER = 64, LINGER_DROP = 3;
    private static final double LINGER_REACH = 16;
    private static final float BENT = 1.2f, BEND_TICKS = 55f, LINGER_NECK = 98f;

    /** How far round to face a point (radians from the body), up to a limit in degrees. */
    private static float headToward(StudentEntity e, double x, double z, float limit) {
        float yaw = (float) Math.toDegrees(Math.atan2(z - e.getZ(), x - e.getX())) - 90f;
        return MathHelper.clamp(MathHelper.wrapDegrees(yaw - e.bodyYaw), -limit, limit) * ((float) Math.PI / 180f);
    }

    /**
     * Everyone looks at you now and then, the way people do: a glance, and away. She looks a beat too long, and when
     * she's done it's dropped all at once, as if she'd been caught. Later in the month her head goes over while she
     * looks, slowly, further than a neck goes.
     */
    /**
     * The server's turning her head itself (a head that follows you round at her desk, the whole class turning round
     * in homeroom): sat with nothing of her own running. Nothing here pulls it anywhere else.
     */
    private static boolean headHeld(StudentEntity e) {
        return e.isAiDisabled() && e.isSittingDown();
    }

    private static void eyeing(PlayerEntityModel<StudentEntity> m, StudentEntity e, Easing s, float clock, boolean sitting, float seconds) {
        s.eyeing = 0f;
        s.overdue = 0f;
        if (s.freeze > 0.5f || s.fix > 0.05f || e.isSpeaking() || e.isChatting() || e.isTalking() || e.isFlustered() || e.isStaring() || headHeld(e)) return;
        var p = you();
        if (p == null) return;
        double d2 = p.squaredDistanceTo(e);
        boolean hers = e.hasPresence(StudentEntity.LINGERS);
        float w;
        if (hers) {
            if (d2 > LINGER_REACH * LINGER_REACH) return;
            long slot = (long) (clock / LINGER_SLOT);
            float at = clock % LINGER_SLOT;
            int length = LINGER_IN + LINGER_NORMAL + LINGER_OVER;
            if (mix(slot, e.getId() * 61L) % LINGER_ONE_IN != 0 || at >= length + LINGER_DROP) return;
            // Round to you as anyone would, held, held, and then gone in a moment.
            w = at < LINGER_IN ? ease(at / LINGER_IN) : at < length ? 1f : 1f - ease((at - length) / LINGER_DROP);
            s.overdue = MathHelper.clamp((at - LINGER_IN - LINGER_NORMAL) / LINGER_OVER, 0f, 1f) * (at < length ? 1f : w);
            if (e.hasPresence(StudentEntity.BENDS)) {
                float over = ease(MathHelper.clamp((at - LINGER_IN) / BEND_TICKS, 0f, 1f)) * w;
                float side = (e.getId() & 1) == 0 ? 1f : -1f;
                m.head.roll += side * BENT * over;
            }
        } else {
            if (e.getMood() != StudentEntity.AT_EASE || d2 > GLANCE_YOU_REACH * GLANCE_YOU_REACH) return;
            long slot = (long) (clock / GLANCE_YOU_SLOT);
            float at = clock % GLANCE_YOU_SLOT;
            if (mix(slot, e.getId() * 67L) % GLANCE_YOU_ONE_IN != 0 || at >= GLANCE_YOU_LENGTH) return;
            w = held(at / GLANCE_YOU_LENGTH) * (sitting ? 0.7f : 1f);
        }
        s.eyeing = w;
        m.head.yaw = MathHelper.lerp(w, m.head.yaw, headToward(e, p.getX(), p.getZ(), hers && e.hasPresence(StudentEntity.BENDS) ? LINGER_NECK : NECK_LIMIT));
        double down = p.getEyeY() - e.getEyeY(), across = Math.sqrt(p.squaredDistanceTo(e.getX(), p.getY(), e.getZ()));
        m.head.pitch = MathHelper.lerp(w, m.head.pitch, MathHelper.clamp((float) -Math.atan2(down, Math.max(0.5, across)), -0.6f, 0.6f));
    }

    /** A blink: how often there's a chance of one (ticks), and how long the lid takes to come down and up again. */
    private static final int BLINK_SLOT = 64, BLINK_SKIP_ONE_IN = 4;
    private static final float BLINK_TICKS = 3f;

    /**
     * How shut their eyes are this moment, 0 to 1: a blink every few seconds, now and then two together. Never while
     * they've gone still, or stopped to stare, or turned to look at you and held it: that's when nobody blinks.
     */
    static float eyesShut(StudentEntity e, float age) {
        Easing s = easing(e);
        if (s.freeze > 0.05f || s.fix > 0.3f || s.overdue > 0f || e.hasPresence(StudentEntity.FACING) || e.isStaring() && e.hasPresence(StudentEntity.LINGERS)) return 0f;
        float clock = own(e, age) + Math.floorMod(e.getId(), 997) * 53f;
        long slot = (long) (clock / BLINK_SLOT);
        int roll = mix(slot, e.getId() * 43L);
        if (roll % BLINK_SKIP_ONE_IN == 0) return 0f;
        float at = clock % BLINK_SLOT - roll % (BLINK_SLOT - 12);
        // Two in a row, once in a while.
        if (roll % 9 == 1 && at > BLINK_TICKS + 2f) at -= BLINK_TICKS + 2f;
        if (at < 0f || at > BLINK_TICKS) return 0f;
        return 1f - Math.abs(at / BLINK_TICKS * 2f - 1f);
    }

    /** Whether she's holding a look at you longer than anyone would, 0..1: for anything that wants to sound it. */
    public static float overdue(StudentEntity e) {
        return easing(e).overdue;
    }

    /**
     * Someone tears past close enough to touch, or a car comes too near: they jump. Hands up, head back
     * and round to it, and then it's gone and they feel a bit silly. Not again for a while.
     */
    private static void startled(PlayerEntityModel<StudentEntity> m, StudentEntity e, Easing s, long now, boolean sitting) {
        if (now - s.lookedAt > STARTLE_LOOK_MS) {
            s.lookedAt = now;
            boolean steady = Math.abs(e.getX() - e.prevX) + Math.abs(e.getZ() - e.prevZ) < STARTLE_SPEED;
            if (steady && now - s.startledAt > STARTLE_REST_MS) {
                for (net.minecraft.entity.Entity o : e.getWorld().getOtherEntities(e, e.getBoundingBox().expand(Math.max(STARTLE_REACH, CAR_REACH)))) {
                    double dx = o.getX() - o.prevX, dz = o.getZ() - o.prevZ, speed = Math.sqrt(dx * dx + dz * dz);
                    boolean car = "trepscars".equals(net.minecraft.registry.Registries.ENTITY_TYPE.getId(o.getType()).getNamespace());
                    double reach = car ? CAR_REACH : STARTLE_REACH;
                    if (speed < (car ? CAR_SPEED : STARTLE_SPEED) || o.squaredDistanceTo(e) > reach * reach) continue;
                    // Further in a tick than anything runs or drives: it was put there, it didn't come rushing past.
                    if (speed > TELEPORTED) continue;
                    if (o instanceof StudentEntity other && other.getPeek() != 0) continue;
                    // Cars going by in their lane are just traffic. One coming straight at them isn't.
                    if (car) {
                        double ox = e.getX() - o.getX(), oz = e.getZ() - o.getZ();
                        boolean coming = ox * dx + oz * dz > 0;
                        double miss = Math.abs(dx * oz - dz * ox) / speed;
                        if (!coming || miss > CAR_MISS) continue;
                    }
                    startle(s, e, o, now);
                    break;
                }
            }
            // Come up right behind someone without them seeing, and they jump when they do. Once, till you've gone away again.
            // Not anyone sitting down: walking behind chairs is just getting about a classroom.
            if (!sitting) for (net.minecraft.entity.player.PlayerEntity p : e.getWorld().getPlayers()) {
                if (p.isSpectator() || p.isInvisible()) continue;
                double d = p.squaredDistanceTo(e);
                if (d > CREPT_GONE * CREPT_GONE) {
                    s.crept.remove(p.getUuid());
                    continue;
                }
                if (d > CREPT_REACH * CREPT_REACH || s.crept.contains(p.getUuid())) continue;
                float toThem = (float) Math.toDegrees(Math.atan2(p.getZ() - e.getZ(), p.getX() - e.getX())) - 90f;
                if (Math.abs(MathHelper.wrapDegrees(toThem - e.getHeadYaw())) < UNSEEN_FROM) {
                    // Seen coming: no surprise, now or while they stay close.
                    s.crept.add(p.getUuid());
                    continue;
                }
                s.crept.add(p.getUuid());
                if (now - s.startledAt > STARTLE_REST_MS) startle(s, e, p, now);
            }
        }
        long since = now - s.startledAt;
        // A crack of thunder that hasn't reached them yet.
        if (s.startledAt == 0 || since < 0 || since > RELIEF_UNTIL_MS) return;
        if (since < STARTLE_RISE_MS) s.puff = Math.max(s.puff, 0.9f);
        float w = since < STARTLE_RISE_MS ? ease(since / (float) STARTLE_RISE_MS) : (float) Math.exp(-(since - STARTLE_RISE_MS) / (double) STARTLE_FADE_MS);
        // The quiet ones jump the most; the cold ones barely.
        w *= switch (kind(e)) {
            case SHY -> 1.15f;
            case COLD -> 0.55f;
            case SPORTY -> 0.8f;
            default -> 1f;
        };
        w = Math.min(1f, w);
        float to = MathHelper.clamp(MathHelper.wrapDegrees(s.startleFrom - e.bodyYaw), -75f, 75f) * ((float) Math.PI / 180f);
        m.head.yaw = MathHelper.lerp(w, m.head.yaw, to);
        m.head.pitch -= 0.28f * w;
        float arms = sitting ? 0.5f : 1f;
        arm(m.rightArm, w * arms, -1.45f, -0.55f, 0f);
        arm(m.leftArm, w * arms, -1.35f, 0.55f, 0f);
        // Then it's nothing, and a hand goes to the chest while the heart slows down. Not the cold ones.
        if (kind(e) != Personality.COLD) {
            float relief = ease((since - RELIEF_FROM_MS) / 450f) * ease((RELIEF_UNTIL_MS - since) / 700f) * (1f - w);
            arm(m.rightArm, relief, -1.15f, -0.7f, 0f);
            m.head.pitch += 0.12f * relief;
        }
        if (!sitting) {
            // Back onto the heels.
            m.rightLeg.pitch -= 0.12f * w;
            m.leftLeg.pitch += 0.08f * w;
        }
    }

    /** How far a bolt makes people jump, and how much later the crack reaches each block further off (ms). */
    private static final double THUNDER_REACH = 48;
    private static final long THUNDER_DELAY_PER_BLOCK = 6, THUNDER_JITTER = 160;

    /**
     * A bolt comes down: everyone in reach of it jumps and looks round at it, those nearest first and the
     * rest a beat later as the crack rolls out to them, the way a crowd flinches. Not anyone who's only
     * just had a fright.
     */
    public static void thunder(net.minecraft.entity.Entity bolt) {
        long now = System.currentTimeMillis();
        for (StudentEntity e : bolt.getWorld().getEntitiesByClass(StudentEntity.class, bolt.getBoundingBox().expand(THUNDER_REACH), x -> x.getPeek() == 0)) {
            Easing s = easing(e);
            if (now - s.startledAt < STARTLE_REST_MS) continue;
            double d = Math.sqrt(e.squaredDistanceTo(bolt));
            startle(s, e, bolt, now + 40 + (long) (d * THUNDER_DELAY_PER_BLOCK) + BUZZ.nextInt((int) THUNDER_JITTER));
        }
    }

    private static void startle(Easing s, StudentEntity e, net.minecraft.entity.Entity from, long now) {
        s.startledAt = now;
        s.startleFrom = (float) Math.toDegrees(Math.atan2(from.getZ() - e.getZ(), from.getX() - e.getX())) - 90f;
    }

    /** Side to side, degrees: standing on one leg more than the other, or rolling from foot to foot as they walk. */
    static float lean(StudentEntity e, float age, float limbPos, float limbSpeed, boolean sitting) {
        if (sitting) return 0f;
        age = own(e, age);
        float walk = walkAmount(limbSpeed), sway = kind(e) == Personality.COLD ? 0.7f : kind(e) == Personality.SPORTY ? 1.8f : 1.3f;
        return MathHelper.lerp(walk, MathHelper.sin((age + Math.floorMod(e.getId(), 997) * 91f) * 0.017f) * 1.5f, MathHelper.cos(limbPos * STRIDE_RATE) * sway);
    }

    /** Up onto each step and down off it. */
    static float bob(StudentEntity e, float limbPos, float limbSpeed) {
        float height = kind(e) == Personality.SPORTY ? 0.05f : kind(e) == Personality.COLD ? 0.02f : 0.035f;
        // Frightened or grieving, nobody bounces along.
        if (e.getMood() == StudentEntity.AFRAID || e.getMood() == StudentEntity.GRIEVING) height *= 0.5f;
        // Highest over the foot that's taking the weight, a little higher on the stronger side.
        float s = MathHelper.sin(limbPos * STRIDE_RATE);
        return Math.abs(s) * height * (s > 0 ? 1f : 0.88f) * walkAmount(limbSpeed);
    }
}
