package com.kokuhaku.game;

import com.kokuhaku.Difficulty;
import com.kokuhaku.Kokuhaku;
import com.kokuhaku.block.SchoolBlocks;
import com.kokuhaku.block.StreetBlocks;
import com.kokuhaku.game.Roster.Student;
import com.kokuhaku.world.town.School;
import com.kokuhaku.world.town.Town;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.block.BlockState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.nbt.StringNbtReader;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.MutableText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * The town over the month, as the girls die. The morning after, there's police tape across her front door, and the
 * first flowers on the step; the tape comes down after a few days, and the flowers keep coming. Her face (well, her
 * name) goes up on the telephone poles near her house, by the station, and on the school's noticeboard by the gate:
 * a missing-person poster where she's only missing, an appeal for witnesses where she was found.
 *
 * Only a girl who was found gets the tape and the flowers: where the morning only says she's missing (HARD), there
 * are posters and nothing else, and where it only says she won't be coming to school (IMPOSSIBLE), there's just a
 * plain notice on the school's board, and nobody in town says anything at all.
 *
 * Nothing here is a block: it's all display entities, put up afresh once a day from the run's own record of who died
 * and when, so a Continue puts it all back as it was and nothing's ever left behind in the world.
 */
public final class Memorials {
    private static final String TAG = "kokuhaku_memorial";
    /** How many days the tape stays up after she's found, and the most flowers on one step. */
    private static final int TAPE_DAYS = 3, MOST_FLOWERS = 6;
    /** Posters for each of them: on the poles nearest her house, and on the ones nearest these places. */
    private static final int POLES_BY_HOME = 2;
    private static final String[] BUSY = {"station", "shops"};
    /** How often to look whether anything's changed, in ticks. */
    private static final int EVERY = 100;
    private static final String[] FLOWERS = {"minecraft:white_tulip", "minecraft:oxeye_daisy", "minecraft:lily_of_the_valley", "minecraft:azure_bluet", "minecraft:white_tulip", "minecraft:pink_tulip"};

    private static final Set<UUID> ours = new HashSet<>();
    private static final List<Entity> up = new ArrayList<>();
    private static final List<Entity> stray = new ArrayList<>();
    private static List<BlockPos> poles = null;
    private static int shownDay = -1, shownDead = -1;
    private static boolean hooked = false;

    private Memorials() {
    }

    static void clear() {
        up.clear();
        ours.clear();
        stray.clear();
        poles = null;
        shownDay = -1;
        shownDead = -1;
    }

