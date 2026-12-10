package com.kokuhaku.game;

import com.kokuhaku.Difficulty;
import com.kokuhaku.Kokuhaku;
import com.kokuhaku.block.ClueBlock;
import com.kokuhaku.block.ClueBlock.Thing;
import com.kokuhaku.block.ModBlocks;
import com.kokuhaku.game.Roster.Student;
import com.kokuhaku.net.Net;
import com.kokuhaku.world.town.Town;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.block.BlockState;
import net.minecraft.block.DoorBlock;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Things lying where they shouldn't be. Each is a real object on the floor (block/ClueBlock), off the path a little,
 * against a wall or under something, near where she'd been: her club room, the shoe lockers, the library, the park,
 * the doorstep of your house, the front step of a girl who didn't see the morning. It catches the light when you're
 * near. The morning sometimes mentions it, the teacher sometimes does, people talk about it. Pick it up and it's in
 * the bag, for everyone in the party, with what it tells you said plainly.
 *
 * Everything here keeps to RunState.trail (what it says) and RunState.trailLook (what it looks like, where it is in
 * words, and the day the caretaker sweeps it up), so it comes back on Continue.
 */
public final class Clues {
    private static final Random RANDOM = new Random();
    /** Days her things lie about before the caretaker bins them, by difficulty. */
    private static final int[] LASTS = {12, 10, 8, 6};
    /** What's left on a dead girl's front step lasts till the police have been over it. */
    private static final int SCENE_LASTS = 3;
    /** The chance something's left on the step when a girl dies, by difficulty. */
    private static final float[] AT_SCENE = {1f, 1f, 0.6f, 0.35f};
    /** The chance a bit of overheard talk is about something lying about, when something is, by difficulty. */
    private static final float[] TALKED_ABOUT = {0.5f, 0.45f, 0.4f, 0.15f};
    /** How far from its place a thing can end up. */
    private static final int REACH = 4;

    private Clues() {
    }

    /** What a thing on the trail looks like, where it is in words, and the day it's swept up. Saved as one line. */
    record Look(Thing thing, int colour, Direction facing, int until, String where) {
        String save() {
            return thing.name() + "|" + colour + "|" + facing.getName() + "|" + until + "|" + where;
        }

        static Look load(String line) {
            try {
                String[] p = line.split("\\|", 5);
                Direction f = Direction.byName(p[2]);
                return new Look(Thing.valueOf(p[0]), Integer.parseInt(p[1]), f == null ? Direction.NORTH : f, Integer.parseInt(p[3]), p[4]);
            } catch (RuntimeException e) {
                return null;
            }
        }

        BlockState state() {
            return ModBlocks.CLUE.getDefaultState().with(ClueBlock.THING, thing).with(ClueBlock.COLOUR, MathHelper.clamp(colour, 0, 7)).with(ClueBlock.FACING, facing);
        }
    }

    // ------------------------------------------------------------------ laying things down

    /**
     * Lays something on the floor somewhere near {@code near} (a step or two off the path, against a wall where there
     * is one) for the party to find. {@code text} is what it tells you when picked up: say plainly which of her traits
     * it points to. {@code where} is where it is in words ("in the library", "by the shrine steps"), for the morning
     * and for gossip. {@code colour}: the hair colour (Traits.Hair order) for HAIR and CLIP, the homeroom for CUTTER,
     * the district for TICKET, the club for WRAPPER; 0 otherwise. Lasts {@code days} days. Returns where it went, or
     * null if there was no floor for it.
     */
    public static BlockPos place(ServerWorld world, RunState s, Thing thing, int colour, BlockPos near, String text, String where, int days) {
        Random r = new Random(s.seed ^ s.day * 4099L ^ near.asLong());
        BlockPos at = spot(world, s, near, REACH, r);
        if (at == null) {
            Kokuhaku.LOG.info("Clues: no floor for the {} near {}", thing.asString(), near.toShortString());
            return null;
        }
        Direction facing = Direction.Type.HORIZONTAL.random(net.minecraft.util.math.random.Random.create(r.nextLong()));
        Look look = new Look(thing, colour, facing, s.day + Math.max(1, days), where);
        world.setBlockState(at, look.state());
        s.trail.put(at, text);
        s.trailLook.put(at, look.save());
        RunManager.layTrail(at, text);
        s.markDirty();
        Kokuhaku.LOG.info("Clues: a {} {} at {}, till day {}", thing.asString(), where, at.toShortString(), look.until());
        return at;
    }

