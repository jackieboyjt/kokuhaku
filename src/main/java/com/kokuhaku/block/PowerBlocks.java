package com.kokuhaku.block;

import com.kokuhaku.Kokuhaku;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.HorizontalFacingBlock;
import net.minecraft.block.PaneBlock;
import net.minecraft.block.ShapeContext;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.state.property.DirectionProperty;
import net.minecraft.state.property.EnumProperty;
import net.minecraft.state.property.Properties;
import net.minecraft.util.Identifier;
import net.minecraft.util.StringIdentifiable;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;

import java.util.EnumMap;
import java.util.Map;

/**
 * The substation's kit, modelled from tools/power_art.py: the transformers (tank, nameplate, radiators, bushings,
 * the conservator drum), the post insulators and busbars and the strings hung from the gantries, the galvanised
 * lattice the gantries are built of, the chain-link fence with its signs, the outdoor breaker cabinets, the
 * switchboard and its meters in the control hut, and the floodlights over the yard.
 */
public final class PowerBlocks {
    public static final BooleanProperty TRIPPED = BooleanProperty.of("tripped"), ON = BooleanProperty.of("on"), HANGING = Properties.HANGING;
    public static final DirectionProperty FACING = Properties.HORIZONTAL_FACING;
    public static final EnumProperty<Direction.Axis> AXIS = Properties.HORIZONTAL_AXIS;

    /** Which sign is wired to a length of fence. */
    public enum Sign implements StringIdentifiable {
        NONE, DANGER, NAME, KEEPOUT;

        @Override
        public String asString() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    public static final EnumProperty<Sign> SIGN = EnumProperty.of("sign", Sign.class);
    public static final DirectionProperty SIGN_FACING = DirectionProperty.of("sign_facing", Direction.Type.HORIZONTAL);

    public static final Block TRANSFORMER_TANK = register("transformer_tank", new Block(steel()));
    public static final Block TRANSFORMER_PLATE = register("transformer_plate", new Turned(steel(), new double[]{0, 0, 0, 16, 16, 16}, new double[]{0, 0, 0, 16, 16, 16}));
    /** A bank of cooling fins, its back to the tank. Nearly two blocks tall. */
    public static final Block RADIATOR = register("radiator", new Turned(steel().nonOpaque(), new double[]{0.5, 0, 1, 15.5, 16, 16}, new double[]{0.5, 0, 1, 15.5, 16, 16}));
    public static final Block BUSHING = register("bushing", new Shaped(steel().nonOpaque(), new double[]{4.5, 0, 4.5, 11.5, 16, 11.5}));
    public static final Block CONSERVATOR = register("conservator", new Laid(steel().nonOpaque(), new double[]{0, 4, 4, 16, 14, 12}));
    public static final Block INSULATOR = register("insulator", new Insulator(steel().nonOpaque()));
    public static final Block BUSBAR = register("busbar", new Laid(steel().nonOpaque().noCollision(), new double[]{0, 0, 7, 16, 2, 9}));
    /** Galvanised lattice: the gantries' towers and beams. */
    public static final Block LATTICE = register("lattice", new Block(steel().nonOpaque()));
    /** Chain-link, and the top course with the barbed wire on it. Either can have a sign wired to it. */
    public static final Block CHAINLINK = register("chainlink", new Chainlink(AbstractBlock.Settings.copy(Blocks.IRON_BARS)));
    public static final Block CHAINLINK_TOP = register("chainlink_top", new Chainlink(AbstractBlock.Settings.copy(Blocks.IRON_BARS)));
    /** A breaker out in the yard, one to each transformer, on a plinth. Tripped, the handle's down. */
    public static final Block BREAKER_CABINET = register("breaker_cabinet", new Cabinet(steel().nonOpaque()));
    /** The switchboard in the hut, its breakers and the main lever; and the meters over it. */
    public static final Block BREAKER_PANEL = register("breaker_panel", new Panel(steel().nonOpaque()));
    public static final Block METER_PANEL = register("meter_panel", new Panel(steel().nonOpaque()));
    /** A floodlight on its pole, lit to its level. */
    public static final Block FLOODLIGHT = register("floodlight", new Floodlight(steel().nonOpaque().luminance(s -> s.get(LightBlocks.LEVEL))));

    private PowerBlocks() {
    }

    /** Forces the class to load so the blocks register during mod init. */
    public static void init() {
    }

    private static AbstractBlock.Settings steel() {
        return AbstractBlock.Settings.copy(Blocks.IRON_BLOCK).strength(2f);
    }

