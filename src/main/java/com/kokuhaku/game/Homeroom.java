package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.entity.StudentEntity;
import com.kokuhaku.game.Roster.Student;
import com.kokuhaku.net.Net;
import com.kokuhaku.world.town.Town;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.nbt.StringNbtReader;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Homeroom, in 2-A's own room, first thing and last thing. You sit at your desk by the window at the back. Whoever's
 * on duty calls the class to its feet and the bow, Ms. Kuroda takes the register name by name, and anyone who answers
 * gets looked at. Anyone who can't, doesn't: the first morning after, she gets to the name and stops, and there are
 * flowers on the desk. Then the notices, who's on duty and who's cleaning, and it's off to first period. At the end of
 * the day it's the same again, shorter, and goodbye. 2-B have theirs next door with Mr. Shibata.
 */
public final class Homeroom {
    static final String TEACHER_A = "Ms. Kuroda";
    /** The last lesson ends at 15:35 and the bell for home goes at 15:50: closing homeroom's in between. */
    public static final int CLOSING = Schedule.PERIOD_START[Schedule.PERIOD_START.length - 1] + Schedule.PERIOD_LENGTH;
    private static final int EARLIEST = Schedule.HOMEROOM - 15, LATEST_MORNING = Schedule.PERIOD_START[0] - 9, LATEST_CLOSING = Schedule.AFTER_SCHOOL - 4;
    private static final int MORNING_HOLD = Schedule.PERIOD_START[0] - 4, CLOSING_HOLD = Schedule.AFTER_SCHOOL - 1;
    private static final int CHECK_EVERY = 10, GATHER_MOST = 320, GATHER_LEAST = 40, ANSWER_TICKS = 240, BOW_TICKS = 30, GAP = 10;
    private static final double BLOCKS_PER_TICK = 0.2, ENOUGH_SAT = 0.85, VASES_FROM = 24;
    /** The chairs face the board, north; the teacher faces the class. */
    private static final float FACE_BOARD = 180f, FACE_CLASS = 0f, MOST_NECK = 75f, TURN_PER_TICK = 9f;
    private static final double BEHIND_CHAIR = 0.85, TOO_CLOSE = 3.5;
    /** Your desk: the window side at the back, and anyone with you beside or in front of you. */
    private static final Vec3d YOUR_DESK = com.kokuhaku.world.town.School.YOUR_DESK;
    private static final String[] FLOWERS = {"potted_white_tulip", "potted_oxeye_daisy", "potted_azure_bluet", "potted_lily_of_the_valley"};
    private static final String[] NOTICES = {
            "The library wants its books back. You know who you are.",
            "Someone's left a lunchbox in the music room. It's been there since Tuesday. Claim it or it goes in the bin.",
            "Uniform check on Friday. Ties done up, and I don't want to see any trainers.",
            "Bikes in the racks, not against the wall by the gate. The caretaker's had enough.",
            "Club forms are due back by the end of the week. Yes, even you.",
            "The vending machine in the foyer is broken. Kicking it won't help. I've seen the dent.",
            "Careers survey on your desks. Fill it in honestly. 'Undecided' is a perfectly good answer."};
    private static final String[] CLEANING = {"Rows one and two, the room. Three and four, the corridor and the stairs.",
            "Window side, the room. Corridor side, the corridor. Back row, the stairs down to the shoe lockers.",
            "Front half, the room. Back half, the corridor and the toilets. Don't argue, it's on the rota."};

    private enum Stage { TO_SEATS, GATHER, BEATS }

    /** One box: who's named, what's said, who the camera looks at, something that happens first, and a reply for you to pick if it's your turn. */
    private static final class Beat {
        String name, line;
        StudentEntity by;
        Runnable first;
        int pause = -1;
        boolean yours;
        /** Nothing's said: the box goes, so you can see the room. */
        boolean silent;
        List<Talk.Option> options = new ArrayList<>();
    }

    private static final class Scene {
        boolean closing;
        final List<ServerPlayerEntity> players = new ArrayList<>();
        ServerPlayerEntity lead;
        Stage stage = Stage.TO_SEATS;
        int left, wait, waited, age, gathered, holdAt;
        /** Ticks left of the whole class looking round at you. */
        int stare;
        StudentEntity teacher, speaker;
        /** Everyone sat down in the room when it started, and their chair. */
        final Map<StudentEntity, BlockPos> pupils = new LinkedHashMap<>();
        final Deque<Beat> beats = new ArrayDeque<>();
    }

    /** Developer testing only: "x,y,z,yaw,pitch" to watch homeroom from, standing, instead of sitting at your desk. */
    private static final String WATCH = System.getenv("KOKUHAKU_HRWATCH");
    private static Scene scene = null;
    private static int ticks = 0, morningDone = 0, closingDone = 0, vasesOn = 0, carvedOn = 0;
    private static final List<Entity> vases = new ArrayList<>(), carvings = new ArrayList<>();
    /** Who's been shown their desk today. */
    private static final java.util.Set<java.util.UUID> sawCarving = new java.util.HashSet<>();
    /** Developer testing only: -1, or which of the month's wrong mornings to have today whatever the day (0 stare, 1 the dead read out, 2 the desk). */
    private static int devDread = -1;
    /** The second week's morning the class turns round, and the last week's mornings she reads out the dead. */
    private static final int STARE_WEEK_FROM = 8, STARE_WEEK_TO = 14, LAST_WEEK = 22, STARE_TICKS = 70;

    private Homeroom() {
    }

    static void clear() {
        scene = null;
        ticks = morningDone = closingDone = vasesOn = carvedOn = 0;
        vases.forEach(Entity::discard);
        vases.clear();
        carvings.forEach(Entity::discard);
        carvings.clear();
        sawCarving.clear();
        swept = false;
        devDread = -1;
    }

    /** Whether the clock waits: once it's due to be over, until it is. */
    static boolean holds(RunState s) {
        return scene != null && s.minute >= scene.holdAt;
    }

    static boolean active(ServerPlayerEntity p) {
        return scene != null && scene.players.contains(p);
    }

    /** One of the class homeroom's holding at their desk just now. */
    static boolean holding(StudentEntity e) {
        return scene != null && (scene.pupils.containsKey(e) || scene.teacher == e);
    }

    // ------------------------------------------------------------ the room

    private static Town.Room room(Town town) {
        return town.rooms.get(Schedule.roomKey(Schedule.HOMEROOM_2A));
    }

    private static String family(String name) {
        int space = name.indexOf(' ');
        return space < 0 ? name : name.substring(space + 1);
    }

    /** Everyone in a form, in register order: by family name, as the register is. */
    static List<Student> form(Traits.Homeroom form, int party) {
        List<Student> list = new ArrayList<>();
        for (int id : Roster.active(party)) if (Roster.get(id).homeroom() == form) list.add(Roster.get(id));
        list.sort(Comparator.comparing(st -> family(st.name())));
        return list;
    }

