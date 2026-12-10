package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.block.ChochinBlock;
import com.kokuhaku.block.ModBlocks;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.PlantBlock;
import net.minecraft.block.SlabBlock;
import net.minecraft.block.SnowBlock;
import net.minecraft.block.StairsBlock;
import net.minecraft.block.entity.SignBlockEntity;
import net.minecraft.block.entity.SignText;
import net.minecraft.block.enums.BlockHalf;
import net.minecraft.block.enums.SlabType;
import net.minecraft.block.enums.StairShape;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.nbt.StringNbtReader;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.Properties;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Heightmap;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

/**
 * The bottom of Mt. Chinetsu, done the way the hot-spring ski villages of Nagano and Hokkaido are: a two-storey
 * ryokan for a lodge, dark timber posts and beams over white plaster, paper shoji in the windows lit from inside,
 * a skirt roof all round the ground floor and a hip-and-gable roof over the top, snow on both, a noren over the
 * door and red chochin under the eaves. Behind it, an outdoor bath steaming in the snow behind a bamboo screen,
 * with a stone lantern and a little roof over one end. In front, the plaza where the run comes in under the
 * finish arch, the ticket booth, ski racks, and the bottom of the chairlift. To the south the car park, a bus
 * stop, and the road down to the station; stone lanterns along the way, and everything lit at night.
 * <p>
 * The ground floor's raised a step above the snow, the way the Niseko lodges are, and the whole yard is under
 * snow whatever the season in town. It's all built once, when the line's laid, and built the same again on a
 * Continue: blocks go back where they were, and the display pieces are named by where they are so there's never
 * a second set.
 * <p>
 * Kept clear for the railway: a strip along x -452..-436 from z -300 down to the old stop, for a platform and
 * the track to come up beside the plaza. Roads in: from the south at {@link #SOUTH_GATE}, from the west at
 * {@link #WEST_GATE}.
 */
final class SkiResort {
    static final int FLOOR = 22, GROUND = FLOOR - 1;
    /** The yard, levelled and under snow. */
    static final int PAD_WEST = -522, PAD_EAST = -412, PAD_NORTH = -352, PAD_SOUTH = -262;
    /** The ryokan: front (east) wall, back wall, the ends, and the middle of the front where the door is. */
    private static final int R_WEST = -494, R_EAST = -482, R_NORTH = -328, R_SOUTH = -310, R_DOOR = -319;
    /** The annex behind it, for school parties: the great hall downstairs, rooms up. */
    private static final int A_WEST = -510, A_EAST = -481, A_NORTH = -350, A_SOUTH = -336;
    /** The outdoor bath behind it. */
    private static final double BATH_X = -509.5, BATH_Z = -320.5, BATH_RX = 6.2, BATH_RZ = 7.4;
    private static final int BATH_WEST = -519, BATH_EAST = -497, BATH_NORTH = -332, BATH_SOUTH = -308;
    /** The ticket window, where you're asked if you want a run. */
    static final Vec3d HIRE = new Vec3d(-445.5, FLOOR, -314.5);
    private static final int BOOTH_X = -446, BOOTH_Z = -316;
    /** Where the chairlift starts, and the car park and roads. */
    static final Vec3d LIFT_BOTTOM = new Vec3d(-432.5, FLOOR, -322.5), LIFT_TOP = new Vec3d(-293.5, 0, -627.5);
    private static final int PARK_WEST = -496, PARK_EAST = -468, PARK_NORTH = -298, PARK_SOUTH = -280;
    private static final int ROAD_WEST = -464, ROAD_EAST = -461, ROAD_END = -228;
    /** Where the roads in from the country meet the resort's own. */
    static final BlockPos SOUTH_GATE = new BlockPos(-462, FLOOR, -228), WEST_GATE = new BlockPos(-530, FLOOR, -289);
    /** The railway's strip, kept clear. */
    static final int RAIL_WEST = -452, RAIL_EAST = -436, RAIL_NORTH = -300;
    private static final int FLAGS = Block.NOTIFY_LISTENERS;

    private SkiResort() {
    }

    // ------------------------------------------------------------------ helpers, shared with the lift and the run

    static int ground(ServerWorld world, double x, double z, Heightmap.Type type) {
        int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
        world.getChunk(bx >> 4, bz >> 4);
        return world.getTopY(type, bx, bz);
    }

    /** Something that grows, or lies on top: what's cleared off the land, never the land itself. */
    static boolean growing(BlockState s) {
        return s.isIn(BlockTags.LEAVES) || s.isIn(BlockTags.LOGS) || s.getBlock() instanceof PlantBlock || s.isOf(Blocks.VINE) || s.isOf(Blocks.BAMBOO)
                || s.isOf(Blocks.SNOW) || s.isOf(Blocks.TALL_GRASS) || s.isOf(Blocks.LARGE_FERN) || s.isOf(Blocks.MOSS_CARPET) || s.isOf(Blocks.BAMBOO_SAPLING)
                || s.isIn(BlockTags.FLOWERS) || s.isOf(Blocks.SWEET_BERRY_BUSH);
    }

    /** Where you'd stand on the land itself, under any trees, bushes or loose snow. */
    static int terrain(ServerWorld world, int x, int z) {
        int y = ground(world, x + 0.5, z + 0.5, Heightmap.Type.MOTION_BLOCKING_NO_LEAVES);
        int floor = world.getBottomY() + 1;
        while (y > floor) {
            BlockState s = world.getBlockState(new BlockPos(x, y - 1, z));
            if (s.isAir() || growing(s)) y--;
            else break;
        }
        return y;
    }

    /** The first free block on the snow, under the trees. */
    static BlockPos onTheSnow(ServerWorld world, double x, double z) {
        int y = ground(world, x, z, Heightmap.Type.MOTION_BLOCKING_NO_LEAVES);
        BlockPos at = BlockPos.ofFloored(x, y, z);
        if (world.getBlockState(at.down()).isOf(Blocks.SNOW)) at = at.down();
        return at;
    }

    /** Snow only settles on a flat full top: on a slab or a stair it would hang half a block in the air. */
    static void set(ServerWorld world, BlockPos at, BlockState state) {
        if (state.isOf(Blocks.SNOW) && !world.getBlockState(at.down()).isSideSolidFullSquare(world, at.down(), Direction.UP)) return;
        world.setBlockState(at, state, FLAGS);
    }

    static void set(ServerWorld world, int x, int y, int z, BlockState state) {
        set(world, new BlockPos(x, y, z), state);
    }

    static void fill(ServerWorld world, int x0, int y0, int z0, int x1, int y1, int z1, BlockState state) {
        for (int x = Math.min(x0, x1); x <= Math.max(x0, x1); x++)
            for (int y = Math.min(y0, y1); y <= Math.max(y0, y1); y++)
                for (int z = Math.min(z0, z1); z <= Math.max(z0, z1); z++) set(world, x, y, z, state);
    }

    static void sign(ServerWorld world, BlockPos at, BlockState state, String... lines) {
        set(world, at, state);
        if (!(world.getBlockEntity(at) instanceof SignBlockEntity board)) return;
        SignText text = new SignText();
        for (int i = 0; i < lines.length && i < 4; i++) text = text.withMessage(i, Text.literal(lines[i]));
        board.setText(text, true);
        board.setWaxed(true);
        board.markDirty();
    }

    /** A sign's or a banner's turn so it faces this way. */
    static int facing(Vec3d way) {
        double yaw = Math.toDegrees(Math.atan2(way.z, way.x)) - 90;
        return Math.floorMod((int) Math.round(yaw / 22.5), 16);
    }

    static int hash(int x, int z) {
        int h = x * 73856093 ^ z * 19349663;
        h ^= h >>> 13;
        h *= 0x5bd1e995;
        return (h ^ h >>> 15) & 0x7fffffff;
    }

    private static UUID id(String key) {
        return UUID.nameUUIDFromBytes(("kokuhaku:ski:" + key).getBytes(StandardCharsets.UTF_8));
    }

    private static void spawn(ServerWorld world, String key, EntityType<?> type, Vec3d at, float yaw, String nbt) {
        UUID id = id(key);
        if (world.getEntity(id) != null) return;
        Entity e = type.create(world);
        if (e == null) return;
        try {
            e.readNbt(StringNbtReader.parse(nbt));
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException ex) {
            Kokuhaku.LOG.warn("Ski: bad display {}", nbt);
            return;
        }
        e.setUuid(id);
        e.refreshPositionAndAngles(at.x, at.y, at.z, yaw, 0f);
        world.spawnEntity(e);
    }

    /**
     * A block drawn as a box of any size, turned any way, centred on a point given in its own turned frame. Named
     * after key, so building again finds it already there.
     */
    static void box(ServerWorld world, String key, Vec3d at, String block, Quaternionf turn, Vector3f size, Vector3f centre) {
        Vector3f shift = turn.transform(new Vector3f(centre).sub(size.x / 2, size.y / 2, size.z / 2));
        spawn(world, key, EntityType.BLOCK_DISPLAY, at, 0f, "{block_state:{Name:\"" + block + "\"},view_range:8f,transformation:{left_rotation:[" + turn.x + "f," + turn.y + "f," + turn.z + "f," + turn.w
                + "f],right_rotation:[0f,0f,0f,1f],translation:[" + shift.x + "f," + shift.y + "f," + shift.z + "f],scale:[" + size.x + "f," + size.y + "f," + size.z + "f]}}");
    }

    /** A box standing square to the world, from one corner to the other. */
    static void slab(ServerWorld world, String key, String block, double x0, double y0, double z0, double x1, double y1, double z1) {
        box(world, key, new Vec3d((x0 + x1) / 2, (y0 + y1) / 2, (z0 + z1) / 2), block, new Quaternionf(), new Vector3f((float) Math.abs(x1 - x0), (float) Math.abs(y1 - y0), (float) Math.abs(z1 - z0)), new Vector3f());
    }

    /**
     * Words standing in the air, painted on whatever's behind them: kana on a board, a name in the frost. Faces the
     * way yaw says (0 faces south), so it's read from that side.
     */
    static void words(ServerWorld world, String key, Vec3d at, float yaw, String text, int argbColour, int argbBack, float scale) {
        String json = Text.Serializer.toJson(Text.literal(text).styled(s -> s.withColor(argbColour & 0xFFFFFF))).replace("\\", "\\\\").replace("'", "\\'");
        spawn(world, key, EntityType.TEXT_DISPLAY, at, yaw, "{text:'" + json + "',alignment:\"center\",background:" + argbBack + ",line_width:400,view_range:4f,shadow:0b,brightness:{sky:15,block:15}"
                + ",transformation:{left_rotation:[0f,0f,0f,1f],right_rotation:[0f,0f,0f,1f],translation:[0f,0f,0f],scale:[" + scale + "f," + scale + "f," + scale + "f]}}");
    }

