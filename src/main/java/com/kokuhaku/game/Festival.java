package com.kokuhaku.game;

import com.kokuhaku.Difficulty;
import com.kokuhaku.Kokuhaku;
import com.kokuhaku.entity.StudentEntity;
import com.kokuhaku.game.Mystery.Clue;
import com.kokuhaku.game.Roster.Student;
import com.kokuhaku.world.town.Town;
import net.minecraft.entity.projectile.FireworkRocketEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtList;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * The School Festival, on the first Saturday. The whole school's on the sports
 * field, the stalls are out, and at seven there are fireworks. Who you watch
 * them with is the most important thing you'll do all month, because someone
 * is watching who you choose.
 */
public final class Festival {
    public static final int DAY = 6;
    static final int INVITE_TEXT = Schedule.EVENING + 60, LAST_TRAIN = 12 * 60;
    public static final int OPENS = 9 * 60, CLOSES = 20 * 60 + 30;
    static final int FIREWORKS = 19 * 60;
    /** The show: a rocket every so often, then the finale all at once. */
    private static final int ROCKETS = 70, ROCKET_EVERY = 10, FINALE = 14, REACH = 90, SAFE_NIGHTS = 3;
    private static final int MOST_CHOICES = 3, QUIET_TICKS = 110;
    private static final int TAKOYAKI = 300, FORTUNE = 200, PHOTO = 100;
    private static final String STRUGGLE = "Torn off in the struggle: ";
    private static final int[] COLOURS = {0xE0283C, 0xF4C430, 0x4FA8E8, 0xFFFFFF, 0xF080B0, 0x70E070, 0xFF8C1A, 0xB070F0};
    private static final Random RANDOM = new Random();
    // What the unknown number sends after the fireworks. The first is never sent: drawing it only after
    // someone else would clear her. Both branches draw from index 1 onwards.
    private static final String[] SAW_YOU = {
            "I saw you. She had her hand so close to yours.",
            "I saw you up there. You looked so happy.",
            "I was watching the whole time."};

    private static final Map<BlockPos, Integer> stalls = new HashMap<>();
    private static final Set<Integer> done = new HashSet<>();
    private static boolean chose = false;

    private Festival() {
    }

    static void clear() {
        stalls.clear();
        done.clear();
        chose = false;
        FestivalGrounds.clear();
        FestivalNight.clear();
    }

    private static String name(int kind) {
        return FestivalGrounds.KINDS.get(kind).name();
    }

    public static boolean on(RunState s) {
        return s.day == DAY;
    }

    /** She's happy, for now. */
    static boolean safeTonight(RunState s) {
        return s.day <= s.festivalSafeUntil;
    }

    /** Puts the matsuri out on the field: stalls, lanterns, the shrine path and the drum tower. */
    static void setUp(ServerWorld world, Town town) {
        BlockPos middle = town.graph.pos(town.place("field"));
        stalls.clear();
        FestivalGrounds.build(world, town, middle, stalls);
    }

    /** Packed away by morning, as if none of it happened. */
    static void packUp(ServerWorld world) {
        FestivalGrounds.takeDown(world);
        stalls.clear();
    }

    /** Each tick, while it's up: the dancing, the drum, and the people. */
    static void tick(MinecraftServer server, RunState s, Town town) {
        if (on(s)) FestivalNight.tick(server, s, town);
    }

