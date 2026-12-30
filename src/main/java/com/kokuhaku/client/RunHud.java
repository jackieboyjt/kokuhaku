package com.kokuhaku.client;

import com.kokuhaku.KokuhakuClient;
import com.kokuhaku.client.ui.Ease;
import com.kokuhaku.client.ui.Theme;
import com.kokuhaku.game.Schedule;
import com.kokuhaku.screen.Ui;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;

import java.util.List;

/**
 * Everything over the game while you play: the clock, the money and what you're
 * carrying in the corners, the day's orders, the dark that closes in as the month
 * goes on, the chase clock and her patience, and the titles across the top.
 *
 * Nothing on it jumps. Numbers count to their new value, things fade in and out,
 * the dark at the edges breathes, and a title comes down into place and drifts
 * away. It all fades up when you come back to the game from a menu.
 */
public final class RunHud {
    private static final int ARROW_ABOVE = 64, ARROW_SIZE = 8, ARRIVED = 5;
    private static final int PULSE_FROM = 40, BEAT_FROM = 50, TEMPER_WARNING = 60, CLOCK_WIDTH = 130;
    /** Developer testing only (KOKUHAKU_STAGE=v2hud): the dread, the chase clock and her patience run through their range on their own. */
    private static final boolean DEMO = "v2hud".equals(System.getenv("KOKUHAKU_STAGE"));

    private RunHud() {
    }

    private static long nextBeat = 0, beatAt = 0;
    /** How much of the HUD shows: it fades up after a menu, rather than snapping back. */
    private static float shown = 0f;
    private static float dreadShown = 0f;

    /** The values drawn this frame: the server's, or the demo's. */
    private static int dread, temper, chase;
    private static boolean slowing;
    private static long demoStart = 0;

    private static void values(long now) {
        dread = ClientRun.dread;
        temper = ClientRun.temper;
        chase = ClientRun.chase;
        slowing = ClientRun.slowing;
        if (!DEMO) return;
        if (demoStart == 0) demoStart = now;
        float t = (now - demoStart) / 1000f % 70f;
        // Up and down over 40 seconds; the chase clock from 20 s to 52 s, slowing for a while; her patience from 8 s.
        dread = Math.round(100f * (t < 20f ? t / 20f : t < 40f ? 1f - (t - 20f) / 20f : 0f));
        chase = t >= 20f && t < 52f ? Math.max(0, 32 - (int) (t - 20f)) : -1;
        slowing = t >= 30f && t < 36f;
        temper = t >= 8f && t < 64f ? Math.min(100, (int) ((t - 8f) * 2.2f)) : -1;
    }

    /**
     * The picture closes in as the month goes on, and breathes: in slowly, out slowly,
     * quicker as it gets worse. When she's near, a faint red comes in at the edges on
     * every heartbeat and ebbs away. Your heart does the rest.
     */
    private static void renderDread(DrawContext context, int w, int h, float dt, float a) {
        dreadShown = toward(dreadShown, dread, 1.5f, dt);
        float d = dreadShown / 100f;
        if (d <= 0.005f) return;
        long now = System.currentTimeMillis();
        // A breath every five seconds when it's quiet, every two and a half at its worst.
        double period = 5000.0 - 2500.0 * d;
        float breath = (float) (0.5 + 0.5 * Math.sin(now / period * Math.PI * 2));
        float strength = Math.min(1f, d * 0.75f + breath * 0.12f * d) * a;
        int edge = (int) (Math.min(1f, d * 0.8f + breath * 0.1f * d) * 150 * a);
        int band = h / 4;
        context.fillGradient(0, 0, w, band, edge << 24, 0);
        context.fillGradient(0, h - band, w, h, 0, edge << 24);
        Ui.vignette(context, w, h, strength);
        if (dread > BEAT_FROM && now > nextBeat && !com.kokuhaku.client.insane.CrashScreen.isOpen()) {
            nextBeat = now + 1700 - dread * 11L;
            beatAt = now;
            MinecraftClient.getInstance().getSoundManager().play(PositionedSoundInstance.master(SoundEvents.ENTITY_WARDEN_HEARTBEAT, 1f, 0.2f + (dread - BEAT_FROM) / 90f));
        }
        if (dread > PULSE_FROM) {
            // The red on each beat: soft, never a flash, and gentler still in photosensitive mode.
            boolean safe = GameSettings.photosafe;
            float decay = safe ? 700f : 380f;
            float beat = (float) Math.exp(-(now - beatAt) / decay);
            float red = beat * (dread - PULSE_FROM) / (100f - PULSE_FROM) * (safe ? 0.25f : 0.45f) * a;
            if (red > 0.01f) Ui.vignette(context, w, h, red, 0x500008);
        }
    }

