package com.kokuhaku.world.terrain;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.StairsBlock;
import net.minecraft.block.WallBannerBlock;
import net.minecraft.util.math.Direction;

import static com.kokuhaku.world.terrain.Places.clear;
import static com.kokuhaku.world.terrain.Places.p;

/**
 * The Inari shrine on the wooded hill above the coast path east of Hamaura: a path that leaves the shore under a big
 * torii and climbs through the cedars under a tunnel of red ones, gate after gate, each given by somebody, close enough
 * that their posts nearly touch. Partway up it splits into two tunnels side by side for a while, as at Fushimi. At the
 * top, the inner shrine in a clearing: a little vermilion hall, the foxes that are the god's messengers either side of
 * the way to it, stone lanterns, and the small torii people leave piled up by it. Moss on everything. Nobody lights
 * the lanterns any more.
 */
final class ToriiPath extends Hamlets.Hamlet {
    static final String WAY = "senbon", TWIN = "senbon-ni";
    /** Off the coast path and up the hill. */
    static final double[][] ROUTE = {p(-262, 133), p(-260, 122), p(-256, 110), p(-249, 99), p(-240, 89), p(-235, 79), p(-239, 68), p(-250, 59), p(-263, 51),
            p(-272, 45), p(-276, 39)};
    /** The second tunnel, beside the first for a stretch. */
    static final double[][] TWIN_ROUTE = {p(-256, 110), p(-244, 102), p(-235, 93), p(-229, 82), p(-238, 70)};
    /** The inner shrine's yard. */
    static final int OX0 = -287, OZ0 = 21, OX1 = -265, OZ1 = 38, MX = -276;
    final int g;

    ToriiPath(Country c) {
        super("Inari", c, -292, 18, -224, 126);
        g = Math.max(ChinetsuTerrain.SEA + 20, level(OX0, OZ0, OX1, OZ1, 0));
        c.pad(OX0, OZ0, OX1, OZ1, g, 4);
    }

    @Override
    void build(Country.Plot p) {
        trees(p);
        Country.Way main = Places.way(country, WAY), twin = Places.way(country, TWIN);
        if (main != null) tunnel(p, main, 4, 2);
        if (twin != null) tunnel(p, twin, 3, 3);
        if (main != null) entrance(p, main);
        okusha(p);
    }

    /** Where to stand a gate: every other block along the path, from inside the big torii to the shrine's yard. */
    private void tunnel(Country.Plot p, Country.Way w, int from, int to) {
        int n = w.length();
        int count = 0;
        for (int i = from; i < n - to; i++) {
            int x = (int) Math.floor(w.xs[i]), z = (int) Math.floor(w.zs[i]);
            if (z > 119 || z < OZ1 + 2) continue;
            if (!Places.near(p, w, i, 5)) {
                if (i % 2 == 0) count++;
                continue;
            }
            if (w.steep[i]) Places.steps(country, p, w, i, Blocks.STONE_BRICK_STAIRS.getDefaultState(), 1);
            moss(p, w, i);
            if (i % 2 != 0) continue;
            count++;
            gate(p, w, i, count);
        }
    }

    /** One gate across the path at this point: black feet, red posts and tie beam, the black lintel over. */
    private void gate(Country.Plot p, Country.Way w, int i, int count) {
        int a = Math.max(0, i - 1), b = Math.min(w.length() - 1, i + 1);
        double dx = w.xs[b] - w.xs[a], dz = w.zs[b] - w.zs[a], len = Math.hypot(dx, dz);
        if (len == 0) return;
        double px = -dz / len, pz = dx / len;
        double cx = w.xs[i], cz = w.zs[i];
        int y = (int) Math.floor(w.level[i]) + 1;
        BlockState red = Blocks.RED_CONCRETE.getDefaultState(), black = Blocks.BLACKSTONE.getDefaultState();
        for (int s : new int[]{-1, 1}) {
            int x = (int) Math.floor(cx + px * s * 2.4), z = (int) Math.floor(cz + pz * s * 2.4);
            if (!p.in(x, z)) continue;
            Places.footing(p, x, y - 1, z, black);
            p.set(x, y, z, black);
            for (int h = 1; h <= 3; h++) p.set(x, y + h, z, red);
            // The name of whoever gave it, on the back of the post.
            if (Hamlets.mix(count, s, 81) % 9 == 0) {
                Direction back = Direction.getFacing(-dx, 0, -dz);
                int sx = x + back.getOffsetX(), sz = z + back.getOffsetZ();
                if (p.in(sx, sz) && p.get(sx, y + 1, sz).isAir()) {
                    p.sign(sx, y + 1, sz, back, Blocks.DARK_OAK_WALL_SIGN.getDefaultState(), "奉納", DONORS[Hamlets.mix(count, s, 82) % DONORS.length], "", "");
                }
            }
        }
        for (double t = -2.4; t <= 2.4; t += 0.25) {
            int x = (int) Math.floor(cx + px * t), z = (int) Math.floor(cz + pz * t);
            if (p.in(x, z)) p.set(x, y + 3, z, red);
        }
        for (double t = -3.4; t <= 3.4; t += 0.25) {
            int x = (int) Math.floor(cx + px * t), z = (int) Math.floor(cz + pz * t);
            if (p.in(x, z)) p.set(x, y + 4, z, black);
        }
        // Under the gate, headroom; and now and then a paper lantern hung from the tie beam, long gone out.
        for (double t = -1.5; t <= 1.5; t += 0.5) {
            int x = (int) Math.floor(cx + px * t), z = (int) Math.floor(cz + pz * t);
            if (!p.in(x, z)) continue;
            for (int h = 0; h <= 2; h++) {
                BlockState at = p.get(x, y + h, z);
                if (!at.isAir() && !(at.getBlock() instanceof StairsBlock)) p.set(x, y + h, z, Blocks.AIR.getDefaultState());
            }
        }
        if (count % 9 == 4) {
            int x = (int) Math.floor(cx), z = (int) Math.floor(cz);
            if (p.in(x, z)) p.set(x, y + 2, z, Places.hanging());
        }
    }

