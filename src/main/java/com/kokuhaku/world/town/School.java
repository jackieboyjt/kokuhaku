package com.kokuhaku.world.town;

import com.kokuhaku.game.Schedule;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.List;

/**
 * Chinetsu High (地熱高等学校), as a plan: where its two blocks stand, where every room, stair, corridor and door is,
 * and the waypoints through all of it. {@link SchoolBuilder} puts up the building from the same numbers, so whoever
 * walks the graph walks the building.
 *
 * Two four-storey blocks run north to south, joined at both ends by enclosed bridges round a long courtyard: the
 * classroom block on the east (classrooms on the courtyard side, the corridor along the sports-ground side), and the
 * front block on the west, facing the street, with the entrance hall, the staff room and the offices on the ground floor
 * and the special rooms above. Every block has a stair at each end of its corridor. A covered way crosses the courtyard
 * on the ground floor from the entrance hall to the classroom block's middle hall.
 *
 * Every classroom is the same: 13 wide and 18 deep, the board on the north wall, windows down the west side, two doors
 * on the corridor side, and six columns of desks in five rows.
 */
public final class School {
    /** The first floor's standing level, and the rise from floor to floor. The ground outside is a block below 22. */
    public static final int F1 = 25, STOREY = 6, STOREYS = 4, GROUND = 22;
    /** Where people stand on the roof. */
    public static final int ROOF = F1 + STOREY * STOREYS;
    /** The two blocks' outside walls: west block, east block, and their north and south ends. */
    public static final int WEST_X1 = -618, WEST_X2 = -599, EAST_X1 = -585, EAST_X2 = -566, NORTH = -128, SOUTH = -12;
    /** Rooms take the first 13 columns inside a block's west wall; then the corridor wall, the corridor, the outside wall. */
    public static final int ROOM_W = 13, CORRIDOR_W = 4;
    /** The north ends of the four room slots, the same in both blocks, and how deep a room is. */
    public static final int[] SLOT_Z = {-113, -94, -64, -45};
    public static final int ROOM_D = 18;
    /** The middle hall between the second and third slots, and each end's zone. */
    public static final int HALL_Z1 = -75, HALL_Z2 = -66;
    /** North end: toilets, then a lobby the bridge comes into. South end: a lobby, then toilets. */
    public static final int N_TOILET_Z1 = -127, N_TOILET_Z2 = -122, N_LOBBY_Z1 = -120, N_LOBBY_Z2 = -115;
    public static final int S_LOBBY_Z1 = -26, S_LOBBY_Z2 = -21, S_TOILET_Z1 = -19, S_TOILET_Z2 = -13;
    /** The corridor's ends: the stairs go on beyond these, north and south. */
    public static final int STAIR_N = -122, STAIR_S = -18;
    /** The bridges across the courtyard, between their walls; the covered way on the ground floor. */
    public static final int BRIDGE_N1 = -120, BRIDGE_N2 = -117, BRIDGE_S1 = -25, BRIDGE_S2 = -22, WAY_Z1 = -73, WAY_Z2 = -68;
    /** The line people walk along each bridge. */
    public static final int BRIDGE_N = BRIDGE_N1 + 2, BRIDGE_S = BRIDGE_S1 + 2;
    /** The courtyard, between the blocks and the bridges, at first-floor level. */
    public static final int COURT_X1 = WEST_X2 + 1, COURT_X2 = EAST_X1 - 1;
    /** The entrance: doors in the west block's front wall, the canopy over them and the steps down to the forecourt. */
    public static final int DOOR_Z1 = -85, DOOR_Z2 = -81, CANOPY_Z1 = -89, CANOPY_Z2 = -77, CANOPY_X = WEST_X1 - 5;
    /** The gate in the front fence, from the street. */
    public static final int GATE_X = -637, GATE_NORTH = -88, GATE_SOUTH = -78;
    /** The whole lot: everything in here is the school's, and is cleared and built again every run. */
    public static final int LOT_X1 = -636, LOT_X2 = -561, LOT_Z1 = -131, LOT_Z2 = -9;
    /** The path round the buildings, and the one along the east side. */
    public static final int RING_W = WEST_X1 - 10, RING_E = EAST_X2 + 3, RING_N = NORTH - 2, RING_S = SOUTH + 2;

