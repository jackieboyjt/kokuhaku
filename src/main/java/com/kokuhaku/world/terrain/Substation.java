package com.kokuhaku.world.terrain;

import com.kokuhaku.block.LightBlocks;
import com.kokuhaku.block.PowerBlocks;
import com.kokuhaku.block.StreetBlocks;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.PaneBlock;
import net.minecraft.block.SlabBlock;
import net.minecraft.block.StairsBlock;
import net.minecraft.block.WallTorchBlock;
import net.minecraft.block.enums.SlabType;
import net.minecraft.util.math.Direction;

import static com.kokuhaku.world.terrain.Places.clear;
import static com.kokuhaku.world.terrain.Places.fill;

/**
 * Chinetsu substation (ちねつ変電所), off the lane down the east side of town: where the line in from the hills is
 * stepped down for the town, behind a chain-link fence with the barbed wire along its top and the danger boards wired
 * to it. A gravel yard: two transformers on their concrete with a fire wall between them, their radiators and brown
 * porcelain bushings; the gantries the line comes in on, strung with insulators; the busbars on their posts; a
 * breaker out in the yard for each; floodlights on poles; and the control hut in the corner, with the switchboard.
 *
 * Its gate's been forced. The padlock's on the gravel, cut.
 */
public final class Substation extends Hamlets.Hamlet {
    /** The fence, and the gap in its west side where the gate stands open. */
    public static final int FX0 = -390, FX1 = -350, FZ0 = -30, FZ1 = 4, GATE0 = -14, GATE1 = -10;
    /** The control hut's walls, and its door in the south wall. */
    public static final int HX0 = -388, HX1 = -380, HZ0 = -28, HZ1 = -22, HDOOR = -384;
    /** The two transformers' tanks: x of their west ends, three long, two deep, at TZ and TZ + 1. */
    public static final int[] TX = {-374, -366};
    public static final int TZ = -20;
    /** The breakers out in the yard: one for each transformer and one for the line in, on their plinths, facing the drive. */
    public static final int[][] BREAKERS = {{-373, -15}, {-365, -15}, {-356, -15}};
    /** The switchboard, against the hut's north wall: the x of each panel, and their z. */
    public static final int[] PANELS = {-386, -385, -384};
    public static final int PANEL_Z = -27;
    /** The line in: the gantry's two towers, inside the fence and out past it, and the bus. */
    public static final int GX0 = -361, GX1 = -351, GZ_IN = -25, GZ_OUT = -38, BUS_Z = -21;
    /** The yard's floodlights: x, z, and the way each looks. */
    public static final int[][] FLOODS = {{-389, -17, 1}, {-351, -29, 2}, {-351, 3, 0}, {-378, 3, 0}};
    static final String SIGN = "へんでんしょ|Substation";
    final int g;

    Substation(Country c) {
        super("Substation", c, FX0 - 5, GZ_OUT - 2, FX1 + 2, FZ1 + 3);
        g = Math.max(ChinetsuTerrain.SEA + 2, level(FX0, FZ0, FX1, FZ1, 0));
        c.pad(FX0 - 1, FZ0 - 1, FX1 + 1, FZ1 + 1, g, 5);
        c.pad(GX0 - 1, GZ_OUT - 1, GX1 + 1, FZ0 - 1, g, 3);
    }

    @Override
    void build(Country.Plot p) {
        yard(p);
        fence(p);
        hut(p);
        for (int i = 0; i < TX.length; i++) transformer(p, TX[i], i);
        firewall(p);
        lineIn(p);
        breakers(p);
        floods(p);
        litter(p);
    }

    private static BlockState s(net.minecraft.block.Block b) {
        return b.getDefaultState();
    }

    // ------------------------------------------------------------------ the ground

