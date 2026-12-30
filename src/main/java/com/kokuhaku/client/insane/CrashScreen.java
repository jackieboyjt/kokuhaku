package com.kokuhaku.client.insane;

import com.kokuhaku.client.GameSettings;
import com.kokuhaku.client.WindowTitle;
import com.kokuhaku.client.fx.ScreenFx;
import com.kokuhaku.game.SetPieces;
import com.kokuhaku.client.ui.Ease;
import com.kokuhaku.client.ui.UiSounds;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.client.util.ScreenshotRecorder;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.Util;

import java.util.Random;

/**
 * The game stops. The picture holds on the last frame, every sound cuts out, the window's title freezes. A moment later
 * Windows decides it isn't responding: the picture greys over and the dialog comes up asking whether to close it. For
 * three seconds that's all there is. Then black, and the server's face comes through it (game/FakeCrash).
 *
 * The buttons do what they'd do: "Wait" puts the dialog away and leaves you with the frozen picture; "Close" lets the
 * window die to black. Neither helps. Nothing pauses, and Escape does nothing.
 *
 * It only ever opens over the game itself (or the chat box): over any other menu it doesn't happen at all, and the
 * server's told so it holds the face back.
 */
public final class CrashScreen extends Screen {
    private static final Identifier FROZEN = new Identifier("kokuhaku", "insane/frozen");
    /** When things happen, in ms from the freeze: Windows noticing, the dialog, the moment it's wrong. */
    private static final long NOT_RESPONDING_MS = 1400, WASH_MS = 600, DIALOG_MS = 1900, DIALOG_IN_MS = 140, WRONG_MS = 3950, WRONG_FOR_MS = 150;
    /** How long to stay black under the face once it's come, and how long to wait for it past when it's due. */
    private static final long LET_GO_AFTER_MS = 160, FACE_LATE_MS = 2000;
    private static final int DIALOG_W = 300, DIALOG_H = 118, LINK_H = 20;
    private static final String TITLE = "Minecraft* 1.20.1";

    private static CrashScreen open;

    private final long started = Util.getMeasuringTimeMs();
    private final long blackAt, giveUpAt;
    private final int frozenW, frozenH;
    private final String title = WindowTitle.scrambled();
    private final Random random = new Random();
    private NativeImageBackedTexture texture;
    private boolean dialogGone = false, closing = false, done = false;
    private long closedAt = 0, faceCameAt = -1;

    private CrashScreen(NativeImage frame, int faceAtTicks) {
        super(Text.literal(TITLE));
        frozenW = frame.getWidth();
        frozenH = frame.getHeight();
        texture = new NativeImageBackedTexture(frame);
        MinecraftClient.getInstance().getTextureManager().registerTexture(FROZEN, texture);
        long faceAt = faceAtTicks * 50L;
        blackAt = faceAt - 120;
        giveUpAt = faceAt + FACE_LATE_MS;
    }

    /**
     * The game's "frozen": anything that would start a sound of its own (a heartbeat, a drone, a chime) holds off till
     * it's over. pauseAll only stops what was already playing. The face's own sounds come through ScreenFx regardless.
     */
    public static boolean isOpen() {
        return open != null;
    }

    /** The server says now. The last frame drawn is the one that stays. */
    static void start(MinecraftClient client, int faceAtTicks) {
        if (client.player == null || open != null) return;
        // A menu's open (the bag, the phone, a chest, the settings): not now, and the face isn't coming either.
        if (client.currentScreen != null && !(client.currentScreen instanceof ChatScreen)) {
            InsaneClient.tell(SetPieces.CRASH);
            return;
        }
        NativeImage frame;
        try {
            frame = ScreenshotRecorder.takeScreenshot(client.getFramebuffer());
        } catch (RuntimeException e) {
            return;
        }
        // Whatever was moving on the screen stops where it is, in the frozen frame.
        ScreenFx.clear();
        CrashScreen screen = new CrashScreen(frame, faceAtTicks);
        open = screen;
        client.getSoundManager().pauseAll();
        client.setScreen(screen);
    }

    /** Leaving the server in the middle of it: let everything go. */
    static void abandon(MinecraftClient client) {
        if (open != null) open.release(client, false);
    }

    @Override
    public void tick() {
        // The black holds until the face is actually here, on the server's clock and through any lag, then a moment more.
        long t = elapsed();
        if (faceCameAt < 0 && t >= blackAt && ScreenFx.hasFace()) faceCameAt = t;
        if (faceCameAt >= 0 && t - faceCameAt >= LET_GO_AFTER_MS || t >= giveUpAt) release(client, true);
    }

    /**
     * The window's title freezes with everything else, and Windows says what it thinks. Every client tick, after
     * WindowTitle's own scrambling (InsaneClient's tick is registered after it).
     */
    static void titleTick(MinecraftClient client) {
        CrashScreen s = open;
        if (s == null || client.getWindow() == null) return;
        client.getWindow().setTitle(s.elapsed() >= NOT_RESPONDING_MS ? s.title + " (Not Responding)" : s.title);
    }

