package com.kokuhaku.world.terrain;

import com.kokuhaku.block.PlaceBlocks;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.BubbleColumnBlock;
import net.minecraft.block.LadderBlock;
import net.minecraft.block.StairsBlock;
import net.minecraft.block.TrapdoorBlock;
import net.minecraft.block.enums.BlockHalf;
import net.minecraft.util.math.Direction;

import static com.kokuhaku.world.terrain.Places.clear;
import static com.kokuhaku.world.terrain.Places.fill;
import static com.kokuhaku.world.terrain.Places.light;

/**
 * Tsubakizaki (椿崎) lighthouse, out at the end of the coast path on the headland: a white tower on the point with an
 * iron gallery round its lamp room, the light turning after dark; the keeper's cottage back on the grass behind it; a
 * fence along the top of the cliff and a bench to sit on and look at the sea. Below, the rocks, and the surf on them.
 */
final class Lighthouse extends Hamlets.Hamlet {
    /** The tower's middle. */
    static final int TX = 24, TZ = 195;
    /** How high the tower stands from the yard to the gallery floor. */
    static final int HEIGHT = 18;
    /** The level of the grass on the point. */
    final int g;
    /** The rocks out in the water: x, z, radius, how high above the sea. */
    private final int[][] rocks;

    Lighthouse(Country c) {
        super("Tsubakizaki", c, -2, 176, 46, 226);
        g = Math.max(ChinetsuTerrain.SEA + 20, level(4, 179, 24, 192, 0));
        c.pad(4, 179, 24, 192, g, 4);
        c.pad(18, 189, 30, 200, g, 3);
        // Rocks off the point and along the foot of the cliff, the same every time.
        java.util.List<int[]> out = new java.util.ArrayList<>();
        for (int i = 0; out.size() < 16 && i < 200; i++) {
            int x = 2 + Hamlets.mix(i, 7, 61) % 42, z = 203 + Hamlets.mix(i, 9, 62) % 21;
            int top = c.land.baseTop(x, z);
            if (top >= ChinetsuTerrain.SEA || top < ChinetsuTerrain.SEA - 9) continue;
            out.add(new int[]{x, z, 1 + Hamlets.mix(i, 3, 63) % 3, 1 + Hamlets.mix(i, 5, 64) % 4});
        }
        rocks = out.toArray(new int[0][]);
    }

    @Override
    void build(Country.Plot p) {
        path(p);
        cottage(p);
        tower(p);
        fence(p);
        bench(p, 11, g + 1, 192);
        sea(p);
    }

    /** The path's last climb onto the point, where the country leaves it to the lighthouse. */
    private void path(Country.Plot p) {
        Country.Way w = Places.way(country, "misaki");
        if (w == null) return;
        for (int i = 0; i < w.length(); i++) {
            int x = (int) Math.floor(w.xs[i]), z = (int) Math.floor(w.zs[i]);
            if (x < x0 || !Places.near(p, w, i, 2)) continue;
            if (w.steep[i]) Places.steps(country, p, w, i, Blocks.COBBLED_DEEPSLATE_STAIRS.getDefaultState(), 1);
        }
        // Stepping stones across the grass from the path's end to the tower door.
        for (int i = 0; i <= 16; i++) {
            int x = 6 + i, z = 188 + i * 3 / 16;
            if (p.in(x, z) && i % 2 == 0) p.set(x, g, z, Blocks.POLISHED_DEEPSLATE.getDefaultState());
            else if (p.in(x, z)) p.set(x, g, z, Blocks.DIRT_PATH.getDefaultState());
        }
        for (int z = 189; z <= 191; z++) if (p.in(TX, z)) p.set(TX, g, z, Blocks.POLISHED_DEEPSLATE.getDefaultState());
    }

