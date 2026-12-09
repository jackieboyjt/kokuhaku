package com.kokuhaku.world.town;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.block.SchoolBlocks;
import com.kokuhaku.block.StreetBlocks;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.DoorBlock;
import net.minecraft.block.LadderBlock;
import net.minecraft.block.SlabBlock;
import net.minecraft.block.enums.SlabType;
import net.minecraft.registry.Registries;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Chinetsu High, fitted out in place when a run's town is built. The map gives the building, its rooms, its desks
 * and its corridors; this gives it what a real school has on its walls and its roof. In every classroom a proper green
 * board with its chalk tray (last lesson's notes still on it, the date and the day's monitors down the side), a clock
 * over it and the speaker in the corner, and noticeboards on the back wall. In the corridors a plate standing out
 * over every door with the room's name on it, more noticeboards, and the red hydrant box and an extinguisher on each
 * floor. Outside, the school's name in bronze letters over the entrance canopy, downpipes in the corners of the
 * walls, a fibreglass water tank on its stand on the roof, two flags at the front, and at the gate stone pillars with
 * the name plate and the sliding gate rolled back along the fence.
 *
 * Nothing here moves a wall, a door, a stair, a floor or a seat. Everything on a wall has no collision, and nothing
 * is put where somebody walks: each piece goes in only where its cell is empty, it has a wall to hang on, and no
 * waypoint is close.
 */
final class SchoolBuilder {
    private static final int FLAGS = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;
    /** The ground floor and the upper floor, as the level people stand at. */
    private static final int[] FLOORS = {25, 32};
    /** The corridor's two walls, between the two rows of classrooms. */
    private static final int WEST_WALL = -594, EAST_WALL = -587;
    /** The school's corridors run north to south between these. */
    private static final int HALL_NORTH = -93, HALL_SOUTH = -20;
    /** The entrance hall, round the shoe lockers. */
    private static final int FOYER_X1 = -608, FOYER_X2 = -595, FOYER_Z1 = -93, FOYER_Z2 = -72;
    /** Columns in the corners of the walls where a downpipe runs down from the roof: x, z, and the way it faces out. */
    private static final int[][] DOWNPIPES = {{-608, -56, 0}, {-608, -40, 0}, {-608, -24, 0}, {-609, -71, 0}, {-609, -93, 0},
            {-572, -56, 1}, {-572, -40, 1}, {-572, -25, 1}, {-571, -71, 1}, {-571, -93, 1}};
    /** The top of the downpipes, under the parapet. */
    private static final int GUTTER = 40;
    /** The name stands on the entrance canopy, reading north to south as you face the school. */
    private static final int NAME_X = -611, NAME_Y = 30, NAME_Z = -85;
    /** The roof people walk on, and the water tank's corner on it. */
    private static final int ROOF = 42, TANK_X = -604, TANK_Z = -63;
    /** How tall the flagpoles are. */
    private static final int POLE = 11;
    /** The gate in the front fence, from the street. */
    private static final int GATE_X = -637, GATE_NORTH = -88, GATE_SOUTH = -78, GATE_Y = 23;

    private final ServerWorld world;
    private final Town town;
    private final BlockPos.Mutable cursor = new BlockPos.Mutable();
    /** Every waypoint, by column, with the level it's at. */
    private final Map<Long, Set<Integer>> nodes = new HashMap<>();
    private final Map<String, Integer> placed = new HashMap<>();

    private SchoolBuilder(ServerWorld world, Town town) {
        this.world = world;
        this.town = town;
        for (int n = 0; n < town.graph.size(); n++) {
            BlockPos p = town.graph.pos(n);
            nodes.computeIfAbsent(column(p.getX(), p.getZ()), k -> new HashSet<>()).add(p.getY());
        }
    }

    static void build(ServerWorld world, Town town) {
        long started = System.currentTimeMillis();
        SchoolBuilder b = new SchoolBuilder(world, town);
        b.classrooms();
        b.corridors();
        b.foyer();
        b.downpipes();
        b.name();
        b.waterTank();
        b.flags();
        b.gate();
        Kokuhaku.LOG.info("School fitted out in {} ms: {}", System.currentTimeMillis() - started, b.placed);
    }

    // ---------------------------------------------------------------- inside

