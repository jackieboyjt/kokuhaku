package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.ModSounds;
import com.kokuhaku.entity.StudentEntity;
import com.kokuhaku.world.town.Town;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.LightBlock;
import net.minecraft.registry.Registries;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkSectionPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * At home, at night: a window you aren't looking at, and she's outside it, close to the glass. Only a shape. She's
 * there for as long as it takes you to turn your head to it, the moment your eyes land on her there's the sting, and a
 * few ticks later the glass is empty. If you never look, she's gone anyway, and you never knew.
 *
 * Not in the first week (but from day four on Insane), never more than once a night, a few times a month at most.
 *
 * She's a real figure in the shared world, so she's only for you: never while anyone else is near enough or can see
 * that window, and she's gone the moment someone else comes close or looks her way.
 */
final class WindowFace {
    /** How near and far the window can be, and how far round from where you're looking it has to be to start. */
    private static final double NEAREST = 2.5, FURTHEST = 8, OFF_TO_THE_SIDE = 0.55;
    /** How square on you have to look for it to count as seeing her (about 20 degrees). */
    private static final double SEEN = 0.94;
    /** She stands this far out from the middle of the glass. */
    private static final double BEHIND_GLASS = 1.15;
    /** How long she waits to be seen, and how long she stays once she has been, in ticks, by Scares setting. */
    private static final int WAITS = 600;
    private static final int[] STAYS = {9, 6, 4};
    private static final int FROM_DAY = 8, FROM_DAY_INSANE = 4, MOST_A_RUN = 3;
    /** A second's chance of it, at home at night, before the director's rate. */
    private static final float CHANCE = 1f / 400f;
    private static final int LIGHT = 4;
    /** Anyone else this near the spot, or able to see it from further off, and she isn't there. */
    private static final double OTHERS_NEAR = 16, OTHERS_SEE = 48;

    private static final class Watch {
        final ServerPlayerEntity p;
        final StudentEntity her;
        final BlockPos glass;
        BlockPos light;
        int age = 0, seenAt = -1;

        Watch(ServerPlayerEntity p, StudentEntity her, BlockPos glass) {
            this.p = p;
            this.her = her;
            this.glass = glass;
        }
    }

    private static Watch watch;
    /** Player and day, so it's once a night. */
    private static final Set<String> nights = new HashSet<>();

    private WindowFace() {
    }

    static void clear() {
        vanish();
        nights.clear();
    }

    static boolean owns(StudentEntity e) {
        return watch != null && watch.her == e;
    }

    /** She's at a window for this player, seen or still waiting to be: nothing else of hers should start on them. */
    static boolean watching(ServerPlayerEntity p) {
        return watch != null && watch.p == p;
    }

    static void check(ServerPlayerEntity p, RunState s) {
        if (watch != null || !SetPieces.night(s) || !SetPieces.ordinaryNight(s) || !SetPieces.atOwnHome(p, s)) return;
        boolean insane = ScareDirector.insane(p);
        if (s.day < (insane ? FROM_DAY_INSANE : FROM_DAY) || nights.contains(p.getUuid() + ":" + s.day)) return;
        if (SetPieces.count(p, s, "window") >= MOST_A_RUN) return;
        if (!SetPieces.roll(p, s, CHANCE) || !ScareDirector.mayFire(p, s, ScareDirector.Kind.SET_PIECE)) return;
        start(p, s, false);
    }

