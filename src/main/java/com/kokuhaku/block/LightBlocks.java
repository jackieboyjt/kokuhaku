package com.kokuhaku.block;

import com.kokuhaku.Kokuhaku;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.HorizontalFacingBlock;
import net.minecraft.block.LanternBlock;
import net.minecraft.block.RedstoneLampBlock;
import net.minecraft.block.ShapeContext;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.state.property.IntProperty;
import net.minecraft.state.property.Properties;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.BlockView;

import java.util.EnumMap;
import java.util.Map;

/**
 * The lights the town is lit with, made switchable: each of the map's own electric lights (the ceiling panels, the
 * glass lamps, the paper lamps, the street lamps, the lanterns over doors) has a twin here that looks the same and
 * gives as much light as its level, 0 to 15. Full on, a light is the map's own block again, so the world's left as it
 * was made; anything less is its twin at that level, and off it's the twin at 0, which is drawn dark. The street's
 * own lamps, the machines and the signals have their own switches in their states.
 *
 * And the switch on the wall at home, with its dimmer.
 */
public final class LightBlocks {
    public static final IntProperty LEVEL = Properties.LEVEL_15;

    /** The ceiling panels in every room in town: sea lanterns in the map, milk-white in the town's texture pack. */
    public static final Block CEILING_LIGHT = register("ceiling_light", new Dimmable(AbstractBlock.Settings.copy(Blocks.SEA_LANTERN).luminance(s -> s.get(LEVEL))));
    /** The leaded-glass lamps: glowstone in the map. */
    public static final Block GLOW_LAMP = register("glow_lamp", new Dimmable(AbstractBlock.Settings.copy(Blocks.GLOWSTONE).luminance(s -> s.get(LEVEL))));
    /** The paper lamps: lit redstone lamps in the map. */
    public static final Block PAPER_LAMP = register("paper_lamp", new Dimmable(AbstractBlock.Settings.copy(Blocks.REDSTONE_LAMP).luminance(s -> s.get(LEVEL))));
    /** The street lamps on their poles: jack o'lanterns in the map, which the town's texture pack draws as lamps. */
    public static final Block STREET_LIGHT = register("street_light", new DimmableFacing(AbstractBlock.Settings.copy(Blocks.JACK_O_LANTERN).luminance(s -> s.get(LEVEL))));
    /** Lanterns over doors and gates. */
    public static final Block LANTERN = register("lantern", new DimLantern(AbstractBlock.Settings.copy(Blocks.LANTERN).luminance(s -> s.get(LEVEL))));
    /** The switch by the bedroom door: the lights on or off, and how bright, in four steps. */
    public static final Block LIGHT_SWITCH = register("light_switch", new LightSwitch(AbstractBlock.Settings.copy(Blocks.WHITE_CONCRETE).noCollision().nonOpaque().strength(0.5f)));

    /** How bright each of the dimmer's steps is, top to bottom. */
    public static final int[] STEPS = {15, 11, 7, 4};

    private LightBlocks() {
    }

    /** Forces the class to load so the blocks register during mod init. */
    public static void init() {
    }

    private static Block register(String name, Block block) {
        return Registry.register(Registries.BLOCK, new Identifier(Kokuhaku.MOD_ID, name), block);
    }

    // ------------------------------------------------------------------ what can be switched

    /** Whether this is one of the town's electric lights, on, off or somewhere between. */
    public static boolean isLight(BlockState s) {
        return s.isOf(Blocks.SEA_LANTERN) || s.isOf(Blocks.GLOWSTONE) || s.isOf(Blocks.JACK_O_LANTERN) || s.isOf(Blocks.LANTERN)
                || s.isOf(Blocks.REDSTONE_LAMP) && s.get(RedstoneLampBlock.LIT)
                || s.isOf(CEILING_LIGHT) || s.isOf(GLOW_LAMP) || s.isOf(PAPER_LAMP) || s.isOf(STREET_LIGHT) || s.isOf(LANTERN)
                || s.isOf(StreetBlocks.STREET_LAMP) || s.getBlock() instanceof MachineBlock && ((MachineBlock) s.getBlock()).lights()
                || s.isOf(PowerBlocks.FLOODLIGHT);
    }

    /** How bright it is now, 0 to 15. */
    public static int level(BlockState s) {
        if (s.contains(LEVEL)) return s.get(LEVEL);
        if (s.isOf(StreetBlocks.STREET_LAMP)) return s.get(StreetBlocks.LIT) ? 15 : 0;
        if (s.getBlock() instanceof MachineBlock) return s.get(MachineBlock.DARK) ? 0 : 15;
        return 15;
    }

