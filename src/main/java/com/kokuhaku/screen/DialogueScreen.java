package com.kokuhaku.screen;

import com.kokuhaku.KokuhakuClient;
import com.kokuhaku.client.Cutscene;
import com.kokuhaku.client.DevShots;
import com.kokuhaku.entity.StudentEntity;
import com.kokuhaku.game.Talk;
import com.kokuhaku.net.Net;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.command.argument.EntityAnchorArgumentType;
import net.minecraft.entity.Entity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.text.OrderedText;
import net.minecraft.text.StringVisitable;
import net.minecraft.text.Style;
import net.minecraft.text.Text;

import java.util.List;

/**
 * Conversation box at the bottom of the screen. The line types itself out;
 * click to skip. The box rises in on a dark gradient with the speaker's name on
 * a plate along its top edge, and what you can say slides in one after another
 * once they've finished speaking. When it closes it sinks away rather than
 * vanishing (see {@link #renderLeaving}).
 */
public class DialogueScreen extends Screen {
    /** Someone sitting down has their eyes this far below where the game thinks they are. */
    private static final double SEATED_EYES = -0.72;
    private static final float CHARS_PER_SECOND = 45f;
    private static final int WIDE_ENOUGH = 424, TEXT_COLUMN = 170;
    /** Where the words start below the top of the box, and how far the box sits off the bottom of the screen. */
    private static final int TEXT_TOP = 16, BOTTOM = 12, MARKER = 12;
    private static final long RISE_MS = 260, SINK_MS = 220, ANSWER_GAP_MS = 70;
    /** One line straight after another: the box stays where it is rather than rising again. */
    private static long lastClosed = 0L;
    private static Leaving leaving = null;

    private final int student;
    private final int speaker;
    private final String name;
    private final String line;
    private final List<String> options;
    private final long opened = System.currentTimeMillis();
    private boolean skipped = false;
    private boolean photographed = false;
    private final boolean driven;
    /** Straight on from another line, so there's nothing to rise in. */
    private final boolean continued = System.currentTimeMillis() - lastClosed < 400;
    /** When the whole line was out, or 0 if it's still typing. */
    private long finishedAt = 0L;

    /** What was on screen when the box closed, kept just long enough to fade out. */
    private record Leaving(int left, int top, int right, int bottom, String name, List<OrderedText> lines, long at) {
    }

    public DialogueScreen(NbtCompound nbt) {
        super(Text.literal(nbt.getString("Name")));
        this.student = nbt.getInt("Student");
        if (nbt.getString("Name").equals(com.kokuhaku.game.Pages.TRUE_NAME)) com.kokuhaku.client.Profile.readTheName();
        this.speaker = nbt.contains("Speaker") ? nbt.getInt("Speaker") : -1;
        this.name = nbt.getString("Name");
        this.line = nbt.getString("Line");
        NbtList list = nbt.getList("Options", NbtElement.STRING_TYPE);
        this.options = list.stream().map(NbtElement::asString).toList();
        this.driven = student == Talk.ID;
    }

    private int rowHeight() {
        return options.size() > 6 ? 12 : 15;
    }

    /** Side by side if there's room: what she says on the left, what you can say on the right. */
    private boolean sideBySide() {
        return !options.isEmpty() && width >= WIDE_ENOUGH;
    }

    /** Half the stacked box. Narrower on a small screen, so nothing hangs off the edge. */
    private int half() {
        return width >= 360 ? 180 : width / 2 - 6;
    }

    private int boxLeft() {
        return width / 2 - (sideBySide() ? WIDE_ENOUGH / 2 - 8 : half());
    }

    private int boxRight() {
        return width / 2 + (sideBySide() ? WIDE_ENOUGH / 2 - 8 : half());
    }

    private int textWidth() {
        return sideBySide() ? TEXT_COLUMN : boxRight() - boxLeft() - 20;
    }

    /** Only as tall as it has to be, right at the bottom, so you can see who you're talking to. */
    private int boxTop() {
        int words = TEXT_TOP + textRenderer.wrapLines(Text.literal(line), textWidth()).size() * 10 + 8;
        int answers = options.size() * rowHeight();
        return height - BOTTOM - (sideBySide() ? Math.max(words, answers + 12) : words + answers + 4);
    }

