package com.kokuhaku.screen;

import com.kokuhaku.KokuhakuClient;
import com.kokuhaku.client.Party;
import com.kokuhaku.client.Profile;
import com.mojang.blaze3d.systems.RenderSystem;
import com.kokuhaku.client.ui.AnimatedButton;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.text.Text;

/**
 * Someone's record, on a panel: wins in green, losses in red and the ratio in yellow on
 * tiles across the top, their badges in a grid underneath, and them standing on the right.
 */
public class ProfileScreen extends Screen implements Motion.Rises {
    private static final int GREEN = 0xFF55D66B, RED = 0xFFE0283C, YELLOW = 0xFFF4C430, TILE_W = 74, TILE_H = 32, BADGE_H = 25, PER_ROW = 2;
    private static final int WIDE = 520, FIGURE_SIZE = 50, FIGURE_ROOM = 84;

    private final Screen parent;
    private final Party.Member member;
    private final long opened = System.currentTimeMillis();

    public ProfileScreen(Screen parent, Party.Member member) {
        super(KokuhakuClient.menuText("Profile"));
        this.parent = parent;
        this.member = member;
    }

    private int left() {
        return Math.max(18, width / 2 - WIDE / 2);
    }

    private int right() {
        return Math.min(width - 18, width / 2 + WIDE / 2);
    }

    @Override
    protected void init() {
        Text back = KokuhakuClient.menuText("Back");
        int w = textRenderer.getWidth(back) + 16;
        AnimatedButton b = addDrawableChild(new AnimatedButton(width / 2 - w / 2, height - 24, w, 16, back, btn -> close()));
        if (Motion.firstLayout(this)) b.entrance(0, 260);
    }

