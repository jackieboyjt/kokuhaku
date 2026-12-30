package com.kokuhaku.client;

import com.kokuhaku.KokuhakuClient;
import com.kokuhaku.entity.StudentEntity;
import com.kokuhaku.game.Roster;
import com.kokuhaku.game.Schedule;
import com.kokuhaku.game.Traits;
import com.kokuhaku.item.ModItems;
import com.kokuhaku.screen.JumpscareScreen;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.client.render.entity.EntityRendererFactory;
import com.kokuhaku.world.MenuRoom;
import net.minecraft.client.render.entity.model.EntityModelLayers;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.client.render.item.HeldItemRenderer;
import net.minecraft.client.render.model.json.ModelTransformationMode;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Arm;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;

import org.joml.Matrix3f;
import org.joml.Matrix4f;

import java.util.Random;

/** Draws students with the player model. The menu girl also gets the glitch-spin. */
public class StudentRenderer extends EntityRenderer<StudentEntity> {
    private final PlayerEntityModel<StudentEntity> model;
    private final Random random = new Random();
    private static final double FACE_DISTANCE = 0.62;
    private static final float SHADOW = 0.5f;
    /** How far through a throw the bat leaves her hand. */
    public static final float RELEASE = 0.5f;
    private static final float BAT_HANGS = 55f, WALK_BOB = 0.04f;
    /** Dragged: the line of your body off the carpet, and how far back along you your shoulders are, which stay down. */
    private static final float DRAGGED_HIGH = 0.14f, DRAGGED_PIVOT = 22f * 0.9375f / 16f;
    /** Her sprint, running away: strides a tick (radians), and how high each one carries her, in blocks. */
    private static final float SPRINT_RATE = 0.85f, SPRINT_LIFT = 0.11f;
    /** Hips on the seat, which puts their eyes level with yours when you're sat down too. */
    private static final double SEATED_LOW = 0.62, LABEL_AT = 2.05;
    private static final float LABEL_SIZE = 0.72f;
    private static final double TOO_CLOSE_FOR_A_NAME = 4;
    /** From your middle to the floor under the chair's left edge. */
    private static final float FALL_PIVOT_X = -0.5f, FALL_PIVOT_Y = -0.25f;
    private static final Identifier HEART = new Identifier(KokuhakuClient.MOD_ID, "textures/entity/heart.png");
    /** Lying down: the height of her hips she lies back about, how far up off the mattress her back is, when the covers start coming up, and how dark the wet makes her. */
    private static final float LIE_PIVOT = 0.7f, LIE_LIFT = 0.04f, COVERS_FROM = 0.55f, WET_DARK = 0.17f;
    /** The quilt over her, in the model's pixels: how wide, how high over her front, how far down her sides, her chest and her feet. */
    private static final float QUILT_HALF = 7f, QUILT_FRONT = -2.9f, QUILT_BACK = 1.4f, QUILT_CHEST = 2.5f, QUILT_FEET = 25f;
    private static final Identifier QUILT = new Identifier(KokuhakuClient.MOD_ID, "textures/block/futon.png");
    private final HeldItemRenderer heldItems;
    private final GlassesModel glasses = new GlassesModel();
    /** A strip of white gauze wound round her left hand, just over the sleeve. */
    private static final Identifier GAUZE = new Identifier("minecraft", "textures/block/white_wool.png");
    private final net.minecraft.client.model.ModelPart bandage = bandageModel();

    private static net.minecraft.client.model.ModelPart bandageModel() {
        net.minecraft.client.model.ModelData data = new net.minecraft.client.model.ModelData();
        // The slim arm is three wide and four deep, its hand at the bottom, ten down from the shoulder: two turns round the wrist and one over the knuckles.
        data.getRoot().addChild("wrap", net.minecraft.client.model.ModelPartBuilder.create().uv(0, 0)
                .cuboid(-1.4f, 6.9f, -2.4f, 3.8f, 1.6f, 4.8f)
                .uv(4, 4).cuboid(-1.35f, 8.9f, -2.35f, 3.7f, 1.0f, 4.7f), net.minecraft.client.model.ModelTransform.NONE);
        return net.minecraft.client.model.TexturedModelData.of(data, 16, 16).createModel();
    }

    /** Once you've gone over you're nowhere near your own hitbox, and you still need to be drawn. */
    @Override
    public boolean shouldRender(StudentEntity entity, net.minecraft.client.render.Frustum frustum, double x, double y, double z) {
        return JumpscareScreen.youFall > 0f && entity.getPeek() == StudentEntity.TIED || SkiParty.pose(entity) != null
                || MenuScene.isMenuGirl(entity) && PosterWall.drivesHer() || super.shouldRender(entity, frustum, x, y, z);
    }

    public StudentRenderer(EntityRendererFactory.Context ctx) {
        super(ctx);
        this.heldItems = ctx.getHeldItemRenderer();
        this.model = new PlayerEntityModel<>(ctx.getPart(EntityModelLayers.PLAYER_SLIM), true);
        this.shadowRadius = SHADOW;
    }

    @Override
    public Identifier getTexture(StudentEntity entity) {
        int skin = skinOf(entity);
        return Yukata.dress(skin, StudentSkins.texture(skin));
    }

    private int skinOf(StudentEntity entity) {
        if (MenuScene.isMenuGirl(entity)) return MenuScene.cycle().girl();
        // In a party you never get a proper look at her, so nobody caught has anything to tell.
        // Only the bat counts: a teacher's chalk doesn't make her anyone.
        if (ClientRun.party > 1 && (com.kokuhaku.world.MenuRoom.holds(entity) || entity.getMainHandStack().isOf(ModItems.BAT))) {
            return (int) (System.currentTimeMillis() / 90 % StudentSkins.GIRL_COUNT);
        }
        return entity.getSkin();
    }

    /** The girls as the mystery has them; a few of the boys and the townsfolk for the look of it. */
    private static boolean wearsGlasses(int skin) {
        if (skin >= Roster.TOTAL) return (skin - Roster.TOTAL) % 5 == 0;
        Roster.Student student = Roster.get(skin);
        return student.female() ? student.glasses() == Traits.Glasses.YES : skin % 5 == 2;
    }

    /** Hearts over her head, if she's going to let you go. */
    private void renderHearts(StudentEntity entity, MatrixStack matrices, VertexConsumerProvider consumers, float age) {
        VertexConsumer vc = consumers.getBuffer(RenderLayer.getEntityTranslucent(HEART));
        for (int i = -1; i <= 1; i++) {
            float bob = MathHelper.sin(age * 0.12f + i * 1.7f) * 0.08f;
            matrices.push();
            matrices.translate(i * 0.42, 2.25 + bob + (i == 0 ? 0.14 : 0), 0);
            matrices.multiply(dispatcher.getRotation());
            float size = i == 0 ? 0.22f : 0.17f;
            Matrix4f m = matrices.peek().getPositionMatrix();
            Matrix3f n = matrices.peek().getNormalMatrix();
            corner(vc, m, n, -size, -size, 1, 1);
            corner(vc, m, n, size, -size, 0, 1);
            corner(vc, m, n, size, size, 0, 0);
            corner(vc, m, n, -size, size, 1, 0);
            matrices.pop();
        }
    }

    private void corner(VertexConsumer vc, Matrix4f m, Matrix3f n, float x, float y, float u, float v) {
        vc.vertex(m, x, y, 0).color(255, 255, 255, 255).texture(u, v).overlay(OverlayTexture.DEFAULT_UV)
                .light(LightmapTextureManager.MAX_LIGHT_COORDINATE).normal(n, 0, 1, 0).next();
    }

    private static final net.minecraft.block.Block[] UMBRELLAS = {net.minecraft.block.Blocks.BLACK_CONCRETE, net.minecraft.block.Blocks.BLUE_CONCRETE, net.minecraft.block.Blocks.WHITE_CONCRETE, net.minecraft.block.Blocks.RED_CONCRETE, net.minecraft.block.Blocks.PINK_CONCRETE, net.minecraft.block.Blocks.GRAY_CONCRETE};

