package com.kokuhaku.game;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.block.ModBlocks;
import com.kokuhaku.block.PhotosBlock;
import com.kokuhaku.entity.StudentEntity;
import com.kokuhaku.world.town.Town;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.CandleBlock;
import net.minecraft.block.LightBlock;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.Consumer;

/**
 * The month, as she sees it. At first it's sweet: a letter, chocolates, a charm with your name sewn on it, and
 * your pen goes missing. Then it isn't: she wants to know who that was, someone's warned off, there's a page in your
 * notes in nearly your handwriting, and she's watching from windows, from under an umbrella, from the school gate.
 * By the end she's past pretending: ninety-nine calls in one night, eight sheets of the same line, the shrine.
 *
 * Every one of these is something she does to you, never something you see her do, so none of it says who she is.
 * Each happens once a run at most, one a day at most, and kept in RunState.scenarios (offset clear of Scenarios'
 * own) so a Continue doesn't do it again.
 */
final class Keepsakes {
    private enum Keep {
        // Sweet.
        PEN(2, 6), LETTER(2, 8), CHOCOLATES(4, 10), CHARM(6, 12),
        // Possessive.
        WHO_WAS_SHE(9, 20), NOTICED(10, 18), WARNED(11, 20), HANDWRITING(11, 18), WINDOW(9, 22), UMBRELLA(7, 24), GATE(13, 26),
        // Past pretending.
        CALLS(20, 28), PAGES(20, 28), SHRINE(20, 28), MINE(22, 30), COUNTING(22, 29), PILLOW(18, 28);

        final int from, to;

        Keep(int from, int to) {
            this.from = from;
            this.to = to;
        }

        int id() {
            return OFFSET + ordinal();
        }
    }

    /** Clear of Scenarios' own numbers in RunState.scenarios. SHRINE_UP: the shrine's been built and should be there. */
    private static final int OFFSET = 100, SHRINE_UP = 199;
    private static final float CHANCE = 0.5f;
    private static final int MORNING = Schedule.HOMEROOM - 14, IN_CLASS = Schedule.PERIOD_START[2] + 12, AFTER = Schedule.AFTER_SCHOOL + 25,
            HOME_EVENING = Schedule.EVENING + 60, NIGHT_TEXT = Schedule.EVENING + 130, CALLS_AT = Schedule.WAKE + 3, WEEKEND = 10 * 60 + 20;
    /** How near the school (blocks from the entrance) counts as there, for the locker. */
    private static final double AT_SCHOOL = 70;
    private static final Random RANDOM = new Random();

    private static int lastDay = 0;
    /** The figure out there now, whichever she is: in a window, under an umbrella, at the gate. */
    private static StudentEntity figure;
    private static Keep figureKind;
    private static ServerPlayerEntity watched;
    private static int figureLeft, lookedFor, seenFor;
    private static boolean seen;
    private static BlockPos figureLight;
    /** The shrine: where it stands, what it's made of, and whether you've been to it. */
    private static final List<BlockPos> shrine = new ArrayList<>();
    private static Vec3d shrineAt;
    private static boolean shrineSeen;

    private Keepsakes() {
    }

    static void clear() {
        lastDay = 0;
        vanish();
        shrine.clear();
        shrineAt = null;
        shrineSeen = false;
    }

    private static boolean done(RunState s, Keep k) {
        return s.scenarios.contains(k.id());
    }

    private static void mark(RunState s, Keep k) {
        s.scenarios.add(k.id());
        lastDay = s.day;
        s.markDirty();
        Kokuhaku.LOG.info("Keepsake on day {}: {}", s.day, k);
    }

    private static boolean quiet(RunState s) {
        return s.devoted || Living.active(s) || Kept.on(s) || Festival.on(s) || s.day > Schedule.DAYS || RunManager.scenePlaying();
    }

    /** Developer testing only (DevProbe): the charm in your bag, if you're free for it. */
    static boolean devTry(ServerPlayerEntity p, RunState s) {
        if (!free(p)) return false;
        charm(p, s);
        return true;
    }

    static boolean free(ServerPlayerEntity p) {
        return !RunManager.inScene(p) && !Talk.waiting(p) && !LunchScene.active(p) && !Overnight.active(p) && !Knock.atTheDoor(p) && !WalkScene.active(p) && !RunManager.isGhost(p)
                // Nor in the middle of her other scares, the ones you're left free to move about in.
                && !InTheHouse.active(p) && !WindowFace.watching(p) && !Outage.hunting(p) && !Chase.active(p) && !NightTrail.active(p);
    }

    private static boolean atSchool(ServerPlayerEntity p) {
        Town town = RunManager.town();
        return town != null && p.getPos().distanceTo(Vec3d.ofCenter(town.graph.pos(town.place("foyer")))) < AT_SCHOOL;
    }

    private static boolean open(RunState s, Keep k) {
        return !done(s, k) && s.day >= k.from && s.day <= k.to;
    }

    // ------------------------------------------------------------------ each minute

    static void minute(MinecraftServer server, RunState s, List<ServerPlayerEntity> living) {
        if (living.isEmpty() || quiet(s)) return;
        ServerPlayerEntity p = living.get(0);
        if (s.scenarios.contains(SHRINE_UP) && shrineAt == null) buildShrine(p, s);
        if (lastDay == s.day || s.scenarioDay == s.day || !free(p)) return;
        int m = s.minute;
        boolean school = Schedule.isSchoolDay(s.day);
        List<Keep> could = new ArrayList<>();
        for (Keep k : Keep.values()) {
            if (!open(s, k)) continue;
            boolean fits = switch (k) {
                case PEN -> school && m == IN_CLASS;
                case LETTER, CHOCOLATES, NOTICED, PAGES -> school && m >= MORNING && m < Schedule.HOMEROOM && m % 3 == 0 && atSchool(p);
                case CHARM, HANDWRITING, COUNTING -> m >= HOME_EVENING && m < RunManager.curfewOf(s) - 20 && m % 10 == 0 && RunManager.isHomeNow(p, s);
                case WHO_WAS_SHE -> m == NIGHT_TEXT && Whispers.lastGirl() != null && !Romance.datingHer(s);
                case WARNED -> (school ? m == AFTER && atSchool(p) : m == WEEKEND) && warnable(s) >= 0;
                case SHRINE -> (school ? m == AFTER && atSchool(p) : m == WEEKEND);
                case CALLS -> m >= CALLS_AT && m < Schedule.HOMEROOM && m % 5 == 0 && !Romance.datingHer(s);
                case MINE -> m == NIGHT_TEXT && !Romance.datingHer(s);
                // These wait for you: they're set going below, or by where you are.
                default -> false;
            };
            if (fits) could.add(k);
        }
        if (could.isEmpty() || RANDOM.nextFloat() > CHANCE) return;
        Kokuhaku.LOG.info("Keepsakes could on day {} at {}: {}", s.day, m, could);
        play(could.get(RANDOM.nextInt(could.size())), p, s, living);
    }