    /** Your eyes go to their face: turned to, the way you'd turn your head, not snapped. */
    private void lookAtThem() {
        if (client.player == null || Cutscene.active()) return;
        Entity them = speaker >= 0 ? client.world.getEntityById(speaker) : client.targetedEntity;
        if (!(them instanceof StudentEntity student)) return;
        net.minecraft.util.math.Vec3d to = them.getEyePos().add(0, student.isSittingDown() ? SEATED_EYES : 0, 0).subtract(client.player.getEyePos());
        double across = Math.sqrt(to.x * to.x + to.z * to.z);
        lookYaw = (float) Math.toDegrees(Math.atan2(to.z, to.x)) - 90f;
        lookPitch = (float) -Math.toDegrees(Math.atan2(to.y, across));
        lookingSince = System.nanoTime();
    }

    /** Where your eyes are going, and since when; NaN once they're there. */
    private float lookYaw = Float.NaN, lookPitch;
    private long lookingSince;
    /** How quickly your head comes round: most of the way in a quarter of a second. */
    private static final float TURN_SECONDS = 0.12f, TURN_FOR_SECONDS = 1.2f;

    private void turnToThem() {
        if (Float.isNaN(lookYaw) || client.player == null) return;
        long now = System.nanoTime();
        float seconds = Math.min(0.1f, (now - lastTurn) / 1e9f);
        lastTurn = now;
        if ((now - lookingSince) / 1e9f > TURN_FOR_SECONDS) {
            lookYaw = Float.NaN;
            return;
        }
        float k = 1f - (float) Math.exp(-seconds / TURN_SECONDS);
        var p = client.player;
        float yaw = p.getYaw() + net.minecraft.util.math.MathHelper.wrapDegrees(lookYaw - p.getYaw()) * k;
        float pitch = p.getPitch() + (lookPitch - p.getPitch()) * k;
        p.setYaw(yaw);
        p.setPitch(pitch);
        p.prevYaw = yaw;
        p.prevPitch = pitch;
        p.setHeadYaw(yaw);
    }

    private long lastTurn = System.nanoTime();

    @Override
    protected void init() {
        lookAtThem();
        int row = rowHeight();
        int x = sideBySide() ? boxLeft() + TEXT_COLUMN + 18 : boxLeft() + 12;
        int wide = sideBySide() ? boxRight() - x - 6 : boxRight() - x - 10;
        int y = sideBySide() ? boxTop() + 8 : height - BOTTOM - 4 - options.size() * row;
        for (int i = 0; i < options.size(); i++) {
            int option = i;
            boolean goodbye = i == options.size() - 1;
            Choice choice = new Choice(x, y + i * row, wide, row - 1, KokuhakuClient.menuText(options.get(i)), !driven && goodbye && options.size() > 1,
                    b -> {
                        if (driven) {
                            client.setScreen(null);
                            choose(option);
                        } else if (goodbye) {
                            close();
                        } else {
                            choose(option);
                        }
                    });
            // Coming back to the screen (a resize) shouldn't play them in again.
            if (finishedAt != 0L) choice.appearAt(1L);
            addDrawableChild(choice);
        }
    }

    /**
     * One thing you can say. A dim tick sits by it until it's hovered, when a
     * red arrow comes in and rocks gently. The way out of the conversation is greyer
     * than the rest, so it's never picked by accident.
     */
    private final class Choice extends MenuButton {
        private final boolean leave;

        Choice(int x, int y, int width, int height, Text message, boolean leave, PressAction onPress) {
            super(x, y, width, height, message, onPress);
            this.leave = leave;
        }

