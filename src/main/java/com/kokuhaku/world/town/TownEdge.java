package com.kokuhaku.world.town;

import com.kokuhaku.world.terrain.ChinetsuTerrain;
import com.kokuhaku.world.terrain.TownMask;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.LeavesBlock;
import net.minecraft.block.PlantBlock;
import net.minecraft.block.VineBlock;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.WorldChunk;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Where one of the map's hills or walls stops in a sheer face a little way in from the town's edge, the open grass in
 * front of it is banked up into a slope, once, when a run's town is built. The land outside the town was shaped to
 * carry on from the top of these banks, so they meet it level. Where a bank's too steep for earth, its face is dry
 * stone, the same as the terraces outside.
 *
 * And where the map's own hills stop in a high face of bare earth near its edge, the face is dressed as the rock the
 * country round is made of: in the same bands, mossy at its lip and its foot, with mossy ledges and ivy hanging.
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

    /** A spot in the stray lake west and north of the town: a leftover of the map's, open water nobody needed. */
    private static final int LAKE_X = -790, LAKE_Z = -250, LAKE_REACH = 260;

    /**
     * The map left a long L of open water round the town's west and north sides, flat and square-edged. It's filled
     * in once, when a run's town is built: every column of that one body of water, found by spreading out from a spot
     * in it, is earth up to the ground round it and grass on top, for the greenery to grow on.
     */
    static void drain(ServerWorld world) {
        long started = System.currentTimeMillis();
        BlockPos.Mutable at = new BlockPos.Mutable();
        int surface = surface(world, at, LAKE_X, LAKE_Z);
        if (surface == Integer.MIN_VALUE) return;
        java.util.ArrayDeque<long[]> queue = new java.util.ArrayDeque<>();
        Set<Long> seen = new HashSet<>();
        queue.add(new long[]{LAKE_X, LAKE_Z});
        seen.add(((long) LAKE_X << 32) | (LAKE_Z & 0xFFFFFFFFL));
        int columns = 0;
        while (!queue.isEmpty()) {
            long[] c = queue.poll();
            int x = (int) c[0], z = (int) c[1];
            if (surface(world, at, x, z) != surface) continue;
            int y = surface;
            while (y > world.getBottomY() && !world.getBlockState(at.set(x, y, z)).getFluidState().isEmpty()) {
                world.setBlockState(at, Blocks.DIRT.getDefaultState(), Block.NOTIFY_LISTENERS);
                y--;
            }
            // Level with the ground: a block above the water, as the grass round the town is.
            world.setBlockState(at.set(x, surface + 1, z), Blocks.GRASS_BLOCK.getDefaultState(), Block.NOTIFY_LISTENERS);
            columns++;
            for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                int nx = x + d[0], nz = z + d[1];
                if (Math.abs(nx - LAKE_X) > LAKE_REACH || Math.abs(nz - LAKE_Z) > LAKE_REACH) continue;
                if (seen.add(((long) nx << 32) | (nz & 0xFFFFFFFFL))) queue.add(new long[]{nx, nz});
            }
        }
        com.kokuhaku.Kokuhaku.LOG.info("Town's stray lake filled in: {} columns, in {} ms", columns, System.currentTimeMillis() - started);
    }

    /** The height of the top of the open water here, if the column's topped with water under open air; else MIN_VALUE. */
    private static int surface(ServerWorld world, BlockPos.Mutable at, int x, int z) {
        for (int y = 40; y >= 10; y--) {
            BlockState s = world.getBlockState(at.set(x, y, z));
            if (s.isAir()) continue;
            return s.isOf(Blocks.WATER) ? y : Integer.MIN_VALUE;
        }
        return Integer.MIN_VALUE;
    }

    /**
     * Rows of the map where two pieces of it were laid side by side without being blended: along the row the ground
     * steps up or down a few blocks at once, all along it, and the surface changes from bare rock to grass in a ruled
     * line. Each is the row on the south side of the join. North of the town at -688 the forest stops on a grass
     * plateau a couple of dozen blocks higher, in a wall a third of a kilometre long; at -592 the rock of the mountain
     * stops on the grass of its foot.
     */
    private static final int[] JOINS = {-688, -592};
    /** How far from the ski run's line a join is left alone: the piste is groomed to its own levels. */
    private static final int SKI_CLEAR = 45;
    private static final double SKI_TOP_X = -291, SKI_TOP_Z = -621, SKI_HUT_X = -462, SKI_HUT_Z = -204;

    private static double fromSkiRun(int x, int z) {
        double vx = SKI_HUT_X - SKI_TOP_X, vz = SKI_HUT_Z - SKI_TOP_Z;
        double t = Math.max(0, Math.min(1, ((x - SKI_TOP_X) * vx + (z - SKI_TOP_Z) * vz) / (vx * vx + vz * vz)));
        double dx = x - (SKI_TOP_X + vx * t), dz = z - (SKI_TOP_Z + vz * t);
        return Math.sqrt(dx * dx + dz * dz);
    }

    /** Whether a block is the bare rock of the map's high ground, which the grass below a join stops against in a line. */
    private static boolean bare(BlockState s) {
        return s.isOf(Blocks.STONE) || s.isOf(Blocks.TUFF) || s.isOf(Blocks.DEEPSLATE) || s.isOf(Blocks.COBBLED_DEEPSLATE) || s.isOf(Blocks.GRAVEL)
                || s.isOf(Blocks.ANDESITE) || s.isOf(Blocks.COBBLESTONE) || s.isOf(Blocks.CALCITE) || s.isOf(Blocks.SMOOTH_BASALT)
                || s.isOf(Blocks.GRAY_CONCRETE_POWDER) || s.isOf(Blocks.LIGHT_GRAY_CONCRETE_POWDER);
    }

    /**
     * Mends the map's joins: the lower side of each is ramped up to meet the higher over a few blocks to a couple of
     * dozen, as far out as the step is high, so it can be walked; and the line where rock meets grass is broken up,
     * the grass running ragged a few blocks onto the rock.
     */
    static void mend(ServerWorld world) {
        long started = System.currentTimeMillis();
        TownMask mask = TownMask.current();
        Survey survey = new Survey(world, mask);
        BlockPos.Mutable at = new BlockPos.Mutable();
        int columns = 0, blocks = 0, highest = 0, ragged = 0, rows = 0;
        for (int join : JOINS) {
            int north = join - 1;
            // Every column along the join where both sides are the map's.
            int x0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE;
            for (int[] c : mask.keptChunks()) {
                if (c[1] == join >> 4 && mask.kept(c[0], north >> 4)) {
                    x0 = Math.min(x0, c[0] << 4);
                    x1 = Math.max(x1, (c[0] << 4) + 15);
                }
            }
            if (x0 > x1) continue;
            rows++;
            int width = x1 - x0 + 1;
            // How far the ground steps at the join, north side less south side; zero where either isn't the map's.
            int[] step = new int[width];
            for (int i = 0; i < width; i++) {
                int a = survey.top(x0 + i, north), b = survey.top(x0 + i, join);
                step[i] = a == Integer.MIN_VALUE || b == Integer.MIN_VALUE ? 0 : a - b;
            }
            for (int i = 0; i < width; i++) {
                int x = x0 + i;
                if (fromSkiRun(x, join) < SKI_CLEAR) continue;
                // The step, eased along the join so neighbouring ramps don't stand off each other.
                double sum = 0;
                int n = 0;
                for (int j = Math.max(0, i - 6); j <= Math.min(width - 1, i + 6); j++, n++) sum += step[j];
                double eased = sum / n;
                if (Math.abs(step[i]) < 2 && Math.abs(eased) < 2) continue;
                int dir = eased > 0 ? 1 : -1; // the way the lower side lies: south when the north's higher
                double rise = Math.abs(eased);
                int reach = (int) Math.min(32, Math.max(6, 3 * rise));
                int first = dir > 0 ? join : north, high = survey.top(x, first - dir);
                boolean any = false;
                for (int k = 0; k < reach; k++) {
                    int z = first + dir * k;
                    if (!mask.kept(x >> 4, z >> 4) || fromSkiRun(x, z) < SKI_CLEAR) break;
                    double f = 1 - (k + 1.0) / (reach + 1.0);
                    int add = (int) Math.round(rise * f * f * (3 - 2 * f));
                    if (add <= 0) break;
                    int top = survey.top(x, z);
                    if (top == Integer.MIN_VALUE) break;
                    // Never up past the high side's own ground.
                    add = Math.min(add, high - top);
                    if (add <= 0) continue;
                    BlockState surface = world.getBlockState(at.set(x, top, z));
                    // Something of the map's own lying on the ground (a slab, a path) is buried with it, and grassed over.
                    if (!surface.isSolidBlock(world, at)) {
                        if (!surface.getFluidState().isEmpty()) continue;
                        surface = Blocks.GRASS_BLOCK.getDefaultState();
                    }
                    boolean snow = world.getBlockState(at.set(x, top + 1, z)).isOf(Blocks.SNOW);
                    BlockState under = bare(surface) ? surface : Blocks.DIRT.getDefaultState();
                    world.setBlockState(at.set(x, top, z), under, Block.NOTIFY_LISTENERS);
                    for (int y = top + 1; y <= top + add; y++) {
                        BlockState was = world.getBlockState(at.set(x, y, z));
                        if (was.isIn(BlockTags.LOGS)) continue;
                        if (!open(was) && !(was.getBlock() instanceof LeavesBlock)) continue;
                        world.setBlockState(at, y == top + add ? surface : under, Block.NOTIFY_LISTENERS);
                        blocks++;
                    }
                    // Whatever grew on the old ground and now stands in the new.
                    BlockState above = world.getBlockState(at.set(x, top + add + 1, z));
                    if (above.getBlock() instanceof PlantBlock || above.isOf(Blocks.SNOW)) world.setBlockState(at, Blocks.AIR.getDefaultState(), Block.NOTIFY_LISTENERS);
                    if (snow && world.getBlockState(at).isAir()) world.setBlockState(at, Blocks.SNOW.getDefaultState(), Block.NOTIFY_LISTENERS);
                    highest = Math.max(highest, add);
                    any = true;
                }
                if (any) columns++;
            }
            // The ruled line between rock and grass, broken up: tongues of grass run up onto the rock and spills of
            // the rock out onto the grass, along a wandering line, with coarse earth and moss where they meet.
            survey = new Survey(world, mask);
            for (int i = 0; i < width; i++) {
                int x = x0 + i;
                if (fromSkiRun(x, join) < SKI_CLEAR) continue;
                int a = survey.top(x, north), b = survey.top(x, join);
                if (a == Integer.MIN_VALUE || b == Integer.MIN_VALUE) continue;
                BlockState n = world.getBlockState(at.set(x, a, north)), s = world.getBlockState(at.set(x, b, join));
                int toRock;
                BlockState green, stone;
                if (bare(n) && !bare(s) && s.isOpaqueFullCube(world, at.set(x, b, join))) {
                    toRock = -1;
                    green = s;
                    stone = n;
                } else if (bare(s) && !bare(n) && n.isOpaqueFullCube(world, at.set(x, a, north))) {
                    toRock = 1;
                    green = n;
                    stone = s;
                } else continue;
                if (stone.isOf(Blocks.GRAVEL)) stone = Blocks.TUFF.getDefaultState();
                // Where the line wanders to: up to sixteen blocks onto the rock, or a few out onto the grass.
                int cell = Math.floorDiv(x, 18);
                double t = (x - cell * 18) / 18.0;
                t = t * t * (3 - 2 * t);
                double wander = (mix(cell, 29, join) % 1000) / 1000.0 * (1 - t) + (mix(cell + 1, 29, join) % 1000) / 1000.0 * t;
                int line = (int) Math.round(-6 + 22 * wander) + mix(x, 31, join) % 3 - 1;
                int from = Math.min(0, line) - 2, to = Math.max(0, line) + 2;
                for (int k = from; k <= to; k++) {
                    // k counts blocks onto the rock from the join: 0 is the first row of rock, -1 the first of grass.
                    int z = k >= 0 ? (toRock < 0 ? north - k : join + k) : (toRock < 0 ? join - k - 1 : north + k + 1);
                    int top = survey.top(x, z);
                    if (top == Integer.MIN_VALUE) continue;
                    BlockState was = world.getBlockState(at.set(x, top, z));
                    BlockState over = world.getBlockState(at.set(x, top + 1, z));
                    if (!over.isAir() && !over.isOf(Blocks.SNOW) && !(over.getBlock() instanceof PlantBlock)) continue;
                    int fringe = Math.abs(k - line), roll = mix(x, 37, z) % 10;
                    BlockState put = null;
                    if (k < line && bare(was)) put = fringe <= 1 && roll < 5 ? (roll < 2 ? Blocks.MOSS_BLOCK : Blocks.COARSE_DIRT).getDefaultState() : green;
                    else if (k >= line && !bare(was) && was.isOpaqueFullCube(world, at) && k < 0) {
                        if (over.getBlock() instanceof PlantBlock) world.setBlockState(at.set(x, top + 1, z), Blocks.AIR.getDefaultState(), Block.NOTIFY_LISTENERS);
                        put = fringe <= 1 && roll < 4 ? Blocks.COARSE_DIRT.getDefaultState() : roll == 9 ? Blocks.COBBLED_DEEPSLATE.getDefaultState() : stone;
                    }
                    if (put == null) continue;
                    world.setBlockState(at.set(x, top, z), put, Block.NOTIFY_LISTENERS);
                    ragged++;
                }
            }
        }
        com.kokuhaku.Kokuhaku.LOG.info("Map's joins mended: {} rows, {} columns ramped by up to {} blocks ({} blocks of earth), {} blocks along them turned from rock to grass or grass to rock, in {} ms",
                rows, columns, highest, blocks, ragged, System.currentTimeMillis() - started);
    }

    /** How many chunks in from the map's edge a face of earth is dressed as rock. */
    private static final int RING = 3;
    /** The least height of bare earth, in blocks, that makes a face. Lower steps are left to the greenery. */
    private static final int FACE = 4;
    /** How far anything put out from a face keeps from a railway, in blocks. */
    private static final int CLEAR = 4;

    /** The map's earth: what its hills were heaped up out of. */
    private static boolean earth(BlockState s) {
        return s.isOf(Blocks.DIRT) || s.isOf(Blocks.GRASS_BLOCK) || s.isOf(Blocks.COARSE_DIRT) || s.isOf(Blocks.ROOTED_DIRT) || s.isOf(Blocks.PODZOL)
                || s.isOf(Blocks.BROWN_CONCRETE_POWDER) || s.isOf(Blocks.MYCELIUM);
    }

    /** Nothing in the way of a face being seen: air, or anything growing. */
    private static boolean open(BlockState s) {
        return s.isAir() || s.getBlock() instanceof PlantBlock || s.isOf(Blocks.VINE) || s.isOf(Blocks.SNOW);
    }

    /** A railway, or anything else a mod put down: kept clear of. */
    private static boolean built(BlockState s) {
        return s.isIn(BlockTags.RAILS) || !Registries.BLOCK.getId(s.getBlock()).getNamespace().equals("minecraft");
    }

    private static int mix(int x, int y, int z) {
        int h = x * 0x27d4eb2d ^ y * 0x165667b1 ^ z * 0x5bd1e995;
        h ^= h >>> 15;
        h *= 0x85ebca6b;
        h ^= h >>> 13;
        return h & 0x7fffffff;
    }

    /** The tops of the map's columns, and where its railways run, read as they're wanted. */
    private static final class Survey {
        final ServerWorld world;
        final TownMask mask;
        final Map<Long, int[]> tops = new HashMap<>();
        final Set<Long> rails = new HashSet<>();
        final BlockPos.Mutable at = new BlockPos.Mutable();

        Survey(ServerWorld world, TownMask mask) {
            this.world = world;
            this.mask = mask;
        }

        /** The top of the ground in a column of the map, water and all but not what grows on it; MIN_VALUE off the map. */
        int top(int x, int z) {
            if (!mask.kept(x >> 4, z >> 4)) return Integer.MIN_VALUE;
            return chunk(x >> 4, z >> 4)[(x & 15) << 4 | z & 15];
        }

        int[] chunk(int cx, int cz) {
            long key = (long) cx << 32 | cz & 0xFFFFFFFFL;
            int[] known = tops.get(key);
            if (known != null) return known;
            WorldChunk chunk = world.getChunk(cx, cz);
            int[] out = new int[256];
            int high = chunk.getHighestNonEmptySectionYOffset() + 15, low = chunk.getBottomY();
            BlockPos.Mutable p = new BlockPos.Mutable();
            for (int c = 0; c < 256; c++) {
                int x = (cx << 4) + (c >> 4), z = (cz << 4) + (c & 15), y = high;
                for (; y > low; y--) {
                    BlockState s = chunk.getBlockState(p.set(x, y, z));
                    if (!open(s) && !(s.getBlock() instanceof LeavesBlock) && !s.isIn(BlockTags.LOGS)) break;
                }
                out[c] = y;
            }
            // Where the railways run, a column at a time.
            ChunkSection[] sections = chunk.getSectionArray();
            for (int i = 0; i < sections.length; i++) {
                ChunkSection section = sections[i];
                if (section.isEmpty() || !section.getBlockStateContainer().hasAny(TownEdge::built)) continue;
                for (int lx = 0; lx < 16; lx++) {
                    for (int lz = 0; lz < 16; lz++) {
                        for (int ly = 0; ly < 16; ly++) {
                            if (built(section.getBlockState(lx, ly, lz))) {
                                rails.add((long) ((cx << 4) + lx) << 32 | ((cz << 4) + lz) & 0xFFFFFFFFL);
                                break;
                            }
                        }
                    }
                }
            }
            tops.put(key, out);
            return out;
        }

        /** Whether anything put out here would be clear of the railways, the town's own line even before it's laid. */
        boolean clear(int x, int z) {
            if (com.kokuhaku.game.Railway.nearTrack(x, z, CLEAR + 1)) return false;
            for (int dx = -CLEAR; dx <= CLEAR; dx++) {
                for (int dz = -CLEAR; dz <= CLEAR; dz++) {
                    int nx = x + dx, nz = z + dz;
                    if (mask.kept(nx >> 4, nz >> 4)) chunk(nx >> 4, nz >> 4);
                    if (rails.contains((long) nx << 32 | nz & 0xFFFFFFFFL)) return false;
                }
            }
            return true;
        }
    }

    /** Dresses the faces of bare earth near the map's edge as rock. */
    static void dress(ServerWorld world) {
        long started = System.currentTimeMillis();
        TownMask mask = TownMask.current();
        Survey survey = new Survey(world, mask);
        List<int[]> chunks = new ArrayList<>();
        for (int[] c : mask.keptChunks()) {
            boolean near = false;
            for (int dx = -RING; dx <= RING && !near; dx++) {
                for (int dz = -RING; dz <= RING; dz++) near |= !mask.kept(c[0] + dx, c[1] + dz);
            }
            if (near) chunks.add(c);
        }
        BlockPos.Mutable at = new BlockPos.Mutable(), out = new BlockPos.Mutable();
        int faces = 0, blocks = 0, ledges = 0, ivy = 0;
        for (int[] c : chunks) {
            for (int cell = 0; cell < 256; cell++) {
                int x = (c[0] << 4) + (cell >> 4), z = (c[1] << 4) + (cell & 15), top = survey.top(x, z);
                boolean face = false;
                for (Direction d : Direction.Type.HORIZONTAL) {
                    int nx = x + d.getOffsetX(), nz = z + d.getOffsetZ(), below = survey.top(nx, nz);
                    if (below == Integer.MIN_VALUE || top - below < FACE) continue;
                    // The face, from the ground in front of it up to the lip, where it's earth with nothing in front.
                    int bare = 0;
                    for (int y = below + 1; y < top; y++) {
                        if (!open(world.getBlockState(out.set(nx, y, nz)))) continue;
                        BlockState s = world.getBlockState(at.set(x, y, z));
                        if (!earth(s)) continue;
                        world.setBlockState(at, rock(x, y, z, y - below, top - y), Block.NOTIFY_LISTENERS);
                        bare++;
                    }
                    if (bare == 0) continue;
                    face = true;
                    blocks += bare;
                    if (!survey.clear(nx, nz)) continue;
                    // Ledges, a few blocks apart up the face, where a bit of it stands out and has mossed over.
                    int shift = mix(Math.floorDiv(x, 5), 7, Math.floorDiv(z, 5)) % 3;
                    for (int y = below + 4; y <= top - 3; y++) {
                        if (Math.floorMod(y + shift, 6) != 0 || mix(Math.floorDiv(x, 3), y, Math.floorDiv(z, 3)) % 3 == 0) continue;
                        if (!world.getBlockState(out.set(nx, y, nz)).isAir() || !world.getBlockState(out.set(nx, y + 1, nz)).isAir()) continue;
                        if (!world.getBlockState(at.set(x, y, z)).isOpaqueFullCube(world, at)) continue;
                        world.setBlockState(out.set(nx, y, nz), Blocks.MOSS_BLOCK.getDefaultState(), Block.NOTIFY_LISTENERS);
                        int roll = mix(x, y, z) % 10;
                        if (roll < 4) world.setBlockState(out.set(nx, y + 1, nz), (roll == 0 ? Blocks.FERN : Blocks.GRASS).getDefaultState(), Block.NOTIFY_LISTENERS);
                        ledges++;
                    }
                    // Ivy, hanging in curtains from the lip, never down to where anyone's head would be.
                    if (mix(Math.floorDiv(x, 4), 11, Math.floorDiv(z, 4)) % 5 < 2) {
                        int length = 4 + mix(x, 13, z) % 12;
                        BlockState vine = Blocks.VINE.getDefaultState().with(VineBlock.getFacingProperty(d.getOpposite()), true);
                        for (int y = top - 1; y >= Math.max(below + 3, top - length); y--) {
                            if (!world.getBlockState(out.set(nx, y, nz)).isAir() || !world.getBlockState(at.set(x, y, z)).isOpaqueFullCube(world, at)) break;
                            world.setBlockState(out, vine, Block.NOTIFY_LISTENERS);
                            ivy++;
                        }
                    }
                }
                if (face) faces++;
            }
        }
        com.kokuhaku.Kokuhaku.LOG.info("Town's edge dressed: {} columns of bare earth faced as rock ({} blocks), {} mossy ledges, {} ivy, in {} chunks, in {} ms",
                faces, blocks, ledges, ivy, chunks.size(), System.currentTimeMillis() - started);
    }

    /** A block of the face: rock in its bands, the same as the country's cliffs by the town, gone to moss along its lip and at its damp foot. */
    private static BlockState rock(int x, int y, int z, int up, int down) {
        int roll = mix(x, y, z) % 100;
        if (down <= 1 && roll < 55 || up <= 2 && roll < 35) return Blocks.MOSS_BLOCK.getDefaultState();
        return ChinetsuTerrain.crag(x, y, z);
    }
}
