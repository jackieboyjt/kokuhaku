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
            // Her room, its hall, and well round it.
            {MenuRoom.CLEAR_WEST, MenuRoom.CLEAR_NORTH, MenuRoom.CLEAR_EAST, MenuRoom.CLEAR_SOUTH},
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

    private TownMask(Set<Long> chunks) {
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
    }

    private int index(int cx, int cz) {
        return (cx - minX) * depth + (cz - minZ);
    }

    private long gap(int a, int b) {
        long dx = a / depth - b / depth, dz = a % depth - b % depth;
        return dx * dx + dz * dz;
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
        current = new TownMask(left);
        LOG.info("Land round the town: {} empty chunks of the map let go, {} kept{}", stripped, left.size(), current.mountains ? ", mountains in" : "");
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
        try (InputStream in = TownMask.class.getResourceAsStream("/data/kokuhaku/town.txt")) {
            if (in == null) return out;
            BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            String line;
            while ((line = reader.readLine()) != null) {
                if (!line.startsWith("NODE ")) continue;
                String[] p = line.split(" ");
                out.add(pack(Integer.parseInt(p[1]) >> 4, Integer.parseInt(p[3]) >> 4));
            }
        } catch (IOException | RuntimeException e) {
            LOG.warn("Couldn't read where people walk; keeping more of the map", e);
        }
        return out;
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
            region.seek((long) (location >>> 8) * 4096L);
            int length = region.readInt();
            int kind = region.readUnsignedByte();
            if (length <= 1 || length > (location & 0xFF) * 4096) return false;
            byte[] data = new byte[length - 1];
            region.readFully(data);
            InputStream raw = new ByteArrayInputStream(data);
            InputStream in = switch (kind) {
                case 1 -> new GZIPInputStream(raw);
                case 2 -> new InflaterInputStream(raw);
                case 3 -> raw;
                default -> null;
            };
            if (in == null) return false;
            NbtCompound root;
            try (DataInputStream stream = new DataInputStream(in)) {
                root = NbtIo.read(stream);
            }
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
        } catch (IOException | RuntimeException e) {
            // Anything odd about it, it stays.
            return false;
        }
    }
}
