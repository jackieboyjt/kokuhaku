package com.kokuhaku.client.fx;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.KokuhakuClient;
import com.kokuhaku.client.GameSettings;
import com.kokuhaku.game.Fx;
import com.kokuhaku.net.Net;
import com.mojang.blaze3d.systems.RenderSystem;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.resource.ResourceManagerHelper;
import net.fabricmc.fabric.api.resource.SimpleSynchronousResourceReloadListener;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.client.sound.SoundInstance;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.resource.ResourceManager;
import net.minecraft.resource.ResourceType;
import net.minecraft.sound.SoundCategory;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * Plays the screen effects the server sends (see game/Fx): fades, flashes, her face, the picture breaking up, the
 * camera thrown about, words slammed across the screen. Drawn last of all over the HUD, and over any screen that's
 * open, so a fade covers a menu too.
 *
 * The player's own settings are applied here, as it plays: Scares (calm, normal, insane) and Photosensitive mode.
 * Photosensitive mode means no flash brighter than a soft fade, nothing alternating more than three times a second,
 * no flickering glitch, and inversions that fade in and out slowly.
 */
public final class ScreenFx {
    private ScreenFx() {
    }

    /** Draws after every other HUD layer, whoever registered theirs when. */
    private static final Identifier LAST = new Identifier(Kokuhaku.MOD_ID, "screen_fx");
    /** Pushed this far towards you, so nothing in the HUD can be drawn over it. */
    private static final float Z = 2000f;
    /** Photosensitive mode: flashes no closer together than this (ticks), and the strongest they get. */
    private static final float SAFE_FLASH_GAP = 8f, SAFE_FLASH_MAX = 0.3f;
    /** A fade or the bars left on after everything's finished are taken off after this long, in case the server forgot. */
    private static final int STUCK_TICKS = 1200;

    private static final List<FxStep> steps = new ArrayList<>();
    private static final Set<String> missingSounds = new HashSet<>();
    private static final Random RANDOM = new Random();
    /** Ticks since the game started, not counting while it's paused. */
    private static long clock = 0L;
    /** The fade and the bars once no step's moving them: where they were left. */
    private static int fadeHeld = 0;
    private static float barsHeld = 0f, lastFlash = -1000f;
    private static int stuckFor = 0;
    /** The last screen drawing drawn over, so it's only done once a frame. */
    private static DrawContext lastScreenContext;

    // ------------------------------------------------------------------------------------------ settings

    /** How hard scares should hit, from the Scares setting: 0.5 calm, 1 normal, 1.5 insane. */
    public static float intensity() {
        return switch (GameSettings.scares) {
            case CALM -> 0.5f;
            case NORMAL -> 1f;
            case INSANE -> 1.5f;
        };
    }

    public static GameSettings.Scares scares() {
        return GameSettings.scares;
    }

    public static boolean photosafe() {
        return GameSettings.photosafe;
    }

    private static float shakeScale() {
        return intensity();
    }

    private static float glitchScale() {
        return switch (GameSettings.scares) {
            case CALM -> 0.5f;
            case NORMAL -> 1f;
            case INSANE -> 1.6f;
        };
    }

    // ------------------------------------------------------------------------------------------ setting up

