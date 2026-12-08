package com.kokuhaku.block;

import net.minecraft.block.Block;
import net.minecraft.block.BlockRenderType;
import net.minecraft.block.BlockState;
import net.minecraft.block.HorizontalFacingBlock;
import net.minecraft.block.ShapeContext;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.state.property.Properties;
import net.minecraft.util.function.BooleanBiFunction;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;

/**
 * The upper half of a tall machine. The machine below draws all of it; this only answers the crosshair, stops you
 * walking through, and (when the machine below is lit) carries its light up to head height.
 */
public class MachineTopBlock extends HorizontalFacingBlock {
    public static final BooleanProperty LIT = Properties.LIT;
    private static final VoxelShape FALLBACK = Block.createCuboidShape(1, 0, 3, 15, 15, 16);

    public MachineTopBlock(Settings settings) {
        super(settings);
        setDefaultState(getStateManager().getDefaultState().with(FACING, Direction.NORTH).with(LIT, false));
    }

    @Override
    protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        builder.add(FACING, LIT);
    }

    @Override
    public BlockRenderType getRenderType(BlockState state) {
        return BlockRenderType.INVISIBLE;
    }

    /** The machine underneath, seen from up here: one block lower. */
    private static VoxelShape whole(BlockView world, BlockPos pos) {
        BlockState below = world.getBlockState(pos.down());
        if (below.getBlock() instanceof MachineBlock m) return m.outline(below).offset(0, -1, 0);
        return FALLBACK;
    }

    @Override
    public VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        return whole(world, pos);
    }

    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        VoxelShape s = whole(world, pos);
        return s == FALLBACK ? s : VoxelShapes.combine(s, VoxelShapes.fullCube(), BooleanBiFunction.AND);
    }
}