    /** Shoe lockers: the two numbered banks, back to back, along x from LOCKER_X1, three high. */
    public static final int LOCKER_X1 = -616, LOCKER_X2 = -610, LOCKER_ZS = -91, LOCKER_ZN = -90;
    /** The cafeteria tables: the chairs' x range, and the z of the chairs along each long side. */
    public static final int[][] LUNCH_TABLES = {{-616, -613, -110, -107}, {-610, -607, -110, -107}, {-616, -613, -105, -102}, {-610, -607, -105, -102},
            {-616, -613, -100, -97}, {-610, -607, -100, -97}};
    /** The rows between the cafeteria's tables, where people walk to their chairs. */
    public static final int[] LUNCH_AISLES = {-111, -106, -101, -96};
    /** The cafeteria: inside its walls, at the first floor. The serving hatch is in its north wall, the cook behind it. */
    public static final int CAFE_X1 = WEST_X1 + 1, CAFE_X2 = WEST_X1 + ROOM_W, CAFE_Z1 = SLOT_Z[0], CAFE_Z2 = SLOT_Z[0] + ROOM_D - 1;
    public static final int HATCH_X1 = -615, HATCH_X2 = -607, HATCH_Z = SLOT_Z[0] - 1;
    public static final double COOK_X = -610.5, COOK_Z = HATCH_Z - 0.5, COUNTER_X = -610.5, COUNTER_Z = HATCH_Z + 1.5;
    /** The cook faces the hatch, south; you face it from the queue, north. */
    public static final float COOK_YAW = 0f, TO_THE_COUNTER = 180f;
    /** Your chair at lunch: at the second table, on its south side. */
    public static final int YOUR_LUNCH_X = -609;

    /** A numbered room: which block (0 west, 1 east), which floor (0-3), which slot (0-3). */
    public record Slot(int block, int floor, int slot) {
        public int x1() {
            return (block == 0 ? WEST_X1 : EAST_X1) + 1;
        }

        public int x2() {
            return x1() + ROOM_W - 1;
        }

        public int z1() {
            return SLOT_Z[slot];
        }

        public int z2() {
            return z1() + ROOM_D - 1;
        }

        public int y() {
            return School.floor(floor);
        }
    }

    /**
     * The twelve numbered rooms. 01-04 are the first floor of the classroom block (1-A, 1-B, 3-A, 3-B), 09-12 its
     * second (2-A and 2-B, and two more); 05 is the science lab and 06 the art room, 07 music and 08 home economics,
     * up in the front block.
     */
    public static final Slot[] ROOMS = {
            new Slot(1, 0, 0), new Slot(1, 0, 1), new Slot(1, 0, 2), new Slot(1, 0, 3),
            new Slot(0, 1, 0), new Slot(0, 2, 1), new Slot(0, 3, 0), new Slot(0, 2, 0),
            new Slot(1, 1, 0), new Slot(1, 1, 1), new Slot(1, 1, 2), new Slot(1, 1, 3)};
    /** What the front block's rooms are, floor by floor and slot by slot (the classroom block's are all classrooms). */
    public static final String[][] FRONT_ROOMS = {
            {"cafeteria", "genkan", "staff", "heads"},
            {"lab", "library", "computers", "darkroom"},
            {"homeec", "art", "council", "av"},
            {"music", "band", "spare", "spare"}};
    /** The library spans the second slot and the middle hall upstairs in the front block. */
    public static final int LIBRARY_Z1 = SLOT_Z[1], LIBRARY_Z2 = HALL_Z2;
    /** The darkroom, in the front block's fourth slot on the second floor, and the photography club's room beside it. */
    public static final int DARKROOM_Z1 = SLOT_Z[3], DARKROOM_Z2 = SLOT_Z[3] + 6;
    /** On the first floor of the front block, the fourth slot is the principal's office then the nurse's. */
    public static final int PRINCIPAL_Z2 = SLOT_Z[3] + 7;

