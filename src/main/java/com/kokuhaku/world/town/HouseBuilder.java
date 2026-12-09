package com.kokuhaku.world.town;

import com.kokuhaku.block.HouseBlocks;
import com.kokuhaku.world.terrain.TownMask;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.DoorBlock;
import net.minecraft.block.SlabBlock;
import net.minecraft.block.StairsBlock;
import net.minecraft.block.enums.DoubleBlockHalf;
import net.minecraft.block.enums.SlabType;
import net.minecraft.registry.Registries;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Heightmap;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What the town's houses, flats and shops have on the outside of them, put up once when a run's town is built. The
 * map gives every building its walls, windows and roof and little else; this goes round them the way a street fills
 * up over the years.
 *
 * At every front door: a little roof over it, the family's nameplate with the intercom under it, a mailbox, and the
 * gas meter a few steps along the wall. A shop gets its signboard over the front, a striped awning or the box its
 * shutter rolls up into over the windows, and noren over the door if it's somewhere to eat. Along the walls: air
 * conditioners' outdoor units on the ground and up on brackets under the windows, drainpipes down the corners, sills
 * and flower boxes under the upper windows, grilles over the small ones on the ground floor, a satellite dish here and
 * there. Washing and futons out on the balconies. On the roofs, kawara ridge tiles along the top and a TV aerial; on
 * the flat roofs, the air conditioners and an aerial or two. A block of flats has its residents' mailboxes in the
 * entrance.
 *
 * Nothing moves a door, a floor, a bed or a wall. Almost all of it is flat on a wall with no collision; what's solid
 * (an air conditioner on the ground, a mailbox wall) keeps well clear of where anyone walks, and of every waypoint.
 */
final class HouseBuilder {
    private static final int X0 = Town.MIN_X - 24, X1 = Town.MAX_X + 24, Z0 = Town.MIN_Z - 24, Z1 = Town.MAX_Z + 24;
    private static final int SURFACE = 21, STREET = 22, TOP = STREET + 34;
    /** The festival field and the ski hut (built later), and the school and its grounds, which are another's. */
    private static final int[][] HANDS_OFF = {{-550, -118, -476, 0}, {-484, -228, -440, -184}, {-626, -140, -460, 22}, {-565, 22, -460, 120},
            {HospitalBuilder.WEST - 3, HospitalBuilder.NORTH - 3, HospitalBuilder.EAST + 3, HospitalBuilder.SOUTH + 3}};
    /** Clearance from the middle of a walkway for anything solid, in blocks. */
    private static final double CLEAR = 1.4;
    private static final int FLAGS = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;

    private final ServerWorld world;
    private final Town town;
    private final int w = X1 - X0 + 1, h = Z1 - Z0 + 1;
    private final boolean[] ours = new boolean[w * h];
    /** How far each column is from the nearest walkway at street level. */
    private final float[] way = new float[w * h];
    private final Set<Long> nodes = new HashSet<>();
    private final Set<Long> taken = new HashSet<>();
    /** Every door's lower half at street level or a step up, and which way is out. */
    private final Map<BlockPos, Direction> doors = new HashMap<>();
    private final BlockPos.Mutable cursor = new BlockPos.Mutable();
    private final int[] counts = new int[16];
    /** Where each shop's sign went, for the log. */
    private final List<String> signedAt = new ArrayList<>();
    private static final int PORCHES = 0, PLATES = 1, MAILBOXES = 2, METERS = 3, SIGNS = 4, AWNINGS = 5, NOREN = 6, AIRCON = 7, PIPES = 8,
            SILLS = 9, GRILLES = 10, DISHES = 11, LAUNDRY = 12, RIDGES = 13, AERIALS = 14, BANKS = 15;

    private HouseBuilder(ServerWorld world, Town town) {
        this.world = world;
        this.town = town;
    }

    static void build(ServerWorld world, Town town) {
        long started = System.currentTimeMillis();
        HouseBuilder b = new HouseBuilder(world, town);
        b.survey();
        Map<BlockPos, List<Town.Home>> front = b.frontDoors();
        b.entrances(front);
        b.shops(front.keySet());
        b.walls();
        b.balconies();
        b.roofs();
        int[] c = b.counts;
        com.kokuhaku.Kokuhaku.LOG.info("Houses dressed: {} door roofs, {} nameplates, {} mailboxes, {} gas meters, {} shop signs, {} awnings and shutter boxes, {} noren, "
                        + "{} air conditioners, {} drainpipes, {} sills and flower boxes, {} window grilles, {} satellite dishes, {} lots of washing, {} ridge tiles, "
                        + "{} aerials, {} mailbox walls, in {} ms",
                c[PORCHES], c[PLATES], c[MAILBOXES], c[METERS], c[SIGNS], c[AWNINGS], c[NOREN], c[AIRCON], c[PIPES], c[SILLS], c[GRILLES], c[DISHES], c[LAUNDRY],
                c[RIDGES], c[AERIALS], c[BANKS], System.currentTimeMillis() - started);
        com.kokuhaku.Kokuhaku.LOG.info("Shop signs at {}", b.signedAt);
    }

    // ---------------------------------------------------------------- the lie of the land

    private int at(int x, int z) {
        return (x - X0) * h + (z - Z0);
    }

    private boolean inside(int x, int z) {
        return x >= X0 && x <= X1 && z >= Z0 && z <= Z1;
    }

    private boolean mine(int x, int z) {
        return inside(x, z) && ours[at(x, z)];
    }

    private BlockState state(int x, int y, int z) {
        return world.getBlockState(cursor.set(x, y, z));
    }

    private boolean air(int x, int y, int z) {
        return state(x, y, z).isAir();
    }

    private static long key(int x, int y, int z) {
        return BlockPos.asLong(x, y, z);
    }

