package com.kokuhaku.screen;

import com.kokuhaku.KokuhakuClient;
import com.kokuhaku.client.GameSettings;
import com.kokuhaku.client.Voice;
import com.kokuhaku.client.ui.Anim;
import com.kokuhaku.client.ui.AnimatedButton;
import com.kokuhaku.client.ui.Ease;
import com.kokuhaku.client.ui.Theme;
import com.kokuhaku.client.ui.UiSounds;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.option.SimpleOption;
import net.minecraft.sound.SoundCategory;
import net.minecraft.text.Text;
import net.minecraft.util.math.MathHelper;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Under How to Play: Display, Audio and Shaders. Each setting on a row of its own,
 * its name on the left and what it's set to on the right; click a row to change
 * it and the new value turns over in place. A line under the tabs slides to the
 * one you're on, and a word about whatever's under the mouse sits at the bottom.
 */
public class SettingsScreen extends Screen implements Motion.Rises {
    private enum Tab { DISPLAY("Display"), AUDIO("Audio"), SHADER("Shaders");

        final String label;

        Tab(String label) {
            this.label = label;
        }
    }

    private static final int MOST = 300, TAB_W = 70, TAB_Y = 36, LIST_ROW = 13;

    private final Screen parent;
    private Tab tab = Tab.DISPLAY;
    /** Which dropdown's open: 1 speakers, 2 microphone, 0 neither. */
    private int open = 0;
    private String note = "";
    /** The tab changed since the last layout, so its rows come in again. */
    private boolean tabChanged = false;
    /** The line under the tabs, chasing the one that's picked. */
    private final Anim.Follow lineX = new Anim.Follow(Float.NaN, 14f), lineW = new Anim.Follow(0f, 14f);
    /** The panel's bottom edge, easing to fit however many rows there are. */
    private final Anim.Follow panelBottom = new Anim.Follow(Float.NaN, 12f);
    private final List<AnimatedButton> tabs = new ArrayList<>();
    private final List<Row> rows = new ArrayList<>();
    /** What the row under the mouse is for, found as the rows are drawn. */
    private String hint;

    public SettingsScreen(Screen parent) {
        super(KokuhakuClient.menuText("Settings"));
        this.parent = parent;
    }

    // ---- Layout ----------------------------------------------------------------------------

    private int wide() {
        return Math.min(MOST, width - 48);
    }

    private int left() {
        return width / 2 - wide() / 2;
    }

    /** Where the rows start: tighter on a short window. */
    private int top() {
        return height < 240 ? 54 : 62;
    }

    /** The step from one row to the next: as roomy as fits, never so tight the words touch. */
    private int step() {
        int most = switch (tab) {
            case DISPLAY -> 6;
            case AUDIO -> 4;
            case SHADER -> 3;
        };
        return MathHelper.clamp((height - top() - 46) / most, 15, 22);
    }

    // ---- Rows ------------------------------------------------------------------------------

    /** A setting: its name, what it's set to on the right, and a word about it. */
    private final class Row extends AnimatedButton {
        final Supplier<String> value;
        final String about;
        private String shown = null, was = null;
        private long changed = 0L;

        Row(int x, int y, int w, int h, String label, Supplier<String> value, String about, PressAction press) {
            super(x, y, w, h, KokuhakuClient.menuText(label), press);
            this.value = value;
            this.about = about;
        }

        @Override
        protected void renderButton(DrawContext context, int mouseX, int mouseY, float delta) {
            super.renderButton(context, mouseX, mouseY, delta);
            if (isSelected()) hint = about;
            if (value == null) return;
            String now = value.get();
            if (shown == null) shown = now;
            if (!now.equals(shown)) {
                // The old value lifts away and the new one comes up from under it.
                was = shown;
                shown = now;
                changed = Anim.now();
            }
            float a = entered() * alpha;
            if (a <= 0.01f) return;
            float t = Ease.outCubic((Anim.now() - changed) / 260f);
            int right = getX() + getWidth() - 4, y = getY() + (getHeight() - 9) / 2;
            int colour = active ? Theme.mix(Theme.PAPER_DIM, Theme.BLOOD_BRIGHT, hovered()) : Theme.GONE;
            context.enableScissor(getX(), getY(), getX() + getWidth(), getY() + getHeight());
            if (was != null && t < 1f) {
                Text old = KokuhakuClient.menuText(was);
                context.drawTextWithShadow(textRenderer, old, right - textRenderer.getWidth(old), Math.round(y - 7 * t), Theme.alpha(colour, a * (1f - t)));
            }
            Text text = KokuhakuClient.menuText(shown);
            context.drawTextWithShadow(textRenderer, text, right - textRenderer.getWidth(text), Math.round(y + 7 * (1f - t)), Theme.alpha(colour, a * Math.min(1f, t * 1.4f)));
            context.disableScissor();
        }
    }

