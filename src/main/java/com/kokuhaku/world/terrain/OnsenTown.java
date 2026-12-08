package com.kokuhaku.world.terrain;

import com.kokuhaku.block.PlaceBlocks;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.HorizontalConnectingBlock;
import net.minecraft.block.PillarBlock;
import net.minecraft.block.SlabBlock;
import net.minecraft.block.StairsBlock;
import net.minecraft.block.enums.BlockHalf;
import net.minecraft.block.enums.SlabType;
import net.minecraft.util.math.Direction;

import static com.kokuhaku.world.terrain.Places.AIR;
import static com.kokuhaku.world.terrain.Places.clear;
import static com.kokuhaku.world.terrain.Places.fill;
import static com.kokuhaku.world.terrain.Places.light;

/**
 * Yunotani (湯ノ谷) Onsen, a hot-spring town squeezed into the head of a valley in the hills north-west of Tanohara,
 * the way Ginzan is: a little river down the middle of the town in a stone channel, a street of stone paving either
 * side of it, and the inns facing each other across it, three storeys of dark timber and white plaster with paper
 * screens lit from inside, wooden balconies, lanterns under the eaves, and noren over the doors. Old gas lamps along
 * the water. Steam comes up through the grates in the paving all day. The town steps down the valley in three
 * terraces, the river spilling over a weir at each, and at the top the valley ends in a waterfall.
 *
 * In it: the public bath with its tall chimney and men's and women's noren, a foot bath under a little roof by the
 * water, a souvenir shop, and in the middle of the town a red arched bridge over the river.
 */
final class OnsenTown extends Hamlets.Hamlet {
    /** Across the valley: the inns, the streets, the curbs and the river between them. */
    static final int WEST_BACK = -996, WEST_FRONT = -987, WEST_ST = -985, CURB_W = -982, WATER_W = -981, WATER_E = -979, CURB_E = -978,
            EAST_ST = -975, EAST_FRONT = -974, EAST_BACK = -965;
    /** Down the valley: each terrace's north and south rows. */
    static final int[][] TERRACES = {{-261, -239}, {-238, -219}, {-218, -199}};
    /** The levels of the terraces, top to bottom. */
    final int[] level = new int[3];

    OnsenTown(Country c) {
        super("Yunotani", c, -999, -265, -958, -198);
        // The valley floor, terraced: each a few blocks below the one upstream of it.
        int lowest = Math.max(ChinetsuTerrain.SEA + 4, level(-996, -218, -962, -199, 0));
        level[2] = lowest;
        level[1] = lowest + 3;
        level[0] = lowest + 6;
        for (int i = 0; i < 3; i++) c.pad(-998, TERRACES[i][0], -960, TERRACES[i][1], level[i], i == 2 ? 6 : 5);
    }

    int terrace(int z) {
        return z <= TERRACES[0][1] ? 0 : z <= TERRACES[1][1] ? 1 : 2;
    }

    int g(int z) {
        return level[terrace(z)];
    }

