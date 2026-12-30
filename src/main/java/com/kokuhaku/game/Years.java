package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.entity.StudentEntity;
import com.kokuhaku.world.town.School;
import com.kokuhaku.world.town.Town;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * The rest of the school: the first years (green ribbons and ties) and the third years (red), two forms each,
 * a handful of each form seen about. They come in through the gate in the morning, change their shoes, sit in
 * their own rooms downstairs, have their lessons in whatever rooms your year isn't using and PE out on the
 * sports ground, and go home. She's in your year, never theirs: none of them is ever a suspect, nor holds one of
 * the clues, nor is counted. A few of them see things, though, and have their own month (YearsStory), and the
 * clubs that keep them on after school will have you along. Each year has its own trip, which yours doesn't go on,
 * and while they're away their rooms are empty.
 */
public final class Years {
    /** Their faces come after the cook's: ten first years, then ten third years, girls on the even ones. */
    public static final int FIRST_SKIN = Roster.TOTAL + 22, PER_FORM = 5, FORMS = 4, COUNT = PER_FORM * FORMS;
    /** 1-A, 1-B, 3-A, 3-B, and the rooms they have homeroom in. */
    private static final String[] FORM_NAMES = {"1-A", "1-B", "3-A", "3-B"};
    private static final int[] FORM_ROOMS = {1, 2, 3, 4};
    private static final String[] NAMES = {
            "Kana Mizuno", "Hiroki Takeda", "Momo Kurata", "Yuki Arakawa", "Hina Sugiyama",
            "Kota Hirose", "Airi Noguchi", "Taichi Morita", "Rena Ichikawa", "Sora Uchida",
            "Reina Fujisawa", "Kazuma Ishida", "Misaki Tsuchiya", "Ryota Kanda", "Yuka Hoshino",
            "Daisuke Imai", "Nozomi Kawano", "Tetsuya Shiraishi", "Asuka Morimoto", "Genki Oyama"};
    /** The third years' school trip to Kyoto, Monday to Thursday of the third week; the first years' two days at outdoor school in the fourth. */
    static final int KYOTO_FROM = 15, KYOTO_TO = 18, CAMP_FROM = 23, CAMP_TO = 24;
    /** In through the gate from twenty to eight; the clubs keep some of them on after school. */
    private static final int ARRIVE = 7 * 60 + 38, CLUBS_UNTIL = 17 * 60 + 10, AT_THE_LOCKERS = 5;
    /**
     * Monday morning on the sports ground, the whole school, from the second week. It's a long way round from the
     * foyer, so out there from half seven; the head at eight; back in for homeroom.
     */
    static final int ASSEMBLY_FROM = 7 * 60 + 30, ASSEMBLY_TO = 8 * 60 + 10, ASSEMBLY_FIRST_DAY = 8, HEAD_SPEAKS = 8 * 60;
    /** The podium on the west touchline; the lines run east from it, two to a class. */
    private static final double PODIUM_X = -513, PODIUM_Z = -62, FIRST_IN_LINE = -508.5, IN_LINE = 1.1, BETWEEN_LINES = 1.25;
    private static final Vec3d GATE = new Vec3d(-642, 22, -83);
    private static final double UNSEEN = 44, REMARK_AT = 3.2;
    private static final int REMARK_EVERY = 900, CHECK_EVERY = 40;
    private static final String[] CLUB_SPOTS = {"field", "tennis", "gym", "center:07", "center:Library"};
    private static final Random RANDOM = new Random();

    private static final Set<String> remarked = new HashSet<>();
    private static int lastRemark = -REMARK_EVERY, ticks = 0, gate = -1;
    private static boolean toldAssembly = false;

    private Years() {
    }

    static void clear() {
        remarked.clear();
        lastRemark = -REMARK_EVERY;
        ticks = 0;
        gate = -1;
        toldAssembly = false;
    }

    // ----------------------------------------------------------------- who

    public static boolean isOne(StudentEntity e) {
        return isOne(e.getSkin());
    }

    public static boolean isOne(int skin) {
        return skin >= FIRST_SKIN && skin < FIRST_SKIN + COUNT;
    }

    private static int index(StudentEntity e) {
        return e.getSkin() - FIRST_SKIN;
    }

    /** 1 or 3. */
    static int year(int index) {
        return index < 2 * PER_FORM ? 1 : 3;
    }

    private static int form(int index) {
        return index / PER_FORM;
    }

    static boolean girl(int index) {
        return index % 2 == 0;
    }

