package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.game.Zones.Ctx;
import com.kokuhaku.game.Zones.Event;
import com.kokuhaku.game.Zones.Visit;
import net.minecraft.entity.Entity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.List;

/**
 * Minamidai after dark: the little park under the flats, with its sandpit and its benches, and the gravel path along
 * the concrete canal down the west side (Neighbourhood: PARK -774 24 -758 44, PATH -803 26 -801 132, the flats at
 * -797 23 -777 34). New streets, early nights, nobody about. Mostly nothing happens. Sometimes there's somebody on
 * the bench by the sandpit, looking up at the landings.
 *
 * And two things that stay until they're found: the school bag the canal gave up, on the path where it was pulled
 * out, and, if nobody walked Momo Kurata home, the flowers on the canal path where she was found.
 */
final class Minamidai extends Zones.Zone {
    static final int SITTING_BENCH = 1 << 9;
    private static final int FLOOR = 22;
    /** The park, the canal path and the forecourt of the flats: x from, z from, x to, z to. */
    private static final int[][] BOXES = {{-776, 22, -756, 46}, {-809, 24, -799, 134}, {-799, 20, -776, 38}};
    private static final Vec3d BENCH = new Vec3d(-766.5, FLOOR, 41.5), SANDPIT = new Vec3d(-766.5, FLOOR, 34.5);
    private static final double BAG_X = -801.5, BAG_Z = 61.5, FLOWERS_X = -802.5, FLOWERS_Z = 47.5, NEAR = 40, REACH = 2.6;

    private static final List<Entity> bag = new ArrayList<>(), flowers = new ArrayList<>();
    private static boolean flowersSeen = false;

    Minamidai() {
        super("minamidai");
    }

    static void clear() {
        bag.forEach(Zones::unprop);
        bag.clear();
        flowers.forEach(Zones::unprop);
        flowers.clear();
        flowersSeen = false;
    }

    /** The night the canal gives up the bag: in the second week, a different night each run. */
    static int bagDay(RunState s) {
        return 11 + (int) Math.floorMod(s.seed, 3L);
    }

    static boolean inside(double x, double y, double z) {
        if (Math.abs(y - FLOOR) > 6) return false;
        for (int[] b : BOXES) if (x >= b[0] && x <= b[2] + 1 && z >= b[1] && z <= b[3] + 1) return true;
        return false;
    }

    private static boolean onCanal(ServerPlayerEntity p) {
        return p.getX() <= -799 && p.getX() >= -809;
    }

    private static boolean inPark(ServerPlayerEntity p) {
        return p.getX() >= -776 && p.getX() <= -755 && p.getZ() >= 22 && p.getZ() <= 47;
    }

    @Override
    boolean holds(ServerPlayerEntity p, Visit v) {
        return inside(p.getX(), p.getY(), p.getZ());
    }

    @Override
    void events(Ctx c, List<Event> out) {
        ServerPlayerEntity p = c.p();
        boolean park = inPark(p), canal = onCanal(p);
        if (park && c.dark()) out.add(new Event("sandpit", 4, Minamidai::sandpit));
        if (park && c.night()) out.add(new Event("sitting", 4, Minamidai::sitting));
        if (c.dark()) out.add(new Event("landing", 3, Minamidai::landing));
        if (canal && c.dark()) out.add(new Event("canal", 4, Minamidai::canal));
        if (c.dark()) out.add(new Event("gravel", 3, Minamidai::gravel));
        if (park && c.dark() && !c.seen(SITTING_BENCH) && !c.s().devoted) out.add(new Event("hairtie", 3, Minamidai::hairTie));
    }

    @Override
    boolean huntable(Ctx c) {
        return c.night() && (onCanal(c.p()) || inPark(c.p()));
    }

    @Override
    Zones.Signs signs() {
        return new Zones.Signs(SoundEvents.BLOCK_GRAVEL_STEP, "Gravel, on the path behind you. It stops when you stop. Get back to the street.",
                SoundEvents.ENTITY_PLAYER_BREATH, "Breathing, a step behind you, and no further. The streetlights are that way. Go.",
                SoundEvents.BLOCK_GRAVEL_STEP, "Whatever it was stays in the dark by the water.",
                "She followed you in Minamidai, in the dark between the flats and the canal, and very nearly had you.");
    }

