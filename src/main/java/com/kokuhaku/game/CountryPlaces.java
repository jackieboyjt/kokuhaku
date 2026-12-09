package com.kokuhaku.game;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Who lives out in the hamlets, and what they do all day: the people, their animals and the birds, each with the
 * places they go and the hours they keep. Countryside brings a place to life when somebody comes near it.
 *
 * A place is a handful of named spots (block positions, with the way to face), a few ways joining them up for walking,
 * and the residents. To put people somewhere new, add a place: name its doors, lanes and benches, join them with
 * ways, and give each resident a day with at(). The heights are found on the ground when the place wakes, so a
 * spot only needs a rough y.
 */
final class CountryPlaces {
    private CountryPlaces() {
    }

    /** What someone's doing: people, then animals, then birds. INSIDE and AWAY mean not out at all. */
    enum Act {
        INSIDE, STAND, STOOP, SWEEP, MEND, SIT, PRAY, WALK, WATCH, BOAT,
        LIE, ROAM,
        PERCH, FEED, CIRCLE, CAW, FOLLOW, AWAY
    }

    /**
     * How a spot's height is found. GROUND: where you'd stand, near the y given. SEAT: the top of whatever's there
     * (a veranda, a bench, the jetty), to sit on. TOP: the very top of the column (a roof, a post). PADDY: a wet row
     * in the nearest rice field. AIR: exactly where it says.
     */
    enum Fit { GROUND, SEAT, TOP, PADDY, AIR }

    enum Kind { PERSON, CAT, DOG, FOX, CROW, HERON, GULL }

    record Spot(String name, double x, double y, double z, float yaw, Fit fit) {
    }

    /** From one time of day until another (it can run past midnight), doing one thing at one or more spots in turn. */
    record Shift(int from, int to, Act act, List<String> spots, int every) {
        boolean holds(int m) {
            return from <= to ? m >= from && m < to : m >= from || m < to;
        }

        int into(int m) {
            return Math.floorMod(m - from, 24 * 60);
        }

        int left(int m) {
            return Math.floorMod(to - m, 24 * 60);
        }
    }

    static int time(String hhmm) {
        String[] p = hhmm.split(":");
        return Integer.parseInt(p[0]) * 60 + Integer.parseInt(p[1]);
    }

    static final class Resident {
        final String id;
        final Kind kind;
        /** People: what they're called when they speak, their look (Countryside.FIRST_SKIN + look), who's talking (CountryTalk). */
        String name = "";
        int look;
        String talk = "";
        /** People: the spot outside their door and the one inside it. Animals: their kind of cat. Birds: where they fly off to. */
        String home, inside, variant = "", away;
        final List<Shift> day = new ArrayList<>();

        Resident(String id, Kind kind) {
            this.id = id;
            this.kind = kind;
        }

        Resident at(String from, String to, Act act, String... spots) {
            day.add(new Shift(time(from), time(to), act, List.of(spots), 15));
            return this;
        }

        /** How many minutes they stay at each spot of the last shift before moving on to the next. */
        Resident every(int minutes) {
            Shift last = day.remove(day.size() - 1);
            day.add(new Shift(last.from(), last.to(), last.act(), last.spots(), minutes));
            return this;
        }

        Resident away(String spot) {
            away = spot;
            return this;
        }

        Shift now(int minute) {
            for (Shift s : day) if (s.holds(minute)) return s;
            return null;
        }

        boolean person() {
            return kind == Kind.PERSON;
        }

        boolean bird() {
            return kind == Kind.CROW || kind == Kind.HERON || kind == Kind.GULL;
        }
    }

    /** A boat its crew takes out on their BOAT shifts: tied up at its mooring, boarded from the jetty, out along the way given and back. */
    record Boat(String id, String crew, String mooring, String boarding, List<String> out) {
    }

    static final class Place {
        final String name;
        final int x, z;
        final Map<String, Spot> spots = new LinkedHashMap<>();
        final Map<String, Set<String>> links = new HashMap<>();
        final List<Resident> residents = new ArrayList<>();
        final List<Boat> boats = new ArrayList<>();
        /** A bell rung at a time of day, from a spot. */
        String bell;
        int bellAt = -1;

        Place(String name, int x, int z) {
            this.name = name;
            this.x = x;
            this.z = z;
        }

        private Place add(String name, double x, double y, double z, float yaw, Fit fit) {
            spots.put(name, new Spot(name, x, y, z, yaw, fit));
            return this;
        }

        /** Standing on the ground in the middle of this block. */
        Place ground(String name, int x, int y, int z) {
            return add(name, x + 0.5, y, z + 0.5, 0f, Fit.GROUND);
        }

        Place ground(String name, int x, int y, int z, float yaw) {
            return add(name, x + 0.5, y, z + 0.5, yaw, Fit.GROUND);
        }

        Place seat(String name, double x, int y, double z, float yaw) {
            return add(name, x, y, z, yaw, Fit.SEAT);
        }

        Place top(String name, int x, int z) {
            return add(name, x + 0.5, 0, z + 0.5, 0f, Fit.TOP);
        }

        Place top(String name, int x, int z, float yaw) {
            return add(name, x + 0.5, 0, z + 0.5, yaw, Fit.TOP);
        }

