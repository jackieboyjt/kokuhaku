package com.kokuhaku.screen;

import com.kokuhaku.KokuhakuClient;
import com.kokuhaku.client.Cutscene;
import com.kokuhaku.client.DevShots;
import com.kokuhaku.client.ui.Anim;
import com.kokuhaku.client.ui.AnimatedButton;
import com.kokuhaku.client.ui.UiSounds;
import com.kokuhaku.entity.StudentEntity;
import com.kokuhaku.game.Roster;
import com.kokuhaku.game.Talk;
import com.kokuhaku.net.Net;
import com.mojang.blaze3d.systems.RenderSystem;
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
import net.minecraft.util.Identifier;

import java.util.List;

/**
 * Conversation box at the bottom of the screen. The line types itself out, a
 * soft tick a letter, catching its breath at commas and full stops; click to
 * skip. The box rises in on a dark gradient with the speaker's name on a plate
 * along its top edge and their face in a small frame beside it, and what you
 * can say slides in one after another once they've finished speaking. When it
 * closes it sinks away rather than vanishing (see {@link #renderLeaving}).
 */
public class DialogueScreen extends Screen {
    /** Someone sitting down has their eyes this far below where the game thinks they are. */
    private static final double SEATED_EYES = -0.72;
    private static final float CHARS_PER_SECOND = 45f;
    private static final int WIDE_ENOUGH = 424, TEXT_COLUMN = 170;
    /** Where the words start below the top of the box, and how far the box sits off the bottom of the screen. */
    private static final int TEXT_TOP = 16, BOTTOM = 12, MARKER = 12;
    private static final long RISE_MS = 260, SINK_MS = 220, ANSWER_GAP_MS = 70, ANSWER_IN_MS = 260;
    /** How long each kind of letter holds the line up, in letters' worth: a comma is a breath, a full stop a beat. */
    private static final int COMMA_PAUSE = 3, STOP_PAUSE = 6, NEW_LINE_PAUSE = 8;
    /** The tick a letter makes, and never more than one in this long, so a quick line purrs rather than rattles. */
    private static final String TICK = "kokuhaku:v2.text_tick";
    static final long TICK_GAP_MS = 46;
    /** The frame round their face, and how far it stands above the top of the box. */
    static final int PORTRAIT = 30, PORTRAIT_UP = 20;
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
    /** When each letter comes, in ms from the start: the pauses add up. */
    private final long[] letterAt;
    /** How many letters have had their tick, and when the last one was. */
    private int ticked = 0;
    private long lastTick = 0L;
    /** Each voice ticks at its own pitch. */
    private final float tickPitch;
    /** Whoever's talking, for their face, or null if there's nobody to show. */
    private StudentEntity face = null;
    private boolean lookedForFace = false;

    /** What was on screen when the box closed, kept just long enough to fade out. */
    private record Leaving(int left, int top, int right, int bottom, String name, Identifier portrait, List<OrderedText> lines, long at) {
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
        this.letterAt = timings(line);
        this.tickPitch = pitchOf(name);
    }

    /** A letter every so often, and a little longer after a comma, a full stop or the end of a paragraph. */
    private static long[] timings(String line) {
        long[] at = new long[line.length()];
        float per = 1000f / CHARS_PER_SECOND, t = 0f;
        for (int i = 0; i < line.length(); i++) {
            at[i] = (long) t;
            char c = line.charAt(i);
            char next = i + 1 < line.length() ? line.charAt(i + 1) : ' ';
            boolean gap = !Character.isLetterOrDigit(next);
            t += per;
            if (c == '\n') t += per * NEW_LINE_PAUSE;
            else if ((c == '.' || c == '?' || c == '!') && gap) t += per * STOP_PAUSE;
            else if ((c == ',' || c == ';' || c == ':') && Character.isWhitespace(next)) t += per * COMMA_PAUSE;
        }
        return at;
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
        if (!lookedForFace) {
            lookedForFace = true;
            face = faceOf(speaker >= 0 ? client.world.getEntityById(speaker) : driven ? null : client.targetedEntity, name);
        }
        if (client.player == null || Cutscene.active()) return;
        Entity them = speaker >= 0 ? client.world.getEntityById(speaker) : client.targetedEntity;
        if (!(them instanceof StudentEntity student)) return;
        net.minecraft.util.math.Vec3d to = them.getEyePos().add(0, student.isSittingDown() ? SEATED_EYES : 0, 0).subtract(client.player.getEyePos());
        double across = Math.sqrt(to.x * to.x + to.z * to.z);
        lookYaw = (float) Math.toDegrees(Math.atan2(to.z, to.x)) - 90f;
        lookPitch = (float) -Math.toDegrees(Math.atan2(to.y, across));
        lookingSince = System.nanoTime();
    }

