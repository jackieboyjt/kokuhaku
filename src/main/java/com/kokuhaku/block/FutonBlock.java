package com.kokuhaku.block;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.HorizontalFacingBlock;
import net.minecraft.block.ShapeContext;
import net.minecraft.block.enums.BedPart;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.EnumProperty;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;
import net.minecraft.world.WorldAccess;

/**
 * A futon laid out on the floor: a thin mattress two blocks long, a buckwheat pillow at the head, and the
 * quilt folded in three at the foot. Facing points from the foot to the pillow, the way a bed's does.
 * Take either half away and the other goes with it, the way you'd roll it up.
 */
public class FutonBlock extends HorizontalFacingBlock {
    public static final EnumProperty<BedPart> PART = Properties.BED_PART;
    private static final VoxelShape MATTRESS = Block.createCuboidShape(0, 0, 0, 16, 3, 16);

    public FutonBlock(Settings settings) {
        super(settings);
        setDefaultState(getStateManager().getDefaultState().with(FACING, Direction.NORTH).with(PART, BedPart.FOOT));
    }

    @Override
    protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        builder.add(FACING, PART);
    }

    /** Put down by hand, it's laid out away from you, pillow end furthest. */
    @Override
    public BlockState getPlacementState(ItemPlacementContext ctx) {
        Direction facing = ctx.getHorizontalPlayerFacing();
        BlockPos head = ctx.getBlockPos().offset(facing);
        World world = ctx.getWorld();
        return world.getBlockState(head).canReplace(ctx) && world.getWorldBorder().contains(head) ? getDefaultState().with(FACING, facing) : null;
    }

    @Override
    public void onPlaced(World world, BlockPos pos, BlockState state, net.minecraft.entity.LivingEntity placer, net.minecraft.item.ItemStack stack) {
        if (!world.isClient) world.setBlockState(pos.offset(state.get(FACING)), state.with(PART, BedPart.HEAD), Block.NOTIFY_ALL);
    }

    /** Where the other half of it is. */
    public static Direction towardOtherHalf(BlockState state) {
        return state.get(PART) == BedPart.FOOT ? state.get(FACING) : state.get(FACING).getOpposite();
    }

    @Override
    public BlockState getStateForNeighborUpdate(BlockState state, Direction direction, BlockState neighbor, WorldAccess world, BlockPos pos, BlockPos neighborPos) {
        if (direction == towardOtherHalf(state) && (!neighbor.isOf(this) || neighbor.get(PART) == state.get(PART))) {
            return net.minecraft.block.Blocks.AIR.getDefaultState();
        }
        return super.getStateForNeighborUpdate(state, direction, neighbor, world, pos, neighborPos);
    }

    @Override
    public VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        return MATTRESS;
    }
}
