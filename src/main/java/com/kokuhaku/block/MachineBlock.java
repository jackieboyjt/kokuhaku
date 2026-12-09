package com.kokuhaku.block;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.HorizontalFacingBlock;
import net.minecraft.block.ShapeContext;
import net.minecraft.entity.LivingEntity;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.state.StateManager;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;
import org.jetbrains.annotations.Nullable;

import java.util.EnumMap;
import java.util.Map;

/**
 * Something that stands on the street with its back to a wall and its front to you: a drinks machine, the ticket
 * machine, a post box. The model is drawn facing north and turned. A tall one has a {@link MachineTopBlock} in the
 * cell above it, so the top half can be clicked and walked into too.
 */
public class MachineBlock extends HorizontalFacingBlock {
    /** Lit machines only: the power's off, so its windows and screens are dark and it gives no light. */
    public static final net.minecraft.state.property.BooleanProperty DARK = net.minecraft.state.property.BooleanProperty.of("dark");
    private final Map<Direction, VoxelShape> outline = new EnumMap<>(Direction.class), collision = new EnumMap<>(Direction.class);
    private final boolean tall;

    /** Boxes as {x1, y1, z1, x2, y2, z2} in sixteenths, front to the north. The collision is clipped to this block. */
    public MachineBlock(Settings settings, boolean tall, double[][] outlineBoxes, double[][] collisionBoxes) {
        super(settings);
        this.tall = tall;
        for (Direction d : Direction.Type.HORIZONTAL) {
            outline.put(d, turned(outlineBoxes, d));
            collision.put(d, VoxelShapes.combineAndSimplify(turned(collisionBoxes, d), VoxelShapes.fullCube(), net.minecraft.util.function.BooleanBiFunction.AND));
        }
        setDefaultState(getStateManager().getDefaultState().with(FACING, Direction.NORTH).with(DARK, false));
    }

    public boolean tall() {
        return tall;
    }

    /** Whether it's lit when it has power: the drinks, cigarette and ticket machines. */
    public boolean lights() {
        return getDefaultState().getLuminance() > 0;
    }

    /** The boxes turned from facing north to facing d, the way the blockstate turns the model. */
    static VoxelShape turned(double[][] boxes, Direction d) {
        VoxelShape s = VoxelShapes.empty();
        for (double[] b : boxes) {
            double x1 = b[0], z1 = b[2], x2 = b[3], z2 = b[5];
            double[] r = switch (d) {
                case EAST -> new double[]{16 - z2, x1, 16 - z1, x2};
                case SOUTH -> new double[]{16 - x2, 16 - z2, 16 - x1, 16 - z1};
                case WEST -> new double[]{z1, 16 - x2, z2, 16 - x1};
                default -> new double[]{x1, z1, x2, z2};
            };
            s = VoxelShapes.union(s, Block.createCuboidShape(r[0], b[1], r[1], r[2], b[4], r[3]));
        }
        return s.simplify();
    }

    /** The whole of it, both halves, as seen from this block. */
    public VoxelShape outline(BlockState state) {
        return outline.get(state.get(FACING));
    }

    @Override
    protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        builder.add(FACING, DARK);
    }

    @Override
    public BlockState getPlacementState(ItemPlacementContext ctx) {
        return getDefaultState().with(FACING, ctx.getHorizontalPlayerFacing().getOpposite());
    }

    @Override
    public VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        return outline.get(state.get(FACING));
    }

    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        return collision.get(state.get(FACING));
    }

    @Override
    public void onPlaced(World world, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack itemStack) {
        if (tall && world.getBlockState(pos.up()).isAir()) world.setBlockState(pos.up(), MachineBlocks.top(state.get(FACING), state.getLuminance() > 0));
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onStateReplaced(BlockState state, World world, BlockPos pos, BlockState newState, boolean moved) {
        if (tall && !newState.isOf(this) && world.getBlockState(pos.up()).isOf(MachineBlocks.MACHINE_TOP)) world.removeBlock(pos.up(), false);
        super.onStateReplaced(state, world, pos, newState, moved);
    }
}