    /** The desks in a homeroom in register order: corridor side to the windows, a column at a time, front to back. Yours aren't in it. */
    private static List<Town.Seat> desks(Town town, int room, int party) {
        List<Town.Seat> seats = town.seats.get(Schedule.roomKey(room));
        if (seats == null) return List.of();
        List<Town.Seat> chairs = new ArrayList<>(seats.stream().filter(seat -> seat.chair() != null).toList());
        // Both rooms have their windows to the west.
        boolean windowsWest = true;
        chairs.sort(Comparator.<Town.Seat>comparingDouble(seat -> windowsWest ? -seat.chair().x : seat.chair().x).thenComparingDouble(seat -> seat.chair().z));
        if (room == Schedule.HOMEROOM_2A) {
            chairs.removeAll(yours(town, party));
            // A desk to spare: it's the one beside yours, so there's a gap at the window and you can see the front.
            if (chairs.size() > form(Traits.Homeroom.A, party).size()) {
                chairs.stream().min(Comparator.comparingDouble(seat -> seat.chair().squaredDistanceTo(YOUR_DESK))).ifPresent(chairs::remove);
            }
        }
        List<Town.Seat> standing = seats.stream().filter(seat -> seat.chair() == null).toList();
        chairs.addAll(standing);
        return chairs;
    }

    /** Your desks, slot 0's first. */
    private static List<Town.Seat> yours(Town town, int party) {
        List<Town.Seat> chairs = new ArrayList<>(town.seats.getOrDefault(Schedule.roomKey(Schedule.HOMEROOM_2A), List.of()).stream().filter(seat -> seat.chair() != null).toList());
        chairs.sort(Comparator.comparingDouble(seat -> seat.chair().squaredDistanceTo(YOUR_DESK)));
        return chairs.subList(0, Math.min(Math.max(1, party), chairs.size()));
    }

    /** Where a second year sits for homeroom: their own desk in 2-A or 2-B. */
    static Routines.Target seat(Student st, RunState s, Town town) {
        int room = st.homeroom() == Traits.Homeroom.A ? Schedule.HOMEROOM_2A : Schedule.HOMEROOM_2A + 1;
        List<Town.Seat> desks = desks(town, room, s.party.size());
        if (desks.isEmpty()) return new Routines.Target("homeroom", town.place("hall:" + Schedule.roomKey(room)), null, Float.NaN);
        int k = Math.max(0, form(st.homeroom(), s.party.size()).indexOf(st));
        Town.Seat seat = desks.get(Math.min(k, desks.size() - 1));
        return new Routines.Target("homeroom", seat.node(), seat.chair(), FACE_BOARD);
    }

    /** Monday assembly: in your class's lines on the sports ground, girls and boys, in register order. */
    static Routines.Target lineUp(Student st, RunState s, Town town) {
        int place = 0;
        for (Student other : form(st.homeroom(), s.party.size())) {
            if (other.id() == st.id()) break;
            if (other.female() == st.female()) place++;
        }
        return Years.lineUp(town, st.homeroom() == Traits.Homeroom.A ? 2 : 3, st.female(), place);
    }

    /** Which room a member of staff has homeroom in right now, or -1: Ms. Kuroda 2-A, Mr. Shibata 2-B, and four more downstairs. */
    static int teacherRoom(int staff, RunState s) {
        int m = s.minute;
        boolean on = Schedule.isSchoolDay(s.day) && !Festival.on(s) && (m >= Schedule.HOMEROOM - 6 && m < MORNING_HOLD || m >= CLOSING && m < Schedule.AFTER_SCHOOL);
        if (!on) return -1;
        return switch (staff) {
            case 0 -> Schedule.HOMEROOM_2A;
            case 1 -> Schedule.HOMEROOM_2A + 1;
            case 2, 3 -> Years.away(1, s.day) ? -1 : staff - 1;
            case 4, 5 -> Years.away(3, s.day) ? -1 : staff - 1;
            default -> -1;
        };
    }

    // ------------------------------------------------------------ the tick

    static void tick(MinecraftServer server, RunState s, List<ServerPlayerEntity> living, Town town) {
        ticks++;
        if (ticks % 40 == 0) vases(server, s, living, town);
        if (ticks % 10 == 0) carvings(server, s, living, town);
        if (scene != null) {
            run(s, town);
            return;
        }
        if (ticks % CHECK_EVERY != 0 || s.day > Schedule.DAYS || !Schedule.isSchoolDay(s.day) || SkiTrip.today(s) || Festival.on(s) || Living.active(s) || Kept.on(s) || s.devoted) return;
        Town.Room room = room(town);
        if (room == null) return;
        boolean morning = s.minute >= EARLIEST && s.minute <= LATEST_MORNING && morningDone != s.day;
        boolean closing = s.minute >= CLOSING && s.minute <= LATEST_CLOSING && closingDone != s.day;
        if (!morning && !closing) return;
        List<ServerPlayerEntity> here = new ArrayList<>();
        int expected = 0;
        for (ServerPlayerEntity p : living) {
            if (RunManager.isGhost(p) || Ward.isAdmitted(p)) continue;
            expected++;
            if (room.contains(p.getPos()) && !RunManager.inScene(p) && !WalkScene.active(p) && !Talk.waiting(p) && !LunchScene.active(p)) here.add(p);
        }
        if (here.isEmpty()) return;
        // Early, and not everyone's here: it starts when the bell goes, with whoever is.
        if (morning && s.minute < Schedule.HOMEROOM && here.size() < expected) return;
        start(server, s, town, here, closing);
    }

    private static void start(MinecraftServer server, RunState s, Town town, List<ServerPlayerEntity> here, boolean closing) {
        Scene c = new Scene();
        c.closing = closing;
        c.players.addAll(here);
        c.players.sort(Comparator.comparingInt(p -> Math.max(0, s.party.indexOf(p.getUuid()))));
        c.lead = c.players.get(0);
        c.holdAt = closing ? CLOSING_HOLD : MORNING_HOLD;
        if (closing) closingDone = s.day;
        else morningDone = s.day;
        scene = c;
        // Early: the rest of the wait goes by in a moment, and it's the bell.
        if (!closing && s.minute < Schedule.HOMEROOM) RunManager.skipMinutes(server, s, Schedule.HOMEROOM - s.minute);
        // Whoever's still out of sight on the way in is at their desk by the bell. Anyone you can see walks in.
        RunManager.later(3, () -> {
            DayDread.letGoAll();
            for (StudentEntity e : RunManager.studentsOf(server)) {
                if (e.getSkin() < Roster.TOTAL && Roster.get(e.getSkin()).homeroom() == Traits.Homeroom.A && e.getSkin() != s.livingWith) Routines.settle(e, s, town);
            }
        });
        List<Town.Seat> mine = yours(town, s.party.size());
        for (ServerPlayerEntity p : c.players) {
            RunManager.setBusy(p, true);
            if (p.hasVehicle() || WATCH != null) continue;
            int slot = Math.max(0, s.party.indexOf(p.getUuid()));
            c.left = Math.max(c.left, walk(p, town, mine.get(Math.min(slot, mine.size() - 1)).node()));
        }
        Kokuhaku.LOG.info("Homeroom ({}) day {} at {} with {} of you", closing ? "closing" : "morning", s.day, Schedule.clock(s.minute), c.players.size());
    }

