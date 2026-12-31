package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.ModSounds;
import com.kokuhaku.block.LightBlocks;
import com.kokuhaku.entity.StudentEntity;
import com.kokuhaku.world.town.School;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * School in the daytime is school: bells, chalk, somebody's lunch. Nearly always. Once a day at most, and not every
 * day, something is wrong for a few seconds and then isn't, and nobody else seems to notice.
 *
 * The first week it's a classmate at her desk whose head follows you across the room, as far as a neck goes. The
 * second, the same, and one morning in homeroom the whole class turns round to look at you at once (Homeroom). The
 * third, the PA crackles and plays her song to you alone, or the lights go out down the corridor behind you, one
 * after another, nearer each time; and a head that follows you now goes further round than a head should. The fourth,
 * any of it, twice a day on the worst days; the register reads out the dead, and your name is cut into your desk
 * (Homeroom again).
 */
final class DayDread {
    private enum Kind { HEAD, PA, LIGHTS }

    /** The chance of something on a school day, by week, and how much more (or less) of it by difficulty. */
    private static final float[] CHANCE = {0.35f, 0.45f, 0.7f, 0.9f};
    private static final float[] BY_DIFFICULTY = {0.75f, 1f, 1.15f, 1.3f};
    /** The second one of a day in the last week, on Hard and up: this likely, and never sooner than this after the first. */
    private static final float SECOND_CHANCE = 0.5f;
    private static final int SECOND_AFTER = 120;
    /** From first period to the end of clubs. Nothing before the second day: nobody knows anybody yet. */
    private static final int FROM = Schedule.PERIOD_START[0] + 5, TO = Schedule.AFTER_SCHOOL + 60, FIRST_DAY = 2;
    private static final int CHECK_EVERY = 20;
    /** A head that follows you: who's near enough to notice, and how far round it goes, first weeks and last. */
    private static final double HEAD_NEAREST = 2.5, HEAD_FURTHEST = 10;
    private static final float NECK = 75f, TOO_FAR = 165f;
    private static final int HEAD_TICKS = 150, TURN_BACK = 30;
    /** Lights: how far back down the corridor, how many at most, and the gap between them going out. */
    private static final double LIGHTS_REACH = 22;
    private static final int LIGHTS_MOST = 7, LIGHTS_LEAST = 3, LIGHT_GAP = 8, DARK_FOR = 70;
    private static final int PA_SONG = 60;
    /** After no lights could be found around someone, how long before looking around them again: it's a big look. */
    private static final int LIGHTS_RETRY = 200;
    private static final Random RANDOM = new Random();

    /** Today's plan: the minutes something's due, and what. */
    private static int plannedOn = -1;
    private static final List<int[]> due = new ArrayList<>();

    private static final class Turner {
        final StudentEntity e;
        final ServerPlayerEntity p;
        final float neck, speed;
        final boolean ours;
        int left;
        boolean seen;

        Turner(StudentEntity e, ServerPlayerEntity p, float neck, float speed, int ticks, boolean ours) {
            this.e = e;
            this.p = p;
            this.neck = neck;
            this.speed = speed;
            this.left = ticks;
            this.ours = ours;
        }
    }

    private static final List<Turner> turners = new ArrayList<>();
    /** Lights put out, and what each was before: put back however the run ends, the server too. */
    private static final Map<BlockPos, BlockState[]> dark = new LinkedHashMap<>();
    private static ServerWorld darkWorld;
    private static boolean hooked = false;
    /** Server tick before which nobody's corridor is looked at again for lights, by player. */
    private static final Map<java.util.UUID, Integer> lightsNext = new java.util.HashMap<>();

    private DayDread() {
    }

    static void clear() {
        for (Turner t : turners) release(t);
        turners.clear();
        lightsBack();
        plannedOn = -1;
        due.clear();
        lightsNext.clear();
    }

