package com.kokuhaku.game;

import com.kokuhaku.entity.StudentEntity;
import com.kokuhaku.world.town.Town;
import net.minecraft.block.AnvilBlock;
import net.minecraft.block.BedBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.DoorBlock;
import net.minecraft.block.StairsBlock;
import net.minecraft.block.enums.BlockHalf;
import net.minecraft.block.enums.BedPart;
import net.minecraft.entity.Entity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Somebody who's come to your house: on the step, at the door, walking in, sat on your sofa, asleep
 * in your bed. While they're here nothing else moves them; they walk where they're sent at their own
 * pace, turn round to look at you rather than snapping to it, and open doors with their own hand.
 */
public final class Visitors {
    /** Blocks a tick: an easy walk about a house, and setting off down the street. */
    public static final double INDOORS = 0.15, AWAY = 0.19;
    /** Degrees a tick for the body coming round, and for the head. */
    private static final float BODY_TURN = 9f, HEAD_TURN = 12f, MOST_NECK = 75f;
    /** How far ahead a hand goes out for a door, and how far behind it gets shut again. */
    private static final double DOOR_REACH = 1.1, DOOR_SHUTS = 2.6;
    /** How far through a house anyone looks, and how many floor squares at most. */
    private static final int HOUSE_REACH = 22, HOUSE_CELLS = 2400;
    /** Where your hips go on a seat, over the block it's in. */
    private static final double SEAT_TOP = 0.5, SEAT_FORWARD = 0.22, BED_TOP = 0.5625, BED_EDGE = 0.22;

    private static final class Held {
        final StudentEntity e;
        PathWalker way;
        double along, pace;
        Runnable then;
        Vec3d feet;
        float yaw;
        /** Whoever they're looking at, or a spot; and a spot their whole body turns to. */
        Entity lookAt;
        Vec3d lookSpot, faceSpot;
        final List<BlockPos> opened = new ArrayList<>();
        /** Shifting over while sat down (onto a pillow, along a sofa): from, to, and how far through. */
        Vec3d slideFrom, slideTo;
        float slideYawFrom, slideYawTo;
        int slideTicks, slid;

        Held(StudentEntity e) {
            this.e = e;
        }
    }

    private static final Map<StudentEntity, Held> held = new HashMap<>();

    private Visitors() {
    }

    /** Called as the game closes, while the world's still running (SceneCleanup), and again as the next one starts, by when it's empty. */
    public static void clear() {
        try {
            for (Held h : new ArrayList<>(held.values())) release(h.e);
        } finally {
            held.clear();
        }
    }

    /** Theirs to move now, and nobody else's: the timetable leaves them be. */
    static void hold(StudentEntity e) {
        if (held.containsKey(e)) return;
        Held h = new Held(e);
        e.getNavigation().stop();
        e.setAiDisabled(true);
        e.setNoGravity(true);
        e.noClip = true;
        e.setVelocity(Vec3d.ZERO);
        h.feet = e.getPos();
        h.yaw = e.getYaw();
        held.put(e, h);
    }

    static boolean holds(StudentEntity e) {
        return held.containsKey(e);
    }

    /** Back to their own day, from wherever they're standing. */
    static void release(StudentEntity e) {
        Held h = held.remove(e);
        if (h != null) h.opened.forEach(pos -> shut(e.getWorld() instanceof ServerWorld w ? w : null, pos));
        e.setDoing(StudentEntity.NOTHING);
        e.setWalkTalking(false);
        e.standUp();
        e.setAiDisabled(false);
        e.setNoGravity(false);
        e.noClip = false;
        e.settle();
        e.replan();
    }

    /** Someone else moves them from here on (the walk to school): let go, just as they are. */
    static void handOver(StudentEntity e) {
        Held h = held.remove(e);
        if (h != null && e.getWorld() instanceof ServerWorld w) h.opened.forEach(pos -> shut(w, pos));
        e.setDoing(StudentEntity.NOTHING);
        e.setWalkTalking(false);
    }

