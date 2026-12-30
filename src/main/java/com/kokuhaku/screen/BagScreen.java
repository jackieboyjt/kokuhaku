package com.kokuhaku.screen;

import com.kokuhaku.KokuhakuClient;
import com.kokuhaku.client.ClientRun;
import com.kokuhaku.game.Mystery;
import com.kokuhaku.game.Schedule;
import com.kokuhaku.net.Net;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import com.kokuhaku.client.ui.Anim;
import com.kokuhaku.client.ui.AnimatedButton;
import com.kokuhaku.client.ui.Ease;
import com.kokuhaku.client.ui.Theme;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Your bag: the clues you've found, and nothing more. It doesn't keep a file on
 * anyone (who's in which club, who likes you, who's been off): you remember that
 * yourself. Type a name from memory to see what mentions her, or to ask about her.
 */
public class BagScreen extends Screen implements Motion.Rises {
    /** The girl the clues are narrowed to, or -1 for everything; and what was last typed. */
    private static int about = -1;
    private static String typed = "";

    /** A new run starts with nobody picked. */
    public static void forget() {
        about = -1;
        typed = "";
    }

    /** Whether "Ask about her" would do anything: not for ghosts, the devoted, or while living with her. */
    private final boolean canAsk;
    /** Who you mean, typed from memory. */
    private TextFieldWidget name;

    private final NbtList clues;
    /** Only names and what's become of them, so a typed name can be matched. Never shown as a list. */
    private final NbtList girls;
    private final int guesses;
    /** How many girls your clues still leave, or -1 if the difficulty won't tell you. */
    private final int fits;
    /** False leads left to plant, or -1 if that isn't you. */
    private final int leads;
    /** Friends you could call back, and what it costs. */
    private final List<String> callable;
    private final int ghostCost;
    private double scroll = 0;
    /** Where the list is drawn, easing after the wheel so it glides rather than steps. */
    private final Anim.Follow scrolled = new Anim.Follow(0f, 16f);
    /** When the list last changed (opened, or narrowed to one girl), so its clues come in one after another. */
    private long listedAt = Anim.now();
    private final List<String> signs;

    public BagScreen(NbtCompound data) {
        super(KokuhakuClient.menuText("Your Bag"));
        this.clues = data.getList("Clues", NbtElement.COMPOUND_TYPE);
        this.girls = data.getList("Girls", NbtElement.COMPOUND_TYPE);
        this.guesses = data.getInt("Guesses");
        this.fits = data.getInt("Fits");
        this.leads = data.getInt("Leads");
        this.signs = data.getList("Signs", NbtElement.STRING_TYPE).stream().map(NbtElement::asString).toList();
        this.callable = data.getList("Callable", NbtElement.STRING_TYPE).stream().map(NbtElement::asString).toList();
        this.ghostCost = data.getInt("GhostCost");
        this.canAsk = data.getBoolean("CanAsk");
        // A bigger party's run can leave her index past the end of this class.
        if (about >= girls.size()) about = -1;
    }

    private int left() {
        return Math.max(16, width / 2 - 220);
    }

    private int right() {
        return Math.min(width - 16, width / 2 + 220);
    }

    /** Where the name row sits: under the count, if there is one. */
    private int nameRow() {
        return fits >= 0 ? 52 : 38;
    }