    /** A bar you can click or drag along. */
    private final class Bar extends AnimatedButton {
        private final Supplier<Double> get;
        private final Consumer<Double> set;
        private final Anim.Follow fill = new Anim.Follow(Float.NaN, 16f);
        private final String about;

        Bar(int x, int y, int w, int h, String label, String about, Supplier<Double> get, Consumer<Double> set) {
            super(x, y, w, h, KokuhakuClient.menuText(label), b -> {
            });
            this.get = get;
            this.set = set;
            this.about = about;
        }

        private int trackLeft() {
            return getX() + getWidth() / 2;
        }

        private int trackRight() {
            return getX() + getWidth() - 34;
        }

        private void at(double mouseX) {
            set.accept(MathHelper.clamp((mouseX - trackLeft()) / (double) (trackRight() - trackLeft()), 0, 1));
        }

        @Override
        public void onClick(double mouseX, double mouseY) {
            at(mouseX);
        }

        @Override
        protected void onDrag(double mouseX, double mouseY, double deltaX, double deltaY) {
            at(mouseX);
        }

        @Override
        public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
            // Left and right nudge it along, for the keyboard and controllers.
            if (isFocused() && (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_LEFT || keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_RIGHT)) {
                double v = get.get() + (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_LEFT ? -0.05 : 0.05);
                set.accept(MathHelper.clamp(Math.round(v * 20) / 20.0, 0, 1));
                return true;
            }
            return super.keyPressed(keyCode, scanCode, modifiers);
        }

        @Override
        public void playDownSound(net.minecraft.client.sound.SoundManager soundManager) {
            UiSounds.play("kokuhaku:v2.ui_hover", 0.35f, 1.2f);
        }