    /** Stood here, facing that way, as if they'd always been. Only ever somewhere you can't see. */
    static void put(StudentEntity e, Vec3d at, float yaw) {
        Held h = held.get(e);
        if (h == null) return;
        h.way = null;
        h.feet = at;
        h.yaw = yaw;
        e.standUp();
        e.refreshPositionAndAngles(at.x, at.y, at.z, yaw, 0f);
        e.setBodyYaw(yaw);
        e.setHeadYaw(yaw);
    }

    /** Off they go, along the ground, at their own pace. Then whatever's next. */
    static void walk(StudentEntity e, List<Vec3d> way, double pace, Runnable then) {
        Held h = held.get(e);
        if (h == null) return;
        List<Vec3d> points = new ArrayList<>();
        points.add(e.getPos());
        points.addAll(way);
        points = WalkRoute.fit((ServerWorld) e.getWorld(), points, e);
        if (points.size() < 2) points = List.of(e.getPos(), way.get(way.size() - 1));
        e.standUp();
        e.setDoing(StudentEntity.NOTHING);
        h.way = new PathWalker(points);
        h.along = 0;
        h.pace = pace * e.pace();
        h.then = then;
        h.faceSpot = null;
    }

    /**
     * Through the house to there, the way you'd go: across the floor a square at a time, up and down the
     * stairs rather than through the ceiling. Straight there if the floor doesn't join up.
     */
    static void walkIndoors(StudentEntity e, House house, Vec3d to, double pace, Runnable then) {
        Held h = held.get(e);
        if (h == null) return;
        List<Vec3d> path = across(house, e.getPos(), to);
        if (path == null) {
            walk(e, List.of(to), pace, then);
            return;
        }
        ServerWorld world = (ServerWorld) e.getWorld();
        List<Vec3d> points = new ArrayList<>();
        points.add(e.getPos());
        for (Vec3d v : path) {
            Double ground = WalkRoute.ground(world, v.x, v.z, v.y + 0.6, e);
            points.add(ground == null ? v : new Vec3d(v.x, ground, v.z));
        }
        points.add(to);
        e.standUp();
        e.setDoing(StudentEntity.NOTHING);
        h.way = new PathWalker(points);
        h.along = 0;
        h.pace = pace * e.pace();
        h.then = then;
        h.faceSpot = null;
    }

    /** The squares of floor between two places in the house, the fewest of them; null if they don't join. */
    private static List<Vec3d> across(House house, Vec3d from, Vec3d to) {
        BlockPos start = nearestFloor(house, from), end = nearestFloor(house, to);
        if (start == null || end == null) return null;
        Map<BlockPos, BlockPos> came = new HashMap<>();
        Deque<BlockPos> next = new ArrayDeque<>();
        came.put(start, start);
        next.add(start);
        while (!next.isEmpty() && !came.containsKey(end)) {
            BlockPos at = next.poll();
            for (Direction way : Direction.Type.HORIZONTAL) {
                for (int dy = -1; dy <= 1; dy++) {
                    BlockPos step = at.offset(way).up(dy);
                    if (!house.floor().contains(step) || came.containsKey(step)) continue;
                    came.put(step, at);
                    next.add(step);
                }
            }
        }
        if (!came.containsKey(end)) return null;
        List<Vec3d> path = new ArrayList<>();
        for (BlockPos at = end; !at.equals(start); at = came.get(at)) path.add(0, Vec3d.ofBottomCenter(at));
        // The square you're stood on, and the one you end on, are already where you are and where you're going.
        if (!path.isEmpty()) path.remove(path.size() - 1);
        return path;
    }

    private static BlockPos nearestFloor(House house, Vec3d at) {
        BlockPos best = null;
        double near = 2.5 * 2.5;
        for (BlockPos f : house.floor()) {
            double d = Vec3d.ofBottomCenter(f).squaredDistanceTo(at);
            if (Math.abs(f.getY() - at.y) < 1.6 && d < near) {
                near = d;
                best = f;
            }
        }
        return best;
    }

    static boolean walking(StudentEntity e) {
        Held h = held.get(e);
        return h != null && h.way != null;
    }

    /** Head round to whoever it is, as far as a neck goes; the rest of them stays as it is. */
    static void lookAt(StudentEntity e, Entity who) {
        Held h = held.get(e);
        if (h == null) return;
        h.lookAt = who;
        h.lookSpot = null;
    }

