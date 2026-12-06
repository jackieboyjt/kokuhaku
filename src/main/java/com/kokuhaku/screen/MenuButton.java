package com.kokuhaku.screen;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

/**
 * A menu button with no box: just the text. Hovered, a thin red bar grows at
 * its left, a red wash fades in behind the words and they slide over a little.
 * It eases in and out rather than snapping, so running the mouse down a list
 * leaves a short trail behind it. Its size and position are exactly what it's
 * given, so nothing that clicks or lines up with a button moves.
 */
public class MenuButton extends ButtonWidget {
    /** How quickly the hover comes and goes, in full swings a second. */
    private static final float HOVER_SPEED = 7f;
    private static final int SLIDE = 5;

    private float hover = 0f;
    private long lastFrame = 0L;
    /** When it should appear, for menus that bring their buttons in one after another. 0 is straight away. */
    private long appearAt = 0L;
    private static final long APPEAR_MS = 380;

    public MenuButton(int x, int y, int width, int height, Text message, PressAction onPress) {
        super(x, y, width, height, message, onPress, DEFAULT_NARRATION_SUPPLIER);
    }

    /** It fades and slides in from this moment on, rather than being there already. */
    public MenuButton appearAt(long when) {
        this.appearAt = when;
        return this;
    }

    /** How hovered it looks right now, eased: 0 not at all, 1 fully. */
    protected float hovered() {
        return Ui.easeOut(hover);
    }

    /** How far it's come in, 0 to 1. */
    protected float shown() {
        if (appearAt == 0L) return 1f;
        return Ui.easeOut(Ui.progress(appearAt, APPEAR_MS));
    }

    /** Moves the hover towards where it should be. Subclasses that draw themselves call it once a frame. */
    protected void step() {
        long now = System.nanoTime();
        float dt = lastFrame == 0L ? 0f : Math.min(0.1f, (now - lastFrame) / 1e9f);
        lastFrame = now;
        float target = isSelected() && active ? 1f : 0f;
        hover = target > hover ? Math.min(target, hover + dt * HOVER_SPEED) : Math.max(target, hover - dt * HOVER_SPEED * 0.8f);
    }

    /** Text colour for its state: dim when it can't be pressed, red when it's under the mouse. */
    protected int textColor(float h) {
        if (!active) return 0xFF4A4448;
        return Ui.lerpColor(0xFFD8D0D4, 0xFFF0384C, h);
    }

    @Override
    protected void renderButton(DrawContext context, int mouseX, int mouseY, float delta) {
        step();
        float in = shown();
        if (in <= 0.01f) return;
        TextRenderer tr = MinecraftClient.getInstance().textRenderer;
        float h = hovered();
        int textWidth = tr.getWidth(getMessage());
        int x = getX() - (int) ((1f - in) * 8), y = getY();
        if (h > 0.01f) {
            // The wash only reaches a little past the words, however wide the button is.
            int reach = Math.min(getWidth(), textWidth + SLIDE + 26);
            Ui.hGradient(context, x - 3, y, x - 3 + reach * (0.4f + 0.6f * h), y + getHeight(),
                    Ui.fade(0x60A01828, h * in), 0x00A01828);
            int bar = (int) (getHeight() * h);
            context.fill(x - 3, y + (getHeight() - bar) / 2, x - 2, y + (getHeight() + bar) / 2, Ui.fade(Ui.ACCENT, in));
        }
        int textY = y + (getHeight() - 9) / 2;
        int textX = x + Math.round(SLIDE * h);
        context.drawTextWithShadow(tr, getMessage(), textX, textY, Ui.fade(textColor(h), in));
    }
}
