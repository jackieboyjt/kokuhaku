package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.block.StreetBlocks;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * The level crossings (踏切) where the town's roads go over the railway: on each side of the line a gate across the
 * lane coming towards it, Japanese fashion, and a warning post at each corner with its yellow-and-black crossbuck and
 * two red lamps that flash in turn, facing both ways down the road. They go off with the same test the cars use to
 * stop for a train, so the lamps are flashing whenever a car is waiting: the bell and the lamps first, then the
 * gates come down, and when the train's gone everything goes up and quiet together.
 */
final class LevelCrossings {
    /** The middle of the line the train runs on, and the ground level. */
    private static final int TRACK_X = -715, GROUND = 22;
    /** Each crossing's road, as the kerb rows north and south of it; the last two are Minamidai's, down in the valley (tools/neighbourhood.py). */
    private static final int[][] ROADS = {{-182, -176}, {-147, -141}, {-87, -79}, {64, 70}, {117, 123}};
    /** How far from the middle of the line a gate or a post may stand, east and west: clear of both tracks. */
    private static final int[] EAST = {-704, -703, -702, -701}, WEST = {-722, -723, -724, -725};
    /** Ticks: the lamps flash in turn this fast, and the gates wait this long after they start before coming down. */
    private static final int FLASH = 12, GATES_AFTER = 60;
    /** Nothing goes this close to a path people walk. */
    private static final double OFF_THE_PATH = 1.1;

    private static final class Crossing {
        final int north, south, middle;
        final List<BlockPos> signals = new ArrayList<>(), gates = new ArrayList<>();
        /** Each gate's arm, block by block, in the same order as the gates. */
        final List<List<BlockPos>> arms = new ArrayList<>();
        int ringing;
        boolean down;

        Crossing(int north, int south) {
            this.north = north;
            this.south = south;
            this.middle = Math.floorDiv(north + south, 2);
        }

        Vec3d centre() {
            return new Vec3d(TRACK_X + 0.5, GROUND, middle + 0.5);
        }
    }

    private static final List<Crossing> CROSSINGS = new ArrayList<>();
    private static ServerWorld world;
    private static List<double[]> paths = List.of();

    private LevelCrossings() {
    }

    static void clear() {
        CROSSINGS.clear();
        world = null;
    }

    static void build(ServerWorld w) {
        world = w;
        CROSSINGS.clear();
        paths = walkways();
        // The map's own gates on the middle crossing, made of concrete blocks, come out first.
        clearOldGates();
        int gates = 0, signals = 0;
        for (int[] road : ROADS) {
            Crossing c = new Crossing(road[0], road[1]);
            // East of the line the gate's on the south kerb and closes the westbound lane; west of it, the north kerb and the eastbound lane. Cars keep left.
            gates += gate(c, EAST, c.south, Direction.NORTH) ? 1 : 0;
            gates += gate(c, WEST, c.north, Direction.SOUTH) ? 1 : 0;
            signals += signal(c, EAST, c.south, Direction.EAST) ? 1 : 0;
            signals += signal(c, EAST, c.north, Direction.EAST) ? 1 : 0;
            signals += signal(c, WEST, c.north, Direction.WEST) ? 1 : 0;
            signals += signal(c, WEST, c.south, Direction.WEST) ? 1 : 0;
            CROSSINGS.add(c);
        }
        Kokuhaku.LOG.info("Level crossings: {} gates and {} warning posts at {} crossings", gates, signals, CROSSINGS.size());
        if (System.getenv("KOKUHAKU_SHOWROOM") != null) showroom();
    }