    /** The camera walks you to your desk, as long as the walk is. */
    private static int walk(ServerPlayerEntity p, Town town, int to) {
        List<Vec3d> points = new ArrayList<>(List.of(p.getPos()));
        for (int n : town.graph.path(town.graph.nearest(p.getPos()), to, 1)) points.add(Vec3d.ofBottomCenter(town.graph.pos(n)));
        List<Vec3d> way = WalkRoute.fit(p.getServerWorld(), points, p);
        if (way.size() < 2) return 0;
        int length = Math.max(10, (int) (new PathWalker(way).length() / BLOCKS_PER_TICK));
        RunManager.sendWalk(p, way, length, false);
        return length;
    }

    private static void run(RunState s, Town town) {
        Scene c = scene;
        c.players.removeIf(p -> p.isRemoved() || !p.isAlive());
        if (c.players.isEmpty() || s.day > Schedule.DAYS) {
            finish(s, town);
            return;
        }
        if (!c.players.contains(c.lead)) c.lead = c.players.get(0);
        c.age++;
        switch (c.stage) {
            case TO_SEATS -> {
                if (--c.left > 0) return;
                List<Town.Seat> mine = yours(town, s.party.size());
                if (WATCH != null) {
                    // Developer testing only: watch it from where you're told to stand, instead of from your desk.
                    String[] v = WATCH.split(",");
                    c.lead.teleport(c.lead.getServerWorld(), Double.parseDouble(v[0]), Double.parseDouble(v[1]), Double.parseDouble(v[2]), Float.parseFloat(v[3]), Float.parseFloat(v[4]));
                    c.stage = Stage.GATHER;
                    return;
                }
                for (ServerPlayerEntity p : c.players) {
                    if (p.hasVehicle()) continue;
                    Town.Seat seat = mine.get(Math.min(Math.max(0, s.party.indexOf(p.getUuid())), mine.size() - 1));
                    BlockPos chair = BlockPos.ofFloored(seat.chair());
                    BlockPos aisle = town.graph.pos(seat.node());
                    p.teleport(p.getServerWorld(), aisle.getX() + 0.5, aisle.getY(), aisle.getZ() + 0.5, FACE_BOARD, 0f);
                    Seats.sit(p, chair, p.getServerWorld().getBlockState(chair));
                    if (!c.closing && carveDay(s)) RunManager.later(30, () -> showCarving(p, s, seat.chair()));
                }
                c.stage = Stage.GATHER;
            }
            case GATHER -> gather(c, s, town);
            case BEATS -> beats(c, s);
        }
    }

    /** Waits a moment for the stragglers and the teacher, then it starts with whoever's sat down. */
    private static void gather(Scene c, RunState s, Town town) {
        MinecraftServer server = c.lead.server;
        ServerWorld world = c.lead.getServerWorld();
        Town.Room room = room(town);
        c.gathered++;
        if (c.teacher == null || c.teacher.isRemoved()) c.teacher = teacher(server);
        List<Student> form = form(Traits.Homeroom.A, s.party.size());
        DayDread.letGoAll();
        int due = 0, sat = 0;
        for (StudentEntity e : RunManager.studentsOf(server)) {
            if (e.getSkin() >= Roster.TOTAL || Roster.get(e.getSkin()).homeroom() != Traits.Homeroom.A) continue;
            if (e.getPos().squaredDistanceTo(room.x1() + 6, room.y(), room.z1() + 7) > 50 * 50) continue;
            due++;
            if (e.isSittingDown() && room.contains(e.getPos())) sat++;
        }
        BlockPos front = town.graph.pos(Teachers.front(town, Schedule.HOMEROOM_2A));
        boolean teacherIn = c.teacher != null && c.teacher.getPos().squaredDistanceTo(Vec3d.ofBottomCenter(front)) < 2.5 * 2.5;
        if (c.gathered < GATHER_MOST && (c.gathered < GATHER_LEAST || sat < due * ENOUGH_SAT || !teacherIn)) return;
        // She's at the front, whatever kept her.
        if (c.teacher != null) {
            if (!teacherIn) c.teacher.placeAt("", Vec3d.ofBottomCenter(front));
            c.teacher.getNavigation().stop();
            c.teacher.setAiDisabled(true);
            face(c.teacher, FACE_CLASS);
        }
        for (StudentEntity e : RunManager.studentsOf(server)) {
            if (e.getSkin() >= Roster.TOTAL || !e.isSittingDown() || !room.contains(e.getPos())) continue;
            e.getNavigation().stop();
            e.setAiDisabled(true);
            c.pupils.put(e, e.getBlockPos());
        }
        layVases(world, s, town);
        c.stage = Stage.BEATS;
        c.wait = GAP;
        script(c, s, form);
        Kokuhaku.LOG.info("Homeroom: {} of 2-A at their desks, {} due, teacher {} (front {}), you at {}", c.pupils.size(), due, c.teacher == null ? "missing" : c.teacher.getBlockPos().toShortString(), front.toShortString(), c.lead.getBlockPos().toShortString());
        logNextDoor(server, s, town);
    }

    /** 2-B have theirs next door at the same time, without you: how many of them are sat at their desks for it. */
    private static void logNextDoor(MinecraftServer server, RunState s, Town town) {
        Town.Room b = town.rooms.get(Schedule.roomKey(Schedule.HOMEROOM_2A + 1));
        if (b == null) return;
        int due = 0, sat = 0;
        List<String> astray = new ArrayList<>();
        for (StudentEntity e : RunManager.studentsOf(server)) {
            if (e.getSkin() >= Roster.TOTAL || Roster.get(e.getSkin()).homeroom() != Traits.Homeroom.B || e.getSkin() == s.livingWith) continue;
            // Not anyone who isn't meant to be in yet: late today, off sick, or somewhere they'd rather be.
            if (!"homeroom".equals(Routines.target(e.getSkin(), s, town).key())) continue;
            due++;
            if (e.isSittingDown() && b.contains(e.getPos())) sat++;
            else astray.add(e.getName().getString() + " " + e.getBlockPos().toShortString());
        }
        int teacher = Teachers.front(town, Schedule.HOMEROOM_2A + 1);
        Kokuhaku.LOG.info("Homeroom: {} of 2-B at their desks, {} due, front {}{}", sat, due, town.graph.pos(teacher).toShortString(), astray.isEmpty() ? "" : ", not sat: " + astray);
    }

    private static StudentEntity teacher(MinecraftServer server) {
        return server.getOverworld().getEntitiesByType(Kokuhaku.STUDENT, e -> Teachers.isOne(e) && TEACHER_A.equals(e.getName().getString())).stream().findFirst().orElse(null);
    }

    private static void face(StudentEntity e, float yaw) {
        e.setYaw(yaw);
        e.setBodyYaw(yaw);
        e.setHeadYaw(yaw);
    }

    // ------------------------------------------------------------ the script

    private static StudentEntity find(Scene c, int id) {
        for (StudentEntity e : c.pupils.keySet()) if (e.getSkin() == id) return e;
        return null;
    }

    private static Beat say(String name, String line, StudentEntity by) {
        Beat b = new Beat();
        b.name = name;
        b.line = line;
        b.by = by;
        return b;
    }

    private static Beat teacherSays(Scene c, String line) {
        return say(TEACHER_A, line, c.teacher);
    }

    private static Beat narration(String line) {
        return say("", line, null);
    }

