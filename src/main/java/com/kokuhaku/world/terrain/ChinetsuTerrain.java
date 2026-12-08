package com.kokuhaku.world.terrain;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.block.BambooBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.PillarBlock;
import net.minecraft.block.SnowBlock;
import net.minecraft.block.StairsBlock;
import net.minecraft.block.VineBlock;
import net.minecraft.block.enums.BambooLeaves;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.structure.StructureSet;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;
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
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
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
    public static final int GRADE = 20, SEA = 19;
    private static final int BOTTOM = -64, WORLD_HEIGHT = 384;

    private static final BlockState AIR = Blocks.AIR.getDefaultState(), BEDROCK = Blocks.BEDROCK.getDefaultState(),
            DEEPSLATE = Blocks.DEEPSLATE.getDefaultState(),
            DIRT = Blocks.DIRT.getDefaultState(), GRASS = Blocks.GRASS_BLOCK.getDefaultState(), WATER = Blocks.WATER.getDefaultState(),
            SAND = Blocks.SAND.getDefaultState(), SANDSTONE = Blocks.SANDSTONE.getDefaultState(), GRAVEL = Blocks.GRAVEL.getDefaultState(),
            CLAY = Blocks.CLAY.getDefaultState(), SNOW_BLOCK = Blocks.SNOW_BLOCK.getDefaultState(), MUD = Blocks.MUD.getDefaultState(),
            COARSE = Blocks.COARSE_DIRT.getDefaultState(), PODZOL = Blocks.PODZOL.getDefaultState(), MOSS = Blocks.MOSS_BLOCK.getDefaultState(),
            PATH = Blocks.DIRT_PATH.getDefaultState(), RICE = Blocks.SEAGRASS.getDefaultState();
    /**
     * Bands of rock, bottom to top, repeating: what a cliff face shows. Grey tuff for the most part, with darker
     * and paler bands and the odd warm one. Never plain stone or andesite: the map's own texture pack makes those
     * into the dark cladding panels its buildings are faced with, which on a mountain look like a patchwork of walls.
     */
    private static final BlockState[] STRATA = {Blocks.TUFF.getDefaultState(), Blocks.TUFF.getDefaultState(), DEEPSLATE, Blocks.TUFF.getDefaultState(),
            Blocks.TUFF.getDefaultState(), Blocks.CALCITE.getDefaultState(), Blocks.TUFF.getDefaultState(), Blocks.TUFF.getDefaultState(),
            Blocks.DRIPSTONE_BLOCK.getDefaultState(), Blocks.TUFF.getDefaultState(), DEEPSLATE, Blocks.TUFF.getDefaultState()};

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
        // The chunk and a block round it, for slopes.
        int[] tops = new int[18 * 18];
        for (int i = 0; i < 18; i++) {
            for (int j = 0; j < 18; j++) tops[i * 18 + j] = land.top(x0 + i - 1, z0 + j - 1);
        }
        for (int lx = 0; lx < 16; lx++) {
            for (int lz = 0; lz < 16; lz++) {
                int x = x0 + lx, z = z0 + lz, g = (lx + 1) * 18 + (lz + 1), top = tops[g];
                int slope = 0, drop = 0;
                for (int[] n : new int[][]{{-1, 0}, {1, 0}, {0, -1}, {0, 1}}) {
                    int next = tops[g + n[0] * 18 + n[1]];
                    slope = Math.max(slope, Math.abs(top - next));
                    drop = Math.max(drop, top - next);
                }
                column(chunk, x, z, lx, lz, top, slope, drop, land.field(x, z));
            }
        }
        Heightmap.populateHeightmaps(chunk, EnumSet.of(Heightmap.Type.OCEAN_FLOOR_WG, Heightmap.Type.WORLD_SURFACE_WG));
        return CompletableFuture.completedFuture(chunk);
    }

    private void set(Chunk chunk, int lx, int y, int lz, BlockState state) {
        int index = chunk.getSectionIndex(y);
        if (index < 0 || index >= chunk.getSectionArray().length) return;
        ChunkSection section = chunk.getSection(index);
        section.setBlockState(lx, y & 15, lz, state, false);
    }

    private void column(Chunk chunk, int x, int z, int lx, int lz, int top, int slope, int drop, LandShape.Field field) {
        int bottom = chunk.getBottomY();
        set(chunk, lx, bottom, lz, BEDROCK);
        for (int y = bottom + 1; y <= top; y++) set(chunk, lx, y, lz, rock(x, y, z));
        double coast = land.seaward(x, z);
        double patch = land.patches.sample(x / 18.0, z / 18.0);
        int snow = land.snowLine(x, z);
        boolean steep = slope >= 4 || slope >= 3 && top > 110;
        if (top < SEA) {
            // The sea floor: sand in the shallows, gravel and clay further out. A river's bed is gravel and sand.
            BlockState floor = coast < -0.25 ? (patch > 0.1 ? GRAVEL : patch < -0.4 ? CLAY : SAND)
                    : top >= SEA - 4 ? SAND : patch > 0.35 ? CLAY : patch < -0.25 ? GRAVEL : SAND;
            for (int y = top - 2; y <= top; y++) set(chunk, lx, y, lz, floor);
            for (int y = top + 1; y <= SEA; y++) set(chunk, lx, y, lz, WATER);
            return;
        }
        if (field != null) {
            if (field.bank()) {
                // The banks are built up on dry stone, which shows where a field steps down to the next.
                for (int y = top - 6; y < top - 1; y++) set(chunk, lx, y, lz, wallStone(x, y, z, y - (top - 6)));
                set(chunk, lx, top - 1, lz, DIRT);
                set(chunk, lx, top, lz, field.path() ? PATH : GRASS);
                return;
            }
            // Under the water, mud; and in it, rows of rice, unless the field's lying fallow.
            for (int y = top - 3; y < top; y++) set(chunk, lx, y, lz, y >= top - 2 ? MUD : DIRT);
            boolean row = Math.floorMod(field.rowsAlongX() ? z : x, 2) == 0;
            set(chunk, lx, top, lz, row && !field.fallow() ? RICE : WATER);
            return;
        }
        if (top <= SEA + 2 && coast > -0.22 && !steep || top > SEA + 3 && coast > 0.03 && slope < 3) {
            // A beach, or the top of a stack out in the water.
            if (top > SEA + 3) {
                set(chunk, lx, top, lz, GRASS);
                return;
            }
            for (int y = top - 4; y <= top; y++) set(chunk, lx, y, lz, y >= top - 2 ? SAND : SANDSTONE);
            // Where a path comes down to the sea, boards laid over the sand, down to the water.
            if (land.trail(x, z) < 8 && onShore(x, z)) set(chunk, lx, top + 1, lz, BOARDS);
            return;
        }
        if (top >= snow) {
            set(chunk, lx, top, lz, SNOW_BLOCK);
            if (slope < 3) set(chunk, lx, top + 1, lz, Blocks.SNOW.getDefaultState().with(SnowBlock.LAYERS, 1 + Math.floorMod(x * 31 + z * 17, 3)));
            return;
        }
        if (drop >= 2 && top < 110 && land.country().yardWall(x, z)) {
            // Where one of a hamlet's yards steps down to the next, or to the land, a wall of fitted stones holds it up.
            for (int y = top - drop + 1; y < top; y++) set(chunk, lx, y, lz, wallStone(x, y, z, y - (top - drop)));
            set(chunk, lx, top, lz, GRASS);
            return;
        }
        double trail = land.trail(x, z);
        if (trail < 1.9 && slope <= 2 && !pastShore(x, z)) {
            // A path out of town: worn bare down the middle, and to loose earth and gravel along its sides.
            int wear = Math.floorMod(x * 29 + z * 47, 10);
            BlockState worn = trail < 1.0 || wear < 3 ? PATH : wear < 6 ? COARSE : wear < 7 ? GRAVEL : GRASS;
            if (slope == 2 && worn == PATH) worn = COARSE;
            for (int y = top - 3; y < top; y++) set(chunk, lx, y, lz, DIRT);
            set(chunk, lx, top, lz, worn);
            return;
        }
        if (slope >= 2 && top < 110 && land.townBank(x, z)) {
            // The bank down from the town. Where it steps, the step is a wall of fitted stones, the way a hillside's
            // terraced here, gone green in the joints; at its foot, and on the slopes between, it's grass.
            if (drop > WALL_HIGHEST) {
                // Too high for anyone to have walled: the rock, where the map's own cliff carries on out into the country.
                for (int y = top - drop + 1; y < top; y++) set(chunk, lx, y, lz, crag(x, y, z));
                set(chunk, lx, top, lz, patch > 0.1 ? MOSS : GRASS);
                return;
            }
            if (drop >= 2) {
                for (int y = top - drop + 1; y < top; y++) set(chunk, lx, y, lz, wallStone(x, y, z, y - (top - drop)));
                set(chunk, lx, top, lz, Math.floorMod(x * 13 + z * 7 + top, 10) < 2 ? MOSS : GRASS);
                return;
            }
            for (int y = top - 3; y < top; y++) set(chunk, lx, y, lz, DIRT);
            set(chunk, lx, top, lz, slope >= 3 && patch > 0.2 ? MOSS : GRASS);
            return;
        }
        if (steep) {
            face(chunk, x, z, lx, lz, top, drop, patch);
            return;
        }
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

    /**
     * A rock face: the bands of the rock, broken up the way a real one is, with darker stones where it's fractured,
     * the odd pale one, damp moss in streaks down it, and moss and grass along its lip where soil's caught. Bare
     * banded rock on its own reads as a wall from any distance.
     */
    private void face(Chunk chunk, int x, int z, int lx, int lz, int top, int drop, double patch) {
        int from = Math.max(top - Math.max(drop, 3), chunk.getBottomY() + 1);
        // Streaks: narrow, running down the face, where water comes over the lip.
        boolean streak = land.detail.sample(x / 3.5 + 101, z / 3.5 - 77) > 0.55;
        for (int y = from; y <= top; y++) {
            int h = x * 0x27d4eb2d ^ y * 0x165667b1 ^ z * 0x5bd1e995;
            h ^= h >>> 15;
            h *= 0x85ebca6b;
            h ^= h >>> 13;
            int roll = Math.floorMod(h, 100);
            BlockState s = null;
            if (streak && roll < 55 && top < 120) s = MOSS;
            else if (roll < 9) s = DEEP_COBBLE;
            else if (roll < 12) s = Blocks.SMOOTH_BASALT.getDefaultState();
            else if (roll < 14 && top < 110) s = MOSS;
            else if (roll < 16) s = CALCITE;
            if (s != null) set(chunk, lx, y, lz, s);
        }
        // The lip: where it's not too high, soil's caught on it and greened over.
        if (top < 110 && patch > -0.2) set(chunk, lx, top, lz, patch > 0.25 ? GRASS : MOSS);
    }

    /** The highest a terrace wall is built; a higher drop is left as rock. */
    private static final int WALL_HIGHEST = 8;

    private static final BlockState TUFF = Blocks.TUFF.getDefaultState(), DEEP_COBBLE = Blocks.COBBLED_DEEPSLATE.getDefaultState(),
            CALCITE = Blocks.CALCITE.getDefaultState(), DRIPSTONE = Blocks.DRIPSTONE_BLOCK.getDefaultState();

    /**
     * The stones of a dry-stone wall: rough grey stones, some darker, the odd pale or warm one, pale enough to show in
     * the shade of the bank. None of them the map's own stone or cobble: its texture pack makes those into the dark
     * panels its buildings are clad in, which in a wall in a hillside look like a basement showing.
     */
    private static final BlockState[] WALL = {TUFF, DEEP_COBBLE, TUFF, Blocks.STONE_BRICKS.getDefaultState(), TUFF, CALCITE, TUFF, DEEP_COBBLE,
            DRIPSTONE, TUFF, Blocks.STONE_BRICKS.getDefaultState(), TUFF};

    /** Bands of rock in a cliff by the town, of the same stones, so the map's cliffs and the country's are one rock. */
    private static final BlockState[] CRAG = {TUFF, TUFF, DRIPSTONE, TUFF, DEEP_COBBLE, TUFF, TUFF, CALCITE, TUFF, DRIPSTONE, TUFF, DEEP_COBBLE};

    /** The rock of a cliff by the town: in bands a block or two deep that wander a little, mossy here and there. */
    public static BlockState crag(int x, int y, int z) {
        int wander = Math.floorMod(Math.floorDiv(x, 6) * 0x2c1b3c6d ^ Math.floorDiv(z, 6) * 0x297a2d39, 3);
        int h = x * 0x27d4eb2d ^ y * 0x165667b1 ^ z * 0x5bd1e995;
        h ^= h >>> 15;
        h *= 0x85ebca6b;
        h ^= h >>> 13;
        int roll = Math.floorMod(h, 100);
        if (roll < 9) return MOSS;
        if (roll < 15) return DEEP_COBBLE;
        return CRAG[Math.floorMod(Math.floorDiv(y + wander, 2) * 5, CRAG.length)];
    }

    /**
     * One stone of a dry-stone wall: stones two wide, each course set over the joints of the one below, the colour
     * changing stone to stone, and mossier near the foot where it stays damp.
     */
    public static BlockState wallStone(int x, int y, int z, int up) {
        int shift = y & 1;
        int h = Math.floorDiv(x + shift, 2) * 0x27d4eb2d ^ y * 0x165667b1 ^ Math.floorDiv(z + shift, 2) * 0x5bd1e995;
        h ^= h >>> 15;
        h *= 0x85ebca6b;
        h ^= h >>> 13;
        BlockState s = WALL[Math.floorMod(h, WALL.length)];
        if (up <= 1 && Math.floorMod(h >>> 8, 3) == 0) s = MOSS;
        return s;
    }

    // ------------------------------------------------------------------ things on it

    @Override
    public void generateFeatures(StructureWorldAccess world, Chunk chunk, StructureAccessor structures) {
        ChunkPos pos = chunk.getPos();
        TownMask mask = TownMask.current();
        if (mask.kept(pos.x, pos.z)) return;
        Random random = features(seed, pos.x, pos.z);
        Registry<ConfiguredFeature<?, ?>> features = world.getRegistryManager().get(RegistryKeys.CONFIGURED_FEATURE);
        int cx = pos.getStartX() + 8, cz = pos.getStartZ() + 8;
        double d = mask.distance(cx, cz);
        Country country = land.country();
        if (d < 6) {
            country.build(world, pos);
            return;
        }
        // The shrine gate's throw comes first whatever happens, so the game can still find the gates by it.
        boolean gate = random.nextInt(16) == 0;
        boolean settled = country.settled(cx, cz, 14);
        if (gate && !settled) torii(world, random, cx, cz, d);
        if (random.nextInt(3) == 0 && !settled) boulder(world, random, pos);

        // Bamboo, in thickets by the fields.
        if (land.bamboo.sample(cx / 70.0, cz / 70.0) > 0.45 && d > 12) {
            for (int n = 0; n < 34; n++) {
                int x = pos.getStartX() + random.nextInt(16), z = pos.getStartZ() + random.nextInt(16);
                int y = world.getTopY(Heightmap.Type.WORLD_SURFACE_WG, x, z);
                if (y < 62 && land.seaward(x, z) < -0.15 && land.field(x, z) == null && land.trail(x, z) > 3 && !country.settled(x, z, 3) && soil(world, x, y - 1, z)) bambooStalk(world, random, x, y, z);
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

        riverside(world, random, pos);
        ivy(world, random, pos);
        if (random.nextInt(4) == 0 && !settled) fallenLog(world, random, pos, d);
        if (d < 100) bank(world, random, pos);
        trailhead(world, pos);
        shoreEnd(world, pos);
        country.build(world, pos);

        // Grass and ferns and the odd flower underfoot.
        for (int n = 0; n < 48; n++) {
            int x = pos.getStartX() + random.nextInt(16), z = pos.getStartZ() + random.nextInt(16);
            int y = world.getTopY(Heightmap.Type.WORLD_SURFACE_WG, x, z);
            BlockPos at = new BlockPos(x, y, z);
            BlockState under = world.getBlockState(at.down());
            if (!(under.isOf(Blocks.GRASS_BLOCK) || under.isOf(Blocks.MOSS_BLOCK)) || !world.getBlockState(at).isAir() || country.hamlet(x, z) != null) continue;
            double kind = land.kinds.sample(x / 200.0, z / 200.0);
            int roll = random.nextInt(100);
            BlockState plant = roll < 4 && y < 60 ? (random.nextBoolean() ? Blocks.CORNFLOWER : Blocks.OXEYE_DAISY).getDefaultState()
                    : roll < 6 && y < 60 ? Blocks.POPPY.getDefaultState()
                    : (y > 55 || kind > 0.15) && roll < 40 ? Blocks.FERN.getDefaultState()
                    : roll < 75 ? Blocks.GRASS.getDefaultState() : null;
            if (plant != null) world.setBlockState(at, plant, 2);
        }
    }

    /** The dice a chunk's things are placed with. The first throw says whether a shrine gate is tried there. */
    private static Random features(long seed, int cx, int cz) {
        return Random.create(seed ^ (cx * 341873128712L + cz * 132897987541L));
    }

    /**
     * Whether a shrine gate may stand in the middle of this chunk. Only may: the hilltop has to suit it too. It lets
     * the game look for the gates without searching the ground for them.
     */
    public static boolean mayHaveShrine(int cx, int cz) {
        return features(SEED, cx, cz).nextInt(16) == 0;
    }

    private static boolean soil(StructureWorldAccess world, int x, int y, int z) {
        BlockState s = world.getBlockState(new BlockPos(x, y, z));
        return s.isOf(Blocks.GRASS_BLOCK) || s.isOf(Blocks.PODZOL) || s.isOf(Blocks.COARSE_DIRT) || s.isOf(Blocks.DIRT) || s.isOf(Blocks.MOSS_BLOCK);
    }

    /** Which tree grows here, if one does. */
    private RegistryKey<ConfiguredFeature<?, ?>> tree(Random random, int x, int y, int z, double d) {
        if (y >= land.snowLine(x, z) - 12 || land.field(x, z) != null || land.trail(x, z) < 3.5 || land.country().settled(x, z, 7)) return null;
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

    /** Reeds along the river banks and lily pads on the still water by them. */
    private void riverside(StructureWorldAccess world, Random random, ChunkPos pos) {
        for (int n = 0; n < 40; n++) {
            int x = pos.getStartX() + random.nextInt(16), z = pos.getStartZ() + random.nextInt(16);
            if (land.seaward(x, z) > -0.25) continue;
            int y = world.getTopY(Heightmap.Type.WORLD_SURFACE_WG, x, z);
            BlockPos at = new BlockPos(x, y, z), under = at.down();
            BlockState ground = world.getBlockState(under);
            if (ground.isOf(Blocks.WATER) && y - 1 == SEA) {
                // Only in the shallows, near a bank.
                if (random.nextInt(3) == 0 && !world.getBlockState(under.down(2)).isOf(Blocks.WATER)) world.setBlockState(at, Blocks.LILY_PAD.getDefaultState(), 2);
            } else if (y - 1 <= SEA + 1 && (ground.isOf(Blocks.GRASS_BLOCK) || ground.isOf(Blocks.SAND) || ground.isOf(Blocks.DIRT)) && world.getBlockState(at).isAir()) {
                boolean wet = false;
                for (BlockPos side : new BlockPos[]{under.north(), under.south(), under.east(), under.west()}) wet |= world.getFluidState(side).isStill();
                if (!wet) continue;
                int tall = 1 + random.nextInt(3);
                for (int i = 0; i < tall; i++) world.setBlockState(at.up(i), Blocks.SUGAR_CANE.getDefaultState(), 2);
            }
        }
    }

    /**
     * The bank down from the town, grown over: ivy hanging down its stone walls, shrubs along the terraces and at the
     * foot of the walls, and ferns where it's damp.
     */
    private void bank(StructureWorldAccess world, Random random, ChunkPos pos) {
        BlockPos.Mutable at = new BlockPos.Mutable();
        for (int n = 0; n < 40; n++) {
            int x = pos.getStartX() + random.nextInt(16), z = pos.getStartZ() + random.nextInt(16);
            // Not right up against the map, so nothing reaches into it.
            if (TownMask.current().distance(x, z) < 2 || !land.townBank(x, z) || land.field(x, z) != null || land.trail(x, z) < 2.5) continue;
            int y = world.getTopY(Heightmap.Type.WORLD_SURFACE_WG, x, z) - 1;
            if (y <= SEA + 1 || !soil(world, x, y, z)) continue;
            Direction down = null;
            int fall = 0;
            for (Direction dir : Direction.Type.HORIZONTAL) {
                int below = world.getTopY(Heightmap.Type.WORLD_SURFACE_WG, x + dir.getOffsetX(), z + dir.getOffsetZ()) - 1;
                if (y - below > fall) {
                    fall = y - below;
                    down = dir;
                }
            }
            if (fall >= 3) {
                // A wall: ivy down its face from the top, some of the way.
                if (random.nextInt(3) == 0) continue;
                int hang = 1 + random.nextInt(fall - 1);
                for (int i = 1; i <= hang; i++) {
                    at.set(x + down.getOffsetX(), y - i + 1, z + down.getOffsetZ());
                    if (!world.getBlockState(at).isAir()) break;
                    world.setBlockState(at, Blocks.VINE.getDefaultState().with(VineBlock.getFacingProperty(down.getOpposite()), true), 2);
                }
            } else if (random.nextInt(4) == 0 && world.getBlockState(at.set(x, y + 1, z)).isAir()) {
                // A shrub: a few leaves on a stub of wood, kept from falling away.
                boolean azalea = random.nextInt(3) == 0;
                BlockState leaves = (azalea ? (random.nextBoolean() ? Blocks.FLOWERING_AZALEA_LEAVES : Blocks.AZALEA_LEAVES) : Blocks.OAK_LEAVES)
                        .getDefaultState().with(net.minecraft.block.LeavesBlock.PERSISTENT, true);
                world.setBlockState(at.set(x, y + 1, z), Blocks.OAK_LOG.getDefaultState(), 2);
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        for (int dy = 1; dy <= 2; dy++) {
                            if (dy == 2 && (dx != 0 && dz != 0 || random.nextInt(3) == 0)) continue;
                            if (dy == 1 && dx == 0 && dz == 0) continue;
                            if (dx != 0 && dz != 0 && random.nextInt(2) == 0) continue;
                            at.set(x + dx, y + dy, z + dz);
                            if (world.getBlockState(at).isAir()) world.setBlockState(at, leaves, 2);
                        }
                    }
                }
            } else if (world.getBlockState(at.set(x, y + 1, z)).isAir()) {
                world.setBlockState(at, (random.nextInt(3) == 0 ? Blocks.FERN : Blocks.GRASS).getDefaultState(), 2);
            }
        }
    }

    /**
     * Ivy down the country's rock faces, in curtains from the lip, and ferns and grass on what ledges there are.
     * Never down to where anyone's head would be at the foot of it.
     */
    private void ivy(StructureWorldAccess world, Random random, ChunkPos pos) {
        BlockPos.Mutable at = new BlockPos.Mutable();
        for (int n = 0; n < 24; n++) {
            int x = pos.getStartX() + random.nextInt(16), z = pos.getStartZ() + random.nextInt(16);
            int y = world.getTopY(Heightmap.Type.OCEAN_FLOOR_WG, x, z) - 1;
            if (y <= SEA + 2 || y >= land.snowLine(x, z) - 6 || y > 150) continue;
            BlockState lip = world.getBlockState(at.set(x, y, z));
            if (lip.isOf(Blocks.SNOW_BLOCK) || lip.isOf(Blocks.DIRT_PATH)) continue;
            for (Direction d : Direction.Type.HORIZONTAL) {
                int nx = x + d.getOffsetX(), nz = z + d.getOffsetZ();
                int below = world.getTopY(Heightmap.Type.OCEAN_FLOOR_WG, nx, nz) - 1;
                if (y - below < 5 || land.trail(nx, nz) < 3) continue;
                int length = 3 + random.nextInt(Math.min(12, y - below - 3));
                BlockState vine = Blocks.VINE.getDefaultState().with(VineBlock.getFacingProperty(d.getOpposite()), true);
                for (int i = 1; i <= length; i++) {
                    if (y - i <= below + 2) break;
                    at.set(nx, y - i + 1, nz);
                    if (!world.getBlockState(at).isAir() || !world.getBlockState(at.offset(d.getOpposite())).isOpaqueFullCube(world, at.offset(d.getOpposite()))) break;
                    world.setBlockState(at, vine, 2);
                }
                break;
            }
        }
    }

    /** Where a path leaves the town, a stone lantern either side of it. */
    private void trailhead(StructureWorldAccess world, ChunkPos pos) {
        for (TownMask.Trail t : TownMask.current().trails()) {
            for (int side : new int[]{-1, 1}) {
                double[] p = t.at(5);
                int x = (int) Math.floor(p[0] - t.dz() * side * 2.6), z = (int) Math.floor(p[1] + t.dx() * side * 2.6);
                if (x >> 4 != pos.x || z >> 4 != pos.z || TownMask.current().distance(x, z) < 2) continue;
                int y = world.getTopY(Heightmap.Type.WORLD_SURFACE_WG, x, z);
                BlockPos foot = new BlockPos(x, y, z);
                if (!soil(world, x, y - 1, z) && !world.getBlockState(foot.down()).isOf(Blocks.GRAVEL)) continue;
                world.setBlockState(foot, Blocks.COBBLED_DEEPSLATE_WALL.getDefaultState(), 2);
                world.setBlockState(foot.up(), Blocks.STONE_BRICK_WALL.getDefaultState(), 2);
                world.setBlockState(foot.up(2), Blocks.LANTERN.getDefaultState(), 2);
            }
        }
    }

    private static final BlockState BOARDS = Blocks.SPRUCE_SLAB.getDefaultState();

    /**
     * Where a path out of town comes to the sea: how far along it the beach starts, and how far the water; the way
     * down to the water from there, straight; and where the boards over the sand start. Paths that never reach the sea
     * have none of it.
     */
    private record Shore(double sand, double water, Direction seaward, int x, int z) {
        static final Shore NONE = new Shore(Double.MAX_VALUE, Double.MAX_VALUE, Direction.SOUTH, 0, 0);
    }

    private final Map<TownMask.Trail, Shore> shores = new ConcurrentHashMap<>();

    private Shore shore(TownMask.Trail t) {
        Shore known = shores.get(t);
        if (known != null) return known;
        TownMask mask = TownMask.current();
        double sand = Double.MAX_VALUE, water = Double.MAX_VALUE;
        for (double along = 0; along <= 130; along += 1) {
            double[] p = t.at(along);
            int x = (int) Math.floor(p[0]), z = (int) Math.floor(p[1]);
            if (mask.kept(x >> 4, z >> 4)) continue;
            int top = land.top(x, z);
            if (sand == Double.MAX_VALUE && top <= SEA + 2 && land.seaward(x, z) > -0.22) sand = along;
            if (top < SEA) {
                water = along;
                break;
            }
        }
        Shore out = Shore.NONE;
        if (water != Double.MAX_VALUE) {
            sand = Math.min(sand, water);
            double[] a = t.at(Math.max(0, sand - 4)), b = t.at(water);
            double[] start = t.at(Math.max(0, sand - 1));
            out = new Shore(sand, water, Direction.getFacing(b[0] - a[0], 0, b[1] - a[1]), (int) Math.floor(start[0]), (int) Math.floor(start[1]));
        }
        if (shores.size() > 64) shores.clear();
        shores.put(t, out);
        return out;
    }

    /** The path out of town nearest a spot. */
    private TownMask.Trail nearestTrail(int x, int z) {
        TownMask.Trail best = null;
        double near = Double.MAX_VALUE;
        for (TownMask.Trail t : TownMask.current().trails()) {
            double d = t.distance(x + 0.5, z + 0.5);
            if (d < near) {
                near = d;
                best = t;
            }
        }
        return best;
    }

    /** Whether the nearest path's already come down to the sea and ended by here. */
    private boolean pastShore(int x, int z) {
        TownMask.Trail t = nearestTrail(x, z);
        return t != null && t.along(x + 0.5, z + 0.5) > shore(t).sand() + 0.5;
    }

    /** Whether here's on the boards the nearest path goes down the beach on: three wide, straight down to the water. */
    private boolean onShore(int x, int z) {
        TownMask.Trail t = nearestTrail(x, z);
        if (t == null) return false;
        Shore s = shore(t);
        if (s == Shore.NONE) return false;
        Direction d = s.seaward();
        int dx = x - s.x(), dz = z - s.z();
        int along = dx * d.getOffsetX() + dz * d.getOffsetZ(), across = Math.abs(dx * d.getOffsetZ() - dz * d.getOffsetX());
        return along >= 0 && along <= s.water() - s.sand() + 6 && across <= 1;
    }

    /**
     * Where a path comes down to the sea: a bench beside it at the top of the beach, to sit and look out from, and a
     * stone lantern across from it to find the way back up by.
     */
    private void shoreEnd(StructureWorldAccess world, ChunkPos pos) {
        for (TownMask.Trail t : TownMask.current().trails()) {
            Shore s = shore(t);
            if (s == Shore.NONE || s.sand() < 12) continue;
            double[] p = t.at(s.sand() - 3), a = t.at(s.sand() - 5), b = t.at(s.sand() - 1);
            double hx = b[0] - a[0], hz = b[1] - a[1], len = Math.hypot(hx, hz);
            if (len < 0.5) continue;
            hx /= len;
            hz /= len;
            Direction seaward = s.seaward();
            int side = Math.floorMod((int) Math.floor(t.phase() * 100), 2) == 0 ? 1 : -1;
            // The lantern.
            int lx = (int) Math.floor(p[0] + hz * side * 2.6), lz = (int) Math.floor(p[1] - hx * side * 2.6);
            if (lx >> 4 == pos.x && lz >> 4 == pos.z) {
                int y = world.getTopY(Heightmap.Type.WORLD_SURFACE_WG, lx, lz);
                BlockPos foot = new BlockPos(lx, y, lz);
                if (y > SEA + 1 && (soil(world, lx, y - 1, lz) || world.getBlockState(foot.down()).isOf(Blocks.SAND))) {
                    world.setBlockState(foot, Blocks.COBBLED_DEEPSLATE_WALL.getDefaultState(), 2);
                    world.setBlockState(foot.up(), Blocks.STONE_BRICK_WALL.getDefaultState(), 2);
                    world.setBlockState(foot.up(2), Blocks.LANTERN.getDefaultState(), 2);
                }
            }
            // The bench, two seats long, out from the path's side, facing the sea.
            int bx = (int) Math.floor(p[0] - hz * side * 2.6), bz = (int) Math.floor(p[1] + hx * side * 2.6);
            if (bx >> 4 != pos.x || bz >> 4 != pos.z) continue;
            Direction out = Direction.getFacing(-hz * side, 0, hx * side);
            if (out.getAxis() == seaward.getAxis()) out = seaward.rotateYClockwise();
            int y = world.getTopY(Heightmap.Type.WORLD_SURFACE_WG, bx, bz);
            BlockPos first = new BlockPos(bx, y, bz), second = first.offset(out);
            if (y <= SEA + 1 || world.getTopY(Heightmap.Type.WORLD_SURFACE_WG, second.getX(), second.getZ()) != y) continue;
            boolean ground = true;
            for (BlockPos seat : new BlockPos[]{first, second}) {
                BlockState under = world.getBlockState(seat.down());
                ground &= (soil(world, seat.getX(), y - 1, seat.getZ()) || under.isOf(Blocks.SAND)) && world.getBlockState(seat).isAir();
            }
            if (!ground) continue;
            BlockState seat = Blocks.SPRUCE_STAIRS.getDefaultState().with(StairsBlock.FACING, seaward.getOpposite());
            world.setBlockState(first, seat, 2);
            world.setBlockState(second, seat, 2);
        }
    }

    /** A tree that came down a while ago and has gone green with moss where it lies. */
    private void fallenLog(StructureWorldAccess world, Random random, ChunkPos pos, double d) {
        int x = pos.getStartX() + 2 + random.nextInt(12), z = pos.getStartZ() + 2 + random.nextInt(12);
        int y = world.getTopY(Heightmap.Type.WORLD_SURFACE_WG, x, z);
        if (y <= SEA + 2 || land.woods(x, z, y) < 0.6 || LandShape.smooth(10, 48, d) < 0.8 || land.trail(x, z) < 9) return;
        boolean alongX = random.nextBoolean();
        int length = 3 + random.nextInt(4);
        BlockState log = (y > 52 ? Blocks.SPRUCE_LOG : random.nextBoolean() ? Blocks.OAK_LOG : Blocks.BIRCH_LOG).getDefaultState()
                .with(PillarBlock.AXIS, alongX ? Direction.Axis.X : Direction.Axis.Z);
        List<BlockPos> spots = new java.util.ArrayList<>();
        for (int i = 0; i < length; i++) {
            BlockPos at = alongX ? new BlockPos(x + i, y, z) : new BlockPos(x, y, z + i);
            // It lies flat on the ground, or not at all.
            if (world.getTopY(Heightmap.Type.WORLD_SURFACE_WG, at.getX(), at.getZ()) != y || !soil(world, at.getX(), y - 1, at.getZ())) return;
            spots.add(at);
        }
        for (BlockPos at : spots) {
            world.setBlockState(at, log, 2);
            if (random.nextInt(3) > 0) world.setBlockState(at.up(), Blocks.MOSS_CARPET.getDefaultState(), 2);
        }
    }

    /** A lump of rock half in the ground, mossy on its north side. */
    private void boulder(StructureWorldAccess world, Random random, ChunkPos pos) {
        int x = pos.getStartX() + 3 + random.nextInt(10), z = pos.getStartZ() + 3 + random.nextInt(10);
        int y = world.getTopY(Heightmap.Type.WORLD_SURFACE_WG, x, z);
        if (y <= SEA + 1 || !soil(world, x, y - 1, z) || land.field(x, z) != null || land.trail(x, z) < 6) return;
        double r = 1.3 + random.nextDouble() * 1.7;
        int ri = (int) Math.ceil(r);
        BlockState[] stone = {TUFF, TUFF, DEEP_COBBLE};
        for (int dx = -ri; dx <= ri; dx++) {
            for (int dy = -ri; dy <= ri; dy++) {
                for (int dz = -ri; dz <= ri; dz++) {
                    double q = dx * dx / (r * r) + dy * dy / (r * r * 0.6) + dz * dz / (r * r);
                    if (q > 1 + random.nextDouble() * 0.15) continue;
                    BlockState s = dz < 0 && dy >= 0 && random.nextInt(3) == 0 ? MOSS : stone[random.nextInt(stone.length)];
                    world.setBlockState(new BlockPos(x + dx, y + dy - 1, z + dz), s, 2);
                }
            }
        }
    }

    /** A shrine gate on a hilltop, with a stone lantern either side of the way through. */
    private void torii(StructureWorldAccess world, Random random, int x, int z, double d) {
        if (d < 30 || d > 300) return;
        int y = world.getTopY(Heightmap.Type.WORLD_SURFACE_WG, x, z);
        if (y < 30 || y > 120 || !soil(world, x, y - 1, z) || land.field(x, z) != null) return;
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
