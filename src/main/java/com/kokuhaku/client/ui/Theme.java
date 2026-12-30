package com.kokuhaku.client.ui;

/**
 * The v2 menus' palette and spacing, in one place so every screen built from
 * the kit sits together: near-black ink, paper white, one blood red, and the
 * soft pinks that are hers. Colours are ARGB.
 */
public final class Theme {
    private Theme() {
    }

    // ---- Palette ----------------------------------------------------------------------------
    /** The deep dark behind everything, a breath off black with a little red in it. */
    public static final int INK = 0xFF0A0608, INK_SOFT = 0xFF140C10, INK_RAISED = 0xFF1C1216;
    /** Paper white for what you read, and the greys for what sits behind it. */
    public static final int PAPER = 0xFFF0EAEC, PAPER_DIM = 0xFFB0A8AC, MUTED = 0xFF8C7C80, FAINT = 0xFF5A5258, GONE = 0xFF4A4448;
    /** The red: hovered things, lines, anything that matters. The same red as {@code Ui.ACCENT}. */
    public static final int BLOOD = 0xFFE0283C, BLOOD_BRIGHT = 0xFFF0384C, BLOOD_DARK = 0xFF5A0A12, BLOOD_WASH = 0x60A01828;
    /** Hers: what she says, and anything she's touched. */
    public static final int HER = 0xFFF08098, HER_SOFT = 0xFFF2B4C4, HER_DEEP = 0xFFD87890;
    /** The candle in her room, for warm glows. */
    public static final int CANDLE = 0xFFFF8A3C;

    // ---- Spacing ----------------------------------------------------------------------------
    /** Gaps, small to large, in GUI pixels. */
    public static final int GAP_XS = 2, GAP_S = 4, GAP = 8, GAP_L = 14, GAP_XL = 24;
    /** Inside a panel. */
    public static final int PAD = 10;
    /** Corner rounding on panels. */
    public static final int RADIUS = 4;
    /** Standard menu button size, and the step from one to the next in a column. */
    public static final int BUTTON_W = 150, BUTTON_H = 20, BUTTON_STEP = 24;

    // ---- Text -------------------------------------------------------------------------------
    /** Text scales: the game's name, a screen's title, a heading, body, and the small print. */
    public static final float LOGO = 3f, TITLE = 2f, HEADING = 1.5f, BODY = 1f, SMALL = 0.75f;

    // ---- Timing -----------------------------------------------------------------------------
    /** How long the usual things take, in milliseconds. */
    public static final long ENTER_MS = 420, STAGGER_MS = 70, FADE_OUT_MS = 160, FADE_IN_MS = 240, PRESS_MS = 220;

    /** The same colour at a fraction of its alpha. Never quite zero, so text drawing doesn't treat it as opaque. */
    public static int alpha(int argb, float a) {
        int out = (int) (((argb >>> 24) & 0xFF) * Ease.clamp(a));
        return Math.max(4, out) << 24 | (argb & 0xFFFFFF);
    }

    public static int mix(int from, int to, float t) {
        t = Ease.clamp(t);
        int a = (int) (((from >>> 24) & 0xFF) + ((((to >>> 24) & 0xFF) - ((from >>> 24) & 0xFF)) * t));
        int r = (int) (((from >> 16) & 0xFF) + ((((to >> 16) & 0xFF) - ((from >> 16) & 0xFF)) * t));
        int g = (int) (((from >> 8) & 0xFF) + ((((to >> 8) & 0xFF) - ((from >> 8) & 0xFF)) * t));
        int b = (int) ((from & 0xFF) + (((to & 0xFF) - (from & 0xFF)) * t));
        return a << 24 | r << 16 | g << 8 | b;
    }
}
