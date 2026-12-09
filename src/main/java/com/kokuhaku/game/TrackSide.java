package com.kokuhaku.game;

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
 * The railway line where it leaves the town: down through the cutting in the hill, along the shore and back up the
 * east side. Nobody walks the line. Under the hill it's dark in the middle of the day.
 */
final class TrackSide extends Zones.Zone {
    /** The cutting through the hill south of the station, then along the shore, then the east side: west, north, east, south. */
    private static final int[][] LINE = {{-719, 9, -711, 130}, {-719, 128, -436, 142}, {-445, -245, -435, 142}};
    private static final int CUTTING = 0, RAIL_X = -715, RAIL_Y = 22, LOWEST = 19, HIGHEST = 32;

    TrackSide() {
        super("railway");
    }

    @Override
    boolean holds(ServerPlayerEntity p, Visit v) {
        return part(p.getPos()) >= 0 && p.getY() >= LOWEST && p.getY() <= HIGHEST;
    }

    private static int part(Vec3d at) {
        for (int i = 0; i < LINE.length; i++) {
            int[] r = LINE[i];
            if (at.x >= r[0] && at.x <= r[2] + 1 && at.z >= r[1] && at.z <= r[3] + 1) return i;
        }
        return -1;
    }

    /** Under the hill, or out of the light anyway. */
    private static boolean covered(ServerPlayerEntity p) {
        return part(p.getPos()) == CUTTING && !p.getServerWorld().isSkyVisible(p.getBlockPos().up(2));
    }

    @Override
    void events(Ctx c, List<Event> out) {
        out.add(new Event("singing", 5, TrackSide::singing));
        out.add(new Event("steps", 4, TrackSide::steps));
        if (part(c.p().getPos()) == CUTTING) out.add(new Event("figure", c.dark() ? 3 : 1, TrackSide::figure));
        if (!c.seen(Zones.TALLY) && part(c.p().getPos()) == CUTTING) out.add(new Event("tally", 3, TrackSide::tally));
        if (!c.seen(Zones.HAIRPIN) && !c.s().devoted && part(c.p().getPos()) == CUTTING) out.add(new Event("hairpin", 3, TrackSide::hairpin));
    }

    /** In the cutting after school, when nobody's on the line; anywhere along it at night. */
    @Override
    boolean huntable(Ctx c) {
        return c.night() || (covered(c.p()) || part(c.p().getPos()) == CUTTING) && c.s().minute >= Schedule.AFTER_SCHOOL;
    }

    @Override
    Zones.Signs signs() {
        return new Zones.Signs(SoundEvents.BLOCK_GRAVEL_BREAK, "Ballast shifting under someone's feet, back along the line.",
                SoundEvents.BLOCK_GRAVEL_STEP, "Right behind you, in step with you. Get off the line.",
                SoundEvents.BLOCK_GRAVEL_STEP, "Behind you, the steps stop where the line comes out into the open.",
                "She walked the railway line behind you, in step, and only stopped where it came out among people.");
    }

    private static void singing(Ctx c) {
        ServerPlayerEntity p = c.p();
        Vec3d along = Zones.around(p, 20, Zones.RANDOM.nextBoolean() ? 0 : 180);
        Zones.sound(c.world(), along, SoundEvents.ENTITY_MINECART_RIDING, 0.4f, 0.5f);
        RunManager.later(30, () -> Zones.murmur(p, Zones.pick("The rails are singing, the way they do before a train. There's no train.",
                "The signal at the end of the cutting changes, though nothing's coming.",
                "Somewhere along the line, someone's tapping on the rail. Tap, tap. Tap, tap. Like a heartbeat.")));
    }

    private static void steps(Ctx c) {
        Zones.footsteps(c, SoundEvents.BLOCK_GRAVEL_STEP, 220);
    }

    private static void figure(Ctx c) {
        ServerPlayerEntity p = c.p();
        // Down the line, between the rails, looking back at you.
        double ahead = p.getRotationVector().z >= 0 ? 24 : -24;
        Vec3d at = new Vec3d(RAIL_X + 0.5, RAIL_Y, p.getZ() + ahead);
        if (part(at) != CUTTING) at = new Vec3d(RAIL_X + 0.5, RAIL_Y, p.getZ() - ahead);
        if (part(at) != CUTTING) return;
        Zones.figure(c, at, Zones.FACING, "She stood on the line in the cutting and watched you come towards her.");
    }

    /** Thirty boxes in chalk on the wall of the cutting, one a day. */
    private static void tally(Ctx c) {
        ServerPlayerEntity p = c.p();
        Zones.murmur(p, "There's chalk on the wall of the cutting.");
        BlockPos at = BlockPos.ofFloored(p.getX() < RAIL_X ? RAIL_X - 3 : RAIL_X + 3, RAIL_Y, p.getZ() + (p.getRotationVector().z >= 0 ? 4 : -4));
        Zones.leaveFind(c, at, 2.5, Zones.TALLY, new ArrayList<>(), (q, s) -> {
            int crossed = Math.max(0, Math.min(Schedule.DAYS, s.day - 1));
            Shadow.saw(s, "She chalked the days on the wall of the railway cutting, and crossed them off.");
            Talk.say(q, "On the wall", "Chalked on the stone at the height of your eyes: thirty boxes in rows of seven, one for each day. " + crossed
                            + (crossed == 1 ? " is" : " are") + " crossed out, very neatly. In the last box, a heart, gone over so many times the chalk's worn through to the stone.",
                    Talk.option("Rub it out.", r -> {
                        Zones.keep(r, s, "Thirty boxes chalked on the wall of the railway cutting, the days crossed off, a heart in the last.", false);
                        RunManager.later(80, () -> Zones.murmur(r, "It doesn't come off. It isn't chalk. It's been scratched in."));
                    }),
                    Talk.leave("Count them again."));
        });
    }

    /** A hairpin laid across the rail and flattened thin by a train. */
    private static void hairpin(Ctx c) {
        ServerPlayerEntity p = c.p();
        double z = p.getZ() + (p.getRotationVector().z >= 0 ? 7 : -7);
        if (part(new Vec3d(RAIL_X, RAIL_Y, z)) != CUTTING) return;
        ServerWorld world = c.world();
        BlockPos at = BlockPos.ofFloored(RAIL_X + 1, RAIL_Y, z);
        List<Entity> props = new ArrayList<>();
        props.add(Zones.prop(world, new Vec3d(RAIL_X + 1.2, Zones.ground(world, RAIL_X + 1.2, z) + 0.15, z), "minecraft:iron_nugget", 0.3f, true, 90f));
        Zones.murmur(p, "Something small is lying across the rail.");
        String trace = Zones.trace(c.s());
        Zones.leaveFind(c, at, 2.2, Zones.HAIRPIN, props, (q, s) -> Talk.say(q, "On the rail",
                "A hairpin, laid across the rail and flattened paper-thin by a train. Someone put it there and waited to watch it happen. Then they left it where you'd find it.",
                Talk.option("Pick it up.", r -> {
                    Shadow.saw(s, "She put her hairpin on the line, waited for the train, and left it for you.");
                    Zones.keep(r, s, "A hairpin laid on the railway line in the cutting and flattened by a train. Still caught in the bend of it: " + trace + ".", true);
                }), Talk.leave("Leave it on the rail.")));
    }

    @Override
    BlockPos devSpot(ServerWorld world) {
        return new BlockPos(RAIL_X - 2, Zones.ground(world, RAIL_X - 1.5, 100.5), 100);
    }

    @Override
    int devMinute() {
        return Schedule.AFTER_SCHOOL + 120;
    }
}
