package com.kokuhaku.client;

import com.kokuhaku.KokuhakuClient;
import com.kokuhaku.entity.StudentEntity;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

/**
 * Everything to do with being taken: her hauling you down the hall, you limp on
 * the floor behind her, you tied to the chair, and her in the room, who's never
 * still and who answers what you say with her whole body.
 */
final class HerPoses {
    /** What she's doing about what you just said. */
    static final int AT_EASE = 0, DELIGHTED = 1, HURT = 2, LEANING_IN = 3;

    private enum Idle { BREATHE, HAIR, BEHIND_HER_BACK, LOOKS_AT_THE_ROPES, HANDS_TOGETHER, TILTS, SWAYS }

    private static final int SLOT = 150;
    private static final float FADE = 0.18f, PX = 1f / 16f;
    private static final Identifier ROPE = new Identifier(KokuhakuClient.MOD_ID, "textures/entity/rope.png");

    private HerPoses() {
    }

    private static float ease(float t) {
        t = MathHelper.clamp(t, 0f, 1f);
        return t * t * (3f - 2f * t);
    }

    private static void arm(ModelPart part, float w, float pitch, float yaw, float roll) {
        part.pitch = MathHelper.lerp(w, part.pitch, pitch);
        part.yaw = MathHelper.lerp(w, part.yaw, yaw);
        part.roll = MathHelper.lerp(w, part.roll, roll);
    }

    private static void sleeves(PlayerEntityModel<StudentEntity> m) {
        m.rightSleeve.copyTransform(m.rightArm);
        m.leftSleeve.copyTransform(m.leftArm);
        m.jacket.copyTransform(m.body);
    }

    /** Hip height, and hips to shoulders, in model pixels: she bends at the hips, and her legs stay where they're planted. */
    private static final float WAIST = 12f, SHOULDER = 10f;

    /** From the hips, forward (or back, below zero). Head and arms go with the shoulders; the legs don't move. */
    private static void bend(PlayerEntityModel<StudentEntity> m, float a) {
        float cos = MathHelper.cos(a), sin = MathHelper.sin(a);
        m.body.pitch = a;
        m.body.pivotY = WAIST - WAIST * cos;
        m.body.pivotZ = -WAIST * sin;
        m.head.pivotY = m.body.pivotY;
        m.head.pivotZ = m.body.pivotZ;
        float shoulderY = WAIST - SHOULDER * cos, shoulderZ = -SHOULDER * sin;
        m.rightArm.pivotY = shoulderY;
        m.rightArm.pivotZ = shoulderZ;
        m.leftArm.pivotY = shoulderY;
        m.leftArm.pivotZ = shoulderZ;
    }

    /**
     * Going backwards with your ankle in both fists: bent over it, then throwing her weight back as she steps,
     * and bending to it again while she gets her breath, with her eyes on your face, or over her shoulder.
     */
    static void hauling(PlayerEntityModel<StudentEntity> m, float age, float look) {
        float behind = Math.abs(look), effort = Dragging.effort();
        float shake = MathHelper.sin(age * 2.3f) * 0.03f * effort;
        bend(m, Dragging.lean);
        // Both fists on the one ankle, arms all but straight, shaking with it as she heaves.
        arm(m.rightArm, 1f, Dragging.armPitch + shake, Dragging.rightYaw, 0f);
        arm(m.leftArm, 1f, Dragging.armPitch - shake, Dragging.leftYaw, 0f);
        // Her eyes on yours; her head goes over on one side as she heaves, and round over her shoulder when she stops.
        m.head.pitch = MathHelper.lerp(behind, Dragging.headPitch + shake, 0.05f);
        m.head.yaw = MathHelper.lerp(behind, MathHelper.sin(age * 0.05f) * 0.08f, look * 1.25f);
        m.head.roll = (0.2f * effort + MathHelper.sin(age * 0.03f) * 0.1f) * (1f - behind);
        m.rightLeg.pitch = Dragging.rightLeg;
        m.leftLeg.pitch = Dragging.leftLeg;
        m.rightLeg.yaw = 0.05f;
        m.leftLeg.yaw = -0.05f;
        m.rightLeg.roll = 0f;
        m.leftLeg.roll = 0f;
        m.rightPants.copyTransform(m.rightLeg);
        m.leftPants.copyTransform(m.leftLeg);
        m.hat.copyTransform(m.head);
        sleeves(m);
    }

