package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.block.ChochinBlock;
import com.kokuhaku.block.ModBlocks;
import com.kokuhaku.world.town.Town;
import net.minecraft.block.AbstractFurnaceBlock;
import net.minecraft.block.BarrelBlock;
import net.minecraft.block.BellBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.CandleBlock;
import net.minecraft.block.SlabBlock;
import net.minecraft.block.StairsBlock;
import net.minecraft.block.WallSkullBlock;
import net.minecraft.block.entity.SignBlockEntity;
import net.minecraft.block.entity.SignText;
import net.minecraft.block.enums.Attachment;
import net.minecraft.block.enums.SlabType;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.nbt.StringNbtReader;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.Properties;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What the festival looks like: the field turned into a summer matsuri for one day. Rows of yatai down both sides
 * of a stone path to a little shrine at the north end, red and white chochin strung across the way between them,
 * and at the south end the yagura, the drum tower everyone dances round after dark.
 * <p>
 * The field's waypoints lie on a five-block grid, and people walk the lines between them. Everything here is built
 * inside the four-by-four squares those lines leave, so nothing stands where anyone walks; only the lantern strings
 * cross the lines, well over everyone's heads. Whatever was there before goes back when it's packed away.
 */
final class FestivalGrounds {
    /** On everything the festival brings that isn't a block, so it can all be found and taken away again. */
    static final String TAG = "kokuhaku_festival";
    /** The field's waypoint grid: the line every five blocks, west to east and north to south. */
    private static final int GRID_X = -515, GRID_Z = -105, CELL = 5, INSIDE = 4;
    /** Columns of squares: the stalls face each other across the path in B and D, and the path runs down C. */
    private static final int COL_A = 0, COL_B = 1, COL_C = 2, COL_D = 3, COL_E = 4;
    /** Rows of squares: the shrine at the top, stalls down to the path's gate, the drum tower in the dancing ground. */
    private static final int SHRINE_ROW = 1, FIRST_STALL_ROW = 2, LAST_STALL_ROW = 7, GATE_ROW = 8, YAGURA_ROW = 12, BENCH_ROW = 11;
    /** Clear head room over where anyone walks; strings and eaves stay above it. */
    private static final int HEADROOM = 3, STRING = 5, YAGURA_STRING = 7, STRING_REACH = 8;
    private static final int FLAGS = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;

    /** One kind of stall: what's written on it, and what its awning's striped in. */
    record Kind(String kana, String name, String price, Block awning, Block stripe) {
    }

    /** The story's four keep their places in the list; the rest are only for the look of the thing, and a snack. */
    static final List<Kind> KINDS = List.of(
            new Kind("たこ焼き", "Takoyaki", "¥300", Blocks.RED_WOOL, Blocks.WHITE_WOOL),
            new Kind("おみくじ", "Fortunes", "¥200", Blocks.RED_WOOL, Blocks.WHITE_WOOL),
            new Kind("お化け屋敷", "Haunted House", "2-B", Blocks.BLACK_WOOL, Blocks.PURPLE_WOOL),
            new Kind("写真", "Photo Booth", "¥100", Blocks.PINK_WOOL, Blocks.WHITE_WOOL),
            new Kind("焼きそば", "Yakisoba", "¥500", Blocks.ORANGE_WOOL, Blocks.WHITE_WOOL),
            new Kind("かき氷", "Kakigori", "¥300", Blocks.LIGHT_BLUE_WOOL, Blocks.WHITE_WOOL),
            new Kind("金魚すくい", "Goldfish", "¥300", Blocks.BLUE_WOOL, Blocks.WHITE_WOOL),
            new Kind("輪投げ", "Ring Toss", "¥300", Blocks.GREEN_WOOL, Blocks.WHITE_WOOL),
            new Kind("お面", "Masks", "¥800", Blocks.RED_WOOL, Blocks.WHITE_WOOL),
            new Kind("りんご飴", "Candy Apples", "¥200", Blocks.RED_WOOL, Blocks.WHITE_WOOL),
            new Kind("射的", "Shooting", "¥300", Blocks.YELLOW_WOOL, Blocks.WHITE_WOOL),
            new Kind("お守り", "Charms", "¥500", Blocks.WHITE_WOOL, Blocks.RED_WOOL));
    static final int TAKOYAKI = 0, FORTUNES = 1, HAUNTED = 2, PHOTO = 3, YAKISOBA = 4, KAKIGORI = 5, GOLDFISH = 6, RING_TOSS = 7, MASKS = 8, CANDY_APPLES = 9, SHOOTING = 10, CHARMS = 11;
    /** Where each one stands, as a column and a row; a missing kind is a bench and a red parasol. */
    private static final int[][] STALLS = {
            {COL_B, 2, FORTUNES}, {COL_D, 2, CHARMS},
            {COL_B, 3, MASKS}, {COL_D, 3, CANDY_APPLES},
            {COL_B, 4, TAKOYAKI}, {COL_D, 4, YAKISOBA},
            {COL_B, 5, GOLDFISH}, {COL_D, 5, KAKIGORI},
            {COL_B, 6, RING_TOSS}, {COL_D, 6, SHOOTING},
            {COL_B, 7, PHOTO}, {COL_D, 7, HAUNTED},
            {COL_A, BENCH_ROW, -1}, {COL_E, BENCH_ROW, -1}, {COL_A, BENCH_ROW + 2, -1}, {COL_E, BENCH_ROW + 2, -1}};
    /** The goldfish, orange and white, and one red. */
    private static final int[] FISH = {1 << 16, 1 << 16 | 1 << 8, 14 << 16, 1 << 16 | 2 << 8, 1 << 16};

