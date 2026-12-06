package com.kokuhaku.game;

import com.kokuhaku.game.Zones.Ctx;
import com.kokuhaku.game.Zones.Event;
import com.kokuhaku.game.Zones.Visit;
import com.kokuhaku.world.terrain.ChinetsuTerrain;
import com.kokuhaku.world.terrain.LandShape;
import com.kokuhaku.world.terrain.TownMask;
import net.minecraft.entity.Entity;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.List;

/**
 * Down by the rivers, where they come out of the hills at the level of the sea, between the reeds. Things come
 * out of the water here, and things are left at the edge of it.
 */
final class Riverbank extends Zones.Zone {
    private static final double FROM_TOWN = 20, RIVER_NEAR = 16;
    private static final int ABOVE_WATER = 6, LOOK = 6, SEA = ChinetsuTerrain.SEA;
    private static final int LANTERN_TICKS = 700, LANTERN_EVERY = 4;
    private static final double LANTERN_DRIFT = 0.07;

    Riverbank() {
        super("riverbank");
    }

    @Override
    boolean holds(ServerPlayerEntity p, Visit v) {
        if (p.getBlockY() > SEA + ABOVE_WATER || !Zones.wild(p, FROM_TOWN)) return false;
        LandShape land = Zones.land(p.getServerWorld());
        int x = p.getBlockX(), z = p.getBlockZ();
        if (land.seaward(x, z) > -0.3 || land.riverDistance(x, z) > RIVER_NEAR) return false;
        return water(p.getServerWorld(), p.getBlockPos(), LOOK) != null;
    }

