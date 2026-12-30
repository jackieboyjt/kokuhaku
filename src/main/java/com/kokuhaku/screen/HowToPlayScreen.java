package com.kokuhaku.screen;

import com.kokuhaku.Difficulty;
import com.kokuhaku.KokuhakuClient;
import com.kokuhaku.client.ui.Anim;
import com.kokuhaku.client.ui.AnimatedButton;
import com.kokuhaku.client.ui.Ease;
import com.kokuhaku.client.ui.Theme;
import com.kokuhaku.client.ui.UiSounds;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

/**
 * The guide: the basics first, then playing with friends, then the modes, one topic to a page.
 * Pages turn with the arrow keys as well as the buttons, and slide over as they do, the
 * cards on them coming in one after another.
 */
public class HowToPlayScreen extends Screen implements Motion.Rises {
    private static final Identifier ICONS = new Identifier(KokuhakuClient.MOD_ID, "textures/gui/icons.png");
    private static final int ICON_COUNT = 10;
    // Indexes into icons.png (see tools/ArtGen.java).
    private static final int NOTE = 0, CALENDAR = 1, BAG = 2, CLUE = 3, TALK = 4, HOUSE = 5, CLOCK = 6, ACCUSE = 7,
            BAT = 8, EYE = 9;

    private enum Section { BASICS("Basics"), MULTIPLAYER("Multiplayer"), MODES("Modes");

        final String label;

        Section(String label) {
            this.label = label;
        }
    }

    private record Card(int icon, String title, String body) {
    }

    private record Page(String heading, Card... cards) {
    }

    private static final Page[] BASICS_PAGES = {
            new Page("The story",
                    new Card(NOTE, "The note", "On your first morning there's a note in your shoe locker: \"I love you.\" One of the girls wrote it, and she isn't well."),
                    new Card(CALENDAR, "A month", "Find out who she is before day " + com.kokuhaku.game.Schedule.DAYS + ". There are 20 girls and 20 boys in your year, and someone always knows something."),
                    new Card(HOUSE, "Saving", "Your run saves every morning. Quit whenever you like and Continue puts you back in bed that morning. There's one save: you can't start another run until this one's over."),
                    new Card(ACCUSE, "Name her", "When only one girl fits, find her, talk to her and say it to her face. There's no other way. A wrong guess costs one of your few guesses: the girl you named hides at home, nobody listens to you for three days, and the real one hears you got it wrong.")),
            new Page("A school day",
                    new Card(HOUSE, "Mornings", "Someone calls you from downstairs. Go to your front door and you walk in together. Answer them, ask them things. Space skips the walk. Some mornings it's snowed and the school's shut."),
                    new Card(CLOCK, "Lessons", "Press T for your diary. Be in the right room when the bell goes. Answer in time; put your hand up (H) when asked, for a small prize."),
                    new Card(CLOCK, "PE and practicals", "PE is at the pool one day and on the outdoor court the next. Every other Science lesson is a practical at the lab's benches, and every other Home Economics at the stoves in Room 08."),
                    new Card(BAT, "Marks", "Absences and bad lessons earn marks. Too many and you're expelled. A teacher will let you work one off after school.")),
            new Page("Finding her",
                    new Card(TALK, "Ask everyone", "Right-click people. Ask about them, and what they've noticed. Pick a girl in your bag to ask her neighbours where she was last night. Every question about her gets back to her."),
                    new Card(BAG, "Your bag", "Press E. Every clue goes in here, with the day you got it. The board on your bedroom wall pins them up beside every girl's photo. Cross off whoever it can't be."),
                    new Card(CLUE, "Look around", "Registers list clubs and streets. Teachers keep a late book. Crouch behind a girl after school to follow her, out of her sight. She drops things; so do others."),
                    new Card(TALK, "Your phone", "Press G. Your class never stops messaging, and from day 3 there's a number you don't know.")),
            new Page("Staying alive",
                    new Card(BAT, "Curfew", "Be home before curfew. Hold your key (slot 2) and right-click your front door to lock it. Then sleep in your own bed to reach morning."),
                    new Card(CLOCK, "Green tea", "Drink one from a vending machine in the hour before curfew, and if you're still out when it comes you get a chance: 2:30 to reach home. Slow down and the clock runs faster."),
                    new Card(BAT, "Alone", "Stay where people can see you, above all after dark. If she gets hold of you, press the keys as they appear."),
                    new Card(HOUSE, "The roads", "Cross at the white lines when the lights are red for the cars: they stop there. Anywhere else, they won't. A car or train means hospital on Easy and Medium, and worse on anything harder.")),
            new Page("Food, money and clothes",
                    new Card(CLOCK, "Food and water", "They run down all day, water faster. Low, you slow down; empty, you can barely stand. Breakfast is at home; lunch, vending machines and places in town do the rest, each with its own hours."),
                    new Card(BAG, "Money", "Jobs pay, one shift a day at each, and there's pocket money on Mondays."),
                    new Card(HOUSE, "Clothes", "Clothes go on after school. Something smart helps on a date; a dark coat or a hood makes you harder to follow at night; you can run in a tracksuit.")),
            new Page("People",
                    new Card(TALK, "Favours", "Ask people if they need a hand. Find what they've lost for money and what they know."),
                    new Card(TALK, "Going out", "It takes time. Talk to her on different days, hang out as friends, then ask. Too soon and she says no. Some only want to be friends. Ignore her and she leaves."),
                    new Card(CALENDAR, "The School Festival", "Day " + com.kokuhaku.game.Festival.DAY + ", the first Saturday. Take the train from Chinetsu Station, try the stalls, and choose carefully who you watch the fireworks with.")),
    };

