package com.kokuhaku.screen;

import com.kokuhaku.KokuhakuClient;
import com.kokuhaku.client.ClientRun;
import com.kokuhaku.client.EndingsBook;
import com.kokuhaku.client.fx.ScreenFx;
import com.kokuhaku.client.ui.AnimatedButton;
import com.kokuhaku.client.ui.Anim;
import com.kokuhaku.client.ui.Parallax;
import com.kokuhaku.client.ui.Theme;
import com.kokuhaku.client.ui.Typewriter;
import com.kokuhaku.client.ui.UiSounds;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.MessageScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.text.Style;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The words at the end, then back to the bedroom menu. Being taken (day 31 included)
 * ends in the JumpscareScreen instead; a loss lands here only when there's no her to show:
 * expelled, a month kept in her house, or a ghost with nobody left to haunt.
 *
 * Out of the dark: the name of it, a red line opening under it, and then the rest,
 * typed out a line at a time as if someone were still writing it. Each secret ending
 * has its own light behind the words. When it's all there, you can go on, or stay
 * and read it again; left alone, it goes on by itself.
 */
public class EndScreen extends Screen {
    private static final Pattern SECRET = Pattern.compile("^Secret ending (\\d+) of (\\d+): (.+)$");
    private static final long TITLE_AT_MS = 700, TITLE_MS = 1_600, BODY_AT_MS = 2_000, LINE_GAP_MS = 420, LETTER_MS = 34;
    private static final long BUTTONS_AFTER_MS = 900, LINGER_MS = 15_000, FADE_OUT_MS = 1_100, FROM_DARK_MS = 1_500;
    private static final int WIDEST = 380, LINE_H = 12;

    /** What's behind the words. */
    private enum Motif { PLAIN, CANDLE, COLD, DIARY, ENVELOPES, HEART, TWO, TRAIN, PHONE }

    /** The envelopes' places, worked out once: across, speed, and how far down each one starts. */
    private static final int ENVELOPE_COUNT = 7;
    private static final float[] ENVELOPES = new float[ENVELOPE_COUNT * 3];

    static {
        java.util.Random r = new java.util.Random(7);
        for (int k = 0; k < ENVELOPE_COUNT; k++) {
            ENVELOPES[k * 3] = r.nextFloat();
            ENVELOPES[k * 3 + 1] = 6f + r.nextFloat() * 6f;
            ENVELOPES[k * 3 + 2] = r.nextFloat();
        }
    }

    /** One wrapped piece of a line, typed when its turn comes. */
    private static final class Piece {
        final String text;
        final Typewriter typing;
        final boolean startsLine, speech;
        /** How wide it is when it's all there, so it can be centred without measuring every frame. */
        final int wide;
        boolean started;

        Piece(String text, int wide, boolean startsLine, boolean speech, Style style) {
            this.text = text;
            this.wide = wide;
            this.startsLine = startsLine;
            this.speech = speech;
            this.typing = new Typewriter(text).speed(LETTER_MS).caret(false).style(style);
        }
    }

    private final boolean won, fromBlack;
    /** Every line as it came: the first is the name of it. DevBot reads this. */
    private final String[] lines;
    private final String title, label;
    /** The name as it's drawn, and how wide, measured when the lines are laid out. */
    private Text titleText = Text.empty();
    private int titleWide = 0;
    private final int secret;
    private final Motif motif;
    private final int glow, accent;
    private final long opened = Anim.now();
    private final List<Piece> pieces = new ArrayList<>();
    /** Blank lines before each piece, laid out ahead of time. */
    private final List<Integer> spaceBefore = new ArrayList<>();
    private int typingIndex = 0, laidOutFor = -1;
    private long nextAt, typedAt = 0, leavingAt = 0;
    private boolean leaving = false, lingering = false, sounded = false, gone = false;

    public EndScreen(boolean won, String text) {
        this(won, text, ScreenFx.busy());
    }