    /** Finds a window and puts her behind it. False if there's no window that'll do. */
    static boolean start(ServerPlayerEntity p, RunState s, boolean dev) {
        if (watch != null) vanish();
        ServerWorld world = p.getServerWorld();
        Town.Home home = RunManager.homeFor(s, p);
        StudentEntity her = Kokuhaku.STUDENT.create(world);
        if (her == null) return false;
        double eyeHeight = her.getStandingEyeHeight();
        Spot spot = findSpot(p, home, eyeHeight, dev ? 10 : FURTHEST);
        if (spot == null) {
            her.discard();
            return false;
        }
        Vec3d at = spot.at();
        if (othersAround(p, at.add(0, eyeHeight, 0))) {
            her.discard();
            return false;
        }
        Vec3d to = p.getEyePos().subtract(at.add(0, eyeHeight, 0));
        float yaw = (float) (Math.toDegrees(Math.atan2(to.z, to.x)) - 90);
        float pitch = (float) -Math.toDegrees(Math.atan2(to.y, to.horizontalLength()));
        her.refreshPositionAndAngles(at.x, at.y, at.z, yaw, MathHelper.clamp(pitch, -30f, 30f));
        her.setBodyYaw(yaw);
        her.setHeadYaw(yaw);
        her.setSkin(s.freeYandere());
        her.setPeek(StudentEntity.SILHOUETTE);
        her.setAiDisabled(true);
        her.setNoGravity(true);
        her.setInvulnerable(true);
        her.setSilent(true);
        her.addCommandTag(SetPieces.TAG);
        world.spawnEntity(her);
        watch = new Watch(p, her, spot.glass());
        // A little light where she stands, so the shape shows against something.
        BlockPos light = BlockPos.ofFloored(at.x, at.y + eyeHeight - 0.4, at.z);
        if (world.getBlockState(light).isAir()) {
            world.setBlockState(light, Blocks.LIGHT.getDefaultState().with(LightBlock.LEVEL_15, LIGHT));
            watch.light = light;
            // Written down with the world, so a crash or a stop in the middle can't leave it out there for good.
            SetPieces.Memory m = SetPieces.memory(p.server);
            if (m.lights.add(light.asLong())) m.markDirty();
        }
        nights.add(p.getUuid() + ":" + s.day);
        SetPieces.markCount(p, s, "window");
        Kokuhaku.LOG.info("The face at the window: behind {} for {}", spot.glass().toShortString(), p.getGameProfile().getName());
        // Developer testing only: KOKUHAKU_WINDOWLOOK=1, a while later you turn round to the window, the way a person would.
        if (System.getenv("KOKUHAKU_WINDOWLOOK") != null) {
            Vec3d glassAt = Vec3d.ofCenter(spot.glass());
            RunManager.later(100, () -> {
                Vec3d d = glassAt.subtract(p.getEyePos());
                p.teleport(p.getServerWorld(), p.getX(), p.getY(), p.getZ(), (float) (Math.toDegrees(Math.atan2(d.z, d.x)) - 90), (float) -Math.toDegrees(Math.atan2(d.y, d.horizontalLength())));
            });
        }
        return true;
    }

    private record Spot(BlockPos glass, Vec3d at) {
    }

    /** Anyone but you near enough to the spot to notice her, or with a clear line to her from further off. */
    private static boolean othersAround(ServerPlayerEntity p, Vec3d face) {
        ServerWorld world = p.getServerWorld();
        for (ServerPlayerEntity o : world.getPlayers()) {
            if (o == p || o.isRemoved()) continue;
            double d = o.getEyePos().distanceTo(face);
            if (d < OTHERS_NEAR) return true;
            if (d > OTHERS_SEE) continue;
            // Straight at her, or only the glass (or something right by her) in the way.
            BlockHitResult hit = world.raycast(new RaycastContext(o.getEyePos(), face, RaycastContext.ShapeType.VISUAL, RaycastContext.FluidHandling.NONE, o));
            if (hit.getType() == HitResult.Type.MISS || hit.getPos().squaredDistanceTo(face) < 4.0) return true;
        }
        return false;
    }

    /** This light is the one out now, for the watch that's on. */
    static boolean lit(BlockPos pos) {
        return watch != null && pos.equals(watch.light);
    }

    /** Takes a light left out by a set piece away. False if its chunk isn't loaded, so it's tried again later. */
    static boolean unlight(ServerWorld world, BlockPos pos) {
        if (!world.isChunkLoaded(ChunkSectionPos.getSectionCoord(pos.getX()), ChunkSectionPos.getSectionCoord(pos.getZ()))) return false;
        if (world.getBlockState(pos).isOf(Blocks.LIGHT)) world.setBlockState(pos, Blocks.AIR.getDefaultState());
        return true;
    }

    /** A pane of glass in this house, in sight, off to one side of where you're looking, with room outside it for her. */
    /** Developer testing only: KOKUHAKU_WINDOWDEBUG=1 logs why each pane in reach was or wasn't a place for her. */
    private static final boolean DEBUG = "1".equals(System.getenv("KOKUHAKU_WINDOWDEBUG"));

