package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.entity.StudentEntity;
import com.kokuhaku.world.town.Town;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * The festival's own people and noise: the town come up to the field in yukata, the bon-odori round the drum
 * tower once it's getting dark, and the drum and the flute it's danced to. None of them are anyone; they use the
 * townsfolk's faces and nobody asks them anything about anybody.
 * <p>
 * Everything stops for the fireworks. People look up.
 */
final class FestivalNight {
    /** When the townsfolk come up, how many, and when the dancing starts. */
    private static final int CROWD_FROM = Festival.OPENS + 30, CROWD = 18, DANCE_FROM = 17 * 60, LIGHTS_ON = 17 * 60 + 30;
    /** How long everyone stands still for the fireworks. */
    private static final int WATCHING = 20;
    private static final int DANCERS = 12, TOWNSFOLK_SKINS = 12, CROWD_EVERY = 40, SPAWN_HIDDEN = 24, FIELD_REACH = 34;
    /** A step of the dance is an eighth note: three forward, a clap, round and round. */
    private static final int STEP_TICKS = 5, BAR = 16;
    private static final double CIRCLE = 5.2, STRIDE = 0.06;
    /** Taiko: don is the head, ka the rim. A bar of the old rhythm everyone knows. */
    private static final String DRUM = "D.D.DkD.D.DkDDk.";
    /** A Bon tune on the yo scale, on a note block flute; dots are rests. In note-block steps, F sharp being 0. */
    private static final int[] TUNE = {8, -1, 10, -1, 13, -1, 15, 13, 10, -1, 8, -1, 10, -1, -1, -1,
            13, -1, 15, -1, 17, -1, 15, 13, 15, -1, 13, 10, 8, -1, -1, -1,
            15, -1, 15, 17, 20, -1, 17, 15, 13, -1, 15, -1, 13, 10, -1, -1,
            10, -1, 13, 15, 13, -1, 10, 8, 10, -1, -1, 8, 8, -1, -1, -1};
    private static final Random RANDOM = new Random();
    private static int tick = 0;

    private FestivalNight() {
    }

    static void clear() {
        tick = 0;
    }

    private static boolean ours(StudentEntity e) {
        return e.getCommandTags().contains(FestivalGrounds.TAG);
    }

    /** Somebody only here for the festival, for Townsfolk to leave alone. */
    static boolean goer(StudentEntity e) {
        return ours(e);
    }

    private static List<StudentEntity> people(ServerWorld world, String role) {
        return new ArrayList<>(world.getEntitiesByType(Kokuhaku.STUDENT, e -> ours(e) && e.getCommandTags().contains(role)));
    }

    private static StudentEntity person(ServerWorld world, Vec3d at, int skin, String role) {
        StudentEntity e = Kokuhaku.STUDENT.create(world);
        if (e == null) return null;
        e.refreshPositionAndAngles(at.x, at.y, at.z, RANDOM.nextFloat() * 360f, 0f);
        e.setSkin(Townsfolk.skin(skin));
        e.addCommandTag(FestivalGrounds.TAG);
        e.addCommandTag(role);
        world.spawnEntity(e);
        return e;
    }

    private static boolean watchingFireworks(RunState s) {
        return s.minute >= Festival.FIREWORKS && s.minute < Festival.FIREWORKS + WATCHING;
    }

    private static boolean dancing(RunState s) {
        return s.minute >= DANCE_FROM && s.minute < Festival.CLOSES && !watchingFireworks(s);
    }

    /** Each game minute: lights, the crowd coming and going, the dancers taking their places. */
    static void minute(MinecraftServer server, RunState s, Town town) {
        ServerWorld world = server.getOverworld();
        if (FestivalGrounds.yagura() == null) return;
        if (s.minute >= LIGHTS_ON || s.minute < Festival.OPENS) FestivalGrounds.light(world, true);
        crowd(world, s, town);
        Vec3d middle = FestivalGrounds.yagura();
        List<StudentEntity> dancers = people(world, "dancer");
        boolean wanted = s.minute >= DANCE_FROM && s.minute < Festival.CLOSES;
        if (wanted && dancers.isEmpty()) {
            for (int i = 0; i < DANCERS; i++) {
                double a = i * Math.PI * 2 / DANCERS;
                StudentEntity e = person(world, middle.add(Math.cos(a) * CIRCLE, 0, Math.sin(a) * CIRCLE), i % TOWNSFOLK_SKINS, "dancer");
                if (e != null) e.setAiDisabled(true);
            }
            Vec3d up = FestivalGrounds.drummer();
            StudentEntity drummer = person(world, up, 5, "drummer");
            if (drummer != null) {
                drummer.setAiDisabled(true);
                drummer.refreshPositionAndAngles(up.x, up.y, up.z, 135f, 10f);
            }
            Kokuhaku.LOG.info("Festival: the bon-odori starts round {}", middle);
        } else if (!wanted && !dancers.isEmpty()) {
            for (StudentEntity e : dancers) e.discard();
            for (StudentEntity e : people(world, "drummer")) e.discard();
        }
    }

