package com.kokuhaku.world.terrain;

import com.kokuhaku.block.ChochinBlock;
import com.kokuhaku.block.HouseBlocks;
import com.kokuhaku.block.ModBlocks;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.CropBlock;
import net.minecraft.block.DoorBlock;
import net.minecraft.block.FarmlandBlock;
import net.minecraft.block.FenceGateBlock;
import net.minecraft.block.HorizontalConnectingBlock;
import net.minecraft.block.LanternBlock;
import net.minecraft.block.LeavesBlock;
import net.minecraft.block.LightBlock;
import net.minecraft.block.PillarBlock;
import net.minecraft.block.SlabBlock;
import net.minecraft.block.StairsBlock;
import net.minecraft.block.WallBannerBlock;
import net.minecraft.block.enums.DoubleBlockHalf;
import net.minecraft.block.enums.SlabType;
import net.minecraft.block.enums.StairShape;
import net.minecraft.block.enums.WallShape;
import net.minecraft.block.WallBlock;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.util.math.Direction;

/**
 * The hamlets out in the country round Chinetsu, and the paths that join them up.
 *
 * Tanohara is a farming hamlet on the edge of the paddies west of town, its houses on walled yards along the foot of
 * the wooded hill: an old thatched farmhouse, one whose thatch has been capped in red tin, a tiled house, a white
 * storehouse, a shed with the kei truck in it, vegetable plots, a well, the washing out, rice hung to dry on bamboo
 * racks by the fields, a bus stop with a vending machine, and a Jizo at the way in.
 *
 * Hamaura is a fishing hamlet on the cove south-east of town: two rows of close-set houses, some of them two
 * storeys, either side of a lane down to the water, a tobacco shop with its machines, the co-op's open shed on the
 * quay with white fish boxes stacked in it, a jetty with boats tied up and tetrapods at its end, boats pulled up on
 * the sand, drying racks, and on the rock out in the cove a little red gate.
 *
 * Koun-ji is a temple on a hill east of town, over the paddies: a long flight of stone steps up to its gate, a walled
 * precinct of raked gravel with a main hall on a stone platform, a bell tower, a water basin, stone lanterns, and on
 * the terrace beside it, rows of family graves with their wooden tablets, under old cedars.
 *
 * Everything is placed from the plan alone, a chunk at a time, so it comes out the same however the land is made.
 */
final class Hamlets {
    private static final int SEA = ChinetsuTerrain.SEA;

    private Hamlets() {
    }

    /** One hamlet: the ground it covers, and how to build the part of it in a chunk. */
    abstract static class Hamlet {
        final String name;
        final Country country;
        int x0, z0, x1, z1;

        Hamlet(String name, Country country, int x0, int z0, int x1, int z1) {
            this.name = name;
            this.country = country;
            this.x0 = x0;
            this.z0 = z0;
            this.x1 = x1;
            this.z1 = z1;
        }

        abstract void build(Country.Plot p);

        int top(int x, int z) {
            return country.land.top(x, z);
        }

        /** A yard's level: the ground as it lies across it, middling, never at the water. */
        int level(int x0, int z0, int x1, int z1, int bias) {
            int[] v = new int[25];
            int n = 0;
            for (int i = 0; i < 5; i++) {
                for (int j = 0; j < 5; j++) v[n++] = country.land.baseTop(x0 + (x1 - x0) * i / 4, z0 + (z1 - z0) * j / 4);
            }
            java.util.Arrays.sort(v);
            return Math.max(SEA + 2, v[12] + bias);
        }

        /** Levels a yard and says how high it is. */
        int yard(int x0, int z0, int x1, int z1, int bias, double skirt) {
            int level = level(x0, z0, x1, z1, bias);
            country.pad(x0, z0, x1, z1, level, skirt);
            return level;
        }
    }

    static void plan(Country c) {
        c.hamlets.add(new Tanohara(c));
        c.hamlets.add(new Hamaura(c));
        c.hamlets.add(new Kounji(c));
        c.hamlets.add(new Yamamiya(c));
        Tanohara t = (Tanohara) c.hamlets.get(0);
        org.slf4j.LoggerFactory.getLogger("Kokuhaku").info("Hamlets: Tanohara yards at {} {} {}, Hamaura at {}, Koun-ji at {} (graves {}), Yamamiya at {}",
                t.north1, t.north2, t.south, ((Hamaura) c.hamlets.get(1)).ground, ((Kounji) c.hamlets.get(2)).precinct, ((Kounji) c.hamlets.get(2)).graves, ((Yamamiya) c.hamlets.get(3)).g);
    }

    /** The names on the signposts: kana, then how it reads. */
    static final String TOWN = "ちねつ|Chinetsu", TANOHARA = "たのはら|Tanohara", HAMAURA = "はまうら|Hamaura", KOUNJI = "こううんじ|Koun-ji",
            SKI = "スキーじょう|Ski ground", STATION = "えき|Station", SEA_SIGN = "うみ|The sea",
            YAMAMIYA = "やまのみや|Hill shrine";

    /** The paths between the hamlets, the town's paths out, the ski ground and the railway. */
    static void ways(Country c) {
        Tanohara t = (Tanohara) c.hamlets.get(0);
        Hamaura h = (Hamaura) c.hamlets.get(1);
        Kounji k = (Kounji) c.hamlets.get(2);
        // West: from the end of the path out of town, down off the hill to Tanohara's lane.
        c.way("tanohara-down", TOWN, TANOHARA, true, false, c.trailPoint(-1, 0, 128), c.trailPoint(-1, 0, 130), p(-934, -58), p(-929, -34), p(-924, -12), p(-921, 1), p(-930, 1));
        // Up from the west end of Tanohara's lane, a long flight of steps through the woods to the shrine on the shoulder of the hill.
        c.way("yamamiya", TANOHARA, YAMAMIYA, true, false, p(-981, 0), p(-986, -6), p(-991, -15), p(-996, -24), p(-1001, -31), p(-1004, -37), p(-1004, -40));
        // East: the end of the path out of town up to the temple's back gate.
        c.way("kounji-back", TOWN, KOUNJI, true, false, c.trailPoint(1, 0, 126), c.trailPoint(1, 0, 130), p(-282, -106), p(-283, -112), p(-283, -115));
        // The country lane down the east side of town: from the ski ground's lodge, past the turn for the temple and the
        // path out of town, down to Hamaura.
        c.way("east-lane-north", SKI, TOWN, true, true, p(-418, -208), p(-412, -196), p(-408, -176), p(-404, -150), p(-400, -126), c.trailPoint(1, 0, 22));
        c.way("east-lane-south", TOWN, HAMAURA, true, false, c.trailPoint(1, 0, 22), p(-398, -80), p(-401, -40), p(-397, 0), p(-399, 50), p(-397, 100), p(-397, 118), p(-397, 125));
        // From the lane across the paddies, over the corner of the pond on a plank bridge, to the foot of the temple's steps.
        c.way("kounji-front", TOWN, KOUNJI, true, false, p(-406, -172), p(-380, -174), p(-350, -172), p(-335, -166), p(-324, -161), p(-314, -163), p(-305, -167), p(-292, -168), p(-281, -166));
        // Hamaura round the shore west to where the path from town comes down to the sea, and to the railway's corner.
        c.way("shore-path", HAMAURA, SEA_SIGN, false, true, p(-415, 168), p(-440, 169), p(-470, 168), p(-505, 168), p(-540, 168), p(-565, 170), c.trailPoint(0, 1, 18));
        c.way("hamaura-station", HAMAURA, STATION, false, true, p(-413, 140), p(-418, 140), p(-423, 141));
        // Where the mountains came in with the map: the path north out of town goes on round to the foot of the ski run.
        if (c.mask.mountains) {
            double[] n = c.trailPoint(0.8, -0.6, 128);
            if (n != null && Math.hypot(n[0] + 500, n[1] + 350) < 80)
                c.way("ski-north", TOWN, SKI, true, true, c.trailPoint(0.8, -0.6, 126), n, p(-470, -338), p(-440, -318), p(-422, -290), p(-417, -250), p(-418, -214));
        }
    }

    private static double[] p(double x, double z) {
        return new double[]{x, z};
    }

    // ================================================================== Tanohara

    static final class Tanohara extends Hamlet {
        final int north1, north2, south;

        Tanohara(Country c) {
            super("Tanohara", c, -984, -22, -918, 24);
            north1 = yard(-980, -19, -952, -5, 0, 7);
            north2 = yard(-950, -18, -921, -5, 0, 7);
            south = yard(-982, -1, -919, 21, 0, 3);
        }

        @Override
        void build(Country.Plot p) {
            int s = south, a = north1, b = north2;
            // The lane along the front of the yards, and the turn off it to the fields.
            for (int x = -982; x <= -919; x++) {
                for (int z = 0; z <= 1; z++) lane(p, x, s, z, x * 7 + z);
            }
            for (int z = 2; z <= 21; z++) lane(p, -950, s, z, z * 5);
            for (int z = 2; z <= 21; z++) lane(p, -949, s, z, z * 3 + 1);
            // Steps up from the lane to the yards.
            flight(p, -972, -970, -1, Direction.NORTH, s, a);
            flight(p, -943, -941, -1, Direction.NORTH, s, b);
            flight(p, -927, -926, -1, Direction.NORTH, s, b);

            // The old farmhouse, still thatched, its veranda to the south.
            house(p, -977, -16, -967, -9, a, Direction.SOUTH, Roof.THATCH, Wall.FARM, true, 1);
            // Its storehouse, white, with a tiled roof.
            kura(p, -963, -17, -959, -11, a, Roof.TILE);
            tree(p, -956, a + 1, -9, Tree.PERSIMMON, 3);
            garden(p, -979, -7, -953, -6, a);
            laundry(p, -966, a + 1, -7, true, 5);
            bikes(p, -968, a + 1, -8, Direction.EAST, 1);

            // The next house along, its thatch capped in red tin, and the shed with the kei truck in it.
            house(p, -946, -15, -937, -9, b, Direction.SOUTH, Roof.RED_TIN, Wall.FARM, true, 2);
            shed(p, -934, -15, -928, -9, b, Roof.BLUE_TIN);
            kei(p, -931, b + 1, -10, Direction.SOUTH);
            well(p, -924, b, -15);
            laundry(p, -949, b + 1, -12, false, 4);
            tree(p, -948, b + 1, -17, Tree.PINE, 5);
            garden(p, -950, -7, -921, -6, b);

            // Across the lane, a tiled house facing it, with the vegetable plots beside it.
            house(p, -969, 5, -961, 11, s, Direction.NORTH, Roof.TILE, Wall.PLASTER, true, 3);
            crops(p, -980, 4, -973, 12, s, 7);
            crops(p, -958, 4, -953, 10, s, 11);
            tree(p, -976, s + 1, 15, Tree.CHERRY, 4);
            crops(p, -971, 14, -953, 20, s, 23);
            // A newer house at the far end, a little tin-roofed bungalow with its own plot and washing.
            house(p, -938, 5, -931, 10, s, Direction.NORTH, Roof.RED_TIN, Wall.PLASTER, false, 6);
            crops(p, -946, 4, -941, 12, s, 17);
            laundry(p, -937, s + 1, 13, true, 4);
            bikes(p, -930, s + 1, 12, Direction.SOUTH, 2);
            // Rice hung to dry along the edge of the fields.
            hazakake(p, -945, s, 16, -930, true);
            hazakake(p, -945, s, 19, -932, true);
            // The bus stop at the end of the lane, with a vending machine; and a Jizo where the path comes in.
            busStop(p, -926, s, 3);
            vending(p, -921, s + 1, 3, Direction.NORTH);
            jizo(p, -919, s + 1, -1, Direction.WEST);
            jizo(p, -919, s + 1, 2, Direction.WEST);
            hokora(p, -982, s + 1, 18, Direction.EAST);
            lanternPost(p, -952, s + 1, 2);
            lanternPost(p, -984, s + 1, 1);
        }
    }

    // ================================================================== Hamaura

    static final class Hamaura extends Hamlet {
        final int ground, quay;

        Hamaura(Country c) {
            super("Hamaura", c, -416, 124, -346, 200);
            ground = yard(-415, 126, -371, 177, 0, 4);
            quay = ground;
            c.pad(-376, 166, -363, 177, ground, 2);
        }

