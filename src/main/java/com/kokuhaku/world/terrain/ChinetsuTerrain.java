package com.kokuhaku.world.terrain;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.block.BambooBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.SnowBlock;
import net.minecraft.block.enums.BambooLeaves;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.structure.StructureSet;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.noise.SimplexNoiseSampler;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.ChunkRegion;
import net.minecraft.world.HeightLimitView;
import net.minecraft.world.Heightmap;
import net.minecraft.world.StructureWorldAccess;
import net.minecraft.world.biome.source.BiomeAccess;
import net.minecraft.world.biome.source.BiomeSource;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.gen.GenerationStep;
import net.minecraft.world.gen.StructureAccessor;
import net.minecraft.world.gen.chunk.Blender;
import net.minecraft.world.gen.chunk.ChunkGenerator;
import net.minecraft.world.gen.chunk.VerticalBlockSample;
import net.minecraft.world.gen.chunk.placement.StructurePlacementCalculator;
import net.minecraft.world.gen.feature.ConfiguredFeature;
import net.minecraft.world.gen.feature.TreeConfiguredFeatures;
import net.minecraft.world.gen.noise.NoiseConfig;

import java.util.EnumSet;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.stream.Stream;

/**
 * The land round Chinetsu: the valley the town sits in, and everything you can see from it.
 *
 * Next to the map it's level with the map. Away from it, the fields give way to terraced paddies, the paddies to
 * wooded hills, cedar and cherry and bamboo, and the hills to mountains with bare rock in bands down their faces
 * and snow on top. South, past the railway, the land runs out at the sea: sand where it's low, cliffs where it
 * isn't, and stacks of rock standing out in the water.
 *
 * Nothing here is random from one run to the next: it's the same country every time, so it can be learned.
 */
public final class ChinetsuTerrain extends ChunkGenerator {
    public static final Codec<ChinetsuTerrain> CODEC = RecordCodecBuilder.create(i -> i.group(
            BiomeSource.CODEC.fieldOf("biome_source").forGetter(g -> g.biomeSource),
            Codec.LONG.fieldOf("seed").forGetter(g -> g.seed)
    ).apply(i, i.stable(ChinetsuTerrain::new)));

    /** The same country every run. */
    public static final long SEED = 0x4B6F6B7568616B75L;

    /** The map's grass is at this height; the sea comes up to this one. */
    static final int GRADE = 20, SEA = 19;
    private static final int BOTTOM = -64, WORLD_HEIGHT = 384;

    private static final BlockState AIR = Blocks.AIR.getDefaultState(), BEDROCK = Blocks.BEDROCK.getDefaultState(),
            STONE = Blocks.STONE.getDefaultState(), DEEPSLATE = Blocks.DEEPSLATE.getDefaultState(),
            DIRT = Blocks.DIRT.getDefaultState(), GRASS = Blocks.GRASS_BLOCK.getDefaultState(), WATER = Blocks.WATER.getDefaultState(),
            SAND = Blocks.SAND.getDefaultState(), SANDSTONE = Blocks.SANDSTONE.getDefaultState(), GRAVEL = Blocks.GRAVEL.getDefaultState(),
            CLAY = Blocks.CLAY.getDefaultState(), SNOW_BLOCK = Blocks.SNOW_BLOCK.getDefaultState(), MUD = Blocks.MUD.getDefaultState(),
            COARSE = Blocks.COARSE_DIRT.getDefaultState(), PODZOL = Blocks.PODZOL.getDefaultState(), MOSS = Blocks.MOSS_BLOCK.getDefaultState(),
            PATH = Blocks.DIRT_PATH.getDefaultState(), RICE = Blocks.SEAGRASS.getDefaultState();
    /** Bands of rock, bottom to top, repeating: what a cliff face shows. */
    private static final BlockState[] STRATA = {STONE, STONE, Blocks.ANDESITE.getDefaultState(), STONE, Blocks.TUFF.getDefaultState(),
            STONE, Blocks.ANDESITE.getDefaultState(), STONE, STONE, Blocks.CALCITE.getDefaultState(), STONE, Blocks.TUFF.getDefaultState()};

