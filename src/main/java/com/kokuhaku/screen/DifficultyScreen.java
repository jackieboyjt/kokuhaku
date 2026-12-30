package com.kokuhaku.screen;

import com.kokuhaku.Difficulty;
import com.kokuhaku.KokuhakuClient;
import com.kokuhaku.client.GameSettings;
import com.kokuhaku.client.MenuScene;
import com.kokuhaku.client.Party;
import com.kokuhaku.client.PosterWall;
import com.kokuhaku.client.ui.Anim;
import com.kokuhaku.client.ui.AnimatedButton;
import com.kokuhaku.client.ui.Ease;
import com.kokuhaku.game.Roster;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;

/**
 * Pick Easy / Medium / Hard / Impossible before starting a run, off the posters on the bedroom wall: the head turns
 * to them, and the one you look at lifts off its pins. The sticky note under them is the mode. Pick Impossible and
 * she comes and takes the rest of them down herself.
 */
public class DifficultyScreen extends Screen {
    private static final String FIND_HER = "Mode: Find Her", SURVIVE = "Mode: No One Will Save You";
    private static final String ACCOMPLICE_OFF = "Mode: Together", ACCOMPLICE_ON = "Mode: The Accomplice";
    private static boolean devoted = false, accomplice = false;
    private static final Identifier HEART = new Identifier(KokuhakuClient.MOD_ID, "textures/entity/heart.png");
    private static final String[] BEGGING = {"Please.", "Play with me.", "Just a month.", "I'll be so good to you.", "Don't go. Don't go. Don't go.", "You'll love it here.", "I've made up your room.", "You can't leave me here."};
    private static final long LINE_MS = 2600, HOVER_MS = 10_000;
    private static final int HEARTS = 12;
    /** Developer testing only: where the mouse is meant to be, in GUI pixels, when there's no real one to move. */
    public static double[] devMouse = null;
    private final Screen parent;
    private boolean begging = false;
    private long beggingSince = 0, hoverSince = 0;
    /** Picked with the keys, until the mouse moves again; -1 when it's the mouse. */
    private int keyed = -1;
    private double lastMouseX = Double.NaN, lastMouseY = Double.NaN;
    private long opened = System.currentTimeMillis();
    private AnimatedButton back;
    /** Which poster the words in the corner are about, and when they changed, so new ones slide in rather than swap. */
    private int aboutFor = -2;
    private long aboutSince = 0L;
    /** How far in the words in the corner are, for their colours. */
    private float aboutIn = 1f;

