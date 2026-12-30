package com.kokuhaku.screen;

import com.kokuhaku.KokuhakuClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.text.Text;
import org.joml.Matrix4f;

/**
 * The look every menu shares: ink-dark panels with a thin red line along the
 * top, a soft shadow under them, and a dark edge round the screen. Kept in one
 * place so the dialogue box, the bag and the settings all feel like the same
 * game rather than a dozen separate screens.
 */
public final class Ui {
    /** The red that runs through everything: names, hovered buttons, the line on a panel. */
    public static final int ACCENT = 0xFFE0283C;
    public static final int INK = 0xFFE8E2E4, SOFT = 0xFFB0A8AC, MUTED = 0xFF8C7C80, FAINT = 0xFF5A5258;
    private static final int PANEL_TOP = 0x120C10, PANEL_BOTTOM = 0x060406;

    private Ui() {
    }

    /** Fast at first, then settling: how things slide and fade in. */
    public static float easeOut(float t) {
        t = Math.max(0f, Math.min(1f, t));
        float u = 1f - t;
        return 1f - u * u * u;
    }

    /** Slow at both ends, for anything that drifts. */
    public static float easeInOut(float t) {
        t = Math.max(0f, Math.min(1f, t));
        return t * t * (3f - 2f * t);
    }

    /** How far through something that started at {@code since} and lasts {@code ms}, from 0 to 1. */
    public static float progress(long since, long ms) {
        if (ms <= 0) return 1f;
        return Math.max(0f, Math.min(1f, (System.currentTimeMillis() - since) / (float) ms));
    }

    /** The same colour with its alpha multiplied, never so faint the text renderer treats it as opaque. */
    public static int fade(int argb, float alpha) {
        int a = (int) (((argb >>> 24) & 0xFF) * Math.max(0f, Math.min(1f, alpha)));
        return Math.max(4, a) << 24 | (argb & 0xFFFFFF);
    }

    public static int lerpColor(int from, int to, float t) {
        t = Math.max(0f, Math.min(1f, t));
        int a = (int) (((from >>> 24) & 0xFF) + ((((to >>> 24) & 0xFF) - ((from >>> 24) & 0xFF)) * t));
        int r = (int) (((from >> 16) & 0xFF) + ((((to >> 16) & 0xFF) - ((from >> 16) & 0xFF)) * t));
        int g = (int) (((from >> 8) & 0xFF) + ((((to >> 8) & 0xFF) - ((from >> 8) & 0xFF)) * t));
        int b = (int) ((from & 0xFF) + (((to & 0xFF) - (from & 0xFF)) * t));
        return a << 24 | r << 16 | g << 8 | b;
    }

    // ---- Raw shapes -------------------------------------------------------------------------

    /**
     * One four-cornered shape, each corner its own colour. The GUI layer culls
     * back faces, so the corners are put in the same turning order DrawContext.fill uses.
     */
    public static void quad(DrawContext context, float x1, float y1, int c1, float x2, float y2, int c2,
                             float x3, float y3, int c3, float x4, float y4, int c4) {
        float cross = (x2 - x1) * (y3 - y1) - (y2 - y1) * (x3 - x1);
        if (cross > 0) {
            float tx = x2, ty = y2;
            int tc = c2;
            x2 = x4;
            y2 = y4;
            c2 = c4;
            x4 = tx;
            y4 = ty;
            c4 = tc;
        }
        Matrix4f m = context.getMatrices().peek().getPositionMatrix();
        VertexConsumer v = context.getVertexConsumers().getBuffer(RenderLayer.getGui());
        vertex(v, m, x1, y1, c1);
        vertex(v, m, x2, y2, c2);
        vertex(v, m, x3, y3, c3);
        vertex(v, m, x4, y4, c4);
    }

    private static void vertex(VertexConsumer v, Matrix4f m, float x, float y, int c) {
        v.vertex(m, x, y, 0f).color((c >> 16) & 0xFF, (c >> 8) & 0xFF, c & 0xFF, (c >>> 24) & 0xFF).next();
    }

    /** Left-to-right gradient. DrawContext only does top-to-bottom. */
    public static void hGradient(DrawContext context, float x1, float y1, float x2, float y2, int left, int right) {
        quad(context, x1, y1, left, x1, y2, left, x2, y2, right, x2, y1, right);
        context.draw();
    }

    /** A one-pixel line that's strongest in the middle and fades out at both ends. */
    public static void fadeLine(DrawContext context, float x1, float x2, float y, int color) {
        float mid = (x1 + x2) / 2f;
        int clear = color & 0xFFFFFF;
        quad(context, x1, y, clear, x1, y + 1, clear, mid, y + 1, color, mid, y, color);
        quad(context, mid, y, color, mid, y + 1, color, x2, y + 1, clear, x2, y, clear);
        context.draw();
    }

