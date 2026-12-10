package com.kokuhaku.client;

import com.kokuhaku.entity.StudentEntity;
import com.kokuhaku.game.PathWalker;
import com.kokuhaku.game.SkiCrew;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.SnowBlock;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.WorldRenderer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The classmates going down the mountain with you, or up it on the chairs, drawn exactly where the scene's clock
 * has them so they keep pace with your eyes: their skis on the snow, leaning into their turns, the snow coming off
 * their edges, and the chairs they're sat on. The server moves the people themselves the same way (SkiCrew); this
 * only puts them where they are this frame, not where the last tick left them.
 */
public final class SkiParty {
    /** Your seat on the chair: a little left of the rope, so whoever's beside you is on the middle of it. */
    public static final double MY_SEAT = -1.01;
    /** The chair hangs this far under the rope: the grip, the seat and the footrest. */
    private static final double SEAT_UNDER_ROPE = 2.2, RIDER_EYE_OVER_SEAT = 1.05;
    private static final double CHAIR_WIDE = 2.7;

    private static List<SkiCrew.Member> crew = List.of();
    private static final Map<Integer, SkiCrew.Member> byId = new HashMap<>();
    private static boolean skiing;
    private static int fallenSeen = -1;

    private SkiParty() {
    }

    /** A glide starts: "ski" or "lift", and who's with you. */
    static void start(String kind, String spec) {
        crew = SkiCrew.decode(spec);
        byId.clear();
        for (SkiCrew.Member m : crew) byId.put(m.id(), m);
        skiing = Cutscene.SKI.equals(kind);
        fallenSeen = -1;
    }

    /** The snow thrown up: never closer to your eyes than this, and drawn full size only from this far off. */
    private static final double SPRAY_NEAREST = 1.6, SPRAY_FULL_FROM = 9;
    /** The biggest a flake of it is drawn, and the smallest, next to you, as a share of the game's own snowflake. */
    private static final float SPRAY_BIGGEST = 0.7f, SPRAY_SMALLEST = 0.3f;

    /**
     * A grain of snow off a ski edge. The game's snowflake is drawn as big as a hailstone, which right by your eyes
     * comes out as lumps: this one is finer, finer still the nearer it is, and none at all right in front of you.
     */
    static void spray(MinecraftClient client, double x, double y, double z, double vx, double vy, double vz) {
        if (client.world == null) return;
        Vec3d eye = client.gameRenderer.getCamera().getPos();
        double away = Math.sqrt(eye.squaredDistanceTo(x, y, z));
        if (away < SPRAY_NEAREST) return;
        net.minecraft.client.particle.Particle flake = client.particleManager.addParticle(ParticleTypes.SNOWFLAKE, x, y, z, vx, vy, vz);
        if (flake != null) flake.scale(MathHelper.lerp((float) MathHelper.clamp((away - SPRAY_NEAREST) / (SPRAY_FULL_FROM - SPRAY_NEAREST), 0, 1), SPRAY_SMALLEST, SPRAY_BIGGEST));
    }

    static void stop() {
        crew = List.of();
        byId.clear();
    }

    /** On the chairlift with other people: your eyes are on your seat, not on the rope. */
    static boolean riding() {
        return !skiing && !crew.isEmpty() && Cutscene.gliding();
    }

    static boolean on() {
        return !crew.isEmpty() && Cutscene.gliding();
    }

    private static double where(double scene) {
        return skiing ? PathWalker.glide(scene) : scene;
    }

    /** What the renderer needs to draw one of them: where their feet are, which way they face, and how. */
    public record Pose(Vec3d feet, float yaw, float lean, float down, boolean rider, boolean beside) {
    }

    public static Pose pose(StudentEntity e) {
        if (crew.isEmpty()) return null;
        SkiCrew.Member m = byId.get(e.getId());
        PathWalker line = Cutscene.glideWalker();
        if (m == null || line == null || !Cutscene.gliding()) return null;
        double scene = Cutscene.progress();
        Vec3d flat = SkiCrew.flat(m, line, scene, SkiParty::where);
        float yaw = SkiCrew.yaw(m, line, scene, SkiParty::where);
        if (m.kind() == SkiCrew.RIDER) {
            // Sat on the chair under the rope: the seat's that far down, and they're on it.
            Vec3d feet = new Vec3d(flat.x, flat.y - SEAT_UNDER_ROPE + 0.05, flat.z);
            return new Pose(feet, yaw, 0f, 0f, true, Math.abs(m.ahead0()) < 1);
        }
        double snow = snowTop(e.getWorld(), flat.x, flat.z, flat.y);
        return new Pose(new Vec3d(flat.x, snow, flat.z), yaw, SkiCrew.lean(m, line, scene, SkiParty::where), (float) SkiCrew.down(m, scene), false, false);
    }