        @Override
        protected void renderButton(DrawContext context, int mouseX, int mouseY, float delta) {
            super.renderButton(context, mouseX, mouseY, delta);
            if (isSelected()) hint = about;
            float a = entered() * alpha;
            if (a <= 0.01f) return;
            float v = (float) (double) get.get();
            if (Float.isNaN(fill.get())) fill.snap(v);
            float f = fill.update(v);
            float h = hovered();
            int left = trackLeft(), right = trackRight(), mid = getY() + getHeight() / 2;
            track(context, left, mid - 1, right, mid + 2, Theme.alpha(0xFF2A2226, a));
            int end = left + Math.round((right - left) * f);
            if (end > left) Ui.hGradient(context, left, mid - 1, end, mid + 2, Theme.alpha(Theme.BLOOD_DARK, a), Theme.alpha(Theme.mix(Theme.BLOOD, Theme.BLOOD_BRIGHT, h), a));
            // The knob: a small diamond that grows a little under the mouse.
            if (h > 0.05f) Ui.glow(context, end, mid + 0.5f, 6 + 4 * h, 5 + 3 * h, Theme.alpha(0x40E0283C, a * h));
            Ui.diamond(context, end, mid, Theme.alpha(Theme.mix(Theme.PAPER_DIM, Theme.PAPER, h), a));
            Text pct = Text.literal(Math.round(v * 100) + "%");
            context.drawTextWithShadow(textRenderer, pct, getX() + getWidth() - 4 - textRenderer.getWidth(pct), getY() + (getHeight() - 9) / 2, Theme.alpha(Theme.mix(Theme.MUTED, Theme.PAPER_DIM, h), a));
        }
    }

    private static void track(DrawContext context, int l, int t, int r, int b, int argb) {
        com.kokuhaku.client.ui.Panel.rounded(context, l, t, r, b, 1, argb);
    }

    private Row row(int line, String label, Supplier<String> value, String about, Runnable click) {
        return row(line, label, value, about, click, false);
    }

    /** relayout: the click changes what rows there are, so the screen's laid out again. */
    private Row row(int line, String label, Supplier<String> value, String about, Runnable click, boolean relayout) {
        Row r = new Row(left(), top() + line * step(), wide(), Math.min(18, step() - 2), label, value, about, b -> {
            click.run();
            if (relayout) clearAndInit();
        });
        rows.add(r);
        return addDrawableChild(r);
    }

    private void bar(int line, String label, String about, SimpleOption<Double> option) {
        addDrawableChild(new Bar(left(), top() + line * step(), wide(), Math.min(18, step() - 2), label, about, option::getValue, v -> {
            option.setValue(v);
            client.options.write();
        }));
    }

    private static String onOff(boolean on) {
        return on ? "On" : "Off";
    }

    // ---- Screen ----------------------------------------------------------------------------

    @Override
    protected void init() {
        rows.clear();
        tabs.clear();
        int x = width / 2 - (Tab.values().length * TAB_W) / 2;
        for (Tab t : Tab.values()) {
            Text label = KokuhakuClient.menuText(t.label);
            int w = textRenderer.getWidth(label) + 14;
            AnimatedButton b = addDrawableChild(new AnimatedButton(x + t.ordinal() * TAB_W + (TAB_W - w) / 2, TAB_Y, w, 16, label, btn -> {
                if (tab == t) return;
                tab = t;
                open = 0;
                note = "";
                tabChanged = true;
                UiSounds.play("kokuhaku:v2.ui_page", 0.35f, 1f);
                clearAndInit();
            }));
            tabs.add(b);
        }
        Text back = KokuhakuClient.menuText("Back");
        int bw = textRenderer.getWidth(back) + 16;
        addDrawableChild(new AnimatedButton(width / 2 - bw / 2, height - 26, bw, 18, back, b -> close()));
        int before = children().size();
        switch (tab) {
            case DISPLAY -> display();
            case AUDIO -> audio();
            case SHADER -> shader();
        }
        if (tabChanged) {
            // A new tab: its rows come in, quickly, one after another.
            int i = 0;
            for (var child : children().subList(before, children().size())) if (child instanceof AnimatedButton b) b.entrance(i++, 0, 30);
            tabChanged = false;
        }
        Motion.stagger(this, children(), 120);
    }

    private void display() {
        row(0, "Window", () -> GameSettings.windowMode.label, "How the game sits on your screen.", () -> {
            GameSettings.WindowMode[] all = GameSettings.WindowMode.values();
            GameSettings.windowMode = all[(GameSettings.windowMode.ordinal() + 1) % all.length];
            GameSettings.applyWindow(client);
            GameSettings.save();
        });
        row(1, "No blood", () -> onOff(GameSettings.noBlood), "Nothing red where someone's been hurt.", () -> {
            GameSettings.noBlood = !GameSettings.noBlood;
            GameSettings.save();
            if (client.worldRenderer != null) client.worldRenderer.reload();
        });
        row(2, "VSync", () -> onOff(client.options.getEnableVsync().getValue()), "Matches the frame rate to your screen. Off can tear, but answers quicker.", () -> {
            client.options.getEnableVsync().setValue(!client.options.getEnableVsync().getValue());
            client.options.write();
        });
        row(3, "View bobbing", () -> onOff(client.options.getBobView().getValue()), "The view rises and falls as you walk.", () -> {
            client.options.getBobView().setValue(!client.options.getBobView().getValue());
            client.options.write();
        });
        row(4, "Scares", () -> GameSettings.scares.label, "Calm softens the frights. Insane doesn't hold back.", () -> {
            GameSettings.Scares[] all = GameSettings.Scares.values();
            GameSettings.scares = all[(GameSettings.scares.ordinal() + 1) % all.length];
            GameSettings.save();
        });
        row(5, "Photosensitive mode", () -> onOff(GameSettings.photosafe), "No sudden flashes: they fade in and out instead.", () -> {
            GameSettings.photosafe = !GameSettings.photosafe;
            GameSettings.save();
        });
    }

    private static String shortName(String device) {
        if (device.isEmpty()) return "Default";
        return device.replace("OpenAL Soft on ", "");
    }

    /** The label and, if it's open, everything you could pick. */
    private int dropdown(int line, int which, String label, String current, List<String> names, Consumer<String> pick) {
        String about = which == 1 ? "Where the game's sound comes out." : "What your party hears you through.";
        row(line, label, () -> shortName(current) + (open == which ? "  ^" : "  v"), about, () -> open = open == which ? 0 : which, true);
        if (open != which) return line + 1;
        int y = top() + (line + 1) * step() - 4;
        int i = 0;
        for (String name : names) {
            String shown = shortName(name);
            AnimatedButton b = new AnimatedButton(left() + 10, y, wide() - 10, LIST_ROW - 1,
                    KokuhakuClient.menuText(textRenderer.trimToWidth((name.equals(current) ? "> " : "") + shown, wide() - 30)), btn -> {
                pick.accept(name);
                open = 0;
                clearAndInit();
            });
            // The list drops open, one name after another.
            addDrawableChild(b.entrance(i++, 0, 25));
            y += LIST_ROW;
        }
        return line + 1 + (names.size() * LIST_ROW + step() - 1) / step();
    }

    private void audio() {
        bar(0, "Master volume", "Everything at once.", client.options.getSoundVolumeOption(SoundCategory.MASTER));
        bar(1, "Voices", "Your party's voices.", client.options.getSoundVolumeOption(SoundCategory.VOICE));
        List<String> speakers = new ArrayList<>(List.of(""));
        speakers.addAll(client.getSoundManager().getSoundDevices());
        String current = client.options.getSoundDevice().getValue();
        int next = dropdown(2, 1, "Speakers", current.equals("") ? "" : current, speakers, name -> {
            client.options.getSoundDevice().setValue(name);
            client.options.write();
            client.getSoundManager().reloadSounds();
        });
        List<String> mics = new ArrayList<>(List.of(""));
        mics.addAll(Voice.microphones());
        dropdown(next, 2, "Microphone", GameSettings.microphone, mics, name -> {
            GameSettings.microphone = name;
            GameSettings.save();
            Voice.restartMicrophone();
        });
    }

    private void shader() {
        row(0, "Visuals", () -> GameSettings.visuals.label, "The film grain, the colour and the dark at the edges.", () -> {
            GameSettings.Visuals[] all = GameSettings.Visuals.values();
            GameSettings.visuals = all[(GameSettings.visuals.ordinal() + 1) % all.length];
            GameSettings.save();
        });
        int line = 1;
        // Only when someone's added Iris themselves: the game doesn't come with it.
        if (FabricLoader.getInstance().isModLoaded("iris")) {
            row(line++, "Shader pack", () -> onOff(GameSettings.shadersOn()), "Your own Iris shader pack, if you've installed one.", () -> {
                boolean on = GameSettings.shadersOn();
                if (!GameSettings.setShaders(!on)) note = "Shaders aren't available here.";
                else if (!on && !GameSettings.shaderPackRunning()) note = "Switched on, but there's no shader pack installed to run.";
                else note = "";
            });
        }
        row(line, "Quality", () -> GameSettings.quality.label, "How far you can see. Lower runs smoother.", () -> {
            GameSettings.Quality[] all = GameSettings.Quality.values();
            GameSettings.quality = all[(GameSettings.quality.ordinal() + 1) % all.length];
            GameSettings.save();
            GameSettings.applyQuality(client);
        });
    }

    @Override
    public void close() {
        Motion.back(parent);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        Ui.backdrop(context, this);
        float in = Motion.in(this);
        Ui.heading(context, textRenderer, title, width / 2, 12, height < 240 ? 1.6f : 2f, in);
        // The rows sit on a panel, under the tabs; it eases to fit them.
        int lowest = top() + step();
        for (var child : children()) {
            if (child instanceof AnimatedButton b && !tabs.contains(b) && b.getY() >= top() - 4 && b.getY() < height - 30) lowest = Math.max(lowest, b.getY() + b.getHeight());
        }
        float wantBottom = Math.min(height - 32, lowest + 10);
        if (Float.isNaN(panelBottom.get())) panelBottom.snap(wantBottom);
        int bottom = Math.round(panelBottom.update(wantBottom));
        Ui.panel(context, left() - 12, top() - 10, left() + wide() + 12, bottom, 0.88f * in);

        // The line under the tab you're on.
        AnimatedButton on = tabs.isEmpty() ? null : tabs.get(tab.ordinal());
        if (on != null) {
            float cx = on.getX() + on.getWidth() / 2f, w = textRenderer.getWidth(on.getMessage()) + 6;
            if (Float.isNaN(lineX.get())) lineX.snap(cx);
            float x = lineX.update(cx), lw = lineW.update(w);
            Ui.fadeLine(context, x - lw / 2f - 4, x + lw / 2f + 4, TAB_Y + 15, Theme.alpha(Theme.BLOOD, on.entered()));
        }

        hint = null;
        super.render(context, mouseX, mouseY, delta);
        // What the row under the mouse is for, or the note if something went wrong.
        String below = !note.isEmpty() ? note : hint != null ? hint : "";
        int y = bottom + 6;
        // Only where there's room between the panel and Back; a note always shows.
        if (!note.isEmpty() && y + 9 > height - 28) y = height - 40;
        if (!below.isEmpty() && y + 9 <= height - 28) {
            int colour = !note.isEmpty() ? Theme.BLOOD : Theme.MUTED;
            Text t = Text.literal(textRenderer.trimToWidth(below, width - 24));
            context.drawCenteredTextWithShadow(textRenderer, t, width / 2, y, colour);
        }
    }
}
