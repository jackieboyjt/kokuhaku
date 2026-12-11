package com.kokuhaku.world.town;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.block.SchoolBlocks;
import com.kokuhaku.block.StreetBlocks;
import com.kokuhaku.game.Schedule;
import net.minecraft.block.AbstractFurnaceBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.DoorBlock;
import net.minecraft.block.FenceBlock;
import net.minecraft.block.LadderBlock;
import net.minecraft.block.LeavesBlock;
import net.minecraft.block.LecternBlock;
import net.minecraft.block.PaneBlock;
import net.minecraft.block.RedstoneLampBlock;
import net.minecraft.block.SlabBlock;
import net.minecraft.block.StairsBlock;
import net.minecraft.block.WallBlock;
import net.minecraft.block.enums.DoorHinge;
import net.minecraft.block.enums.DoubleBlockHalf;
import net.minecraft.block.enums.SlabType;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.gen.feature.TreeConfiguredFeatures;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static com.kokuhaku.world.town.School.*;

/**
 * Chinetsu High, put up from nothing every time a run's town is built, from the numbers in {@link School}. The map's
 * old building and everything round it on the lot is cleared away first.
 *
 * Two four-storey blocks in cream concrete with grey bands at every floor and long rows of steel-framed windows, a
 * concrete eave over each row, joined by glazed bridges across a planted courtyard. The front block faces the street
 * over a forecourt: steps up to the entrance under a canopy with the school's name in bronze along its edge, the
 * entrance hall with its shoe lockers, the office window, the staff room and the head's and nurse's rooms; upstairs
 * the science lab, the library, the computer room, the darkroom, home economics, the art room, music. The classroom
 * block looks over the sports ground, its classrooms opening off a corridor down that side, balconies along the other.
 * Stairs at both ends of both blocks, toilets at the ends, a fenced roof with the stair up to it, a water tank and
 * solar panels on the front block's roof.
 *
 * Inside every classroom: wooden floor, the green board with its chalk tray, the teacher's desk, thirty desks in six
 * columns, a clock and a speaker, notices at the back and the room's plate out in the corridor.
 *
 * Outside: the gate with its name plate, flags, the noticeboard on the street, cherry trees along the front, the
 * bicycle shed, banners down the side that faces the sports ground, downpipes, and the head's stand on the field.
 */
final class SchoolBuilder {
    private static final int FLAGS = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;
    /** How far the clearing goes: a little beyond the lot to the north, where the old garden straddled its edge. */
    private static final int CLEAR_X1 = LOT_X1, CLEAR_X2 = LOT_X2, CLEAR_Z1 = -137, CLEAR_Z2 = -10, CLEAR_TOP = 75;
    /** Where the assembly stand goes: on the grass just inside the sports ground's west touchline, by halfway. */
    private static final int PODIUM_X = -513, PODIUM_Z = -62;
    /** How tall the flagpoles are. */
    private static final int POLE = 11;
    private static final int GATE_Y = 23;
    /** The parapet's top, where the downpipes start. */
    private static final int GUTTER = ROOF;
    /** The walls between rooms, by their z: the same in both blocks. */
    private static final int[] PARTITIONS = {N_TOILET_Z2 + 1, SLOT_Z[0] - 1, SLOT_Z[1] - 1, SLOT_Z[1] + ROOM_D, SLOT_Z[2] - 1, SLOT_Z[3] - 1,
            SLOT_Z[3] + ROOM_D, S_LOBBY_Z2 + 1};

    private static final BlockState AIR = Blocks.AIR.getDefaultState();
    /** Cream render, the grey of the floor bands, the grey-green base. */
    private static final BlockState WALL = Blocks.WHITE_CONCRETE.getDefaultState(), BAND = Blocks.SMOOTH_STONE.getDefaultState(),
            PLINTH = Blocks.LIGHT_GRAY_CONCRETE.getDefaultState();
    private static final BlockState INSIDE = Blocks.WHITE_WOOL.getDefaultState(), CEILING = Blocks.WHITE_CONCRETE.getDefaultState(),
            LIGHT = Blocks.SEA_LANTERN.getDefaultState();
    /** The corridors' grey-green floor, the classrooms' boards, the tiles in the toilets and the kitchen, the entrance's stone. */
    private static final BlockState HALL_FLOOR = Blocks.LIGHT_GRAY_CONCRETE.getDefaultState(), BOARDS = Blocks.DARK_PRISMARINE.getDefaultState(),
            TILES = Blocks.BIRCH_PLANKS.getDefaultState(), DOMA = Blocks.SMOOTH_STONE.getDefaultState();
    private static final BlockState PANE = Blocks.WHITE_STAINED_GLASS_PANE.getDefaultState();
    private static final BlockState STEP = Blocks.END_STONE_BRICK_STAIRS.getDefaultState(), LANDING = Blocks.END_STONE_BRICKS.getDefaultState();
    private static final BlockState LEDGE = Blocks.SMOOTH_STONE_SLAB.getDefaultState().with(SlabBlock.TYPE, SlabType.TOP),
            CAP = Blocks.SMOOTH_STONE_SLAB.getDefaultState();
    private static final BlockState RAIL = Blocks.IRON_BARS.getDefaultState();
    private static final BlockState PAVING = Blocks.BRICKS.getDefaultState(), GRASS = Blocks.GRASS_BLOCK.getDefaultState(), DIRT = Blocks.DIRT.getDefaultState();
    private static final BlockState DESK = Blocks.PINK_STAINED_GLASS.getDefaultState(), CHAIR = Blocks.PURPUR_STAIRS.getDefaultState().with(StairsBlock.FACING, Direction.SOUTH);
    private static final BlockState HEDGE = Blocks.OAK_LEAVES.getDefaultState().with(LeavesBlock.PERSISTENT, true);
    private static final BlockState GREY_DESK = Blocks.LIGHT_GRAY_STAINED_GLASS.getDefaultState(), SHELF = Blocks.BOOKSHELF.getDefaultState(),
            BASIN = Blocks.SMOOTH_QUARTZ_SLAB.getDefaultState().with(SlabBlock.TYPE, SlabType.TOP);

    private final ServerWorld world;
    private final BlockPos.Mutable cursor = new BlockPos.Mutable();
    /** Every waypoint, by column, with the level it's at. */
    private final Map<Long, Set<Integer>> nodes = new HashMap<>();
    private final Map<String, Integer> placed = new HashMap<>();

    private SchoolBuilder(ServerWorld world, Town town) {
        this.world = world;
        for (int n = 0; n < town.graph.size(); n++) {
            BlockPos p = town.graph.pos(n);
            nodes.computeIfAbsent(column(p.getX(), p.getZ()), k -> new HashSet<>()).add(p.getY());
        }
    }

    static void build(ServerWorld world, Town town) {
        long started = System.currentTimeMillis();
        SchoolBuilder b = new SchoolBuilder(world, town);
        b.clear();
        b.grounds();
        b.courtyard();
        for (int block = 0; block < 2; block++) b.shell(block);
        b.roofs();
        for (int block = 0; block < 2; block++) {
            for (int f = 0; f < STOREYS - 1; f++) {
                b.stair(block, f, STAIR_N, -1);
                b.stair(block, f, STAIR_S, 1);
            }
        }
        b.stair(1, STOREYS - 1, STAIR_N, -1);
        b.railings();
        b.bridges();
        b.coveredWay();
        b.balconies();
        b.entrance();
        b.eastDoor();
        b.classroomBlock();
        b.frontBlock();
        b.corridors();
        b.roofTop();
        b.outside();
        b.join();
        Kokuhaku.LOG.info("School built in {} ms: {}", System.currentTimeMillis() - started, b.placed);
    }

    // ---------------------------------------------------------------- the lot

    /** Everything on the lot goes: the old building, its trees and paths. Grass over dirt, at the street's level. */
    private void clear() {
        for (int x = CLEAR_X1; x <= CLEAR_X2; x++) {
            for (int z = CLEAR_Z1; z <= CLEAR_Z2; z++) {
                for (int y = 22; y <= CLEAR_TOP; y++) if (!world.getBlockState(cursor.set(x, y, z)).isAir()) set(x, y, z, AIR);
                set(x, 21, z, GRASS);
                for (int y = 17; y <= 20; y++) set(x, y, z, DIRT);
            }
        }
    }

    /** The paths round the buildings and out to the town's, the forecourt, and the hedge along the front. */
    private void grounds() {
        // The ring, three wide.
        pave(RING_W, RING_N, RING_W, RING_S, 1);
        pave(RING_E, RING_N, RING_E, RING_S, 1);
        pave(RING_W, RING_N, RING_E, RING_N, 1);
        pave(RING_W, RING_S, RING_E, RING_S, 1);
        // Out to every path that comes up to the lot.
        for (int[] p : PORTS) {
            if (p[0] <= -640) continue;
            int rx = Math.max(RING_W, Math.min(RING_E, p[0])), rz = Math.max(RING_N, Math.min(RING_S, p[2]));
            if (p[2] < RING_N || p[2] > RING_S) pave(p[0], Math.max(CLEAR_Z1, Math.min(CLEAR_Z2, p[2])), p[0], rz, 0);
            else pave(Math.min(CLEAR_X2, p[0]), p[2], rx, p[2], 0);
        }
        // From the gate to the steps: a wide way, and the forecourt in front of the entrance.
        for (int x = LOT_X1; x <= CANOPY_X - 1; x++) for (int z = GATE_NORTH + 1; z <= GATE_SOUTH - 1; z++) set(x, 21, z, PAVING);
        for (int x = RING_W + 2; x <= CANOPY_X - 1; x++) for (int z = CANOPY_Z1 - 3; z <= CANOPY_Z2 + 3; z++) set(x, 21, z, PAVING);
        // A low hedge inside the front fence, open at the gate.
        for (int z = CLEAR_Z1 + 2; z <= CLEAR_Z2 - 1; z++) {
            if (z >= GATE_NORTH && z <= GATE_SOUTH) continue;
            if (get(LOT_X1, 21, z).isOf(Blocks.BRICKS)) continue;
            set(LOT_X1, 22, z, HEDGE);
        }
    }