    /** The top of the snow here, to the eighth of a block, looking down from about where the line runs. */
    static double snowTop(net.minecraft.world.World world, double x, double z, double near) {
        int bx = MathHelper.floor(x), bz = MathHelper.floor(z);
        int top = (int) Math.floor(near) + 3;
        for (int y = top; y > top - 12; y--) {
            BlockState s = world.getBlockState(new BlockPos(bx, y, bz));
            if (s.isAir()) continue;
            if (s.isOf(Blocks.SNOW)) return y + s.get(SnowBlock.LAYERS) / 8.0;
            if (s.isIn(net.minecraft.registry.tag.BlockTags.LEAVES) || s.isOf(Blocks.SPRUCE_LOG)) continue;
            return y + 1;
        }
        return near - 1.5;
    }

    /** Somebody's talking: where they are, so heads can go round to them. */
    static Vec3d speakerAt() {
        MinecraftClient client = MinecraftClient.getInstance();
        if (Cutscene.speaker < 0 || client.world == null || System.currentTimeMillis() > Cutscene.speakerUntil) return null;
        Entity them = client.world.getEntityById(Cutscene.speaker);
        if (them instanceof StudentEntity s) {
            Pose p = pose(s);
            if (p != null) return p.feet.add(0, p.rider ? 0.9 : 1.3, 0);
        }
        return them == null ? null : them.getEyePos();
    }

    /** Where the camera is, near enough: for a head turned to you. */
    static Vec3d you() {
        return MinecraftClient.getInstance().gameRenderer.getCamera().getPos();
    }

    // ------------------------------------------------------------------ each tick: the snow off their skis

    public static void tick(MinecraftClient client) {
        if (!on() || !skiing || client.world == null || client.isPaused()) return;
        PathWalker line = Cutscene.glideWalker();
        if (line == null) return;
        ClientWorld world = client.world;
        double scene = Cutscene.progress();
        for (SkiCrew.Member m : crew) {
            if (m.kind() != SkiCrew.SKIER) continue;
            Entity e = world.getEntityById(m.id());
            if (!(e instanceof StudentEntity s)) continue;
            Pose p = pose(s);
            if (p == null || p.feet.squaredDistanceTo(you()) > 60 * 60) continue;
            double rad = Math.toRadians(p.yaw);
            Vec3d heading = new Vec3d(-Math.sin(rad), 0, Math.cos(rad)), right = new Vec3d(-heading.z, 0, heading.x);
            if (SkiCrew.fallen(m, scene)) {
                // Over in the snow: a burst of it, once, and then nothing.
                if (fallenSeen != m.id()) {
                    fallenSeen = m.id();
                    for (int i = 0; i < 40; i++) {
                        double vx = (world.random.nextDouble() - 0.5) * 0.4, vy = world.random.nextDouble() * 0.3, vz = (world.random.nextDouble() - 0.5) * 0.4;
                        spray(client, p.feet.x, p.feet.y + 0.3, p.feet.z, vx + heading.x * 0.2, vy, vz + heading.z * 0.2);
                    }
                    world.playSound(p.feet.x, p.feet.y, p.feet.z, net.minecraft.sound.SoundEvents.BLOCK_POWDER_SNOW_FALL, net.minecraft.sound.SoundCategory.NEUTRAL, 1f, 0.8f, false);
                }
                continue;
            }
            float hard = Math.min(1f, Math.abs(p.lean) / 18f);
            // Off the outside of the turn, the way they're not leaning; a little all the time off the tails.
            Vec3d out = right.multiply(p.lean > 0 ? -1 : 1);
            int count = 1 + (int) (hard * 4);
            for (int i = 0; i < count; i++) {
                Vec3d from = p.feet.add(out.multiply(0.3)).add(heading.multiply(-0.3 + (world.random.nextDouble() - 0.5) * 0.8));
                Vec3d v = out.multiply(0.08 + hard * 0.22).add(heading.multiply(-0.05)).add(0, 0.05 + world.random.nextDouble() * 0.1, 0);
                spray(client, from.x, from.y + 0.1, from.z, v.x, v.y, v.z);
            }
        }
    }

    // ------------------------------------------------------------------ the chairs they're sat on, and yours

