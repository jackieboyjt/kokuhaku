package com.kokuhaku.client;

import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.Entity;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

/**
 * Sat at a school desk, you sit up and lean in on it, the way you do in a lesson you're meant to be listening to:
 * your eyes come up over the backs of the chairs in front and a little forward, so the class and whoever's at the
 * board are in sight, not just the backs of their heads. Eased in as you sit and out as you get up.
 */
public final class DeskPosture {
    /** How far up and how far forward, in blocks, at most. */
    private static final double RISE = 0.62, LEAN = 0.42;
    /** Seconds to get most of the way there. */
    private static final double EASE_SECONDS = 0.45;

    private static double amount;
    private static long lastFrame;
    private static float lastYaw;

    private DeskPosture() {
    }

    /** Where the camera goes from where the game puts your eyes, this frame. */
    public static Vec3d offset(MinecraftClient client) {
        long now = System.currentTimeMillis();
        double seconds = lastFrame == 0 ? 0 : Math.min(0.1, (now - lastFrame) / 1000.0);
        lastFrame = now;
        Entity seat = client.player == null ? null : client.player.getVehicle();
        boolean atDesk = seat instanceof ArmorStandEntity && client.world != null
                && client.world.getBlockState(BlockPos.ofFloored(seat.getX(), seat.getY() + 0.2, seat.getZ())).isOf(Blocks.PURPUR_STAIRS);
        double want = atDesk ? 1 : 0;
        amount += (want - amount) * (1 - Math.exp(-seconds / EASE_SECONDS * 2.3));
        if (Math.abs(want - amount) < 0.002) amount = want;
        if (seat != null) lastYaw = seat.getYaw();
        if (amount <= 0) return Vec3d.ZERO;
        // Eased the way a body moves: slow off the mark, slow to settle.
        double t = amount * amount * (3 - 2 * amount);
        float yaw = lastYaw * MathHelper.RADIANS_PER_DEGREE;
        return new Vec3d(-MathHelper.sin(yaw) * LEAN * t, RISE * t, MathHelper.cos(yaw) * LEAN * t);
    }
}
