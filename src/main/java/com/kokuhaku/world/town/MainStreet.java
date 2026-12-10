package com.kokuhaku.world.town;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.FenceGateBlock;
import net.minecraft.block.LeavesBlock;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;

/**
 * The main road through the old town, made a street people walk along and not just past. The map gave it eleven
 * blocks of road between two pavements four blocks across, the cars keeping to the middle of it, and on the west a
 * dry-stone wall holding the hillside back right at the pavement's edge.
 * <p>
 * Now the cars keep to two narrower lanes (Traffic's lanes moved in to match), and each kerb comes in a block
 * behind them: the old kerb is paved over, and the railing and the street lamps that stood at the pavement's edge
 * move out to the new one. Where the hill comes down to the road, it's cut back two blocks behind a new retaining
 * wall in the same stone, the hedge along its top replanted on the new wall, so the pavement under it is as wide again.
 * <p>
 * Left as they were: the bus bay, where the bus waits at the kerb by the shops, and on the far side of it the road's
 * east kerb, so the cars going south still have room to pass the bus; the junctions; and anything the map had standing
 * on the kerb. At a zebra crossing the kerb was flush already, and stays flush a block further in.
 * <p>
 * Runs before the street furniture, so the poles, guardrails, trees and signs all go up along the new kerbs.
 */
final class MainStreet {
    private static final int SURFACE = 21, STREET = 22;
    /** The pavement's edge, the old kerb, and the edge of the road, on each side. */
    private static final int WEST_EDGE = -654, WEST_KERB = -653, WEST_ROAD = -652, EAST_EDGE = -642, EAST_KERB = -643, EAST_ROAD = -644;
    /** The length of the street, north to south. */
    private static final int NORTH = -240, SOUTH = 106;
    /** Where the bus waits in the west lane, and where the southbound lanes keep out at the old kerb to get past it. */
    private static final int BAY_NORTH = -143, BAY_SOUTH = -122, PASS_NORTH = -150, PASS_SOUTH = -104;
    /** The hill on the west: its wall's line, and where along the street it stands at the pavement. */
    private static final int HILL_WALL = -659, HILL_NORTH = -30, HILL_SOUTH = 99, CUT = 2;
    private static final int FLAGS = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;

    private final ServerWorld world;
    private final BlockPos.Mutable cursor = new BlockPos.Mutable();
    private int kerbs, railings, lamps, crossings, cut, left;

    private MainStreet(ServerWorld world) {
        this.world = world;
    }

    static void reshape(ServerWorld world) {
        long started = System.currentTimeMillis();
        MainStreet m = new MainStreet(world);
        for (int z = NORTH; z <= SOUTH; z++) {
            if (z < BAY_NORTH || z > BAY_SOUTH) m.kerb(z, WEST_EDGE, WEST_KERB, WEST_ROAD);
            if (z < PASS_NORTH || z > PASS_SOUTH) m.kerb(z, EAST_EDGE, EAST_KERB, EAST_ROAD);
        }
        m.join();
        m.hill();
        com.kokuhaku.Kokuhaku.LOG.info("Main street: kerbs brought in a block on {} rows ({} of them at crossings), {} blocks of railing and {} street lamps moved to the new kerbs, "
                        + "{} rows left as they were; the hillside cut back {} behind a new wall along {} metres, in {} ms",
                m.kerbs, m.crossings, m.railings, m.lamps, m.left, CUT, m.cut, System.currentTimeMillis() - started);
    }

    // ---------------------------------------------------------------- the kerbs

    /**
     * One row of one side: the edge of the pavement with its railing, the kerb, and the edge of the road. The kerb
     * becomes pavement, the road's edge becomes the kerb (a ramp, or flush at a crossing as the old one was), and
     * the painted line along it goes; what stood at the pavement's edge moves out onto the old kerb.
     */
    private void kerb(int z, int edge, int kerb, int road) {
        BlockState paving = state(edge, SURFACE, z), oldKerb = state(kerb, SURFACE, z), roadway = state(road, SURFACE, z);
        boolean flush = oldKerb.isOf(Blocks.COBBLESTONE) || oldKerb.isOf(Blocks.QUARTZ_BLOCK);
        if (!paving(paving) || !roadway.isOf(Blocks.COBBLESTONE) || !(flush || oldKerb.isOf(Blocks.COBBLESTONE_STAIRS))) {
            left++;
            return;
        }
        // Anything standing on the kerb or the road's edge (a sign, a drainpipe, the bus's things) keeps it as it is.
        if (!state(kerb, STREET, z).isAir() || !lineOrAir(state(road, STREET, z))) {
            left++;
            return;
        }
        // At a crossing the stripes stay where they are: the white on the old kerb goes, and the new kerb's flush road.
        boolean crossing = oldKerb.isOf(Blocks.QUARTZ_BLOCK);
        set(kerb, SURFACE, z, paving.isOf(Blocks.CHISELED_STONE_BRICKS) || paving.isOf(Blocks.QUARTZ_BLOCK) ? Blocks.BRICKS.getDefaultState() : paving);
        set(road, SURFACE, z, crossing ? Blocks.COBBLESTONE.getDefaultState() : oldKerb);
        set(road, STREET, z, Blocks.AIR.getDefaultState());
        // The railing, or a street lamp, out to the new edge of the pavement.
        BlockState foot = state(edge, STREET, z);
        boolean lamp = foot.getBlock() instanceof FenceGateBlock && state(edge, STREET + 1, z).isOf(Blocks.BARRIER);
        if (foot.isOf(Blocks.IRON_BARS) || lamp) {
            int top = lamp ? STREET + 4 : STREET;
            for (int y = STREET; y <= top; y++) {
                BlockState s = state(edge, y, z);
                if (s.isOf(Blocks.JACK_O_LANTERN) || s.isOf(Blocks.BARRIER) || s.getBlock() instanceof FenceGateBlock || s.isOf(Blocks.IRON_BARS)) {
                    set(kerb, y, z, s);
                    set(edge, y, z, Blocks.AIR.getDefaultState());
                }
            }
            // Ivy grown up the lamp, on the pavement either side of it, would be left hanging on nothing.
            if (lamp) for (int x = Math.min(edge, road); x <= Math.max(edge, road); x++) for (int y = STREET; y <= STREET + 6; y++) if (state(x, y, z).isOf(Blocks.VINE)) set(x, y, z, Blocks.AIR.getDefaultState());
            if (lamp) lamps++;
            else railings++;
        }
        kerbs++;
        if (crossing || flush) crossings++;
    }