    private void box(net.minecraft.block.Block block, MatrixStack matrices, VertexConsumerProvider consumers, int light, float y, float sizeX, float sizeY) {
        matrices.push();
        matrices.translate(-sizeX / 2f, y, -sizeX / 2f);
        matrices.scale(sizeX, sizeY, sizeX);
        MinecraftClient.getInstance().getBlockRenderManager().renderBlockAsEntity(block.getDefaultState(), matrices, consumers, light, OverlayTexture.DEFAULT_UV);
        matrices.pop();
    }

    /** Held up on the right, canopy in three steps, in whatever colour they own. */
    /** Opening as it comes up: the canopy spreads from a furled point once the shaft is overhead. */
    private void umbrella(StudentEntity entity, MatrixStack matrices, VertexConsumerProvider consumers, int light, float up) {
        net.minecraft.block.Block colour = entity.getPeek() == StudentEntity.SILHOUETTE ? UMBRELLAS[0] : UMBRELLAS[Math.floorMod(entity.getId(), UMBRELLAS.length)];
        float lift = smooth(up / 0.6f), open = smooth((up - 0.35f) / 0.65f);
        float drop = (1f - lift) * 0.9f, spread = 0.18f + 0.82f * open, furl = 1f - open;
        matrices.push();
        matrices.translate(0.3, -drop, -0.32);
        box(net.minecraft.block.Blocks.BLACK_CONCRETE, matrices, consumers, light, 1.15f, 0.05f, 1.15f);
        // Furled, the cloth hangs down round the shaft; open, it's three flat tiers.
        box(colour, matrices, consumers, light, 2.2f - 0.5f * furl, 1.5f * spread, 0.07f + 0.5f * furl);
        box(colour, matrices, consumers, light, 2.27f, 1.0f * spread, 0.07f);
        box(colour, matrices, consumers, light, 2.34f, 0.45f * Math.max(spread, 0.5f), 0.06f);
        matrices.pop();
    }

    /** Just over their actual head, sat down or not, and not filling the screen from across a table. */
    @Override
    protected void renderLabelIfPresent(StudentEntity entity, net.minecraft.text.Text text, MatrixStack matrices, VertexConsumerProvider consumers, int light) {
        float seated = !com.kokuhaku.world.MenuRoom.holds(entity) && entity.getPeek() == 0 ? Mannerisms.sat(entity) : 0f;
        matrices.push();
        matrices.translate(0, LABEL_AT - SEATED_LOW * seated - entity.getNameLabelHeight() * LABEL_SIZE, 0);
        matrices.scale(LABEL_SIZE, LABEL_SIZE, LABEL_SIZE);
        super.renderLabelIfPresent(entity, text, matrices, consumers, light);
        matrices.pop();
    }

    /** Names only show when you're looking right at someone. */
    @Override
    protected boolean hasLabel(StudentEntity entity) {
        return entity.hasCustomName() && entity == dispatcher.targetedEntity && !MenuScene.isMenuGirl(entity) && !Cutscene.active() && dispatcher.getSquaredDistanceToCamera(entity) > TOO_CLOSE_FOR_A_NAME;
    }

    /** What she's doing on the difficulty screen, and at the wall of posters behind it. */
    public enum Pose { NONE, HANDS_CLASPED, HOLDING_HER_FACE, REACHING, BAT, BAT_WALKING, WALKING, THROWING, BENDING, TEARING, CRUMPLING }

    public static Pose pose = Pose.NONE;
    /** Which way she's meant to be turned, how far through a swing of the bat (or -1), how far she's bending, and where her hand's going. */
    public static float turned = 0f, batSwing = -1f, bend = 0f, handDown = 0f;
    /** Where she's looking, as a nod of the head and a turn past her shoulders. */
    public static float lookDown = 0f, lookAside = 0f;
    /** Tearing a poster down with her left hand instead. */
    public static boolean leftHand = false;

    private static final int R_PITCH = 0, R_YAW = 1, R_ROLL = 2, L_PITCH = 3, L_YAW = 4, L_ROLL = 5, H_PITCH = 6, H_YAW = 7, H_ROLL = 8, TURN = 9, BEND_AT = 10, STRIDE = 11, ANGLES = 12;
    private static final float[] wanted = new float[ANGLES], eased = new float[ANGLES];
    private static long lastPoseNanos = 0;
    /** Everything she does eases towards where it's going, so nothing snaps from one pose to the next. */
    private static final float EASING = 8f, WAIST = 12f, SHOULDER = 10f, LEG_SPEED = 0.42f, STRIDE_SIZE = 0.7f;

    /**
     * What each of them is easing into or out of, so nothing switches on in a single frame: a blush,
     * an umbrella going up, breaking into a run, leaning out from behind a wall. Each is a 0..1 clock
     * that runs at its own speed towards on or off, and the pose is blended in by how far it's got.
     */
    private static final class Blend {
        float fluster, umbrella, run, lean, side;
        long last;
    }
    private static final java.util.Map<StudentEntity, Blend> BLENDS = new java.util.WeakHashMap<>();
    /** Seconds each takes to come on, and to go off again. */
    private static final float FLUSTER_ON = 0.35f, FLUSTER_OFF = 0.6f, UMBRELLA_ON = 0.65f, UMBRELLA_OFF = 0.5f, RUN_ON = 0.3f, RUN_OFF = 0.45f, LEAN_ON = 0.7f, LEAN_OFF = 0.5f;

    private static float clock(float now, boolean on, float onSeconds, float offSeconds, float seconds) {
        return on ? Math.min(1f, now + seconds / onSeconds) : Math.max(0f, now - seconds / offSeconds);
    }

    private static Blend blend(StudentEntity e, boolean fluster, boolean umbrella, boolean run, boolean lean, int side) {
        Blend b = BLENDS.computeIfAbsent(e, k -> new Blend());
        long now = System.currentTimeMillis();
        // Not drawn for a while: whatever changed happened out of sight, so they're simply as they are now.
        boolean unseen = b.last == 0 || now - b.last > 250;
        float seconds = unseen ? 10f : Math.min(0.1f, (now - b.last) / 1000f);
        b.last = now;
        b.fluster = clock(b.fluster, fluster, FLUSTER_ON, FLUSTER_OFF, seconds);
        b.umbrella = clock(b.umbrella, umbrella, UMBRELLA_ON, UMBRELLA_OFF, seconds);
        b.run = clock(b.run, run, RUN_ON, RUN_OFF, seconds);
        // Leaning out is the moment she's seen: it always starts from behind the wall, even the first frame.
        if (lean && b.lean == 0f && unseen) seconds = 0f;
        b.lean = clock(b.lean, lean, LEAN_ON, LEAN_OFF, seconds);
        if (lean) b.side = side;
        return b;
    }

    private static void toward(net.minecraft.client.model.ModelPart part, float w, float pitch, float yaw, float roll) {
        part.pitch = MathHelper.lerp(w, part.pitch, pitch);
        part.yaw = MathHelper.lerp(w, part.yaw, yaw);
        part.roll = MathHelper.lerp(w, part.roll, roll);
    }

    private static float smooth(float t) {
        t = MathHelper.clamp(t, 0f, 1f);
        return t * t * (3f - 2f * t);
    }

    /** The arm through a swing: up and back, whipped down, carried through, and back to the top. */
    private static float swingArm(float s, float from, float to) {
        if (s < 0.42f) return MathHelper.lerp(smooth(s / 0.42f), from, -3.0f);
        if (s < 0.58f) {
            float strike = (s - 0.42f) / 0.16f;
            return MathHelper.lerp(strike * strike, -3.0f, -0.25f);
        }
        return MathHelper.lerp(smooth((s - 0.58f) / 0.42f), -0.25f, to);
    }

