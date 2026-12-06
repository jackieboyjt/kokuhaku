package com.kokuhaku.screen;

import com.kokuhaku.KokuhakuClient;
import com.kokuhaku.client.ClientRun;
import com.kokuhaku.client.Party;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;

/** What Esc brings up. Saying no goes straight back to where you were. */
public class QuitScreen extends Screen {
    private final Screen parent;

    public QuitScreen(Screen parent) {
        super(KokuhakuClient.menuText("Are you sure you want to quit?"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int y = height / 2 + 2;
        // Each one centred under the question, as wide as its word.
        Text quit = KokuhakuClient.menuText("Quit"), stay = KokuhakuClient.menuText("Stay");
        int qw = textRenderer.getWidth(quit) + 10, sw = textRenderer.getWidth(stay) + 10;
        addDrawableChild(new MenuButton(width / 2 - qw / 2, y, qw, 18, quit, b -> client.scheduleStop()));
        addDrawableChild(new MenuButton(width / 2 - sw / 2, y + 20, sw, 18, stay, b -> close()));
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    @Override
    public void close() {
        client.setScreen(parent);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        Ui.backdrop(context, this);
        // Wide enough for the question at its size, and never wider than the screen.
        int half = Math.min(width / 2 - 8, Math.max(110, (int) (textRenderer.getWidth(title) * 1.5f / 2) + 24));
        Ui.panel(context, width / 2 - half, height / 2 - 50, width / 2 + half, height / 2 + 48, 1f);
        float scale = Math.min(1.5f, (half * 2 - 16) / (float) Math.max(1, textRenderer.getWidth(title)));
        Ui.heading(context, textRenderer, title, width / 2, height / 2 - 38, scale, 1f);
        // In the lobby the party count isn't known yet, so count who's in the room.
        boolean host = client.isIntegratedServerRunning() && (ClientRun.party > 1 || Party.members.size() > 1);
        // A run you're hosting saves every morning; anything else doesn't.
        String line = host ? "This ends the game for your whole party."
                : ClientRun.active && !Party.isGuest(client) ? "Continue puts you back in bed this morning."
                : "Nothing here is saved.";
        context.drawCenteredTextWithShadow(textRenderer, Text.literal(line),
                width / 2, height / 2 - 14, 0xFF8C7C80);
        super.render(context, mouseX, mouseY, delta);
    }
}
