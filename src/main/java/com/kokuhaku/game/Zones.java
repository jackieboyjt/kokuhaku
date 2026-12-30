package com.kokuhaku.game;

import com.kokuhaku.Difficulty;
import com.kokuhaku.Kokuhaku;
import com.kokuhaku.entity.StudentEntity;
import com.kokuhaku.game.Roster.Student;
import com.kokuhaku.world.MenuRoom;
import com.kokuhaku.world.terrain.ChinetsuTerrain;
import com.kokuhaku.world.terrain.LandShape;
import com.kokuhaku.world.terrain.TownMask;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.nbt.StringNbtReader;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Heightmap;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * The places out past the edge of town where nobody has a reason to be: the woods on the hills, the paddies, the
 * river, the shrines, the shore, the railway line. Most of the time nothing happens there. Now and then something
 * does, and mostly it's only something: a sound, a figure, a thing left where you'd find it. Once in a long while,
 * if you're out there on your own and nobody would see, it's her.
 *
 * Each place says how to tell you're in it, cheaply, and what can happen there. This runs the rest: how often,
 * what's already been found this run, the figures and footsteps, and the warning before she comes for you, which
 * is always long enough to get out, back to the road or to people.
 */
final class Zones {
    /** Figures, footsteps and hunts move every STEP ticks; where you are is only worked out every SENSE. */
    private static final int STEP = 5, SENSE = 20, SWEEP = 400;
    /** Gone this many senses in a row before you've left: a gap in the trees isn't leaving the woods. */
    private static final int MISSES_TO_LEAVE = 4;
    /** Quiet after you get there, then this long between one thing and the next. In ticks. */
    private static final int FIRST_FROM = 900, FIRST_MORE = 1500, GAP_FROM = 2400, GAP_MORE = 3000;
    /** How often nothing happens when something could. */
    private static final int NOTHING = 6;
    /** How hard she's after you, by difficulty: her weight among the things that could happen, and the seconds of warning. */
    private static final int[] HUNT_WEIGHT = {1, 2, 3, 4};
    private static final int[] WARNING_SECONDS = {32, 26, 22, 18};
    /** On Easy she doesn't come out here for you until the first week's half gone. */
    private static final int EASY_FROM_DAY = 4;
    /** Figures: how long they stand there, how close you get, and how long you have to look straight at them. */
    private static final int FIGURE_LASTS = 700, LOOK_TICKS = 10, TURN_DEGREES = 9;
    private static final double FIGURE_NEAR = 13, LOOKED_AT = 0.975;
    /** Footsteps behind you: how far behind, how long they keep it up, and how far apart. */
    private static final int ECHO_DELAY = 7, STOPPED_TICKS = 20;
    private static final double BEHIND = 6.5, STRIDE = 1.6;
    /** A thing left for you goes when nobody's come for it in this long, once nobody's near. */
    private static final int FIND_LASTS = 20 * 60 * 6;
    private static final String TAG = "kokuhaku_zone";
    static final Random RANDOM = new Random();

    /** Once a run each: kept in RunState.zonesSeen, so a Continue doesn't lay them out a second time. */
    static final int CARVING = 1, RIBBON = 1 << 1, CLIP = 1 << 2, SHOES = 1 << 3, EMA = 1 << 4, OFFERING = 1 << 5,
            BOTTLE = 1 << 6, HAIRPIN = 1 << 7, TALLY = 1 << 8;

    /** Developer testing only: everything comes quickly, in order. */
    static final boolean TESTING = "zones".equals(System.getenv("KOKUHAKU_STAGE"));

    /** One kind of place, and what can happen there. */
    abstract static class Zone {
        final String name;

        Zone(String name) {
            this.name = name;
        }

        /** Whether you're in it now. Called about once a second for each player out of town, so it has to be cheap. */
        abstract boolean holds(ServerPlayerEntity p, Visit v);

        /** What could happen to you here, now, each with how likely it is against the others. */
        abstract void events(Ctx c, List<Event> out);

        /** Whether she'd come for you here, now. Never in the open in daylight. */
        boolean huntable(Ctx c) {
            return false;
        }

        /** What you hear first, and then what you hear when she's close. */
        Signs signs() {
            return null;
        }

        /** Developer testing only: somewhere to stand in it. */
        abstract BlockPos devSpot(ServerWorld world);

        /** Developer testing only: the hour to show it at. */
        int devMinute() {
            return Schedule.EVENING + 30;
        }
    }

    record Event(String id, int weight, Consumer<Ctx> run) {
    }

    /** The warning before she comes: a sound and a line, twice, and what's said if you get away. */
    record Signs(SoundEvent first, String firstLine, SoundEvent second, String secondLine, SoundEvent steps, String gaveUp, String shadow) {
    }

