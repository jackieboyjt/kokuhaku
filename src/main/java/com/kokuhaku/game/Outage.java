package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.block.LightBlocks;
import com.kokuhaku.block.PowerBlocks;
import com.kokuhaku.entity.StudentEntity;
import com.kokuhaku.net.Net;
import com.kokuhaku.world.terrain.Substation;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.LightType;
import net.minecraft.world.RaycastContext;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * One night in the first half of the month the power goes, every light in town at once (and on the eleventh, she
 * does it herself). It stays off until someone goes out to the substation past the paddies and puts it back: three
 * breaker cabinets in the yard, each wound back in by hand, and then the main switch in the hut. Cranking a cabinet
 * is loud. She's in the yard, in the dark, walking the aisles between the transformers, and she comes to the noise.
 * If she sees you she comes for you; break her line of sight, crouch, keep the tanks between you. Leave it, and the
 * town stays dark till morning, and she's bolder in it.
 */
final class Outage {
    /** Kept in RunState.zonesSeen: this run's outage has been. */
    static final int DONE = 1 << 28;
    /** The night it comes: between these days, and from this minute, give or take. */
    private static final int FIRST_DAY = 8, LAST_DAY = 20, FROM = 18 * 60 + 40, SPREAD = 40;
    /** How long a cabinet takes to wind back in, by difficulty, in ticks. */
    private static final int[] CRANK = {50, 60, 70, 80};
    private static final double REACH = 2.6;
    /** The yard's middle, and how far from it you're there, and how far she'll follow you out. */
    private static final double MID_X = (Substation.FX0 + Substation.FX1) / 2.0, MID_Z = (Substation.FZ0 + Substation.FZ1) / 2.0;
    private static final double SHE_WAKES = 64, SHE_LETS_GO = 34, SHE_LEAVES = 120;
    /** Her: walking the yard, going to a noise, coming for you, looking where she lost you. */
    private enum Mode { PATROL, LISTEN, CHASE, SEARCH }
    private static final double[] PATROL_SPEED = {0.06, 0.065, 0.07, 0.075}, LISTEN_SPEED = {0.1, 0.11, 0.12, 0.13}, CHASE_SPEED = {0.19, 0.205, 0.22, 0.235};
    private static final double SIGHT = 17, CONE = Math.cos(Math.toRadians(65)), CAUGHT = 1.2;
    /** Where she walks, in order: round the transformers and the cabinets, by the hut, along the fence. */
    private static final double[][] BEAT = {{-377.5, -6.5}, {-369.5, -11.5}, {-361.5, -6.5}, {-353.5, -10.5}, {-353.5, -19.5},
            {-360.5, -29.5}, {-369.5, -26.5}, {-377.5, -24.5}, {-378.5, -16.5}, {-386.5, -18.5}, {-386.5, -6.5}};
    private static final Random RANDOM = new Random();

    private static final class Crank {
        BlockPos at;
        int ticks;
    }

    private static final class Her {
        StudentEntity body;
        Mode mode = Mode.PATROL;
        int beat, lost, wait, step;
        double suspicion;
        Vec3d to, lastSeen;
        ServerPlayerEntity after;
    }

    /** Whether the town's out because of this; the yard's level, once found. */
    private static boolean on;
    private static int yard = Integer.MIN_VALUE;
    /** What the substation's own blocks should show, and whether they do yet. */
    private static boolean stationOut, stationShown = true;
    private static final Map<UUID, Crank> cranking = new HashMap<>();
    private static Her her;
    private static boolean warned, testing;
    private static int age;

    private Outage() {
    }

    static void clear() {
        if (her != null && her.body != null) her.body.discard();
        her = null;
        cranking.clear();
        on = false;
        yard = Integer.MIN_VALUE;
        stationOut = false;
        stationShown = true;
        warned = false;
        testing = false;
    }

    /** A Continue: the power's off if it was off when it was saved. */
    static void start(RunState s) {
        on = PowerGrid.out();
        stationOut = on;
        stationShown = false;
    }

    /** Whether she's out at the substation, near you. Nothing else of hers should start while she is. */
    static boolean hunting(ServerPlayerEntity p) {
        return her != null && near(p, SHE_LEAVES);
    }

    private static boolean near(ServerPlayerEntity p, double within) {
        double dx = p.getX() - MID_X, dz = p.getZ() - MID_Z;
        return dx * dx + dz * dz < within * within;
    }

    // ------------------------------------------------------------------ when

    private static int day(RunState s) {
        return FIRST_DAY + new Random(s.seed ^ 0x0FF1CEL).nextInt(LAST_DAY - FIRST_DAY + 1);
    }

    private static int at(RunState s) {
        Random r = new Random(s.seed ^ 0x0FF1CEL);
        r.nextInt();
        return FROM + r.nextInt(SPREAD);
    }

    static void minute(MinecraftServer server, RunState s, List<ServerPlayerEntity> living) {
        // Morning: whatever's still off comes back on its own, the engineer's been.
        if (on && s.minute == Schedule.WAKE + 1) {
            end(s, false);
            return;
        }
        if ((s.zonesSeen & DONE) != 0 || s.day != day(s) || s.minute != at(s)) return;
        s.zonesSeen |= DONE;
        s.markDirty();
        if (s.devoted || Living.active(s) || Kept.on(s) || Festival.on(s) || PowerGrid.out()) return;
        go(server, s, living, false);
    }