    /** The whole top half turns into it, the way you'd swing anything heavy. */
    private static float swingTwist(float s) {
        if (s < 0.42f) return MathHelper.lerp(smooth(s / 0.42f), 0f, 0.5f);
        if (s < 0.58f) return MathHelper.lerp((s - 0.42f) / 0.16f, 0.5f, -0.55f);
        return MathHelper.lerp(smooth((s - 0.58f) / 0.42f), -0.55f, 0f);
    }

    /** A sprinting leg: forward is negative. It reaches further forward than back, and comes through quicker than it pushes off. */
    private static float sprintLeg(float phase) {
        float skewed = phase + 0.35f * MathHelper.cos(phase);
        float v = MathHelper.sin(skewed);
        return v < 0f ? v * 1.3f : v * 0.85f;
    }

    private void twist(float yaw) {
        model.body.yaw = yaw;
        model.rightArm.pivotZ = MathHelper.sin(yaw) * 5f;
        model.rightArm.pivotX = -MathHelper.cos(yaw) * 5f;
        model.leftArm.pivotZ = -MathHelper.sin(yaw) * 5f;
        model.leftArm.pivotX = MathHelper.cos(yaw) * 5f;
        model.jacket.copyTransform(model.body);
        model.rightSleeve.copyTransform(model.rightArm);
        model.leftSleeve.copyTransform(model.leftArm);
    }

    /** Forward from the waist. The legs stay exactly where they are. */
    private void bendAtTheWaist(float a) {
        if (a <= 0f) return;
        float cos = MathHelper.cos(a), sin = MathHelper.sin(a);
        model.body.pitch = a;
        model.body.pivotY = WAIST - WAIST * cos;
        model.body.pivotZ = -WAIST * sin;
        model.head.pivotY = model.body.pivotY;
        model.head.pivotZ = model.body.pivotZ;
        float shoulderY = WAIST - SHOULDER * cos, shoulderZ = -SHOULDER * sin;
        model.rightArm.pivotY = shoulderY;
        model.rightArm.pivotZ = shoulderZ;
        model.leftArm.pivotY = shoulderY;
        model.leftArm.pivotZ = shoulderZ;
        model.jacket.copyTransform(model.body);
    }

    private void plead(float age) {
        java.util.Arrays.fill(wanted, 0f);
        float shake = MathHelper.sin(age * 0.8f) * 0.03f, rock = MathHelper.sin(age * 0.06f);
        wanted[TURN] = turned;
        switch (pose) {
            case HANDS_CLASPED -> {
                wanted[R_PITCH] = -1.25f + shake;
                wanted[L_PITCH] = -1.25f - shake;
                wanted[R_YAW] = -0.62f;
                wanted[L_YAW] = 0.62f;
                wanted[H_PITCH] = -0.08f;
                wanted[H_ROLL] = rock * 0.16f;
            }
            case HOLDING_HER_FACE -> {
                wanted[R_PITCH] = -1.98f;
                wanted[L_PITCH] = -1.98f;
                wanted[R_YAW] = -0.3f;
                wanted[L_YAW] = 0.3f;
                wanted[R_ROLL] = 0.72f;
                wanted[L_ROLL] = -0.72f;
                wanted[H_PITCH] = 0.16f;
                wanted[H_YAW] = MathHelper.sin(age * 0.5f) * 0.14f;
            }
            case BAT -> {
                wanted[R_PITCH] = -1.9f;
                wanted[R_ROLL] = 0.4f;
                wanted[L_PITCH] = 0.1f;
                wanted[H_PITCH] = lookDown;
                wanted[H_YAW] = lookAside;
            }
            case BAT_WALKING -> {
                wanted[R_PITCH] = -1.9f;
                wanted[R_ROLL] = 0.4f;
                wanted[STRIDE] = 1f;
                wanted[H_PITCH] = lookDown;
                wanted[H_YAW] = lookAside;
            }
            case WALKING -> {
                wanted[STRIDE] = 1f;
                wanted[H_PITCH] = lookDown;
                wanted[H_YAW] = lookAside;
            }
            case THROWING -> {
                wanted[R_PITCH] = -1.9f;
                wanted[R_ROLL] = 0.4f;
                wanted[H_YAW] = lookAside;
            }
            case BENDING -> {
                wanted[BEND_AT] = bend;
                wanted[R_PITCH] = handDown;
                wanted[L_PITCH] = -0.1f;
                // Eyes on what she's doing.
                wanted[H_PITCH] = lookDown;
                wanted[H_YAW] = lookAside;
            }
            case TEARING -> {
                // One hand up on the wall (handDown is how high), out to the side where the poster is, since she stands
                // beside it and not in front of it; the other comes up to steady it. Eyes on what she's doing.
                int out = leftHand ? L_PITCH : R_PITCH, other = leftHand ? R_PITCH : L_PITCH;
                float side = leftHand ? -1f : 1f;
                wanted[out] = handDown;
                wanted[out + 1] = 0.42f * side;
                wanted[out + 2] = 0.05f * side;
                wanted[other] = handDown < -1.5f ? -1.1f : -0.2f;
                wanted[other + 1] = 0.3f * side;
                wanted[H_PITCH] = lookDown;
                wanted[H_YAW] = lookAside + 0.25f * side;
            }
            case CRUMPLING -> {
                // Both hands together in front of her, squeezing, over and over.
                float squeeze = MathHelper.sin(age * 2.4f) * 0.12f;
                wanted[R_PITCH] = -1.0f + squeeze;
                wanted[L_PITCH] = -1.0f - squeeze;
                wanted[R_YAW] = -0.5f + squeeze;
                wanted[L_YAW] = 0.5f - squeeze;
                wanted[H_PITCH] = lookDown;
            }
            case REACHING -> {
                wanted[R_PITCH] = -1.6f + shake * 2;
                wanted[R_YAW] = -0.12f;
                wanted[L_PITCH] = -0.2f;
                wanted[H_PITCH] = 0.02f;
                wanted[H_ROLL] = rock * 0.28f;
            }
            default -> {
            }
        }
        long now = System.nanoTime();
        float seconds = lastPoseNanos == 0 ? 1f : Math.min(0.1f, (now - lastPoseNanos) / 1_000_000_000f);
        lastPoseNanos = now;
        float step = 1f - (float) Math.exp(-EASING * seconds);
        for (int i = 0; i < ANGLES; i++) eased[i] += (wanted[i] - eased[i]) * step;
        model.rightArm.pitch = eased[R_PITCH];
        model.rightArm.yaw = eased[R_YAW];
        model.rightArm.roll = eased[R_ROLL];
        model.leftArm.pitch = eased[L_PITCH];
        model.leftArm.yaw = eased[L_YAW];
        model.leftArm.roll = eased[L_ROLL];
        model.head.pitch = eased[H_PITCH];
        model.head.yaw = eased[H_YAW];
        model.head.roll = eased[H_ROLL];
        float stride = MathHelper.sin(age * LEG_SPEED) * STRIDE_SIZE * eased[STRIDE];
        model.rightLeg.pitch = stride;
        model.leftLeg.pitch = -stride;
        model.rightPants.copyTransform(model.rightLeg);
        model.leftPants.copyTransform(model.leftLeg);
        // The arm she's not holding anything in swings as she walks.
        model.leftArm.pitch += stride * 0.8f;
        if (pose == Pose.WALKING) model.rightArm.pitch += -stride * 0.8f;
        if (batSwing >= 0f) {
            model.rightArm.pitch = swingArm(batSwing, -1.9f, -1.9f);
            twist(swingTwist(batSwing));
        }
        bendAtTheWaist(eased[BEND_AT]);
        model.rightSleeve.copyTransform(model.rightArm);
        model.leftSleeve.copyTransform(model.leftArm);
    }

