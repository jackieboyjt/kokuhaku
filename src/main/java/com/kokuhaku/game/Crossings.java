package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.block.StreetBlocks;
import com.kokuhaku.entity.StudentEntity;
import com.kokuhaku.world.town.Town;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * Traffic lights at every crossing. Green for the cars until someone's waiting
 * to cross, then amber, then red while they go over. Cars stop at the line on
 * red, and for anyone already on the stripes whatever the lights say. People on
 * foot wait at the kerb for their turn. Out in the road anywhere else, you're on
 * your own.
 */
public final class Crossings {
    private enum Phase { CARS, AMBER, WALK, CLEAR }

    /** Ticks: how long the cars get at least, at most with nobody waiting, and the rest. */
    private static final int CARS_AT_LEAST = 260, AMBER_TICKS = 50, WALK_TICKS = 220, CLEAR_TICKS = 50, TOO_LATE_TO_START = 50;
    /** How far a car looks ahead for a light, where it stops short of the stripes, and the point past which amber means go.
     *  The car stands about half a car either side of its point and stops some 0.4 past this, so 3.5 keeps the bonnet off the stripes. */
    private static final double LOOKS_FOR = 18, STOPS_SHORT = 3.5, PAST_AMBER = 6;
    /** How close to the kerb counts as waiting. */
    private static final double AT_THE_KERB = 3.2, STRIPES = 1;
    /** Who counts as still on the crossing: standing on the stripes themselves, not waiting by them. */
    private static final double ON_THEM = 0.3;
    /** However long someone dawdles out there, the cars get their turn back in the end. */
    private static final int CLEAR_AT_MOST = 400;
    /** The foot of a post, the height of its arm, how far the arm reaches out, and how fast the walking figure flashes. */
    private static final int POLE = 22, ARM = 26, ARM_REACH = 3, FLASH_TICKS = 8;

    private static final class Crossing {
        final int x1, z1, x2, z2;
        /** True if people cross along z, so the road it's on runs along x. */
        final boolean alongZ;
        /** The tops of the posts, the cars' heads and the walkers' heads. */
        final List<BlockPos> heads = new ArrayList<>(), carHeads = new ArrayList<>(), walkHeads = new ArrayList<>();
        Phase phase = Phase.CARS;
        int timer, waiting;
        /** Changed for nobody, late on. Keeps chirping through its turn. */
        boolean phantom;
        /** Out with the rest of the street in a power cut. */
        boolean dark;

        Crossing(int[] c) {
            x1 = Math.min(c[0], c[2]);
            z1 = Math.min(c[1], c[3]);
            x2 = Math.max(c[0], c[2]);
            z2 = Math.max(c[1], c[3]);
            alongZ = x1 == x2;
        }

        /** The stripes, as a box on the ground, a little wider than painted. */
        boolean on(double x, double z, double margin) {
            return x >= x1 - margin && x <= x2 + 1 + margin && z >= z1 - margin && z <= z2 + 1 + margin;
        }

        Vec3d middle() {
            return new Vec3d((x1 + x2 + 1) / 2.0, 22, (z1 + z2 + 1) / 2.0);
        }

        double halfLength() {
            return (alongZ ? z2 - z1 + 1 : x2 - x1 + 1) / 2.0;
        }

        /** How far outside the stripes a point is, flat. */
        double distanceTo(double x, double z) {
            double dx = Math.max(Math.max(x1 - x, 0), x - (x2 + 1)), dz = Math.max(Math.max(z1 - z, 0), z - (z2 + 1));
            return Math.sqrt(dx * dx + dz * dz);
        }
    }

    private static final List<Crossing> crossings = new ArrayList<>();
    private static ServerWorld world;
    /** The day each player last saw a crossing change for nobody: once a day at most. */
    private static final Map<UUID, Integer> phantomDay = new HashMap<>();
    private static final Random RANDOM = new Random();
    private static int ticks;

    private Crossings() {
    }

    public static void clear() {
        crossings.clear();
        LevelCrossings.clear();
        phantomDay.clear();
        ticks = 0;
        world = null;
    }

