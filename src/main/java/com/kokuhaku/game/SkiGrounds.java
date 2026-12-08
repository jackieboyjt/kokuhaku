package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.entity.StudentEntity;
import com.kokuhaku.game.Zones.Ctx;
import com.kokuhaku.game.Zones.Event;
import com.kokuhaku.game.Zones.Visit;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.SnowBlock;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.nbt.StringNbtReader;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Heightmap;

import java.util.ArrayList;
import java.util.List;

/**
 * The ski ground at the foot of Mt. Chinetsu, and the run down it. Nobody else has been up all week; there's nobody
 * at the lift, the inn's lamps are lit for no one, the bath steams to itself. Mostly nothing happens. Now and then:
 * footprints in the fresh snow that come out of the trees and stop just behind you; someone waiting where you get
 * on the lift, under the lamp, though it isn't running; a chair overhead still swinging as if someone's just got
 * off; something getting out of the bath behind the screen. Once a run, after dark, your name in the frost on the
 * ticket window, written from inside. And now and then, riding up, there's someone waiting at the top.
 */
final class SkiGrounds extends Zones.Zone {
    /** Kept in RunState.zonesSeen with the other places' finds; up high, out of their way. */
    static final int FROST = 1 << 20;
    private static final String TAG = "kokuhaku_ski_scene";
    private static final double PRINT_STRIDE = 0.78, PRINT_APART = 0.17;
    private static final int PRINTS_LAST = 20 * 90, TOP_FROM_DAY = 3, TOP_ONE_IN = 4;

    private record Mark(Entity e, int until) {
    }

    private static final List<Mark> marks = new ArrayList<>();
    private static StudentEntity waiting = null;
    private static int ticks = 0;

    SkiGrounds() {
        super("ski ground");
    }

    static void clear() {
        marks.forEach(m -> m.e().discard());
        marks.clear();
        if (waiting != null) waiting.discard();
        waiting = null;
    }

    private static boolean atBase(double x, double z) {
        return x >= SkiResort.PAD_WEST - 6 && x <= SkiResort.PAD_EAST + 6 && z >= SkiResort.PAD_NORTH - 6 && z <= SkiResort.PAD_SOUTH + 4;
    }

    @Override
    boolean holds(ServerPlayerEntity p, Visit v) {
        if (!SkiSlope.mountains()) return false;
        double x = p.getX(), z = p.getZ();
        if (atBase(x, z)) return p.getY() < SkiResort.FLOOR + 12;
        if (x < -480 || x > -255 || z < -640 || z > -300) return false;
        return SkiPiste.fromLine(x, z) < SkiPiste.HALF + SkiPiste.BLEND + 6;
    }

    @Override
    void events(Ctx c, List<Event> out) {
        boolean base = atBase(c.p().getX(), c.p().getZ());
        if (c.dark()) out.add(new Event("prints", 4, SkiGrounds::prints));
        out.add(new Event("chair", 3, SkiGrounds::chair));
        if (base && c.dark()) out.add(new Event("queue", 2, SkiGrounds::queue));
        if (base && c.dark() && c.p().squaredDistanceTo(-509.5, SkiResort.FLOOR, -320.5) < 30 * 30) out.add(new Event("bath", 3, SkiGrounds::bath));
        if (base && c.night() && !c.seen(FROST) && !c.s().devoted) out.add(new Event("frost", 3, SkiGrounds::frost));
    }

    @Override
    BlockPos devSpot(ServerWorld world) {
        return new BlockPos(-452, SkiResort.FLOOR, -306);
    }

    @Override
    int devMinute() {
        return 20 * 60;
    }

    // ------------------------------------------------------------------ what happens

    /** Where the top of the snow is, to the eighth of a block. */
    private static double snowTop(ServerWorld world, double x, double z) {
        int y = SkiResort.ground(world, x, z, Heightmap.Type.WORLD_SURFACE) - 1;
        BlockState s = world.getBlockState(BlockPos.ofFloored(x, y, z));
        if (s.isOf(Blocks.SNOW)) return y + s.get(SnowBlock.LAYERS) / 8.0;
        return y + 1;
    }

    private static Entity print(ServerWorld world, Vec3d at, float yaw) {
        Entity e = EntityType.BLOCK_DISPLAY.create(world);
        if (e == null) return null;
        try {
            e.readNbt(StringNbtReader.parse("{block_state:{Name:\"minecraft:light_gray_concrete_powder\"},view_range:0.6f,transformation:{left_rotation:[0f,0f,0f,1f],right_rotation:[0f,0f,0f,1f],"
                    + "translation:[-0.11f,-0.012f,-0.17f],scale:[0.22f,0.025f,0.34f]}}"));
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException ex) {
            return null;
        }
        e.refreshPositionAndAngles(at.x, at.y, at.z, yaw, 0f);
        e.addCommandTag(TAG);
        world.spawnEntity(e);
        marks.add(new Mark(e, ticks + PRINTS_LAST));
        return e;
    }