    static String name(int index) {
        return NAMES[index];
    }

    /** "1-A", "3-B". */
    static String formName(int index) {
        return FORM_NAMES[form(index)];
    }

    /** Which of them this is, or -1 for anyone else. */
    static int indexOf(StudentEntity e) {
        return isOne(e) ? index(e) : -1;
    }

    /** What their club is after school, as a place: field, tennis, gym, the music room or the library. */
    static String clubSpot(int index) {
        return CLUB_SPOTS[index % CLUB_SPOTS.length];
    }

    /** Whether the club keeps them on after the bell. */
    static boolean staysForClub(int index) {
        return index % 3 == 0;
    }

    /** Whoever's about of this one, if anyone: not anyone a scene already has hold of. */
    static StudentEntity find(MinecraftServer server, int index) {
        for (StudentEntity e : all(server)) if (index(e) == index && !e.isRemoved() && !e.isAiDisabled()) return e;
        return null;
    }

    /** One of them, made here and now, for a scene that needs them in it. */
    static StudentEntity summon(ServerWorld world, int index, Vec3d at) {
        return make(world, index, at);
    }

    /** What's on the door under the room's name: whose homeroom it is. */
    public static String formOf(int room) {
        for (int f = 0; f < FORMS; f++) if (FORM_ROOMS[f] == room) return "Class " + FORM_NAMES[f];
        return "";
    }

    /** Away on their own trip: Kyoto for the third years, outdoor school for the first. */
    static boolean away(int year, int day) {
        return year == 3 ? day >= KYOTO_FROM && day <= KYOTO_TO : year == 1 && day >= CAMP_FROM && day <= CAMP_TO;
    }

    /** Monday morning, everyone out on the sports ground; and once more, the morning after the first of them dies. */
    static boolean assembly(RunState s) {
        return assemblyDay(s) && !Festival.on(s) && s.minute >= ASSEMBLY_FROM && s.minute < ASSEMBLY_TO;
    }

    private static boolean assemblyDay(RunState s) {
        return Schedule.isSchoolDay(s.day) && (s.day >= ASSEMBLY_FIRST_DAY && Schedule.weekday(s.day) == 0 || Turning.specialAssembly(s));
    }

    /**
     * Where someone stands at assembly: a class is two lines, girls and boys, out from the podium in register order.
     * Classes from 1-A at the north to 3-B at the south.
     */
    static Vec3d inLine(int klass, boolean girl, int place) {
        double z = PODIUM_Z - 7 + (klass * 2 + (girl ? 0 : 1)) * BETWEEN_LINES;
        return new Vec3d(FIRST_IN_LINE + place * IN_LINE, 22, z + 0.5);
    }

    static Routines.Target lineUp(Town town, int klass, boolean girl, int place) {
        Vec3d at = inLine(klass, girl, place);
        return new Routines.Target("assembly:" + klass + ":" + (girl ? 0 : 1) + ":" + place, town.graph.nearest(at), null, Float.NaN);
    }

    // ----------------------------------------------------------- the day

    private static Random daily(RunState s, int index) {
        return new Random(s.seed ^ s.day * 4241L ^ index * 92821L ^ 0x59454152L);
    }

    private static int arrives(RunState s, int index) {
        // Assembly mornings everyone's in early: it's a long walk out to the lines.
        if (assemblyDay(s)) return ARRIVE - 25 + daily(s, index).nextInt(12);
        return ARRIVE + daily(s, index).nextInt(32);
    }

    /** Out of the gate and home: some at the bell, the clubs later on. */
    private static int leaves(RunState s, int index) {
        Random r = daily(s, index);
        r.nextInt(32);
        return index % 3 == 0 ? CLUBS_UNTIL - r.nextInt(30) : Schedule.AFTER_SCHOOL + 3 + r.nextInt(20);
    }

    /** At school at all today, and at this time. */
    static boolean present(RunState s, int index) {
        if (s.day > Schedule.DAYS || s.devoted || YearsStory.absent(s, index)) return false;
        if (Festival.on(s)) return s.minute >= Festival.OPENS + index * 5 && s.minute < Festival.CLOSES - 30 + index;
        if (!Schedule.isSchoolDay(s.day) || away(year(index), s.day)) return false;
        return s.minute >= arrives(s, index) && s.minute < leaves(s, index);
    }