    /** The keeper's cottage: white plaster, a tiled roof, its door to the path. Nobody's kept the light for years. */
    private void cottage(Country.Plot p) {
        Hamlets.house(p, 8, 179, 14, 185, g, Direction.WEST, Hamlets.Roof.TILE, Hamlets.Wall.PLASTER, false, 71);
        // A water butt and a woodpile by the back wall.
        if (p.in(15, 182)) {
            p.set(16, g + 1, 181, Blocks.CAULDRON.getDefaultState());
            p.set(16, g + 1, 183, Blocks.OAK_LOG.getDefaultState().with(net.minecraft.block.PillarBlock.AXIS, Direction.Axis.Z));
            p.set(16, g + 1, 184, Blocks.OAK_LOG.getDefaultState().with(net.minecraft.block.PillarBlock.AXIS, Direction.Axis.Z));
            p.set(16, g + 2, 183, Blocks.OAK_SLAB.getDefaultState());
        }
        Hamlets.tree(p, 6, g + 1, 179, Hamlets.Tree.PINE, 72);
        Hamlets.lanternPost(p, 6, g + 1, 186);
    }

    /** Within the tower's wall, at this offset from its middle. */
    private static boolean wall(int dx, int dz) {
        int d = dx * dx + dz * dz;
        return d <= 11 && d > 5;
    }

    private static boolean inside(int dx, int dz) {
        return dx * dx + dz * dz <= 5;
    }

