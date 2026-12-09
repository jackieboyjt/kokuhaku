package com.kokuhaku.screen;

import com.kokuhaku.KokuhakuClient;
import com.kokuhaku.game.Drink;
import com.kokuhaku.game.Schedule;
import com.kokuhaku.net.Net;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;

/** A vending machine: the drinks behind the glass, a lit price under each, and a button to press. */
public class VendingScreen extends Screen {
    private static final int PANEL_W = 290, PANEL_H = 176, CARD_W = 80, CARD_H = 84, CARD_GAP = 10;
    private final int yen;
    private final long opened = System.currentTimeMillis();
    private Drink pointedAt = null;

    public VendingScreen(int yen) {
        super(KokuhakuClient.menuText("Vending Machine"));
        this.yen = yen;
    }

    private int top() {
        return Math.max(4, height / 2 - PANEL_H / 2);
    }

    @Override
    protected void init() {
        Drink[] drinks = Drink.values();
        int across = drinks.length * CARD_W + (drinks.length - 1) * CARD_GAP;
        int x = width / 2 - across / 2, y = top() + 46;
        long now = System.currentTimeMillis();
        for (int i = 0; i < drinks.length; i++) {
            Drink d = drinks[i];
            Slot slot = new Slot(d, x + i * (CARD_W + CARD_GAP), y);
            slot.active = yen >= d.price;
            slot.appearAt(now + 60 + i * 50L);
            addDrawableChild(slot);
        }
        Text away = KokuhakuClient.menuText("Walk away");
        int w = textRenderer.getWidth(away) + 16;
        addDrawableChild(new MenuButton(width / 2 - w / 2, top() + PANEL_H - 24, w, 16, away, b -> close()).appearAt(now + 220));
    }

    private void buy(Drink d) {
        PacketByteBuf buf = PacketByteBufs.create();
        buf.writeVarInt(d.ordinal());
        ClientPlayNetworking.send(Net.BUY, buf);
        // The can dropping into the tray.
        client.getSoundManager().play(PositionedSoundInstance.master(SoundEvents.BLOCK_CHAIN_PLACE, 0.8f, 0.8f));
        close();
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    private static int picture(Drink d) {
        return switch (d) {
            case GREEN_TEA -> Goods.GREEN_TEA;
            case COFFEE -> Goods.COFFEE;
            case COLA -> Goods.COLA;
        };
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        Ui.backdrop(context, this);
        float in = Ui.easeOut(Ui.progress(opened, 260));
        int cx = width / 2, l = cx - PANEL_W / 2, r = cx + PANEL_W / 2, t = top();
        Ui.panel(context, l, t, r, t + PANEL_H, in);
        Ui.heading(context, textRenderer, title, cx, t + 8, 1.2f, in);
        Ui.small(context, textRenderer, "You have " + Schedule.yen(yen), cx, t + 30, Ui.fade(0xFFD8B860, in), true);
        // Behind the glass: a cold blue-white light over the drinks.
        int across = Drink.values().length * CARD_W + (Drink.values().length - 1) * CARD_GAP;
        int gl = cx - across / 2 - 6, gr = cx + across / 2 + 6, gt = t + 42, gb = t + 46 + CARD_H + 4;
        context.fillGradient(gl, gt, gr, gb, Ui.fade(0x30A8C8E8, in), Ui.fade(0x08A8C8E8, in));
        context.fill(gl, gt, gr, gt + 1, Ui.fade(0x50D0E8FF, in));
        pointedAt = null;
        for (var child : children()) if (child instanceof Slot s && s.isSelected()) pointedAt = s.drink;
        super.render(context, mouseX, mouseY, delta);
        String say = pointedAt == null ? "Pick a drink." : yen < pointedAt.price ? "You can't afford it." : pointedAt.description;
        Ui.small(context, textRenderer, say, cx, gb + 6, Ui.fade(pointedAt == null ? Ui.FAINT : yen < pointedAt.price ? Ui.ACCENT : Ui.SOFT, in), true);
    }

    /** One drink behind the glass: its can or bottle, its name, and a lit price button underneath. */
    private final class Slot extends MenuButton {
        private final Drink drink;

        Slot(Drink drink, int x, int y) {
            super(x, y, CARD_W, CARD_H, KokuhakuClient.menuText(drink.label), b -> buy(drink));
            this.drink = drink;
        }

        @Override
        protected void renderButton(DrawContext context, int mouseX, int mouseY, float delta) {
            step();
            float in = shown(), h = hovered();
            if (in <= 0.01f) return;
            int x = getX(), y = getY() + (int) ((1f - in) * 6), w = getWidth(), ht = getHeight();
            context.fillGradient(x, y, x + w, y + ht, Ui.fade(Ui.lerpColor(0xFF1A1418, 0xFF2A1820, h), in), Ui.fade(0xFF0C080A, in));
            int frame = Ui.fade(Ui.lerpColor(0x24FFFFFF, Ui.ACCENT, h), in);
            context.fill(x, y, x + w, y + 1, frame);
            context.fill(x, y + ht - 1, x + w, y + ht, frame);
            context.fill(x, y, x + 1, y + ht, frame);
            context.fill(x + w - 1, y, x + w, y + ht, frame);
            // The drink, lifting a touch when you point at it.
            int size = 32, px = x + w / 2 - size / 2, py = y + 8 - (int) (2 * h);
            Ui.glow(context, x + w / 2f, y + 8 + size - 2, 16, 4, Ui.fade(0x60000000, in));
            if (active) Goods.draw(context, picture(drink), px, py, size);
            else {
                com.mojang.blaze3d.systems.RenderSystem.setShaderColor(0.35f, 0.35f, 0.38f, 1f);
                Goods.draw(context, picture(drink), px, py, size);
                com.mojang.blaze3d.systems.RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
            }
            context.drawCenteredTextWithShadow(textRenderer, getMessage(), x + w / 2, y + 46, Ui.fade(active ? Ui.lerpColor(Ui.INK, 0xFFFFE8EC, h) : Ui.FAINT, in));
            // The price lamp: lit green if you can pay, dark if you can't, as the real ones are.
            Text price = Text.literal(Schedule.yen(drink.price));
            int lampW = textRenderer.getWidth(price) + 10, lx = x + w / 2 - lampW / 2, ly = y + 60;
            context.fill(lx, ly, lx + lampW, ly + 13, Ui.fade(0xFF060406, in));
            if (active) {
                float pulse = 0.75f + 0.25f * h;
                context.fill(lx + 1, ly + 1, lx + lampW - 1, ly + 12, Ui.fade(0xFF103018, in * pulse));
                context.drawCenteredTextWithShadow(textRenderer, price, x + w / 2, ly + 3, Ui.fade(Ui.lerpColor(0xFF60E890, 0xFFB0FFC8, h), in));
            } else {
                context.drawCenteredTextWithShadow(textRenderer, price, x + w / 2, ly + 3, Ui.fade(0xFF5A4448, in));
            }
        }
    }
}
