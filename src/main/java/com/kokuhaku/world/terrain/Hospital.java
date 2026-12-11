package com.kokuhaku.world.terrain;

import com.kokuhaku.block.PlaceBlocks;
import net.minecraft.block.BedBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.DoorBlock;
import net.minecraft.block.StairsBlock;
import net.minecraft.block.TrapdoorBlock;
import net.minecraft.block.VineBlock;
import net.minecraft.block.enums.BedPart;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import static com.kokuhaku.world.terrain.Places.AIR;

/**
 * The old Yamane hospital (山根病院), out past the fields south-west of Tanohara where the woods begin: three storeys
 * of concrete, shut for years and left. A wire fence round it that someone's pulled a gap in; a car park gone to grass,
 * one truck still in it. Inside, a corridor down the middle of each floor with the rooms off it: the lobby and the
 * reception counter on the ground floor, wards with their rusted beds above, the stairwell at the east end. Paper
 * everywhere. Most of the windows are gone. Most of the lights are dead, not all.
 *
 * There's no sign to it. The path just goes there.
 */
final class Hospital extends Hamlets.Hamlet {
    /** The building's walls. */
    static final int X0 = -1080, X1 = -1046, Z0 = 78, Z1 = 92;
    /** The corridor's walls, either side of it, and the walls between the rooms. */
    static final int CW = 83, CE = 87;
    static final int[] PARTS = {-1073, -1066, -1059, -1052};
    /** The stairwell, between the last partition and the east wall. */
    static final int SX0 = -1051, SX1 = -1047;
    /** The yard inside the fence, and where the path comes through it. */
    static final int FX0 = -1084, FZ0 = 70, FX1 = -1036, FZ1 = 126, GAP0 = 109, GAP1 = 114;
    /** How high a storey is, floor to floor. */
    static final int STOREY = 5;
    final int g;

    Hospital(Country c) {
        super("Yamane", c, -1088, 66, -1032, 130);
        g = Math.max(ChinetsuTerrain.SEA + 2, level(FX0, FZ0, FX1, FZ1, 0));
        c.pad(FX0, FZ0, FX1, FZ1, g, 5);
    }

    /** Where the ward with the bed by the window is, on the first floor: for the zone. */
    static BlockPos wardBed(int g) {
        return new BlockPos(-1071, g + STOREY + 1, 80);
    }

    @Override
    void build(Country.Plot p) {
        yard(p);
        building(p);
        rooms(p);
        lights(p);
        litter(p);
        vines(p);
    }

    // ------------------------------------------------------------------ outside