    /** Bricks along a line, this many either side (a line two wide when that's none). */
    private void pave(int x1, int z1, int x2, int z2, int half) {
        int len = Math.max(Math.abs(x2 - x1), Math.abs(z2 - z1));
        for (int i = 0; i <= len; i++) {
            int x = x1 + Math.round((x2 - x1) * i / (float) Math.max(1, len)), z = z1 + Math.round((z2 - z1) * i / (float) Math.max(1, len));
            for (int dx = -half; dx <= half; dx++) for (int dz = -half; dz <= half; dz++) set(x + dx, 21, z + dz, PAVING);
            if (half == 0) set(x + (x1 == x2 ? 1 : 0), 21, z + (z1 == z2 ? 1 : 0), PAVING);
        }
    }

    /**
     * The courtyard between the blocks, raised to the ground floor: lawn and flowerbeds, a paved way down the
     * middle and under the bridges, and a hedge along a low wall at each open end.
     */
    private void courtyard() {
        int y = F1 - 1, mid = (COURT_X1 + COURT_X2) / 2;
        for (int x = COURT_X1; x <= COURT_X2; x++) {
            for (int z = NORTH; z <= SOUTH; z++) {
                for (int yy = 21; yy < y; yy++) set(x, yy, z, DIRT);
                boolean path = Math.abs(x - mid) <= 1 || z >= BRIDGE_N1 && z <= BRIDGE_N2 || z >= BRIDGE_S1 && z <= BRIDGE_S2
                        || z >= WAY_Z1 && z <= WAY_Z2;
                boolean end = z == NORTH || z == SOUTH;
                set(x, y, z, end ? PLINTH : path ? DOMA : GRASS);
                if (end) {
                    for (int yy = 22; yy < y; yy++) set(x, yy, z, PLINTH);
                    set(x, y + 1, z, HEDGE);
                }
            }
        }
        // Beds of flowers and a few low shrubs, clear of the paths.
        BlockState[] flowers = {Blocks.PINK_TULIP.getDefaultState(), Blocks.WHITE_TULIP.getDefaultState(), Blocks.AZURE_BLUET.getDefaultState(),
                Blocks.OXEYE_DAISY.getDefaultState(), Blocks.CORNFLOWER.getDefaultState()};
        for (int x = COURT_X1 + 1; x <= COURT_X2 - 1; x++) {
            for (int z = NORTH + 1; z <= SOUTH - 1; z++) {
                if (!get(x, y, z).isOf(Blocks.GRASS_BLOCK) || near(x, F1, z, 1)) continue;
                int h = Math.floorMod(x * 73 + z * 31, 23);
                if (h == 0 && Math.abs(x - mid) > 3) set(x, F1, z, HEDGE);
                else if (h < 6) set(x, F1, z, flowers[Math.floorMod(x + z, flowers.length)]);
                else if (h < 12) set(x, F1, z, Blocks.GRASS.getDefaultState());
            }
        }
    }

    // ---------------------------------------------------------------- the two blocks

    private static int x1(int block) {
        return block == 0 ? WEST_X1 : EAST_X1;
    }

    private static int x2(int block) {
        return block == 0 ? WEST_X2 : EAST_X2;
    }

    private static boolean partition(int z) {
        for (int p : PARTITIONS) if (p == z) return true;
        return false;
    }

    /**
     * A block's floors, ceilings and outside walls, and the walls inside it. Each storey: the floor, four of room,
     * and the ceiling with its lights; outside, a grey band at the floor, a strip of wall, three of window and a strip
     * of wall, with an eave over the windows.
     */
    private void shell(int b) {
        int bx1 = x1(b), bx2 = x2(b), c = School.corridor(b), cw = c - 1;
        for (int x = bx1; x <= bx2; x++) for (int z = NORTH; z <= SOUTH; z++) for (int y = 22; y < F1 - 1; y++) set(x, y, z, edge(b, x, z) ? PLINTH : BAND);
        for (int f = 0; f < STOREYS; f++) {
            int y0 = floor(f);
            for (int x = bx1 + 1; x < bx2; x++) {
                for (int z = NORTH + 1; z < SOUTH; z++) {
                    set(x, y0 - 1, z, x >= c ? HALL_FLOOR : BOARDS);
                    for (int y = y0; y <= y0 + 3; y++) set(x, y, z, AIR);
                    boolean lamp = x >= c ? (x == c + 1 || x == c + 2) && Math.floorMod(z - STAIR_N, 8) == 2
                            : Math.floorMod(x - bx1, 4) == 3 && Math.floorMod(z - NORTH, 6) == 3;
                    set(x, y0 + 4, z, lamp ? LIGHT : CEILING);
                }
            }
            // The outside walls.
            for (int z = NORTH; z <= SOUTH; z++) {
                boolean pier = z == NORTH || z == SOUTH || partition(z) || Math.floorMod(z - NORTH, 6) == 0;
                for (int ry = 0; ry <= 5; ry++) {
                    set(bx1, y0 - 1 + ry, z, facade(ry, pier));
                    set(bx2, y0 - 1 + ry, z, facade(ry, pier));
                }
            }
            for (int x = bx1; x <= bx2; x++) {
                boolean stairs = x == c + 1 || x == c + 2, toilets = x == bx1 + 3 || x == bx1 + 4 || x == bx1 + 9 || x == bx1 + 10;
                for (int ry = 0; ry <= 5; ry++) {
                    BlockState s = facade(ry, !stairs && !(toilets && ry == 4));
                    set(x, y0 - 1 + ry, NORTH, s);
                    set(x, y0 - 1 + ry, SOUTH, s);
                }
            }
            // The eaves over the windows on the long sides.
            for (int z = NORTH; z <= SOUTH; z++) {
                boolean clear = !bridgeZ(z) && !(f == 0 && z >= WAY_Z1 - 1 && z <= WAY_Z2 + 1);
                if (b == 0) {
                    eave(bx1 - 1, y0 + 4, z);
                    if (clear) eave(bx2 + 1, y0 + 4, z);
                } else {
                    eave(bx2 + 1, y0 + 4, z);
                    if (clear && (f == STOREYS - 1 || z < SLOT_Z[0] || z > SLOT_Z[3] + ROOM_D - 1)) eave(bx1 - 1, y0 + 4, z);
                }
            }
            // The wall between the rooms and the corridor, with windows high up into the corridor.
            for (int z = NORTH + 1; z < SOUTH; z++) {
                if (openToCorridor(b, f, z)) continue;
                boolean glazed = !partition(z) && Math.floorMod(z - NORTH, 6) != 0;
                for (int y = y0; y <= y0 + 3; y++) set(cw, y, z, glazed && y >= y0 + 2 && room(b, z) ? PANE : INSIDE);
            }
            // The walls between the rooms.
            for (int z : PARTITIONS) {
                if (b == 0 && f == 1 && z == SLOT_Z[1] + ROOM_D) continue; // the library runs on through
                if (b == 0 && z == N_TOILET_Z2 + 1) continue; // one room at the front block's north end
                wallX(bx1 + 1, cw - 1, y0, z);
            }
        }
    }

    private static boolean bridgeZ(int z) {
        return z >= BRIDGE_N1 - 1 && z <= BRIDGE_N2 + 1 || z >= BRIDGE_S1 - 1 && z <= BRIDGE_S2 + 1;
    }

    /** Whether this z of a block's rooms opens straight onto its corridor, with no wall: lobbies, the middle hall, the entrance hall. */
    private static boolean openToCorridor(int b, int f, int z) {
        if (b == 1) return z >= N_LOBBY_Z1 && z <= N_LOBBY_Z2 || z >= S_LOBBY_Z1 && z <= S_LOBBY_Z2 || z >= HALL_Z1 && z <= HALL_Z2;
        return f == 0 && z >= -88 && z <= -78;
    }

    /** Whether this z of a block's rooms side is a room (with windows onto the corridor) rather than toilets. */
    private static boolean room(int b, int z) {
        if (b == 1) return z >= SLOT_Z[0] && z <= SLOT_Z[3] + ROOM_D - 1;
        return z >= N_TOILET_Z1 && z <= SLOT_Z[3] + ROOM_D - 1;
    }

    private static boolean edge(int b, int x, int z) {
        return x == x1(b) || x == x2(b) || z == NORTH || z == SOUTH;
    }

    /** One course of an outside wall: the band at the floor, wall, three of window (or wall at a pier), wall. */
    private static BlockState facade(int ry, boolean pier) {
        if (ry == 0) return BAND;
        if (ry == 1 || ry == 5 || pier) return WALL;
        return PANE;
    }

    private void eave(int x, int y, int z) {
        if (get(x, y, z).isAir()) set(x, y, z, LEDGE);
    }

