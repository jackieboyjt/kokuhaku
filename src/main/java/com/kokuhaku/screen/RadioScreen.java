package com.kokuhaku.screen;

import com.kokuhaku.KokuhakuClient;
import com.kokuhaku.client.GameSettings;
import com.kokuhaku.client.RadioPlayer;
import com.kokuhaku.net.Net;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.text.Text;
import net.minecraft.util.math.MathHelper;

/**
 * The radio, laid out like the music app on anyone's phone: the station's
 * tracks, what's playing, and the controls along the bottom, in the same ink
 * panels as every other menu.
 */
public class RadioScreen extends Screen {
    private static final int PLAYING = 0xFFF04458, TRACK = 0x40FFFFFF;
    private static final int[][] ART = {{0xFF3A5A78, 0xFF12202C}, {0xFF5A4A78, 0xFF1C1428}, {0xFF2E6B5A, 0xFF0E2420}, {0xFF8A1420, 0xFF1A0406}};
    private static final int SIDE_W = 118, BAR_H = 52, ROW_H = 25, VOLUME_W = 50, HALF_LINE = 70, CONTROLS_RIGHT = 24, GAP = 4;
    private static final long OPEN_MS = 260, CLOSE_MS = 180;
    private static final int OFF = -1, LOOK_UNDER = -2;
    private final boolean canLookUnder;
    private final long opened = System.currentTimeMillis();
    private boolean draggingVolume = false;
    private long closingAt = 0;

    public RadioScreen(boolean canLookUnder) {
        super(Text.empty());
        this.canLookUnder = canLookUnder;
    }

    private static boolean hers() {
        return RadioPlayer.playlist.length == 1;
    }

    private static void send(int action) {
        PacketByteBuf buf = PacketByteBufs.create();
        buf.writeVarInt(action);
        ClientPlayNetworking.send(Net.RADIO_PICK, buf);
    }

    private void text(DrawContext context, String line, int x, int y, int colour) {
        context.drawTextWithShadow(textRenderer, KokuhakuClient.menuText(line), x, y, colour);
    }

    /** The same, cut short with an ellipsis if it would run past {@code room}. */
    private void text(DrawContext context, String line, int x, int y, int colour, int room) {
        Text t = KokuhakuClient.menuText(line);
        if (textRenderer.getWidth(t) > room) {
            String cut = line;
            while (cut.length() > 1 && textRenderer.getWidth(KokuhakuClient.menuText(cut + "...")) > room) cut = cut.substring(0, cut.length() - 1);
            t = KokuhakuClient.menuText(cut.stripTrailing() + "...");
        }
        context.drawTextWithShadow(textRenderer, t, x, y, colour);
    }

    private void art(DrawContext context, int track, int x, int y, int size, float alpha) {
        int[] c = ART[track];
        context.fillGradient(x, y, x + size, y + size, Ui.fade(c[0], alpha), Ui.fade(c[1], alpha));
        // Rings on a record, a different size for each song.
        int middle = size / 2, ring = size / (3 + track % 2);
        context.fill(x + middle - ring, y + middle - 1, x + middle + ring, y + middle + 1, Ui.fade(0x60FFFFFF, alpha));
        context.fill(x + middle - 1, y + middle - ring, x + middle + 1, y + middle + ring, Ui.fade(0x60FFFFFF, alpha));
        int frame = Ui.fade(0x24FFFFFF, alpha);
        context.fill(x, y, x + size, y + 1, frame);
        context.fill(x, y + size - 1, x + size, y + size, Ui.fade(0x40000000, alpha));
    }

    private static String time(float seconds) {
        int all = (int) seconds;
        return all / 60 + ":" + String.format("%02d", all % 60);
    }

    private int barTop() {
        return height - BAR_H;
    }

    /** The station's banner: shorter on a small screen, so all four songs still fit above the controls. */
    private int headerH() {
        return height < 300 ? 58 : 92;
    }

    private int tableTop() {
        return headerH() + 24;
    }

    private int middle() {
        return width / 2 + CONTROLS_RIGHT;
    }

    private int volumeLeft() {
        return width - VOLUME_W - 12;
    }

