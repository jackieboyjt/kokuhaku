package com.kokuhaku.client;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.input.Input;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.option.Perspective;
import net.minecraft.entity.Entity;
import net.minecraft.text.Text;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.hit.HitResult;
import net.minecraft.world.RaycastContext;

/**
 * Out along the prints in the snow (game.NightTrail). The view slides out of your head to just behind your
 * shoulder, and you watch yourself walk on, slowly, following someone's footprints into the dark. Where they stop,
 * you stop; your head comes up; there's someone further on. You turn round to face the way you came, and the view
 * slides back in behind your eyes, and it's yours again. The server says the rest.
 */
public final class TrailScene {
    /** A slow walk (NightTrail.PACE). */
    private static final float PACE = 0.6f;
    /** How long the view takes to come out of your head, and how long you take to turn round. */
    private static final long PULL_MS = 2400, TURN_MS = 1150;
    /** Behind you, to the right, and above: where the camera rides. Closer once you've stopped. */
    private static final double BEHIND = 3.4, BEHIND_STOPPED = 2.3, RIGHT = 0.85, RIGHT_STOPPED = 1.4, ABOVE = 2.05, ABOVE_STOPPED = 1.75;
    /** Close enough to your eyes to be in them: your own body stops being drawn there. */
    private static final double IN_YOUR_HEAD = 0.8;
    private static final float WALK_PITCH = 24f, STOPPED_PITCH = 32f, TURNED_PITCH = 4f;

    private static boolean active = false;
    private static Vec3d start, end, her, dir;
    private static float pathYaw;
    private static long startMs, walkFrom, stop, seen, turn, fly, done;
    private static float fromYaw, fromPitch, turnFrom, turnPitch;
    /** Where the camera was as it started back in: it swings round you from there. */
    private static double[] flyFrom;
    private static Perspective was;
    private static boolean hudWas;
    private static Input keys;
    private static final Walk WALK = new Walk();
    private static long devRunUntil = 0;
    /** The run back once you're yours again: as long as she'd ever keep it up (NightTrail.LONGEST_CHASE), or until you're back where the prints began. */
    private static final long FLEE_MS = 80_000L;
    private static final double BACK = 3.0;
    private static long fleeingUntil = 0;

    private TrailScene() {
    }

    public static boolean active() {
        return active;
    }

    /** Running back to the lamps with her behind you. */
    public static boolean fleeing(ClientPlayerEntity p) {
        if (fleeingUntil == 0) return false;
        if (p == null || start == null || System.currentTimeMillis() > fleeingUntil || p.squaredDistanceTo(start.x, p.getY(), start.z) < BACK * BACK) {
            fleeingUntil = 0;
            return false;
        }
        return true;
    }

    /** Your legs, while they're not yours. */
    private static final class Walk extends Input {
        float forward;
        boolean jump;

        @Override
        public void tick(boolean slowDown, float slowDownFactor) {
            movementForward = forward;
            movementSideways = 0f;
            pressingForward = forward > 0f;
            pressingBack = pressingLeft = pressingRight = false;
            jumping = jump;
            sneaking = false;
        }
    }

    /** Held open through it: nothing you press does anything, and the picture has a black bar top and bottom. */
    private static final class Held extends Screen {
        Held() {
            super(Text.empty());
        }

        @Override
        public boolean shouldCloseOnEsc() {
            return false;
        }

        @Override
        public boolean shouldPause() {
            return false;
        }

        @Override
        public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
            return true;
        }

        @Override
        public boolean mouseClicked(double mouseX, double mouseY, int button) {
            return true;
        }

        @Override
        public void tick() {
            if (!active) close();
        }

