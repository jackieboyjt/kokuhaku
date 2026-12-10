package com.kokuhaku.world;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.entity.StudentEntity;
import net.minecraft.block.BedBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.CandleBlock;
import net.minecraft.block.DoorBlock;
import net.minecraft.block.SlabBlock;
import net.minecraft.block.StairsBlock;
import net.minecraft.block.enums.BedPart;
import net.minecraft.block.enums.DoubleBlockHalf;
import net.minecraft.block.enums.SlabType;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;

/**
 * The bedroom behind the main menu. Built from code into the world every time
 * the game loads, high above the town so nothing outside leaks in.
 *
 * Interior: x -4..4, y 100..103, z -6..4. The player is invisible and placed
 * so the third-person camera (4 blocks behind them) sits about 3 blocks in
 * front of her, framing her on the left and the candle-lit desk on the right.
 */
public final class MenuRoom {
    private static final int FLOOR = 99, CEILING = 104;
    private static final int MIN_X = -5, MAX_X = 5, MIN_Z = -7, MAX_Z = 5;

    // Camera ends up at about (2.0, 101.6, 0.4) looking at (2.8, -2.5): between her and the candle.
    public static final double PLAYER_X = 3.06, PLAYER_Y = 100, PLAYER_Z = -3.46;
    public static final float PLAYER_YAW = 195.4f;
    public static final double GIRL_X = 2.0, GIRL_Y = 100, GIRL_Z = -2.5;
    /** The chair you wake up in, and the hall you get there by. */
    public static final double SEAT_X = 2.5, SEAT_Z = 0.5;
    public static final net.minecraft.util.math.BlockPos CHAIR_POS = new net.minecraft.util.math.BlockPos(2, 100, 0);
    private static final int HALL_FAR = -46, HALL_LIT_FROM = -11, LANTERN_EVERY = 7, HALL_TOP = 103;
    public static final net.minecraft.util.math.Vec3d HALL_START = new net.minecraft.util.math.Vec3d(-28.5, 100.06, 2.0), HALL_END = new net.minecraft.util.math.Vec3d(-12.5, 100.06, 2.0);

    private MenuRoom() {
    }

    /** Anywhere above this is up at her room's height. On its own that's no test: there are mountains taller than it. */
    public static final int ABOVE = 90;
    /** How far round the room and its hall still counts as being in them. */
    private static final int AROUND = 8;

    /**
     * Whether somewhere is in her room, or the hall to it: up at its height and over its floor. Height alone used to be
     * the test, which put anyone up a mountain in her room too: no clock, no bag, no hunger, and her in the wrong pose.
     */
    public static boolean holds(double x, double y, double z) {
        return y > ABOVE && x >= HALL_FAR - AROUND && x <= MAX_X + 1 + AROUND && z >= MIN_Z - AROUND && z <= MAX_Z + 1 + AROUND;
    }

    public static boolean holds(net.minecraft.entity.Entity e) {
        return holds(e.getX(), e.getY(), e.getZ());
    }

    /** The ground round the room that has to stay as it is: the room, its hall, and room to spare. In blocks. */
    public static final int CLEAR_WEST = HALL_FAR - 64, CLEAR_EAST = MAX_X + 64, CLEAR_NORTH = MIN_Z - 64, CLEAR_SOUTH = MAX_Z + 64;

    /** How many times she heaves on the way down the hall. */
    public static final int HEAVES = 14;
    /**
     * Where in each heave you move: before YANK_FROM she's setting her feet and getting her grip, and after YANK_TO
     * you've stopped, she's getting her breath, and nothing moves at all.
     */
    public static final double YANK_FROM = 0.1, YANK_TO = 0.52;

    /** How far along you've got by this point of the drag: nothing at all between heaves, then a lurch that dies away. */
    public static double pulled(double p) {
        if (p >= 1) return 1.0;
        double at = Math.max(0, p) * HEAVES;
        int heave = (int) at;
        return (heave + yank(at - heave)) / HEAVES;
    }

    /** 0..1 through one heave's slide: it goes at once, as she throws her weight back, and dies away on the carpet. */
    public static double yank(double phase) {
        double t = MathHelper.clamp((phase - YANK_FROM) / (YANK_TO - YANK_FROM), 0, 1);
        double s = Math.pow(t, 0.62);
        return s * s * (3 - 2 * s);
    }

    public static BlockState chair() {
        return Blocks.DARK_OAK_STAIRS.getDefaultState().with(StairsBlock.FACING, Direction.SOUTH);
    }