    /** Names on the gates. Companies in town, families, a school year. */
    private static final String[] DONORS = {"山根工務店", "田原家", "浜浦漁協", "地熱温泉組合", "佐伯 久雄", "中村家", "第三十期卒業生", "川口商店", "吉田 トメ", "ちねつ酒造",
            "匿名", "森下家"};

    /** Moss creeping over the path's edges and up the foot of the posts. */
    private void moss(Country.Plot p, Country.Way w, int i) {
        for (int s = -2; s <= 2; s++) {
            int a = Math.max(0, i - 1), b = Math.min(w.length() - 1, i + 1);
            double dx = w.xs[b] - w.xs[a], dz = w.zs[b] - w.zs[a], len = Math.hypot(dx, dz);
            if (len == 0) return;
            int x = (int) Math.floor(w.xs[i] - dz / len * s), z = (int) Math.floor(w.zs[i] + dx / len * s);
            if (!p.in(x, z)) continue;
            int h = Hamlets.mix(x, z, 83) % 10;
            if (Math.abs(s) < 2 && h > 2) continue;
            int top = top(x, z);
            BlockState at = p.get(x, top, z);
            if (at.isOf(Blocks.DIRT_PATH) || at.isOf(Blocks.COARSE_DIRT) || at.isOf(Blocks.GRASS_BLOCK) || at.isOf(Blocks.GRAVEL)) {
                p.set(x, top, z, h < 6 ? Blocks.MOSS_BLOCK.getDefaultState() : Blocks.PODZOL.getDefaultState());
                if (h < 3 && p.get(x, top + 1, z).isAir()) p.set(x, top + 1, z, Blocks.MOSS_CARPET.getDefaultState());
            }
        }
    }

    /** The big torii where the path leaves the shore, the shrine's name on a board, a stone lantern each side. */
    private void entrance(Country.Plot p, Country.Way w) {
        int i = 0;
        while (i < w.length() - 1 && w.zs[i] > 122) i++;
        int x = (int) Math.floor(w.xs[i]), z = (int) Math.floor(w.zs[i]);
        if (!p.overlaps(x - 6, z - 6, x + 6, z + 6)) return;
        int y = (int) Math.floor(w.level[i]) + 1;
        for (int s : new int[]{-3, 3}) Places.footing(p, x + s, y - 1, z, Blocks.BLACKSTONE.getDefaultState());
        Hamlets.torii(p, x, y, z, false, 2);
        // The name board, hung under the tie beam.
        p.sign(x, y + 3, z, Direction.SOUTH, Blocks.DARK_OAK_WALL_SIGN.getDefaultState(), "", "稲荷神社", "", "");
        Hamlets.toro(p, x - 5, top(x - 5, z + 2) + 1, z + 2);
        Hamlets.toro(p, x + 5, top(x + 5, z + 2) + 1, z + 2);
        fox(p, x - 4, top(x - 4, z - 1) + 1, z - 1, Direction.EAST);
        fox(p, x + 4, top(x + 4, z - 1) + 1, z - 1, Direction.WEST);
    }