    @Override
    void build(Country.Plot p) {
        for (int z = -261; z <= -199; z++) {
            int g = g(z);
            for (int x = -998; x <= -960; x++) {
                if (!p.in(x, z)) continue;
                clear(p, x, g + 1, z, x, g + 16, z);
                // Paving, with a few cracked and a few darker stones.
                int h = Hamlets.mix(x, z, 51) % 13;
                BlockState pave = h == 0 ? Blocks.CRACKED_STONE_BRICKS.getDefaultState() : h < 3 ? Blocks.POLISHED_DEEPSLATE.getDefaultState() : Blocks.STONE_BRICKS.getDefaultState();
                p.set(x, g, z, x < WEST_FRONT - 1 || x > EAST_FRONT + 1 ? Blocks.PACKED_MUD.getDefaultState() : pave);
                p.set(x, g - 1, z, Blocks.STONE_BRICKS.getDefaultState());
            }
        }
        river(p);
        steps(p);
        // The inns, three storeys high, facing each other across the river.
        inn(p, g(-257), WEST_BACK, -257, WEST_FRONT, -248, Direction.EAST, 3, 1, "月乃屋", "つきのや", "Tsukinoya", Blocks.BLUE_WALL_BANNER);
        inn(p, g(-245), WEST_BACK + 1, -245, WEST_FRONT, -240, Direction.EAST, 2, 2, "柚子屋", "ゆずや", "Yuzuya", Blocks.WHITE_WALL_BANNER);
        inn(p, g(-258), EAST_FRONT, -258, EAST_BACK, -249, Direction.WEST, 3, 3, "松乃屋", "まつのや", "Matsunoya", Blocks.BROWN_WALL_BANNER);
        inn(p, g(-246), EAST_FRONT, -246, EAST_BACK - 1, -240, Direction.WEST, 2, 4, "清流荘", "せいりゅうそう", "Seiryu-so", Blocks.BLUE_WALL_BANNER);
        inn(p, g(-236), WEST_BACK, -236, WEST_FRONT, -229, Direction.EAST, 3, 5, "川音", "かわおと", "Kawaoto", Blocks.GREEN_WALL_BANNER);
        inn(p, g(-237), EAST_FRONT, -237, EAST_BACK, -228, Direction.WEST, 3, 6, "桔梗屋", "ききょうや", "Kikyoya", Blocks.PURPLE_WALL_BANNER);
        inn(p, g(-224), EAST_FRONT, -224, EAST_BACK - 2, -220, Direction.WEST, 2, 7, "花屋", "はなや", "Hanaya", Blocks.RED_WALL_BANNER);
        inn(p, g(-217), WEST_BACK, -217, WEST_FRONT, -210, Direction.EAST, 3, 8, "雪見荘", "ゆきみそう", "Yukimi-so", Blocks.BLUE_WALL_BANNER);
        footBath(p, -995, -226, -988, -220);
        sento(p, EAST_FRONT, -217, -963, -208);
        omiyage(p, WEST_BACK + 1, -207, WEST_FRONT, -201);
        // Under the steam, on the south lane out: a stone lantern and the town's board.
        Hamlets.toro(p, -962, g(-203) + 1, -202);
        Hamlets.toro(p, -962, g(-203) + 1, -205);
        p.sign(-972, g(-201) + 2, -200, Direction.SOUTH, Blocks.DARK_OAK_WALL_SIGN.getDefaultState(), "湯ノ谷温泉", "ゆのたにおんせん", "Yunotani Onsen");
        p.set(-972, g(-201) + 1, -201, Blocks.DARK_OAK_LOG.getDefaultState());
        p.set(-972, g(-201) + 2, -201, Blocks.DARK_OAK_LOG.getDefaultState());
        p.set(-972, g(-201) + 3, -201, Blocks.DEEPSLATE_TILE_SLAB.getDefaultState());
        // Steam up through grates along the streets.
        for (int z = -259; z <= -200; z += 5) {
            int g = g(z);
            if (isStep(z) || isStep(z + 1)) continue;
            int k = Hamlets.mix(z, 7, 3) % 3;
            if (k != 1) Places.vent(p, WEST_ST + (z % 2 == 0 ? 0 : 2), g, z);
            if (k != 2) Places.vent(p, EAST_ST + (z % 2 == 0 ? 2 : 0), g, z + 2);
        }
        // The hills come close behind the inns: maples and cedars on the slopes.
        int[][] trees = {{-998, -244}, {-998, -226}, {-997, -204}, {-961, -253}, {-962, -236}, {-960, -222}, {-997, -260}, {-963, -260}};
        for (int i = 0; i < trees.length; i++) {
            int tx = trees[i][0], tz = trees[i][1];
            Hamlets.tree(p, tx, g(tz) + 1, tz, i % 3 == 0 ? Hamlets.Tree.CEDAR : Hamlets.Tree.MAPLE, 60 + i);
        }
    }

    // ------------------------------------------------------------------ the river

    private boolean isStep(int z) {
        return z == TERRACES[1][0] || z == TERRACES[1][0] + 1 || z == TERRACES[2][0] || z == TERRACES[2][0] + 1;
    }