    /**
     * Whoever it is, if they're who the plate says they are. Someone talking from the dark, or under another
     * name, gets no face: the frame mustn't tell you what the scene won't.
     */
    static StudentEntity faceOf(Entity them, String name) {
        if (!(them instanceof StudentEntity e) || name.isEmpty() || e.isInvisible() || !e.isAlive()) return null;
        if (e.hasCustomName() && name.equals(e.getCustomName().getString())) return e;
        int skin = e.getSkin();
        if (skin < 0 || skin >= Roster.TOTAL) return null;
        Roster.Student who = Roster.get(skin);
        return name.equals(who.name()) || name.equals(who.firstName()) ? e : null;
    }

    /** Their face off whatever they're wearing today, or null. */
    private Identifier portrait() {
        return portraitOf(face);
    }

    static Identifier portraitOf(StudentEntity face) {
        if (face == null || face.isRemoved()) return null;
        return MinecraftClient.getInstance().getEntityRenderDispatcher().getRenderer(face).getTexture(face);
    }

    /** The tick a letter makes, at a voice's own pitch, and quieter for a narrator. */
    static void tick(String name, float pitch) {
        UiSounds.play(TICK, name.isEmpty() ? 0.3f : 0.45f, pitch);
    }

    /** Each voice ticks at its own pitch. */
    static float pitchOf(String name) {
        return name.isEmpty() ? 0.82f : 0.9f + Math.floorMod(name.hashCode(), 8) * 0.03f;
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
            // Coming back to the screen (a resize) shouldn't play them in again; until the line's out, they wait.
            if (finishedAt == 0L) choice.enterAt(Long.MAX_VALUE / 2, ANSWER_IN_MS);
            addDrawableChild(choice);
        }
    }

    /**
     * One thing you can say: the menus' own button, so it glows, slides and presses the same way. The way out of
     * the conversation is greyer than the rest, so it's never picked by accident, and a long answer is squeezed to
     * fit rather than running out of the box.
     */
    private final class Choice extends AnimatedButton {
        private final boolean leave;

        Choice(int x, int y, int width, int height, Text message, boolean leave, PressAction onPress) {
            super(x, y, width, height, message, onPress);
            this.leave = leave;
        }

        @Override
        protected int textColor(float h) {
            return leave ? Ui.lerpColor(0xFF9A8E92, 0xFFE0D8DC, h) : Ui.lerpColor(0xFFE0D8DC, 0xFFFFE8EC, h);
        }

        @Override
        protected void renderButton(DrawContext context, int mouseX, int mouseY, float delta) {
            int room = getWidth() - 12, wide = textRenderer.getWidth(getMessage());
            if (wide <= room || room <= 0) {
                super.renderButton(context, mouseX, mouseY, delta);
                return;
            }
            var m = context.getMatrices();
            m.push();
            m.translate(getX(), 0, 0);
            m.scale(Math.max(0.7f, room / (float) wide), 1f, 1f);
            m.translate(-getX(), 0, 0);
            super.renderButton(context, mouseX, mouseY, delta);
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
        long since = System.currentTimeMillis() - opened;
        int n = 0;
        while (n < letterAt.length && letterAt[n] <= since) n++;
        return n;
    }

    /** A soft tick as the letters come, quieter on a narrator's line. Nothing once it's been skipped. */
    private void tickLetters(int shown) {
        if (skipped) {
            ticked = shown;
            return;
        }
        if (shown <= ticked) return;
        boolean letter = false;
        for (int i = ticked; i < shown && i < line.length(); i++) if (Character.isLetterOrDigit(line.charAt(i))) letter = true;
        ticked = shown;
        long now = System.currentTimeMillis();
        if (!letter || now - lastTick < TICK_GAP_MS) return;
        lastTick = now;
        tick(name, tickPitch);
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
        int shownNow = revealed();
        tickLetters(shownNow);
        boolean done = shownNow >= line.length();
        if (done && finishedAt == 0L) {
            finishedAt = System.currentTimeMillis();
            long at = Anim.now();
            int i = 0;
            for (var child : children()) if (child instanceof AnimatedButton b) b.enterAt(at + ANSWER_GAP_MS * i++, ANSWER_IN_MS);
        }

        var m = context.getMatrices();
        m.push();
        m.translate(0, (1f - rise) * 12f, 0);
        // While they're talking their face bobs with the words, a pixel at a time.
        int bob = !done && shownNow > 0 && Character.isLetter(line.charAt(shownNow - 1)) ? (shownNow / 3) % 2 : 0;
        drawBox(context, left, top, right, bottom, name, portrait(), bob, rise);
        if (sideBySide()) {
            // A hairline between what they said and what you can say back, fading at both ends.
            int x = left + TEXT_COLUMN + 11, mid = (top + bottom) / 2;
            context.fillGradient(x, top + 8, x + 1, mid, 0x00FFFFFF, Ui.fade(0x30FFFFFF, rise));
            context.fillGradient(x, mid, x + 1, bottom - 8, Ui.fade(0x30FFFFFF, rise), 0x00FFFFFF);
        }
        int shown = shownNow, y = top + TEXT_TOP, lastX = left + 12, lastY = y;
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
    static void drawBox(DrawContext context, int left, int top, int right, int bottom, String name, float alpha) {
        drawBox(context, left, top, right, bottom, name, null, 0, alpha);
    }

    /** The same, with their face in a frame at the left end of the plate, if there's a face to show. */
    static void drawBox(DrawContext context, int left, int top, int right, int bottom, String name, Identifier portrait, int bob, float alpha) {
        TextRenderer tr = MinecraftClient.getInstance().textRenderer;
        // Solid enough underneath that nothing on the HUD shows through the words.
        context.fill(left, top, right, bottom, Ui.fade(0xA0060406, alpha));
        Ui.panel(context, left, top, right, bottom, alpha);
        if (name.isEmpty()) return;
        int plateL = left + 8;
        if (portrait != null) {
            drawPortrait(context, portrait, plateL, top - PORTRAIT_UP, bob, alpha);
            plateL += PORTRAIT + 4;
        }
        Text who = KokuhakuClient.menuText(name);
        int plateR = plateL + tr.getWidth(who) + 16, plateT = top - 8, plateB = top + 6;
        Ui.shadow(context, plateL, plateT, plateR, plateB, alpha);
        context.fillGradient(plateL, plateT, plateR, plateB, Ui.fade(0xF8201014, alpha), Ui.fade(0xF80E080A, alpha));
        context.fill(plateL, plateT, plateL + 2, plateB, Ui.fade(Ui.ACCENT, alpha));
        Ui.trailLine(context, plateL, plateR, plateT, Ui.fade(0xC0E0283C, alpha));
        context.fill(plateL, plateB - 1, plateR, plateB, Ui.fade(0x24FFFFFF, alpha));
        context.drawTextWithShadow(tr, who, plateL + 8, plateT + 3, Ui.fade(0xFFF04458, alpha));
    }

    /**
     * Their face, off their own skin, in a small dark frame with the red edge the plate has: the front of the head
     * and whatever they wear over it, the pixels kept hard. bob lifts it a pixel while they talk.
     */
    private static void drawPortrait(DrawContext context, Identifier skin, int x, int y, int bob, float alpha) {
        int r = x + PORTRAIT, b = y + PORTRAIT;
        Ui.shadow(context, x, y, r, b, alpha);
        context.fillGradient(x, y, r, b, Ui.fade(0xF8241216, alpha), Ui.fade(0xF80A0608, alpha));
        context.fill(x, y, x + 2, b, Ui.fade(Ui.ACCENT, alpha));
        Ui.trailLine(context, x, r, y, Ui.fade(0xC0E0283C, alpha));
        int inset = 3, size = PORTRAIT - inset * 2, fx = x + inset + 1, fy = y + inset - bob;
        RenderSystem.enableBlend();
        RenderSystem.setShaderColor(1f, 1f, 1f, alpha);
        context.drawTexture(skin, fx, fy, size - 1, size, 8f, 8f, 8, 8, 64, 64);
        context.drawTexture(skin, fx, fy, size - 1, size, 40f, 8f, 8, 8, 64, 64);
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
        // A little shade low down, as if the frame were deeper than the face.
        context.fillGradient(fx, fy + size - 6, fx + size - 1, fy + size, 0x00000000, Ui.fade(0x60000000, alpha));
    }

    /** Leaving: the box is kept for a moment, so it can sink away instead of blinking out. */
    @Override
    public void removed() {
        lastClosed = System.currentTimeMillis();
        if (width <= 0 || textRenderer == null) return;
        List<OrderedText> lines = textRenderer.wrapLines(Text.literal(line.substring(0, revealed())), textWidth());
        leaving = new Leaving(boxLeft(), boxTop(), boxRight(), height - BOTTOM, name, portrait(), lines, lastClosed);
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
        drawBox(context, l.left(), l.top(), l.right(), l.bottom(), l.name(), l.portrait(), 0, alpha);
        int y = l.top() + TEXT_TOP;
        for (OrderedText text : l.lines()) {
            context.drawTextWithShadow(client.textRenderer, text, l.left() + 12, y, Ui.fade(0xFFEDE7E9, alpha));
            y += 10;
        }
        m.pop();
    }
}
