package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.entity.StudentEntity;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.Block;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * The foot tunnel under the ridge to Minamidai, after dark. Fifty blocks of tiles and panel lights, and nobody in it
 * but you. Sometimes the lights behind you go out one at a time, and your footsteps come back off the walls a beat
 * late, and keep coming when you stop. Keep walking and you come out the other end. Stand still in there and
 * whoever it is catches up.
 *
 * And once, with Momo Kurata from 1-A, who asked you to walk her home to the flats because of what she saw from the
 * landing. That time there's somebody at the far end, under the last light.
 */
final class TunnelWalk {
    /** The tunnel (Neighbourhood: TUNNEL -744 -30 -739 20, its mouth OPEN at -32): inside the walls, and its two ends. */
    static final int WEST = -743, EAST = -740, NORTH = -32, SOUTH = 20, FLOOR = 22;
    private static final double MID_X = -741.5;
    /** After dark, the first time in a run you go through on your own; after that, about one time in three. */
    private static final float CHANCE = 0.35f;
    private static final int FIRST_DAY = 3, CHECK = 5, STEP_DELAY = 7;
    private static final double STRIDE = 1.6, BEHIND = 7, CLOSE = 2.2;
    /** How long you can stand still before the steps come right up behind you, and then how long before they're there. */
    private static final int STILL_CLOSER = 30, STILL_CAUGHT = 20 * 7;
    private static final Random RANDOM = new Random();

    /** The ceiling lights, north to south, and what was there before any went out. */
    private static List<BlockPos> lamps;
    private static final Set<BlockPos> dark = new HashSet<>();

    /** Somebody in the tunnel with something going on. */
    private static final class Scare {
        final ServerPlayerEntity p;
        final boolean momo, south;
        StudentEntity her, figure;
        Vec3d lastStep, lastPos;
        int ticks, still, phase, lookedAt, runFrom = -1;
        double closer = BEHIND;
        boolean entered, whispered;
        final boolean[] said = new boolean[8];

        Scare(ServerPlayerEntity p, boolean momo, boolean south) {
            this.p = p;
            this.momo = momo;
            this.south = south;
        }
    }

    private static final Map<UUID, Scare> scares = new HashMap<>();
    /** Who's been through tonight: one go a night each. */
    private static final Map<UUID, Integer> tonight = new HashMap<>();
    private static final Set<UUID> inside = new HashSet<>();
    private static int ticks = 0;
    private static boolean firstDone = false;

    private TunnelWalk() {
    }

    static void clear() {
        for (Scare sc : new ArrayList<>(scares.values())) end(sc, false);
        scares.clear();
        tonight.clear();
        inside.clear();
        lightsBack(null);
        lamps = null;
        firstDone = false;
    }

    static boolean active() {
        for (Scare sc : scares.values()) if (sc.momo) return true;
        return false;
    }

    /**
     * How bad it is in the tunnel for this player, 0 to 1, for the drone (see Atmosphere): the steps closing in, and
     * worst of all once they run. -1 if nothing's in there with them.
     */
    static float dread(ServerPlayerEntity p) {
        Scare sc = scares.get(p.getUuid());
        if (sc == null || sc.momo || !sc.entered) return -1;
        if (sc.runFrom >= 0) return 1f;
        float steps = (float) MathHelper.clamp((BEHIND - sc.closer) / (BEHIND - CLOSE), 0, 1);
        return MathHelper.clamp(0.15f + dark.size() * 0.04f + steps * 0.5f + (sc.figure != null ? 0.2f : 0f), 0f, 0.9f);
    }

    static boolean in(Vec3d at) {
        return at.x >= WEST - 0.5 && at.x <= EAST + 1.5 && at.z >= NORTH && at.z <= SOUTH + 1 && Math.abs(at.y - FLOOR) < 3;
    }

    private static boolean dark(RunState s) {
        return s.minute >= Schedule.EVENING || s.minute < Schedule.WAKE;
    }

