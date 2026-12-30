package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.entity.StudentEntity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * Something wrong in the way she moves, and it gets worse. The first week, nothing. The second, a look at you held a
 * beat too long. The third, her head going over further than a neck goes, and moments when she's perfectly still while
 * everyone round her is moving. The last, after dark, the faintest light in her eyes; and in a crowd, when you turn
 * round, she's facing you.
 *
 * Like everything else about her, it's never proof. A few other girls are like it too, some days and not others, and
 * more of them the harder the run. It's her every day. The client draws it all (Mannerisms, StudentRenderer) from the
 * bits in StudentEntity.presence(); this only decides who, and when.
 */
public final class Presence {
    private static final int CHECK_EVERY = 20;
    /** Other girls like it, besides her, by difficulty; and the chance each of them is, on any one day. */
    private static final int[] DECOYS = {1, 2, 3, 4};
    private static final float DECOY_DAY = 0.55f;
    /** When it's dark enough for her eyes. */
    private static final int DARK_FROM = Schedule.EVENING + 60, DARK_UNTIL = Schedule.WAKE;
    /** Turning to face you in a crowd: one in this many checks, by difficulty, how long before she can again, and how long she holds it. */
    private static final int[] FACE_ONE_IN = {40, 30, 22, 16};
    private static final int FACE_REST = 20 * 60, FACE_FOR = 20 * 15;
    /** How near you she has to be, how many have to be round her to call it a crowd, and how far round her that is. */
    private static final double FACE_NEAREST = 3, FACE_FURTHEST = 14, CROWD_REACH = 6;
    private static final int CROWD = 3;
    /** Behind you: how far round from where you're looking. */
    private static final double BEHIND = -0.25;
    private static final Random RANDOM = new Random();

    private static final class Facing {
        final StudentEntity girl;
        final ServerPlayerEntity on;
        boolean seen;

        Facing(StudentEntity girl, ServerPlayerEntity on) {
            this.girl = girl;
            this.on = on;
        }
    }

    private static final List<Facing> facing = new ArrayList<>();
    /** When each girl last turned to someone, by skin. */
    private static final java.util.Map<Integer, Integer> rested = new java.util.HashMap<>();

    /** Developer testing only: these girls get it all, whatever the day, for this many more ticks of the run. */
    private static final Set<Integer> devGirls = new HashSet<>();
    private static int devLeft = 0, devWeek = 4;

    private Presence() {
    }

    public static void clear() {
        for (Facing f : facing) if (!f.girl.isRemoved()) f.girl.stopFacing();
        facing.clear();
        rested.clear();
        devGirls.clear();
        devLeft = 0;
    }

    /** Which week of the month it is, 1 to 4 (the last two days count as the fourth). */
    public static int week(RunState s) {
        return Math.min(4, Math.max(1, (s.day - 1) / 7 + 1));
    }

    /** Whether any of it is to be had today: not once she has you, or you her, or the month's over. */
    static boolean allowed(RunState s) {
        return s.started && s.day >= 1 && s.day <= Schedule.DAYS && !s.devoted && !Living.active(s) && !Kept.on(s);
    }

    static boolean dark(RunState s) {
        return s.minute >= DARK_FROM || s.minute < DARK_UNTIL;
    }

    /** What's wrong with her this week, and this time of day. */
    public static int flags(int week, boolean dark) {
        int f = 0;
        if (week >= 2) f |= StudentEntity.LINGERS;
        if (week >= 3) f |= StudentEntity.BENDS | StudentEntity.STILLS;
        if (week >= 4 && dark) f |= StudentEntity.EYES;
        return f;
    }

    /** Her, every one of her still out there; and today's other girls, who aren't. */
    static Set<Integer> who(RunState s) {
        Set<Integer> out = new HashSet<>();
        for (int y : s.mystery().yanderes) if (!s.caught.contains(y) && !s.dead.contains(y)) out.add(y);
        List<Integer> girls = new ArrayList<>();
        for (int i : Roster.active(s.party.size())) if (i < Roster.GIRLS && Roster.get(i).female() && !s.mystery().isYandere(i) && !s.dead.contains(i)) girls.add(i);
        // The same few girls all run, so one of them can keep it up for days; but not every day, as she does.
        Collections.shuffle(girls, new Random(s.seed ^ 0x50524553L));
        int decoys = Math.min(girls.size(), DECOYS[Math.min(DECOYS.length - 1, s.difficulty.ordinal())]);
        for (int k = 0; k < decoys; k++) {
            int g = girls.get(k);
            if (new Random(s.seed ^ s.day * 0x2F1BL ^ (g + 1) * 0x9E3779B97F4A7C15L).nextFloat() < DECOY_DAY) out.add(g);
        }
        return out;
    }