    public static void build(ServerWorld world) {
        BlockState wall = Blocks.WHITE_TERRACOTTA.getDefaultState();
        BlockState beam = Blocks.DARK_OAK_LOG.getDefaultState();
        BlockState floor = Blocks.DARK_OAK_PLANKS.getDefaultState();
        BlockState ceiling = Blocks.SPRUCE_PLANKS.getDefaultState();

        // Shell.
        for (int x = MIN_X; x <= MAX_X; x++) {
            for (int z = MIN_Z; z <= MAX_Z; z++) {
                for (int y = FLOOR; y <= CEILING; y++) {
                    boolean edge = x == MIN_X || x == MAX_X || z == MIN_Z || z == MAX_Z;
                    BlockState state;
                    if (y == FLOOR) state = floor;
                    else if (y == CEILING) state = ceiling;
                    else if (edge) state = isBeam(x, z) || y == CEILING - 1 ? beam : wall;
                    else state = Blocks.AIR.getDefaultState();
                    set(world, x, y, z, state);
                }
            }
        }

        // Window on the back wall, behind her and to the left: the moon is the only cold light.
        for (int x = -3; x <= -1; x++) {
            for (int y = 101; y <= 102; y++) {
                set(world, x, y, MIN_Z, Blocks.GLASS.getDefaultState());
            }
        }

        // Bed in the back-left corner, head against the back wall.
        BlockState bed = Blocks.RED_BED.getDefaultState().with(BedBlock.FACING, Direction.NORTH);
        set(world, -4, 100, -6, bed.with(BedBlock.PART, BedPart.HEAD));
        set(world, -4, 100, -5, bed.with(BedBlock.PART, BedPart.FOOT));
        set(world, -3, 100, -6, bed.with(BedBlock.PART, BedPart.HEAD));
        set(world, -3, 100, -5, bed.with(BedBlock.PART, BedPart.FOOT));

        // Desk on the right wall with two candles: the only warm light.
        BlockState desk = Blocks.SPRUCE_SLAB.getDefaultState().with(SlabBlock.TYPE, SlabType.TOP);
        set(world, 4, 100, -3, desk);
        set(world, 4, 100, -2, desk);
        set(world, 4, 101, -3, Blocks.CANDLE.getDefaultState().with(CandleBlock.CANDLES, 2).with(CandleBlock.LIT, true));
        set(world, 3, 100, -2, Blocks.SPRUCE_STAIRS.getDefaultState().with(StairsBlock.FACING, Direction.EAST));
        set(world, 4, 100, 0, Blocks.BOOKSHELF.getDefaultState());
        set(world, 4, 101, 0, Blocks.BOOKSHELF.getDefaultState());
        set(world, 4, 100, 1, Blocks.BOOKSHELF.getDefaultState());

        // Over the posters on the left wall, a string of fairy lights (drawn by the client): what light they give.
        for (int z : new int[] {0, -2, -4}) set(world, -3, 102, z, Blocks.LIGHT.getDefaultState().with(net.minecraft.block.LightBlock.LEVEL_15, 10));

        // Rug where she stands.
        for (int x = 0; x <= 2; x++) {
            for (int z = -4; z <= -1; z++) {
                set(world, x, 100, z, (x == 1 && z > -4 && z < -1 ? Blocks.RED_CARPET : Blocks.BLACK_CARPET).getDefaultState());
            }
        }

        // Door on the left wall, left open onto a pitch-black hallway.
        for (int x = HALL_FAR; x <= MIN_X; x++) {
            for (int z = 0; z <= 3; z++) {
                for (int y = FLOOR; y <= HALL_TOP; y++) {
                    if (x == MIN_X) continue; // room wall handled below
                    boolean near = x > HALL_LIT_FROM;
                    boolean side = z == 0 || z == 3, end = x == HALL_FAR;
                    BlockState state = Blocks.AIR.getDefaultState();
                    if (y == FLOOR) state = near ? Blocks.BLACK_CONCRETE.getDefaultState() : floor;
                    else if (y == HALL_TOP) state = near ? Blocks.BLACK_CONCRETE.getDefaultState() : ceiling;
                    else if (side || end) state = near ? Blocks.BLACK_CONCRETE.getDefaultState() : x % LANTERN_EVERY == 0 || y == HALL_TOP - 1 ? beam : wall;
                    set(world, x, y, z, state);
                }
                if (x < HALL_LIT_FROM && z > 0 && z < 3) set(world, x, 100, z, Blocks.RED_CARPET.getDefaultState());
            }
            if (x < HALL_LIT_FROM && x % LANTERN_EVERY == 0) set(world, x, HALL_TOP - 1, 1, Blocks.LANTERN.getDefaultState().with(net.minecraft.state.property.Properties.HANGING, true));
        }
        // The chair, right where you'll be.
        set(world, CHAIR_POS.getX(), CHAIR_POS.getY(), CHAIR_POS.getZ(), chair());
        BlockState door = Blocks.SPRUCE_DOOR.getDefaultState().with(DoorBlock.FACING, Direction.EAST).with(DoorBlock.OPEN, true);
        set(world, MIN_X, 100, 2, door.with(DoorBlock.HALF, DoubleBlockHalf.LOWER));
        set(world, MIN_X, 101, 2, door.with(DoorBlock.HALF, DoubleBlockHalf.UPPER));

        dress(world, visits(), null);

        world.setTimeOfDay(18000); // midnight
        world.setSpawnPos(BlockPos.ofFloored(PLAYER_X, PLAYER_Y, PLAYER_Z), PLAYER_YAW);

        StudentEntity girl = Kokuhaku.STUDENT.create(world);
        if (girl != null) {
            girl.refreshPositionAndAngles(GIRL_X, GIRL_Y, GIRL_Z, 0f, 0f);
            girl.setHeadYaw(0f);
            girl.setBodyYaw(0f);
            girl.setAiDisabled(true);
            girl.setInvulnerable(true);
            girl.setSilent(true);
            world.spawnEntity(girl);
        }
    }