    private static void play(Keep k, ServerPlayerEntity p, RunState s, List<ServerPlayerEntity> living) {
        mark(s, k);
        MinecraftServer server = p.server;
        switch (k) {
            case PEN -> {
                RunManager.tell(p, "", "Your pen's gone. You had it a minute ago. You were writing with it.");
                Shadow.saw(s, "She took your pen off your desk while you were looking at the board. She sleeps with it under her pillow.");
            }
            case LETTER -> letter(p, s, 0);
            case NOTICED -> letter(p, s, 1);
            case PAGES -> letter(p, s, 2);
            case CHOCOLATES -> chocolates(p, s);
            case CHARM -> charm(p, s);
            case WHO_WAS_SHE -> whoWasShe(server, s);
            case WARNED -> warned(p, s);
            case HANDWRITING -> handwriting(p, s, false);
            case COUNTING -> handwriting(p, s, true);
            case CALLS -> calls(p, s);
            case MINE -> mine(server, s);
            case SHRINE -> shrineNote(p, s);
            case PILLOW -> pillow(p, s);
            case WINDOW, UMBRELLA, GATE -> {
            }
        }
    }

    private static void note(RunState s, String line) {
        s.notes.add(line);
        s.markDirty();
    }

    // ------------------------------------------------------------------ letters

    private static final String[][] LETTERS = {
            {"A letter. Pale pink paper, folded small. \"I'm not brave enough to say this to your face, so I'm writing it down. I like you. I've liked you since the first morning. You don't have to do anything. I just wanted it to be somewhere outside my head.\""},
            {"Another letter. Two sheets this time, both sides, the writing getting smaller towards the bottom as if she ran out of room. \"I've been thinking about why you talk to other people. I think it's because you're kind. You're kind to everyone, and they take it, and they don't deserve it. I'm not jealous. I just think you should know that none of them think about you the way I do.\"",
                    "\"I know which way you walk home. I know you stop at the crossing even when it's green. I know you look up at the sky when you're nervous. I'm not writing this to frighten you. I'm writing it so you know someone's paying attention. Somebody should.\" It isn't signed. Where a name would go there's a small heart, gone over and over until the pen went through."},
            {"The envelope's heavy. Eight sheets, numbered. The writing starts neat. \"I've started counting. Not the days. Everything. How many times you blink in maths (I lost count). How many steps from your gate to the corner (forty-one). How many girls you've smiled at this week. I've written them down.\"",
                    "\"I want you to know I've been very patient. I've let you have your friends. I've let you walk home on your own. I've let you sleep. Do you know how hard it is to let you sleep? I stand there and I don't wake you, every night, and that's how you know I love you.\"",
                    "By the sixth sheet the writing's bigger, and it leans. \"You'll never leave me, will you? You can't. I've thought about it from every side and you can't. There's nowhere I won't be. I'm in your phone. I'm in your house. I'm in your handwriting. Have you noticed? I practised.\"",
                    "The last sheet is one line, over and over, to the bottom of the page and round the edges. \"you're mine you're mine you're mine you're mine you're mine you're mi\" It stops there. The pen's gone through the paper."}};
    private static final String[] KEPT = {
            "A letter in your shoe locker, day %d: \"I like you. I just wanted it to be somewhere outside my head.\"",
            "A second letter, day %d: \"None of them think about you the way I do.\" A heart instead of a name.",
            "Eight sheets in your shoe locker, day %d. The last one says the same thing all the way down."};
    private static final String[] PUT_BACK = {
            "You put it back. At the end of the day it's gone, and there's a pressed flower in its place.",
            "You drop it in the bin by the lockers. On your way out, it's back on your shoes. Smoothed flat.",
            "You put it back in the envelope. It doesn't go in as neatly as it came out. She'll know you read it."};

    private static void letter(ServerPlayerEntity p, RunState s, int which) {
        Shadow.saw(s, switch (which) {
            case 0 -> "She wrote you a letter. It took her eleven tries.";
            case 1 -> "She wrote you a longer letter. She wrote it in your street, under your window.";
            default -> "She wrote you eight sheets in one night, and didn't sleep, and came to school.";
        });
        pages(p, "Your shoe locker", LETTERS[which], 0,
                Talk.option("Keep it.", q -> {
                    note(s, String.format(KEPT[which], s.day));
                    s.longed(1);
                    RunManager.tell(q, "", "It's in your bag.");
                }),
                Talk.option(which == 2 ? "Put it away." : "Put it back.", q -> {
                    s.longed(-1);
                    RunManager.tell(q, "", PUT_BACK[which]);
                }));
    }

    /** A page at a time, then what to do with it. */
    private static void pages(ServerPlayerEntity p, String name, String[] pages, int at, Talk.Option... last) {
        if (at >= pages.length - 1) {
            Talk.say(p, name, pages[at], last);
            return;
        }
        Talk.say(p, name, pages[at], Talk.option("Read on.", q -> pages(q, name, pages, at + 1, last)));
    }

    // ------------------------------------------------------------------ sweet

    private static void chocolates(ServerPlayerEntity p, RunState s) {
        Shadow.saw(s, "She made the chocolates at three in the morning. She kept the ones that went wrong.");
        Talk.say(p, "Your shoe locker", "A box of homemade chocolates, each one a slightly lopsided heart. The card says: \"I made forty. These were the best ones. I ate the others so nobody else could.\"",
                Talk.option("Eat one.", q -> {
                    s.longed(1);
                    RunManager.tell(q, "", "Very sweet. Too sweet. Under the last one, in its paper case, there's a button. It's off your blazer. You check. So it is.");
                }),
                Talk.option("Leave them.", q -> {
                    s.longed(-1);
                    RunManager.tell(q, "", "The next morning the box is back in your locker. Empty, washed and dried.");
                }));
    }

