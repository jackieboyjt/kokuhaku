package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Heightmap;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

import static com.kokuhaku.game.SkiResort.box;
import static com.kokuhaku.game.SkiResort.ground;
import static com.kokuhaku.game.SkiResort.light;
import static com.kokuhaku.game.SkiResort.set;
import static com.kokuhaku.game.SkiResort.sign;
import static com.kokuhaku.game.SkiResort.snow;
import static com.kokuhaku.game.SkiResort.words;

/**
 * The chairlift up Mt. Chinetsu, built like a real fixed-grip quad: a terminal at each end with the bull wheel
 * the haul rope turns round under a canopy, a loading deck and an operator's hut with its window lit; between
 * them tapered steel towers with a crossarm, a train of sheaves under each rope, a ladder and a lamp; two ropes,
 * one up and one down, and four-seater chairs with a footrest and a safety bar, coming back down empty.
 * <p>
 * The ropes and the chairs are display entities, so they hang dead straight between the towers; each has a name
 * worked out from where it is, so building again on a Continue doesn't hang a second set.
 */
final class SkiLift {
    /** Towers every so far, how high they hold the rope, and how far it must keep over the snow and the trees. */
    /** Your eyes on the chair: under the rope, and as far out to either side as anyone sits. */
    private static final double EYE_UNDER_ROPE = 1.15, SEAT_ACROSS = 1.5;
    /** Lifting the tower at one end of a span lifts the rope near the other end by little: never counted as less than this much of it, nor by more than so far a pass. */
    private static final double MOST_LEVER = 0.25, MOST_AT_ONCE = 12;
    /** Within this of either end of the line, you're getting on or off. */
    private static final double AT_THE_STATION = 8;
    private static final double TOWER_EVERY = 32, TOWER = 10, STATION = 5.5, CLEAR = 6, CABLES_APART = 2.2, CHAIR_EVERY = 8;

    /** The chairlift as built: the rope on the side going up, station to station, for riding. */
    private static List<Vec3d> upLine = List.of();
    /** Where the top terminal's deck is, for whoever's waiting up there. */
    private static Vec3d topDeck = null;

    private SkiLift() {
    }

    static List<Vec3d> line() {
        return upLine;
    }

    static Vec3d topDeck() {
        return topDeck;
    }

