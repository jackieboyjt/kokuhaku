package com.kokuhaku.client;

import com.kokuhaku.client.ui.Ease;
import com.kokuhaku.client.ui.Panel;
import com.kokuhaku.client.ui.Theme;
import com.kokuhaku.client.ui.UiSounds;
import com.kokuhaku.game.Phone;
import com.kokuhaku.screen.PhoneScreen;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.math.MathHelper;

/**
 * A message arrives while your phone's away: a card drops in from the top of the screen
 * with who it's from and the start of it, the way a phone shows it on the lock screen,
 * and slides away again. So you know she's written without getting it out.
 *
 * It comes down with a little give and a soft sound, a thin line along its foot runs
 * out as it waits, and a second message while it's up doesn't send it away and back:
 * the card nudges and the words change over.
 */
public final class PhoneBanner {
    private static final long SLIDE_MS = 340, OUT_MS = 260, SHOWN_MS = 4200, SWAP_MS = 220;
    private static final int WIDE = 200, HIGH = 30, RADIUS = 6;
    private static final int CARD = 0xF0202C33, TEXT = 0xFFE9EDEF, META = 0xFF8696A0, GREEN = 0xFF00A884, HER = 0xFFF0A0A8;

    private static String from = "", line = "", fromWas = "", lineWas = "";
    private static boolean fromHer, herWas;
    private static long since = -1, swapped = -1;

    private PhoneBanner() {
    }

    /** From the server: who, who in the group, what, whether it's from the dead, whether it's a photo. */
    public static void show(String chat, String sender, String body, boolean dead, boolean photo, int kind, boolean hers) {
        String who = dead ? "Unknown: " : sender.isEmpty() ? "" : sender + ": ";
        String what = photo ? "Photo" : kind == Phone.LOCATION ? "Location: " + body : kind == Phone.VOICE ? "Voice message" : dead && !ClientRun.ghost ? GhostGlyphs.scramble(body, body.hashCode(), PhoneScreen.DEAD_LOST) : GhostGlyphs.filter(body, body.hashCode());
        long now = System.currentTimeMillis();
        long t = since < 0 ? Long.MAX_VALUE : now - since;
        if (t < SLIDE_MS + SHOWN_MS) {
            // Already showing: the words change over and it waits again from here.
            fromWas = from;
            lineWas = line;
            herWas = fromHer;
            swapped = now;
            since = now - SLIDE_MS;
        } else {
            swapped = -1;
            since = now;
        }
        from = GhostGlyphs.filter(chat, chat.hashCode());
        fromHer = hers;
        line = who + what;
        Mannerisms.buzz("Class 2-A".equals(chat));
        // Only a chime with a card to go with it: with the phone open, the buzz is enough.
        MinecraftClient client = MinecraftClient.getInstance();
        if (ClientRun.active && !client.options.hudHidden && !(client.currentScreen instanceof PhoneScreen) && !com.kokuhaku.client.insane.CrashScreen.isOpen()) {
            UiSounds.play("kokuhaku:v2.ui_open", 0.22f, hers ? 0.85f : 1.15f);
        }
    }