    /** The map drew a gate on each side of the middle crossing: a wall for the post and concrete for the arm. */
    private static void clearOldGates() {
        int[][] posts = {{-706, -88}, {-720, -78}};
        for (int[] p : posts) {
            for (int y = GROUND; y <= GROUND + 2; y++) {
                BlockPos at = new BlockPos(p[0], y, p[1]);
                if (world.getBlockState(at).isOf(Blocks.COBBLESTONE_WALL)) put(at, Blocks.AIR.getDefaultState());
            }
        }
        for (int z = -88; z <= -78; z++) {
            for (int x : new int[]{-706, -720}) {
                BlockPos at = new BlockPos(x, GROUND + 1, z);
                BlockState s = world.getBlockState(at);
                if (s.isOf(Blocks.WHITE_CONCRETE) || s.isOf(Blocks.YELLOW_CONCRETE)) put(at, Blocks.AIR.getDefaultState());
            }
        }
    }

    /**
     * A gate on the kerb (or the pavement just behind it) at the first spot clear of the line that's free, its arm
     * reaching across the lane to the middle of the road. facing is the way the arm points.
     */
    private static boolean gate(Crossing c, int[] xs, int kerb, Direction facing) {
        int back = -facing.getOffsetZ();
        for (int z : new int[]{kerb, kerb + back}) {
            for (int x : xs) {
                BlockPos foot = new BlockPos(x, GROUND, z);
                if (!clear(foot, 3) || nearPath(x, z)) continue;
                List<BlockPos> arm = new ArrayList<>();
                boolean room = true;
                for (int az = z + facing.getOffsetZ(); facing == Direction.NORTH ? az >= c.middle : az <= c.middle; az += facing.getOffsetZ()) {
                    BlockPos at = new BlockPos(x, GROUND + 1, az);
                    if (!world.isAir(at) && !world.getBlockState(at).isOf(StreetBlocks.CROSSING_GATE_ARM)) room = false;
                    arm.add(at);
                }
                if (!room || arm.isEmpty()) continue;
                put(foot, StreetBlocks.CROSSING_GATE.getDefaultState().with(StreetBlocks.FACING, facing));
                // Up to start with, whatever it was when the world was saved.
                for (BlockPos at : arm) if (!world.isAir(at)) put(at, Blocks.AIR.getDefaultState());
                c.gates.add(foot);
                c.arms.add(arm);
                return true;
            }
        }
        return false;
    }

    /** A warning post: striped at the foot, the lamps at head height and the crossbuck over them, facing down the road. */
    private static boolean signal(Crossing c, int[] xs, int kerb, Direction facing) {
        int back = kerb == c.south ? 1 : -1;
        for (int z : new int[]{kerb, kerb + back}) {
            for (int x : xs) {
                BlockPos foot = new BlockPos(x, GROUND, z);
                if (!clear(foot, 4) || nearPath(x, z) || nextTo(c, foot)) continue;
                put(foot, StreetBlocks.CROSSING_POLE.getDefaultState());
                put(foot.up(), StreetBlocks.CROSSING_POLE.getDefaultState().with(StreetBlocks.STRIPED, false));
                put(foot.up(2), StreetBlocks.CROSSING_SIGNAL.getDefaultState().with(StreetBlocks.FACING, facing));
                c.signals.add(foot.up(2));
                return true;
            }
        }
        return false;
    }

    /** Right beside one of this crossing's gates or posts: they'd foul each other's arms. */
    private static boolean nextTo(Crossing c, BlockPos foot) {
        for (BlockPos g : c.gates) if (g.getManhattanDistance(foot) <= 1 && g.getX() == foot.getX()) return true;
        for (BlockPos s : c.signals) if (Math.abs(s.getX() - foot.getX()) <= 1 && s.getZ() == foot.getZ()) return true;
        return false;
    }

    /** Ground to stand on and air for this many blocks up. */
    private static boolean clear(BlockPos foot, int height) {
        BlockPos below = foot.down();
        if (world.getBlockState(below).getCollisionShape(world, below).isEmpty()) return false;
        // A crossing built before, in a world loaded again, is rebuilt where it stands.
        for (int i = 0; i < height; i++) if (!world.isAir(foot.up(i)) && !StreetBlocks.isLevelCrossing(world.getBlockState(foot.up(i)))) return false;
        return true;
    }