    final long seed;
    private final LandShape land;

    public ChinetsuTerrain(BiomeSource biomes, long seed) {
        super(biomes);
        this.seed = seed;
        land = new LandShape(seed);
    }

    @Override
    protected Codec<? extends ChunkGenerator> getCodec() {
        return CODEC;
    }

    // ------------------------------------------------------------------ chunks

    private BlockState rock(int x, int y, int z) {
        if (y < 0) return DEEPSLATE;
        int band = Math.floorDiv(y + (int) Math.floor(4 * land.strata.sample(x / 60.0, z / 60.0)), 3);
        return STRATA[Math.floorMod(band * 7 + 3, STRATA.length)];
    }


    @Override
    public CompletableFuture<Chunk> populateNoise(Executor executor, Blender blender, NoiseConfig noiseConfig, StructureAccessor structures, Chunk chunk) {
        ChunkPos pos = chunk.getPos();
        int x0 = pos.getStartX(), z0 = pos.getStartZ();
        TownMask mask = TownMask.current();
        // The chunk and a block round it, for slopes and for which paddies hold water.
        int[] tops = new int[18 * 18];
        boolean[] paddy = new boolean[18 * 18];
        for (int i = 0; i < 18; i++) {
            for (int j = 0; j < 18; j++) {
                int x = x0 + i - 1, z = z0 + j - 1;
                tops[i * 18 + j] = land.top(x, z);
            }
        }
        for (int i = 0; i < 18; i++) {
            for (int j = 0; j < 18; j++) {
                int x = x0 + i - 1, z = z0 + j - 1, t = tops[i * 18 + j];
                paddy[i * 18 + j] = land.paddyLand(x, z, t, mask.distance(x, z)) && flat(tops, i, j, 1);
            }
        }
        for (int lx = 0; lx < 16; lx++) {
            for (int lz = 0; lz < 16; lz++) {
                int x = x0 + lx, z = z0 + lz, g = (lx + 1) * 18 + (lz + 1), top = tops[g];
                int slope = 0;
                for (int[] n : new int[][]{{-1, 0}, {1, 0}, {0, -1}, {0, 1}}) slope = Math.max(slope, Math.abs(top - tops[g + n[0] * 18 + n[1]]));
                column(chunk, x, z, lx, lz, top, slope, paddy[g], paddy[g] && holdsWater(tops, g, x, z));
            }
        }
        Heightmap.populateHeightmaps(chunk, EnumSet.of(Heightmap.Type.OCEAN_FLOOR_WG, Heightmap.Type.WORLD_SURFACE_WG));
        return CompletableFuture.completedFuture(chunk);
    }

    private static boolean flat(int[] tops, int i, int j, int most) {
        int t = tops[i * 18 + j];
        for (int[] n : new int[][]{{-1, 0}, {1, 0}, {0, -1}, {0, 1}}) {
            int a = i + n[0], b = j + n[1];
            if (a < 0 || b < 0 || a >= 18 || b >= 18) continue;
            if (Math.abs(tops[a * 18 + b] - t) > most) return false;
        }
        return true;
    }

    /** Water stays in a paddy only with nothing lower beside it; the low edges are banks. And the grid of banks between fields. */
    private static boolean holdsWater(int[] tops, int g, int x, int z) {
        if (Math.floorMod(x, 9) == 0 || Math.floorMod(z, 7) == 0) return false;
        int t = tops[g];
        return tops[g - 18] >= t && tops[g + 18] >= t && tops[g - 1] >= t && tops[g + 1] >= t;
    }

    private void set(Chunk chunk, int lx, int y, int lz, BlockState state) {
        int index = chunk.getSectionIndex(y);
        if (index < 0 || index >= chunk.getSectionArray().length) return;
        ChunkSection section = chunk.getSection(index);
        section.setBlockState(lx, y & 15, lz, state, false);
    }