    /** The river: a stone channel two deep, curbs each side with the gas lamps on them, the weirs, and the falls at the top. */
    private void river(Country.Plot p) {
        BlockState water = Blocks.WATER.getDefaultState(), stone = Blocks.STONE_BRICKS.getDefaultState(), coping = Blocks.POLISHED_DEEPSLATE.getDefaultState();
        for (int z = -261; z <= -199; z++) {
            int g = g(z);
            for (int x = CURB_W; x <= CURB_E; x++) {
                boolean curb = x == CURB_W || x == CURB_E;
                for (int y = g - 4; y <= g; y++) p.set(x, y, z, stone);
                if (curb) {
                    p.set(x, g, z, coping);
                    continue;
                }
                p.set(x, g - 3, z, Blocks.GRAVEL.getDefaultState());
                p.set(x, g - 2, z, water);
                p.set(x, g - 1, z, water);
                p.set(x, g, z, AIR);
            }
            // The weir at the top of each terrace below the first: the water comes over it in a sheet.
            if (z == TERRACES[1][0] || z == TERRACES[2][0]) {
                int above = level[terrace(z) - 1];
                for (int x = WATER_W; x <= WATER_E; x++) for (int y = g - 1; y <= above - 1; y++) p.set(x, y, z, water);
                for (int y = g; y <= above; y++) {
                    p.set(CURB_W, y, z, stone);
                    p.set(CURB_E, y, z, stone);
                }
            }
            // Gas lamps along the curbs, every so often, staggered.
            if (Math.floorMod(z, 8) == 3 && !isStep(z)) Places.gasLamp(p, CURB_W, g + 1, z);
            if (Math.floorMod(z, 8) == 7 && !isStep(z)) Places.gasLamp(p, CURB_E, g + 1, z);
            // Steam off the water, here and there.
            if (Math.floorMod(z, 6) == 1 && !isStep(z)) Places.vent(p, Math.floorMod(z, 12) == 1 ? CURB_W : CURB_E, g, z);
        }
        // The head of the valley: the river falls into a pool out of the rock.
        int g = level[0];
        for (int x = -985; x <= -975; x++) {
            for (int z = -265; z <= -262; z++) {
                for (int y = g - 3; y <= g + 14; y++) p.set(x, y, z, ChinetsuTerrain.crag(x, y, z));
            }
        }
        for (int x = WATER_W; x <= WATER_E; x++) {
            for (int y = g - 1; y <= g + 12; y++) p.set(x, y, -262, water);
            p.set(x, g + 13, -262, Blocks.MOSS_BLOCK.getDefaultState());
        }
        for (int x = CURB_W - 1; x <= CURB_E + 1; x += CURB_E - CURB_W + 2) {
            for (int y = g + 1; y <= g + 10; y++) if (y % 3 != 0) p.set(x, y, -262, Blocks.MOSS_BLOCK.getDefaultState());
        }
        Places.vent(p, CURB_W, g, -260);
        Places.vent(p, CURB_E, g, -259);
        Hamlets.hokora(p, -985, g + 1, -261, Direction.SOUTH);

        // Bridges: flat stone ones near the top and bottom, and the red arched one in the middle of town.
        flatBridge(p, -251);
        flatBridge(p, -244);
        flatBridge(p, -213);
        flatBridge(p, -203);
        redBridge(p, -229);
    }

    private void flatBridge(Country.Plot p, int z) {
        int g = g(z);
        for (int dz = 0; dz <= 1; dz++) {
            for (int x = CURB_W; x <= CURB_E; x++) {
                p.set(x, g, z + dz, Blocks.POLISHED_DEEPSLATE_SLAB.getDefaultState().with(SlabBlock.TYPE, SlabType.TOP));
                for (int y = g + 1; y <= g + 4; y++) p.set(x, y, z + dz, AIR);
            }
        }
    }

    /** A red arched bridge over the river, its deck rising a block in the middle, a rail each side with knobs on the posts. */
    private void redBridge(Country.Plot p, int z) {
        int g = g(z);
        BlockState deck = Blocks.MANGROVE_PLANKS.getDefaultState(), rail = Blocks.MANGROVE_FENCE.getDefaultState();
        for (int dz = -1; dz <= 1; dz++) {
            int zz = z + dz;
            for (int x = CURB_W - 1; x <= CURB_E + 1; x++) {
                for (int y = g + 1; y <= g + 5; y++) p.set(x, y, zz, AIR);
                int off = Math.abs(x - (WATER_W + 1));
                BlockState s;
                int y;
                if (off >= 3) {
                    s = Blocks.MANGROVE_STAIRS.getDefaultState().with(StairsBlock.FACING, x < WATER_W ? Direction.EAST : Direction.WEST);
                    y = g + 1;
                } else if (off == 2) {
                    s = deck;
                    y = g + 1;
                } else {
                    s = Blocks.MANGROVE_SLAB.getDefaultState().with(SlabBlock.TYPE, SlabType.BOTTOM);
                    y = g + 2;
                    p.set(x, g + 1, zz, deck);
                }
                if (dz == 0 || off >= 3) p.set(x, y, zz, s);
                else {
                    // The rails: red, on red posts, the ends capped.
                    p.set(x, y, zz, s);
                    p.set(x, y + 1, zz, off == 2 ? Blocks.RED_CONCRETE.getDefaultState() : rail.with(HorizontalConnectingBlock.EAST, true).with(HorizontalConnectingBlock.WEST, true));
                    if (off == 2) p.set(x, y + 2, zz, Blocks.MANGROVE_PRESSURE_PLATE.getDefaultState());
                }
            }
            // Under the arch: red beams on the curbs.
            p.set(CURB_W, g, zz, Blocks.RED_CONCRETE.getDefaultState());
            p.set(CURB_E, g, zz, Blocks.RED_CONCRETE.getDefaultState());
        }
    }