    static boolean use(ServerPlayerEntity p, RunState s, BlockPos pos) {
        Integer kind = stalls.get(pos);
        if (kind == null) return false;
        if (s.minute < OPENS) {
            RunManager.tell(p, "", "They're still setting up.");
            return true;
        }
        if (s.minute >= CLOSES) {
            RunManager.tell(p, "", "The stall's shut. Someone's left the lantern on.");
            return true;
        }
        switch (kind) {
            case FestivalGrounds.TAKOYAKI -> Talk.say(p, name(0), "\"Hot takoyaki! ¥" + TAKOYAKI + " a box. Good for sharing, if you've got someone to share with.\"",
                    Talk.option("Buy a box, ¥" + TAKOYAKI + ".", q -> {
                        if (!pay(q, s, TAKOYAKI)) return;
                        s.gifts++;
                        s.markDirty();
                        RunManager.tell(q, "", "You've got something to give away. Talk to a girl.");
                    }),
                    Talk.leave("Not right now."));
            case FestivalGrounds.FORTUNES -> fortune(p, s);
            case FestivalGrounds.HAUNTED -> haunted(p, s);
            case FestivalGrounds.PHOTO -> photo(p, s);
            case FestivalGrounds.YAKISOBA -> snack(p, s, kind, 500, 520, 0, "\"Yakisoba! Extra sauce, extra ginger.\"",
                    "Out of a paper tray, standing up. There's a bit of red ginger you keep for last.");
            case FestivalGrounds.KAKIGORI -> snack(p, s, kind, 300, 60, 280, "\"Strawberry, melon or blue Hawaii. Nobody knows what blue tastes of.\"",
                    "You eat it too fast and your head aches. Your tongue's gone blue.");
            case FestivalGrounds.CANDY_APPLES -> snack(p, s, kind, 200, 160, 20, "Red glass apples on sticks, shining under the lanterns.",
                    "The sugar cracks like a window. It's sour underneath.");
            case FestivalGrounds.GOLDFISH -> game(p, s, kind, "A paper scoop, a bowl, and a pool full of goldfish going round and round.",
                    "The paper tears on the first one. The man gives you a fish in a bag anyway. When you look again the bag's empty and dry.");
            case FestivalGrounds.RING_TOSS -> game(p, s, kind, "Three rings. The prizes are on steps at the back, just too far away.",
                    "Two miss. The third drops round a little doll's neck and stays there. You don't remember the doll being on the steps.");
            case FestivalGrounds.SHOOTING -> game(p, s, kind, "A cork gun and five corks. Knock a prize off the shelf and it's yours.",
                    "You knock nothing off. The prize you were aiming at falls over on its own after you've put the gun down.");
            case FestivalGrounds.MASKS -> game(p, s, kind, "Plastic faces on a board: heroes, cats, a white fox with red eyes.",
                    "You buy the fox. \"Funny,\" says the woman. \"A girl bought the other one an hour ago. Said you'd want the pair.\"");
            default -> game(p, s, kind, "Little silk charms on a cloth: safe travel, exams, health, and love.",
                    "You pick one for exams. The girl at the stall swaps it for a love charm without asking, and smiles.");
        }
        return true;
    }

    /** Developer testing only: walks up to a stall, or stands with someone for the fireworks. */
    static void devUse(ServerPlayerEntity p, RunState s, int kind) {
        stalls.entrySet().stream().filter(e -> e.getValue() == kind).findFirst().ifPresent(e -> use(p, s, e.getKey()));
    }

    static BlockPos stallAt(int kind) {
        return stalls.entrySet().stream().filter(e -> e.getValue() == kind).map(Map.Entry::getKey).findFirst().orElse(null);
    }

    /** Developer testing only (KOKUHAKU_STAGE=matsuri): festival evening, a walk round with photographs, then the fireworks. */
    static void devTour(ServerPlayerEntity p, RunState s, Town town) {
        s.day = DAY;
        s.minute = Integer.parseInt(System.getenv().getOrDefault("KOKUHAKU_FEST_MINUTE", String.valueOf(18 * 60 + 30)));
        RunManager.sendState(p, s);
        ServerWorld world = p.getServerWorld();
        world.setTimeOfDay(Schedule.worldTime(s.day, s.minute));
        setUp(world, town);
        FestivalNight.minute(p.server, s, town);
        // Whatever woke you is over: you're already out.
        RunManager.later(2, () -> Talk.choose(p, 0));
        double[][] views = {
                {-502.0, 22, -56.0, 180, 4}, {-500.0, 34, -52.0, 180, 30}, {-504.5, 22, -73.5, 125, 8},
                {-502.0, 22, -76.0, -125, 6}, {-502.0, 22, -86.0, 180, -2}, {-509.5, 23, -49.5, -135, 6},
                {-488.5, 34, -28.5, 135, 26}, {-504.5, 22, -66.5, -60, 4}};
        int end = DevViews.tour(p, 20, views);
        RunManager.later(end, () -> {
            p.teleport(world, -504.5, 22, -59.5, -90f, -32f);
            devShow(world, town);
            Kokuhaku.LOG.info("Festival tour: {} festival folk about", FestivalNight.count(p));
        });
        for (int i = 1; i <= 4; i++) RunManager.later(end + 60 + i * 90, () -> DevViews.shot(p));
    }