    /** An inside wall across a block, from x1 to x2, at z, floor to ceiling. */
    private void wallX(int x1, int x2, int y0, int z) {
        for (int x = x1; x <= x2; x++) for (int y = y0; y <= y0 + 3; y++) set(x, y, z, INSIDE);
    }

    private void wallZ(int x, int z1, int z2, int y0) {
        for (int z = z1; z <= z2; z++) for (int y = y0; y <= y0 + 3; y++) set(x, y, z, INSIDE);
    }

    /** A doorway in a wall that runs along z, at x, with its door and the glass over it. */
    private void doorInX(int x, int y0, int z, boolean open) {
        BlockState lower = Blocks.BIRCH_DOOR.getDefaultState().with(DoorBlock.FACING, Direction.EAST).with(DoorBlock.OPEN, open)
                .with(DoorBlock.HINGE, DoorHinge.LEFT);
        set(x, y0, z, lower.with(DoorBlock.HALF, DoubleBlockHalf.LOWER));
        set(x, y0 + 1, z, lower.with(DoorBlock.HALF, DoubleBlockHalf.UPPER));
        set(x, y0 + 2, z, PANE);
        count("door");
    }

    /** A doorway in a wall that runs along x, at z, the door shut. */
    private void doorInZ(int x, int y0, int z, Direction out) {
        BlockState lower = Blocks.BIRCH_DOOR.getDefaultState().with(DoorBlock.FACING, out).with(DoorBlock.OPEN, false);
        set(x, y0, z, lower.with(DoorBlock.HALF, DoubleBlockHalf.LOWER));
        set(x, y0 + 1, z, lower.with(DoorBlock.HALF, DoubleBlockHalf.UPPER));
        set(x, y0 + 2, z, PANE);
    }

    /** The roofs: the deck, the parapet round it with its coping, and the tall fence round the classroom block's. */
    private void roofs() {
        for (int b = 0; b < 2; b++) {
            int bx1 = x1(b), bx2 = x2(b);
            for (int x = bx1; x <= bx2; x++) {
                for (int z = NORTH; z <= SOUTH; z++) {
                    boolean rim = x == bx1 || x == bx2 || z == NORTH || z == SOUTH;
                    set(x, ROOF - 1, z, rim ? BAND : PLINTH);
                    if (!rim) continue;
                    set(x, ROOF, z, WALL);
                    set(x, ROOF + 1, z, b == 1 ? RAIL : CAP);
                    if (b == 1) set(x, ROOF + 2, z, RAIL);
                }
            }
        }
    }

    /**
     * A dog-leg stair at a corridor's end, as {@link School} lays its waypoints: up the room side of the corridor's
     * width to a landing at the end wall, and back up the other side to the next floor. The floor and ceiling over the
     * flights go; on the ground floor the space under them is walled in.
     */
    private void stair(int b, int f, int e, int d) {
        int c = School.corridor(b), s = floor(f);
        Direction climbA = d < 0 ? Direction.NORTH : Direction.SOUTH, climbB = climbA.getOpposite();
        for (int k = 1; k <= 5; k++) {
            int z = e + k * d;
            for (int x = c; x <= c + 3; x++) {
                set(x, s + 4, z, AIR);
                set(x, s + 5, z, AIR);
                if (f + 1 == STOREYS) for (int y = ROOF; y <= ROOF + 2; y++) if (!edge(b, x, z)) set(x, y, z, AIR);
            }
        }
        for (int x = c; x <= c + 1; x++) for (int k = 1; k <= 3; k++) set(x, s + k - 1, e + k * d, STEP.with(StairsBlock.FACING, climbA));
        for (int x = c; x <= c + 3; x++) for (int k = 4; k <= 5; k++) set(x, s + 2, e + k * d, LANDING);
        for (int x = c + 2; x <= c + 3; x++) for (int k = 1; k <= 3; k++) set(x, s + 6 - k, e + k * d, STEP.with(StairsBlock.FACING, climbB));
        if (f == 0) {
            // Walled in underneath on the ground floor.
            for (int x = c; x <= c + 3; x++) {
                for (int k = 1; k <= 5; k++) {
                    int z = e + k * d;
                    int top = x <= c + 1 ? (k <= 3 ? s + k - 2 : s + 1) : (k <= 3 ? s + 5 - k : s + 1);
                    for (int y = s; y <= top; y++) set(x, y, z, INSIDE);
                }
            }
        }
        count("stair");
    }

    /** Round the stairwell on the floors where the stair doesn't go on up: a rail round the drop. And the stair tower on the roof. */
    private void railings() {
        int[][] tops = {{0, STAIR_N, -1, floor(STOREYS - 1)}, {0, STAIR_S, 1, floor(STOREYS - 1)}, {1, STAIR_S, 1, floor(STOREYS - 1)}, {1, STAIR_N, -1, ROOF}};
        for (int[] t : tops) {
            int c = School.corridor(t[0]), e = t[1], d = t[2], y = t[3];
            set(c, y, e + d, RAIL);
            for (int k = 1; k <= 4; k++) set(c + 1, y, e + k * d, RAIL);
        }
        // The stair tower on the classroom block's roof, over its north stair.
        int c = School.corridor(1);
        for (int x = c - 1; x <= c + 4; x++) {
            for (int z = NORTH; z <= STAIR_N + 1; z++) {
                boolean rim = x == c - 1 || x == c + 4 || z == NORTH || z == STAIR_N + 1;
                for (int y = ROOF; y <= ROOF + 3; y++) {
                    if (rim) set(x, y, z, y == ROOF + 2 && z == NORTH && (x == c + 1 || x == c + 2) ? PANE : WALL);
                    else if (!get(x, y, z).isOf(Blocks.IRON_BARS)) set(x, y, z, AIR);
                }
                set(x, ROOF + 4, z, rim ? CAP : PLINTH);
            }
        }
        // Its door, out onto the roof.
        for (int x = c + 1; x <= c + 2; x++) {
            set(x, ROOF, STAIR_N + 1, AIR);
            set(x, ROOF + 1, STAIR_N + 1, AIR);
        }
        set(c + 2, ROOF + 3, STAIR_N, LIGHT);
    }

    /** The glazed bridges across the courtyard on the upper floors, and the ground-floor ways under them into both blocks. */
    private void bridges() {
        for (int[] span : new int[][]{{BRIDGE_N1, BRIDGE_N2}, {BRIDGE_S1, BRIDGE_S2}}) {
            for (int f = 0; f < STOREYS; f++) {
                int y0 = floor(f);
                // Through both blocks' courtyard walls.
                for (int z = span[0]; z <= span[1]; z++) {
                    for (int y = y0; y <= y0 + 2; y++) {
                        set(WEST_X2, y, z, AIR);
                        set(EAST_X1, y, z, AIR);
                    }
                }
                if (f == 0) {
                    for (int x : new int[]{COURT_X1 + 3, COURT_X2 - 3}) {
                        for (int z : new int[]{span[0] - 1, span[1] + 1}) for (int y = y0; y <= y0 + 3; y++) set(x, y, z, WALL);
                    }
                    continue;
                }
                for (int x = COURT_X1; x <= COURT_X2; x++) {
                    for (int z = span[0] - 1; z <= span[1] + 1; z++) {
                        boolean side = z == span[0] - 1 || z == span[1] + 1;
                        set(x, y0 - 1, z, side ? BAND : HALL_FLOOR);
                        for (int ry = 1; ry <= 4; ry++) {
                            int y = y0 - 1 + ry;
                            set(x, y, z, side ? (ry == 1 || ry == 4 || Math.floorMod(x, 4) == 0 ? WALL : PANE) : AIR);
                        }
                        set(x, y0 + 4, z, side ? WALL : Math.floorMod(x, 4) == 2 && z == span[0] + 1 ? LIGHT : CEILING);
                        if (f == STOREYS - 1) {
                            set(x, y0 + 5, z, side ? BAND : PLINTH);
                            if (side) set(x, y0 + 6, z, CAP);
                        }
                    }
                }
            }
        }
        count("bridge");
    }

    /** The covered way over the courtyard on the ground floor, from the front block's corridor to the classroom block's hall. */
    private void coveredWay() {
        int y0 = F1;
        for (int z = WAY_Z1; z <= WAY_Z2; z++) {
            for (int y = y0; y <= y0 + 2; y++) {
                set(WEST_X2, y, z, AIR);
                set(EAST_X1, y, z, AIR);
            }
        }
        for (int x = COURT_X1; x <= COURT_X2; x++) {
            for (int z = WAY_Z1 - 1; z <= WAY_Z2 + 1; z++) {
                boolean rim = z == WAY_Z1 - 1 || z == WAY_Z2 + 1;
                set(x, y0 + 3, z, rim ? BAND : PLINTH);
                if (rim) set(x, y0 + 4, z, CAP);
            }
        }
        for (int x : new int[]{COURT_X1 + 2, COURT_X2 - 2}) {
            for (int z : new int[]{WAY_Z1 - 1, WAY_Z2 + 1}) for (int y = y0; y <= y0 + 2; y++) set(x, y, z, StreetBlocks.SIGN_POLE.getDefaultState());
        }
    }

