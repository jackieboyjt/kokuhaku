package com.kokuhaku.entity;

import net.minecraft.block.BlockState;
import net.minecraft.block.DoorBlock;
import net.minecraft.block.FenceGateBlock;
import net.minecraft.entity.ai.goal.Goal;
import net.minecraft.entity.ai.pathing.Path;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

import java.util.EnumSet;

/**
 * Walks a student along their route. They aim a few waypoints ahead, so
 * Minecraft's pathfinding rounds corners instead of zig-zagging from point to
 * point; everyone has their own pace, and now and then someone just stops for
 * a moment. Nobody ever hops anywhere: if they truly stop moving they give up
 * on the route and work out a new one from where they're standing.
 */
public class RouteGoal extends Goal {
    private static final double ARRIVE = 1.8;
    /**
     * A mob's real speed goes with the square of its speed setting, so this isn't
     * the obvious number: it's what puts them at a player's 4.3 blocks a second.
     */
    private static final double WALKING_PACE = 1.265;
    /** Only the next waypoint but one: any further and they start cutting corners. */
    private static final int LOOK_AHEAD = 1;
    private static final int REPATH_TICKS = 10;
    private static final int STUCK_TICKS = 70, TIMES_BEFORE_STEPPING_ASIDE = 2, TIMES_BEFORE_GIVING_UP = 4;
    /** Nobody appears in front of you: this only happens with nobody around to see it. */
    private static final double SEEN_FROM = 40;

    private static final double KEEP_OUT_REACH = 26, CLOSE_ENOUGH = 5, CLOSE_BY = 3;
    private static final double PASSED = 1.0, LAST_POINT = 0.7, CHAIR_REACH = 2.6, SHUTS_FROM = 3.5;
    private static final double[] DOOR_REACH = {0.8, 1.4}, DOOR_HEIGHTS = {0.3, 1.3};
    /** The route's points are half a block apart. */
    private static final int LOOKS_AHEAD = 3, STOPS_ONE_IN = 260, ASK_EVERY = 30, BLOCKED_TICKS = 25, FEEL_TICKS = 50, BLOCKED_BEFORE_REPLAN = 2;
    private int feelingWay = 0, blockedInARow = 0;
    /**
     * However they're trying, if nothing along the way has been ticked off for this long
     * they're stuck for good: on a table at home, or behind something new in the street.
     * Feeling a way round and laying the route again can go on for ever, so this is the end of it.
     */
    private static final int HOPELESS_TICKS = 600, HOP_AHEAD = 12;
    private int progressAt = 0;
    private double nearest = Double.MAX_VALUE;
    private String heading = "";
    /** Getting this much closer to where they're going counts as getting somewhere. */
    private static final double CLOSER_BY = 2.0;
    private final java.util.List<BlockPos> opened = new java.util.ArrayList<>();

    /** How many times anyone had to give up on a route because they were stuck (logged for tuning). */
    public static int stuckHops = 0;
    private static final boolean LOG = System.getenv("KOKUHAKU_BOT") != null || System.getenv("KOKUHAKU_STUCKLOG") != null;

    private final StudentEntity mob;
    private int lastPath = -REPATH_TICKS;
    private int lastProgress;
    private int pause = 0, timesStuck = 0, stuckInARow = 0;
    private Vec3d anchor;

    public RouteGoal(StudentEntity mob) {
        this.mob = mob;
        setControls(EnumSet.of(Control.MOVE));
    }

    private double speed() {
        return WALKING_PACE * mob.pace();
    }

    @Override
    public boolean canStart() {
        return (mob.hasRoute() || mob.isCatchingUp()) && !mob.isTalking();
    }

    @Override
    public boolean shouldContinue() {
        return canStart();
    }

    @Override
    public void start() {
        straightOn = false;
        nearest = Double.MAX_VALUE;
        progressAt = mob.age;
    }