    private boolean lookUnderHovered(double x, double y) {
        return canLookUnder && x < SIDE_W && y > barTop() - 20 && y < barTop();
    }

    private void equaliser(DrawContext context, int x, int y, float alpha) {
        long now = System.currentTimeMillis();
        for (int i = 0; i < 3; i++) {
            int tall = 3 + (int) (Math.abs(Math.sin(now / (170.0 + i * 60.0) + i)) * 6);
            context.fill(x + i * 3, y + 9 - tall, x + i * 3 + 2, y + 9, Ui.fade(PLAYING, alpha));
        }
    }

    private void circle(DrawContext context, int cx, int cy, int r, int colour) {
        for (int dy = -r; dy <= r; dy++) {
            int half = (int) Math.sqrt(r * r - dy * dy);
            context.fill(cx - half, cy + dy, cx + half + 1, cy + dy + 1, colour);
        }
    }

    /** A row lit the way a hovered menu button is: red fading out to the right, and a red edge. */
    private void hoverRow(DrawContext context, int left, int top, int right, int bottom, float alpha) {
        Ui.hGradient(context, left, top, right, bottom, Ui.fade(0x58A01828, alpha), 0x00A01828);
        context.fill(left, top, left + 1, bottom, Ui.fade(Ui.ACCENT, alpha));
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        int[] list = RadioPlayer.playlist;
        boolean on = RadioPlayer.on();
        float in = Ui.easeOut(Ui.progress(opened, OPEN_MS));
        float alpha = closingAt != 0 ? 1f - Ui.easeOut(Ui.progress(closingAt, CLOSE_MS)) : in;
        if (closingAt != 0) Ui.backdrop(context, width, height, alpha);
        else Ui.backdrop(context, this);
        var m = context.getMatrices();
        m.push();
        m.translate(0, (1f - alpha) * 8f, 0);
        int top = barTop(), headerH = headerH(), tableTop = tableTop();

        // The side: where a library would be.
        Ui.panel(context, GAP, GAP, SIDE_W - GAP / 2, top - GAP / 2, alpha);
        text(context, "The radio", 12, 12, Ui.fade(Ui.INK, alpha));
        Ui.trailLine(context, 12, SIDE_W - 12, 23, Ui.fade(0xA0E0283C, alpha));
        context.fill(9, 29, SIDE_W - 7, 57, Ui.fade(0x18FFFFFF, alpha));
        context.fill(9, 29, 10, 57, Ui.fade(Ui.ACCENT, alpha));
        art(context, list[0], 13, 32, 22, alpha);
        text(context, hers() ? "Hers" : "Chinetsu FM", 40, 34, Ui.fade(Ui.INK, alpha), SIDE_W - 50);
        Ui.small(context, textRenderer, list.length + (list.length == 1 ? " song" : " songs"), 40, 46, Ui.fade(Ui.MUTED, alpha), false);
        if (canLookUnder) {
            boolean hover = lookUnderHovered(mouseX, mouseY);
            int y = top - 20;
            if (hover) hoverRow(context, GAP + 1, y, SIDE_W - GAP, top - GAP / 2 - 1, alpha);
            text(context, "Look underneath", 12, y + 6, Ui.fade(hover ? 0xFFF0384C : Ui.SOFT, alpha), SIDE_W - 18);
        }

        // The station.
        int left = SIDE_W + GAP / 2, right = width - GAP;
        Ui.panel(context, left, GAP, right, top - GAP / 2, alpha);
        int[] tint = ART[list[0]];
        context.fillGradient(left + 1, GAP + 1, right - 1, headerH, Ui.fade(0x60000000 | (tint[0] & 0xFFFFFF), alpha), 0x00000000);
        int artSize = headerH - 24;
        art(context, list[0], left + 10, 14, artSize, alpha);
        int words = left + 20 + artSize;
        boolean big = headerH > 70;
        Ui.small(context, textRenderer, "STATION", words, big ? 22 : 15, Ui.fade(Ui.MUTED, alpha), false);
        m.push();
        m.translate(words, big ? 33 : 24, 0);
        float nameScale = big ? 2f : 1.5f;
        m.scale(nameScale, nameScale, 1f);
        text(context, hers() ? "Hers" : "Chinetsu FM", 0, 0, Ui.fade(Ui.INK, alpha), (int) ((right - 12 - words) / nameScale));
        m.pop();
        Ui.small(context, textRenderer, hers() ? "It's the only one it plays now." : "Quiet songs for the small hours.", words, big ? 56 : 39, Ui.fade(Ui.SOFT, alpha), false);
        String esc = "Esc to close";
        Ui.small(context, textRenderer, esc, right - 8 - (int) (textRenderer.getWidth(KokuhakuClient.menuText(esc)) * 0.75f), GAP + 6, Ui.fade(Ui.MUTED, alpha), false);

        // The list.
        int head = headerH + 8;
        Ui.small(context, textRenderer, "#", SIDE_W + 14, head + 1, Ui.fade(Ui.MUTED, alpha), false);
        Ui.small(context, textRenderer, "TITLE", SIDE_W + 34, head + 1, Ui.fade(Ui.MUTED, alpha), false);
        Ui.small(context, textRenderer, "TIME", width - 44, head + 1, Ui.fade(Ui.MUTED, alpha), false);
        Ui.fadeLine(context, SIDE_W + 10, width - 10, headerH + 18, Ui.fade(0x60FFFFFF, alpha));
        for (int i = 0; i < list.length; i++) {
            int track = list[i], y = tableTop + i * ROW_H;
            boolean hover = closingAt == 0 && mouseX > SIDE_W && mouseY >= y && mouseY < y + ROW_H && mouseY < top, now = on && RadioPlayer.track == track;
            if (hover) hoverRow(context, SIDE_W + 8, y, width - 8, y + ROW_H - 1, alpha);
            if (now) equaliser(context, SIDE_W + 13, y + 7, alpha);
            else text(context, Integer.toString(i + 1), SIDE_W + 14, y + 8, Ui.fade(Ui.MUTED, alpha));
            text(context, RadioPlayer.TITLES[track], SIDE_W + 34, y + 3, Ui.fade(now ? PLAYING : hover ? 0xFFF2D6DA : Ui.INK, alpha), width - 52 - (SIDE_W + 34));
            Ui.small(context, textRenderer, RadioPlayer.ARTISTS[track], SIDE_W + 34, y + 14, Ui.fade(Ui.MUTED, alpha), false);
            text(context, time(RadioPlayer.SECONDS[track]), width - 44, y + 8, Ui.fade(Ui.MUTED, alpha));
        }

        // What's playing, and the controls.
        int mid = middle(), track = RadioPlayer.track;
        Ui.panel(context, GAP, top + GAP / 2, width - GAP, height - GAP, alpha);
        art(context, track, 10, top + 9, 32, alpha);
        int titleRoom = (hers() ? mid - 14 : mid - 92) - 48;
        text(context, RadioPlayer.TITLES[track], 48, top + 13, Ui.fade(on ? PLAYING : Ui.INK, alpha), titleRoom);
        Ui.small(context, textRenderer, textRenderer.trimToWidth(RadioPlayer.ARTISTS[track], (int) (titleRoom / 0.75f)), 48, top + 25, Ui.fade(Ui.MUTED, alpha), false);
        int y = top + 16;
        if (!hers()) {
            Ui.small(context, textRenderer, "shuffle", mid - 86, y - 2, Ui.fade(RadioPlayer.shuffle ? PLAYING : Ui.MUTED, alpha), false);
            text(context, "|<", mid - 34, y - 4, Ui.fade(Ui.INK, alpha));
            text(context, ">|", mid + 24, y - 4, Ui.fade(Ui.INK, alpha));
            Ui.small(context, textRenderer, "repeat", mid + 56, y - 2, Ui.fade(RadioPlayer.repeatOne ? PLAYING : Ui.MUTED, alpha), false);
        }
        if (on) Ui.glow(context, mid, y, 18, 14, Ui.fade(0x50E0283C, alpha));
        circle(context, mid, y, 9, Ui.fade(Ui.INK, alpha));
        int glyph = Ui.fade(0xFF120C10, alpha);
        if (on) {
            context.fill(mid - 3, y - 4, mid - 1, y + 5, glyph);
            context.fill(mid + 2, y - 4, mid + 4, y + 5, glyph);
        } else {
            for (int i = 0; i < 8; i++) context.fill(mid - 3 + i, y - 4 + i / 2, mid - 2 + i, y + 5 - i / 2, glyph);
        }
        float shown = RadioPlayer.elapsed(), whole = RadioPlayer.SECONDS[track];
        int lineL = mid - HALF_LINE, lineR = mid + HALF_LINE, line = top + 37;
        Ui.small(context, textRenderer, time(shown), lineL - 22, line - 2, Ui.fade(Ui.MUTED, alpha), false);
        Ui.small(context, textRenderer, time(whole), lineR + 6, line - 2, Ui.fade(Ui.MUTED, alpha), false);
        context.fill(lineL, line, lineR, line + 2, Ui.fade(TRACK, alpha));
        int done = lineL + (int) ((lineR - lineL) * MathHelper.clamp(shown / whole, 0f, 1f));
        if (done > lineL) Ui.hGradient(context, lineL, line, done, line + 2, Ui.fade(on ? 0xFF901828 : 0xFF6A6266, alpha), Ui.fade(on ? Ui.ACCENT : Ui.INK, alpha));
        int volume = volumeLeft();
        Ui.small(context, textRenderer, "vol", volume - 16, line - 15, Ui.fade(Ui.MUTED, alpha), false);
        context.fill(volume, line - 13, volume + VOLUME_W, line - 11, Ui.fade(TRACK, alpha));
        int knob = volume + (int) (VOLUME_W * RadioPlayer.level);
        if (knob > volume) Ui.hGradient(context, volume, line - 13, knob, line - 11, Ui.fade(0xFF6A6266, alpha), Ui.fade(Ui.INK, alpha));
        circle(context, knob, line - 12, 3, Ui.fade(draggingVolume ? 0xFFF0384C : Ui.INK, alpha));
        m.pop();
    }

