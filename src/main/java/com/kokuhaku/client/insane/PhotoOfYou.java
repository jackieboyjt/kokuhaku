package com.kokuhaku.client.insane;

import com.kokuhaku.KokuhakuClient;
import com.kokuhaku.client.Cutscene;
import com.kokuhaku.client.ui.Ease;
import com.kokuhaku.client.ui.Theme;
import com.kokuhaku.client.ui.Typewriter;
import com.kokuhaku.client.ui.UiSounds;
import com.kokuhaku.game.SetPieces;
import com.kokuhaku.screen.BagScreen;
import com.kokuhaku.screen.CutsceneScreen;
import com.mojang.blaze3d.systems.RenderSystem;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.option.Perspective;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.client.util.ScreenshotRecorder;
import net.minecraft.entity.EntityPose;
import net.minecraft.util.Identifier;
import net.minecraft.util.Util;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;

import java.util.Random;

/**
 * Her photo of you asleep (game/SleepPhoto). At bedtime, while the screen's black, your own game turns the camera to
 * the corner of your room, lays you on your bed, takes one frame with the light pushed up, and puts everything back
 * before the frame's shown, so nothing's ever seen. The frame's made into a flash photo: blown out in the middle,
 * dark at the edges, grainy. Once you've woken, the next time you open your bag, it's lying on top, and only then does
 * the server count it as taken (so one lost to a disconnect or a night away is taken again another night).
 */
public final class PhotoOfYou {
    private static final Identifier PHOTO = new Identifier("kokuhaku", "insane/photo_of_you");
    private static final int WIDE = 180, HIGH = 120;
    /** Vanilla lays a sleeping player this far back from the head of the bed. */
    private static final double SLEEPER_BACK = 1.52;
    private static final String[] CAPTIONS = {"you sleep so quietly", "you didn't wake up", "3:12. you were smiling", "i stayed until it got light"};
    private static final Random RANDOM = new Random();

    /** TAKEN: in the camera, waiting for the morning. READY: waiting in the bag. */
    private enum Stage { IDLE, ARMED, POSING, TAKEN, READY, SHOWN }

    private static Stage stage = Stage.IDLE;
    private static BlockPos head, foot;
    private static Vec3d corner;
    private static NativeImageBackedTexture texture;

    // What's put back after the frame.
    private static Perspective wasPerspective;
    private static double wasGamma;
    private static boolean posed = false;
    private static EntityPose wasPose;
    private static double wasX, wasY, wasZ, wasLastX, wasLastY, wasLastZ, wasPrevX, wasPrevY, wasPrevZ;
    private static float wasYaw, wasPrevYaw, wasPitch, wasPrevPitch, wasBody, wasPrevBody, wasHead, wasPrevHead;

    // The reveal in the bag.
    private static long revealAt = 0, dismissAt = 0;
    private static Typewriter caption;
    private static boolean landed = false, developed = false;

    private PhotoOfYou() {
    }

    static void init() {
        ClientTickEvents.START_CLIENT_TICK.register(client -> {
            // A frame that was set up but never drawn: put everything back before anything moves.
            if (stage == Stage.POSING) restore(client, false);
        });
        ClientTickEvents.END_CLIENT_TICK.register(PhotoOfYou::tick);
        WorldRenderEvents.START.register(context -> pose(MinecraftClient.getInstance()));
        ScreenEvents.AFTER_INIT.register((client, screen, w, h) -> {
            if (!(screen instanceof BagScreen) || stage != Stage.READY && !revealing()) return;
            if (stage == Stage.READY) startReveal();
            ScreenEvents.afterRender(screen).register((s, context, mouseX, mouseY, delta) -> drawReveal(context, s.width, s.height));
            ScreenMouseEvents.allowMouseClick(screen).register((s, mouseX, mouseY, button) -> !click());
            // The bag shut with it still out: it's put away with the bag.
            ScreenEvents.remove(screen).register(s -> {
                if (revealing() && dismissAt == 0) dismissAt = Util.getMeasuringTimeMs() - AWAY_MS;
            });
        });
    }

    static void arm(BlockPos bedHead, BlockPos bedFoot, Vec3d cornerSpot) {
        if (stage == Stage.POSING || stage == Stage.TAKEN || stage == Stage.READY || stage == Stage.SHOWN) return;
        head = bedHead;
        foot = bedFoot;
        corner = cornerSpot;
        stage = Stage.ARMED;
    }

    static void clear(MinecraftClient client) {
        if (stage == Stage.POSING) restore(client, false);
        if (texture != null) client.getTextureManager().destroyTexture(PHOTO);
        texture = null;
        stage = Stage.IDLE;
        revealAt = dismissAt = 0;
    }