    static void build(ServerWorld world, Vec3d bottom, Vec3d top, List<Vec3d> run) {
        Vec3d flat = new Vec3d(top.x - bottom.x, 0, top.z - bottom.z);
        double length = flat.length();
        Vec3d dir = flat.normalize(), side = new Vec3d(-dir.z, 0, dir.x);
        int spans = Math.max(1, (int) Math.ceil(length / TOWER_EVERY));
        double[] x = new double[spans + 1], z = new double[spans + 1], y = new double[spans + 1];
        for (int i = 0; i <= spans; i++) {
            Vec3d at = bottom.add(dir.multiply(length * i / spans));
            // Not on the run itself: a tower that would be is moved along the line.
            boolean station = i == 0 || i == spans;
            for (int tries = 0; !station && tries < 8 && nearRun(at, run, SkiPiste.HALF + 3); tries++) at = at.add(dir.multiply(2));
            x[i] = at.x;
            z[i] = at.z;
            y[i] = ground(world, at.x, at.z, Heightmap.Type.MOTION_BLOCKING_NO_LEAVES) + (station ? STATION : TOWER);
        }
        // Lift any span that would drag through the snow or the treetops: under the whole width of the chairs going up,
        // not just the middle of the line. A span that runs into a station can only be lifted at its tower end, and
        // lifting that by as much as it's short only lifts the rope near the station by a little of it: so by more. Right
        // by the station, where the tower hardly moves the rope at all, the station's own height has to do.
        for (int pass = 0; pass < 10; pass++) {
            boolean lifted = false;
            for (int i = 0; i < spans; i++) {
                boolean bothEnds = i > 0 && i + 1 < spans, farEnd = i == 0 && spans > 1, nearEnd = i > 0 && i + 1 == spans;
                double lift = 0;
                for (double t = 0; t <= 1.0001; t += 0.02) {
                    double lever = bothEnds || spans == 1 ? 1 : farEnd ? t : 1 - t;
                    if (lever < MOST_LEVER) continue;
                    double px = x[i] + (x[i + 1] - x[i]) * t, pz = z[i] + (z[i + 1] - z[i]) * t, cable = y[i] + (y[i + 1] - y[i]) * t;
                    double high = ground(world, px, pz, Heightmap.Type.MOTION_BLOCKING);
                    for (double across = CABLES_APART - SEAT_ACROSS; across <= CABLES_APART + SEAT_ACROSS; across += 0.5) {
                        high = Math.max(high, ground(world, px + side.x * across, pz + side.z * across, Heightmap.Type.MOTION_BLOCKING));
                    }
                    double short_ = high + CLEAR - cable;
                    if (short_ > 0.05) lift = Math.max(lift, short_ / lever);
                }
                if (lift <= 0) continue;
                lifted = true;
                lift = Math.min(lift, MOST_AT_ONCE);
                if (bothEnds) {
                    y[i] += lift;
                    y[i + 1] += lift;
                } else if (nearEnd) {
                    y[i] += lift;
                } else {
                    y[i + 1] += lift;
                }
            }
            if (!lifted) break;
        }
        List<Vec3d> up = new ArrayList<>();
        for (int i = 0; i <= spans; i++) {
            Vec3d at = new Vec3d(x[i], y[i], z[i]);
            if (i == 0 || i == spans) terminal(world, at, dir, side, i == 0);
            else tower(world, "tower:" + i, at, dir, side, i);
            up.add(at.add(side.multiply(CABLES_APART)));
        }
        for (int i = 0; i < spans; i++) {
            Vec3d a = new Vec3d(x[i], y[i], z[i]), b = new Vec3d(x[i + 1], y[i + 1], z[i + 1]);
            for (int s : new int[]{1, -1}) {
                Vec3d from = a.add(side.multiply(CABLES_APART * s)), to = b.add(side.multiply(CABLES_APART * s));
                Vec3d d = to.subtract(from);
                box(world, "cable:" + i + ":" + s, from, "minecraft:black_concrete", SkiResort.along(d), new Vector3f(0.07f, 0.07f, (float) d.length()), new Vector3f(0, 0, (float) d.length() / 2));
                // The chairs on the way down come back empty; the way up's left clear for yours.
                if (s > 0) continue;
                int chairs = (int) (d.length() / CHAIR_EVERY);
                for (int c = 1; c <= chairs; c++) chair(world, "chair:" + i + ":" + c, from.add(d.multiply(c / (chairs + 1.0))), dir.multiply(-1));
            }
        }
        // Your chair, waiting at the bottom.
        chair(world, "chair:waiting", up.get(0).subtract(dir.multiply(1.2)), dir);
        upLine = up;
        Kokuhaku.LOG.info("Chairlift: {} towers over {} blocks, from {} up to {}; a rider's eyes come within {} of the ground", spans - 1, (int) length, (int) y[0], (int) y[spans], lowest(world, up, side));
    }

    /** How near the ride takes your eyes to the snow or the trees, anywhere along it and anywhere across the chair, and where. */
    private static String lowest(ServerWorld world, List<Vec3d> up, Vec3d side) {
        double least = Double.MAX_VALUE;
        Vec3d where = null;
        for (int i = 1; i < up.size(); i++) {
            Vec3d a = up.get(i - 1), d = up.get(i).subtract(a);
            for (double t = 0; t <= 1; t += 0.5 / d.length()) {
                for (double across = -SEAT_ACROSS; across <= SEAT_ACROSS; across += 0.5) {
                    Vec3d eye = a.add(d.multiply(t)).add(side.multiply(across)).add(0, -EYE_UNDER_ROPE, 0);
                    // Getting on and off, you're meant to be down by the snow.
                    if (flat(eye, up.get(0)) < AT_THE_STATION || flat(eye, up.get(up.size() - 1)) < AT_THE_STATION) continue;
                    double over = eye.y - ground(world, eye.x, eye.z, Heightmap.Type.MOTION_BLOCKING);
                    if (over < least) {
                        least = over;
                        where = eye;
                    }
                }
            }
        }
        return where == null ? "-" : String.format("%.1f at %.0f %.0f %.0f", least, where.x, where.y, where.z);
    }