    /** fromBlack: whatever came before already ended in the dark, so there's no picture to fade from. */
    public EndScreen(boolean won, String text, boolean fromBlack) {
        super(Text.literal(won ? "Found her" : "Too late"));
        this.won = won;
        this.fromBlack = fromBlack;
        this.lines = text.split("\n");
        Matcher m = SECRET.matcher(lines[0]);
        this.secret = m.matches() ? Integer.parseInt(m.group(1)) : 0;
        this.title = m.matches() ? m.group(3) : lines[0];
        this.label = m.matches() ? ("Secret ending " + m.group(1) + " of " + m.group(2)).toUpperCase() : "";
        this.motif = motifFor(text);
        this.glow = switch (motif) {
            case CANDLE -> 0x30FF8A3C;
            case COLD -> 0x2486A0B8;
            case DIARY -> 0x22F0EAEC;
            case ENVELOPES -> 0x26E0A85C;
            case HEART -> 0x34F08098;
            case TWO -> 0x28D8C8E0;
            case TRAIN -> 0x2290A8C8;
            case PHONE -> 0x2A7CA0E0;
            case PLAIN -> won ? 0x24A8A0B0 : 0x38500008;
        };
        this.accent = switch (motif) {
            case CANDLE -> Theme.CANDLE;
            case HEART -> Theme.HER;
            case COLD, TRAIN, PHONE -> 0xFF9CB4D0;
            case DIARY, ENVELOPES -> 0xFFE0C89C;
            default -> Ui.ACCENT;
        };
        this.nextAt = opened + BODY_AT_MS;
        EndingsBook.saw(text);
        com.kokuhaku.client.Profile.finished(won);
        if (text.startsWith(com.kokuhaku.game.Endings.KEPT_HER_PROMISE)) com.kokuhaku.client.Profile.wonForHer();
        // Anything left over from the scene before is this screen's to cover now.
        ScreenFx.clear();
    }

    private Motif motifFor(String text) {
        if (text.startsWith(com.kokuhaku.game.Endings.KEPT_HER_PROMISE)) return Motif.PHONE;
        return switch (secret) {
            case 1 -> Motif.CANDLE;
            case 2 -> Motif.COLD;
            case 3 -> Motif.DIARY;
            case 4 -> Motif.ENVELOPES;
            case 5 -> Motif.HEART;
            case 6 -> Motif.TWO;
            case 7 -> Motif.TRAIN;
            default -> Motif.PLAIN;
        };
    }

    @Override
    protected void init() {
        GLFW.glfwSetInputMode(client.getWindow().getHandle(), GLFW.GLFW_CURSOR, GLFW.GLFW_CURSOR_NORMAL);
        layOut();
        if (typedAt == 0 || leaving) return;
        int y = height - 34, w = 110, gap = 8;
        if (lingering) {
            addDrawableChild(new AnimatedButton(width / 2 - w / 2, y, w, 20, KokuhakuClient.menuText("Go on"), b -> goOn()).entrance(0, 0));
            return;
        }
        addDrawableChild(new AnimatedButton(width / 2 - w - gap / 2, y, w, 20, KokuhakuClient.menuText("Go on"), b -> goOn()).entrance(0, BUTTONS_AFTER_MS, 140));
        addDrawableChild(new AnimatedButton(width / 2 + gap / 2, y, w, 20, KokuhakuClient.menuText("Stay a moment"), b -> {
            lingering = true;
            clearAndInit();
        }).entrance(1, BUTTONS_AFTER_MS, 140));
    }