    /** The host's choosing off the wall, passed on to everyone else in the room so they see it too. */
    public static void wallShown(net.minecraft.server.MinecraftServer server, ServerPlayerEntity player, net.minecraft.server.network.ServerPlayNetworkHandler handler,
                                 net.minecraft.network.PacketByteBuf buf, net.fabricmc.fabric.api.networking.v1.PacketSender sender) {
        boolean look = buf.readBoolean();
        int hovered = buf.readByte();
        boolean flipped = buf.readBoolean(), tearing = buf.readBoolean();
        server.execute(() -> {
            if (!holds(player)) return;
            for (ServerPlayerEntity other : server.getPlayerManager().getPlayerList()) {
                if (other == player || !holds(other)) continue;
                net.minecraft.network.PacketByteBuf out = net.fabricmc.fabric.api.networking.v1.PacketByteBufs.create();
                out.writeBoolean(look);
                out.writeByte(hovered);
                out.writeBoolean(flipped);
                out.writeBoolean(tearing);
                net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.send(other, com.kokuhaku.net.Net.MENU_WALL, out);
            }
        });
    }

    public static void placePlayer(ServerPlayerEntity player) {
        dress(player.getServerWorld(), visits, player.getGameProfile().getName());
        player.networkHandler.requestTeleport(PLAYER_X, PLAYER_Y, PLAYER_Z, PLAYER_YAW, 0f);
        player.setInvulnerable(true);
        hide(player);
    }

    /** Only the camera is "you" here: the body isn't drawn. */
    public static void hide(ServerPlayerEntity player) {
        player.addStatusEffect(new StatusEffectInstance(StatusEffects.INVISIBILITY, StatusEffectInstance.INFINITE, 0, false, false));
    }

    /** Everything at once: the room as it is at the end, whoever you are. */
    public static final int ALL = 99;
    private static int visits = 1;
    private static final int BACK = 3, RIGHT = 4, LEFT = 5;

    /**
     * Where the photographs go, in the order she puts them up: over the back wall first, where she can see them
     * from the bed, then over the desk, then by the door. Each one: x, y, z, the way it faces, and which kind.
     */
    private static final int[][] PHOTOS = {
            {1, 101, -6, BACK, 0}, {2, 102, -6, BACK, 1}, {0, 102, -6, BACK, 2}, {3, 101, -6, BACK, 1}, {1, 102, -6, BACK, 3},
            {4, 102, -4, RIGHT, 0}, {2, 101, -6, BACK, 2}, {4, 101, -5, RIGHT, 1}, {0, 101, -6, BACK, 1}, {4, 102, -2, RIGHT, 2},
            {3, 102, -6, BACK, 3}, {4, 102, -5, RIGHT, 1}, {-4, 102, -4, LEFT, 0}, {4, 101, -1, RIGHT, 3}, {-4, 101, -3, LEFT, 1},
            {-4, 102, -2, LEFT, 3}, {4, 102, -3, RIGHT, 1}, {-4, 101, -1, LEFT, 2}, {-2, 103, -6, BACK, 1}, {-4, 102, -3, LEFT, 1},
            {4, 101, -4, RIGHT, 2}, {-4, 102, -1, LEFT, 0}, {4, 102, -1, RIGHT, 3}, {-4, 101, -4, LEFT, 3}};
    /** Where your name goes up, once it does: by the desk, over the window and by the door. */
    private static final int[][] NAMES = {{4, 101, -2, RIGHT}, {-1, 103, -6, BACK}, {-4, 101, 1, LEFT}, {-3, 103, -6, BACK}};

