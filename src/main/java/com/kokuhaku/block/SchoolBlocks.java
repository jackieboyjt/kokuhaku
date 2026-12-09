package com.kokuhaku.block;

import com.kokuhaku.Kokuhaku;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.IntProperty;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Direction;

/**
 * Chinetsu High's fittings, modelled box by box (their art and models come from tools/school_art.py): the green
 * board with its aluminium frame and chalk tray, the round clock over it and the speaker in the corner, the room
 * plates that stick out over the doors, cork noticeboards, fire extinguishers and the red hydrant boxes, the water
 * tank on the roof, the downpipes, the school's name in bronze letters on the front, the plate on the gatepost, the
 * sliding gate and the flags.
 *
 * Everything fixed to a wall is drawn front to the north, its back against the wall to the south, and turned. Nothing
 * on a wall has any collision: it's paint and plate, and nobody's way is ever blocked by it.
 */
public final class SchoolBlocks {
    /** Which piece of a picture or a set: a board's column, a plate's room, a letter of the name, a sheet of notices. */
    public static final IntProperty VARIANT = IntProperty.of("variant", 0, 15);
    /** A board's row, from the bottom: the tray, the middle, the top. */
    public static final IntProperty ROW = IntProperty.of("row", 0, 2);
    public static final int BOARD_WIDTH = 6;

    private static final double[][] NONE = {};

    public static final Block BLACKBOARD = register("blackboard", new Board(fitting(), new double[][]{{0, 0, 12, 16, 16, 16}}));
    public static final Block CLOCK = register("school_clock", new Wall(fitting(), new double[][]{{3, 3, 13, 13, 13, 16}}));
    public static final Block SPEAKER = register("school_speaker", new Wall(fitting(), new double[][]{{3, 5, 11, 13, 13, 16}}));
    /** The plate over a classroom door, standing out from the wall so it's read from along the corridor. */
    public static final Block ROOM_PLATE = register("class_plate", new Numbered(fitting(), new double[][]{{7, 4, 1, 9, 12, 16}}));
    public static final Block NOTICES = register("school_notices", new Numbered(fitting(), new double[][]{{0, 1, 14.5, 16, 15, 16}}));
    public static final Block HYDRANT = register("hydrant_box", new Wall(fitting().luminance(s -> 3), new double[][]{{1, 0, 12.5, 15, 16, 16}}));
    /** The bronze letters of the school's name, one to a block. */
    public static final Block NAME = register("school_name", new Numbered(fitting(), new double[][]{{1, 1, 15, 15, 15, 16}}));
    /** The name plate on a gatepost, two blocks tall: variant 0 is the lower half. */
    public static final Block GATE_PLATE = register("gate_plate", new Numbered(fitting(), new double[][]{{2, 0, 15, 14, 16, 16}}));
    /** Down from the gutter: variant 0 is a straight length, 1 the shoe at the foot. */
    public static final Block DOWNPIPE = register("downpipe", new Numbered(fitting(), new double[][]{{6, 0, 11, 10, 16, 16}}));
    /** Variant 0 is the school's flag, 1 the Hinomaru; the cloth hangs north of the pole on its south side. */
    public static final Block FLAG = register("school_flag", new Numbered(fitting(), new double[][]{{0, 2, 7.5, 16, 14, 8.5}}));

    /** These stand on the floor and have a body to bump into. */
    public static final Block EXTINGUISHER = register("fire_extinguisher", new MachineBlock(metal(), false,
            new double[][]{{5, 0, 9, 11, 12, 15}}, new double[][]{{5, 0, 9, 11, 12, 15}}));
    /** The school's sliding gate, rolled open along the fence: a steel lattice on castors. */
    public static final Block SLIDING_GATE = register("sliding_gate", new MachineBlock(metal(), false,
            new double[][]{{0, 0, 6.5, 16, 15, 9.5}}, new double[][]{{0, 0, 6.5, 16, 24, 9.5}}));
    /** A panel of the roof's water tank: grey-blue fibreglass, bolted in squares. */
    public static final Block TANK = register("water_tank", new Block(AbstractBlock.Settings.copy(Blocks.WHITE_CONCRETE)));

    // ---------------------------------------------------------------- the second pass

