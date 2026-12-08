package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.entity.StudentEntity;
import com.kokuhaku.game.Zones.Ctx;
import com.kokuhaku.game.Zones.Event;
import com.kokuhaku.game.Zones.Visit;
import com.kokuhaku.net.Net;
import com.kokuhaku.world.town.Town;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.SnowBlock;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.nbt.StringNbtReader;
import net.minecraft.particle.ParticleTypes;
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
 * off; someone standing in the bath behind the screen, and then the splash of her getting out. Once a run, after
 * dark, your name in the frost on the ticket window, written from inside. And now and then, riding up, there's
 * someone waiting at the top.
 */
final class SkiGrounds extends Zones.Zone {
    /** Kept in RunState.zonesSeen with the other places' finds; up high, out of their way. */
    static final int FROST = 1 << 20;
    private static final String TAG = "kokuhaku_ski_scene";
    private static final double PRINT_STRIDE = 0.78, PRINT_APART = 0.17, PRINTS_STOP = 2.2;
    /** How long a print lies, how often the next one comes, and how many she'll make before she stops. */
    private static final int PRINTS_LAST = 20 * 90, PRINT_EVERY = 7, PRINTS_MOST = 70, TOP_FROM_DAY = 3, TOP_ONE_IN = 4;
    /** From how far off she can be made out at the top of the lift. */
    private static final double TOP_SEEN_FROM = 55;
    /** Where the bath is, and where she stands in it, at the far end in the steam. */
    private static final Vec3d BATH = new Vec3d(-509.5, SkiResort.FLOOR, -320.5), IN_THE_BATH = new Vec3d(-515.5, SkiResort.FLOOR - 0.4, -320.5), BY_THE_BATH = new Vec3d(-516.6, 0, -320.5);

    private record Mark(Entity e, int until) {
    }

    private static final List<Mark> marks = new ArrayList<>();
    private static StudentEntity waiting = null;
    private static int ticks = 0;
    /** Prints on their way up to someone now: only ever one set at a time. */
    private static boolean walking = false;
    /** Developer testing only: she's at the top of the lift every time. */
    private static boolean alwaysAtTop = false;

    SkiGrounds() {
        super("ski ground");
    }

