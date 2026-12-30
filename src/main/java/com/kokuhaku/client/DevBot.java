package com.kokuhaku.client;

import com.kokuhaku.block.LockerBlock;
import com.kokuhaku.block.ModBlocks;
import com.kokuhaku.block.ThinPanelBlock;
import com.kokuhaku.entity.StudentEntity;
import com.kokuhaku.game.Body;
import com.kokuhaku.game.Drink;
import com.kokuhaku.game.Festival;
import com.kokuhaku.game.Lessons;
import com.kokuhaku.game.RunManager;
import com.kokuhaku.game.RunState;
import com.kokuhaku.game.Roster;
import com.kokuhaku.game.Schedule;
import com.kokuhaku.game.Townsfolk;
import com.kokuhaku.screen.BagScreen;
import com.kokuhaku.screen.DialogueScreen;
import com.kokuhaku.screen.EndScreen;
import com.kokuhaku.screen.GrabScreen;
import com.kokuhaku.screen.JumpscareScreen;
import com.kokuhaku.screen.LessonScreen;
import com.kokuhaku.screen.MenuButton;
import com.kokuhaku.screen.PhoneScreen;
import com.kokuhaku.screen.ReelScreen;
import com.kokuhaku.screen.VendingScreen;
import com.kokuhaku.screen.WalkScreen;
import com.kokuhaku.world.town.Town;
import net.minecraft.block.BlockState;
import net.minecraft.block.DoorBlock;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.entity.Entity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Hand;
import net.minecraft.util.Util;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.glfw.GLFW;

import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintWriter;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Developer testing only (KOKUHAKU_BOT=path to a journal): plays a whole run the
 * way a person would, with the movement keys, the mouse and the real screens. It
 * only decides from what's on screen and in the bag, and writes down what happens.
 * KOKUHAKU_TIMEWARP=n runs the whole game n times faster.
 */
public final class DevBot {
    private static final String PATH = System.getenv("KOKUHAKU_BOT");
    public static final boolean ON = PATH != null;
    /** KOKUHAKU_BOT_LATE=n: stay out in the evening till n minutes before curfew (1 means an hour). */
    private static final int LATE = System.getenv("KOKUHAKU_BOT_LATE") == null ? 0 : Math.max(60, Integer.parseInt(System.getenv("KOKUHAKU_BOT_LATE").trim()));
    private static final int WARP = System.getenv("KOKUHAKU_TIMEWARP") != null ? Integer.parseInt(System.getenv("KOKUHAKU_TIMEWARP")) : 1;
    private static final double SPEED = 4.3;
    private static final String[] TOUR = {"station", "shops", "park", "beach", "hospital", "field", "gym", "center:Library"};
    private static final Random RANDOM = new Random();

    private static PrintWriter journal;
    private static boolean started = false, finished = false;
    private static int lastDay = 0, ticks = 0;
    private static long nextAct = 0, dayStartedAt = 0, endSeen = 0;
    private static Screen lastScreen, seenScreen;
    private static long screenSince = 0;
    private static int said = 0;

    // Walking.
    private static String goalName = "";
    private static List<Vec3d> route = List.of();
    private static int next = 0;
    private static Vec3d stuckFrom = Vec3d.ZERO;
    private static int stuckTicks = 0, doorWait = 0;
    /** Watchdog over re-planning: where you were a while ago, and how long you've been walking without leaving it. */
    private static Vec3d watchFrom = Vec3d.ZERO;
    private static int watchTicks = 0;
    private static int lockTries = 0;
    /** The last goal the bot finished off over the blocks themselves, once the map's way ran out; and how near counts as there. */
    private static String finishedBy = "";
    private static final int FINISH_FROM = 4, FINISH_REACH = 48;
    public static int stuckCount = 0, rescued = 0, detours = 0;

    // Today.
    private static final Map<Integer, Integer> talkedOn = new HashMap<>();
    private static StudentEntity chasing;
    private static int chaseTicks = 0, tourAt = 0, lockerCheckedOn = 0, bagOn = 0, phoneAt = -999, stage = 0;
    private static int conversations = 0, soleSuspectOn = 0, stallsDone = 0;
    private static BlockPos lockerPos;
    private static int waitedToCross = 0, circles = 0, headedFor = 0;
    private static final int EVEN_THE_STRIPES = -1000, INDOORS = 40;

    // Eating: when it last went for something, so a shut place or an empty purse doesn't keep it walking back and forth.
    private static int fedTriedAt = -999;
    private static final int PECKISH = 350, TRY_AGAIN = 45;
    private static final String[] VENDING = {"foyer", "station", "shops", "park", "beach"};

    private DevBot() {
    }

