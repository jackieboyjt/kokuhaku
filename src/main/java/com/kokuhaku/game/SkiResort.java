package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.LeavesBlock;
import net.minecraft.block.PlantBlock;
import net.minecraft.block.SlabBlock;
import net.minecraft.block.SnowBlock;
import net.minecraft.block.StairsBlock;
import net.minecraft.block.TrapdoorBlock;
import net.minecraft.block.entity.SignBlockEntity;
import net.minecraft.block.entity.SignText;
import net.minecraft.block.enums.BlockHalf;
import net.minecraft.block.enums.SlabType;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.nbt.StringNbtReader;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.Properties;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Heightmap;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * What makes Mt. Chinetsu a ski ground and not just a snowy hill: the lodge at the bottom with its lights on, a
 * chairlift up the mountain on steel towers, slalom gates and orange piste flags down the run, snow on the trees
 * along it, and signs at the top and bottom.
 * <p>
 * It's built once, when the line's laid, and it stays: the run doesn't move. The lift's cables and chairs are
 * display entities, so they can hang dead straight between the towers; each has a name worked out from where it
 * is, so building it again on a Continue doesn't hang a second set beside the first.
 */
final class SkiResort {
    private static final int FLOOR = 22;
    private static final int HUT_WEST = -462, HUT_EAST = -454, HUT_NORTH = -204, HUT_SOUTH = -198, WALL = 4;
    /** Round the lodge and the bottom of the lift, kept clear of trees. */
    private static final int YARD_WEST = -480, YARD_EAST = -444, YARD_NORTH = -224, YARD_SOUTH = -188, YARD_HEIGHT = 24;
    /** Towers every so far, how high they hold the cable, and how far it must keep over the snow and the trees. */
    private static final double TOWER_EVERY = 34, TOWER = 11, STATION = 6, CLEAR = 6, CABLES_APART = 1.6, CHAIR_EVERY = 11;
    /** Slalom gates at every other turn, a pole each side of the line; flags along the edges of the piste. */
    private static final double GATE_HALF = 2.3, EDGE = 10, MARKER_EVERY = 18, TREE_SEARCH = 24;
    private static final int FLAGS = Block.NOTIFY_LISTENERS;

    /** The chairlift as built: the cable on the side going up, station to station, for riding. */
    private static List<Vec3d> upLine = List.of();

    private SkiResort() {
    }

    static List<Vec3d> lift() {
        return upLine;
    }

    // ------------------------------------------------------------------ helpers

    private static int ground(ServerWorld world, double x, double z, Heightmap.Type type) {
        int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
        world.getChunk(bx >> 4, bz >> 4);
        return world.getTopY(type, bx, bz);
    }

    /** The first free block on the snow, under the trees. */
    private static BlockPos onTheSnow(ServerWorld world, double x, double z) {
        int y = ground(world, x, z, Heightmap.Type.MOTION_BLOCKING_NO_LEAVES);
        BlockPos at = BlockPos.ofFloored(x, y, z);
        // A thin layer of snow gives way to whatever's put there.
        if (world.getBlockState(at.down()).isOf(Blocks.SNOW)) at = at.down();
        return at;
    }

    /**
     * The trees and bushes grown round the town reach out this far, and would stand in the lodge and round the
     * bottom of the lift. A ski resort keeps its yard clear, so they go: just the growing things, never the ground.
     */
    private static void clearYard(ServerWorld world) {
        int cleared = 0;
        for (int x = YARD_WEST; x <= YARD_EAST; x++) {
            for (int z = YARD_NORTH; z <= YARD_SOUTH; z++) {
                for (int y = FLOOR - 2; y <= FLOOR + YARD_HEIGHT; y++) {
                    BlockPos at = new BlockPos(x, y, z);
                    BlockState s = world.getBlockState(at);
                    if (s.isIn(BlockTags.LEAVES) || s.isIn(BlockTags.LOGS) || s.getBlock() instanceof PlantBlock || s.isOf(Blocks.VINE) || s.isOf(Blocks.BAMBOO)) {
                        set(world, at, Blocks.AIR.getDefaultState());
                        cleared++;
                    }
                }
            }
        }
        if (cleared > 0) Kokuhaku.LOG.info("Ski lodge: cleared {} blocks of trees and bushes from the yard", cleared);
    }