    /** Someone's been drawing in the sand. */
    private static void sandpit(Ctx c) {
        ServerPlayerEntity p = c.p();
        Zones.sound(c.world(), SANDPIT, SoundEvents.BLOCK_SAND_STEP, 0.4f, 0.8f);
        RunManager.later(20, () -> Zones.murmur(p, Zones.pick("Somebody's drawn in the sandpit with a stick: a house, and in its upstairs window a little figure. The window's in the same place as yours.",
                "The sand in the sandpit has been raked flat, all of it, except for one pair of footprints in the middle, side by side, facing the flats.",
                "Someone's written in the sand with a finger, over and over, the same two letters. Yours.")));
    }

    /** On the bench by the sandpit, her back to you, looking up at the landings. */
    private static void sitting(Ctx c) {
        if (Zones.figure(c, BENCH, Zones.TURNING, "She sat on the bench in the park in Minamidai with her back to you, looking up at the flats, until you looked at her.")) {
            RunManager.later(30, () -> Zones.murmur(c.p(), "There's somebody on the bench by the sandpit, in a school uniform, looking up at the flats."));
        }
    }

    /** The landing lights on the flats. */
    private static void landing(Ctx c) {
        ServerPlayerEntity p = c.p();
        Zones.murmur(p, Zones.pick("On the fifth-floor landing of the flats somebody's standing at the rail, looking down. When you look up, the landing light goes off.",
                "Every landing light on the flats is on except one. As you look, the one below it goes off too, then the one below that, coming down.",
                "A door on the flats' third floor opens, and nobody comes out, and after a long time it shuts again."));
    }

    /** Something in the canal. */
    private static void canal(Ctx c) {
        ServerPlayerEntity p = c.p();
        Zones.sound(c.world(), new Vec3d(-805.5, FLOOR - 1, p.getZ() + 4), SoundEvents.ENTITY_GENERIC_SPLASH, 0.5f, 0.6f);
        RunManager.later(20, () -> Zones.murmur(p, Zones.pick("Something pale turns over in the canal and goes under. When the water's still again there's nothing there.",
                "The canal's running higher than it should. Something's caught in the grille at the footbridge: a ribbon, your year's colour, streaming out in the current.",
                "From the canal, very quietly, a phone's ringing under the water. It rings out.")));
    }

    /** Footsteps on the gravel that keep time with yours for a while. */
    private static void gravel(Ctx c) {
        Zones.footsteps(c, SoundEvents.BLOCK_GRAVEL_STEP, 20 * 14);
        RunManager.later(60, () -> Zones.murmur(c.p(), "Someone else's footsteps on the gravel, keeping time with yours."));
    }

    /** A hair tie looped round the arm of the bench that faces the flats. */
    private static void hairTie(Ctx c) {
        ServerPlayerEntity p = c.p();
        ServerWorld world = c.world();
        Vec3d at = Weekends.ground(world, BENCH.x + 1, FLOOR, BENCH.z - 1);
        if (at == null) return;
        List<Entity> props = new ArrayList<>();
        props.add(Zones.prop(world, at.add(0, 0.02, 0), "minecraft:red_dye", 0.3f, true, 40f));
        Zones.murmur(p, "Something small on the ground by the bench that faces the flats.");
        String trace = Zones.trace(c.s());
        Zones.leaveFind(c, BlockPos.ofFloored(at), 2.4, SITTING_BENCH, props, (q, s) -> {
            Shadow.saw(s, "She sat on that bench in Minamidai at night for hours, looking up at the flats, and left her hair tie so you'd know.");
            Talk.say(q, "By the bench", "A girl's hair tie, the plain kind your school allows, stretched out of shape from being twisted round a finger for a long time. It was looped twice round the arm of the bench that faces the flats.",
                    Talk.option("Look at it closely.", r -> Zones.keep(r, s, "A hair tie from the bench in Minamidai park, the one that faces the flats, twisted out of shape. Caught in it: " + trace + ".", true)),
                    Talk.leave("Leave it."));
        });
    }

    @Override
    BlockPos devSpot(ServerWorld world) {
        return BlockPos.ofFloored(-762.5, FLOOR, 30.5);
    }

