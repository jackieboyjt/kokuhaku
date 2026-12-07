package com.kokuhaku.screen;

import com.kokuhaku.KokuhakuClient;
import com.kokuhaku.client.ClientRun;
import com.kokuhaku.client.EndingsBook;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.MessageScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;

import java.util.List;

/**
 * Black screen with the result, then back to the bedroom menu. Being taken (day 31 included)
 * ends in the JumpscareScreen instead; a loss lands here only when there's no her to show:
 * expelled, two weeks kept in her house, or a ghost with nobody left to haunt.
 */
public class EndScreen extends Screen {
    private static final long SHOW_MS = 8000, LINE_MS = 2500, RISE_MS = 900, FADE_OUT_MS = 900;
    private static final int WIDEST = 380;

    private final boolean won;
    private final String[] lines;
    private final long opened = System.currentTimeMillis();
    private boolean leaving = false;

    public EndScreen(boolean won, String text) {
        super(Text.literal(won ? "Found her" : "Too late"));
        this.won = won;
        this.lines = text.split("\n");
        EndingsBook.saw(text);
        com.kokuhaku.client.Profile.finished(won);
        if (text.startsWith(com.kokuhaku.game.Endings.KEPT_HER_PROMISE)) com.kokuhaku.client.Profile.wonForHer();
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return false;
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    private long showFor() {
        return Math.max(SHOW_MS, lines.length * LINE_MS);
    }

    @Override
    public void tick() {
        if (!leaving && System.currentTimeMillis() - opened > showFor()) {
            leaving = true;
            if (ClientRun.reel == null) {
                leave();
                return;
            }
            String reel = ClientRun.reel;
            ClientRun.reel = null;
            client.setScreen(new ReelScreen(reel, this::leave));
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
        long since = System.currentTimeMillis() - opened;
        float dark = Ui.easeInOut(since / 1500f);
        context.fill(0, 0, width, height, (int) (dark * 255) << 24);
        // Last of all, the words sink back into the dark before whatever comes next.
        float out = 1f - Ui.easeInOut((since - (showFor() - FADE_OUT_MS)) / (float) FADE_OUT_MS);
        Ui.glow(context, width / 2f, height / 2f, width * 0.45f, height * 0.38f, Ui.fade(won ? 0x24A8A0B0 : 0x38500008, dark * out));
        Ui.vignette(context, width, height, 0.7f * dark);
        int wide = Math.min(WIDEST, width - 40);
        // Laid out as it'll end, so nothing shifts as the lines arrive.
        int rows = 0;
        for (int i = 1; i < lines.length; i++) rows += Math.max(1, textRenderer.wrapLines(KokuhakuClient.menuText(lines[i]), wide).size());
        int y = height / 2 - (26 + rows * 12) / 2;
        for (int i = 0; i < lines.length; i++) {
            // The lines come up one at a time, so a secret ending can land.
            float in = Ui.easeOut((since - i * LINE_MS / 2f) / RISE_MS) * out;
            int rise = (int) (5 * (1f - Ui.easeOut((since - i * LINE_MS / 2f) / RISE_MS)));
            if (i == 0) {
                // The result, larger, with a red line opening out under it.
                context.getMatrices().push();
                context.getMatrices().translate(width / 2f, y + rise, 0);
                context.getMatrices().scale(2f, 2f, 1f);
                context.drawCenteredTextWithShadow(textRenderer, KokuhakuClient.menuText(lines[0]), 0, 0, Ui.fade(won ? Ui.INK : 0xFFD01C30, in));
                context.getMatrices().pop();
                float reach = Ui.easeOut((since - 300) / 1200f) * out;
                int half = (int) (textRenderer.getWidth(KokuhakuClient.menuText(lines[0])) + 30);
                if (reach > 0f) Ui.fadeLine(context, width / 2f - half * reach, width / 2f + half * reach, y + 21, Ui.fade(Ui.ACCENT, 0.8f * reach));
                y += 30;
                continue;
            }
            List<OrderedText> parts = textRenderer.wrapLines(KokuhakuClient.menuText(lines[i]), wide);
            for (OrderedText part : parts) {
                if (in > 0.02f) context.drawCenteredTextWithShadow(textRenderer, part, width / 2, y + rise, Ui.fade(Ui.SOFT, in));
                y += 12;
            }
            if (parts.isEmpty()) y += 12;
        }
    }
}