    static void lookAt(StudentEntity e, Vec3d spot) {
        Held h = held.get(e);
        if (h == null) return;
        h.lookAt = null;
        h.lookSpot = spot;
    }

    /** Turns all the way round to face it, a step at a time. */
    static void face(StudentEntity e, Vec3d spot) {
        Held h = held.get(e);
        if (h != null) h.faceSpot = spot;
    }

    /** Sits down on a seat that's right in front of them: the step back into it is the renderer's. */
    static void sit(StudentEntity e, Seat seat) {
        Held h = held.get(e);
        if (h == null) return;
        h.way = null;
        h.faceSpot = null;
        h.yaw = seat.yaw();
        h.feet = seat.hips();
        e.sit();
        e.shiftSeat(seat.hips(), seat.yaw());
        e.setHeadYaw(seat.yaw());
    }

    /** Sat down, they shift over to here and come round to that way, smoothly, over so many ticks. */
    static void slide(StudentEntity e, Vec3d to, float yaw, int ticks) {
        Held h = held.get(e);
        if (h == null) return;
        h.slideFrom = e.getPos();
        h.slideTo = to;
        h.slideYawFrom = e.getYaw();
        h.slideYawTo = e.getYaw() + MathHelper.wrapDegrees(yaw - e.getYaw());
        h.slideTicks = Math.max(1, ticks);
        h.slid = 0;
    }

    /** Some way off down the street from where they are, towards the middle of town: so far along it, and no further. */
    static List<Vec3d> offDownTheStreet(StudentEntity e, double far) {
        List<Vec3d> way = WalkRoute.routeFor(e, RunManager.town(), RunManager.town().foyer);
        List<Vec3d> along = new ArrayList<>();
        double walked = 0;
        Vec3d last = e.getPos();
        for (Vec3d v : way) {
            along.add(v);
            walked += v.distanceTo(last);
            last = v;
            if (walked > far) break;
        }
        return along;
    }

    private static float yawTo(Vec3d from, Vec3d to) {
        return (float) (Math.toDegrees(Math.atan2(to.z - from.z, to.x - from.x)) - 90);
    }

    public static void tick() {
        for (Held h : new ArrayList<>(held.values())) {
            StudentEntity e = h.e;
            if (e.isRemoved()) {
                held.remove(e);
                continue;
            }
            e.setVelocity(Vec3d.ZERO);
            if (h.slideTo != null && e.isSittingDown()) {
                float t = (float) ++h.slid / h.slideTicks, k = t * t * (3 - 2 * t);
                Vec3d at = h.slideFrom.lerp(h.slideTo, k);
                float yaw = h.slideYawFrom + (h.slideYawTo - h.slideYawFrom) * k;
                e.shiftSeat(at, yaw);
                h.feet = at;
                h.yaw = yaw;
                if (h.slid >= h.slideTicks) h.slideTo = null;
            }
            if (h.way != null) step(h);
            else if (!e.isSittingDown() && h.faceSpot != null) {
                float wanted = yawTo(e.getPos(), h.faceSpot);
                h.yaw += MathHelper.clamp(MathHelper.wrapDegrees(wanted - h.yaw), -BODY_TURN, BODY_TURN);
            }
            if (!e.isSittingDown()) {
                e.refreshPositionAndAngles(h.feet.x, h.feet.y, h.feet.z, h.yaw, 0f);
                e.setBodyYaw(h.yaw);
            }
            float body = e.isSittingDown() ? e.getYaw() : h.yaw;
            Vec3d look = h.lookAt != null && !h.lookAt.isRemoved() ? h.lookAt.getPos() : h.lookSpot;
            float head = look == null ? body : body + MathHelper.clamp(MathHelper.wrapDegrees(yawTo(e.getPos(), look) - body), -MOST_NECK, MOST_NECK);
            e.setHeadYaw(e.getHeadYaw() + MathHelper.clamp(MathHelper.wrapDegrees(head - e.getHeadYaw()), -HEAD_TURN, HEAD_TURN));
            if (look != null && h.lookAt != null) {
                double up = h.lookAt.getEyeY() - e.getEyeY(), across = Math.sqrt(e.squaredDistanceTo(h.lookAt.getX(), e.getY(), h.lookAt.getZ()));
                e.setPitch(MathHelper.clamp((float) -Math.toDegrees(Math.atan2(up, Math.max(0.5, across))), -30f, 30f));
            } else {
                e.setPitch(0f);
            }
        }
    }