    /** "Here." the way each of them says it. */
    private static String answer(Student st, Random r) {
        return switch (st.personality()) {
            case CHEERFUL -> r.nextBoolean() ? "Here!" : "Here, here!";
            case SHY -> "...here.";
            case COLD -> "Present.";
            case GOSSIP -> r.nextBoolean() ? "Hereee." : "Here. Sorry. Here.";
            case POLITE -> "Present, Ms. Kuroda.";
            case SPORTY -> "Here!";
        };
    }

    /** Two names a day, in register order, round and round: the duty pair, who call the class up and down. */
    private static List<Object> duty(RunState s, List<Object> register) {
        List<Object> could = new ArrayList<>();
        for (Object o : register) {
            if (o instanceof Student st && (s.dead.contains(st.id()) || s.caught.contains(st.id()) || People.notInFirstThing(s, st.id()))) continue;
            could.add(o);
        }
        if (could.size() < 2) return could;
        int schoolDay = 0;
        for (int d = 1; d < s.day; d++) if (Schedule.isSchoolDay(d)) schoolDay++;
        int at = schoolDay * 2 % could.size();
        return List.of(could.get(at), could.get((at + 1) % could.size()));
    }

    private static String called(Object o) {
        return o instanceof Student st ? st.firstName() : ((ServerPlayerEntity) o).getName().getString();
    }

    private static String familyOf(Object o) {
        return o instanceof Student st ? family(st.name()) : ((ServerPlayerEntity) o).getName().getString();
    }

    private static void script(Scene c, RunState s, List<Student> form) {
        Random r = new Random(s.seed ^ s.day * 7027L ^ (c.closing ? 1 : 0));
        // The register: everyone in 2-A, and you, by family name.
        List<Object> register = new ArrayList<>(form);
        register.addAll(c.players);
        register.sort(Comparator.comparing(o -> familyOf(o).toLowerCase(java.util.Locale.ROOT)));
        List<Object> onDuty = duty(s, register);
        if (!c.closing) commands(c, s, onDuty, "Good morning, Ms. Kuroda!", true);
        if (!c.closing) {
            c.beats.add(teacherSays(c, s.dead.isEmpty() ? "Good morning. Settle down. Register." : "Good morning. ...Settle down, please. Register."));
            register(c, s, register, r);
            if (stareDay(s)) stare(c);
            notices(c, s, r);
        } else {
            closingNotices(c, s, r);
        }
        List<String> names = new ArrayList<>();
        for (Object o : onDuty) names.add(o instanceof ServerPlayerEntity p && c.players.contains(p) ? "you" : called(o));
        String pair = String.join(" and ", names);
        if (!c.closing) {
            if (!names.isEmpty()) c.beats.add(teacherSays(c, "On duty today, " + pair + ". The board, the windows and the class journal."));
            c.beats.add(teacherSays(c, "Cleaning. " + CLEANING[Math.floorMod(s.day, CLEANING.length)]));
            List<String> subjects = Schedule.subjects(s.seed, Schedule.weekday(s.day));
            String first = subjects.isEmpty() ? null : subjects.get(0);
            c.beats.add(teacherSays(c, first == null ? "That's all." : "That's all. First period's " + first + ", " + Schedule.room(first, s.day) + ". Don't dawdle."));
        } else {
            if (!names.isEmpty()) c.beats.add(teacherSays(c, pair.substring(0, 1).toUpperCase() + pair.substring(1) + ", the windows and the journal before you go, please."));
            commands(c, s, onDuty, "Goodbye, Ms. Kuroda!", false);
        }
    }

    /** Stand, bow, and (in the morning) sit: called by whoever's on duty, or by you if it's you. */
    private static void commands(Scene c, RunState s, List<Object> onDuty, String chorus, boolean sitAfter) {
        Object caller = onDuty.isEmpty() ? null : onDuty.get(0);
        boolean you = caller instanceof ServerPlayerEntity p && p == c.lead;
        StudentEntity by = caller instanceof Student st ? find(c, st.id()) : null;
        String name = caller == null ? "On duty" : called(caller);
        Beat stand = say(you ? c.lead.getName().getString() : name, "Stand.", by);
        stand.first = () -> stand(c);
        if (you) yours(stand, "\"Stand.\"");
        stand.pause = 24;
        c.beats.add(stand);
        Beat bow = say(you ? c.lead.getName().getString() : name, "Bow.", by);
        bow.first = () -> bow(c);
        if (you) yours(bow, "\"Bow.\"");
        bow.pause = 14;
        c.beats.add(bow);
        Beat all = say("Class 2-A", chorus, null);
        all.pause = 40;
        c.beats.add(all);
        if (!sitAfter) return;
        Beat sit = say(you ? c.lead.getName().getString() : name, "Sit.", by);
        sit.first = () -> sit(c);
        if (you) yours(sit, "\"Sit.\"");
        sit.pause = 26;
        c.beats.add(sit);
    }

    /** A line for you to say: the only option, so you're the one saying it, and the class moves when you do. */
    private static void yours(Beat b, String label) {
        Runnable act = b.first;
        b.first = null;
        b.yours = true;
        b.name = "On duty";
        b.line = "It's you today. Everyone's waiting for you to say it.";
        b.options.add(Talk.option(label, q -> {
            if (act != null) act.run();
            if (scene != null) scene.wait = 22;
        }));
    }

    private static int harukaDay(RunState s) {
        return 15 + new Random(s.seed ^ 0x484152554B41L).nextInt(5);
    }

