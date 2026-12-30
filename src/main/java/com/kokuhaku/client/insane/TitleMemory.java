package com.kokuhaku.client.insane;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.KokuhakuClient;
import com.kokuhaku.client.GameSettings;
import com.kokuhaku.client.MenuScene;
import com.kokuhaku.client.Party;
import com.kokuhaku.client.ui.Ease;
import com.kokuhaku.client.ui.Theme;
import com.kokuhaku.client.ui.UiSounds;
import com.kokuhaku.entity.StudentEntity;
import com.kokuhaku.screen.KokuhakuTitleScreen;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ClickableWidget;
import net.minecraft.text.Text;
import net.minecraft.util.Util;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Properties;
import java.util.Random;

/**
 * After you die, the title screen is different the next time, once. Kept on disk, so it waits for you even if you
 * quit straight after. One of, in turn:
 * <ul>
 * <li>TURNED: the girl in the menu is nearer than she should be, and turned full on to you, and her eyes don't follow
 *     the mouse. On her first spin she's back where she was.</li>
 * <li>LABEL: one of the buttons says something else, for a second.</li>
 * <li>WHISPER: someone whispers, close, and the words come and go under the menu.</li>
 * </ul>
 * Developer testing only: KOKUHAKU_REMEMBER=turned|label|whisper plays that one every time the title comes up.
 */
public final class TitleMemory {
    private enum Variant { TURNED, LABEL, WHISPER }

    private static final String FILE = "kokuhaku-remembers.properties";
    /** TURNED: how much nearer she is, and the soonest and latest she can go back. */
    private static final double NEARER = 0.4;
    private static final long TURNED_LEAST_MS = 5200, TURNED_MOST_MS = 11000, NO_GIRL_MS = 3000;
    /** LABEL: when, and for how long. */
    private static final long LABEL_AT_MS = 4300, LABEL_FOR_MS = 900;
    /** WHISPER: when, and how long the words take to come and go. */
    private static final long WHISPER_AT_MS = 3600, WORDS_MS = 2600;
    private static final Map<String, String> WRONG = Map.of("Play Game", "Come Back", "How to Play", "How to Hide", "Settings", "Stay");
    private static final Random RANDOM = new Random();

    private static boolean loaded = false, pending = false;
    private static int next = 0;

    private static Variant playing = null;
    private static long started;
    private static boolean whispered;
    // TURNED: where she was, to put her back.
    private static StudentEntity girl;
    private static Vec3d herPos;
    private static float herBody, herHead, herYaw, herPitch;
    // LABEL: which button, and what it really says.
    private static ClickableWidget wrongButton;
    private static Text rightLabel;
    private static boolean labelDone;

    private TitleMemory() {
    }

    static void init() {
        ScreenEvents.AFTER_INIT.register((client, screen, w, h) -> {
            if (!(screen instanceof KokuhakuTitleScreen)) return;
            if (playing == null) begin(client);
            if (playing == null) return;
            ScreenEvents.afterRender(screen).register((s, context, mouseX, mouseY, delta) -> frame(client, s, context));
            // Off the title (to the posters, a party, the game): whatever's wrong is put right, and that's it.
            ScreenEvents.remove(screen).register(s -> stop());
        });
    }

    private static void stop() {
        if (playing == null) return;
        putBack();
        if (wrongButton != null) wrongButton.setMessage(rightLabel);
        wrongButton = null;
        playing = null;
    }

    /** You died: the title will remember. */
    public static void died() {
        load();
        if (pending) return;
        pending = true;
        save();
    }

    private static void begin(MinecraftClient client) {
        load();
        String forced = System.getenv("KOKUHAKU_REMEMBER");
        Variant v = null;
        if (forced != null) {
            for (Variant each : Variant.values()) if (each.name().equalsIgnoreCase(forced.trim())) v = each;
        } else if (pending && !Party.isGuest(client)) {
            v = Variant.values()[Math.floorMod(next, Variant.values().length)];
            pending = false;
            next++;
            save();
        }
        if (v == null) return;
        playing = v;
        started = Util.getMeasuringTimeMs();
        whispered = false;
        girl = null;
        wrongButton = null;
        labelDone = false;
        Kokuhaku.LOG.info("The title remembers: {}", v);
    }

    private static void frame(MinecraftClient client, Screen screen, DrawContext context) {
        if (playing == null || client.currentScreen != screen) return;
        long t = Util.getMeasuringTimeMs() - started;
        switch (playing) {
            case TURNED -> turned(client, t);
            case LABEL -> label(screen, context, t);
            case WHISPER -> whisper(context, screen, t);
        }
    }

    // ------------------------------------------------------------------------------------------ turned

    private static void turned(MinecraftClient client, long t) {
        StudentEntity her = MenuScene.girl(client);
        if (girl == null) {
            if (her == null) {
                // No girl in the room after all: something else remembers instead.
                if (t > NO_GIRL_MS) {
                    playing = Variant.WHISPER;
                    started = Util.getMeasuringTimeMs() - WHISPER_AT_MS + 400;
                }
                return;
            }
            girl = her;
            herPos = her.getPos();
            herBody = her.bodyYaw;
            herHead = her.headYaw;
            herYaw = her.getYaw();
            herPitch = her.getPitch();
        }
        // Back where she was on her first spin, where it can't be seen, or in any case after a while.
        boolean over = t >= TURNED_LEAST_MS && com.kokuhaku.client.MenuScene.cycle().glitching() || t >= TURNED_MOST_MS || her != girl || girl.isRemoved();
        if (over) {
            putBack();
            playing = null;
            return;
        }
        Vec3d cam = client.gameRenderer.getCamera().getPos();
        Vec3d toCam = cam.subtract(herPos);
        Vec3d at = herPos.add(toCam.x * NEARER, 0, toCam.z * NEARER);
        girl.setPos(at.x, at.y, at.z);
        girl.lastRenderX = girl.prevX = at.x;
        girl.lastRenderY = girl.prevY = at.y;
        girl.lastRenderZ = girl.prevZ = at.z;
        Vec3d look = cam.subtract(girl.getEyePos());
        float yaw = (float) (MathHelper.atan2(look.z, look.x) * MathHelper.DEGREES_PER_RADIAN) - 90f;
        float pitch = MathHelper.clamp((float) -(MathHelper.atan2(look.y, look.horizontalLength()) * MathHelper.DEGREES_PER_RADIAN), -40f, 40f);
        girl.bodyYaw = girl.prevBodyYaw = yaw;
        girl.headYaw = girl.prevHeadYaw = yaw;
        girl.setYaw(yaw);
        girl.prevYaw = yaw;
        girl.setPitch(pitch);
        girl.prevPitch = pitch;
    }