    /** Part of a building's wall: a solid opaque block that isn't glass or a hedge. */
    private boolean wall(int x, int y, int z) {
        BlockState s = state(x, y, z);
        if (!s.isOpaqueFullCube(world, cursor)) return false;
        String n = Registries.BLOCK.getId(s.getBlock()).getPath();
        return !n.contains("glass") && !n.contains("leaves") && !n.equals("grass_block") && !n.equals("dirt");
    }

    private boolean window(int x, int y, int z) {
        BlockState s = state(x, y, z);
        if (s.isOf(Blocks.IRON_BARS)) return false;
        return Registries.BLOCK.getId(s.getBlock()).getPath().contains("glass");
    }

    /** Free to put something in: air, and nothing of ours there yet. */
    private boolean free(int x, int y, int z) {
        return air(x, y, z) && !taken.contains(key(x, y, z));
    }

    /** Somewhere a waypoint is, or right above one: nothing solid goes there. */
    private boolean onAWay(int x, int y, int z) {
        return nodes.contains(key(x, y, z)) || nodes.contains(key(x, y - 1, z));
    }

    /** Whether going this way from a spot gets you out under the open sky within a few steps, through nothing. */
    private boolean outward(int x, int y, int z, Direction d) {
        for (int i = 0; i <= 4; i++) {
            int px = x + d.getOffsetX() * i, pz = z + d.getOffsetZ() * i;
            BlockState s = state(px, y, pz);
            if (!s.getCollisionShape(world, cursor).isEmpty() && !s.isAir()) return false;
            if (world.getTopY(Heightmap.Type.MOTION_BLOCKING, px, pz) <= y) return true;
        }
        return false;
    }

    /** A spot on the outside of a wall: air here, the wall behind it, and the open air out in front. */
    private boolean facade(int x, int y, int z, Direction out) {
        return free(x, y, z) && wall(x - out.getOffsetX(), y, z - out.getOffsetZ()) && outward(x, y, z, out);
    }

    private void put(int x, int y, int z, BlockState s, int what) {
        world.setBlockState(new BlockPos(x, y, z), s, FLAGS);
        taken.add(key(x, y, z));
        counts[what]++;
    }

    private static int hash(int x, int z, int salt) {
        return Streetscape.hash(x, z, salt);
    }

    private static int hash(int x, int y, int z, int salt) {
        return Streetscape.hash(x * 31 + y, z, salt);
    }