    // ------------------------------------------------------------------ the lights

    private static List<BlockPos> lamps(ServerWorld world) {
        if (lamps != null) return lamps;
        lamps = new ArrayList<>();
        for (int z = NORTH; z <= SOUTH; z++) {
            for (int x = WEST - 1; x <= EAST + 1; x++) {
                for (int y = FLOOR + 2; y <= FLOOR + 6; y++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    if (world.getBlockState(pos).isOf(Blocks.SEA_LANTERN)) lamps.add(pos);
                }
            }
        }
        Kokuhaku.LOG.info("Tunnel: {} lights", lamps.size());
        return lamps;
    }

    private static void out(ServerWorld world, BlockPos lamp) {
        if (!dark.add(lamp)) return;
        world.setBlockState(lamp, Blocks.SMOOTH_STONE.getDefaultState(), Block.NOTIFY_LISTENERS | Block.FORCE_STATE);
        world.playSound(null, lamp, SoundEvents.BLOCK_LEVER_CLICK, SoundCategory.BLOCKS, 0.6f, 0.5f);
    }

    /** Every light back on, or the ones near this end of it. */
    private static void lightsBack(ServerWorld world) {
        if (dark.isEmpty()) return;
        if (world == null) {
            var server = net.fabricmc.loader.api.FabricLoader.getInstance().getGameInstance();
            if (server instanceof net.minecraft.server.MinecraftServer ms) world = ms.getOverworld();
        }
        if (world == null) return;
        for (BlockPos pos : dark) {
            BlockState now = world.getBlockState(pos);
            if (now.isOf(Blocks.SMOOTH_STONE)) world.setBlockState(pos, Blocks.SEA_LANTERN.getDefaultState(), Block.NOTIFY_LISTENERS | Block.FORCE_STATE);
        }
        dark.clear();
    }

    // ------------------------------------------------------------------ each tick

    static void tick(RunState s, List<ServerPlayerEntity> living) {
        if (++ticks % CHECK != 0) return;
        for (Scare sc : new ArrayList<>(scares.values())) step(sc, s);
        if (s.status != RunState.Status.PLAYING || Living.active(s) || Kept.on(s) || s.devoted) return;
        for (ServerPlayerEntity p : living) {
            if (!in(p.getPos())) {
                inside.remove(p.getUuid());
                continue;
            }
            if (!inside.add(p.getUuid()) || scares.containsKey(p.getUuid())) continue;
            // Just walked in.
            if (!dark(s) || s.day < FIRST_DAY || RunManager.inScene(p) || Talk.waiting(p) || Accomplice.is(p) || !empty(p, living)) continue;
            Integer last = tonight.get(p.getUuid());
            int night = s.minute < Schedule.WAKE ? s.day - 1 : s.day;
            if (last != null && last == night) continue;
            tonight.put(p.getUuid(), night);
            boolean forced = "tunnel".equals(System.getenv("KOKUHAKU_STAGE"));
            // More often as the month wears on.
            if (!forced && firstDone && RANDOM.nextFloat() > CHANCE + 0.08f * Atmosphere.week(s)) continue;
            firstDone = true;
            boolean south = p.getZ() < (NORTH + SOUTH) / 2.0;
            Kokuhaku.LOG.info("Tunnel: something's in the tunnel with {} on day {} going {}", p.getGameProfile().getName(), s.day, south ? "south" : "north");
            begin(new Scare(p, false, south), s);
        }
    }

    /** Nobody else in the tunnel with you, and no friend close enough to come running. Someone up on the street doesn't count. */
    private static boolean empty(ServerPlayerEntity p, List<ServerPlayerEntity> living) {
        for (ServerPlayerEntity other : living) if (other != p && other.distanceTo(p) < 30) return false;
        var box = new net.minecraft.util.math.Box(WEST - 1, FLOOR - 2, NORTH - 1, EAST + 2, FLOOR + 4, SOUTH + 2);
        return p.getServerWorld().getEntitiesByClass(StudentEntity.class, box, e -> e.getPeek() == 0 && in(e.getPos())).isEmpty();
    }

