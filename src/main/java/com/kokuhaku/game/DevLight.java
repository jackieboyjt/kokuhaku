package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.block.LightBlocks;
import com.kokuhaku.entity.StudentEntity;
import com.kokuhaku.net.Net;
import com.kokuhaku.world.town.Town;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.List;

/**
 * Developer testing only (KOKUHAKU_STAGE=lightshow): three of them stood in front of you in the light of a few
 * places in turn, a picture of each, to see how they sit in it next to the blocks round them. Midday and sunset on
 * the street; a classroom by day, then after dark with its lights on, dimmed and off; and the street at night under
 * a lamp. One faces you, one is side on, one three-quarters.
 */
final class DevLight {
    private static final int SETTLE = 100, EACH = 130;
    /** The street the "anim" stage uses, out in the open, a step off the telegraph pole. */
    private static final Vec3d STREET = new Vec3d(-652.5, 22, -122.0);

    private DevLight() {
    }

    /** lights: what to turn the lights round there to first, or -1 to leave them. */
    private record Spot(String name, int minute, Vec3d eye, float yaw, List<Vec3d> them, int lights) {
        Spot(String name, int minute, Vec3d eye, float yaw, List<Vec3d> them) {
            this(name, minute, eye, yaw, them, -1);
        }
    }

    static void run(ServerPlayerEntity p, RunState s, Town town) {
        ServerWorld world = p.getServerWorld();
        List<StudentEntity> three = new ArrayList<>();
        for (StudentEntity e : RunManager.studentsOf(p.server)) {
            if (e.getSkin() < Roster.TOTAL && three.size() < 3) three.add(e);
        }
        if (three.isEmpty()) {
            Kokuhaku.LOG.info("LIGHTSHOW nobody to stand there");
            return;
        }
        int night = RunManager.curfewOf(s) - 45;
        List<Spot> spots = new ArrayList<>();
        spots.add(street("street-noon", 12 * 60, STREET));
        spots.add(street("street-sunset", 18 * 60 + 15, STREET));
        Spot room = classroom(world, town, "classroom-day", 10 * 60 + 30);
        if (room != null) {
            spots.add(room);
            spots.add(new Spot("classroom-night", night, room.eye(), room.yaw(), room.them(), 15));
            spots.add(new Spot("classroom-dimmed", night, room.eye(), room.yaw(), room.them(), 4));
            spots.add(new Spot("classroom-dark", night, room.eye(), room.yaw(), room.them(), 0));
        }
        Spot lamp = underLamp(world, "lamp-night", night);
        if (lamp != null) spots.add(lamp);
        for (int i = 0; i < spots.size(); i++) {
            Spot spot = spots.get(i);
            int when = i * EACH;
            RunManager.later(when + 1, () -> {
                s.minute = spot.minute();
                world.setTimeOfDay(Schedule.worldTime(s.day, s.minute));
                world.setWeather(12000, 0, false, false);
                p.teleport(world, spot.eye().x, spot.eye().y, spot.eye().z, spot.yaw(), 6f);
                if (spot.lights() >= 0) lights(world, spot.eye(), spot.lights());
                Kokuhaku.LOG.info("LIGHTSHOW {} at {}", spot.name(), spot.eye());
            });
            for (int t = 2; t < EACH; t += 10) RunManager.later(when + t, () -> hold(three, spot, p));
            RunManager.later(when + SETTLE, () -> ServerPlayNetworking.send(p, Net.SHOT, PacketByteBufs.empty()));
        }
        RunManager.later(spots.size() * EACH + 10, () -> Kokuhaku.LOG.info("LIGHTSHOW DEVDONE"));
    }

    /** The lights round a room, all to one level, the way the dimmer does it. */
    private static void lights(ServerWorld world, Vec3d at, int level) {
        BlockPos.Mutable q = new BlockPos.Mutable();
        for (int dx = -10; dx <= 10; dx++) {
            for (int dz = -10; dz <= 10; dz++) {
                for (int dy = 1; dy <= 6; dy++) {
                    q.set(at.x + dx, at.y + dy, at.z + dz);
                    var state = world.getBlockState(q);
                    if (LightBlocks.isLight(state)) world.setBlockState(q, LightBlocks.at(state, level));
                }
            }
        }
    }

    /** Facing you, side on, and three-quarters, so every side of them gets looked at. */
    private static void hold(List<StudentEntity> three, Spot spot, ServerPlayerEntity p) {
        float[] turn = {0f, 90f, -40f};
        for (int i = 0; i < three.size() && i < spot.them().size(); i++) {
            StudentEntity e = three.get(i);
            Vec3d at = spot.them().get(i);
            float toYou = (float) (Math.toDegrees(Math.atan2(p.getZ() - at.z, p.getX() - at.x)) - 90) + turn[i];
            e.setAiDisabled(true);
            e.placeAt("", at);
            e.setYaw(toYou);
            e.setBodyYaw(toYou);
            e.setHeadYaw(toYou);
        }
    }

    private static Spot street(String name, int minute, Vec3d you) {
        List<Vec3d> them = List.of(you.add(-1.35, 0, 2.8), you.add(0.0, 0, 2.5), you.add(1.35, 0, 2.9));
        return new Spot(name, minute, you, 0f, them);
    }