    @Override
    int devMinute() {
        return 21 * 60;
    }

    // ------------------------------------------------------------------ what stays

    /** The bag on the canal path, and Momo's flowers: laid out while someone's near enough to see them, found by walking up. */
    static void tick(RunState s, List<ServerPlayerEntity> living) {
        if (living.isEmpty()) return;
        ServerWorld world = living.get(0).getServerWorld();
        boolean bagOut = YearsStory.bagWaiting(s) && !s.devoted, flowersOut = YearsStory.momoFound(s);
        boolean nearBag = false, nearFlowers = false;
        for (ServerPlayerEntity p : living) {
            double db = sq(p, BAG_X, BAG_Z), df = sq(p, FLOWERS_X, FLOWERS_Z);
            nearBag |= db < NEAR * NEAR;
            nearFlowers |= df < NEAR * NEAR;
            if (bagOut && db < REACH * REACH && Math.abs(p.getY() - FLOOR) < 3 && free(p)) {
                foundBag(p, s);
                bagOut = false;
            }
            if (flowersOut && !flowersSeen && df < 6 * 6 && free(p)) {
                flowersSeen = true;
                Zones.murmur(p, "Flowers, tied to the railing above the canal with a hair ribbon. A school photo of a first year in a plastic sleeve. Somebody's written \"Momo\" on it, and a heart, in a child's hand.");
            }
        }
        place(world, bag, bagOut && nearBag, () -> {
            Vec3d at = Weekends.ground(world, BAG_X, FLOOR, BAG_Z);
            if (at == null) return;
            bag.add(Zones.prop(world, at, "minecraft:black_shulker_box", 0.42f, false, 75f));
            bag.add(Zones.prop(world, at.add(0.35, 0, 0.2), "minecraft:paper", 0.3f, true, 20f));
        });
        place(world, flowers, flowersOut && nearFlowers, () -> {
            Vec3d at = Weekends.ground(world, FLOWERS_X, FLOOR, FLOWERS_Z);
            if (at == null) return;
            flowers.add(Zones.prop(world, at, "minecraft:white_tulip", 0.5f, false, 90f));
            flowers.add(Zones.prop(world, at.add(0, 0, 0.3), "minecraft:lily_of_the_valley", 0.45f, false, 70f));
            flowers.add(Zones.prop(world, at.add(0.1, 0, -0.3), "minecraft:oxeye_daisy", 0.45f, false, 110f));
        });
    }

    private static boolean free(ServerPlayerEntity p) {
        return !RunManager.inScene(p) && !Talk.waiting(p) && !p.hasVehicle() && !RunManager.isGhost(p);
    }

    private static double sq(ServerPlayerEntity p, double x, double z) {
        double dx = p.getX() - x, dz = p.getZ() - z;
        return dx * dx + dz * dz;
    }

    private static void place(ServerWorld world, List<Entity> props, boolean want, Runnable make) {
        props.removeIf(e -> e == null || e.isRemoved());
        if (want && props.isEmpty()) make.run();
        if (!want && !props.isEmpty()) {
            props.forEach(Zones::unprop);
            props.clear();
        }
    }

    /** The bag the canal gave up, where it was pulled out. Hers, and left for you to find. */
    private static void foundBag(ServerPlayerEntity p, RunState s) {
        YearsStory.bagFound(s);
        String trace = Zones.trace(s);
        Shadow.saw(s, "It was her school bag in the canal. She put it there herself, so that you'd come all the way to Minamidai to look.");
        Kokuhaku.LOG.info("Minamidai: the bag on the canal path found");
        Talk.say(p, "On the canal path", "A school bag, your school's, sodden and grey with canal mud, left on the gravel where whoever pulled it out let it drop. The name tag's been cut off the strap. "
                        + "Inside, it's empty except for a sandwich bag, knotted shut to keep it dry. In that, a photograph: you, at your own front door, from across the street.",
                Talk.option("Look at it closely.", q -> Zones.keep(q, s, "A school bag pulled out of the canal in Minamidai, name tag cut off, empty but for a photo of you at your own front door, kept dry in a sandwich bag. Caught in the zip: " + trace + ".", true)),
                Talk.leave("Leave it where it is."));
    }
}