        Place paddy(String name, int x, int y, int z) {
            return add(name, x + 0.5, y, z + 0.5, 0f, Fit.PADDY);
        }

        Place air(String name, double x, double y, double z) {
            return add(name, x, y, z, 0f, Fit.AIR);
        }

        Place air(String name, double x, double y, double z, float yaw) {
            return add(name, x, y, z, yaw, Fit.AIR);
        }

        /** A way you can walk, spot to spot, in either direction. */
        Place way(String... chain) {
            for (int i = 1; i < chain.length; i++) {
                if (!spots.containsKey(chain[i - 1]) || !spots.containsKey(chain[i])) throw new IllegalArgumentException(name + ": no spot " + chain[i - 1] + " or " + chain[i]);
                links.computeIfAbsent(chain[i - 1], k -> new LinkedHashSet<>()).add(chain[i]);
                links.computeIfAbsent(chain[i], k -> new LinkedHashSet<>()).add(chain[i - 1]);
            }
            return this;
        }

        Place bell(String spot, String time) {
            bell = spot;
            bellAt = time(time);
            return this;
        }

        Resident person(String id, String name, int look, String talk, String home, String inside) {
            Resident r = new Resident(id, Kind.PERSON);
            r.name = name;
            r.look = look;
            r.talk = talk;
            r.home = home;
            r.inside = inside;
            residents.add(r);
            return r;
        }

        Resident animal(String id, Kind kind, String variant) {
            Resident r = new Resident(id, kind);
            r.variant = variant;
            residents.add(r);
            return r;
        }

        Place boat(String id, String crew, String mooring, String boarding, String... out) {
            boats.add(new Boat(id, crew, mooring, boarding, Arrays.asList(out)));
            return this;
        }

        /** Every spot named anywhere has to exist, or the place is wrong: checked once, at start up. */
        Place check() {
            for (Resident r : residents) {
                List<String> named = new ArrayList<>();
                for (Shift s : r.day) if (s.act() != Act.BOAT && s.act() != Act.FOLLOW) named.addAll(s.spots());
                if (r.home != null) named.add(r.home);
                if (r.inside != null) named.add(r.inside);
                if (r.away != null) named.add(r.away);
                for (String n : named) if (!spots.containsKey(n)) throw new IllegalArgumentException(name + ": " + r.id + " goes to " + n + ", which isn't a spot");
            }
            for (Boat b : boats) {
                for (String n : b.out()) if (!spots.containsKey(n)) throw new IllegalArgumentException(name + ": boat " + b.id() + " has no spot " + n);
                if (!spots.containsKey(b.mooring()) || !spots.containsKey(b.boarding())) throw new IllegalArgumentException(name + ": boat " + b.id() + " has nowhere to tie up");
            }
            return this;
        }
    }

    static List<Place> all() {
        return List.of(tanohara(), yamamiya(), hamaura(), kounji(), yunotani(), tsubakizaki(), inari(), yamane());
    }

    // ================================================================== Tanohara

