package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.world.terrain.ChinetsuTerrain;
import com.kokuhaku.world.terrain.Horizon;
import com.kokuhaku.world.terrain.LandShape;
import com.kokuhaku.world.terrain.TownMask;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.entity.vehicle.BoatEntity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Heightmap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The far edge of the country, seen from the player's side. Out on the slopes of the mountains round it all, you're
 * told you should go back; go on anyway and the way leads you round and back, a little more firmly the further you
 * push, on foot or riding anything. Out at sea it's the sea that decides: too far out, swimming or in a boat, and a
 * wave comes in out of the dark, knocks you under, and you come round on the nearest beach, coughing up salt water.
 * Never a wall, and never a word about why.
 */
final class WorldEdge {
    /** How often it looks, in ticks, and how long before it says so again. */
    private static final int EVERY = 4, SAY_AGAIN = 20 * 40;
    /** The scenes (Cutscene.Type WAVE and ASHORE), how long each runs, and when the wave reaches you (half way). */
    private static final int WAVE_SCENE = 15, ASHORE_SCENE = 16, WAVE_TICKS = 110, HIT = WAVE_TICKS / 2, ASHORE_TICKS = 230;
    /** How near the wall of spray comes before it breaks over you, and how near its clouds of spume are still drawn. */
    private static final double WAVE_NEAREST = 3.5, CLOUD_NEAREST = 6;
    /** The middle of town, to head for once you're back over the map. */
    private static final double TOWN_X = -712, TOWN_Z = -120;
    private static final Map<UUID, Integer> said = new HashMap<>();
    /** Players a wave's already coming for, and the tick it came, so it only comes once. */
    private static final Map<UUID, Integer> underTheWave = new HashMap<>();
    /** Longer than any wave and coming round after it: past this, whatever was meant to let them go never ran. */
    private static final int WAVE_FORGOTTEN = WAVE_TICKS + ASHORE_TICKS + 40;
    private static int ticks = 0;

    private WorldEdge() {
    }

    static void tick(RunState s, List<ServerPlayerEntity> players) {
        if (++ticks % EVERY != 0) return;
        // A wave whose ending was lost (a Save & Quit halfway through, say) doesn't keep its hold on you for good.
        underTheWave.values().removeIf(since -> ticks - since > WAVE_FORGOTTEN);
        for (ServerPlayerEntity p : players) {
            LandShape land = Zones.land(p.getServerWorld());
            if (land == null || p.isSpectator() || RunManager.isGhost(p) || underTheWave.containsKey(p.getUuid())) continue;
            int x = p.getBlockX(), z = p.getBlockZ();
            TownMask mask = TownMask.current();
            double d = mask.distance(x, z);
            Entity riding = p.getRootVehicle();
            boolean sea = p.isTouchingWater() || riding instanceof BoatEntity || land.seaward(x, z) > 0;
            double warn = sea ? Horizon.SEA_TURN_BACK : Horizon.TURN_BACK, push = sea ? Horizon.SEA_PUSH_BACK : Horizon.PUSH_BACK;
            if (d < warn) continue;
            Integer last = said.get(p.getUuid());
            if (last == null || ticks - last > SAY_AGAIN) {
                said.put(p.getUuid(), ticks);
                Zones.murmur(p, sea ? "It's a long way out, and getting colder. You should go back." : "The path's gone. You should go back.");
                Kokuhaku.LOG.info("World's edge: turned {} back at {} {} ({} from the map)", p.getGameProfile().getName(), x, z, (int) d);
            }
            if (d < push) continue;
            // Back the way the map is: down the slope of the distance to it.
            double gx = mask.distance(x + 8, z) - mask.distance(x - 8, z), gz = mask.distance(x, z + 8) - mask.distance(x, z - 8);
            double len = Math.sqrt(gx * gx + gz * gz);
            if (len < 1e-3) continue;
            if (sea) {
                wave(s, p, new Vec3d(gx / len, 0, gz / len));
                continue;
            }
            double strength = 0.06 + 0.22 * MathHelper.clamp((d - push) / 60, 0, 1);
            Entity moved = riding != null ? riding : p;
            moved.addVelocity(-gx / len * strength, 0, -gz / len * strength);
            moved.velocityModified = true;
        }
    }