    /** Which room a form has a period in: home if it's free, else the next room along that nobody in your year is using. One PE a day each, outside. */
    static int roomFor(RunState s, int form, int period) {
        int weekday = Schedule.weekday(s.day);
        if ((form + weekday * 2) % Schedule.PERIOD_START.length == period) return 0;
        boolean[] taken = new boolean[Schedule.ROOMS + 1];
        for (int g = 0; g < Schedule.GROUPS; g++) {
            int r = Schedule.roomFor(s.seed, weekday, period, g);
            if (r > 0) taken[r] = true;
        }
        // Your year's two homerooms aren't lent out.
        taken[Schedule.HOMEROOM_2A] = taken[Schedule.HOMEROOM_2A + 1] = true;
        int room = 0;
        for (int f = 0; f <= form; f++) {
            if ((f + weekday * 2) % Schedule.PERIOD_START.length == period || away(f < 2 ? 1 : 3, s.day)) continue;
            room = freeRoom(taken, FORM_ROOMS[f]);
            if (room < 0) return -1;
            taken[room] = true;
        }
        return room;
    }

    /**
     * The first free room from a form's own on: an empty classroom in the classroom block if there is one, and only
     * then the lab, the art, music or home economics room over in the front block.
     */
    private static int freeRoom(boolean[] taken, int from) {
        for (boolean special : new boolean[]{false, true}) {
            for (int i = 0; i < Schedule.ROOMS; i++) {
                int room = (from - 1 + i) % Schedule.ROOMS + 1;
                if (!taken[room] && (School.ROOMS[room - 1].block() == 0) == special) return room;
            }
        }
        return -1;
    }

    private static Routines.Target seat(Town town, int room, int index) {
        List<Town.Seat> seats = town.seats.get(Schedule.roomKey(room));
        if (seats == null || seats.isEmpty()) return new Routines.Target("hall", town.place("hall:" + Schedule.roomKey(room)), null, Float.NaN);
        List<Town.Seat> chairs = seats.stream().filter(seat -> seat.chair() != null).toList();
        // Spread out, the way a few in a room always are.
        int place = index % PER_FORM;
        Town.Seat seat = chairs.get((place * 4 + form(index)) % chairs.size());
        return new Routines.Target("seat" + room, seat.node(), seat.chair(), 180f);
    }

    private static Routines.Target scattered(String why, String place, Town town, Random r, int steps) {
        return new Routines.Target(why + ":" + place, town.graph.wander(town.place(place), steps, r), null, Float.NaN);
    }

    private static int gate(Town town) {
        if (gate < 0) gate = town.graph.nearest(GATE);
        return gate;
    }

    /** Where they should be now. "gone" means out of the gate. */
    static Routines.Target target(int index, RunState s, Town town) {
        Random r = daily(s, index);
        int m = s.minute, form = form(index), home = FORM_ROOMS[form];
        if (!present(s, index)) return new Routines.Target("gone", gate(town), null, Float.NaN);
        if (Festival.on(s)) return scattered("festival", "field", town, r, 9);
        if (m < arrives(s, index) + AT_THE_LOCKERS) return scattered("lockers", "foyer", town, r, 1);
        if (assembly(s)) return lineUp(town, year(index) == 1 ? form : form + 2, girl(index), index % PER_FORM / 2);
        if (m >= Schedule.AFTER_SCHOOL) return scattered("club", CLUB_SPOTS[index % CLUB_SPOTS.length], town, r, 3);
        if (m >= Schedule.LUNCH && m < Schedule.PERIOD_START[4]) {
            // Lunch at their desks, like everyone else's little brothers and sisters. A few out in the yard.
            if (index % 4 == 3 && !Rain.indoors(s)) return scattered("yard", "courtyard_e", town, r, 2);
            return seat(town, home, index);
        }
        int last = Schedule.PERIOD_START.length - 1;
        if (m < Schedule.PERIOD_START[0] || m >= Schedule.PERIOD_START[last] + Schedule.PERIOD_LENGTH) return seat(town, home, index);
        for (int p = 0; p < Schedule.PERIOD_START.length; p++) {
            int start = Schedule.PERIOD_START[p];
            if (m < start - 1 || m >= start + Schedule.PERIOD_LENGTH) continue;
            int room = roomFor(s, form, p);
            if (room == 0) return scattered("pe", "field", town, r, 4);
            if (room < 0) return seat(town, home, index);
            return seat(town, room, index);
        }
        // Between lessons: out in the corridor by wherever they're due next.
        for (int p = 0; p < Schedule.PERIOD_START.length; p++) {
            if (Schedule.PERIOD_START[p] <= m) continue;
            int room = roomFor(s, form, p);
            return scattered("break", room == 0 ? "foyer" : "hall:" + Schedule.roomKey(room <= 0 ? home : room), town, r, 3);
        }
        return seat(town, home, index);
    }