    /** A stone fox on its pedestal: white, a red bib, a key in its mouth for the rice store. */
    static void fox(Country.Plot p, int x, int y, int z, Direction facing) {
        p.set(x, y, z, Blocks.POLISHED_DEEPSLATE.getDefaultState());
        p.set(x, y + 1, z, Blocks.CALCITE.getDefaultState());
        p.set(x, y + 2, z, Blocks.QUARTZ_STAIRS.getDefaultState().with(StairsBlock.FACING, facing.getOpposite()));
        p.set(x + facing.getOffsetX(), y + 1, z + facing.getOffsetZ(), Blocks.RED_WALL_BANNER.getDefaultState().with(WallBannerBlock.FACING, facing));
        p.set(x + facing.getOffsetX(), y + 2, z + facing.getOffsetZ(), Blocks.TRIPWIRE_HOOK.getDefaultState().with(net.minecraft.block.TripwireHookBlock.FACING, facing));
    }

    /** The inner shrine: the hall, the foxes, the lanterns, the little torii left by it. */
    private void okusha(Country.Plot p) {
        if (!p.overlaps(OX0 - 2, OZ0 - 2, OX1 + 2, OZ1 + 2)) return;
        for (int x = OX0; x <= OX1; x++) {
            for (int z = OZ0; z <= OZ1; z++) {
                if (!p.in(x, z)) continue;
                clear(p, x, g + 1, z, x, g + 12, z);
                int h = Hamlets.mix(x, z, 84) % 10;
                p.set(x, g, z, h < 5 ? Blocks.MOSS_BLOCK.getDefaultState() : h < 8 ? Blocks.PODZOL.getDefaultState() : Blocks.GRAVEL.getDefaultState());
            }
        }
        // The way up to the hall, in worn stone, and a last torii at the top of the steps.
        for (int z = 27; z <= OZ1; z++) {
            for (int x = MX - 1; x <= MX + 1; x++) {
                boolean mossy = Hamlets.mix(x, z, 85) % 4 == 0;
                p.set(x, g, z, mossy ? Blocks.MOSS_BLOCK.getDefaultState() : Blocks.STONE_BRICKS.getDefaultState());
                if (Hamlets.mix(x, z, 86) % 5 == 0) p.set(x, g, z, Blocks.CRACKED_STONE_BRICKS.getDefaultState());
            }
        }
        Hamlets.torii(p, MX, g + 1, 37, false, 1);
        // The foxes either side, facing each other across the way.
        fox(p, MX - 3, g + 1, 31, Direction.EAST);
        fox(p, MX + 3, g + 1, 31, Direction.WEST);
        Hamlets.toro(p, MX - 4, g + 1, 34);
        Hamlets.toro(p, MX + 4, g + 1, 34);
        Hamlets.toro(p, MX - 4, g + 1, 28);
        Hamlets.toro(p, MX + 4, g + 1, 28);
        // The lanterns' lights, out.
        for (int x : new int[]{MX - 4, MX + 4}) for (int z : new int[]{28, 34}) p.set(x, g + 3, z, Blocks.AIR.getDefaultState());
        hall(p);
        // Little torii, left by people whose wishes came true, stood one behind another in rows either side of the hall,
        // the way they line the ground at Fushimi; here and there a gap where one has fallen and been cleared away.
        for (int z = OZ0 + 1; z <= OZ1 - 4; z += 2) {
            for (int x : new int[]{MX - 7, MX + 7}) {
                if (Hamlets.mix(x, z, 87) % 6 == 0) continue;
                mini(p, x, g + 1, z, true);
            }
        }
        // Cedars round the clearing.
        int[][] round = {{OX0 + 1, OZ0 - 1}, {OX0 - 1, OZ0 + 8}, {OX0 + 1, OZ1}, {OX1 - 1, OZ0 - 1}, {OX1 + 1, OZ0 + 9}, {OX1, OZ1 + 1}, {MX - 6, OZ0 - 2}, {MX + 7, OZ0 - 2}};
        for (int[] t : round) Hamlets.tree(p, t[0], top(t[0], t[1]) + 1, t[1], Hamlets.Tree.CEDAR, t[0] * 7 + t[1]);
    }