    /** Every block put down, and what was there before it. */
    private static final Map<BlockPos, BlockState> was = new LinkedHashMap<>();
    private static final List<BlockPos> lanterns = new ArrayList<>();
    private static final Set<Long> walked = new HashSet<>();
    private static int ground = 0;
    private static Vec3d yagura = null, drum = null;
    private static boolean lit = false;

    private FestivalGrounds() {
    }

    static void clear() {
        was.clear();
        lanterns.clear();
        walked.clear();
        yagura = null;
        drum = null;
        lit = false;
    }

    /** The middle of the drum tower, at the height people stand: the dancers go round it. Null with no festival up. */
    static Vec3d yagura() {
        return yagura;
    }

    /** Where the drummer stands, up on the tower. */
    static Vec3d drummer() {
        return drum;
    }

    // ------------------------------------------------------------------ the grid

    private static long key(int x, int z) {
        return (long) x << 32 | (z & 0xFFFFFFFFL);
    }

    private static boolean onAWalk(int x, int z) {
        return walked.contains(key(x, z));
    }

    /** Every waypoint on and round the field, and every straight line between two of them. */
    private static void mapWalks(Town town, BlockPos middle) {
        walked.clear();
        for (int n = 0; n < town.graph.size(); n++) {
            BlockPos a = town.graph.pos(n);
            if (a.getManhattanDistance(middle) > 120) continue;
            walked.add(key(a.getX(), a.getZ()));
            for (int m : town.graph.neighbours(n)) {
                BlockPos b = town.graph.pos(m);
                int steps = Math.max(Math.abs(b.getX() - a.getX()), Math.abs(b.getZ() - a.getZ()));
                for (int i = 1; i < steps; i++) {
                    walked.add(key(Math.round(a.getX() + (b.getX() - a.getX()) * i / (float) steps), Math.round(a.getZ() + (b.getZ() - a.getZ()) * i / (float) steps)));
                }
            }
        }
    }

    /** The north-west corner of a square's inside. */
    private static BlockPos square(int col, int row) {
        return new BlockPos(GRID_X + col * CELL + 1, ground, GRID_Z + row * CELL + 1);
    }

    /** A whole square free: level ground, nothing standing on it, and nobody's way across it. */
    private static boolean free(ServerWorld world, BlockPos corner) {
        for (int dx = 0; dx < INSIDE; dx++) {
            for (int dz = 0; dz < INSIDE; dz++) {
                BlockPos at = corner.add(dx, 0, dz);
                if (onAWalk(at.getX(), at.getZ()) || !world.getBlockState(at.down()).isSolidBlock(world, at.down())) return false;
                for (int dy = 0; dy <= HEADROOM; dy++) if (!world.isAir(at.up(dy))) return false;
            }
        }
        return true;
    }

    // ------------------------------------------------------------------ putting things down

    private static void put(ServerWorld world, BlockPos at, BlockState state) {
        // The one rule: nothing low enough to walk into goes on a line people walk.
        if (onAWalk(at.getX(), at.getZ()) && at.getY() < ground + HEADROOM && !state.isOf(Blocks.WATER)) {
            Kokuhaku.LOG.warn("Festival: kept {} off the walk at {}", state.getBlock(), at.toShortString());
            return;
        }
        BlockPos fixed = at.toImmutable();
        was.putIfAbsent(fixed, world.getBlockState(fixed));
        world.setBlockState(fixed, state, FLAGS);
    }