    /** The same, for anything that isn't one of the drops: from a scene, an event, somewhere out of town. Lasts as long as her drops do. */
    public static BlockPos place(MinecraftServer server, Thing thing, int colour, BlockPos near, String text, String where) {
        RunState s = RunManager.state(server);
        return place(server.getOverworld(), s, thing, colour, near, text, where, LASTS[s.difficulty.ordinal()]);
    }

    /** This morning's drop, if there is one: on the floor, and the line the morning says about it ("" if none). */
    static String morning(ServerWorld world, RunState s, Town town) {
        sweep(world, s);
        return lay(world, s, town);
    }

    private static String lay(ServerWorld world, RunState s, Town town) {
        Sleuthing.Drop drop = Sleuthing.todaysDrop(s, town);
        if (drop == null) return "";
        BlockPos near = drop.place().equals("home") ? doorstep(world, town.homes.get(s.homes[Roster.TOTAL])) : town.graph.pos(town.place(drop.place()));
        if (near == null) near = town.graph.pos(town.homes.get(s.homes[Roster.TOTAL]).inside());
        BlockPos at = place(world, s, drop.thing(), drop.colour(), near, drop.text(), drop.where(), LASTS[s.difficulty.ordinal()]);
        if (at == null) return "";
        Recap.dropped(s, drop);
        return drop.hint();
    }

    /** A girl died in the night: whoever did it waited on her step first, and left something there. */
    static void afterDeath(ServerWorld world, RunState s, Town town, int victim) {
        if (RANDOM.nextFloat() >= AT_SCENE[s.difficulty.ordinal()] || Living.active(s)) return;
        BlockPos step = doorstep(world, town.homes.get(s.homes[victim]));
        if (step == null) return;
        Student her = Roster.get(s.freeYandere());
        Mystery m = s.mystery();
        String name = Roster.get(victim).firstName();
        List<Traits.Phrased> options = new ArrayList<>(List.of(her.hair(), her.homeroom(), m.clubs[her.id()]));
        if (her.glasses() == Traits.Glasses.YES) options.add(her.glasses());
        // On Easy it's simply hers; harder, whichever she shares with the most girls still about.
        Traits.Phrased t = s.difficulty == Difficulty.EASY ? options.get(RANDOM.nextInt(options.size())) : m.trace(s, options, RANDOM);
        Thing thing;
        int colour = 0;
        String text;
        if (t instanceof Traits.Hair h) {
            thing = Thing.HAIR;
            colour = h.ordinal();
            String c = h.label().toLowerCase();
            text = "A " + c + " hair on " + name + "'s front step, where someone stood for a long time last night. Whoever was waiting there has " + c + " hair.";
        } else if (t instanceof Traits.Homeroom form) {
            thing = Thing.CUTTER;
            colour = form.ordinal();
            text = "A box cutter in the gutter outside " + name + "'s house, the blade still out. The tape on its handle says " + form.label()
                    + " in marker, the way every class labels its supplies. It came from " + form.label() + ".";
        } else if (t instanceof Traits.Club club) {
            thing = Thing.WRAPPER;
            colour = club.ordinal();
            String c = club.label().toLowerCase();
            text = "A bento cloth, folded small and dropped by " + name + "'s door. There's " + ("aeiou".indexOf(c.charAt(0)) >= 0 ? "an " : "a ") + c + " club sticker on the knot, the kind they give out at the club fair. Whoever dropped it is in the "
                    + c + " club.";
        } else {
            thing = Thing.LENS;
            text = "A lens from a pair of glasses on " + name + "'s front step, popped clean out of its frame. Someone stumbled here in the dark. Whoever it was wears glasses.";
        }
        place(world, s, thing, colour, step, text, "on " + name + "'s front step", SCENE_LASTS);
    }