    /** Your desk in 2-A: the window side, at the back. */
    public static final Vec3d YOUR_DESK = deskOf(ROOMS[Schedule.HOMEROOM_2A - 1], 0, 4);

    private School() {
    }

    public static int floor(int i) {
        return F1 + STOREY * i;
    }

    /**
     * Where someone keeps to on a flight of stairs, heading north or south: the left-hand side, as everyone does, so
     * the ones coming down pass the ones going up. NaN off the flights.
     */
    public static double stairLane(double x, double z, boolean north) {
        boolean flight = z >= STAIR_N - 3 && z < STAIR_N || z >= STAIR_S + 1 && z < STAIR_S + 4;
        if (!flight) return Double.NaN;
        for (int block = 0; block < 2; block++) {
            int c = corridor(block);
            if (x < c || x >= c + 4) continue;
            int side = x < c + 2 ? c : c + 2;
            return side + (north ? 0.55 : 1.45);
        }
        return Double.NaN;
    }

    /** Which floor a standing height is on, or -1. */
    public static int floorOf(double y) {
        for (int i = 0; i < STOREYS; i++) if (y >= floor(i) - 0.5 && y < floor(i) + STOREY - 0.5) return i;
        return -1;
    }

    /** The first column of a block's corridor. */
    public static int corridor(int block) {
        return (block == 0 ? WEST_X1 : EAST_X1) + ROOM_W + 2;
    }

    /** A desk's chair, by column from the window (0) and row from the front (0). */
    public static Vec3d deskOf(Slot r, int column, int row) {
        return new Vec3d(r.x1() + 1 + 2 * column + 0.5, r.y(), r.z1() + 4 + 3 * row + 0.5);
    }

    /** The two doors of a room on the corridor side: the front one and the back one (their z). */
    public static int[] doors(Slot r) {
        return new int[]{r.z1() + 2, r.z2()};
    }

    /** Whether a point is anywhere on the school's lot. */
    public static boolean onLot(double x, double z) {
        return x >= LOT_X1 && x <= LOT_X2 + 1 && z >= LOT_Z1 && z <= LOT_Z2 + 1;
    }

    // ------------------------------------------------------------------ the waypoints

    /**
     * Lays the school's waypoints into the graph and joins them to the town's: the ways round the outside to every
     * path that used to come onto the lot, then everything inside. Fills in the town's rooms, seats and named places.
     */
    static void layout(Town town) {
        new Plan(town).lay();
    }

    private static final class Plan {
        final Town town;
        final Graph g;
        /** The corridor nodes of each block and floor, by z, two lines. */
        final int[][][][] corridor = new int[2][STOREYS][][];
        final List<Integer> ring = new ArrayList<>();

        Plan(Town town) {
            this.town = town;
            this.g = town.graph;
        }

        int n(int x, int y, int z) {
            return g.node(x, y, z);
        }

        void link(int a, int b) {
            g.link(a, b);
        }

        /** Nodes at these x along a row, linked in order. */
        int[] row(int y, int z, int... xs) {
            int[] out = new int[xs.length];
            for (int i = 0; i < xs.length; i++) {
                out[i] = n(xs[i], y, z);
                if (i > 0) link(out[i - 1], out[i]);
            }
            return out;
        }

        /** Nodes along a straight line, every step or so, linked in order; returns them. */
        List<Integer> line(int x1, int y, int z1, int x2, int z2, int step) {
            return g.line(x1, y, z1, x2, z2, step);
        }