    /** The board, the clock and the speaker at the front of every classroom, and noticeboards at the back. */
    private void classrooms() {
        for (Map.Entry<String, Town.Room> e : town.rooms.entrySet()) {
            Town.Room r = e.getValue();
            int number = Integer.parseInt(e.getKey());
            int y = r.y(), wall = r.z1(), face = wall + 1;
            // The old board is painted into the front wall: the new one goes over it, the same width.
            int left = Integer.MAX_VALUE, right = Integer.MIN_VALUE;
            for (int x = r.x1() - 1; x <= r.x2() + 1; x++) {
                if (isTerracotta(get(x, y + 1, wall))) {
                    left = Math.min(left, x);
                    right = Math.max(right, x);
                }
            }
            if (left > right) continue;
            int n = right - left + 1;
            for (int i = 0; i < n; i++) {
                int column = i == 0 ? 0 : i == n - 1 ? SchoolBlocks.BOARD_WIDTH - 1 : 1 + (i - 1) % (SchoolBlocks.BOARD_WIDTH - 2);
                for (int row = 0; row < 3; row++) {
                    // Facing south, the viewer's left is west, so the first column is the lowest x.
                    put(left + i, y + 1 + row, face, SchoolBlocks.board(Direction.SOUTH, column, row), "board", Direction.SOUTH);
                }
            }
            int middle = left + n / 2;
            put(middle, y + 4, face, SchoolBlocks.facing(SchoolBlocks.CLOCK, Direction.SOUTH), "clock", Direction.SOUTH);
            for (int x : new int[]{r.x2(), r.x1()}) {
                if (put(x, y + 4, face, SchoolBlocks.facing(SchoolBlocks.SPEAKER, Direction.SOUTH), "speaker", Direction.SOUTH)) break;
            }
            // The back wall, over the cubbies: two boards side by side where there's clear wall.
            int back = r.z2() + 1, mid = (r.x1() + r.x2()) / 2;
            int boards = 0;
            for (int dx = 0; dx <= 4 && boards < 2; dx++) {
                for (int x : new int[]{mid - dx, mid + dx + 1}) {
                    if (boards < 2 && air(x, y + 1, back) && put(x, y + 2, back, SchoolBlocks.numbered(SchoolBlocks.NOTICES, Direction.NORTH, (number + boards) % 4), "notices", Direction.NORTH)) boards++;
                }
            }
        }
    }

    /** Plates over the classroom doors, noticeboards between them, and the fire hydrant and extinguisher on each floor. */
    private void corridors() {
        for (Map.Entry<String, Town.Room> e : town.rooms.entrySet()) {
            Town.Room r = e.getValue();
            boolean west = r.x2() < WEST_WALL;
            int wall = west ? WEST_WALL : EAST_WALL, hall = west ? wall + 1 : wall - 1;
            Direction out = west ? Direction.EAST : Direction.WEST;
            int door = Integer.MAX_VALUE;
            for (int z = r.z1(); z <= r.z2(); z++) if (get(wall, r.y(), z).getBlock() instanceof DoorBlock) door = Math.min(door, z);
            if (door != Integer.MAX_VALUE) put(hall, r.y() + 3, door - 1, SchoolBlocks.numbered(SchoolBlocks.ROOM_PLATE, out, Integer.parseInt(e.getKey()) - 1), "plate", out);
        }
        int sheet = 0;
        for (int y : FLOORS) {
            for (int wall : new int[]{WEST_WALL, EAST_WALL}) {
                boolean west = wall == WEST_WALL;
                int hall = west ? wall + 1 : wall - 1;
                Direction out = west ? Direction.EAST : Direction.WEST;
                // Pairs of boards on each clear stretch of wall, at eye height, a stride apart.
                int run = 0;
                for (int z = HALL_NORTH; z <= HALL_SOUTH; z++) {
                    boolean clear = air(hall, y, z) && air(hall, y + 1, z) && solid(wall, y + 1, z) && solid(wall, y, z) && !nodeAt(hall, y, z);
                    run = clear ? run + 1 : 0;
                    if (run == 3) {
                        put(hall, y + 1, z - 2, SchoolBlocks.numbered(SchoolBlocks.NOTICES, out, sheet++ % 4), "notices", out);
                        put(hall, y + 1, z - 1, SchoolBlocks.numbered(SchoolBlocks.NOTICES, out, sheet++ % 4), "notices", out);
                    }
                    if (run >= 7) run = 0;
                }
            }
            // The hydrant halfway down the east wall, and an extinguisher on the floor beside it.
            for (int dz = 0; dz < 30; dz++) {
                int z = -56 + (dz % 2 == 0 ? dz / 2 : -(dz / 2) - 1);
                int hall = EAST_WALL - 1;
                if (!(air(hall, y, z) && air(hall, y + 1, z) && air(hall, y, z + 1) && solid(EAST_WALL, y + 1, z) && solid(EAST_WALL, y, z + 1)
                        && !near(hall, y, z, 1) && !near(hall, y, z + 1, 1))) continue;
                put(hall, y + 1, z, SchoolBlocks.facing(SchoolBlocks.HYDRANT, Direction.WEST), "hydrant", Direction.WEST);
                put(hall, y, z + 1, SchoolBlocks.facing(SchoolBlocks.EXTINGUISHER, Direction.WEST), "extinguisher", Direction.WEST);
                break;
            }
        }
    }