    private static void set(ServerWorld world, BlockPos at, BlockState state) {
        world.setBlockState(at, state, FLAGS);
    }

    private static void sign(ServerWorld world, BlockPos at, BlockState state, String... lines) {
        set(world, at, state);
        if (!(world.getBlockEntity(at) instanceof SignBlockEntity board)) return;
        SignText text = new SignText();
        for (int i = 0; i < lines.length && i < 4; i++) text = text.withMessage(i, Text.literal(lines[i]));
        board.setText(text, true);
        board.setWaxed(true);
        board.markDirty();
    }

    /** A sign's or a banner's turn so it faces this way. */
    private static int facing(Vec3d way) {
        double yaw = Math.toDegrees(Math.atan2(way.z, way.x)) - 90;
        return Math.floorMod((int) Math.round(yaw / 22.5), 16);
    }

    /**
     * A block drawn as a box of any size, turned any way, centred on a point given in its own turned frame. Named
     * after key, so building again finds it already there.
     */
    private static void box(ServerWorld world, String key, Vec3d at, String block, Quaternionf turn, Vector3f size, Vector3f centre) {
        UUID id = UUID.nameUUIDFromBytes(("kokuhaku:ski:" + key).getBytes(StandardCharsets.UTF_8));
        if (world.getEntity(id) != null) return;
        Vector3f shift = turn.transform(new Vector3f(centre).sub(size.x / 2, size.y / 2, size.z / 2));
        String nbt = "{block_state:{Name:\"" + block + "\"},view_range:8f,transformation:{left_rotation:[" + turn.x + "f," + turn.y + "f," + turn.z + "f," + turn.w
                + "f],right_rotation:[0f,0f,0f,1f],translation:[" + shift.x + "f," + shift.y + "f," + shift.z + "f],scale:[" + size.x + "f," + size.y + "f," + size.z + "f]}}";
        Entity e = EntityType.BLOCK_DISPLAY.create(world);
        if (e == null) return;
        try {
            e.readNbt(StringNbtReader.parse(nbt));
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException ex) {
            Kokuhaku.LOG.warn("Ski: bad display {}", nbt);
            return;
        }
        e.setUuid(id);
        e.setPosition(at);
        world.spawnEntity(e);
    }

    /** Turned to face along a line: round to its heading, then up or down its slope. */
    private static Quaternionf along(Vec3d d) {
        double flat = Math.sqrt(d.x * d.x + d.z * d.z);
        return new Quaternionf().rotateY((float) Math.atan2(d.x, d.z)).rotateX((float) -Math.atan2(d.y, flat));
    }

    // ------------------------------------------------------------------ the lodge