    /** Overhead: only into thin air, so a string never cuts through anything that's already there. */
    private static void hang(ServerWorld world, BlockPos at, BlockState state) {
        if (world.isAir(at) || was.containsKey(at)) put(world, at, state);
    }

    private static void lantern(ServerWorld world, BlockPos at, boolean red) {
        if (!world.isAir(at) && !was.containsKey(at)) return;
        put(world, at, (red ? ModBlocks.CHOCHIN_RED : ModBlocks.CHOCHIN_WHITE).getDefaultState().with(ChochinBlock.LIT, lit));
        lanterns.add(at.toImmutable());
    }

    private static void signText(ServerWorld world, BlockPos at, String... lines) {
        if (!(world.getBlockEntity(at) instanceof SignBlockEntity board)) return;
        SignText text = new SignText();
        for (int i = 0; i < lines.length && i < 4; i++) text = text.withMessage(i, Text.literal(lines[i]));
        board.setText(text, true);
        board.setWaxed(true);
        board.markDirty();
    }

    private static Entity spawn(ServerWorld world, EntityType<?> type, Vec3d at, String nbt) {
        Entity e = type.create(world);
        if (e == null) return null;
        try {
            e.readNbt(StringNbtReader.parse(nbt));
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException ex) {
            Kokuhaku.LOG.warn("Festival: bad entity {}", nbt);
            return null;
        }
        e.setPosition(at);
        e.addCommandTag(TAG);
        world.spawnEntity(e);
        return e;
    }

    /** Something for sale, lying on the counter. */
    private static void goods(ServerWorld world, BlockPos counter, String item, float size, float turn) {
        float s = (float) Math.sin(turn / 2), c = (float) Math.cos(turn / 2);
        spawn(world, EntityType.ITEM_DISPLAY, Vec3d.ofBottomCenter(counter.up()).add(0, 0.02, 0),
                "{item:{id:\"" + item + "\",Count:1b},item_display:\"fixed\",transformation:{translation:[0f,0.03f,0f],"
                        + "left_rotation:[0f," + s + "f,0f," + c + "f],right_rotation:[0.7071f,0f,0f,0.7071f],scale:[" + size + "f," + size + "f," + size + "f]}}");
    }

    // ------------------------------------------------------------------ the layout

    /** A square seen from its front, the side that faces the walk: d steps back from the front, w along it. */
    private record Frame(BlockPos corner, Direction front) {
        BlockPos at(int d, int w, int up) {
            return switch (front) {
                case EAST -> corner.add(INSIDE - 1 - d, up, w);
                case WEST -> corner.add(d, up, INSIDE - 1 - w);
                case SOUTH -> corner.add(INSIDE - 1 - w, up, INSIDE - 1 - d);
                default -> corner.add(w, up, d);
            };
        }

        Direction back() {
            return front.getOpposite();
        }

        /** A sign's turn, so its writing faces the front. */
        int rotation() {
            return switch (front) {
                case SOUTH -> 0;
                case WEST -> 4;
                case NORTH -> 8;
                default -> 12;
            };
        }
    }

    /**
     * Puts it all out. counters gets each stall's counter and signs, for Festival to answer clicks on.
     * Returns how many stalls went up.
     */
    static int build(ServerWorld world, Town town, BlockPos middle, Map<BlockPos, Integer> counters) {
        ground = middle.getY();
        mapWalks(town, middle);
        lit = false;
        // Anything left over from an evening that ended badly.
        for (Entity e : world.getEntitiesByType(net.minecraft.util.TypeFilter.instanceOf(Entity.class), e -> e.getCommandTags().contains(TAG))) e.discard();
        int stalls = 0;
        for (int[] spot : STALLS) {
            BlockPos corner = square(spot[0], spot[1]);
            if (!free(world, corner)) {
                Kokuhaku.LOG.info("Festival: no room for a stall at {}", corner.toShortString());
                continue;
            }
            Frame f = new Frame(corner, spot[0] < COL_C ? Direction.EAST : Direction.WEST);
            if (spot[2] < 0) {
                bench(world, f);
            } else {
                stall(world, f, spot[2], counters);
                stalls++;
            }
        }
        strings(world);
        shrine(world);
        path(world);
        tower(world);
        Kokuhaku.LOG.info("Festival grounds: {} stalls, {} lanterns, {} blocks, drum tower at {}", stalls, lanterns.size(), was.size(), yagura);
        return stalls;
    }

