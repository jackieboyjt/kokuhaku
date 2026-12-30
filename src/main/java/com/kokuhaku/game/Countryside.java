package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.entity.StudentEntity;
import com.kokuhaku.game.CountryPlaces.Act;
import com.kokuhaku.game.CountryPlaces.Fit;
import com.kokuhaku.game.CountryPlaces.Kind;
import com.kokuhaku.game.CountryPlaces.Place;
import com.kokuhaku.game.CountryPlaces.Resident;
import com.kokuhaku.game.CountryPlaces.Shift;
import com.kokuhaku.game.CountryPlaces.Spot;
import com.kokuhaku.item.CountryItems;
import com.kokuhaku.world.terrain.LandShape;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.StairsBlock;
import net.minecraft.block.enums.BlockHalf;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.decoration.DisplayEntity;
import net.minecraft.entity.passive.CatEntity;
import net.minecraft.entity.passive.CatVariant;
import net.minecraft.entity.passive.WolfEntity;
import net.minecraft.entity.vehicle.BoatEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtDouble;
import net.minecraft.nbt.NbtFloat;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtString;
import net.minecraft.registry.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.ActionResult;
import net.minecraft.util.DyeColor;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.Heightmap;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * Life out in the hamlets (CountryPlaces says who and when): farmers bent over the paddies, an old woman on her
 * veranda, men mending nets on the jetty and taking the boat out, the priest sweeping, the shrine keeper, cats in the
 * sun, a dog in a yard, crows, herons and gulls. They keep to the run's clock, and go in at night.
 *
 * A place only comes to life when someone's within WAKE of it, and it's all cleared away again once nobody is. The
 * people are StudentEntity with a skin from FIRST_SKIN on, so everything that sorts students from townsfolk counts
 * them as townsfolk: never a student, never a suspect, never accused. Townsfolk leaves them alone (isFolk). Everything
 * made here is tagged TAG, and anything tagged that turns up again from a saved chunk is cleared away.
 */
public final class Countryside {
    public static final String TAG = "kokuhaku_country";
    /** Their skins: country_00 and on. */
    public static final int FIRST_SKIN = 100;
    /** What they're doing (StudentEntity.doing), past anything the town uses; FolkPoses draws them. */
    public static final int STOOP = 40, SWEEP = 41, MEND = 42, PRAY = 43, WATCH = 45, EDGE = 46;
    private static final double WAKE = 128, SLEEP = 152, SEEN_FROM = 40, ARRIVED = 1.4;
    private static final int THINK_EVERY = 20, RETURN_MINUTES = 20, LOG_EVERY = 20 * 120;
    /** Developer testing only: the vista stage holds the time of day for a view, and this is it in minutes. */
    public static int devClock = -1;

    private static final Random RANDOM = new Random();
    private static final List<Place> PLACES = CountryPlaces.all();
    private static final Map<String, Live> live = new LinkedHashMap<>();
    /** Everything made here and still about. Anything tagged that isn't (out of a saved chunk) is cleared away. */
    private static final Set<UUID> mine = new HashSet<>();
    private static final List<Entity> stray = new ArrayList<>();
    private static final boolean LOG = System.getenv("KOKUHAKU_BOT") != null || System.getenv("KOKUHAKU_STAGE") != null;
    /** Developer testing only: in the vista stage, where everyone is every so often. */
    private static final boolean DUMP = "vista".equals(System.getenv("KOKUHAKU_STAGE"));
    private static long spent = 0, worst = 0;
    private static int timed = 0;

    private Countryside() {
    }

    public static boolean isFolk(int skin) {
        return skin >= FIRST_SKIN;
    }

    public static boolean isFolk(StudentEntity e) {
        return isFolk(e.getSkin());
    }

    /** Anything this made: the people, their animals, the birds and the boat. Server only (tags aren't sent). */
    public static boolean ours(Entity e) {
        return e.getCommandTags().contains(TAG);
    }

    public static void init() {
        CountryItems.init();
        Weekends.init();
        ServerEntityEvents.ENTITY_LOAD.register((e, world) -> {
            if (ours(e) && !mine.contains(e.getUuid())) stray.add(e);
        });
        // Gone with its chunk (or any other way): forget it now, not when its place next thinks, so if the chunk
        // comes straight back the copy saved in it is swept up as a stray rather than standing beside its replacement.
        ServerEntityEvents.ENTITY_UNLOAD.register((e, world) -> {
            if (ours(e)) mine.remove(e.getUuid());
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            live.clear();
            mine.clear();
            stray.clear();
            devClock = -1;
        });
        UseEntityCallback.EVENT.register((player, world, hand, entity, hit) -> {
            if (world.isClient || entity instanceof StudentEntity || !ours(entity) || !(player instanceof ServerPlayerEntity p)) return ActionResult.PASS;
            if (hand == net.minecraft.util.Hand.MAIN_HAND) {
                Kind kind = entity instanceof CatEntity ? Kind.CAT : entity instanceof WolfEntity ? Kind.DOG : null;
                String line = kind == null ? "" : CountryTalk.animal(kind, isDark(clock(RunManager.state(p.server))));
                if (!line.isEmpty()) Zones.murmur(p, line);
                else if (entity instanceof BoatEntity) Zones.murmur(p, "Somebody's boat. Not yours.");
            }
            return ActionResult.SUCCESS;
        });
    }

    static int clock(RunState s) {
        return devClock >= 0 ? devClock : Math.floorMod(s.minute, 24 * 60);
    }

    private static boolean isDark(int m) {
        return m >= 18 * 60 + 30 || m < 5 * 60;
    }

    /** Every tick of a run: wakes the places someone's near, puts the rest to sleep, and moves everyone along. */
    public static void tick(MinecraftServer server, RunState s, int ticks) {
        long started = cpu();
        ServerWorld world = server.getOverworld();
        if (!stray.isEmpty()) {
            for (Entity e : stray) if (!e.isRemoved()) e.discard();
            stray.clear();
        }
        int minute = clock(s);
        boolean think = ticks % THINK_EVERY == 0;
        if (think) probe(world);
        resolving = 0;
        if (think) {
            for (Place p : PLACES) {
                double near = nearest(world, p.x, p.z);
                Live l = live.get(p.name);
                if (l == null && near < WAKE) {
                    live.put(p.name, new Live(p, world));
                    if (LOG) Kokuhaku.LOG.info("Countryside: {} wakes ({} blocks off)", p.name, (int) near);
                } else if (l != null && near > SLEEP) {
                    l.sleep();
                    live.remove(p.name);
                    if (LOG) Kokuhaku.LOG.info("Countryside: {} sleeps", p.name);
                }
            }
        }
        for (Live l : live.values()) {
            long t0 = cpu();
            l.tick(s, minute, think);
            long took = cpu() - t0;
            if (LOG && took > 20_000_000) Kokuhaku.LOG.info("Countryside: {} took {} ms (thinking {})", l.place.name, took / 1_000_000, think);
        }
        long took = cpu() - started;
        spent += took;
        worst = Math.max(worst, took);
        if (++timed % LOG_EVERY == 0) {
            int people = 0, animals = 0, birds = 0;
            for (Live l : live.values()) {
                for (Actor a : l.actors) {
                    if (a.entity() == null) continue;
                    if (a.r.person()) people++;
                    else if (a.r.bird()) birds++;
                    else animals++;
                }
            }
            Kokuhaku.LOG.info("Countryside: {} awake {}, {} people, {} animals, {} birds out; {} us of the server's time a tick on average, {} us at worst",
                    live.size(), live.keySet(), people, animals, birds, spent / LOG_EVERY / 1000.0, worst / 1000.0);
            spent = 0;
            worst = 0;
        }
    }