    /** What's going on for one player out there. */
    static final class Visit {
        Zone zone;
        int index, inside, next, missed;
        /** Whatever the place needs to remember: the gate you're by, say. */
        BlockPos anchor;
        StudentEntity figure;
        int figureSince, lookedFor, awayFor, figureMode;
        float figureYaw;
        int echoUntil, stoppedFor;
        SoundEvent echoSound;
        Vec3d lastStep, lastPos;
        /** 0 for none, then 1 and 2 as she comes closer. */
        int hunt, huntSince;
        final List<String> forced = new ArrayList<>();
    }

    /** Who, where, and when: everything an event needs. */
    record Ctx(ServerPlayerEntity p, RunState s, Visit v) {
        ServerWorld world() {
            return p.getServerWorld();
        }

        /** Between late afternoon and the dark: the hour for things in the fields. */
        boolean dusk() {
            return s.minute >= Schedule.EVENING - 60 && s.minute < 20 * 60 + 30;
        }

        boolean night() {
            return Townsfolk.night(s.minute);
        }

        boolean dark() {
            return dusk() || night();
        }

        boolean seen(int bit) {
            return (s.zonesSeen & bit) != 0 || placed(bit);
        }
    }

    /** Something left for you to find, and what happens when you do. */
    private record Find(BlockPos at, double reach, int bit, List<Entity> props, BiConsumer<ServerPlayerEntity, RunState> found, int until) {
    }

    private static final List<Zone> ZONES = List.of(new SkiGrounds(), new HospitalGrounds(), new HillShrine(), new TrackSide(), new Riverbank(), new Shore(), new Paddies(), new Woods(), new Minamidai());
    private static final Map<UUID, Visit> visits = new HashMap<>();
    private static final List<Find> finds = new ArrayList<>();
    /** Everything put out here, so anything of ours that isn't can be tidied away. */
    private static final Set<Entity> mine = new HashSet<>();
    private static List<ServerPlayerEntity> living = List.of();
    private static LandShape land;
    private static Boolean country;
    static int ticks = 0;

    private Zones() {
    }

    static void clear() {
        visits.values().forEach(v -> vanish(v, false));
        visits.clear();
        finds.clear();
        mine.forEach(Entity::discard);
        mine.clear();
        country = null;
        ticks = 0;
    }

    /** The shape of the land, the same as the one it was made with. Null if this world wasn't made that way. */
    static LandShape land(ServerWorld world) {
        if (country == null) {
            country = world.getChunkManager().getChunkGenerator() instanceof ChinetsuTerrain;
            if (country && land == null) land = new LandShape(ChinetsuTerrain.SEED);
        }
        return country ? land : null;
    }

    /** Out in the new country, at least this far from anywhere the map has. */
    static boolean wild(ServerPlayerEntity p, double from) {
        return land(p.getServerWorld()) != null && TownMask.current().distance(p.getBlockX(), p.getBlockZ()) >= from;
    }

    /** The place out here this player's in, by name ("woods", "paddies"...), or null. */
    static String zoneOf(ServerPlayerEntity p) {
        Visit v = visits.get(p.getUuid());
        return v == null || v.zone == null ? null : v.zone.name;
    }

    /** How close she is, if she's coming for this player out here: 0 not at all, 1 coming, 2 close. */
    static int huntOf(ServerPlayerEntity p) {
        Visit v = visits.get(p.getUuid());
        return v == null ? 0 : v.hunt;
    }

    /** Developer testing only: somewhere to stand in the named place. */
    static BlockPos devSpot(ServerWorld world, String zone) {
        for (Zone z : ZONES) if (z.name.equals(zone)) return z.devSpot(world);
        return null;
    }

    /** Anything going on that nothing out here should walk into. */
    private static boolean busy(ServerPlayerEntity p, RunState s) {
        return RunManager.inScene(p) || Talk.waiting(p) || p.hasVehicle() || p.isSpectator() || RunManager.isGhost(p) || MenuRoom.holds(p)
                || Chase.active(p) || NightTrail.active(p) || Outage.hunting(p) || WalkScene.active(p) || Ward.isAdmitted(p) || s.status != RunState.Status.PLAYING;
    }

    static void tick(RunState s, List<ServerPlayerEntity> players) {
        if (++ticks % STEP != 0) return;
        living = players;
        forgetTheGone(players);
        if (Living.active(s) || Kept.on(s)) {
            // Nothing out here while she has you: and nothing left standing about, frozen, while she does.
            for (Visit v : visits.values()) vanish(v, false);
            return;
        }
        for (int i = 0; i < players.size(); i++) {
            ServerPlayerEntity p = players.get(i);
            Visit v = visits.computeIfAbsent(p.getUuid(), k -> new Visit());
            v.index = i;
            Ctx c = new Ctx(p, s, v);
            if (TESTING && ticks % 200 == 0) Kokuhaku.LOG.info("Zones check: scene {} talk {} riding {} in {} at {}", RunManager.inScene(p), Talk.waiting(p), p.hasVehicle(), v.zone == null ? "nothing" : v.zone.name, p.getBlockPos().toShortString());
            if (busy(p, s)) {
                leave(c, true);
                continue;
            }
            // Each player's turn to be looked at comes round on its own beat, so a party doesn't all land on one tick.
            if ((ticks / STEP + i) % (SENSE / STEP) == 0) sense(c);
            if (v.zone == null) continue;
            v.inside += STEP;
            figure(c);
            echo(c);
            hunt(c);
            if (ticks >= v.next && v.hunt == 0) happen(c);
        }
        finds(s, players);
        if (ticks % SWEEP == 0) sweep(players);
    }

