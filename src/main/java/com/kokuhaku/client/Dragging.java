package com.kokuhaku.client;

import com.kokuhaku.world.MenuRoom;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

/**
 * Down the hall by the ankle, worked out once a frame by the scene's own clock so that the two of you, and
 * your eyes, are always exactly where each other are, never a tick apart.
 *
 * Everything here is laid out along the hall: s is how far along it from your feet (towards her), h is how high
 * off the carpet, and lateral is across it. Her grip is solved, not posed: she bends over your leg, her arms
 * reach your ankle, your leg comes up to meet her hands, and when she straightens your hips come up off the
 * floor with it. Her feet are planted and only move when the two of you do, a step at a time.
 */
public final class Dragging {
    /** One pixel of a character, in blocks. */
    private static final float PX = 0.9375f / 16f;
    /** Your body, on its back: the length of a leg, and how high its line runs off the carpet. */
    private static final float LEG = 12 * PX, BODY_HIGH = 0.14f;
    /** Hip to the ankle she holds; her shoulder to her fist. */
    private static final float ANKLE = 10.5f * PX, REACH = 9.5f * PX;
    /** Her: hip height, hip to shoulder, hip to neck. */
    private static final float HIP = 12 * PX, TO_SHOULDER = 10 * PX, TO_NECK = 12 * PX;
    /** Where she stands past your feet, and across, so she's square over the leg she has hold of. */
    private static final float GAP = 0.16f, ACROSS = -1.9f * PX;
    /** Bent over your leg between heaves, a little further as she sets herself, and up as she throws her weight back. */
    private static final float BENT = 0.62f, SET = 0.7f, UP = 0.28f;
    /** As far as your hips come up off the floor when she heaves. */
    private static final float MOST_LIFT = 0.2f;
    /** Where your eyes are, back along you from your feet, and over the carpet. */
    private static final double EYES_BACK = 1.6, EYES_HIGH = 0.36;
    /** Looking up along yourself at her. */
    private static final float LOOK_UP = -24f;
    /** When you get an arm up at her, by how far through it is: a window as your eyes come open, each time. */
    private static final float[][] REACHES = {{0.45f, 0.58f}, {0.73f, 0.85f}};

    private Dragging() {
    }

    // Where everything is this frame.
    private static float p, phase, effort;
    private static int heave;
    private static double travelled, length;
    private static Vec3d from = Vec3d.ZERO, way = new Vec3d(1, 0, 0), side = new Vec3d(0, 0, 1);

    // Her.
    /** How far she's bent forward from the hips, radians. */
    public static float lean;
    /** Her arms, as pitch and yaw each, absolute in her model. */
    public static float armPitch, rightYaw, leftYaw;
    public static float headPitch;
    public static float rightLeg, leftLeg;
    /** How far her hips have dropped, in blocks, over the leg she's stood on. */
    public static float drop;

    // You.
    /** Your hips up off the floor, as the tilt of your body about your shoulders (radians). */
    public static float lift;
    /** The leg she has, raised off the floor: its angle up from your body. */
    public static float raised;
    /** The other leg, trailing; and your arms, over your head along the carpet unless one's coming up at her. */
    public static float freeLeg, freeSpread, rightArm, leftArm, rightSplay, leftSplay;

    // The things that swing: your arms and the trailing leg, your head (the camera), and how it lolls side to side.
    private static final Spring LIMBS = new Spring(2.2f, 0.3f), NOD = new Spring(2.6f, 0.36f), LOLL = new Spring(0.9f, 0.16f);
    private static long lastFrame;
    private static double lastSpeed;
    private static int lastHeave = -1;
    private static float rollNow, yawNow;

    /** A damped spring, driven by how hard you're being pulled about. */
    private static final class Spring {
        final float stiff, damp;
        float x, v;

        Spring(float hz, float ratio) {
            float w = MathHelper.TAU * hz;
            stiff = w * w;
            damp = 2f * ratio * w;
        }

        void step(float force, float dt) {
            float a = force - stiff * x - damp * v;
            v += a * dt;
            x += v * dt;
        }

        void reset() {
            x = 0f;
            v = 0f;
        }
    }

    public static boolean on() {
        return Cutscene.type() == Cutscene.Type.DRAG && Cutscene.dragStart() != null;
    }

    private static float smooth(float t) {
        t = MathHelper.clamp(t, 0f, 1f);
        return t * t * (3f - 2f * t);
    }

    /** How far she's bent over through one heave: set, heave, hold, and back down to get a fresh grip. */
    private static float leanAt(float phase) {
        if (phase < MenuRoom.YANK_FROM) return MathHelper.lerp(smooth(phase / (float) MenuRoom.YANK_FROM), BENT, SET);
        if (phase < 0.32f) {
            float t = (phase - (float) MenuRoom.YANK_FROM) / (0.32f - (float) MenuRoom.YANK_FROM);
            return MathHelper.lerp(1f - (1f - t) * (1f - t), SET, UP);
        }
        if (phase < 0.55f) return UP + 0.05f * smooth((phase - 0.32f) / 0.23f);
        return MathHelper.lerp(smooth((phase - 0.55f) / 0.38f), UP + 0.05f, BENT);
    }

