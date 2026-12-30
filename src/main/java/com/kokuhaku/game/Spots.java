package com.kokuhaku.game;

import com.kokuhaku.world.town.Town;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

/**
 * Somewhere a person could really be standing. Whenever she's put down beside
 * you, or something's left on a floor, it has to be a spot with floor under it,
 * room overhead and nothing in between: never inside a wall, or the far side of one.
 */
final class Spots {
    /** The rings looked round, nearest first. */
    private static final int[][] RING = {
            {1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {-1, 1}, {1, -1}, {-1, -1},
            {2, 0}, {-2, 0}, {0, 2}, {0, -2}, {2, 1}, {-2, 1}, {2, -1}, {-2, -1}, {1, 2}, {-1, 2}, {1, -2}, {-1, -2}};

    private Spots() {
    }

    /**
     * Where she'd be if she were standing at want, beside or behind you: there, if it's clear and in plain sight of
     * you, or the nearest spot round you that is. Your own feet if there's nowhere at all.
     */
    static Vec3d near(ServerPlayerEntity p, Vec3d want) {
        if (clear(p, p.getPos(), want)) return want;
        double dx = want.x - p.getX(), dz = want.z - p.getZ();
        double reach = Math.max(1.0, Math.min(3.0, Math.sqrt(dx * dx + dz * dz)));
        float toward = (float) Math.toDegrees(Math.atan2(-dx, dz));
        for (double r : new double[]{reach, Math.max(1.0, reach * 0.7), 1.0}) {
            for (float turn : new float[]{0f, 35f, -35f, 70f, -70f, 110f, -110f, 145f, -145f, 180f}) {
                Vec3d spot = p.getPos().add(Vec3d.fromPolar(0f, toward + turn).multiply(r));
                if (clear(p, p.getPos(), spot)) return spot;
            }
        }
        return p.getPos();
    }

    /** A clear spot right next to a block you'd stand in, for her to be beside you. The block itself if there isn't one. */
    static Vec3d beside(ServerPlayerEntity p, BlockPos at) {
        Vec3d from = Vec3d.ofBottomCenter(at);
        for (int[] o : RING) {
            if (Math.abs(o[0]) + Math.abs(o[1]) > 2) break;
            Vec3d spot = Vec3d.ofBottomCenter(at.add(o[0], 0, o[1]));
            if (clear(p, from, spot)) return spot;
        }
        return from;
    }

    /**
     * Where a dead classmate's clue is left: on the floor of their own room, a step or two in from where you come in,
     * in an empty block. Never in a wall, a door, the bed or the room next door.
     */
    static BlockPos evidence(ServerWorld world, Town.Home home, BlockPos inside) {
        for (int[] o : RING) {
            BlockPos spot = inside.add(o[0], 0, o[1]);
            if (home.containsBlock(spot) && world.getBlockState(spot).isAir() && RunManager.standable(world, spot)) return spot;
        }
        if (world.getBlockState(inside).isAir()) return inside;
        BlockPos foot = home.bedFoot().up();
        return world.getBlockState(foot).isAir() ? foot : inside;
    }

    /** Standable, and nothing between there and from at waist height. */
    private static boolean clear(ServerPlayerEntity p, Vec3d from, Vec3d spot) {
        ServerWorld world = p.getServerWorld();
        if (!RunManager.standable(world, BlockPos.ofFloored(spot))) return false;
        var ray = new RaycastContext(from.add(0, 0.4, 0), spot.add(0, 0.4, 0), RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, p);
        return world.raycast(ray).getType() == HitResult.Type.MISS;
    }
}
