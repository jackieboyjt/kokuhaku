package com.kokuhaku.screen;

import com.kokuhaku.KokuhakuClient;
import com.kokuhaku.net.Net;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;

/**
 * PE on the court: five three-pointers. The marker swings across the bar; jump
 * when it's in the red and the ball goes in, anywhere else and it doesn't.
 */
public class HoopScreen extends Screen {
    public static final int SHOTS = 5;
    private static final float[] SWING = {2.0f, 2.6f, 3.3f, 4.1f}, ZONE = {0.2f, 0.16f, 0.12f, 0.09f};
    private static final long FLIGHT_MS = 900, RESULT_MS = 700, OPEN_MS = 320, CLOSE_MS = 260;
    private static final int BAR = 180, BALL = 7;

    private final float swing, zone;
    private final long opened = System.currentTimeMillis();
    private int shot = 0, score = 0;
    private long thrownAt = 0;
    private boolean made = false, sent = false;
    /** Every shot so far, in or not, for the row of marks along the top. */
    private final boolean[] results = new boolean[SHOTS];
    /** When the last shot landed: the score's already sent, and the screen fades out before it goes. */
    private long closingAt = 0;

    public HoopScreen(int level) {
        super(KokuhakuClient.menuText("PE"));
        this.swing = SWING[level];
        this.zone = ZONE[level];
    }

    @Override
    protected void init() {
        client.options.hudHidden = true;
    }

    @Override
    public void removed() {
        client.options.hudHidden = false;
    }

    /** Where the marker is on the bar, from -1 to 1. */
    private float marker() {
        return (float) Math.sin((System.currentTimeMillis() - opened) / 1000f * swing);
    }

    private void shoot() {
        if (thrownAt != 0 || sent) return;
        made = Math.abs(marker()) <= zone;
        thrownAt = System.currentTimeMillis();
        client.getSoundManager().play(PositionedSoundInstance.master(SoundEvents.ENTITY_SNOWBALL_THROW, 0.7f));
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (client.options.jumpKey.matchesKey(keyCode, scanCode)) shoot();
        return true;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        shoot();
        return true;
    }