    private static void begin(Scare sc, RunState s) {
        sc.lastStep = sc.p.getPos();
        sc.lastPos = sc.p.getPos();
        scares.put(sc.p.getUuid(), sc);
        lamps(sc.p.getServerWorld());
    }

    /** Whereabouts along it you are, from the end you came in by: 0 at the mouth, 1 out the other side. */
    private static double along(Scare sc) {
        double z = sc.p.getZ();
        return sc.south ? (z - NORTH) / (SOUTH - NORTH) : (SOUTH - z) / (SOUTH - NORTH);
    }

    /** The way you're going, along the tunnel. */
    private static Vec3d ahead(Scare sc) {
        return new Vec3d(0, 0, sc.south ? 1 : -1);
    }

    private static void step(Scare sc, RunState s) {
        ServerPlayerEntity p = sc.p;
        ServerWorld world = p.getServerWorld();
        sc.ticks += CHECK;
        if (p.isRemoved() || RunManager.isOut(p) || s.status != RunState.Status.PLAYING) {
            end(sc, false);
            return;
        }
        // Something else has you now (a grab under the roof, a chase, someone talking to you): this lets go.
        // Momo's walk keeps you busy itself, so only the scare on your own gives way.
        if (!sc.momo && otherwiseTaken(p)) {
            end(sc, false);
            return;
        }
        double at = along(sc);
        boolean out = !in(p.getPos());
        if (!out) sc.entered = true;
        // Out the far end, or back the way you came.
        if (out && sc.entered && (at > 0.97 || at < 0.02) && sc.ticks > 20) {
            end(sc, at > 0.5);
            return;
        }
        if (sc.momo) {
            walkWith(sc, s);
            if (sc.phase == 0) return;
        }
        Vec3d now = p.getPos();
        boolean moving = sc.lastPos.squaredDistanceTo(now) > 0.01;
        boolean onward = (now.z - sc.lastPos.z) * (sc.south ? 1 : -1) > 0.02;
        sc.lastPos = now;
        sc.still = moving ? 0 : sc.still + CHECK;

        // The lights behind you go, one at a time, a little way back.
        for (BlockPos lamp : lamps(world)) {
            double behindBy = (now.z - lamp.getZ()) * (sc.south ? 1 : -1);
            if (behindBy > 5 + (sc.momo ? 0 : 2) && at > 0.18) out(world, lamp);
        }
        // Footsteps in step with yours, some way back; when you stop, they don't, quite.
        if (at > 0.25) {
            if (moving && sc.lastStep.squaredDistanceTo(now) > STRIDE * STRIDE) {
                sc.lastStep = now;
                footstep(sc, sc.closer, sc.runFrom >= 0);
                if (onward && sc.closer < BEHIND) sc.closer = Math.min(BEHIND, sc.closer + 0.6);
            }
            if (sc.still == STILL_CLOSER || sc.still > STILL_CLOSER && sc.still % 20 == 0) {
                sc.closer = Math.max(CLOSE, sc.closer - 1.2);
                footstep(sc, sc.closer, false);
            }
        }
        lines(sc, s, at);
        figure(sc, s, at);
        // Running, with them running behind you: your heart, the whole way out.
        if (sc.runFrom >= 0 && (sc.ticks - sc.runFrom) % 90 == 0) Sfx.heartbeat(p, true);
        // Stood still long enough with them right behind you.
        if (sc.still >= STILL_CAUGHT && sc.closer <= CLOSE) {
            caught(sc, s);
        }
    }

    private static boolean otherwiseTaken(ServerPlayerEntity p) {
        return RunManager.inScene(p) || Talk.waiting(p) || Chase.active(p);
    }