    /** Balconies along the classroom block's courtyard side, above the ground floor: a slab and a solid parapet. */
    private void balconies() {
        for (int f = 1; f < STOREYS; f++) {
            int y0 = floor(f);
            for (int z = SLOT_Z[0]; z <= SLOT_Z[3] + ROOM_D - 1; z++) {
                set(EAST_X1 - 1, y0 - 1, z, BAND);
                set(EAST_X1 - 2, y0 - 1, z, BAND);
                set(EAST_X1 - 2, y0, z, WALL);
                set(EAST_X1 - 2, y0 + 1, z, CAP);
            }
        }
        for (int z = SLOT_Z[0]; z <= SLOT_Z[3] + ROOM_D - 1; z++) {
            set(EAST_X1 - 1, ROOF - 1, z, BAND);
            set(EAST_X1 - 2, ROOF - 1, z, CAP);
        }
    }

    /**
     * The way in: steps up from the forecourt onto the porch, under a canopy on two posts with the school's name in
     * bronze along its front edge, through the open doors into the entrance hall.
     */
    private void entrance() {
        int y0 = F1;
        for (int z = CANOPY_Z1; z <= CANOPY_Z2; z++) {
            for (int x = CANOPY_X; x < WEST_X1; x++) for (int y = 22; y <= y0 - 1; y++) set(x, y, z, BAND);
        }
        for (int z = DOOR_Z1 - 1; z <= DOOR_Z2 + 1; z++) {
            for (int k = 0; k < 3; k++) {
                int x = CANOPY_X - 2 + k;
                for (int y = 22; y < 22 + k; y++) set(x, y, z, BAND);
                set(x, 22 + k, z, Blocks.QUARTZ_STAIRS.getDefaultState().with(StairsBlock.FACING, Direction.EAST));
            }
        }
        for (int z = CANOPY_Z1; z <= CANOPY_Z2; z++) for (int k = 0; k < 2; k++) if (z < DOOR_Z1 - 1 || z > DOOR_Z2 + 1) set(CANOPY_X - 2 + k, 22, z, HEDGE);
        // The doors, open for the day, with the glass over them.
        for (int z = DOOR_Z1; z <= DOOR_Z2; z++) {
            for (int y = y0; y <= y0 + 2; y++) set(WEST_X1, y, z, AIR);
            set(WEST_X1, y0 + 3, z, PANE);
        }
        // The canopy: a deep slab on two posts at the front.
        int cy = y0 + 4;
        for (int x = CANOPY_X - 1; x < WEST_X1; x++) {
            for (int z = CANOPY_Z1; z <= CANOPY_Z2; z++) {
                boolean rim = x == CANOPY_X - 1 || z == CANOPY_Z1 || z == CANOPY_Z2;
                set(x, cy, z, rim ? WALL : PLINTH);
                if (rim && x == CANOPY_X - 1) set(x, cy + 1, z, CAP);
                if (!rim && Math.floorMod(z, 4) == 1 && x == CANOPY_X + 1) set(x, cy - 1, z, Blocks.END_ROD.getDefaultState());
            }
        }
        for (int z : new int[]{CANOPY_Z1 + 1, CANOPY_Z2 - 1}) for (int y = y0; y < cy; y++) set(CANOPY_X, y, z, WALL);
        // 地熱高等学校, in bronze on the canopy's edge, reading north to south.
        int first = (CANOPY_Z1 + CANOPY_Z2) / 2 - 2;
        for (int i = 0; i < 6; i++) set(CANOPY_X - 2, cy, first + i, SchoolBlocks.numbered(SchoolBlocks.NAME, Direction.WEST, i));
        count("name");
        // The clock high on the front, over the entrance.
        set(WEST_X1 - 1, floor(STOREYS - 1) + 3, (DOOR_Z1 + DOOR_Z2) / 2, SchoolBlocks.facing(SchoolBlocks.CLOCK, Direction.WEST));
    }

    /** The classroom block's door onto the sports ground, out of the middle hall: a landing and steps down. */
    private void eastDoor() {
        int y0 = F1, x = EAST_X2;
        for (int z = -71; z <= -69; z++) {
            for (int y = y0; y <= y0 + 2; y++) set(x, y, z, AIR);
            set(x, y0 + 3, z, PANE);
        }
        for (int z = WAY_Z1; z <= WAY_Z2; z++) {
            for (int dx = 1; dx <= 2; dx++) {
                for (int y = 22; y < y0; y++) set(x + dx, y, z, BAND);
                set(x + dx, y0 + 4, z, LEDGE);
            }
        }
        for (int dx = 1; dx <= 2; dx++) {
            set(x + dx, 22, WAY_Z1 - 1, BAND);
            set(x + dx, 23, WAY_Z1 - 1, STEP.with(StairsBlock.FACING, Direction.SOUTH));
            set(x + dx, 22, WAY_Z1 - 2, STEP.with(StairsBlock.FACING, Direction.SOUTH));
        }
    }

    // ---------------------------------------------------------------- the rooms

    /** The classroom block: classrooms in all sixteen slots, toilets and lobbies at the ends, the middle hall. */
    private void classroomBlock() {
        int bx1 = EAST_X1, cw = School.corridor(1) - 1;
        for (int f = 0; f < STOREYS; f++) {
            int y0 = floor(f);
            for (int s = 0; s < 4; s++) classroom(new Slot(1, f, s), numberAt(1, f, s));
            toilets(bx1, cw, y0, N_TOILET_Z1, N_TOILET_Z2, N_TOILET_Z2 + 1, Direction.SOUTH);
            toilets(bx1, cw, y0, S_TOILET_Z1, S_TOILET_Z2, S_TOILET_Z1 - 1, Direction.NORTH);
            lounge(bx1, y0, f);
        }
    }

    /**
     * A classroom: boards on the floor, the green board on the front wall with the teacher's desk before it, six
     * columns of desks in five rows, a clock and a speaker, notices at the back, both doors open, and the room's plate
     * out in the corridor. Numbered rooms have their desks where {@link School} says the seats are.
     */
    private void classroom(Slot r, int number) {
        int x1 = r.x1(), x2 = r.x2(), z1 = r.z1(), z2 = r.z2(), y = r.y();
        String kind = number == 0 || r.block() == 1 ? "class" : FRONT_ROOMS[r.floor()][r.slot()];
        BlockState desk = switch (kind) {
            case "lab" -> GREY_DESK;
            case "homeec" -> TILES;
            default -> DESK;
        };
        for (int row = 0; row < 5; row++) {
            for (int col = 0; col < 6; col++) {
                int x = x1 + 1 + 2 * col, z = z1 + 4 + 3 * row;
                set(x, y, z, CHAIR);
                set(x, y, z - 1, desk);
            }
        }
        // The board, eight wide, on the front wall.
        int left = x1 + 3, width = 8;
        for (int i = 0; i < width; i++) {
            int column = i == 0 ? 0 : i == width - 1 ? SchoolBlocks.BOARD_WIDTH - 1 : 1 + (i - 1) % (SchoolBlocks.BOARD_WIDTH - 2);
            for (int row = 0; row < 3; row++) set(left + i, y + 1 + row, z1, SchoolBlocks.board(Direction.SOUTH, column, row));
        }
        count("board");
        for (int i = 0; i < 4; i++) set(x1 + 5 + i, y, z1 + 1, SchoolBlocks.numbered(SchoolBlocks.TEACHER_DESK, Direction.SOUTH, i));
        set(x1, y + 3, z1, SchoolBlocks.facing(SchoolBlocks.SPEAKER, Direction.SOUTH));
        set(x1 + 1, y + 3, z1, SchoolBlocks.facing(SchoolBlocks.CLOCK, Direction.SOUTH));
        // Notices along the back wall, over the heads of whoever stands there.
        for (int i = 0; i < 3; i++) set(x1 + 2 + 4 * i, y + 2, z2, SchoolBlocks.numbered(SchoolBlocks.NOTICES, Direction.NORTH, Math.floorMod(number + i + x1, 4)));
        // Both doors, open.
        for (int dz : School.doors(r)) doorInX(x2 + 1, y, dz, true);
        // The plate over the front door, standing out into the corridor.
        if (number > 0) set(x2 + 2, y + 3, z1 + 1, SchoolBlocks.numbered(SchoolBlocks.ROOM_PLATE, Direction.EAST, number - 1));
        // What makes each room what it is, along the front.
        switch (kind) {
            case "lab" -> {
                for (int x = x1 + 1; x <= x1 + 3; x++) set(x, y, z1 + 1, Blocks.BREWING_STAND.getDefaultState());
                set(x1 + 4, y, z1 + 1, Blocks.CAULDRON.getDefaultState());
                set(x1 + 9, y, z1 + 1, Blocks.CAULDRON.getDefaultState());
                for (int x = x1 + 10; x <= x1 + 11; x++) set(x, y, z1 + 1, Blocks.BREWING_STAND.getDefaultState());
                count("lab");
            }
            case "homeec" -> {
                for (int x = x1 + 1; x <= x1 + 3; x++) set(x, y, z1 + 1, Blocks.FURNACE.getDefaultState().with(AbstractFurnaceBlock.FACING, Direction.SOUTH));
                set(x1 + 4, y, z1 + 1, Blocks.CAULDRON.getDefaultState());
                set(x1 + 9, y, z1 + 1, Blocks.CAULDRON.getDefaultState());
                for (int x = x1 + 10; x <= x1 + 11; x++) set(x, y, z1 + 1, Blocks.FURNACE.getDefaultState().with(AbstractFurnaceBlock.FACING, Direction.SOUTH));
                count("home economics");
            }
            case "music" -> {
                set(x1 + 1, y, z1 + 1, Blocks.NOTE_BLOCK.getDefaultState());
                set(x1 + 2, y, z1 + 1, Blocks.NOTE_BLOCK.getDefaultState());
                set(x1 + 3, y, z1 + 1, Blocks.SPRUCE_STAIRS.getDefaultState().with(StairsBlock.FACING, Direction.SOUTH));
                set(x1 + 10, y, z1 + 1, Blocks.JUKEBOX.getDefaultState());
            }
            case "art" -> {
                set(x1 + 1, y, z1 + 1, Blocks.LOOM.getDefaultState());
                set(x1 + 2, y, z1 + 1, Blocks.CARTOGRAPHY_TABLE.getDefaultState());
                set(x1 + 10, y, z1 + 1, Blocks.FLETCHING_TABLE.getDefaultState());
                set(x1 + 11, y, z1 + 1, Blocks.DECORATED_POT.getDefaultState());
            }
            default -> {
                set(x1 + 1, y, z1 + 1, Blocks.POTTED_FERN.getDefaultState());
                set(x1 + 11, y, z1 + 1, GREY_DESK);
            }
        }
        // The two second-year homerooms: the motto over the board, and the class's sheets on the wall by the door.
        if (number == Schedule.HOMEROOM_2A || number == Schedule.HOMEROOM_2A + 1) {
            boolean a = number == Schedule.HOMEROOM_2A;
            set(x1 + 11, y + 3, z1, SchoolBlocks.numbered(SchoolBlocks.CLASS_WALL, Direction.SOUTH, a ? 0 : 2));
            set(x1 + 12, y + 3, z1, SchoolBlocks.numbered(SchoolBlocks.CLASS_WALL, Direction.SOUTH, a ? 1 : 3));
            int[][] sheets = {{z1 + 5, 4}, {z1 + 6, 5}, {z2 - 6, 8}, {z2 - 3, a ? 6 : 7}};
            for (int[] sheet : sheets) set(x2, y + 2, sheet[0], SchoolBlocks.numbered(SchoolBlocks.CLASS_WALL, Direction.WEST, sheet[1]));
            count("homeroom");
        }
        count("classroom");
    }

