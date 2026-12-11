package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.net.Net;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.HangingSignBlockEntity;
import net.minecraft.block.entity.SignBlockEntity;
import net.minecraft.block.entity.SignText;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.Properties;
import net.minecraft.text.Text;
import net.minecraft.util.DyeColor;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * Every stop on the Chinetsu Line, and getting from one to another. Each has a small platform of its own: a canopy
 * with lanterns under it, benches, a name board in kana and romaji with the stops either side, lamps at the ends,
 * and a ticket machine by the steps.
 * <p>
 * A ticket is a ride the way you'd remember it, not the way Create's one train would give it: the view eases to
 * black as the doors close, there's the train under you in the dark, and it comes back up on the other platform.
 * That works every time, at any hour the trains run, wherever the real train has got to.
 */
public final class Stations {
    /** Track level and the platform's surface, the same as the line's own. */
    private static final int TRACK_Y = 22, TOP = 24, LENGTH = 20, WIDTH = 6;
    /** Trains every so many minutes, from the first to the last. */
    static final int EVERY = 20, FIRST = 6 * 60, LAST = 22 * 60 + 40;
    /** Fares and times: so much to get on, so much more the further you go; a few minutes at each end, then the distance. */
    private static final int BASE_FARE = 150, FARE_PER = 60, FARE_STEP = 10, STOP_MINUTES = 3;
    private static final double BLOCKS_A_MINUTE = 45;
    /** The ride on screen: the fade down, the dark (longer for further), and the fade up. Moved and clocked while it's dark. */
    private static final int FADE_OUT = 36, FADE_IN = 44, HOLD_MIN = 70, MOVE_AT = 42, SETTLE = 20;
    private static final double HOLD_PER_BLOCK = 0.12;
    /** How near the machine you have to still be to get on. */
    private static final double BOARDING_REACH = 12;
    /** Now and then she rides too. */
    private static final int HER_ODDS = 6, HER_FROM_DAY = 2;

    /** The line's course, end to end, for how far apart two stops are. */
    private static final int[][] COURSE = {{-715, -198}, {-715, 120}, {-701, 134}, {-454, 134}, {-440, 120}, {-440, -245}};

    /** A platform: where its track-side corner is, which way it runs, and which way is away from the track. */
    record Frame(int x, int z, Direction along, Direction away) {
        BlockPos at(int a, int c, int y) {
            return new BlockPos(x, y, z).offset(along, a).offset(away, c);
        }
    }

    /** A stop. own: the platform's built here; otherwise it's the map's or the line's, and only gets furnished. */
    record Stop(String name, String kana, String romaji, Frame frame, boolean own) {
        double along() {
            BlockPos middle = frame.at(LENGTH / 2, 0, TOP);
            return Stations.along(middle.getX(), middle.getZ());
        }

        /** Stepping off the train: by the edge, halfway along, facing the board. */
        Vec3d arrival() {
            BlockPos at = frame.at(11, 1, TOP + 1);
            return new Vec3d(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        }

        float facing() {
            return frame.away.asRotation();
        }
    }

    /** In order along the line, north end to the snow. */
    static final List<Stop> STOPS = new ArrayList<>(List.of(
            new Stop(Railway.TERMINUS_NAME, "ちねつきた", "Chinetsu-Kita", new Frame(-711, -123, Direction.SOUTH, Direction.EAST), false),
            new Stop(Railway.STATION_NAME, "ちねつ", "Chinetsu", new Frame(-719, -70, Direction.SOUTH, Direction.WEST), false),
            new Stop("Tanohara", "たのはら", "Tanohara", new Frame(-719, 7, Direction.NORTH, Direction.WEST), true),
            new Stop("Hamabe Beach", "はまべ", "Hamabe", new Frame(-600, 138, Direction.EAST, Direction.SOUTH), true),
            new Stop("Hamaura", "はまうら", "Hamaura", new Frame(-436, 100, Direction.SOUTH, Direction.EAST), true),
            new Stop(Railway.FESTIVAL_NAME, "まつりひろば", "Matsuri-Hiroba", new Frame(-444, -64, Direction.SOUTH, Direction.WEST), false),
            new Stop("Koun-ji Temple", "こううんじ", "Koun-ji", new Frame(-436, -119, Direction.SOUTH, Direction.EAST), true),
            new Stop("Mt. Chinetsu Skiing", "ちねつやま", "Chinetsu-Yama", new Frame(-444, -226, Direction.SOUTH, Direction.WEST), false)));