    /**
     * The farming hamlet: two farmhouses up on their yards, a tiled house and a bungalow along the lane, the paddies
     * spread out to the south. The farmer and his wife in the fields from first light; his mother on her veranda; the
     * old man across the lane, who sits at the bus stop in the afternoons, and stands at the end of the lane at night.
     */
    private static Place tanohara() {
        Place t = new Place("Tanohara", -951, 4);
        // The lane, the turn off it down to the fields, and the track between the drying racks.
        t.ground("lane-w", -981, 22, 0).ground("lane-a", -971, 22, 0).ground("lane-c", -965, 22, 0).ground("lane-m", -958, 22, 0)
                .ground("lane-f", -950, 22, 1).ground("lane-b", -942, 22, 0).ground("lane-d", -934, 22, 0).ground("lane-b2", -926, 22, 0)
                .ground("lane-e", -921, 22, 0)
                .ground("track", -950, 22, 10).ground("track-17", -950, 22, 17).ground("track-s", -950, 22, 21)
                .ground("haza-w", -944, 22, 17, 0).ground("haza-e", -933, 22, 17, 0);
        t.way("lane-w", "lane-a", "lane-c", "lane-m", "lane-f", "lane-b", "lane-d", "lane-b2", "lane-e")
                .way("lane-f", "track", "track-17", "track-s").way("track-17", "haza-w", "haza-e");
        // Up the steps to the old farmhouse, with its veranda and its garden; and to the red-tin one and its shed.
        t.ground("a-top", -971, 28, -7).ground("a-door", -972, 28, -7).ground("a-in", -972, 29, -11)
                .seat("a-engawa", -968.5, 29, -7.3, 0f).seat("cat-engawa", -975.5, 29, -7.5, 30f)
                .ground("garden-1", -964, 28, -6, 180f).ground("garden-2", -958, 28, -6, 180f);
        t.way("lane-a", "a-top", "a-door", "a-in").way("a-top", "garden-1", "garden-2");
        t.ground("b-top", -942, 28, -7).ground("b-door", -941, 28, -7).ground("b-in", -941, 29, -11)
                .seat("b-engawa", -944.5, 29, -7.3, 0f).ground("b-shed", -931, 28, -7, 180f).ground("b-top2", -926, 28, -7)
                .ground("dog", -929, 28, -6).ground("dog-night", -939, 28, -6, 0f);
        t.way("lane-b", "b-top", "b-door", "b-in").way("b-top", "b-shed", "b-top2", "lane-b2");
        // Across the lane: the tiled house, its veranda facing the lane, and the bungalow with its plot and washing.
        t.ground("c-door", -965, 22, 3).ground("c-in", -965, 23, 7).seat("c-engawa", -961.5, 23, 4.3, 180f);
        t.way("lane-c", "c-door", "c-in");
        t.ground("d-door", -934, 22, 3).ground("d-in", -934, 23, 7).ground("laundry", -935, 22, 12, 0f)
                .ground("crops-1", -943, 22, 6, 90f).ground("crops-2", -943, 22, 9, 90f).ground("crops-3", -945, 22, 11, -90f);
        t.way("lane-d", "d-door", "d-in").way("d-door", "laundry").way("lane-b", "crops-1", "crops-2", "crops-3");
        // The bus stop's bench, the Jizo where the path comes in, and the end of the lane by the last lamp.
        t.seat("bench", -924.5, 23, 4.5, 180f).ground("bus", -924, 22, 2).ground("jizo", -920, 22, 0, -90f).ground("watch", -982, 22, 2, 20f);
        t.way("lane-b2", "bus", "bench").way("lane-e", "jizo").way("lane-w", "watch");
        // Out in the paddies.
        t.paddy("p1", -962, 21, 32).paddy("p2", -955, 21, 36).paddy("p3", -941, 21, 31).paddy("p4", -932, 21, 37).paddy("p5", -968, 21, 40)
                .paddy("h1", -960, 21, 38).paddy("h2", -928, 21, 33).paddy("h3", -946, 21, 43);
        // Up high: the roofs, posts and racks the birds sit on, the wall tops and the well for the cats.
        t.top("ridge-a", -972, -12).top("kura", -961, -14).top("lamp", -952, 2).top("haza-rail", -938, 16).top("bus-roof", -925, 3)
                .top("bus-roof2", -923, 3).top("well", -924, -15).top("vending", -921, 3, 180f).top("hokora", -982, 18, -90f)
                .air("roost", -1006, 88, -78).air("heron-away", -900, 60, 90);

        t.person("farmer", "Farmer", 0, "farmer", "b-door", "b-in")
                .at("05:30", "11:30", Act.STOOP, "p1", "p2", "p3").every(25)
                .at("11:30", "12:30", Act.SIT, "b-engawa")
                .at("12:30", "16:30", Act.STOOP, "p3", "p4", "p1").every(25)
                .at("16:30", "17:20", Act.WALK, "haza-w", "haza-e", "track-s", "lane-f")
                .at("17:20", "18:15", Act.STAND, "b-shed");
        t.person("wife", "Farmer's wife", 1, "wife", "d-door", "d-in")
                .at("06:00", "09:00", Act.STOOP, "crops-1", "crops-2", "crops-3").every(20)
                .at("09:00", "11:30", Act.STOOP, "p2", "p5").every(30)
                .at("13:00", "14:30", Act.STOOP, "crops-2", "crops-3").every(20)
                .at("14:30", "15:00", Act.STAND, "laundry")
                .at("15:00", "17:30", Act.STOOP, "p5", "p2").every(30);
        t.person("granny", "Old woman", 2, "granny", "a-door", "a-in")
                .at("07:00", "10:30", Act.SIT, "a-engawa")
                .at("10:30", "11:30", Act.STOOP, "garden-1", "garden-2").every(20)
                .at("13:30", "17:45", Act.SIT, "a-engawa");
        t.person("watcher", "Old man", 9, "watcher", "c-door", "c-in")
                .at("08:00", "08:20", Act.PRAY, "jizo")
                .at("08:20", "10:00", Act.WALK, "lane-e", "lane-w")
                .at("10:00", "12:00", Act.SIT, "c-engawa")
                .at("14:00", "16:00", Act.SIT, "bench")
                .at("16:00", "17:30", Act.SIT, "c-engawa")
                // The one who stays out: at the end of the lane under the last lamp, looking out over the dark fields.
                .at("21:00", "02:00", Act.WATCH, "watch");

        t.animal("dog", Kind.DOG, "").at("06:00", "20:00", Act.ROAM, "dog").at("20:00", "06:00", Act.SIT, "dog-night");
        t.animal("calico", Kind.CAT, "calico").at("07:00", "12:00", Act.SIT, "well").at("12:00", "17:00", Act.LIE, "cat-engawa")
                .at("17:00", "21:00", Act.SIT, "vending");
        t.animal("black-cat", Kind.CAT, "all_black").at("08:00", "17:00", Act.LIE, "bus-roof").at("20:30", "04:30", Act.SIT, "hokora");
        t.animal("crow-1", Kind.CROW, "").at("05:00", "17:30", Act.PERCH, "ridge-a", "lamp").every(40).at("17:30", "18:30", Act.CAW, "ridge-a").away("roost");
        t.animal("crow-2", Kind.CROW, "").at("05:10", "17:30", Act.PERCH, "kura", "haza-rail").every(35).at("17:30", "18:35", Act.CAW, "kura").away("roost");
        t.animal("crow-3", Kind.CROW, "").at("05:20", "17:30", Act.PERCH, "bus-roof2", "lamp").every(50).at("17:30", "18:40", Act.CAW, "bus-roof2").away("roost");
        t.animal("heron-1", Kind.HERON, "").at("06:00", "18:00", Act.FEED, "h1", "h3").every(30).away("heron-away");
        t.animal("heron-2", Kind.HERON, "").at("06:30", "17:40", Act.FEED, "h2", "p4").every(40).away("heron-away");
        return t.check();
    }