    private static void register(Scene c, RunState s, List<Object> register, Random r) {
        boolean skipped = false;
        for (Object o : register) {
            if (o instanceof ServerPlayerEntity p) {
                String called = "\"" + p.getName().getString() + ".\"";
                if (p == c.lead) {
                    Beat b = say("The register", called, c.teacher);
                    b.yours = true;
                    b.options.add(Talk.option("\"Here.\"", q -> {
                    }));
                    b.options.add(Talk.option("\"Present.\"", q -> {
                    }));
                    b.options.add(Talk.option("Say nothing.", q -> scene.beats.addFirst(teacherSays(scene, "...I can see you, you know. Answer when you're called."))));
                    c.beats.add(b);
                } else {
                    Beat b = say("The register", called + "  —  \"Here.\"", c.teacher);
                    c.beats.add(b);
                }
                continue;
            }
            Student st = (Student) o;
            String called = "\"" + family(st.name()) + ".\"";
            String they = st.female() ? "she" : "he", their = st.female() ? "Her" : "His";
            if (s.dead.contains(st.id())) {
                if (s.registered.contains(st.id())) {
                    if (readsTheDead(s)) {
                        readDead(c, s, st, called, st.id() == lastDead(s, register));
                        continue;
                    }
                    skipped = true;
                    continue;
                }
                Beat b = say("The register", called, c.teacher);
                b.pause = 80;
                b.first = () -> {
                    s.registered.add(st.id());
                    s.markDirty();
                };
                c.beats.add(b);
                Beat after = narration("Nobody answers. She looks at the desk with the flowers on it for a long moment. Then she goes on to the next name, and her voice is different.");
                after.pause = 120;
                c.beats.add(after);
                continue;
            }
            if (s.caught.contains(st.id())) {
                // Taken away. The first morning she gets as far as the name; after that it isn't on the list.
                if (s.registered.contains(st.id())) {
                    skipped = true;
                    continue;
                }
                Beat b = say("The register", called, c.teacher);
                b.pause = 60;
                b.first = () -> {
                    s.registered.add(st.id());
                    s.markDirty();
                };
                c.beats.add(b);
                Beat after = narration("She stops, and draws a line through it. Nobody looks at the empty desk. Everybody knows why it's empty.");
                after.pause = 90;
                c.beats.add(after);
                continue;
            }
            if (People.stayingHome(s, st.id())) {
                String[] off = {"Off today. " + their + " mother rang in.", "Off sick. Again.", "Not in today. ...No, I don't know why.", "Off. " + their + " family called the office."};
                Beat b = teacherSays(c, called + "  ...  " + off[r.nextInt(off.length)]);
                b.pause = 50 + b.line.length() / 2;
                c.beats.add(b);
                continue;
            }
            if (People.late(s, st.id())) {
                Beat b = teacherSays(c, called + "  ...  Not in yet. We've been told " + they + "'ll be in later.");
                b.pause = 50 + b.line.length() / 2;
                c.beats.add(b);
                continue;
            }
            StudentEntity e = find(c, st.id());
            // Right beside you, a turn of the head would only fill the screen with them.
            if (e != null && e.squaredDistanceTo(c.lead) < TOO_CLOSE * TOO_CLOSE) e = null;
            Beat b = say(st.firstName(), called + "  —  \"" + answer(st, r) + "\"", e != null ? e : c.teacher);
            b.pause = 24 + b.line.length() / 3;
            c.beats.add(b);
        }
        if (skipped) c.beats.add(narration(s.dead.size() > 1 ? "There are names she skips now. Nobody looks at the empty desks." : "There's a name she skips now. Nobody looks at the empty desk."));
        // One morning a run, a name on the list that isn't anyone's. Not if it falls on a day off.
        if (s.day == harukaDay(s)) {
            Beat b = say("The register", "\"...Haruka?\"", c.teacher);
            b.pause = 90;
            c.beats.add(b);
            Beat after = narration("Nobody answers. Nobody in 2-A is called Haruka. She marks her present anyway, and doesn't seem to notice she's done it.");
            after.first = () -> {
                s.notes.add("Day " + s.day + ": at the register, Ms. Kuroda called for a Haruka. Nobody answered. She marked her present.");
                s.markDirty();
            };
            c.beats.add(after);
        }
    }

    private static void notices(Scene c, RunState s, Random r) {
        List<String> said = new ArrayList<>();
        String trip = Years.tripNews(s);
        if (trip != null) said.add(trip);
        String lying = Clues.notice(s);
        if (lying != null) said.add(lying);
        if (Years.assembly(s) || Schedule.weekday(s.day) == 0 && s.day >= Years.ASSEMBLY_FIRST_DAY) said.add("Thank you for standing nicely at assembly. Mostly.");
        if (s.day < Festival.DAY) said.add("The festival's on Saturday, up on the sports ground. Every year has a stall. Ours is the one with the goldfish, so somebody had better learn how.");
        if (!s.dead.isEmpty()) {
            boolean fresh = s.dead.stream().anyMatch(id -> !s.registered.contains(id) && Roster.get(id).homeroom() == Traits.Homeroom.A);
            said.add(fresh ? "There'll be a minute's silence at lunch. If anyone needs to talk to someone, the nurse's office is open all day. ...That's all I'm going to say about it."
                    : "The police are still asking that you go straight home after school. Not on your own. That's from the head, and it's from me.");
        }
        if (Rain.indoors(s)) said.add("Wet umbrellas in the stand downstairs, not along the corridor.");
        said.add(NOTICES[r.nextInt(NOTICES.length)]);
        // Never more than three: she's got a lesson to get to as well.
        for (String line : said.subList(0, Math.min(3, said.size()))) c.beats.add(teacherSays(c, line));
    }

    private static void closingNotices(Scene c, RunState s, Random r) {
        c.beats.add(teacherSays(c, s.dead.isEmpty() ? "Right. Quickly, before the bell." : "Right. Before you go."));
        int tomorrow = s.day + 1;
        if (Schedule.isSchoolDay(tomorrow) && tomorrow <= Schedule.DAYS) {
            List<String> subjects = Schedule.subjects(s.seed, Schedule.weekday(tomorrow));
            if (!subjects.isEmpty()) c.beats.add(teacherSays(c, "Tomorrow, first period is " + subjects.get(0) + ", " + Schedule.room(subjects.get(0), tomorrow) + ". Bring what you need for it."));
        } else {
            c.beats.add(teacherSays(c, "No school tomorrow. Have a good weekend, and do the homework on Sunday night like everyone else."));
        }
        String trip = Years.tripNews(s);
        if (trip != null && r.nextBoolean()) c.beats.add(teacherSays(c, trip));
        if (!s.dead.isEmpty()) c.beats.add(teacherSays(c, "Straight home. In twos at least. I mean it."));
    }

    // ------------------------------------------------------------ playing it

    private static int hold(String line) {
        return 40 + line.length();
    }

    private static void beats(Scene c, RunState s) {
        look(c);
        if (c.teacher != null) c.teacher.setWalkTalking(c.wait > 0 && c.speaker == c.teacher);
        if (c.wait > 0) {
            c.wait--;
            return;
        }
        if (Talk.waiting(c.lead)) {
            if (++c.waited > ANSWER_TICKS) Talk.choose(c.lead, 0);
            return;
        }
        Beat b = c.beats.poll();
        if (b == null) {
            finish(s, RunManager.town());
            return;
        }
        if (b.first != null) b.first.run();
        c.speaker = b.by;
        c.waited = 0;
        int id = b.by == null ? -1 : b.by.getId();
        for (ServerPlayerEntity p : c.players) {
            if (b.silent) Talk.close(p);
            else if (b.yours && p == c.lead) Talk.say(p, b.name, b.line, id, b.options.toArray(new Talk.Option[0]));
            else Talk.say(p, b.name, b.line, id);
        }
        c.wait = b.pause >= 0 ? b.pause : hold(b.line);
    }

    /** Everyone watches whoever's speaking; the teacher watches the class. */
    private static void look(Scene c) {
        if (c.stare > 0) {
            // All of them, round in their seats, at you. Further round than is comfortable, and all at once.
            c.stare--;
            for (StudentEntity e : c.pupils.keySet()) {
                ServerPlayerEntity nearest = c.players.stream().min(Comparator.comparingDouble(e::squaredDistanceTo)).orElse(c.lead);
                turnHead(e, nearest, 160f, 30f);
            }
            return;
        }
        Entity at = c.speaker;
        for (StudentEntity e : c.pupils.keySet()) {
            if (e == at) continue;
            Entity target = at != null ? at : c.teacher != null ? c.teacher : null;
            if (target != null) turnHead(e, target);
        }
        if (c.teacher != null && at != null && at != c.teacher) turnHead(c.teacher, at);
    }

    private static void turnHead(StudentEntity e, Entity at) {
        turnHead(e, at, MOST_NECK, TURN_PER_TICK);
    }

