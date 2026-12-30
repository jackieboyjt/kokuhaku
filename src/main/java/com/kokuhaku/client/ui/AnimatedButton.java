package com.kokuhaku.client.ui;

import com.kokuhaku.screen.MenuButton;
import com.kokuhaku.screen.Ui;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.sound.SoundManager;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

/**
 * The v2 menu button. Like {@link MenuButton} it's just words, no box, but
 * alive: hovered, a red wash and a soft glow come up behind it and the words
 * slide over; pressed, it squashes for a moment and springs back; it can come
 * in after the others, fading and sliding in by its place in the list; and
 * picked out with the keyboard or a controller, a small red diamond pulses
 * beside it. It plays the kit's hover and click sounds where they exist.
 *
 * It's still a {@link MenuButton}, so the dev bot and anything else that
 * looks for those finds it, and its click box is exactly what it's given.
 *
 * <pre>
 * addDrawableChild(new AnimatedButton(x, y, 150, 20, Text.literal("Play Game"), b -> play())
 *         .entrance(0, 300));                         // first in the list, after 300 ms
 * </pre>
 */
public class AnimatedButton extends MenuButton {
    private static final int SLIDE = 6, ENTER_SLIDE = 18, ICON = 10;

    private final Anim.Follow hover = new Anim.Follow(0f, 13f);
    private long enterAt = 0L, enterMs = Theme.ENTER_MS;
    private long pressAt = Long.MIN_VALUE / 2;
    private Identifier icon = null;
    private String glyph = null;
    private boolean wasSelected = false, drawnOnce = false;

    public AnimatedButton(int x, int y, int width, int height, Text message, PressAction onPress) {
        super(x, y, width, height, message, onPress);
    }

    /** Comes in {@code index}-th in a list: after {@code delayMs}, then {@link Theme#STAGGER_MS} more for each before it. */
    public AnimatedButton entrance(int index, long delayMs) {
        return entrance(index, delayMs, Theme.STAGGER_MS);
    }

    public AnimatedButton entrance(int index, long delayMs, long staggerMs) {
        enterAt = Anim.now() + delayMs + index * staggerMs;
        return this;
    }

    /** Comes in at this moment on {@link Anim#now()}'s clock, over {@code ms}. */
    public AnimatedButton enterAt(long when, long ms) {
        enterAt = when;
        enterMs = Math.max(1, ms);
        return this;
    }

    /** Already in: no entrance. */
    public AnimatedButton noEntrance() {
        enterAt = 0L;
        return this;
    }

    /** A 10 by 10 picture before the words (the whole texture is drawn). */
    public AnimatedButton icon(Identifier texture) {
        this.icon = texture;
        return this;
    }

    /** A character or two before the words, in place of a picture: "\u2665", "+". */
    public AnimatedButton glyph(String glyph) {
        this.glyph = glyph;
        return this;
    }

    /** How far it's come in, 0 to 1. */
    public float entered() {
        if (enterAt == 0L) return 1f;
        return Ease.outCubic((Anim.now() - enterAt) / (float) enterMs);
    }

    @Override
    protected float shown() {
        return entered();
    }

    @Override
    protected float hovered() {
        return hover.get();
    }

    /** Far enough in to be seen, and so to be used: until then, clicks and keys go straight through it. */
    private boolean in() {
        return entered() > 0.6f;
    }

    @Override
    public boolean isMouseOver(double mouseX, double mouseY) {
        return in() && super.isMouseOver(mouseX, mouseY);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        return in() && super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        return in() && super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void onPress() {
        pressAt = Anim.now();
        super.onPress();
    }

    @Override
    public void playDownSound(SoundManager soundManager) {
        UiSounds.click(soundManager);
    }

    @Override
    protected void renderButton(DrawContext context, int mouseX, int mouseY, float delta) {
        float in = entered();
        float a = in * alpha;
        if (a <= 0.01f) {
            hover.update(0f);
            return;
        }
        boolean selected = active && in > 0.6f && isSelected();
        // Not on the first frame: a button that opens under the mouse shouldn't make a sound.
        if (selected && !wasSelected && drawnOnce) UiSounds.hover();
        wasSelected = selected;
        drawnOnce = true;
        float h = hover.update(selected ? 1f : 0f);
        float press = Ease.bump((Anim.now() - pressAt) / (float) Theme.PRESS_MS);
        boolean keyboard = isFocused() && !isHovered() && active;

        TextRenderer tr = MinecraftClient.getInstance().textRenderer;
        int lead = icon != null || glyph != null ? ICON + 4 : 0;
        int textWidth = tr.getWidth(getMessage());
        float x = getX() - (1f - in) * ENTER_SLIDE, y = getY();
        int bh = getHeight();
        var m = context.getMatrices();
        m.push();
        // Squashed from its left middle, so it presses in rather than shrinking away.
        m.translate(x, y + bh / 2f, 0);
        m.scale(1f + 0.03f * press, 1f - 0.16f * press, 1f);
        m.translate(0, -bh / 2f, 0);

        if (h > 0.01f) {
            int reach = Math.min(getWidth(), textWidth + lead + SLIDE + 30);
            Ui.glow(context, 12, bh / 2f, 18 + 22 * h, bh * 0.95f, Theme.alpha(0x34E0283C, h * a));
            Ui.hGradient(context, -3, 0, -3 + reach * (0.35f + 0.65f * h), bh, Theme.alpha(Theme.BLOOD_WASH, h * a), 0x00A01828);
            int bar = (int) (bh * Ease.outBack(h));
            bar = Math.min(bh, bar);
            context.fill(-3, (bh - bar) / 2, -2, (bh + bar) / 2, Theme.alpha(Theme.BLOOD, a));
        }
        if (keyboard) {
            float pulse = 0.55f + 0.45f * (float) Math.sin(Anim.now() / 160.0);
            Ui.diamond(context, -9, bh / 2, Theme.alpha(Theme.BLOOD, a * pulse));
        }
        int color = textColor(h);
        if (press > 0f) color = Theme.mix(color, 0xFFFFFFFF, press * 0.6f);
        int textX = Math.round(SLIDE * h) + lead, textY = (bh - 9) / 2;
        if (icon != null) {
            RenderSystem.enableBlend();
            RenderSystem.setShaderColor(1f, 1f, 1f, a);
            context.drawTexture(icon, Math.round(SLIDE * h), (bh - ICON) / 2, 0, 0, ICON, ICON, ICON, ICON);
            RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
        } else if (glyph != null) {
            context.drawTextWithShadow(tr, Text.literal(glyph), Math.round(SLIDE * h) + 1, textY, Theme.alpha(Theme.mix(Theme.FAINT, Theme.BLOOD, h), a));
        }
        context.drawTextWithShadow(tr, getMessage(), textX, textY, Theme.alpha(color, a));
        m.pop();
    }
}
