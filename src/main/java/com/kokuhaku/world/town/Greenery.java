package com.kokuhaku.world.town;

import com.kokuhaku.world.terrain.TownMask;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.DoorBlock;
import net.minecraft.block.LeavesBlock;
import net.minecraft.block.TallPlantBlock;
import net.minecraft.block.TrapdoorBlock;
import net.minecraft.block.enums.BlockHalf;
import net.minecraft.block.VineBlock;
import net.minecraft.block.enums.DoubleBlockHalf;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.noise.SimplexNoiseSampler;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.Heightmap;
import net.minecraft.world.gen.feature.ConfiguredFeature;
import net.minecraft.world.gen.feature.TreeConfiguredFeatures;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * The map came with its lawns bare and every house the same. This grows things on it, once, when a run's town is
 * built: groves of trees and flowering bushes on the open grass round the town, wildflowers in drifts, long grass
 * along the edges, and ivy up some of the walls, so no two streets look alike.
 *
 * Nothing solid goes anywhere near where people walk, or on a road, or on the playing field.
 */
final class Greenery {
    /** How far past the town's own edges the open grass is worth seeing to. */
    private static final int AROUND = 80;
    private static final int X0 = Town.MIN_X - AROUND, X1 = Town.MAX_X + AROUND, Z0 = Town.MIN_Z - AROUND, Z1 = Town.MAX_Z + AROUND;
    /** The pitch by the school, kept clear for games. */
    private static final int PITCH_X0 = -548, PITCH_X1 = -478, PITCH_Z0 = -115, PITCH_Z1 = -2;
    /** Room kept round every path for anything you'd walk into. */
    private static final double PATH_ROOM = 2.5;

    private static final RegistryKey<ConfiguredFeature<?, ?>>[] GROVE = keys(TreeConfiguredFeatures.CHERRY, TreeConfiguredFeatures.CHERRY,
            TreeConfiguredFeatures.OAK, TreeConfiguredFeatures.FANCY_OAK, TreeConfiguredFeatures.BIRCH, TreeConfiguredFeatures.DARK_OAK, TreeConfiguredFeatures.PINE);
    private static final BlockState[] FLOWERS = {Blocks.DANDELION.getDefaultState(), Blocks.POPPY.getDefaultState(), Blocks.CORNFLOWER.getDefaultState(),
            Blocks.AZURE_BLUET.getDefaultState(), Blocks.OXEYE_DAISY.getDefaultState(), Blocks.ALLIUM.getDefaultState(), Blocks.PINK_TULIP.getDefaultState(),
            Blocks.WHITE_TULIP.getDefaultState(), Blocks.LILY_OF_THE_VALLEY.getDefaultState(), Blocks.BLUE_ORCHID.getDefaultState()};

    private final ServerWorld world;
    private final Random random;
    private final SimplexNoiseSampler groves, drifts, ivy;
    private final int w = X1 - X0 + 1, h = Z1 - Z0 + 1;
    /** Each column's top block's height, or MIN_VALUE where it isn't grass we can grow on. */
    private final int[] lawn = new int[w * h];
    private final int[] top = new int[w * h];
    private final boolean[] path = new boolean[w * h];
    private final BlockPos.Mutable cursor = new BlockPos.Mutable();

    @SafeVarargs
    private static RegistryKey<ConfiguredFeature<?, ?>>[] keys(RegistryKey<ConfiguredFeature<?, ?>>... keys) {
        return keys;
    }

    private Greenery(ServerWorld world) {
        this.world = world;
        random = Random.create(0x6772656E65727931L);
        groves = new SimplexNoiseSampler(random);
        drifts = new SimplexNoiseSampler(random);
        ivy = new SimplexNoiseSampler(random);
    }

    static void grow(ServerWorld world) {
        long started = System.currentTimeMillis();
        TREES.clear();
        TREE_BLOCKS.clear();
        Greenery g = new Greenery(world);
        g.survey();
        int faces = g.weather();
        int[] counts = g.plant();
        int boxes = g.windowBoxes(), roofs = g.roofs();
        com.kokuhaku.Kokuhaku.LOG.info("Greenery round the town: {} trees, {} bushes, {} flowers, {} grass, {} ivy, {} hillside columns weathered, {} window boxes, {} things on roofs, in {} ms",
                counts[0], counts[1], counts[2], counts[3], counts[4], faces, boxes, roofs, System.currentTimeMillis() - started);
    }