    /** Back along the tunnel the way you came, not behind wherever you happen to be looking. */
    private static void footstep(Scare sc, double behind, boolean running) {
        ServerPlayerEntity p = sc.p;
        Vec3d at = p.getPos().subtract(ahead(sc).multiply(behind));
        SoundEvent sound = SoundEvents.BLOCK_STONE_STEP;
        RunManager.later(STEP_DELAY, () -> p.getServerWorld().playSound(null, at.x, at.y, at.z, sound, SoundCategory.HOSTILE, running ? 0.8f : 0.6f, running ? 1.0f : 0.8f));
    }

    private static void say(Scare sc, int key, String line) {
        if (sc.said[key]) return;
        sc.said[key] = true;
        Zones.murmur(sc.p, line);
    }

    private static void lines(Scare sc, RunState s, double at) {
        if (sc.momo) {
            if (at > 0.12) say(sc, 0, "Momo: \"It's always cold in here. Even in summer. ...Sorry. I talk when I'm scared.\"");
            if (at > 0.3 && dark.size() >= 2) say(sc, 1, "Momo: \"Senpai. The lights.\" She's holding the end of your sleeve.");
            if (at > 0.42) say(sc, 2, "Momo, very quietly: \"There's someone walking behind us. Don't look back. Please don't look back.\"");
            if (sc.runFrom >= 0) say(sc, 3, "Momo: \"Run. Senpai, run!\"");
            if (sc.still > 40 && at > 0.3) say(sc, 4, "Momo pulls at your sleeve. \"Please. Please, senpai, keep walking.\"");
            return;
        }
        if (at > 0.3 && dark.size() >= 2) say(sc, 0, "Behind you the lights are going out, one at a time.");
        if (at > 0.45) say(sc, 1, "Your footsteps come back off the tiles a beat late. Then there are more of them than yours.");
        if (sc.still > STILL_CLOSER + 20) say(sc, 2, "You stopped. The steps behind you didn't, quite. They're closer now.");
        if (sc.still > STILL_CAUGHT / 2 && sc.closer <= CLOSE + 0.5 && !sc.said[3]) {
            say(sc, 3, "Breathing, just behind your ear. Move.");
            Sfx.behind(sc.p, com.kokuhaku.ModSounds.BREATH_CLOSE, CLOSE * 0.6, 0.9f);
            Frights.closing(sc.p, s, 0.9f, STILL_CAUGHT / 2 + 20);
        }
    }

