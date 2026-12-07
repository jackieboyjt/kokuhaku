package com.kokuhaku.world.terrain;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Banks up the open ground at the town's edge where one of the map's hills or walls comes to an end short of it.
 *
 * The map's hills were heaped up out of earth, and where the old flat world round them was let go some of them were
 * left ending in a sheer face a few blocks in from the new land. In front of such a face, the open grass between it
 * and the edge is raised into a bank, sloping down from the face as steeply as earth will lie, so the land beyond
 * can carry on down from the top of it. Only open grass is raised, never anything built or near where anyone walks,
 * and the bank comes down to meet whatever's left as it is, so it never leaves a step of its own.
 */
final class Banking {
    /** How far in from the edge the ground may be raised, in blocks. */
    private static final int BAND = 20;
    /** As steep as a bank of earth lies: blocks down for each block across. */
    private static final double SLOPE = 1.0;
    /** Kept clear round every path and door. */
    private static final double PATH_ROOM = 3.5;
    /** Past this many columns the job's too big to be worth it here. */
    private static final int MOST = 6_000_000;

    private Banking() {
    }

    /** The edge chunks whose ground changes, with all their ground as it's to be, as x * 16 + z. */
    static Map<Long, short[]> bank(TownMask mask, Map<Long, TownMask.Columns> columns, List<int[]> paths) {
        int cx0 = Integer.MAX_VALUE, cz0 = Integer.MAX_VALUE, cx1 = Integer.MIN_VALUE, cz1 = Integer.MIN_VALUE;
        for (long key : columns.keySet()) {
            int cx = (int) (key >> 32), cz = (int) key;
            cx0 = Math.min(cx0, cx);
            cz0 = Math.min(cz0, cz);
            cx1 = Math.max(cx1, cx);
            cz1 = Math.max(cz1, cz);
        }
        // A chunk's margin all round, so the edge chunks on the outside of it aren't on the grid's own edge.
        int x0 = (cx0 - 1) << 4, z0 = (cz0 - 1) << 4, w = (cx1 - cx0 + 3) << 4, h = (cz1 - cz0 + 3) << 4;
        if ((long) w * h > MOST) return Map.of();
        int n = w * h;
        short[] ground = new short[n];
        boolean[] open = new boolean[n];
        Arrays.fill(ground, TownMask.NONE);
        for (Map.Entry<Long, TownMask.Columns> e : columns.entrySet()) {
            int cx = (int) (e.getKey() >> 32), cz = (int) (long) e.getKey();
            for (int c = 0; c < 256; c++) {
                int i = ((cx << 4) + (c >> 4) - x0) * h + (cz << 4) + (c & 15) - z0;
                ground[i] = e.getValue().ground()[c];
                open[i] = e.getValue().open()[c];
            }
        }

        // How far each column is from the edge.
        float[] fromEdge = new float[n];
        Arrays.fill(fromEdge, Float.MAX_VALUE);
        for (int gx = 0; gx < w; gx++) {
            for (int gz = 0; gz < h; gz++) {
                int i = gx * h + gz, x = x0 + gx, z = z0 + gz;
                if (ground[i] == TownMask.NONE) continue;
                if (!mask.kept((x + 1) >> 4, z >> 4) || !mask.kept((x - 1) >> 4, z >> 4) || !mask.kept(x >> 4, (z + 1) >> 4) || !mask.kept(x >> 4, (z - 1) >> 4))
                    fromEdge[i] = 0;
            }
        }
        boolean[] known = new boolean[n];
        for (int i = 0; i < n; i++) known[i] = ground[i] != TownMask.NONE;
        for (int pass = 0; pass < 2; pass++) sweepMin(fromEdge, known, null, w, h, 1);

        // Kept clear: round paths, out of the band, and the outermost columns of what's known.
        boolean[] raisable = new boolean[n];
        boolean[] nearPath = new boolean[n];
        for (int[] s : paths) {
            int ax = s[0], az = s[1], bx = s[2], bz = s[3];
            int minX = (int) Math.floor(Math.min(ax, bx) - PATH_ROOM), maxX = (int) Math.ceil(Math.max(ax, bx) + PATH_ROOM);
            int minZ = (int) Math.floor(Math.min(az, bz) - PATH_ROOM), maxZ = (int) Math.ceil(Math.max(az, bz) + PATH_ROOM);
            if (maxX < x0 || minX >= x0 + w || maxZ < z0 || minZ >= z0 + h) continue;
            double vx = bx - ax, vz = bz - az, len = vx * vx + vz * vz;
            for (int x = Math.max(minX, x0); x <= Math.min(maxX, x0 + w - 1); x++) {
                for (int z = Math.max(minZ, z0); z <= Math.min(maxZ, z0 + h - 1); z++) {
                    double t = len == 0 ? 0 : Math.max(0, Math.min(1, ((x - ax) * vx + (z - az) * vz) / len));
                    double dx = x - (ax + vx * t), dz = z - (az + vz * t);
                    if (dx * dx + dz * dz <= PATH_ROOM * PATH_ROOM) nearPath[(x - x0) * h + z - z0] = true;
                }
            }
        }
        for (int gx = 1; gx < w - 1; gx++) {
            for (int gz = 1; gz < h - 1; gz++) {
                int i = gx * h + gz;
                if (!known[i] || !open[i] || nearPath[i] || fromEdge[i] > BAND) continue;
                // Not where it would meet the part of the map that isn't looked at: only what's known, or the new
                // land, which follows the bank wherever it goes.
                boolean inside = true;
                for (int dx = -1; dx <= 1 && inside; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        int x = x0 + gx + dx, z = z0 + gz + dz;
                        inside &= known[(gx + dx) * h + gz + dz] || !mask.kept(x >> 4, z >> 4);
                    }
                }
                raisable[i] = inside;
            }
        }