    /** The ticket machine's blocks, and whose they are. */
    private static final Map<BlockPos, Integer> machines = new HashMap<>();
    /** Where each person last asked for a ticket. */
    private static final Map<UUID, Integer> asking = new HashMap<>();
    private static final Random RANDOM = new Random();

    private Stations() {
    }

    // ------------------------------------------------------------------ the line

    /** How far along the line a spot is, from the north end, measured where it's nearest the track. */
    static double along(double x, double z) {
        double best = Double.MAX_VALUE, at = 0, run = 0;
        for (int i = 1; i < COURSE.length; i++) {
            double ax = COURSE[i - 1][0], az = COURSE[i - 1][1], bx = COURSE[i][0], bz = COURSE[i][1];
            double dx = bx - ax, dz = bz - az, length = Math.sqrt(dx * dx + dz * dz);
            double t = Math.max(0, Math.min(1, ((x - ax) * dx + (z - az) * dz) / (length * length)));
            double px = ax + dx * t, pz = az + dz * t, off = (x - px) * (x - px) + (z - pz) * (z - pz);
            if (off < best) {
                best = off;
                at = run + t * length;
            }
            run += length;
        }
        return at;
    }

    static double distance(int from, int to) {
        return Math.abs(STOPS.get(from).along() - STOPS.get(to).along());
    }

    static int fare(int from, int to) {
        return BASE_FARE + FARE_STEP * (int) Math.round(distance(from, to) / FARE_PER);
    }

    static int minutes(int from, int to) {
        return STOP_MINUTES + (int) Math.round(distance(from, to) / BLOCKS_A_MINUTE);
    }

    /** The next train from here, or -1 if there isn't one tonight. */
    static int nextTrain(int minute) {
        int at = Math.max(FIRST, (minute + EVERY - 1) / EVERY * EVERY);
        return at > LAST || at - minute > EVERY ? -1 : at;
    }

    // ------------------------------------------------------------------ building

    private static BlockState stairs(Block block, Direction facing) {
        return block.getDefaultState().with(Properties.HORIZONTAL_FACING, facing);
    }

    private static void set(ServerWorld world, BlockPos at, BlockState state) {
        world.setBlockState(at, state, Block.NOTIFY_LISTENERS | Block.FORCE_STATE);
    }

    /** All of them, once the track's down. Built again on a Continue: everything goes where it went before. */
    static void build(ServerWorld world) {
        machines.clear();
        for (int i = 0; i < STOPS.size(); i++) {
            Stop stop = STOPS.get(i);
            if (stop.own) platform(world, stop.frame);
            furnish(world, i);
        }
        Kokuhaku.LOG.info("Stations: {} stops furnished", STOPS.size());
    }

    /** A platform of our own, out in the country: the same as the line's, from the ground up, with steps at the far end. */
    private static void platform(ServerWorld world, Frame f) {
        BlockState body = Blocks.STONE_BRICKS.getDefaultState(), edge = Blocks.YELLOW_TERRACOTTA.getDefaultState(), top = Blocks.LIGHT_GRAY_TERRACOTTA.getDefaultState();
        for (int a = -1; a <= LENGTH + 3; a++) {
            for (int c = 0; c < WIDTH + 1; c++) {
                for (int y = TOP + 1; y <= TOP + 6; y++) {
                    BlockPos at = f.at(a, c, y);
                    if (!world.isAir(at)) set(world, at, Blocks.AIR.getDefaultState());
                }
            }
        }
        for (int a = 0; a < LENGTH; a++) {
            for (int c = 0; c < WIDTH; c++) {
                fillUnder(world, f.at(a, c, TOP - 1), body);
                set(world, f.at(a, c, TOP), c == 0 ? edge : top);
            }
        }
        // Down to the ground at the far end, clear of the track.
        BlockState step = stairs(Blocks.STONE_BRICK_STAIRS, f.along.getOpposite());
        for (int c = 1; c < WIDTH; c++) {
            for (int i = 0; i <= TOP - TRACK_Y; i++) {
                int y = TOP - i;
                fillUnder(world, f.at(LENGTH + i, c, y - 1), body);
                set(world, f.at(LENGTH + i, c, y), step);
            }
        }
        // Where it's dug into a hill, the bare earth round it is faced: walls of the platform's stone, a concrete
        // ceiling with lights in it, as a station in a cutting under the hill would have.
        line(world, f.at(-2, -8, TRACK_Y), f.at(LENGTH + 4, WIDTH + 1, TOP + 7), f.at(-1, -7, TRACK_Y), f.at(LENGTH + 3, WIDTH, TOP + 6));
        for (int a = 2; a < LENGTH; a += 5) {
            for (int c : new int[]{-4, 2}) {
                BlockPos light = f.at(a, c, TOP + 7);
                if (world.getBlockState(light).isOf(Blocks.SMOOTH_STONE)) set(world, light, Blocks.SEA_LANTERN.getDefaultState());
            }
        }
    }