    @Override
    protected void init() {
        if (name != null) typed = name.getText();
        int x = left();
        if (Motion.firstLayout(this)) Motion.opened();
        addDrawableChild(new AnimatedButton(x + 110, 14, 50, 14, KokuhakuClient.menuText("Clues").formatted(Formatting.UNDERLINE), b -> {
        }));
        addDrawableChild(new AnimatedButton(x + 165, 14, 50, 14, KokuhakuClient.menuText("Diary"), b -> Motion.go(new TimetableScreen())));
        int low = height - 22;
        addDrawableChild(new AnimatedButton(x, low, 50, 14, KokuhakuClient.menuText("Phone"), b -> {
            close();
            ClientPlayNetworking.send(Net.OPEN_PHONE, PacketByteBufs.empty());
        }));

        for (int i = 0; i < callable.size(); i++) {
            String who = callable.get(i);
            addDrawableChild(new AnimatedButton(x, low - 16 * (i + 1), Math.min(300, right() - x), 14, KokuhakuClient.menuText("Call " + who + " back as a ghost (" + Schedule.yen(ghostCost) + ")"), b -> {
                PacketByteBuf buf = PacketByteBufs.create();
                buf.writeString(who);
                ClientPlayNetworking.send(Net.CALL_GHOST, buf);
                close();
            }));
        }
        if (ClientRun.party > 1) addDrawableChild(new AnimatedButton(x + 58, low, 120, 14, KokuhakuClient.menuText("Leave a note"), b -> Motion.go(new NoteScreen(this, signs))));
        if (leads > 0) addDrawableChild(new AnimatedButton(x + 186, low, 150, 14, KokuhakuClient.menuText("Plant a false lead (" + leads + " left)"), b -> {
            close();
            ClientPlayNetworking.send(Net.PLANT, PacketByteBufs.empty());
        }));

        // A name, from memory. The bag won't list them for you.
        int row = nameRow();
        // No box of its own: a dark strip with a line under it, the way every typed thing in the game looks.
        name = new TextFieldWidget(textRenderer, x + 4, row + 3, 114, 10, Text.literal("A name"));
        name.setDrawsBackground(false);
        name.setMaxLength(24);
        name.setText(typed);
        name.setPlaceholder(Text.literal("A girl's name…").formatted(Formatting.GRAY));
        name.setChangedListener(t -> typed = t);
        addDrawableChild(name);
        addDrawableChild(new AnimatedButton(x + 126, row, 70, 14, KokuhakuClient.menuText("Her clues"), b -> narrow()));
        if (canAsk) addDrawableChild(new AnimatedButton(x + 200, row, 84, 14, KokuhakuClient.menuText("Ask about her"), b -> {
            int g = named();
            if (g < 0 || girls.getCompound(g).getBoolean("Dead") || girls.getCompound(g).getBoolean("Caught")) return;
            PacketByteBuf buf = PacketByteBufs.create();
            buf.writeVarInt(g);
            ClientPlayNetworking.send(Net.ASK_ABOUT, buf);
            close();
        }));
        if (about >= 0) addDrawableChild(new AnimatedButton(right() - 50, row, 50, 14, KokuhakuClient.menuText("Show all"), b -> {
            about = -1;
            scroll = 0;
            relisted();
            clearAndInit();
        }));
        Motion.stagger(this, children(), 100);
    }

    /** The list's changed: it starts at the top and its clues come in again. */
    private void relisted() {
        listedAt = Anim.now();
        scrolled.snap(0f);
        com.kokuhaku.client.ui.UiSounds.play("kokuhaku:v2.ui_page", 0.35f, 1f);
    }

    /** Only the clues that mention whoever's typed in, if she's anyone. */
    private void narrow() {
        int g = named();
        if (g < 0) return;
        about = g;
        scroll = 0;
        relisted();
        clearAndInit();
    }

    /** The girl whose first (or whole) name was typed, or -1. */
    private int named() {
        String t = (name == null ? typed : name.getText()).strip().toLowerCase(Locale.ROOT);
        if (t.isEmpty()) return -1;
        t = t.replaceAll("\\s+", " ");
        // Exact first, whole or surname next, then a slip of the keyboard: whoever's closest, if only one is.
        int best = -1, bestCost = Integer.MAX_VALUE;
        boolean tie = false;
        for (int i = 0; i < girls.size(); i++) {
            String full = girls.getCompound(i).getString("Name").toLowerCase(Locale.ROOT);
            String[] parts = full.split(" ");
            if (full.equals(t) || parts[0].equals(t)) return i;
            int cost = parts.length > 1 && parts[parts.length - 1].equals(t) ? 0 : Integer.MAX_VALUE;
            for (String c : new String[]{full, parts[0], parts[parts.length - 1]}) {
                int d = distance(c, t);
                if (d <= (c.length() > 5 ? 2 : 1)) cost = Math.min(cost, d);
            }
            if (cost < bestCost) { best = i; bestCost = cost; tie = false; }
            else if (cost == bestCost && cost != Integer.MAX_VALUE) tie = true;
        }
        return tie ? -1 : best;
    }