    @Override
    public void stop() {
        mob.getNavigation().stop();
        // The route's over, so nothing would close what they opened on the way. Shut it behind them,
        // unless they're still standing in it.
        Box body = mob.getBoundingBox();
        for (BlockPos at : opened) {
            if (body.intersects(new Box(at))) continue;
            BlockState state = mob.getWorld().getBlockState(at);
            if (state.getBlock() instanceof DoorBlock door) door.setOpen(mob, mob.getWorld(), state, at, false);
            else if (state.getBlock() instanceof FenceGateBlock) mob.getWorld().setBlockState(at, state.with(FenceGateBlock.OPEN, false));
        }
        opened.clear();
    }

    /** Someone near enough who can actually see them: a wall between you and them doesn't count. */
    private boolean watched() {
        for (var p : mob.getWorld().getPlayers()) {
            if (!p.isSpectator() && p.squaredDistanceTo(mob) < SEEN_FROM * SEEN_FROM && p.canSee(mob)) return true;
        }
        return false;
    }

    /** Waiting on purpose (a pause, the lights, being held) isn't being stuck. */
    private void waited() {
        progressAt = mob.age;
    }

    /**
     * Whether they've been getting nowhere for too long, and if so, gets them out of it: with
     * nobody about, a little further along the way, as people just turn up; with someone
     * watching, they work the way out again from where they are.
     */
    private boolean hopeless() {
        // Less of the walk left than there's been, or off somewhere new, is progress. Laying the same walk out again isn't.
        // Measured along the way, not as the crow flies: the long way round a block isn't getting nowhere.
        boolean fresh = !heading.equals(mob.routeKey());
        if (fresh || mob.age % 10 == 0) {
            double away = mob.distanceLeft();
            if (fresh || away < nearest - CLOSER_BY) {
                heading = mob.routeKey();
                nearest = away;
                progressAt = mob.age;
                return false;
            }
        }
        if (mob.age - progressAt < HOPELESS_TICKS) return false;
        progressAt = mob.age;
        stuckHops++;
        if (LOG) com.kokuhaku.Kokuhaku.LOG.info("Getting nowhere: {} {} at {} on the way to {}", watched() ? "SEEN" : "unseen", mob.getName().getString(), mob.getBlockPos().toShortString(), mob.waypoint());
        anchor = null;
        timesStuck = stuckInARow = blockedInARow = 0;
        feelingWay = 0;
        mob.getNavigation().stop();
        if (!watched()) {
            Vec3d to = mob.waypointAhead(HOP_AHEAD);
            mob.refreshPositionAndAngles(to.x, to.y, to.z, mob.getYaw(), 0f);
            for (int i = 0; i < HOP_AHEAD && mob.hasRoute(); i++) mob.advanceRoute();
            if (mob.hasRoute()) nearest = mob.distanceLeft();
        } else {
            // Someone's watching, so nobody steps through anything: they stop, think, and set off again from here.
            mob.replan();
        }
        return true;
    }

    @Override
    public boolean shouldRunEveryTick() {
        return true;
    }

    /** Their feet follow the line, a little ahead of where they are, the way you look where you're going and not at your shoes. */
    private void walkTheRoute(Vec3d pos) {
        mob.getNavigation().stop();
        double reach = mob.waypointsLeft() <= 1 ? (mob.goingToLunch() || !mob.headedForChair() ? LAST_POINT : CHAIR_REACH) : PASSED;
        while (mob.hasRoute() && pos.squaredDistanceTo(mob.waypoint().x, pos.y, mob.waypoint().z) < reach * reach) {
            mob.advanceRoute();
            reach = mob.waypointsLeft() <= 1 ? (mob.goingToLunch() || !mob.headedForChair() ? LAST_POINT : CHAIR_REACH) : PASSED;
            if (mob.hasRoute() && mob.getRandom().nextInt(STOPS_ONE_IN) == 0 && somewhereToStop(pos)) {
                pause = 20 + mob.getRandom().nextInt(60);
                return;
            }
        }
        if (!mob.hasRoute()) return;
        Vec3d aim = mob.waypointAhead(LOOKS_AHEAD);
        openDoors(pos, aim);
        mob.getMoveControl().moveTo(aim.x, aim.y, aim.z, speed());
        // Not getting anywhere: something's in the way that wasn't when this was laid out. Feel a way round it.
        if (anchor == null || pos.squaredDistanceTo(anchor) > 0.6 * 0.6) {
            anchor = pos;
            lastProgress = mob.age;
        } else if (mob.age - lastProgress > BLOCKED_TICKS && crowdedOut(pos)) {
            return;
        } else if (mob.age - lastProgress > BLOCKED_TICKS) {
            feelingWay = mob.age + FEEL_TICKS;
            lastProgress = mob.age;
            anchor = null;
            if (++blockedInARow >= BLOCKED_BEFORE_REPLAN) {
                blockedInARow = 0;
                com.kokuhaku.game.Paths.ask(mob);
            }
        }
    }