    /** Whatever's been lying about too long: the caretaker's had it. */
    static void sweep(ServerWorld world, RunState s) {
        for (Map.Entry<BlockPos, String> e : new ArrayList<>(s.trailLook.entrySet())) {
            Look look = Look.load(e.getValue());
            if (look == null || look.until() > s.day) continue;
            BlockPos at = e.getKey();
            if (world.getBlockState(at).isOf(ModBlocks.CLUE)) world.removeBlock(at, false);
            s.trail.remove(at);
            s.trailLook.remove(at);
            RunManager.clearEvidence(at);
            Kokuhaku.LOG.info("Clues: the {} {} was swept up", look.thing().asString(), look.where());
            s.markDirty();
        }
    }

    /** On Continue: everything still lying where it was. Things from before there were things are stains, as they were. */
    static void restore(ServerWorld world, RunState s) {
        for (BlockPos at : s.trail.keySet()) {
            Look look = s.trailLook.containsKey(at) ? Look.load(s.trailLook.get(at)) : null;
            world.setBlockState(at, look != null ? look.state() : ModBlocks.EVIDENCE.getDefaultState());
        }
    }

    // ------------------------------------------------------------------ finding them

    /** Right-click on something lying about. False if it isn't one of these (an old save's stain is handled where it was). */
    static boolean pickUp(ServerPlayerEntity p, RunState s, BlockPos pos) {
        String saved = s.trailLook.get(pos);
        Look look = saved == null ? null : Look.load(saved);
        if (look == null || !s.trail.containsKey(pos)) return false;
        String text = s.trail.remove(pos);
        s.trailLook.remove(pos);
        RunManager.clearEvidence(pos);
        ServerWorld world = p.getServerWorld();
        world.removeBlock(pos, false);
        world.playSound(null, pos, SoundEvents.ITEM_BOOK_PAGE_TURN, SoundCategory.PLAYERS, 0.6f, 1.3f);
        s.notes.add(text);
        s.markDirty();
        Whispers.foundClue();
        Investigation.pickedUp(s, text);
        Kokuhaku.LOG.info("Clues: {} picked up the {} {}", p.getGameProfile().getName(), look.thing().asString(), look.where());
        Talk.say(p, title(look), text, Talk.leave("Keep it."));
        // Everyone's bag is the same bag.
        for (ServerPlayerEntity q : RunManager.alive(p.server)) {
            if (q != p && s.party.contains(q.getUuid())) RunManager.tell(q, "", p.getGameProfile().getName() + " found " + article(look) + " " + look.where() + ". It's in the bag.");
        }
        return true;
    }

    private static String title(Look look) {
        return switch (look.thing()) {
            case HAIR -> "A hair";
            case CLIP -> "A hair clip";
            case CUTTER -> "A box cutter";
            case BOOK -> "A library book";
            case TICKET -> switch (look.colour()) {
                case 0 -> "A bus ticket";
                case 1 -> "A receipt";
                case 2 -> "A train ticket";
                default -> "A fortune slip";
            };
            case LENS -> "A lens";
            case LENS_CASE -> "A contact lens case";
            case PHOTO -> "A photograph";
            case WRAPPER -> "A bento cloth";
        };
    }

    private static String article(Look look) {
        return title(look).substring(0, 1).toLowerCase() + title(look).substring(1);
    }

    // ------------------------------------------------------------------ word of it

