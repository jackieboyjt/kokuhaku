package com.kokuhaku.client;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.util.math.MathHelper;

/**
 * Your own body, through your own eyes. A bad leg you favour on every other step,
 * the slow swim of the view when you haven't eaten or drunk, shivering out in the
 * snow, the jolt when something makes you jump, getting your breath back after a
 * sprint, and the knees taking it when you drop off something.
 *
 * Only ever the camera, only in first person, never in a scene (scenes have their
 * own camera), and all of it scaled by the game's own Distortion Effects setting,
 * so anyone who gets sick from it can turn it down or off.
 *
 * Every number worth tuning is up here.
 */
public final class BodyFeel {
    /** The leg: how far the view drops onto it, and how far it tips that way, in blocks and degrees. */
    private static final float LIMP_DIP = 0.07f, LIMP_ROLL = 1.8f;
    /** Below this much food or water you start to feel it (the HUD turns at the same point); at EMPTY it's at its worst. */
    private static final int LOW = 250, EMPTY = 60;
    /** Hungry or thirsty: how far the view wanders, in degrees, at its worst. */
    private static final float WEAK_YAW = 0.9f, WEAK_PITCH = 0.6f, WEAK_ROLL = 1.4f;
    /** Cold: the shiver, in degrees, and how quickly it comes and goes. */
    private static final float SHIVER = 0.22f, SHIVER_WAVES = 0.45f;
    /** Startled: the kick back, in degrees, the shake after it, and how quickly it's gone (per second). */
    private static final float JOLT_PITCH = -3.2f, JOLT_ROLL = 2.2f, JOLT_SHAKE = 1.1f, JOLT_FADE = 5f;
    /** Winded: how quickly sprinting takes your breath and standing gives it back (per tick), breaths a second either end, and how much each one heaves the view (blocks, degrees). */
    private static final float PUFF_RISE = 0.0045f, PUFF_FALL = 0.0025f, BREATH_REST = 0.22f, BREATH_WINDED = 0.85f, HEAVE_RISE = 0.035f, HEAVE_PITCH = 0.7f;
    /** Landing: falls shorter than this don't count (blocks), how far the knees give at worst (blocks, degrees), and how quickly you're back up (per second). */
    private static final float LAND_FROM = 1.3f, LAND_DIP = 0.16f, LAND_PITCH = 2.4f, LAND_RATE = 4.5f;
    /** How quickly each feeling comes on and wears off, per tick, so nothing starts or stops with a snap. */
    private static final float SETTLE = 0.04f;
    /** A run: Speed that lasts no longer than this many ticks (a flight's, topped up every second; a drink's lasts a minute), and more ground than this a tick. */
    private static final int RUN_BURST = 80;
    private static final double RUN_PACE = 0.235;

    private static float limp = 0f, weak = 0f, cold = 0f, puff = 0f, breath = 0f, landing = 0f, falling = 0f;
    private static long landedAt = 0L;
    private static long joltAt = 0L;
    private static float joltSide = 1f, joltStrength = 0f;
    private static int lastChase = -1;

    private BodyFeel() {
    }

    /** Something made you jump. strength 0..1. */
    public static void startle(float strength) {
        long now = System.currentTimeMillis();
        // A second fright on top of the first doesn't kick twice as hard: it just starts again.
        joltStrength = Math.max(strength, joltStrength * joltLeft(now));
        joltAt = now;
        joltSide = Math.random() < 0.5 ? -1f : 1f;
    }

    /** Where you were last tick, to tell a run from a walk by how far you actually went. */
    private static double lastX = Double.NaN, lastZ = Double.NaN;
    private static boolean running = false;
    /** The Speed you've got came out of a can (it was a minute long when we saw it), and how long it had left last tick. */
    private static boolean drink = false;
    private static int lastSpeed = -1;

    /**
     * Running for it. Nobody can sprint here (NoSprintMixin keeps the flag off and the sprint key
     * is unbound), so a run is what a flight gives you: the short burst of Speed the game hands you
     * when something's after you (refreshed every second, so never long), with your feet covering
     * more ground than a walk. Green tea's long, gentle Speed is only a brisk walk, and doesn't count.
     */
    public static boolean running(MinecraftClient client) {
        return running && client.player != null;
    }