    @Override
    public void render(StudentEntity entity, float yaw, float tickDelta, MatrixStack matrices,
                       VertexConsumerProvider consumers, int light) {
        int skin = skinOf(entity);
        // The matrices as we're handed them, before anything's done to them: for working back to the world.
        MatrixStack.Entry handed = matrices.peek();

        float bodyYaw = MathHelper.lerpAngleDegrees(tickDelta, entity.prevBodyYaw, entity.bodyYaw);
        float headYaw = MathHelper.lerpAngleDegrees(tickDelta, entity.prevHeadYaw, entity.headYaw);
        float pitch = MathHelper.lerp(tickDelta, entity.prevPitch, entity.getPitch());
        float limbPos = entity.limbAnimator.getPos(tickDelta);
        float limbSpeed = entity.limbAnimator.getSpeed(tickDelta);
        float age = entity.age + tickDelta;
        // At the wall of posters behind the menu, she's wherever that scene has her, doing what it says.
        boolean wall = MenuScene.isMenuGirl(entity) && PosterWall.drivesHer();
        if (wall) {
            bodyYaw = PosterWall.herYaw();
            headYaw = bodyYaw + PosterWall.herHead();
            PosterWall.poseHer();
        }

        boolean sitting = entity.isSittingDown();
        model.child = false;
        boolean inTown = !com.kokuhaku.world.MenuRoom.holds(entity) && entity.getPeek() == 0;
        Vec3d exactly = entity.getLerpedPos(tickDelta);
        if (inTown) Mannerisms.frame(entity, exactly);
        float seated = inTown ? Mannerisms.sat(entity) : sitting ? 1f : 0f;
        model.riding = sitting || seated > 0.01f; // the vanilla riding pose is a seated pose
        // On the mountain with the class: on skis, in the snow or on the chairlift, and drawn where your scene has them.
        SkiParty.Pose ski = inTown ? SkiPoses.of(entity) : null;
        if (ski != null) {
            SkiPoses.before(model, ski);
            if (ski.feet() != null) exactly = ski.feet();
            bodyYaw = ski.yaw();
        }
        model.setAngles(entity, limbPos, limbSpeed, age, MathHelper.wrapDegrees(headYaw - bodyYaw), pitch);
        // Everyone shares this model, and nothing else clears a tilted head, or a body she bent at the waist.
        model.head.roll = 0f;
        model.head.pivotZ = 0f;
        model.body.pivotZ = 0f;
        model.head.visible = true;
        model.hat.visible = true;
        int who = entity.getPeek();
        boolean dragged = who == StudentEntity.DRAGGED, tiedUp = who == StudentEntity.TIED;
        boolean hauling = who == StudentEntity.HAULING;
        // Down the hall, the two of you are drawn where the scene's clock has you, so you and your eyes never part.
        boolean hall = (dragged || hauling) && Dragging.on();
        if (hall) {
            exactly = dragged ? Dragging.feet() : Dragging.her();
            bodyYaw = Dragging.yawOf(Dragging.way()) + (hauling ? 180f : 0f);
        }
        // The dispatcher puts a shadow where the entity is, which down the hall isn't quite where she's drawn.
        shadowRadius = hall || wall || ski != null && ski.feet() != null ? 0f : SHADOW;
        if (hauling) HerPoses.hauling(model, age, Cutscene.heaveLook());
        if (dragged) HerPoses.dragged(model, age);
        if (tiedUp) HerPoses.tied(model);
        int peekNow = entity.getPeek();
        // A shape following you in the rain has an umbrella up too: a black one, whoever she is.
        boolean shapeUnder = peekNow == StudentEntity.SILHOUETTE && entity.doing() == StudentEntity.UNDER_UMBRELLA;
        boolean wantUmbrella = pose == Pose.NONE && !MenuScene.isMenuGirl(entity) && !com.kokuhaku.world.MenuRoom.holds(entity) && (peekNow == 0 || shapeUnder)
                && entity.getMainHandStack().isEmpty() && !sitting && seated < 0.01f
                && !entity.isWet() && (entity.getWorld().isRaining() || Schedule.isSnowDay(ClientRun.day)) && entity.getWorld().isSkyVisible(entity.getBlockPos().up(2));
        Blend eases = blend(entity, entity.isFlustered(), wantUmbrella, peekNow == StudentEntity.RUNNING, Math.abs(peekNow) == 1, Integer.signum(peekNow));
        if (eases.fluster > 0f) {
            // Eyes on the floor, and a little shake of the head.
            float w = smooth(eases.fluster);
            model.head.pitch = MathHelper.lerp(w, model.head.pitch, 0.5f);
            model.head.yaw = MathHelper.lerp(w, model.head.yaw, MathHelper.sin(age * 0.45f) * 0.16f);
        }
        if (pose != Pose.NONE) plead(age);
        boolean humanNow = ski == null && pose == Pose.NONE && !MenuScene.isMenuGirl(entity) && !com.kokuhaku.world.MenuRoom.holds(entity) && entity.getPeek() == 0
                && (entity.getMainHandStack().isEmpty() || entity.getMainHandStack().isOf(ModItems.CHALK));
        if (humanNow) Mannerisms.apply(model, entity, age, limbPos, limbSpeed, sitting);
        // Up as they step out into it and down again under cover, rather than there and gone.
        float umbrellaUp = humanNow || shapeUnder ? smooth(eases.umbrella) : 0f;
        boolean umbrella = umbrellaUp > 0.01f;
        if (umbrella) {
            toward(model.rightArm, umbrellaUp, -1.2f, -0.25f, 0f);
            model.rightSleeve.copyTransform(model.rightArm);
        }
        model.hat.copyTransform(model.head);
        FolkPoses.pose(model, entity, age, limbSpeed);
        if (ski != null) SkiPoses.angles(model, entity, ski, age, exactly.add(0, 1.5, 0));
        ItemStack held = entity.getMainHandStack();
        // In the room at the end, the last scene drives her head and the bat.
        boolean endRoom = com.kokuhaku.world.MenuRoom.holds(entity) && !MenuScene.isActive() && who < StudentEntity.DRAGGED;
        float swing = endRoom ? JumpscareScreen.batSwing : -1f;
        boolean batInHand = pose == Pose.BAT || pose == Pose.BAT_WALKING || pose == Pose.THROWING && batSwing < RELEASE;
        if (batInHand) held = new ItemStack(ModItems.BAT);
        if (endRoom) {
            model.head.roll = JumpscareScreen.headTilt;
            model.hat.copyTransform(model.head);
        }
        float hold = endRoom ? JumpscareScreen.closeness : 0f;
        boolean inTheRoom = endRoom && who == 0 && hold <= 0f && swing < 0f;
        boolean herPlaced = endRoom && hold <= 0f;
        if (inTheRoom) HerPoses.inTheRoom(model, age, JumpscareScreen.herMood, JumpscareScreen.herMoodWeight, JumpscareScreen.herIdle, JumpscareScreen.herWinded);
        if (herPlaced) {
            // Her head stays on you wherever the rest of her is going.
            float toYou = MathHelper.wrapDegrees(JumpscareScreen.herLook - JumpscareScreen.herFacing) * MathHelper.RADIANS_PER_DEGREE;
            model.head.yaw = MathHelper.clamp(toYou, -1.25f, 1.25f) + (model.head.yaw - MathHelper.clamp(MathHelper.wrapDegrees(headYaw - bodyYaw) * MathHelper.RADIANS_PER_DEGREE, -1.25f, 1.25f));
            if (JumpscareScreen.herMindMade) {
                // Nothing else to look at now.
                model.head.pitch = 0.08f + 0.42f * JumpscareScreen.herReach + 0.55f * JumpscareScreen.herHeadDown;
                model.head.roll = 0f;
            }
            HerPoses.placed(model, age, JumpscareScreen.herStride, JumpscareScreen.herPhase, JumpscareScreen.herKneel, JumpscareScreen.herFlat, JumpscareScreen.herKick, JumpscareScreen.herSit);
        }
        if (inTheRoom || herPlaced) model.hat.copyTransform(model.head);
        if (hold > 0f) {
            // Straight at you, whatever way she was facing, and looking you in the eye.
            model.head.yaw = 0f;
            model.head.pitch = -0.08f * hold;
            model.head.roll = MathHelper.sin(age * 0.09f) * 0.05f * hold;
            model.hat.copyTransform(model.head);
            // Both hands out to your shoulders.
            model.rightArm.pitch = -1.05f * hold;
            model.leftArm.pitch = -1.05f * hold;
            model.rightArm.roll = -0.12f * hold;
            model.leftArm.roll = 0.12f * hold;
            model.rightSleeve.copyTransform(model.rightArm);
            model.leftSleeve.copyTransform(model.leftArm);
        }
        if (swing >= 0f || endRoom && JumpscareScreen.batHeld) held = new ItemStack(ModItems.BAT);
        // Chalk is just carried; only the bat goes up.
        if (held.isOf(ModItems.BAT) && !batInHand) {
            // Raised, ready to come down; in the swing, wound up over her shoulder and then whipped down at you.
            model.rightArm.pitch = swing < 0f ? MathHelper.lerp(endRoom ? JumpscareScreen.batRaise : 1f, 0.35f, -2.4f) : swingArm(swing, -2.4f, -0.6f);
            model.rightArm.roll = -0.14f;
            model.rightSleeve.copyTransform(model.rightArm);
            if (swing >= 0f) {
                twist(swingTwist(swing));
                // She steps into it, and the other arm goes out to balance her.
                float into = MathHelper.sin(MathHelper.PI * swing);
                model.rightLeg.pitch = -0.5f * into;
                model.leftLeg.pitch = 0.42f * into;
                model.leftArm.pitch = 0.5f * into;
                model.rightPants.copyTransform(model.rightLeg);
                model.leftPants.copyTransform(model.leftLeg);
                model.leftSleeve.copyTransform(model.leftArm);
            }
        }
        if (endRoom && JumpscareScreen.herReach > 0f) {
            model.rightArm.pitch = MathHelper.lerp(JumpscareScreen.herReach, model.rightArm.pitch, -1.25f);
            model.rightSleeve.copyTransform(model.rightArm);
        }

        int peek = entity.getPeek();
        // How far she's eased out from behind the wall, and back again.
        float leanIn = smooth(eases.lean);
        boolean leaning = leanIn > 0f;
        int side = (int) eases.side;
        float sprinting = smooth(eases.run);
        if (leaning) {
            // One hand reaching for the wall, her head tipping out past it and slowly swaying.
            var hand = side > 0 ? model.leftArm : model.rightArm;
            toward(hand, leanIn, -1.45f, -side * 0.55f, hand.roll); // across to the corner of the wall beside her
            (side > 0 ? model.leftSleeve : model.rightSleeve).copyTransform(hand);
            model.head.roll = MathHelper.lerp(leanIn, model.head.roll, side * -0.45f + MathHelper.sin(age * 0.07f) * 0.07f);
            model.hat.copyTransform(model.head);
        } else if (sprinting > 0f) {
            // Flat out: each knee driven high and through, the foot pawing back under her, arms bent and pumping
            // across her front, shoulders working against the hips, and her head held still through all of it.
            // Breaking into it from a walk, or slowing out of it, the stride blends with whatever she was doing.
            float w = sprinting;
            float phase = age * SPRINT_RATE, s = MathHelper.sin(phase);
            float right = sprintLeg(phase), left = sprintLeg(phase + MathHelper.PI);
            toward(model.rightLeg, w, right, 0f, model.rightLeg.roll);
            toward(model.leftLeg, w, left, 0f, model.leftLeg.roll);
            twist(s * 0.2f * w);
            float rightArm = -left * 0.9f - 0.35f, leftArm = -right * 0.9f - 0.35f;
            toward(model.rightArm, w, rightArm, -0.3f * Math.max(0f, -rightArm), 0.14f);
            toward(model.leftArm, w, leftArm, 0.3f * Math.max(0f, -leftArm), -0.14f);
            toward(model.head, w, -0.28f, -s * 0.16f, 0f);
            model.hat.copyTransform(model.head);
            model.rightPants.copyTransform(model.rightLeg);
            model.leftPants.copyTransform(model.leftLeg);
            model.rightSleeve.copyTransform(model.rightArm);
            model.leftSleeve.copyTransform(model.leftArm);
        }

        float spin = 0f;
        boolean glitch = MenuScene.isMenuGirl(entity) && MenuScene.cycle().glitching() && !wall;
        if (glitch) {
            spin = MenuScene.cycle().progress() * 360f;
        }

        // She's only ever a shape: nobody can say who it was.
        boolean shape = peek != 0 && peek < StudentEntity.DRAGGED || peek == StudentEntity.HAULING && Cutscene.dragMasked();
        float r = shape ? SHAPE_CORE : 1f, g = r, b = r;
        // Out in the world she takes the light of where she's standing, not a cut-out's.
        boolean lit = (hall || !com.kokuhaku.world.MenuRoom.holds(entity)) && !MenuScene.isMenuGirl(entity);
        if (lit) {
            CharacterLight.sample(entity, exactly, tickDelta, light);
            light = CharacterLight.light;
            r *= CharacterLight.r; g *= CharacterLight.g; b *= CharacterLight.b;
            // In out of the rain, soaked: darker all over, and it takes a while to go off.
            float wet = inTown ? Mannerisms.wet(entity) : 0f;
            r *= 1f - WET_DARK * wet; g *= 1f - WET_DARK * 0.8f * wet; b *= 1f - WET_DARK * 0.3f * wet;
        }
        // The candles reach this far: you've got to be able to see the ropes.
        if (tiedUp) light = LightmapTextureManager.pack(11, 0);
        boolean shaded = lit && !glitch && !shape && CharacterShade.on();
        float lyingNow = inTown ? Mannerisms.lying(entity) : 0f;
        if (lit && !glitch && hold <= 0f && lyingNow < 0.05f && seated < 0.5f && (ski == null || !ski.rider() && ski.down() < 1f) && CharacterShade.on()) contactShadow(entity, matrices, consumers, handed, exactly, bodyYaw, dragged, light);

        matrices.push();
        if (hall || ski != null && ski.feet() != null) {
            Vec3d off = exactly.subtract(entity.getLerpedPos(tickDelta));
            matrices.translate(off.x, off.y, off.z);
        }
        if (tiedUp && JumpscareScreen.youFall > 0f) {
            // Over the chair's left edge, you and it together, the same way the camera's going.
            matrices.translate(FALL_PIVOT_X, FALL_PIVOT_Y, 0);
            matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(JumpscareScreen.FALL_DEGREES * JumpscareScreen.youFall));
            matrices.translate(-FALL_PIVOT_X, -FALL_PIVOT_Y, 0);
            matrices.push();
            matrices.translate(FALL_PIVOT_X, FALL_PIVOT_Y, -MenuRoom.SEAT_Z);
            MinecraftClient.getInstance().getBlockRenderManager().renderBlockAsEntity(MenuRoom.chair(), matrices, consumers, light, OverlayTexture.DEFAULT_UV);
            matrices.pop();
        }
        if (seated > 0f) matrices.translate(0, -(inTown ? SEATED_LOW : 0.4) * seated, 0);
        matrices.translate(0, -FolkPoses.drop(entity), 0);
        Vec3d shift = inTown ? Mannerisms.seatShift(entity, exactly) : null;
        if (shift != null) matrices.translate(shift.x, shift.y, shift.z);
        if (hold > 0f) {
            Vec3d to = MinecraftClient.getInstance().gameRenderer.getCamera().getPos().subtract(entity.getPos());
            double distance = to.horizontalLength();
            Vec3d way = new Vec3d(to.x, 0, to.z).normalize();
            double step = Math.max(0, distance - FACE_DISTANCE) * hold;
            matrices.translate(way.x * step, 0, way.z * step);
            bodyYaw = MathHelper.lerpAngleDegrees(hold, bodyYaw, (float) (Math.toDegrees(Math.atan2(way.z, way.x)) - 90));
            // Close enough for the candles to catch her face.
            light = LightmapTextureManager.pack(Math.round(11 * hold), 0);
        } else if (swing > 0f) {
            // She closes the gap as she swings.
            float step = smooth(swing) * JumpscareScreen.SWING_STEP, radians = bodyYaw * MathHelper.RADIANS_PER_DEGREE;
            matrices.translate(-MathHelper.sin(radians) * step, 0, MathHelper.cos(radians) * step);
        }
        if (wall) {
            Vec3d off = PosterWall.herAt().subtract(entity.getLerpedPos(tickDelta));
            matrices.translate(off.x, off.y, off.z);
            light = net.minecraft.client.render.WorldRenderer.getLightmapCoordinates(entity.getWorld(), net.minecraft.util.math.BlockPos.ofFloored(PosterWall.herAt().add(0, 1.2, 0)));
        }
        if (herPlaced) {
            matrices.translate(JumpscareScreen.herX, Math.abs(MathHelper.sin(JumpscareScreen.herPhase)) * WALK_BOB * JumpscareScreen.herStride, JumpscareScreen.herZ);
            bodyYaw = JumpscareScreen.herFacing;
        }
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(180f - bodyYaw + spin + (pose == Pose.NONE ? 0f : eased[TURN])));
        if (leaning) matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(-side * 13f * leanIn));
        if (ski != null) SkiPoses.body(matrices, ski);
        float lying = inTown ? Mannerisms.lying(entity) : 0f;
        if (lying > 0f) {
            // Sat up in bed, she lies back from the hips until she's flat, and the covers come up over her.
            matrices.translate(0, LIE_PIVOT + LIE_LIFT * lying, 0);
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(90f * lying));
            matrices.translate(0, -LIE_PIVOT, 0);
        }
        if (sprinting > 0f && !leaning) {
            // Off the ground between strides, highest as her legs pass each other, rolling a little over each foot,
            // and leaning into it more the faster she's going.
            float phase = age * SPRINT_RATE;
            matrices.translate(0, Math.abs(MathHelper.cos(phase)) * SPRINT_LIFT * sprinting, 0);
            matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(MathHelper.sin(phase) * 3.5f * sprinting));
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees((-16f - 4f * Math.abs(MathHelper.sin(phase))) * sprinting));
        }
        if (hauling) {
            // Down over the foot she's stood on, and turning to look over her shoulder.
            matrices.translate(0, -Dragging.drop, 0);
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(Cutscene.heaveLook() * 14f));
        }
        if (dragged) {
            // On your back; when she heaves, your hips come up off the carpet, your shoulders stay on it.
            matrices.translate(0, DRAGGED_HIGH, 0);
            matrices.translate(0, 0, DRAGGED_PIVOT);
            matrices.multiply(RotationAxis.POSITIVE_X.rotation(Dragging.lift));
            matrices.translate(0, 0, -DRAGGED_PIVOT);
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(90f));
        }
        if (inTheRoom) {
            matrices.translate(0, 0, -JumpscareScreen.herStep);
            matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(HerPoses.lean(age) * (1f - JumpscareScreen.herKneel)));
            matrices.translate(0, -0.62 * JumpscareScreen.herKneel * (1f - JumpscareScreen.herFlat) - 0.06 * JumpscareScreen.herFlat - 0.62 * JumpscareScreen.herSit, 0);
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-72f * JumpscareScreen.herFlat));
        }
        if (humanNow) {
            matrices.translate(0, Mannerisms.bob(entity, limbPos, limbSpeed), 0);
            matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(Mannerisms.lean(entity, age, limbPos, limbSpeed, sitting)));
        }
        if (umbrella) umbrella(entity, matrices, consumers, light, umbrellaUp);
        // Not her, masked, hauling you down the hall: that's a scene of its own, held steady.
        float ghostBy = shape && peek != StudentEntity.HAULING && !glitch ? shapeJitter(entity, matrices) : 0f;
        matrices.scale(-1f, -1f, 1f);
        matrices.scale(0.9375f, 0.9375f, 0.9375f);
        matrices.translate(0.0, -1.501, 0.0);

        boolean youItself = (dragged || tiedUp) && MinecraftClient.getInstance().player != null;
        // A shape is the same shape whoever it is: one girl's outline for all of them.
        Identifier skinTexture = shape ? StudentSkins.texture(0) : Yukata.dress(skin, StudentSkins.texture(skin));
        VertexConsumer vc = consumers.getBuffer(RenderLayer.getEntityTranslucent(youItself ? MinecraftClient.getInstance().player.getSkinTexture() : skinTexture));
        // A corner at a time, the way the blocks round her are lit.
        if (shaded) vc = CharacterShade.wrap(vc, handed, entity.getLerpedPos(tickDelta), exactly, light, !dragged && lying < 0.5f, tickDelta);
        if (glitch) {
            // Chromatic ghosts either side, jittering, then the real girl.
            float jitter = (random.nextFloat() - 0.5f) * 0.12f;
            drawAt(matrices, vc, light, jitter - 0.08f, 1f, 0.15f, 0.2f, 0.5f);
            drawAt(matrices, vc, light, jitter + 0.08f, 0.15f, 0.9f, 1f, 0.5f);
            drawAt(matrices, vc, light, jitter, r, g, b, 1f);
        } else {
            model.render(matrices, vc, light, OverlayTexture.DEFAULT_UV, r, g, b, 1f);
            if (shape) softEdge(matrices, vc, light, ghostBy);
            else if (humanNow && !youItself && dispatcher.getSquaredDistanceToCamera(entity) < BLINKS_SEEN * BLINKS_SEEN) eyelids(matrices, vc, light, r, g, b, Mannerisms.eyesShut(entity, age));
        }
        if (ski != null) SkiPoses.gear(matrices, consumers, light, model, entity, ski, age);
        model.sneaking = false;
        if (tiedUp) {
            matrices.push();
            model.body.rotate(matrices);
            HerPoses.ropes(matrices, consumers, light);
            matrices.pop();
            matrices.push();
            model.rightLeg.rotate(matrices);
            HerPoses.legRopes(matrices, consumers, light);
            matrices.pop();
        }
        if (lying > COVERS_FROM) covers(matrices, consumers, light, smooth((lying - COVERS_FROM) / (1f - COVERS_FROM)));
        if (wearsGlasses(skin) && !youItself && !shape) {
            matrices.push();
            model.head.rotate(matrices);
            glasses.render(matrices, shaded ? layer -> CharacterShade.again(consumers.getBuffer(layer)) : consumers, light, r, g, b);
            matrices.pop();
        }
        if (entity.isBandaged() && !youItself && !shape) {
            matrices.push();
            model.leftArm.rotate(matrices);
            VertexConsumer gauze = consumers.getBuffer(RenderLayer.getEntityCutoutNoCull(GAUZE));
            bandage.render(matrices, shaded ? CharacterShade.again(gauze) : gauze, light, OverlayTexture.DEFAULT_UV, r * 0.97f, g * 0.95f, b * 0.9f, 1f);
            matrices.pop();
        }
        if (!held.isEmpty()) {
            matrices.push();
            model.setArmAngle(Arm.RIGHT, matrices);
            // Grip in her fist. Carried low it hangs down from her hand; lifted, it stands out from it.
            float hanging = endRoom && swing < 0f ? JumpscareScreen.batHang * BAT_HANGS : 0f;
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(-90f + hanging));
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(180f));
            matrices.translate(1f / 16f, 0.125f, -0.625f);
            heldItems.renderItem(entity, held, ModelTransformationMode.THIRD_PERSON_RIGHT_HAND, false, matrices, consumers, light);
            matrices.pop();
        }
        float glow = youItself || glitch ? 0f : eyeGlow(entity, shape, inTown || shape && peek != StudentEntity.HAULING, exactly, age);
        if (glow > 0.003f) eyesInTheDark(matrices, consumers, skinTexture, glow);
        matrices.pop();
        if (endRoom && JumpscareScreen.hearts) renderHearts(entity, matrices, consumers, age);
        if (wall) {
            pose = Pose.NONE;
            leftHand = false;
            handDown = 0f;
            lookDown = 0f;
            lookAside = 0f;
        }

        super.render(entity, yaw, tickDelta, matrices, consumers, light); // name label
    }

    // ------------------------------------------------------------ faces and shapes

    /** In the model's pixels: how far out from the face the lids sit, and the eyes' light (in front of the hair over them). */
    private static final float LID_OUT = -4.1f, GLOW_OUT = -4.6f, PX = 1f / 16f;
    /** In the skin: a bit of cheek, a lash, and the white of an eye, the same place in every face the skins are made from. */
    private static final float CHEEK_U = 11.5f / 64f, CHEEK_V = 13.5f / 64f, LASH_U = 9.5f / 64f, LASH_V = 12.5f / 64f, WHITE_U = 9.5f / 64f, WHITE_V = 14.5f / 64f;
    /** Blinks only show this near: further off they'd only shimmer. */
    private static final double BLINKS_SEEN = 24;

    /**
     * A blink: the lid down over the top of each eye, then all of it, the lashes along the bottom; and up again. The
     * skin's own cheek and lash, so it's their face, in their light. Drawn in the head's own space, over the face.
     */
    private void eyelids(MatrixStack matrices, VertexConsumer vc, int light, float r, float g, float b, float shut) {
        if (shut < 0.34f) return;
        matrices.push();
        model.head.rotate(matrices);
        Matrix4f m = matrices.peek().getPositionMatrix();
        Matrix3f n = matrices.peek().getNormalMatrix();
        for (float x0 : LID_X) {
            flat(vc, m, n, light, x0, -3f, x0 + 2f, -2f, LID_OUT, CHEEK_U, CHEEK_V, r, g, b, 1f);
            if (shut >= 0.67f) flat(vc, m, n, light, x0, -2f, x0 + 2f, -1f, LID_OUT, LASH_U, LASH_V, r, g, b, 1f);
        }
        matrices.pop();
    }

    /** Where each eye's lid starts, and where each eye's light is centred, in head pixels. */
    private static final float[] LID_X = {-3f, 1f}, EYE_X = {-1.5f, 1.5f};

    /** A flat square on the front of the head, in its pixels, all one pixel of the skin. */
    private static void flat(VertexConsumer vc, Matrix4f m, Matrix3f n, int light, float x0, float y0, float x1, float y1, float z, float u, float v, float r, float g, float b, float a) {
        corner(vc, m, n, light, x0, y0, z, u, v, r, g, b, a);
        corner(vc, m, n, light, x1, y0, z, u, v, r, g, b, a);
        corner(vc, m, n, light, x1, y1, z, u, v, r, g, b, a);
        corner(vc, m, n, light, x0, y1, z, u, v, r, g, b, a);
    }

    private static void corner(VertexConsumer vc, Matrix4f m, Matrix3f n, int light, float x, float y, float z, float u, float v, float r, float g, float b, float a) {
        vc.vertex(m, x * PX, y * PX, z * PX).color(r, g, b, a).texture(u, v).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(n, 0, 0, -1).next();
    }

    /** When it's dark enough for her eyes to show, and for the shapes', in the last week. */
    private static final int DARK_FROM = 19 * 60, DARK_UNTIL = 6 * 60 + 30, LAST_WEEK = 22;
    private static final double EYES_SEEN = 48;
    /** Gone completely by this much light (of 15), how bright they get, and how slowly they swell and fade. */
    private static final float EYES_GONE_AT = 9f, HER_EYES = 0.42f, SHAPE_EYES = 0.55f, EYES_SWELL = 0.05f;

    /**
     * How much light there is in her eyes, 0 if none: hers only when the server says so (EYES), a shape's in the last
     * week after dark, which says nothing about who it is. Only in the dark, fading as the light comes up; out while
     * she blinks; softer on Calm.
     */
    private float eyeGlow(StudentEntity entity, boolean shape, boolean drawn, Vec3d at, float age) {
        if (!drawn) return 0f;
        boolean hers = !shape && entity.getPeek() == 0 && entity.hasPresence(StudentEntity.EYES);
        boolean shapes = shape && ClientRun.active && ClientRun.day >= LAST_WEEK && (ClientRun.minute >= DARK_FROM || ClientRun.minute < DARK_UNTIL);
        if (!hers && !shapes) return 0f;
        if (dispatcher.getSquaredDistanceToCamera(entity) > EYES_SEEN * EYES_SEEN) return 0f;
        var world = entity.getWorld();
        int around = net.minecraft.client.render.WorldRenderer.getLightmapCoordinates(world, net.minecraft.util.math.BlockPos.ofFloored(at.x, at.y + 1.6, at.z));
        float lit = Math.max(LightmapTextureManager.getBlockLightCoordinates(around), LightmapTextureManager.getSkyLightCoordinates(around) - world.getAmbientDarkness());
        float dark = MathHelper.clamp(1f - lit / EYES_GONE_AT, 0f, 1f);
        if (dark <= 0f) return 0f;
        float open = shape ? 1f : 1f - Math.min(1f, Mannerisms.eyesShut(entity, age) * 1.5f);
        float swell = 0.85f + 0.15f * MathHelper.sin(age * EYES_SWELL + entity.getId());
        float calm = GameSettings.scares == GameSettings.Scares.CALM ? 0.55f : GameSettings.scares == GameSettings.Scares.INSANE ? 1.2f : 1f;
        return (shape ? SHAPE_EYES : HER_EYES) * dark * open * swell * calm;
    }

    /** A pinpoint of light in each eye and the faintest haze round it, added to whatever's behind and drawn at full light. */
    private void eyesInTheDark(MatrixStack matrices, VertexConsumerProvider consumers, Identifier skin, float glow) {
        matrices.push();
        model.head.rotate(matrices);
        Matrix4f m = matrices.peek().getPositionMatrix();
        Matrix3f n = matrices.peek().getNormalMatrix();
        VertexConsumer vc = consumers.getBuffer(RenderLayer.getEyes(skin));
        float r = glow, g = glow * 0.22f, b = glow * 0.26f;
        for (float cx : EYE_X) {
            flatLit(vc, m, n, cx - 0.5f, -3f, cx + 0.5f, -1f, GLOW_OUT, r, g, b);
            flatLit(vc, m, n, cx - 1.5f, -3.5f, cx + 1.5f, -0.5f, GLOW_OUT - 0.01f, r * 0.28f, g * 0.28f, b * 0.28f);
        }
        matrices.pop();
    }

    private static void flatLit(VertexConsumer vc, Matrix4f m, Matrix3f n, float x0, float y0, float x1, float y1, float z, float r, float g, float b) {
        flat(vc, m, n, LightmapTextureManager.MAX_LIGHT_COORDINATE, x0, y0, x1, y1, z, WHITE_U, WHITE_V, r, g, b, 1f);
    }

    /** A shape's middle: nearly black, whatever light's on it. */
    private static final float SHAPE_CORE = 0.05f;
    /** Its edge: shells a little bigger than it, fainter the further out, about its middle (blocks up from its feet, in the model's frame). */
    private static final float[][] EDGE = {{1.035f, 0.3f}, {1.08f, 0.12f}};
    private static final float SHAPE_MIDDLE = 0.75f;
    /** Close to: how near it starts, how far it shakes (blocks), how often it jumps (ms), and how far a jump goes. */
    private static final double JITTER_FROM = 8;
    private static final float JITTER = 0.03f, JUMP = 0.1f;
    private static final long JITTER_MS = 83;

    /**
     * Close to, a shape won't hold still: it shivers, a few times a second, and now and then it jumps to one side and
     * a ghost of it is left behind. Nothing flashes. Returns how far that ghost is off, or 0.
     */
    private float shapeJitter(StudentEntity entity, MatrixStack matrices) {
        double d = Math.sqrt(dispatcher.getSquaredDistanceToCamera(entity));
        float close = (float) MathHelper.clamp((JITTER_FROM - d) / (JITTER_FROM - 2), 0, 1);
        if (close <= 0f) return 0f;
        float k = close * com.kokuhaku.client.fx.ScreenFx.intensity();
        // The same few numbers for the whole of each step, from a hash rather than a new Random every frame.
        long h = net.minecraft.util.Util.getMeasuringTimeMs() / JITTER_MS * 0x9E3779B97F4A7C15L + entity.getId() * 0xC2B2AE3D27D4EB4FL;
        h ^= h >>> 31;
        h *= 0xBF58476D1CE4E5B9L;
        h ^= h >>> 29;
        float dx = (((h & 0xFFFF) / 65535f) - 0.5f) * 2f * JITTER * k, dz = ((((h >>> 16) & 0xFFFF) / 65535f) - 0.5f) * 2f * JITTER * k;
        float ghost = 0f;
        if (((h >>> 32) & 0x7FFF) % 7 == 0) {
            ghost = ((h >>> 63) == 0 ? 1f : -1f) * JUMP * k;
            dx += ghost * 0.5f;
        }
        matrices.translate(dx, 0, dz);
        return ghost;
    }

    /** Its edge, soft rather than cut out: two faint shells round the dark of it, and the ghost of a jump if it's just made one. */
    private void softEdge(MatrixStack matrices, VertexConsumer vc, int light, float ghostBy) {
        for (float[] shell : EDGE) {
            matrices.push();
            matrices.translate(0, SHAPE_MIDDLE, 0);
            matrices.scale(shell[0], shell[0], shell[0]);
            matrices.translate(0, -SHAPE_MIDDLE, 0);
            model.render(matrices, vc, light, OverlayTexture.DEFAULT_UV, 0f, 0f, 0f, shell[1]);
            matrices.pop();
        }
        if (ghostBy != 0f) {
            matrices.push();
            // In the model's frame x is mirrored: back the other way, to where it was.
            matrices.translate(ghostBy, 0, 0);
            model.render(matrices, vc, light, OverlayTexture.DEFAULT_UV, 0f, 0f, 0f, 0.22f);
            matrices.pop();
        }
    }

    private static final Identifier SHADOW_TEXTURE = new Identifier("textures/misc/shadow.png");
    private static final RenderLayer CONTACT = RenderLayer.getEntityShadow(SHADOW_TEXTURE);
    /** Under her feet: across her, and front to back. Under you on the hall floor: the length of you. */
    private static final float FEET_ACROSS = 0.34f, FEET_ALONG = 0.27f, BODY_ACROSS = 0.42f, BODY_ALONG = 1.05f, BODY_MIDDLE = 0.85f;

    /**
     * The dark right where she meets the ground, tighter and darker than the game's own round shadow: what makes
     * her stand on the street and not float over it. Lying on the floor, it runs the length of you.
     */
    private void contactShadow(StudentEntity entity, MatrixStack matrices, VertexConsumerProvider consumers, MatrixStack.Entry handed, Vec3d at, float yaw, boolean lyingDown, int light) {
        var world = entity.getWorld();
        net.minecraft.util.math.BlockPos under = net.minecraft.util.math.BlockPos.ofFloored(at.x, at.y - 0.05, at.z);
        var shape = world.getBlockState(under).getCollisionShape(world, under);
        if (shape.isEmpty()) return;
        double top = under.getY() + shape.getMax(net.minecraft.util.math.Direction.Axis.Y);
        // Only when she's actually on it: not over a gap, or up in the air.
        if (at.y - top > 0.2 || at.y - top < -0.3) return;
        float lit = Math.max(LightmapTextureManager.getBlockLightCoordinates(light), LightmapTextureManager.getSkyLightCoordinates(light) - world.getAmbientDarkness());
        float alpha = 0.5f * (0.35f + 0.65f * MathHelper.clamp(lit / 12f, 0f, 1f));
        Vec3d from = entity.getLerpedPos(MinecraftClient.getInstance().getTickDelta());
        matrices.push();
        matrices.peek().getPositionMatrix().set(handed.getPositionMatrix());
        matrices.peek().getNormalMatrix().set(handed.getNormalMatrix());
        matrices.translate(at.x - from.x, top - from.y + 0.012, at.z - from.z);
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(180f - yaw));
        float across = lyingDown ? BODY_ACROSS : FEET_ACROSS, along = lyingDown ? BODY_ALONG : FEET_ALONG;
        if (lyingDown) matrices.translate(0, 0, BODY_MIDDLE);
        VertexConsumer vc = consumers.getBuffer(CONTACT);
        Matrix4f m = matrices.peek().getPositionMatrix();
        Matrix3f n = matrices.peek().getNormalMatrix();
        int a = MathHelper.clamp(Math.round(alpha * 255), 0, 255);
        float[][] corners = {{-across, -along, 0, 0}, {-across, along, 0, 1}, {across, along, 1, 1}, {across, -along, 1, 0}};
        for (float[] c : corners) {
            vc.vertex(m, c[0], 0, c[1]).color(255, 255, 255, a).texture(c[2], c[3]).overlay(OverlayTexture.DEFAULT_UV)
                    .light(LightmapTextureManager.MAX_LIGHT_COORDINATE).normal(n, 0, 1, 0).next();
        }
        matrices.pop();
    }

    /**
     * The quilt over her, in the model's own space (she's already been laid back): drawn up from her feet
     * to her chest as she settles, over her front and down both sides, with the pattern of the futon's own.
     */
    private void covers(MatrixStack matrices, VertexConsumerProvider consumers, int light, float pulled) {
        VertexConsumer vc = consumers.getBuffer(RenderLayer.getEntityCutoutNoCull(QUILT));
        Matrix4f m = matrices.peek().getPositionMatrix();
        Matrix3f n = matrices.peek().getNormalMatrix();
        float px = 1f / 16f, top = MathHelper.lerp(pulled, QUILT_FEET - 1f, QUILT_CHEST), h = QUILT_HALF, f = QUILT_FRONT, b = QUILT_BACK, feet = QUILT_FEET;
        float v = (feet - top) / (feet - QUILT_CHEST) * 0.5f;
        // Over her front: the quilt's face.
        quad(vc, m, n, light, new float[][]{{-h, top, f}, {h, top, f}, {h, feet, f}, {-h, feet, f}}, 0.5f, 1f, 0f, v, 0f, 0f, -1f, px);
        // Down each side, and over the end at her feet.
        quad(vc, m, n, light, new float[][]{{h, top, f}, {h, top, b}, {h, feet, b}, {h, feet, f}}, 0.5f, 1f, 0.5f, 0.625f, 1f, 0f, 0f, px);
        quad(vc, m, n, light, new float[][]{{-h, top, b}, {-h, top, f}, {-h, feet, f}, {-h, feet, b}}, 0.5f, 1f, 0.5f, 0.625f, -1f, 0f, 0f, px);
        quad(vc, m, n, light, new float[][]{{-h, feet, f}, {h, feet, f}, {h, feet, b}, {-h, feet, b}}, 0.5f, 1f, 0.5f, 0.625f, 0f, 1f, 0f, px);
        // The turned-down edge at her chest.
        quad(vc, m, n, light, new float[][]{{-h, top, b}, {h, top, b}, {h, top, f}, {-h, top, f}}, 0f, 0.5f, 0.5f, 0.625f, 0f, -1f, 0f, px);
    }

    private static void quad(VertexConsumer vc, Matrix4f m, Matrix3f n, int light, float[][] at, float u0, float u1, float v0, float v1, float nx, float ny, float nz, float px) {
        float[][] uv = {{u0, v0}, {u1, v0}, {u1, v1}, {u0, v1}};
        for (int i = 0; i < 4; i++) {
            vc.vertex(m, at[i][0] * px, at[i][1] * px, at[i][2] * px).color(255, 255, 255, 255).texture(uv[i][0], uv[i][1])
                    .overlay(OverlayTexture.DEFAULT_UV).light(light).normal(n, nx, ny, nz).next();
        }
    }

    private void drawAt(MatrixStack matrices, VertexConsumer vc, int light, float dx, float r, float g, float b, float a) {
        matrices.push();
        matrices.translate(dx, 0, 0);
        model.render(matrices, vc, light, OverlayTexture.DEFAULT_UV, r, g, b, a);
        matrices.pop();
    }
}