    private void survey() {
        TownMask mask = TownMask.current();
        java.util.Arrays.fill(way, 99f);
        for (int x = X0; x <= X1; x++) {
            for (int z = Z0; z <= Z1; z++) {
                boolean off = false;
                for (int[] b : HANDS_OFF) off |= x >= b[0] && x <= b[2] && z >= b[1] && z <= b[3];
                ours[at(x, z)] = !off && mask.kept(x >> 4, z >> 4);
            }
        }
        for (int n = 0; n < town.graph.size(); n++) {
            BlockPos p = town.graph.pos(n);
            nodes.add(key(p.getX(), p.getY(), p.getZ()));
        }
        for (int[] seg : Streetscape.walkways()) {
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
        for (int x = X0; x <= X1; x++) {
            for (int z = Z0; z <= Z1; z++) {
                if (!ours[at(x, z)]) continue;
                for (int y = STREET - 1; y <= STREET + 2; y++) {
                    BlockState s = state(x, y, z);
                    if (!(s.getBlock() instanceof DoorBlock) || s.get(DoorBlock.HALF) != DoubleBlockHalf.LOWER) continue;
                    Direction f = s.get(DoorBlock.FACING);
                    for (Direction out : new Direction[]{f, f.getOpposite()}) {
                        if (outward(x + out.getOffsetX(), y, z + out.getOffsetZ(), out) && !outward(x - out.getOffsetX(), y, z - out.getOffsetZ(), out.getOpposite())) {
                            doors.put(new BlockPos(x, y, z), out);
                            break;
                        }
                    }
                }
            }
        }
    }

    /** Within this many blocks of any door: nothing solid on the ground here. */
    private boolean byADoor(int x, int z, int reach) {
        for (BlockPos d : doors.keySet()) if (Math.abs(d.getX() - x) <= reach && Math.abs(d.getZ() - z) <= reach) return true;
        return false;
    }

    /** Somewhere on the ground for something solid: out of everyone's way, off every waypoint, clear of doors. */
    private boolean groundSpot(int x, int y, int z) {
        if (!mine(x, z) || way[at(x, z)] < CLEAR || onAWay(x, y, z) || onAWay(x, y + 1, z) || byADoor(x, z, 2)) return false;
        BlockState under = state(x, y - 1, z);
        return under.isSideSolidFullSquare(world, cursor, Direction.UP) && free(x, y, z) && air(x, y + 1, z);
    }

    // ---------------------------------------------------------------- front doors

    /** Each home's front door, the way RunManager finds it: the first door to the street on the way out from its bedroom. */
    private Map<BlockPos, List<Town.Home>> frontDoors() {
        Map<BlockPos, List<Town.Home>> out = new HashMap<>();
        int station;
        try {
            station = town.place("station");
        } catch (IllegalArgumentException e) {
            return out;
        }
        for (Town.Home home : town.homes) {
            BlockPos found = null;
            List<Integer> path = town.graph.path(home.inside(), station);
            search:
            for (int i = 1; path != null && i < path.size() && i < 30; i++) {
                Vec3d a = Vec3d.ofBottomCenter(town.graph.pos(path.get(i - 1))), b = Vec3d.ofBottomCenter(town.graph.pos(path.get(i)));
                int steps = (int) Math.ceil(a.distanceTo(b) * 2);
                for (int n = 0; n <= steps; n++) {
                    BlockPos p = BlockPos.ofFloored(a.lerp(b, n / (double) Math.max(1, steps)));
                    for (BlockPos near : BlockPos.iterate(p.add(-1, -1, -1), p.add(1, 1, 1))) {
                        if (doors.containsKey(near)) {
                            found = near.toImmutable();
                            break search;
                        }
                    }
                }
            }
            if (found != null) out.computeIfAbsent(found, k -> new ArrayList<>()).add(home);
        }
        return out;
    }

    /**
     * At a front door: a little roof over it, the nameplate and intercom on one side at shoulder height, the mailbox
     * on the other (or under the nameplate), and the gas meter low on the wall a few steps along. A door a few homes
     * share is the way into a block of flats: no family's name on that, but the residents' mailboxes inside it.
     */
    private void entrances(Map<BlockPos, List<Town.Home>> front) {
        int family = 0;
        List<BlockPos> sorted = new ArrayList<>(front.keySet());
        sorted.sort(java.util.Comparator.comparingLong(BlockPos::asLong));
        for (BlockPos door : sorted) {
            Direction out = doors.get(door);
            if (out == null || !mine(door.getX(), door.getZ())) continue;
            boolean flats = front.get(door).size() > 1;
            int x = door.getX() + out.getOffsetX(), y = door.getY(), z = door.getZ() + out.getOffsetZ();
            Direction side = out.rotateYClockwise();
            porch(door, out);
            // Which side has wall to fix things to, at shoulder height.
            Direction plateSide = null;
            int reach = 1;
            find:
            for (int k = 1; k <= 2; k++) {
                for (Direction s : hash(door.getX(), door.getZ(), 7) % 2 == 0 ? new Direction[]{side, side.getOpposite()} : new Direction[]{side.getOpposite(), side}) {
                    int px = x + s.getOffsetX() * k, pz = z + s.getOffsetZ() * k;
                    if (facade(px, y + 1, pz, out) && !doors.containsKey(new BlockPos(door.getX() + s.getOffsetX() * k, y, door.getZ() + s.getOffsetZ() * k))) {
                        plateSide = s;
                        reach = k;
                        break find;
                    }
                }
            }
            if (plateSide != null) {
                int px = x + plateSide.getOffsetX() * reach, pz = z + plateSide.getOffsetZ() * reach;
                if (flats) {
                    put(px, y + 1, pz, HouseBlocks.of(HouseBlocks.MAILBOX, out, 0), MAILBOXES);
                } else {
                    put(px, y + 1, pz, HouseBlocks.of(HouseBlocks.NAMEPLATE, out, (family++ * 5 + hash(door.getX(), door.getZ(), 9)) % 12), PLATES);
                }
                // The mailbox on the other side, or failing that a step further along under nothing.
                Direction other = plateSide.getOpposite();
                int mx = x + other.getOffsetX(), mz = z + other.getOffsetZ();
                if (!flats) {
                    if (facade(mx, y + 1, mz, out) && !doors.containsKey(new BlockPos(door.getX() + other.getOffsetX(), y, door.getZ() + other.getOffsetZ()))) {
                        put(mx, y + 1, mz, HouseBlocks.of(HouseBlocks.MAILBOX, out, hash(door.getX(), door.getZ(), 11) % 2), MAILBOXES);
                    } else {
                        int fx = px + plateSide.getOffsetX(), fz = pz + plateSide.getOffsetZ();
                        if (facade(fx, y + 1, fz, out)) put(fx, y + 1, fz, HouseBlocks.of(HouseBlocks.MAILBOX, out, hash(door.getX(), door.getZ(), 11) % 2), MAILBOXES);
                    }
                }
            }
            // The gas meter, low down, a couple of steps along the wall.
            for (int k = 2; k <= 4; k++) {
                Direction s = hash(door.getX(), door.getZ(), 13) % 2 == 0 ? side : side.getOpposite();
                int gx = x + s.getOffsetX() * k, gz = z + s.getOffsetZ() * k;
                if (facade(gx, y, gz, out) && wall(gx - out.getOffsetX(), y + 1, gz - out.getOffsetZ())) {
                    put(gx, y, gz, HouseBlocks.of(HouseBlocks.GAS_METER, out, 0), METERS);
                    break;
                }
            }
            if (flats) mailWall(door, out);
        }
    }

    /** Over a door, the door's width and a block either side: a concrete hood, or a little tiled roof. */
    private void porch(BlockPos door, Direction out) {
        int y = door.getY() + 2;
        int x = door.getX() + out.getOffsetX(), z = door.getZ() + out.getOffsetZ();
        if (!facade(x, y, z, out) || !air(x, y - 1, z)) return;
        int style = hash(door.getX(), door.getZ(), 17) % 3 == 0 ? 1 : 0;
        Direction side = out.rotateYClockwise();
        for (int s = -1; s <= 1; s++) {
            int px = x + side.getOffsetX() * s, pz = z + side.getOffsetZ() * s;
            if (s != 0 && (!facade(px, y, pz, out) || !air(px, y - 1, pz))) continue;
            put(px, y, pz, HouseBlocks.of(HouseBlocks.PORCH_ROOF, out, style), PORCHES);
        }
    }

    /** Inside the shared entrance of a block of flats, by the door, a wall of the residents' mailboxes. */
    private void mailWall(BlockPos door, Direction out) {
        Direction in = out.getOpposite(), side = out.rotateYClockwise();
        int y = door.getY();
        for (int depth = 1; depth <= 3; depth++) {
            for (int s : new int[]{1, -1, 2, -2}) {
                int x = door.getX() + in.getOffsetX() * depth + side.getOffsetX() * s, z = door.getZ() + in.getOffsetZ() * depth + side.getOffsetZ() * s;
                // Its back to a side wall, facing across the hall.
                Direction face = s > 0 ? side.getOpposite() : side;
                if (!free(x, y, z) || !air(x, y + 1, z) || onAWay(x, y, z) || onAWay(x, y + 1, z)) continue;
                if (!wall(x - face.getOffsetX(), y, z - face.getOffsetZ()) || !wall(x - face.getOffsetX(), y + 1, z - face.getOffsetZ())) continue;
                // Room in front of it to stand and open one.
                if (!air(x + face.getOffsetX(), y, z + face.getOffsetZ()) || !air(x + face.getOffsetX(), y + 1, z + face.getOffsetZ())) continue;
                if (!state(x, y - 1, z).isSideSolidFullSquare(world, cursor, Direction.UP)) continue;
                put(x, y, z, HouseBlocks.of(HouseBlocks.MAIL_BANK, face, 0), BANKS);
                if (free(x, y + 1, z)) put(x, y + 1, z, HouseBlocks.of(HouseBlocks.MAIL_BANK, face, 1), BANKS);
                return;
            }
        }
    }

    // ---------------------------------------------------------------- shops

    /** Where the shops are, and which is which, where the town already says so. */
    private static final int[][] KNOWN_SHOPS = {{-702, -124, HouseBlocks.RAMEN}, {-692, -66, HouseBlocks.SOBA}, {-696, -72, HouseBlocks.MART}};
    /** The busy parts of town, where a run of windows at street level is a shop front. */
    private static final int[][] BUSY = {{-693, -72}, {-700, -120}, {-680, -140}, {-735, -95}, {-700, -200}, {-760, -120}, {-720, -150}, {-690, -100}};

    private static boolean busy(int x, int z, int within) {
        for (int[] b : BUSY) if (Math.abs(b[0] - x) + Math.abs(b[1] - z) < within) return true;
        return false;
    }

    private record Front(int x0, int z0, int x1, int z1, int y, Direction out, int top) {
        int length() {
            return Math.abs(x1 - x0) + Math.abs(z1 - z0) + 1;
        }

        int midX() {
            return (x0 + x1) / 2;
        }

        int midZ() {
            return (z0 + z1) / 2;
        }
    }

    /**
     * A shop front is a run of three or more windows (and the shop's door) along a wall at street level. Over it, the
     * shop's sign; over the windows an awning, or the box its shutter rolls up into; and over the door, if it's
     * somewhere to eat, noren.
     */
    private void shops(Set<BlockPos> homeDoors) {
        List<Front> fronts = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        for (int x = X0 + 1; x < X1; x++) {
            for (int z = Z0 + 1; z < Z1; z++) {
                if (!mine(x, z)) continue;
                for (Direction out : Direction.Type.HORIZONTAL) {
                    // Glass at eye height in the wall, with the street in front of it.
                    int wx = x - out.getOffsetX(), wz = z - out.getOffsetZ();
                    if (!window(wx, STREET + 1, wz) || !air(x, STREET + 1, z) || !outward(x, STREET + 1, z, out)) continue;
                    if (seen.contains(key(wx, out.ordinal(), wz))) continue;
                    // Run along the wall both ways, through windows and doors.
                    Direction along = out.rotateYClockwise();
                    int lo = 0, hi = 0;
                    while (lo > -16 && shopfrontCell(wx + along.getOffsetX() * (lo - 1), wz + along.getOffsetZ() * (lo - 1), out)) lo--;
                    while (hi < 16 && shopfrontCell(wx + along.getOffsetX() * (hi + 1), wz + along.getOffsetZ() * (hi + 1), out)) hi++;
                    for (int i = lo; i <= hi; i++) seen.add(key(wx + along.getOffsetX() * i, out.ordinal(), wz + along.getOffsetZ() * i));
                    int glass = 0, top = STREET + 1;
                    for (int i = lo; i <= hi; i++) {
                        int cx = wx + along.getOffsetX() * i, cz = wz + along.getOffsetZ() * i;
                        if (window(cx, STREET + 1, cz)) glass++;
                        for (int y = STREET + 1; y <= STREET + 4; y++) if (window(cx, y, cz) || state(cx, y, cz).getBlock() instanceof DoorBlock) top = Math.max(top, y);
                    }
                    if (glass < 3 && !(glass >= 2 && busy(x, z, 45))) continue;
                    fronts.add(new Front(wx + along.getOffsetX() * lo, wz + along.getOffsetZ() * lo, wx + along.getOffsetX() * hi, wz + along.getOffsetZ() * hi, STREET, out, top));
                }
            }
        }
        fronts.sort(java.util.Comparator.comparingInt((Front f) -> f.x0() * 1000 + f.z0()));
        boolean[] used = new boolean[HouseBlocks.SHOPS];
        int next = 0;
        for (Front f : fronts) {
            int shop = -1;
            for (int[] k : KNOWN_SHOPS) {
                if (Math.abs(k[0] - f.midX()) + Math.abs(k[1] - f.midZ()) <= Math.max(4, f.length() / 2 + 2)) shop = k[2];
            }
            if (shop < 0) {
                for (int tries = 0; tries < HouseBlocks.SHOPS; tries++) {
                    int c = (next + tries * 7 + hash(f.x0(), f.z0(), 21)) % HouseBlocks.SHOPS;
                    if (!used[c] && c != HouseBlocks.MART && c != HouseBlocks.RAMEN && c != HouseBlocks.SOBA) {
                        shop = c;
                        break;
                    }
                }
                next++;
            }
            if (shop < 0) continue;
            if (shopFront(f, shop, homeDoors)) used[shop] = true;
        }
        knownShops(homeDoors);
    }

    /**
     * The ramen and soba places already have their menu boards up, but no glass front for the search above to find, so
     * their signs go up by hand: {x, y, z of the middle, which way it faces (horizontal index), shop, noren}.
     */
    private static final int[][] HUNG = {{-700, 25, -124, 2, HouseBlocks.RAMEN, HouseBlocks.NOREN_RAMEN},
            {-692, 25, -66, 3, HouseBlocks.SOBA, HouseBlocks.NOREN_SOBA}};

    private void knownShops(Set<BlockPos> homeDoors) {
        for (int[] h : HUNG) {
            Direction out = Direction.fromHorizontal(h[3]), along = out.rotateYClockwise();
            boolean ok = true;
            for (int i = -1; i <= 1 && ok; i++) {
                int x = h[0] + along.getOffsetX() * i, z = h[2] + along.getOffsetZ() * i;
                ok = free(x, h[1], z) && wall(x - out.getOffsetX(), h[1], z - out.getOffsetZ());
            }
            if (ok && apart(signs, h[0], h[2], 4)) {
                for (int i = -1, part = 0; i <= 1; i++, part++) {
                    put(h[0] + along.getOffsetX() * i, h[1], h[2] + along.getOffsetZ() * i, HouseBlocks.of(HouseBlocks.SHOP_SIGN, out, h[4], part), SIGNS);
                }
                counts[SIGNS] -= 2;
                signs.add(new BlockPos(h[0], h[1], h[2]));
                signedAt.add(h[4] + "@" + h[0] + "," + h[1] + "," + h[2]);
            }
            // Noren over the nearest way in that isn't someone's front door.
            BlockPos best = null;
            for (Map.Entry<BlockPos, Direction> d : doors.entrySet()) {
                BlockPos p = d.getKey();
                int far = Math.abs(p.getX() - h[0]) + Math.abs(p.getZ() - h[2]);
                if (far > 12 || homeDoors.contains(p)) continue;
                if (best == null || far < Math.abs(best.getX() - h[0]) + Math.abs(best.getZ() - h[2])) best = p;
            }
            if (best == null) continue;
            Direction o = doors.get(best);
            int fx = best.getX() + o.getOffsetX(), fz = best.getZ() + o.getOffsetZ();
            if (free(fx, best.getY() + 1, fz)) put(fx, best.getY() + 1, fz, HouseBlocks.of(HouseBlocks.NOREN, o, h[5]), NOREN);
        }
    }

    /** Part of a shop front: glass or a door in the wall at eye height. */
    private boolean shopfrontCell(int x, int z, Direction out) {
        if (!mine(x, z)) return false;
        BlockState s = state(x, STREET + 1, z);
        if (!window(x, STREET + 1, z) && !(s.getBlock() instanceof DoorBlock)) return false;
        return air(x + out.getOffsetX(), STREET + 1, z + out.getOffsetZ());
    }

    private boolean shopFront(Front f, int shop, Set<BlockPos> homeDoors) {
        Direction out = f.out(), along = out.rotateYClockwise();
        int len = f.length();
        // The sign: three wide, centred over the front, on the wall above the windows. No room for one, no shop.
        boolean signed = false;
        signs:
        for (int y = f.top() + 1; y <= f.top() + 3; y++) {
            for (int shift : new int[]{0, -1, 1, -2, 2}) {
                int c = (len - 1) / 2 + shift;
                if (c - 1 < -1 || c + 1 > len) continue;
                boolean ok = true;
                for (int i = c - 1; i <= c + 1 && ok; i++) {
                    int wx = f.x0() + along.getOffsetX() * i, wz = f.z0() + along.getOffsetZ() * i;
                    ok = facade(wx + out.getOffsetX(), y, wz + out.getOffsetZ(), out);
                }
                if (!ok || !apart(signs, f.x0() + along.getOffsetX() * c, f.z0() + along.getOffsetZ() * c, 10)) continue;
                signs.add(new BlockPos(f.x0() + along.getOffsetX() * c, y, f.z0() + along.getOffsetZ() * c));
                for (int i = c - 1, part = 0; i <= c + 1; i++, part++) {
                    int wx = f.x0() + along.getOffsetX() * i, wz = f.z0() + along.getOffsetZ() * i;
                    put(wx + out.getOffsetX(), y, wz + out.getOffsetZ(), HouseBlocks.of(HouseBlocks.SHOP_SIGN, out, shop, part), SIGNS);
                }
                counts[SIGNS] -= 2;
                signedAt.add(shop + "@" + (f.x0() + along.getOffsetX() * c) + "," + y + "," + (f.z0() + along.getOffsetZ() * c));
                signed = true;
                break signs;
            }
        }
        if (!signed) return false;
        // Over the windows, an awning or a shutter box; over a door that isn't a home's, noren if they serve food.
        boolean shutters = hash(f.x0(), f.z0(), 31) % 3 == 0;
        int awning = hash(f.x0(), f.z0(), 32) % 4;
        int noren = switch (shop) {
            case HouseBlocks.RAMEN -> HouseBlocks.NOREN_RAMEN;
            case HouseBlocks.SOBA -> HouseBlocks.NOREN_SOBA;
            case HouseBlocks.SWEETS -> HouseBlocks.NOREN_SWEETS;
            case HouseBlocks.KISSA -> HouseBlocks.NOREN_TEA;
            case HouseBlocks.BENTO, HouseBlocks.LIQUOR -> HouseBlocks.NOREN_OPEN;
            default -> -1;
        };
        for (int i = 0; i < len; i++) {
            int wx = f.x0() + along.getOffsetX() * i, wz = f.z0() + along.getOffsetZ() * i;
            int fx = wx + out.getOffsetX(), fz = wz + out.getOffsetZ();
            BlockState s = state(wx, STREET, wz);
            if (s.getBlock() instanceof DoorBlock) {
                if (homeDoors.contains(new BlockPos(wx, STREET, wz)) || noren < 0) continue;
                if (free(fx, STREET + 1, fz)) put(fx, STREET + 1, fz, HouseBlocks.of(HouseBlocks.NOREN, out, noren), NOREN);
                continue;
            }
            int y = f.top() + 1;
            if (!facade(fx, y, fz, out) || !air(fx, y - 1, fz)) continue;
            if (shutters) put(fx, y, fz, HouseBlocks.of(HouseBlocks.SHUTTER, out, 2), AWNINGS);
            else put(fx, y, fz, HouseBlocks.of(HouseBlocks.AWNING, out, awning), AWNINGS);
        }
        return true;
    }

    // ---------------------------------------------------------------- along the walls

    private void walls() {
        Set<Long> piped = new HashSet<>();
        for (int x = X0 + 1; x < X1; x++) {
            for (int z = Z0 + 1; z < Z1; z++) {
                if (!mine(x, z)) continue;
                for (Direction out : Direction.Type.HORIZONTAL) {
                    int wx = x - out.getOffsetX(), wz = z - out.getOffsetZ();
                    if (!wall(wx, STREET + 1, wz) && !window(wx, STREET + 1, wz) && !wall(wx, STREET + 5, wz)) continue;
                    groundFloor(x, z, out);
                    upperFloors(x, z, out);
                    corner(x, z, out, piped);
                }
            }
        }
    }

    /** At the foot of a wall: an air conditioner now and then, where nobody walks. A grille over a small window. */
    private void groundFloor(int x, int z, Direction out) {
        int wx = x - out.getOffsetX(), wz = z - out.getOffsetZ();
        int y = STREET;
        if (wall(wx, y, wz) && wall(wx, y + 1, wz) && hash(x, z, 41 + out.ordinal()) % 9 == 0 && groundSpot(x, y, z) && outward(x, y, z, out)) {
            put(x, y, z, HouseBlocks.of(HouseBlocks.AC_UNIT, out, 0), AIRCON);
            return;
        }
        // A single window on the ground floor, between bits of wall, on a house: aluminium bars over it.
        Direction along = out.rotateYClockwise();
        if (window(wx, y + 1, wz) && !window(wx + along.getOffsetX(), y + 1, wz + along.getOffsetZ()) && !window(wx - along.getOffsetX(), y + 1, wz - along.getOffsetZ())
                && !busy(x, z, 30) && free(x, y + 1, z) && outward(x, y + 1, z, out) && hash(x, z, 43) % 2 == 0) {
            put(x, y + 1, z, HouseBlocks.of(HouseBlocks.WINDOW_BITS, out, 0), GRILLES);
        }
    }

    /** Up the wall: sills and flower boxes under the windows, an air conditioner on its brackets, a dish. */
    private void upperFloors(int x, int z, Direction out) {
        int wx = x - out.getOffsetX(), wz = z - out.getOffsetZ();
        for (int y = STREET + 3; y <= TOP; y++) {
            if (window(wx, y, wz) && !window(wx, y - 1, wz) && wall(wx, y - 1, wz)) {
                // The bottom row of a window on an upper floor.
                if (free(x, y - 1, z) && outward(x, y - 1, z, out) && !onAWay(x, y - 1, z)) {
                    int roll = hash(x, y, z, 51) % 10;
                    if (roll < 2 && free(x, y, z)) put(x, y, z, HouseBlocks.of(HouseBlocks.WINDOW_BITS, out, 1), SILLS);
                    else put(x, y - 1, z, HouseBlocks.of(HouseBlocks.WINDOW_BITS, out, 2), SILLS);
                }
                continue;
            }
            if (!wall(wx, y, wz) || !free(x, y, z) || !outward(x, y, z, out)) continue;
            // Hanging on the wall: nothing below it for a couple of blocks, and a window nearby that it serves.
            if (!air(x, y - 1, z) || !air(x, y - 2, z) || !air(x, y + 1, z)) continue;
            int roll = hash(x, y, z, 53 + out.ordinal()) % 40;
            if (roll < 2 && nearWindow(wx, y, wz, out) && wall(wx, y + 1, wz) && !onAWay(x, y, z)) {
                put(x, y, z, HouseBlocks.of(HouseBlocks.AC_UNIT, out, 1), AIRCON);
            } else if (roll == 2 && y >= STREET + 6 && !air(wx, y + 2, wz) && hash(x, z, 55) % 4 == 0 && apart(dishes, x, z, 14)) {
                put(x, y, z, HouseBlocks.of(HouseBlocks.AERIAL, out, 0), DISHES);
                dishes.add(new BlockPos(x, y, z));
            }
        }
    }

    private final List<BlockPos> dishes = new ArrayList<>(), pipes = new ArrayList<>(), signs = new ArrayList<>();

    private static boolean apart(List<BlockPos> placed, int x, int z, int gap) {
        for (BlockPos p : placed) if (Math.abs(p.getX() - x) + Math.abs(p.getZ() - z) < gap) return false;
        return true;
    }

    private boolean nearWindow(int wx, int y, int wz, Direction out) {
        Direction along = out.rotateYClockwise();
        for (int s = -2; s <= 2; s++) {
            for (int dy = 1; dy <= 2; dy++) {
                if (window(wx + along.getOffsetX() * s, y + dy, wz + along.getOffsetZ() * s)) return true;
            }
        }
        return false;
    }

    /**
     * At a building's outside corner, a drainpipe from the eaves to the ground: where the wall stops all the way up,
     * having run a good few blocks the other way. One every so often, never two close together.
     */
    private void corner(int x, int z, Direction out, Set<Long> piped) {
        Direction along = out.rotateYClockwise();
        int wx = x - out.getOffsetX(), wz = z - out.getOffsetZ();
        if (!wall(wx, STREET + 1, wz) || !wall(wx, STREET + 3, wz) || hash(x, z, 61) % 2 != 0 || piped.contains(key(x, 0, z))) return;
        for (int s : new int[]{1, -1}) {
            int nx = wx + along.getOffsetX() * s, nz = wz + along.getOffsetZ() * s;
            // Nothing past the corner, at any height up the wall.
            boolean open = true;
            for (int y = STREET; y <= STREET + 4 && open; y++) open = air(nx, y, nz) && air(nx + out.getOffsetX(), y, nz + out.getOffsetZ());
            if (!open) continue;
            // The building goes back from the corner too: it's a corner, not the end of a stub of wall.
            if (!wall(wx - out.getOffsetX(), STREET + 1, wz - out.getOffsetZ())) continue;
            // And the wall runs on the other way.
            boolean runs = true;
            for (int k = 1; k <= 4 && runs; k++) {
                int rx = wx - along.getOffsetX() * s * k, rz = wz - along.getOffsetZ() * s * k;
                runs = wall(rx, STREET + 1, rz) || window(rx, STREET + 1, rz);
            }
            if (!runs) continue;
            int top = STREET;
            while (top < TOP && wall(wx, top + 1, wz) && free(x, top + 1, z)) top++;
            if (top < STREET + 3 || !free(x, STREET, z) || !apart(pipes, x, z, 7)) return;
            boolean dark = hash(x, z, 63) % 3 == 0;
            for (int y = STREET; y <= top; y++) {
                int part = y == STREET ? 2 : y == top ? 1 : 0;
                put(x, y, z, HouseBlocks.of(HouseBlocks.DRAINPIPE, out, dark ? 1 : 0, part), PIPES);
            }
            counts[PIPES] -= top - STREET;
            piped.add(key(x, 0, z));
            pipes.add(new BlockPos(x, STREET, z));
            return;
        }
    }

    // ---------------------------------------------------------------- balconies

    /**
     * A balcony is a floor up off the street, open to the sky, with a railing at its edge and the building behind it.
     * Washing goes out on a pole there, or the futons, up out of anyone's way.
     */
    private void balconies() {
        Set<Long> done = new HashSet<>();
        for (int x = X0 + 1; x < X1; x++) {
            for (int z = Z0 + 1; z < Z1; z++) {
                if (!mine(x, z)) continue;
                for (int y = STREET + 4; y <= TOP - 2; y++) {
                    if (!air(x, y, z) || !air(x, y + 1, z) || !state(x, y - 1, z).isSideSolidFullSquare(world, cursor, Direction.UP)) continue;
                    for (Direction out : Direction.Type.HORIZONTAL) {
                        // The building behind, the railing in front.
                        if (!wall(x - out.getOffsetX(), y, z - out.getOffsetZ()) || !wall(x - out.getOffsetX(), y + 1, z - out.getOffsetZ())) continue;
                        int rx = x + out.getOffsetX() * 2, rz = z + out.getOffsetZ() * 2;
                        if (!railing(x + out.getOffsetX(), y, z + out.getOffsetZ()) && !railing(rx, y, rz)) continue;
                        if (world.getTopY(Heightmap.Type.MOTION_BLOCKING, x, z) > y + 2 && world.getTopY(Heightmap.Type.MOTION_BLOCKING, x + out.getOffsetX(), z + out.getOffsetZ()) > y + 2) continue;
                        long k = key(x >> 2, y, z >> 2);
                        if (done.contains(k) || hash(x, y, z, 71) % 3 != 0) continue;
                        done.add(k);
                        // A pole a step out from the wall, parallel to it, two or three blocks of it.
                        Direction along = out.rotateYClockwise();
                        int kind = hash(x, y, z, 73) % 5;
                        kind = kind < 2 ? kind : kind < 4 ? (kind - 2) : 2 + hash(x, z, 74) % 2;
                        int px = x + out.getOffsetX(), pz = z + out.getOffsetZ();
                        if (railing(px, y, pz)) {
                            px = x;
                            pz = z;
                        }
                        for (int i = 0; i < 3; i++) {
                            int lx = px + along.getOffsetX() * i, lz = pz + along.getOffsetZ() * i;
                            if (!free(lx, y + 1, lz) || !air(lx, y, lz) && !railing(lx, y, lz)) break;
                            if (!state(lx, y - 1, lz).isSideSolidFullSquare(world, cursor, Direction.UP) && !railing(lx, y, lz)) break;
                            put(lx, y + 1, lz, HouseBlocks.of(HouseBlocks.LAUNDRY, out, kind), LAUNDRY);
                        }
                    }
                }
            }
        }
    }

    private boolean railing(int x, int y, int z) {
        BlockState s = state(x, y, z);
        String n = Registries.BLOCK.getId(s.getBlock()).getPath();
        return n.endsWith("_fence") || n.endsWith("_wall") || n.equals("iron_bars") || n.endsWith("glass_pane") || n.endsWith("_trapdoor") && !s.getCollisionShape(world, cursor).isEmpty();
    }

    // ---------------------------------------------------------------- roofs

    /** What a pitched roof is made of: the map's grey, and the colours the street pass gives some of them. */
    private static boolean roofBlock(BlockState s) {
        Block b = s.getBlock();
        if (!(b instanceof StairsBlock) && !(b instanceof SlabBlock) && !s.isOpaque()) return false;
        String n = Registries.BLOCK.getId(b).getPath();
        return n.startsWith("cobblestone") || n.startsWith("stone_brick") || n.startsWith("dark_prismarine") || n.startsWith("nether_brick")
                || n.startsWith("andesite") || n.startsWith("brick");
    }

    private static int ridgeColour(BlockState s) {
        String n = Registries.BLOCK.getId(s.getBlock()).getPath();
        if (n.startsWith("brick") || n.startsWith("nether")) return 2;
        if (n.startsWith("dark_prismarine") || n.startsWith("stone_brick")) return 1;
        return 0;
    }

    /**
     * Every pitched roof, found as one connected stretch of roofing high off the street: kawara ridge tiles along the
     * top of it, where it comes to a line, and a TV aerial on some of them. Flat roofs get air conditioners and aerials.
     */
    private void roofs() {
        boolean[] seen = new boolean[w * h];
        int[] top = new int[w * h];
        for (int x = X0; x <= X1; x++) {
            for (int z = Z0; z <= Z1; z++) top[at(x, z)] = mine(x, z) ? world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z) - 1 : Integer.MIN_VALUE;
        }
        java.util.ArrayDeque<int[]> queue = new java.util.ArrayDeque<>();
        for (int x = X0; x <= X1; x++) {
            for (int z = Z0; z <= Z1; z++) {
                int i = at(x, z);
                if (seen[i] || top[i] < STREET + 4) continue;
                BlockState s = state(x, top[i], z);
                boolean pitched = roofBlock(s);
                boolean flat = !pitched && wall(x, top[i], z);
                if (!pitched && !flat) continue;
                List<int[]> cells = new ArrayList<>();
                seen[i] = true;
                queue.add(new int[]{x, z});
                int highest = Integer.MIN_VALUE;
                while (!queue.isEmpty()) {
                    int[] c = queue.poll();
                    cells.add(c);
                    highest = Math.max(highest, top[at(c[0], c[1])]);
                    for (Direction d : Direction.Type.HORIZONTAL) {
                        int nx = c[0] + d.getOffsetX(), nz = c[1] + d.getOffsetZ();
                        if (!inside(nx, nz)) continue;
                        int j = at(nx, nz);
                        if (seen[j] || top[j] < STREET + 4 || Math.abs(top[j] - top[at(c[0], c[1])]) > 1) continue;
                        BlockState t = state(nx, top[j], nz);
                        if (pitched ? !roofBlock(t) : !(wall(nx, top[j], nz) && top[j] == top[i])) continue;
                        seen[j] = true;
                        queue.add(new int[]{nx, nz});
                    }
                }
                if (pitched && cells.size() >= 12 && cells.size() <= 1200) ridge(cells, highest, top);
                else if (flat && cells.size() >= 20) flatRoof(cells, top[i]);
            }
        }
    }