    /** The hire hut, made a proper lodge: log corners, windows lit from inside, a stove, a steep roof and a smoking chimney. */
    static void lodge(ServerWorld world, int hireX, int hireZ, int cost) {
        clearYard(world);
        BlockState plank = Blocks.SPRUCE_PLANKS.getDefaultState(), log = Blocks.SPRUCE_LOG.getDefaultState(), pane = Blocks.GLASS_PANE.getDefaultState();
        int midZ = (HUT_NORTH + HUT_SOUTH) / 2;
        for (int x = HUT_WEST; x <= HUT_EAST; x++) {
            for (int z = HUT_NORTH; z <= HUT_SOUTH; z++) {
                set(world, new BlockPos(x, FLOOR - 1, z), plank);
                boolean ew = x == HUT_WEST || x == HUT_EAST, ns = z == HUT_NORTH || z == HUT_SOUTH;
                for (int y = 0; y < WALL; y++) {
                    BlockPos at = new BlockPos(x, FLOOR + y, z);
                    BlockState s = Blocks.AIR.getDefaultState();
                    if (ew && ns) s = log;
                    else if (ew || ns) {
                        boolean window = (y == 1 || y == 2) && (ns && (x - HUT_WEST) % 3 != 0 || x == HUT_WEST && Math.abs(z - midZ) <= 1);
                        boolean door = x == HUT_EAST && z == midZ && y < 2;
                        s = door ? Blocks.AIR.getDefaultState() : window ? pane.with(ns ? Properties.EAST : Properties.NORTH, true).with(ns ? Properties.WEST : Properties.SOUTH, true) : plank;
                    }
                    set(world, at, s);
                }
            }
        }
        // Roof: steep, overhanging all round, ridge running east to west.
        int half = (HUT_SOUTH - HUT_NORTH) / 2 + 1;
        for (int step = 0; step <= half; step++) {
            int y = FLOOR + WALL + step;
            for (int x = HUT_WEST - 1; x <= HUT_EAST + 1; x++) {
                if (step == half) {
                    set(world, new BlockPos(x, y, midZ), Blocks.SPRUCE_SLAB.getDefaultState().with(SlabBlock.TYPE, SlabType.BOTTOM));
                    set(world, new BlockPos(x, y + 1, midZ), Blocks.SNOW.getDefaultState().with(SnowBlock.LAYERS, 2));
                    continue;
                }
                set(world, new BlockPos(x, y, HUT_NORTH - 1 + step), Blocks.DARK_OAK_STAIRS.getDefaultState().with(StairsBlock.FACING, Direction.SOUTH));
                set(world, new BlockPos(x, y, HUT_SOUTH + 1 - step), Blocks.DARK_OAK_STAIRS.getDefaultState().with(StairsBlock.FACING, Direction.NORTH));
                // The gable ends, filled in under the roof.
                if (x == HUT_WEST || x == HUT_EAST) for (int z = HUT_NORTH + step; z <= HUT_SOUTH - step; z++) set(world, new BlockPos(x, y, z), plank);
            }
        }
        // Inside: a stove against the west wall under the chimney, benches, lanterns from the beams.
        set(world, new BlockPos(HUT_WEST + 1, FLOOR, midZ - 2), Blocks.SMOKER.getDefaultState().with(Properties.HORIZONTAL_FACING, Direction.EAST).with(Properties.LIT, true));
        for (int y = FLOOR; y <= FLOOR + WALL + half + 1; y++) set(world, new BlockPos(HUT_WEST, y, midZ - 2), Blocks.COBBLED_DEEPSLATE.getDefaultState());
        set(world, new BlockPos(HUT_WEST, FLOOR + WALL + half + 2, midZ - 2), Blocks.CAMPFIRE.getDefaultState().with(Properties.LIT, true).with(Properties.SIGNAL_FIRE, true));
        for (int x : new int[]{HUT_WEST + 2, HUT_EAST - 3}) set(world, new BlockPos(x, FLOOR + WALL - 1, midZ), Blocks.LANTERN.getDefaultState().with(Properties.HANGING, true));
        for (int x = HUT_WEST + 2; x <= HUT_WEST + 4; x++) {
            set(world, new BlockPos(x, FLOOR, HUT_SOUTH - 1), Blocks.SPRUCE_STAIRS.getDefaultState().with(StairsBlock.FACING, Direction.SOUTH));
            set(world, new BlockPos(x, FLOOR, HUT_NORTH + 1), Blocks.SPRUCE_STAIRS.getDefaultState().with(StairsBlock.FACING, Direction.NORTH));
        }
        set(world, new BlockPos(HUT_EAST - 2, FLOOR, HUT_NORTH + 1), Blocks.BARREL.getDefaultState());
        set(world, new BlockPos(HUT_EAST - 1, FLOOR, HUT_NORTH + 1), Blocks.SPRUCE_PLANKS.getDefaultState());
        set(world, new BlockPos(HUT_EAST - 1, FLOOR + 1, HUT_NORTH + 1), Blocks.LANTERN.getDefaultState());
        // Outside: a lamp either side of the door, skis stood against the wall, a bench in the snow.
        for (int dz : new int[]{-2, 2}) {
            set(world, new BlockPos(HUT_EAST + 1, FLOOR, midZ + dz), Blocks.SPRUCE_FENCE.getDefaultState());
            set(world, new BlockPos(HUT_EAST + 1, FLOOR + 1, midZ + dz), Blocks.LANTERN.getDefaultState());
        }
        for (int x = HUT_WEST + 1; x <= HUT_EAST - 1; x += 2) {
            set(world, new BlockPos(x, FLOOR, HUT_SOUTH + 1), Blocks.SPRUCE_TRAPDOOR.getDefaultState().with(TrapdoorBlock.OPEN, true).with(TrapdoorBlock.FACING, Direction.SOUTH).with(TrapdoorBlock.HALF, BlockHalf.BOTTOM));
            set(world, new BlockPos(x, FLOOR + 1, HUT_SOUTH + 1), Blocks.SPRUCE_TRAPDOOR.getDefaultState().with(TrapdoorBlock.OPEN, true).with(TrapdoorBlock.FACING, Direction.SOUTH).with(TrapdoorBlock.HALF, BlockHalf.TOP));
        }
        sign(world, new BlockPos(hireX, FLOOR, hireZ), Blocks.SPRUCE_SIGN.getDefaultState().with(Properties.ROTATION, 4), "スキー", "Ski hire", "¥" + cost, "Lift & one run");
        sign(world, new BlockPos(HUT_EAST + 1, FLOOR + WALL - 1, midZ), Blocks.SPRUCE_WALL_SIGN.getDefaultState().with(Properties.HORIZONTAL_FACING, Direction.EAST), "", "Chinetsu", "Ski Lodge", "");
    }

