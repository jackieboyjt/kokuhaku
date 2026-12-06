package com.kokuhaku.game;

import com.kokuhaku.net.Net;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.network.ServerPlayerEntity;

/** Developer testing only: stands you at a list of spots in turn, x y z yaw pitch, and photographs each. */
final class DevViews {
    static final int EACH = 80, SETTLE = 65;

    private DevViews() {
    }

    /** Returns the tick the tour ends on, counted from start. */
    static int tour(ServerPlayerEntity p, int start, double[][] views) {
        // Held up in the air where a view's taken from above.
        p.getAbilities().allowFlying = true;
        p.getAbilities().flying = true;
        p.sendAbilitiesUpdate();
        for (int i = 0; i < views.length; i++) {
            double[] v = views[i];
            int at = start + i * EACH;
            // Again and again until the picture, so nothing falls or wanders out of place.
            for (int t = 0; t < SETTLE; t += 5) RunManager.later(at + t, () -> p.teleport(p.getServerWorld(), v[0], v[1], v[2], (float) v[3], (float) v[4]));
            RunManager.later(at + SETTLE, () -> shot(p));
        }
        return start + views.length * EACH;
    }

    static void shot(ServerPlayerEntity p) {
        ServerPlayNetworking.send(p, Net.SHOT, PacketByteBufs.empty());
    }
}
