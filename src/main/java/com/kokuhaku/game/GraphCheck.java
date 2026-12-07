package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.entity.StudentEntity;
import com.kokuhaku.world.town.Graph;
import com.kokuhaku.world.town.Town;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.List;

/**
 * The waypoints came from the map, and some links between them run straight
 * through a wall or a window. Once the town's built, this walks every link on the
 * real blocks and cuts any nobody could actually walk. Anywhere that would leave
 * cut off from everywhere else keeps its link, and gets named in the log.
 */
final class GraphCheck {
    private static final int NEIGHBOURS = 14;
    private static final double REJOIN_REACH = 14;
    /** Developer testing only: say why each link was cut. */
    private static final boolean DIAG = System.getenv("KOKUHAKU_GRAPHLOG") != null;

    private GraphCheck() {
    }

    private static int root(int[] parent, int n) {
        while (parent[n] != n) {
            parent[n] = parent[parent[n]];
            n = parent[n];
        }
        return n;
    }

    static void run(ServerWorld world, Town town) {
        Graph graph = town.graph;
        StudentEntity who = Kokuhaku.STUDENT.create(world);
        if (who == null) return;
        long started = System.currentTimeMillis();
        List<int[]> cut = new ArrayList<>();
        int links = 0, retired = 0;
        java.util.Map<String, Integer> reasons = new java.util.HashMap<>();
        boolean[] off = new boolean[graph.size()];
        // A handful hang in mid-air. If it's a lot, the town isn't all there to look at yet: leave them be.
        boolean[] hanging = new boolean[graph.size()];
        int hung = 0;
        for (int n = 0; n < graph.size(); n++) if (hanging[n] = floating(world, graph.pos(n), who)) hung++;
        if (hung > graph.size() / MOST_HANGING) {
            Kokuhaku.LOG.warn("Graph check: {} of {} waypoints have nothing under them, so none are retired for it", hung, graph.size());
            java.util.Arrays.fill(hanging, false);
        }
        // Nobody walks along the top of a hedge, a railing or a window.
        for (int n = 0; n < graph.size(); n++) {
            var under = world.getBlockState(graph.pos(n).down()).getBlock();
            boolean onTop = under instanceof net.minecraft.block.LeavesBlock || under instanceof net.minecraft.block.PaneBlock || under instanceof net.minecraft.block.FenceBlock
                    || com.kokuhaku.world.town.Furniture.at(world, graph.pos(n).down());
            // Nor in mid-air over a bed or a rug, a floor up from where the floor really is.
            boolean floating = !onTop && hanging[n];
            if (!onTop && !floating) continue;
            String why = floating ? "floating over " : "retired on ";
            if (DIAG && reasons.merge(why + net.minecraft.registry.Registries.BLOCK.getId(under).getPath(), 1, Integer::sum) % 40 == 1) dump(world, graph.pos(n), graph.pos(n));
            // Cut like any unwalkable link, so that if this was a room's only way out the link goes back below.
            for (int b : new ArrayList<>(graph.neighbours(n))) {
                graph.unlink(n, b);
                cut.add(new int[]{n, b, 1});
            }
            retired++;
            off[n] = true;
        }
        Kokuhaku.LOG.info("Places moved off the furniture: {}", town.offTheFurniture());
        for (int a = 0; a < graph.size(); a++) {
            Vec3d from = Vec3d.ofBottomCenter(graph.pos(a));
            for (int b : graph.neighbours(a)) {
                if (b < a) continue;
                links++;
                if (WalkRoute.walkable(world, from, Vec3d.ofBottomCenter(graph.pos(b)), who)) continue;
                if (DIAG) reasons.merge(WalkRoute.whyNot(world, from, Vec3d.ofBottomCenter(graph.pos(b)), who), 1, Integer::sum);
                graph.unlink(a, b);
                cut.add(new int[]{a, b});
            }
        }
        int[] parent = new int[graph.size()];
        for (int n = 0; n < parent.length; n++) parent[n] = n;
        for (int a = 0; a < graph.size(); a++) for (int b : graph.neighbours(a)) parent[root(parent, a)] = root(parent, b);
        // A waypoint by a window was often joined to the street outside. Join it to the room it's really in.
        int rejoined = 0;
        for (int n = 0; n < graph.size(); n++) {
            for (int other : graph.nearestFew(Vec3d.ofBottomCenter(graph.pos(n)), NEIGHBOURS)) {
                if (root(parent, n) == root(parent, other) || graph.pos(n).getSquaredDistance(graph.pos(other)) > REJOIN_REACH * REJOIN_REACH) continue;
                if (!WalkRoute.walkable(world, Vec3d.ofBottomCenter(graph.pos(n)), Vec3d.ofBottomCenter(graph.pos(other)), who)) continue;
                graph.link(n, other);
                parent[root(parent, n)] = root(parent, other);
                rejoined++;
            }
        }
        for (int pass = 0, more = 1; pass < 3 && more > 0; pass++) rejoined += more = farther(world, graph, parent, off, who);
        // Anything still on its own keeps its old link, because being stranded is worse. There should be none.
        int kept = 0;
        for (int[] link : cut) {
            if (link.length > 2 || root(parent, link[0]) == root(parent, link[1])) continue;
            parent[root(parent, link[0])] = root(parent, link[1]);
            graph.link(link[0], link[1]);
            if (kept++ < 12 || DIAG) Kokuhaku.LOG.info("Link kept, nothing else reaches it: {} to {}{}", graph.pos(link[0]).toShortString(), graph.pos(link[1]).toShortString(),
                    DIAG ? " (" + WalkRoute.whyNot(world, Vec3d.ofBottomCenter(graph.pos(link[0])), Vec3d.ofBottomCenter(graph.pos(link[1])), who) + ")" : "");
            if (DIAG && kept <= 40) dump(world, graph.pos(link[0]), graph.pos(link[1]));
        }
        // A point on top of something stays retired, unless it was a room's only way out: a flat whose doorway
        // waypoint sat on a mat or a step would otherwise be an island nobody could route out of, or into.
        int[] size = new int[graph.size()];
        for (int n = 0; n < size.length; n++) size[root(parent, n)]++;
        int main = 0;
        for (int n = 0; n < size.length; n++) if (size[n] > size[main]) main = n;
        for (int pass = 0; pass < 3; pass++) {
            for (int[] link : cut) {
                if (link.length < 3) continue;
                int a = root(parent, link[0]), b = root(parent, link[1]), m = root(parent, main);
                if (a == b) continue;
                boolean stranded = a != m && size[a] > 1 || b != m && size[b] > 1;
                if (!stranded) continue;
                parent[a] = b;
                size[b] += size[a];
                graph.link(link[0], link[1]);
                if (kept++ < 12) Kokuhaku.LOG.info("Link kept, a room's only way out: {} to {}", graph.pos(link[0]).toShortString(), graph.pos(link[1]).toShortString());
            }
        }
        who.discard();
        if (DIAG) reasons.entrySet().stream().sorted((x, y) -> y.getValue() - x.getValue()).limit(60).forEach(r -> Kokuhaku.LOG.info("GRAPH cut {}: {}", r.getValue(), r.getKey()));
        Kokuhaku.LOG.info("Graph check: {} points on top of things retired, {} links, {} cut as unwalkable, {} rejoined properly, {} kept as they were, {} ms", retired, links, cut.size() - kept, rejoined, kept, System.currentTimeMillis() - started);
        Kokuhaku.LOG.info("Homes whose spot indoors had no room to stand: {}", roomToStand(world, town));
    }