    /** Puts a post up at each end of every crossing, beside it on the pavement. */
    static void build(ServerWorld w) {
        world = w;
        crossings.clear();
        // Day numbers restart every run, so last run's phantom days would block this run's.
        phantomDay.clear();
        ticks = 0;
        int posts = 0, arms = 0;
        for (int[] c : Town.crossings()) {
            Crossing crossing = new Crossing(c);
            crossings.add(crossing);
            // The two ends, just off the stripes, then one step along the kerb so nobody walks into the pole.
            Vec3d m = crossing.middle();
            double reach = crossing.halfLength() + 1;
            for (int end : new int[]{-1, 1}) {
                for (int side : new int[]{2, -2, 3, -3}) {
                    int x = (int) Math.floor(crossing.alongZ ? m.x + side : m.x + end * reach);
                    int z = (int) Math.floor(crossing.alongZ ? m.z + end * reach : m.z + side);
                    if (!room(x, z)) continue;
                    // The way over the road from this end: the walkers' head and the arm both point that way.
                    Direction over = crossing.alongZ ? (end < 0 ? Direction.SOUTH : Direction.NORTH) : (end < 0 ? Direction.EAST : Direction.WEST);
                    if (post(crossing, x, z, over)) arms++;
                    posts++;
                    break;
                }
            }
            show(crossing);
        }
        LevelCrossings.build(w);
        Kokuhaku.LOG.info("Traffic lights: {} crossings, {} posts, {} with arms over the road", crossings.size(), posts, arms);
    }

    /** Pavement underneath, nothing in the way above, and not on the road. */
    private static boolean room(int x, int z) {
        BlockPos ground = new BlockPos(x, POLE - 1, z);
        if (Town.isRoad(world, x, z, 0) || world.getBlockState(ground).getCollisionShape(world, ground).isEmpty()) return false;
        for (int y = POLE; y <= ARM + 2; y++) if (!free(new BlockPos(x, y, z))) return false;
        return true;
    }

    /**
     * Nothing there, or a post from before: the world keeps what was built when it's loaded again, and an older
     * town has posts of stacked blocks, which come down to make way.
     */
    private static boolean free(BlockPos at) {
        BlockState s = world.getBlockState(at);
        return s.isAir() || StreetBlocks.isSignal(s) || s.isOf(net.minecraft.block.Blocks.POLISHED_BLACKSTONE_WALL) || s.isOf(net.minecraft.block.Blocks.LIGHT)
                || s.isOf(net.minecraft.block.Blocks.LIME_CONCRETE) || s.isOf(net.minecraft.block.Blocks.ORANGE_CONCRETE) || s.isOf(net.minecraft.block.Blocks.RED_CONCRETE) || s.isOf(net.minecraft.block.Blocks.BLACK_CONCRETE);
    }

    /**
     * The post: plain at the foot, the push-button box at waist height, the walkers' head over it, then up to the arm,
     * which reaches out over the road with the cars' head on its end, lamps both ways along the road. Japanese signals
     * hang over the lane rather than standing at the kerb. False if there was no room for the arm.
     */
    private static boolean post(Crossing crossing, int x, int z, Direction over) {
        BlockState pole = StreetBlocks.SIGNAL_POLE.getDefaultState();
        put(new BlockPos(x, POLE, z), pole);
        put(new BlockPos(x, POLE + 1, z), StreetBlocks.SIGNAL_BUTTON.getDefaultState().with(StreetBlocks.FACING, over));
        BlockPos walk = new BlockPos(x, POLE + 2, z);
        put(walk, StreetBlocks.PED_SIGNAL.getDefaultState().with(StreetBlocks.FACING, over));
        crossing.walkHeads.add(walk);
        // The blue crossing sign, clamped to the post over the walkers' head, facing the traffic coming this way.
        put(new BlockPos(x, POLE + 3, z), StreetBlocks.SIGN_CROSSING.getDefaultState().with(StreetBlocks.FACING, over.rotateYClockwise()).with(StreetBlocks.POST, true));
        for (int y = POLE + 4; y < ARM; y++) put(new BlockPos(x, y, z), pole);
        BlockPos top = new BlockPos(x, ARM, z);
        crossing.heads.add(top);
        // As far out as there's room for, up to three blocks.
        int reach = 0;
        for (int i = 1; i <= ARM_REACH; i++) {
            BlockPos at = top.offset(over, i);
            if (!free(at) || !free(at.up())) break;
            reach = i;
        }
        put(top, StreetBlocks.SIGNAL_POLE_TOP.getDefaultState().with(StreetBlocks.FACING, over));
        // Whatever's left of an old post above the new one.
        for (int y = ARM + 1; y <= ARM + 2; y++) if (!world.isAir(new BlockPos(x, y, z))) put(new BlockPos(x, y, z), net.minecraft.block.Blocks.AIR.getDefaultState());
        if (reach == 0) return false;
        for (int i = 1; i < reach; i++) put(top.offset(over, i), StreetBlocks.SIGNAL_ARM.getDefaultState().with(StreetBlocks.AXIS, over.getAxis()));
        BlockPos head = top.offset(over, reach);
        put(head, StreetBlocks.CAR_SIGNAL.getDefaultState().with(StreetBlocks.FACING, over.rotateYClockwise()).with(StreetBlocks.DOUBLE, true));
        crossing.carHeads.add(head);
        return true;
    }

    private static void put(BlockPos at, BlockState state) {
        world.setBlockState(at, state, Block.NOTIFY_LISTENERS | Block.FORCE_STATE);
    }

