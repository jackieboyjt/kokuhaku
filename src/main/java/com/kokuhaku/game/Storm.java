package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.ModSounds;
import com.kokuhaku.entity.StudentEntity;
import com.kokuhaku.world.town.Town;
import net.minecraft.block.BlockState;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LightningEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Heightmap;
import net.minecraft.world.RaycastContext;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * Thunder, in the middle of some rainy days (Rain.storm says when). Lightning
 * comes down on the trees and up on the mountain, never on anyone, and only
 * looks like lightning: nothing burns. The wind gets up, branches crack, the
 * front door rattles in its frame. At home the power goes for a second or two.
 * And once in a while the flash shows you someone standing out in it, looking
 * your way, who isn't there when it's dark again.
 *
 * Whether there's a storm is worked out from the seed, so it's the same storm
 * on a Continue and for everyone in a party. What happens in it is just the
 * weather, and each of you gets your own.
 */
final class Storm {
    /** Seconds between strikes near you, and between gusts. */
    private static final int STRIKE_EVERY = 14, STRIKE_MORE = 26, GUST_EVERY = 18, GUST_MORE = 30;
    /**
     * Where a strike can land: far enough off to be safe, and near enough to see the bolt
     * itself (it's only drawn within 64). Failing that, further out, where it's just the
     * flash across the sky and the thunder.
     */
    private static final double NEAREST = 22, FURTHEST = 58, OUT_OVER_THE_HILLS = 160, NOBODY_WITHIN = 14;
    /** Ground this far above you is the mountain, not a roof. */
    private static final int MOUNTAIN_ABOVE = 18, TRIES = 24;
    /** The lights going: one in this many seconds at home, twice a day at most, and how long it's dark. */
    private static final int FLICKER_ONE_IN = 150, FLICKERS_A_DAY = 2, DARK_TICKS = 28;
    /** Someone in the flash: from this day, one in this many seconds, once a day each, and only for a moment. */
    private static final int FIGURE_FROM_DAY = 3, FIGURE_ONE_IN = 360, FIGURE_TICKS = 7;
    private static final double FIGURE_NEAR = 12, FIGURE_FAR = 22;
    private static final Random RANDOM = new Random();
    private static int lasts = FIGURE_TICKS;

    /** What the storm's done to each of you today. */
    private static final class Weathered {
        int day, flickers, nextStrike, nextGust;
        boolean sawHer, toldFlicker;
    }

    private static final Map<UUID, Weathered> weathered = new HashMap<>();

    private Storm() {
    }

    static void clear() {
        weathered.clear();
    }

    /** Once a second, while it's thundering. */
    static void tick(RunState s, List<ServerPlayerEntity> living, boolean playing, int ticks) {
        if (ticks % 20 != 0 || !playing || !s.started || s.status != RunState.Status.PLAYING || !Rain.storm(s)) return;
        int second = ticks / 20;
        for (ServerPlayerEntity p : living) {
            Weathered w = weathered.computeIfAbsent(p.getUuid(), k -> new Weathered());
            if (w.day != s.day) {
                w.day = s.day;
                w.flickers = 0;
                w.sawHer = false;
                w.nextStrike = second + 3 + RANDOM.nextInt(6);
                w.nextGust = second + GUST_EVERY / 2 + RANDOM.nextInt(GUST_MORE);
            }
            if (RunManager.inScene(p) || Ward.isAdmitted(p)) continue;
            boolean home = RunManager.isHomeNow(p, s);
            if (second >= w.nextStrike) {
                w.nextStrike = second + STRIKE_EVERY + RANDOM.nextInt(STRIKE_MORE);
                strikeNear(p);
            }
            if (second >= w.nextGust) {
                w.nextGust = second + GUST_EVERY + RANDOM.nextInt(GUST_MORE);
                gust(p, s, home);
            }
            if (home && w.flickers < FLICKERS_A_DAY && !RunManager.hushed(p) && RANDOM.nextInt(FLICKER_ONE_IN) == 0) {
                w.flickers++;
                flicker(p, w);
            } else if (!w.sawHer && s.day >= FIGURE_FROM_DAY && !s.devoted && !Living.active(s) && !Kept.on(s) && !RunManager.hushed(p)
                    && Stalker.closeness(p) == 0 && !Chase.active(p) && RANDOM.nextInt(FIGURE_ONE_IN) == 0 && inTheFlash(p, s)) {
                w.sawHer = true;
            }
        }
    }

    /** Developer testing only: a strike, the lights going, or someone in the flash, right now. */
    static void dev(ServerPlayerEntity p, RunState s, String what) {
        switch (what) {
            case "strike" -> {
                BlockPos at = spotNear(p);
                Kokuhaku.LOG.info("Storm test: lightning at {}", at == null ? "nowhere safe" : at.toShortString() + " on " + p.getServerWorld().getBlockState(at.down()).getBlock());
                if (at != null) strike(p.getServerWorld(), at);
            }
            case "gust" -> gust(p, s, RunManager.isHomeNow(p, s));
            case "flicker" -> flicker(p, weathered.computeIfAbsent(p.getUuid(), k -> new Weathered()));
            default -> {
                // Long enough to get a picture of her.
                lasts = 40;
                Kokuhaku.LOG.info("Storm test: someone in the flash {}", inTheFlash(p, s));
                lasts = FIGURE_TICKS;
            }
        }
    }