    /** The tower: white, a black door at its foot, a few small windows up it, the gallery and the lamp room on top. */
    private void tower(Country.Plot p) {
        if (!p.overlaps(TX - 6, TZ - 6, TX + 6, TZ + 6)) return;
        BlockState white = Blocks.WHITE_CONCRETE.getDefaultState(), dark = Blocks.POLISHED_DEEPSLATE.getDefaultState();
        int base = g + 1, deck = base + HEIGHT;
        for (int dx = -4; dx <= 4; dx++) {
            for (int dz = -4; dz <= 4; dz++) {
                int x = TX + dx, z = TZ + dz;
                if (!p.in(x, z)) continue;
                if (wall(dx, dz) || inside(dx, dz)) {
                    // A footing down to the rock, wherever the point falls away under it.
                    Places.footing(p, x, g, z, Blocks.CALCITE.getDefaultState());
                }
                if (wall(dx, dz)) {
                    for (int y = base; y < deck; y++) p.set(x, y, z, y == base ? Blocks.CALCITE.getDefaultState() : white);
                } else if (inside(dx, dz)) {
                    p.set(x, g, z, dark);
                    clear(p, x, base, z, x, deck - 1, z);
                }
                // The gallery floor, a ring wider than the tower, and its iron rail.
                int d = dx * dx + dz * dz;
                if (d <= 18) p.set(x, deck, z, d <= 11 ? dark : Blocks.POLISHED_DEEPSLATE_SLAB.getDefaultState());
                if (d <= 18 && d > 11 && (dx * dx + (Math.abs(dz) + 1) * (Math.abs(dz) + 1) > 18 || (Math.abs(dx) + 1) * (Math.abs(dx) + 1) + dz * dz > 18)) {
                    p.set(x, deck + 1, z, Blocks.IRON_BARS.getDefaultState());
                }
                // Brackets under the gallery's overhang.
                if (d > 11 && d <= 18 && (dx == 0 || dz == 0)) p.set(x, deck - 1, z, Blocks.POLISHED_DEEPSLATE_STAIRS.getDefaultState()
                        .with(StairsBlock.FACING, Direction.getFacing(-dx, 0, -dz)).with(StairsBlock.HALF, BlockHalf.TOP));
            }
        }
        // The door, to the yard.
        p.set(TX, base, TZ - 3, Blocks.AIR.getDefaultState());
        p.set(TX, base + 1, TZ - 3, Blocks.AIR.getDefaultState());
        Hamlets.door(p, TX, base, TZ - 3, Direction.NORTH, Blocks.DARK_OAK_DOOR, false);
        p.set(TX, base + 2, TZ - 4, Blocks.LANTERN.getDefaultState().with(net.minecraft.block.LanternBlock.HANGING, false));
        p.set(TX, base + 2, TZ - 3, Blocks.POLISHED_DEEPSLATE.getDefaultState());
        // Little windows up the stair, seaward and landward.
        for (int y = base + 5; y < deck - 2; y += 5) {
            p.set(TX + 3, y, TZ, Blocks.GLASS_PANE.getDefaultState());
            p.set(TX - 3, y + 2, TZ, Blocks.GLASS_PANE.getDefaultState());
        }
        // A ladder up the inside, onto the gallery through a gap in its floor.
        for (int y = base; y <= deck; y++) {
            p.set(TX, y, TZ + 2, Blocks.LADDER.getDefaultState().with(LadderBlock.FACING, Direction.NORTH));
        }
        p.set(TX, deck + 1, TZ + 2, Blocks.IRON_TRAPDOOR.getDefaultState().with(TrapdoorBlock.FACING, Direction.NORTH).with(TrapdoorBlock.OPEN, true));
        for (int y = base + 3; y < deck; y += 6) light(p, TX - 1, y, TZ, 7);
        // The lamp room: glass all round the light on its pedestal, a black dome over, and the rod on that.
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                int x = TX + dx, z = TZ + dz;
                if (dx == 0 && dz == 0) continue;
                for (int y = deck + 1; y <= deck + 3; y++) p.set(x, y, z, y == deck + 1 ? Blocks.POLISHED_BLACKSTONE.getDefaultState() : Blocks.GLASS.getDefaultState());
                p.set(x, deck + 4, z, Blocks.POLISHED_BLACKSTONE_SLAB.getDefaultState());
            }
        }
        p.set(TX, deck + 1, TZ, Blocks.POLISHED_BLACKSTONE.getDefaultState());
        p.set(TX, deck + 2, TZ, PlaceBlocks.LIGHTHOUSE_LAMP.getDefaultState());
        p.set(TX, deck + 3, TZ, Blocks.GLASS.getDefaultState());
        p.set(TX, deck + 4, TZ, Blocks.POLISHED_BLACKSTONE.getDefaultState());
        p.set(TX, deck + 5, TZ, Blocks.POLISHED_BLACKSTONE_WALL.getDefaultState());
        p.set(TX, deck + 6, TZ, Blocks.LIGHTNING_ROD.getDefaultState());
        for (Direction d : Direction.Type.HORIZONTAL) {
            p.set(TX + d.getOffsetX() * 2, deck + 4, TZ + d.getOffsetZ() * 2, Blocks.POLISHED_BLACKSTONE_STAIRS.getDefaultState().with(StairsBlock.FACING, d.getOpposite()));
        }
    }

    /**
     * A fence along the top of the cliff, wherever the point drops away, and round the tower's foot on the seaward
     * side.
     */
    private void fence(Country.Plot p) {
        for (int x = Math.max(p.x0, 2); x <= Math.min(p.x0 + 15, 32); x++) {
            for (int z = Math.max(p.z0, 177); z <= Math.min(p.z0 + 15, 202); z++) {
                int top = top(x, z);
                if (top != g) continue;
                boolean edge = false;
                for (Direction d : Direction.Type.HORIZONTAL) {
                    if (top(x + d.getOffsetX(), z + d.getOffsetZ()) < g - 2) edge = true;
                }
                if (!edge || !p.get(x, g + 1, z).isAir()) continue;
                // Leave the way the path comes up open.
                if (x <= 6 && z <= 189) continue;
                p.set(x, g + 1, z, Blocks.DARK_OAK_FENCE.getDefaultState());
            }
        }
    }

    /** A bench of weathered boards, looking south over the sea. */
    private void bench(Country.Plot p, int x, int y, int z) {
        p.set(x, y, z, Blocks.SPRUCE_STAIRS.getDefaultState().with(StairsBlock.FACING, Direction.NORTH));
        p.set(x + 1, y, z, Blocks.SPRUCE_STAIRS.getDefaultState().with(StairsBlock.FACING, Direction.NORTH));
        p.set(x - 1, y, z, Blocks.SPRUCE_TRAPDOOR.getDefaultState().with(TrapdoorBlock.FACING, Direction.WEST).with(TrapdoorBlock.OPEN, true));
        p.set(x + 2, y, z, Blocks.SPRUCE_TRAPDOOR.getDefaultState().with(TrapdoorBlock.FACING, Direction.EAST).with(TrapdoorBlock.OPEN, true));
        // A camellia bush behind it, the one the point's named for.
        p.set(x, y, z - 2, Places.leaves(Blocks.AZALEA_LEAVES));
        p.set(x + 1, y, z - 2, Places.leaves(Blocks.FLOWERING_AZALEA_LEAVES));
        p.set(x + 1, y + 1, z - 2, Places.leaves(Blocks.AZALEA_LEAVES));
        p.set(x + 2, y, z - 2, Places.leaves(Blocks.FLOWERING_AZALEA_LEAVES));
    }

    /** The rocks under the cliff, and the surf boiling white round them. */
    private void sea(Country.Plot p) {
        int sea = ChinetsuTerrain.SEA;
        for (int[] r : rocks) {
            int rx = r[0], rz = r[1], rad = r[2], high = r[3];
            if (!p.overlaps(rx - rad - 2, rz - rad - 2, rx + rad + 2, rz + rad + 2)) continue;
            for (int dx = -rad - 1; dx <= rad + 1; dx++) {
                for (int dz = -rad - 1; dz <= rad + 1; dz++) {
                    int x = rx + dx, z = rz + dz;
                    if (!p.in(x, z)) continue;
                    double d = Math.sqrt(dx * dx + dz * dz) + (Hamlets.mix(x, z, 65) % 5) * 0.15;
                    int floor = top(x, z);
                    if (floor >= sea) continue;
                    if (d <= rad) {
                        int up = sea + (int) Math.round(high * (1 - d / (rad + 1)));
                        for (int y = floor - 1; y <= up; y++) p.set(x, y, z, rock(x, y, z));
                    } else if (d <= rad + 1.2 && Hamlets.mix(x, z, 66) % 3 != 0) {
                        // Where the swell breaks on it.
                        p.set(x, floor, z, Blocks.SOUL_SAND.getDefaultState());
                        for (int y = floor + 1; y <= sea; y++) p.set(x, y, z, Blocks.BUBBLE_COLUMN.getDefaultState().with(BubbleColumnBlock.DRAG, false));
                    }
                }
            }
        }
        // And along the foot of the cliff itself, where it goes into the water.
        for (int x = Math.max(p.x0, 0); x <= Math.min(p.x0 + 15, 44); x++) {
            for (int z = Math.max(p.z0, 198); z <= Math.min(p.z0 + 15, 222); z++) {
                int floor = top(x, z);
                if (floor >= sea || floor < sea - 4) continue;
                boolean foot = false;
                for (Direction d : Direction.Type.HORIZONTAL) if (top(x + d.getOffsetX(), z + d.getOffsetZ()) > sea + 2) foot = true;
                if (!foot) continue;
                int h = Hamlets.mix(x, z, 67) % 4;
                if (h == 0) {
                    p.set(x, floor, z, Blocks.SOUL_SAND.getDefaultState());
                    for (int y = floor + 1; y <= sea; y++) p.set(x, y, z, Blocks.BUBBLE_COLUMN.getDefaultState().with(BubbleColumnBlock.DRAG, false));
                } else {
                    for (int y = floor; y <= sea + h - 1; y++) p.set(x, y, z, rock(x, y, z));
                }
            }
        }
    }

    private static BlockState rock(int x, int y, int z) {
        int h = Hamlets.mix(x * 3 + y, z, 68) % 9;
        return h < 4 ? Blocks.TUFF.getDefaultState() : h < 7 ? Blocks.DEEPSLATE.getDefaultState() : h < 8 ? Blocks.COBBLED_DEEPSLATE.getDefaultState() : Blocks.CALCITE.getDefaultState();
    }
}