        void lay() {
            outside();
            for (int b = 0; b < 2; b++) for (int f = 0; f < STOREYS; f++) corridorLine(b, f);
            for (int b = 0; b < 2; b++) {
                for (int f = 0; f < STOREYS - 1; f++) {
                    stair(b, f, STAIR_N, -1);
                    stair(b, f, STAIR_S, 1);
                }
            }
            // Up onto the roof by the classroom block's north stair.
            stair(1, STOREYS - 1, STAIR_N, -1);
            roof();
            for (int f = 0; f < STOREYS; f++) {
                bridge(f, BRIDGE_N);
                bridge(f, BRIDGE_S);
                lobbies(f);
            }
            hall();
            entrance();
            courtyard();
            rooms();
            frontRooms();
        }

        /** The two lines of a corridor, a node every four blocks, joined across. */
        void corridorLine(int b, int f) {
            int c = School.corridor(b), y = floor(f);
            int count = (STAIR_S - STAIR_N) / 4 + 1;
            int[][] at = new int[count][2];
            for (int i = 0; i < count; i++) {
                int z = STAIR_N + 4 * i;
                at[i][0] = n(c + 1, y, z);
                at[i][1] = n(c + 2, y, z);
                link(at[i][0], at[i][1]);
                if (i > 0) {
                    link(at[i - 1][0], at[i][0]);
                    link(at[i - 1][1], at[i][1]);
                }
            }
            corridor[b][f] = at;
        }

        /** The corridor node nearest a z, on the room side (0) or the outside (1). */
        int hallAt(int b, int f, int z, int side) {
            int i = Math.max(0, Math.min(corridor[b][f].length - 1, Math.round((z - STAIR_N) / 4f)));
            return corridor[b][f][i][side];
        }

        /**
         * A dog-leg stair at a corridor's end: the first flight up the room side of the corridor's width to the landing,
         * the second back down the other side to the next floor. {@code dir} is the way the first flight climbs.
         */
        void stair(int b, int f, int e, int dir) {
            int c = School.corridor(b), s = floor(f);
            int foot = n(c + 1, s, e);
            int landA = n(c + 1, s + 3, e + 4 * dir), landB = n(c + 2, s + 3, e + 4 * dir);
            int top = f + 1 < STOREYS ? n(c + 2, s + STOREY, e) : n(c + 2, ROOF, e);
            link(foot, landA);
            link(landA, landB);
            link(landB, top);
        }

        /** The roof: out of the stair tower's door, a walk round inside the fence. */
        void roof() {
            int c = School.corridor(1);
            int out = n(c + 2, ROOF, STAIR_N + 2);
            link(n(c + 2, ROOF, STAIR_N), out);
            List<Integer> walk = line(c + 2, ROOF, STAIR_N + 2, c + 2, STAIR_S - 4, 4);
            List<Integer> back = line(EAST_X1 + 3, ROOF, STAIR_N + 2, EAST_X1 + 3, STAIR_S - 4, 4);
            link(walk.get(0), back.get(0));
            link(walk.get(walk.size() - 1), back.get(back.size() - 1));
            link(walk.get(walk.size() / 2), back.get(back.size() / 2));
            town.places.put("roof", walk.get(walk.size() / 2));
            town.places.put("roof_fence", back.get(back.size() / 2));
        }

        /** Across the courtyard at the bridge's middle line, from the front block's corridor to the classroom block's. */
        void bridge(int f, int z) {
            int y = floor(f);
            int west = hallAt(0, f, z, 1), east = hallAt(1, f, z, 0);
            int[] over = row(y, z, WEST_X2 + 1, -595, -592, -589, EAST_X1 + 1, EAST_X1 + 4, EAST_X1 + 7, EAST_X1 + 11, School.corridor(1) - 1);
            link(west, over[0]);
            link(over[over.length - 1], east);
        }

