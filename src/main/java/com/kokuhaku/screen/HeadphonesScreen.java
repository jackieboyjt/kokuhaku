package com.kokuhaku.screen;

import com.kokuhaku.KokuhakuClient;
import com.kokuhaku.client.DevShots;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

/** The first thing you see: a quiet word about headphones, fading up out of the black and back into it. */
public class HeadphonesScreen extends Screen {
    private static final Identifier ICON = new Identifier(KokuhakuClient.MOD_ID, "textures/gui/headphones.png");
    private static final long FADE_MS = 1300, HOLD_MS = 2200, ALL_MS = FADE_MS * 2 + HOLD_MS;
    private static final int ICON_SIZE = 256, ICON_DRAWN = 64;
    private static final Text WORDS = Text.literal("Headphones are recommended for this game");
    private static boolean seen = false;

    private final long opened = System.currentTimeMillis();
    private boolean photographed = false;

    public HeadphonesScreen() {
        super(Text.empty());
    }

    /** Once each time the game's opened: it isn't something anyone needs telling twice. */
    public static Screen first() {
        if (seen) return new KokuhakuTitleScreen();
        seen = true;
        return new HeadphonesScreen();
    }

    private boolean leaving = false;

    /** On to the title through black: straight from the dark if it's already faded, or a quick fade if you skipped. */
    private void done() {
        if (leaving) return;
        leaving = true;
        long since = System.currentTimeMillis() - opened;
        boolean dark = since >= ALL_MS - 80;
        com.kokuhaku.client.ui.UiFx.open(new KokuhakuTitleScreen(), 0x000000, dark ? 0 : 220, 420);
    }

    @Override
    public void tick() {
        long since = System.currentTimeMillis() - opened;
        if (DevShots.ON && !photographed && since > FADE_MS + HOLD_MS / 2) {
            photographed = true;
            DevShots.take();
        }
        if (since > ALL_MS) done();
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        done();
        return true;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        done();
        return true;
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        context.fill(0, 0, width, height, 0xFF000000);
        long since = System.currentTimeMillis() - opened;
        float alpha = Ui.easeInOut(Math.min(1f, Math.min(since, ALL_MS - since) / (float) FADE_MS));
        if (alpha <= 0.02f) return;
        // Drifts up a touch as it comes in, and keeps drifting as it goes.
        float rise = since < ALL_MS / 2 ? (1f - alpha) * 6f : -(1f - alpha) * 6f;
        int mid = width / 2, size = Math.min(ICON_DRAWN, height / 4), block = size + 34;
        int top = (height - block) / 2;
        var m = context.getMatrices();
        m.push();
        m.translate(0, rise, 0);
        // A faint warm light behind the headphones, the only colour on the black.
        Ui.glow(context, mid, top + size / 2f, size * 1.4f, size * 0.9f, Ui.fade(0x2AE0283C, alpha));
        RenderSystem.enableBlend();
        RenderSystem.setShaderColor(1f, 1f, 1f, alpha);
        context.drawTexture(ICON, mid - size / 2, top, size, size, 0, 0, ICON_SIZE, ICON_SIZE, ICON_SIZE, ICON_SIZE);
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
        int y = top + size + 12;
        Text words = KokuhakuClient.menuText(WORDS.getString());
        context.drawCenteredTextWithShadow(textRenderer, words, mid, y, Ui.fade(Ui.INK, alpha));
        int half = textRenderer.getWidth(words) / 2;
        Ui.fadeLine(context, mid - half - 20, mid + half + 20, y + 13, Ui.fade(0xA0E0283C, alpha));
        Ui.small(context, textRenderer, "Press any key to skip", mid, y + 20, Ui.fade(Ui.FAINT, alpha), true);
        m.pop();
    }
}