    /** At the end you came in by, under the last light: someone, facing your way. Look at her, and that light goes too. */
    private static void figure(Scare sc, RunState s, double at) {
        ServerPlayerEntity p = sc.p;
        ServerWorld world = p.getServerWorld();
        // Before there's anyone there: something said, right behind you, from the end you came in by.
        if (!sc.whispered && sc.phase < 2 && at > (sc.momo ? 0.47 : 0.52) && !s.mystery().yanderes.isEmpty()) {
            sc.whispered = true;
            Frights.whisper(p);
        }
        if (sc.figure == null && sc.phase < 2 && at > (sc.momo ? 0.55 : 0.6) && !s.mystery().yanderes.isEmpty()) {
            double z = sc.south ? NORTH + 3.5 : SOUTH - 2.5;
            StudentEntity her = Kokuhaku.STUDENT.create(world);
            if (her == null) return;
            float yaw = sc.south ? 0f : 180f;
            her.refreshPositionAndAngles(MID_X, FLOOR, z, yaw, 0f);
            her.setBodyYaw(yaw);
            her.setHeadYaw(yaw);
            her.setSkin(s.freeYandere());
            her.setPeek(StudentEntity.SILHOUETTE);
            her.setAiDisabled(true);
            her.setInvulnerable(true);
            her.setSilent(true);
            her.addCommandTag("kokuhaku_zone");
            world.spawnEntity(her);
            sc.figure = her;
            sc.phase = 2;
            // The light over her comes back on, so you can see her by it.
            for (BlockPos lamp : lamps(world)) {
                if (Math.abs(lamp.getZ() - z) < 2.5 && dark.remove(lamp)) world.setBlockState(lamp, Blocks.SEA_LANTERN.getDefaultState(), Block.NOTIFY_LISTENERS | Block.FORCE_STATE);
            }
            Shadow.saw(s, sc.momo ? "She stood at the end of the foot tunnel under the last light, and watched you walk Momo Kurata home."
                    : "She followed you into the foot tunnel and put the lights out behind you, one by one.");
            Kokuhaku.LOG.info("Tunnel: she's at the far end");
            return;
        }
        if (sc.figure == null) return;
        Vec3d to = sc.figure.getEyePos().subtract(p.getEyePos());
        boolean looking = p.getRotationVector().dotProduct(to.normalize()) > 0.97;
        sc.lookedAt = looking ? sc.lookedAt + CHECK : 0;
        // Looking straight at her, the picture starts to go.
        if (looking && sc.lookedAt % 10 == 5) Frights.crackle(p, s, 0.35f + sc.lookedAt / 30f);
        if (sc.lookedAt >= 12 || sc.ticks > 20 * 40 && sc.phase == 2) {
            // The light over her goes out, and when it does there's nobody under it. Then they're coming.
            for (BlockPos lamp : lamps(world)) if (Math.abs(lamp.getZ() - sc.figure.getZ()) < 3) out(world, lamp);
            world.playSound(null, sc.figure.getBlockPos(), SoundEvents.BLOCK_STONE_STEP, SoundCategory.HOSTILE, 1f, 1.3f);
            Fx.to(p).sound(com.kokuhaku.ModSounds.STING_SHORT, 0.8f, 0.9f).glitch(0.35f * Frights.strength(s), 6).noise(0.4f, 8).shake(0.35f, 8).send();
            sc.figure.discard();
            sc.figure = null;
            sc.phase = 3;
            sc.runFrom = sc.ticks;
            sc.closer = BEHIND + 4;
            if (!sc.momo) Zones.murmur(p, "The light at the end goes out. When it does, there's nobody under it. Then the steps behind you start to run.");
        }
    }

    /** Right behind you, and you stood there. */
    private static void caught(Scare sc, RunState s) {
        ServerPlayerEntity p = sc.p;
        end(sc, false);
        if (!sc.momo && otherwiseTaken(p)) return;
        if (sc.momo) {
            Fx.to(p).sound(com.kokuhaku.ModSounds.STING_SHORT, 1f, 1f).shake(0.7f, 12).vignette(0.6f, 40).send();
            Zones.murmur(p, "A hand on your shoulder, cold through your blazer. Momo screams, and drags you by the sleeve, and you run.");
            return;
        }
        if (!Grab.rested(s) || "tunnel".equals(System.getenv("KOKUHAKU_STAGE")) && System.getenv("KOKUHAKU_ZONE_GRAB") == null) {
            // The hand, the breath at your ear, and when you spin round she's right there. Then she isn't.
            Frights.spunRound(p, s, "A hand on your shoulder, light as anything. When you spin round, the tunnel's empty, all the way back.");
            Kokuhaku.LOG.info("Tunnel: she'd have had {} now", p.getGameProfile().getName());
            return;
        }
        Kokuhaku.LOG.info("Tunnel: she caught {} in the tunnel", p.getGameProfile().getName());
        Frights.face(p, s, 10);
        Grab.start(p, s);
    }

    private static void end(Scare sc, boolean through) {
        scares.remove(sc.p.getUuid());
        if (sc.figure != null) sc.figure.discard();
        sc.figure = null;
        ServerWorld world = sc.p.getServerWorld();
        RunManager.later(40, () -> {
            if (scares.isEmpty()) lightsBack(world);
        });
        if (sc.momo) {
            RunManager.setBusy(sc.p, false);
            home(sc, through);
            return;
        }
        if (through && sc.phase >= 3) Zones.murmur(sc.p, "Out into the air. Behind you, one by one, the lights in the tunnel come back on.");
    }

