package com.kokuhaku.world.terrain;


import com.kokuhaku.world.MenuRoom;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtList;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;
import java.util.zip.InflaterInputStream;

/**
 * Which chunks of the world come from the map, and how far any spot is from them.
 *
 * The map was saved with a wide border of nothing: grass on dirt, as far as the old flat world went. Those chunks are
 * taken out of the copy before the world starts, so the land round the town grows into them instead. Everything
 * else stays exactly as it was made: anything built, anything near where people walk, the railway, the slope, and
 * her room. The new land starts level with the map wherever it meets it, and only rises away from it.
 */
public final class TownMask {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("Kokuhaku");
    /** The ground a kept chunk could ever be on, so the land can't run up against it. In blocks, inclusive. */
    private static final int[][] KEEP = {
            // The railway's loop, the stations, the hospital, the old slope and the hut, the field the festival's on.
            {-730, -262, -425, 150},
    };
    /**
     * Ground that counts as the map's for the shape of the land, but is made afresh: under her room, which hangs high
     * over it. The land round it stays low, the way it does round the town, so nothing ever comes up into the room,
     * but it's country, not the bare square of the map's filler that used to be kept round it. In blocks, inclusive.
     */
    private static final int[][] ANCHORS = {
            {MenuRoom.CLEAR_WEST + 48, MenuRoom.CLEAR_NORTH + 48, MenuRoom.CLEAR_EAST - 48, MenuRoom.CLEAR_SOUTH - 48},
    };
    /** Kept round anywhere people walk, in chunks. */
    private static final int ROUND_PATHS = 1;
    /** Nothing but these, and the chunk's only ever been filler. */
    private static final Set<String> FILLER = Set.of("minecraft:air", "minecraft:cave_air", "minecraft:bedrock", "minecraft:dirt",
            "minecraft:grass_block", "minecraft:grass", "minecraft:short_grass", "minecraft:tall_grass");
    /** How far round the map distances are worked out, in chunks. Past that, everywhere's simply far. */
    private static final int MARGIN = 48;
    /** As far as anything is. */
    public static final double FAR = MARGIN * 16;

    /** The mask for the world being made now. */
    private static volatile TownMask current;

    private final int minX, minZ, width, depth;
    private final boolean[] kept;
    /** Per chunk in the grid: the nearest kept chunk, packed as x * depth + z into the grid; -1 for none found. */
    private final int[] nearest;
    /** Whether the real mountains came in with the map. */
    public final boolean mountains;
    /** No ground found in a column. */
    static final short NONE = Short.MIN_VALUE;
    /** What counts as the lie of the land in the map, rather than something built on it. Water counts at its top. */
    private static final Set<String> GROUND = Set.of("minecraft:grass_block", "minecraft:dirt", "minecraft:coarse_dirt", "minecraft:podzol",
            "minecraft:rooted_dirt", "minecraft:mud", "minecraft:moss_block", "minecraft:dirt_path", "minecraft:farmland", "minecraft:stone",
            "minecraft:andesite", "minecraft:diorite", "minecraft:granite", "minecraft:tuff", "minecraft:calcite", "minecraft:deepslate",
            "minecraft:cobblestone", "minecraft:mossy_cobblestone", "minecraft:gravel", "minecraft:sand", "minecraft:red_sand", "minecraft:sandstone",
            "minecraft:clay", "minecraft:snow_block", "minecraft:water", "minecraft:packed_mud", "minecraft:mycelium");
    /** How far out from the map its edge still shapes the land, in blocks. */
    public static final double EDGE_REACH = 96;
    /**
     * The map's columns that the new land runs up against, and how high the ground is in each: x, z and height in
     * threes, filed by chunk. The land starts at that height, so a hill the map ends on carries on out into the
     * country instead of stopping in a wall.
     */
    private final Map<Long, int[]> seam = new HashMap<>();
    /** The level the land starts from, worked out on a coarse grid and kept a while: x, z packed. */
    private final Map<Long, Float> edgeLevels = new ConcurrentHashMap<>();
    /** The ground of the kept chunks at the edge as it's to be once banked up, by chunk, as x * 16 + z; NONE where it stays. */
    private final Map<Long, short[]> raised;
    /** The ground in the kept chunks at the edge, once banked up, by chunk, as x * 16 + z. */
    private final Map<Long, short[]> ground = new HashMap<>();
    /** The same chunks' ground as it was and as it's to be: [before, after], each as x * 16 + z. */
    private final Map<Long, short[][]> banks = new HashMap<>();
    /** How many columns long the map's edge is, and the lowest and highest ground along it. */
    public final int seamColumns, seamLow, seamHigh;