    /** The bare ground and rock of a hill, which the line and its stops are cut through. */
    static boolean natural(BlockState s) {
        return s.isIn(net.minecraft.registry.tag.BlockTags.DIRT) || s.isIn(net.minecraft.registry.tag.BlockTags.BASE_STONE_OVERWORLD) || s.isOf(Blocks.GRAVEL)
                || s.isOf(Blocks.COBBLESTONE) || s.isOf(Blocks.MOSSY_COBBLESTONE) || s.isOf(Blocks.CLAY) || s.isOf(Blocks.SAND) || s.isOf(Blocks.COARSE_DIRT)
                || s.isOf(Blocks.COBBLED_DEEPSLATE);
    }

    /**
     * Faces the bare earth round a space dug out between from and to (the space is within, inclusive): a wall where
     * a cut side stands two or more high, a ceiling where it's overhead. Ground underfoot, and the top of a low bank,
     * stay as they are.
     */
    static void line(ServerWorld world, BlockPos outerA, BlockPos outerB, BlockPos innerA, BlockPos innerB) {
        BlockPos lo = new BlockPos(Math.min(outerA.getX(), outerB.getX()), Math.min(outerA.getY(), outerB.getY()), Math.min(outerA.getZ(), outerB.getZ()));
        BlockPos hi = new BlockPos(Math.max(outerA.getX(), outerB.getX()), Math.max(outerA.getY(), outerB.getY()), Math.max(outerA.getZ(), outerB.getZ()));
        int ix0 = Math.min(innerA.getX(), innerB.getX()), ix1 = Math.max(innerA.getX(), innerB.getX()), iy0 = Math.min(innerA.getY(), innerB.getY()), iy1 = Math.max(innerA.getY(), innerB.getY());
        int iz0 = Math.min(innerA.getZ(), innerB.getZ()), iz1 = Math.max(innerA.getZ(), innerB.getZ());
        List<BlockPos> walls = new ArrayList<>(), ceiling = new ArrayList<>();
        BlockPos.Mutable n = new BlockPos.Mutable();
        for (BlockPos at : BlockPos.iterate(lo, hi)) {
            if (at.getY() < TRACK_Y || !natural(world.getBlockState(at))) continue;
            n.set(at, Direction.DOWN);
            if (inside(n, ix0, iy0, iz0, ix1, iy1, iz1) && world.isAir(n)) {
                ceiling.add(at.toImmutable());
                continue;
            }
            if (world.isAir(at.up())) continue;
            for (Direction d : Direction.Type.HORIZONTAL) {
                n.set(at, d);
                if (inside(n, ix0, iy0, iz0, ix1, iy1, iz1) && world.isAir(n)) {
                    walls.add(at.toImmutable());
                    break;
                }
            }
        }
        for (BlockPos at : walls) set(world, at, Blocks.STONE_BRICKS.getDefaultState());
        for (BlockPos at : ceiling) set(world, at, Blocks.SMOOTH_STONE.getDefaultState());
    }

    private static boolean inside(BlockPos p, int x0, int y0, int z0, int x1, int y1, int z1) {
        return p.getX() >= x0 && p.getX() <= x1 && p.getY() >= y0 && p.getY() <= y1 && p.getZ() >= z0 && p.getZ() <= z1;
    }

    /** Solid from here down to whatever's underneath. */
    private static void fillUnder(ServerWorld world, BlockPos from, BlockState with) {
        BlockPos.Mutable at = from.mutableCopy();
        for (int i = 0; i < 12 && (i == 0 || world.getBlockState(at).isReplaceable() || world.getBlockState(at).isOf(Blocks.WATER) || at.getY() >= TRACK_Y - 1); i++) {
            set(world, at, with);
            at.move(Direction.DOWN);
        }
    }