    private void column(Chunk chunk, int x, int z, int lx, int lz, int top, int slope, boolean paddy, boolean water) {
        int bottom = chunk.getBottomY();
        set(chunk, lx, bottom, lz, BEDROCK);
        for (int y = bottom + 1; y <= top; y++) set(chunk, lx, y, lz, rock(x, y, z));
        double coast = land.seaward(x, z);
        double patch = land.patches.sample(x / 18.0, z / 18.0);
        int snow = land.snowLine(x, z);
        boolean steep = slope >= 4 || slope >= 3 && top > 110;
        if (top < SEA) {
            // The sea floor: sand in the shallows, gravel and clay further out.
            BlockState floor = top >= SEA - 4 ? SAND : patch > 0.35 ? CLAY : patch < -0.25 ? GRAVEL : SAND;
            for (int y = top - 2; y <= top; y++) set(chunk, lx, y, lz, floor);
            for (int y = top + 1; y <= SEA; y++) set(chunk, lx, y, lz, WATER);
            return;
        }
        if (paddy) {
            for (int y = top - 3; y < top; y++) set(chunk, lx, y, lz, y >= top - 2 ? MUD : DIRT);
            // Rows of rice in the water; banks between the fields, worn to a path along the long ones.
            if (water) set(chunk, lx, top, lz, Math.floorMod(x, 2) == 0 ? RICE : WATER);
            else set(chunk, lx, top, lz, Math.floorMod(x, 9) == 0 && Math.floorMod(z, 3) != 0 ? PATH : GRASS);
            return;
        }
        if (top <= SEA + 2 && coast > -0.22 && !steep || top > SEA + 3 && coast > 0.03 && slope < 3) {
            // A beach, or the top of a stack out in the water.
            if (top > SEA + 3) {
                set(chunk, lx, top, lz, GRASS);
                return;
            }
            for (int y = top - 4; y <= top; y++) set(chunk, lx, y, lz, y >= top - 2 ? SAND : SANDSTONE);
            return;
        }
        if (top >= snow) {
            set(chunk, lx, top, lz, SNOW_BLOCK);
            if (slope < 3) set(chunk, lx, top + 1, lz, Blocks.SNOW.getDefaultState().with(SnowBlock.LAYERS, 1 + Math.floorMod(x * 31 + z * 17, 3)));
            return;
        }
        if (steep) return; // bare rock, in its bands
        BlockState surface;
        if (top > 125) surface = patch > 0.3 ? GRAVEL : patch < -0.3 ? COARSE : GRASS;
        else if (slope >= 2) {
            // Too steep for a depth of soil. Moss holds on straight over the rock, green down the face of
            // each step as a grass bank wouldn't be, and here and there the rock is bare.
            if (slope == 3 && patch < -0.3) return;
            set(chunk, lx, top, lz, patch > -0.45 ? MOSS : GRASS);
            return;
        }
        else if (top > 58 && patch > 0.45) surface = PODZOL;
        else if (patch < -0.55) surface = COARSE;
        else if (top < 45 && patch > 0.6) surface = MOSS;
        else surface = GRASS;
        for (int y = top - 3; y < top; y++) set(chunk, lx, y, lz, DIRT);
        set(chunk, lx, top, lz, surface);
    }

    // ------------------------------------------------------------------ things on it