    /** Noticeboards and a clock in the entrance hall, by the shoe lockers. */
    private void foyer() {
        int y = FLOORS[0], boards = 0;
        boolean clock = false;
        for (int z = FOYER_Z1; z <= FOYER_Z2; z++) {
            for (int x = FOYER_X1; x <= FOYER_X2; x++) {
                if (!air(x, y, z) || !air(x, y + 1, z) || nodeAt(x, y, z)) continue;
                for (Direction out : Direction.Type.HORIZONTAL) {
                    BlockPos behind = new BlockPos(x, y + 1, z).offset(out.getOpposite());
                    if (!solid(behind.getX(), y + 1, behind.getZ()) || !solid(behind.getX(), y, behind.getZ())) continue;
                    if (boards < 4 && (x + z) % 3 == 0 && put(x, y + 1, z, SchoolBlocks.numbered(SchoolBlocks.NOTICES, out, boards), "notices", out)) boards++;
                    else if (!clock && z > -80 && put(x, y + 3, z, SchoolBlocks.facing(SchoolBlocks.CLOCK, out), "clock", out)) clock = true;
                }
            }
        }
    }

    // ---------------------------------------------------------------- outside

    /** From the parapet down to the ground, in the corners of the walls. */
    private void downpipes() {
        for (int[] d : DOWNPIPES) {
            int x = d[0], z = d[1];
            Direction out = d[2] == 0 ? Direction.WEST : Direction.EAST;
            int wallX = x - out.getOffsetX();
            if (!air(x, GUTTER, z) || !solid(wallX, GUTTER, z)) continue;
            int y = GUTTER;
            while (y > 21 && air(x, y - 1, z) && solid(wallX, y - 1, z)) y--;
            if (GUTTER - y < 8) continue;
            for (int yy = y + 1; yy <= GUTTER; yy++) set(x, yy, z, SchoolBlocks.numbered(SchoolBlocks.DOWNPIPE, out, 0));
            set(x, y, z, SchoolBlocks.numbered(SchoolBlocks.DOWNPIPE, out, 1));
            count("downpipe");
        }
    }

    /** 地熱高等学校, in bronze, along the top of the entrance canopy. */
    private void name() {
        for (int i = 0; i < 6; i++) {
            int z = NAME_Z + i;
            if (air(NAME_X, NAME_Y, z) && !air(NAME_X, NAME_Y - 1, z)) set(NAME_X, NAME_Y, z, SchoolBlocks.numbered(SchoolBlocks.NAME, Direction.WEST, i));
        }
        count("name");
    }

    /** A three-by-three fibreglass tank on a steel stand, with a ladder up its side, between the paths on the roof. */
    private void waterTank() {
        int x0 = TANK_X, z0 = TANK_Z;
        for (int x = x0 - 1; x <= x0 + 3; x++) {
            for (int z = z0 - 1; z <= z0 + 3; z++) {
                if (nodeAt(x, ROOF, z) && x >= x0 && x <= x0 + 2 && z >= z0 && z <= z0 + 2) return;
                if (x >= x0 && x <= x0 + 2 && z >= z0 && z <= z0 + 2 && (!air(x, ROOF, z) || !air(x, ROOF + 2, z) || air(x, ROOF - 1, z))) return;
            }
        }
        for (int x = x0; x <= x0 + 2; x++) {
            for (int z = z0; z <= z0 + 2; z++) {
                boolean corner = (x == x0 || x == x0 + 2) && (z == z0 || z == z0 + 2);
                if (corner) set(x, ROOF, z, StreetBlocks.SIGNAL_POLE.getDefaultState());
                for (int y = ROOF + 1; y <= ROOF + 2; y++) set(x, y, z, SchoolBlocks.TANK.getDefaultState());
                set(x, ROOF + 3, z, Blocks.SMOOTH_STONE_SLAB.getDefaultState().with(SlabBlock.TYPE, SlabType.BOTTOM));
            }
        }
        set(x0 + 1, ROOF + 3, z0 + 1, Blocks.IRON_TRAPDOOR.getDefaultState());
        // The ladder on the side towards the stairs.
        for (int y = ROOF + 1; y <= ROOF + 2; y++) set(x0 + 1, y, z0 - 1, Blocks.LADDER.getDefaultState().with(LadderBlock.FACING, Direction.NORTH));
        count("water tank");
    }