        // From above: as high as the bank down from any open ground higher up would come, across open ground.
        float[] above = new float[n];
        for (int i = 0; i < n; i++) above[i] = known[i] && open[i] ? ground[i] : Float.NEGATIVE_INFINITY;
        // From below: no higher than a slope up from anything that stays as it is. Something built low down is taken
        // as standing at street level, whatever its walls are made of; anything built up high is part of the hill.
        float[] below = new float[n];
        for (int i = 0; i < n; i++) {
            if (raisable[i] || !known[i]) below[i] = Float.POSITIVE_INFINITY;
            else if (open[i]) below[i] = ground[i];
            else below[i] = ground[i] >= ChinetsuTerrain.GRADE + 5 ? Float.POSITIVE_INFINITY : Math.min(ground[i], ChinetsuTerrain.GRADE + 1);
        }
        for (int pass = 0; pass < 3; pass++) {
            sweepMax(above, raisable, w, h, SLOPE);
            sweepMin(below, raisable, ground, w, h, SLOPE);
        }

        Map<Long, short[]> out = new HashMap<>();
        for (Map.Entry<Long, TownMask.Columns> e : columns.entrySet()) {
            int cx = (int) (e.getKey() >> 32), cz = (int) (long) e.getKey();
            short[] was = e.getValue().ground(), now = null;
            for (int c = 0; c < 256; c++) {
                int i = ((cx << 4) + (c >> 4) - x0) * h + (cz << 4) + (c & 15) - z0;
                if (!raisable[i]) continue;
                int to = (int) Math.floor(Math.min(above[i], below[i]));
                if (to <= was[c]) continue;
                if (now == null) now = was.clone();
                now[c] = (short) to;
            }
            if (now != null) out.put(e.getKey(), now);
        }
        return out;
    }

    /**
     * Lowers each column that may change to no more than a slope up from its neighbours, both ways across the grid,
     * though never below its own ground where that's given: ground that's higher already is never taken down.
     */
    private static void sweepMin(float[] v, boolean[] may, short[] floor, int w, int h, double slope) {
        float straight = (float) slope, diagonal = (float) (slope * Math.sqrt(2));
        for (int gx = 1; gx < w - 1; gx++) {
            for (int gz = 1; gz < h - 1; gz++) {
                int i = gx * h + gz;
                if (!may[i]) continue;
                v[i] = Math.min(v[i], Math.min(Math.min(v[i - h] + straight, v[i - 1] + straight), Math.min(v[i - h - 1] + diagonal, v[i - h + 1] + diagonal)));
                if (floor != null) v[i] = Math.max(v[i], floor[i]);
            }
        }
        for (int gx = w - 2; gx >= 1; gx--) {
            for (int gz = h - 2; gz >= 1; gz--) {
                int i = gx * h + gz;
                if (!may[i]) continue;
                v[i] = Math.min(v[i], Math.min(Math.min(v[i + h] + straight, v[i + 1] + straight), Math.min(v[i + h + 1] + diagonal, v[i + h - 1] + diagonal)));
                if (floor != null) v[i] = Math.max(v[i], floor[i]);
            }
        }
    }

    /** Raises each column that may change to no less than a slope down from its neighbours, both ways across the grid. */
    private static void sweepMax(float[] v, boolean[] may, int w, int h, double slope) {
        float straight = (float) slope, diagonal = (float) (slope * Math.sqrt(2));
        for (int gx = 1; gx < w - 1; gx++) {
            for (int gz = 1; gz < h - 1; gz++) {
                int i = gx * h + gz;
                if (!may[i]) continue;
                v[i] = Math.max(v[i], Math.max(Math.max(v[i - h] - straight, v[i - 1] - straight), Math.max(v[i - h - 1] - diagonal, v[i - h + 1] - diagonal)));
            }
        }
        for (int gx = w - 2; gx >= 1; gx--) {
            for (int gz = h - 2; gz >= 1; gz--) {
                int i = gx * h + gz;
                if (!may[i]) continue;
                v[i] = Math.max(v[i], Math.max(Math.max(v[i + h] - straight, v[i + 1] - straight), Math.max(v[i + h + 1] - diagonal, v[i + h - 1] - diagonal)));
            }
        }
    }
}