    private static void putBack() {
        if (girl == null || girl.isRemoved()) return;
        girl.setPos(herPos.x, herPos.y, herPos.z);
        girl.lastRenderX = girl.prevX = herPos.x;
        girl.lastRenderY = girl.prevY = herPos.y;
        girl.lastRenderZ = girl.prevZ = herPos.z;
        girl.bodyYaw = girl.prevBodyYaw = herBody;
        girl.headYaw = girl.prevHeadYaw = herHead;
        girl.setYaw(herYaw);
        girl.prevYaw = herYaw;
        girl.setPitch(herPitch);
        girl.prevPitch = herPitch;
        girl = null;
    }

    // ------------------------------------------------------------------------------------------ label

    private static void label(Screen screen, DrawContext context, long t) {
        if (t < LABEL_AT_MS) return;
        if (wrongButton == null && !labelDone) {
            java.util.List<ClickableWidget> could = new java.util.ArrayList<>();
            for (ClickableWidget b : Screens.getButtons(screen)) {
                String says = b.getMessage().getString();
                if (WRONG.containsKey(says) || says.startsWith("Continue")) could.add(b);
            }
            if (could.isEmpty()) {
                playing = null;
                return;
            }
            wrongButton = could.get(RANDOM.nextInt(could.size()));
            rightLabel = wrongButton.getMessage();
            String says = rightLabel.getString();
            String wrong = says.startsWith("Continue") ? "Continue  \u00b7  Day 31" : WRONG.get(says);
            wrongButton.setMessage(KokuhakuClient.menuText(wrong));
            UiSounds.play("kokuhaku:v2.static_burst", 0.2f, 1.5f);
        }
        if (wrongButton == null) return;
        long into = t - LABEL_AT_MS;
        // A tear across it as it goes wrong, and again as it comes right.
        // Not in Photosensitive mode: there the label just changes.
        GameSettings.load();
        if (!GameSettings.photosafe && (into < 90 || into > LABEL_FOR_MS - 90 && into < LABEL_FOR_MS)) {
            int x = wrongButton.getX(), y = wrongButton.getY(), w = wrongButton.getWidth(), h = wrongButton.getHeight();
            for (int i = 0; i < 3; i++) {
                int band = y + RANDOM.nextInt(Math.max(1, h));
                int slide = RANDOM.nextInt(9) - 4;
                context.fill(x + slide, band, x + w + slide, band + 1 + RANDOM.nextInt(2), RANDOM.nextBoolean() ? 0x60E0283C : 0x50000000);
            }
        }
        if (into >= LABEL_FOR_MS) {
            wrongButton.setMessage(rightLabel);
            wrongButton = null;
            labelDone = true;
            playing = null;
        }
    }

    // ------------------------------------------------------------------------------------------ whisper

    private static void whisper(DrawContext context, Screen screen, long t) {
        if (t < WHISPER_AT_MS) return;
        if (!whispered) {
            whispered = true;
            UiSounds.play("kokuhaku:v2.whisper", 1f, 0.9f);
        }
        float p = (t - WHISPER_AT_MS) / (float) WORDS_MS;
        if (p >= 1f) {
            playing = null;
            return;
        }
        float a = Ease.bump(p) * 0.6f;
        if (a <= 0.02f) return;
        var m = context.getMatrices();
        m.push();
        m.translate(screen.width / 2f, screen.height - 46, 0);
        m.scale(1.3f, 1.3f, 1f);
        context.drawCenteredTextWithShadow(MinecraftClient.getInstance().textRenderer, KokuhakuClient.menuText("you came back."), 0, 0, Theme.alpha(Theme.HER_DEEP, a));
        m.pop();
    }

    // ------------------------------------------------------------------------------------------ on disk

    private static Path file() {
        return MinecraftClient.getInstance().runDirectory.toPath().resolve(FILE);
    }

    private static void load() {
        if (loaded) return;
        loaded = true;
        Properties p = new Properties();
        if (!Files.exists(file())) return;
        try (Reader in = Files.newBufferedReader(file())) {
            p.load(in);
            pending = Boolean.parseBoolean(p.getProperty("pending", "false"));
            next = Integer.parseInt(p.getProperty("next", "0").trim());
        } catch (IOException | NumberFormatException e) {
            Kokuhaku.LOG.warn("Couldn't read what the title remembers: {}", e.getMessage());
        }
    }

    private static void save() {
        Properties p = new Properties();
        p.setProperty("pending", Boolean.toString(pending));
        p.setProperty("next", Integer.toString(next));
        try (Writer out = Files.newBufferedWriter(file())) {
            p.store(out, "What the title screen remembers");
        } catch (IOException e) {
            Kokuhaku.LOG.warn("Couldn't save what the title remembers: {}", e.getMessage());
        }
    }
}
