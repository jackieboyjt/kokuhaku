package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.entity.StudentEntity;
import com.kokuhaku.net.Net;
import com.kokuhaku.world.town.Town;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtString;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.PersistentState;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * The v2 signature moments, each rare and each at its moment: the game seeming to crash (FakeCrash), her outside the
 * window for a split second (WindowFace), the lights going out in your own bedroom (FalseSafety), names in a chat
 * that doesn't exist (FakeJoin), and a photo of you asleep (SleepPhoto). The title screen remembering you died is all
 * on the client (client.insane.TitleMemory).
 *
 * Every one asks the ScareDirector first, and gets rarer or more often by week, difficulty and the player's own
 * Scares setting. This class ties them to the run: the tick, the clear, the packet, and the developer stages.
 */
public final class SetPieces {
    /** What a SET_PIECE packet is. The client reads the same numbers. */
    public static final int CRASH = 0, CHAT = 1, PHOTO_ARM = 2, TITLE_ARM = 3;
    /** What a CHAT line looks like: joined, left, a whisper to you, said in chat. */
    public static final int JOINED = 0, LEFT = 1, WHISPER = 2, SAID = 3;
    /** Every figure a set piece spawns carries this, so a stray one left by a crash or a restart can be swept up. */
    static final String TAG = "kokuhaku_set_piece";
    private static final int CHECK_EVERY = 20, SWEEP_EVERY = 200;
    static final Random RANDOM = new Random();

    private SetPieces() {
    }

    /** Called once, from ScareDirector.init: the client's answers (Net.SET_PIECE_BACK). */
    static void init() {
        ServerPlayNetworking.registerGlobalReceiver(Net.SET_PIECE_BACK, (server, player, handler, buf, sender) -> {
            int kind = buf.readVarInt();
            server.execute(() -> back(player, kind));
        });
    }

    /** The client's answer: the crash couldn't be shown (a menu was open), or the photo's been found in the bag. */
    private static void back(ServerPlayerEntity p, int kind) {
        RunState s = RunManager.state(p.server);
        if (s == null || !s.started) return;
        switch (kind) {
            case CRASH -> FakeCrash.couldNot(p, s);
            case PHOTO_ARM -> SleepPhoto.found(p, s);
            default -> {
            }
        }
    }

    /** A new run, or the same one loaded again. */
    static void clear() {
        ScareDirector.clear();
        WindowFace.clear();
        FalseSafety.clear();
        FakeJoin.clear();
        FakeCrash.clear();
        SleepPhoto.clear();
    }

    static void tick(RunState s, List<ServerPlayerEntity> living, boolean playing, int ticks) {
        WindowFace.tick(s);
        FakeCrash.tick(s, living, ticks);
        if (living.isEmpty()) return;
        if (ticks % SWEEP_EVERY == 0) sweep(living.get(0).server);
        if (!playing || ticks % CHECK_EVERY != 0 || s.day > Schedule.DAYS || s.status != RunState.Status.PLAYING) return;
        for (ServerPlayerEntity p : living) {
            if (p.isDisconnected() || RunManager.isGhost(p)) continue;
            FalseSafety.check(p, s);
            WindowFace.check(p, s);
            FakeJoin.check(p, s, living);
            SleepPhoto.check(p, s);
        }
    }

    // ------------------------------------------------------------------------------------------ shared

    /** Sends one set piece to one player. */
    static void send(ServerPlayerEntity p, int kind, Consumer<PacketByteBuf> body) {
        if (p == null || p.isDisconnected()) return;
        PacketByteBuf buf = PacketByteBufs.create();
        buf.writeVarInt(kind);
        body.accept(buf);
        ServerPlayNetworking.send(p, Net.SET_PIECE, buf);
    }

    /** Gone: left, or dead, or a ghost now. A scene that's waiting on them stops. */
    static boolean gone(ServerPlayerEntity p) {
        return p == null || p.isRemoved() || p.isDisconnected() || RunManager.isGhost(p);
    }

    /** Nothing about her own life tonight that would make any of this wrong: she's not living with you, keeping you, at the festival. */
    static boolean ordinaryNight(RunState s) {
        return !Living.active(s) && !Kept.on(s) && !Festival.on(s) && !s.devoted;
    }

    /** Dark out: from seven in the evening until you wake. */
    static boolean night(RunState s) {
        return s.minute >= Schedule.EVENING + 60 || s.minute < Schedule.WAKE;
    }

    /** Your own home, not a sleepover, the ward or hers. */
    static Town.Home ownHome(ServerPlayerEntity p, RunState s) {
        Town town = RunManager.town();
        if (town == null || s.homes == null || Ward.isAdmitted(p)) return null;
        int slot = Math.max(0, s.party.indexOf(p.getUuid()));
        Town.Home own = town.homes.get(s.homes[Roster.TOTAL + slot]);
        return RunManager.homeFor(s, p) == own ? own : null;
    }

    /** In your own house tonight. */
    static boolean atOwnHome(ServerPlayerEntity p, RunState s) {
        return ownHome(p, s) != null && RunManager.isHomeNow(p, s);
    }