    private static void pace(ClientPlayerEntity p) {
        double x = p.getX(), z = p.getZ();
        double moved = Double.isNaN(lastX) ? 0 : Math.sqrt((x - lastX) * (x - lastX) + (z - lastZ) * (z - lastZ));
        lastX = x;
        lastZ = z;
        StatusEffectInstance speed = p.getStatusEffect(StatusEffects.SPEED);
        // Tea's minute of Speed swallows a flight's shorter one (same strength, so the longer
        // stays), and its last few seconds look just like one. So: a long Speed is a drink until
        // it runs out or something tops it back up, and a flight the game already tells us about
        // (curfew, the trail in the snow) counts whatever Speed you have.
        int left = speed == null ? -1 : speed.getDuration();
        if (speed == null) drink = false;
        else if (left > RUN_BURST) drink = true;
        else if (left > lastSpeed + 1) drink = false;
        lastSpeed = left;
        boolean fleeing = ClientRun.chase >= 0 || TrailScene.fleeing(p) || speed != null && !drink;
        // A walk covers about 0.22 blocks a tick; anything over a block is a teleport, not a run.
        running = fleeing && speed != null && !p.hasVehicle() && !p.isSneaking()
                && moved > RUN_PACE && moved < 1.0;
    }

    private static float joltLeft(long now) {
        return (float) Math.exp(-(now - joltAt) / 1000f * JOLT_FADE);
    }

    public static void reset() {
        limp = weak = cold = puff = landing = falling = 0f;
        joltStrength = 0f;
        lastChase = -1;
    }

    /** Once a tick: what you're feeling, eased towards what you should be. */
    public static void tick(MinecraftClient client) {
        ClientPlayerEntity p = client.player;
        boolean on = p != null && client.world != null && ClientRun.active && !ClientRun.ghost && !MenuScene.isActive();
        // Turning round to find her right behind you.
        if (on && ClientRun.chase >= 0 && lastChase < 0) startle(1f);
        if (on) pace(p);
        else {
            running = false;
            drink = false;
            lastSpeed = -1;
            lastX = lastZ = Double.NaN;
        }
        lastChase = on ? ClientRun.chase : -1;
        float wantLimp = 0f, wantWeak = 0f, wantCold = 0f;
        if (on) {
            StatusEffectInstance slow = p.getStatusEffect(StatusEffects.SLOWNESS);
            int need = Math.min(ClientRun.food, ClientRun.water);
            // Going hungry slows you too, a few seconds at a time; that isn't a bad leg. A long one, or one with food in you, is.
            if (slow != null && (slow.getDuration() > 200 || need >= LOW)) wantLimp = 1f;
            wantWeak = MathHelper.clamp((LOW - need) / (float) (LOW - EMPTY), 0f, 1f);
            // Out under the sky on a snow day. Running keeps you warm, standing about doesn't.
            if (!com.kokuhaku.world.MenuRoom.holds(p) && com.kokuhaku.game.Schedule.isSnowDay(ClientRun.day) && client.world.isSkyVisible(p.getBlockPos().up())) {
                wantCold = running(client) ? 0.4f : 1f;
            }
        }
        if (on) {
            // Sprinting takes it out of you; worse on an empty stomach. It comes back once you stop.
            if (running(client)) puff = Math.min(1f, puff + PUFF_RISE * (1f + weak));
            else puff = Math.max(0f, puff - PUFF_FALL * (p.getVelocity().horizontalLengthSquared() > 0.003 ? 0.5f : 1f));
            breath += MathHelper.lerp(puff, BREATH_REST, BREATH_WINDED) / 20f;
            if (breath > 1000f) breath -= 1000f;
            // Remember how far you've dropped, and when you hit the ground, how hard.
            if (!p.isOnGround()) falling = Math.max(falling, p.fallDistance);
            else {
                if (falling > LAND_FROM && !p.isTouchingWater()) {
                    landing = MathHelper.clamp((falling - LAND_FROM) / 4f + 0.25f, 0f, 1f);
                    landedAt = System.currentTimeMillis();
                }
                falling = 0f;
            }
        } else {
            puff = 0f;
            falling = 0f;
        }
        limp = approach(limp, wantLimp);
        weak = approach(weak, wantWeak);
        cold = approach(cold, wantCold);
    }

    /** How far the knees have given from the last landing right now, 0..1: down fast, back up slower. */
    private static float landed(long now) {
        if (landing <= 0f) return 0f;
        float t = (now - landedAt) / 1000f;
        if (t > 1.2f) return 0f;
        return landing * MathHelper.sin(Math.min(1f, t * LAND_RATE * 2f) * MathHelper.HALF_PI) * (float) Math.exp(-t * LAND_RATE);
    }

