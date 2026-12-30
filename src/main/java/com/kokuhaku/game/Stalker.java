package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.ModSounds;
import com.kokuhaku.entity.StudentEntity;
import com.kokuhaku.world.town.Town;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

import java.util.List;
import java.util.Random;

/**
 * The figure. A black shape that stands a long way behind you after school.
 * Stare at it and it isn't there any more. Look away and it's closer. From the
 * third week, if you're out late, it stops standing and starts walking; it's a
 * little slower than you, so you can always get home, unless you're limping or
 * you've left it too late.
 *
 * Near enough and you can hear her breathing; the street lights dip as she
 * goes by. From the third week, turning round to look at her can be the last
 * thing you want to do.
 */
final class Stalker {
    private static final int FIRST_DAY = 2, HUNT_BEFORE_CURFEW = 75;
    /** The first Monday of the third week. */
    static final int HUNT_DAY = 15;
    private static final int LOOK_TICKS = 25, CREEP_TICKS = 90, CHECK_EVERY = 20;
    private static final double FAR = 34, NEAR = 15, CAUGHT = 1.7, HUNT_PACE = 1.08, CREEP_FRACTION = 0.6, GONE_WITHIN = 6, HEARD_FROM = 40;
    /** Each second after school, the chance she's out there: small, and bigger by the day, till the last. */
    private static final float CHANCE_A_DAY = 0.017f / Schedule.DAYS, EVENING_FACTOR = 2.5f;
    private static final Random RANDOM = new Random();
    /** Developer testing only: she's out whatever the odds, and turning round always shows you her face. */
    static boolean devForce;

    private static StudentEntity figure;
    private static ServerPlayerEntity watched;
    private static boolean hunting;
    private static int lookedAt, unseen;
    /** Whether she's already come at you with her face this time out, and when you last heard her or the lights went. */
    private static boolean snapped;
    private static int breathIn, heartIn, flickerIn;
    /** Close enough to hear her breathe, and to feel your heart going. */
    private static final double BREATH_FROM = 9, HEART_FROM = 16, FLICKER_FROM = 18, SNAP_WITHIN = 30;

    private Stalker() {
    }

    static void clear() {
        vanish();
        // Her other nights go with her: whatever's in the house, the spacing between scares.
        InTheHouse.clear();
        UnderCovers.clear();
        Dread.clear();
    }

    static void vanish() {
        if (figure != null) {
            // Everyone near enough to have seen it go gets the quiet after (Unease does the same on their side).
            if (figure.getWorld() instanceof ServerWorld world) {
                for (ServerPlayerEntity p : world.getPlayers()) if (p.distanceTo(figure) <= HEARD_FROM) RunManager.hush(p, 0);
            }
            figure.discard();
        }
        figure = null;
        watched = null;
        hunting = false;
    }

    /** Gone, but only if she's this player's: the one watching them, or near enough for them to hear. Anyone else keeps theirs. */
    static void vanishFor(ServerPlayerEntity p) {
        if (figure != null && (watched == p || heardBy(p))) vanish();
    }

    /** Developer testing only: where she is. */
    static Vec3d devWhere() {
        return figure == null ? null : figure.getPos();
    }

    /** How close she is, 0..1, for the dread on screen. */
    static float closeness(ServerPlayerEntity p) {
        if (figure == null || watched != p) return 0f;
        return (float) Math.max(0, Math.min(1, 1 - figure.distanceTo(p) / FAR));
    }

    /** Whether she's near enough for you to hear her steps (Unease.HEARD_FROM), whoever she's watching. */
    static boolean heardBy(ServerPlayerEntity p) {
        return figure != null && !figure.isRemoved() && figure.getWorld() == p.getWorld() && figure.distanceTo(p) <= HEARD_FROM;
    }

