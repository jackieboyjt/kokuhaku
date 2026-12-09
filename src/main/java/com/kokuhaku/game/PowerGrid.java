package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.block.LightBlocks;
import com.kokuhaku.block.MachineBlock;
import com.kokuhaku.block.MachineBlocks;
import com.kokuhaku.block.MachineTopBlock;
import com.kokuhaku.world.terrain.Substation;
import com.kokuhaku.world.town.Town;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.DoorBlock;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.World;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.WorldChunk;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * The town's electric lights, all of them: the ceiling panels in every room, the lamps on the poles, the vending
 * machines, the signals at the crossings. They're found as the ground round you loads, and from then on they can go
 * out, come back, or sit at a level in between. When the power goes it goes outward from the substation, street by
 * street, each lamp catching and stuttering before it dies; when it comes back it comes back the same way.
 *
 * A light that's full on is the map's own block, so nothing about the town changes until something here does.
 * Anything less is its twin in LightBlocks, at a level.
 *
 * At home there's a switch by your bedroom door. Click it for off and on; crouch and click to dim, a step at a time.
 */
public final class PowerGrid {
    /** Kept in RunState.zonesSeen: the power's off right now (it survives a Continue), and she's been at your switch. */
    static final int OUT_NOW = 1 << 29, SHE_SWITCHED = 1 << 30;
    /** How fast the edge of the dark spreads across town, in blocks a tick, and the furthest it has to go. */
    private static final double SPREAD = 3.2, FURTHEST = 560;
    /** Lights changed in a tick at most, so a whole town going out can't stall the server. */
    private static final int PER_TICK = 140;
    /** Lights within this of someone stutter before they go, or as they come back. Further off, nobody's there to see. */
    private static final double SEEN_FROM = 56;
    private static final Random RANDOM = new Random();

    /** Every light found so far, by chunk, and how far each is from the substation. */
    private static final Map<Long, List<BlockPos>> lights = new HashMap<>();
    /** Lights someone's set to something other than full, at home. */
    private static final Map<BlockPos, Integer> chosen = new HashMap<>();
    /** Chunks loaded before a run had started, to look through once it has. */
    private static final Set<Long> unread = new HashSet<>();
    /** Chunks to look through again: the town dresses its streets after they've loaded, machines and all. */
    private static final ArrayDeque<Long> reread = new ArrayDeque<>();
    /** Chunks looked through again a tick, at most. */
    private static final int REREAD_PER_TICK = 24;
    private static boolean townRead;
    /** Changes waiting: where, what level, and the tick it's due. */
    private static final ArrayDeque<long[]> queue = new ArrayDeque<>();
    private static final List<long[]> later = new ArrayList<>();
    /** Home switches already put up this session, by home index. */
    private static final Set<Integer> switched = new HashSet<>();

    private static ServerWorld world;
    /** Whether the power's out, and how far the edge has got from the substation. */
    private static boolean out;
    private static double front = FURTHEST;
    private static long tick;

    private PowerGrid() {
    }

