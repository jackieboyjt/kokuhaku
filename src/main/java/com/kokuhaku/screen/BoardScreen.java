package com.kokuhaku.screen;

import com.kokuhaku.Kokuhaku;
import com.kokuhaku.KokuhakuClient;
import com.kokuhaku.entity.StudentEntity;
import com.kokuhaku.game.SuspectBoard;
import com.kokuhaku.net.Net;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * The corkboard on your bedroom wall. Every girl it could be, as a photo with her
 * name and class; what you've found out pinned up down the side, each note linked
 * to the girls it could be true of, as far as you know them. Hover a photo to see
 * which notes she fits, hover a note to see who it fits. Click a photo to cross
 * her off, again to put her back; right-click to circle her. Nobody else crosses
 * anyone off.
 */
public class BoardScreen extends Screen implements Motion.Rises {
    private record Girl(int id, String first, String cls, boolean dead, int diedOn, boolean accused, boolean caught, boolean known, String memo) {
    }

    private record Note(String text, String from, int day, int kind, int[] links, int number, String needs) {
    }

    private static final int CROSS_MS = 260;

    private final List<Girl> girls = new ArrayList<>();
    private final int[] marks;
    private final long[] changed;
    private final List<Note> notes = new ArrayList<>();
    /** The notes that say what she's like, in the order they were pinned: one dot each on every photo. */
    private final List<Note> linkable = new ArrayList<>();
    private final List<String[]> gone = new ArrayList<>();
    private final boolean canMark;
    private final int guesses, party;
    private final long opened = System.currentTimeMillis();
    /** A stand-in for each girl to photograph, made when first needed. */
    private final StudentEntity[] sitters;
    private double scroll = 0;
    private int hoveredGirl = -1, hoveredNote = -1;
    /** Where each visible note's pin is this frame, for the string. */
    private final int[][] pinAt;

