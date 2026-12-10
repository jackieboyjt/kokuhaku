package com.kokuhaku.client;

import com.kokuhaku.Difficulty;
import com.kokuhaku.KokuhakuClient;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.WorldRenderer;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.client.sound.SoundInstance;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector4f;

import java.util.ArrayList;
import java.util.List;

/**
 * The posters on the bedroom's left wall, one for each difficulty, and the sticky notes for the modes beside them.
 * Choosing how hard it'll be is looking at them: the camera (your head) turns to the wall and you pick one off it.
 * Choose Impossible and she does the rest herself, in the room, in front of you: walks over, tears the others down,
 * screws them up and drops them on the floor, and turns round to you.
 *
 * All of it is drawn here, client side, over the wall the server built: the posters aren't blocks, so they can lift
 * when you look at them, swing off a pin, and come away in her hand.
 */
public final class PosterWall {
    private PosterWall() {
    }

    private static Identifier tex(String name) {
        return new Identifier(KokuhakuClient.MOD_ID, "textures/entity/poster/" + name + ".png");
    }

    /** The face of the wall, just off it; and how far off it the paper goes, over the photographs she's put up there. */
    private static final double WALL_X = -3.985, PAPER = 0.018;
    private static final int FULL_BRIGHT = LightmapTextureManager.MAX_LIGHT_COORDINATE;

    /** One thing pinned to the wall: where its middle is, how big, how crooked, and where its pins go (in its own 0..1). */
    public record Sheet(Identifier texture, double z, double y, float w, float h, float tilt, float[][] pins, Identifier pin, String line) {
    }

    private static final float[][] TWO_PINS = {{0.1f, 0.06f}, {0.9f, 0.06f}}, ONE_PIN = {{0.5f, 0.05f}}, TOP_LEFT = {{0.12f, 0.07f}};
    /** Left to right as you look at them: Easy nearest the door, Impossible nearest the bed. */
    public static final Sheet[] POSTERS = {
            new Sheet(tex("easy"), -0.28, 101.72, 0.80f, 1.07f, 3.5f, TWO_PINS, tex("pin_yellow"), "i'll leave you little hints."),
            new Sheet(tex("medium"), -1.38, 101.62, 0.80f, 1.07f, -2f, ONE_PIN, tex("pin_blue"), "no more easy hints."),
            new Sheet(tex("hard"), -2.47, 101.78, 0.80f, 1.07f, 4.5f, TWO_PINS, tex("pin_red"), "don't keep me waiting."),
            new Sheet(tex("impossible"), -3.66, 101.56, 0.88f, 1.17f, -8f, TOP_LEFT, tex("pin_red"), "no one can save you."),
    };
    /** The mode's note, under the gap between Hard and Impossible. */
    private static final double NOTE_Z = -3.0, NOTE_Y = 100.86;
    private static final float NOTE_SIZE = 0.4f, NOTE_TILT = 7f;
    public static final int NOTE = 4;
    private static final Identifier FIND = tex("note_find"), SURVIVE = tex("note_survive"), TOGETHER = tex("note_together"), ACCOMPLICE = tex("note_accomplice");
    private static final Identifier BALL = tex("ball"), BULB = tex("bulb");

    private static final SoundEvent TEAR = SoundEvent.of(new Identifier(KokuhakuClient.MOD_ID, "poster_tear"));
    private static final SoundEvent CRUMPLE = SoundEvent.of(new Identifier(KokuhakuClient.MOD_ID, "paper_crumple"));
    private static final SoundEvent LAND = SoundEvent.of(new Identifier(KokuhakuClient.MOD_ID, "paper_land"));

    /** Draws the wall every frame, and listens for the host's choosing, to show it to the rest of the party. */
    public static void init() {
        net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents.AFTER_ENTITIES.register(PosterWall::render);
        net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.registerGlobalReceiver(com.kokuhaku.net.Net.MENU_WALL, (client, handler, buf, sender) -> {
            boolean wanted = buf.readBoolean();
            int over = buf.readByte();
            boolean flipped = buf.readBoolean(), tearing = buf.readBoolean();
            client.execute(() -> {
                if (!MenuScene.isActive() || !Party.isGuest(client)) return;
                lookWanted = wanted || tearing;
                hovered = over;
                noteFlipped = flipped;
                party = true;
                if (tearing) takeDown(false, () -> {
                });
            });
        });
    }

    private static boolean sentLook = false, sentFlipped = false, sentTearing = false;
    private static int sentHovered = -1;