    /** The same light at another level: the map's own block when it's full on, its twin otherwise. */
    public static BlockState at(BlockState s, int level) {
        level = Math.max(0, Math.min(15, level));
        boolean full = level == 15;
        if (s.isOf(Blocks.SEA_LANTERN) || s.isOf(CEILING_LIGHT)) return full ? Blocks.SEA_LANTERN.getDefaultState() : CEILING_LIGHT.getDefaultState().with(LEVEL, level);
        if (s.isOf(Blocks.GLOWSTONE) || s.isOf(GLOW_LAMP)) return full ? Blocks.GLOWSTONE.getDefaultState() : GLOW_LAMP.getDefaultState().with(LEVEL, level);
        if (s.isOf(Blocks.REDSTONE_LAMP) || s.isOf(PAPER_LAMP)) return full ? Blocks.REDSTONE_LAMP.getDefaultState().with(RedstoneLampBlock.LIT, true) : PAPER_LAMP.getDefaultState().with(LEVEL, level);
        if (s.isOf(Blocks.JACK_O_LANTERN) || s.isOf(STREET_LIGHT)) {
            Direction f = s.get(HorizontalFacingBlock.FACING);
            return full ? Blocks.JACK_O_LANTERN.getDefaultState().with(HorizontalFacingBlock.FACING, f) : STREET_LIGHT.getDefaultState().with(HorizontalFacingBlock.FACING, f).with(LEVEL, level);
        }
        if (s.isOf(Blocks.LANTERN) || s.isOf(LANTERN)) {
            boolean hanging = s.get(LanternBlock.HANGING);
            return full ? Blocks.LANTERN.getDefaultState().with(LanternBlock.HANGING, hanging) : LANTERN.getDefaultState().with(LanternBlock.HANGING, hanging).with(LEVEL, level);
        }
        if (s.isOf(StreetBlocks.STREET_LAMP)) return s.with(StreetBlocks.LIT, level > 0);
        if (s.getBlock() instanceof MachineBlock) return s.with(MachineBlock.DARK, level == 0);
        if (s.contains(LEVEL)) return s.with(LEVEL, level);
        return s;
    }

    // ------------------------------------------------------------------ the blocks

    /** A light with a brightness. */
    public static class Dimmable extends Block {
        Dimmable(Settings settings) {
            super(settings);
            setDefaultState(getStateManager().getDefaultState().with(LEVEL, 0));
        }

        @Override
        protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
            builder.add(LEVEL);
        }
    }

    /** A street lamp: turned the way its arm reaches, like the map's. */
    public static class DimmableFacing extends HorizontalFacingBlock {
        DimmableFacing(Settings settings) {
            super(settings);
            setDefaultState(getStateManager().getDefaultState().with(FACING, Direction.NORTH).with(LEVEL, 0));
        }

        @Override
        protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
            builder.add(FACING, LEVEL);
        }
    }

    /** A lantern, standing or hanging. */
    public static class DimLantern extends LanternBlock {
        DimLantern(Settings settings) {
            super(settings);
            setDefaultState(getDefaultState().with(LEVEL, 0));
        }

        @Override
        protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
            super.appendProperties(builder);
            builder.add(LEVEL);
        }
    }

    /**
     * The switch: a wide rocker on a plate, on the wall, its front the way it faces. on: whether the rocker's up.
     * step: the dimmer, 0 for full and 3 for lowest.
     */
    public static class LightSwitch extends HorizontalFacingBlock {
        public static final BooleanProperty ON = BooleanProperty.of("on");
        public static final IntProperty STEP = IntProperty.of("step", 0, 3);
        private final Map<Direction, VoxelShape> shapes = new EnumMap<>(Direction.class);

        LightSwitch(Settings settings) {
            super(settings);
            setDefaultState(getStateManager().getDefaultState().with(FACING, Direction.NORTH).with(ON, true).with(STEP, 0));
            for (Direction d : Direction.Type.HORIZONTAL) shapes.put(d, StreetBlocks.shape(new double[]{3, 3, 14.5, 13, 13, 16}, d));
        }

        @Override
        protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
            builder.add(FACING, ON, STEP);
        }

        @Override
        public VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
            return shapes.get(state.get(FACING));
        }

        @Override
        public VoxelShape getCollisionShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
            return net.minecraft.util.shape.VoxelShapes.empty();
        }
    }
}
