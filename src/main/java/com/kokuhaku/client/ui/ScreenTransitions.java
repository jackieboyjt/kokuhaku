package com.kokuhaku.client.ui;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * Going from one screen to the next through a colour, black by default: the
 * one you're on fades down, the next is put up behind the dark, and the dark
 * lifts off it. Drawn on top of whatever the screens draw, so no screen has to
 * know about it. {@link UiFx#open} is the usual way in.
 */
public final class ScreenTransitions {
    private enum Phase { NONE, OUT, IN }

    private static Phase phase = Phase.NONE;
    private static Screen from, to;
    private static long phaseStart, outMs, inMs;
    /** When the phase began waiting for its first frame (phaseStart still -1), so one that never gets drawn is let go too. */
    private static long waitingSince;
    private static int rgb;
    private static boolean switching = false, registered = false;
    /** Which screens already draw the overlay, so none draws it twice. Each init gives a screen fresh events. */
    private static final Map<Screen, Object> HOOKED = new WeakHashMap<>();

    private ScreenTransitions() {
    }

    /** Hooks into the screen and HUD drawing. Safe to call any number of times; the first call does it. */
    public static void register() {
        if (registered) return;
        registered = true;
        ScreenEvents.AFTER_INIT.register((client, screen, w, h) -> hook(screen));
        HudRenderCallback.EVENT.register((context, delta) -> {
            if (phase == Phase.IN && to == null) {
                MinecraftClient c = MinecraftClient.getInstance();
                overlay(context, c.getWindow().getScaledWidth(), c.getWindow().getScaledHeight(), null);
            }
        });
        // A transition left hanging (its screen replaced by something else before it finished) is let go.
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            long since = phaseStart >= 0 ? phaseStart : waitingSince;
            if (phase != Phase.NONE && Anim.now() - since > outMs + inMs + 2000) phase = Phase.NONE;
        });
    }

    private static void hook(Screen screen) {
        if (screen == null) return;
        Object events = ScreenEvents.afterRender(screen);
        if (HOOKED.get(screen) == events) return;
        HOOKED.put(screen, events);
        ScreenEvents.afterRender(screen).register((s, context, mouseX, mouseY, delta) -> overlay(context, s.width, s.height, s));
    }

    /** True while a transition's under way. */
    public static boolean busy() {
        return phase != Phase.NONE;
    }

    /** Fades to {@code argb}'s colour over {@code out} ms, switches to {@code next} (null for the game), fades back over {@code in}. */
    public static boolean start(Screen next, int color, long out, long in) {
        register();
        MinecraftClient client = MinecraftClient.getInstance();
        Screen current = client.currentScreen;
        // Already fading out of this screen: a second click doesn't start another.
        if (phase == Phase.OUT && current == from && Anim.now() - phaseStart < out + 1000) return false;
        rgb = color & 0xFFFFFF;
        outMs = Math.max(0, out);
        inMs = Math.max(0, in);
        to = next;
        if (current == null || outMs == 0) {
            from = null;
            phase = inMs > 0 ? Phase.IN : Phase.NONE;
            phaseStart = -1;
            waitingSince = Anim.now();
            client.setScreen(next);
            return true;
        }
        hook(current);
        from = current;
        phase = Phase.OUT;
        phaseStart = Anim.now();
        return true;
    }

    private static void overlay(DrawContext context, int width, int height, Screen screen) {
        long now = Anim.now();
        float dark;
        if (phase == Phase.OUT) {
            if (screen != from) return;
            float t = (now - phaseStart) / (float) Math.max(1, outMs);
            dark = Ease.inOutSine(t);
            if (t >= 1f && !switching) {
                switching = true;
                MinecraftClient client = MinecraftClient.getInstance();
                client.send(() -> {
                    switching = false;
                    if (client.currentScreen != from) {
                        phase = Phase.NONE;
                        return;
                    }
                    phase = Phase.IN;
                    phaseStart = -1;
                    waitingSince = Anim.now();
                    client.setScreen(to);
                });
            }
        } else if (phase == Phase.IN) {
            if (screen != to) return;
            // Timed from the first frame it's seen, so a slow first frame doesn't eat the fade.
            if (phaseStart < 0) phaseStart = now;
            float t = (now - phaseStart) / (float) Math.max(1, inMs);
            dark = 1f - Ease.outCubic(t);
            if (t >= 1f) phase = Phase.NONE;
        } else {
            return;
        }
        if (dark <= 0.003f) return;
        context.getMatrices().push();
        context.getMatrices().translate(0, 0, 500);
        context.fill(0, 0, width, height, (int) (Ease.clamp(dark) * 255) << 24 | rgb);
        context.getMatrices().pop();
    }
}