    /** One tick further along: feet on the line, body turning into the way they're going, doors opening ahead. */
    private static void step(Held h) {
        StudentEntity e = h.e;
        ServerWorld world = (ServerWorld) e.getWorld();
        double length = Math.max(0.01, h.way.length());
        h.along = Math.min(length, h.along + h.pace);
        Vec3d next = h.way.at(h.along / length);
        Vec3d moved = next.subtract(h.feet);
        if (moved.horizontalLengthSquared() > 1e-4) {
            float wanted = yawTo(h.feet, next);
            h.yaw += MathHelper.clamp(MathHelper.wrapDegrees(wanted - h.yaw), -BODY_TURN, BODY_TURN);
        }
        h.feet = next;
        Vec3d heading = h.way.heading(h.along / length);
        for (double up : new double[]{0.3, 1.3}) {
            BlockPos at = BlockPos.ofFloored(next.x + heading.x * DOOR_REACH, next.y + up, next.z + heading.z * DOOR_REACH);
            BlockState state = world.getBlockState(at);
            if (state.getBlock() instanceof DoorBlock door && !door.isOpen(state)) {
                BlockPos lower = state.get(DoorBlock.HALF) == net.minecraft.block.enums.DoubleBlockHalf.UPPER ? at.down() : at;
                door.setOpen(e, world, world.getBlockState(lower), lower, true);
                h.opened.add(lower.toImmutable());
            }
        }
        h.opened.removeIf(pos -> {
            if (pos.getSquaredDistance(next) < DOOR_SHUTS * DOOR_SHUTS) return false;
            shut(world, pos);
            return true;
        });
        if (h.along >= length) {
            h.way = null;
            Runnable then = h.then;
            h.then = null;
            if (then != null) then.run();
        }
    }

    private static void shut(ServerWorld world, BlockPos pos) {
        if (world == null) return;
        BlockState state = world.getBlockState(pos);
        if (state.getBlock() instanceof DoorBlock door && door.isOpen(state)) door.setOpen(null, world, state, pos, false);
    }

    /** Pulls a door to behind whoever's just come through it. */
    static void shutDoor(ServerWorld world, BlockPos door) {
        shut(world, door);
        for (Held h : held.values()) h.opened.remove(door);
    }

    // ------------------------------------------------------------ the house

    /** Somewhere to sit: where your hips go, which way you face, and the floor in front of it you step off. */
    record Seat(BlockPos block, Vec3d hips, float yaw, Vec3d front) {
    }

    /** A bed in the house: where the pillow is and where the feet go. */
    record Bed(BlockPos head, BlockPos foot) {
        /** Feet towards the foot: the way you face sat up in it. */
        float yaw() {
            return yawTo(Vec3d.ofCenter(head), Vec3d.ofCenter(foot));
        }
    }

    /** Your house, as far as anyone can walk in it: its floor, what there is to sit on, and its beds. */
    record House(Set<BlockPos> floor, List<Seat> seats, List<Bed> beds) {
    }

    /** Which way's out of the front door: the side with the sky over it. Null if neither or both. */
    static Direction outward(ServerWorld world, BlockPos door) {
        BlockState state = world.getBlockState(door);
        if (!(state.getBlock() instanceof DoorBlock)) return null;
        Direction facing = state.get(DoorBlock.FACING);
        for (Direction way : new Direction[]{facing, facing.getOpposite()}) {
            boolean out = false, in = false;
            for (int i = 1; i <= 5 && !out; i++) {
                BlockPos at = door.offset(way, i);
                if (world.isSkyVisible(at)) out = true;
                else if (!world.getBlockState(at).getCollisionShape(world, at).isEmpty()) break;
            }
            for (int i = 1; i <= 5 && !in; i++) {
                BlockPos at = door.offset(way.getOpposite(), i);
                if (world.isSkyVisible(at)) in = true;
                else if (!world.getBlockState(at).getCollisionShape(world, at).isEmpty()) break;
            }
            if (out && !in) return way;
        }
        return facing;
    }