    private static double flat(Vec3d a, Vec3d b) {
        return Math.hypot(a.x - b.x, a.z - b.z);
    }

    private static boolean nearRun(Vec3d at, List<Vec3d> run, double reach) {
        for (Vec3d p : run) if ((p.x - at.x) * (p.x - at.x) + (p.z - at.z) * (p.z - at.z) < reach * reach) return true;
        return false;
    }

    /**
     * A display piece drawn from a point a block up, so it's lit by the air it stands in and not darkened by the
     * ground its foot is sunk in.
     */
    private static void raised(ServerWorld world, String key, Vec3d at, String block, Quaternionf turn, Vector3f size, Vector3f centre) {
        box(world, key, at.add(0, 1, 0), block, turn, size, new Vector3f(centre).sub(0, 1, 0));
    }

    /** A chair for four, hanging on its arm under the rope, facing the way it's going. */
    static void chair(ServerWorld world, String key, Vec3d grip, Vec3d going) {
        Quaternionf turn = new Quaternionf().rotateY((float) Math.atan2(going.x, going.z));
        box(world, key + ":grip", grip, "minecraft:light_gray_concrete", turn, new Vector3f(0.22f, 0.3f, 0.5f), new Vector3f(0, -0.1f, 0));
        box(world, key + ":arm", grip, "minecraft:gray_concrete", turn, new Vector3f(0.09f, 1.6f, 0.09f), new Vector3f(0, -0.8f, -0.3f));
        box(world, key + ":back", grip, "minecraft:red_concrete", turn, new Vector3f(2.7f, 0.7f, 0.12f), new Vector3f(0, -1.85f, -0.3f));
        box(world, key + ":seat", grip, "minecraft:red_concrete", turn, new Vector3f(2.7f, 0.14f, 0.62f), new Vector3f(0, -2.2f, 0f));
        box(world, key + ":bar", grip, "minecraft:gray_concrete", turn, new Vector3f(2.7f, 0.06f, 0.06f), new Vector3f(0, -1.7f, 0.45f));
        box(world, key + ":foot", grip, "minecraft:gray_concrete", turn, new Vector3f(2.5f, 0.05f, 0.25f), new Vector3f(0, -2.75f, 0.55f));
        for (int s : new int[]{-1, 1}) box(world, key + ":rest:" + s, grip, "minecraft:gray_concrete", turn, new Vector3f(0.05f, 0.05f, 0.6f), new Vector3f(s * 1.37f, -1.8f, 0.05f));
    }