    /** Somewhere a bolt can come down: the top of a tree, or high ground, with nobody anywhere near it. */
    private static BlockPos strikeSpot(ServerWorld world, Vec3d around, double near, double far) {
        for (int i = 0; i < TRIES; i++) {
            double angle = RANDOM.nextDouble() * Math.PI * 2, distance = near + RANDOM.nextDouble() * (far - near);
            BlockPos column = BlockPos.ofFloored(around.x + Math.cos(angle) * distance, 0, around.z + Math.sin(angle) * distance);
            if (!world.isChunkLoaded(column)) continue;
            BlockPos top = world.getTopPosition(Heightmap.Type.MOTION_BLOCKING, column);
            BlockState under = world.getBlockState(top.down());
            boolean tree = under.isIn(BlockTags.LEAVES) || under.isIn(BlockTags.LOGS);
            boolean mountain = top.getY() >= around.y + MOUNTAIN_ABOVE
                    && (under.isIn(BlockTags.BASE_STONE_OVERWORLD) || under.isIn(BlockTags.DIRT) || under.isIn(BlockTags.SNOW));
            if (!tree && !mountain) continue;
            if (!world.getEntitiesByClass(LivingEntity.class, new Box(top).expand(NOBODY_WITHIN), e -> true).isEmpty()) continue;
            return top;
        }
        return null;
    }

    /** A bolt you can see and hear, that touches nothing. */
    private static boolean strike(ServerWorld world, BlockPos at) {
        LightningEntity bolt = EntityType.LIGHTNING_BOLT.create(world);
        if (bolt == null) return false;
        bolt.setCosmetic(true);
        bolt.refreshPositionAfterTeleport(Vec3d.ofBottomCenter(at));
        world.spawnEntity(bolt);
        return true;
    }

    /** Close enough to see if there's a tree or a hill for it, or out over the hills if not. */
    private static BlockPos spotNear(ServerPlayerEntity p) {
        BlockPos at = strikeSpot(p.getServerWorld(), p.getPos(), NEAREST, FURTHEST);
        return at != null ? at : strikeSpot(p.getServerWorld(), p.getPos(), FURTHEST, OUT_OVER_THE_HILLS);
    }

    private static void strikeNear(ServerPlayerEntity p) {
        ServerWorld world = p.getServerWorld();
        BlockPos at = spotNear(p);
        // Nowhere safe to put it: just the thunder, from somewhere over the hills.
        if (at == null) RunManager.soundFor(p, SoundEvents.ENTITY_LIGHTNING_BOLT_THUNDER, p.getPos().add(Vec3d.fromPolar(0f, RANDOM.nextFloat() * 360f).multiply(80)), 0.8f, 0.7f + RANDOM.nextFloat() * 0.2f);
        else strike(world, at);
    }

    /** The wind: a gust, a branch going somewhere, or your front door shaking in its frame. */
    private static void gust(ServerPlayerEntity p, RunState s, boolean home) {
        ServerWorld world = p.getServerWorld();
        Vec3d upwind = p.getPos().add(Vec3d.fromPolar(0f, RANDOM.nextFloat() * 360f).multiply(6)).add(0, 3, 0);
        if (home) {
            Town.Home room = Radio.homeOf(p);
            BlockPos door = room == null ? null : RunManager.frontDoor(world, room);
            if (door != null && RANDOM.nextBoolean()) {
                Vec3d at = Vec3d.ofCenter(door);
                // Two knocks of the latch against the frame. Not a knock. You check anyway.
                RunManager.soundFor(p, SoundEvents.BLOCK_WOODEN_DOOR_CLOSE, at, 0.35f, 0.55f);
                RunManager.later(5, () -> RunManager.soundFor(p, SoundEvents.BLOCK_WOODEN_TRAPDOOR_CLOSE, at, 0.3f, 0.6f));
                return;
            }
            RunManager.soundFor(p, SoundEvents.ITEM_ELYTRA_FLYING, upwind, 0.12f, 0.5f);
            return;
        }
        if (RANDOM.nextBoolean()) {
            RunManager.soundFor(p, SoundEvents.ITEM_ELYTRA_FLYING, upwind, 0.25f, 0.55f + RANDOM.nextFloat() * 0.15f);
        } else {
            // A branch, somewhere close, cracking and coming down through the leaves.
            Vec3d tree = p.getPos().add(Vec3d.fromPolar(0f, RANDOM.nextFloat() * 360f).multiply(10)).add(0, 4, 0);
            RunManager.soundFor(p, SoundEvents.BLOCK_WOOD_BREAK, tree, 0.7f, 0.6f);
            RunManager.later(6, () -> RunManager.soundFor(p, SoundEvents.BLOCK_AZALEA_LEAVES_BREAK, tree.add(0, -2, 0), 0.8f, 0.7f));
        }
    }

