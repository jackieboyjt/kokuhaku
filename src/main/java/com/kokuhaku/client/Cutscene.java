package com.kokuhaku.client;

import com.kokuhaku.ModSounds;
import com.kokuhaku.client.fx.ScreenFx;
import com.kokuhaku.client.ui.Ease;
import com.kokuhaku.client.ui.ScreenTransitions;
import com.kokuhaku.game.PathWalker;
import com.kokuhaku.game.Peeker;
import com.kokuhaku.game.Schedule;
import com.kokuhaku.screen.CutsceneScreen;
import com.kokuhaku.screen.GrabScreen;
import com.kokuhaku.screen.WalkScreen;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.entity.Entity;
import com.kokuhaku.world.MenuRoom;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

/**
 * The bedtime scenes, seen through your own eyes, with no HUD or input.
 * SLEEP: you walk to the bed, sit, lie back, and the picture fades to black.
 * BLACK: the night, with any news on the screen.
 * WAKE: fade in on the ceiling; the alarm; you blink, sit up, swing your legs
 * round and stand beside the bed, where the game hands you back control.
 * BAT: footsteps behind you, the hit, the ground coming up, and her over you.
 * NIGHT: out too late. You look left, you look right, and everything stops.
 * PEEK: your head turns to the figure at the corner, she bolts, you run after
 * her and round the corner, and there's nobody there.
 * CAR: a horn, your head snaps round, the hit, and you land in the road.
 * WARD: you come round flat on your back, and your head turns to whoever's there. It holds until the next scene.
 * JEALOUS: you turn to her, she's already looking at you, and then you look down at your arm.
 * WALK: you walk along a route with people beside you, turning to whoever's talking.
 * RIDE: you stand in the carriage of the real train, carried along with it, watching the town go by.
 * JOURNEY: a ticket somewhere: the view eases to black, the train in the dark, and back up on the other platform.
 * WAVE: too far out at sea. A roar behind you; you look round at it; it's over you, you're under and turning, and it goes black.
 * ASHORE: you come round on your side on the sand, the sea going in and out, push yourself up, and stumble to your feet.
 */
public final class Cutscene {
    public enum Type { SLEEP, WAKE, BLACK, BAT, NIGHT, PEEK, CAR, WARD, JEALOUS, WALK, GRAB, RIDE, DRAG, TIED, JOURNEY, WAVE, ASHORE }

    /** A camera pose at a point in the scene (time 0..1); the camera eases between them. */
    private record Key(float time, Vec3d pos, float yaw, float pitch, float roll) {
        Key(float time, Vec3d pos, float yaw, float pitch) {
            this(time, pos, yaw, pitch, 0f);
        }
    }

    private static final float[] SHOT_TIMES = {0.22f, 0.55f, 0.75f};
    private static final float[] BAT_SHOTS = {0.2f, 0.28f, 0.34f, 0.5f, 0.68f, 0.8f};
    private static final float[] NIGHT_SHOTS = {0.32f, 0.68f, 0.8f};
    private static final float[] CAR_SHOTS = {0.1f, 0.2f, 0.34f, 0.6f};
    private static final float[] JEALOUS_SHOTS = {0.3f, 0.75f};
    private static final float BAT_HIT = 0.24f, BAT_FINISH = 0.86f, NIGHT_STEP = 0.7f, NIGHT_HIT = 0.76f;
    private static final float CAR_HIT = 0.16f, CAR_FADE = 0.7f;
    /** Her footsteps, getting closer. */
    private static final float[] STEPS = {0.03f, 0.09f, 0.14f, 0.18f, 0.21f};
    private static final double BED_TOP = 0.56, LYING_EYE = BED_TOP + 0.3, SITTING_EYE = BED_TOP + 0.7, STANDING_EYE = 1.62;

    private static Type type;
    private static Vec3d bedHead, bedFoot, standSpot, herPos;
    private static float roll = 0f;
    private static float lookYaw, lookPitch;
    /** Where you're looking from the chair, for the room scene to set. */
    public static float tiedPitch = 0f, tiedYaw = 180f, tiedShake = 0f, tiedRoll = 0f, tiedDrop = 0f, tiedSlide = 0f;
    /** How far your eyes get, and when. You're not awake for most of this. */
    private static final float[][] DRAG_EYES = {{0f, 0f}, {0.1f, 0f}, {0.17f, 0.3f}, {0.23f, 0.05f}, {0.33f, 0f}, {0.42f, 0.55f}, {0.5f, 0.75f}, {0.57f, 0.1f}, {0.64f, 0f}, {0.72f, 1f}, {0.8f, 0.9f}, {0.87f, 0.15f}, {0.93f, 0f}, {1f, 0f}};
    private static final long CHAIR_FOREVER_MS = 3_600_000L;
    private static final float[] DRAG_SHOTS = {0.479f, 0.52f, 0.77f, 0.79f, 0.8125f, 0.84f};
    private static int heavesHeard = 0;
    /** Developer testing only: KOKUHAKU_DRAG_FRAMES=n takes n shots down the hall; KOKUHAKU_DRAG_VIEW=side|behind watches it from outside. */
    private static final int DRAG_FRAMES = Integer.parseInt(System.getenv().getOrDefault("KOKUHAKU_DRAG_FRAMES", "0"));
    private static final String DRAG_VIEW = System.getenv().getOrDefault("KOKUHAKU_DRAG_VIEW", "");
    /** The way you walk in the PEEK scene, set just before it starts. */
    public static java.util.List<Vec3d> walkPath = java.util.List.of();
    private static long lastStep = 0;
    private static int nextSound;
    private static Vec3d startEye;
    private static float startYaw, startPitch;
    private static String text = "";
    private static long startMs;
    private static long durationMs;
    private static boolean alarmPlayed;
    private static int nextShot;
    private static boolean hudWasHidden;
    /** The walk, and who's talking on it. */
    private static PathWalker walker;
    private static float walkYaw, walkPitch = 1f;
    private static long heldSince = 0;
    private static final float CLOCK_CATCH_UP = 0.3f, CLOCK_WAIT_FOR_THEM = 0.6f;
    /** East, out of the carriage window. */
    private static final float RIDE_YAW = -90f;
    private static final double RIDE_RATTLE = 0.012;
    private static Entity carriage;
    private static Vec3d rideOffset = Vec3d.ZERO;
    private static float rideFrom = 0f;
    private static float struggling = 0f;
    private static long lastFrame;
    /** When the grab's jolt last faded, so it fades by the clock and not by the frame. */
    private static long grabFrame;
    public static int speaker = -1;
    /** When the camera goes back to the window. */
    public static long speakerUntil = 0;
    private static final double WARD_DOWN_THE_BED = 0.8;
    private static final float WARD_FADE = 0.3f, JEALOUS_ARM = 0.42f, DARK_ROOM = 0.88f;
    /** Sent as the text of a ward scene: it's the middle of the night, and the room is dark. */
    public static final String LIGHTS_OUT = "dark";
    private static boolean lightsOut = false;
    /** Sent as the text of a drag: friends are still out there, so she's only a shape. */
    public static final String MASKED = "masked";
    private static boolean masked = false;
    /** Sent as the text of a walk nobody can skip: down the slope, or to the lunch counter. */
    public static final String NO_SKIP = "noskip";
    /** Sent as the text of a walk that starts out of your own front door: no fade in, and the camera starts from your own eyes. */
    public static final String FROM_DOOR = "door";
    private static boolean fromDoor = false;
    private static final long DOOR_JOIN_MS = 1400;
    /** Sent as the text of a walk that isn't one: down the mountain on skis, or up it on the chairlift. Nobody skips these either. */
    public static final String SKI = "ski", LIFT = "lift";
    private static String glide = "";
    /** Sent at the front of a night's text for the run's opening instead: game/Scenes. */
    public static final String INTRO = "intro|";
    /** How much the way ahead bends, in degrees over a few blocks: the skis carve, and throw snow off the outside. */
    private static float bend = 0f;
    private static long lastWind = 0;
    /** Your eyes over the run's line, which already rides a little above the snow; sat on the chair, under the cable. */
    private static final double SKI_EYE = 0.25, LIFT_EYE = -1.15;
    private static final float LEAN = 0.55f, MOST_LEAN = 8f, LIFT_PITCH = 16f;
    private static boolean skippable = true;
    private static final float STRIDE_BOB = 0.05f, STRIDE_ROLL = 0.35f, STRIDE_SWAY = 0.018f;
    /** Which time this is, and whose hand. */
    public static int strikes = 0, herSkin = 0;

    private Cutscene() {
    }

    public static boolean active() {
        return type != null;
    }

    public static Type type() {
        return type;
    }

    public static String text() {
        return text;
    }

    /** The run's opening, on the black before the first morning. */
    public static boolean intro() {
        return type == Type.BLACK && text.startsWith(INTRO);
    }

    public static String introText() {
        return intro() ? text.substring(INTRO.length()) : "";
    }

    /** Dragged down the hall while the others are still alive: you don't get to see who it is. */
    public static boolean dragMasked() {
        return type == Type.DRAG && masked;
    }

    /** Whether Space does anything on this walk. */
    public static boolean skippable() {
        return skippable;
    }