    private int at(int x, int z) {
        return (x - X0) * h + (z - Z0);
    }

    private boolean inside(int x, int z) {
        return x >= X0 && x <= X1 && z >= Z0 && z <= Z1;
    }

    /**
     * The map's hills were heaped up out of grass and dirt, so every steep side of them is a wall of bare dirt.
     * Weather those: rock where the ground drops away, in the same bands of stone as the hills beyond, and moss
     * over the top of the steepest, which is green down its sides as grass isn't.
     */
    private int weather() {
        int changed = 0;
        // The same stones as the country's rock: the map's texture pack makes plain stone, cobble and andesite into
        // the dark panels its buildings are clad in.
        BlockState[] rock = {Blocks.TUFF.getDefaultState(), Blocks.DRIPSTONE_BLOCK.getDefaultState(), Blocks.TUFF.getDefaultState(),
                Blocks.COBBLED_DEEPSLATE.getDefaultState(), Blocks.MOSS_BLOCK.getDefaultState(), Blocks.TUFF.getDefaultState()};
        for (int x = X0 + 1; x < X1; x++) {
            for (int z = Z0 + 1; z < Z1; z++) {
                int y = top[at(x, z)];
                if (y == Integer.MIN_VALUE || y > 80) continue;
                int lowest = y;
                for (Direction d : Direction.Type.HORIZONTAL) {
                    int n = top[at(x + d.getOffsetX(), z + d.getOffsetZ())];
                    if (n != Integer.MIN_VALUE) lowest = Math.min(lowest, n);
                }
                int drop = y - lowest;
                if (drop < 2) continue;
                BlockState surface = world.getBlockState(cursor.set(x, y, z));
                if (!surface.isOf(Blocks.GRASS_BLOCK) && !surface.isOf(Blocks.DIRT)) continue;
                boolean any = false;
                for (int yy = lowest + 1; yy < y; yy++) {
                    BlockState s = world.getBlockState(cursor.set(x, yy, z));
                    if (!s.isOf(Blocks.DIRT) && !s.isOf(Blocks.GRASS_BLOCK)) continue;
                    int band = Math.floorMod(yy / 3 + (int) Math.floor(2 * ivy.sample(x / 40.0, z / 40.0)), rock.length);
                    world.setBlockState(cursor, rock[Math.floorMod(band + (Math.floorMod(x * 31 + yy * 7 + z * 17, 9) == 0 ? 1 : 0), rock.length)], Block.NOTIFY_LISTENERS);
                    any = true;
                }
                if (drop >= 3 || drop == 2 && random.nextInt(3) > 0) world.setBlockState(cursor.set(x, y, z), Blocks.MOSS_BLOCK.getDefaultState(), Block.NOTIFY_LISTENERS);
                if (any || drop >= 2) changed++;
            }
        }
        return changed;
    }

    /** Where the grass is, how high everything is, and where people walk. */
    private void survey() {
        TownMask mask = TownMask.current();
        for (int x = X0; x <= X1; x++) {
            for (int z = Z0; z <= Z1; z++) {
                int i = at(x, z);
                lawn[i] = Integer.MIN_VALUE;
                if (!mask.kept(x >> 4, z >> 4)) {
                    top[i] = Integer.MIN_VALUE;
                    continue;
                }
                int y = world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
                top[i] = y;
                if (y > 80) continue; // under something high up: not out in the open
                if (!world.getBlockState(cursor.set(x, y, z)).isOf(Blocks.GRASS_BLOCK)) continue;
                if (x >= PITCH_X0 && x <= PITCH_X1 && z >= PITCH_Z0 && z <= PITCH_Z1) continue;
                lawn[i] = y;
            }
        }
        for (int[] seg : paths()) {
            double ax = seg[0], az = seg[1], bx = seg[2], bz = seg[3];
            int minX = (int) Math.floor(Math.min(ax, bx) - PATH_ROOM), maxX = (int) Math.ceil(Math.max(ax, bx) + PATH_ROOM);
            int minZ = (int) Math.floor(Math.min(az, bz) - PATH_ROOM), maxZ = (int) Math.ceil(Math.max(az, bz) + PATH_ROOM);
            double vx = bx - ax, vz = bz - az, len = vx * vx + vz * vz;
            for (int x = minX; x <= maxX; x++) {
                for (int z = minZ; z <= maxZ; z++) {
                    if (!inside(x, z)) continue;
                    double t = len == 0 ? 0 : Math.max(0, Math.min(1, ((x - ax) * vx + (z - az) * vz) / len));
                    double dx = x - (ax + vx * t), dz = z - (az + vz * t);
                    if (dx * dx + dz * dz <= PATH_ROOM * PATH_ROOM) path[at(x, z)] = true;
                }
            }
        }
    }