        /** The classroom block's end lobbies, a couple of points either side of the bridge's line, and their toilets' doors. */
        void lobbies(int f) {
            int y = floor(f);
            for (int z : new int[]{N_LOBBY_Z1 + 1, N_LOBBY_Z2 - 1, S_LOBBY_Z1 + 1, S_LOBBY_Z2 - 1}) {
                int a = n(EAST_X1 + 7, y, z), b = n(EAST_X1 + 11, y, z);
                link(a, b);
                link(a, n(EAST_X1 + 7, y, z < -60 ? BRIDGE_N : BRIDGE_S));
                link(b, n(EAST_X1 + 11, y, z < -60 ? BRIDGE_N : BRIDGE_S));
            }
        }

        /** The classroom block's middle hall: through from the covered way to the corridor, and out of the east door. */
        void hall() {
            for (int f = 0; f < STOREYS; f++) {
                int y = floor(f);
                List<Integer> across = line(EAST_X1 + 1, y, -70, School.corridor(1) - 1, -70, 4);
                link(across.get(across.size() - 1), hallAt(1, f, -70, 0));
                List<Integer> side = line(EAST_X1 + 3, y, HALL_Z1 + 1, EAST_X1 + 3, HALL_Z2 - 1, 4);
                link(side.get(side.size() / 2), across.get(0));
                if (f == 0) {
                    // The covered way from the front block's corridor.
                    List<Integer> way = line(WEST_X2 + 1, y, -70, EAST_X1 - 1, -70, 3);
                    link(hallAt(0, 0, -70, 1), way.get(0));
                    link(way.get(way.size() - 1), across.get(0));
                    town.places.put("courtyard_w", way.get(1));
                    town.places.put("courtyard_e", way.get(way.size() - 2));
                    // Out by the east door, onto its landing, and down the steps to the path.
                    int door = n(EAST_X2 + 1, y, -70);
                    link(hallAt(1, 0, -70, 1), door);
                    int landing = n(EAST_X2 + 2, y, -73);
                    link(door, landing);
                    int foot = n(EAST_X2 + 2, GROUND, -77);
                    link(landing, foot);
                    link(foot, nearestRing(EAST_X2 + 4, -77));
                }
            }
        }

        /** The courtyard's paths at first-floor level, either side of the covered way. */
        void courtyard() {
            int x = (COURT_X1 + COURT_X2) / 2, y = F1;
            List<Integer> north = line(x, y, -71, x, N_LOBBY_Z2 + 4, 5);
            List<Integer> south = line(x, y, -69, x, S_LOBBY_Z1 - 3, 5);
            int way = n(x, y, -70);
            link(way, north.get(0));
            link(way, south.get(0));
            link(north.get(north.size() - 1), n(x, y, BRIDGE_N));
            link(south.get(south.size() - 1), n(x, y, BRIDGE_S));
            town.places.put("courtyard", north.get(2));
        }

        /** In at the front: up the steps, under the canopy, through the doors, past the shoe lockers to the corridor. */
        void entrance() {
            int y = F1;
            int foot = n(CANOPY_X - 3, GROUND, -83);
            int step = n(CANOPY_X - 1, y - 1, -83);
            int porch = n(WEST_X1 - 2, y, -83);
            int doors = n(WEST_X1 + 1, y, -83);
            link(foot, step);
            link(step, porch);
            link(porch, doors);
            List<Integer> through = line(WEST_X1 + 1, y, -83, School.corridor(0) + 1, -83, 3);
            link(through.get(through.size() - 1), hallAt(0, 0, -83, 0));
            int foyer = through.get(2);
            town.foyer = foyer;
            town.places.put("foyer", foyer);
            // Along the lockers: the aisles between the banks.
            for (int z : new int[]{-93, -88, -78}) {
                List<Integer> aisle = line(WEST_X1 + 1, y, z, WEST_X1 + 11, z, 3);
                link(aisle.get(aisle.size() - 1), n(WEST_X1 + 12, y, -83));
                link(aisle.get(0), through.get(0));
            }
            link(n(WEST_X1 + 12, y, -83), through.get(through.size() - 2));
            // The way in from the gate.
            List<Integer> path = line(GATE_X + 2, GROUND, -83, CANOPY_X - 3, -83, 4);
            link(path.get(path.size() - 1), foot);
            town.places.put("gate", path.get(0));
            town.places.put("forecourt", path.get(path.size() / 2));
            int cross = n(RING_W, GROUND, -83);
            link(cross, nearestRing(RING_W, -87));
            link(cross, nearestRing(RING_W, -79));
            for (int p : path) if (g.pos(p).getX() < RING_W) link(p, cross);
            for (int p : path) if (g.pos(p).getX() > RING_W) {
                link(cross, p);
                break;
            }
        }