    /**
     * Anyone no longer among the living (taken, or gone from the game): whatever was out there for them goes too,
     * or it would stand there for the rest of the session where everyone else can see it.
     */
    private static void forgetTheGone(List<ServerPlayerEntity> players) {
        if (visits.isEmpty()) return;
        Set<UUID> here = new HashSet<>();
        for (ServerPlayerEntity p : players) here.add(p.getUuid());
        visits.entrySet().removeIf(e -> {
            if (here.contains(e.getKey())) return false;
            Visit v = e.getValue();
            vanish(v, false);
            v.hunt = 0;
            v.echoUntil = 0;
            return true;
        });
    }

    /** Where you are now, and what changes if that's somewhere new. */
    private static void sense(Ctx c) {
        Visit v = c.v();
        Zone now = null;
        for (Zone z : ZONES) {
            if (z.holds(c.p(), v)) {
                now = z;
                break;
            }
        }
        if (now == v.zone) {
            v.missed = 0;
            return;
        }
        if (now == null && v.zone != null && ++v.missed < MISSES_TO_LEAVE) return;
        if (v.zone != null) leave(c, false);
        v.missed = 0;
        if (now == null) return;
        v.zone = now;
        v.inside = 0;
        // Stepping out and straight back in doesn't hurry anything up.
        v.next = Math.max(v.next, ticks + (TESTING ? 60 : FIRST_FROM + RANDOM.nextInt(FIRST_MORE)));
        if (TESTING || System.getenv("KOKUHAKU_BOT") != null) Kokuhaku.LOG.info("{} is in the {} at {}", c.p().getGameProfile().getName(), now.name, c.p().getBlockPos().toShortString());
    }

    private static void leave(Ctx c, boolean busy) {
        Visit v = c.v();
        if (v.hunt > 0) callOff(c, busy);
        vanish(v, false);
        v.echoUntil = 0;
        if (v.zone != null && !busy && TESTING) Kokuhaku.LOG.info("{} left the {}", c.p().getGameProfile().getName(), v.zone.name);
        if (busy) return;
        v.zone = null;
        v.anchor = null;
    }

    // ------------------------------------------------------------------ what happens

    private static void happen(Ctx c) {
        Visit v = c.v();
        List<Event> could = new ArrayList<>();
        v.zone.events(c, could);
        if (huntable(c)) {
            int weight = HUNT_WEIGHT[c.s().difficulty.ordinal()] * (c.night() ? 2 : 1);
            could.add(new Event("hunt", weight, Zones::startHunt));
        }
        // Later in the month, things come round sooner, and less often come to nothing.
        int week = Atmosphere.week(c.s());
        v.next = ticks + (TESTING ? 200 : (int) ((GAP_FROM + RANDOM.nextInt(GAP_MORE)) * (1 - 0.12 * week)));
        Event pick = null;
        if (!v.forced.isEmpty()) {
            String want = v.forced.remove(0);
            pick = could.stream().filter(e -> e.id().equals(want)).findFirst().orElse(null);
            if (pick == null) Kokuhaku.LOG.info("Zone event {} can't happen in the {} now", want, v.zone.name);
        } else {
            int total = NOTHING - week;
            for (Event e : could) total += e.weight();
            int roll = RANDOM.nextInt(total);
            for (Event e : could) {
                if ((roll -= e.weight()) < 0) {
                    pick = e;
                    break;
                }
            }
        }
        if (pick == null) return;
        Kokuhaku.LOG.info("In the {}: {} for {}", v.zone.name, pick.id(), c.p().getGameProfile().getName());
        pick.run().accept(c);
    }

    /** Said quietly, at the bottom of the screen: something you notice, not something that happens to you. */
    static void murmur(ServerPlayerEntity p, String line) {
        p.sendMessage(Text.literal(line).formatted(Formatting.GRAY, Formatting.ITALIC), true);
        if (TESTING || System.getenv("KOKUHAKU_BOT") != null) Kokuhaku.LOG.info("Murmured: {}", line);
    }

    static String pick(String... lines) {
        return lines[RANDOM.nextInt(lines.length)];
    }