    /** Girls' and boys' toilets side by side at a block's end, their doors in the wall onto the lobby. */
    private void toilets(int bx1, int cw, int y0, int z1, int z2, int wallZ, Direction toLobby) {
        int split = bx1 + 7;
        boolean lobbySouth = toLobby == Direction.SOUTH;
        int far = lobbySouth ? z1 : z2, near = lobbySouth ? z2 : z1;
        for (int x = bx1 + 1; x < cw; x++) for (int z = z1; z <= z2; z++) set(x, y0 - 1, z, TILES);
        wallZ(split, z1, z2, y0);
        for (int half = 0; half < 2; half++) {
            int a = half == 0 ? bx1 + 1 : split + 1, end = half == 0 ? split - 1 : cw - 1;
            int door = a + 2;
            doorInZ(door, y0, wallZ, toLobby);
            for (int x = a; x <= end; x++) if (x != door && Math.abs(x - door) <= 2) set(x, y0, near, BASIN);
            for (int x = a; x <= end; x += 2) {
                set(x, y0, far, Blocks.HOPPER.getDefaultState());
                if (x + 1 <= end) for (int y = y0; y <= y0 + 2; y++) set(x + 1, y, far, WALL);
            }
        }
        set(split, y0 + 2, wallZ + (lobbySouth ? 1 : -1), SchoolBlocks.numbered(SchoolBlocks.NOTICES, toLobby, 1));
        count("toilets");
    }

    /** The classroom block's middle hall on each floor: benches along its walls and noticeboards over them. */
    private void lounge(int bx1, int y0, int f) {
        for (int x = bx1 + 5; x <= bx1 + 11; x++) {
            if (Math.floorMod(x, 3) == 0) continue;
            for (int z : new int[]{HALL_Z1, HALL_Z2}) {
                set(x, y0, z, Blocks.BIRCH_SLAB.getDefaultState());
                set(x, y0 + 2, z, SchoolBlocks.numbered(SchoolBlocks.NOTICES, z == HALL_Z1 ? Direction.SOUTH : Direction.NORTH, Math.floorMod(x + f, 4)));
            }
        }
        set(bx1 + 9, y0 + 1, N_LOBBY_Z2, SchoolBlocks.numbered(SchoolBlocks.NOTICES, Direction.NORTH, f % 4));
        set(bx1 + 9, y0 + 1, S_LOBBY_Z1, SchoolBlocks.numbered(SchoolBlocks.NOTICES, Direction.SOUTH, (f + 1) % 4));
    }

    /** The front block, floor by floor: the numbered special rooms as classrooms, and everything else by what it is. */
    private void frontBlock() {
        int bx1 = WEST_X1, cw = School.corridor(0) - 1;
        for (int f = 0; f < STOREYS; f++) {
            int y0 = floor(f);
            for (int s = 0; s < 4; s++) {
                int number = numberAt(0, f, s);
                if (number > 0) {
                    classroom(new Slot(0, f, s), number);
                    continue;
                }
                String what = FRONT_ROOMS[f][s];
                int z1 = SLOT_Z[s], z2 = z1 + ROOM_D - 1;
                if (what.equals("library")) z2 = LIBRARY_Z2;
                if (!what.equals("genkan")) doorInX(cw, y0, z1 + 2, true);
                switch (what) {
                    case "cafeteria" -> cafeteria(y0);
                    case "genkan" -> genkan(y0);
                    case "staff" -> staffRoom(y0, z1, z2);
                    case "heads" -> heads(y0, z1, z2, cw);
                    case "library" -> library(y0, z1, z2);
                    case "computers" -> computers(y0, z1, z2);
                    case "darkroom" -> darkroom(y0, z1, z2, cw);
                    case "council" -> council(y0, z1, z2);
                    case "av" -> av(y0, z1, z2);
                    case "band" -> band(y0, z1, z2);
                    default -> store(y0, z1, z2);
                }
            }
            // The north end: the kitchen behind the cafeteria, and store rooms upstairs.
            doorInX(cw, y0, N_LOBBY_Z1 + 2, true);
            if (f == 0) kitchen(y0);
            else store(y0, N_TOILET_Z1, N_LOBBY_Z2);
            // The middle: the office on the ground floor, the library's far end above it, then store rooms.
            if (f == 0) office(y0, cw);
            else if (f > 1) {
                doorInX(cw, y0, HALL_Z1 + 2, true);
                store(y0, HALL_Z1, HALL_Z2);
            }
            // The south end: toilets, their doors off the corridor.
            int split = S_LOBBY_Z2 + 1;
            for (int x = bx1 + 1; x < cw; x++) for (int z = S_LOBBY_Z1; z <= S_TOILET_Z2; z++) set(x, y0 - 1, z, TILES);
            for (int[] t : new int[][]{{S_LOBBY_Z1, split - 1}, {split + 1, S_TOILET_Z2}}) {
                int dz = (t[0] + t[1]) / 2;
                doorInX(cw, y0, dz, false);
                for (int z = t[0]; z <= t[1]; z += 2) {
                    set(bx1 + 1, y0, z, Blocks.HOPPER.getDefaultState());
                    if (z + 1 <= t[1]) for (int y = y0; y <= y0 + 2; y++) set(bx1 + 1, y, z + 1, WALL);
                }
                for (int z = t[0]; z <= t[1]; z++) if (Math.abs(z - dz) == 2) set(cw - 1, y0, z, BASIN);
            }
        }
    }

    /**
     * The cafeteria: six long tables in two columns of three, chairs down both sides, the serving hatch in the north
     * wall onto the kitchen with the counter the queue stops at.
     */
    private void cafeteria(int y0) {
        for (int x = CAFE_X1; x <= CAFE_X2; x++) for (int z = CAFE_Z1; z <= CAFE_Z2; z++) set(x, y0 - 1, z, TILES);
        for (int[] t : LUNCH_TABLES) {
            for (int x = t[0]; x <= t[1]; x++) {
                set(x, y0, t[2], Blocks.QUARTZ_STAIRS.getDefaultState().with(StairsBlock.FACING, Direction.NORTH));
                set(x, y0, t[3], Blocks.QUARTZ_STAIRS.getDefaultState().with(StairsBlock.FACING, Direction.SOUTH));
                for (int z = t[2] + 1; z < t[3]; z++) set(x, y0, z, Blocks.RED_STAINED_GLASS.getDefaultState());
            }
        }
        // The hatch: a counter, open over it, the glass over that.
        for (int x = HATCH_X1; x <= HATCH_X2; x++) {
            set(x, y0, HATCH_Z, Blocks.SMOOTH_QUARTZ.getDefaultState());
            set(x, y0 + 1, HATCH_Z, AIR);
            set(x, y0 + 2, HATCH_Z, PANE);
        }
        set(CAFE_X2, y0 + 2, CAFE_Z1, SchoolBlocks.numbered(SchoolBlocks.NOTICES, Direction.SOUTH, 3));
        set(CAFE_X1 + 1, y0 + 3, CAFE_Z1, SchoolBlocks.facing(SchoolBlocks.CLOCK, Direction.SOUTH));
        count("cafeteria");
    }