    private static void charm(ServerPlayerEntity p, RunState s) {
        Shadow.saw(s, "She sewed the charm by torchlight. The name she unpicked was her own. Not yet, she thought.");
        Talk.say(p, "In your bag", "A little cloth charm you didn't put there, stitched by hand. Your name on the front in red thread. On the back there was another name. Someone's unpicked it so carefully that all that's left is a row of tiny holes.",
                Talk.option("Keep it.", q -> {
                    note(s, "A handmade charm. Your name on the front in red thread. On the back, another name, unpicked.");
                    s.longed(1);
                    RunManager.tell(q, "", "You keep it. It's warm, as if somebody's been holding it.");
                }),
                Talk.option("Throw it out.", q -> {
                    s.longed(-1);
                    RunManager.tell(q, "", "You put it in the bin outside. In the morning it's back in your bag, with a second row of stitches round your name.");
                }));
    }

    // ------------------------------------------------------------------ possessive

    private static void whoWasShe(MinecraftServer server, RunState s) {
        String name = Whispers.lastGirl();
        int minutes = 3 + RANDOM.nextInt(10);
        Shadow.saw(s, "She watched you talk to " + name + ". She timed it on her phone.");
        Phone.fromHer(server, s, "who was she", () -> RunManager.later(300, () -> Phone.fromHer(server, s, "You talked to " + name + " for " + minutes + " minutes. I timed it.",
                () -> RunManager.later(500, () -> Phone.fromHer(server, s, "I'm not angry. I only want to know what she said that I couldn't.")))));
    }

    /** Someone you've spent time with, any of them, her as likely as anyone. -1 if there's nobody. */
    private static int warnable(RunState s) {
        List<Integer> girls = warnables(s);
        return girls.isEmpty() ? -1 : girls.get(0);
    }

    private static List<Integer> warnables(RunState s) {
        List<Integer> girls = new ArrayList<>();
        for (int g : Roster.active(Math.max(1, s.party.size()))) {
            if (g < Roster.GIRLS && Roster.get(g).female() && s.daysWith[g] != 0 && !s.dead.contains(g) && !s.caught.contains(g) && g != s.livingWith) girls.add(g);
        }
        return girls;
    }

    private static final String[] WARNED_SAYS = {
            "Can I show you something? It was in my locker this morning.",
            "Have you got a minute? Not here. Someone left me this.",
            "I wasn't going to say anything. Then I thought you'd better see it."};

    private static void warned(ServerPlayerEntity p, RunState s) {
        List<Integer> girls = warnables(s);
        int g = girls.get(RANDOM.nextInt(girls.size()));
        Roster.Student who = Roster.get(g);
        String name = who.firstName();
        // She can be the one who shows you, like anyone. If she is, she wrote it to herself.
        if (s.mystery().isYandere(g)) Shadow.sawNamed(s, "The warning in " + name + "'s locker? She wrote it herself, and showed you, so you'd look somewhere else.");
        else Shadow.sawNamed(s, "She left a warning in " + name + "'s locker. She was only ever going to ask the once.");
        Talk.say(p, name, WARNED_SAYS[RANDOM.nextInt(WARNED_SAYS.length)] + " A note, in red pen: \"Stay away from what isn't yours. I'll only ask once.\" ...It's about you, isn't it?",
                Talk.option("I'm sorry.", q -> {
                    s.fondness[g] = Math.max(-5, s.fondness[g] - 1);
                    s.markDirty();
                    RunManager.tell(q, "", name + " folds it up very small and puts it away. She doesn't look at you again today.");
                }),
                Talk.option("Who'd write that?", q -> Talk.say(q, name, "I don't know. That's the bit I don't like.", Talk.leave("..."))));
    }

    private static void handwriting(ServerPlayerEntity p, RunState s, boolean counting) {
        int left = Math.max(1, Schedule.DAYS - s.day);
        String line = counting
                ? "Another page you didn't write. Down the margin, a box for every day you've been here, all but the last few crossed through. Under them, in nearly your hand: \"" + left + " to go. Then we never have to be apart.\""
                : "There's a page in your notes you don't remember writing. It's your handwriting. Very nearly: the g's are wrong. \"Day " + s.day + ". I think about her all the time now. I don't know why I ever looked at anyone else.\"";
        Shadow.saw(s, counting ? "She crossed the days off in your notes, one for each night she let you sleep." : "She sat at your desk and practised your handwriting until it was nearly right.");
        Talk.say(p, "Your notes", line,
                Talk.option("Tear it out.", q -> RunManager.tell(q, "", counting ? "You tear it out. Your hands aren't steady." : "You tear it out. The page behind it says the same thing.")),
                Talk.option("Leave it.", q -> {
                    note(s, counting ? "In your notes, in nearly your handwriting, day " + s.day + ": \"" + left + " to go.\""
                            : "In your notes, in nearly your handwriting, day " + s.day + ": \"I think about her all the time now.\"");
                    RunManager.tell(q, "", "You leave it. It's in your bag, with everything else.");
                }));
    }

    // ------------------------------------------------------------------ past pretending

    private static void calls(ServerPlayerEntity p, RunState s) {
        Phone.flood(s, 99);
        Shadow.saw(s, "She rang you ninety-nine times in one night. She only stopped so you wouldn't wake up tired.");
        RunManager.later(80, () -> RunManager.tell(p, "", "Your phone's warm. Ninety-nine missed calls. All the same number, all between two and four."));
    }

    private static void mine(MinecraftServer server, RunState s) {
        Shadow.saw(s, "She typed it out four times before she sent it. Then she took it back.");
        Phone.fromHer(server, s, "you'll never leave me, will you?", () -> RunManager.later(600, () ->
                Phone.fromHerTakenBack(server, s, "you're mine. you've always been mine. you were mine before you came here and you'll be mine after they've all", 160)));
    }

    private static void pillow(ServerPlayerEntity p, RunState s) {
        Town.Home home = Radio.homeOf(p);
        if (home != null) pinOverBed(p.getServerWorld(), home);
        Shadow.saw(s, "She made your bed while you were out. She lay in it first.");
        Talk.say(p, "Your bed", "Your bed's been made. Tight, the corners tucked in, the way they do it in hospitals. Pinned to the wall over the pillow there's a photograph of you asleep in it. It was taken last night.",
                Talk.option("Take it down.", q -> RunManager.tell(q, "", "You take it down. There's another one behind it. And another.")),
                Talk.option("Leave it.", q -> {
                    note(s, "Over your bed, day " + s.day + ": a photo of you asleep in it, from the night before.");
                    RunManager.tell(q, "", "You leave it. You sleep facing the wall.");
                }));
    }