    private static boolean nearPath(int x, int z) {
        double px = x + 0.5, pz = z + 0.5;
        for (double[] s : paths) {
            double vx = s[2] - s[0], vz = s[3] - s[1], len = vx * vx + vz * vz;
            double t = len == 0 ? 0 : Math.max(0, Math.min(1, ((px - s[0]) * vx + (pz - s[1]) * vz) / len));
            double dx = px - (s[0] + vx * t), dz = pz - (s[1] + vz * t);
            if (dx * dx + dz * dz < OFF_THE_PATH * OFF_THE_PATH) return true;
        }
        return false;
    }

    /** The town's walking paths at street level, as x1 z1 x2 z2 through the middles of their blocks. */
    private static List<double[]> walkways() {
        List<int[]> nodes = new ArrayList<>();
        List<double[]> segs = new ArrayList<>();
        try (InputStream in = LevelCrossings.class.getResourceAsStream("/data/kokuhaku/town.txt")) {
            if (in == null) return segs;
            BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            for (String line; (line = r.readLine()) != null; ) {
                String[] f = line.trim().split("\\s+");
                if (f[0].equals("NODE")) nodes.add(new int[]{Integer.parseInt(f[1]), Integer.parseInt(f[2]), Integer.parseInt(f[3])});
                else if (f[0].equals("LINK")) {
                    int[] a = nodes.get(Integer.parseInt(f[1])), b = nodes.get(Integer.parseInt(f[2]));
                    if (a[1] <= GROUND + 3 && b[1] <= GROUND + 3) segs.add(new double[]{a[0] + 0.5, a[2] + 0.5, b[0] + 0.5, b[2] + 0.5});
                }
            }
        } catch (IOException | RuntimeException e) {
            Kokuhaku.LOG.warn("Couldn't read the town's paths for the level crossings", e);
        }
        return segs;
    }

    private static void put(BlockPos at, BlockState state) {
        world.setBlockState(at, state, Block.NOTIFY_LISTENERS | Block.FORCE_STATE);
    }

    private static void set(BlockPos at, BlockState state) {
        if (!world.getBlockState(at).equals(state)) world.setBlockState(at, state, Block.NOTIFY_LISTENERS);
    }

    static void tick(List<ServerPlayerEntity> players) {
        if (world == null) return;
        boolean forced = System.getenv("KOKUHAKU_LCFORCE") != null;
        for (Crossing c : CROSSINGS) {
            boolean train = forced || Railway.blocksCrossing(c.centre());
            if (train) c.ringing++;
            else c.ringing = 0;
            StreetBlocks.Flash flash = c.ringing == 0 ? StreetBlocks.Flash.OFF : (c.ringing / FLASH) % 2 == 0 ? StreetBlocks.Flash.LEFT : StreetBlocks.Flash.RIGHT;
            if (c.ringing <= 1 || c.ringing % FLASH == 0) {
                for (BlockPos s : c.signals) {
                    BlockState state = world.getBlockState(s);
                    if (state.isOf(StreetBlocks.CROSSING_SIGNAL)) set(s, state.with(StreetBlocks.FLASH, flash));
                }
            }
            // The bell, as the lamps change over: カンカン.
            if (c.ringing > 0 && c.ringing % FLASH == 1 && near(players, c.centre(), 48)) {
                world.playSound(null, BlockPos.ofFloored(c.centre()).up(2), SoundEvents.BLOCK_NOTE_BLOCK_BELL.value(), SoundCategory.BLOCKS, 1.1f, 1.19f);
            }
            boolean down = c.ringing >= GATES_AFTER;
            if (down != c.down) {
                c.down = down;
                for (int i = 0; i < c.gates.size(); i++) {
                    BlockPos g = c.gates.get(i);
                    BlockState state = world.getBlockState(g);
                    if (!state.isOf(StreetBlocks.CROSSING_GATE)) continue;
                    set(g, state.with(StreetBlocks.DOWN, down));
                    Direction facing = state.get(StreetBlocks.FACING);
                    for (BlockPos at : c.arms.get(i)) {
                        BlockState here = world.getBlockState(at);
                        if (down && here.isAir()) set(at, StreetBlocks.CROSSING_GATE_ARM.getDefaultState().with(StreetBlocks.FACING, facing));
                        else if (!down && here.isOf(StreetBlocks.CROSSING_GATE_ARM)) set(at, Blocks.AIR.getDefaultState());
                    }
                }
            }
        }
    }