    private static void sign(ServerWorld world, BlockPos at, String... lines) {
        if (!(world.getBlockEntity(at) instanceof SignBlockEntity board)) return;
        SignText text = new SignText().withColor(DyeColor.BLACK);
        for (int i = 0; i < Math.min(4, lines.length); i++) text = text.withMessage(i, Text.literal(lines[i]));
        board.setText(text, true);
        board.setText(text, false);
        board.setWaxed(true);
        board.markDirty();
    }

    private static String nearby(int i) {
        return i < 0 || i >= STOPS.size() ? "" : STOPS.get(i).kana;
    }

    private static String nearbyLatin(int i) {
        return i < 0 || i >= STOPS.size() ? "" : STOPS.get(i).romaji;
    }

    /** How high the posts stand, so the canopy's well over everyone's heads. */
    private static final int CANOPY = 4;

    /** The lowest thing overhead along the middle of the platform, the map's roof or a hill's, or MAX_VALUE if it's open to the sky. */
    private static int roof(ServerWorld world, Frame f, int y) {
        int lowest = Integer.MAX_VALUE, covered = 0, seen = 0;
        for (int a = 1; a < LENGTH - 1; a += 2) {
            seen++;
            for (int dy = 2; dy <= 10; dy++) {
                if (!world.isAir(f.at(a, 3, y + dy))) {
                    lowest = Math.min(lowest, y + dy);
                    covered++;
                    break;
                }
            }
        }
        return covered * 2 >= seen ? lowest : Integer.MAX_VALUE;
    }

    /** A fence block joined to the ones before and after it along the platform. */
    private static BlockState rail(Frame f, boolean back, boolean on) {
        return Blocks.DARK_OAK_FENCE.getDefaultState().with(net.minecraft.block.ConnectingBlock.FACING_PROPERTIES.get(f.along.getOpposite()), back)
                .with(net.minecraft.block.ConnectingBlock.FACING_PROPERTIES.get(f.along), on);
    }

