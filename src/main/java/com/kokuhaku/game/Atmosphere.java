package com.kokuhaku.game;

import com.kokuhaku.Difficulty;
import com.kokuhaku.Kokuhaku;
import com.kokuhaku.world.MenuRoom;
import com.kokuhaku.world.town.Town;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * What's under everything, for each player: the drone (client.Soundscape, through Sfx.drone), picked once a second
 * from where they are, the hour, how far into the month it is and how bad things have got. Nothing in town by day,
 * and nothing at school in lesson time. The woods have their own. Out past the town after dark, and in town later in
 * the month, the dread. An empty school after hours. Home, at night, isn't quiet either.
 *
 * Scenes keep their own sound: while you're in one (or something's said it wants the drone, with hold) this leaves
 * the drone alone, and picks it up again after, crossfading from whatever the scene left playing.
 */
public final class Atmosphere {
    private static final int EVERY = 20;
    /** Crossfades: between places, a volume change in the same place, and for something suddenly wrong. */
    private static final int FADE_PLACE = 80, FADE_VOLUME = 40, FADE_SHARP = 16, FADE_OFF = 60;
    /** Sent again this often even if nothing's changed, in case the client lost it. */
    private static final int KEEP_ALIVE = 300;
    /** Volumes only move in steps this big, so a slowly changing number doesn't send a packet every second. */
    private static final float STEP = 0.05f;

    private record Drone(String id, float volume, int fade, String place) {
        static final Drone NONE = new Drone(null, 0f, FADE_OFF, "nowhere");
    }

    private static final class Ear {
        String id;
        float volume;
        String place = "";
        int sentAt;
        boolean stale;
    }

    private static final Map<UUID, Ear> ears = new HashMap<>();
    /** Someone else's scene has the drone until this tick. */
    private static final Map<UUID, Integer> held = new HashMap<>();
    private static int ticks = 0;
    private static final boolean LOG = System.getenv("KOKUHAKU_STAGE") != null;
    private static boolean showing = false;

    private Atmosphere() {
    }

    /** A scene wants the drone for itself for this long: nothing here changes it till then. */
    public static void hold(ServerPlayerEntity p, int forTicks) {
        if (p == null) return;
        held.merge(p.getUuid(), ticks + Math.max(0, forTicks), Math::max);
        Ear ear = ears.get(p.getUuid());
        if (ear != null) ear.stale = true;
    }

    /** The scene's done with it: back to wherever they are, straight away. */
    public static void release(ServerPlayerEntity p) {
        if (p == null) return;
        held.remove(p.getUuid());
        Ear ear = ears.get(p.getUuid());
        if (ear != null) ear.stale = true;
    }

    /** Every tick, whatever the run's doing: even between runs, so a drone never outlives its run. */
    public static void tick(MinecraftServer server, RunState s) {
        if (++ticks % EVERY != 0) return;
        Set<UUID> online = new HashSet<>();
        for (ServerPlayerEntity p : server.getPlayerManager().getPlayerList()) {
            online.add(p.getUuid());
            Ear ear = ears.computeIfAbsent(p.getUuid(), k -> {
                Ear fresh = new Ear();
                fresh.stale = true;
                return fresh;
            });
            Integer until = held.get(p.getUuid());
            if (until != null && until > ticks) continue;
            if (until != null) {
                held.remove(p.getUuid());
                ear.stale = true;
            }
            Drone want = decide(p, s);
            if (want == null) {
                // In a scene: whatever it's playing is the scene's business. Pick it up again after.
                ear.stale = true;
                continue;
            }
            send(p, ear, want);
        }
        ears.keySet().retainAll(online);
        held.keySet().retainAll(online);
    }

