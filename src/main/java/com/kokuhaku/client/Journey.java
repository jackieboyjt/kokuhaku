package com.kokuhaku.client;

import com.kokuhaku.KokuhakuClient;
import com.kokuhaku.screen.Ui;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.sound.MovingSoundInstance;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.client.sound.SoundInstance;
import net.minecraft.entity.Entity;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.random.Random;

/**
 * A train ride from one station to another, seen as the time it takes: the departure melody, the view easing
 * down to black as the doors close, the train under you in the dark with the lights going past, and the view
 * easing back up on the platform at the other end once it's there to be seen.
 * <p>
 * The server moves you while it's dark. The fade back in waits for that, and for the platform to be drawn, so
 * you never open your eyes on the sky or the station you left.
 */
public final class Journey {
    /** Down to black, and back up. Long enough to read as a fade and never as a cut. */
    private static final long OUT_MS = 1800, IN_MS = 2200, LONGEST_WAIT_MS = 12_000;
    /** The words on the black: in once it's dark, gone before the light comes back. */
    private static final long WORDS_IN_MS = 700, WORDS_OUT_MS = 600;
    /** The departure melody: semitones above F#3 and when, in ms. */
    private static final int[][] MELODY = {{12, 0}, {16, 170}, {19, 340}, {24, 510}, {19, 760}, {21, 930}, {24, 1100}};
    private static final double MOVED = 4;

    private static String kana = "", romaji = "", name = "", info = "", aside = "";
    private static long startMs, durationMs, lifted, lastClack;
    private static Vec3d from = Vec3d.ZERO;
    private static int melody, shot;
    private static boolean doors, braking, arrivedChime;
    private static Rumble rumble;

    private Journey() {
    }

    static void start(String text, long duration) {
        String[] parts = (text + "\n\n\n\n\n").split("\n", -1);
        kana = parts[0];
        romaji = parts[1];
        name = parts[2];
        info = parts[3];
        aside = parts[4];
        startMs = System.currentTimeMillis();
        durationMs = Math.max(OUT_MS + IN_MS + 1000, duration);
        lifted = 0;
        lastClack = 0;
        melody = 0;
        shot = 0;
        doors = braking = arrivedChime = false;
        MinecraftClient client = MinecraftClient.getInstance();
        from = client.player == null ? Vec3d.ZERO : client.player.getPos();
        if (rumble != null) rumble.end();
        rumble = null;
    }

    private static float smooth(float t) {
        t = MathHelper.clamp(t, 0f, 1f);
        return t * t * (3f - 2f * t);
    }

    /** Smoother still at the ends than smoothstep: the start and finish of the fade never show as a step. */
    private static float smoother(float t) {
        t = MathHelper.clamp(t, 0f, 1f);
        return t * t * t * (t * (t * 6f - 15f) + 10f);
    }

    private static long elapsed() {
        return System.currentTimeMillis() - startMs;
    }

    /** When the light starts coming back, if it's allowed to yet. */
    private static long liftAt() {
        return durationMs - IN_MS;
    }

    static float blackness() {
        long e = elapsed();
        float out = smoother(e / (float) OUT_MS);
        if (e < liftAt()) return out;
        if (lifted == 0) {
            if (!ready(e)) return 1f;
            lifted = System.currentTimeMillis();
            if (System.getenv("KOKUHAKU_AUTOPLAY") != null) com.kokuhaku.Kokuhaku.LOG.info("Journey: platform ready {} ms after the fade could start", e - liftAt());
        }
        return 1f - smoother((System.currentTimeMillis() - lifted) / (float) IN_MS);
    }