        @Override
        protected void renderButton(DrawContext context, int mouseX, int mouseY, float delta) {
            step();
            float h = hovered(), in = shown();
            if (in <= 0.01f) return;
            int x = getX() - (int) ((1f - in) * 10), y = getY(), mid = y + getHeight() / 2;
            if (h > 0.01f) {
                Ui.hGradient(context, x - 4, y, getX() + getWidth(), y + getHeight(), Ui.fade(0x58A01828, h * in), 0x00A01828);
                context.fill(x - 4, y, x - 3, y + getHeight(), Ui.fade(Ui.ACCENT, h * in));
            }
            // The marker: a faint dash at rest, a red arrow that rocks while it's hovered.
            float rock = h > 0.01f ? (float) Math.sin(System.currentTimeMillis() / 160.0) * 1.5f * h : 0f;
            int mx = x + (int) (2 + 2 * h + rock);
            if (h > 0.5f) {
                int c = Ui.fade(Ui.ACCENT, in);
                context.fill(mx, mid - 3, mx + 1, mid + 2, c);
                context.fill(mx + 1, mid - 2, mx + 2, mid + 1, c);
                context.fill(mx + 2, mid - 1, mx + 3, mid, c);
            } else {
                context.fill(mx, mid - 1, mx + 3, mid, Ui.fade(0x70B0A8AC, in));
            }
            int base = leave ? 0xFF9A8E92 : 0xFFE0D8DC;
            int color = Ui.fade(Ui.lerpColor(base, 0xFFFFE8EC, h), in);
            int textX = x + MARKER + Math.round(2 * h);
            int room = getX() + getWidth() - textX;
            int textWidth = textRenderer.getWidth(getMessage());
            var m = context.getMatrices();
            m.push();
            m.translate(textX, y + (getHeight() - 9) / 2f + 1, 0);
            // A long answer is squeezed to fit, rather than running out of the box.
            if (textWidth > room && room > 0) m.scale(Math.max(0.7f, room / (float) textWidth), 1f, 1f);
            context.drawTextWithShadow(textRenderer, getMessage(), 0, 0, color);
            m.pop();
        }
    }

    private void choose(int option) {
        PacketByteBuf buf = PacketByteBufs.create();
        buf.writeVarInt(student);
        buf.writeVarInt(option);
        ClientPlayNetworking.send(Net.CHOOSE, buf);
    }

    /** The game's waiting on your answer: Esc won't make the question go away. A line with nothing to answer still closes. */
    @Override
    public boolean shouldCloseOnEsc() {
        return !driven || options.isEmpty();
    }

    @Override
    public boolean shouldPause() {
        return false; // the clock keeps running while you talk
    }

    @Override
    public void tick() {
        if (DevShots.ON && !photographed && System.currentTimeMillis() - opened > 2_500) {
            photographed = true;
            DevShots.take();
        }
    }