    /** A little vermilion hall: red posts, white walls, lattice doors, a dark tiled roof; an offering box before it. */
    private void hall(Country.Plot p) {
        int x0 = MX - 3, x1 = MX + 3, z0 = 23, z1 = 27, f = g + 1;
        BlockState red = Blocks.RED_CONCRETE.getDefaultState(), white = Blocks.WHITE_CONCRETE.getDefaultState();
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                p.set(x, f, z, Blocks.POLISHED_DEEPSLATE.getDefaultState());
                boolean edge = x == x0 || x == x1 || z == z0 || z == z1;
                boolean post = (x == x0 || x == x1 || x == MX) && (z == z0 || z == z1) || (z == (z0 + z1) / 2 && (x == x0 || x == x1));
                for (int y = f + 1; y <= f + 4; y++) {
                    if (!edge) p.set(x, y, z, Blocks.AIR.getDefaultState());
                    else p.set(x, y, z, post || y == f + 4 ? red : white);
                }
            }
        }
        // Lattice doors to the front, shut.
        for (int x = MX - 2; x <= MX + 2; x++) {
            if (x == MX) continue;
            for (int y = f + 1; y <= f + 3; y++) {
                p.set(x, y, z1, Blocks.DARK_OAK_TRAPDOOR.getDefaultState().with(net.minecraft.block.TrapdoorBlock.FACING, Direction.SOUTH)
                        .with(net.minecraft.block.TrapdoorBlock.OPEN, true));
            }
        }
        // Inside, the mirror, and a candle burnt down.
        p.set(MX, f + 1, z0 + 1, Blocks.DARK_OAK_PLANKS.getDefaultState());
        p.set(MX, f + 2, z0 + 1, Blocks.POLISHED_BLACKSTONE_PRESSURE_PLATE.getDefaultState());
        p.set(MX - 1, f + 1, z0 + 1, Blocks.CANDLE.getDefaultState());
        Hamlets.gableRoof(p, x0 - 1, z0 - 1, x1 + 1, z1 + 2, f + 5, true, Hamlets.Roof.TILE, red, x0, x1);
        // The steps up to it, the offering box, the bell rope.
        for (int x = MX - 1; x <= MX + 1; x++) p.set(x, f, z1 + 1, Blocks.STONE_BRICK_STAIRS.getDefaultState().with(StairsBlock.FACING, Direction.NORTH));
        p.set(MX - 2, f, z1 + 2, Blocks.DARK_OAK_PLANKS.getDefaultState());
        p.set(MX - 2, f + 1, z1 + 2, Blocks.SPRUCE_TRAPDOOR.getDefaultState());
        p.set(MX + 2, f, z1 + 2, Blocks.CHAIN.getDefaultState());
        for (int y = f + 1; y <= f + 3; y++) p.set(MX + 2, y, z1 + 2, Blocks.CHAIN.getDefaultState());
        p.set(MX + 2, f + 4, z1 + 2, Blocks.BELL.getDefaultState().with(net.minecraft.block.BellBlock.ATTACHMENT, net.minecraft.block.enums.Attachment.CEILING));
        p.set(MX + 2, f, z1 + 2, Blocks.AIR.getDefaultState());
    }

    /** A little torii a few hands high. */
    private static void mini(Country.Plot p, int x, int y, int z, boolean alongX) {
        BlockState post = Blocks.MANGROVE_FENCE.getDefaultState(), top = Blocks.POLISHED_BLACKSTONE_SLAB.getDefaultState();
        int ox = alongX ? 1 : 0, oz = alongX ? 0 : 1;
        if (!p.get(x - ox, y, z - oz).isAir() || !p.get(x + ox, y, z + oz).isAir()) return;
        // Two red posts, the red tie under the black beam across the top.
        p.set(x - ox, y, z - oz, post);
        p.set(x + ox, y, z + oz, post);
        p.set(x - ox, y + 1, z - oz, post);
        p.set(x, y + 1, z, Blocks.MANGROVE_SLAB.getDefaultState().with(net.minecraft.block.SlabBlock.TYPE, net.minecraft.block.enums.SlabType.TOP));
        p.set(x + ox, y + 1, z + oz, post);
        p.set(x - ox, y + 2, z - oz, top);
        p.set(x, y + 2, z, top);
        p.set(x + ox, y + 2, z + oz, top);
    }

    /** Cedars all over the hill, tall and close, kept back from the path and the clearing. */
    private void trees(Country.Plot p) {
        Country.Way main = Places.way(country, WAY), twin = Places.way(country, TWIN);
        for (int gx = Math.floorDiv(p.x0 - 8, 7); gx <= Math.floorDiv(p.x0 + 24, 7); gx++) {
            for (int gz = Math.floorDiv(p.z0 - 8, 7); gz <= Math.floorDiv(p.z0 + 24, 7); gz++) {
                int x = gx * 7 + Hamlets.mix(gx, gz, 91) % 5, z = gz * 7 + Hamlets.mix(gx, gz, 92) % 5;
                if (x < x0 + 2 || x > x1 - 2 || z < z0 + 2 || z > z1 - 4) continue;
                if (x >= OX0 - 1 && x <= OX1 + 1 && z >= OZ0 - 1 && z <= OZ1 + 2) continue;
                if (country.wayDistance(x, z) < 6) continue;
                int top = top(x, z);
                if (top <= ChinetsuTerrain.SEA + 1) continue;
                int h = Hamlets.mix(gx, gz, 93) % 10;
                Hamlets.tree(p, x, top + 1, z, h < 7 ? Hamlets.Tree.CEDAR : h < 9 ? Hamlets.Tree.MAPLE : Hamlets.Tree.PINE, gx * 31 + gz);
            }
        }
    }
}