    /** A photograph of you asleep, on the wall over your pillow. */
    private static void pinOverBed(ServerWorld world, Town.Home home) {
        BlockPos above = home.bedHead().up();
        for (int up = 0; up < 2; up++) {
            BlockPos at = above.up(up);
            if (!world.isAir(at)) continue;
            for (Direction side : Direction.Type.HORIZONTAL) {
                BlockPos wall = at.offset(side);
                if (!world.getBlockState(wall).isOpaqueFullCube(world, wall)) continue;
                world.setBlockState(at, ModBlocks.PHOTOS.getDefaultState().with(PhotosBlock.FACING, side.getOpposite()).with(PhotosBlock.KIND, 2));
                return;
            }
        }
    }

    // ------------------------------------------------------------------ the shrine

    private static void shrineNote(ServerPlayerEntity p, RunState s) {
        if (!buildShrine(p, s)) {
            // Nowhere to put it: as if it hadn't happened.
            s.scenarios.remove(Keep.SHRINE.id());
            lastDay = 0;
            return;
        }
        s.scenarios.add(SHRINE_UP);
        s.markDirty();
        Shadow.saw(s, "She built you a shrine behind the gym. She went and sat with it every lunchtime.");
        Talk.say(p, "Your shoe locker", "A note, folded into a heart. \"I made you something. Behind the gym. Come on your own.\"",
                Talk.option("Keep it.", q -> {
                    note(s, "A note, day " + s.day + ": \"I made you something. Behind the gym. Come on your own.\"");
                    RunManager.tell(q, "", "It's in your bag.");
                }),
                Talk.leave("Put it back."));
    }

    /** Against an outside wall of the gym: three wide, two high, with candles at the foot. False if there's nowhere. */
    private static boolean buildShrine(ServerPlayerEntity p, RunState s) {
        Town town = RunManager.town();
        if (town == null) return false;
        ServerWorld world = p.getServerWorld();
        BlockPos gym = town.graph.pos(town.place("gym"));
        for (BlockPos at : BlockPos.iterateOutwards(gym, 45, 4, 45)) {
            if (at.getManhattanDistance(gym) < 5) continue;
            for (Direction toWall : Direction.Type.HORIZONTAL) {
                Direction along = toWall.rotateYClockwise();
                if (!wallSpot(world, at, toWall) || !wallSpot(world, at.offset(along), toWall) || !wallSpot(world, at.offset(along.getOpposite()), toWall)) continue;
                build(world, at.toImmutable(), toWall, along, p.getGameProfile().getName());
                return true;
            }
        }
        Kokuhaku.LOG.info("Keepsakes: nowhere for the shrine");
        return false;
    }

    /** Outside, clear to stand in, with a solid wall at least three high right in front. */
    private static boolean wallSpot(ServerWorld world, BlockPos at, Direction toWall) {
        if (!RunManager.standable(world, at) || !world.isAir(at.up(2)) || !world.isSkyVisible(at.up())) return false;
        if (Town.isRoad(world, at.getX(), at.getZ(), 1)) return false;
        for (int up = 0; up < 3; up++) {
            BlockPos wall = at.offset(toWall).up(up);
            if (!world.getBlockState(wall).isSideSolidFullSquare(world, wall, toWall.getOpposite())) return false;
        }
        return true;
    }

    private static void build(ServerWorld world, BlockPos centre, Direction toWall, Direction along, String name) {
        shrine.clear();
        Direction out = toWall.getOpposite();
        int[] kinds = {1, 0, 1, 2, 3, 2};
        int i = 0;
        for (int side = -1; side <= 1; side++) {
            for (int up = 1; up <= 2; up++) {
                BlockPos at = centre.offset(along, side).up(up);
                if (side == 0 && up == 1) continue;
                put(world, at, ModBlocks.PHOTOS.getDefaultState().with(PhotosBlock.FACING, out).with(PhotosBlock.KIND, kinds[i++ % kinds.length]));
            }
        }
        // Your name, where her face would be if she were kneeling there.
        BlockPos sign = centre.up();
        put(world, sign, Blocks.SPRUCE_WALL_SIGN.getDefaultState().with(net.minecraft.block.WallSignBlock.FACING, out));
        if (world.getBlockEntity(sign) instanceof net.minecraft.block.entity.SignBlockEntity entity) {
            net.minecraft.block.entity.SignText text = new net.minecraft.block.entity.SignText().withColor(net.minecraft.util.DyeColor.RED);
            for (int l = 0; l < 4; l++) text = text.withMessage(l, net.minecraft.text.Text.literal(l == 3 ? "<3" : name));
            entity.setText(text, true);
            entity.setWaxed(true);
            entity.markDirty();
        }
        put(world, centre, Blocks.CANDLE.getDefaultState().with(CandleBlock.CANDLES, 4).with(CandleBlock.LIT, true));
        put(world, centre.offset(along), Blocks.RED_CANDLE.getDefaultState().with(CandleBlock.CANDLES, 2).with(CandleBlock.LIT, true));
        put(world, centre.offset(along.getOpposite()), Blocks.WHITE_CANDLE.getDefaultState().with(CandleBlock.CANDLES, 3).with(CandleBlock.LIT, true));
        BlockPos petals = centre.offset(out);
        if (world.isAir(petals) && !world.isAir(petals.down())) put(world, petals, Blocks.POTTED_RED_TULIP.getDefaultState());
        shrineAt = Vec3d.ofBottomCenter(centre).add(Vec3d.of(out.getVector()).multiply(1.5));
        shrineSeen = false;
        Kokuhaku.LOG.info("Keepsakes: the shrine is at {}", centre.toShortString());
    }

    private static void put(ServerWorld world, BlockPos at, BlockState state) {
        world.setBlockState(at, state);
        shrine.add(at.toImmutable());
    }

    private static void visitShrine(ServerPlayerEntity p, RunState s) {
        shrineSeen = true;
        RunManager.soundFor(p, SoundEvents.BLOCK_CANDLE_AMBIENT, shrineAt, 1f, 0.8f);
        Talk.say(p, "Behind the gym", "Someone's made a shrine against the wall. Candles, burnt down and lit again. Your pen. A hair tie you lost the first week. One of your socks, folded. And photographs, dozens, pinned edge to edge and strung together with red thread: you in class, you on the walk home, you asleep. In every one with another girl in it, someone's scratched out her eyes.",
                Talk.option("Take your things back.", q -> RunManager.tell(q, "", "You take the pen. The next time you look in your bag, it's gone again.")),
                Talk.option("Leave it all.", q -> {
                    note(s, "Behind the gym: a shrine to you. Your things, and photographs of you. The other girls' eyes scratched out.");
                    RunManager.tell(q, "", "You leave it. Behind you the candles are still burning. Somebody keeps them lit.");
                }));
    }