    // ------------------------------------------------------------------ Momo

    /** You said you'd walk her home. You wait while she hands in a form, and set off as the streetlights come on. */
    static void start(ServerPlayerEntity p, RunState s) {
        StudentEntity held = YearsStory.takeHeld();
        int toDusk = Math.max(0, Schedule.EVENING + 45 - s.minute);
        RunManager.setBusy(p, true);
        RunManager.sendBlack(p, RunManager.homeFor(p, s), 90, "She has to hand a form in at the staff room first, and then her form teacher keeps her talking. You wait for her by the gate.\nBy the time you set off down the south street, the streetlights are coming on.");
        RunManager.skipMinutes(p.server, s, toDusk);
        RunManager.later(60, () -> {
            ServerWorld world = p.getServerWorld();
            if (held != null && !held.isRemoved()) {
                if (Visitors.holds(held)) Visitors.release(held);
                held.discard();
            }
            Vec3d you = ground(world, MID_X - 0.5, NORTH - 2.5);
            Vec3d hers = ground(world, MID_X + 1, NORTH - 2);
            p.teleport(world, you.x, you.y, you.z, 0f, 5f);
            StudentEntity momo = Years.summon(world, YearsStory.MOMO, hers);
            Scare sc = new Scare(p, true, true);
            sc.her = momo;
            if (momo != null) {
                Visitors.hold(momo);
                Visitors.put(momo, hers, 0f);
                Visitors.lookAt(momo, p);
            }
            begin(sc, s);
            sc.phase = 0;
            Kokuhaku.LOG.info("Tunnel: walking Momo home from {}", you);
            RunManager.later(40, () -> {
                Zones.murmur(p, "Momo: \"It's this way. Through here.\" She waits for you at the mouth of the tunnel.");
                sc.phase = 1;
            });
        });
    }

    private static Vec3d ground(ServerWorld world, double x, double z) {
        Vec3d at = Weekends.ground(world, x, FLOOR, z);
        return at != null ? at : new Vec3d(x, FLOOR, z);
    }

    /** Beside you, half a step ahead, on the other side of the tunnel from you. */
    private static void walkWith(Scare sc, RunState s) {
        StudentEntity her = sc.her;
        if (her == null || her.isRemoved()) return;
        ServerPlayerEntity p = sc.p;
        if (sc.phase == 0) return;
        double z = MathHelper.clamp(p.getZ() + (sc.runFrom >= 0 ? 1.6 : 0.9), NORTH - 3, SOUTH + 3);
        if (p.getZ() < NORTH - 0.5) z = Math.max(z, NORTH - 1.5);
        double x = p.getX() < MID_X ? MID_X + 1.1 : MID_X - 1.1;
        Vec3d want = new Vec3d(x, her.getY(), z);
        if (her.getPos().squaredDistanceTo(want) > 0.5) Visitors.walk(her, List.of(want), sc.runFrom >= 0 ? Visitors.AWAY * 1.6 : Visitors.AWAY * 1.1, null);
        if (sc.runFrom < 0) Visitors.lookAt(her, p.getPos().add(0, 0, sc.south ? 6 : -6));
        // The way she came in at the other end, if you lose your nerve.
        if (p.getZ() < NORTH - 8) {
            Zones.murmur(p, "Momo: \"Senpai? ...It's okay. I'll go the long way round. By the road.\"");
            end(sc, false);
        }
    }