    private static int week(RunState s) {
        return MathHelper.clamp((s.day - 1) / 7, 0, 3);
    }

    private static boolean quiet(RunState s) {
        return s.devoted || Living.active(s) || Kept.on(s) || Festival.on(s) || SkiTrip.today(s) || s.day > Schedule.DAYS || !Schedule.isSchoolDay(s.day);
    }

    // ------------------------------------------------------------------ the day

    private static void plan(RunState s) {
        plannedOn = s.day;
        due.clear();
        if (quiet(s) || s.day < FIRST_DAY) return;
        Random r = new Random(s.seed ^ s.day * 0x44524541L);
        int w = week(s);
        float chance = Math.min(1f, CHANCE[w] * BY_DIFFICULTY[s.difficulty.ordinal()]);
        if (r.nextFloat() >= chance) return;
        int at = FROM + r.nextInt(TO - FROM - SECOND_AFTER);
        due.add(new int[]{at, kind(w, r).ordinal()});
        if (w == 3 && s.difficulty.ordinal() >= 2 && r.nextFloat() < SECOND_CHANCE && at + SECOND_AFTER < TO) {
            due.add(new int[]{at + SECOND_AFTER + r.nextInt(TO - at - SECOND_AFTER), kind(w, r).ordinal()});
        }
        Kokuhaku.LOG.info("DayDread: day {} (week {}): {}", s.day, w + 1, due.stream().map(d -> Schedule.clock(d[0]) + " " + Kind.values()[d[1]]).toList());
    }

    /** What the week has in it. The first two, only a head turning; after that, anything. */
    private static Kind kind(int week, Random r) {
        if (week < 2) return Kind.HEAD;
        Kind[] open = {Kind.HEAD, Kind.PA, Kind.LIGHTS, Kind.PA, Kind.LIGHTS};
        return open[r.nextInt(open.length)];
    }

    static void tick(RunState s, List<ServerPlayerEntity> living, boolean playing, int ticks) {
        tickTurners();
        if (!playing || ticks % CHECK_EVERY != 0) return;
        if (plannedOn != s.day) plan(s);
        if (due.isEmpty() || quiet(s)) return;
        int[] next = due.get(0);
        if (s.minute < next[0]) return;
        if (s.minute > TO + 30) {
            // Nobody was anywhere it could happen. It waits for another day.
            due.remove(0);
            return;
        }
        List<ServerPlayerEntity> free = new ArrayList<>();
        for (ServerPlayerEntity p : living) if (free(p)) free.add(p);
        Collections.shuffle(free, RANDOM);
        Kind want = Kind.values()[next[1]];
        for (ServerPlayerEntity p : free) {
            if (happen(p, s, want)) {
                due.remove(0);
                return;
            }
        }
    }

    private static boolean free(ServerPlayerEntity p) {
        return inSchool(p) && !RunManager.inScene(p) && !RunManager.hushed(p) && !RunManager.inLesson(p) && !RunManager.isGhost(p) && !Talk.waiting(p)
                && !Homeroom.active(p) && !LunchScene.active(p) && !WalkScene.active(p) && turners.stream().noneMatch(t -> t.p == p) && dark.isEmpty();
    }

    /** Inside the school building, on any floor. */
    static boolean inSchool(ServerPlayerEntity p) {
        double x = p.getX(), z = p.getZ(), y = p.getY();
        return x >= School.WEST_X1 && x < School.EAST_X2 + 1 && z >= School.NORTH && z < School.SOUTH + 1 && y >= School.F1 - 1 && y < School.ROOF;
    }

    private static boolean happen(ServerPlayerEntity p, RunState s, Kind kind) {
        boolean late = week(s) >= 2;
        return switch (kind) {
            case HEAD -> head(p, late);
            case PA -> pa(p, s);
            case LIGHTS -> lightsHere(p) || head(p, late);
        };
    }

    // ------------------------------------------------------------------ a head that follows you