    /**
     * Small footprints pressed into the fresh snow, coming out of the trees behind you, one in front of the other,
     * right up to where you're standing. They stop a step behind you. None going back.
     */
    private static void prints(Ctx c) {
        ServerPlayerEntity p = c.p();
        ServerWorld world = c.world();
        Vec3d end = Zones.around(p, 2.2, 180 + Zones.RANDOM.nextInt(40) - 20);
        Vec3d from = Zones.around(p, 20 + Zones.RANDOM.nextInt(6), 180 + Zones.RANDOM.nextInt(70) - 35);
        Vec3d d = new Vec3d(end.x - from.x, 0, end.z - from.z);
        double length = d.length();
        if (length < 8) return;
        Vec3d step = d.normalize(), side = new Vec3d(-step.z, 0, step.x);
        float yaw = (float) Math.toDegrees(Math.atan2(-step.x, step.z));
        int n = 0;
        for (double t = 0; t < length; t += PRINT_STRIDE, n++) {
            Vec3d at = from.add(step.multiply(t)).add(side.multiply(n % 2 == 0 ? PRINT_APART : -PRINT_APART));
            print(world, new Vec3d(at.x, snowTop(world, at.x, at.z), at.z), yaw);
        }
        Zones.sound(world, end, SoundEvents.BLOCK_SNOW_STEP, 0.5f, 0.8f);
        RunManager.later(40, () -> Zones.murmur(p, "Crunch. Just behind you, in the snow. Then nothing."));
        Shadow.saw(c.s(), "At the ski ground after dark she walked out of the trees in your footprints, and stood right behind you.");
        Kokuhaku.LOG.info("Ski ground: {} footprints up behind {}", n, p.getGameProfile().getName());
    }

    /** One of the chairs overhead, still swinging. */
    private static void chair(Ctx c) {
        ServerPlayerEntity p = c.p();
        Zones.sound(c.world(), p.getPos().add(0, 8, 0), SoundEvents.BLOCK_CHAIN_STEP, 0.7f, 0.5f);
        RunManager.later(25, () -> Zones.murmur(p, Zones.pick(
                "Up on the lift, one of the chairs is swinging on its own, the way they do when somebody's just got off. The lift isn't running.",
                "The lift cable creaks overhead, though nothing's moving on it.",
                "A chair comes down out of the dark on the cable, quite slowly, and stops above you. The lift's switched off.")));
    }

    /** Someone in the queue for the lift, under the lamp at the loading point. */
    private static void queue(Ctx c) {
        Vec3d bottom = SkiResort.LIFT_BOTTOM, top = SkiResort.LIFT_TOP;
        Vec3d dir = new Vec3d(top.x - bottom.x, 0, top.z - bottom.z).normalize();
        Vec3d at = bottom.subtract(dir.multiply(1.5));
        if (c.p().squaredDistanceTo(at) < 16 * 16) return;
        if (Zones.figure(c, new Vec3d(at.x, SkiResort.onTheSnow(c.world(), at.x, at.z).getY(), at.z), Zones.FACING,
                "She waited at the bottom of the ski lift after dark, where you'd get on, and watched you.")) {
            Zones.murmur(c.p(), "Somebody's waiting at the bottom of the lift, under the lamp. The lift isn't running.");
        }
    }

    /** Behind the bamboo screen, the slop of water: someone getting out. */
    private static void bath(Ctx c) {
        ServerWorld world = c.world();
        Vec3d at = new Vec3d(-512.5, SkiResort.FLOOR, -322.5);
        Zones.sound(world, at, SoundEvents.ENTITY_PLAYER_SPLASH, 0.6f, 0.8f);
        RunManager.later(18, () -> Zones.sound(world, at.add(2, 0, 1), SoundEvents.BLOCK_STONE_STEP, 0.5f, 0.9f));
        RunManager.later(30, () -> Zones.murmur(c.p(), "Behind the screen, someone gets out of the bath: water running off, a wet foot on the stones. Then just the steam."));
    }