    private static void log(String format, Object... args) {
        try {
            if (journal == null) journal = new PrintWriter(new FileWriter(PATH, true), true);
            RunState s = state();
            String when = s == null ? "--" : "D" + s.day + " " + Schedule.clock(s.minute);
            journal.println("[" + when + "] " + String.format(format, args));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static RunState state() {
        MinecraftServer server = MinecraftClient.getInstance().getServer();
        return server == null ? null : RunManager.state(server);
    }

    private static Object get(Object o, String name) {
        try {
            Field f = o.getClass().getDeclaredField(name);
            f.setAccessible(true);
            return f.get(o);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void release(MinecraftClient c) {
        c.options.forwardKey.setPressed(false);
        c.options.leftKey.setPressed(false);
        c.options.rightKey.setPressed(false);
    }

    private static void warpTime() {
        if (WARP <= 1) return;
        long base = System.nanoTime(), from = Util.getMeasuringTimeNano();
        Util.nanoTimeSupplier = () -> from + (System.nanoTime() - base) * WARP;
    }

    private static void begin(MinecraftClient c) {
        started = true;
        c.options.pauseOnLostFocus = false;
        warpTime();
        log("=== Started. Difficulty %s, warp x%d, seed %d", state().difficulty, WARP, state().seed);
        for (KeyBinding k : c.options.allKeys) {
            if (k != KeyBindings.PHONE && k.getBoundKeyTranslationKey().equals(KeyBindings.PHONE.getBoundKeyTranslationKey())) log("KEY CLASH: %s shares the phone key", k.getTranslationKey());
        }
    }

    public static void tick(MinecraftClient c) {
        if (!ON || finished) return;
        if (c.player == null || c.getServer() == null || !ClientRun.active) {
            if (started && endSeen > 0) finish(c, "back at the menu");
            return;
        }
        if (!started) begin(c);
        try {
            step(c);
        } catch (RuntimeException e) {
            log("BOT ERROR: %s at %s", e, e.getStackTrace().length > 0 ? e.getStackTrace()[0] : "?");
            release(c);
            if (c.currentScreen != null && !(c.currentScreen instanceof EndScreen)) c.currentScreen.keyPressed(GLFW.GLFW_KEY_ESCAPE, 0, 0);
        }
    }

    private static void step(MinecraftClient c) {
        ticks++;
        if (ticks % 600 == 0) {
            log("Now at %s y%.2f, riding %s, goal %s %d/%d, stuck %d, screen %s, cutscene %s, feet in %s", c.player.getBlockPos().toShortString(), c.player.getY(), c.player.hasVehicle(), goalName, next, route.size(), stuckTicks,
                    c.currentScreen == null ? "none" : c.currentScreen.getClass().getSimpleName(), Cutscene.active(), c.world.getBlockState(c.player.getBlockPos()).getBlock());
            if (c.currentScreen == null && stuckTicks > 40) DevShots.take();
        }
        c.options.sneakKey.setPressed(c.player.hasVehicle() && !Cutscene.active());
        RunState s = state();
        ServerPlayerEntity sp = c.getServer().getPlayerManager().getPlayerList().get(0);
        if (s.day != lastDay) newDay(c, s, sp);
        Screen screen = c.currentScreen;
        if (screen != seenScreen) {
            seenScreen = screen;
            screenSince = System.currentTimeMillis();
            said = 0;
            if (screen != null && !(screen instanceof DialogueScreen || screen instanceof LessonScreen)) log("Screen: %s", screen.getClass().getSimpleName());
            if (screen instanceof JumpscareScreen || screen instanceof EndScreen || screen instanceof ReelScreen) DevShots.take();
        }
        if (screen != null) {
            release(c);
            screen(c, screen, s);
            return;
        }
        if (Cutscene.active()) {
            release(c);
            return;
        }
        play(c, c.player, sp, s);
    }

    private static void finish(MinecraftClient c, String why) {
        finished = true;
        log("=== BOT FINISHED: %s. Stuck %d times, moved on by hand %d times, %d detours", why, stuckCount, rescued, detours);
        c.scheduleStop();
    }

    private static void newDay(MinecraftClient c, RunState s, ServerPlayerEntity sp) {
        long now = System.currentTimeMillis();
        if (lastDay > 0) log("--- Day %d took %d real seconds", lastDay, (now - dayStartedAt) / 1000);
        lastDay = s.day;
        dayStartedAt = now;
        talkedOn.clear();
        tourAt = 0;
        stallsDone = 0;
        long fits = java.util.stream.IntStream.range(0, Roster.girlsFor(s.party.size())).filter(g -> !s.dead.contains(g) && !s.caught.contains(g) && s.mystery().stillFits(g, s.found)).count();
        int fond = 0;
        for (int g = 0; g < Roster.girlsFor(s.party.size()); g++) fond = Math.max(fond, s.fondness[g]);
        log("=== DAY %d %s: yen %d, marks %d, clues %d, notes %d, profiles %d, still fit %d, guesses %d, dead %d, dating %d, gifts %d, pages %d, her fondness %d, best %d, food %d, water %d",
                s.day, Schedule.WEEKDAYS[Schedule.weekday(s.day)], s.yen, s.strikes, s.found.size(), s.notes.size(), s.known.size(), fits, s.guessesLeft, s.dead.size(), s.dating, s.gifts, s.pages.size(), s.fondness[s.freeYandere()], fond, Body.food(s, sp), Body.water(s, sp));
        if (fits == 1 && soleSuspectOn == 0) soleSuspectOn = s.day;
        DevShots.take();
    }

    // ---------------------------------------------------------------- screens

    private static void click(Screen sc, MenuButton b) {
        sc.mouseClicked(b.getX() + 2, b.getY() + 2, 0);
    }

    private static List<MenuButton> buttons(Screen sc) {
        List<MenuButton> out = new ArrayList<>();
        for (var e : sc.children()) if (e instanceof MenuButton b) out.add(b);
        return out;
    }

    private static void screen(MinecraftClient c, Screen sc, RunState s) {
        long now = System.currentTimeMillis();
        if (now < nextAct) return;
        nextAct = now + 70;
        if (sc instanceof com.kokuhaku.screen.PracticalScreen) {
            nextAct = 0;
            boolean holding = (boolean) get(sc, "holding"), poured = (boolean) get(sc, "poured");
            float level = (float) get(sc, "level"), low = (float) get(sc, "low");
            if (!holding && !poured && (long) get(sc, "resultAt") == 0) sc.mouseClicked(5, 5, 0);
            else if (holding && level >= low - 0.035f) sc.mouseReleased(5, 5, 0);
        } else if (sc instanceof com.kokuhaku.screen.HoopScreen) hoop(c, sc);
        else if (sc instanceof GrabScreen) grab(sc);
        else if (sc instanceof WalkScreen) walkScreen(sc);
        else if (sc instanceof DialogueScreen) dialogue(c, sc, s);
        else if (sc instanceof LessonScreen) lesson(sc);
        else if (sc instanceof BagScreen) bag(c, sc, s);
        else if (sc instanceof PhoneScreen) phone(sc);
        else if (sc instanceof VendingScreen) vending(sc);
        else if (sc instanceof EndScreen) {
            if (said++ == 0) log("END: %s", String.join(" / ", (String[]) get(sc, "lines")));
            endSeen = now;
        } else if (sc instanceof ReelScreen) {
            endSeen = now;
            if (now - screenSince > 45_000) finish(c, "saw the reel");
        } else if (sc instanceof JumpscareScreen) {
            endSeen = now;
            if (now - screenSince > 300_000) finish(c, "still in the last room after five minutes");
        } else if (sc.getClass().getSimpleName().equals("CutsceneScreen") || sc.getClass().getSimpleName().equals("DotsScreen")) {
            if (now - screenSince > 120_000 && said++ == 0) log("WARNING: cutscene up for two real minutes");
        } else if (now - screenSince > 3000) {
            log("Closing %s", sc.getClass().getSimpleName());
            sc.keyPressed(GLFW.GLFW_KEY_ESCAPE, 0, 0);
        }
    }

    @SuppressWarnings("unchecked")
    private static void walkScreen(Screen sc) {
        List<String> options = (List<String>) get(sc, "options");
        String line = (String) get(sc, "line");
        if (!line.isEmpty() && !line.equals(lastLine)) {
            lastLine = line;
            log("Walking: %s: %s", get(sc, "name"), line);
        }
        if (options.isEmpty() || System.currentTimeMillis() - (long) get(sc, "shown") < 1500) return;
        int pick = RANDOM.nextInt(options.size());
        log("  > %s", options.get(pick));
        click(sc, buttons(sc).get(pick));
    }

    private static String lastLine = "";

    @SuppressWarnings("unchecked")
    private static void dialogue(MinecraftClient c, Screen sc, RunState s) {
        String name = (String) get(sc, "name"), line = (String) get(sc, "line");
        List<String> options = (List<String>) get(sc, "options");
        if (said++ == 0) {
            log("%s: %s", name, line);
            return;
        }
        if ((boolean) get(sc, "skipped") == false) {
            sc.mouseClicked(0, 0, 0); // finish the line
            if (System.currentTimeMillis() - (long) get(sc, "opened") < 200) return;
        }
        if (options.isEmpty()) {
            sc.keyPressed(GLFW.GLFW_KEY_ESCAPE, 0, 0);
            return;
        }
        // The answers come in one after another and can't be pressed till they're there: wait, the way a person would.
        for (MenuButton m : buttons(sc)) if (m instanceof com.kokuhaku.client.ui.AnimatedButton a && a.entered() < 1f) return;
        int pick = choose(name, line, options, s);
        log("  > %s", options.get(pick));
        List<MenuButton> b = buttons(sc);
        if (pick < b.size()) click(sc, b.get(pick));
        else sc.keyPressed(GLFW.GLFW_KEY_ESCAPE, 0, 0);
    }

    private static int find(List<String> options, String text) {
        for (int i = 0; i < options.size(); i++) if (options.get(i).contains(text)) return i;
        return -1;
    }

    /** What someone sensible would say: ask what they know, be polite, don't go anywhere alone with anyone. */
    private static int choose(String name, String line, List<String> options, RunState s) {
        int last = options.size() - 1;
        if (options.equals(com.kokuhaku.game.Questions.ANSWERS)) return RANDOM.nextInt(10) < 7 ? 0 : 1;
        if (name.equals("Ramen Kazu") || name.equals("Station Soba") || name.equals("Umi no Ie")) return dish(options, s);
        if (find(options, "Goodbye.") >= 0) {
            int give = find(options, "Give");
            if (give >= 0 && s.gifts > 0) return give;
            int strange = find(options, "Noticed anything strange");
            int about = find(options, "Tell me about yourself");
            if (stage == 0) {
                stage = 1;
                if (strange >= 0) return strange;
            }
            if (stage == 1) {
                stage = 2;
                if (about >= 0) return about;
            }
            stage = 0;
            return last;
        }
        for (String first : new String[]{"Buy a box", "Take one", "Go in.", "Pay ", "How am I", "Watch with", "Keep it.", "Noted."}) {
            int i = find(options, first);
            if (i >= 0) {
                if (first.equals("How am I") && ++conversations % 3 == 0 && last > 1) return RANDOM.nextInt(last);
                return i;
            }
        }
        return RANDOM.nextInt(10) < 6 ? 0 : RANDOM.nextInt(options.size());
    }

    /** The first thing on the menu there's money for. Mains come first, and the water's free. */
    private static int dish(List<String> options, RunState s) {
        for (int i = 0; i < options.size(); i++) {
            String o = options.get(i);
            int at = o.indexOf("(¥");
            int price = at < 0 ? 0 : Integer.parseInt(o.substring(at + 2, o.indexOf(')', at)));
            if (price <= Math.max(0, s.yen)) return i;
        }
        return options.size() - 1;
    }

    /** Cola's a bit of food as well; tea if that's all there's money for. */
    private static void vending(Screen sc) {
        if (System.currentTimeMillis() - screenSince < 600) return;
        List<MenuButton> b = buttons(sc);
        for (Drink d : new Drink[]{Drink.COLA, Drink.GREEN_TEA}) {
            if (d.ordinal() < b.size() - 1 && b.get(d.ordinal()).active) {
                log("Bought %s", d.label);
                click(sc, b.get(d.ordinal()));
                return;
            }
        }
        click(sc, b.get(b.size() - 1));
    }

    private static void lesson(Screen sc) {
        NbtList questions = (NbtList) get(sc, "questions");
        int index = (int) get(sc, "index");
        if (index >= questions.size()) return;
        if (System.currentTimeMillis() - (long) get(sc, "questionStart") < 500) return;
        NbtCompound q = questions.getCompound(index);
        boolean knows = RANDOM.nextInt(100) < 92;
        List<MenuButton> b = buttons(sc);
        String hand = get(sc, "hand").toString();
        if (hand.equals("TOLD")) return;
        if (hand.equals("WAITING")) {
            if (RANDOM.nextInt(10) < 8) {
                log("Hand up");
                sc.keyPressed(GLFW.GLFW_KEY_H, 0, 0);
            }
            return;
        }
        if (b.isEmpty()) return;
        switch (q.getInt("Kind")) {
            case Lessons.NOTE -> click(sc, b.get(RANDOM.nextInt(10) < 7 ? 0 : 1));
            default -> {
                int count = q.getList("Answers", NbtElement.STRING_TYPE).size(), correct = q.getInt("Correct");
                int wrong = (correct + 1 + RANDOM.nextInt(count - 1)) % count;
                click(sc, b.get(knows ? correct : wrong));
            }
        }
    }

    /** Near enough to the red, most of the time. */
    private static void hoop(MinecraftClient c, Screen sc) {
        nextAct = 0;
        try {
            var marker = sc.getClass().getDeclaredMethod("marker");
            marker.setAccessible(true);
            float at = (float) marker.invoke(sc), zone = (float) get(sc, "zone");
            if (Math.abs(at) <= zone * (RANDOM.nextInt(10) < 7 ? 0.9f : 2.5f)) {
                InputUtil.Key key = InputUtil.fromTranslationKey(c.options.jumpKey.getBoundKeyTranslationKey());
                sc.keyPressed(key.getCode(), 0, 0);
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void grab(Screen sc) {
        nextAct = System.currentTimeMillis() + 420;
        int letter = (int) get(sc, "letter");
        int[] keys = {GLFW.GLFW_KEY_W, GLFW.GLFW_KEY_A, GLFW.GLFW_KEY_S, GLFW.GLFW_KEY_D, GLFW.GLFW_KEY_Q, GLFW.GLFW_KEY_E, GLFW.GLFW_KEY_F};
        sc.keyPressed(keys[RANDOM.nextInt(100) < 88 ? letter : RANDOM.nextInt(keys.length)], 0, 0);
    }

    private static void phone(Screen sc) {
        if (said++ == 0) {
            NbtList messages = (NbtList) get(sc, "messages");
            log("Phone: %d messages, last: %s", messages.size(), messages.isEmpty() ? "" : messages.getCompound(messages.size() - 1).getString("From") + ": " + messages.getCompound(messages.size() - 1).getString("Body"));
            return;
        }
        PhoneScreen phone = (PhoneScreen) sc;
        if (phone.replyCount() > 0 && said == 2) {
            phone.choose(RANDOM.nextInt(phone.replyCount()));
            return;
        }
        if (said > 3) sc.keyPressed(KeyBindings.PHONE.getDefaultKey().getCode(), 0, 0);
    }

    private static void bag(MinecraftClient c, Screen sc, RunState s) {
        NbtList girls = (NbtList) get(sc, "girls");
        List<Integer> open = new ArrayList<>();
        for (int i = 0; i < girls.size(); i++) {
            NbtCompound g = girls.getCompound(i);
            if (g.getBoolean("Fits") && !g.getBoolean("Dead") && !g.getBoolean("Accused") && !g.getBoolean("Caught")) open.add(i);
        }
        // Naming her happens face to face now, not from the bag: the bag only gets read.
        if (said++ == 0) log("Bag: %d clues listed, %d girls still fit: %s", ((NbtList) get(sc, "clues")).size(), open.size(), open.size() <= 6 ? open.stream().map(g -> Roster.get(g).firstName()).toList() : "");
        else sc.keyPressed(GLFW.GLFW_KEY_ESCAPE, 0, 0);
    }

    // ---------------------------------------------------------------- the day

    private static void press(KeyBinding key) {
        KeyBinding.onKeyPressed(InputUtil.fromTranslationKey(key.getBoundKeyTranslationKey()));
    }

    private static void play(MinecraftClient c, ClientPlayerEntity me, ServerPlayerEntity sp, RunState s) {
        if (ticks < 40 || c.interactionManager == null) return;
        Town town = RunManager.town();
        int m = s.minute, d = s.day;
        // Once a day, go through the bag; read the phone when it buzzes.
        if (bagOn != d && m > Schedule.WAKE + 15) {
            bagOn = d;
            press(c.options.inventoryKey);
            return;
        }
        if (ClientRun.unread > 0 && ticks - phoneAt > 1200) {
            phoneAt = ticks;
            press(KeyBindings.PHONE);
            return;
        }
        if (d > Schedule.DAYS) {
            walkTo(c, me, "out of the house", town.graph.pos(town.foyer));
            return;
        }
        if (com.kokuhaku.game.Pe.racing(sp)) {
            me.setYaw(-90f);
            me.setPitch(0f);
            c.options.forwardKey.setPressed(true);
            return;
        }
        if (ClientRun.objective.toLowerCase().contains("front door") && !ClientRun.objective.contains("lock")) {
            BlockPos door = RunManager.devFrontDoor(sp, s);
            if (door != null) {
                goStraightTo(c, me, "the front door", door);
                return;
            }
        }
        boolean school = Schedule.isSchoolDay(d);
        int bedtime = Festival.on(s) ? 19 * 60 + 30 : school ? Schedule.AFTER_SCHOOL + 75 : Schedule.AFTER_SCHOOL + 15;
        // KOKUHAKU_BOT_LATE: out in the evening the way most people play them, home a while before curfew.
        if (LATE > 0 && !Festival.on(s)) bedtime = s.difficulty.curfew - LATE;
        if (RunManager.devWard(sp) || m >= bedtime) {
            goHome(c, me, sp, s);
            return;
        }
        // In order: curfew and bed (above), the next lesson, the locker, talking to people, and only then looking round.
        boolean lockerDue = school && lockerCheckedOn != d && (d % 3 == 0 || ClientRun.objective.toLowerCase().contains("locker") || ClientRun.objective.contains("envelope"));
        if (school && m < Schedule.AFTER_SCHOOL) {
            List<String> subjects = Schedule.subjects(s.seed, Schedule.weekday(d));
            for (int i = 0; i < Schedule.PERIOD_START.length; i++) {
                int start = Schedule.PERIOD_START[i];
                if (m > start + Schedule.LATE_GRACE) continue;
                int room = Schedule.roomNumber(subjects.get(i));
                BlockPos to = town.graph.pos(town.place(room == 0 ? Schedule.swimming(d) ? "pool" : "gym" : "center:" + Schedule.roomKey(room)));
                double minutes = me.getPos().distanceTo(Vec3d.ofCenter(to)) * 1.6 / SPEED * 20 / Schedule.TICKS_PER_MINUTE + 3;
                // Once it's time to leave for a lesson, nothing else gets a look in until you're sitting down.
                int lesson = d * 10 + i;
                if (headedFor != lesson && start - m <= minutes + 8) {
                    headedFor = lesson;
                    chasing = null;
                    log("Leaving for %s now, no stopping", subjects.get(i));
                }
                boolean there = room == 0 ? com.kokuhaku.game.Pe.there(me.getPos(), d) : town.rooms.get(Schedule.roomKey(room)).contains(me.getPos());
                if (there) {
                    release(c);
                    return;
                }
                if (headedFor != lesson) {
                    if (lockerDue && locker(c, me, s, town)) return;
                    if (talk(c, me, s, 14)) return;
                }
                walkTo(c, me, subjects.get(i), to);
                return;
            }
        }
        if (lockerDue && locker(c, me, s, town)) return;
        if (eat(c, me, sp, s, town)) return;
        if (Festival.on(s)) {
            festival(c, me, s, town);
            return;
        }
        if (talk(c, me, s, 20)) return;
        BlockPos stop = town.graph.pos(town.place(TOUR[tourAt % TOUR.length]));
        if (me.getPos().squaredDistanceTo(Vec3d.ofCenter(stop)) < 25) {
            log("Visited %s", TOUR[tourAt % TOUR.length]);
            tourAt++;
            return;
        }
        walkTo(c, me, TOUR[tourAt % TOUR.length], stop);
    }

    private static final int REPLAN_INDOORS = 200;
    private static int straightAt = -1, straightFor;

    /** Waypoints as far as they go, then across the room. */
    private static void goStraightTo(MinecraftClient c, ClientPlayerEntity me, String name, BlockPos to) {
        // Shuffling about without getting a step further along: look for the way again from here.
        if (name.equals(goalName) && next == straightAt && ++straightFor >= REPLAN_INDOORS) goalName = "";
        if (next != straightAt) {
            straightAt = next;
            straightFor = 0;
        }
        // Close by, in a house with stairs in it: the blocks that are really there, not the waypoints.
        if (!name.equals(goalName)) {
            straightFor = 0;
            List<Vec3d> path = search(c, me, to, INDOORS);
            if (!path.isEmpty()) {
                goalName = name;
                route = new ArrayList<>(path);
                next = 0;
                stuckTicks = 0;
                log("Found the way to %s, %d steps", name, path.size());
            }
        }
        walkTo(c, me, name, to);
        if (next >= route.size()) {
            face(me, Vec3d.ofCenter(to));
            c.options.forwardKey.setPressed(true);
        }
    }

    private static void festival(MinecraftClient c, ClientPlayerEntity me, RunState s, Town town) {
        if (ClientRun.objective.contains("Station") || ClientRun.objective.contains("train")) {
            walkTo(c, me, "the station", town.graph.pos(town.place("station")));
            return;
        }
        if (s.minute >= Festival.OPENS && stallsDone < 4) {
            BlockPos stall = RunManager.devStall(stallsDone);
            if (stall == null) {
                stallsDone++;
                return;
            }
            if (me.getPos().squaredDistanceTo(Vec3d.ofCenter(stall)) < 16) {
                release(c);
                stallsDone++;
                use(c, me, stall);
                return;
            }
            walkTo(c, me, "stall " + stallsDone, stall.south(2));
            return;
        }
        if (talk(c, me, s, 20)) return;
        BlockPos field = town.graph.pos(town.place("field"));
        if (me.getPos().squaredDistanceTo(Vec3d.ofCenter(field)) > 100) walkTo(c, me, "the field", field);
        else release(c);
    }

    private static void use(MinecraftClient c, ClientPlayerEntity me, BlockPos pos) {
        c.interactionManager.interactBlock(me, Hand.MAIN_HAND, new BlockHitResult(Vec3d.ofCenter(pos), Direction.UP, pos, false));
    }

    private static boolean locker(MinecraftClient c, ClientPlayerEntity me, RunState s, Town town) {
        if (lockerPos == null) {
            BlockPos middle = town.graph.pos(town.foyer);
            for (BlockPos p : BlockPos.iterateOutwards(middle, 32, 5, 32)) {
                BlockState b = c.world.getBlockState(p);
                if (b.isOf(ModBlocks.LOCKER) && b.get(LockerBlock.NUMBER) == s.lockers[0]) {
                    lockerPos = p.toImmutable();
                    break;
                }
            }
            if (lockerPos == null) {
                if (town.graph.pos(town.foyer).getSquaredDistance(me.getPos()) > 900) {
                    walkTo(c, me, "the shoe lockers", town.graph.pos(town.foyer));
                    return true;
                }
                log("WARNING: couldn't find locker %d", s.lockers[0]);
                lockerCheckedOn = s.day;
                return false;
            }
        }
        if (me.getPos().squaredDistanceTo(Vec3d.ofCenter(lockerPos)) < 34) {
            release(c);
            lockerCheckedOn = s.day;
            log("Checked locker %d", s.lockers[0]);
            use(c, me, lockerPos);
            return true;
        }
        goStraightTo(c, me, "locker " + s.lockers[0], lockerPos);
        return true;
    }

    /** When it opens, when last orders are, and the cheapest proper meal. */
    private static int[] eatery(String key) {
        return switch (key) {
            case "soba" -> new int[]{6 * 60, 21 * 60 - 10, 160};
            case "ramen" -> new int[]{11 * 60, 22 * 60 - 25, 380};
            case "beach" -> new int[]{10 * 60, 18 * 60 - 20, 400};
            default -> null;
        };
    }

    /** Hungry or thirsty: the nearest place that's open and sells it, if there's the money. */
    private static boolean eat(MinecraftClient c, ClientPlayerEntity me, ServerPlayerEntity sp, RunState s, Town town) {
        int food = Body.food(s, sp), water = Body.water(s, sp), now = s.day * 24 * 60 + s.minute;
        if ((food >= PECKISH && water >= PECKISH) || now - fedTriedAt < TRY_AGAIN) return false;
        BlockPos best = null;
        String bestName = "";
        double bestDist = Double.MAX_VALUE;
        if (food < PECKISH) {
            for (var e : town.registers.entrySet()) {
                if (!e.getValue().startsWith("food:")) continue;
                String key = e.getValue().substring(5);
                int[] hours = eatery(key);
                if (hours == null || s.minute < hours[0] || s.minute >= hours[1] || s.yen < hours[2]) continue;
                if (key.equals("beach") && Schedule.isSnowDay(s.day)) continue;
                double dist = me.getPos().squaredDistanceTo(Vec3d.ofCenter(e.getKey()));
                if (dist < bestDist) {
                    bestDist = dist;
                    best = e.getKey();
                    bestName = "eat at " + key;
                }
            }
        }
        // Nowhere open to eat, or it's only a drink you want: a vending machine.
        BlockPos node = null;
        if (best == null && s.yen >= Drink.GREEN_TEA.price) {
            for (String place : VENDING) {
                BlockPos p = town.graph.pos(town.place(place));
                BlockPos machine = place.equals("foyer") ? p.add(3, 0, -3) : p.add(2, 0, 2);
                double dist = me.getPos().squaredDistanceTo(Vec3d.ofCenter(machine));
                if (dist < bestDist) {
                    bestDist = dist;
                    best = machine;
                    node = p;
                    bestName = "the vending machine at " + place;
                }
            }
        }
        if (best == null) {
            fedTriedAt = now;
            log("Hungry (food %d, water %d) but nowhere open and ¥%d", food, water, s.yen);
            return false;
        }
        if (bestDist < 25) {
            release(c);
            fedTriedAt = now;
            log("Going for something: %s, food %d, water %d, ¥%d", bestName, food, water, s.yen);
            use(c, me, best);
            return true;
        }
        if (node != null) {
            walkTo(c, me, bestName, node);
            return true;
        }
        // Stand in front of the board, on the pavement.
        BlockState b = c.world.getBlockState(best);
        Direction facing = b.contains(ThinPanelBlock.FACING) ? b.get(ThinPanelBlock.FACING) : Direction.NORTH;
        goStraightTo(c, me, bestName, best.offset(facing).down());
        return true;
    }

    private static void goHome(MinecraftClient c, ClientPlayerEntity me, ServerPlayerEntity sp, RunState s) {
        Town.Home home = RunManager.devHome(sp, s);
        BlockPos bed = home.bedHead();
        BlockPos front = RunManager.devFrontDoor(sp, s);
        // From the inside, as anyone would: lock it from the street and you've locked yourself out for the night.
        if (front != null && !s.doorLocked[0] && s.minute >= Schedule.AFTER_SCHOOL && me.getPos().squaredDistanceTo(Vec3d.ofCenter(bed)) < Vec3d.ofCenter(front).squaredDistanceTo(Vec3d.ofCenter(bed)) && me.getPos().squaredDistanceTo(Vec3d.ofCenter(front)) < 16) {
            release(c);
            me.getInventory().selectedSlot = 1;
            use(c, me, front);
            me.getInventory().selectedSlot = 0;
            log("Locked the front door");
            return;
        }
        if (me.getPos().squaredDistanceTo(Vec3d.ofCenter(bed)) > 20) {
            goStraightTo(c, me, "home", RunManager.town().graph.pos(home.inside()));
            if (home.contains(me.getPos())) {
                c.options.forwardKey.setPressed(true);
                face(me, Vec3d.ofCenter(bed));
            }
            return;
        }
        release(c);
        if (front != null && !s.doorLocked[0] && s.minute >= Schedule.AFTER_SCHOOL && lockTries < 3) {
            // Got to bed without passing the front door (moved on by hand, most likely): go back down and lock it.
            BlockPos inside = null;
            for (Direction d : Direction.Type.HORIZONTAL) {
                BlockPos at = front.offset(d);
                if (!c.world.getBlockState(at).isAir() || !c.world.getBlockState(at.up()).isAir()) continue;
                if (inside == null || at.getSquaredDistance(bed) < inside.getSquaredDistance(bed)) inside = at;
            }
            if (inside != null) {
                lockTries++;
                rescued++;
                BlockPos to = inside;
                log("Door not locked at bedtime: moved on by hand to the inside of the front door at %s", to.toShortString());
                c.getServer().execute(() -> c.getServer().getPlayerManager().getPlayerList().get(0).requestTeleport(to.getX() + 0.5, to.getY(), to.getZ() + 0.5));
                return;
            }
        }
        if (s.minute >= Schedule.AFTER_SCHOOL) {
            lockTries = 0;
            log("Going to bed");
            use(c, me, bed);
            nextAct = System.currentTimeMillis() + 2000;
        }
    }

    /** Whoever's nearest that you haven't spoken to today. */
    private static boolean talk(MinecraftClient c, ClientPlayerEntity me, RunState s, double reach) {
        if (chasing != null && (chasing.isRemoved() || ++chaseTicks > 160)) {
            talkedOn.put(chasing.getId(), s.day);
            chasing = null;
        }
        if (chasing == null) {
            chaseTicks = 0;
            double best = reach * reach;
            for (Entity e : c.world.getEntities()) {
                if (!(e instanceof StudentEntity st) || st.isAiDisabled() || talkedOn.getOrDefault(st.getId(), 0) == s.day) continue;
                if (Townsfolk.isOne(st) && !com.kokuhaku.game.Teachers.isOne(st)) continue;
                double dist = st.squaredDistanceTo(me);
                if (dist < best && c.world.isSpaceEmpty(me) && me.canSee(st)) {
                    best = dist;
                    chasing = st;
                }
            }
            if (chasing == null) return false;
        }
        face(me, chasing.getEyePos());
        if (chasing.squaredDistanceTo(me) < 7) {
            release(c);
            talkedOn.put(chasing.getId(), s.day);
            stage = 0;
            log("Talking to %s", chasing.getName().getString());
            c.interactionManager.interactEntity(me, chasing, Hand.MAIN_HAND);
            chasing = null;
        } else {
            c.options.forwardKey.setPressed(true);
        }
        return true;
    }

    /** A car on the move and getting nearer: one waiting at the lights, or stopped for you, isn't a reason to stand there. */
    private static boolean coming(Entity car, ClientPlayerEntity me) {
        double dx = car.getX() - car.prevX, dz = car.getZ() - car.prevZ;
        if (dx * dx + dz * dz < 0.02 * 0.02) return false;
        return dx * (me.getX() - car.getX()) + dz * (me.getZ() - car.getZ()) > 0;
    }

    private static final int BOT_LOOKS_AHEAD = 3;
    private static final float BOT_TURN_RATE = 0.22f, BOT_MOST_TURN = 14f;

    /** A step or two up the path, and round to it a bit at a time. */
    private static void turnTowards(ClientPlayerEntity me, Vec3d at) {
        float wanted = (float) (Math.toDegrees(Math.atan2(at.z - me.getZ(), at.x - me.getX())) - 90);
        float off = net.minecraft.util.math.MathHelper.wrapDegrees(wanted - me.getYaw());
        me.setYaw(me.getYaw() + net.minecraft.util.math.MathHelper.clamp(off * BOT_TURN_RATE, -BOT_MOST_TURN, BOT_MOST_TURN));
        me.setPitch(0f);
    }

    private static void face(ClientPlayerEntity me, Vec3d at) {
        me.setYaw((float) (Math.toDegrees(Math.atan2(at.z - me.getZ(), at.x - me.getX())) - 90));
        me.setPitch(0f);
    }

    private static boolean standable(MinecraftClient c, BlockPos p) {
        BlockState under = c.world.getBlockState(p.down());
        if (under.getBlock() instanceof net.minecraft.block.PaneBlock || under.getBlock() instanceof DoorBlock) return false;
        if (under.getBlock() instanceof net.minecraft.block.FenceBlock || under.getBlock() instanceof net.minecraft.block.WallBlock || under.getBlock() instanceof net.minecraft.block.FenceGateBlock) return false;
        // You can't step up onto a table or a chair, so a way over one is no way at all.
        if (com.kokuhaku.world.town.Furniture.at(c.world, p.down())) return false;
        // A rug is part of the floor: you stand in it, not on top of it a block up.
        var floor = under.getCollisionShape(c.world, p.down());
        return open(c, p) && open(c, p.up()) && !floor.isEmpty() && floor.getMax(Direction.Axis.Y) > RUG;
    }

    private static final double RUG = 0.2;

    private static boolean open(MinecraftClient c, BlockPos p) {
        BlockState b = c.world.getBlockState(p);
        var shape = b.getCollisionShape(c.world, p);
        return b.getBlock() instanceof DoorBlock || shape.isEmpty() || shape.getMax(Direction.Axis.Y) <= RUG;
    }

    /** Round whatever's in the way: a short search over the blocks actually there. */
    private static List<Vec3d> detour(MinecraftClient c, ClientPlayerEntity me, BlockPos goal) {
        return search(c, me, goal, 22);
    }

    private static List<Vec3d> search(MinecraftClient c, ClientPlayerEntity me, BlockPos goal, int reach) {
        BlockPos start = me.getBlockPos();
        Map<BlockPos, BlockPos> from = new HashMap<>();
        java.util.ArrayDeque<BlockPos> queue = new java.util.ArrayDeque<>();
        from.put(start, start);
        queue.add(start);
        while (!queue.isEmpty()) {
            BlockPos p = queue.poll();
            if (p.getX() == goal.getX() && p.getZ() == goal.getZ() && Math.abs(p.getY() - goal.getY()) <= 1) {
                List<Vec3d> path = new ArrayList<>();
                for (BlockPos q = p; !q.equals(start); q = from.get(q)) path.add(0, Vec3d.ofBottomCenter(q));
                return path;
            }
            for (Direction d : Direction.Type.HORIZONTAL) {
                for (int dy = -1; dy <= 1; dy++) {
                    BlockPos n = p.offset(d).up(dy);
                    if (from.containsKey(n) || n.getManhattanDistance(start) > reach || !standable(c, n)) continue;
                    if (dy > 0 && !open(c, p.up(2))) continue;
                    if (dy < 0 && !open(c, n.up(2))) continue;
                    from.put(n, p);
                    queue.add(n);
                }
            }
        }
        return List.of();
    }

    private static void walkTo(MinecraftClient c, ClientPlayerEntity me, String name, BlockPos to) {
        Town town = RunManager.town();
        if (me.getPos().squaredDistanceTo(watchFrom) > 9) { watchFrom = me.getPos(); watchTicks = 0; }
        else if (++watchTicks >= 1600) {
            // Planning keeps starting over without getting anywhere: the walking map has no way out from here.
            watchTicks = 0;
            rescued++;
            log("Not moving for a long while near %s: moved on by hand to %s", me.getBlockPos().toShortString(), to.toShortString());
            DevShots.take();
            route = List.of();
            c.getServer().execute(() -> c.getServer().getPlayerManager().getPlayerList().get(0).requestTeleport(to.getX() + 0.5, to.getY(), to.getZ() + 0.5));
            return;
        }
        if (!name.equals(goalName) || route.isEmpty()) {
            goalName = name;
            var server = c.getServer();
            ServerPlayerEntity sp = server.getPlayerManager().getPlayerList().get(0);
            List<Vec3d> points = new ArrayList<>(server.submit(() -> RunManager.devRoute(sp, to)).join());
            route = points;
            next = 0;
            stuckTicks = 0;
            finishedBy = "";
            // The map has no way there from here: near enough, go over the blocks themselves instead of straight at it.
            if (points.size() <= 2 && me.getPos().squaredDistanceTo(Vec3d.ofBottomCenter(to)) < FINISH_REACH * FINISH_REACH) {
                List<Vec3d> over = search(c, me, to, FINISH_REACH);
                if (!over.isEmpty()) {
                    log("No way on the map to %s: %d steps over the blocks", name, over.size());
                    route = new ArrayList<>(over);
                    finishedBy = name;
                }
            }
            log("Walking to %s, %d waypoints, from %s via %s, first waypoint block %s", name, points.size(), me.getBlockPos().toShortString(), points.isEmpty() ? "?" : points.get(0), points.isEmpty() ? "?" : c.world.getBlockState(BlockPos.ofFloored(points.get(0))));
        }
        if (next >= route.size()) {
            // The map's way ran out short of it (somewhere it has no way into): the last bit over the blocks that are there.
            if (!finishedBy.equals(name) && me.getPos().squaredDistanceTo(Vec3d.ofBottomCenter(to)) > FINISH_FROM * FINISH_FROM) {
                finishedBy = name;
                List<Vec3d> rest = search(c, me, to, FINISH_REACH);
                if (!rest.isEmpty()) {
                    log("The way ran out %.0f blocks short of %s: %d steps over the blocks", me.getPos().distanceTo(Vec3d.ofBottomCenter(to)), name, rest.size());
                    route = new ArrayList<>(rest);
                    next = 0;
                    stuckTicks = 0;
                    return;
                }
            }
            release(c);
            return;
        }
        // Something's moved you since you set off.
        if (route.get(next).squaredDistanceTo(me.getPos()) > 900) {
            route = List.of();
            return;
        }
        Vec3d at = route.get(next);
        double dx = at.x - me.getX(), dz = at.z - me.getZ();
        if (dx * dx + dz * dz < 1.2) {
            // Right above or below you is no use to steer by: that's how you end up spinning on the spot.
            if (Math.abs(at.y - me.getY()) >= 1.8) log("Waypoint on another floor at %s, skipping it", at);
            next++;
            return;
        }
        // Look both ways.
        BlockPos ahead = BlockPos.ofFloored(me.getPos().add(at.subtract(me.getPos()).normalize().multiply(3)));
        if (Town.isRoad(c.world, ahead.getX(), ahead.getZ(), EVEN_THE_STRIPES) && !Town.isRoad(c.world, me.getBlockX(), me.getBlockZ(), EVEN_THE_STRIPES) && waitedToCross < 300) {
            for (Entity e : c.world.getEntities()) {
                if (e instanceof net.minecraft.entity.mob.MobEntity && !(e instanceof StudentEntity) && e.squaredDistanceTo(me) < 500 && coming(e, me)) {
                    waitedToCross++;
                    release(c);
                    return;
                }
            }
        }
        // Waited long enough and going anyway: keep going until you're across, rather than stopping again at every step.
        if (!Town.isRoad(c.world, ahead.getX(), ahead.getZ(), EVEN_THE_STRIPES) || waitedToCross < 300) waitedToCross = 0;
        turnTowards(me, route.get(Math.min(route.size() - 1, next + BOT_LOOKS_AHEAD)));
        c.options.forwardKey.setPressed(true);
        if (me.getPos().squaredDistanceTo(stuckFrom) > 0.5) {
            stuckFrom = me.getPos();
            stuckTicks = 0;
            c.options.leftKey.setPressed(false);
            c.options.rightKey.setPressed(false);
            return;
        }
        stuckTicks++;
        if (stuckTicks == 30) {
            List<Vec3d> around = detour(c, me, BlockPos.ofFloored(route.get(Math.min(next + 1, route.size() - 1))));
            if (around.isEmpty()) around = detour(c, me, BlockPos.ofFloored(at));
            if (!around.isEmpty() && route.size() < 300) {
                detours++;
                route.addAll(next, around);
                stuckTicks = 0;
                return;
            }
            if (route.size() >= 300) {
                StringBuilder near = new StringBuilder();
                for (BlockPos p : BlockPos.iterateOutwards(me.getBlockPos(), 2, 1, 2)) {
                    BlockState b = c.world.getBlockState(p);
                    if (!b.isAir()) near.append(p.toShortString()).append('=').append(b.getBlock().getTranslationKey().replace("block.minecraft.", "")).append(' ');
                }
                log("Going in circles at %s y%.2f towards %s: %s", me.getBlockPos().toShortString(), me.getY(), at, near);
                DevShots.take();
                if (++circles >= 2) {
                    circles = 0;
                    rescued++;
                    Vec3d hop = route.get(Math.min(route.size() - 1, next + 200));
                    log("Moved on by hand to %s", hop);
                    c.getServer().execute(() -> c.getServer().getPlayerManager().getPlayerList().get(0).requestTeleport(hop.x, hop.y, hop.z));
                }
                route = List.of();
                stuckTicks = 400;
                return;
            }
        }
        if (stuckTicks == 25) {
            for (BlockPos p : BlockPos.iterateOutwards(me.getBlockPos(), 2, 1, 2)) {
                BlockState b = c.world.getBlockState(p);
                if (b.getBlock() instanceof DoorBlock && !b.isOf(ModBlocks.LOCKER) && !b.get(DoorBlock.OPEN)) {
                    use(c, me, p.toImmutable());
                    break;
                }
            }
        }
        if (stuckTicks == 60) (RANDOM.nextBoolean() ? c.options.leftKey : c.options.rightKey).setPressed(true);
        if (stuckTicks == 140) {
            c.options.leftKey.setPressed(false);
            c.options.rightKey.setPressed(false);
            route = List.of();
        }
        if (stuckTicks == 400) {
            stuckCount++;
            log("STUCK on the way to %s at %s, next waypoint %s", name, me.getBlockPos().toShortString(), at);
            DevShots.take();
        }
        if (stuckTicks >= 1000) {
            rescued++;
            log("Gave up walking: moved on by hand from %s", me.getBlockPos().toShortString());
            stuckTicks = 0;
            Vec3d hop = at;
            MinecraftClient.getInstance().getServer().execute(() -> MinecraftClient.getInstance().getServer().getPlayerManager().getPlayerList().get(0).requestTeleport(hop.x, hop.y, hop.z));
        }
    }
}
