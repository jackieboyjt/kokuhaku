package com.kokuhaku.client.ui;

/**
 * Where the mouse is on a menu, as -1 to 1 across and down, eased so it
 * follows lazily. A menu feeds it each frame; anything that wants depth
 * (the menu camera, layers drawn over the room) reads it. Not fed for a
 * moment, it drifts back to the middle.
 */
public final class Parallax {
    private static final Anim.Follow X = new Anim.Follow(0f, 2.2f), Y = new Anim.Follow(0f, 2.2f);
    private static float wantX, wantY;
    private static long fed = 0L;

    private Parallax() {
    }

    public static void feed(double mouseX, double mouseY, int width, int height) {
        if (width <= 0 || height <= 0) return;
        wantX = (float) Math.max(-1, Math.min(1, mouseX / width * 2 - 1));
        wantY = (float) Math.max(-1, Math.min(1, mouseY / height * 2 - 1));
        fed = Anim.now();
    }

    private static boolean live() {
        return Anim.now() - fed < 250;
    }

    public static float x() {
        return X.update(live() ? wantX : 0f);
    }

    public static float y() {
        return Y.update(live() ? wantY : 0f);
    }
}