    /** At her desk, near enough to notice you, and doing nothing in particular. */
    private static boolean sittingFree(StudentEntity e, ServerPlayerEntity p) {
        if (!e.isSittingDown() || e.isAiDisabled() || e.isTalking() || e.isChatting() || e.isSpeaking() || e.isStaring() || e.isHeld() || e.isKeptClose()
                || e.getPeek() != 0 || e.getSkin() >= Roster.TOTAL || Townsfolk.isOne(e) || Teachers.isOne(e) || Years.isOne(e)) return false;
        for (Turner t : turners) if (t.e == e) return false;
        double d = e.distanceTo(p);
        return d >= HEAD_NEAREST && d <= HEAD_FURTHEST && p.canSee(e);
    }

    /** One of them, at her desk: her head comes round after you, slowly, and stays on you. Later in the month, too far round. */
    static boolean head(ServerPlayerEntity p, boolean tooFar) {
        List<StudentEntity> near = p.getServerWorld().getEntitiesByClass(StudentEntity.class, p.getBoundingBox().expand(HEAD_FURTHEST), e -> sittingFree(e, p));
        if (near.isEmpty()) return false;
        // Whoever's facing furthest away from you: the turn's the thing.
        near.sort(Comparator.comparingDouble(e -> -Math.abs(MathHelper.wrapDegrees(yawTo(e, p.getEyePos()) - e.bodyYaw))));
        StudentEntity e = near.get(0);
        e.getNavigation().stop();
        e.setAiDisabled(true);
        turners.add(new Turner(e, p, tooFar ? TOO_FAR : NECK, tooFar ? 3.2f : 2.4f, HEAD_TICKS, true));
        Fx.to(p).vignette(tooFar ? 0.3f : 0.15f, HEAD_TICKS).send();
        Kokuhaku.LOG.info("DayDread: {}'s head follows {}{}", e.getName().getString(), p.getGameProfile().getName(), tooFar ? ", too far round" : "");
        return true;
    }

    private static float yawTo(StudentEntity e, Vec3d at) {
        return (float) Math.toDegrees(Math.atan2(at.z - e.getZ(), at.x - e.getX())) - 90f;
    }

    private static void tickTurners() {
        Iterator<Turner> it = turners.iterator();
        while (it.hasNext()) {
            Turner t = it.next();
            // A scene's taken her over (homeroom, your table at lunch): she's theirs now.
            if (t.e.isRemoved() || t.p.isRemoved() || !t.e.isSittingDown() || t.e.isTalking() || Homeroom.holding(t.e) || LunchScene.holding(t.e)
                    || Homeroom.active(t.p) || LunchScene.active(t.p)) {
                release(t);
                it.remove();
                // Its edges darkening on you mustn't run on into whatever's taken over.
                unsettle(t.p);
                continue;
            }
            t.left--;
            float body = t.e.bodyYaw;
            float now = MathHelper.wrapDegrees(t.e.getHeadYaw() - body);
            float want, pitch;
            if (t.left > TURN_BACK) {
                Vec3d eye = t.p.getEyePos();
                want = MathHelper.clamp(MathHelper.wrapDegrees(yawTo(t.e, eye) - body), -t.neck, t.neck);
                double flat = Math.sqrt(t.e.squaredDistanceTo(eye.x, t.e.getEyeY(), eye.z));
                pitch = MathHelper.clamp((float) -Math.toDegrees(Math.atan2(eye.y - t.e.getEyeY(), flat)), -30f, 30f);
                // You saw it: you were looking straight at her while she looked at you.
                Vec3d to = t.e.getEyePos().subtract(t.p.getEyePos()).normalize();
                if (!t.seen && t.p.getRotationVec(1f).dotProduct(to) > 0.96 && Math.abs(MathHelper.wrapDegrees(want - now)) < 8f) t.seen = true;
            } else {
                want = 0f;
                pitch = 0f;
            }
            float step = t.left > TURN_BACK ? t.speed : t.speed * 2f;
            t.e.setHeadYaw(body + now + MathHelper.clamp(MathHelper.wrapDegrees(want - now), -step, step));
            t.e.setPitch(t.e.getPitch() + MathHelper.clamp(pitch - t.e.getPitch(), -step, step));
            if (t.left <= 0) {
                boolean girl = t.e.getSkin() < Roster.TOTAL && Roster.get(t.e.getSkin()).female();
                if (t.seen && !t.p.isRemoved()) Zones.murmur(t.p, t.neck > NECK ? "Nobody's neck goes round that far." : (girl ? "She" : "He") + " didn't blink. Not once.");
                release(t);
                it.remove();
            }
        }
    }