    /**
     * Your name in the frost on the ticket window, written with a fingertip from inside the booth, so it reads
     * backwards. The booth's locked; it's been shut for hours.
     */
    private static void frost(Ctx c) {
        ServerPlayerEntity p = c.p();
        ServerWorld world = c.world();
        String name = p.getGameProfile().getName();
        Vec3d glass = new Vec3d(-445.5, SkiResort.FLOOR + 1.25, -315.44);
        Entity written = EntityType.TEXT_DISPLAY.create(world);
        List<Entity> props = new ArrayList<>();
        if (written != null) {
            try {
                String json = Text.Serializer.toJson(Text.literal(name).styled(s -> s.withColor(0xE8F2FF))).replace("\\", "\\\\").replace("'", "\\'");
                written.readNbt(StringNbtReader.parse("{text:'" + json + "',background:0,see_through:0b,shadow:0b,brightness:{sky:13,block:13},text_opacity:-80b,"
                        + "transformation:{left_rotation:[0f,0f,0f,1f],right_rotation:[0f,0f,0f,1f],translation:[0f,0f,0f],scale:[-0.5f,0.5f,0.5f]}}"));
                written.refreshPositionAndAngles(glass.x, glass.y, glass.z, 0f, 0f);
                written.addCommandTag(TAG);
                world.spawnEntity(written);
                props.add(written);
            } catch (com.mojang.brigadier.exceptions.CommandSyntaxException ex) {
                Kokuhaku.LOG.warn("Ski ground: bad frost text");
            }
        }
        Zones.murmur(p, "The ticket booth's window has frosted over. There's something on it.");
        Zones.leaveFind(c, BlockPos.ofFloored(-445.5, SkiResort.FLOOR, -314.5), 2.4, FROST, props, (q, s) -> Talk.say(q, "The ticket window",
                "Frost has come up all over the glass, and in it, written with a fingertip in careful letters: " + name + ". It's backwards. It was written from inside. The booth's padlocked, and it's dark in there.",
                Talk.option("Wipe it off.", r -> {
                    Shadow.saw(s, "She waited in the ski ground's ticket booth after dark and wrote your name in the frost on the inside of the glass.");
                    Zones.keep(r, s, "Your name, written backwards in the frost on the ski ground's ticket window, from inside the locked booth.", false);
                    RunManager.later(60, () -> Zones.murmur(r, "Your hand comes away wet. Under where your name was, the glass is fogged with breath. From the inside. Still warm."));
                }),
                Talk.leave("Back away from it.")));
    }

    // ------------------------------------------------------------------ on the lift

    /**
     * Now and then, riding up, there's someone standing at the top of the lift where you'll get off, watching you
     * come. When you get there, there's nobody: just where they stood, in the snow. Returns whether she's there.
     */
    static boolean ride(ServerPlayerEntity p, RunState s, int rideTicks) {
        Vec3d deck = SkiLift.topDeck();
        if (deck == null || s.day < TOP_FROM_DAY || s.devoted || Living.active(s) || s.mystery().yanderes.isEmpty() || Zones.RANDOM.nextInt(TOP_ONE_IN) != 0) return false;
        ServerWorld world = p.getServerWorld();
        StudentEntity her = Kokuhaku.STUDENT.create(world);
        if (her == null) return false;
        Vec3d bottom = SkiResort.LIFT_BOTTOM;
        float facing = (float) (Math.toDegrees(Math.atan2(bottom.z - deck.z, bottom.x - deck.x)) - 90);
        her.refreshPositionAndAngles(deck.x, deck.y, deck.z, facing, 0f);
        her.setBodyYaw(facing);
        her.setHeadYaw(facing);
        her.setSkin(s.freeYandere());
        her.setPeek(StudentEntity.SILHOUETTE);
        her.setAiDisabled(true);
        her.addCommandTag(TAG);
        world.spawnEntity(her);
        if (waiting != null) waiting.discard();
        waiting = her;
        Shadow.saw(s, "You rode the chairlift up Mt. Chinetsu. She was standing at the top, where you'd get off, watching you come.");
        RunManager.later(rideTicks * 2 / 3, () -> RunManager.tell(p, "", "There's someone at the top of the lift. Standing where you'll get off. Watching you come up."));
        RunManager.later(rideTicks - 10, () -> {
            if (waiting == her) waiting = null;
            her.discard();
        });
        RunManager.later(rideTicks + 50, () -> Zones.murmur(p, "Nobody at the top. Only two footprints in the snow where someone stood, and no others, coming or going."));
        Kokuhaku.LOG.info("Ski ground: someone at the top of the lift for {}", p.getGameProfile().getName());
        return true;
    }

    /** Footprints fade out of the snow after a while, and anything left from before a Continue is tidied away. */
    static void tick(ServerWorld world, List<ServerPlayerEntity> players) {
        ticks += 20;
        marks.removeIf(m -> {
            if (ticks < m.until() && !m.e().isRemoved()) return false;
            m.e().discard();
            return true;
        });
        if (ticks % 400 != 0) return;
        for (ServerPlayerEntity p : players) {
            Box box = p.getBoundingBox().expand(80);
            for (Entity e : world.getOtherEntities(null, box, e -> e.getCommandTags().contains(TAG))) {
                boolean ours = e == waiting || marks.stream().anyMatch(m -> m.e() == e);
                if (!ours && !Zones.placed(FROST)) e.discard();
            }
        }
    }
}