    private static void hook() {
        if (hooked) return;
        hooked = true;
        // Anything of ours coming back with a saved chunk that isn't today's: taken down.
        ServerEntityEvents.ENTITY_LOAD.register((e, world) -> {
            if (e.getCommandTags().contains(TAG) && !ours.contains(e.getUuid())) stray.add(e);
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> clear());
    }

    /** Every tick of a run: once a day, or when someone's died, everything's put up again as it should be now. */
    static void tick(MinecraftServer server, RunState s, int ticks) {
        hook();
        if (!stray.isEmpty()) {
            for (Entity e : stray) if (!e.isRemoved()) e.discard();
            stray.clear();
        }
        if (ticks % EVERY != 0 || RunManager.town() == null || s.homes == null) return;
        if (s.day == shownDay && s.dead.size() == shownDead) return;
        shownDay = s.day;
        shownDead = s.dead.size();
        refresh(server.getOverworld(), s);
    }

    private static void refresh(ServerWorld world, RunState s) {
        long started = System.currentTimeMillis();
        takeDown(world);
        Town town = RunManager.town();
        Map<BlockPos, Integer> onPole = new HashMap<>();
        List<Integer> posted = new ArrayList<>();
        int tapes = 0, flowers = 0, posters = 0;
        for (int v : s.dead) {
            if (v < 0 || v >= s.homes.length || s.homes[v] < 0 || s.homes[v] >= town.homes.size()) continue;
            // Found the morning after: nothing's up the night it happened.
            int since = s.diedOn[v] > 0 ? s.day - s.diedOn[v] : TAPE_DAYS + 3;
            if (since < 1) continue;
            Town.Home home = town.homes.get(s.homes[v]);
            BlockPos door = RunManager.frontDoor(world, home);
            Direction out = door == null ? null : outward(world, home, door);
            Random r = new Random(s.seed ^ (v * 0x9E3779B97F4A7C15L));
            if (found(s) && door != null && out != null) {
                if (since <= TAPE_DAYS) tapes += tape(world, door, out, r);
                flowers += flowers(world, door, out, Math.min(MOST_FLOWERS, 1 + since), r);
            }
            posted.add(v);
            if (s.difficulty == Difficulty.IMPOSSIBLE) continue;
            Vec3d at = Vec3d.ofCenter(door != null ? door : town.graph.pos(home.inside()));
            for (BlockPos pole : nearestPoles(world, at, POLES_BY_HOME)) posters += poster(world, s, v, pole, onPole);
            for (String place : BUSY) {
                int node;
                try {
                    node = town.place(place);
                } catch (RuntimeException ex) {
                    continue;
                }
                if (node < 0) continue;
                for (BlockPos pole : nearestPoles(world, Vec3d.ofCenter(town.graph.pos(node)), 1)) posters += poster(world, s, v, pole, onPole);
            }
        }
        posters += board(world, s, posted);
        if (tapes + flowers + posters > 0 || !s.dead.isEmpty())
            Kokuhaku.LOG.info("Memorials on day {}: {} tapes, {} flowers, {} posters, in {} ms", s.day, tapes, flowers, posters, System.currentTimeMillis() - started);
    }

    /** Everything that was up, and anything of ours lying about from before. */
    private static void takeDown(ServerWorld world) {
        for (Entity e : up) if (!e.isRemoved()) e.discard();
        up.clear();
        ours.clear();
        List<Entity> old = new ArrayList<>();
        for (Entity e : world.iterateEntities()) if (e != null && e.getCommandTags().contains(TAG)) old.add(e);
        old.forEach(Entity::discard);
    }

    /** Which way's out of the house from its front door: towards the step under the sky. */
    private static Direction outward(ServerWorld world, Town.Home home, BlockPos door) {
        BlockPos step = Clues.doorstep(world, home);
        if (step != null && !step.equals(door)) {
            int dx = step.getX() - door.getX(), dz = step.getZ() - door.getZ();
            if (dx != 0 || dz != 0) return Math.abs(dx) >= Math.abs(dz) ? (dx > 0 ? Direction.EAST : Direction.WEST) : (dz > 0 ? Direction.SOUTH : Direction.NORTH);
        }
        for (Direction d : Direction.Type.HORIZONTAL) {
            BlockPos o = door.offset(d);
            if (world.getBlockState(o).isAir() && world.getBlockState(o.up()).isAir() && world.isSkyVisible(o)) return d;
        }
        return null;
    }

    // ------------------------------------------------------------------ the tape and the flowers

    private static final String TAPE_TEXT = " 立入禁止  KEEP OUT  立入禁止  KEEP OUT  立入禁止 ";

    /** Two strips across the front door, a little crooked, stuck to the frame either side. */
    private static int tape(ServerWorld world, BlockPos door, Direction out, Random r) {
        Vec3d face = Vec3d.ofBottomCenter(door).add(out.getOffsetX() * 0.57, 0, out.getOffsetZ() * 0.57);
        float yaw = out.asRotation();
        int n = 0;
        float[][] strips = {{0.78f, 9f + r.nextFloat() * 5f}, {1.38f, -(7f + r.nextFloat() * 6f)}};
        for (float[] strip : strips) {
            Vec3d at = face.add(0, strip[0], 0);
            MutableText text = Text.literal(TAPE_TEXT).formatted(Formatting.BOLD).styled(st -> st.withColor(0x141414));
            if (text(world, at, yaw, text, 0xFFF2C200, 0.36f, 400, strip[1], 0.5f)) n++;
        }
        return n;
    }

    /** Laid on the step and against the wall beside the door: white, mostly. More each day. */
    private static int flowers(ServerWorld world, BlockPos door, Direction out, int count, Random r) {
        Direction side = out.rotateYClockwise();
        BlockPos step = door.offset(out);
        int n = 0;
        for (int i = 0; i < count; i++) {
            // Either side of the step, tight in by the wall, so nobody walking in treads on them.
            double across = (i % 2 == 0 ? 0.62 : -0.62) + (r.nextDouble() - 0.5) * 0.25;
            double from = 0.12 + r.nextDouble() * 0.3;
            Vec3d at = Vec3d.ofBottomCenter(step).add(side.getOffsetX() * across, 0, side.getOffsetZ() * across)
                    .add(-out.getOffsetX() * (0.5 - from), 0, -out.getOffsetZ() * (0.5 - from));
            double y = floor(world, at, step.getY());
            String item = i == count - 1 && count >= 4 ? "minecraft:paper" : FLOWERS[r.nextInt(FLOWERS.length)];
            float yaw = out.asRotation() + 90 + (float) (r.nextGaussian() * 25);
            if (item(world, new Vec3d(at.x, y, at.z), item, item.endsWith("paper") ? 0.32f : 0.5f, yaw)) n++;
        }
        return n;
    }

    /** The top of whatever's solid at this spot, near the given height. */
    private static double floor(ServerWorld world, Vec3d at, int near) {
        for (int y = near + 1; y >= near - 2; y--) {
            BlockPos p = BlockPos.ofFloored(at.x, y, at.z);
            BlockState st = world.getBlockState(p);
            var shape = st.getCollisionShape(world, p);
            if (!shape.isEmpty() && world.getBlockState(p.up()).getCollisionShape(world, p.up()).isEmpty()) return y + shape.getMax(Direction.Axis.Y);
        }
        return near;
    }

    // ------------------------------------------------------------------ posters

    /** One sheet for her on this pole, on the side people walk past, above any already there. */
    private static int poster(ServerWorld world, RunState s, int v, BlockPos pole, Map<BlockPos, Integer> onPole) {
        int already = onPole.merge(pole, 1, Integer::sum) - 1;
        if (already >= 4) return 0;
        Direction facing = pavementSide(world, pole);
        // Two up one side, then two round the other.
        if (already >= 2) facing = facing.getOpposite();
        Vec3d at = Vec3d.ofBottomCenter(pole).add(facing.getOffsetX() * 0.2, 1.15 + (already % 2) * 0.62, facing.getOffsetZ() * 0.2);
        float tilt = (float) ((new Random(s.seed ^ v ^ pole.asLong()).nextDouble() - 0.5) * 6);
        return text(world, at, facing.asRotation(), sheet(s, v), 0xFFEDE8DA, 0.19f, 118, tilt, 0.45f) ? 1 : 0;
    }

    /** Whichever side of a pole there's a wall nearest: that's where the pavement is, and who walks it reads it. */
    private static Direction pavementSide(ServerWorld world, BlockPos pole) {
        Direction best = Direction.NORTH;
        int nearest = Integer.MAX_VALUE;
        for (Direction d : Direction.Type.HORIZONTAL) {
            for (int k = 1; k <= 6; k++) {
                BlockPos at = pole.offset(d, k).up();
                if (!world.getBlockState(at).isAir() && world.getBlockState(at).isOpaqueFullCube(world, at)) {
                    if (k < nearest) {
                        nearest = k;
                        best = d;
                    }
                    break;
                }
            }
        }
        return best;
    }

    /** Whether the town was told she was found: on EASY and MEDIUM. Harder, and nobody's sure what happened. */
    private static boolean found(RunState s) {
        return s.difficulty.ordinal() < Difficulty.HARD.ordinal();
    }

    /** The poster itself. */
    private static Text sheet(RunState s, int v) {
        Student who = Roster.get(v);
        int night = s.diedOn[v] > 0 ? s.diedOn[v] : Math.max(1, s.day - 1);
        MutableText t = Text.empty();
        if (s.difficulty == Difficulty.IMPOSSIBLE) {
            // Not missing, not found: just gone, in the school's own careful words.
            t.append(Text.literal("お知らせ\n").formatted(Formatting.BOLD).styled(st -> st.withColor(0x101010)));
            t.append(Text.literal("NOTICE\n\n").formatted(Formatting.BOLD).styled(st -> st.withColor(0x101010)));
            t.append(Text.literal(who.name() + ", Class " + who.homeroom().label() + ", will no longer be attending this school.\n\n").styled(st -> st.withColor(0x202020)));
            t.append(Text.literal("Any student with questions may speak to their homeroom teacher.").styled(st -> st.withColor(0x505050)));
        } else if (!found(s)) {
            t.append(Text.literal("行方不明\n").formatted(Formatting.BOLD).styled(st -> st.withColor(0xB0141E)));
            t.append(Text.literal("MISSING\n\n").formatted(Formatting.BOLD).styled(st -> st.withColor(0xB0141E)));
            t.append(Text.literal(who.name() + "\n").formatted(Formatting.BOLD).styled(st -> st.withColor(0x101010)));
            t.append(Text.literal("Class " + who.homeroom().label() + "\n").styled(st -> st.withColor(0x303030)));
            t.append(Text.literal("Not seen since the night of the " + ordinal(night) + ".\n\n").styled(st -> st.withColor(0x303030)));
            t.append(Text.literal("If you've seen " + (who.female() ? "her" : "him") + ", or seen anything at all, please call the police.").styled(st -> st.withColor(0x505050)));
        } else {
            t.append(Text.literal("情報提供のお願い\n").formatted(Formatting.BOLD).styled(st -> st.withColor(0xB0141E)));
            t.append(Text.literal("DID YOU SEE ANYTHING?\n\n").formatted(Formatting.BOLD).styled(st -> st.withColor(0x101010)));
            t.append(Text.literal(who.name() + ", Class " + who.homeroom().label() + ", was found at home on the morning of the " + ordinal(night + 1) + ".\n\n").styled(st -> st.withColor(0x202020)));
            t.append(Text.literal("Anyone who was nearby that night, please talk to the police. Anything at all.").styled(st -> st.withColor(0x505050)));
        }
        return t;
    }

    private static String ordinal(int n) {
        int mod100 = n % 100, mod10 = n % 10;
        String suffix = mod100 >= 11 && mod100 <= 13 ? "th" : mod10 == 1 ? "st" : mod10 == 2 ? "nd" : mod10 == 3 ? "rd" : "th";
        return n + suffix;
    }

    /** The glass-fronted board by the school gate: one sheet each, the newest last, as many as fit. */
    private static int board(ServerWorld world, RunState s, List<Integer> posted) {
        if (posted.isEmpty()) return 0;
        int x0 = Integer.MAX_VALUE, y0 = Integer.MAX_VALUE, z0 = Integer.MAX_VALUE, y1 = Integer.MIN_VALUE, z1 = Integer.MIN_VALUE;
        for (int x = School.GATE_X - 3; x <= School.GATE_X + 1; x++) {
            for (int z = School.GATE_NORTH - 10; z <= School.GATE_NORTH + 2; z++) {
                for (int y = 20; y <= 26; y++) {
                    if (!world.getBlockState(new BlockPos(x, y, z)).isOf(SchoolBlocks.OUTDOOR_BOARD)) continue;
                    x0 = Math.min(x0, x);
                    y0 = Math.min(y0, y);
                    y1 = Math.max(y1, y);
                    z0 = Math.min(z0, z);
                    z1 = Math.max(z1, z);
                }
            }
        }
        if (x0 == Integer.MAX_VALUE) return 0;
        // Its face is on the street side, the west, a little in front of the block's middle.
        double faceX = x0 + 0.5 - 0.2;
        List<Integer> show = posted.size() > 4 ? posted.subList(posted.size() - 4, posted.size()) : posted;
        int n = 0;
        for (int i = 0; i < show.size(); i++) {
            int col = i % 2, row = i / 2;
            double z = z0 + 0.5 + (z1 - z0) * (col == 0 ? 0.1 : 0.9);
            double y = y1 + 0.05 - (y1 - y0 + 1) * (row == 0 ? 0.48 : 0.95);
            float tilt = (float) ((new Random(s.seed ^ show.get(i)).nextDouble() - 0.5) * 4);
            if (text(world, new Vec3d(faceX, y, z), Direction.WEST.asRotation(), sheet(s, show.get(i)), 0xFFEDE8DA, 0.15f, 118, tilt, 0.4f)) n++;
        }
        return n;
    }

    /** The telephone poles: found once, by their feet, all over town. */
    private static List<BlockPos> poles(ServerWorld world) {
        if (poles != null) return poles;
        poles = new ArrayList<>();
        BlockPos.Mutable at = new BlockPos.Mutable();
        for (int x = Town.MIN_X; x <= Town.MAX_X; x++) {
            for (int z = Town.MIN_Z; z <= Town.MAX_Z; z++) {
                BlockState st = world.getBlockState(at.set(x, 22, z));
                if (st.isOf(StreetBlocks.UTILITY_POLE) && st.get(StreetBlocks.PART) == StreetBlocks.Part.BASE) poles.add(at.toImmutable());
            }
        }
        Kokuhaku.LOG.info("Memorials: {} telephone poles in town", poles.size());
        return poles;
    }

    private static List<BlockPos> nearestPoles(ServerWorld world, Vec3d to, int count) {
        return poles(world).stream().filter(p -> p.getSquaredDistance(to) < 60 * 60)
                .sorted(Comparator.comparingDouble(p -> p.getSquaredDistance(to))).limit(count).toList();
    }

    // ------------------------------------------------------------------ putting things up

    /** Words on a background, facing the way yaw says (0 faces south), turned in its own plane by tilt degrees. */
    private static boolean text(ServerWorld world, Vec3d at, float yaw, Text text, int argbBack, float scale, int lineWidth, float tilt, float viewRange) {
        Entity e = EntityType.TEXT_DISPLAY.create(world);
        if (e == null) return false;
        float half = (float) Math.toRadians(tilt) / 2;
        try {
            String json = Text.Serializer.toJson(text).replace("\\", "\\\\").replace("'", "\\'");
            e.readNbt(StringNbtReader.parse("{text:'" + json + "',alignment:\"center\",background:" + argbBack + ",line_width:" + lineWidth + ",view_range:" + viewRange
                    + "f,shadow:0b,see_through:0b,transformation:{left_rotation:[0f,0f," + MathHelper.sin(half) + "f," + MathHelper.cos(half)
                    + "f],right_rotation:[0f,0f,0f,1f],translation:[0f,0f,0f],scale:[" + scale + "f," + scale + "f," + scale + "f]}}"));
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException ex) {
            Kokuhaku.LOG.warn("Memorials: bad text display: {}", ex.getMessage());
            return false;
        }
        return put(world, e, at, yaw);
    }

    /** A thing lying flat on the ground. */
    private static boolean item(ServerWorld world, Vec3d at, String item, float size, float yaw) {
        Entity e = EntityType.ITEM_DISPLAY.create(world);
        if (e == null) return false;
        try {
            e.readNbt(StringNbtReader.parse("{item:{id:\"" + item + "\",Count:1b},item_display:\"fixed\",view_range:0.4f,transformation:{translation:[0f,0.02f,0f],left_rotation:[0.7071f,0f,0f,0.7071f]"
                    + ",right_rotation:[0f,0f,0f,1f],scale:[" + size + "f," + size + "f," + size + "f]}}"));
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException ex) {
            Kokuhaku.LOG.warn("Memorials: bad prop {}", item);
            return false;
        }
        return put(world, e, at, yaw);
    }

    private static boolean put(ServerWorld world, Entity e, Vec3d at, float yaw) {
        e.refreshPositionAndAngles(at.x, at.y, at.z, yaw, 0f);
        e.addCommandTag(TAG);
        ours.add(e.getUuid());
        if (!world.spawnEntity(e)) {
            ours.remove(e.getUuid());
            return false;
        }
        up.add(e);
        return true;
    }

    // ------------------------------------------------------------------ developer testing

    /**
     * Developer testing only (KOKUHAKU_STAGE=v2memorial): two of the girls dead, one last night and one three nights
     * ago, and a look at what the town's put up for them: the tape and flowers at the newest one's door, a pole near
     * her house, and the board by the school gate. On HARD there are only missing posters; on IMPOSSIBLE, only a notice on
     * the board.
     */
    static void dev(ServerPlayerEntity p, RunState s) {
        if (Talk.waiting(p)) Talk.choose(p, 0);
        if (s.day < 6) s.day = 10;
        List<Integer> alive = new ArrayList<>();
        for (int i : Roster.active(s.party.size())) if (!s.mystery().isYandere(i) && !s.dead.contains(i) && Roster.get(i).female()) alive.add(i);
        if (alive.size() < 2) {
            Kokuhaku.LOG.info("Memorials dev: not enough girls left");
            return;
        }
        int older = alive.get(0), newer = alive.get(1);
        s.dead.add(older);
        s.diedOn[older] = s.day - 3;
        s.dead.add(newer);
        s.diedOn[newer] = s.day - 1;
        s.minute = 10 * 60;
        s.markDirty();
        ServerWorld world = p.getServerWorld();
        world.setTimeOfDay(Schedule.worldTime(s.day, s.minute));
        RunManager.sendState(p, s);
        for (var e : world.getEntitiesByType(Kokuhaku.STUDENT, e -> e.getSkin() == older || e.getSkin() == newer)) e.discard();
        shownDay = -1;
        refresh(world, s);
        Town town = RunManager.town();
        Town.Home home = town.homes.get(s.homes[newer]);
        BlockPos door = RunManager.frontDoor(world, home);
        Direction out = door == null ? null : outward(world, home, door);
        Kokuhaku.LOG.info("Memorials dev: {} died three nights ago, {} last night; her door at {}", Roster.get(older).name(), Roster.get(newer).name(), door);
        if (door != null && out != null) {
            Vec3d stand = Vec3d.ofBottomCenter(door.offset(out, 4));
            RunManager.later(20, () -> {
                p.teleport(world, stand.x, stand.y, stand.z, out.getOpposite().asRotation(), 10f);
                Kokuhaku.LOG.info("Memorials dev: at her door");
            });
        }
        List<BlockPos> near = nearestPoles(world, door != null ? Vec3d.ofCenter(door) : Vec3d.ofCenter(town.graph.pos(home.inside())), 1);
        if (!near.isEmpty()) {
            BlockPos pole = near.get(0);
            Direction side = pavementSide(world, pole);
            Vec3d stand = Vec3d.ofBottomCenter(pole.offset(side, 2));
            RunManager.later(220, () -> {
                p.teleport(world, stand.x, stand.y, stand.z, side.getOpposite().asRotation(), 0f);
                Kokuhaku.LOG.info("Memorials dev: at a pole");
            });
        }
        RunManager.later(420, () -> {
            p.teleport(world, School.GATE_X - 4.5, 22, School.GATE_NORTH - 4.5, Direction.EAST.asRotation(), 5f);
            Kokuhaku.LOG.info("Memorials dev: at the school noticeboard");
        });
        RunManager.later(620, () -> Kokuhaku.LOG.info("Memorials dev: done"));
    }
}