    /** Blackout's night: she's cut it herself. The same dark, and the same way back. */
    static void herDoing(MinecraftServer server, RunState s, List<ServerPlayerEntity> living) {
        go(server, s, living, true);
    }

    private static void go(MinecraftServer server, RunState s, List<ServerPlayerEntity> living, boolean blackout) {
        Kokuhaku.LOG.info("Outage: the power's gone{}", blackout ? " (her)" : "");
        on = true;
        warned = false;
        PowerGrid.cut(s);
        stationOut = true;
        stationShown = false;
        cranking.clear();
        if (blackout) return; // Blackout says its own piece.
        for (ServerPlayerEntity p : living) {
            p.playSound(SoundEvents.BLOCK_BEACON_DEACTIVATE, SoundCategory.MASTER, 0.8f, 0.5f);
            if (RunManager.isHomeNow(p, s)) RunManager.tell(p, "The power's gone.", "The light over your bed stutters and dies. Then the street outside.");
            else RunManager.tell(p, "The power's gone.", "Every light in town, from the east end in. The street's black.");
        }
        Shadow.saw(s, "The night the power went, she was out at the substation first. She'd been waiting for you there.");
        RunManager.later(20 * 8, () -> Phone.text(server, s, "Class 2-A", "is everyone else's power out??"));
        RunManager.later(20 * 13, () -> Phone.text(server, s, "Class 2-A", "the whole town's dark. the substation past the paddies does this, my dad just goes out and resets it"));
        RunManager.later(20 * 19, () -> Phone.text(server, s, "Class 2-A", "three cabinets in the yard, wind them back in, then the big switch in the hut. east road, past the rice fields"));
        RunManager.later(20 * 25, () -> Phone.text(server, s, "Class 2-A", "someone go!! i'm not going out there"));
    }

    /** The power's back: someone threw the switch, or it's morning. */
    private static void end(RunState s, boolean fixed) {
        on = false;
        PowerGrid.restore(s);
        stationOut = false;
        stationShown = false;
        cranking.clear();
        if (her != null) {
            Her h = her;
            her = null;
            // Gone between one look and the next.
            RunManager.later(fixed ? 50 : 1, () -> {
                if (h.body != null) h.body.discard();
            });
        }
        Kokuhaku.LOG.info("Outage: the power's back ({})", fixed ? "fixed" : "morning");
    }

    // ------------------------------------------------------------------ the yard

    /** The level of the yard: found from a cabinet, the first time the ground there's loaded. */
    private static int yard(ServerWorld world) {
        if (yard != Integer.MIN_VALUE) return yard;
        int[] b = Substation.BREAKERS[0];
        if (!world.isChunkLoaded(b[0] >> 4, b[1] >> 4)) return Integer.MIN_VALUE;
        for (int y = 70; y > 0; y--) {
            if (world.getBlockState(new BlockPos(b[0], y, b[1])).isOf(PowerBlocks.BREAKER_CABINET)) {
                yard = y - 2;
                Kokuhaku.LOG.info("Outage: the substation yard is at y {}", yard);
                return yard;
            }
        }
        return Integer.MIN_VALUE;
    }

    private static BlockPos cabinet(int i, int g) {
        return new BlockPos(Substation.BREAKERS[i][0], g + 2, Substation.BREAKERS[i][1]);
    }

    private static int tripped(ServerWorld world, int g) {
        int n = 0;
        for (int i = 0; i < Substation.BREAKERS.length; i++) {
            BlockState s = world.getBlockState(cabinet(i, g));
            if (s.isOf(PowerBlocks.BREAKER_CABINET) && s.get(PowerBlocks.TRIPPED)) n++;
        }
        return n;
    }

    /** The substation's own blocks, to match: cabinets tripped, the board dead, the floodlights out but one. */
    private static void show(ServerWorld world) {
        int g = yard(world);
        if (g == Integer.MIN_VALUE) return;
        for (int[] f : Substation.FLOODS) if (!world.isChunkLoaded(f[0] >> 4, f[1] >> 4)) return;
        stationShown = true;
        int flags = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;
        for (int i = 0; i < Substation.BREAKERS.length; i++) {
            BlockPos at = cabinet(i, g);
            BlockState s = world.getBlockState(at);
            if (s.isOf(PowerBlocks.BREAKER_CABINET)) world.setBlockState(at, s.with(PowerBlocks.TRIPPED, stationOut), flags);
        }
        board(world, g, !stationOut);
        for (int k = 0; k < Substation.FLOODS.length; k++) {
            int[] f = Substation.FLOODS[k];
            BlockPos at = new BlockPos(f[0], g + 6, f[1]);
            BlockState s = world.getBlockState(at);
            // The one by the hut's on the emergency supply: low, and not steady.
            if (s.isOf(PowerBlocks.FLOODLIGHT)) world.setBlockState(at, s.with(LightBlocks.LEVEL, stationOut ? (k == 0 ? 4 : 0) : 15), flags);
        }
        BlockPos lamp = new BlockPos(Substation.HX0 + 4, g + 4, Substation.HZ0 + 3);
        BlockState l = world.getBlockState(lamp);
        if (LightBlocks.isLight(l)) world.setBlockState(lamp, LightBlocks.at(l, stationOut ? 0 : 15), flags);
    }

