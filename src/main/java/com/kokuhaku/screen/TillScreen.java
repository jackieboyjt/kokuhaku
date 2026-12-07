package com.kokuhaku.screen;

import com.kokuhaku.KokuhakuClient;
import com.kokuhaku.game.Job;
import com.kokuhaku.net.Net;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * A shift: customers come up one at a time and you scan each item by finding
 * its code among the buttons, against the clock, which gets shorter. A wrong
 * code or a timeout is a mistake. The shift then skips time and pays out.
 */
public class TillScreen extends Screen {
    private static final int ROUNDS = 12;
    private static final String[] GROCERY = {"Melon Bread", "Onigiri", "Green Tea", "Instant Ramen", "Milk", "Eggs", "Rice 5kg", "Curry Roux", "Pocky", "Tofu", "Natto", "Soy Sauce"};
    private static final String[] KIOSK = {"Ticket to Chinetsu", "Ticket to Minami", "Return to Kita", "Gum", "Newspaper", "Rice Ball", "Canned Coffee", "Umbrella"};
    private static final String[] LIBRARY = {"Kokoro", "Snow Country", "Rashomon", "Botchan", "No Longer Human", "The Gate", "Kusamakura", "The Pillow Book"};
    private static final String[] PEOPLE = {"An old man", "A tired office worker", "A mother and child", "A student you half know", "A woman in a hurry", "Someone who won't look at you"};

    private final Job job;
    private final Random random = new Random();
    private final List<String> codes = new ArrayList<>();
    private int round = 0;
    private int mistakes = 0;
    private String item = "";
    private String code = "";
    private String person = "";
    private long roundStart;
    private boolean sent = false;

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

    private void nextRound() {
        String[] items = switch (job) {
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
        roundStart = System.currentTimeMillis();
        clearAndInit();
    }

    @Override
    protected void init() {
        if (item.isEmpty()) {
            nextRound();
            return;
        }
        int x = width / 2 - 96, y = height / 2 + 4;
        for (int i = 0; i < codes.size(); i++) {
            String c = codes.get(i);
            addDrawableChild(new MenuButton(x + (i % 3) * 66 + 8, y + (i / 3) * 22, 52, 18, KokuhakuClient.menuText(c), b -> scan(c.equals(code))));
        }
    }

    private void scan(boolean right) {
        if (!right) mistakes++;
        round++;
        if (round >= ROUNDS) finish();
        else nextRound();
    }

    private void finish() {
        if (sent) return;
        sent = true;
        PacketByteBuf buf = PacketByteBufs.create();
        buf.writeVarInt(job.ordinal());
        buf.writeVarInt(mistakes);
        ClientPlayNetworking.send(Net.SHIFT_DONE, buf);
        close();
    }

    @Override
    public void tick() {
        if (!sent && System.currentTimeMillis() - roundStart > limit()) scan(false);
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
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        Ui.backdrop(context, this);
        int cx = width / 2, top = height / 2 - 78;
        Ui.panel(context, cx - 116, top - 12, cx + 116, height / 2 + 54, 1f);
        Ui.heading(context, textRenderer, title, cx, top - 2, 1.2f, 1f);
        Ui.small(context, textRenderer, "Customer " + (round + 1) + " of " + ROUNDS + "   ·   mistakes: " + mistakes, cx, top + 17, mistakes > 0 ? 0xFFD01C30 : Ui.MUTED, true);
        // Each customer steps up: what they're buying slides in and settles.
        float in = Ui.easeOut(Ui.progress(roundStart, 320));
        int slide = (int) ((1f - in) * 10);
        context.drawCenteredTextWithShadow(textRenderer, KokuhakuClient.menuText(person + " hands you:"), cx + slide, top + 30, Ui.fade(Ui.MUTED, in));
        context.drawCenteredTextWithShadow(textRenderer, KokuhakuClient.menuText(item), cx + slide, top + 42, Ui.fade(0xFFF2D6DA, in));
        // The label: a strip of bars over the number, as a real one has.
        Text label = KokuhakuClient.menuText(code);
        int barsWide = 56, bx = cx - barsWide / 2 - textRenderer.getWidth(label) / 2 - 4 + slide, by = top + 56;
        context.fill(bx - 3, by - 2, bx + barsWide + 3, by + 11, Ui.fade(0xE0E8E2E4, in));
        Random bars = new Random(code.hashCode());
        for (int x = 0; x < barsWide; ) {
            int bar = 1 + bars.nextInt(2);
            context.fill(bx + x, by, bx + x + bar, by + 9, Ui.fade(0xFF141016, in));
            x += bar + 1 + bars.nextInt(2);
        }
        context.drawTextWithShadow(textRenderer, label, bx + barsWide + 8, by + 1, Ui.fade(Ui.INK, in));
        // The clock: a dark track and what's left of it, going red near the end.
        float frac = 1f - Math.min(1f, (System.currentTimeMillis() - roundStart) / (float) limit());
        context.fill(cx - 97, top + 73, cx + 97, top + 76, 0xA0000000);
        int left = frac < 0.3f ? 0xFF901828 : 0xFF5A5258, right = frac < 0.3f ? Ui.ACCENT : 0xFFB0A8AC;
        if (frac > 0f) Ui.hGradient(context, cx - 96, top + 74, cx - 96 + 192 * frac, top + 75, left, right);
        super.render(context, mouseX, mouseY, delta);
    }
}