    private static void turnHead(StudentEntity e, Entity at, float most, float perTick) {
        float body = e.bodyYaw;
        float want = (float) (Math.toDegrees(Math.atan2(at.getZ() - e.getZ(), at.getX() - e.getX())) - 90);
        float neck = MathHelper.clamp(MathHelper.wrapDegrees(want - body), -most, most);
        float now = MathHelper.wrapDegrees(e.getHeadYaw() - body);
        e.setHeadYaw(body + now + MathHelper.clamp(neck - now, -perTick, perTick));
    }

    /** Up, behind their chairs. */
    private static void stand(Scene c) {
        for (Map.Entry<StudentEntity, BlockPos> entry : c.pupils.entrySet()) {
            StudentEntity e = entry.getKey();
            BlockPos chair = entry.getValue();
            e.standUp();
            e.refreshPositionAndAngles(chair.getX() + 0.5, chair.getY(), chair.getZ() + 0.5 + BEHIND_CHAIR, FACE_BOARD, 0f);
            face(e, FACE_BOARD);
        }
        if (!c.pupils.isEmpty()) c.lead.getServerWorld().playSound(null, c.lead.getBlockPos(), SoundEvents.BLOCK_WOOD_HIT, SoundCategory.NEUTRAL, 0.5f, 0.6f);
    }

    private static void bow(Scene c) {
        for (StudentEntity e : c.pupils.keySet()) e.setDoing(StudentEntity.BOWING);
        if (c.teacher != null) c.teacher.setDoing(StudentEntity.BOWING);
        RunManager.later(BOW_TICKS, () -> {
            for (StudentEntity e : c.pupils.keySet()) if (e.doing() == StudentEntity.BOWING) e.setDoing(StudentEntity.NOTHING);
            if (c.teacher != null && c.teacher.doing() == StudentEntity.BOWING) c.teacher.setDoing(StudentEntity.NOTHING);
        });
    }

    private static void sit(Scene c) {
        for (Map.Entry<StudentEntity, BlockPos> entry : c.pupils.entrySet()) entry.getKey().sitOn(entry.getValue(), FACE_BOARD);
        if (!c.pupils.isEmpty()) c.lead.getServerWorld().playSound(null, c.lead.getBlockPos(), SoundEvents.BLOCK_WOOD_HIT, SoundCategory.NEUTRAL, 0.5f, 0.7f);
    }

    private static void finish(RunState s, Town town) {
        Scene c = scene;
        scene = null;
        if (c == null) return;
        for (Map.Entry<StudentEntity, BlockPos> entry : c.pupils.entrySet()) {
            StudentEntity e = entry.getKey();
            if (e.isRemoved()) continue;
            if (e.doing() == StudentEntity.BOWING) e.setDoing(StudentEntity.NOTHING);
            // Still on their feet after the last bow: they go. Otherwise they're sat until the bell.
            if (!c.closing && !e.isSittingDown()) e.sitOn(entry.getValue(), FACE_BOARD);
            e.setAiDisabled(false);
        }
        if (c.teacher != null) {
            c.teacher.setWalkTalking(false);
            c.teacher.setAiDisabled(false);
        }
        for (ServerPlayerEntity p : c.players) {
            Talk.choose(p, -1);
            Talk.close(p);
            RunManager.setBusy(p, false);
            // Up and into the aisle, for wherever's next.
            if (p.hasVehicle()) p.stopRiding();
            if (!c.closing) RunManager.announceNext(p, s);
        }
        Kokuhaku.LOG.info("Homeroom over after {} ticks", c.age);
    }

    // ------------------------------------------------------------ the wrong mornings

    /** The first school day of a stretch that isn't the festival or the trip, or -1. */
    private static int firstSchoolDay(RunState s, int from, int to) {
        for (int d = from; d <= Math.min(to, Schedule.DAYS); d++) if (Schedule.isSchoolDay(d) && d != SkiTrip.day(s) && d != Festival.DAY) return d;
        return -1;
    }

    /** One morning in the second week: the second school day of it, or the first if that's all there is. */
    private static boolean stareDay(RunState s) {
        if (devDread == 0) return true;
        int first = firstSchoolDay(s, STARE_WEEK_FROM, STARE_WEEK_TO);
        if (first < 0) return false;
        int second = firstSchoolDay(s, first + 1, STARE_WEEK_TO);
        return s.day == (second > 0 ? second : first);
    }

    /** Nobody says anything. Then the whole class turns round in their seats to look at you, all at once, and back. */
    private static void stare(Scene c) {
        Beat hush = say("", "", null);
        hush.silent = true;
        hush.pause = 30;
        c.beats.add(hush);
        Beat turn = say("", "", null);
        turn.silent = true;
        turn.pause = STARE_TICKS + 24;
        turn.first = () -> {
            c.stare = STARE_TICKS;
            // Every chair in the room at once.
            c.lead.getServerWorld().playSound(null, c.lead.getBlockPos(), SoundEvents.BLOCK_WOOD_HIT, SoundCategory.NEUTRAL, 0.7f, 0.45f);
            for (ServerPlayerEntity p : c.players) {
                Fx.to(p).desaturate(0.45f, STARE_TICKS, 3).vignette(0.35f, STARE_TICKS + 10).send();
                Sfx.heartbeat(p, false);
            }
            Kokuhaku.LOG.info("Homeroom: the whole class turns to look at you");
        };
        c.beats.add(turn);
        c.beats.add(narration("Then they all turn back to the front at the same moment, and Ms. Kuroda carries on as if she hasn't noticed. Perhaps she hasn't."));
    }

    /** Some mornings in the last week she doesn't skip the dead. She reads their names out with everyone else's. */
    private static boolean readsTheDead(RunState s) {
        if (devDread == 1) return true;
        return s.day >= LAST_WEEK && s.day <= Schedule.DAYS && new Random(s.seed ^ s.day * 0x52454144L).nextInt(2) == 0;
    }

    /** The last of the dead on the register, in register order: the one somebody answers for. */
    private static int lastDead(RunState s, List<Object> register) {
        int last = -1;
        for (Object o : register) if (o instanceof Student st && s.dead.contains(st.id()) && s.registered.contains(st.id())) last = st.id();
        return last;
    }

    private static void readDead(Scene c, RunState s, Student st, String called, boolean last) {
        Beat b = say("The register", called, c.teacher);
        b.pause = 70;
        b.first = () -> {
            for (ServerPlayerEntity p : c.players) Fx.to(p).desaturate(0.5f, 70, 4).glitch(0.15f, 3).vignette(0.3f, 70).send();
        };
        c.beats.add(b);
        if (!last) {
            Beat none = narration("Nobody answers.");
            none.pause = 40;
            c.beats.add(none);
            return;
        }
        Town town = RunManager.town();
        Vec3d chair = town == null ? null : seat(st, s, town).chair();
        Beat here = say("", "\"...here.\"", null);
        here.pause = 60;
        here.first = () -> {
            for (ServerPlayerEntity p : c.players) {
                // From the desk with the flowers on it.
                if (chair != null) Sfx.at(p, com.kokuhaku.ModSounds.WHISPER, chair.add(0, 1.1, 0), 0.9f, 0.9f);
                else Sfx.whisper(p);
                Fx.to(p).glitch(0.3f, 4).desaturate(0.6f, 60, 2).send();
            }
            Kokuhaku.LOG.info("Homeroom: somebody answers for {}", st.firstName());
        };
        c.beats.add(here);
        Beat stop = teacherSays(c, "...");
        stop.pause = 90;
        c.beats.add(stop);
        Beat on = narration("Ms. Kuroda looks up at the desk with the flowers on it for a long time. Then she goes on to the next name, as if she hadn't stopped.");
        on.pause = 120;
        c.beats.add(on);
    }