    private static void board(ServerWorld world, int g, boolean live) {
        for (int x : Substation.PANELS) {
            for (int dy = 2; dy <= 3; dy++) {
                BlockPos at = new BlockPos(x, g + dy, Substation.PANEL_Z);
                BlockState s = world.getBlockState(at);
                if (s.isOf(PowerBlocks.BREAKER_PANEL) || s.isOf(PowerBlocks.METER_PANEL)) world.setBlockState(at, s.with(PowerBlocks.ON, live), Block.NOTIFY_LISTENERS | Block.FORCE_STATE);
            }
        }
    }

    // ------------------------------------------------------------------ every tick

    static void tick(MinecraftServer server, RunState s, List<ServerPlayerEntity> living) {
        ServerWorld world = server.getOverworld();
        age++;
        if (!stationShown) {
            boolean anyone = false;
            for (ServerPlayerEntity p : living) anyone |= near(p, 160);
            if (anyone && age % 10 == 0) show(world);
        }
        if (!on) return;
        int g = yard(world);
        // The one floodlight on the emergency supply, not quite holding.
        if (g != Integer.MIN_VALUE && age % 7 == 0 && stationShown) {
            int[] f = Substation.FLOODS[0];
            BlockPos at = new BlockPos(f[0], g + 6, f[1]);
            BlockState st = world.getBlockState(at);
            if (st.isOf(PowerBlocks.FLOODLIGHT)) {
                int level = RANDOM.nextInt(9) == 0 ? 0 : RANDOM.nextInt(5) == 0 ? 7 : 4;
                if (st.get(LightBlocks.LEVEL) != level) world.setBlockState(at, st.with(LightBlocks.LEVEL, level), Block.NOTIFY_LISTENERS | Block.FORCE_STATE);
            }
        }
        cranks(s, living, g);
        herTick(world, s, living, g);
        if (age % 20 == 0) arriving(world, s, living);
    }

    /** The first one to the gate: a text, from her. */
    private static void arriving(ServerWorld world, RunState s, List<ServerPlayerEntity> living) {
        if (warned || s.mystery().yanderes.isEmpty()) return;
        for (ServerPlayerEntity p : living) {
            if (!near(p, 30)) continue;
            warned = true;
            Phone.fromHer(p.server, s, "it's so dark out here. i can see your phone from across the yard");
            return;
        }
    }

    // ------------------------------------------------------------------ hands on

    static boolean use(ServerPlayerEntity p, RunState s, BlockPos pos, BlockState state) {
        if (state.isOf(PowerBlocks.BREAKER_CABINET)) {
            if (!state.get(PowerBlocks.TRIPPED)) {
                Zones.murmur(p, "This one's in. The needle on its little dial is lying still.");
                return true;
            }
            if (cranking.containsKey(p.getUuid())) return true;
            Crank c = new Crank();
            c.at = pos.toImmutable();
            cranking.put(p.getUuid(), c);
            Zones.murmur(p, "You fit the handle and start winding. It's loud. Stay close.");
            return true;
        }
        if (state.isOf(PowerBlocks.BREAKER_PANEL)) {
            ServerWorld world = p.getServerWorld();
            int g = yard(world);
            if (state.get(PowerBlocks.ON) || g == Integer.MIN_VALUE) {
                Zones.murmur(p, "The board hums. All the needles are up.");
                return true;
            }
            int left = tripped(world, g);
            if (left > 0) {
                world.playSound(null, pos, SoundEvents.BLOCK_IRON_TRAPDOOR_CLOSE, SoundCategory.BLOCKS, 1f, 0.6f);
                Zones.murmur(p, "You throw the main switch. It drops straight back with a bang. " + (left == 1 ? "One cabinet" : left + " cabinets") + " in the yard still tripped.");
                noise(pos, 26);
                return true;
            }
            world.playSound(null, pos, SoundEvents.BLOCK_PISTON_EXTEND, SoundCategory.BLOCKS, 1f, 0.5f);
            world.playSound(null, pos, SoundEvents.BLOCK_BEACON_ACTIVATE, SoundCategory.BLOCKS, 1.2f, 0.7f);
            board(world, g, true);
            fixed(p, s);
            return true;
        }
        if (state.isOf(PowerBlocks.METER_PANEL)) {
            Zones.murmur(p, state.get(PowerBlocks.ON) ? "6.6 kV. Every needle where it should be." : "Every needle on the board is lying on zero.");
            return true;
        }
        return false;
    }

    private static void fixed(ServerPlayerEntity p, RunState s) {
        Kokuhaku.LOG.info("Outage: {} put the power back", p.getGameProfile().getName());
        end(s, true);
        for (ServerPlayerEntity q : p.server.getPlayerManager().getPlayerList()) {
            RunManager.tell(q, "The power's back.", q == p ? "Out across the paddies, the town comes back on, street by street." : "The lights come back, street by street, from the east.");
        }
        Shadow.saw(s, "You put the power back on at the substation. She was there in the dark with you the whole time.");
        if (!s.mystery().yanderes.isEmpty()) RunManager.later(20 * 9, () -> Phone.fromHer(p.server, s, "you were so brave out there. i was right behind you, you know"));
    }