    /** Cars: green, yellow, then red while people cross. People: red, blue-green while it's theirs, flashing as it ends. */
    private static void show(Crossing c) {
        if (world == null) return;
        StreetBlocks.Light car = switch (c.phase) {
            case CARS -> StreetBlocks.Light.GREEN;
            case AMBER -> StreetBlocks.Light.YELLOW;
            default -> StreetBlocks.Light.RED;
        };
        StreetBlocks.Walk walk = c.phase == Phase.WALK ? StreetBlocks.Walk.GO : StreetBlocks.Walk.STOP;
        // The last of the walkers' turn: the figure flashes, the way it does before it goes red.
        if (c.phase == Phase.CLEAR && c.timer < CLEAR_TICKS) walk = (c.timer / FLASH_TICKS) % 2 == 0 ? StreetBlocks.Walk.GO : StreetBlocks.Walk.OFF;
        // A power cut: every head on the pole dead.
        if (PowerGrid.dark(c.middle().x, c.middle().z)) {
            car = StreetBlocks.Light.OFF;
            walk = StreetBlocks.Walk.OFF;
        }
        for (BlockPos head : c.carHeads) {
            BlockState s = world.getBlockState(head);
            if (s.isOf(StreetBlocks.CAR_SIGNAL)) set(head, s.with(StreetBlocks.LIGHT, car));
        }
        for (BlockPos head : c.walkHeads) {
            BlockState s = world.getBlockState(head);
            if (s.isOf(StreetBlocks.PED_SIGNAL)) set(head, s.with(StreetBlocks.WALK, walk));
        }
    }

    private static void set(BlockPos at, BlockState state) {
        if (!world.getBlockState(at).equals(state)) world.setBlockState(at, state, Block.NOTIFY_LISTENERS);
    }

    static void tick(List<ServerPlayerEntity> players) {
        if (world == null) return;
        LevelCrossings.tick(players);
        RunState s = RunManager.state(world.getServer());
        int day = s.day;
        // Late on, the crossings go quiet.
        boolean late = s.minute >= 22 * 60 || s.minute < 6 * 60;
        ticks++;
        for (Crossing c : crossings) {
            // You count as waiting too, standing at the kerb.
            for (ServerPlayerEntity p : players) {
                if (!c.on(p.getX(), p.getZ(), 0) && c.distanceTo(p.getX(), p.getZ()) < AT_THE_KERB && Math.abs(p.getY() - 22) < 2) c.waiting = 40;
            }
            c.timer++;
            Phase before = c.phase;
            switch (c.phase) {
                case CARS -> {
                    if (c.waiting > 0 && c.timer >= CARS_AT_LEAST) next(c, Phase.AMBER);
                }
                case AMBER -> {
                    if (c.timer >= AMBER_TICKS) next(c, Phase.WALK);
                }
                case WALK -> {
                    if (c.timer >= WALK_TICKS) next(c, Phase.CLEAR);
                }
                case CLEAR -> {
                    if (c.timer >= CLEAR_TICKS && (!anyoneOn(c) || c.timer >= CLEAR_AT_MOST)) next(c, Phase.CARS);
                }
            }
            if (c.waiting > 0) c.waiting--;
            boolean dark = PowerGrid.dark(c.middle().x, c.middle().z);
            if (c.phase != before || c.phase == Phase.CLEAR && c.timer <= CLEAR_TICKS && c.timer % FLASH_TICKS == 0 || dark != c.dark) {
                c.dark = dark;
                show(c);
            }
            // The green man chirps while it's your turn.
            if (!dark && c.phase == Phase.WALK && c.timer % 12 == 0 && (!late || c.phantom) && near(players, c.middle(), 28)) {
                float pitch = (c.timer / 12) % 2 == 0 ? 1.78f : 1.33f;
                for (BlockPos head : c.heads) world.playSound(null, head, SoundEvents.BLOCK_NOTE_BLOCK_FLUTE.value(), SoundCategory.AMBIENT, 0.35f, pitch);
            }
            if (late && ticks % 20 == 0 && c.phase == Phase.CARS && c.timer >= CARS_AT_LEAST) phantom(c, players, day);
        }
    }

    private static boolean near(List<ServerPlayerEntity> players, Vec3d at, double within) {
        for (ServerPlayerEntity p : players) if (p.getWorld() == world && p.getPos().squaredDistanceTo(at) <= within * within) return true;
        return false;
    }

