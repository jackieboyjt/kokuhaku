package com.kokuhaku.world.town;

import com.kokuhaku.block.HouseBlocks;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.PaneBlock;
import net.minecraft.block.SlabBlock;
import net.minecraft.block.TrapdoorBlock;
import net.minecraft.block.enums.BlockHalf;
import net.minecraft.block.enums.SlabType;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

/**
 * The two tall blocks of flats on the main road, at the north end of the old town. The map built them as plain boxes of
 * render with their windows all round the back, so from the road, where everyone sees them, they were two blank walls
 * six storeys high. Now their road side is the front a マンション has: every floor a balcony the width of the block, its
 * slab edge a white band, frosted glass along the front of it, a concrete fin between one flat's balcony and the next,
 * and behind it, the sliding windows of the living rooms full width. Out on the balconies, the air conditioners'
 * outdoor units and the washing; on the ends of the blocks, small windows and a ledge at each floor; up top, a parapet
 * round the roof with the water tank and the lift's motor room on it.
 * <p>
 * Nothing inside changes but that a wall now has windows in it: the floors, the flats and everyone's ways round them are
 * as they were. All of it is a storey or more up off the pavement, or flat on the wall.
 */
final class Mansions {
    /** Each block's tower: its walls from x to x, z to z. The road is to the east of both. */
    private static final int[][] BLOCKS = {{-677, -183, -659, -172}, {-677, -166, -659, -155}};
    /** Each storey's floor (the slab the balcony's level with), and the roof. */
    private static final int[] FLOORS = {29, 35, 41};
    private static final int ROOF = 46, PODIUM = 28, STREET = 22;
    private static final int FLAGS = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;

    private final ServerWorld world;
    private final BlockPos.Mutable cursor = new BlockPos.Mutable();
    private int placed;

    private Mansions(ServerWorld world) {
        this.world = world;
    }

    static void build(ServerWorld world) {
        long started = System.currentTimeMillis();
        Mansions m = new Mansions(world);
        int done = 0;
        for (int[] b : BLOCKS) if (m.block(b)) done++;
        com.kokuhaku.Kokuhaku.LOG.info("Mansions: {} of {} blocks of flats given a front, {} blocks placed, in {} ms", done, BLOCKS.length, m.placed,
                System.currentTimeMillis() - started);
    }

    private BlockState state(int x, int y, int z) {
        return world.getBlockState(cursor.set(x, y, z));
    }

    private void set(int x, int y, int z, BlockState s) {
        world.setBlockState(new BlockPos(x, y, z), s, FLAGS);
        placed++;
    }

    private static int hash(int a, int b, int salt) {
        int h = a * 734287 + b * 912931 + salt * 438289;
        h ^= h >>> 13;
        h *= 0x5bd1e995;
        h ^= h >>> 15;
        return h & 0x7fffffff;
    }

    private static BooleanProperty side(Direction d) {
        return switch (d) {
            case NORTH -> PaneBlock.NORTH;
            case SOUTH -> PaneBlock.SOUTH;
            case EAST -> PaneBlock.EAST;
            default -> PaneBlock.WEST;
        };
    }

    /** A pane running along z, joined to its neighbours either side unless it's at an end. */
    private static BlockState pane(Block b, boolean north, boolean south) {
        return b.getDefaultState().with(PaneBlock.NORTH, north).with(PaneBlock.SOUTH, south);
    }

    /** An iron trapdoor flat on the wall behind it: the town's pack draws it as a small four-light window. */
    private static BlockState smallWindow(Direction out) {
        return Blocks.IRON_TRAPDOOR.getDefaultState().with(TrapdoorBlock.OPEN, true).with(TrapdoorBlock.FACING, out).with(TrapdoorBlock.HALF, BlockHalf.BOTTOM);
    }

    /** Is the map's block of flats where it should be: its road wall plaster from the podium to the roof. */
    private boolean standing(int[] b) {
        int x = b[2];
        for (int z = b[1]; z <= b[3]; z += 3) {
            for (int y = FLOORS[0]; y < ROOF; y += 4) {
                BlockState s = state(x, y, z);
                if (!s.isOf(Blocks.WHITE_WOOL) && !s.isOf(Blocks.LIGHT_GRAY_TERRACOTTA)) return false;
            }
        }
        return state(x + 1, PODIUM, b[1]).isOpaque() && state(x + 1, ROOF + 1, b[1]).isAir();
    }