    private void yard(Country.Plot p) {
        for (int x = Math.max(p.x0, FX0); x <= Math.min(p.x0 + 15, FX1); x++) {
            for (int z = Math.max(p.z0, FZ0); z <= Math.min(p.z0 + 15, FZ1); z++) {
                if (x >= X0 && x <= X1 && z >= Z0 && z <= Z1) continue;
                int h = Hamlets.mix(x, z, 101) % 20;
                boolean park = z >= 96 && z <= 124 && x >= -1080 && x <= -1042;
                if (park) {
                    // Asphalt, cracked, the grass coming up through it; the bays' lines nearly gone.
                    BlockState s = h < 5 ? Blocks.GRASS_BLOCK.getDefaultState() : h < 6 ? Blocks.COARSE_DIRT.getDefaultState()
                            : h < 19 ? Blocks.GRAY_CONCRETE.getDefaultState() : Blocks.CYAN_TERRACOTTA.getDefaultState();
                    boolean line = (z == 100 || z == 120) && Math.floorMod(x, 4) == 0 || (z >= 101 && z <= 104 || z >= 116 && z <= 119) && Math.floorMod(x, 4) == 0;
                    if (line && h % 3 == 1) s = Blocks.LIGHT_GRAY_CONCRETE.getDefaultState();
                    p.set(x, g, z, s);
                    if (s.isOf(Blocks.GRASS_BLOCK) && h < 4) p.set(x, g + 1, z, Blocks.GRASS.getDefaultState());
                } else if (z >= 93 && z <= 95 && x >= -1066 && x <= -1059) {
                    p.set(x, g, z, Blocks.GRAY_CONCRETE.getDefaultState());
                } else if (h < 5) {
                    p.set(x, g + 1, z, h < 2 ? Blocks.TALL_GRASS.getDefaultState() : Blocks.GRASS.getDefaultState());
                    if (h < 2) p.set(x, g + 2, z, Blocks.TALL_GRASS.getDefaultState().with(net.minecraft.block.TallPlantBlock.HALF, net.minecraft.block.enums.DoubleBlockHalf.UPPER));
                }
                // The fence: wire on posts, sagging, a gap pulled in it where the path comes.
                boolean edge = x == FX0 || x == FX1 || z == FZ0 || z == FZ1;
                if (!edge) continue;
                if (x == FX1 && z >= GAP0 && z <= GAP1) continue;
                boolean post = (x == FX0 || x == FX1) ? Math.floorMod(z, 6) == 0 : Math.floorMod(x, 6) == 0;
                if (post) {
                    p.set(x, g + 1, z, Blocks.POLISHED_DEEPSLATE_WALL.getDefaultState());
                    p.set(x, g + 2, z, Blocks.IRON_BARS.getDefaultState());
                    p.set(x, g + 3, z, Blocks.POLISHED_DEEPSLATE_WALL.getDefaultState());
                } else if (h != 7) {
                    p.set(x, g + 1, z, Blocks.IRON_BARS.getDefaultState());
                    if (h > 3) p.set(x, g + 2, z, Blocks.IRON_BARS.getDefaultState());
                }
            }
        }
        // By the gap, the board telling you to keep out.
        if (p.in(FX1 + 1, GAP0 - 1)) p.sign(FX1 + 1, g + 2, GAP0 - 1, Direction.EAST, Blocks.SPRUCE_WALL_SIGN.getDefaultState(), "立入禁止", "KEEP OUT", "", "");
        // One truck left in the bays; a young tree up through the asphalt; the drinks machine, dark, by the door.
        Hamlets.kei(p, -1050, g + 1, 104, Direction.NORTH);
        Hamlets.tree(p, -1068, g + 1, 110, Hamlets.Tree.MAPLE, 102);
        Hamlets.tree(p, -1077, g + 1, 121, Hamlets.Tree.PINE, 103);
        Hamlets.tree(p, -1044, g + 1, 74, Hamlets.Tree.PINE, 104);
        if (p.in(-1057, 93)) {
            p.set(-1057, g + 1, 93, Blocks.BARREL.getDefaultState().with(net.minecraft.block.BarrelBlock.FACING, Direction.SOUTH));
            p.set(-1057, g + 2, 93, Blocks.BARREL.getDefaultState().with(net.minecraft.block.BarrelBlock.FACING, Direction.UP));
        }
    }

    // ------------------------------------------------------------------ the building

    private void building(Country.Plot p) {
        if (!p.overlaps(X0 - 1, Z0 - 1, X1 + 1, Z1 + 5)) return;
        int roof = g + STOREY * 3;
        for (int x = Math.max(p.x0, X0); x <= Math.min(p.x0 + 15, X1); x++) {
            for (int z = Math.max(p.z0, Z0); z <= Math.min(p.z0 + 15, Z1); z++) {
                for (int y = g - 1; y <= roof + 1; y++) p.set(x, y, z, structure(x, y, z, roof));
            }
        }
        // The porch over the door, on two posts, the name over it with a letter fallen off.
        for (int x = -1066; x <= -1059; x++) {
            for (int z = 93; z <= 96; z++) {
                if (!p.in(x, z)) continue;
                p.set(x, g + STOREY, z, Blocks.LIGHT_GRAY_CONCRETE.getDefaultState());
                if ((x == -1066 || x == -1059) && z == 96) for (int y = g + 1; y < g + STOREY; y++) p.set(x, y, z, Blocks.LIGHT_GRAY_CONCRETE.getDefaultState());
            }
        }
        if (p.in(-1063, 93)) p.sign(-1063, g + STOREY + 2, Z1 + 1, Direction.SOUTH, Blocks.BIRCH_WALL_SIGN.getDefaultState(), "", "山根　院", "", "");
        if (p.in(-1062, 93)) p.sign(-1062, g + STOREY + 2, Z1 + 1, Direction.SOUTH, Blocks.BIRCH_WALL_SIGN.getDefaultState(), "", "YAMANE HOSP", "", "");
    }