    // ================================================================== Yamamiya

    /** The hill shrine above Tanohara: the keeper sweeps the gravel morning and afternoon, and a crow keeps the torii day and night. */
    private static Place yamamiya() {
        Place y = new Place("Yamamiya", -1004, -45);
        y.ground("torii", -1004, 63, -39).ground("walk", -1004, 63, -44).ground("hall", -1004, 63, -45, 180f).ground("hall-in", -1004, 64, -49)
                .ground("g1", -1007, 63, -45, 90f).ground("g2", -1001, 63, -44, -90f).ground("g3", -1007, 63, -41, 0f)
                .ground("g4", -1000, 63, -41, 0f).ground("g5", -1008, 63, -49, 180f).ground("g6", -1000, 63, -49, 180f);
        y.way("torii", "walk", "hall", "hall-in").way("walk", "g1", "g5").way("walk", "g2", "g6").way("walk", "g3").way("walk", "g4");
        y.top("torii-top", -1004, -40).top("cedar", -998, -41).air("woods", -1030, 92, -80);

        y.person("keeper", "Shrine keeper", 7, "keeper", "hall", "hall-in")
                .at("06:30", "10:30", Act.SWEEP, "g1", "g3", "g4", "g2", "g6", "g5").every(5)
                .at("10:30", "11:00", Act.PRAY, "hall")
                .at("13:00", "16:30", Act.SWEEP, "g5", "g1", "g3", "g4", "g2", "g6").every(5)
                .at("16:30", "17:00", Act.PRAY, "hall");
        y.animal("crow-torii", Kind.CROW, "").at("05:00", "17:30", Act.PERCH, "torii-top").at("17:30", "18:30", Act.CAW, "torii-top")
                .at("18:30", "05:00", Act.PERCH, "torii-top").away("woods");
        y.animal("crow-cedar", Kind.CROW, "").at("05:30", "18:00", Act.PERCH, "cedar").away("woods");
        return y.check();
    }

    // ================================================================== Hamaura