    private boolean block(int[] b) {
        if (!standing(b)) return false;
        int x0 = b[0], z0 = b[1], x1 = b[2], z1 = b[3];
        clearFront(x1, z0, z1);
        front(x1, z0, z1);
        // The ends that face the streets (the other two face each other across a gap a few blocks wide).
        if (b == BLOCKS[0]) end(x0, x1, z0, Direction.NORTH, new int[]{x0 + 2, x0 + 3, x0 + 8, x0 + 9, x1 - 4, x1 - 3});
        else end(x0, x1, z1, Direction.SOUTH, new int[]{x1 - 5, x1 - 4});
        // The second block's roof is somewhere people go up to: it's left clear.
        if (b == BLOCKS[0]) roof(x0, z0, x1, z1);
        podium(x1 + 2, z0 - 1, z1 + 1);
        return true;
    }

    /** What the other passes hung on the road wall above the podium (ivy, pipes, air conditioners) comes off first. */
    private void clearFront(int wall, int z0, int z1) {
        for (int x = wall + 1; x <= wall + 3; x++) {
            for (int z = z0 - 1; z <= z1 + 1; z++) {
                for (int y = PODIUM + 1; y <= ROOF + 3; y++) {
                    BlockState s = state(x, y, z);
                    if (!s.isAir()) set(x, y, z, Blocks.AIR.getDefaultState());
                }
            }
        }
    }

    /**
     * The road side. Across the block, u from 0 at the north end to 11 at the south: fins at the ends and a pair in the
     * middle between the two flats on each floor, and each flat's balcony between them.
     */
    private void front(int wall, int z0, int z1) {
        int width = z1 - z0 + 1, mid = width / 2;
        BlockState band = Blocks.WHITE_CONCRETE.getDefaultState(), deck = Blocks.SMOOTH_STONE.getDefaultState(),
                fin = Blocks.LIGHT_GRAY_CONCRETE.getDefaultState(), plaster = Blocks.WHITE_WOOL.getDefaultState();
        int balcony = wall + 1, edge = wall + 2;
        for (int f = 0; f <= FLOORS.length; f++) {
            int floor = f < FLOORS.length ? FLOORS[f] : ROOF + 1;
            // The slab: its edge a white band, the balcony's floor behind it.
            for (int u = 0; u < width; u++) {
                int z = z0 + u;
                set(edge, floor, z, band);
                set(balcony, floor, z, f < FLOORS.length ? deck : band);
            }
            if (f == FLOORS.length) break;
            int next = f + 1 < FLOORS.length ? FLOORS[f + 1] : ROOF + 1;
            for (int u = 0; u < width; u++) {
                int z = z0 + u;
                boolean isFin = u == 0 || u == width - 1 || u == mid - 1 || u == mid;
                if (isFin) {
                    for (int y = floor + 1; y < next; y++) {
                        set(balcony, y, z, fin);
                        set(edge, y, z, fin);
                    }
                    continue;
                }
                // Frosted glass along the front of the balcony, waist high.
                set(edge, floor + 1, z, pane(Blocks.WHITE_STAINED_GLASS_PANE, true, true));
                // Behind, the living room's sliding windows, floor to near the ceiling, a mullion where two meet.
                boolean left = u < mid;
                int inner = left ? u - 1 : u - mid - 1, bay = left ? mid - 2 : width - mid - 2;
                boolean mullion = inner == bay - 1;
                for (int y = floor + 1; y <= floor + 3; y++) {
                    set(wall, y, z, mullion ? plaster : pane(Blocks.LIGHT_GRAY_STAINED_GLASS_PANE, true, true));
                }
                // Over the windows, the box the storm shutters roll down from.
                if (!mullion) set(balcony, floor + 4, z, HouseBlocks.of(HouseBlocks.SHUTTER, Direction.EAST, 2));
            }
            // Out on each flat's balcony: the air conditioner by the fin, and on most, the washing.
            for (int flat = 0; flat < 2; flat++) {
                int first = flat == 0 ? 1 : mid + 1, last = flat == 0 ? mid - 2 : width - 2;
                int seed = hash(z0 + first, floor, 3);
                int acU = seed % 2 == 0 ? last : first;
                set(balcony, floor + 1, z0 + acU, HouseBlocks.of(HouseBlocks.AC_UNIT, Direction.EAST, 0));
                if (seed % 5 != 0) {
                    int kind = (seed >> 3) % 4;
                    for (int u = first; u <= last; u++) {
                        if (u == acU) continue;
                        set(balcony, floor + 2, z0 + u, HouseBlocks.of(HouseBlocks.LAUNDRY, Direction.EAST, kind));
                    }
                } else {
                    // Nobody's washing out: a pot plant instead.
                    int u = acU == first ? last : first;
                    set(balcony, floor + 1, z0 + u, Blocks.POTTED_AZALEA_BUSH.getDefaultState());
                }
            }
        }
        // Rainwater down from the roof in a pipe against each outer fin, the full height of the block, onto the podium.
        for (int u : new int[]{0, width - 1}) {
            Direction out = u == 0 ? Direction.NORTH : Direction.SOUTH;
            int z = z0 + u + out.getOffsetZ();
            if (!state(balcony, PODIUM, z).isOpaque()) continue;
            for (int y = PODIUM + 1; y <= ROOF; y++) {
                int part = y == PODIUM + 1 ? 2 : y == ROOF ? 1 : 0;
                if (state(balcony, y, z).isAir()) set(balcony, y, z, HouseBlocks.of(HouseBlocks.DRAINPIPE, out, 0, part));
            }
        }
    }