    /**
     * Dragged by one ankle, on your back: that leg up in her hands, the other trailing on the carpet, your arms
     * over your head along the floor and left behind each time you're pulled, and once or twice one of them
     * coming up at her. Your own head isn't drawn: you're looking out of it.
     */
    static void dragged(PlayerEntityModel<StudentEntity> m, float age) {
        m.head.visible = false;
        m.hat.visible = false;
        m.leftLeg.pitch = -Dragging.raised;
        m.leftLeg.yaw = 0f;
        m.leftLeg.roll = -0.04f;
        m.rightLeg.pitch = Dragging.freeLeg;
        m.rightLeg.yaw = 0.1f;
        m.rightLeg.roll = Dragging.freeSpread;
        arm(m.rightArm, 1f, Dragging.rightArm, 0f, Dragging.rightSplay);
        arm(m.leftArm, 1f, Dragging.leftArm, 0f, Dragging.leftSplay);
        m.rightPants.copyTransform(m.rightLeg);
        m.leftPants.copyTransform(m.leftLeg);
        sleeves(m);
    }

    /** Sat in the chair with your hands behind you. Only your own body: you're looking out of the head. */
    static void tied(PlayerEntityModel<StudentEntity> m) {
        m.head.visible = false;
        m.hat.visible = false;
        arm(m.rightArm, 1f, 0.45f, 0f, 0.1f);
        arm(m.leftArm, 1f, 0.45f, 0f, -0.1f);
        // Your legs are tied together.
        m.rightLeg.yaw = 0f;
        m.leftLeg.yaw = 0f;
        m.rightLeg.roll = 0f;
        m.leftLeg.roll = 0f;
        m.rightPants.copyTransform(m.rightLeg);
        m.leftPants.copyTransform(m.leftLeg);
        sleeves(m);
    }

    private static Idle idleNow(long slot, float age) {
        Idle[] all = Idle.values();
        int roll = (int) ((slot * 2654435761L) >>> 7 & Integer.MAX_VALUE);
        return all[roll % all.length];
    }

    private static void idle(PlayerEntityModel<StudentEntity> m, float age, float how) {
        long slot = (long) (age / SLOT);
        float t = (age % SLOT) / SLOT, w = ease(t / FADE) * ease((1f - t) / FADE) * how;
        switch (idleNow(slot, age)) {
            case HAIR -> {
                arm(m.rightArm, w, -2.55f, -0.35f, -0.3f + MathHelper.sin(age * 0.5f) * 0.1f);
                m.head.roll += 0.14f * w;
            }
            case BEHIND_HER_BACK -> {
                arm(m.rightArm, w, 0.5f, 0f, 0.14f);
                arm(m.leftArm, w, 0.5f, 0f, -0.14f);
            }
            case LOOKS_AT_THE_ROPES -> {
                m.head.pitch += 0.55f * w;
                m.head.yaw += MathHelper.sin(age * 0.06f) * 0.25f * w;
            }
            case HANDS_TOGETHER -> {
                float fuss = MathHelper.sin(age * 0.35f) * 0.05f;
                arm(m.rightArm, w, -0.75f + fuss, -0.48f, 0f);
                arm(m.leftArm, w, -0.75f - fuss, 0.48f, 0f);
            }
            case TILTS -> m.head.roll += MathHelper.sin(age * 0.04f) * 0.32f * w;
            case SWAYS -> m.head.yaw += MathHelper.sin(age * 0.05f) * 0.3f * w;
            default -> {
            }
        }
    }

    /** Her in the room. weight is how far into the reaction she is, so nothing ever snaps. */
    /** Ticks, roughly, between one twitch and the next. */
    private static final float TWITCH_EVERY = 97f;