    /** 教卓: the lectern on the platform at the front, in two pieces, with a low table either side. Variant 0 is the viewer's left. */
    public static final Block TEACHER_DESK = register("teacher_desk", new Piece(furniture(), new double[][]{{0, 0, 1, 16, 16, 16}}, new double[][]{{0, 0, 1, 16, 16, 16}}));
    /** The pigeonholes along the back of a classroom, with bags and PE kits and textbooks in them. */
    public static final Block CUBBY = register("cubby", new Piece(furniture(), new double[][]{{0, 0, 1, 16, 16, 16}}, new double[][]{{0, 0, 1, 16, 16, 16}}));
    /** Duckboards laid over the entrance hall's floor where you step up out of your outdoor shoes: a whole block, the floor itself. */
    public static final Block SUNOKO = register("sunoko", new Block(AbstractBlock.Settings.copy(Blocks.OAK_PLANKS)));
    /** 傘立て: a steel rack by the door, with the umbrellas people left in it. */
    public static final Block UMBRELLA_STAND = register("umbrella_stand", new Piece(metal(), new double[][]{{1, 0, 2, 15, 16, 14}}, new double[][]{{1, 0, 2, 15, 14, 14}}));
    /** A bicycle, its front to where it faces. Variants below {@link #BIKE_COLOURS} are its colour, drawn whole on the front cell; {@link #BIKE_BACK} is the cell behind. */
    public static final Block BICYCLE = register("bicycle", new Piece(metal(), new double[][]{{5, 0, 0, 11, 16, 16}}, new double[][]{{5, 0, 0, 11, 12, 16}}));
    public static final int BIKE_COLOURS = 6, BIKE_BACK = 8;
    /** The bicycle shed's corrugated roof, on the bottom of its cell. */
    public static final Block SHED_ROOF = register("shed_roof", new MachineBlock(metal(), false, new double[][]{{0, 0, 0, 16, 2.5, 16}}, new double[][]{{0, 0, 0, 16, 2.5, 16}}));
    /** 掲示板: the glass-fronted noticeboard by the gate, two wide and two tall. Variant = column + 2 x row, column 0 the viewer's left. */
    public static final Block OUTDOOR_BOARD = register("outdoor_board", new Piece(metal(), new double[][]{{0, 0, 6.5, 16, 16, 11.5}}, new double[][]{{0, 0, 6.5, 16, 16, 11.5}}));
    /** 朝礼台: the steel stand by the sports ground for morning assembly. Two wide, variant 0 the viewer's left. */
    public static final Block PODIUM = register("podium", new Piece(metal(), new double[][]{{0, 0, 0, 16, 16, 16}}, new double[][]{{0, 0, 0, 16, 16, 16}}));
    /** 懸垂幕: a long cloth banner hung down the front from the parapet. Variant = its piece from the top + 8 x which banner. */
    public static final Block BANNER = register("school_banner", new Numbered(fitting(), new double[][]{{0.5, 0, 14.5, 15.5, 16, 16}}));
    public static final int BANNER_LENGTH = 6;
    /** A homeroom's own things on its walls: variants 0-1 2-A's motto, 2-3 2-B's, 4 the cleaning rota, 5 the seating chart, 6-7 the class photos, 8 the month's events. */
    public static final Block CLASS_WALL = register("class_wall", new Numbered(fitting(), new double[][]{{0, 0, 15, 16, 16, 16}}));

    /** Blocks whose textures have see-through parts. */
    public static final Block[] CUTOUT = {CLOCK, NAME, SLIDING_GATE, FLAG, ROOM_PLATE, BICYCLE};

    private SchoolBlocks() {
    }

    /** Forces the class to load so the blocks register during mod init. */
    public static void init() {
    }

    private static AbstractBlock.Settings fitting() {
        return AbstractBlock.Settings.copy(Blocks.IRON_TRAPDOOR).nonOpaque().noCollision().strength(1f);
    }

    private static AbstractBlock.Settings furniture() {
        return AbstractBlock.Settings.copy(Blocks.OAK_PLANKS).nonOpaque().strength(2f);
    }

    private static AbstractBlock.Settings metal() {
        return AbstractBlock.Settings.copy(Blocks.IRON_BARS).nonOpaque().strength(2f);
    }

    private static Block register(String name, Block block) {
        return Registry.register(Registries.BLOCK, new Identifier(Kokuhaku.MOD_ID, name), block);
    }

    /** A fitting turned to face out from a wall. */
    public static BlockState facing(Block block, Direction facing) {
        return block.getDefaultState().with(MachineBlock.FACING, facing);
    }

    public static BlockState numbered(Block block, Direction facing, int variant) {
        return facing(block, facing).with(VARIANT, variant);
    }

    /** One piece of the board: its column from the viewer's left, and its row from the bottom. */
    public static BlockState board(Direction facing, int column, int row) {
        return facing(BLACKBOARD, facing).with(VARIANT, column).with(ROW, row);
    }

    // ---------------------------------------------------------------- block classes

    /** On a wall, with nothing to walk into. */
    static class Wall extends MachineBlock {
        Wall(Settings settings, double[][] outline) {
            super(settings, false, outline, NONE);
        }
    }

    /** On a wall, and one of a set. */
    static class Numbered extends Wall {
        Numbered(Settings settings, double[][] outline) {
            super(settings, outline);
            setDefaultState(getDefaultState().with(VARIANT, 0));
        }

        @Override
        protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
            super.appendProperties(builder);
            builder.add(VARIANT);
        }
    }

    /** Something that stands on the floor and has a body, one of a set. */
    static class Piece extends MachineBlock {
        Piece(Settings settings, double[][] outline, double[][] collision) {
            super(settings, false, outline, collision);
            setDefaultState(getDefaultState().with(VARIANT, 0));
        }

        @Override
        protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
            super.appendProperties(builder);
            builder.add(VARIANT);
        }
    }

    /** A piece of the green board: which column across, and which row up. */
    static class Board extends Wall {
        Board(Settings settings, double[][] outline) {
            super(settings, outline);
            setDefaultState(getDefaultState().with(VARIANT, 0).with(ROW, 0));
        }

        @Override
        protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
            super.appendProperties(builder);
            builder.add(VARIANT, ROW);
        }
    }
}
