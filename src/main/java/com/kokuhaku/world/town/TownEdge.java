package com.kokuhaku.world.town;

import com.kokuhaku.world.terrain.ChinetsuTerrain;
import com.kokuhaku.world.terrain.TownMask;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.PlantBlock;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

import java.util.Map;

/**
 * Where one of the map's hills or walls stops in a sheer face a little way in from the town's edge, the open grass in
 * front of it is banked up into a slope, once, when a run's town is built. The land outside the town was shaped to
 * carry on from the top of these banks, so they meet it level. Where a bank's too steep for earth, its face is dry
 * stone, the same as the terraces outside.
 */
final class TownEdge {
    private TownEdge() {
    }

    static void bank(ServerWorld world) {
        long started = System.currentTimeMillis();
        TownMask mask = TownMask.current();
        Map<Long, short[][]> banks = mask.banks();
        BlockPos.Mutable at = new BlockPos.Mutable();
        int columns = 0, blocks = 0, highest = 0;
        for (Map.Entry<Long, short[][]> e : banks.entrySet()) {
            int cx = (int) (e.getKey() >> 32), cz = (int) (long) e.getKey();
            short[] was = e.getValue()[0], now = e.getValue()[1];
            for (int c = 0; c < 256; c++) {
                int from = was[c], to = now[c];
                if (to <= from) continue;
                int x = (cx << 4) + (c >> 4), z = (cz << 4) + (c & 15);
                // How far the bank drops away to the lowest side of it, once everything round it is banked too.
                int lowest = to;
                for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                    int next = mask.groundAt(x + d[0], z + d[1]);
                    if (next != Integer.MIN_VALUE) lowest = Math.min(lowest, next);
                }
                int drop = to - lowest;
                // Anything growing on the old ground that would stick up out of the new.
                for (int y = to + 1; y <= to + 2; y++) {
                    if (world.getBlockState(at.set(x, y, z)).getBlock() instanceof PlantBlock) world.setBlockState(at, Blocks.AIR.getDefaultState(), Block.NOTIFY_LISTENERS);
                }
                world.setBlockState(at.set(x, from, z), Blocks.DIRT.getDefaultState(), Block.NOTIFY_LISTENERS);
                for (int y = from + 1; y <= to; y++) {
                    BlockState s;
                    if (y == to) s = drop >= 2 && Math.floorMod(x * 13 + z * 7 + to, 10) < 3 ? Blocks.MOSS_BLOCK.getDefaultState() : Blocks.GRASS_BLOCK.getDefaultState();
                    else if (drop >= 2 && y > to - drop) s = ChinetsuTerrain.wallStone(x, y, z, y - (to - drop));
                    else s = Blocks.DIRT.getDefaultState();
                    world.setBlockState(at.set(x, y, z), s, Block.NOTIFY_LISTENERS);
                    blocks++;
                }
                columns++;
                highest = Math.max(highest, to - from);
            }
        }
        com.kokuhaku.Kokuhaku.LOG.info("Town's edge banked up: {} columns of open ground raised against the hills there, by up to {} blocks ({} blocks of earth and stone), in {} ms",
                columns, highest, blocks, System.currentTimeMillis() - started);
    }
}