    private void setVolume(double mouseX) {
        RadioPlayer.level = MathHelper.clamp((float) ((mouseX - volumeLeft()) / (double) VOLUME_W), 0f, 1f);
        GameSettings.radioLevel = RadioPlayer.level;
        GameSettings.save();
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (closingAt != 0) return true;
        int top = barTop(), mid = middle(), mouth = top + 16, tableTop = tableTop();
        int[] list = RadioPlayer.playlist;
        if (y >= top) {
            if (Math.abs(x - mid) <= 11 && Math.abs(y - mouth) <= 11) {
                send(RadioPlayer.on() ? OFF : RadioPlayer.track);
            } else if (!hers() && Math.abs(y - mouth) <= 9) {
                if (x >= mid - 90 && x < mid - 50) RadioPlayer.shuffle = !RadioPlayer.shuffle;
                else if (x >= mid - 38 && x < mid - 16) send(RadioPlayer.neighbour(-1));
                else if (x >= mid + 18 && x < mid + 40) send(RadioPlayer.neighbour(1));
                else if (x >= mid + 50 && x < mid + 90) RadioPlayer.repeatOne = !RadioPlayer.repeatOne;
            }
            if (x >= volumeLeft() - 4 && x <= volumeLeft() + VOLUME_W + 4 && y >= top + 16 && y <= top + 36) {
                draggingVolume = true;
                setVolume(x);
            }
            return true;
        }
        if (canLookUnder && x < SIDE_W && y > top - 20) {
            send(LOOK_UNDER);
            close();
            return true;
        }
        if (x > SIDE_W && y >= tableTop) {
            int row = (int) ((y - tableTop) / ROW_H);
            if (row < list.length) send(list[row]);
        }
        return true;
    }

    @Override
    public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (draggingVolume) setVolume(x);
        return true;
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        draggingVolume = false;
        return true;
    }

    /** Fades out rather than vanishing; the screen really goes once the fade's done. */
    @Override
    public void close() {
        if (closingAt == 0) closingAt = System.currentTimeMillis();
    }

    @Override
    public void tick() {
        if (closingAt != 0 && System.currentTimeMillis() - closingAt >= CLOSE_MS) super.close();
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