    // ------------------------------------------------------------------ watching

    /** Each tick: the figure, if there is one, and whether one should come. */
    static void tick(RunState s, List<ServerPlayerEntity> living, boolean playing, int ticks) {
        if (figure != null) {
            watch(s);
            return;
        }
        if (!playing || living.isEmpty() || quiet(s)) return;
        ServerPlayerEntity p = living.get(0);
        if (shrineAt != null && !shrineSeen && p.getPos().squaredDistanceTo(shrineAt) < 3.5 * 3.5 && free(p)) visitShrine(p, s);
        boolean came = ticks % 40 == 0 && cameHome(p);
        if (ticks % 40 != 0 || lastDay == s.day || !free(p) || Stalker.closeness(p) != 0 || Chase.active(p) || RunManager.hushed(p)) return;
        int m = s.minute, curfew = RunManager.curfewOf(s);
        boolean home = RunManager.isHomeNow(p, s);
        ServerWorld world = p.getServerWorld();
        boolean raining = world.isRaining() && world.isSkyVisible(p.getBlockPos().up());
        if (open(s, Keep.PILLOW) && home && m >= Schedule.AFTER_SCHOOL && m < curfew - 30 && came) {
            play(Keep.PILLOW, p, s, living);
            return;
        }
        if (RANDOM.nextInt(45) != 0) return;
        if (open(s, Keep.WINDOW) && home && m >= Schedule.EVENING + 15 && m < curfew - 20) window(p, s);
        else if (open(s, Keep.UMBRELLA) && !home && raining && m >= 7 * 60 && m < curfew - 20) umbrella(p, s);
        else if (open(s, Keep.GATE) && !home && m >= Schedule.EVENING + 10 && m < curfew - 15 && atSchool(p)) gate(p, s);
    }

    private static boolean wasHome = true;

    /** True on the first look in after being out: in your own room, not just the house. */
    private static boolean cameHome(ServerPlayerEntity p) {
        Town.Home room = Radio.homeOf(p);
        boolean in = room != null && room.contains(p.getPos());
        boolean came = in && !wasHome;
        wasHome = in;
        return came;
    }

    /** Whether there's a clear line from your eyes to there. Glass, of any kind, doesn't get in the way: you can see through a window. */
    /** Glass, or anything like it: you can see through it, you can't walk through it. */
    private static boolean seeThrough(ServerWorld world, BlockPos pos, BlockState state) {
        net.minecraft.block.Block block = state.getBlock();
        if (block instanceof net.minecraft.block.AbstractGlassBlock || block instanceof net.minecraft.block.PaneBlock) return true;
        if (block instanceof net.minecraft.block.LeavesBlock) return false;
        String id = net.minecraft.registry.Registries.BLOCK.getId(block).getPath();
        if (id.contains("glass") || id.contains("window") || id.contains("pane")) return true;
        return !state.isOpaque() && net.minecraft.block.Block.isShapeFullCube(state.getCollisionShape(world, pos));
    }

    private static boolean sees(ServerPlayerEntity p, Vec3d at) {
        ServerWorld world = p.getServerWorld();
        Vec3d from = p.getEyePos();
        double length = from.distanceTo(at);
        BlockPos last = null;
        for (double t = 0.3; t < length - 0.2; t += 0.2) {
            Vec3d point = from.lerp(at, t / length);
            BlockPos pos = BlockPos.ofFloored(point);
            if (pos.equals(last)) continue;
            last = pos;
            BlockState state = world.getBlockState(pos);
            if (state.isAir() || seeThrough(world, pos, state)) continue;
            if (state.isOpaqueFullCube(world, pos)) return false;
            var shape = state.getCollisionShape(world, pos);
            for (var box : shape.getBoundingBoxes()) if (box.offset(pos).expand(0.05).contains(point)) return false;
        }
        return true;
    }

    private static boolean lookingAt(ServerPlayerEntity p, Vec3d at, double dot) {
        Vec3d to = at.subtract(p.getEyePos()).normalize();
        return p.getRotationVec(1f).dotProduct(to) > dot && sees(p, at);
    }

    private static StudentEntity appear(ServerPlayerEntity p, RunState s, Vec3d at, Keep kind, int lasts) {
        ServerWorld world = p.getServerWorld();
        StudentEntity e = Kokuhaku.STUDENT.create(world);
        if (e == null) return null;
        float yaw = (float) (Math.toDegrees(Math.atan2(p.getZ() - at.z, p.getX() - at.x)) - 90);
        e.refreshPositionAndAngles(at.x, at.y, at.z, yaw, 0f);
        e.setBodyYaw(yaw);
        e.setHeadYaw(yaw);
        e.setSkin(s.freeYandere());
        e.setPeek(StudentEntity.SILHOUETTE);
        e.setAiDisabled(true);
        e.setInvulnerable(true);
        e.setSilent(true);
        world.spawnEntity(e);
        figure = e;
        figureKind = kind;
        watched = p;
        figureLeft = lasts;
        lookedFor = seenFor = 0;
        seen = false;
        mark(s, kind);
        Kokuhaku.LOG.info("Keepsakes: {} appears {} blocks away", kind, (int) at.distanceTo(p.getPos()));
        return e;
    }

    private static void vanish() {
        try {
            if (figure != null) figure.discard();
            if (figureLight != null && watched != null) {
                ServerWorld world = watched.getServerWorld();
                if (world.getBlockState(figureLight).isOf(Blocks.LIGHT)) world.setBlockState(figureLight, Blocks.AIR.getDefaultState());
            }
        } finally {
            figure = null;
            figureLight = null;
            watched = null;
        }
    }