    public static void init() {
        ServerChunkEvents.CHUNK_LOAD.register(PowerGrid::loaded);
        ServerChunkEvents.CHUNK_UNLOAD.register((w, chunk) -> {
            if (w.getRegistryKey() == World.OVERWORLD) lights.remove(chunk.getPos().toLong());
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> clear());
    }

    static void clear() {
        lights.clear();
        chosen.clear();
        unread.clear();
        reread.clear();
        townRead = false;
        queue.clear();
        later.clear();
        switched.clear();
        world = null;
        out = false;
        front = FURTHEST;
    }

    /** At the start of a session: whether the power was out when it was saved. */
    static void start(ServerWorld overworld, RunState s) {
        boolean wasOut = (s.zonesSeen & OUT_NOW) != 0;
        world = overworld;
        out = wasOut;
        front = FURTHEST;
        queue.clear();
        later.clear();
        // Whatever loaded before now, looked at now.
        for (long c : new ArrayList<>(unread)) {
            WorldChunk chunk = overworld.getChunkManager().getWorldChunk(ChunkPos.getPackedX(c), ChunkPos.getPackedZ(c), false);
            if (chunk != null) read(chunk);
        }
        unread.clear();
    }

    // ------------------------------------------------------------------ what's on

    /** Whether the power's off, or still going off. */
    public static boolean out() {
        return out;
    }

    /** Whether the power's off at this spot right now: the edge of it has got this far. */
    public static boolean dark(double x, double z) {
        double d = fromStation(x, z);
        return out ? d <= front : d > front;
    }

    private static double fromStation(double x, double z) {
        double dx = x - (Substation.FX0 + Substation.FX1) / 2.0, dz = z - (Substation.FZ0 + Substation.FZ1) / 2.0;
        return Math.sqrt(dx * dx + dz * dz);
    }

    /** What this light should be at now. */
    private static int wanted(BlockPos at) {
        if (dark(at.getX(), at.getZ())) return 0;
        return chosen.getOrDefault(at, 15);
    }

    private static boolean inTown(int x, int z) {
        return x >= Town.MIN_X && x <= Town.MAX_X && z >= Town.MIN_Z && z <= Town.MAX_Z;
    }

    // ------------------------------------------------------------------ finding them

    private static void loaded(ServerWorld w, WorldChunk chunk) {
        if (w.getRegistryKey() != World.OVERWORLD || !RunManager.isRun(w.getServer())) return;
        ChunkPos c = chunk.getPos();
        if (!inTown(c.getStartX(), c.getStartZ()) && !inTown(c.getEndX(), c.getEndZ()) && !inTown(c.getStartX(), c.getEndZ()) && !inTown(c.getEndX(), c.getStartZ())) return;
        if (world == null) {
            unread.add(c.toLong());
            return;
        }
        read(chunk);
    }

    private static void read(WorldChunk chunk) {
        List<BlockPos> found = new ArrayList<>();
        ChunkSection[] sections = chunk.getSectionArray();
        ChunkPos c = chunk.getPos();
        for (int i = 0; i < sections.length; i++) {
            ChunkSection section = sections[i];
            if (section == null || section.isEmpty() || !section.hasAny(LightBlocks::isLight)) continue;
            int y0 = chunk.sectionIndexToCoord(i) << 4;
            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        BlockState state = section.getBlockState(x, y, z);
                        if (!LightBlocks.isLight(state) || !inTown(c.getStartX() + x, c.getStartZ() + z)) continue;
                        found.add(new BlockPos(c.getStartX() + x, y0 + y, c.getStartZ() + z));
                    }
                }
            }
        }
        if (found.isEmpty()) return;
        lights.put(c.toLong(), found);
        // Anything saved in the wrong state (a cut that ended while this was unloaded) put right as it loads.
        for (BlockPos at : found) {
            int want = wanted(at);
            if (LightBlocks.level(chunk.getBlockState(at)) != want) queue.add(new long[]{at.asLong(), want, 0});
        }
    }

    // ------------------------------------------------------------------ cutting and restoring

    /** The power goes: from the substation outward, across the whole town. */
    static void cut(RunState s) {
        if (out) return;
        out = true;
        front = 0;
        s.zonesSeen |= OUT_NOW;
        s.markDirty();
        rereadAll();
        Kokuhaku.LOG.info("Power: cut");
    }

    /** The power comes back, the same way it went. */
    static void restore(RunState s) {
        if (!out) return;
        out = false;
        front = 0;
        s.zonesSeen &= ~OUT_NOW;
        s.markDirty();
        rereadAll();
        Kokuhaku.LOG.info("Power: back");
    }

    static void tick(RunState s, List<ServerPlayerEntity> living) {
        if (world == null) return;
        tick++;
        if (front < FURTHEST) {
            double before = front;
            front = Math.min(FURTHEST, front + SPREAD);
            reach(before, front, living);
        }
        if (!later.isEmpty()) {
            for (int i = later.size() - 1; i >= 0; i--) {
                long[] job = later.get(i);
                if (job[2] <= tick) {
                    later.remove(i);
                    queue.add(job);
                }
            }
        }
        int n = 0;
        while (!queue.isEmpty() && n < PER_TICK) {
            long[] job = queue.poll();
            if (apply(BlockPos.fromLong(job[0]), (int) job[1])) n++;
        }
        if (tick % 100 == 0) homes(s, living);
        // Once the town's built and dressed, everything in it looked at again.
        if (!townRead && RunManager.town() != null && tick > 40) {
            townRead = true;
            rereadAll();
        }
        for (int i = 0; i < REREAD_PER_TICK && !reread.isEmpty(); i++) {
            long c = reread.poll();
            WorldChunk chunk = world.getChunkManager().getWorldChunk(ChunkPos.getPackedX(c), ChunkPos.getPackedZ(c), false);
            if (chunk != null) read(chunk);
        }
    }

    /** Every loaded chunk of the town, to look through again a few at a time. */
    private static void rereadAll() {
        reread.clear();
        for (int cx = Town.MIN_X >> 4; cx <= Town.MAX_X >> 4; cx++) {
            for (int cz = Town.MIN_Z >> 4; cz <= Town.MAX_Z >> 4; cz++) {
                if (world.isChunkLoaded(cx, cz)) reread.add(ChunkPos.toLong(cx, cz));
            }
        }
    }

    /** The edge has passed these: they go, or come back, each with a stutter if anyone's near. */
    private static void reach(double from, double to, List<ServerPlayerEntity> living) {
        for (List<BlockPos> chunk : lights.values()) {
            for (BlockPos at : chunk) {
                double d = fromStation(at.getX(), at.getZ());
                if (d <= from || d > to) continue;
                int want = wanted(at);
                if (near(at, living)) stutter(at, want);
                else queue.add(new long[]{at.asLong(), want, 0});
            }
        }
    }

    /** A dying light catches a couple of times first; a light coming back blinks before it holds. */
    private static void stutter(BlockPos at, int want) {
        int t = RANDOM.nextInt(6);
        if (want == 0) {
            later.add(new long[]{at.asLong(), 5, tick + t});
            later.add(new long[]{at.asLong(), 13, tick + t + 2 + RANDOM.nextInt(2)});
            later.add(new long[]{at.asLong(), 2, tick + t + 5});
            if (RANDOM.nextInt(3) == 0) later.add(new long[]{at.asLong(), 9, tick + t + 8});
            later.add(new long[]{at.asLong(), 0, tick + t + 10 + RANDOM.nextInt(4)});
        } else {
            later.add(new long[]{at.asLong(), want, tick + t});
            later.add(new long[]{at.asLong(), 3, tick + t + 2});
            later.add(new long[]{at.asLong(), want, tick + t + 4 + RANDOM.nextInt(3)});
        }
    }

    private static boolean near(BlockPos at, List<ServerPlayerEntity> living) {
        for (ServerPlayerEntity p : living) if (p.getBlockPos().getSquaredDistance(at) < SEEN_FROM * SEEN_FROM) return true;
        return false;
    }

    /** Set one light, if it's still there and loaded. Whether anything changed. */
    private static boolean apply(BlockPos at, int level) {
        if (!world.isChunkLoaded(at.getX() >> 4, at.getZ() >> 4)) return false;
        BlockState state = world.getBlockState(at);
        if (!LightBlocks.isLight(state)) return false;
        BlockState next = LightBlocks.at(state, level);
        boolean changed = !next.equals(state);
        if (changed) world.setBlockState(at, next, Block.NOTIFY_LISTENERS | Block.FORCE_STATE);
        // A vending machine's glow is in its top half too.
        if (state.getBlock() instanceof MachineBlock) {
            BlockState top = world.getBlockState(at.up());
            if (top.isOf(MachineBlocks.MACHINE_TOP) && top.get(MachineTopBlock.LIT) != level > 0) world.setBlockState(at.up(), top.with(MachineTopBlock.LIT, level > 0), Block.NOTIFY_LISTENERS | Block.FORCE_STATE);
        }
        return changed;
    }

    // ------------------------------------------------------------------ home

    /** The lights in a room: on the ceiling, or near enough it, inside its walls. */
    static List<BlockPos> roomLights(Town.Home home) {
        List<BlockPos> out = new ArrayList<>();
        int x0 = Math.min(home.a().getX(), home.b().getX()) - 1, x1 = Math.max(home.a().getX(), home.b().getX()) + 1;
        int z0 = Math.min(home.a().getZ(), home.b().getZ()) - 1, z1 = Math.max(home.a().getZ(), home.b().getZ()) + 1;
        int y = home.a().getY();
        for (BlockPos at : BlockPos.iterate(x0, y + 1, z0, x1, y + 5, z1)) {
            if (LightBlocks.isLight(world.getBlockState(at))) out.add(at.toImmutable());
        }
        return out;
    }

    /** Where the switch is in a room, if it has one. */
    static BlockPos roomSwitch(Town.Home home) {
        int x0 = Math.min(home.a().getX(), home.b().getX()), x1 = Math.max(home.a().getX(), home.b().getX());
        int z0 = Math.min(home.a().getZ(), home.b().getZ()), z1 = Math.max(home.a().getZ(), home.b().getZ());
        int y = home.a().getY();
        for (BlockPos at : BlockPos.iterate(x0, y, z0, x1, y + 2, z1)) {
            if (world.getBlockState(at).isOf(LightBlocks.LIGHT_SWITCH)) return at.toImmutable();
        }
        return null;
    }

    /** The switch goes up by the bedroom door, at the height of your hand, on the inside. */
    private static void homes(RunState s, List<ServerPlayerEntity> living) {
        Town town = RunManager.town();
        if (town == null || s.homes == null) return;
        for (ServerPlayerEntity p : living) {
            Town.Home home = RunManager.homeFor(s, p);
            if (home == null || home.index() < 0 || switched.contains(home.index()) || !world.isChunkLoaded(home.bedHead().getX() >> 4, home.bedHead().getZ() >> 4)) continue;
            switched.add(home.index());
            if (roomSwitch(home) == null) putSwitch(home);
        }
    }

    private static void putSwitch(Town.Home home) {
        int x0 = Math.min(home.a().getX(), home.b().getX()), x1 = Math.max(home.a().getX(), home.b().getX());
        int z0 = Math.min(home.a().getZ(), home.b().getZ()), z1 = Math.max(home.a().getZ(), home.b().getZ());
        int y = home.a().getY();
        BlockPos best = null;
        Direction bestFacing = null;
        int bestScore = Integer.MIN_VALUE;
        // Every spot inside against a wall, scored by how close it is to the door, beside it rather than on it.
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                if (x != x0 && x != x1 && z != z0 && z != z1) continue;
                for (Direction wall : Direction.Type.HORIZONTAL) {
                    BlockPos inside = new BlockPos(x, y + 1, z), behind = inside.offset(wall);
                    BlockState back = world.getBlockState(behind);
                    if (!world.getBlockState(inside).isAir() || !back.isSolidBlock(world, behind) || back.getBlock() instanceof DoorBlock) continue;
                    int score = -64;
                    Direction along = wall.rotateYClockwise();
                    for (int k = 1; k <= 3; k++) {
                        for (int side : new int[]{1, -1}) {
                            BlockPos door = new BlockPos(x, y, z).offset(wall).offset(along, k * side);
                            if (world.getBlockState(door).getBlock() instanceof DoorBlock || world.getBlockState(door.up()).getBlock() instanceof DoorBlock) score = Math.max(score, 10 - k * 3);
                        }
                    }
                    // Not over the bed.
                    if (Math.abs(x - home.bedHead().getX()) + Math.abs(z - home.bedHead().getZ()) <= 1) score -= 30;
                    if (score > bestScore) {
                        bestScore = score;
                        best = inside;
                        bestFacing = wall.getOpposite();
                    }
                }
            }
        }
        if (best == null) {
            Kokuhaku.LOG.info("Power: no wall for a switch in home {}", home.index());
            return;
        }
        world.setBlockState(best, LightBlocks.LIGHT_SWITCH.getDefaultState().with(LightBlocks.LightSwitch.FACING, bestFacing), Block.NOTIFY_LISTENERS);
        Kokuhaku.LOG.info("Power: switch in home {} at {} (door score {})", home.index(), best.toShortString(), bestScore);
    }

    /** Clicking the switch: off and on, or with a crouch, a step dimmer. In a power cut, nothing. */
    static boolean use(ServerPlayerEntity p, RunState s, BlockPos pos, BlockState state) {
        if (!state.isOf(LightBlocks.LIGHT_SWITCH) || world == null) return false;
        boolean on = state.get(LightBlocks.LightSwitch.ON);
        int step = state.get(LightBlocks.LightSwitch.STEP);
        if (p.isSneaking() && on) step = (step + 1) % LightBlocks.STEPS.length;
        else on = !on;
        BlockState next = state.with(LightBlocks.LightSwitch.ON, on).with(LightBlocks.LightSwitch.STEP, step);
        world.setBlockState(pos, next, Block.NOTIFY_LISTENERS);
        world.playSound(null, pos, SoundEvents.BLOCK_STONE_BUTTON_CLICK_ON, SoundCategory.BLOCKS, 0.5f, on ? 1.6f : 1.3f);
        Town.Home home = homeAt(pos);
        if (home != null) setRoom(home, on ? LightBlocks.STEPS[step] : 0);
        if (dark(pos.getX(), pos.getZ())) Zones.murmur(p, "Click. Nothing. The power's out.");
        return true;
    }

    /** Set a room's lights; they'll show it once there's power. */
    static void setRoom(Town.Home home, int level) {
        for (BlockPos at : roomLights(home)) {
            if (level >= 15) chosen.remove(at);
            else chosen.put(at, level);
            queue.add(new long[]{at.asLong(), wanted(at), 0});
        }
    }

    /** The switch's own rocker, to match what someone else has done to the room. */
    static void setSwitch(Town.Home home, boolean on, int step) {
        BlockPos at = roomSwitch(home);
        if (at == null) return;
        world.setBlockState(at, world.getBlockState(at).with(LightBlocks.LightSwitch.ON, on).with(LightBlocks.LightSwitch.STEP, step), Block.NOTIFY_LISTENERS);
    }

    private static Town.Home homeAt(BlockPos pos) {
        Town town = RunManager.town();
        if (town == null) return null;
        for (Town.Home home : town.homes) {
            int x0 = Math.min(home.a().getX(), home.b().getX()) - 1, x1 = Math.max(home.a().getX(), home.b().getX()) + 1;
            int z0 = Math.min(home.a().getZ(), home.b().getZ()) - 1, z1 = Math.max(home.a().getZ(), home.b().getZ()) + 1;
            if (pos.getX() >= x0 && pos.getX() <= x1 && pos.getZ() >= z0 && pos.getZ() <= z1 && Math.abs(pos.getY() - home.a().getY()) <= 3) return home;
        }
        return null;
    }

    /**
     * Once a run, coming home after dark: the light you left on is off. The switch is down. You didn't do that.
     * She's been in, and she wanted you to know.
     */
    static void comingHome(RunState s, ServerPlayerEntity p, boolean home) {
        if (world == null || (s.zonesSeen & SHE_SWITCHED) != 0 || s.day < 3 || s.devoted || out || s.minute < Schedule.EVENING + 30 || Living.active(s) || Kept.on(s)) return;
        Town.Home h = RunManager.homeFor(s, p);
        if (h == null || home) return;
        double d = p.getPos().distanceTo(h.bedCenter());
        if (d > 22 || d < 9 || roomSwitch(h) == null) return;
        // Seeded, so it isn't every run's third night.
        if (new Random(s.seed ^ 0x5EED_11L).nextInt(4) > s.day - 3) return;
        s.zonesSeen |= SHE_SWITCHED;
        s.markDirty();
        int dim = RANDOM.nextBoolean() ? 3 : -1;
        if (dim < 0) {
            setRoom(h, 0);
            setSwitch(h, false, 0);
        } else {
            setRoom(h, LightBlocks.STEPS[dim]);
            setSwitch(h, true, dim);
        }
        Kokuhaku.LOG.info("Power: she's been at {}'s light switch ({})", p.getGameProfile().getName(), dim < 0 ? "off" : "dimmed");
        Shadow.saw(s, dim < 0 ? "She was in your room before you got home. She turned your light off on her way out." : "She was in your room before you got home. She turned your light down low, the way she likes it.");
        RunManager.later(20 * 14, () -> {
            if (RunManager.isHomeNow(p, s)) Zones.murmur(p, dim < 0 ? "Your light's off. You left it on this morning. You know you did." : "Your light's turned right down. You've never once used the dimmer.");
        });
    }

    // ------------------------------------------------------------------ developer testing

    static int count() {
        int n = 0;
        for (List<BlockPos> c : lights.values()) n += c.size();
        return n;
    }

    static boolean settled() {
        return front >= FURTHEST && queue.isEmpty() && later.isEmpty();
    }

    /** Developer testing only: what the lights near here are actually showing, against what they should be. */
    static void devReport(BlockPos near, int within) {
        Map<String, Integer> seen = new java.util.TreeMap<>();
        int wrong = 0;
        for (List<BlockPos> c : lights.values()) {
            for (BlockPos at : c) {
                if (at.getSquaredDistance(near) > within * within) continue;
                BlockState st = world.getBlockState(at);
                String key = net.minecraft.registry.Registries.BLOCK.getId(st.getBlock()).getPath() + "@" + LightBlocks.level(st);
                seen.merge(key, 1, Integer::sum);
                if (LightBlocks.isLight(st) && LightBlocks.level(st) != wanted(at)) wrong++;
            }
        }
        Kokuhaku.LOG.info("POWER near {}: {} (wrong {}, queue {}, later {}, front {})", near.toShortString(), seen, wrong, queue.size(), later.size(), (int) front);
        // Anything still shining round here at all, from the world itself.
        Map<String, Integer> lit = new java.util.TreeMap<>();
        List<String> where = new ArrayList<>();
        for (BlockPos at : BlockPos.iterate(near.getX() - 96, 14, near.getZ() - 96, near.getX() + 96, 60, near.getZ() + 96)) {
            if (!world.isChunkLoaded(at.getX() >> 4, at.getZ() >> 4)) continue;
            BlockState st = world.getBlockState(at);
            if (st.getLuminance() < 9) continue;
            String id = net.minecraft.registry.Registries.BLOCK.getId(st.getBlock()).toString();
            lit.merge(id, 1, Integer::sum);
            if (where.size() < 16 && (where.size() < 6 || LightBlocks.isLight(st))) where.add(id + "@" + at.toShortString() + (inTown(at.getX(), at.getZ()) ? "" : " (out of town)"));
        }
        Kokuhaku.LOG.info("POWER still bright within 96: {} e.g. {}", lit, where);
    }

    /** Developer testing only: out everywhere at once, no wave, so the way it comes back can be watched from anywhere. */
    static void devOut(RunState s) {
        out = true;
        front = FURTHEST;
        s.zonesSeen |= OUT_NOW;
        for (List<BlockPos> c : lights.values()) for (BlockPos at : c) queue.add(new long[]{at.asLong(), 0, 0});
    }

    /** Developer testing only: a level for every light at once, near the player, to see them. */
    static void devAll(int level, BlockPos near, int within) {
        for (List<BlockPos> c : lights.values()) {
            for (BlockPos at : c) if (at.getSquaredDistance(near) < within * within) queue.add(new long[]{at.asLong(), level, 0});
        }
    }
}
