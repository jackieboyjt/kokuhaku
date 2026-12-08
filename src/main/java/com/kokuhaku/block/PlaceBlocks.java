package com.kokuhaku.block;

import com.kokuhaku.Kokuhaku;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockEntityProvider;
import net.minecraft.block.BlockRenderType;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.ShapeContext;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.BlockEntityTicker;
import net.minecraft.block.entity.BlockEntityType;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;

/**
 * Blocks for the places out in the country: the grates the onsen's steam comes up through, the lighthouse's lamp,
 * and the strip lights in the old hospital, some dead and some not quite.
 */
public final class PlaceBlocks {
    /** An iron grate over a hot spring: steam rises off it, all day and all night. */
    public static final Block STEAM_VENT = register("steam_vent", new SteamVent(AbstractBlock.Settings.copy(Blocks.POLISHED_DEEPSLATE).nonOpaque()));
    /** The lighthouse's lamp. After dark its beams go round. */
    public static final Block LIGHTHOUSE_LAMP = register("lighthouse_lamp", new Lamp(AbstractBlock.Settings.copy(Blocks.GLASS).luminance(s -> 15).nonOpaque()));
    /** A strip light on a ceiling: off for good, or failing and flickering. */
    public static final Block STRIP_LIGHT = register("strip_light", new StripLight(AbstractBlock.Settings.copy(Blocks.IRON_TRAPDOOR).nonOpaque().noCollision()
            .luminance(s -> s.get(StripLight.LIT) ? 11 : 0)));

    public static final BlockEntityType<SteamVent.Entity> STEAM_VENT_ENTITY = Registry.register(Registries.BLOCK_ENTITY_TYPE, id("steam_vent"),
            BlockEntityType.Builder.create(SteamVent.Entity::new, STEAM_VENT).build(null));
    public static final BlockEntityType<Lamp.Entity> LAMP_ENTITY = Registry.register(Registries.BLOCK_ENTITY_TYPE, id("lighthouse_lamp"),
            BlockEntityType.Builder.create(Lamp.Entity::new, LIGHTHOUSE_LAMP).build(null));

    private PlaceBlocks() {
    }

    /** Forces the class to load so the blocks register during mod init. */
    public static void init() {
    }

    private static Identifier id(String name) {
        return new Identifier(Kokuhaku.MOD_ID, name);
    }

    private static Block register(String name, Block block) {
        return Registry.register(Registries.BLOCK, id(name), block);
    }

    // ------------------------------------------------------------------ the steam

    public static final class SteamVent extends Block implements BlockEntityProvider {
        private static final VoxelShape SHAPE = Block.createCuboidShape(0, 0, 0, 16, 16, 16);

        SteamVent(Settings settings) {
            super(settings);
        }

        @Override
        public VoxelShape getCollisionShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
            return SHAPE;
        }

        @Override
        public BlockEntity createBlockEntity(BlockPos pos, BlockState state) {
            return new Entity(pos, state);
        }

        @Override
        public <T extends BlockEntity> BlockEntityTicker<T> getTicker(World world, BlockState state, BlockEntityType<T> type) {
            return world.isClient && type == STEAM_VENT_ENTITY ? (w, pos, s, be) -> steam(w, pos) : null;
        }

        /** Wisps of steam, now and then a thicker puff that hangs and drifts. */
        private static void steam(World world, BlockPos pos) {
            Random r = world.random;
            if (r.nextInt(3) != 0) return;
            double x = pos.getX() + 0.2 + r.nextDouble() * 0.6, z = pos.getZ() + 0.2 + r.nextDouble() * 0.6, y = pos.getY() + 1.02;
            world.addParticle(ParticleTypes.CLOUD, x, y, z, (r.nextDouble() - 0.5) * 0.01, 0.04 + r.nextDouble() * 0.03, (r.nextDouble() - 0.5) * 0.01);
            if (r.nextInt(14) == 0) world.addImportantParticle(ParticleTypes.CAMPFIRE_COSY_SMOKE, true, x, y, z, 0, 0.015, 0);
        }

        public static final class Entity extends BlockEntity {
            public Entity(BlockPos pos, BlockState state) {
                super(STEAM_VENT_ENTITY, pos, state);
            }
        }
    }

    // ------------------------------------------------------------------ the lighthouse

    public static final class Lamp extends Block implements BlockEntityProvider {
        Lamp(Settings settings) {
            super(settings);
        }

        @Override
        public BlockEntity createBlockEntity(BlockPos pos, BlockState state) {
            return new Entity(pos, state);
        }

        @Override
        public BlockRenderType getRenderType(BlockState state) {
            return BlockRenderType.MODEL;
        }

        public static final class Entity extends BlockEntity {
            public Entity(BlockPos pos, BlockState state) {
                super(LAMP_ENTITY, pos, state);
            }
        }
    }

    // ------------------------------------------------------------------ the hospital's lights

    public static final class StripLight extends Block {
        public static final BooleanProperty LIT = BooleanProperty.of("lit");
        /** Whether it's still trying to come on, or dead for good. */
        public static final BooleanProperty FAILING = BooleanProperty.of("failing");
        private static final VoxelShape SHAPE = Block.createCuboidShape(1, 14, 5, 15, 16, 11);

        StripLight(Settings settings) {
            super(settings);
            setDefaultState(getDefaultState().with(LIT, false).with(FAILING, false));
        }

        @Override
        protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
            builder.add(LIT, FAILING);
        }

        @Override
        public VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
            return SHAPE;
        }

        @Override
        public boolean hasRandomTicks(BlockState state) {
            return state.get(FAILING);
        }

        /** If it's somehow been left without its next flicker coming, it starts again. */
        @Override
        public void randomTick(BlockState state, ServerWorld world, BlockPos pos, Random random) {
            if (!world.getBlockTickScheduler().isQueued(pos, this)) world.scheduleBlockTick(pos, this, 1 + random.nextInt(20));
        }

        /**
         * A failing tube: mostly on, then a stutter, off a while, a few blinks, on again. Ticks only while the chunk's
         * loaded, so only while someone's near.
         */
        @Override
        public void scheduledTick(BlockState state, ServerWorld world, BlockPos pos, Random random) {
            if (!state.get(FAILING)) return;
            boolean lit = state.get(LIT);
            int next;
            if (lit) next = random.nextInt(4) == 0 ? 2 + random.nextInt(3) : 20 + random.nextInt(120);
            else next = random.nextInt(3) == 0 ? 40 + random.nextInt(160) : 2 + random.nextInt(5);
            world.setBlockState(pos, state.with(LIT, !lit), Block.NOTIFY_LISTENERS);
            if (!lit && random.nextInt(3) == 0) world.playSound(null, pos, SoundEvents.BLOCK_LEVER_CLICK, SoundCategory.BLOCKS, 0.08f, 1.8f);
            world.scheduleBlockTick(pos, this, next);
        }
    }
}