    private void yard(Country.Plot p) {
        for (int x = Math.max(p.x0, FX0 - 4); x <= Math.min(p.x0 + 15, FX1 + 1); x++) {
            for (int z = Math.max(p.z0, GZ_OUT - 1); z <= Math.min(p.z0 + 15, FZ1 + 1); z++) {
                boolean inside = x >= FX0 && x <= FX1 && z >= FZ0 && z <= FZ1;
                boolean apron = x < FX0 && z >= GATE0 - 1 && z <= GATE1 + 1;
                boolean north = x >= GX0 - 1 && x <= GX1 + 1 && z >= GZ_OUT - 1 && z < FZ0;
                if (!inside && !apron && !north) continue;
                clear(p, x, g + 1, z, x, g + 16, z);
                // A footing under it all, so the yard's edge never hangs over a dip.
                Places.footing(p, x, g - 1, z, s(Blocks.DIRT));
                int h = Hamlets.mix(x, z, 501) % 23;
                BlockState top;
                if (north) top = h < 6 ? s(Blocks.GRASS_BLOCK) : s(Blocks.GRAVEL);
                else if (apron || z >= GATE0 + 1 && z <= GATE1 - 1 && x <= FX1 - 2) top = h < 2 ? s(Blocks.GRAVEL) : s(Blocks.SMOOTH_STONE);
                else top = h == 0 ? s(Blocks.COARSE_DIRT) : s(Blocks.GRAVEL);
                p.set(x, g, z, top);
                if (north && h < 3) p.set(x, g + 1, z, s(Blocks.GRASS));
            }
        }
        // The drive's kerbs.
        for (int x = Math.max(p.x0, FX0 + 1); x <= Math.min(p.x0 + 15, FX1 - 2); x++) {
            for (int z : new int[]{GATE0, GATE1}) if (p.in(x, z)) p.set(x, g, z, s(Blocks.LIGHT_GRAY_CONCRETE));
        }
    }

    private BlockState chain(boolean top, Direction along) {
        BlockState st = s(top ? PowerBlocks.CHAINLINK_TOP : PowerBlocks.CHAINLINK);
        return along.getAxis() == Direction.Axis.X ? st.with(PaneBlock.EAST, true).with(PaneBlock.WEST, true) : st.with(PaneBlock.NORTH, true).with(PaneBlock.SOUTH, true);
    }

    /** The fence: two courses of chain-link and the barbed top, a post at each corner, the danger boards facing out. */
    private void fence(Country.Plot p) {
        for (int x = Math.max(p.x0, FX0); x <= Math.min(p.x0 + 15, FX1); x++) {
            for (int z = Math.max(p.z0, FZ0); z <= Math.min(p.z0 + 15, FZ1); z++) {
                boolean ew = z == FZ0 || z == FZ1, ns = x == FX0 || x == FX1;
                if (!ew && !ns) continue;
                if (x == FX0 && z >= GATE0 && z <= GATE1) continue;
                boolean corner = ew && ns;
                Direction along = ew ? Direction.EAST : Direction.NORTH;
                for (int y = g + 1; y <= g + 3; y++) {
                    BlockState st = chain(y == g + 3, along);
                    if (corner) {
                        st = s(y == g + 3 ? PowerBlocks.CHAINLINK_TOP : PowerBlocks.CHAINLINK)
                                .with(PaneBlock.NORTH, z == FZ1).with(PaneBlock.SOUTH, z == FZ0).with(PaneBlock.EAST, x == FX0).with(PaneBlock.WEST, x == FX1);
                    }
                    // A board every so often at eye height, facing out.
                    if (y == g + 2 && !corner && Math.floorMod(ew ? x : z, 9) == 4) {
                        Direction out = z == FZ0 ? Direction.NORTH : z == FZ1 ? Direction.SOUTH : x == FX0 ? Direction.WEST : Direction.EAST;
                        st = st.with(PowerBlocks.SIGN, PowerBlocks.Sign.DANGER).with(PowerBlocks.SIGN_FACING, out);
                    }
                    p.set(x, y, z, st);
                }
            }
        }
        // By the gate, the company's board and the one telling you to keep out.
        set(p, FX0, g + 2, GATE0 - 1, chain(false, Direction.NORTH).with(PowerBlocks.SIGN, PowerBlocks.Sign.NAME).with(PowerBlocks.SIGN_FACING, Direction.WEST));
        set(p, FX0, g + 2, GATE1 + 1, chain(false, Direction.NORTH).with(PowerBlocks.SIGN, PowerBlocks.Sign.KEEPOUT).with(PowerBlocks.SIGN_FACING, Direction.WEST));
        // The gate's two leaves, swung in and left open.
        for (int x = FX0 + 1; x <= FX0 + 2; x++) {
            for (int y = g + 1; y <= g + 2; y++) {
                set(p, x, y, GATE0, chain(y == g + 2, Direction.EAST));
                set(p, x, y, GATE1, chain(y == g + 2, Direction.EAST));
            }
        }
    }

    private static void set(Country.Plot p, int x, int y, int z, BlockState st) {
        if (p.in(x, z)) p.set(x, y, z, st);
    }

    // ------------------------------------------------------------------ the hut