    static void devWatch(ServerPlayerEntity p, RunState s, int girl) {
        watch(p, s, girl);
    }

    /** Something to eat or drink from a stall. */
    private static void snack(ServerPlayerEntity p, RunState s, int kind, int price, int food, int water, String pitch, String eaten) {
        Talk.say(p, name(kind), pitch, Talk.option("Buy one, ¥" + price + ".", q -> {
            if (!pay(q, s, price)) return;
            Body.eat(q, s, food, water);
            RunManager.tell(q, "", eaten);
        }), Talk.leave("Not right now."));
    }

    /** One go at a stall game. Nobody really wins these. */
    private static void game(ServerPlayerEntity p, RunState s, int kind, String pitch, String after) {
        int price = Integer.parseInt(FestivalGrounds.KINDS.get(kind).price().substring(1));
        Talk.say(p, name(kind), pitch, Talk.option("Have a go, ¥" + price + ".", q -> {
            if (pay(q, s, price)) Talk.say(q, name(kind), after, Talk.leave("..."));
        }), Talk.leave("Not right now."));
    }

    private static boolean pay(ServerPlayerEntity p, RunState s, int price) {
        if (s.yen >= price) {
            s.yen -= price;
            s.markDirty();
            Devotion.spent(p, s);
            return true;
        }
        RunManager.tell(p, "", "You can't afford that.");
        return false;
    }

    private static void fortune(ServerPlayerEntity p, RunState s) {
        if (!done.add(1)) {
            Talk.say(p, name(1), "\"One to a customer. The spirits don't repeat themselves.\"", Talk.leave("Okay."));
            return;
        }
        Talk.say(p, name(1), "A first-year in a paper hat holds out a box of folded slips. \"¥" + FORTUNE + ". They're scarily good this year. I don't write them.\"",
                Talk.option("Take one, ¥" + FORTUNE + ".", q -> {
                    if (!pay(q, s, FORTUNE)) {
                        done.remove(1);
                        return;
                    }
                    List<Integer> innocent = new ArrayList<>();
                    for (int g = 0; g < Roster.girlsFor(s.party.size()); g++) if (!s.mystery().isYandere(g) && !s.dead.contains(g) && !s.accused.contains(g)) innocent.add(g);
                    String name = Roster.get(innocent.get(RANDOM.nextInt(innocent.size()))).firstName();
                    s.notes.add("Festival fortune: \"It isn't " + name + ".\"");
                    s.markDirty();
                    RunManager.tell(q, "\"It isn't " + name + ".\"", "It's in your bag. You didn't ask it anything.");
                }),
                Talk.option("No, thanks.", q -> done.remove(1)));
    }

    private static void haunted(ServerPlayerEntity p, RunState s) {
        if (!done.add(2)) {
            RunManager.tell(p, "", "You're not going back in there.");
            return;
        }
        Talk.say(p, name(2), "Class 2-B built it out of desks and black curtains. Sheets, red paint, someone with a torch. It's for little kids, really.",
                Talk.option("Go in.", q -> {
                    Shadow.saw(s, "She took the place of the girl in the haunted house, and held your wrist in the dark.");
                    RunManager.sendBlack(q, RunManager.homeFor(q, s), 90, "A cold hand takes your wrist in the dark.\nIt isn't part of the show.");
                    s.notes.add(Grab.torn(s).replace(STRUGGLE, "Left in your hand: "));
                    s.markDirty();
                    Whispers.foundClue();
                    RunManager.later(100, () -> RunManager.tell(q, "", "\"Was anyone working the second room?\" \"What second room?\" You check your bag."));
                }),
                Talk.option("Not today.", q -> done.remove(2)));
    }