    /** The same line, but strong at the left and gone by the right: an underline that trails off. */
    public static void trailLine(DrawContext context, float x1, float x2, float y, int color) {
        hGradient(context, x1, y, x2, y + 1, color, color & 0xFFFFFF);
    }

    /**
     * A soft oval of light (or dark), solid in the middle and gone at the edge.
     * Drawn as a ring of thin slices round the centre.
     */
    public static void glow(DrawContext context, float cx, float cy, float rx, float ry, int color) {
        int clear = color & 0xFFFFFF;
        int slices = 40;
        for (int i = 0; i < slices; i++) {
            double a0 = Math.PI * 2 * i / slices, a1 = Math.PI * 2 * (i + 1) / slices;
            float x0 = cx + (float) Math.cos(a0) * rx, y0 = cy + (float) Math.sin(a0) * ry;
            float x1 = cx + (float) Math.cos(a1) * rx, y1 = cy + (float) Math.sin(a1) * ry;
            // A thin wedge from a hair off the centre: a quad with two corners on the exact same point
            // gets dropped in some places (over the world, with the renderer mods in).
            float ix0 = cx + (float) Math.cos(a0) * 0.5f, iy0 = cy + (float) Math.sin(a0) * 0.5f;
            float ix1 = cx + (float) Math.cos(a1) * 0.5f, iy1 = cy + (float) Math.sin(a1) * 0.5f;
            quad(context, ix0, iy0, color, x0, y0, clear, x1, y1, clear, ix1, iy1, color);
        }
        context.draw();
    }

    /**
     * Darkens the edges of the screen and leaves the middle alone, the way an
     * old lens does. It pulls the eye in and makes everything feel closer.
     */
    public static void vignette(DrawContext context, int width, int height, float strength) {
        vignette(context, width, height, strength, 0);
    }

    /** The same, in a colour: {@code rgb} with no alpha, say a dark red for when you're hurt. */
    public static void vignette(DrawContext context, int width, int height, float strength, int rgb) {
        int dark = (int) (Math.max(0f, Math.min(1f, strength)) * 255) << 24 | (rgb & 0xFFFFFF);
        int clear = rgb & 0xFFFFFF;
        float cx = width / 2f, cy = height / 2f;
        float innerX = width * 0.36f, innerY = height * 0.30f;
        float outerX = width * 0.78f, outerY = height * 0.80f;
        int slices = 48;
        for (int i = 0; i < slices; i++) {
            double a0 = Math.PI * 2 * i / slices, a1 = Math.PI * 2 * (i + 1) / slices;
            float c0 = (float) Math.cos(a0), s0 = (float) Math.sin(a0), c1 = (float) Math.cos(a1), s1 = (float) Math.sin(a1);
            quad(context, cx + c0 * innerX, cy + s0 * innerY, clear, cx + c0 * outerX, cy + s0 * outerY, dark,
                    cx + c1 * outerX, cy + s1 * outerY, dark, cx + c1 * innerX, cy + s1 * innerY, clear);
        }
        context.draw();
    }

    // ---- Composed pieces --------------------------------------------------------------------

    /**
     * What goes behind a menu: the scene darkened, darker still at the top and
     * bottom and round the edges. {@code alpha} lets it fade in when the screen opens.
     */
    public static void backdrop(DrawContext context, int width, int height, float alpha) {
        int top = fade(0xD0060407, alpha), middle = fade(0xB00A0609, alpha), bottom = fade(0xE0040305, alpha);
        context.fillGradient(0, 0, width, height / 2, top, middle);
        context.fillGradient(0, height / 2, width, height, middle, bottom);
        vignette(context, width, height, 0.55f * alpha);
    }

    private static Object backdropOwner = null;
    private static long ownerSince = 0L, backdropDrawn = 0L;
    private static final long BACKDROP_IN_MS = 240, HANDOVER_MS = 150;

    /**
     * How far this screen's backdrop has faded in. Going from one menu to
     * another there's no fade, since the dark was already there; coming from the
     * game or the title it eases in.
     */
    private static float opening(Object owner) {
        long now = System.currentTimeMillis();
        if (owner != backdropOwner) {
            ownerSince = now - backdropDrawn < HANDOVER_MS ? now - BACKDROP_IN_MS : now;
            backdropOwner = owner;
        }
        backdropDrawn = now;
        return easeOut((now - ownerSince) / (float) BACKDROP_IN_MS);
    }