    /** The cells at the top of a pitched roof: if they make a line (or a narrow strip), ridge tiles along it. */
    private void ridge(List<int[]> cells, int highest, int[] top) {
        List<int[]> crest = new ArrayList<>();
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        for (int[] c : cells) {
            if (top[at(c[0], c[1])] != highest) continue;
            crest.add(c);
            minX = Math.min(minX, c[0]);
            maxX = Math.max(maxX, c[0]);
            minZ = Math.min(minZ, c[1]);
            maxZ = Math.max(maxZ, c[1]);
        }
        int spanX = maxX - minX + 1, spanZ = maxZ - minZ + 1;
        if (crest.size() < 2) return;
        boolean alongX = spanX >= spanZ;
        int across = alongX ? spanZ : spanX;
        if (across > 3) return;
        // The middle line of the strip.
        int line = alongX ? (minZ + maxZ) / 2 : (minX + maxX) / 2;
        Direction.Axis axis = alongX ? Direction.Axis.X : Direction.Axis.Z;
        List<int[]> along = new ArrayList<>();
        for (int[] c : crest) if ((alongX ? c[1] : c[0]) == line) along.add(c);
        along.sort(java.util.Comparator.comparingInt(c -> alongX ? c[0] : c[1]));
        // A TV aerial at one end of the ridge on some roofs, its mast standing on the tiles.
        boolean aerial = along.size() >= 4 && hash(along.get(0)[0], along.get(0)[1], 81) % 3 != 0;
        for (int n = 0; n < along.size(); n++) {
            int[] c = along.get(n);
            BlockState s = state(c[0], highest, c[1]);
            boolean low = s.getBlock() instanceof SlabBlock && s.get(SlabBlock.TYPE) == SlabType.BOTTOM;
            int y = highest + 1;
            if (!free(c[0], y, c[1])) continue;
            if (n == 0 && aerial) {
                put(c[0], y, c[1], HouseBlocks.of(HouseBlocks.AERIAL, alongX ? Direction.NORTH : Direction.EAST, low ? 2 : 1), AERIALS);
                continue;
            }
            put(c[0], y, c[1], HouseBlocks.ridge(axis, ridgeColour(s), low), RIDGES);
        }
    }