    @Override
    public void tick() {
        if (closingAt != 0 && System.currentTimeMillis() - closingAt > CLOSE_MS) {
            close();
            return;
        }
        if (thrownAt == 0 || sent) return;
        long since = System.currentTimeMillis() - thrownAt;
        if (since < FLIGHT_MS + RESULT_MS) return;
        if (made) score++;
        results[shot] = made;
        shot++;
        thrownAt = 0;
        client.getSoundManager().play(PositionedSoundInstance.master(made ? SoundEvents.ENTITY_EXPERIENCE_ORB_PICKUP : SoundEvents.BLOCK_ANVIL_LAND, 0.6f, 0.4f));
        if (shot >= SHOTS) {
            sent = true;
            PacketByteBuf buf = PacketByteBufs.create();
            buf.writeVarInt(score);
            buf.writeVarInt(SHOTS);
            ClientPlayNetworking.send(Net.PE_DONE, buf);
            closingAt = System.currentTimeMillis();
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

    /** A basketball: shaded orange, its seams, and a little light on the top. */
    private void ball(DrawContext context, int x, int y, int radius, float alpha) {
        for (int dy = -radius; dy <= radius; dy++) {
            int across = (int) Math.sqrt(radius * radius - dy * dy);
            float shade = (dy + radius) / (2f * radius);
            context.fill(x - across, y + dy, x + across, y + dy + 1, Ui.fade(Ui.lerpColor(0xFFE8803A, 0xFF8A3A10, shade), alpha));
        }
        int seam = Ui.fade(0xFF2A1206, alpha);
        context.fill(x - radius, y, x + radius, y + 1, seam);
        context.fill(x, y - radius, x + 1, y + radius, seam);
        if (radius >= 4) context.fill(x - radius / 2, y - radius + 2, x - radius / 2 + 2, y - radius + 3, Ui.fade(0x90FFE0C0, alpha));
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        long now = System.currentTimeMillis();
        float in = Ui.easeOut(Ui.progress(opened, OPEN_MS));
        float alpha = closingAt != 0 ? in * (1f - Ui.easeOut(Ui.progress(closingAt, CLOSE_MS))) : in;
        int mid = width / 2;
        var m = context.getMatrices();

        // Along the top: what this is, and a mark for each shot, red for the ones that went in.
        m.push();
        m.translate(0, -(1f - in) * 10f, 0);
        int panelW = 150, top = 8;
        Ui.panel(context, mid - panelW / 2, top, mid + panelW / 2, top + 34, alpha);
        context.drawCenteredTextWithShadow(textRenderer, KokuhakuClient.menuText("PE  ·  Three-pointers"), mid, top + 6, Ui.fade(Ui.INK, alpha));
        int pipsY = top + 24, step = 12, first = mid - (SHOTS - 1) * step / 2 - 14;
        for (int i = 0; i < SHOTS; i++) {
            boolean current = i == shot && closingAt == 0;
            int colour = i < shot ? (results[i] ? Ui.ACCENT : Ui.FAINT) : current ? Ui.INK : 0x40FFFFFF;
            Ui.diamond(context, first + i * step, pipsY, Ui.fade(colour, alpha));
        }
        Ui.small(context, textRenderer, score + " in", first + (SHOTS - 1) * step + 10, pipsY - 3, Ui.fade(score > 0 ? 0xFFF2D6DA : Ui.MUTED, alpha), false);
        m.pop();

        // Along the bottom: the bar, the red you're aiming for and the marker swinging across it.
        int barY = height - 22;
        m.push();
        m.translate(0, (1f - in) * 12f, 0);
        Ui.panel(context, mid - BAR / 2 - 14, barY - 20, mid + BAR / 2 + 14, barY + 14, alpha);
        String key = client.options.jumpKey.getBoundKeyLocalizedText().getString();
        Ui.small(context, textRenderer, "Press " + key + " when the marker's in the red", mid, barY - 12, Ui.fade(Ui.SOFT, alpha), true);
        context.fill(mid - BAR / 2 - 1, barY - 1, mid + BAR / 2 + 1, barY + 7, Ui.fade(0xC0000000, alpha));
        context.fillGradient(mid - BAR / 2, barY, mid + BAR / 2, barY + 6, Ui.fade(0xFF3A3238, alpha), Ui.fade(0xFF221C20, alpha));
        int red = Math.max(2, (int) (BAR / 2f * zone));
        context.fillGradient(mid - red, barY, mid + red, barY + 6, Ui.fade(0xFFF04458, alpha), Ui.fade(0xFF9A1424, alpha));
        context.fill(mid - red, barY, mid + red, barY + 1, Ui.fade(0x60FFFFFF, alpha));
        float swingAt = marker();
        int at = mid + (int) (swingAt * BAR / 2f);
        if (thrownAt == 0 && closingAt == 0) Ui.glow(context, at, barY + 3, 9, 7, Ui.fade(Math.abs(swingAt) <= zone ? 0x60F04458 : 0x30FFFFFF, alpha));
        context.fill(at - 1, barY - 3, at + 1, barY + 9, Ui.fade(0xFFFFFFFF, alpha));
        m.pop();

        if (closingAt != 0) return;
        int start = barY - 36;
        if (thrownAt == 0) {
            ball(context, mid, start, BALL, in);
            return;
        }
        long since = now - thrownAt;
        float t = Math.min(1f, since / (float) FLIGHT_MS);
        // Up in an arc, towards the rim in the middle of your view, getting smaller. A miss drifts wide and drops.
        int wide = made ? 0 : (int) (t * t * 34);
        int x = mid + wide, y = (int) (start + (height / 2f - start) * t - Math.sin(t * Math.PI) * height * 0.24f);
        if (since < FLIGHT_MS) {
            ball(context, x, y, Math.max(2, (int) (BALL * (1f - t * 0.7f))), 1f);
            return;
        }
        // The result settles in, a little larger than everything else.
        float said = Ui.easeOut(Ui.progress(thrownAt + FLIGHT_MS, 220));
        Text result = KokuhakuClient.menuText(made ? "Three!" : "Off the rim.");
        float ry = height / 2f + 8 + (1f - said) * 6f;
        m.push();
        m.translate(mid, ry, 0);
        m.scale(1.5f, 1.5f, 1f);
        context.drawCenteredTextWithShadow(textRenderer, result, 0, 0, Ui.fade(made ? 0xFFF2D6DA : Ui.ACCENT, said));
        m.pop();
        int half = (int) (textRenderer.getWidth(result) * 0.75f);
        Ui.fadeLine(context, mid - half - 16, mid + half + 16, ry + 16, Ui.fade(made ? 0xC0E0283C : 0x80E0283C, said));
    }
}