    // ------------------------------------------------------------------------------------------ taking it

    private static void tick(MinecraftClient client) {
        if (client.player == null || client.world == null || !Cutscene.active()) return;
        Cutscene.Type type = Cutscene.type();
        // Taken last night: it's in the bag once you've woken up.
        if (stage == Stage.TAKEN && type == Cutscene.Type.WAKE) stage = Stage.READY;
        // Only going to sleep: any other black (getting free at home, a cut indoors) is you awake.
        if (stage != Stage.ARMED || type != Cutscene.Type.SLEEP || Cutscene.blackness() < 0.999f) return;
        // The black has to be drawn over it, and you have to be home: a sleepover's bed is somewhere else.
        if (!(client.currentScreen instanceof CutsceneScreen) || client.player.getPos().distanceTo(Vec3d.ofCenter(head)) > 12) return;
        wasPerspective = client.options.getPerspective();
        wasGamma = client.options.getGamma().getValue();
        client.options.setPerspective(Perspective.THIRD_PERSON_BACK);
        client.options.getGamma().setValue(1.0);
        stage = Stage.POSING;
    }

    /** From the corner, looking at you. Null unless this frame is the photo. Called by CameraMixin. */
    public static double[] camera() {
        if (stage != Stage.POSING || corner == null) return null;
        Vec3d along = Vec3d.ofCenter(foot).subtract(Vec3d.ofCenter(head));
        Vec3d at = Vec3d.ofCenter(head).add(along.multiply(0.3)).add(0, -0.2, 0);
        Vec3d to = at.subtract(corner);
        float yaw = (float) (MathHelper.atan2(to.z, to.x) * MathHelper.DEGREES_PER_RADIAN) - 90f;
        float pitch = (float) -(MathHelper.atan2(to.y, to.horizontalLength()) * MathHelper.DEGREES_PER_RADIAN);
        return new double[]{corner.x, corner.y, corner.z, yaw, pitch};
    }

    /** Lays you on your bed for the one frame, the way Minecraft lays a sleeping player in one. */
    private static void pose(MinecraftClient client) {
        if (stage != Stage.POSING || posed || client.player == null || client.world == null) return;
        ClientPlayerEntity p = client.player;
        wasPose = p.getPose();
        wasX = p.getX();
        wasY = p.getY();
        wasZ = p.getZ();
        wasLastX = p.lastRenderX;
        wasLastY = p.lastRenderY;
        wasLastZ = p.lastRenderZ;
        wasPrevX = p.prevX;
        wasPrevY = p.prevY;
        wasPrevZ = p.prevZ;
        wasYaw = p.getYaw();
        wasPrevYaw = p.prevYaw;
        wasPitch = p.getPitch();
        wasPrevPitch = p.prevPitch;
        wasBody = p.bodyYaw;
        wasPrevBody = p.prevBodyYaw;
        wasHead = p.headYaw;
        wasPrevHead = p.prevHeadYaw;
        posed = true;

        Direction toHead = Direction.getFacing(head.getX() - foot.getX(), 0, head.getZ() - foot.getZ());
        float yaw = switch (toHead) {
            case SOUTH -> 90f;
            case NORTH -> 270f;
            case EAST -> 180f;
            default -> 0f;
        };
        var bed = client.world.getBlockState(head);
        // On top of whatever the bed is: a futon's a few pixels, a bed frame more.
        var shape = bed.getOutlineShape(client.world, head);
        double top = shape.isEmpty() ? 0 : shape.getMax(Direction.Axis.Y);
        double x = head.getX() + 0.5 - toHead.getOffsetX() * SLEEPER_BACK, z = head.getZ() + 0.5 - toHead.getOffsetZ() * SLEEPER_BACK;
        double y = head.getY() + Math.max(0, Math.min(1, top)) + 0.125;
        p.setPose(EntityPose.SLEEPING);
        p.setPos(x, y, z);
        p.lastRenderX = p.prevX = x;
        p.lastRenderY = p.prevY = y;
        p.lastRenderZ = p.prevZ = z;
        p.setYaw(yaw);
        p.prevYaw = yaw;
        p.setPitch(0f);
        p.prevPitch = 0f;
        p.bodyYaw = p.prevBodyYaw = yaw;
        p.headYaw = p.prevHeadYaw = yaw;
    }