    public DifficultyScreen(Screen parent) {
        super(KokuhakuClient.menuText("Choose your difficulty"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        // A takedown that's already played out belongs to a run that never started: don't wait on it.
        if (PosterWall.finished()) PosterWall.reset();
        PosterWall.lookAtWall(true);
        PosterWall.party = !alone();
        PosterWall.noteFlipped = alone() ? devoted : accomplice;
        int x = Math.max(24, width / 12);
        back = addDrawableChild(new AnimatedButton(x, height - 34, 80, 20, KokuhakuClient.menuText("Back"), b -> close()));
        // It comes in once the head's most of the way round to the wall.
        back.entrance(0, PosterWall.look() > 0.9f ? 60 : 650);
    }

    private boolean alone() {
        return playing() <= 1;
    }

    /** Spectators only watch, so they don't make it a party. */
    private int playing() {
        return (int) Math.max(1, Party.members.stream().filter(m -> !m.spectator()).count());
    }

    private void start(Difficulty d) {
        MenuScene.start(d, devoted && alone(), accomplice && !alone());
    }

    /** Takes one off the wall. Impossible, she does herself. */
    private void choose(int i) {
        if (PosterWall.takingDown()) return;
        if (i == PosterWall.NOTE) {
            flip();
            return;
        }
        if (i < 0 || i >= Difficulty.values().length) return;
        Difficulty d = Difficulty.values()[i];
        if (d == Difficulty.IMPOSSIBLE) {
            takeDown(false);
            return;
        }
        start(d);
    }

    private void takeDown(boolean impatient) {
        begging = false;
        back.visible = false;
        PosterWall.takeDown(impatient, () -> {
            if (!GameSettings.sawPostersComeDown) {
                GameSettings.sawPostersComeDown = true;
                GameSettings.save();
            }
            start(Difficulty.IMPOSSIBLE);
        });
    }

    private void flip() {
        if (alone()) devoted = !devoted;
        else accomplice = !accomplice;
        PosterWall.noteFlipped = alone() ? devoted : accomplice;
        PosterWall.flipNote();
        client.getSoundManager().play(net.minecraft.client.sound.PositionedSoundInstance.master(net.minecraft.sound.SoundEvents.ITEM_BOOK_PAGE_TURN, 1.3f, 0.6f));
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (PosterWall.takingDown()) {
            // Once you've seen her do it, a click gets it over with.
            if (GameSettings.sawPostersComeDown) PosterWall.hurry();
            return true;
        }
        if (super.mouseClicked(mouseX, mouseY, button)) return true;
        int over = PosterWall.pick(mouseX, mouseY);
        if (button == 1) {
            close();
            return true;
        }
        if (over >= 0) {
            choose(over);
            return true;
        }
        return false;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (PosterWall.takingDown()) {
            if (GameSettings.sawPostersComeDown && (keyCode == GLFW.GLFW_KEY_ESCAPE || keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_SPACE)) PosterWall.hurry();
            return true;
        }
        int along = keyed >= 0 ? keyed : Math.max(0, PosterWall.hovered);
        switch (keyCode) {
            case GLFW.GLFW_KEY_LEFT, GLFW.GLFW_KEY_A, GLFW.GLFW_KEY_UP -> {
                keyed = keyed < 0 && PosterWall.hovered < 0 ? 0 : Math.floorMod(along - 1, PosterWall.NOTE + 1);
                return true;
            }
            case GLFW.GLFW_KEY_RIGHT, GLFW.GLFW_KEY_D, GLFW.GLFW_KEY_DOWN, GLFW.GLFW_KEY_TAB -> {
                keyed = keyed < 0 && PosterWall.hovered < 0 ? 0 : Math.floorMod(along + 1, PosterWall.NOTE + 1);
                return true;
            }
            case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER, GLFW.GLFW_KEY_SPACE -> {
                if (PosterWall.hovered >= 0) choose(PosterWall.hovered);
                return true;
            }
            case GLFW.GLFW_KEY_1, GLFW.GLFW_KEY_2, GLFW.GLFW_KEY_3, GLFW.GLFW_KEY_4 -> {
                choose(keyCode - GLFW.GLFW_KEY_1);
                return true;
            }
            case GLFW.GLFW_KEY_M -> {
                flip();
                return true;
            }
            default -> {
                return super.keyPressed(keyCode, scanCode, modifiers);
            }
        }
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return !PosterWall.takingDown();
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    @Override
    public void close() {
        PosterWall.lookAtWall(false);
        PosterWall.hovered = -1;
        // The party turns back round with you.
        PosterWall.share();
        client.setScreen(parent);
    }

    @Override
    public void tick() {
        PosterWall.share();
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        if (devMouse != null) {
            mouseX = (int) devMouse[0];
            mouseY = (int) devMouse[1];
        }
        long now = System.currentTimeMillis();
        if (mouseX != lastMouseX || mouseY != lastMouseY) {
            if (!Double.isNaN(lastMouseX)) keyed = -1;
            lastMouseX = mouseX;
            lastMouseY = mouseY;
        }
        boolean tearing = PosterWall.takingDown();
        if (!tearing) PosterWall.hovered = keyed >= 0 ? keyed : PosterWall.pick(mouseX, mouseY);
        int hovered = PosterWall.hovered;
        float in = PosterWall.look();
        float shown = Ui.easeOut(Math.max(0f, (in - 0.55f) / 0.45f));

        // Dark round the edges, and a little more along the bottom and the left where the words go.
        Ui.vignette(context, width, height, 0.6f);
        context.fillGradient(0, height - height / 3, width, height, 0x00000000, Ui.fade(0xB0050306, shown));
        context.fillGradient(0, 0, width, 64, Ui.fade(0x90050306, shown), 0x00050306);
        Ui.hGradient(context, 0, 0, width * 0.35f, height, Ui.fade(0x70050306, shown), 0x00050306);

        // She wants you to pick the one she likes, and she'll ask until you do.
        if (!tearing && devoted && alone() && hovered == Difficulty.IMPOSSIBLE.ordinal()) {
            if (!begging) {
                begging = true;
                beggingSince = now;
            }
            if (hoverSince == 0) hoverSince = now;
            if (now - hoverSince > HOVER_MS) takeDown(true);
        } else if (!tearing) {
            begging = false;
            hoverSince = 0;
        }

        int x = Math.max(24, width / 12);
        if (!tearing) {
            // The title slides in from the left as the wall comes round, and its line draws out after it.
            context.getMatrices().push();
            context.getMatrices().translate(-(1f - shown) * 14f, 0, 0);
            context.drawTextWithShadow(textRenderer, title, x, 20, Ui.fade(0xFFE8E2E4, shown));
            context.getMatrices().pop();
            float line = Ease.inOutCubic((shown - 0.25f) / 0.75f);
            if (line > 0f) Ui.trailLine(context, x, x + 170 * line, 31, Ui.fade(0xC0E0283C, shown));
            String mode = alone() ? devoted ? SURVIVE : FIND_HER : accomplice ? ACCOMPLICE_ON : ACCOMPLICE_OFF;
            Ui.small(context, textRenderer, mode + "  ·  the note changes it", x, 38, Ui.fade(0xFF8C7C80, shown), false);
            int party = playing();
            if (party > 1) {
                int extra = party - 1;
                Ui.small(context, textRenderer, "Party of " + party + ": " + Roster.girlsFor(party) + " girls, " + Roster.boysFor(party)
                        + " boys, " + party + " yanderes, +" + extra + (extra == 1 ? " guess" : " guesses"), x, 48, Ui.fade(0xFF8C7C80, shown), false);
            }
            if (hovered != aboutFor) {
                aboutFor = hovered;
                aboutSince = Anim.now();
            }
            if (hovered >= 0 && shown > 0.5f) {
                aboutIn = Ease.outCubic((Anim.now() - aboutSince) / 260f);
                context.getMatrices().push();
                context.getMatrices().translate(-(1f - aboutIn) * 10f, (1f - aboutIn) * 3f, 0);
                renderAbout(context, x, hovered);
                context.getMatrices().pop();
            }
            else if (shown > 0.5f) Ui.small(context, textRenderer, "Click a poster  ·  arrow keys and Enter  ·  Esc to go back", x, height - 52, 0xFF6C6C74, false);
            if (begging) renderBegging(context, x, now);
        } else {
            String says = PosterWall.says();
            if (says != null) {
                Text line = KokuhakuClient.menuText("\"" + says + "\"");
                context.getMatrices().push();
                context.getMatrices().translate(width / 2f, height - 44, 0);
                context.getMatrices().scale(1.5f, 1.5f, 1f);
                context.drawCenteredTextWithShadow(textRenderer, line, 0, 0, 0xFFF08098);
                context.getMatrices().pop();
            }
            if (GameSettings.sawPostersComeDown) Ui.small(context, textRenderer, "Click to skip", width - 8 - textRenderer.getWidth("Click to skip") * 3 / 4, height - 14, 0xFF5A5258, false);
        }
        back.setAlpha(shown);
        if (!tearing) super.render(context, mouseX, mouseY, delta);
    }

    /** Down in the corner: what's on the one you're looking at. */
    private void renderAbout(DrawContext context, int x, int hovered) {
        // Two lines higher while she's begging: what she's begging for goes underneath.
        int y = height - (begging ? 126 : 104);
        if (hovered == PosterWall.NOTE) {
            boolean flipped = alone() ? devoted : accomplice;
            String name = alone() ? flipped ? SURVIVE : FIND_HER : flipped ? ACCOMPLICE_ON : ACCOMPLICE_OFF;
            big(context, name.substring("Mode: ".length()), x, y, flipped ? in(0xFFE0283C) : in(0xFFE8E2E4), 1.5f);
            String[] lines = alone()
                    ? flipped ? new String[] {"Everyone knows who she is. So do you.", "Survive a month beside her.", "Stay away from everyone. No one will save you."}
                    : new String[] {"Somebody in this town left the note.", "Find out which girl she is before the month's out."}
                    : flipped ? new String[] {"One of you is secretly working for her.", "Nobody but them will know who.", "No voice chat in this mode."}
                    : new String[] {"All of you, together, against her."};
            int ly = y + 18;
            for (String line : lines) {
                context.drawTextWithShadow(textRenderer, Text.literal(line), x, ly, in(0xFF9A9AA2));
                ly += 11;
            }
            Ui.small(context, textRenderer, "Click it to turn it over  ·  M", x, ly + 3, in(0xFF6C6C74), false);
            return;
        }
        Difficulty d = Difficulty.values()[hovered];
        boolean worst = d == Difficulty.IMPOSSIBLE;
        big(context, d.label, x, y, worst ? in(0xFFE0283C) : in(0xFFE8E2E4), 2f);
        context.drawTextWithShadow(textRenderer, KokuhakuClient.menuText("\"" + PosterWall.POSTERS[hovered].line() + "\""), x, y + 22, in(0xFFF08098));
        context.drawTextWithShadow(textRenderer, Text.literal(d.description), x, y + 35, in(0xFF9A9AA2));
        if (begging) {
            context.drawTextWithShadow(textRenderer, KokuhakuClient.menuText("No One Can Save You"), x, y + 49, in(0xFFE0283C));
            context.drawTextWithShadow(textRenderer, Text.literal("She leads you everywhere. A month isn't enough."), x, y + 60, in(0xFF9A9AA2));
            context.drawTextWithShadow(textRenderer, Text.literal("You can't survive this. You have to get out."), x, y + 71, in(0xFF9A9AA2));
            return;
        }
        Ui.small(context, textRenderer, worst ? "Click to choose. She'll see to the rest." : "Click to choose", x, y + 49, in(0xFF6C6C74), false);
    }

    /** A colour faded by how far in the words in the corner are. */
    private int in(int color) {
        return Ui.fade(color, aboutIn);
    }

    private void big(DrawContext context, String s, int x, int y, int color, float scale) {
        context.getMatrices().push();
        context.getMatrices().translate(x, y, 0);
        context.getMatrices().scale(scale, scale, 1f);
        context.drawTextWithShadow(textRenderer, KokuhakuClient.menuText(s), 0, 0, color);
        context.getMatrices().pop();
    }

    /**
     * She's just out of sight to your right, where she always stands, and she's asking: hearts coming up from the
     * edge of the screen on her side, and what she says along the bottom.
     */
    private void renderBegging(DrawContext context, int x, long now) {
        long since = now - beggingSince;
        float in = Math.min(1f, since / 700f);
        int feet = height, top = height / 3;
        for (int i = 0; i < HEARTS; i++) {
            float rise = ((now / 25 + i * 137L) % 400) / 400f;
            int across = width - 18 - (int) (Math.abs(Math.sin(i * 2.4 + now / 900.0)) * width * 0.12);
            int y = feet - (int) (rise * (feet - top));
            int heart = 7 + i % 3 * 3 + (int) (Math.sin(now / 180.0 + i) * 1.5);
            float fade = rise < 0.15f ? rise / 0.15f : rise > 0.8f ? (1f - rise) / 0.2f : 1f;
            RenderSystem.enableBlend();
            RenderSystem.setShaderColor(1f, 1f, 1f, in * fade * 0.85f);
            context.drawTexture(HEART, across - heart / 2, y, heart, heart, 0, 0, 16, 16, 16, 16);
        }
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
        String line = BEGGING[(int) (since / LINE_MS % BEGGING.length)];
        Text said = KokuhakuClient.menuText("\"" + line + "\"");
        context.getMatrices().push();
        // Low on her side, under the posters, where she'd be if you looked round.
        context.getMatrices().translate(width - 16 - textRenderer.getWidth(said) * 1.5f, height * 0.74f, 0);
        context.getMatrices().scale(1.5f, 1.5f, 1f);
        context.drawTextWithShadow(textRenderer, said, 0, 0, Ui.fade(0xFFF08098, in));
        context.getMatrices().pop();
    }
}