    private static void cranks(RunState s, List<ServerPlayerEntity> living, int g) {
        if (cranking.isEmpty()) return;
        for (ServerPlayerEntity p : new ArrayList<>(living)) {
            Crank c = cranking.get(p.getUuid());
            if (c == null) continue;
            ServerWorld world = p.getServerWorld();
            BlockState st = world.getBlockState(c.at);
            if (!st.isOf(PowerBlocks.BREAKER_CABINET) || !st.get(PowerBlocks.TRIPPED) || !on) {
                cranking.remove(p.getUuid());
                continue;
            }
            if (p.getPos().distanceTo(Vec3d.ofCenter(c.at)) > REACH + 0.6) {
                cranking.remove(p.getUuid());
                p.sendMessage(Text.literal("You let go of the handle. It spins back."), true);
                world.playSound(null, c.at, SoundEvents.BLOCK_CHAIN_FALL, SoundCategory.BLOCKS, 1f, 0.7f);
                continue;
            }
            c.ticks++;
            int need = CRANK[s.difficulty.ordinal()];
            if (c.ticks % 8 == 0) {
                world.playSound(null, c.at, SoundEvents.BLOCK_CHAIN_PLACE, SoundCategory.BLOCKS, 1f, 0.55f + c.ticks / (float) need * 0.4f);
                noise(c.at, 30);
            }
            int bars = Math.min(10, c.ticks * 10 / need);
            p.sendMessage(Text.literal("Winding  " + "|".repeat(bars) + ".".repeat(10 - bars)), true);
            if (c.ticks >= need) {
                cranking.remove(p.getUuid());
                world.setBlockState(c.at, st.with(PowerBlocks.TRIPPED, false), Block.NOTIFY_LISTENERS | Block.FORCE_STATE);
                world.playSound(null, c.at, SoundEvents.BLOCK_IRON_DOOR_CLOSE, SoundCategory.BLOCKS, 1.2f, 0.5f);
                noise(c.at, 40);
                int left = g == Integer.MIN_VALUE ? 0 : tripped(world, g);
                p.sendMessage(Text.literal(""), true);
                Zones.murmur(p, left == 0 ? "It clunks home. That's all three. Now the main switch, in the hut." : "It clunks home. " + left + " to go.");
            }
        }
    }

    /** Something loud in the yard: she comes to see. */
    private static void noise(BlockPos at, double heard) {
        if (her == null || her.body == null || her.mode == Mode.CHASE) return;
        if (her.body.getPos().distanceTo(Vec3d.ofCenter(at)) > heard) return;
        her.mode = Mode.LISTEN;
        her.to = Vec3d.ofBottomCenter(at).add(RANDOM.nextDouble() * 2 - 1, 0, 2 + RANDOM.nextDouble());
        her.wait = 0;
    }

    // ------------------------------------------------------------------ her

    private static void herTick(ServerWorld world, RunState s, List<ServerPlayerEntity> living, int g) {
        if (g == Integer.MIN_VALUE || s.devoted || s.mystery().yanderes.isEmpty()) return;
        List<ServerPlayerEntity> near = new ArrayList<>();
        for (ServerPlayerEntity p : living) if (near(p, SHE_LEAVES) && !Accomplice.is(p) && !RunManager.isGhost(p)) near.add(p);
        if (her == null) {
            boolean close = false;
            for (ServerPlayerEntity p : near) close |= near(p, SHE_WAKES);
            if (close) spawn(world, s, near, g);
            return;
        }
        if (her.body == null || her.body.isRemoved()) {
            her = null;
            return;
        }
        if (near.isEmpty()) {
            her.body.discard();
            her = null;
            return;
        }
        walk(world, s, near, g);
    }

    private static void spawn(ServerWorld world, RunState s, List<ServerPlayerEntity> near, int g) {
        // Wherever on her beat is furthest from all of you.
        int best = 0;
        double bestD = -1;
        for (int i = 0; i < BEAT.length; i++) {
            double d = Double.MAX_VALUE;
            for (ServerPlayerEntity p : near) d = Math.min(d, Math.hypot(p.getX() - BEAT[i][0], p.getZ() - BEAT[i][1]));
            if (d > bestD) {
                bestD = d;
                best = i;
            }
        }
        StudentEntity body = Kokuhaku.STUDENT.create(world);
        if (body == null) return;
        Vec3d at = new Vec3d(BEAT[best][0], g + 1, BEAT[best][1]);
        body.refreshPositionAndAngles(at.x, at.y, at.z, 0f, 0f);
        body.setSkin(s.freeYandere());
        body.setPeek(StudentEntity.SILHOUETTE);
        body.setAiDisabled(true);
        body.setNoGravity(true);
        body.noClip = true;
        world.spawnEntity(body);
        her = new Her();
        her.body = body;
        her.beat = (best + 1) % BEAT.length;
        her.to = beat(her.beat, g);
        Kokuhaku.LOG.info("Outage: she's in the substation yard at {}", BlockPos.ofFloored(at).toShortString());
    }