    private static final java.lang.management.ThreadMXBean THREADS = java.lang.management.ManagementFactory.getThreadMXBean();

    /** Time this thread's actually spent working: on a busy machine the clock on the wall counts everyone else's turns too. */
    private static long cpu() {
        return THREADS.isCurrentThreadCpuTimeSupported() ? THREADS.getCurrentThreadCpuTime() : System.nanoTime();
    }

    private static long resolving;
    private static final long RESOLVE_BUDGET = 2_000_000;
    private static final java.util.Set<String> probed = new java.util.HashSet<>();

    /** Developer testing only (KOKUHAKU_PROBE="x1,z1,x2,z2,yTop;..."): logs the height of the first solid block below yTop round an area. */
    private static void probe(ServerWorld world) {
        String all = System.getenv("KOKUHAKU_PROBE");
        if (all == null) return;
        for (String one : all.split(";")) {
            if (probed.contains(one)) continue;
            int[] v = java.util.Arrays.stream(one.split(",")).mapToInt(Integer::parseInt).toArray();
            if (v.length == 3) {
                // One column: every height you could stand at in it, from the top down.
                if (!world.isChunkLoaded(v[0] >> 4, v[1] >> 4)) continue;
                probed.add(one);
                StringBuilder ys = new StringBuilder();
                for (int y = v[2]; y > v[2] - 70; y--) if (RunManager.standable(world, new BlockPos(v[0], y, v[1]))) ys.append(' ').append(y);
                Kokuhaku.LOG.info("PROBE column {} {}:{}", v[0], v[1], ys);
                continue;
            }
            if (!world.isChunkLoaded(v[0] >> 4, v[1] >> 4) || !world.isChunkLoaded(v[2] >> 4, v[3] >> 4)) continue;
            probed.add(one);
            Kokuhaku.LOG.info("PROBE {} (x {}.., rows z)", one, v[0]);
            for (int z = v[1]; z <= v[3]; z++) {
                StringBuilder row = new StringBuilder();
                for (int x = v[0]; x <= v[2]; x++) {
                    int y = v[4];
                    while (y > v[4] - 20) {
                        BlockPos at = new BlockPos(x, y, z);
                        BlockState st = world.getBlockState(at);
                        if (!st.getCollisionShape(world, at).isEmpty() || st.isOf(Blocks.WATER)) break;
                        y--;
                    }
                    BlockState st = world.getBlockState(new BlockPos(x, y, z));
                    row.append(String.format("%3d%s", y, st.isOf(Blocks.WATER) ? "~" : st.getBlock() instanceof net.minecraft.block.SlabBlock ? "_" : " "));
                }
                Kokuhaku.LOG.info("PROBE z{} {}", z, row);
            }
        }
    }

    private static double nearest(ServerWorld world, double x, double z) {
        double best = Double.MAX_VALUE;
        for (ServerPlayerEntity p : world.getPlayers()) {
            if (p.isSpectator()) continue;
            best = Math.min(best, Math.hypot(p.getX() - x, p.getZ() - z));
        }
        return best;
    }

    /** Someone near enough who can actually see it. */
    static boolean watched(ServerWorld world, Vec3d at, double from) {
        for (ServerPlayerEntity p : world.getPlayers()) {
            if (p.isSpectator() || p.squaredDistanceTo(at) > from * from) continue;
            var ray = new net.minecraft.world.RaycastContext(p.getEyePos(), at.add(0, 0.6, 0), net.minecraft.world.RaycastContext.ShapeType.COLLIDER,
                    net.minecraft.world.RaycastContext.FluidHandling.NONE, p);
            if (world.raycast(ray).getType() == net.minecraft.util.hit.HitResult.Type.MISS) return true;
        }
        return false;
    }

    private static boolean anyoneWithin(ServerWorld world, Vec3d at, double from) {
        for (ServerPlayerEntity p : world.getPlayers()) if (!p.isSpectator() && p.squaredDistanceTo(at) < from * from) return true;
        return false;
    }

    /** Talking to one of them. False if it isn't one of them. */
    public static boolean talk(ServerPlayerEntity player, RunState s, StudentEntity e) {
        if (!isFolk(e)) return false;
        Person who = null;
        for (Live l : live.values()) for (Actor a : l.actors) if (a instanceof Person p && p.e == e) who = p;
        if (who == null) {
            Talk.say(player, "", "They nod, and get on with what they were doing.", e.getId(), Talk.leave("..."));
            return true;
        }
        e.getNavigation().stop();
        Shift sh = who.r.now(clock(s));
        // And whatever they'll do for you, besides talk.
        List<Talk.Option> options = new ArrayList<>(Weekends.folk(player, s, who.r.talk));
        options.add(Talk.leave(CountryTalk.reply()));
        Talk.say(player, who.r.name, CountryTalk.line(who.r.talk, s, clock(s), sh == null ? Act.INSIDE : sh.act()), e.getId(), options.toArray(Talk.Option[]::new));
        return true;
    }

    private static void sound(ServerWorld world, Vec3d at, SoundEvent sound, float volume, float pitch) {
        world.playSound(null, at.x, at.y, at.z, sound, SoundCategory.AMBIENT, volume, pitch);
    }

    private static float yawTo(Vec3d from, Vec3d to) {
        return (float) Math.toDegrees(Math.atan2(-(to.x - from.x), to.z - from.z));
    }

    // ================================================================== a place, awake

