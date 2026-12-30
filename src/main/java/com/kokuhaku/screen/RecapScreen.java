package com.kokuhaku.screen;

import com.kokuhaku.KokuhakuClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/**
 * After the reel: her whole month, day by day. Where she was, who she watched
 * you with, what she dropped and who she killed, beside what people noticed and
 * whether you ever asked them; and at the end, what was true all along. The reel
 * had the worst of what she did; this has everything else. Scroll through it; it
 * was all there.
 */
public class RecapScreen extends Screen {
    private static final int WIDEST = 420, LINE = 10;

    /** One thing that happened: a day's heading, or a line under it. */
    private record Row(boolean heading, String text, String after, String tag, boolean missed) {
    }

    private final List<Row> rows = new ArrayList<>();
    private final List<String> her = new ArrayList<>(), summary = new ArrayList<>(), truths = new ArrayList<>();
    private final Runnable after;
    private final long opened = System.currentTimeMillis();
    private double scroll = 0, shownScroll = 0;
    private int contentHeight = 0;
    private boolean done = false, ran = false;
    private int devStep = 0;
    private static final String LAST_LINE = "It'll be someone else next time.";
    private static final long LEAVE_MS = 900;
    /** The last line is typed when you get down to it, not before. */
    private final com.kokuhaku.client.ui.Typewriter lastLine = new com.kokuhaku.client.ui.Typewriter(LAST_LINE).speed(55).caret(false)
            .style(KokuhakuClient.menuText("").getStyle());
    private boolean lastLineStarted = false;
    private long leavingAt = 0;

    public RecapScreen(NbtCompound data, Runnable after) {
        super(KokuhakuClient.menuText("Her Month"));
        this.after = after;
        for (NbtElement e : data.getList("Her", NbtElement.STRING_TYPE)) her.add(e.asString());
        for (NbtElement e : data.getList("Summary", NbtElement.STRING_TYPE)) summary.add(e.asString());
        for (NbtElement e : data.getList("Truths", NbtElement.STRING_TYPE)) truths.add(e.asString());
        for (NbtElement d : data.getList("Days", NbtElement.COMPOUND_TYPE)) {
            NbtCompound day = (NbtCompound) d;
            rows.add(new Row(true, "Day " + day.getInt("Day") + "  ·  " + day.getString("Weekday"), null, "", false));
            for (NbtElement l : day.getList("Lines", NbtElement.COMPOUND_TYPE)) {
                NbtCompound line = (NbtCompound) l;
                rows.add(new Row(false, line.getString("Text"), line.contains("After") ? line.getString("After") : null, line.getString("Tag"), line.getBoolean("Missed")));
            }
        }
    }

    @Override
    protected void init() {
        GLFW.glfwSetInputMode(client.getWindow().getHandle(), GLFW.GLFW_CURSOR, GLFW.GLFW_CURSOR_NORMAL);
        addDrawableChild(new com.kokuhaku.client.ui.AnimatedButton(width / 2 - 34, height - 21, 68, 16, KokuhakuClient.menuText("Go on"), b -> goOn()).entrance(0, 900));
    }