    private TownMask(Set<Long> chunks) {
        this(chunks, Map.of());
    }

    private TownMask(Set<Long> chunks, Map<Long, Columns> columns) {
        int x0 = Integer.MAX_VALUE, z0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, z1 = Integer.MIN_VALUE;
        boolean north = false;
        for (long c : chunks) {
            int x = (int) (c >> 32), z = (int) c;
            x0 = Math.min(x0, x);
            z0 = Math.min(z0, z);
            x1 = Math.max(x1, x);
            z1 = Math.max(z1, z);
            // The town's own map stops at z -320; anything far north of it is the mountains.
            if (z < -48) north = true;
        }
        if (chunks.isEmpty()) x0 = z0 = x1 = z1 = 0;
        for (int[] r : ANCHORS) {
            x0 = Math.min(x0, r[0] >> 4);
            z0 = Math.min(z0, r[1] >> 4);
            x1 = Math.max(x1, r[2] >> 4);
            z1 = Math.max(z1, r[3] >> 4);
        }
        mountains = north;
        minX = x0 - MARGIN;
        minZ = z0 - MARGIN;
        width = x1 - x0 + 1 + 2 * MARGIN;
        depth = z1 - z0 + 1 + 2 * MARGIN;
        kept = new boolean[width * depth];
        nearest = new int[width * depth];
        java.util.Arrays.fill(nearest, -1);
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        for (long c : chunks) {
            int i = index((int) (c >> 32), (int) c);
            kept[i] = true;
            nearest[i] = i;
            queue.add(i);
        }
        for (int[] r : ANCHORS) {
            for (int cx = r[0] >> 4; cx <= r[2] >> 4; cx++) {
                for (int cz = r[1] >> 4; cz <= r[3] >> 4; cz++) {
                    int i = index(cx, cz);
                    if (nearest[i] == i) continue;
                    nearest[i] = i;
                    queue.add(i);
                }
            }
        }
        // Out from the kept chunks a ring at a time, each cell taking whichever of its neighbours' nearest is nearest to it.
        while (!queue.isEmpty()) {
            int i = queue.poll(), gx = i / depth, gz = i % depth;
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    int nx = gx + dx, nz = gz + dz;
                    if ((dx | dz) == 0 || nx < 0 || nz < 0 || nx >= width || nz >= depth) continue;
                    int j = nx * depth + nz;
                    if (nearest[j] < 0 || gap(j, nearest[i]) < gap(j, nearest[j])) {
                        nearest[j] = nearest[i];
                        queue.add(j);
                    }
                }
            }
        }
        // Where the map's hills come to an end short of its edge, open ground in front of them is banked up, so
        // there's a slope down from them and not a cliff; the land beyond carries on from the top of the bank.
        raised = columns.isEmpty() ? Map.of() : Banking.bank(this, columns, pathSegments());
        for (Map.Entry<Long, Columns> e : columns.entrySet()) {
            short[] up = raised.get(e.getKey());
            ground.put(e.getKey(), up != null ? up : e.getValue().ground());
            if (up != null) banks.put(e.getKey(), new short[][]{e.getValue().ground(), up});
        }
        // The map's edge, column by column: every column of it with new land beside it.
        Map<Long, List<Integer>> filed = new HashMap<>();
        int low = Integer.MAX_VALUE, high = Integer.MIN_VALUE, count = 0;
        for (Map.Entry<Long, short[]> e : ground.entrySet()) {
            int cx = (int) (e.getKey() >> 32), cz = (int) (long) e.getKey();
            short[] g = e.getValue();
            for (int lx = 0; lx < 16; lx++) {
                for (int lz = 0; lz < 16; lz++) {
                    int y = g[lx << 4 | lz];
                    if (y == NONE) continue;
                    int x = (cx << 4) + lx, z = (cz << 4) + lz;
                    if (kept((x + 1) >> 4, z >> 4) && kept((x - 1) >> 4, z >> 4) && kept(x >> 4, (z + 1) >> 4) && kept(x >> 4, (z - 1) >> 4)) continue;
                    List<Integer> list = filed.computeIfAbsent(e.getKey(), k -> new ArrayList<>());
                    list.add(x);
                    list.add(z);
                    list.add(y);
                    low = Math.min(low, y);
                    high = Math.max(high, y);
                    count++;
                }
            }
        }
        for (Map.Entry<Long, List<Integer>> e : filed.entrySet()) seam.put(e.getKey(), e.getValue().stream().mapToInt(Integer::intValue).toArray());
        seamColumns = count;
        seamLow = count == 0 ? 0 : low;
        seamHigh = count == 0 ? 0 : high;
        if (count > 0) layTrails();
    }

    /** The top of the ground in a column of the map at its edge, once banked up; MIN_VALUE anywhere else. */
    public int groundAt(int x, int z) {
        short[] g = ground.get(pack(x >> 4, z >> 4));
        return g == null || g[(x & 15) << 4 | z & 15] == NONE ? Integer.MIN_VALUE : g[(x & 15) << 4 | z & 15];
    }

    /** Each chunk of the map whose open ground is to be banked up, with its ground as it was and as it's to be. */
    public Map<Long, short[][]> banks() {
        return banks;
    }

    /** How far apart the points the edge's level is worked out at are; between them it's drawn straight. */
    private static final int EDGE_GRID = 4;

    /**
     * The height the land sets off from here, coming out from the map: the ground along the nearest stretch of the
     * map's edge, as a fraction of a block, so the land meets the map without a step. The further from the edge, the
     * longer the stretch of it that counts, so a hill on the edge spreads and softens as it carries on outward.
     * NaN with nothing of the map's edge known, or too far from it to matter.
     */
    public double edgeLevel(int x, int z) {
        if (seam.isEmpty()) return Double.NaN;
        double far = gridLevel(x, z), d = distance(x, z);
        if (d >= EDGE_NEAR) return far;
        // Close to the map, where a step would show, every column for itself: drawn between points a few blocks
        // apart, the level would smear a cliff in the map's edge across them and leave the land a step off on both sides.
        long key = pack(x, z);
        Float near = nearLevels.get(key);
        if (near == null) {
            near = (float) edgeAt(x, z);
            if (nearLevels.size() > 400_000) nearLevels.clear();
            nearLevels.put(key, near);
        }
        if (Double.isNaN(far)) return near;
        return near + (far - near) * LandShape.smooth(EDGE_NEAR - 4, EDGE_NEAR, d);
    }

    /** Within this many blocks of the map, the edge's level is worked out for each column. */
    private static final double EDGE_NEAR = 10;
    private final Map<Long, Float> nearLevels = new ConcurrentHashMap<>();

    private double gridLevel(int x, int z) {
        int gx = Math.floorDiv(x, EDGE_GRID), gz = Math.floorDiv(z, EDGE_GRID);
        double fx = (x - gx * EDGE_GRID) / (double) EDGE_GRID, fz = (z - gz * EDGE_GRID) / (double) EDGE_GRID;
        double a = edgePoint(gx, gz), b = edgePoint(gx + 1, gz), c = edgePoint(gx, gz + 1), d = edgePoint(gx + 1, gz + 1);
        if (Double.isNaN(a) || Double.isNaN(b) || Double.isNaN(c) || Double.isNaN(d)) {
            // Out at the end of its reach: whichever corners there are.
            double sum = 0, n = 0;
            for (double v : new double[]{a, b, c, d}) {
                if (!Double.isNaN(v)) {
                    sum += v;
                    n++;
                }
            }
            return n == 0 ? Double.NaN : sum / n;
        }
        return (a * (1 - fx) + b * fx) * (1 - fz) + (c * (1 - fx) + d * fx) * fz;
    }

    private double edgePoint(int gx, int gz) {
        long key = (long) gx << 32 ^ gz & 0xffffffffL;
        Float v = edgeLevels.get(key);
        if (v == null) {
            v = (float) edgeAt(gx * EDGE_GRID, gz * EDGE_GRID);
            if (edgeLevels.size() > 400_000) edgeLevels.clear();
            edgeLevels.put(key, v);
        }
        return v;
    }

    private double edgeAt(int x, int z) {
        double d = distance(x, z);
        if (d > EDGE_REACH) return Double.NaN;
        // Everything of the edge that might be near enough to count.
        int reach = (int) Math.ceil(d + 40);
        int cx0 = (x - reach) >> 4, cx1 = (x + reach) >> 4, cz0 = (z - reach) >> 4, cz1 = (z + reach) >> 4;
        double nearestSq = Double.MAX_VALUE;
        int ref = 0;
        List<int[]> near = new ArrayList<>();
        for (int cx = cx0; cx <= cx1; cx++) {
            for (int cz = cz0; cz <= cz1; cz++) {
                int[] s = seam.get(pack(cx, cz));
                if (s == null) continue;
                near.add(s);
                for (int i = 0; i < s.length; i += 3) {
                    double dx = s[i] - x, dz = s[i + 1] - z;
                    if (dx * dx + dz * dz < nearestSq) {
                        nearestSq = dx * dx + dz * dz;
                        ref = s[i + 2];
                    }
                }
            }
        }
        if (near.isEmpty()) return Double.NaN;
        // Each stretch of the edge counts for less the further it is, and for less the less it's like the stretch
        // nearest: where the map's edge has a cliff in it, the land carries on from whichever side of it is nearer,
        // the cliff carrying on out into the country with it, and only smooths over further out.
        double nearest = Math.sqrt(nearestSq), spread = 3 + 0.15 * nearest, alike = 5 + 0.5 * nearest, sum = 0, weights = 0;
        for (int[] s : near) {
            for (int i = 0; i < s.length; i += 3) {
                double dx = s[i] - x, dz = s[i + 1] - z, over = (Math.sqrt(dx * dx + dz * dz) - nearest) / spread;
                if (over > 4) continue;
                double unlike = (s[i + 2] - ref) / alike;
                double w = Math.exp(-over * over - unlike * unlike);
                sum += w * s[i + 2];
                weights += w;
            }
        }
        // Half a block up: the top of the map's own top block.
        return sum / weights + 0.5;
    }

    private int index(int cx, int cz) {
        return (cx - minX) * depth + (cz - minZ);
    }

    private long gap(int a, int b) {
        long dx = a / depth - b / depth, dz = a % depth - b % depth;
        return dx * dx + dz * dz;
    }

    /** Every chunk the map has, as x, z. */
    public List<int[]> keptChunks() {
        List<int[]> out = new ArrayList<>();
        for (int i = 0; i < kept.length; i++) if (kept[i]) out.add(new int[]{i / depth + minX, i % depth + minZ});
        return out;
    }

    /** Whether the map has this chunk. */
    public boolean kept(int cx, int cz) {
        int gx = cx - minX, gz = cz - minZ;
        return gx >= 0 && gz >= 0 && gx < width && gz < depth && kept[gx * depth + gz];
    }

    /** Blocks from here to the edge of the nearest chunk the map has: 0 on one. */
    public double distance(int x, int z) {
        int cx = x >> 4, cz = z >> 4, gx = cx - minX, gz = cz - minZ;
        if (gx < 0 || gz < 0 || gx >= width || gz >= depth) return FAR;
        double best = FAR;
        // Its own chunk's nearest and its neighbours', so the distance doesn't jump at a chunk's edge.
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                int nx = gx + dx, nz = gz + dz;
                if (nx < 0 || nz < 0 || nx >= width || nz >= depth) continue;
                int k = nearest[nx * depth + nz];
                if (k < 0) continue;
                int kx = (k / depth + minX) << 4, kz = (k % depth + minZ) << 4;
                double ox = Math.max(0, Math.max(kx - x, x - (kx + 15))), oz = Math.max(0, Math.max(kz - z, z - (kz + 15)));
                best = Math.min(best, Math.sqrt(ox * ox + oz * oz));
            }
        }
        return best;
    }

    public static TownMask current() {
        TownMask mask = current;
        if (mask == null) {
            // A world made some other way: the bundled map as it comes, nothing taken out.
            mask = new TownMask(bundledChunks());
            current = mask;
        }
        return mask;
    }

    /**
     * Takes the filler out of the map copied into regionDir, keeps note of what's left, and makes that the mask the
     * land is shaped round.
     */
    public static void stripAndMask(Path regionDir) throws IOException {
        Set<Long> paths = pathChunks();
        Set<Long> left = new HashSet<>();
        int stripped = 0;
        try (Stream<Path> files = Files.list(regionDir)) {
            for (Path file : files.filter(p -> p.getFileName().toString().endsWith(".mca")).toList()) {
                String[] parts = file.getFileName().toString().split("\\.");
                int rx = Integer.parseInt(parts[1]), rz = Integer.parseInt(parts[2]);
                try (RandomAccessFile region = new RandomAccessFile(file.toFile(), "rw")) {
                    if (region.length() < 8192) continue;
                    for (int i = 0; i < 1024; i++) {
                        region.seek(i * 4L);
                        int location = region.readInt();
                        if (location == 0) continue;
                        int cx = rx * 32 + (i & 31), cz = rz * 32 + (i >> 5);
                        if (!protectedChunk(cx, cz, paths) && filler(region, location)) {
                            // Forgotten: the game makes this chunk afresh the first time it's wanted.
                            region.seek(i * 4L);
                            region.writeInt(0);
                            region.seek(4096 + i * 4L);
                            region.writeInt(0);
                            stripped++;
                        } else {
                            left.add(pack(cx, cz));
                        }
                    }
                }
            }
        }
        current = new TownMask(left, edgeGround(regionDir, left));
        LOG.info("Land round the town: {} empty chunks of the map let go, {} kept{}; the land meets it along {} columns, the ground there from {} to {}, with {} paths out",
                stripped, left.size(), current.mountains ? ", mountains in" : "", current.seamColumns, current.seamLow, current.seamHigh, current.trails.size());
        for (Trail t : current.trails) LOG.info("A path out of town from {} {}, heading {} {}", (int) t.x(), (int) t.z(), String.format("%.2f", t.dx()), String.format("%.2f", t.dz()));
    }

    /** How high the ground is in every column of the kept chunks that have new land next to them. */
    private static Map<Long, Columns> edgeGround(Path regionDir, Set<Long> kept) throws IOException {
        Map<Long, Columns> out = new HashMap<>();
        try (Stream<Path> files = Files.list(regionDir)) {
            for (Path file : files.filter(p -> p.getFileName().toString().endsWith(".mca")).toList()) {
                String[] parts = file.getFileName().toString().split("\\.");
                int rx = Integer.parseInt(parts[1]), rz = Integer.parseInt(parts[2]);
                try (RandomAccessFile region = new RandomAccessFile(file.toFile(), "r")) {
                    if (region.length() < 8192) continue;
                    for (int i = 0; i < 1024; i++) {
                        int cx = rx * 32 + (i & 31), cz = rz * 32 + (i >> 5);
                        if (!kept.contains(pack(cx, cz)) || !onEdge(cx, cz, kept)) continue;
                        region.seek(i * 4L);
                        int location = region.readInt();
                        if (location == 0) continue;
                        NbtCompound root = read(region, location);
                        if (root != null) out.put(pack(cx, cz), ground(root));
                    }
                }
            }
        }
        return out;
    }

    private static boolean onEdge(int cx, int cz, Set<Long> kept) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (!kept.contains(pack(cx + dx, cz + dz))) return true;
            }
        }
        return false;
    }

    /** Nothing at all, as far as the ground's concerned. */
    private static final Set<String> AIR = Set.of("minecraft:air", "minecraft:cave_air", "minecraft:void_air");
    /** What grows on open grass and would be buried with it. */
    private static final Set<String> PLANTS = Set.of("minecraft:grass", "minecraft:short_grass", "minecraft:tall_grass", "minecraft:fern",
            "minecraft:large_fern", "minecraft:dandelion", "minecraft:poppy", "minecraft:blue_orchid", "minecraft:allium", "minecraft:azure_bluet",
            "minecraft:red_tulip", "minecraft:orange_tulip", "minecraft:white_tulip", "minecraft:pink_tulip", "minecraft:oxeye_daisy",
            "minecraft:cornflower", "minecraft:lily_of_the_valley", "minecraft:sunflower", "minecraft:lilac", "minecraft:rose_bush",
            "minecraft:peony", "minecraft:snow", "minecraft:dead_bush");

    /**
     * A chunk's columns: the top of the ground in each, as x * 16 + z (the land itself, not anything standing on it),
     * and whether it's open ground, with nothing on it but grass and flowers.
     */
    record Columns(short[] ground, boolean[] open) {
    }

    private static Columns ground(NbtCompound root) {
        short[] out = new short[256], top = new short[256];
        boolean[] open = new boolean[256], plantTop = new boolean[256];
        java.util.Arrays.fill(out, NONE);
        java.util.Arrays.fill(top, NONE);
        NbtCompound level = root.contains("Level", NbtElement.COMPOUND_TYPE) ? root.getCompound("Level") : root;
        // Saved by this version of the game, or (as the map was) by an older one.
        boolean old = level.contains("Sections");
        NbtList list = level.getList(old ? "Sections" : "sections", NbtElement.COMPOUND_TYPE);
        List<NbtCompound> sections = new ArrayList<>();
        for (int s = 0; s < list.size(); s++) sections.add(list.getCompound(s));
        sections.sort((a, b) -> Integer.compare(b.getByte("Y"), a.getByte("Y")));
        int found = 0;
        for (NbtCompound section : sections) {
            NbtCompound states = section.getCompound("block_states");
            NbtList palette = old ? section.getList("Palette", NbtElement.COMPOUND_TYPE) : states.getList("palette", NbtElement.COMPOUND_TYPE);
            if (palette.isEmpty()) continue;
            boolean[] land = new boolean[palette.size()], air = new boolean[palette.size()], plant = new boolean[palette.size()], water = new boolean[palette.size()];
            boolean solid = false;
            for (int p = 0; p < land.length; p++) {
                String name = palette.getCompound(p).getString("Name");
                land[p] = GROUND.contains(name);
                air[p] = AIR.contains(name);
                plant[p] = PLANTS.contains(name);
                water[p] = name.equals("minecraft:water");
                solid |= !air[p];
            }
            if (!solid) continue;
            long[] data = old ? section.getLongArray("BlockStates") : states.getLongArray("data");
            int bits = Math.max(4, 32 - Integer.numberOfLeadingZeros(palette.size() - 1)), per = 64 / bits;
            // Before 1.16 an entry could run over from one long into the next.
            boolean packed = data.length == 4096 * bits / 64 && data.length != (4096 + per - 1) / per;
            long mask = (1L << bits) - 1;
            int base = section.getByte("Y") * 16;
            for (int lx = 0; lx < 16; lx++) {
                for (int lz = 0; lz < 16; lz++) {
                    int c = lx << 4 | lz;
                    if (out[c] != NONE) continue;
                    for (int y = 15; y >= 0; y--) {
                        int index = y << 8 | lz << 4 | lx;
                        int p;
                        if (data.length == 0) p = 0;
                        else if (packed) {
                            int bit = index * bits, word = bit >> 6, shift = bit & 63;
                            long v = data[word] >>> shift;
                            if (shift + bits > 64 && word + 1 < data.length) v |= data[word + 1] << (64 - shift);
                            p = (int) (v & mask);
                        } else p = index / per >= data.length ? 0 : (int) (data[index / per] >>> (index % per * bits) & mask);
                        if (p >= land.length) continue;
                        if (top[c] == NONE && !air[p]) {
                            top[c] = (short) (base + y);
                            plantTop[c] = plant[p];
                        }
                        if (land[p]) {
                            out[c] = (short) (base + y);
                            open[c] = !water[p] && (top[c] == out[c] || plantTop[c] && top[c] <= out[c] + 2);
                            found++;
                            break;
                        }
                    }
                }
            }
            if (found == 256) break;
        }
        return new Columns(out, open);
    }

    /** A chunk's data from a region file, or null if it can't be read. */
    private static NbtCompound read(RandomAccessFile region, int location) {
        try {
            region.seek((long) (location >>> 8) * 4096L);
            int length = region.readInt();
            int kind = region.readUnsignedByte();
            if (length <= 1 || length > (location & 0xFF) * 4096) return null;
            byte[] data = new byte[length - 1];
            region.readFully(data);
            InputStream raw = new ByteArrayInputStream(data);
            InputStream in = switch (kind) {
                case 1 -> new GZIPInputStream(raw);
                case 2 -> new InflaterInputStream(raw);
                case 3 -> raw;
                default -> null;
            };
            if (in == null) return null;
            try (DataInputStream stream = new DataInputStream(in)) {
                return NbtIo.read(stream);
            }
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private static long pack(int cx, int cz) {
        return ((long) cx << 32) | (cz & 0xFFFFFFFFL);
    }

    private static boolean protectedChunk(int cx, int cz, Set<Long> paths) {
        for (int dx = -ROUND_PATHS; dx <= ROUND_PATHS; dx++) {
            for (int dz = -ROUND_PATHS; dz <= ROUND_PATHS; dz++) {
                if (paths.contains(pack(cx + dx, cz + dz))) return true;
            }
        }
        int x0 = cx << 4, z0 = cz << 4, x1 = x0 + 15, z1 = z0 + 15;
        for (int[] r : KEEP) {
            if (x1 >= r[0] && x0 <= r[2] && z1 >= r[1] && z0 <= r[3]) return true;
        }
        return false;
    }

    /** Every chunk with somewhere in it that someone walks to or through. */
    private static Set<Long> pathChunks() {
        Set<Long> out = new HashSet<>();
        for (int[] n : pathNodes()) out.add(pack(n[0] >> 4, n[1] >> 4));
        return out;
    }

    /** Every stretch of the town's paths, and every door people go in by, as x1 z1 x2 z2. */
    private static List<int[]> pathSegments() {
        List<int[]> nodes = new ArrayList<>(), out = new ArrayList<>();
        try (InputStream in = TownMask.class.getResourceAsStream("/data/kokuhaku/town.txt")) {
            if (in == null) return out;
            BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            for (String line; (line = reader.readLine()) != null; ) {
                String[] f = line.trim().split("\\s+");
                switch (f[0]) {
                    case "NODE" -> {
                        int[] n = {Integer.parseInt(f[1]), Integer.parseInt(f[3])};
                        nodes.add(n);
                        out.add(new int[]{n[0], n[1], n[0], n[1]});
                    }
                    case "LINK" -> {
                        int[] a = nodes.get(Integer.parseInt(f[1])), b = nodes.get(Integer.parseInt(f[2]));
                        out.add(new int[]{a[0], a[1], b[0], b[1]});
                    }
                    case "HOME" -> out.add(new int[]{Integer.parseInt(f[1]), Integer.parseInt(f[3]), Integer.parseInt(f[1]), Integer.parseInt(f[3])});
                    case "CROSS" -> out.add(new int[]{Integer.parseInt(f[1]), Integer.parseInt(f[2]), Integer.parseInt(f[3]), Integer.parseInt(f[4])});
                    default -> {
                    }
                }
            }
        } catch (IOException | RuntimeException e) {
            LOG.warn("Couldn't read the town's paths; leaving the ground round them as it is", e);
        }
        return out;
    }

    /** Every spot on the town's paths, as x and z. */
    private static List<int[]> pathNodes() {
        List<int[]> out = new ArrayList<>();
        try (InputStream in = TownMask.class.getResourceAsStream("/data/kokuhaku/town.txt")) {
            if (in == null) return out;
            BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            String line;
            while ((line = reader.readLine()) != null) {
                if (!line.startsWith("NODE ")) continue;
                String[] p = line.split(" ");
                out.add(new int[]{Integer.parseInt(p[1]), Integer.parseInt(p[3])});
            }
        } catch (IOException | RuntimeException e) {
            LOG.warn("Couldn't read where people walk; keeping more of the map", e);
        }
        return out;
    }

    // ------------------------------------------------------------------ the paths out of town

    /** How far a path out of town runs, and how far apart two of them start at the least. In blocks. */
    private static final double TRAIL_LENGTH = 130, TRAIL_APART = 170;
    /** How many paths lead out of the town at the most. */
    private static final int TRAILS = 6;

    /**
     * A path out of the town into the country: from the town's edge, the way someone walking out from its nearest path
     * would carry on, wandering a little as a path worn by feet does. It starts at x, z and heads along dx, dz.
     */
    public record Trail(double x, double z, double dx, double dz, double phase, double minX, double minZ, double maxX, double maxZ) {
        /** Where along it, and how far off to one side: the path's middle t blocks from its start. */
        double[] at(double t) {
            double sway = 7 * Math.sin(t / 23.0 + phase) * Math.min(1, t / 20.0);
            return new double[]{x + dx * t - dz * sway, z + dz * t + dx * sway};
        }

        /** How far along the path from its start the nearest point of it to a spot is, in blocks. */
        public double along(double px, double pz) {
            double best = FAR, where = 0;
            double[] last = at(0);
            for (double t = 3; t <= TRAIL_LENGTH + 0.1; t += 3) {
                double[] next = at(t);
                double vx = next[0] - last[0], vz = next[1] - last[1], len = vx * vx + vz * vz;
                double k = Math.max(0, Math.min(1, ((px - last[0]) * vx + (pz - last[1]) * vz) / len));
                double ox = px - last[0] - vx * k, oz = pz - last[1] - vz * k, off = ox * ox + oz * oz;
                if (off < best) {
                    best = off;
                    where = t - 3 + 3 * k;
                }
                last = next;
            }
            return where;
        }

        /** How far a spot is from the middle of the path, in blocks; far, past its ends. */
        public double distance(double px, double pz) {
            if (px < minX || px > maxX || pz < minZ || pz > maxZ) return FAR;
            double best = FAR;
            double[] last = at(0);
            for (double t = 3; t <= TRAIL_LENGTH + 0.1; t += 3) {
                double[] next = at(t);
                double vx = next[0] - last[0], vz = next[1] - last[1], len = vx * vx + vz * vz;
                double k = Math.max(0, Math.min(1, ((px - last[0]) * vx + (pz - last[1]) * vz) / len));
                double ox = px - last[0] - vx * k, oz = pz - last[1] - vz * k;
                best = Math.min(best, Math.sqrt(ox * ox + oz * oz));
                last = next;
            }
            return best;
        }
    }

    private final List<Trail> trails = new ArrayList<>();

    public List<Trail> trails() {
        return trails;
    }

    /** How far to the nearest path out of town, in blocks. */
    public double trailDistance(int x, int z) {
        double best = FAR;
        for (Trail t : trails) best = Math.min(best, t.distance(x + 0.5, z + 0.5));
        return best;
    }

    /**
     * Where the paths out of town start: the town's paths that come nearest its edge, each carried on out the way
     * it was heading, so long as there's open country that way and no other path out starts near it.
     */
    private void layTrails() {
        record Start(double gap, int[] node, int x, int z) {
        }
        List<Start> starts = new ArrayList<>();
        for (int[] n : pathNodes()) {
            double best = Double.MAX_VALUE;
            int bx = 0, bz = 0;
            for (int[] s : seam.values()) {
                for (int i = 0; i < s.length; i += 3) {
                    double dx = s[i] - n[0], dz = s[i + 1] - n[1], dd = dx * dx + dz * dz;
                    if (dd < best) {
                        best = dd;
                        bx = s[i];
                        bz = s[i + 1];
                    }
                }
            }
            if (best < Double.MAX_VALUE) starts.add(new Start(Math.sqrt(best), n, bx, bz));
        }
        starts.sort((a, b) -> Double.compare(a.gap(), b.gap()));
        for (Start s : starts) {
            if (trails.size() >= TRAILS) break;
            double dx = s.x() - s.node()[0], dz = s.z() - s.node()[1], len = Math.sqrt(dx * dx + dz * dz);
            if (len < 1) continue;
            dx /= len;
            dz /= len;
            boolean clear = true;
            for (Trail t : trails) clear &= Math.hypot(t.x() - s.x(), t.z() - s.z()) > TRAIL_APART;
            // Out into the open, not into a corner the town wraps round.
            for (int k = 2; k <= 60 && clear; k += 2) {
                int px = (int) Math.floor(s.x() + dx * k), pz = (int) Math.floor(s.z() + dz * k);
                if (kept(px >> 4, pz >> 4) || k >= 30 && distance(px, pz) < k * 0.6) clear = false;
            }
            if (!clear) continue;
            double phase = Math.floorMod(s.x() * 31 + s.z() * 17, 628) / 100.0;
            // Start a step inside the town, so the path meets it.
            double hx = s.x() + 0.5 - dx, hz = s.z() + 0.5 - dz;
            Trail draft = new Trail(hx, hz, dx, dz, phase, 0, 0, 0, 0);
            double minX = hx, maxX = hx, minZ = hz, maxZ = hz;
            for (double t = 0; t <= TRAIL_LENGTH; t += 3) {
                double[] p = draft.at(t);
                minX = Math.min(minX, p[0]);
                maxX = Math.max(maxX, p[0]);
                minZ = Math.min(minZ, p[1]);
                maxZ = Math.max(maxZ, p[1]);
            }
            trails.add(new Trail(hx, hz, dx, dz, phase, minX - 6, minZ - 6, maxX + 6, maxZ + 6));
        }
    }

    /** The chunks in the map that comes with the mod, untouched. */
    private static Set<Long> bundledChunks() {
        Set<Long> out = new HashSet<>();
        for (String name : List.of("r.-1.-1", "r.-1.0", "r.-2.-1", "r.-2.0", "r.0.-1", "r.0.0")) {
            try (InputStream in = TownMask.class.getResourceAsStream("/data/kokuhaku/map/" + name + ".mca")) {
                if (in == null) continue;
                byte[] header = in.readNBytes(4096);
                String[] parts = name.split("\\.");
                int rx = Integer.parseInt(parts[1]), rz = Integer.parseInt(parts[2]);
                for (int i = 0; i < 1024 && i * 4 + 3 < header.length; i++) {
                    int location = ((header[i * 4] & 255) << 24) | ((header[i * 4 + 1] & 255) << 16) | ((header[i * 4 + 2] & 255) << 8) | (header[i * 4 + 3] & 255);
                    if (location != 0) out.add(pack(rx * 32 + (i & 31), rz * 32 + (i >> 5)));
                }
            } catch (IOException e) {
                LOG.warn("Couldn't read the map's {}", name, e);
            }
        }
        return out;
    }

    /** Whether a chunk is nothing but the flat world's ground: no blocks of anything else, nothing standing in it. */
    private static boolean filler(RandomAccessFile region, int location) {
        try {
            NbtCompound root = read(region, location);
            if (root == null) return false;
            NbtCompound level = root.contains("Level", NbtElement.COMPOUND_TYPE) ? root.getCompound("Level") : root;
            for (String things : new String[]{"Entities", "TileEntities", "block_entities"}) {
                if (!level.getList(things, NbtElement.COMPOUND_TYPE).isEmpty()) return false;
            }
            NbtList sections = level.contains("Sections") ? level.getList("Sections", NbtElement.COMPOUND_TYPE) : level.getList("sections", NbtElement.COMPOUND_TYPE);
            for (int s = 0; s < sections.size(); s++) {
                NbtCompound section = sections.getCompound(s);
                NbtList palette = section.contains("Palette") ? section.getList("Palette", NbtElement.COMPOUND_TYPE)
                        : section.getCompound("block_states").getList("palette", NbtElement.COMPOUND_TYPE);
                for (int p = 0; p < palette.size(); p++) {
                    if (!FILLER.contains(palette.getCompound(p).getString("Name"))) return false;
                }
            }
            return true;
        } catch (RuntimeException e) {
            // Anything odd about it, it stays.
            return false;
        }
    }
}