    public BoardScreen(NbtCompound data) {
        super(KokuhakuClient.menuText("Suspects"));
        NbtList g = data.getList("Girls", NbtElement.COMPOUND_TYPE);
        marks = new int[g.size()];
        changed = new long[g.size()];
        sitters = new StudentEntity[g.size()];
        for (int i = 0; i < g.size(); i++) {
            NbtCompound c = g.getCompound(i);
            String name = c.getString("Name");
            girls.add(new Girl(c.getInt("Id"), name.contains(" ") ? name.substring(0, name.indexOf(' ')) : name, c.getString("Class"),
                    c.getBoolean("Dead"), c.getInt("DiedOn"), c.getBoolean("Accused"), c.getBoolean("Caught"), c.getBoolean("Known"), c.getString("Memo")));
            marks[i] = c.getInt("Mark");
        }
        List<NbtCompound> raw = new ArrayList<>();
        for (NbtElement e : data.getList("Notes", NbtElement.COMPOUND_TYPE)) raw.add((NbtCompound) e);
        // Pinned up in the order you came by them: the oldest is number one.
        raw.sort(Comparator.comparingInt(c -> c.getInt("Day")));
        int n = 0;
        for (NbtCompound c : raw) {
            int kind = c.getInt("Kind");
            boolean dots = kind != SuspectBoard.SAID;
            Note note = new Note(c.getString("Text"), c.getString("From"), c.getInt("Day"), kind, c.getIntArray("Links"), dots ? ++n : 0, c.getString("Needs"));
            notes.add(note);
            if (dots) linkable.add(note);
        }
        for (NbtElement e : data.getList("Gone", NbtElement.COMPOUND_TYPE)) {
            NbtCompound c = (NbtCompound) e;
            gone.add(new String[]{c.getString("Name"), Integer.toString(c.getInt("Day"))});
        }
        canMark = data.getBoolean("CanMark");
        guesses = data.getInt("Guesses");
        party = Math.max(1, data.getInt("Party"));
        pinAt = new int[notes.size()][];
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    private int left() {
        return Math.max(12, width / 2 - 320);
    }

    private int right() {
        return Math.min(width - 12, width / 2 + 320);
    }

    /** Where the photos end and the notes begin. */
    private int split() {
        return left() + (int) ((right() - left()) * 0.6f);
    }

    private int cols() {
        return girls.size() > 20 ? 6 : 5;
    }

    private int gridTop() {
        return 38;
    }

    private int gridBottom() {
        return height - 30;
    }

    private int cellW() {
        return (split() - left()) / cols();
    }

    private int cellH() {
        int rows = (girls.size() + cols() - 1) / cols();
        return Math.min((gridBottom() - gridTop()) / Math.max(1, rows), (int) (cellW() * 1.25f));
    }

    private int girlAt(double mx, double my) {
        int c = (int) Math.floor((mx - left()) / cellW()), r = (int) Math.floor((my - gridTop()) / cellH());
        if (mx < left() || c < 0 || c >= cols() || my < gridTop() || r < 0) return -1;
        int i = r * cols() + c;
        return i < girls.size() ? i : -1;
    }

    private boolean markable(int i) {
        Girl g = girls.get(i);
        return canMark && !g.dead() && !g.caught() && !g.accused();
    }

    private int stillOn() {
        int n = 0;
        for (int i = 0; i < girls.size(); i++) {
            Girl g = girls.get(i);
            if (!g.dead() && !g.caught() && !g.accused() && marks[i] != 3) n++;
        }
        return n;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int i = girlAt(mouseX, mouseY);
        if (i >= 0 && markable(i) && (button == 0 || button == 1)) {
            int was = marks[i];
            marks[i] = button == 0 ? (was == 3 ? 0 : 3) : (was == 1 ? 0 : 1);
            changed[i] = System.currentTimeMillis();
            PacketByteBuf buf = PacketByteBufs.create();
            buf.writeVarInt(girls.get(i).id());
            buf.writeVarInt(marks[i]);
            buf.writeString(girls.get(i).memo());
            ClientPlayNetworking.send(Net.MARK, buf);
            client.getSoundManager().play(PositionedSoundInstance.master(marks[i] == 0 ? SoundEvents.ITEM_BOOK_PAGE_TURN : SoundEvents.UI_CARTOGRAPHY_TABLE_TAKE_RESULT,
                    marks[i] == 3 ? 0.8f : 1.2f, 0.7f));
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    private int devStep = 0;

    /** Developer testing only (KOKUHAKU_STAGE=board): a photograph as it opens, one with a photo hovered, one with a note hovered. */
    @Override
    public void tick() {
        String stage = System.getenv("KOKUHAKU_STAGE");
        if (!com.kokuhaku.client.DevShots.ON || stage == null || !stage.startsWith("board")) return;
        long t = System.currentTimeMillis() - opened;
        double scale = client.getWindow().getScaleFactor();
        long window = client.getWindow().getHandle();
        if (devStep == 0 && t > 1800) {
            GLFW.glfwSetCursorPos(window, 2, 2);
            com.kokuhaku.client.DevShots.take();
            devStep++;
        } else if (devStep == 1 && t > 2600) {
            // The girl who fits the most of what's pinned up.
            int best = 0, most = -1;
            for (int i = 0; i < girls.size(); i++) {
                int n = 0;
                for (Note note : linkable) if (i < note.links().length && note.links()[i] == SuspectBoard.FITS) n++;
                if (n > most && !girls.get(i).dead()) {
                    most = n;
                    best = i;
                }
            }
            int x = left() + (best % cols()) * cellW() + cellW() / 2, y = gridTop() + (best / cols()) * cellH() + cellH() / 3;
            GLFW.glfwSetCursorPos(window, x * scale, y * scale);
            devStep++;
        } else if (devStep == 2 && t > 3600) {
            com.kokuhaku.client.DevShots.take();
            devStep++;
        } else if (devStep == 3 && t > 4300) {
            if (pinAt.length > 0 && pinAt[0] != null) GLFW.glfwSetCursorPos(window, (pinAt[0][0] + 30) * scale, (pinAt[0][1] + 2) * scale);
            devStep++;
        } else if (devStep == 4 && t > 5300) {
            com.kokuhaku.client.DevShots.take();
            devStep++;
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double amount) {
        if (mouseX >= split()) scroll = Math.max(0, scroll - amount * 14);
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (client.options.inventoryKey.matchesKey(keyCode, scanCode)) {
            close();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        Ui.backdrop(context, this);
        int l = left(), r = right();
        Ui.panel(context, l - 10, 6, r + 10, height - 4, Motion.in(this));
        Icons.draw(context, Icons.EYE, l, 10, 1);
        context.drawTextWithShadow(textRenderer, title, l + 22, 15, Ui.INK);
        // Guesses left, as crosshairs, top right, as in the bag.
        int gx = r;
        for (int i = 0; i < guesses; i++) {
            gx -= 18;
            Icons.draw(context, Icons.ACCUSE, gx, 10, 1);
        }
        Ui.fadeLine(context, l - 8, r + 8, 31, 0x90E0283C);

        // How many are left, the first thing you read.
        int left = stillOn();
        String count = Integer.toString(left);
        int cx = l + 22 + textRenderer.getWidth(title) + 14;
        context.getMatrices().push();
        context.getMatrices().translate(cx, 12, 0);
        context.getMatrices().scale(1.5f, 1.5f, 1f);
        context.drawTextWithShadow(textRenderer, Text.literal(count), 0, 0, left <= party ? Ui.ACCENT : Ui.INK);
        context.getMatrices().pop();
        int cw = (int) (textRenderer.getWidth(count) * 1.5f);
        String of = (left == 1 ? " girl" : " girls") + " still on your board, of " + girls.size() + ".";
        context.drawTextWithShadow(textRenderer, Text.literal(textRenderer.trimToWidth(of, Math.max(0, gx - cx - cw - 8))), cx + cw + 2, 15, Ui.SOFT);

        hoveredGirl = girlAt(mouseX, mouseY);
        hoveredNote = -1;
        renderNotes(context, mouseX, mouseY);
        renderGrid(context, mouseX, mouseY);
        renderString(context);
        renderFooter(context);
        super.render(context, mouseX, mouseY, delta);
    }

    // ------------------------------------------------------------------ photos

    private void renderGrid(DrawContext context, int mouseX, int mouseY) {
        int cellW = cellW(), cellH = cellH();
        long now = System.currentTimeMillis();
        Note lookingAt = hoveredNote >= 0 ? notes.get(hoveredNote) : null;
        for (int i = 0; i < girls.size(); i++) {
            Girl g = girls.get(i);
            int x = left() + (i % cols()) * cellW, y = gridTop() + (i / cols()) * cellH;
            int w = cellW - 4, h = cellH - 4;
            float in = Ui.easeOut((now - opened - i * 18L) / 300f);
            if (in <= 0.01f) continue;
            y += (int) ((1f - in) * 6);
            boolean hovered = i == hoveredGirl;
            int link = lookingAt == null || i >= lookingAt.links().length ? -1 : lookingAt.links()[i];

            // The card, and a frame that says how it stands with whatever you're looking at.
            context.fill(x, y, x + w, y + h, Ui.fade(0xF0141014, in));
            int px = x + 2, py = y + 2, pw = w - 4, ph = h - 19;
            context.fillGradient(px, py, px + pw, py + ph, 0xFF3A343E, 0xFF1A161C);
            photograph(context, i, px, py, pw, ph, hovered ? mouseX : -1, mouseY);
            // Everything else goes over the photograph, which is drawn in depth.
            context.draw();
            context.getMatrices().push();
            context.getMatrices().translate(0, 0, 160);
            int frame = hovered && markable(i) ? 0xC0E0283C : link == SuspectBoard.FITS ? 0xFFE0283C : link == SuspectBoard.NAMED ? 0xC0E8E2E4 : 0x26FFFFFF;
            outline(context, x, y, x + w, y + h, Ui.fade(frame, in));
            if (marks[i] == 1) outline(context, x - 1, y - 1, x + w + 1, y + h + 1, Ui.fade(Ui.ACCENT, in));
            // Crossed off, dead, or already said: the photo goes dark under whatever's on it.
            boolean crossed = marks[i] == 3;
            if (g.dead() || g.accused() || crossed) context.fill(px, py, px + pw, py + ph, g.dead() ? 0xC8000000 : 0x98000000);
            // Her name under the photo, and her class.
            int nameColor = g.dead() ? Ui.MUTED : crossed ? 0xFFA09498 : Ui.INK;
            int clsW = smallWidth(g.cls());
            if (textRenderer.getWidth(g.first()) <= pw) {
                context.drawTextWithShadow(textRenderer, Text.literal(g.first()), px, py + ph + 2, Ui.fade(nameColor, in));
            } else {
                Ui.small(context, textRenderer, g.first(), px, py + ph + 3, Ui.fade(nameColor, in), false);
            }
            // The class sits on the dot row, at the right, so a long name never runs into it.
            Ui.small(context, textRenderer, g.cls(), x + w - 3 - clsW, y + h - 7, Ui.fade(Ui.MUTED, in), false);
            dots(context, i, x + 3, y + h - 6, w - 10 - clsW, in);

            if (g.dead()) {
                band(context, px, py + ph / 2 - 5, pw, "Died day " + g.diedOn(), Ui.SOFT, 0xE0000000);
            } else if (g.caught()) {
                band(context, px, py + ph / 2 - 5, pw, "Her.", Ui.INK, 0xD0A01828);
            } else if (g.accused()) {
                band(context, px, py + ph / 2 - 5, pw, "Not her", Ui.SOFT, 0xD0201418);
            } else if (crossed) {
                float t = changed[i] == 0 ? 1f : Ui.easeOut((now - changed[i]) / (float) CROSS_MS);
                cross(context, px + 3, py + 3, px + pw - 3, py + ph - 3, t);
            }
            if (marks[i] == 1 && !g.dead()) {
                String tag = "Her?";
                int tw = smallWidth(tag) + 5;
                context.fill(x + w - tw, y, x + w, y + 9, 0xE0A01828);
                Ui.small(context, textRenderer, tag, x + w - tw + 3, y + 2, Ui.INK, false);
            }
            // A note you're looking at that can't be her: the whole card sinks back.
            if (link == SuspectBoard.DOESNT) context.fill(x, y, x + w, y + h, 0xA0000000);
            context.draw();
            context.getMatrices().pop();
        }
    }

    /** Head and shoulders, in her uniform, looking at you; or at the mouse, if it's on her. */
    private void photograph(DrawContext context, int i, int px, int py, int pw, int ph, int mouseX, int mouseY) {
        if (client.world == null) return;
        if (sitters[i] == null) {
            StudentEntity e = new StudentEntity(Kokuhaku.STUDENT, client.world);
            e.setSkin(girls.get(i).id());
            sitters[i] = e;
        }
        int size = Math.max(8, (int) (ph * 1.35f));
        int cx = px + pw / 2, feet = py + 2 + (int) (size * 2.08f);
        float lookX = mouseX < 0 ? 0f : cx - mouseX, lookY = mouseX < 0 ? 0f : feet - size * 1.62f - mouseY;
        context.enableScissor(px, py, px + pw, py + ph);
        InventoryScreen.drawEntity(context, cx, feet, size, lookX, lookY, sitters[i]);
        context.disableScissor();
    }

    /** One dot for each note that says what she's like: red if it fits her, a ring if you can't know yet, faint if it doesn't. */
    private void dots(DrawContext context, int i, int x, int y, int room, float in) {
        if (linkable.isEmpty()) return;
        int step = Math.max(3, Math.min(5, room / linkable.size()));
        int fits = 0;
        for (int k = 0; k < linkable.size(); k++) {
            int[] links = linkable.get(k).links();
            int link = i < links.length ? links[i] : 0;
            int dx = x + k * step;
            if (dx + 3 > x + room) break;
            switch (link) {
                case SuspectBoard.FITS -> {
                    context.fill(dx, y, dx + 3, y + 3, Ui.fade(Ui.ACCENT, in));
                    fits++;
                }
                case SuspectBoard.UNKNOWN -> outline(context, dx, y, dx + 3, y + 3, Ui.fade(0xFF8C7C80, in));
                default -> context.fill(dx + 1, y + 1, dx + 2, y + 2, Ui.fade(0xFF4A4248, in));
            }
        }
        // Said about her by name: a pale tick after the dots.
        for (Note n : notes) {
            if (n.kind() == SuspectBoard.SAID && i < n.links().length && n.links()[i] == SuspectBoard.NAMED) {
                int dx = x + Math.min(linkable.size(), room / step) * step + 2;
                context.fill(dx, y, dx + 1, y + 3, Ui.fade(Ui.INK, in));
                break;
            }
        }
    }

    private void band(DrawContext context, int x, int y, int w, String text, int color, int back) {
        context.fill(x, y, x + w, y + 11, back);
        Ui.small(context, textRenderer, text, x + (w - smallWidth(text)) / 2, y + 3, color, false);
    }

    /** How wide Ui.small draws this: in the menu font, at three quarters. */
    private int smallWidth(String text) {
        return (int) (textRenderer.getWidth(KokuhakuClient.menuText(text)) * 0.75f);
    }

    /** A red cross drawn in two strokes, as it'd be in pen. */
    private static void cross(DrawContext context, int x1, int y1, int x2, int y2, float t) {
        float a = Math.min(1f, t * 2f), b = Math.max(0f, t * 2f - 1f);
        stroke(context, x1, y1, x1 + (x2 - x1) * a, y1 + (y2 - y1) * a, 0xE0D01C30);
        if (b > 0f) stroke(context, x2, y1, x2 - (x2 - x1) * b, y1 + (y2 - y1) * b, 0xE0D01C30);
    }

    private static void stroke(DrawContext context, float x1, float y1, float x2, float y2, int color) {
        float dx = x2 - x1, dy = y2 - y1, len = (float) Math.sqrt(dx * dx + dy * dy);
        if (len < 0.5f) return;
        float nx = -dy / len, ny = dx / len;
        Ui.quad(context, x1 + nx, y1 + ny, color, x2 + nx, y2 + ny, color, x2 - nx, y2 - ny, color, x1 - nx, y1 - ny, color);
        context.draw();
    }

    private static void outline(DrawContext context, int x1, int y1, int x2, int y2, int color) {
        context.fill(x1, y1, x2, y1 + 1, color);
        context.fill(x1, y2 - 1, x2, y2, color);
        context.fill(x1, y1, x1 + 1, y2, color);
        context.fill(x2 - 1, y1, x2, y2, color);
    }

    // ------------------------------------------------------------------ notes

    private int notesBottom() {
        return gridBottom() - (gone.isEmpty() ? 0 : 12 + 13 * goneRows());
    }

    private int goneRows() {
        int x = 0, rows = 1, room = right() - split() - 12;
        for (String[] d : gone) {
            int w = chipWidth(d);
            if (x + w > room) {
                rows++;
                x = 0;
            }
            x += w + 4;
        }
        return Math.min(rows, 3);
    }

    private int chipWidth(String[] d) {
        return textRenderer.getWidth(d[0]) + (int) (textRenderer.getWidth("day " + d[1]) * 0.75f) + 12;
    }

    private void renderNotes(DrawContext context, int mouseX, int mouseY) {
        int x = split() + 12, rgt = right(), top = gridTop() + 12, bottom = notesBottom();
        context.fill(split() + 4, gridTop() - 2, split() + 5, gridBottom(), 0x18FFFFFF);
        context.drawTextWithShadow(textRenderer, KokuhakuClient.menuText("Pinned up"), x, top - 11, Ui.SOFT);
        if (notes.isEmpty()) {
            context.drawTextWrapped(textRenderer, Text.literal("Nothing yet. Ask people what they've noticed about her, and keep your eyes open on the way home."),
                    x, top + 4, rgt - x, Ui.FAINT);
        }
        Girl looking = hoveredGirl >= 0 ? girls.get(hoveredGirl) : null;
        context.enableScissor(x - 6, top, rgt + 1, bottom);
        int y = top + 2 - (int) scroll;
        for (int k = 0; k < notes.size(); k++) {
            Note n = notes.get(k);
            List<OrderedText> lines = textRenderer.wrapLines(Text.literal(n.text()), rgt - x - 14);
            int h = lines.size() * 10 + 11;
            int link = looking == null || hoveredGirl >= n.links().length ? -1 : n.links()[hoveredGirl];
            boolean over = mouseX >= x - 4 && mouseX < rgt && mouseY >= Math.max(top, y - 1) && mouseY < Math.min(bottom, y + h) && hoveredGirl < 0;
            if (over) {
                hoveredNote = k;
                context.fill(x - 4, y - 2, rgt, y + h - 1, 0x22E0283C);
            }
            // The pin, with its number.
            boolean lit = link == SuspectBoard.FITS || link == SuspectBoard.NAMED || over;
            int pin = lit ? Ui.ACCENT : n.kind() == SuspectBoard.SAID ? 0xFF8C7C80 : 0xFFA01828;
            context.fill(x, y + 1, x + 5, y + 6, pin);
            context.fill(x + 1, y + 2, x + 2, y + 3, 0x80FFFFFF);
            pinAt[k] = y >= top && y < bottom ? new int[]{x + 2, y + 3} : null;
            if (n.number() > 0) Ui.small(context, textRenderer, Integer.toString(n.number()), x, y + 8, Ui.MUTED, false);
            int color = looking == null ? Ui.INK : link == SuspectBoard.FITS || link == SuspectBoard.NAMED ? Ui.INK : link == SuspectBoard.UNKNOWN ? Ui.SOFT : Ui.FAINT;
            int ly = y;
            for (OrderedText line : lines) {
                context.drawTextWithShadow(textRenderer, line, x + 10, ly, color);
                ly += 10;
            }
            String how = switch (n.kind()) {
                case SuspectBoard.FOUND -> "found";
                case SuspectBoard.SAID -> n.from().isEmpty() ? "said" : "from " + n.from();
                default -> n.from().isEmpty() ? "noticed" : "from " + n.from();
            };
            String meta = (n.day() > 0 ? "Day " + n.day() + "  ·  " : "") + how;
            if (link == SuspectBoard.UNKNOWN && !n.needs().isEmpty()) meta += "  ·  you don't know her " + n.needs() + " yet";
            Ui.small(context, textRenderer, meta, x + 10, ly + 1, link == SuspectBoard.UNKNOWN ? 0xFFB08890 : Ui.MUTED, false);
            y += h + 4;
        }
        context.disableScissor();
        int content = y + (int) scroll - top;
        scroll = Math.min(scroll, Math.max(0, content - (bottom - top)));
        int view = bottom - top;
        if (content > view && view > 20) {
            context.fill(rgt + 3, top, rgt + 4, bottom, 0x20FFFFFF);
            int thumb = Math.max(12, view * view / content);
            int at = top + (int) ((view - thumb) * (scroll / Math.max(1f, content - view)));
            context.fill(rgt + 2, at, rgt + 5, at + thumb, 0x90E0283C);
        }
        renderGone(context, x, bottom + 6);
    }

    /** Everyone who's died: a dark card each, with the day. */
    private void renderGone(DrawContext context, int x, int y) {
        if (gone.isEmpty()) return;
        Ui.small(context, textRenderer, "Gone", x, y, Ui.MUTED, false);
        int cx = x, cy = y + 8, room = right() - split() - 12, rows = 1;
        for (String[] d : gone) {
            int w = chipWidth(d);
            if (cx + w > x + room) {
                if (++rows > 3) break;
                cx = x;
                cy += 13;
            }
            context.fill(cx, cy, cx + w, cy + 11, 0xF0060406);
            outline(context, cx, cy, cx + w, cy + 11, 0x30FFFFFF);
            context.fill(cx, cy, cx + 2, cy + 11, 0xFF2A2428);
            context.drawTextWithShadow(textRenderer, Text.literal(d[0]), cx + 5, cy + 2, Ui.SOFT);
            Ui.small(context, textRenderer, "day " + d[1], cx + 7 + textRenderer.getWidth(d[0]), cy + 3, Ui.MUTED, false);
            cx += w + 4;
        }
    }

    /** Red string from the photo you're on to every note it fits. */
    private void renderString(DrawContext context) {
        if (hoveredGirl < 0) return;
        int cellW = cellW(), cellH = cellH();
        int gx = left() + (hoveredGirl % cols()) * cellW + (cellW - 4) / 2, gy = gridTop() + (hoveredGirl / cols()) * cellH + 1;
        context.getMatrices().push();
        context.getMatrices().translate(0, 0, 300);
        for (int k = 0; k < notes.size(); k++) {
            Note n = notes.get(k);
            if (pinAt[k] == null || hoveredGirl >= n.links().length) continue;
            int link = n.links()[hoveredGirl];
            if (link != SuspectBoard.FITS && link != SuspectBoard.NAMED) continue;
            // A little slack in it: down from the photo, then across.
            float sag = 10f;
            float mx = (gx + pinAt[k][0]) / 2f, my = (gy + pinAt[k][1]) / 2f + sag;
            int color = link == SuspectBoard.FITS ? 0xC0D01C30 : 0x90E8E2E4;
            thin(context, gx, gy, mx, my, color);
            thin(context, mx, my, pinAt[k][0], pinAt[k][1], color);
        }
        context.fill(gx - 1, gy - 1, gx + 2, gy + 2, Ui.ACCENT);
        context.draw();
        context.getMatrices().pop();
    }

    private static void thin(DrawContext context, float x1, float y1, float x2, float y2, int color) {
        float dx = x2 - x1, dy = y2 - y1, len = (float) Math.sqrt(dx * dx + dy * dy);
        if (len < 0.5f) return;
        float nx = -dy / len * 0.5f, ny = dx / len * 0.5f;
        Ui.quad(context, x1 + nx, y1 + ny, color, x2 + nx, y2 + ny, color, x2 - nx, y2 - ny, color, x1 - nx, y1 - ny, color);
        context.draw();
    }

    // ------------------------------------------------------------------ the bottom

    private void renderFooter(DrawContext context) {
        int l = left(), y = height - 28;
        Ui.fadeLine(context, l - 8, right() + 8, y - 3, 0x30FFFFFF);
        String how = !canMark ? "This isn't your board. You can look." : hoveredGirl >= 0 && !markable(hoveredGirl) ? "Nothing to decide about her now."
                : hoveredGirl >= 0 ? (marks[hoveredGirl] == 3 ? "Click to put " + girls.get(hoveredGirl).first() + " back." : "Click to cross " + girls.get(hoveredGirl).first() + " off. Right-click to circle her.")
                : "Click a photo to cross her off, or to put her back. Right-click to circle her.";
        Ui.small(context, textRenderer, how, l, y, Ui.SOFT, false);
        Icons.draw(context, Icons.ACCUSE, l - 2, y + 7, 1);
        String accuse = guesses <= 0 ? "You've no more guesses."
                : "To name her, find her and say it to her face: \"It was you.\"  " + guesses + (guesses == 1 ? " guess left." : " guesses left.");
        Ui.small(context, textRenderer, accuse, l + 16, y + 12, guesses <= 1 ? 0xFFD06070 : Ui.MUTED, false);
        // What the dots under each photo mean, drawn as they are drawn there.
        String[] words = {"fits", "can't tell yet", "doesn't"};
        int lw = 0;
        for (String w : words) lw += (int) (textRenderer.getWidth(w) * 0.75f) + 14;
        if (linkable.isEmpty() || right() - lw < l + 340) return;
        int x = right() - lw, dy = y + 13;
        for (int k = 0; k < words.length; k++) {
            if (k == 0) context.fill(x, dy, x + 3, dy + 3, Ui.ACCENT);
            else if (k == 1) outline(context, x, dy, x + 3, dy + 3, 0xFF8C7C80);
            else context.fill(x + 1, dy + 1, x + 2, dy + 2, 0xFF6A6268);
            Ui.small(context, textRenderer, words[k], x + 6, y + 12, Ui.FAINT, false);
            x += (int) (textRenderer.getWidth(words[k]) * 0.75f) + 14;
        }
    }
}