        /** The ring path round both blocks, and the ways onto it from the town's paths that come up to the lot. */
        void outside() {
            int y = GROUND;
            List<Integer> w = line(RING_W, y, RING_N, RING_W, RING_S, 4);
            List<Integer> s = line(RING_W, y, RING_S, RING_E, RING_S, 4);
            List<Integer> e = line(RING_E, y, RING_S, RING_E, RING_N, 4);
            List<Integer> n = line(RING_E, y, RING_N, RING_W, RING_N, 4);
            ring.addAll(w);
            ring.addAll(s);
            ring.addAll(e);
            ring.addAll(n);
            // Onto the town's paths: north along the lane at z -136, east to the path by the courts, south across the lawn.
            for (int[] p : PORTS) {
                Integer there = g.at(new BlockPos(p[0], p[1], p[2]));
                if (there == null) continue;
                link(there, p[0] <= -640 ? n(GATE_X + 2, y, -83) : nearestRing(p[0], p[2]));
            }
        }

        int nearestRing(int x, int z) {
            int best = ring.get(0);
            double d = Double.MAX_VALUE;
            for (int r : ring) {
                BlockPos p = g.pos(r);
                double dd = (p.getX() - x) * (p.getX() - x) + (p.getZ() - z) * (p.getZ() - z);
                if (dd < d) {
                    d = dd;
                    best = r;
                }
            }
            return best;
        }

        /** Every numbered room: its aisles, its seats, its doors, its name in the town's lists. */
        void rooms() {
            for (int number = 1; number <= ROOMS.length; number++) {
                Slot r = ROOMS[number - 1];
                String key = Schedule.roomKey(number);
                int[][] grid = desks(r);
                List<Town.Seat> seats = new ArrayList<>();
                for (int row = 0; row < 5; row++) {
                    for (int col = 0; col < 6; col++) {
                        Vec3d chair = deskOf(r, col, row);
                        seats.add(new Town.Seat(grid[row][col], chair));
                    }
                }
                // A few more stand along the back.
                for (int x : new int[]{r.x1(), r.x1() + 6, r.x2()}) seats.add(new Town.Seat(n(x, r.y(), r.z2()), null));
                town.seats.put(key, seats);
                // As the town has always kept them: z1 is the front wall's row, the board just in front of it.
                town.rooms.put(key, new Town.Room(r.x1(), r.z1() - 1, r.x2(), r.z2(), r.y()));
                town.places.put("center:" + key, n(r.x1() + 6, r.y(), r.z1() + 11));
                town.places.put("hall:" + key, hallAt(r.block(), r.floor(), r.z1() + 2, 0));
            }
        }