    /** Moved off the old platform, and the new one drawn round you. */
    private static boolean ready(long e) {
        if (e > durationMs + LONGEST_WAIT_MS) return true;
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null || client.worldRenderer == null) return true;
        if (client.player.getPos().distanceTo(from) < MOVED) return false;
        BlockPos at = client.player.getBlockPos();
        for (int up : new int[]{-1, 0, 2, 5}) {
            if (!client.worldRenderer.isRenderingReady(at.up(up))) return false;
        }
        return e > liftAt() + 2500 || client.worldRenderer.isTerrainRenderComplete();
    }

    /** Over, once the light's all the way back. */
    static boolean done() {
        return lifted != 0 && System.currentTimeMillis() - lifted >= IN_MS || elapsed() > durationMs + LONGEST_WAIT_MS + IN_MS;
    }

    /** Your own eyes, wherever you're standing: the picture only darkens and comes back. */
    static double[] camera(Entity player, float tickDelta) {
        Vec3d eye = player.getCameraPosVec(tickDelta);
        return new double[]{eye.x, eye.y, eye.z, player.getYaw(tickDelta), player.getPitch(tickDelta)};
    }

    private static void play(SoundEvent sound, float pitch, float volume) {
        MinecraftClient.getInstance().getSoundManager().play(PositionedSoundInstance.master(sound, pitch, volume));
    }

    /** How fast the train's going, 0 standing to 1 at speed: away gently, and slowing into the next stop. */
    private static float speed() {
        long e = elapsed();
        float away = smooth((e - OUT_MS * 0.8f) / 3000f);
        long arriving = lifted != 0 ? lifted : Math.max(liftAt(), e);
        float slowing = 1f - smooth((e - (arriving - 2600)) / 2400f);
        return Math.min(away, slowing);
    }

    private record Later(long at, SoundEvent sound, float pitch, float volume) {
    }

    private static final java.util.List<Later> pending = new java.util.ArrayList<>();

    /** A sound a moment from now: the second beat of a rail joint, the second note of a chime. */
    private static void soon(long ms, SoundEvent sound, float pitch, float volume) {
        pending.add(new Later(System.currentTimeMillis() + ms, sound, pitch, volume));
    }

    /** Called every client tick, scene or not, so a sound that was due still plays. */
    public static void sounds() {
        long now = System.currentTimeMillis();
        pending.removeIf(l -> {
            if (now < l.at()) return false;
            play(l.sound(), l.pitch(), l.volume());
            return true;
        });
    }

    static void tick() {
        long e = elapsed();
        while (melody < MELODY.length && e >= MELODY[melody][1]) {
            play(SoundEvents.BLOCK_NOTE_BLOCK_CHIME.value(), (float) Math.pow(2, (MELODY[melody][0] - 12) / 12.0), 0.32f);
            melody++;
        }
        if (!doors && e > 1350) {
            doors = true;
            play(SoundEvents.BLOCK_PISTON_CONTRACT, 0.55f, 0.22f);
            play(SoundEvents.BLOCK_IRON_DOOR_CLOSE, 0.7f, 0.25f);
        }
        if (rumble == null && e > OUT_MS * 0.8f && lifted == 0) {
            rumble = new Rumble();
            MinecraftClient.getInstance().getSoundManager().play(rumble);
        }
        float v = speed();
        // The joints in the rail: ka-tan, ka-tan, closer together the faster it goes.
        long gap = (long) (1500 - 800 * v);
        if (v > 0.12f && System.currentTimeMillis() - lastClack > gap) {
            lastClack = System.currentTimeMillis();
            play(SoundEvents.BLOCK_METAL_STEP, 0.5f + 0.1f * v, 0.16f + 0.16f * v);
            soon(150, SoundEvents.BLOCK_METAL_STEP, 0.45f + 0.1f * v, 0.14f + 0.14f * v);
        }
        if (!braking && e > liftAt() - 2200) {
            braking = true;
            play(SoundEvents.ENTITY_MINECART_RIDING, 1.6f, 0.08f);
            play(SoundEvents.BLOCK_GRINDSTONE_USE, 1.9f, 0.05f);
        }
        if (!arrivedChime && lifted != 0) {
            arrivedChime = true;
            play(SoundEvents.BLOCK_NOTE_BLOCK_CHIME.value(), 1.19f, 0.3f);
            soon(380, SoundEvents.BLOCK_NOTE_BLOCK_CHIME.value(), 0.94f, 0.3f);
            play(SoundEvents.BLOCK_PISTON_EXTEND, 0.6f, 0.2f);
        }
        if (DevShots.ON) devShots(e);
    }

    /** Developer testing only: a burst through the fade out and another through the fade in. */
    private static void devShots(long e) {
        long[] out = {150, 450, 750, 1050, 1350, 1700, 2600, OUT_MS + (liftAt() - OUT_MS) * 6 / 10};
        long[] in = {0, 350, 700, 1050, 1400, 1800, 2400};
        if (shot < out.length) {
            if (e >= out[shot]) {
                shot++;
                DevShots.take();
            }
        } else if (lifted != 0 && shot - out.length < in.length && System.currentTimeMillis() - lifted >= in[shot - out.length]) {
            shot++;
            DevShots.take();
        }
    }

    static void stop() {
        if (rumble != null) rumble.end();
        rumble = null;
    }

    /** The words on the black: where you're going, and anything else you notice in the dark. */
    public static void render(DrawContext context, TextRenderer text, int width, int height) {
        long e = elapsed();
        // Gone before the light starts back, however long the platform takes to be ready.
        long until = liftAt();
        float black = blackness();
        // Lights going past the window, now and then, through your eyelids.
        if (black > 0.5f && speed() > 0.2f) {
            float phase = (e % 1700) / 1700f;
            float cx = width * (1.3f - 1.6f * phase), strength = (black - 0.5f) * 2f * speed();
            Ui.glow(context, cx, height * 0.45f, width * 0.35f, height * 0.5f, (int) (strength * 20) << 24 | 0xFFE6C8);
        }
        float words = smooth((e - OUT_MS) / (float) WORDS_IN_MS) * (1f - smooth((e - (until - WORDS_OUT_MS)) / (float) WORDS_OUT_MS));
        if (words <= 0.02f) return;
        int cy = height / 2 - 18;
        context.getMatrices().push();
        context.getMatrices().translate(width / 2f, cy - 22, 0);
        context.getMatrices().scale(3f, 3f, 1f);
        Text big = Text.literal(kana);
        context.drawText(text, big, -text.getWidth(big) / 2, 0, Ui.fade(Ui.INK, words), false);
        context.getMatrices().pop();
        Text latin = KokuhakuClient.menuText(romaji.toUpperCase(java.util.Locale.ROOT));
        context.drawText(text, latin, width / 2 - text.getWidth(latin) / 2, cy + 12, Ui.fade(Ui.SOFT, words), false);
        Ui.fadeLine(context, width / 2f - 90, width / 2f + 90, cy + 26, Ui.fade(Ui.ACCENT, words * 0.8f));
        Text where = KokuhakuClient.menuText(name);
        context.drawText(text, where, width / 2 - text.getWidth(where) / 2, cy + 33, Ui.fade(Ui.MUTED, words), false);
        Text when = KokuhakuClient.menuText(info);
        context.drawText(text, when, width / 2 - text.getWidth(when) / 2, cy + 46, Ui.fade(Ui.FAINT, words), false);
        if (!aside.isEmpty()) {
            // Halfway there, and only for a while.
            long hold = until - OUT_MS;
            float seen = smooth((e - OUT_MS - hold * 0.3f) / 900f) * (1f - smooth((e - OUT_MS - hold * 0.85f) / 700f)) * words;
            if (seen > 0.02f) {
                int y = height - height / 4;
                for (var line : text.wrapLines(KokuhakuClient.menuText(aside), Math.min(width - 40, 300))) {
                    context.drawCenteredTextWithShadow(text, line, width / 2, y, Ui.fade(0xFFD01C30, seen));
                    y += 12;
                }
            }
        }
    }

    /** The train under you, the whole way: louder as it picks up speed, fading as it pulls in. */
    private static final class Rumble extends MovingSoundInstance {
        Rumble() {
            super(SoundEvents.ENTITY_MINECART_INSIDE, SoundCategory.MASTER, Random.create());
            repeat = true;
            repeatDelay = 0;
            volume = 0.01f;
            relative = true;
            attenuationType = SoundInstance.AttenuationType.NONE;
        }

        void end() {
            setDone();
        }

        @Override
        public void tick() {
            if (!Cutscene.active() || Cutscene.type() != Cutscene.Type.JOURNEY) {
                setDone();
                return;
            }
            float v = speed();
            float fading = lifted == 0 ? 1f : 1f - smooth((System.currentTimeMillis() - lifted) / (float) IN_MS);
            volume = Math.max(0.01f, (0.08f + 0.3f * v) * fading);
            pitch = 0.6f + 0.35f * v;
        }

        @Override
        public boolean shouldAlwaysPlay() {
            return true;
        }
    }
}
