package com.kokuhaku.block;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.ShapeContext;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.DirectionProperty;
import net.minecraft.state.property.EnumProperty;
import net.minecraft.state.property.IntProperty;
import net.minecraft.state.property.Properties;
import net.minecraft.util.StringIdentifiable;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;

/**
 * Something small lying on the floor where it shouldn't be: a hair, a clip, a box cutter, a ticket. Close enough, it
 * catches the light now and then, and very close it makes the faintest sound when the light does. Right-click to pick
 * it up (game/Clues). COLOUR means whatever the thing needs it to: the colour of the hair, which class the tape says,
 * which ticket, whose club sticker.
 */
public class ClueBlock extends Block {
    public enum Thing implements StringIdentifiable {
        HAIR, CLIP, CUTTER, BOOK, TICKET, LENS, LENS_CASE, PHOTO, WRAPPER;

        @Override
        public String asString() {
            return name().toLowerCase();
        }
    }

    public static final EnumProperty<Thing> THING = EnumProperty.of("thing", Thing.class);
    public static final IntProperty COLOUR = IntProperty.of("colour", 0, 7);
    public static final DirectionProperty FACING = Properties.HORIZONTAL_FACING;
    /** Hair colours in Traits.Hair order, then one too dark to tell. */
    public static final int[] HAIR_RGB = {0x221c18, 0x6e4426, 0xe2c477, 0xb3361f, 0xf09ab8, 0xc9ccd6, 0x3a3532};
    private static final VoxelShape LOW = Block.createCuboidShape(3, 0, 3, 13, 1, 13);
    private static final VoxelShape BOOK = Block.createCuboidShape(3, 0, 3, 13, 2, 13);
    /** How near you have to be to see it glint, and to hear it. */
    private static final double SEEN = 11, HEARD = 4.5;

    public ClueBlock(Settings settings) {
        super(settings);
        setDefaultState(getStateManager().getDefaultState().with(THING, Thing.HAIR).with(COLOUR, 0).with(FACING, net.minecraft.util.math.Direction.NORTH));
    }

    @Override
    protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        builder.add(THING, COLOUR, FACING);
    }

    @Override
    public VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        return state.get(THING) == Thing.BOOK ? BOOK : LOW;
    }

    @Override
    public void randomDisplayTick(BlockState state, World world, BlockPos pos, Random random) {
        PlayerEntity p = world.getClosestPlayer(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, SEEN, false);
        if (p == null) return;
        double d = Math.sqrt(p.squaredDistanceTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5));
        if (d > SEEN) return;
        double x = pos.getX() + 0.3 + random.nextDouble() * 0.4, z = pos.getZ() + 0.3 + random.nextDouble() * 0.4;
        world.addParticle(ParticleTypes.WAX_OFF, x, pos.getY() + 0.12, z, 0, 0.004, 0);
        if (d < HEARD && random.nextInt(3) == 0) {
            world.playSound(x, pos.getY(), z, SoundEvents.BLOCK_AMETHYST_BLOCK_CHIME, SoundCategory.BLOCKS, 0.12f, 1.9f + random.nextFloat() * 0.1f, false);
        }
    }
}
