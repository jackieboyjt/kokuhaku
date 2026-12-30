package com.kokuhaku.screen;

import com.kokuhaku.KokuhakuClient;
import com.kokuhaku.client.EndingsBook;
import com.kokuhaku.client.KeyBindings;
import com.kokuhaku.client.MenuScene;
import com.kokuhaku.client.Party;
import com.kokuhaku.client.Voice;
import com.kokuhaku.client.ui.Anim;
import com.kokuhaku.client.ui.AnimatedButton;
import com.kokuhaku.client.ui.Ease;
import com.kokuhaku.client.ui.Parallax;
import com.kokuhaku.client.ui.Theme;
import com.kokuhaku.client.ui.Typewriter;
import com.kokuhaku.client.ui.UiFx;
import com.kokuhaku.entity.StudentEntity;
import com.kokuhaku.game.Roster;
import com.kokuhaku.net.Net;
import com.mojang.blaze3d.systems.RenderSystem;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.network.PacketByteBuf;
import com.kokuhaku.sound.MenuAmbience;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.PlayerSkinDrawer;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.client.render.Camera;
import net.minecraft.client.util.DefaultSkinHelper;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.glfw.GLFW;

import java.util.List;
import java.util.Random;

/**
 * Main menu, drawn over the bedroom world. Her head follows the mouse; stop
 * moving and she stares at you, and if you stay still long enough, she ends it.
 *
 * The first time it comes up it's a little film: black, then the room comes
 * up out of it, the name drifts in and settles, a line draws itself under it,
 * the note's words type out, and the buttons come in one after another. A
 * click or a key gets you there at once. After that the room keeps moving:
 * the view leans after the mouse, the dust and petals drift at their own
 * depths, and now and then the candle gutters.
 */
public class KokuhakuTitleScreen extends Screen {
    private static final long IDLE_STARE_MS = 2_000;
    private static final long IDLE_FIRST_MS = 24_000;  // "are you there?"
    private static final long IDLE_SECOND_MS = 27_000; // "too scared?"
    private static final long IDLE_QUIT_MS = 30_000;   // game closes
    private static final float MAX_HEAD_TURN = 60f;    // degrees either side of her body
    private static final int BOXES = Roster.MAX_PARTY, BOX = 36, BOX_GAP = 6, MENU_W = 100, MENU_H = 38;
    private static final float SPECTATOR_ALPHA = 0.3f;
    /** Whose box has its little menu open, or -1. */
    private int menuFor = -1;
    /** Who that menu was opened for, so it can close if they leave or the boxes shuffle round. */
    private java.util.UUID menuMember = null;

    private final Random random = new Random();
    private final MenuAmbience ambience = new MenuAmbience();
    private double lastMouseX = Double.NaN, lastMouseY = Double.NaN;
    private long lastMoveTime = Anim.now();
    private boolean quitting = false;
    /** Read once in init(), not every frame: it only changes when a run ends. */
    private String endings = "";
    /** The foot of the lowest menu button, so the endings line can keep clear of it. */
    private int menuBottom = 0;
    /** Only the first time: coming back from Settings shouldn't go dark again. */
    private static boolean cameUp = false;

    /** When the intro began, on {@link Anim#now()}'s clock; 0 when there's no intro (coming back to it). */
    private long opened = cameUp ? 0L : Anim.now();
    /** The intro's timings, from when it opens: the dark lifting, the name, the line under it, the note, the buttons. */
    private static final long FADE_IN_MS = 2200, LOGO_AT_MS = 450, LOGO_MS = 3200, LINE_AT_MS = 1300, LINE_MS = 1200,
            TAG_AT_MS = 1750, BUTTONS_AFTER_MS = 2000, BUTTON_GAP_MS = 110, INTRO_MS = 3400;
    /** When the petals and dust started, so they carry on from where they were when you come back from Settings. */
    private static final long SCENE_START = Anim.now();
    /** The note's words under the name. */
    private final Typewriter tag = new Typewriter("someone left a note in your locker");
    /** The candle guttering: when it next does, and when it last started. */
    private long gutterAt = Anim.now() + 7000 + random.nextInt(6000), gutterStart = Long.MIN_VALUE / 2;
    private static final long GUTTER_MS = 1400;
    /** Set while the screen's rebuilding itself (a box's menu opening), so the buttons don't come in all over again. */
    private boolean quietInit = false;