    /** The world's drawn: keep it, and put everything back. Called by GameRendererMixin, before any screen. */
    public static void worldDrawn() {
        if (stage != Stage.POSING) return;
        MinecraftClient client = MinecraftClient.getInstance();
        if (!posed) {
            restore(client, false);
            return;
        }
        boolean took = false;
        try {
            NativeImage full = ScreenshotRecorder.takeScreenshot(client.getFramebuffer());
            NativeImage photo = develop(full);
            full.close();
            if (texture != null) client.getTextureManager().destroyTexture(PHOTO);
            texture = new NativeImageBackedTexture(photo);
            client.getTextureManager().registerTexture(PHOTO, texture);
            took = true;
        } catch (RuntimeException e) {
            com.kokuhaku.Kokuhaku.LOG.warn("Couldn't take her photo: {}", e.toString());
        }
        restore(client, took);
    }

    private static void restore(MinecraftClient client, boolean took) {
        if (wasPerspective != null) client.options.setPerspective(wasPerspective);
        client.options.getGamma().setValue(wasGamma);
        ClientPlayerEntity p = client.player;
        if (posed && p != null) {
            p.setPose(wasPose);
            p.setPos(wasX, wasY, wasZ);
            p.lastRenderX = wasLastX;
            p.lastRenderY = wasLastY;
            p.lastRenderZ = wasLastZ;
            p.prevX = wasPrevX;
            p.prevY = wasPrevY;
            p.prevZ = wasPrevZ;
            p.setYaw(wasYaw);
            p.prevYaw = wasPrevYaw;
            p.setPitch(wasPitch);
            p.prevPitch = wasPrevPitch;
            p.bodyYaw = wasBody;
            p.prevBodyYaw = wasPrevBody;
            p.headYaw = wasHead;
            p.prevHeadYaw = wasPrevHead;
        }
        posed = false;
        // Not taken: try again on the next black frame.
        stage = took ? Stage.TAKEN : Stage.ARMED;
        if (took) com.kokuhaku.Kokuhaku.LOG.info("She took your photo");
    }

    /** The middle of the frame as a flash photo in the dark: the near things blown out, the far ones lost, grain over it all. */
    private static NativeImage develop(NativeImage full) {
        NativeImage out = new NativeImage(WIDE, HIGH, false);
        int fw = full.getWidth(), fh = full.getHeight();
        int cw = Math.min(fw, fh * WIDE / HIGH), ch = cw * HIGH / WIDE, ox = (fw - cw) / 2, oy = (fh - ch) / 2;
        for (int y = 0; y < HIGH; y++) {
            for (int x = 0; x < WIDE; x++) {
                // Four samples, so it's soft rather than jagged.
                int r = 0, g = 0, b = 0;
                for (int s = 0; s < 4; s++) {
                    int sx = Math.min(fw - 1, ox + (x * 2 + (s & 1)) * cw / (WIDE * 2));
                    int sy = Math.min(fh - 1, oy + (y * 2 + (s >> 1)) * ch / (HIGH * 2));
                    int c = full.getColor(sx, sy);
                    r += c & 0xFF;
                    g += c >> 8 & 0xFF;
                    b += c >> 16 & 0xFF;
                }
                double dx = (x - WIDE * 0.5) / (WIDE * 0.5), dy = (y - HIGH * 0.45) / (HIGH * 0.5);
                double flash = Math.exp(-(dx * dx * 1.5 + dy * dy * 2.2));
                double gain = 1.3 + 3.4 * flash, edge = 1 - 0.55 * Math.min(1, dx * dx + dy * dy);
                double grey = (r * 0.3 + g * 0.59 + b * 0.11) / 4.0 / 255.0;
                double rr = tone((r / 4.0 / 255.0 * 0.65 + grey * 0.35) * gain) * edge;
                double gg = tone((g / 4.0 / 255.0 * 0.65 + grey * 0.35) * gain) * edge;
                double bb = tone((b / 4.0 / 255.0 * 0.65 + grey * 0.35) * gain * 1.06) * edge;
                int noise = RANDOM.nextInt(29) - 14;
                out.setColor(x, y, 0xFF000000 | clamp(bb * 255 + noise) << 16 | clamp(gg * 255 + noise) << 8 | clamp(rr * 255 + noise));
            }
        }
        return out;
    }

    /** Bright things roll off instead of clipping. */
    private static double tone(double v) {
        return 1 - Math.exp(-v * 1.35);
    }

    private static int clamp(double v) {
        return (int) Math.max(0, Math.min(255, v));
    }

    // ------------------------------------------------------------------------------------------ finding it

    private static final long SLIDE_MS = 520, DEVELOP_AT = 520, DEVELOP_MS = 1700, CAPTION_AT = 2300, HINT_AT = 3600, AWAY_MS = 380, CLICKABLE_AT = 1200;

    private static boolean revealing() {
        return revealAt != 0 && (dismissAt == 0 || Util.getMeasuringTimeMs() - dismissAt < AWAY_MS);
    }

