package com.kokuhaku.world.town;

import com.kokuhaku.block.HouseBlocks;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.DoorBlock;
import net.minecraft.block.LeavesBlock;
import net.minecraft.block.PaneBlock;
import net.minecraft.block.SlabBlock;
import net.minecraft.block.StairsBlock;
import net.minecraft.block.enums.BlockHalf;
import net.minecraft.block.enums.DoorHinge;
import net.minecraft.block.enums.DoubleBlockHalf;
import net.minecraft.block.enums.SlabType;
import net.minecraft.registry.Registries;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.Heightmap;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Minamidai: the new streets in the valley south of the old town, through the hill by a foot tunnel from the end of
 * the old town's south street. Laid out by tools/neighbourhood.py, which also writes their walkways into town.txt,
 * so the two always agree; this builds what data/kokuhaku/neighbourhood.txt says, line by line.
 *
 * Two-storey houses in the town's own manner: plaster or tile siding over a dark timber ground floor, black glass or
 * shoji in the windows, a little tiled roof over the door, kawara roofs hipped or gabled, a block wall or a hedge along
 * the front with the gate in it. Roads are the town's asphalt with ramped kerbs, a dashed white line down the middle
 * and zebra stripes at the corners; the pavements are the town's paving, so the other passes dress them like the rest.
 *
 * Runs before the street and house passes, so poles, wires, vending machines, air conditioners and the rest come to
 * these streets the same way they come to the old ones.
 */
final class Neighbourhood {
    private static final int SURFACE = 21, STREET = 22, CLEAR_TO = 64;
    private static final int FLAGS = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;
    /** Higher ground than this anywhere on a lot and the lot's left as hillside. */
    private static final int TOO_STEEP = 27, WALL_HEIGHT = 6;
    /** How far either side of the track the railway clears its way: the train's body, and a block more. */
    private static final int RAIL_ROOM = 4;

    private final ServerWorld world;
    private final BlockPos.Mutable cursor = new BlockPos.Mutable();
    /** Columns levelled to the street, for the retaining walls round them. */
    private final Set<Long> levelled = new HashSet<>();
    private int houses, skipped, placed;

    private Neighbourhood(ServerWorld world) {
        this.world = world;
    }

    static void build(ServerWorld world) {
        long started = System.currentTimeMillis();
        List<String[]> spec = read();
        if (spec.isEmpty()) return;
        Neighbourhood n = new Neighbourhood(world);
        // The ground first, under everything; then the surfaces; then what stands on them.
        for (String[] l : spec) {
            if (Set.of("ROAD", "PAVE", "LANE", "PATH", "STREAM", "PARK", "GREEN").contains(l[0])) n.level(n.box(l));
            if (l[0].equals("HOUSE") || l[0].equals("FLATS")) n.levelLot(n.box(l));
        }
        n.retainingWalls();
        for (String[] l : spec) {
            int[] b = n.box(l);
            switch (l[0]) {
                case "ROAD" -> n.road(b, l[5].equals("X"));
                case "PAVE" -> n.fill(b, SURFACE, Blocks.BRICKS.getDefaultState());
                case "LANE" -> n.fill(b, SURFACE, Blocks.GRAY_CONCRETE.getDefaultState());
                case "PATH" -> n.path(b);
                case "STREAM" -> n.stream(b);
                default -> {
                }
            }
        }
        for (String[] l : spec) {
            int[] b = n.box(l);
            switch (l[0]) {
                case "JUNCTION" -> {
                    n.fill(b, SURFACE, Blocks.COBBLESTONE.getDefaultState());
                    n.fill(b, STREET, Blocks.AIR.getDefaultState());
                }
                case "TUNNEL" -> n.tunnel(b);
                case "OPEN" -> n.open(b);
                case "HOUSE" -> n.house(b, Direction.byName(switch (l[5]) {
                    case "N" -> "north";
                    case "S" -> "south";
                    case "E" -> "east";
                    default -> "west";
                }), Integer.parseInt(l[6]), Integer.parseInt(l[7]), Integer.parseInt(l[8]));
                case "FLATS" -> n.flats(b, Direction.byName(l[5].equals("N") ? "north" : l[5].equals("E") ? "east" : l[5].equals("W") ? "west" : "south"), Integer.parseInt(l[6]));
                case "PARK" -> n.park(b);
                case "GREEN" -> n.green(b);
                default -> {
                }
            }
        }
        // Paint last, on top of the finished asphalt.
        for (String[] l : spec) {
            int[] b = n.box(l);
            if (l[0].equals("PAINT")) n.paint(b);
            if (l[0].equals("ZEBRA")) n.zebra(b, l[5].equals("Z"));
            if (l[0].equals("BED")) n.bed(Integer.parseInt(l[1]), Integer.parseInt(l[2]), Integer.parseInt(l[3]), Integer.parseInt(l[4]));
        }
        com.kokuhaku.Kokuhaku.LOG.info("Neighbourhood: Minamidai built, {} houses ({} left as hillside), {} blocks, in {} ms",
                n.houses, n.skipped, n.placed, System.currentTimeMillis() - started);
    }