    public KokuhakuTitleScreen() {
        super(Text.literal("Kokuhaku"));
        cameUp = true;
    }

    /** It comes up out of the dark, rather than just being there. */
    private void renderFadeIn(DrawContext context, long now) {
        if (opened == 0L) return;
        float left = 1f - Ease.inOutSine((now - opened) / (float) FADE_IN_MS);
        if (left <= 0f) return;
        context.getMatrices().push();
        context.getMatrices().translate(0, 0, 600);
        context.fill(0, 0, width, height, (int) (left * 255) << 24);
        context.getMatrices().pop();
    }

    private boolean inIntro() {
        return opened != 0L && Anim.now() - opened < INTRO_MS;
    }

    /** Straight to the end of the intro: a click or a key in the middle of it. */
    private void skipIntro() {
        long now = Anim.now();
        // Whatever's left of each part plays out quickly rather than snapping.
        opened = now - INTRO_MS;
        tag.finished();
        int i = 0;
        for (var child : children()) if (child instanceof AnimatedButton b && b.entered() < 1f) b.enterAt(now + 40L * i++, 260);
    }

    /** Builds the screen again without the buttons coming in all over again. */
    private void rebuild() {
        quietInit = true;
        clearAndInit();
        quietInit = false;
    }

    private AnimatedButton button(int x, int y, String label, ButtonWidget.PressAction press) {
        return new AnimatedButton(x, y, 150, 20, KokuhakuClient.menuText(label), press);
    }

    @Override
    protected void init() {
        lastMoveTime = System.currentTimeMillis();
        // Back from the posters (or never went): the head turns back round to her. A guest follows the host's instead.
        if (!Party.isGuest(client)) com.kokuhaku.client.PosterWall.lookAtWall(false);
        endings = EndingsBook.summary();
        int x = Math.max(24, width / 12);
        int y = height / 2;
        if (Party.isGuest(client)) {
            addDrawableChild(button(x, y + 24, "Leave Party", b -> {
                MenuScene.leave(client);
                client.setScreen(new TitleScreen());
            }));
        } else if (com.kokuhaku.game.SaveSlot.exists()) {
            // One run at a time: it has to be finished before there's another.
            com.kokuhaku.game.SaveSlot.Summary saved = com.kokuhaku.game.SaveSlot.summary();
            addDrawableChild(button(x, y, "Continue  \u00b7  Day " + saved.day(), b -> MenuScene.continueRun()));
            AnimatedButton play = button(x, y + 24, "Play Game", b -> {
            });
            play.active = false;
            play.setTooltip(net.minecraft.client.gui.tooltip.Tooltip.of(Text.literal("Finish your saved run first. It's Day " + saved.day() + (saved.players().isEmpty() ? "" : ", with " + saved.players()) + ".")));
            addDrawableChild(play);
        } else {
            // Through the dark to the posters: the head's already turning by the time it lifts.
            addDrawableChild(button(x, y, "Play Game", b -> UiFx.open(new DifficultyScreen(this), 0x000000, 180, 320)));
        }
        int below = !Party.isGuest(client) && com.kokuhaku.game.SaveSlot.exists() ? 24 : 0;
        addDrawableChild(button(x, y + below + (Party.isGuest(client) ? 48 : 24), "How to Play",
                b -> UiFx.open(new HowToPlayScreen(this))));
        addDrawableChild(button(x, y + below + (Party.isGuest(client) ? 72 : 48), "Settings",
                b -> UiFx.open(new SettingsScreen(this))));
        // Shaders: click to go round Complementary, Photon and none. Switched there and then.
        if (com.kokuhaku.client.Shaders.available()) {
            addDrawableChild(button(x, y + below + (Party.isGuest(client) ? 96 : 72),
                    "Shaders  \u00b7  " + com.kokuhaku.client.Shaders.current().label(), b -> {
                com.kokuhaku.client.Shaders.next();
                b.setMessage(KokuhakuClient.menuText("Shaders  \u00b7  " + com.kokuhaku.client.Shaders.current().label()));
            }));
        }
        menuBottom = 0;
        for (var child : children()) if (child instanceof MenuButton b) menuBottom = Math.max(menuBottom, b.getY() + b.getHeight());
        // The first time, the buttons come in one after another once the name's settled. Coming back, they still
        // come in, but quickly, so the menu never just blinks into place.
        if (!quietInit) {
            int i = 0;
            long now = Anim.now();
            for (var child : children()) {
                if (!(child instanceof AnimatedButton b)) continue;
                if (inIntro()) b.enterAt(Math.max(now, opened + BUTTONS_AFTER_MS) + BUTTON_GAP_MS * i++, 520);
                else b.enterAt(now + 60 + 45L * i++, 300);
            }
            if (inIntro()) tag.start(Math.max(0, opened + TAG_AT_MS - now));
            else tag.finished();
        }
        memberMenu();
    }