    private static void startReveal() {
        stage = Stage.SHOWN;
        // Found: now it counts, and she won't take another this run.
        InsaneClient.tell(SetPieces.PHOTO_ARM);
        revealAt = Util.getMeasuringTimeMs();
        dismissAt = 0;
        landed = developed = false;
        caption = new Typewriter(CAPTIONS[RANDOM.nextInt(CAPTIONS.length)]).speed(70).caret(false).start(CAPTION_AT);
    }

    /** A click while it's up puts it away, and goes no further. True if it was the photo's. */
    private static boolean click() {
        if (!revealing()) return false;
        long t = Util.getMeasuringTimeMs() - revealAt;
        if (dismissAt == 0 && t >= CLICKABLE_AT) {
            dismissAt = Util.getMeasuringTimeMs();
            UiSounds.play("kokuhaku:v2.ui_page", 0.6f, 0.8f);
        }
        return true;
    }

    private static void drawReveal(DrawContext context, int width, int height) {
        if (!revealing() || texture == null) return;
        long now = Util.getMeasuringTimeMs(), t = now - revealAt;
        float away = dismissAt == 0 ? 0f : Ease.inCubic((now - dismissAt) / (float) AWAY_MS);
        float in = Ease.outBack(t / (float) SLIDE_MS);
        if (!landed && t >= SLIDE_MS * 0.6f) {
            landed = true;
            UiSounds.play("kokuhaku:v2.ui_page", 0.8f, 0.9f);
        }
        if (!developed && t >= DEVELOP_AT + DEVELOP_MS * 0.8f) {
            developed = true;
            UiSounds.play("kokuhaku:v2.sting_short", 0.5f, 0.75f);
            UiSounds.play("kokuhaku:v2.heartbeat_slow", 0.6f, 1f);
        }
        var m = context.getMatrices();
        m.push();
        m.translate(0, 0, 500);
        float dim = Math.min(1f, t / 400f) * (1f - away);
        context.fill(0, 0, width, height, (int) (dim * 0.68f * 255) << 24);

        int cardW = Math.min(250, Math.max(150, width / 2)), pad = 9;
        int imageW = cardW - pad * 2, imageH = imageW * HIGH / WIDE, cardH = imageH + pad + 34;
        float slide = (1f - in) * height * 0.7f + away * height * 0.8f;
        m.push();
        m.translate(width / 2f, height / 2f + slide, 0);
        m.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(-5f + (1f - in) * 8f + away * 6f));
        int x0 = -cardW / 2, y0 = -cardH / 2;
        // The card: a shadow, the white border, the grey it starts as.
        context.fill(x0 + 3, y0 + 4, x0 + cardW + 3, y0 + cardH + 4, 0x70000000);
        context.fill(x0, y0, x0 + cardW, y0 + cardH, 0xFFEDE8E0);
        int ix = x0 + pad, iy = y0 + pad;
        context.fill(ix, iy, ix + imageW, iy + imageH, 0xFFD4D0C8);
        // It comes up out of the grey, the way an instant photo does.
        float develop = Ease.inOutSine((t - DEVELOP_AT) / (float) DEVELOP_MS);
        if (develop > 0f) {
            RenderSystem.enableBlend();
            context.setShaderColor(1f, 1f, 1f, develop);
            context.drawTexture(PHOTO, ix, iy, imageW, imageH, 0f, 0f, WIDE, HIGH, WIDE, HIGH);
            context.setShaderColor(1f, 1f, 1f, 1f);
            RenderSystem.disableBlend();
            if (develop >= 1f) {
                // The camera's own date in the corner, in orange.
                m.push();
                m.translate(ix + imageW - 4, iy + imageH - 9, 0);
                m.scale(0.75f, 0.75f, 1f);
                String stamp = "03:12";
                context.drawText(MinecraftClient.getInstance().textRenderer, stamp, -MinecraftClient.getInstance().textRenderer.getWidth(stamp), 0, 0xE0FF8A2A, false);
                m.pop();
            }
        }
        // Her writing along the bottom.
        if (caption != null) {
            caption.style(KokuhakuClient.menuText("").getStyle());
            caption.draw(context, MinecraftClient.getInstance().textRenderer, ix + 2, iy + imageH + 12, 0xFF3A2228);
        }
        m.pop();
        if (t >= HINT_AT && dismissAt == 0) {
            float hint = Math.min(1f, (t - HINT_AT) / 600f);
            context.drawCenteredTextWithShadow(MinecraftClient.getInstance().textRenderer, "click to put it away", width / 2, height - 22, Theme.alpha(Theme.MUTED, hint * 0.8f));
        }
        m.pop();
    }
}
