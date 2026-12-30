package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.net.Net;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.network.ServerPlayerEntity;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The v2 scare director: one place every scare asks before it fires, so the month paces well. Quiet in the first
 * week, relentless in the last, harder on a harder difficulty, and more often again for anyone who picked Insane.
 *
 * <pre>
 * if (ScareDirector.mayFire(p, s, ScareDirector.Kind.SCARE)) {
 *     ... play it ...
 *     ScareDirector.fired(p, ScareDirector.Kind.SCARE);
 * }
 * </pre>
 *
 * What it checks, per player:
 * <ul>
 * <li>No overlaps: never in a scene of any kind (RunManager.inScene: a cutscene, a held clock, a scene of their own,
 *     a ghost, the figure at the corner), in a conversation waiting on an answer, or in a lesson.</li>
 * <li>The quiet after a scare: RunManager.hushed. Firing a JUMPSCARE or a SET_PIECE starts that quiet itself, so the
 *     older scares (Unease, the curfew steps) hold off too. AMBIENT ignores it on Insane.</li>
 * <li>A gap since this player's last scare (anything but AMBIENT), longer for the bigger kinds, shorter as the month
 *     goes on and on Insane, longer on Calm. AMBIENT has a short gap of its own and never counts against the others.</li>
 * <li>A budget for the day: points by week, plus more on harder difficulties, doubled on Insane and halved on Calm.
 *     SCARE costs 1, JUMPSCARE 2, SET_PIECE 3. AMBIENT is free.</li>
 * </ul>
 * The day's spending and the time of the last scare are kept with the world (SetPieces.Memory), on the world's own
 * clock, so saving and loading again, or leaving and rejoining, doesn't give anyone a fresh budget or skip the gap.
 *
 * mayFire never spends anything; fired does. Call fired only when the scare really played. {@link #rate} is a
 * multiplier (about 0.2 to 4.5) for your own chance rolls, so they scale the same way the budget does.
 *
 * The client tells the server its Scares setting (Net.SCARES) when it joins and whenever it changes; {@link #level}
 * reads it. A player who never said is NORMAL.
 */
public final class ScareDirector {
    /** How big a scare is. */
    public enum Kind {
        /** A sound, a whisper, a creak. Free, with a short gap of its own. */
        AMBIENT(0, 20),
        /** Something seen or heard that makes you stop: a figure, a sting. */
        SCARE(1, 60),
        /** Her face in yours. */
        JUMPSCARE(2, 150),
        /** One of the signature moments: the fake crash, the face at the window, the lights going out. */
        SET_PIECE(3, 240);

        /** Budget points it costs. */
        public final int cost;
        /** Seconds since the last scare before this one may fire, before scaling. */
        public final int gapSeconds;

        Kind(int cost, int gapSeconds) {
            this.cost = cost;
            this.gapSeconds = gapSeconds;
        }

        /** Big enough that the fake crash may follow it. */
        public boolean big() {
            return this == JUMPSCARE || this == SET_PIECE;
        }
    }

    /** The client's Scares setting, as the server knows it. Same order as GameSettings.Scares. */
    public enum Level {
        CALM(0.5f, 1.6f), NORMAL(1f, 1f), INSANE(2f, 0.5f);

        final float budget, gap;

        Level(float budget, float gap) {
            this.budget = budget;
            this.gap = gap;
        }

        public static Level of(int ordinal) {
            Level[] all = values();
            return ordinal >= 0 && ordinal < all.length ? all[ordinal] : NORMAL;
        }
    }

    /** Budget points a day, by week of the month (the last two days count as week four). */
    private static final int[] BUDGET = {2, 4, 6, 9};
    /** The gap since the last scare, scaled by week. */
    private static final float[] GAP_BY_WEEK = {1.5f, 1.2f, 1f, 0.7f};

    private static final class Book {
        int day = -1, spent = 0;
        long last = Long.MIN_VALUE / 2;
        final Map<Kind, Long> lastOf = new EnumMap<>(Kind.class);
    }

    private static final Map<UUID, Level> levels = new HashMap<>();
    private static final Map<UUID, Book> books = new HashMap<>();

    private ScareDirector() {
    }

    /** Called once, from Kokuhaku.onInitialize. */
    public static void init() {
        SetPieces.init();
        ServerPlayNetworking.registerGlobalReceiver(Net.SCARES, (server, player, handler, buf, sender) -> {
            int level = buf.readVarInt();
            UUID id = player.getUuid();
            server.execute(() -> {
                Level was = levels.put(id, Level.of(level));
                if (was != Level.of(level)) Kokuhaku.LOG.info("Scares for {}: {}", player.getGameProfile().getName(), Level.of(level));
            });
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            UUID id = handler.player.getUuid();
            server.execute(() -> levels.remove(id));
        });
    }

    /** A new run: nobody's been scared yet. Called from SetPieces.clear. */
    static void clear() {
        books.clear();
    }

    /** This player's Scares setting. */
    public static Level level(ServerPlayerEntity p) {
        return p == null ? Level.NORMAL : levels.getOrDefault(p.getUuid(), Level.NORMAL);
    }

    public static boolean insane(ServerPlayerEntity p) {
        return level(p) == Level.INSANE;
    }

    public static boolean calm(ServerPlayerEntity p) {
        return level(p) == Level.CALM;
    }

    /** Week of the month, 1 to 4: the last two days are week four. */
    public static int week(RunState s) {
        return Math.min(4, Math.max(1, (s.day - 1) / 7 + 1));
    }

    /**
     * How much more often than usual to roll for a scare: by week (0.5 in the first, 1.6 in the last), difficulty
     * (0.8 on Easy to 1.4 on Impossible) and the player's setting (0.5 Calm, 1 Normal, 2 Insane).
     */
    public static float rate(ServerPlayerEntity p, RunState s) {
        float byWeek = new float[]{0.5f, 0.85f, 1.2f, 1.6f}[week(s) - 1];
        float byDifficulty = 0.8f + 0.2f * s.difficulty.ordinal();
        return byWeek * byDifficulty * level(p).budget;
    }

    /** Points this player can spend today. */
    public static int budget(ServerPlayerEntity p, RunState s) {
        float points = (BUDGET[week(s) - 1] + s.difficulty.ordinal()) * level(p).budget;
        return Math.max(1, Math.round(points));
    }

    /** Points left today. */
    public static int left(ServerPlayerEntity p, RunState s) {
        Book b = book(p, s);
        return Math.max(0, budget(p, s) - b.spent);
    }

    /** Whether a scare of this kind may fire on this player now. Spends nothing. */
    public static boolean mayFire(ServerPlayerEntity p, RunState s, Kind kind) {
        if (p == null || p.isRemoved() || p.isDisconnected() || s == null) return false;
        if (!s.started || s.status != RunState.Status.PLAYING || s.day > Schedule.DAYS) return false;
        if (RunManager.inScene(p) || RunManager.isGhost(p) || Talk.waiting(p) || RunManager.inLesson(p)) return false;
        Level level = level(p);
        if (RunManager.hushed(p) && !(kind == Kind.AMBIENT && level == Level.INSANE)) return false;
        Book b = book(p, s);
        long now = now(p);
        if (kind == Kind.AMBIENT) {
            long last = b.lastOf.getOrDefault(Kind.AMBIENT, Long.MIN_VALUE / 2);
            return now - last >= (long) (kind.gapSeconds * 20 * level.gap);
        }
        long gap = (long) (kind.gapSeconds * 20 * GAP_BY_WEEK[week(s) - 1] * level.gap);
        if (now - b.last < gap) return false;
        return budget(p, s) - b.spent >= kind.cost;
    }

    /** A scare of this kind has just played on this player. */
    public static void fired(ServerPlayerEntity p, Kind kind) {
        if (p == null || p.server == null) return;
        RunState s = RunManager.state(p.server);
        Book b = note(p, s, kind);
        // The night scares (Dread) keep their own gap: this counts for it too.
        if (kind != Kind.AMBIENT) Dread.noteExternal(p);
        if (kind.big()) RunManager.hush(p, 0);
        Kokuhaku.LOG.info("Scare director: {} on {} (day {}, {} of {} spent, {})", kind, p.getGameProfile().getName(), s.day, b.spent, budget(p, s), level(p));
        // After a big one, sometimes, the game itself seems to give out.
        if (kind.big()) FakeCrash.afterBigScare(p, s);
    }

    /**
     * A scare that doesn't go through the director (one of the night scares, Dread) has just played: written in the
     * books, so the gap and the day's budget count it, but nothing else (no quiet, no fake crash after).
     */
    static void note(ServerPlayerEntity p, Kind kind) {
        if (p == null || p.server == null) return;
        RunState s = RunManager.state(p.server);
        if (s == null) return;
        note(p, s, kind);
    }

    private static Book note(ServerPlayerEntity p, RunState s, Kind kind) {
        Book b = book(p, s);
        long now = now(p);
        b.lastOf.put(kind, now);
        if (kind != Kind.AMBIENT) {
            b.last = now;
            b.spent += kind.cost;
            SetPieces.Memory m = SetPieces.memory(p.server, s);
            m.books.put(p.getUuid(), new long[]{b.day, b.spent, b.last});
            m.markDirty();
        }
        return b;
    }

    /**
     * Whether the gap since this player's last scare is over for a scare of this kind. Only the gap: not the scene,
     * the quiet or the budget, so it can be asked in the middle of the night too.
     */
    static boolean gapOver(ServerPlayerEntity p, RunState s, Kind kind) {
        if (p == null || p.server == null || s == null) return true;
        Book b = book(p, s);
        long gap = (long) (kind.gapSeconds * 20 * GAP_BY_WEEK[week(s) - 1] * level(p).gap);
        return now(p) - b.last >= gap;
    }

    /** The world's own clock: saved with it, so it carries on from where it was after a reload. */
    private static long now(ServerPlayerEntity p) {
        return p.server.getOverworld().getTime();
    }

    private static Book book(ServerPlayerEntity p, RunState s) {
        Book b = books.get(p.getUuid());
        if (b == null) {
            b = new Book();
            // What was kept with the world, from before a reload or a rejoin.
            long[] kept = SetPieces.memory(p.server, s).books.get(p.getUuid());
            if (kept != null && kept.length == 3) {
                b.day = (int) kept[0];
                b.spent = (int) kept[1];
                // Never in the future: a world time that went backwards (an edited save) mustn't stop everything.
                b.last = Math.min(kept[2], now(p));
            }
            books.put(p.getUuid(), b);
        }
        if (b.day != s.day) {
            b.day = s.day;
            b.spent = 0;
        }
        return b;
    }

    /** Developer testing only: what the director thinks of this player, for the log. */
    static String describe(ServerPlayerEntity p, RunState s) {
        StringBuilder out = new StringBuilder();
        out.append(p.getGameProfile().getName()).append(": day ").append(s.day).append(", week ").append(week(s))
                .append(", ").append(level(p)).append(", ").append(s.difficulty).append(", budget ").append(left(p, s)).append('/').append(budget(p, s))
                .append(", rate ").append(String.format("%.2f", rate(p, s))).append(", may fire:");
        for (Kind k : Kind.values()) out.append(' ').append(k).append('=').append(mayFire(p, s, k));
        return out.toString();
    }
}