    private int revealed() {
        if (skipped) return line.length();
        return (int) Math.min(line.length(), (System.currentTimeMillis() - opened) / 1000f * CHARS_PER_SECOND);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (revealed() < line.length()) {
            skipped = true;
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    /**
     * The whole line wrapped as it will finally stand. Wrapping only what's
     * been typed so far makes a long word jump down a line halfway through; this
     * way every word types in where it's going to stay.
     */
    private List<String> wrapped() {
        return textRenderer.getTextHandler().wrapLines(line, textWidth(), Style.EMPTY).stream().map(StringVisitable::getString).toList();
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        turnToThem();
        int black = Cutscene.active() ? (int) (Cutscene.blackness() * 255) : 0;
        if (black > 0) context.fill(0, 0, width, height, black << 24);
        int left = boxLeft(), right = boxRight();
        int top = boxTop(), bottom = height - BOTTOM;
        float rise = continued ? 1f : Ui.easeOut(Ui.progress(opened, RISE_MS));
        boolean done = revealed() >= line.length();
        if (done && finishedAt == 0L) {
            finishedAt = System.currentTimeMillis();
            int i = 0;
            for (var child : children()) if (child instanceof MenuButton b) b.appearAt(finishedAt + ANSWER_GAP_MS * i++);
        }

        var m = context.getMatrices();
        m.push();
        m.translate(0, (1f - rise) * 12f, 0);
        drawBox(context, left, top, right, bottom, name, rise);
        if (sideBySide()) {
            // A hairline between what they said and what you can say back, fading at both ends.
            int x = left + TEXT_COLUMN + 11, mid = (top + bottom) / 2;
            context.fillGradient(x, top + 8, x + 1, mid, 0x00FFFFFF, Ui.fade(0x30FFFFFF, rise));
            context.fillGradient(x, mid, x + 1, bottom - 8, Ui.fade(0x30FFFFFF, rise), 0x00FFFFFF);
        }
        int shown = revealed(), y = top + TEXT_TOP, lastX = left + 12, lastY = y;
        for (String full : wrapped()) {
            if (shown <= 0) break;
            String part = full.substring(0, Math.min(full.length(), shown));
            context.drawTextWithShadow(textRenderer, Text.literal(part), left + 12, y, Ui.fade(0xFFEDE7E9, rise));
            lastX = left + 12 + textRenderer.getWidth(part);
            lastY = y;
            // A wrap swallows the space it broke on, so count that too.
            shown -= full.length() + 1;
            y += 10;
        }
        if (!done && (System.currentTimeMillis() / 250) % 2 == 0) {
            // A caret at the end of what's been said so far.
            context.fill(lastX + 1, lastY, lastX + 2, lastY + 8, Ui.fade(Ui.ACCENT, rise));
        }
        if (done && options.isEmpty() && shouldCloseOnEsc()) {
            // Nothing to answer: a quiet reminder of how to walk away.
            float pulse = 0.5f + 0.3f * (float) Math.sin((System.currentTimeMillis() - finishedAt) / 380.0);
            float in = Ui.progress(finishedAt, 400);
            int w = (int) (textRenderer.getWidth(KokuhakuClient.menuText("Esc")) * 0.75f);
            Ui.small(context, textRenderer, "Esc", right - 10 - w, bottom - 10, Ui.fade(Ui.SOFT, pulse * in), false);
        }
        m.pop();
        if (done) {
            super.render(context, mouseX, mouseY, delta);
        }
    }

    /** The box itself and the plate with their name on it, at the given strength. */
    private static void drawBox(DrawContext context, int left, int top, int right, int bottom, String name, float alpha) {
        TextRenderer tr = MinecraftClient.getInstance().textRenderer;
        // Solid enough underneath that nothing on the HUD shows through the words.
        context.fill(left, top, right, bottom, Ui.fade(0xA0060406, alpha));
        Ui.panel(context, left, top, right, bottom, alpha);
        if (name.isEmpty()) return;
        Text who = KokuhakuClient.menuText(name);
        int plateL = left + 8, plateR = plateL + tr.getWidth(who) + 16, plateT = top - 8, plateB = top + 6;
        Ui.shadow(context, plateL, plateT, plateR, plateB, alpha);
        context.fillGradient(plateL, plateT, plateR, plateB, Ui.fade(0xF8201014, alpha), Ui.fade(0xF80E080A, alpha));
        context.fill(plateL, plateT, plateL + 2, plateB, Ui.fade(Ui.ACCENT, alpha));
        Ui.trailLine(context, plateL, plateR, plateT, Ui.fade(0xC0E0283C, alpha));
        context.fill(plateL, plateB - 1, plateR, plateB, Ui.fade(0x24FFFFFF, alpha));
        context.drawTextWithShadow(tr, who, plateL + 8, plateT + 3, Ui.fade(0xFFF04458, alpha));
    }

    /** Leaving: the box is kept for a moment, so it can sink away instead of blinking out. */
    @Override
    public void removed() {
        lastClosed = System.currentTimeMillis();
        if (width <= 0 || textRenderer == null) return;
        List<OrderedText> lines = textRenderer.wrapLines(Text.literal(line.substring(0, revealed())), textWidth());
        leaving = new Leaving(boxLeft(), boxTop(), boxRight(), height - BOTTOM, name, lines, lastClosed);
    }

    /**
     * Drawn with the HUD: the last box, sinking and fading, for a moment after
     * it's closed. Nothing if another line has taken its place.
     */
    public static void renderLeaving(DrawContext context, float tickDelta) {
        Leaving l = leaving;
        if (l == null) return;
        MinecraftClient client = MinecraftClient.getInstance();
        float p = Ui.progress(l.at(), SINK_MS);
        if (p >= 1f || client.currentScreen instanceof DialogueScreen) {
            leaving = null;
            return;
        }
        float gone = Ui.easeOut(p), alpha = 1f - gone;
        var m = context.getMatrices();
        m.push();
        m.translate(0, gone * 10f, 0);
        drawBox(context, l.left(), l.top(), l.right(), l.bottom(), l.name(), alpha);
        int y = l.top() + TEXT_TOP;
        for (OrderedText text : l.lines()) {
            context.drawTextWithShadow(client.textRenderer, text, l.left() + 12, y, Ui.fade(0xFFEDE7E9, alpha));
            y += 10;
        }
        m.pop();
    }
}