    /** The lights go, and come back. The first time, you're told; the second time you know. */
    private static void flicker(ServerPlayerEntity p, Weathered w) {
        Kokuhaku.LOG.info("The lights flicker for {}", p.getGameProfile().getName());
        p.addStatusEffect(new StatusEffectInstance(StatusEffects.BLINDNESS, DARK_TICKS, 0, false, false));
        RunManager.soundFor(p, SoundEvents.BLOCK_BEACON_DEACTIVATE, p.getEyePos(), 0.5f, 1.4f);
        // The dark comes down in a stutter, and in it, your own heart. Then the lights, not all at once.
        Fx.to(p).fadeTo(2, 0x90000000, Fx.Ease.LINEAR).hold(3).fadeIn(3).fadeTo(2, 0xD0000000, Fx.Ease.LINEAR).hold(DARK_TICKS)
                .fadeTo(4, 0x60000000, Fx.Ease.LINEAR).hold(3).fadeIn(12)
                .at(8).sound(ModSounds.HEARTBEAT_SLOW, 0.5f, 1f).send();
        Radio.silence(p);
        if (!w.toldFlicker) {
            w.toldFlicker = true;
            RunManager.tell(p, "", "The lights go out. The whole street with them.");
            RunManager.later(DARK_TICKS + 10, () -> RunManager.tell(p, "", "And come back on. Everything's where it was. You think."));
        }
        RunManager.later(DARK_TICKS, () -> RunManager.soundFor(p, SoundEvents.BLOCK_BEACON_ACTIVATE, p.getEyePos(), 0.3f, 1.6f));
    }

    /** Whether p can see that spot, glass and all. */
    private static boolean sees(ServerPlayerEntity p, Vec3d at) {
        var ray = new RaycastContext(p.getEyePos(), at, RaycastContext.ShapeType.VISUAL, RaycastContext.FluidHandling.NONE, p);
        return p.getWorld().raycast(ray).getType() == HitResult.Type.MISS;
    }

    /**
     * The flash, and in it, standing out in the open in front of you, someone
     * looking your way. Gone the moment it's dark. True if she was there.
     */
    static boolean inTheFlash(ServerPlayerEntity p, RunState s) {
        ServerWorld world = p.getServerWorld();
        for (int i = 0; i < TRIES; i++) {
            double angle = Math.toRadians(p.getYaw() + 90 + (RANDOM.nextDouble() - 0.5) * 60);
            double distance = FIGURE_NEAR + RANDOM.nextDouble() * (FIGURE_FAR - FIGURE_NEAR);
            double x = p.getX() + Math.cos(angle) * distance, z = p.getZ() + Math.sin(angle) * distance;
            BlockPos column = BlockPos.ofFloored(x, 0, z);
            if (!world.isChunkLoaded(column)) continue;
            int y = world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, column.getX(), column.getZ());
            BlockPos feet = new BlockPos(column.getX(), y, column.getZ());
            if (Math.abs(y - p.getY()) > 10 || !world.isSkyVisible(feet) || !world.isAir(feet.up())) continue;
            Vec3d at = Vec3d.ofBottomCenter(feet);
            if (!sees(p, at.add(0, 1.5, 0)) || !sees(p, at.add(0, 0.3, 0))) continue;
            StudentEntity her = Kokuhaku.STUDENT.create(world);
            if (her == null) return false;
            float facing = (float) (Math.toDegrees(Math.atan2(p.getZ() - at.z, p.getX() - at.x)) - 90);
            her.refreshPositionAndAngles(at.x, at.y, at.z, facing, 0f);
            her.setBodyYaw(facing);
            her.setHeadYaw(facing);
            her.setSkin(s.freeYandere());
            her.setPeek(StudentEntity.SILHOUETTE);
            her.setAiDisabled(true);
            world.spawnEntity(her);
            // The bolt that lit her up, somewhere behind her.
            BlockPos bolt = strikeSpot(world, at, 10, 30);
            if (bolt != null) strike(world, bolt);
            else RunManager.soundFor(p, SoundEvents.ENTITY_LIGHTNING_BOLT_THUNDER, at.add(0, 10, 0), 0.9f, 0.8f);
            RunManager.later(lasts, her::discard);
            RunManager.hush(p, lasts);
            // A jolt and a sting. In the last week, when the dark comes back, the shape of her comes at you out of it.
            Fx f = Fx.to(p).sound(ModSounds.STING_SHORT, 0.7f, 0.9f).shake(0.4f, 8).vignette(0.6f, lasts + 60);
            if (Dread.week(s) >= 4) f.hold(lasts).face(s.freeYandere(), 16, Fx.Face.SILHOUETTE);
            f.send();
            Shadow.saw(s, "In the storm she stood out in the rain, where the lightning would show you her. She wanted you to know she was there.");
            Kokuhaku.LOG.info("Someone in the lightning, {} blocks from {}", (int) distance, p.getGameProfile().getName());
            return true;
        }
        return false;
    }
}
