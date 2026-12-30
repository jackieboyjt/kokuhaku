package com.kokuhaku.client.ui;

import net.minecraft.client.gui.DrawContext;

/**
 * A rounded, see-through panel with a soft shadow under it. There's no
 * rounded rectangle in the game, so the corners are built a row at a time,
 * with the outermost pixel of each row part-faded so the curve isn't jagged.
 *
 * <pre>
 * Panel.draw(context, x, y, x + 200, y + 120, alpha);                  // the standard look
 * Panel.rounded(context, x, y, x + 40, y + 12, 3, 0x80000000);        // just the shape
 * </pre>
 */
public final class Panel {
    private Panel() {
    }

    /** The standard panel: shadow, dark translucent body, faint sheen on top, a hairline edge and a red line along the top. */
    public static void draw(DrawContext context, int left, int top, int right, int bottom, float alpha) {
        draw(context, left, top, right, bottom, Theme.RADIUS, alpha, Theme.BLOOD);
    }

    /** The same with your own rounding and accent colour (the top line), or accent 0 for none. */
    public static void draw(DrawContext context, int left, int top, int right, int bottom, int radius, float alpha, int accent) {
        if (alpha <= 0.01f) return;
        shadow(context, left, top, right, bottom, radius, alpha);
        // A hairline edge: the body is drawn one pixel in from it.
        rounded(context, left, top, right, bottom, radius, Theme.alpha(0x26FFFFFF, alpha));
        rounded(context, left + 1, top + 1, right - 1, bottom - 1, Math.max(0, radius - 1), Theme.alpha(0xE0140C10, alpha));
        // Darker towards the bottom, a sheen towards the top.
        int inner = Math.max(0, radius - 1);
        context.fillGradient(left + 1, top + 1 + inner, right - 1, bottom - 1 - inner, Theme.alpha(0x00000000, alpha), Theme.alpha(0x40000000, alpha));
        context.fillGradient(left + 1 + inner, top + 1, right - 1 - inner, top + Math.min(22, (bottom - top) / 3), Theme.alpha(0x14FFFFFF, alpha), 0x00FFFFFF);
        if (accent != 0) {
            com.kokuhaku.screen.Ui.fadeLine(context, left + radius, right - radius, top, Theme.alpha(accent, alpha));
        }
    }

    /** A soft shadow, a few rounded layers each a little bigger and fainter, dropped slightly. */
    public static void shadow(DrawContext context, int left, int top, int right, int bottom, int radius, float alpha) {
        for (int i = 6; i >= 1; i--) {
            int a = (int) ((0x30 - i * 5) * alpha);
            if (a <= 0) continue;
            rounded(context, left - i, top - i + 3, right + i, bottom + i + 3, radius + i, a << 24);
        }
    }

    /** A filled rectangle with rounded corners. */
    public static void rounded(DrawContext context, int left, int top, int right, int bottom, int radius, int color) {
        int w = right - left, h = bottom - top;
        if (w <= 0 || h <= 0) return;
        int r = Math.min(radius, Math.min(w, h) / 2);
        if (r <= 0) {
            context.fill(left, top, right, bottom, color);
            return;
        }
        context.fill(left, top + r, right, bottom - r, color);
        int alpha = color >>> 24, rgb = color & 0xFFFFFF;
        for (int i = 0; i < r; i++) {
            // How far in from the side the curve is on this row, measured at the row's middle.
            float dy = r - i - 0.5f;
            float inset = r - (float) Math.sqrt(Math.max(0f, r * r - dy * dy));
            int full = (int) Math.ceil(inset);
            float part = full - inset;
            int yTop = top + i, yBottom = bottom - 1 - i;
            context.fill(left + full, yTop, right - full, yTop + 1, color);
            context.fill(left + full, yBottom, right - full, yBottom + 1, color);
            if (full > 0 && part > 0.05f) {
                int edge = (int) (alpha * part) << 24 | rgb;
                context.fill(left + full - 1, yTop, left + full, yTop + 1, edge);
                context.fill(right - full, yTop, right - full + 1, yTop + 1, edge);
                context.fill(left + full - 1, yBottom, left + full, yBottom + 1, edge);
                context.fill(right - full, yBottom, right - full + 1, yBottom + 1, edge);
            }
        }
    }
}
