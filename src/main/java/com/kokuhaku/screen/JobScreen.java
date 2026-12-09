package com.kokuhaku.screen;

import com.kokuhaku.KokuhakuClient;
import com.kokuhaku.game.Job;
import com.kokuhaku.game.Schedule;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;

import java.util.List;

/** The staff notice for a job: what it is, what it pays, and the rules. Work a shift, or leave it. */
public class JobScreen extends Screen {
    private static final int PANEL_W = 280;
    private final Job job;
    private final int yen;
    private final long opened = System.currentTimeMillis();

    public JobScreen(Job job, int yen) {
        super(KokuhakuClient.menuText(job.title));
        this.job = job;
        this.yen = yen;
    }

    /** A few of the things you'll be handling, across the top of the notice. */
    private int[] pictures() {
        return switch (job) {
            case KONBINI -> new int[]{Goods.ONIGIRI, Goods.MELON_BREAD, Goods.GREEN_TEA, Goods.RAMEN};
            case KIOSK -> new int[]{Goods.TICKET, Goods.NEWSPAPER, Goods.COFFEE, Goods.UMBRELLA};
            case LIBRARY -> new int[]{Goods.BOOK, Goods.BOOK + 3, Goods.BOOK + 1, Goods.BOOK + 6};
        };
    }

    private List<OrderedText> about() {
        return textRenderer.wrapLines(KokuhakuClient.menuText(job.description), PANEL_W - 32);
    }

    private int panelHeight() {
        return 160 + about().size() * 10;
    }

    private int top() {
        return Math.max(4, height / 2 - panelHeight() / 2);
    }

    @Override
    protected void init() {
        int x = width / 2 - PANEL_W / 2 + 16, y = top() + panelHeight() - 44;
        long now = System.currentTimeMillis();
        addDrawableChild(new MenuButton(x, y, PANEL_W - 32, 16,
                KokuhakuClient.menuText("Work a " + job.hours + " hour shift   +" + Schedule.yen(job.pay())), b -> {
            client.setScreen(new TillScreen(job));
        }).appearAt(now + 120));
        addDrawableChild(new MenuButton(x, y + 18, PANEL_W - 32, 16, KokuhakuClient.menuText("Not today"), b -> close()).appearAt(now + 180));
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        Ui.backdrop(context, this);
        float in = Ui.easeOut(Ui.progress(opened, 260));
        int cx = width / 2, l = cx - PANEL_W / 2, r = cx + PANEL_W / 2, t = top() + (int) ((1f - in) * 6);
        Ui.panel(context, l, t, r, t + panelHeight(), in);
        // A small kanji tag in the corner, as staff notices have: 募集, "wanted".
        context.drawTextWithShadow(textRenderer, Text.literal("募集"), r - 12 - textRenderer.getWidth("募集"), t + 7, Ui.fade(0xFF8A3040, in));
        Ui.heading(context, textRenderer, title, cx, t + 8, 1.2f, in);
        // What you'll be handling, on a little shelf.
        int[] pics = pictures();
        int picW = 30, picsX = cx - (pics.length * picW) / 2, picsY = t + 30;
        context.fill(l + 40, picsY + 24, r - 40, picsY + 25, Ui.fade(0x30FFFFFF, in));
        for (int i = 0; i < pics.length; i++) {
            float pop = Ui.easeOut(Ui.progress(opened + 80 + i * 60L, 300));
            if (pop <= 0.02f) continue;
            Goods.draw(context, pics[i], picsX + i * picW + 3, picsY + (1f - pop) * 6, 1.5f);
        }
        int y = picsY + 32;
        for (OrderedText line : about()) {
            context.drawCenteredTextWithShadow(textRenderer, line, cx, y, Ui.fade(Ui.SOFT, in));
            y += 10;
        }
        y += 6;
        // The terms, set out like a notice: what on the left, how much on the right.
        y = term(context, l, r, y, "Shift", job.hours + " hours", Ui.SOFT, in);
        y = term(context, l, r, y, "Pay", Schedule.yen(job.yenPerHour) + " an hour", 0xFFD8B860, in);
        y = term(context, l, r, y, "Mistakes", "-" + Schedule.yen(400) + " each. Four, and you're sent home", Ui.fade(0xFFC85060, 1f), in);
        Ui.small(context, textRenderer, "You have " + Schedule.yen(yen) + "   ·   coworkers love to gossip", cx, y + 3, Ui.fade(Ui.MUTED, in), true);
        super.render(context, mouseX, mouseY, delta);
    }

    private int term(DrawContext context, int l, int r, int y, String what, String value, int color, float in) {
        Ui.small(context, textRenderer, what.toUpperCase(java.util.Locale.ROOT), l + 18, y + 1, Ui.fade(Ui.FAINT, in), false);
        Text v = KokuhakuClient.menuText(value);
        float s = textRenderer.getWidth(v) > r - l - 90 ? 0.75f : 1f;
        if (s < 1f) Ui.small(context, textRenderer, value, r - 18 - (int) (textRenderer.getWidth(v) * s), y + 1, Ui.fade(color, in), false);
        else context.drawTextWithShadow(textRenderer, v, r - 18 - textRenderer.getWidth(v), y, Ui.fade(color, in));
        return y + 11;
    }
}