    /** What's at a place in the building: its concrete, its floors, its rooms, its windows, and the holes in it. */
    private BlockState structure(int x, int y, int z, int roof) {
        int h = Hamlets.mix(x * 7 + y, z, 105) % 100;
        int k = Math.floorDiv(y - g, STOREY), in = y - g - k * STOREY;
        boolean outer = x == X0 || x == X1 || z == Z0 || z == Z1;
        if (y == g - 1) return Blocks.LIGHT_GRAY_CONCRETE.getDefaultState();
        if (y == roof + 1) {
            // The parapet round the roof, broken here and there.
            return outer && h > 12 ? concrete(h) : AIR;
        }
        if (in == 0) {
            // A floor: the openings over the stairs, the roof fallen in over the top corridor's middle.
            if (stairHole(x, z, k)) return AIR;
            if (y == roof && x >= -1073 && x <= -1068 && z >= CW && z <= CE && !outer && h < 80) return AIR;
            if (y == roof) return outer ? concrete(h) : h < 6 ? Blocks.MOSS_BLOCK.getDefaultState() : Blocks.LIGHT_GRAY_CONCRETE.getDefaultState();
            if (outer) return concrete(h);
            return h < 4 ? Blocks.CRACKED_STONE_BRICKS.getDefaultState() : (x + z) % 2 == 0 ? Blocks.WHITE_TERRACOTTA.getDefaultState() : Blocks.LIGHT_GRAY_TERRACOTTA.getDefaultState();
        }
        if (k > 2) return AIR;
        if (outer) {
            // The front doors, gone: a pair's width and a person's height, the glass over them cracked or gone.
            if (k == 0 && z == Z1 && x >= -1063 && x <= -1062 && in <= 2) return AIR;
            if (k == 0 && z == Z1 && x >= -1063 && x <= -1062 && in == 3) return h < 25 ? AIR : Blocks.GLASS_PANE.getDefaultState();
            // No windows right beside the doors, so they stand in a wall of their own.
            boolean byDoor = k == 0 && z == Z1 && x >= -1065 && x <= -1060;
            boolean window = !byDoor && (in == 2 || in == 3) && (z == Z0 || z == Z1 ? Math.floorMod(x - X0, 3) != 0 && !partition(x) : Math.floorMod(z - Z0, 3) != 0 && z != CW && z != CE);
            if (window) return h < 70 ? AIR : h < 85 ? Blocks.GLASS_PANE.getDefaultState() : concrete(h);
            // Holes where the wall's come away.
            if (h < 2 && in < 4) return AIR;
            return concrete(h);
        }
        // Inside: the stairs and what's under them.
        BlockState stair = stair(x, y, z, k, in);
        if (stair != null) return stair;
        boolean stairwell = x >= SX0 && x <= SX1;
        if (stairwell) return AIR;
        if (partition(x) && (z < CW || z > CE)) {
            return in == 1 ? Blocks.LIGHT_GRAY_TERRACOTTA.getDefaultState() : Blocks.WHITE_CONCRETE.getDefaultState();
        }
        if (z == CW || z == CE) {
            // The lobby's open to the corridor, and the reception counter on the north side of it.
            if (k == 0 && z == CE && x >= -1065 && x <= -1060) return AIR;
            if (k == 0 && z == CW && x >= -1064 && x <= -1061) {
                return in == 1 ? Blocks.WHITE_CONCRETE.getDefaultState() : in == 2 ? Blocks.SMOOTH_QUARTZ_SLAB.getDefaultState() : in == 3 ? AIR : Blocks.WHITE_CONCRETE.getDefaultState();
            }
            // A doorway into each room.
            int room = roomStart(x);
            if (room != Integer.MIN_VALUE && x == room + 2 && in <= 2) return AIR;
            if (h < 3 && in == 3) return AIR;
            return in == 1 ? Blocks.LIGHT_GRAY_TERRACOTTA.getDefaultState() : Blocks.WHITE_CONCRETE.getDefaultState();
        }
        return AIR;
    }

    private static BlockState concrete(int h) {
        // Weathered concrete: grey, streaked darker where the rain runs down, a few panels gone darker still.
        return h < 10 ? Blocks.ANDESITE.getDefaultState() : h < 16 ? Blocks.STONE.getDefaultState() : h < 22 ? Blocks.GRAY_CONCRETE.getDefaultState() : Blocks.LIGHT_GRAY_CONCRETE.getDefaultState();
    }