    private long elapsed() {
        return Util.getMeasuringTimeMs() - started;
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        long t = elapsed();
        if (t >= blackAt || closing && t - closedAt > 260) {
            context.fill(0, 0, width, height, 0xFF000000);
            return;
        }
        context.drawTexture(FROZEN, 0, 0, width, height, 0f, 0f, frozenW, frozenH, frozenW, frozenH);
        // Not responding: the whole window washes over pale.
        float wash = Ease.outCubic((t - NOT_RESPONDING_MS) / (float) WASH_MS);
        if (wash > 0f) context.fill(0, 0, width, height, (int) (wash * 0.42f * 255) << 24 | 0xFFFFFF);
        if (closing) {
            // The window going: darker, then gone.
            float dark = Ease.inCubic((t - closedAt) / 260f);
            context.fill(0, 0, width, height, (int) (dark * 255) << 24);
            return;
        }
        if (dialogGone || t < DIALOG_MS) return;
        float in = Ease.outCubic((t - DIALOG_MS) / (float) DIALOG_IN_MS);
        drawDialog(context, mouseX, mouseY, t, in);
    }

    private int dialogX() {
        return (width - DIALOG_W) / 2;
    }

    private int dialogY() {
        return (height - DIALOG_H) / 2;
    }

    private void drawDialog(DrawContext context, int mouseX, int mouseY, long t, float in) {
        int x = dialogX(), y = dialogY();
        int a = (int) (in * 255);
        var m = context.getMatrices();
        m.push();
        m.translate(0, 0, 200);
        // A soft shadow under it, then the window itself.
        for (int i = 1; i <= 6; i++) context.fill(x - i, y - i + 2, x + DIALOG_W + i, y + DIALOG_H + i + 2, (int) (a * 0.05f) << 24);
        context.fill(x, y, x + DIALOG_W, y + DIALOG_H, a << 24 | 0xFFFFFF);
        context.fill(x, y, x + DIALOG_W, y + 22, a << 24 | 0xF3F3F3);
        context.fill(x, y + 22, x + DIALOG_W, y + 23, a << 24 | 0xE5E5E5);
        context.drawText(textRenderer, TITLE, x + 9, y + 8, a << 24 | 0x5C5C5C, false);
        context.drawText(textRenderer, "X", x + DIALOG_W - 15, y + 8, a << 24 | 0x5C5C5C, false);
        boolean wrong = t >= WRONG_MS && t < WRONG_MS + WRONG_FOR_MS;
        int tx = x + 16, ty = y + 34;
        int blue = a << 24 | 0x1C3F94;
        if (wrong && GameSettings.photosafe) {
            // Photosensitive mode: the words change, and nothing flickers.
            context.drawText(textRenderer, "She is not responding", tx, ty, a << 24 | 0xB0102A, false);
        } else if (wrong) {
            // For a moment it says something else, and the dialog tears with it.
            int slide = random.nextInt(7) - 3;
            context.drawText(textRenderer, "She is not responding", tx + slide, ty, a << 24 | 0xB0102A, false);
            for (int i = 0; i < 3; i++) {
                int band = y + random.nextInt(DIALOG_H);
                context.fill(x, band, x + DIALOG_W, band + 1 + random.nextInt(2), random.nextBoolean() ? 0x50000000 : 0x40B0102A);
            }
        } else {
            context.drawText(textRenderer, TITLE + " is not responding", tx, ty, blue, false);
        }
        context.drawText(textRenderer, "If you close the program, you might lose information.", tx, ty + 16, a << 24 | 0x444444, false);
        link(context, mouseX, mouseY, tx - 6, y + 64, "Close the program", a);
        link(context, mouseX, mouseY, tx - 6, y + 64 + LINK_H + 4, "Wait for the program to respond", a);
        m.pop();
    }

    /** One of Windows' arrow-and-words buttons, lit when the mouse is over it. */
    private void link(DrawContext context, int mouseX, int mouseY, int x, int y, String label, int a) {
        int w = DIALOG_W - 20;
        if (over(mouseX, mouseY, x, y, w)) {
            context.fill(x, y, x + w, y + LINK_H, a << 24 | 0xCCE4F7);
            context.fill(x + 1, y + 1, x + w - 1, y + LINK_H - 1, a << 24 | 0xE5F1FB);
        }
        int blue = a << 24 | 0x1C3F94;
        context.drawText(textRenderer, "\u2192", x + 6, y + 6, blue, false);
        context.drawText(textRenderer, label, x + 20, y + 6, blue, false);
    }

    private boolean over(double mouseX, double mouseY, int x, int y, int w) {
        return mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + LINK_H;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        long t = elapsed();
        if (button != 0 || dialogGone || closing || t < DIALOG_MS || t >= blackAt) return true;
        int x = dialogX() + 10, y = dialogY() + 64, w = DIALOG_W - 20;
        if (over(mouseX, mouseY, x, y, w)) {
            UiSounds.play("minecraft:ui.button.click", 0.25f, 1.6f);
            closing = true;
            closedAt = t;
        } else if (over(mouseX, mouseY, x, y + LINK_H + 4, w)) {
            UiSounds.play("minecraft:ui.button.click", 0.25f, 1.6f);
            dialogGone = true;
        }
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        // A frozen window doesn't answer.
        return true;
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
    public void removed() {
        // Something else took the screen (a scene starting): everything comes back.
        release(client, false);
    }

    /** Sound back, texture gone. back: and the screen goes, back to the game. */
    private void release(MinecraftClient client, boolean back) {
        if (done) return;
        done = true;
        if (open == this) open = null;
        if (client == null) client = MinecraftClient.getInstance();
        client.getSoundManager().resumeAll();
        if (texture != null) {
            client.getTextureManager().destroyTexture(FROZEN);
            texture = null;
        }
        if (back && client.currentScreen == this) client.setScreen(null);
    }
}
