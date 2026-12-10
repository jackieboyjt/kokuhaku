package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.game.Zones.Ctx;
import com.kokuhaku.game.Zones.Event;
import com.kokuhaku.game.Zones.Visit;
import net.minecraft.block.BedBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.nbt.StringNbtReader;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.List;

/**
 * The old hospital out past Tanohara. Mostly it's only empty: doors that move in a draught, water dripping somewhere,
 * the floor above creaking. Rarely, someone's been: a fresh flower laid on the pillow of a bed in one of the wards, as
 * if for a visit; after dark, your name in chalk on the top floor's corridor wall, the dust from it still on the floor;
 * once, your phone, as you stand inside.
 *
 * Whose, it never says.
 */
final class HospitalGrounds extends Zones.Zone {
    /** Kept in RunState.zonesSeen with the other places' finds, up out of their way. */
    static final int FLOWER = 1 << 23, CHALK = 1 << 24, CALLED = 1 << 25;
    /** The fence round it, and the building. Kept in step with world.terrain.Hospital. */
    private static final int FX0 = -1084, FZ0 = 70, FX1 = -1036, FZ1 = 126, X0 = -1080, Z0 = 78, X1 = -1046, Z1 = 92, STOREY = 5;
    private static final int PHONE_FROM_DAY = 3;
    /** The ground floor's level, once it's been found in the world. */
    private static int floor = Integer.MIN_VALUE;
    /** The chalk on the wall: its own, so the zones' tidying leaves it, and tidied here instead once it's done with. */
    private static final String TAG = "kokuhaku_hospital_scene";
    private static final List<Entity> chalked = new ArrayList<>();
    private static int checks = 0;

    HospitalGrounds() {
        super("old hospital");
    }

    @Override
    boolean holds(ServerPlayerEntity p, Visit v) {
        double x = p.getX(), z = p.getZ();
        if (x < FX0 || x > FX1 + 1 || z < FZ0 || z > FZ1 + 1) return false;
        if (++checks % 30 == 0) tidy(p);
        return true;
    }

    /** Chalk left from before a Continue, or whose find has gone, comes off the wall. */
    private static void tidy(ServerPlayerEntity p) {
        chalked.removeIf(Entity::isRemoved);
        for (Entity e : p.getServerWorld().getOtherEntities(null, p.getBoundingBox().expand(96), e -> e.getCommandTags().contains(TAG))) {
            if (!chalked.contains(e)) e.discard();
        }
    }

    private static boolean indoors(ServerPlayerEntity p) {
        return p.getX() > X0 && p.getX() < X1 && p.getZ() > Z0 && p.getZ() < Z1;
    }

    /** The ground floor's level: the corridor's tiles, found by looking down the middle of the lobby. */
    private static int floor(ServerWorld world) {
        if (floor != Integer.MIN_VALUE) return floor;
        for (int y = world.getBottomY() + 1; y < 120; y++) {
            BlockState s = world.getBlockState(new BlockPos(-1062, y, 85));
            if (s.isOf(Blocks.WHITE_TERRACOTTA) || s.isOf(Blocks.LIGHT_GRAY_TERRACOTTA) || s.isOf(Blocks.CRACKED_STONE_BRICKS)) {
                floor = y;
                return y;
            }
        }
        return Integer.MIN_VALUE;
    }

    @Override
    void events(Ctx c, List<Event> out) {
        boolean in = indoors(c.p());
        out.add(new Event("door", 3, HospitalGrounds::door));
        if (in) out.add(new Event("drip", 2, HospitalGrounds::drip));
        if (in && c.dark()) out.add(new Event("above", 2, HospitalGrounds::above));
        if (in && !c.seen(FLOWER) && !c.s().devoted) out.add(new Event("flower", 2, HospitalGrounds::flower));
        if (in && c.dark() && !c.seen(CHALK) && !c.s().devoted) out.add(new Event("chalk", 2, HospitalGrounds::chalk));
        if (in && c.s().day >= PHONE_FROM_DAY && (c.s().zonesSeen & CALLED) == 0 && !c.s().devoted) out.add(new Event("phone", 1, HospitalGrounds::phone));
    }