    private static boolean partition(int x) {
        for (int px : PARTS) if (x == px) return true;
        return false;
    }

    /** The first block inside the room this x is in, or none, in the stairwell. */
    private static int roomStart(int x) {
        if (x <= X0 || x >= PARTS[3]) return Integer.MIN_VALUE;
        int start = X0 + 1;
        for (int px : PARTS) {
            if (x < px) return start;
            start = px + 1;
        }
        return Integer.MIN_VALUE;
    }

    /** Over each flight of stairs, a hole in the floor above it. */
    private static boolean stairHole(int x, int z, int k) {
        // Flight A goes up from the ground and from the second floor, flight B from the first.
        if ((k == 1 || k == 3) && x >= -1049 && x <= -1048 && z >= 81 && z <= 84) return true;
        return k == 2 && x >= -1051 && x <= -1050 && z >= 86 && z <= 89;
    }

    /** The stairs: up the stairwell's middle going south, back the other way along its west side, and on up again. */
    private static BlockState stair(int x, int y, int z, int k, int in) {
        if ((k == 0 || k == 2) && x >= -1049 && x <= -1048 && z >= 81 && z <= 84) {
            int step = z - 81 + 1;
            if (in == step) return Blocks.POLISHED_DEEPSLATE_STAIRS.getDefaultState().with(StairsBlock.FACING, Direction.SOUTH);
            if (in < step) return Blocks.WHITE_CONCRETE.getDefaultState();
            return null;
        }
        if (k == 1 && x >= -1051 && x <= -1050 && z >= 86 && z <= 89) {
            int step = 89 - z + 1;
            if (in == step) return Blocks.POLISHED_DEEPSLATE_STAIRS.getDefaultState().with(StairsBlock.FACING, Direction.NORTH);
            if (in < step) return Blocks.WHITE_CONCRETE.getDefaultState();
            return null;
        }
        return null;
    }

    // ------------------------------------------------------------------ the rooms

    private void rooms(Country.Plot p) {
        if (!p.overlaps(X0, Z0, X1, Z1)) return;
        for (int k = 0; k < 3; k++) {
            int f = g + k * STOREY + 1;
            for (int i = 0; i < PARTS.length; i++) {
                int rx = i == 0 ? X0 + 1 : PARTS[i - 1] + 1;
                for (int side = 0; side < 2; side++) {
                    boolean north = side == 0;
                    int seed = Hamlets.mix(rx, k, side + 106);
                    if (k == 0) {
                        office(p, rx, f, north, seed, i);
                    } else {
                        ward(p, rx, f, north, seed);
                    }
                }
            }
        }
        // Reception: the counter, the little sign, the chairs in rows for the waiting.
        p.sign(-1062, g + 4, CW + 1, Direction.SOUTH, Blocks.BIRCH_WALL_SIGN.getDefaultState(), "受付", "", "", "");
        for (int x = -1065; x <= -1060; x++) {
            if (x == -1063 || x == -1062) continue;
            p.set(x, g + 1, 89, Blocks.SPRUCE_STAIRS.getDefaultState().with(StairsBlock.FACING, Direction.SOUTH));
            if (Hamlets.mix(x, 3, 107) % 3 != 0) p.set(x, g + 1, 91, Blocks.SPRUCE_STAIRS.getDefaultState().with(StairsBlock.FACING, Direction.SOUTH));
        }
        // On the first floor, a wheelchair left in the corridor, facing down it.
        wheelchair(p, -1056, g + STOREY + 1, 85, Direction.WEST);
        // A bit of the top floor's ceiling down in the corridor, and the weather coming in after it.
        for (int x = -1074; x <= -1067; x++) {
            for (int z = CW + 1; z < CE; z++) {
                int h = Hamlets.mix(x, z, 108) % 6;
                if (h < 3) p.set(x, g + STOREY * 2 + 1, z, h == 0 ? Blocks.COBBLED_DEEPSLATE.getDefaultState() : h == 1 ? Blocks.GRAVEL.getDefaultState() : Blocks.MOSS_CARPET.getDefaultState());
            }
        }
    }