    /**
     * Too far out. You hear it before you see it: a roar coming up behind you out of the dark, spray, you look round,
     * and it's over you. Under, turning over, and the picture goes to black (Cutscene WAVE). When you come round
     * you're lying on the nearest beach, and you get yourself up (Cutscene ASHORE). The boat, if you had one, is gone.
     */
    private static void wave(RunState s, ServerPlayerEntity p, Vec3d outward) {
        UUID id = p.getUuid();
        underTheWave.put(id, ticks);
        ServerWorld world = p.getServerWorld();
        Kokuhaku.LOG.info("World's edge: a wave took {} at {} {}", p.getGameProfile().getName(), p.getBlockX(), p.getBlockZ());
        Vec3d from = p.getPos().add(outward.multiply(22)).add(0, 3, 0);
        RunManager.sendSceneAt(p, WAVE_SCENE, p.getEyePos(), from, WAVE_TICKS);
        // You hear it coming before anything: the low rumble out of the dark, growing.
        Sfx.at(p, com.kokuhaku.ModSounds.RUMBLE_SUB, from, 1f, 0.6f);
        world.playSound(null, p.getBlockPos(), SoundEvents.WEATHER_RAIN_ABOVE, SoundCategory.WEATHER, 2.5f, 0.5f);
        // It comes in from further out, a wall of spray rolling towards you, higher as it comes.
        for (int t = 0; t <= HIT; t += 2) {
            int at = t;
            RunManager.later(t, () -> {
                if (p.isRemoved()) return;
                Entity riding = p.getRootVehicle();
                if (riding != null) riding.setVelocity(Vec3d.ZERO);
                // It stops just short of your face: a wall of it a few blocks off reads as a wave, and the same spray
                // drawn on your eyes reads as lumps.
                double back = WAVE_NEAREST + (22 - WAVE_NEAREST) * (1 - at / (double) HIT);
                Vec3d c = p.getPos().add(outward.multiply(back));
                Vec3d across = new Vec3d(-outward.z, 0, outward.x);
                double rise = 1.2 + 3.6 * at / (double) HIT;
                for (int i = -12; i <= 12; i++) {
                    Vec3d w = c.add(across.multiply(i * 0.9));
                    world.spawnParticles(ParticleTypes.SPLASH, w.x, p.getY() + rise * 0.5, w.z, 14, 0.4, rise * 0.5, 0.4, 0.1);
                    if (back > CLOUD_NEAREST) world.spawnParticles(ParticleTypes.CLOUD, w.x, p.getY() + rise, w.z, 2, 0.3, 0.2, 0.3, 0.02);
                }
                if (at % 8 == 0) world.playSound(null, p.getBlockPos(), SoundEvents.AMBIENT_UNDERWATER_LOOP_ADDITIONS_RARE, SoundCategory.WEATHER, 1.5f + at / 14f, 0.6f);
            });
        }
        RunManager.later(HIT, () -> {
            if (p.isRemoved()) return;
            world.playSound(null, p.getBlockPos(), SoundEvents.ENTITY_PLAYER_SPLASH_HIGH_SPEED, SoundCategory.WEATHER, 3f, 0.5f);
            // It hits like a wall: the whole world lurches, and the deep roar of it under everything.
            Fx.to(p).shake(0.9f, 18, 9f).sound(com.kokuhaku.ModSounds.RUMBLE_SUB, 1f, 0.8f).send();
            // Over you and all round you, not in your eyes.
            Vec3d over = p.getPos().add(outward.multiply(1.5));
            world.spawnParticles(ParticleTypes.SPLASH, over.x, p.getY() + 2.6, over.z, 160, 2.2, 0.8, 2.2, 0.3);
            p.setAir(p.getMaxAir());
        });
        // Black by now: off the boat, onto the sand, and come round.
        RunManager.later(WAVE_TICKS - 6, () -> {
            if (p.isRemoved()) {
                underTheWave.remove(id);
                return;
            }
            Vec3d sea = ashore(p, world);
            RunManager.sendSceneAt(p, ASHORE_SCENE, p.getPos(), sea, ASHORE_TICKS);
            RunManager.later(ASHORE_TICKS + 10, () -> {
                underTheWave.remove(id);
                if (p.isRemoved()) return;
                Zones.murmur(p, "Sand in your mouth. You keep coughing up the sea. Everything you're wearing is soaked through.");
            });
        });
    }

    /** Off the boat (the sea keeps it), and onto the nearest beach, facing up it. Returns a point out to sea. */
    private static Vec3d ashore(ServerPlayerEntity p, ServerWorld world) {
        Entity riding = p.getRootVehicle();
        p.stopRiding();
        if (riding instanceof BoatEntity) riding.discard();
        p.setAir(p.getMaxAir());
        p.extinguish();
        p.fallDistance = 0;
        Vec3d to = beach(world, p.getBlockX(), p.getBlockZ());
        if (to == null) {
            Kokuhaku.LOG.warn("World's edge: no beach found near {} {}; leaving {} where they are", p.getBlockX(), p.getBlockZ(), p.getGameProfile().getName());
            to = p.getPos();
        }
        // Which way's the sea from here: away from the map.
        TownMask mask = TownMask.current();
        int x = (int) to.x, z = (int) to.z;
        double gx = mask.distance(x + 8, z) - mask.distance(x - 8, z), gz = mask.distance(x, z + 8) - mask.distance(x, z - 8);
        double len = Math.sqrt(gx * gx + gz * gz);
        Vec3d out = len < 1e-3 ? new Vec3d(0, 0, 1) : new Vec3d(gx / len, 0, gz / len);
        float inland = (float) (MathHelper.atan2(-out.z, -out.x) * 180 / Math.PI) - 90f;
        p.teleport(world, to.x, to.y, to.z, inland, 12f);
        p.setVelocity(Vec3d.ZERO);
        Kokuhaku.LOG.info("World's edge: washed up at {} {} {}", (int) to.x, (int) to.y, (int) to.z);
        return to.add(out.multiply(12));
    }

