package com.kokuhaku.screen;

import com.kokuhaku.KokuhakuClient;
import com.kokuhaku.game.Job;
import com.kokuhaku.game.Schedule;
import com.kokuhaku.net.Net;
import com.mojang.blaze3d.systems.RenderSystem;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.sound.SoundEvent;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * A shift: customers come up one at a time with something to ring up, and you find
 * its code among six near-identical keys, against a clock that gets shorter. A wrong
 * key or a timeout is a mistake: each one comes off your pay, and four gets you sent
 * home. At the end the till prints your slip and you clock out.
 */
public class TillScreen extends Screen implements Motion.Rises {
    private static final int ROUNDS = 12, SENT_HOME_AT = 4, DOCKED = 400;
    private static final int PANEL_W = 300, PANEL_H = 192, KEY_W = 84, KEY_H = 24, KEY_GAP = 8;
    private static final long FEEDBACK_MS = 520, ARRIVE_MS = 340, PRINT_MS = 1100, CLOCK_OUT_MS = 7000;

    /** Something to ring up, and its picture in goods.png. */
    private record Item(String name, int picture) {
    }

    private static final Item[] GROCERY = {new Item("Melon Bread", Goods.MELON_BREAD), new Item("Onigiri", Goods.ONIGIRI),
            new Item("Green Tea", Goods.GREEN_TEA), new Item("Instant Ramen", Goods.RAMEN), new Item("Milk", Goods.MILK),
            new Item("Eggs", Goods.EGGS), new Item("Rice 5kg", Goods.RICE), new Item("Curry Roux", Goods.CURRY),
            new Item("Pocky", Goods.POCKY), new Item("Tofu", Goods.TOFU), new Item("Natto", Goods.NATTO), new Item("Soy Sauce", Goods.SOY_SAUCE)};
    private static final Item[] KIOSK = {new Item("Ticket to Chinetsu", Goods.TICKET), new Item("Ticket to Minami", Goods.TICKET_MINAMI),
            new Item("Return to Kita", Goods.TICKET_RETURN), new Item("Gum", Goods.GUM), new Item("Newspaper", Goods.NEWSPAPER),
            new Item("Rice Ball", Goods.ONIGIRI), new Item("Canned Coffee", Goods.COFFEE), new Item("Umbrella", Goods.UMBRELLA)};
    private static final String[] TITLES = {"Kokoro", "Snow Country", "Rashomon", "Botchan", "No Longer Human", "The Gate", "Kusamakura", "The Pillow Book"};
    private static final Item[] LIBRARY = new Item[TITLES.length];

    static {
        for (int i = 0; i < TITLES.length; i++) LIBRARY[i] = new Item(TITLES[i], Goods.BOOK + i % Goods.BOOKS);
    }

    private static final String[] PEOPLE = {"An old man", "A tired office worker", "A mother and child", "A student you half know", "A woman in a hurry", "Someone who won't look at you"};

    private final Job job;
    private final Random random = new Random();
    private final List<String> codes = new ArrayList<>();
    private int round = 0;
    private int mistakes = 0;
    private Item item = null;
    private String code = "";
    private String person = "";
    private long roundStart;
    private boolean sent = false;
    /** The key last pressed (-1 for a timeout), whether it was right, and when: the moment between customers. */
    private int pressed = -1;
    private boolean right = false;
    private long answeredAt = 0L, finishedAt = 0L, dockedAt = 0L;

    public TillScreen(Job job) {
        super(KokuhakuClient.menuText(job.title));
        this.job = job;
    }

    private long limit() {
        return Math.max(1800, 4500 - round * 220L);
    }

    private String newCode() {
        return String.format("%04d", 1000 + random.nextInt(9000));
    }

    private boolean answering() {
        return answeredAt != 0L;
    }

    private boolean finished() {
        return finishedAt != 0L;
    }