    /**
     * The fishing cove: one boat goes out before light and again in the afternoon, the men mend nets on the jetty
     * between times, the gulls hang over all of it, and the cats wait for whatever's thrown back.
     */
    private static Place hamaura() {
        Place h = new Place("Hamaura", -385, 165);
        // The lane down through the hamlet, the cross lane, the shore lane, the quay and the jetty.
        h.ground("n", -397, 22, 128).ground("x", -397, 22, 150).ground("xw", -409, 22, 150).ground("x-a", -391, 22, 150)
                .ground("xc", -381, 22, 151).ground("xe", -376, 22, 151)
                .ground("s", -397, 22, 164).ground("sw", -410, 22, 164).ground("se", -376, 22, 164)
                .ground("quay", -370, 22, 172).ground("quay-s", -370, 22, 176).ground("j0", -369, 22, 177).ground("j1", -365, 22, 177).ground("j2", -362, 22, 177)
                .ground("lane-end", -397, 22, 177).ground("beach", -399, 21, 182);
        h.way("n", "x", "s", "lane-end", "beach").way("xw", "x", "x-a", "xc", "xe").way("sw", "s", "se", "quay", "quay-s", "j0", "j1", "j2");
        // Their doors, front and inside.
        h.ground("a-door", -391, 22, 149).ground("a-in", -391, 23, 145).ground("b-door", -409, 22, 152).ground("b-in", -409, 23, 156)
                .ground("c-door", -381, 22, 153).ground("c-in", -381, 23, 157);
        h.way("x-a", "a-door", "a-in").way("xw", "b-door", "b-in").way("xc", "c-door", "c-in");
        // Sat on the edge of the quay, legs over the side; the boats pulled up on the sand; the co-op; the tobacco shop.
        h.seat("mend-1", -365.5, 21, 178.75, 0f).seat("mend-2", -363.5, 21, 178.75, 0f).seat("mend-3", -367.5, 21, 178.75, 0f)
                .seat("cat-jetty", -369.5, 21, 178.6, 10f)
                .ground("hull", -404, 21, 186, -90f).ground("coop", -374, 22, 165, 0f).ground("coop-2", -372, 22, 165, 30f).ground("shop", -401, 22, 152, 0f);
        h.way("j1", "mend-1").way("j1", "mend-2").way("j0", "mend-3").way("beach", "hull").way("se", "coop", "coop-2").way("x", "shop");
        // The boat: tied up off the corner of the quay, out past the rock with the torii, to the fishing ground.
        h.ground("board", -362, 22, 178).air("moor", -357.5, 19.4, 180.5, 180f)
                .air("o0", -356.5, 19.4, 184.5).air("o1", -357, 19.4, 193).air("o2", -366, 19.4, 210).air("o3", -380, 19.4, 232);
        h.way("j2", "board");
        h.boat("boat", "boatman", "moor", "board", "o0", "o1", "o2", "o3");
        // Where the birds go.
        h.top("bollard-1", -362, 178).top("bollard-2", -348, 187).top("light", -352, 180).top("roof-net", -410, 170)
                .top("coop-roof", -374, 170).top("lamp-x", -372, 152).top("lamp-n", -396, 126)
                .air("cove", -366, 31, 202).air("cove-2", -386, 29, 196).air("sea", -330, 52, 270).air("hills", -425, 72, 100);

        h.person("boatman", "Fisherman", 3, "boatman", "a-door", "a-in")
                .at("04:30", "08:30", Act.BOAT, "boat")
                .at("08:30", "12:00", Act.MEND, "mend-2")
                .at("13:00", "15:00", Act.MEND, "mend-2")
                .at("15:00", "17:30", Act.BOAT, "boat")
                .at("17:30", "18:30", Act.STAND, "coop");
        h.person("netman", "Fisherman", 4, "netman", "b-door", "b-in")
                .at("05:00", "12:00", Act.MEND, "mend-1")
                .at("13:00", "16:00", Act.STOOP, "hull")
                .at("16:00", "18:30", Act.STAND, "coop-2");
        h.person("walker", "Old fisherman", 5, "walker", "c-door", "c-in")
                .at("06:00", "11:00", Act.WALK, "n", "x", "xw", "sw", "s", "se", "quay", "se", "s", "x")
                .at("11:00", "14:00", Act.STAND, "shop")
                .at("14:00", "17:30", Act.MEND, "mend-3");

        h.animal("co-op-cat", Kind.CAT, "red").at("07:00", "18:00", Act.LIE, "coop-roof");
        h.animal("jetty-cat", Kind.CAT, "white").at("08:30", "12:00", Act.SIT, "cat-jetty").at("13:00", "15:00", Act.SIT, "cat-jetty");
        h.animal("gull-1", Kind.GULL, "").at("05:30", "19:00", Act.PERCH, "bollard-1", "light").every(20).away("sea");
        h.animal("gull-2", Kind.GULL, "").at("05:40", "18:50", Act.PERCH, "bollard-2", "roof-net").every(25).away("sea");
        h.animal("gull-3", Kind.GULL, "").at("04:40", "19:00", Act.FOLLOW, "boat", "cove").away("sea");
        h.animal("gull-4", Kind.GULL, "").at("06:00", "18:30", Act.CIRCLE, "cove-2").away("sea");
        h.animal("gull-5", Kind.GULL, "").at("04:40", "19:00", Act.FOLLOW, "boat", "cove-2").away("sea");
        h.animal("crow-h", Kind.CROW, "").at("05:00", "17:30", Act.PERCH, "lamp-x", "lamp-n").every(45).at("17:30", "18:30", Act.CAW, "lamp-x").away("hills");
        return h.check();
    }

    // ================================================================== Koun-ji

    /** The same as Hamlets.mix: which rows of the cemetery have a grave in them. */
    private static int mix(int x, int z, int salt) {
        int h = x * 0x27d4eb2d ^ z * 0x165667b1 ^ salt * 0x5bd1e995;
        h ^= h >>> 15;
        h *= 0x85ebca6b;
        h ^= h >>> 13;
        return h & 0x7fffffff;
    }

    /** The row nearest z in the cemetery's first aisle with a grave in it (Hamlets.Kounji.cemetery). */
    private static int graveRow(int near) {
        int best = near, gap = Integer.MAX_VALUE;
        for (int z = -143; z <= -121; z += 2) {
            if (mix(-263, z, 7) % 9 == 0) continue;
            if (Math.abs(z - near) < gap) {
                gap = Math.abs(z - near);
                best = z;
            }
        }
        return best;
    }