    @Override
    public void generateFeatures(StructureWorldAccess world, Chunk chunk, StructureAccessor structures) {
        ChunkPos pos = chunk.getPos();
        TownMask mask = TownMask.current();
        if (mask.kept(pos.x, pos.z)) return;
        Random random = Random.create(seed ^ (pos.x * 341873128712L + pos.z * 132897987541L));
        Registry<ConfiguredFeature<?, ?>> features = world.getRegistryManager().get(RegistryKeys.CONFIGURED_FEATURE);
        int cx = pos.getStartX() + 8, cz = pos.getStartZ() + 8;
        double d = mask.distance(cx, cz);
        if (d < 6) return;

        if (random.nextInt(16) == 0) torii(world, random, cx, cz, d);
        if (random.nextInt(3) == 0) boulder(world, random, pos);

        // Bamboo, in thickets by the fields.
        if (land.bamboo.sample(cx / 70.0, cz / 70.0) > 0.45 && d > 12) {
            for (int n = 0; n < 34; n++) {
                int x = pos.getStartX() + random.nextInt(16), z = pos.getStartZ() + random.nextInt(16);
                int y = world.getTopY(Heightmap.Type.WORLD_SURFACE_WG, x, z);
                if (y < 62 && land.seaward(x, z) < -0.15 && soil(world, x, y - 1, z)) bambooStalk(world, random, x, y, z);
            }
        }

        int tries = 26;
        for (int n = 0; n < tries; n++) {
            int x = pos.getStartX() + random.nextInt(16), z = pos.getStartZ() + random.nextInt(16);
            int y = world.getTopY(Heightmap.Type.WORLD_SURFACE_WG, x, z);
            if (!soil(world, x, y - 1, z)) continue;
            RegistryKey<ConfiguredFeature<?, ?>> tree = tree(random, x, y, z, mask.distance(x, z));
            if (tree == null) continue;
            features.getOrEmpty(tree).ifPresent(f -> f.generate(world, this, random, new BlockPos(x, y, z)));
        }

        // Grass and ferns and the odd flower underfoot.
        for (int n = 0; n < 48; n++) {
            int x = pos.getStartX() + random.nextInt(16), z = pos.getStartZ() + random.nextInt(16);
            int y = world.getTopY(Heightmap.Type.WORLD_SURFACE_WG, x, z);
            BlockPos at = new BlockPos(x, y, z);
            BlockState under = world.getBlockState(at.down());
            if (!(under.isOf(Blocks.GRASS_BLOCK) || under.isOf(Blocks.MOSS_BLOCK)) || !world.getBlockState(at).isAir()) continue;
            double kind = land.kinds.sample(x / 200.0, z / 200.0);
            int roll = random.nextInt(100);
            BlockState plant = roll < 4 && y < 60 ? (random.nextBoolean() ? Blocks.CORNFLOWER : Blocks.OXEYE_DAISY).getDefaultState()
                    : roll < 6 && y < 60 ? Blocks.POPPY.getDefaultState()
                    : (y > 55 || kind > 0.15) && roll < 40 ? Blocks.FERN.getDefaultState()
                    : roll < 75 ? Blocks.GRASS.getDefaultState() : null;
            if (plant != null) world.setBlockState(at, plant, 2);
        }
    }

    private static boolean soil(StructureWorldAccess world, int x, int y, int z) {
        BlockState s = world.getBlockState(new BlockPos(x, y, z));
        return s.isOf(Blocks.GRASS_BLOCK) || s.isOf(Blocks.PODZOL) || s.isOf(Blocks.COARSE_DIRT) || s.isOf(Blocks.DIRT) || s.isOf(Blocks.MOSS_BLOCK);
    }

    /** Which tree grows here, if one does. */
    private RegistryKey<ConfiguredFeature<?, ?>> tree(Random random, int x, int y, int z, double d) {
        if (y >= land.snowLine(x, z) - 12) return null;
        // Thin at the town's edge, filling in as the land climbs.
        double density = LandShape.smooth(10, 48, d) * land.woods(x, z, y);
        double coast = land.seaward(x, z), kind = land.kinds.sample(x / 200.0, z / 200.0), cherry = land.cherries.sample(x / 110.0, z / 110.0);
        RegistryKey<ConfiguredFeature<?, ?>> pick;
        if (y > 112) {
            density *= 0.7;
            pick = random.nextInt(5) < 3 ? TreeConfiguredFeatures.SPRUCE : TreeConfiguredFeatures.PINE;
        } else if (coast > -0.3) {
            // Pines, on the cliffs over the sea.
            density *= 0.3;
            pick = TreeConfiguredFeatures.PINE;
        } else if (cherry > 0.4 && y < 90) {
            density *= 0.55;
            pick = TreeConfiguredFeatures.CHERRY;
        } else if (y > 52 || kind > 0.12) {
            // Cedar: tall, dark and close together.
            pick = random.nextInt(10) < 3 ? TreeConfiguredFeatures.MEGA_SPRUCE : TreeConfiguredFeatures.SPRUCE;
        } else {
            density *= 0.75;
            int r = random.nextInt(20);
            pick = r < 6 ? TreeConfiguredFeatures.OAK : r < 11 ? TreeConfiguredFeatures.BIRCH : r < 14 ? TreeConfiguredFeatures.FANCY_OAK : TreeConfiguredFeatures.DARK_OAK;
        }
        return random.nextDouble() < density * 0.6 ? pick : null;
    }