    static void clear() {
        marks.forEach(m -> m.e().discard());
        marks.clear();
        if (waiting != null) waiting.discard();
        waiting = null;
        walking = false;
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
        if (c.dark() && !walking) out.add(new Event("prints", 4, SkiGrounds::prints));
        out.add(new Event("chair", 3, SkiGrounds::chair));
        if (base && c.dark()) out.add(new Event("queue", 2, SkiGrounds::queue));
        if (base && c.dark() && c.p().squaredDistanceTo(BATH) < 30 * 30) out.add(new Event("bath", 3, SkiGrounds::bath));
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
     * Small footprints pressing into the fresh snow, one after another, coming out of the trees behind you at a
     * walk, with the crunch of each. Nobody making them. They keep coming after you if you walk on, and stop a step
     * behind wherever you've stopped. None going back.
     */
    private static void prints(Ctx c) {
        ServerPlayerEntity p = c.p();
        Vec3d from = Zones.around(p, 20 + Zones.RANDOM.nextInt(6), 180 + Zones.RANDOM.nextInt(70) - 35);
        if (from.distanceTo(p.getPos()) < 10) return;
        walking = true;
        Kokuhaku.LOG.info("Ski ground: footprints coming up behind {} from {} {}", p.getGameProfile().getName(), (int) from.x, (int) from.z);
        step(p, c.s(), c.world(), new Vec3d(from.x, 0, from.z), 0);
    }

    private static void step(ServerPlayerEntity p, RunState s, ServerWorld world, Vec3d at, int n) {
        if (!walking) return;
        Vec3d you = new Vec3d(p.getX(), 0, p.getZ());
        Vec3d toYou = you.subtract(at);
        double far = toYou.length();
        // Gone indoors, gone off up the lift, gone too far: the prints just stop where they are.
        if (p.isRemoved() || p.getServerWorld() != world || far > 45 || n >= PRINTS_MOST || RunManager.inScene(p)) {
            walking = false;
            return;
        }
        if (far <= PRINTS_STOP + PRINT_STRIDE * 0.5) {
            walking = false;
            Zones.sound(world, new Vec3d(at.x, p.getY(), at.z), SoundEvents.BLOCK_SNOW_STEP, 0.6f, 0.8f);
            RunManager.later(30, () -> Zones.murmur(p, "Crunch. Just behind you, in the snow. Then nothing."));
            Shadow.saw(s, "At the ski ground after dark she walked out of the trees in your footprints, and stood right behind you.");
            Kokuhaku.LOG.info("Ski ground: {} footprints up behind {}", n, p.getGameProfile().getName());
            return;
        }
        Vec3d dir = toYou.normalize(), side = new Vec3d(-dir.z, 0, dir.x);
        Vec3d next = at.add(dir.multiply(Math.min(PRINT_STRIDE, far - PRINTS_STOP)));
        Vec3d foot = next.add(side.multiply(n % 2 == 0 ? PRINT_APART : -PRINT_APART));
        float yaw = (float) Math.toDegrees(Math.atan2(-dir.x, dir.z));
        double y = snowTop(world, foot.x, foot.z);
        print(world, new Vec3d(foot.x, y, foot.z), yaw);
        // Each one heard, if you're near enough to: soft, and getting closer.
        if (far < 24) Zones.sound(world, new Vec3d(foot.x, y, foot.z), SoundEvents.BLOCK_SNOW_STEP, 0.35f, 0.9f + Zones.RANDOM.nextFloat() * 0.1f);
        RunManager.later(PRINT_EVERY, () -> step(p, s, world, next, n + 1));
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

    /**
     * Behind the bamboo screen, in the steam, someone standing in the water. Then the slop of it as she gets out, a
     * wet foot on the stones, and the steam closing over where she was.
     */
    private static void bath(Ctx c) {
        bath(c, Zones.RANDOM.nextInt(3) != 0);
    }

    private static void bath(Ctx c, boolean seen) {
        ServerWorld world = c.world();
        ServerPlayerEntity p = c.p();
        StudentEntity her = !seen || c.s().mystery().yanderes.isEmpty() ? null : Kokuhaku.STUDENT.create(world);
        if (her != null) {
            // Stood on the rocks at the far edge, in the steam, just out of the water.
            float facing = (float) (Math.toDegrees(Math.atan2(p.getZ() - BY_THE_BATH.z, p.getX() - BY_THE_BATH.x)) - 90);
            double y = SkiResort.onTheSnow(world, BY_THE_BATH.x, BY_THE_BATH.z).getY();
            her.refreshPositionAndAngles(BY_THE_BATH.x, y, BY_THE_BATH.z, facing, 0f);
            her.setBodyYaw(facing);
            her.setHeadYaw(facing);
            her.setSkin(c.s().freeYandere());
            her.setPeek(StudentEntity.SILHOUETTE);
            her.setAiDisabled(true);
            her.setNoGravity(true);
            her.addCommandTag(TAG);
            world.spawnEntity(her);
            marks.add(new Mark(her, ticks + 60));
            Shadow.saw(c.s(), "She stood at the far side of the ski ground's outdoor bath after dark, in the steam, and watched you.");
        }
        int out = her != null ? 50 : 0;
        RunManager.later(out, () -> {
            if (her != null) her.discard();
            Zones.sound(world, IN_THE_BATH, SoundEvents.ENTITY_PLAYER_SPLASH, 0.7f, 0.8f);
            world.spawnParticles(ParticleTypes.SPLASH, IN_THE_BATH.x, SkiResort.FLOOR + 0.1, IN_THE_BATH.z, 40, 0.6, 0.1, 0.6, 0.2);
            world.spawnParticles(ParticleTypes.CLOUD, IN_THE_BATH.x, SkiResort.FLOOR + 0.4, IN_THE_BATH.z, 14, 0.8, 0.3, 0.8, 0.02);
        });
        RunManager.later(out + 16, () -> Zones.sound(world, IN_THE_BATH.add(2, 1, 1), SoundEvents.BLOCK_STONE_STEP, 0.5f, 0.9f));
        RunManager.later(out + 26, () -> Zones.sound(world, IN_THE_BATH.add(3, 1, 2), SoundEvents.BLOCK_STONE_STEP, 0.4f, 0.9f));
        RunManager.later(out + 30, () -> Zones.murmur(p, her != null
                ? "Someone was standing at the far side of the bath, in the steam. Now there's water slopping over the stones, a wet foot, and just the steam."
                : "Behind the screen, someone gets out of the bath: water running off, a wet foot on the stones. Then just the steam."));
    }

    /**
     * Your name in the frost on the ticket window, written with a fingertip from inside the booth, so it reads
     * backwards. The booth's locked; it's been shut for hours.
     */
    private static void frost(Ctx c) {
        ServerPlayerEntity p = c.p();
        ServerWorld world = c.world();
        String name = p.getGameProfile().getName();
        List<Entity> props = new ArrayList<>();
        // The frost itself, grown over the outside of the pane; the letters wiped clear through it from inside, so
        // they show dark, and backwards.
        props.add(display(world, EntityType.BLOCK_DISPLAY, new Vec3d(-445.5, SkiResort.FLOOR + 1, -315.42), "{block_state:{Name:\"minecraft:white_stained_glass\"},view_range:0.5f,brightness:{sky:11,block:11},"
                + "transformation:{left_rotation:[0f,0f,0f,1f],right_rotation:[0f,0f,0f,1f],translation:[-0.47f,0.04f,0f],scale:[0.94f,0.92f,0.012f]}}"));
        String json = Text.Serializer.toJson(Text.literal(name).styled(st -> st.withColor(0x2C3A4A))).replace("\\", "\\\\").replace("'", "\\'");
        float scale = Math.min(0.55f, 0.85f / Math.max(1, name.length() * 0.2f));
        props.add(display(world, EntityType.TEXT_DISPLAY, new Vec3d(-445.5, SkiResort.FLOOR + 1.36, -315.4), "{text:'" + json + "',background:0,see_through:0b,shadow:0b,brightness:{sky:12,block:12},"
                + "transformation:{left_rotation:[0f,0f,0f,1f],right_rotation:[0f,0f,0f,1f],translation:[0f,0f,0f],scale:[" + (-scale) + "f," + scale + "f," + scale + "f]}}"));
        props.removeIf(e -> e == null);
        Zones.murmur(p, "The ticket booth's window has frosted over. There's something on it.");
        Zones.leaveFind(c, BlockPos.ofFloored(-445.5, SkiResort.FLOOR, -314.5), 2.4, FROST, props, (q, s) -> Talk.say(q, "The ticket window",
                "Frost has come up all over the glass, and in it, written with a fingertip in careful letters: " + name + ". It's backwards. It was written from inside. The booth's padlocked, and there's nobody in there.",
                Talk.option("Wipe it off.", r -> {
                    Shadow.saw(s, "She waited in the ski ground's ticket booth after dark and wrote your name in the frost on the inside of the glass.");
                    Zones.keep(r, s, "Your name, written backwards in the frost on the ski ground's ticket window, from inside the locked booth.", false);
                    RunManager.later(60, () -> Zones.murmur(r, "Your hand comes away wet. Under where your name was, the glass is fogged with breath. From the inside. Still warm."));
                }),
                Talk.leave("Back away from it.")));
    }

    private static Entity display(ServerWorld world, EntityType<?> type, Vec3d at, String nbt) {
        Entity e = type.create(world);
        if (e == null) return null;
        try {
            e.readNbt(StringNbtReader.parse(nbt));
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException ex) {
            Kokuhaku.LOG.warn("Ski ground: bad display {}", nbt);
            return null;
        }
        e.refreshPositionAndAngles(at.x, at.y, at.z, 0f, 0f);
        e.addCommandTag(TAG);
        world.spawnEntity(e);
        return e;
    }

    /** Your name's on the window and you haven't been to look: the booth doesn't ask you anything till you have. */
    static boolean frostWaiting(RunState s) {
        return Zones.placed(FROST) && (s.zonesSeen & FROST) == 0;
    }

    // ------------------------------------------------------------------ on the lift

    /**
     * Now and then, riding up, there's someone standing at the top of the lift where you'll get off, watching you
     * come. When you get there, there's nobody: just where they stood, in the snow. Returns whether she's there.
     */
    static boolean ride(ServerPlayerEntity p, RunState s, int rideTicks) {
        Vec3d deck = SkiLift.topDeck();
        if (deck == null || s.devoted || Living.active(s) || s.mystery().yanderes.isEmpty()) return false;
        if (!alwaysAtTop && (s.day < TOP_FROM_DAY || Zones.RANDOM.nextInt(TOP_ONE_IN) != 0)) return false;
        ServerWorld world = p.getServerWorld();
        StudentEntity her = Kokuhaku.STUDENT.create(world);
        if (her == null) return false;
        Vec3d bottom = SkiResort.LIFT_BOTTOM;
        float facing = (float) (Math.toDegrees(Math.atan2(bottom.z - deck.z, bottom.x - deck.x)) - 90);
        double y = snowTop(world, deck.x, deck.z);
        her.refreshPositionAndAngles(deck.x, y, deck.z, facing, 0f);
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
        // Said once she's near enough to make out: the last fifty-odd blocks of the ride.
        List<Vec3d> line = SkiLift.line();
        double length = 0;
        for (int i = 1; i < line.size(); i++) length += line.get(i).distanceTo(line.get(i - 1));
        int seen = (int) (rideTicks * Math.max(0.5, 1 - TOP_SEEN_FROM / Math.max(1, length)));
        RunManager.later(seen, () -> RunManager.tell(p, "", "There's someone at the top of the lift. Standing where you'll get off. Watching you come up."));
        // Gone once the view's gone dark for getting off, and only where she stood left behind.
        RunManager.later(rideTicks + 12, () -> {
            if (waiting == her) waiting = null;
            her.discard();
            Vec3d d = new Vec3d(bottom.x - deck.x, 0, bottom.z - deck.z).normalize(), side = new Vec3d(-d.z, 0, d.x);
            float yaw = (float) Math.toDegrees(Math.atan2(-d.x, d.z));
            for (int k : new int[]{-1, 1}) {
                Vec3d foot = new Vec3d(deck.x, 0, deck.z).add(side.multiply(0.13 * k));
                print(world, new Vec3d(foot.x, snowTop(world, foot.x, foot.z), foot.z), yaw);
            }
        });
        RunManager.later(rideTicks + 50, () -> Zones.murmur(p, "Nobody at the top. Only two footprints in the snow where someone stood, and no others, coming or going."));
        Kokuhaku.LOG.info("Ski ground: someone at the top of the lift for {} (seen from tick {} of {})", p.getGameProfile().getName(), seen, rideTicks);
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

    // ------------------------------------------------------------------ developer testing

    private static void shot(ServerPlayerEntity p) {
        ServerPlayNetworking.send(p, Net.SHOT, PacketByteBufs.empty());
    }

    private static void stand(ServerPlayerEntity p, double x, double z, float yaw, float pitch) {
        ServerWorld world = p.getServerWorld();
        p.teleport(world, x, snowTop(world, x, z), z, yaw, pitch);
    }

    /**
     * Developer testing only (KOKUHAKU_STAGE=skinight): every one of the ski ground's night scenes in turn, set up
     * where it can be seen and photographed, then a ride up the lift with her waiting at the top.
     */
    static void dev(ServerPlayerEntity p, RunState s, Town town) {
        ServerWorld world = p.getServerWorld();
        s.day = 5;
        s.scenarioDay = s.day;
        s.minute = 21 * 60 + 30;
        s.zonesSeen &= ~FROST;
        world.setTimeOfDay(Schedule.worldTime(s.day, s.minute));
        world.setWeather(12000, 0, false, false);
        RunManager.sendState(p, s);
        if (Talk.waiting(p)) Talk.choose(p, 0);
        SkiSlope.devAsked(p, s);
        Kokuhaku.LOG.info("SKI SCENES start");
        // Footprints: stood looking out over the car park with the trees at your back, then turned round to see them.
        int t = 40;
        RunManager.later(t, () -> stand(p, -503.5, -268.5, -90f, 8f));
        RunManager.later(t + 30, () -> {
            Kokuhaku.LOG.info("SKI SCENE prints");
            prints(Zones.devCtx(p, s, "ski ground"));
        });
        for (int k = 1; k <= 4; k++) RunManager.later(t + 30 + k * 45, () -> shot(p));
        RunManager.later(t + 260, () -> stand(p, -503.5, -268.5, 90f, 28f));
        RunManager.later(t + 290, () -> shot(p));
        RunManager.later(t + 300, () -> stand(p, -503.5, -268.5, 135f, 22f));
        RunManager.later(t + 320, () -> shot(p));
        // The figure at the bottom of the lift: off to one side of the view first, then looked straight at.
        t += 360;
        RunManager.later(t, () -> stand(p, -450.5, -300.5, -122f, 4f));
        RunManager.later(t + 10, () -> {
            Kokuhaku.LOG.info("SKI SCENE queue");
            queue(Zones.devCtx(p, s, "ski ground"));
        });
        RunManager.later(t + 40, () -> shot(p));
        RunManager.later(t + 60, () -> shot(p));
        RunManager.later(t + 70, () -> stand(p, -450.5, -300.5, -140f, 6f));
        RunManager.later(t + 110, () -> shot(p));
        // The bath: from outside the screen on the north side, then from the inn's back door.
        t += 140;
        RunManager.later(t, () -> stand(p, -510.5, -339.5, 0f, 12f));
        RunManager.later(t + 10, () -> {
            Kokuhaku.LOG.info("SKI SCENE bath");
            bath(Zones.devCtx(p, s, "ski ground"), true);
        });
        RunManager.later(t + 30, () -> shot(p));
        RunManager.later(t + 55, () -> shot(p));
        RunManager.later(t + 85, () -> shot(p));
        RunManager.later(t + 100, () -> stand(p, -495.5, -317.5, 80f, 10f));
        RunManager.later(t + 110, () -> bath(Zones.devCtx(p, s, "ski ground"), false));
        RunManager.later(t + 130, () -> shot(p));
        RunManager.later(t + 190, () -> shot(p));
        // A chair swinging overhead.
        t += 220;
        RunManager.later(t, () -> stand(p, -428.5, -330.5, -160f, -30f));
        RunManager.later(t + 10, () -> chair(Zones.devCtx(p, s, "ski ground")));
        RunManager.later(t + 50, () -> shot(p));
        // The frost on the ticket window: from a few steps back, close to, then the talk, and what happens.
        t += 80;
        RunManager.later(t, () -> stand(p, -445.5, -310.5, 180f, 10f));
        RunManager.later(t + 10, () -> {
            Kokuhaku.LOG.info("SKI SCENE frost");
            frost(Zones.devCtx(p, s, "ski ground"));
            // Which ways round a word on glass shows from outside, side by side to the west of the booth.
            String[] tags = {"A", "B", "C", "D"};
            float[][] ways = {{0f, -1f}, {180f, 1f}, {0f, 1f}, {180f, -1f}};
            for (int k = 0; k < 4; k++) {
                String json = Text.Serializer.toJson(Text.literal(tags[k] + " Kokuhaku")).replace("\\", "\\\\").replace("'", "\\'");
                Entity e = display(world, EntityType.TEXT_DISPLAY, new Vec3d(-449.5 - k * 1.6, SkiResort.FLOOR + 1.5, -313.5), "{text:'" + json + "',see_through:0b,"
                        + "transformation:{left_rotation:[0f,0f,0f,1f],right_rotation:[0f,0f,0f,1f],translation:[0f,0f,0f],scale:[" + (ways[k][1] * 0.5f) + "f,0.5f,0.5f]}}");
                if (e != null) {
                    e.setYaw(ways[k][0]);
                    marks.add(new Mark(e, ticks + 2000));
                }
            }
        });
        RunManager.later(t + 40, () -> shot(p));
        RunManager.later(t + 42, () -> stand(p, -449.5, -309.5, 160f, 8f));
        RunManager.later(t + 48, () -> shot(p));
        RunManager.later(t + 50, () -> stand(p, -445.5, -313.3, 180f, 12f));
        RunManager.later(t + 70, () -> shot(p));
        RunManager.later(t + 80, () -> stand(p, -445.5, -314.4, 180f, 14f));
        RunManager.later(t + 110, () -> shot(p));
        RunManager.later(t + 130, () -> {
            if (Talk.waiting(p)) Talk.choose(p, 0);
        });
        RunManager.later(t + 200, () -> shot(p));
        // Up the lift, with her at the top.
        t += 230;
        RunManager.later(t, () -> {
            Kokuhaku.LOG.info("SKI SCENE ride");
            alwaysAtTop = true;
            SkiSlope.devRun(p, s, town);
        });
        for (int k = 0; k < 14; k++) RunManager.later(t + 40 + k * 25, () -> shot(p));
        RunManager.later(t + 460, () -> shot(p));
        RunManager.later(t + 520, () -> {
            alwaysAtTop = false;
            Kokuhaku.LOG.info("SKI SCENES done");
        });
    }
}
