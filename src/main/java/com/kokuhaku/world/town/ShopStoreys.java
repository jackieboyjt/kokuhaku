package com.kokuhaku.world.town;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import net.minecraft.block.BedBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.DoorBlock;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

/**
 * The three shops in a row on the main road's west side, across from the school, the bus waiting in front of them:
 * the map built them two storeys high, low beside the width of the street now. Each goes up another floor. Its roof
 * (the kawara, the ridge, whatever stands up there) lifts a storey; in the gap its walls go up again as the floor
 * below has them, windows, band and all, with what's fixed to the front (sills, shutters, drainpipes) carried up too;
 * and inside, a new room, empty, over the ceiling that was already there. Nothing below the old ceiling changes, so
 * the shop floors, the rooms upstairs, and everyone's ways round them are as they were.
 * <p>
 * Runs after the houses are dressed, so the new floor is the same as the one under it, roof and all. Leaves a shop
 * alone if anyone has a way to walk up there, or anything's in the way above it.
 */
final class ShopStoreys {
    /** The old ceiling, how much higher everything from it up goes, and the highest anything up there reaches. */
    private static final int CEILING = 32, RISE = 5, HIGHEST = 52;
    /** The walls of each shop: x from, x to, z from, z to. */
    private static final int[][] SHOPS = {{-667, -658, -140, -126}, {-668, -658, -125, -110}, {-667, -658, -106, -92}};
    /** How far past the walls the eaves and what's fixed to the walls reach. */
    private static final int MARGIN = 1;
    private static final int FLAGS = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    private final ServerWorld world;
    private final BlockPos.Mutable cursor = new BlockPos.Mutable();

    private ShopStoreys(ServerWorld world) {
        this.world = world;
    }

    static void raise(ServerWorld world, Graph graph) {
        long started = System.currentTimeMillis();
        ShopStoreys s = new ShopStoreys(world);
        List<int[]> up = new ArrayList<>();
        StringBuilder skipped = new StringBuilder();
        for (int[] shop : SHOPS) {
            String why = s.blocked(shop, graph);
            if (why == null) up.add(shop);
            else skipped.append(skipped.isEmpty() ? "" : "; ").append(shop[0]).append(',').append(shop[2]).append(": ").append(why);
        }
        // What goes up, worked out before anything moves: each shop over its walls, and its eaves running out past them.
        Set<Long> columns = new LinkedHashSet<>();
        for (int[] shop : up) {
            for (int x = shop[0] - MARGIN; x <= shop[1] + MARGIN; x++) {
                for (int z = shop[2] - MARGIN; z <= shop[3] + MARGIN; z++) {
                    if (in(shop, x, z) || !inWalls(x, z) && s.eaves(x, z)) columns.add(BlockPos.asLong(x, 0, z));
                }
            }
        }
        int moved = 0, walls = 0;
        for (long c : columns) moved += s.lift(BlockPos.unpackLongX(c), BlockPos.unpackLongZ(c));
        for (int[] shop : up) walls += s.storey(shop);
        com.kokuhaku.Kokuhaku.LOG.info("Main street shops: {} of {} raised a storey ({} blocks of roof lifted, {} of wall, window and floor built in under it){}, in {} ms",
                up.size(), SHOPS.length, moved, walls, skipped.isEmpty() ? "" : "; left as they were: " + skipped, System.currentTimeMillis() - started);
    }

    /** Why a shop can't go up, or null if it can. */
    private String blocked(int[] shop, Graph graph) {
        for (int i = 0; i < graph.size(); i++) {
            BlockPos p = graph.pos(i);
            if (p.getY() >= CEILING && p.getX() >= shop[0] - MARGIN && p.getX() <= shop[1] + MARGIN && p.getZ() >= shop[2] - MARGIN && p.getZ() <= shop[3] + MARGIN) {
                return "a way up there at " + p.toShortString();
            }
        }
        for (int x = shop[0] - MARGIN; x <= shop[1] + MARGIN; x++) {
            for (int z = shop[2] - MARGIN; z <= shop[3] + MARGIN; z++) {
                if (x > shop[0] && x < shop[1] && z > shop[2] && z < shop[3] && state(x, CEILING, z).isAir()) return "no ceiling at " + x + "," + z;
                for (int y = HIGHEST - RISE + 1; y <= HIGHEST; y++) if (!state(x, y, z).isAir()) return "something high over it at " + x + "," + y + "," + z;
            }
        }
        return null;
    }

