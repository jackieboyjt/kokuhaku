package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.world.town.Town;
import net.minecraft.block.AnvilBlock;
import net.minecraft.block.BedBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.DoorBlock;
import net.minecraft.block.StairsBlock;
import net.minecraft.block.FenceGateBlock;
import net.minecraft.block.TrapdoorBlock;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The whole of a home, not just the bedroom: downstairs, the kitchen, the hall by the front door. It's
 * worked out room by room. A room is everywhere you can get to without going through a door or out
 * under the sky. From the bedroom, each door that isn't a way out to the street leads one room further
 * on. A room is yours if it's fewer doors from your bed than from anyone else's, so next door is never
 * yours. One just as near to someone else's bed as to yours is yours too only if it's lived in (somewhere
 * to sit, a table, a bed): two bedrooms over one living room share it, but the stairwell in a block of
 * flats belongs to nobody.
 */
public final class Interior {
    /** How far from the bed a home can reach, across and up or down, and the most of it there can be. */
    private static final int REACH = 18, STOREYS = 9, MOST = 16000;

    /** Each home's own cells, by its index. */
    private static final Map<Integer, Set<BlockPos>> homes = new HashMap<>();

    private Interior() {
    }

    static void clear() {
        homes.clear();
    }

    static boolean prepared() {
        return !homes.isEmpty();
    }

    /** Whether someone standing (or sitting) here is anywhere in this home. The bedroom always counts. */
    static boolean contains(Town.Home home, Vec3d pos) {
        if (home.contains(pos)) return true;
        Set<BlockPos> in = homes.get(home.index());
        if (in == null) return false;
        // Your feet's block, or above it: sat down, your feet are under the floor and your hips are in the sofa.
        BlockPos at = BlockPos.ofFloored(pos.x, pos.y + 0.05, pos.z);
        return in.contains(at) || in.contains(at.up()) || in.contains(at.up(2));
    }

    /** Every open cell of this home (air a person could be in), or nothing if it hasn't been worked out. */
    static Set<BlockPos> cells(Town.Home home) {
        Set<BlockPos> in = homes.get(home.index());
        return in == null ? Set.of() : java.util.Collections.unmodifiableSet(in);
    }

    /** Developer testing only: how big a home came out, and over which floors. */
    static String describe(Town.Home home) {
        Set<BlockPos> in = homes.get(home.index());
        if (in == null || in.isEmpty()) return "nothing";
        int low = in.stream().mapToInt(BlockPos::getY).min().orElse(0), high = in.stream().mapToInt(BlockPos::getY).max().orElse(0);
        return in.size() + " cells, y " + low + " to " + high;
    }

    /** Whether this block is in some other home than this one, and not in this one too. */
    static boolean someoneElses(Town.Home mine, BlockPos p) {
        Set<BlockPos> ours = homes.get(mine.index());
        if (ours != null && ours.contains(p)) return false;
        for (Map.Entry<Integer, Set<BlockPos>> home : homes.entrySet()) {
            if (home.getKey() != mine.index() && home.getValue().contains(p)) return true;
        }
        return false;
    }

    /** Every home in the town, once its front doors are known: how many doors each cell is from each bed, then whose it is. */
    static void prepare(ServerWorld world, List<Town.Home> all, Collection<BlockPos> frontDoors) {
        long started = System.currentTimeMillis();
        Set<BlockPos> ways = new HashSet<>();
        for (BlockPos door : frontDoors) {
            ways.add(door);
            ways.add(door.up());
        }
        Map<Integer, Map<BlockPos, Integer>> doorsFrom = new HashMap<>();
        Map<Integer, Set<BlockPos>> livedIn = new HashMap<>();
        for (Town.Home home : all) {
            Set<BlockPos> lived = new HashSet<>();
            doorsFrom.put(home.index(), rooms(world, home, ways, lived));
            livedIn.put(home.index(), lived);
        }
        int cells = 0, shared = 0, oneRoom = 0;
        for (Town.Home home : all) {
            Map<BlockPos, Integer> mine = doorsFrom.get(home.index());
            Set<BlockPos> lived = livedIn.get(home.index());
            List<Map<BlockPos, Integer>> near = new ArrayList<>();
            for (Town.Home other : all) {
                if (other == home || Math.abs(other.bedHead().getX() - home.bedHead().getX()) > REACH * 2 + 2
                        || Math.abs(other.bedHead().getZ() - home.bedHead().getZ()) > REACH * 2 + 2) continue;
                near.add(doorsFrom.get(other.index()));
            }
            Set<BlockPos> in = new HashSet<>();
            boolean lost = false;
            int rooms = 0;
            for (Map.Entry<BlockPos, Integer> cell : mine.entrySet()) {
                int far = cell.getValue();
                boolean shares = lived.contains(cell.getKey());
                boolean yours = far == 0 || near.stream().noneMatch(other -> {
                    Integer theirs = other.get(cell.getKey());
                    return theirs != null && (theirs < far || theirs == far && !shares);
                });
                if (yours) {
                    in.add(cell.getKey());
                    rooms = Math.max(rooms, far + 1);
                } else {
                    lost = true;
                }
            }
            if (lost) shared++;
            if (rooms <= 1) oneRoom++;
            cells += in.size();
            homes.put(home.index(), in);
        }
        Kokuhaku.LOG.info("Homes worked out: {} cells across {} homes, {} sharing a way in with others, {} only the one room, in {} ms",
                cells, all.size(), shared, oneRoom, System.currentTimeMillis() - started);
    }