    private void nextRound() {
        Item[] items = switch (job) {
            case KONBINI -> GROCERY;
            case KIOSK -> KIOSK;
            case LIBRARY -> LIBRARY;
        };
        item = items[random.nextInt(items.length)];
        person = PEOPLE[random.nextInt(PEOPLE.length)];
        code = newCode();
        codes.clear();
        codes.add(code);
        // Near-identical codes, so you have to actually read them.
        while (codes.size() < 6) {
            char[] c = code.toCharArray();
            c[random.nextInt(4)] = (char) ('0' + random.nextInt(10));
            String decoy = new String(c);
            if (!codes.contains(decoy)) codes.add(decoy);
        }
        Collections.shuffle(codes, random);
        pressed = -1;
        answeredAt = 0L;
        roundStart = System.currentTimeMillis();
        clearAndInit();
    }

    private int left() {
        return width / 2 - PANEL_W / 2;
    }

    private int top() {
        return Math.max(4, height / 2 - PANEL_H / 2);
    }

    @Override
    protected void init() {
        if (item == null) {
            nextRound();
            return;
        }
        if (finished()) {
            Text out = KokuhakuClient.menuText("Clock out");
            int w = textRenderer.getWidth(out) + 16;
            addDrawableChild(new MenuButton(width / 2 - w / 2, top() + PANEL_H - 28, w, 16, out, b -> finish()).appearAt(finishedAt + PRINT_MS));
            return;
        }
        int x = left() + (PANEL_W - (KEY_W * 3 + KEY_GAP * 2)) / 2, y = top() + 114;
        for (int i = 0; i < codes.size(); i++) {
            int index = i;
            Key key = new Key(index, x + (i % 3) * (KEY_W + KEY_GAP), y + (i / 3) * (KEY_H + 6), KokuhakuClient.menuText(codes.get(i)), b -> scan(index));
            key.active = !answering();
            addDrawableChild(key);
        }
    }

    private void play(SoundEvent sound, float pitch, float volume) {
        client.getSoundManager().play(PositionedSoundInstance.master(sound, pitch, volume));
    }

    /** A key's been pressed, or the clock's run out (-1). */
    private void scan(int key) {
        if (answering() || finished() || sent) return;
        pressed = key;
        right = key >= 0 && codes.get(key).equals(code);
        answeredAt = System.currentTimeMillis();
        if (right) {
            // The scanner's beep: two quick notes, the second a little higher.
            play(SoundEvents.BLOCK_NOTE_BLOCK_BIT.value(), 1.9f, 0.7f);
        } else {
            mistakes++;
            dockedAt = answeredAt;
            play(SoundEvents.BLOCK_NOTE_BLOCK_BASS.value(), 0.6f, 0.9f);
        }
        for (var child : children()) if (child instanceof Key k) k.active = false;
    }

    /** What the shift's worth so far, as the server will work it out. */
    private int pay() {
        return Math.max(0, job.pay() - mistakes * DOCKED);
    }

    private void endOfShift() {
        finishedAt = System.currentTimeMillis();
        play(SoundEvents.BLOCK_NOTE_BLOCK_CHIME.value(), 1.2f, 0.8f);
        clearAndInit();
    }

    private void finish() {
        send();
        close();
    }

    private void send() {
        if (sent) return;
        sent = true;
        PacketByteBuf buf = PacketByteBufs.create();
        buf.writeVarInt(job.ordinal());
        buf.writeVarInt(mistakes);
        ClientPlayNetworking.send(Net.SHIFT_DONE, buf);
    }