    /**
     * The canopy, lanterns, benches, name board, lamps and ticket machine. Its own places: nothing's built over them.
     * Where the map's station already has a roof over the platform, that's its canopy, and whatever holds it up stays.
     */
    private static void furnish(ServerWorld world, int index) {
        Stop stop = STOPS.get(index);
        Frame f = stop.frame;
        int back = WIDTH - 1, inner = WIDTH - 2, y = TOP + 1;
        Direction toTrack = f.away.getOpposite();
        BlockState air = Blocks.AIR.getDefaultState();
        int roof = roof(world, f, y);
        boolean roofed = roof != Integer.MAX_VALUE;
        // Room to stand: whatever the map had up here goes, apart from the platform itself and what holds a roof up.
        boolean[][] kept = new boolean[LENGTH][WIDTH];
        for (int a = 0; a < LENGTH; a++) {
            for (int c = 1; c < WIDTH; c++) {
                kept[a][c] = roofed && !world.isAir(f.at(a, c, roof - 1)) && !world.isAir(f.at(a, c, y + 2));
                if (kept[a][c]) continue;
                for (int dy = 0; dy <= 4 && y + dy < roof; dy++) {
                    BlockPos at = f.at(a, c, y + dy);
                    if (!world.isAir(at)) set(world, at, air);
                }
            }
        }
        // A rail along the back, lamps at either end.
        for (int a = 0; a < LENGTH; a++) {
            if (kept[a][back]) continue;
            set(world, f.at(a, back, y), rail(f, a > 0 && !kept[a - 1][back], a < LENGTH - 1 && !kept[a + 1][back]));
        }
        for (int a : new int[]{0, LENGTH - 1}) {
            if (kept[a][back]) continue;
            set(world, f.at(a, back, y + 1), Blocks.DARK_OAK_FENCE.getDefaultState());
            set(world, f.at(a, back, y + 2), Blocks.LANTERN.getDefaultState());
        }
        BlockState lantern = Blocks.LANTERN.getDefaultState().with(Properties.HANGING, true);
        if (!roofed) {
            // The canopy: dark tiles on posts, well overhead, lanterns hanging under it.
            for (int a = 2; a <= LENGTH - 3; a++) {
                for (int c = 1; c < WIDTH; c++) set(world, f.at(a, c, y + CANOPY), Blocks.DEEPSLATE_TILE_SLAB.getDefaultState());
                // Its edges finished with a board along each side.
                set(world, f.at(a, 1, y + CANOPY - 1), Blocks.DARK_OAK_TRAPDOOR.getDefaultState().with(Properties.HORIZONTAL_FACING, f.away).with(Properties.OPEN, true));
                set(world, f.at(a, back, y + CANOPY - 1), Blocks.DARK_OAK_TRAPDOOR.getDefaultState().with(Properties.HORIZONTAL_FACING, toTrack).with(Properties.OPEN, true));
            }
            for (int a : new int[]{3, 9, 16}) {
                for (int dy = 0; dy < CANOPY; dy++) set(world, f.at(a, inner, y + dy), Blocks.DARK_OAK_FENCE.getDefaultState());
            }
            for (int a : new int[]{4, 8, 13, 16}) set(world, f.at(a, 2, y + CANOPY - 1), lantern);
        }
        // Benches facing the track.
        for (int a : new int[]{5, 6, 13, 14}) if (!kept[a][inner]) set(world, f.at(a, inner, y), stairs(Blocks.SPRUCE_STAIRS, f.away));
        // The name board: the stop in kana and romaji, the ones either side under it.
        BlockState backing = Blocks.WHITE_CONCRETE.getDefaultState();
        for (int a = 10; a <= 12; a++) {
            if (!kept[a][back]) {
                set(world, f.at(a, back, y + 1), backing);
                set(world, f.at(a, back, y + 2), Blocks.DARK_OAK_SLAB.getDefaultState());
            }
            if (!kept[a][inner]) set(world, f.at(a, inner, y + 1), Blocks.BIRCH_WALL_SIGN.getDefaultState().with(Properties.HORIZONTAL_FACING, toTrack));
        }
        // Left and right as you face the board from the track.
        boolean forwardIsRight = f.along == f.away.rotateYClockwise();
        BlockPos first = f.at(0, 0, TOP), last = f.at(LENGTH - 1, 0, TOP);
        boolean forwardIsLater = along(last.getX(), last.getZ()) > along(first.getX(), first.getZ());
        int rightA = forwardIsRight ? 12 : 10, leftA = 22 - rightA;
        int rightStop = forwardIsRight == forwardIsLater ? index + 1 : index - 1, leftStop = 2 * index - rightStop;
        sign(world, f.at(11, inner, y + 1), stop.kana, stop.romaji, "Chinetsu Line");
        sign(world, f.at(leftA, inner, y + 1), "", nearby(leftStop).isEmpty() ? "" : "← " + nearby(leftStop), nearbyLatin(leftStop));
        sign(world, f.at(rightA, inner, y + 1), "", nearby(rightStop).isEmpty() ? "" : nearby(rightStop) + " →", nearbyLatin(rightStop));
        // Its name again, hanging where you'd look for it walking along: under the canopy, or on chains from the roof.
        int over = y + CANOPY;
        if (roofed) {
            over = Integer.MAX_VALUE;
            for (int h = y + 3; h <= y + 12 && over == Integer.MAX_VALUE; h++) if (!world.isAir(f.at(7, 3, h))) over = h;
        }
        if (over != Integer.MAX_VALUE) {
            int hangAt = Math.min(over - 1, y + 3);
            for (int h = hangAt + 1; h < over; h++) set(world, f.at(7, 3, h), Blocks.CHAIN.getDefaultState());
            BlockPos hanging = f.at(7, 3, hangAt);
            int rotation = Math.floorMod(Math.round(f.along.asRotation() / 22.5f), 16);
            set(world, hanging, Blocks.DARK_OAK_HANGING_SIGN.getDefaultState().with(Properties.ROTATION, rotation));
            if (world.getBlockEntity(hanging) instanceof HangingSignBlockEntity) sign(world, hanging, "", stop.kana, stop.romaji);
        }
        // The ticket machine, by the way down.
        BlockPos machine = f.at(LENGTH - 2, inner, y);
        // Its lit sign says what it is; the screen, slots and outlet face the platform.
        com.kokuhaku.block.MachineBlocks.place(world, machine, com.kokuhaku.block.MachineBlocks.TICKET, toTrack);
        for (BlockPos at : List.of(machine, machine.up())) machines.put(at.toImmutable(), index);
    }

    // ------------------------------------------------------------------ tickets

    /** The machine someone's touched, if that's what it is. */
    static boolean use(ServerPlayerEntity p, RunState s, BlockPos pos) {
        Integer from = machines.get(pos);
        if (from == null) return false;
        open(p, s, from, -1);
        return true;
    }

