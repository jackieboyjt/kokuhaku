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
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.state.property.EnumProperty;
import net.minecraft.state.property.IntProperty;
import net.minecraft.state.property.Properties;
import net.minecraft.util.Identifier;
import net.minecraft.util.StringIdentifiable;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import net.minecraft.world.WorldAccess;

import java.util.EnumMap;
import java.util.Map;

/**
 * The street furniture of a Japanese town, modelled properly: car signals on their arms and pedestrian signals with the
 * standing and walking figures, concrete telephone poles with crossarms and transformers and the wires between them,
 * orange curve mirrors, street lamps, guardrails, bollards, road signs, bus stops, and level crossings with their gates
 * and flashing lights. The signals' lamps are blockstates, so whatever runs the lights just sets them.
 *
 * Everything that stands on the pavement is a thin pole to anyone walking: its collision is the pole and nothing more,
 * so routes find their way round it the way they would round a lamp post. Whatever is up out of reach (heads, arms,
 * wires) has the shape you'd expect to click, and the wires and a lowered gate's arm have none at all.
 */
public final class StreetBlocks {
    // ---------------------------------------------------------------- properties

    public enum Light implements StringIdentifiable {
        OFF, GREEN, YELLOW, RED;

        @Override
        public String asString() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    public enum Walk implements StringIdentifiable {
        OFF, STOP, GO;

        @Override
        public String asString() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    public enum Flash implements StringIdentifiable {
        OFF, LEFT, RIGHT;

        @Override
        public String asString() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    public enum Part implements StringIdentifiable {
        BASE, BAND, BOLTS, TOP;

        @Override
        public String asString() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    public enum Sign {
        STOP, NO_ENTRY, SPEED_LIMIT, CROSSING
    }

    public static final EnumProperty<Light> LIGHT = EnumProperty.of("light", Light.class);
    public static final EnumProperty<Walk> WALK = EnumProperty.of("walk", Walk.class);
    public static final EnumProperty<Flash> FLASH = EnumProperty.of("flash", Flash.class);
    public static final EnumProperty<Part> PART = EnumProperty.of("part", Part.class);
    public static final BooleanProperty DOUBLE = BooleanProperty.of("double");
    public static final BooleanProperty ANGLED = BooleanProperty.of("angled");
    public static final BooleanProperty STRIPED = BooleanProperty.of("striped");
    public static final BooleanProperty DOWN = BooleanProperty.of("down");
    /** A sign clamped to a signal post rather than on its own thin pole. */
    public static final BooleanProperty POST = BooleanProperty.of("post");
    public static final BooleanProperty LIT = Properties.LIT;
    /** A wire's height at its north end (east end, along x) in 2px steps from 1px, and how it slopes: 3 is level. */
    public static final IntProperty LEVEL = IntProperty.of("level", 0, 7), TILT = IntProperty.of("tilt", 0, 6);
    public static final net.minecraft.state.property.DirectionProperty FACING = Properties.HORIZONTAL_FACING;
    public static final EnumProperty<Direction.Axis> AXIS = Properties.HORIZONTAL_AXIS;

    // ---------------------------------------------------------------- shapes, drawn facing north

    private static final double[] POLE = {6, 0, 6, 10, 16, 10};
    private static final double[] THIN_POLE = {7, 0, 7, 9, 16, 9};

    // ---------------------------------------------------------------- the blocks

    /** Grey steel: the posts the signals and lamps stand on. */
    public static final Block SIGNAL_POLE = register("signal_pole", new Furniture(metal(), POLE, POLE));
    /** The top of a signal post, with the arm's root and a strut. Faces the way the arm goes. */
    public static final Block SIGNAL_POLE_TOP = register("signal_pole_top", new Facing(metal(), POLE, new double[]{6, 0, 6, 10, 13, 10, 7, 10, 0, 9, 12, 6}));
    /** The arm out over the road. */
    public static final Block SIGNAL_ARM = register("signal_arm", new AxisFurniture(metal(), new double[]{7, 10, 0, 9, 12, 16}, false));
    /** A post with the push-button box on it, the side towards the crossing. */
    public static final Block SIGNAL_BUTTON = register("signal_button", new Facing(metal(), POLE, new double[]{6, 0, 6, 10, 16, 10, 5.5, 5, 3.5, 10.5, 12, 6}));
    /** The horizontal three-lamp head, blue-green, yellow and red, hung from the end of the arm. Double: lamps both ways. */
    public static final Block CAR_SIGNAL = register("car_signal", new CarSignal(metal().luminance(s -> s.get(LIGHT) == Light.OFF ? 0 : 10)));
    /** The pedestrian head: the red standing figure over the blue-green walking one, on its post. */
    public static final Block PED_SIGNAL = register("ped_signal", new PedSignal(metal().luminance(s -> s.get(WALK) == Walk.OFF ? 0 : 6)));

    /** A concrete telephone pole: plain at the foot, the yellow-and-black band, step bolts higher up, and the cap. */
    public static final Block UTILITY_POLE = register("utility_pole", new UtilityPole(concrete()));
    /** The pole where the crossarm crosses it, with the insulators the wires sit on. */
    public static final Block UTILITY_POLE_ARM = register("utility_pole_arm", new AxisFurniture(concrete(), new double[]{5, 0, 5, 11, 16, 11, 0, 9, 7, 16, 11, 9}, true));
    /** The pole with a transformer can hung on one side. */
    public static final Block POLE_TRANSFORMER = register("pole_transformer", new Facing(concrete(), new double[]{5, 0, 5, 11, 16, 11}, new double[]{5, 0, 5, 11, 16, 11, 3, 1, 0, 13, 14, 5}));
    /** A length of wire at any of eight heights in the block and sloping up to 6px across it, so a span sags smoothly. */
    public static final Block POWER_WIRE = register("power_wire", new Wire(AbstractBlock.Settings.copy(Blocks.IRON_BARS).noCollision().nonOpaque().strength(0.2f)));

    /** The orange post of a curve mirror. */
    public static final Block MIRROR_POLE = register("mirror_pole", new Furniture(metal(), THIN_POLE, THIN_POLE));
    /** The round convex mirror with its hood, on top of its post; angled, it looks across a corner. */
    public static final Block CURVE_MIRROR = register("curve_mirror", new CurveMirror(metal()));

    /** A street lamp's head, with its LED panel underneath, on top of a signal post. */
    public static final Block STREET_LAMP = register("street_lamp", new StreetLamp(metal().luminance(s -> s.get(LIT) ? 15 : 0)));
    /** White steel guardrail, a post in each block. */
    public static final Block GUARDRAIL = register("guardrail", new AxisFurniture(metal(), new double[]{0, 0, 7, 16, 16, 10.5}, true, new double[]{0, 6, 7, 16, 11, 8, 7, 0, 8, 9, 10.5, 10.5}));
    /** A white bollard with red reflector bands. */
    public static final Block BOLLARD = register("bollard", new Furniture(metal(), new double[]{6, 0, 6, 10, 16, 10}, new double[]{6, 0, 6, 10, 13, 10}));

    /** The thin pole a road sign stands on. */
    public static final Block SIGN_POLE = register("sign_pole", new Furniture(metal(), THIN_POLE, THIN_POLE));
    /** 止まれ: the red inverted triangle. */
    public static final Block SIGN_STOP = register("sign_stop", new SignBlock(metal().nonOpaque()));
    /** No entry for vehicles: red disc, white bar. */
    public static final Block SIGN_NO_ENTRY = register("sign_no_entry", new SignBlock(metal().nonOpaque()));
    /** Speed limit 40. */
    public static final Block SIGN_SPEED_LIMIT = register("sign_speed_limit", new SignBlock(metal().nonOpaque()));
    /** Pedestrian crossing: blue square, white triangle, someone walking over the stripes. */
    public static final Block SIGN_CROSSING = register("sign_crossing", new SignBlock(metal().nonOpaque()));
    /** A bus stop: concrete foot, timetable, and the round sign on top. Two blocks tall. */
    public static final Block BUS_STOP = register("bus_stop", new Facing(metal().nonOpaque(), new double[]{7, 0, 7, 9, 24, 9}, new double[]{4.5, 0, 4.5, 11.5, 32, 11.5}));

    /** A level crossing's post: striped low down, plain above. */
    public static final Block CROSSING_POLE = register("crossing_pole", new CrossingPole(metal()));
    /** The crossbuck and the two red lamps that flash in turn, facing both ways down the road. */
    public static final Block CROSSING_SIGNAL = register("crossing_signal", new CrossingSignal(metal().luminance(s -> s.get(FLASH) == Flash.OFF ? 0 : 10)));
    /** The gate's machine, with its arm up or down. When it's down the rest of the arm is crossing_gate_arm. */
    public static final Block CROSSING_GATE = register("crossing_gate", new CrossingGate(metal()));
    /** A length of lowered gate arm. Nobody's stopped by it: it's a warning, not a wall. */
    public static final Block CROSSING_GATE_ARM = register("crossing_gate_arm", new Facing(metal().noCollision(), null, new double[]{6.5, 0, 0, 8.5, 1, 16}));

    /** Blocks whose textures have cut-out edges. */
    public static final Block[] CUTOUT = {SIGN_STOP, SIGN_NO_ENTRY, SIGN_SPEED_LIMIT, SIGN_CROSSING, BUS_STOP};

    private StreetBlocks() {
    }

    /** Forces the class to load so the blocks register during mod init. */
    public static void init() {
    }

    private static AbstractBlock.Settings metal() {
        return AbstractBlock.Settings.copy(Blocks.IRON_BARS).nonOpaque().strength(2f);
    }

    private static AbstractBlock.Settings concrete() {
        return AbstractBlock.Settings.copy(Blocks.STONE).nonOpaque();
    }

    private static Block register(String name, Block block) {
        return Registry.register(Registries.BLOCK, new Identifier(Kokuhaku.MOD_ID, name), block);
    }

    public static BlockState sign(Sign sign, Direction facing) {
        Block b = switch (sign) {
            case STOP -> SIGN_STOP;
            case NO_ENTRY -> SIGN_NO_ENTRY;
            case SPEED_LIMIT -> SIGN_SPEED_LIMIT;
            case CROSSING -> SIGN_CROSSING;
        };
        return b.getDefaultState().with(FACING, facing);
    }

    // ---------------------------------------------------------------- placing them

    /** Wherever the blocks are going: a world, or a builder that writes into chunks. */
    @FunctionalInterface
    public interface Setter {
        void set(BlockPos pos, BlockState state);
    }

    public static Setter into(WorldAccess world) {
        return (pos, state) -> world.setBlockState(pos, state, Block.NOTIFY_LISTENERS | Block.FORCE_STATE);
    }

    /**
     * A curve mirror on its post, standing on the ground at foot (the first block above it), looking the way facing
     * says; angled turns it 45 degrees anticlockwise seen from above (facing north, it looks north-west), to look
     * across a corner. Three blocks tall.
     */
    public static void placeCurveMirror(Setter set, BlockPos foot, Direction facing, boolean angled) {
        set.set(foot, MIRROR_POLE.getDefaultState());
        set.set(foot.up(), MIRROR_POLE.getDefaultState());
        set.set(foot.up(2), CURVE_MIRROR.getDefaultState().with(FACING, facing).with(ANGLED, angled));
    }

    /** A road sign on its pole, facing the traffic it's for. Three blocks tall. */
    public static void placeSign(Setter set, BlockPos foot, Sign sign, Direction facing) {
        set.set(foot, SIGN_POLE.getDefaultState());
        set.set(foot.up(), SIGN_POLE.getDefaultState());
        set.set(foot.up(2), sign(sign, facing));
    }

    /** A street lamp, its head reaching out the way facing says. Five blocks tall. */
    public static void placeStreetLamp(Setter set, BlockPos foot, Direction facing) {
        for (int i = 0; i < 4; i++) set.set(foot.up(i), SIGNAL_POLE.getDefaultState());
        set.set(foot.up(4), STREET_LAMP.getDefaultState().with(FACING, facing).with(LIT, true));
    }

    /** A run of guardrail from one block to another, in a straight line along x or z. */
    public static void placeGuardrail(Setter set, BlockPos from, BlockPos to) {
        Direction.Axis axis = from.getX() != to.getX() ? Direction.Axis.X : Direction.Axis.Z;
        int n = Math.max(Math.abs(to.getX() - from.getX()), Math.abs(to.getZ() - from.getZ()));
        int sx = Integer.signum(to.getX() - from.getX()), sz = Integer.signum(to.getZ() - from.getZ());
        for (int i = 0; i <= n; i++) set.set(from.add(sx * i, 0, sz * i), GUARDRAIL.getDefaultState().with(AXIS, axis));
    }

    /** A bus stop sign, the timetable facing the road. */
    public static void placeBusStop(Setter set, BlockPos foot, Direction facing) {
        set.set(foot, BUS_STOP.getDefaultState().with(FACING, facing));
    }

    public static void placeBollard(Setter set, BlockPos foot) {
        set.set(foot, BOLLARD.getDefaultState());
    }

    /** A piece of a crossing's signal post: the post, its arm, the heads, the sign on it. */
    public static boolean isSignal(BlockState s) {
        return s.isOf(SIGNAL_POLE) || s.isOf(SIGNAL_POLE_TOP) || s.isOf(SIGNAL_ARM) || s.isOf(SIGNAL_BUTTON) || s.isOf(CAR_SIGNAL) || s.isOf(PED_SIGNAL) || s.isOf(SIGN_CROSSING);
    }

    /** A piece of a level crossing: a post, its lamps, a gate or a length of its arm. */
    public static boolean isLevelCrossing(BlockState s) {
        return s.isOf(CROSSING_POLE) || s.isOf(CROSSING_SIGNAL) || s.isOf(CROSSING_GATE) || s.isOf(CROSSING_GATE_ARM);
    }

    /** True for anything here that stands at the kerb and wants room round it. */
    public static boolean isStreetFurniture(BlockState state) {
        return state.getBlock() instanceof Furniture || state.getBlock() instanceof Facing || state.getBlock() instanceof AxisFurniture;
    }

    // ---------------------------------------------------------------- shape helpers

    /** Boxes in pixels, six numbers each, turned from facing north to facing the given way. */
    static VoxelShape shape(double[] boxes, Direction facing) {
        VoxelShape out = VoxelShapes.empty();
        for (int i = 0; i + 5 < boxes.length; i += 6) {
            double x0 = boxes[i], y0 = boxes[i + 1], z0 = boxes[i + 2], x1 = boxes[i + 3], y1 = boxes[i + 4], z1 = boxes[i + 5];
            double ax, az, bx, bz;
            switch (facing) {
                case EAST -> { ax = 16 - z1; bx = 16 - z0; az = x0; bz = x1; }
                case SOUTH -> { ax = 16 - x1; bx = 16 - x0; az = 16 - z1; bz = 16 - z0; }
                case WEST -> { ax = z0; bx = z1; az = 16 - x1; bz = 16 - x0; }
                default -> { ax = x0; bx = x1; az = z0; bz = z1; }
            }
            ax = Math.max(0, ax);
            az = Math.max(0, az);
            bx = Math.min(16, bx);
            bz = Math.min(16, bz);
            if (bx <= ax || bz <= az) continue;
            out = VoxelShapes.union(out, Block.createCuboidShape(ax, y0, az, bx, Math.min(y1, 32), bz));
        }
        return out;
    }

    private static Map<Direction, VoxelShape> allFacings(double[] boxes) {
        Map<Direction, VoxelShape> m = new EnumMap<>(Direction.class);
        for (Direction d : Direction.Type.HORIZONTAL) m.put(d, boxes == null ? VoxelShapes.empty() : shape(boxes, d));
        return m;
    }

    // ---------------------------------------------------------------- block classes

    /** No properties: a pole or a bollard. */
    public static class Furniture extends Block {
        private final VoxelShape collision, outline;

        Furniture(Settings settings, double[] collision, double[] outline) {
            super(settings);
            this.collision = shape(collision, Direction.NORTH);
            this.outline = shape(outline, Direction.NORTH);
        }

        @Override
        public VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
            return outline;
        }

        @Override
        public VoxelShape getCollisionShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
            return collision;
        }
    }

    /** Turned to face one way. Collision is only the pole, if there is one; the outline is all of it. */
    public static class Facing extends Block {
        private final Map<Direction, VoxelShape> collision, outline;

        Facing(Settings settings, double[] collision, double[] outline) {
            super(settings);
            this.collision = allFacings(collision);
            this.outline = allFacings(outline);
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

    /** Laid along x or z: an arm, a crossarm, a guardrail. */
    public static class AxisFurniture extends Block {
        private final VoxelShape alongX, alongZ, outX, outZ;

        AxisFurniture(Settings settings, double[] boxes, boolean drawnAlongX) {
            this(settings, boxes, drawnAlongX, boxes);
        }

        /** Boxes are as the model is drawn: along z, or along x if drawnAlongX. */
        AxisFurniture(Settings settings, double[] collision, boolean drawnAlongX, double[] outline) {
            super(settings);
            Direction native_ = drawnAlongX ? Direction.EAST : Direction.NORTH;
            // Drawn along x and turned a quarter: along z. shape() turns from north, so from x it's a quarter less.
            VoxelShape c0 = shape(collision, Direction.NORTH), c1 = shape(collision, Direction.EAST);
            VoxelShape o0 = shape(outline, Direction.NORTH), o1 = shape(outline, Direction.EAST);
            if (native_ == Direction.EAST) {
                alongX = c0;
                alongZ = c1;
                outX = o0;
                outZ = o1;
            } else {
                alongZ = c0;
                alongX = c1;
                outZ = o0;
                outX = o1;
            }
            setDefaultState(getStateManager().getDefaultState().with(AXIS, Direction.Axis.X));
        }

        @Override
        protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
            builder.add(AXIS);
        }

        @Override
        public VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
            return state.get(AXIS) == Direction.Axis.X ? outX : outZ;
        }

        @Override
        public VoxelShape getCollisionShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
            return state.get(AXIS) == Direction.Axis.X ? alongX : alongZ;
        }
    }