    /** How much of the arrow shows, so it fades as you get there and comes back softly with somewhere new to go. */
    private static float arrowShown = 0f, arrowAngle = Float.NaN;
    private static long hudFrame = 0;
    /** How far each bar has got, eased towards what the server says so nothing jumps. */
    private static float temperShown = 0f, foodShown = -1f, waterShown = -1f, slotShown = -1f;

    /** Something chasing its target at a steady rate per second, whatever the frame rate. */
    private static float toward(float now, float target, float perSecond, float dt) {
        return now + (target - now) * (1f - (float) Math.exp(-perSecond * dt));
    }

    /** A small arrow at the bottom of the screen, turning as you turn, and how far it is. */
    private static void renderArrow(DrawContext context, TextRenderer tr, MinecraftClient client, int w, int h, float dt, float shownAll) {
        var target = ClientRun.target;
        double distance = 0, climb = 0;
        if (target != null) {
            double dx = target.getX() + 0.5 - client.player.getX(), dz = target.getZ() + 0.5 - client.player.getZ();
            distance = Math.sqrt(dx * dx + dz * dz);
            climb = target.getY() - client.player.getY();
            float angle = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90 - client.player.getYaw());
            // It swings round by the shorter way and settles, rather than snapping to each new heading.
            if (Float.isNaN(arrowAngle) || arrowShown < 0.05f) arrowAngle = angle;
            arrowAngle += MathHelper.wrapDegrees(angle - arrowAngle) * (1f - (float) Math.exp(-18f * dt));
        }
        boolean wanted = target != null && (distance >= ARRIVED || Math.abs(climb) >= 3);
        arrowShown = toward(arrowShown, wanted ? 1f : 0f, 6f, dt);
        if (arrowShown < 0.02f) return;
        float a = Ui.easeOut(arrowShown) * shownAll;
        if (a < 0.02f) return;
        var m = context.getMatrices();
        int y = h - ARROW_ABOVE;
        Ui.glow(context, w / 2f, y + 6, 34, 18, Ui.fade(0x50000000, a));
        m.push();
        m.translate(w / 2f, y, 0);
        m.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(arrowAngle));
        // A slim chevron: two wings meeting at the tip, the notch at the back lets the eye find the heading.
        float s = ARROW_SIZE * 0.8f;
        int edge = Ui.fade(0xFFE8E2E4, a), back = Ui.fade(0xFFB0A8AC, a), shade = Ui.fade(0x90000000, a);
        Ui.quad(context, 0, -s + 1, shade, -s * 0.75f, s * 0.8f + 1, shade, 0, s * 0.3f + 1, shade, 0, -s + 1, shade);
        Ui.quad(context, 0, -s + 1, shade, 0, s * 0.3f + 1, shade, s * 0.75f, s * 0.8f + 1, shade, 0, -s + 1, shade);
        Ui.quad(context, 0, -s, edge, -s * 0.75f, s * 0.8f, back, 0, s * 0.3f, back, 0, -s, edge);
        Ui.quad(context, 0, -s, edge, 0, s * 0.3f, back, s * 0.75f, s * 0.8f, back, 0, -s, edge);
        context.draw();
        m.pop();
        if (target == null) return;
        String label = (int) distance + "m" + (climb > 3 ? " (upstairs)" : climb < -3 ? " (downstairs)" : "");
        context.drawCenteredTextWithShadow(tr, KokuhakuClient.menuText(label), w / 2, y + ARROW_SIZE + 4, Ui.fade(0xFFB0A8AC, a));
    }

    private static float warnShown = 0f;

    /** A thin line at the bottom of the picture, and it's her patience. */
    private static void renderTemper(DrawContext context, TextRenderer tr, int w, int h, float dt, float a) {
        temperShown = toward(temperShown, Math.max(0, temper), 5f, dt);
        boolean close = temper >= TEMPER_WARNING;
        warnShown = toward(warnShown, close ? 1f : 0f, 4f, dt);
        if (temper <= 0 && temperShown < 0.5f) return;
        int width = Math.min(140, w - 40), x = w / 2 - width / 2, y = h - 24;
        float appear = Math.min(1f, temperShown / 4f) * a;
        context.fill(x - 1, y - 1, x + width + 1, y + 3, Ui.fade(0xA0000000, appear));
        // Where she starts to mind: a notch in the line.
        int notch = x + width * TEMPER_WARNING / 100;
        context.fill(notch, y - 2, notch + 1, y + 4, Ui.fade(0x60E0283C, appear));
        float filled = width * Math.min(100f, temperShown) / 100f;
        int pale = Ui.fade(0xFFB8A0A4, appear);
        int from = Theme.mix(pale, Ui.fade(0xFF901828, appear), warnShown), to = Theme.mix(pale, Ui.fade(Ui.ACCENT, appear), warnShown);
        Ui.hGradient(context, x, y, x + filled, y + 2, from, to);
        if (filled > 2) Ui.glow(context, x + filled, y + 1, 6, 3, Ui.fade(0x60E0283C, appear * warnShown));
        if (warnShown > 0.02f) {
            float pulse = 0.75f + 0.25f * (float) Math.sin(System.currentTimeMillis() / 260.0);
            context.drawCenteredTextWithShadow(tr, KokuhakuClient.menuText("Get away from them"), w / 2, Math.round(y - 12 + 3 * (1f - warnShown)), Ui.fade(Ui.ACCENT, pulse * warnShown * a));
        }
    }

    private static float chaseShown = 0f;
    private static int chaseLast = 0;
    private static long chaseFrom = 0;

    /** Top and centre, throbbing, and solid red if you've slowed down. It drops in when the run starts and lifts away when it's over. */
    private static void renderChase(DrawContext context, TextRenderer tr, int w, float dt, float a) {
        long now = System.currentTimeMillis();
        if (chase >= 0) {
            if (chaseShown < 0.05f) chaseFrom = now;
            chaseLast = chase;
        }
        chaseShown = toward(chaseShown, chase >= 0 ? 1f : 0f, chase >= 0 ? 9f : 3f, dt);
        if (chaseShown < 0.02f) return;
        float in = Ease.smooth(chaseShown) * a;
        int left = chaseLast;
        // A pulse rather than a strobe: it swells to red and ebbs back, faster as time runs out.
        double rate = left < 15 ? 140.0 : 220.0;
        float beat = (float) (0.5 + 0.5 * Math.sin(now / rate));
        int colour = slowing ? Ui.ACCENT : Ui.lerpColor(0xFFF0E8EA, Ui.ACCENT, beat);
        // It comes down from above and lands with a little weight.
        float drop = -14f * (1f - Ease.outBack(Math.min(1f, (now - chaseFrom) / 420f)));
        if (chase < 0) drop = -8f * (1f - chaseShown);
        var m = context.getMatrices();
        m.push();
        m.translate(0, drop, 0);
        Ui.glow(context, w / 2f, 26, 90, 34, Ui.fade(0x58000000, in));
        Ui.small(context, tr, slowing ? "SLOWING DOWN" : "TIME LEFT", w / 2, 10, Ui.fade(colour, 0.9f * in), true);
        m.push();
        m.translate(w / 2f, 22, 0);
        float swell = 2.5f + (left < 15 ? 0.12f * beat : 0f);
        m.scale(swell, swell, 1f);
        context.drawCenteredTextWithShadow(tr, KokuhakuClient.menuText(left / 60 + ":" + String.format("%02d", left % 60)), 0, 0, Ui.fade(colour, in));
        m.pop();
        m.pop();
    }

    private static final int NEED_W = 60, NEED_LOW = 250, NEED_EMPTY = 60;

    /** A thin bar, right-aligned under the money, with its name beside it. Low, it turns red and throbs. */
    private static void renderNeed(DrawContext context, TextRenderer tr, String label, int value, float shownValue, int w, int y, int colour, float a) {
        int x2 = w - 8, x1 = x2 - NEED_W;
        boolean low = value < NEED_LOW;
        float throb = (value < NEED_EMPTY ? 0.35f + 0.65f * (float) (0.5 + 0.5 * Math.sin(System.currentTimeMillis() / 200.0)) : 1f) * a;
        int fill = low ? 0xFFD01C30 : colour;
        context.fill(x1 - 1, y - 1, x2 + 1, y + 4, Ui.fade(0xA0000000, a));
        float to = x1 + NEED_W * MathHelper.clamp(shownValue, 0f, 1000f) / 1000f;
        if (to > x1) {
            Ui.hGradient(context, x1, y, to, y + 3, Ui.fade(Ui.lerpColor(fill, 0xFF000000, 0.35f), throb), Ui.fade(fill, throb));
            // A sheen along the top, as the menus' panels have.
            context.fill(x1, y, (int) to, y + 1, Ui.fade(0x30FFFFFF, throb));
        }
        Text name = KokuhakuClient.menuText(label);
        var m = context.getMatrices();
        m.push();
        m.translate(x1 - 4 - tr.getWidth(name) * 0.75f, y - 1.5f, 0);
        m.scale(0.75f, 0.75f, 1f);
        context.drawTextWithShadow(tr, name, 0, 0, Ui.fade(low ? 0xFFD01C30 : 0xFF9A9AA2, a));
        m.pop();
    }

    private static String objectiveNow = "", objectiveWas = "";
    private static long objectiveSince = 0;

    /** The day's orders, top left, wrapping short of the clock however long they are. */
    private static void renderObjective(DrawContext context, TextRenderer tr, String text, int w, float alpha, boolean plain, float rise) {
        if (alpha < 0.02f) return;
        int line = 8 + Math.round(rise);
        for (var part : tr.wrapLines(KokuhakuClient.menuText(text), Math.max(80, w - CLOCK_WIDTH))) {
            context.drawTextWithShadow(tr, part, 8, line, Ui.fade(plain ? 0xFFE8E2E4 : 0xFF8C7C80, alpha));
            line += 11;
        }
    }

    // ---- The clock and the money ----------------------------------------------------------

    private static String dayWas = "", dayNow = "";
    private static long dayChanged = 0;
    private static float yenShown = Float.NaN;
    private static int yenLast = Integer.MIN_VALUE, yenDelta = 0;
    private static long yenChanged = 0;

    private static void renderClock(DrawContext context, TextRenderer tr, int w, float dt, float a, long now) {
        String day = "Day " + ClientRun.day + "  ·  " + Schedule.WEEKDAYS[Schedule.weekday(ClientRun.day)];
        if (!day.equals(dayNow)) {
            dayWas = dayNow;
            dayNow = day;
            dayChanged = now;
        }
        Text dayText = KokuhakuClient.menuText(dayNow);
        Text time = KokuhakuClient.menuText(Schedule.clock(ClientRun.minute));
        // A soft dark corner behind the clock, so it reads over a bright sky without a box round it.
        int reach = Math.max(tr.getWidth(dayText), 120) + 40;
        Ui.glow(context, w, 0, reach, 100, Ui.fade(0x68000000, a));
        float change = Ease.inOutSine((now - dayChanged) / 700f);
        if (change < 1f && !dayWas.isEmpty()) {
            Text old = KokuhakuClient.menuText(dayWas);
            context.drawTextWithShadow(tr, old, w - tr.getWidth(old) - 8, Math.round(8 - 5 * change), Ui.fade(0xFFD8D0D4, a * (1f - change)));
        }
        context.drawTextWithShadow(tr, dayText, w - tr.getWidth(dayText) - 8, Math.round(8 + (dayWas.isEmpty() ? 0 : 5 * (1f - change))), Ui.fade(0xFFD8D0D4, a * (dayWas.isEmpty() ? 1f : change)));
        context.drawTextWithShadow(tr, time, w - tr.getWidth(time) - 8, 20, Ui.fade(0xFF9A9AA2, a));
        // An inked hairline under the time, trailing off to the left.
        Ui.hGradient(context, w - 8 - tr.getWidth(time) - 24, 29, w - 8, 30, 0x00E0283C, Ui.fade(0x50E0283C, a));

        // The money counts its way to what you've got, and what changed floats up beside it.
        int yen = ClientRun.yen;
        if (Float.isNaN(yenShown) || yenLast == Integer.MIN_VALUE) {
            yenShown = yen;
            yenLast = yen;
        } else if (yen != yenLast) {
            yenDelta = yen - yenLast;
            yenLast = yen;
            yenChanged = now;
        }
        yenShown = toward(yenShown, yen, 5f, dt);
        if (Math.abs(yenShown - yen) < 0.5f) yenShown = yen;
        Text money = KokuhakuClient.menuText(Schedule.yen(Math.round(yenShown)));
        float flash = (float) Math.exp(-(now - yenChanged) / 500f);
        int colour = yen < 0 ? 0xFFD01C30 : 0xFFD8B860;
        if (yenDelta != 0 && flash > 0.01f) colour = Theme.mix(colour, yenDelta > 0 ? 0xFFF4E8B0 : 0xFFE0283C, flash * 0.8f);
        context.drawTextWithShadow(tr, money, w - tr.getWidth(money) - 8, 32, Ui.fade(colour, a));
        long since = now - yenChanged;
        if (yenDelta != 0 && since < 1800) {
            float t = since / 1800f;
            float fade = (t < 0.15f ? t / 0.15f : 1f - Ease.inCubic((t - 0.15f) / 0.85f)) * a;
            Text delta = KokuhakuClient.menuText((yenDelta > 0 ? "+" : "") + Schedule.yen(yenDelta));
            int dx = w - tr.getWidth(money) - 14 - tr.getWidth(delta);
            context.drawTextWithShadow(tr, delta, dx, Math.round(32 - 8 * Ease.outCubic(t)), Ui.fade(yenDelta > 0 ? 0xFFE8DCA0 : 0xFFE0283C, fade));
        }
    }

    // ---- Titles ---------------------------------------------------------------------------

    private static final java.util.regex.Pattern DAY = java.util.regex.Pattern.compile("Day \\d+");

    /** "Day 9", and nothing else: the morning's own card. */
    private static boolean dayCard(ClientRun.Announcement a) {
        return a.style() == 0 && DAY.matcher(a.title()).matches();
    }

    /** The letters of the last spaced title, and their widths, made once rather than every frame. */
    private static String spacedText = null;
    private static Text[] spacedChars = new Text[0];
    private static int[] spacedWidths = new int[0];
    private static int spacedWhole = 0;

    /** Draws text with its letters spread apart by {@code spacing}, centred on x. */
    private static void spaced(DrawContext context, TextRenderer tr, String text, float cx, float y, float spacing, int colour) {
        if (!text.equals(spacedText)) {
            spacedText = text;
            spacedChars = new Text[text.length()];
            spacedWidths = new int[text.length()];
            for (int i = 0; i < text.length(); i++) {
                spacedChars[i] = KokuhakuClient.menuText(String.valueOf(text.charAt(i)));
                spacedWidths[i] = tr.getWidth(spacedChars[i]);
            }
            spacedWhole = tr.getWidth(KokuhakuClient.menuText(text));
        }
        float width = spacedWhole + spacing * Math.max(0, text.length() - 1);
        float x = cx - width / 2f;
        var m = context.getMatrices();
        for (int i = 0; i < spacedChars.length; i++) {
            m.push();
            m.translate(x, y, 0);
            context.drawTextWithShadow(tr, spacedChars[i], 0, 0, colour);
            m.pop();
            x += spacedWidths[i] + spacing;
        }
    }

    /**
     * The morning's card, in the middle of the upper screen: the day, large, its letters
     * drawing together as it fades up, a red line opening out under it, and the weekday
     * and what's left of the month after it. It all lifts away together.
     */
    private static void renderDayCard(DrawContext context, TextRenderer tr, ClientRun.Announcement a, long ms, long total, int w, int h) {
        float in = Ease.outCubic(ms / 900f);
        float out = ms > total - 900 ? Ease.inCubic((ms - (total - 900)) / 900f) : 0f;
        float alpha = in * (1f - out);
        if (alpha < 0.01f) return;
        float lift = -6f * out;
        int cy = Math.max(46, (int) (h * 0.26f));
        float scale = Math.min(3f, (w - 40) / (float) Math.max(1, tr.getWidth(a.title()) + 30));
        Ui.glow(context, w / 2f, cy + 14 + lift, 150, 46, Ui.fade(0x70000000, alpha));
        var m = context.getMatrices();
        m.push();
        m.translate(w / 2f, cy + lift + 6f * (1f - in), 0);
        m.scale(scale, scale, 1f);
        spaced(context, tr, a.title(), 0, 0, 0.5f + 2.5f * (1f - in), Ui.fade(0xFFF0EAEC, alpha));
        m.pop();
        // The line opens from the middle once the day's in.
        float line = Ease.outCubic((ms - 250) / 700f);
        int lineY = Math.round(cy + 9 * scale + 5 + lift);
        if (line > 0f) {
            float half = 20 + 70 * line;
            Ui.fadeLine(context, w / 2f - half, w / 2f + half, lineY, Ui.fade(0xC0E0283C, alpha * line));
            Ui.diamond(context, w / 2, lineY, Ui.fade(Ui.ACCENT, alpha * line));
        }
        if (a.subtitle().isEmpty()) return;
        // "Tuesday  ·  No school today  ·  21 days left": the weekday plain, the rest quieter under it.
        String[] parts = a.subtitle().split("  ·  ", 2);
        float sub = Ease.outCubic((ms - 450) / 700f) * (1f - out);
        if (sub <= 0.01f) return;
        float rise = 4f * (1f - sub);
        context.drawCenteredTextWithShadow(tr, KokuhakuClient.menuText(parts[0]), w / 2, Math.round(lineY + 7 + rise), Ui.fade(0xFFD8D0D4, sub));
        if (parts.length > 1) {
            float more = Ease.outCubic((ms - 650) / 700f) * (1f - out);
            int y = Math.round(lineY + 20 + rise);
            for (OrderedText l : tr.wrapLines(KokuhakuClient.menuText(parts[1]), Math.max(160, Math.min(w - 40, 360)))) {
                context.drawCenteredTextWithShadow(tr, l, w / 2, y, Ui.fade(0xFF8C7C80, Math.max(0.02f, more)));
                y += 10;
            }
        }
    }

    /**
     * Any other title: it comes down into place as it fades up, a red line opens
     * under it, the words under that follow a moment later, and at the end it all
     * drifts up and away. A line on its own fades up where it is, with a soft dark
     * behind it so it reads over snow or a bright sky.
     */
    private static void renderTitle(DrawContext context, TextRenderer tr, ClientRun.Announcement a, long ms, long total, int w) {
        long fadeIn = 420, fadeOut = 700;
        float in = Ease.outCubic(ms / (float) fadeIn);
        float out = ms > total - fadeOut ? Ease.inOutSine((ms - (total - fadeOut)) / (float) fadeOut) : 0f;
        float alpha = in * (1f - out);
        if (alpha < 0.01f) return;
        float lift = -5f * out;
        int subY = a.title().isEmpty() ? 32 : 54;
        int wrap = Math.max(200, Math.min(w - 2 * CLOCK_WIDTH, 420));
        List<OrderedText> lines = a.subtitle().isEmpty() ? List.of() : tr.wrapLines(KokuhakuClient.menuText(a.subtitle()), Math.min(wrap, w - 20));
        // The soft dark behind it all, as wide as the words.
        int widest = 0;
        for (OrderedText l : lines) widest = Math.max(widest, tr.getWidth(l));
        Text title = KokuhakuClient.menuText(a.title());
        float scale = Math.min(2.2f, (w - 30) / (float) Math.max(1, tr.getWidth(title)));
        if (!a.title().isEmpty()) widest = Math.max(widest, (int) (tr.getWidth(title) * scale));
        int bottom = subY + lines.size() * 11;
        Ui.glow(context, w / 2f, (a.title().isEmpty() ? subY : 20) + (bottom - (a.title().isEmpty() ? subY : 20)) / 2f + lift, widest * 0.6f + 30, (bottom - 16) * 0.6f + 22, Ui.fade(0x55000000, alpha));
        if (!a.title().isEmpty()) {
            var m = context.getMatrices();
            m.push();
            m.translate(w / 2f, 28 + lift - 8f * (1f - in), 0);
            m.scale(scale, scale, 1f);
            context.drawCenteredTextWithShadow(tr, title, 0, 0, Ui.fade(0xFFE8E2E4, alpha));
            m.pop();
            // A red line under the title that opens from its middle and fades at its ends, as the menus have.
            float open = Ease.outCubic((ms - 120) / 600f);
            int half = (int) ((tr.getWidth(title) * scale / 2f + 30) * open);
            if (half > 2) Ui.fadeLine(context, w / 2f - half, w / 2f + half, 28 + 9 * scale + 3 + lift, Ui.fade(0xB0E0283C, alpha));
        }
        if (lines.isEmpty()) return;
        // The words follow the title in; on their own they come straight up.
        float sub = Ease.outCubic((ms - (a.title().isEmpty() ? 0 : 200)) / (float) fadeIn) * (1f - out);
        if (sub <= 0.01f) return;
        int y = Math.round(subY + 4f * (1f - sub) + lift);
        for (OrderedText line : lines) {
            context.drawCenteredTextWithShadow(tr, line, w / 2, y, Ui.fade(0xFFB0A8AC, sub));
            y += 11;
        }
    }

    // ---- Everything -----------------------------------------------------------------------

    public static void render(DrawContext context, float tickDelta) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (!ClientRun.active || MenuScene.isActive() || client.player == null) {
            shown = 0f;
            yenShown = Float.NaN;
            dayNow = dayWas = "";
            demoStart = 0;
            return;
        }
        // A full-screen menu over the game has its own heading: the HUD's lines would only show through it.
        // When it closes, the HUD comes back up gently.
        boolean covered = client.currentScreen instanceof com.kokuhaku.screen.BagScreen || client.currentScreen instanceof net.minecraft.client.gui.screen.GameMenuScreen;
        if (client.options.hudHidden || covered) {
            shown = 0f;
            hudFrame = 0;
            return;
        }
        TextRenderer tr = client.textRenderer;
        int w = context.getScaledWindowWidth();
        int h = context.getScaledWindowHeight();

        // In her room there's no clock and nothing to carry.
        boolean free = !com.kokuhaku.world.MenuRoom.holds(client.player);
        long frame = System.currentTimeMillis();
        float dt = hudFrame == 0 ? 0.016f : Math.min(0.25f, (frame - hudFrame) / 1000f);
        hudFrame = frame;
        shown = toward(shown, 1f, 5f, dt);
        float a = Ease.smooth(shown);
        values(frame);
        renderDread(context, w, h, dt, a);
        renderTemper(context, tr, w, h, dt, a);
        renderArrow(context, tr, client, w, h, dt, a);
        renderChase(context, tr, w, dt, a);
        if (free) renderClock(context, tr, w, dt, a, frame);
        foodShown = foodShown < 0 ? ClientRun.food : toward(foodShown, ClientRun.food, 4f, dt);
        waterShown = waterShown < 0 ? ClientRun.water : toward(waterShown, ClientRun.water, 4f, dt);
        if (free && !ClientRun.ghost) {
            renderNeed(context, tr, "Food", ClientRun.food, foodShown, w, 45, 0xFFD8A060, a);
            renderNeed(context, tr, "Water", ClientRun.water, waterShown, w, 55, 0xFF78A8CC, a);
        }
        if (free && ClientRun.unread > 0) {
            // A red dot that breathes, as a phone's does, and how many.
            Text phone = KokuhakuClient.menuText("Phone (" + KeyBindings.PHONE.getBoundKeyLocalizedText().getString() + "): " + ClientRun.unread + " new");
            int px = w - tr.getWidth(phone) - 8;
            float breath = 0.55f + 0.45f * (float) (0.5 + 0.5 * Math.sin(frame / 420.0));
            Ui.glow(context, px - 6, 70.5f, 5, 5, Ui.fade(0x90E0283C, breath * a));
            Ui.diamond(context, px - 6, 70, Ui.fade(Ui.ACCENT, a));
            context.drawTextWithShadow(tr, phone, px, 67, Ui.fade(0xFFE0283C, a));
        }

        if (!ClientRun.objective.equals(objectiveNow)) {
            // New orders fade up where the old ones were, instead of swapping in a frame.
            objectiveWas = objectiveNow;
            objectiveNow = ClientRun.objective;
            objectiveSince = frame;
        }
        if (free) {
            boolean plain = ClientRun.difficulty.ordinal() < 2;
            float change = Ui.easeInOut((frame - objectiveSince) / 600f);
            if (change < 1f && !objectiveWas.isEmpty()) renderObjective(context, tr, objectiveWas, w, (1f - change) * a, plain, -3f * change);
            if (!objectiveNow.isEmpty()) renderObjective(context, tr, objectiveNow, w, change * a, plain, objectiveWas.isEmpty() ? 0f : 3f * (1f - change));
        }

        // Two slots at the side, with no boxes: just what you're carrying, the held one brighter.
        var inv = client.player.getInventory();
        slotShown = slotShown < 0 ? inv.selectedSlot : toward(slotShown, MathHelper.clamp(inv.selectedSlot, 0, 1), 16f, dt);
        if (free) {
            // The marker slides from one to the other.
            int my = Math.round(h / 2f - 18 + slotShown * 20);
            Ui.hGradient(context, 4, my - 1, 9, my + 17, Ui.fade(0x90E8E2E4, a), 0x00E8E2E4);
            context.fill(4, my - 1, 5, my + 17, Ui.fade(Ui.ACCENT, a));
        }
        // Items can't be faded, so they wait until the rest is most of the way back.
        for (int i = 0; i < 2 && free && a > 0.6f; i++) {
            int y = h / 2 - 18 + i * 20;
            context.drawItem(inv.getStack(i), 10, y);
        }

        if (Voice.muted) context.drawTextWithShadow(tr, KokuhakuClient.menuText("Muted"), 8, h - 16, Ui.fade(0xFF9A9AA2, a));

        ClientRun.Announcement ann = ClientRun.current(frame);
        if (ann == null) {
            return;
        }
        float p = ClientRun.progress(frame);
        // Day and chapter cards are drawn by DayCard; anything else falls through to the title below.
        if (DayCard.render(context, tr, w, h, ann, p)) return;
        long total = ClientRun.duration(ann);
        long ms = (long) (p * total);

        if (ann.style() == 1) {
            // Sleep: black out, then fade back in on the new day.
            float black = p < 0.45f ? 1f : 1f - Ease.inOutSine((p - 0.45f) / 0.35f);
            context.fill(0, 0, w, h, ((int) (MathHelper.clamp(black, 0f, 1f) * 255) << 24));
        }
        if (dayCard(ann)) renderDayCard(context, tr, ann, ms, total, w, h);
        else renderTitle(context, tr, ann, ms, total, w);
    }
}