    /** The kitchen behind the hatch: ranges and sinks along the far wall, two tall fridges, a work table, and the cook's place at the hatch. */
    private void kitchen(int y0) {
        int z1 = N_TOILET_Z1;
        for (int x = WEST_X1 + 1; x <= WEST_X1 + ROOM_W; x++) for (int z = z1; z <= N_LOBBY_Z2; z++) set(x, y0 - 1, z, TILES);
        for (int x = WEST_X1 + 1; x <= WEST_X1 + 10; x++) {
            set(x, y0, z1, x % 3 == 0 ? Blocks.WATER_CAULDRON.getDefaultState() : Blocks.SMOKER.getDefaultState().with(AbstractFurnaceBlock.FACING, Direction.SOUTH));
        }
        for (int z = z1; z <= z1 + 1; z++) {
            BlockState fridge = Blocks.IRON_DOOR.getDefaultState().with(DoorBlock.FACING, Direction.WEST);
            set(WEST_X1 + 12, y0, z, fridge.with(DoorBlock.HALF, DoubleBlockHalf.LOWER));
            set(WEST_X1 + 12, y0 + 1, z, fridge.with(DoorBlock.HALF, DoubleBlockHalf.UPPER));
        }
        for (int x = WEST_X1 + 3; x <= WEST_X1 + 9; x++) for (int z = z1 + 3; z <= z1 + 4; z++) set(x, y0, z, Blocks.SMOOTH_QUARTZ.getDefaultState());
        count("kitchen");
    }

    /** The entrance hall: stone underfoot inside the doors, banks of shoe shelves, duckboards to step up onto, umbrella stands. */
    private void genkan(int y0) {
        int z1 = SLOT_Z[1], z2 = z1 + ROOM_D - 1, cw = School.corridor(0) - 1;
        for (int x = WEST_X1 + 1; x <= WEST_X1 + ROOM_W; x++) {
            for (int z = z1; z <= z2; z++) set(x, y0 - 1, z, x <= LOCKER_X2 ? DOMA : x <= LOCKER_X2 + 3 ? SchoolBlocks.SUNOKO.getDefaultState() : HALL_FLOOR);
        }
        // Pigeonholes for the other years' shoes; the numbered lockers (Town) go between them.
        for (int[] bank : new int[][]{{z1, 0}, {-87, 1}, {-79, 0}, {z2, 1}}) {
            Direction facing = bank[1] == 0 ? Direction.SOUTH : Direction.NORTH;
            for (int x = LOCKER_X1; x <= LOCKER_X2; x++) {
                for (int y = y0; y <= y0 + 2; y++) set(x, y, bank[0], SchoolBlocks.numbered(SchoolBlocks.CUBBY, facing, Math.floorMod(x * 3 + y + bank[0], 4)));
            }
        }
        count("shoe shelves");
        set(WEST_X1 + 2, y0, DOOR_Z1 - 1, SchoolBlocks.numbered(SchoolBlocks.UMBRELLA_STAND, Direction.EAST, 0));
        set(WEST_X1 + 2, y0, DOOR_Z2 + 1, SchoolBlocks.numbered(SchoolBlocks.UMBRELLA_STAND, Direction.EAST, 1));
        set(cw - 1, y0 + 1, z1 + 2, SchoolBlocks.numbered(SchoolBlocks.NOTICES, Direction.WEST, 0));
        set(cw - 1, y0 + 1, z1 + 3, SchoolBlocks.numbered(SchoolBlocks.NOTICES, Direction.WEST, 1));
        set(cw - 1, y0 + 3, z1 + 4, SchoolBlocks.facing(SchoolBlocks.CLOCK, Direction.WEST));
        // The office's window onto the hall.
        for (int x = WEST_X1 + 6; x <= WEST_X1 + 10; x++) {
            set(x, y0 + 1, z2 + 1, PANE);
            set(x, y0 + 2, z2 + 1, PANE);
        }
        count("genkan");
    }

    /** The office: desks, the copier, the window onto the entrance hall. */
    private void office(int y0, int cw) {
        doorInX(cw, y0, HALL_Z1 + 2, true);
        for (int x = WEST_X1 + 2; x <= WEST_X1 + 9; x++) {
            if (x == WEST_X1 + 7) continue;
            set(x, y0, HALL_Z1 + 5, GREY_DESK);
            set(x, y0, HALL_Z1 + 7, GREY_DESK);
        }
        set(WEST_X1 + 1, y0, HALL_Z2, Blocks.IRON_BLOCK.getDefaultState());
        set(WEST_X1 + 11, y0, HALL_Z2, SHELF);
        set(WEST_X1 + 11, y0 + 1, HALL_Z2, SHELF);
        set(WEST_X1 + 12, y0 + 2, HALL_Z1, SchoolBlocks.facing(SchoolBlocks.CLOCK, Direction.SOUTH));
    }

    /** The staff room: islands of grey desks facing each other, the timetable board at the front. */
    private void staffRoom(int y0, int z1, int z2) {
        int keepZ = (z1 + z2) / 2;
        for (int z : new int[]{z1 + 3, z1 + 4, z1 + 7, z1 + 8, z2 - 5, z2 - 4, z2 - 1}) {
            if (z == keepZ) continue;
            for (int x = WEST_X1 + 2; x <= WEST_X1 + 9; x++) {
                if (x == WEST_X1 + 7) continue;
                set(x, y0, z, GREY_DESK);
                if (Math.floorMod(x + z, 3) == 0) set(x, y0 + 1, z, Blocks.WHITE_CARPET.getDefaultState());
            }
        }
        for (int i = 0; i < 8; i++) {
            int column = i == 0 ? 0 : i == 7 ? SchoolBlocks.BOARD_WIDTH - 1 : 1 + (i - 1) % (SchoolBlocks.BOARD_WIDTH - 2);
            for (int row = 0; row < 3; row++) set(WEST_X1 + 2 + i, y0 + 1 + row, z1, SchoolBlocks.board(Direction.SOUTH, column, row));
        }
        set(WEST_X1 + 11, y0 + 3, z1, SchoolBlocks.facing(SchoolBlocks.CLOCK, Direction.SOUTH));
        set(WEST_X1 + 1, y0, z2, SHELF);
        set(WEST_X1 + 1, y0 + 1, z2, SHELF);
        set(WEST_X1 + 3, y0 + 1, z2, SchoolBlocks.numbered(SchoolBlocks.NOTICES, Direction.NORTH, 2));
        set(School.corridor(0), y0 + 3, z1 + 1, SchoolBlocks.numbered(SchoolBlocks.ROOM_PLATE, Direction.EAST, 13));
        count("staff room");
    }

    /** The head's office (a desk, shelves, the sofas for visitors on a red carpet) and the nurse's room beside it. */
    private void heads(int y0, int z1, int z2, int cw) {
        wallX(WEST_X1 + 1, cw - 1, y0, PRINCIPAL_Z2 + 1);
        int keepZ = (z1 + PRINCIPAL_Z2) / 2;
        for (int x = WEST_X1 + 1; x <= cw - 1; x++) for (int z = z1; z <= PRINCIPAL_Z2; z++) if (z != keepZ && x != cw - 1) set(x, y0, z, Blocks.RED_CARPET.getDefaultState());
        for (int i = 0; i < 4; i++) set(WEST_X1 + 2 + i, y0, z1 + 1, SchoolBlocks.numbered(SchoolBlocks.TEACHER_DESK, Direction.SOUTH, i));
        for (int x = WEST_X1 + 1; x <= WEST_X1 + 6; x++) {
            set(x, y0, z1, SHELF);
            set(x, y0 + 1, z1, SHELF);
        }
        for (int x = WEST_X1 + 2; x <= WEST_X1 + 4; x++) {
            set(x, y0, PRINCIPAL_Z2, Blocks.RED_WOOL.getDefaultState());
            set(x, y0, PRINCIPAL_Z2 - 2, Blocks.DARK_OAK_SLAB.getDefaultState());
        }
        // The nurse's room: beds behind curtains along the windows, a desk, a basin.
        doorInX(cw, y0, PRINCIPAL_Z2 + 3, true);
        for (int x = WEST_X1 + 1; x <= cw - 1; x++) for (int z = PRINCIPAL_Z2 + 2; z <= z2; z++) set(x, y0 - 1, z, TILES);
        for (int z : new int[]{PRINCIPAL_Z2 + 2, z2 - 1}) {
            for (int x = WEST_X1 + 1; x <= WEST_X1 + 2; x++) {
                set(x, y0, z, Blocks.WHITE_WOOL.getDefaultState());
                set(x, y0 + 1, z, Blocks.WHITE_CARPET.getDefaultState());
            }
            set(WEST_X1 + 3, y0, z, PANE);
            set(WEST_X1 + 3, y0 + 1, z, PANE);
        }
        set(WEST_X1 + 6, y0, z2, GREY_DESK);
        set(WEST_X1 + 9, y0, z2, BASIN);
        set(School.corridor(0), y0 + 3, PRINCIPAL_Z2 + 2, SchoolBlocks.numbered(SchoolBlocks.ROOM_PLATE, Direction.EAST, 14));
        count("head's office");
    }

