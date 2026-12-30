package com.kokuhaku.screen;

import com.kokuhaku.KokuhakuClient;
import com.kokuhaku.client.DevShots;
import com.kokuhaku.game.Schedule;
import com.kokuhaku.net.Net;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.List;

/** The ticket machine on the platform: every stop on the line, what it costs, and when you'd be there. */
public class TicketScreen extends Screen implements Motion.Rises {
    /** One stop on the machine's screen. */
    public record Stop(String name, String kana, String romaji, int fare, int minutes) {
    }

    private static final int PANEL_WIDTH = 350, ROW = 17, KANA_COLUMN = 70;
    private static final long DEV_SHOT_MS = 1400, DEV_PICK_MS = 1900;

    private final int from, yen, minute, depart, pick;
    private final List<Stop> stops;
    private final List<MenuButton> rows = new ArrayList<>();
    private final List<Integer> rowStop = new ArrayList<>();
    private final long opened = System.currentTimeMillis();
    private boolean shot;

    public TicketScreen(int from, int yen, int minute, int depart, List<Stop> stops, int pick) {
        super(KokuhakuClient.menuText("Tickets"));
        this.from = from;
        this.yen = yen;
        this.minute = minute;
        this.depart = depart;
        this.stops = stops;
        this.pick = pick;
    }

    public static TicketScreen read(PacketByteBuf buf) {
        int from = buf.readVarInt(), yen = buf.readVarInt(), minute = buf.readVarInt(), depart = buf.readVarInt();
        int count = buf.readVarInt();
        List<Stop> stops = new ArrayList<>();
        for (int i = 0; i < count; i++) stops.add(new Stop(buf.readString(), buf.readString(), buf.readString(), buf.readVarInt(), buf.readVarInt()));
        return new TicketScreen(from, yen, minute, depart, stops, buf.readVarInt());
    }

    private int top() {
        return height / 2 - 30 - stops.size() * ROW / 2 - 14;
    }

    private int left() {
        return width / 2 - PANEL_WIDTH / 2;
    }

    @Override
    protected void init() {
        rows.clear();
        rowStop.clear();
        int x = left() + 14 + KANA_COLUMN, y = top() + 58;
        long now = System.currentTimeMillis();
        for (int i = 0; i < stops.size(); i++) {
            if (i == from) continue;
            Stop stop = stops.get(i);
            int to = i;
            MenuButton b = new MenuButton(x, y, PANEL_WIDTH - 28 - KANA_COLUMN, ROW - 2, KokuhakuClient.menuText(stop.name()), button -> go(to));
            b.active = depart >= 0 && yen >= stop.fare();
            b.appearAt(now + rows.size() * 40L);
            addDrawableChild(b);
            rows.add(b);
            rowStop.add(i);
            y += ROW;
        }
        addDrawableChild(new MenuButton(x, y + 8, PANEL_WIDTH - 28 - KANA_COLUMN, ROW - 2, KokuhakuClient.menuText("Walk away"), b -> close()).appearAt(now + rows.size() * 40L));
    }

    private void go(int to) {
        PacketByteBuf buf = PacketByteBufs.create();
        buf.writeVarInt(to);
        ClientPlayNetworking.send(Net.RIDE_TO, buf);
        close();
    }

    @Override
    public void tick() {
        // Developer testing only: what the machine looks like, then the ticket the tour wants.
        if (pick < 0) return;
        long open = System.currentTimeMillis() - opened;
        if (!shot && open > DEV_SHOT_MS) {
            shot = true;
            if (DevShots.ON) DevShots.take();
        }
        if (open > DEV_PICK_MS) go(pick);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        Ui.backdrop(context, this);
        int x = left(), y = top(), bottom = y + 58 + rows.size() * ROW + 8 + ROW + 18;
        Ui.panel(context, x, y, x + PANEL_WIDTH, bottom, Motion.in(this));
        Ui.heading(context, textRenderer, Text.empty().append(KokuhakuClient.menuText("Tickets  ")).append(Text.literal("きっぷ")), width / 2, y + 8, 1.2f, 1f);
        Stop here = stops.get(from);
        Text at = Text.empty().append(KokuhakuClient.menuText("From " + here.name() + "   ")).append(Text.literal(here.kana()));
        context.drawCenteredTextWithShadow(textRenderer, at, width / 2, y + 30, Ui.SOFT);
        String next = depart < 0 ? "No more trains tonight" : depart == minute ? "Train now boarding" : "Next train " + Schedule.clock(depart);
        Text line = Text.empty().append(KokuhakuClient.menuText(next + "      ")).append(KokuhakuClient.menuText("You have " + Schedule.yen(yen)).styled(s -> s.withColor(0xD8B860)));
        context.drawCenteredTextWithShadow(textRenderer, line, width / 2, y + 42, depart < 0 ? Ui.ACCENT : Ui.MUTED);
        super.render(context, mouseX, mouseY, delta);
        for (int r = 0; r < rows.size(); r++) {
            MenuButton b = rows.get(r);
            Stop stop = stops.get(rowStop.get(r));
            int rowY = b.getY() + (b.getHeight() - 9) / 2;
            int color = b.active ? Ui.SOFT : Ui.FAINT;
            context.drawTextWithShadow(textRenderer, Text.literal(stop.kana()), x + 14, rowY, b.active ? Ui.MUTED : Ui.FAINT);
            String detail = Schedule.yen(stop.fare()) + "   " + stop.minutes() + " min" + (depart >= 0 ? "   arr " + Schedule.clock(depart + stop.minutes()) : "");
            Text t = KokuhakuClient.menuText(detail);
            context.drawTextWithShadow(textRenderer, t, x + PANEL_WIDTH - 14 - textRenderer.getWidth(t), rowY, yen < stop.fare() ? Ui.fade(Ui.ACCENT, 0.7f) : color);
        }
        Ui.small(context, textRenderer, "Trains every 20 minutes, " + Schedule.clock(6 * 60) + " to " + Schedule.clock(22 * 60 + 40), width / 2, bottom - 12, Ui.FAINT, true);
    }
}