    /** Every walkway in the town's path network, as x1 z1 x2 z2. */
    private static List<int[]> paths() {
        List<int[]> nodes = new ArrayList<>(), segs = new ArrayList<>();
        try (InputStream in = Greenery.class.getResourceAsStream("/data/kokuhaku/town.txt")) {
            if (in == null) return segs;
            BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            for (String line; (line = r.readLine()) != null; ) {
                String[] f = line.trim().split("\\s+");
                if (f[0].equals("NODE")) nodes.add(new int[]{Integer.parseInt(f[1]), Integer.parseInt(f[3])});
                else if (f[0].equals("LINK")) {
                    int[] a = nodes.get(Integer.parseInt(f[1])), b = nodes.get(Integer.parseInt(f[2]));
                    segs.add(new int[]{a[0], a[1], b[0], b[1]});
                } else if (f[0].equals("HOME")) {
                    // A home's front door: walked through, though not in the links.
                    int x = Integer.parseInt(f[1]), z = Integer.parseInt(f[3]);
                    segs.add(new int[]{x, z, x, z});
                } else if (f[0].equals("CROSS")) {
                    segs.add(new int[]{Integer.parseInt(f[1]), Integer.parseInt(f[2]), Integer.parseInt(f[3]), Integer.parseInt(f[4])});
                }
            }
            for (int[] n : nodes) segs.add(new int[]{n[0], n[1], n[0], n[1]});
        } catch (IOException | RuntimeException e) {
            com.kokuhaku.Kokuhaku.LOG.warn("Couldn't read the town's paths for the greenery", e);
        }
        return segs;
    }

    // ---------------------------------------------------------------- the trees, once everything else is built

    /** How far from its trunk a tree's blocks can reach, and how high. */
    private static final int REACH = 7, HEIGHT = 22;
    /** Every tree grown this run: its blocks, and what each one is, to see later whether anything's been built through it. */
    private static final List<long[]> TREES = new ArrayList<>();
    private static final List<Block[]> TREE_BLOCKS = new ArrayList<>();

    private BlockState[] around(BlockPos base) {
        BlockState[] was = new BlockState[(2 * REACH + 1) * (2 * REACH + 1) * HEIGHT];
        int i = 0;
        for (int dx = -REACH; dx <= REACH; dx++) for (int dz = -REACH; dz <= REACH; dz++) for (int dy = 0; dy < HEIGHT; dy++) was[i++] = world.getBlockState(cursor.set(base.getX() + dx, base.getY() + dy, base.getZ() + dz));
        return was;
    }

    private void grown(BlockPos base, BlockState[] before) {
        List<Long> at = new ArrayList<>();
        List<Block> blocks = new ArrayList<>();
        int i = 0;
        for (int dx = -REACH; dx <= REACH; dx++) for (int dz = -REACH; dz <= REACH; dz++) for (int dy = 0; dy < HEIGHT; dy++) {
            BlockState now = world.getBlockState(cursor.set(base.getX() + dx, base.getY() + dy, base.getZ() + dz));
            if (now != before[i++] && !now.isAir()) {
                at.add(cursor.asLong());
                blocks.add(now.getBlock());
            }
        }
        TREES.add(at.stream().mapToLong(Long::longValue).toArray());
        TREE_BLOCKS.add(blocks.toArray(Block[]::new));
    }