    private static void bambooStalk(StructureWorldAccess world, Random random, int x, int y, int z) {
        int tall = 8 + random.nextInt(8);
        for (int i = 0; i < tall; i++) {
            BlockPos at = new BlockPos(x, y + i, z);
            if (!world.getBlockState(at).isAir()) return;
            BambooLeaves leaves = i >= tall - 2 ? BambooLeaves.LARGE : i >= tall - 4 ? BambooLeaves.SMALL : BambooLeaves.NONE;
            world.setBlockState(at, Blocks.BAMBOO.getDefaultState().with(BambooBlock.AGE, 1).with(BambooBlock.LEAVES, leaves).with(BambooBlock.STAGE, 1), 2);
        }
    }

    /** A lump of rock half in the ground, mossy on its north side. */
    private static void boulder(StructureWorldAccess world, Random random, ChunkPos pos) {
        int x = pos.getStartX() + 3 + random.nextInt(10), z = pos.getStartZ() + 3 + random.nextInt(10);
        int y = world.getTopY(Heightmap.Type.WORLD_SURFACE_WG, x, z);
        if (y <= SEA + 1 || !soil(world, x, y - 1, z)) return;
        double r = 1.3 + random.nextDouble() * 1.7;
        int ri = (int) Math.ceil(r);
        BlockState[] stone = {Blocks.STONE.getDefaultState(), Blocks.ANDESITE.getDefaultState(), Blocks.COBBLESTONE.getDefaultState()};
        for (int dx = -ri; dx <= ri; dx++) {
            for (int dy = -ri; dy <= ri; dy++) {
                for (int dz = -ri; dz <= ri; dz++) {
                    double q = dx * dx / (r * r) + dy * dy / (r * r * 0.6) + dz * dz / (r * r);
                    if (q > 1 + random.nextDouble() * 0.15) continue;
                    BlockState s = dz < 0 && dy >= 0 && random.nextInt(3) == 0 ? Blocks.MOSSY_COBBLESTONE.getDefaultState() : stone[random.nextInt(stone.length)];
                    world.setBlockState(new BlockPos(x + dx, y + dy - 1, z + dz), s, 2);
                }
            }
        }
    }

    /** A shrine gate on a hilltop, with a stone lantern either side of the way through. */
    private void torii(StructureWorldAccess world, Random random, int x, int z, double d) {
        if (d < 30 || d > 300) return;
        int y = world.getTopY(Heightmap.Type.WORLD_SURFACE_WG, x, z);
        if (y < 30 || y > 120 || !soil(world, x, y - 1, z)) return;
        // Only somewhere level, and higher than round about it.
        for (int[] o : new int[][]{{-3, 0}, {3, 0}, {0, -3}, {0, 3}}) {
            int h = world.getTopY(Heightmap.Type.WORLD_SURFACE_WG, x + o[0], z + o[1]);
            if (Math.abs(h - y) > 1) return;
        }
        for (int[] o : new int[][]{{-14, 0}, {14, 0}, {0, -14}, {0, 14}}) {
            if (land.top(x + o[0], z + o[1]) > y) return;
        }
        boolean alongX = random.nextBoolean();
        BlockState red = Blocks.RED_CONCRETE.getDefaultState(), black = Blocks.BLACKSTONE.getDefaultState(), slab = Blocks.BLACKSTONE_SLAB.getDefaultState();
        for (int side : new int[]{-2, 2}) {
            for (int h = 0; h < 5; h++) world.setBlockState(at(x, y + h, z, side, 0, alongX), red, 2);
        }
        for (int s = -2; s <= 2; s++) world.setBlockState(at(x, y + 3, z, s, 0, alongX), red, 2);
        for (int s = -3; s <= 3; s++) world.setBlockState(at(x, y + 5, z, s, 0, alongX), black, 2);
        world.setBlockState(at(x, y + 6, z, -3, 0, alongX), slab, 2);
        world.setBlockState(at(x, y + 6, z, 3, 0, alongX), slab, 2);
        world.setBlockState(at(x, y + 4, z, 0, 0, alongX), red, 2);
        // The way up to it, and a lantern each side.
        for (int f = -4; f <= 4; f++) {
            BlockPos step = at(x, y - 1, z, 0, f, alongX);
            if (soil(world, step.getX(), step.getY(), step.getZ())) world.setBlockState(step, Blocks.GRAVEL.getDefaultState(), 2);
        }
        for (int side : new int[]{-2, 2}) {
            BlockPos foot = at(x, y, z, side, 3, alongX);
            world.setBlockState(foot, Blocks.STONE_BRICK_WALL.getDefaultState(), 2);
            world.setBlockState(foot.up(), Blocks.LANTERN.getDefaultState(), 2);
        }
    }