    /** Out the far end and to the flats, or not. */
    private static void home(Scare sc, boolean through) {
        ServerPlayerEntity p = sc.p;
        StudentEntity her = sc.her;
        RunState s = RunManager.state(p.server);
        if (her != null && !her.isRemoved()) {
            Visitors.lookAt(her, p);
            // Off to the flats by the park, and in.
            Vec3d flats = new Vec3d(-778.5, FLOOR, 36.5);
            RunManager.later(through ? 60 : 10, () -> {
                if (her.isRemoved()) return;
                Visitors.walk(her, List.of(new Vec3d(-741.5, her.getY(), 25.5), new Vec3d(-756.5, her.getY(), 25.5), flats), Visitors.AWAY * 1.3, her::discard);
                RunManager.later(20 * 40, () -> {
                    if (!her.isRemoved()) her.discard();
                });
            });
        }
        if (!through) return;
        Talk.say(p, "Momo Kurata, 1-A", "Out under the sky again, she lets go of your sleeve and laughs, too loud, at nothing.\n\n\"Thank you, senpai. Really. It's just there, look, the flats. Fifth floor. I'll wave.\"",
                her != null && !her.isRemoved() ? her.getId() : -1,
                Talk.option("Go on, then. Lock the door.", q -> RunManager.later(20 * 9, () -> Zones.murmur(q, "On the fifth floor of the flats a door opens and shuts, and a light goes on. A small shape at the landing rail waves."))));
        s.longed(-1);
        s.markDirty();
        RunManager.later(20 * 60, () -> Phone.fromHer(p.server, s, Zones.pick("Who was the little one? She's very small. Isn't she.", "You walked a first year home. You never walk me home.",
                "The tunnel's very dark when the lights go off. Did she like it?")));
    }

    /** Developer testing only (KOKUHAKU_STAGE=tunnel): through the tunnel after dark, standing still halfway. */
    static void dev(ServerPlayerEntity p, RunState s) {
        s.day = 5;
        s.minute = Schedule.EVENING + 60;
        s.markDirty();
        ServerWorld world = p.getServerWorld();
        world.setTimeOfDay(Schedule.worldTime(s.day, s.minute));
        RunManager.sendState(p, s);
        Vec3d at = ground(world, MID_X, NORTH - 4);
        p.teleport(world, at.x, at.y, at.z, 0f, 2f);
        devWalk(p, 0, true);
    }

    /** Developer testing only: once the walk home with Momo's under way, down the tunnel beside her without stopping. */
    static void devMomo(ServerPlayerEntity p, int waited) {
        if (!active() && waited < 20 * 20) {
            RunManager.later(10, () -> devMomo(p, waited + 10));
            return;
        }
        RunManager.later(60, () -> devWalk(p, 0, false));
    }

    /** Down the tunnel a step a tick, a pause in the middle, a look back, and on out. */
    private static void devWalk(ServerPlayerEntity p, int t, boolean pause) {
        double z = p.getZ();
        if (z > SOUTH + 6) {
            Kokuhaku.LOG.info("TUNNEL dev: out");
            YearsStory.shot(p);
            RunManager.later(60, () -> YearsStory.shot(p));
            RunManager.later(120, () -> {
                YearsStory.shot(p);
                if (Talk.waiting(p)) Talk.choose(p, 0);
                Kokuhaku.LOG.info("TUNNEL dev: done");
            });
            return;
        }
        if (t == 40 || t == 140 || t == 230 || t == 260 || t == 380) YearsStory.shot(p);
        if (!pause && t > 150 && t < 175) {
            p.networkHandler.requestTeleport(p.getX(), p.getY(), p.getZ(), 180f, 2f);
        } else if (pause && t > 160 && t < 400) {
            // Stood halfway, then looking back at the far end for a moment.
            float yaw = t > 200 && t < 300 ? 180f : 0f;
            p.networkHandler.requestTeleport(p.getX(), p.getY(), p.getZ(), yaw, 2f);
        } else {
            p.networkHandler.requestTeleport(p.getX(), p.getY(), z + 0.2, 0f, 2f);
        }
        RunManager.later(1, () -> devWalk(p, t + 1, pause));
    }
}