    /**
     * Once the rest of the town is built, and again once the railway's through: a tree something's since been built
     * through, or cut back for, comes out altogether rather than stand there sliced; then whatever else was left
     * hanging is tidied away.
     */
    static void prune(ServerWorld world) {
        long started = System.currentTimeMillis();
        int felled = 0;
        BlockPos.Mutable m = new BlockPos.Mutable();
        boolean[] cut = new boolean[TREES.size()];
        for (int t = 0; t < TREES.size(); t++) {
            long[] at = TREES.get(t);
            Block[] was = TREE_BLOCKS.get(t);
            if (at.length == 0) continue;
            // Cut: its trunk built through, or more of its crown gone than a few leaves.
            int logs = 0, leaves = 0, crown = 0;
            for (int i = 0; i < at.length; i++) {
                // Another tree of the grove grown into it isn't a cut.
                BlockState now = world.getBlockState(m.set(at[i]));
                boolean gone = !now.isOf(was[i]) && !(now.getBlock() instanceof LeavesBlock) && !now.isIn(net.minecraft.registry.tag.BlockTags.LOGS);
                boolean leaf = was[i] instanceof LeavesBlock;
                if (leaf) crown++;
                if (gone && leaf) leaves++;
                else if (gone) logs++;
            }
            cut[t] = logs > 0 || leaves > Math.max(3, crown / 12);
        }
        // What the trees left standing are made of stays, where a felled one's crown ran into theirs.
        java.util.Set<Long> standing = new java.util.HashSet<>();
        for (int t = 0; t < TREES.size(); t++) if (!cut[t]) for (long p : TREES.get(t)) standing.add(p);
        for (int t = 0; t < TREES.size(); t++) {
            if (!cut[t]) continue;
            long[] at = TREES.get(t);
            Block[] was = TREE_BLOCKS.get(t);
            for (int i = 0; i < at.length; i++) {
                if (!standing.contains(at[i]) && world.getBlockState(m.set(at[i])).isOf(was[i])) world.setBlockState(m, Blocks.AIR.getDefaultState(), Block.NOTIFY_LISTENERS | Block.FORCE_STATE);
            }
            TREES.set(t, new long[0]);
            felled++;
        }
        int[] loose = Tidy.sweep(world);
        com.kokuhaku.Kokuhaku.LOG.info("Town tidied: {} trees something was built through taken out; {} hanging leaves and logs, {} loose ivy and {} other loose bits cleared, {} leaves kept from falling, in {} ms",
                felled, loose[0], loose[1], loose[2], loose[3], System.currentTimeMillis() - started);
    }