    /** Concrete, flat-roofed, a steel door to the yard; inside, the switchboard on the north wall, a desk, the log. */
    private void hut(Country.Plot p) {
        if (!p.overlaps(HX0, HZ0, HX1, HZ1 + 1)) return;
        BlockState wall = s(Blocks.LIGHT_GRAY_CONCRETE), base = s(Blocks.GRAY_CONCRETE), floor = s(Blocks.SMOOTH_STONE);
        int roof = g + 5;
        for (int x = HX0; x <= HX1; x++) {
            for (int z = HZ0; z <= HZ1; z++) {
                if (!p.in(x, z)) continue;
                boolean edge = x == HX0 || x == HX1 || z == HZ0 || z == HZ1;
                p.set(x, g, z, edge ? base : floor);
                for (int y = g + 1; y < roof; y++) p.set(x, y, z, edge ? (y == g + 1 ? base : wall) : s(Blocks.AIR));
                p.set(x, roof, z, s(Blocks.GRAY_CONCRETE));
                if (edge) p.set(x, roof + 1, z, s(Blocks.SMOOTH_STONE_SLAB));
            }
        }
        // The door.
        set(p, HDOOR, g + 1, HZ1, s(Blocks.AIR));
        set(p, HDOOR, g + 2, HZ1, s(Blocks.AIR));
        // Steel, and standing open: it's meant to be locked.
        if (p.in(HDOOR, HZ1)) {
            BlockState d = s(Blocks.IRON_DOOR).with(net.minecraft.block.DoorBlock.FACING, Direction.SOUTH).with(net.minecraft.block.DoorBlock.OPEN, true);
            p.set(HDOOR, g + 1, HZ1, d.with(net.minecraft.block.DoorBlock.HALF, net.minecraft.block.enums.DoubleBlockHalf.LOWER));
            p.set(HDOOR, g + 2, HZ1, d.with(net.minecraft.block.DoorBlock.HALF, net.minecraft.block.enums.DoubleBlockHalf.UPPER));
        }
        // Windows: two on the yard side, one east.
        for (int x : new int[]{HX0 + 2, HX1 - 2}) set(p, x, g + 3, HZ1, s(Blocks.GLASS_PANE).with(PaneBlock.EAST, true).with(PaneBlock.WEST, true));
        set(p, HX1, g + 3, HZ0 + 3, s(Blocks.GLASS_PANE).with(PaneBlock.NORTH, true).with(PaneBlock.SOUTH, true));
        set(p, HX1, g + 3, HZ0 + 2, s(Blocks.GLASS_PANE).with(PaneBlock.NORTH, true).with(PaneBlock.SOUTH, true));
        // The switchboard: breakers low, meters over them.
        for (int x : PANELS) {
            set(p, x, g + 2, PANEL_Z, s(PowerBlocks.BREAKER_PANEL).with(PowerBlocks.FACING, Direction.SOUTH));
            set(p, x, g + 3, PANEL_Z, s(PowerBlocks.METER_PANEL).with(PowerBlocks.FACING, Direction.SOUTH));
            set(p, x, g + 1, PANEL_Z, s(Blocks.GRAY_CONCRETE));
        }
        // The desk under the east window, its chair, the log open on it; spares in drums; the light; the emergency lamp.
        set(p, HX1 - 1, g + 1, HZ0 + 2, s(Blocks.SPRUCE_SLAB).with(SlabBlock.TYPE, SlabType.TOP));
        set(p, HX1 - 1, g + 1, HZ0 + 3, s(Blocks.SPRUCE_SLAB).with(SlabBlock.TYPE, SlabType.TOP));
        set(p, HX1 - 2, g + 1, HZ0 + 3, s(Blocks.SPRUCE_STAIRS).with(StairsBlock.FACING, Direction.WEST));
        set(p, HX1 - 1, g + 2, HZ0 + 2, s(Blocks.LECTERN).with(net.minecraft.block.LecternBlock.FACING, Direction.WEST));
        set(p, HX0 + 1, g + 1, HZ1 - 1, s(Blocks.BARREL));
        set(p, HX0 + 1, g + 2, HZ1 - 1, s(Blocks.BARREL));
        set(p, HX0 + 4, g + 4, HZ0 + 3, s(Blocks.SEA_LANTERN));
        set(p, HX0 + 1, g + 3, HZ0 + 1, s(Blocks.REDSTONE_WALL_TORCH).with(WallTorchBlock.FACING, Direction.EAST));
        // Outside: a concrete hood over the door with a lamp under it, louvres in the west wall to let the switchgear's
        // heat out, the outdoor unit of the hut's air conditioner under them, and a pipe down from the roof.
        for (int x = HDOOR - 1; x <= HDOOR + 1; x++) set(p, x, g + 3, HZ1 + 1, s(Blocks.SMOOTH_STONE_SLAB).with(SlabBlock.TYPE, SlabType.TOP));
        set(p, HDOOR + 1, g + 2, HZ1 + 1, s(Blocks.LANTERN).with(net.minecraft.block.LanternBlock.HANGING, true));
        BlockState louvre = s(Blocks.DARK_OAK_TRAPDOOR).with(net.minecraft.block.TrapdoorBlock.OPEN, true).with(net.minecraft.block.TrapdoorBlock.FACING, Direction.WEST);
        for (int z = HZ0 + 2; z <= HZ0 + 4; z++) set(p, HX0 - 1, g + 3, z, louvre);
        set(p, HX0 - 1, g + 1, HZ0 + 3, com.kokuhaku.block.HouseBlocks.of(com.kokuhaku.block.HouseBlocks.AC_UNIT, Direction.WEST, 0));
        for (int y = g + 1; y <= g + 5; y++) {
            int part = y == g + 1 ? 2 : y == g + 5 ? 1 : 0;
            set(p, HX1 + 1, y, HZ1, com.kokuhaku.block.HouseBlocks.of(com.kokuhaku.block.HouseBlocks.DRAINPIPE, Direction.EAST, 1, part));
        }
    }

