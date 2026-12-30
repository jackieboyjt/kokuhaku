package com.kokuhaku.screen;

import com.kokuhaku.KokuhakuClient;
import com.kokuhaku.ModSounds;
import com.kokuhaku.client.GameSettings;
import com.kokuhaku.client.fx.ScreenFx;
import com.kokuhaku.client.ArmView;
import com.kokuhaku.client.Cutscene;
import com.kokuhaku.client.StudentSkins;
import com.kokuhaku.client.DevShots;
import com.kokuhaku.net.Net;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.client.sound.SoundInstance;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.math.MathHelper;
import org.lwjgl.glfw.GLFW;

import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * Held from behind. Two black sleeves round your chest and a hand coming up
 * over your mouth, and that's all you ever see of her. The letters come up one
 * at a time; every right one buys you air, every wrong one costs you it.
 * Your heart in your ears, faster as the air goes, the picture shaking and
 * the snow coming in from nowhere.
 */
public class GrabScreen extends CutsceneScreen {
    private static final int[] KEYS = {GLFW.GLFW_KEY_W, GLFW.GLFW_KEY_A, GLFW.GLFW_KEY_S, GLFW.GLFW_KEY_D, GLFW.GLFW_KEY_Q, GLFW.GLFW_KEY_E, GLFW.GLFW_KEY_F};
    /** What each key says on a US keyboard, if the layout won't tell us. */
    private static final String[] LETTERS = {"W", "A", "S", "D", "Q", "E", "F"};
    private static final List<String> WHISPERS = List.of("Shh.", "Shh, shh, shh. It's only me.", "Don't fight. I've got you.", "You're shaking. Why are you shaking?", "You smell so nice.", "Nearly. Nearly. There.");
    private static final float RIGHT_GIVES = 0.09f, WRONG_TAKES = 0.14f, WARNING = 0.3f;
    private static final float ARM_LENGTH = 1.05f, BLACK = 0.12f;
    private static final long WHISPER_MS = 1500, BEGIN_MS = 900, FADE_MS = 260;
    private static final List<String> LAST_WHISPERS = List.of("Shh.", "They've all gone.", "I told you. Nobody's coming.", "That's it. Fight. I like it when you try.", "You're doing so well.", "It doesn't matter how many you press.",
            "You can't get away from me.", "I've got you.", "Your heart's going so fast.", "Slower now.", "Nearly.", "There you go.", "Goodnight.");
    /** The longest anyone can hold out, and how long your eyes take to close. */
    private static final long LONGEST_FIGHT_MS = 19_000, EYES_CLOSE_MS = 2_400;
    private static final float WEAKER_EVERY_TIME = 0.65f;

    private final Random random = new Random();
    /** Reseeded for the snow each frame, so the same instant always draws the same specks. */
    private final Random snowRandom = new Random();
    private final int keysNeeded;
    private final float drainPerMs;
    private final long opened = System.currentTimeMillis();
    private float air = 1f;
    /** Where the bar was a moment ago, trailing down after it. */
    private float lostAir = 1f;
    private int done = 0, letter;
    private long last = opened, flash = 0, nextAuto = 0;
    private boolean over = false, wrong = false;
    /** The one you can't win. */
    private final boolean hopeless;
    private long eyesClosing = 0;
    /** When the struggle stopped, either way: the letter and the bar fade instead of vanishing. */
    private long overAt = 0;
    private int shots = 0;
    /** What each key says on this keyboard, so AZERTY players are asked for the key they can see. */
    private final String[] labels = new String[KEYS.length];
    /** Your heart, playing now, and when it goes round again; whether it's the fast one; the jolt of a wrong key. */
    private SoundInstance heart;
    private long nextHeart = 0, jolt = 0;
    private boolean heartFast = false, breathed = false, snowHeard = false;
    /** How long a heartbeat sound lasts before it's played again, at normal pitch. */
    private static final long SLOW_HEART_MS = 5_100, FAST_HEART_MS = 4_400;
    /** Where the snow starts to come in, and how much of the screen it can take. */
    private static final float SNOW_FROM = 0.35f, SNOW_MOST = 0.6f;

    public GrabScreen(int keysNeeded, float seconds) {
        this.hopeless = keysNeeded <= 0;
        this.keysNeeded = Math.max(0, keysNeeded);
        this.drainPerMs = 1f / (seconds * 1000f);
        this.letter = random.nextInt(KEYS.length);
        for (int i = 0; i < KEYS.length; i++) labels[i] = label(i);
    }

    private static String label(int i) {
        String name = GLFW.glfwGetKeyName(KEYS[i], 0);
        if (name == null || name.length() != 1 || !Character.isLetterOrDigit(name.charAt(0))) return LETTERS[i];
        return name.toUpperCase(Locale.ROOT);
    }