    private static final Page[] MULTIPLAYER_PAGES = {
            new Page("Playing together",
                    new Card(TALK, "Your party", "Click a + in the corner of the menu to invite up to two friends, or to join theirs. They need the game too."),
                    new Card(ACCUSE, "More of them", "Each friend adds 3 girls, 3 boys, a guess and another yandere. Name them all to win. Clues say which one they mean."),
                    new Card(BAG, "What you share", "You share a bag, money and guesses. Talk near each other: your voice carries about 24 blocks, and V mutes you."),
                    new Card(EYE, "Your box", "Click a face in the corner to see their profile. Click your own to sit a run out as a spectator: you start as a ghost.")),
            new Page("Ghosts",
                    new Card(BAT, "Getting caught", "If she gets a friend they're gone, and the rest of you only hear about it in the morning. They can't see who she was."),
                    new Card(EYE, "Calling them back", "Open your bag (E). A button at the bottom left calls them back for ¥15,000 of your shared money."),
                    new Card(CLUE, "As a ghost", "They can fly, nothing can touch them, and they can search where people died and tell you what they find. They can't talk to anyone else.")),
    };

    private static final Page[] MODES_PAGES = {
            new Page("No One Will Save You",
                    new Card(EYE, "For one player", "Picked on the difficulty screen. Everyone knows who she is, you included. There's nothing to solve: survive the month."),
                    new Card(BAT, "Her rules", "Every morning she gives you a rule. Stand near anyone and the line at the bottom of the screen fills. When it's full, she looks at you."),
                    new Card(TALK, "Nobody helps", "They'll get out of your way. If you beg them, they'll apologise and tell her. Whoever you were near won't be at school tomorrow.")),
            new Page("No One Can Save You",
                    new Card(BAT, "On Impossible", "No One Will Save You on Impossible is something else. She leads you everywhere. Pull away and something breaks. Stop and you lose hours."),
                    new Card(CALENDAR, "A month isn't enough", "Nobody comes on the last morning. There's only one way to win, and that's to get out."),
                    new Card(CLUE, "Haruka tried", "She wrote it all down. Read every diary page you can reach, and read the margins.")),
            new Page("The Accomplice",
                    new Card(ACCUSE, "For a party", "Picked on the difficulty screen. One of you secretly works for her."),
                    new Card(CLUE, "False leads", "They can plant up to 3 false leads in your shared bag, and they win if everyone else is gone."),
                    new Card(BAG, "No voices", "Voice chat is off, so leave notes in your shared bag. Only the girls can be named, and a name on a note proves nothing.")),
            new Page("Music",
                    new Card(NOTE, "On the radio", "BEZTEBYA. Fever (instrumental) by fakemink, prod. OSCAR18. Refrain by shytaupe. Each belongs to its own artist."),
                    new Card(NOTE, "Her request", "Truth, by akkiemi.")),
    };

    private final Screen parent;
    private Section section = Section.BASICS;
    private int page = 0;
    private MenuButton prev, next;
    private final java.util.List<AnimatedButton> tabs = new java.util.ArrayList<>();
    /** When the page last turned, and which way, so the new one slides in from that side. */
    private long turnedAt = 0L;
    private int turnedWay = 0;
    private final Anim.Follow lineX = new Anim.Follow(Float.NaN, 14f), lineW = new Anim.Follow(0f, 14f), dotAt = new Anim.Follow(Float.NaN, 16f);

    public HowToPlayScreen(Screen parent) {
        super(KokuhakuClient.menuText("How to Play"));
        this.parent = parent;
    }