    private static Vec3d beat(int i, int g) {
        return new Vec3d(BEAT[i][0], g + 1, BEAT[i][1]);
    }

    private static void walk(ServerWorld world, RunState s, List<ServerPlayerEntity> near, int g) {
        Her h = her;
        StudentEntity body = h.body;
        Vec3d at = body.getPos();
        int d = s.difficulty.ordinal();
        // Who she can see, and how well.
        ServerPlayerEntity seen = null;
        double seenBy = 0;
        for (ServerPlayerEntity p : near) {
            double by = sees(world, body, p);
            if (by > seenBy) {
                seenBy = by;
                seen = p;
            }
        }
        if (h.mode != Mode.CHASE) {
            h.suspicion = seen != null ? Math.min(1.2, h.suspicion + 0.03 + seenBy * 0.09) : Math.max(0, h.suspicion - 0.006);
            if (h.suspicion >= 1 && seen != null) {
                h.mode = Mode.CHASE;
                h.after = seen;
                h.lost = 0;
                Kokuhaku.LOG.info("Outage: she's seen {}", seen.getGameProfile().getName());
                seen.playSound(SoundEvents.ENTITY_WARDEN_HEARTBEAT, SoundCategory.MASTER, 1f, 1.2f);
                Zones.murmur(seen, "She's turned your way. She's walking faster.");
                seen.addStatusEffect(new StatusEffectInstance(StatusEffects.SPEED, 60, 0, false, false));
            }
        }
        double speed;
        Vec3d target;
        switch (h.mode) {
            case CHASE -> {
                ServerPlayerEntity p = h.after;
                if (p == null || p.isRemoved() || !near.contains(p)) {
                    toBeat(h, g);
                    return;
                }
                boolean sight = seen == p || sees(world, body, p) > 0 || body.getPos().distanceTo(p.getPos()) < 3.5;
                if (sight) {
                    h.lastSeen = p.getPos();
                    h.lost = 0;
                } else h.lost++;
                // Out past the fence and away: she stops there and watches you go.
                if (!near(p, SHE_LETS_GO)) {
                    Zones.murmur(p, "She stops at the fence. When you look back she's still there, watching you go.");
                    h.mode = Mode.SEARCH;
                    h.to = at;
                    h.wait = 120;
                    h.suspicion = 0.4;
                    return;
                }
                if (h.lost > 50) {
                    h.mode = Mode.SEARCH;
                    h.to = h.lastSeen;
                    h.wait = 80;
                    h.suspicion = 0.5;
                    Kokuhaku.LOG.info("Outage: she's lost {}", p.getGameProfile().getName());
                }
                target = sight ? p.getPos() : h.lastSeen;
                speed = CHASE_SPEED[d];
                Vec3d gap = p.getPos().subtract(at);
                if (gap.horizontalLength() < CAUGHT && Math.abs(gap.y) < 2.5) {
                    caught(p, s);
                    return;
                }
                h.step++;
                int every = gap.horizontalLength() < 7 ? 7 : 14;
                if (h.step % every == 0) p.playSound(SoundEvents.ENTITY_WARDEN_HEARTBEAT, SoundCategory.MASTER, 1f, gap.horizontalLength() < 7 ? 1.15f : 0.95f);
            }
            case LISTEN, SEARCH -> {
                target = h.to;
                speed = h.mode == Mode.LISTEN ? LISTEN_SPEED[d] : PATROL_SPEED[d] * 1.4;
                if (target == null || horizontal(at, target) < 0.8) {
                    // There, looking about.
                    if (++h.wait > (h.mode == Mode.LISTEN ? 70 : 140)) toBeat(h, g);
                    else body.setHeadYaw(body.getHeadYaw() + (float) Math.sin(h.wait / 9.0) * 6f);
                    return;
                }
            }
            default -> {
                target = h.to;
                speed = PATROL_SPEED[d];
                if (horizontal(at, target) < 0.8) {
                    if (++h.wait > 40) {
                        h.wait = 0;
                        h.beat = (h.beat + 1) % BEAT.length;
                        h.to = beat(h.beat, g);
                    }
                    return;
                }
            }
        }
        step(world, h, target, speed);
    }

    private static void toBeat(Her h, int g) {
        h.mode = Mode.PATROL;
        h.after = null;
        h.wait = 0;
        // Back to the nearest point on her way round.
        Vec3d at = h.body.getPos();
        double best = Double.MAX_VALUE;
        for (int i = 0; i < BEAT.length; i++) {
            double d = Math.hypot(at.x - BEAT[i][0], at.z - BEAT[i][1]);
            if (d < best) {
                best = d;
                h.beat = i;
            }
        }
        h.to = beat(h.beat, g);
    }

    private static double horizontal(Vec3d a, Vec3d b) {
        return Math.hypot(a.x - b.x, a.z - b.z);
    }