    /** How many letters you'd change, add or drop to get from one to the other. */
    private static int distance(String a, String b) {
        int[] row = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) row[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            int prev = row[0];
            row[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int keep = row[j];
                row[j] = Math.min(Math.min(row[j] + 1, row[j - 1] + 1), prev + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1));
                prev = keep;
            }
        }
        return row[b.length()];
    }

    /** Developer testing only: types a name in, as a player would, and narrows to her. */
    public void devName(String who) {
        if (name != null) name.setText(who);
        typed = who;
        narrow();
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        // Typing an e into the name shouldn't shut the bag. Escape still does; Enter narrows to her.
        if (name != null && name.isFocused() && keyCode != GLFW.GLFW_KEY_ESCAPE) {
            if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
                narrow();
                return true;
            }
            return super.keyPressed(keyCode, scanCode, modifiers);
        }
        if (client.options.inventoryKey.matchesKey(keyCode, scanCode)) {
            close();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double amount) {
        scroll = Math.max(0, scroll - amount * 14);
        return true;
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        Ui.backdrop(context, this);
        int x = left();
        // One page for the bag's contents, the tabs along its top edge.
        Ui.panel(context, x - 10, 6, right() + 10, height - 4, Motion.in(this));
        Ui.fadeLine(context, x - 8, Math.min(width - 8, width / 2 + 228), 31, 0x90E0283C);
        int row = nameRow();
        context.fill(x, row, x + 120, row + 14, 0x50000000);
        if (name != null && name.isFocused()) Ui.trailLine(context, x, x + 120, row + 13, Ui.ACCENT);
        else context.fill(x, row + 13, x + 120, row + 14, 0x60FFFFFF);
        Icons.draw(context, Icons.BAG, x, 10, 1);
        context.drawTextWithShadow(textRenderer, title, x + 22, 15, 0xFFE8E2E4);

        // Guesses left, as crosshairs, top right.
        int gx = right();
        for (int i = 0; i < guesses; i++) {
            gx -= 18;
            Icons.draw(context, Icons.ACCUSE, gx, 10, 1);
        }
        Text label = KokuhakuClient.menuText("Guesses");
        // Only if there's room for it beside the tabs.
        if (gx - textRenderer.getWidth(label) - 6 > x + 222) context.drawTextWithShadow(textRenderer, label, gx - textRenderer.getWidth(label) - 6, 15, 0xFF9A9AA2);

        renderClues(context);
        super.render(context, mouseX, mouseY, delta);
    }

    private void renderClues(DrawContext context) {
        int left = left(), right = right();
        int top = nameRow() + 22, bottom = height - 28 - 16 * callable.size();
        if (fits >= 0) context.drawTextWithShadow(textRenderer, KokuhakuClient.menuText(fits + (fits == 1 ? " girl still fits" : " girls still fit") + " what you know."), left, 38, fits <= 3 ? 0xFFE0283C : 0xFFD8D0D4);
        // A name that isn't anyone's: say so, quietly.
        String t = name == null ? "" : name.getText().strip();
        int nameEnd = left + (canAsk ? 290 : 202);
        if (!t.isEmpty() && named() < 0 && right - nameEnd > 60) {
            context.drawTextWithShadow(textRenderer, Text.literal(textRenderer.trimToWidth("Nobody in your year by that name.", right - nameEnd)), nameEnd, nameRow() + 3, 0xFF6C6C74);
        }
        // Newest first; only what names her, if you're looking at one girl.
        List<NbtCompound> shown = new ArrayList<>();
        for (int i = clues.size() - 1; i >= 0; i--) shown.add(clues.getCompound(i));
        if (about >= 0 && about < girls.size()) {
            NbtCompound g = girls.getCompound(about);
            String full = g.getString("Name");
            String first = full.split(" ")[0];
            Pattern named = Pattern.compile("\\b" + Pattern.quote(first) + "\\b");
            shown.removeIf(c -> !named.matcher(c.getString("Text")).find() && !c.getString("From").equals(full));
            int n = shown.size();
            context.drawTextWithShadow(textRenderer, KokuhakuClient.menuText("About " + first), left, top, 0xFFE8E2E4);
            String count = n == 0 ? "Nothing you've kept names her." : n == 1 ? "1 thing mentions her." : n + " things mention her.";
            // What you did, and what became of her: those you'd hardly forget.
            String fate = g.getBoolean("Dead") ? " She's dead." : g.getBoolean("Caught") ? " She was one of them." : g.getBoolean("Accused") ? " You said it to her face. It wasn't her." : "";
            context.drawTextWithShadow(textRenderer, Text.literal(count + fate), left, top + 12, 0xFF9A9AA2);
            top += 28;
        } else if (shown.isEmpty()) {
            context.drawTextWrapped(textRenderer, Text.literal("Nothing in here yet. Ask people what they've noticed, and keep your eyes open."), left, top, right - left, 0xFF6C6C74);
        }
        // The scissor doesn't move with the screen as it settles in; the clues do.
        int off = Math.round(Motion.offset(this));
        context.enableScissor(left, top + off, right, bottom + off);
        float glide = scrolled.update((float) scroll);
        int y = top - Math.round(glide);
        int index = 0;
        for (NbtCompound c : shown) {
            // Each clue comes in a moment after the one above it, the first few at least.
            float in = Ease.outCubic((Anim.now() - listedAt - 140 - 35L * Math.min(index++, 12)) / 300f);
            Mystery.Kind kind = Mystery.Kind.values()[c.getInt("Kind")];
            int icon = switch (kind) {
                case NOTE -> Icons.NOTE;
                case TRAIT -> Icons.CLUE;
                case HERRING, ALIBI -> Icons.TALK;
                case HINT -> Icons.EYE;
            };
            int slide = Math.round(8 * (1f - in));
            com.mojang.blaze3d.systems.RenderSystem.enableBlend();
            com.mojang.blaze3d.systems.RenderSystem.setShaderColor(1f, 1f, 1f, Math.max(0.02f, in));
            Icons.draw(context, icon, left + slide, y, 1);
            com.mojang.blaze3d.systems.RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
            List<OrderedText> lines = textRenderer.wrapLines(Text.literal(c.getString("Text")), right - left - 30);
            int ly = y + 2;
            for (OrderedText l : lines) {
                context.drawTextWithShadow(textRenderer, l, left + 24 + slide, ly, Theme.alpha(0xFFE8E2E4, in));
                ly += 10;
            }
            String from = c.getString("From");
            if (c.getInt("Day") > 0) {
                String meta = "Day " + c.getInt("Day") + (from.isEmpty() ? "" : "  ·  from " + from);
                context.drawTextWithShadow(textRenderer, Text.literal(meta), left + 24 + slide, ly, Theme.alpha(0xFF6C6C74, in));
                ly += 10;
            }
            // A hairline between one thing and the next.
            Ui.trailLine(context, left + 24, right - 20, ly + 2, Theme.alpha(0x18FFFFFF, in));
            y = ly + 6;
        }
        context.disableScissor();
        // Don't let it scroll past the last clue.
        int contentHeight = y + Math.round(glide) - top;
        scroll = Math.min(scroll, Math.max(0, contentHeight - (bottom - top)));
        // More than fits: a thin track down the right with where you are on it.
        int view = bottom - top;
        if (contentHeight > view && view > 20) {
            context.fill(right - 2, top, right - 1, bottom, 0x20FFFFFF);
            int thumb = Math.max(12, view * view / contentHeight);
            int at = top + (int) ((view - thumb) * Ease.clamp(glide / Math.max(1f, contentHeight - view)));
            context.fill(right - 3, at, right, at + thumb, 0x90E0283C);
        }
    }
}