    /** Developer testing only (GuiTour): the guide opened at a section and page. */
    public static HowToPlayScreen at(int section, int page) {
        HowToPlayScreen screen = new HowToPlayScreen(null);
        screen.section = Section.values()[Math.min(section, Section.values().length - 1)];
        screen.page = Math.max(0, Math.min(page, screen.pageCount() - 1));
        return screen;
    }

    private Page[] pages() {
        return switch (section) {
            case BASICS -> BASICS_PAGES;
            case MULTIPLAYER -> MULTIPLAYER_PAGES;
            case MODES -> MODES_PAGES;
        };
    }

    /** Modes end with the difficulties. */
    private int pageCount() {
        return pages().length + (section == Section.MODES ? 1 : 0);
    }

    @Override
    protected void init() {
        tabs.clear();
        int y = height - 26;
        int x = width / 2 - 127;
        for (Section s : Section.values()) {
            Text label = KokuhakuClient.menuText(s.label);
            int w = textRenderer.getWidth(label) + 14;
            tabs.add(addDrawableChild(new AnimatedButton(x + s.ordinal() * 85 + (80 - w) / 2, 36, w, 16, label, b -> {
                if (section == s) return;
                section = s;
                page = 0;
                turned(0);
                clearAndInit();
            })));
        }
        Text back = KokuhakuClient.menuText("Back");
        int bw = textRenderer.getWidth(back) + 16;
        int reach = Math.min(160, width / 2 - 8);
        prev = addDrawableChild(new AnimatedButton(width / 2 - reach, y, 70, 18, KokuhakuClient.menuText("< Prev"), b -> turn(-1)));
        addDrawableChild(new AnimatedButton(width / 2 - bw / 2, y, bw, 18, back, b -> close()));
        next = addDrawableChild(new AnimatedButton(width / 2 + reach - 70, y, 70, 18, KokuhakuClient.menuText("Next >"), b -> turn(1)));
        updateButtons();
        Motion.stagger(this, children(), 120);
    }

