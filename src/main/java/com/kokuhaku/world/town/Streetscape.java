package com.kokuhaku.world.town;

import com.kokuhaku.block.StreetBlocks;
import com.kokuhaku.world.terrain.TownMask;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.DoorBlock;
import net.minecraft.block.FenceGateBlock;
import net.minecraft.block.enums.DoubleBlockHalf;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.noise.SimplexNoiseSampler;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.Heightmap;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * What makes a street look lived in, laid along the map's streets once when a run's town is built: telephone poles
 * with their wires sagging between them along the kerbs, vending machines in pairs against shop walls, bicycles left
 * by the station and the shops, pots and planters either side of front doors (never in front of them), air
 * conditioners on the walls, manhole covers in the pavements, and a few little roadside shrines.
 *
 * The town's own texture pack draws a lot of ordinary blocks as street furniture, which is what most of this is made
 * of: a barrel is a snack machine and a dropper a drinks machine, a birch gate is a bicycle, a composter a wooden
 * planter, a sea pickle a clipped shrub, two turtle eggs a potted sapling.
 *
 * Nothing goes on a road or a crossing, inside anything, within reach of a door, or close enough to where people walk
 * to get in their way: the poles stand on the kerbs, which nobody walks on, and everything else keeps to the walls.
 */
final class Streetscape {
    private static final int X0 = Town.MIN_X - 24, X1 = Town.MAX_X + 24, Z0 = Town.MIN_Z - 24, Z1 = Town.MAX_Z + 24;
    /** The street's surface, and the level people stand at. */
    private static final int SURFACE = 21, STREET = 22;
    private static final byte NONE = 0, ROAD = 1, KERB = 2, PAVE = 3, LAWN = 4;
    /** The festival field and the ski hut: other things are built there later. */
    private static final int[][] HANDS_OFF = {{-550, -118, -476, 0}, {-484, -228, -440, -184}};

    /** Poles: how far apart along a kerb, how close to another street's pole, and the longest wire between two. */
    private static final int POLE_GAP = 14, POLE_ROOM = 9, LONGEST_SPAN = 32;
    /** A pole's height above the street, and where its arms and wires are. */
    private static final int POLE_TOP = STREET + 8, ARMS = STREET + 7, CABLE = STREET + 5;
    /** Where a wire sits in the crossarm's block: on top of the insulators. */
    private static final double ON_TOP = 14.5 / 16;
    /** Clearance from the middle of a walkway for anything you could walk into, in blocks. */
    private static final double BESIDE_THE_WAY = 0.9;
    private static final int FLAGS = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;

    private final ServerWorld world;
    private final Random random = Random.create(0x73747265657473L);
    private final SimplexNoiseSampler patches = new SimplexNoiseSampler(Random.create(0x7061746368L));
    private final int w = X1 - X0 + 1, h = Z1 - Z0 + 1;
    private final byte[] kind = new byte[w * h];
    /** The height of each column's top, as a block. */
    private final int[] ground = new int[w * h];
    /** How far each column is from the nearest walkway at street level. */
    private final float[] way = new float[w * h];
    /** Within reach of a door or a gate, or on or by a crossing: nothing solid goes here. */
    private final boolean[] keepClear = new boolean[w * h];
    /** Something's been put here already. */
    private final boolean[] taken = new boolean[w * h];
    private final List<BlockPos> doors = new ArrayList<>();
    private final BlockPos.Mutable cursor = new BlockPos.Mutable();

    private Streetscape(ServerWorld world) {
        this.world = world;
    }

    static void dress(ServerWorld world) {
        long started = System.currentTimeMillis();
        Streetscape s = new Streetscape(world);
        s.survey();
        int[] poles = s.poles();
        int[] furniture = s.roadFurniture();
        com.kokuhaku.Kokuhaku.LOG.info("Road furniture: {} curve mirrors, {} stop signs and bus stops, {} speed limits, {} blocks of guardrail", furniture[0], furniture[1], furniture[2], furniture[3]);
        int trees = s.streetTrees();
        int roofs = s.roofs();
        int vending = s.vendingMachines(), bikes = s.bicycles(), doorsteps = s.doorsteps(), walls = s.walls(), shops = s.shopfronts(), covers = s.manholes(), shrines = s.shrines();
        com.kokuhaku.Kokuhaku.LOG.info("Streets dressed: {} poles and {} spans of wire, {} street trees, {} vending machines, {} bicycles, {} doorstep pots, {} things on walls, {} banners and post boxes, {} manholes, {} shrines, {} roof blocks recoloured, in {} ms",
                poles[0], poles[1], trees, vending, bikes, doorsteps, walls, shops, covers, shrines, roofs, System.currentTimeMillis() - started);
    }

    // ---------------------------------------------------------------- the lie of the land

    private int at(int x, int z) {
        return (x - X0) * h + (z - Z0);
    }

    private boolean inside(int x, int z) {
        return x >= X0 && x <= X1 && z >= Z0 && z <= Z1;
    }

    private BlockState state(int x, int y, int z) {
        return world.getBlockState(cursor.set(x, y, z));
    }

    private boolean air(int x, int y, int z) {
        return world.getBlockState(cursor.set(x, y, z)).isAir();
    }

    private boolean solid(int x, int y, int z) {
        BlockState s = world.getBlockState(cursor.set(x, y, z));
        return s.isOpaqueFullCube(world, cursor);
    }

    private byte kindAt(int x, int z) {
        return inside(x, z) ? kind[at(x, z)] : NONE;
    }

    /** Open ground at street level you could stand on: pavement, a plaza, a lawn. */
    private boolean standable(int x, int z) {
        byte k = kindAt(x, z);
        return (k == PAVE || k == LAWN) && ground[at(x, z)] == SURFACE;
    }

    /** Paving at street level, even with a railing or a lamp on it. */
    private boolean pavement(int x, int z) {
        byte k = kindAt(x, z);
        return k != ROAD && k != KERB && inside(x, z) && solid(x, SURFACE, z) && air(x, STREET + 2, z) && !state(x, SURFACE, z).isOf(Blocks.GRASS_BLOCK);
    }

    /** Free for a prop: open ground, out of the way, nothing there yet. */
    private boolean free(int x, int z, double clearance) {
        if (!standable(x, z)) return false;
        int i = at(x, z);
        return !keepClear[i] && !taken[i] && way[i] >= clearance && air(x, STREET, z) && air(x, STREET + 1, z);
    }

    /** A building's wall: solid from the street up past head height. */
    private boolean wall(int x, int z) {
        return solid(x, STREET, z) && solid(x, STREET + 1, z) && solid(x, STREET + 2, z);
    }