    /**
     * A steel tower: a concrete footing, a tapered round-ish mast, a ladder up one side, a crossarm with a train of
     * sheaves under each rope, a lamp, and its number.
     */
    private static void tower(ServerWorld world, String key, Vec3d top, Vec3d dir, Vec3d side, int number) {
        BlockPos foot = SkiResort.onTheSnow(world, top.x, top.z);
        double base = foot.getY() - 0.5, head = top.y - 0.35, height = head - base;
        Quaternionf turn = new Quaternionf().rotateY((float) Math.atan2(dir.x, dir.z));
        Vec3d at = new Vec3d(top.x, base, top.z);
        raised(world, key + ":footing", at, "minecraft:polished_deepslate", turn, new Vector3f(1.6f, 1.0f, 1.6f), new Vector3f(0, 0.3f, 0));
        raised(world, key + ":mast", at, "minecraft:light_gray_concrete", turn, new Vector3f(0.75f, (float) (height * 0.55), 0.75f), new Vector3f(0, (float) (height * 0.275), 0));
        raised(world, key + ":mast2", at, "minecraft:light_gray_concrete", turn, new Vector3f(0.6f, (float) (height * 0.47), 0.6f), new Vector3f(0, (float) (height * 0.765), 0));
        raised(world, key + ":ladder", at, "minecraft:gray_concrete", turn, new Vector3f(0.3f, (float) height, 0.06f), new Vector3f(0, (float) (height / 2), -0.42f));
        float armWide = (float) (CABLES_APART * 2 + 0.8);
        raised(world, key + ":arm", at, "minecraft:light_gray_concrete", turn, new Vector3f(armWide, 0.4f, 0.45f), new Vector3f(0, (float) height, 0));
        for (int s : new int[]{-1, 1}) {
            float off = (float) (CABLES_APART * s);
            raised(world, key + ":hang:" + s, at, "minecraft:gray_concrete", turn, new Vector3f(0.12f, 0.5f, 0.12f), new Vector3f(off, (float) height - 0.3f, 0));
            raised(world, key + ":sheaves:" + s, at, "minecraft:black_concrete", turn, new Vector3f(0.2f, 0.22f, 2.2f), new Vector3f(off, (float) height + 0.2f, 0));
            for (int w = -2; w <= 2; w++) raised(world, key + ":wheel:" + s + ":" + w, at, "minecraft:yellow_concrete", turn, new Vector3f(0.24f, 0.3f, 0.3f), new Vector3f(off, (float) height + 0.25f, w * 0.42f));
        }
        // A lamp under the arm, so the line of towers shows up the mountain at night.
        BlockPos lamp = BlockPos.ofFloored(top.x, head - 1.2, top.z);
        if (world.isAir(lamp)) set(world, lamp, light(12));
        raised(world, key + ":lamp", at, "minecraft:glowstone", turn, new Vector3f(0.3f, 0.25f, 0.3f), new Vector3f(0, (float) height - 0.35f, 0.32f));
        words(world, key + ":no", new Vec3d(top.x - dir.x * 0.43, base + 3.2, top.z - dir.z * 0.43), (float) Math.toDegrees(Math.atan2(dir.x, -dir.z)), String.valueOf(number), 0xFF202020, 0xFFF0C020, 1.6f);
    }