        /**
         * The aisles of a classroom-shaped room, joined to the corridor through both doors. Returns the node behind each
         * chair, [row][column].
         */
        int[][] desks(Slot r) {
            int y = r.y(), x1 = r.x1(), x2 = r.x2();
            int[][] behind = new int[5][6];
            int[] prevWindow = null;
            int front = n(x1, y, r.z1() + 2), frontMid = n(x1 + 6, y, r.z1() + 2), frontDoor = n(x2, y, r.z1() + 2);
            link(front, frontMid);
            link(frontMid, frontDoor);
            int[] last = {front, frontMid, frontDoor};
            for (int row = 0; row < 5; row++) {
                int z = r.z1() + 5 + 3 * row;
                int window = n(x1, y, z), door = n(x2, y, z), middle = n(x1 + 6, y, z);
                int prev = window;
                for (int col = 0; col < 6; col++) {
                    if (col == 3) {
                        link(prev, middle);
                        prev = middle;
                    }
                    int at = n(x1 + 1 + 2 * col, y, z);
                    behind[row][col] = at;
                    link(prev, at);
                    prev = at;
                }
                link(prev, door);
                // Up and down the aisles: by the windows, down the middle, by the door.
                link(last[0], window);
                link(last[1], middle);
                link(last[2], door);
                last = new int[]{window, middle, door};
            }
            for (int z : doors(r)) {
                int inside = n(x2, y, z), out = hallAt(r.block(), r.floor(), z, 0);
                int sill = n(x2 + 2, y, z);
                link(inside, sill);
                link(sill, out);
                if (z == r.z2()) link(inside, last[2]);
            }
            return behind;
        }

        /** The front block's other rooms: a point inside each, by its door, and the names the town knows them by. */
        void frontRooms() {
            int c = School.corridor(0);
            for (int f = 0; f < STOREYS; f++) {
                int y = floor(f);
                for (int s = 0; s < 4; s++) {
                    String what = FRONT_ROOMS[f][s];
                    if (isNumbered(0, f, s) || what.equals("genkan")) continue;
                    int z1 = SLOT_Z[s], z2 = z1 + ROOM_D - 1;
                    if (what.equals("library")) z2 = LIBRARY_Z2;
                    int doorZ = z1 + 2;
                    int inside = n(c - 2, y, doorZ);
                    link(hallAt(0, f, doorZ, 0), n(c, y, doorZ));
                    link(n(c, y, doorZ), inside);
                    // In along the corridor side of the room, then across it: the furniture keeps out of both.
                    int midZ = what.equals("darkroom") ? (DARKROOM_Z1 + DARKROOM_Z2) / 2 : what.equals("heads") ? (z1 + PRINCIPAL_Z2) / 2
                            : what.equals("cafeteria") ? LUNCH_AISLES[1] : (z1 + z2) / 2;
                    int side = n(c - 2, y, midZ), mid = n(WEST_X1 + 7, y, midZ);
                    link(inside, side);
                    link(side, n(c - 4, y, midZ));
                    link(n(c - 4, y, midZ), mid);
                    switch (what) {
                        case "cafeteria" -> {
                            town.places.put("center:Cafeteria", mid);
                            cafeteria(inside);
                        }
                        case "staff" -> town.places.put("staff_room", mid);
                        case "library" -> town.places.put("center:Library", mid);
                        case "darkroom" -> town.places.put("center:Darkroom", mid);
                        case "heads" -> {
                            int nurseZ = PRINCIPAL_Z2 + 6;
                            int nurseDoor = n(c - 2, y, PRINCIPAL_Z2 + 3), nurseSide = n(c - 2, y, nurseZ), nurse = n(WEST_X1 + 7, y, nurseZ);
                            link(hallAt(0, f, PRINCIPAL_Z2 + 3, 0), n(c, y, PRINCIPAL_Z2 + 3));
                            link(n(c, y, PRINCIPAL_Z2 + 3), nurseDoor);
                            link(nurseDoor, nurseSide);
                            link(nurseSide, n(c - 4, y, nurseZ));
                            link(n(c - 4, y, nurseZ), nurse);
                            town.places.put("principal", mid);
                            town.places.put("nurse", nurse);
                        }
                        case "council" -> town.places.put("council", mid);
                        case "av" -> town.places.put("av", mid);
                        case "band" -> town.places.put("band", mid);
                        default -> {
                        }
                    }
                }
            }
            // The office, between the entrance hall and the staff room, with its window onto the entrance hall.
            int office = n(WEST_X1 + 7, F1, HALL_Z1 + 2);
            link(n(c, F1, HALL_Z1 + 2), n(c - 2, F1, HALL_Z1 + 2));
            link(hallAt(0, 0, HALL_Z1 + 2, 0), n(c, F1, HALL_Z1 + 2));
            link(n(c - 2, F1, HALL_Z1 + 2), office);
            town.places.put("office", office);
            // The kitchen behind the hatch, by its own door off the corridor.
            int k = n(WEST_X1 + 7, F1, N_LOBBY_Z1 + 2);
            link(n(c, F1, N_LOBBY_Z1 + 2), k);
            link(hallAt(0, 0, N_LOBBY_Z1 + 2, 0), n(c, F1, N_LOBBY_Z1 + 2));
            town.places.put("cook", k);
            town.places.put("lab", town.places.get("center:05"));
            town.places.put("kitchen", town.places.get("center:08"));
        }