    /** A yatai: posts, a striped awning, a counter at the front with something on it, and its name hung under the eaves. */
    private static void stall(ServerWorld world, Frame f, int kind, Map<BlockPos, Integer> counters) {
        Kind k = KINDS.get(kind);
        BlockState post = Blocks.SPRUCE_FENCE.getDefaultState(), counter = Blocks.SPRUCE_PLANKS.getDefaultState();
        boolean dark = kind == HAUNTED;
        for (int up = 0; up < HEADROOM; up++) {
            for (int[] c : new int[][]{{0, 0}, {0, 3}, {3, 0}, {3, 3}}) put(world, f.at(c[0], c[1], up), dark ? Blocks.DARK_OAK_FENCE.getDefaultState() : post);
        }
        // Striped front to back, the way the cloth's sewn.
        for (int d = 0; d < INSIDE; d++) {
            for (int w = 0; w < INSIDE; w++) put(world, f.at(d, w, HEADROOM), (w % 2 == 0 ? k.awning() : k.stripe()).getDefaultState());
        }
        for (int w = 1; w <= 2; w++) {
            BlockPos at = f.at(0, w, 0);
            put(world, at, counter);
            counters.put(at.toImmutable(), kind);
        }
        // The name, hung under the front of the awning where you'd see it from the walk.
        BlockState board = Blocks.SPRUCE_HANGING_SIGN.getDefaultState().with(Properties.ROTATION, f.rotation()).with(Properties.ATTACHED, false);
        BlockPos left = f.at(0, 1, HEADROOM - 1), right = f.at(0, 2, HEADROOM - 1);
        put(world, left, board);
        put(world, right, board);
        signText(world, left, "", k.kana(), "");
        signText(world, right, "", k.name(), k.price());
        counters.put(left.toImmutable(), kind);
        counters.put(right.toImmutable(), kind);
        // A lantern each side, under the awning.
        lantern(world, f.at(1, 0, HEADROOM - 1), !dark);
        lantern(world, f.at(1, 3, HEADROOM - 1), dark || kind % 2 == 0);
        BlockPos c1 = f.at(0, 1, 0), c2 = f.at(0, 2, 0);
        Direction faces = f.front();
        switch (kind) {
            case TAKOYAKI -> {
                put(world, f.at(2, 1, 0), Blocks.SMOKER.getDefaultState().with(AbstractFurnaceBlock.FACING, faces).with(AbstractFurnaceBlock.LIT, true));
                put(world, f.at(2, 2, 0), Blocks.BARREL.getDefaultState().with(BarrelBlock.FACING, Direction.UP));
                goods(world, c1, "minecraft:cookie", 0.3f, 0.4f);
                goods(world, c2, "minecraft:cookie", 0.3f, 1.3f);
            }
            case YAKISOBA -> {
                put(world, f.at(2, 1, 0), Blocks.SMOKER.getDefaultState().with(AbstractFurnaceBlock.FACING, faces).with(AbstractFurnaceBlock.LIT, true));
                put(world, f.at(2, 2, 0), Blocks.SMOKER.getDefaultState().with(AbstractFurnaceBlock.FACING, faces).with(AbstractFurnaceBlock.LIT, true));
                goods(world, c1, "minecraft:bread", 0.34f, 0.2f);
                goods(world, c2, "minecraft:cooked_porkchop", 0.3f, 1.1f);
            }
            case KAKIGORI -> {
                put(world, f.at(2, 1, 0), Blocks.BLUE_ICE.getDefaultState());
                put(world, f.at(2, 2, 0), Blocks.SNOW_BLOCK.getDefaultState());
                goods(world, c1, "minecraft:snowball", 0.32f, 0f);
                goods(world, c2, "minecraft:sweet_berries", 0.3f, 0.7f);
            }
            case CANDY_APPLES -> {
                put(world, f.at(2, 1, 0), Blocks.BARREL.getDefaultState().with(BarrelBlock.FACING, Direction.UP));
                goods(world, c1, "minecraft:apple", 0.32f, 0.3f);
                goods(world, c2, "minecraft:apple", 0.32f, 1.9f);
            }
            case GOLDFISH -> {
                // A shallow pool where the stall-keeper would stand, set into the ground.
                for (int d = 1; d <= 2; d++) {
                    for (int w = 1; w <= 2; w++) put(world, f.at(d, w, -1), Blocks.WATER.getDefaultState());
                }
                for (int i = 0; i < FISH.length; i++) {
                    Vec3d at = Vec3d.ofBottomCenter(f.at(1 + i % 2, 1 + (i / 2) % 2, -1)).add(0, 0.3, 0);
                    spawn(world, EntityType.TROPICAL_FISH, at, "{Variant:" + FISH[i] + ",PersistenceRequired:1b,Silent:1b,FromBucket:1b}");
                }
                goods(world, c1, "minecraft:paper", 0.28f, 0.5f);
            }
            case RING_TOSS, SHOOTING -> {
                // Prizes stepped up the back for you to aim at.
                put(world, f.at(3, 1, 0), Blocks.SPRUCE_PLANKS.getDefaultState());
                put(world, f.at(3, 2, 0), Blocks.SPRUCE_PLANKS.getDefaultState());
                put(world, f.at(2, 1, 0), Blocks.SPRUCE_STAIRS.getDefaultState().with(StairsBlock.FACING, f.back()));
                put(world, f.at(2, 2, 0), Blocks.SPRUCE_STAIRS.getDefaultState().with(StairsBlock.FACING, f.back()));
                Block[] prizes = kind == RING_TOSS ? new Block[]{Blocks.PINK_CANDLE, Blocks.LIME_CANDLE, Blocks.LIGHT_BLUE_CANDLE, Blocks.YELLOW_CANDLE}
                        : new Block[]{Blocks.RED_CANDLE, Blocks.ORANGE_CANDLE, Blocks.PURPLE_CANDLE, Blocks.WHITE_CANDLE};
                put(world, f.at(3, 1, 1), prizes[0].getDefaultState().with(CandleBlock.CANDLES, 3));
                put(world, f.at(3, 2, 1), prizes[1].getDefaultState().with(CandleBlock.CANDLES, 2));
                put(world, f.at(2, 1, 1), Blocks.FLOWER_POT.getDefaultState());
                put(world, f.at(2, 2, 1), prizes[2].getDefaultState().with(CandleBlock.CANDLES, 4));
                goods(world, c1, kind == RING_TOSS ? "minecraft:lead" : "minecraft:crossbow", 0.34f, 0.6f);
                if (kind == SHOOTING) goods(world, c2, "minecraft:crossbow", 0.34f, 2.4f);
            }
            case MASKS -> {
                // A board of masks at the back, all looking at you.
                for (int w = 1; w <= 2; w++) {
                    for (int up = 0; up < HEADROOM; up++) put(world, f.at(3, w, up), Blocks.SPRUCE_PLANKS.getDefaultState());
                }
                Block[] masks = {Blocks.SKELETON_WALL_SKULL, Blocks.CREEPER_WALL_HEAD, Blocks.ZOMBIE_WALL_HEAD, Blocks.PIGLIN_WALL_HEAD};
                for (int i = 0; i < masks.length; i++) put(world, f.at(2, 1 + i % 2, 1 + i / 2), masks[i].getDefaultState().with(WallSkullBlock.FACING, faces));
                goods(world, c1, "minecraft:carved_pumpkin", 0.3f, 0.3f);
            }
            case FORTUNES, CHARMS -> {
                put(world, f.at(2, 1, 0), Blocks.BARREL.getDefaultState().with(BarrelBlock.FACING, faces));
                put(world, f.at(2, 2, 0), Blocks.BARREL.getDefaultState().with(BarrelBlock.FACING, Direction.UP));
                goods(world, c1, "minecraft:paper", 0.3f, 0.2f);
                goods(world, c2, kind == CHARMS ? "minecraft:red_dye" : "minecraft:paper", 0.26f, 1.4f);
            }
            case HAUNTED -> {
                // Desks and black curtains: walls all round but the front, and something in the dark.
                for (int d = 1; d < INSIDE; d++) {
                    for (int up = 0; up < HEADROOM; up++) {
                        put(world, f.at(d, 0, up), Blocks.BLACK_WOOL.getDefaultState());
                        put(world, f.at(d, 3, up), Blocks.BLACK_WOOL.getDefaultState());
                    }
                }
                for (int w = 1; w <= 2; w++) for (int up = 0; up < HEADROOM; up++) put(world, f.at(3, w, up), Blocks.BLACK_WOOL.getDefaultState());
                put(world, f.at(2, 1, 0), Blocks.JACK_O_LANTERN.getDefaultState().with(Properties.HORIZONTAL_FACING, faces));
                put(world, f.at(1, 1, 2), Blocks.COBWEB.getDefaultState());
                put(world, f.at(2, 2, 2), Blocks.COBWEB.getDefaultState());
            }
            default -> {
                // The photo booth: white curtains, and a light.
                for (int d = 1; d < INSIDE; d++) {
                    for (int up = 0; up < HEADROOM; up++) {
                        put(world, f.at(d, 0, up), Blocks.WHITE_WOOL.getDefaultState());
                        put(world, f.at(d, 3, up), Blocks.WHITE_WOOL.getDefaultState());
                    }
                }
                for (int w = 1; w <= 2; w++) for (int up = 0; up < HEADROOM; up++) put(world, f.at(3, w, up), Blocks.PINK_WOOL.getDefaultState());
                put(world, f.at(2, 1, 0), Blocks.SPRUCE_STAIRS.getDefaultState().with(StairsBlock.FACING, f.back()));
                put(world, f.at(2, 2, 0), Blocks.SPRUCE_STAIRS.getDefaultState().with(StairsBlock.FACING, f.back()));
            }
        }
    }