    /** In the front row of the first classroom, looking to the front, and the three of them stood out by the board. */
    private static Spot classroom(ServerWorld world, Town town, String name, int minute) {
        List<Town.Seat> seats = town.seats.get("01");
        if (seats == null || seats.size() < 8) return null;
        BlockPos you = town.graph.pos(seats.get(0).node());
        Vec3d eye = new Vec3d(you.getX() + 0.5, you.getY(), you.getZ() + 0.5);
        // whichever way has the most room indoors: the seat lists don't run front to back
        Vec3d ahead = null;
        int most = -1;
        for (Direction d : Direction.Type.HORIZONTAL) {
            int room = 0;
            for (int k = 1; k <= 7; k++) {
                BlockPos at = you.offset(d, k);
                if (!open(world, at.up()) || world.isSkyVisible(at.up())) break;
                room++;
            }
            if (room > most) { most = room; ahead = new Vec3d(d.getOffsetX(), 0, d.getOffsetZ()); }
        }
        Vec3d across = new Vec3d(-ahead.z, 0, ahead.x);
        List<Vec3d> them = new ArrayList<>();
        for (int i = -1; i <= 1; i++) {
            Vec3d at = standable(world, eye.add(ahead.multiply(2.6 + 0.3 * Math.abs(i))).add(across.multiply(1.3 * i)));
            if (at != null && !world.isSkyVisible(BlockPos.ofFloored(at).up())) them.add(at);
        }
        if (them.size() < 3) return null;
        float yaw = (float) (Math.toDegrees(Math.atan2(ahead.z, ahead.x)) - 90);
        return new Spot(name, minute, eye, yaw, them);
    }

    /** Somewhere to stand, as near as can be to a spot: floor under it, and room for her. */
    private static Vec3d standable(ServerWorld world, Vec3d want) {
        for (int r = 0; r <= 2; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                    BlockPos at = BlockPos.ofFloored(want.x + dx, want.y, want.z + dz);
                    if (open(world, at) && open(world, at.up()) && !open(world, at.down())) return new Vec3d(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
                }
            }
        }
        return null;
    }

    private static boolean open(ServerWorld world, BlockPos at) {
        return world.getBlockState(at).getCollisionShape(world, at).isEmpty();
    }

    /** The nearest of the town's lamps up on a post near the street, and the three of them round its foot. */
    private static Spot underLamp(ServerWorld world, String name, int minute) {
        BlockPos.Mutable q = new BlockPos.Mutable();
        BlockPos best = null;
        double bestD = Double.MAX_VALUE;
        for (int dx = -40; dx <= 40; dx++) {
            for (int dz = -40; dz <= 40; dz++) {
                for (int y = 23; y <= 30; y++) {
                    q.set((int) Math.floor(STREET.x) + dx, y, (int) Math.floor(STREET.z) + dz);
                    var state = world.getBlockState(q);
                    boolean streetLamp = state.isOf(net.minecraft.block.Blocks.JACK_O_LANTERN) || state.isOf(LightBlocks.STREET_LIGHT) || state.isOf(com.kokuhaku.block.StreetBlocks.STREET_LAMP);
                    if (!streetLamp || state.getLuminance() < 12 || !world.isSkyVisible(q.up())) continue;
                    BlockPos ground = beside(world, q);
                    if (ground == null || q.getY() - ground.getY() < 3) continue;
                    double d = dx * dx + dz * dz;
                    if (d < bestD) {
                        bestD = d;
                        best = q.toImmutable();
                    }
                }
            }
        }
        if (best == null) {
            Kokuhaku.LOG.info("LIGHTSHOW no street lamp near");
            return null;
        }
        int base = beside(world, best).getY();
        List<Vec3d> them = new ArrayList<>();
        int[][] round = {{1, 1}, {-1, 1}, {2, 0}, {-2, 0}, {1, -1}, {-1, -1}, {0, 2}, {0, -2}, {2, 2}, {-2, 2}};
        for (int[] r : round) {
            BlockPos g = groundUnder(world, best.add(r[0], 0, r[1]));
            if (g != null && Math.abs(g.getY() - base) <= 1 && them.size() < 3) them.add(new Vec3d(g.getX() + 0.5, g.getY() + 1, g.getZ() + 0.5));
        }
        if (them.size() < 3) return null;
        Vec3d mid = them.get(0).add(them.get(1)).add(them.get(2)).multiply(1 / 3.0);
        // Back from them a few blocks, looking at them and the lamp over them.
        for (int[] off : new int[][]{{0, 4}, {4, 0}, {0, -4}, {-4, 0}, {3, 3}, {-3, 3}, {3, -3}, {-3, -3}}) {
            BlockPos g = groundUnder(world, BlockPos.ofFloored(mid.x + off[0], best.getY(), mid.z + off[1]));
            if (g == null || Math.abs(g.getY() + 1 - mid.y) > 1.5) continue;
            Vec3d eye = new Vec3d(g.getX() + 0.5, g.getY() + 1, g.getZ() + 0.5);
            float yaw = (float) (Math.toDegrees(Math.atan2(mid.z - eye.z, mid.x - eye.x)) - 90);
            Kokuhaku.LOG.info("LIGHTSHOW lamp {} ({})", best, world.getBlockState(best));
            return new Spot(name, minute, eye, yaw, them);
        }
        return null;
    }

    /** The top of whatever's solid under a spot, within a few blocks, with room to stand on it. */
    private static BlockPos groundUnder(ServerWorld world, BlockPos from) {
        BlockPos.Mutable q = from.mutableCopy();
        for (int i = 0; i < 10; i++) {
            q.move(0, -1, 0);
            if (!open(world, q) && open(world, q.up()) && open(world, q.up(2))) return q.toImmutable();
        }
        return null;
    }

    /** The ground just beside a lamp: under it may be its own post. */
    private static BlockPos beside(ServerWorld world, BlockPos lamp) {
        for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
            BlockPos g = groundUnder(world, lamp.add(d[0], 0, d[1]));
            if (g != null) return g;
        }
        return null;
    }
}
