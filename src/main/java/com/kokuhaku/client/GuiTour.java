package com.kokuhaku.client;

import com.kokuhaku.game.Job;
import com.kokuhaku.screen.TicketScreen;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.util.ScreenshotRecorder;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtString;
import org.lwjgl.glfw.GLFW;

import java.util.List;
import java.util.function.Supplier;

/**
 * Developer testing only (KOKUHAKU_GUISHOTS=job,till,vending,...): once a run is going, opens each
 * named screen in turn and photographs it as gui_NAME_a.png (just opened) and gui_NAME_b.png
 * (a moment later, with the mouse over the middle), so every menu can be looked at side by side.
 */
public final class GuiTour {
    private static final String LIST = System.getenv("KOKUHAKU_GUISHOTS");
    public static final boolean ON = LIST != null;
    private static final int START = 200, EACH = 70;
    private static int ticks = 0;

    private GuiTour() {
    }

    private static Screen make(String name) {
        return switch (name) {
            case "job" -> new com.kokuhaku.screen.JobScreen(Job.KONBINI, 2300);
            case "joblib" -> new com.kokuhaku.screen.JobScreen(Job.LIBRARY, 300);
            case "till" -> new com.kokuhaku.screen.TillScreen(Job.KONBINI);
            case "tillkiosk" -> new com.kokuhaku.screen.TillScreen(Job.KIOSK);
            case "tilllib" -> new com.kokuhaku.screen.TillScreen(Job.LIBRARY);
            case "vending" -> new com.kokuhaku.screen.VendingScreen(250);
            case "note" -> new com.kokuhaku.screen.NoteScreen(null, List.of("Aoi", "Someone"));
            case "ticket" -> new TicketScreen(1, 640, 8 * 60 + 5, 8 * 60 + 20, List.of(
                    new TicketScreen.Stop("Chinetsu-Kita", "ちねつきた", "Chinetsu-Kita", 160, 4),
                    new TicketScreen.Stop("Chinetsu", "ちねつ", "Chinetsu", 0, 0),
                    new TicketScreen.Stop("Tanohara", "たのはら", "Tanohara", 210, 7),
                    new TicketScreen.Stop("Minami", "みなみ", "Minami", 880, 15)), -1);
            case "timetable" -> new com.kokuhaku.screen.TimetableScreen();
            case "radio" -> new com.kokuhaku.screen.RadioScreen(true);
            case "headphones" -> new com.kokuhaku.screen.HeadphonesScreen();
            case "hoop" -> new com.kokuhaku.screen.HoopScreen(1);
            case "grab" -> new com.kokuhaku.screen.GrabScreen(12, 40f);
            case "practical" -> new com.kokuhaku.screen.PracticalScreen(false, 1);
            case "kitchen" -> new com.kokuhaku.screen.PracticalScreen(true, 1);
            case "lesson" -> {
                var r = new java.util.Random(7);
                yield new com.kokuhaku.screen.LessonScreen(com.kokuhaku.game.Lessons.toNbt("History", com.kokuhaku.game.Lessons.intro("History", r), com.kokuhaku.game.Lessons.make("History", r, List.of(0, 1, 2), 0), true));
            }
            case "party" -> {
                Party.code = "";
                yield new com.kokuhaku.screen.PartyScreen(null);
            }
            case "partycode" -> {
                Party.code = "KK7-Q2XF-M9WD";
                yield new com.kokuhaku.screen.PartyScreen(null);
            }
            case "profile" -> {
                var me = MinecraftClient.getInstance().player;
                yield new com.kokuhaku.screen.ProfileScreen(null, new Party.Member(me.getUuid(), me.getName().getString(), true, false, 7, 3, 1 | 2 | 16));
            }
            case "quit" -> new com.kokuhaku.screen.QuitScreen(null);
            case "settings" -> new com.kokuhaku.screen.SettingsScreen(null);
            case "howto" -> new com.kokuhaku.screen.HowToPlayScreen(null);
            case "difficulty" -> new com.kokuhaku.screen.DifficultyScreen(null);
            case "reel" -> new com.kokuhaku.screen.ReelScreen("Day 1\nShe watched you walk in.\nDay 2\nShe sat behind you.", () -> {
            });
            case "walk" -> new com.kokuhaku.screen.WalkScreen() {
                @Override
                public void tick() {
                }
            };
            case "dialogue" -> new com.kokuhaku.screen.DialogueScreen(talk());
            case "bag" -> new com.kokuhaku.screen.BagScreen(bag());
            case "endings" -> new com.kokuhaku.screen.EndingsScreen();
            // "howto12": the guide's second section (0 Basics, 1 Multiplayer, 2 Modes), its third page.
            default -> name.matches("howto\\d\\d") ? com.kokuhaku.screen.HowToPlayScreen.at(name.charAt(5) - '0', name.charAt(6) - '0') : null;
        };
    }