    /** The first school morning of the last week, your name's been cut into your desk. */
    private static boolean carveDay(RunState s) {
        if (devDread == 2) return true;
        return s.day == firstSchoolDay(s, LAST_WEEK, Schedule.DAYS);
    }

    /** Your desk, for each of you here: your name on it, over and over, in the wood. Seen from the corridor's reach, like the vases. */
    private static void carvings(MinecraftServer server, RunState s, List<ServerPlayerEntity> living, Town town) {
        if (carvedOn != 0 && carvedOn != s.day) {
            carvings.forEach(Entity::discard);
            carvings.clear();
            sawCarving.clear();
            carvedOn = 0;
        }
        Town.Room room = room(town);
        if (room == null || s.devoted || Living.active(s) || Kept.on(s) || s.day > Schedule.DAYS) return;
        boolean near = living.stream().anyMatch(p -> p.getPos().squaredDistanceTo(room.x2() + 3.5, room.y(), room.z1() + 9) < VASES_FROM * VASES_FROM);
        if (!near) return;
        ServerWorld world = server.getOverworld();
        if (!swept) {
            // Anything left from a session that stopped before it could clear them away.
            swept = true;
            net.minecraft.util.math.Box box = new net.minecraft.util.math.Box(room.x1() - 1, room.y() - 1, room.z1() - 1, room.x2() + 2, room.y() + 4, room.z2() + 2);
            for (Entity e : world.getOtherEntities(null, box, e -> e.getCommandTags().contains(CARVING) && !carvings.contains(e))) e.discard();
        }
        if (!carveDay(s)) return;
        List<Town.Seat> mine = yours(town, s.party.size());
        if (carvedOn != s.day) {
            carvedOn = s.day;
            for (ServerPlayerEntity p : living) {
                int slot = s.party.indexOf(p.getUuid());
                if (slot < 0 || mine.isEmpty()) continue;
                Town.Seat seat = mine.get(Math.min(slot, mine.size() - 1));
                if (seat.chair() != null) carve(world, seat.chair(), p.getGameProfile().getName());
            }
        }
        // Walking up to it, rather than being sat at it for homeroom.
        for (ServerPlayerEntity p : living) {
            int slot = s.party.indexOf(p.getUuid());
            if (slot < 0 || mine.isEmpty() || sawCarving.contains(p.getUuid()) || active(p) || RunManager.inScene(p)) continue;
            Vec3d chair = mine.get(Math.min(slot, mine.size() - 1)).chair();
            if (chair != null && p.getPos().squaredDistanceTo(chair.add(0, 0, -0.5)) < 2.2 * 2.2) showCarving(p, s, chair);
        }
    }

    private static final String CARVING = "kokuhaku_carving";
    private static boolean swept = false;

    /** Lying flat on the desk lid: the name, again and again, dark in the wood. */
    private static void carve(ServerWorld world, Vec3d chair, String name) {
        Entity e = EntityType.TEXT_DISPLAY.create(world);
        if (e == null) return;
        String words = String.join(" ", java.util.Collections.nCopies(9, name)).replaceAll("[^A-Za-z0-9_ ]", "");
        try {
            e.readNbt(StringNbtReader.parse("{text:'{\"text\":\"" + words + "\",\"color\":\"#3a2416\"}',alignment:\"center\",background:0,line_width:68,"
                    + "transformation:{translation:[0f,0f,0f],left_rotation:[-0.7071068f,0f,0f,0.7071068f],right_rotation:[0f,0f,0f,1f],scale:[0.5f,0.5f,0.5f]}}"));
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException ex) {
            return;
        }
        // The desk's in front of the chair; the words start near your end of it and run away from you.
        e.refreshPositionAndAngles(chair.x, chair.y + 1.005, chair.z - 0.68, 0f, 0f);
        e.addCommandTag(CARVING);
        world.spawnEntity(e);
        carvings.add(e);
    }

    /** You see it: a moment of the picture going wrong, the scrape of it, and what it says. */
    private static void showCarving(ServerPlayerEntity p, RunState s, Vec3d chair) {
        if (p.isRemoved() || !sawCarving.add(p.getUuid())) return;
        Vec3d desk = chair.add(0, 1.0, -1);
        Sfx.at(p, com.kokuhaku.ModSounds.SCRAPE_METAL, desk, 0.45f, 0.8f);
        Fx.to(p).glitch(0.25f, 4).desaturate(0.4f, 120, 8).vignette(0.3f, 120)
                .at(8).subtitle("Your name's been cut into your desk. Over and over, all the way across, deep enough to catch your sleeve.", 120).send();
        String note = "Day " + s.day + ": your name cut into your desk, over and over, all the way across.";
        if (!s.notes.contains(note)) {
            s.notes.add(note);
            s.markDirty();
            Shadow.saw(s, "She was in before the caretaker, at your desk with the point of a compass. It took her an hour.");
        }
        Kokuhaku.LOG.info("Homeroom: {} finds their name on their desk", p.getGameProfile().getName());
    }

    /**
     * Developer testing only (KOKUHAKU_STAGE=v2stare, v2register or v2desk, through DayDread.dev): you're put in 2-A
     * just before the bell on the right sort of day, and that morning's wrongness happens whatever the day.
     */
    static void devDread(ServerPlayerEntity p, RunState s, int which) {
        devDread = which;
        int day = firstSchoolDay(s, which == 0 ? STARE_WEEK_FROM + 1 : LAST_WEEK, Schedule.DAYS);
        s.day = day < 0 ? s.day : day;
        s.minute = Schedule.HOMEROOM - 8;
        if (which == 1) {
            // Somebody in 2-A died a while back, and has been skipped every morning since.
            for (Student st : form(Traits.Homeroom.A, s.party.size())) {
                if (s.mystery().isYandere(st.id()) || !st.female()) continue;
                s.dead.add(st.id());
                s.diedOn[st.id()] = Math.max(1, s.day - 5);
                s.registered.add(st.id());
                break;
            }
        }
        morningDone = 0;
        s.markDirty();
        p.getServerWorld().setTimeOfDay(Schedule.worldTime(s.day, s.minute));
        RunManager.sendState(p, s);
        for (StudentEntity e : RunManager.studentsOf(p.server)) if (s.dead.contains(e.getSkin())) e.discard();
        settleAll(p.server, s);
        Talk.close(p);
        Vec3d aisle = YOUR_DESK.add(1, 0, 0);
        p.teleport(p.getServerWorld(), aisle.x, aisle.y, aisle.z, FACE_BOARD, 0f);
        Kokuhaku.LOG.info("Homeroom dev: {} on day {}", which == 0 ? "the class turns" : which == 1 ? "the dead read out" : "your desk", s.day);
    }

    // ------------------------------------------------------------ flowers

