package com.kokuhaku.screen;

import com.kokuhaku.KokuhakuClient;
import com.kokuhaku.client.ArmView;
import com.kokuhaku.client.Cutscene;
import com.kokuhaku.client.StudentSkins;
import com.kokuhaku.game.Scenarios;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Invisible screen held open during a cutscene: it swallows every key and
 * click (Esc included) and draws the fades and any news on the black.
 */
public class CutsceneScreen extends Screen {
    private static final float ARM_LENGTH = 0.95f, ARM_ANGLE = -14f, HER_ANGLE = 62f;
    private final Random random = new Random();

    public CutsceneScreen() {
        super(Text.empty());
    }

    /** Your own arm, up in front of you and shaking; on the worse days, her hand closed round it. */
    private void renderArm(DrawContext context) {
        float raised = Cutscene.armRaised();
        if (raised <= 0f || client.player == null) return;
        int strike = Cutscene.strikes;
        int shake = 2 + strike * 2;
        float dx = random.nextInt(shake * 2 + 1) - shake, dy = random.nextInt(shake * 2 + 1) - shake;
        float size = height * ARM_LENGTH;
        float tipX = width * 0.56f + dx, tipY = height * 0.34f + (1f - raised) * height * 0.8f + dy;
        ArmView.draw(context, client.player.getSkinTexture(), ArmView.thin(client.player), tipX, tipY, ARM_ANGLE, size, 1f);
        if (strike >= 2) {
            // Her arm comes in from the side and takes you by the wrist. Hers isn't shaking.
            float wristX = width * 0.56f + size * 0.05f, wristY = tipY + size * 0.3f;
            ArmView.draw(context, StudentSkins.texture(Cutscene.herSkin), true, wristX - dx, wristY - dy, HER_ANGLE, size, 1f);
        }
    }

    /** Whether you're carrying lunch through this scene. */
    protected boolean showsTray() {
        return Cutscene.type() == Cutscene.Type.WALK;
    }

    /** Lunch, held out in front of you and rocking a little with each step. */
    protected void renderTray(DrawContext context) {
        var tray = com.kokuhaku.client.ClientRun.tray;
        if (tray == null || !showsTray()) return;
        double step = System.currentTimeMillis() / 170.0;
        float bob = (float) Math.sin(step) * 3f, tip = (float) Math.sin(step * 0.5) * 2f;
        float cx = width / 2f, top = height - height / 5f + bob;
        // Held out in front, so the far edge is narrower than the near one; it tips a little as you walk.
        float far = width / 6f, near = width / 4.4f, rim = 5f;
        float fl = cx - far + tip, fr = cx + far - tip, nl = cx - near, nr = cx + near;
        // Its shadow on whatever's below, then the rim, then the dished middle a shade lighter.
        Ui.quad(context, fl - 6, top + 4, 0x00000000, fr + 6, top + 4, 0x00000000, nr + 10, height, 0x60000000, nl - 10, height, 0x60000000);
        Ui.quad(context, fl, top, 0xFF2E1A1C, fr, top, 0xFF2E1A1C, nr, height, 0xFF4E2C30, nl, height, 0xFF4E2C30);
        float inset = rim / (height - top);
        float il = fl + rim + (nl - fl) * inset, ir = fr - rim + (nr - fr) * inset;
        Ui.quad(context, il, top + rim, 0xFF4A2629, ir, top + rim, 0xFF4A2629, nr - rim * 1.6f, height, 0xFF7A3F45, nl + rim * 1.6f, height, 0xFF7A3F45);
        context.draw();
        // Light catches the far lip, and the inside of the rim nearest you sits in its own shade.
        Ui.fadeLine(context, fl + 2, fr - 2, top, 0x70FFFFFF);
        Ui.fadeLine(context, il + 2, ir - 2, top + rim, 0x50000000);
        // A soft sheen across the lacquer, as lit from above.
        Ui.glow(context, cx, top + (height - top) * 0.55f, (ir - il) * 0.4f, (height - top) * 0.35f, 0x18FFFFFF);
        context.getMatrices().push();
        context.getMatrices().translate(width / 2f - 24f, top - 14f, 0f);
        context.getMatrices().scale(3f, 3f, 1f);
        context.drawItem(tray, 0, 0);
        context.getMatrices().pop();
    }

    /** Your eyes won't stay open: the dark comes in soft from the top and the bottom. */
    private void renderLids(DrawContext context, float open) {
        int lid = (int) (height * 0.5f * (1f - open));
        int soft = (int) (height * 0.2f);
        context.fill(0, 0, width, lid, 0xFF000000);
        context.fill(0, height - lid, width, height, 0xFF000000);
        context.fillGradient(0, lid, width, lid + soft, 0xFF000000, 0);
        context.fillGradient(0, height - lid - soft, width, height - lid, 0, 0xFF000000);
    }

    protected boolean swallowsInput() {
        return true;
    }

    @Override
    protected void init() {
        // Not Mouse.lockCursor(): that closes the current screen.
        GLFW.glfwSetInputMode(client.getWindow().getHandle(), GLFW.GLFW_CURSOR, GLFW.GLFW_CURSOR_HIDDEN);
    }