    // ------------------------------------------------------------------ the transformers

    /** A tank three long and two high on its concrete, radiators along both sides, bushings and the drum on top. */
    private void transformer(Country.Plot p, int x0, int which) {
        if (!p.overlaps(x0 - 1, TZ - 2, x0 + 3, TZ + 3)) return;
        for (int x = x0 - 1; x <= x0 + 3; x++) for (int z = TZ - 2; z <= TZ + 3; z++) set(p, x, g, z, s(Blocks.SMOOTH_STONE));
        for (int x = x0; x <= x0 + 2; x++) {
            for (int z = TZ; z <= TZ + 1; z++) {
                set(p, x, g + 1, z, s(Blocks.GRAY_CONCRETE));
                for (int y = g + 2; y <= g + 3; y++) {
                    boolean plate = y == g + 2 && x == x0 + 1 && z == TZ + 1;
                    set(p, x, y, z, plate ? s(PowerBlocks.TRANSFORMER_PLATE).with(PowerBlocks.FACING, Direction.SOUTH) : s(PowerBlocks.TRANSFORMER_TANK));
                }
            }
            set(p, x, g + 2, TZ - 1, s(PowerBlocks.RADIATOR).with(PowerBlocks.FACING, Direction.NORTH));
            set(p, x, g + 1, TZ - 1, s(Blocks.GRAY_CONCRETE));
            set(p, x, g + 4, TZ, s(PowerBlocks.BUSHING));
            set(p, x, g + 4, TZ + 1, s(PowerBlocks.CONSERVATOR).with(PowerBlocks.AXIS, Direction.Axis.X));
        }
        // The radiators on the south side, either side of the plate.
        set(p, x0, g + 2, TZ + 2, s(PowerBlocks.RADIATOR).with(PowerBlocks.FACING, Direction.SOUTH));
        set(p, x0 + 2, g + 2, TZ + 2, s(PowerBlocks.RADIATOR).with(PowerBlocks.FACING, Direction.SOUTH));
        set(p, x0, g + 1, TZ + 2, s(Blocks.GRAY_CONCRETE));
        set(p, x0 + 2, g + 1, TZ + 2, s(Blocks.GRAY_CONCRETE));
    }

    /** The fire wall between the two transformers. */
    private void firewall(Country.Plot p) {
        int x = (TX[0] + 2 + TX[1]) / 2;
        for (int z = TZ - 2; z <= TZ + 3; z++) for (int y = g + 1; y <= g + 5; y++) set(p, x, y, z, s(y == g + 5 ? Blocks.SMOOTH_STONE_SLAB : Blocks.LIGHT_GRAY_CONCRETE));
    }

    // ------------------------------------------------------------------ the line in

