package com.kokuhaku.client;

import com.kokuhaku.entity.StudentEntity;
import com.kokuhaku.game.Countryside;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.util.math.MathHelper;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * How the people out in the hamlets stand at their work (Countryside): bent double over the rice, sweeping with a
 * long broom, mending a net in their lap with their legs over the edge of the jetty, hands together at a grave,
 * rowing, or quite still at the end of a dark lane. Drawn over whatever Mannerisms has already done with them, and
 * eased in and out, so nobody snaps into a pose.
 */
public final class FolkPoses {
    /** How far they bend at the waist (radians), stooped over the paddy, sweeping, praying. */
    private static final float STOOP_BEND = 1.05f, SWEEP_BEND = 0.32f, PRAY_BEND = 0.18f;
    /** How much lower a passenger sits than a player would, in a boat. */
    private static final float IN_BOAT = 0.35f;
    private static final float EASE_PER_SECOND = 2.2f;

    private static final class State {
        int doing = -1;
        float amount;
        long last = System.currentTimeMillis();
    }

    private static final Map<StudentEntity, State> STATES = new WeakHashMap<>();

    private FolkPoses() {
    }

    /** How far to draw them lower than where they are: a passenger in a boat sits down in it. */
    public static float drop(StudentEntity e) {
        return Countryside.isFolk(e) && e.hasVehicle() ? IN_BOAT : 0f;
    }

    private static float ease(float t) {
        t = MathHelper.clamp(t, 0f, 1f);
        return t * t * (3f - 2f * t);
    }

    private static void toward(ModelPart part, float w, float pitch, float yaw, float roll) {
        part.pitch = MathHelper.lerp(w, part.pitch, pitch);
        part.yaw = MathHelper.lerp(w, part.yaw, yaw);
        part.roll = MathHelper.lerp(w, part.roll, roll);
    }

    /**
     * Bent forward at the waist with the hips kept where they are: the body turns about the neck, so the neck (and
     * the head and shoulders with it) comes forward and down.
     */
    private static void bend(PlayerEntityModel<StudentEntity> m, float angle) {
        float c = MathHelper.cos(angle), s = MathHelper.sin(angle);
        float neckY = 12f - 12f * c, neckZ = -12f * s;
        m.body.pitch = angle;
        m.body.pivotY = neckY;
        m.body.pivotZ = neckZ;
        m.head.pivotY = neckY;
        m.head.pivotZ = neckZ;
        float shoulder = m.rightArm.pivotY;
        m.rightArm.pivotY = neckY + shoulder * c;
        m.rightArm.pivotZ = neckZ + shoulder * s;
        m.leftArm.pivotY = neckY + shoulder * c;
        m.leftArm.pivotZ = neckZ + shoulder * s;
    }

    private static void copy(PlayerEntityModel<StudentEntity> m) {
        m.hat.copyTransform(m.head);
        m.jacket.copyTransform(m.body);
        m.rightSleeve.copyTransform(m.rightArm);
        m.leftSleeve.copyTransform(m.leftArm);
        m.rightPants.copyTransform(m.rightLeg);
        m.leftPants.copyTransform(m.leftLeg);
    }