    /** On a flat roof: a row of air conditioners' outdoor units, and an aerial, kept off the edges. */
    private void flatRoof(List<int[]> cells, int y) {
        Set<Long> roof = new HashSet<>();
        for (int[] c : cells) roof.add(key(c[0], 0, c[1]));
        int units = Math.min(6, cells.size() / 40 + 1), aerials = cells.size() > 60 ? 1 : 0;
        int placed = 0;
        for (int[] c : cells) {
            if (placed >= units + aerials) break;
            int x = c[0], z = c[1];
            if (hash(x, z, 91) % 23 != 0) continue;
            // Well in from the edge, and nothing there already.
            boolean inner = true;
            for (int dx = -2; dx <= 2 && inner; dx++) for (int dz = -2; dz <= 2 && inner; dz++) inner = roof.contains(key(x + dx, 0, z + dz));
            if (!inner || !free(x, y + 1, z) || !air(x, y + 2, z) || onAWay(x, y + 1, z)) continue;
            if (placed < aerials) {
                put(x, y + 1, z, HouseBlocks.of(HouseBlocks.AERIAL, Direction.NORTH, 1), AERIALS);
            } else {
                Direction facing = Direction.fromHorizontal(hash(x, z, 93) % 4);
                put(x, y + 1, z, HouseBlocks.of(HouseBlocks.AC_UNIT, facing, 0), AIRCON);
                // Its neighbour alongside it, the way they're lined up on a roof.
                Direction along = facing.rotateYClockwise();
                int nx = x + along.getOffsetX(), nz = z + along.getOffsetZ();
                if (roof.contains(key(nx, 0, nz)) && free(nx, y + 1, nz) && !onAWay(nx, y + 1, nz)) put(nx, y + 1, nz, HouseBlocks.of(HouseBlocks.AC_UNIT, facing, 0), AIRCON);
            }
            placed++;
        }
    }
}