    // -------------------------------------------------------- in and out

    private static List<StudentEntity> all(MinecraftServer server) {
        return new ArrayList<>(server.getOverworld().getEntitiesByType(Kokuhaku.STUDENT, Years::isOne));
    }

    private static StudentEntity make(ServerWorld world, int index, Vec3d at) {
        StudentEntity e = Kokuhaku.STUDENT.create(world);
        if (e == null) return null;
        e.refreshPositionAndAngles(at.x, at.y, at.z, RANDOM.nextFloat() * 360f, 0f);
        e.setSkin(FIRST_SKIN + index);
        e.setCustomName(Text.literal(NAMES[index]));
        world.spawnEntity(e);
        return e;
    }

    private static List<Vec3d> route(StudentEntity e, Town town, Routines.Target t) {
        return inPlace(WalkRoute.routeFor(e, town, t.node()), t.key());
    }

    /** In line at assembly is a place on the grass, not the nearest waypoint: the way there, and then that last step. */
    static List<Vec3d> inPlace(List<Vec3d> way, String key) {
        if (!key.startsWith("assembly:")) return way;
        List<Vec3d> points = new ArrayList<>(way);
        points.add(place(null, key));
        return points;
    }

    /** Where a key says to stand, or otherwise wherever it was going to be. */
    static Vec3d place(Vec3d otherwise, String key) {
        if (!key.startsWith("assembly:")) return otherwise;
        String[] k = key.split(":");
        return inLine(Integer.parseInt(k[1]), "0".equals(k[2]), Integer.parseInt(k[3]));
    }

    /** Called every tick. Comes and goes out of sight, faces the podium, and says hello as you pass. */
    static void tick(MinecraftServer server, RunState s, List<ServerPlayerEntity> living, Town town) {
        ticks++;
        if (ticks % 10 == 0) faceThePodium(server, s);
        if (ticks % 20 == 0) remarks(s, living, all(server));
        if (ticks % CHECK_EVERY != 0) return;
        ServerWorld world = server.getOverworld();
        Map<Integer, StudentEntity> here = new HashMap<>();
        for (StudentEntity e : all(server)) {
            if (here.containsKey(index(e))) {
                e.discard();
                continue;
            }
            here.put(index(e), e);
        }
        BlockPos g = town.graph.pos(gate(town));
        boolean gateSeen = world.getClosestPlayer(g.getX(), g.getY(), g.getZ(), UNSEEN, false) != null;
        for (int i = 0; i < COUNT; i++) {
            StudentEntity e = here.get(i);
            boolean should = present(s, i);
            if (e == null) {
                // In through the gate, where nobody's looking.
                if (should && !gateSeen && !Townsfolk.night(s.minute)) {
                    StudentEntity made = make(world, i, Vec3d.ofBottomCenter(g));
                    if (made != null) update(made, s, town);
                }
                continue;
            }
            if (should) continue;
            boolean seen = world.getClosestPlayer(e, UNSEEN) != null;
            if (!seen || !e.hasRoute() && e.getPos().squaredDistanceTo(Vec3d.ofBottomCenter(g)) < 9) e.discard();
        }
    }

    /** Once a game minute: on their way if where they should be has changed. */
    static void update(MinecraftServer server, RunState s, Town town) {
        for (StudentEntity e : all(server)) update(e, s, town);
    }

    private static void update(StudentEntity e, RunState s, Town town) {
        if (e.isTalking() || e.isAiDisabled() || e.isWalkingAway()) return;
        Routines.Target t = target(index(e), s, town);
        if (t.chair() != null && Seats.isClaimed(BlockPos.ofFloored(t.chair()))) t = new Routines.Target(t.key() + ":moved", t.node(), null, Float.NaN);
        String key = t.key() + "@" + t.node();
        if (e.isHeadingTo(key)) return;
        e.setRoute(key, route(e, town, t), t.chair(), t.yaw());
    }