    /** 0..1: how hard she's pulling right now. */
    public static float effort() {
        return effort;
    }

    /** Your feet, on the carpet, this frame. */
    public static Vec3d feet() {
        return from.add(way.multiply(travelled));
    }

    public static Vec3d way() {
        return way;
    }

    /** Where her feet are: past yours, and square over your leg. Her hips drop with her steps, in the model. */
    public static Vec3d her() {
        return feet().add(way.multiply(GAP)).add(side.multiply(ACROSS));
    }

    /** Works out the frame: called by the camera, once a frame, before anyone's drawn. */
    private static void update() {
        Vec3d start = Cutscene.dragStart(), end = Cutscene.dragEnd();
        from = start;
        Vec3d along = end.subtract(start);
        length = along.horizontalLength();
        way = length < 1e-4 ? new Vec3d(1, 0, 0) : new Vec3d(along.x / length, 0, along.z / length);
        side = new Vec3d(-way.z, 0, way.x);
        p = Math.min(1f, Cutscene.progress());
        float at = Math.min(0.99999f, p) * MenuRoom.HEAVES;
        heave = (int) at;
        phase = at - heave;
        travelled = MenuRoom.pulled(p) * length;
        effort = smooth((phase - 0.04f) / 0.08f) * (1f - smooth((phase - 0.4f) / 0.16f));

        // Her: bent over, or heaving back, and breathing hard between.
        float breath = phase > 0.55f ? MathHelper.sin(Cutscene.progress() * 140f) * 0.025f : 0f;
        lean = leanAt(phase) + breath;
        float shoulderS = GAP - TO_SHOULDER * MathHelper.sin(lean), shoulderH = HIP + TO_SHOULDER * MathHelper.cos(lean);

        // Her feet: a step back with each foot as you come, none while you don't. Each foot stays where it's put.
        float step = (float) (length / MenuRoom.HEAVES / 2.0);
        float gait = (float) (travelled / (2 * step));
        float stood = 0f;
        float[] legs = new float[2];
        for (int i = 0; i < 2; i++) {
            float psi = gait + 0.5f * i;
            psi -= MathHelper.floor(psi);
            float rel;
            if (psi < 0.5f) {
                rel = step / 2f - step * (psi / 0.5f);
                stood = Math.max(stood, 1f - MathHelper.cos((float) Math.atan2(rel, HIP)));
            } else {
                rel = -step / 2f + step * smooth((psi - 0.5f) / 0.5f);
            }
            legs[i] = (float) Math.atan2(rel, HIP);
        }
        rightLeg = legs[0];
        leftLeg = legs[1];
        drop = HIP * stood;
        shoulderH -= drop;

        // The grip: her fists on your ankle, your ankle where her fists are. Your hips come up if she's too far.
        float hipS = -LEG, hipH = BODY_HIGH, liftBy = 0f;
        float ds = shoulderS - hipS, dh = shoulderH - hipH, d = MathHelper.sqrt(ds * ds + dh * dh);
        if (d > REACH + ANKLE) {
            float need = MathHelper.sqrt(Math.max(0f, (REACH + ANKLE) * (REACH + ANKLE) - ds * ds));
            liftBy = Math.min(MOST_LIFT, Math.max(0f, dh - need));
            hipH += liftBy;
            dh = shoulderH - hipH;
            d = MathHelper.sqrt(ds * ds + dh * dh);
        }
        float handS, handH;
        if (d >= REACH + ANKLE - 1e-4f) {
            // At full stretch, both of you.
            handS = hipS + ds / d * ANKLE;
            handH = hipH + dh / d * ANKLE;
        } else {
            // Where a circle round her shoulder meets one round your hip: the upper of the two.
            float a = (ANKLE * ANKLE - REACH * REACH + d * d) / (2 * d), hh = MathHelper.sqrt(Math.max(0f, ANKLE * ANKLE - a * a));
            float ms = hipS + a * ds / d, mh = hipH + a * dh / d;
            float s1 = ms + hh * dh / d, h1 = mh - hh * ds / d, s2 = ms - hh * dh / d, h2 = mh + hh * ds / d;
            boolean first = h1 > h2;
            handS = first ? s1 : s2;
            handH = first ? h1 : h2;
        }
        lift = (float) Math.asin(MathHelper.clamp(liftBy / TO_SHOULDER_OF_YOU, 0f, 1f));
        raised = (float) Math.atan2(handH - hipH, handS - hipS) - lift;

        // Her arms, from each shoulder to the ankle: forward, down, and in to meet in the middle.
        float fs = handS - shoulderS, fh = handH - shoulderH;
        float reach = MathHelper.sqrt(fs * fs + fh * fh);
        armPitch = (float) Math.atan2(fs, -fh);
        float inward = (float) Math.atan2(5f * PX, Math.max(0.2f, reach));
        rightYaw = -inward * 1.6f;
        leftYaw = inward * 1.6f;

        // Her eyes on yours, the whole way.
        float neckS = GAP - TO_NECK * MathHelper.sin(lean), neckH = HIP + TO_NECK * MathHelper.cos(lean) - drop;
        headPitch = (float) Math.atan2(neckH - (float) EYES_HIGH, neckS + (float) EYES_BACK);

        // You: one leg in her hands, the other trailing, your arms over your head on the carpet.
        float slide = (float) Math.min(1.0, speed() / 2.5);
        freeLeg = lift + 0.03f + MathHelper.sin((float) travelled * 7.3f) * 0.05f * slide + LIMBS.x * 0.25f;
        freeSpread = 0.16f + LIMBS.x * 0.12f;
        float trail = -2.92f + LIMBS.x * 0.3f;
        float shake = MathHelper.sin(Cutscene.progress() * 260f) * 0.05f;
        float up = 0f;
        for (float[] r : REACHES) up = Math.max(up, smooth((p - r[0]) / 0.04f) * smooth((r[1] - p) / 0.05f));
        rightArm = MathHelper.lerp(up, trail, -1.05f + shake);
        leftArm = MathHelper.lerp(up * 0.35f, trail + 0.08f, -2.2f);
        rightSplay = MathHelper.lerp(up, 0.32f + LIMBS.x * 0.15f, -0.18f);
        leftSplay = -0.3f - LIMBS.x * 0.15f;
    }