    static void inTheRoom(PlayerEntityModel<StudentEntity> m, float age, int mood, float weight, float idling, float winded) {
        idle(m, age, idling);
        // Every so often, out of nowhere, her head jerks to one side and back, as if something pulled it.
        float into = age % TWITCH_EVERY;
        if (into < 4f) {
            float jerk = into < 1f ? into : 1f - (into - 1f) / 3f;
            m.head.roll += 0.3f * jerk * idling;
            m.head.yaw -= 0.1f * jerk * idling;
        }
        // She's breathing. It's the first thing you notice. After the bat, you can see it from across the room.
        // In quickly and out slowly, with a rest between; winded, there's no rest, and the shoulders heave with it.
        float breath = Mannerisms.breath(age * (0.014f + 0.03f * winded)) * 2f - 1f, deep = 1f + 3f * winded;
        m.rightArm.roll += breath * 0.025f * deep;
        m.leftArm.roll -= breath * 0.025f * deep;
        m.rightArm.pivotY -= (breath + 1f) * 0.12f * deep;
        m.leftArm.pivotY -= (breath + 1f) * 0.12f * deep;
        m.head.pitch += breath * 0.018f * deep;
        switch (mood) {
            case DELIGHTED -> {
                float bounce = MathHelper.sin(age * 0.55f) * 0.05f;
                arm(m.rightArm, weight, -1.9f + bounce, -0.5f, 0.1f);
                arm(m.leftArm, weight, -1.9f - bounce, 0.5f, -0.1f);
                m.head.pitch -= 0.1f * weight;
                m.head.roll += MathHelper.sin(age * 0.2f) * 0.12f * weight;
            }
            case HURT -> {
                arm(m.rightArm, weight, -1.15f, -0.35f, 0f);
                arm(m.leftArm, weight, 0.05f, 0f, -0.05f);
                m.head.pitch += 0.5f * weight;
                m.head.yaw += 0.2f * weight;
            }
            case LEANING_IN -> {
                arm(m.rightArm, weight, -1.1f, -0.1f, 0f);
                m.head.pitch += 0.2f * weight;
                m.head.roll += 0.2f * weight;
            }
            default -> {
            }
        }
        sleeves(m);
    }

    /**
     * Walking, lying on her front, or sat on the floor. Lying down goes in stages:
     * onto her knees, hands to the floor, down onto her front, and the feet come up last.
     */
    static void placed(PlayerEntityModel<StudentEntity> m, float age, float stride, float phase, float kneel, float flat, float kick, float sit) {
        if (stride > 0.01f) {
            // Unhurried: a leg reaches further forward than it pushes back, the arms trail the legs a little and
            // come in across her front on the forward swing, and the head holds still against the hips.
            float swing = MathHelper.sin(phase) * 0.62f * stride;
            m.rightLeg.pitch = swing < 0f ? swing * 1.1f : swing * 0.85f;
            m.leftLeg.pitch = -swing > 0f ? -swing * 0.85f : -swing * 1.1f;
            m.rightLeg.yaw = 0.05f * stride;
            m.leftLeg.yaw = -0.05f * stride;
            // Her arms hardly swing at all: they hang, and she comes at you with her head on one side, rolling a
            // little further over every other step, and her chin down so she's looking up at you.
            float arms = MathHelper.sin(phase - 0.3f) * 0.62f * stride * 0.32f;
            m.head.roll += (0.16f + MathHelper.sin(phase * 0.5f) * 0.1f) * stride;
            m.head.pitch += 0.1f * stride;
            m.rightArm.pitch -= arms;
            m.leftArm.pitch += arms;
            m.rightArm.yaw -= 0.14f * Math.max(0f, arms);
            m.leftArm.yaw += 0.14f * Math.max(0f, -arms);
            m.head.yaw -= MathHelper.sin(phase) * 0.06f * stride;
            m.head.pitch += Math.abs(MathHelper.cos(phase)) * 0.03f * stride;
        }
        if (kneel > 0.01f) {
            float hands = ease(flat / 0.5f), under = ease((flat - 0.5f) / 0.5f);
            arm(m.rightArm, hands, -1.3f, -0.2f, 0f);
            arm(m.leftArm, hands, -1.3f, 0.2f, 0f);
            arm(m.rightArm, under, -2.2f, -0.42f, 0f);
            arm(m.leftArm, under, -2.2f, 0.42f, 0f);
            m.head.pitch = MathHelper.lerp(flat, m.head.pitch, -1.7f);
            m.head.yaw = MathHelper.lerp(flat, m.head.yaw, 0f);
            m.head.roll = MathHelper.lerp(kick, m.head.roll, MathHelper.sin(age * 0.11f) * 0.42f);
            float right = 0.75f + MathHelper.sin(age * 0.2f) * 0.42f, left = 0.75f + MathHelper.sin(age * 0.2f + 2.4f) * 0.42f;
            m.rightLeg.pitch = MathHelper.lerp(kick, 0.18f * flat, right);
            m.leftLeg.pitch = MathHelper.lerp(kick, 0.18f * flat, left);
        }
        if (sit > 0.01f) {
            // On the floor at your feet: down first, then the arms come round her knees, then she looks up.
            float arms = ease((sit - 0.5f) / 0.5f), up = ease((sit - 0.7f) / 0.3f);
            m.rightLeg.pitch = MathHelper.lerp(sit, m.rightLeg.pitch, -1.35f);
            m.leftLeg.pitch = MathHelper.lerp(sit, m.leftLeg.pitch, -1.35f);
            m.rightLeg.yaw = 0.22f * sit;
            m.leftLeg.yaw = -0.22f * sit;
            arm(m.rightArm, arms, -1.25f, -0.32f, 0f);
            arm(m.leftArm, arms, -1.25f, 0.32f, 0f);
            m.head.pitch -= 0.38f * up;
            m.head.roll += MathHelper.sin(age * 0.05f) * 0.2f * up;
        }
        m.rightPants.copyTransform(m.rightLeg);
        m.leftPants.copyTransform(m.leftLeg);
        sleeves(m);
    }