    /** What people say about something lying about, now and then, instead of whatever else they'd have said. Null if nothing. */
    static String rumour(RunState s, Random r) {
        if (r.nextFloat() >= TALKED_ABOUT[s.difficulty.ordinal()]) return null;
        List<String> wheres = new ArrayList<>();
        for (String saved : s.trailLook.values()) {
            Look look = Look.load(saved);
            if (look != null) wheres.add(look.where().replace("outside your house", "outside the new kid's house"));
        }
        if (wheres.isEmpty()) return null;
        String where = wheres.get(r.nextInt(wheres.size()));
        String[] lines = {
                "...there's something lying %s. Nobody wants to be the one to pick it up...",
                "...did you see what's %s? I'm not touching it...",
                "...someone dropped something %s. It's been there since yesterday...",
                "...something was glinting %s. I thought it was a coin. It wasn't...",
        };
        return String.format(lines[r.nextInt(lines.length)], where);
    }

    /** What the teacher says about it at registration: on Easy and Medium anything lying about, on Hard only what'll be gone tomorrow. */
    static String notice(RunState s) {
        if (s.difficulty == Difficulty.IMPOSSIBLE) return null;
        for (String saved : s.trailLook.values()) {
            Look look = Look.load(saved);
            if (look == null) continue;
            boolean last = look.until() == s.day + 1;
            if (s.difficulty == Difficulty.HARD && !last) continue;
            String where = look.where().replace("outside your house", "on the pavement outside someone's house");
            return "The caretaker asks whoever's been leaving things " + where + " to pick them up." + (last ? " He's binning the lot tomorrow." : " He's not your mother.");
        }
        return null;
    }

    /** "in the art room" for a club. */
    static String inClubRoom(Traits.Club club) {
        return switch (club) {
            case ART -> "in the art room";
            case COOKING -> "in the home economics room";
            case DRAMA -> "on the gym stage";
            case KENDO -> "in the kendo hall";
            case LITERATURE -> "in the library";
            case MUSIC -> "in the music room";
            case PHOTOGRAPHY -> "in the darkroom";
            case TENNIS -> "by the tennis courts";
        };
    }

    // ------------------------------------------------------------------ where things go

    /** Just outside a home's front door, out in the open, or null if it hasn't got one. */
    static BlockPos doorstep(ServerWorld world, Town.Home home) {
        BlockPos door = RunManager.frontDoor(world, home);
        if (door == null) return null;
        // Out past the porch roof, if there is one: the first open-sky step on any side of the door.
        for (int k = 1; k <= 4; k++) {
            for (Direction d : Direction.Type.HORIZONTAL) {
                BlockPos out = door.offset(d, k);
                if (world.getBlockState(out).isAir() && world.isSkyVisible(out)) return out;
            }
        }
        // Failing that, the first step of the way out that's under the sky.
        Town town = RunManager.town();
        for (int node : town.graph.path(home.inside(), town.place("station"))) {
            BlockPos at = town.graph.pos(node);
            if (world.isSkyVisible(at)) return at;
        }
        return null;
    }