    /** In your own bedroom. */
    static boolean inOwnBedroom(ServerPlayerEntity p, RunState s) {
        Town.Home home = ownHome(p, s);
        return home != null && home.contains(p.getPos()) && RunManager.isHomeNow(p, s);
    }

    /**
     * Whose face a set piece shows, and how. Never hers: a face would give her away in the middle of the month. A girl
     * who's already dead, if there is one, with her mouth wrong; otherwise only the shape of a head in the dark.
     */
    static int[] face(RunState s) {
        List<Integer> dead = deadGirls(s);
        if (!dead.isEmpty()) return new int[]{dead.get(RANDOM.nextInt(dead.size())), Fx.Face.MOUTH.ordinal()};
        return new int[]{s.freeYandere(), Fx.Face.SILHOUETTE.ordinal()};
    }

    static Fx face(Fx fx, RunState s, int ticks) {
        int[] f = face(s);
        return fx.face(f[0], ticks, Fx.Face.values()[f[1]]);
    }

    /** The face a scare you live through shows: a dead girl's, or the shape of a head. Never hers (see face(RunState)). */
    static Fx.Face faceStyle(int[] f) {
        return Fx.Face.values()[f[1]];
    }

    static List<Integer> deadGirls(RunState s) {
        List<Integer> out = new ArrayList<>();
        for (int id : s.dead) if (id >= 0 && id < Roster.GIRLS && Roster.get(id).female()) out.add(id);
        return out;
    }

    /** Chance scaled by the director's rate, never quite certain. */
    static boolean roll(ServerPlayerEntity p, RunState s, float base) {
        return RANDOM.nextFloat() < Math.min(0.95f, base * ScareDirector.rate(p, s));
    }

    /** Any figure left over from a set piece that's no longer playing goes. */
    private static void sweep(MinecraftServer server) {
        ServerWorld world = server.getOverworld();
        for (StudentEntity e : world.getEntitiesByType(Kokuhaku.STUDENT, e -> e.getCommandTags().contains(TAG))) {
            if (!WindowFace.owns(e)) e.discard();
        }
        // And any light left out by one: a crash, or the server stopping in the middle of it.
        Memory m = memory(server);
        if (m.lights.removeIf(pos -> !WindowFace.lit(BlockPos.fromLong(pos)) && WindowFace.unlight(world, BlockPos.fromLong(pos)))) m.markDirty();
    }

    // ------------------------------------------------------------------------------------------ once a run

    /** What's happened this run that mustn't happen again, kept with the world so a saved run remembers it. */
    static final class Memory extends PersistentState {
        long seed;
        final Set<String> done = new HashSet<>();
        /** The scare director's books (ScareDirector): day, points spent that day, world time of the last scare. */
        final Map<UUID, long[]> books = new HashMap<>();
        /** Light blocks put out for a set piece and not yet taken away (WindowFace), whatever run they were from. */
        final Set<Long> lights = new HashSet<>();

        static Memory read(NbtCompound nbt) {
            Memory m = new Memory();
            m.seed = nbt.getLong("Seed");
            NbtList list = nbt.getList("Done", NbtElement.STRING_TYPE);
            for (int i = 0; i < list.size(); i++) m.done.add(list.getString(i));
            // Older saves have neither of these: nothing kept, nothing left out.
            NbtCompound books = nbt.getCompound("Books");
            for (String key : books.getKeys()) {
                long[] b = books.getLongArray(key);
                if (b.length != 3) continue;
                try {
                    m.books.put(UUID.fromString(key), b);
                } catch (IllegalArgumentException ignored) {
                }
            }
            for (long pos : nbt.getLongArray("Lights")) m.lights.add(pos);
            return m;
        }

        @Override
        public NbtCompound writeNbt(NbtCompound nbt) {
            nbt.putLong("Seed", seed);
            NbtList list = new NbtList();
            for (String d : done) list.add(NbtString.of(d));
            nbt.put("Done", list);
            NbtCompound books = new NbtCompound();
            for (Map.Entry<UUID, long[]> e : this.books.entrySet()) books.putLongArray(e.getKey().toString(), e.getValue());
            nbt.put("Books", books);
            long[] lit = new long[lights.size()];
            int i = 0;
            for (long pos : lights) lit[i++] = pos;
            nbt.putLongArray("Lights", lit);
            return nbt;
        }
    }

    /** The memory without asking which run it's for: only for what outlasts a run, like the lights. */
    static Memory memory(MinecraftServer server) {
        return server.getOverworld().getPersistentStateManager().getOrCreate(Memory::read, Memory::new, "kokuhaku_set_pieces");
    }

    static Memory memory(MinecraftServer server, RunState s) {
        Memory m = server.getOverworld().getPersistentStateManager().getOrCreate(Memory::read, Memory::new, "kokuhaku_set_pieces");
        if (m.seed != s.seed) {
            // Another run in the same world: none of the last one's counts.
            m.seed = s.seed;
            m.done.clear();
            m.books.clear();
            m.markDirty();
        }
        return m;
    }

