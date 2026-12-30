package com.kokuhaku.client;

import com.kokuhaku.KokuhakuClient;
import com.kokuhaku.game.Schedule;
import com.kokuhaku.screen.Ui;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;

/** Top-right clock and the titles that appear across the top of the screen. */
public final class RunHud {
    private static final int ARROW_ABOVE = 64, ARROW_SIZE = 8, ARRIVED = 5;
    private static final int PULSE_FROM = 40, BEAT_FROM = 50, TEMPER_WARNING = 60, CLOCK_WIDTH = 130;

    private RunHud() {
    }

    private static long nextBeat = 0;

    /** The picture closes in as the month goes on, and pulses when she's near. Your heart does the rest. */
    private static void renderDread(DrawContext context, int w, int h) {
        int dread = ClientRun.dread;
        if (dread <= 0) return;
        long now = System.currentTimeMillis();
        float pulse = dread > PULSE_FROM ? (float) (0.5 + 0.5 * Math.sin(now / (900.0 - dread * 6.0))) * 0.25f : 0f;
        int edge = (int) (Math.min(1f, dread / 100f + pulse) * 190);
        int band = h / 4;
        context.fillGradient(0, 0, w, band, edge << 24, 0);
        context.fillGradient(0, h - band, w, h, 0, edge << 24);
        if (dread > BEAT_FROM && now > nextBeat) {
            nextBeat = now + 1700 - dread * 11L;
            MinecraftClient.getInstance().getSoundManager().play(PositionedSoundInstance.master(SoundEvents.ENTITY_WARDEN_HEARTBEAT, 1f, 0.2f + (dread - BEAT_FROM) / 90f));
        }
    }