    @Override
    public void tick() {
        super.tick();
        // The party changed under an open menu: someone left, or everyone moved along a box.
        if (menuFor >= 0 && (menuFor >= Party.members.size() || !Party.members.get(menuFor).id().equals(menuMember))) {
            menuFor = -1;
            menuMember = null;
            rebuild();
        }
    }

    private boolean mine(Party.Member m) {
        return m.id().equals(client.player.getUuid());
    }

    /** Someone's box has been clicked. */
    private void memberMenu() {
        if (menuFor < 0 || menuFor >= Party.members.size()) return;
        Party.Member m = Party.members.get(menuFor);
        menuMember = m.id();
        int x = menuX(), y = menuY();
        addDrawableChild(new AnimatedButton(x + 6, y + 4, MENU_W - 8, 14, KokuhakuClient.menuText("View profile"), b -> {
            menuFor = -1;
            UiFx.open(new ProfileScreen(this, m));
        }).entrance(0, 0, 50));
        if (!mine(m)) return;
        addDrawableChild(new AnimatedButton(x + 6, y + 20, MENU_W - 8, 14, KokuhakuClient.menuText(m.spectator() ? "Stop spectating" : "Spectator"), b -> {
            PacketByteBuf buf = PacketByteBufs.create();
            buf.writeBoolean(!m.spectator());
            ClientPlayNetworking.send(Net.SPECTATE, buf);
            menuFor = -1;
            rebuild();
        }).entrance(1, 0, 50));
    }

    private int menuX() {
        return boxX(menuFor) + BOX - MENU_W;
    }

    private int menuY() {
        return boxY() - MENU_H - 4;
    }

    private int boxX(int index) {
        return width - 14 - (BOXES - index) * (BOX + BOX_GAP) + BOX_GAP;
    }

    private int boxY() {
        return height - 14 - BOX;
    }