    // ------------------------------------------------------------------ the chairlift

    /**
     * Towers in a straight line from the bottom station to the top, each tall enough that the cable clears the
     * snow and the trees between them; two cables, one up and one down; chairs coming back down empty.
     */
    static void chairlift(ServerWorld world, Vec3d bottom, Vec3d top, List<Vec3d> run) {
        Vec3d flat = new Vec3d(top.x - bottom.x, 0, top.z - bottom.z);
        double length = flat.length();
        Vec3d dir = flat.normalize(), side = new Vec3d(-dir.z, 0, dir.x);
        int spans = Math.max(1, (int) Math.ceil(length / TOWER_EVERY));
        double[] x = new double[spans + 1], z = new double[spans + 1], y = new double[spans + 1];
        for (int i = 0; i <= spans; i++) {
            Vec3d at = bottom.add(dir.multiply(length * i / spans));
            // Not on the run itself: a tower that would be is moved along the line.
            for (int tries = 0; tries < 6 && nearRun(at, run, 4); tries++) at = at.add(dir.multiply(i == spans ? -2 : 2));
            x[i] = at.x;
            z[i] = at.z;
            boolean station = i == 0 || i == spans;
            y[i] = ground(world, at.x, at.z, Heightmap.Type.MOTION_BLOCKING_NO_LEAVES) + (station ? STATION : TOWER);
        }
        // Lift any span that would drag through the snow or the treetops.
        for (int pass = 0; pass < 4; pass++) {
            for (int i = 0; i < spans; i++) {
                double worst = 0;
                for (double t = 0; t <= 1; t += 0.05) {
                    double px = x[i] + (x[i + 1] - x[i]) * t, pz = z[i] + (z[i + 1] - z[i]) * t, cable = y[i] + (y[i + 1] - y[i]) * t;
                    worst = Math.max(worst, ground(world, px, pz, Heightmap.Type.MOTION_BLOCKING) + CLEAR - cable);
                }
                if (worst > 0) {
                    if (i > 0) y[i] += worst;
                    if (i + 1 < spans) y[i + 1] += worst;
                    if (i == 0 && i + 1 == spans) y[i + 1] += worst;
                }
            }
        }
        List<Vec3d> up = new ArrayList<>();
        for (int i = 0; i <= spans; i++) {
            if (i == 0 || i == spans) station(world, new Vec3d(x[i], y[i], z[i]), dir, side, i == 0);
            else tower(world, new Vec3d(x[i], y[i], z[i]), side);
            up.add(new Vec3d(x[i], y[i], z[i]).add(side.multiply(CABLES_APART)));
        }
        for (int i = 0; i < spans; i++) {
            Vec3d a = new Vec3d(x[i], y[i], z[i]), b = new Vec3d(x[i + 1], y[i + 1], z[i + 1]);
            for (int s : new int[]{1, -1}) {
                Vec3d from = a.add(side.multiply(CABLES_APART * s)), to = b.add(side.multiply(CABLES_APART * s));
                Vec3d d = to.subtract(from);
                box(world, "cable:" + i + ":" + s, from, "minecraft:black_concrete", along(d), new Vector3f(0.07f, 0.07f, (float) d.length()), new Vector3f(0, 0, (float) d.length() / 2));
                // The chairs on the way down come back empty; the way up's left clear for yours.
                if (s > 0) continue;
                int chairs = (int) (d.length() / CHAIR_EVERY);
                for (int c = 1; c <= chairs; c++) chair(world, "chair:" + i + ":" + c, from.add(d.multiply(c / (chairs + 1.0))), dir.multiply(-1));
            }
        }
        // Your chair, waiting at the bottom.
        chair(world, "chair:waiting", up.get(0).subtract(dir.multiply(1.2)), dir);
        upLine = up;
        Kokuhaku.LOG.info("Chairlift: {} towers over {} blocks, from {} up to {}", spans - 1, (int) length, (int) y[0], (int) y[spans]);
    }