    /** The page has changed: it slides in from the side it came from, with a turn of paper. */
    private void turned(int way) {
        turnedAt = Anim.now();
        turnedWay = way;
        UiSounds.play("kokuhaku:v2.ui_page", 0.4f, 1f);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        // Left and right turn the page, unless a button has the keyboard.
        boolean buttonFocused = getFocused() instanceof MenuButton && ((MenuButton) getFocused()).isFocused();
        if (!buttonFocused && (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_LEFT || keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_RIGHT)) {
            turn(keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_LEFT ? -1 : 1);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    private void turn(int dir) {
        int was = page;
        page = Math.max(0, Math.min(pageCount() - 1, page + dir));
        if (page != was) turned(dir);
        updateButtons();
    }

    private void updateButtons() {
        prev.active = page > 0;
        next.active = page < pageCount() - 1;
    }

    @Override
    public void close() {
        Motion.back(parent);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        Ui.backdrop(context, this);
        float in = Motion.in(this);
        Ui.heading(context, textRenderer, title, width / 2, 12, height < 240 ? 1.6f : 2f, in);
        // The line under the section you're in, sliding to whichever you pick.
        if (!tabs.isEmpty()) {
            AnimatedButton on = tabs.get(section.ordinal());
            float cx = on.getX() + on.getWidth() / 2f, w = textRenderer.getWidth(on.getMessage()) + 6;
            if (Float.isNaN(lineX.get())) lineX.snap(cx);
            float x = lineX.update(cx), lw = lineW.update(w);
            Ui.fadeLine(context, x - lw / 2f - 4, x + lw / 2f + 4, 51, Theme.alpha(Theme.BLOOD, on.entered()));
        }
        context.drawCenteredTextWithShadow(textRenderer, Text.literal((page + 1) + " / " + pageCount()), width / 2, height - 38, Theme.alpha(0xFF6C6C74, in));
        // A dot for each page, and a red one gliding to the page you're on.
        int dots = pageCount(), dotX = width / 2 - dots * 3;
        for (int i = 0; i < dots; i++) context.fill(dotX + i * 6, height - 27, dotX + i * 6 + 3, height - 26, Theme.alpha(0x50FFFFFF, in));
        float want = dotX + page * 6;
        if (Float.isNaN(dotAt.get())) dotAt.snap(want);
        float at = dotAt.update(want);
        Ui.hGradient(context, at, height - 27, at + 3, height - 26, Ui.ACCENT, Ui.ACCENT);

        // The page slides in from the side it came from, and fades up.
        float turn = Ease.outCubic((Anim.now() - turnedAt) / 360f);
        var m = context.getMatrices();
        m.push();
        m.translate(turnedWay * 14f * (1f - turn), turnedWay == 0 ? 4f * (1f - turn) : 0f, 0);
        if (page < pages().length) {
            renderPage(context, pages()[page]);
        } else {
            renderDifficulties(context);
        }
        m.pop();
        super.render(context, mouseX, mouseY, delta);
    }

    /** How far the i-th card on the page has come in, after the page turned. */
    private float card(int i) {
        return Ease.outCubic((Anim.now() - turnedAt - 40L * i) / 320f);
    }

    /** One topic to a page, one thing to a line. */
    private void renderPage(DrawContext context, Page p) {
        int wide = Math.min(420, width - 40), x = (width - wide) / 2, y = 58;
        float head = card(0);
        context.drawTextWithShadow(textRenderer, KokuhakuClient.menuText(p.heading()), x, y, Theme.alpha(0xFFE0283C, head));
        Ui.trailLine(context, x, x + wide * 0.6f * head, y + 10, Theme.alpha(0x80E0283C, head));
        y += 14;
        int rowH = Math.min(46, (height - 44 - y) / p.cards().length);
        // Space the cards by how tall they really are, so long ones don't run into the next.
        int room = height - 40 - y, total = 0, tight = 0;
        int[] tall = new int[p.cards().length], step = new int[tall.length];
        for (int i = 0; i < tall.length; i++) {
            tall[i] = 11 + textRenderer.wrapLines(Text.literal(p.cards()[i].body), wide - 24).size() * 9 + 3;
            step[i] = Math.max(rowH, tall[i]);
            total += step[i];
            tight += tall[i];
        }
        if (total > room) {
            step = tall;
            total = tight;
        }
        // Still too much on a small screen: shrink the cards to fit above the page counter.
        float scale = total > room ? room / (float) total : 1f;
        context.getMatrices().push();
        context.getMatrices().translate(x, y, 0);
        context.getMatrices().scale(scale, scale, 1f);
        int at = 0;
        for (int i = 0; i < tall.length; i++) {
            Card card = p.cards()[i];
            float c = card(i + 1);
            com.mojang.blaze3d.systems.RenderSystem.enableBlend();
            com.mojang.blaze3d.systems.RenderSystem.setShaderColor(1f, 1f, 1f, Math.max(0.02f, c));
            drawIcon(context, card.icon, 0, at + 2, 1);
            com.mojang.blaze3d.systems.RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
            context.drawTextWithShadow(textRenderer, Text.literal(card.title), Math.round(24 + 6 * (1f - c)), at, Theme.alpha(0xFFF2D6DA, c));
            context.drawTextWrapped(textRenderer, Text.literal(card.body), Math.round(24 + 6 * (1f - c)), at + 11, wide - 24, Theme.alpha(0xFFB0A8AC, c));
            at += step[i];
        }
        context.getMatrices().pop();
    }

    private void drawIcon(DrawContext context, int icon, int x, int y, int scale) {
        context.drawTexture(ICONS, x, y, 16 * scale, 16 * scale, icon * 16, 0, 16, 16, 16 * ICON_COUNT, 16);
    }

    private void renderDifficulties(DrawContext context) {
        // Tighter rows on short screens, so the footer clears the page counter.
        int rowH = Math.max(30, Math.min(34, (height - 58 - 52) / Difficulty.values().length));
        int w = Math.min(420, width - 40);
        int x = (width - w) / 2;
        int y = 58;
        for (Difficulty d : Difficulty.values()) {
            Ui.shadow(context, x, y, x + w, y + rowH - 4, 0.8f);
            context.fillGradient(x, y, x + w, y + rowH - 4, 0xC0181216, 0xC00A0709);
            int accent = switch (d) {
                case EASY -> 0xFF4A8A5A;
                case MEDIUM -> 0xFFB08A3A;
                case HARD -> 0xFFB0502A;
                case IMPOSSIBLE -> 0xFFC0182E;
            };
            context.fill(x, y, x + 2, y + rowH - 4, accent);
            context.drawTextWithShadow(textRenderer, Text.literal(d.label), x + 10, y + 5, accent);
            context.drawTextWithShadow(textRenderer, Text.literal(d.description), x + 10, y + 17, 0xFF9A9AA2);

            // Guesses as small crosshair icons, plus an eye if hints are on.
            int ix = x + w - 8;
            for (int i = 0; i < d.guesses; i++) {
                ix -= 18;
                drawIcon(context, ACCUSE, ix, y + 6, 1);
            }
            if (d.hints) {
                drawIcon(context, EYE, ix - 24, y + 6, 1);
            }
            y += rowH;
        }
        context.drawCenteredTextWithShadow(textRenderer,
                Text.literal("Each crosshair is one guess. The eye means hints are on."), width / 2, y + 4, 0xFF6C6C74);
    }
}
