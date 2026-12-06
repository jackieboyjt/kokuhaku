package com.kokuhaku.game;

import com.kokuhaku.game.Zones.Ctx;
import com.kokuhaku.game.Zones.Event;
import com.kokuhaku.game.Zones.Visit;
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
 * The rice paddies, stepping down the low hills in their banks. Open ground: you'd see anyone coming for a long
 * way, so she doesn't come. She stands out in a far field instead, at dusk, with her back to you, like the
 * scarecrows do. Until you look.
 */
final class Paddies extends Zones.Zone {
    private static final double FROM_TOWN = 12, FAR_FROM = 26, FAR_MORE = 14;
    private static final int WADE_STEPS = 9, WADE_EVERY = 8;

    Paddies() {
        super("paddies");
    }

    @Override
    boolean holds(ServerPlayerEntity p, Visit v) {
        if (!Zones.wild(p, FROM_TOWN)) return false;
        LandShape land = Zones.land(p.getServerWorld());
        int x = p.getBlockX(), z = p.getBlockZ();
        // On a bank between the fields counts, and the banks are narrow, so look either side of you too.
        return land.field(x, z) != null || land.field(x + 3, z) != null && land.field(x - 3, z) != null || land.field(x, z + 3) != null && land.field(x, z - 3) != null;
    }

    @Override
    void events(Ctx c, List<Event> out) {
        // Dusk is the hour for her out here; at night you'd hardly see her, and in the day she mostly isn't there.
        out.add(new Event("scarecrow", c.dusk() ? 7 : c.night() ? 2 : 1, Paddies::scarecrow));
        out.add(new Event("frogs", 5, Paddies::frogs));
        out.add(new Event("wading", c.dark() ? 4 : 2, Paddies::wading));
        if (!c.seen(Zones.CLIP) && !c.s().devoted) out.add(new Event("clip", 3, Paddies::clip));
    }

    /** Somebody standing in a far field, back to you, very still. */
    private static void scarecrow(Ctx c) {
        LandShape land = Zones.land(c.world());
        ServerPlayerEntity p = c.p();
        for (int tries = 0; tries < 12; tries++) {
            Vec3d at = Zones.around(p, FAR_FROM + Zones.RANDOM.nextDouble() * FAR_MORE, (Zones.RANDOM.nextDouble() - 0.5) * 140);
            LandShape.Field f = land.field((int) Math.floor(at.x), (int) Math.floor(at.z));
            if (f == null || Math.abs(at.y - p.getY()) > 7) continue;
            // In the rice, up to her shins, or on the bank between two fields.
            Vec3d stand = new Vec3d(at.x, f.bank() ? at.y : f.level(), at.z);
            if (Zones.figure(c, stand, Zones.TURNING, "She stood out in the paddies at dusk with her back to you, and waited for you to look.")) {
                if (Zones.RANDOM.nextBoolean()) RunManager.later(60, () -> Zones.murmur(p, "Someone's standing out in one of the far fields. Quite still."));
            }
            return;
        }
    }

    private static void frogs(Ctx c) {
        ServerPlayerEntity p = c.p();
        ServerWorld world = c.world();
        for (int i = 0; i < 5; i++) {
            Vec3d at = Zones.around(p, 7 + Zones.RANDOM.nextInt(9), Zones.RANDOM.nextInt(360));
            RunManager.later(i * 9, () -> Zones.sound(world, at, SoundEvents.ENTITY_FROG_AMBIENT, 0.6f, 0.9f + Zones.RANDOM.nextFloat() * 0.3f));
        }
        RunManager.later(70, () -> Zones.murmur(p, "The frogs stop. All of them, at once."));
        RunManager.later(140, () -> Zones.sound(world, p.getPos().subtract(p.getRotationVector().multiply(1, 0, 1).normalize().multiply(5)), SoundEvents.ENTITY_GENERIC_SPLASH, 0.35f, 1.3f));
    }

    /** Someone wading up the field behind you, step by step, and stopping just short. */
    private static void wading(Ctx c) {
        ServerPlayerEntity p = c.p();
        ServerWorld world = c.world();
        Vec3d back = p.getRotationVector().multiply(-1, 0, -1).normalize();
        Vec3d from = p.getPos();
        for (int i = 0; i < WADE_STEPS; i++) {
            double far = 18 - i * 15.0 / WADE_STEPS;
            Vec3d at = from.add(back.multiply(far)).add(back.z * (i % 2 == 0 ? 0.3 : -0.3), 0, -back.x * (i % 2 == 0 ? 0.3 : -0.3));
            RunManager.later(i * WADE_EVERY, () -> {
                double y = Zones.ground(world, at.x, at.z);
                world.spawnParticles(ParticleTypes.SPLASH, at.x, y + 0.1, at.z, 8, 0.15, 0.05, 0.15, 0.1);
                Zones.sound(world, new Vec3d(at.x, y, at.z), SoundEvents.BLOCK_MUD_STEP, 0.7f, 0.8f);
            });
        }
        RunManager.later(WADE_STEPS * WADE_EVERY + 40, () -> Zones.murmur(p, "Someone was wading up the field behind you. There's nobody in the field."));
    }

    /** Something glinting in the mud at the edge of a field, put where the light would catch it. */
    private static void clip(Ctx c) {
        LandShape land = Zones.land(c.world());
        ServerPlayerEntity p = c.p();
        for (int tries = 0; tries < 16; tries++) {
            Vec3d at = Zones.around(p, 5 + Zones.RANDOM.nextInt(5), (Zones.RANDOM.nextDouble() - 0.5) * 120);
            LandShape.Field f = land.field((int) Math.floor(at.x), (int) Math.floor(at.z));
            if (f == null || f.bank() || Math.abs(at.y - p.getY()) > 4) continue;
            BlockPos spot = BlockPos.ofFloored(at.x, f.level(), at.z);
            List<Entity> props = new ArrayList<>();
            props.add(Zones.prop(c.world(), new Vec3d(spot.getX() + 0.5, f.level() + 0.92, spot.getZ() + 0.5), "minecraft:iron_nugget", 0.3f, true, Zones.RANDOM.nextFloat() * 360));
            Zones.murmur(p, "Something glints in the mud at the edge of the field.");
            String trace = Zones.trace(c.s());
            Zones.leaveFind(c, spot, 2.4, Zones.CLIP, props, (q, s) -> Talk.say(q, "In the mud",
                    "A hair clip, the cheap kind they sell at the station kiosk, pressed into the mud. Not dropped: pushed in with a thumb, just far enough that the light would catch it, just where you'd walk.",
                    Talk.option("Pick it out.", r -> {
                        Shadow.saw(s, "She pressed her hair clip into the mud at the edge of the paddies, where you'd walk.");
                        Zones.keep(r, s, "A hair clip pushed into the mud of a paddy field where you'd see it. Caught in its teeth: " + trace + ".", true);
                    }), Talk.leave("Leave it in the mud.")));
            return;
        }
    }

    @Override
    BlockPos devSpot(ServerWorld world) {
        LandShape land = Zones.land(world);
        if (land == null) return null;
        return Zones.devSearch(world, 60, 500, (x, z) -> {
            LandShape.Field f = land.field(x, z);
            return f != null && f.bank() && TownMask.current().distance(x, z) > 30 && land.field(x + 16, z) != null && land.field(x - 16, z) != null;
        });
    }

    @Override
    int devMinute() {
        return Schedule.EVENING + 20;
    }
}