    /** Steps in the streets where a terrace drops to the next. */
    private void steps(Country.Plot p) {
        for (int t = 1; t <= 2; t++) {
            int z = TERRACES[t][0], up = level[t - 1], here = level[t];
            int[][] streets = {{WEST_FRONT - 1, CURB_W - 1}, {CURB_E + 1, EAST_FRONT + 1}};
            for (int[] st : streets) {
                for (int x = st[0]; x <= st[1]; x++) {
                    // Down the steps southward: each row a block lower.
                    for (int i = 0; i < up - here; i++) {
                        int zz = z + i, y = up - 1 - i;
                        if (y <= here) {
                            p.set(x, here, zz, Blocks.STONE_BRICKS.getDefaultState());
                            continue;
                        }
                        fill(p, x, here, zz, x, y - 1, zz, Blocks.STONE_BRICKS.getDefaultState());
                        p.set(x, y, zz, Blocks.STONE_BRICK_STAIRS.getDefaultState().with(StairsBlock.FACING, Direction.NORTH));
                    }
                }
            }
            // The rest of the drop is a stone wall, with moss in its joints.
            for (int x = -998; x <= -960; x++) {
                if (x >= WEST_FRONT - 1 && x <= EAST_FRONT + 1) continue;
                for (int y = here + 1; y <= up; y++) p.set(x, y, z, Hamlets.mix(x, y, 9) % 5 == 0 ? Blocks.MOSS_BLOCK.getDefaultState() : ChinetsuTerrain.wallStone(x, y, z, y - here));
            }
        }
    }

    // ------------------------------------------------------------------ the inns

