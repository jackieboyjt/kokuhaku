package com.kokuhaku.world.town;

import net.minecraft.block.BedBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.CarpetBlock;
import net.minecraft.block.LeavesBlock;
import net.minecraft.block.TallPlantBlock;
import net.minecraft.block.VineBlock;
import net.minecraft.block.enums.DoubleBlockHalf;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import java.util.ArrayDeque;
import java.util.BitSet;

/**
 * The last pass over the town, once everything's been built on top of everything else: whatever one pass left hanging
 * when a later one cut away what held it up comes down. Leaves and logs in the air, ivy on no wall, half a tall
 * flower, a bed or a rug over nothing.
 */
final class Tidy {
    /** The town, and the open ground round it the other passes reach to. */
    private static final int X0 = Town.MIN_X - 80, X1 = Town.MAX_X + 80, Z0 = Town.MIN_Z - 80, Z1 = Town.MAX_Z + 80, Y0 = 22, Y1 = 60;
    private static final int FLAGS = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;

    private Tidy() {
    }

    private static boolean tree(BlockState s) {
        return s.getBlock() instanceof LeavesBlock || s.isIn(BlockTags.LOGS);
    }

    /** Clears it all; how much of each, for the log. */
    static int[] sweep(ServerWorld world) {
        int sy = Y1 - Y0 + 1, sx = X1 - X0 + 1, sz = Z1 - Z0 + 1;
        BlockPos.Mutable m = new BlockPos.Mutable(), n = new BlockPos.Mutable();
        BitSet leafy = new BitSet(sx * sy * sz), held = new BitSet(sx * sy * sz);
        ArrayDeque<Integer> q = new ArrayDeque<>();
        int ivy = 0, bits = 0;
        java.util.List<Long> vines = new java.util.ArrayList<>();
        for (int x = 0; x < sx; x++) for (int z = 0; z < sz; z++) for (int y = 0; y < sy; y++) {
            BlockState s = world.getBlockState(m.set(X0 + x, Y0 + y, Z0 + z));
            if (s.isAir()) continue;
            Block b = s.getBlock();
            if (b == Blocks.VINE) {
                vines.add(m.asLong());
                continue;
            }
            if (b instanceof TallPlantBlock && s.contains(TallPlantBlock.HALF)) {
                boolean upper = s.get(TallPlantBlock.HALF) == DoubleBlockHalf.UPPER;
                if (!world.getBlockState(n.set(m, upper ? Direction.DOWN : Direction.UP)).isOf(b)) {
                    world.setBlockState(m, Blocks.AIR.getDefaultState(), FLAGS);
                    bits++;
                }
                continue;
            }
            if (b instanceof BedBlock) {
                BlockPos other = m.offset(s.get(BedBlock.PART) == net.minecraft.block.enums.BedPart.HEAD ? s.get(BedBlock.FACING).getOpposite() : s.get(BedBlock.FACING));
                if (world.getBlockState(n.set(m, Direction.DOWN)).isAir() && world.getBlockState(other.down()).isAir()) {
                    world.setBlockState(m, Blocks.AIR.getDefaultState(), FLAGS);
                    bits++;
                }
                continue;
            }
            if (b instanceof CarpetBlock && world.getBlockState(n.set(m, Direction.DOWN)).isAir()) {
                // A rug over nothing, unless it's fixed to something beside it (the rim of a hoop on its board).
                boolean fixed = false;
                for (Direction d : Direction.Type.HORIZONTAL) fixed |= !world.getBlockState(n.set(m, d)).isAir();
                if (!fixed) {
                    world.setBlockState(m, Blocks.AIR.getDefaultState(), FLAGS);
                    bits++;
                }
                continue;
            }
            if (!tree(s)) continue;
            int i = (x * sz + z) * sy + y;
            leafy.set(i);
            // Held up: on or against something that isn't a tree (the ground, a wall it leans on, a roof under its crown).
            boolean rests = y == 0 || x == 0 || z == 0 || x == sx - 1 || z == sz - 1;
            for (Direction d : Direction.values()) {
                if (rests) break;
                if (d == Direction.UP) continue;
                BlockState o = world.getBlockState(n.set(m, d));
                rests = !o.isAir() && !tree(o) && o.getFluidState().isEmpty() && !o.isOf(Blocks.VINE);
            }
            if (rests) {
                held.set(i);
                q.add(i);
            }
        }
        while (!q.isEmpty()) {
            int i = q.poll(), y = i % sy, z = (i / sy) % sz, x = i / sy / sz;
            int[][] near = {{x + 1, y, z}, {x - 1, y, z}, {x, y + 1, z}, {x, y - 1, z}, {x, y, z + 1}, {x, y, z - 1}};
            for (int[] c : near) {
                if (c[0] < 0 || c[1] < 0 || c[2] < 0 || c[0] >= sx || c[1] >= sy || c[2] >= sz) continue;
                int j = (c[0] * sz + c[2]) * sy + c[1];
                if (leafy.get(j) && !held.get(j)) {
                    held.set(j);
                    q.add(j);
                }
            }
        }
        int loose = 0, kept = 0;
        for (int i = leafy.nextSetBit(0); i >= 0; i = leafy.nextSetBit(i + 1)) {
            int y = i % sy, z = (i / sy) % sz, x = i / sy / sz;
            m.set(X0 + x, Y0 + y, Z0 + z);
            if (held.get(i)) {
                // The map's trees and the ones grown round the town lose leaves that sit too far from a log once the game
                // ticks them, which leaves single leaves hanging in the air for days: they stay as they were built.
                BlockState s = world.getBlockState(m);
                if (s.getBlock() instanceof LeavesBlock && !s.get(LeavesBlock.PERSISTENT)) {
                    world.setBlockState(m, s.with(LeavesBlock.PERSISTENT, true), FLAGS);
                    kept++;
                }
                continue;
            }
            world.setBlockState(m, Blocks.AIR.getDefaultState(), FLAGS);
            loose++;
        }
        // Then the ivy, from the top down, so a strand hanging from a bit that's gone comes away all the way.
        vines.sort(java.util.Comparator.comparingInt(l -> -BlockPos.unpackLongY(l)));
        for (long l : vines) {
            BlockState s = world.getBlockState(m.set(l));
            if (!s.isOf(Blocks.VINE)) continue;
            n.set(m, Direction.UP);
            boolean wall = s.get(VineBlock.UP) && world.getBlockState(n).isSideSolidFullSquare(world, n, Direction.DOWN);
            for (Direction d : Direction.Type.HORIZONTAL) {
                if (!s.get(VineBlock.getFacingProperty(d))) continue;
                n.set(m, d);
                wall |= world.getBlockState(n).isSideSolidFullSquare(world, n, d.getOpposite());
            }
            if (!wall && !world.getBlockState(n.set(m, Direction.UP)).isOf(Blocks.VINE)) {
                world.setBlockState(m, Blocks.AIR.getDefaultState(), FLAGS);
                ivy++;
            }
        }
        return new int[]{loose, ivy, bits, kept};
    }
}
