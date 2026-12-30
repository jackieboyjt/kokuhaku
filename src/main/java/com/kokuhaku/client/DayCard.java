package com.kokuhaku.client;

import com.kokuhaku.KokuhakuClient;
import com.kokuhaku.ModSounds;
import com.kokuhaku.client.fx.ScreenFx;
import com.kokuhaku.client.ui.Ease;
import com.kokuhaku.client.ui.Theme;
import com.kokuhaku.screen.Ui;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.sound.SoundEvent;
import net.minecraft.text.Text;

/**
 * The morning's card, and the bigger one when a week turns. Two announcement styles of their own (game.Scenes
 * sends them): DAY, the day's number across the top as you get up, its line typed under it; and CHAPTER, the
 * room going dim for the week's name, and what it means typed under it in her colour, with a sting that gets
 * worse as the month goes on.
 */
public final class DayCard {
    /** Announcement styles: 0 is the plain one and 1 the black-out after work. */
    public static final int DAY = 2, CHAPTER = 3;
    private static final long DAY_MS = 5200, CHAPTER_MS = 7000;
    /** The card the sound's been played for, so it plays once. */
    private static ClientRun.Announcement sounded;
    /** The card's lines laid out once, when they change, not again every frame: the title a letter at a time, and the line under it wrapped. */
    private static String spacedFor, typedFor;
    private static Text[] spacedChars;
    private static int[] spacedWidths, typedWidths;
    private static int spacedWidth, typedWrap;
    private static final java.util.List<String> typedParts = new java.util.ArrayList<>();

    private DayCard() {
    }

    public static long duration(int style) {
        return style == CHAPTER ? CHAPTER_MS : DAY_MS;
    }

    /** Draws the card if it's one of these: true if it was. p is 0..1 through it. */
    public static boolean render(DrawContext context, TextRenderer tr, int w, int h, ClientRun.Announcement a, float p) {
        if (a.style() != DAY && a.style() != CHAPTER) return false;
        if (sounded != a) {
            sounded = a;
            sound(a.style(), cardDay(a));
        }
        long ms = (long) (p * duration(a.style()));
        if (a.style() == DAY) day(context, tr, w, a, p, ms);
        else chapter(context, tr, w, h, a, p, ms);
        return true;
    }

    /** In quickly, out slowly. */
    private static float envelope(float p, float in, float out) {
        return Ease.outCubic(p / in) * (1f - Ease.inOutSine((p - (1f - out)) / out));
    }

    private static void day(DrawContext context, TextRenderer tr, int w, ClientRun.Announcement a, float p, long ms) {
        float alpha = envelope(p, 0.12f, 0.24f);
        if (alpha <= 0.02f) return;
        // A shade behind it, from the top, so it reads over a bright morning.
        context.fillGradient(0, 0, w, 96, (int) (alpha * 0x90) << 24, 0);
        float settle = Ease.outExpo(ms / 1500f);
        int bottom = spaced(context, tr, a.title(), w / 2f, 18, 3f, 3.5f * (1f - settle), Theme.PAPER, alpha);
        // The red line draws itself outwards from the middle.
        float half = (tr.getWidth(KokuhakuClient.menuText(a.title())) * 1.6f + 30) * Ease.outCubic((ms - 250) / 900f);
        if (half > 1f) Ui.fadeLine(context, w / 2f - half, w / 2f + half, bottom + 5, (int) (alpha * 0xC0) << 24 | (Theme.BLOOD & 0xFFFFFF));
        boolean last = a.subtitle().contains("Last day");
        typed(context, tr, a.subtitle(), w, bottom + 13, ms - 500, 42, last ? Theme.BLOOD_BRIGHT : Theme.PAPER_DIM, alpha);
    }

    private static void chapter(DrawContext context, TextRenderer tr, int w, int h, ClientRun.Announcement a, float p, long ms) {
        float alpha = envelope(p, 0.14f, 0.26f);
        if (alpha <= 0.02f) return;
        context.fill(0, 0, w, h, (int) (alpha * 0.62f * 255) << 24);
        Ui.vignette(context, w, h, 0.8f * alpha);
        float settle = Ease.outExpo(ms / 2200f);
        int top = h / 2 - 28;
        int bottom = spaced(context, tr, a.title(), w / 2f, top, 2.5f, 5f * (1f - settle), Theme.PAPER, alpha);
        float half = (tr.getWidth(KokuhakuClient.menuText(a.title())) * 1.5f + 40) * Ease.inOutSine((ms - 500) / 1600f);
        if (half > 1f) Ui.fadeLine(context, w / 2f - half, w / 2f + half, bottom + 6, (int) (alpha * 0xD0) << 24 | (Theme.BLOOD & 0xFFFFFF));
        typed(context, tr, a.subtitle(), w, bottom + 16, ms - 1300, 26, Theme.BLOOD_BRIGHT, alpha);
    }