    /** Two flagpoles on the lawn in front of the entrance, the school's flag and the Hinomaru. */
    private void flags() {
        int found = 0;
        for (int[] target : new int[][]{{-617, -98}, {-617, -100}}) {
            BlockPos at = lawn(target[0], target[1], 1, POLE + 1);
            if (at == null) continue;
            for (int i = 0; i < POLE; i++) set(at.getX(), at.getY() + i, at.getZ(), StreetBlocks.SIGN_POLE.getDefaultState());
            set(at.getX(), at.getY() + POLE, at.getZ(), Blocks.LIGHTNING_ROD.getDefaultState());
            // The cloth hangs from the pole's east side, out over the lawn.
            set(at.getX() + 1, at.getY() + POLE - 2, at.getZ(), SchoolBlocks.numbered(SchoolBlocks.FLAG, Direction.EAST, found));
            found++;
        }
        if (found > 0) placed.put("flags", found);
    }

    /** Stone pillars either side of the way in, the name plate on the north one, and the gate rolled back along the fence. */
    private void gate() {
        for (int z : new int[]{GATE_NORTH, GATE_SOUTH}) {
            for (int y = GATE_Y; y <= GATE_Y + 2; y++) set(GATE_X, y, z, Blocks.STONE_BRICKS.getDefaultState());
            set(GATE_X, GATE_Y + 3, z, Blocks.SMOOTH_STONE_SLAB.getDefaultState());
        }
        int plateX = GATE_X - 1;
        if (air(plateX, GATE_Y + 1, GATE_NORTH) && air(plateX, GATE_Y + 2, GATE_NORTH)) {
            set(plateX, GATE_Y + 1, GATE_NORTH, SchoolBlocks.numbered(SchoolBlocks.GATE_PLATE, Direction.WEST, 0));
            set(plateX, GATE_Y + 2, GATE_NORTH, SchoolBlocks.numbered(SchoolBlocks.GATE_PLATE, Direction.WEST, 1));
        }
        // Open for the day: the gate's slid along behind the fence north of the pillar.
        int rolled = 0;
        for (int z = GATE_NORTH - 1; z >= GATE_NORTH - 5; z--) {
            int x = GATE_X + 1;
            if (nodeAt(x, GATE_Y, z)) break;
            BlockState here = get(x, GATE_Y, z);
            if (!here.isAir() && !here.isReplaceable()) break;
            set(x, GATE_Y, z, SchoolBlocks.facing(SchoolBlocks.SLIDING_GATE, Direction.EAST));
            rolled++;
        }
        placed.put("gate", rolled);
    }

    // ---------------------------------------------------------------- helpers

    /**
     * A bit of open lawn near a spot with room straight up for something this tall: the first air above grass or
     * earth, nothing growing over it, and no waypoint next to it.
     */
    private BlockPos lawn(int x0, int z0, int radius, int height) {
        BlockPos best = null;
        double closest = Double.MAX_VALUE;
        for (int x = x0 - radius; x <= x0 + radius; x++) {
            for (int z = z0 - radius; z <= z0 + radius; z++) {
                int y = 30;
                while (y > 20 && !solidGround(x, y - 1, z)) y--;
                if (y <= 20) continue;
                BlockState ground = get(x, y - 1, z);
                if (!ground.isOf(Blocks.GRASS_BLOCK) && !ground.isOf(Blocks.DIRT)) continue;
                boolean clear = true;
                for (int yy = y; yy < y + height && clear; yy++) clear = air(x, yy, z) || get(x, yy, z).isReplaceable() && yy == y;
                for (int dx = -1; dx <= 1 && clear; dx++) for (int yy = y; yy < y + height; yy++) if (!air(x + 1 + dx, yy, z) && !get(x + 1 + dx, yy, z).isReplaceable()) clear = false;
                if (!clear || near(x, y, z, 1)) continue;
                double d = (x - x0) * (x - x0) + (z - z0) * (z - z0);
                if (d < closest) {
                    closest = d;
                    best = new BlockPos(x, y, z);
                }
            }
        }
        return best;
    }