    /** One step toward where she's going, round anything in the way. */
    private static void step(ServerWorld world, Her h, Vec3d target, double speed) {
        StudentEntity body = h.body;
        Vec3d at = body.getPos();
        Vec3d to = new Vec3d(target.x - at.x, 0, target.z - at.z);
        double gap = to.length();
        if (gap < 0.01) return;
        Vec3d dir = to.multiply(1 / gap);
        double len = Math.min(gap, speed);
        Vec3d next = null;
        for (int turn : new int[]{0, 30, -30, 60, -60, 90, -90, 135, -135}) {
            Vec3d d = dir.rotateY((float) Math.toRadians(turn));
            Vec3d p = at.add(d.multiply(len));
            double y = stand(world, p.x, p.z, at.y);
            if (Double.isNaN(y) || !room(world, p.x, y, p.z)) continue;
            next = new Vec3d(p.x, y, p.z);
            break;
        }
        if (next == null) return;
        float yaw = (float) (Math.toDegrees(Math.atan2(next.z - at.z, next.x - at.x)) - 90);
        body.refreshPositionAndAngles(next.x, next.y, next.z, yaw, 0f);
        body.setBodyYaw(yaw);
        body.setHeadYaw(yaw);
        // Gravel, under her feet.
        if (++h.step % (speed > 0.15 ? 6 : 12) == 0) Zones.sound(world, next, SoundEvents.BLOCK_GRAVEL_STEP, speed > 0.15 ? 0.8f : 0.45f, 0.85f + RANDOM.nextFloat() * 0.1f);
    }

    /** Where she'd stand at x, z: on whatever's solid, a step up or a short drop from where she is. */
    private static double stand(ServerWorld world, double x, double z, double from) {
        int top = MathHelper.floor(from) + 1;
        for (int y = top; y >= top - 3; y--) {
            BlockPos at = BlockPos.ofFloored(x, y, z);
            VoxelShape shape = world.getBlockState(at).getCollisionShape(world, at);
            if (!shape.isEmpty()) {
                double stand = y + shape.getMax(Direction.Axis.Y);
                return stand - from > 1.05 ? Double.NaN : stand;
            }
        }
        return Double.NaN;
    }

    private static boolean room(ServerWorld world, double x, double y, double z) {
        if (!world.getFluidState(BlockPos.ofFloored(x, y + 0.2, z)).isEmpty()) return false;
        return world.isSpaceEmpty(new Box(x - 0.3, y + 0.05, z - 0.3, x + 0.3, y + 1.8, z + 0.3));
    }

    /** How well she sees you: 0 not at all, up to 1 right in front of her. */
    private static double sees(ServerWorld world, StudentEntity body, ServerPlayerEntity p) {
        Vec3d eyes = body.getPos().add(0, 1.6, 0), you = p.getEyePos();
        Vec3d to = you.subtract(eyes);
        double dist = to.length();
        double range = SIGHT;
        if (p.isSneaking()) range *= 0.55;
        // In the floodlight's spill, or a torch, you're plain to see.
        if (world.getLightLevel(LightType.BLOCK, p.getBlockPos()) >= 7) range *= 1.4;
        if (dist > range) return 0;
        // Close enough, she hears you whichever way she's facing.
        boolean heard = dist < (p.isSneaking() ? 2.5 : 5);
        Vec3d facing = Vec3d.fromPolar(0, body.getHeadYaw());
        Vec3d flat = new Vec3d(to.x, 0, to.z).normalize();
        if (!heard && facing.dotProduct(flat) < CONE) return 0;
        var hit = world.raycast(new RaycastContext(eyes, you, RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, body));
        if (hit.getType() != HitResult.Type.MISS) return 0;
        return 1 - dist / range;
    }

    private static void caught(ServerPlayerEntity p, RunState s) {
        Kokuhaku.LOG.info("Outage: she caught {} at the substation", p.getGameProfile().getName());
        Her h = her;
        her = null;
        if (h != null && h.body != null) h.body.discard();
        cranking.remove(p.getUuid());
        if (testing && System.getenv("KOKUHAKU_ZONE_GRAB") == null) {
            Zones.murmur(p, "A hand on your shoulder, in the dark between the transformers. (Testing: let go.)");
            return;
        }
        Shadow.saw(s, "At the substation in the dark, between the transformers, she put her hand on your shoulder.");
        RunManager.caughtOutside(p, s);
    }

    // ------------------------------------------------------------------ what to do

    static String objective(ServerPlayerEntity p, RunState s) {
        if (!on || s.minute >= s.difficulty.curfew - 45 || RunManager.isGhost(p)) return null;
        ServerWorld world = p.getServerWorld();
        int g = yard(world);
        int left = g == Integer.MIN_VALUE || !stationShown ? 3 : tripped(world, g);
        if (left == 0) return RunManager.tier(s, "Throw the main switch in the substation's hut.", "The main switch, in the hut.", "The hut.", "The switch.");
        String count = "(" + (Substation.BREAKERS.length - left) + " of " + Substation.BREAKERS.length + ")";
        if (near(p, 40)) return RunManager.tier(s, "Wind the three breaker cabinets back in " + count + ". She's in the yard. Keep out of her sight.", "Reset the cabinets " + count + ". Stay out of her sight.", "The cabinets " + count + ".", "Someone's in the yard.");
        return RunManager.tier(s, "The power's out. Reset the breakers at the substation, out past the paddies on the east road.", "Power cut. The substation, east, past the paddies.", "Everything's dark.", "She likes the dark.");
    }