    private void survey() {
        TownMask mask = TownMask.current();
        java.util.Arrays.fill(way, 99f);
        for (int x = X0; x <= X1; x++) {
            for (int z = Z0; z <= Z1; z++) {
                int i = at(x, z);
                ground[i] = Integer.MIN_VALUE;
                if (!mask.kept(x >> 4, z >> 4) || handsOff(x, z)) continue;
                int top = world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
                ground[i] = top;
                for (int y = SURFACE; y <= STREET + 5; y++) {
                    BlockState s = state(x, y, z);
                    boolean door = s.getBlock() instanceof DoorBlock && s.get(DoorBlock.HALF) == DoubleBlockHalf.LOWER;
                    // A gate's a way in too, unless it's the foot of a street lamp.
                    boolean gate = s.getBlock() instanceof FenceGateBlock && !state(x, y + 1, z).isOf(Blocks.BARRIER);
                    if (door || gate) {
                        doors.add(new BlockPos(x, y, z));
                        break;
                    }
                }
                if (top < SURFACE - 2 || top > SURFACE + 3) continue;
                BlockState g = state(x, top, z);
                if (top == SURFACE && (g.isOf(Blocks.COBBLESTONE) || g.isOf(Blocks.STONE))) kind[i] = ROAD;
                else if (top == SURFACE && (g.isOf(Blocks.COBBLESTONE_STAIRS) || g.isOf(Blocks.QUARTZ_STAIRS))) kind[i] = KERB;
                else if (g.isOf(Blocks.GRASS_BLOCK)) kind[i] = LAWN;
                else if (g.isOpaqueFullCube(world, cursor.set(x, top, z))) kind[i] = PAVE;
            }
        }
        // Round every door and gate: two blocks either side, and three out in front of it.
        for (BlockPos d : doors) {
            for (int dx = -3; dx <= 3; dx++) {
                for (int dz = -3; dz <= 3; dz++) {
                    if (inside(d.getX() + dx, d.getZ() + dz)) keepClear[at(d.getX() + dx, d.getZ() + dz)] = true;
                }
            }
        }
        for (int[] c : Town.crossings()) {
            for (int x = Math.min(c[0], c[2]) - 4; x <= Math.max(c[0], c[2]) + 4; x++) {
                for (int z = Math.min(c[1], c[3]) - 4; z <= Math.max(c[1], c[3]) + 4; z++) {
                    if (inside(x, z)) keepClear[at(x, z)] = true;
                }
            }
        }
        for (int[] seg : walkways()) {
            double ax = seg[0] + 0.5, az = seg[1] + 0.5, bx = seg[2] + 0.5, bz = seg[3] + 0.5;
            double vx = bx - ax, vz = bz - az, len = vx * vx + vz * vz;
            for (int x = (int) Math.floor(Math.min(ax, bx)) - 4; x <= Math.max(ax, bx) + 4; x++) {
                for (int z = (int) Math.floor(Math.min(az, bz)) - 4; z <= Math.max(az, bz) + 4; z++) {
                    if (!inside(x, z)) continue;
                    double px = x + 0.5, pz = z + 0.5;
                    double t = len == 0 ? 0 : Math.max(0, Math.min(1, ((px - ax) * vx + (pz - az) * vz) / len));
                    double dx = px - (ax + vx * t), dz = pz - (az + vz * t);
                    int i = at(x, z);
                    way[i] = (float) Math.min(way[i], Math.sqrt(dx * dx + dz * dz));
                }
            }
        }
    }

    private static boolean handsOff(int x, int z) {
        for (int[] b : HANDS_OFF) if (x >= b[0] && x <= b[2] && z >= b[1] && z <= b[3]) return true;
        // The railway's way is cleared through whatever's on it once it's laid, so nothing goes there to be cut in half.
        return com.kokuhaku.game.Railway.nearTrack(x, z, 4);
    }

    /** Every walkway at street level in the town's path network, as x1 z1 x2 z2, crossings included. */
    static List<int[]> walkways() {
        List<int[]> nodes = new ArrayList<>(), segs = new ArrayList<>();
        try (InputStream in = Streetscape.class.getResourceAsStream("/data/kokuhaku/town.txt")) {
            if (in == null) return segs;
            BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            for (String line; (line = r.readLine()) != null; ) {
                String[] f = line.trim().split("\\s+");
                switch (f[0]) {
                    case "NODE" -> nodes.add(new int[]{Integer.parseInt(f[1]), Integer.parseInt(f[2]), Integer.parseInt(f[3])});
                    case "LINK" -> {
                        int[] a = nodes.get(Integer.parseInt(f[1])), b = nodes.get(Integer.parseInt(f[2]));
                        if (a[1] <= STREET + 3 && b[1] <= STREET + 3) segs.add(new int[]{a[0], a[2], b[0], b[2]});
                    }
                    case "CROSS" -> segs.add(new int[]{Integer.parseInt(f[1]), Integer.parseInt(f[2]), Integer.parseInt(f[3]), Integer.parseInt(f[4])});
                    default -> {
                    }
                }
            }
            for (int[] n : nodes) if (n[1] <= STREET + 3) segs.add(new int[]{n[0], n[2], n[0], n[2]});
        } catch (IOException | RuntimeException e) {
            com.kokuhaku.Kokuhaku.LOG.warn("Couldn't read the town's paths for the streets", e);
        }
        return segs;
    }

    private void put(int x, int y, int z, BlockState s) {
        world.setBlockState(new BlockPos(x, y, z), s, FLAGS);
        if (inside(x, z) && y <= STREET + 2) taken[at(x, z)] = true;
    }

    /** A number from a spot that's always the same for that spot. */
    static int hash(int x, int z, int salt) {
        int v = x * 73856093 ^ z * 19349663 ^ salt * 83492791;
        v ^= v >>> 13;
        v *= 0x5bd1e995;
        return (v ^ v >>> 15) & 0x7fffffff;
    }

    // ---------------------------------------------------------------- telephone poles

    private record Pole(int x, int z, Direction out) {
    }

    /**
     * Poles along the kerbs, one side of the street at a time, with three wires slung between each pair: two from
     * the ends of the cross-arm and a lower one for the telephone, all sagging in the middle of the span. Some poles
     * have a line running off to the nearest building as well.
     */
    private int[] poles() {
        // The kerbs, in lines: along x or along z, with the pavement on one side.
        java.util.Map<Long, List<Pole>> lines = new java.util.HashMap<>();
        for (int x = X0 + 1; x < X1; x++) {
            for (int z = Z0 + 1; z < Z1; z++) {
                if (kind[at(x, z)] != KERB || keepClear[at(x, z)]) continue;
                for (Direction out : Direction.Type.HORIZONTAL) {
                    int px = x + out.getOffsetX(), pz = z + out.getOffsetZ(), rx = x - out.getOffsetX(), rz = z - out.getOffsetZ();
                    if (!pavement(px, pz) || kindAt(rx, rz) != ROAD) continue;
                    if (!poleFits(x, z, out)) continue;
                    // The line's key: which way it runs, where, and which side the pavement is.
                    long key = out.getAxis() == Direction.Axis.Z ? ((long) z << 8 | out.ordinal()) : ((long) x << 8 | out.ordinal() | 1L << 40);
                    lines.computeIfAbsent(key, k -> new ArrayList<>()).add(new Pole(x, z, out));
                    break;
                }
            }
        }
        List<Long> keys = new ArrayList<>(lines.keySet());
        keys.sort(Comparator.comparingInt(k -> hash((int) (k >> 8), (int) (k & 255), 7)));
        List<Pole> placed = new ArrayList<>();
        int spans = 0, standing = 0;
        for (long key : keys) {
            List<Pole> line = lines.get(key);
            line.sort(Comparator.comparingInt(p -> p.out().getAxis() == Direction.Axis.Z ? p.x() : p.z()));
            List<Pole> chosen = new ArrayList<>();
            int last = Integer.MIN_VALUE;
            for (Pole p : line) {
                int along = p.out().getAxis() == Direction.Axis.Z ? p.x() : p.z();
                if (along - last < POLE_GAP) continue;
                boolean crowded = false;
                for (Pole q : placed) {
                    if (Math.abs(q.x() - p.x()) < POLE_ROOM && Math.abs(q.z() - p.z()) < POLE_ROOM) {
                        crowded = true;
                        break;
                    }
                }
                if (crowded) continue;
                chosen.add(p);
                last = along;
            }
            // Only poles with a wire to another get put up.
            boolean[] wired = new boolean[chosen.size()];
            List<int[]> runs = new ArrayList<>();
            for (int i = 0; i + 1 < chosen.size(); i++) {
                Pole a = chosen.get(i), b = chosen.get(i + 1);
                int gap = Math.abs(a.x() - b.x()) + Math.abs(a.z() - b.z());
                if (gap > LONGEST_SPAN) continue;
                int clear = spanClear(a, b);
                if ((clear & 3) == 0) continue;
                wired[i] = wired[i + 1] = true;
                runs.add(new int[]{i, i + 1, clear});
            }
            for (int i = 0; i < chosen.size(); i++) {
                if (!wired[i]) continue;
                Pole p = chosen.get(i);
                pole(p, i);
                placed.add(p);
                standing++;
            }
            for (int[] run : runs) {
                wires(chosen.get(run[0]), chosen.get(run[1]), run[2]);
                spans++;
            }
        }
        return new int[]{standing, spans};
    }