    /** Somewhere to sit and eat: a bench under a big red parasol. */
    private static void bench(ServerWorld world, Frame f) {
        for (int w = 0; w <= 2; w++) put(world, f.at(1, w, 0), Blocks.SPRUCE_STAIRS.getDefaultState().with(StairsBlock.FACING, f.back()));
        put(world, f.at(0, 0, 0), Blocks.RED_CARPET.getDefaultState());
        put(world, f.at(0, 1, 0), Blocks.RED_CARPET.getDefaultState());
        put(world, f.at(0, 2, 0), Blocks.RED_CARPET.getDefaultState());
        for (int up = 0; up <= HEADROOM; up++) put(world, f.at(2, 1, up), Blocks.BAMBOO_FENCE.getDefaultState());
        for (int d = 1; d <= 3; d++) {
            for (int w = 0; w <= 2; w++) {
                boolean rim = d != 2 || w != 1;
                put(world, f.at(d, w, HEADROOM + (rim ? 0 : 1)), rim ? Blocks.RED_WOOL.getDefaultState() : Blocks.RED_CARPET.getDefaultState());
            }
        }
        put(world, f.at(2, 1, HEADROOM), Blocks.RED_WOOL.getDefaultState());
    }

    /** Lantern strings across the walk between the stalls, every five blocks, from one stall's front post to the other's. */
    private static void strings(ServerWorld world) {
        for (int row = FIRST_STALL_ROW; row <= LAST_STALL_ROW; row++) {
            BlockPos west = square(COL_B, row).add(INSIDE - 1, 0, 0), east = square(COL_D, row);
            for (BlockPos pole : List.of(west, east)) {
                for (int up = 0; up < STRING; up++) {
                    BlockPos at = pole.up(up);
                    // Up through the stall's own corner post and awning, if there's a stall here.
                    if (world.isAir(at)) put(world, at, Blocks.SPRUCE_FENCE.getDefaultState());
                }
            }
            for (int x = west.getX(); x <= east.getX(); x++) {
                hang(world, new BlockPos(x, ground + STRING, west.getZ()), Blocks.CHAIN.getDefaultState().with(Properties.AXIS, Direction.Axis.X));
                if (x > west.getX() && x < east.getX()) lantern(world, new BlockPos(x, ground + STRING - 1, west.getZ()), (x + row) % 2 == 0);
            }
        }
    }