    /** The backdrop for a menu screen, fading in the first time that screen's drawn. */
    public static void backdrop(DrawContext context, net.minecraft.client.gui.screen.Screen screen) {
        // A screen that's still rising (Motion) is drawn a little low; the dark behind it isn't.
        float off = Motion.offset(screen);
        context.getMatrices().push();
        context.getMatrices().translate(0, -off, 0);
        backdrop(context, screen.width, screen.height, opening(screen));
        context.getMatrices().pop();
    }

    /**
     * For a screen with no backdrop of its own (the title): if a menu's dark
     * was up a moment ago, it lifts gently instead of vanishing in a frame.
     */
    public static void lifting(DrawContext context, net.minecraft.client.gui.screen.Screen screen) {
        long now = System.currentTimeMillis();
        if (screen != backdropOwner) {
            ownerSince = now - backdropDrawn < HANDOVER_MS ? now : 0L;
            backdropOwner = screen;
        }
        float left = 1f - (now - ownerSince) / (float) BACKDROP_IN_MS;
        if (left <= 0f) return;
        context.fill(0, 0, screen.width, screen.height, (int) (left * left * 0xB0) << 24);
    }

    /** A blurred shadow: a few slightly larger, fainter rectangles under the panel. */
    public static void shadow(DrawContext context, int left, int top, int right, int bottom, float alpha) {
        for (int i = 1; i <= 4; i++) {
            int a = (int) ((0x26 - i * 5) * alpha);
            if (a <= 0) continue;
            context.fill(left - i, top - i + 2, right + i, bottom + i + 2, a << 24);
        }
    }

    /**
     * An ink-dark panel: soft shadow, a gradient from near-black to black, a
     * hairline frame and the red line along the top that fades at its ends.
     */
    public static void panel(DrawContext context, int left, int top, int right, int bottom, float alpha) {
        shadow(context, left, top, right, bottom, alpha);
        context.fillGradient(left, top, right, bottom, fade(0xE6000000 | PANEL_TOP, alpha), fade(0xF0000000 | PANEL_BOTTOM, alpha));
        // A faint sheen on the top third, as though the light's from above.
        context.fillGradient(left, top, right, top + Math.min(24, (bottom - top) / 3), fade(0x10FFFFFF, alpha), 0x00FFFFFF);
        int frame = fade(0x1CFFFFFF, alpha);
        context.fill(left, top, left + 1, bottom, frame);
        context.fill(right - 1, top, right, bottom, frame);
        context.fill(left, bottom - 1, right, bottom, frame);
        fadeLine(context, left, right, top, fade(ACCENT, alpha));
        // Little corner ticks, like registration marks on a printed page.
        int tick = fade(0x90E0283C, alpha);
        context.fill(left, top, left + 1, top + 4, tick);
        context.fill(right - 1, top, right, top + 4, tick);
    }

    /**
     * A screen's title: larger, centred, with a red diamond either side and a
     * line under it that fades at the ends.
     */
    public static void heading(DrawContext context, TextRenderer tr, Text title, int centerX, int y, float scale, float alpha) {
        var m = context.getMatrices();
        m.push();
        m.translate(centerX, y, 0);
        m.scale(scale, scale, 1f);
        context.drawCenteredTextWithShadow(tr, title, 0, 0, fade(INK, alpha));
        m.pop();
        int half = (int) (tr.getWidth(title) * scale / 2f);
        int lineY = y + (int) (10 * scale) + 3;
        fadeLine(context, centerX - half - 24, centerX + half + 24, lineY, fade(0xC0E0283C, alpha));
        diamond(context, centerX - half - 12, y + (int) (4 * scale), fade(ACCENT, alpha));
        diamond(context, centerX + half + 11, y + (int) (4 * scale), fade(ACCENT, alpha));
    }

    /** A small diamond, five pixels across, centred on x, y. */
    public static void diamond(DrawContext context, int x, int y, int color) {
        context.fill(x, y - 2, x + 1, y + 3, color);
        context.fill(x - 1, y - 1, x + 2, y + 2, color);
        context.fill(x - 2, y, x + 3, y + 1, color);
    }

    /** Smaller text for hints and footers, so they sit back behind what matters. */
    public static void small(DrawContext context, TextRenderer tr, String text, int x, int y, int color, boolean centred) {
        Text t = KokuhakuClient.menuText(text);
        float s = 0.75f;
        var m = context.getMatrices();
        m.push();
        m.translate(centred ? x - tr.getWidth(t) * s / 2f : x, y, 0);
        m.scale(s, s, 1f);
        context.drawTextWithShadow(tr, t, 0, 0, color);
        m.pop();
    }
}