    private static NbtCompound bag() {
        NbtCompound nbt = new NbtCompound();
        NbtList clues = new NbtList();
        String[][] said = {{"0", "Under your door, day 4: \"I like the way you hold your pen.\"", "", "4"},
                {"1", "She has a little scar on the back of her left hand. She says it was a cat.", "Kenji", "3"},
                {"2", "Aoi was at cram school until nine on Tuesday. Her mum picked her up.", "Hana", "3"},
                {"4", "Someone's been standing at the end of your street after dark.", "", "2"},
                {"1", "She's in the photography club, and she's always got her camera.", "Mio", "1"}};
        for (String[] c : said) {
            NbtCompound clue = new NbtCompound();
            clue.putInt("Kind", Integer.parseInt(c[0]));
            clue.putString("Text", c[1]);
            clue.putString("From", c[2]);
            clue.putInt("Day", Integer.parseInt(c[3]));
            clues.add(clue);
        }
        nbt.put("Clues", clues);
        NbtList girls = new NbtList();
        for (String n : new String[]{"Aoi Sato", "Hana Mori", "Mio Ueda"}) {
            NbtCompound g = new NbtCompound();
            g.putString("Name", n);
            girls.add(g);
        }
        nbt.put("Girls", girls);
        nbt.putInt("Guesses", 3);
        nbt.putInt("Fits", 6);
        nbt.putBoolean("CanAsk", true);
        return nbt;
    }

    private static NbtCompound talk() {
        NbtCompound nbt = new NbtCompound();
        nbt.putString("Name", "Aoi Sato");
        nbt.putString("Line", "You're the new one, aren't you? I sit by the window. You can sit by me if you like.");
        NbtList options = new NbtList();
        options.add(NbtString.of("Sure."));
        options.add(NbtString.of("Who sits behind you?"));
        options.add(NbtString.of("Bye."));
        nbt.put("Options", options);
        nbt.putInt("Student", -5);
        return nbt;
    }

    /** How long each screen stays up, in ticks: a played-through till needs a while. */
    private static int length(String name) {
        return name.endsWith("end") ? 300 : EACH;
    }

    /** Once a tick while a run is going. */
    public static void tick(MinecraftClient client) {
        if (!ON || !ClientRun.active) return;
        ticks++;
        String[] names = LIST.split(",");
        int at = ticks - START;
        if (at < 0) return;
        int index = 0;
        while (index < names.length && at >= length(names[index])) at -= length(names[index++]);
        if (index >= names.length) {
            if (at == 0) com.kokuhaku.Kokuhaku.LOG.info("GUITOUR done");
            return;
        }
        String name = names[index];
        int step = at;
        String base = name.replaceAll("(hit|end)$", "");
        int w = client.getWindow().getWidth(), h = client.getWindow().getHeight();
        if (step == 0) {
            Screen screen = make(base);
            if (screen != null) client.setScreen(screen);
            GLFW.glfwSetCursorPos(client.getWindow().getHandle(), 4, 4);
        }
        Screen now = client.currentScreen;
        if (step == 1 && now instanceof com.kokuhaku.screen.WalkScreen walk) walk.show(talk());
        // Played: the first key pressed now and then, right or wrong as it falls.
        if (name.endsWith("hit") && step == 34 && now != null) now.keyPressed(GLFW.GLFW_KEY_1, 0, 0);
        if (name.endsWith("hit") && step == 36) shot(client, name + "_hit");
        if (name.endsWith("end")) {
            if (step % 14 == 10 && step < 230 && now != null) now.keyPressed(GLFW.GLFW_KEY_1 + step / 14 % 6, 0, 0);
            if (step == 250) shot(client, name + "_slip");
            if (step == 280) shot(client, name + "_slip2");
            return;
        }
        if (step == 30) shot(client, name + "_a");
        // The mouse to the middle and a little down, where most screens keep their buttons.
        if (step == 40) GLFW.glfwSetCursorPos(client.getWindow().getHandle(), w / 2.0, h * 0.58);
        if (step == 60) shot(client, name + "_b");
    }

    private static void shot(MinecraftClient client, String name) {
        ScreenshotRecorder.saveScreenshot(client.runDirectory, "gui_" + name + ".png", client.getFramebuffer(), text -> {
        });
    }
}