    /** What's on the screen of the machine: everywhere you can go from here, and when. pick: developer testing only. */
    static void open(ServerPlayerEntity p, RunState s, int from, int pick) {
        asking.put(p.getUuid(), from);
        int depart = nextTrain(s.minute);
        PacketByteBuf buf = PacketByteBufs.create();
        buf.writeVarInt(from);
        buf.writeVarInt(s.yen);
        buf.writeVarInt(s.minute);
        buf.writeVarInt(depart);
        // On days off, the weekend buses come after the stops: the train to where they leave from, then the bus.
        List<Weekends.Bus> buses = Weekends.buses(s);
        buf.writeVarInt(STOPS.size() + buses.size());
        for (int i = 0; i < STOPS.size(); i++) {
            Stop stop = STOPS.get(i);
            buf.writeString(stop.name);
            buf.writeString(stop.kana);
            buf.writeString(stop.romaji);
            buf.writeVarInt(i == from ? 0 : fare(from, i));
            buf.writeVarInt(i == from ? 0 : minutes(from, i));
        }
        for (Weekends.Bus b : buses) {
            buf.writeString(b.name());
            buf.writeString(b.kana());
            buf.writeString(b.romaji());
            buf.writeVarInt(busFare(from, b));
            buf.writeVarInt(busMinutes(from, b));
        }
        buf.writeVarInt(pick);
        ServerPlayNetworking.send(p, Net.OPEN_TICKETS, buf);
    }

    /** A ticket bought: on the next train, off at the other end. */
    public static void ride(ServerPlayerEntity p, int to) {
        RunState s = RunManager.state(p.server);
        Integer from = asking.remove(p.getUuid());
        List<Weekends.Bus> buses = Weekends.buses(s);
        if (from == null || to < 0 || to >= STOPS.size() + buses.size() || to == from || !s.started || s.status != RunState.Status.PLAYING) return;
        if (RunManager.inScene(p) || RunManager.isOut(p)) return;
        Vec3d machine = Vec3d.ofCenter(STOPS.get(from).frame.at(LENGTH - 2, WIDTH - 2, TOP + 1));
        if (p.getPos().distanceTo(machine) > BOARDING_REACH) return;
        Weekends.Bus bus = to >= STOPS.size() ? buses.get(to - STOPS.size()) : null;
        int depart = nextTrain(s.minute), fare = bus != null ? busFare(from, bus) : fare(from, to);
        if (bus != null && (depart < 0 || depart + (bus.via() == from ? 0 : minutes(from, bus.via())) > Weekends.LAST_BUS)) {
            RunManager.announce(p, "", "The last weekend bus has gone. It leaves at " + Schedule.clock(Weekends.LAST_BUS) + ".", 0);
            return;
        }
        if (depart < 0) {
            RunManager.announce(p, "", "No more trains tonight. The first one's at " + Schedule.clock(FIRST) + ".", 0);
            return;
        }
        if (s.yen < fare) {
            RunManager.announce(p, "", "Not enough for a ticket. It's " + Schedule.yen(fare) + ".", 0);
            return;
        }
        s.yen -= fare;
        s.markDirty();
        RunManager.sendState(p, s);
        if (bus != null) busJourney(p, s, from, bus, depart);
        else journey(p, s, from, to, depart);
    }

    /** A weekend bus: the train as far as the stop it leaves from (if you're not there already), then the bus. */
    static int busFare(int from, Weekends.Bus b) {
        return (from == b.via() ? 0 : fare(from, b.via())) + b.fare();
    }

    static int busMinutes(int from, Weekends.Bus b) {
        return (from == b.via() ? 0 : minutes(from, b.via())) + b.minutes();
    }

    /** The ride out: the same dark as a train, a little longer for the bus, and off at its stop out in the country. */
    static void busJourney(ServerPlayerEntity p, RunState s, int from, Weekends.Bus b, int depart) {
        int minutes = Math.max(depart, Weekends.FIRST_BUS) - s.minute + busMinutes(from, b), arrive = s.minute + minutes;
        int hold = HOLD_MIN + (int) (((from == b.via() ? 0 : distance(from, b.via())) + 250) * HOLD_PER_BLOCK), length = FADE_OUT + hold + FADE_IN;
        boolean alone = s.party.size() == 1;
        String info = (from == b.via() ? "Weekend bus" : "Chinetsu Line, then the weekend bus") + "  ·  " + (alone ? "arriving " + Schedule.clock(arrive) : minutes + " minutes");
        Kokuhaku.LOG.info("Bus: {} to {}, {} minutes, {} ticks on screen", STOPS.get(from).name, b.place(), minutes, length);
        RunManager.setBusy(p, true);
        RunManager.sendJourney(p, length, b.kana() + "\n" + b.romaji() + "\n" + b.place() + "\n" + info + "\n");
        RunManager.later(MOVE_AT, () -> {
            if (p.isRemoved()) return;
            Vec3d off = Weekends.ground(p.getServerWorld(), b.x(), b.y(), b.z());
            if (off == null) off = new Vec3d(b.x(), b.y(), b.z());
            p.fallDistance = 0;
            p.teleport(p.getServerWorld(), off.x, off.y, off.z, b.yaw(), 0f);
        });
        if (alone) RunManager.later(MOVE_AT + 2, () -> RunManager.skipMinutes(p.server, s, minutes));
        RunManager.later(length + SETTLE, () -> RunManager.setBusy(p, false));
    }