    /** Called with the model posed for this frame, before it's drawn. */
    public static void pose(PlayerEntityModel<StudentEntity> m, StudentEntity e, float age, float limbSpeed) {
        if (!Countryside.isFolk(e)) return;
        int doing = e.hasVehicle() ? -2 : e.doing();
        State st = STATES.computeIfAbsent(e, k -> new State());
        long now = System.currentTimeMillis();
        float seconds = Math.min(0.25f, (now - st.last) / 1000f);
        st.last = now;
        boolean posed = doing == -2 || doing >= Countryside.STOOP && doing <= Countryside.EDGE;
        if (posed && doing != st.doing && st.amount <= 0.01f) st.doing = doing;
        boolean in = posed && doing == st.doing;
        st.amount = MathHelper.clamp(st.amount + (in ? 1 : -1) * seconds * EASE_PER_SECOND, 0f, 1f);
        if (!in && st.amount <= 0.01f) st.doing = posed ? doing : -1;
        // Walking off somewhere, they straighten up.
        float w = ease(st.amount) * (1f - MathHelper.clamp(limbSpeed * 2.5f, 0f, 1f) * (st.doing == -2 ? 0f : 1f));
        if (w <= 0.001f || st.doing == -1) return;
        float phase = age + Math.floorMod(e.getId(), 97) * 13f;
        switch (st.doing) {
            case Countryside.STOOP -> {
                // Bent double over the rice, planting or weeding, a hand at a time.
                bend(m, STOOP_BEND * w);
                float work = phase * 0.16f;
                toward(m.rightArm, w, -0.35f + MathHelper.sin(work) * 0.28f, -0.1f, 0.08f);
                toward(m.leftArm, w, -0.3f + MathHelper.sin(work + 2.2f) * 0.28f, 0.1f, -0.08f);
                toward(m.head, w, 0.85f, MathHelper.sin(phase * 0.02f) * 0.2f, 0f);
                toward(m.rightLeg, w, 0f, 0f, 0.07f);
                toward(m.leftLeg, w, 0f, 0f, -0.07f);
            }
            case Countryside.SWEEP -> {
                // A long broom swung side to side across the gravel, the left hand higher up the handle.
                bend(m, SWEEP_BEND * w);
                float sweep = MathHelper.sin(phase * 0.2f);
                toward(m.rightArm, w, -0.55f + Math.abs(sweep) * 0.12f, -0.2f + sweep * 0.45f, 0f);
                toward(m.leftArm, w, -0.95f + Math.abs(sweep) * 0.1f, 0.55f + sweep * 0.35f, 0f);
                toward(m.head, w, 0.5f, sweep * 0.15f, 0f);
                m.body.yaw = MathHelper.lerp(w, m.body.yaw, sweep * 0.12f);
            }
            case Countryside.MEND -> {
                // A net across their knees, both hands working at it, head down; legs over the edge.
                float knot = phase * 0.45f;
                toward(m.rightArm, w, -0.85f + MathHelper.sin(knot) * 0.12f, -0.28f, 0f);
                toward(m.leftArm, w, -0.8f + MathHelper.sin(knot + 1.6f) * 0.12f, 0.32f, 0f);
                toward(m.head, w, 0.55f, MathHelper.sin(phase * 0.015f) * 0.15f, 0f);
                dangle(m, w, phase);
            }
            case Countryside.EDGE -> dangle(m, w, phase);
            case Countryside.PRAY -> {
                // Hands together, head bowed.
                bend(m, PRAY_BEND * w);
                toward(m.rightArm, w, -1.12f, -0.42f, 0.05f);
                toward(m.leftArm, w, -1.12f, 0.42f, -0.05f);
                toward(m.head, w, 0.42f, 0f, 0f);
            }
            case Countryside.WATCH -> {
                // Nothing moves. Arms straight down, feet together, looking out at the dark.
                toward(m.rightArm, w, 0f, 0f, 0.03f);
                toward(m.leftArm, w, 0f, 0f, -0.03f);
                toward(m.rightLeg, w, 0f, 0f, 0f);
                toward(m.leftLeg, w, 0f, 0f, 0f);
                toward(m.head, w, -0.05f, 0f, 0f);
            }
            case -2 -> {
                // Rowing: sat in the boat, legs out in front, leaning into each pull.
                float pull = MathHelper.sin(phase * 0.22f);
                bend(m, (0.12f + 0.14f * pull) * w);
                toward(m.rightArm, w, -1.15f + pull * 0.45f, -0.18f, 0f);
                toward(m.leftArm, w, -1.15f + pull * 0.45f, 0.18f, 0f);
                toward(m.rightLeg, w, -1.41f, 0.31f, 0f);
                toward(m.leftLeg, w, -1.41f, -0.31f, 0f);
                toward(m.head, w, 0.1f, 0f, 0f);
            }
            default -> {
            }
        }
        copy(m);
    }

    /** Sat on an edge, the legs hanging over it and swinging a little. */
    private static void dangle(PlayerEntityModel<StudentEntity> m, float w, float phase) {
        float swing = MathHelper.sin(phase * 0.05f) * 0.12f;
        toward(m.rightLeg, w, -0.95f + swing, 0.12f, 0f);
        toward(m.leftLeg, w, -0.95f - swing, -0.12f, 0f);
    }
}