    /**
     * Held up a step or two short of where they were going, with nowhere left to walk: someone's standing there, or a
     * crowd's in the way. That's close enough for anywhere but a chair; they stop where they are. Whether they did.
     */
    private boolean crowdedOut(Vec3d pos) {
        Vec3d end = mob.waypointAhead(1_000_000);
        if (mob.headedForChair() || mob.goingToLunch() || mob.distanceLeft() > CLOSE_BY || Math.abs(end.y - pos.y) > 1.2) return false;
        while (mob.hasRoute()) mob.advanceRoute();
        anchor = null;
        return true;
    }

    /** A hand out as they get there. Whoever opens it shuts it. */
    private void openDoors(Vec3d pos, Vec3d aim) {
        Vec3d way = aim.subtract(pos).multiply(1, 0, 1);
        if (way.lengthSquared() < 1e-4) return;
        way = way.normalize();
        for (double out : DOOR_REACH) {
            for (double up : DOOR_HEIGHTS) {
                BlockPos at = BlockPos.ofFloored(pos.x + way.x * out, pos.y + up, pos.z + way.z * out);
                BlockState state = mob.getWorld().getBlockState(at);
                if (state.getBlock() instanceof DoorBlock door && state.isIn(BlockTags.WOODEN_DOORS) && !door.isOpen(state)) {
                    door.setOpen(mob, mob.getWorld(), state, at, true);
                    opened.add(at.toImmutable());
                } else if (state.getBlock() instanceof FenceGateBlock && !state.get(FenceGateBlock.OPEN) && com.kokuhaku.world.town.Furniture.gateway(mob.getWorld(), at, state)) {
                    mob.getWorld().setBlockState(at, state.with(FenceGateBlock.OPEN, true));
                    opened.add(at.toImmutable());
                }
            }
        }
    }

    private boolean straightOn;

    /**
     * Somewhere anyone would stop to look at their phone: not out on the road, on a crossing's stripes or on the
     * railway. A pause there held the lights on red and left them standing in the traffic.
     */
    private boolean somewhereToStop(Vec3d pos) {
        int x = net.minecraft.util.math.MathHelper.floor(pos.x), z = net.minecraft.util.math.MathHelper.floor(pos.z);
        var world = mob.getWorld();
        if (com.kokuhaku.world.town.Town.isRoad(world, x, z)) return false;
        for (int[] c : com.kokuhaku.world.town.Town.crossings()) {
            if (x >= Math.min(c[0], c[2]) - 1 && x <= Math.max(c[0], c[2]) + 1 && z >= Math.min(c[1], c[3]) - 1 && z <= Math.max(c[1], c[3]) + 1) return false;
        }
        // Cobbles under them that isRoad lets off (the stripes' margins): still the carriageway.
        BlockState under = world.getBlockState(new BlockPos(x, ON_THE_ROAD, z));
        if (pos.y < ON_THE_ROAD + 1.5 && (under.isOf(net.minecraft.block.Blocks.COBBLESTONE) || under.isOf(net.minecraft.block.Blocks.COBBLESTONE_STAIRS))) return false;
        return !com.kokuhaku.game.Railway.nearLine(pos.x);
    }

    /** The height of the road surface. */
    private static final int ON_THE_ROAD = 21;