    /** The ride itself. Also the developer stage's way on, which doesn't pay. */
    static void journey(ServerPlayerEntity p, RunState s, int from, int to, int depart) {
        Stop there = STOPS.get(to);
        int minutes = depart - s.minute + minutes(from, to), arrive = s.minute + minutes;
        int hold = HOLD_MIN + (int) (distance(from, to) * HOLD_PER_BLOCK), length = FADE_OUT + hold + FADE_IN;
        boolean alone = s.party.size() == 1;
        String aside = "";
        boolean note = false;
        if (herAboard(s)) {
            if ("aside".equals(System.getenv("KOKUHAKU_TRAIN_HER")) || !"note".equals(System.getenv("KOKUHAKU_TRAIN_HER")) && RANDOM.nextBoolean()) {
                aside = ASIDES.get(RANDOM.nextInt(ASIDES.size()));
                Shadow.saw(s, "She was on your train, two carriages down, and got off one stop after you.");
            } else {
                note = true;
                Shadow.saw(s, "She sat in your seat after you'd got up, and left you something to find on it.");
            }
        }
        String info = "Chinetsu Line  ·  " + (alone ? "arriving " + Schedule.clock(arrive) : minutes + " minutes");
        Kokuhaku.LOG.info("Train: {} to {}, {} minutes, {} ticks on screen{}", STOPS.get(from).name, there.name, minutes, length, note ? ", a note on the seat" : aside.isEmpty() ? "" : ", she's aboard");
        RunManager.setBusy(p, true);
        RunManager.sendJourney(p, length, there.kana + "\n" + there.romaji + "\n" + there.name + "\n" + info + "\n" + aside);
        Vec3d off = there.arrival();
        RunManager.later(MOVE_AT, () -> {
            if (p.isRemoved()) return;
            p.fallDistance = 0;
            p.teleport(p.getServerWorld(), off.x, off.y, off.z, there.facing(), 0f);
        });
        // A party shares one clock: the others don't lose the afternoon to your ticket.
        if (alone) RunManager.later(MOVE_AT + 2, () -> RunManager.skipMinutes(p.server, s, minutes));
        boolean leaveNote = note;
        RunManager.later(length + SETTLE, () -> {
            RunManager.setBusy(p, false);
            if (leaveNote && !p.isRemoved()) Talk.say(p, "On the seat", NOTES.get(RANDOM.nextInt(NOTES.size())), -1);
        });
    }

    private static boolean herAboard(RunState s) {
        String forced = System.getenv("KOKUHAKU_TRAIN_HER");
        if (forced != null) return true;
        return s.day >= HER_FROM_DAY && RANDOM.nextInt(HER_ODDS) == 0;
    }

    /** What you see on the way, when she's riding too. Never who. */
    private static final List<String> ASIDES = List.of(
            "Two carriages down, someone in a school uniform is sitting very straight, facing your way. The lights flicker. The seat is empty.",
            "In the dark window there's your reflection, and just over its shoulder, another face. You turn round. The carriage is empty.",
            "Someone gets on at the last stop and sits in the seat right behind yours, though the whole carriage is empty. When you look, there's no one.",
            "At the far end of the carriage someone is watching the door you came in by. When the train goes into the cutting and out again, they're gone.");

    /** Left on the seat for you, after you'd stood up for a moment. */
    private static final List<String> NOTES = List.of(
            "A folded note, where you were sitting a moment ago: \"You looked so tired. I didn't let anyone sit next to you.\"",
            "A note on the seat you just got up from, in small neat handwriting: \"You always sit on the left. So do I.\"",
            "A folded note tucked into the seat: \"Next time, wait for me at the barrier. I was only one carriage away.\"");