    /** Everything in one column from the ceiling up, a storey higher. */
    private int lift(int x, int z) {
        int n = 0;
        for (int y = HIGHEST - RISE; y >= CEILING; y--) {
            BlockState s = state(x, y, z);
            if (s.isAir()) continue;
            BlockPos from = new BlockPos(x, y, z), to = from.up(RISE);
            BlockEntity be = world.getBlockEntity(from);
            NbtCompound nbt = be == null ? null : be.createNbt();
            // Out of the way first, so whatever it held goes up in it and doesn't spill.
            if (be != null) world.removeBlockEntity(from);
            world.setBlockState(to, s, FLAGS);
            if (nbt != null) {
                BlockEntity there = world.getBlockEntity(to);
                if (there != null) there.readNbt(nbt);
            }
            world.setBlockState(from, Blocks.AIR.getDefaultState(), FLAGS);
            n++;
        }
        return n;
    }

    /**
     * The new floor between the old ceiling and the lifted roof: the walls as the floor below has them, the ceiling
     * that was there kept as the new room's floor, and outside, what's fixed to the walls carried up with them.
     */
    private int storey(int[] shop) {
        int n = 0;
        for (int x = shop[0] - MARGIN; x <= shop[1] + MARGIN; x++) {
            for (int z = shop[2] - MARGIN; z <= shop[3] + MARGIN; z++) {
                boolean inside = x > shop[0] && x < shop[1] && z > shop[2] && z < shop[3];
                if (inside) {
                    // The old ceiling stays where it was, lights and all, for the room under it; the new room has the
                    // same one over it, gone up with the roof.
                    world.setBlockState(new BlockPos(x, CEILING, z), state(x, CEILING + RISE, z), FLAGS);
                    n++;
                    continue;
                }
                boolean wall = in(shop, x, z);
                if (!wall && inWalls(x, z)) continue;
                for (int y = CEILING; y < CEILING + RISE; y++) {
                    if (!state(x, y, z).isAir()) continue;
                    BlockState below = state(x, y - RISE, z);
                    if (wall) {
                        world.setBlockState(new BlockPos(x, y, z), fixed(below) ? below : wallAt(shop, x, y - RISE, z), FLAGS);
                        n++;
                    } else if (!below.isAir() && fixed(below) && !below.isOpaqueFullCube(world, cursor.set(x, y - RISE, z))) {
                        // A sill, a shutter, a drainpipe, a light on the wall: carried up with it.
                        world.setBlockState(new BlockPos(x, y, z), below, FLAGS);
                        n++;
                    }
                }
            }
        }
        return n;
    }

    /** What the wall's made of at this height, from the nearest stretch of it with no door or chest in it. */
    private BlockState wallAt(int[] shop, int x, int y, int z) {
        for (int d = 1; d < 16; d++) {
            for (int[] o : SIDES) {
                int nx = x + o[0] * d, nz = z + o[1] * d;
                if (!in(shop, nx, nz) || nx > shop[0] && nx < shop[1] && nz > shop[2] && nz < shop[3]) continue;
                BlockState s = state(nx, y, nz);
                if (fixed(s) && s.isOpaqueFullCube(world, cursor)) return s;
            }
        }
        return state(shop[0], y, shop[2]);
    }

    /** Something that can be copied as it is: no door, bed or anything with things in it. */
    private static boolean fixed(BlockState s) {
        return !(s.getBlock() instanceof DoorBlock) && !(s.getBlock() instanceof BedBlock) && !s.hasBlockEntity();
    }

    private static boolean in(int[] shop, int x, int z) {
        return x >= shop[0] && x <= shop[1] && z >= shop[2] && z <= shop[3];
    }

    private static boolean inWalls(int x, int z) {
        for (int[] s : SHOPS) if (in(s, x, z)) return true;
        return false;
    }

    /** Roofing that runs out past the walls: anything beside a shop's walls, from the ceiling up, with the shop's roof beside it. */
    private boolean eaves(int x, int z) {
        for (int y = CEILING; y <= HIGHEST - RISE; y++) {
            if (state(x, y, z).isAir()) continue;
            for (int[] o : SIDES) if (inWalls(x + o[0], z + o[1]) && !state(x + o[0], y, z + o[1]).isAir()) return true;
        }
        return false;
    }

    private BlockState state(int x, int y, int z) {
        return world.getBlockState(cursor.set(x, y, z));
    }
}