    /**
     * The temple on the hill: the priest rakes and sweeps the gravel, walks the graves before evening and rings the
     * bell at six. An old woman in black comes up the back way to her husband's grave in the morning and again in the
     * afternoon. The crows like the wall, the graves, and the bell tower's roof, where one of them stays the night.
     */
    private static Place kounji() {
        Place k = new Place("Koun-ji", -276, -132);
        int g1 = graveRow(-131), g2 = graveRow(-125);
        k.ground("gate", -281, 41, -143).ground("mid", -281, 41, -138).ground("hall-step", -281, 41, -137, 180f).ground("hall-in", -281, 43, -130)
                .ground("west", -293, 41, -137).ground("east", -269, 41, -137)
                .ground("s1", -288, 41, -142, 90f).ground("s2", -276, 41, -143, -90f).ground("s3", -286, 41, -138, 90f)
                .ground("s4", -293, 41, -131, 0f).ground("s5", -269, 41, -131, 0f).ground("s6", -293, 41, -124, 180f).ground("s7", -269, 41, -124, 180f)
                .ground("ne", -270, 41, -118).ground("back", -283, 41, -117).ground("back-out", -283, 41, -113)
                .ground("bell", -273, 42, -137, 180f);
        k.way("gate", "mid", "hall-step", "hall-in").way("mid", "s1").way("mid", "s2").way("mid", "s3")
                .way("mid", "west", "s4", "s6").way("mid", "east", "s5", "s7", "ne", "back", "back-out").way("east", "bell");
        // Through the gap in the east wall, up onto the cemetery's terrace, along the first aisle.
        k.ground("cem-in", -267, 41, -138).ground("cem-top", -260, 47, -138)
                .ground("grave-1", -263, 46, g1, -90f).ground("grave-2", -263, 46, g2, -90f).ground("cem-s", -263, 46, -122);
        k.way("east", "cem-in", "cem-top", "grave-1", "grave-2", "cem-s");
        k.seat("veranda", -277.5, 43, -133.5, 180f);
        k.top("wall-w", -296, -130).top("wall-n", -290, -145).top("tower", -273, -139).top("stone-1", -262, g1).top("stone-2", -258, -137)
                .air("roost", -250, 76, -178);
        k.bell("bell", "18:00");

        k.person("priest", "Priest", 6, "priest", "hall-step", "hall-in")
                .at("05:30", "09:30", Act.SWEEP, "s1", "s3", "s4", "s6", "s7", "s5", "s2").every(6)
                .at("11:30", "12:00", Act.PRAY, "hall-step")
                .at("14:00", "16:00", Act.SWEEP, "s2", "s5", "s7", "s6", "s4", "s3", "s1").every(6)
                .at("16:00", "17:45", Act.WALK, "east", "cem-top", "cem-s", "cem-top", "east", "s7", "s6", "west", "mid")
                .at("17:45", "18:10", Act.STAND, "bell");
        k.person("mourner", "Woman at the graves", 8, "mourner", "back-out", null)
                .at("09:00", "10:40", Act.PRAY, "grave-1")
                .at("10:40", "11:20", Act.STOOP, "grave-1")
                .at("14:30", "16:00", Act.PRAY, "grave-2");

        k.animal("temple-cat", Kind.CAT, "british_shorthair").at("08:00", "16:00", Act.LIE, "veranda");
        k.animal("crow-wall", Kind.CROW, "").at("05:00", "17:30", Act.PERCH, "wall-w", "wall-n").every(50).at("17:30", "18:30", Act.CAW, "wall-w").away("roost");
        k.animal("crow-graves", Kind.CROW, "").at("05:15", "17:30", Act.PERCH, "stone-1", "stone-2").every(30).at("17:30", "18:35", Act.CAW, "stone-2").away("roost");
        k.animal("crow-tower", Kind.CROW, "").at("05:00", "17:30", Act.PERCH, "tower").at("17:30", "18:30", Act.CAW, "tower")
                .at("18:30", "05:00", Act.PERCH, "tower").away("roost");
        return k.check();
    }