    /** The library: shelves along the walls and in bays off the windows, reading tables down the middle, the counter by the door. */
    private void library(int y0, int z1, int z2) {
        int keepZ = (z1 + z2) / 2, c = School.corridor(0);
        for (int z = z1; z <= z2; z++) {
            for (int x = WEST_X1 + 1; x <= c - 3; x++) {
                if (z == keepZ) continue;
                boolean wall = z == z1 || z == z2;
                boolean bay = x > WEST_X1 + 1 && x <= WEST_X1 + 4 && Math.floorMod(z - z1, 4) == 2;
                if (wall || bay) for (int y = y0; y <= y0 + 2; y++) set(x, y, z, SHELF);
            }
        }
        for (int z = z1 + 3; z <= z2 - 3; z++) {
            if (Math.abs(z - keepZ) <= 1 || Math.floorMod(z - z1, 5) == 0) continue;
            for (int x = WEST_X1 + 7; x <= WEST_X1 + 9; x++) set(x, y0, z, Blocks.DARK_OAK_PLANKS.getDefaultState());
            set(WEST_X1 + 6, y0, z, Blocks.SPRUCE_STAIRS.getDefaultState().with(StairsBlock.FACING, Direction.WEST));
            set(WEST_X1 + 10, y0, z, Blocks.SPRUCE_STAIRS.getDefaultState().with(StairsBlock.FACING, Direction.EAST));
        }
        set(c - 3, y0, z1 + 4, Blocks.LECTERN.getDefaultState().with(LecternBlock.FACING, Direction.EAST));
        set(c, y0 + 3, z1 + 1, SchoolBlocks.numbered(SchoolBlocks.ROOM_PLATE, Direction.EAST, 12));
        count("library");
    }

    /** The computer room: rows of desks with screens, all facing the front. */
    private void computers(int y0, int z1, int z2) {
        int keepZ = (z1 + z2) / 2;
        for (int z = z1 + 3; z <= z2 - 1; z += 3) {
            if (z == keepZ) continue;
            for (int x = WEST_X1 + 2; x <= WEST_X1 + 10; x++) {
                if (x == WEST_X1 + 6) continue;
                set(x, y0, z, GREY_DESK);
                set(x, y0 + 1, z, Blocks.BLACK_STAINED_GLASS_PANE.getDefaultState());
                if (z + 1 != keepZ) set(x, y0, z + 1, Blocks.BIRCH_STAIRS.getDefaultState().with(StairsBlock.FACING, Direction.SOUTH));
            }
        }
        for (int x = WEST_X1 + 4; x <= WEST_X1 + 9; x++) for (int y = y0 + 1; y <= y0 + 2; y++) set(x, y, z1, Blocks.WHITE_WOOL.getDefaultState());
        set(WEST_X1 + 1, y0 + 3, z1, SchoolBlocks.facing(SchoolBlocks.CLOCK, Direction.SOUTH));
        count("computer room");
    }

    /** The darkroom (blacked out, a red light, the trays) and the photography club's room next to it. */
    private void darkroom(int y0, int z1, int z2, int cw) {
        wallX(WEST_X1 + 1, cw - 1, y0, DARKROOM_Z2 + 1);
        for (int x = WEST_X1 + 1; x <= cw - 1; x++) {
            for (int z = z1; z <= DARKROOM_Z2; z++) {
                set(x, y0 - 1, z, Blocks.BLACK_CONCRETE.getDefaultState());
                set(x, y0 + 4, z, Blocks.BLACK_CONCRETE.getDefaultState());
            }
        }
        for (int z = z1; z <= DARKROOM_Z2; z++) for (int y = y0 + 1; y <= y0 + 3; y++) set(WEST_X1 + 1, y, z, Blocks.BLACK_WOOL.getDefaultState());
        set(WEST_X1 + 6, y0 + 4, (z1 + DARKROOM_Z2) / 2, Blocks.REDSTONE_LAMP.getDefaultState().with(RedstoneLampBlock.LIT, true));
        for (int x = WEST_X1 + 3; x <= WEST_X1 + 6; x++) set(x, y0, z1, Blocks.WATER_CAULDRON.getDefaultState());
        for (int x = WEST_X1 + 3; x <= WEST_X1 + 6; x++) set(x, y0, DARKROOM_Z2, Blocks.BLACK_STAINED_GLASS.getDefaultState());
        // The club's room: a door of its own, a big table, the photos on the wall.
        doorInX(cw, y0, z2 - 3, false);
        for (int x = WEST_X1 + 4; x <= WEST_X1 + 8; x++) for (int z = DARKROOM_Z2 + 4; z <= DARKROOM_Z2 + 6; z++) set(x, y0, z, Blocks.DARK_OAK_PLANKS.getDefaultState());
        set(WEST_X1 + 2, y0 + 1, z2, SchoolBlocks.numbered(SchoolBlocks.CLASS_WALL, Direction.NORTH, 6));
        set(WEST_X1 + 3, y0 + 1, z2, SchoolBlocks.numbered(SchoolBlocks.CLASS_WALL, Direction.NORTH, 7));
        count("darkroom");
    }

    /** The student council's room: long tables. */
    private void council(int y0, int z1, int z2) {
        int keepZ = (z1 + z2) / 2;
        for (int x = WEST_X1 + 3; x <= WEST_X1 + 9; x++) {
            for (int z = z1 + 3; z <= z1 + 5; z++) set(x, y0, z, Blocks.DARK_OAK_PLANKS.getDefaultState());
            for (int z = keepZ + 3; z <= keepZ + 5; z++) set(x, y0, z, Blocks.DARK_OAK_PLANKS.getDefaultState());
        }
        set(School.corridor(0), y0 + 3, z1 + 1, SchoolBlocks.numbered(SchoolBlocks.ROOM_PLATE, Direction.EAST, 15));
        set(WEST_X1 + 2, y0 + 1, z2, SchoolBlocks.numbered(SchoolBlocks.NOTICES, Direction.NORTH, 1));
    }

    /** The audio-visual room: a screen and rows of seats. */
    private void av(int y0, int z1, int z2) {
        int keepZ = (z1 + z2) / 2;
        for (int x = WEST_X1 + 2; x <= WEST_X1 + 10; x++) for (int y = y0 + 1; y <= y0 + 3; y++) set(x, y, z1, Blocks.WHITE_WOOL.getDefaultState());
        for (int z = z1 + 4; z <= z2 - 1; z += 2) {
            if (z == keepZ) continue;
            for (int x = WEST_X1 + 2; x <= WEST_X1 + 9; x++) if (x != WEST_X1 + 6) set(x, y0, z, Blocks.RED_WOOL.getDefaultState());
        }
    }

    /** The band's room: chairs in rows, music stands, the drums. */
    private void band(int y0, int z1, int z2) {
        int keepZ = (z1 + z2) / 2;
        for (int x = WEST_X1 + 2; x <= WEST_X1 + 10; x += 2) {
            for (int z : new int[]{z1 + 4, z1 + 6, keepZ + 3, keepZ + 5}) {
                set(x, y0, z, Blocks.SPRUCE_STAIRS.getDefaultState().with(StairsBlock.FACING, Direction.SOUTH));
                set(x, y0, z - 1, StreetBlocks.SIGN_POLE.getDefaultState());
            }
        }
        set(WEST_X1 + 2, y0, z1 + 1, Blocks.NOTE_BLOCK.getDefaultState());
        set(WEST_X1 + 3, y0, z1 + 1, Blocks.NOTE_BLOCK.getDefaultState());
        set(WEST_X1 + 9, y0, z1 + 1, Blocks.JUKEBOX.getDefaultState());
    }

    /** A store room: shelves round the walls. */
    private void store(int y0, int z1, int z2) {
        int keepZ = (z1 + z2) / 2, c = School.corridor(0);
        for (int z = z1; z <= z2; z++) {
            for (int x = WEST_X1 + 1; x <= c - 3; x++) {
                if (z == keepZ || x > WEST_X1 + 2 && z > z1 && z < z2) continue;
                set(x, y0, z, SHELF);
                if (Math.floorMod(x + z, 3) == 0) set(x, y0 + 1, z, SHELF);
            }
        }
    }

    // ---------------------------------------------------------------- corridors and the roof

    /** Down every corridor: noticeboards between the doors, a hydrant box and an extinguisher on each floor, the speakers. */
    private void corridors() {
        int sheet = 0;
        for (int b = 0; b < 2; b++) {
            int c = School.corridor(b), outer = c + 3;
            for (int f = 0; f < STOREYS; f++) {
                int y0 = floor(f);
                set(outer, y0 + 1, -80, SchoolBlocks.facing(SchoolBlocks.HYDRANT, Direction.WEST));
                set(outer, y0, -79, SchoolBlocks.facing(SchoolBlocks.EXTINGUISHER, Direction.WEST));
                for (int s = 0; s < 4; s++) {
                    int z = SLOT_Z[s] + 7;
                    if (get(c - 1, y0 + 1, z).isOf(Blocks.WHITE_WOOL) && get(c - 1, y0 + 1, z + 1).isOf(Blocks.WHITE_WOOL)) {
                        set(c, y0 + 1, z, SchoolBlocks.numbered(SchoolBlocks.NOTICES, Direction.EAST, sheet++ % 4));
                        set(c, y0 + 1, z + 1, SchoolBlocks.numbered(SchoolBlocks.NOTICES, Direction.EAST, sheet++ % 4));
                    }
                }
                set(c, y0 + 3, -96, SchoolBlocks.facing(SchoolBlocks.SPEAKER, Direction.EAST));
            }
        }
    }

