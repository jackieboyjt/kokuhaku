package com.kokuhaku.game;

import com.kokuhaku.world.town.Town;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.DoorBlock;
import net.minecraft.block.FenceGateBlock;
import net.minecraft.block.PaneBlock;
import net.minecraft.entity.Entity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.RaycastContext;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Lays a walk out on the map itself. The waypoints can be ten blocks apart, so
 * the line between two of them may cut a corner or hang in the air over a
 * flight of steps. This walks every leg a step at a time, standing on what's
 * really there, and goes round anything that's in the way.
 */
final class WalkRoute {
    private static final int CANDIDATES = 30;
    private static final double STEP = 0.5, CHECK = 0.25, RADIUS = 0.28, TOP = 1.75;
    /** Routes keep this far off anything, so the rounded corners don't graze it. */
    private static final double CLEARANCE = 0.42, SNUG = 0.31;
    /** Anything lower than this is something you step up onto, not a wall. */
    private static final double KNEE = 0.62;
    private static final double RAY_UP = 1.2, RAY_DOWN = 1.6, BIGGEST_STEP = 1.1;
    private static final int SEARCH_MARGIN = 10, SEARCH_LIMIT = 8000, SMOOTHING = 2;
    /** A leg longer than this (in blocks, across and along) isn't fitted to the ground; nor is a route past this many points. */
    private static final int LONGEST_LEG = 96, MOST_POINTS = 4000;
    /** How far a straight line is tried in one go, how finely it's shortened, and how much corners are eased. */
    private static final int LONGEST_LINE = 100, SHORTEN_BY = 6, ROUNDING = 3;
    private static final int[][] DIRECTIONS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};

    private record Cell(int x, int y, int z) {
    }

    private WalkRoute() {
    }

    /** A door anyone can open, or a gate in a fence: a way through, even shut. */
    private static boolean swings(ServerWorld world, BlockPos pos, BlockState state) {
        if (state.getBlock() instanceof DoorBlock) return state.isIn(net.minecraft.registry.tag.BlockTags.WOODEN_DOORS);
        return state.getBlock() instanceof FenceGateBlock && com.kokuhaku.world.town.Furniture.gateway(world, pos, state);
    }

    /** The height of whatever you'd be standing on here, near a height you're already at. Null over a drop. */
    static Double ground(ServerWorld world, double x, double z, double near, Entity who) {
        for (double up : new double[]{0.3, 1.3}) {
            BlockPos at = BlockPos.ofFloored(x, near + up, z);
            if (swings(world, at, world.getBlockState(at))) return near;
        }
        Vec3d from = new Vec3d(x, near + RAY_UP, z), to = new Vec3d(x, near - RAY_DOWN, z);
        BlockHitResult hit = world.raycast(new RaycastContext(from, to, RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, who));
        // Nobody walks along the top of a hedge, a railing or a window.
        if (hit.getType() == HitResult.Type.MISS) return null;
        var top = world.getBlockState(hit.getBlockPos()).getBlock();
        if (top instanceof PaneBlock || top instanceof net.minecraft.block.LeavesBlock || top instanceof net.minecraft.block.FenceBlock) return null;
        if (com.kokuhaku.world.town.Furniture.at(world, hit.getBlockPos())) return null;
        return hit.getPos().y;
    }

    /** Whether a body fits here: the steps at your feet don't count, and doors open. */
    static boolean fits(ServerWorld world, double x, double y, double z) {
        return fits(world, x, y, z, RADIUS);
    }

    private static boolean fits(ServerWorld world, double x, double y, double z, double radius) {
        Box body = new Box(x - radius, y + KNEE, z - radius, x + radius, y + TOP, z + radius);
        for (BlockPos pos : BlockPos.iterate(BlockPos.ofFloored(body.minX, body.minY, body.minZ), BlockPos.ofFloored(body.maxX, body.maxY, body.maxZ))) {
            BlockState state = world.getBlockState(pos);
            if (swings(world, pos, state)) continue;
            // Thin to look at, but nobody goes through them or squeezes past: it's a wall.
            if (state.getBlock() instanceof PaneBlock) {
                if (new Box(pos).intersects(body)) return false;
                continue;
            }
            VoxelShape shape = state.getCollisionShape(world, pos);
            if (shape.isEmpty()) continue;
            for (Box part : shape.getBoundingBoxes()) if (part.offset(pos).intersects(body)) return false;
        }
        return true;
    }

    /** The straight line between two points, on the ground, if a body can really walk it. Null if it can't. */
    private static List<Vec3d> straight(ServerWorld world, Vec3d a, Vec3d b, Entity who) {
        return straight(world, a, b, who, CLEARANCE, false);
    }

    /** Whether someone could stand there and get there from here: a tighter fit than a route needs. */
    static boolean reachable(ServerWorld world, Vec3d from, Vec3d to, Entity who) {
        return straight(world, from, to, who, RADIUS, true) != null;
    }

    /** Whether a body can really get from one to the other, on the ground, with what's actually built there. */
    static boolean walkable(ServerWorld world, Vec3d a, Vec3d b, Entity who) {
        return straight(world, a, b, who, RADIUS, false) != null || around(world, a, b, who) != null;
    }

    /** The nearest waypoint you can walk to from here: the closest one can be the far side of a window. */
    static int startNode(ServerWorld world, Town town, Vec3d at, Entity who) {
        List<Integer> near = town.graph.nearestFew(at, CANDIDATES);
        // A point the graph check cut loose (it was on top of a table or a hedge) leads nowhere: every way from it
        // comes back as "no way", and whoever started there would stand in their room all day.
        for (int n : near) {
            if (town.graph.neighbours(n).isEmpty()) continue;
            if (straight(world, at, Vec3d.ofBottomCenter(town.graph.pos(n)), who, RADIUS, false) != null) return n;
        }
        for (int n : near) if (!town.graph.neighbours(n).isEmpty()) return n;
        return near.get(0);
    }

    /**
     * The waypoints from here to there. The nearest one you can walk to can be in a corner of the map that doesn't
     * join up with where you're going (one room of a house upstairs, say), and then the way is no way at all: try the
     * next nearest you can get to on foot, until one leads there.
     */
    private static List<Integer> waypoints(ServerWorld world, Town town, Vec3d at, Entity who, int to) {
        int first = startNode(world, town, at, who);
        List<Integer> way = town.graph.path(first, to);
        if (way.size() > 1 || first == to) return way;
        int tries = 0;
        for (int n : town.graph.nearestFew(at, CANDIDATES)) {
            if (n == first || town.graph.neighbours(n).isEmpty() || tries++ >= OTHER_STARTS) continue;
            if (!walkable(world, at, Vec3d.ofBottomCenter(town.graph.pos(n)), who)) continue;
            List<Integer> other = town.graph.path(n, to);
            if (other.size() > 1 || n == to) return other;
        }
        return way;
    }

    private static final int OTHER_STARTS = 12;

    /** A player's way, for the same. */
    static List<Vec3d> routeTo(net.minecraft.server.network.ServerPlayerEntity p, Town town, int to) {
        List<Vec3d> points = new ArrayList<>(List.of(p.getPos()));
        for (int n : waypoints(p.getServerWorld(), town, p.getPos(), p, to)) points.add(Vec3d.ofBottomCenter(town.graph.pos(n)));
        return points;
    }

    /** A student's way from where they're standing to a waypoint. */
    static List<Vec3d> routeFor(com.kokuhaku.entity.StudentEntity e, Town town, int to) {
        List<Vec3d> points = new ArrayList<>();
        for (int n : waypoints((ServerWorld) e.getWorld(), town, e.getPos(), e, to)) points.add(Vec3d.ofBottomCenter(town.graph.pos(n)));
        return points;
    }

    /** Grass, earth and gravel: walkable, but not where anyone walks to school. */
    static boolean offThePavement(ServerWorld world, double x, double y, double z) {
        BlockState under = world.getBlockState(BlockPos.ofFloored(x, y - 0.3, z));
        return under.isOf(Blocks.GRASS_BLOCK) || under.isOf(Blocks.DIRT) || under.isOf(Blocks.COARSE_DIRT) || under.isOf(Blocks.GRAVEL) || under.isOf(Blocks.SAND);
    }

    private static List<Vec3d> straight(ServerWorld world, Vec3d a, Vec3d b, Entity who, double radius, boolean paved) {
        return straight(world, a, b, who, radius, paved, false);
    }

    private static List<Vec3d> straight(ServerWorld world, Vec3d a, Vec3d b, Entity who, double radius, boolean paved, boolean overTheRoad) {
        double length = Math.sqrt(a.squaredDistanceTo(b.x, a.y, b.z));
        int steps = Math.max(1, (int) Math.ceil(length / CHECK));
        int every = Math.max(1, (int) Math.round(STEP / CHECK));
        List<Vec3d> out = new ArrayList<>();
        double y = a.y;
        for (int i = 0; i <= steps; i++) {
            double t = i / (double) steps, x = a.x + (b.x - a.x) * t, z = a.z + (b.z - a.z) * t;
            Double g = ground(world, x, z, y, who);
            if (g == null || Math.abs(g - y) > BIGGEST_STEP || !fits(world, x, g, z, radius) || !overTheRoad && isRoad(world, x, z) || ditch(g, a, b)) return null;
            if (paved && (offThePavement(world, x, g, z) || Railway.nearLine(x))) return null;
            y = g;
            if (i % every == 0 || i == steps) out.add(new Vec3d(x, y, z));
        }
        // Along one floor to the spot right over (or under) the far point isn't getting there: the stairs are the way.
        if (Math.abs(y - b.y) > OTHER_FLOOR) return null;
        return out;
    }

    /** A straight line that ends this far above or below where it was going has gone along the wrong floor. */
    private static final double OTHER_FLOOR = 1.6;

    private static boolean inSchool(Vec3d p) {
        return p.x >= com.kokuhaku.world.town.School.WEST_X1 && p.x < com.kokuhaku.world.town.School.EAST_X2 + 1
                && p.z >= com.kokuhaku.world.town.School.NORTH && p.z < com.kokuhaku.world.town.School.SOUTH + 1;
    }

    /** Developer testing only: how a leg goes, the straight way (with a route's clearance) and round about. */
    static String legReport(ServerWorld world, Vec3d a, Vec3d b, Entity who) {
        List<Vec3d> line = straight(world, a, b, who);
        List<Vec3d> round = line == null ? around(world, a, b, who) : null;
        return (line != null ? "straight" : round != null ? "around " + round.size() : "NONE (" + whyNot(world, a, b, who) + ")");
    }

    /** Developer testing only: why a straight line between two points can't be walked, or null if it can. */
    static String whyNot(ServerWorld world, Vec3d a, Vec3d b, Entity who) {
        double length = Math.sqrt(a.squaredDistanceTo(b.x, a.y, b.z));
        int steps = Math.max(1, (int) Math.ceil(length / CHECK));
        double y = a.y;
        for (int i = 0; i <= steps; i++) {
            double t = i / (double) steps, x = a.x + (b.x - a.x) * t, z = a.z + (b.z - a.z) * t;
            Double g = ground(world, x, z, y, who);
            if (g == null) {
                BlockHitResult hit = world.raycast(new RaycastContext(new Vec3d(x, y + RAY_UP, z), new Vec3d(x, y - RAY_DOWN, z), RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, who));
                return hit.getType() == HitResult.Type.MISS ? "drop" : "on " + name(world.getBlockState(hit.getBlockPos()));
            }
            if (Math.abs(g - y) > BIGGEST_STEP) return "step " + (Math.round((g - y) * 10) / 10.0);
            if (ditch(g, a, b)) return "ditch";
            if (isRoad(world, x, z)) return "road";
            if (!fits(world, x, g, z, RADIUS)) {
                Box body = new Box(x - RADIUS, g + KNEE, z - RADIUS, x + RADIUS, g + TOP, z + RADIUS);
                for (BlockPos pos : BlockPos.iterate(BlockPos.ofFloored(body.minX, body.minY, body.minZ), BlockPos.ofFloored(body.maxX, body.maxY, body.maxZ))) {
                    BlockState state = world.getBlockState(pos);
                    if (!swings(world, pos, state) && !state.getCollisionShape(world, pos).isEmpty()) return "into " + name(state);
                }
                return "into ?";
            }
            y = g;
        }
        if (Math.abs(y - b.y) > OTHER_FLOOR) return "other floor " + (Math.round((y - b.y) * 10) / 10.0);
        return null;
    }

    private static String name(BlockState state) {
        return net.minecraft.registry.Registries.BLOCK.getId(state.getBlock()).getPath();
    }

    /** Every block you could stand on near this leg, searched outwards until it reaches the far end. */
    private static List<Vec3d> around(ServerWorld world, Vec3d a, Vec3d b, Entity who) {
        List<Vec3d> roomy = around(world, a, b, who, CLEARANCE);
        // Between the furniture in a kitchen there may be only just room: a way you brush past things beats none.
        return roomy != null ? roomy : around(world, a, b, who, SNUG);
    }

    /** Round a house's corner on the pavement, rather than up over its front step and down again, unless that's much further. */
    private static List<Vec3d> around(ServerWorld world, Vec3d a, Vec3d b, Entity who, double clearance) {
        List<Vec3d> any = around(world, a, b, who, clearance, BIGGEST_STEP);
        if (any == null || Math.abs(a.y - b.y) > LEVEL) return any;
        List<Vec3d> level = around(world, a, b, who, clearance, LEVEL);
        return level != null && level.size() <= any.size() + STEPS_SAVED ? level : any;
    }

    private static final double LEVEL = 0.1;
    private static final int STEPS_SAVED = 4;

    private static List<Vec3d> around(ServerWorld world, Vec3d a, Vec3d b, Entity who, double clearance, double biggestStep) {
        Double startY = ground(world, a.x, a.z, a.y, who);
        if (startY == null) return null;
        int goalX = (int) Math.floor(b.x), goalZ = (int) Math.floor(b.z);
        int minX = (int) Math.floor(Math.min(a.x, b.x)) - SEARCH_MARGIN, maxX = (int) Math.floor(Math.max(a.x, b.x)) + SEARCH_MARGIN;
        int minZ = (int) Math.floor(Math.min(a.z, b.z)) - SEARCH_MARGIN, maxZ = (int) Math.floor(Math.max(a.z, b.z)) + SEARCH_MARGIN;
        Cell start = new Cell((int) Math.floor(a.x), (int) Math.floor(startY + 0.01), (int) Math.floor(a.z));
        Map<Cell, Cell> came = new HashMap<>();
        Map<Cell, Double> heights = new HashMap<>();
        ArrayDeque<Cell> queue = new ArrayDeque<>(List.of(start));
        came.put(start, start);
        heights.put(start, startY);
        while (!queue.isEmpty() && came.size() < SEARCH_LIMIT) {
            Cell at = queue.poll();
            if (at.x() == goalX && at.z() == goalZ && Math.abs(heights.get(at) - b.y) < 1.6) {
                List<Vec3d> out = new ArrayList<>();
                for (Cell c = at; c != start; c = came.get(c)) out.add(new Vec3d(c.x() + 0.5, heights.get(c), c.z() + 0.5));
                out.add(a);
                Collections.reverse(out);
                return out;
            }
            double y = heights.get(at);
            for (int[] d : DIRECTIONS) {
                int x = at.x() + d[0], z = at.z() + d[1];
                if (x < minX || x > maxX || z < minZ || z > maxZ) continue;
                Double g = ground(world, x + 0.5, z + 0.5, y, who);
                if (g == null || Math.abs(g - y) > biggestStep || !fits(world, x + 0.5, g, z + 0.5, clearance) || isRoad(world, x + 0.5, z + 0.5) || ditch(g, a, b)) continue;
                // No cutting across the corner of a wall.
                if (d[0] != 0 && d[1] != 0 && (!fits(world, at.x() + 0.5, y, z + 0.5) || !fits(world, x + 0.5, y, at.z() + 0.5))) continue;
                Cell next = new Cell(x, (int) Math.floor(g + 0.01), z);
                if (came.containsKey(next)) continue;
                came.put(next, at);
                heights.put(next, g);
                queue.add(next);
            }
        }
        return null;
    }

    private static boolean isRoad(ServerWorld world, double x, double z) {
        return Town.isRoad(world, (int) Math.floor(x), (int) Math.floor(z));
    }

    /**
     * Down below the street (the railway's bed, a drain, a gap by the kerb) when neither end of the walk is: nobody
     * climbs down into one to get along the street, and it was where people ended up stuck.
     */
    private static boolean ditch(double g, Vec3d a, Vec3d b) {
        return g < STREET_LEVEL - 0.1 && g < Math.min(a.y, b.y) - DIP;
    }

    private static final double STREET_LEVEL = 22, DIP = 0.6;

    /**
     * Waypoints wander from side to side of a pavement, and nobody walks like
     * that. From each point this takes the longest straight line the walls
     * allow, so the route only turns where a person would have to.
     */
    private static List<Vec3d> straighten(ServerWorld world, List<Vec3d> route, Entity who) {
        List<Vec3d> out = new ArrayList<>(List.of(route.get(0)));
        int at = 0;
        while (at < route.size() - 1) {
            int to = Math.min(route.size() - 1, at + LONGEST_LINE);
            List<Vec3d> line = null;
            for (; to > at + 1; to -= SHORTEN_BY) {
                // Only the waypoints go over the rails; a straight line never gets to choose where.
                line = straight(world, route.get(at), route.get(to), who, CLEARANCE, true);
                if (line != null) break;
            }
            if (line == null) {
                to = at + 1;
                line = List.of(route.get(to));
            }
            out.addAll(line);
            at = to;
        }
        return out;
    }

    /**
     * Takes the corners the way feet do, unless that would put you in something, or over nothing: a corner pulled in
     * by the kerb or the railway bed's edge left a point over the drop or out on the road, and with no pathfinder
     * between laid points, whoever followed it walked off the edge.
     */
    private static List<Vec3d> eased(ServerWorld world, List<Vec3d> route, Entity who) {
        List<Vec3d> out = new ArrayList<>();
        for (int i = 0; i < route.size(); i++) {
            int from = Math.max(0, i - ROUNDING), to = Math.min(route.size() - 1, i + ROUNDING);
            double x = 0, z = 0;
            for (int n = from; n <= to; n++) {
                x += route.get(n).x;
                z += route.get(n).z;
            }
            Vec3d p = route.get(i);
            double ax = x / (to - from + 1), az = z / (to - from + 1);
            out.add(easedOnto(world, p, ax, az, who));
        }
        return out;
    }

    /** The rounded point, standing on real ground near the height of the one it replaces; or the original if not. */
    private static Vec3d easedOnto(ServerWorld world, Vec3d p, double ax, double az, Entity who) {
        Double g = ground(world, ax, az, p.y, who);
        if (g == null || Math.abs(g - p.y) > EASED_STEP || !fits(world, ax, g, az) || ditch(g, p, p)) return p;
        // A point that was already out on a crossing leg may stay on the road; nothing else is pulled onto it.
        if (isRoad(world, ax, az) && !isRoad(world, p.x, p.z)) return p;
        return new Vec3d(ax, g, az);
    }

    /** Rounding a corner never takes you up or down more than a slab or a stair. */
    private static final double EASED_STEP = 0.6;

    /**
     * Up and down the school's stairs on the left, not all down the middle: with everyone on the one line, the ones
     * going up met the ones coming down head on, and between lessons the stairs jammed.
     */
    private static List<Vec3d> keptLeft(ServerWorld world, List<Vec3d> route) {
        List<Vec3d> out = new ArrayList<>(route.size());
        for (int i = 0; i < route.size(); i++) {
            Vec3d p = route.get(i);
            double dz = route.get(Math.min(route.size() - 1, i + 2)).z - route.get(Math.max(0, i - 2)).z;
            double lane = dz == 0 ? Double.NaN : com.kokuhaku.world.town.School.stairLane(p.x, p.z, dz < 0);
            boolean onStairs = world.getBlockState(BlockPos.ofFloored(p.x, p.y - 0.3, p.z)).getBlock() instanceof net.minecraft.block.StairsBlock;
            out.add(!Double.isNaN(lane) && onStairs && fits(world, lane, p.y, p.z) ? new Vec3d(lane, p.y, p.z) : p);
        }
        return out;
    }

    /**
     * A leg's points on the end of the walk so far. Every leg starts where the last one finished, and that point twice
     * over made a walk twice as many points each time it was laid out again: someone stuck by the railway, asking for
     * their way over and over, ended up with thousands in the same few blocks.
     */
    private static void onTo(List<Vec3d> route, List<Vec3d> leg) {
        for (Vec3d p : leg) {
            if (!route.isEmpty() && route.get(route.size() - 1).squaredDistanceTo(p) < SAME_SPOT * SAME_SPOT) continue;
            route.add(p);
        }
    }

    private static final double SAME_SPOT = 0.01;

    /** The whole walk, a short step at a time, on the ground. */
    static List<Vec3d> fit(ServerWorld world, List<Vec3d> waypoints, Entity who) {
        List<Vec3d> route = new ArrayList<>();
        Vec3d at = waypoints.get(0);
        Double first = ground(world, at.x, at.z, at.y, who);
        if (first != null) at = new Vec3d(at.x, first, at.z);
        route.add(at);
        for (int i = 1; i < waypoints.size(); i++) {
            Vec3d next = waypoints.get(i);
            // Someone a long way from the next point (put somewhere by a scene, say) isn't walked there half a block at
            // a time across the map: every step of that loads the ground under it, and a long enough line froze the
            // game and filled its memory. They go straight for it, as they always did, and so does a route that's
            // somehow got far too long.
            if (Math.abs(next.x - at.x) + Math.abs(next.z - at.z) > LONGEST_LEG || route.size() > MOST_POINTS) {
                route.add(next);
                at = next;
                continue;
            }
            List<Vec3d> leg = straight(world, at, next, who);
            if (leg == null) {
                List<Vec3d> cells = around(world, at, next, who);
                // Only just room for a body (past the posts of a level crossing, say), or over a side street with no
                // crossing marked: straight on, on the ground, as anyone would. Leaving the leg out instead had the walk
                // cut a line through the air to wherever the next one that could be walked was, a hundred blocks on, a
                // block up off the pavement and along the kerb.
                List<Vec3d> across = cells == null ? straight(world, at, next, who, RADIUS, false, true) : null;
                if (across != null) {
                    onTo(route, across);
                    at = route.get(route.size() - 1);
                    continue;
                }
                if (cells == null) {
                    // Nothing on the ground reaches it: leave this leg out and aim for the one after. In the school,
                    // not past the stairs: skipping every leg from somewhere awkward upstairs had them walk at the
                    // outside wall, for the gate three floors down beyond it.
                    if (i < waypoints.size() - 1 && !(inSchool(at) && Math.abs(waypoints.get(i + 1).y - at.y) > OTHER_FLOOR)) continue;
                    cells = List.of(at, next);
                }
                leg = new ArrayList<>();
                for (int c = 1; c < cells.size(); c++) {
                    List<Vec3d> piece = straight(world, cells.get(c - 1), cells.get(c), who);
                    leg.addAll(piece != null ? piece : List.of(cells.get(c)));
                }
            }
            onTo(route, leg);
            at = route.get(route.size() - 1);
        }
        route = keptLeft(world, eased(world, straighten(world, route, who), who));
        // Steps are sudden, but a walk up them isn't.
        List<Vec3d> smooth = new ArrayList<>();
        for (int i = 0; i < route.size(); i++) {
            double y = 0;
            int from = Math.max(0, i - SMOOTHING), to = Math.min(route.size() - 1, i + SMOOTHING);
            for (int n = from; n <= to; n++) y += route.get(n).y;
            Vec3d p = route.get(i);
            smooth.add(new Vec3d(p.x, y / (to - from + 1), p.z));
        }
        return smooth;
    }
}