    /**
     * A scene's about to gather the class (homeroom, your table at lunch): every head that's following someone lets
     * go first. A turner has her AI off, and the scenes only look for students whose AI is on, so she'd be left out.
     */
    static void letGoAll() {
        Iterator<Turner> it = turners.iterator();
        while (it.hasNext()) {
            Turner t = it.next();
            release(t);
            it.remove();
            unsettle(t.p);
        }
    }

    private static void release(Turner t) {
        if (t.e.isRemoved()) return;
        t.e.setHeadYaw(t.e.bodyYaw);
        t.e.setPitch(0f);
        // Homeroom's got them all held for itself just now: it lets them go when it's done.
        if (t.ours && t.e.isAiDisabled() && !Homeroom.holding(t.e) && !LunchScene.holding(t.e)) t.e.setAiDisabled(false);
    }

    /** Something else has you now: a scene, a lesson, homeroom, lunch, somebody talking to you. */
    private static boolean taken(ServerPlayerEntity p) {
        return RunManager.inScene(p) || RunManager.inLesson(p) || Talk.waiting(p) || Homeroom.active(p) || LunchScene.active(p) || WalkScene.active(p);
    }

    /**
     * Takes what this put on your screen off it. Not inside a cutscene: that's started its own effects by now, and
     * would have them wiped too. It covers the screen itself anyway.
     */
    private static void unsettle(ServerPlayerEntity p) {
        if (p.isRemoved() || p.isDisconnected() || RunManager.inScene(p) || WalkScene.active(p)) return;
        Fx.clear(p);
    }

    /** Whether it's been cut short, marking it so if it has just now. */
    private static boolean cut(ServerPlayerEntity p, boolean[] cut) {
        if (!cut[0] && taken(p)) cut[0] = true;
        return cut[0];
    }

    // ------------------------------------------------------------------ the PA

    /** The speaker in the ceiling clicks on. Static, then a few bars of her song, then it clicks off. Only you hear it. */
    static boolean pa(ServerPlayerEntity p, RunState s) {
        Vec3d speaker = p.getEyePos().add(0, 2.2, 0);
        Sfx.at(p, SoundEvents.BLOCK_LEVER_CLICK, speaker, 0.5f, 0.6f);
        Sfx.at(p, ModSounds.STATIC_BURST, speaker, 0.7f, 0.9f);
        Fx.to(p).noise(0.15f, 16).send();
        // If a lesson, a scene or somebody talking to you takes over part way, it stops there: song, colour and all.
        boolean[] cut = {false};
        RunManager.later(14, () -> {
            if (p.isRemoved() || cut(p, cut)) return;
            Sfx.at(p, ModSounds.HER_LULLABY, speaker, 0.6f, 1f);
            Fx.to(p).desaturate(0.35f, PA_SONG + 10, 15).vignette(0.25f, PA_SONG + 10).send();
        });
        for (int at = 14 + 10; at < 14 + PA_SONG; at += 10) RunManager.later(at, () -> {
            if (!p.isRemoved() && !cut[0] && cut(p, cut)) {
                Sfx.stop(p, ModSounds.HER_LULLABY);
                unsettle(p);
            }
        });
        RunManager.later(14 + PA_SONG, () -> {
            if (p.isRemoved()) return;
            Sfx.stop(p, ModSounds.HER_LULLABY);
            if (cut[0] || cut(p, cut)) return;
            Sfx.at(p, ModSounds.STATIC_BURST, speaker, 0.5f, 1.2f);
            Sfx.at(p, SoundEvents.BLOCK_LEVER_CLICK, speaker, 0.5f, 0.5f);
            Fx.to(p).glitch(0.3f, 5).send();
        });
        RunManager.later(14 + PA_SONG + 40, () -> {
            if (!p.isRemoved() && !cut[0] && !taken(p)) Zones.murmur(p, "Nobody else looks up.");
        });
        Shadow.saw(s, "She got into the office and played you her song over the speakers. Only in the room you were in.");
        Kokuhaku.LOG.info("DayDread: the PA plays her song to {}", p.getGameProfile().getName());
        return true;
    }