    /** Room for the pole all the way up, its arms, and nothing it would be in the way of. */
    private boolean poleFits(int x, int z, Direction out) {
        for (int y = STREET; y <= POLE_TOP + 1; y++) if (!air(x, y, z)) return false;
        for (int s = -1; s <= 1; s += 2) {
            if (!air(x + out.getOffsetX() * s, ARMS, z + out.getOffsetZ() * s)) return false;
        }
        // Not right by a street lamp or a signal: they stand at the kerb too.
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                for (int y = STREET; y <= STREET + 4; y++) {
                    BlockState s = state(x + dx, y, z + dz);
                    if (s.isOf(Blocks.JACK_O_LANTERN) || s.isOf(Blocks.BARRIER) || s.isOf(Blocks.POLISHED_BLACKSTONE_WALL) || StreetBlocks.isStreetFurniture(s)) return false;
                }
            }
        }
        // The cars' lanes keep off the kerb, but not everywhere.
        for (double[][] lane : com.kokuhaku.game.Traffic.lanes()) {
            for (int i = 0; i + 1 < lane.length; i++) {
                if (segmentDistance(x + 0.5, z + 0.5, lane[i][0], lane[i][1], lane[i + 1][0], lane[i + 1][1]) < 1.8) return false;
            }
        }
        return true;
    }

    private static double segmentDistance(double px, double pz, double ax, double az, double bx, double bz) {
        double vx = bx - ax, vz = bz - az, len = vx * vx + vz * vz;
        double t = len == 0 ? 0 : Math.max(0, Math.min(1, ((px - ax) * vx + (pz - az) * vz) / len));
        double dx = px - (ax + vx * t), dz = pz - (az + vz * t);
        return Math.sqrt(dx * dx + dz * dz);
    }

    /** Where each of the three wires runs between two poles: how high its line is at step t along the span, in blocks. */
    private static double wireHeight(int wire, double t, int gap) {
        double f = t / gap, curve = 4 * f * (1 - f);
        double sag = gap >= 22 ? 2.2 : gap >= 15 ? 1.5 : 0.8;
        return wire == 2 ? CABLE + ON_TOP - curve * Math.max(0.6, sag - 0.8) : ARMS + ON_TOP - sag * curve;
    }

    /** The block a wire's step i goes in. */
    private static int wireY(int wire, int i, int gap) {
        return (int) Math.floor(wireHeight(wire, i, gap));
    }

    /**
     * Lays the length of wire at step i of a line running from (x, z) the way (sx, sz) goes, its height along the
     * line given by height: each block's piece slopes from where the line comes in to where it goes out.
     */
    private void layWire(int x, int z, int sx, int sz, int i, java.util.function.DoubleUnaryOperator height) {
        Direction.Axis axis = sx != 0 ? Direction.Axis.X : Direction.Axis.Z;
        int sign = sx != 0 ? sx : sz;
        // The edge nearer low x or low z, and the other.
        double low = height.applyAsDouble(sign > 0 ? i - 0.5 : i + 0.5), high = height.applyAsDouble(sign > 0 ? i + 0.5 : i - 0.5);
        // Along z the model starts at its north end; along x, turned a quarter, it starts at its east end.
        int[] row = new int[1];
        BlockState wire = axis == Direction.Axis.Z ? StreetBlocks.Wire.sloped(axis, low, high, row) : StreetBlocks.Wire.sloped(axis, high, low, row);
        BlockPos at = new BlockPos(x + sx * i, row[0], z + sz * i);
        if (world.getBlockState(at).isAir()) world.setBlockState(at, wire, FLAGS);
    }

    private static int wireSide(int wire) {
        return wire == 0 ? -1 : wire == 1 ? 1 : 0;
    }

    /** Which of the three wires between two poles have nothing in their way: the road side's, the pavement side's, the cable's. */
    private int spanClear(Pole a, Pole b) {
        Direction out = a.out();
        int ox = out.getOffsetX(), oz = out.getOffsetZ();
        int gap = Math.abs(a.x() - b.x()) + Math.abs(a.z() - b.z());
        int sx = Integer.signum(b.x() - a.x()), sz = Integer.signum(b.z() - a.z());
        int clear = 0;
        for (int wire = 0; wire < 3; wire++) {
            boolean ok = true;
            for (int i = 1; i < gap && ok; i++) {
                int x = a.x() + sx * i + ox * wireSide(wire), z = a.z() + sz * i + oz * wireSide(wire), y = wireY(wire, i, gap);
                // Room round it too, so it doesn't brush a sign or a branch.
                ok = air(x, y, z) && air(x, y + 1, z) && (wire == 2 || air(x, y - 1, z));
            }
            if (ok) clear |= 1 << wire;
        }
        return clear;
    }

    /**
     * A concrete pole: the yellow-and-black band low down where cars pass, step bolts from above head height, a
     * transformer on every few, the crossarm with its insulators across the kerb, and the cap.
     */
    private void pole(Pole p, int n) {
        Direction out = p.out();
        boolean transformer = hash(p.x(), p.z(), 23) % 3 == 0;
        for (int y = STREET; y <= POLE_TOP; y++) {
            BlockState s;
            if (y == ARMS) s = StreetBlocks.UTILITY_POLE_ARM.getDefaultState().with(StreetBlocks.AXIS, out.getAxis());
            else if (y == POLE_TOP) s = StreetBlocks.UTILITY_POLE.getDefaultState().with(StreetBlocks.PART, StreetBlocks.Part.TOP);
            else if (transformer && y == ARMS - 2) s = StreetBlocks.POLE_TRANSFORMER.getDefaultState().with(StreetBlocks.FACING, out);
            else s = StreetBlocks.UTILITY_POLE.getDefaultState().with(StreetBlocks.PART, y == STREET ? StreetBlocks.Part.BASE : y == STREET + 1 ? StreetBlocks.Part.BAND : StreetBlocks.Part.BOLTS);
            put(p.x(), y, p.z(), s);
        }
        // A line off to the house or shop behind, from every other pole.
        if (hash(p.x(), p.z(), 11) % 2 == 0) serviceLine(p);
    }

    /** A wire from the pavement end of a pole's arm, across to the nearest wall, dropping a little on the way. */
    private void serviceLine(Pole p) {
        Direction out = p.out();
        int ox = out.getOffsetX(), oz = out.getOffsetZ();
        int reach = -1;
        for (int i = 2; i <= 7; i++) {
            int x = p.x() + ox * i, z = p.z() + oz * i;
            if (solid(x, ARMS - 1, z) || solid(x, ARMS - 2, z)) {
                reach = i;
                break;
            }
            if (!air(x, ARMS, z) || !air(x, ARMS - 1, z)) return;
        }
        if (reach < 3) return;
        // From the end of the crossarm down to the wall, a little lower if the wall's lower.
        double fall = solid(p.x() + ox * reach, ARMS - 1, p.z() + oz * reach) ? 0.9 : 1.6;
        int span = reach;
        for (int i = 2; i < reach; i++) layWire(p.x(), p.z(), ox, oz, i, t -> ARMS + ON_TOP - fall * Math.max(0, t - 1.375) / (span - 1.375));
    }

    /** The wires between two poles that have room, each hanging lower towards the middle. */
    private void wires(Pole a, Pole b, int clear) {
        Direction out = a.out();
        int ox = out.getOffsetX(), oz = out.getOffsetZ();
        int gap = Math.abs(a.x() - b.x()) + Math.abs(a.z() - b.z());
        int sx = Integer.signum(b.x() - a.x()), sz = Integer.signum(b.z() - a.z());
        for (int k = 0; k < 3; k++) {
            if ((clear & 1 << k) == 0) continue;
            int wire = k;
            // From insulator to insulator: the blocks the insulators stand over get half a length each.
            for (int i = 0; i <= gap; i++) layWire(a.x() + ox * wireSide(k), a.z() + oz * wireSide(k), sx, sz, i, t -> wireHeight(wire, Math.max(0, Math.min(gap, t)), gap));
        }
    }

    // ---------------------------------------------------------------- road furniture

    /** The main road's two kerbs run along z between these x, and the bus waits in its lane about here. */
    private static final int MAIN_ROAD_WEST = -656, MAIN_ROAD_EAST = -639, BUS_X = -653, BUS_Z = -128;

    /**
     * Curve mirrors and 止まれ signs on the corners where streets meet, a speed limit here and there along the kerbs,
     * a bus stop by the bus, and runs of white guardrail along the main road's kerbs. Returns how many of each.
     */
    private int[] roadFurniture() {
        int corners = 0, limits = 0, rails = 0, stops = 0;
        List<BlockPos> placed = new ArrayList<>();
        StreetBlocks.Setter set = (pos, state) -> put(pos.getX(), pos.getY(), pos.getZ(), state);
        // Corners: pavement with kerb on two sides and the junction across the diagonal.
        for (int x = X0 + 2; x < X1 - 2; x++) {
            for (int z = Z0 + 2; z < Z1 - 2; z++) {
                if (!free(x, z, BESIDE_THE_WAY) || !air(x, STREET + 2, z) || !air(x, STREET + 3, z)) continue;
                for (Direction d1 : Direction.Type.HORIZONTAL) {
                    Direction d2 = d1.rotateYClockwise();
                    int ax = d1.getOffsetX() + d2.getOffsetX(), az = d1.getOffsetZ() + d2.getOffsetZ();
                    if (kindAt(x + d1.getOffsetX(), z + d1.getOffsetZ()) != KERB || kindAt(x + d2.getOffsetX(), z + d2.getOffsetZ()) != KERB) continue;
                    if (kindAt(x + 2 * ax, z + 2 * az) != ROAD || kindAt(x + 3 * ax, z + 3 * az) != ROAD) continue;
                    if (crowded(placed, x, z, 14)) break;
                    // The mirror looks across the corner, between the two roads; the sign faces the traffic on one of them.
                    BlockPos foot = new BlockPos(x, STREET, z);
                    if (hash(x, z, 61) % 3 != 0) {
                        StreetBlocks.placeCurveMirror(set, foot, d2, true);
                        corners++;
                    } else {
                        StreetBlocks.placeSign(set, foot, StreetBlocks.Sign.STOP, hash(x, z, 62) % 2 == 0 ? d1 : d2);
                        stops++;
                    }
                    placed.add(foot);
                    break;
                }
            }
        }
        // Where the cars turn is a junction: the nearest free bit of pavement by the kerb looks across it.
        for (double[][] lane : com.kokuhaku.game.Traffic.lanes()) {
            for (int i = 1; i + 1 < lane.length; i++) {
                double cx = lane[i][0], cz = lane[i][1];
                BlockPos best = null;
                double bestDistance = Double.MAX_VALUE;
                for (int x = (int) Math.floor(cx) - 8; x <= cx + 8; x++) {
                    for (int z = (int) Math.floor(cz) - 8; z <= cz + 8; z++) {
                        if (!inside(x, z) || !free(x, z, BESIDE_THE_WAY) || !air(x, STREET + 2, z) || !air(x, STREET + 3, z)) continue;
                        boolean byKerb = false;
                        for (Direction d : Direction.Type.HORIZONTAL) byKerb |= kindAt(x + d.getOffsetX(), z + d.getOffsetZ()) == KERB;
                        double distance = (x + 0.5 - cx) * (x + 0.5 - cx) + (z + 0.5 - cz) * (z + 0.5 - cz);
                        if (byKerb && distance >= 9 && distance < bestDistance) {
                            best = new BlockPos(x, STREET, z);
                            bestDistance = distance;
                        }
                    }
                }
                if (best == null || crowded(placed, best.getX(), best.getZ(), 10)) continue;
                // Which of the eight ways points at the corner: one of the four, or between one and the next anticlockwise.
                double angle = Math.toDegrees(Math.atan2(cz - best.getZ() - 0.5, cx - best.getX() - 0.5));
                int octant = Math.floorMod((int) Math.round(angle / 45), 8);
                Direction facing = switch (octant) {
                    case 0, 7 -> Direction.EAST;
                    case 1, 2 -> Direction.SOUTH;
                    case 3, 4 -> Direction.WEST;
                    default -> Direction.NORTH;
                };
                // The odd ones are diagonals: an angled mirror looks between its facing and the next way anticlockwise,
                // so south-east is south angled, and so on round.
                if ((corners + stops) % 3 == 2) {
                    // Every third gets a 止まれ instead, facing back up the road at whoever's coming to the junction.
                    StreetBlocks.placeSign(set, best, StreetBlocks.Sign.STOP, facing.getOpposite());
                    stops++;
                } else {
                    StreetBlocks.placeCurveMirror(set, best, facing, octant % 2 == 1);
                    corners++;
                }
                placed.add(best);
            }
        }
        // Speed limits: on the pavement at the kerb, facing along the street, one to a stretch of town.
        java.util.Set<Long> stretches = new java.util.HashSet<>();
        for (int x = X0 + 1; x < X1 - 1; x++) {
            for (int z = Z0 + 1; z < Z1 - 1; z++) {
                if (hash(x, z, 63) % 5 != 0 || !free(x, z, BESIDE_THE_WAY) || !air(x, STREET + 2, z) || !air(x, STREET + 3, z)) continue;
                long stretch = (long) Math.floorDiv(x, 56) << 32 | (Math.floorDiv(z, 56) & 0xffffffffL);
                if (stretches.contains(stretch) || crowded(placed, x, z, 8)) continue;
                for (Direction out : Direction.Type.HORIZONTAL) {
                    if (kindAt(x + out.getOffsetX(), z + out.getOffsetZ()) != KERB || kindAt(x + 2 * out.getOffsetX(), z + 2 * out.getOffsetZ()) != ROAD) continue;
                    if (kindAt(x - out.getOffsetX(), z - out.getOffsetZ()) == KERB) continue;
                    // Facing the traffic on this side, which keeps left: it comes from the right as you look at the road.
                    StreetBlocks.placeSign(set, new BlockPos(x, STREET, z), StreetBlocks.Sign.SPEED_LIMIT, out.rotateYClockwise());
                    stretches.add(stretch);
                    placed.add(new BlockPos(x, STREET, z));
                    limits++;
                    break;
                }
            }
        }
        // The bus stop: the nearest free bit of pavement at the kerb by where the bus waits.
        BlockPos stop = null;
        Direction stopFacing = null;
        for (int r = 0; r <= 16 && stop == null; r++) {
            for (int x = BUS_X - r; x <= BUS_X + r && stop == null; x++) {
                for (int z = BUS_Z - r; z <= BUS_Z + r && stop == null; z++) {
                    // Only a thin pole: it can stand a little nearer where people walk than most things.
                    if (!inside(x, z) || !standable(x, z) || keepClear[at(x, z)] || taken[at(x, z)] || way[at(x, z)] < 0.6) continue;
                    if (!air(x, STREET, z) || !air(x, STREET + 1, z) || !air(x, STREET + 2, z)) continue;
                    for (Direction out : Direction.Type.HORIZONTAL) {
                        if (kindAt(x + out.getOffsetX(), z + out.getOffsetZ()) == KERB) {
                            stop = new BlockPos(x, STREET, z);
                            stopFacing = out;
                            break;
                        }
                    }
                }
            }
        }
        if (stop != null) {
            StreetBlocks.placeBusStop(set, stop, stopFacing);
            stops++;
        }
        // Guardrail along the main road's kerbs, a few blocks at a time, never where the kerb's wanted.
        for (int x = MAIN_ROAD_WEST; x <= MAIN_ROAD_EAST; x++) {
            int run = 0;
            for (int z = Z0 + 1; z < Z1 - 1; z++) {
                boolean ok = railFits(x, z) && Math.floorMod(z, 13) < 7;
                if (ok) run++;
                // Lay a run once it ends, if it came to four or more.
                if (!ok || z == Z1 - 2) {
                    int end = ok ? z : z - 1;
                    if (run >= 4) {
                        StreetBlocks.placeGuardrail(set, new BlockPos(x, STREET, end - run + 1), new BlockPos(x, STREET, end));
                        if (rails == 0) com.kokuhaku.Kokuhaku.LOG.info("First guardrail at {} {}", x, end);
                        rails += run;
                    }
                    run = 0;
                }
            }
        }
        if (!placed.isEmpty()) com.kokuhaku.Kokuhaku.LOG.info("Road furniture at {}{}", placed.subList(0, Math.min(6, placed.size())), stop == null ? "" : ", bus stop " + stop.toShortString());
        return new int[]{corners, stops, limits, rails};
    }

    private static boolean crowded(List<BlockPos> placed, int x, int z, int room) {
        for (BlockPos p : placed) if (Math.abs(p.getX() - x) < room && Math.abs(p.getZ() - z) < room) return true;
        return false;
    }

    /** A kerb of the main road along z, between it and the pavement, with nothing on it or near it that needs the way. */
    private boolean railFits(int x, int z) {
        if (kindAt(x, z) != KERB || keepClear[at(x, z)] || taken[at(x, z)] || !air(x, STREET, z) || !air(x, STREET + 1, z)) return false;
        boolean roadSide = kindAt(x - 1, z) == ROAD || kindAt(x + 1, z) == ROAD, paveSide = pavement(x - 1, z) || pavement(x + 1, z);
        if (!roadSide || !paveSide || way[at(x, z)] < 1.5) return false;
        for (int dz = -2; dz <= 2; dz++) if (inside(x, z + dz) && keepClear[at(x, z + dz)]) return false;
        for (double[][] lane : com.kokuhaku.game.Traffic.lanes()) {
            for (int i = 0; i + 1 < lane.length; i++) {
                if (segmentDistance(x + 0.5, z + 0.5, lane[i][0], lane[i][1], lane[i + 1][0], lane[i + 1][1]) < 1.6) return false;
            }
        }
        return true;
    }

    // ---------------------------------------------------------------- street trees

    /**
     * Trees along the kerbs in their own pits in the pavement, in the row the street lamps stand in: mostly cherries,
     * some plain green ones, lifted high enough that everyone walks under them.
     */
    private int streetTrees() {
        int count = 0;
        List<BlockPos> placed = new ArrayList<>();
        for (int x = X0 + 2; x < X1 - 2; x++) {
            for (int z = Z0 + 2; z < Z1 - 2; z++) {
                if (kindAt(x, z) != PAVE || ground[at(x, z)] != SURFACE || hash(x, z, 101) % 3 != 0) continue;
                // Beside the kerb, with the road beyond it.
                Direction toRoad = null;
                for (Direction d : Direction.Type.HORIZONTAL) {
                    if (kindAt(x + d.getOffsetX(), z + d.getOffsetZ()) == KERB && kindAt(x + 2 * d.getOffsetX(), z + 2 * d.getOffsetZ()) == ROAD) toRoad = d;
                }
                if (toRoad == null || !free(x, z, BESIDE_THE_WAY)) continue;
                boolean near = false;
                for (BlockPos p : placed) near |= Math.abs(p.getX() - x) + Math.abs(p.getZ() - z) < 11;
                if (near || !treeFits(x, z)) continue;
                boolean cherry = patches.sample(x / 60.0 + 20, z / 60.0) > -0.35;
                tree(x, z, cherry);
                placed.add(new BlockPos(x, STREET, z));
                count++;
            }
        }
        return count;
    }

    /** Room for a trunk and its crown, and nothing like a lamp, a pole or a sign nearby. */
    private boolean treeFits(int x, int z) {
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                int ox = x + dx, oz = z + dz;
                if (!inside(ox, oz) || keepClear[at(ox, oz)] && Math.abs(dx) <= 1 && Math.abs(dz) <= 1) return false;
                for (int y = STREET; y <= STREET + 7; y++) {
                    BlockState s = state(ox, y, oz);
                    if (s.isOf(Blocks.JACK_O_LANTERN) || s.isOf(Blocks.BARRIER) || s.isOf(Blocks.DIORITE_WALL) || StreetBlocks.isStreetFurniture(s) || s.isOf(Blocks.POLISHED_BLACKSTONE_WALL)) return false;
                    if (Math.abs(dx) <= 2 && Math.abs(dz) <= 2 && y >= STREET + 3 && !s.isAir()) return false;
                }
            }
        }
        for (int y = STREET; y < STREET + 3; y++) if (!air(x, y, z)) return false;
        return true;
    }

    private void tree(int x, int z, boolean cherry) {
        BlockState log = (cherry ? Blocks.CHERRY_LOG : Blocks.OAK_LOG).getDefaultState();
        BlockState leaves = (cherry ? Blocks.CHERRY_LEAVES : Blocks.OAK_LEAVES).getDefaultState().with(Properties.PERSISTENT, true);
        world.setBlockState(new BlockPos(x, SURFACE, z), Blocks.COARSE_DIRT.getDefaultState(), FLAGS);
        int top = STREET + 4 + hash(x, z, 102) % 2;
        for (int y = STREET; y < top; y++) put(x, y, z, log);
        for (int y = top - 1; y <= top + 1; y++) {
            int r = y == top + 1 ? 1 : 2;
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (dx == 0 && dz == 0 && y < top) continue;
                    // Rounded off: no corners, and a ragged edge.
                    if (Math.abs(dx) == r && Math.abs(dz) == r) continue;
                    if (r == 2 && (Math.abs(dx) == 2 || Math.abs(dz) == 2) && hash(x + dx, z + dz, 103 + y) % 3 == 0) continue;
                    // Kept off the road, so nothing tall going by brushes it.
                    if (kindAt(x + dx, z + dz) == ROAD) continue;
                    BlockPos at = new BlockPos(x + dx, y, z + dz);
                    if (world.getBlockState(at).isAir()) world.setBlockState(at, leaves, FLAGS);
                }
            }
        }
    }

    // ---------------------------------------------------------------- against the walls

    /** The way out from a wall: the direction from the wall into the open, or null if this isn't beside a wall. */
    private Direction awayFromWall(int x, int z) {
        for (Direction d : Direction.Type.HORIZONTAL) {
            if (wall(x - d.getOffsetX(), z - d.getOffsetZ()) && standable(x + d.getOffsetX(), z + d.getOffsetZ())) return d;
        }
        return null;
    }

    /**
     * Two drinks machines side by side with their backs to a shop wall (now and then one of them sells cigarettes),
     * and the can and bottle bins beside them, here and there round the town. They work like the town's own machines.
     */
    private int vendingMachines() {
        List<BlockPos> placed = new ArrayList<>();
        int count = 0;
        for (int x = X0 + 1; x < X1 - 1; x++) {
            for (int z = Z0 + 1; z < Z1 - 1; z++) {
                if (kindAt(x, z) != PAVE || hash(x, z, 21) % 9 != 0) continue;
                Direction out = awayFromWall(x, z);
                if (out == null) continue;
                Direction side = out.rotateYClockwise();
                int x2 = x + side.getOffsetX(), z2 = z + side.getOffsetZ();
                if (!free(x, z, BESIDE_THE_WAY) || !free(x2, z2, BESIDE_THE_WAY)) continue;
                if (!wall(x2 - out.getOffsetX(), z2 - out.getOffsetZ()) || !standable(x2 + out.getOffsetX(), z2 + out.getOffsetZ())) continue;
                boolean near = false;
                for (BlockPos p : placed) near |= Math.abs(p.getX() - x) + Math.abs(p.getZ() - z) < 40;
                if (near) continue;
                // Two machines in different liveries, and the bins for the empties beside them if there's room.
                Block first = com.kokuhaku.block.MachineBlocks.drinkFor(x, z), second = com.kokuhaku.block.MachineBlocks.drinkFor(x2, z2);
                if (second == first) second = com.kokuhaku.block.MachineBlocks.DRINKS.get((com.kokuhaku.block.MachineBlocks.DRINKS.indexOf(first) + 1) % com.kokuhaku.block.MachineBlocks.DRINKS.size());
                machine(x, z, first, out);
                machine(x2, z2, hash(x, z, 22) % 7 == 0 ? com.kokuhaku.block.MachineBlocks.CIGARETTE : second, out);
                int x3 = x2 + side.getOffsetX(), z3 = z2 + side.getOffsetZ();
                if (free(x3, z3, BESIDE_THE_WAY) && wall(x3 - out.getOffsetX(), z3 - out.getOffsetZ())) {
                    put(x3, STREET, z3, com.kokuhaku.block.MachineBlocks.facing(com.kokuhaku.block.MachineBlocks.RECYCLE_BIN, out));
                    count++;
                }
                placed.add(new BlockPos(x, STREET, z));
                count += 2;
            }
        }
        return count;
    }

    /** One of the modelled machines, both halves, its back to the wall. */
    private void machine(int x, int z, Block block, Direction out) {
        BlockState base = com.kokuhaku.block.MachineBlocks.facing(block, out);
        put(x, STREET, z, base);
        put(x, STREET + 1, z, com.kokuhaku.block.MachineBlocks.top(out, base.getLuminance() > 0));
    }

    /**
     * Bicycles parked nose to the wall: rows of them by the station, the shops and the school, and one or two by
     * the houses.
     */
    private int bicycles() {
        int count = 0;
        for (int x = X0 + 1; x < X1 - 1; x++) {
            for (int z = Z0 + 1; z < Z1 - 1; z++) {
                if (!standable(x, z)) continue;
                boolean byShops = busy(x, z, 30);
                if (hash(x, z, 31) % (byShops ? 8 : 45) != 0) continue;
                Direction out = awayFromWall(x, z);
                if (out == null) continue;
                Direction along = out.rotateYClockwise();
                int length = byShops ? 3 + hash(x, z, 32) % 4 : 1 + hash(x, z, 32) % 2;
                int n = 0;
                for (int i = 0; i < length; i++) {
                    int bx = x + along.getOffsetX() * i, bz = z + along.getOffsetZ() * i;
                    if (!free(bx, bz, BESIDE_THE_WAY) || !wall(bx - out.getOffsetX(), bz - out.getOffsetZ()) || !standable(bx + out.getOffsetX(), bz + out.getOffsetZ())) break;
                    // Nose to the wall: the model runs across the way the gate faces.
                    Direction facing = hash(bx, bz, 33) % 2 == 0 ? along : along.getOpposite();
                    put(bx, STREET, bz, Blocks.BIRCH_FENCE_GATE.getDefaultState().with(Properties.HORIZONTAL_FACING, facing));
                    n++;
                }
                count += n;
            }
        }
        return count;
    }

    private static final BlockState[] POTS = {Blocks.POTTED_FERN.getDefaultState(), Blocks.POTTED_AZALEA_BUSH.getDefaultState(), Blocks.POTTED_FLOWERING_AZALEA_BUSH.getDefaultState(),
            Blocks.POTTED_RED_TULIP.getDefaultState(), Blocks.POTTED_PINK_TULIP.getDefaultState(), Blocks.POTTED_OXEYE_DAISY.getDefaultState(), Blocks.POTTED_BAMBOO.getDefaultState(),
            Blocks.POTTED_SPRUCE_SAPLING.getDefaultState(), Blocks.POTTED_CORNFLOWER.getDefaultState()};

    /**
     * Either side of a front door, a little way off it, the things people keep there: a cluster of pots, a wooden
     * planter, a potted sapling, a clipped shrub. The door itself and the step in front of it stay clear.
     */
    private int doorsteps() {
        int count = 0;
        for (BlockPos d : doors) {
            if (d.getY() != STREET && d.getY() != STREET + 1) continue;
            BlockState door = state(d.getX(), d.getY(), d.getZ());
            if (!(door.getBlock() instanceof DoorBlock)) continue;
            Direction facing = door.get(DoorBlock.FACING);
            for (Direction out : new Direction[]{facing, facing.getOpposite()}) {
                if (!outdoors(d, out)) continue;
                int fx = d.getX() + out.getOffsetX(), fz = d.getZ() + out.getOffsetZ();
                for (Direction side : new Direction[]{out.rotateYClockwise(), out.rotateYCounterclockwise()}) {
                    int style = hash(d.getX(), d.getZ(), 41 + side.ordinal()) % 6;
                    if (style == 5) continue;
                    for (int i = 0; i < 3; i++) {
                        int px = fx + side.getOffsetX() * (2 + i), pz = fz + side.getOffsetZ() * (2 + i);
                        if (!inside(px, pz) || taken[at(px, pz)] || way[at(px, pz)] < 0.6) break;
                        byte k = kind[at(px, pz)];
                        int y = d.getY();
                        if (k == ROAD || k == KERB || !solid(px, y - 1, pz) || !air(px, y, pz) || !air(px, y + 1, pz)) break;
                        if (!solid(px - out.getOffsetX(), y, pz - out.getOffsetZ()) || !solid(px - out.getOffsetX(), y + 1, pz - out.getOffsetZ())) break;
                        if (nearOtherDoor(px, pz, d)) break;
                        BlockState thing = switch (style) {
                            case 0 -> i == 0 ? Blocks.COMPOSTER.getDefaultState().with(Properties.LEVEL_8, 7) : POTS[hash(px, pz, 43) % POTS.length];
                            case 1 -> i == 0 ? Blocks.TURTLE_EGG.getDefaultState().with(Properties.EGGS, 2) : POTS[hash(px, pz, 43) % POTS.length];
                            case 2 -> Blocks.SEA_PICKLE.getDefaultState().with(Properties.PICKLES, 2 + hash(px, pz, 44) % 3).with(Properties.WATERLOGGED, false);
                            default -> POTS[hash(px, pz, 43) % POTS.length];
                        };
                        if (style == 4 && i == 2) break;
                        put(px, y, pz, thing);
                        count++;
                    }
                }
            }
        }
        return count;
    }

    /** Whether going this way from a door gets you out under the sky within a few steps. */
    private boolean outdoors(BlockPos door, Direction way) {
        for (int i = 1; i <= 5; i++) {
            BlockPos at = door.offset(way, i);
            if (!air(at.getX(), at.getY(), at.getZ())) return false;
            if (world.isSkyVisible(at)) return true;
        }
        return false;
    }

    /** Another door that isn't this one within two blocks. */
    private boolean nearOtherDoor(int x, int z, BlockPos mine) {
        for (BlockPos d : doors) {
            if (d.equals(mine)) continue;
            if (Math.abs(d.getX() - x) <= 2 && Math.abs(d.getZ() - z) <= 2) return true;
        }
        return false;
    }

    /**
     * Along the walls between the doors: air conditioners on brackets up out of reach, now and then a pair stacked,
     * and shrubs clipped into clumps at the foot of the wall.
     */
    private int walls() {
        int count = 0;
        for (int x = X0 + 1; x < X1 - 1; x++) {
            for (int z = Z0 + 1; z < Z1 - 1; z++) {
                if (!standable(x, z) || keepClear[at(x, z)]) continue;
                Direction out = awayFromWall(x, z);
                if (out == null) continue;
                int wx = x - out.getOffsetX(), wz = z - out.getOffsetZ();
                int roll = hash(x, z, 51) % 100;
                if (roll < 4) {
                    // Up on the wall, over everyone's heads.
                    int y = STREET + 3 + hash(x, z, 52) % 2;
                    if (!solid(wx, y, wz) || !air(x, y, z) || !air(x, y - 1, z) || !air(x, y + 1, z)) continue;
                    world.setBlockState(new BlockPos(x, y, z), Blocks.PISTON.getDefaultState().with(Properties.FACING, Direction.UP), FLAGS);
                    count++;
                    if (roll == 0 && solid(wx, y + 2, wz) && air(x, y + 2, z) && air(x, y + 3, z)) {
                        world.setBlockState(new BlockPos(x, y + 2, z), Blocks.PISTON.getDefaultState().with(Properties.FACING, Direction.UP), FLAGS);
                        count++;
                    }
                } else if (roll < 9 && free(x, z, BESIDE_THE_WAY) && patches.sample(x / 9.0, z / 9.0) > 0.1) {
                    put(x, STREET, z, Blocks.SEA_PICKLE.getDefaultState().with(Properties.PICKLES, 1 + hash(x, z, 53) % 4).with(Properties.WATERLOGGED, false));
                    count++;
                }
            }
        }
        return count;
    }

    /** The busy parts of town: the station, the shops, the school gate, the park, the shopping streets. */
    private static final int[][] BUSY = {{-693, -72}, {-700, -120}, {-626, -83}, {-526, -124}, {-680, -140}, {-735, -95}, {-700, -200}, {-760, -120}};

    private static boolean busy(int x, int z, int within) {
        for (int[] b : BUSY) if (Math.abs(b[0] - x) + Math.abs(b[1] - z) < within) return true;
        return false;
    }

    /** Shop banners' colours, as base, then a pattern and its colour: red on white, white on indigo, and so on. */
    private static final String[][] NOBORI = {{"white", "bo", "14", "ms", "14"}, {"blue", "bo", "0", "cs", "0"}, {"red", "bo", "0", "ts", "4"},
            {"yellow", "bo", "14", "ms", "14"}, {"green", "bo", "0", "bs", "0"}, {"white", "ts", "11", "bs", "11"}};

    /**
     * By the shops, the tall banners they stand out on the pavement (nobori), in twos and threes along the shop
     * front, and here and there a red post box. Banners have nothing to walk into.
     */
    private int shopfronts() {
        int count = 0;
        List<BlockPos> boxes = new ArrayList<>();
        for (int x = X0 + 1; x < X1 - 1; x++) {
            for (int z = Z0 + 1; z < Z1 - 1; z++) {
                if (kindAt(x, z) != PAVE || !busy(x, z, 45)) continue;
                Direction out = awayFromWall(x, z);
                if (out == null) continue;
                int roll = hash(x, z, 91) % 60;
                if (roll == 0 && free(x, z, BESIDE_THE_WAY)) {
                    boolean near = false;
                    for (BlockPos b : boxes) near |= Math.abs(b.getX() - x) + Math.abs(b.getZ() - z) < 35;
                    if (near) continue;
                    put(x, STREET, z, com.kokuhaku.block.MachineBlocks.facing(com.kokuhaku.block.MachineBlocks.POST_BOX, out));
                    boxes.add(new BlockPos(x, STREET, z));
                    count++;
                    // Every so often a green public phone beside it, against the same wall.
                    Direction along = out.rotateYClockwise();
                    int px = x + along.getOffsetX() * 2, pz = z + along.getOffsetZ() * 2;
                    if (hash(x, z, 93) % 3 == 0 && free(px, pz, BESIDE_THE_WAY) && wall(px - out.getOffsetX(), pz - out.getOffsetZ())) {
                        put(px, STREET, pz, com.kokuhaku.block.MachineBlocks.facing(com.kokuhaku.block.MachineBlocks.PUBLIC_PHONE, out));
                        count++;
                    }
                } else if (roll < 4) {
                    Direction along = out.rotateYClockwise();
                    String[] look = NOBORI[hash(x, z, 92) % NOBORI.length];
                    int n = 0;
                    for (int i = 0; i < 3; i++) {
                        int bx = x + along.getOffsetX() * i * 2, bz = z + along.getOffsetZ() * i * 2;
                        if (!free(bx, bz, 0.6) || !air(bx, STREET + 2, bz) || awayFromWall(bx, bz) != out) break;
                        banner(bx, bz, along, look);
                        n++;
                    }
                    count += n;
                }
            }
        }
        return count;
    }

    private void banner(int x, int z, Direction facing, String[] look) {
        Block block = net.minecraft.registry.Registries.BLOCK.get(new net.minecraft.util.Identifier(look[0] + "_banner"));
        BlockPos at = new BlockPos(x, STREET, z);
        put(x, STREET, z, block.getDefaultState().with(Properties.ROTATION, facing.getHorizontal() * 4));
        if (world.getBlockEntity(at) instanceof net.minecraft.block.entity.BannerBlockEntity banner) {
            net.minecraft.nbt.NbtCompound nbt = new net.minecraft.nbt.NbtCompound();
            net.minecraft.nbt.NbtList patterns = new net.minecraft.nbt.NbtList();
            for (int p = 1; p + 1 < look.length; p += 2) {
                net.minecraft.nbt.NbtCompound pattern = new net.minecraft.nbt.NbtCompound();
                pattern.putString("Pattern", look[p]);
                pattern.putInt("Color", Integer.parseInt(look[p + 1]));
                patterns.add(pattern);
            }
            nbt.put("Patterns", patterns);
            banner.readNbt(nbt);
            banner.markDirty();
            world.updateListeners(at, world.getBlockState(at), world.getBlockState(at), Block.NOTIFY_LISTENERS);
        }
    }

    // ---------------------------------------------------------------- underfoot

    /** Covers set flush into the pavement, at the middle of the walkway every so often. */
    private int manholes() {
        int count = 0;
        List<BlockPos> placed = new ArrayList<>();
        for (int x = X0 + 1; x < X1 - 1; x++) {
            for (int z = Z0 + 1; z < Z1 - 1; z++) {
                int i = at(x, z);
                if (kind[i] != PAVE || ground[i] != SURFACE || keepClear[i] || hash(x, z, 61) % 23 != 0) continue;
                if (!state(x, SURFACE, z).isOf(Blocks.BRICKS)) continue;
                boolean near = false;
                for (BlockPos p : placed) near |= Math.abs(p.getX() - x) + Math.abs(p.getZ() - z) < 18;
                if (near) continue;
                world.setBlockState(new BlockPos(x, SURFACE, z), Blocks.CHISELED_STONE_BRICKS.getDefaultState(), FLAGS);
                placed.add(new BlockPos(x, SURFACE, z));
                count++;
            }
        }
        return count;
    }

    // ---------------------------------------------------------------- roofs

    /** Roof colours, as slab, stairs and full block: blue tiles, green tin, dark timber, weathered grey, terracotta. */
    private static final Block[][] ROOFS = {
            {Blocks.STONE_BRICK_SLAB, Blocks.STONE_BRICK_STAIRS, Blocks.STONE_BRICKS},
            {Blocks.DARK_PRISMARINE_SLAB, Blocks.DARK_PRISMARINE_STAIRS, Blocks.DARK_PRISMARINE},
            {Blocks.NETHER_BRICK_SLAB, Blocks.NETHER_BRICK_STAIRS, Blocks.NETHER_BRICKS},
            {Blocks.ANDESITE_SLAB, Blocks.ANDESITE_STAIRS, Blocks.ANDESITE},
            {Blocks.BRICK_SLAB, Blocks.BRICK_STAIRS, Blocks.BRICKS}};

    private static int roofPart(BlockState s) {
        if (s.isOf(Blocks.COBBLESTONE_SLAB)) return 0;
        if (s.isOf(Blocks.COBBLESTONE_STAIRS)) return 1;
        if (s.isOf(Blocks.COBBLESTONE)) return 2;
        return -1;
    }

    /**
     * The map roofed nearly every house and shop in the same dark grey. Each roof, found as one connected stretch of
     * it, keeps that or gets a colour of its own, weathered back to grey in patches.
     */
    private int roofs() {
        boolean[] seen = new boolean[w * h];
        int recoloured = 0;
        java.util.ArrayDeque<int[]> queue = new java.util.ArrayDeque<>();
        for (int x = X0; x <= X1; x++) {
            for (int z = Z0; z <= Z1; z++) {
                int i = at(x, z);
                if (seen[i] || ground[i] < STREET + 4 || ground[i] > STREET + 24 || roofPart(state(x, ground[i], z)) < 0) continue;
                List<int[]> roof = new ArrayList<>();
                seen[i] = true;
                queue.add(new int[]{x, z});
                int minX = x, minZ = z;
                while (!queue.isEmpty()) {
                    int[] c = queue.poll();
                    roof.add(c);
                    minX = Math.min(minX, c[0]);
                    minZ = Math.min(minZ, c[1]);
                    for (Direction d : Direction.Type.HORIZONTAL) {
                        int nx = c[0] + d.getOffsetX(), nz = c[1] + d.getOffsetZ();
                        if (!inside(nx, nz)) continue;
                        int j = at(nx, nz);
                        if (seen[j] || Math.abs(ground[j] - ground[at(c[0], c[1])]) > 2 || ground[j] < STREET + 4) continue;
                        if (roofPart(state(nx, ground[j], nz)) < 0) continue;
                        seen[j] = true;
                        queue.add(new int[]{nx, nz});
                    }
                }
                if (roof.size() < 12 || roof.size() > 900) continue;
                int style = hash(minX, minZ, 81) % (ROOFS.length + 2);
                if (style >= ROOFS.length) continue;
                for (int[] c : roof) {
                    int y = ground[at(c[0], c[1])];
                    BlockState old = state(c[0], y, c[1]);
                    // Weathered: a patch here and there still the old grey.
                    if (hash(c[0], c[1], 82) % 16 == 0) continue;
                    world.setBlockState(new BlockPos(c[0], y, c[1]), like(old, ROOFS[style][roofPart(old)]), FLAGS);
                    recoloured++;
                }
            }
        }
        return recoloured;
    }

    /** This block in place of that one, the same way up and round. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static BlockState like(BlockState old, Block block) {
        BlockState s = block.getDefaultState();
        for (net.minecraft.state.property.Property p : old.getProperties()) {
            if (s.contains(p)) s = s.with(p, old.get(p));
        }
        return s;
    }

    // ---------------------------------------------------------------- shrines

    /**
     * A handful of the little roadside shrines every Japanese town has: a stone plinth, a dark wooden house for the
     * kami with a tiled roof, a lantern either side, offered greenery in front. On open grass a few steps off a path.
     */
    private int shrines() {
        int count = 0;
        List<BlockPos> placed = new ArrayList<>();
        for (int x = X0 + 3; x < X1 - 3; x++) {
            for (int z = Z0 + 3; z < Z1 - 3; z++) {
                int i = at(x, z);
                if (kind[i] != LAWN || way[i] < 1.8 || way[i] > 8 || hash(x, z, 71) % 3 != 0) continue;
                boolean near = false;
                for (BlockPos p : placed) near |= Math.abs(p.getX() - x) + Math.abs(p.getZ() - z) < 45;
                if (near || placed.size() >= 8) continue;
                // Facing the nearest walkway.
                Direction face = null;
                float best = way[i];
                for (Direction d : Direction.Type.HORIZONTAL) {
                    int j = at(x + d.getOffsetX() * 2, z + d.getOffsetZ() * 2);
                    if (way[j] < best) {
                        best = way[j];
                        face = d;
                    }
                }
                if (face == null) continue;
                int y = ground[i];
                boolean room = true;
                for (int dx = -1; dx <= 1 && room; dx++) {
                    for (int dz = -1; dz <= 1 && room; dz++) {
                        int j = at(x + dx, z + dz);
                        room = kind[j] == LAWN && ground[j] == y && !keepClear[j] && !taken[j] && air(x + dx, y + 1, z + dz) && air(x + dx, y + 2, z + dz) && air(x + dx, y + 3, z + dz);
                    }
                }
                if (!room) continue;
                Direction left = face.rotateYCounterclockwise();
                world.setBlockState(new BlockPos(x, y + 1, z), Blocks.POLISHED_ANDESITE.getDefaultState(), FLAGS);
                world.setBlockState(new BlockPos(x, y + 2, z), Blocks.DARK_OAK_PLANKS.getDefaultState(), FLAGS);
                world.setBlockState(new BlockPos(x, y + 3, z), Blocks.DARK_OAK_SLAB.getDefaultState(), FLAGS);
                world.setBlockState(new BlockPos(x + face.getOffsetX(), y + 1, z + face.getOffsetZ()), Blocks.SEA_PICKLE.getDefaultState().with(Properties.PICKLES, 2).with(Properties.WATERLOGGED, false), FLAGS);
                for (int s = -1; s <= 1; s += 2) {
                    int lx = x + face.getOffsetX() + left.getOffsetX() * s, lz = z + face.getOffsetZ() + left.getOffsetZ() * s;
                    world.setBlockState(new BlockPos(lx, y + 1, lz), Blocks.TORCH.getDefaultState(), FLAGS);
                }
                for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) taken[at(x + dx, z + dz)] = true;
                placed.add(new BlockPos(x, y, z));
                count++;
            }
        }
        return count;
    }
}