    private static Block register(String name, Block block) {
        return Registry.register(Registries.BLOCK, new Identifier(Kokuhaku.MOD_ID, name), block);
    }

    /** Blocks drawn with see-through parts. */
    public static final Block[] CUTOUT = {LATTICE, CHAINLINK, CHAINLINK_TOP, RADIATOR, BUSHING, INSULATOR, BREAKER_CABINET, FLOODLIGHT};

    // ------------------------------------------------------------------ the blocks

    private static Map<Direction, VoxelShape> turned(double[] box) {
        Map<Direction, VoxelShape> m = new EnumMap<>(Direction.class);
        for (Direction d : Direction.Type.HORIZONTAL) m.put(d, StreetBlocks.shape(box, d));
        return m;
    }

    /** One shape, whichever way. */
    public static class Shaped extends Block {
        private final VoxelShape shape;

        Shaped(Settings settings, double[] box) {
            super(settings);
            shape = StreetBlocks.shape(box, Direction.NORTH);
        }

        @Override
        public VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
            return shape;
        }
    }

    /** Turned to face one way, its shape drawn facing north. */
    public static class Turned extends HorizontalFacingBlock {
        private final Map<Direction, VoxelShape> outline, collision;

        Turned(Settings settings, double[] outline, double[] collision) {
            super(settings);
            this.outline = turned(outline);
            this.collision = turned(collision);
            setDefaultState(getStateManager().getDefaultState().with(FACING, Direction.NORTH));
        }

        @Override
        protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
            builder.add(FACING);
        }

        @Override
        public VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
            return outline.get(state.get(FACING));
        }

        @Override
        public VoxelShape getCollisionShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
            return collision.get(state.get(FACING));
        }
    }

    /** Laid along x or z, drawn along x. */
    public static class Laid extends Block {
        private final VoxelShape alongX, alongZ;

        Laid(Settings settings, double[] box) {
            super(settings);
            alongX = StreetBlocks.shape(box, Direction.NORTH);
            alongZ = StreetBlocks.shape(box, Direction.EAST);
            setDefaultState(getStateManager().getDefaultState().with(AXIS, Direction.Axis.X));
        }

        @Override
        protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
            builder.add(AXIS);
        }

        @Override
        public VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
            return state.get(AXIS) == Direction.Axis.X ? alongX : alongZ;
        }
    }

    public static class Insulator extends Block {
        private static final VoxelShape STAND = Block.createCuboidShape(5, 0, 5, 11, 16, 11), STRING = Block.createCuboidShape(5.4, 0, 5.4, 10.6, 16, 10.6);

        Insulator(Settings settings) {
            super(settings);
            setDefaultState(getStateManager().getDefaultState().with(HANGING, false));
        }

        @Override
        protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
            builder.add(HANGING);
        }

        @Override
        public VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
            return state.get(HANGING) ? STRING : STAND;
        }
    }

    public static class Chainlink extends PaneBlock {
        Chainlink(Settings settings) {
            super(settings);
            setDefaultState(getDefaultState().with(SIGN, Sign.NONE).with(SIGN_FACING, Direction.NORTH));
        }

        @Override
        protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
            super.appendProperties(builder);
            builder.add(SIGN, SIGN_FACING);
        }
    }

    public static class Cabinet extends Turned {
        Cabinet(Settings settings) {
            super(settings, new double[]{0.5, 0, 1, 15.5, 16, 15.5}, new double[]{1, 0, 4, 15, 16, 15});
            setDefaultState(getDefaultState().with(TRIPPED, false));
        }

        @Override
        protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
            builder.add(FACING, TRIPPED);
        }
    }

    /** On the wall, its back against it, its front to the room. */
    public static class Panel extends Turned {
        Panel(Settings settings) {
            super(settings, new double[]{0, 0, 10, 16, 16, 16}, new double[]{0, 0, 12, 16, 16, 16});
            setDefaultState(getDefaultState().with(ON, true));
        }

        @Override
        protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
            builder.add(FACING, ON);
        }
    }

    public static class Floodlight extends Turned {
        Floodlight(Settings settings) {
            super(settings, new double[]{2, 0, 2, 14, 14, 13}, new double[]{6, 0, 6, 10, 4, 10});
            setDefaultState(getDefaultState().with(LightBlocks.LEVEL, 15));
        }

        @Override
        protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
            builder.add(FACING, LightBlocks.LEVEL);
        }

        @Override
        public VoxelShape getCollisionShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
            return VoxelShapes.empty();
        }
    }
}