    /** How far off the ground a waypoint can be and still be where someone stands: a slab or a stair's half step either way. */
    private static final double BELOW = 0.7, ABOVE = 1.05;
    private static final int MOST_HANGING = 4;

    /** Nothing to stand on near enough below it: the map's walking was worked out before a room was furnished. */
    private static boolean floating(ServerWorld world, BlockPos at, StudentEntity who) {
        Double g = WalkRoute.ground(world, at.getX() + 0.5, at.getZ() + 0.5, at.getY(), who);
        return g == null || g < at.getY() - BELOW || g > at.getY() + ABOVE;
    }

    /** Developer testing only: the blocks round a link, a layer at a time, each block by the first letters of its name. */
    private static void dump(ServerWorld world, BlockPos a, BlockPos b) {
        int x1 = Math.min(a.getX(), b.getX()) - 3, x2 = Math.max(a.getX(), b.getX()) + 3, z1 = Math.min(a.getZ(), b.getZ()) - 3, z2 = Math.max(a.getZ(), b.getZ()) + 3;
        java.util.Map<String, String> key = new java.util.TreeMap<>();
        StringBuilder out = new StringBuilder("GRAPH blocks x " + x1 + ".." + x2 + " z " + z1 + ".." + z2 + ", A " + a.toShortString() + " B " + b.toShortString());
        for (int y = Math.min(a.getY(), b.getY()) - 1; y <= Math.max(a.getY(), b.getY()) + 1; y++) {
            out.append("\n y").append(y).append(':');
            for (int z = z1; z <= z2; z++) {
                out.append("\n  ");
                for (int x = x1; x <= x2; x++) {
                    BlockPos p = new BlockPos(x, y, z);
                    var state = world.getBlockState(p);
                    String id = net.minecraft.registry.Registries.BLOCK.getId(state.getBlock()).getPath();
                    String c = state.isAir() ? " ." : id.length() >= 2 ? id.substring(0, 2) : id + " ";
                    if (p.equals(a)) c = "AA";
                    else if (p.equals(b)) c = "BB";
                    else if (!state.isAir()) key.merge(c, id, (o, n) -> o.contains(n) ? o : o + "/" + n);
                    out.append(c).append(' ');
                }
            }
        }
        out.append("\n key ").append(key);
        Kokuhaku.LOG.info(out.toString());
    }