    /** Late on, you on your own along the road from it: now and then it changes anyway, for nobody you can see. */
    private static void phantom(Crossing c, List<ServerPlayerEntity> players, int day) {
        Vec3d m = c.middle();
        for (ServerPlayerEntity p : players) {
            if (p.getWorld() != world || p.getPos().squaredDistanceTo(m) > 30 * 30 || c.distanceTo(p.getX(), p.getZ()) <= AT_THE_KERB + 2) continue;
            boolean alone = true;
            for (ServerPlayerEntity o : players) if (o != p && o.getWorld() == world && o.squaredDistanceTo(p) <= 30 * 30) alone = false;
            if (!alone) continue;
            if (!world.getEntitiesByClass(StudentEntity.class, new Box(m, m).expand(12), e -> true).isEmpty() || anyoneOn(c)) return;
            Integer last = phantomDay.get(p.getUuid());
            if (last != null && last == day) continue;
            if (RANDOM.nextInt(90) != 0) continue;
            phantomDay.put(p.getUuid(), day);
            c.phantom = true;
            next(c, Phase.AMBER);
            show(c);
            Kokuhaku.LOG.info("Crossing changed for nobody");
            return;
        }
    }

    private static void next(Crossing c, Phase phase) {
        c.phase = phase;
        c.timer = 0;
        if (phase == Phase.WALK) c.waiting = 0;
        if (phase == Phase.CARS) c.phantom = false;
    }

    private static boolean anyoneOn(Crossing c) {
        Box box = new Box(c.x1 - STRIPES, 21, c.z1 - STRIPES, c.x2 + 1 + STRIPES, 24, c.z2 + 1 + STRIPES);
        // Only someone actually on the stripes: anyone waiting at the kerb would otherwise hold the lights for ever.
        return !world.getEntitiesByClass(StudentEntity.class, box, e -> !e.hasVehicle() && c.on(e.getX(), e.getZ(), ON_THEM)).isEmpty()
                || !world.getPlayers(p -> box.contains(p.getPos()) && c.on(p.getX(), p.getZ(), ON_THEM)).isEmpty();
    }

    /**
     * How far this car can go before it has to stop for a light or for someone on a
     * crossing, or a negative number if nothing ahead stops it.
     */
    static double stopAhead(Vec3d pos, Vec3d heading) {
        double nearest = -1;
        for (Crossing c : crossings) {
            Vec3d to = c.middle().subtract(pos);
            double ahead = to.x * heading.x + to.z * heading.z, across = Math.abs(to.x * heading.z - to.z * heading.x);
            if (ahead <= 0 || ahead > LOOKS_FOR || across > c.halfLength() + 1) continue;
            // Already over the line: on through, don't stop on the stripes.
            if (ahead < STOPS_SHORT) continue;
            boolean stop = c.phase == Phase.WALK || c.phase == Phase.CLEAR || c.phase == Phase.AMBER && ahead > PAST_AMBER || anyoneOn(c);
            if (!stop) continue;
            double room = ahead - STOPS_SHORT;
            if (nearest < 0 || room < nearest) nearest = room;
        }
        return nearest;
    }

    /** At the kerb, about to step onto a crossing while it's the cars' turn: wait. Pressing the button, as it were. */
    public static boolean waitAtKerb(StudentEntity mob, Vec3d... ahead) {
        if (world == null || mob.getWorld() != world) return false;
        double x = mob.getX(), z = mob.getZ();
        for (Crossing c : crossings) {
            if (c.on(x, z, STRIPES) || c.distanceTo(x, z) > AT_THE_KERB) continue;
            boolean crossing = false;
            for (Vec3d v : ahead) if (v != null && c.on(v.x, v.z, 0)) crossing = true;
            if (!crossing) continue;
            if (c.phase == Phase.WALK && c.timer < WALK_TICKS - TOO_LATE_TO_START) return false;
            c.waiting = 40;
            return true;
        }
        return false;
    }

    /** Developer testing only: every crossing, its light, how long, and who is on it. */
    static String detail() {
        StringBuilder b = new StringBuilder();
        for (Crossing c : crossings) {
            Box box = new Box(c.x1 - STRIPES, 21, c.z1 - STRIPES, c.x2 + 1 + STRIPES, 24, c.z2 + 1 + STRIPES);
            b.append(" | ").append(c.x1).append(",").append(c.z1).append("..").append(c.x2).append(",").append(c.z2).append(" ").append(c.phase).append(" t").append(c.timer).append(" wait").append(c.waiting);
            for (StudentEntity e : world.getEntitiesByClass(StudentEntity.class, box, e -> !e.hasVehicle())) b.append(" [").append(e.getName().getString()).append(" skin ").append(e.getSkin()).append(" ai ").append(!e.isAiDisabled()).append(" ").append(e.getBlockPos().toShortString()).append(" ").append(e.routeKey()).append("]");
        }
        return b.toString();
    }

    /** Developer testing only: what every light says. */
    static String status() {
        StringBuilder b = new StringBuilder();
        for (Crossing c : crossings) b.append(c.phase.name().charAt(0));
        return b.toString();
    }
}