    // ------------------------------------------------------------------ developer testing

    /** Developer testing only: stood at a platform's ticket machine, with the machine open and a ticket picked. */
    static void devBus(ServerPlayerEntity p, RunState s, int from, int pick) {
        Vec3d at = Vec3d.ofBottomCenter(STOPS.get(from).frame.at(LENGTH - 2, WIDTH - 3, TOP + 1));
        p.teleport(p.getServerWorld(), at.x, at.y, at.z, STOPS.get(from).facing(), 0f);
        RunManager.later(10, () -> open(p, s, from, pick));
    }

    private static void devShot(ServerPlayerEntity p) {
        ServerPlayNetworking.send(p, Net.SHOT, PacketByteBufs.empty());
    }

    private static void devLook(ServerPlayerEntity p, Stop stop, int a, int c, float yaw, float pitch) {
        BlockPos at = stop.frame.at(a, c, TOP + 1);
        p.fallDistance = 0;
        p.teleport(p.getServerWorld(), at.getX() + 0.5, at.getY(), at.getZ() + 0.5, yaw, pitch);
    }

    /** KOKUHAKU_STAGE=rides: every platform photographed, then round the whole line by ticket, a stop at a time. */
    static void devRides(ServerPlayerEntity p, RunState s) {
        s.day = 3;
        s.minute = 10 * 60 + 5;
        s.yen = 9000;
        RunManager.sendState(p, s);
        p.getServerWorld().setTimeOfDay(Schedule.worldTime(s.day, s.minute));
        StringBuilder table = new StringBuilder();
        for (int i = 0; i < STOPS.size(); i++) {
            for (int j = 0; j < STOPS.size(); j++) {
                if (i != j) table.append(String.format("%s>%s %s %dmin; ", STOPS.get(i).romaji, STOPS.get(j).romaji, Schedule.yen(fare(i, j)), minutes(i, j)));
            }
        }
        Kokuhaku.LOG.info("RIDES table: {}", table);
        int t = 20;
        for (Stop stop : STOPS) {
            float along = stop.frame.along.asRotation(), back = stop.frame.along.getOpposite().asRotation();
            float lean = stop.frame.away.rotateYClockwise() == stop.frame.along ? -18f : 18f;
            RunManager.later(t, () -> devLook(p, stop, 0, 2, along + lean, 6f));
            RunManager.later(t + 60, () -> devShot(p));
            RunManager.later(t + 70, () -> devLook(p, stop, LENGTH, 1, back - lean, 6f));
            RunManager.later(t + 130, () -> devShot(p));
            t += 140;
        }
        String asked = System.getenv("KOKUHAKU_ROUTE");
        int[] route = asked != null ? java.util.Arrays.stream(asked.split(",")).mapToInt(Integer::parseInt).toArray() : new int[]{1, 0, 2, 3, 4, 5, 6, 7, 1};
        RunManager.later(t, () -> devLeg(p, s, route, 0));
    }

    private static void devLeg(ServerPlayerEntity p, RunState s, int[] route, int leg) {
        if (leg + 1 >= route.length || p.isRemoved()) {
            Kokuhaku.LOG.info("RIDES done at {}, yen {}", Schedule.clock(s.minute), s.yen);
            return;
        }
        Stop from = STOPS.get(route[leg]);
        // At the machine, looking at it.
        devLook(p, from, LENGTH - 2, 2, from.frame.away.asRotation(), 20f);
        RunManager.later(50, () -> devShot(p));
        RunManager.later(60, () -> {
            Kokuhaku.LOG.info("RIDES leg {}: {} to {} at {}, yen {}", leg, from.name, STOPS.get(route[leg + 1]).name, Schedule.clock(s.minute), s.yen);
            open(p, s, route[leg], route[leg + 1]);
        });
        int length = FADE_OUT + HOLD_MIN + (int) (distance(route[leg], route[leg + 1]) * HOLD_PER_BLOCK) + FADE_IN;
        RunManager.later(60 + 40 + length + SETTLE + 100, () -> {
            Stop to = STOPS.get(route[leg + 1]);
            Kokuhaku.LOG.info("RIDES arrived: {} at {}, {} from the platform, yen {}", Schedule.clock(s.minute), p.getBlockPos(), String.format("%.1f", p.getPos().distanceTo(to.arrival())), s.yen);
            devLeg(p, s, route, leg + 1);
        });
    }
}