    private static final int FAR_CANDIDATES = 40, FAR_TRIES = 24;
    private static final double FAR_REACH = 24, FAR_RISE = 9;

    /**
     * Anywhere still cut off (a flat upstairs whose stairs were waypoints off to one side, a room behind a table) is
     * tried against waypoints further off before falling back on a link that can't be walked: the nearest pairs
     * first, one way in is enough. How many it joined.
     */
    private static int farther(ServerWorld world, Graph graph, int[] parent, boolean[] off, StudentEntity who) {
        int[] size = new int[graph.size()];
        for (int n = 0; n < size.length; n++) size[root(parent, n)]++;
        int main = 0;
        for (int n = 0; n < size.length; n++) if (size[n] > size[main]) main = n;
        java.util.Map<Integer, List<Integer>> islands = new java.util.HashMap<>();
        for (int n = 0; n < graph.size(); n++) {
            int r = root(parent, n);
            if (r == root(parent, main) || off[n]) continue;
            islands.computeIfAbsent(r, k -> new ArrayList<>()).add(n);
        }
        int joined = 0;
        for (List<Integer> island : islands.values()) {
            List<double[]> pairs = new ArrayList<>();
            for (int n : island) {
                BlockPos at = graph.pos(n);
                for (int other : graph.nearestFew(Vec3d.ofBottomCenter(at), FAR_CANDIDATES)) {
                    BlockPos there = graph.pos(other);
                    if (root(parent, other) == root(parent, n) || graph.neighbours(other).isEmpty()) continue;
                    if (Math.abs(there.getY() - at.getY()) > FAR_RISE || at.getSquaredDistance(there) > FAR_REACH * FAR_REACH) continue;
                    pairs.add(new double[]{at.getSquaredDistance(there), n, other});
                }
            }
            pairs.sort((x, y) -> Double.compare(x[0], y[0]));
            for (int i = 0; i < Math.min(FAR_TRIES, pairs.size()); i++) {
                int n = (int) pairs.get(i)[1], other = (int) pairs.get(i)[2];
                if (root(parent, n) == root(parent, other)) break;
                if (!WalkRoute.walkable(world, Vec3d.ofBottomCenter(graph.pos(n)), Vec3d.ofBottomCenter(graph.pos(other)), who)) continue;
                graph.link(n, other);
                parent[root(parent, n)] = root(parent, other);
                joined++;
                if (DIAG) Kokuhaku.LOG.info("GRAPH joined {} to {} from further off", graph.pos(n).toShortString(), graph.pos(other).toShortString());
                break;
            }
        }
        return joined;
    }

    /** Most spots a home's kept for its family are near the bed. Some were under a low ceiling, so whoever lived there was pushed up onto the roof. */
    private static final int HOME_REACH = 8;

    /** Moves each home's indoor spot to the nearest one with room to stand, in the same room if it can. How many it moved. */
    private static int roomToStand(ServerWorld world, Town town) {
        Graph graph = town.graph;
        int moved = 0;
        for (int i = 0; i < town.homes.size(); i++) {
            Town.Home h = town.homes.get(i);
            if (h.inside() < 0 || h.inside() >= graph.size()) continue;
            BlockPos at = graph.pos(h.inside());
            if (RunManager.standable(world, at) && !graph.neighbours(h.inside()).isEmpty()) continue;
            int best = -1;
            double closest = Double.MAX_VALUE;
            for (int n = 0; n < graph.size(); n++) {
                BlockPos p = graph.pos(n);
                if (graph.neighbours(n).isEmpty() || Math.abs(p.getY() - at.getY()) > 2) continue;
                double gap = p.getSquaredDistance(at) - (h.containsBlock(p) ? HOME_REACH * HOME_REACH : 0);
                if (p.getSquaredDistance(at) > HOME_REACH * HOME_REACH * 4 || gap >= closest || !RunManager.standable(world, p)) continue;
                closest = gap;
                best = n;
            }
            if (best < 0) continue;
            town.homes.set(i, new Town.Home(h.index(), h.district(), best, h.bedHead(), h.bedFoot(), h.a(), h.b()));
            moved++;
        }
        return moved;
    }
}