    private static final class Live {
        final Place place;
        final ServerWorld world;
        final List<Actor> actors = new ArrayList<>();
        final Map<String, Person> people = new HashMap<>();
        final Map<String, BoatRun> boats = new HashMap<>();
        /** Where each spot really is, once its ground's been found; MISSING if there's nowhere there. */
        private final Map<String, Vec3d> found = new HashMap<>();
        private static final Vec3d MISSING = new Vec3d(0, -999, 0);
        /** The first thought after waking: everyone's already where they'd be, rather than coming out of the door. */
        boolean waking = true;
        int rungOn = -1, dumps;
        LandShape land;

        Live(Place place, ServerWorld world) {
            this.place = place;
            this.world = world;
            for (Resident r : place.residents) {
                Actor a = switch (r.kind) {
                    case PERSON -> new Person(this, r);
                    case CAT, DOG, FOX -> new Animal(this, r);
                    case CROW, HERON, GULL -> new Bird(this, r);
                };
                actors.add(a);
                if (a instanceof Person p) people.put(r.id, p);
            }
            for (CountryPlaces.Boat b : place.boats) boats.put(b.id(), new BoatRun(this, b));
        }

        void tick(RunState s, int minute, boolean think) {
            for (BoatRun b : boats.values()) b.tick();
            for (Actor a : actors) a.tick();
            if (!think) return;
            for (BoatRun b : boats.values()) b.think(minute);
            for (Actor a : actors) {
                long t0 = cpu();
                a.think(s, minute);
                long took = cpu() - t0;
                if (LOG && took > 5_000_000) Kokuhaku.LOG.info("Countryside: {} {} took {} ms to think", place.name, a.r.id, took / 1_000_000);
            }
            if (DUMP && ++dumps % 15 == 0) {
                for (Actor a : actors) {
                    Entity e = a.entity();
                    Shift sh = a.r.now(minute);
                    Kokuhaku.LOG.info("Countryside:   {} {} {} at {}", place.name, a.r.id, sh == null ? "-" : sh.act() + " " + spotFor(sh, minute)
                            + (a instanceof Person p ? " going " + p.going + (p.settled ? " settled" : "") + (p.e != null && p.e.hasRoute() ? " walking" : "") : ""),
                            e == null ? "nowhere" : String.format("%.1f %.1f %.1f", e.getX(), e.getY(), e.getZ()));
                }
            }
            waking = false;
            if (place.bell != null && minute == place.bellAt && rungOn != s.day) {
                rungOn = s.day;
                Vec3d at = spot(place.bell);
                if (at != null) ring(at.add(0, 2, -2));
            }
        }

        /** The evening bell: six slow strokes, carrying out over the fields. */
        private void ring(Vec3d at) {
            for (int i = 0; i < 6; i++) {
                RunManager.later(i * 90, () -> {
                    sound(world, at, SoundEvents.BLOCK_BELL_USE, 6f, 0.5f);
                    sound(world, at, SoundEvents.BLOCK_BELL_RESONATE, 3f, 0.6f);
                });
            }
        }

        void sleep() {
            for (BoatRun b : boats.values()) b.remove();
            for (Actor a : actors) a.remove();
        }

        Spot def(String name) {
            return place.spots.get(name);
        }

        float yaw(String name) {
            Spot sp = def(name);
            return sp == null ? 0f : sp.yaw();
        }

        /** Where a spot is, its height found on the ground; null if its chunk isn't there yet, or there's nowhere to stand. */
        Vec3d spot(String name) {
            Vec3d known = found.get(name);
            if (known != null) return known == MISSING ? null : known;
            Spot sp = def(name);
            if (sp == null) return null;
            int bx = MathHelper.floor(sp.x()), bz = MathHelper.floor(sp.z());
            if (!world.isChunkLoaded(bx >> 4, bz >> 4)) return null;
            // Finding the ground's cheap, but a whole place waking at once finds a lot of it: a few a tick, the rest after.
            if (resolving > RESOLVE_BUDGET) return null;
            long r0 = cpu();
            Vec3d at = resolve(sp, bx, bz);
            long took = cpu() - r0;
            resolving += took;
            if (LOG && took > 10_000_000) Kokuhaku.LOG.info("Countryside: finding {} at {} took {} ms", name, place.name, took / 1_000_000);
            found.put(name, at == null ? MISSING : at);
            if (at == null) Kokuhaku.LOG.warn("Countryside: {} has nowhere to be at {} ({} {} {})", place.name, name, sp.x(), sp.y(), sp.z());
            return at;
        }

        private double surface(BlockPos pos) {
            BlockState state = world.getBlockState(pos);
            if (state.getBlock() instanceof StairsBlock && state.get(StairsBlock.HALF) == BlockHalf.BOTTOM) return pos.getY() + 0.5;
            VoxelShape shape = state.getCollisionShape(world, pos);
            return pos.getY() + (shape.isEmpty() ? 0 : shape.getMax(Direction.Axis.Y));
        }

        private boolean solid(BlockPos pos) {
            return !world.getBlockState(pos).getCollisionShape(world, pos).isEmpty();
        }

        private static final int[] SEAT_HEIGHTS = {0, 1, -1, 2, -2, 3, -3, -4, -5, -6};
        private static final int[][] AROUND = {{0, 0}, {0, -1}, {0, 1}, {-1, 0}, {1, 0}, {-1, -1}, {1, 1}, {-1, 1}, {1, -1}};

        private Vec3d resolve(Spot sp, int bx, int bz) {
            int hint = (int) Math.floor(sp.y());
            switch (sp.fit()) {
                case AIR -> {
                    return new Vec3d(sp.x(), sp.y(), sp.z());
                }
                case GROUND -> {
                    // Where it says, or failing that the nearest block beside it that'll do.
                    for (int[] d : AROUND) {
                        if (!world.isChunkLoaded((bx + d[0]) >> 4, (bz + d[1]) >> 4)) continue;
                        // Nearest the height it's given first, so it's the yard and not the roof over it.
                        for (int k = 0; k <= 12; k++) {
                            int y = hint + ((k & 1) == 0 ? k / 2 : -(k + 1) / 2);
                            BlockPos at = new BlockPos(bx + d[0], y, bz + d[1]);
                            if (RunManager.standable(world, at)) return new Vec3d(sp.x() + d[0], surface(at.down()), sp.z() + d[1]);
                        }
                    }
                    return null;
                }
                case SEAT -> {
                    // A seat can hang out over its edge (legs over the side of the jetty): the edge is then just behind it.
                    double rad = Math.toRadians(sp.yaw());
                    int back = (int) Math.round(Math.cos(rad)), side = (int) Math.round(Math.sin(rad));
                    int[][] tries = {{0, 0}, {side, -back}};
                    for (int[] d : tries) {
                        if (!world.isChunkLoaded((bx + d[0]) >> 4, (bz + d[1]) >> 4)) continue;
                        for (int k : SEAT_HEIGHTS) {
                            int y = hint + k;
                            BlockPos at = new BlockPos(bx + d[0], y, bz + d[1]);
                            if (solid(at) && !solid(at.up())) return new Vec3d(sp.x(), surface(at), sp.z());
                        }
                    }
                    return null;
                }
                case TOP -> {
                    int y = world.getTopY(Heightmap.Type.MOTION_BLOCKING, bx, bz);
                    BlockPos below = new BlockPos(bx, y - 1, bz);
                    double top = solid(below) ? surface(below) : y;
                    return new Vec3d(sp.x(), top, sp.z());
                }
                case PADDY -> {
                    if (land == null) land = Zones.land(world);
                    if (land == null) return null;
                    for (int ring = 0; ring <= 10; ring++) {
                        for (int dx = -ring; dx <= ring; dx++) {
                            for (int dz = -ring; dz <= ring; dz++) {
                                if (Math.max(Math.abs(dx), Math.abs(dz)) != ring) continue;
                                Vec3d at = paddy(bx + dx, bz + dz, hint);
                                if (at != null) return at;
                            }
                        }
                    }
                    return null;
                }
            }
            return null;
        }