    /**
     * An end of the block: a ledge along it at every floor, and on each floor a pair of small windows to a bedroom.
     * Where the map put its little balconies on the end, they're left as they are.
     */
    private void end(int x0, int x1, int wallZ, Direction out, int[] windows) {
        int z = wallZ + out.getOffsetZ();
        BlockState ledge = Blocks.SMOOTH_STONE_SLAB.getDefaultState().with(SlabBlock.TYPE, SlabType.TOP);
        for (int floor : FLOORS) {
            for (int x = x0; x <= x1; x++) {
                if (state(x, floor, z).isAir() && state(x, floor + 1, z).isAir()) set(x, floor, z, ledge);
            }
            // Windows, a pair at each end of the wall, clear of anything already on it.
            for (int x : windows) {
                boolean clear = true;
                for (int y = floor + 1; y <= floor + 4 && clear; y++) clear = state(x, y, z).isAir() && state(x, y, wallZ).isOf(Blocks.WHITE_WOOL);
                if (!clear) continue;
                set(x, floor + 2, z, smallWindow(out));
                set(x, floor + 3, z, smallWindow(out));
                set(x, floor + 1, z, HouseBlocks.of(HouseBlocks.WINDOW_BITS, out, 2));
            }
        }
    }

    /** A parapet round the roof, and on it the water tank, the lift's motor room, an aerial and the air conditioners. */
    private void roof(int x0, int z0, int x1, int z1) {
        int y = ROOF + 1;
        BlockState coping = Blocks.SMOOTH_STONE_SLAB.getDefaultState();
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                boolean rim = x == x0 || x == x1 || z == z0 || z == z1;
                if (rim && state(x, y, z).isAir()) set(x, y, z, coping);
            }
        }
        // The lift's motor room, at the back: plaster, a grey door, a flat lid.
        int mx = x0 + 2, mz = z0 + 2;
        for (int dx = 0; dx < 4; dx++) {
            for (int dz = 0; dz < 3; dz++) {
                for (int dy = 0; dy < 3; dy++) set(mx + dx, y + dy, mz + dz, Blocks.WHITE_WOOL.getDefaultState());
                set(mx + dx, y + 3, mz + dz, Blocks.SMOOTH_STONE_SLAB.getDefaultState());
            }
        }
        set(mx + 3, y + 1, mz + 1, smallWindow(Direction.EAST));
        // The water tank on its steel legs.
        int tx = x0 + 8, tz = z0 + 3;
        for (int dx = 0; dx < 3; dx++) {
            for (int dz = 0; dz < 3; dz++) {
                boolean leg = (dx == 0 || dx == 2) && (dz == 0 || dz == 2);
                set(tx + dx, y, tz + dz, leg ? Blocks.IRON_BARS.getDefaultState() : Blocks.AIR.getDefaultState());
                set(tx + dx, y + 1, tz + dz, Blocks.LIGHT_GRAY_CONCRETE.getDefaultState());
                set(tx + dx, y + 2, tz + dz, Blocks.LIGHT_GRAY_CONCRETE.getDefaultState());
            }
        }
        set(tx + 1, y + 3, tz + 1, Blocks.IRON_TRAPDOOR.getDefaultState().with(TrapdoorBlock.HALF, BlockHalf.BOTTOM));
        // Air conditioners in a row by the parapet, and an aerial.
        for (int i = 0; i < 3; i++) set(x1 - 2, y, z0 + 2 + i * 3, HouseBlocks.of(HouseBlocks.AC_UNIT, Direction.WEST, 0));
        set(x0 + 13, y, z1 - 2, HouseBlocks.of(HouseBlocks.AERIAL, Direction.NORTH, 2));
    }

    /**
     * The podium the block stands on, along the pavement: a row of small high windows, and under the first floor's
     * balconies, a light every so often.
     */
    private void podium(int x, int z0, int z1) {
        for (int z = z0 + 2; z <= z1 - 2; z += 3) {
            if (!state(x - 1, 25, z).isOf(Blocks.WHITE_WOOL) || !state(x, 25, z).isAir()) continue;
            set(x, 25, z, smallWindow(Direction.EAST));
        }
    }
}