    /** Two gantries, one in the yard and one out past the fence, the line strung between on insulators; the bus below. */
    private void lineIn(Country.Plot p) {
        int top = g + 10, outTop = g + 11;
        for (int[] t : new int[][]{{GX0, GZ_IN, top}, {GX1, GZ_IN, top}, {GX0, GZ_OUT, outTop}, {GX1, GZ_OUT, outTop}}) {
            if (!p.in(t[0], t[1])) continue;
            p.set(t[0], g, t[1], s(Blocks.SMOOTH_STONE));
            for (int y = g + 1; y <= t[2]; y++) p.set(t[0], y, t[1], s(PowerBlocks.LATTICE));
        }
        for (int x = GX0 + 1; x < GX1; x++) {
            set(p, x, top, GZ_IN, s(PowerBlocks.LATTICE));
            set(p, x, outTop, GZ_OUT, s(PowerBlocks.LATTICE));
        }
        int[] phases = {GX0 + 2, (GX0 + GX1) / 2, GX1 - 2};
        for (int x : phases) {
            set(p, x, top - 1, GZ_IN, s(PowerBlocks.INSULATOR).with(PowerBlocks.HANGING, true));
            set(p, x, outTop - 1, GZ_OUT, s(PowerBlocks.INSULATOR).with(PowerBlocks.HANGING, true));
            // The span between the gantries, sagging.
            double a = top - 1 + 0.06, b = outTop - 1 + 0.06;
            int n = GZ_IN - GZ_OUT;
            for (int i = 1; i < n; i++) {
                double t0 = (i - 0.5) / n, t1 = (i + 0.5) / n;
                double h0 = a + (b - a) * t0 - 1.6 * 4 * t0 * (1 - t0), h1 = a + (b - a) * t1 - 1.6 * 4 * t1 * (1 - t1);
                int[] row = new int[1];
                // Along z the wire's model starts at its north end: the higher-z end is "end".
                BlockState w = StreetBlocks.Wire.sloped(Direction.Axis.Z, h1, h0, row);
                set(p, x, row[0], GZ_IN - i, w);
            }
        }
        // The bus: post insulators along it, the tube on top, out to the transformers' end.
        for (int x = TX[1] + 3; x <= GX1 - 1; x++) {
            if ((x - GX0) % 2 == 0) {
                set(p, x, g + 1, BUS_Z, s(PowerBlocks.INSULATOR));
                set(p, x, g, BUS_Z, s(Blocks.SMOOTH_STONE));
            }
            set(p, x, g + 3, BUS_Z, s(PowerBlocks.BUSBAR).with(PowerBlocks.AXIS, Direction.Axis.X));
        }
    }

    // ------------------------------------------------------------------ the breakers and the lights

    private void breakers(Country.Plot p) {
        for (int[] b : BREAKERS) {
            set(p, b[0], g + 1, b[1], s(Blocks.GRAY_CONCRETE));
            set(p, b[0], g + 2, b[1], s(PowerBlocks.BREAKER_CABINET).with(PowerBlocks.FACING, Direction.SOUTH));
            set(p, b[0] + 1, g, b[1], s(Blocks.SMOOTH_STONE));
            set(p, b[0] - 1, g, b[1], s(Blocks.SMOOTH_STONE));
        }
    }

    private void floods(Country.Plot p) {
        for (int[] f : FLOODS) {
            if (!p.in(f[0], f[1])) continue;
            for (int y = g + 1; y <= g + 5; y++) p.set(f[0], y, f[1], s(StreetBlocks.SIGNAL_POLE));
            p.set(f[0], g + 6, f[1], s(PowerBlocks.FLOODLIGHT).with(PowerBlocks.FACING, Direction.fromHorizontal(f[2])).with(LightBlocks.LEVEL, 15));
        }
    }

    /** What's been left: the padlock off the gate, a cable drum, a puddle where the gravel's sunk. */
    private void litter(Country.Plot p) {
        set(p, FX0 - 1, g + 1, GATE0 + 1, s(Blocks.CHAIN).with(net.minecraft.block.ChainBlock.AXIS, Direction.Axis.X));
        set(p, FX1 - 3, g + 1, FZ1 - 2, s(Blocks.SPRUCE_LOG).with(net.minecraft.block.PillarBlock.AXIS, Direction.Axis.X));
        set(p, FX1 - 4, g + 1, FZ1 - 2, s(Blocks.SPRUCE_LOG).with(net.minecraft.block.PillarBlock.AXIS, Direction.Axis.X));
        set(p, FX1 - 2, g + 1, FZ1 - 2, s(Blocks.STRIPPED_SPRUCE_WOOD));
        set(p, FX0 + 6, g + 1, FZ1 - 3, s(Blocks.CAULDRON));
    }
}