    /**
     * Somewhere near {@code near} a thing could lie and be seen: open floor with room above it, in plain sight of the
     * place, a step or two off the path (not where people walk), never in a doorway. Against a wall or under something
     * if it can be, the way things end up when they're kicked.
     */
    static BlockPos spot(ServerWorld world, RunState s, BlockPos near, int reach, Random r) {
        Town town = RunManager.town();
        List<BlockPos> best = new ArrayList<>();
        int bestScore = Integer.MIN_VALUE;
        // A place out in the open keeps its things out in the open: nothing ends up through someone's door.
        boolean outside = world.isSkyVisible(near);
        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -reach; dx <= reach; dx++) {
                for (int dz = -reach; dz <= reach; dz++) {
                    BlockPos p = near.add(dx, dy, dz);
                    double d = Math.sqrt(dx * dx + dz * dz);
                    // Indoors, on the same floor as the place: not up on a desk.
                    if (dy != 0 && !world.isSkyVisible(p) || outside && !world.isSkyVisible(p)) continue;
                    if (d > reach + 0.5 || !floor(world, p) || s.trail.containsKey(p) || s.evidence.containsKey(p)) continue;
                    if (!seen(world, near, p)) continue;
                    int score = 0;
                    if (town != null) {
                        BlockPos node = town.graph.pos(town.graph.nearest(Vec3d.ofBottomCenter(p)));
                        double off = Math.sqrt(node.getSquaredDistance(p));
                        if (off < 0.9) score -= 4; // underfoot
                        else if (off < 1.6) score += 1;
                    }
                    if (d >= 1.4 && d <= 3.2) score += 2;
                    int walls = 0;
                    for (Direction h : Direction.Type.HORIZONTAL) {
                        BlockPos side = p.offset(h);
                        if (world.getBlockState(side).isSideSolidFullSquare(world, side, h.getOpposite())) walls++;
                    }
                    if (walls == 1 || walls == 2) score += 2;
                    if (walls >= 3) score -= 2; // a pocket nobody would look in
                    if (score > bestScore) {
                        bestScore = score;
                        best.clear();
                    }
                    if (score == bestScore) best.add(p.toImmutable());
                }
            }
        }
        if (best.isEmpty()) return null;
        return best.get(r.nextInt(best.size()));
    }

    /** Empty, with room to see it, on something flat and solid, and nowhere near a door. */
    private static boolean floor(ServerWorld world, BlockPos p) {
        if (!world.getBlockState(p).isAir() || !world.getBlockState(p.up()).isAir()) return false;
        BlockPos below = p.down();
        if (!world.getBlockState(below).isSideSolidFullSquare(world, below, Direction.UP)) return false;
        for (Direction d : Direction.values()) {
            if (d == Direction.DOWN) continue;
            if (world.getBlockState(p.offset(d)).getBlock() instanceof DoorBlock) return false;
        }
        return true;
    }

    /** Nothing solid in the way between the place and the spot, at knee height. */
    private static boolean seen(ServerWorld world, BlockPos from, BlockPos to) {
        Vec3d a = Vec3d.ofCenter(from), b = Vec3d.ofCenter(to);
        int steps = (int) Math.ceil(a.distanceTo(b) * 4);
        BlockPos.Mutable m = new BlockPos.Mutable();
        for (int i = 1; i < steps; i++) {
            Vec3d v = a.lerp(b, i / (double) steps);
            m.set(v.x, v.y, v.z);
            if (m.equals(from) || m.equals(to)) continue;
            if (!world.getBlockState(m).getCollisionShape(world, m).isEmpty()) return false;
        }
        return true;
    }

    // ------------------------------------------------------------------ developer testing

    /**
     * Developer testing only (KOKUHAKU_STAGE=clues): lays every one of her drops and a front-step trace round the town
     * as the morning would, then walks you to each, takes a picture of it lying there, picks it up, and takes a
     * picture of what it says.
     */
    static void dev(ServerPlayerEntity p, RunState s) {
        ServerWorld world = p.getServerWorld();
        Town town = RunManager.town();
        List<BlockPos> laid = new ArrayList<>();
        int startDay = s.day;
        for (int d = 1; d <= Schedule.DAYS; d++) {
            s.day = d;
            int before = s.trail.size();
            String hint = lay(world, s, town);
            if (s.trail.size() > before) Kokuhaku.LOG.info("CLUES day {} hint \"{}\"", d, hint);
        }
        s.day = startDay;
        int victim = -1;
        for (int g = 0; g < Roster.girlsFor(Math.max(1, s.party.size())); g++) if (!s.mystery().isYandere(g)) victim = g;
        float[] was = AT_SCENE.clone();
        java.util.Arrays.fill(AT_SCENE, 1f);
        afterDeath(world, s, town, victim);
        System.arraycopy(was, 0, AT_SCENE, 0, was.length);
        laid.addAll(s.trailLook.keySet());
        Kokuhaku.LOG.info("CLUES laid {}: {}", laid.size(), laid);
        Kokuhaku.LOG.info("CLUES notice \"{}\" rumour \"{}\"", notice(s), rumour(s, new Random(1) {
            @Override
            public float nextFloat() {
                return 0f;
            }
        }));
        s.minute = 16 * 60;
        world.setTimeOfDay(Schedule.worldTime(s.day, s.minute));
        visit(p, s, laid, 0);
    }

    private static void visit(ServerPlayerEntity p, RunState s, List<BlockPos> laid, int i) {
        Talk.close(p);
        if (i >= laid.size()) {
            Kokuhaku.LOG.info("CLUES tour done; notes now {}", s.notes.size());
            return;
        }
        BlockPos at = laid.get(i);
        Kokuhaku.LOG.info("CLUES visit {} at {}: {}", i, at.toShortString(), s.trailLook.get(at));
        // First as you'd come on it, from across the room; then up close; then picked up.
        standBack(p, at, 6.5);
        RunManager.later(60, () -> ServerPlayNetworking.send(p, Net.SHOT, PacketByteBufs.empty()));
        RunManager.later(70, () -> standBack(p, at, 2.4));
        RunManager.later(130, () -> ServerPlayNetworking.send(p, Net.SHOT, PacketByteBufs.empty()));
        RunManager.later(140, () -> pickUp(p, s, at));
        RunManager.later(290, () -> ServerPlayNetworking.send(p, Net.SHOT, PacketByteBufs.empty()));
        RunManager.later(310, () -> visit(p, s, laid, i + 1));
    }

    /** Somewhere about this far off with floor and a clear view of it, looking down at it. */
    private static void standBack(ServerPlayerEntity p, BlockPos at, double far) {
        ServerWorld world = p.getServerWorld();
        Vec3d target = Vec3d.ofBottomCenter(at).add(0, 0.1, 0);
        Vec3d stand = null;
        for (double r = far; r >= 1.5 && stand == null; r -= 1) {
            for (int k = 0; k < 16 && stand == null; k++) {
                double a = k * Math.PI / 8;
                BlockPos b = BlockPos.ofFloored(at.getX() + 0.5 + Math.cos(a) * r, at.getY(), at.getZ() + 0.5 + Math.sin(a) * r);
                for (int dy = 1; dy >= -1 && stand == null; dy--) {
                    BlockPos c = b.up(dy);
                    if (!world.getBlockState(c).isAir() || !world.getBlockState(c.up()).isAir() || world.getBlockState(c.down()).isAir()) continue;
                    Vec3d eye = Vec3d.ofBottomCenter(c).add(0, p.getStandingEyeHeight(), 0);
                    var hit = world.raycast(new net.minecraft.world.RaycastContext(eye, target, net.minecraft.world.RaycastContext.ShapeType.OUTLINE, net.minecraft.world.RaycastContext.FluidHandling.NONE, p));
                    if (hit.getType() == net.minecraft.util.hit.HitResult.Type.MISS || hit.getBlockPos().equals(at)) stand = Vec3d.ofBottomCenter(c);
                }
            }
        }
        if (stand == null) return; // nowhere better: stay where the last view was
        Vec3d eye = stand.add(0, p.getStandingEyeHeight(), 0), look = target.subtract(eye);
        float yaw = (float) (MathHelper.atan2(look.z, look.x) * 180 / Math.PI) - 90f;
        float pitch = (float) (-MathHelper.atan2(look.y, Math.sqrt(look.x * look.x + look.z * look.z)) * 180 / Math.PI);
        p.teleport(world, stand.x, stand.y, stand.z, yaw, pitch);
    }
}
