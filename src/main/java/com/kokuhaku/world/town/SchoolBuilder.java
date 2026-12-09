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
    /** The stone-floored strip just inside the entrance doors, where the outdoor shoes come off. */
    private static final int GENKAN_X1 = -611, GENKAN_X2 = -608;
    /** Columns in the corners of the walls where a downpipe runs down from the roof: x, z, and the way it faces out. */
    private static final int[][] DOWNPIPES = {{-608, -56, 0}, {-608, -40, 0}, {-608, -24, 0}, {-609, -71, 0}, {-609, -93, 0},
            {-572, -56, 1}, {-572, -40, 1}, {-572, -25, 1}, {-571, -71, 1}, {-571, -93, 1}};
    /** The top of the downpipes, under the parapet. */
    private static final int GUTTER = 40;
    /** The name stands on the entrance canopy, reading north to south as you face the school. */
    private static final int NAME_X = -611, NAME_Y = 30, NAME_Z = -85;
    /** The roof people walk on, and the water tank's corner on it. */
    private static final int ROOF = 42, TANK_X = -604, TANK_Z = -63;
    /** Where the assembly stand goes: on the grass just inside the sports ground's west touchline, by halfway. */
    private static final int PODIUM_X = -513, PODIUM_Z = -62;
    /** The bicycle shed, between the two paths inside the front fence: x1, z1, x2, z2, and 0 if the bikes face east, 1 west. */
    private static final int[] SHED = {-633, -121, -632, -108, 0};
    /** The stretch of the side facing the sports ground that the banners hang along. */
    private static final int BANNER_Z1 = -100, BANNER_Z2 = -30;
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
        b.homerooms();
        b.teacherDesks();
        b.cubbies();
        b.corridors();
        b.foyer();
        b.genkan();
        b.downpipes();
        b.name();
        b.waterTank();
        b.flags();
        b.gate();
        b.streetBoard();
        b.podium();
        b.banners();
        b.bicycleShed();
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

    /**
     * The two second-year homerooms, where the whole class sits at once: the five extra desks it needs (Town.homeroomDesks),
     * made the same as the room's own; the class's motto brushed on washi over the board beside the clock; and on the wall
     * by the door the cleaning rota and the seating chart, the month's events and the class photo from April.
     */
    private void homerooms() {
        for (int number : new int[]{com.kokuhaku.game.Schedule.HOMEROOM_2A, com.kokuhaku.game.Schedule.HOMEROOM_2A + 1}) {
            String key = com.kokuhaku.game.Schedule.roomKey(number);
            Town.Room r = town.rooms.get(key);
            if (r == null) continue;
            int y = r.y();
            boolean a = number == com.kokuhaku.game.Schedule.HOMEROOM_2A;
            BlockState chair = null, desk = null;
            for (Town.Seat seat : town.seats.get(key)) {
                if (seat.chair() == null) continue;
                BlockPos c = BlockPos.ofFloored(seat.chair());
                if (com.kokuhaku.game.Seats.isSeat(world.getBlockState(c))) {
                    chair = world.getBlockState(c);
                    desk = world.getBlockState(c.north());
                    break;
                }
            }
            if (chair != null) {
                for (int[] at : Town.homeroomDesks(number)) {
                    if (!air(at[0], y, at[1]) || !air(at[0], y, at[1] - 1) || !air(at[0], y + 1, at[1]) || !air(at[0], y + 1, at[1] - 1)) continue;
                    set(at[0], y, at[1], chair);
                    set(at[0], y, at[1] - 1, desk);
                    count("homeroom desk");
                }
            }
            // The motto over the board, to one side of the clock: two strips that meet.
            int face = r.z1() + 1, clock = Integer.MIN_VALUE;
            for (int x = r.x1(); x <= r.x2(); x++) if (get(x, y + 4, face).isOf(SchoolBlocks.CLOCK)) clock = x;
            if (clock != Integer.MIN_VALUE) {
                int motto = a ? 0 : 2;
                for (int start : new int[]{clock - 3, clock + 2}) {
                    if (!air(start, y + 4, face) || !air(start + 1, y + 4, face) || !solid(start, y + 4, r.z1()) || !solid(start + 1, y + 4, r.z1())) continue;
                    put(start, y + 4, face, SchoolBlocks.numbered(SchoolBlocks.CLASS_WALL, Direction.SOUTH, motto), "motto", Direction.SOUTH);
                    put(start + 1, y + 4, face, SchoolBlocks.numbered(SchoolBlocks.CLASS_WALL, Direction.SOUTH, motto + 1), "motto", Direction.SOUTH);
                    break;
                }
            }
            // The wall the doors are in: the room's side of the corridor.
            int inside = a ? r.x2() : r.x1();
            Direction out = a ? Direction.WEST : Direction.EAST;
            int[][] sheets = {{r.z1() + 2, 4}, {r.z1() + 3, 5}, {r.z2() - 6, 8}, {r.z2() - 3, a ? 6 : 7}};
            for (int[] sheet : sheets) {
                for (int dz = 0; dz <= 2; dz++) {
                    if (put(inside, y + 2, sheet[0] + dz, SchoolBlocks.numbered(SchoolBlocks.CLASS_WALL, out, sheet[1]), "class wall", out)) break;
                }
            }
        }
    }

    /**
     * The teacher's desk on the platform at the front: the map has it as a row of four planks with a slab on top. Each
     * becomes a piece of a proper one, the lectern in the middle and a low table at either end.
     */
    private void teacherDesks() {
        for (Town.Room r : town.rooms.values()) {
            int y = r.y(), z = r.z1() + 2;
            int left = Integer.MAX_VALUE, right = Integer.MIN_VALUE;
            for (int x = r.x1(); x <= r.x2(); x++) {
                if (get(x, y, z).isOf(Blocks.DARK_OAK_PLANKS)) {
                    left = Math.min(left, x);
                    right = Math.max(right, x);
                }
            }
            if (right - left != 3) continue;
            for (int i = 0; i < 4; i++) {
                int x = left + i;
                if (!get(x, y, z).isOf(Blocks.DARK_OAK_PLANKS)) continue;
                // Facing south, the viewer's left is west: the lowest x is piece 0.
                set(x, y, z, SchoolBlocks.numbered(SchoolBlocks.TEACHER_DESK, Direction.SOUTH, i));
                if (get(x, y + 1, z).getBlock() instanceof SlabBlock) set(x, y + 1, z, Blocks.AIR.getDefaultState());
                count("teacher's desk");
            }
        }
    }

    /** The low row along the back wall of every classroom is painted terracotta in the map: pigeonholes, with things in them. */
    private void cubbies() {
        for (Map.Entry<String, Town.Room> e : town.rooms.entrySet()) {
            Town.Room r = e.getValue();
            int y = r.y(), z = r.z2() + 1, number = Integer.parseInt(e.getKey());
            for (int x = r.x1(); x <= r.x2(); x++) {
                if (!isTerracotta(get(x, y, z)) || !solid(x, y + 1, z + 1) || solid(x, y + 1, z)) continue;
                set(x, y, z, SchoolBlocks.numbered(SchoolBlocks.CUBBY, Direction.NORTH, Math.floorMod(x * 7 + number * 3, 4)));
                count("cubby");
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

    /**
     * The entrance hall's two halves: the stone floor inside the doors where outdoor shoes stay, and the step up by the
     * shoe lockers, laid with duckboards. Umbrella stands by the doors, against a wall and out of everyone's way.
     */
    private void genkan() {
        int y = FLOORS[0] - 1;
        for (int z = FOYER_Z1; z <= FOYER_Z2; z++) {
            for (int x = GENKAN_X2 + 1; x <= GENKAN_X2 + 5; x++) {
                if (!get(x, y, z).isOf(Blocks.POLISHED_ANDESITE) || !air(x, y + 1, z) || !air(x, y + 2, z)) continue;
                // Only in front of the lockers, not out across the hall.
                boolean byLockers = false;
                for (int dz = -2; dz <= 2 && !byLockers; dz++) byLockers = get(x, y + 1, z + dz).isOf(com.kokuhaku.block.ModBlocks.LOCKER);
                if (!byLockers) continue;
                set(x, y, z, SchoolBlocks.SUNOKO.getDefaultState());
                count("duckboards");
            }
        }
        int stands = 0;
        for (int z = FOYER_Z1; z <= FOYER_Z2 && stands < 2; z++) {
            for (int x = GENKAN_X1; x <= GENKAN_X2 && stands < 2; x++) {
                if (!get(x, y, z).isOf(Blocks.SMOOTH_STONE) || !air(x, y + 1, z) || !air(x, y + 2, z) || near(x, y + 1, z, 1)) continue;
                for (Direction out : Direction.Type.HORIZONTAL) {
                    int bx = x - out.getOffsetX(), bz = z - out.getOffsetZ();
                    if (!solid(bx, y + 1, bz) || !solid(bx, y + 2, bz)) continue;
                    // Not in a doorway's way: the cell in front must be open floor, and not a waypoint's.
                    int fx = x + out.getOffsetX(), fz = z + out.getOffsetZ();
                    if (!air(fx, y + 1, fz)) continue;
                    set(x, y + 1, z, SchoolBlocks.numbered(SchoolBlocks.UMBRELLA_STAND, out, stands));
                    stands++;
                    count("umbrella stand");
                    break;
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

    /**
     * The school's glass-fronted noticeboard on the street side of the fence, a few steps north of the gate (the crossing is to the south), where people going
     * past can read it: open days, the sports festival, club notices, and the girl someone's looking for.
     */
    private void streetBoard() {
        int x = GATE_X - 1;
        for (int z = GATE_NORTH - 6; z <= GATE_NORTH - 3; z++) {
            int y = floorAt(x, z);
            if (y < 0 || floorAt(x, z + 1) != y) continue;
            if (!(open(x, y, z) && open(x, y, z + 1) && air(x, y + 2, z) && air(x, y + 2, z + 1) && !near(x, y, z, 1) && !near(x, y, z + 1, 1))) continue;
            // Facing west, the viewer's left is north: the lower z is column 0.
            for (int col = 0; col < 2; col++) {
                for (int row = 0; row < 2; row++) set(x, y + row, z + col, SchoolBlocks.numbered(SchoolBlocks.OUTDOOR_BOARD, Direction.WEST, col + 2 * row));
            }
            count("street noticeboard");
            return;
        }
    }

    /** 朝礼台: the head teacher's stand for morning assembly, on the sports ground's near side, facing out over the field. */
    private void podium() {
        for (int d = 0; d < 6; d++) {
            for (int z : new int[]{PODIUM_Z - d, PODIUM_Z + d}) {
                int x = PODIUM_X;
                int y = floorAt(x, z);
                if (y < 0 || floorAt(x, z + 1) != y || !open(x, y, z) || !open(x, y, z + 1) || near(x, y, z, 1) || near(x, y, z + 1, 1)) continue;
                // Facing east, the viewer's left is north: the lower z is piece 0.
                set(x, y, z, SchoolBlocks.numbered(SchoolBlocks.PODIUM, Direction.EAST, 0));
                set(x, y, z + 1, SchoolBlocks.numbered(SchoolBlocks.PODIUM, Direction.EAST, 1));
                count("podium");
                return;
            }
        }
    }

    /**
     * 駐輪場: a row of bicycles under a corrugated roof on steel posts. The shed is built only where its whole
     * footprint is level open ground with nobody's path through it.
     */
    private void bicycleShed() {
        int x1 = SHED[0], z1 = SHED[1], x2 = SHED[2], z2 = SHED[3];
        Direction facing = SHED[4] == 0 ? Direction.EAST : Direction.WEST;
        int y = floorAt(x1, z1);
        if (y < 0) return;
        for (int x = x1; x <= x2; x++) {
            for (int z = z1; z <= z2; z++) {
                if (floorAt(x, z) != y || !open(x, y, z) || !clear(x, y + 2, z) || !clear(x, y + 3, z) || nodeAt(x, y, z) || near(x, y, z, 1)) {
                    Kokuhaku.LOG.info("School: no room for the bicycle shed at {} {} {}", x, y, z);
                    return;
                }
            }
        }
        // The back of the shed is the side away from where the bikes face; the bikes run in a row along z.
        int back = facing == Direction.EAST ? x1 : x2, front = facing == Direction.EAST ? x2 : x1;
        // Bikes stand on the front two columns; on a shed only two deep, the posts share their rows.
        int step = facing == Direction.EAST ? 1 : -1;
        int bikes = 0;
        for (int z = z1; z <= z2; z++) {
            for (int x = x1; x <= x2; x++) {
                set(x, y - 1, z, Blocks.SMOOTH_STONE.getDefaultState());
                for (int yy = y; yy < y + 3; yy++) set(x, yy, z, Blocks.AIR.getDefaultState());
            }
            // The roof overhangs the posts a block each side, high over the path, where there's nothing in its way.
            for (int x = x1 - 1; x <= x2 + 1; x++) if (air(x, y + 3, z)) set(x, y + 3, z, SchoolBlocks.facing(SchoolBlocks.SHED_ROOF, facing));
            boolean post = z == z1 || z == z2 || (z - z1) % 4 == 0;
            if (post) {
                for (int yy = y; yy < y + 3; yy++) {
                    set(back, yy, z, StreetBlocks.SIGN_POLE.getDefaultState());
                    set(front, yy, z, StreetBlocks.SIGN_POLE.getDefaultState());
                }
                continue;
            }
            // Most racks full; a gap here and there where somebody's gone home.
            int seed = Math.floorMod(z * 31 + x1 * 17, 7);
            if (seed == 3) continue;
            set(front, y, z, SchoolBlocks.numbered(SchoolBlocks.BICYCLE, facing, Math.floorMod(z * 5 + seed, SchoolBlocks.BIKE_COLOURS)));
            set(front - step, y, z, SchoolBlocks.numbered(SchoolBlocks.BICYCLE, facing, SchoolBlocks.BIKE_BACK));
            bikes++;
        }
        placed.put("bicycles", bikes);
    }

    /**
     * 懸垂幕: two long banners hung down the side that faces the sports ground, from just under the parapet, over
     * blank wall only (never a window), a good way apart.
     */
    private void banners() {
        int hung = 0, last = Integer.MIN_VALUE;
        for (int z = BANNER_Z1; z <= BANNER_Z2 && hung < 2; z++) {
            if (z - last < 14) continue;
            // The face of the wall here: the furthest-out block of wall at the top of the banner.
            int top = GUTTER - 1, wallX = Integer.MIN_VALUE;
            for (int x = -566; x >= -580; x--) {
                if (blank(x, top, z)) {
                    wallX = x;
                    break;
                }
            }
            if (wallX == Integer.MIN_VALUE) continue;
            boolean ok = true;
            for (int i = 0; i < SchoolBlocks.BANNER_LENGTH && ok; i++) {
                ok = blank(wallX, top - i, z) && air(wallX + 1, top - i, z) && air(wallX + 1, top - i, z - 1) && air(wallX + 1, top - i, z + 1);
            }
            if (!ok) continue;
            for (int i = 0; i < SchoolBlocks.BANNER_LENGTH; i++) set(wallX + 1, top - i, z, SchoolBlocks.numbered(SchoolBlocks.BANNER, Direction.EAST, i + 8 * hung));
            hung++;
            last = z;
        }
        if (hung > 0) placed.put("banners", hung);
    }

    /** Plain painted wall, with no window in it. */
    private boolean blank(int x, int y, int z) {
        BlockState s = get(x, y, z);
        return s.isOf(Blocks.WHITE_WOOL) || s.isOf(Blocks.WHITE_CONCRETE) || s.isOf(Blocks.SMOOTH_QUARTZ);
    }

    /** The level a person stands at on open ground here: the first air above something solid, below the second floor. */
    private int floorAt(int x, int z) {
        for (int y = 30; y > 18; y--) {
            if (clear(x, y, z)) {
                if (solidGround(x, y - 1, z)) return y;
            }
        }
        return -1;
    }

    /** A cell with nothing in it but maybe grass, and room above it. */
    private boolean open(int x, int y, int z) {
        return clear(x, y, z) && clear(x, y + 1, z) && solidGround(x, y - 1, z);
    }

    /** Nothing here but air, or grass and flowers: nothing to bump into, and no water. */
    private boolean clear(int x, int y, int z) {
        BlockState s = get(x, y, z);
        if (s.isAir()) return true;
        return s.getCollisionShape(world, cursor).isEmpty() && s.getFluidState().isEmpty() && !s.hasBlockEntity()
                && (s.isReplaceable() || s.isIn(net.minecraft.registry.tag.BlockTags.FLOWERS) || s.isIn(net.minecraft.registry.tag.BlockTags.REPLACEABLE_BY_TREES));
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