    /** On the step outside the door, facing it, about where you'd stand to knock. */
    static Vec3d step(ServerWorld world, BlockPos door, double out) {
        Direction way = outward(world, door);
        Vec3d at = Vec3d.ofBottomCenter(door).add(way.getOffsetX() * out, 0, way.getOffsetZ() * out);
        Double ground = WalkRoute.ground(world, at.x, at.z, at.y + 0.5, null);
        return ground == null ? at : new Vec3d(at.x, ground, at.z);
    }

    /** Just inside the door. */
    static Vec3d hall(ServerWorld world, BlockPos door) {
        Direction way = outward(world, door);
        Vec3d at = Vec3d.ofBottomCenter(door).add(-way.getOffsetX() * 1.2, 0, -way.getOffsetZ() * 1.2);
        Double ground = WalkRoute.ground(world, at.x, at.z, at.y + 0.5, null);
        return ground == null ? at : new Vec3d(at.x, ground, at.z);
    }

    private static boolean floorAt(ServerWorld world, BlockPos pos) {
        BlockState state = world.getBlockState(pos);
        if (state.getBlock() instanceof DoorBlock) return true;
        return RunManager.standable(world, pos);
    }

    /**
     * Every floor square you can walk to from just inside the front door, under the roof: through a
     * shared hall or up the stairs of a block of flats if that's the way. Only what's not someone else's
     * home is somewhere to sit or sleep.
     */
    static House house(ServerWorld world, BlockPos door, Town.Home home) {
        Direction out = outward(world, door);
        BlockPos start = door.offset(out.getOpposite());
        Set<BlockPos> floor = new HashSet<>();
        Deque<BlockPos> next = new ArrayDeque<>();
        floor.add(door);
        // Just inside, or a step up or down from the door if that's how the hall is.
        for (BlockPos in : new BlockPos[]{start, start.up(), start.down()}) {
            if (!floorAt(world, in)) continue;
            floor.add(in);
            next.add(in);
            break;
        }
        while (!next.isEmpty() && floor.size() < HOUSE_CELLS) {
            BlockPos at = next.poll();
            for (Direction way : Direction.Type.HORIZONTAL) {
                for (int dy = -1; dy <= 1; dy++) {
                    BlockPos to = at.offset(way).up(dy);
                    if (floor.contains(to) || Math.abs(to.getX() - door.getX()) > HOUSE_REACH || Math.abs(to.getZ() - door.getZ()) > HOUSE_REACH) continue;
                    if (world.isSkyVisible(to) || !floorAt(world, to)) continue;
                    // Up or down a step only if there's head room on the way.
                    if (dy == 1 && !world.getBlockState(at.up(2)).getCollisionShape(world, at.up(2)).isEmpty()) continue;
                    if (dy == -1 && !world.getBlockState(to.up(2)).getCollisionShape(world, to.up(2)).isEmpty()) continue;
                    floor.add(to);
                    next.add(to);
                    break;
                }
            }
        }
        List<Seat> seats = new ArrayList<>();
        List<Bed> beds = new ArrayList<>();
        Set<BlockPos> seen = new HashSet<>();
        // If the way in from this door gets to your home at all (some flats it doesn't), nobody sits down in anyone else's.
        boolean yoursToo = home != null && floor.stream().anyMatch(at -> Interior.contains(home, Vec3d.ofBottomCenter(at)));
        for (BlockPos at : floor) {
            if (yoursToo && Interior.someoneElses(home, at)) continue;
            for (Direction way : Direction.Type.HORIZONTAL) {
                BlockPos by = at.offset(way);
                if (!seen.add(by)) continue;
                BlockState state = world.getBlockState(by);
                Seat seat = approached(seat(world, by, state), floor);
                if (seat != null) seats.add(seat);
                if (state.getBlock() instanceof BedBlock && state.get(BedBlock.PART) == BedPart.HEAD) {
                    beds.add(new Bed(by.toImmutable(), by.offset(state.get(BedBlock.FACING).getOpposite()).toImmutable()));
                }
            }
        }
        seats.sort(java.util.Comparator.comparingDouble(s -> s.hips().squaredDistanceTo(Vec3d.ofCenter(door))));
        return new House(floor, seats, beds);
    }