        /** A wet row in a planted field: in the water, on the mud, up to their shins. */
        private Vec3d paddy(int x, int z, int hint) {
            LandShape.Field f = land.field(x, z);
            if (f == null || f.bank() || f.fallow()) return null;
            if (!world.isChunkLoaded(x >> 4, z >> 4)) return null;
            for (int y = hint + 6; y >= hint - 12; y--) {
                BlockPos at = new BlockPos(x, y, z);
                if (!world.getBlockState(at).isOf(Blocks.WATER) || !world.getBlockState(at.up()).isAir() || !solid(at.down())) continue;
                return new Vec3d(x + 0.5, surface(at.down()), z + 0.5);
            }
            return null;
        }

        /** The way there along the place's ways: from the nearest way-spot to here, to the one nearest there, then there. */
        List<Vec3d> route(Vec3d from, String to) {
            Vec3d end = spot(to);
            List<Vec3d> points = new ArrayList<>();
            if (end == null) return points;
            String start = nearestLinked(from), goal = place.links.containsKey(to) ? to : nearestLinked(end);
            if (start != null && goal != null) {
                Map<String, String> came = new HashMap<>();
                ArrayDeque<String> open = new ArrayDeque<>(List.of(start));
                came.put(start, start);
                while (!open.isEmpty()) {
                    String n = open.poll();
                    if (n.equals(goal)) break;
                    for (String next : place.links.getOrDefault(n, Set.of())) {
                        if (came.containsKey(next)) continue;
                        came.put(next, n);
                        open.add(next);
                    }
                }
                if (came.containsKey(goal)) {
                    List<String> way = new ArrayList<>();
                    for (String n = goal; ; n = came.get(n)) {
                        way.add(0, n);
                        if (n.equals(start)) break;
                    }
                    // Already past the first way-spot, towards the second: don't go back for it.
                    if (way.size() > 1) {
                        Vec3d a = spot(way.get(0)), b = spot(way.get(1));
                        if (a != null && b != null && from.squaredDistanceTo(b) < a.squaredDistanceTo(b)) way.remove(0);
                    }
                    for (String n : way) {
                        Vec3d at = spot(n);
                        if (at != null && !n.equals(to)) points.add(at);
                    }
                }
            }
            points.add(end);
            return points;
        }

        private String nearestLinked(Vec3d at) {
            String best = null;
            double gap = Double.MAX_VALUE;
            for (String n : place.links.keySet()) {
                Vec3d p = spot(n);
                if (p == null) continue;
                double d = p.squaredDistanceTo(at);
                if (d < gap) {
                    gap = d;
                    best = n;
                }
            }
            return best;
        }

        /** Which of a shift's spots they're at now, moving on to the next every so many minutes. */
        String spotFor(Shift sh, int minute) {
            if (sh.spots().isEmpty()) return null;
            return sh.spots().get(sh.into(minute) / Math.max(1, sh.every()) % sh.spots().size());
        }

        void spawned(Entity e) {
            e.addCommandTag(TAG);
            mine.add(e.getUuid());
        }

        void gone(Entity e) {
            if (e == null) return;
            mine.remove(e.getUuid());
            for (Entity p : e.getPassengerList()) gone(p);
            e.discard();
        }
    }

    /**
     * One of ours that's gone from the world without us: unloaded with its chunk, most likely, and saved to disk.
     * It's no longer ours, so if that chunk comes back with it in, it's swept up as a stray rather than standing
     * there beside whoever we make in its place.
     */
    private static <T extends Entity> T forget(T e) {
        mine.remove(e.getUuid());
        return null;
    }

    /** Somewhere loaded, so a new arrival isn't put down in a chunk that's about to be saved with them in it. */
    private static boolean loaded(ServerWorld world, Vec3d at) {
        return world.getChunkManager().isChunkLoaded(MathHelper.floor(at.x) >> 4, MathHelper.floor(at.z) >> 4);
    }

    // ================================================================== everyone

    private abstract static class Actor {
        final Live live;
        final Resident r;

        Actor(Live live, Resident r) {
            this.live = live;
            this.r = r;
        }

        abstract Entity entity();

        abstract void think(RunState s, int minute);

        void tick() {
        }

        void remove() {
            live.gone(entity());
        }
    }

    // ------------------------------------------------------------------ people

    private static final class Person extends Actor {
        StudentEntity e;
        /** Where they're going, or got to; whether they've settled to whatever they do there. */
        String going;
        boolean settled, aboard;
        int stuck, walkIndex;
        Shift was;

        Person(Live live, Resident r) {
            super(live, r);
        }

        @Override
        Entity entity() {
            return e;
        }

        @Override
        void remove() {
            super.remove();
            e = null;
        }