    /** Wraps the lines to this width. Pieces already typed stay typed. */
    private void layOut() {
        int wide = Math.min(WIDEST, width - 40);
        if (wide == laidOutFor) return;
        boolean wasDone = typedAt != 0;
        int typedLetters = 0;
        for (int i = 0; i < pieces.size(); i++) if (i < typingIndex || pieces.get(i).typing.done()) typedLetters += pieces.get(i).text.length();
        laidOutFor = wide;
        titleText = KokuhakuClient.menuText(title);
        titleWide = textRenderer.getWidth(titleText);
        pieces.clear();
        spaceBefore.clear();
        Style style = KokuhakuClient.menuText("").getStyle();
        int blank = 0;
        for (int i = 1; i < lines.length; i++) {
            String line = lines[i];
            if (line.isBlank()) {
                blank++;
                continue;
            }
            boolean speech = line.startsWith("\"");
            boolean first = true;
            for (var part : textRenderer.getTextHandler().wrapLines(KokuhakuClient.menuText(line), wide, Style.EMPTY)) {
                // The gap under the name is already there: blank lines only count between lines of the rest.
                spaceBefore.add(first && !pieces.isEmpty() ? blank : 0);
                String text = part.getString();
                pieces.add(new Piece(text, textRenderer.getWidth(KokuhakuClient.menuText(text)), first, speech, style));
                blank = 0;
                first = false;
            }
        }
        // A resize mid-way: what was already there stays there, and typing carries on from the next piece.
        typingIndex = 0;
        for (Piece p : pieces) {
            if (!wasDone && typedLetters < p.text.length()) break;
            typedLetters -= p.text.length();
            p.typing.finished();
            p.started = true;
            typingIndex++;
        }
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
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) return true;
        hurry();
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (typedAt == 0 && (keyCode == GLFW.GLFW_KEY_SPACE || keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER)) {
            hurry();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    /** Everything at once, for someone who's read it before. */
    private void hurry() {
        if (typedAt != 0 || Anim.now() - opened < TITLE_AT_MS) return;
        for (Piece p : pieces) {
            p.typing.finished();
            p.started = true;
        }
        typingIndex = pieces.size();
    }

    private void goOn() {
        if (leaving) return;
        leaving = true;
        leavingAt = Anim.now();
        clearAndInit();
        UiSounds.play("kokuhaku:v2.transition_whoosh", 0.5f, 0.8f);
    }

    @Override
    public void tick() {
        long now = Anim.now();
        if (!sounded && now - opened > TITLE_AT_MS) {
            sounded = true;
            openingSound();
        }
        if (typedAt == 0 && typingIndex >= pieces.size() && !pieces.isEmpty() || typedAt == 0 && pieces.isEmpty() && now - opened > BODY_AT_MS) {
            typedAt = now;
            clearAndInit();
        }
        if (!leaving && typedAt != 0 && !lingering && now - typedAt > LINGER_MS) goOn();
        if (leaving && !gone && now - leavingAt > FADE_OUT_MS) {
            gone = true;
            if (ClientRun.reel == null) {
                leave();
                return;
            }
            String reel = ClientRun.reel;
            ClientRun.reel = null;
            client.setScreen(new ReelScreen(reel, this::leave));
        }
    }

    /** Each ending sounds like itself as its name comes up. */
    private void openingSound() {
        switch (motif) {
            case CANDLE, HEART -> UiSounds.play("kokuhaku:v2.her_lullaby", 0.35f, 0.9f);
            case DIARY -> UiSounds.play("kokuhaku:v2.ui_page", 0.8f, 0.8f);
            case TRAIN -> UiSounds.play("kokuhaku:v2.rumble_sub", 0.6f, 0.8f);
            case PHONE -> UiSounds.play("kokuhaku:v2.phone_ring_wrong", 0.25f, 1f);
            case COLD, ENVELOPES, TWO -> UiSounds.play("kokuhaku:v2.heartbeat_slow", 0.6f, 0.9f);
            case PLAIN -> UiSounds.play(won ? "kokuhaku:v2.heartbeat_slow" : "kokuhaku:v2.rumble_sub", 0.6f, won ? 0.9f : 0.7f);
        }
    }

    private void leave() {
        ClientRun.reset();
        if (client.world != null) client.world.disconnect();
        client.disconnect(new MessageScreen(Text.literal("...")));
        client.setScreen(new TitleScreen()); // becomes "..." then the bedroom
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        layOut();
        long now = Anim.now(), since = now - opened;
        Parallax.feed(mouseX, mouseY, width, height);
        float dark = fromBlack ? 1f : Ui.easeInOut(since / (float) FROM_DARK_MS);
        float out = leaving ? Math.max(0f, 1f - Ui.easeInOut((now - leavingAt) / (float) FADE_OUT_MS)) : 1f;
        context.fill(0, 0, width, height, (int) (dark * 255) << 24);
        backdrop(context, since, dark * out);
        Ui.vignette(context, width, height, 0.7f * dark);

        // Laid out as it'll end, so nothing shifts as the lines arrive.
        int rows = 0;
        for (int i = 0; i < pieces.size(); i++) rows += 1 + spaceBefore.get(i);
        int head = label.isEmpty() ? 30 : 42;
        int y = height / 2 - (head + rows * LINE_H) / 2 - (typedAt != 0 ? 10 : 0);
        float px = Parallax.x() * 4f, py = Parallax.y() * 3f;

        // The name of it, rising out of the dark, with the line opening under it.
        float in = Ui.easeOut((since - TITLE_AT_MS) / (float) TITLE_MS) * out;
        if (!label.isEmpty()) {
            float l = Ui.easeOut((since - TITLE_AT_MS + 300) / 900f) * out;
            if (l > 0.02f) Ui.small(context, textRenderer, label, width / 2, y, Ui.fade(Ui.MUTED, l), true);
            y += 12;
        }
        if (in > 0.02f) {
            float scale = 2f + 0.18f * (1f - in);
            int rise = (int) (6 * (1f - in));
            context.getMatrices().push();
            context.getMatrices().translate(width / 2f + px, y + rise + py, 0);
            context.getMatrices().scale(scale, scale, 1f);
            int color = secret > 0 ? Theme.mix(Ui.INK, accent, 0.35f) : won ? Ui.INK : 0xFFD01C30;
            context.drawCenteredTextWithShadow(textRenderer, titleText, 0, 0, Ui.fade(color, in));
            context.getMatrices().pop();
        }
        float reach = Ui.easeOut((since - TITLE_AT_MS - 300) / 1_300f) * out;
        int half = titleWide + 30;
        if (reach > 0f) Ui.fadeLine(context, width / 2f - half * reach + px, width / 2f + half * reach + px, y + 21 + py, Ui.fade(accent, 0.8f * reach));
        y += 30;

        // The rest, one piece at a time.
        advanceTyping(now);
        float tremble = motif == Motif.COLD ? Math.max(0f, 1f - since / 20_000f) : 0f;
        for (int i = 0; i < pieces.size(); i++) {
            Piece p = pieces.get(i);
            y += spaceBefore.get(i) * LINE_H;
            int x = width / 2 - p.wide / 2;
            int jx = tremble > 0f ? (int) Math.round(Math.sin(now / 37.0 + i) * 0.9 * tremble) : 0;
            int color = p.speech ? Theme.mix(Ui.SOFT, motif == Motif.PLAIN ? Theme.HER_SOFT : accent, 0.35f) : Ui.SOFT;
            if (p.started) p.typing.draw(context, textRenderer, (int) (x + px * 0.5f) + jx, (int) (y + py * 0.5f), Ui.fade(color, out));
            y += LINE_H;
        }

        if (typedAt != 0 && secret > 0) {
            float f = Ui.easeOut((now - typedAt - 400) / 1_200f) * out;
            if (f > 0.02f) Ui.small(context, textRenderer, EndingsBook.summary(), width / 2, height - 52, Ui.fade(Ui.FAINT, f), true);
        }
        if (typedAt == 0 && since > BODY_AT_MS + 2_500) {
            float hint = 0.35f + 0.25f * (float) Math.sin(now / 600.0);
            Ui.small(context, textRenderer, "Click to read it all", width / 2, height - 16, Ui.fade(Ui.FAINT, hint * out), true);
        }
        super.render(context, mouseX, mouseY, delta);
    }

    /** Starts the next piece once the one before has finished, with a breath between lines. */
    private void advanceTyping(long now) {
        if (typingIndex >= pieces.size()) return;
        Piece p = pieces.get(typingIndex);
        if (!p.started) {
            if (now < nextAt) return;
            p.started = true;
            p.typing.start(0);
            return;
        }
        if (!p.typing.done()) return;
        typingIndex++;
        if (typingIndex < pieces.size()) nextAt = now + (pieces.get(typingIndex).startsLine ? LINE_GAP_MS : 0);
    }

    /** The slow light behind the words: a glow that drifts, and whatever this ending has of its own. */
    private void backdrop(DrawContext context, long since, float alpha) {
        if (alpha <= 0.01f) return;
        double t = since / 1000.0;
        float cx = width / 2f + (float) Math.sin(t / 7.0) * width * 0.05f + Parallax.x() * 12f;
        float cy = height / 2f + (float) Math.cos(t / 9.0) * height * 0.04f + Parallax.y() * 8f;
        float breathe = 1f + 0.05f * (float) Math.sin(t / 3.0);
        switch (motif) {
            case CANDLE -> {
                // Low down, warm, and never quite still.
                float flicker = 0.8f + 0.12f * (float) Math.sin(t * 9.1) + 0.08f * (float) Math.sin(t * 23.0);
                Ui.glow(context, width / 2f, height * 0.86f, width * 0.32f * breathe, height * 0.3f, Ui.fade(glow, alpha * flicker));
                Ui.glow(context, cx, cy, width * 0.45f, height * 0.38f, Ui.fade(0x14FF8A3C, alpha));
            }
            case HEART -> {
                // A slow heart: two beats, and a long wait.
                double beat = t % 1.6;
                float pulse = (float) (Math.exp(-beat * 9) + 0.6 * Math.exp(-Math.max(0, beat - 0.28) * 9) * (beat > 0.28 ? 1 : 0));
                Ui.glow(context, cx, cy, width * 0.42f * (1f + 0.06f * pulse), height * 0.36f * (1f + 0.06f * pulse), Ui.fade(glow, alpha * (0.7f + 0.3f * pulse)));
            }
            case TWO -> {
                // Two lights coming together, and staying together.
                float gap = width * 0.22f * (1f - Ui.easeInOut((float) (t / 14.0)));
                Ui.glow(context, cx - gap - width * 0.04f, cy, width * 0.26f, height * 0.3f, Ui.fade(glow, alpha));
                Ui.glow(context, cx + gap + width * 0.04f, cy, width * 0.26f, height * 0.3f, Ui.fade(0x22F08098, alpha));
            }
            case TRAIN -> {
                Ui.glow(context, cx, cy, width * 0.45f, height * 0.38f, Ui.fade(glow, alpha));
                // Lights going past the window, one every few seconds, never stopping.
                for (int k = 0; k < 3; k++) {
                    double phase = (t / 3.2 + k / 3.0) % 1.0;
                    float x = (float) (width * 1.2 - phase * width * 1.6);
                    int band = (int) (40 + 30 * k);
                    Ui.hGradient(context, x - band, 0, x, height, 0x0090A8C8, Ui.fade(0x1890A8C8, alpha));
                    Ui.hGradient(context, x, 0, x + band, height, Ui.fade(0x1890A8C8, alpha), 0x0090A8C8);
                }
            }
            case DIARY -> {
                Ui.glow(context, cx, cy, width * 0.45f, height * 0.4f, Ui.fade(glow, alpha));
                // Ruled lines drifting up, like a page being turned very slowly, and her red margin.
                int scroll = (int) (t * 4) % 14;
                for (int ly = -scroll; ly < height; ly += 14) context.fill(0, ly, width, ly + 1, Ui.fade(0x10B0A8AC, alpha));
                int margin = width / 2 - Math.min(WIDEST, width - 40) / 2 - 12;
                context.fill(margin, 0, margin + 1, height, Ui.fade(0x30E0283C, alpha));
            }
            case ENVELOPES -> {
                Ui.glow(context, cx, cy, width * 0.45f, height * 0.38f, Ui.fade(glow, alpha));
                // Envelopes, a long way off, coming down one at a time.
                for (int k = 0; k < ENVELOPE_COUNT; k++) {
                    float x = ENVELOPES[k * 3] * width, speed = ENVELOPES[k * 3 + 1];
                    float ey = (float) ((ENVELOPES[k * 3 + 2] * height + t * speed) % (height + 30)) - 20;
                    envelope(context, (int) x, (int) ey, Ui.fade(0x22E0C89C, alpha));
                }
            }
            case PHONE -> {
                Ui.glow(context, cx, cy, width * 0.4f, height * 0.36f, Ui.fade(0x1E7CA0E0, alpha));
                // A screen lighting up in the dark, every so often. Nobody answers it.
                double buzz = t % 6.0;
                float lit = buzz < 1.2 ? (float) Math.sin(buzz / 1.2 * Math.PI) : 0f;
                Ui.glow(context, width * 0.82f, height * 0.78f, width * 0.12f, height * 0.12f, Ui.fade(glow, alpha * lit));
            }
            case COLD -> Ui.glow(context, cx, cy, width * 0.48f * breathe, height * 0.4f, Ui.fade(glow, alpha));
            case PLAIN -> Ui.glow(context, cx, cy, width * 0.45f * breathe, height * 0.38f, Ui.fade(glow, alpha));
        }
    }

    private static void envelope(DrawContext context, int x, int y, int color) {
        int w = 16, h = 10;
        context.fill(x, y, x + w, y + 1, color);
        context.fill(x, y + h, x + w, y + h + 1, color);
        context.fill(x, y, x + 1, y + h, color);
        context.fill(x + w, y, x + w + 1, y + h + 1, color);
        // The flap: a V from the top corners to the middle.
        for (int i = 0; i < w / 2; i++) {
            int dy = i * (h / 2) / (w / 2) + 1;
            context.fill(x + i, y + dy, x + i + 1, y + dy + 1, color);
            context.fill(x + w - i, y + dy, x + w - i + 1, y + dy + 1, color);
        }
    }
}