    private static void photo(ServerPlayerEntity p, RunState s) {
        if (!done.add(3)) {
            RunManager.tell(p, "", "You don't want another one.");
            return;
        }
        Talk.say(p, name(3), "\"¥" + PHOTO + " for a strip of four. Stand on the cross. Don't blink.\"",
                Talk.option("Pay ¥" + PHOTO + ".", q -> {
                    if (!pay(q, s, PHOTO)) {
                        done.remove(3);
                        return;
                    }
                    Student her = Roster.get(s.freeYandere());
                    Traits.Phrased seen = s.difficulty == Difficulty.EASY ? her.hair()
                            : s.mystery().trace(s, List.<Traits.Phrased>of(her.hair(), her.length()), RANDOM);
                    s.notes.add("Photo strip: you, alone, three times. In the fourth, someone's beside you, cropped at the shoulder. " + seen.phrase(Math.max(1, s.difficulty.ordinal())));
                    s.markDirty();
                    Shadow.saw(s, "She stepped into the last frame of your photo strip.");
                    RunManager.tell(q, "", "There were four shots. You only remember being alone for three.");
                }),
                Talk.option("Maybe later.", q -> done.remove(3)));
    }

    /** One shell: mostly the big round chrysanthemums, some stars and bursts, fading to another colour as they fall. */
    private static ItemStack rocket(boolean big) {
        ItemStack stack = new ItemStack(Items.FIREWORK_ROCKET);
        NbtCompound fireworks = stack.getOrCreateSubNbt("Fireworks");
        fireworks.putByte("Flight", (byte) (big ? 3 : 2));
        NbtList bursts = new NbtList();
        int[] types = {1, 1, 1, 0, 2, 4};
        for (int i = 0; i < (big ? 2 : 1); i++) {
            NbtCompound burst = new NbtCompound();
            burst.putByte("Type", (byte) types[RANDOM.nextInt(types.length)]);
            int colour = COLOURS[RANDOM.nextInt(COLOURS.length)];
            burst.putIntArray("Colors", new int[]{colour, colour, COLOURS[RANDOM.nextInt(COLOURS.length)]});
            burst.putIntArray("FadeColors", new int[]{COLOURS[RANDOM.nextInt(COLOURS.length)]});
            burst.putByte("Trail", (byte) 1);
            burst.putByte("Flicker", (byte) (RANDOM.nextInt(3) == 0 ? 1 : 0));
            bursts.add(burst);
        }
        fireworks.put("Explosions", bursts);
        return stack;
    }

    /** Off the bank east of the field, where the train comes in, out over everyone's heads. */
    private static void launch(ServerWorld world, Town town, boolean big) {
        BlockPos middle = town.graph.pos(town.place("field"));
        int x = middle.getX() + 22 + RANDOM.nextInt(16), z = middle.getZ() - 24 + RANDOM.nextInt(48);
        int y = world.getTopY(net.minecraft.world.Heightmap.Type.MOTION_BLOCKING, x, z);
        world.spawnEntity(new FireworkRocketEntity(world, x + 0.5, Math.max(middle.getY(), y) + 1, z + 0.5, rocket(big)));
    }

    /** Developer testing only: the show, without any of the rest. */
    static void devShow(ServerWorld world, Town town) {
        show(world, town);
    }