    /** A lesson passes in a blink for you: anyone you can't see is already where they should be. */
    static void settle(MinecraftServer server, RunState s, Town town) {
        ServerWorld world = server.getOverworld();
        Map<Integer, StudentEntity> here = new HashMap<>();
        for (StudentEntity e : all(server)) here.put(index(e), e);
        for (int i = 0; i < COUNT; i++) {
            StudentEntity e = here.get(i);
            Routines.Target t = target(i, s, town);
            boolean gone = t.key().equals("gone");
            BlockPos p = town.graph.pos(t.node());
            Vec3d at = Vec3d.ofBottomCenter(p);
            if (e == null) {
                if (gone || world.getClosestPlayer(at.x, at.y, at.z, Routines.WATCHED, false) != null) continue;
                e = make(world, i, at);
                if (e == null) continue;
            } else if (world.getClosestPlayer(e, Routines.WATCHED) != null) {
                update(e, s, town);
                continue;
            }
            if (gone) {
                e.discard();
                continue;
            }
            List<Vec3d> way = route(e, town, t);
            Vec3d end = t.key().startsWith("assembly:") ? way.get(way.size() - 1) : at;
            e.placeAt("", end);
            e.setRoute(t.key() + "@" + t.node(), List.of(end), t.chair(), t.yaw());
        }
    }

    /** In line, everyone faces the front. Anyone who's arrived turns to the podium. */
    private static void faceThePodium(MinecraftServer server, RunState s) {
        if (!assembly(s)) return;
        for (StudentEntity e : server.getOverworld().getEntitiesByType(Kokuhaku.STUDENT, StudentEntity::inLine)) e.faceFront(90f);
    }

    // ------------------------------------------------------------ talking

    private static String trip(int year) {
        return year == 3 ? "Kyoto" : "outdoor school";
    }

    /** What one of them says to you: you're their senpai, or their kouhai. Nothing about any of it that you could use. */
    static String line(RunState s, int index) {
        String own = YearsStory.line(s, index);
        if (own != null) return own;
        int year = year(index), day = s.day, dead = s.dead.size();
        Random r = new Random(s.seed ^ day * 31L ^ index * 131L);
        int from = year == 3 ? KYOTO_FROM : CAMP_FROM, to = year == 3 ? KYOTO_TO : CAMP_TO;
        if (year == 1) {
            if (day >= from - 3 && day < from) return "Senpai! We're off to " + trip(1) + " soon. Two whole days with no lessons. Did your year like it?";
            if (day > to && day <= to + 2) return "Senpai, outdoor school was freezing. Somebody cried at the campfire. ...It wasn't me.";
            if (dead >= 3) return "Senpai... my mum says I'm not to walk home on my own any more. You should be careful too. Everyone in your year should.";
            if (dead >= 1) return "Senpai, is it true? About the one in your year? Everyone in our class is whispering about it. Sorry. I shouldn't ask.";
            String[] lines = {"G-good morning, senpai!", "Senpai! Is it true the second years get the best trip?", "Ah, senpai. Sorry, I'm in the way, aren't I.",
                    "Senpai, which club are you in? I still haven't picked one.", "Senpai! The third years said we're not allowed on the roof. Is that true?"};
            return lines[r.nextInt(lines.length)];
        }
        if (day >= from - 3 && day < from) return "Kyoto next week, kouhai. Temples, temples and a curfew. Don't burn the school down while we're gone.";
        if (day > to && day <= to + 2) return "Back from Kyoto. I brought too many yatsuhashi. Here, kouhai. Don't tell the first years.";
        if (dead >= 3) return "Kouhai. Look after your year. Nobody in ours is saying it, but we're all counting.";
        if (dead >= 1) return "Kouhai. I'm sorry about your classmate. ...Go home in twos. That's all.";
        String[] lines = {"What is it, kouhai? We've got mock exams. Make it quick.", "Don't run in the corridor, kouhai. Someone'll put it in the book.",
                "Kouhai. You're in the way of the stairs.", "Oh, it's you. Second years have it easy, you know. Enjoy it.",
                "Need something, kouhai? I'm only here to hand my form in."};
        return lines[r.nextInt(lines.length)];
    }

    /** True if this was one of them, and they've had their say. */
    static boolean talk(ServerPlayerEntity p, RunState s, StudentEntity e) {
        if (!isOne(e)) return false;
        e.getNavigation().stop();
        e.getLookControl().lookAt(p, 30f, 30f);
        int i = index(e);
        // The first years bow to you a little.
        if (year(i) == 1) e.wave(30);
        Talk.say(p, NAMES[i] + ", " + FORM_NAMES[form(i)], line(s, i), e.getId(), YearsStory.answers(p, s, e, i, Talk.leave(year(i) == 1 ? "See you." : "Sorry, senpai.")));
        return true;
    }

