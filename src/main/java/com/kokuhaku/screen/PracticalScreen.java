package com.kokuhaku.screen;

import com.kokuhaku.KokuhakuClient;
import com.kokuhaku.net.Net;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;

import java.util.Random;

/**
 * A practical: three steps, each the same idea. Hold to pour or to heat, and let
 * go with the level between the two lines. It keeps creeping for a moment after
 * you let go, so you have to stop early. Too much, and it's ruined.
 */
public class PracticalScreen extends Screen {
    private static final String[][] LAB = {{"Add the acid", "It fizzes up over the rim."}, {"Heat the flask", "The flask cracks."}, {"Drip in the indicator", "It's gone the wrong colour."}};
    private static final String[][] KITCHEN = {{"Pour in the stock", "It's all over the hob."}, {"Turn up the heat", "It's burnt to the pan."}, {"Add the seasoning", "Nobody could eat that."}};
    private static final int[] LAB_COLOURS = {0xFF58C8A0, 0xFFE08030, 0xFFB050D0}, KITCHEN_COLOURS = {0xFFC8A060, 0xFFE05030, 0xFFD8C040};
    private static final float[] RISE = {0.0085f, 0.0105f, 0.0125f, 0.015f}, BAND = {0.16f, 0.13f, 0.1f, 0.08f};
    private static final float CREEP = 0.04f, LOWEST = 0.35f, HIGHEST = 0.7f;
    private static final long RESULT_MS = 900;
    private static final int STEPS = 3, TALL = 110, WIDE = 50;

    private final String[][] steps;
    private final int[] colours;
    private final float rise, band;
    private final Random random = new Random();
    private int step = 0, done = 0;
    private float level = 0f, low, creep = 0f;
    private boolean holding = false, poured = false, sent = false, good = false;
    private long resultAt = 0;

    public PracticalScreen(boolean kitchen, int difficulty) {
        super(KokuhakuClient.menuText(kitchen ? "Home Economics" : "Science"));
        steps = kitchen ? KITCHEN : LAB;
        colours = kitchen ? KITCHEN_COLOURS : LAB_COLOURS;
        rise = RISE[difficulty];
        band = BAND[difficulty];
        nextStep();
    }

    private void nextStep() {
        level = 0f;
        creep = 0f;
        poured = false;
        resultAt = 0;
        low = LOWEST + random.nextFloat() * (HIGHEST - LOWEST);
    }

    private void stop() {
        if (!holding) return;
        holding = false;
        poured = true;
        creep = CREEP;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (!poured && resultAt == 0) holding = true;
        return true;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        stop();
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        // Space does what the mouse button does, for anyone playing from the keyboard.
        if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_SPACE) {
            if (!poured && resultAt == 0) holding = true;
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean keyReleased(int keyCode, int scanCode, int modifiers) {
        if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_SPACE) {
            stop();
            return true;
        }
        return super.keyReleased(keyCode, scanCode, modifiers);
    }

    @Override
    public void tick() {
        if (sent) return;
        if (resultAt != 0) {
            if (System.currentTimeMillis() - resultAt < RESULT_MS) return;
            step++;
            if (step >= STEPS) {
                sent = true;
                PacketByteBuf buf = PacketByteBufs.create();
                buf.writeVarInt(done);
                buf.writeVarInt(STEPS);
                ClientPlayNetworking.send(Net.PE_DONE, buf);
                close();
            } else {
                nextStep();
            }
            return;
        }
        if (holding) level += rise;
        if (creep > 0f) {
            float bit = Math.min(creep, rise * 0.5f);
            level += bit;
            creep -= bit;
        }
        boolean finished = poured && creep <= 0f, over = level >= 1f;
        if (finished || over) {
            holding = false;
            good = !over && level >= low && level <= low + band;
            if (good) done++;
            resultAt = System.currentTimeMillis();
            client.getSoundManager().play(PositionedSoundInstance.master(good ? SoundEvents.BLOCK_BREWING_STAND_BREW : SoundEvents.BLOCK_GLASS_BREAK, 1f, 0.5f));
        }
    }

    @Override
    public void removed() {
        client.options.hudHidden = false;
    }

    @Override
    protected void init() {
        client.options.hudHidden = true;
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
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        Ui.backdrop(context, this);
        int mid = width / 2, top = height / 2 - TALL / 2 + 6, bottom = top + TALL;
        int left = mid - WIDE / 2, right = mid + WIDE / 2;
        int shown = Math.min(step, STEPS - 1);
        Ui.panel(context, mid - 150, top - 46, mid + 150, bottom + 26, 1f);
        Ui.heading(context, textRenderer, title, mid, top - 38, 1.2f, 1f);
        context.drawCenteredTextWithShadow(textRenderer, KokuhakuClient.menuText("Step " + (shown + 1) + " of " + STEPS + ":  " + steps[shown][0]), mid, top - 18, Ui.INK);
        // The glass: dark inside, a pale rim, and a streak of light down one side.
        context.fillGradient(left, top, right, bottom, 0xFF1C161C, 0xFF0C080C);
        int surface = bottom - (int) (Math.min(1f, level) * TALL);
        int colour = colours[shown];
        if (surface < bottom) {
            context.fillGradient(left, surface, right, bottom, colour, Ui.lerpColor(colour, 0xFF000000, 0.45f));
            // The meniscus catches the light.
            context.fill(left, surface, right, surface + 1, Ui.lerpColor(colour, 0xFFFFFFFF, 0.55f));
        }
        // Where you've got to stop: a red-tinted band between two lines that run past the glass.
        int high = bottom - (int) ((low + band) * TALL), under = bottom - (int) (low * TALL);
        context.fill(left, high, right, under, 0x24E0283C);
        Ui.fadeLine(context, left - 14, right + 14, high, 0xE0E8E2E4);
        Ui.fadeLine(context, left - 14, right + 14, under, 0xE0E8E2E4);
        context.fill(left - 1, top, left, bottom + 1, 0x60E8E2E4);
        context.fill(right, top, right + 1, bottom + 1, 0x60E8E2E4);
        context.fill(left - 1, bottom, right + 1, bottom + 1, 0x90E8E2E4);
        context.fill(left + 3, top + 4, left + 5, bottom - 6, 0x22FFFFFF);
        // Scale marks up the side, every tenth.
        for (int i = 1; i < 10; i++) {
            int y = bottom - i * TALL / 10;
            context.fill(right - (i % 5 == 0 ? 8 : 4), y, right, y + 1, 0x40E8E2E4);
        }
        String say = resultAt != 0 ? (good ? "Just right." : steps[shown][1]) : "Hold the mouse button or Space. Let go early: it keeps creeping up.";
        float said = resultAt != 0 ? Ui.easeOut(Ui.progress(resultAt, 250)) : 1f;
        int sayColour = resultAt != 0 && !good ? Ui.ACCENT : resultAt != 0 ? 0xFFF2D6DA : Ui.SOFT;
        if (resultAt != 0) context.drawCenteredTextWithShadow(textRenderer, KokuhakuClient.menuText(say), mid, bottom + 10, Ui.fade(sayColour, said));
        else Ui.small(context, textRenderer, say, mid, bottom + 11, sayColour, true);
    }
}