    /** Railings joined up again to whatever's beside them now, the ends of the runs above all. */
    private void join() {
        for (int z = NORTH - 1; z <= SOUTH + 1; z++) {
            for (int x : new int[]{WEST_EDGE, WEST_KERB, EAST_KERB, EAST_EDGE}) {
                BlockPos p = new BlockPos(x, STREET, z);
                BlockState s = world.getBlockState(p);
                if (s.isAir()) continue;
                BlockState joined = Block.postProcessState(s, world, p);
                if (joined != s) world.setBlockState(p, joined, FLAGS);
            }
        }
    }

    private static boolean paving(BlockState s) {
        return s.isOf(Blocks.BRICKS) || s.isOf(Blocks.CHISELED_STONE_BRICKS) || s.isOf(Blocks.QUARTZ_BLOCK);
    }

    private static boolean lineOrAir(BlockState s) {
        return s.isAir() || s.isOf(Blocks.RAIL) || s.isOf(Blocks.POWERED_RAIL);
    }

    // ---------------------------------------------------------------- the hill

    /**
     * Where the hillside comes down to the west pavement behind its wall: the wall and the two blocks of hill behind
     * it come away down to the pavement, the pavement's laid on, and a new wall of the same stone goes up at the new
     * line with the hedge back on top. Trees' crowns high over the pavement stay; a trunk in the way keeps the row
     * as it was.
     */
    private void hill() {
        int newWall = HILL_WALL - CUT;
        for (int z = HILL_NORTH; z <= HILL_SOUTH; z++) {
            if (!state(HILL_WALL, STREET, z).isOf(Blocks.COAL_ORE) || !state(HILL_WALL + 1, SURFACE, z).isOf(Blocks.BRICKS)) continue;
            boolean clear = true;
            for (int x = newWall; x <= HILL_WALL && clear; x++) {
                for (int y = STREET; y <= STREET + 14 && clear; y++) {
                    BlockState s = state(x, y, z);
                    clear = !s.isIn(BlockTags.LOGS) && !s.isIn(BlockTags.DOORS) && !s.isIn(BlockTags.BEDS) && !s.hasBlockEntity();
                }
            }
            if (!clear) continue;
            BlockState hedge = state(HILL_WALL, STREET + 4, z);
            for (int x = newWall + 1; x <= HILL_WALL; x++) {
                if (state(x, SURFACE - 1, z).isAir()) set(x, SURFACE - 1, z, Blocks.DIRT.getDefaultState());
                set(x, SURFACE, z, Blocks.BRICKS.getDefaultState());
                for (int y = STREET; y <= STREET + 5; y++) if (!state(x, y, z).isAir()) set(x, y, z, Blocks.AIR.getDefaultState());
            }
            for (int y = SURFACE; y <= STREET + 3; y++) set(newWall, y, z, Blocks.COAL_ORE.getDefaultState());
            if (hedge.getBlock() instanceof LeavesBlock && state(newWall, STREET + 4, z).isAir()) set(newWall, STREET + 4, z, hedge.with(Properties.PERSISTENT, true));
            cut++;
        }
        // The ends of the new stretch of pavement, where the wall steps back out to its old line, joined up.
        for (int z = HILL_NORTH - 1; z <= HILL_SOUTH + 1; z++) {
            for (int x = HILL_WALL - CUT - 1; x <= HILL_WALL + 1; x++) {
                for (int y = STREET; y <= STREET + 4; y++) {
                    BlockPos p = new BlockPos(x, y, z);
                    BlockState s = world.getBlockState(p);
                    if (s.isAir()) continue;
                    BlockState joined = Block.postProcessState(s, world, p);
                    if (joined != s) world.setBlockState(p, joined, FLAGS);
                }
            }
        }
    }

    private BlockState state(int x, int y, int z) {
        return world.getBlockState(cursor.set(x, y, z));
    }

    private void set(int x, int y, int z, BlockState s) {
        if (state(x, y, z) == s) return;
        world.setBlockState(new BlockPos(x, y, z), s, FLAGS);
    }
}