        @Override
        void build(Country.Plot p) {
            int g = ground;
            // The lane down through the hamlet to the water, and the one along the backs of the houses on the shore.
            for (int z = 126; z <= 178; z++) {
                lane(p, -397, g, z, z * 3);
                lane(p, -398, g, z, z * 5 + 1);
            }
            for (int x = -414; x <= -372; x++) {
                lane(p, x, g, 150, x * 3);
                lane(p, x, g, 151, x * 5 + 2);
                lane(p, x, g, 164, x * 7);
            }
            // North of the cross lane, facing it.
            house(p, -413, 139, -406, 147, g, Direction.SOUTH, Roof.TILE, Wall.BOARD, false, 11, 2);
            house(p, -404, 140, -400, 147, g, Direction.SOUTH, Roof.BLUE_TIN, Wall.BOARD, false, 12);
            house(p, -395, 139, -388, 147, g, Direction.SOUTH, Roof.TILE, Wall.PLASTER, false, 13, 2);
            house(p, -385, 141, -379, 147, g, Direction.SOUTH, Roof.RED_TIN, Wall.BOARD, true, 14);
            // South of it, facing it.
            house(p, -413, 154, -406, 161, g, Direction.NORTH, Roof.TILE, Wall.BOARD, false, 15, 2);
            shop(p, -403, 154, -399, 160, g);
            house(p, -394, 154, -387, 160, g, Direction.NORTH, Roof.RED_TIN, Wall.PLASTER, true, 16);
            house(p, -384, 155, -378, 161, g, Direction.NORTH, Roof.TILE, Wall.BOARD, false, 17);
            // Along the shore lane: a net store and the co-op's open shed.
            shed(p, -413, 167, -406, 173, g, Roof.BLUE_TIN);
            shed(p, -390, 167, -384, 173, g, Roof.RED_TIN);
            market(p, -379, 166, -369, 174, g);
            // Gear between the houses: barrels, fish boxes stacked, nets hung to dry on bamboo.
            gear(p, -387, g, 143, 0);
            gear(p, -386, g, 157, 1);
            gear(p, -414, g, 141, 2);
            gear(p, -377, g, 139, 3);
            netRack(p, -414, g, 155, false);
            netRack(p, -399, g, 139, false);
            kei(p, -380, g + 1, 153, Direction.WEST);
            laundry(p, -394, g + 1, 136, true, 5);
            laundry(p, -411, g + 1, 163, true, 4);
            bikes(p, -405, g + 1, 152, Direction.SOUTH, 2);
            tree(p, -415, g + 1, 128, Tree.PINE, 8);
            tree(p, -374, g + 1, 132, Tree.PINE, 9);
            tree(p, -383, g + 1, 136, Tree.PERSIMMON, 10);
            lanternPost(p, -396, g + 1, 126);
            lanternPost(p, -399, g + 1, 176);
            lanternPost(p, -372, g + 1, 152);
            well(p, -374, g, 144);
            // The beach: boats pulled up, and racks of squid and nets drying.
            for (int i = 0; i < 4; i++) rack(p, -413 + i * 6, 180);
            boatOnSand(p, -410, 185, Direction.SOUTH, 0);
            boatOnSand(p, -402, 184, Direction.SOUTH, 1);
            boatOnSand(p, -393, 185, Direction.SOUTH, 2);
            // The quay and the jetty out into the cove, boats tied up along it, tetrapods round its end, its light.
            quay(p);
            // On the rock out in the cove, a little red gate to the god of the sea.
            int ry = top(-348, 196);
            if (ry > SEA + 4) torii(p, -348, ry + 1, 196, true, 1);
            jizo(p, -399, g + 1, 124, Direction.NORTH);
        }

        private void quay(Country.Plot p) {
            int g = quay;
            // The jetty: along z 179..181 out from the quay to deep water.
            for (int x = -372; x >= -352; x--) {
                for (int z = 179; z <= 181; z++) {
                    int bed = Math.min(top(x, z), g);
                    for (int y = bed - 3; y < g; y++) p.set(x, y, z, Blocks.DEEPSLATE_BRICKS.getDefaultState());
                    p.set(x, g, z, z == 180 ? Blocks.POLISHED_DEEPSLATE.getDefaultState() : Blocks.DEEPSLATE_TILES.getDefaultState());
                    for (int y = g + 1; y <= g + 4; y++) p.set(x, y, z, Blocks.AIR.getDefaultState());
                }
                if (Math.floorMod(x, 4) == 0) {
                    p.set(x, g + 1, 179, Blocks.POLISHED_BLACKSTONE_WALL.getDefaultState());
                    p.set(x, g + 1, 181, Blocks.POLISHED_BLACKSTONE_WALL.getDefaultState());
                }
            }
            // The harbour light at its end.
            for (int y = g + 1; y <= g + 3; y++) p.set(-352, y, 180, Blocks.WHITE_CONCRETE.getDefaultState());
            p.set(-352, g + 4, 180, Blocks.RED_CONCRETE.getDefaultState());
            p.set(-352, g + 5, 180, Blocks.LANTERN.getDefaultState());
            // Tetrapods heaped round the end.
            int[][] pods = {{-350, 178}, {-350, 182}, {-349, 180}, {-351, 183}, {-353, 183}, {-351, 177}, {-348, 179}};
            for (int[] t : pods) {
                for (int y = top(t[0], t[1]) + 1; y <= SEA + 1; y++) p.set(t[0], y, t[1], Blocks.CALCITE.getDefaultState());
                if ((t[0] + t[1]) % 2 == 0) p.set(t[0], SEA + 2, t[1], Blocks.CALCITE.getDefaultState());
            }
            // Boats tied up either side.
            boatAfloat(p, -366, 177, Direction.EAST, 3);
            boatAfloat(p, -359, 183, Direction.WEST, 4);
            boatAfloat(p, -357, 177, Direction.EAST, 5);
        }
    }

    // ================================================================== Koun-ji

    /**
     * The village's own shrine, up on the shoulder of the hill behind Tanohara, laid out the way a shrine is: the red
     * torii where the steps come up, then a stone-paved approach across the gravel between a pair of komainu and two
     * pairs of stone lanterns, the water basin to wash at on the right, and at the far end the hall, set back on its
     * own stone platform with steps up to it, an offering box and a bell under the eaves, with old cedars all round.
     */
    static final class Yamamiya extends Hamlet {
        final int g;
        /** The middle of the approach, where it comes in, and the front of the hall's platform. */
        static final int MID = -1004, GATE_Z = -39, STEPS_Z = -60;

        Yamamiya(Country c) {
            super("Yamamiya", c, -1017, -73, -991, -36);
            g = yard(-1015, -71, -993, -37, 0, 5);
        }

        @Override
        void build(Country.Plot p) {
            // Raked gravel over the clearing, moss where the cedars keep it damp at the edges.
            for (int x = -1015; x <= -993; x++) {
                for (int z = -71; z <= -37; z++) {
                    boolean edge = x <= -1013 || x >= -995 || z <= -69;
                    p.set(x, g, z, edge && mix(x, z, 51) % 3 != 0 ? Blocks.MOSS_BLOCK.getDefaultState() : Blocks.GRAVEL.getDefaultState());
                    for (int y = g + 1; y <= g + 14; y++) p.set(x, y, z, B.AIR);
                }
            }
            // The approach: three wide, dressed stone up the middle, a kerb of tuff either side, from the torii to the steps.
            for (int z = -37; z > STEPS_Z; z--) {
                for (int x = MID - 2; x <= MID + 2; x++) {
                    int side = Math.abs(x - MID);
                    BlockState s = side == 2 ? Blocks.TUFF.getDefaultState()
                            : mix(x, z, 52) % 6 == 0 ? Blocks.CRACKED_STONE_BRICKS.getDefaultState() : Blocks.STONE_BRICKS.getDefaultState();
                    p.set(x, g, z, s);
                }
            }
            torii(p, MID, g + 1, GATE_Z, false, 1);
            // The shrine's name on a board under the torii's beam, read coming up the steps.
            p.sign(MID, g + 4, GATE_Z + 1, Direction.SOUTH, Blocks.DARK_OAK_WALL_SIGN.getDefaultState(), "山宮", "やまのみや", "Yamamiya");
            // The komainu, either side of the way, facing whoever comes in: one mouth open, one shut.
            for (int x : new int[]{MID - 3, MID + 3}) {
                p.set(x, g + 1, -45, Blocks.CHISELED_STONE_BRICKS.getDefaultState());
                p.set(x, g + 2, -45, Blocks.STONE_BRICK_STAIRS.getDefaultState().with(StairsBlock.FACING, Direction.SOUTH));
                p.set(x, g + 1, -44, Blocks.STONE_BRICK_SLAB.getDefaultState());
                p.set(x, g + 1, -46, Blocks.STONE_BRICK_SLAB.getDefaultState());
            }
            // Two pairs of stone lanterns along the approach, and the water basin on the right to wash your hands at.
            for (int z : new int[]{-41, -51}) {
                toro(p, MID - 3, g + 1, z);
                toro(p, MID + 3, g + 1, z);
            }
            basin(p, MID + 6, g, -48);
            p.set(MID + 4, g + 1, -48, Blocks.STONE_BRICK_SLAB.getDefaultState());
            // The hall's platform, a step up all round, with steps up the front to the approach.
            for (int x = MID - 6; x <= MID + 6; x++) {
                for (int z = -70; z <= STEPS_Z; z++) {
                    p.set(x, g, z, Blocks.STONE_BRICKS.getDefaultState());
                    boolean rim = x == MID - 6 || x == MID + 6 || z == -70 || z == STEPS_Z;
                    p.set(x, g + 1, z, rim ? Blocks.STONE_BRICK_SLAB.getDefaultState().with(SlabBlock.TYPE, SlabType.TOP) : Blocks.STONE_BRICKS.getDefaultState());
                }
            }
            for (int x = MID - 1; x <= MID + 1; x++) p.set(x, g + 1, STEPS_Z, Blocks.STONE_BRICK_STAIRS.getDefaultState().with(StairsBlock.FACING, Direction.NORTH));
            house(p, MID - 3, -68, MID + 3, -63, g + 1, Direction.SOUTH, Roof.TILE, Wall.TEMPLE, true, 41);
            // Before the door, the offering box, and the bell on its rope under the eaves.
            p.set(MID, g + 2, -61, Blocks.COMPOSTER.getDefaultState());
            p.set(MID, g + 6, -61, Blocks.BELL.getDefaultState().with(net.minecraft.block.BellBlock.ATTACHMENT, net.minecraft.block.enums.Attachment.CEILING));
            p.set(MID, g + 7, -61, Blocks.DARK_OAK_PLANKS.getDefaultState());
            chochin(p, MID - 2, g + 6, -62, false);
            chochin(p, MID + 2, g + 6, -62, false);
            // A little hokora off to the left among the trees, for the hill's own god.
            hokora(p, -1012, g + 1, -56, Direction.EAST);
            // Old cedars round the clearing, closest round the hall, and a maple by the torii.
            int[][] cedars = {{-1013, -70}, {-1011, -66}, {-995, -70}, {-997, -65}, {-1004, -72}, {-1014, -61}, {-994, -60}, {-1014, -50}, {-994, -53}, {-1012, -40}};
            for (int i = 0; i < cedars.length; i++) tree(p, cedars[i][0], g + 1, cedars[i][1], Tree.CEDAR, 42 + i);
            tree(p, -996, g + 1, -39, Tree.MAPLE, 44);
        }
    }

    static final class Kounji extends Hamlet {
        final int precinct, graves;
        /** The top step, and how far down the flight goes. */
        final int stairX = -281;

        Kounji(Country c) {
            super("Kounji", c, -298, -170, -244, -114);
            precinct = yard(-296, -145, -267, -116, 1, 4);
            graves = Math.max(precinct + 1, yard(-264, -144, -246, -120, 0, 4));
        }