    /**
     * A terminal: a snow deck to get on or off at, the bull wheel turning under a white canopy with a red band
     * round it held up on a single column, the operator's hut with its lit window beside, a lamp, and the board.
     */
    private static void terminal(ServerWorld world, Vec3d rope, Vec3d dir, Vec3d side, boolean bottom) {
        BlockPos middle = SkiResort.onTheSnow(world, rope.x, rope.z);
        int floor = middle.getY();
        String key = bottom ? "bottom" : "top";
        // The deck, level, a little longer than the wheel, the snow cleared down to it and the ground made up under it.
        // In half steps: the deck lies across the grid at an angle, and whole steps would miss cells for the snow to come up through.
        for (double a = -5; a <= 4; a += 0.5) {
            for (double b = -4; b <= 4; b += 0.5) {
                BlockPos at = BlockPos.ofFloored(rope.x + dir.x * a + side.x * b, floor, rope.z + dir.z * a + side.z * b);
                for (int y = floor - 1; y >= floor - 8; y--) {
                    BlockState s = world.getBlockState(at.withY(y));
                    if (s.isFullCube(world, at.withY(y)) && s.getFluidState().isEmpty()) break;
                    set(world, at.withY(y), Blocks.SNOW_BLOCK.getDefaultState());
                }
                set(world, at.withY(floor - 1), Math.abs(b) <= 2 && a > -4 ? Blocks.SNOW_BLOCK.getDefaultState() : Blocks.POLISHED_DEEPSLATE.getDefaultState());
                for (int y = floor; y < floor + 8; y++) if (!world.isAir(at.withY(y))) set(world, at.withY(y), Blocks.AIR.getDefaultState());
            }
        }
        Quaternionf turn = new Quaternionf().rotateY((float) Math.atan2(dir.x, dir.z));
        // The bull wheel's at the far end of the terminal from the line: behind you at the bottom, ahead of you at the top.
        double back = bottom ? -2.2 : 2.2;
        Vec3d wheel = rope.add(dir.multiply(back));
        Vec3d at = new Vec3d(wheel.x, floor - 0.5, wheel.z);
        float hub = (float) (rope.y - (floor - 0.5));
        float wide = (float) (CABLES_APART * 2 + 0.3);
        raised(world, key + ":column", at, "minecraft:light_gray_concrete", turn, new Vector3f(0.9f, hub + 1.2f, 0.9f), new Vector3f(0, (hub + 1.2f) / 2, 0));
        for (int k = 0; k < 4; k++) {
            Quaternionf spoke = new Quaternionf(turn).rotateY((float) (k * Math.PI / 4));
            raised(world, key + ":wheel:" + k, at, "minecraft:gray_concrete", spoke, new Vector3f(wide, 0.22f, 0.5f), new Vector3f(0, hub, 0));
        }
        raised(world, key + ":hubcap", at, "minecraft:yellow_concrete", turn, new Vector3f(0.6f, 0.3f, 0.6f), new Vector3f(0, hub + 0.1f, 0));
        // The canopy over the wheel, and the drive house on top of it.
        raised(world, key + ":canopy", at, "minecraft:white_concrete", turn, new Vector3f(wide + 1.6f, 0.9f, 5.6f), new Vector3f(0, hub + 1.05f, (float) (bottom ? -0.9 : 0.9)));
        raised(world, key + ":band", at, "minecraft:red_concrete", turn, new Vector3f(wide + 1.66f, 0.28f, 5.66f), new Vector3f(0, hub + 0.75f, (float) (bottom ? -0.9 : 0.9)));
        raised(world, key + ":roof", at, "minecraft:gray_concrete", turn, new Vector3f(wide + 1.9f, 0.18f, 5.9f), new Vector3f(0, hub + 1.58f, (float) (bottom ? -0.9 : 0.9)));
        raised(world, key + ":snowcap", at, "minecraft:snow_block", turn, new Vector3f(wide + 1.7f, 0.12f, 5.7f), new Vector3f(0, hub + 1.72f, (float) (bottom ? -0.9 : 0.9)));
        // Lamps under the canopy, lighting the deck.
        for (int s : new int[]{-1, 1}) {
            BlockPos lamp = BlockPos.ofFloored(rope.x + side.x * 2.5 * s, floor + 2, rope.z + side.z * 2.5 * s);
            set(world, lamp, light(14));
        }
        // The operator's hut, on the off side.
        Vec3d hutAt = rope.add(side.multiply(-6)).add(dir.multiply(bottom ? 1 : -1));
        hut(world, BlockPos.ofFloored(hutAt.x, floor, hutAt.z), bottom);
        // Fences funnelling you in to the loading point, or off the unloading ramp.
        for (int a = 1; a <= 4; a++) {
            for (int s : new int[]{-1, 1}) {
                double off = (bottom ? -1 : 1) * a + (bottom ? -0.5 : 0.5);
                BlockPos post = BlockPos.ofFloored(rope.x + dir.x * off + side.x * 3.5 * s, floor, rope.z + dir.z * off + side.z * 3.5 * s);
                if (world.isAir(post)) set(world, post, Blocks.DARK_OAK_FENCE.getDefaultState());
            }
        }
        BlockPos board = BlockPos.ofFloored(rope.x - dir.x * 5 - side.x * 4, floor, rope.z - dir.z * 5 - side.z * 4);
        if (bottom) {
            sign(world, board, Blocks.DARK_OAK_SIGN.getDefaultState().with(Properties.ROTATION, SkiResort.facing(dir.multiply(-1))), "第1リフト 乗り場", "No.1 Chairlift", "to the summit", "Bar down · 4 per chair");
        } else {
            topDeck = new Vec3d(rope.x + dir.x * 1.5, floor, rope.z + dir.z * 1.5);
            BlockPos summit = BlockPos.ofFloored(rope.x + dir.x * 2 + side.x * 5, floor, rope.z + dir.z * 2 + side.z * 5);
            sign(world, summit, Blocks.DARK_OAK_SIGN.getDefaultState().with(Properties.ROTATION, SkiResort.facing(dir.multiply(-1))), "山頂駅 1,180m", "Summit", "上級コース →", "Ski with care");
            shrine(world, BlockPos.ofFloored(rope.x - side.x * 6 + dir.x * 3, floor, rope.z - side.z * 6 + dir.z * 3), dir);
        }
    }