    private static boolean nearRun(Vec3d at, List<Vec3d> run, double reach) {
        for (Vec3d p : run) if ((p.x - at.x) * (p.x - at.x) + (p.z - at.z) * (p.z - at.z) < reach * reach) return true;
        return false;
    }

    /** A chair for two, hanging on its arm under the cable, facing the way it's going. */
    private static void chair(ServerWorld world, String key, Vec3d grip, Vec3d going) {
        Quaternionf turn = new Quaternionf().rotateY((float) Math.atan2(going.x, going.z));
        box(world, key + ":arm", grip, "minecraft:gray_concrete", turn, new Vector3f(0.09f, 1.6f, 0.09f), new Vector3f(0, -0.8f, -0.3f));
        box(world, key + ":back", grip, "minecraft:red_concrete", turn, new Vector3f(1.4f, 0.7f, 0.12f), new Vector3f(0, -1.85f, -0.3f));
        box(world, key + ":seat", grip, "minecraft:red_concrete", turn, new Vector3f(1.4f, 0.14f, 0.62f), new Vector3f(0, -2.2f, 0f));
        box(world, key + ":bar", grip, "minecraft:gray_concrete", turn, new Vector3f(1.4f, 0.06f, 0.06f), new Vector3f(0, -1.7f, 0.45f));
    }

    /** A steel tower: a post, a crossarm with a wheel at each end, and a lamp underneath. */
    private static void tower(ServerWorld world, Vec3d top, Vec3d side) {
        BlockPos foot = onTheSnow(world, top.x, top.z);
        int head = (int) Math.floor(top.y) - 1;
        for (int y = foot.getY(); y < head; y++) set(world, new BlockPos(foot.getX(), y, foot.getZ()), Blocks.POLISHED_BLACKSTONE_WALL.getDefaultState().with(Properties.UP, true));
        for (int s = -2; s <= 2; s++) {
            BlockPos arm = BlockPos.ofFloored(top.x + side.x * s, head, top.z + side.z * s);
            set(world, arm, Blocks.POLISHED_BLACKSTONE_SLAB.getDefaultState().with(SlabBlock.TYPE, SlabType.TOP));
            if (Math.abs(s) == 2) set(world, arm.down(), Blocks.LANTERN.getDefaultState().with(Properties.HANGING, true));
        }
    }