    // ------------------------------------------------------------------ the lights

    /** The lights, unless there were none to put out around you a moment ago. */
    private static boolean lightsHere(ServerPlayerEntity p) {
        int now = p.server.getTicks();
        Integer next = lightsNext.get(p.getUuid());
        if (next != null && now < next) return false;
        if (lights(p)) {
            lightsNext.remove(p.getUuid());
            return true;
        }
        lightsNext.put(p.getUuid(), now + LIGHTS_RETRY);
        return false;
    }

    /** Down the corridor behind you the lights go out, one at a time, each nearer than the last. Then they're on again. */
    static boolean lights(ServerPlayerEntity p) {
        if (PowerGrid.out() || !dark.isEmpty()) return false;
        ServerWorld world = p.getServerWorld();
        Vec3d look = p.getRotationVec(1f);
        Vec3d flat = new Vec3d(look.x, 0, look.z);
        if (flat.lengthSquared() < 1e-4) return false;
        flat = flat.normalize();
        BlockPos at = p.getBlockPos();
        int r = (int) LIGHTS_REACH;
        List<BlockPos> behind = new ArrayList<>();
        for (BlockPos q : BlockPos.iterate(at.getX() - r, at.getY() + 1, at.getZ() - r, at.getX() + r, at.getY() + 5, at.getZ() + r)) {
            BlockState st = world.getBlockState(q);
            if (!LightBlocks.isLight(st) || LightBlocks.level(st) < 15 || st.getBlock() instanceof com.kokuhaku.block.MachineBlock) continue;
            Vec3d to = Vec3d.ofCenter(q).subtract(p.getPos());
            Vec3d along = new Vec3d(to.x, 0, to.z);
            if (along.length() > LIGHTS_REACH || along.dotProduct(flat) > -1.5) continue;
            // In the same corridor, more or less: not off to one side through a wall.
            if (along.subtract(flat.multiply(along.dotProduct(flat))).length() > 3.5) continue;
            behind.add(q.toImmutable());
        }
        if (behind.size() < LIGHTS_LEAST) return false;
        // The furthest first, coming up the corridor towards you.
        behind.sort(Comparator.comparingDouble(q -> -q.getSquaredDistance(p.getPos())));
        if (behind.size() > LIGHTS_MOST) behind = behind.subList(behind.size() - LIGHTS_MOST, behind.size());
        hook();
        darkWorld = world;
        List<BlockPos> order = new ArrayList<>(behind);
        for (int i = 0; i < order.size(); i++) {
            BlockPos q = order.get(i);
            boolean last = i == order.size() - 1;
            RunManager.later(i * LIGHT_GAP, () -> {
                BlockState was = world.getBlockState(q);
                if (!LightBlocks.isLight(was) || dark.containsKey(q)) return;
                BlockState off = LightBlocks.at(was, 0);
                dark.put(q, new BlockState[]{was, off});
                world.setBlockState(q, off, Block.NOTIFY_LISTENERS | Block.FORCE_STATE);
                if (!p.isRemoved()) Sfx.at(p, SoundEvents.BLOCK_LEVER_CLICK, Vec3d.ofCenter(q), 0.7f, 0.5f);
                if (last && !p.isRemoved() && !taken(p)) {
                    Sfx.heartbeat(p, false);
                    Fx.to(p).vignette(0.4f, DARK_FOR + 20).desaturate(0.3f, DARK_FOR + 10, 10).send();
                }
            });
        }
        RunManager.later(order.size() * LIGHT_GAP + DARK_FOR, () -> {
            boolean any = !dark.isEmpty();
            lightsBack();
            if (any && !p.isRemoved()) {
                Sfx.at(p, SoundEvents.BLOCK_LEVER_CLICK, p.getEyePos().add(0, 2, 0), 0.6f, 1.1f);
                if (!taken(p)) Zones.murmur(p, "The lights come back on, all at once. There's nobody in the corridor.");
            }
        });
        Kokuhaku.LOG.info("DayDread: {} lights go out behind {}", order.size(), p.getGameProfile().getName());
        return true;
    }

