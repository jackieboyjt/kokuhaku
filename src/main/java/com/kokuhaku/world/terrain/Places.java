package com.kokuhaku.world.terrain;

import com.kokuhaku.block.PlaceBlocks;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.LanternBlock;
import net.minecraft.block.LeavesBlock;
import net.minecraft.block.LightBlock;
import net.minecraft.block.StairsBlock;
import net.minecraft.block.WallBannerBlock;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

/**
 * The bigger places out in the country, past the hamlets: Yunotani, a hot-spring town at the head of a valley in the
 * hills west of town; Tsubakizaki lighthouse on the headland far along the coast east of Hamaura; the Inari shrine on
 * the wooded hill above the shore, up a path under a tunnel of red torii; the old Yamane hospital, empty for
 * years, at the edge of the woods south-west of Tanohara; and the substation off the lane east of town.
 *
 * Planned with the hamlets, the same every run, and joined to the paths the same way: each is a hamlet as far as the
 * country is concerned, levelled into the land on its own yards and built a chunk at a time from the plan alone.
 */
final class Places {
    static final String ONSEN = "ゆのたに|Yunotani Onsen", LIGHTHOUSE = "つばきざき|Lighthouse", INARI = "いなり|Inari shrine";

    private Places() {
    }

    static void plan(Country c) {
        // Not in a world made some other way: Hamlets didn't plan anything there either.
        if (c.hamlets.isEmpty()) return;
        c.hamlets.add(new OnsenTown(c));
        c.hamlets.add(new Lighthouse(c));
        c.hamlets.add(new ToriiPath(c));
        c.hamlets.add(new Hospital(c));
        c.hamlets.add(new Substation(c));
    }

    /** The paths out to them, from the paths there are. */
    static void ways(Country c) {
        if (c.hamlets.size() < 8) return;
        // Up the river from where the path from town comes down to Tanohara, and round into the valley to the onsen.
        c.way("onsen", Hamlets.TANOHARA, ONSEN, true, false, p(-933, -52), p(-930, -80), p(-930, -110), p(-934, -140), p(-942, -165), p(-950, -184), p(-953, -197), p(-956, -204));
        // From Hamaura east along the coast, past the foot of the shrine's hill, over the headland to the lighthouse.
        c.way("misaki", Hamlets.HAMAURA, LIGHTHOUSE, true, false, p(-344, 141), p(-320, 132), p(-290, 131), p(-262, 134), p(-232, 132), p(-205, 146),
                p(-175, 165), p(-140, 172), p(-105, 168), p(-72, 162), p(-42, 166), p(-15, 174), p(-3, 181), p(5, 187));
        // Off the coast path, up the hill under the torii to the inner shrine.
        c.way(ToriiPath.WAY, Hamlets.HAMAURA, INARI, true, false, ToriiPath.ROUTE);
        c.way(ToriiPath.TWIN, "", "", false, false, ToriiPath.TWIN_ROUTE);
        // From the west end of Tanohara's lane, across the fields to the old hospital. Nobody's put up a sign for it.
        c.way("byouin", Hamlets.TANOHARA, "", false, false, p(-981, 2), p(-992, 12), p(-1004, 30), p(-1016, 54), p(-1025, 80), p(-1030, 100), p(-1033, 111), p(-1042, 112));
        // Off the lane down the east side of town, a few yards of track to the substation's gate.
        c.way("henden", Hamlets.TOWN, Substation.SIGN, true, false, p(-399, -12), p(-396, -12), p(-393, -12), p(-391, -12));
        String dump = System.getenv("KOKUHAKU_PLACES_MAP");
        if (dump != null) map(c, dump);
    }

    static double[] p(double x, double z) {
        return new double[]{x, z};
    }

    /** The way of that name, once the paths are laid. */
    static Country.Way way(Country c, String name) {
        for (Country.Way w : c.ways) if (w.name.equals(name)) return w;
        return null;
    }

    // ================================================================== the kit, on top of the hamlets'

    static final BlockState AIR = Blocks.AIR.getDefaultState();