    private static boolean isDoor(BlockState state) {
        return state.getBlock() instanceof DoorBlock || state.getBlock() instanceof TrapdoorBlock || state.getBlock() instanceof FenceGateBlock;
    }

    private static boolean open(ServerWorld world, BlockPos p) {
        BlockState state = world.getBlockState(p);
        return !isDoor(state) && state.getCollisionShape(world, p).isEmpty() && !world.isSkyVisible(p);
    }

    /** Something nobody puts in a stairwell: a sofa or armchair, a chair at a table, the table, a bed. */
    private static boolean livedWith(ServerWorld world, BlockPos p) {
        BlockState state = world.getBlockState(p);
        if (state.getBlock() instanceof AnvilBlock || state.getBlock() instanceof BedBlock) return true;
        return (state.getBlock() instanceof StairsBlock || state.isOf(Blocks.BROWN_TERRACOTTA)) && com.kokuhaku.world.town.Furniture.is(world, p, state);
    }

    private static boolean near(BlockPos bed, BlockPos to) {
        return Math.abs(to.getX() - bed.getX()) <= REACH && Math.abs(to.getZ() - bed.getZ()) <= REACH && Math.abs(to.getY() - bed.getY()) <= STOREYS;
    }

    /** Room after room out from the bedroom, through every door but a way out to the street: each cell, and how many doors it is from the bed. */
    private static Map<BlockPos, Integer> rooms(ServerWorld world, Town.Home home, Set<BlockPos> ways, Set<BlockPos> lived) {
        BlockPos bed = home.bedHead();
        Map<BlockPos, Integer> doorsFrom = new HashMap<>();
        // Where each room starts, and how far it is: the bedroom first, then whatever's through its doors.
        Deque<BlockPos> starts = new ArrayDeque<>();
        Deque<Integer> depths = new ArrayDeque<>();
        int y = home.a().getY();
        for (BlockPos p : BlockPos.iterate(Math.min(home.a().getX(), home.b().getX()), y, Math.min(home.a().getZ(), home.b().getZ()),
                Math.max(home.a().getX(), home.b().getX()), y + 1, Math.max(home.a().getZ(), home.b().getZ()))) {
            if (open(world, p)) {
                starts.add(p.toImmutable());
                depths.add(0);
            }
        }
        Set<BlockPos> doorsSeen = new HashSet<>();
        while (!starts.isEmpty() && doorsFrom.size() < MOST) {
            BlockPos from = starts.poll();
            int depth = depths.poll();
            if (doorsFrom.containsKey(from)) continue;
            // One room: everything open from here, not through a door or out under the sky.
            List<BlockPos> doors = new ArrayList<>(), room = new ArrayList<>();
            Deque<BlockPos> next = new ArrayDeque<>();
            boolean furnished = false;
            doorsFrom.put(from, depth);
            room.add(from);
            next.add(from);
            while (!next.isEmpty() && doorsFrom.size() < MOST) {
                BlockPos at = next.poll();
                for (Direction way : Direction.values()) {
                    BlockPos to = at.offset(way);
                    if (doorsFrom.containsKey(to) || !near(bed, to)) continue;
                    if (isDoor(world.getBlockState(to))) {
                        if (doorsSeen.add(to.toImmutable())) doors.add(to.toImmutable());
                        continue;
                    }
                    if (!open(world, to)) {
                        furnished |= livedWith(world, to);
                        continue;
                    }
                    doorsFrom.put(to, depth);
                    room.add(to);
                    next.add(to);
                }
            }
            if (furnished) lived.addAll(room);
            for (BlockPos door : doors) {
                if (ways.contains(door)) continue;
                for (Direction way : Direction.Type.HORIZONTAL) {
                    BlockPos to = door.offset(way);
                    if (!doorsFrom.containsKey(to) && near(bed, to) && open(world, to)) {
                        starts.add(to);
                        depths.add(depth + 1);
                    }
                }
            }
        }
        return doorsFrom;
    }
}