    @Override
    public void close() {
        Motion.back(parent);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    /** One figure on a dark tile: the number large, what it counts small underneath. */
    private void stat(DrawContext context, int x, int y, String label, String value, int colour, float in) {
        context.fill(x, y, x + TILE_W, y + TILE_H, Ui.fade(0x50000000, in));
        context.fill(x, y, x + TILE_W, y + 1, Ui.fade(colour & 0xFFFFFF | 0x90000000, in));
        var m = context.getMatrices();
        m.push();
        m.translate(x + TILE_W / 2f, y + 4, 0);
        m.scale(2f, 2f, 1f);
        context.drawCenteredTextWithShadow(textRenderer, KokuhakuClient.menuText(value), 0, 0, Ui.fade(colour, in));
        m.pop();
        Ui.small(context, textRenderer, label.toUpperCase(java.util.Locale.ROOT), x + TILE_W / 2, y + TILE_H - 9, Ui.fade(Ui.MUTED, in), true);
    }

    private static String ratio(int wins, int losses) {
        return losses == 0 ? wins + ".00" : String.format(java.util.Locale.ROOT, "%.2f", wins / (double) losses);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        Ui.backdrop(context, this);
        float in = Ui.easeOut(Ui.progress(opened, 260));
        int left = left(), right = right(), top = 6, bottom = height - 30;
        Ui.panel(context, left - 10, top, right + 10, bottom, in);
        // Their name, larger, with a line that trails off under it.
        int y = top + 8;
        context.getMatrices().push();
        context.getMatrices().translate(left, y, 0);
        context.getMatrices().scale(1.5f, 1.5f, 1f);
        context.drawTextWithShadow(textRenderer, Text.literal(member.name()), 0, 0, Ui.fade(Ui.INK, in));
        context.getMatrices().pop();
        Text tag = KokuhakuClient.menuText(member.host() ? "Host" : member.spectator() ? "Watching" : "Profile");
        Ui.small(context, textRenderer, tag.getString(), right - (int) (textRenderer.getWidth(tag) * 0.75f), y + 3, Ui.fade(Ui.FAINT, in), false);
        Ui.trailLine(context, left, Math.min(right, left + 220), y + 15, Ui.fade(0xC0E0283C, in));
        y += 22;

        boolean figure = right - left >= 2 * 150 + FIGURE_ROOM;
        int room = right - left - (figure ? FIGURE_ROOM : 0);
        int gap = 8;
        stat(context, left, y, "Wins", Integer.toString(member.wins()), GREEN, in);
        stat(context, left + TILE_W + gap, y, "Losses", Integer.toString(member.losses()), RED, in);
        stat(context, left + (TILE_W + gap) * 2, y, "W/L", ratio(member.wins(), member.losses()), YELLOW, in);
        y += TILE_H + 8;

        Profile.Badge[] badges = Profile.Badge.values();
        int earnedCount = 0;
        for (Profile.Badge b : badges) if (b.in(member.badges())) earnedCount++;
        context.drawTextWithShadow(textRenderer, KokuhakuClient.menuText("Badges"), left, y, Ui.fade(0xFFD8D0D4, in));
        Ui.small(context, textRenderer, earnedCount + " of " + badges.length, left + textRenderer.getWidth(KokuhakuClient.menuText("Badges")) + 6, y + 2, Ui.fade(Ui.MUTED, in), false);
        y += 12;
        int cellW = (room - 4) / PER_ROW;
        for (int i = 0; i < badges.length; i++) {
            Profile.Badge b = badges[i];
            boolean earned = b.in(member.badges());
            int x = left + i % PER_ROW * (cellW + 4), cellTop = y + i / PER_ROW * (BADGE_H + 3);
            // Each one on a cell of its own, the earned ones warmer.
            float pop = Ui.easeOut(Ui.progress(opened + 60 + i * 35L, 260)) * in;
            context.fill(x, cellTop, x + cellW, cellTop + BADGE_H, Ui.fade(earned ? 0x2AE0283C : 0x30000000, pop));
            if (earned) context.fill(x, cellTop, x + 1, cellTop + BADGE_H, Ui.fade(Ui.ACCENT, pop));
            RenderSystem.enableBlend();
            if (earned) RenderSystem.setShaderColor(1f, 1f, 1f, pop);
            else RenderSystem.setShaderColor(0.3f, 0.3f, 0.3f, pop);
            Icons.draw(context, b.icon, x + 4, cellTop + (BADGE_H - 16) / 2, 1);
            RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
            int textW = cellW - 26;
            Text label = Text.literal(textRenderer.trimToWidth(b.label, textW));
            context.drawTextWithShadow(textRenderer, label, x + 24, cellTop + 4, Ui.fade(earned ? 0xFFF2D6DA : 0xFF5A5A62, pop));
            String how = textRenderer.trimToWidth(b.how, (int) (textW / 0.75f));
            Ui.small(context, textRenderer, how, x + 24, cellTop + 15, Ui.fade(earned ? 0xFF9A9AA2 : 0xFF4A4A52, pop), false);
        }
        // Them, stood there, turning to look at the mouse.
        PlayerEntity who = client.world == null ? null : client.world.getPlayerByUuid(member.id());
        if (who != null && figure) {
            int x = right - FIGURE_ROOM / 2, feet = bottom - 12;
            // Enough light to stand in: dark trousers would vanish against black.
            Ui.glow(context, x, feet - FIGURE_SIZE, FIGURE_ROOM / 2f, FIGURE_SIZE * 1.3f, Ui.fade(0x16FFFFFF, in));
            Ui.glow(context, x, feet, 26, 5, Ui.fade(0x70000000, in));
            // Everyone's invisible in the menu room, so only for this picture.
            boolean hidden = who.isInvisible();
            who.setInvisible(false);
            // Your own skin here, not the character you play.
            com.kokuhaku.client.StudentSkins.ownSkin = true;
            InventoryScreen.drawEntity(context, x, feet, FIGURE_SIZE, x - mouseX, feet - FIGURE_SIZE * 1.6f - mouseY, who);
            com.kokuhaku.client.StudentSkins.ownSkin = false;
            who.setInvisible(hidden);
        }
        super.render(context, mouseX, mouseY, delta);
    }
}
