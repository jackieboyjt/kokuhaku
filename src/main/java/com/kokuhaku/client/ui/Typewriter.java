package com.kokuhaku.client.ui;

import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.Style;
import net.minecraft.text.Text;

/**
 * Text that types itself out a letter at a time on the real clock, pausing a
 * moment on commas and full stops the way someone writing would, with a thin
 * red caret that blinks once it's finished.
 *
 * <pre>
 * Typewriter note = new Typewriter("someone left a note in your locker").start(1400);
 * note.draw(context, textRenderer, x, y, Theme.PAPER_DIM);
 * </pre>
 */
public final class Typewriter {
    private final String text;
    private long msPerLetter = 45;
    private long startAt = Long.MAX_VALUE;
    private Style style = Style.EMPTY;
    private boolean caret = true;
    /** Each letter's moment, counted from the start, so the pauses add up. */
    private long[] at;

    public Typewriter(String text) {
        this.text = text;
        timings();
    }

    /** Starts typing after {@code delayMs}. */
    public Typewriter start(long delayMs) {
        startAt = Anim.now() + delayMs;
        return this;
    }

    /** Already typed out, no animation. */
    public Typewriter finished() {
        startAt = Long.MIN_VALUE / 2;
        return this;
    }

    public Typewriter speed(long msPerLetter) {
        this.msPerLetter = Math.max(1, msPerLetter);
        timings();
        return this;
    }

    public Typewriter style(Style style) {
        this.style = style;
        return this;
    }

    public Typewriter caret(boolean caret) {
        this.caret = caret;
        return this;
    }

    private void timings() {
        at = new long[text.length()];
        long t = 0;
        for (int i = 0; i < text.length(); i++) {
            at[i] = t;
            char c = text.charAt(i);
            t += msPerLetter;
            if (c == ',' || c == ';') t += msPerLetter * 4;
            else if (c == '.' || c == '?' || c == '!') t += msPerLetter * 8;
        }
    }

    /** How many letters are showing. */
    public int letters() {
        long since = Anim.now() - startAt;
        if (since < 0) return 0;
        int n = 0;
        while (n < at.length && at[n] <= since) n++;
        return n;
    }

    public boolean done() {
        return letters() >= text.length();
    }

    public String visible() {
        return text.substring(0, letters());
    }

    /** Draws what's typed so far. Returns the width drawn. */
    public int draw(DrawContext context, TextRenderer tr, int x, int y, int color) {
        int n = letters();
        if (n <= 0) return 0;
        Text shown = Text.literal(text.substring(0, n)).setStyle(style);
        context.drawTextWithShadow(tr, shown, x, y, color);
        int w = tr.getWidth(shown);
        if (caret && (n < text.length() || (Anim.now() / 500) % 2 == 0)) {
            context.fill(x + w + 1, y, x + w + 2, y + 9, Theme.alpha(0xA0E0283C, ((color >>> 24) & 0xFF) / 255f));
        }
        return w;
    }
}