        @Override
        void build(Country.Plot p) {
            int g = precinct;
            // Gravel over the whole precinct, raked; paving stones up the middle to the hall.
            for (int x = -296; x <= -267; x++) {
                for (int z = -145; z <= -116; z++) {
                    boolean walk = Math.abs(x - stairX) <= 1 && z <= -133;
                    p.set(x, g, z, walk ? Blocks.POLISHED_DEEPSLATE.getDefaultState() : Blocks.GRAVEL.getDefaultState());
                }
            }
            // The wall round it: white plaster on a stone footing under a tiled cap, the gate in the north side.
            for (int x = -296; x <= -267; x++) {
                if (Math.abs(x - stairX) > 2) tsuiji(p, x, g, -145, true);
            }
            for (int z = -144; z <= -116; z++) {
                tsuiji(p, -296, g, z, false);
                if (z < -140 || z > -138) tsuiji(p, -267, g, z, false);
            }
            gate(p, stairX, g, -145);
            stairs(p, g);
            // The main hall, on its stone platform, facing the gate.
            hall(p, g);
            // The bell tower and the water basin either side of the way in.
            bellTower(p, -273, g, -139);
            basin(p, -290, g, -139);
            for (int z : new int[]{-141, -136}) {
                toro(p, stairX - 3, g + 1, z);
                toro(p, stairX + 3, g + 1, z);
            }
            tree(p, -293, g + 1, -120, Tree.CEDAR, 21);
            tree(p, -270, g + 1, -119, Tree.PINE, 22);
            tree(p, -292, g + 1, -143, Tree.MAPLE, 23);
            // The graves, on their own terrace, through a gap in the east wall.
            cemetery(p, graves);
            flight(p, -266, -266, -139, Direction.EAST, g, graves);
            flight(p, -266, -266, -138, Direction.EAST, g, graves);
            p.set(-280, g + 1, -115, Blocks.AIR.getDefaultState());
            // The back gate, where the path from town comes in.
            for (int x = -284; x <= -282; x++) {
                for (int y = g + 1; y <= g + 4; y++) p.set(x, y, -116, Blocks.AIR.getDefaultState());
                p.set(x, g, -116, Blocks.POLISHED_DEEPSLATE.getDefaultState());
            }
        }

        /** The long flight of stone steps from the paddies up to the gate, lanterns up its sides. */
        /** Where the steps come down to the paddies, and the path from the lane comes in. */
        static final int FOOT_Z = -166;

        /**
         * The flight of steps from the gate down to the paddies: one even slope from the precinct to the path at the foot,
         * a step wherever it drops a block and a paved landing where it doesn't, cut into the hill or built up on stone
         * where the hill falls away, with a low wall each side and a lantern every few steps.
         */
        private void stairs(Country.Plot p, int g) {
            int rows = -146 - FOOT_Z, foot = top(stairX, FOOT_Z), rise = Math.max(0, g - foot);
            if (rise > rows) rise = rows;
            for (int i = 0; i < rows; i++) {
                int z = -146 - i;
                int y = g - (int) Math.round(i * (double) rise / rows), below = g - (int) Math.round((i + 1) * (double) rise / rows);
                for (int x = stairX - 2; x <= stairX + 2; x++) {
                    int ground = top(x, z);
                    boolean side = Math.abs(x - stairX) == 2;
                    for (int yy = Math.min(y - 1, ground); yy < y; yy++) p.set(x, yy, z, Blocks.STONE_BRICKS.getDefaultState());
                    if (side) {
                        // The wall each side: a retaining wall where the steps are cut in, a low parapet where they stand out.
                        int high = Math.max(y, ground);
                        for (int yy = y; yy <= high; yy++) p.set(x, yy, z, Blocks.STONE_BRICKS.getDefaultState());
                        p.set(x, high + 1, z, Blocks.STONE_BRICK_WALL.getDefaultState());
                        for (int yy = high + 2; yy <= high + 4; yy++) p.set(x, yy, z, B.AIR);
                        if (i % 5 == 3) {
                            p.set(x, high + 2, z, Blocks.STONE_BRICK_WALL.getDefaultState());
                            p.set(x, high + 3, z, Blocks.LANTERN.getDefaultState().with(LanternBlock.HANGING, true));
                            p.set(x, high + 4, z, Blocks.DEEPSLATE_TILE_SLAB.getDefaultState());
                        }
                        continue;
                    }
                    p.set(x, y, z, below < y ? Blocks.STONE_BRICK_STAIRS.getDefaultState().with(StairsBlock.FACING, Direction.SOUTH)
                            : Blocks.POLISHED_DEEPSLATE.getDefaultState());
                    for (int yy = y + 1; yy <= Math.max(y + 4, ground); yy++) p.set(x, yy, z, B.AIR);
                }
            }
            // Paving at the foot, where the path comes in.
            for (int z = FOOT_Z; z >= FOOT_Z - 1; z--) {
                for (int x = stairX - 1; x <= stairX + 1; x++) p.set(x, top(x, z), z, Blocks.POLISHED_DEEPSLATE.getDefaultState());
            }
        }