    private void closeDoors(Vec3d pos) {
        opened.removeIf(at -> {
            if (at.getSquaredDistance(pos) < SHUTS_FROM * SHUTS_FROM) return false;
            BlockState state = mob.getWorld().getBlockState(at);
            if (state.getBlock() instanceof DoorBlock door) door.setOpen(mob, mob.getWorld(), state, at, false);
            else if (state.getBlock() instanceof FenceGateBlock) mob.getWorld().setBlockState(at, state.with(FenceGateBlock.OPEN, false));
            return true;
        });
    }

    @Override
    public void tick() {
        if (mob.isCatchingUp()) {
            waited();
            if (mob.age % 20 == 0) mob.tickCatchUp(speed() + 0.25);
            return;
        }
        if (pause > 0) {
            if (--pause == 0) anchor = null;
            lastProgress = mob.age;
            waited();
            return;
        }
        if (mob.isHeld()) {
            mob.getNavigation().stop();
            lastProgress = mob.age;
            waited();
            return;
        }
        Vec3d target = mob.waypoint();
        if (target == null) return;
        Vec3d pos = mob.getPos();
        // At the kerb with the cars still on green: they wait for the lights, like everyone does.
        if (com.kokuhaku.game.Crossings.waitAtKerb(mob, target, mob.waypointAhead(2), mob.waypointAhead(4), mob.waypointAhead(6))) {
            mob.getNavigation().stop();
            mob.getMoveControl().moveTo(pos.x, pos.y, pos.z, 0);
            mob.setVelocity(0, mob.getVelocity().y, 0);
            lastProgress = mob.age;
            anchor = null;
            // Waiting for the lights isn't being stuck: a long red mustn't send them hopping across when it changes.
            waited();
            return;
        }
        if (hopeless()) return;
        closeDoors(pos);
        // Something's going on round there. They don't know what. They just find a reason not to go that way.
        Vec3d out = StudentEntity.keepOut();
        if (out != null && target.squaredDistanceTo(out) < KEEP_OUT_REACH * KEEP_OUT_REACH && target.squaredDistanceTo(out) < pos.squaredDistanceTo(out)) {
            mob.getNavigation().stop();
            lastProgress = mob.age;
            waited();
            return;
        }
        if (mob.onLaidRoute() && mob.age >= feelingWay) {
            walkTheRoute(pos);
            return;
        }
        // Run out of laid route, with someone around to see: lay the next stretch.
        if (!mob.onLaidRoute() && mob.age % ASK_EVERY == 0) com.kokuhaku.game.Paths.ask(mob);
        // They aim ahead, so they round corners without touching every waypoint: tick off any they've passed.
        for (int ahead = LOOK_AHEAD; ahead >= 0; ahead--) {
            Vec3d w = mob.waypointAhead(ahead);
            boolean last = mob.waypointsLeft() - 1 <= ahead;
            double reach = !last ? ARRIVE : mob.goingToLunch() ? 1.1 : mob.headedForChair() ? 2.6 : 1.1;
            if (pos.squaredDistanceTo(w.x, pos.y, w.z) < reach * reach && Math.abs(w.y - pos.y) < 1.5) {
                for (int i = 0; i <= ahead && mob.hasRoute(); i++) mob.advanceRoute();
                // Stop to check a phone or look around, now and then.
                if (mob.hasRoute() && mob.getRandom().nextInt(60) == 0 && somewhereToStop(pos)) {
                    pause = 20 + mob.getRandom().nextInt(60);
                    mob.getNavigation().stop();
                }
                return;
            }
        }
        // Stuck means truly not moving, not just walking away from a waypoint to get round a corner.
        if (anchor == null || pos.squaredDistanceTo(anchor) > 1.5 * 1.5) {
            if (anchor != null) timesStuck = stuckInARow = 0;
            anchor = pos;
            lastProgress = mob.age;
        }
        if (mob.age - lastProgress > STUCK_TICKS && crowdedOut(pos)) return;
        if (mob.age - lastProgress > STUCK_TICKS) {
            stuckHops++;
            if (LOG) com.kokuhaku.Kokuhaku.LOG.info("Stuck: {} {} at {} on the way to {}", mob.getWorld().getClosestPlayer(mob, SEEN_FROM) != null ? "SEEN" : "unseen", mob.getName().getString(), mob.getBlockPos().toShortString(), target);
            if (LOG && mob.age % 5 == 0) {
                StringBuilder near = new StringBuilder();
                for (int dz = -4; dz <= 4; dz++) {
                    for (int dx = -4; dx <= 4; dx++) {
                        var at = mob.getBlockPos().add(dx, 0, dz);
                        var feet = mob.getWorld().getBlockState(at);
                        near.append(feet.isAir() ? '.' : feet.getCollisionShape(mob.getWorld(), at).isEmpty() ? '~' : '#');
                    }
                    near.append('/');
                }
                com.kokuhaku.Kokuhaku.LOG.info("Around them: {}, under {}", near, mob.getWorld().getBlockState(mob.getBlockPos().down()).getBlock());
            }
            mob.getNavigation().stop();
            // Nothing's worked, and nobody's watching: they just got there somehow, as people do.
            if (++stuckInARow >= TIMES_BEFORE_GIVING_UP && mob.getWorld().getClosestPlayer(mob, SEEN_FROM) == null) {
                stuckInARow = timesStuck = 0;
                anchor = null;
                mob.refreshPositionAndAngles(target.x, target.y, target.z, mob.getYaw(), 0f);
                mob.advanceRoute();
                return;
            }
            // Working out a new way hasn't helped, twice: whatever they're stuck on, they're off it.
            // Not with anyone watching, though: they'd be seen to step through whatever it is. Laying the way out on the
            // ground from here gets them out instead.
            if (++timesStuck >= TIMES_BEFORE_STEPPING_ASIDE) {
                timesStuck = 0;
                anchor = null;
                if (watched()) com.kokuhaku.game.Paths.ask(mob);
                else mob.stepAside(target);
                return;
            }
            // Right beside it and still can't stand on it: something's been put there. Walk on to the next one.
            if (pos.squaredDistanceTo(target.x, pos.y, target.z) < CLOSE_ENOUGH * CLOSE_ENOUGH) mob.advanceRoute();
            else {
                Vec3d last = mob.waypointBefore();
                if (last != null) com.kokuhaku.game.RunManager.noWayThrough(last, target);
                mob.replan();
            }
            anchor = null;
            return;
        }
        Path current = mob.getNavigation().getCurrentPath();
        boolean runningOut = current == null || current.getLength() - current.getCurrentNodeIndex() <= 3;
        // Going straight for it, for now: on that way until it's time to look for a better one.
        if (straightOn && mob.age - lastPath < REPATH_TICKS) {
            mob.getMoveControl().moveTo(target.x, target.y, target.z, speed());
            return;
        }
        straightOn = false;
        if (mob.getNavigation().isIdle() || (runningOut && mob.age - lastPath >= REPATH_TICKS)) {
            Path path = mob.getNavigation().findPathTo(BlockPos.ofFloored(mob.waypointAhead(LOOK_AHEAD)), 0);
            // Half a path just walks them up to the wall in the way, so that's no use if there's a whole one nearer.
            if (path == null || !path.reachesTarget()) {
                Path nearer = mob.getNavigation().findPathTo(BlockPos.ofFloored(target), 0);
                if (nearer != null) path = nearer;
            }
            lastPath = mob.age;
            // No way found (from a doorway, say, or between the desks, the pathfinder can come back with nothing, or
            // with a "way" that's only the spot they're standing on): they stood there, on the ground and going
            // nowhere, until someone came and moved them. Straight for the next point instead, and work the way out on
            // the ground from here.
            if (path == null || path.getLength() <= 1 || !mob.getNavigation().startMovingAlong(path, speed()) || mob.getNavigation().isIdle()) {
                mob.getNavigation().stop();
                mob.getMoveControl().moveTo(target.x, target.y, target.z, speed());
                com.kokuhaku.game.Paths.ask(mob);
                straightOn = true;
            }
        }
    }
}