    static void tick(MinecraftServer server, RunState s, List<ServerPlayerEntity> living, boolean playing, int ticks) {
        tickFacing(s);
        // Counted down on the run's own clock, the same one RunManager.later() keeps, so the two end together.
        if (devLeft > 0) devLeft--;
        if (ticks % CHECK_EVERY != 0) return;
        boolean on = playing && allowed(s);
        boolean dev = devLeft > 0;
        int flags = on ? flags(week(s), dark(s)) : 0;
        Set<Integer> who = on && flags != 0 ? who(s) : Set.of();
        List<StudentEntity> flagged = new ArrayList<>();
        for (StudentEntity e : server.getOverworld().getEntitiesByType(Kokuhaku.STUDENT, e -> e.getPeek() == 0 && !com.kokuhaku.world.MenuRoom.holds(e) && !Townsfolk.isOne(e))) {
            int mine = dev && devGirls.contains(e.getSkin()) ? flags(devWeek, true) : who.contains(e.getSkin()) ? flags : 0;
            // Out with you after dark, on a date, she's only a girl you're seeing.
            if (!dev && e.getSkin() == s.dating) mine &= ~StudentEntity.EYES;
            e.setPresence(mine);
            if (mine != 0) flagged.add(e);
        }
        // Turning round to you is the last week's, after dark, with the eyes.
        if (on && week(s) >= 4 && dark(s) || dev && devWeek >= 4) lookForCrowds(s, living, flagged, ticks, dev);
    }

    /** Free to turn round to you: standing about, doing nothing in particular, and nothing else has her. */
    private static boolean free(StudentEntity e) {
        return !e.hasRoute() && !e.isSittingDown() && !e.isChatting() && !e.isSpeaking() && !e.isTalking() && !e.isHeld() && !e.isKeptClose()
                && !e.isStaring() && !e.isFacing() && !e.inLine() && e.doing() == StudentEntity.NOTHING && !e.isAiDisabled() && !e.hasVehicle() && !e.isCatchingUp();
    }

    private static boolean behind(ServerPlayerEntity p, StudentEntity e) {
        Vec3d to = e.getEyePos().subtract(p.getEyePos()).normalize();
        return p.getRotationVec(1f).dotProduct(to) < BEHIND;
    }

    private static void lookForCrowds(RunState s, List<ServerPlayerEntity> living, List<StudentEntity> flagged, int ticks, boolean dev) {
        int oneIn = FACE_ONE_IN[Math.min(FACE_ONE_IN.length - 1, s.difficulty.ordinal())];
        for (StudentEntity e : flagged) {
            if (!dev && !free(e) || dev && (e.isFacing() || e.isSittingDown())) continue;
            Integer last = rested.get(e.getSkin());
            if (last != null && ticks - last < (dev ? 20 * 12 : FACE_REST)) continue;
            if (!dev && RANDOM.nextInt(oneIn) != 0) continue;
            ServerPlayerEntity p = nearest(e, living);
            if (p == null || RunManager.inScene(p) || RunManager.hushed(p) || Talk.waiting(p) || !behind(p, e)) continue;
            int crowd = e.getWorld().getEntitiesByClass(StudentEntity.class, e.getBoundingBox().expand(CROWD_REACH), o -> o != e && o.getPeek() == 0).size();
            if (crowd < CROWD && !dev) continue;
            e.faceWhenUnseen(p, FACE_FOR);
            facing.add(new Facing(e, p));
            rested.put(e.getSkin(), ticks);
            Kokuhaku.LOG.info("Presence: {} turns to face {} ({} round her)", Roster.get(e.getSkin()).firstName(), p.getGameProfile().getName(), crowd);
        }
    }

    private static ServerPlayerEntity nearest(StudentEntity e, List<ServerPlayerEntity> living) {
        ServerPlayerEntity best = null;
        double closest = Double.MAX_VALUE;
        for (ServerPlayerEntity p : living) {
            if (p.isSpectator() || p.getWorld() != e.getWorld()) continue;
            double d = p.squaredDistanceTo(e);
            if (d < FACE_NEAREST * FACE_NEAREST || d > FACE_FURTHEST * FACE_FURTHEST || d >= closest) continue;
            closest = d;
            best = p;
        }
        return best;
    }

    /** The moment you turn round and she's there, facing you: your heart, and the edges of everything closing in a little. */
    private static void tickFacing(RunState s) {
        Iterator<Facing> it = facing.iterator();
        while (it.hasNext()) {
            Facing f = it.next();
            if (f.girl.isRemoved() || f.on.isRemoved() || !f.girl.isFacing()) {
                it.remove();
                continue;
            }
            // A scene or a conversation takes you away from her: she lets it go, and you never knew.
            if (RunManager.inScene(f.on) || RunManager.hushed(f.on) || Talk.waiting(f.on)) {
                f.girl.stopFacing();
                it.remove();
                continue;
            }
            if (f.seen || !f.girl.seenBy(f.on)) continue;
            f.seen = true;
            Fx.to(f.on).sound("kokuhaku:v2.heartbeat_slow", 0.55f, 0.94f).vignette(0.32f, 70).send();
        }
    }