    /** On the front block's roof, the water tank and the solar panels. */
    private void roofTop() {
        int x0 = WEST_X1 + 3, z0 = -63;
        for (int x = x0; x <= x0 + 2; x++) {
            for (int z = z0; z <= z0 + 2; z++) {
                boolean corner = (x == x0 || x == x0 + 2) && (z == z0 || z == z0 + 2);
                if (corner) set(x, ROOF, z, StreetBlocks.SIGNAL_POLE.getDefaultState());
                for (int y = ROOF + 1; y <= ROOF + 2; y++) set(x, y, z, SchoolBlocks.TANK.getDefaultState());
                set(x, ROOF + 3, z, CAP);
            }
        }
        set(x0 + 1, ROOF + 3, z0 + 1, Blocks.IRON_TRAPDOOR.getDefaultState());
        for (int y = ROOF + 1; y <= ROOF + 2; y++) set(x0 + 1, y, z0 - 1, Blocks.LADDER.getDefaultState().with(LadderBlock.FACING, Direction.NORTH));
        count("water tank");
        for (int z = NORTH + 3; z <= SOUTH - 3; z++) {
            if (z >= z0 - 3 && z <= z0 + 4 || Math.floorMod(z - NORTH, 5) == 4) continue;
            for (int x = WEST_X1 + 3; x <= WEST_X2 - 3; x++) set(x, ROOF, z, Blocks.DAYLIGHT_DETECTOR.getDefaultState());
        }
        count("solar panels");
    }

    // ---------------------------------------------------------------- outside

    private void outside() {
        flags();
        gate();
        streetBoard();
        podium();
        banners();
        bicycleShed();
        downpipes();
        trees();
    }

    /** Two flagpoles either side of the forecourt, the school's flag and the Hinomaru. */
    private void flags() {
        int n = 0;
        for (int z : new int[]{CANOPY_Z1 - 2, CANOPY_Z2 + 2}) {
            int x = RING_W + 3;
            for (int i = 0; i < POLE; i++) set(x, 22 + i, z, StreetBlocks.SIGN_POLE.getDefaultState());
            set(x, 22 + POLE, z, Blocks.LIGHTNING_ROD.getDefaultState());
            set(x, 21, z, BAND);
            set(x + 1, 22 + POLE - 2, z, SchoolBlocks.numbered(SchoolBlocks.FLAG, Direction.EAST, n++));
        }
        placed.put("flags", n);
    }

    /** Pillars either side of the way in, the name plate on the north one, and the gate rolled back along the fence. */
    private void gate() {
        for (int z : new int[]{GATE_NORTH, GATE_SOUTH}) {
            for (int y = GATE_Y - 1; y <= GATE_Y + 2; y++) set(GATE_X, y, z, Blocks.STONE_BRICKS.getDefaultState());
            set(GATE_X, GATE_Y + 3, z, CAP);
        }
        int plateX = GATE_X - 1;
        if (air(plateX, GATE_Y + 1, GATE_NORTH) && air(plateX, GATE_Y + 2, GATE_NORTH)) {
            set(plateX, GATE_Y + 1, GATE_NORTH, SchoolBlocks.numbered(SchoolBlocks.GATE_PLATE, Direction.WEST, 0));
            set(plateX, GATE_Y + 2, GATE_NORTH, SchoolBlocks.numbered(SchoolBlocks.GATE_PLATE, Direction.WEST, 1));
        }
        int rolled = 0;
        for (int z = GATE_NORTH - 1; z >= GATE_NORTH - 5; z--) {
            set(GATE_X + 1, 22, z, SchoolBlocks.facing(SchoolBlocks.SLIDING_GATE, Direction.EAST));
            rolled++;
        }
        placed.put("gate", rolled);
    }

    /** The school's glass-fronted noticeboard on the street side of the fence, a few steps north of the gate. */
    private void streetBoard() {
        int x = GATE_X - 1;
        for (int z = GATE_NORTH - 6; z <= GATE_NORTH - 3; z++) {
            int y = floorAt(x, z);
            if (y < 0 || floorAt(x, z + 1) != y) continue;
            if (!(open(x, y, z) && open(x, y, z + 1) && air(x, y + 2, z) && air(x, y + 2, z + 1) && !near(x, y, z, 1) && !near(x, y, z + 1, 1))) continue;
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
                set(x, y, z, SchoolBlocks.numbered(SchoolBlocks.PODIUM, Direction.EAST, 0));
                set(x, y, z + 1, SchoolBlocks.numbered(SchoolBlocks.PODIUM, Direction.EAST, 1));
                count("podium");
                return;
            }
        }
    }

    /** 懸垂幕: two long banners down the classroom block's side that faces the sports ground, from the parapet. */
    private void banners() {
        int x = EAST_X2 + 1;
        int[] at = {SLOT_Z[1] + 2, SLOT_Z[2] + 12};
        for (int i = 0; i < at.length; i++) {
            for (int k = 0; k < SchoolBlocks.BANNER_LENGTH; k++) set(x, ROOF - 1 - k, at[i], SchoolBlocks.numbered(SchoolBlocks.BANNER, Direction.EAST, k + 8 * i));
        }
        placed.put("banners", at.length);
    }

    /** 駐輪場: a long row of bicycles under a corrugated roof on steel posts, on the lawn south of the forecourt. */
    private void bicycleShed() {
        int x1 = LOT_X1 + 2, x2 = x1 + 1, z1 = -60, z2 = -40, y = 22;
        Direction facing = Direction.EAST;
        int bikes = 0;
        for (int z = z1; z <= z2; z++) {
            for (int x = x1; x <= x2; x++) set(x, y - 1, z, BAND);
            for (int x = x1 - 1; x <= x2 + 1; x++) set(x, y + 3, z, SchoolBlocks.facing(SchoolBlocks.SHED_ROOF, facing));
            boolean post = z == z1 || z == z2 || (z - z1) % 5 == 0;
            if (post) {
                for (int yy = y; yy < y + 3; yy++) {
                    set(x1, yy, z, StreetBlocks.SIGN_POLE.getDefaultState());
                    set(x2, yy, z, StreetBlocks.SIGN_POLE.getDefaultState());
                }
                continue;
            }
            int seed = Math.floorMod(z * 31 + x1 * 17, 7);
            if (seed == 3) continue;
            set(x2, y, z, SchoolBlocks.numbered(SchoolBlocks.BICYCLE, facing, Math.floorMod(z * 5 + seed, SchoolBlocks.BIKE_COLOURS)));
            set(x1, y, z, SchoolBlocks.numbered(SchoolBlocks.BICYCLE, facing, SchoolBlocks.BIKE_BACK));
            bikes++;
        }
        placed.put("bicycles", bikes);
    }

    /** From the parapet down to the ground at the ends of both long fronts. */
    private void downpipes() {
        for (int[] d : new int[][]{{WEST_X1 - 1, NORTH + 1, 0}, {WEST_X1 - 1, SOUTH - 1, 0}, {EAST_X2 + 1, NORTH + 1, 1}, {EAST_X2 + 1, SOUTH - 1, 1}}) {
            Direction out = d[2] == 0 ? Direction.WEST : Direction.EAST;
            for (int y = 23; y <= GUTTER; y++) set(d[0], y, d[1], SchoolBlocks.numbered(SchoolBlocks.DOWNPIPE, out, 0));
            set(d[0], 22, d[1], SchoolBlocks.numbered(SchoolBlocks.DOWNPIPE, out, 1));
            count("downpipe");
        }
    }

    /** Cherry trees along the front lawn and the north edge of the lot. */
    private void trees() {
        var features = world.getRegistryManager().get(RegistryKeys.CONFIGURED_FEATURE);
        var random = net.minecraft.util.math.random.Random.create(0x5C400L);
        int grown = 0;
        int[][] spots = {{LOT_X1 + 4, -126}, {LOT_X1 + 4, -116}, {LOT_X1 + 4, -106}, {LOT_X1 + 4, -96}, {LOT_X1 + 4, -70}, {LOT_X1 + 4, -32}, {LOT_X1 + 4, -22},
                {LOT_X1 + 4, -13}, {-612, CLEAR_Z1 + 3}, {-592, CLEAR_Z1 + 3}, {-572, CLEAR_Z1 + 3}};
        for (int[] s : spots) {
            BlockPos at = new BlockPos(s[0], 22, s[1]);
            if (near(s[0], 22, s[1], 2)) continue;
            if (features.getOrEmpty(TreeConfiguredFeatures.CHERRY).map(f -> f.generate(world, world.getChunkManager().getChunkGenerator(), random, at)).orElse(false)) grown++;
        }
        placed.put("trees", grown);
    }

    /** Joins up everything that joins to its neighbours: the panes, the rails, the fences, the stairs' corners. */
    private void join() {
        int joined = 0;
        for (int x = CLEAR_X1 - 1; x <= CLEAR_X2 + 1; x++) {
            for (int z = CLEAR_Z1 - 1; z <= CLEAR_Z2 + 1; z++) {
                for (int y = 21; y <= CLEAR_TOP; y++) {
                    BlockState s = world.getBlockState(cursor.set(x, y, z));
                    Block block = s.getBlock();
                    if (!(block instanceof PaneBlock || block instanceof FenceBlock || block instanceof WallBlock || block instanceof StairsBlock)) continue;
                    BlockPos at = cursor.toImmutable();
                    BlockState joinedState = Block.postProcessState(s, world, at);
                    if (joinedState != s) {
                        world.setBlockState(at, joinedState, FLAGS);
                        joined++;
                    }
                }
            }
        }
        placed.put("joined", joined);
    }

    // ---------------------------------------------------------------- helpers

    /** The level a person stands at on open ground here: the first air above something solid, below the second floor. */
    private int floorAt(int x, int z) {
        for (int y = 30; y > 18; y--) {
            if (clear(x, y, z) && solidGround(x, y - 1, z)) return y;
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

    private boolean solidGround(int x, int y, int z) {
        BlockState s = get(x, y, z);
        return !s.isAir() && !s.isReplaceable() && s.isOpaque();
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