    /** Down into the dark, and then whatever's next. */
    private void goOn() {
        if (done) return;
        done = true;
        leavingAt = System.currentTimeMillis();
        com.kokuhaku.client.ui.UiSounds.play("kokuhaku:v2.transition_whoosh", 0.5f, 0.7f);
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return false;
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        switch (keyCode) {
            case GLFW.GLFW_KEY_DOWN, GLFW.GLFW_KEY_S -> scroll += 30;
            case GLFW.GLFW_KEY_UP, GLFW.GLFW_KEY_W -> scroll -= 30;
            case GLFW.GLFW_KEY_PAGE_DOWN, GLFW.GLFW_KEY_SPACE -> scroll += view() - 30;
            case GLFW.GLFW_KEY_PAGE_UP -> scroll -= view() - 30;
            case GLFW.GLFW_KEY_HOME -> scroll = 0;
            case GLFW.GLFW_KEY_END -> scroll = contentHeight;
            case GLFW.GLFW_KEY_ESCAPE, GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> goOn();
            default -> {
                return super.keyPressed(keyCode, scanCode, modifiers);
            }
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double amount) {
        scroll -= amount * 22;
        return true;
    }

    private int top() {
        return 34;
    }

    private int view() {
        return height - 26 - top();
    }

    @Override
    public void tick() {
        if (done && !ran && System.currentTimeMillis() - leavingAt > LEAVE_MS) {
            ran = true;
            after.run();
            return;
        }
        // Developer testing only: a photograph at the top, half way down and at the end.
        if (com.kokuhaku.client.DevShots.ON && "recap".equals(System.getenv("KOKUHAKU_STAGE"))) {
            long t = System.currentTimeMillis() - opened;
            if (devStep == 0 && t > 2500) step(() -> {});
            else if (devStep == 1 && t > 3500) step(() -> scroll = contentHeight * 0.45);
            else if (devStep == 2 && t > 5000) step(() -> {});
            else if (devStep == 3 && t > 6000) step(() -> scroll = contentHeight);
            else if (devStep == 4 && t > 7500) step(() -> {});
        }
    }

    private void step(Runnable r) {
        r.run();
        if (devStep % 2 == 0) com.kokuhaku.client.DevShots.take();
        devStep++;
    }

    private int color(String tag) {
        return switch (tag) {
            case "death" -> Ui.ACCENT;
            case "clue" -> Ui.INK;
            case "found" -> 0xFFE0A85C;
            case "you" -> 0xFF7C98C8;
            case "other" -> 0xFF6C6268;
            case "watch" -> 0xFF8C7C80;
            default -> 0xFFB0A8AC;
        };
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        long now = System.currentTimeMillis();
        float in = Ui.easeOut((now - opened) / 700f);
        context.fill(0, 0, width, height, 0xFF000000);
        Ui.glow(context, width / 2f, height * 0.4f, width * 0.5f, height * 0.5f, Ui.fade(0x18500008, in));
        Ui.heading(context, textRenderer, title, width / 2, 10, 1.4f, in);

        int wide = Math.min(WIDEST, width - 40), left = (width - wide) / 2;
        contentHeight = Math.max(0, measure(wide) - view() + 12);
        scroll = Math.max(0, Math.min(scroll, contentHeight));
        shownScroll += (scroll - shownScroll) * 0.35;
        if (Math.abs(scroll - shownScroll) < 0.5) shownScroll = scroll;

        context.enableScissor(0, top(), width, height - 24);
        int y = top() + 6 - (int) shownScroll + (int) ((1f - in) * 10);
        for (String line : her) {
            for (OrderedText part : textRenderer.wrapLines(KokuhakuClient.menuText(line), wide)) {
                context.drawCenteredTextWithShadow(textRenderer, part, width / 2, y, Ui.fade(Ui.INK, in));
                y += LINE + 1;
            }
        }
        y += 3;
        for (String line : summary) {
            for (OrderedText part : textRenderer.wrapLines(Text.literal(line), wide)) {
                context.drawCenteredTextWithShadow(textRenderer, part, width / 2, y, Ui.fade(Ui.SOFT, in));
                y += LINE;
            }
        }
        y += 8;
        for (Row row : rows) {
            if (row.heading()) {
                y += 6;
                Ui.diamond(context, left + 2, y + 4, Ui.fade(Ui.ACCENT, in));
                context.drawTextWithShadow(textRenderer, KokuhakuClient.menuText(row.text()), left + 9, y, Ui.fade(Ui.INK, in));
                Ui.trailLine(context, left + 9, left + wide, y + 11, Ui.fade(0x60E0283C, in));
                y += 16;
                continue;
            }
            int bar = color(row.tag());
            List<OrderedText> parts = textRenderer.wrapLines(Text.literal(row.text()), wide - 12);
            int start = y;
            for (OrderedText part : parts) {
                context.drawTextWithShadow(textRenderer, part, left + 10, y, Ui.fade(row.tag().equals("other") || row.tag().equals("watch") ? Ui.SOFT : Ui.lerpColor(bar, Ui.INK, 0.5f), in));
                y += LINE;
            }
            if (row.after() != null) {
                for (OrderedText part : textRenderer.wrapLines(Text.literal(row.after()), wide - 14)) {
                    context.drawTextWithShadow(textRenderer, part, left + 14, y, Ui.fade(row.missed() ? 0xFFD06070 : Ui.MUTED, in));
                    y += LINE;
                }
            }
            context.fill(left + 4, start, left + 6, y - 1, Ui.fade(bar, in * 0.9f));
            y += 4;
        }
        if (!truths.isEmpty()) {
            // What was true all along, under a last rule: the board, the rumours, the other things at your door.
            y += 10;
            int rule = Ui.fade(0x60E0283C, in), mid = left + wide / 2;
            Ui.hGradient(context, left + wide / 5f, y, mid, y + 1, rule & 0xFFFFFF, rule);
            Ui.hGradient(context, mid, y, left + wide * 4 / 5f, y + 1, rule, rule & 0xFFFFFF);
            y += 9;
            for (String line : truths) {
                for (OrderedText part : textRenderer.wrapLines(Text.literal(line), wide - 20)) {
                    context.drawCenteredTextWithShadow(textRenderer, part, width / 2, y, Ui.fade(Ui.SOFT, in));
                    y += LINE;
                }
                y += 3;
            }
        }
        y += 8;
        // Typed once you've got down to it: the last thing on the page.
        if (!lastLineStarted && y < height - 30) {
            lastLineStarted = true;
            lastLine.start(400);
        }
        lastLine.draw(context, textRenderer, width / 2 - textRenderer.getWidth(KokuhakuClient.menuText(LAST_LINE)) / 2, y, Ui.fade(Ui.MUTED, in));
        y += LINE;
        context.disableScissor();

        // The edges melt into the dark, and a thin track down the side says where you are.
        context.draw();
        context.getMatrices().push();
        context.getMatrices().translate(0, 0, 200);
        if (shownScroll > 1) context.fillGradient(0, top(), width, top() + 14, 0xFF000000, 0x00000000);
        if (shownScroll < contentHeight - 1) context.fillGradient(0, height - 38, width, height - 24, 0x00000000, 0xFF000000);
        context.getMatrices().pop();
        if (contentHeight > 0) {
            int view = view(), total = view + contentHeight, x = left + wide + 8;
            context.fill(x, top(), x + 1, top() + view, 0x20FFFFFF);
            int thumb = Math.max(14, view * view / total);
            int at = top() + (int) ((view - thumb) * (shownScroll / Math.max(1.0, contentHeight)));
            context.fill(x - 1, at, x + 2, at + thumb, 0x90E0283C);
        }
        Ui.small(context, textRenderer, "Scroll to read it all", left, height - 16, Ui.fade(Ui.FAINT, in), false);
        super.render(context, mouseX, mouseY, delta);
        if (done) {
            context.draw();
            context.getMatrices().push();
            context.getMatrices().translate(0, 0, 300);
            context.fill(0, 0, width, height, (int) (Ui.easeInOut((System.currentTimeMillis() - leavingAt) / (float) LEAVE_MS) * 255) << 24);
            context.getMatrices().pop();
        }
    }

    /** How tall everything is at this width. Kept in step with render. */
    private int measure(int wide) {
        int y = 6;
        for (String line : her) y += textRenderer.wrapLines(KokuhakuClient.menuText(line), wide).size() * (LINE + 1);
        y += 3;
        for (String line : summary) y += textRenderer.wrapLines(Text.literal(line), wide).size() * LINE;
        y += 8;
        for (Row row : rows) {
            if (row.heading()) {
                y += 22;
                continue;
            }
            y += textRenderer.wrapLines(Text.literal(row.text()), wide - 12).size() * LINE;
            if (row.after() != null) y += textRenderer.wrapLines(Text.literal(row.after()), wide - 14).size() * LINE;
            y += 4;
        }
        if (!truths.isEmpty()) {
            y += 19;
            for (String line : truths) y += textRenderer.wrapLines(Text.literal(line), wide - 20).size() * LINE + 3;
        }
        return y + 8 + LINE * 2;
    }

    private void smallText(DrawContext context, OrderedText text, int x, int y, int color) {
        var m = context.getMatrices();
        m.push();
        m.translate(x, y, 0);
        m.scale(0.75f, 0.75f, 1f);
        context.drawTextWithShadow(textRenderer, text, 0, 0, color);
        m.pop();
    }
}