    static BlockPos waypoint(ServerPlayerEntity p, RunState s) {
        if (!on || s.minute >= s.difficulty.curfew - 45) return null;
        ServerWorld world = p.getServerWorld();
        int g = yard(world);
        if (g == Integer.MIN_VALUE || !near(p, 45)) return new BlockPos(Substation.FX0 - 2, g == Integer.MIN_VALUE ? 21 : g + 1, (Substation.GATE0 + Substation.GATE1) / 2);
        if (tripped(world, g) == 0) return new BlockPos(Substation.HDOOR, g + 1, Substation.HZ1 + 1);
        BlockPos best = null;
        for (int i = 0; i < Substation.BREAKERS.length; i++) {
            BlockPos c = cabinet(i, g);
            BlockState st = world.getBlockState(c);
            if (!st.isOf(PowerBlocks.BREAKER_CABINET) || !st.get(PowerBlocks.TRIPPED)) continue;
            if (best == null || c.getSquaredDistance(p.getPos()) < best.getSquaredDistance(p.getPos())) best = c;
        }
        return best == null ? null : best.down();
    }

    static boolean on() {
        return on;
    }

    // ------------------------------------------------------------------ developer testing

    private static void shot(ServerPlayerEntity p) {
        ServerPlayNetworking.send(p, Net.SHOT, PacketByteBufs.empty());
    }

    /** Developer testing only: up in the air over the town, out of the traffic, to watch it all go. */
    private static void hover(ServerPlayerEntity p, boolean up) {
        p.getAbilities().allowFlying = up;
        p.getAbilities().flying = up;
        p.sendAbilitiesUpdate();
    }

    /** Developer testing only: the yard's level, or a guess at it before it's been found. */
    private static int devYard(ServerWorld world) {
        int g = yard(world);
        if (g == Integer.MIN_VALUE) Kokuhaku.LOG.info("POWER yard not found yet");
        return g == Integer.MIN_VALUE ? 20 : g;
    }