    /** Clears a box of air. */
    static void clear(Country.Plot p, int x0, int y0, int z0, int x1, int y1, int z1) {
        for (int x = Math.max(x0, p.x0); x <= Math.min(x1, p.x0 + 15); x++) {
            for (int z = Math.max(z0, p.z0); z <= Math.min(z1, p.z0 + 15); z++) {
                for (int y = y0; y <= y1; y++) p.set(x, y, z, AIR);
            }
        }
    }

    /** Fills a box with one block. */
    static void fill(Country.Plot p, int x0, int y0, int z0, int x1, int y1, int z1, BlockState s) {
        for (int x = Math.max(Math.min(x0, x1), p.x0); x <= Math.min(Math.max(x0, x1), p.x0 + 15); x++) {
            for (int z = Math.max(Math.min(z0, z1), p.z0); z <= Math.min(Math.max(z0, z1), p.z0 + 15); z++) {
                for (int y = Math.min(y0, y1); y <= Math.max(y0, y1); y++) p.set(x, y, z, s);
            }
        }
    }

    /** Solid from here down to the ground, so nothing stands on air. */
    static void footing(Country.Plot p, int x, int y, int z, BlockState s) {
        for (int yy = y; yy > y - 24; yy--) {
            BlockState at = p.get(x, yy, z);
            if (yy < y && !at.isAir() && !at.isOf(Blocks.WATER) && !at.isReplaceable()) break;
            p.set(x, yy, z, s);
        }
    }

    static void light(Country.Plot p, int x, int y, int z, int level) {
        if (p.get(x, y, z).isAir()) p.set(x, y, z, Blocks.LIGHT.getDefaultState().with(LightBlock.LEVEL_15, level));
    }

    /** Steam coming up through an iron grate in the paving. */
    static void vent(Country.Plot p, int x, int y, int z) {
        p.set(x, y, z, PlaceBlocks.STEAM_VENT.getDefaultState());
        p.set(x, y - 1, z, Blocks.MUD.getDefaultState());
    }

    /** An old gas lamp on a black post, lit. */
    static void gasLamp(Country.Plot p, int x, int y, int z) {
        p.set(x, y, z, Blocks.POLISHED_BLACKSTONE_WALL.getDefaultState());
        p.set(x, y + 1, z, Blocks.DARK_OAK_FENCE.getDefaultState());
        p.set(x, y + 2, z, Blocks.DARK_OAK_FENCE.getDefaultState());
        p.set(x, y + 3, z, Blocks.LANTERN.getDefaultState());
        p.set(x, y + 4, z, Blocks.DARK_OAK_SLAB.getDefaultState());
    }

    /** A noren: the split cloth hung over a doorway, here two banners side by side over the door. */
    static void noren(Country.Plot p, int x, int y, int z, Direction facing, BlockState banner, int width) {
        Direction along = facing.rotateYClockwise();
        for (int i = 0; i < width; i++) {
            int bx = x + along.getOffsetX() * i, bz = z + along.getOffsetZ() * i;
            p.set(bx, y, bz, banner.with(WallBannerBlock.FACING, facing));
        }
    }

    static BlockState hanging() {
        return Blocks.LANTERN.getDefaultState().with(LanternBlock.HANGING, true);
    }

    static BlockState stairs(BlockState s, Direction facing) {
        return s.with(StairsBlock.FACING, facing);
    }

    static BlockState leaves(net.minecraft.block.Block b) {
        return b.getDefaultState().with(LeavesBlock.PERSISTENT, true);
    }

    static BlockPos at(int x, int y, int z) {
        return new BlockPos(x, y, z);
    }

    /** Which of the four ways a path's heading at a point is nearest. */
    static Direction heading(Country.Way w, int i) {
        int a = Math.max(0, i - 2), b = Math.min(w.length() - 1, i + 2);
        return Direction.getFacing(w.xs[b] - w.xs[a], 0, w.zs[b] - w.zs[a]);
    }

    /** Which way is uphill along a path at a point. */
    static Direction uphill(Country.Way w, int i) {
        int a = Math.max(0, i - 2), b = Math.min(w.length() - 1, i + 2);
        Direction along = heading(w, i);
        return w.level[b] >= w.level[a] ? along : along.getOpposite();
    }