    private boolean solidGround(int x, int y, int z) {
        BlockState s = get(x, y, z);
        return !s.isAir() && !s.isReplaceable() && s.isOpaque();
    }

    /** Puts a fitting in an empty cell with a solid wall behind it (the side facing points away from). */
    private boolean put(int x, int y, int z, BlockState state, String what, Direction facing) {
        if (!air(x, y, z)) return false;
        Direction back = facing.getOpposite();
        if (!solid(x + back.getOffsetX(), y, z + back.getOffsetZ()) && !state.isOf(SchoolBlocks.EXTINGUISHER)) return false;
        set(x, y, z, state);
        count(what);
        return true;
    }

    private void count(String what) {
        placed.merge(what, 1, Integer::sum);
    }

    private BlockState get(int x, int y, int z) {
        return world.getBlockState(cursor.set(x, y, z));
    }

    private void set(int x, int y, int z, BlockState s) {
        world.setBlockState(cursor.set(x, y, z), s, FLAGS);
    }

    private boolean air(int x, int y, int z) {
        return get(x, y, z).isAir();
    }

    /** A whole block of wall to hang something on. */
    private boolean solid(int x, int y, int z) {
        BlockState s = get(x, y, z);
        return s.isFullCube(world, cursor) && !s.isOf(com.kokuhaku.block.ModBlocks.LOCKER) && !(s.getBlock() instanceof DoorBlock);
    }

    private static boolean isTerracotta(BlockState s) {
        return Registries.BLOCK.getId(s.getBlock()).getPath().endsWith("terracotta");
    }

    private static long column(int x, int z) {
        return ((long) x << 32) ^ (z & 0xffffffffL);
    }

    private boolean nodeAt(int x, int y, int z) {
        Set<Integer> ys = nodes.get(column(x, z));
        return ys != null && (ys.contains(y) || ys.contains(y - 1) || ys.contains(y + 1));
    }

    /** A waypoint within this many blocks across, at about this level. */
    private boolean near(int x, int y, int z, int r) {
        for (int dx = -r; dx <= r; dx++) for (int dz = -r; dz <= r; dz++) if (nodeAt(x + dx, y, z + dz)) return true;
        return false;
    }

    // ---------------------------------------------------------------- developer testing

    /** Developer testing only: KOKUHAKU_SCHOOL_DUMP=file writes the school's box of the map, and its waypoints, to a file. */
    static void dump(ServerWorld world, Graph graph, String file) {
        int x1 = -660, x2 = -470, z1 = -150, z2 = 80, y1 = 18, y2 = 60;
        Map<BlockState, Integer> palette = new HashMap<>();
        StringBuilder body = new StringBuilder();
        BlockPos.Mutable at = new BlockPos.Mutable();
        for (int y = y1; y <= y2; y++) {
            for (int z = z1; z <= z2; z++) {
                for (int x = x1; x <= x2; x++) {
                    BlockState s = world.getBlockState(at.set(x, y, z));
                    Integer id = palette.get(s);
                    if (id == null) palette.put(s, id = palette.size());
                    body.append(id).append(x == x2 ? '\n' : ' ');
                }
            }
        }
        try (PrintWriter out = new PrintWriter(Files.newBufferedWriter(Path.of(file)))) {
            out.println("BOX " + x1 + " " + y1 + " " + z1 + " " + x2 + " " + y2 + " " + z2);
            String[] names = new String[palette.size()];
            palette.forEach((s, i) -> names[i] = s.toString().replace("Block{", "").replace("}", ""));
            out.println("PALETTE " + names.length);
            for (String n : names) out.println(n);
            for (int n = 0; n < graph.size(); n++) {
                BlockPos p = graph.pos(n);
                if (p.getX() < x1 || p.getX() > x2 || p.getZ() < z1 || p.getZ() > z2) continue;
                StringBuilder l = new StringBuilder("NODE " + n + " " + p.getX() + " " + p.getY() + " " + p.getZ());
                for (int m : graph.neighbours(n)) l.append(' ').append(m);
                out.println(l);
            }
            out.println("BLOCKS");
            out.print(body);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