    private static List<String[]> read() {
        List<String[]> out = new ArrayList<>();
        try (InputStream in = Neighbourhood.class.getResourceAsStream("/data/kokuhaku/neighbourhood.txt")) {
            if (in == null) return out;
            BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            for (String line; (line = r.readLine()) != null; ) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#")) continue;
                out.add(line.split("\\s+"));
            }
        } catch (IOException | RuntimeException e) {
            com.kokuhaku.Kokuhaku.LOG.warn("Couldn't read the neighbourhood's plan", e);
        }
        return out;
    }

    private int[] box(String[] l) {
        if (l.length < 5) return new int[4];
        return new int[]{Integer.parseInt(l[1]), Integer.parseInt(l[2]), Integer.parseInt(l[3]), Integer.parseInt(l[4])};
    }

    // ---------------------------------------------------------------- blocks

    private BlockState state(int x, int y, int z) {
        return world.getBlockState(cursor.set(x, y, z));
    }

    private void set(int x, int y, int z, BlockState s) {
        if (state(x, y, z) == s) return;
        world.setBlockState(new BlockPos(x, y, z), s, FLAGS);
        placed++;
    }

    private static long key(int x, int z) {
        return BlockPos.asLong(x, 0, z);
    }

    private static int hash(int a, int b, int salt) {
        int h = a * 73856093 ^ b * 19349663 ^ salt * 83492791;
        h ^= h >>> 13;
        h *= 0x5bd1e995;
        return (h ^ h >>> 15) & 0x7fffffff;
    }

    /** Earth, rock, water and anything growing: the hillside and the valley floor, not anything anyone built. */
    private static boolean natural(BlockState s) {
        if (s.isAir()) return false;
        if (s.getBlock() instanceof LeavesBlock || s.isIn(BlockTags.LOGS) || s.isReplaceable() || s.isIn(BlockTags.FLOWERS)
                || s.isIn(BlockTags.SAPLINGS) || s.isIn(BlockTags.DIRT) || s.isIn(BlockTags.BAMBOO_BLOCKS)) return true;
        String n = Registries.BLOCK.getId(s.getBlock()).getPath();
        return n.equals("bamboo") || n.contains("dirt") || n.equals("grass_block") || n.equals("stone") || n.equals("tuff") || n.equals("deepslate")
                || n.equals("cobbled_deepslate") || n.equals("calcite") || n.equals("dripstone_block") || n.equals("pointed_dripstone")
                || n.equals("granite") || n.equals("diorite") || n.equals("andesite") || n.endsWith("_ore") || n.equals("gravel") || n.equals("sand")
                || n.equals("clay") || n.equals("mud") || n.equals("moss_block") || n.equals("moss_carpet") || n.equals("podzol") || n.equals("mycelium")
                || n.equals("snow") || n.equals("snow_block") || n.equals("water") || n.equals("seagrass") || n.equals("tall_seagrass") || n.equals("kelp")
                || n.equals("kelp_plant") || n.equals("lily_pad") || n.equals("sugar_cane") || n.equals("cocoa") || n.contains("mushroom") || n.equals("vine")
                || n.equals("glow_lichen") || n.equals("sweet_berry_bush") || n.equals("cobweb") || n.equals("bee_nest") || n.equals("rooted_dirt");
    }

    /** The top of the ground in a column, ignoring trees and plants. */
    private int groundTop(int x, int z) {
        int top = world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
        for (int y = top; y > SURFACE - 6; y--) {
            BlockState s = state(x, y, z);
            if (s.isAir() || s.getBlock() instanceof LeavesBlock || s.isIn(BlockTags.LOGS) || s.isReplaceable() || s.isIn(BlockTags.FLOWERS)) continue;
            return y;
        }
        return SURFACE;
    }

    /** Down to the street: the hill and the trees off it, earth under it, grass on top. */
    private void level(int[] b) {
        for (int x = b[0]; x <= b[2]; x++) {
            for (int z = b[1]; z <= b[3]; z++) {
                for (int y = STREET; y <= CLEAR_TO; y++) {
                    BlockState s = state(x, y, z);
                    if (natural(s)) set(x, y, z, Blocks.AIR.getDefaultState());
                }
                for (int y = SURFACE - 4; y < SURFACE; y++) {
                    BlockState s = state(x, y, z);
                    if (s.isAir() || s.isReplaceable() || s.isOf(Blocks.WATER)) set(x, y, z, Blocks.DIRT.getDefaultState());
                }
                BlockState top = state(x, SURFACE, z);
                if (top.isAir() || natural(top)) set(x, SURFACE, z, Blocks.GRASS_BLOCK.getDefaultState());
                levelled.add(key(x, z));
            }
        }
    }

    /** A lot is levelled unless it's well up the hillside, in which case it's left as it is. */
    private void levelLot(int[] b) {
        int highest = SURFACE;
        for (int x = b[0]; x <= b[2]; x++) for (int z = b[1]; z <= b[3]; z++) highest = Math.max(highest, groundTop(x, z));
        if (highest > TOO_STEEP) {
            skipped++;
            return;
        }
        level(b);
    }

    /** Where the levelled ground cuts into the hill, a concrete retaining wall up the cut face. */
    private void retainingWalls() {
        Set<Long> done = new HashSet<>();
        for (long k : levelled) {
            int x = BlockPos.unpackLongX(k), z = BlockPos.unpackLongZ(k);
            for (Direction d : Direction.Type.HORIZONTAL) {
                int nx = x + d.getOffsetX(), nz = z + d.getOffsetZ();
                long nk = key(nx, nz);
                if (levelled.contains(nk) || !done.add(nk)) continue;
                int top = groundTop(nx, nz);
                if (top <= STREET) continue;
                // Up the cut face as far as a wall goes; a hill higher than that is left as its own rock above it.
                for (int y = STREET; y < Math.min(top, STREET + WALL_HEIGHT); y++) if (natural(state(nx, y, nz)) && !state(nx, y, nz).isAir()) set(nx, y, nz, Blocks.SMOOTH_STONE.getDefaultState());
                // A coping along the top, where there's room for one.
                if (top <= STREET + WALL_HEIGHT && state(nx, top + 1, nz).isAir() && natural(state(nx, top, nz))) set(nx, top, nz, Blocks.SMOOTH_STONE.getDefaultState());
            }
        }
    }

    private void fill(int[] b, int y, BlockState s) {
        for (int x = b[0]; x <= b[2]; x++) for (int z = b[1]; z <= b[3]; z++) if (!isTrack(x, z)) set(x, y, z, s);
    }

    /** The railway's own ground stays as the line has it. */
    private boolean isTrack(int x, int z) {
        String n = Registries.BLOCK.getId(state(x, STREET, z).getBlock()).toString();
        return n.startsWith("create:");
    }

    // ---------------------------------------------------------------- streets

    /** Asphalt, with the kerb ramped along both long edges the way the town's roads are. */
    private void road(int[] b, boolean alongX) {
        for (int x = b[0]; x <= b[2]; x++) {
            for (int z = b[1]; z <= b[3]; z++) {
                if (isTrack(x, z)) continue;
                BlockState s = Blocks.COBBLESTONE.getDefaultState();
                if (alongX && (z == b[1] || z == b[3])) s = kerb(z == b[1] ? Direction.SOUTH : Direction.NORTH);
                if (!alongX && (x == b[0] || x == b[2])) s = kerb(x == b[0] ? Direction.EAST : Direction.WEST);
                set(x, SURFACE, z, s);
                // The white line a block in from each kerb: the town's texture pack draws a rail as road paint.
                boolean edgeLine = alongX ? z == b[1] + 1 || z == b[3] - 1 : x == b[0] + 1 || x == b[2] - 1;
                if (edgeLine && state(x, STREET, z).isAir()) set(x, STREET, z, Blocks.RAIL.getDefaultState().with(net.minecraft.block.RailBlock.SHAPE,
                        alongX ? net.minecraft.block.enums.RailShape.EAST_WEST : net.minecraft.block.enums.RailShape.NORTH_SOUTH));
            }
        }
    }

    private static BlockState kerb(Direction towardsTheMiddle) {
        return Blocks.COBBLESTONE_STAIRS.getDefaultState().with(StairsBlock.FACING, towardsTheMiddle).with(StairsBlock.HALF, BlockHalf.BOTTOM);
    }

    /** The yellow dashes down the middle: a powered rail is the town's centre-line paint. */
    private void paint(int[] b) {
        boolean alongX = b[1] == b[3];
        BlockState dash = Blocks.POWERED_RAIL.getDefaultState().with(net.minecraft.block.PoweredRailBlock.SHAPE,
                alongX ? net.minecraft.block.enums.RailShape.EAST_WEST : net.minecraft.block.enums.RailShape.NORTH_SOUTH);
        for (int x = b[0]; x <= b[2]; x++) {
            for (int z = b[1]; z <= b[3]; z++) {
                if (state(x, SURFACE, z).isOf(Blocks.COBBLESTONE) && !isTrack(x, z) && state(x, STREET, z).isAir()) set(x, STREET, z, dash);
            }
        }
    }

    /** White bars across the road, one block on and one off along the way people walk, the same as the town's. */
    private void zebra(int[] b, boolean walkAlongZ) {
        for (int x = b[0]; x <= b[2]; x++) {
            for (int z = b[1]; z <= b[3]; z++) {
                BlockState g = state(x, SURFACE, z);
                if (isTrack(x, z) || !(g.isOf(Blocks.COBBLESTONE) || g.isOf(Blocks.COBBLESTONE_STAIRS) || g.isOf(Blocks.WHITE_CONCRETE))) continue;
                int along = walkAlongZ ? z - b[1] : x - b[0];
                if (state(x, STREET, z).getBlock() instanceof net.minecraft.block.AbstractRailBlock) set(x, STREET, z, Blocks.AIR.getDefaultState());
                set(x, SURFACE, z, along % 2 == 0 ? Blocks.QUARTZ_BLOCK.getDefaultState() : Blocks.COBBLESTONE.getDefaultState());
            }
        }
    }

    /** A gravel walk along the stream's east bank. */
    private void path(int[] b) {
        for (int x = b[0]; x <= b[2]; x++) {
            for (int z = b[1]; z <= b[3]; z++) {
                set(x, SURFACE - 1, z, Blocks.DIRT.getDefaultState());
                set(x, SURFACE, z, (hash(x, z, 5) % 7 == 0 ? Blocks.COARSE_DIRT : Blocks.GRAVEL).getDefaultState());
            }
        }
    }

    /** A narrow stream in a concrete channel, a block below the path, with a cherry now and then on the far bank. */
    private void stream(int[] b) {
        for (int z = b[1] - 1; z <= b[3] + 1; z++) {
            for (int x = b[0] - 1; x <= b[2] + 1; x++) {
                boolean bank = x == b[0] - 1 || x == b[2] + 1 || z == b[1] - 1 || z == b[3] + 1;
                for (int y = STREET; y <= STREET + 8; y++) if (natural(state(x, y, z))) set(x, y, z, Blocks.AIR.getDefaultState());
                set(x, SURFACE - 3, z, Blocks.GRAVEL.getDefaultState());
                if (bank) {
                    for (int y = SURFACE - 2; y <= SURFACE; y++) set(x, y, z, Blocks.SMOOTH_STONE.getDefaultState());
                    continue;
                }
                set(x, SURFACE - 2, z, Blocks.WATER.getDefaultState());
                set(x, SURFACE - 1, z, Blocks.WATER.getDefaultState());
                set(x, SURFACE, z, Blocks.AIR.getDefaultState());
                if (hash(x, z, 9) % 29 == 0) set(x, SURFACE - 1, z, Blocks.WATER.getDefaultState());
            }
        }
        // Cherries along the far bank.
        for (int z = b[1] + 3; z <= b[3] - 3; z += 9) tree(b[0] - 3, z, true);
    }

    // ---------------------------------------------------------------- the tunnel

    /**
     * A foot tunnel through the hill: lined in concrete, lit by panels in the ceiling, and open to the sky where the
     * hill's too low over it to roof, as a cutting between retaining walls. A face of concrete round each mouth.
     */
    private void tunnel(int[] b) {
        int cx = (b[0] + b[2]) / 2;
        boolean wasRoofed = false;
        for (int z = b[1]; z <= b[3]; z++) {
            int over = groundTop(cx, z);
            boolean roofed = over >= STREET + 5;
            for (int x = b[0] - 1; x <= b[2] + 1; x++) {
                boolean wall = x == b[0] - 1 || x == b[2] + 1;
                set(x, SURFACE - 1, z, Blocks.SMOOTH_STONE.getDefaultState());
                set(x, SURFACE, z, wall ? Blocks.SMOOTH_STONE.getDefaultState() : Blocks.BRICKS.getDefaultState());
                for (int y = STREET; y <= STREET + 3; y++) set(x, y, z, wall ? Blocks.SMOOTH_STONE.getDefaultState() : Blocks.AIR.getDefaultState());
                if (roofed) {
                    // The arch's shoulders, then the ceiling, lit every few blocks.
                    if (!wall && (x == b[0] || x == b[2])) set(x, STREET + 3, z, Blocks.SMOOTH_STONE_SLAB.getDefaultState().with(SlabBlock.TYPE, SlabType.TOP));
                    boolean lamp = !wall && z % 5 == 0 && Math.abs(x - cx) <= 0 && x != b[0] && x != b[2];
                    set(x, STREET + 4, z, lamp ? Blocks.SEA_LANTERN.getDefaultState() : Blocks.SMOOTH_STONE.getDefaultState());
                } else {
                    // A cutting: the walls stand as high as the ground beside them.
                    int side = wall ? groundTop(x, z) : STREET - 1;
                    for (int y = STREET + 4; y <= Math.max(STREET + 4, side); y++) {
                        if (wall) set(x, y, z, Blocks.SMOOTH_STONE.getDefaultState());
                        else if (natural(state(x, y, z))) set(x, y, z, Blocks.AIR.getDefaultState());
                    }
                    if (!wall) for (int y = STREET + 4; y <= CLEAR_TO; y++) if (natural(state(x, y, z))) set(x, y, z, Blocks.AIR.getDefaultState());
                    if (wall && groundTop(x, z) <= STREET + 1) {
                        // Low enough to see over: a railing along the top instead.
                        set(x, STREET, z, Blocks.SMOOTH_STONE.getDefaultState());
                        set(x, STREET + 1, z, Blocks.AIR.getDefaultState());
                        set(x, STREET + 2, z, Blocks.AIR.getDefaultState());
                        set(x, STREET + 3, z, Blocks.AIR.getDefaultState());
                    }
                }
            }
            if (roofed != wasRoofed) portal(b, roofed ? z : z - 1);
            wasRoofed = roofed;
        }
        if (wasRoofed) portal(b, b[3]);
    }

    /** The face round a mouth of the tunnel: a band of concrete over the opening, up to the hill. */
    private void portal(int[] b, int z) {
        for (int x = b[0] - 2; x <= b[2] + 2; x++) {
            for (int y = STREET; y <= STREET + 6; y++) {
                boolean opening = x >= b[0] && x <= b[2] && y <= STREET + 3;
                if (opening) continue;
                BlockState s = state(x, y, z);
                if (s.isAir() || natural(s)) set(x, y, z, Blocks.SMOOTH_STONE.getDefaultState());
            }
        }
    }

    // ---------------------------------------------------------------- green

    /** A small tree: a trunk and a rounded head of leaves, cherry or the green of the hedges. */
    private void tree(int x, int z, boolean cherry) {
        if (!state(x, STREET, z).isAir()) return;
        int h = 3 + hash(x, z, 3) % 2;
        BlockState log = (cherry ? Blocks.CHERRY_LOG : Blocks.OAK_LOG).getDefaultState();
        BlockState leaf = (cherry ? Blocks.CHERRY_LEAVES : Blocks.AZALEA_LEAVES).getDefaultState().with(LeavesBlock.PERSISTENT, true);
        for (int y = STREET; y < STREET + h; y++) set(x, y, z, log);
        int top = STREET + h;
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                for (int dy = -1; dy <= 1; dy++) {
                    int r = dx * dx + dz * dz + dy * dy * 2;
                    if (r > 5 || r == 5 && hash(x + dx, z + dz, top + dy) % 2 == 0) continue;
                    int lx = x + dx, ly = top + dy, lz = z + dz;
                    if (state(lx, ly, lz).isAir()) set(lx, ly, lz, leaf);
                }
            }
        }
        set(x, top - 1, z, log);
    }

    /** Grass and cherries between the street and the railway, with a fence along the line. */
    private void green(int[] b) {
        for (int z = b[1]; z <= b[3]; z++) {
            set(b[2], STREET, z, Blocks.DARK_OAK_FENCE.getDefaultState().with(net.minecraft.block.FenceBlock.NORTH, z > b[1]).with(net.minecraft.block.FenceBlock.SOUTH, z < b[3]));
        }
        int mid = (b[0] + b[2]) / 2;
        for (int z = b[1] + 3; z <= b[3] - 2; z += 7) tree(mid, z, hash(mid, z, 1) % 3 != 0);
        for (int x = b[0]; x < b[2]; x++) {
            for (int z = b[1]; z <= b[3]; z++) {
                if (state(x, STREET, z).isAir() && hash(x, z, 21) % 9 == 0) set(x, STREET, z, Blocks.GRASS.getDefaultState());
            }
        }
    }

    /** A little park: a lawn with a gravel walk round it, a sandpit, benches, cherries and a hedge. */
    private void park(int[] b) {
        for (int x = b[0]; x <= b[2]; x++) {
            for (int z = b[1]; z <= b[3]; z++) {
                boolean edge = x == b[0] || x == b[2] || z == b[1] || z == b[3];
                boolean walk = x == b[0] + 2 || x == b[2] - 2 || z == b[1] + 2 || z == b[3] - 2;
                if (edge) {
                    set(x, STREET, z, Blocks.AZALEA_LEAVES.getDefaultState().with(LeavesBlock.PERSISTENT, true));
                } else if (walk) {
                    set(x, SURFACE, z, Blocks.GRAVEL.getDefaultState());
                }
            }
        }
        // The way in, from the square.
        int gz = (b[1] + b[3]) / 2;
        for (int z = gz - 1; z <= gz + 1; z++) {
            set(b[2], STREET, z, Blocks.AIR.getDefaultState());
            set(b[2], SURFACE, z, Blocks.GRAVEL.getDefaultState());
            set(b[2] - 1, SURFACE, z, Blocks.GRAVEL.getDefaultState());
        }
        // A sandpit in the middle with a concrete edge.
        int cx = (b[0] + b[2]) / 2, cz = (b[1] + b[3]) / 2;
        for (int x = cx - 2; x <= cx + 2; x++) {
            for (int z = cz - 2; z <= cz + 2; z++) {
                boolean rim = Math.abs(x - cx) == 2 || Math.abs(z - cz) == 2;
                set(x, SURFACE, z, (rim ? Blocks.SMOOTH_STONE : Blocks.SAND).getDefaultState());
            }
        }
        // Benches along the walk, cherries in the corners.
        for (int x = b[0] + 4; x <= b[2] - 4; x += 4) {
            set(x, STREET, b[1] + 1, Blocks.SPRUCE_STAIRS.getDefaultState().with(StairsBlock.FACING, Direction.NORTH));
            set(x, STREET, b[3] - 1, Blocks.SPRUCE_STAIRS.getDefaultState().with(StairsBlock.FACING, Direction.SOUTH));
        }
        tree(b[0] + 4, b[1] + 4, true);
        tree(b[2] - 4, b[1] + 4, true);
        tree(b[0] + 4, b[3] - 4, true);
        tree(b[2] - 4, b[3] - 4, false);
    }

    // ---------------------------------------------------------------- houses

    /** Finishes: ground-floor wall, upper wall, the band between, corner posts. */
    private static final Block[][] STYLES = {
            {Blocks.DARK_OAK_PLANKS, Blocks.WHITE_CONCRETE, Blocks.DARK_OAK_PLANKS, Blocks.DARK_OAK_LOG},
            {Blocks.WHITE_TERRACOTTA, Blocks.WHITE_TERRACOTTA, Blocks.LIGHT_GRAY_CONCRETE, Blocks.WHITE_TERRACOTTA},
            {Blocks.LIGHT_GRAY_CONCRETE, Blocks.LIGHT_GRAY_CONCRETE, Blocks.WHITE_CONCRETE, Blocks.LIGHT_GRAY_CONCRETE},
            {Blocks.MUD_BRICKS, Blocks.WHITE_CONCRETE, Blocks.WHITE_CONCRETE, Blocks.MUD_BRICKS},
            {Blocks.CALCITE, Blocks.CALCITE, Blocks.DARK_OAK_PLANKS, Blocks.DARK_OAK_LOG},
            {Blocks.DARK_OAK_PLANKS, Blocks.CALCITE, Blocks.DARK_OAK_PLANKS, Blocks.DARK_OAK_LOG},
            {Blocks.PACKED_MUD, Blocks.WHITE_CONCRETE, Blocks.BROWN_TERRACOTTA, Blocks.PACKED_MUD},
            {Blocks.LIGHT_GRAY_TERRACOTTA, Blocks.WHITE_CONCRETE, Blocks.LIGHT_GRAY_TERRACOTTA, Blocks.LIGHT_GRAY_TERRACOTTA},
    };

    /** A house's frame of reference: u along the street from one side, v back from the front of the lot. */
    private record Lot(int x1, int z1, int x2, int z2, Direction front) {
        int width() {
            return front.getAxis() == Direction.Axis.Z ? x2 - x1 + 1 : z2 - z1 + 1;
        }

        int depth() {
            return front.getAxis() == Direction.Axis.Z ? z2 - z1 + 1 : x2 - x1 + 1;
        }

        int x(int u, int v) {
            return switch (front) {
                case SOUTH -> x1 + u;
                case NORTH -> x2 - u;
                case EAST -> x2 - v;
                default -> x1 + v;
            };
        }

        int z(int u, int v) {
            return switch (front) {
                case SOUTH -> z2 - v;
                case NORTH -> z1 + v;
                case EAST -> z1 + u;
                default -> z2 - u;
            };
        }

        /** The way u counts up, as a direction in the world. */
        Direction along() {
            return switch (front) {
                case SOUTH -> Direction.EAST;
                case NORTH -> Direction.WEST;
                case EAST -> Direction.SOUTH;
                default -> Direction.NORTH;
            };
        }
    }

    private void put(Lot lot, int u, int y, int v, BlockState s) {
        set(lot.x(u, v), y, lot.z(u, v), s);
    }

    private BlockState at(Lot lot, int u, int y, int v) {
        return state(lot.x(u, v), y, lot.z(u, v));
    }

    /** A way through whatever stands there at head height (a railing, a hedge), paved, the ends of what's cut tidied up. */
    private void open(int[] b) {
        for (int x = b[0]; x <= b[2]; x++) {
            for (int z = b[1]; z <= b[3]; z++) {
                set(x, SURFACE, z, Blocks.BRICKS.getDefaultState());
                for (int y = STREET; y <= STREET + 3; y++) set(x, y, z, Blocks.AIR.getDefaultState());
            }
        }
        for (int x = b[0] - 1; x <= b[2] + 1; x++) {
            for (int z = b[1] - 1; z <= b[3] + 1; z++) {
                for (int y = STREET; y <= STREET + 3; y++) {
                    BlockPos p = new BlockPos(x, y, z);
                    BlockState s = world.getBlockState(p), joined = Block.postProcessState(s, world, p);
                    if (joined != s) world.setBlockState(p, joined, FLAGS);
                }
            }
        }
    }

    private static final Block[] BEDS = {Blocks.LIGHT_BLUE_BED, Blocks.WHITE_BED, Blocks.PINK_BED, Blocks.GRAY_BED, Blocks.GREEN_BED, Blocks.YELLOW_BED};

    /** Somebody's bed, against the back wall downstairs: the town's list of homes has it as theirs. */
    private void bed(int hx, int hz, int fx, int fz) {
        if (com.kokuhaku.game.Railway.nearTrack(hx, hz, RAIL_ROOM + 3)) return;
        Direction facing = Direction.fromVector(Integer.signum(hx - fx), 0, Integer.signum(hz - fz));
        if (facing == null) return;
        BlockState bed = BEDS[hash(hx, hz, 9) % BEDS.length].getDefaultState().with(net.minecraft.block.BedBlock.FACING, facing);
        set(fx, STREET, fz, bed.with(net.minecraft.block.BedBlock.PART, net.minecraft.block.enums.BedPart.FOOT));
        set(hx, STREET, hz, bed.with(net.minecraft.block.BedBlock.PART, net.minecraft.block.enums.BedPart.HEAD));
    }

    /** Whether the railway's way, cleared through whatever's on it once the line's laid, crosses any of a lot. */
    private static boolean onTheLine(int[] b) {
        for (int x = b[0]; x <= b[2]; x++) for (int z = b[1]; z <= b[3]; z++) if (com.kokuhaku.game.Railway.nearTrack(x, z, RAIL_ROOM)) return true;
        return false;
    }

    /** A lot the line runs through: no house, only grass, and a fence along the line where the cutting starts. */
    private void trackside(int[] b) {
        BlockState fence = Blocks.DARK_OAK_FENCE.getDefaultState();
        for (int x = b[0]; x <= b[2]; x++) {
            for (int z = b[1]; z <= b[3]; z++) {
                set(x, SURFACE, z, Blocks.GRASS_BLOCK.getDefaultState());
                if (com.kokuhaku.game.Railway.nearTrack(x, z, RAIL_ROOM)) continue;
                boolean edge = com.kokuhaku.game.Railway.nearTrack(x, z + 1, RAIL_ROOM) || com.kokuhaku.game.Railway.nearTrack(x, z - 1, RAIL_ROOM);
                if (edge) set(x, STREET, z, fence.with(net.minecraft.block.FenceBlock.EAST, x < b[2]).with(net.minecraft.block.FenceBlock.WEST, x > b[0]));
                else if (hash(x, z, 23) % 5 == 0) set(x, STREET, z, (hash(x, z, 24) % 3 == 0 ? Blocks.OXEYE_DAISY : Blocks.GRASS).getDefaultState());
            }
        }
    }

    private void house(int[] b, Direction front, int yard, int depth, int seed) {
        Lot lot = new Lot(b[0], b[1], b[2], b[3], front);
        // Left as hillside: the lot wasn't levelled.
        if (!levelled.contains(key(b[0], b[1])) || !levelled.contains(key(b[2], b[3]))) return;
        // The line along the shore came after these streets were laid out: where it runs through a lot, no house.
        if (onTheLine(b)) {
            trackside(b);
            return;
        }
        houses++;
        int w = lot.width();
        Block[] style = STYLES[seed % STYLES.length];
        boolean shoji = style[0] == Blocks.DARK_OAK_PLANKS && (seed >> 4) % 2 == 0;
        boolean balcony = (seed >> 5) % 3 != 0;
        boolean gable = (seed >> 7) % 2 == 0;
        int colour = (seed >> 9) % 10 < 6 ? 0 : (seed >> 9) % 10 < 8 ? 1 : 2;
        int fence = (seed >> 11) % 3;
        // The house: from v0 at the front to v1 at the back, across the lot.
        int v0 = yard, v1 = yard + depth - 1, u0 = 0, u1 = w - 1;
        int door = (seed >> 12) % 2 == 0 ? 1 : w - 3;
        // The garden: grass, a stone path from the gate to the step.
        for (int u = 0; u < w; u++) for (int v = 0; v < lot.depth(); v++) put(lot, u, SURFACE, v, Blocks.GRASS_BLOCK.getDefaultState());
        for (int v = 0; v < v0; v++) {
            put(lot, door, SURFACE, v, Blocks.SMOOTH_STONE.getDefaultState());
            put(lot, door + 1, SURFACE, v, Blocks.SMOOTH_STONE.getDefaultState());
        }
        // Along the front: a block wall with a coping, a hedge, or a low fence, with the gate gap at the path.
        for (int u = 0; u < w; u++) {
            if (u == door || u == door + 1) continue;
            switch (fence) {
                case 0 -> {
                    put(lot, u, STREET, 0, Blocks.SMOOTH_STONE.getDefaultState());
                    put(lot, u, STREET + 1, 0, Blocks.SMOOTH_STONE_SLAB.getDefaultState());
                }
                case 1 -> {
                    put(lot, u, STREET, 0, Blocks.AZALEA_LEAVES.getDefaultState().with(LeavesBlock.PERSISTENT, true));
                    if (hash(u, seed, 4) % 3 == 0) put(lot, u, STREET + 1, 0, Blocks.FLOWERING_AZALEA_LEAVES.getDefaultState().with(LeavesBlock.PERSISTENT, true));
                }
                default -> put(lot, u, STREET, 0, Blocks.SMOOTH_STONE_SLAB.getDefaultState());
            }
        }
        // A shrub or two in the garden, away from the path.
        if (v0 >= 2) {
            int u = door <= 1 ? w - 2 : 1;
            put(lot, u, STREET, 1, ((seed >> 13) % 2 == 0 ? Blocks.FLOWERING_AZALEA : Blocks.AZALEA).getDefaultState());
        }
        int b0 = STREET, floor2 = STREET + 4, top = STREET + 8;
        for (int u = u0; u <= u1; u++) {
            for (int v = v0; v <= v1; v++) {
                boolean edge = u == u0 || u == u1 || v == v0 || v == v1;
                boolean corner = (u == u0 || u == u1) && (v == v0 || v == v1);
                put(lot, u, SURFACE, v, Blocks.DARK_OAK_PLANKS.getDefaultState());
                for (int y = b0; y <= top; y++) {
                    BlockState s;
                    if (y == floor2 || y == top) s = edge ? style[2].getDefaultState() : (y == top ? Blocks.LIGHT_GRAY_CONCRETE : Blocks.DARK_OAK_PLANKS).getDefaultState();
                    else if (!edge) s = Blocks.AIR.getDefaultState();
                    else if (corner) s = style[3].getDefaultState();
                    else s = (y < floor2 ? style[0] : style[1]).getDefaultState();
                    put(lot, u, y, v, s);
                }
                if (!edge && (u == (u0 + u1) / 2) && (v == (v0 + v1) / 2)) {
                    // Somebody's in: a light on, each floor.
                    put(lot, u, floor2 - 1, v, Blocks.LIGHT.getDefaultState().with(net.minecraft.block.LightBlock.LEVEL_15, 10));
                    put(lot, u, top - 1, v, Blocks.LIGHT.getDefaultState().with(net.minecraft.block.LightBlock.LEVEL_15, 10));
                }
            }
        }
        Direction along = lot.along(), out = front;
        // Windows: black glass two wide, or shoji on the old-fashioned ground floors.
        BlockState pane = Blocks.GLASS_PANE.getDefaultState().with(paneSide(along), true).with(paneSide(along.getOpposite()), true);
        int frontWin = door <= 1 ? w - 4 : 1;
        for (int du = 0; du < 2; du++) {
            for (int y = b0 + 1; y <= b0 + 2; y++) put(lot, frontWin + du, y, v0, shoji ? Blocks.TERRACOTTA.getDefaultState() : pane);
        }
        // Upstairs at the front: two windows, or a glass door out onto the balcony.
        for (int u = 1; u <= u1 - 1; u++) {
            boolean glass = balcony ? (u >= 2 && u <= 3) || (u >= u1 - 3 && u <= u1 - 2) : (u >= 1 && u <= 2) || (u >= u1 - 2 && u <= u1 - 1);
            if (!glass) continue;
            for (int y = floor2 + 1; y <= floor2 + 2; y++) put(lot, u, y, v0, pane);
        }
        // The sides and back, a window on each floor.
        BlockState sidePane = Blocks.GLASS_PANE.getDefaultState().with(paneSide(out), true).with(paneSide(out.getOpposite()), true);
        int vm = (v0 + v1) / 2;
        for (int u : new int[]{u0, u1}) {
            for (int y : new int[]{b0 + 1, b0 + 2, floor2 + 1, floor2 + 2}) put(lot, u, y, vm, sidePane);
            if (v1 - v0 >= 7) for (int y : new int[]{floor2 + 1, floor2 + 2}) put(lot, u, y, vm + 2, sidePane);
        }
        for (int y : new int[]{b0 + 1, floor2 + 1, floor2 + 2}) {
            put(lot, w / 2, y, v1, pane);
            put(lot, w / 2 - 1, y, v1, pane);
        }
        // The front door, and a little tiled roof over it.
        Direction in = out.getOpposite();
        BlockState lower = Blocks.DARK_OAK_DOOR.getDefaultState().with(DoorBlock.FACING, in).with(DoorBlock.HINGE, DoorHinge.LEFT).with(DoorBlock.HALF, DoubleBlockHalf.LOWER);
        put(lot, door, b0, v0, lower);
        put(lot, door, b0 + 1, v0, lower.with(DoorBlock.HALF, DoubleBlockHalf.UPPER));
        // Beside the door, a frosted panel to light the hall.
        put(lot, door + 1, b0, v0, style[0] == Blocks.DARK_OAK_PLANKS ? Blocks.DARK_OAK_PLANKS.getDefaultState() : style[0].getDefaultState());
        put(lot, door + 1, b0 + 1, v0, Blocks.WHITE_STAINED_GLASS_PANE.getDefaultState().with(paneSide(along), true).with(paneSide(along.getOpposite()), true));
        // The doorstep's flush with the path: a step up would shut the door off from the street for anyone working out which way is out.
        put(lot, door, SURFACE, v0 - 1, Blocks.SMOOTH_STONE.getDefaultState());
        put(lot, door + 1, SURFACE, v0 - 1, Blocks.SMOOTH_STONE.getDefaultState());
        for (int du = -1; du <= 2; du++) put(lot, door + du, b0 + 2, v0 - 1, HouseBlocks.of(HouseBlocks.PORCH_ROOF, out, seed % 2));
        // The balcony: a slab floor over the front door's side of the house, railings round it.
        if (balcony && v0 >= 2) {
            for (int u = 1; u <= u1 - 1; u++) {
                put(lot, u, floor2, v0 - 1, Blocks.SMOOTH_STONE_SLAB.getDefaultState().with(SlabBlock.TYPE, SlabType.TOP));
                boolean end = u == 1 || u == u1 - 1;
                BlockState rail = Blocks.IRON_BARS.getDefaultState().with(paneSide(along), u < u1 - 1).with(paneSide(along.getOpposite()), u > 1);
                if (end) rail = rail.with(paneSide(in), true);
                put(lot, u, floor2 + 1, v0 - 1, rail);
            }
        }
        roof(lot, u0, u1, v0, v1, top, gable, colour, style[1]);
    }

    /** A storey of the flats, floor to floor. */
    private static final int FLAT_STOREY = 3, BAY = 4;

    /**
     * A block of flats, the mid-rise kind at the edge of any Japanese town: white render, a balcony along every
     * floor at the front behind a frosted glass screen, a concrete fin between each flat's balcony, sliding windows
     * full width behind, the stair tower at one end in glass, an open corridor along the back, and a flat roof with
     * a parapet. The ground floor has the entrance with its glass doors, under a canopy.
     */
    private void flats(int[] b, Direction front, int storeys) {
        Lot lot = new Lot(b[0], b[1], b[2], b[3], front);
        if (!levelled.contains(key(b[0], b[1])) || !levelled.contains(key(b[2], b[3]))) return;
        int w = lot.width(), d = lot.depth();
        // The building stands back a row from the front: that row is the balconies.
        int v0 = 1, v1 = d - 2, u0 = 0, u1 = w - 1, top = STREET + storeys * FLAT_STOREY, stair = u1 - 1;
        Direction along = lot.along(), out = front, in = front.getOpposite();
        BlockState wall = Blocks.WHITE_CONCRETE.getDefaultState(), band = Blocks.SMOOTH_STONE.getDefaultState(),
                fin = Blocks.LIGHT_GRAY_CONCRETE.getDefaultState(), floor = Blocks.SMOOTH_STONE.getDefaultState();
        BlockState pane = Blocks.GLASS_PANE.getDefaultState().with(paneSide(along), true).with(paneSide(along.getOpposite()), true);
        BlockState frosted = Blocks.WHITE_STAINED_GLASS_PANE.getDefaultState().with(paneSide(along), true).with(paneSide(along.getOpposite()), true);
        BlockState sidePane = Blocks.GLASS_PANE.getDefaultState().with(paneSide(out), true).with(paneSide(in), true);
        for (int u = 0; u < w; u++) for (int v = 0; v < d; v++) put(lot, u, SURFACE, v, Blocks.GRASS_BLOCK.getDefaultState());
        // The shell, floor by floor.
        for (int u = u0; u <= u1; u++) {
            for (int v = v0; v <= v1; v++) {
                boolean edge = u == u0 || u == u1 || v == v0 || v == v1;
                put(lot, u, SURFACE, v, floor);
                for (int y = STREET; y <= top; y++) {
                    int k = (y - STREET) % FLAT_STOREY;
                    BlockState s;
                    if (y == top) s = edge ? band : Blocks.LIGHT_GRAY_CONCRETE.getDefaultState();
                    else if (k == FLAT_STOREY - 1 && y > STREET) s = edge ? band : floor;
                    else if (!edge) s = Blocks.AIR.getDefaultState();
                    else s = wall;
                    put(lot, u, y, v, s);
                }
                if (!edge && (u - u0) % BAY == 2 && v == (v0 + v1) / 2) {
                    for (int f = 0; f < storeys; f++) if ((u * 7 + f * 3) % 5 != 0) put(lot, u, STREET + f * FLAT_STOREY + 1, v, Blocks.LIGHT.getDefaultState().with(net.minecraft.block.LightBlock.LEVEL_15, 10));
                }
            }
        }
        for (int u = u0 + 1; u < stair - 1; u++) put(lot, u, top, v0 - 1, band);
        // The parapet round the roof.
        for (int u = u0; u <= u1; u++) for (int v = v0; v <= v1; v++) {
            if (u == u0 || u == u1 || v == v0 || v == v1) put(lot, u, top + 1, v, Blocks.SMOOTH_STONE_SLAB.getDefaultState());
        }
        // The stair tower at the far end: glass up the front, its own door at the bottom.
        for (int f = 0; f < storeys; f++) {
            int y0 = STREET + f * FLAT_STOREY;
            // Front: each flat's balcony, its sliding windows, and a fin between it and the next.
            for (int u = u0 + 1; u <= u1 - 1; u++) {
                boolean finHere = (u - u0) % BAY == 0;
                if (u >= stair - 1) {
                    // The stair tower: glass the height of it.
                    for (int y = y0; y < y0 + 2; y++) put(lot, u, y, v0, u == stair - 1 ? wall : pane);
                    continue;
                }
                if (f == 0 && u <= 4) continue;
                if (!finHere) for (int y = y0; y < y0 + 2; y++) put(lot, u, y, v0, pane);
                // The balcony out front: its floor, a frosted screen along it, and the fin between flats.
                if (f > 0) {
                    put(lot, u, y0 - 1, v0 - 1, band);
                    put(lot, u, y0, v0 - 1, finHere ? fin : frosted);
                    if (finHere) put(lot, u, y0 + 1, v0 - 1, fin);
                }
            }
            // The back: a small window for each flat's kitchen, and its door off the corridor.
            for (int u = u0 + 1; u <= u1 - 1; u++) {
                int bay = (u - u0) % BAY;
                if (u >= stair - 1) continue;
                if (bay == 1) {
                    BlockState door = Blocks.IRON_DOOR.getDefaultState().with(DoorBlock.FACING, front).with(DoorBlock.HALF, DoubleBlockHalf.LOWER);
                    put(lot, u, y0, v1, door);
                    put(lot, u, y0 + 1, v1, door.with(DoorBlock.HALF, DoubleBlockHalf.UPPER));
                } else if (bay == 3) {
                    put(lot, u, y0 + 1, v1, frosted);
                }
                // The corridor along the back, a walkway with a solid parapet.
                if (f > 0) {
                    put(lot, u, y0 - 1, v1 + 1, Blocks.SMOOTH_STONE_SLAB.getDefaultState().with(SlabBlock.TYPE, SlabType.TOP));
                    put(lot, u, y0, v1 + 1, Blocks.SMOOTH_STONE_SLAB.getDefaultState());
                }
            }
            // The ends: a window each floor.
            for (int u : new int[]{u0, u1}) put(lot, u, y0 + 1, (v0 + v1) / 2, sidePane);
        }
        // The entrance on the ground floor at the front, under a canopy: glass doors, and the block's name.
        for (int u = 1; u <= 4; u++) {
            for (int y = STREET; y < STREET + 2; y++) put(lot, u, y, v0, u == 2 || u == 3 ? Blocks.AIR.getDefaultState() : pane);
            put(lot, u, STREET + 2, v0 - 1, Blocks.SMOOTH_STONE_SLAB.getDefaultState().with(SlabBlock.TYPE, SlabType.TOP));
            put(lot, u, SURFACE, v0 - 1, Blocks.SMOOTH_STONE.getDefaultState());
            put(lot, u, SURFACE, v0, Blocks.SMOOTH_STONE.getDefaultState());
        }
        BlockState glassDoor = Blocks.IRON_DOOR.getDefaultState().with(DoorBlock.FACING, in).with(DoorBlock.HALF, DoubleBlockHalf.LOWER);
        put(lot, 2, STREET, v0, glassDoor.with(DoorBlock.HINGE, DoorHinge.LEFT));
        put(lot, 2, STREET + 1, v0, glassDoor.with(DoorBlock.HINGE, DoorHinge.LEFT).with(DoorBlock.HALF, DoubleBlockHalf.UPPER));
        put(lot, 3, STREET, v0, glassDoor.with(DoorBlock.HINGE, DoorHinge.RIGHT));
        put(lot, 3, STREET + 1, v0, glassDoor.with(DoorBlock.HINGE, DoorHinge.RIGHT).with(DoorBlock.HALF, DoubleBlockHalf.UPPER));
        // On the roof: the water tank on its stand, and the lift motor room.
        for (int du = 0; du < 3; du++) for (int dv = 0; dv < 3; dv++) {
            put(lot, u1 - 3 + du, top + 1, v0 + 1 + dv, Blocks.LIGHT_GRAY_CONCRETE.getDefaultState());
            put(lot, u1 - 3 + du, top + 2, v0 + 1 + dv, Blocks.LIGHT_GRAY_CONCRETE.getDefaultState());
        }
        put(lot, 4, top + 1, v1 - 2, Blocks.IRON_BARS.getDefaultState());
        put(lot, 5, top + 1, v1 - 2, Blocks.IRON_BARS.getDefaultState());
        put(lot, 4, top + 2, v1 - 2, Blocks.WHITE_TERRACOTTA.getDefaultState());
        put(lot, 5, top + 2, v1 - 2, Blocks.WHITE_TERRACOTTA.getDefaultState());
        houses++;
    }

    private static net.minecraft.state.property.BooleanProperty paneSide(Direction d) {
        return switch (d) {
            case NORTH -> PaneBlock.NORTH;
            case SOUTH -> PaneBlock.SOUTH;
            case EAST -> PaneBlock.EAST;
            default -> PaneBlock.WEST;
        };
    }

    /**
     * A kawara roof over the house, the way the house pass puts them up: eaves a block out past the walls, courses
     * rising half a block at a time to a ridge of round tiles. Hipped, or gabled across the short way with the ends
     * walled up in the upper storey's finish.
     */
    private void roof(Lot lot, int u0, int u1, int v0, int v1, int base, boolean gable, int colour, Block gableWall) {
        Map<Long, Integer> level = new HashMap<>();
        Map<Long, Direction> down = new HashMap<>();
        int eu0 = u0 - 1, eu1 = u1 + 1, ev0 = v0 - 1, ev1 = v1 + 1;
        boolean acrossV = (u1 - u0) >= (v1 - v0); // the ridge runs along u when the house is wider than deep
        for (int u = eu0; u <= eu1; u++) {
            for (int v = ev0; v <= ev1; v++) {
                int toFront = v - ev0, toBack = ev1 - v, toLeft = u - eu0, toRight = eu1 - u;
                int best = Integer.MAX_VALUE;
                Direction way = lot.front;
                int[] dist = gable ? (acrossV ? new int[]{toFront, toBack} : new int[]{toLeft, toRight}) : new int[]{toFront, toBack, toLeft, toRight};
                Direction[] dirs = gable ? (acrossV ? new Direction[]{lot.front, lot.front.getOpposite()} : new Direction[]{lot.along().getOpposite(), lot.along()})
                        : new Direction[]{lot.front, lot.front.getOpposite(), lot.along().getOpposite(), lot.along()};
                for (int i = 0; i < dist.length; i++) {
                    if (dist[i] + 1 < best) {
                        best = dist[i] + 1;
                        way = dirs[i];
                    }
                }
                long k = key(lot.x(u, v), lot.z(u, v));
                level.put(k, best);
                down.put(k, way);
            }
        }
        for (int u = eu0; u <= eu1; u++) {
            for (int v = ev0; v <= ev1; v++) {
                long k = key(lot.x(u, v), lot.z(u, v));
                int lv = level.get(k);
                int y = base + 1 + (lv - 1) / 2;
                int shape = lv == 1 ? 2 : (lv - 1) % 2 == 0 ? 0 : 1;
                boolean inside = u >= u0 && u <= u1 && v >= v0 && v <= v1;
                boolean end = gable && inside && (acrossV ? u == u0 || u == u1 : v == v0 || v == v1);
                if (inside) {
                    for (int f = base + 1; f < y; f++) put(lot, u, f, v, end ? gableWall.getDefaultState() : HouseBlocks.kawara(down.get(k), colour, 1));
                }
                if (at(lot, u, y, v).isAir() || natural(at(lot, u, y, v))) put(lot, u, y, v, HouseBlocks.kawara(down.get(k), colour, shape));
            }
        }
        // Ridge tiles along the top.
        for (int u = eu0; u <= eu1; u++) {
            for (int v = ev0; v <= ev1; v++) {
                long k = key(lot.x(u, v), lot.z(u, v));
                int lv = level.get(k);
                if (lv < 3) continue;
                boolean crest = true, alongX = false;
                for (Direction d : Direction.Type.HORIZONTAL) {
                    int n = level.getOrDefault(key(lot.x(u, v) + d.getOffsetX(), lot.z(u, v) + d.getOffsetZ()), 0);
                    if (n > lv) crest = false;
                    if (n == lv && d.getAxis() == Direction.Axis.X) alongX = true;
                }
                if (!crest) continue;
                int y = base + 1 + (lv - 1) / 2;
                boolean low = (lv - 1) % 2 == 0;
                if (at(lot, u, y + 1, v).isAir()) put(lot, u, y + 1, v, HouseBlocks.ridge(alongX ? Direction.Axis.X : Direction.Axis.Z, colour, low));
            }
        }
    }
}