    /**
     * What's happened this run, for the save slot: Continue starts a fresh world, so the world's own memory of it is
     * new, and the fake crash or the face at the window could come round again.
     */
    static NbtCompound write(MinecraftServer server, RunState s) {
        NbtCompound nbt = new NbtCompound();
        NbtList list = new NbtList();
        for (String d : memory(server, s).done) list.add(NbtString.of(d));
        nbt.put("Done", list);
        return nbt;
    }

    /** The saved run's, back into this world's memory (after the run's own state, so the seed matches). */
    static void read(MinecraftServer server, RunState s, NbtCompound nbt) {
        Memory m = memory(server, s);
        NbtList list = nbt.getList("Done", NbtElement.STRING_TYPE);
        for (int i = 0; i < list.size(); i++) m.done.add(list.getString(i));
        m.markDirty();
    }

    static boolean done(ServerPlayerEntity p, RunState s, String what) {
        return memory(p.server, s).done.contains(what + ":" + p.getUuid());
    }

    static void markDone(ServerPlayerEntity p, RunState s, String what) {
        Memory m = memory(p.server, s);
        if (m.done.add(what + ":" + p.getUuid())) m.markDirty();
    }

    /** How many times, with a number on the end: "safety" once, "safety2" the second time. */
    static int count(ServerPlayerEntity p, RunState s, String what) {
        int n = 0;
        while (done(p, s, n == 0 ? what : what + (n + 1))) n++;
        return n;
    }

    static void unmark(ServerPlayerEntity p, RunState s, String what) {
        Memory m = memory(p.server, s);
        if (m.done.remove(what + ":" + p.getUuid())) m.markDirty();
    }

    static void markCount(ServerPlayerEntity p, RunState s, String what) {
        int n = count(p, s, what);
        markDone(p, s, n == 0 ? what : what + (n + 1));
    }

    // ------------------------------------------------------------------------------------------ developer testing

    /** Developer testing only: each set piece on demand, by KOKUHAKU_STAGE. */
    static void dev(ServerPlayerEntity p, RunState s, String stage) {
        Kokuhaku.LOG.info("Set piece (dev): {}", stage);
        switch (stage) {
            case "v2director" -> devDirector(p, s, 0);
            case "v2crash" -> RunManager.later(60, () -> FakeCrash.fire(p, s));
            case "v2windowface" -> {
                devNight(p, s, Math.max(s.day, 10), Schedule.EVENING + 150);
                RunManager.later(40, () -> RunManager.devGoHome(p, s));
                RunManager.later(100, () -> {
                    if (!WindowFace.start(p, s, true)) Kokuhaku.LOG.warn("Set piece (dev): no window near enough to stand her behind");
                });
            }
            case "v2safety" -> {
                devNight(p, s, 23, Schedule.EVENING + 180);
                RunManager.later(40, () -> {
                    Town.Home home = RunManager.homeFor(s, p);
                    var bed = RunManager.bedsideOf(p, home);
                    p.teleport(p.getServerWorld(), bed.x, bed.y, bed.z, p.getYaw(), 0f);
                });
                RunManager.later(120, () -> FalseSafety.start(p, s));
            }
            case "v2fakejoin" -> {
                RunManager.later(60, () -> FakeJoin.play(p, s, FakeJoin.Variant.JOIN_LEAVE, null));
                RunManager.later(900, () -> FakeJoin.play(p, s, FakeJoin.Variant.WHISPER, null));
                RunManager.later(1200, () -> FakeJoin.play(p, s, FakeJoin.Variant.FRIEND_LEFT, null));
            }
            case "v2photo" -> {
                devNight(p, s, Math.max(s.day, 9), Schedule.AFTER_SCHOOL + 10);
                RunManager.later(40, () -> RunManager.devGoHome(p, s));
                RunManager.later(80, () -> SleepPhoto.arm(p, s));
                RunManager.later(120, () -> RunManager.goToSleep(p.server, s));
                Kokuhaku.LOG.info("Set piece (dev): sleeping now; open your bag in the morning");
            }
            case "v2title" -> RunManager.later(40, () -> {
                send(p, TITLE_ARM, buf -> {
                });
                Kokuhaku.LOG.info("Set piece (dev): the title will remember. Quit to the title screen to see it");
            });
            default -> Kokuhaku.LOG.warn("Set piece (dev): nothing called {}", stage);
        }
    }

    private static void devNight(ServerPlayerEntity p, RunState s, int day, int minute) {
        s.day = day;
        s.minute = minute;
        s.markDirty();
        p.getServerWorld().setTimeOfDay(Schedule.worldTime(s.day, s.minute));
    }

    /** Developer testing only: what the director makes of you, every ten seconds for two minutes. */
    private static void devDirector(ServerPlayerEntity p, RunState s, int times) {
        if (gone(p) || times >= 12) return;
        Kokuhaku.LOG.info("Scare director: {}", ScareDirector.describe(p, s));
        RunManager.later(200, () -> devDirector(p, s, times + 1));
    }
}