        private void gate(Country.Plot p, int x, int g, int z) {
            // The temple gate: four posts, a tiled gable roof over, the way through open.
            for (int dx : new int[]{-2, 2}) {
                for (int dz : new int[]{-1, 1}) {
                    for (int y = g + 1; y <= g + 4; y++) p.set(x + dx, y, z + dz, Blocks.DARK_OAK_LOG.getDefaultState());
                }
            }
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    p.set(x + dx, g, z + dz, Blocks.POLISHED_DEEPSLATE.getDefaultState());
                    for (int y = g + 1; y <= g + 4; y++) p.set(x + dx, y, z + dz, Blocks.AIR.getDefaultState());
                }
            }
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -1; dz <= 1; dz++) p.set(x + dx, g + 5, z + dz, Blocks.DARK_OAK_PLANKS.getDefaultState());
            }
            gableRoof(p, x - 4, z - 3, x + 4, z + 3, g + 6, true, Roof.TILE, Blocks.DARK_OAK_PLANKS.getDefaultState(), x - 2, x + 2);
            p.sign(x, g + 4, z - 2, Direction.NORTH, Blocks.DARK_OAK_WALL_SIGN.getDefaultState(), "光雲寺", "こううんじ", "Koun-ji");
            chochin(p, x - 1, g + 4, z - 2, true);
            chochin(p, x + 1, g + 4, z - 2, true);
        }

        private void hall(Country.Plot p, int g) {
            int x0 = -289, x1 = -273, z0 = -133, z1 = -121;
            // The platform: two courses of dressed stone, a step up all round.
            for (int x = x0 - 2; x <= x1 + 2; x++) {
                for (int z = z0 - 2; z <= z1 + 2; z++) {
                    for (int y = g - 2; y <= g + 1; y++) p.set(x, y, z, Blocks.POLISHED_DEEPSLATE.getDefaultState());
                    boolean edge = x == x0 - 2 || x == x1 + 2 || z == z0 - 2 || z == z1 + 2;
                    if (edge) p.set(x, g + 1, z, Blocks.DEEPSLATE_TILE_SLAB.getDefaultState().with(SlabBlock.TYPE, SlabType.TOP));
                }
            }
            for (int x = stairX - 1; x <= stairX + 1; x++) {
            p.set(x, g + 1, z0 - 3, Blocks.POLISHED_DEEPSLATE_STAIRS.getDefaultState().with(StairsBlock.FACING, Direction.SOUTH));
            p.set(x, g + 2, z0 - 2, Blocks.POLISHED_DEEPSLATE_STAIRS.getDefaultState().with(StairsBlock.FACING, Direction.SOUTH));
            p.set(x, g + 1, z0 - 2, Blocks.POLISHED_DEEPSLATE.getDefaultState());
        }
            house(p, x0, z0, x1, z1, g + 1, Direction.NORTH, Roof.TILE, Wall.TEMPLE, true, 31, 1);
            // Lanterns either side of the steps up.
            chochin(p, stairX - 2, g + 5, z0 - 2, false);
            chochin(p, stairX + 2, g + 5, z0 - 2, false);
        }

        private void cemetery(Country.Plot p, int y) {
            int x0 = -264, x1 = -246, z0 = -144, z1 = -120;
            for (int x = x0; x <= x1; x++) {
                for (int z = z0; z <= z1; z++) p.set(x, y, z, Math.floorMod(x - x0, 4) == 0 ? Blocks.GRAVEL.getDefaultState() : Blocks.PACKED_MUD.getDefaultState());
            }
            int n = 0;
            for (int x = x0 + 1; x <= x1 - 1; x += 4) {
                for (int z = z0 + 1; z <= z1 - 1; z += 2) {
                    int h = mix(x, z, 7);
                    if (h % 9 == 0) continue;
                    // Back to back across the row, their tablets stood up between them.
                    grave(p, x + 1, y + 1, z, Direction.WEST, h);
                    if (h % 3 != 0) grave(p, x + 3, y + 1, z, Direction.EAST, h >> 4);
                    for (int t = 0; t <= 1 + h % 2; t++) p.set(x + 2, y + 1 + t, z, Blocks.BAMBOO_FENCE.getDefaultState());
                    n++;
                }
            }
            tree(p, x1 - 1, y + 1, z1 - 1, Tree.CEDAR, 24);
            tree(p, x0 + 2, y + 1, z0 + 1, Tree.CEDAR, 25);
            for (int z = z0; z <= z1; z += 6) toro(p, x0, y + 1, z);
        }
    }

    // ================================================================== the kit

    enum Roof {
        THATCH, TILE, RED_TIN, BLUE_TIN;

        BlockState stairs() {
            return switch (this) {
                case THATCH -> Blocks.MUD_BRICK_STAIRS.getDefaultState();
                case TILE -> Blocks.DEEPSLATE_TILE_STAIRS.getDefaultState();
                case RED_TIN -> Blocks.CRIMSON_STAIRS.getDefaultState();
                case BLUE_TIN -> Blocks.WARPED_STAIRS.getDefaultState();
            };
        }

        BlockState slab() {
            return switch (this) {
                case THATCH -> Blocks.MUD_BRICK_SLAB.getDefaultState();
                case TILE -> Blocks.DEEPSLATE_TILE_SLAB.getDefaultState();
                case RED_TIN -> Blocks.CRIMSON_SLAB.getDefaultState();
                case BLUE_TIN -> Blocks.WARPED_SLAB.getDefaultState();
            };
        }

        /** The kawara this roof is laid in: grey ibushi tiles, or brown or blue glazed ones where it was tin. */
        int colour() {
            return switch (this) {
                case THATCH, TILE -> 0;
                case RED_TIN -> 2;
                case BLUE_TIN -> 1;
            };
        }

        BlockState full() {
            return switch (this) {
                case THATCH -> Blocks.MUDDY_MANGROVE_ROOTS.getDefaultState();
                case TILE -> Blocks.DEEPSLATE_TILES.getDefaultState();
                case RED_TIN -> Blocks.CRIMSON_PLANKS.getDefaultState();
                case BLUE_TIN -> Blocks.WARPED_PLANKS.getDefaultState();
            };
        }
    }

    enum Wall {
        /** Dark boards below, earth plaster above, between dark posts. */
        FARM,
        /** White plaster over dark boards. */
        PLASTER,
        /** Boards charred black all the way up, as by the sea. */
        BOARD,
        /** Plaster and lattice, the posts unpainted. */
        TEMPLE
    }

    enum Tree {PINE, PERSIMMON, CHERRY, CEDAR, MAPLE}

    static int mix(int x, int z, int salt) {
        int h = x * 0x27d4eb2d ^ z * 0x165667b1 ^ salt * 0x5bd1e995;
        h ^= h >>> 15;
        h *= 0x85ebca6b;
        h ^= h >>> 13;
        return h & 0x7fffffff;
    }

    private static final class B {
        static final BlockState AIR = Blocks.AIR.getDefaultState();
    }

    private static BlockState connect(BlockState s, Direction.Axis axis) {
        BooleanProperty a = axis == Direction.Axis.X ? HorizontalConnectingBlock.EAST : HorizontalConnectingBlock.NORTH;
        BooleanProperty b = axis == Direction.Axis.X ? HorizontalConnectingBlock.WEST : HorizontalConnectingBlock.SOUTH;
        return s.with(a, true).with(b, true);
    }

    private static BlockState wall(BlockState s, Direction.Axis axis) {
        if (axis == Direction.Axis.X) return s.with(WallBlock.EAST_SHAPE, WallShape.LOW).with(WallBlock.WEST_SHAPE, WallShape.LOW).with(WallBlock.UP, false);
        return s.with(WallBlock.NORTH_SHAPE, WallShape.LOW).with(WallBlock.SOUTH_SHAPE, WallShape.LOW).with(WallBlock.UP, false);
    }

    /** A strip of lane: gravel and packed earth, worn. */
    static void lane(Country.Plot p, int x, int y, int z, int h) {
        int r = mix(x, z, 3) % 10;
        p.set(x, y, z, r < 5 ? Blocks.DIRT_PATH.getDefaultState() : r < 8 ? Blocks.GRAVEL.getDefaultState() : Blocks.COARSE_DIRT.getDefaultState());
        p.set(x, y - 1, z, Blocks.DIRT.getDefaultState());
        for (int yy = y + 1; yy <= y + 3; yy++) {
            BlockState s = p.get(x, yy, z);
            if (!s.isAir() && !s.isOf(Blocks.WATER)) p.set(x, yy, z, B.AIR);
        }
    }

    /** A flight of stone steps from one level up to another, starting here and going the way given. */
    static void flight(Country.Plot p, int xa, int xb, int z, Direction up, int from, int to) {
        int rise = to - from;
        if (rise <= 0) return;
        Direction side = up.rotateYClockwise();
        for (int i = 1; i <= rise; i++) {
            for (int w = 0; w <= Math.abs(xb - xa); w++) {
                int bx = up.getAxis() == Direction.Axis.Z ? Math.min(xa, xb) + w : xa + up.getOffsetX() * (i - 1);
                int bz = up.getAxis() == Direction.Axis.Z ? z + up.getOffsetZ() * (i - 1) : z + side.getOffsetZ() * 0 + w;
                int y = from + i;
                for (int yy = from - 1; yy < y; yy++) p.set(bx, yy, bz, Blocks.STONE_BRICKS.getDefaultState());
                p.set(bx, y, bz, Blocks.STONE_BRICK_STAIRS.getDefaultState().with(StairsBlock.FACING, up));
                for (int yy = y + 1; yy <= Math.max(to, y) + 3; yy++) p.set(bx, yy, bz, B.AIR);
            }
        }
    }

    // ------------------------------------------------------------------ houses

    static void house(Country.Plot p, int x0, int z0, int x1, int z1, int g, Direction front, Roof roof, Wall wall, boolean engawa, int seed) {
        house(p, x0, z0, x1, z1, g, front, roof, wall, engawa, seed, 1);
    }

    /**
     * A house on its stone footing: the floor a block up off the yard, walls of posts with boards and plaster between,
     * windows of paper screens lit from inside, a sliding door to the front with a lantern by it, a veranda along the
     * front if it has one, and its roof. Two storeys if asked.
     */
    static void house(Country.Plot p, int x0, int z0, int x1, int z1, int g, Direction front, Roof roof, Wall wall, boolean engawa, int seed, int storeys) {
        if (!p.overlaps(x0 - 4, z0 - 4, x1 + 4, z1 + 4)) return;
        int f = g + 1, height = storeys == 2 ? 6 : wall == Wall.TEMPLE ? 4 : 3, top = f + height + 1;
        int over = roof == Roof.THATCH ? 2 : wall == Wall.TEMPLE ? 3 : 1;
        // Clear the air, and the yard under the eaves.
        for (int x = x0 - over; x <= x1 + over; x++) {
            for (int z = z0 - over; z <= z1 + over; z++) {
                for (int y = g + 1; y <= top + 12; y++) p.set(x, y, z, B.AIR);
                boolean inside = x >= x0 && x <= x1 && z >= z0 && z <= z1;
                if (!inside && wall != Wall.TEMPLE) p.set(x, g, z, Blocks.GRAVEL.getDefaultState());
            }
        }
        BlockState post = wall == Wall.BOARD ? Blocks.STRIPPED_DARK_OAK_LOG.getDefaultState() : Blocks.DARK_OAK_LOG.getDefaultState();
        BlockState lower = wall == Wall.TEMPLE ? Blocks.DARK_OAK_PLANKS.getDefaultState() : Blocks.DARK_OAK_PLANKS.getDefaultState();
        BlockState upper = switch (wall) {
            case FARM -> Blocks.PACKED_MUD.getDefaultState();
            case PLASTER, TEMPLE -> Blocks.WHITE_CONCRETE.getDefaultState();
            case BOARD -> Blocks.DARK_OAK_PLANKS.getDefaultState();
        };
        Direction.Axis frontAxis = front.getAxis();
        int doorX = (x0 + x1) / 2, doorZ = (z0 + z1) / 2;
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                boolean edgeX = x == x0 || x == x1, edgeZ = z == z0 || z == z1;
                // The footing and the floor: tatami inside, a beaten-earth entry by the door.
                p.set(x, g, z, Blocks.COBBLED_DEEPSLATE.getDefaultState());
                if (!edgeX && !edgeZ) {
                    boolean entry = frontAxis == Direction.Axis.Z ? Math.abs(x - doorX) <= 1 && Math.abs(z - (front == Direction.SOUTH ? z1 : z0)) <= 2
                            : Math.abs(z - doorZ) <= 1 && Math.abs(x - (front == Direction.EAST ? x1 : x0)) <= 2;
                    p.set(x, f, z, entry ? Blocks.PACKED_MUD.getDefaultState() : wall == Wall.TEMPLE ? Blocks.DARK_OAK_PLANKS.getDefaultState()
                            : Blocks.HAY_BLOCK.getDefaultState().with(PillarBlock.AXIS, Math.floorMod(x / 2 + z, 2) == 0 ? Direction.Axis.X : Direction.Axis.Z));
                    if (storeys == 2) p.set(x, f + 4, z, Blocks.DARK_OAK_PLANKS.getDefaultState());
                    continue;
                }
                p.set(x, f, z, Blocks.STONE_BRICKS.getDefaultState());
                // Posts at the corners and every three blocks.
                int along = edgeZ ? x - x0 : z - z0;
                boolean corner = edgeX && edgeZ, postHere = corner || along % 3 == 0;
                Direction out = edgeZ ? (z == z0 ? Direction.NORTH : Direction.SOUTH) : (x == x0 ? Direction.WEST : Direction.EAST);
                Direction.Axis runs = edgeZ ? Direction.Axis.X : Direction.Axis.Z;
                for (int y = f + 1; y <= f + height; y++) {
                    int up = y - f;
                    BlockState s;
                    if (postHere) s = post;
                    else if (storeys == 2 && up == 4) s = Blocks.DARK_OAK_PLANKS.getDefaultState();
                    else if (up == 1) s = lower;
                    else {
                        boolean window = (up == 2 || storeys == 2 && up == 5) && mix(x, z, seed + up) % 3 != 0;
                        boolean screens = engawa && out == front && up <= 2 + (wall == Wall.TEMPLE ? 1 : 0);
                        // By the sea: the front's ground floor is all lattice over the screens, and the upstairs is
                        // plastered, its windows along the front behind a rail.
                        if (wall == Wall.BOARD && out == front && (up == 2 || up == 3 || up == 5)) window = true;
                        if (screens || window) s = connect(Blocks.WHITE_STAINED_GLASS_PANE.getDefaultState(), runs);
                        else s = wall == Wall.BOARD && storeys == 2 && up >= 5 ? Blocks.WHITE_WOOL.getDefaultState() : upper;
                    }
                    if (engawa && out == front && !postHere && up == 1) s = connect(Blocks.WHITE_STAINED_GLASS_PANE.getDefaultState(), runs);
                    p.set(x, y, z, s);
                }
                p.set(x, f + height + 1, z, Blocks.DARK_OAK_PLANKS.getDefaultState());
            }
        }
        // Light inside, so the screens glow at night.
        for (int x = x0 + 2; x <= x1 - 2; x += 4) {
            for (int z = z0 + 2; z <= z1 - 2; z += 4) {
                p.set(x, f + 2, z, Blocks.LIGHT.getDefaultState().with(LightBlock.LEVEL_15, 13));
                if (storeys == 2) p.set(x, f + 6, z, Blocks.LIGHT.getDefaultState().with(LightBlock.LEVEL_15, 13));
            }
        }
        if (wall != Wall.TEMPLE) {
            p.set(x0 + 1, f + 1, z0 + 1, ModBlocks.FUTON.getDefaultState());
            p.set(x1 - 1, f + 1, z1 - 1, Blocks.POTTED_FERN.getDefaultState());
        }
        // The door: a sliding door's worth of opening, two wide where the front's long enough.
        int dx = frontAxis == Direction.Axis.Z ? doorX : front == Direction.EAST ? x1 : x0;
        int dz = frontAxis == Direction.Axis.Z ? (front == Direction.SOUTH ? z1 : z0) : doorZ;
        Direction runs = front.rotateYClockwise();
        door(p, dx, f + 1, dz, front, wall == Wall.TEMPLE ? Blocks.DARK_OAK_DOOR : Blocks.SPRUCE_DOOR, false);
        if (!engawa) {
            door(p, dx + runs.getOffsetX(), f + 1, dz + runs.getOffsetZ(), front, wall == Wall.TEMPLE ? Blocks.DARK_OAK_DOOR : Blocks.SPRUCE_DOOR, true);
        }
        // The family's nameplate by the door, and the gas meter along the wall.
        if (!engawa && wall != Wall.TEMPLE) {
            int px = dx - runs.getOffsetX() + front.getOffsetX(), pz = dz - runs.getOffsetZ() + front.getOffsetZ();
            p.set(px, f + 2, pz, HouseBlocks.of(HouseBlocks.NAMEPLATE, front, mix(x0, z0, seed + 31) % 12));
            int mx = dx - runs.getOffsetX() * 2 + front.getOffsetX(), mz = dz - runs.getOffsetZ() * 2 + front.getOffsetZ();
            if (mix(x0, z0, seed + 32) % 2 == 0) p.set(mx, f + 1, mz, HouseBlocks.of(HouseBlocks.GAS_METER, front, 0));
        }
        int sx = dx + front.getOffsetX(), sz = dz + front.getOffsetZ();
        p.set(sx, g + 1, sz, Blocks.DEEPSLATE_TILE_SLAB.getDefaultState());
        p.set(sx + runs.getOffsetX(), g + 1, sz + runs.getOffsetZ(), Blocks.DEEPSLATE_TILE_SLAB.getDefaultState());
        chochin(p, dx - runs.getOffsetX() * 2 + front.getOffsetX(), f + height, dz - runs.getOffsetZ() * 2 + front.getOffsetZ(), wall != Wall.TEMPLE);
        // The veranda: boards along the front at the floor's height.
        if (engawa) {
            for (int i = -1; i <= (frontAxis == Direction.Axis.Z ? x1 - x0 + 1 : z1 - z0 + 1); i++) {
                int ex = frontAxis == Direction.Axis.Z ? x0 + i : dx + front.getOffsetX();
                int ez = frontAxis == Direction.Axis.Z ? dz + front.getOffsetZ() : z0 + i;
                if (frontAxis == Direction.Axis.Z && (ex == dx || ex == dx + runs.getOffsetX())) continue;
                if (frontAxis == Direction.Axis.X && (ez == dz || ez == dz + runs.getOffsetZ())) continue;
                p.set(ex, f, ez, Blocks.DARK_OAK_SLAB.getDefaultState().with(SlabBlock.TYPE, SlabType.TOP));
                p.set(ex, g, ez, Blocks.COBBLED_DEEPSLATE.getDefaultState());
            }
        }
        // A pent roof over the ground floor's front, on a two-storey house.
        if (storeys == 2) {
            for (int i = -1; i <= (frontAxis == Direction.Axis.Z ? x1 - x0 + 1 : z1 - z0 + 1); i++) {
                int ex = frontAxis == Direction.Axis.Z ? x0 + i : dx + front.getOffsetX();
                int ez = frontAxis == Direction.Axis.Z ? dz + front.getOffsetZ() : z0 + i;
                p.set(ex, f + 4, ez, HouseBlocks.kawara(front, roof.colour(), 2));
            }
        }
        if (wall == Wall.BOARD) lattice(p, x0, z0, x1, z1, f, front, dx, dz, storeys, engawa);
        if (wall != Wall.TEMPLE) fittings(p, x0, z0, x1, z1, f, height, front, dx, dz, wall, seed);
        // The roof.
        int r = f + height + 1;
        if (roof == Roof.THATCH || wall == Wall.TEMPLE) hipRoof(p, x0 - over, z0 - over, x1 + over, z1 + over, r, roof);
        else gableRoof(p, x0 - over, z0 - over, x1 + over, z1 + over, r, (x1 - x0) >= (z1 - z0), roof, upper, (x1 - x0) >= (z1 - z0) ? x0 : z0, (x1 - x0) >= (z1 - z0) ? x1 : z1);
    }

    /**
     * A fisherman's house's front, the way they are at Ine and Tomonoura: dark slatted screens over the ground floor's
     * windows on a board sill, either side of the door, and grilles over the upstairs windows above the pent roof.
     */
    private static void lattice(Country.Plot p, int x0, int z0, int x1, int z1, int f, Direction front, int dx, int dz, int storeys, boolean engawa) {
        Direction runs = front.rotateYClockwise();
        boolean alongX = front.getAxis() == Direction.Axis.Z;
        int a = alongX ? x0 : z0, b = alongX ? x1 : z1, door = alongX ? dx : dz, step = alongX ? runs.getOffsetX() : runs.getOffsetZ();
        BlockState slats = Blocks.DARK_OAK_TRAPDOOR.getDefaultState().with(net.minecraft.block.TrapdoorBlock.FACING, front).with(net.minecraft.block.TrapdoorBlock.OPEN, true);
        BlockState sill = Blocks.DARK_OAK_SLAB.getDefaultState().with(SlabBlock.TYPE, SlabType.TOP);
        for (int t = a + 1; t < b; t++) {
            int x = alongX ? t : dx + front.getOffsetX(), z = alongX ? dz + front.getOffsetZ() : t;
            int k = (t - door) * step;
            boolean post = Math.floorMod(t - a, 3) == 0;
            // Upstairs, an aluminium grille over each window.
            if (storeys == 2 && !post) p.set(x, f + 5, z, HouseBlocks.of(HouseBlocks.WINDOW_BITS, front, 0));
            if (engawa || (k >= -2 && k <= 1) || post) continue;
            p.set(x, f + 1, z, sill);
            p.set(x, f + 2, z, slats);
            p.set(x, f + 3, z, slats);
        }
    }

    /**
     * What's on the outside of a lived-in house: a drainpipe down each front corner from the eaves, the air
     * conditioner's outdoor unit up on its brackets at the back, and a pot or two of something by the door.
     */
    private static void fittings(Country.Plot p, int x0, int z0, int x1, int z1, int f, int height, Direction front, int dx, int dz, Wall wall, int seed) {
        Direction runs = front.rotateYClockwise(), back = front.getOpposite();
        boolean alongX = front.getAxis() == Direction.Axis.Z;
        int fz = front == Direction.SOUTH ? z1 : z0, fx = front == Direction.EAST ? x1 : x0;
        for (Direction side : new Direction[]{runs, runs.getOpposite()}) {
            int cx = alongX ? (side.getOffsetX() > 0 ? x1 : x0) : fx, cz = alongX ? fz : (side.getOffsetZ() > 0 ? z1 : z0);
            int px = cx + side.getOffsetX(), pz = cz + side.getOffsetZ();
            if (!p.get(px, f, pz).isAir()) continue;
            for (int y = f; y <= f + height; y++) {
                int part = y == f ? 2 : y == f + height ? 1 : 0;
                p.set(px, y, pz, HouseBlocks.of(HouseBlocks.DRAINPIPE, side, wall == Wall.PLASTER ? 0 : 1, part));
            }
        }
        if (wall != Wall.FARM) {
            int bx = alongX ? (x0 + x1) / 2 + runs.getOffsetX() * 2 : (front == Direction.EAST ? x0 : x1) + back.getOffsetX();
            int bz = alongX ? (front == Direction.SOUTH ? z0 : z1) + back.getOffsetZ() : (z0 + z1) / 2 + runs.getOffsetZ() * 2;
            if (p.get(bx, f + 2, bz).isAir()) p.set(bx, f + 2, bz, HouseBlocks.of(HouseBlocks.AC_UNIT, back, 1));
        }
        BlockState[] pots = {Blocks.POTTED_AZALEA_BUSH.getDefaultState(), Blocks.POTTED_FERN.getDefaultState(), Blocks.POTTED_RED_TULIP.getDefaultState(), Blocks.POTTED_FLOWERING_AZALEA_BUSH.getDefaultState()};
        int ox = dx + front.getOffsetX(), oz = dz + front.getOffsetZ();
        for (int k : new int[]{2, -3}) {
            int x = ox + runs.getOffsetX() * k, z = oz + runs.getOffsetZ() * k;
            if (p.get(x, f, z).isAir() && mix(x, z, seed + 61) % 3 != 0) p.set(x, f, z, pots[mix(x, z, seed + 62) % pots.length]);
        }
    }

    static void door(Country.Plot p, int x, int y, int z, Direction facing, net.minecraft.block.Block kind, boolean right) {
        BlockState d = kind.getDefaultState().with(DoorBlock.FACING, facing).with(DoorBlock.HINGE, right ? net.minecraft.block.enums.DoorHinge.RIGHT : net.minecraft.block.enums.DoorHinge.LEFT);
        p.set(x, y, z, d.with(DoorBlock.HALF, DoubleBlockHalf.LOWER));
        p.set(x, y + 1, z, d.with(DoorBlock.HALF, DoubleBlockHalf.UPPER));
    }

    static void chochin(Country.Plot p, int x, int y, int z, boolean white) {
        p.set(x, y, z, (white ? ModBlocks.CHOCHIN_WHITE : ModBlocks.CHOCHIN_RED).getDefaultState().with(ChochinBlock.LIT, true));
    }

    /** Stairs set the right way for a cell on the edge of a roof's layer, rising inward. */
    private static BlockState edgeStair(BlockState stairs, boolean n, boolean s, boolean w, boolean e) {
        Direction a = null, b = null;
        if (n) a = Direction.SOUTH;
        if (s) a = Direction.NORTH;
        if (w) b = Direction.EAST;
        if (e) b = Direction.WEST;
        if (a != null && b != null) {
            // An outside corner: the high quarter toward the middle of the roof.
            StairShape shape = a.rotateYCounterclockwise() == b ? StairShape.OUTER_LEFT : StairShape.OUTER_RIGHT;
            return stairs.with(StairsBlock.FACING, a).with(StairsBlock.SHAPE, shape);
        }
        return stairs.with(StairsBlock.FACING, a != null ? a : b);
    }

    /** A hipped roof, sloping on all four sides: tiles or tin in stairs, or thatch thick and steep. */
    static void hipRoof(Country.Plot p, int x0, int z0, int x1, int z1, int y, Roof roof) {
        if (roof != Roof.THATCH) {
            kawaraHip(p, x0, z0, x1, z1, y, roof.colour());
            return;
        }
        for (int k = 0; ; k++) {
            int a0 = x0 + k, a1 = x1 - k, b0 = z0 + k, b1 = z1 - k;
            if (a0 > a1 || b0 > b1) break;
            int yy = y + k;
            if (a0 == a1 || b0 == b1) {
                // The ridge.
                for (int x = a0; x <= a1; x++) {
                    for (int z = b0; z <= b1; z++) {
                        p.set(x, yy, z, roof == Roof.THATCH ? Blocks.DARK_OAK_LOG.getDefaultState().with(PillarBlock.AXIS, a0 == a1 ? Direction.Axis.Z : Direction.Axis.X) : roof.full());
                        p.set(x, yy + 1, z, roof == Roof.THATCH ? Blocks.MUD_BRICK_SLAB.getDefaultState()
                                : roof == Roof.TILE ? HouseBlocks.ridge(a0 == a1 ? Direction.Axis.Z : Direction.Axis.X, 0, false) : roof.slab());
                    }
                }
                break;
            }
            for (int x = a0; x <= a1; x++) {
                for (int z = b0; z <= b1; z++) {
                    boolean n = z == b0, s = z == b1, w = x == a0, e = x == a1;
                    if (!(n || s || w || e)) continue;
                    if (roof == Roof.THATCH) {
                        p.set(x, yy, z, k == 0 ? Blocks.MANGROVE_ROOTS.getDefaultState() : roof.full());
                        // Thick: a second course under the first, inside.
                        if (k > 0) p.set(x, yy - 1, z, roof.full());
                    } else {
                        p.set(x, yy, z, edgeStair(roof.stairs(), n, s, w, e));
                    }
                }
            }
            if (b1 - b0 == 1 || a1 - a0 == 1) {
                // A two-wide ridge: capped along its length.
                for (int x = a0; x <= a1; x++) {
                    for (int z = b0; z <= b1; z++) {
                        boolean end = (b1 - b0 == 1) ? (x == a0 || x == a1) : (z == b0 || z == b1);
                        if (!end) p.set(x, yy + 1, z, roof == Roof.THATCH ? Blocks.DARK_OAK_LOG.getDefaultState().with(PillarBlock.AXIS, b1 - b0 == 1 ? Direction.Axis.X : Direction.Axis.Z) : roof.slab());
                    }
                }
                break;
            }
        }
    }

    /**
     * A hipped roof in kawara, the way a temple's or a bathhouse's is: the round ends of the tiles along the eaves all
     * round, then whole courses a block up each, steep, to a ridge of round tiles along the top.
     */
    static void kawaraHip(Country.Plot p, int x0, int z0, int x1, int z1, int y, int colour) {
        for (int k = 0; ; k++) {
            int a0 = x0 + k, a1 = x1 - k, b0 = z0 + k, b1 = z1 - k;
            if (a0 > a1 || b0 > b1) break;
            int yy = y + Math.max(0, k - 1), shape = k == 0 ? 2 : 1;
            boolean line = a0 == a1 || b0 == b1, last = line || a1 - a0 == 1 || b1 - b0 == 1;
            for (int x = a0; x <= a1; x++) {
                for (int z = b0; z <= b1; z++) {
                    boolean n = z == b0, s = z == b1, w = x == a0, e = x == a1;
                    if (!(n || s || w || e)) continue;
                    // Down the slope this cell is on; along a ridge, down the long sides.
                    boolean wide = a1 - a0 >= b1 - b0;
                    Direction down = wide ? (n ? Direction.NORTH : s ? Direction.SOUTH : w ? Direction.WEST : Direction.EAST)
                            : (w ? Direction.WEST : e ? Direction.EAST : n ? Direction.NORTH : Direction.SOUTH);
                    p.set(x, yy, z, HouseBlocks.kawara(down, colour, line ? 1 : shape));
                    for (int f = y; f < yy; f++) p.set(x, f, z, HouseBlocks.kawara(down, colour, 1));
                }
            }
            if (last) {
                // The ridge: round tiles along the top, on whichever row runs the length of it.
                boolean alongX = b1 - b0 <= a1 - a0;
                for (int x = a0; x <= a1; x++) {
                    for (int z = b0; z <= b1; z++) {
                        if (alongX ? z != b0 : x != a0) continue;
                        p.set(x, yy + 1, z, HouseBlocks.ridge(alongX ? Direction.Axis.X : Direction.Axis.Z, colour, false));
                    }
                }
                break;
            }
        }
    }

    /**
     * A gabled roof with its ridge along x (or z), laid the way the town's are: kawara in half-block courses from eaves
     * that show the tiles' round ends up to a ridge of round tiles, grey ibushi tiles, or blue or brown glazed ones where
     * it used to be tin. The triangle at each end is filled in with the wall's own stuff between the walls' lines.
     */
    static void gableRoof(Country.Plot p, int x0, int z0, int x1, int z1, int y, boolean alongX, Roof roof, BlockState gable, int wallA, int wallB) {
        int lo = alongX ? z0 : x0, hi = alongX ? z1 : x1, from = alongX ? x0 : z0, to = alongX ? x1 : z1;
        int colour = roof.colour();
        Direction toLo = alongX ? Direction.NORTH : Direction.WEST, toHi = toLo.getOpposite();
        Direction.Axis ridge = alongX ? Direction.Axis.X : Direction.Axis.Z;
        int top = (hi - lo) / 2;
        for (int c = lo; c <= hi; c++) {
            int d = Math.min(c - lo, hi - c), lv = d + 1;
            int yy = y + (lv - 1) / 2;
            int shape = lv == 1 ? 2 : (lv - 1) % 2 == 0 ? 0 : 1;
            Direction down = c - lo < hi - c ? toLo : toHi;
            if (c - lo == hi - c) down = toLo;
            for (int t = from; t <= to; t++) {
                // The gable ends, under the slope.
                if (t == wallA || t == wallB) {
                    for (int f = y; f < yy; f++) set(p, alongX, t, f, c, gable);
                } else if (t > Math.min(wallA, wallB) && t < Math.max(wallA, wallB) && c > lo && c < hi) {
                    for (int f = y; f < yy; f++) set(p, alongX, t, f, c, HouseBlocks.kawara(down, colour, 1));
                }
                set(p, alongX, t, yy, c, HouseBlocks.kawara(down, colour, shape));
                // Round ridge tiles along the top.
                if (d == top) set(p, alongX, t, yy + 1, c, HouseBlocks.ridge(ridge, colour, shape == 0));
            }
        }
    }

    private static void set(Country.Plot p, boolean alongX, int t, int y, int c, BlockState s) {
        if (alongX) p.set(t, y, c, s);
        else p.set(c, y, t, s);
    }

    /** A storehouse: thick white walls on a dark footing, a heavy door, a little shuttered window high up. */
    static void kura(Country.Plot p, int x0, int z0, int x1, int z1, int g, Roof roof) {
        if (!p.overlaps(x0 - 3, z0 - 3, x1 + 3, z1 + 3)) return;
        for (int x = x0 - 1; x <= x1 + 1; x++) {
            for (int z = z0 - 1; z <= z1 + 1; z++) for (int y = g + 1; y <= g + 14; y++) p.set(x, y, z, B.AIR);
        }
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                p.set(x, g, z, Blocks.COBBLED_DEEPSLATE.getDefaultState());
                boolean edge = x == x0 || x == x1 || z == z0 || z == z1;
                for (int y = g + 1; y <= g + 6; y++) {
                    if (!edge) {
                        p.set(x, y, z, B.AIR);
                        continue;
                    }
                    p.set(x, y, z, y <= g + 2 ? Blocks.DEEPSLATE_TILES.getDefaultState() : Blocks.WHITE_CONCRETE.getDefaultState());
                }
            }
        }
        int mx = (x0 + x1) / 2;
        door(p, mx, g + 1, z1, Direction.SOUTH, Blocks.DARK_OAK_DOOR, false);
        p.set(mx, g + 5, z1, Blocks.DARK_OAK_TRAPDOOR.getDefaultState().with(net.minecraft.block.TrapdoorBlock.FACING, Direction.SOUTH).with(net.minecraft.block.TrapdoorBlock.OPEN, true));
        gableRoof(p, x0 - 1, z0 - 1, x1 + 1, z1 + 1, g + 7, false, roof, Blocks.WHITE_CONCRETE.getDefaultState(), z0, z1);
        for (int z = z0 - 1; z <= z1 + 1; z++) {
            p.set(x0 - 1, g + 6, z, Blocks.DARK_OAK_SLAB.getDefaultState().with(SlabBlock.TYPE, SlabType.TOP));
            p.set(x1 + 1, g + 6, z, Blocks.DARK_OAK_SLAB.getDefaultState().with(SlabBlock.TYPE, SlabType.TOP));
        }
    }

    /** A shed open to the south: posts, board walls on three sides, a tin roof, firewood stacked along the back. */
    static void shed(Country.Plot p, int x0, int z0, int x1, int z1, int g, Roof roof) {
        if (!p.overlaps(x0 - 3, z0 - 3, x1 + 3, z1 + 3)) return;
        for (int x = x0 - 1; x <= x1 + 1; x++) {
            for (int z = z0 - 1; z <= z1 + 1; z++) {
                for (int y = g + 1; y <= g + 10; y++) p.set(x, y, z, B.AIR);
                p.set(x, g, z, Blocks.PACKED_MUD.getDefaultState());
            }
        }
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                boolean edge = x == x0 || x == x1 || z == z0 || z == z1;
                if (!edge) continue;
                boolean post = (x == x0 || x == x1) && (z == z0 || z == z1) || (z == z1 && Math.floorMod(x - x0, 3) == 0);
                for (int y = g + 1; y <= g + 4; y++) {
                    if (post) p.set(x, y, z, Blocks.STRIPPED_DARK_OAK_LOG.getDefaultState());
                    else if (z != z1) p.set(x, y, z, Blocks.DARK_OAK_PLANKS.getDefaultState());
                }
                if (z == z0 && x > x0 && x < x1) {
                    p.set(x, g + 1, z + 1, Blocks.OAK_LOG.getDefaultState().with(PillarBlock.AXIS, Direction.Axis.Z));
                    if (mix(x, z, 5) % 3 > 0) p.set(x, g + 2, z + 1, Blocks.OAK_LOG.getDefaultState().with(PillarBlock.AXIS, Direction.Axis.Z));
                }
            }
        }
        // Boarded up under the roof at each end, as far as the tiles.
        gableRoof(p, x0 - 1, z0 - 1, x1 + 1, z1 + 1, g + 5, true, roof, Blocks.DARK_OAK_PLANKS.getDefaultState(), x0, x1);
        p.set((x0 + x1) / 2, g + 4, (z0 + z1) / 2, Blocks.LANTERN.getDefaultState().with(LanternBlock.HANGING, true));
    }

    /** A tobacco shop and general store: open front, its shelves, the machines outside lit up. */
    static void shop(Country.Plot p, int x0, int z0, int x1, int z1, int g) {
        house(p, x0, z0, x1, z1, g, Direction.NORTH, Roof.TILE, Wall.PLASTER, false, 41);
        if (!p.overlaps(x0 - 4, z0 - 4, x1 + 4, z1 + 4)) return;
        vending(p, x1 + 1, g + 1, z0 - 1, Direction.NORTH);
        vending(p, x1, g + 1, z0 - 1, Direction.NORTH, com.kokuhaku.block.MachineBlocks.CIGARETTE);
        p.set(x0 + 1, g + 1, z0 - 1, Blocks.RED_CONCRETE.getDefaultState());
        p.set(x0 + 1, g + 2, z0 - 1, Blocks.RED_CONCRETE.getDefaultState());
        p.sign(x0 + 1, g + 2, z0 - 2, Direction.NORTH, Blocks.DARK_OAK_WALL_SIGN.getDefaultState(), "たばこ", "やまだ商店", "Yamada's");
        p.set(x0 + 1, g + 3, z0 - 1, Blocks.LANTERN.getDefaultState());
    }

    /** The fishermen's co-op shed on the quay: open sides, a tin roof, white fish boxes stacked, the kei truck. */
    static void market(Country.Plot p, int x0, int z0, int x1, int z1, int g) {
        if (!p.overlaps(x0 - 3, z0 - 3, x1 + 3, z1 + 3)) return;
        for (int x = x0 - 1; x <= x1 + 1; x++) {
            for (int z = z0 - 1; z <= z1 + 1; z++) {
                for (int y = g + 1; y <= g + 12; y++) p.set(x, y, z, B.AIR);
                p.set(x, g, z, Blocks.SMOOTH_STONE.getDefaultState());
            }
        }
        for (int x = x0; x <= x1; x += 3) {
            for (int z : new int[]{z0, z1}) for (int y = g + 1; y <= g + 4; y++) p.set(x, y, z, Blocks.STRIPPED_DARK_OAK_LOG.getDefaultState());
        }
        gableRoof(p, x0 - 1, z0 - 1, x1 + 1, z1 + 1, g + 5, true, Roof.BLUE_TIN, Blocks.WHITE_CONCRETE.getDefaultState(), Integer.MIN_VALUE, Integer.MIN_VALUE);
        for (int x = x0 + 1; x < x1; x++) {
            for (int z = z0 + 1; z <= z0 + 2; z++) {
                int h = mix(x, z, 9) % 3;
                for (int y = g + 1; y <= g + h; y++) p.set(x, y, z, Blocks.WHITE_CONCRETE.getDefaultState());
            }
        }
        p.set(x0 + 2, g + 4, (z0 + z1) / 2, Blocks.LANTERN.getDefaultState().with(LanternBlock.HANGING, true));
        p.set(x1 - 2, g + 4, (z0 + z1) / 2, Blocks.LANTERN.getDefaultState().with(LanternBlock.HANGING, true));
        p.sign(x0, g + 3, z0 - 1, Direction.NORTH, Blocks.MANGROVE_WALL_SIGN.getDefaultState(), "はまうら", "漁協", "Fishing co-op");
    }

    // ------------------------------------------------------------------ things in the yards

    /** A kei truck, white, cab forward, its little flatbed with a load in it. */
    static void kei(Country.Plot p, int x, int y, int z, Direction facing) {
        Direction side = facing.rotateYClockwise();
        BlockState body = Blocks.WHITE_CONCRETE.getDefaultState(), wheel = Blocks.BLACK_CONCRETE.getDefaultState();
        for (int i = 0; i < 4; i++) {
            for (int s = 0; s <= 1; s++) {
                int bx = x - facing.getOffsetX() * i + side.getOffsetX() * s, bz = z - facing.getOffsetZ() * i + side.getOffsetZ() * s;
                p.set(bx, y, bz, i == 1 || i == 3 ? wheel : body);
                if (i == 0) p.set(bx, y + 1, bz, Blocks.GLASS.getDefaultState());
                if (i == 1) p.set(bx, y + 1, bz, body);
                if (i <= 1) p.set(bx, y + 2, bz, Blocks.WHITE_CARPET.getDefaultState());
                if (i >= 2) p.set(bx, y + 1, bz, (i + s) % 2 == 0 ? Blocks.OAK_LOG.getDefaultState().with(PillarBlock.AXIS, facing.getAxis()) : Blocks.COMPOSTER.getDefaultState());
            }
        }
    }

    /** A drinks machine with its back to whatever's behind it, lit. */
    static void vending(Country.Plot p, int x, int y, int z, Direction facing) {
        vending(p, x, y, z, facing, com.kokuhaku.block.MachineBlocks.drinkFor(x, z));
    }

    static void vending(Country.Plot p, int x, int y, int z, Direction facing, net.minecraft.block.Block machine) {
        p.set(x, y, z, com.kokuhaku.block.MachineBlocks.facing(machine, facing));
        p.set(x, y + 1, z, com.kokuhaku.block.MachineBlocks.top(facing, true));
    }

    /** Bicycles against a wall, nose in. */
    static void bikes(Country.Plot p, int x, int y, int z, Direction along, int n) {
        for (int i = 0; i < n; i++) p.set(x + along.getOffsetX() * i, y, z + along.getOffsetZ() * i, Blocks.BIRCH_FENCE_GATE.getDefaultState().with(FenceGateBlock.FACING, along));
    }

    /** A washing line between two poles, with the washing out on it. */
    static void laundry(Country.Plot p, int x, int y, int z, boolean alongX, int length) {
        Direction.Axis axis = alongX ? Direction.Axis.X : Direction.Axis.Z;
        for (int i = 0; i <= length; i++) {
            int bx = alongX ? x + i : x, bz = alongX ? z : z + i;
            boolean end = i == 0 || i == length;
            if (end) {
                p.set(bx, y, bz, Blocks.BAMBOO_FENCE.getDefaultState());
                p.set(bx, y + 1, bz, Blocks.BAMBOO_FENCE.getDefaultState());
            }
            p.set(bx, y + 2, bz, connect(Blocks.BAMBOO_FENCE.getDefaultState(), axis));
            if (!end && mix(bx, bz, 1) % 4 != 0) {
                BlockState[] cloth = {Blocks.WHITE_WALL_BANNER.getDefaultState(), Blocks.LIGHT_BLUE_WALL_BANNER.getDefaultState(), Blocks.PINK_WALL_BANNER.getDefaultState(),
                        Blocks.WHITE_WALL_BANNER.getDefaultState(), Blocks.LIGHT_GRAY_WALL_BANNER.getDefaultState()};
                Direction face = alongX ? Direction.SOUTH : Direction.EAST;
                p.set(bx + face.getOffsetX(), y + 2, bz + face.getOffsetZ(), cloth[mix(bx, bz, 2) % cloth.length].with(WallBannerBlock.FACING, face));
            }
        }
    }

    /** The yard along the front of a row of houses: gravel, stepping stones, a few pots and shrubs. */
    static void garden(Country.Plot p, int x0, int z0, int x1, int z1, int g) {
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                if (!p.get(x, g + 1, z).isAir()) continue;
                int h = mix(x, z, 13) % 20;
                if (h == 0) p.set(x, g + 1, z, Blocks.POTTED_AZALEA_BUSH.getDefaultState());
                else if (h == 1) p.set(x, g + 1, z, Blocks.AZALEA.getDefaultState());
                else if (h == 2) p.set(x, g + 1, z, Blocks.FERN.getDefaultState());
            }
        }
    }

    /** Rows of vegetables: cabbages and leeks and potatoes, in raised beds. */
    static void crops(Country.Plot p, int x0, int z0, int x1, int z1, int g, int seed) {
        BlockState[] kinds = {Blocks.CARROTS.getDefaultState().with(CropBlock.AGE, 7), Blocks.POTATOES.getDefaultState().with(CropBlock.AGE, 7),
                Blocks.BEETROOTS.getDefaultState().with(net.minecraft.block.BeetrootsBlock.AGE, 3), Blocks.WHEAT.getDefaultState().with(CropBlock.AGE, 5)};
        for (int x = x0; x <= x1; x++) {
            boolean furrow = Math.floorMod(x - x0, 3) == 2;
            BlockState crop = kinds[mix(x / 3, seed, 4) % kinds.length];
            for (int z = z0; z <= z1; z++) {
                for (int y = g + 1; y <= g + 3; y++) p.set(x, y, z, B.AIR);
                if (furrow) {
                    p.set(x, g, z, Blocks.WATER.getDefaultState());
                    continue;
                }
                p.set(x, g, z, Blocks.FARMLAND.getDefaultState().with(FarmlandBlock.MOISTURE, 7));
                p.set(x, g + 1, z, crop);
            }
        }
    }

    /** A rice-drying rack: bamboo poles and a rail, the sheaves hung over it. */
    static void hazakake(Country.Plot p, int x0, int g, int z, int x1, boolean unused) {
        for (int x = x0; x <= x1; x++) {
            boolean pole = Math.floorMod(x - x0, 4) == 0 || x == x1;
            if (pole) {
                p.set(x, g + 1, z, Blocks.BAMBOO_FENCE.getDefaultState());
                p.set(x, g + 2, z, Blocks.BAMBOO_FENCE.getDefaultState());
            }
            p.set(x, g + 3, z, connect(Blocks.BAMBOO_FENCE.getDefaultState(), Direction.Axis.X));
            if (!pole) {
                p.set(x, g + 2, z, Blocks.STRIPPED_BAMBOO_BLOCK.getDefaultState().with(PillarBlock.AXIS, Direction.Axis.Y));
                if (mix(x, z, 8) % 3 > 0) p.set(x, g + 1, z, Blocks.BAMBOO_BLOCK.getDefaultState().with(PillarBlock.AXIS, Direction.Axis.Y));
            }
        }
    }

    /** A well: a stone ring with water down it, two posts and a little roof with the pulley. */
    static void well(Country.Plot p, int x, int g, int z) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                for (int y = g + 1; y <= g + 5; y++) p.set(x + dx, y, z + dz, B.AIR);
                if (dx == 0 && dz == 0) {
                    for (int y = g - 4; y <= g; y++) p.set(x, y, z, Blocks.WATER.getDefaultState());
                    continue;
                }
                for (int y = g - 4; y <= g; y++) p.set(x + dx, y, z + dz, Blocks.MUD_BRICKS.getDefaultState());
                // The ring's walls joined up all the way round, as they'd join if they'd been built by hand.
                BlockState ring = Blocks.MUD_BRICK_WALL.getDefaultState().with(WallBlock.UP, dx != 0 && dz != 0);
                if (dx != 0) ring = ring.with(WallBlock.NORTH_SHAPE, dz >= 0 ? WallShape.LOW : WallShape.NONE).with(WallBlock.SOUTH_SHAPE, dz <= 0 ? WallShape.LOW : WallShape.NONE);
                if (dz != 0) ring = ring.with(WallBlock.WEST_SHAPE, dx >= 0 ? WallShape.LOW : WallShape.NONE).with(WallBlock.EAST_SHAPE, dx <= 0 ? WallShape.LOW : WallShape.NONE);
                p.set(x + dx, g + 1, z + dz, ring);
            }
        }
        for (int dx : new int[]{-1, 1}) {
            p.set(x + dx, g + 2, z, Blocks.DARK_OAK_FENCE.getDefaultState());
            p.set(x + dx, g + 3, z, Blocks.DARK_OAK_FENCE.getDefaultState());
        }
        for (int dx = -1; dx <= 1; dx++) {
            p.set(x + dx, g + 4, z - 1, Blocks.DEEPSLATE_TILE_STAIRS.getDefaultState().with(StairsBlock.FACING, Direction.SOUTH));
            p.set(x + dx, g + 4, z + 1, Blocks.DEEPSLATE_TILE_STAIRS.getDefaultState().with(StairsBlock.FACING, Direction.NORTH));
            p.set(x + dx, g + 4, z, Blocks.DARK_OAK_PLANKS.getDefaultState());
        }
        p.set(x, g + 3, z, Blocks.CHAIN.getDefaultState());
    }

    /** A bus stop: a shelter with a bench, the stop's sign on its pole, a lamp. */
    static void busStop(Country.Plot p, int x, int g, int z) {
        for (int dx = 0; dx <= 3; dx++) {
            for (int dz = 0; dz <= 1; dz++) {
                for (int y = g + 1; y <= g + 4; y++) p.set(x + dx, y, z + dz, B.AIR);
                p.set(x + dx, g, z + dz, Blocks.SMOOTH_STONE.getDefaultState());
            }
        }
        for (int dx : new int[]{0, 3}) for (int y = g + 1; y <= g + 3; y++) p.set(x + dx, y, z + 1, Blocks.STRIPPED_DARK_OAK_LOG.getDefaultState());
        for (int dx = 1; dx <= 2; dx++) {
            p.set(x + dx, g + 1, z + 1, Blocks.DARK_OAK_STAIRS.getDefaultState().with(StairsBlock.FACING, Direction.SOUTH));
            p.set(x + dx, g + 2, z + 1, Blocks.DARK_OAK_PLANKS.getDefaultState());
            p.set(x + dx, g + 3, z + 1, Blocks.DARK_OAK_PLANKS.getDefaultState());
        }
        for (int dx = -1; dx <= 4; dx++) {
            // A lean-to of blue glazed kawara, down to the lane.
            p.set(x + dx, g + 4, z + 1, HouseBlocks.kawara(Direction.NORTH, 1, 1));
            p.set(x + dx, g + 4, z, HouseBlocks.kawara(Direction.NORTH, 1, 0));
            p.set(x + dx, g + 4, z - 1, HouseBlocks.kawara(Direction.NORTH, 1, 2));
        }
        // The stop's pole, out by the lane.
        p.set(x - 2, g + 1, z - 1, Blocks.IRON_BARS.getDefaultState());
        p.set(x - 2, g + 2, z - 1, Blocks.IRON_BARS.getDefaultState());
        p.set(x - 2, g + 3, z - 1, Blocks.WHITE_CONCRETE.getDefaultState());
        p.sign(x - 2, g + 3, z - 2, Direction.NORTH, Blocks.BIRCH_WALL_SIGN.getDefaultState(), "たのはら", "バス停", "Tanohara stop");
        p.set(x + 1, g + 3, z, Blocks.LANTERN.getDefaultState().with(LanternBlock.HANGING, true));
    }

    /** A stone lantern on a post by the way. */
    static void lanternPost(Country.Plot p, int x, int y, int z) {
        p.set(x, y, z, Blocks.COBBLED_DEEPSLATE_WALL.getDefaultState());
        p.set(x, y + 1, z, Blocks.STONE_BRICK_WALL.getDefaultState());
        p.set(x, y + 2, z, Blocks.LANTERN.getDefaultState());
    }

    /** A tall stone lantern of a temple: footing, shaft, the light, its cap. */
    static void toro(Country.Plot p, int x, int y, int z) {
        p.set(x, y, z, Blocks.POLISHED_DEEPSLATE.getDefaultState());
        p.set(x, y + 1, z, Blocks.POLISHED_DEEPSLATE_WALL.getDefaultState());
        // Hung from the cap, so the light sits on the shaft and the cap on the light with no gap.
        p.set(x, y + 2, z, Blocks.LANTERN.getDefaultState().with(LanternBlock.HANGING, true));
        p.set(x, y + 3, z, Blocks.DEEPSLATE_TILE_SLAB.getDefaultState());
    }

    /** A little stone Jizo by the way, in his red bib, with a pot of flowers left for him. */
    static void jizo(Country.Plot p, int x, int y, int z, Direction facing) {
        p.set(x, y, z, Blocks.POLISHED_DEEPSLATE_WALL.getDefaultState());
        p.set(x, y + 1, z, Blocks.CALCITE.getDefaultState());
        p.set(x + facing.getOffsetX(), y + 1, z + facing.getOffsetZ(), Blocks.RED_WALL_BANNER.getDefaultState().with(WallBannerBlock.FACING, facing));
        p.set(x + facing.rotateYClockwise().getOffsetX(), y, z + facing.rotateYClockwise().getOffsetZ(), Blocks.POTTED_RED_TULIP.getDefaultState());
    }

    /** A roadside shrine: a little wooden house on a stone post, a red bib's worth of colour, an offering. */
    static void hokora(Country.Plot p, int x, int y, int z, Direction facing) {
        p.set(x, y, z, Blocks.POLISHED_DEEPSLATE.getDefaultState());
        p.set(x, y + 1, z, Blocks.DARK_OAK_PLANKS.getDefaultState());
        p.set(x, y + 2, z, Blocks.DEEPSLATE_TILE_STAIRS.getDefaultState().with(StairsBlock.FACING, facing.rotateYClockwise()));
        p.set(x + facing.getOffsetX(), y, z + facing.getOffsetZ(), Blocks.POTTED_RED_TULIP.getDefaultState());
        p.set(x + facing.getOffsetX(), y + 1, z + facing.getOffsetZ(), Blocks.RED_WALL_BANNER.getDefaultState().with(WallBannerBlock.FACING, facing));
    }

    /** A torii: two red posts, the tie beam, and the black lintel over, wider. */
    static void torii(Country.Plot p, int x, int y, int z, boolean alongX, int size) {
        int half = 1 + size, high = 3 + size;
        BlockState red = Blocks.RED_CONCRETE.getDefaultState(), black = Blocks.BLACKSTONE.getDefaultState();
        for (int s : new int[]{-half, half}) for (int h = 0; h < high; h++) p.set(alongX ? x : x + s, y + h, alongX ? z + s : z, red);
        for (int s = -half; s <= half; s++) p.set(alongX ? x : x + s, y + high - 1, alongX ? z + s : z, red);
        for (int s = -half - 1; s <= half + 1; s++) p.set(alongX ? x : x + s, y + high, alongX ? z + s : z, black);
    }

    /** A grave: its stone on a footing, the wooden tablets behind, flowers in front. */
    static void grave(Country.Plot p, int x, int y, int z, Direction facing, int h) {
        BlockState stone = h % 4 == 0 ? Blocks.CALCITE.getDefaultState() : Blocks.POLISHED_BASALT.getDefaultState();
        p.set(x, y, z, Blocks.POLISHED_DEEPSLATE.getDefaultState());
        p.set(x, y + 1, z, stone);
        if (h % 5 != 0) p.set(x, y + 2, z, Blocks.POLISHED_DEEPSLATE_SLAB.getDefaultState());
        if (h % 7 < 3) p.set(x + facing.getOffsetX(), y, z + facing.getOffsetZ(), h % 2 == 0 ? Blocks.POTTED_WHITE_TULIP.getDefaultState() : Blocks.POTTED_RED_TULIP.getDefaultState());
    }

    /** A length of temple wall: plaster on a stone footing, a tiled cap. */
    static void tsuiji(Country.Plot p, int x, int g, int z, boolean alongX) {
        p.set(x, g, z, Blocks.POLISHED_DEEPSLATE.getDefaultState());
        p.set(x, g + 1, z, Blocks.POLISHED_DEEPSLATE.getDefaultState());
        p.set(x, g + 2, z, Blocks.WHITE_CONCRETE.getDefaultState());
        p.set(x, g + 3, z, Blocks.DEEPSLATE_TILES.getDefaultState());
        p.set(x, g + 4, z, Blocks.DEEPSLATE_TILE_SLAB.getDefaultState());
    }

    /** The bell tower: four posts on a stone base, the great bronze bell hung in it, a tiled roof. */
    static void bellTower(Country.Plot p, int x, int g, int z) {
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                p.set(x + dx, g + 1, z + dz, Blocks.POLISHED_DEEPSLATE.getDefaultState());
                for (int y = g + 2; y <= g + 7; y++) p.set(x + dx, y, z + dz, B.AIR);
            }
        }
        for (int dx : new int[]{-2, 2}) for (int dz : new int[]{-2, 2}) for (int y = g + 2; y <= g + 6; y++) p.set(x + dx, y, z + dz, Blocks.DARK_OAK_LOG.getDefaultState());
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) p.set(x + dx, g + 7, z + dz, Blocks.DARK_OAK_PLANKS.getDefaultState());
        p.set(x, g + 6, z, Blocks.CHAIN.getDefaultState());
        p.set(x, g + 5, z, Blocks.WEATHERED_CUT_COPPER.getDefaultState());
        p.set(x, g + 4, z, Blocks.WEATHERED_COPPER.getDefaultState());
        p.set(x, g + 3, z, Blocks.WEATHERED_CUT_COPPER_SLAB.getDefaultState().with(SlabBlock.TYPE, SlabType.TOP));
        hipRoof(p, x - 3, z - 3, x + 3, z + 3, g + 8, Roof.TILE);
    }

    /** The water basin to rinse your hands at: a stone trough of water under a little roof, a ladle. */
    static void basin(Country.Plot p, int x, int g, int z) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                for (int y = g + 1; y <= g + 6; y++) p.set(x + dx, y, z + dz, B.AIR);
            }
        }
        for (int dz = -1; dz <= 1; dz++) {
            p.set(x, g + 1, z + dz, Blocks.POLISHED_DEEPSLATE.getDefaultState());
            p.set(x - 1, g + 1, z + dz, Blocks.POLISHED_DEEPSLATE.getDefaultState());
            p.set(x + 1, g + 1, z + dz, Blocks.POLISHED_DEEPSLATE.getDefaultState());
        }
        p.set(x, g + 1, z, Blocks.WATER.getDefaultState());
        p.set(x, g + 2, z - 1, Blocks.POLISHED_DEEPSLATE_WALL.getDefaultState());
        for (int dz : new int[]{-2, 2}) for (int dx : new int[]{-1, 1}) for (int y = g + 1; y <= g + 3; y++) p.set(x + dx, y, z + dz, Blocks.DARK_OAK_FENCE.getDefaultState());
        gableRoof(p, x - 2, z - 3, x + 2, z + 3, g + 4, false, Roof.TILE, Blocks.DARK_OAK_PLANKS.getDefaultState(), Integer.MIN_VALUE, Integer.MIN_VALUE);
    }

    /** A wooden rack of squid and nets hung to dry, on the sand above the tide. */
    static void rack(Country.Plot p, int x, int z) {
        for (int dx = 0; dx <= 4; dx++) {
            int g = Math.max(SEA + 1, topOf(p, x + dx, z));
            boolean pole = dx == 0 || dx == 4;
            if (pole) for (int yy = g + 1; yy <= g + 2; yy++) p.set(x + dx, yy, z, Blocks.BAMBOO_FENCE.getDefaultState());
            p.set(x + dx, g + 3, z, connect(Blocks.BAMBOO_FENCE.getDefaultState(), Direction.Axis.X));
            if (!pole) p.set(x + dx, g + 2, z, dx % 2 == 0 ? Blocks.COBWEB.getDefaultState() : Blocks.DRIED_KELP_BLOCK.getDefaultState());
        }
    }

    /** A fisherman's odds and ends against a wall: a barrel, a stack of fish boxes, a bucket. */
    static void gear(Country.Plot p, int x, int g, int z, int seed) {
        p.set(x, g + 1, z, Blocks.BARREL.getDefaultState().with(net.minecraft.block.BarrelBlock.FACING, Direction.UP));
        int n = 1 + mix(x, z, seed + 71) % 3;
        for (int y = g + 1; y <= g + n; y++) p.set(x, y, z + 1, Blocks.WHITE_CONCRETE.getDefaultState());
        p.set(x, g + n + 1, z + 1, Blocks.WHITE_CARPET.getDefaultState());
        p.set(x, g + 1, z + 2, mix(x, z, seed + 72) % 2 == 0 ? Blocks.CAULDRON.getDefaultState() : Blocks.COMPOSTER.getDefaultState());
    }

    /** Nets hung over a bamboo pole between two posts, to dry. */
    static void netRack(Country.Plot p, int x, int g, int z, boolean alongX) {
        Direction.Axis axis = alongX ? Direction.Axis.X : Direction.Axis.Z;
        for (int i = 0; i <= 3; i++) {
            int bx = alongX ? x + i : x, bz = alongX ? z : z + i;
            boolean pole = i == 0 || i == 3;
            if (pole) for (int y = g + 1; y <= g + 2; y++) p.set(bx, y, bz, Blocks.BAMBOO_FENCE.getDefaultState());
            else {
                p.set(bx, g + 2, bz, Blocks.COBWEB.getDefaultState());
                if (mix(bx, bz, 73) % 2 == 0) p.set(bx, g + 1, bz, Blocks.COBWEB.getDefaultState());
            }
            p.set(bx, g + 3, bz, connect(Blocks.BAMBOO_FENCE.getDefaultState(), axis));
        }
    }

    private static int topOf(Country.Plot p, int x, int z) {
        for (int y = SEA + 12; y > SEA - 6; y--) {
            BlockState s = p.get(x, y, z);
            if (!s.isAir() && !s.isOf(Blocks.WATER) && !s.isOf(Blocks.GRASS)) return y;
        }
        return SEA;
    }

    /** A small wooden fishing boat drawn up on the sand, bow to the sea. */
    static void boatOnSand(Country.Plot p, int x, int z, Direction bow, int seed) {
        int y = Math.max(SEA, topOf(p, x, z)) + 1;
        hull(p, x, y, z, bow, seed);
    }

    /** A fishing boat afloat, tied up alongside. */
    static void boatAfloat(Country.Plot p, int x, int z, Direction bow, int seed) {
        hull(p, x, SEA, z, bow, seed);
    }

    private static void hull(Country.Plot p, int x, int y, int z, Direction bow, int seed) {
        Direction side = bow.rotateYClockwise();
        BlockState plank = seed % 2 == 0 ? Blocks.DARK_OAK_PLANKS.getDefaultState() : Blocks.BAMBOO_MOSAIC.getDefaultState();
        BlockState stairs = seed % 2 == 0 ? Blocks.DARK_OAK_STAIRS.getDefaultState() : Blocks.BAMBOO_MOSAIC_STAIRS.getDefaultState();
        for (int i = 0; i < 6; i++) {
            int cx = x + bow.getOffsetX() * i, cz = z + bow.getOffsetZ() * i;
            if (i == 5) {
                p.set(cx, y, cz, stairs.with(StairsBlock.FACING, bow.getOpposite()).with(StairsBlock.HALF, net.minecraft.block.enums.BlockHalf.BOTTOM));
                continue;
            }
            for (int s = 0; s <= 1; s++) {
                int bx = cx + side.getOffsetX() * s, bz = cz + side.getOffsetZ() * s;
                p.set(bx, y, bz, Blocks.DARK_OAK_SLAB.getDefaultState());
                Direction out = s == 0 ? side.getOpposite() : side;
                if (i == 0 || i == 4) p.set(bx, y, bz, plank);
                else p.set(bx, y, bz, stairs.with(StairsBlock.FACING, out).with(StairsBlock.HALF, net.minecraft.block.enums.BlockHalf.TOP));
            }
        }
        p.set(x + bow.getOffsetX() * 3, y + 1, z + bow.getOffsetZ() * 3, Blocks.LANTERN.getDefaultState());
    }

    // ------------------------------------------------------------------ trees

    /** A tree grown in a garden, shaped by hand rather than left to grow: pine, persimmon, cherry, cedar or maple. */
    static void tree(Country.Plot p, int x, int y, int z, Tree kind, int seed) {
        if (!p.overlaps(x - 6, z - 6, x + 6, z + 6)) return;
        BlockState log = switch (kind) {
            case PINE, CEDAR -> Blocks.SPRUCE_LOG.getDefaultState();
            case CHERRY -> Blocks.CHERRY_LOG.getDefaultState();
            default -> Blocks.DARK_OAK_LOG.getDefaultState();
        };
        BlockState leaves = (switch (kind) {
            case PINE, CEDAR -> Blocks.SPRUCE_LEAVES;
            case CHERRY -> Blocks.CHERRY_LEAVES;
            case PERSIMMON -> Blocks.JUNGLE_LEAVES;
            case MAPLE -> Blocks.ACACIA_LEAVES;
        }).getDefaultState().with(LeavesBlock.PERSISTENT, true);
        if (kind == Tree.CEDAR) {
            for (int h = 0; h < 18; h++) p.set(x, y + h, z, log);
            for (int h = 5; h < 20; h++) {
                int r = Math.max(0, (20 - h) / 4);
                for (int dx = -r; dx <= r; dx++) {
                    for (int dz = -r; dz <= r; dz++) {
                        if (dx * dx + dz * dz > r * r + 1 || dx == 0 && dz == 0 && h < 18) continue;
                        if (mix(x + dx, z + dz, h) % 5 == 0) continue;
                        if (p.get(x + dx, y + h, z + dz).isAir()) p.set(x + dx, y + h, z + dz, leaves);
                    }
                }
            }
            p.set(x, y + 18, z, leaves);
            p.set(x, y + 19, z, leaves);
            return;
        }
        int trunk = kind == Tree.PINE ? 4 : 3;
        for (int h = 0; h < trunk; h++) {
            int lean = kind == Tree.PINE && h >= 2 ? 1 : 0;
            p.set(x + lean, y + h, z, log);
        }
        int cx = x + (kind == Tree.PINE ? 1 : 0), cy = y + trunk;
        // Pine: flat clouds of needles on its branches; the rest: a rounded crown.
        int[][] pads = kind == Tree.PINE ? new int[][]{{0, 0, 0, 2}, {-2, -1, 1, 1}, {2, -2, -1, 1}, {0, 1, 0, 1}} : new int[][]{{0, 0, 0, 2}, {0, 1, 0, 2}, {0, 2, 0, 1}};
        for (int[] pad : pads) {
            int r = pad[3];
            for (int dx = -r - 1; dx <= r + 1; dx++) {
                for (int dz = -r - 1; dz <= r + 1; dz++) {
                    if (dx * dx + dz * dz > (r + 0.6) * (r + 0.6)) continue;
                    int bx = cx + pad[0] + dx, by = cy + pad[1], bz = z + pad[2] + dz;
                    if (p.get(bx, by, bz).isAir()) p.set(bx, by, bz, leaves);
                    if (kind != Tree.PINE && dx * dx + dz * dz <= r * r - 1 && p.get(bx, by + 1, bz).isAir() && pad[1] < 2) p.set(bx, by + 1, bz, leaves);
                }
            }
        }
        if (kind == Tree.PERSIMMON) {
            // The fruit, left on the branches into winter.
            for (int i = 0; i < 5; i++) {
                int fx = cx - 2 + mix(seed, i, 1) % 5, fz = z - 2 + mix(seed, i, 2) % 5;
                if (p.get(fx, cy - 1, fz).isAir()) p.set(fx, cy - 1, fz, Blocks.HONEYCOMB_BLOCK.getDefaultState());
            }
        }
        p.set(cx, cy, z, log);
    }
}