        @Override
        void think(RunState s, int minute) {
            if (e != null && e.isRemoved()) e = forget(e);
            Shift sh = r.now(minute);
            Act act = sh == null ? Act.INSIDE : sh.act();
            if (sh != was) {
                walkIndex = 0;
                was = sh;
            }
            if (act == Act.INSIDE) {
                goIn();
                return;
            }
            if (e == null && !come(sh, minute)) return;
            if (e.isTalking() || aboard) return;
            if (act == Act.BOAT) {
                toBoat(sh, minute);
                return;
            }
            String want = act == Act.WALK ? sh.spots().get(walkIndex % sh.spots().size()) : live.spotFor(sh, minute);
            if (want == null) return;
            if (!want.equals(going)) {
                leave(act);
                walkTo(want);
                return;
            }
            Vec3d at = live.spot(want);
            if (at == null) return;
            if (!settled) {
                if (!e.hasRoute() && (close(at) || (act == Act.SIT || act == Act.MEND) && within(at, 4.0))) {
                    // A seat's often over a rim or a rail from where you can walk: near enough, they step over and sit.
                    settle(act, want, at);
                } else if (!e.hasRoute()) {
                    // Got nowhere: try again, and with nobody looking, just be there.
                    if (++stuck > 3 && !watched(live.world, e.getPos(), SEEN_FROM) && !watched(live.world, at, SEEN_FROM)) {
                        e.refreshPositionAndAngles(at.x, at.y, at.z, e.getYaw(), 0f);
                        stuck = 0;
                    } else {
                        walkTo(want);
                    }
                }
            } else if (act == Act.WALK) {
                walkIndex++;
                String next = sh.spots().get(walkIndex % sh.spots().size());
                leave(act);
                walkTo(next);
            }
        }

        private boolean within(Vec3d at, double d) {
            double dx = e.getX() - at.x, dz = e.getZ() - at.z;
            return dx * dx + dz * dz < d * d && Math.abs(e.getY() - at.y) < 2;
        }

        private boolean close(Vec3d at) {
            double dx = e.getX() - at.x, dz = e.getZ() - at.z;
            return dx * dx + dz * dz < ARRIVED * ARRIVED && Math.abs(e.getY() - at.y) < 1.6;
        }

        /** Out of the door, or, if the place has only just woken up, already wherever they'd be by now. */
        private boolean come(Shift sh, int minute) {
            String where;
            boolean there = live.waking;
            if (sh.act() == Act.BOAT) {
                BoatRun b = live.boats.get(sh.spots().get(0));
                if (there && b != null && b.e != null && b.state != BoatRun.State.MOORED) where = null;
                else where = r.inside != null && !there ? r.inside : r.home;
            } else if (there) {
                where = sh.act() == Act.WALK ? sh.spots().get(0) : live.spotFor(sh, minute);
            } else {
                where = r.inside != null ? r.inside : r.home;
            }
            Vec3d at;
            if (where == null) {
                BoatRun b = live.boats.get(sh.spots().get(0));
                at = b.e.getPos();
            } else {
                at = live.spot(where);
            }
            if (at == null || !loaded(live.world, at)) return false;
            e = Kokuhaku.STUDENT.create(live.world);
            if (e == null) return false;
            e.setSkin(FIRST_SKIN + r.look);
            float yaw = where == null ? 0f : live.yaw(where);
            e.refreshPositionAndAngles(at.x, at.y + 0.05, at.z, yaw, 0f);
            e.setBodyYaw(yaw);
            e.setHeadYaw(yaw);
            live.spawned(e);
            live.world.spawnEntity(e);
            going = where;
            settled = false;
            stuck = 0;
            aboard = false;
            if (where == null) {
                BoatRun b = live.boats.get(sh.spots().get(0));
                e.startRiding(b.e, true);
                aboard = true;
                b.crew = this;
            } else if (there && sh.act() != Act.BOAT) {
                settle(sh.act(), where, at);
            }
            return true;
        }

        private void goIn() {
            if (e == null || e.isTalking() || aboard) return;
            String door = r.inside != null ? r.inside : r.home;
            Vec3d at = live.spot(door);
            // Nobody about to see them go: they've gone in.
            if (!anyoneWithin(live.world, e.getPos(), 48)) {
                remove();
                return;
            }
            if (at == null) return;
            if (!door.equals(going)) {
                leave(Act.INSIDE);
                walkTo(door);
                return;
            }
            if (!e.hasRoute() && (close(at) || ++stuck > 4 && !watched(live.world, e.getPos(), SEEN_FROM))) remove();
            else if (!e.hasRoute()) walkTo(door);
        }

        private void walkTo(String name) {
            going = name;
            settled = false;
            List<Vec3d> points = live.route(e.getPos(), name);
            if (points.isEmpty()) return;
            e.setRoute("country@" + name, points, null, Float.NaN);
        }

        /** Getting up from whatever they were doing, to go and do something else. */
        private void leave(Act next) {
            if (e.isSittingDown()) e.standUp();
            if (e.doing() != StudentEntity.NOTHING) e.setDoing(StudentEntity.NOTHING);
            if (next != Act.SWEEP && !e.getMainHandStack().isEmpty()) e.equipStack(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        }

        private void face(float yaw) {
            e.refreshPositionAndAngles(e.getX(), e.getY(), e.getZ(), yaw, 0f);
            e.setBodyYaw(yaw);
            e.setHeadYaw(yaw);
        }

        private void settle(Act act, String name, Vec3d at) {
            settled = true;
            stuck = 0;
            float yaw = live.yaw(name);
            switch (act) {
                case SIT, MEND -> {
                    e.getNavigation().stop();
                    e.sit();
                    e.shiftSeat(at, yaw);
                    e.setDoing(act == Act.MEND ? MEND : EDGE);
                }
                case STOOP -> {
                    face(yaw);
                    e.setDoing(STOOP);
                }
                case SWEEP -> {
                    face(yaw);
                    if (e.getMainHandStack().isEmpty()) e.equipStack(EquipmentSlot.MAINHAND, new ItemStack(CountryItems.BROOM));
                    e.setDoing(SWEEP);
                }
                case PRAY -> {
                    face(yaw);
                    e.setDoing(PRAY);
                }
                case WATCH -> {
                    face(yaw);
                    e.setDoing(WATCH);
                }
                case STAND -> face(yaw);
                default -> {
                }
            }
        }

        /** Down to the jetty, and into the boat. */
        private void toBoat(Shift sh, int minute) {
            BoatRun b = live.boats.get(sh.spots().get(0));
            if (b == null || b.e == null) return;
            if (b.state != BoatRun.State.MOORED) {
                // It's gone out without them (the place woke mid-trip): they're in it, if nobody's looking.
                if (!watched(live.world, e.getPos(), SEEN_FROM) && !watched(live.world, b.e.getPos(), SEEN_FROM)) board(b);
                return;
            }
            if (sh.left(minute) <= RETURN_MINUTES) return;
            String to = b.def.boarding();
            if (!to.equals(going)) {
                leave(Act.BOAT);
                walkTo(to);
                return;
            }
            Vec3d at = live.spot(to);
            if (at == null) return;
            if (!e.hasRoute() && close(at)) board(b);
            else if (!e.hasRoute() && ++stuck > 3) {
                if (!watched(live.world, e.getPos(), SEEN_FROM)) board(b);
                else walkTo(to);
            }
        }

        private void board(BoatRun b) {
            leave(Act.BOAT);
            e.getNavigation().stop();
            e.replan();
            e.startRiding(b.e, true);
            aboard = true;
            b.crew = this;
            going = null;
        }

        /** Back at the jetty: out of the boat and up onto the boards. */
        void landed(Vec3d on) {
            if (e == null) return;
            e.stopRiding();
            e.refreshPositionAndAngles(on.x, on.y + 0.05, on.z, e.getYaw(), 0f);
            aboard = false;
            going = null;
            settled = false;
        }
    }