    private void finish(boolean free) {
        if (over && !hopeless) return;
        over = true;
        if (overAt == 0) overAt = System.currentTimeMillis();
        PacketByteBuf buf = PacketByteBufs.create();
        buf.writeBoolean(free);
        ClientPlayNetworking.send(Net.GRAB_DONE, buf);
    }

    private void hit(boolean right) {
        wrong = !right;
        flash = System.currentTimeMillis();
        if (right) {
            done++;
            air = Math.min(1f, air + RIGHT_GIVES * (hopeless ? WEAKER_EVERY_TIME : 1f));
            Cutscene.struggle();
            client.getSoundManager().play(PositionedSoundInstance.master(SoundEvents.BLOCK_WOOL_BREAK, 0.7f + Math.min(done, 12) * 0.04f, 0.9f));
            if (!hopeless && done >= keysNeeded) {
                finish(true);
                return;
            }
            int next = letter;
            while (next == letter) next = random.nextInt(KEYS.length);
            letter = next;
        } else {
            air -= WRONG_TAKES;
            jolt = System.currentTimeMillis();
            client.getSoundManager().play(PositionedSoundInstance.master(SoundEvents.ENTITY_PLAYER_HURT, 0.6f, 0.5f));
        }
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (over || System.currentTimeMillis() - opened < BEGIN_MS) return true;
        for (int i = 0; i < KEYS.length; i++) {
            if (KEYS[i] == keyCode) {
                hit(i == letter);
                return true;
            }
        }
        return true;
    }

    @Override
    public void tick() {
        long now = System.currentTimeMillis();
        String auto = System.getenv("KOKUHAKU_GRABAUTO");
        if ("win".equals(auto) && now - opened > BEGIN_MS && now > nextAuto && !over) {
            nextAuto = now + 480;
            hit(true);
        }
        if (DevShots.ON && shots < 3 && now - opened > 700 + shots * 1500L) {
            shots++;
            DevShots.take();
        }
        if (eyesClosing > 0) {
            if (now - eyesClosing > EYES_CLOSE_MS) {
                eyesClosing = 0;
                finish(false);
            }
            return;
        }
        if (over) return;
        if (now - opened > BEGIN_MS) air -= (now - last) * drainPerMs;
        last = now;
        // You can slow her down. You can't stop her: the most you can have keeps shrinking.
        if (hopeless) air = Math.min(air, 1f - (now - opened) / (float) LONGEST_FIGHT_MS);
        if (!breathed && now - opened > 120) {
            // Her breath at your ear, the moment she has you.
            breathed = true;
            client.getSoundManager().play(PositionedSoundInstance.master(ModSounds.BREATH_CLOSE, 1f, 0.8f));
        }
        heartbeat(now);
        if (!snowHeard && air < SNOW_FROM) {
            snowHeard = true;
            client.getSoundManager().play(PositionedSoundInstance.master(ModSounds.STATIC_BURST, 0.8f, 0.45f));
        }
        if (air <= 0f) {
            if (!hopeless) {
                finish(false);
                return;
            }
            over = true;
            overAt = now;
            eyesClosing = now;
            client.getSoundManager().play(PositionedSoundInstance.master(SoundEvents.ENTITY_PLAYER_BREATH, 0.6f, 0.7f));
        }
    }

    /** Your own heart, louder and quicker the less air there is: the slow one, then the fast one, pitched up as you go. */
    private void heartbeat(long now) {
        boolean fast = air < 0.55f;
        if (now < nextHeart && fast == heartFast) return;
        float pitch = 1f + (1f - Math.max(0f, air)) * 0.22f;
        if (heart != null) client.getSoundManager().stop(heart);
        heart = PositionedSoundInstance.master(fast ? ModSounds.HEARTBEAT_FAST : ModSounds.HEARTBEAT_SLOW, pitch, 1f);
        client.getSoundManager().play(heart);
        heartFast = fast;
        nextHeart = now + (long) ((fast ? FAST_HEART_MS : SLOW_HEART_MS) / pitch);
    }

    @Override
    public void removed() {
        if (heart != null && client != null) client.getSoundManager().stop(heart);
        heart = null;
        super.removed();
    }