    /** You and your friends in the bottom right: a face for each, and a + for each space left. */
    private void renderParty(DrawContext context, int mouseX, int mouseY) {
        List<Party.Member> members = Party.members;
        boolean guest = Party.isGuest(client);
        for (int i = 0; i < BOXES; i++) {
            int x = boxX(i), y = boxY();
            boolean hover = mouseX >= x && mouseX < x + BOX && mouseY >= y && mouseY < y + BOX;
            boolean lit = hover && (!guest || i < members.size());
            // The boxes come in with the buttons, the last thing in the intro.
            float in = opened == 0L ? 1f : Ease.outCubic((Anim.now() - opened - BUTTONS_AFTER_MS - 300 - i * 70L) / 500f);
            if (in <= 0.01f) continue;
            context.getMatrices().push();
            context.getMatrices().translate(0, (1f - in) * 10f, 0);
            Ui.shadow(context, x, y, x + BOX, y + BOX, in);
            context.fillGradient(x, y, x + BOX, y + BOX, lit ? 0x90301018 : 0x80141016, lit ? 0xA0180810 : 0x90060406);
            context.drawBorder(x, y, BOX, BOX, lit ? 0xFFE0283C : 0x30FFFFFF);
            if (!lit) Ui.fadeLine(context, x, x + BOX, y, 0x80E0283C);
            if (i < members.size()) {
                Party.Member m = members.get(i);
                PlayerListEntry entry = client.getNetworkHandler().getPlayerListEntry(m.id());
                Identifier skin = entry != null ? entry.getSkinTexture() : DefaultSkinHelper.getTexture(m.id());
                // A spectator's barely there.
                if (m.spectator()) {
                    RenderSystem.enableBlend();
                    RenderSystem.setShaderColor(1f, 1f, 1f, SPECTATOR_ALPHA);
                }
                PlayerSkinDrawer.draw(context, skin, x + 4, y + 4, BOX - 8);
                RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
                if (hover && menuFor < 0) context.drawCenteredTextWithShadow(textRenderer, Text.literal(m.name() + (m.spectator() ? " (spectating)" : "")), x + BOX / 2, y - 12, 0xFFE8E2E4);
            } else if (!guest) {
                context.getMatrices().push();
                context.getMatrices().translate(x + BOX / 2f, y + BOX / 2f - 7, 0);
                context.getMatrices().scale(2f, 2f, 1f);
                context.drawCenteredTextWithShadow(textRenderer, Text.literal("+"), 0, 0, Ui.fade(hover ? 0xFFE0283C : 0xFFB0A8AC, in));
                context.getMatrices().pop();
            }
            context.getMatrices().pop();
        }
        if (members.size() > 1) {
            String mic = Voice.muted ? "Muted. Press V to talk." : "Mic on. Press V to mute.";
            context.drawTextWithShadow(textRenderer, Text.literal(mic), width - 14 - textRenderer.getWidth(mic), boxY() - 24, 0xFF8C7C80);
        }
        if (!Party.error.isEmpty()) {
            int w = textRenderer.getWidth(Party.error);
            context.drawTextWithShadow(textRenderer, Text.literal(Party.error), width - 14 - w, boxY() - 12, 0xFFD01C30);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        // Turned to the wall with the host, the buttons aren't there to be pressed.
        if (Party.isGuest(client) && com.kokuhaku.client.PosterWall.look() > 0.05f) return false;
        if (inIntro()) {
            // A click in the middle of the intro: straight to the end of it. Before the buttons are even there, that's all it does.
            boolean early = Anim.now() - opened < BUTTONS_AFTER_MS;
            skipIntro();
            if (early) return true;
        }
        if (menuFor >= 0) {
            boolean inside = mouseX >= menuX() && mouseX < menuX() + MENU_W && mouseY >= menuY() && mouseY < menuY() + MENU_H;
            if (inside) return super.mouseClicked(mouseX, mouseY, button);
            menuFor = -1;
            rebuild();
        }
        for (int i = 0; i < Party.members.size() && i < BOXES; i++) {
            int x = boxX(i), y = boxY();
            if (mouseX >= x && mouseX < x + BOX && mouseY >= y && mouseY < y + BOX) {
                menuFor = i;
                rebuild();
                return true;
            }
        }
        if (!Party.isGuest(client)) {
            for (int i = Party.members.size(); i < BOXES; i++) {
                int x = boxX(i), y = boxY();
                if (mouseX >= x && mouseX < x + BOX && mouseY >= y && mouseY < y + BOX) {
                    client.setScreen(new PartyScreen(this));
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return false;
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (inIntro()) {
            skipIntro();
            if (keyCode == GLFW.GLFW_KEY_ESCAPE || keyCode == GLFW.GLFW_KEY_SPACE || keyCode == GLFW.GLFW_KEY_ENTER) return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            client.setScreen(new QuitScreen(this));
            return true;
        }
        if (KeyBindings.MUTE.matchesKey(keyCode, scanCode)) {
            Voice.muted = !Voice.muted;
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        long now = Anim.now();
        Parallax.feed(mouseX, mouseY, width, height);
        if (mouseX != lastMouseX || mouseY != lastMouseY) {
            lastMouseX = mouseX;
            lastMouseY = mouseY;
            lastMoveTime = now;
        }
        // She only comes for you when you're alone: a party can wait for each other.
        if (Party.isGuest(client) || Party.members.size() > 1 || Party.inviting || !Party.code.isEmpty()) lastMoveTime = now;
        long idle = now - lastMoveTime;
        ambience.tick();
        MenuScene.cycle().update();

        aimGirlHead(mouseX, mouseY, idle > IDLE_STARE_MS);
        if (Party.isGuest(client) && com.kokuhaku.client.PosterWall.look() > 0.05f) {
            // The host's turned to the posters, and so have you: nothing in front of them but who's here.
            Ui.vignette(context, width, height, 0.6f);
            String says = com.kokuhaku.client.PosterWall.says();
            if (says != null) {
                context.getMatrices().push();
                context.getMatrices().translate(width / 2f, height - 44, 0);
                context.getMatrices().scale(1.5f, 1.5f, 1f);
                context.drawCenteredTextWithShadow(textRenderer, KokuhakuClient.menuText("\"" + says + "\""), 0, 0, 0xFFF08098);
                context.getMatrices().pop();
            } else {
                context.drawTextWithShadow(textRenderer, KokuhakuClient.menuText("The host is choosing..."), Math.max(24, width / 12), 20, 0xFF8C7C80);
            }
            renderParty(context, mouseX, mouseY);
            return;
        }

        // Glitch: torn horizontal bars across the screen while she spins.
        if (MenuScene.cycle().glitching()) {
            for (int i = 0; i < 6; i++) {
                int y = random.nextInt(Math.max(1, height));
                int h = 1 + random.nextInt(3);
                context.fill(0, y, width, y + h, random.nextBoolean() ? 0x30FFFFFF : 0x60000000);
            }
        }
        double t = (now - SCENE_START) / 1000.0;
        float in = opened == 0L ? 1f : Ui.easeOut((now - opened) / (float) (FADE_IN_MS + 600));
        // Each layer leans after the mouse by its own amount, the nearest the most, so the room has depth.
        float px = Parallax.x(), py = Parallax.y();
        layer(context, px, py, 3f, () -> TitleAtmosphere.light(context, width, height, t));
        layer(context, px, py, 7f, () -> TitleAtmosphere.dust(context, width, height, t, in));
        layer(context, px, py, 14f, () -> TitleAtmosphere.petals(context, width, height, t, in, Math.max(1f, height / 240f)));
        float gutter = gutter(now);
        if (gutter > 0.01f) context.fill(0, 0, width, height, (int) (gutter * 0x70) << 24);
        // Shade the left side so the menu text stays readable, softly, with no edge to it.
        Ui.hGradient(context, 0, 0, width * 0.5f, height, 0xB0050306, 0x00050306);
        Ui.vignette(context, width, height, 0.7f);
        // Darker bands top and bottom, like a film.
        context.fillGradient(0, 0, width, height / 7, 0x90000000, 0x00000000);
        context.fillGradient(0, height - height / 6, width, height, 0x00000000, 0xA0000000);

        int x = Math.max(24, width / 12);
        renderTitle(context, x, now, in);
        // Under the buttons, or beside the lowest of them where the screen's too short for that.
        if (menuBottom + 6 <= height - 16) Ui.small(context, textRenderer, endings, x, height - 16, 0xFF6C6C74, false);
        else Ui.small(context, textRenderer, endings, x + 158, menuBottom - 14, 0xFF6C6C74, false);

        if (Party.isGuest(client)) {
            context.drawTextWithShadow(textRenderer, KokuhakuClient.menuText("Waiting for the host..."), x, height / 2 + 6, 0xFF8C7C80);
        }
        if (menuFor >= 0) Ui.panel(context, menuX(), menuY(), menuX() + MENU_W, menuY() + MENU_H, 1f);
        super.render(context, mouseX, mouseY, delta);
        renderParty(context, mouseX, mouseY);
        renderIdle(context, idle);
        Ui.lifting(context, this);
        renderFadeIn(context, now);
    }

    /** Draws something shifted against the mouse by up to {@code depth} pixels. */
    private void layer(DrawContext context, float px, float py, float depth, Runnable draw) {
        context.getMatrices().push();
        context.getMatrices().translate(-px * depth, -py * depth * 0.6f, 0);
        draw.run();
        context.getMatrices().pop();
    }

    /**
     * Now and then the candle gutters: the room dips dark, catches, dips
     * again and comes back. Slow, never a flash. 0 is normal, 1 the darkest.
     */
    private float gutter(long now) {
        if (opened != 0L && now - opened < INTRO_MS) return 0f;
        if (now >= gutterAt) {
            gutterStart = now;
            gutterAt = now + 11_000 + random.nextInt(12_000);
        }
        float p = (now - gutterStart) / (float) GUTTER_MS;
        if (p < 0f || p >= 1f) return 0f;
        // Two dips, the second shallower.
        return p < 0.55f ? Ease.bump(p / 0.55f) * 0.8f : Ease.bump((p - 0.55f) / 0.45f) * 0.45f;
    }

    /**
     * Turns her head towards the point in the room that sits under the mouse,
     * or straight at the camera when you've gone still.
     */
    /**
     * The name of the game, which never holds still long enough to read: big,
     * with a red ghost of it that slips out of line now and then, a line under it
     * that draws itself across when the menu comes up, and the note's words
     * typed out beneath.
     */
    private void renderTitle(DrawContext context, int x, long now, float in) {
        int y = height / 2 - 50;
        Text name = Text.literal("xxxxxxxx").formatted(Formatting.OBFUSCATED);
        // The name drifts up into place and settles from a little larger, slowly, as the room comes up.
        float logo = opened == 0L ? 1f : Ease.outCubic((now - opened - LOGO_AT_MS) / (float) LOGO_MS);
        if (logo <= 0.01f) return;
        float settle = opened == 0L ? 1f : Ease.outQuart((now - opened - LOGO_AT_MS) / (float) (LOGO_MS + 800));
        double idle = (now - SCENE_START) / 1000.0;
        float breathe = 1f + 0.008f * (float) Math.sin(idle * 0.7);
        float scale = Theme.LOGO * (1.16f - 0.16f * settle) * breathe;
        float drift = (1f - settle) * 16f;
        // It leans a touch the other way from the dust: it's nearest of all.
        float lx = x - Parallax.x() * 4f, ly = y + drift - Parallax.y() * 2f;
        // The candle gutters on the name too.
        float lit = logo * (1f - gutter(now) * 0.5f);
        int nameW = textRenderer.getWidth(name);
        // A faint red bloom behind it, breathing.
        float bloom = 0.75f + 0.25f * (float) Math.sin(idle * 1.3);
        Ui.glow(context, lx + nameW * scale / 2f, ly + 4.5f * scale, nameW * scale * 0.75f, 16f * scale, Ui.fade(0x22E0283C, lit * bloom));
        // Every few seconds the red copy jumps out of register for a moment.
        long beat = now / 90;
        boolean slip = (beat % 47) < 3 || MenuScene.cycle().glitching();
        float dx = slip ? (beat % 2 == 0 ? 2.5f : -1.5f) : 0.6f;
        var m = context.getMatrices();
        m.push();
        // Scaled from its left middle, so the settle doesn't pull it sideways off the column.
        m.translate(lx + dx, ly + (slip ? 0.5f : 0f) + 4.5f * Theme.LOGO, 0);
        m.scale(scale, scale, 1f);
        m.translate(0, -4.5f, 0);
        context.drawText(textRenderer, name, 0, 0, Ui.fade(0xFFE0283C, (slip ? 0.75f : 0.4f) * lit), false);
        m.pop();
        m.push();
        m.translate(lx, ly + 4.5f * Theme.LOGO, 0);
        m.scale(scale, scale, 1f);
        m.translate(0, -4.5f, 0);
        // Minecraft's own &k: the letters never hold still, and there's nothing underneath to read.
        context.drawTextWithShadow(textRenderer, name, 0, 0, Ui.fade(0xFFF0EAEC, lit));
        m.pop();
        int full = nameW * 3 + 30;
        float drawn = opened == 0L ? 1f : Ease.inOutCubic((now - opened - LINE_AT_MS) / (float) LINE_MS);
        if (drawn > 0f) {
            Ui.trailLine(context, x, x + full * drawn, y + 30, 0xD0E0283C);
            Ui.diamond(context, x + (int) (full * drawn), y + 30, Ui.fade(0xFFE0283C, drawn));
        }
        // The note's words, a letter at a time.
        tag.style(KokuhakuClient.menuText("").getStyle());
        tag.draw(context, textRenderer, x, y + 36, 0xFFA89498);
    }

    private void aimGirlHead(int mouseX, int mouseY, boolean stare) {
        StudentEntity girl = MenuScene.girl(client);
        if (girl == null) {
            return;
        }
        Camera cam = client.gameRenderer.getCamera();
        Vec3d camPos = cam.getPos();
        Vec3d target = camPos;
        if (!stare) {
            // Un-project the mouse onto a plane 2 blocks in front of the camera.
            Vec3d forward = Vec3d.fromPolar(cam.getPitch(), cam.getYaw());
            Vec3d right = Vec3d.fromPolar(0, cam.getYaw() + 90f);
            Vec3d up = right.crossProduct(forward).normalize();
            double nx = mouseX / (double) width * 2 - 1;
            double ny = mouseY / (double) height * 2 - 1;
            double d = 2.0;
            double halfH = d * Math.tan(Math.toRadians(client.options.getFov().getValue() / 2.0));
            double halfW = halfH * width / (double) height;
            target = camPos.add(forward.multiply(d)).add(right.multiply(nx * halfW)).add(up.multiply(-ny * halfH));
        }

        Vec3d eye = girl.getEyePos();
        Vec3d dir = target.subtract(eye);
        float wantYaw = (float) (MathHelper.atan2(dir.z, dir.x) * 180.0 / Math.PI) - 90f;
        float wantPitch = (float) -(MathHelper.atan2(dir.y, dir.horizontalLength()) * 180.0 / Math.PI);
        float body = girl.bodyYaw;
        wantYaw = body + MathHelper.clamp(MathHelper.wrapDegrees(wantYaw - body), -MAX_HEAD_TURN, MAX_HEAD_TURN);
        wantPitch = MathHelper.clamp(wantPitch, -40f, 40f);

        // Ease towards the target so the head turns smoothly rather than snapping.
        float yaw = girl.headYaw + MathHelper.wrapDegrees(wantYaw - girl.headYaw) * 0.15f;
        float pitch = girl.getPitch() + (wantPitch - girl.getPitch()) * 0.15f;
        girl.headYaw = girl.prevHeadYaw = yaw;
        girl.setPitch(pitch);
        girl.prevPitch = pitch;
    }

    private void renderIdle(DrawContext context, long idle) {
        if (idle < IDLE_FIRST_MS) {
            return;
        }
        // Screen slowly darkens while you're gone.
        float dark = Math.min(1f, (idle - IDLE_FIRST_MS) / (float) (IDLE_QUIT_MS - IDLE_FIRST_MS));
        context.fill(0, 0, width, height, 400, ((int) (dark * 200) << 24));

        String line = idle < IDLE_SECOND_MS ? "are you there?" : "too scared?";
        context.getMatrices().push();
        context.getMatrices().translate(width / 2f, height / 2f - 8, 500);
        context.getMatrices().scale(2f, 2f, 1f);
        int flicker = (System.currentTimeMillis() / 90) % 7 == 0 ? 0xFF5A0A12 : 0xFFD01C30;
        context.drawCenteredTextWithShadow(textRenderer, KokuhakuClient.menuText(line), 0, 0, flicker);
        context.getMatrices().pop();

        // Not while the dev shots are pressing the shaders switch: a headless client is far too slow for it.
        if (idle >= IDLE_QUIT_MS && !quitting && System.getenv("KOKUHAKU_MENUSHOTS2") == null) {
            quitting = true;
            client.scheduleStop();
        }
    }
}