    private static void send(ServerPlayerEntity p, Ear ear, Drone want) {
        float volume = want.id() == null ? 0f : Math.round(want.volume() / STEP) * STEP;
        String id = volume <= 0f ? null : want.id();
        boolean same = java.util.Objects.equals(id, ear.id) && Math.abs(volume - ear.volume) < STEP / 2;
        if (same && !ear.stale && ticks - ear.sentAt < KEEP_ALIVE) return;
        int fade = same ? FADE_VOLUME : !java.util.Objects.equals(id, ear.id) ? want.fade() : FADE_VOLUME;
        Sfx.drone(p, id, volume, fade);
        if (LOG && (!same || !want.place().equals(ear.place))) Kokuhaku.LOG.info("Atmosphere: {} in {}: {} at {}", p.getGameProfile().getName(), want.place(), id == null ? "nothing" : id, volume);
        if (showing && (!same || !want.place().equals(ear.place))) p.sendMessage(Text.literal(want.place() + ": " + (id == null ? "silence" : id + " " + volume)), true);
        ear.id = id;
        ear.volume = volume;
        ear.place = want.place();
        ear.sentAt = ticks;
        ear.stale = false;
    }

    /** What this player should be hearing now; null to leave it be. */
    private static Drone decide(ServerPlayerEntity p, RunState s) {
        if (!s.started || s.status != RunState.Status.PLAYING || RunManager.isOut(p) || p.isSpectator() || MenuRoom.holds(p)) return Drone.NONE;
        if (RunManager.inOwnScene(p) || Chase.active(p) || NightTrail.active(p) || Outage.hunting(p) || WalkScene.active(p)) return null;
        float dread = dread(s);
        boolean dark = s.minute >= Schedule.EVENING - 30 || s.minute < Schedule.WAKE;
        boolean night = Townsfolk.night(s.minute);
        int week = week(s);

        // Something's after you out there: it fills your ears, and when she's close there's only static.
        int hunt = Zones.huntOf(p);
        if (hunt == 2) return new Drone("static_loop", 0.42f + 0.1f * dread, FADE_SHARP, "hunted, close");
        if (hunt == 1) return new Drone("drone_dread", 0.72f + 0.2f * dread, FADE_SHARP, "hunted");
        float tunnel = TunnelWalk.dread(p);
        if (tunnel >= 0) return new Drone("drone_dread", 0.3f + 0.6f * tunnel, FADE_VOLUME, "the tunnel");

        // In whichever house is home tonight (asking isHomeNow would also end a sleepover as a side effect).
        if (s.homes != null && RunManager.town() != null && RunManager.inHouse(p, RunManager.homeFor(p, s))) {
            if (!dark) return new Drone(null, 0f, FADE_PLACE, "home");
            return scaled("drone_home", 0.22f, 0.3f, dread, s, "home at night");
        }
        if (inSchool(p)) {
            boolean lessons = Schedule.isSchoolDay(s.day) && s.minute >= Schedule.WAKE && s.minute < Schedule.AFTER_SCHOOL + 30;
            if (lessons) return new Drone(null, 0f, FADE_PLACE, "school");
            return scaled("drone_school_night", dark ? 0.32f : 0.18f, 0.3f, dread, s, "school after hours");
        }
        if (ForestScares.inTrees(p) || "woods".equals(Zones.zoneOf(p))) {
            return scaled("drone_forest", dark ? 0.45f : 0.22f, dark ? 0.3f : 0.15f, dread, s, "the woods");
        }
        if (!inTown(p)) {
            if (night) return scaled("drone_dread", 0.34f, 0.32f, dread, s, "the country at night");
            if (dark) return scaled("drone_dread", 0.18f, 0.2f, dread, s, "the country at dusk");
            // By day, out where nobody is: nothing at first, and later in the month, something faint.
            if (week >= 2 || Zones.zoneOf(p) != null && week >= 1) return scaled("drone_dread", 0.08f, 0.1f, dread, s, "the country by day");
            return new Drone(null, 0f, FADE_PLACE, "the country by day");
        }
        // The streets: nothing by day, and after dark only once the month's gone wrong.
        if (night && week >= 1) return scaled("drone_dread", 0.06f + 0.06f * week, 0.18f, dread, s, "town at night");
        if (dark && week >= 3) return scaled("drone_dread", 0.1f, 0.12f, dread, s, "town at dusk");
        return new Drone(null, 0f, FADE_PLACE, "town");
    }

