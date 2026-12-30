package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.entity.StudentEntity;
import com.kokuhaku.game.Roster.Personality;
import com.kokuhaku.game.Roster.Student;
import com.kokuhaku.net.Net;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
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
 * Days off, out of town. On a Saturday, a Sunday or a snow day, a classmate or two texts you in the morning with a
 * plan: the foot bath at Yunotani, the jetty at Hamaura when the boats come in, the lighthouse at sunset, the Inari
 * gates, the bell at Koun-ji, the farm stand in Tanohara, an ema at Yamamiya, the ski ground. The plan's on the HUD,
 * where and when. Go, and she's there, and the afternoon is hers; she may tell you something she'd never say in
 * town. Don't, and she waited. Either way, someone else noticed where you were.
 *
 * And whether anyone asked you or not, the people out there have something for you to do: a bath and a box of
 * manju at the onsen, fishing off the jetty, a charm from the shrine, lunch at the temple, a morning in the fields,
 * an ema, and the lighthouse keeper's log. A weekend bus runs from the line out to Tanohara, Yunotani and the
 * lighthouse.
 *
 * Who's on a plan, and where, is down to the seed and how the girls feel about you; what came of each plan is kept
 * in RunState.scenarios (from 700 up, clear of everyone else's), so a Continue doesn't do it twice.
 */
final class Weekends {
    /** Where you meet: the spot she waits at (a rough y: the ground's found when she gets there), and the hours. */
    enum Venue {
        HARBOUR("Hamaura harbour", "the jetty at Hamaura", "Train to Hamaura, then down the lane to the quay.", -366, 22, 176, 180f, 10 * 60, 12 * 60 + 30, false,
                "Sit on the jetty when the boats come in.",
                "the boats come in at eleven. the fishermen grill squid on the quay if you're nice to them"),
        TANOHARA("Tanohara", "the bus stop in Tanohara", "Train to Tanohara, then the weekend bus to the village.", -925, 22, 1, 90f, 10 * 60 + 30, 13 * 60, false,
                "Walk down to the farm stand with her.",
                "the farm stand has persimmons out. ¥100 a bag and an honesty box"),
        ONSEN("Yunotani Onsen", "the foot bath in Yunotani", "Train to Tanohara, then the weekend bus up the valley.", -989, 28, -223, 90f, 10 * 60 + 30, 13 * 60, true,
                "Sit with your feet in the foot bath.",
                "the foot bath's free and the manju are not"),
        SKI("the ski ground", "the lodge at the ski ground", "Train to Mt. Chinetsu Skiing, the last stop.", -478, 22, -319, 90f, 10 * 60 + 30, 13 * 60, true,
                "Spend the morning on the slope.",
                "i'll teach you. i'm also terrible"),
        INARI("the Inari shrine", "the top of the Inari gates", "Train to Hamaura, then the coast path east to the big torii, and up.", -276, 68, 34, 180f, 13 * 60 + 30, 16 * 60, false,
                "Climb the gates with her.",
                "a thousand red gates. i tried counting once"),
        YAMAMIYA("Yamamiya", "the hall at Yamamiya", "The weekend bus to Tanohara, then the steps up through the cedars.", -1004, 63, -43, 180f, 13 * 60 + 30, 16 * 60, false,
                "Write an ema together.",
                "write an ema with me? the keeper doesn't mind"),
        KOUNJI("Koun-ji", "the bell tower at Koun-ji", "Train to Koun-ji Temple, then up the steps.", -275, 41, -137, 90f, 14 * 60, 16 * 60 + 30, true,
                "Ring the bell with her.",
                "the priest lets people ring the big bell if you ask properly"),
        LIGHTHOUSE("Tsubakizaki Lighthouse", "the bench by the lighthouse", "Train to Hamaura, then the coast path east, or the weekend bus.", 12, 69, 191, 0f, 16 * 60 + 30, 18 * 60 + 30, false,
                "Watch the sun go down with her.",
                "the sunset from the point is meant to be unreal"),
        MINAMIDAI("Minamidai", "the bench by the sandpit in Minamidai park", "Down the old town's south street and through the foot tunnel under the ridge.", -766, 22, 40, 180f, 14 * 60, 16 * 60 + 30, false,
                "Sit in the park with her.",
                "there's a park on the other side of the tunnel and nobody's ever in it. bring pudding");

        final String place, spot, how, activity, lure;
        final int x, y, z, from, until;
        final float yaw;
        final boolean underARoof;

        Venue(String place, String spot, String how, int x, int y, int z, float yaw, int from, int until, boolean underARoof, String activity, String lure) {
            this.place = place;
            this.spot = spot;
            this.how = how;
            this.x = x;
            this.y = y;
            this.z = z;
            this.yaw = yaw;
            this.from = from;
            this.until = until;
            this.underARoof = underARoof;
            this.activity = activity;
            this.lure = lure;
        }

        boolean morning() {
            return from < 13 * 60;
        }

        BlockPos pos() {
            return new BlockPos(x, y, z);
        }
    }

    /** Your girlfriend; a girl who likes you; somebody with something to tell you who won't say it in town. */
    enum Kind { DATE, FRIEND, SECRET }

    static final class Plan {
        final int index, girl, textAt;
        final Venue venue;
        final Kind kind;
        boolean met, over, someoneCame, placedOnce, greeted, leaving, watched;
        StudentEntity her;
        int leavingTicks;

        Plan(int index, int girl, Venue venue, Kind kind, int textAt) {
            this.index = index;
            this.girl = girl;
            this.venue = venue;
            this.kind = kind;
            this.textAt = textAt;
        }

        String name() {
            return Roster.get(girl).firstName();
        }
    }

    /** A bus out from the line on days off: which stop it leaves from, what it costs and takes, and where it stops. */
    record Bus(String name, String kana, String romaji, String place, int via, int fare, int minutes, double x, int y, double z, float yaw) {
    }

    static final List<Bus> BUSES = List.of(
            new Bus("Bus · Tanohara Village", "たのはら", "Tanohara-mura", "Tanohara", 2, 200, 12, -922.5, 22, 1.5, 90f),
            new Bus("Bus · Yunotani Onsen", "ゆのたに", "Yunotani Onsen", "Yunotani Onsen", 2, 350, 26, -975.5, 25, -202.5, 180f),
            new Bus("Bus · Lighthouse", "つばきざき", "Tsubakizaki", "Tsubakizaki Lighthouse", 4, 300, 18, 4.5, 69, 187.5, -90f));
    static final int FIRST_BUS = 7 * 60, LAST_BUS = 18 * 60 + 30;

    /** RunState.scenarios: a plan dealt with (700 + day * 4 + plan); a souvenir in your bag (770 + slot); the keeper's log read; a charm for tonight (800 + day * 8 + slot). */
    private static final int PLAN_DONE = 700, SOUVENIR = 770, LOG_READ = 769, CHARM = 800;
    private static final int FIRST_TEXT = Schedule.WAKE + 55, SECOND_TEXT = Schedule.WAKE + 72;
    /** How near someone has to be before she's there, and how far they go before she gives up and goes home. */
    private static final double PLACE_NEAR = 90, GONE_FAR = 140, GREET_NEAR = 22, LOOK_NEAR = 18;
    private static final int OUTING_MINUTES = 100, BRIEF_MINUTES = 20, LATER_TICKS = 100, LEAVE_AFTER = 20 * 90;
    private static final float CHARM_HALVES = 0.5f;
    private static final String TAG = "kokuhaku_weekend";
    private static final Random RANDOM = new Random();

    private static final List<Plan> plans = new ArrayList<>();
    private static int plansDay = -1;
    /** What each of you has done out there today, so it's once a day: "fish", "bath", "fields", and so on. Not saved. */
    private static final Map<UUID, Set<String>> doneToday = new HashMap<>();
    private static int doneDay = -1;
    /** Girls who've said "not now" to your souvenir today. */
    private static final Set<String> notNow = new HashSet<>();
    private static UUID skipOnce;
    /** Her, watching from further off. */
    private static StudentEntity figure;
    private static ServerPlayerEntity figureFor;
    private static int figureTicks, figureSeen;

    private Weekends() {
    }

    static void init() {
        // A girl a plan took out of town and the game never brought back (the server stopped first): she's home already.
        ServerEntityEvents.ENTITY_LOAD.register((e, world) -> {
            if (!(e instanceof StudentEntity st) || !st.getCommandTags().contains(TAG)) return;
            for (Plan p : plans) if (p.her == st) return;
            if (figure == st) return;
            e.discard();
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> clear());
    }

    static void clear() {
        for (Plan p : plans) sendHome(p);
        plans.clear();
        plansDay = -1;
        doneToday.clear();
        notNow.clear();
        vanish();
    }

    private static boolean quiet(RunState s) {
        return s.day > Schedule.DAYS || Schedule.isSchoolDay(s.day) || Festival.on(s) || Living.active(s) || s.devoted || Kept.on(s);
    }

    private static int slot(RunState s, ServerPlayerEntity p) {
        return Math.max(0, s.party.indexOf(p.getUuid()));
    }

    private static boolean free(ServerPlayerEntity p) {
        return !RunManager.isGhost(p) && !RunManager.inScene(p) && !Talk.waiting(p) && !WalkScene.active(p) && !RunManager.isOut(p);
    }

    // ------------------------------------------------------------------ the plans

    private static boolean available(RunState s, int g) {
        return g >= 0 && g < Roster.TOTAL && !s.dead.contains(g) && !s.caught.contains(g) && !s.accused.contains(g) && g != s.livingWith;
    }

    /** Somebody holding something they'd tell you, and it's ready to be told. */
    private static Mystery.Clue untold(RunState s, int g) {
        // The first one they hold: the one RunManager.tellClueFound hands over.
        for (Mystery.Clue c : s.mystery().clues) {
            if (c.witness() != g) continue;
            return c.day() <= s.day && !s.found.contains(c.id()) && !s.burned.contains(c.id()) ? c : null;
        }
        return null;
    }

    /** Today's plans: worked out the same way every time for the same day and the same feelings. */
    private static List<Plan> make(RunState s) {
        Random r = new Random(s.seed ^ s.day * 0x57454B44L);
        List<Plan> out = new ArrayList<>();
        Set<Integer> taken = new HashSet<>();
        int girls = Roster.girlsFor(Math.max(1, s.party.size()));
        // First: your girlfriend, or the girl who likes you most.
        int first = -1;
        Kind firstKind = Kind.FRIEND;
        if (s.dating >= 0 && available(s, s.dating)) {
            first = s.dating;
            firstKind = Kind.DATE;
        } else {
            int best = 0;
            for (int g = 0; g < girls; g++) {
                if (!available(s, g) || s.fondness[g] < 1) continue;
                int score = s.fondness[g] * 10 + s.talkDays[g];
                if (score > best) {
                    best = score;
                    first = g;
                }
            }
        }
        // Then: someone with something to tell you, who'd rather not say it where people can hear.
        List<Integer> witnesses = new ArrayList<>();
        for (int g = 0; g < girls; g++) if (available(s, g) && g != first && untold(s, g) != null) witnesses.add(g);
        int second = witnesses.isEmpty() ? -1 : witnesses.get(r.nextInt(witnesses.size()));
        // Nobody yet: a girl from the class, any of them, being friendly.
        if (first < 0) {
            List<Integer> any = new ArrayList<>();
            for (int g = 0; g < girls; g++) if (available(s, g) && g != second && s.fondness[g] >= 0) any.add(g);
            if (!any.isEmpty()) first = any.get(r.nextInt(any.size()));
        }
        boolean wet = Rain.indoors(s);
        List<Venue> mornings = new ArrayList<>(), afternoons = new ArrayList<>();
        for (Venue v : Venue.values()) {
            if (wet && !v.underARoof) continue;
            (v.morning() ? mornings : afternoons).add(v);
        }
        // A plan for the morning and one for the afternoon, so you could do both; which is which is the seed's.
        boolean firstMorning = r.nextBoolean();
        if (first >= 0) {
            List<Venue> from = firstMorning ? mornings : afternoons;
            if (!from.isEmpty()) {
                out.add(new Plan(out.size(), first, from.get(r.nextInt(from.size())), firstKind, FIRST_TEXT));
                taken.add(first);
            }
        }
        if (second >= 0 && !taken.contains(second)) {
            List<Venue> from = firstMorning ? afternoons : mornings;
            if (!from.isEmpty()) out.add(new Plan(out.size(), second, from.get(r.nextInt(from.size())), Kind.SECRET, out.isEmpty() ? FIRST_TEXT : SECOND_TEXT));
        }
        return out;
    }

    private static boolean done(RunState s, Plan p) {
        return s.scenarios.contains(PLAN_DONE + s.day * 4 + p.index);
    }

    private static void markDone(RunState s, Plan p) {
        p.over = true;
        s.scenarios.add(PLAN_DONE + s.day * 4 + p.index);
        s.markDirty();
    }

    // ------------------------------------------------------------------ each minute

    static void minute(MinecraftServer server, RunState s, List<ServerPlayerEntity> living) {
        if (doneDay != s.day) {
            doneDay = s.day;
            doneToday.clear();
            notNow.clear();
        }
        if (quiet(s)) {
            if (!plans.isEmpty()) {
                for (Plan p : plans) sendHome(p);
                plans.clear();
            }
            return;
        }
        if (plansDay != s.day && s.minute >= FIRST_TEXT - 5) {
            for (Plan p : plans) sendHome(p);
            plans.clear();
            plans.addAll(make(s));
            plansDay = s.day;
            for (Plan p : plans) if (done(s, p)) p.over = true;
            Kokuhaku.LOG.info("Weekend plans for day {}: {}", s.day, plans.stream().map(p -> p.name() + " " + p.kind + " at " + p.venue + " " + Schedule.clock(p.venue.from)).toList());
        }
        for (Plan p : plans) {
            if (p.over) continue;
            if (s.minute == p.textAt) invite(server, s, p, living);
            if (s.minute >= p.venue.until) {
                if (!p.met) stoodUp(server, s, p);
                else markDone(s, p);
                sendHome(p);
            }
        }
    }

    private static final String[] DATE_INVITES = {
            "it's %s!! %s at %s? just us. %s",
            "are you free today? i want to go to %2$s with you. %3$s. %4$s",
            "%2$s, %3$s. i've already decided. you're coming. (%4$s)"};
    private static final String[] FRIEND_INVITES = {
            "random but do you want to come to %2$s today? %3$s. %4$s",
            "i'm going to %2$s at %3$s. you can come if you want. no pressure. %4$s",
            "it's %s and i'm bored. %s at %s?? %s"};
    private static final String[] SECRET_INVITES = {
            "can we talk? not at school. %2$s, %3$s. come on your own",
            "i need to tell you something and i can't say it in town. %2$s at %3$s. please",
            "it's about the notes. i'll be at %2$s at %3$s. don't tell anyone where you're going"};

    private static void invite(MinecraftServer server, RunState s, Plan p, List<ServerPlayerEntity> living) {
        String day = Schedule.isSnowDay(s.day) ? "a snow day" : Schedule.WEEKDAYS[Schedule.weekday(s.day)].toLowerCase();
        String[] pool = switch (p.kind) {
            case DATE -> DATE_INVITES;
            case FRIEND -> FRIEND_INVITES;
            case SECRET -> SECRET_INVITES;
        };
        Random r = new Random(s.seed ^ s.day * 31L ^ p.girl);
        String body = String.format(pool[r.nextInt(pool.length)], day, p.venue.place.replace("the ", "").toLowerCase(), Schedule.clock(p.venue.from), p.venue.lure);
        Phone.text(server, s, p.name(), body);
        for (ServerPlayerEntity q : living) RunManager.announce(q, "", p.name() + " wants to meet you at " + p.venue.place + " at " + Schedule.clock(p.venue.from) + ".", 0);
    }

    // ------------------------------------------------------------------ the HUD

    /** The next plan still to keep. */
    private static Plan next(RunState s) {
        if (quiet(s) || plansDay != s.day) return null;
        for (Plan p : plans) if (!p.over && !p.met && s.minute >= p.textAt && s.minute < p.venue.until) return p;
        return null;
    }

    private static boolean peckish(RunState s, ServerPlayerEntity p) {
        return Math.min(Body.food(s, p), Body.water(s, p)) < Body.LOW;
    }

    static String objective(ServerPlayerEntity player, RunState s) {
        Plan p = next(s);
        if (p == null || peckish(s, player)) return null;
        String name = p.name(), from = Schedule.clock(p.venue.from), until = Schedule.clock(p.venue.until);
        boolean waiting = s.minute >= p.venue.from;
        String first = waiting ? name + "'s waiting at " + p.venue.spot + " until " + until + ". " : "Meet " + name + " at " + p.venue.spot + ", " + from + " to " + until + ". ";
        return tier(s, first + p.venue.how, name + ": " + p.venue.spot + ", " + from + "–" + until + ".", name + ", " + p.venue.place + ", " + from + ".",
                "Someone's waiting for you at " + p.venue.place + ".");
    }

    static BlockPos waypoint(ServerPlayerEntity player, RunState s) {
        Plan p = next(s);
        if (p == null || peckish(s, player)) return null;
        return p.her != null && !p.her.isRemoved() ? p.her.getBlockPos() : p.venue.pos();
    }

    // ------------------------------------------------------------------ her, out there

    /** Every half second: bring her out when someone's coming, keep her looking at them, and send her home after. */
    static void tick(MinecraftServer server, RunState s, List<ServerPlayerEntity> living, int ticks) {
        tickFigure(s);
        if (ticks % 10 != 0 || plans.isEmpty()) return;
        ServerWorld world = server.getOverworld();
        for (Plan p : plans) {
            if (p.her != null && (p.her.isRemoved() || !Visitors.holds(p.her))) p.her = null;
            if (p.leaving) {
                p.leavingTicks += 10;
                if (p.her == null || p.leavingTicks > LEAVE_AFTER || nobodyLooking(p.her, living)) sendHome(p);
                continue;
            }
            if (p.over || s.minute < p.venue.from || s.minute >= p.venue.until) continue;
            Vec3d spot = Vec3d.ofBottomCenter(p.venue.pos());
            ServerPlayerEntity near = nearest(living, spot);
            double d = near == null ? Double.MAX_VALUE : Math.sqrt(near.squaredDistanceTo(spot.x, near.getY(), spot.z));
            if (p.her == null) {
                if (d > PLACE_NEAR || p.met) continue;
                p.someoneCame = true;
                if (!world.isChunkLoaded(ChunkPos.toLong(p.venue.x >> 4, p.venue.z >> 4))) continue;
                place(server, s, p);
                continue;
            }
            if (d > GONE_FAR) {
                sendHome(p);
                continue;
            }
            if (near != null && near.squaredDistanceTo(p.her) < LOOK_NEAR * LOOK_NEAR) Visitors.lookAt(p.her, near);
            if (!p.greeted && near != null && near.squaredDistanceTo(p.her) < GREET_NEAR * GREET_NEAR) {
                p.greeted = true;
                DayLife.arrive(near, s, p.venue.place);
                Zones.murmur(near, p.name() + "'s here, at " + p.venue.spot + ". She's seen you.");
                if (p.kind != Kind.SECRET && !s.mystery().isYandere(p.girl) && s.day >= 3 && RANDOM.nextFloat() < 0.45f) watch(near, s, p);
            }
        }
    }

    private static ServerPlayerEntity nearest(List<ServerPlayerEntity> living, Vec3d at) {
        ServerPlayerEntity best = null;
        double bestD = Double.MAX_VALUE;
        for (ServerPlayerEntity q : living) {
            if (RunManager.isGhost(q)) continue;
            double d = q.squaredDistanceTo(at);
            if (d < bestD) {
                bestD = d;
                best = q;
            }
        }
        return best;
    }

    private static boolean nobodyLooking(StudentEntity e, List<ServerPlayerEntity> living) {
        for (ServerPlayerEntity q : living) {
            if (q.squaredDistanceTo(e) > 48 * 48) continue;
            Vec3d to = e.getPos().add(0, 1, 0).subtract(q.getEyePos()).normalize();
            if (q.getRotationVec(1f).dotProduct(to) > 0.3) return false;
        }
        return true;
    }

    /** Somewhere to stand near a spot: the ground near the height given, not in the water. */
    static Vec3d ground(ServerWorld world, double x, int y, double z) {
        BlockPos base = BlockPos.ofFloored(x, y, z);
        for (int r = 0; r <= 3; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                    for (int dy = 0; dy <= 10; dy++) {
                        for (int sign : new int[]{1, -1}) {
                            BlockPos at = base.add(dx, dy * sign, dz);
                            if (RunManager.standable(world, at) && world.getFluidState(at.down()).isEmpty() && world.getFluidState(at).isEmpty()) {
                                return new Vec3d(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
                            }
                        }
                    }
                }
            }
        }
        return null;
    }

    private static void place(MinecraftServer server, RunState s, Plan p) {
        StudentEntity e = Visitors.find(server, p.girl);
        if (e == null) return;
        Vec3d at = ground(server.getOverworld(), p.venue.x + 0.5, p.venue.y, p.venue.z + 0.5);
        if (at == null) {
            Kokuhaku.LOG.warn("Weekends: nowhere to stand at {}", p.venue);
            return;
        }
        Visitors.hold(e);
        e.addCommandTag(TAG);
        Visitors.put(e, at, p.venue.yaw);
        p.her = e;
        p.placedOnce = true;
        Kokuhaku.LOG.info("Weekends: {} waits at {} ({})", p.name(), p.venue, at);
    }

    /** Back home, where she'd have been anyway, and back to her own day. */
    private static void sendHome(Plan p) {
        p.leaving = false;
        StudentEntity e = p.her;
        p.her = null;
        if (e == null || e.isRemoved()) return;
        e.removeScoreboardTag(TAG);
        if (Visitors.holds(e) && RunManager.town() != null) {
            RunState s = RunManager.state(e.getServer());
            Vec3d home = Routines.homePos(p.girl, s, RunManager.town());
            Visitors.put(e, home, 0f);
            Visitors.release(e);
        }
        Kokuhaku.LOG.info("Weekends: {} goes home", p.name());
    }

    // ------------------------------------------------------------------ meeting her

    /** Talking to someone: hers to answer if she's out here on a plan, or if you've brought something back for her. */
    static boolean talk(ServerPlayerEntity player, RunState s, StudentEntity student, Student who) {
        for (Plan p : plans) if (p.her == student) {
            meet(player, s, p);
            return true;
        }
        if (player.getUuid().equals(skipOnce)) {
            skipOnce = null;
            return false;
        }
        if (s.devoted || Living.active(s) || !who.female() || !s.scenarios.contains(SOUVENIR + slot(s, player))) return false;
        int g = who.id();
        if (s.fondness[g] < 1 && s.dating != g || notNow.contains(player.getUuid() + ":" + g)) return false;
        Talk.say(player, who.firstName(), "Oh, hi. What's in the bag?", student.getId(),
                Talk.option("Give her the manju from Yunotani.", q -> give(q, s, student, who)),
                Talk.option("Nothing. How are you?", q -> {
                    notNow.add(q.getUuid() + ":" + g);
                    skipOnce = q.getUuid();
                    RunManager.talk(q, student);
                }));
        return true;
    }

    private static void give(ServerPlayerEntity p, RunState s, StudentEntity student, Student who) {
        if (!s.scenarios.remove(SOUVENIR + slot(s, p))) return;
        int g = who.id();
        s.fondness[g] = Math.min(5, s.fondness[g] + 1);
        Romance.talked(s, g);
        Whispers.talkedTo(s, g);
        seenWith(s, g);
        s.markDirty();
        String line = s.mystery().isYandere(g)
                ? "She holds the box in both hands. \"You were thinking about me. All the way up there.\" She doesn't open it. She keeps looking at it, and then at you."
                : switch (who.personality()) {
            case CHEERFUL -> "\"No way! From Yunotani? You went all the way up there?\" She eats one on the spot and gives you the second.";
            case SHY -> "She goes red to the ears. \"For me? ...Thank you. I'll save them.\" She won't, you can tell.";
            case COLD -> "\"Onsen manju.\" She turns the box over. \"...They're the good ones.\" That's thank you, from her.";
            case GOSSIP -> "\"Who did you go with? You went on your own? Liar.\" She's delighted anyway.";
            case POLITE -> "She bows over it. \"You shouldn't have. Really. ...I'm very glad you did.\"";
            case SPORTY -> "\"Fuel!\" Two are gone before you've finished saying where they're from.";
        };
        Kokuhaku.LOG.info("Weekends: gave {} the manju, fondness {}", who.firstName(), s.fondness[g]);
        Talk.say(p, who.firstName(), line, student.getId(), Talk.leave("It's nothing."));
    }

    /** Seen out with someone who isn't your girlfriend: the same as Romance's own. */
    private static void seenWith(RunState s, int girl) {
        if (s.dating < 0 || s.dating == girl || s.seenWithDay == s.day) return;
        s.seenWith = girl;
        s.seenWithDay = s.day;
        s.fondness[s.dating] = Math.max(-5, s.fondness[s.dating] - 1);
        s.markDirty();
    }

    private static void meet(ServerPlayerEntity p, RunState s, Plan plan) {
        String name = plan.name();
        int id = plan.her.getId();
        Visitors.lookAt(plan.her, p);
        if (plan.met || plan.leaving) {
            Talk.say(p, name, "Get home safe, okay?", id, Talk.leave("You too."));
            return;
        }
        Student st = Roster.get(plan.girl);
        if (plan.kind == Kind.SECRET) {
            Talk.say(p, name, pick("You came on your own? Good. Nobody comes out this far.", "You came. I didn't think you would.",
                            "Sit down a second. I didn't want anyone from school to see us."), id,
                    Talk.option("What did you want to tell me?", q -> secret(q, s, plan)),
                    Talk.leave("Not now."));
            return;
        }
        String hello = plan.kind == Kind.DATE ? pick("You came! I was starting to think you'd got lost.", "There you are. I've been here ten minutes. That's fine. Hi.")
                : switch (st.personality()) {
            case CHEERFUL -> "You actually came! Okay, okay, this is going to be fun.";
            case SHY -> "Oh! You came. I mean, hi. I didn't know if you'd really...";
            case COLD -> "You're late. ...It's fine. You're here.";
            case GOSSIP -> "You came! Nobody from school's out here. Nobody's going to know. Well. I'll know.";
            case POLITE -> "Thank you for coming all this way. I hope it wasn't too much trouble.";
            case SPORTY -> "Finally! Come on, before the good bit's over.";
        };
        Talk.say(p, name, hello, id,
                Talk.option(plan.venue.activity, q -> together(q, s, plan, OUTING_MINUTES)),
                Talk.option("I can't stay long.", q -> together(q, s, plan, BRIEF_MINUTES)));
    }

    /** The afternoon, or what's left of it before you have to be getting back. */
    private static void together(ServerPlayerEntity p, RunState s, Plan plan, int minutes) {
        if (plan.met || plan.her == null) return;
        int g = plan.girl;
        Student st = Roster.get(g);
        boolean brief = minutes < OUTING_MINUTES;
        minutes = Math.max(10, Math.min(minutes, RunManager.curfewOf(s) - s.minute - 90));
        plan.met = true;
        markDone(s, plan);
        boolean dressed = Clothes.dressedUp(s, p);
        int fondness = brief ? 0 : (plan.kind == Kind.DATE ? 2 : 1) + (plan.venue == Venue.LIGHTHOUSE ? 1 : 0) + (dressed ? 1 : 0);
        if (st.female()) {
            s.fondness[g] = Math.min(5, s.fondness[g] + fondness);
            Romance.talked(s, g);
            Whispers.talkedTo(s, g);
            if (!brief) {
                s.hungOutOn[g] = s.day;
                s.hangouts[g]++;
                if (plan.kind == Kind.DATE) s.dateOn = s.day;
            }
            seenWith(s, g);
        }
        s.markDirty();
        Kokuhaku.LOG.info("Weekends: {} at {} with {} ({} minutes), fondness {}", plan.kind, plan.venue, st.firstName(), minutes, s.fondness[g]);
        boolean isHer = s.mystery().isYandere(g);
        if (isHer) Shadow.sawNamed(s, "She took you to " + plan.venue.place + ", and showed you where she goes at night.");
        String scene = brief ? "You stay for twenty minutes. She tries not to look disappointed, and mostly manages." : scene(plan.venue);
        String slip = !brief && isHer && RANDOM.nextFloat() < SLIP_CHANCE[s.difficulty.ordinal()] ? "\n\n" + slip(plan.venue) : "";
        String perk = brief ? "" : perk(p, s, plan);
        Mystery.Clue clue = untold(s, g);
        String told = !brief && clue != null && !isHer ? "\n\nOn the way back she goes quiet. \"Can I tell you something? I haven't told anyone.\"\n\n\"" + clue.text() + "\"" : "";
        String noticed = dressed && !brief ? "\"You dressed up.\" She's pleased about it the whole time.\n\n" : "";
        String text = noticed + scene + slip + perk + told;
        spend(p, s, minutes, () -> {
            if (!told.isEmpty()) RunManager.tellClueFound(p, s, st);
            Talk.say(p, st.firstName(), text, -1, Talk.leave(brief ? "Sorry. Another time." : "That was nice."));
            plan.leaving = true;
            plan.leavingTicks = 0;
        });
        if (!isHer) jealous(p, s, plan);
    }

    /** Somebody who knows something, a long way from anyone who'd hear her say it. */
    private static void secret(ServerPlayerEntity p, RunState s, Plan plan) {
        if (plan.met || plan.her == null) return;
        Student st = Roster.get(plan.girl);
        plan.met = true;
        markDone(s, plan);
        if (st.female()) {
            s.fondness[plan.girl] = Math.min(5, s.fondness[plan.girl] + 1);
            Romance.talked(s, plan.girl);
            Whispers.talkedTo(s, plan.girl);
        }
        Mystery.Clue clue = untold(s, plan.girl);
        String said = clue == null ? "\"...Never mind. I thought I knew something. I don't. Sorry for dragging you out here.\""
                : "She looks back the way you came before she says it.\n\n\"" + clue.text() + "\"\n\n\"Don't tell anyone it was me. Especially not her. Whoever she is.\"";
        Kokuhaku.LOG.info("Weekends: {} told you her secret at {}", st.firstName(), plan.venue);
        Shadow.saw(s, "You went all the way out to " + plan.venue.place + " to hear what " + st.firstName() + " knew. So did she.");
        if (clue != null) RunManager.tellClueFound(p, s, st);
        Talk.say(p, st.firstName(), said, plan.her.getId(), Talk.leave("Thank you."));
        plan.leaving = true;
        plan.leavingTicks = 0;
        // She was told about this too, in the end.
        if (!s.mystery().isYandere(plan.girl) && s.day >= 3 && RANDOM.nextBoolean()) {
            String where = plan.venue.place;
            RunManager.later(20 * 60, () -> Phone.fromHer(p.server, s, pick("What did " + st.firstName() + " want, at " + where + "?", "You went a long way to talk to " + st.firstName() + ".",
                    "Whatever she told you at " + where + ", she's wrong.")));
        }
    }

    /** Her time out with you, the way the clock takes it: alone it runs on, in a party it's a moment's dark. */
    private static void spend(ServerPlayerEntity p, RunState s, int minutes, Runnable then) {
        if (s.party.size() == 1) {
            DayLife.passTime(p, s, minutes, then);
            return;
        }
        RunManager.setBusy(p, true);
        RunManager.sendBlack(p, RunManager.homeFor(p, s), LATER_TICKS, "Later.");
        RunManager.later(LATER_TICKS, () -> {
            RunManager.setBusy(p, false);
            if (!p.isRemoved() && !RunManager.isOut(p) && s.status == RunState.Status.PLAYING) then.run();
        });
    }

    private static final float[] SLIP_CHANCE = {0.8f, 0.6f, 0.45f, 0.3f};

    private static String scene(Venue v) {
        return switch (v) {
            case ONSEN -> pick("You sit on the edge of the foot bath with your trousers rolled up and your feet in water so hot it hurts, and then doesn't. She buys a box of onsen manju and you eat four each. The steam comes up through the grates in the street, and for an hour and a half nobody in the world needs anything from you.",
                    "You walk the river street in borrowed geta, over the red bridge and back, twice. She makes you try the egg boiled in the spring. It tastes of the spring. She laughs at your face for most of the way back down.");
            case HARBOUR -> pick("The boat comes in with the gulls screaming over it. One of the fishermen lets you both sit on the edge of the quay, legs over the water, and hands you a squid off the grill each, burnt at the edges. She laughs at you trying to eat yours.",
                    "You sit at the end of the jetty and watch them unload. She knows the name of every fish in the crates, and makes you guess the rest. The cat from the co-op roof comes down to supervise.");
            case LIGHTHOUSE -> pick("You sit on the bench at the end of the world while the sun goes down into the sea. The old keeper comes out to climb up to the gallery and pretends not to see you. When the light comes on and swings out over the water, she takes your hand, as if to check you're still there.",
                    "The sky goes orange, then pink, then a colour neither of you has a name for. The light comes on above you with a click you can hear from the bench. She counts the seconds between the sweeps, out loud, and loses count on purpose.");
            case INARI -> pick("You climb the gates together, red after red after red, until the town's gone below the trees. At the top she shakes the bell for both of you. She won't say what she wished for.",
                    "Halfway up, where the gates split in two, she takes the other tunnel and you race. The tunnels come back together and she's waiting, out of breath, pretending she isn't.");
            case KOUNJI -> pick("The priest lets you ring the big bell, one stroke each. The sound goes out over the whole valley and keeps going long after you'd think it would stop. Afterwards you sit on the temple veranda with barley tea and she tells you about her grandfather, who's buried along the back.",
                    "You walk the gravel the priest has just raked, and he sighs, and lets you. She lights incense at a grave she says is nobody's she knows, because it looked lonely.");
            case TANOHARA -> pick("The farm stand by the bus stop has persimmons at ¥100 a bag and an honesty box. She puts in ¥200 for one bag. You eat them on the old woman's veranda; she seems to have decided you're both her grandchildren.",
                    "You walk the banks between the paddies with the herons watching. She shows you the house her family lived in before they moved to town, and goes quiet for a while, and then doesn't.");
            case YAMAMIYA -> pick("You both write an ema and hang it on the rack. She covers hers with her hand while she writes. When she goes to wash her hands at the basin you look. It's your name, and hers, inside a heart she's gone over three times.",
                    "The keeper's sweeping and you help, badly. Afterwards you sit on the steps under the cedars sharing a bottle of tea while the leaves come down again on everything you swept.");
            case MINAMIDAI -> pick("You buy two puddings from the konbini by the tunnel and eat them on the bench by the sandpit with the little plastic spoons. Small children are put to bed in the flats above you one window at a time. She says the new streets look like a model of a town, and you both agree you'd live here, and then go quiet about why.",
                    "You walk the gravel path along the canal all the way down to the level crossing and back, and wait for a train to go through just to watch the gates come down. She balances along the kerb the whole way and only falls off once.");
            case SKI -> pick("Neither of you can ski. You spend the morning falling over at the bottom of the slope and drinking cocoa in the lodge until your fingers work again.",
                    "She can ski, it turns out. She goes up the lift and comes down in one long curve while you watch from the bottom. Then she spends an hour teaching you to stop.");
        };
    }

    /** What she lets slip, if she's the one: something only somebody who comes out here at night would know. */
    private static String slip(Venue v) {
        return switch (v) {
            case ONSEN -> "\"I come up here sometimes,\" she says. \"On the last train. Just to look at the inns.\" She doesn't say what for.";
            case HARBOUR -> "\"They never lock the boats,\" she says, as if everyone should know that.";
            case LIGHTHOUSE -> "\"It's better at night,\" she says. \"You can see the whole coast from the point. You can see your street.\"";
            case INARI -> "\"I've made a lot of wishes here,\" she says. \"They're all the same one.\"";
            case KOUNJI -> "She finds her way through the graves without looking. \"I come up here at night sometimes. It's quiet. Nobody tells.\"";
            case TANOHARA -> "The farm dog won't stop barking at her. She looks at it until it stops, and then it goes and lies down by the house and won't come out.";
            case YAMAMIYA -> "\"The keeper burns the ones with only a name on,\" she says. \"So I write it very small.\"";
            case MINAMIDAI -> "She looks up at the flats for a long time. \"The fifth floor,\" she says. \"Somebody up there's always awake. You can tell by the landing light.\"";
            case SKI -> "She knows exactly where the footprints in the snow go after dark. She says it's a story everyone knows. You've never heard it.";
        };
    }

    /** What else you come home with. */
    private static String perk(ServerPlayerEntity p, RunState s, Plan plan) {
        switch (plan.venue) {
            case ONSEN -> {
                Body.eat(p, s, 260, 160);
                p.setHealth(p.getMaxHealth());
                return "\n\nYou come back down the valley warm right through.";
            }
            case HARBOUR, TANOHARA, MINAMIDAI -> {
                Body.eat(p, s, 220, 120);
                return "";
            }
            case INARI -> {
                s.scenarios.add(CHARM + s.day * 8 + slot(s, p));
                s.markDirty();
                return "\n\nAt the bottom she presses an omamori into your hand, a little brocade bag on a cord. \"For protection. Keep it by your bed tonight.\"";
            }
            case KOUNJI -> {
                Body.eat(p, s, 60, 260);
                return "";
            }
            case LIGHTHOUSE -> {
                Phone.text(p.server, s, plan.name(), "i took one of you when you weren't looking. you looked happy. i'm keeping it");
                return "";
            }
            default -> {
                return "";
            }
        }
    }

    // ------------------------------------------------------------------ the other one

    /** She noticed. She always does. */
    private static void jealous(ServerPlayerEntity p, RunState s, Plan plan) {
        int her = s.freeYandere();
        if (s.day < 3 || s.dead.contains(her) || s.caught.contains(her)) return;
        String name = plan.name(), where = plan.venue.place;
        Shadow.saw(s, "She followed you out to " + where + " and watched you with " + name + " the whole time.");
        s.longed(-1);
        if (RANDOM.nextFloat() < 0.35f) {
            RunManager.later(20 * 45, () -> Phone.photo(p.server, s, List.of(p), 20 * 40, pick("You looked happy at " + where + ".", "Who's she?", "You never take me anywhere.")));
        } else {
            RunManager.later(20 * 70, () -> Phone.fromHer(p.server, s, pick("Who were you with at " + where + "?", name + " looked so happy at " + where + ". Did you?",
                    "You don't take me anywhere.", "I saw you. All the way out there. Did you think it was far enough?")));
        }
    }

    /** Further off, behind you: standing in the open, facing your way, until you look straight at her. */
    private static void watch(ServerPlayerEntity p, RunState s, Plan plan) {
        if (figure != null || plan.watched) return;
        plan.watched = true;
        ServerWorld world = p.getServerWorld();
        Vec3d spot = null;
        Vec3d herAt = plan.her != null ? plan.her.getPos() : p.getPos();
        for (int tries = 0; tries < 24 && spot == null; tries++) {
            double angle = Math.atan2(p.getZ() - herAt.z, p.getX() - herAt.x) + (RANDOM.nextDouble() - 0.5) * 1.6;
            double far = 24 + RANDOM.nextDouble() * 12;
            Vec3d at = ground(world, p.getX() + Math.cos(angle) * far, (int) p.getY(), p.getZ() + Math.sin(angle) * far);
            if (at != null && Visitors.seenBy(p, at)) spot = at;
        }
        if (spot == null) return;
        StudentEntity e = Kokuhaku.STUDENT.create(world);
        if (e == null) return;
        float yaw = (float) (Math.toDegrees(Math.atan2(p.getZ() - spot.z, p.getX() - spot.x)) - 90);
        e.refreshPositionAndAngles(spot.x, spot.y, spot.z, yaw, 0f);
        e.setBodyYaw(yaw);
        e.setHeadYaw(yaw);
        e.setSkin(s.freeYandere());
        e.setPeek(StudentEntity.SILHOUETTE);
        e.setAiDisabled(true);
        e.setInvulnerable(true);
        e.setSilent(true);
        figure = e;
        world.spawnEntity(e);
        e.addCommandTag(TAG);
        figureFor = p;
        figureTicks = 0;
        figureSeen = 0;
        Kokuhaku.LOG.info("Weekends: she's watching from {} blocks off at {}", (int) spot.distanceTo(p.getPos()), plan.venue);
    }

    private static void tickFigure(RunState s) {
        if (figure == null) return;
        figureTicks++;
        ServerPlayerEntity p = figureFor;
        if (p == null || p.isRemoved() || figure.isRemoved() || figureTicks > 20 * 45) {
            vanish();
            return;
        }
        Vec3d to = figure.getPos().add(0, 1.4, 0).subtract(p.getEyePos());
        double d = to.length();
        if (d < 12) {
            vanish();
            return;
        }
        if (p.getRotationVec(1f).dotProduct(to.normalize()) > 0.985 && Visitors.seenBy(p, figure.getPos())) {
            if (++figureSeen == 25) {
                Zones.murmur(p, "Somebody's standing out there, watching. Not a guest. Not anyone from here.");
                Zones.sound(p.getServerWorld(), figure.getPos(), net.minecraft.sound.SoundEvents.AMBIENT_CAVE.value(), 0.6f, 0.6f);
            }
            if (figureSeen > 45) vanish();
        }
    }

    private static void vanish() {
        if (figure != null) figure.discard();
        figure = null;
        figureFor = null;
    }

    /** Stood up. */
    private static void stoodUp(MinecraftServer server, RunState s, Plan p) {
        markDone(s, p);
        Student st = Roster.get(p.girl);
        // Somebody went, but something kept her in town: nobody was stood up.
        if (p.someoneCame && !p.placedOnce) return;
        boolean isHer = s.mystery().isYandere(p.girl);
        int hurt = p.kind == Kind.DATE ? 2 : 1;
        if (st.female() && p.kind != Kind.SECRET) s.fondness[p.girl] = Math.max(-5, s.fondness[p.girl] - hurt);
        s.markDirty();
        String where = p.venue.place.replace("the ", "").toLowerCase();
        String line;
        if (isHer) {
            line = pick("i waited at " + where + " until " + Schedule.clock(p.venue.until) + ". i watched every train. you weren't on any of them. where were you",
                    "it's fine. i know where you were instead", "i waited. i'm good at waiting. you'll see");
            Shadow.sawNamed(s, "She waited for you at " + p.venue.place + " until it closed, and then she went to your house and waited there.");
            s.longed(-1);
        } else if (p.kind == Kind.SECRET) {
            line = pick("you didn't come. forget it. forget i said anything", "never mind. it's probably nothing. don't ask me about it at school");
        } else if (p.kind == Kind.DATE) {
            line = pick("i waited at " + where + ". you could have just said", "so i guess you're busy. you could have told me. i got the bus and everything");
        } else {
            line = switch (st.personality()) {
                case CHEERFUL -> "i waited at " + where + " for ages lol. it's fine!! next time";
                case SHY -> "sorry, i think i got the time wrong. or you were busy. sorry";
                case COLD -> "don't bother next time";
                case GOSSIP -> "wow ok. i told everyone you were coming";
                case POLITE -> "i hope everything's alright. i waited at " + where + " in case";
                case SPORTY -> "waited an hour at " + where + ". you owe me a drink";
            };
        }
        Phone.text(server, s, st.firstName(), line);
        Kokuhaku.LOG.info("Weekends: stood {} up at {}", st.firstName(), p.venue);
        if (p.kind == Kind.FRIEND && st.personality() == Personality.GOSSIP || p.kind == Kind.DATE && RANDOM.nextBoolean()) {
            Phone.text(server, s, "Class 2-A", "someone stood " + st.firstName().toLowerCase() + " up at " + where + " today. she waited AGES. who does that");
        }
    }

    // ------------------------------------------------------------------ nights

    /** What tonight's danger is worth to you with a charm by your bed: half. */
    static float charm(RunState s, ServerPlayerEntity p) {
        return s.scenarios.contains(CHARM + s.day * 8 + slot(s, p)) ? CHARM_HALVES : 1f;
    }

    // ------------------------------------------------------------------ the people out there

    /** What the people out in the hamlets will do for you, besides talk. Each once a day each. */
    static List<Talk.Option> folk(ServerPlayerEntity p, RunState s, String who) {
        List<Talk.Option> out = new ArrayList<>();
        if (s.devoted || Living.active(s) || Kept.on(s) || RunManager.isGhost(p)) return out;
        int m = s.minute;
        switch (who) {
            case "shopwoman" -> out.add(Talk.option("A box of onsen manju (¥600).", q -> manju(q, s)));
            case "innkeeper" -> out.add(Talk.option("A bath, please (¥500).", q -> bath(q, s)));
            case "boatman", "netman" -> {
                if (m >= 6 * 60 && m < 18 * 60) out.add(Talk.option("Could I fish off the jetty for a bit?", q -> fish(q, s)));
            }
            case "lkeeper" -> out.add(Talk.option("Could I see the view from the top?", q -> lighthouse(q, s)));
            case "miko" -> {
                out.add(Talk.option("An omikuji, please (¥100).", q -> omikuji(q, s)));
                out.add(Talk.option("An omamori, for protection (¥500).", q -> omamori(q, s, "miko", 500)));
            }
            case "priest" -> {
                if (m >= 11 * 60 && m < 14 * 60) out.add(Talk.option("Is there lunch at the temple? (¥400)", q -> lunch(q, s)));
                if (!s.dead.isEmpty()) out.add(Talk.option("Could I light incense for someone?", q -> incense(q, s)));
            }
            case "wife" -> {
                if (m >= 7 * 60 && m < 16 * 60) out.add(Talk.option("Do you need a hand in the fields?", q -> fields(q, s)));
            }
            case "granny" -> out.add(Talk.option("Sit with her a while.", q -> veranda(q, s)));
            case "keeper" -> out.add(Talk.option("Could I hang an ema? (¥300)", q -> ema(q, s)));
            case "watcher" -> out.add(Talk.option("When's the bus?", q -> Talk.say(q, "Old man",
                    "Weekdays, when it feels like it. Saturdays and Sundays, and when the snow's shut the school, there's the weekend bus: up the valley to Yunotani, down to the station, and right out along the coast to the lighthouse. You get it from the ticket machine on the platform, like the train.",
                    Talk.leave("Thanks."))));
            default -> {
            }
        }
        return out;
    }

    /** Once a day each: true (and says so) if you've already done it today. */
    private static boolean already(ServerPlayerEntity p, String what, String who, String said) {
        if (!doneToday.getOrDefault(p.getUuid(), Set.of()).contains(what)) return false;
        Talk.say(p, who, said, Talk.leave("Right."));
        return true;
    }

    private static void did(ServerPlayerEntity p, String what) {
        doneToday.computeIfAbsent(p.getUuid(), k -> new HashSet<>()).add(what);
    }

    private static boolean pay(ServerPlayerEntity p, RunState s, int yen, String who) {
        if (s.yen >= yen) {
            s.yen -= yen;
            s.markDirty();
            RunManager.sendState(p, s);
            DayLife.paid(p);
            return true;
        }
        Talk.say(p, who, "You count what's in your pocket. It's not enough: it's " + Schedule.yen(yen) + ".", Talk.leave("Sorry."));
        return false;
    }

    private static void manju(ServerPlayerEntity p, RunState s) {
        String who = "Shop woman";
        if (s.scenarios.contains(SOUVENIR + slot(s, p))) {
            Talk.say(p, who, "You've still got the last box. Give that one to somebody first.", Talk.leave("Right."));
            return;
        }
        if (!pay(p, s, 600, who)) return;
        Body.eat(p, s, 140, 0);
        s.scenarios.add(SOUVENIR + slot(s, p));
        s.markDirty();
        Talk.say(p, who, "Ten to a box, still warm. You eat one on the bridge. The rest are for someone, if you've someone to give them to. A girl who likes you would like them.",
                Talk.leave("Thank you."));
    }

    private static void bath(ServerPlayerEntity p, RunState s) {
        String who = "Innkeeper";
        if (already(p, "bath", who, "You've had your bath. Any longer and you'll dissolve.") || !pay(p, s, 500, who)) return;
        did(p, "bath");
        p.setHealth(p.getMaxHealth());
        Body.eat(p, s, 40, 380);
        String after = s.day >= 5 && RANDOM.nextInt(3) == 0
                ? " When you come back to the changing room, your clothes in the basket are folded. More neatly than you left them. The basket beside yours has a school uniform in it, folded the same way. There's nobody else in the bath."
                : "";
        spend(p, s, 50, () -> Talk.say(p, who, "The water's so hot it hurts, and then it doesn't. You soak until your fingers wrinkle and the steam's in your head, and drink a bottle of coffee milk after, standing, hand on your hip, as is the law." + after,
                Talk.leave("That was good.")));
    }

    private static void fish(ServerPlayerEntity p, RunState s) {
        String who = "Fisherman";
        if (already(p, "fish", who, "You've had your go. Leave some for the gulls.")) return;
        did(p, "fish");
        int roll = RANDOM.nextInt(100);
        int yen;
        String caught;
        if (roll < 15) {
            yen = 0;
            caught = "Nothing bites. The gulls watch you not catching anything for an hour. It's quite nice, actually.";
        } else if (roll < 70) {
            yen = 300 + RANDOM.nextInt(5) * 50;
            caught = "Horse mackerel, a bucketful, one after another once they start. The co-op takes them off you for " + Schedule.yen(yen) + ".";
        } else if (roll < 90) {
            yen = 900 + RANDOM.nextInt(4) * 100;
            caught = "A sea bream, red and gold and nearly as long as your arm. The fishermen come over to look. The co-op gives you " + Schedule.yen(yen) + " for it.";
        } else {
            yen = 150;
            caught = s.day >= 4
                    ? "Something heavy on the line. You reel in a school bag, sodden through. Inside there's nothing but a phone with a cracked screen. When you press the button it lights up, and the lock screen is a photo of you, asleep. The fisherman throws the lot back in the sea without a word and gives you " + Schedule.yen(yen) + " for your trouble."
                    : "A boot, an old one, full of crabs. The fisherman laughs so hard he has to sit down, and gives you " + Schedule.yen(yen) + " for the entertainment.";
        }
        int earned = yen;
        spend(p, s, 60, () -> {
            s.yen += earned;
            s.markDirty();
            RunManager.sendState(p, s);
            Talk.say(p, who, "He lends you a rod and a bucket of bait, and you sit on the end of the jetty with your legs over the water. " + caught, Talk.leave("Thanks for the rod."));
        });
    }

    /** The keeper's log: two girls from your school, on his bench, last Sunday. Once a run. */
    private static void lighthouse(ServerPlayerEntity p, RunState s) {
        String who = "Lighthouse keeper";
        if (s.scenarios.contains(LOG_READ)) {
            Talk.say(p, who, "You've been up. It's the same view. It's always the same view. That's the point of it.", Talk.leave("Fair enough."));
            return;
        }
        int m = s.minute;
        if (m < 9 * 60 || m >= 19 * 60) {
            Talk.say(p, who, "Not now. Come back in the day, when you can see something.", Talk.leave("Okay."));
            return;
        }
        s.scenarios.add(LOG_READ);
        s.markDirty();
        // Somebody's clue, overheard: the dead and the caught first, since nobody else can tell you theirs now.
        Mystery.Clue best = null;
        for (int w : Roster.active(Math.max(1, s.party.size()))) {
            Mystery.Clue c = untold(s, w);
            if (c == null) continue;
            boolean silent = s.dead.contains(w) || s.caught.contains(w);
            if (best == null || silent) best = c;
            if (silent) break;
        }
        String view = "He looks at you a long time, and then takes you up. The ladder goes on for ever. From the gallery you can see the whole coast: the cove, the red gates in the trees, the line, the town, your own street, small enough to cover with your thumb.";
        if (best == null) {
            Talk.say(p, who, view + "\n\n\"Someone stands on the point at night,\" he says. \"Looking back at the town, not the sea. I write it in the log. I don't know why. Somebody ought to.\"", Talk.leave("Thank you."));
            return;
        }
        Mystery.Clue clue = best;
        Student witness = Roster.get(clue.witness());
        Talk.say(p, who, view + "\n\nHe keeps a log of the light, the weather, the boats. In the margin for last Sunday: \"Two girls from the school on the bench. One said:\" and then, in his careful hand,\n\n\"" + clue.text() + "\"\n\n\"I don't listen,\" he says. \"The wind brings it up. The other one called her " + witness.firstName() + ".\"",
                Talk.leave("Can I copy that down?"));
        RunManager.tellClueFound(p, s, witness);
        Kokuhaku.LOG.info("Weekends: the lighthouse log gave {}'s clue", witness.firstName());
    }

    private static final String[][] FORTUNES = {
            {"大吉  Great blessing", "Wish: it will come true, sooner than you think. Lost thing: it is nearer than you looked. Waiting person: already here."},
            {"吉  Blessing", "Travel: good, by the sea. Lost thing: ask someone who keeps a log. Love: the one who texts first means it."},
            {"中吉  Middle blessing", "Study: you will be asked something you know. Lost thing: in a locker. Waiting person: closer than you'd like."},
            {"小吉  Small blessing", "Wish: half. Travel: go home before dark. Love: do not believe the one who says she isn't jealous."},
            {"末吉  Future blessing", "Things will be better after the thirtieth day. Lost thing: you will not find it; it will find you."},
            {"凶  Curse", "Wish: not this time. Travel: do not go alone. Waiting person: is waiting. Tie this to the rack and leave it here."}};

    private static void omikuji(ServerPlayerEntity p, RunState s) {
        String who = "Shrine attendant";
        if (already(p, "omikuji", who, "One a day. The god gets tired of being asked.") || !pay(p, s, 100, who)) return;
        did(p, "omikuji");
        String[] f = FORTUNES[RANDOM.nextInt(FORTUNES.length)];
        boolean curse = f[0].startsWith("凶");
        Talk.say(p, who, "You shake the box until a stick falls out of the hole. She finds the drawer with its number and gives you a slip.\n\n" + f[0] + "\n\n" + f[1]
                        + (curse ? "\n\nYou tie it to the rack with the others. There's one tied there already with your name on it. It's in someone else's handwriting." : ""),
                Talk.leave(curse ? "..." : "I'll keep it."));
    }

    private static void omamori(ServerPlayerEntity p, RunState s, String who, int yen) {
        String name = "Shrine attendant";
        if (s.scenarios.contains(CHARM + s.day * 8 + slot(s, p))) {
            Talk.say(p, name, "You've one already for tonight. Two doesn't make it twice as strong. Ask anyone.", Talk.leave("Right."));
            return;
        }
        if (!pay(p, s, yen, name)) return;
        s.scenarios.add(CHARM + s.day * 8 + slot(s, p));
        s.markDirty();
        Talk.say(p, name, "A little brocade bag on a cord, stitched 厄除け, for warding things off. \"Keep it by your bed tonight. It's only good for the one night, out here: the foxes see to that.\"",
                Talk.leave("Thank you."));
    }

    private static void lunch(ServerPlayerEntity p, RunState s) {
        String who = "Priest";
        if (already(p, "lunch", who, "You've eaten. Twice would be greed, and I'd have to say something.") || !pay(p, s, 400, who)) return;
        did(p, "lunch");
        Body.eat(p, s, 520, 260);
        spend(p, s, 30, () -> Talk.say(p, who, "Rice, miso, pickles, sesame tofu and something from the garden, on a lacquer tray, on the veranda, in silence. It's the best thing you've eaten in weeks.",
                Talk.leave("Thank you for the meal.")));
    }

    private static void incense(ServerPlayerEntity p, RunState s) {
        String who = "Priest";
        if (already(p, "incense", who, "They'll know you came. Once is enough for them.")) return;
        did(p, "incense");
        List<Integer> dead = new ArrayList<>(s.dead);
        String name = Roster.get(dead.get(dead.size() - 1)).firstName();
        Talk.say(p, who, "He lights the stick for you and you stand it in the sand for " + name + ". The smoke goes straight up, and then, for no reason, bends towards the path you came up by.\n\n\"There was a girl here this morning,\" he says, \"lighting one for her too. She stood here a long time.\"",
                Talk.leave("..."));
        Shadow.saw(s, "She lit incense for " + name + " at Koun-ji the same morning you did.");
    }

    private static void fields(ServerPlayerEntity p, RunState s) {
        String who = "Farmer's wife";
        if (already(p, "fields", who, "You've done your share today. Go on, before your back finds out.")) return;
        did(p, "fields");
        spend(p, s, 120, () -> {
            s.yen += 1000;
            s.markDirty();
            Body.eat(p, s, 300, 200);
            RunManager.sendState(p, s);
            Talk.say(p, who, "Two hours bent over the rows, pulling leeks and stacking them on the cart. Your back's a mess. She gives you ¥1,000 in an envelope and two rice balls wrapped in leaves, and tells you you're useless and to come back next week.",
                    Talk.leave("Thank you."));
        });
    }

    private static void veranda(ServerPlayerEntity p, RunState s) {
        String who = "Old woman";
        if (already(p, "veranda", who, "Again? You'll wear the boards out. Go on, the tea's gone cold.")) return;
        did(p, "veranda");
        Body.eat(p, s, 120, 300);
        spend(p, s, 20, () -> Talk.say(p, who, "She pours you tea and pushes a dried persimmon at you, and talks about the fields as they were. You don't have to say anything. It's the most rested you've felt since you came here.",
                Talk.leave("Thank you.")));
    }

    private static void ema(ServerPlayerEntity p, RunState s) {
        String who = "Shrine keeper";
        if (already(p, "ema", who, "One wish a day. Leave the god some room.")) return;
        List<Talk.Option> wishes = new ArrayList<>();
        List<Integer> girls = new ArrayList<>();
        for (int g = 0; g < Roster.girlsFor(Math.max(1, s.party.size())); g++) if (available(s, g) && s.fondness[g] >= 1) girls.add(g);
        girls.sort((a, b) -> Integer.compare(s.fondness[b], s.fondness[a]));
        for (int g : girls.subList(0, Math.min(3, girls.size()))) {
            int girl = g;
            wishes.add(Talk.option("Write " + Roster.get(g).firstName() + "'s name.", q -> {
                if (!pay(q, s, 300, who)) return;
                did(q, "ema");
                s.fondness[girl] = Math.min(5, s.fondness[girl] + 1);
                s.markDirty();
                Talk.say(q, who, "You write her name, and yours, and hang it at the back where nobody will read it. By Monday, somehow, she's heard. Girls always hear.", Talk.leave("..."));
                if (!s.mystery().isYandere(girl) && s.day >= 3) {
                    String name = Roster.get(girl).firstName();
                    RunManager.later(20 * 90, () -> Phone.fromHer(q.server, s, pick("I read your ema.", "I took " + name + "'s name off your ema. It looks better with mine.",
                            "You spelled " + name + " wrong. I fixed it.")));
                }
            }));
        }
        wishes.add(Talk.option("Write \"Let me get home safe tonight.\"", q -> {
            if (!pay(q, s, 300, who)) return;
                did(q, "ema");
            s.scenarios.add(CHARM + s.day * 8 + slot(s, q));
            s.markDirty();
            Talk.say(q, who, "You hang it at the front, where the god will see it first. The keeper nods, as if he's read that one a lot lately.", Talk.leave("Thank you."));
        }));
        wishes.add(Talk.leave("Actually, never mind."));
        Talk.say(p, who, "Five-sided boards, a horse painted on one side. Write your wish on the other and hang it on the rack. What will you wish for?", wishes.toArray(Talk.Option[]::new));
    }

    // ------------------------------------------------------------------ the weekend bus

    /** The buses on the ticket machine today: only on days off. */
    static List<Bus> buses(RunState s) {
        return s.started && s.day <= Schedule.DAYS && !Schedule.isSchoolDay(s.day) ? BUSES : List.of();
    }

    private static String tier(RunState s, String easy, String medium, String hard, String impossible) {
        return new String[]{easy, medium, hard, impossible}[s.difficulty.ordinal()];
    }

    private static String pick(String... lines) {
        return lines[RANDOM.nextInt(lines.length)];
    }

    // ------------------------------------------------------------------ developer testing

    /**
     * Developer testing only (KOKUHAKU_STAGE=weekend): a Sunday (KOKUHAKU_DAY, 7 if not set; 6 is the festival), a girl who likes you, the morning's
     * texts, then out to wherever she said (KOKUHAKU_WEEKEND_VENUE), and her afternoon, with screenshots on the way.
     */
    static void dev(ServerPlayerEntity p, RunState s) {
        String day = System.getenv("KOKUHAKU_DAY");
        s.day = day == null ? 7 : Integer.parseInt(day.trim());
        int girl = 0;
        while (s.mystery().isYandere(girl) == !"her".equals(System.getenv("KOKUHAKU_WEEKEND_WHO"))) girl++;
        s.fondness[girl] = 3;
        s.talkDays[girl] = 3;
        s.minute = FIRST_TEXT - 6;
        s.markDirty();
        plans.clear();
        plansDay = -1;
        RunManager.sendState(p, s);
        Kokuhaku.LOG.info("WEEKEND dev: day {}, {} likes you", s.day, Roster.get(girl).firstName());
        RunManager.later(20 * 3, () -> {
            for (int i = 0; i < 3; i++) RunManager.hurryMinute(p.server, s);
            String forced = System.getenv("KOKUHAKU_WEEKEND_VENUE");
            if (forced != null && !plans.isEmpty()) {
                Plan old = plans.get(0);
                plans.set(0, new Plan(0, old.girl, Venue.valueOf(forced), old.kind, old.textAt));
                plans.removeIf(q -> q.index != 0 && q.venue == Venue.valueOf(forced));
            }
            // KOKUHAKU_WEEKEND_BUS=n: the weekend bus n from the Tanohara platform's machine instead, and a look at the machine.
            String bus = System.getenv("KOKUHAKU_WEEKEND_BUS");
            if (bus != null) {
                for (int i = 0; i < 20; i++) RunManager.hurryMinute(p.server, s);
                Stations.devBus(p, s, 2, Stations.STOPS.size() + Integer.parseInt(bus));
                RunManager.later(20, () -> ServerPlayNetworking.send(p, Net.SHOT, PacketByteBufs.empty()));
                RunManager.later(20 * 25, () -> {
                    ServerPlayNetworking.send(p, Net.SHOT, PacketByteBufs.empty());
                    Kokuhaku.LOG.info("WEEKEND dev: off the bus at {}", p.getBlockPos());
                });
                return;
            }
            for (int i = 0; i < 20; i++) RunManager.hurryMinute(p.server, s);
            RunManager.later(20 * 4, () -> {
                ServerPlayNetworking.send(p, Net.SHOT, PacketByteBufs.empty());
                if (plans.isEmpty()) return;
                Plan plan = plans.get(0);
                s.minute = plan.venue.from + 5;
                RunManager.sendState(p, s);
                Vec3d at = ground(p.getServerWorld(), plan.venue.x + 0.5 + 9, plan.venue.y, plan.venue.z + 0.5 + 3);
                if (at == null) at = Vec3d.ofBottomCenter(plan.venue.pos()).add(9, 0, 3);
                p.teleport(p.getServerWorld(), at.x, at.y, at.z, 0f, 5f);
                Kokuhaku.LOG.info("WEEKEND dev: at {} for {}", plan.venue, plan.name());
                RunManager.later(20 * 8, () -> {
                    if (plan.her != null) {
                        Vec3d her = plan.her.getEyePos();
                        double dx = her.x - p.getX(), dz = her.z - p.getZ();
                        float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90);
                        p.teleport(p.getServerWorld(), p.getX(), p.getY(), p.getZ(), yaw, 8f);
                    }
                    Kokuhaku.LOG.info("WEEKEND dev: she's {}", plan.her == null ? "not there" : "there");
                    RunManager.later(20 * 3, () -> {
                        ServerPlayNetworking.send(p, Net.SHOT, PacketByteBufs.empty());
                        if (plan.her == null) return;
                        RunManager.later(20 * 2, () -> {
                            meet(p, s, plan);
                            RunManager.later(20 * 2, () -> {
                                ServerPlayNetworking.send(p, Net.SHOT, PacketByteBufs.empty());
                                RunManager.later(20 * 2, () -> {
                                    Talk.choose(p, 0);
                                    RunManager.later(20 * 3, () -> {
                                        ServerPlayNetworking.send(p, Net.SHOT, PacketByteBufs.empty());
                                        Kokuhaku.LOG.info("WEEKEND dev: done, fondness {}", s.fondness[plan.girl]);
                                    });
                                });
                            });
                        });
                    });
                });
            });
        });
    }
}