    /** A little shrine at the top of the path, with a bell to ring and a box for coins. */
    private static void shrine(ServerWorld world) {
        BlockPos c = square(COL_C, SHRINE_ROW);
        if (!free(world, c)) {
            Kokuhaku.LOG.info("Festival: no room for the shrine at {}", c.toShortString());
            return;
        }
        Frame f = new Frame(c, Direction.SOUTH);
        // A plinth of fitted fieldstones with a dressed-stone step up to it. Never the map's own stone or andesite: its
        // texture pack turns those into the dark cladding panels its buildings are faced with.
        BlockState stone = Blocks.CRACKED_STONE_BRICKS.getDefaultState(), wood = Blocks.DARK_OAK_PLANKS.getDefaultState(), red = Blocks.RED_CONCRETE.getDefaultState();
        for (int d = 1; d < INSIDE; d++) for (int w = 0; w < INSIDE; w++) put(world, f.at(d, w, 0), d == 1 ? Blocks.STONE_BRICKS.getDefaultState() : stone);
        for (int w = 0; w < INSIDE; w++) put(world, f.at(0, w, 0), Blocks.STONE_BRICK_STAIRS.getDefaultState().with(StairsBlock.FACING, f.back()));
        // The hall: red posts at the front, dark wood behind, a roof over all of it.
        for (int up = 1; up <= 2; up++) {
            put(world, f.at(1, 0, up), red);
            put(world, f.at(1, 3, up), red);
            for (int w = 0; w < INSIDE; w++) put(world, f.at(3, w, up), wood);
            put(world, f.at(2, 0, up), wood);
            put(world, f.at(2, 3, up), wood);
        }
        put(world, f.at(2, 1, 1), Blocks.BARREL.getDefaultState().with(BarrelBlock.FACING, Direction.UP));
        put(world, f.at(2, 2, 1), Blocks.LANTERN.getDefaultState());
        put(world, f.at(1, 1, 2), Blocks.BELL.getDefaultState().with(BellBlock.ATTACHMENT, Attachment.CEILING).with(BellBlock.FACING, f.front().rotateYClockwise()));
        for (int d = 0; d < INSIDE; d++) {
            for (int w = 0; w < INSIDE; w++) {
                boolean ridge = d == 1 || d == 2;
                put(world, f.at(d, w, 3), ridge ? wood : Blocks.DARK_OAK_STAIRS.getDefaultState().with(StairsBlock.FACING, d == 0 ? f.back() : f.front()));
            }
        }
        for (int w = 0; w < INSIDE; w++) put(world, f.at(1, w, 4), Blocks.DARK_OAK_SLAB.getDefaultState().with(SlabBlock.TYPE, SlabType.BOTTOM));
        for (int w = 0; w < INSIDE; w++) put(world, f.at(2, w, 4), Blocks.DARK_OAK_SLAB.getDefaultState().with(SlabBlock.TYPE, SlabType.BOTTOM));
        // Rope and paper across the front.
        lantern(world, f.at(0, 0, 2), false);
        lantern(world, f.at(0, 3, 2), false);
    }