    private static Spot findSpot(ServerPlayerEntity p, Town.Home home, double eyeHeight, double furthest) {
        ServerWorld world = p.getServerWorld();
        Vec3d eye = p.getEyePos(), look = p.getRotationVec(1f);
        BlockPos feet = p.getBlockPos();
        int r = (int) Math.ceil(furthest);
        List<Spot> good = new ArrayList<>();
        Spot best = null;
        double bestSide = 2;
        java.util.Map<String, Integer> why = DEBUG ? new java.util.TreeMap<>() : null;
        for (BlockPos g : BlockPos.iterate(feet.add(-r, -1, -r), feet.add(r, 3, r))) {
            if (DEBUG) {
                var st = world.getBlockState(g);
                if (!st.isAir() && !st.isOpaqueFullCube(world, g)) why.merge("block " + Registries.BLOCK.getId(st.getBlock()).getPath(), 1, Integer::sum);
            }
            if (!glass(world.getBlockState(g))) continue;
            Vec3d centre = Vec3d.ofCenter(g);
            double d = centre.distanceTo(eye);
            if (d < NEAREST || d > furthest) {
                if (DEBUG) why.merge("glass: too near or far", 1, Integer::sum);
                continue;
            }
            Vec3d toGlass = centre.subtract(eye).normalize();
            double side = toGlass.dotProduct(look);
            if (side > OFF_TO_THE_SIDE) {
                if (DEBUG) why.merge("glass: straight ahead", 1, Integer::sum);
                continue;
            }
            for (Direction out : Direction.Type.HORIZONTAL) {
                BlockPos outside = g.offset(out), inside = g.offset(out.getOpposite());
                if (!open(world, outside) || !open(world, inside)) {
                    if (DEBUG) why.merge("side: not open both sides", 1, Integer::sum);
                    continue;
                }
                if (!outdoors(world, home, outside, out) || world.isSkyVisible(inside)) {
                    if (DEBUG) why.merge(!world.isSkyVisible(outside) ? "side: no sky above outside (" + overhead(world, outside) + ")" : "side: sky above inside", 1, Integer::sum);
                    continue;
                }
                if (!Interior.contains(home, Vec3d.ofCenter(inside))) {
                    if (DEBUG) why.merge("side: inside not in the Interior", 1, Integer::sum);
                    continue;
                }
                Vec3d at = new Vec3d(centre.x + out.getOffsetX() * BEHIND_GLASS, g.getY() + 0.5 - eyeHeight + 0.05, centre.z + out.getOffsetZ() * BEHIND_GLASS);
                BlockPos foot = BlockPos.ofFloored(at.x, at.y + 0.05, at.z);
                if (!open(world, foot) || !open(world, foot.up())) {
                    if (DEBUG) why.merge("side: no room for her outside", 1, Integer::sum);
                    continue;
                }
                if (!sees(p, centre, g)) {
                    if (DEBUG) why.merge("side: can't see the pane", 1, Integer::sum);
                    continue;
                }
                if (DEBUG) why.merge("GOOD", 1, Integer::sum);
                Spot spot = new Spot(g.toImmutable(), at);
                good.add(spot);
                // Best of all a quarter turn away: far enough that you haven't seen her, near enough that you will.
                double fromSquare = Math.abs(side);
                if (fromSquare < bestSide) {
                    bestSide = fromSquare;
                    best = spot;
                }
                break;
            }
        }
        if (DEBUG) com.kokuhaku.Kokuhaku.LOG.info("Window search from {} (look {}, reach {}): {}", feet.toShortString(), String.format("%.2f,%.2f,%.2f", look.x, look.y, look.z), r, why);
        if (good.isEmpty()) return null;
        return SetPieces.RANDOM.nextInt(3) == 0 ? good.get(SetPieces.RANDOM.nextInt(good.size())) : best;
    }

    /**
     * Out in the open, on the far side of a window: not one of the home's own cells, and the sky above it or a step or
     * two further out. The town hangs shutters, awnings and window boxes over its windows, so the sky straight above the
     * glass is usually behind a trapdoor or a flower.
     */
    static boolean outdoors(ServerWorld world, Town.Home home, BlockPos outside, Direction out) {
        if (Interior.cells(home).contains(outside)) return false;
        for (int step = 0; step <= 2; step++) if (world.isSkyVisible(outside.offset(out, step))) return true;
        return false;
    }

    /** Developer testing only (KOKUHAKU_WINDOWDEBUG): of the town's homes, how many have a window she could stand behind, by the old rule and this one. */
    static void survey(ServerWorld world, List<Town.Home> homes) {
        if (!DEBUG) return;
        int none = 0, oldOk = 0, newOk = 0;
        for (Town.Home home : homes) {
            Set<BlockPos> cells = Interior.cells(home);
            if (cells.isEmpty()) {
                none++;
                continue;
            }
            boolean anyOld = false, anyNew = false;
            Set<BlockPos> seen = new java.util.HashSet<>();
            for (BlockPos c : cells) {
                for (Direction d : Direction.Type.HORIZONTAL) {
                    BlockPos g = c.offset(d);
                    if (!seen.add(g) || !glass(world.getBlockState(g))) continue;
                    BlockPos outside = g.offset(d);
                    if (!open(world, outside)) continue;
                    anyOld |= world.isSkyVisible(outside);
                    anyNew |= outdoors(world, home, outside, d);
                }
            }
            if (anyOld) oldOk++;
            if (anyNew) newOk++;
        }
        com.kokuhaku.Kokuhaku.LOG.info("Window survey: {} homes, {} without worked-out rooms; a window with open air outside: {} by the sky-straight-above rule, {} by the new one", homes.size(), none, oldOk, newOk);
    }