    /**
     * The nearest land on the way back: straight back towards the map, down the slope of the distance to it, checking
     * the real ground every few blocks, till there's somewhere dry to lie. Then a little search round there for sand,
     * so it's a beach when there's one.
     */
    private static Vec3d beach(ServerWorld world, int x0, int z0) {
        TownMask mask = TownMask.current();
        double cx = x0, cz = z0;
        Vec3d dry = null;
        for (int i = 0; i < 300 && dry == null; i++) {
            int x = (int) Math.floor(cx), z = (int) Math.floor(cz);
            if (mask.distance(x, z) <= Horizon.SEA_TURN_BACK - 30) dry = dry(world, x, z);
            if (dry != null) break;
            double gx = mask.distance(x + 8, z) - mask.distance(x - 8, z), gz = mask.distance(x, z + 8) - mask.distance(x, z - 8);
            double len = Math.sqrt(gx * gx + gz * gz);
            if (len < 1e-3) {
                // Inside the map, where the sea can still be: straight for the middle of town.
                gx = cx - TOWN_X;
                gz = cz - TOWN_Z;
                len = Math.sqrt(gx * gx + gz * gz);
                if (len < 4) break;
            }
            cx -= gx / len * 3;
            cz -= gz / len * 3;
        }
        if (dry == null) return null;
        // Sand close by, the nearer the better: where the sea would have left you.
        int bx = (int) Math.floor(dry.x), bz = (int) Math.floor(dry.z);
        for (int r = 0; r <= 24; r += 2) {
            for (int dx = -r; dx <= r; dx += 2) {
                for (int dz = -r; dz <= r; dz += 2) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                    Vec3d at = dry(world, bx + dx, bz + dz);
                    if (at == null) continue;
                    BlockState ground = world.getBlockState(BlockPos.ofFloored(at).down());
                    if (ground.isOf(Blocks.SAND) || ground.isOf(Blocks.GRAVEL)) return at;
                }
            }
        }
        return dry;
    }

    /** Somewhere dry to lie at this column, with room to stand up, or null. */
    private static Vec3d dry(ServerWorld world, int x, int z) {
        BlockPos top = world.getTopPosition(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, new BlockPos(x, 0, z));
        BlockState ground = world.getBlockState(top.down());
        if (!ground.getFluidState().isEmpty() || top.getY() <= ChinetsuTerrain.SEA || ground.isAir()) return null;
        if (world.getBlockState(top).isSolid() || world.getBlockState(top.up()).isSolid()) return null;
        if (!world.getBlockState(top).getFluidState().isEmpty()) return null;
        return Vec3d.ofBottomCenter(top);
    }

    /**
     * Developer testing only. KOKUHAKU_STAGE=wave: out in a boat, south past the islands, just too far out. With
     * KOKUHAKU_WAVE_NEAR set, just off the beach instead, to row out yourself.
     */
    static void dev(ServerPlayerEntity p, RunState s) {
        ServerWorld world = p.getServerWorld();
        LandShape land = Zones.land(world);
        TownMask mask = TownMask.current();
        int x = -712, z = -120;
        if (System.getenv("KOKUHAKU_WAVE_NEAR") != null) {
            // South to the first open water, then a few strokes out.
            while (z < 3000 && (land.seaward(x, z) <= 0.1 || !world.getBlockState(new BlockPos(x, ChinetsuTerrain.SEA, z)).isOf(Blocks.WATER))) z++;
            z += 6;
        } else {
            while (z < 3000 && (mask.distance(x, z) < Horizon.SEA_PUSH_BACK + 3 || land.seaward(x, z) <= 0.1)) z += 2;
        }
        BoatEntity boat = new BoatEntity(world, x + 0.5, ChinetsuTerrain.SEA + 0.1, z + 0.5);
        boat.setYaw(0f);
        world.spawnEntity(boat);
        p.teleport(world, x + 0.5, ChinetsuTerrain.SEA + 0.5, z + 0.5, 0f, 0f);
        p.startRiding(boat, true);
        Kokuhaku.LOG.info("World's edge (dev): in a boat at {} {}, {} from the map", x, z, (int) mask.distance(x, z));
    }

    static void clear() {
        said.clear();
        underTheWave.clear();
    }
}