    /** A vase on every empty desk, in both rooms, from the morning after. */
    private static void vases(MinecraftServer server, RunState s, List<ServerPlayerEntity> living, Town town) {
        if (vasesOn != 0 && vasesOn != s.day) {
            vases.forEach(Entity::discard);
            vases.clear();
            vasesOn = 0;
        }
        if (vasesOn == s.day || s.dead.isEmpty() || !Schedule.isSchoolDay(s.day)) return;
        Town.Room room = room(town);
        if (room == null) return;
        // From the corridor outside the room: the doors are on its east side, and the corridor runs past them.
        boolean near = living.stream().anyMatch(p -> p.getPos().squaredDistanceTo(room.x2() + 3.5, room.y(), room.z1() + 9) < VASES_FROM * VASES_FROM);
        if (near) layVases(server.getOverworld(), s, town);
    }

    private static void layVases(ServerWorld world, RunState s, Town town) {
        if (vasesOn == s.day) return;
        vasesOn = s.day;
        for (int id : s.dead) {
            Student st = Roster.get(id);
            Routines.Target t = seat(st, s, town);
            if (t.chair() == null) continue;
            // The desk is in front of the chair, and the vase goes on the middle of it.
            Vec3d top = t.chair().add(0, 1.0, -1);
            String block = FLOWERS[id % FLOWERS.length];
            Entity e = EntityType.BLOCK_DISPLAY.create(world);
            if (e == null) continue;
            try {
                e.readNbt(StringNbtReader.parse("{block_state:{Name:\"minecraft:" + block + "\"},transformation:{translation:[-0.28f,-0.02f,-0.28f],left_rotation:[0f,0f,0f,1f],right_rotation:[0f,0f,0f,1f],scale:[0.56f,0.56f,0.56f]}}"));
            } catch (com.mojang.brigadier.exceptions.CommandSyntaxException ex) {
                continue;
            }
            e.setPosition(top);
            e.addCommandTag("kokuhaku_vase");
            world.spawnEntity(e);
            vases.add(e);
        }
    }

    // ------------------------------------------------------------ testing

    /**
     * Developer testing only (KOKUHAKU_STAGE=years): KOKUHAKU_DAY (3), KOKUHAKU_MINUTE (08:15 as 495), then each of
     * KOKUHAKU_LOOKS "x,y,z,yaw,pitch[,ticks]" separated by ';', a shot at the end of each. KOKUHAKU_DEAD=ids kills
     * them first (for the empty desks), and KOKUHAKU_SEAT=1 sits you at your desk for the scene.
     */
    static void dev(ServerPlayerEntity p, RunState s) {
        String day = System.getenv("KOKUHAKU_DAY"), minute = System.getenv("KOKUHAKU_MINUTE"), dead = System.getenv("KOKUHAKU_DEAD");
        s.day = day == null ? 3 : Integer.parseInt(day.trim());
        s.minute = minute == null ? Schedule.HOMEROOM - 10 : Integer.parseInt(minute.trim());
        if (dead != null) for (String id : dead.split(",")) if (!id.isBlank()) s.dead.add(Integer.parseInt(id.trim()));
        s.markDirty();
        p.getServerWorld().setTimeOfDay(Schedule.worldTime(s.day, s.minute));
        RunManager.sendState(p, s);
        for (StudentEntity e : RunManager.studentsOf(p.server)) if (s.dead.contains(e.getSkin())) e.discard();
        settleAll(p.server, s);
        // Whatever was being said when the stage came in (the call from downstairs) is over.
        Talk.close(p);
        String looks = System.getenv("KOKUHAKU_LOOKS");
        if (looks == null) return;
        devLook(p, looks.split(";"), 0);
    }

    static void settleAll(MinecraftServer server, RunState s) {
        Town town = RunManager.town();
        for (StudentEntity e : RunManager.studentsOf(server)) Routines.settle(e, s, town);
        Teachers.settle(server, s, town);
        Years.settle(server, s, town);
    }

    private static void devLook(ServerPlayerEntity p, String[] looks, int i) {
        if (i >= looks.length) {
            Kokuhaku.LOG.info("LOOKS done");
            return;
        }
        String[] v = looks[i].trim().split(",");
        if (v[0].equals("wait")) {
            // "wait,ticks": nothing but time going by (the scene runs, the clock goes on).
            RunManager.later(Integer.parseInt(v[1].trim()), () -> devLook(p, looks, i + 1));
            return;
        }
        if (v[0].equals("time")) {
            // "time,minute[,day]": jump there, and everyone where they'd be.
            RunState s = RunManager.state(p.server);
            if (v.length > 2) s.day = Integer.parseInt(v[2].trim());
            s.minute = Integer.parseInt(v[1].trim());
            s.markDirty();
            p.getServerWorld().setTimeOfDay(Schedule.worldTime(s.day, s.minute));
            RunManager.sendState(p, s);
            settleAll(p.server, s);
            RunManager.later(40, () -> devLook(p, looks, i + 1));
            return;
        }
        if (v[0].equals("talk")) {
            // "talk[,year]": speak to the nearest first or third year, as if you'd walked up to them.
            int year = v.length > 1 ? Integer.parseInt(v[1].trim()) : 0;
            StudentEntity near = null;
            for (StudentEntity e : p.getServerWorld().getEntitiesByType(Kokuhaku.STUDENT, e -> Years.isOne(e) && (year == 0 || Years.year(e.getSkin() - Years.FIRST_SKIN) == year))) {
                if (near == null || e.squaredDistanceTo(p) < near.squaredDistanceTo(p)) near = e;
            }
            if (near != null) {
                Vec3d at = near.getPos().add(near.getRotationVector().multiply(1.6, 0, 1.6));
                p.teleport(p.getServerWorld(), at.x, near.getY(), at.z, near.getYaw() + 180f, 5f);
                RunManager.talk(p, near);
                Kokuhaku.LOG.info("Talked to {}", near.getName().getString());
            }
            RunManager.later(90, () -> {
                ServerPlayNetworking.send(p, Net.SHOT, PacketByteBufs.empty());
                RunManager.later(20, () -> devLook(p, looks, i + 1));
            });
            return;
        }
        if (v[0].equals("shot")) {
            ServerPlayNetworking.send(p, Net.SHOT, PacketByteBufs.empty());
            Kokuhaku.LOG.info("LOOK {} at {}", i, Schedule.clock(RunManager.state(p.server).minute));
            RunManager.later(v.length > 1 ? Integer.parseInt(v[1].trim()) : 20, () -> devLook(p, looks, i + 1));
            return;
        }
        int hold = v.length > 5 ? Integer.parseInt(v[5].trim()) : 120;
        if (p.hasVehicle()) p.stopRiding();
        p.teleport(p.getServerWorld(), Double.parseDouble(v[0]), Double.parseDouble(v[1]), Double.parseDouble(v[2]), Float.parseFloat(v[3]), Float.parseFloat(v[4]));
        RunManager.later(hold, () -> {
            ServerPlayNetworking.send(p, Net.SHOT, PacketByteBufs.empty());
            Kokuhaku.LOG.info("LOOK {} at {}", i, Schedule.clock(RunManager.state(p.server).minute));
            RunManager.later(20, () -> devLook(p, looks, i + 1));
        });
    }
}
