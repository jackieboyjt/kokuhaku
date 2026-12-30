package com.kokuhaku.screen;

import com.kokuhaku.KokuhakuClient;
import com.kokuhaku.client.Cutscene;
import com.kokuhaku.client.DevShots;
import com.kokuhaku.client.ui.AnimatedButton;
import com.kokuhaku.client.ui.Anim;
import com.kokuhaku.game.Talk;
import com.kokuhaku.net.Net;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

import java.util.List;

/** The walk in: the camera keeps going while people talk to you in a box at the bottom of the screen. */
public class WalkScreen extends CutsceneScreen {
    private static final float CHARS_PER_SECOND = 45f;
    private static final int BOX_HEIGHT = 96;
    private static final long LINGER_MS = 8000, LOOKS_AT_THEM_MS = 5000, RISE_MS = 260, FADE_MS = 600;
    /** The answers, as face to face: held back until the line's out, then in one after another. */
    private static final long ANSWER_GAP_MS = 70, ANSWER_IN_MS = 260;

    private String name = "", line = "";
    private List<String> options = List.of();
    private long shown = 0;
    /** When the line finished typing out, or 0 while it's still going. */
    private long finishedAt = 0L;
    private int photos = 0;
    /** Letters that have had their tick, and when the last tick was. */
    private int ticked = 0;
    private long lastTick = 0L;
    /** Whoever's talking, if the plate's their own name: their face goes by it. */
    private com.kokuhaku.entity.StudentEntity face = null;

    /** What someone just said, and any answers you can give. */
    public void show(NbtCompound nbt) {
        name = nbt.getString("Name");
        line = nbt.getString("Line");
        NbtList list = nbt.getList("Options", NbtElement.STRING_TYPE);
        options = list.stream().map(NbtElement::asString).toList();
        shown = System.currentTimeMillis();
        Cutscene.speaker = nbt.getInt("Speaker");
        Cutscene.speakerUntil = shown + LOOKS_AT_THEM_MS;
        ticked = 0;
        finishedAt = 0L;
        face = client == null || client.world == null || Cutscene.speaker < 0 ? null : DialogueScreen.faceOf(client.world.getEntityById(Cutscene.speaker), name);
        clearAndInit();
    }

    @Override
    protected boolean swallowsInput() {
        return false;
    }

    @Override
    protected void init() {
        GLFW.glfwSetInputMode(client.getWindow().getHandle(), GLFW.GLFW_CURSOR, options.isEmpty() ? GLFW.GLFW_CURSOR_HIDDEN : GLFW.GLFW_CURSOR_NORMAL);
        int x = width / 2 - half() + 10, y = height - 12 - options.size() * 15;
        for (int i = 0; i < options.size(); i++) {
            int option = i;
            var button = new AnimatedButton(x, y + i * 15, half() * 2 - 20, 14, KokuhakuClient.menuText(options.get(i)), b -> answer(option))
                    .glyph(">");
            // A resize after the line's out shouldn't play them in again; until it's out, they wait.
            if (finishedAt == 0L) button.enterAt(Long.MAX_VALUE / 2, ANSWER_IN_MS);
            else button.noEntrance();
            addDrawableChild(button);
        }
    }

    /** Half the box. Narrower on a small screen, so nothing hangs off the edge. */
    private int half() {
        return width >= 360 ? 180 : width / 2 - 6;
    }

    private void answer(int option) {
        PacketByteBuf buf = PacketByteBufs.create();
        buf.writeVarInt(Talk.ID);
        buf.writeVarInt(option);
        ClientPlayNetworking.send(Net.CHOOSE, buf);
        options = List.of();
        clearAndInit();
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_SPACE && Cutscene.skippable()) ClientPlayNetworking.send(Net.SKIP_WALK, PacketByteBufs.empty());
        return true;
    }

    @Override
    public void tick() {
        super.tick();
        if (DevShots.ON && photos < 4 && Cutscene.progress() > 0.12f + photos * 0.24f) {
            photos++;
            DevShots.take();
        }
        // Developer testing only: KOKUHAKU_ANSWER=n picks the nth answer (or the last, if there are fewer) after a moment.
        if (AUTO_ANSWER >= 0 && !options.isEmpty() && System.currentTimeMillis() - shown > 3500) answer(Math.min(AUTO_ANSWER, options.size() - 1));
    }

    private static final int AUTO_ANSWER = System.getenv("KOKUHAKU_ANSWER") == null ? -1 : Integer.parseInt(System.getenv("KOKUHAKU_ANSWER"));

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        int black = (int) (Cutscene.blackness() * 255);
        if (black > 0) context.fill(0, 0, width, height, black << 24);
        renderBars(context);
        renderTray(context);
        if (com.kokuhaku.client.ClientRun.tray == null && Cutscene.skippable()) context.drawTextWithShadow(textRenderer, KokuhakuClient.menuText("Space: skip"), width - 72, 8, 0x80FFFFFF);
        long since = System.currentTimeMillis() - shown;
        int count = (int) Math.min(line.length(), since / 1000f * CHARS_PER_SECOND);
        if (count >= line.length() && finishedAt == 0L) {
            finishedAt = System.currentTimeMillis();
            long at = Anim.now();
            int i = 0;
            for (var child : children()) if (child instanceof AnimatedButton b) b.enterAt(at + ANSWER_GAP_MS * i++, ANSWER_IN_MS);
        }
        if (line.isEmpty() || options.isEmpty() && since > LINGER_MS) return;
        // The same box as talking face to face: it rises in, and with nothing to answer it sinks away at the end.
        float alpha = Ui.easeOut(since / (float) RISE_MS);
        if (options.isEmpty()) alpha *= 1f - Ui.easeInOut((since - (LINGER_MS - FADE_MS)) / (float) FADE_MS);
        int left = width / 2 - half(), right = width / 2 + half(), top = height - BOX_HEIGHT;
        var m = context.getMatrices();
        m.push();
        m.translate(0, (1f - Ui.easeOut(since / (float) RISE_MS)) * 10f, 0);
        int bob = count < line.length() && count > 0 && Character.isLetter(line.charAt(count - 1)) ? (count / 3) % 2 : 0;
        DialogueScreen.drawBox(context, left, top, right, height - 8, name, DialogueScreen.portraitOf(face), bob, alpha);
        if (count > ticked) {
            boolean letter = false;
            for (int i = ticked; i < count; i++) if (Character.isLetterOrDigit(line.charAt(i))) letter = true;
            ticked = count;
            long now = System.currentTimeMillis();
            if (letter && now - lastTick >= DialogueScreen.TICK_GAP_MS) {
                lastTick = now;
                DialogueScreen.tick(name, DialogueScreen.pitchOf(name));
            }
        }
        List<OrderedText> lines = textRenderer.wrapLines(Text.literal(line.substring(0, count)), right - left - 24);
        int y = top + 16;
        for (OrderedText l : lines) {
            context.drawTextWithShadow(textRenderer, l, left + 12, y, Ui.fade(0xFFEDE7E9, alpha));
            y += 10;
        }
        m.pop();
        for (var child : children()) if (child instanceof MenuButton button) button.render(context, mouseX, mouseY, delta);
    }
}