    /** A small arrow at the top of the screen, turning as you turn, and how far it is. */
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
    private static void renderArrow(DrawContext context, TextRenderer tr, MinecraftClient client, int w, int h, float dt) {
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
        float a = Ui.easeOut(arrowShown);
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

    /** A thin line at the bottom of the picture, and it's her patience. */
    private static void renderTemper(DrawContext context, TextRenderer tr, int w, int h, float dt) {
        int temper = ClientRun.temper;
        temperShown = toward(temperShown, Math.max(0, temper), 5f, dt);
        if (temper <= 0 && temperShown < 0.5f) return;
        int width = 140, x = w / 2 - width / 2, y = h - 24;
        boolean close = temper >= TEMPER_WARNING;
        float appear = Math.min(1f, temperShown / 4f);
        context.fill(x - 1, y - 1, x + width + 1, y + 3, Ui.fade(0xA0000000, appear));
        float filled = width * Math.min(100f, temperShown) / 100f;
        int pale = Ui.fade(0xFFB8A0A4, appear);
        Ui.hGradient(context, x, y, x + filled, y + 2, close ? 0xFF901828 : pale, close ? Ui.ACCENT : pale);
        if (close) {
            float pulse = 0.75f + 0.25f * (float) Math.sin(System.currentTimeMillis() / 260.0);
            context.drawCenteredTextWithShadow(tr, KokuhakuClient.menuText("Get away from them"), w / 2, y - 12, Ui.fade(Ui.ACCENT, pulse));
        }
    }

    /** Top and centre, throbbing, and solid red if you've slowed down. */
    private static void renderChase(DrawContext context, TextRenderer tr, int w) {
        if (ClientRun.chase < 0) return;
        // A pulse rather than a strobe: it swells to red and ebbs back, faster as time runs out.
        double rate = ClientRun.chase < 15 ? 140.0 : 220.0;
        float beat = (float) (0.5 + 0.5 * Math.sin(System.currentTimeMillis() / rate));
        int colour = ClientRun.slowing ? Ui.ACCENT : Ui.lerpColor(0xFFF0E8EA, Ui.ACCENT, beat);
        Ui.glow(context, w / 2f, 26, 90, 34, 0x58000000);
        Ui.small(context, tr, "TIME LEFT", w / 2, 10, Ui.fade(colour, 0.9f), true);
        var m = context.getMatrices();
        m.push();
        m.translate(w / 2f, 22, 0);
        float swell = 2.5f + (ClientRun.chase < 15 ? 0.12f * beat : 0f);
        m.scale(swell, swell, 1f);
        context.drawCenteredTextWithShadow(tr, KokuhakuClient.menuText(ClientRun.chase / 60 + ":" + String.format("%02d", ClientRun.chase % 60)), 0, 0, colour);
        m.pop();
    }

    private static final int NEED_W = 60, NEED_LOW = 250, NEED_EMPTY = 60;

    /** A thin bar, right-aligned under the money, with its name beside it. Low, it turns red and throbs. */
    private static void renderNeed(DrawContext context, TextRenderer tr, String label, int value, float shown, int w, int y, int colour) {
        int x2 = w - 8, x1 = x2 - NEED_W;
        boolean low = value < NEED_LOW;
        float throb = value < NEED_EMPTY ? 0.35f + 0.65f * (float) (0.5 + 0.5 * Math.sin(System.currentTimeMillis() / 200.0)) : 1f;
        int fill = low ? 0xFFD01C30 : colour;
        context.fill(x1 - 1, y - 1, x2 + 1, y + 4, 0xA0000000);
        float to = x1 + NEED_W * MathHelper.clamp(shown, 0f, 1000f) / 1000f;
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
        context.drawTextWithShadow(tr, name, 0, 0, low ? 0xFFD01C30 : 0xFF9A9AA2);
        m.pop();
    }

    private static String objectiveNow = "", objectiveWas = "";
    private static long objectiveSince = 0;

    /** The day's orders, top left, wrapping short of the clock however long they are. */
    private static void renderObjective(DrawContext context, TextRenderer tr, String text, int w, float alpha, boolean plain) {
        if (alpha < 0.02f) return;
        int line = 8;
        for (var part : tr.wrapLines(KokuhakuClient.menuText(text), w - CLOCK_WIDTH)) {
            context.drawTextWithShadow(tr, part, 8, line, Ui.fade(plain ? 0xFFE8E2E4 : 0xFF8C7C80, alpha));
            line += 11;
        }
    }

    public static void render(DrawContext context, float tickDelta) {
        MinecraftClient client = MinecraftClient.getInstance();
        // A full-screen menu over the game has its own heading: the HUD's lines would only show through it.
        boolean covered = client.currentScreen instanceof com.kokuhaku.screen.BagScreen || client.currentScreen instanceof net.minecraft.client.gui.screen.GameMenuScreen;
        if (!ClientRun.active || client.options.hudHidden || MenuScene.isActive() || covered) {
            return;
        }
        TextRenderer tr = client.textRenderer;
        int w = context.getScaledWindowWidth();
        int h = context.getScaledWindowHeight();

        // In her room there's no clock and nothing to carry.
        boolean free = !com.kokuhaku.world.MenuRoom.holds(client.player);
        long frame = System.currentTimeMillis();
        float dt = hudFrame == 0 ? 1f : Math.min(0.25f, (frame - hudFrame) / 1000f);
        hudFrame = frame;
        renderDread(context, w, h);
        renderTemper(context, tr, w, h, dt);
        renderArrow(context, tr, client, w, h, dt);
        renderChase(context, tr, w);
        // Clock, top right.
        Text day = KokuhakuClient.menuText("Day " + ClientRun.day + "  ·  " + Schedule.WEEKDAYS[Schedule.weekday(ClientRun.day)]);
        Text time = KokuhakuClient.menuText(Schedule.clock(ClientRun.minute));
        if (free) {
            // A soft dark corner behind the clock, so it reads over a bright sky without a box round it.
            int reach = Math.max(tr.getWidth(day), 120) + 40;
            com.kokuhaku.screen.Ui.glow(context, w, 0, reach, 100, 0x68000000);
            context.drawTextWithShadow(tr, day, w - tr.getWidth(day) - 8, 8, 0xFFD8D0D4);
            context.drawTextWithShadow(tr, time, w - tr.getWidth(time) - 8, 20, 0xFF9A9AA2);
        }
        Text money = KokuhakuClient.menuText(Schedule.yen(ClientRun.yen));
        if (free) context.drawTextWithShadow(tr, money, w - tr.getWidth(money) - 8, 32, ClientRun.yen < 0 ? 0xFFD01C30 : 0xFFD8B860);
        foodShown = foodShown < 0 ? ClientRun.food : toward(foodShown, ClientRun.food, 4f, dt);
        waterShown = waterShown < 0 ? ClientRun.water : toward(waterShown, ClientRun.water, 4f, dt);
        if (free && !ClientRun.ghost) {
            renderNeed(context, tr, "Food", ClientRun.food, foodShown, w, 45, 0xFFD8A060);
            renderNeed(context, tr, "Water", ClientRun.water, waterShown, w, 55, 0xFF78A8CC);
        }
        if (free && ClientRun.unread > 0) {
            // A red dot that breathes, as a phone's does, and how many.
            Text phone = KokuhakuClient.menuText("Phone (" + KeyBindings.PHONE.getBoundKeyLocalizedText().getString() + "): " + ClientRun.unread + " new");
            int px = w - tr.getWidth(phone) - 8;
            float breath = 0.55f + 0.45f * (float) (0.5 + 0.5 * Math.sin(frame / 420.0));
            Ui.glow(context, px - 6, 70.5f, 5, 5, Ui.fade(0x90E0283C, breath));
            Ui.diamond(context, px - 6, 70, Ui.ACCENT);
            context.drawTextWithShadow(tr, phone, px, 67, 0xFFE0283C);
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
            if (change < 1f && !objectiveWas.isEmpty()) renderObjective(context, tr, objectiveWas, w, 1f - change, plain);
            if (!objectiveNow.isEmpty()) renderObjective(context, tr, objectiveNow, w, change, plain);
        }

        // Two slots at the side, with no boxes: just what you're carrying, the held one brighter.
        var inv = client.player.getInventory();
        slotShown = slotShown < 0 ? inv.selectedSlot : toward(slotShown, MathHelper.clamp(inv.selectedSlot, 0, 1), 16f, dt);
        if (free) {
            // The marker slides from one to the other.
            int my = Math.round(h / 2f - 18 + slotShown * 20);
            Ui.hGradient(context, 4, my - 1, 9, my + 17, 0x90E8E2E4, 0x00E8E2E4);
            context.fill(4, my - 1, 5, my + 17, Ui.ACCENT);
        }
        for (int i = 0; i < 2 && free; i++) {
            int y = h / 2 - 18 + i * 20;
            context.drawItem(inv.getStack(i), 10, y);
        }

        if (Voice.muted) context.drawTextWithShadow(tr, KokuhakuClient.menuText("Muted"), 8, h - 16, 0xFF9A9AA2);

        long now = System.currentTimeMillis();
        ClientRun.Announcement a = ClientRun.current(now);
        if (a == null) {
            return;
        }
        float p = ClientRun.progress(now);
        if (DayCard.render(context, tr, w, h, a, p)) return;

        if (a.style() == 1) {
            // Sleep: black out, then fade back in on the new day.
            float black = p < 0.45f ? 1f : 1f - MathHelper.clamp((p - 0.45f) / 0.35f, 0f, 1f);
            context.fill(0, 0, w, h, ((int) (black * 255) << 24));
        }

        // Fade in over the first 15%, out over the last 25%.
        float alpha = p < 0.15f ? p / 0.15f : p > 0.75f ? (1f - p) / 0.25f : 1f;
        int a8 = MathHelper.clamp((int) (alpha * 255), 8, 255) << 24;
        if (!a.title().isEmpty()) {
            context.getMatrices().push();
            context.getMatrices().translate(w / 2f, 28, 0);
            context.getMatrices().scale(2.2f, 2.2f, 1f);
            context.drawCenteredTextWithShadow(tr, KokuhakuClient.menuText(a.title()), 0, 0, a8 | 0xE8E2E4);
            context.getMatrices().pop();
            // A red line under the day's title that fades at its ends, as the menus have.
            int half = (int) (tr.getWidth(KokuhakuClient.menuText(a.title())) * 1.1f) + 30;
            com.kokuhaku.screen.Ui.fadeLine(context, w / 2f - half, w / 2f + half, 51, (int) (alpha * 0xB0) << 24 | 0xE0283C);
        }
        if (!a.subtitle().isEmpty()) {
            // Long lines wrap, or both ends fall off a narrow screen; and short of the clock and the
            // money on the right, which a line that starts high up would run into.
            int y = a.title().isEmpty() ? 32 : 54;
            int wrap = Math.max(200, Math.min(w - 2 * CLOCK_WIDTH, 420));
            for (var line : tr.wrapLines(KokuhakuClient.menuText(a.subtitle()), wrap)) {
                context.drawCenteredTextWithShadow(tr, line, w / 2, y, a8 | 0xB0A8AC);
                y += 11;
            }
        }
    }
}
