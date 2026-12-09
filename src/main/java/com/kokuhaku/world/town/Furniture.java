package com.kokuhaku.world.town;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.DoorBlock;
import net.minecraft.block.FenceBlock;
import net.minecraft.block.FenceGateBlock;
import net.minecraft.block.WallBlock;
import net.minecraft.block.StairsBlock;
import net.minecraft.registry.Registries;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.World;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Things you walk round, not over. The same rule for you and for everyone else in town. */
public final class Furniture {
    private static final List<String> ANYWHERE = List.of("leaves", "jukebox", "crafting_table", "bookshelf", "_log", "_wool",
            "barrel", "furnace", "smoker", "note_block", "lectern", "loom", "cartography_table", "fletching_table", "smithing_table",
            "enchanting_table", "stonecutter", "grindstone", "brewing_stand", "cauldron", "hopper", "dispenser", "dropper", "flower_pot",
            "sea_pickle", "cake", "bell", "beehive", "bee_nest", "_wood", "hay_block", "pumpkin", "melon", "lantern", "_skull",
            "campfire", "conduit", "composter", "iron_bars", "_pane", "chain", "stained_glass", "soul_sand", "turtle_egg",
            "chest", "anvil", "piston", "observer", "end_portal_frame", "daylight_detector", "_bed",
            "cubby", "teacher_desk", "umbrella_stand", "bicycle");
    /** Only furniture indoors: these same blocks are doorsteps and stairs elsewhere on the map. */
    private static final List<String> INDOORS = List.of("brown_terracotta", "purpur_stairs", "end_stone_brick_stairs", "quartz_stairs");
    private static final Map<Block, Boolean> KNOWN = new ConcurrentHashMap<>(), KNOWN_INDOORS = new ConcurrentHashMap<>();

    private Furniture() {
    }

    private static boolean named(Map<Block, Boolean> known, List<String> names, Block block) {
        return known.computeIfAbsent(block, b -> {
            String name = Registries.BLOCK.getId(b).getPath();
            return names.stream().anyMatch(name::contains);
        });
    }

    public static boolean at(World world, BlockPos pos) {
        return is(world, pos, world.getBlockState(pos));
    }

    public static boolean is(World world, BlockPos pos, BlockState state) {
        Block block = state.getBlock();
        boolean anywhere = named(KNOWN, ANYWHERE, block), indoors = !anywhere && named(KNOWN_INDOORS, INDOORS, block);
        if (!anywhere && !indoors) return false;
        if (state.getCollisionShape(world, pos).isEmpty()) return false;
        // Some houses' stairs turn on a landing of white wool, and the lines on a court are wool set into the ground:
        // a cushion has no flight of stairs leading up to it, and isn't level with the floor round it.
        if (anywhere) return !(isWool(block) && (onAFlight(world, pos, false) || inTheFloor(world, pos)));
        if (world.isSkyVisible(pos.up())) return false;
        if (!(block instanceof StairsBlock)) return true;
        // A flight of stairs carries on up or down. A chair doesn't, and nothing leads to it from above.
        return !onAFlight(world, pos, true);
    }

    private static boolean isWool(Block block) {
        return Registries.BLOCK.getId(block).getPath().endsWith("_wool");
    }

    /** Set level into a floor: at least two sides of it are more of the floor, which isn't furniture and has room to stand on. */
    private static boolean inTheFloor(World world, BlockPos pos) {
        int floor = 0, wool = 0;
        for (Direction way : Direction.Type.HORIZONTAL) {
            BlockPos at = pos.offset(way);
            BlockState next = world.getBlockState(at);
            if (!next.isFullCube(world, at) || !world.getBlockState(at.up()).getCollisionShape(world, at.up()).isEmpty()) continue;
            if (isWool(next.getBlock())) wool++;
            else if (!named(KNOWN, ANYWHERE, next.getBlock())) floor++;
        }
        // A floor all of wool has it on three sides or more; a row of cushions on two at most.
        return floor >= 2 || floor + wool >= 3;
    }

    /** Whether a step of a staircase is right beside this, one up or one down; a landing counts as a step, for a stair. */
    private static boolean onAFlight(World world, BlockPos pos, boolean landings) {
        for (Direction way : Direction.Type.HORIZONTAL) {
            for (BlockPos at : new BlockPos[]{pos.up().offset(way), pos.down().offset(way)}) {
                Block next = world.getBlockState(at).getBlock();
                if (next instanceof StairsBlock || landings && isWool(next) && !world.getBlockState(at.up()).isOpaque()) return true;
            }
        }
        return false;
    }

    /**
     * A gate hung in a fence or a wall, with a way through it. Plenty of houses here use a fence gate on its own as a
     * low table, a shelf or the back of a chair, and nobody walks through one of those, or opens it on the way past.
     */
    public static boolean gateway(World world, BlockPos pos, BlockState state) {
        if (!(state.getBlock() instanceof FenceGateBlock)) return false;
        Direction facing = state.get(FenceGateBlock.FACING);
        for (Direction side : new Direction[]{facing.rotateYClockwise(), facing.rotateYCounterclockwise()}) {
            BlockPos at = pos.offset(side);
            BlockState post = world.getBlockState(at);
            boolean holds = post.getBlock() instanceof FenceBlock || post.getBlock() instanceof WallBlock
                    || post.getBlock() instanceof FenceGateBlock || post.getBlock() instanceof DoorBlock || post.isFullCube(world, at);
            if (!holds) return false;
        }
        for (Direction way : new Direction[]{facing, facing.getOpposite()}) {
            BlockPos at = pos.offset(way);
            BlockState beyond = world.getBlockState(at);
            if (beyond.getBlock() instanceof FenceGateBlock || is(world, at, beyond)) return false;
            if (beyond.isFullCube(world, at) && !world.getBlockState(at.up()).getCollisionShape(world, at.up()).isEmpty()) return false;
        }
        return true;
    }
}
