package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;

/**
 * Scenes that leave things in the world (a guest in your house, a futon on the floor, a light on in the window
 * across the street) are tidied away while the world is still running, as the game closes. Left until the next
 * world starts, they'd be tidied against a world that has already stopped, and the new one would hang loading.
 */
public final class SceneCleanup {
    private SceneCleanup() {
    }

    public static void init() {
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            for (Runnable tidy : new Runnable[]{Overnight::clear, Visitors::clear, Keepsakes::clear, WindowFace::clear}) {
                try {
                    tidy.run();
                } catch (RuntimeException e) {
                    Kokuhaku.LOG.warn("Couldn't tidy a scene away as the game closed", e);
                }
            }
        });
    }
}