    private static Drone scaled(String id, float base, float span, float dread, RunState s, String place) {
        float v = (base + span * dread) * DIFFICULTY[s.difficulty.ordinal()];
        return new Drone(id, MathHelper.clamp(v, 0f, 0.9f), FADE_PLACE, place);
    }

    private static final float[] DIFFICULTY = {0.85f, 1f, 1.08f, 1.15f};

    /** Which week of the month: 0 for the first, 3 for the last. */
    static int week(RunState s) {
        return MathHelper.clamp((s.day - 1) / 7, 0, 3);
    }

    /** How bad it's got, 0 to 1: the month wearing on, the dead, how much she knows you've been digging. */
    static float dread(RunState s) {
        float d = week(s) * 0.17f + Math.min(4, s.dead.size()) * 0.08f + Math.min(3, s.noticedStage) * 0.04f;
        if (s.difficulty == Difficulty.IMPOSSIBLE) d += 0.1f;
        return MathHelper.clamp(d, 0f, 1f);
    }

    static boolean inTown(ServerPlayerEntity p) {
        return p.getX() >= Town.MIN_X && p.getX() <= Town.MAX_X && p.getZ() >= Town.MIN_Z && p.getZ() <= Town.MAX_Z;
    }

    /** In the school buildings, under a roof. */
    static boolean inSchool(ServerPlayerEntity p) {
        return p.getX() > -640 && p.getX() < -520 && p.getZ() > -140 && p.getZ() < 15 && !p.getServerWorld().isSkyVisible(p.getBlockPos().up());
    }

    static void clear() {
        held.clear();
        for (Ear ear : ears.values()) ear.stale = true;
        showing = false;
    }

    // ------------------------------------------------------------------ developer testing

    /**
     * Developer testing only (KOKUHAKU_STAGE=v2atmos): late in the month after dark, round the places in turn, a
     * quarter of a minute each, with what's playing named on the action bar: home, the school, the streets, the
     * woods, the open country, and back into town.
     */
    static void dev(ServerPlayerEntity p, RunState s) {
        s.day = 22;
        s.minute = 21 * 60;
        s.markDirty();
        ServerWorld world = p.getServerWorld();
        world.setTimeOfDay(Schedule.worldTime(s.day, s.minute));
        RunManager.sendState(p, s);
        if (Talk.waiting(p)) Talk.choose(p, 0);
        showing = true;
        Town town = RunManager.town();
        Vec3d home = RunManager.bedsideOf(p, RunManager.homeFor(p, s));
        BlockPos foyer = town.graph.pos(town.foyer);
        BlockPos woods = ForestScares.thickest(world);
        BlockPos fields = Zones.devSpot(world, "paddies");
        Object[][] stops = {
                {"home", home},
                {"school", Vec3d.ofBottomCenter(foyer)},
                {"the street", new Vec3d(-647.5, 22, -60.5)},
                {"the woods", woods == null ? null : Vec3d.ofBottomCenter(woods)},
                {"the paddies", fields == null ? null : Vec3d.ofBottomCenter(fields)},
                {"the street again", new Vec3d(-647.5, 22, -60.5)},
        };
        int at = 0;
        for (Object[] stop : stops) {
            Vec3d to = (Vec3d) stop[1];
            if (to == null) {
                Kokuhaku.LOG.info("Atmosphere dev: nowhere for {}", stop[0]);
                continue;
            }
            RunManager.later(at, () -> {
                Kokuhaku.LOG.info("Atmosphere dev: to {}", stop[0]);
                world.getChunk(MathHelper.floor(to.x) >> 4, MathHelper.floor(to.z) >> 4);
                double y = stop[0].toString().startsWith("the woods") || stop[0].toString().startsWith("the paddies") ? Zones.ground(world, to.x, to.z) : to.y;
                p.teleport(world, to.x, y, to.z, p.getYaw(), 0f);
            });
            at += 300;
        }
        RunManager.later(at, () -> {
            showing = false;
            Kokuhaku.LOG.info("Atmosphere dev: done");
        });
    }
}
