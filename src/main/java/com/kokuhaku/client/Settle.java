package com.kokuhaku.client;

import net.minecraft.client.MinecraftClient;
import net.minecraft.util.math.Vec3d;

/**
 * Sitting down and getting up again: the game puts you on a seat, and off it, in a single frame. Your
 * eyes don't. The jump is taken up and let go of over a moment, so you lower yourself onto the sofa and
 * get up off it rather than dropping through the floor and popping back out.
 */
public final class Settle {
    /** Only a jump this soon after sitting or standing counts, and only one this small. */
    private static final long AFTER_CHANGE_MS = 400;
    private static final double SMALLEST = 0.08, LARGEST = 2.5;
    /** Seconds for the gap to close to a third. */
    private static final double SETTLE_SECONDS = 0.22;

    private static boolean wasRiding;
    private static long changedAt, lastFrame;
    private static Vec3d lastEye, offset = Vec3d.ZERO;
    /** Developer testing only: where your eyes are while you're sat, in the log now and then. */
    private static final boolean DEV_LOG = System.getenv("KOKUHAKU_STAGE") != null;
    private static long lastLog;

    private Settle() {
    }

    /** Where the camera should be, from where the game says your eyes are this frame. */
    public static Vec3d offset(MinecraftClient client, Vec3d eye) {
        long now = System.currentTimeMillis();
        boolean riding = client.player != null && client.player.hasVehicle();
        if (riding != wasRiding) {
            wasRiding = riding;
            changedAt = now;
        }
        double seconds = lastFrame == 0 ? 0 : Math.min(0.1, (now - lastFrame) / 1000.0);
        lastFrame = now;
        if (lastEye != null && now - changedAt < AFTER_CHANGE_MS) {
            Vec3d jump = lastEye.subtract(eye);
            double size = jump.length();
            // Where you were looking from last frame is where you still are; the gap closes from there.
            if (size > SMALLEST && size < LARGEST) offset = offset.add(jump);
        }
        offset = offset.multiply(Math.exp(-seconds / SETTLE_SECONDS));
        if (offset.lengthSquared() < 1e-6) offset = Vec3d.ZERO;
        lastEye = eye;
        if (DEV_LOG && riding && now - lastLog > 3000) {
            lastLog = now;
            com.kokuhaku.Kokuhaku.LOG.info("Settle: eye {}, feet {}, riding {} at {}, offset {}", eye, client.player.getPos(), client.player.getVehicle().getClass().getSimpleName(), client.player.getVehicle().getPos(), offset);
        }
        return offset;
    }
}
