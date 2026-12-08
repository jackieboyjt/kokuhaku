package com.kokuhaku.block;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.ShapeContext;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.IntProperty;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;

/**
 * Photographs pinned to a wall, with red string from pin to pin. Which ones: of you on your own, of you with
 * someone whose eyes have been scratched out, of you asleep, or a sheet with one name written on it again and
 * again. FACING points away from the wall, as for any panel. Nothing to bump into.
 */
public class PhotosBlock extends ThinPanelBlock {
    public static final IntProperty KIND = IntProperty.of("kind", 0, 3);

    public PhotosBlock(Settings settings) {
        super(settings);
        setDefaultState(getDefaultState().with(FACING, Direction.NORTH).with(KIND, 0));
    }

    @Override
    protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        super.appendProperties(builder);
        builder.add(KIND);
    }

    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        return VoxelShapes.empty();
    }
}
