package com.kokuhaku.client.ui;

import net.minecraft.client.gui.screen.Screen;

/**
 * Short ways to the kit's effects.
 *
 * <pre>
 * UiFx.open(new SettingsScreen(this));            // through black, about a third of a second
 * UiFx.open(next, 0x2A0006);                      // through a dark red
 * UiFx.close();                                    // back to the game, fading
 * </pre>
 */
public final class UiFx {
    private UiFx() {
    }

    public static boolean open(Screen next) {
        return ScreenTransitions.start(next, 0x000000, Theme.FADE_OUT_MS, Theme.FADE_IN_MS);
    }

    public static boolean open(Screen next, int rgb) {
        return ScreenTransitions.start(next, rgb, Theme.FADE_OUT_MS, Theme.FADE_IN_MS);
    }

    public static boolean open(Screen next, int rgb, long outMs, long inMs) {
        return ScreenTransitions.start(next, rgb, outMs, inMs);
    }

    /** Closes the screen into the game, through black. */
    public static boolean close() {
        return open(null);
    }

    public static boolean busy() {
        return ScreenTransitions.busy();
    }
}