    /**
     * Steps where a path climbs, as the country lays them, for the stretch of a path that runs through one of the
     * places (the country leaves paths alone inside a place). Three wide, in whatever stone's given.
     */
    static void steps(Country c, Country.Plot p, Country.Way w, int i, BlockState step, int half) {
        Direction up = uphill(w, i), side = up.rotateYClockwise();
        for (int s = -half; s <= half; s++) {
            int x = (int) Math.floor(w.xs[i]) + side.getOffsetX() * s, z = (int) Math.floor(w.zs[i]) + side.getOffsetZ() * s;
            if (!p.in(x, z)) continue;
            int top = c.land.top(x, z), next = c.land.top(x + up.getOffsetX(), z + up.getOffsetZ());
            if (next != top + 1 || !p.get(x, top + 1, z).isAir()) continue;
            p.set(x, top + 1, z, step.with(StairsBlock.FACING, up));
        }
    }

    /** Whether a path's point at i is in this chunk, give or take a margin. */
    static boolean near(Country.Plot p, Country.Way w, int i, int margin) {
        int x = (int) Math.floor(w.xs[i]), z = (int) Math.floor(w.zs[i]);
        return x >= p.x0 - margin && x < p.x0 + 16 + margin && z >= p.z0 - margin && z < p.z0 + 16 + margin;
    }

    // ================================================================== developer testing

    /** Developer testing only: a picture of the land round the town, a pixel every few blocks, to choose sites by. */
    private static void map(Country c, String file) {
        int x0 = -1500, z0 = -1100, x1 = 300, z1 = 600, step = 4;
        int w = (x1 - x0) / step, h = (z1 - z0) / step;
        java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_RGB);
        TownMask mask = c.mask;
        for (int i = 0; i < w; i++) {
            for (int j = 0; j < h; j++) {
                int x = x0 + i * step, z = z0 + j * step;
                int rgb;
                if (mask.kept(x >> 4, z >> 4)) {
                    rgb = 0x505050;
                } else {
                    int top = c.land.baseTop(x, z);
                    if (top < LandShape.SEA) {
                        int d = Math.min(20, LandShape.SEA - top);
                        rgb = (30 << 16) | ((80 - d * 2) << 8) | (200 - d * 5);
                    } else {
                        int v = Math.min(255, Math.max(0, (top - LandShape.SEA) * 2));
                        int r = 60 + v * 3 / 4, g = 120 + v / 2, b = 50 + v * 3 / 4;
                        if (c.land.woods(x, z, top) > 0.5) g = Math.max(0, g - 40);
                        rgb = Math.min(255, r) << 16 | Math.min(255, g) << 8 | Math.min(255, b);
                    }
                    if (Math.floorMod(top, 10) == 0) rgb = (rgb >> 1) & 0x7f7f7f;
                }
                if (c.settled(x, z, 0)) rgb = 0xff2020;
                if (c.wayDistance(x, z) < 2) rgb = 0xffe020;
                img.setRGB(i, j, rgb);
            }
        }
        // And the numbers, every other block: the top, how wooded, what's there (1 kept, 2 settled, 4 a path, 8 a field).
        try (java.io.DataOutputStream out = new java.io.DataOutputStream(new java.io.BufferedOutputStream(new java.io.FileOutputStream(file + ".bin")))) {
            for (int z = z0; z < z1; z += 2) {
                for (int x = x0; x < x1; x += 2) {
                    // Not land.top: that would ask for the country, which is what's being made.
                    int top = (int) Math.floor(c.shape(x, z, c.land.baseHeight(x, z)));
                    out.writeShort(top);
                    out.writeByte((int) Math.round(c.land.woods(x, z, top) * 100));
                    int flags = (mask.kept(x >> 4, z >> 4) ? 1 : 0) | (c.settled(x, z, 0) ? 2 : 0) | (c.wayDistance(x, z) < 2 ? 4 : 0) | (c.land.field(x, z, false) != null ? 8 : 0);
                    out.writeByte(flags);
                }
            }
            javax.imageio.ImageIO.write(img, "png", new java.io.File(file));
        } catch (java.io.IOException e) {
            throw new RuntimeException(e);
        }
    }
}