    /** A ground-floor room: desks, a filing cabinet, a chair on its side. */
    private void office(Country.Plot p, int rx, int f, boolean north, int seed, int i) {
        if (i == 2) return;
        int z = north ? Z0 + 1 : Z1 - 1;
        p.set(rx + 1, f, z, Blocks.DARK_OAK_PLANKS.getDefaultState());
        p.set(rx + 2, f, z, Blocks.DARK_OAK_SLAB.getDefaultState().with(net.minecraft.block.SlabBlock.TYPE, net.minecraft.block.enums.SlabType.TOP));
        p.set(rx + 4, f, z, Blocks.IRON_BLOCK.getDefaultState());
        if (seed % 2 == 0) p.set(rx + 4, f + 1, z, Blocks.IRON_TRAPDOOR.getDefaultState());
        if (seed % 3 == 0) p.set(rx + 2, f, north ? z + 2 : z - 2, Blocks.SPRUCE_STAIRS.getDefaultState().with(StairsBlock.FACING, Direction.EAST).with(StairsBlock.HALF, net.minecraft.block.enums.BlockHalf.TOP));
    }

    /** A ward: two beds, heads to the window, rusted; a locker; a curtain rail. Now and then one bed gone. */
    private void ward(Country.Plot p, int rx, int f, boolean north, int seed) {
        int head = north ? Z0 + 1 : Z1 - 1, foot = north ? head + 1 : head - 1;
        Direction facing = north ? Direction.NORTH : Direction.SOUTH;
        for (int b = 0; b < 2; b++) {
            int x = rx + 1 + b * 3;
            if (Hamlets.mix(seed, b, 109) % 5 == 0) {
                // Only its frame.
                p.set(x, f, head, Blocks.IRON_BARS.getDefaultState());
                continue;
            }
            BlockState bed = (seed % 3 == 0 ? Blocks.BROWN_BED : Blocks.LIGHT_GRAY_BED).getDefaultState().with(BedBlock.FACING, facing);
            p.set(x, f, head, bed.with(BedBlock.PART, BedPart.HEAD));
            p.set(x, f, foot, bed.with(BedBlock.PART, BedPart.FOOT));
            // The rail for the curtain round it, the curtain long gone but a scrap.
            p.set(x, f + 2, foot + (north ? 1 : -1), Blocks.CHAIN.getDefaultState().with(net.minecraft.block.ChainBlock.AXIS, Direction.Axis.X));
            if (Hamlets.mix(seed, b, 110) % 4 == 0) p.set(x - 1, f, head, Blocks.IRON_BARS.getDefaultState());
        }
        if (seed % 2 == 0) p.set(rx + 5, f, head, Blocks.IRON_TRAPDOOR.getDefaultState().with(TrapdoorBlock.HALF, net.minecraft.block.enums.BlockHalf.TOP));
        // The door, if it's still there, open.
        if (seed % 3 != 1) {
            int dz = north ? CW : CE;
            BlockState door = Blocks.BIRCH_DOOR.getDefaultState().with(DoorBlock.FACING, north ? Direction.SOUTH : Direction.NORTH).with(DoorBlock.OPEN, true)
                    .with(DoorBlock.HINGE, seed % 2 == 0 ? net.minecraft.block.enums.DoorHinge.RIGHT : net.minecraft.block.enums.DoorHinge.LEFT);
            p.set(rx + 2, f, dz, door.with(DoorBlock.HALF, net.minecraft.block.enums.DoubleBlockHalf.LOWER));
            p.set(rx + 2, f + 1, dz, door.with(DoorBlock.HALF, net.minecraft.block.enums.DoubleBlockHalf.UPPER));
        }
    }

    /** An old wheelchair: the seat, the big wheels either side. */
    static void wheelchair(Country.Plot p, int x, int y, int z, Direction facing) {
        Direction l = facing.rotateYCounterclockwise(), r = facing.rotateYClockwise();
        p.set(x, y, z, Blocks.BLACKSTONE_STAIRS.getDefaultState().with(StairsBlock.FACING, facing.getOpposite()));
        p.set(x + l.getOffsetX(), y, z + l.getOffsetZ(), Blocks.IRON_TRAPDOOR.getDefaultState().with(TrapdoorBlock.OPEN, true).with(TrapdoorBlock.FACING, l));
        p.set(x + r.getOffsetX(), y, z + r.getOffsetZ(), Blocks.IRON_TRAPDOOR.getDefaultState().with(TrapdoorBlock.OPEN, true).with(TrapdoorBlock.FACING, r));
    }