    /** Turned to face along a line: round to its heading, then up or down its slope. */
    static Quaternionf along(Vec3d d) {
        double flat = Math.sqrt(d.x * d.x + d.z * d.z);
        return new Quaternionf().rotateY((float) Math.atan2(d.x, d.z)).rotateX((float) -Math.atan2(d.y, flat));
    }

    static BlockState stair(Block block, Direction facing, boolean upsideDown) {
        return block.getDefaultState().with(StairsBlock.FACING, facing).with(StairsBlock.HALF, upsideDown ? BlockHalf.TOP : BlockHalf.BOTTOM);
    }

    static BlockState half(Block block, boolean top) {
        return block.getDefaultState().with(SlabBlock.TYPE, top ? SlabType.TOP : SlabType.BOTTOM);
    }

    static BlockState snow(int layers) {
        return Blocks.SNOW.getDefaultState().with(SnowBlock.LAYERS, Math.max(1, Math.min(8, layers)));
    }

    static BlockState light(int level) {
        return Blocks.LIGHT.getDefaultState().with(Properties.LEVEL_15, level);
    }

    static BlockState chochin(boolean red) {
        return (red ? ModBlocks.CHOCHIN_RED : ModBlocks.CHOCHIN_WHITE).getDefaultState().with(ChochinBlock.LIT, true);
    }

    /** A stone lantern, the kind that stands along a temple path: footing, post, the lit box, a little roof. */
    static void toro(ServerWorld world, int x, int y, int z) {
        set(world, x, y, z, Blocks.POLISHED_DEEPSLATE.getDefaultState());
        set(world, x, y + 1, z, Blocks.DEEPSLATE_BRICK_WALL.getDefaultState().with(Properties.UP, true));
        // Hung from its cap, so the light sits on the post and the cap on the light, with no gap between.
        set(world, x, y + 2, z, Blocks.LANTERN.getDefaultState().with(Properties.HANGING, true));
        set(world, x, y + 3, z, half(Blocks.DEEPSLATE_TILE_SLAB, false));
    }

    /** A lamp on a post, for roads and car parks. */
    static void lampPost(ServerWorld world, int x, int y, int z, int height) {
        for (int i = 0; i < height; i++) set(world, x, y + i, z, Blocks.DARK_OAK_FENCE.getDefaultState());
        set(world, x, y + height, z, Blocks.LANTERN.getDefaultState().with(Properties.HANGING, true));
        set(world, x, y + height + 1, z, half(Blocks.DEEPSLATE_TILE_SLAB, false));
    }