    /**
     * Developer testing only. KOKUHAKU_STAGE=outage: a night on day 4, the town lit, and then the power goes with you
     * standing in it; then the substation in the dark, the cabinets, her, and the lights coming back.
     * KOKUHAKU_STAGE=substation: the yard by day, from the gate. Screenshots all the way.
     */
    static void dev(ServerPlayerEntity p, RunState s, boolean night) {
        testing = true;
        ServerWorld world = p.getServerWorld();
        s.day = 4;
        s.scenarioDay = s.day;
        s.minute = night ? 20 * 60 : 11 * 60;
        s.zonesSeen |= DONE;
        world.setTimeOfDay(Schedule.worldTime(s.day, s.minute));
        world.setWeather(12000, 0, false, false);
        RunManager.sendState(p, s);
        if (Talk.waiting(p)) Talk.choose(p, 0);
        if (!night) {
            p.teleport(world, Substation.FX0 - 6.5, 23, (Substation.GATE0 + Substation.GATE1) / 2.0 + 0.5, -90f, 8f);
            RunManager.later(120, () -> {
                int g = devYard(world);
                p.teleport(world, Substation.FX0 - 6.5, g + 1, (Substation.GATE0 + Substation.GATE1) / 2.0 + 0.5, -90f, 8f);
            });
            int[][] views = {{-396, -12, -90, 8}, {-345, 8, 135, 15}, {-395, -36, -40, 12}, {-372, -9, 180, 10}, {-383, -24, 180, 5}};
            for (int i = 0; i < views.length; i++) {
                int[] v = views[i];
                RunManager.later(200 + i * 100, () -> p.teleport(world, v[0] + 0.5, devYard(world) + 1 + (v[3] > 10 ? 4 : 0), v[1] + 0.5, v[2], v[3]));
                RunManager.later(260 + i * 100, () -> shot(p));
            }
            return;
        }
        // Somewhere on a lit street first.
        String[] town = System.getenv().getOrDefault("KOKUHAKU_POWER_TOWN", "-650.5,-205.5,90,14,31").split(",");
        double tx = Double.parseDouble(town[0]), tz = Double.parseDouble(town[1]), ty = town.length > 4 ? Double.parseDouble(town[4]) : 22;
        hover(p, true);
        p.teleport(world, tx, ty, tz, Float.parseFloat(town[2]), Float.parseFloat(town[3]));
        // When the edge of it gets here.
        int reaches = (int) (Math.hypot(tx - MID_X, tz - MID_Z) / 3.2);
        int t = 160;
        RunManager.later(t, () -> {
            shot(p);
            Kokuhaku.LOG.info("POWER {} lights known", PowerGrid.count());
            PowerGrid.devReport(p.getBlockPos(), 80);
            go(p.server, s, p.server.getPlayerManager().getPlayerList(), false);
        });
        // The edge reaches here a couple of seconds on; catch it on the way.
        for (int k = 0; k < 8; k++) RunManager.later(t + reaches - 10 + k * 11, () -> shot(p));
        RunManager.later(t + 300, () -> {
            shot(p);
            PowerGrid.devReport(p.getBlockPos(), 80);
        });
        RunManager.later(t + 150, () -> PowerGrid.devReport(p.getBlockPos(), 80));
        t += 360;
        // Out to the substation.
        RunManager.later(t, () -> hover(p, false));
        RunManager.later(t, () -> p.teleport(world, Substation.FX0 - 6.5, 23, (Substation.GATE0 + Substation.GATE1) / 2.0 + 0.5, -90f, 8f));
        RunManager.later(t + 120, () -> {
            int g = devYard(world);
            p.teleport(world, Substation.FX0 - 6.5, g + 1, (Substation.GATE0 + Substation.GATE1) / 2.0 + 0.5, -90f, 8f);
        });
        RunManager.later(t + 200, () -> shot(p));
        // Over the yard from the hut roof, to see her down there.
        RunManager.later(t + 205, () -> {
            hover(p, true);
            p.teleport(world, -386.5, devYard(world) + 11, -27.5, -50f, 30f);
        });
        RunManager.later(t + 225, () -> {
            shot(p);
            if (her != null) Kokuhaku.LOG.info("POWER from the roof: her at {} mode {}", her.body.getBlockPos().toShortString(), her.mode);
            hover(p, false);
        });
        RunManager.later(t + 230, () -> {
            if (her != null) Kokuhaku.LOG.info("POWER her at {} mode {}", her.body.getBlockPos().toShortString(), her.mode);
            int g = devYard(world);
            p.teleport(world, -372.5, g + 1, -12.5, 180f, 15f);
        });
        RunManager.later(t + 260, () -> shot(p));
        // Each cabinet in turn.
        for (int i = 0; i < Substation.BREAKERS.length; i++) {
            int k = i, at = t + 300 + i * 160;
            RunManager.later(at, () -> {
                int g = devYard(world);
                BlockPos c = cabinet(k, g);
                p.teleport(world, c.getX() + 0.5, g + 1, c.getZ() + 1.8, 180f, 20f);
                use(p, s, c, world.getBlockState(c));
                if (her != null) Kokuhaku.LOG.info("POWER her at {} mode {} suspicion {}", her.body.getBlockPos().toShortString(), her.mode, String.format("%.2f", her.suspicion));
            });
            RunManager.later(at + 30, () -> shot(p));
            RunManager.later(at + 110, () -> {
                shot(p);
                if (her != null) Kokuhaku.LOG.info("POWER her at {} mode {}", her.body.getBlockPos().toShortString(), her.mode);
            });
        }
        t += 300 + 3 * 160;
        RunManager.later(t, () -> {
            int g = devYard(world);
            p.teleport(world, -384.5, g + 1, -24.5, 180f, 10f);
            Kokuhaku.LOG.info("POWER {} cabinets tripped, yard {}", tripped(world, g), yard);
        });
        RunManager.later(t + 30, () -> shot(p));
        RunManager.later(t + 50, () -> {
            int g = devYard(world);
            BlockPos panel = new BlockPos(Substation.PANELS[1], g + 2, Substation.PANEL_Z);
            use(p, s, panel, world.getBlockState(panel));
        });
        RunManager.later(t + 80, () -> shot(p));
        // Back in town as it comes back on.
        RunManager.later(t + 100, () -> {
            PowerGrid.devOut(s);
            hover(p, true);
            p.teleport(world, tx, ty, tz, Float.parseFloat(town[2]), Float.parseFloat(town[3]));
        });
        RunManager.later(t + 260, () -> {
            shot(p);
            PowerGrid.restore(s);
        });
        for (int k = 0; k < 8; k++) RunManager.later(t + 260 + reaches - 10 + k * 11, () -> shot(p));
        RunManager.later(t + 600, () -> shot(p));
        // Home: your room, the switch, the dimmer.
        t += 640;
        RunManager.later(t, () -> {
            com.kokuhaku.world.town.Town.Home home = RunManager.homeFor(s, p);
            BlockPos sw = home == null ? null : PowerGrid.roomSwitch(home);
            if (sw == null) {
                Kokuhaku.LOG.info("POWER no switch at home");
                return;
            }
            hover(p, false);
            Direction f = world.getBlockState(sw).get(LightBlocks.LightSwitch.FACING);
            Vec3d at = Vec3d.ofBottomCenter(sw.offset(f, 3).down());
            p.teleport(world, at.x, at.y, at.z, f.getOpposite().asRotation(), -12f);
            Kokuhaku.LOG.info("POWER at home, switch at {}, {} lights in the room", sw.toShortString(), PowerGrid.roomLights(home).size());
        });
        int[][] steps = {{1, 0}, {1, 1}, {1, 3}, {0, 0}};
        for (int i = 0; i < steps.length; i++) {
            int[] st = steps[i];
            RunManager.later(t + 60 + i * 50, () -> {
                com.kokuhaku.world.town.Town.Home home = RunManager.homeFor(s, p);
                if (home == null) return;
                PowerGrid.setSwitch(home, st[0] == 1, st[1]);
                PowerGrid.setRoom(home, st[0] == 1 ? LightBlocks.STEPS[st[1]] : 0);
            });
            RunManager.later(t + 90 + i * 50, () -> shot(p));
        }
    }
}