    /** The lift man's hut: four walls, a window to each side, a lit lamp, a tin roof with snow on it. */
    private static void hut(ServerWorld world, BlockPos at, boolean bottom) {
        int x0 = at.getX() - 1, x1 = at.getX() + 1, z0 = at.getZ() - 1, z1 = at.getZ() + 1, y = at.getY();
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                set(world, x, y - 1, z, Blocks.POLISHED_DEEPSLATE.getDefaultState());
                boolean corner = (x == x0 || x == x1) && (z == z0 || z == z1), wall = x == x0 || x == x1 || z == z0 || z == z1;
                for (int h = 0; h < 3; h++) {
                    BlockState s = corner ? Blocks.STRIPPED_DARK_OAK_LOG.getDefaultState() : !wall ? Blocks.AIR.getDefaultState()
                            : h == 1 ? (x == x0 || x == x1 ? Blocks.GLASS_PANE.getDefaultState().with(Properties.NORTH, true).with(Properties.SOUTH, true) : Blocks.GLASS_PANE.getDefaultState().with(Properties.EAST, true).with(Properties.WEST, true))
                            : Blocks.WHITE_CONCRETE.getDefaultState();
                    set(world, x, y + h, z, s);
                }
                set(world, x, y + 3, z, Blocks.MANGROVE_PLANKS.getDefaultState());
                set(world, x, y + 4, z, snow(3));
            }
        }
        for (int x = x0 - 1; x <= x1 + 1; x++) for (int z = z0 - 1; z <= z1 + 1; z++) if (x < x0 || x > x1 || z < z0 || z > z1) {
            set(world, x, y + 3, z, SkiResort.half(Blocks.MANGROVE_SLAB, false));
        }
        set(world, at.getX(), y + 2, at.getZ(), Blocks.LANTERN.getDefaultState().with(Properties.HANGING, true));
        set(world, at.getX(), y, at.getZ(), Blocks.AIR.getDefaultState());
    }

    /** A little stone shrine at the summit, the kind every Japanese peak has: a hokora under a roof, a small red torii. */
    private static void shrine(ServerWorld world, BlockPos at, Vec3d dir) {
        int x = at.getX(), y = at.getY(), z = at.getZ();
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) set(world, x + dx, y - 1, z + dz, Blocks.POLISHED_DEEPSLATE.getDefaultState());
        set(world, x, y, z, Blocks.DEEPSLATE_BRICKS.getDefaultState());
        set(world, x, y + 1, z, Blocks.CHISELED_DEEPSLATE.getDefaultState());
        set(world, x, y + 2, z, SkiResort.half(Blocks.DEEPSLATE_TILE_SLAB, false));
        set(world, x, y + 3, z, snow(2));
        // The torii in front of it, facing down the mountain.
        Vec3d front = new Vec3d(-dir.x, 0, -dir.z);
        boolean alongX = Math.abs(front.z) > Math.abs(front.x);
        int fx = x + (int) Math.round(front.x * 2), fz = z + (int) Math.round(front.z * 2);
        for (int s : new int[]{-1, 1}) {
            int px = fx + (alongX ? s : 0), pz = fz + (alongX ? 0 : s);
            set(world, px, y - 1, pz, Blocks.POLISHED_DEEPSLATE.getDefaultState());
            for (int h = 0; h < 3; h++) set(world, px, y + h, pz, Blocks.RED_CONCRETE.getDefaultState());
        }
        for (int s = -2; s <= 2; s++) {
            int px = fx + (alongX ? s : 0), pz = fz + (alongX ? 0 : s);
            set(world, px, y + 3, pz, Math.abs(s) == 2 ? SkiResort.half(Blocks.MANGROVE_SLAB, false) : Blocks.BLACK_CONCRETE.getDefaultState());
            if (Math.abs(s) < 2) set(world, px, y + 4, pz, snow(1));
        }
        set(world, fx, y + 2, fz, Blocks.RED_CONCRETE.getDefaultState());
    }
}