    /**
     * Snow, coming in over everything as the air goes: a few specks at first, then the picture drowning in it.
     * Photosensitive mode keeps it faint and changes it slowly.
     */
    private void snow(DrawContext context, long now) {
        float amount = MathHelper.clamp((SNOW_FROM - Math.max(0f, air)) / SNOW_FROM, 0f, 1f);
        // As your eyes close, it goes with everything else.
        if (eyesClosing > 0) amount *= 1f - MathHelper.clamp((now - eyesClosing) / (float) EYES_CLOSE_MS, 0f, 1f);
        if (amount <= 0.01f) return;
        boolean safe = GameSettings.photosafe;
        float strength = amount * SNOW_MOST * (safe ? 0.4f : 1f) * Math.min(1.3f, ScreenFx.intensity());
        // Photosensitive mode: the pattern changes no more than twice a second, as everywhere else.
        Random r = snowRandom;
        r.setSeed(safe ? now / 500 : now / 45);
        int dots = (int) (strength * 2400), a = (int) (Math.min(1f, strength * 1.6f) * 230);
        int line = (int) (strength * 70);
        // One batch for the lot, not a draw call per speck.
        context.draw(() -> {
            for (int i = 0; i < dots; i++) {
                int x = r.nextInt(Math.max(1, width)), y = r.nextInt(Math.max(1, height)), v = 110 + r.nextInt(146);
                context.fill(x, y, x + 1 + r.nextInt(2), y + 1, a << 24 | v << 16 | v << 8 | v);
            }
            for (int y = 0; y < height; y += 3) context.fill(0, y, width, y + 1, line << 24);
        });
    }

    /** How far the whole picture's thrown about: more as the air goes, and a jolt for every wrong key. */
    private float shake(long now) {
        float gone = 1f - Math.max(0f, air);
        float kick = jolt > 0 ? Math.max(0f, 1f - (now - jolt) / 260f) : 0f;
        float grabbed = Math.max(0f, 1f - (now - opened) / 500f);
        return (gone * gone * 2.6f + kick * 4f + grabbed * 5f) * Math.min(1.5f, ScreenFx.intensity());
    }

    /** A real arm, gone black: you can see how she's holding you, and nothing about who she is. */
    private void arm(DrawContext context, float tipX, float tipY, float degrees, float jitter) {
        float x = tipX + (random.nextFloat() - 0.5f) * jitter, y = tipY + (random.nextFloat() - 0.5f) * jitter;
        ArmView.draw(context, StudentSkins.texture(0), true, x, y, degrees, height * ARM_LENGTH, BLACK);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        long now = System.currentTimeMillis();
        float shake = shake(now);
        var matrices = context.getMatrices();
        matrices.push();
        if (shake > 0.05f) matrices.translate((random.nextFloat() - 0.5f) * shake * 2f, (random.nextFloat() - 0.5f) * shake * 2f, 0f);
        draw(context, now);
        matrices.pop();
        snow(context, now);
    }