    /** -1..1 with the breath: up as you draw in, down as you let it go. Only while you're winded. */
    private static float heave() {
        // A breath is in a little under half the time on average, so that's the middle: the view doesn't settle lower for being winded.
        return puff <= 0.02f ? 0f : (Mannerisms.breath(breath) - 0.43f) * 2f * puff;
    }

    private static float approach(float now, float want) {
        return now < want ? Math.min(want, now + SETTLE) : Math.max(want, now - SETTLE);
    }

    private static float scale(MinecraftClient client) {
        if (Cutscene.active() || !client.options.getPerspective().isFirstPerson()) return 0f;
        return client.options.getDistortionEffectScale().getValue().floatValue();
    }

    /** Degrees to add to the view this frame: yaw, pitch. */
    public static float[] turn(MinecraftClient client, float tickDelta) {
        float k = scale(client);
        if (k <= 0f || client.player == null) return new float[]{0f, 0f};
        float t = (client.player.age + tickDelta) / 20f;
        float yaw = 0f, pitch = 0f;
        if (weak > 0f) {
            yaw += (MathHelper.sin(t * 0.61f) + 0.5f * MathHelper.sin(t * 1.37f)) * WEAK_YAW * weak;
            pitch += (MathHelper.sin(t * 0.47f + 1f) + 0.4f * MathHelper.sin(t * 1.13f)) * WEAK_PITCH * weak;
        }
        if (cold > 0f) {
            // In waves: a bout of it, then a few seconds of just being cold.
            float bout = MathHelper.clamp((MathHelper.sin(t * SHIVER_WAVES) - 0.2f) * 2f, 0f, 1f);
            pitch += (MathHelper.sin(t * 38f) + 0.6f * MathHelper.sin(t * 53f)) * SHIVER * bout * cold;
            yaw += MathHelper.sin(t * 45f) * SHIVER * 0.5f * bout * cold;
        }
        long now = System.currentTimeMillis();
        pitch += -heave() * HEAVE_PITCH + landed(now) * LAND_PITCH;
        float jolt = joltStrength * joltLeft(now);
        if (jolt > 0.01f) {
            float since = (now - joltAt) / 1000f;
            pitch += JOLT_PITCH * jolt + MathHelper.sin(since * 42f) * JOLT_SHAKE * jolt;
            yaw += MathHelper.sin(since * 37f + 1f) * JOLT_SHAKE * 0.7f * jolt;
        }
        return new float[]{yaw * k, pitch * k};
    }

    /** Degrees of sideways tilt this frame. */
    public static float roll(MinecraftClient client, float tickDelta) {
        float k = scale(client);
        if (k <= 0f || client.player == null) return 0f;
        ClientPlayerEntity p = client.player;
        float t = (p.age + tickDelta) / 20f, roll = 0f;
        if (limp > 0f) roll += LIMP_ROLL * onBadLeg(p, tickDelta) * limp;
        if (weak > 0f) roll += MathHelper.sin(t * 0.37f + 2f) * WEAK_ROLL * weak;
        float jolt = joltStrength * joltLeft(System.currentTimeMillis());
        if (jolt > 0.01f) roll += JOLT_ROLL * joltSide * jolt;
        return roll * k;
    }

    /** Blocks to lower the view by this frame. */
    public static float dip(MinecraftClient client, float tickDelta) {
        float k = scale(client);
        if (k <= 0f || client.player == null) return 0f;
        float dip = LIMP_DIP * onBadLeg(client.player, tickDelta) * limp - heave() * HEAVE_RISE + landed(System.currentTimeMillis()) * LAND_DIP;
        return dip * k;
    }

    /**
     * 0..1: how much weight is on the bad leg right now. The view bobs once a step, in time
     * with the game's own view bobbing (one foot, then the other, each half of sin(walked * PI)),
     * so the bad leg is the one half of it, and only while you're actually walking.
     */
    private static float onBadLeg(ClientPlayerEntity p, float tickDelta) {
        float walked = MathHelper.lerp(tickDelta, p.prevHorizontalSpeed, p.horizontalSpeed);
        float stride = MathHelper.clamp(MathHelper.lerp(tickDelta, p.prevStrideDistance, p.strideDistance) * 12f, 0f, 1f);
        return Math.max(0f, MathHelper.sin(walked * MathHelper.PI)) * stride;
    }
}