    /** In a dark room across the street, facing your window, with a light on behind her so you'll see. */
    private static void window(ServerPlayerEntity p, RunState s) {
        ServerWorld world = p.getServerWorld();
        Town.Home room = Radio.homeOf(p);
        Vec3d eyes = p.getEyePos();
        // Sweep the view outwards; the first ray that goes through glass and finds a floor beyond it.
        Vec3d best = null;
        boolean bestInside = false;
        int rays = 0, glassy = 0;
        java.util.Map<String, Integer> stoppedBy = new java.util.TreeMap<>();
        int offset = RANDOM.nextInt(144);
        for (int k = 0; k < 144; k++) {
            // Round once at eye height and once lower, for windows set low in the wall.
            double yaw = Math.toRadians(((k + offset) % 72) * 5);
            Vec3d eye = ((k + offset) % 144) < 72 ? eyes : eyes.add(0, -0.7, 0);
            Vec3d dir = new Vec3d(Math.cos(yaw), 0, Math.sin(yaw));
            rays++;
            boolean glass = false;
            BlockPos last = null;
            for (double t = 1; t < 30; t += 0.25) {
                Vec3d point = eye.add(dir.multiply(t));
                BlockPos pos = BlockPos.ofFloored(point);
                if (pos.equals(last)) continue;
                last = pos;
                if (!world.isChunkLoaded(pos)) break;
                BlockState state = world.getBlockState(pos);
                if (seeThrough(world, pos, state)) { glass = true; continue; }
                if (!state.isAir() && state.isOpaqueFullCube(world, pos)) {
                    if (!glass) stoppedBy.merge(net.minecraft.registry.Registries.BLOCK.getId(state.getBlock()).getPath(), 1, Integer::sum);
                    break;
                }
                if (!glass || t < 8) continue;
                Vec3d feet = null;
                for (int down = 1; down <= 7 && feet == null; down++) {
                    BlockPos at = pos.down(down);
                    if (RunManager.standable(world, at)) feet = Vec3d.ofBottomCenter(at);
                }
                if (feet == null) continue;
                if (room != null && (room.contains(feet) || Interior.contains(room, feet))) continue;
                if (!sees(p, feet.add(0, 1.5, 0))) continue;
                boolean inside = !world.isSkyVisible(BlockPos.ofFloored(feet).up(2));
                if (best == null || (inside && !bestInside)) { best = feet; bestInside = inside; }
                glassy++;
                break;
            }
            if (best != null && bestInside) break;
        }
        if (best == null) {
            Kokuhaku.LOG.info("Keepsakes: no window for her ({} ways looked, {} through glass; stopped by {})", rays, glassy, stoppedBy);
            s.scenarios.remove(Keep.WINDOW.id());
            lastDay = 0;
            return;
        }
        Vec3d away = best.subtract(p.getPos()).multiply(1, 0, 1).normalize();
        BlockPos behind = BlockPos.ofFloored(best.add(away.multiply(1.2)).add(0, 1.2, 0));
        if (appear(p, s, best, Keep.WINDOW, 20 * 40) == null) return;
        if (world.isAir(behind)) {
            world.setBlockState(behind, Blocks.LIGHT.getDefaultState().with(LightBlock.LEVEL_15, 11));
            figureLight = behind.toImmutable();
        }
        Shadow.saw(s, bestInside
                ? "She stood in the dark house over the road with a lamp on behind her, so you'd see her in the window."
                : "She stood across the road in the dark, looking up at your window, until you looked back.");
        Kokuhaku.LOG.info("Keepsakes: someone {} {} blocks away", bestInside ? "in a window" : "across the road", (int) best.distanceTo(p.getPos()));
    }

    /** A long way behind you in the rain, under a black umbrella. She keeps the same distance. */
    private static void umbrella(ServerPlayerEntity p, RunState s) {
        Vec3d at = behind(p, 18, 26);
        if (at == null) {
            Kokuhaku.LOG.info("Keepsakes: nowhere behind you for the umbrella");
            return;
        }
        StudentEntity e = appear(p, s, at, Keep.UMBRELLA, 20 * 50);
        if (e != null) e.setDoing(StudentEntity.UNDER_UMBRELLA);
        Shadow.saw(s, "She followed you in the rain under a black umbrella. She never got any closer. She didn't need to.");
    }

    /** At the school gate after dark, facing out, as if waiting for someone to come back. */
    private static void gate(ServerPlayerEntity p, RunState s) {
        Town town = RunManager.town();
        ServerWorld world = p.getServerWorld();
        BlockPos foyer = town.graph.pos(town.place("foyer"));
        for (BlockPos at : BlockPos.iterateOutwards(foyer, 14, 2, 14)) {
            if (!RunManager.standable(world, at) || !world.isSkyVisible(at.up())) continue;
            Vec3d feet = Vec3d.ofBottomCenter(at);
            double d = feet.distanceTo(p.getPos());
            if (d < 12 || d > 45 || !sees(p, feet.add(0, 1.5, 0))) continue;
            appear(p, s, feet, Keep.GATE, 20 * 45);
            Shadow.saw(s, "She waited at the school gate after dark, in case you came back for something.");
            return;
        }
        Kokuhaku.LOG.info("Keepsakes: nowhere at the gate you could see");
    }

    /** Somewhere behind you, out in the open, that you could see if you turned round. */
    private static Vec3d behind(ServerPlayerEntity p, double near, double far) {
        ServerWorld world = p.getServerWorld();
        Vec3d back = p.getRotationVec(1f).multiply(-1, 0, -1).normalize();
        for (int i = 0; i < 40; i++) {
            double dist = near + RANDOM.nextDouble() * (far - near), spread = (RANDOM.nextDouble() - 0.5) * 0.8;
            Vec3d dir = new Vec3d(back.x * Math.cos(spread) - back.z * Math.sin(spread), 0, back.x * Math.sin(spread) + back.z * Math.cos(spread));
            Vec3d guess = p.getPos().add(dir.multiply(dist));
            for (int dy = -3; dy <= 3; dy++) {
                BlockPos at = BlockPos.ofFloored(guess.x, p.getY() + dy, guess.z);
                if (!world.isChunkLoaded(at) || !RunManager.standable(world, at) || !world.isSkyVisible(at.up())) continue;
                Vec3d feet = Vec3d.ofBottomCenter(at);
                if (sees(p, feet.add(0, 1.5, 0))) return feet;
            }
        }
        return null;
    }