    // ------------------------------------------------------------------ the lights, the litter, the creepers

    /** The tubes down each corridor's ceiling, and the lobby's. Dead, nearly all. */
    private void lights(Country.Plot p) {
        for (int k = 0; k < 3; k++) {
            int y = g + (k + 1) * STOREY - 1;
            for (int x = X0 + 3; x < PARTS[3]; x += 6) {
                if (!p.in(x, 85)) continue;
                int h = Hamlets.mix(x, k, 111) % 10;
                if (h == 9) continue;
                boolean failing = k == 0 && x == X0 + 15 || k == 2 && x == X0 + 21 || k == 1 && x == X0 + 3;
                p.set(x, y, 85, PlaceBlocks.STRIP_LIGHT.getDefaultState().with(PlaceBlocks.StripLight.FAILING, failing).with(PlaceBlocks.StripLight.LIT, failing));
                if (failing) p.world.scheduleBlockTick(new BlockPos(x, y, 85), PlaceBlocks.STRIP_LIGHT, 20 + h * 7);
            }
        }
    }

    /** Paper all over the floors, leaves blown in, broken glass by the windows. */
    private void litter(Country.Plot p) {
        if (!p.overlaps(X0, Z0, X1, Z1)) return;
        for (int k = 0; k < 3; k++) {
            int y = g + k * STOREY + 1;
            for (int x = Math.max(p.x0, X0 + 1); x <= Math.min(p.x0 + 15, X1 - 1); x++) {
                for (int z = Math.max(p.z0, Z0 + 1); z <= Math.min(p.z0 + 15, Z1 - 1); z++) {
                    if (!p.get(x, y, z).isAir() || p.get(x, y - 1, z).isAir()) continue;
                    int h = Hamlets.mix(x * 5 + k, z, 112) % 30;
                    boolean byWindow = z == Z0 + 1 || z == Z1 - 1 || x == X0 + 1;
                    if (h < 3) p.set(x, y, z, Blocks.WHITE_CARPET.getDefaultState());
                    else if (h == 3) p.set(x, y, z, Blocks.LIGHT_GRAY_CARPET.getDefaultState());
                    else if (byWindow && h < 7) p.set(x, y, z, Blocks.MOSS_CARPET.getDefaultState());
                    else if (byWindow && h < 9) p.set(x, y, z, Places.leaves(Blocks.OAK_LEAVES));
                }
            }
        }
    }

    /** Creepers down the walls from the roof, and up them from the ground. */
    private void vines(Country.Plot p) {
        int roof = g + STOREY * 3 + 1;
        for (int x = X0; x <= X1; x++) {
            for (int[] side : new int[][]{{Z0 - 1, 0}, {Z1 + 1, 1}}) {
                int z = side[0];
                if (!p.in(x, z)) continue;
                int h = Hamlets.mix(x, z, 113) % 7;
                if (h > 2) continue;
                int len = 4 + Hamlets.mix(x, z, 114) % 12;
                BlockState vine = Blocks.VINE.getDefaultState().with(side[1] == 0 ? VineBlock.SOUTH : VineBlock.NORTH, true);
                for (int y = roof; y > roof - len && y > g; y--) if (p.get(x, y, z).isAir()) p.set(x, y, z, vine);
            }
        }
        for (int z = Z0; z <= Z1; z++) {
            for (int[] side : new int[][]{{X0 - 1, 0}, {X1 + 1, 1}}) {
                int x = side[0];
                if (!p.in(x, z)) continue;
                if (Hamlets.mix(x, z, 115) % 3 != 0) continue;
                int len = 3 + Hamlets.mix(x, z, 116) % 11;
                BlockState vine = Blocks.VINE.getDefaultState().with(side[1] == 0 ? VineBlock.EAST : VineBlock.WEST, true);
                for (int y = g + 1; y < g + 1 + len; y++) if (p.get(x, y, z).isAir()) p.set(x, y, z, vine);
            }
        }
    }
}