    /** Passing in the corridor: a first year says hello, a third year says something. Now and then, not every time. */
    private static void remarks(RunState s, List<ServerPlayerEntity> living, List<StudentEntity> pupils) {
        if (ticks - lastRemark < REMARK_EVERY) return;
        for (ServerPlayerEntity p : living) {
            if (RunManager.inScene(p) || Talk.waiting(p) || p.hasVehicle()) continue;
            for (StudentEntity e : pupils) {
                int i = index(e);
                if (!e.hasRoute() || e.squaredDistanceTo(p) > REMARK_AT * REMARK_AT || !e.canSee(p) || !remarked.add(s.day + ":" + i)) continue;
                lastRemark = ticks;
                String said = year(i) == 1 ? (s.minute < Schedule.HOMEROOM ? "Morning, senpai!" : RANDOM.nextBoolean() ? "S-sorry, senpai!" : "Hello, senpai.")
                        : RANDOM.nextBoolean() ? "Mind out, kouhai." : "Afternoon, kouhai.";
                if (year(i) == 1) e.wave(24);
                p.sendMessage(Text.literal(NAMES[i].substring(0, NAMES[i].indexOf(' ')) + ": \"" + said + "\"").formatted(Formatting.GRAY, Formatting.ITALIC), true);
                return;
            }
        }
    }

    /** The Monday assembly, for whoever's out there for it. The head says what heads say. */
    static void minute(RunState s, List<ServerPlayerEntity> living) {
        if (s.minute % 60 == 0 && !living.isEmpty()) {
            List<StudentEntity> about = all(living.get(0).server);
            Kokuhaku.LOG.info("Years: {} first and third years about at {}, {} sat down", about.size(), Schedule.clock(s.minute), about.stream().filter(StudentEntity::isSittingDown).count());
        }
        if (!assembly(s)) {
            toldAssembly = false;
            return;
        }
        if (toldAssembly || s.minute < HEAD_SPEAKS) return;
        toldAssembly = true;
        String line = s.dead.isEmpty() ? "The head talks about greeting people in the corridor, and the litter by the bike sheds. The first years are fidgeting."
                : "The head asks for a moment's silence. The whole school, first years to third, stands there in rows. Nobody fidgets.";
        boolean special = Turning.specialAssembly(s);
        if (special) line = Turning.assemblyLine(s);
        boolean heard = false;
        for (ServerPlayerEntity p : living) {
            if (Math.abs(p.getX() - PODIUM_X - 9) < 16 && Math.abs(p.getZ() - PODIUM_Z) < 20 && Math.abs(p.getY() - 22) < 4) {
                heard = true;
                if (special) {
                    // The head's words first, as subtitles; the card once they're done.
                    Turning.assembled(p, s, new Vec3d(PODIUM_X, 23.6, PODIUM_Z));
                    String card = line;
                    RunManager.later(Turning.SPEECH_TICKS, () -> {
                        if (!p.isDisconnected()) RunManager.tell(p, "Special Assembly", card);
                    });
                } else RunManager.tell(p, "Monday Assembly", line);
            }
            // Late, and still on the way in: you can see it from the road.
            else if (special && p.squaredDistanceTo(PODIUM_X, 22, PODIUM_Z) < 160 * 160) Zones.murmur(p, "Out on the sports field, the whole school's standing in rows. Nobody's talking.");
        }
        // Only if one of you was there to see who kept looking round.
        if (special && heard) Turning.assemblyNote(s);
    }

    /** Said in homeroom: whose trip it is, and whose rooms downstairs are empty. Null if nothing. */
    static String tripNews(RunState s) {
        String story = YearsStory.news(s);
        if (story != null) return story;
        int d = s.day;
        if (d == KYOTO_FROM - 3) return "The third years leave for Kyoto on Monday, so the bottom corridor's yours till Friday. Don't get any ideas.";
        if (d >= KYOTO_FROM && d <= KYOTO_TO) return "The third years are still in Kyoto. Their rooms downstairs are locked, so keep out of them.";
        if (d == KYOTO_TO + 1) return "The third years are back from Kyoto. If one of them gives you a souvenir, say thank you.";
        if (d == CAMP_FROM - 1) return "The first years go off to outdoor school tomorrow. Two days. Try not to miss them.";
        if (d >= CAMP_FROM && d <= CAMP_TO) return "The first years are away at outdoor school, so it'll be quieter on the stairs.";
        if (d == CAMP_TO + 1) return "The first years are back from outdoor school, and apparently somebody cried. Be nice.";
        return null;
    }
}