    private static void watch(RunState s) {
        ServerPlayerEntity p = watched;
        if (p == null || p.isRemoved() || figure.isRemoved() || --figureLeft <= 0 || RunManager.inScene(p)) {
            vanish();
            return;
        }
        Vec3d eyes = figure.getPos().add(0, 1.5, 0);
        double d = figure.distanceTo(p);
        boolean looking = lookingAt(p, eyes, 0.985);
        if (looking) lookedFor++;
        else lookedFor = 0;
        if (lookedFor == 6 && !seen) {
            seen = true;
            RunManager.tell(p, "", switch (figureKind) {
                case WINDOW -> "There's someone across the street. Looking at your window.";
                case UMBRELLA -> "A black umbrella, a long way back. It's been there a while.";
                default -> "Someone at the school gate. It shut hours ago.";
            });
        }
        if (seen) seenFor++;
        // Always facing you.
        float yaw = (float) (Math.toDegrees(Math.atan2(p.getZ() - figure.getZ(), p.getX() - figure.getX())) - 90);
        figure.setYaw(yaw);
        figure.setBodyYaw(yaw);
        figure.setHeadYaw(yaw);
        switch (figureKind) {
            case WINDOW -> {
                // Looked at long enough, the light goes off, and so has she.
                if (seenFor > 70 && !looking || seenFor > 160) {
                    if (figureLight != null) RunManager.soundFor(p, SoundEvents.BLOCK_STONE_BUTTON_CLICK_OFF, Vec3d.ofCenter(figureLight), 0.5f, 0.9f);
                    vanish();
                }
            }
            case UMBRELLA -> {
                // Walks when you don't look, stops when you do, never closes the gap. Turn a corner and she's gone.
                if (!looking && d > 15 && figure.age % 2 == 0) step(p, 0.2);
                if (d > 40 || seen && !sees(p, eyes) && !sees(p, figure.getPos().add(0, 0.5, 0)) || !p.getWorld().isRaining()) vanish();
            }
            default -> {
                // Come too close, or look away once you've seen her, and the gate's empty.
                if (d < 10 || seenFor > 30 && !looking) vanish();
            }
        }
    }

    /** A step after you, along the ground. */
    private static void step(ServerPlayerEntity p, double length) {
        ServerWorld world = p.getServerWorld();
        Vec3d to = p.getPos().subtract(figure.getPos()).multiply(1, 0, 1).normalize().multiply(length);
        Vec3d next = figure.getPos().add(to);
        for (int dy : new int[]{0, 1, -1}) {
            BlockPos at = BlockPos.ofFloored(next.x, figure.getY() + dy, next.z);
            if (RunManager.standable(world, at)) {
                figure.setPosition(next.x, at.getY(), next.z);
                return;
            }
        }
    }

    // ------------------------------------------------------------------ developer testing

    /** Out in the open, some way from the school doors. */
    private static void devOutside(ServerPlayerEntity p, double from) {
        Town town = RunManager.town();
        BlockPos foyer = town.graph.pos(town.place("foyer"));
        for (BlockPos at : BlockPos.iterateOutwards(foyer, 40, 3, 40)) {
            Vec3d v = Vec3d.ofBottomCenter(at);
            if (v.distanceTo(Vec3d.ofBottomCenter(foyer)) > from && p.getServerWorld().isAir(at) && p.getServerWorld().isAir(at.up()) && RunManager.standable(p.getServerWorld(), at) && p.getServerWorld().isSkyVisible(at.up())) {
                p.teleport(p.getServerWorld(), v.x, v.y, v.z, 0f, 0f);
                return;
            }
        }
    }

    /**
     * Developer testing only (keep_nights): a day at a time from KOKUHAKU_DAY (default 21), each one an evening at home
     * (past seven, for the blackout) and then bed, so the end of the month goes by in a few minutes. step: 0 morning, 1 evening.
     */
    private static void devNights(ServerPlayerEntity p, RunState s, int step) {
        if (p.isRemoved() || s.status != RunState.Status.PLAYING) {
            Kokuhaku.LOG.info("NIGHTS dev: over on day {}, {}", s.day, s.status);
            return;
        }
        if (RunManager.inBedScene() || Talk.waiting(p)) {
            // Whatever's being asked, the first answer.
            if (Talk.waiting(p)) RunManager.later(60, () -> {
                if (Talk.waiting(p)) {
                    Kokuhaku.LOG.info("NIGHTS dev: answering the first of {} on day {}", Talk.answers(p), s.day);
                    Talk.choose(p, 0);
                }
            });
            RunManager.later(80, () -> devNights(p, s, step));
            return;
        }
        if (step == 0) {
            long students = p.getServerWorld().getEntitiesByClass(StudentEntity.class, p.getBoundingBox().expand(1000), e -> e.getSkin() < Roster.TOTAL).size();
            Kokuhaku.LOG.info("NIGHTS dev: day {} {}{}, dead {} of {}, students about {}, notes {}, shadow {}", s.day, Schedule.WEEKDAYS[Schedule.weekday(s.day)],
                    Schedule.isSnowDay(s.day) ? " (snow)" : "", s.dead.size(), Roster.active(Math.max(1, s.party.size())).size(), students, s.notes.size(), s.shadow.size());
            RunManager.devShot(p);
            s.minute = Schedule.EVENING + 50;
            RunManager.later(700, () -> devNights(p, s, 1));
        } else {
            s.minute = Math.max(s.minute, Schedule.AFTER_SCHOOL + 10);
            RunManager.goToSleep(p.server, s);
            RunManager.later(200, () -> devNights(p, s, 0));
        }
    }