        @Override
        public void render(DrawContext context, int mouseX, int mouseY, float delta) {
            int bar = (int) (height * 0.09f * bars());
            if (bar <= 0) return;
            context.fill(0, 0, width, bar, 0xFF000000);
            context.fill(0, height - bar, width, height, 0xFF000000);
        }
    }

    public static void start(Vec3d from, Vec3d to, Vec3d she, int[] ticks) {
        MinecraftClient client = MinecraftClient.getInstance();
        ClientPlayerEntity p = client.player;
        if (p == null) return;
        if (Cutscene.active()) Cutscene.stop();
        start = from;
        end = to;
        her = she;
        dir = new Vec3d(to.x - from.x, 0, to.z - from.z).normalize();
        pathYaw = yawOf(dir);
        startMs = System.currentTimeMillis();
        fleeingUntil = 0;
        walkFrom = ticks[0] * 50L;
        stop = ticks[1] * 50L;
        seen = ticks[2] * 50L;
        turn = ticks[3] * 50L;
        fly = ticks[4] * 50L;
        done = ticks[5] * 50L;
        fromYaw = p.getYaw();
        fromPitch = p.getPitch();
        turnFrom = Float.NaN;
        flyFrom = null;
        if (!active) {
            was = client.options.getPerspective();
            hudWas = client.options.hudHidden;
            keys = p.input;
        }
        active = true;
        client.options.hudHidden = true;
        client.options.setPerspective(Perspective.FIRST_PERSON);
        WALK.forward = 0f;
        WALK.jump = false;
        p.input = WALK;
        client.setScreen(new Held());
    }

    private static long elapsed() {
        return System.currentTimeMillis() - startMs;
    }

    private static float smooth(float t) {
        t = MathHelper.clamp(t, 0f, 1f);
        return t * t * (3f - 2f * t);
    }

    private static float between(long now, long from, long to) {
        return to <= from ? 1f : smooth((now - from) / (float) (to - from));
    }

    private static float yawOf(Vec3d v) {
        return (float) (Math.toDegrees(Math.atan2(v.z, v.x)) - 90);
    }

    private static float lerpAngle(float t, float a, float b) {
        return a + MathHelper.wrapDegrees(b - a) * t;
    }

    /** 0..1: how far in the black bars are. In as the view comes out, out again as it goes back in. */
    private static float bars() {
        long now = elapsed();
        return Math.min(between(now, 0, PULL_MS), 1f - between(now, fly, done));
    }

    /** Called every client tick: where your feet take you and where your head turns, from here. */
    public static void tick(MinecraftClient client) {
        // Developer testing only (KOKUHAKU_TRAIL_RUN=n): straight back the way you came for n seconds, as soon as you can.
        if (devRunUntil > 0) {
            boolean on = System.currentTimeMillis() < devRunUntil;
            client.options.forwardKey.setPressed(on);
            if (!on) devRunUntil = 0;
        }
        if (!active) return;
        ClientPlayerEntity p = client.player;
        if (p == null || client.world == null) {
            finish(client);
            return;
        }
        long now = elapsed();
        if (now >= done) {
            finish(client);
            fleeingUntil = System.currentTimeMillis() + FLEE_MS;
            // Yours again, and the first thing you see.
            ClientRun.cutIn(new ClientRun.Announcement("Run.", "Back to the lamps. Don't stop.", 0));
            return;
        }
        if (!(client.currentScreen instanceof Held) && client.currentScreen == null) client.setScreen(new Held());
        if (p.input != WALK) p.input = WALK;
        Vec3d at = p.getPos();
        Vec3d left = new Vec3d(end.x - at.x, 0, end.z - at.z);
        boolean walking = now >= walkFrom && now < stop && left.horizontalLength() > 0.3;
        WALK.forward = walking ? PACE : 0f;
        WALK.jump = walking && p.horizontalCollision && p.isOnGround();
        float yaw, pitch;
        if (now < turn) {
            // Round to the way the prints go, eyes down on them; then, stopped, up at whoever's there.
            float onto = between(now, 0, walkFrom + 500);
            float steer = walking ? yawOf(left) : pathYaw;
            yaw = lerpAngle(onto, fromYaw, steer);
            pitch = MathHelper.lerp(onto, fromPitch, WALK_PITCH);
            pitch = MathHelper.lerp(between(now, stop - 300, stop + 500), pitch, STOPPED_PITCH);
            Vec3d eye = p.getEyePos(), toHer = her.add(0, 1.5, 0).subtract(eye);
            float herPitch = (float) -Math.toDegrees(Math.atan2(toHer.y, toHer.horizontalLength()));
            float up = between(now, seen, seen + 900);
            yaw = lerpAngle(up, yaw, yawOf(toHer));
            pitch = MathHelper.lerp(up, pitch, herPitch);
        } else {
            // Round, away from her, over the shoulder the camera's on.
            if (Float.isNaN(turnFrom)) {
                turnFrom = p.getYaw();
                turnPitch = p.getPitch();
            }
            float t = between(now, turn, turn + TURN_MS);
            yaw = turnFrom + 180f * t;
            pitch = MathHelper.lerp(t, turnPitch, TURNED_PITCH);
        }
        p.setYaw(yaw);
        p.setPitch(pitch);
        p.setHeadYaw(yaw);
        p.setBodyYaw(walking || now >= turn ? yaw : lerpAngle(0.35f, p.getBodyYaw(), yaw));
    }

    private static void finish(MinecraftClient client) {
        if (!active) return;
        active = false;
        client.options.hudHidden = hudWas;
        client.options.setPerspective(was == null ? Perspective.FIRST_PERSON : was);
        if (client.player != null) {
            client.player.input = keys != null ? keys : new net.minecraft.client.input.KeyboardInput(client.options);
            client.player.setVelocity(0, client.player.getVelocity().y, 0);
        }
        keys = null;
        if (client.currentScreen instanceof Held) client.setScreen(null);
        String devRun = System.getenv("KOKUHAKU_TRAIL_RUN");
        if (devRun != null) devRunUntil = System.currentTimeMillis() + Long.parseLong(devRun.trim()) * 1000;
    }

    /** Over your shoulder: behind, a little to the right, looking past you along the prints, then up at her. */
    private static double[] behind(Entity you, float tickDelta, long now) {
        Vec3d feet = you.getLerpedPos(tickDelta);
        float closer = between(now, stop, seen + 1400);
        double back = MathHelper.lerp(closer, BEHIND, BEHIND_STOPPED), up = MathHelper.lerp(closer, ABOVE, ABOVE_STOPPED);
        Vec3d right = new Vec3d(-dir.z, 0, dir.x);
        Vec3d cam = feet.subtract(dir.multiply(back)).add(right.multiply(MathHelper.lerp(closer, RIGHT, RIGHT_STOPPED))).add(0, up, 0);
        Vec3d ahead = feet.add(dir.multiply(5)).add(0, 0.3, 0);
        Vec3d atHer = her.add(0, 1.2, 0);
        Vec3d look = ahead.lerp(atHer, between(now, seen - 200, seen + 1600)).subtract(cam);
        float yaw = yawOf(look);
        float pitch = (float) -Math.toDegrees(Math.atan2(look.y, look.horizontalLength()));
        return new double[]{cam.x, cam.y, cam.z, yaw, pitch};
    }

    private static Vec3d clip(MinecraftClient client, Entity you, Vec3d eye, Vec3d want) {
        if (client.world == null || eye.squaredDistanceTo(want) < 0.01) return want;
        var hit = client.world.raycast(new RaycastContext(eye, want, RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, you));
        if (hit.getType() == HitResult.Type.MISS) return want;
        Vec3d way = want.subtract(eye);
        double reach = Math.max(0, hit.getPos().distanceTo(eye) - 0.3);
        return eye.add(way.normalize().multiply(Math.min(reach, way.length())));
    }

    /** The camera this frame: x, y, z, yaw, pitch. */
    public static double[] camera(Entity you, float tickDelta) {
        MinecraftClient client = MinecraftClient.getInstance();
        long now = elapsed();
        Vec3d eye = you.getCameraPosVec(tickDelta);
        float eyeYaw = you.getYaw(tickDelta), eyePitch = you.getPitch(tickDelta);
        double x, y, z;
        float yaw, pitch;
        if (now < fly) {
            // Out of your head, back over your shoulder.
            double[] over = behind(you, tickDelta, now);
            float t = between(now, 0, PULL_MS);
            x = MathHelper.lerp(t, eye.x, over[0]);
            y = MathHelper.lerp(t, eye.y, over[1]);
            z = MathHelper.lerp(t, eye.z, over[2]);
            yaw = lerpAngle(t, eyeYaw, (float) over[3]);
            pitch = MathHelper.lerp(t, eyePitch, (float) over[4]);
        } else {
            // Round you, closing in, from in front of your face to behind your eyes: it ends looking where you're looking.
            if (flyFrom == null) flyFrom = behind(you, tickDelta, now);
            float t = between(now, fly, done);
            Vec3d from = new Vec3d(flyFrom[0], flyFrom[1], flyFrom[2]).subtract(eye);
            double r0 = from.horizontalLength();
            double a0 = Math.atan2(from.z, from.x);
            Vec3d facing = Vec3d.fromPolar(0f, eyeYaw);
            double a1 = Math.atan2(-facing.z, -facing.x);
            // Round to behind you first, then in: the last of it is a push from just over the back of your head.
            double a = a0 + MathHelper.wrapDegrees(Math.toDegrees(a1 - a0)) * Math.PI / 180 * smooth(t * 1.5f);
            double r = r0 * (1 - smooth(t));
            x = eye.x + Math.cos(a) * r;
            z = eye.z + Math.sin(a) * r;
            y = eye.y + from.y * (1 - t) + 0.45 * Math.sin(Math.PI * t);
            Vec3d target = her.add(0, 1.2, 0).lerp(eye.add(Vec3d.fromPolar(eyePitch, eyeYaw).multiply(10)), smooth(t * 1.25f));
            Vec3d look = target.subtract(x, y, z);
            float lookYaw = yawOf(look), lookPitch = (float) -Math.toDegrees(Math.atan2(look.y, look.horizontalLength()));
            // The last of it straight down your own line of sight, so there's no turn left to make when it's yours.
            float own = between(now, fly + (done - fly) * 3 / 5, done);
            yaw = lerpAngle(own, lookYaw, eyeYaw);
            pitch = MathHelper.lerp(own, lookPitch, eyePitch);
        }
        // Never through a tree or a wall: it comes in short of whatever's between it and you, the way the game's own does.
        Vec3d clipped = clip(client, you, eye, new Vec3d(x, y, z));
        x = clipped.x;
        y = clipped.y;
        z = clipped.z;
        // Drawn from outside only once the camera's out of your head, so it never looks out through the back of it.
        boolean out = eye.squaredDistanceTo(x, y, z) > IN_YOUR_HEAD * IN_YOUR_HEAD;
        Perspective want = out ? Perspective.THIRD_PERSON_BACK : Perspective.FIRST_PERSON;
        if (client.options.getPerspective() != want) client.options.setPerspective(want);
        return new double[]{x, y, z, yaw, pitch};
    }
}