    /** The approach: flagstones down the middle column, stone lanterns along it, and three gates. */
    private static void path(ServerWorld world) {
        for (int row = FIRST_STALL_ROW; row <= GATE_ROW; row++) {
            BlockPos c = square(COL_C, row);
            if (!free(world, c)) continue;
            for (int dz = 0; dz < INSIDE; dz++) {
                for (int dx = 1; dx <= 2; dx++) put(world, c.add(dx, -1, dz), (dz + dx + row) % 3 == 0 ? Blocks.CRACKED_STONE_BRICKS.getDefaultState() : Blocks.STONE_BRICKS.getDefaultState());
            }
            if (row == FIRST_STALL_ROW || row == 5 || row == GATE_ROW) {
                torii(world, c.add(0, 0, 1));
            } else {
                stoneLantern(world, c.add(0, 0, 1));
                stoneLantern(world, c.add(INSIDE - 1, 0, 2));
            }
        }
    }

    private static void stoneLantern(ServerWorld world, BlockPos at) {
        put(world, at, Blocks.STONE_BRICK_WALL.getDefaultState());
        put(world, at.up(), Blocks.LANTERN.getDefaultState());
        put(world, at.up(2), Blocks.STONE_BRICK_SLAB.getDefaultState());
    }

    /** A red gate across the path, its posts either side of it and its lintel over the walks beside. */
    private static void torii(ServerWorld world, BlockPos westPost) {
        BlockState red = Blocks.RED_CONCRETE.getDefaultState();
        for (int up = 0; up < 5; up++) {
            put(world, westPost.up(up), red);
            put(world, westPost.add(INSIDE - 1, up, 0), red);
        }
        for (int dx = 1; dx < INSIDE - 1; dx++) put(world, westPost.add(dx, 3, 0), red);
        for (int dx = -1; dx <= INSIDE; dx++) hang(world, westPost.add(dx, 5, 0), Blocks.BLACKSTONE.getDefaultState());
        hang(world, westPost.add(-1, 6, 0), Blocks.BLACKSTONE_SLAB.getDefaultState());
        hang(world, westPost.add(INSIDE, 6, 0), Blocks.BLACKSTONE_SLAB.getDefaultState());
        lantern(world, westPost.add(1, 4, 0), true);
        lantern(world, westPost.add(2, 4, 0), true);
    }