    /** Developer testing only: what's over this spot, and how far up. */
    private static String overhead(ServerWorld world, BlockPos from) {
        for (int up = 1; up < 40; up++) {
            BlockState st = world.getBlockState(from.up(up));
            if (!st.isAir()) return Registries.BLOCK.getId(st.getBlock()).getPath() + " +" + up;
        }
        return "nothing in 40";
    }

    private static boolean glass(BlockState state) {
        if (state.isOf(Blocks.IRON_BARS)) return false;
        return Registries.BLOCK.getId(state.getBlock()).getPath().contains("glass");
    }

    private static boolean open(ServerWorld world, BlockPos pos) {
        return world.getBlockState(pos).getCollisionShape(world, pos).isEmpty() && world.getFluidState(pos).isEmpty();
    }

    /** Straight from your eyes to there, with nothing in the way but that window: the pane, or the one beside it. */
    private static boolean sees(ServerPlayerEntity p, Vec3d to, BlockPos glass) {
        ServerWorld world = p.getServerWorld();
        BlockHitResult hit = world.raycast(new RaycastContext(p.getEyePos(), to, RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, p));
        if (hit.getType() == HitResult.Type.MISS) return true;
        BlockPos at = hit.getBlockPos();
        return at.equals(glass) || glass(world.getBlockState(at)) && at.getSquaredDistance(glass) <= 2.1;
    }

    static void tick(RunState s) {
        if (watch == null) return;
        Watch w = watch;
        w.age++;
        ServerPlayerEntity p = w.p;
        if (SetPieces.gone(p) || w.her.isRemoved() || p.getServerWorld() != w.her.getWorld()) {
            vanish();
            return;
        }
        if (w.seenAt >= 0) {
            if (w.age - w.seenAt >= STAYS[ScareDirector.level(p).ordinal()]) vanish();
            return;
        }
        // Left the house, a scene started, someone else came by, or she's waited long enough: gone without ever being seen.
        // Or another scare's started on them since (they all bring a quiet with them): she was never there.
        if (w.age > WAITS || RunManager.inOwnScene(p) || RunManager.hushed(p) || w.age % 10 == 0 && othersAround(p, w.her.getEyePos())
                || w.age % 20 == 0 && !RunManager.isHomeNow(p, s)) {
            vanish();
            return;
        }
        Vec3d eye = p.getEyePos(), face = w.her.getEyePos();
        Vec3d to = face.subtract(eye);
        if (to.lengthSquared() < 1e-4 || to.normalize().dotProduct(p.getRotationVec(1f)) < SEEN) return;
        if (!sees(p, face, w.glass)) return;
        w.seenAt = w.age;
        seen(p, s);
    }

    /** Your eyes have just landed on her. */
    private static void seen(ServerPlayerEntity p, RunState s) {
        Kokuhaku.LOG.info("The face at the window was seen by {}", p.getGameProfile().getName());
        boolean insane = ScareDirector.insane(p);
        Fx fx = Fx.to(p).sound(ModSounds.STING_SHORT, 1f, insane ? 0.9f : 1f).vignette(0.6f, 80).pulse(0.3f, 30).shake(insane ? 0.45f : 0.25f, 6);
        if (insane) fx.glitch(0.35f, 5);
        fx.send();
        RunManager.later(12, () -> {
            if (!SetPieces.gone(p)) Sfx.heartbeat(p, true);
        });
        ScareDirector.fired(p, ScareDirector.Kind.SET_PIECE);
    }

    private static void vanish() {
        Watch w = watch;
        watch = null;
        if (w == null) return;
        if (!w.her.isRemoved()) w.her.discard();
        if (w.light != null) {
            ServerWorld world = (ServerWorld) w.her.getWorld();
            // Only against the world that's running, from its own thread: a world that's already stopped (a new run
            // starting after a quit) would hang the new one's load. The light's written down, so it's swept up next time.
            if (!world.getServer().isOnThread()) return;
            try {
                if (!unlight(world, w.light)) return;
                SetPieces.Memory m = SetPieces.memory(world.getServer());
                if (m.lights.remove(w.light.asLong())) m.markDirty();
            } catch (RuntimeException e) {
                Kokuhaku.LOG.warn("Couldn't take the light from the window away", e);
            }
        }
    }
}