    @Override
    public void removed() {
        // Whatever took the screen away, a finished shift still counts.
        if (finished()) send();
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (finished()) {
            if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER || keyCode == GLFW.GLFW_KEY_SPACE || keyCode == GLFW.GLFW_KEY_ESCAPE) {
                if (System.currentTimeMillis() - finishedAt > PRINT_MS / 2) finish();
                return true;
            }
            return super.keyPressed(keyCode, scanCode, modifiers);
        }
        // The keys are numbered left to right, top row first, on the number row or the keypad.
        int n = keyCode >= GLFW.GLFW_KEY_1 && keyCode <= GLFW.GLFW_KEY_6 ? keyCode - GLFW.GLFW_KEY_1
                : keyCode >= GLFW.GLFW_KEY_KP_1 && keyCode <= GLFW.GLFW_KEY_KP_6 ? keyCode - GLFW.GLFW_KEY_KP_1 : -1;
        if (n >= 0 && n < codes.size()) {
            if (!answering()) {
                play(SoundEvents.UI_BUTTON_CLICK.value(), 1f, 0.25f);
                scan(n);
            }
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void tick() {
        if (sent) return;
        long now = System.currentTimeMillis();
        if (finished()) {
            if (now - finishedAt > CLOCK_OUT_MS) finish();
            return;
        }
        if (answering()) {
            if (now - answeredAt < FEEDBACK_MS) return;
            round++;
            if (round >= ROUNDS) endOfShift();
            else nextRound();
            return;
        }
        if (now - roundStart > limit()) scan(-1);
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return false;
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    // ---- Drawing ---------------------------------------------------------------------------

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        Ui.backdrop(context, this);
        long now = System.currentTimeMillis();
        int l = left(), t = top(), r = l + PANEL_W, b = t + PANEL_H, cx = width / 2;
        // A wrong key jolts the whole till a little.
        float jolt = dockedAt == 0L ? 0f : 1f - Ui.progress(dockedAt, 260);
        int shake = (int) (Math.sin(now / 18.0) * 3 * jolt);
        var m = context.getMatrices();
        m.push();
        m.translate(shake, 0, 0);
        Ui.panel(context, l, t, r, b, 1f);
        Ui.heading(context, textRenderer, title, cx, t + 8, 1.1f, 1f);
        status(context, l, t, r, now);
        if (finished()) slip(context, l, t, r, now);
        else counter(context, l, t, r, now);
        m.pop();
        super.render(context, mouseX, mouseY, delta);
        if (!finished()) Ui.small(context, textRenderer, "Click the matching code, or press 1 to 6", cx, b - 11, Ui.FAINT, true);
    }

    /** Under the heading: which customer, the mistakes you've got left, and your pay. */
    private void status(DrawContext context, int l, int t, int r, long now) {
        int y = t + 30;
        int served = Math.min(ROUNDS, round + (finished() ? 0 : 1));
        Ui.small(context, textRenderer, finished() ? "Shift over" : "Customer " + served + " of " + ROUNDS, l + 14, y, Ui.MUTED, false);
        // Four marks: each mistake fills one in red. The last one sends you home.
        int pipsX = r / 2 + l / 2 - (SENT_HOME_AT * 9) / 2;
        for (int i = 0; i < SENT_HOME_AT; i++) {
            int px = pipsX + i * 9 + 3, py = y + 3;
            boolean used = i < mistakes;
            float pop = used && i == mistakes - 1 ? 1f - Ui.progress(dockedAt, 300) : 0f;
            if (used) {
                if (pop > 0f) Ui.glow(context, px, py, 6 + 4 * pop, 6 + 4 * pop, Ui.fade(0x60E0283C, pop));
                Ui.diamond(context, px, py, Ui.ACCENT);
            } else {
                Ui.diamond(context, px, py, i == SENT_HOME_AT - 1 ? 0xFF5A2830 : 0xFF3A3438);
            }
        }
        // Your pay, and what the last mistake took off it rising away.
        String pay = "Pay " + Schedule.yen(pay());
        int payColor = mistakes >= SENT_HOME_AT ? Ui.ACCENT : 0xFFD8B860;
        Text payText = KokuhakuClient.menuText(pay);
        Ui.small(context, textRenderer, pay, r - 14 - (int) (textRenderer.getWidth(payText) * 0.75f), y, payColor, false);
        float docked = dockedAt == 0L ? 1f : Ui.progress(dockedAt, 900);
        if (docked < 1f) {
            Ui.small(context, textRenderer, "-" + Schedule.yen(DOCKED), r - 30, y - 4 - (int) (10 * Ui.easeOut(docked)), Ui.fade(Ui.ACCENT, 1f - docked), false);
        }
        Ui.fadeLine(context, l + 10, r - 10, y + 10, 0x30FFFFFF);
    }

    /** The counter: what's being bought slides up, its code waits to be read, and the clock runs down beneath it. */
    private void counter(DrawContext context, int l, int t, int r, long now) {
        int top = t + 46, bottom = t + 100;
        // The counter top: dark wood, a lighter front edge, and a moving belt at the konbini.
        context.fillGradient(l + 10, top, r - 10, bottom, 0xFF1E1618, 0xFF120C0E);
        context.fill(l + 10, bottom - 3, r - 10, bottom - 2, 0x30FFFFFF);
        context.fill(l + 10, bottom - 2, r - 10, bottom, 0xFF0A0608);
        float arrive = Ui.easeOut(Ui.progress(roundStart, ARRIVE_MS));
        if (job == Job.KONBINI) {
            // The belt's ridges, moving while the shopping comes up.
            int shift = (int) (arrive * 30);
            for (int x = l + 12 + (shift % 10); x < l + 84; x += 10) context.fill(x, bottom - 12, x + 1, bottom - 4, 0x18FFFFFF);
        }
        float leave = answering() && right ? Ui.easeInOut(Ui.progress(answeredAt, FEEDBACK_MS)) : 0f;
        float alpha = 1f - leave;
        // The item comes in from the left and, rung up, goes on to the right.
        float itemX = l + 22 - (1f - arrive) * 34 + leave * 26;
        int size = 3;
        if (alpha > 0.02f) {
            Ui.glow(context, itemX + 24, bottom - 6, 28, 5, Ui.fade(0x50000000, alpha));
            RenderSystem.enableBlend();
            RenderSystem.setShaderColor(1f, 1f, 1f, alpha * arrive);
            Goods.draw(context, item.picture(), itemX, bottom - 8 - 16 * size, size);
            RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
        }
        // What it is and who's buying it.
        int textX = l + 92, slide = (int) ((1f - arrive) * 10);
        context.drawTextWithShadow(textRenderer, KokuhakuClient.menuText(item.name()), textX + slide, top + 6, Ui.fade(0xFFF2D6DA, arrive));
        Ui.small(context, textRenderer, person, textX + slide, top + 17, Ui.fade(Ui.MUTED, arrive), false);
        label(context, textX + slide, top + 28, arrive, now);
        // The clock: a dark track and what's left of it, going red near the end, held still once you've answered.
        long used = answering() ? answeredAt - roundStart : now - roundStart;
        float frac = 1f - Math.min(1f, used / (float) limit());
        int barL = l + 14, barR = r - 14, barY = bottom + 6;
        context.fill(barL, barY, barR, barY + 3, 0xA0000000);
        boolean late = frac < 0.3f;
        int from = late ? 0xFF901828 : 0xFF5A5258, to = late ? Ui.ACCENT : 0xFFB0A8AC;
        if (late && !answering()) to = Ui.lerpColor(to, 0xFFFF8090, 0.5f + 0.5f * (float) Math.sin(now / 60.0));
        if (frac > 0f) Ui.hGradient(context, barL + 1, barY + 1, barL + 1 + (barR - barL - 2) * frac, barY + 2, from, to);
        // A timeout says so where the item was.
        if (answering() && pressed < 0) {
            float in = Ui.easeOut(Ui.progress(answeredAt, 200));
            context.drawCenteredTextWithShadow(textRenderer, KokuhakuClient.menuText("Too slow"), l + 46, top + 18, Ui.fade(Ui.ACCENT, in));
        }
    }

    /** The code on the item: a barcode sticker, a ticket's printed number, or the label on a book's spine. */
    private void label(DrawContext context, int x, int y, float in, long now) {
        Text digits = KokuhakuClient.menuText(code);
        int stickerW = 46 + textRenderer.getWidth(digits), stickerH = 15;
        float wrong = answering() && !right ? 1f - Ui.progress(answeredAt, 400) : 0f;
        int nudge = (int) (Math.sin(now / 22.0) * 2 * wrong);
        x += nudge;
        int paper = job == Job.KIOSK ? 0xFFF2E6C8 : job == Job.LIBRARY ? 0xFFF4F0E4 : 0xFFEDE9E4;
        context.fill(x - 1, y - 1, x + stickerW + 1, y + stickerH + 1, Ui.fade(0x80000000, in));
        context.fill(x, y, x + stickerW, y + stickerH, Ui.fade(paper, in));
        if (job == Job.LIBRARY) {
            // A spine label: a coloured band across the top, as the library's are.
            context.fill(x, y, x + stickerW, y + 3, Ui.fade(0xFF3060B0, in));
        } else if (job == Job.KIOSK) {
            // A ticket's magnetic stripe along the bottom.
            context.fill(x, y + stickerH - 3, x + stickerW, y + stickerH, Ui.fade(0xFF3A3438, in));
        }
        // The bars: the same every time for the same code.
        Random bars = new Random(code.hashCode());
        int barTop = job == Job.LIBRARY ? y + 5 : y + 2, barBottom = job == Job.KIOSK ? y + stickerH - 5 : y + stickerH - 2;
        for (int bx = 3; bx < 36; ) {
            int bar = 1 + bars.nextInt(2);
            context.fill(x + bx, barTop, x + bx + bar, barBottom, Ui.fade(0xFF141016, in));
            bx += bar + 1 + bars.nextInt(2);
        }
        context.drawText(textRenderer, digits, x + 40, y + (stickerH - 8) / 2 + (job == Job.LIBRARY ? 1 : 0), Ui.fade(0xFF141016, in), false);
        // Rung up: the scanner's light sweeps it, green if it's right and red if it isn't.
        if (answering() && pressed >= 0) {
            float p = Ui.progress(answeredAt, 260);
            int glow = right ? 0x5AF0A0 : 0xE0283C;
            int sweep = x + (int) (stickerW * p);
            context.fill(sweep - 1, y - 2, sweep + 1, y + stickerH + 2, Ui.fade(0xFF000000 | glow, 1f - p * 0.6f));
            context.fill(x, y, x + stickerW, y + stickerH, Ui.fade(0x60000000 | glow, (1f - Ui.progress(answeredAt, FEEDBACK_MS)) * 0.8f));
        }
    }

    /** The end of the shift: the till prints a slip of what you rang up and what you've earned. */
    private void slip(DrawContext context, int l, int t, int r, long now) {
        float print = Ui.easeOut(Ui.progress(finishedAt, PRINT_MS));
        // What it says, and the figure set against the right edge, as a till prints it.
        String[][] lines = {
                {job.title.toUpperCase(java.util.Locale.ROOT), ""},
                {job.hours + " hour shift", ""},
                {"", ""},
                {"Rung up", (ROUNDS - mistakes) + " / " + ROUNDS},
                {"Mistakes " + mistakes, mistakes > 0 ? "-" + Schedule.yen(mistakes * DOCKED) : "-"},
                {"", ""},
                {"PAY", Schedule.yen(pay())},
        };
        int slipW = 150, slipH = 14 + lines.length * 10, cx = (l + r) / 2;
        int slipTop = t + 46, shown = (int) (slipH * print);
        // Printed from the top down, as if it were coming out of the till.
        context.fill(cx - slipW / 2 - 2, slipTop - 2, cx + slipW / 2 + 2, slipTop, 0xFF0A0608);
        context.enableScissor(cx - slipW / 2 - 4, slipTop, cx + slipW / 2 + 4, slipTop + shown + 1);
        Ui.shadow(context, cx - slipW / 2, slipTop, cx + slipW / 2, slipTop + slipH, 1f);
        context.fillGradient(cx - slipW / 2, slipTop, cx + slipW / 2, slipTop + slipH, 0xFFF4F0E8, 0xFFE4DED4);
        // A torn edge along the bottom.
        for (int x = cx - slipW / 2; x < cx + slipW / 2; x += 4) context.fill(x, slipTop + slipH, x + 2, slipTop + slipH + 1, 0xFFE4DED4);
        TextRenderer tr = MinecraftClient.getInstance().textRenderer;
        int y = slipTop + 7;
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i][0], figure = lines[i][1];
            int color = i == lines.length - 1 ? 0xFF141016 : i == 4 && mistakes > 0 ? 0xFFA01828 : 0xFF4A4448;
            if (i == 0) context.drawText(tr, Text.literal(line), cx - tr.getWidth(line) / 2, y, 0xFF141016, false);
            else context.drawText(tr, Text.literal(line), cx - slipW / 2 + 10, y, color, false);
            if (!figure.isEmpty()) context.drawText(tr, Text.literal(figure), cx + slipW / 2 - 10 - tr.getWidth(figure), y, color, false);
            if (i == lines.length - 2) context.fill(cx - slipW / 2 + 8, y + 4, cx + slipW / 2 - 8, y + 5, 0x40141016);
            y += 10;
        }
        context.disableScissor();
        // The verdict underneath, once it's printed.
        float said = Ui.easeOut(Ui.progress(finishedAt + PRINT_MS / 2, 500));
        String verdict = mistakes == 0 ? "Not one wrong. The manager nods at you."
                : mistakes >= SENT_HOME_AT ? "The manager's waiting by the door for you."
                : mistakes == 1 ? "One slip. Nobody minds." : "The manager's noticed.";
        if (said > 0.02f) context.drawCenteredTextWithShadow(textRenderer, KokuhakuClient.menuText(verdict), cx, slipTop + slipH + 8,
                Ui.fade(mistakes >= SENT_HOME_AT ? Ui.ACCENT : Ui.SOFT, said));
    }

    /** One key on the till: a raised button with the code on it and its number in the corner. */
    private final class Key extends MenuButton {
        private final int index;

        Key(int index, int x, int y, Text message, PressAction onPress) {
            super(x, y, KEY_W, KEY_H, message, onPress);
            this.index = index;
        }

        @Override
        protected void renderButton(DrawContext context, int mouseX, int mouseY, float delta) {
            step();
            float h = hovered();
            int x = getX(), y = getY(), w = getWidth(), ht = getHeight();
            boolean chosen = answering() && pressed == index;
            boolean theOne = answering() && codes.get(index).equals(code);
            float flash = answering() ? 1f - Ui.progress(answeredAt, FEEDBACK_MS) : 0f;
            // Pressed in: it sinks a pixel.
            int down = chosen ? 1 : 0, lift = !answering() && h > 0.5f ? -1 : 0;
            y += down + lift;
            context.fill(x, y + ht, x + w, y + ht + 2 - down, 0xC0000000);
            int topColor = Ui.lerpColor(0xFF2A2226, 0xFF3A262C, h), bottomColor = Ui.lerpColor(0xFF181214, 0xFF22141A, h);
            if (chosen) {
                int hit = right ? 0xFF2A6A44 : 0xFF7A1C28;
                topColor = Ui.lerpColor(topColor, hit, flash);
                bottomColor = Ui.lerpColor(bottomColor, hit, flash * 0.7f);
            } else if (theOne && !right) {
                // Got it wrong: the right key shows itself, so you learn to read them.
                topColor = Ui.lerpColor(topColor, 0xFF1E4A32, flash);
            }
            context.fillGradient(x, y, x + w, y + ht, topColor, bottomColor);
            int frame = chosen ? Ui.fade(right ? 0xFF5AF0A0 : Ui.ACCENT, 0.5f + 0.5f * flash) : Ui.lerpColor(0x30FFFFFF, Ui.ACCENT, h);
            context.fill(x, y, x + w, y + 1, frame);
            context.fill(x, y + ht - 1, x + w, y + ht, Ui.fade(frame, 0.5f));
            context.fill(x, y, x + 1, y + ht, Ui.fade(frame, 0.7f));
            context.fill(x + w - 1, y, x + w, y + ht, Ui.fade(frame, 0.7f));
            Ui.small(context, textRenderer, Integer.toString(index + 1), x + 4, y + 3, active ? Ui.FAINT : 0xFF3A3438, false);
            int textColor = !answering() ? Ui.lerpColor(0xFFD8D0D4, 0xFFFFE8EC, h) : chosen || theOne ? Ui.INK : 0xFF5A5258;
            // The code larger, spaced like the digits on a real till.
            var m = context.getMatrices();
            m.push();
            m.translate(x + w / 2f, y + ht / 2f - 6, 0);
            m.scale(1.4f, 1.4f, 1f);
            context.drawCenteredTextWithShadow(textRenderer, getMessage(), 0, 0, textColor);
            m.pop();
        }
    }
}