    /**
     * The yagura: legs wrapped in red and white, a deck with a drum on it, a roof with lanterns all round its
     * eaves, and strings of them out to poles on every side.
     */
    private static void tower(ServerWorld world) {
        BlockPos c = square(COL_C, YAGURA_ROW);
        if (!free(world, c)) {
            Kokuhaku.LOG.info("Festival: no room for the drum tower at {}", c.toShortString());
            return;
        }
        BlockState leg = Blocks.SPRUCE_LOG.getDefaultState(), deck = Blocks.SPRUCE_PLANKS.getDefaultState(), rail = Blocks.SPRUCE_FENCE.getDefaultState();
        int top = INSIDE;
        for (int dx = 0; dx < INSIDE; dx++) {
            for (int dz = 0; dz < INSIDE; dz++) {
                boolean cornerLeg = (dx == 0 || dx == 3) && (dz == 0 || dz == 3), edge = dx == 0 || dx == 3 || dz == 0 || dz == 3;
                for (int up = 0; up < top; up++) {
                    BlockState s = cornerLeg ? leg : edge ? ((dx + dz) % 2 == 0 ? Blocks.RED_WOOL : Blocks.WHITE_WOOL).getDefaultState() : deck;
                    put(world, c.add(dx, up, dz), s);
                }
                put(world, c.add(dx, top, dz), deck);
                if (edge) put(world, c.add(dx, top + 1, dz), rail);
                if (cornerLeg) put(world, c.add(dx, top + 2, dz), rail);
            }
        }
        // The drum, on its side, and room beside it for whoever's beating it.
        put(world, c.add(1, top + 1, 1), Blocks.BARREL.getDefaultState().with(BarrelBlock.FACING, Direction.EAST));
        drum = Vec3d.ofBottomCenter(c.add(2, top + 1, 2));
        int roof = top + 3;
        for (int dx = -1; dx <= INSIDE; dx++) {
            for (int dz = -1; dz <= INSIDE; dz++) {
                boolean rim = dx == -1 || dx == INSIDE || dz == -1 || dz == INSIDE;
                hang(world, c.add(dx, roof, dz), rim ? Blocks.SPRUCE_SLAB.getDefaultState() : Blocks.SPRUCE_PLANKS.getDefaultState());
                if (rim && (dx + dz) % 2 == 0) lantern(world, c.add(dx, roof - 1, dz), (dx + dz) % 4 == 0);
            }
        }
        for (int dx = 0; dx < INSIDE; dx++) for (int dz = 0; dz < INSIDE; dz++) if (dx > 0 && dx < 3 && dz > 0 && dz < 3) hang(world, c.add(dx, roof + 1, dz), Blocks.SPRUCE_SLAB.getDefaultState());
        yagura = new Vec3d(c.getX() + INSIDE / 2.0, ground, c.getZ() + INSIDE / 2.0);
        // Out from the eaves to a pole on each side, a lantern under every link.
        int mid = 1;
        for (Direction way : Direction.Type.HORIZONTAL) {
            BlockPos from = switch (way) {
                case NORTH -> c.add(mid, 0, -2);
                case SOUTH -> c.add(mid, 0, INSIDE + 1);
                case WEST -> c.add(-2, 0, mid);
                default -> c.add(INSIDE + 1, 0, mid);
            };
            BlockPos pole = from.offset(way, STRING_REACH);
            if (onAWalk(pole.getX(), pole.getZ()) || !world.isAir(pole)) continue;
            for (int up = 0; up < YAGURA_STRING; up++) put(world, pole.up(up), Blocks.SPRUCE_FENCE.getDefaultState());
            for (int i = 0; i < STRING_REACH; i++) {
                BlockPos link = from.offset(way, i).up(YAGURA_STRING);
                hang(world, link, Blocks.CHAIN.getDefaultState().with(Properties.AXIS, way.getAxis()));
                lantern(world, link.down(), i % 2 == 0);
            }
        }
    }

    // ------------------------------------------------------------------ lights, and packing up

    /** Dusk: every lantern on the field comes on together. */
    static void light(ServerWorld world, boolean on) {
        if (lit == on) return;
        lit = on;
        for (BlockPos at : lanterns) {
            BlockState s = world.getBlockState(at);
            if (s.getBlock() instanceof ChochinBlock) world.setBlockState(at, s.with(ChochinBlock.LIT, on), FLAGS);
        }
    }

    static boolean lit() {
        return lit;
    }

    /** Everything back as it was, and everyone who only came for the day sent home. */
    static void takeDown(ServerWorld world) {
        List<BlockPos> order = new ArrayList<>(was.keySet());
        // Hanging things first, so nothing's left hanging from nothing for a tick.
        for (int i = order.size() - 1; i >= 0; i--) world.setBlockState(order.get(i), was.get(order.get(i)), FLAGS);
        for (Entity e : world.getEntitiesByType(net.minecraft.util.TypeFilter.instanceOf(Entity.class), e -> e.getCommandTags().contains(TAG))) e.discard();
        clear();
    }
}