    /**
     * A ryokan: dark posts with white plaster between them, a wide sliding door at the front with the noren over it and
     * a lattice of slats either side, a little tiled roof over the ground floor, a balcony with a rail on each floor
     * above, paper screens lit from inside, red and white lanterns, its name on a board, and a tiled gable roof along
     * the street. Tatami inside, and the futons out.
     */
    static void inn(Country.Plot p, int g, int xa, int za, int xb, int zb, Direction front, int storeys, int seed, String kanji, String kana, String latin, net.minecraft.block.Block noren) {
        int x0 = Math.min(xa, xb), x1 = Math.max(xa, xb), z0 = Math.min(za, zb), z1 = Math.max(za, zb);
        if (!p.overlaps(x0 - 4, z0 - 4, x1 + 4, z1 + 4)) return;
        int f = g + 1, top = f + 4 * storeys;
        Frame fr = new Frame(x0, z0, x1, z1, front);
        BlockState post = Blocks.DARK_OAK_LOG.getDefaultState(), board = Blocks.DARK_OAK_PLANKS.getDefaultState(), plaster = Blocks.WHITE_CONCRETE.getDefaultState();
        BlockState lattice = Blocks.SPRUCE_FENCE.getDefaultState();
        clear(p, x0 - 2, f, z0 - 2, x1 + 2, top + 10, z1 + 2);
        for (int u = 0; u < fr.len; u++) {
            for (int v = 0; v < fr.depth; v++) {
                int[] xz = fr.at(u, v);
                int x = xz[0], z = xz[1];
                boolean edgeU = u == 0 || u == fr.len - 1, edgeV = v == 0 || v == fr.depth - 1;
                p.set(x, g, z, Blocks.COBBLED_DEEPSLATE.getDefaultState());
                for (int s = 0; s < storeys; s++) {
                    int floor = f + 4 * s;
                    if (!edgeU && !edgeV) {
                        // Inside: the entry's beaten earth on the ground floor by the door, tatami everywhere else.
                        boolean entry = s == 0 && v <= 2 && Math.abs(u - fr.len / 2) <= 1;
                        p.set(x, floor, z, entry ? Blocks.PACKED_MUD.getDefaultState() : Blocks.HAY_BLOCK.getDefaultState().with(PillarBlock.AXIS, (u / 2 + v) % 2 == 0 ? Direction.Axis.X : Direction.Axis.Z));
                        continue;
                    }
                    p.set(x, floor, z, Blocks.STONE_BRICKS.getDefaultState());
                    boolean corner = edgeU && edgeV, postHere = corner || (edgeV ? u : v) % 3 == 0;
                    Direction.Axis runs = edgeV ? fr.alongAxis() : fr.acrossAxis();
                    for (int y = floor + 1; y <= floor + 3; y++) {
                        int up = y - floor;
                        BlockState b;
                        if (postHere) b = post;
                        else if (v == 0 && s == 0) {
                            // The shop front: slats below, a band of paper above.
                            b = up == 3 ? connect(Blocks.WHITE_STAINED_GLASS_PANE.getDefaultState(), runs) : up == 1 ? board : lattice;
                        } else if (v == 0 || up == 2 && Hamlets.mix(x, z, seed + s) % 3 == 0) {
                            b = up == 3 && v != 0 ? plaster : connect(Blocks.WHITE_STAINED_GLASS_PANE.getDefaultState(), runs);
                        } else b = up == 1 && s == 0 ? board : plaster;
                        p.set(x, y, z, b);
                    }
                    p.set(x, floor + 4, z, board);
                }
                p.set(x, top, z, board);
            }
        }
        for (int s = 0; s < storeys; s++) {
            int floor = f + 4 * s;
            for (int u = 2; u < fr.len - 1; u += 4) {
                for (int v = 2; v < fr.depth - 1; v += 4) {
                    int[] xz = fr.at(u, v);
                    light(p, xz[0], floor + 2, xz[1], 13);
                }
            }
            int[] fut = fr.at(fr.len - 2, fr.depth - 2);
            if (s > 0) p.set(fut[0], floor + 1, fut[1], com.kokuhaku.block.ModBlocks.FUTON.getDefaultState());
        }
        // The door: the middle of the front, two wide, the noren over it.
        int mid = fr.len / 2;
        for (int u = mid - 1; u <= mid; u++) {
            int[] xz = fr.at(u, 0);
            Hamlets.door(p, xz[0], f + 1, xz[1], front, Blocks.SPRUCE_DOOR, u == mid);
            p.set(xz[0], f + 3, xz[1], board);
            int[] out = fr.at(u, -1);
            p.set(out[0], f + 2, out[1], noren.getDefaultState().with(net.minecraft.block.WallBannerBlock.FACING, front));
            p.set(out[0], g, out[1], Blocks.DEEPSLATE_TILE_SLAB.getDefaultState());
        }
        // Over the ground floor, a little tiled roof; above, a balcony on each floor with its rail.
        for (int u = -1; u <= fr.len; u++) {
            int[] out = fr.at(u, -1);
            p.set(out[0], f + 3, out[1], Blocks.DEEPSLATE_TILE_STAIRS.getDefaultState().with(StairsBlock.FACING, front.getOpposite()));
            for (int s = 1; s < storeys; s++) {
                int floor = f + 4 * s;
                if (u < 0 || u >= fr.len) continue;
                p.set(out[0], floor, out[1], Blocks.DARK_OAK_SLAB.getDefaultState().with(SlabBlock.TYPE, SlabType.TOP));
                p.set(out[0], floor + 1, out[1], connect(Blocks.DARK_OAK_FENCE.getDefaultState(), fr.alongAxis()));
                if (u % 4 == 1) p.set(out[0], floor - 1, out[1], Places.hanging());
            }
        }
        // Lanterns at the corners of the front, red and white by turns; the name board between the floors.
        int[] l = fr.at(0, -1), r = fr.at(fr.len - 1, -1);
        Hamlets.chochin(p, l[0], f + 2, l[1], seed % 2 == 0);
        Hamlets.chochin(p, r[0], f + 2, r[1], seed % 2 == 1);
        int[] board0 = fr.at(mid, -1);
        if (storeys >= 2) p.sign(board0[0], f + 6, board0[1], front, Blocks.DARK_OAK_WALL_SIGN.getDefaultState(), kanji, kana, latin, "旅館");
        // The roof: tiles, the ridge along the street.
        boolean alongX = fr.alongAxis() == Direction.Axis.X;
        Hamlets.gableRoof(p, x0 - 1, z0 - 1, x1 + 1, z1 + 1, top, alongX, Hamlets.Roof.TILE, plaster, alongX ? x0 : z0, alongX ? x1 : z1);
    }