    @Override
    public void removed() {
        // Give the pointer back, or a dialogue opened over us has none.
        GLFW.glfwSetInputMode(client.getWindow().getHandle(), GLFW.GLFW_CURSOR, GLFW.GLFW_CURSOR_NORMAL);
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
        return true;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        return swallowsInput() || super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public void tick() {
        if (!Cutscene.active()) close();
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        float hurt = Cutscene.hurt();
        if (hurt > 0f) {
            // Thin over the middle, thick round the edges, where you can't see properly any more.
            context.fill(0, 0, width, height, (int) (hurt * 0.55f * 255) << 24 | 0x500008);
            Ui.vignette(context, width, height, Math.min(1f, hurt * 1.6f), 0x500008);
        }
        int white = (int) (Cutscene.flash() * 255);
        if (white > 0) context.fill(0, 0, width, height, white << 24 | 0xFFFFFF);
        int black = (int) (Cutscene.blackness() * 255);
        if (black > 0) context.fill(0, 0, width, height, black << 24);
        renderArm(context);
        renderTray(context);
        if (Cutscene.type() == Cutscene.Type.DRAG) renderLids(context, Cutscene.dragEyes());
        if (Cutscene.type() == Cutscene.Type.JOURNEY) {
            com.kokuhaku.client.Journey.render(context, textRenderer, width, height);
            return;
        }
        if (Cutscene.type() == Cutscene.Type.BLACK && !Cutscene.text().isEmpty()) {
            renderTyped(context);
            return;
        }
        // Wrapped, so long news still fits on a narrow screen. Blank lines stay as pauses.
        List<OrderedText> parts = new ArrayList<>();
        for (String line : Cutscene.text().split("\n")) {
            if (line.isEmpty()) parts.add(null);
            else parts.addAll(textRenderer.wrapLines(KokuhakuClient.menuText(line), Math.max(40, width - 40)));
        }
        int y = Cutscene.type() == Cutscene.Type.JEALOUS ? height - 40 - (parts.size() - 1) * 14 : height / 2 - parts.size() * 7;
        for (OrderedText part : parts) {
            if (part != null) context.drawCenteredTextWithShadow(textRenderer, part, width / 2, y, 0xFFD01C30);
            y += 14;
        }
    }

    private static final long BLANK_PAUSE_MS = 400, UNSAID_HOLD_MS = 700;
    private static final double DELETE_CPS = 60;
    private long lastElapsed = 0;
    private int clicksTyped = 0, clicksDeleted = 0;

    /** The night, typed out a letter at a time. A line that starts as UNSAID gets taken back. */
    private void renderTyped(DrawContext context) {
        String[] lines = Cutscene.text().split("\n");
        int total = 0;
        for (String line : lines) total += visible(line).length();
        double cps = Math.max(40, total / (0.6 * Cutscene.durationMs() / 1000.0));
        long elapsed = Cutscene.elapsedMs();
        if (elapsed < lastElapsed) {
            // A new scene.
            clicksTyped = 0;
            clicksDeleted = 0;
        }
        lastElapsed = elapsed;
        double clock = Math.max(0, elapsed);
        int typed = 0, deleted = 0;
        List<String> shown = new ArrayList<>();
        for (String raw : lines) {
            if (clock <= 0) break;
            if (raw.isEmpty()) {
                shown.add("");
                clock -= BLANK_PAUSE_MS;
                continue;
            }
            boolean unsaid = raw.startsWith(Scenarios.UNSAID);
            String line = visible(raw);
            double typing = line.length() * 1000.0 / cps;
            if (clock < typing) {
                int n = Math.min(line.length(), (int) Math.floor(clock * cps / 1000.0));
                shown.add(line.substring(0, n));
                typed += n;
                break;
            }
            typed += line.length();
            clock -= typing;
            if (!unsaid) {
                shown.add(line);
                continue;
            }
            if (clock < UNSAID_HOLD_MS) {
                shown.add(line);
                break;
            }
            clock -= UNSAID_HOLD_MS;
            double deleting = line.length() * 1000.0 / DELETE_CPS;
            if (clock < deleting) {
                int gone = Math.min(line.length(), (int) Math.floor(clock * DELETE_CPS / 1000.0));
                shown.add(line.substring(0, line.length() - gone));
                deleted += gone;
                break;
            }
            deleted += line.length();
            clock -= deleting;
            shown.add("");
        }
        // Keys under someone's fingers, somewhere.
        if (typed / 3 > clicksTyped) {
            clicksTyped = typed / 3;
            client.getSoundManager().play(PositionedSoundInstance.master(SoundEvents.BLOCK_WOODEN_BUTTON_CLICK_ON, 1.6f + random.nextFloat() * 0.3f, 0.06f));
        }
        if (deleted / 3 > clicksDeleted) {
            clicksDeleted = deleted / 3;
            client.getSoundManager().play(PositionedSoundInstance.master(SoundEvents.BLOCK_WOODEN_BUTTON_CLICK_ON, 1.2f, 0.06f));
        }
        // Laid out as it will end, so nothing jumps about while it's typed.
        int wrap = Math.max(40, width - 40), rows = 0;
        for (String line : lines) {
            rows += line.isEmpty() || line.startsWith(Scenarios.UNSAID) ? 1 : textRenderer.wrapLines(KokuhakuClient.menuText(line), wrap).size();
        }
        int y = height / 2 - rows * 7;
        for (String line : shown) {
            if (line.isEmpty()) {
                y += 14;
                continue;
            }
            for (OrderedText part : textRenderer.wrapLines(KokuhakuClient.menuText(line), wrap)) {
                context.drawCenteredTextWithShadow(textRenderer, part, width / 2, y, 0xFFD01C30);
                y += 14;
            }
        }
    }

    private static String visible(String line) {
        return line.startsWith(Scenarios.UNSAID) ? line.substring(Scenarios.UNSAID.length()) : line;
    }
}