    private static void show(ServerWorld world, Town town) {
        for (int i = 0; i < ROCKETS; i++) {
            // In twos now and then, the way a real show breathes.
            boolean pair = i % 7 == 3;
            RunManager.later(i * ROCKET_EVERY, () -> {
                launch(world, town, false);
                if (pair) launch(world, town, true);
            });
        }
        for (int i = 0; i < FINALE; i++) RunManager.later(ROCKETS * ROCKET_EVERY + i * 3, () -> launch(world, town, true));
    }

    /** Checked each game minute. */
    static void minute(MinecraftServer server, RunState s, List<ServerPlayerEntity> living, Town town) {
        if (on(s)) FestivalNight.minute(server, s, town);
        if (!on(s) || s.minute != FIREWORKS || chose) return;
        chose = true;
        show(server.getOverworld(), town);
        Kokuhaku.LOG.info("Fireworks");
        BlockPos middle = town.graph.pos(town.place("field"));
        boolean anyFar = false, anyNear = false;
        for (ServerPlayerEntity p : living) {
            if (p.getBlockPos().getManhattanDistance(middle) > REACH) {
                RunManager.tell(p, "", "Far off over the school, the sky starts to flash.");
                anyFar = true;
                continue;
            }
            anyNear = true;
            RunManager.tell(p, "Fireworks", "Everyone's looking at the sky. Almost everyone.");
            pickPartner(p, s);
        }
        // The phone's shared, so she says it once, and only if nobody came.
        if (anyFar && !anyNear) Phone.fromHer(server, s, "You didn't come. I saved you a place.");
    }

    private static void pickPartner(ServerPlayerEntity p, RunState s) {
        if (Living.active(s)) {
            watch(p, s, s.livingWith);
            return;
        }
        List<Integer> girls = new ArrayList<>();
        if (s.dating >= 0 && !s.dead.contains(s.dating) && !s.caught.contains(s.dating)) girls.add(s.dating);
        List<Integer> others = new ArrayList<>();
        for (int g = 0; g < Roster.girlsFor(s.party.size()); g++) if (g != s.dating && !s.dead.contains(g) && !s.caught.contains(g) && s.fondness[g] >= 0) others.add(g);
        others.sort(Comparator.comparingInt((Integer g) -> -s.fondness[g]).thenComparingLong(g -> s.seed * 31 + g));
        for (int g : others) if (girls.size() < MOST_CHOICES) girls.add(g);
        List<Talk.Option> options = new ArrayList<>();
        for (int g : girls) options.add(Talk.option("Watch with " + Roster.get(g).firstName() + ".", q -> watch(q, s, g)));
        options.add(Talk.option("Watch alone.", q -> watch(q, s, -1)));
        Talk.say(p, "The field", "The first rocket goes up. People are pairing off, and three or four faces turn your way. Who do you stand next to?", options.toArray(new Talk.Option[0]));
    }

    /** Beside her on the grass, or nobody, with the sky going off. */
    private static void watch(ServerPlayerEntity p, RunState s, int girl) {
        Town town = RunManager.town();
        RunManager.setBusy(p, true);
        Vec3d spot = Vec3d.ofBottomCenter(town.graph.pos(town.place("field")));
        StudentEntity her = girl < 0 ? null : RunManager.studentsOf(p.server).stream().filter(e -> e.getSkin() == girl).findFirst().orElse(null);
        if (her != null) {
            her.getNavigation().stop();
            her.setAiDisabled(true);
            her.placeAt("", spot.add(0, 0, 1.2));
            her.setBodyYaw(-90f);
            her.setHeadYaw(-90f);
        }
        p.teleport(p.getServerWorld(), spot.x, spot.y, spot.z, -90f, -42f);
        int speaker = her == null ? -1 : her.getId();
        // Nobody says anything for a while. There's the sky to look at.
        RunManager.later(QUIET_TICKS, () -> {
            if (girl < 0) {
                alone(p, s);
            } else if (s.mystery().isYandere(girl) && !s.caught.contains(girl)) {
                withHer(p, s, girl, speaker);
            } else {
                withSomeoneElse(p, s, girl, speaker);
            }
            if (her != null) her.setAiDisabled(false);
            RunManager.setBusy(p, false);
        });
    }