    // ------------------------------------------------------------------ the bath, the foot bath and the shop

    /**
     * The foot bath by the river: a stone basin of hot water sunk in the paving, a board round its rim to sit on with
     * your feet in, under a little tiled roof on four posts, steaming.
     */
    private void footBath(Country.Plot p, int x0, int z0, int x1, int z1) {
        if (!p.overlaps(x0 - 3, z0 - 3, x1 + 3, z1 + 3)) return;
        int g = g(z0);
        clear(p, x0, g + 1, z0, x1, g + 9, z1);
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                boolean post = (x == x0 || x == x1) && (z == z0 || z == z1);
                boolean basin = x > x0 + 1 && x < x1 - 1 && z > z0 + 1 && z < z1 - 1;
                boolean rim = !basin && x > x0 && x < x1 && z > z0 && z < z1;
                p.set(x, g, z, Blocks.POLISHED_DEEPSLATE.getDefaultState());
                if (post) for (int y = g + 1; y <= g + 4; y++) p.set(x, y, z, Blocks.DARK_OAK_LOG.getDefaultState());
                if (basin) {
                    p.set(x, g - 1, z, Blocks.POLISHED_DEEPSLATE.getDefaultState());
                    p.set(x, g, z, Blocks.WATER.getDefaultState());
                }
                if (rim) p.set(x, g + 1, z, Blocks.SPRUCE_SLAB.getDefaultState());
            }
        }
        // In through the rim on the street side.
        p.set(x1 - 1, g + 1, (z0 + z1) / 2, AIR);
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) p.set(x, g + 5, z, Blocks.DARK_OAK_PLANKS.getDefaultState());
        }
        Hamlets.gableRoof(p, x0 - 1, z0 - 1, x1 + 1, z1 + 1, g + 6, true, Hamlets.Roof.TILE, Blocks.DARK_OAK_PLANKS.getDefaultState(), Integer.MIN_VALUE, Integer.MIN_VALUE);
        p.set((x0 + x1) / 2, g + 4, (z0 + z1) / 2, Places.hanging());
        p.sign(x1 + 1, g + 3, z0, Direction.EAST, Blocks.DARK_OAK_WALL_SIGN.getDefaultState(), "足湯", "あしゆ", "Foot bath", "どうぞ");
        p.set(x1, g + 3, z0, Blocks.DARK_OAK_PLANKS.getDefaultState());
        Places.vent(p, x0, g, (z0 + z1) / 2);
        Places.vent(p, x1 - 1, g, z0 + 1);
    }

    /**
     * The public bath: a long low building under a big tiled roof, the men's door under a blue noren and the women's
     * under a red one, its name in a board over them, and round the back the tall chimney that the whole town can see.
     * Inside, the changing floor, then the tiled bath hall split down the middle, a pool each side, and on the far
     * wall the picture of the mountain every sento has.
     */
    private void sento(Country.Plot p, int x0, int z0, int x1, int z1) {
        if (!p.overlaps(x0 - 4, z0 - 4, x1 + 4, z1 + 4)) return;
        int g = g(z0), f = g + 1, top = f + 5;
        clear(p, x0 - 2, f, z0 - 2, x1 + 2, top + 12, z1 + 2);
        int split = (z0 + z1) / 2;
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                boolean edge = x == x0 || x == x1 || z == z0 || z == z1;
                p.set(x, g, z, Blocks.COBBLED_DEEPSLATE.getDefaultState());
                // Boards where you change, white tiles in the bath hall.
                p.set(x, f, z, x < x0 + 5 ? Blocks.SPRUCE_PLANKS.getDefaultState() : (x + z) % 2 == 0 ? Blocks.WHITE_TERRACOTTA.getDefaultState() : Blocks.LIGHT_BLUE_TERRACOTTA.getDefaultState());
                if (!edge) {
                    if (z == split) for (int y = f + 1; y <= f + 3; y++) p.set(x, y, z, Blocks.WHITE_CONCRETE.getDefaultState());
                    continue;
                }
                boolean post = (x == x0 || x == x1) && (z == z0 || z == z1) || (x == x0 || x == x1 ? z - z0 : x - x0) % 3 == 0;
                for (int y = f + 1; y <= f + 4; y++) {
                    int up = y - f;
                    BlockState b = post ? Blocks.DARK_OAK_LOG.getDefaultState() : up == 1 ? Blocks.DARK_OAK_PLANKS.getDefaultState()
                            : up == 3 && x != x0 && Hamlets.mix(x, z, 77) % 2 == 0 ? connect(Blocks.WHITE_STAINED_GLASS_PANE.getDefaultState(), x == x0 || x == x1 ? Direction.Axis.Z : Direction.Axis.X)
                            : Blocks.WHITE_CONCRETE.getDefaultState();
                    p.set(x, y, z, b);
                }
                p.set(x, top, z, Blocks.DARK_OAK_PLANKS.getDefaultState());
            }
        }
        // The pools, sunk in the tiles, steaming; and the mountain on the back wall.
        for (int x = x1 - 5; x <= x1 - 2; x++) {
            for (int z = z0 + 1; z <= z1 - 1; z++) {
                if (z == split || z == split - 1 || z == split + 1) continue;
                p.set(x, f, z, Blocks.WATER.getDefaultState());
                p.set(x, g, z, Blocks.LIGHT_BLUE_TERRACOTTA.getDefaultState());
            }
        }
        for (int z = z0 + 1; z <= z1 - 1; z++) {
            if (z == split) continue;
            for (int y = f + 1; y <= f + 4; y++) {
                int fromTop = f + 4 - y, mid = z < split ? (z0 + split) / 2 : (split + z1) / 2, off = Math.abs(z - mid);
                BlockState paint = off <= fromTop - 1 ? (fromTop - off >= 3 ? Blocks.WHITE_CONCRETE.getDefaultState() : Blocks.BLUE_CONCRETE.getDefaultState())
                        : Blocks.LIGHT_BLUE_CONCRETE.getDefaultState();
                p.set(x1 - 1, y, z, paint);
            }
        }
        for (int z : new int[]{z0 + 2, z1 - 2}) {
            light(p, x0 + 3, f + 3, z, 14);
            light(p, x1 - 4, f + 3, z, 14);
            Places.vent(p, x1 - 6, f, z);
        }
        // Doors in from the street: men's to the north, women's to the south, the noren over them.
        int men = (z0 + split) / 2, women = (split + z1) / 2;
        for (int[] d : new int[][]{{men, 0}, {women, 1}}) {
            Hamlets.door(p, x0, f + 1, d[0], Direction.WEST, Blocks.SPRUCE_DOOR, false);
            p.set(x0 - 1, f + 2, d[0], (d[1] == 0 ? Blocks.BLUE_WALL_BANNER : Blocks.RED_WALL_BANNER).getDefaultState().with(net.minecraft.block.WallBannerBlock.FACING, Direction.WEST));
            p.set(x0 - 1, g, d[0], Blocks.DEEPSLATE_TILE_SLAB.getDefaultState());
            p.sign(x0 - 1, f + 3, d[0] + (d[1] == 0 ? -1 : 1), Direction.WEST, Blocks.BIRCH_WALL_SIGN.getDefaultState(), d[1] == 0 ? "男" : "女", d[1] == 0 ? "おとこ" : "おんな", d[1] == 0 ? "Men" : "Women");
        }
        p.sign(x0 - 1, f + 4, split, Direction.WEST, Blocks.DARK_OAK_WALL_SIGN.getDefaultState(), "ゆ", "共同浴場", "Public bath", "ゆのたに");
        Hamlets.chochin(p, x0 - 1, f + 3, z0, true);
        Hamlets.chochin(p, x0 - 1, f + 3, z1, true);
        // A deep tiled roof, hipped all round.
        Hamlets.hipRoof(p, x0 - 2, z0 - 2, x1 + 2, z1 + 2, top, Hamlets.Roof.TILE);
        // The chimney, red brick, tall over the roofs, smoking.
        int cx = x1 + 2, cz = split;
        for (int y = g; y <= top + 11; y++) p.set(cx, y, cz, y >= top + 9 ? Blocks.BLACKSTONE.getDefaultState() : Blocks.BRICKS.getDefaultState());
        p.set(cx, top + 12, cz, PlaceBlocks.STEAM_VENT.getDefaultState());
        p.set(cx + 1, g + 1, cz, Blocks.COAL_BLOCK.getDefaultState());
        p.set(cx + 1, g + 1, cz + 1, Blocks.OAK_LOG.getDefaultState().with(PillarBlock.AXIS, Direction.Axis.X));
    }

    /**
     * The souvenir shop: a two-storey inn's frame with the ground floor open to the street, a counter across it piled
     * with boxes of onsen manju, candles, little pots and bottles, red noren and a board.
     */
    private void omiyage(Country.Plot p, int x0, int z0, int x1, int z1) {
        if (!p.overlaps(x0 - 4, z0 - 4, x1 + 4, z1 + 4)) return;
        int g = g(z0), f = g + 1;
        inn(p, g, x0, z0, x1, z1, Direction.EAST, 2, 9, "湯の花堂", "ゆのはなどう", "Yunohana-do", Blocks.RED_WALL_BANNER);
        // The front opened right up, the counter a step in.
        for (int z = z0 + 1; z <= z1 - 1; z++) {
            for (int y = f + 1; y <= f + 2; y++) p.set(x1, y, z, AIR);
            p.set(x1 - 1, f + 1, z, Blocks.SPRUCE_SLAB.getDefaultState().with(SlabBlock.TYPE, SlabType.TOP));
            int h = Hamlets.mix(z, 3, 99) % 6;
            BlockState goods = switch (h) {
                case 0 -> Blocks.CAKE.getDefaultState();
                case 1 -> Blocks.CANDLE.getDefaultState().with(net.minecraft.block.CandleBlock.CANDLES, 3).with(net.minecraft.block.CandleBlock.LIT, true);
                case 2 -> Blocks.FLOWER_POT.getDefaultState();
                case 3 -> Blocks.DECORATED_POT.getDefaultState();
                case 4 -> Blocks.RED_CANDLE.getDefaultState().with(net.minecraft.block.CandleBlock.CANDLES, 2).with(net.minecraft.block.CandleBlock.LIT, true);
                default -> Blocks.POTTED_RED_TULIP.getDefaultState();
            };
            p.set(x1 - 1, f + 2, z, goods);
            p.set(x1 - 3, f + 1, z, Blocks.SPRUCE_STAIRS.getDefaultState().with(StairsBlock.FACING, Direction.WEST).with(StairsBlock.HALF, BlockHalf.TOP));
        }
        p.sign(x1 + 1, f + 3, z0, Direction.EAST, Blocks.BIRCH_WALL_SIGN.getDefaultState(), "おみやげ", "温泉まんじゅう", "Souvenirs", "名物");
        light(p, x1 - 2, f + 3, (z0 + z1) / 2, 15);
    }

    static BlockState connect(BlockState s, Direction.Axis axis) {
        if (axis == Direction.Axis.X) return s.with(HorizontalConnectingBlock.EAST, true).with(HorizontalConnectingBlock.WEST, true);
        return s.with(HorizontalConnectingBlock.NORTH, true).with(HorizontalConnectingBlock.SOUTH, true);
    }

    /** A building's box seen from its front: u along the front from its left as you face it, v back from the front wall. */
    record Frame(int x0, int z0, int x1, int z1, Direction front, int len, int depth) {
        Frame(int x0, int z0, int x1, int z1, Direction front) {
            this(x0, z0, x1, z1, front, front.getAxis() == Direction.Axis.X ? z1 - z0 + 1 : x1 - x0 + 1, front.getAxis() == Direction.Axis.X ? x1 - x0 + 1 : z1 - z0 + 1);
        }

        int[] at(int u, int v) {
            return switch (front) {
                case EAST -> new int[]{x1 - v, z1 - u};
                case WEST -> new int[]{x0 + v, z0 + u};
                case SOUTH -> new int[]{x0 + u, z1 - v};
                default -> new int[]{x1 - u, z0 + v};
            };
        }

        Direction.Axis alongAxis() {
            return front.getAxis() == Direction.Axis.X ? Direction.Axis.Z : Direction.Axis.X;
        }

        Direction.Axis acrossAxis() {
            return front.getAxis();
        }
    }
}