    /**
     * How many times this room's been built on this computer, counting this one. It's never quite the same
     * room twice: each time there's more on the walls. Kept outside any save, so it carries on from run to run.
     */
    private static int visits() {
        java.nio.file.Path file = net.fabricmc.loader.api.FabricLoader.getInstance().getGameDir().resolve("kokuhaku_room.properties");
        java.util.Properties p = new java.util.Properties();
        try {
            if (java.nio.file.Files.exists(file)) {
                try (var in = java.nio.file.Files.newBufferedReader(file)) {
                    p.load(in);
                }
            }
            visits = Integer.parseInt(p.getProperty("visits", "0")) + 1;
            p.setProperty("visits", Integer.toString(visits));
            try (var out = java.nio.file.Files.newBufferedWriter(file)) {
                p.store(out, null);
            }
        } catch (java.io.IOException | NumberFormatException e) {
            visits = 1;
        }
        String forced = System.getenv("KOKUHAKU_ROOM_VISITS");
        if (forced != null) visits = Integer.parseInt(forced.trim());
        return visits;
    }

    /**
     * Her walls, after this many visits: a photograph the first time, more every time after, and from the
     * fourth, your name. With no name yet, the signs wait for you to come in. At the end it's everything.
     */
    public static void dress(ServerWorld world, int visits, String name) {
        int shown = visits >= ALL ? PHOTOS.length : Math.min(PHOTOS.length, 1 + 3 * (visits - 1));
        for (int i = 0; i < shown; i++) {
            int[] at = PHOTOS[i];
            BlockPos pos = new BlockPos(at[0], at[1], at[2]);
            if (!world.isAir(pos) && !world.getBlockState(pos).isOf(com.kokuhaku.block.ModBlocks.PHOTOS)) continue;
            set(world, at[0], at[1], at[2], com.kokuhaku.block.ModBlocks.PHOTOS.getDefaultState()
                    .with(com.kokuhaku.block.PhotosBlock.FACING, Direction.byId(at[3])).with(com.kokuhaku.block.PhotosBlock.KIND, at[4]));
        }
        // A candle more for each time you've been here, along the foot of the back wall, as many as there's room for.
        int[][] candles = {{3, 100, -6}, {2, 100, -6}, {-2, 100, -6}};
        for (int i = 0; i < Math.min(candles.length, visits - 2); i++) {
            int[] c = candles[i];
            BlockPos pos = new BlockPos(c[0], c[1], c[2]);
            if (world.isAir(pos) && !world.isAir(pos.down())) set(world, c[0], c[1], c[2], Blocks.RED_CANDLE.getDefaultState().with(CandleBlock.CANDLES, 1 + i % 3).with(CandleBlock.LIT, true));
        }
        if (name == null || name.isBlank() || visits < 4) return;
        int signs = visits >= ALL ? NAMES.length : Math.min(NAMES.length, visits - 3);
        net.minecraft.text.Text line = net.minecraft.text.Text.literal(name);
        for (int i = 0; i < signs; i++) {
            int[] at = NAMES[i];
            BlockPos pos = new BlockPos(at[0], at[1], at[2]);
            BlockState state = world.getBlockState(pos);
            if (!state.isAir() && !state.isOf(com.kokuhaku.block.ModBlocks.PHOTOS) && !(state.getBlock() instanceof net.minecraft.block.WallSignBlock)) continue;
            BlockState sign = Blocks.DARK_OAK_WALL_SIGN.getDefaultState().with(net.minecraft.block.WallSignBlock.FACING, Direction.byId(at[3]));
            world.setBlockState(pos, sign, 3);
            if (world.getBlockEntity(pos) instanceof net.minecraft.block.entity.SignBlockEntity entity) {
                net.minecraft.block.entity.SignText text = new net.minecraft.block.entity.SignText()
                        .withColor(net.minecraft.util.DyeColor.RED).withGlowing(true);
                for (int l = 0; l < 4; l++) text = text.withMessage(l, line);
                entity.setText(text, true);
                entity.setText(text, false);
                entity.setWaxed(true);
                entity.markDirty();
                world.updateListeners(pos, sign, sign, 3);
            }
        }
    }

    private static boolean isBeam(int x, int z) {
        boolean corner = (x == MIN_X || x == MAX_X) && (z == MIN_Z || z == MAX_Z);
        boolean sidePost = (x == MIN_X || x == MAX_X) && (z == -4 || z == -1 || z == 3);
        boolean backPost = (z == MIN_Z || z == MAX_Z) && (x == -4 || x == 0 || x == 3);
        return corner || sidePost || backPost;
    }

    private static void set(ServerWorld world, int x, int y, int z, BlockState state) {
        world.setBlockState(new BlockPos(x, y, z), state, 2);
    }
}