    /** Every light put out, as it was, as long as nothing else has changed it since. */
    private static void lightsBack() {
        if (darkWorld != null) {
            for (Map.Entry<BlockPos, BlockState[]> e : dark.entrySet()) {
                BlockPos q = e.getKey();
                if (!darkWorld.isChunkLoaded(q.getX() >> 4, q.getZ() >> 4)) continue;
                if (darkWorld.getBlockState(q).equals(e.getValue()[1])) darkWorld.setBlockState(q, e.getValue()[0], Block.NOTIFY_LISTENERS | Block.FORCE_STATE);
            }
        }
        dark.clear();
    }

    /** If the server stops while they're out, they're put back first, so the save never keeps a dark corridor. */
    private static void hook() {
        if (hooked) return;
        hooked = true;
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            lightsBack();
            darkWorld = null;
        });
    }

    // ------------------------------------------------------------------ testing

    /**
     * Developer testing only. KOKUHAKU_STAGE=v2head (v2headfar for the too-far kind), v2pa or v2lights does it to you
     * now, wherever you are (go and stand by a desk, or in a corridor with the lights on: it tries every few seconds
     * until it can). v2stare, v2register and v2desk are homeroom's: you're put in 2-A just before the bell. v2phone is
     * her texts by week. v2assembly is the special assembly, where you stand.
     */
    static void dev(ServerPlayerEntity p, RunState s, String stage) {
        switch (stage) {
            case "v2stare" -> Homeroom.devDread(p, s, 0);
            case "v2register" -> Homeroom.devDread(p, s, 1);
            case "v2desk" -> Homeroom.devDread(p, s, 2);
            case "v2texts" -> Phone.devWeeks(p.server, s);
            case "v2assembly" -> Turning.devAssembly(p, s);
            default -> devTry(p, s, stage, 0);
        }
    }

    private static void devTry(ServerPlayerEntity p, RunState s, String stage, int tries) {
        if (p.isRemoved() || tries > 60) return;
        if (DevProbe.SEATED && (stage.equals("v2head") || stage.equals("v2headfar")) && !DevProbe.nearSeated(p)) Kokuhaku.LOG.info("DayDread dev: nobody seated to stand by");
        boolean done = switch (stage) {
            case "v2head" -> head(p, false);
            case "v2headfar" -> head(p, true);
            case "v2pa" -> pa(p, s);
            case "v2lights" -> lights(p);
            default -> true;
        };
        Kokuhaku.LOG.info("DayDread dev: {} {}", stage, done ? "done" : "not here, trying again");
        if (!done) RunManager.later(100, () -> devTry(p, s, stage, tries + 1));
        else if (!stage.equals("v2pa")) RunManager.later(400, () -> devTry(p, s, stage, tries + 1));
    }
}