    /**
     * A seat, if this is one, and which way you'd face on it. The town's armchairs face away from
     * their back; a length of sofa or its corner faces out from the back along its length.
     */
    static Seat seat(ServerWorld world, BlockPos pos, BlockState state) {
        // A chair at the table: the back's the high side, and nothing carries on up or down from it the way a stair would.
        if (state.getBlock() instanceof StairsBlock && state.get(StairsBlock.HALF) == BlockHalf.BOTTOM && com.kokuhaku.world.town.Furniture.is(world, pos, state)) {
            Direction looking = state.get(StairsBlock.FACING).getOpposite();
            return new Seat(pos.toImmutable(), Vec3d.ofBottomCenter(pos).add(0, SEAT_TOP, 0), looking.asRotation(), Vec3d.ofBottomCenter(pos.offset(looking)));
        }
        if (!(state.getBlock() instanceof AnvilBlock)) return null;
        Direction facing = state.get(AnvilBlock.FACING);
        boolean sofa = state.isOf(Blocks.CHIPPED_ANVIL) || state.isOf(Blocks.DAMAGED_ANVIL);
        Direction looking = sofa ? facing.rotateYClockwise() : facing.getOpposite();
        Vec3d hips = Vec3d.ofBottomCenter(pos).add(looking.getOffsetX() * (sofa ? SEAT_FORWARD : 0), SEAT_TOP, looking.getOffsetZ() * (sofa ? SEAT_FORWARD : 0));
        Vec3d front = Vec3d.ofBottomCenter(pos.offset(looking));
        return new Seat(pos.toImmutable(), hips, looking.asRotation(), front);
    }

    /** The seat, got into from in front if there's floor there, or else from whichever side there is (a chair pulled up to a table). */
    private static Seat approached(Seat seat, Set<BlockPos> floor) {
        if (seat == null) return null;
        if (floor.contains(BlockPos.ofFloored(seat.front()))) return seat;
        for (Direction way : Direction.Type.HORIZONTAL) {
            BlockPos by = seat.block().offset(way);
            if (floor.contains(by)) return new Seat(seat.block(), seat.hips(), seat.yaw(), Vec3d.ofBottomCenter(by));
        }
        return null;
    }

    /** The edge of a bed, either end, facing out from whichever side there's floor. */
    static List<Seat> bedEdge(ServerWorld world, Bed bed, Set<BlockPos> floor) {
        Direction along = Direction.getFacing(bed.foot().getX() - bed.head().getX(), 0, bed.foot().getZ() - bed.head().getZ());
        List<Seat> out = new ArrayList<>();
        for (Direction side : new Direction[]{along.rotateYClockwise(), along.rotateYCounterclockwise()}) {
            if (!floor.contains(bed.foot().offset(side)) || !floor.contains(bed.head().offset(side))) continue;
            for (BlockPos part : new BlockPos[]{bed.foot(), bed.head()}) {
                Vec3d hips = Vec3d.ofBottomCenter(part).add(side.getOffsetX() * BED_EDGE, BED_TOP - 0.06, side.getOffsetZ() * BED_EDGE);
                out.add(new Seat(part, hips, side.asRotation(), Vec3d.ofBottomCenter(part.offset(side))));
            }
            if (!out.isEmpty()) return out;
        }
        return out;
    }