    private static boolean near(List<ServerPlayerEntity> players, Vec3d at, double within) {
        for (ServerPlayerEntity p : players) if (p.getWorld() == world && p.getPos().squaredDistanceTo(at) <= within * within) return true;
        return false;
    }

    /** Developer testing only: every piece in a row on a platform in the sky. */
    private static void showroom() {
        int x0 = -700, y0 = 100, z0 = -300;
        StreetBlocks.Setter set = StreetBlocks.into(world);
        for (int x = x0 - 3; x <= x0 + 68; x++) {
            for (int z = z0 - 8; z <= z0 + 4; z++) {
                world.setBlockState(new BlockPos(x, y0 - 1, z), Blocks.SMOOTH_STONE.getDefaultState(), Block.NOTIFY_LISTENERS);
                for (int y = y0; y < y0 + 10; y++) world.setBlockState(new BlockPos(x, y, z), Blocks.AIR.getDefaultState(), Block.NOTIFY_LISTENERS);
            }
        }
        // A signal post with its arm, green.
        BlockPos p = new BlockPos(x0, y0, z0);
        set.set(p, StreetBlocks.SIGNAL_POLE.getDefaultState());
        set.set(p.up(), StreetBlocks.SIGNAL_BUTTON.getDefaultState().with(StreetBlocks.FACING, Direction.SOUTH));
        set.set(p.up(2), StreetBlocks.PED_SIGNAL.getDefaultState().with(StreetBlocks.FACING, Direction.SOUTH).with(StreetBlocks.WALK, StreetBlocks.Walk.STOP));
        set.set(p.up(3), StreetBlocks.SIGNAL_POLE.getDefaultState());
        set.set(p.up(4), StreetBlocks.SIGNAL_POLE_TOP.getDefaultState().with(StreetBlocks.FACING, Direction.EAST));
        set.set(p.up(4).east(), StreetBlocks.SIGNAL_ARM.getDefaultState().with(StreetBlocks.AXIS, Direction.Axis.X));
        set.set(p.up(4).east(2), StreetBlocks.SIGNAL_ARM.getDefaultState().with(StreetBlocks.AXIS, Direction.Axis.X));
        set.set(p.up(4).east(3), StreetBlocks.CAR_SIGNAL.getDefaultState().with(StreetBlocks.FACING, Direction.SOUTH).with(StreetBlocks.DOUBLE, true).with(StreetBlocks.LIGHT, StreetBlocks.Light.GREEN));
        // The other lights on their own.
        StreetBlocks.Light[] lights = {StreetBlocks.Light.YELLOW, StreetBlocks.Light.RED, StreetBlocks.Light.OFF};
        for (int i = 0; i < 3; i++) set.set(new BlockPos(x0 + 6 + i * 2, y0 + 2, z0), StreetBlocks.CAR_SIGNAL.getDefaultState().with(StreetBlocks.FACING, Direction.SOUTH).with(StreetBlocks.LIGHT, lights[i]));
        // Walkers' heads: go, and flashing off.
        for (int i = 0; i < 2; i++) {
            BlockPos q = new BlockPos(x0 + 13 + i * 2, y0, z0);
            set.set(q, StreetBlocks.SIGNAL_POLE.getDefaultState());
            set.set(q.up(), StreetBlocks.PED_SIGNAL.getDefaultState().with(StreetBlocks.FACING, Direction.SOUTH).with(StreetBlocks.WALK, i == 0 ? StreetBlocks.Walk.GO : StreetBlocks.Walk.OFF));
        }
        // A telephone pole with its transformer, crossarm and a sagging span of wire.
        BlockPos u = new BlockPos(x0 + 20, y0, z0);
        StreetBlocks.Part[] parts = {StreetBlocks.Part.BASE, StreetBlocks.Part.BAND, StreetBlocks.Part.BOLTS, StreetBlocks.Part.BOLTS};
        for (int i = 0; i < parts.length; i++) set.set(u.up(i), StreetBlocks.UTILITY_POLE.getDefaultState().with(StreetBlocks.PART, parts[i]));
        set.set(u.up(4), StreetBlocks.POLE_TRANSFORMER.getDefaultState().with(StreetBlocks.FACING, Direction.SOUTH));
        set.set(u.up(5), StreetBlocks.UTILITY_POLE.getDefaultState().with(StreetBlocks.PART, StreetBlocks.Part.BOLTS));
        set.set(u.up(6), StreetBlocks.UTILITY_POLE_ARM.getDefaultState().with(StreetBlocks.AXIS, Direction.Axis.Z));
        set.set(u.up(7), StreetBlocks.UTILITY_POLE.getDefaultState().with(StreetBlocks.PART, StreetBlocks.Part.TOP));
        // Wires out to the east, sagging over eight blocks.
        double top = u.getY() + 6 + 14.5 / 16;
        for (int i = 0; i <= 8; i++) {
            for (int side : new int[]{-1, 1}) {
                double a = Math.max(0, i - 0.5), b = i + 0.5;
                double ha = top - 1.2 * 4 * (a / 16) * (1 - a / 16), hb = top - 1.2 * 4 * (b / 16) * (1 - b / 16);
                int[] row = new int[1];
                BlockState wire = StreetBlocks.Wire.sloped(Direction.Axis.X, hb, ha, row);
                set.set(new BlockPos(u.getX() + i, row[0], u.getZ() + side), wire);
            }
        }
        StreetBlocks.placeCurveMirror(set, new BlockPos(x0 + 26, y0, z0), Direction.SOUTH, false);
        StreetBlocks.placeCurveMirror(set, new BlockPos(x0 + 29, y0, z0), Direction.SOUTH, true);
        StreetBlocks.placeStreetLamp(set, new BlockPos(x0 + 32, y0, z0), Direction.EAST);
        StreetBlocks.placeGuardrail(set, new BlockPos(x0 + 36, y0, z0), new BlockPos(x0 + 40, y0, z0));
        for (int i = 0; i < 3; i++) StreetBlocks.placeBollard(set, new BlockPos(x0 + 36 + i * 2, y0, z0 + 2));
        StreetBlocks.Sign[] signs = StreetBlocks.Sign.values();
        for (int i = 0; i < signs.length; i++) StreetBlocks.placeSign(set, new BlockPos(x0 + 43 + i * 2, y0, z0), signs[i], Direction.SOUTH);
        StreetBlocks.placeBusStop(set, new BlockPos(x0 + 51, y0, z0), Direction.SOUTH);
        BlockPos c = new BlockPos(x0 + 54, y0, z0);
        set.set(c, StreetBlocks.CROSSING_POLE.getDefaultState());
        set.set(c.up(), StreetBlocks.CROSSING_POLE.getDefaultState().with(StreetBlocks.STRIPED, false));
        set.set(c.up(2), StreetBlocks.CROSSING_SIGNAL.getDefaultState().with(StreetBlocks.FACING, Direction.SOUTH).with(StreetBlocks.FLASH, StreetBlocks.Flash.LEFT));
        BlockPos g = new BlockPos(x0 + 57, y0, z0);
        set.set(g, StreetBlocks.CROSSING_GATE.getDefaultState().with(StreetBlocks.FACING, Direction.EAST).with(StreetBlocks.DOWN, true));
        for (int i = 1; i <= 3; i++) set.set(g.east(i).up(), StreetBlocks.CROSSING_GATE_ARM.getDefaultState().with(StreetBlocks.FACING, Direction.EAST));
        set.set(new BlockPos(x0 + 63, y0, z0), StreetBlocks.CROSSING_GATE.getDefaultState().with(StreetBlocks.FACING, Direction.EAST));
        Kokuhaku.LOG.info("Showroom built at {} {} {}", x0, y0, z0);
    }
}