    /** She can't believe it. It's the safest you'll be all month. */
    private static void withHer(ServerPlayerEntity p, RunState s, int girl, int speaker) {
        Student who = Roster.get(girl);
        s.fondness[girl] = Math.min(5, s.fondness[girl] + 3);
        s.festivalSafeUntil = s.day + SAFE_NIGHTS - 1;
        s.markDirty();
        // Only for the bot: the log is one click away in the launcher, and this line would give her away.
        if (System.getenv("KOKUHAKU_BOT") != null) Kokuhaku.LOG.info("Fireworks with her: safe until day {}", s.festivalSafeUntil);
        Shadow.saw(s, "You chose her for the fireworks. She kept the ticket stub, and left you alone for three nights.");
        Talk.say(p, who.firstName(), "You picked me. Out of everyone. ...I'm going to remember this for the rest of your life.", speaker, Talk.leave("..."));
        // She texts too. She was watching, just from closer.
        RunManager.later(600, () -> Phone.fromHer(p.server, s, SAW_YOU[1 + RANDOM.nextInt(SAW_YOU.length - 1)]));
    }

    /** She's scared, and she tells you what she saw. Somebody else saw you ask. */
    private static void withSomeoneElse(ServerPlayerEntity p, RunState s, int girl, int speaker) {
        Student who = Roster.get(girl);
        s.fondness[girl] = Math.min(5, s.fondness[girl] + 2);
        // She was on the roof. It doesn't show on her.
        s.longed(-2);
        if (s.difficulty.ordinal() >= Difficulty.HARD.ordinal()) s.livingVictim = girl;
        // Only what she could know by now: nothing about a night that hasn't happened yet.
        Clue held = s.mystery().clues.stream().filter(c -> c.witness() == who.id() && c.day() <= s.day && !s.found.contains(c.id()) && !s.burned.contains(c.id())).findFirst().orElse(null);
        // Some of them are just as thrilled to be asked.
        String line = RANDOM.nextInt(3) == 0
                ? "You picked me. Out of everyone. ...I'm going to remember this for the rest of my life."
                : "Thanks for asking me. Honestly. I didn't want to be on my own tonight.";
        if (held != null) {
            Clue first = s.mystery().clues.stream().filter(c -> c.witness() == who.id()).findFirst().orElse(null);
            if (first == held) {
                // Her first: the same as telling you anywhere else, the bag and the board and all.
                RunManager.tellClueFound(p, s, who);
            } else {
                s.found.add(held.id());
                Whispers.foundClue();
                RunManager.tell(p, "", "Clue added to your bag");
            }
            if (s.found.contains(held.id())) line += " There's something I've been wanting to tell someone. " + Dialogue.reveal(held);
        }
        s.markDirty();
        Shadow.saw(s, "You stood next to " + who.firstName() + " for the fireworks. She watched you the whole time, from the top of the school.");
        Talk.say(p, who.firstName(), line, speaker, Talk.leave("I'm glad I did."));
        // Same lines as after her: one only someone else could get would clear the girl beside you.
        RunManager.later(600, () -> Phone.fromHer(p.server, s, SAW_YOU[1 + RANDOM.nextInt(SAW_YOU.length - 1)]));
    }

    /** Nobody takes the space beside you. Then somebody does. */
    private static void alone(ServerPlayerEntity p, RunState s) {
        s.longed(1);
        s.notes.add(Grab.torn(s).replace(STRUGGLE, "Slipped into your pocket: "));
        s.markDirty();
        Whispers.foundClue();
        Shadow.saw(s, "You stood alone for the fireworks. She stood behind you until the last one went out.");
        Talk.say(p, "On your own", "You watch by yourself. Halfway through you feel someone stop just behind your shoulder, close enough to smell. When it's over, there's nobody there, and something's been slipped into your pocket.", Talk.leave("Check your bag."));
    }
}