    // ------------------------------------------------------------------ the boat

    private static final class BoatRun {
        enum State { MOORED, OUT, FISHING, BACK }

        private static final double SPEED = 0.16, FISHING_SPEED = 0.035, REACHED = 2.5;
        final Live live;
        final CountryPlaces.Boat def;
        BoatEntity e;
        Person crew;
        State state = State.MOORED;
        int leg = 0, stillFor = 0;
        double circle = 0;
        Vec3d lastPos;

        BoatRun(Live live, CountryPlaces.Boat def) {
            this.live = live;
            this.def = def;
        }

        Person crewman() {
            return live.people.get(def.crew());
        }

        void think(int minute) {
            if (e != null && e.isRemoved()) e = forget(e);
            Vec3d moor = live.spot(def.mooring());
            if (moor == null) return;
            Person c = crewman();
            Shift sh = c == null ? null : c.r.now(minute);
            boolean trip = sh != null && sh.act() == Act.BOAT;
            if (e == null) {
                if (!loaded(live.world, moor)) return;
                e = new BoatEntity(live.world, moor.x, moor.y, moor.z);
                e.setVariant(BoatEntity.Type.SPRUCE);
                e.setYaw(live.yaw(def.mooring()));
                e.setInvulnerable(true);
                live.spawned(e);
                // Waking mid-trip: it's already out at the fishing ground.
                if (live.waking && trip && sh.into(minute) > 30 && sh.left(minute) > RETURN_MINUTES + 10) {
                    Vec3d far = live.spot(def.out().get(def.out().size() - 1));
                    if (far != null) {
                        e.refreshPositionAndAngles(far.x, far.y, far.z, 0f, 0f);
                        state = State.FISHING;
                    }
                }
                live.world.spawnEntity(e);
            }
            boolean crewIn = crew != null && crew.e != null && crew.e.getVehicle() == e;
            switch (state) {
                case MOORED -> {
                    if (trip && crewIn) {
                        state = State.OUT;
                        leg = 0;
                    } else if (e.getPos().squaredDistanceTo(moor) > 4 && !watched(live.world, e.getPos(), SEEN_FROM)) {
                        e.refreshPositionAndAngles(moor.x, moor.y, moor.z, live.yaw(def.mooring()), 0f);
                    }
                }
                case OUT, FISHING -> {
                    if (!trip || sh.left(minute) <= RETURN_MINUTES) {
                        state = State.BACK;
                        leg = def.out().size() - 1;
                    }
                }
                default -> {
                }
            }
            // Stuck on something: with nobody watching, on to the next point.
            if (state == State.OUT || state == State.BACK) {
                Vec3d now = e.getPos();
                stillFor = lastPos != null && lastPos.squaredDistanceTo(now) < 0.25 ? stillFor + 1 : 0;
                lastPos = now;
                Vec3d to = target();
                // Caught on the jetty a few yards short: nobody notices it nudged the last bit.
                boolean nearly = to != null && to.squaredDistanceTo(now) < 36;
                if (stillFor > 4 && (nearly || !watched(live.world, now, SEEN_FROM))) {
                    if (to != null) e.refreshPositionAndAngles(to.x, to.y, to.z, e.getYaw(), 0f);
                    stillFor = 0;
                }
            }
        }

        private Vec3d target() {
            if (state == State.BACK && leg < 0) return live.spot(def.mooring());
            if (leg < 0 || leg >= def.out().size()) return null;
            return live.spot(def.out().get(leg));
        }

        void tick() {
            if (e == null || e.isRemoved()) return;
            Vec3d to;
            double speed = SPEED;
            switch (state) {
                case MOORED -> {
                    e.setPaddleMovings(false, false);
                    return;
                }
                case FISHING -> {
                    Vec3d ground = live.spot(def.out().get(def.out().size() - 1));
                    if (ground == null) return;
                    circle += 0.004;
                    to = ground.add(Math.cos(circle) * 7, 0, Math.sin(circle) * 7);
                    speed = FISHING_SPEED;
                }
                default -> to = target();
            }
            if (to == null) return;
            Vec3d at = e.getPos();
            double dx = to.x - at.x, dz = to.z - at.z, d = Math.sqrt(dx * dx + dz * dz);
            if (state != State.FISHING && d < REACHED) {
                if (state == State.OUT) {
                    if (++leg >= def.out().size()) state = State.FISHING;
                } else if (state == State.BACK) {
                    if (leg < 0) {
                        state = State.MOORED;
                        e.setVelocity(Vec3d.ZERO);
                        e.setYaw(live.yaw(def.mooring()));
                        Vec3d on = live.spot(def.boarding());
                        if (crew != null && on != null) crew.landed(on);
                        crew = null;
                        return;
                    }
                    leg--;
                }
                return;
            }
            float want = (float) Math.toDegrees(Math.atan2(-dx, dz));
            float yaw = e.getYaw() + MathHelper.clamp(MathHelper.wrapDegrees(want - e.getYaw()), -3f, 3f);
            e.setYaw(yaw);
            double rad = Math.toRadians(yaw);
            // The boat loses a tenth of its speed in the water each tick before it moves.
            double go = Math.min(speed, d * 0.1) / 0.9;
            e.setVelocity(-Math.sin(rad) * go, e.getVelocity().y, Math.cos(rad) * go);
            e.setPaddleMovings(state != State.FISHING, state != State.FISHING);
        }

        void remove() {
            if (crew != null) crew.aboard = false;
            live.gone(e);
            e = null;
            crew = null;
            state = State.MOORED;
        }
    }

    // ------------------------------------------------------------------ cats and the dog

    private static final class Animal extends Actor {
        net.minecraft.entity.mob.PathAwareEntity e;
        String at;
        Act doing;
        /** The fox: whether it's been seen since it came, and when it might come again. */
        boolean seen;
        int awayUntil = -1;

        Animal(Live live, Resident r) {
            super(live, r);
        }

        @Override
        Entity entity() {
            return e;
        }

        @Override
        void remove() {
            super.remove();
            e = null;
        }