    public static void render(DrawContext ctx, float tickDelta) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (since < 0 || !ClientRun.active || client.options.hudHidden || client.currentScreen instanceof PhoneScreen) return;
        long t = System.currentTimeMillis() - since;
        if (t > SLIDE_MS + SHOWN_MS + OUT_MS) {
            since = -1;
            return;
        }
        float in = Ease.outBack(MathHelper.clamp(t / (float) SLIDE_MS, 0, 1));
        float out = Ease.inCubic(MathHelper.clamp((t - SLIDE_MS - SHOWN_MS) / (float) OUT_MS, 0, 1));
        float alpha = MathHelper.clamp(t / (SLIDE_MS * 0.6f), 0, 1) * (1 - out);
        TextRenderer tr = client.textRenderer;
        int sw = ctx.getScaledWindowWidth();
        int wide = Math.min(WIDE, sw - 16);
        float y = -HIGH + (HIGH + 6) * in - (HIGH + 6) * out;
        // A second message nudges it down a touch and back.
        long sinceSwap = swapped < 0 ? Long.MAX_VALUE : System.currentTimeMillis() - swapped;
        float nudge = sinceSwap < SWAP_MS * 2 ? 2.5f * Ease.bump(sinceSwap / (SWAP_MS * 2f)) : 0f;
        // Over everything else on the screen, as a notification is.
        ctx.getMatrices().push();
        ctx.getMatrices().translate(sw / 2f - wide / 2f, y + nudge, 400);
        draw(ctx, tr, wide, alpha, t, sinceSwap);
        ctx.getMatrices().pop();
    }

    private static void draw(DrawContext ctx, TextRenderer tr, int wide, float alpha, long t, long sinceSwap) {
        if (alpha <= 0.01f) return;
        Panel.shadow(ctx, 0, 0, wide, HIGH, RADIUS, alpha);
        Panel.rounded(ctx, 0, 0, wide, HIGH, RADIUS, Theme.alpha(CARD, alpha));
        // A sheen on the top edge, as glass has.
        ctx.fill(RADIUS, 0, wide - RADIUS, 1, Theme.alpha(0x22FFFFFF, alpha));
        if (fromHer) com.kokuhaku.screen.Ui.fadeLine(ctx, RADIUS, wide - RADIUS, 0, Theme.alpha(0xB0E0283C, alpha));
        // The app's mark: a green circle with a speech bubble's tail.
        int cx = 13, cy = HIGH / 2;
        int mark = Theme.alpha(GREEN, alpha);
        for (int i = -6; i < 6; i++) {
            int half = (int) Math.round(Math.sqrt(36 - (i + 0.5) * (i + 0.5)));
            ctx.fill(cx - half, cy + i, cx + half, cy + i + 1, mark);
        }
        ctx.fill(cx - 6, cy + 4, cx - 3, cy + 7, mark);
        String key = KeyBindings.PHONE.getBoundKeyLocalizedText().getString();
        String hint = "Phone (" + key + ")";
        ctx.drawText(tr, hint, wide - 6 - tr.getWidth(hint), 5, Theme.alpha(META, alpha), false);
        // The new words come up as the old ones go.
        float swap = sinceSwap < SWAP_MS ? Ease.outCubic(sinceSwap / (float) SWAP_MS) : 1f;
        int room = wide - 40 - tr.getWidth(hint);
        if (swap < 1f) {
            words(ctx, tr, fromWas, lineWas, herWas, wide, room, Math.round(-4 * swap), alpha * (1f - swap));
        }
        words(ctx, tr, from, line, fromHer, wide, room, Math.round(4 * (1f - swap)), alpha * swap);
        // How long it has left, running out along its foot.
        float left = 1f - MathHelper.clamp((t - SLIDE_MS) / (float) SHOWN_MS, 0, 1);
        int bar = Math.round((wide - 2 * RADIUS) * left);
        if (bar > 0) ctx.fill(RADIUS, HIGH - 1, RADIUS + bar, HIGH, Theme.alpha(fromHer ? 0x70E0283C : 0x5000A884, alpha));
    }

    private static void words(DrawContext ctx, TextRenderer tr, String who, String what, boolean hers, int wide, int room, int dy, float alpha) {
        if (alpha <= 0.02f) return;
        ctx.drawText(tr, tr.trimToWidth(who, Math.max(10, room)), 25, 5 + dy, Theme.alpha(hers ? HER : TEXT, alpha), false);
        String shownLine = tr.getWidth(what) > wide - 32 ? tr.trimToWidth(what, wide - 32 - tr.getWidth("…")) + "…" : what;
        ctx.drawText(tr, shownLine, 25, 17 + dy, Theme.alpha(META, alpha), false);
    }
}