    /** Developer testing only: KOKUHAKU_STAGE=keep_<name> sets up one of these (keep_fixation: the stares; keep_day: start on KOKUHAKU_DAY, default 9, and play on; keep_nights: see devNights). */
    static boolean dev(ServerPlayerEntity p, RunState s, String stage) {
        if (stage == null || !stage.startsWith("keep_")) return false;
        String what = stage.substring(5).toUpperCase();
        List<ServerPlayerEntity> living = List.of(p);
        Consumer<Integer> shot = t -> RunManager.later(t, () -> RunManager.devShot(p));
        if (what.equals("DAY")) {
            String day = System.getenv("KOKUHAKU_DAY");
            s.day = day == null ? 9 : Integer.parseInt(day.trim());
            RunManager.sendState(p, s);
            return true;
        }
        if (what.equals("NIGHTS")) {
            String day = System.getenv("KOKUHAKU_DAY");
            s.day = day == null ? 21 : Integer.parseInt(day.trim());
            s.chains = 99;
            RunManager.sendState(p, s);
            RunManager.later(300, () -> devNights(p, s, 0));
            return true;
        }
        if (what.equals("FIXATION")) {
            s.day = 25;
            s.minute = 16 * 60;
            p.teleport(p.getServerWorld(), -653.5, 22, -120.5, 0f, 8f);
            RunManager.later(160, () -> {
                List<StudentEntity> girls = new ArrayList<>(p.getServerWorld().getEntitiesByClass(StudentEntity.class, p.getBoundingBox().expand(400),
                        e -> e.getSkin() < Roster.GIRLS && Roster.get(e.getSkin()).female() && e.getPeek() == 0 && !e.isSittingDown()));
                girls = girls.subList(0, Math.min(5, girls.size()));
                Vec3d facing = Vec3d.fromPolar(0f, p.getYaw());
                Vec3d side = new Vec3d(-facing.z, 0, facing.x);
                for (int i = 0; i < girls.size(); i++) {
                    Vec3d at = p.getPos().add(facing.multiply(5.5)).add(side.multiply((i - (girls.size() - 1) / 2.0) * 1.6));
                    girls.get(i).placeAt("", at);
                }
                Fixation.devAll(s, p, girls);
            });
            for (int t = 220; t <= 400; t += 45) shot.accept(t);
            return true;
        }
        Keep k;
        try {
            k = Keep.valueOf(what);
        } catch (IllegalArgumentException e) {
            return false;
        }
        s.day = Math.max(k.from, Math.min(k.to, 22));
        RunManager.sendState(p, s);
        switch (k) {
            case WINDOW, PILLOW, CHARM, HANDWRITING, COUNTING -> {
                s.minute = Schedule.EVENING + 70;
                p.getServerWorld().setTimeOfDay(Schedule.worldTime(s.day, s.minute));
                RunManager.devGoHome(p, s);
                if (k == Keep.WINDOW) RunManager.later(40, () -> {
                    // Round the house until there's a window she can be seen through.
                    Town.Home home = Radio.homeOf(p);
                    BlockPos start = p.getBlockPos();
                    window(p, s);
                    int tries = 0;
                    for (BlockPos at : BlockPos.iterateOutwards(start, 12, 6, 12)) {
                        if (figure != null || home == null || tries >= 40) break;
                        Vec3d v = Vec3d.ofBottomCenter(at);
                        if (!RunManager.standable(p.getServerWorld(), at) || !Interior.contains(home, v) || RANDOM.nextInt(6) != 0) continue;
                        tries++;
                        p.teleport(p.getServerWorld(), v.x, v.y, v.z, p.getYaw(), 0f);
                        window(p, s);
                    }
                    if (figure != null) {
                        Vec3d f = figure.getPos();
                        float yaw = (float) (Math.toDegrees(Math.atan2(f.z - p.getZ(), f.x - p.getX())) - 90);
                        p.networkHandler.requestTeleport(p.getX(), p.getY(), p.getZ(), yaw, 0f);
                    }
                });
                else if (k == Keep.PILLOW) RunManager.later(40, () -> {
                    play(k, p, s, living);
                    Town.Home home = Radio.homeOf(p);
                    if (home != null) {
                        Vec3d bed = Vec3d.ofCenter(home.bedHead());
                        float yaw = (float) (Math.toDegrees(Math.atan2(bed.z - p.getZ(), bed.x - p.getX())) - 90);
                        p.networkHandler.requestTeleport(p.getX(), p.getY(), p.getZ(), yaw, 20f);
                    }
                });
                else RunManager.later(40, () -> play(k, p, s, living));
                shot.accept(90);
                shot.accept(150);
            }
            case UMBRELLA -> {
                Rain.devStorm();
                s.minute = 16 * 60;
                RunManager.later(20, () -> devOutside(p, 30));
                RunManager.later(60, () -> {
                    umbrella(p, s);
                    if (figure != null) {
                        Vec3d f = figure.getPos();
                        float yaw = (float) (Math.toDegrees(Math.atan2(f.z - p.getZ(), f.x - p.getX())) - 90);
                        p.networkHandler.requestTeleport(p.getX(), p.getY(), p.getZ(), yaw, 0f);
                    }
                });
                shot.accept(100);
            }
            case GATE -> {
                s.minute = Schedule.EVENING + 40;
                p.getServerWorld().setTimeOfDay(Schedule.worldTime(s.day, s.minute));
                RunManager.later(20, () -> devOutside(p, 22));
                RunManager.later(50, () -> {
                    // Trample the long grass round your feet, for the photograph.
                    for (BlockPos at : BlockPos.iterate(p.getBlockPos().add(-3, 0, -3), p.getBlockPos().add(3, 1, 3)))
                        if (p.getServerWorld().getBlockState(at).isReplaceable() && !p.getServerWorld().isAir(at)) p.getServerWorld().setBlockState(at, Blocks.AIR.getDefaultState());
                    gate(p, s);
                    if (figure != null) {
                        Vec3d f = figure.getPos();
                        float yaw = (float) (Math.toDegrees(Math.atan2(f.z - p.getZ(), f.x - p.getX())) - 90);
                        p.networkHandler.requestTeleport(p.getX(), p.getY(), p.getZ(), yaw, 0f);
                    }
                });
                shot.accept(100);
            }
            case SHRINE -> {
                RunManager.later(40, () -> {
                    play(k, p, s, living);
                    if (shrineAt != null) {
                        RunManager.later(60, () -> {
                            Talk.choose(p, 0);
                            // Stand back far enough to see it all, and not yet close enough to be asked about it.
                            BlockPos c = shrine.get(5).down();
                            Vec3d out = shrineAt.subtract(Vec3d.ofBottomCenter(c)).normalize();
                            Vec3d v = shrineAt.add(out.multiply(3.2));
                            Vec3d f = Vec3d.ofCenter(c.up());
                            float yaw = (float) (Math.toDegrees(Math.atan2(f.z - v.z, f.x - v.x)) - 90);
                            p.teleport(p.getServerWorld(), v.x, v.y, v.z, yaw, 22f);
                            p.networkHandler.requestTeleport(v.x, v.y, v.z, yaw, 22f);
                            RunManager.later(90, () -> p.networkHandler.requestTeleport(shrineAt.x, shrineAt.y, shrineAt.z, yaw, 30f));
                        });
                    }
                });
                shot.accept(70);
                shot.accept(150);
                shot.accept(260);
            }
            case CALLS, WHO_WAS_SHE, MINE -> {
                if (k == Keep.WHO_WAS_SHE) Whispers.talkedTo(s, Roster.active(1).get(0));
                RunManager.later(40, () -> play(k, p, s, living));
                RunManager.later(k == Keep.CALLS ? 120 : 1200, () -> Phone.open(p, false));
                shot.accept(k == Keep.CALLS ? 100 : 400);
                shot.accept(k == Keep.CALLS ? 160 : 1240);
                if (k == Keep.MINE) shot.accept(1450);
            }
            default -> {
                if (k == Keep.WARNED) for (int g : Roster.active(1)) if (g < Roster.GIRLS && Roster.get(g).female()) s.daysWith[g] |= 2;
                RunManager.later(40, () -> play(k, p, s, living));
                shot.accept(90);
                if (k == Keep.PAGES || k == Keep.NOTICED) {
                    for (int i = 0; i < 3; i++) {
                        int t = 140 + i * 60;
                        RunManager.later(t, () -> Talk.choose(p, 0));
                        shot.accept(t + 40);
                    }
                }
            }
        }
        return true;
    }
}