    /**
     * Two places side by side to sit and talk: two lengths of the same sofa if there are, two seats near
     * each other if not, and the edge of a bed if that's all there is. Hers first, then yours.
     */
    static Seat[] twoSeats(ServerWorld world, House house, Bed fallback) {
        // Either end of a sofa three long, a cushion between you, if there's one.
        for (Seat a : house.seats()) {
            for (Seat b : house.seats()) {
                if (a == b || a.yaw() != b.yaw() || a.block().getY() != b.block().getY() || a.block().getManhattanDistance(b.block()) != 2
                        || a.block().getX() != b.block().getX() && a.block().getZ() != b.block().getZ()) continue;
                BlockPos middle = new BlockPos((a.block().getX() + b.block().getX()) / 2, a.block().getY(), (a.block().getZ() + b.block().getZ()) / 2);
                if (house.seats().stream().anyMatch(m -> m.block().equals(middle) && m.yaw() == a.yaw())) return new Seat[]{b, a};
            }
        }
        for (Seat a : house.seats()) {
            for (Seat b : house.seats()) {
                if (a == b || a.yaw() != b.yaw() || a.block().getY() != b.block().getY()) continue;
                if (a.block().getManhattanDistance(b.block()) == 1) return new Seat[]{b, a};
            }
        }
        for (Seat a : house.seats()) {
            for (Seat b : house.seats()) {
                if (a != b && a.block().getY() == b.block().getY() && a.hips().squaredDistanceTo(b.hips()) <= 9 && !a.front().equals(b.front())) return new Seat[]{b, a};
            }
        }
        // The edge of your bed, or of any bed in the house: two of you side by side on it.
        List<Bed> beds = new ArrayList<>();
        if (fallback != null) beds.add(fallback);
        beds.addAll(house.beds());
        for (Bed bed : beds) {
            List<Seat> edge = bedEdge(world, bed, house.floor());
            if (edge.size() == 2) return new Seat[]{edge.get(1), edge.get(0)};
        }
        // One seat for her, and you on the edge of a bed or standing.
        return null;
    }

    /** Where she lies in a bed: her hips about a third of the way down it, so her head's on the pillow. */
    static Vec3d lyingAt(Bed bed, double top) {
        Vec3d head = Vec3d.ofBottomCenter(bed.head()), foot = Vec3d.ofBottomCenter(bed.foot());
        return head.lerp(foot, HIPS_DOWN_THE_BED).add(0, top, 0);
    }

    private static final double HIPS_DOWN_THE_BED = 0.68;

    /** A spot of floor beside a bed long enough to lay a futon out on, the same way as the bed. Null if there isn't one. */
    static Bed futonSpot(ServerWorld world, Bed bed, Town.Home home, Set<BlockPos> floor) {
        Direction along = Direction.getFacing(bed.foot().getX() - bed.head().getX(), 0, bed.foot().getZ() - bed.head().getZ());
        for (int out = 1; out <= 3; out++) {
            for (Direction side : new Direction[]{along.rotateYClockwise(), along.rotateYCounterclockwise()}) {
                BlockPos head = bed.head().offset(side, out), foot = bed.foot().offset(side, out);
                if (!clear(world, head) || !clear(world, foot)) continue;
                if (home != null && (!home.containsBlock(head) || !home.containsBlock(foot))) continue;
                // Still room to get past it, and to get into bed.
                if (out == 1 && !clear(world, head.offset(side)) && !clear(world, foot.offset(side))) continue;
                return new Bed(head.toImmutable(), foot.toImmutable());
            }
        }
        return null;
    }

    private static boolean clear(ServerWorld world, BlockPos pos) {
        return RunManager.standable(world, pos) && world.getBlockState(pos).isAir();
    }

    /**
     * The visitor nearest to being this one: the girl herself, out going about her day. Not a stand-in
     * somebody else's scene put there (by a hospital bed, say), and not anyone a scene already has hold of.
     */
    static StudentEntity find(net.minecraft.server.MinecraftServer server, int skin) {
        for (StudentEntity e : server.getOverworld().getEntitiesByType(com.kokuhaku.Kokuhaku.STUDENT, x -> x.getSkin() == skin && !com.kokuhaku.world.MenuRoom.holds(x) && x.getPeek() == 0 && !x.hasVehicle()
                && !x.isAiDisabled() && !held.containsKey(x) && !Townsfolk.isOne(x))) return e;
        return null;
    }

    /** Whether you can see them from where you're standing: a wall between you counts. */
    static boolean seenBy(ServerPlayerEntity p, Vec3d spot) {
        return p.getEyePos().squaredDistanceTo(spot) < 64 * 64
                && p.getWorld().raycast(new net.minecraft.world.RaycastContext(p.getEyePos(), spot.add(0, 1.4, 0), net.minecraft.world.RaycastContext.ShapeType.VISUAL, net.minecraft.world.RaycastContext.FluidHandling.NONE, p)).getType() == net.minecraft.util.hit.HitResult.Type.MISS;
    }
}