    /** A station: a deck to get on or off, posts, a roof over the big wheel, and a sign. */
    private static void station(ServerWorld world, Vec3d cable, Vec3d dir, Vec3d side, boolean bottom) {
        BlockPos middle = onTheSnow(world, cable.x, cable.z);
        int floor = middle.getY(), roof = (int) Math.floor(cable.y) + 1;
        for (int a = -3; a <= 3; a++) {
            for (int b = -3; b <= 3; b++) {
                BlockPos at = BlockPos.ofFloored(cable.x + dir.x * a + side.x * b, floor, cable.z + dir.z * a + side.z * b);
                set(world, at.down(), Blocks.SPRUCE_PLANKS.getDefaultState());
                for (int y = floor; y < roof; y++) {
                    boolean post = Math.abs(a) == 3 && Math.abs(b) == 3;
                    set(world, at.withY(y), post ? Blocks.SPRUCE_LOG.getDefaultState() : Blocks.AIR.getDefaultState());
                }
                set(world, at.withY(roof), Blocks.DARK_OAK_SLAB.getDefaultState().with(SlabBlock.TYPE, SlabType.BOTTOM));
                set(world, at.withY(roof + 1), Math.abs(a) < 3 && Math.abs(b) < 3 ? Blocks.SNOW.getDefaultState().with(SnowBlock.LAYERS, 2) : Blocks.AIR.getDefaultState());
            }
        }
        // The bull wheel the cable turns round, under the roof.
        for (int b = -1; b <= 1; b++) set(world, BlockPos.ofFloored(cable.x + side.x * b, roof - 1, cable.z + side.z * b), Blocks.POLISHED_BLACKSTONE_SLAB.getDefaultState().with(SlabBlock.TYPE, SlabType.TOP));
        BlockPos lamp = BlockPos.ofFloored(cable.x - dir.x * 2, roof - 1, cable.z - dir.z * 2);
        set(world, lamp, Blocks.LANTERN.getDefaultState().with(Properties.HANGING, true));
        BlockPos board = BlockPos.ofFloored(cable.x - dir.x * 3 - side.x * 4, floor, cable.z - dir.z * 3 - side.z * 4);
        if (bottom) {
            sign(world, board, Blocks.SPRUCE_SIGN.getDefaultState().with(Properties.ROTATION, facing(dir.multiply(-1))), "リフト", "Chairlift", "to the summit", "Hold the bar");
        } else {
            sign(world, board, Blocks.SPRUCE_SIGN.getDefaultState().with(Properties.ROTATION, facing(dir)), "山頂", "Mt. Chinetsu", "Summit", "Ski with care");
        }
    }

    // ------------------------------------------------------------------ the run

    /** Gates down the line at the turns, flags along both edges, a finish arch, and snow on the trees beside it all. */
    static void dress(ServerWorld world, List<Vec3d> way, double gateEvery) {
        if (way.size() < 4) return;
        double along = 0, nextGate = gateEvery / 2, nextFlag = MARKER_EVERY;
        int gates = 0, flags = 0, snowed = 0;
        for (int i = 1; i < way.size() - 1; i++) {
            Vec3d here = way.get(i), d = way.get(i + 1).subtract(way.get(i - 1));
            along += here.distanceTo(way.get(i - 1));
            Vec3d heading = new Vec3d(d.x, 0, d.z).normalize(), side = new Vec3d(-heading.z, 0, heading.x);
            boolean nearEnd = along > 0 && i > way.size() - 6;
            if (along >= nextGate && !nearEnd) {
                nextGate += gateEvery;
                Block banner = gates++ % 2 == 0 ? Blocks.RED_BANNER : Blocks.BLUE_BANNER;
                for (int s : new int[]{-1, 1}) {
                    BlockPos pole = onTheSnow(world, here.x + side.x * GATE_HALF * s, here.z + side.z * GATE_HALF * s);
                    set(world, pole, banner.getDefaultState().with(Properties.ROTATION, facing(heading.multiply(-1))));
                }
            }
            if (along >= nextFlag) {
                nextFlag += MARKER_EVERY;
                for (int s : new int[]{-1, 1}) {
                    BlockPos flag = onTheSnow(world, here.x + side.x * EDGE * s, here.z + side.z * EDGE * s);
                    if (!world.getBlockState(flag).isAir() && !world.getBlockState(flag).isOf(Blocks.SNOW)) continue;
                    set(world, flag, (flags % 2 == 0 ? Blocks.ORANGE_BANNER : Blocks.BLACK_BANNER).getDefaultState().with(Properties.ROTATION, facing(side.multiply(-s))));
                    flags++;
                }
                snowed += snowOnTrees(world, here, side);
            }
        }
        finish(world, way);
        Kokuhaku.LOG.info("Ski run dressed: {} gates, {} piste flags, {} snowy treetops, {} blocks long", gates, flags, snowed, (int) along);
    }