    /**
     * A snow-laden conifer, the sugi and fir of a Japanese ski field: a straight trunk, tiers of branches narrowing
     * to the top with a gap of trunk between each, and snow lying along the top of every tier.
     */
    static void conifer(ServerWorld world, int x, int foot, int z, int seed) {
        int trunk = 7 + seed % 5;
        BlockState log = Blocks.SPRUCE_LOG.getDefaultState(), leaves = Blocks.SPRUCE_LEAVES.getDefaultState().with(Properties.PERSISTENT, true);
        for (int y = 0; y < trunk; y++) set(world, x, foot + y, z, log);
        for (int y = 2; y <= trunk + 1; y++) {
            int fromTop = trunk + 1 - y;
            int reach = fromTop == 0 ? 0 : Math.min(3, 1 + fromTop / 2);
            // Every other tier pulled in, so it hangs in layers.
            if (fromTop % 2 == 1 && reach > 1) reach--;
            for (int dx = -reach; dx <= reach; dx++) {
                for (int dz = -reach; dz <= reach; dz++) {
                    if (dx * dx + dz * dz > reach * reach + (reach > 1 ? 1 : 0)) continue;
                    BlockPos at = new BlockPos(x + dx, foot + y, z + dz);
                    if (world.isAir(at) || world.getBlockState(at).isOf(Blocks.SNOW)) set(world, at, leaves);
                }
            }
        }
        set(world, x, foot + trunk + 2, z, leaves);
        // Snow on every branch with open sky over it.
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                for (int y = foot + trunk + 3; y >= foot + 2; y--) {
                    BlockPos at = new BlockPos(x + dx, y, z + dz);
                    if (!world.getBlockState(at.down()).isOf(Blocks.SPRUCE_LEAVES)) continue;
                    if (world.isAir(at)) set(world, at, snow(1 + hash(x + dx, z + dz + y) % 2));
                }
            }
        }
    }

    // ------------------------------------------------------------------ the base

    /** The whole yard: levelled, cleared, under snow, and everything that stands on it. */
    static void base(ServerWorld world) {
        long started = System.currentTimeMillis();
        level(world);
        roads(world);
        ryokan(world);
        annex(world);
        bath(world);
        booth(world);
        racks(world);
        park(world);
        lanterns(world);
        kamakura(world, -477, -303);
        guide(world);
        trees(world);
        Kokuhaku.LOG.info("Ski base built in {} ms", System.currentTimeMillis() - started);
    }

    private static boolean inPad(int x, int z) {
        return x >= PAD_WEST && x <= PAD_EAST && z >= PAD_NORTH && z <= PAD_SOUTH;
    }

    /** Snow lies everywhere in the yard, thicker in drifts, thinning out ragged round the edge. */
    static double snowDepth(int x, int z) {
        double dx = Math.max(0, Math.max(PAD_WEST - x, x - PAD_EAST)), dz = Math.max(0, Math.max(PAD_NORTH - z, z - PAD_SOUTH));
        double out = Math.sqrt(dx * dx + dz * dz) - (hash(x / 3, z / 3) % 7);
        return out <= 0 ? 1 + hash(x / 2, z / 2) % 3 : 0;
    }

    /**
     * Flat at the town's level, trees and bushes off it, the paddy water filled in, and snow over all of it. A
     * ragged margin of snow carries on past the edge, so it doesn't stop at a line.
     */
    private static void level(ServerWorld world) {
        int cleared = 0;
        for (int x = PAD_WEST - 8; x <= PAD_EAST + 8; x++) {
            for (int z = PAD_NORTH - 8; z <= PAD_SOUTH + 8; z++) {
                boolean in = inPad(x, z);
                if (in) {
                    int top = ground(world, x + 0.5, z + 0.5, Heightmap.Type.WORLD_SURFACE);
                    for (int y = FLOOR; y <= Math.max(top, FLOOR + 30); y++) {
                        BlockPos at = new BlockPos(x, y, z);
                        if (!world.isAir(at)) {
                            set(world, at, Blocks.AIR.getDefaultState());
                            cleared++;
                        }
                    }
                    for (int y = GROUND - 3; y <= GROUND; y++) {
                        BlockState s = world.getBlockState(new BlockPos(x, y, z));
                        if (s.isAir() || !s.getFluidState().isEmpty() || growing(s) || y == GROUND) set(world, x, y, z, y == GROUND ? Blocks.GRASS_BLOCK.getDefaultState().with(Properties.SNOWY, true) : Blocks.DIRT.getDefaultState());
                    }
                }
                int depth = (int) snowDepth(x, z);
                if (depth <= 0) continue;
                int y = terrain(world, x, z);
                BlockState under = world.getBlockState(new BlockPos(x, y - 1, z));
                if (!under.isFullCube(world, new BlockPos(x, y - 1, z)) || !under.getFluidState().isEmpty()) continue;
                if (!world.isAir(new BlockPos(x, y, z)) && !world.getBlockState(new BlockPos(x, y, z)).isOf(Blocks.SNOW) && !growing(world.getBlockState(new BlockPos(x, y, z)))) continue;
                if (under.isOf(Blocks.GRASS_BLOCK)) set(world, x, y - 1, z, under.with(Properties.SNOWY, true));
                set(world, x, y, z, snow(depth));
            }
        }
        Kokuhaku.LOG.info("Ski base: yard levelled, {} blocks cleared off it", cleared);
    }

    /** Ploughed: the snow off it, packed grey, banked up white along both sides. */
    private static void road(ServerWorld world, int x0, int z0, int x1, int z1) {
        for (int x = Math.min(x0, x1); x <= Math.max(x0, x1); x++) {
            for (int z = Math.min(z0, z1); z <= Math.max(z0, z1); z++) {
                int y = inPad(x, z) ? FLOOR : terrain(world, x, z);
                for (int up = 0; up < 20; up++) {
                    BlockPos at = new BlockPos(x, y + up, z);
                    if (growing(world.getBlockState(at)) || world.getBlockState(at).isOf(Blocks.SNOW)) set(world, at, Blocks.AIR.getDefaultState());
                }
                set(world, x, y - 1, z, (hash(x, z) % 9 == 0 ? Blocks.GRAVEL : Blocks.PACKED_MUD).getDefaultState());
            }
        }
    }

    private static void roads(ServerWorld world) {
        // Up from the old stop and the town, along the railway's strip, to the plaza.
        road(world, ROAD_WEST, ROAD_END, ROAD_EAST, PARK_NORTH - 4);
        // In from the west, past the car park.
        road(world, WEST_GATE.getX(), WEST_GATE.getZ() - 1, PARK_WEST, WEST_GATE.getZ() + 1);
        // The plaza: packed snow, a path to the inn's door and one round to the lift.
        for (int x = R_EAST + 2; x <= -440; x++) for (int z = R_DOOR - 1; z <= R_DOOR + 1; z++) set(world, x, GROUND, z, Blocks.PACKED_MUD.getDefaultState());
        for (int x = -460; x <= -436; x++) for (int z = -312; z <= -310; z++) set(world, x, GROUND, z, Blocks.PACKED_MUD.getDefaultState());
        for (int x : new int[]{ROAD_WEST - 1, ROAD_EAST + 1}) {
            for (int z = PARK_SOUTH + 2; z <= ROAD_END - 2; z++) {
                if (hash(x, z) % 3 == 0) continue;
                BlockPos at = new BlockPos(x, terrain(world, x, z), z);
                if (world.isAir(at) || world.getBlockState(at).isOf(Blocks.SNOW)) set(world, at, snow(3 + hash(z, x) % 4));
            }
        }
        // A gateway over the road in, with the resort's name.
        int gz = PAD_SOUTH - 1;
        for (int x : new int[]{ROAD_WEST - 2, ROAD_EAST + 2}) {
            for (int y = FLOOR; y <= FLOOR + 4; y++) set(world, x, y, gz, Blocks.STRIPPED_DARK_OAK_LOG.getDefaultState());
            set(world, x, FLOOR - 1, gz, Blocks.POLISHED_DEEPSLATE.getDefaultState());
        }
        for (int x = ROAD_WEST - 3; x <= ROAD_EAST + 3; x++) {
            set(world, x, FLOOR + 5, gz, Blocks.STRIPPED_DARK_OAK_WOOD.getDefaultState());
            set(world, x, FLOOR + 6, gz, x == ROAD_WEST - 3 || x == ROAD_EAST + 3 ? half(Blocks.DEEPSLATE_TILE_SLAB, false) : Blocks.DEEPSLATE_TILE_STAIRS.getDefaultState().with(StairsBlock.FACING, Direction.NORTH));
            set(world, x, FLOOR + 7, gz, snow(2));
        }
        for (int x : new int[]{ROAD_WEST - 2, ROAD_EAST + 2}) set(world, x, FLOOR + 4, gz + 1, chochin(true));
        double mid = (ROAD_WEST + ROAD_EAST + 1) / 2.0;
        // The board under the beam, read coming up the road from the south.
        slab(world, "gate:board", "minecraft:dark_oak_planks", mid - 3.1, FLOOR + 3.55, gz + 1.02, mid + 3.1, FLOOR + 5, gz + 1.14);
        words(world, "gate:kana", new Vec3d(mid, FLOOR + 4.25, gz + 1.16), 0f, "ちねつ山スキー場", 0xFFF4E6C8, 0x00000000, 2.3f);
        words(world, "gate:roman", new Vec3d(mid, FLOOR + 3.7, gz + 1.16), 0f, "MT. CHINETSU SKI GROUND", 0xFFE0C9A0, 0x00000000, 0.9f);
        // Pointing the way at the old stop by the town.
        sign(world, new BlockPos(ROAD_WEST - 1, FLOOR, ROAD_END + 1), Blocks.DARK_OAK_SIGN.getDefaultState().with(Properties.ROTATION, 0), "スキー場 ↑", "Ski ground", "Ryokan · Lift", "← バス停");
    }

    // ------------------------------------------------------------------ the ryokan

    /** Where a block of the ryokan's wall goes, by what it is: post, beam, wainscot, plaster or paper. */
    private static BlockState wallBlock(int along, int length, int y, int bottom, int height, boolean windows) {
        BlockState post = Blocks.STRIPPED_DARK_OAK_LOG.getDefaultState(), beam = Blocks.STRIPPED_DARK_OAK_WOOD.getDefaultState();
        if (along == 0 || along == length || along % 3 == 0) return post;
        if (y == bottom) return Blocks.DARK_OAK_PLANKS.getDefaultState();
        if (y == bottom + height - 1) return beam;
        if (windows && y > bottom && y < bottom + height - 1) return Blocks.TERRACOTTA.getDefaultState();
        return Blocks.WHITE_CONCRETE.getDefaultState();
    }

    /** One storey's four walls round a rectangle, windows on every bay but the ones given. */
    private static void storey(ServerWorld world, int x0, int z0, int x1, int z1, int bottom, int height) {
        for (int y = bottom; y < bottom + height; y++) {
            for (int x = x0; x <= x1; x++) {
                boolean windows = (x - x0) / 3 % 2 == 0;
                set(world, x, y, z0, wallBlock(x - x0, x1 - x0, y, bottom, height, windows));
                set(world, x, y, z1, wallBlock(x - x0, x1 - x0, y, bottom, height, windows));
            }
            for (int z = z0 + 1; z < z1; z++) {
                boolean windows = (z - z0) / 3 % 2 == 0;
                set(world, x0, y, z, wallBlock(z - z0, z1 - z0, y, bottom, height, windows));
                set(world, x1, y, z, wallBlock(z - z0, z1 - z0, y, bottom, height, windows));
            }
        }
    }

    /**
     * A roof's ring of tiles, one step out from the walls and one down, round a rectangle: stairs along the sides,
     * corners turned, and at each corner a tip turned up the way temple and inn roofs are.
     */
    private static void eaves(ServerWorld world, int x0, int z0, int x1, int z1, int y, boolean tips) {
        Block tile = Blocks.DEEPSLATE_TILE_STAIRS;
        for (int x = x0; x <= x1; x++) {
            set(world, x, y, z0, stair(tile, Direction.SOUTH, false));
            set(world, x, y, z1, stair(tile, Direction.NORTH, false));
        }
        for (int z = z0; z <= z1; z++) {
            set(world, x0, y, z, stair(tile, Direction.EAST, false));
            set(world, x1, y, z, stair(tile, Direction.WEST, false));
        }
        set(world, x0, y, z0, stair(tile, Direction.SOUTH, false).with(StairsBlock.SHAPE, StairShape.OUTER_RIGHT));
        set(world, x1, y, z0, stair(tile, Direction.SOUTH, false).with(StairsBlock.SHAPE, StairShape.OUTER_LEFT));
        set(world, x0, y, z1, stair(tile, Direction.NORTH, false).with(StairsBlock.SHAPE, StairShape.OUTER_LEFT));
        set(world, x1, y, z1, stair(tile, Direction.NORTH, false).with(StairsBlock.SHAPE, StairShape.OUTER_RIGHT));
        for (int x = x0; x <= x1; x++) for (int z : new int[]{z0, z1}) dust(world, x, y + 1, z);
        for (int z = z0 + 1; z < z1; z++) for (int x : new int[]{x0, x1}) dust(world, x, y + 1, z);
        if (!tips) return;
        for (int[] c : new int[][]{{x0 - 1, z0 - 1}, {x1 + 1, z0 - 1}, {x0 - 1, z1 + 1}, {x1 + 1, z1 + 1}}) set(world, c[0], y, c[1], half(Blocks.DEEPSLATE_TILE_SLAB, false));
    }

    /** A dusting of snow on a roof, missing here and there where it's slid off. */
    private static void dust(ServerWorld world, int x, int y, int z) {
        if (hash(x * 3, z * 5 + y) % 10 < 7 && world.isAir(new BlockPos(x, y, z))) set(world, x, y, z, snow(1));
    }

    /**
     * Two storeys facing east onto the plaza. Ground floor raised a step on a stone plinth, an engawa veranda along
     * the front and the mountain side, the door in the middle under a noren with the inn's name. A skirt roof round
     * the ground floor, chochin hanging from it; the upper storey set back, under a hip-and-gable roof with its
     * gables at the north and south ends. Inside: a raised floor, the front desk, a sunken hearth, lamps.
     */
    private static void ryokan(ServerWorld world) {
        int g = FLOOR, up = FLOOR + 5;
        // Plinth and floor.
        for (int x = R_WEST; x <= R_EAST; x++) {
            for (int z = R_NORTH; z <= R_SOUTH; z++) {
                boolean edge = x == R_WEST || x == R_EAST || z == R_NORTH || z == R_SOUTH;
                set(world, x, g, z, edge ? Blocks.DEEPSLATE_BRICKS.getDefaultState() : Blocks.BAMBOO_PLANKS.getDefaultState());
                for (int y = g + 1; y < up + 6; y++) set(world, x, y, z, Blocks.AIR.getDefaultState());
            }
        }
        // Engawa: a dark boarded veranda a step up, along the front and the mountain side.
        for (int z = R_NORTH - 1; z <= R_SOUTH + 1; z++) set(world, R_EAST + 1, g, z, half(Blocks.MANGROVE_SLAB, true));
        for (int x = R_WEST - 1; x <= R_EAST + 1; x++) set(world, x, g, R_NORTH - 1, half(Blocks.MANGROVE_SLAB, true));
        for (int z = R_DOOR - 1; z <= R_DOOR + 1; z++) set(world, R_EAST + 2, g - 1, z, Blocks.POLISHED_DEEPSLATE.getDefaultState());
        // Ground floor: wainscot, plaster and shoji between the posts, a beam under the skirt roof.
        storey(world, R_WEST, R_NORTH, R_EAST, R_SOUTH, g + 1, 4);
        // The front door, three wide, and the back door to the bath.
        for (int z = R_DOOR - 1; z <= R_DOOR + 1; z++) {
            for (int y = g + 1; y <= g + 3; y++) set(world, R_EAST, y, z, Blocks.AIR.getDefaultState());
            set(world, R_EAST, g, z, Blocks.POLISHED_DEEPSLATE.getDefaultState());
        }
        for (int y = g + 1; y <= g + 2; y++) set(world, R_WEST, y, R_DOOR, Blocks.AIR.getDefaultState());
        // The upper floor, laid across the ground floor's ceiling.
        for (int x = R_WEST; x <= R_EAST; x++) for (int z = R_NORTH; z <= R_SOUTH; z++) set(world, x, up, z, Blocks.DARK_OAK_PLANKS.getDefaultState());
        // The skirt roof, two steps out from the ground floor, its flat top snowed on against the upper walls.
        eaves(world, R_WEST - 1, R_NORTH - 1, R_EAST + 1, R_SOUTH + 1, up, true);
        for (int x = R_WEST - 2; x <= R_EAST + 2; x++) {
            set(world, x, up - 1, R_NORTH - 2, half(Blocks.DEEPSLATE_TILE_SLAB, true));
            set(world, x, up - 1, R_SOUTH + 2, half(Blocks.DEEPSLATE_TILE_SLAB, true));
        }
        for (int z = R_NORTH - 2; z <= R_SOUTH + 2; z++) {
            set(world, R_WEST - 2, up - 1, z, half(Blocks.DEEPSLATE_TILE_SLAB, true));
            set(world, R_EAST + 2, up - 1, z, half(Blocks.DEEPSLATE_TILE_SLAB, true));
        }
        int ux0 = R_WEST + 2, ux1 = R_EAST - 2, uz0 = R_NORTH + 2, uz1 = R_SOUTH - 2;
        for (int x = R_WEST; x <= R_EAST; x++) {
            for (int z = R_NORTH; z <= R_SOUTH; z++) {
                boolean inside = x >= ux0 && x <= ux1 && z >= uz0 && z <= uz1;
                if (!inside) {
                    set(world, x, up, z, Blocks.DEEPSLATE_TILES.getDefaultState());
                    set(world, x, up + 1, z, snow(2 + hash(x, z) % 2));
                }
            }
        }
        // Upper storey.
        storey(world, ux0, uz0, ux1, uz1, up + 1, 4);
        // The hip-and-gable roof: hipped all round low down, then gables at the ends for the top of it.
        int y = up + 4;
        int x0 = ux0 - 2, x1 = ux1 + 2, z0 = uz0 - 2, z1 = uz1 + 2;
        for (int x = x0; x <= x1; x++) {
            set(world, x, y, z0, half(Blocks.DEEPSLATE_TILE_SLAB, true));
            set(world, x, y, z1, half(Blocks.DEEPSLATE_TILE_SLAB, true));
        }
        for (int z = z0; z <= z1; z++) {
            set(world, x0, y, z, half(Blocks.DEEPSLATE_TILE_SLAB, true));
            set(world, x1, y, z, half(Blocks.DEEPSLATE_TILE_SLAB, true));
        }
        for (int[] c : new int[][]{{x0, z0}, {x1, z0}, {x0, z1}, {x1, z1}}) set(world, c[0], y + 1, c[1], half(Blocks.DEEPSLATE_TILE_SLAB, false));
        x0++;
        x1--;
        z0++;
        z1--;
        y++;
        int gableFrom = (x1 - x0) / 2 - 2;
        for (int k = 0; x0 + k < x1 - k; k++, y++) {
            int a = x0 + k, b = x1 - k;
            if (k < gableFrom) {
                eaves(world, a, z0 + k, b, z1 - k, y, false);
                for (int x = a + 1; x < b; x++) for (int z = z0 + k + 1; z < z1 - k; z++) set(world, x, y, z, Blocks.DEEPSLATE_TILES.getDefaultState());
            } else {
                // The gables: the sides carry on up, the ends stand straight, in timber.
                int za = z0 + gableFrom, zb = z1 - gableFrom;
                for (int z = za - 1; z <= zb + 1; z++) {
                    set(world, a, y, z, stair(Blocks.DEEPSLATE_TILE_STAIRS, Direction.EAST, false));
                    set(world, b, y, z, stair(Blocks.DEEPSLATE_TILE_STAIRS, Direction.WEST, false));
                    dust(world, a, y + 1, z);
                    dust(world, b, y + 1, z);
                }
                for (int x = a + 1; x < b; x++) {
                    set(world, x, y, za, Blocks.STRIPPED_DARK_OAK_WOOD.getDefaultState());
                    set(world, x, y, zb, Blocks.STRIPPED_DARK_OAK_WOOD.getDefaultState());
                    for (int z = za + 1; z < zb; z++) set(world, x, y, z, Blocks.DEEPSLATE_TILES.getDefaultState());
                }
            }
        }
        // The ridge, with a raised tile at each end, and snow along it.
        int ridgeX = (ux0 + ux1) / 2;
        for (int z = z0 + gableFrom - 1; z <= z1 - gableFrom + 1; z++) {
            set(world, ridgeX, y - 1, z, Blocks.DEEPSLATE_TILES.getDefaultState());
            set(world, ridgeX, y, z, half(Blocks.DEEPSLATE_TILE_SLAB, false));
            set(world, ridgeX, y + 1, z, snow(2));
        }
        for (int z : new int[]{z0 + gableFrom - 1, z1 - gableFrom + 1}) {
            set(world, ridgeX, y, z, Blocks.DEEPSLATE_TILE_WALL.getDefaultState().with(Properties.UP, true));
            set(world, ridgeX, y + 1, z, half(Blocks.DEEPSLATE_TILE_SLAB, false));
        }
        // The inn's name on the gable facing the road.
        words(world, "ryokan:gable", new Vec3d(ridgeX + 0.5, y - 2.0, z1 - gableFrom + 1.02), 0f, "山の宿", 0xFFF2E3C4, 0xFF2A1B12, 2.4f);
        // Noren: three panels of indigo cloth over the door, with the inn's name, one kana a panel.
        String[] name = {"つ", "ね", "ち"};
        for (int i = 0; i < 3; i++) {
            double z = R_DOOR - 1 + i + 0.5;
            slab(world, "noren:" + i, "minecraft:blue_wool", R_EAST + 1.04, g + 2.85, z - 0.46, R_EAST + 1.1, g + 4, z + 0.46);
            words(world, "noren:kana:" + i, new Vec3d(R_EAST + 1.12, g + 3.1, z), -90f, name[i], 0xFFF6F1E6, 0x00000000, 2.6f);
        }
        slab(world, "noren:rod", "minecraft:stripped_dark_oak_log", R_EAST + 1.02, g + 3.96, R_DOOR - 1.55, R_EAST + 1.14, g + 4.06, R_DOOR + 2.55);
        // The bath's noren on the back door.
        slab(world, "noren:bath", "minecraft:red_wool", R_WEST - 0.1, g + 2.2, R_DOOR + 0.04, R_WEST - 0.04, g + 3, R_DOOR + 0.96);
        words(world, "noren:yu", new Vec3d(R_WEST - 0.12, g + 2.35, R_DOOR + 0.5), 90f, "ゆ", 0xFFFFFFFF, 0x00000000, 2.6f);
        // Chochin under the skirt roof along the front; lamplight on the snow under every window.
        for (int z = R_NORTH; z <= R_SOUTH; z += 3) set(world, R_EAST + 2, up - 2, z, chochin(z % 2 == 0));
        for (int x = R_WEST; x <= R_EAST; x += 3) set(world, x, up - 2, R_NORTH - 2, chochin(false));
        for (int z = R_NORTH; z <= R_SOUTH; z += 4) {
            set(world, R_EAST + 1, g + 2, z, light(10));
            set(world, R_WEST - 1, g + 2, z, light(9));
        }
        for (int x = R_WEST + 1; x < R_EAST; x += 4) {
            set(world, x, g + 2, R_NORTH - 1, light(10));
            set(world, x, g + 2, R_SOUTH + 1, light(9));
        }
        // Inside: the front desk, the hearth with its kettle-smoke, cushions, lamps, a warm upstairs.
        for (int z = R_DOOR - 5; z <= R_DOOR - 3; z++) set(world, R_EAST - 3, g + 1, z, Blocks.DARK_OAK_PLANKS.getDefaultState());
        set(world, R_EAST - 3, g + 2, R_DOOR - 4, Blocks.LANTERN.getDefaultState());
        set(world, R_WEST + 4, g, R_DOOR, Blocks.CAMPFIRE.getDefaultState().with(Properties.LIT, true).with(Properties.SIGNAL_FIRE, false));
        for (int[] c : new int[][]{{-1, 0}, {1, 0}, {0, -1}, {0, 1}}) set(world, R_WEST + 4 + c[0] * 2, g + 1, R_DOOR + c[1] * 2, Blocks.RED_CARPET.getDefaultState());
        for (int x = R_WEST + 2; x < R_EAST; x += 4) for (int z = R_NORTH + 2; z < R_SOUTH; z += 4) set(world, x, up - 1, z, chochin(false));
        for (int x = ux0 + 2; x < ux1; x += 3) for (int z = uz0 + 2; z < uz1; z += 3) set(world, x, up + 1, z, light(14));
        sign(world, new BlockPos(R_EAST + 3, g, R_DOOR + 3), Blocks.DARK_OAK_SIGN.getDefaultState().with(Properties.ROTATION, 12), "旅館 山の宿", "Yama no Yado", "Ski Lodge · Inn", "日帰り湯 ¥500");
    }

    /**
     * The annex behind the inn, built for school parties: one long two-storey wing under a plain gabled roof, joined
     * to the inn by a covered corridor. Downstairs the great hall, where a whole year sits down to eat at once at
     * two long rows of low tables, the teachers' table across the end; upstairs a row of eight-mat rooms, futons
     * laid out, enough for every class.
     */
    private static void annex(ServerWorld world) {
        int g = FLOOR, up = FLOOR + 5;
        for (int x = A_WEST; x <= A_EAST; x++) {
            for (int z = A_NORTH; z <= A_SOUTH; z++) {
                boolean edge = x == A_WEST || x == A_EAST || z == A_NORTH || z == A_SOUTH;
                set(world, x, g, z, edge ? Blocks.DEEPSLATE_BRICKS.getDefaultState() : Blocks.BAMBOO_PLANKS.getDefaultState());
                for (int y = g + 1; y < up + 14; y++) set(world, x, y, z, Blocks.AIR.getDefaultState());
                set(world, x, up, z, Blocks.DARK_OAK_PLANKS.getDefaultState());
            }
        }
        storey(world, A_WEST, A_NORTH, A_EAST, A_SOUTH, g + 1, 4);
        storey(world, A_WEST, A_NORTH, A_EAST, A_SOUTH, up + 1, 4);
        // A skirt of tiles between the floors, all round.
        for (int x = A_WEST - 1; x <= A_EAST + 1; x++) {
            set(world, x, up, A_NORTH - 1, stair(Blocks.DEEPSLATE_TILE_STAIRS, Direction.SOUTH, false));
            set(world, x, up, A_SOUTH + 1, stair(Blocks.DEEPSLATE_TILE_STAIRS, Direction.NORTH, false));
        }
        for (int z = A_NORTH; z <= A_SOUTH; z++) {
            set(world, A_WEST - 1, up, z, stair(Blocks.DEEPSLATE_TILE_STAIRS, Direction.EAST, false));
            set(world, A_EAST + 1, up, z, stair(Blocks.DEEPSLATE_TILE_STAIRS, Direction.WEST, false));
        }
        // The gabled roof, its ridge running east to west, the gable ends in timber.
        int top = up + 5, depth = (A_SOUTH - A_NORTH + 2) / 2;
        for (int k = 0; k <= depth; k++) {
            int y = top + k, zn = A_NORTH - 1 + k, zs = A_SOUTH + 1 - k;
            for (int x = A_WEST - 1; x <= A_EAST + 1; x++) {
                if (zn >= zs) {
                    set(world, x, y, zn, half(Blocks.DEEPSLATE_TILE_SLAB, false));
                    dust(world, x, y + 1, zn);
                    continue;
                }
                set(world, x, y, zn, stair(Blocks.DEEPSLATE_TILE_STAIRS, Direction.SOUTH, false));
                set(world, x, y, zs, stair(Blocks.DEEPSLATE_TILE_STAIRS, Direction.NORTH, false));
                dust(world, x, y + 1, zn);
                dust(world, x, y + 1, zs);
            }
            for (int z = zn + 1; z < zs; z++) {
                set(world, A_WEST, y, z, Blocks.STRIPPED_DARK_OAK_WOOD.getDefaultState());
                set(world, A_EAST, y, z, Blocks.STRIPPED_DARK_OAK_WOOD.getDefaultState());
            }
            if (zn >= zs) break;
        }
        words(world, "annex:gable", new Vec3d(A_EAST + 1.02, top + 1.6, (A_NORTH + A_SOUTH) / 2.0 + 0.5), 90f, "別館", 0xFFF2E3C4, 0xFF2A1B12, 2.2f);
        // The great hall: two long rows of low tables, cushions down both sides, the teachers' table across the end.
        for (int row : new int[]{A_NORTH + 4, A_SOUTH - 4}) {
            for (int x = A_WEST + 4; x <= A_EAST - 3; x++) {
                set(world, x, g + 1, row, half(Blocks.SPRUCE_SLAB, false));
                if ((x - A_WEST) % 2 == 0) {
                    set(world, x, g + 1, row - 1, Blocks.RED_CARPET.getDefaultState());
                    set(world, x, g + 1, row + 1, Blocks.RED_CARPET.getDefaultState());
                }
            }
        }
        for (int z = A_NORTH + 3; z <= A_SOUTH - 3; z++) {
            set(world, A_WEST + 2, g + 1, z, half(Blocks.DARK_OAK_SLAB, false));
            if (z % 2 == 0) set(world, A_WEST + 1, g + 1, z, Blocks.PURPLE_CARPET.getDefaultState());
        }
        for (int x = A_WEST + 3; x < A_EAST; x += 4) for (int z = A_NORTH + 2; z < A_SOUTH; z += 4) set(world, x, up - 1, z, chochin(false));
        for (int x = A_WEST + 2; x < A_EAST; x += 4) set(world, x, g + 3, (A_NORTH + A_SOUTH) / 2, light(13));
        // Upstairs: rooms off a corridor on the south side, futons laid out, a lamp in each.
        int hall = A_SOUTH - 2;
        for (int x = A_WEST + 1; x < A_EAST; x++) for (int y = up + 1; y <= up + 3; y++) set(world, x, y, hall + 1 - 2, x % 5 == 0 ? Blocks.STRIPPED_DARK_OAK_LOG.getDefaultState() : Blocks.WHITE_CONCRETE.getDefaultState());
        for (int x = A_WEST + 5; x < A_EAST; x += 5) {
            for (int z = A_NORTH + 1; z < hall - 1; z++) for (int y = up + 1; y <= up + 3; y++) set(world, x, y, z, Blocks.WHITE_CONCRETE.getDefaultState());
            set(world, x - 2, up + 1, hall - 1, Blocks.AIR.getDefaultState());
            set(world, x - 2, up + 2, hall - 1, Blocks.AIR.getDefaultState());
        }
        for (int x = A_WEST + 1; x < A_EAST; x++) {
            if ((x - A_WEST) % 5 == 0) continue;
            for (int z = A_NORTH + 2; z <= A_NORTH + 4; z++) set(world, x, up + 1, z, z == A_NORTH + 2 ? Blocks.WHITE_WOOL.getDefaultState() : Blocks.WHITE_CARPET.getDefaultState());
        }
        for (int x = A_WEST + 2; x < A_EAST; x += 5) set(world, x, up + 3, A_NORTH + 6, light(13));
        // The doorway from the corridor, and the corridor itself across to the inn's north side.
        int cx = A_EAST - 4;
        for (int y = g + 1; y <= g + 2; y++) {
            set(world, cx, y, A_SOUTH, Blocks.AIR.getDefaultState());
            set(world, cx, y, R_NORTH, Blocks.AIR.getDefaultState());
        }
        for (int z = A_SOUTH + 1; z < R_NORTH; z++) {
            for (int x = cx - 1; x <= cx + 1; x++) {
                set(world, x, g, z, half(Blocks.MANGROVE_SLAB, true));
                for (int y = g + 1; y <= g + 3; y++) set(world, x, y, z, Blocks.AIR.getDefaultState());
                set(world, x, g + 4, z, half(Blocks.DEEPSLATE_TILE_SLAB, false));
                dust(world, x, g + 5, z);
            }
            if ((z - A_SOUTH) % 3 == 1) for (int x : new int[]{cx - 1, cx + 1}) for (int y = g + 1; y <= g + 3; y++) set(world, x, y, z, Blocks.STRIPPED_DARK_OAK_LOG.getDefaultState());
        }
        set(world, cx, g + 3, (A_SOUTH + R_NORTH) / 2, chochin(true));
        sign(world, new BlockPos(A_EAST + 2, g, A_SOUTH - 1), Blocks.DARK_OAK_SIGN.getDefaultState().with(Properties.ROTATION, 12), "別館 · 大広間", "Annex · Great hall", "団体様 School parties", "朝食 7:00 夕食 18:30");
    }

    // ------------------------------------------------------------------ the bath

    private static boolean inBath(double x, double z) {
        double u = (x + 0.5 - BATH_X) / BATH_RX, v = (z + 0.5 - BATH_Z) / BATH_RZ;
        double wobble = (hash((int) x, (int) z) % 100) / 400.0;
        return u * u + v * v < 1 - wobble;
    }

    /**
     * The rotenburo: a pool in the snow with rocks for its edge, a bamboo screen round the far sides, a stone
     * path from the inn's back door, a small roof over the near end, a stone lantern, and steam coming off it.
     */
    private static void bath(ServerWorld world) {
        BlockState[] rocks = {Blocks.TUFF.getDefaultState(), Blocks.DEEPSLATE.getDefaultState(), Blocks.CALCITE.getDefaultState(), Blocks.COBBLED_DEEPSLATE.getDefaultState()};
        for (int x = BATH_WEST; x <= BATH_EAST; x++) {
            for (int z = BATH_NORTH; z <= BATH_SOUTH; z++) {
                boolean water = inBath(x, z);
                boolean rim = !water && (inBath(x + 1, z) || inBath(x - 1, z) || inBath(x, z + 1) || inBath(x, z - 1) || inBath(x + 1, z + 1) || inBath(x - 1, z - 1));
                if (water) {
                    set(world, x, GROUND - 2, z, Blocks.TUFF.getDefaultState());
                    set(world, x, GROUND - 1, z, Blocks.WATER.getDefaultState());
                    set(world, x, GROUND, z, Blocks.WATER.getDefaultState());
                    set(world, x, FLOOR, z, Blocks.AIR.getDefaultState());
                } else if (rim) {
                    BlockState rock = rocks[hash(x, z) % rocks.length];
                    set(world, x, GROUND, z, rock);
                    boolean tall = hash(z, x) % 4 == 0;
                    set(world, x, FLOOR, z, tall ? rock : Blocks.AIR.getDefaultState());
                    if (tall && hash(x + 7, z) % 2 == 0) set(world, x, FLOOR + 1, z, snow(2));
                }
            }
        }
        // A screen of bamboo round the north, west and south.
        for (int x = BATH_WEST; x <= BATH_EAST; x++) for (int z : new int[]{BATH_NORTH, BATH_SOUTH}) screen(world, x, z);
        for (int z = BATH_NORTH; z <= BATH_SOUTH; z++) screen(world, BATH_WEST, z);
        // Stepping stones from the back door.
        for (int x = BATH_EAST - 2; x < R_WEST; x++) {
            set(world, x, GROUND, R_DOOR, Blocks.POLISHED_DEEPSLATE.getDefaultState());
            set(world, x, FLOOR, R_DOOR, Blocks.AIR.getDefaultState());
        }
        // A little roof over the near end, on four posts.
        int rx0 = (int) BATH_X + 1, rx1 = (int) BATH_X + 6, rz0 = (int) BATH_Z - 3, rz1 = (int) BATH_Z + 3;
        for (int[] c : new int[][]{{rx0, rz0}, {rx1, rz0}, {rx0, rz1}, {rx1, rz1}}) {
            for (int y = GROUND; y <= FLOOR + 2; y++) set(world, c[0], y, c[1], Blocks.STRIPPED_DARK_OAK_LOG.getDefaultState());
        }
        for (int x = rx0 - 1; x <= rx1 + 1; x++) {
            for (int z = rz0 - 1; z <= rz1 + 1; z++) {
                boolean edge = x == rx0 - 1 || x == rx1 + 1 || z == rz0 - 1 || z == rz1 + 1;
                set(world, x, FLOOR + 3, z, edge ? half(Blocks.DEEPSLATE_TILE_SLAB, false) : Blocks.DEEPSLATE_TILES.getDefaultState());
                if (!edge) set(world, x, FLOOR + 4, z, x == (rx0 + rx1) / 2 ? half(Blocks.DEEPSLATE_TILE_SLAB, false) : snow(2));
            }
        }
        set(world, (rx0 + rx1) / 2, FLOOR + 2, (rz0 + rz1) / 2, chochin(false));
        toro(world, BATH_WEST + 3, FLOOR, BATH_SOUTH - 3);
        toro(world, BATH_EAST - 1, FLOOR, BATH_NORTH + 2);
        for (int[] c : new int[][]{{-512, -326}, {-506, -313}, {-514, -317}}) set(world, c[0], FLOOR + 1, c[1], light(8));
        sign(world, new BlockPos(BATH_EAST - 1, FLOOR, R_DOOR + 2), Blocks.DARK_OAK_SIGN.getDefaultState().with(Properties.ROTATION, 12), "露天風呂", "Outdoor bath", "Mixed · 混浴", "Mind the steps");
    }

    private static void screen(ServerWorld world, int x, int z) {
        if (inBath(x, z)) return;
        for (int y = FLOOR; y <= FLOOR + 2; y++) set(world, x, y, z, Blocks.BAMBOO_FENCE.getDefaultState());
        if (hash(x, z) % 3 != 0) set(world, x, FLOOR + 3, z, Blocks.BAMBOO_FENCE.getDefaultState());
    }

    /** Steam off the bath, thicker in the cold, if anyone's near enough to see it. Called every second. */
    static void steam(ServerWorld world, List<ServerPlayerEntity> players) {
        boolean near = false;
        for (ServerPlayerEntity p : players) if (p.squaredDistanceTo(BATH_X, FLOOR, BATH_Z) < 90 * 90) near = true;
        if (!near) return;
        for (int i = 0; i < 6; i++) {
            double x = BATH_X + (world.random.nextDouble() - 0.5) * BATH_RX * 1.6, z = BATH_Z + (world.random.nextDouble() - 0.5) * BATH_RZ * 1.6;
            if (!inBath(Math.floor(x), Math.floor(z))) continue;
            world.spawnParticles(ParticleTypes.CLOUD, x, FLOOR + 0.1, z, 0, 0.0, 0.05, 0.0, 0.25);
            if (i % 3 == 0) world.spawnParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, x, FLOOR - 0.2, z, 0, 0.0, 0.02, 0.0, 1.0);
        }
    }

    // ------------------------------------------------------------------ the plaza

    /** The ticket booth: a white hut with a window and a little roof, the price board over it. */
    private static void booth(ServerWorld world) {
        int x0 = BOOTH_X - 1, x1 = BOOTH_X + 1, z0 = BOOTH_Z - 2, z1 = BOOTH_Z;
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                set(world, x, GROUND, z, Blocks.POLISHED_DEEPSLATE.getDefaultState());
                for (int y = FLOOR; y <= FLOOR + 2; y++) {
                    boolean corner = (x == x0 || x == x1) && (z == z0 || z == z1);
                    boolean wall = x == x0 || x == x1 || z == z0 || z == z1;
                    BlockState s = corner ? Blocks.STRIPPED_DARK_OAK_LOG.getDefaultState() : wall ? Blocks.WHITE_CONCRETE.getDefaultState() : Blocks.AIR.getDefaultState();
                    if (z == z1 && x == BOOTH_X && y == FLOOR + 1) s = Blocks.GLASS_PANE.getDefaultState().with(Properties.EAST, true).with(Properties.WEST, true);
                    if (z == z1 && x == BOOTH_X && y == FLOOR) s = half(Blocks.DARK_OAK_SLAB, true);
                    set(world, x, y, z, s);
                }
            }
        }
        for (int x = x0 - 1; x <= x1 + 1; x++) {
            for (int z = z0 - 1; z <= z1 + 1; z++) {
                set(world, x, FLOOR + 3, z, half(Blocks.MANGROVE_SLAB, false));
                if (x > x0 - 1 && x < x1 + 1 && z > z0 - 1 && z < z1 + 1) set(world, x, FLOOR + 3, z, Blocks.MANGROVE_PLANKS.getDefaultState());
            }
        }
        for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++) set(world, x, FLOOR + 4, z, snow(3));
        set(world, BOOTH_X, FLOOR + 2, BOOTH_Z - 1, Blocks.LANTERN.getDefaultState().with(Properties.HANGING, true));
        set(world, BOOTH_X, FLOOR + 1, z1 + 1, light(12));
        slab(world, "booth:board", "minecraft:red_concrete", x0 - 0.4, FLOOR + 2.15, z1 + 1.02, x1 + 1.4, FLOOR + 2.95, z1 + 1.1);
        words(world, "booth:kana", new Vec3d(BOOTH_X + 0.5, FLOOR + 2.25, z1 + 1.12), 0f, "リフト券 売り場", 0xFFFFFFFF, 0x00000000, 2.0f);
        sign(world, new BlockPos(x1 + 1, FLOOR, z1 + 1), Blocks.DARK_OAK_SIGN.getDefaultState().with(Properties.ROTATION, 0), "リフト券", "Lift & one run", "¥500", "ナイター 〜21:00");
    }

    /** Ski racks along the front of the inn: a rail on posts, skis and boards leant against it in every colour. */
    private static void racks(ServerWorld world) {
        String[] colours = {"red", "blue", "yellow", "white", "black", "orange", "light_blue", "lime"};
        int x = R_EAST + 4;
        for (int part = 0; part < 2; part++) {
            int from = part == 0 ? R_NORTH + 1 : R_DOOR + 3, to = part == 0 ? R_DOOR - 3 : R_SOUTH - 1;
            for (int z = from; z <= to; z += Math.max(1, to - from)) {
                set(world, x, FLOOR, z, Blocks.DARK_OAK_FENCE.getDefaultState());
                set(world, x, FLOOR + 1, z, Blocks.DARK_OAK_FENCE.getDefaultState());
            }
            slab(world, "rack:rail:" + part, "minecraft:stripped_dark_oak_log", x + 0.35, FLOOR + 1.55, from + 0.4, x + 0.65, FLOOR + 1.75, to + 0.6);
            int n = 0;
            for (double z = from + 0.8; z < to + 0.3; z += 0.42, n++) {
                if (hash(n, part) % 5 == 0) continue;
                String c = colours[hash(n * 3, part + 11) % colours.length];
                Quaternionf lean = new Quaternionf().rotateZ(-0.2f);
                box(world, "rack:ski:" + part + ":" + n, new Vec3d(x + 0.85, FLOOR + 0.95, z), "minecraft:" + c + "_concrete", lean, new Vector3f(0.08f, 1.9f, 0.13f), new Vector3f());
            }
        }
        // A pair stuck upright in the snow by the door, as if someone's just gone in.
        box(world, "door:ski:a", new Vec3d(R_EAST + 2.6, FLOOR + 0.7, R_DOOR + 2.3), "minecraft:red_concrete", new Quaternionf().rotateX(0.08f), new Vector3f(0.08f, 1.8f, 0.13f), new Vector3f());
        box(world, "door:ski:b", new Vec3d(R_EAST + 2.6, FLOOR + 0.7, R_DOOR + 2.55), "minecraft:red_concrete", new Quaternionf().rotateX(-0.06f), new Vector3f(0.08f, 1.8f, 0.13f), new Vector3f());
    }

    /** The car park: ploughed, lined out, snow banked round it, lamps; a bus stop by the road with a shelter. */
    private static void park(ServerWorld world) {
        for (int x = PARK_WEST; x <= PARK_EAST; x++) {
            for (int z = PARK_NORTH; z <= PARK_SOUTH; z++) {
                set(world, x, FLOOR, z, Blocks.AIR.getDefaultState());
                boolean line = (z == PARK_NORTH + 5 || z == PARK_SOUTH - 5) && (x - PARK_WEST) % 3 == 0 || (x - PARK_WEST) % 3 == 0 && (z < PARK_NORTH + 5 || z > PARK_SOUTH - 5);
                set(world, x, GROUND, z, line ? Blocks.WHITE_CONCRETE.getDefaultState() : Blocks.GRAY_CONCRETE.getDefaultState());
            }
        }
        // Ploughed snow in heaps along the edges.
        for (int x = PARK_WEST - 1; x <= PARK_EAST + 1; x++) {
            for (int z : new int[]{PARK_NORTH - 1, PARK_SOUTH + 1}) {
                if (hash(x, z) % 4 == 0) continue;
                set(world, x, FLOOR, z, hash(z, x) % 3 == 0 ? Blocks.SNOW_BLOCK.getDefaultState() : snow(5 + hash(x, z) % 3));
            }
        }
        for (int x : new int[]{PARK_WEST + 7, PARK_EAST - 7}) lampPost(world, x, FLOOR, (PARK_NORTH + PARK_SOUTH) / 2, 4);
        for (int x : new int[]{PARK_WEST + 7, PARK_EAST - 7}) set(world, x, FLOOR + 2, (PARK_NORTH + PARK_SOUTH) / 2 + 2, light(13));
        sign(world, new BlockPos(PARK_EAST - 1, FLOOR, PARK_NORTH - 2), Blocks.DARK_OAK_SIGN.getDefaultState().with(Properties.ROTATION, 12), "P 駐車場", "Car park", "無料 · Free", "");
        // The bus stop, on the far side of the road: a shelter with a bench, the round sign on its pole.
        int bx = ROAD_EAST + 3, bz = PARK_SOUTH - 4;
        for (int z = bz; z <= bz + 3; z++) {
            set(world, bx + 2, FLOOR, z, Blocks.STRIPPED_DARK_OAK_WOOD.getDefaultState());
            set(world, bx + 2, FLOOR + 1, z, z == bz || z == bz + 3 ? Blocks.STRIPPED_DARK_OAK_LOG.getDefaultState() : Blocks.GLASS_PANE.getDefaultState().with(Properties.NORTH, true).with(Properties.SOUTH, true));
            set(world, bx + 2, FLOOR + 2, z, Blocks.STRIPPED_DARK_OAK_LOG.getDefaultState());
            for (int x = bx; x <= bx + 2; x++) {
                set(world, x, FLOOR + 3, z, half(Blocks.MANGROVE_SLAB, false));
                set(world, x, FLOOR + 4, z, snow(2));
            }
            if (z > bz && z < bz + 3) set(world, bx + 1, FLOOR, z, stair(Blocks.DARK_OAK_STAIRS, Direction.EAST, false));
        }
        for (int y = FLOOR; y <= FLOOR + 2; y++) set(world, bx - 1, y, bz - 1, Blocks.IRON_BARS.getDefaultState());
        slab(world, "bus:sign", "minecraft:blue_concrete", bx - 1.0, FLOOR + 3.0, bz - 0.55, bx + 0.0, FLOOR + 3.9, bz - 0.47);
        words(world, "bus:kana", new Vec3d(bx - 0.5, FLOOR + 3.15, bz - 0.45), 0f, "バス停", 0xFFFFFFFF, 0x00000000, 1.3f);
        sign(world, new BlockPos(bx + 1, FLOOR, bz + 4), Blocks.DARK_OAK_SIGN.getDefaultState().with(Properties.ROTATION, 4), "ちねつスキー場前", "Ski Ground", "Bus: 7:40 12:10", "16:30 19:50");
        set(world, bx + 1, FLOOR + 2, bz + 1, light(11));
    }

    /**
     * The two chartered coaches the school came up in, parked side by side in the car park with their doors to the
     * yard: there while the second years are on the mountain, gone again once they've gone home.
     */
    static void coaches(ServerWorld world, boolean present) {
        for (int c = 0; c < 2; c++) {
            double z0 = -297.8 + c * 4.6, z1 = z0 + 2.5, x0 = -495.5, x1 = -483.2;
            String k = "coach" + c + ":";
            if (!present) {
                for (String part : COACH_PARTS) {
                    Entity e = world.getEntity(id(k + part));
                    if (e != null) e.discard();
                }
                continue;
            }
            slab(world, k + "skirt", "minecraft:light_blue_concrete", x0, FLOOR + 0.35, z0, x1, FLOOR + 1.05, z1);
            slab(world, k + "body", "minecraft:white_concrete", x0, FLOOR + 1.05, z0, x1, FLOOR + 1.75, z1);
            slab(world, k + "glass", "minecraft:black_stained_glass", x0 + 0.3, FLOOR + 1.75, z0 - 0.02, x1 - 0.3, FLOOR + 2.75, z1 + 0.02);
            slab(world, k + "roof", "minecraft:white_concrete", x0, FLOOR + 2.75, z0, x1, FLOOR + 3.25, z1);
            slab(world, k + "snow", "minecraft:snow_block", x0 + 0.4, FLOOR + 3.25, z0 + 0.2, x1 - 0.8, FLOOR + 3.4, z1 - 0.2);
            slab(world, k + "stripe", "minecraft:blue_concrete", x0, FLOOR + 1.45, z0 - 0.01, x1, FLOOR + 1.6, z1 + 0.01);
            slab(world, k + "screen", "minecraft:gray_stained_glass", x1 - 0.05, FLOOR + 1.3, z0 + 0.15, x1 + 0.02, FLOOR + 2.9, z1 - 0.15);
            slab(world, k + "door", "minecraft:gray_stained_glass", x1 - 1.6, FLOOR + 0.4, z0 - 0.04, x1 - 0.7, FLOOR + 2.7, z0 + 0.1);
            slab(world, k + "lampL", "minecraft:sea_lantern", x1 - 0.02, FLOOR + 0.6, z0 + 0.2, x1 + 0.04, FLOOR + 0.85, z0 + 0.6);
            slab(world, k + "lampR", "minecraft:sea_lantern", x1 - 0.02, FLOOR + 0.6, z1 - 0.6, x1 + 0.04, FLOOR + 0.85, z1 - 0.2);
            for (int w = 0; w < 4; w++) {
                double wx = w < 2 ? x0 + 1.4 : x1 - 2.4, wz = w % 2 == 0 ? z0 - 0.05 : z1 - 0.3;
                slab(world, k + "wheel" + w, "minecraft:black_concrete", wx, FLOOR, wz, wx + 1.0, FLOOR + 0.9, wz + 0.35);
            }
            words(world, k + "sign", new Vec3d(x1 + 0.06, FLOOR + 2.85, (z0 + z1) / 2), 90f, "貸切 · School trip", 0xFFFFC040, 0xFF101010, 0.35f);
        }
    }

    private static final String[] COACH_PARTS = {"skirt", "body", "glass", "roof", "snow", "stripe", "screen", "door", "lampL", "lampR",
            "wheel0", "wheel1", "wheel2", "wheel3", "sign"};

    /** Stone lanterns along the paths, so at night there's a line of little lights from the road to the door. */
    private static void lanterns(ServerWorld world) {
        for (int x = R_EAST + 6; x <= -444; x += 7) {
            toro(world, x, FLOOR, R_DOOR - 3);
            toro(world, x, FLOOR, R_DOOR + 3);
        }
        for (int z = PARK_NORTH - 3; z >= -312; z -= 8) toro(world, ROAD_WEST - 2, FLOOR, z);
        for (int z = ROAD_END - 4; z > PAD_SOUTH; z -= 12) {
            lampPost(world, ROAD_WEST - 2, terrain(world, ROAD_WEST - 2, z), z, 4);
        }
        // Lamps lighting the plaza and the bottom of the lift.
        for (int[] c : new int[][]{{-466, -330}, {-452, -326}, {-440, -306}, {-470, -304}, {-456, -298}}) {
            lampPost(world, c[0], FLOOR, c[1], 5);
            set(world, c[0] + 1, FLOOR + 2, c[1], light(14));
        }
    }

    /** A kamakura: the snow hut children build, a dome with a low door, a lamp and a cushion inside. */
    private static void kamakura(ServerWorld world, int cx, int cz) {
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                for (int dy = 0; dy <= 3; dy++) {
                    double d = Math.sqrt(dx * dx + dz * dz + dy * dy * 1.3);
                    boolean door = dx >= 1 && dz == 0 && dy <= 1;
                    BlockState s = d <= 1.9 || door ? Blocks.AIR.getDefaultState() : d <= 2.95 ? Blocks.SNOW_BLOCK.getDefaultState() : null;
                    if (s != null) set(world, cx + dx, FLOOR + dy, cz + dz, s);
                }
            }
        }
        set(world, cx, FLOOR + 4, cz, snow(3));
        set(world, cx - 1, FLOOR, cz, Blocks.LANTERN.getDefaultState());
        set(world, cx, FLOOR, cz, Blocks.RED_CARPET.getDefaultState());
        set(world, cx, FLOOR, cz - 1, Blocks.RED_CARPET.getDefaultState());
    }

    /** The course guide by the lift: a board on two posts with the runs, the lift and the night session on it. */
    private static void guide(ServerWorld world) {
        int x = -451, z = -307;
        for (int dz : new int[]{-2, 2}) for (int y = FLOOR; y <= FLOOR + 3; y++) set(world, x, y, z + dz, Blocks.STRIPPED_DARK_OAK_LOG.getDefaultState());
        for (int dz = -2; dz <= 2; dz++) {
            set(world, x, FLOOR + 4, z + dz, Math.abs(dz) == 2 ? half(Blocks.DEEPSLATE_TILE_SLAB, false) : stair(Blocks.DEEPSLATE_TILE_STAIRS, Direction.WEST, false));
            set(world, x, FLOOR + 5, z + dz, snow(1));
        }
        slab(world, "guide:board", "minecraft:dark_oak_planks", x + 0.3, FLOOR + 1.2, z - 1.5, x + 0.7, FLOOR + 3.6, z + 2.5);
        slab(world, "guide:face", "minecraft:white_concrete", x + 0.7, FLOOR + 1.35, z - 1.35, x + 0.74, FLOOR + 3.45, z + 2.35);
        words(world, "guide:title", new Vec3d(x + 0.76, FLOOR + 3.0, z + 0.5), -90f, "ゲレンデマップ", 0xFF1A1A1A, 0x00000000, 1.4f);
        words(world, "guide:lines", new Vec3d(x + 0.76, FLOOR + 1.45, z + 0.5), -90f,
                "◆ 山頂コース  上級  550m\n● ファミリーコース  初級  170m\n■ 第1リフト  4人乗り\n● ナイター  16:00〜21:00\n♨ 山の宿  日帰り湯", 0xFF202020, 0x00000000, 0.75f);
        words(world, "guide:red", new Vec3d(x + 0.76, FLOOR + 2.75, z + 0.5), -90f, "COURSE GUIDE", 0xFFB02020, 0x00000000, 0.6f);
    }

    /** Snowy conifers along the back and the west side of the yard, never on a path or in front of anything. */
    private static void trees(ServerWorld world) {
        int planted = 0;
        for (int x = PAD_WEST + 2; x <= PAD_EAST - 2; x += 5) {
            for (int z = PAD_NORTH + 2; z <= PAD_SOUTH - 2; z += 5) {
                int jx = x + hash(x, z) % 3 - 1, jz = z + hash(z, x) % 3 - 1;
                boolean west = jx < PAD_WEST + 6 && (jz < PARK_NORTH - 3 || jz > PARK_SOUTH + 3) && Math.abs(jz - WEST_GATE.getZ()) > 4;
                boolean north = jz < PAD_NORTH + 7 && (jx < -476 || jx > -416);
                if (!west && !north || hash(jx, jz) % 4 == 0) continue;
                if (jx >= BATH_WEST - 2 && jx <= BATH_EAST + 2 && jz >= BATH_NORTH - 2 && jz <= BATH_SOUTH + 2) continue;
                if (!world.isAir(new BlockPos(jx, FLOOR + 1, jz))) continue;
                conifer(world, jx, FLOOR, jz, hash(jx, jz));
                planted++;
            }
        }
        Kokuhaku.LOG.info("Ski base: {} snowy conifers round the yard", planted);
    }

    // ------------------------------------------------------------------ the snow on the yard, once everything stands on it

    /**
     * The ways people go across the yard, trodden down: from the car park and the bus up the road, to the inn's door,
     * the ticket window, the queue for the lift and the kamakura. Each is its points, x z.
     */
    private static final double[][][] TRODDEN = {
            {{-479.5, -318.5}, {-472, -318.5}, {-465, -318}, {-458, -317.5}, {-452, -316.5}, {-447, -314}, {-445.5, -313.6}},
            {{-445.5, -313.6}, {-441.5, -314.5}, {-438, -316}, {-435.5, -317.6}},
            {{-462.5, -301}, {-461.5, -306}, {-459, -311}, {-455, -315.5}, {-452, -316.5}},
            {{-467, -297}, {-464.5, -299}, {-462.5, -301}},
            {{-473.5, -303}, {-469, -304.5}, {-464.5, -307}, {-461.5, -307}},
            {{-474, -297}, {-472, -302}, {-471, -309}, {-470.5, -314}, {-470, -318.5}},
            {{-452, -316.5}, {-450, -311}, {-449.5, -307.5}}};
    /** Where skis have come in off the run: to the racks by the inn, to the queue for the lift, and round past the booth. */
    private static final double[][][] TRACKS = {
            {{-456.5, -333.5}, {-460, -330.5}, {-465, -328}, {-470.5, -326.4}, {-476.2, -325.6}},
            {{-455.5, -333}, {-451, -330.6}, {-445, -327}, {-440, -322.5}, {-436.5, -319}},
            {{-458, -332.5}, {-462.5, -327}, {-463.5, -322}, {-461.5, -319}}};
    /** Heaps of snow shovelled off the paths and ploughed off the car park: x, z, the two radii, and how high in eighths. */
    private static final double[][] HEAPS = {
            {-498.5, -300.5, 3.2, 2.2, 15}, {-498.5, -277.5, 3, 2.4, 13}, {-494, -301, 2, 1.6, 9}, {-466.5, -277.5, 1.8, 2.2, 11},
            {-466, -326.5, 2.6, 1.6, 11}, {-458.5, -321.5, 1.6, 1.3, 8}, {-427.5, -313, 2.2, 2.8, 13}, {-440.5, -319.5, 1.4, 1.4, 7},
            {-418.5, -300, 2.4, 3, 12}, {-476.5, -337, 2.2, 1.6, 10}};

    private static double toSegment(double x, double z, double[] a, double[] b) {
        double vx = b[0] - a[0], vz = b[1] - a[1], len = vx * vx + vz * vz;
        double t = len < 1e-9 ? 0 : Math.max(0, Math.min(1, ((x - a[0]) * vx + (z - a[1]) * vz) / len));
        return Math.hypot(x - (a[0] + vx * t), z - (a[1] + vz * t));
    }

    private static double toLines(double x, double z, double[][][] lines) {
        double best = Double.MAX_VALUE;
        for (double[][] line : lines) for (int i = 0; i + 1 < line.length; i++) best = Math.min(best, toSegment(x, z, line[i], line[i + 1]));
        return best;
    }

    /** Gentle lumps and hollows, a few blocks across: 0 to 1. */
    private static double lumps(double x, double z, int cell, int salt) {
        double fx = x / cell, fz = z / cell;
        int ix = (int) Math.floor(fx), iz = (int) Math.floor(fz);
        double tx = fx - ix, tz = fz - iz;
        tx = tx * tx * (3 - 2 * tx);
        tz = tz * tz * (3 - 2 * tz);
        double a = hash(ix + salt, iz) % 1000 / 1000.0, b = hash(ix + 1 + salt, iz) % 1000 / 1000.0;
        double c = hash(ix + salt, iz + 1) % 1000 / 1000.0, d = hash(ix + 1 + salt, iz + 1) % 1000 / 1000.0;
        return (a + (b - a) * tx) * (1 - tz) + (c + (d - c) * tx) * tz;
    }

    /** How high something stands in the yard here for snow to drift up against: a wall, a post, a fence, a heap. */
    private static int stands(ServerWorld world, int x, int z) {
        int high = 0;
        for (int y = FLOOR; y <= FLOOR + 2; y++) {
            BlockPos at = new BlockPos(x, y, z);
            BlockState s = world.getBlockState(at);
            if (s.isAir() || s.isOf(Blocks.SNOW) || s.isOf(Blocks.LIGHT) || s.isIn(BlockTags.ALL_SIGNS) || s.isIn(BlockTags.BANNERS) || s.isIn(BlockTags.WOOL_CARPETS)) break;
            if (s.isFullCube(world, at) || s.isIn(BlockTags.FENCES) || s.isIn(BlockTags.WALLS) || s.getBlock() instanceof net.minecraft.block.PaneBlock || s.getBlock() instanceof StairsBlock || s.getBlock() instanceof SlabBlock) high++;
            else break;
        }
        return high;
    }

    /** Ploughed and kept clear: the roads and the car park. */
    private static boolean ploughed(int x, int z) {
        return x >= ROAD_WEST && x <= ROAD_EAST && z >= PARK_NORTH - 4 || x >= PARK_WEST && x <= PARK_EAST && z >= PARK_NORTH && z <= PARK_SOUTH
                || x <= PARK_WEST && z >= WEST_GATE.getZ() - 1 && z <= WEST_GATE.getZ() + 1;
    }

    /**
     * The snow on the yard, the way it lies after a week of it: a little uneven all over, banked up against every wall
     * and fence and drifted deeper on their lee side, trodden down to grit and slush along the ways people go, pressed
     * into two grooves where skis have come in off the run, and heaped up where it's been shovelled off the paths and
     * ploughed off the car park. Only open ground under the sky: never under the eaves, on a step, a deck or a path
     * that's been laid.
     */
    static void yard(ServerWorld world) {
        int x0 = PAD_WEST, x1 = PAD_EAST, z0 = PAD_NORTH, z1 = PAD_SOUTH;
        int[][] high = new int[x1 - x0 + 9][z1 - z0 + 9];
        for (int x = x0 - 4; x <= x1 + 4; x++) for (int z = z0 - 4; z <= z1 + 4; z++) high[x - x0 + 4][z - z0 + 4] = stands(world, x, z);
        int laid = 0;
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                if (ploughed(x, z)) continue;
                BlockPos ground = new BlockPos(x, GROUND, z), floor = ground.up();
                BlockState soil = world.getBlockState(ground), lying = world.getBlockState(floor);
                if (!soil.isOf(Blocks.GRASS_BLOCK) && !soil.isOf(Blocks.DIRT) && !soil.isOf(Blocks.PACKED_MUD) && !soil.isOf(Blocks.GRAVEL)) continue;
                if (!lying.isAir() && !lying.isOf(Blocks.SNOW)) continue;
                boolean open = true;
                for (int y = FLOOR + 1; y <= FLOOR + 16 && open; y++) {
                    BlockState above = world.getBlockState(new BlockPos(x, y, z));
                    open = above.isAir() || above.isOf(Blocks.LIGHT) || above.isOf(Blocks.SNOW);
                }
                double cx = x + 0.5, cz = z + 0.5;
                double depth = 0;
                if (open) {
                    depth = 2 + lumps(cx, cz, 7, 3) * 1.6 + lumps(cx, cz, 3, 11) * 0.9;
                    // Banked against whatever stands, deepest just past it on the side away from the wind off the
                    // mountain: up a wall, all along a fence, but no more than a little cone round a lone post.
                    double bank = 0;
                    for (int dx = -3; dx <= 3; dx++) {
                        for (int dz = -3; dz <= 3; dz++) {
                            int h = high[x + dx - x0 + 4][z + dz - z0 + 4];
                            if (h == 0) continue;
                            double r = Math.hypot(dx, dz);
                            double lee = dx < 0 || dz < 0 ? 1.0 : 0.0;
                            double reach = 2.4 + lee;
                            if (r >= reach) continue;
                            bank += (reach - r) / reach * h * 0.55 * (1 + lee * 0.5);
                        }
                    }
                    depth += Math.min(7, bank);
                    for (double[] heap : HEAPS) {
                        double u = (cx - heap[0]) / heap[2], v = (cz - heap[1]) / heap[3], r = u * u + v * v;
                        if (r < 1) depth = Math.max(depth, 2 + (heap[4] - 2) * Math.pow(1 - r, 0.6) + lumps(cx, cz, 2, 29) * 1.2);
                    }
                    if (toLines(cx, cz, TRACKS) < 0.75) depth = Math.min(depth, 2);
                }
                double path = toLines(cx, cz, TRODDEN);
                BlockState bed = soil.isOf(Blocks.GRASS_BLOCK) ? soil : Blocks.GRASS_BLOCK.getDefaultState();
                if (path < 0.8) {
                    // Trodden right down: grit put down for the ice, slush, and snow packed hard.
                    int r = hash(x * 5, z * 3) % 10;
                    bed = r < 4 ? Blocks.GRAVEL.getDefaultState() : r < 6 ? Blocks.PACKED_MUD.getDefaultState() : Blocks.SNOW_BLOCK.getDefaultState();
                    depth = 0;
                } else if (path < 1.7) {
                    depth = Math.min(depth, 1);
                } else if (path < 2.5) {
                    depth = Math.min(depth, 2 + lumps(cx, cz, 2, 7));
                }
                // Under the eaves: bare, and a little damp.
                if (!open && path >= 0.8) bed = hash(x, z * 7) % 3 == 0 ? Blocks.GRAVEL.getDefaultState() : Blocks.COARSE_DIRT.getDefaultState();
                int layers = Math.max(0, Math.min(15, (int) Math.round(depth)));
                if (bed.isOf(Blocks.GRASS_BLOCK)) bed = bed.with(Properties.SNOWY, layers > 0);
                world.setBlockState(ground, bed, FLAGS);
                BlockPos second = floor.up();
                if (world.getBlockState(second).isOf(Blocks.SNOW)) world.setBlockState(second, Blocks.AIR.getDefaultState(), FLAGS);
                if (layers == 0) world.setBlockState(floor, Blocks.AIR.getDefaultState(), FLAGS);
                else if (layers < 8) world.setBlockState(floor, snow(layers), FLAGS);
                else {
                    world.setBlockState(floor, Blocks.SNOW_BLOCK.getDefaultState(), FLAGS);
                    if (layers > 8 && world.isAir(second)) world.setBlockState(second, snow(layers - 8), FLAGS);
                }
                laid++;
            }
        }
        int marks = skiTracks(world);
        Kokuhaku.LOG.info("Ski base: snow laid over {} blocks of the yard, {} ski marks in it", laid, marks);
    }

    /** Where the top of the snow is here, to the eighth. */
    private static double snowAt(ServerWorld world, double x, double z) {
        int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
        for (int y = FLOOR + 2; y >= GROUND; y--) {
            BlockState s = world.getBlockState(new BlockPos(bx, y, bz));
            if (s.isOf(Blocks.SNOW)) return y + s.get(SnowBlock.LAYERS) / 8.0;
            if (!s.isAir() && !s.isOf(Blocks.LIGHT)) return y + 1;
        }
        return FLOOR;
    }

    /** Two grooves pressed into the snow by a pair of skis, and the pole marks either side. */
    private static int skiTracks(ServerWorld world) {
        int n = 0;
        for (int t = 0; t < TRACKS.length; t++) {
            double[][] line = TRACKS[t];
            int k = 0;
            for (int i = 0; i + 1 < line.length; i++) {
                double[] a = line[i], b = line[i + 1];
                double len = Math.hypot(b[0] - a[0], b[1] - a[1]);
                double hx = (b[0] - a[0]) / len, hz = (b[1] - a[1]) / len, sx = -hz, sz = hx;
                Quaternionf turn = new Quaternionf().rotateY((float) Math.atan2(hx, hz));
                for (double u = 0; u < len; u += 0.7, k++) {
                    double step = Math.min(0.7, len - u);
                    double mx = a[0] + hx * (u + step / 2), mz = a[1] + hz * (u + step / 2);
                    for (int s : new int[]{-1, 1}) {
                        double px = mx + sx * 0.13 * s, pz = mz + sz * 0.13 * s;
                        double y = Math.max(snowAt(world, px - hx * step / 2, pz - hz * step / 2), snowAt(world, px + hx * step / 2, pz + hz * step / 2));
                        box(world, "track:" + t + ":" + k + ":" + s, new Vec3d(px, y + 0.004, pz), "minecraft:light_gray_concrete_powder", turn, new Vector3f(0.07f, 0.008f, (float) step + 0.03f), new Vector3f());
                        n++;
                    }
                    if (k % 3 == 1) {
                        int s = k % 2 == 0 ? 1 : -1;
                        double px = mx + sx * 0.62 * s, pz = mz + sz * 0.62 * s;
                        box(world, "track:" + t + ":" + k + ":pole", new Vec3d(px, snowAt(world, px, pz) + 0.004, pz), "minecraft:light_gray_concrete_powder", turn, new Vector3f(0.09f, 0.008f, 0.09f), new Vector3f());
                        n++;
                    }
                }
            }
        }
        return n;
    }

    /**
     * Snow only lies on a flat full top: any left on a slab, a lantern, a post or the air once the building's done
     * goes.
     */
    static void settle(ServerWorld world, int x0, int z0, int x1, int z1, int y0, int y1) {
        int gone = 0;
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                for (int y = y0; y <= y1; y++) {
                    BlockPos at = new BlockPos(x, y, z);
                    if (!world.getBlockState(at).isOf(Blocks.SNOW)) continue;
                    BlockPos down = at.down();
                    if (world.getBlockState(down).isSideSolidFullSquare(world, down, Direction.UP)) continue;
                    if (++gone <= 12) Kokuhaku.LOG.info("Ski: loose snow at {} on {}", at.toShortString(), world.getBlockState(down));
                    world.setBlockState(at, Blocks.AIR.getDefaultState(), FLAGS);
                }
            }
        }
        if (gone > 0) Kokuhaku.LOG.info("Ski: {} bits of loose snow taken off between {},{} and {},{}", gone, x0, z0, x1, z1);
    }
}