    /** People from town, wandering between the stalls; they arrive and leave where you're not looking. */
    private static void crowd(ServerWorld world, RunState s, Town town) {
        List<StudentEntity> here = people(world, "goer");
        Vec3d middle = FestivalGrounds.yagura();
        boolean open = s.minute >= CROWD_FROM && s.minute < Festival.CLOSES;
        if (!open) {
            for (StudentEntity e : here) if (world.getClosestPlayer(e, SPAWN_HIDDEN) == null) e.discard();
            return;
        }
        List<Integer> field = fieldNodes(town, middle);
        if (field.isEmpty()) return;
        for (int i = here.size(); i < CROWD; i++) {
            BlockPos at = town.graph.pos(field.get(RANDOM.nextInt(field.size())));
            if (world.getClosestPlayer(at.getX(), at.getY(), at.getZ(), SPAWN_HIDDEN, false) != null) continue;
            person(world, Vec3d.ofBottomCenter(at), RANDOM.nextInt(TOWNSFOLK_SKINS), "goer");
        }
    }

    private static List<Integer> fieldNodes(Town town, Vec3d middle) {
        List<Integer> nodes = new ArrayList<>();
        BlockPos shrine = BlockPos.ofFloored(middle);
        for (int n = 0; n < town.graph.size(); n++) {
            BlockPos at = town.graph.pos(n);
            if (Math.abs(at.getX() - shrine.getX()) <= FIELD_REACH / 2 && at.getZ() > shrine.getZ() - 66 && at.getZ() < shrine.getZ() + 24 && Math.abs(at.getY() - shrine.getY()) <= 1) nodes.add(n);
        }
        return nodes;
    }

    /** Every tick: the dance, the drum and the flute, and the crowd strolling on. */
    static void tick(MinecraftServer server, RunState s, Town town) {
        Vec3d middle = FestivalGrounds.yagura();
        if (middle == null) return;
        ServerWorld world = server.getOverworld();
        tick++;
        if (tick % CROWD_EVERY == 0) stroll(world, town, middle);
        boolean dance = dancing(s);
        List<StudentEntity> dancers = people(world, "dancer");
        if (watchingFireworks(s)) {
            // Everyone stops where they are and looks up.
            for (StudentEntity e : dancers) e.setPitch(-40f);
            return;
        }
        if (!dance) return;
        int step = tick / STEP_TICKS;
        boolean onStep = tick % STEP_TICKS == 0;
        int inBar = step % BAR;
        // Three steps on, then a stop and a clap, the whole circle together.
        boolean moving = inBar % 4 != 3;
        double turn = step * STRIDE;
        for (int i = 0; i < dancers.size(); i++) {
            StudentEntity e = dancers.get(i);
            double a = i * Math.PI * 2 / dancers.size() + turn + (moving ? (tick % STEP_TICKS) * STRIDE / STEP_TICKS : 0);
            Vec3d at = middle.add(Math.cos(a) * CIRCLE, 0, Math.sin(a) * CIRCLE);
            float yaw = (float) Math.toDegrees(a);
            e.setPosition(at.x, at.y, at.z);
            e.setYaw(yaw);
            e.setBodyYaw(yaw);
            e.setHeadYaw(yaw + (moving ? 0f : -30f));
            e.setPitch(moving ? 10f : -10f);
            if (onStep && !moving && inBar % 8 == 3) e.swingHand(i % 2 == 0 ? Hand.MAIN_HAND : Hand.OFF_HAND);
        }
        if (!onStep) return;
        Vec3d drumAt = FestivalGrounds.drummer();
        char beat = DRUM.charAt(inBar);
        if (beat == 'D') {
            play(world, drumAt, SoundEvents.BLOCK_NOTE_BLOCK_BASEDRUM, 3.0f, 0.55f);
            play(world, drumAt, SoundEvents.BLOCK_NOTE_BLOCK_BASEDRUM, 2.0f, 0.5f);
            for (StudentEntity d : people(world, "drummer")) d.swingHand(step % 2 == 0 ? Hand.MAIN_HAND : Hand.OFF_HAND);
        } else if (beat == 'k') {
            play(world, drumAt, SoundEvents.BLOCK_NOTE_BLOCK_HAT, 1.5f, 1.3f);
        }
        int note = TUNE[step % TUNE.length];
        if (note >= 0) play(world, drumAt.add(0, 1, 0), SoundEvents.BLOCK_NOTE_BLOCK_FLUTE, 1.8f, (float) Math.pow(2, (note - 12) / 12.0));
    }

    private static void play(ServerWorld world, Vec3d at, RegistryEntry<SoundEvent> sound, float volume, float pitch) {
        world.playSound(null, at.x, at.y, at.z, sound, SoundCategory.RECORDS, volume, pitch, RANDOM.nextLong());
    }

    /** Whoever's finished looking at one stall goes to look at another. */
    private static void stroll(ServerWorld world, Town town, Vec3d middle) {
        List<Integer> field = null;
        for (StudentEntity e : people(world, "goer")) {
            if (e.hasRoute() || e.isTalking() || RANDOM.nextInt(3) != 0) continue;
            if (field == null) field = fieldNodes(town, middle);
            if (field.isEmpty()) return;
            int to = field.get(RANDOM.nextInt(field.size()));
            e.setRoute("festival@" + to, WalkRoute.routeFor(e, town, to), null, Float.NaN);
        }
    }

    /** For the dev stage: anyone near enough to be looked at. */
    static int count(ServerPlayerEntity p) {
        return p.getServerWorld().getEntitiesByType(Kokuhaku.STUDENT, FestivalNight::ours).size();
    }
}