    /** Snow lying on the tops of the trees either side, where it would have settled. */
    private static int snowOnTrees(ServerWorld world, Vec3d here, Vec3d side) {
        int count = 0;
        for (double off = EDGE + 2; off <= TREE_SEARCH; off += 1.5) {
            for (int s : new int[]{-1, 1}) {
                for (int along = -6; along <= 6; along += 2) {
                    double x = here.x + side.x * off * s - side.z * along, z = here.z + side.z * off * s + side.x * along;
                    int top = ground(world, x, z, Heightmap.Type.MOTION_BLOCKING);
                    BlockPos at = BlockPos.ofFloored(x, top, z);
                    if (world.getBlockState(at.down()).getBlock() instanceof LeavesBlock && world.isAir(at)) {
                        set(world, at, Blocks.SNOW.getDefaultState().with(SnowBlock.LAYERS, 1 + Math.floorMod((int) (x * 7 + z * 3), 3)));
                        count++;
                    }
                }
            }
        }
        return count;
    }

    /** Two poles and a banner across the bottom of the run, where it ends. */
    private static void finish(ServerWorld world, List<Vec3d> way) {
        Vec3d end = way.get(way.size() - 1), before = way.get(Math.max(0, way.size() - 4));
        Vec3d heading = new Vec3d(end.x - before.x, 0, end.z - before.z).normalize(), side = new Vec3d(-heading.z, 0, heading.x);
        Vec3d at = end.subtract(heading.multiply(3));
        int top = 0;
        BlockPos[] poles = new BlockPos[2];
        for (int s = 0; s < 2; s++) {
            poles[s] = onTheSnow(world, at.x + side.x * 4 * (s * 2 - 1), at.z + side.z * 4 * (s * 2 - 1));
            top = Math.max(top, poles[s].getY() + 5);
        }
        for (BlockPos pole : poles) for (int y = pole.getY(); y < top; y++) set(world, pole.withY(y), Blocks.SPRUCE_FENCE.getDefaultState());
        for (int s = -4; s <= 4; s++) {
            BlockPos beam = BlockPos.ofFloored(at.x + side.x * s, top, at.z + side.z * s);
            set(world, beam, (Math.floorMod(s, 2) == 0 ? Blocks.RED_WOOL : Blocks.WHITE_WOOL).getDefaultState());
        }
        BlockPos board = BlockPos.ofFloored(at.x, top - 1, at.z);
        sign(world, board, Blocks.SPRUCE_HANGING_SIGN.getDefaultState().with(Properties.ROTATION, facing(heading.multiply(-1))).with(Properties.ATTACHED, false), "", "ゴール", "FINISH", "");
    }

    /** At the very top, where you push off: which way, and how hard it is. */
    static void startSign(ServerWorld world, List<Vec3d> way) {
        Vec3d start = way.get(0), next = way.get(Math.min(way.size() - 1, 3));
        Vec3d heading = new Vec3d(next.x - start.x, 0, next.z - start.z).normalize(), side = new Vec3d(-heading.z, 0, heading.x);
        BlockPos at = onTheSnow(world, start.x + side.x * 3.5, start.z + side.z * 3.5);
        sign(world, at, Blocks.SPRUCE_SIGN.getDefaultState().with(Properties.ROTATION, facing(heading.multiply(-1))), "上級コース", "Summit Course", "Expert only", "↓");
    }
}