        @Override
        void think(RunState s, int minute) {
            if (e != null && e.isRemoved()) e = forget(e);
            Shift sh = r.now(minute);
            if (sh == null) {
                if (e != null && !watched(live.world, e.getPos(), 24)) remove();
                return;
            }
            String want = live.spotFor(sh, minute);
            Vec3d to = live.spot(want);
            if (to == null) return;
            if (r.kind == Kind.FOX) {
                // Seen on the steps, and gone when you look back; then not again for a while.
                if (e != null) {
                    if (watched(live.world, e.getPos(), 40)) seen = true;
                    else if (seen) {
                        remove();
                        seen = false;
                        awayUntil = minute + 20 + RANDOM.nextInt(30);
                    }
                    return;
                }
                if (awayUntil >= 0 && minute < awayUntil && minute + 600 > awayUntil) return;
                if (RANDOM.nextInt(4) != 0 || watched(live.world, to, 40)) return;
            }
            if (e == null) {
                // Cats don't pop out of nowhere in front of you: they were somewhere you weren't looking.
                if (!live.waking && watched(live.world, to, 24) || !loaded(live.world, to)) return;
                e = r.kind == Kind.DOG ? dog() : r.kind == Kind.FOX ? fox() : cat();
                if (e == null) return;
                e.refreshPositionAndAngles(to.x, to.y, to.z, live.yaw(want), 0f);
                e.setHeadYaw(live.yaw(want));
                e.setBodyYaw(live.yaw(want));
                live.spawned(e);
                live.world.spawnEntity(e);
                at = want;
                pose(sh.act(), want, to);
            } else if (!want.equals(at)) {
                if (r.kind == Kind.DOG) {
                    e.getNavigation().startMovingTo(to.x, to.y, to.z, 1.0);
                    at = want;
                    pose(sh.act(), want, to);
                } else if (!watched(live.world, e.getPos(), 24) && !watched(live.world, to, 24)) {
                    e.refreshPositionAndAngles(to.x, to.y, to.z, live.yaw(want), 0f);
                    at = want;
                    pose(sh.act(), want, to);
                }
            } else if (doing != sh.act()) {
                pose(sh.act(), want, to);
            }
            if (e == null) return;
            ServerPlayerEntity near = (ServerPlayerEntity) live.world.getClosestPlayer(e, 7);
            // A cat that's awake watches you go by.
            if (r.kind == Kind.CAT && near != null && doing != Act.LIE) e.setHeadYaw(yawTo(e.getPos(), near.getPos()));
            // At night the dog watches the end of the lane, and doesn't like what it hears.
            if (r.kind == Kind.DOG && isDark(minute) && RANDOM.nextInt(40) == 0 && anyoneWithin(live.world, e.getPos(), 32)) {
                sound(live.world, e.getPos(), RANDOM.nextBoolean() ? SoundEvents.ENTITY_WOLF_GROWL : SoundEvents.ENTITY_WOLF_WHINE, 0.7f, 0.9f);
                e.setHeadYaw(live.yaw(want));
            }
        }

        private void pose(Act act, String want, Vec3d to) {
            doing = act;
            if (e instanceof CatEntity cat) {
                cat.setInSittingPose(act == Act.SIT);
                cat.setInSleepingPose(act == Act.LIE);
            } else if (e instanceof WolfEntity wolf) {
                boolean sit = act == Act.SIT;
                wolf.setSitting(sit);
                wolf.setInSittingPose(sit);
                wolf.setPositionTarget(BlockPos.ofFloored(to), sit ? 1 : 4);
            }
        }

        private CatEntity cat() {
            CatEntity cat = EntityType.CAT.create(live.world);
            if (cat == null) return null;
            CatVariant variant = Registries.CAT_VARIANT.get(new Identifier(r.variant));
            if (variant != null) cat.setVariant(variant);
            cat.setAiDisabled(true);
            cat.setInvulnerable(true);
            cat.setPersistent();
            return cat;
        }

        private net.minecraft.entity.passive.FoxEntity fox() {
            var fox = EntityType.FOX.create(live.world);
            if (fox == null) return null;
            fox.setAiDisabled(true);
            fox.setInvulnerable(true);
            fox.setPersistent();
            fox.setSitting(true);
            return fox;
        }

        private WolfEntity dog() {
            WolfEntity wolf = EntityType.WOLF.create(live.world);
            if (wolf == null) return null;
            wolf.setTamed(true);
            wolf.setCollarColor(DyeColor.RED);
            wolf.setInvulnerable(true);
            wolf.setPersistent();
            return wolf;
        }
    }

    // ------------------------------------------------------------------ birds

    /** A bird is a little model on an item display: no brain, no physics, moved by hand. Perched, feeding, or flying. */
    private static final class Bird extends Actor {
        private static final double CROW_SPEED = 0.32, HERON_SPEED = 0.22, GULL_SPEED = 0.3;
        DisplayEntity.ItemDisplayEntity e;
        String at;
        /** In flight: from, to, how far, and whether it's going for good. */
        Vec3d from, to;
        int flown, flight;
        boolean leaving, circling;
        double angle = RANDOM.nextDouble() * Math.PI * 2;
        int pecking, flicking;
        final float scale;

        Bird(Live live, Resident r) {
            super(live, r);
            scale = switch (r.kind) {
                case CROW -> 0.8f;
                case HERON -> 1.05f;
                default -> 0.85f;
            };
        }

        @Override
        Entity entity() {
            return e;
        }

        @Override
        void remove() {
            super.remove();
            e = null;
        }

        private Item still() {
            return switch (r.kind) {
                case CROW -> CountryItems.CROW;
                case HERON -> CountryItems.HERON;
                default -> CountryItems.GULL;
            };
        }

        private Item flying() {
            return switch (r.kind) {
                case CROW -> CountryItems.CROW_FLYING;
                case HERON -> CountryItems.HERON_FEEDING;
                default -> CountryItems.GULL_FLYING;
            };
        }

        private double speed() {
            return r.kind == Kind.CROW ? CROW_SPEED : r.kind == Kind.HERON ? HERON_SPEED : GULL_SPEED;
        }

        private void show(Item item) {
            if (e != null && e.getStackReference(0).get().getItem() != item) e.getStackReference(0).set(new ItemStack(item));
        }

        /** The display's middle is half the model up from its feet. */
        private double lift() {
            return 0.5 * scale;
        }

        private void place(Vec3d feet, float yaw) {
            e.refreshPositionAndAngles(feet.x, feet.y + lift(), feet.z, yaw, 0f);
        }