    /** Shoulders to hips, the length your body tips up by when your hips come up. */
    private static final float TO_SHOULDER_OF_YOU = 10 * PX;

    /** How fast you're going along the hall right now, blocks a second. */
    private static double speed() {
        return lastSpeed;
    }

    /** Your eyes: on the carpet, looking up along yourself at her. {x, y, z, yaw, pitch}; the roll goes in roll. */
    public static double[] camera(double bobbing) {
        long now = System.nanoTime();
        float dt = lastFrame == 0 ? 0f : Math.min(0.05f, (now - lastFrame) / 1e9f);
        lastFrame = now;
        double before = travelled;
        int heaveBefore = heave;
        update();
        if (dt > 0f) {
            double v = (travelled - before) / dt;
            if (Math.abs(heave - heaveBefore) > 1) v = lastSpeed;
            double accel = (v - lastSpeed) / dt;
            lastSpeed = v;
            float push = (float) MathHelper.clamp(accel, -40, 40);
            // Pulled by the feet, everything past your hips gets left behind for a moment, and catches up.
            LIMBS.step(-push * LIMBS.stiff / 30f, dt);
            NOD.step(-push * NOD.stiff / 40f, dt);
            if (heave != lastHeave && phase > MenuRoom.YANK_FROM) {
                // Each heave throws your head one way or the other, and it rolls back.
                lastHeave = heave;
                LOLL.v += (heave % 2 == 0 ? 1f : -1f) * (4.5f + 1.5f * (float) Math.sin(heave * 2.1));
            }
            LOLL.step(0f, dt);
        } else {
            LIMBS.reset();
            NOD.reset();
            LOLL.reset();
            lastSpeed = 0;
            lastHeave = heave;
        }
        Vec3d eye = feet().subtract(way.multiply(EYES_BACK)).add(0, EYES_HIGH, 0);
        // Dragged on the carpet: a judder while you slide, and your head knocks back down at the end of each lurch.
        double slide = Math.min(1.0, lastSpeed / 2.5);
        double judder = (Math.sin(travelled * 31.0) * 0.6 + Math.sin(travelled * 53.0 + 1) * 0.4) * 0.008 * slide;
        double knock = Math.max(0, -NOD.x) * 0.02;
        float drift = (float) Math.sin(Cutscene.progress() * 9.0) * 0.35f;
        rollNow = (float) ((LOLL.x * 7f + drift * 4f) * bobbing);
        yawNow = (float) ((LOLL.x * 10f + drift * 6f) * bobbing);
        float pitch = LOOK_UP + (float) ((NOD.x * 14f - effort * 2f) * bobbing);
        Vec3d at = eye.add(side.multiply(LOLL.x * 0.03 * bobbing)).add(0, (judder - knock) * bobbing, 0);
        return new double[]{at.x, at.y, at.z, yawOf(way) + yawNow, pitch};
    }

    /** The camera's roll this frame, in degrees. */
    public static float roll() {
        return rollNow;
    }

    public static float yawOf(Vec3d d) {
        return (float) (MathHelper.atan2(d.z, d.x) * 180.0 / Math.PI) - 90f;
    }

    /** Ready for the next time. */
    public static void reset() {
        lastFrame = 0;
        lastHeave = -1;
        lastSpeed = 0;
        LIMBS.reset();
        NOD.reset();
        LOLL.reset();
    }
}
