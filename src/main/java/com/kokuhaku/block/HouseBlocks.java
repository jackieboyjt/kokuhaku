package com.kokuhaku.block;

import com.kokuhaku.Kokuhaku;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.ShapeContext;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.IntProperty;
import net.minecraft.state.property.Properties;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * The things on the outside of the town's houses, flats and shops, modelled box by box (their art and models come
 * from tools/house_art.py): the air conditioners' outdoor units, gas meters, nameplates with the intercom under them,
 * mailboxes, drainpipes, the little roofs over front doors, shop awnings, signboards and noren, roller shutters,
 * window grilles and flower boxes, washing and futons out on balcony poles, satellite dishes and TV aerials, the door
 * numbers and the mailbox wall of a block of flats, and kawara ridge tiles along the tops of roofs.
 *
 * Each faces out from the wall it's fixed to, its back against the wall. Almost all of it is up on the wall or
 * flat against it, and has no collision at all, so nobody walking past ever catches on it; the few things that stand
 * on the ground (an air conditioner, the mailbox wall, a shutter pulled down) are solid. None of it is opaque, so
 * none of it keeps the sky off the ground under it.
 */
public final class HouseBlocks {
    public static final net.minecraft.state.property.DirectionProperty FACING = Properties.HORIZONTAL_FACING;

    /** The outdoor unit of an air conditioner: on the ground against the wall (kind 0), or up on brackets (kind 1). */
    public static final Block AC_UNIT = register("ac_unit", Mounted.of(metal(), 2, true,
            boxes(1, 0, 9.4, 15, 11.6, 15.4, 13.2, 11.6, 13.4, 15.6, 16, 16),
            boxes(1, 3, 9.4, 15, 14.6, 15.4, 2.2, 0, 8.6, 13.8, 3, 16)));
    /** A gas meter on the wall, its pipes in from below and out at the top. */
    public static final Block GAS_METER = register("gas_meter", Mounted.of(metal(), 1, false, boxes(4.5, 0, 11.5, 11.5, 16, 16)));
    /** 表札: a family's name on a plate by the door, written top to bottom, with the intercom under it. Kind: which family. */
    public static final Block NAMEPLATE = register("nameplate", Mounted.of(metal(), 12, false, boxes(6, 0.6, 14.6, 10, 15.5, 16)));
    /** A mailbox on the wall by the door: stainless (0) or dark bronze (1). */
    public static final Block MAILBOX = register("mailbox", Mounted.of(metal(), 2, false, boxes(3, 3, 11, 13, 13, 16)));
    /** A drainpipe down a wall: kind is pale or dark, part the pipe (0), its top under the eaves (1) or its foot (2). */
    public static final Block DRAINPIPE = register("drainpipe", Mounted.of(metal(), 2, 3, false, boxes(5.2, 0, 10.8, 10.8, 16, 16)));
    /** The little roof over a front door: a flat concrete hood (0) or tiles on brackets (1). */
    public static final Block PORCH_ROOF = register("porch_roof", Mounted.of(wood(), 2, false, boxes(0, 0, 0.5, 16, 6, 16)));
    /** A shop's striped awning, in red, green, blue or brown. */
    public static final Block AWNING = register("awning", Mounted.of(cloth(), 4, false, boxes(0, 6.6, 0, 16, 16, 16)));
    /** A shop's signboard, three blocks wide, lit from inside: part is which third, shop which shop. */
    public static final Block SHOP_SIGN = register("shop_sign", Mounted.of(metal(), 16, 3, "shop", false, boxes(0, 0.6, 12.4, 16, 15.4, 16)));
    /** Noren over a doorway: そば, らーめん, 営業中, ゆ, 和菓子, 茶. */
    public static final Block NOREN = register("noren", Mounted.of(cloth(), 6, false, boxes(0, 3.5, 0.6, 16, 16, 1.6)));
    /** A roller shutter pulled down (0), its bottom slat with the handle (1), and the box it rolls up into (2). */
    public static final Block SHUTTER = register("shutter", new Shutter(metal()));
    /** Under or over a window: an aluminium grille (0), a flower box (1), a sill (2). */
    public static final Block WINDOW_BITS = register("window_bits", Mounted.of(metal(), 3, false, boxes(0, 0, 11.5, 16, 16, 16)));
    /** Washing on a pole across a balcony: two lots of clothes (0, 1) and two futons airing (2, 3). */
    public static final Block LAUNDRY = register("laundry", Mounted.of(cloth(), 4, false, boxes(0, 2, 6.4, 16, 15.6, 9.2)));
    /** A satellite dish on its arm (0), a TV aerial on its mast (1), and one standing on a half-block slab (2). */
    public static final Block AERIAL = register("aerial", Mounted.of(metal(), 3, false, boxes(0.5, 0, 1, 15.5, 16, 16)));
    /** A flat's number by its door. */
    public static final Block ROOM_PLATE = register("room_plate", Mounted.of(metal(), 16, false, boxes(5, 10, 15.2, 11, 13, 16)));
    /** The residents' mailboxes in the entrance of a block of flats, two rows of three; kind 1 for the floor above's. */
    public static final Block MAIL_BANK = register("mail_bank", Mounted.of(metal(), 2, true, boxes(0.5, 0, 8, 15.5, 15, 16)));
    /** Kawara ridge tiles along the top of a roof, laid along x or z, in grey, blue or brown. */
    public static final Block ROOF_RIDGE = register("roof_ridge", new Ridge(AbstractBlock.Settings.copy(Blocks.STONE).nonOpaque()));