    public static void init() {
        ClientPlayNetworking.registerGlobalReceiver(Net.FX, (client, handler, buf, sender) -> {
            int flags = buf.readVarInt();
            int count = buf.readVarInt();
            List<Fx.Step> got = new ArrayList<>(count);
            for (int i = 0; i < count; i++) got.add(Fx.Step.read(buf));
            client.execute(() -> play(flags, got));
        });
        HudRenderCallback.EVENT.addPhaseOrdering(Event.DEFAULT_PHASE, LAST);
        HudRenderCallback.EVENT.register(LAST, (context, tickDelta) -> {
            // Paused, it goes under the pause menu instead, so you can still see to carry on or quit.
            MinecraftClient client = MinecraftClient.getInstance();
            if (client.currentScreen == null || client.isPaused()) render(context, client.getTickDelta());
        });
        // Over any screen too: a fade that only covered the world would leave the menu floating in the black.
        ScreenEvents.AFTER_INIT.register((client, screen, w, h) -> ScreenEvents.afterRender(screen).register(
                (s, context, mouseX, mouseY, delta) -> {
                    // Once a frame, however many times the screen's been set up (a resize sets it up again).
                    if (client.currentScreen == s && !client.isPaused() && context != lastScreenContext) {
                        lastScreenContext = context;
                        render(context, client.getTickDelta());
                    }
                }));
        ClientTickEvents.END_CLIENT_TICK.register(ScreenFx::tick);
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(ScreenFx::clear));
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> client.execute(ScreenFx::clear));
        ResourceManagerHelper.get(ResourceType.CLIENT_RESOURCES).registerReloadListener(new SimpleSynchronousResourceReloadListener() {
            @Override
            public Identifier getFabricId() {
                return new Identifier(Kokuhaku.MOD_ID, "screen_fx");
            }

            @Override
            public void reload(ResourceManager manager) {
                FxPost.reload();
            }
        });
    }

    /** Everything off, at once. */
    public static void clear() {
        steps.clear();
        fadeHeld = 0;
        barsHeld = 0f;
        stuckFor = 0;
    }

    /** Whether anything's playing or left on the screen. */
    public static boolean busy() {
        return !steps.isEmpty() || (fadeHeld >>> 24) != 0 || barsHeld > 0f;
    }

    /** Plays something the client built itself (Fx.local()), the same as if the server had sent it. */
    public static void playHere(Fx fx) {
        play(0, fx.steps());
    }

    private static void play(int flags, List<Fx.Step> got) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.world == null) return;
        if ((flags & Fx.CLEAR_FIRST) != 0) clear();
        float base = now(client.getTickDelta());
        for (Fx.Step s : got) steps.add(new FxStep(s, base, RANDOM.nextLong()));
        // In start order, so a later fade always takes over from an earlier one.
        steps.sort((p, q) -> Float.compare(p.start, q.start));
        update(base);
    }

    private static float now(float tickDelta) {
        MinecraftClient client = MinecraftClient.getInstance();
        return clock + (client.isPaused() ? 0f : MathHelper.clamp(tickDelta, 0f, 1f));
    }

    private static void tick(MinecraftClient client) {
        if (client.world == null) {
            if (busy()) clear();
            return;
        }
        if (client.isPaused()) return;
        clock++;
        float now = clock;
        update(now);
        boolean snow = false;
        for (FxStep s : steps) if (s.kind == Fx.STATIC && s.active(now)) snow = true;
        // Photosensitive mode: the snow changes no more than twice a second.
        if (snow && (!photosafe() || clock % 10 == 0)) FxDraw.reroll();
        // Finished steps go, but a fade or the bars stay where they were left.
        steps.removeIf(s -> {
            // A fade's kept a little longer: Photosensitive mode may be stretching it out.
            if (now < s.end() + (s.kind == Fx.FADE ? 12f : 2f)) return false;
            if (s.kind == Fx.FADE && s.started && isLatest(s)) fadeHeld = target(s);
            if (s.kind == Fx.BARS && s.started && isLatest(s)) barsHeld = s.a;
            return true;
        });
        boolean moving = false;
        for (FxStep s : steps) if (s.kind == Fx.FADE || s.kind == Fx.BARS) moving = true;
        if (!moving && ((fadeHeld >>> 24) != 0 || barsHeld > 0f)) {
            if (++stuckFor > STUCK_TICKS) {
                Kokuhaku.LOG.warn("Screen effects: a fade was left on for a minute, so it's coming off");
                stuckFor = 0;
                Fx.Step in = new Fx.Step(Fx.FADE, 0, 20, 0, Fx.Ease.SMOOTH.ordinal(), 0, 0, 0, 0, 0, 0, 0, "");
                Fx.Step out = new Fx.Step(Fx.BARS, 0, 20, 0, Fx.Ease.SMOOTH.ordinal(), 0, 0, 0, 0, 0, 0, 0, "");
                play(0, List.of(in, out));
            }
        } else stuckFor = 0;
    }

    /** Whether no step of the same kind started after this one. */
    private static boolean isLatest(FxStep s) {
        for (FxStep o : steps) if (o != s && o.kind == s.kind && o.started && o.start > s.start) return false;
        return true;
    }

    /** Starts whatever's due: sounds, and where fades, bars and looks are starting from. */
    private static void update(float now) {
        for (FxStep s : steps) {
            if (s.started || now < s.start) continue;
            switch (s.kind) {
                case Fx.FADE -> s.fromColor = fade(now);
                case Fx.BARS -> s.fromAmount = bars(now);
                case Fx.LOOK -> {
                    ClientPlayerEntity p = MinecraftClient.getInstance().player;
                    if (p != null) {
                        s.fromYaw = p.getYaw();
                        s.fromPitch = p.getPitch();
                    }
                }
                case Fx.FLASH -> {
                    if (photosafe() && now - lastFlash < SAFE_FLASH_GAP) s.suppressed = true;
                    else lastFlash = now;
                }
                case Fx.SOUND -> sound(s);
                default -> {
                }
            }
            s.started = true;
        }
    }

    private static void sound(FxStep s) {
        MinecraftClient client = MinecraftClient.getInstance();
        Identifier id = Identifier.tryParse(s.text);
        if (id == null) return;
        if (client.getSoundManager().get(id) == null) {
            // Named before it exists, as often as not: say so once and carry on.
            if (missingSounds.add(s.text)) Kokuhaku.LOG.info("Screen effects: no sound called {} yet", s.text);
            return;
        }
        float volume = s.a <= 0f ? 1f : s.a, pitch = s.b <= 0f ? 1f : s.b;
        client.getSoundManager().play(new PositionedSoundInstance(id, SoundCategory.MASTER, volume, pitch, SoundInstance.createRandom(),
                false, 0, SoundInstance.AttenuationType.NONE, 0, 0, 0, true));
    }

    // ------------------------------------------------------------------------------------------ the fade and the bars

    private static int target(FxStep s) {
        // Fading in keeps the colour it's coming out of.
        return (s.color >>> 24) == 0 ? s.fromColor & 0xFFFFFF : s.color;
    }

    /** The fade's colour right now, ARGB. */
    static int fade(float now) {
        FxStep latest = null;
        for (FxStep s : steps) if (s.kind == Fx.FADE && s.started && now >= s.start) latest = s;
        if (latest == null) return fadeHeld;
        int to = target(latest);
        float e = latest.ease.apply(latest.progress(now));
        if (GameSettings.photosafe) {
            // No cuts: a fade takes at least a third of a second (half to anything bright), so nothing can strobe.
            float least = brightness(to) > 0.5f && (to >>> 24) != 0 ? 10f : 6f;
            if (latest.duration < least) e = Fx.Ease.SMOOTH.apply(MathHelper.clamp(latest.time(now) / least, 0f, 1f));
        }
        return mix(latest.fromColor, to, e);
    }

    /** Between two colours, the way paint would go: a fade from clear to red is red all the way, just fainter. */
    private static int mix(int from, int to, float e) {
        float fa = (from >>> 24) / 255f, ta = (to >>> 24) / 255f;
        float a = fa + (ta - fa) * e;
        if (a <= 0.001f) return 0;
        float[] out = new float[3];
        for (int i = 0; i < 3; i++) {
            int shift = 16 - i * 8;
            float f = (from >> shift & 255) * fa, t = (to >> shift & 255) * ta;
            out[i] = (f + (t - f) * e) / a;
        }
        return (int) (a * 255) << 24 | clamp255(out[0]) << 16 | clamp255(out[1]) << 8 | clamp255(out[2]);
    }

    private static int clamp255(float v) {
        return Math.max(0, Math.min(255, Math.round(v)));
    }

    private static float brightness(int argb) {
        return ((argb >> 16 & 255) * 0.299f + (argb >> 8 & 255) * 0.587f + (argb & 255) * 0.114f) / 255f;
    }

    /** How far in the bars are, 0..1. */
    static float bars(float now) {
        FxStep latest = null;
        for (FxStep s : steps) if (s.kind == Fx.BARS && s.started && now >= s.start) latest = s;
        if (latest == null) return barsHeld;
        return latest.fromAmount + (latest.a - latest.fromAmount) * latest.ease.apply(latest.progress(now));
    }

    // ------------------------------------------------------------------------------------------ the camera

    /**
     * On the view, every frame, before the camera's placed (GameRendererMixin): the shaking, and your head turned for
     * you. The shake is on the view only, so where you're really looking doesn't move.
     */
    public static void view(MatrixStack matrices, float tickDelta) {
        if (steps.isEmpty()) return;
        MinecraftClient client = MinecraftClient.getInstance();
        float now = now(tickDelta);
        update(now);
        float yaw = 0f, pitch = 0f, roll = 0f;
        for (FxStep s : steps) {
            if (s.kind == Fx.LOOK && s.started) look(client.player, s, now, tickDelta);
            if (s.kind != Fx.SHAKE || !s.active(now)) continue;
            float t = s.time(now), p = s.progress(now);
            float env = Math.min(1f, t / 2f) * (float) Math.pow(1f - p, 1.5f);
            float amp = s.a * env * shakeScale();
            float hz = s.b <= 0f ? 14f : s.b;
            double sec = now / 20.0, w = sec * hz * Math.PI * 2;
            float ph = (s.seed & 1023) / 163f;
            yaw += amp * 1.6f * (float) (Math.sin(w + ph) + 0.5 * Math.sin(w * 1.73 + ph * 2));
            pitch += amp * 1.3f * (float) (Math.sin(w * 1.11 + ph * 3) + 0.45 * Math.sin(w * 2.07 + ph));
            roll += amp * 2.2f * (float) Math.sin(w * 0.83 + ph * 5);
        }
        if (roll != 0f) matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(roll));
        if (pitch != 0f) matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(pitch));
        if (yaw != 0f) matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(yaw));
    }

    private static void look(ClientPlayerEntity p, FxStep s, float now, float tickDelta) {
        if (p == null || now > s.end() + 1f) return;
        Vec3d eye = p.getCameraPosVec(tickDelta);
        double dx = s.x - eye.x, dy = s.y - eye.y, dz = s.z - eye.z;
        float toYaw = (float) (MathHelper.atan2(dz, dx) * 57.29578f) - 90f;
        float toPitch = (float) -(MathHelper.atan2(dy, Math.sqrt(dx * dx + dz * dz)) * 57.29578f);
        float e = s.ease.apply(s.progress(now));
        float yaw = s.fromYaw + MathHelper.wrapDegrees(toYaw - s.fromYaw) * e;
        float pitch = MathHelper.clamp(s.fromPitch + (toPitch - s.fromPitch) * e, -90f, 90f);
        p.setYaw(yaw);
        p.setPitch(pitch);
        p.prevYaw = yaw;
        p.prevPitch = pitch;
        p.setHeadYaw(yaw);
    }

    // ------------------------------------------------------------------------------------------ the world

    /** Over the finished world, before the HUD (GameRendererMixin): the effects that need the picture itself. */
    public static void world(float tickDelta) {
        if (steps.isEmpty()) return;
        float now = now(tickDelta);
        boolean safe = photosafe();
        float desat = 0f, invert = 0f, glitch = 0f;
        for (FxStep s : steps) {
            if (!s.active(now)) continue;
            switch (s.kind) {
                case Fx.TONE -> {
                    float ramp = s.c;
                    // Photosensitive mode: a negative never cuts in, it comes over a second.
                    if (safe && s.b > 0f) ramp = Math.max(ramp, 20f);
                    ramp = Math.min(ramp, s.duration / 2f);
                    float env = ramp <= 0f ? 1f : s.envelope(now, ramp, ramp);
                    desat = Math.max(desat, s.a * env);
                    invert = Math.max(invert, (safe ? Math.min(s.b, 0.85f) : s.b) * env);
                }
                case Fx.GLITCH -> glitch = Math.max(glitch, s.a * s.envelope(now, 1.5f, 3f));
                case Fx.FACE -> glitch = Math.max(glitch, FxFace.glitch(s, now));
                default -> {
                }
            }
        }
        glitch = Math.min(1.5f, glitch * glitchScale());
        // A new picture of the damage every two ticks, so it stutters.
        float seed = (float) Math.floor(now / 2f) % 977f;
        float split, tear, blocks;
        if (safe) {
            // Only the colours apart, and steadily: nothing flickers.
            split = glitch * 3f;
            tear = 0f;
            blocks = 0f;
        } else {
            split = glitch * (5f + 7f * new Random((long) seed * 13L).nextFloat()) * (new Random((long) seed).nextBoolean() ? 1 : -1);
            tear = Math.min(1f, glitch);
            blocks = Math.min(1f, Math.max(0f, glitch - 0.25f));
        }
        FxPost.render(desat, invert, split, tear, blocks, seed);
    }

    // ------------------------------------------------------------------------------------------ over everything

    private static void render(DrawContext context, float tickDelta) {
        if (!busy()) return;
        MinecraftClient client = MinecraftClient.getInstance();
        float now = now(tickDelta);
        update(now);
        float w = context.getScaledWindowWidth(), h = context.getScaledWindowHeight();
        boolean safe = photosafe();
        // Anything the HUD's still holding back goes first, so it's under all of this.
        context.draw();
        boolean depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        MatrixStack matrices = context.getMatrices();
        matrices.push();
        matrices.translate(0f, 0f, Z);
        Matrix4f m = matrices.peek().getPositionMatrix();
        RenderSystem.disableDepthTest();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f);

        for (FxStep s : steps) {
            if (!s.active(now)) continue;
            switch (s.kind) {
                case Fx.VIGNETTE -> {
                    float in = Math.min(10f, s.duration / 4f);
                    float hz = safe ? Math.min(s.b, 1.5f) : s.b;
                    float beat = hz <= 0f ? 1f : 0.7f + 0.3f * (float) Math.sin(s.time(now) / 20f * hz * Math.PI * 2);
                    FxDraw.vignette(m, w, h, s.a * s.envelope(now, in, in) * beat, s.color);
                }
                case Fx.PULSE -> {
                    float hurt = pulse(s, now, safe);
                    FxDraw.rect(m, 0, 0, w, h, (int) (hurt * 0.55f * 255) << 24 | (s.color & 0xFFFFFF));
                    FxDraw.vignette(m, w, h, Math.min(1f, hurt * 1.6f), s.color);
                }
                default -> {
                }
            }
        }
        for (FxStep s : steps) if (s.kind == Fx.FACE && s.active(now)) FxFace.render(m, s, now, w, h);
        for (FxStep s : steps) {
            if (!s.active(now)) continue;
            if (s.kind == Fx.STATIC) noise(m, s, now, w, h, safe);
            if (s.kind == Fx.GLITCH && !safe) blocks(m, s, now, w, h);
        }
        // The bars, then the fade over everything, then a flash over that.
        float bars = bars(now);
        if (bars > 0.001f) {
            float bh = bars * h * 0.12f;
            FxDraw.rect(m, 0, 0, w, bh, 0xFF000000);
            FxDraw.rect(m, 0, h - bh, w, h, 0xFF000000);
        }
        FxDraw.rect(m, 0, 0, w, h, fade(now));
        for (FxStep s : steps) if (s.kind == Fx.FLASH && s.active(now) && !s.suppressed) flash(m, s, now, w, h, safe);
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
        RenderSystem.defaultBlendFunc();

        // Words last, over the black.
        TextRenderer font = client.textRenderer;
        for (FxStep s : steps) {
            if (!s.active(now) || s.text.isEmpty()) continue;
            if (s.kind == Fx.SLAM) slam(context, font, s, now, w, h, safe);
            if (s.kind == Fx.SUBTITLE) subtitle(context, font, s, now, w, h, bars);
        }
        context.draw();
        matrices.pop();
        if (depth) RenderSystem.enableDepthTest();
        else RenderSystem.disableDepthTest();
    }

    /** The red after a hit: floods in, ebbs to an ache, and the ache beats. 0..1. */
    private static float pulse(FxStep s, float now, boolean safe) {
        float ms = s.time(now) * 50f, life = s.duration * 50f;
        float flood = MathHelper.clamp(ms / (safe ? 900f : 120f), 0f, 1f);
        float ebb = 1f - MathHelper.clamp(ms / (life * 0.6f), 0f, 1f);
        float beat = (float) Math.pow(Math.max(0.0, Math.sin(ms / 1000.0 * Math.PI * 1.3)), safe ? 2 : 6);
        float out = 1f - MathHelper.clamp((ms - life * 0.75f) / (life * 0.25f), 0f, 1f);
        float v = flood * (0.3f + 0.45f * ebb * ebb + (safe ? 0.04f : 0.1f) * beat) * out * s.a;
        return safe ? Math.min(v, 0.45f) : v;
    }

    private static void flash(Matrix4f m, FxStep s, float now, float w, float h, boolean safe) {
        float t = s.time(now), a;
        if (safe) {
            // Up and down, gently, never far.
            float len = Math.max(s.duration, 12f);
            a = SAFE_FLASH_MAX * MathHelper.clamp(1f - Math.abs(t / len * 2f - 1f), 0f, 1f);
        } else {
            a = t < 1f ? t : (float) Math.pow(1f - MathHelper.clamp((t - 1f) / Math.max(1f, s.duration - 1f), 0f, 1f), 2);
        }
        a *= (s.color >>> 24) / 255f;
        FxDraw.rect(m, 0, 0, w, h, (int) (a * 255) << 24 | (s.color & 0xFFFFFF));
    }

    private static void noise(Matrix4f m, FxStep s, float now, float w, float h, boolean safe) {
        float env = s.envelope(now, 3f, 6f) * s.a;
        if (safe) env = Math.min(env, 0.3f);
        // A different part of the snow each frame, or each half second if that's too much.
        long frame = safe ? (long) (now / 10f) : (long) (now * 3f);
        FxDraw.noise(m, w, h, env * 0.75f, frame);
        // Lines across it, and the bright band that rolls down a bad picture.
        int line = (int) (env * 60f);
        for (float y = 0; y < h; y += 3f) FxDraw.rect(m, 0, y, w, y + 1f, line << 24);
        float roll = ((now * 0.035f) % 1.3f - 0.15f) * h;
        FxDraw.rect(m, 0, roll, w, roll + h * 0.07f, (int) (env * 40f) << 24 | 0xFFFFFF);
    }

    private static final int[] BROKEN = {0x000000, 0xFFFFFF, 0xFF0040, 0x00FFE0, 0x200008, 0x30FF30};

    /** Blocks of colour where the picture's gone wrong, over the HUD as well as the world. */
    private static void blocks(Matrix4f m, FxStep s, float now, float w, float h) {
        float g = Math.min(1.5f, s.a * s.envelope(now, 1.5f, 3f) * glitchScale());
        if (g <= 0.02f) return;
        Random r = new Random(s.seed + (long) (now / 2f) * 6151L);
        int count = (int) (2 + 10 * g);
        for (int i = 0; i < count; i++) {
            float x0 = r.nextFloat() * w, y0 = r.nextFloat() * h;
            float bw = (0.03f + r.nextFloat() * 0.35f) * w, bh = (0.004f + r.nextFloat() * r.nextFloat() * 0.05f) * h;
            int a = (int) ((0.2f + r.nextFloat() * 0.5f) * Math.min(1f, g) * 255);
            FxDraw.rect(m, x0, y0, x0 + bw, y0 + bh, a << 24 | BROKEN[r.nextInt(BROKEN.length)]);
        }
        if (g > 0.6f && r.nextFloat() < 0.4f) {
            float y = r.nextFloat() * h;
            FxDraw.rect(m, 0, y, w, y + 2f + r.nextFloat() * 6f, 0xE0000000);
        }
    }

    private static void slam(DrawContext context, TextRenderer font, FxStep s, float now, float w, float h, boolean safe) {
        Text text = KokuhakuClient.menuText(s.text);
        int tw = Math.max(1, font.getWidth(text));
        float t = s.time(now), p = s.progress(now);
        float size = Math.min(h * 0.17f / 9f, w * 0.86f / tw);
        // Slammed on from too big, with a little bounce left in it.
        float k = t < 3f ? 2.6f + (1f - 2.6f) * Fx.Ease.EXPO_OUT.apply(t / 3f) : 1f + 0.035f * (float) (Math.exp(-(t - 3f) * 0.35f) * Math.sin((t - 3f) * 1.4f));
        float alpha = Math.min(1f, t / 1.5f) * (1f - Fx.Ease.SMOOTH.apply((p - 0.65f) / 0.35f));
        if (alpha < 0.02f) return;
        float jumpy = (t < 6f ? 5f : 1.6f) * (safe ? 0.4f : 1f) * shakeScale();
        Random r = new Random(s.seed + (long) (now * (safe ? 0.5f : 2f)));
        float ox = (r.nextFloat() - 0.5f) * 2f * jumpy, oy = (r.nextFloat() - 0.5f) * 2f * jumpy;
        MatrixStack matrices = context.getMatrices();
        matrices.push();
        matrices.translate(w / 2f + ox, h / 2f + oy, 0f);
        matrices.scale(size * k, size * k, 1f);
        int a = (int) (alpha * ((s.color >>> 24) / 255f) * 255);
        if (!safe && t < 10f) {
            // Its colours not quite on top of each other as it lands.
            int ghost = (int) (a * 0.5f * (1f - t / 10f));
            if (ghost > 4) {
                context.drawText(font, text, -tw / 2 + 1, -4, ghost << 24 | 0xFF0030, false);
                context.drawText(font, text, -tw / 2 - 1, -4, ghost << 24 | 0x00E0FF, false);
            }
        }
        if (a > 4) context.drawText(font, text, -tw / 2, -4, a << 24 | (s.color & 0xFFFFFF), false);
        matrices.pop();
    }

    /** Typed along the bottom, then gone. In the bottom bar, if the bars are in. */
    private static void subtitle(DrawContext context, TextRenderer font, FxStep s, float now, float w, float h, float bars) {
        float t = s.time(now);
        int shown = Math.min(s.text.length(), (int) (t / 20f * 32f) + 1);
        float out = Math.min(15f, s.duration * 0.25f);
        float alpha = Math.min(1f, t / 2f) * MathHelper.clamp((s.duration - t) / out, 0f, 1f);
        int a = (int) (alpha * ((s.color >>> 24) / 255f) * 255);
        if (a <= 4) return;
        // Wrapped as the whole line will be, so words don't jump down a line as they're typed.
        List<String> lines = new ArrayList<>();
        for (var part : font.getTextHandler().wrapLines(KokuhakuClient.menuText(s.text), (int) Math.max(60f, w * 0.8f), net.minecraft.text.Style.EMPTY)) {
            lines.add(part.getString());
        }
        float bh = bars * h * 0.12f;
        float y = bars > 0.3f ? h - bh / 2f - lines.size() * 6f + 1f : h - 34f - (lines.size() - 1) * 12f;
        int at = 0;
        for (String line : lines) {
            // Where this line starts in the whole text, so the typing runs on across the wrap.
            int from = s.text.indexOf(line, at);
            if (from < 0) from = at;
            at = from + line.length();
            int count = MathHelper.clamp(shown - from, 0, line.length());
            if (count == 0) break;
            String typed = line.substring(0, count);
            Text show = KokuhakuClient.menuText(typed);
            int lw = font.getWidth(KokuhakuClient.menuText(line));
            context.drawTextWithShadow(font, show, (int) (w / 2f - lw / 2f), (int) y, a << 24 | (s.color & 0xFFFFFF));
            y += 12f;
        }
    }
}