    public static void start(Type t, Vec3d cam, Vec3d look, Vec3d head, Vec3d foot, int ticks, String news) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (System.getenv("KOKUHAKU_BOT") != null) com.kokuhaku.Kokuhaku.LOG.info("Scene {} starts, {} ms after the last one ended, replacing {}", t, type == null ? System.currentTimeMillis() - lastStopped : 0, type);
        PhotoAlbum.interrupt(client);
        if (type == null) hudWasHidden = client.options.hudHidden;
        type = t;
        standSpot = cam;
        herPos = look;
        nextSound = 0;
        bedHead = head;
        bedFoot = foot;
        lightsOut = LIGHTS_OUT.equals(news);
        masked = t == Type.DRAG && MASKED.equals(news);
        // "ski|..." or "lift|...": the glide, and who's going down or up with you (SkiParty).
        String[] gliding = news.split("\\|", 2);
        glide = SKI.equals(gliding[0]) || LIFT.equals(gliding[0]) ? gliding[0] : "";
        if (t == Type.WALK && !glide.isEmpty()) SkiParty.start(glide, gliding.length > 1 ? gliding[1] : "");
        else SkiParty.stop();
        fromDoor = t == Type.WALK && FROM_DOOR.equals(news);
        skippable = !NO_SKIP.equals(news) && glide.isEmpty();
        text = lightsOut || masked || !skippable || fromDoor ? "" : news;
        if (client.player != null) {
            startEye = client.player.getCameraPosVec(1f);
            startYaw = client.player.getYaw();
            startPitch = client.player.getPitch();
        } else {
            startEye = foot.add(0, STANDING_EYE, 0);
        }
        startMs = System.currentTimeMillis();
        durationMs = ticks * 50L;
        veilLifted = 0;
        closingAt = 0;
        lastBreath = lastTick = 0;
        tickTock = 0;
        nextCue = 0;
        alarmPlayed = false;
        heavesHeard = 0;
        nextShot = 0;
        if (t == Type.DRAG) Dragging.reset();
        client.options.hudHidden = true;
        if (t == Type.JEALOUS) {
            strikes = (int) head.x;
            herSkin = (int) head.y;
            startEye = cam.add(0, STANDING_EYE, 0);
        }
        heldSince = 0;
        if (t == Type.JOURNEY) Journey.start(news, durationMs);
        if (t == Type.GRAB) {
            grabFrame = System.currentTimeMillis();
            client.setScreen(new GrabScreen((int) head.x, (float) head.y));
            return;
        }
        if (t == Type.RIDE) {
            carriage = carriage(client);
            rideOffset = carriage == null ? Vec3d.ZERO : cam.subtract(carriage.getPos());
            rideFrom = carriageYaw();
            walkYaw = RIDE_YAW;
            lastFrame = System.currentTimeMillis();
            speaker = -1;
            client.setScreen(new WalkScreen());
        } else if (t == Type.WALK) {
            walker = new PathWalker(walkPath);
            // Off your own step you just set off: the camera starts where your eyes already are, looking where you were.
            walkYaw = fromDoor ? startYaw : yawOf(walker.heading(0));
            walkPitch = fromDoor ? startPitch : 1f;
            lastFrame = System.currentTimeMillis();
            speaker = -1;
            client.setScreen(new WalkScreen());
        } else if (t != Type.WARD || !(client.currentScreen instanceof CutsceneScreen)) {
            client.setScreen(new CutsceneScreen());
        }
    }

    /** Skiing down or riding up, and the line it goes along. */
    public static boolean gliding() {
        return type == Type.WALK && !glide.isEmpty() && walker != null;
    }

    public static PathWalker glideWalker() {
        return gliding() ? walker : null;
    }

    /** Stood at the line, waiting: the scene's clock stops with you. */
    public static void holdWalk(boolean hold) {
        long now = System.currentTimeMillis();
        if (hold && heldSince == 0) {
            heldSince = now;
        } else if (!hold && heldSince != 0) {
            startMs += now - heldSince;
            heldSince = 0;
        }
    }

    /** The server's own place in the walk. The camera eases back to it, so it's never off ahead of the people beside you. */
    public static void chair(Vec3d eye) {
        start(Type.TIED, eye, eye, eye, eye, (int) (CHAIR_FOREVER_MS / 50), "");
    }

    /** Out of your own eyes: your legs going away from you, her at the end of them, and the ceiling sliding by. */
    private static double[] dragCamera() {
        double[] eye = Dragging.camera(bobbing());
        roll = Dragging.roll();
        float p = Math.min(1f, progress());
        String view = DRAG_VIEW.equals("cycle") ? new String[]{"", "side", "top"}[(int) (p * MenuRoom.HEAVES) % 3] : DRAG_VIEW;
        if (DevShots.ON && !view.isEmpty()) {
            // Developer testing only: from outside, to see the two of you. From in the wall, or the ceiling, which the camera sees through.
            roll = 0f;
            Vec3d way = Dragging.way();
            Vec3d mid = Dragging.feet().subtract(way.multiply(0.55));
            Vec3d side = new Vec3d(-way.z, 0, way.x);
            if (view.equals("side")) {
                Vec3d c = mid.add(side.multiply(1.9)).subtract(way.multiply(0.2)).add(0, 1.05, 0);
                return new double[]{c.x, c.y, c.z, yawOf(side.multiply(-1)), 2f};
            }
            if (view.equals("top")) {
                Vec3d c = mid.add(0, 3.4, 0);
                return new double[]{c.x, c.y, c.z, yawOf(way), 89.9f};
            }
            Vec3d c = mid.subtract(way.multiply(2.2)).add(side.multiply(0.5)).add(0, 1.75, 0);
            return new double[]{c.x, c.y, c.z, yawOf(way) - 8f, 30f};
        }
        return eye;
    }

    /** Where the drag runs from and to: for the hall scene's own sums. */
    static Vec3d dragStart() {
        return type == Type.DRAG ? standSpot : null;
    }

    static Vec3d dragEnd() {
        return herPos;
    }

    private static float heavePhase() {
        float at = Math.min(0.9999f, progress()) * MenuRoom.HEAVES;
        return at - (int) at;
    }

    /** 0..1: how hard she's pulling. Each heave is the first half of its turn; the rest is getting her breath and her grip. */
    public static float heave() {
        return type == Type.DRAG ? Dragging.effort() : 0f;
    }

    /** -1..1: over which shoulder she's looking. Every other stop, and every stop once the end of the hall is close. */
    public static float heaveLook() {
        if (type != Type.DRAG) return 0f;
        int heave = (int) (progress() * MenuRoom.HEAVES);
        if (heave % 2 == 0 && heave < MenuRoom.HEAVES - 3) return 0f;
        float phase = heavePhase();
        float looking = smooth((phase - 0.52f) / 0.14f) * smooth((1f - phase) / 0.14f);
        return (heave % 4 < 2 ? 1f : -1f) * looking;
    }

    private static float smooth(float t) {
        t = MathHelper.clamp(t, 0f, 1f);
        return t * t * (3f - 2f * t);
    }

    /** 1 with your eyes open, 0 shut. */
    public static float dragEyes() {
        if (DevShots.ON && "open".equals(System.getenv("KOKUHAKU_DRAG_EYES"))) return 1f;
        float p = Math.min(1f, progress());
        for (int i = 1; i < DRAG_EYES.length; i++) {
            if (p < DRAG_EYES[i][0]) {
                float t = (p - DRAG_EYES[i - 1][0]) / (DRAG_EYES[i][0] - DRAG_EYES[i - 1][0]);
                t = t * t * (3f - 2f * t);
                return DRAG_EYES[i - 1][1] + (DRAG_EYES[i][1] - DRAG_EYES[i - 1][1]) * t;
            }
        }
        return 0f;
    }

    public static void walkClock(int age) {
        // Below zero: the walk was cut short, so it's over here too, even if it was waiting for a train.
        if (age < 0) {
            if (type == Type.WALK) {
                heldSince = 0;
                // Not a cut: the picture goes down quickly, and comes up again where you've got to.
                if (closingAt == 0) closingAt = System.currentTimeMillis();
            }
            return;
        }
        if (type != Type.WALK || heldSince != 0) return;
        long wanted = System.currentTimeMillis() - age * 50L;
        // Ahead of the others (a slow server), you wait for them sooner: walking on would take you through them.
        startMs += (long) ((wanted - startMs) * (wanted > startMs ? CLOCK_WAIT_FOR_THEM : CLOCK_CATCH_UP));
    }

    /** A jolt of the head, each time you get a key right. */
    public static void struggle() {
        struggling = 1f;
        grabFrame = System.currentTimeMillis();
    }

    /** How far your arm has come up into view, and how hard it's shaking. */
    public static float armRaised() {
        return type == Type.JEALOUS ? MathHelper.clamp((progress() - JEALOUS_ARM) / 0.12f, 0f, 1f) : 0f;
    }

    private static long lastStopped = 0;

    public static void stop() {
        stop(false);
    }

    /** True while a walk that was cut short is going down: it's already over on the server, so nothing more is shown in it. */
    public static boolean closing() {
        return type != null && closingAt != 0;
    }

    /** fadeBack: the scene ran to its end, so if it finished in the dark, the game comes up out of it and not with a cut. */
    private static void stop(boolean fadeBack) {
        if (type == null) return;
        float dark = fadeBack ? blackness() : 0f;
        lastStopped = System.currentTimeMillis();
        Type ended = type;
        type = null;
        closingAt = 0;
        if (ended == Type.JOURNEY) Journey.stop();
        if (ended == Type.WALK) SkiParty.stop();
        roll = 0f;
        MinecraftClient client = MinecraftClient.getInstance();
        if (ended == Type.PEEK && client.player != null) {
            // You keep facing the corner, so you can go and look.
            client.player.setYaw(lookYaw);
            client.player.setPitch(lookPitch);
        }
        client.options.hudHidden = hudWasHidden;
        if (client.currentScreen instanceof CutsceneScreen) {
            // The fade back is drawn with the HUD, so with the HUD hidden it would never be seen: a cut instead.
            if (dark > 0.6f && !client.options.hudHidden) ScreenTransitions.start(null, 0x000000, 0, FADE_BACK_MS);
            else client.setScreen(null);
        }
    }

    /** 0..1 through the scene. */
    public static float progress() {
        long now = heldSince != 0 ? heldSince : System.currentTimeMillis();
        return MathHelper.clamp((now - startMs) / (float) durationMs, 0f, 1f);
    }

    /** How long the scene has been running, stopping while it's held. */
    public static long elapsedMs() {
        long now = heldSince != 0 ? heldSince : System.currentTimeMillis();
        return now - startMs;
    }

    /** How long the scene runs. */
    public static long durationMs() {
        return durationMs;
    }

    /** How black the screen is. */
    public static float blackness() {
        float p = progress();
        return switch (type) {
            case BLACK -> 1f;
            case PEEK -> 0f;
            case CAR -> MathHelper.clamp((p - CAR_FADE) / 0.2f, 0f, 1f);
            case WARD -> Math.max(Math.max(lightsOut ? DARK_ROOM : 0f, 1f - MathHelper.clamp(p / WARD_FADE, 0f, 1f)), Math.max(blink(p, 0.4f), blink(p, 0.48f)));
            case JEALOUS, GRAB -> 0f;
            case RIDE -> 1f - MathHelper.clamp((System.currentTimeMillis() - startMs) / 700f, 0f, 1f);
            case WALK -> walkDark();
            case NIGHT -> p >= NIGHT_HIT ? 1f : 0f;
            case SLEEP -> sleepClosed(p);
            case DRAG -> 0f;
            case TIED -> 0f;
            case JOURNEY -> Journey.blackness();
            case WAVE -> p < WAVE_HIT ? 0f : Math.max(ease((p - WAVE_HIT - 0.12f) / 0.22f), waveDip(p));
            case ASHORE -> Math.max(wakeVeil(), Math.max(1f - MathHelper.clamp((p - 0.04f) / 0.24f, 0f, 1f),
                    Math.max(Math.max(blink(p, 0.31f), blink(p, 0.37f)), 0.8f * blink(p, 0.6f))));
            case WAKE -> Math.max(wakeVeil(), wakeClosed(p));
            case BAT -> {
                if (p >= BAT_FINISH) yield 1f;
                if (p < BAT_HIT) yield 0f;
                // Going in and out.
                float swim = 0.32f + 0.22f * (float) Math.sin((p - BAT_HIT) * 38f);
                yield Math.max(swim * (1f - MathHelper.clamp((p - 0.6f) / 0.1f, 0f, 0.6f)), Math.max(blink(p, 0.5f), blink(p, 0.56f)));
            }
        };
    }

    /**
     * One way of going dark and coming back for every scene in the game, the same curve the menus fade with: slow
     * off the mark, slow to settle.
     */
    private static float ease(float t) {
        return Ease.inOutSine(t);
    }

    /** How long the game takes to come up out of the dark after a scene that ended in it, and how fast a walk cut short goes down. */
    private static final long FADE_BACK_MS = 650, CLOSE_MS = 320;
    /** A walk's fade in and out: about a second, whatever the length of the walk. */
    private static final long WALK_IN_LEAST = 700, WALK_IN_MOST = 1500, WALK_OUT_LEAST = 600, WALK_OUT_MOST = 1200;
    /** When a walk was cut short, so its picture goes down before it ends; 0 if it wasn't. */
    private static long closingAt = 0;

    private static float walkDark() {
        long in = Math.max(WALK_IN_LEAST, Math.min(WALK_IN_MOST, durationMs / 20)), out = Math.max(WALK_OUT_LEAST, Math.min(WALK_OUT_MOST, durationMs / 25));
        long t = elapsedMs();
        float dark = Math.max(fromDoor ? 0f : 1f - ease(t / (float) in), ease((t - (durationMs - out)) / (float) out));
        if (closingAt != 0) dark = Math.max(dark, ease((System.currentTimeMillis() - closingAt) / (float) CLOSE_MS));
        return dark;
    }

    /**
     * Going under: the light goes dim for a moment as the water closes over. Photosensitive mode: one soft swell,
     * never the quick flicker.
     */
    private static float waveDip(float p) {
        float since = p - WAVE_HIT;
        if (since > 0.1f) return 0f;
        if (GameSettings.photosafe) return 0.25f * Ease.bump(since / 0.1f);
        return 0.25f * (float) Math.abs(Math.sin(since * 40f));
    }

    /** Going to sleep: your eyes get heavy, open again, get heavier, and close. 1 is shut. */
    private static float sleepClosed(float p) {
        float settle = ease((p - 0.66f) / 0.2f);
        float droop = 0.5f * Ease.bump((p - 0.44f) / 0.1f), deeper = 0.78f * Ease.bump((p - 0.56f) / 0.09f);
        return Math.max(settle, Math.max(droop, deeper));
    }

    /** Waking: your eyes open slowly, and blink twice as you sit up. 1 is shut. */
    private static float wakeClosed(float p) {
        return Math.max(1f - ease(p / 0.16f), Math.max(blink(p, 0.27f), blink(p, 0.33f)));
    }

    /** How shut your eyes are, for the scenes seen through eyelids (falling asleep, waking up), or -1 for the rest. */
    public static float lids() {
        if (type == Type.SLEEP) return sleepClosed(progress());
        if (type == Type.WAKE) return wakeClosed(progress());
        return -1f;
    }

    /** The dark in front of everything else, eyelids or not: waking somewhere the room isn't drawn yet. */
    public static float veil() {
        return type == Type.WAKE ? wakeVeil() : 0f;
    }

    /**
     * How far in the letterbox is, 0..1: every scene is framed like one. In for the whole of going to sleep and
     * the night, out as you get up; in at the start of a scene and, where you get your hands back after it, out
     * again at the end. Lighter on a walk, where people talk to you along the bottom.
     */
    public static float bars() {
        if (type == null) return 0f;
        long t = elapsedMs();
        float p = progress();
        float in = ease(t / 700f);
        return switch (type) {
            case SLEEP -> ease(t / 1400f);
            case BLACK -> 1f;
            case WAKE -> 1f - ease((p - 0.7f) / 0.22f);
            case BAT, NIGHT, CAR, WARD, WAVE -> in;
            case PEEK, JEALOUS, ASHORE -> Math.min(in, 1f - ease((p - 0.9f) / 0.1f));
            case WALK -> WALK_BARS * Math.min(ease(t / 1000f), 1f - ease((p - 0.97f) / 0.03f));
            case RIDE -> WALK_BARS * Math.min(ease(t / 1000f), 1f - ease((p - 0.95f) / 0.05f));
            default -> 0f;
        };
    }

    private static final float WALK_BARS = 0.55f;

    private static final long VEIL_LIFT_MS = 600, VEIL_LONGEST_MS = 8_000;
    private static long veilLifted = 0;

    /**
     * Waking somewhere the picture hasn't caught up with yet (a slow machine, a
     * long night's work for the server): it stays dark until the room's been
     * built round you, then lifts softly, so your eyes never open on the bare sky.
     */
    private static float wakeVeil() {
        long now = System.currentTimeMillis();
        if (veilLifted == 0) {
            MinecraftClient client = MinecraftClient.getInstance();
            boolean ready = client.player == null || client.worldRenderer == null || roomBuilt(client, now - startMs);
            if (!ready && now - startMs < VEIL_LONGEST_MS) return 1f;
            veilLifted = now;
            if (System.getenv("KOKUHAKU_AUTOPLAY") != null) com.kokuhaku.Kokuhaku.LOG.info("Waking: the room was ready after {} ms", now - startMs);
        }
        float t = MathHelper.clamp((now - veilLifted) / (float) VEIL_LIFT_MS, 0f, 1f);
        return 1f - t * t * (3f - 2f * t);
    }

    /**
     * Whether what's round you has been drawn: the floor, the walls and the
     * ceiling over you, and (for a few seconds, if it'll come) the rest of the view too.
     */
    private static boolean roomBuilt(MinecraftClient client, long waited) {
        var at = client.player.getBlockPos();
        for (int up : new int[]{-2, 0, 3, 6}) {
            if (!client.worldRenderer.isRenderingReady(at.up(up))) return false;
        }
        return waited > 3_000 || client.worldRenderer.isTerrainRenderComplete();
    }

    /** White at the moment of the hit, gone in a blink. */
    public static float flash() {
        if (type != Type.BAT && type != Type.CAR) return 0f;
        float since = progress() - (type == Type.CAR ? CAR_HIT : BAT_HIT);
        if (since < 0f) return 0f;
        // Photosensitive mode: a soft fade up and down, never the full white.
        if (GameSettings.photosafe) return 0.3f * MathHelper.clamp(1f - Math.abs(since * durationMs / 1000f - 0.4f) / 0.4f, 0f, 1f);
        return MathHelper.clamp(1f - since / 0.05f, 0f, 1f);
    }

    /** The red that stays after you're hit. */
    public static float hurt() {
        if (type != Type.CAR && type != Type.BAT) return 0f;
        float since = (progress() - (type == Type.CAR ? CAR_HIT : BAT_HIT)) * durationMs;
        if (since < 0f) return 0f;
        // It floods in with the hit, ebbs to an ache, and the ache beats with your heart.
        // Photosensitive mode: it seeps in instead of flooding, and the heartbeat's gentler.
        if (GameSettings.photosafe) return MathHelper.clamp(since / 900f, 0f, 1f) * (0.3f + 0.04f * (float) Math.pow(Math.max(0.0, Math.sin(since / 1000.0 * Math.PI * 1.3)), 2));
        float flood = MathHelper.clamp(since / 120f, 0f, 1f);
        float ebb = 1f - MathHelper.clamp(since / 1100f, 0f, 1f);
        float beat = (float) Math.pow(Math.max(0.0, Math.sin(since / 1000.0 * Math.PI * 1.3)), 6);
        return flood * (0.3f + 0.35f * ebb * ebb + 0.08f * beat);
    }

    /** Sideways tilt of the camera this frame. */
    public static float roll() {
        return type == null ? 0f : roll;
    }

    private static void sound(net.minecraft.sound.SoundEvent event, float pitch, float volume) {
        MinecraftClient.getInstance().getSoundManager().play(PositionedSoundInstance.master(event, pitch, volume));
    }

    /** A quick shut of the eyes centred on a moment. */
    private static float blink(float p, float at) {
        return 1f - MathHelper.clamp(Math.abs(p - at) / 0.022f, 0f, 1f);
    }

    public static void tick() {
        if (type == null) return;
        if (type == Type.JOURNEY) {
            // It ends when the platform's been seen, not on the clock.
            Journey.tick();
            if (Journey.done()) stop();
            return;
        }
        if (closingAt != 0 && System.currentTimeMillis() - closingAt >= CLOSE_MS) {
            stop(true);
            return;
        }
        float p = progress();
        if (type == Type.SLEEP) sleepSounds(p);
        if (type == Type.WAKE) wakeSounds(p);
        cues(p);
        if (type == Type.WAKE && !alarmPlayed && p > 0.16f) {
            alarmPlayed = true;
            MinecraftClient.getInstance().getSoundManager()
                    .play(PositionedSoundInstance.master(SoundEvents.BLOCK_NOTE_BLOCK_BELL.value(), 1.4f, 0.25f));
        }
        if (type == Type.WAVE && nextSound == 0 && p > WAVE_HIT) {
            nextSound = 1;
            sound(SoundEvents.ENTITY_PLAYER_SPLASH_HIGH_SPEED, 0.5f, 1.2f);
            sound(SoundEvents.AMBIENT_UNDERWATER_ENTER, 0.7f, 1.2f);
        }
        if (type == Type.ASHORE) {
            // The sea going in and out, a cough, and the sand when you get up.
            float[] at = {0.05f, 0.3f, 0.36f, 0.55f, 0.66f, 0.79f};
            while (nextSound < at.length && p > at[nextSound]) {
                switch (nextSound) {
                    case 0 -> sound(SoundEvents.AMBIENT_UNDERWATER_EXIT, 0.6f, 0.6f);
                    case 1, 2 -> sound(SoundEvents.ENTITY_PLAYER_HURT_DROWN, 0.8f + nextSound * 0.05f, 0.45f);
                    default -> sound(SoundEvents.BLOCK_SAND_STEP, 0.8f, 0.6f);
                }
                nextSound++;
            }
        }
        if (type == Type.BAT) {
            while (nextSound < STEPS.length && p > STEPS[nextSound]) {
                sound(SoundEvents.BLOCK_STONE_STEP, 0.6f, 0.25f + nextSound * 0.18f);
                nextSound++;
            }
            if (nextSound == STEPS.length && p > BAT_HIT) {
                nextSound++;
                sound(SoundEvents.ENTITY_ZOMBIE_BREAK_WOODEN_DOOR, 0.7f, 1f);
                sound(SoundEvents.ENTITY_PLAYER_BIG_FALL, 0.6f, 1f);
            }
            if (nextSound == STEPS.length + 1 && p > 0.38f) {
                nextSound++;
                sound(SoundEvents.ENTITY_PLAYER_BIG_FALL, 0.8f, 0.8f);
            }
            if (nextSound == STEPS.length + 2 && p > BAT_FINISH) {
                nextSound++;
                sound(SoundEvents.ENTITY_ZOMBIE_BREAK_WOODEN_DOOR, 0.5f, 1f);
            }
        }
        if (type == Type.DRAG && (int) (p * MenuRoom.HEAVES + 1f - (float) MenuRoom.YANK_FROM) > heavesHeard) {
            heavesHeard++;
            sound(SoundEvents.BLOCK_WOOL_STEP, 0.7f, 0.55f);
            sound(SoundEvents.BLOCK_WOOD_STEP, 0.6f, 0.65f);
            sound(SoundEvents.ENTITY_PLAYER_BREATH, 0.32f, 1.3f);
        }
        if (type == Type.DRAG) {
            if (DevShots.ON && DRAG_FRAMES > 0) {
                // Developer testing only: a frame every so often, the whole way down.
                if (p * DRAG_FRAMES >= nextShot) {
                    nextShot++;
                    DevShots.take();
                    if (nextShot > DRAG_FRAMES) com.kokuhaku.Kokuhaku.LOG.info("DRAG DEVDONE");
                }
            } else if (DevShots.ON && nextShot < DRAG_SHOTS.length && p > DRAG_SHOTS[nextShot]) {
                nextShot++;
                DevShots.take();
            }
        }
        if (type == Type.PEEK && p > walkStart() && p < walkEnd() && System.currentTimeMillis() - lastStep > 300) {
            lastStep = System.currentTimeMillis();
            sound(SoundEvents.BLOCK_STONE_STEP, 1f, 0.35f);
        }
        if (type == Type.CAR) {
            if (nextSound == 0) {
                nextSound++;
                sound(SoundEvents.BLOCK_NOTE_BLOCK_DIDGERIDOO.value(), 1.5f, 1f);
            }
            if (nextSound == 1 && p > CAR_HIT) {
                nextSound++;
                sound(SoundEvents.ENTITY_ZOMBIE_BREAK_WOODEN_DOOR, 0.5f, 1f);
                sound(SoundEvents.ENTITY_PLAYER_BIG_FALL, 0.6f, 1f);
            }
            if (nextSound == 2 && p > 0.46f) {
                nextSound++;
                sound(SoundEvents.ENTITY_PLAYER_BIG_FALL, 0.8f, 0.9f);
            }
        }
        if (type == Type.NIGHT) {
            if (nextSound == 0 && p > NIGHT_STEP) {
                nextSound++;
                sound(SoundEvents.BLOCK_STONE_STEP, 0.6f, 0.5f);
            }
            if (nextSound == 1 && p > NIGHT_HIT) {
                nextSound++;
                sound(SoundEvents.ENTITY_ZOMBIE_BREAK_WOODEN_DOOR, 0.7f, 1f);
            }
        }
        if (type == Type.WARD && !lightsOut && System.currentTimeMillis() - lastStep > 1100) {
            lastStep = System.currentTimeMillis();
            sound(SoundEvents.BLOCK_NOTE_BLOCK_BIT.value(), 1.9f, 0.12f);
        }
        if (type == Type.JEALOUS && System.currentTimeMillis() - lastStep > (p > JEALOUS_ARM ? 520 : 800)) {
            lastStep = System.currentTimeMillis();
            sound(SoundEvents.ENTITY_WARDEN_HEARTBEAT, 1f, 0.9f);
        }
        if (type == Type.WALK && !glide.isEmpty() && blackness() < 0.5f) glideTick();
        if (type == Type.WALK && glide.isEmpty() && heldSince == 0 && System.currentTimeMillis() - lastStep > 430 && blackness() < 0.5f) {
            lastStep = System.currentTimeMillis();
            sound(SoundEvents.BLOCK_STONE_STEP, 1f, 0.12f);
        }
        float[] shots = type == Type.BAT ? BAT_SHOTS : type == Type.NIGHT ? NIGHT_SHOTS : type == Type.CAR ? CAR_SHOTS : type == Type.JEALOUS ? JEALOUS_SHOTS : SHOT_TIMES;
        if (DevShots.ON && nextShot < shots.length && p > shots[nextShot]) {
            nextShot++;
            DevShots.take();
        }
        // Under the wave it stays black until you come round on the beach, however long the server takes over it.
        if (type == Type.WAVE && p >= 1f && System.currentTimeMillis() - startMs > durationMs + 20_000) stop(true);
        if (p >= 1f && type != Type.WARD && type != Type.WAVE) stop(true);
    }

    private static long lastBreath, lastTick;
    private static int tickTock, nextCue;

    /** A sound from the v2 pack, if it's there. */
    private static void v2(String name, float volume, float pitch) {
        net.minecraft.sound.SoundEvent e = ModSounds.v2(name);
        if (e != null) sound(e, pitch, Math.min(1f, volume));
    }

    /** A scare's sound, as loud as the Scares setting wants it. */
    private static void scare(String name, float volume, float pitch) {
        v2(name, volume * (0.55f + 0.45f * ScreenFx.intensity()), pitch);
    }

    /** Dropping off: your own breathing slowing, the clock by the bed further and further away, your heart. */
    private static void sleepSounds(float p) {
        long now = System.currentTimeMillis();
        float closed = sleepClosed(p);
        if (p > 0.15f && now - lastBreath > (long) (2400 + 1800 * p)) {
            lastBreath = now;
            sound(SoundEvents.ENTITY_PLAYER_BREATH, 0.78f - 0.12f * p, 0.14f * (1f - 0.5f * closed));
        }
        if (p > 0.28f && now - lastTick > (long) (900 + 800 * closed)) {
            lastTick = now;
            sound(SoundEvents.BLOCK_COMPARATOR_CLICK, tickTock++ % 2 == 0 ? 1.9f : 1.65f, 0.1f * (1f - 0.7f * closed));
        }
        if (nextSound == 0 && p > 0.5f) {
            nextSound++;
            v2("heartbeat_slow", 0.3f, 0.92f);
        }
        // Later in the month you aren't always alone as you go.
        if (nextSound == 1 && p > 0.8f) {
            nextSound++;
            if (notAlone()) scare("whisper", 0.3f, 0.92f);
        }
    }

    /** Whether something says your name as you drop off: never in the first fortnight, now and then in the third week, most nights in the fourth. */
    private static boolean notAlone() {
        if (ScreenFx.scares() == GameSettings.Scares.CALM || ClientRun.day < 15) return false;
        if (ClientRun.day >= 22) return ScreenFx.scares() == GameSettings.Scares.INSANE || ClientRun.day % 3 != 0;
        return ClientRun.day % 3 == 0;
    }

    /** The morning outside: birds, or the rain. By the last week the birds have stopped, and it's only your heart. */
    private static void wakeSounds(float p) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.world == null) return;
        float[] at = {0.04f, 0.11f, 0.2f, 0.38f};
        // Waking is also coming round later on (back in the evening, let out, sent home from the ward): birds only at dawn.
        boolean morning = ClientRun.minute >= Schedule.WAKE - 60 && ClientRun.minute < 10 * 60;
        var random = java.util.concurrent.ThreadLocalRandom.current();
        while (nextSound < at.length && p > at[nextSound]) {
            if (client.world.isRaining()) {
                if (nextSound % 2 == 0) sound(SoundEvents.WEATHER_RAIN, 0.8f + nextSound * 0.04f, 0.16f);
            } else if (ClientRun.day < 22 && morning) {
                sound(SoundEvents.ENTITY_PARROT_AMBIENT, 1.45f + random.nextFloat() * 0.4f, 0.07f + random.nextFloat() * 0.04f);
            } else if (nextSound == 0 && ScreenFx.scares() != GameSettings.Scares.CALM) {
                v2("heartbeat_fast", 0.3f, 0.95f);
            }
            nextSound++;
        }
    }

    /** The v2 pack's stings and the rest, on the moments each scene turns. */
    private static void cues(float p) {
        switch (type) {
            case BAT -> {
                if (nextCue == 0 && p > BAT_HIT) {
                    nextCue++;
                    scare("sting_slam", 0.85f, 0.9f);
                }
                if (nextCue == 1 && p > BAT_HIT + 0.04f) {
                    nextCue++;
                    scare("tinnitus", 0.45f, 1f);
                }
                if (nextCue == 2 && p > 0.62f) {
                    nextCue++;
                    v2("heartbeat_slow", 0.5f, 0.85f);
                }
            }
            case CAR -> {
                if (nextCue == 0 && p > CAR_HIT) {
                    nextCue++;
                    scare("sting_short", 0.8f, 0.9f);
                }
                if (nextCue == 1 && p > CAR_HIT + 0.05f) {
                    nextCue++;
                    scare("tinnitus", 0.5f, 1f);
                }
            }
            case NIGHT -> {
                if (nextCue == 0 && p > 0.24f) {
                    nextCue++;
                    v2("heartbeat_fast", 0.35f, 1f);
                }
                if (nextCue == 1 && p > NIGHT_HIT) {
                    nextCue++;
                    scare("sting_slam", 0.9f, 0.85f);
                }
            }
            case PEEK -> {
                if (nextCue == 0 && p > 0.08f) {
                    nextCue++;
                    v2("heartbeat_fast", 0.4f, 1f);
                }
            }
            case WAVE -> {
                // The roar, building behind you before you've turned round to it.
                if (nextCue == 0 && p > 0.2f) {
                    nextCue++;
                    scare("rumble_sub", 0.9f, 0.8f);
                }
                if (nextCue == 1 && p > WAVE_HIT - 0.06f) {
                    nextCue++;
                    scare("rumble_sub", 1f, 0.6f);
                }
            }
            case JEALOUS -> {
                if (nextCue == 0 && p > JEALOUS_ARM) {
                    nextCue++;
                    if (strikes >= 2 && ScreenFx.scares() != GameSettings.Scares.CALM) scare("whisper", 0.4f, 0.9f);
                }
            }
            default -> {
            }
        }
    }

    private static float yawOf(Vec3d d) {
        return (float) (MathHelper.atan2(d.z, d.x) * 180.0 / Math.PI) - 90f;
    }

    private static Key[] keys(Vec3d playerEye, float playerYaw, float playerPitch) {
        Vec3d dir = bedFoot.subtract(bedHead).normalize();
        Vec3d perp = new Vec3d(-dir.z, 0, dir.x);
        Vec3d mid = bedHead.add(bedFoot).multiply(0.5);
        if (type == Type.BAT) return batKeys(playerEye, playerYaw, playerPitch);
        if (type == Type.WAVE) return waveKeys();
        if (type == Type.ASHORE) return ashoreKeys(playerEye, playerYaw, playerPitch);
        if (type == Type.CAR) return carKeys(playerEye, playerYaw, playerPitch);
        if (type == Type.PEEK) {
            // Here standSpot is round the corner and bedFoot the way she went; walkPath is how you get there.
            Vec3d toHer = herPos.subtract(playerEye);
            float herYaw = yawOf(toHer);
            float herPitch = (float) -(MathHelper.atan2(toHer.y, toHer.horizontalLength()) * 180.0 / Math.PI);
            lookYaw = yawOf(bedFoot.subtract(standSpot));
            lookPitch = 0f;
            float walkFrom = walkStart(), walkTo = walkEnd();
            double length = 0;
            for (int i = 1; i < walkPath.size(); i++) length += walkPath.get(i).distanceTo(walkPath.get(i - 1));
            java.util.List<Key> all = new java.util.ArrayList<>();
            all.add(new Key(0f, playerEye, playerYaw, playerPitch));
            all.add(new Key(0.1f, playerEye, herYaw, herPitch));
            all.add(new Key(walkFrom - 0.01f, playerEye, herYaw, herPitch));
            double done = 0;
            for (int i = 0; i < walkPath.size(); i++) {
                if (i > 0) done += walkPath.get(i).distanceTo(walkPath.get(i - 1));
                Vec3d ahead = walkPath.get(Math.min(walkPath.size() - 1, i + 6)).subtract(walkPath.get(i));
                float yaw = ahead.horizontalLengthSquared() < 0.01 ? lookYaw : yawOf(ahead);
                float time = walkFrom + (float) (done / Math.max(0.1, length)) * (walkTo - walkFrom);
                all.add(new Key(time, feetSmoothed(i).add(0, STANDING_EYE, 0), yaw, 3f));
            }
            Vec3d round = walkPath.get(walkPath.size() - 1).add(0, STANDING_EYE, 0);
            float rest = (1f - walkTo) / 3f;
            all.add(new Key(walkTo + rest * 0.6f, round, lookYaw, 0f));
            all.add(new Key(walkTo + rest * 1.4f, round, lookYaw - 40f, 0f));
            all.add(new Key(walkTo + rest * 2.4f, round, lookYaw + 30f, 0f));
            all.add(new Key(1f, round, lookYaw, 0f));
            return all.toArray(new Key[0]);
        }
        if (type == Type.NIGHT) {
            return new Key[]{
                    new Key(0f, playerEye, playerYaw, playerPitch),
                    new Key(0.1f, playerEye, playerYaw, playerPitch),
                    new Key(0.28f, playerEye, playerYaw - 75f, 0f),
                    new Key(0.4f, playerEye, playerYaw - 75f, 0f),
                    new Key(0.6f, playerEye, playerYaw + 75f, 0f),
                    new Key(0.74f, playerEye, playerYaw + 75f, 0f),
                    new Key(1f, playerEye, playerYaw + 75f, 0f),
            };
        }
        if (type == Type.JEALOUS) {
            Vec3d toHer = herPos.subtract(playerEye);
            float herYaw = yawOf(toHer);
            float herPitch = (float) -(MathHelper.atan2(toHer.y, toHer.horizontalLength()) * 180.0 / Math.PI);
            return new Key[]{
                    new Key(0f, playerEye, playerYaw, playerPitch),
                    new Key(0.1f, playerEye, playerYaw, playerPitch),
                    new Key(0.2f, playerEye, herYaw, herPitch),
                    new Key(JEALOUS_ARM - 0.05f, playerEye, herYaw, herPitch),
                    new Key(JEALOUS_ARM + 0.04f, playerEye, playerYaw, 62f),
                    new Key(0.92f, playerEye, playerYaw, 64f),
                    new Key(1f, playerEye, playerYaw, playerPitch),
            };
        }
        // The way out of bed: towards the clear spot the server found beside it.
        Vec3d toSpot = new Vec3d(standSpot.x - mid.x, 0, standSpot.z - mid.z);
        Vec3d side = toSpot.lengthSquared() < 0.01 ? perp : toSpot.normalize();

        Vec3d lying = bedHead.add(dir.multiply(-0.1)).add(0, LYING_EYE, 0);
        Vec3d sitting = bedHead.add(dir.multiply(0.25)).add(0, SITTING_EYE, 0);
        Vec3d edge = mid.add(side.multiply(0.75)).add(0, SITTING_EYE - 0.1, 0);
        Vec3d standing = standSpot.add(0, STANDING_EYE, 0);
        float alongBed = yawOf(dir), outward = yawOf(side);

        if (type == Type.WARD) {
            // A little down the bed: there's a shelf over the pillow, and you'd be looking up at the underside of it.
            Vec3d onPillow = bedHead.add(dir.multiply(WARD_DOWN_THE_BED)).add(0, LYING_EYE, 0);
            Vec3d toThem = herPos.subtract(onPillow);
            float theirYaw = yawOf(toThem);
            float theirPitch = (float) -(MathHelper.atan2(toThem.y, toThem.horizontalLength()) * 180.0 / Math.PI);
            return new Key[]{
                    new Key(0f, onPillow, alongBed, -82f),
                    new Key(0.55f, onPillow, alongBed, -78f),
                    new Key(1f, onPillow, theirYaw, theirPitch),
            };
        }
        if (type == Type.SLEEP) {
            return new Key[]{
                    new Key(0f, playerEye, playerYaw, playerPitch),
                    new Key(0.28f, standing, yawOf(mid.subtract(standing)), 20f),
                    new Key(0.42f, edge, outward, 12f),
                    new Key(0.56f, sitting, alongBed, 15f),
                    new Key(0.74f, lying, alongBed, -82f),
                    new Key(1f, lying, alongBed, -82f),
            };
        }
        return new Key[]{
                new Key(0f, lying, alongBed, -82f),
                new Key(0.36f, lying, alongBed, -78f),
                new Key(0.52f, sitting, alongBed, 12f),
                new Key(0.60f, sitting, alongBed, 18f),
                new Key(0.72f, edge, outward, 25f),
                new Key(0.86f, standing, outward, 5f),
                new Key(1f, playerEye, playerYaw, playerPitch),
        };
    }

    /** You're looking ahead; you half turn; you go down on your side; you're turned towards her. */
    private static Key[] batKeys(Vec3d eye, float yaw, float pitch) {
        MinecraftClient client = MinecraftClient.getInstance();
        Vec3d forward = Vec3d.fromPolar(0f, yaw);
        Vec3d floor = eye.subtract(0, STANDING_EYE - 0.22, 0);
        Vec3d ground = floor.add(forward.multiply(0.8));
        BlockPos at = BlockPos.ofFloored(ground);
        if (client.world != null && !client.world.getBlockState(at).getCollisionShape(client.world, at).isEmpty()) ground = floor;
        Vec3d toHer = herPos.add(0, 1.0, 0).subtract(ground);
        float herYaw = yawOf(toHer);
        float herPitch = (float) -(MathHelper.atan2(toHer.y, toHer.horizontalLength()) * 180.0 / Math.PI);
        return new Key[]{
                new Key(0f, eye, yaw, pitch),
                new Key(0.19f, eye, yaw, pitch),
                new Key(BAT_HIT - 0.005f, eye, yaw + 28f, pitch),
                new Key(BAT_HIT + 0.02f, eye.add(forward.multiply(0.15)).subtract(0, 0.12, 0), yaw + 18f, pitch + 12f, 8f),
                new Key(0.38f, ground, yaw + 50f, 38f, 82f),
                new Key(0.42f, ground.add(0, 0.07, 0), yaw + 47f, 32f, 76f),
                new Key(0.46f, ground, yaw + 50f, 35f, 80f),
                new Key(0.60f, ground, yaw + 50f, 35f, 80f),
                new Key(0.74f, ground, herYaw, herPitch, 24f),
                new Key(1f, ground, herYaw, herPitch, 20f),
        };
    }

    /** When the wave reaches you, 0..1 through the scene. */
    private static final float WAVE_HIT = 0.5f;

    /**
     * Treading water, then the roar: you look round over your shoulder at it, it's on you, and you go down into the
     * dark, turning over. herPos is out where the wave comes from.
     */
    private static Key[] waveKeys() {
        Vec3d toIt = herPos.subtract(startEye);
        float itYaw = yawOf(toIt);
        Vec3d away = new Vec3d(-toIt.x, 0, -toIt.z).normalize();
        Vec3d under = startEye.add(away.multiply(1.6)).subtract(0, 1.9, 0);
        Vec3d deeper = under.add(away.multiply(1.2)).subtract(0, 1.4, 0);
        return new Key[]{
                new Key(0f, startEye, startYaw, startPitch),
                new Key(0.12f, startEye, startYaw, startPitch),
                new Key(0.3f, startEye.add(0, 0.1, 0), itYaw, -8f, -6f),
                new Key(WAVE_HIT - 0.04f, startEye.add(0, 0.35, 0), itYaw, -24f, -4f),
                new Key(WAVE_HIT + 0.05f, under, itYaw + 140f, 40f, 60f),
                new Key(0.75f, deeper, itYaw + 220f, 10f, 140f),
                new Key(1f, deeper.subtract(0, 0.6, 0), itYaw + 280f, -30f, 200f),
        };
    }

    /**
     * Washed up: on your side with your cheek in the sand, the sea coming in and out in front of you. You roll onto
     * your front, push up onto your hands, then your knees, stagger, and stand. herPos is out to sea.
     */
    private static Key[] ashoreKeys(Vec3d eye, float yaw, float pitch) {
        Vec3d feet = eye.subtract(0, STANDING_EYE, 0);
        Vec3d forward = Vec3d.fromPolar(0f, yaw);
        Vec3d toSea = herPos.subtract(feet);
        float seaYaw = yawOf(toSea);
        Vec3d cheek = feet.add(forward.multiply(-0.5)).add(0, 0.22, 0);
        return new Key[]{
                new Key(0f, cheek, seaYaw, 4f, 78f),
                new Key(0.34f, cheek.add(0, 0.02, 0), seaYaw + 6f, 2f, 76f),
                new Key(0.44f, cheek.add(0, 0.04, 0), seaYaw + 10f, 8f, 70f),
                new Key(0.54f, feet.add(forward.multiply(-0.2)).add(0, 0.55, 0), yaw, 62f, 8f),
                new Key(0.64f, feet.add(forward.multiply(-0.1)).add(0, 0.95, 0), yaw, 38f, -5f),
                new Key(0.72f, feet.add(0, 1.2, 0), yaw - 8f, 24f, 7f),
                new Key(0.78f, feet.add(forward.multiply(0.12)).add(0, 1.05, 0), yaw + 6f, 34f, -9f),
                new Key(0.88f, feet.add(0, 1.52, 0), yaw - 3f, 14f, 4f),
                new Key(1f, eye, yaw, pitch),
        };
    }

    /** You look round at the horn, you're thrown back through the air, and you come down hard. */
    private static Key[] carKeys(Vec3d eye, float yaw, float pitch) {
        MinecraftClient client = MinecraftClient.getInstance();
        Vec3d feet = eye.subtract(0, STANDING_EYE, 0);
        Vec3d toCar = herPos.subtract(feet);
        Vec3d away = new Vec3d(-toCar.x, 0, -toCar.z).normalize();
        float carYaw = yawOf(toCar);
        Vec3d floor = feet.add(0, 0.22, 0);
        Vec3d ground = floor.add(away.multiply(3.2));
        BlockPos at = BlockPos.ofFloored(ground);
        if (client.world != null && !client.world.getBlockState(at).getCollisionShape(client.world, at).isEmpty()) ground = floor.add(away.multiply(0.8));
        return new Key[]{
                new Key(0f, eye, yaw, pitch),
                new Key(0.1f, eye, carYaw, 4f),
                new Key(CAR_HIT, eye, carYaw, 4f),
                new Key(0.3f, feet.add(away.multiply(1.6)).add(0, 1.9, 0), carYaw + 150f, -35f, 50f),
                new Key(0.46f, ground, carYaw + 215f, 28f, 88f),
                new Key(0.5f, ground.add(0, 0.1, 0), carYaw + 212f, 24f, 80f),
                new Key(0.54f, ground, carYaw + 215f, 26f, 86f),
                new Key(1f, ground, carYaw + 215f, 26f, 86f),
        };
    }

    private static float walkStart() {
        return Peeker.WALK_AT * 50f / durationMs;
    }

    private static float walkEnd() {
        return 1f - Peeker.LOOK_TICKS * 50f / durationMs;
    }

    /** The ground under point i, averaged with its neighbours so stairs climb evenly. */
    private static Vec3d feetSmoothed(int i) {
        double y = 0;
        int from = Math.max(0, i - 3), to = Math.min(walkPath.size() - 1, i + 3);
        for (int n = from; n <= to; n++) y += walkPath.get(n).y;
        Vec3d at = walkPath.get(i);
        return new Vec3d(at.x, y / (to - from + 1), at.z);
    }

    /** Skiing or on the chairlift: no steps, the speed building and easing off, leaning into the turns. */
    private static double[] glideCamera() {
        boolean ski = SKI.equals(glide);
        double q = ski ? PathWalker.glide(progress()) : progress();
        Vec3d at = walker.at(q);
        float wanted = yawOf(walker.heading(q));
        double ahead = Math.min(1, q + 4 / Math.max(4, walker.length()));
        bend = MathHelper.wrapDegrees(yawOf(walker.heading(ahead)) - wanted);
        float pitch = ski ? 7f + (float) Math.toDegrees(Math.atan(Math.max(0, walker.drop(q)))) * 0.6f : LIFT_PITCH;
        // With the class: a glance across at whoever's talking, and on the chair, your own seat beside them.
        // With the class below you on the run, eyes up a little to keep them in sight over whoever's talking.
        if (ski && SkiParty.on()) pitch = 2f + (float) Math.toDegrees(Math.atan(Math.max(0, walker.drop(q)))) * 0.4f;
        Vec3d talker = SkiParty.on() ? SkiParty.speakerAt() : null;
        if (talker != null) {
            wanted += MathHelper.wrapDegrees(yawOf(talker.subtract(at)) - wanted) * (ski ? 0.3f : 0.35f);
            if (!ski) pitch = 7f;
        }
        if (SkiParty.riding()) {
            Vec3d eye = SkiParty.seat(at, walker.heading(q));
            at = eye.add(0, -LIFT_EYE, 0);
        }
        long now = System.currentTimeMillis();
        float turn = 1f - (float) Math.exp(-(now - lastFrame) / (ski ? 150.0 : 400.0));
        lastFrame = now;
        walkYaw += MathHelper.wrapDegrees(wanted - walkYaw) * turn;
        walkPitch += (pitch - walkPitch) * turn;
        // On skis you lean into a turn; on the chair you swing a little in the wind.
        float lean = ski ? MathHelper.clamp(bend * LEAN, -MOST_LEAN, MOST_LEAN) : (float) Math.sin(now / 1100.0) * 1.5f;
        roll += (lean * bobbing() - roll) * turn;
        double chatter = ski ? Math.sin(now / 37.0) * 0.012 * bobbing() : 0;
        return new double[]{at.x, at.y + (ski ? SKI_EYE : LIFT_EYE) + chatter, at.z, walkYaw, walkPitch};
    }

    /** The noise of it, and on skis the snow thrown up off the edges, more of it the harder you turn. */
    private static void glideTick() {
        MinecraftClient client = MinecraftClient.getInstance();
        long now = System.currentTimeMillis();
        boolean ski = SKI.equals(glide);
        if (!ski) {
            if (now - lastStep > 2600) {
                lastStep = now;
                sound(SoundEvents.BLOCK_CHAIN_STEP, 0.55f, 0.5f);
            }
            return;
        }
        if (now - lastWind > 3800) {
            lastWind = now;
            sound(SoundEvents.ITEM_ELYTRA_FLYING, 1.1f, 0.18f);
        }
        float hard = Math.min(1f, Math.abs(bend) / 30f);
        if (now - lastStep > 380 - hard * 200) {
            lastStep = now;
            sound(SoundEvents.BLOCK_POWDER_SNOW_STEP, 0.8f + hard * 0.5f, 0.35f + hard * 0.5f);
        }
        if (client.world == null || walker == null) return;
        double q = PathWalker.glide(progress());
        Vec3d at = walker.at(q), heading = walker.heading(q), right = new Vec3d(-heading.z, 0, heading.x);
        // Off the outside of the turn: away from the way you're leaning.
        Vec3d out = right.multiply(bend > 0 ? -1 : 1);
        // Off the tips, out ahead and down by the snow, where you'd see it go: finer and more of it, so it's a spray
        // and not lumps thrown past your face.
        Vec3d feet = at.add(heading.multiply(3.4)).add(0, -1.6, 0);
        int count = 2 + (int) (hard * 8);
        for (int i = 0; i < count; i++) {
            double spread = (client.world.random.nextDouble() - 0.5) * 0.8;
            Vec3d from = feet.add(out.multiply(0.5 + client.world.random.nextDouble() * 0.4)).add(heading.multiply(spread));
            Vec3d v = out.multiply(0.1 + hard * 0.18).add(heading.multiply(0.05)).add(0, 0.04 + client.world.random.nextDouble() * 0.07, 0);
            SkiParty.spray(client, from.x, from.y, from.z, v.x, v.y, v.z);
        }
    }

    /** Steady along the route, looking where you're going, and round at whoever's speaking. */
    private static double[] walkCamera() {
        if (!glide.isEmpty()) return glideCamera();
        // Paced like walking: getting going, round the corners, arriving. The server walks the others the same way.
        float p = (float) walker.paced(progress());
        Vec3d at = walker.at(p);
        float wanted = yawOf(walker.heading(p));
        // Downhill, you look where you're going: down the slope, not out at the sky.
        float pitch = 1f + (float) Math.toDegrees(Math.atan(Math.max(0, walker.drop(p)))) * 0.75f;
        MinecraftClient client = MinecraftClient.getInstance();
        long now = System.currentTimeMillis();
        Vec3d eyeAt = at.add(0, STANDING_EYE, 0);
        boolean someoneSpeaking = speaker >= 0 && now < speakerUntil && client.world != null && client.world.getEntityById(speaker) != null;
        if (someoneSpeaking) {
            // Round to them, as far as you would without stopping: most of the way, and at their face.
            Entity them = client.world.getEntityById(speaker);
            Vec3d to = them.getEyePos().subtract(eyeAt);
            // Not right round, though: you're still walking, and you'd only see the wall beside you.
            wanted = wanted + MathHelper.clamp(MathHelper.wrapDegrees(yawOf(to) - wanted) * SPEAKER_TURN, -MOST_TO_SPEAKER, MOST_TO_SPEAKER);
            pitch = MathHelper.clamp((float) -Math.toDegrees(Math.atan2(to.y, Math.sqrt(to.x * to.x + to.z * to.z))), -12f, 14f) + 2f;
        } else if (heldSince == 0 && client.world != null) {
            // Nobody talking: your eyes wander now and then, to someone on the street or across at the houses.
            Float glance = glance(client, eyeAt, wanted, now);
            if (glance != null) wanted = glance;
            // A crossing just ahead: a look one way down the road and then the other before you step out.
            Float both = bothWays(client, p, wanted, now);
            if (both != null) wanted = both;
        }
        float turn = 1f - (float) Math.exp(-(now - lastFrame) / 300.0);
        lastFrame = now;
        walkYaw += MathHelper.wrapDegrees(wanted - walkYaw) * turn;
        walkPitch += (pitch - walkPitch) * turn;
        pitch = walkPitch;
        double stride = (now - startMs) / 215.0;
        // Going down a slope this steep you're gliding, not stepping.
        boolean walking = heldSince == 0 && walker.drop(p) < 0.3;
        // Slower going, gentler steps: at the start, round corners and as you arrive the bob eases with the pace.
        double pace = MathHelper.clamp((walker.paced(Math.min(1, progress() + 0.01f)) - p) / 0.01, 0.3, 1.2);
        double bob = walking ? Math.abs(Math.sin(stride)) * STRIDE_BOB * bobbing() * pace : 0;
        roll = walking ? (float) (Math.sin(stride) * STRIDE_ROLL * bobbing() * pace) : 0f;
        Vec3d sway = Vec3d.fromPolar(0f, walkYaw + 90f).multiply(walking ? Math.sin(stride) * STRIDE_SWAY * bobbing() * pace : 0);
        Vec3d eye = new Vec3d(at.x + sway.x, at.y + STANDING_EYE + bob, at.z + sway.z);
        // Out of your own front door: from your own eyes, where you were standing, into the walk over the first few steps.
        if (fromDoor && startEye != null) eye = startEye.lerp(eye, smooth((now - startMs) / (float) DOOR_JOIN_MS));
        return new double[]{eye.x, eye.y, eye.z, walkYaw, pitch};
    }

    /** How far round you turn to whoever's talking on a walk, and how a glance goes: how often, for how long, how far. */
    private static final float SPEAKER_TURN = 0.5f, MOST_TO_SPEAKER = 32f, GLANCE_SIDE = 26f, GLANCE_REACH = 15f, MOST_GLANCE = 70f;
    private static final long GLANCE_EVERY_MS = 8200, GLANCE_MS = 1700;
    /** How far short of a crossing you start looking both ways, in blocks. */
    private static final double LOOK_FROM = 6.5;
    /** How much open space to the side a glance across needs, in blocks. */
    private static final double OPEN_SIDE = 4.0;

    /** Every so often, a few seconds' look: at someone walking nearby if there's anyone ahead of you, else off to the side. */
    private static Float glance(MinecraftClient client, Vec3d eye, float ahead, long now) {
        long t = (now - startMs) % GLANCE_EVERY_MS;
        if (now - startMs < 3000 || t > GLANCE_MS) return null;
        int which = (int) ((now - startMs) / GLANCE_EVERY_MS);
        float ease = smooth(t / 350f) * smooth((GLANCE_MS - t) / 450f);
        Entity best = null;
        double nearest = GLANCE_REACH * GLANCE_REACH;
        for (Entity e : client.world.getEntities()) {
            if (!(e instanceof net.minecraft.entity.LivingEntity) || e == client.player || e.getId() == speaker) continue;
            double d = e.squaredDistanceTo(eye);
            // Not anyone right on top of you: you'd be looking into their ear.
            if (d < 16 || d > nearest) continue;
            float off = MathHelper.wrapDegrees(yawOf(e.getPos().subtract(eye)) - ahead);
            if (Math.abs(off) > MOST_GLANCE) continue;
            nearest = d;
            best = e;
        }
        float off;
        if (best != null) off = MathHelper.wrapDegrees(yawOf(best.getPos().subtract(eye)) - ahead);
        else {
            // Across at the houses, if there's anything to see that way and not just the wall you're walking past.
            off = which % 2 == 0 ? GLANCE_SIDE : -GLANCE_SIDE;
            Vec3d look = Vec3d.fromPolar(0f, ahead + off).multiply(OPEN_SIDE);
            if (client.world.raycast(new net.minecraft.world.RaycastContext(eye, eye.add(look), net.minecraft.world.RaycastContext.ShapeType.COLLIDER, net.minecraft.world.RaycastContext.FluidHandling.NONE, client.player)).getType() != net.minecraft.util.hit.HitResult.Type.MISS) return null;
        }
        return ahead + off * ease;
    }

    /** Just short of the stripes: right, left, then on across. Cars keep left here, so the near lane's traffic comes from the right. */
    private static Float bothWays(MinecraftClient client, float p, float ahead, long now) {
        double length = Math.max(1, walker.length());
        for (double before = 0.5; before <= LOOK_FROM; before += 0.5) {
            Vec3d spot = walker.at(Math.min(1, p + before / length));
            BlockPos under = BlockPos.ofFloored(spot.x, spot.y - 0.5, spot.z);
            if (!client.world.getBlockState(under).isOf(net.minecraft.block.Blocks.QUARTZ_BLOCK) && !client.world.getBlockState(under.down()).isOf(net.minecraft.block.Blocks.QUARTZ_BLOCK)) continue;
            // Already on them: eyes front.
            BlockPos here = BlockPos.ofFloored(walker.at(p).x, walker.at(p).y - 0.5, walker.at(p).z);
            if (client.world.getBlockState(here).isOf(net.minecraft.block.Blocks.QUARTZ_BLOCK) || client.world.getBlockState(here.down()).isOf(net.minecraft.block.Blocks.QUARTZ_BLOCK)) return null;
            float phase = (float) ((LOOK_FROM - before) / (LOOK_FROM - 0.5));
            float look = phase < 0.42f ? 50f * smooth(phase / 0.15f) : phase < 0.84f ? -50f * smooth((phase - 0.42f) / 0.15f) : 0f;
            return ahead + look;
        }
        return null;
    }

    /** Which way the train's facing: it goes round corners now, and you with it. */
    private static float carriageYaw() {
        return carriage instanceof com.simibubi.create.content.contraptions.OrientedContraptionEntity train ? train.getYaw() : 0f;
    }

    /** The train's body, however far down the line it's got. */
    private static Entity carriage(MinecraftClient client) {
        if (client.world == null) return null;
        for (Entity e : client.world.getEntities()) if (e instanceof com.simibubi.create.content.trains.entity.CarriageContraptionEntity) return e;
        return null;
    }

    /** Carried along with the carriage, looking out of the window, and round at whoever's speaking. */
    private static double[] rideCamera(float tickDelta) {
        if (carriage == null || carriage.isRemoved()) carriage = carriage(MinecraftClient.getInstance());
        float turned = carriage == null ? 0f : MathHelper.wrapDegrees(carriageYaw() - rideFrom);
        Vec3d at = carriage == null ? standSpot : carriage.getLerpedPos(tickDelta).add(rideOffset.rotateY(-turned * MathHelper.RADIANS_PER_DEGREE));
        float wanted = RIDE_YAW + turned;
        MinecraftClient client = MinecraftClient.getInstance();
        long now = System.currentTimeMillis();
        if (speaker >= 0 && now < speakerUntil && client.world != null && client.world.getEntityById(speaker) != null) wanted = RIDE_YAW + turned + 62f;
        float turn = 1f - (float) Math.exp(-(now - lastFrame) / 340.0);
        lastFrame = now;
        walkYaw += MathHelper.wrapDegrees(wanted - walkYaw) * turn;
        double rattle = Math.sin(now / 95.0) * RIDE_RATTLE * bobbing();
        return new double[]{at.x, at.y + STANDING_EYE + rattle, at.z, walkYaw, 2f};
    }

    /** The game's own view bobbing switch: with it off, your steps don't rock the camera here either. */
    private static double bobbing() {
        return MinecraftClient.getInstance().options.getBobView().getValue() ? 1 : 0;
    }

    /** The scenes whose camera moves as one, through its poses: the slow ones. The hits keep their jolts. */
    private static boolean flows() {
        return type == Type.SLEEP || type == Type.WAKE || type == Type.WARD || type == Type.NIGHT || type == Type.JEALOUS || type == Type.ASHORE;
    }

    /**
     * The camera at p along a smooth curve through the keys: x, y, z, yaw, pitch, roll. Each is a monotone cubic
     * (Fritsch and Carlson), so it never overshoots a pose, comes to rest where it changes direction or holds still,
     * and eases out of the first pose and into the last.
     */
    /** flow's working space, kept between frames rather than made new for every one (it's only ever used on the render thread). */
    private static double[] flowTimes = new double[0];
    private static double[][] flowValues = new double[6][0];
    private static final double[] FLOW_OUT = new double[6];

    /** The pose at p, in FLOW_OUT: read it straight away, as the next call writes over it. */
    private static double[] flow(Key[] k, float p) {
        int n = k.length;
        if (flowTimes.length != n) {
            flowTimes = new double[n];
            flowValues = new double[6][n];
        }
        double[] times = flowTimes;
        double[][] v = flowValues;
        for (int i = 0; i < n; i++) {
            times[i] = k[i].time();
            v[0][i] = k[i].pos().x;
            v[1][i] = k[i].pos().y;
            v[2][i] = k[i].pos().z;
            // Yaw the short way round from each pose to the next.
            v[3][i] = i == 0 ? k[0].yaw() : v[3][i - 1] + MathHelper.wrapDegrees(k[i].yaw() - k[i - 1].yaw());
            v[4][i] = k[i].pitch();
            v[5][i] = k[i].roll();
        }
        int i = 0;
        while (i < n - 2 && p > times[i + 1]) i++;
        double h = times[i + 1] - times[i];
        double s = h <= 1e-6 ? 1 : MathHelper.clamp((p - times[i]) / h, 0, 1);
        double s2 = s * s, s3 = s2 * s;
        double h00 = 2 * s3 - 3 * s2 + 1, h10 = s3 - 2 * s2 + s, h01 = -2 * s3 + 3 * s2, h11 = s3 - s2;
        double[] out = FLOW_OUT;
        for (int c = 0; c < 6; c++) {
            out[c] = h00 * v[c][i] + h10 * h * slope(times, v[c], i) + h01 * v[c][i + 1] + h11 * h * slope(times, v[c], i + 1);
        }
        return out;
    }

    /** The curve's slope through key i: none at the ends, where it turns, or where it holds; otherwise a weighted mean of the two sides. */
    private static double slope(double[] t, double[] y, int i) {
        if (i <= 0 || i >= t.length - 1) return 0;
        double h0 = t[i] - t[i - 1], h1 = t[i + 1] - t[i];
        if (h0 <= 1e-6 || h1 <= 1e-6) return 0;
        double d0 = (y[i] - y[i - 1]) / h0, d1 = (y[i + 1] - y[i]) / h1;
        if (d0 * d1 <= 0) return 0;
        double w1 = 2 * h1 + h0, w2 = h1 + 2 * h0;
        return (w1 + w2) / (w1 / d0 + w2 / d1);
    }

    /** Where the camera is this frame: {x, y, z, yaw, pitch}. */
    public static double[] camera(Entity player, float tickDelta) {
        if (type == Type.BLACK) return new double[]{bedHead.x, bedHead.y + LYING_EYE, bedHead.z, 0, -82};
        if (type == Type.DRAG) return dragCamera();
        if (type == Type.TIED) {
            double shake = tiedShake == 0f ? 0 : Math.sin(System.currentTimeMillis() / 38.0) * 0.012 * tiedShake;
            roll = tiedRoll;
            return new double[]{standSpot.x + shake - tiedSlide, standSpot.y - tiedDrop, standSpot.z, tiedYaw, tiedPitch};
        }
        if (type == Type.WALK) return walkCamera();
        if (type == Type.RIDE) return rideCamera(tickDelta);
        if (type == Type.JOURNEY) return Journey.camera(player, tickDelta);
        if (type == Type.GRAB) {
            // Dragged backwards, head pulled up, fighting it. You can't turn round.
            long now = System.currentTimeMillis();
            long dt = Math.max(0, Math.min(100, now - grabFrame));
            grabFrame = now;
            struggling *= (float) Math.exp(-dt / 95.0);
            float wrench = (float) Math.sin(now / 37.0) * struggling * 7f, heave = (float) Math.sin(now / 280.0) * 1.6f;
            roll = heave + wrench * 0.6f;
            Vec3d back = Vec3d.fromPolar(0f, startYaw).multiply(-0.25 - Math.sin(now / 400.0) * 0.05);
            Vec3d at = startEye.add(back).add(0, -0.12, 0);
            return new double[]{at.x, at.y, at.z, startYaw + wrench, -16f + heave + wrench * 0.4f};
        }
        boolean live = type == Type.WAKE || type == Type.ASHORE;
        Vec3d eye = live ? player.getCameraPosVec(tickDelta) : startEye;
        float yawNow = live ? player.getYaw(tickDelta) : startYaw;
        float pitchNow = live ? player.getPitch(tickDelta) : startPitch;
        Key[] k = keys(eye, yawNow, pitchNow);
        float p = progress();
        int i = 0;
        while (i < k.length - 2 && p > k[i + 1].time()) i++;
        Key a = k[i], b = k[i + 1];
        float t = MathHelper.clamp((p - a.time()) / (b.time() - a.time()), 0f, 1f);
        // Walking is steady: easing every little stretch of it would make you lurch.
        if (type != Type.PEEK || p < walkStart() || p >= walkEnd()) t = t * t * (3 - 2 * t);
        Vec3d pos = a.pos().lerp(b.pos(), t);
        float yaw = a.yaw() + MathHelper.wrapDegrees(b.yaw() - a.yaw()) * t;
        float pitch = MathHelper.lerp(t, a.pitch(), b.pitch());
        roll = MathHelper.lerp(t, a.roll(), b.roll());
        if (flows()) {
            // Through the poses in one movement, not stopping at each: it only comes to rest where it turns back or holds.
            double[] f = flow(k, p);
            pos = new Vec3d(f[0], f[1], f[2]);
            yaw = (float) f[3];
            pitch = (float) f[4];
            roll = (float) f[5];
        }
        if (type == Type.PEEK && p > walkStart() && p < walkEnd()) {
            // A sprinting stride.
            pos = pos.add(0, (Math.abs(Math.sin((System.currentTimeMillis() - startMs) / 100.0)) * 0.1 - 0.05) * bobbing(), 0);
        }
        if (type == Type.WAVE && p > WAVE_HIT) {
            // Under, and turning over: nothing's still, and nothing's the right way up.
            double u = (System.currentTimeMillis() - startMs) / 1000.0;
            yaw += (float) (Math.sin(u * 2.3) * 14);
            pitch += (float) (Math.cos(u * 1.7) * 10);
            roll += (float) (Math.sin(u * 1.3) * 25);
        }
        if (type == Type.ASHORE && p > 0.5f && p < 0.97f) {
            // Legs that won't quite hold you yet.
            double u = (System.currentTimeMillis() - startMs) / 1000.0;
            float shaky = 1f - MathHelper.clamp((p - 0.85f) / 0.12f, 0f, 1f);
            roll += (float) (Math.sin(u * 2.1) * 3.5 * shaky);
            pos = pos.add(Math.sin(u * 1.6) * 0.04 * shaky, 0, Math.cos(u * 1.9) * 0.04 * shaky);
        }
        if (type == Type.BAT || type == Type.CAR) {
            // The whole world jolts with the hit, then settles.
            float jolt = MathHelper.clamp(1f - Math.abs(p - (type == Type.CAR ? CAR_HIT : BAT_HIT)) / 0.09f, 0f, 1f) * 5f;
            yaw += (float) Math.sin(System.currentTimeMillis() / 17.0) * jolt;
            pitch += (float) Math.cos(System.currentTimeMillis() / 23.0) * jolt;
        }
        // Breathing, so a still shot isn't a frozen one.
        double breath = Math.sin((System.currentTimeMillis() - startMs) / 700.0) * 0.012;
        return new double[]{pos.x, pos.y + breath, pos.z, yaw, pitch};
    }
}