    /** She can't stand quite still: a slow shift from one foot to the other. */
    static float lean(float age) {
        return MathHelper.sin(age * 0.022f) * 2.2f;
    }

    private static void band(VertexConsumer vc, Matrix4f m, Matrix3f n, float halfX, float front, float back, float top, float bottom, int light) {
        float[][][] faces = {
                {{-halfX, top, front}, {halfX, top, front}, {halfX, bottom, front}, {-halfX, bottom, front}},
                {{halfX, top, front}, {halfX, top, back}, {halfX, bottom, back}, {halfX, bottom, front}},
                {{-halfX, top, back}, {-halfX, top, front}, {-halfX, bottom, front}, {-halfX, bottom, back}}};
        for (float[][] face : faces) {
            for (int i = 0; i < 4; i++) {
                vc.vertex(m, face[i][0] * PX, face[i][1] * PX, face[i][2] * PX).color(255, 255, 255, 255).texture(i == 1 || i == 2 ? 1f : 0f, i < 2 ? 0f : 1f)
                        .overlay(OverlayTexture.DEFAULT_UV).light(light).normal(n, 0f, 0f, -1f).next();
            }
        }
    }

    /** The matrix is already on your body: round your chest, your arms, and your waist. */
    static void ropes(MatrixStack matrices, VertexConsumerProvider consumers, int light) {
        VertexConsumer vc = consumers.getBuffer(RenderLayer.getEntityCutoutNoCull(ROPE));
        Matrix4f m = matrices.peek().getPositionMatrix();
        Matrix3f n = matrices.peek().getNormalMatrix();
        band(vc, m, n, 8.2f, -3.2f, 3.2f, 1.2f, 4.2f, light);
        band(vc, m, n, 8.2f, -3.2f, 3.2f, 5.6f, 8.6f, light);
        band(vc, m, n, 4.8f, -2.9f, 2.9f, 9.2f, 12.0f, light);
    }

    /** The matrix is on your right leg: one rope round both knees, and one lower down. */
    static void legRopes(MatrixStack matrices, VertexConsumerProvider consumers, int light) {
        VertexConsumer vc = consumers.getBuffer(RenderLayer.getEntityCutoutNoCull(ROPE));
        matrices.translate(2f * PX, 0f, 0f);
        Matrix4f m = matrices.peek().getPositionMatrix();
        Matrix3f n = matrices.peek().getNormalMatrix();
        band(vc, m, n, 4.8f, -2.8f, 2.8f, 2.4f, 5.2f, light);
        band(vc, m, n, 4.8f, -2.8f, 2.8f, 7.6f, 10.4f, light);
    }
}
