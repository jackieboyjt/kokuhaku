package com.kokuhaku.screen;

import com.kokuhaku.KokuhakuClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/** After the ending: one line at a time, everything she did that you never saw. */
public class ReelScreen extends Screen {
    private static final long LINE_MS = 1900, STAYS_MS = 25_000;
    private static final int WIDEST = 400, LINE_HEIGHT = 11, GAP = 4;

    private final String[] lines;
    private final Runnable after;
    private final long opened = System.currentTimeMillis();
    private long skipped = 0;
    private int sounded = -1;
    private boolean done = false, photographed = false;

    public ReelScreen(String text, Runnable after) {
        super(KokuhakuClient.menuText("What She Did"));
        this.lines = text.split("\n", -1);
        // Then her month, night by night, if there's one to show.
        net.minecraft.nbt.NbtCompound recap = com.kokuhaku.client.ClientRun.recap;
        com.kokuhaku.client.ClientRun.recap = null;
        this.after = recap == null ? after : () -> net.minecraft.client.MinecraftClient.getInstance().setScreen(new RecapScreen(recap, after));
    }

    @Override
    protected void init() {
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

    private long allShownAt() {
        return opened + lines.length * LINE_MS - skipped;
    }

    private void advance() {
        long now = System.currentTimeMillis();
        if (now < allShownAt()) {
            skipped += allShownAt() - now;
        } else if (!done) {
            done = true;
            after.run();
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        advance();
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        advance();
        return true;
    }

    @Override
    public void tick() {
        int showing = shown();
        if (showing > sounded && showing < lines.length && !lines[showing].isEmpty()) {
            client.getSoundManager().play(PositionedSoundInstance.master(SoundEvents.ENTITY_WARDEN_HEARTBEAT, 1f, 0.35f));
        }
        sounded = Math.max(sounded, showing);
        if (com.kokuhaku.client.DevShots.ON && !photographed && showing >= lines.length) {
            photographed = true;
            com.kokuhaku.client.DevShots.take();
        }
        if (!done && System.currentTimeMillis() > allShownAt() + STAYS_MS) {
            done = true;
            after.run();
        }
    }

    private int shown() {
        return (int) ((System.currentTimeMillis() + skipped - opened) / LINE_MS);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        long now = System.currentTimeMillis();
        context.fill(0, 0, width, height, 0xFF000000);
        Ui.heading(context, textRenderer, title, width / 2, 12, 1.6f, Ui.easeOut((now - opened) / 900f));
        int wide = Math.min(WIDEST, width - 32), left = (width - wide) / 2;
        // Where the reel is, to the frame: each line eases in from the left and the list glides up to make room.
        float clock = (now + skipped - opened) / (float) LINE_MS;
        int showing = shown();
        List<List<OrderedText>> wrapped = new ArrayList<>();
        for (String line : lines) wrapped.add(textRenderer.wrapLines(KokuhakuClient.menuText(line), wide));
        // On a small screen the older lines rise under the title, so the newest stays above the prompt.
        float total = 0;
        for (int i = 0; i <= showing && i < lines.length; i++) {
            float grown = i < showing ? 1f : Ui.easeOut((clock - i) * 3f);
            total += (wrapped.get(i).size() * LINE_HEIGHT + GAP) * grown;
        }
        int top = 38;
        float y = Math.min(top, height - 28 - total);
        context.enableScissor(0, 34, width, height - 24);
        for (int i = 0; i <= showing && i < lines.length; i++) {
            float in = i < showing ? 1f : Ui.easeOut((clock - i) * 2.2f);
            int color = i == 0 ? Ui.INK : lines[i].startsWith("Day ") ? Ui.SOFT : Ui.ACCENT;
            int nudge = (int) (8 * (1f - in));
            for (OrderedText part : wrapped.get(i)) {
                if (in > 0.02f) context.drawTextWithShadow(textRenderer, part, left - nudge, Math.round(y), Ui.fade(color, in));
                y += LINE_HEIGHT;
            }
            y += GAP;
        }
        context.disableScissor();
        // Lines rising under the title melt into the dark instead of being cut off.
        if (total > height - 28 - top) {
            // The text is drawn when the frame's batch is flushed, so flush it first or the fade goes underneath.
            context.draw();
            context.getMatrices().push();
            context.getMatrices().translate(0, 0, 200);
            context.fillGradient(0, 34, width, 52, 0xFF000000, 0x00000000);
            context.getMatrices().pop();
        }
        if (showing >= lines.length) {
            float prompt = Ui.easeOut((clock - lines.length) * 2f) * (0.7f + 0.3f * (float) Math.sin(now / 520.0));
            Ui.small(context, textRenderer, "Click to go on", width / 2, height - 14, Ui.fade(Ui.MUTED, prompt), true);
        }
    }
}