        /**
         * The cafeteria's aisles: a row between each pair of tables, end to end, and three ways down the room joining
         * them (by the windows, between the tables, by the corridor). The queue for the hatch is the first row.
         */
        void cafeteria(int door) {
            int y = F1;
            int[][] rows = new int[LUNCH_AISLES.length][];
            for (int i = 0; i < LUNCH_AISLES.length; i++) {
                int z = LUNCH_AISLES[i];
                List<Integer> row = line(CAFE_X1, y, z, CAFE_X2, z, 1);
                rows[i] = row.stream().mapToInt(Integer::intValue).toArray();
                if (i > 0) for (int x : new int[]{CAFE_X1, -611, CAFE_X2}) link(n(x, y, LUNCH_AISLES[i - 1]), n(x, y, z));
            }
            link(door, n(CAFE_X2, y, LUNCH_AISLES[0]));
            int counter = n((int) Math.floor(COUNTER_X), y, HATCH_Z + 1);
            link(counter, n((int) Math.floor(COUNTER_X), y, LUNCH_AISLES[0]));
            town.places.put("lunch_counter", counter);
        }
    }

    /** The town's paths that come up to the lot: x, the level, z. */
    static final int[][] PORTS = {{-635, 22, -136}, {-607, 22, -136}, {-605, 22, -136}, {-600, 22, -136}, {-585, 22, -136}, {-580, 22, -136},
            {-575, 22, -136}, {-570, 22, -136}, {-565, 22, -136},
            {-560, 22, -131}, {-560, 22, -126}, {-560, 22, -125}, {-560, 22, -120}, {-560, 22, -115}, {-560, 22, -110}, {-560, 22, -36}, {-560, 22, -31},
            {-560, 22, -26}, {-560, 22, -21}, {-560, 22, -16}, {-560, 22, -11}, {-560, 22, -6}, {-560, 22, -5}, {-555, 22, -31}, {-555, 22, -11},
            {-634, 22, -5}, {-630, 22, -5}, {-625, 22, -5}, {-619, 22, -5}, {-615, 22, -5}, {-610, 22, -5}, {-605, 22, -5}, {-600, 22, -5},
            {-595, 22, -5}, {-590, 23, -8}, {-581, 22, -5}, {-576, 22, -5}, {-571, 22, -5}, {-565, 22, -5},
            {-640, 22, -86}, {-640, 22, -84}, {-640, 22, -80}, {-641, 22, -84}};

    /** Whether one of the twelve numbered rooms is here. */
    public static boolean isNumbered(int block, int floor, int slot) {
        for (Slot r : ROOMS) if (r.block() == block && r.floor() == floor && r.slot() == slot) return true;
        return false;
    }

    /** The number of the room in this slot, or 0. */
    public static int numberAt(int block, int floor, int slot) {
        for (int i = 0; i < ROOMS.length; i++) {
            Slot r = ROOMS[i];
            if (r.block() == block && r.floor() == floor && r.slot() == slot) return i + 1;
        }
        return 0;
    }
}