    /**
     * Developer testing only (KOKUHAKU_STAGE=v2presence): the nearest few girls get the lot, every week's worth, for
     * three minutes, stood in a loose crowd in front of you with some of the others. Turn your back on them and wait.
     * KOKUHAKU_WEEK=2 or 3 shows just that week's (nobody turns round to you before the fourth). Eyes need the dark: KOKUHAKU_NIGHT=1 sets the
     * clock to night first.
     */
    static void dev(ServerPlayerEntity p, RunState s) {
        String weekEnv = System.getenv("KOKUHAKU_WEEK");
        int week = weekEnv == null ? 4 : Math.max(2, Math.min(4, Integer.parseInt(weekEnv.trim())));
        s.day = week == 4 ? 25 : week == 3 ? 17 : 10;
        if ("1".equals(System.getenv("KOKUHAKU_NIGHT"))) {
            s.minute = 21 * 60;
            p.getServerWorld().setTimeOfDay(Schedule.worldTime(s.day, s.minute));
        }
        RunManager.sendState(p, s);
        List<StudentEntity> near = new ArrayList<>(p.getServerWorld().getEntitiesByClass(StudentEntity.class, p.getBoundingBox().expand(400),
                e -> e.getSkin() < Roster.TOTAL && e.getPeek() == 0 && !Townsfolk.isOne(e) && !e.isAiDisabled()));
        near.sort(java.util.Comparator.comparingDouble(e -> e.squaredDistanceTo(p)));
        List<StudentEntity> girls = new ArrayList<>(), others = new ArrayList<>();
        for (StudentEntity e : near) {
            if (Roster.get(e.getSkin()).female() && girls.size() < 3) girls.add(e);
            else if (others.size() < 6) others.add(e);
        }
        Vec3d facingWay = Vec3d.fromPolar(0f, p.getYaw()).multiply(1, 0, 1).normalize();
        Vec3d side = new Vec3d(-facingWay.z, 0, facingWay.x);
        List<StudentEntity> crowd = new ArrayList<>(others);
        crowd.addAll(Math.min(1, crowd.size()), girls);
        for (int i = 0; i < crowd.size(); i++) {
            StudentEntity e = crowd.get(i);
            Vec3d at = p.getPos().add(facingWay.multiply(5 + (i % 3) * 1.3)).add(side.multiply((i / 3 - 1) * 1.7 + (i % 2) * 0.4));
            e.placeAt("", at);
            e.setHeld(true);
        }
        devGirls.clear();
        devWeek = week;
        for (StudentEntity g : girls) devGirls.add(g.getSkin());
        devLeft = 20 * 180;
        for (StudentEntity g : girls) {
            g.setPresence(flags(week, true));
            Kokuhaku.LOG.info("Presence: {} has week {}'s (flags {})", Roster.get(g.getSkin()).firstName(), week, flags(week, true));
        }
        RunManager.later(20 * 180, () -> {
            for (StudentEntity e : crowd) if (!e.isRemoved()) {
                e.setHeld(false);
                e.stopFacing();
            }
            devGirls.clear();
            devLeft = 0;
            Kokuhaku.LOG.info("Presence: dev over");
        });
    }

    /**
     * Developer testing only (KOKUHAKU_STAGE=v2figure): the last week, after dark, a shape stood out in front of you,
     * coming a little closer every second until it's almost on you, then gone. Its edge, its eyes, and how it won't
     * hold still close to.
     */
    static void devFigure(ServerPlayerEntity p, RunState s) {
        s.day = 25;
        s.minute = 21 * 60;
        p.getServerWorld().setTimeOfDay(Schedule.worldTime(s.day, s.minute));
        RunManager.sendState(p, s);
        StudentEntity e = Kokuhaku.STUDENT.create(p.getServerWorld());
        if (e == null) return;
        Vec3d way = Vec3d.fromPolar(0f, p.getYaw()).multiply(1, 0, 1).normalize();
        Vec3d at = p.getPos().add(way.multiply(8));
        float yaw = p.getYaw() + 180f;
        e.refreshPositionAndAngles(at.x, p.getY(), at.z, yaw, 0f);
        e.setBodyYaw(yaw);
        e.setHeadYaw(yaw);
        e.setSkin(s.freeYandere());
        e.setPeek(StudentEntity.SILHOUETTE);
        e.setAiDisabled(true);
        p.getServerWorld().spawnEntity(e);
        Kokuhaku.LOG.info("Presence: a figure stands 8 blocks out");
        for (int step = 1; step <= 14; step++) {
            double away = 8 - step * 0.42;
            RunManager.later(40 + step * 20, () -> {
                if (e.isRemoved()) return;
                Vec3d to = p.getPos().add(way.multiply(away));
                e.refreshPositionAndAngles(to.x, p.getY(), to.z, yaw, 0f);
            });
        }
        RunManager.later(40 + 15 * 20 + 100, () -> {
            e.discard();
            Kokuhaku.LOG.info("Presence: the figure's gone");
        });
    }
}
