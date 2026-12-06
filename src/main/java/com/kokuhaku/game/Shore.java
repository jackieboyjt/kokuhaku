package com.kokuhaku.game;

import com.kokuhaku.game.Zones.Ctx;
import com.kokuhaku.game.Zones.Event;
import com.kokuhaku.game.Zones.Visit;
import com.kokuhaku.world.terrain.ChinetsuTerrain;
import com.kokuhaku.world.terrain.LandShape;
import com.kokuhaku.world.terrain.TownMask;
import net.minecraft.entity.Entity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.List;

/**
 * The beaches along the coast to the south, past the railway. In the day there's nothing there but the sea. After
 * dark there's the sea, and the sound of it, which covers anyone walking up behind you on the sand.
 */
final class Shore extends Zones.Zone {
    private static final double FROM_TOWN = 16;
    private static final int SEA = ChinetsuTerrain.SEA, ABOVE_SEA = 5;

    Shore() {
        super("shore");
    }

    @Override
    boolean holds(ServerPlayerEntity p, Visit v) {
        int y = p.getBlockY();
        if (y > SEA + ABOVE_SEA || y < SEA - 1 || !Zones.wild(p, FROM_TOWN)) return false;
        LandShape land = Zones.land(p.getServerWorld());
        double coast = land.seaward(p.getBlockX(), p.getBlockZ());
        return coast > -0.32 && coast < 0.12;
    }

    @Override
    void events(Ctx c, List<Event> out) {
        out.add(new Event("sand", 5, Shore::sand));
        if (c.dark()) out.add(new Event("surf", 4, Shore::surf));
        if (c.dark()) out.add(new Event("steps", 4, Shore::steps));
        if (!c.seen(Zones.BOTTLE)) out.add(new Event("bottle", 3, Shore::bottle));
    }

    /** Only after dark: the waves cover the sound of anyone walking up behind you. */
    @Override
    boolean huntable(Ctx c) {
        return c.night();
    }

    @Override
    Zones.Signs signs() {
        return new Zones.Signs(SoundEvents.BLOCK_SAND_BREAK, "Footsteps in the sand behind you, between the waves.",
                SoundEvents.BLOCK_SAND_STEP, "Closer. Somebody's walking in your footprints. Get off the beach.",
                SoundEvents.BLOCK_SAND_STEP, "The footsteps stop. When you look back there's only one set of prints in the sand. Yours.",
                "She walked behind you along the shore in the dark, in your footprints, and stopped when you left the sand.");
    }

    private static void sand(Ctx c) {
        Zones.murmur(c.p(), Zones.pick("Written in the wet sand, just above the waves: your name. A wave comes in and takes it, and when it goes out, it's written there again.",
                "Someone's drawn an umbrella in the sand, the kind with two names under it. One of them is yours. The sea's had the other.",
                "Footprints in the sand beside yours, step for step, all the way along. Only on the way out. None coming back.",
                "Shells, laid out in a line along the tideline, every one of them the same size. It goes on further than you can see."));
    }

    /** Out in the sea, up to her knees, facing the shore. Facing you. */
    private static void surf(Ctx c) {
        ServerPlayerEntity p = c.p();
        ServerWorld world = c.world();
        LandShape land = Zones.land(world);
        for (int tries = 0; tries < 24; tries++) {
            Vec3d at = Zones.around(p, 14 + Zones.RANDOM.nextInt(10), Zones.RANDOM.nextInt(360));
            int x = (int) Math.floor(at.x), z = (int) Math.floor(at.z);
            if (!Zones.wet(world, x, z) || land.seaward(x, z) < -0.1 || land.top(x, z) < SEA - 2) continue;
            Zones.figure(c, new Vec3d(at.x, land.top(x, z) + 1, at.z), Zones.FACING, "She stood out in the sea after dark, up to her knees, and watched you on the beach.");
            return;
        }
    }

    private static void steps(Ctx c) {
        Zones.footsteps(c, SoundEvents.BLOCK_SAND_STEP, 220);
    }

    /** A bottle at the tideline with a letter in it. The letter's dry. */
    private static void bottle(Ctx c) {
        ServerPlayerEntity p = c.p();
        ServerWorld world = c.world();
        for (int tries = 0; tries < 24; tries++) {
            Vec3d at = Zones.around(p, 4 + Zones.RANDOM.nextInt(6), Zones.RANDOM.nextInt(360));
            int x = (int) Math.floor(at.x), z = (int) Math.floor(at.z);
            if (at.y < SEA + 1 || at.y > SEA + 3 || !Zones.wet(world, x + 1, z) && !Zones.wet(world, x - 1, z) && !Zones.wet(world, x, z + 1) && !Zones.wet(world, x, z - 1)) continue;
            List<Entity> props = new ArrayList<>();
            props.add(Zones.prop(world, new Vec3d(x + 0.5, at.y, z + 0.5), "minecraft:glass_bottle", 0.4f, true, Zones.RANDOM.nextFloat() * 360));
            Zones.murmur(p, "Something glints at the tideline.");
            String trace = c.s().devoted ? null : Zones.trace(c.s());
            Zones.leaveFind(c, new BlockPos(x, (int) at.y, z), 2.2, Zones.BOTTLE, props, (q, s) -> {
                Shadow.saw(s, "She put a letter in a bottle and left it on the shore where you'd walk.");
                String text = "A bottle, corked, with a letter rolled up inside. You work it out. \"If this ever comes back to me, it means we're meant to be. If it gets to you instead, it means the same thing.\" The paper's dry. It can't have been in the sea an hour.";
                if (trace == null) Talk.say(q, "Washed up", text, Talk.leave("Put it back."));
                else Talk.say(q, "Washed up", text,
                        Talk.option("Keep the letter.", r -> Zones.keep(r, s, "A letter in a bottle on the shore: if it reached you, you were meant to be. Dry. Rolled up inside it: " + trace + ".", true)),
                        Talk.leave("Put it back."));
            });
            return;
        }
    }

    @Override
    BlockPos devSpot(ServerWorld world) {
        LandShape land = Zones.land(world);
        if (land == null) return null;
        return Zones.devSearch(world, 150, 900, (x, z) -> {
            double coast = land.seaward(x, z);
            int top = land.top(x, z);
            return coast > -0.15 && coast < -0.02 && top >= SEA + 1 && top <= SEA + 2 && TownMask.current().distance(x, z) > 30 && land.top(x, z + 6) < SEA;
        });
    }

    @Override
    int devMinute() {
        return 21 * 60 + 30;
    }
}