    /** True if every column within r of here is open lawn at this level, with no paths and nothing overhead. */
    private boolean clearing(int x, int z, int r, boolean solid) {
        int y = lawn[at(x, z)];
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                int ox = x + dx, oz = z + dz;
                if (!inside(ox, oz)) return false;
                int j = at(ox, oz);
                if (Math.abs(top[j] - y) > 1 || top[j] == Integer.MIN_VALUE) return false;
                if (solid && path[j]) return false;
            }
        }
        return true;
    }

    /** No wall or roof within this far, so a tree has room to spread. */
    private boolean open(int x, int z, int r, int y) {
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                int ox = x + dx, oz = z + dz;
                if (!inside(ox, oz) || top[at(ox, oz)] > y + 1 || top[at(ox, oz)] == Integer.MIN_VALUE) return false;
            }
        }
        return true;
    }

    private int[] plant() {
        int[] counts = new int[5];
        Registry<ConfiguredFeature<?, ?>> features = world.getRegistryManager().get(RegistryKeys.CONFIGURED_FEATURE);
        for (int x = X0; x <= X1; x++) {
            for (int z = Z0; z <= Z1; z++) {
                int i = at(x, z), y = lawn[i];
                if (y == Integer.MIN_VALUE) continue;
                BlockPos above = new BlockPos(x, y + 1, z);
                if (!world.getBlockState(above).isAir()) continue;
                // Groves where the noise is high; scattered trees elsewhere; the flowers come in drifts of one or two kinds.
                double grove = groves.sample(x / 48.0, z / 48.0), drift = drifts.sample(x / 22.0, z / 22.0);
                int roll = random.nextInt(1000);
                if (!path[i] && roll < (grove > 0.3 ? 40 : grove > 0 ? 8 : 2) && clearing(x, z, 2, true) && open(x, z, 4, y) && !nearDoor(x, y + 1, z, 4)
                        // Not where the railway's cut through, or its stops: they'd only fell it.
                        && !com.kokuhaku.game.Railway.nearTrack(x, z, 12)) {
                    RegistryKey<ConfiguredFeature<?, ?>> kind = GROVE[Math.floorMod((int) Math.floor(grove * 7 + x / 37 + z / 41), GROVE.length)];
                    BlockState[] before = around(above);
                    if (features.getOrEmpty(kind).map(f -> f.generate(world, world.getChunkManager().getChunkGenerator(), random, above)).orElse(false)) {
                        grown(above, before);
                        counts[0]++;
                        continue;
                    }
                }
                if (!path[i] && roll < (grove > 0.1 ? 70 : 18) && clearing(x, z, 1, true) && !nearDoor(x, y + 1, z, 3)) {
                    bush(above);
                    counts[1]++;
                    continue;
                }
                if (drift > 0.45 && random.nextInt(3) > 0) {
                    int kind = Math.floorMod((int) Math.floor(drifts.sample(x / 90.0 + 50, z / 90.0) * 9) + (random.nextInt(4) == 0 ? 1 : 0), FLOWERS.length);
                    world.setBlockState(above, FLOWERS[kind], Block.NOTIFY_LISTENERS);
                    counts[2]++;
                    continue;
                }
                // Long grass gathers where the mower doesn't go: under the trees, and along the edges.
                int grassy = grove > 0.1 ? 3 : clearing(x, z, 1, false) ? 9 : 4;
                if (random.nextInt(grassy) == 0) {
                    if (random.nextInt(6) == 0 && world.getBlockState(above.up()).isAir()) tall(above, random.nextBoolean() ? Blocks.TALL_GRASS : Blocks.LARGE_FERN);
                    else world.setBlockState(above, (random.nextInt(4) == 0 ? Blocks.FERN : Blocks.GRASS).getDefaultState(), Block.NOTIFY_LISTENERS);
                    counts[3]++;
                }
            }
        }
        counts[4] = ivy();
        return counts;
    }

    private static final BlockState[] POTTED = {Blocks.POTTED_RED_TULIP.getDefaultState(), Blocks.POTTED_PINK_TULIP.getDefaultState(),
            Blocks.POTTED_AZALEA_BUSH.getDefaultState(), Blocks.POTTED_FLOWERING_AZALEA_BUSH.getDefaultState(), Blocks.POTTED_FERN.getDefaultState(),
            Blocks.POTTED_POPPY.getDefaultState(), Blocks.POTTED_CORNFLOWER.getDefaultState(), Blocks.POTTED_OXEYE_DAISY.getDefaultState()};

    /**
     * Flower boxes under some of the upstairs windows: a shelf on the wall with pots on it, a different planting on
     * each house. Only upstairs, where nobody walks under them.
     */
    private int windowBoxes() {
        int placed = 0;
        for (int x = X0 + 1; x < X1; x++) {
            for (int z = Z0 + 1; z < Z1; z++) {
                int roof = top[at(x, z)];
                if (roof == Integer.MIN_VALUE || roof < 26 || roof > 70) continue;
                // Whose house this is decides whether it has boxes, and what grows in them.
                double house = ivy.sample(x / 11.0 + 200, z / 11.0);
                if (house < -0.1) continue;
                BlockState pot = POTTED[Math.floorMod((int) Math.floor(house * 23), POTTED.length)];
                for (Direction d : Direction.Type.HORIZONTAL) {
                    int ox = x + d.getOffsetX(), oz = z + d.getOffsetZ();
                    int outside = top[at(ox, oz)];
                    if (outside == Integer.MIN_VALUE || outside > 23) continue;
                    for (int y = 25; y < roof; y++) {
                        BlockState pane = world.getBlockState(cursor.set(x, y, z));
                        if (!pane.isOf(Blocks.GLASS_PANE) && !pane.isOf(Blocks.GLASS) && !pane.getBlock().getTranslationKey().contains("stained_glass")) continue;
                        BlockState sill = world.getBlockState(cursor.set(x, y - 1, z));
                        if (!sill.isOpaqueFullCube(world, cursor)) continue;
                        BlockPos shelf = new BlockPos(ox, y - 1, oz), above = shelf.up();
                        if (!world.getBlockState(shelf).isAir() || !world.getBlockState(above).isAir()) continue;
                        world.setBlockState(shelf, Blocks.SPRUCE_TRAPDOOR.getDefaultState().with(TrapdoorBlock.HALF, BlockHalf.TOP)
                                .with(TrapdoorBlock.FACING, d), Block.NOTIFY_LISTENERS);
                        world.setBlockState(above, random.nextInt(4) == 0 ? POTTED[random.nextInt(POTTED.length)] : pot, Block.NOTIFY_LISTENERS);
                        placed++;
                    }
                }
            }
        }
        return placed;
    }

    /** What collects on flat roofs: solar panels, an aerial, a water tank, air conditioners. Every roof gets something different. */
    private int roofs() {
        int placed = 0;
        for (int x = X0 + 2; x < X1 - 2; x++) {
            for (int z = Z0 + 2; z < Z1 - 2; z++) {
                int y = top[at(x, z)];
                if (y == Integer.MIN_VALUE || y < 26 || y > 70 || path[at(x, z)]) continue;
                int roll = random.nextInt(1000);
                if (roll >= 16) continue;
                // Flat, and roof all round, with nothing on it yet.
                boolean flat = true;
                for (int dx = -2; dx <= 2 && flat; dx++) {
                    for (int dz = -2; dz <= 2 && flat; dz++) {
                        int j = at(x + dx, z + dz);
                        flat = top[j] == y && !path[j] && world.getBlockState(cursor.set(x + dx, y + 1, z + dz)).isAir()
                                && world.getBlockState(cursor.set(x + dx, y, z + dz)).isOpaqueFullCube(world, cursor);
                    }
                }
                if (!flat) continue;
                if (roll < 5) {
                    // A bank of panels, two rows: the town's pack draws an iron trapdoor as a dark glazed panel.
                    boolean alongX = random.nextBoolean();
                    int length = 2 + random.nextInt(3);
                    BlockState panel = Blocks.IRON_TRAPDOOR.getDefaultState().with(TrapdoorBlock.HALF, BlockHalf.BOTTOM)
                            .with(TrapdoorBlock.FACING, alongX ? Direction.SOUTH : Direction.EAST);
                    for (int a = 0; a < length; a++) {
                        for (int b = 0; b < 2; b++) {
                            BlockPos at = alongX ? new BlockPos(x - 1 + a, y + 1, z + b - 1) : new BlockPos(x + b - 1, y + 1, z - 1 + a);
                            if (top[at(at.getX(), at.getZ())] == y && world.getBlockState(at).isAir()) world.setBlockState(at, panel, Block.NOTIFY_LISTENERS);
                        }
                    }
                } else if (roll < 7) {
                    // An aerial.
                    world.setBlockState(new BlockPos(x, y + 1, z), Blocks.IRON_BARS.getDefaultState(), Block.NOTIFY_LISTENERS);
                    world.setBlockState(new BlockPos(x, y + 2, z), Blocks.LIGHTNING_ROD.getDefaultState(), Block.NOTIFY_LISTENERS);
                } else if (roll < 9) {
                    // A water tank up on legs.
                    for (int a = 0; a < 2; a++) {
                        for (int b = 0; b < 2; b++) {
                            world.setBlockState(new BlockPos(x + a, y + 1, z + b), Blocks.IRON_BARS.getDefaultState(), Block.NOTIFY_LISTENERS);
                            world.setBlockState(new BlockPos(x + a, y + 2, z + b), Blocks.LIGHT_GRAY_CONCRETE.getDefaultState(), Block.NOTIFY_LISTENERS);
                            world.setBlockState(new BlockPos(x + a, y + 3, z + b), Blocks.SMOOTH_STONE_SLAB.getDefaultState(), Block.NOTIFY_LISTENERS);
                        }
                    }
                } else {
                    // A row of air conditioners' outdoor units.
                    boolean alongX = random.nextBoolean();
                    int length = 2 + random.nextInt(3);
                    for (int a = 0; a < length; a++) {
                        BlockPos at = alongX ? new BlockPos(x - 1 + a, y + 1, z) : new BlockPos(x, y + 1, z - 1 + a);
                        if (top[at(at.getX(), at.getZ())] == y && world.getBlockState(at).isAir())
                            world.setBlockState(at, Blocks.PISTON.getDefaultState().with(net.minecraft.state.property.Properties.FACING, Direction.UP), Block.NOTIFY_LISTENERS);
                    }
                }
                placed++;
            }
        }
        return placed;
    }

    /** A door within this many blocks: the map's shops and houses have more doors than the path network knows about. */
    private boolean nearDoor(int x, int y, int z, int r) {
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                for (int dy = -1; dy <= 2; dy++) {
                    if (world.getBlockState(cursor.set(x + dx, y + dy, z + dz)).getBlock() instanceof DoorBlock) return true;
                }
            }
        }
        return false;
    }

    private void tall(BlockPos at, Block plant) {
        world.setBlockState(at, plant.getDefaultState().with(TallPlantBlock.HALF, DoubleBlockHalf.LOWER), Block.NOTIFY_LISTENERS);
        world.setBlockState(at.up(), plant.getDefaultState().with(TallPlantBlock.HALF, DoubleBlockHalf.UPPER), Block.NOTIFY_LISTENERS);
    }

    /** A flowering shrub: azalea, or a clipped round of leaves, a block or two high. */
    private void bush(BlockPos at) {
        int kind = random.nextInt(5);
        if (kind < 2) {
            world.setBlockState(at, (kind == 0 ? Blocks.FLOWERING_AZALEA : Blocks.AZALEA).getDefaultState(), Block.NOTIFY_LISTENERS);
            return;
        }
        Block leaves = kind == 2 ? Blocks.FLOWERING_AZALEA_LEAVES : kind == 3 ? Blocks.AZALEA_LEAVES : Blocks.OAK_LEAVES;
        BlockState state = leaves.getDefaultState().with(LeavesBlock.PERSISTENT, true);
        world.setBlockState(at, state, Block.NOTIFY_LISTENERS);
        if (random.nextBoolean() && world.getBlockState(at.up()).isAir()) world.setBlockState(at.up(), state, Block.NOTIFY_LISTENERS);
        for (Direction d : Direction.Type.HORIZONTAL) {
            BlockPos side = at.offset(d);
            if (random.nextInt(3) == 0 && world.getBlockState(side).isAir() && inside(side.getX(), side.getZ()) && !path[at(side.getX(), side.getZ())]
                    && world.getBlockState(side.down()).isOf(Blocks.GRASS_BLOCK)) world.setBlockState(side, state, Block.NOTIFY_LISTENERS);
        }
    }

    /**
     * Ivy up the walls, in patches, so the houses that were all built alike don't stay that way. It hangs from above
     * head height, so nobody walking along the wall ends up climbing it; the rule that stops vines spreading keeps it there.
     */
    private int ivy() {
        int placed = 0;
        for (int x = X0 + 1; x < X1; x++) {
            for (int z = Z0 + 1; z < Z1; z++) {
                int ground = top[at(x, z)];
                if (ground == Integer.MIN_VALUE || ground > 30 || ivy.sample(x / 14.0, z / 14.0) < 0.35) continue;
                for (Direction d : Direction.Type.HORIZONTAL) {
                    int wx = x + d.getOffsetX(), wz = z + d.getOffsetZ();
                    if (top[at(wx, wz)] < ground + 5) continue;
                    if (nearDoor(x, ground + 1, z, 2)) break;
                    int length = 2 + random.nextInt(5);
                    for (int y = ground + 3; y < ground + 3 + length; y++) {
                        BlockPos spot = new BlockPos(x, y, z), wall = spot.offset(d);
                        if (!world.getBlockState(spot).isAir() || !world.getBlockState(wall).isSideSolidFullSquare(world, wall, d.getOpposite())) break;
                        world.setBlockState(spot, Blocks.VINE.getDefaultState().with(VineBlock.getFacingProperty(d), true), Block.NOTIFY_LISTENERS);
                        placed++;
                    }
                    break;
                }
            }
        }
        return placed;
    }
}