    /** The nearest open water within reach, looking out along the eight ways. */
    private static BlockPos water(ServerWorld world, BlockPos from, int reach) {
        for (int r = 1; r <= reach; r++) {
            for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {-1, -1}, {1, -1}, {-1, 1}}) {
                int x = from.getX() + d[0] * r, z = from.getZ() + d[1] * r;
                if (Zones.wet(world, x, z)) return new BlockPos(x, SEA, z);
            }
        }
        return null;
    }

    @Override
    void events(Ctx c, List<Event> out) {
        out.add(new Event("footprints", 5, Riverbank::footprints));
        if (c.dark()) out.add(new Event("lantern", 4, Riverbank::lantern));
        if (c.dark()) out.add(new Event("standing", 3, Riverbank::standing));
        out.add(new Event("heron", 3, Riverbank::heron));
        if (!c.seen(Zones.SHOES)) out.add(new Event("shoes", 3, Riverbank::shoes));
    }

    /** Wet, bare footprints, up out of the river, ending beside you. */
    private static void footprints(Ctx c) {
        ServerPlayerEntity p = c.p();
        ServerWorld world = c.world();
        BlockPos edge = water(world, p.getBlockPos(), 8);
        if (edge == null) return;
        Vec3d start = Vec3d.ofBottomCenter(edge), end = p.getPos();
        Vec3d way = end.subtract(start).multiply(1, 0, 1);
        int steps = Math.max(2, (int) (way.length() / 0.8));
        Vec3d across = new Vec3d(-way.z, 0, way.x).normalize().multiply(0.18);
        // Laid down one at a time, then lying there wet a while.
        for (int i = 0; i < steps - 1; i++) {
            int n = i;
            RunManager.later(n * 5, () -> print(world, start, way, steps, across, n));
        }
        for (int round = 1; round <= 5; round++) {
            RunManager.later(steps * 5 + round * 30, () -> {
                for (int i = 0; i < steps - 1; i++) print(world, start, way, steps, across, i);
            });
        }
        RunManager.later(60, () -> Zones.murmur(p, "Wet footprints, up out of the river. Small and bare. They stop beside you."));
    }

    private static void print(ServerWorld world, Vec3d start, Vec3d way, int steps, Vec3d across, int i) {
        Vec3d at = start.add(way.multiply((i + 1.0) / steps)).add(across.multiply(i % 2 == 0 ? 1 : -1));
        double y = Zones.ground(world, at.x, at.z);
        world.spawnParticles(ParticleTypes.FALLING_WATER, at.x, y + 0.05, at.z, 3, 0.06, 0, 0.06, 0);
        if (i % 3 == 0) world.spawnParticles(ParticleTypes.DRIPPING_WATER, at.x, y + 0.3, at.z, 1, 0.05, 0, 0.05, 0);
    }

    /** A lantern on the water, the kind people float for the dead, coming down towards you. It has your name on it. */
    private static void lantern(Ctx c) {
        ServerPlayerEntity p = c.p();
        ServerWorld world = c.world();
        BlockPos on = null;
        for (int tries = 0; tries < 20 && on == null; tries++) {
            Vec3d at = Zones.around(p, 10 + Zones.RANDOM.nextInt(8), Zones.RANDOM.nextInt(360));
            if (Zones.wet(world, (int) Math.floor(at.x), (int) Math.floor(at.z))) on = BlockPos.ofFloored(at.x, SEA, at.z);
        }
        if (on == null) return;
        Entity lantern = Zones.prop(world, new Vec3d(on.getX() + 0.5, SEA + 1.05, on.getZ() + 0.5), "minecraft:lantern", 0.55f, false, 0f);
        if (lantern == null) return;
        double[] way = {Zones.RANDOM.nextDouble() * Math.PI * 2};
        for (int t = LANTERN_EVERY; t < LANTERN_TICKS; t += LANTERN_EVERY) {
            RunManager.later(t, () -> {
                if (lantern.isRemoved()) return;
                // Downstream, whichever way that is: it turns away from the banks.
                for (int turn = 0; turn < 8; turn++) {
                    double a = way[0] + (turn % 2 == 0 ? 1 : -1) * turn / 2 * Math.PI / 4;
                    double x = lantern.getX() + Math.cos(a) * LANTERN_DRIFT, z = lantern.getZ() + Math.sin(a) * LANTERN_DRIFT;
                    if (!Zones.wet(world, (int) Math.floor(x + Math.cos(a)), (int) Math.floor(z + Math.sin(a)))) continue;
                    way[0] = a;
                    lantern.setPosition(x, SEA + 1.05 + Math.sin(Zones.ticks * 0.1) * 0.03, z);
                    return;
                }
            });
        }
        RunManager.later(LANTERN_TICKS, () -> Zones.unprop(lantern));
        RunManager.later(50, () -> Zones.murmur(p, "A paper lantern on the water, the kind they float for the dead. There's a name on it, written small. Yours."));
    }

    /** Somebody standing out in the river, up to her waist, looking at you. */
    private static void standing(Ctx c) {
        ServerPlayerEntity p = c.p();
        for (int tries = 0; tries < 20; tries++) {
            Vec3d at = Zones.around(p, 16 + Zones.RANDOM.nextInt(10), (Zones.RANDOM.nextDouble() - 0.5) * 120);
            if (!Zones.wet(c.world(), (int) Math.floor(at.x), (int) Math.floor(at.z))) continue;
            Zones.figure(c, new Vec3d(at.x, SEA - 0.4, at.z), Zones.FACING, "She stood in the river up to her waist after dark, and watched you on the bank.");
            return;
        }
    }

    /** Only a bird. Probably. */
    private static void heron(Ctx c) {
        ServerPlayerEntity p = c.p();
        Zones.sound(c.world(), Zones.around(p, 8, 180).add(0, 0.5, 0), SoundEvents.ENTITY_GENERIC_SPLASH, 0.5f, 0.7f);
        RunManager.later(25, () -> Zones.murmur(p, Zones.pick("Something heavy goes into the water behind you. When you turn, the rings are already spreading.",
                "The reeds on the far bank part, and close again. There's no wind.",
                "For a moment the river sounds like someone saying your name, very quietly, over and over.")));
    }

    /** A pair of indoor shoes at the edge of the water, set neatly side by side, toes to the river. */
    private static void shoes(Ctx c) {
        ServerPlayerEntity p = c.p();
        ServerWorld world = c.world();
        BlockPos edge = water(world, p.getBlockPos(), 8);
        if (edge == null) return;
        // On the bank, a step back from the water.
        Vec3d in = Vec3d.ofBottomCenter(edge), back = p.getPos().subtract(in).multiply(1, 0, 1).normalize();
        Vec3d at = in.add(back.multiply(1.2));
        double y = Zones.ground(world, at.x, at.z);
        if (y > SEA + 3) return;
        float yaw = (float) Math.toDegrees(Math.atan2(-back.x, back.z)) + 180;
        Vec3d side = new Vec3d(-back.z, 0, back.x).multiply(0.14);
        List<Entity> props = new ArrayList<>();
        props.add(Zones.prop(world, new Vec3d(at.x, y, at.z).add(side), "minecraft:leather_boots", 0.32f, false, yaw));
        props.add(Zones.prop(world, new Vec3d(at.x, y, at.z).subtract(side), "minecraft:leather_boots", 0.32f, false, yaw));
        Zones.murmur(p, "Something's been left at the water's edge.");
        String trace = c.s().devoted ? null : Zones.trace(c.s());
        Zones.leaveFind(c, BlockPos.ofFloored(at.x, y, at.z), 2.4, Zones.SHOES, props, (q, s) -> {
            Shadow.saw(s, "She left her indoor shoes at the edge of the river, toes to the water, to see what you'd do.");
            String seen = "A pair of indoor shoes, a girl's, set side by side with their toes to the river, the way people leave them when they're not coming back. The name's been cut out of the heel. There's a note folded in one: \"Don't worry. Not without you.\"";
            if (trace == null) Talk.say(q, "At the water's edge", seen, Talk.leave("Leave them."));
            else Talk.say(q, "At the water's edge", seen,
                    Talk.option("Look inside them.", r -> Zones.keep(r, s, "A girl's indoor shoes left at the river's edge, toes to the water, name cut out, and a note: \"Not without you.\" Inside one: " + trace + ".", true)),
                    Talk.leave("Leave them."));
        });
    }

    @Override
    BlockPos devSpot(ServerWorld world) {
        LandShape land = Zones.land(world);
        if (land == null) return null;
        // Dry ground a block or two above a river, with the river right there.
        return Zones.devSearch(world, 60, 900, (x, z) -> {
            if (TownMask.current().distance(x, z) < 40 || land.seaward(x, z) > -0.4) return false;
            int top = land.top(x, z);
            if (top < SEA + 1 || top > SEA + 3 || land.riverDistance(x, z) > 9) return false;
            return land.top(x + 4, z) < SEA || land.top(x - 4, z) < SEA || land.top(x, z + 4) < SEA || land.top(x, z - 4) < SEA;
        });
    }

    @Override
    int devMinute() {
        return Schedule.EVENING + 70;
    }
}