    private void draw(DrawContext context, long now) {
        float gone = 1f - Math.max(0f, air);
        float jitter = 2f + gone * 6f;
        int edge = (int) (Math.min(1f, gone * 1.1f) * 225);
        int band = height / 3;
        context.fillGradient(0, 0, width, band, edge << 24, 0);
        context.fillGradient(0, height - band, width, height, 0, edge << 24);
        // One round your chest, fingers dug into your shoulder.
        arm(context, width * 0.34f, height * 0.66f, -58f, jitter);
        // The other comes up over your mouth as your air goes.
        arm(context, width * 0.74f, height * (0.8f - gone * 0.34f), 40f - gone * 22f, jitter);
        long since = now - opened;
        if (since > 300) {
            // What she says, each line breathing in over the last, on a little shadow of its own so it reads over anything.
            List<String> lines = hopeless ? LAST_WHISPERS : WHISPERS;
            int index = (int) Math.min(lines.size() - 1, since / WHISPER_MS);
            long lineStart = Math.max(300, index * WHISPER_MS);
            float said = Ui.easeOut(Ui.progress(opened + lineStart, 320));
            Text whisper = KokuhakuClient.menuText(lines.get(index));
            int wy = (int) (height * 0.4f) - 46 + (int) ((1f - said) * 4f);
            int half = textRenderer.getWidth(whisper) / 2;
            Ui.glow(context, width / 2f, wy + 4, half + 44, 20, Ui.fade(0xD0000000, said));
            context.drawCenteredTextWithShadow(textRenderer, whisper, width / 2, wy, Ui.fade(0xFFF04458, said));
            Ui.fadeLine(context, width / 2f - half - 12, width / 2f + half + 12, wy + 12, Ui.fade(0x70E0283C, said));
        }
        if (eyesClosing > 0) {
            // Your eyes go, slowly, from the top and the bottom.
            float shut = Math.min(1f, (now - eyesClosing) / (float) EYES_CLOSE_MS);
            int lid = (int) (height * 0.5f * shut * shut * (3f - 2f * shut));
            context.fill(0, 0, width, lid, 0xFF000000);
            context.fill(0, height - lid, width, height, 0xFF000000);
            context.fillGradient(0, lid, width, lid + 24, 0xFF000000, 0);
            context.fillGradient(0, height - lid - 24, width, height - lid, 0, 0xFF000000);
        }
        if (since < BEGIN_MS) return;
        // Comes up as the struggle starts, and fades as it ends.
        float alpha = Ui.easeOut((since - BEGIN_MS) / 220f);
        if (over) alpha *= 1f - Ui.easeOut(Ui.progress(overAt, FADE_MS));
        if (alpha <= 0.02f) return;
        // The key to press, on a key of its own, and how much air's left.
        boolean justMissed = wrong && now - flash < 160;
        float pop = !wrong && flash > 0 ? 1f + 0.14f * (1f - Ui.easeOut(Ui.progress(flash, 180))) : 1f;
        float cx = width / 2f + (random.nextFloat() - 0.5f) * jitter * 2, cy = height * 0.4f + (random.nextFloat() - 0.5f) * jitter * 2;
        Ui.glow(context, cx, cy, 48, 38, Ui.fade(justMissed ? 0x90FF2030 : air < WARNING ? 0x70E0283C : 0x90000000, alpha));
        var m = context.getMatrices();
        m.push();
        m.translate(cx, cy, 0);
        m.scale(pop * (0.9f + 0.1f * alpha), pop * (0.9f + 0.1f * alpha), 1f);
        int cap = 17;
        Ui.panel(context, -cap, -cap, cap, cap, alpha);
        context.fill(-cap + 1, cap - 4, cap - 1, cap - 1, Ui.fade(0x50000000, alpha));
        m.scale(3f, 3f, 1f);
        // The menu font stops at ordinary letters, so anything else gets the plain one.
        String shown = labels[letter];
        Text text = shown.charAt(0) < 128 ? KokuhakuClient.menuText(shown) : Text.literal(shown);
        context.drawCenteredTextWithShadow(textRenderer, text, 0, -4, Ui.fade(justMissed ? 0xFFFF2030 : Ui.INK, alpha));
        m.pop();
        int barWidth = 160, x = width / 2 - barWidth / 2, y = (int) (height * 0.4f) + 30;
        float left = Math.max(0f, air);
        boolean low = air < WARNING;
        // What you've just lost lingers a moment as a pale stretch before it goes, so a wrong key is felt.
        lostAir = left >= lostAir ? left : lostAir + (left - lostAir) * 0.08f;
        // Low, the whole bar labours in and out like breathing.
        float gasp = low ? 0.75f + 0.25f * (float) Math.sin(now / 140.0) : 1f;
        Ui.shadow(context, x - 2, y - 2, x + barWidth + 2, y + 6, alpha);
        context.fill(x - 2, y - 2, x + barWidth + 2, y + 6, Ui.fade(0xE0060406, alpha));
        int frame = Ui.fade(low ? 0x90E0283C : 0x30FFFFFF, alpha * gasp);
        context.fill(x - 2, y - 2, x + barWidth + 2, y - 1, frame);
        context.fill(x - 2, y + 5, x + barWidth + 2, y + 6, Ui.fade(frame, 0.5f));
        context.fill(x - 2, y - 2, x - 1, y + 6, frame);
        context.fill(x + barWidth + 1, y - 2, x + barWidth + 2, y + 6, frame);
        if (lostAir > left) context.fill(x + (int) (barWidth * left), y, x + (int) (barWidth * lostAir), y + 4, Ui.fade(0xC0F0C0C8, alpha));
        if (left > 0f) {
            Ui.hGradient(context, x, y, x + barWidth * left, y + 4, Ui.fade(low ? 0xFF901828 : 0xFF5A5258, alpha * gasp), Ui.fade(low ? Ui.ACCENT : Ui.INK, alpha * gasp));
            // A bright edge where it ends.
            context.fill(x + (int) (barWidth * left) - 1, y, x + (int) (barWidth * left), y + 4, Ui.fade(0xFFFFFFFF, alpha * 0.8f));
        }
        // Notches every tenth, and a red one where it starts to get dangerous.
        for (int i = 1; i < 10; i++) context.fill(x + barWidth * i / 10, y + 3, x + barWidth * i / 10 + 1, y + 4, Ui.fade(0x50000000, alpha));
        context.fill(x + (int) (barWidth * WARNING), y - 1, x + (int) (barWidth * WARNING) + 1, y + 5, Ui.fade(0xA0E0283C, alpha));
        Ui.small(context, textRenderer, "AIR", x - 2, y - 9, Ui.fade(low ? Ui.ACCENT : Ui.MUTED, alpha * gasp), false);
        if (low) Ui.small(context, textRenderer, "Breathe", x + barWidth + 2 - (int) (textRenderer.getWidth("Breathe") * 0.75f), y - 9, Ui.fade(Ui.ACCENT, alpha * (gasp - 0.5f) * 2f), false);
        y += 2;
        for (int i = 0; i < keysNeeded; i++) {
            int dot = width / 2 - (keysNeeded - 1) * 4 + i * 8;
            Ui.diamond(context, dot, y + 12, Ui.fade(i < done ? Ui.ACCENT : 0x50FFFFFF, alpha));
        }
    }
}