    /**
     * The onsen town up the valley: the innkeeper sweeps his doorway morning and evening and stands in it to see the
     * guests out; the woman at the souvenir shop keeps her counter; guests in yukata soak their feet in the afternoon
     * and walk the river street after dinner, over the red bridge and back. A cat has the bridge rail; crows the roofs.
     * Terraces stand at about y 30, 27 and 24, top to bottom.
     */
    private static Place yunotani() {
        Place o = new Place("Yunotani", -980, -230);
        // The streets either side of the river, top to bottom, and the bridges across.
        o.ground("w-top", -984, 31, -256).ground("w-up", -984, 31, -245).ground("w-mid", -984, 28, -233).ground("w-br", -984, 28, -229)
                .ground("w-fb", -986, 28, -223).ground("w-low", -984, 25, -214).ground("w-end", -984, 25, -203)
                .ground("e-top", -976, 31, -256).ground("e-up", -976, 31, -245).ground("e-mid", -976, 28, -233).ground("e-br", -976, 28, -229)
                .ground("e-low", -976, 25, -214).ground("e-end", -976, 25, -203)
                .ground("bridge", -980, 29, -229).ground("low-br", -980, 25, -213).ground("up-br", -980, 31, -251);
        o.way("w-top", "w-up", "w-mid", "w-br", "w-fb", "w-low", "w-end").way("e-top", "e-up", "e-mid", "e-br", "e-low", "e-end")
                .way("w-br", "bridge", "e-br").way("w-low", "low-br", "e-low").way("w-up", "up-br", "e-up");
        // The inns' doors.
        o.ground("tsuki-door", -986, 31, -253).ground("tsuki-in", -990, 31, -253).ground("matsu-door", -975, 31, -254).ground("matsu-in", -971, 31, -254)
                .ground("kawa-door", -986, 28, -233).ground("kawa-in", -990, 28, -233).ground("kikyo-door", -975, 28, -233).ground("kikyo-in", -971, 28, -233)
                .ground("yukimi-door", -986, 25, -214).ground("yukimi-in", -990, 25, -214);
        o.way("w-top", "tsuki-door", "tsuki-in").way("e-top", "matsu-door", "matsu-in").way("w-mid", "kawa-door", "kawa-in")
                .way("e-mid", "kikyo-door", "kikyo-in").way("w-low", "yukimi-door", "yukimi-in");
        // In front of the Kikyoya; the foot bath's rim; the shop's counter.
        o.ground("kikyo-1", -976, 28, -235, -90f).ground("kikyo-2", -976, 28, -230, -90f).ground("kikyo-stand", -976, 28, -232, 90f);
        o.ground("fb-in", -989, 28, -223).seat("fb-1", -991.5, 28, -224.7, 0f).seat("fb-3", -990.5, 28, -220.3, 180f);
        o.way("w-fb", "fb-in", "fb-1").way("fb-in", "fb-3").way("e-mid", "kikyo-1").way("e-br", "kikyo-2").way("e-mid", "kikyo-stand");
        o.ground("shop-front", -986, 25, -204).ground("counter", -989, 26, -204, -90f).ground("shop-back", -991, 26, -205);
        o.way("w-end", "shop-front", "counter", "shop-back");
        o.top("bridge-rail", -979, -228, 180f).top("roof-tsuki", -991, -252).top("roof-kikyo", -969, -233).air("hills", -1010, 80, -285);

        o.person("innkeeper", "Innkeeper", 13, "innkeeper", "kikyo-door", "kikyo-in")
                .at("06:30", "08:30", Act.SWEEP, "kikyo-1", "kikyo-2").every(10)
                .at("16:30", "19:30", Act.STAND, "kikyo-stand")
                .at("19:30", "20:00", Act.SWEEP, "kikyo-2", "kikyo-1").every(15)
                .at("20:00", "22:00", Act.STAND, "kikyo-stand");
        o.person("shopwoman", "Shop woman", 14, "shopwoman", "shop-back", null)
                .at("09:00", "12:30", Act.STAND, "counter")
                .at("13:30", "20:00", Act.STAND, "counter");
        o.person("bather", "Guest", 11, "guest", "kawa-door", "kawa-in")
                .at("14:30", "17:00", Act.SIT, "fb-1")
                .at("17:30", "20:30", Act.WALK, "w-mid", "w-br", "bridge", "e-br", "e-mid", "e-up", "up-br", "w-up");
        o.person("guest", "Guest", 10, "guest", "tsuki-door", "tsuki-in")
                .at("15:30", "16:30", Act.SIT, "fb-3")
                .at("17:00", "21:00", Act.WALK, "w-top", "w-up", "w-mid", "w-br", "bridge", "e-br", "e-low", "low-br", "w-low", "w-fb", "w-mid", "w-up");
        o.person("late-guest", "Guest", 12, "guest", "yukimi-door", "yukimi-in")
                .at("18:00", "21:30", Act.WALK, "w-low", "low-br", "e-low", "e-br", "bridge", "w-br", "w-fb")
                .at("21:30", "22:30", Act.SIT, "fb-1");
        o.animal("bridge-cat", Kind.CAT, "jellie").at("07:00", "20:00", Act.SIT, "bridge-rail");
        o.animal("crow-tsuki", Kind.CROW, "").at("05:00", "17:30", Act.PERCH, "roof-tsuki").at("17:30", "18:30", Act.CAW, "roof-tsuki").away("hills");
        o.animal("crow-kikyo", Kind.CROW, "").at("05:20", "17:30", Act.PERCH, "roof-kikyo").at("17:30", "18:35", Act.CAW, "roof-kikyo").away("hills");
        return o.check();
    }

    /**
     * The lighthouse on the point: the light's been automatic for years, but the old keeper still lives in the cottage,
     * works his garden by day and goes up to walk the gallery at dusk. Gulls on the rail.
     */
    private static Place tsubakizaki() {
        Place l = new Place("Tsubakizaki", 16, 190);
        l.ground("path-end", 6, 69, 188).ground("yard", 16, 69, 189).ground("c-door", 7, 69, 182).ground("c-in", 10, 69, 182)
                .ground("garden-1", 11, 69, 187, 180f).ground("garden-2", 14, 69, 187, 180f).seat("bench", 11.5, 69, 192.6, 0f)
                .ground("tower-door", 24, 69, 191, 180f);
        l.way("c-door", "path-end", "yard", "tower-door").way("path-end", "garden-1", "garden-2").way("yard", "bench").way("c-door", "c-in");
        // The gallery, round the lamp room: up the ladder and through the hatch on the seaward side.
        l.ground("g-s", 24, 88, 198, 0f).ground("g-sw", 22, 88, 197).ground("g-w", 21, 88, 195).ground("g-nw", 22, 88, 193)
                .ground("g-n", 24, 88, 192).ground("g-ne", 26, 88, 193).ground("g-e", 27, 88, 195).ground("g-se", 26, 88, 197);
        l.way("g-s", "g-sw", "g-w", "g-nw", "g-n", "g-ne", "g-e", "g-se", "g-s");
        l.top("rail-s", 24, 199).top("rail-e", 28, 195).top("cottage-roof", 11, 182).air("point", 20, 78, 212).air("far", 40, 95, 260);

        l.person("lkeeper", "Lighthouse keeper", 15, "lkeeper", "c-door", "c-in")
                .at("08:00", "11:30", Act.STOOP, "garden-1", "garden-2").every(25)
                .at("11:30", "12:30", Act.SIT, "bench")
                .at("13:30", "16:00", Act.STOOP, "garden-2", "garden-1").every(25)
                .at("16:00", "17:00", Act.SIT, "bench")
                .at("17:00", "17:20", Act.STAND, "tower-door");
        // The same man, up top: he went in at the tower's door, and he comes out through the hatch.
        l.person("lkeeper-up", "Lighthouse keeper", 15, "lkeeper", "g-s", null)
                .at("17:30", "18:30", Act.WALK, "g-s", "g-sw", "g-w", "g-nw", "g-n", "g-ne", "g-e", "g-se")
                .at("18:30", "19:30", Act.STAND, "g-s");
        l.animal("gull-rail", Kind.GULL, "").at("06:00", "19:00", Act.PERCH, "rail-s", "rail-e", "cottage-roof").every(30).away("far");
        l.animal("gull-point", Kind.GULL, "").at("05:30", "19:00", Act.CIRCLE, "point").away("far");
        l.animal("gull-point-2", Kind.GULL, "").at("07:00", "18:30", Act.CIRCLE, "point").away("far");
        return l.check();
    }