    /** A spot across (and along) a gate that faces either way. */
    private static BlockPos at(int x, int y, int z, int across, int along, boolean alongX) {
        return alongX ? new BlockPos(x + along, y, z + across) : new BlockPos(x + across, y, z + along);
    }

    // ------------------------------------------------------------------ the rest of a generator

    @Override
    public StructurePlacementCalculator createStructurePlacementCalculator(RegistryWrapper<StructureSet> structureSets, NoiseConfig noiseConfig, long seed) {
        // No villages or anything else of the game's own out here.
        return StructurePlacementCalculator.create(noiseConfig, seed, biomeSource, Stream.empty());
    }

    @Override
    public void carve(ChunkRegion region, long seed, NoiseConfig noiseConfig, BiomeAccess biomes, StructureAccessor structures, Chunk chunk, GenerationStep.Carver carver) {
    }

    @Override
    public void buildSurface(ChunkRegion region, StructureAccessor structures, NoiseConfig noiseConfig, Chunk chunk) {
    }

    @Override
    public void populateEntities(ChunkRegion region) {
    }

    @Override
    public int getWorldHeight() {
        return WORLD_HEIGHT;
    }

    @Override
    public int getSeaLevel() {
        return SEA;
    }

    @Override
    public int getMinimumY() {
        return BOTTOM;
    }

    @Override
    public int getHeight(int x, int z, Heightmap.Type type, HeightLimitView world, NoiseConfig noiseConfig) {
        int top = land.top(x, z);
        boolean wet = type == Heightmap.Type.WORLD_SURFACE_WG || type == Heightmap.Type.WORLD_SURFACE || type == Heightmap.Type.MOTION_BLOCKING || type == Heightmap.Type.MOTION_BLOCKING_NO_LEAVES;
        return (wet ? Math.max(top, SEA) : top) + 1;
    }

    @Override
    public VerticalBlockSample getColumnSample(int x, int z, HeightLimitView world, NoiseConfig noiseConfig) {
        int bottom = world.getBottomY(), top = land.top(x, z);
        BlockState[] states = new BlockState[world.getHeight()];
        for (int i = 0; i < states.length; i++) {
            int y = bottom + i;
            states[i] = y == bottom ? BEDROCK : y <= top ? rock(x, y, z) : y <= SEA ? WATER : AIR;
        }
        return new VerticalBlockSample(bottom, states);
    }

    @Override
    public void getDebugHudText(List<String> text, NoiseConfig noiseConfig, BlockPos pos) {
        text.add(String.format("Chinetsu land: %.1f high, %.0f from the map, %.2f to the sea", land.height(pos.getX(), pos.getZ()),
                TownMask.current().distance(pos.getX(), pos.getZ()), land.seaward(pos.getX(), pos.getZ())));
    }
}