        private boolean spawn(Vec3d feet, float yaw, Item item) {
            NbtCompound n = new NbtCompound();
            n.putString("id", "minecraft:item_display");
            NbtCompound stack = new NbtCompound();
            stack.putString("id", Registries.ITEM.getId(item).toString());
            stack.putByte("Count", (byte) 1);
            n.put("item", stack);
            n.putString("item_display", "none");
            n.putFloat("view_range", r.kind == Kind.HERON ? 1.6f : 1.2f);
            NbtList tags = new NbtList();
            tags.add(NbtString.of(TAG));
            n.put("Tags", tags);
            NbtCompound t = new NbtCompound();
            t.put("translation", floats(0, 0, 0));
            t.put("left_rotation", floats(0, 0, 0, 1));
            t.put("right_rotation", floats(0, 0, 0, 1));
            t.put("scale", floats(scale, scale, scale));
            n.put("transformation", t);
            NbtList pos = new NbtList();
            pos.add(NbtDouble.of(feet.x));
            pos.add(NbtDouble.of(feet.y + lift()));
            pos.add(NbtDouble.of(feet.z));
            n.put("Pos", pos);
            n.put("Rotation", floats(yaw, 0));
            Entity made = EntityType.getEntityFromNbt(n, live.world).orElse(null);
            if (!(made instanceof DisplayEntity.ItemDisplayEntity d)) return false;
            e = d;
            live.spawned(e);
            live.world.spawnEntity(e);
            return true;
        }

        private static NbtList floats(float... v) {
            NbtList list = new NbtList();
            for (float f : v) list.add(NbtFloat.of(f));
            return list;
        }

        private void fly(Vec3d dest, boolean forGood) {
            from = e.getPos().subtract(0, lift(), 0);
            to = dest;
            flown = 0;
            flight = Math.max(10, (int) (from.distanceTo(to) / speed()));
            leaving = forGood;
            circling = false;
            show(flying());
            if (r.kind == Kind.HERON) show(CountryItems.HERON);
        }

        @Override
        void think(RunState s, int minute) {
            if (e != null && e.isRemoved()) e = forget(e);
            Shift sh = r.now(minute);
            Act act = sh == null ? Act.AWAY : sh.act();
            Vec3d exit = r.away == null ? null : live.spot(r.away);
            if (act == Act.AWAY) {
                if (e == null || leaving) return;
                if (exit == null || live.waking) remove();
                else fly(exit, true);
                return;
            }
            if (act == Act.CIRCLE || act == Act.FOLLOW) {
                if (e == null) {
                    Vec3d c = centre(sh);
                    if (c == null || !spawn(c.add(10, 0, 0), 0f, flying())) return;
                }
                if (from == null) circling = true;
                if (RANDOM.nextInt(14) == 0) sound(live.world, e.getPos(), SoundEvents.ENTITY_PARROT_AMBIENT, 0.8f, 1.45f + RANDOM.nextFloat() * 0.2f);
                return;
            }
            String want = live.spotFor(sh, minute);
            Vec3d perch = live.spot(want);
            if (perch == null) return;
            if (e == null) {
                if (live.waking || exit == null) {
                    if (!spawn(perch, live.yaw(want) + RANDOM.nextInt(90) - 45, still())) return;
                    at = want;
                } else {
                    if (!spawn(exit, 0f, flying())) return;
                    at = want;
                    fly(perch, false);
                }
                return;
            }
            if (from != null) return;
            if (circling || !want.equals(at)) {
                at = want;
                fly(perch, false);
                return;
            }
            // Perched: now and then a look round, a shuffle; a heron stabs at the water; crows call at dusk.
            if (RANDOM.nextInt(6) == 0) e.setYaw(e.getYaw() + RANDOM.nextInt(70) - 35);
            if (act == Act.FEED && RANDOM.nextInt(3) == 0) {
                show(CountryItems.HERON_FEEDING);
                pecking = 14 + RANDOM.nextInt(30);
            }
            if (act == Act.CAW && RANDOM.nextInt(3) == 0) {
                caw();
                if (RANDOM.nextInt(3) == 0) RunManager.later(8 + RANDOM.nextInt(8), this::caw);
            } else if (r.kind == Kind.CROW && RANDOM.nextInt(40) == 0) {
                caw();
            } else if (r.kind == Kind.GULL && RANDOM.nextInt(25) == 0) {
                sound(live.world, e.getPos(), SoundEvents.ENTITY_PARROT_AMBIENT, 0.7f, 1.5f);
            }
        }

        private void caw() {
            if (e == null || e.isRemoved()) return;
            sound(live.world, e.getPos(), SoundEvents.ENTITY_PARROT_AMBIENT, 1.4f, 0.5f + RANDOM.nextFloat() * 0.1f);
            if (from == null) {
                show(CountryItems.CROW_FLYING);
                flicking = 6;
            }
        }

        private Vec3d centre(Shift sh) {
            if (sh.act() == Act.FOLLOW) {
                BoatRun b = live.boats.get(sh.spots().get(0));
                if (b != null && b.e != null && b.state != BoatRun.State.MOORED) return b.e.getPos().add(0, 9, 0);
                return sh.spots().size() > 1 ? live.spot(sh.spots().get(1)) : null;
            }
            return live.spot(sh.spots().get(0));
        }

        @Override
        void tick() {
            if (e == null || e.isRemoved()) return;
            if (pecking > 0 && --pecking == 0) show(still());
            if (flicking > 0 && --flicking == 0 && from == null && !circling) show(still());
            if (from != null) {
                flown++;
                double t = Math.min(1.0, flown / (double) flight);
                double ease = t * t * (3 - 2 * t);
                double arc = Math.sin(Math.PI * t) * Math.min(6, from.distanceTo(to) * 0.15);
                Vec3d now = from.lerp(to, ease).add(0, arc, 0);
                Vec3d before = e.getPos().subtract(0, lift(), 0);
                float yaw = now.squaredDistanceTo(before) > 1e-4 ? yawTo(before, now) : e.getYaw();
                place(now, yaw);
                if (t >= 1.0) {
                    from = null;
                    if (leaving) {
                        remove();
                        return;
                    }
                    show(still());
                }
                return;
            }
            if (!circling) return;
            Shift sh = r.now(clock(RunManager.state(live.world.getServer())));
            Vec3d c = sh == null ? null : centre(sh);
            if (c == null) return;
            double radius = r.kind == Kind.GULL ? 9 : 6;
            angle += speed() / radius * 0.6;
            Vec3d want = c.add(Math.cos(angle) * radius, Math.sin(angle * 0.37) * 1.5, Math.sin(angle) * radius);
            Vec3d now = e.getPos().subtract(0, lift(), 0);
            // Glide in towards the circle if it's moved (a boat, say), never faster than it flies.
            Vec3d step = want.subtract(now);
            double len = step.length();
            if (len > speed() * 1.6) want = now.add(step.multiply(speed() * 1.6 / len));
            place(want, yawTo(now, want));
        }
    }
}
