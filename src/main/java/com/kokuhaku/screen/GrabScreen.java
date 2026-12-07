package com.kokuhaku.screen;

import com.kokuhaku.KokuhakuClient;
import com.kokuhaku.client.ArmView;
import com.kokuhaku.client.Cutscene;
import com.kokuhaku.client.StudentSkins;
import com.kokuhaku.client.DevShots;
import com.kokuhaku.net.Net;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * Held from behind. Two black sleeves round your chest and a hand coming up
 * over your mouth, and that's all you ever see of her. The letters come up one
 * at a time; every right one buys you air, every wrong one costs you it.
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
    private final int keysNeeded;
    private final float drainPerMs;
    private final long opened = System.currentTimeMillis();
    private float air = 1f;
    private int done = 0, letter;
    private long last = opened, flash = 0, nextGasp = 0, nextAuto = 0;
    private boolean over = false, wrong = false;
    /** The one you can't win. */
    private final boolean hopeless;
    private long eyesClosing = 0;
    /** When the struggle stopped, either way: the letter and the bar fade instead of vanishing. */
    private long overAt = 0;
    private int shots = 0;
    /** What each key says on this keyboard, so AZERTY players are asked for the key they can see. */
    private final String[] labels = new String[KEYS.length];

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
        if (now > nextGasp) {
            nextGasp = now + 420 + (long) (air * 500);
            client.getSoundManager().play(PositionedSoundInstance.master(SoundEvents.ENTITY_WARDEN_HEARTBEAT, 1f + (1f - air) * 0.4f, 0.9f));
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

    /** A real arm, gone black: you can see how she's holding you, and nothing about who she is. */
    private void arm(DrawContext context, float tipX, float tipY, float degrees, float jitter) {
        float x = tipX + (random.nextFloat() - 0.5f) * jitter, y = tipY + (random.nextFloat() - 0.5f) * jitter;
        ArmView.draw(context, StudentSkins.texture(0), true, x, y, degrees, height * ARM_LENGTH, BLACK);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        long now = System.currentTimeMillis();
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
        int barWidth = 160, x = width / 2 - barWidth / 2, y = (int) (height * 0.4f) + 28;
        float left = Math.max(0f, air);
        context.fill(x - 1, y - 1, x + barWidth + 1, y + 4, Ui.fade(0xA0000000, alpha));
        if (left > 0f) {
            boolean low = air < WARNING;
            Ui.hGradient(context, x, y, x + barWidth * left, y + 3, Ui.fade(low ? 0xFF901828 : 0xFF6A6266, alpha), Ui.fade(low ? Ui.ACCENT : Ui.INK, alpha));
        }
        Ui.small(context, textRenderer, "air", x - 14, y - 1, Ui.fade(air < WARNING ? Ui.ACCENT : Ui.MUTED, alpha), false);
        for (int i = 0; i < keysNeeded; i++) {
            int dot = width / 2 - (keysNeeded - 1) * 4 + i * 8;
            Ui.diamond(context, dot, y + 12, Ui.fade(i < done ? Ui.ACCENT : 0x50FFFFFF, alpha));
        }
    }
}