    /**
     * Kawara: the tiled roof itself, laid in half-block steps down to the eaves. Facing is the way the slope runs down,
     * kind the colour (grey, blue, brown, as the ridge tiles), shape a half block (0), a whole one (1) or the eave course
     * with the tiles' round ends showing (2). Not opaque, so a roof put up over a building changes no light under it.
     */
    public static final Block KAWARA = register("kawara", new Kawara(AbstractBlock.Settings.copy(Blocks.STONE).nonOpaque().strength(1.5f)));

    /** Every block here that has lit faces drawn full bright by the client, by registry path. */
    public static final List<String> LIT_MODELS = List.of("shop_sign");
    /** Shop signs: how many shops there are, and which is which. */
    public static final int SHOPS = 16;
    public static final int RAMEN = 0, SOBA = 1, CLEANING = 2, PHARMACY = 3, BOOKS = 4, GROCER = 5, KISSA = 6, LIQUOR = 7, BARBER = 8, PHOTO = 9,
            LAUNDRETTE = 10, ESTATE = 11, FLORIST = 12, BENTO = 13, SWEETS = 14, MART = 15;
    /** Noren, by what they say. */
    public static final int NOREN_SOBA = 0, NOREN_RAMEN = 1, NOREN_OPEN = 2, NOREN_BATH = 3, NOREN_SWEETS = 4, NOREN_TEA = 5;

    private HouseBlocks() {
    }

    /** Forces the class to load so the blocks register during mod init. */
    public static void init() {
    }

    private static AbstractBlock.Settings metal() {
        return AbstractBlock.Settings.copy(Blocks.IRON_BARS).nonOpaque().strength(1.5f);
    }

    private static AbstractBlock.Settings wood() {
        return AbstractBlock.Settings.copy(Blocks.OAK_PLANKS).nonOpaque();
    }

    private static AbstractBlock.Settings cloth() {
        return AbstractBlock.Settings.copy(Blocks.WHITE_WOOL).nonOpaque();
    }

    private static Block register(String name, Block block) {
        return Registry.register(Registries.BLOCK, new Identifier(Kokuhaku.MOD_ID, name), block);
    }

    private static double[] boxes(double... v) {
        return v;
    }

    // ---------------------------------------------------------------- placing them

    /** One of these, facing out from its wall, of a kind. */
    public static BlockState of(Block block, Direction facing, int kind) {
        BlockState s = block.getDefaultState().with(FACING, facing);
        if (block instanceof Mounted m) s = s.with(m.kind, Math.max(0, Math.min(kind, m.kinds - 1)));
        else if (block instanceof Shutter) s = s.with(Shutter.KIND, kind);
        return s;
    }

    /** A block that comes in parts as well as kinds: a drainpipe's top or foot, a third of a shop sign. */
    public static BlockState of(Block block, Direction facing, int kind, int part) {
        BlockState s = of(block, facing, kind);
        if (block instanceof Mounted m && m.part != null) s = s.with(m.part, part);
        return s;
    }

    /** Ridge tiles in a colour; low, they sit down on a roof whose top is a half-block slab. */
    public static BlockState ridge(Direction.Axis axis, int colour, boolean low) {
        return ROOF_RIDGE.getDefaultState().with(Properties.HORIZONTAL_AXIS, axis).with(Ridge.KIND, colour + (low ? 3 : 0));
    }

    /** A piece of kawara roof sloping down towards facing. */
    public static BlockState kawara(Direction facing, int colour, int shape) {
        return KAWARA.getDefaultState().with(FACING, facing).with(Kawara.KIND, colour).with(Kawara.SHAPE, shape);
    }

    /** Anything of this class's, so the town's other passes can tell it from the map's own blocks. */
    public static boolean isHouseThing(BlockState s) {
        return s.getBlock() instanceof Mounted || s.getBlock() instanceof Shutter || s.getBlock() instanceof Ridge || s.getBlock() instanceof Kawara;
    }

    // ---------------------------------------------------------------- shapes

    private static Map<Direction, VoxelShape> turned(double[] boxes) {
        Map<Direction, VoxelShape> m = new EnumMap<>(Direction.class);
        for (Direction d : Direction.Type.HORIZONTAL) m.put(d, boxes == null ? VoxelShapes.empty() : StreetBlocks.shape(boxes, d));
        return m;
    }

    // ---------------------------------------------------------------- block classes

    /**
     * Fixed to a wall, facing out from it, in one of a number of kinds and perhaps parts. Solid ones collide with
     * their outline; the rest with nothing. Each kind may have its own outline, else they share the first.
     */
    public static class Mounted extends Block {
        /** Handed from the factory to appendProperties, which runs inside the constructor before any field is set. */
        private static IntProperty pendingKind, pendingPart;
        final IntProperty kind, part;
        final int kinds;
        private final boolean solid;
        private final java.util.List<Map<Direction, VoxelShape>> outlines = new java.util.ArrayList<>();