    static void sound(ServerWorld world, Vec3d at, SoundEvent sound, float volume, float pitch) {
        world.playSound(null, at.x, at.y, at.z, sound, SoundCategory.HOSTILE, volume, pitch);
    }

    /** A spot this far from you, turned this many degrees from where you're facing, on the ground there. */
    static Vec3d around(ServerPlayerEntity p, double distance, double turn) {
        double angle = Math.toRadians(p.getYaw() + 90 + turn);
        double x = p.getX() + Math.cos(angle) * distance, z = p.getZ() + Math.sin(angle) * distance;
        return new Vec3d(x, ground(p.getServerWorld(), x, z), z);
    }

    static int ground(ServerWorld world, double x, double z) {
        return world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, MathHelper.floor(x), MathHelper.floor(z));
    }

    static boolean wet(ServerWorld world, int x, int z) {
        return world.getFluidState(new BlockPos(x, ChinetsuTerrain.SEA, z)).isIn(net.minecraft.registry.tag.FluidTags.WATER)
                && world.getBlockState(new BlockPos(x, ChinetsuTerrain.SEA + 1, z)).isAir();
    }

    // ------------------------------------------------------------------ clues

    /**
     * Something of hers, as you'd find it on a thing she'd touched: a hair, a fleck of something from her club. On
     * Easy it's simply hers; harder, it's whichever of her traits she shares with the most girls, as the struggle's
     * clues are.
     */
    static String trace(RunState s) {
        Student her = Roster.get(s.freeYandere());
        Traits.Club club = s.mystery().clubs[her.id()];
        List<Traits.Phrased> options = new ArrayList<>(List.of(her.hair(), her.length(), club));
        if (her.glasses() == Traits.Glasses.YES) options.add(her.glasses());
        Traits.Phrased t = s.difficulty == Difficulty.EASY ? options.get(RANDOM.nextInt(options.size())) : s.mystery().trace(s, options, RANDOM);
        if (t instanceof Traits.Hair h) return "a " + h.label().toLowerCase() + " hair";
        if (t == Traits.Length.SHORT) return "a hair barely a finger long";
        if (t == Traits.Length.LONG) return "a hair longer than your arm";
        if (t == Traits.Glasses.YES) return "a tiny screw, the kind that holds a pair of glasses together";
        return switch ((Traits.Club) t) {
            case ART -> "a fleck of dried paint";
            case COOKING -> "a grain of sugar, and a smell of vanilla";
            case DRAMA -> "a smudge of stage makeup";
            case KENDO -> "a splinter of bamboo";
            case LITERATURE -> "a scrap of a page with half a poem on it";
            case MUSIC -> "a torn corner of sheet music";
            case PHOTOGRAPHY -> "the sour smell of darkroom chemicals";
            case TENNIS -> "a fleck of yellow-green felt";
        };
    }

    /** Into your bag with the rest. */
    static void keep(ServerPlayerEntity p, RunState s, String note, boolean clue) {
        s.notes.add(note);
        s.markDirty();
        if (clue) Whispers.foundClue();
        Kokuhaku.LOG.info("Found out in the country: {}", note);
        RunManager.later(30, () -> RunManager.tell(p, "", "It's in your bag."));
    }

    // ------------------------------------------------------------------ things left for you

    static boolean placed(int bit) {
        for (Find f : finds) if (f.bit() == bit) return true;
        return false;
    }

    /** Leaves something at a spot. Whoever gets within reach of it first finds it, once a run. */
    static void leaveFind(Ctx c, BlockPos at, double reach, int bit, List<Entity> props, BiConsumer<ServerPlayerEntity, RunState> found) {
        props.removeIf(e -> e == null);
        finds.add(new Find(at, reach, bit, props, found, ticks + FIND_LASTS));
        Kokuhaku.LOG.info("Left out in the {} at {}", c.v().zone == null ? "country" : c.v().zone.name, at.toShortString());
        if (TESTING) {
            // Straight there, to see it.
            ServerPlayerEntity p = c.p();
            RunManager.later(80, () -> {
                Vec3d from = Vec3d.ofBottomCenter(at).add(new Vec3d(p.getX() - at.getX(), 0, p.getZ() - at.getZ()).normalize().multiply(reach + 2.5));
                p.teleport(p.getServerWorld(), from.x, ground(p.getServerWorld(), from.x, from.z), from.z, p.getYaw(), 20f);
                p.lookAt(net.minecraft.command.argument.EntityAnchorArgumentType.EntityAnchor.EYES, Vec3d.ofCenter(at));
            });
            RunManager.later(130, () -> ServerPlayNetworking.send(p, com.kokuhaku.net.Net.SHOT, PacketByteBufs.empty()));
            RunManager.later(150, () -> {
                Vec3d close = Vec3d.ofBottomCenter(at).add(new Vec3d(p.getX() - at.getX() - 0.5, 0, p.getZ() - at.getZ() - 0.5).normalize().multiply(Math.max(0.8, reach - 1)));
                p.teleport(p.getServerWorld(), close.x, at.getY(), close.z, p.getYaw(), 30f);
            });
            RunManager.later(190, () -> ServerPlayNetworking.send(p, com.kokuhaku.net.Net.SHOT, PacketByteBufs.empty()));
            RunManager.later(230, () -> {
                if (Talk.waiting(p)) Talk.choose(p, 0);
            });
        }
    }

    private static void finds(RunState s, List<ServerPlayerEntity> players) {
        for (Find f : new ArrayList<>(finds)) {
            Vec3d at = Vec3d.ofBottomCenter(f.at());
            boolean near = false;
            for (ServerPlayerEntity p : players) {
                double dx = p.getX() - at.x, dz = p.getZ() - at.z, d = dx * dx + dz * dz;
                if (d < 48 * 48) near = true;
                // Within reach across the ground, and on about the same level: not on the roof of it.
                if ((s.zonesSeen & f.bit()) != 0 || d > f.reach() * f.reach() || Math.abs(p.getY() - at.y) > 3 || busy(p, s)) continue;
                s.zonesSeen |= f.bit();
                s.markDirty();
                f.found().accept(p, s);
            }
            // What's been found stays where it was until you've gone; what hasn't waits a while for you.
            boolean done = (s.zonesSeen & f.bit()) != 0;
            if (!near && (done || ticks > f.until())) {
                f.props().forEach(Entity::discard);
                mine.removeAll(f.props());
                finds.remove(f);
            }
        }
    }

    /** A thing on show: lying flat on the ground, or standing up and facing the given way. */
    static Entity prop(ServerWorld world, Vec3d at, String item, float size, boolean flat, float yaw) {
        Entity e = EntityType.ITEM_DISPLAY.create(world);
        if (e == null) return null;
        String rotation = flat ? "[0.7071f,0f,0f,0.7071f]" : "[0f,0f,0f,1f]";
        try {
            e.readNbt(StringNbtReader.parse("{item:{id:\"" + item + "\",Count:1b},item_display:\"fixed\",transformation:{translation:[0f,0.02f,0f],left_rotation:"
                    + rotation + ",right_rotation:[0f,0f,0f,1f],scale:[" + size + "f," + size + "f," + size + "f]}}"));
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException ex) {
            Kokuhaku.LOG.warn("Bad prop: {}", item);
            return null;
        }
        e.refreshPositionAndAngles(at.x, at.y, at.z, yaw, 0f);
        e.addCommandTag(TAG);
        world.spawnEntity(e);
        mine.add(e);
        return e;
    }

    static void unprop(Entity e) {
        if (e == null) return;
        e.discard();
        mine.remove(e);
    }

    /** Anything of ours lying about that nothing's keeping: left from before a Continue, say. */
    private static void sweep(List<ServerPlayerEntity> players) {
        for (ServerPlayerEntity p : players) {
            Box box = p.getBoundingBox().expand(96);
            for (Entity e : p.getServerWorld().getOtherEntities(null, box, e -> e.getCommandTags().contains(TAG) && !mine.contains(e))) e.discard();
        }
    }

    // ------------------------------------------------------------------ figures

    /** She stands and looks at you. Look at her properly, or get close, and there's nobody. */
    static final int FACING = 0;
    /** She stands with her back to you. Look at her, and she turns round. Look away, and she's gone. */
    static final int TURNING = 1;

    static boolean figure(Ctx c, Vec3d at, int mode, String shadow) {
        Visit v = c.v();
        ServerWorld world = c.world();
        if (v.figure != null || c.s().mystery().yanderes.isEmpty()) return false;
        StudentEntity her = Kokuhaku.STUDENT.create(world);
        if (her == null) return false;
        ServerPlayerEntity p = c.p();
        float toYou = (float) (Math.toDegrees(Math.atan2(p.getZ() - at.z, p.getX() - at.x)) - 90);
        float facing = mode == TURNING ? toYou + 180 : toYou;
        her.refreshPositionAndAngles(at.x, at.y, at.z, facing, 0f);
        her.setBodyYaw(facing);
        her.setHeadYaw(facing);
        her.setSkin(c.s().freeYandere());
        her.setPeek(StudentEntity.SILHOUETTE);
        her.setAiDisabled(true);
        her.addCommandTag(TAG);
        world.spawnEntity(her);
        mine.add(her);
        v.figure = her;
        v.figureSince = ticks;
        v.figureMode = mode;
        v.figureYaw = facing;
        v.lookedFor = 0;
        v.awayFor = 0;
        if (shadow != null) Shadow.saw(c.s(), shadow);
        // Before you see her, you hear her: just behind you, while she's standing out there in front.
        Frights.whisper(p);
        Kokuhaku.LOG.info("A figure in the {} at {} {} {}", v.zone.name, (int) at.x, (int) at.y, (int) at.z);
        return true;
    }

    private static void figure(Ctx c) {
        Visit v = c.v();
        if (v.figure == null) return;
        ServerPlayerEntity p = c.p();
        Vec3d to = v.figure.getEyePos().subtract(p.getEyePos());
        double distance = to.length();
        boolean looking = p.getRotationVector().dotProduct(to.normalize()) > LOOKED_AT && p.canSee(v.figure);
        v.lookedFor = looking ? v.lookedFor + STEP : 0;
        v.awayFor = looking ? 0 : v.awayFor + STEP;
        float toYou = (float) (Math.toDegrees(Math.atan2(p.getZ() - v.figure.getZ(), p.getX() - v.figure.getX())) - 90);
        int age = ticks - v.figureSince;
        if (v.figureMode == FACING) {
            v.figureYaw = toYou;
            if (v.lookedFor >= LOOK_TICKS || distance < FIGURE_NEAR) closeUp(c, distance < FIGURE_NEAR);
            if (v.lookedFor >= LOOK_TICKS || distance < FIGURE_NEAR || age > FIGURE_LASTS) vanish(v, true);
        } else if (v.figureMode == TURNING) {
            // Her back to you, until you've looked long enough for her to know.
            if (v.lookedFor >= LOOK_TICKS) v.figureMode = TURNING + 1;
            if (distance < FIGURE_NEAR) closeUp(c, true);
            if (distance < FIGURE_NEAR || age > FIGURE_LASTS * 2) vanish(v, true);
        } else {
            // Slowly, the whole way round. Then she stays like that, for as long as you keep looking.
            float left = MathHelper.wrapDegrees(toYou - v.figureYaw);
            v.figureYaw += MathHelper.clamp(left, -TURN_DEGREES, TURN_DEGREES);
            if (Math.abs(left) <= TURN_DEGREES && v.figureMode == TURNING + 1) {
                v.figureMode = TURNING + 2;
                v.awayFor = 0;
                sound(c.world(), v.figure.getPos(), net.minecraft.sound.SoundEvents.BLOCK_GRASS_STEP, 0.25f, 0.6f);
                // All the way round, and looking at you.
                Frights.closing(p, c.s(), 0.5f, 60);
            }
            if (distance < FIGURE_NEAR) closeUp(c, true);
            // Look away, and she isn't there when you look back.
            if (v.figureMode == TURNING + 2 && v.awayFor >= 30 || distance < FIGURE_NEAR || age > FIGURE_LASTS * 2) vanish(v, false);
        }
        if (v.figure == null) return;
        v.figure.setYaw(v.figureYaw);
        v.figure.setHeadYaw(v.figureYaw);
        v.figure.setBodyYaw(v.figureYaw);
    }

    /**
     * Looked at too long, or come too close: the picture goes to static for a moment as she goes. Walk right up to
     * her late in the month and you may see her face first.
     */
    private static void closeUp(Ctx c, boolean near) {
        if (c.v().figure == null) return;
        if (near && Frights.late(c.s()) && RANDOM.nextInt(3) == 0) Frights.face(c.p(), c.s(), 7);
        else Frights.crackle(c.p(), c.s(), near ? 0.8f : 0.45f);
    }

    private static void vanish(Visit v, boolean seen) {
        if (v.figure == null) return;
        if (seen) v.figure.getWorld().playSound(null, v.figure.getBlockPos(), net.minecraft.sound.SoundEvents.BLOCK_SNOW_BREAK, SoundCategory.HOSTILE, 0.3f, 0.6f);
        v.figure.discard();
        mine.remove(v.figure);
        v.figure = null;
    }

    // ------------------------------------------------------------------ footsteps

    /** Steps behind you that keep pace with yours, for a while; stop, and there's one more. */
    static void footsteps(Ctx c, SoundEvent sound, int lasting) {
        Visit v = c.v();
        v.echoSound = sound;
        v.echoUntil = ticks + lasting;
        v.lastStep = c.p().getPos();
        v.stoppedFor = 0;
    }

    private static void echo(Ctx c) {
        Visit v = c.v();
        ServerPlayerEntity p = c.p();
        Vec3d now = p.getPos();
        boolean moving = v.lastPos != null && v.lastPos.squaredDistanceTo(now) > 0.04;
        v.lastPos = now;
        if (v.echoUntil == 0) return;
        if (moving && ticks > v.echoUntil && v.hunt == 0) {
            v.echoUntil = 0;
            return;
        }
        if (moving) {
            v.stoppedFor = 0;
            if (v.lastStep.squaredDistanceTo(now) > STRIDE * STRIDE) {
                v.lastStep = now;
                step(p, v.echoSound, v.hunt == 2 ? BEHIND * 0.5 : BEHIND);
            }
        } else if ((v.stoppedFor += STEP) == STOPPED_TICKS) {
            // You stopped. So did they. Nearly.
            step(p, v.echoSound, v.hunt == 2 ? BEHIND * 0.5 : BEHIND);
            if (v.hunt == 0) v.echoUntil = 0;
        }
    }

    private static void step(ServerPlayerEntity p, SoundEvent sound, double behind) {
        Vec3d at = p.getPos().subtract(p.getRotationVector().multiply(1, 0, 1).normalize().multiply(behind));
        RunManager.later(ECHO_DELAY, () -> p.getServerWorld().playSound(null, at.x, at.y, at.z, sound, SoundCategory.HOSTILE, 0.55f, 0.85f));
    }

    // ------------------------------------------------------------------ her

    /** Only on your own, out of anyone's sight, on a day she hasn't already tried, and never as your accomplice. */
    private static boolean huntable(Ctx c) {
        ServerPlayerEntity p = c.p();
        RunState s = c.s();
        Zone z = c.v().zone;
        if (z.signs() == null || !z.huntable(c)) return false;
        if (!TESTING && (!Grab.rested(s) || s.difficulty == Difficulty.EASY && s.day < EASY_FROM_DAY)) return false;
        boolean can = !Accomplice.is(p) && !p.isTouchingWater() && Grab.alone(p, living) && !RunManager.isHomeNow(p, s);
        if (TESTING && !can) Kokuhaku.LOG.info("No hunt: accomplice {} water {} alone {} home {}", Accomplice.is(p), p.isTouchingWater(), Grab.alone(p, living), RunManager.isHomeNow(p, s));
        return can;
    }

    /** The first sign. From here you've got as long as the difficulty gives you to get out. */
    private static void startHunt(Ctx c) {
        Visit v = c.v();
        Signs signs = v.zone.signs();
        v.hunt = 1;
        v.huntSince = ticks;
        ServerPlayerEntity p = c.p();
        RunState s = c.s();
        // A word at your ear first, from nobody. Then, a moment later, the sign, further off.
        Frights.whisper(p);
        RunManager.later(30, () -> {
            if (v.hunt != 1 || p.isDisconnected()) return;
            sound(p.getServerWorld(), around(p, 9, 150 + RANDOM.nextInt(60)).add(0, 1, 0), signs.first(), 0.8f, 1.2f);
            Frights.closing(p, s, 0.35f, 80);
        });
        RunManager.later(50, () -> {
            if (v.hunt == 1 && !p.isDisconnected()) murmur(p, signs.firstLine());
        });
        footsteps(c, signs.steps(), WARNING_SECONDS[c.s().difficulty.ordinal()] * 20);
        Kokuhaku.LOG.info("She's coming for {} in the {}", p.getGameProfile().getName(), v.zone.name);
    }

    private static void hunt(Ctx c) {
        Visit v = c.v();
        if (v.hunt == 0) return;
        ServerPlayerEntity p = c.p();
        RunState s = c.s();
        // Among people again, and she won't.
        if (!Grab.alone(p, living)) {
            callOff(c, false);
            return;
        }
        int warning = WARNING_SECONDS[s.difficulty.ordinal()] * 20, since = ticks - v.huntSince;
        Signs signs = v.zone.signs();
        if (v.hunt == 1 && since >= warning / 2) {
            v.hunt = 2;
            sound(c.world(), p.getPos().subtract(p.getRotationVector().multiply(1, 0, 1).normalize().multiply(3)), signs.second(), 0.7f, 0.9f);
            murmur(p, signs.secondLine());
            Frights.crackle(p, s, 0.6f);
            Frights.closing(p, s, 0.7f, warning / 2 + 20);
        } else if (v.hunt == 2 && (since - warning / 2) % 40 < STEP) {
            // Close now: the picture keeps breaking up, and your heart won't slow down.
            Frights.crackle(p, s, 0.3f + 0.5f * (since - warning / 2f) / Math.max(1, warning / 2f));
            if ((since - warning / 2) % 80 < STEP) Sfx.heartbeat(p, true);
        }
        if (since < warning) return;
        v.hunt = 0;
        v.echoUntil = 0;
        if (TESTING && System.getenv("KOKUHAKU_ZONE_GRAB") == null) {
            Kokuhaku.LOG.info("She would have had {} now", p.getGameProfile().getName());
            Frights.spunRound(p, s, "Arms, round you from behind. (Testing: let go.)");
            return;
        }
        Kokuhaku.LOG.info("She came for {} in the {}", p.getGameProfile().getName(), v.zone.name);
        Frights.face(p, s, 10);
        Grab.start(p, s);
    }

    /** You got out, or someone came. Whatever it was stays where it was. */
    private static void callOff(Ctx c, boolean quietly) {
        Visit v = c.v();
        Signs signs = v.zone == null ? null : v.zone.signs();
        v.hunt = 0;
        v.echoUntil = 0;
        Kokuhaku.LOG.info("She let {} go", c.p().getGameProfile().getName());
        if (quietly || signs == null) return;
        // The dark at the edges lifts, and there's a ringing in your ears.
        Fx.clear(c.p());
        Sfx.near(c.p(), com.kokuhaku.ModSounds.TINNITUS, 0.3f, 1f);
        murmur(c.p(), signs.gaveUp());
        Shadow.saw(c.s(), signs.shadow());
    }

    // ------------------------------------------------------------------ developer testing

    /**
     * Developer testing only: what an event in the named place needs, for this player, there now, with nothing else
     * coming along on its own for a good while.
     */
    static Ctx devCtx(ServerPlayerEntity p, RunState s, String zone) {
        Visit v = visits.computeIfAbsent(p.getUuid(), k -> new Visit());
        v.zone = ZONES.stream().filter(z -> z.name.equals(zone)).findFirst().orElse(null);
        v.next = ticks + 20 * 60 * 30;
        v.forced.clear();
        return new Ctx(p, s, v);
    }

    /** Developer testing only: round every place in turn, with everything there happening, a few seconds apart. */
    static void dev(ServerPlayerEntity p, RunState s) {
        String only = System.getenv("KOKUHAKU_ZONE");
        // The railway last: trains run through the cutting, and one could end the tour early.
        List<Zone> tour = ZONES.stream().filter(z -> only == null || only.contains(z.name)).sorted(java.util.Comparator.comparing(z -> z instanceof TrackSide)).toList();
        s.day = 5;
        s.scenarioDay = s.day;
        s.sprays = 0;
        devVisit(p, s, tour, 0);
    }

    private static void devVisit(ServerPlayerEntity p, RunState s, List<Zone> tour, int i) {
        if (i >= tour.size()) {
            Kokuhaku.LOG.info("ZONES tour done, seen {}", Integer.toBinaryString(s.zonesSeen));
            return;
        }
        Zone z = tour.get(i);
        // Whatever the morning wanted from you can wait.
        if (Talk.waiting(p)) Talk.choose(p, 0);
        ServerWorld world = p.getServerWorld();
        long started = System.currentTimeMillis();
        BlockPos at = z.devSpot(world);
        Kokuhaku.LOG.info("ZONES {} at {} (found in {} ms)", z.name, at == null ? "nowhere" : at.toShortString(), System.currentTimeMillis() - started);
        if (at == null) {
            RunManager.later(20, () -> devVisit(p, s, tour, i + 1));
            return;
        }
        s.minute = z.devMinute();
        world.setTimeOfDay(Schedule.worldTime(s.day, s.minute));
        // The ground there, now the chunk's really been made: a spot found by the land's shape alone has no height yet.
        world.getChunk(at.getX() >> 4, at.getZ() >> 4);
        p.teleport(world, at.getX() + 0.5, Math.max(at.getY(), ground(world, at.getX() + 0.5, at.getZ() + 0.5)), at.getZ() + 0.5, p.getYaw(), 5f);
        Visit v = visits.computeIfAbsent(p.getUuid(), k -> new Visit());
        List<Event> all = new ArrayList<>();
        z.events(new Ctx(p, s, v), all);
        v.forced.clear();
        v.next = ticks + 60;
        all.forEach(e -> v.forced.add(e.id()));
        if (z.signs() != null) v.forced.add("hunt");
        Kokuhaku.LOG.info("ZONES {} will show {}", z.name, v.forced);
        int length = 140 + v.forced.size() * 220 + (z.signs() != null ? WARNING_SECONDS[s.difficulty.ordinal()] * 20 + 100 : 0);
        for (int n = 1; n * 100 < length; n++) RunManager.later(n * 100, () -> ServerPlayNetworking.send(p, com.kokuhaku.net.Net.SHOT, PacketByteBufs.empty()));
        RunManager.later(length, () -> devVisit(p, s, tour, i + 1));
    }

    /** Developer testing only: the nearest spot round the town where the test holds, looking outward ring by ring. */
    static BlockPos devSearch(ServerWorld world, int from, int to, java.util.function.BiPredicate<Integer, Integer> good) {
        int cx = (com.kokuhaku.world.town.Town.MIN_X + com.kokuhaku.world.town.Town.MAX_X) / 2, cz = (com.kokuhaku.world.town.Town.MIN_Z + com.kokuhaku.world.town.Town.MAX_Z) / 2;
        for (int r = from; r <= to; r += 12) {
            int steps = Math.max(8, (int) (r * Math.PI * 2 / 12));
            for (int k = 0; k < steps; k++) {
                double a = k * Math.PI * 2 / steps;
                int x = cx + (int) (Math.cos(a) * r), z = cz + (int) (Math.sin(a) * r);
                if (good.test(x, z)) {
                    world.getChunk(x >> 4, z >> 4);
                    return new BlockPos(x, ground(world, x + 0.5, z + 0.5), z);
                }
            }
        }
        return null;
    }
}
