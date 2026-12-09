package com.kokuhaku.client;

import com.kokuhaku.entity.StudentEntity;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;

/**
 * How someone looks on skis. Going down: crouched, knees forward, hands out in front with the poles trailing, the
 * whole body leaning into each turn and the poles planted as they come round. Over in the snow: sprawled on their
 * back with their skis every which way, then sat up waving that they're fine. On the chairlift: sat back, arms on
 * the bar, skis hanging off their boots. And whoever's talking gets heads turned to them.
 */
public final class SkiPoses {
    private static final BlockState[] SKIS = {Blocks.RED_CONCRETE.getDefaultState(), Blocks.BLUE_CONCRETE.getDefaultState(), Blocks.YELLOW_CONCRETE.getDefaultState(),
            Blocks.WHITE_CONCRETE.getDefaultState(), Blocks.LIME_CONCRETE.getDefaultState(), Blocks.ORANGE_CONCRETE.getDefaultState(), Blocks.LIGHT_BLUE_CONCRETE.getDefaultState()};
    private static final BlockState POLE = Blocks.GRAY_CONCRETE.getDefaultState(), GRIP = Blocks.BLACK_CONCRETE.getDefaultState();
    /** The model's hips above its feet, in blocks, once it's scaled down. */
    private static final float HIPS = 12f / 16f * 0.9375f;
    private static final float MOST_NECK = 1.2f;

    private SkiPoses() {
    }

    /** How they're on the mountain, if they are: from your own scene, or failing that from what the server says they're doing. */
    static SkiParty.Pose of(StudentEntity e) {
        SkiParty.Pose mine = SkiParty.pose(e);
        if (mine != null) return mine;
        int doing = e.doing();
        if (!StudentEntity.onSkis(doing)) return null;
        return new SkiParty.Pose(null, e.bodyYaw, 0f, doing == StudentEntity.SKI_FALLEN ? 2f : 0f, doing == StudentEntity.ON_THE_CHAIR, false);
    }

    private static float ease(float t) {
        t = MathHelper.clamp(t, 0f, 1f);
        return t * t * (3f - 2f * t);
    }

    /** Before the angles are worked out: crouched on skis, sat on the chair or in the snow. */
    static void before(PlayerEntityModel<StudentEntity> m, SkiParty.Pose p) {
        boolean sat = p.rider() || p.down() >= 1.5f;
        m.sneaking = !sat && p.down() < 1f;
        m.riding = sat;
    }

    /** After: everything that makes it skiing, and heads round to whoever's talking. */
    static void angles(PlayerEntityModel<StudentEntity> m, StudentEntity e, SkiParty.Pose p, float age, Vec3d at) {
        float id = e.getId() * 1.7f;
        if (p.rider()) {
            // Sat back, forearms on the safety bar, legs hanging over the edge.
            set(m.rightArm, -1.0f, -0.12f, 0.05f);
            set(m.leftArm, -1.0f, 0.12f, -0.05f);
            set(m.rightLeg, -1.05f + MathHelper.sin(age * 0.05f + id) * 0.05f, 0.08f, 0.05f);
            set(m.leftLeg, -1.05f + MathHelper.sin(age * 0.05f + id + 2f) * 0.05f, -0.08f, -0.05f);
        } else if (p.down() >= 1f) {
            float up = ease(p.down() - 1f);
            // Sprawled, then sat up in the snow with an arm going: I'm fine, go on.
            set(m.rightLeg, MathHelper.lerp(up, -0.5f, -1.35f), MathHelper.lerp(up, 0.4f, 0.25f), 0.2f);
            set(m.leftLeg, MathHelper.lerp(up, 0.3f, -1.3f), MathHelper.lerp(up, -0.5f, -0.3f), -0.15f);
            set(m.rightArm, MathHelper.lerp(up, -2.6f, -2.9f), 0f, MathHelper.lerp(up, 0.9f, 0.3f + MathHelper.sin(age * 0.7f) * 0.35f));
            set(m.leftArm, MathHelper.lerp(up, -0.4f, -0.3f), 0f, -0.5f);
            m.head.pitch = MathHelper.lerp(up, -0.6f, -0.1f);
        } else {
            // In a crouch, the poles under the arms; planted each time they come round a turn.
            float plant = Math.max(0f, MathHelper.sin(age * 0.33f + id));
            float carve = MathHelper.clamp(p.lean() / 24f, -1f, 1f);
            set(m.rightArm, -0.62f - 0.18f * plant * Math.max(0f, carve), 0.05f, 0.22f);
            set(m.leftArm, -0.62f - 0.18f * plant * Math.max(0f, -carve), -0.05f, -0.22f);
            set(m.rightLeg, 0.02f, 0f, 0.05f);
            set(m.leftLeg, 0.02f, 0f, -0.05f);
            m.head.pitch = -0.42f;
        }
        // Heads go round to whoever's talking: to you if it's them, to them if it's someone else.
        boolean talking = Cutscene.speaker == e.getId() && System.currentTimeMillis() < Cutscene.speakerUntil;
        Vec3d look = talking ? SkiParty.you() : SkiParty.speakerAt();
        float headYaw = 0f;
        if (look != null && at != null) {
            Vec3d to = look.subtract(at);
            float want = (float) (Math.toDegrees(Math.atan2(to.z, to.x)) - 90);
            headYaw = MathHelper.clamp(MathHelper.wrapDegrees(want - p.yaw()) * MathHelper.RADIANS_PER_DEGREE, -MOST_NECK, MOST_NECK);
        }
        m.head.yaw = headYaw;
        if (talking && p.rider()) {
            // Hands going as they talk.
            set(m.rightArm, -1.1f + MathHelper.sin(age * 0.3f) * 0.25f, -0.3f + MathHelper.sin(age * 0.17f) * 0.2f, 0f);
        }
        m.hat.copyTransform(m.head);
        m.jacket.copyTransform(m.body);
        m.rightSleeve.copyTransform(m.rightArm);
        m.leftSleeve.copyTransform(m.leftArm);
        m.rightPants.copyTransform(m.rightLeg);
        m.leftPants.copyTransform(m.leftLeg);
    }

