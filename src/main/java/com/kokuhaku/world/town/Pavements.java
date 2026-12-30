package com.kokuhaku.world.town;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

/**
 * The old town's narrowest pavements, along its edges, made wider: where a pavement only three blocks across runs
 * along a railing or a low wall with open ground beyond it, the railing moves out two blocks and the paving follows
 * it. Nothing is taken from the road (the cars' lanes fill it), and nowhere a building, a tree or a garden stands
 * is touched: the pavement only widens where there's nothing but grass or sand behind it. Paving open ground is all
 * this does, so the town's paths stay as they were.
 */
final class Pavements {
    private static final int SURFACE = 21, STREET = 22, TALLEST_RAILING = 4;
    /** How much wider, and the shortest stretch worth doing: shorter than that it looks like a mistake. */
    private static final int WIDER = 2, SHORTEST = 5;
    private static final int FLAGS = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;

    /**
     * Each stretch: the railing's line (an x for a street running north-south, a z for one running east-west), the
     * way out from the road, and where along the street it runs.
     */
    private static final Object[][] STRETCHES = {
            // The west edge street, along the town's west wall.
            {-774, Direction.WEST, -212, -79},
            // The north edge street, along the railing over the beach.
            {-213, Direction.NORTH, -775, -660},
            // The east side of the street down from the north edge, and the north side of the street at the south end.
            {-679, Direction.EAST, -182, -39},
            {-75, Direction.SOUTH, -770, -661},
    };

    private final ServerWorld world;
    private final BlockPos.Mutable cursor = new BlockPos.Mutable();
    private int widened, stretches;

    private Pavements(ServerWorld world) {
        this.world = world;
    }

    static void widen(ServerWorld world) {
        long started = System.currentTimeMillis();
        Pavements p = new Pavements(world);
        for (Object[] s : STRETCHES) p.stretch((Integer) s[0], (Direction) s[1], (Integer) s[2], (Integer) s[3]);
        com.kokuhaku.Kokuhaku.LOG.info("Pavements: {} metres of the old town's edge pavements widened by {}, in {} stretches, in {} ms",
                p.widened, WIDER, p.stretches, System.currentTimeMillis() - started);
    }

    private void stretch(int line, Direction out, int from, int to) {
        boolean alongX = out.getAxis() == Direction.Axis.Z;
        int n = to - from + 1;
        boolean[] ok = new boolean[n];
        for (int i = 0; i < n; i++) ok[i] = fits(at(line, from + i, alongX), out);
        // Short bits on their own are left: a jag in the railing looks like a mistake.
        for (int i = 0; i < n; ) {
            int j = i;
            while (j < n && ok[j] == ok[i]) j++;
            if (ok[i] && j - i < SHORTEST) for (int k = i; k < j; k++) ok[k] = false;
            i = j;
        }
        for (int i = 0; i < n; i++) {
            if (!ok[i]) continue;
            if (i == 0 || !ok[i - 1]) stretches++;
            BlockPos rail = at(line, from + i, alongX);
            BlockPos moved = rail.offset(out, WIDER);
            // The railing as it stands, read before any of it's cleared: the turn-ins below copy it too.
            BlockState[] column = new BlockState[STREET + TALLEST_RAILING - SURFACE + 1];
            for (int y = SURFACE; y <= STREET + TALLEST_RAILING; y++) column[y - SURFACE] = state(rail.getX(), y, rail.getZ());
            // The railing, wall or hedge as it was, two blocks further out; paving where it stood and behind it.
            for (int y = SURFACE; y <= STREET + TALLEST_RAILING; y++) set(moved.getX(), y, moved.getZ(), column[y - SURFACE]);
            for (int d = 0; d < WIDER; d++) {
                BlockPos c = rail.offset(out, d);
                set(c.getX(), SURFACE, c.getZ(), Blocks.BRICKS.getDefaultState());
                for (int y = STREET; y <= STREET + TALLEST_RAILING; y++) set(c.getX(), y, c.getZ(), Blocks.AIR.getDefaultState());
            }
            widened++;
            // Where the wider stretch stops, the railing turns in to meet the old line, so there's no gap in it.
            for (int side = -1; side <= 1; side += 2) {
                int k = i + side;
                if (k >= 0 && k < n && ok[k]) continue;
                BlockPos end = at(line, from + k, alongX);
                for (int d = 1; d <= WIDER; d++) {
                    BlockPos c = end.offset(out, d);
                    // Only over open ground: a building or a tree there closes the end already.
                    if (!open(state(c.getX(), SURFACE, c.getZ())) || !clear(state(c.getX(), STREET, c.getZ()))) continue;
                    for (int y = SURFACE; y <= STREET + TALLEST_RAILING; y++) set(c.getX(), y, c.getZ(), column[y - SURFACE]);
                }
            }
        }
        // Railings and walls joined up again to whatever's beside them now.
        for (int i = -1; i <= n; i++) {
            BlockPos rail = at(line, from + i, alongX);
            for (int d = 0; d <= WIDER; d++) {
                BlockPos c = rail.offset(out, d);
                for (int y = STREET; y <= STREET + TALLEST_RAILING; y++) {
                    BlockPos p = new BlockPos(c.getX(), y, c.getZ());
                    BlockState s = world.getBlockState(p);
                    if (s.isAir()) continue;
                    BlockState joined = Block.postProcessState(s, world, p);
                    if (joined != s) world.setBlockState(p, joined, FLAGS);
                }
            }
        }
    }

    private static BlockPos at(int line, int along, boolean alongX) {
        return alongX ? new BlockPos(along, SURFACE, line) : new BlockPos(line, SURFACE, along);
    }

    /**
     * A railing on a three-wide pavement, with open ground behind it: grass or sand, and nothing standing on it but a
     * few flowers. Whatever the railing is, it's low, and there's paving on the road side of it.
     */
    private boolean fits(BlockPos rail, Direction out) {
        int x = rail.getX(), z = rail.getZ();
        if (state(x, STREET, z).isAir() || !state(x, STREET + TALLEST_RAILING, z).isAir()) return false;
        Direction in = out.getOpposite();
        for (int d = 1; d <= 3; d++) if (!state(x + in.getOffsetX() * d, SURFACE, z + in.getOffsetZ() * d).isOf(Blocks.BRICKS)) return false;
        for (int d = 1; d <= WIDER + 1; d++) {
            int cx = x + out.getOffsetX() * d, cz = z + out.getOffsetZ() * d;
            if (!open(state(cx, SURFACE, cz))) return false;
            for (int y = STREET; y <= STREET + TALLEST_RAILING; y++) if (!clear(state(cx, y, cz))) return false;
        }
        return true;
    }

    private static boolean open(BlockState s) {
        return s.isOf(Blocks.GRASS_BLOCK) || s.isOf(Blocks.SAND) || s.isOf(Blocks.DIRT) || s.isOf(Blocks.COARSE_DIRT) || s.isOf(Blocks.PODZOL);
    }

    private static boolean clear(BlockState s) {
        return s.isAir() || s.isOf(Blocks.GRASS) || s.isOf(Blocks.FERN) || s.isOf(Blocks.TALL_GRASS) || s.isOf(Blocks.LARGE_FERN) || s.isIn(BlockTags.SMALL_FLOWERS);
    }

    private BlockState state(int x, int y, int z) {
        return world.getBlockState(cursor.set(x, y, z));
    }

    private void set(int x, int y, int z, BlockState s) {
        if (state(x, y, z) == s) return;
        world.setBlockState(new BlockPos(x, y, z), s, FLAGS);
    }
}