    /** Every chair with somebody on it, yours too, drawn hanging under the rope. */
    public static void renderChairs(WorldRenderContext context) {
        if (!riding()) return;
        VertexConsumerProvider consumers = context.consumers();
        PathWalker line = Cutscene.glideWalker();
        MinecraftClient client = MinecraftClient.getInstance();
        if (consumers == null || line == null || client.world == null) return;
        double scene = Cutscene.progress();
        List<Double> chairs = new ArrayList<>();
        chairs.add(0.0);
        for (SkiCrew.Member m : crew) {
            if (m.kind() != SkiCrew.RIDER) continue;
            double a = m.ahead0();
            if (chairs.stream().noneMatch(c -> Math.abs(c - a) < 2)) chairs.add(a);
        }
        MatrixStack matrices = context.matrixStack();
        Vec3d camera = context.camera().getPos();
        for (double ahead : chairs) {
            double q = MathHelper.clamp(scene + ahead / Math.max(1, line.length()), 0, 1);
            Vec3d grip = line.at(q), heading = line.heading(q);
            BlockPos lightAt = BlockPos.ofFloored(grip.x, grip.y - 2, grip.z);
            int light = WorldRenderer.getLightmapCoordinates(client.world, lightAt);
            matrices.push();
            matrices.translate(grip.x - camera.x, grip.y - camera.y, grip.z - camera.z);
            matrices.multiply(RotationAxis.POSITIVE_Y.rotation((float) Math.atan2(heading.x, heading.z)));
            // A little swing in the wind, the same for every chair.
            matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees((float) Math.sin(System.currentTimeMillis() / 1100.0 + ahead) * 1.5f));
            chair(matrices, consumers, light);
            matrices.pop();
        }
        if (consumers instanceof VertexConsumerProvider.Immediate immediate) immediate.draw();
    }

    /** A chair for four, in the chair's own frame: z forward, the grip at the origin. */
    private static void chair(MatrixStack matrices, VertexConsumerProvider consumers, int light) {
        float w = (float) CHAIR_WIDE;
        piece(matrices, consumers, light, Blocks.LIGHT_GRAY_CONCRETE.getDefaultState(), 0, -0.15, 0, 0.22, 0.3, 0.5);
        piece(matrices, consumers, light, Blocks.GRAY_CONCRETE.getDefaultState(), 0, -1.0, -0.35, 0.09, 1.7, 0.09);
        piece(matrices, consumers, light, Blocks.GRAY_CONCRETE.getDefaultState(), 0, -1.85, -0.35, w, 0.08, 0.08);
        piece(matrices, consumers, light, Blocks.RED_CONCRETE.getDefaultState(), 0, -1.9, -0.36, w, 0.7, 0.1);
        piece(matrices, consumers, light, Blocks.RED_CONCRETE.getDefaultState(), 0, -SEAT_UNDER_ROPE - 0.05, 0.0, w, 0.12, 0.62);
        piece(matrices, consumers, light, Blocks.GRAY_CONCRETE.getDefaultState(), 0, -1.55, 0.62, w, 0.05, 0.05);
        piece(matrices, consumers, light, Blocks.GRAY_CONCRETE.getDefaultState(), 0, -2.75, 0.75, w - 0.2, 0.05, 0.3);
        for (int s : new int[]{-1, 1}) {
            piece(matrices, consumers, light, Blocks.GRAY_CONCRETE.getDefaultState(), s * w / 2, -1.75, 0.15, 0.05, 0.05, 0.75);
            piece(matrices, consumers, light, Blocks.GRAY_CONCRETE.getDefaultState(), s * w / 2, -2.1, 0.62, 0.05, 1.1, 0.05);
            piece(matrices, consumers, light, Blocks.GRAY_CONCRETE.getDefaultState(), s * 0.6, -1.0, 0.6, 0.05, 1.1, 0.05);
        }
    }

    /** A box of a block, centred where it's put. */
    static void piece(MatrixStack matrices, VertexConsumerProvider consumers, int light, BlockState block, double x, double y, double z, double sx, double sy, double sz) {
        matrices.push();
        matrices.translate(x - sx / 2, y - sy / 2, z - sz / 2);
        matrices.scale((float) sx, (float) sy, (float) sz);
        MinecraftClient.getInstance().getBlockRenderManager().renderBlockAsEntity(block, matrices, consumers, light, OverlayTexture.DEFAULT_UV);
        matrices.pop();
    }

    /** Your own eyes on the chair: in your seat, beside them, rather than on the rope. */
    static Vec3d seat(Vec3d rope, Vec3d heading) {
        Vec3d right = new Vec3d(-heading.z, 0, heading.x);
        Vec3d forward = new Vec3d(heading.x, 0, heading.z).normalize();
        // Leant forward on the bar, so whoever's beside you is at your shoulder rather than in front of your face.
        return rope.add(right.multiply(MY_SEAT)).add(forward.multiply(0.3)).add(0, -SEAT_UNDER_ROPE + RIDER_EYE_OVER_SEAT, 0);
    }
}