    /**
     * The Inari shrine up through the gates: an attendant keeps the inner shrine by day, sweeping, and goes down the
     * gates before evening. At dusk a fox sits on the steps now and then, and isn't there when you look again. Crows.
     */
    private static Place inari() {
        Place n = new Place("Inari", -262, 80);
        // The way up through the gates, shore to the inner shrine's last torii.
        n.ground("shore", -262, 23, 133).ground("gate", -260, 25, 122).ground("p9", -256, 28, 110).ground("p8", -249, 25, 99)
                .ground("p7", -240, 28, 89).ground("p6", -235, 36, 79).ground("p5", -239, 40, 68).ground("p4", -250, 37, 59)
                .ground("p3", -263, 45, 51).ground("p2", -272, 52, 45).ground("p1", -276, 66, 40);
        n.way("shore", "gate", "p9", "p8", "p7", "p6", "p5", "p4", "p3", "p2", "p1");
        // The inner shrine's yard: the way up to the hall, the foxes, the lanterns.
        n.ground("yard", -276, 68, 36).ground("hall-front", -276, 68, 30, 180f)
                .ground("s1", -279, 68, 35, 90f).ground("s2", -273, 68, 35, -90f).ground("s3", -279, 68, 31, 90f).ground("s4", -273, 68, 31, -90f)
                .ground("s5", -276, 68, 33, 180f);
        n.way("p1", "yard", "s5", "hall-front").way("yard", "s1", "s3").way("yard", "s2", "s4");
        // Where the fox sits, now and then: a step, looking down the gates at you.
        n.ground("fox-1", -263, 45, 51, 30f).ground("fox-2", -250, 37, 59, 60f).ground("fox-3", -239, 40, 68, 0f);
        n.top("hall-roof", -276, 25).top("torii-top", -276, 37).top("gate-top", -260, 122).air("woods", -300, 92, 10);

        n.person("miko", "Shrine attendant", 16, "miko", "p2", null)
                .at("07:00", "10:30", Act.SWEEP, "s1", "s3", "s5", "s4", "s2").every(6)
                .at("10:30", "11:00", Act.STAND, "hall-front")
                .at("13:00", "15:30", Act.SWEEP, "s2", "s4", "s5", "s3", "s1").every(6)
                .at("15:30", "16:00", Act.PRAY, "hall-front");
        n.animal("fox", Kind.FOX, "").at("17:00", "19:30", Act.SIT, "fox-1", "fox-2", "fox-3").every(25);
        n.animal("crow-hall", Kind.CROW, "").at("05:00", "17:30", Act.PERCH, "hall-roof", "torii-top").every(40).at("17:30", "18:30", Act.CAW, "hall-roof").away("woods");
        n.animal("crow-gate", Kind.CROW, "").at("05:30", "17:30", Act.PERCH, "gate-top").at("17:30", "18:30", Act.CAW, "gate-top").away("woods");
        return n.check();
    }

    /** The old hospital: nobody. A stray cat in the car park by day, and crows on the roof, one of which stays the night. */
    private static Place yamane() {
        Place y = new Place("Yamane", -1060, 105);
        y.ground("car-1", -1055, 23, 115, 160f).ground("car-2", -1066, 23, 104, 200f);
        y.top("roof-1", -1070, 85).top("roof-2", -1052, 82).top("roof-3", -1062, 90).air("hills", -1100, 70, 140);
        y.animal("stray", Kind.CAT, "tabby").at("08:00", "12:00", Act.SIT, "car-1").at("12:00", "17:00", Act.LIE, "car-2");
        y.animal("crow-1", Kind.CROW, "").at("05:00", "17:30", Act.PERCH, "roof-1", "roof-3").every(45).at("17:30", "18:30", Act.CAW, "roof-1").away("hills");
        y.animal("crow-2", Kind.CROW, "").at("05:00", "17:30", Act.PERCH, "roof-2").at("17:30", "18:30", Act.CAW, "roof-2")
                .at("18:30", "05:00", Act.PERCH, "roof-2").away("hills");
        return y.check();
    }
}