        static Mounted of(Settings settings, int kinds, boolean solid, double[]... outlines) {
            return of(settings, kinds, 0, "part", solid, outlines);
        }

        static Mounted of(Settings settings, int kinds, int parts, boolean solid, double[]... outlines) {
            return of(settings, kinds, parts, "part", solid, outlines);
        }

        /** For a sign the "kind" is called shop and the part part; for everything else they're kind and part. */
        static Mounted of(Settings settings, int kinds, int parts, String kindName, boolean solid, double[]... outlines) {
            boolean sign = kindName.equals("shop");
            pendingKind = IntProperty.of(sign ? "shop" : "kind", 0, Math.max(1, kinds - 1));
            pendingPart = parts > 1 ? IntProperty.of("part", 0, parts - 1) : null;
            Mounted m = new Mounted(settings, kinds, solid, outlines);
            pendingKind = pendingPart = null;
            return m;
        }

        Mounted(Settings settings, int kinds, boolean solid, double[]... outlines) {
            super(solid ? settings : settings.noCollision());
            this.kind = pendingKind;
            this.part = pendingPart;
            this.kinds = kinds;
            this.solid = solid;
            for (double[] o : outlines) this.outlines.add(turned(o));
            BlockState s = getStateManager().getDefaultState().with(FACING, Direction.NORTH).with(kind, 0);
            if (part != null) s = s.with(part, 0);
            setDefaultState(s);
        }

        @Override
        protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
            builder.add(FACING, pendingKind);
            if (pendingPart != null) builder.add(pendingPart);
        }

        private VoxelShape outline(BlockState state) {
            int k = Math.min(state.get(kind), outlines.size() - 1);
            return outlines.get(k).get(state.get(FACING));
        }

        @Override
        public VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
            return outline(state);
        }

        @Override
        public VoxelShape getCollisionShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
            return solid ? outline(state) : VoxelShapes.empty();
        }

        @Override
        public boolean isTransparent(BlockState state, BlockView world, BlockPos pos) {
            return true;
        }
    }

    /** A roller shutter: the shutter itself is a wall you can't get through; the box above it is out of reach. */
    public static class Shutter extends Block {
        public static final IntProperty KIND = IntProperty.of("kind", 0, 2);
        private final Map<Direction, VoxelShape> panel = turned(boxes(0, 0, 12.5, 16, 16, 14.5)), box = turned(boxes(0, 6, 10.5, 16, 16, 16));

        Shutter(Settings settings) {
            super(settings);
            setDefaultState(getStateManager().getDefaultState().with(FACING, Direction.NORTH).with(KIND, 0));
        }

        @Override
        protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
            builder.add(FACING, KIND);
        }

        @Override
        public VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
            return (state.get(KIND) == 2 ? box : panel).get(state.get(FACING));
        }

        @Override
        public VoxelShape getCollisionShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
            return state.get(KIND) == 2 ? VoxelShapes.empty() : panel.get(state.get(FACING));
        }

        @Override
        public boolean isTransparent(BlockState state, BlockView world, BlockPos pos) {
            return true;
        }
    }

    /** Ridge tiles: a low stack along the top of a roof. */
    public static class Ridge extends Block {
        public static final IntProperty KIND = IntProperty.of("kind", 0, 5);
        private static final VoxelShape ALONG_X = Block.createCuboidShape(0, 0, 3, 16, 8, 13), ALONG_Z = Block.createCuboidShape(3, 0, 0, 13, 8, 16);

        Ridge(Settings settings) {
            super(settings);
            setDefaultState(getStateManager().getDefaultState().with(Properties.HORIZONTAL_AXIS, Direction.Axis.X).with(KIND, 0));
        }

        @Override
        protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
            builder.add(Properties.HORIZONTAL_AXIS, KIND);
        }

        @Override
        public VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
            if (state.get(KIND) >= 3) return VoxelShapes.empty();
            return state.get(Properties.HORIZONTAL_AXIS) == Direction.Axis.X ? ALONG_X : ALONG_Z;
        }

        @Override
        public boolean isTransparent(BlockState state, BlockView world, BlockPos pos) {
            return true;
        }
    }

    public static class Kawara extends Block {
        public static final IntProperty KIND = IntProperty.of("kind", 0, 2), SHAPE = IntProperty.of("shape", 0, 2);
        private static final VoxelShape HALF = Block.createCuboidShape(0, 0, 0, 16, 8, 16);

        Kawara(Settings settings) {
            super(settings);
            setDefaultState(getStateManager().getDefaultState().with(FACING, Direction.NORTH).with(KIND, 0).with(SHAPE, 0));
        }

        @Override
        protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
            builder.add(FACING, KIND, SHAPE);
        }

        @Override
        public VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
            return state.get(SHAPE) == 1 ? VoxelShapes.fullCube() : HALF;
        }

        @Override
        public boolean isTransparent(BlockState state, BlockView world, BlockPos pos) {
            return true;
        }
    }
}