    /** A line, scaled and letter-spaced, centred on x; returns the y just under it. */
    private static int spaced(DrawContext context, TextRenderer tr, String text, float x, int y, float scale, float spread, int rgb, float alpha) {
        int a8 = (int) (alpha * 255);
        if (a8 < 6 || text.isEmpty()) return y + Math.round(9 * scale);
        if (!text.equals(spacedFor)) {
            spacedFor = text;
            spacedChars = new Text[text.length()];
            spacedWidths = new int[text.length()];
            spacedWidth = 0;
            for (int i = 0; i < text.length(); i++) {
                spacedChars[i] = KokuhakuClient.menuText(text.substring(i, i + 1));
                spacedWidths[i] = tr.getWidth(spacedChars[i]);
                spacedWidth += spacedWidths[i];
            }
        }
        var m = context.getMatrices();
        m.push();
        m.translate(x, y, 0);
        m.scale(scale, scale, 1f);
        float at = -(spacedWidth + spread * (text.length() - 1)) / 2f;
        for (int i = 0; i < text.length(); i++) {
            context.drawTextWithShadow(tr, spacedChars[i], Math.round(at), 0, a8 << 24 | (rgb & 0xFFFFFF));
            at += spacedWidths[i] + spread;
        }
        m.pop();
        return y + Math.round(9 * scale);
    }

    /** Typed out from ms 0, centred and wrapped as it'll end, so nothing jumps. */
    private static void typed(DrawContext context, TextRenderer tr, String text, int w, int y, long ms, double cps, int rgb, float alpha) {
        int a8 = (int) (alpha * 255);
        if (ms <= 0 || a8 < 6 || text.isEmpty()) return;
        int left = (int) Math.min(text.length(), ms * cps / 1000.0);
        int wrap = Math.max(160, Math.min(w - 60, 380));
        if (!text.equals(typedFor) || wrap != typedWrap) {
            typedFor = text;
            typedWrap = wrap;
            typedParts.clear();
            for (var part : tr.getTextHandler().wrapLines(KokuhakuClient.menuText(text), wrap, net.minecraft.text.Style.EMPTY)) typedParts.add(part.getString());
            typedWidths = new int[typedParts.size()];
            for (int i = 0; i < typedWidths.length; i++) typedWidths[i] = tr.getWidth(KokuhakuClient.menuText(typedParts.get(i)));
        }
        for (int i = 0; i < typedParts.size(); i++) {
            String whole = typedParts.get(i);
            if (left <= 0) break;
            String shown = whole.substring(0, Math.min(whole.length(), left));
            left -= whole.length();
            int x = w / 2 - typedWidths[i] / 2;
            context.drawTextWithShadow(tr, KokuhakuClient.menuText(shown), x, y, a8 << 24 | (rgb & 0xFFFFFF));
            y += 11;
        }
    }

    /**
     * A page turned for the day; for a week, a sting that gets harder as the month goes on: the low rumble at the
     * start, a short sting in the middle weeks, and the full one at the end. Calm keeps to the rumble.
     */
    private static void sound(int style, int day) {
        boolean calm = ScreenFx.scares() == GameSettings.Scares.CALM;
        if (style == DAY) {
            play("ui_page", 0.45f, 0.75f);
            if (day >= 22 && !calm) play("heartbeat_slow", 0.3f, 0.9f);
            return;
        }
        float loud = 0.55f + 0.45f * ScreenFx.intensity();
        if (day <= 1 || calm) play("rumble_sub", 0.6f * loud, 0.8f);
        else if (day < 22) play("sting_short", 0.7f * loud, 0.85f);
        else {
            play("sting_slam", 0.8f * loud, 0.8f);
            play("heartbeat_slow", 0.45f, 0.85f);
        }
    }

    /** Which day the card is for, from the card itself, so its sound goes with its title even before the day's caught up here. */
    private static int cardDay(ClientRun.Announcement a) {
        String title = a.title();
        if (a.style() == DAY && title.startsWith("Day ")) {
            try {
                return Integer.parseInt(title.substring(4).trim());
            } catch (NumberFormatException ignored) {
            }
        } else if (a.style() == CHAPTER) {
            // The first day of each week's chapter (game.RunManager.CHAPTERS).
            String[] weeks = {"First", "Second", "Third", "Fourth", "Last"};
            for (int i = 0; i < weeks.length; i++) if (title.contains(weeks[i])) return i * 7 + 1;
        }
        return ClientRun.day;
    }

    private static void play(String name, float volume, float pitch) {
        SoundEvent e = ModSounds.v2(name);
        if (e != null) MinecraftClient.getInstance().getSoundManager().play(PositionedSoundInstance.master(e, pitch, Math.min(1f, volume)));
    }
}
