package com.kokuhaku.screen;

import com.kokuhaku.KokuhakuClient;
import com.kokuhaku.client.ClientRun;
import com.kokuhaku.client.Party;
import com.kokuhaku.client.ui.Anim;
import com.kokuhaku.client.ui.AnimatedButton;
import com.kokuhaku.client.ui.Ease;
import com.kokuhaku.client.ui.Theme;
import com.kokuhaku.client.ui.UiSounds;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;

/** What Esc brings up. Saying no goes straight back to where you were; saying yes fades it all out first. */
public class QuitScreen extends Screen implements Motion.Rises {
    private static final long QUIT_FADE_MS = 420;

    private final Screen parent;
    /** When Quit was pressed, or 0: the picture goes to black before the game closes. */
    private long quitting = 0L;

    public QuitScreen(Screen parent) {
        super(KokuhakuClient.menuText("Are you sure you want to quit?"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int y = height / 2 + 2;
        // Each one centred under the question, as wide as its word.
        Text quit = KokuhakuClient.menuText("Quit"), stay = KokuhakuClient.menuText("Stay");
        int qw = textRenderer.getWidth(quit) + 16, sw = textRenderer.getWidth(stay) + 16;
        addDrawableChild(new AnimatedButton(width / 2 - qw / 2, y, qw, 18, quit, b -> quit()));
        addDrawableChild(new AnimatedButton(width / 2 - sw / 2, y + 20, sw, 18, stay, b -> close()));
        Motion.stagger(this, children(), 140);
    }

    private void quit() {
        if (quitting != 0L) return;
        quitting = Anim.now();
        UiSounds.play("kokuhaku:v2.ui_close", 0.4f, 0.8f);
        for (var child : children()) if (child instanceof AnimatedButton b) b.active = false;
    }

    @Override
    public void tick() {
        if (quitting != 0L && Anim.now() - quitting >= QUIT_FADE_MS) client.scheduleStop();
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return quitting == 0L;
    }

    @Override
    public void close() {
        if (quitting != 0L) return;
        Motion.back(parent);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        Ui.backdrop(context, this);
        float in = Motion.in(this);
        // Wide enough for the question at its size, and never wider than the screen.
        int half = Math.min(width / 2 - 8, Math.max(110, (int) (textRenderer.getWidth(title) * 1.5f / 2) + 24));
        // The panel opens from its middle as it comes in.
        int grow = Math.round(10 * (1f - Ease.outCubic(in)));
        Ui.panel(context, width / 2 - half + grow, height / 2 - 50 + grow / 2, width / 2 + half - grow, height / 2 + 48 - grow / 2, in);
        float scale = Math.min(1.5f, (half * 2 - 16) / (float) Math.max(1, textRenderer.getWidth(title)));
        Ui.heading(context, textRenderer, title, width / 2, height / 2 - 38, scale, in);
        // In the lobby the party count isn't known yet, so count who's in the room.
        boolean host = client.isIntegratedServerRunning() && (ClientRun.party > 1 || Party.members.size() > 1);
        // A run you're hosting saves every morning; anything else doesn't.
        String line = host ? "This ends the game for your whole party."
                : ClientRun.active && !Party.isGuest(client) ? "Continue puts you back in bed this morning."
                : "Nothing here is saved.";
        context.drawCenteredTextWithShadow(textRenderer, Text.literal(line), width / 2, height / 2 - 14, Theme.alpha(0xFF8C7C80, in));
        super.render(context, mouseX, mouseY, delta);
        if (quitting != 0L) {
            float black = Ease.inOutSine((Anim.now() - quitting) / (float) QUIT_FADE_MS);
            context.getMatrices().push();
            context.getMatrices().translate(0, 0, 450);
            context.fill(0, 0, width, height, (int) (Math.min(1f, black) * 255) << 24);
            context.getMatrices().pop();
        }
    }
}