    /** The host tells the others what they're looking at, whenever it changes, so the whole party sees it. */
    public static void share() {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.getNetworkHandler() == null || Party.isGuest(client) || Party.members.size() < 2) return;
        boolean tearing = takedown != null;
        if (sentLook == lookWanted && sentHovered == hovered && sentFlipped == noteFlipped && sentTearing == tearing) return;
        sentLook = lookWanted;
        sentHovered = hovered;
        sentFlipped = noteFlipped;
        sentTearing = tearing;
        net.minecraft.network.PacketByteBuf buf = net.fabricmc.fabric.api.networking.v1.PacketByteBufs.create();
        buf.writeBoolean(lookWanted);
        buf.writeByte(hovered);
        buf.writeBoolean(noteFlipped);
        buf.writeBoolean(tearing);
        net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.send(com.kokuhaku.net.Net.MENU_WALL, buf);
    }

    // ------------------------------------------------------------------------------------------ what's going on

    /** Whether the note says the other mode: "survive her" alone, "one of you is mine" in a party. */
    public static boolean noteFlipped = false, party = false;
    /** What's under the mouse (or picked with the keys): 0..3 the posters, NOTE the note, -1 nothing. */
    public static int hovered = -1;
    /** How far each one's lifted off the wall towards you, eased. */
    private static final float[] lift = new float[NOTE + 1];
    /** How far round the head's turned: 0 at the menu, 1 looking at the wall. And where it's going. */
    private static float look = 0f;
    private static boolean lookWanted = false;
    private static long lastFrame = 0L;
    /** How long the turn takes, there or back, in seconds. */
    private static final float TURN_SECONDS = 1.25f;
    /** When the note was last flipped over, for its little lift and settle. */
    private static long flippedAt = 0L;

    public static void lookAtWall(boolean wanted) {
        lookWanted = wanted;
    }

    public static boolean lookingAtWall() {
        return lookWanted;
    }

    /** 0..1: how far the turn's got. */
    public static float look() {
        return look;
    }

    public static void flipNote() {
        flippedAt = System.currentTimeMillis();
    }

    /** Back as it was the first time: every poster up, nobody on the floor, facing her. */
    public static void reset() {
        lookWanted = false;
        look = 0f;
        hovered = -1;
        java.util.Arrays.fill(lift, 0f);
        takedown = null;
        balls.clear();
        HerWall.reset();
        sentLook = sentFlipped = sentTearing = false;
        sentHovered = -1;
    }

    // ------------------------------------------------------------------------------------------ the camera

    /** Where the head ends up: back from the wall, level with the posters, and the angle it looks at them from. */
    private static final Vec3d WALL_EYE = new Vec3d(-1.3, 101.55, -1.95), WALL_AT = new Vec3d(WALL_X, 101.42, -1.95);

    private static float smooth(float t) {
        t = MathHelper.clamp(t, 0f, 1f);
        return t * t * (3f - 2f * t);
    }

    /** Moves the turn along, once a frame. */
    private static void step() {
        long now = System.nanoTime();
        float dt = lastFrame == 0L ? 0f : Math.min(0.1f, (now - lastFrame) / 1e9f);
        lastFrame = now;
        look = lookWanted ? Math.min(1f, look + dt / TURN_SECONDS) : Math.max(0f, look - dt / TURN_SECONDS);
        for (int i = 0; i <= NOTE; i++) {
            float want = i == hovered && takedown == null ? 1f : 0f;
            lift[i] += (want - lift[i]) * (1f - (float) Math.exp(-dt * 9f));
        }
    }

    /**
     * The camera, given where the menu would have it: turned towards the wall by however far the turn's got. The head
     * goes round first and the rest of you follows it in, so it reads as looking, not as being moved.
     */
    public static double[] camera(Vec3d pos, float yaw, float pitch) {
        step();
        if (look <= 0f) return null;
        float turn = smooth(look), lean = smooth((look - 0.15f) / 0.85f);
        Vec3d to = WALL_AT.subtract(WALL_EYE);
        float wallYaw = (float) (MathHelper.atan2(-to.x, to.z) * MathHelper.DEGREES_PER_RADIAN);
        float wallPitch = (float) -(MathHelper.atan2(to.y, to.horizontalLength()) * MathHelper.DEGREES_PER_RADIAN);
        // While she's at the wall, the head goes a little way after her.
        if (takedown != null) {
            Vec3d her = takedown.her;
            Vec3d toHer = her.add(0, 1.3, 0).subtract(WALL_EYE);
            float herYaw = (float) (MathHelper.atan2(-toHer.x, toHer.z) * MathHelper.DEGREES_PER_RADIAN);
            wallYaw += MathHelper.wrapDegrees(herYaw - wallYaw) * 0.18f * takedown.follow;
        }
        // Half way round, the head dips a little, the way it does when you turn to look at something.
        double dip = Math.sin(Math.PI * turn) * 0.05;
        Vec3d at = pos.lerp(WALL_EYE, lean).add(0, -dip, 0);
        return new double[] {at.x, at.y, at.z, MathHelper.lerpAngleDegrees(turn, yaw, wallYaw), MathHelper.lerp(turn, pitch, wallPitch)};
    }

    // ------------------------------------------------------------------------------------------ picking

    /** Each one's outline on the screen, as the last frame drew it, in GUI pixels: x0,y0 .. x3,y3. */
    private static final float[][] onScreen = new float[NOTE + 1][];

    /** Which one's under this point of the screen (GUI pixels), or -1. The note's last, so it wins where they overlap. */
    public static int pick(double x, double y) {
        if (look < 0.85f) return -1;
        for (int i = NOTE; i >= 0; i--) {
            float[] q = onScreen[i];
            if (q != null && inside(q, x, y)) return i;
        }
        return -1;
    }

    /** Its middle on the screen, in GUI pixels, or null. */
    public static float[] centre(int i) {
        float[] q = onScreen[i];
        if (q == null) return null;
        return new float[] {(q[0] + q[2] + q[4] + q[6]) / 4f, (q[1] + q[3] + q[5] + q[7]) / 4f};
    }

    /** Its outline on the screen, in GUI pixels, or null. */
    public static float[] outline(int i) {
        return onScreen[i];
    }

    private static boolean inside(float[] q, double x, double y) {
        boolean pos = false, neg = false;
        for (int i = 0; i < 4; i++) {
            float ax = q[i * 2], ay = q[i * 2 + 1], bx = q[(i + 1) % 4 * 2], by = q[(i + 1) % 4 * 2 + 1];
            double cross = (bx - ax) * (y - ay) - (by - ay) * (x - ax);
            if (cross > 0) pos = true;
            if (cross < 0) neg = true;
        }
        return !(pos && neg);
    }

    // ------------------------------------------------------------------------------------------ drawing

    private static Matrix4f view, projection;
    private static Vec3d cameraAt = Vec3d.ZERO;

    public static void render(WorldRenderContext context) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (!MenuScene.isActive() || client.world == null || context.consumers() == null) return;
        VertexConsumerProvider consumers = context.consumers();
        MatrixStack matrices = context.matrixStack();
        cameraAt = context.camera().getPos();
        view = new Matrix4f(matrices.peek().getPositionMatrix());
        projection = new Matrix4f(context.projectionMatrix());
        long now = System.currentTimeMillis();
        if (takedown != null) takedown.step(client, now);
        // What else is on the wall, and now and then, for a second, what's really on it.
        HerWall.step(client, now, lookWanted && look >= 1f, takedown != null);
        HerWall.render(client, matrices, consumers, cameraAt, now);
        lights(matrices, consumers, now);
        for (int i = 0; i < POSTERS.length; i++) poster(client, matrices, consumers, i, now);
        note(client, matrices, consumers, now);
        balls(client, matrices, consumers, now);
        if (consumers instanceof VertexConsumerProvider.Immediate immediate) immediate.draw();
    }

    /** Puts the matrices at a sheet's middle, turned so x runs to the right along the wall, y up, and z out of it. */
    private static void onWall(MatrixStack matrices, double y, double z, double out) {
        matrices.translate(WALL_X + out - cameraAt.x, y - cameraAt.y, z - cameraAt.z);
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(90f));
    }

    /** The light on the wall there, and never so dark you can't read what's on it: the fairy lights are right over it. */
    private static int lightAt(MinecraftClient client, double y, double z) {
        int light = WorldRenderer.getLightmapCoordinates(client.world, BlockPos.ofFloored(WALL_X + 0.5, y, z));
        return LightmapTextureManager.pack(Math.max(LEAST_LIGHT, LightmapTextureManager.getBlockLightCoordinates(light)), LightmapTextureManager.getSkyLightCoordinates(light));
    }

    private static final int LEAST_LIGHT = 9;

    /** Brighter by this many levels (or darker, below 0). */
    private static int brighter(int light, int by) {
        return LightmapTextureManager.pack(MathHelper.clamp(LightmapTextureManager.getBlockLightCoordinates(light) + by, 0, 15), LightmapTextureManager.getSkyLightCoordinates(light));
    }

    private static void poster(MinecraftClient client, MatrixStack matrices, VertexConsumerProvider consumers, int i, long now) {
        Sheet s = POSTERS[i];
        int light = lightAt(client, s.y(), s.z());
        float tear = takedown == null ? -1f : takedown.tear(i, now);
        if (tear >= Takedown.GONE) {
            onScreen[i] = null;
            scrap(matrices, consumers, s, light);
            return;
        }
        float l = smooth(lift[i]);
        double t = now / 1000.0;
        matrices.push();
        onWall(matrices, s.y(), s.z(), PAPER + 0.002 * i + 0.035 * l);
        // A breath of air moves it; looked at, it lifts off the wall and sways from its pins.
        float sway = (float) (Math.sin(t * 1.3 + i * 1.7) * 0.4 + Math.sin(t * 2.9 + i) * 1.4 * l);
        float straight = takedown == null ? 0f : takedown.straightened(i);
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(MathHelper.lerp(straight, s.tilt(), -2.5f) + sway));
        float w = s.w(), h = s.h();
        if (tear > 0f) {
            // Off one pin, it swings down from the other; then it's pulled off that one too and comes away towards her.
            float[] pin = s.pins()[0];
            float px = (pin[0] - 0.5f) * w, py = (0.5f - pin[1]) * h;
            float swing = smooth(tear / Takedown.SWUNG);
            matrices.translate(px, py, 0);
            matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(-38f * swing * (pin[0] < 0.5f ? 1f : -1f)));
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(14f * swing));
            matrices.translate(-px, -py, 0);
            if (tear > Takedown.SWUNG) {
                float away = smooth((tear - Takedown.SWUNG) / (Takedown.GONE - Takedown.SWUNG));
                matrices.translate(0, -0.25f * away, 0.5f * away);
                matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-40f * away));
                matrices.scale(1f - 0.75f * away, 1f - 0.85f * away, 1f);
            }
        }
        // Looked at, it comes forward and catches more of the light, as if you'd leant in to read it; the others go back.
        matrices.scale(1f + 0.06f * l, 1f + 0.06f * l, 1f);
        int lit = brighter(light, Math.round(4 * l) - (hovered >= 0 && hovered != i && takedown == null ? 2 : 0));
        quad(consumers.getBuffer(RenderLayer.getEntityCutoutNoCull(s.texture())), matrices, -w / 2, -h / 2, w / 2, h / 2, 0, 0, 1, 1, lit, 255);
        onScreen[i] = tear > 0f ? null : project(matrices, -w / 2, -h / 2, w / 2, h / 2);
        for (float[] pin : s.pins()) {
            if (tear > 0f && pin != s.pins()[0]) continue;
            pin(consumers, matrices, s.pin(), (pin[0] - 0.5f) * w, (0.5f - pin[1]) * h, lit);
        }
        matrices.pop();
    }

    /** What's left on the pin once she's torn it down: a corner of it. */
    private static void scrap(MatrixStack matrices, VertexConsumerProvider consumers, Sheet s, int light) {
        float[] pin = s.pins()[0];
        float w = s.w(), h = s.h();
        float px = (pin[0] - 0.5f) * w, py = (0.5f - pin[1]) * h;
        matrices.push();
        onWall(matrices, s.y(), s.z(), PAPER);
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(s.tilt()));
        float u0 = Math.max(0f, pin[0] - 0.1f), u1 = Math.min(1f, pin[0] + 0.09f), v1 = pin[1] + 0.08f;
        VertexConsumer vc = consumers.getBuffer(RenderLayer.getEntityCutoutNoCull(s.texture()));
        Matrix4f m = matrices.peek().getPositionMatrix();
        Matrix3f n = matrices.peek().getNormalMatrix();
        // A ragged triangle of it, torn on the slant.
        float x0 = (u0 - 0.5f) * w, x1 = (u1 - 0.5f) * w, yTop = (0.5f - Math.max(0f, pin[1] - 0.06f)) * h, yLow = (0.5f - v1) * h;
        vertex(vc, m, n, x0, yLow, u0, v1, light, 255);
        vertex(vc, m, n, x1, yLow + 0.04f, u1, v1 - 0.04f, light, 255);
        vertex(vc, m, n, x1, yTop, u1, pin[1] - 0.06f, light, 255);
        vertex(vc, m, n, x0, yTop, u0, pin[1] - 0.06f, light, 255);
        pin(consumers, matrices, s.pin(), px, py, light);
        matrices.pop();
    }

    private static void note(MinecraftClient client, MatrixStack matrices, VertexConsumerProvider consumers, long now) {
        int light = lightAt(client, NOTE_Y, NOTE_Z);
        float l = smooth(lift[NOTE]);
        // Flipped over: it comes off the wall a moment and goes back on the other way round.
        float flip = flippedAt == 0L ? 1f : MathHelper.clamp((now - flippedAt) / 450f, 0f, 1f);
        float off = MathHelper.sin(flip * MathHelper.PI);
        matrices.push();
        onWall(matrices, NOTE_Y + 0.06 * off, NOTE_Z, PAPER + 0.012 + 0.03 * l + 0.08 * off);
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(NOTE_TILT + 14f * off + (float) Math.sin(now / 700.0) * 1.5f * l));
        // The bottom edge lifts away from the wall: the glue's only along the top.
        float s = NOTE_SIZE;
        Identifier texture = party ? noteFlipped ? ACCOMPLICE : TOGETHER : noteFlipped ? SURVIVE : FIND;
        VertexConsumer vc = consumers.getBuffer(RenderLayer.getEntityCutoutNoCull(texture));
        Matrix4f m = matrices.peek().getPositionMatrix();
        Matrix3f n = matrices.peek().getNormalMatrix();
        float curl = 0.03f + 0.05f * l;
        int lit = brighter(light, Math.round(4 * l) - (hovered >= 0 && hovered != NOTE && takedown == null ? 2 : 0));
        vertexZ(vc, m, n, -s / 2, -s / 2, curl, 0, 1, lit);
        vertexZ(vc, m, n, s / 2, -s / 2, curl, 1, 1, lit);
        vertexZ(vc, m, n, s / 2, s / 2, 0, 1, 0, lit);
        vertexZ(vc, m, n, -s / 2, s / 2, 0, 0, 0, lit);
        onScreen[NOTE] = takedown != null ? null : project(matrices, -s / 2, -s / 2, s / 2, s / 2);
        matrices.pop();
    }

    /** A string of fairy lights over the posters, sagging between the pins it's hung from. */
    private static final double[] LIGHT_PINS = {0.35, -0.85, -2.0, -3.15, -4.35};
    private static final double LIGHTS_Y = 102.5, SAG = 0.13;

    private static void lights(MatrixStack matrices, VertexConsumerProvider consumers, long now) {
        VertexConsumer wire = consumers.getBuffer(RenderLayer.getEntityCutoutNoCull(BALL));
        List<Vec3d> bulbs = new ArrayList<>();
        for (int k = 0; k + 1 < LIGHT_PINS.length; k++) {
            double a = LIGHT_PINS[k], b = LIGHT_PINS[k + 1];
            int steps = 10;
            for (int j = 0; j < steps; j++) {
                double t0 = j / (double) steps, t1 = (j + 1) / (double) steps;
                Vec3d p0 = new Vec3d(WALL_X + 0.03, LIGHTS_Y - SAG * 4 * t0 * (1 - t0), MathHelper.lerp(t0, a, b));
                Vec3d p1 = new Vec3d(WALL_X + 0.03, LIGHTS_Y - SAG * 4 * t1 * (1 - t1), MathHelper.lerp(t1, a, b));
                segment(wire, matrices, p0, p1, 0.008f);
                if (j % 3 == 1) bulbs.add(p0.lerp(p1, 0.5).add(0.01, -0.035, 0));
            }
        }
        VertexConsumer glow = consumers.getBuffer(RenderLayer.getEntityTranslucent(BULB));
        Vec3d cam = cameraAt;
        for (int i = 0; i < bulbs.size(); i++) {
            Vec3d p = bulbs.get(i);
            // Each one its own warmth, and now and then one of them goes dim for a moment.
            float flicker = (now / 120 + i * 7) % 53 == 0 ? 0.35f : 1f;
            float breathe = 0.82f + 0.18f * (float) Math.sin(now / 900.0 + i * 1.3);
            int r = 255, g = 170 + (i * 37) % 60, b = 110 + (i * 53) % 60;
            float size = 0.085f;
            matrices.push();
            matrices.translate(p.x - cam.x, p.y - cam.y, p.z - cam.z);
            matrices.multiply(MinecraftClient.getInstance().gameRenderer.getCamera().getRotation());
            Matrix4f m = matrices.peek().getPositionMatrix();
            Matrix3f n = matrices.peek().getNormalMatrix();
            int a = Math.round(255 * flicker * breathe);
            glow.vertex(m, -size, -size, 0).color(r, g, b, a).texture(0, 1).overlay(OverlayTexture.DEFAULT_UV).light(FULL_BRIGHT).normal(n, 0, 0, 1).next();
            glow.vertex(m, size, -size, 0).color(r, g, b, a).texture(1, 1).overlay(OverlayTexture.DEFAULT_UV).light(FULL_BRIGHT).normal(n, 0, 0, 1).next();
            glow.vertex(m, size, size, 0).color(r, g, b, a).texture(1, 0).overlay(OverlayTexture.DEFAULT_UV).light(FULL_BRIGHT).normal(n, 0, 0, 1).next();
            glow.vertex(m, -size, size, 0).color(r, g, b, a).texture(0, 0).overlay(OverlayTexture.DEFAULT_UV).light(FULL_BRIGHT).normal(n, 0, 0, 1).next();
            matrices.pop();
        }
    }

    private static void segment(VertexConsumer vc, MatrixStack matrices, Vec3d a, Vec3d b, float thick) {
        Matrix4f m = matrices.peek().getPositionMatrix();
        Matrix3f n = matrices.peek().getNormalMatrix();
        Vec3d c = cameraAt;
        int light = LightmapTextureManager.pack(4, 0);
        float[][] pts = {{(float) (a.x - c.x), (float) (a.y - c.y + thick), (float) (a.z - c.z)}, {(float) (b.x - c.x), (float) (b.y - c.y + thick), (float) (b.z - c.z)},
                {(float) (b.x - c.x), (float) (b.y - c.y - thick), (float) (b.z - c.z)}, {(float) (a.x - c.x), (float) (a.y - c.y - thick), (float) (a.z - c.z)}};
        for (float[] p : pts) vc.vertex(m, p[0], p[1], p[2]).color(40, 34, 30, 255).texture(0.5f, 0.5f).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(n, 1, 0, 0).next();
    }

    private static void pin(VertexConsumerProvider consumers, MatrixStack matrices, Identifier texture, float x, float y, int light) {
        VertexConsumer vc = consumers.getBuffer(RenderLayer.getEntityCutoutNoCull(texture));
        float s = 0.035f;
        matrices.push();
        matrices.translate(0, 0, 0.006);
        quad(vc, matrices, x - s, y - s, x + s, y + s, 0, 0, 1, 1, light, 255);
        matrices.pop();
    }

    private static void quad(VertexConsumer vc, MatrixStack matrices, float x0, float y0, float x1, float y1, float u0, float v0, float u1, float v1, int light, int alpha) {
        Matrix4f m = matrices.peek().getPositionMatrix();
        Matrix3f n = matrices.peek().getNormalMatrix();
        vertex(vc, m, n, x0, y0, u0, v1, light, alpha);
        vertex(vc, m, n, x1, y0, u1, v1, light, alpha);
        vertex(vc, m, n, x1, y1, u1, v0, light, alpha);
        vertex(vc, m, n, x0, y1, u0, v0, light, alpha);
    }

    private static void vertex(VertexConsumer vc, Matrix4f m, Matrix3f n, float x, float y, float u, float v, int light, int alpha) {
        vc.vertex(m, x, y, 0).color(255, 255, 255, alpha).texture(u, v).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(n, 0, 0, 1).next();
    }

    private static void vertexZ(VertexConsumer vc, Matrix4f m, Matrix3f n, float x, float y, float z, float u, float v, int light) {
        vc.vertex(m, x, y, z).color(255, 255, 255, 255).texture(u, v).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(n, 0, 0, 1).next();
    }

    /** The corners of a rectangle in the matrices' space, on the screen in GUI pixels; null if any of it's behind you. */
    private static float[] project(MatrixStack matrices, float x0, float y0, float x1, float y1) {
        MinecraftClient client = MinecraftClient.getInstance();
        Matrix4f m = matrices.peek().getPositionMatrix();
        float[][] corners = {{x0, y0}, {x1, y0}, {x1, y1}, {x0, y1}};
        float[] out = new float[8];
        int w = client.getWindow().getScaledWidth(), h = client.getWindow().getScaledHeight();
        for (int i = 0; i < 4; i++) {
            Vector4f v = new Vector4f(corners[i][0], corners[i][1], 0, 1);
            m.transform(v);
            projection.transform(v);
            if (v.w <= 0.01f) return null;
            out[i * 2] = (v.x / v.w + 1f) * 0.5f * w;
            out[i * 2 + 1] = (1f - v.y / v.w) * 0.5f * h;
        }
        return out;
    }

    // ------------------------------------------------------------------------------------------ the paper on the floor

    private static final class Ball {
        Vec3d at, speed;
        float spin, turn, size;
        boolean landed, inHand = true;
        final long seed;

        Ball(Vec3d at, long seed) {
            this.at = at;
            this.speed = Vec3d.ZERO;
            this.seed = seed;
            this.size = 0.16f + (seed % 3) * 0.015f;
        }
    }

    private static final List<Ball> balls = new ArrayList<>();
    private static final double FLOOR = 100.0;
    private static long lastBalls = 0L;

    private static void balls(MinecraftClient client, MatrixStack matrices, VertexConsumerProvider consumers, long now) {
        float dt = lastBalls == 0L ? 0f : Math.min(0.05f, (now - lastBalls) / 1000f);
        lastBalls = now;
        VertexConsumer vc = consumers.getBuffer(RenderLayer.getEntityCutoutNoCull(BALL));
        for (Ball b : balls) {
            if (!b.inHand && !b.landed) {
                b.speed = b.speed.add(0, -9.8 * dt, 0);
                b.at = b.at.add(b.speed.multiply(dt));
                b.spin += dt * 400f;
                if (b.at.y - b.size / 2 <= FLOOR) {
                    b.at = new Vec3d(b.at.x, FLOOR + b.size / 2, b.at.z);
                    if (b.speed.y < -1.2) {
                        // A little bounce, then it rolls a hand's width and stops.
                        b.speed = new Vec3d(b.speed.x * 0.5, -b.speed.y * 0.3, b.speed.z * 0.5);
                        play(client, LAND, b.at, 0.6f, 0.9f + (b.seed % 5) * 0.05f);
                    } else {
                        b.landed = true;
                    }
                }
            }
            int light = WorldRenderer.getLightmapCoordinates(client.world, BlockPos.ofFloored(b.at.x, Math.max(b.at.y, FLOOR + 0.1), b.at.z));
            matrices.push();
            matrices.translate(b.at.x - cameraAt.x, b.at.y - cameraAt.y, b.at.z - cameraAt.z);
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(b.seed * 47f + b.turn));
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(b.spin));
            // Two cubes through each other at an angle: lumpy enough to be paper and not a block.
            cube(vc, matrices, b.size, light);
            matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(40f));
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(30f));
            cube(vc, matrices, b.size * 0.86f, light);
            matrices.pop();
        }
    }

    private static void cube(VertexConsumer vc, MatrixStack matrices, float size, int light) {
        float s = size / 2;
        for (int face = 0; face < 6; face++) {
            matrices.push();
            switch (face) {
                case 1 -> matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(90));
                case 2 -> matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(180));
                case 3 -> matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(270));
                case 4 -> matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(90));
                case 5 -> matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-90));
                default -> {
                }
            }
            matrices.translate(0, 0, s);
            quad(vc, matrices, -s, -s, s, s, 0, 0, 1, 1, light, 255);
            matrices.pop();
        }
    }

    private static void play(MinecraftClient client, SoundEvent sound, Vec3d at, float volume, float pitch) {
        client.getSoundManager().play(new PositionedSoundInstance(sound, SoundCategory.MASTER, volume, pitch, SoundInstance.createRandom(), at.x, at.y, at.z));
    }

    // ------------------------------------------------------------------------------------------ her

    private static Takedown takedown = null;

    /** She's at the wall: walking, tearing, turning round. */
    public static boolean drivesHer() {
        return takedown != null && MenuScene.isActive();
    }

    public static boolean takingDown() {
        return takedown != null;
    }

    /** What she's saying right now, or null. */
    public static String says() {
        return takedown == null ? null : takedown.says;
    }

    /**
     * Impossible's been chosen, by you or (impatient) by her: she comes and takes the others down. Then {@code done}
     * starts the run.
     */
    public static void takeDown(boolean impatient, Runnable done) {
        if (takedown != null) return;
        lookWanted = true;
        hovered = -1;
        takedown = new Takedown(impatient ? "You're taking too long." : "Good. I knew you would.", done);
    }

    /** Skips to the end: the run starts now. */
    public static void hurry() {
        if (takedown != null) takedown.finish();
    }

    /** True once it's all done and the run's started, so another press can't start it twice. */
    public static boolean finished() {
        return takedown != null && takedown.finished;
    }

    public static Vec3d herAt() {
        return takedown.her;
    }

    public static float herYaw() {
        return takedown.yaw;
    }

    public static float herHead() {
        return takedown.head;
    }

    /** Sets her pose on the renderer for this frame. */
    public static void poseHer() {
        takedown.pose();
    }

    /**
     * What she does, beat by beat. She starts where she's always stood, behind you and to your right, and comes past
     * you to the wall; then for each of the others, right to left: up to it, tears it off its pins, screws it up, and
     * lets it drop. Back to the last one, straightens it, and turns round to you.
     */
    private static final class Takedown {
        static final float SWUNG = 0.35f, GONE = 0.6f;
        /**
         * Where she stands for each poster: beside it, on whichever side keeps her out of your way, so you see it come
         * down. Left of the ones on your left, and it's her right hand that goes up; right of the others, her left.
         */
        static final double STAND_X = -3.42, STAND_SIDE = 0.62, YOUR_MIDDLE = -1.95;
        /** Turned a little towards the poster beside her, rather than square to the wall. */
        static final float SQUARE = 90f, TOWARDS = 14f;
        static final long WALK_MS_PER_BLOCK = 420, REACH_MS = 420, TEAR_MS = 760, CRUMPLE_MS = 800, DROP_MS = 420, TURN_MS = 900, LAST_MS = 1700;
        static final String[] LINES = {"Not this one.", "Or this.", "You don't need this."};

        record Beat(String what, long ms, int poster, Vec3d from, Vec3d to, String says) {
        }

        final List<Beat> beats = new ArrayList<>();
        final Runnable done;
        final long started = System.currentTimeMillis();
        long beatStarted = started;
        int beat = 0;
        Vec3d her;
        float yaw, head, follow;
        String says = null;
        boolean finished = false, fired = false;
        Ball holding = null;
        /** How far each poster's come off: -1 still up, then the tear's 0..GONE, GONE once it's gone. */
        final float[] torn = {-1f, -1f, -1f, -1f};

        Takedown(String first, Runnable done) {
            this.done = done;
            Vec3d start = new Vec3d(com.kokuhaku.world.MenuRoom.GIRL_X, com.kokuhaku.world.MenuRoom.GIRL_Y, com.kokuhaku.world.MenuRoom.GIRL_Z);
            her = start;
            yaw = 0f;
            // Round you, not through you: in from your right, along the foot of the bed.
            Vec3d past = new Vec3d(0.7, 100, -4.2), along = new Vec3d(-2.3, 100, -3.9);
            walk(start, past, first);
            walk(past, along, first);
            Vec3d at = along;
            for (int k = 0; k < 3; k++) {
                int p = 2 - k;
                Vec3d stand = standFor(p);
                walk(at, stand, LINES[k]);
                beats.add(new Beat("reach", REACH_MS, p, stand, stand, LINES[k]));
                beats.add(new Beat("tear", TEAR_MS, p, stand, stand, LINES[k]));
                beats.add(new Beat("crumple", CRUMPLE_MS, p, stand, stand, LINES[k]));
                beats.add(new Beat("drop", DROP_MS, p, stand, stand, LINES[k]));
                at = stand;
            }
            // The one she's keeping she does stand in front of: it's hers.
            Vec3d last = new Vec3d(STAND_X, 100, POSTERS[3].z() + STAND_SIDE);
            walk(at, last, "There.");
            beats.add(new Beat("straighten", 900, 3, last, last, "There's only one way to play."));
            // Then a step out into the room towards you, so it's there over her shoulder.
            Vec3d toYou = new Vec3d(-2.45, 100, -1.85);
            beats.add(new Beat("turn", TURN_MS, 3, last, toYou, "There's only one way to play."));
            beats.add(new Beat("last", LAST_MS, 3, toYou, toYou, "Let me help."));
        }

        static boolean leftHand(int p) {
            return p >= 0 && p < 3 && POSTERS[p].z() < YOUR_MIDDLE;
        }

        static Vec3d standFor(int p) {
            return new Vec3d(STAND_X, 100, POSTERS[p].z() + (leftHand(p) ? -STAND_SIDE : STAND_SIDE));
        }

        /** Which way she faces at the wall, by this poster. */
        static float atWall(int p) {
            return SQUARE + (leftHand(p) ? -TOWARDS : TOWARDS);
        }

        /** The poster this beat (or the next one that has one) is about. */
        int posterNow() {
            for (int k = beat; k < beats.size(); k++) if (beats.get(k).poster() >= 0) return beats.get(k).poster();
            return 3;
        }

        void walk(Vec3d from, Vec3d to, String line) {
            long ms = Math.max(350, Math.round(from.distanceTo(to) * WALK_MS_PER_BLOCK));
            beats.add(new Beat("walk", ms, -1, from, to, line));
        }

        float tear(int i, long now) {
            return torn[i];
        }

        /** How far she's put the last one straight, 0..1. */
        float straightened(int i) {
            if (i != 3) return 0f;
            for (int k = 0; k < beats.size(); k++) {
                if (!beats.get(k).what().equals("straighten")) continue;
                if (beat < k) return 0f;
                if (beat > k) return 1f;
                return smooth(((System.currentTimeMillis() - beatStarted) / (float) beats.get(k).ms() - 0.45f) / 0.35f);
            }
            return 0f;
        }

        void finish() {
            if (fired) return;
            fired = true;
            finished = true;
            for (int i = 0; i < 3; i++) torn[i] = GONE;
            if (holding != null) holding.inHand = false;
            done.run();
        }

        void step(MinecraftClient client, long now) {
            if (finished) return;
            while (beat < beats.size() && now - beatStarted >= beats.get(beat).ms()) {
                end(client, beats.get(beat));
                beatStarted += beats.get(beat).ms();
                beat++;
            }
            if (beat >= beats.size()) {
                finish();
                return;
            }
            Beat b = beats.get(beat);
            float t = MathHelper.clamp((now - beatStarted) / (float) b.ms(), 0f, 1f);
            says = b.says();
            follow = Math.min(1f, follow + 0.02f);
            switch (b.what()) {
                case "walk", "turn" -> {
                    float e = b.what().equals("walk") ? t * t * (3 - 2 * t) * 0.15f + t * 0.85f : smooth(t);
                    her = b.from().lerp(b.to(), e);
                    Vec3d way = b.to().subtract(b.from());
                    float want = b.what().equals("turn") ? yawTo(her, cameraAt) : way.horizontalLengthSquared() > 1e-4 ? (float) (MathHelper.atan2(-way.x, way.z) * MathHelper.DEGREES_PER_RADIAN) : 90f;
                    // Into the walk she turns quickly; at the end of it she's facing the wall.
                    if (b.what().equals("walk") && t > 0.8f) want = MathHelper.lerpAngleDegrees((t - 0.8f) / 0.2f, want, atWall(posterNow()));
                    yaw = approach(yaw, want, 0.25f);
                    head = 0f;
                }
                case "reach", "straighten" -> {
                    her = b.to();
                    yaw = approach(yaw, atWall(b.poster()), 0.2f);
                }
                case "tear" -> {
                    her = b.to();
                    torn[b.poster()] = SWUNG * smooth(t / 0.45f) + (GONE - SWUNG) * smooth((t - 0.5f) / 0.5f);
                }
                case "crumple" -> {
                    her = b.to();
                    torn[b.poster()] = GONE;
                    if (holding == null) {
                        holding = new Ball(hand(0.95), b.poster() * 31L + 7);
                        holding.size = 0.05f;
                        balls.add(holding);
                    }
                    holding.at = hand(0.95 + 0.04 * Math.sin(t * 30));
                    holding.size = 0.05f + 0.12f * smooth(t / 0.7f);
                    holding.turn = t * 220f;
                    // Half round towards you while she does it, looking at you over what she's doing.
                    yaw = approach(yaw, MathHelper.lerpAngleDegrees(0.55f, atWall(b.poster()), yawTo(her, cameraAt)), 0.08f);
                }
                case "drop" -> {
                    her = b.to();
                    yaw = approach(yaw, atWall(b.poster()), 0.1f);
                }
                case "last" -> {
                    her = b.to();
                    yaw = approach(yaw, yawTo(her, cameraAt), 0.2f);
                }
                default -> {
                }
            }
            if (b.what().equals("tear") && !b.equals(lastSounded)) {
                lastSounded = b;
                play(client, TEAR, new Vec3d(WALL_X, POSTERS[b.poster()].y(), POSTERS[b.poster()].z()), 0.9f, 0.95f + b.poster() * 0.05f);
            }
            if (b.what().equals("crumple") && !b.equals(lastSounded)) {
                lastSounded = b;
                play(client, CRUMPLE, hand(1.0), 0.9f, 1f);
            }
        }

        Beat lastSounded = null;

        /** Her hands, held in front of her at this height off the floor. */
        Vec3d hand(double up) {
            double r = Math.toRadians(yaw);
            return her.add(-Math.sin(r) * 0.42, up, Math.cos(r) * 0.42);
        }

        void end(MinecraftClient client, Beat b) {
            if (b.what().equals("tear")) torn[b.poster()] = GONE;
            if (b.what().equals("crumple") && holding != null) {
                // Let go of, not thrown: it drops off her fingers, out a little towards the room.
                holding.inHand = false;
                double r = Math.toRadians(yaw);
                holding.speed = new Vec3d(-Math.sin(r) * 0.3 + 0.35, 0.5, Math.cos(r) * 0.3);
                holding = null;
            }
        }

        static float yawTo(Vec3d from, Vec3d to) {
            Vec3d d = to.subtract(from);
            return (float) (MathHelper.atan2(-d.x, d.z) * MathHelper.DEGREES_PER_RADIAN);
        }

        static float approach(float from, float to, float k) {
            return from + MathHelper.wrapDegrees(to - from) * k;
        }

        void pose() {
            if (finished || beat >= beats.size()) {
                StudentRenderer.pose = StudentRenderer.Pose.REACHING;
                return;
            }
            Beat b = beats.get(beat);
            float t = MathHelper.clamp((System.currentTimeMillis() - beatStarted) / (float) b.ms(), 0f, 1f);
            StudentRenderer.leftHand = leftHand(b.poster());
            StudentRenderer.lookDown = 0f;
            StudentRenderer.lookAside = 0f;
            switch (b.what()) {
                case "walk", "turn" -> {
                    StudentRenderer.pose = StudentRenderer.Pose.WALKING;
                    StudentRenderer.lookDown = -0.1f;
                }
                case "reach", "straighten" -> {
                    StudentRenderer.pose = StudentRenderer.Pose.TEARING;
                    StudentRenderer.handDown = b.what().equals("straighten") ? (t < 0.6f ? -2.2f : -0.4f) : -2.55f;
                    StudentRenderer.lookDown = -0.32f;
                }
                case "tear" -> {
                    StudentRenderer.pose = StudentRenderer.Pose.TEARING;
                    // A grip, and then one pull down and back.
                    StudentRenderer.handDown = t < 0.45f ? -2.6f : -0.7f;
                    StudentRenderer.lookDown = t < 0.45f ? -0.3f : 0.15f;
                }
                case "crumple" -> {
                    StudentRenderer.pose = StudentRenderer.Pose.CRUMPLING;
                    StudentRenderer.lookDown = 0.45f;
                }
                case "drop" -> {
                    StudentRenderer.pose = StudentRenderer.Pose.TEARING;
                    StudentRenderer.handDown = -0.35f;
                    StudentRenderer.lookDown = 0.5f;
                }
                case "last" -> StudentRenderer.pose = t < 0.35f ? StudentRenderer.Pose.HANDS_CLASPED : StudentRenderer.Pose.REACHING;
                default -> StudentRenderer.pose = StudentRenderer.Pose.NONE;
            }
        }
    }
}