    @Override
    BlockPos devSpot(ServerWorld world) {
        int g = floor(world);
        return new BlockPos(-1062, g == Integer.MIN_VALUE ? Zones.ground(world, -1062, 100) : g + 1, 88);
    }

    // ------------------------------------------------------------------ what happens

    private static void door(Ctx c) {
        ServerPlayerEntity p = c.p();
        Vec3d at = Zones.around(p, 14, 90 + Zones.RANDOM.nextInt(180)).add(0, Zones.RANDOM.nextInt(3) * STOREY, 0);
        Zones.sound(c.world(), at, SoundEvents.BLOCK_WOODEN_DOOR_CLOSE, 0.6f, 0.7f);
        RunManager.later(20, () -> Zones.murmur(p, Zones.pick(
                "Somewhere in the building a door swings shut. A draught, probably.",
                "A door, upstairs, closing. Quite gently.",
                "Somewhere along the corridor a door bangs, and then it's quiet again.")));
    }

    private static void drip(Ctx c) {
        ServerPlayerEntity p = c.p();
        Zones.sound(c.world(), p.getPos().add(0, 2, 0), SoundEvents.BLOCK_POINTED_DRIPSTONE_DRIP_WATER, 0.6f, 0.9f);
        RunManager.later(30, () -> Zones.murmur(p, Zones.pick(
                "Water dripping somewhere, steadily, into something.",
                "A sheet of paper skitters along the floor in the draught and stops against your shoe.",
                "The light at the end of the corridor ticks, and doesn't come on.")));
    }

    /** Someone crossing the floor over your head. Then stopping, right over you. */
    private static void above(Ctx c) {
        ServerPlayerEntity p = c.p();
        ServerWorld world = c.world();
        for (int i = 0; i < 6; i++) {
            int step = i;
            RunManager.later(i * 9, () -> Zones.sound(world, p.getPos().add(4 - step * 0.8, STOREY, 0), SoundEvents.BLOCK_STONE_STEP, 0.5f, 1.1f));
        }
        RunManager.later(80, () -> Zones.murmur(p, "Footsteps on the floor above, light ones, crossing the room. They stop right over your head."));
    }

    /** A flower on the pillow of a bed in one of the wards: fresh, the dew still on it. */
    private static void flower(Ctx c) {
        ServerWorld world = c.world();
        int g = floor(world);
        if (g == Integer.MIN_VALUE) return;
        // The first bed on the first floor up, whichever's still there.
        BlockPos bed = null;
        for (int k = 1; k <= 2 && bed == null; k++) {
            int y = g + k * STOREY + 1;
            for (int x = X0 + 1; x < X1 && bed == null; x++) {
                for (int z : new int[]{Z0 + 1, Z1 - 1}) {
                    BlockPos at = new BlockPos(x, y, z);
                    if (world.getBlockState(at).getBlock() instanceof BedBlock) {
                        bed = at;
                        break;
                    }
                }
            }
        }
        if (bed == null) return;
        // Not where you are: it's been there a while, for when you came.
        if (c.p().squaredDistanceTo(Vec3d.ofCenter(bed)) < 6 * 6) return;
        List<Entity> props = new ArrayList<>();
        props.add(Zones.prop(world, new Vec3d(bed.getX() + 0.5, bed.getY() + 0.57, bed.getZ() + 0.5), "minecraft:poppy", 0.45f, true, Zones.RANDOM.nextFloat() * 360));
        Zones.leaveFind(c, bed, 2.6, FLOWER, props, (q, s) -> Talk.say(q, "A bed in the ward",
                "The mattress is grey with damp and the frame's rusted through in places. On the pillow, laid neatly in the middle, there's a flower: a red one, fresh-cut, the stem still green. The way you'd leave one for somebody who's ill.",
                Talk.option("Take it.", r -> {
                    Shadow.saw(s, "She left a fresh flower on a bed in the old hospital, on the pillow, for you to find.");
                    Zones.keep(r, s, "A red flower, fresh-cut, left on the pillow of a rotten bed in the old hospital.", false);
                    RunManager.later(60, () -> Zones.murmur(r, "There's a dent in the pillow under where it lay. As if someone's been lying here, waiting."));
                }),
                Talk.leave("Leave it where it is.")));
        Kokuhaku.LOG.info("Old hospital: a flower on a bed at {}", bed.toShortString());
    }