    static class SignBlock extends Facing {
        private static final double[] PLATE = {7, 0, 7, 9, 16, 9, 1.5, 2, 6, 14.5, 15, 7.5}, ON_POST = {6, 0, 6, 10, 16, 10, 1.5, 2, 4.5, 14.5, 15, 6};
        private final Map<Direction, VoxelShape> postCollision = allFacings(POLE), postOutline = allFacings(ON_POST);

        SignBlock(Settings settings) {
            super(settings, THIN_POLE, PLATE);
            setDefaultState(getDefaultState().with(POST, false));
        }

        @Override
        protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
            builder.add(FACING, POST);
        }

        @Override
        public VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
            return state.get(POST) ? postOutline.get(state.get(FACING)) : super.getOutlineShape(state, world, pos, context);
        }

        @Override
        public VoxelShape getCollisionShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
            return state.get(POST) ? postCollision.get(state.get(FACING)) : super.getCollisionShape(state, world, pos, context);
        }
    }

    static class CarSignal extends Facing {
        CarSignal(Settings settings) {
            super(settings, new double[]{0, 10, 7, 16, 12, 9}, new double[]{0, 1, 6, 16, 12, 10});
            setDefaultState(getDefaultState().with(LIGHT, Light.OFF).with(DOUBLE, false));
        }

        @Override
        protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
            builder.add(FACING, LIGHT, DOUBLE);
        }
    }

    static class PedSignal extends Facing {
        PedSignal(Settings settings) {
            super(settings, POLE, new double[]{6, 0, 6, 10, 16, 10, 4.5, 0, 0, 11.5, 16, 6});
            setDefaultState(getDefaultState().with(WALK, Walk.STOP));
        }

        @Override
        protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
            builder.add(FACING, WALK);
        }
    }

    static class CurveMirror extends Facing {
        CurveMirror(Settings settings) {
            super(settings, new double[]{7, 0, 7, 9, 9, 9}, new double[]{1.5, 1.5, 2.5, 14.5, 15, 9});
            setDefaultState(getDefaultState().with(ANGLED, false));
        }

        @Override
        protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
            builder.add(FACING, ANGLED);
        }
    }

    static class StreetLamp extends Facing {
        StreetLamp(Settings settings) {
            super(settings, new double[]{6, 0, 6, 10, 11, 10}, new double[]{6, 0, 6, 10, 11.5, 10, 4.5, 9, 0, 11.5, 11.75, 6});
            setDefaultState(getDefaultState().with(LIT, true));
        }

        @Override
        protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
            builder.add(FACING, LIT);
        }
    }

    static class CrossingSignal extends Facing {
        CrossingSignal(Settings settings) {
            super(settings, new double[]{6.5, 0, 6.5, 9.5, 16, 9.5}, new double[]{0, 0, 4.5, 16, 16, 11});
            setDefaultState(getDefaultState().with(FLASH, Flash.OFF));
        }

        @Override
        protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
            builder.add(FACING, FLASH);
        }
    }

    static class CrossingGate extends Facing {
        CrossingGate(Settings settings) {
            super(settings, new double[]{8, 0, 4, 14.5, 14, 12}, new double[]{6.5, 0, 4, 14.5, 16, 12});
            setDefaultState(getDefaultState().with(DOWN, false));
        }

        @Override
        protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
            builder.add(FACING, DOWN);
        }
    }

    static class UtilityPole extends Furniture {
        UtilityPole(Settings settings) {
            super(settings, new double[]{5, 0, 5, 11, 16, 11}, new double[]{5, 0, 5, 11, 16, 11});
            setDefaultState(getStateManager().getDefaultState().with(PART, Part.BASE));
        }

        @Override
        protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
            builder.add(PART);
        }
    }

    static class CrossingPole extends Furniture {
        CrossingPole(Settings settings) {
            super(settings, new double[]{6.5, 0, 6.5, 9.5, 16, 9.5}, new double[]{6.5, 0, 6.5, 9.5, 16, 9.5});
            setDefaultState(getStateManager().getDefaultState().with(STRIPED, true));
        }

        @Override
        protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
            builder.add(STRIPED);
        }
    }

    public static class Wire extends Block {
        Wire(Settings settings) {
            super(settings);
            setDefaultState(getStateManager().getDefaultState().with(AXIS, Direction.Axis.X).with(LEVEL, 7).with(TILT, 3));
        }

        @Override
        protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
            builder.add(AXIS, LEVEL, TILT);
        }

        @Override
        public VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
            double a = 1 + 2 * state.get(LEVEL), b = a + 2 * (state.get(TILT) - 3);
            double lo = Math.max(0, Math.min(a, b) - 1), hi = Math.min(16, Math.max(a, b) + 1);
            if (hi <= lo) return VoxelShapes.empty();
            return state.get(AXIS) == Direction.Axis.X ? Block.createCuboidShape(0, lo, 7, 16, hi, 9) : Block.createCuboidShape(7, lo, 0, 9, hi, 16);
        }

        /**
         * A wire whose line is at startHeight at its model's start and endHeight at its end, in blocks; returns the
         * block row it belongs in through row[0]. The start is the north end along z and the east end along x.
         */
        public static BlockState sloped(Direction.Axis axis, double startHeight, double endHeight, int[] row) {
            int r = (int) Math.floor((startHeight + endHeight) / 2);
            double s = (startHeight - r) * 16, e = (endHeight - r) * 16;
            int level = (int) Math.max(0, Math.min(7, Math.round((s - 1) / 2)));
            int tilt = (int) Math.max(-3, Math.min(3, Math.round((e - (1 + 2 * level)) / 2)));
            row[0] = r;
            return POWER_WIRE.getDefaultState().with(AXIS, axis).with(LEVEL, level).with(TILT, tilt + 3);
        }
    }
}