    private static void set(ModelPart part, float pitch, float yaw, float roll) {
        part.pitch = pitch;
        part.yaw = yaw;
        part.roll = roll;
    }

    /** The whole of them, before the model's flipped: down into the crouch, over into the turn, or down in the snow. */
    static void body(MatrixStack matrices, SkiParty.Pose p) {
        if (p.rider()) {
            matrices.translate(0, -HIPS + 0.06, 0);
            return;
        }
        if (p.down() >= 1f) {
            float flat = 1f - ease(p.down() - 1f);
            matrices.translate(0, -HIPS + 0.1 - 0.25 * flat, 0);
            // Back in the snow, tipped over from the hips.
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-70f * flat));
            matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(14f * flat));
            return;
        }
        matrices.translate(0, -0.1, 0);
        matrices.multiply(RotationAxis.NEGATIVE_Z.rotationDegrees(p.lean()));
    }

    /** Skis, poles and all, once the model's been drawn, in the model's own (flipped) space. */
    static void gear(MatrixStack matrices, VertexConsumerProvider consumers, int light, PlayerEntityModel<StudentEntity> m, StudentEntity e, SkiParty.Pose p, float age) {
        BlockState ski = SKIS[Math.floorMod(e.getId() * 7 + e.getSkin(), SKIS.length)];
        if (p.rider()) {
            // Off the boots: the leg's swing taken back out, so they hang level.
            for (ModelPart leg : new ModelPart[]{m.rightLeg, m.leftLeg}) {
                matrices.push();
                leg.rotate(matrices);
                matrices.translate(0, 0.74, 0);
                matrices.multiply(RotationAxis.POSITIVE_X.rotation(-leg.pitch - 0.35f));
                SkiParty.piece(matrices, consumers, light, ski, 0, 0.02, -0.25, 0.09, 0.035, 1.5);
                matrices.pop();
            }
            return;
        }
        boolean down = p.down() >= 1f;
        if (down) {
            // Still on one foot, the other kicked off and lying in the snow beside them.
            matrices.push();
            m.rightLeg.rotate(matrices);
            matrices.translate(0, 0.74, 0);
            matrices.multiply(RotationAxis.POSITIVE_X.rotation(-m.rightLeg.pitch + 1.2f));
            SkiParty.piece(matrices, consumers, light, ski, 0, 0.02, -0.2, 0.09, 0.035, 1.6);
            matrices.pop();
            SkiParty.piece(matrices, consumers, light, ski, 0.55, 1.47, -0.2, 0.09, 0.035, 1.6);
            return;
        }
        // Both skis flat on the snow under the boots, the tips turned up.
        float feetZ = m.rightLeg.pivotZ / 16f;
        for (int s : new int[]{-1, 1}) {
            double x = s * 0.13;
            SkiParty.piece(matrices, consumers, light, ski, x, 1.49, feetZ - 0.15, 0.1, 0.035, 1.6);
            matrices.push();
            matrices.translate(x, 1.47, feetZ - 0.97);
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-35f));
            SkiParty.piece(matrices, consumers, light, ski, 0, 0, -0.06, 0.1, 0.035, 0.16);
            matrices.pop();
        }
        // The poles, out of each fist and back down to the snow behind.
        for (ModelPart arm : new ModelPart[]{m.rightArm, m.leftArm}) {
            matrices.push();
            arm.rotate(matrices);
            matrices.translate(arm == m.rightArm ? -0.03 : 0.03, 0.62, 0);
            matrices.multiply(RotationAxis.POSITIVE_X.rotation(0.75f - arm.pitch));
            SkiParty.piece(matrices, consumers, light, GRIP, 0, 0.0, 0, 0.07, 0.16, 0.07);
            SkiParty.piece(matrices, consumers, light, POLE, 0, 0.55, 0, 0.04, 1.1, 0.04);
            SkiParty.piece(matrices, consumers, light, GRIP, 0, 0.98, 0, 0.16, 0.02, 0.16);
            matrices.pop();
        }
    }
}