    /**
     * Your name in chalk on the top floor's corridor wall, over and over, at about shoulder height. The dust under it
     * is still on the floor.
     */
    private static void chalk(Ctx c) {
        ServerPlayerEntity p = c.p();
        ServerWorld world = c.world();
        int g = floor(world);
        if (g == Integer.MIN_VALUE) return;
        int top = g + STOREY * 2;
        // Only from below: it's written while you're on another floor.
        if (p.getY() > top - 1) return;
        String name = p.getGameProfile().getName();
        Vec3d wall = new Vec3d(-1057.5, top + 2.4, 84.02);
        List<Entity> props = new ArrayList<>();
        for (int line = 0; line < 3; line++) {
            Entity written = EntityType.TEXT_DISPLAY.create(world);
            if (written == null) continue;
            try {
                String text = line == 1 ? name + "  " + name + "  " + name : name + "  " + name;
                String json = Text.Serializer.toJson(Text.literal(text).styled(s -> s.withColor(0xF2F0EA))).replace("\\", "\\\\").replace("'", "\\'");
                written.readNbt(StringNbtReader.parse("{text:'" + json + "',alignment:\"center\",background:0,see_through:0b,shadow:0b,text_opacity:-50b,"
                        + "transformation:{left_rotation:[0f,0f,0f,1f],right_rotation:[0f,0f,0f,1f],translation:[0f,0f,0f],scale:[0.6f,0.6f,0.6f]}}"));
                written.refreshPositionAndAngles(wall.x + (line - 1) * 0.6, wall.y - line * 0.42, wall.z, 0f, 0f);
                written.addCommandTag(TAG);
                world.spawnEntity(written);
                props.add(written);
                chalked.add(written);
            } catch (com.mojang.brigadier.exceptions.CommandSyntaxException ex) {
                Kokuhaku.LOG.warn("Old hospital: bad chalk text");
            }
        }
        props.add(Zones.prop(world, new Vec3d(-1057.3, top + 1.0, 84.4), "minecraft:bone_meal", 0.3f, true, 20f));
        Zones.sound(world, p.getPos().add(0, STOREY, 0), SoundEvents.BLOCK_GRAVEL_STEP, 0.3f, 1.6f);
        RunManager.later(20, () -> Zones.murmur(p, "Upstairs, a small scraping sound. Then again, and again. It stops."));
        Zones.leaveFind(c, BlockPos.ofFloored(-1057.5, top + 1, 85.5), 3.0, CHALK, props, (q, s) -> Talk.say(q, "The top floor corridor",
                "On the wall, in chalk, at about shoulder height: your name. Again under it, and again, the letters getting smaller and closer together. There's chalk dust on the floor underneath, and nobody's walked in it.",
                Talk.option("Rub it out.", r -> {
                    Shadow.saw(s, "She wrote your name over and over in chalk on the wall of the old hospital's top floor while you were downstairs.");
                    Zones.keep(r, s, "Your name, chalked over and over on the wall of the old hospital's top floor, while you were downstairs.", false);
                    RunManager.later(60, () -> Zones.murmur(r, "The chalk smears, but it won't come off. It's been gone over more than once."));
                }),
                Talk.leave("Go back down.")));
    }

    /** Once, standing inside, your phone. */
    private static void phone(Ctx c) {
        ServerPlayerEntity p = c.p();
        RunState s = c.s();
        s.zonesSeen |= CALLED;
        s.markDirty();
        Phone.fromHer(p.getServer(), s, Zones.pick("are you feeling all right?", "you shouldn't be in there on your own", "visiting hours are over"));
        Kokuhaku.LOG.info("Old hospital: a text for {}", p.getGameProfile().getName());
    }
}