    private static boolean sees(ServerPlayerEntity p, Vec3d spot) {
        ServerWorld world = p.getServerWorld();
        Vec3d eye = p.getEyePos();
        var ray = new RaycastContext(eye, spot.add(0, 1.5, 0), RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, p);
        return world.raycast(ray).getType() == HitResult.Type.MISS;
    }

    private static boolean lookingAt(ServerPlayerEntity p, Vec3d spot) {
        Vec3d to = spot.add(0, 1.2, 0).subtract(p.getEyePos()).normalize();
        return p.getRotationVec(1f).dotProduct(to) > 0.93 && sees(p, spot);
    }

    /** Somewhere on the street behind you, in the open, a set distance away. */
    private static Vec3d spotBehind(ServerPlayerEntity p, Town town, double distance, boolean mustBeBehind) {
        Vec3d facing = Vec3d.fromPolar(0f, p.getYaw());
        Vec3d best = null;
        double bestGap = 12;
        int start = RANDOM.nextInt(town.graph.size());
        for (int i = 0; i < town.graph.size(); i++) {
            BlockPos at = town.graph.pos((start + i) % town.graph.size());
            Vec3d v = new Vec3d(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
            if (Math.abs(v.y - p.getY()) > 4) continue;
            double gap = Math.abs(v.distanceTo(p.getPos()) - distance);
            if (gap >= bestGap) continue;
            Vec3d to = v.subtract(p.getPos()).normalize();
            if (mustBeBehind && to.dotProduct(facing) > -0.2) continue;
            if (!sees(p, v)) continue;
            best = v;
            bestGap = gap;
            if (gap < 2) break;
        }
        return best;
    }

    private static void appear(ServerPlayerEntity p, RunState s, Vec3d at, boolean hunt) {
        ServerWorld world = p.getServerWorld();
        StudentEntity e = Kokuhaku.STUDENT.create(world);
        if (e == null) return;
        float yaw = (float) (Math.toDegrees(Math.atan2(p.getZ() - at.z, p.getX() - at.x)) - 90);
        e.refreshPositionAndAngles(at.x, at.y, at.z, yaw, 0f);
        e.setBodyYaw(yaw);
        e.setHeadYaw(yaw);
        e.setSkin(s.freeYandere());
        e.setPeek(StudentEntity.SILHOUETTE);
        e.setKeptClose(true);
        e.setAiDisabled(!hunt);
        world.spawnEntity(e);
        figure = e;
        Shadow.saw(s, hunt ? "She came after you down the street, and she wasn't hiding." : "The shape standing a long way behind you was her.");
        watched = p;
        hunting = hunt;
        lookedAt = 0;
        unseen = 0;
        snapped = false;
        breathIn = 40;
        heartIn = 20;
        flickerIn = 60;
        Kokuhaku.LOG.info("The figure is {} blocks from {} ({})", (int) e.distanceTo(p), p.getGameProfile().getName(), hunt ? "hunting" : "watching");
    }

    /** No more standing a long way off. True if she found a place to come from. */
    static boolean comeFor(ServerPlayerEntity p, RunState s, Town town) {
        vanish();
        Vec3d at = spotBehind(p, town, NEAR, false);
        if (at != null) appear(p, s, at, true);
        return figure != null;
    }

    private static float dayChance(RunState s, List<ServerPlayerEntity> players) {
        return s.day * CHANCE_A_DAY * (s.minute >= Schedule.EVENING ? EVENING_FACTOR * Clothes.darkFactor(s, players) : 1f) * Habits.stalking(s);
    }

    static void tick(RunState s, List<ServerPlayerEntity> players, Town town, boolean playing, int ticks) {
        boolean forced = devForce || System.getenv("KOKUHAKU_STALK") != null;
        if (!playing || Living.active(s) || players.isEmpty()) {
            vanish();
            return;
        }
        if (figure != null) {
            follow(s, town);
            return;
        }
        if (ticks % CHECK_EVERY != 0 || s.day < FIRST_DAY) return;
        if (!forced && s.minute < Schedule.AFTER_SCHOOL && Schedule.isSchoolDay(s.day)) return;
        ServerPlayerEntity p = players.get(RANDOM.nextInt(players.size()));
        // Never while something else of hers already has you: the run home, the trail, the substation.
        if (Accomplice.is(p) || RunManager.isHomeNow(p, s) || RunManager.inScene(p) || busyElsewhere(p)) return;
        int curfew = RunManager.curfewOf(s);
        boolean hunt = s.day >= HUNT_DAY && s.minute >= curfew - HUNT_BEFORE_CURFEW;
        if (!hunt && !forced && RANDOM.nextFloat() > dayChance(s, players)) return;
        // She starts far off in the first week and a good deal nearer in the last.
        double distance = FAR - (FAR - NEAR) * Math.min(1f, s.day / (float) Schedule.DAYS);
        Vec3d at = spotBehind(p, town, distance, true);
        if (at != null) appear(p, s, at, hunt);
    }

    /** Something else of hers has this one already, and nothing comes for you twice. */
    private static boolean busyElsewhere(ServerPlayerEntity p) {
        return Chase.active(p) || NightTrail.active(p) || Outage.hunting(p);
    }

    private static void follow(RunState s, Town town) {
        ServerPlayerEntity p = watched;
        if (p == null || p.isRemoved() || figure == null || figure.isRemoved() || RunManager.isHomeNow(p, s) || RunManager.inScene(p) || busyElsewhere(p)) {
            vanish();
            return;
        }
        ServerWorld world = p.getServerWorld();
        double distance = figure.distanceTo(p);
        float yaw = (float) (Math.toDegrees(Math.atan2(p.getZ() - figure.getZ(), p.getX() - figure.getX())) - 90);
        figure.setHeadYaw(yaw);
        if (hunting) {
            if (figure.age % 10 == 0) figure.getNavigation().startMovingTo(p, HUNT_PACE * Habits.pace(s));
            if (figure.age % 18 == 0) world.playSound(null, figure.getX(), figure.getY(), figure.getZ(), SoundEvents.BLOCK_STONE_STEP, SoundCategory.HOSTILE, 0.6f, 0.7f);
            presence(p, s, distance);
            if (lookingAt(p, figure.getPos())) {
                // Turned round to see how close she is: from the third week, she's closer than you'd think.
                if (lookedAt++ == 0 && distance < SNAP_WITHIN / 2 && maybeSnap(p, s)) {
                    // Her face, the black, and then she is gone.
                    vanish();
                    return;
                }
            } else lookedAt = 0;
            if (distance < CAUGHT) {
                Kokuhaku.LOG.info("The figure caught {}", p.getGameProfile().getName());
                vanish();
                RunManager.caughtOutside(p, s);
            }
            return;
        }
        figure.setBodyYaw(yaw);
        // Late enough and she stops standing about: gone, so she can come walking instead.
        if (s.day >= HUNT_DAY && s.minute >= RunManager.curfewOf(s) - HUNT_BEFORE_CURFEW) {
            vanish();
            return;
        }
        presence(p, s, distance);
        if (lookingAt(p, figure.getPos())) {
            unseen = 0;
            // The moment you look back. Week three and four: sometimes it's her face, right up against yours.
            if (lookedAt == 0 && distance < SNAP_WITHIN && maybeSnap(p, s)) {
                vanish();
                return;
            }
            if (++lookedAt >= LOOK_TICKS) {
                world.playSound(null, figure.getX(), figure.getY(), figure.getZ(), SoundEvents.ENTITY_WARDEN_NEARBY_CLOSE, SoundCategory.HOSTILE, 0.5f, 0.6f);
                vanish();
            }
            return;
        }
        // Look away and she's closer. She never moves while you can see her.
        if (++unseen >= CREEP_TICKS) {
            unseen = 0;
            if (distance < GONE_WITHIN) {
                RunManager.tell(p, "", "Something touches the back of your neck. There's nobody there.");
                // Her breath on your neck, and your whole body going cold.
                Sfx.behind(p, ModSounds.BREATH_CLOSE, 0.6, 1f);
                Fx.to(p).shake(0.35f, 8).vignette(0.7f, 50).desaturate(0.6f, 60, 15).send();
                vanish();
                return;
            }
            Vec3d closer = spotBehind(p, town, distance * CREEP_FRACTION, true);
            if (closer == null) {
                // Nowhere nearer to stand, and you've left her well behind.
                if (distance > FAR * 1.5) vanish();
                return;
            }
            figure.refreshPositionAndAngles(closer.x, closer.y, closer.z, yaw, 0f);
            world.playSound(null, closer.x, closer.y, closer.z, SoundEvents.BLOCK_STONE_STEP, SoundCategory.HOSTILE, 0.5f, 0.6f);
            // The lights dip as she goes by.
            if (closer.distanceTo(p.getPos()) < FLICKER_FROM) flicker(p);
        }
    }

    /** Close enough to hear: her breathing, your heart, and the lights not liking her. */
    private static void presence(ServerPlayerEntity p, RunState s, double distance) {
        if (distance < BREATH_FROM && --breathIn <= 0) {
            // A breath from where she is, but loud, as if she were right behind you.
            Vec3d toHer = figure.getEyePos().subtract(p.getEyePos()).normalize();
            Sfx.at(p, ModSounds.BREATH_CLOSE, p.getEyePos().add(toHer.multiply(Math.min(distance, 2.5))), 0.35f + (float) (1 - distance / BREATH_FROM) * 0.5f, 0.9f);
            breathIn = 150 + RANDOM.nextInt(60);
        }
        if (distance < HEART_FROM && --heartIn <= 0) {
            Sfx.heartbeat(p, distance < BREATH_FROM);
            heartIn = 110 + RANDOM.nextInt(40);
        }
        if (hunting && distance < FLICKER_FROM && --flickerIn <= 0) {
            flicker(p);
            flickerIn = 120 + RANDOM.nextInt(100);
        }
    }

    /** The light round you dips, twice, with a buzz, as if something had leaned on the wires. Never a strobe. */
    private static void flicker(ServerPlayerEntity p) {
        Sfx.near(p, SoundEvents.BLOCK_BEACON_DEACTIVATE, 0.25f, 1.7f);
        Fx.to(p).fadeTo(2, 0x99000000, Fx.Ease.LINEAR).hold(2).fadeIn(4).hold(5).fadeTo(2, 0xB0000000, Fx.Ease.LINEAR).hold(4).fadeIn(10).send();
    }

    /**
     * Her face, the instant you turn: third week now and then, the fourth more often, harder on the harder
     * difficulties. Once each time she's out. True if it happened.
     */
    private static boolean maybeSnap(ServerPlayerEntity p, RunState s) {
        boolean forced = devForce || "lookback".equals(System.getenv("KOKUHAKU_STALK"));
        if (snapped || !forced && (s.day < HUNT_DAY || RANDOM.nextFloat() > Dread.chance(s, 0f, 0f, 0.22f, 0.4f))) return false;
        snapped = true;
        Kokuhaku.LOG.info("The figure's face, as {} turned round", p.getGameProfile().getName());
        Fx.to(p).sound(ModSounds.STING_SLAM, 1f, 1.05f).sound(ModSounds.STATIC_BURST, 0.8f, 1f)
                .face(s.freeYandere(), 14, RANDOM.nextBoolean() ? Fx.Face.MOUTH : Fx.Face.PLAIN)
                .shake(1.1f, 14).glitch(0.8f, 8).flash(0xFFB00010, 4).pulse(0.7f, 50)
                .hold(13).fadeOut(1).hold(5).fadeIn(16)
                .send();
        RunManager.hush(p, 40);
        return true;
    }
}
