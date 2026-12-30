package com.kokuhaku.screen;

import com.kokuhaku.KokuhakuClient;
import com.kokuhaku.net.Net;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import com.kokuhaku.client.ui.AnimatedButton;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.text.Text;

import java.util.List;

/** Writing something for the others to find in the bag. */
public class NoteScreen extends Screen implements Motion.Rises {
    private static final int WIDE = 300, LONGEST = 80;

    private final Screen parent;
    /** Whose name goes on it. Everyone but the accomplice only has one to pick from. */
    private final List<String> names;
    private int signed = 0;
    private TextFieldWidget field;

    public NoteScreen(Screen parent, List<String> names) {
        super(KokuhakuClient.menuText("Leave a note"));
        this.parent = parent;
        this.names = names;
    }

    private int top() {
        return height / 2 - 62;
    }

    @Override
    protected void init() {
        int x = (width - WIDE) / 2, y = top() + 46;
        String typed = field == null ? "" : field.getText();
        // No box of its own: it sits on a dark strip with a line under it, like the party code.
        field = new TextFieldWidget(textRenderer, x + 4, y + 4, WIDE - 8, 12, Text.empty());
        field.setDrawsBackground(false);
        field.setMaxLength(LONGEST);
        field.setText(typed);
        addDrawableChild(field);
        setInitialFocus(field);
        int low = y + 22;
        if (names.size() > 1) {
            addDrawableChild(new AnimatedButton(x, low, WIDE, 14, signLabel(), b -> {
                signed = (signed + 1) % names.size();
                clearAndInit();
            }));
            low += 16;
        }
        addDrawableChild(new AnimatedButton(x, low + 6, 90, 14, KokuhakuClient.menuText("Leave it"), b -> send()));
        addDrawableChild(new AnimatedButton(x + 100, low + 6, 90, 14, KokuhakuClient.menuText("Back"), b -> Motion.back(parent)));
        Motion.stagger(this, children(), 160);
    }

    @Override
    public void tick() {
        field.tick();
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if ((keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER || keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_KP_ENTER) && field.isFocused()) {
            send();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private Text signLabel() {
        return KokuhakuClient.menuText("Sign it: " + names.get(signed));
    }

    private void send() {
        if (field.getText().isBlank()) return;
        PacketByteBuf buf = PacketByteBufs.create();
        buf.writeString(field.getText());
        buf.writeString(names.get(signed));
        ClientPlayNetworking.send(Net.NOTE, buf);
        close();
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        Ui.backdrop(context, this);
        int x = (width - WIDE) / 2, t = top(), bottom = t + (names.size() > 1 ? 118 : 102);
        float in = Motion.in(this);
        Ui.panel(context, x - 14, t, x + WIDE + 14, bottom, in);
        Ui.heading(context, textRenderer, title, width / 2, t + 8, 1.2f, in);
        Ui.small(context, textRenderer, "Left in the bag for the others to find.", width / 2, t + 30, Ui.MUTED, true);
        int y = t + 46;
        context.fill(x, y, x + WIDE, y + 17, 0x50000000);
        if (field.isFocused()) Ui.trailLine(context, x, x + WIDE, y + 16, Ui.ACCENT);
        else context.fill(x, y + 16, x + WIDE, y + 17, 0x60FFFFFF);
        if (field.getText().isEmpty() && !field.isFocused()) Ui.small(context, textRenderer, "Write something...", x + 4, y + 5, Ui.FAINT, false);
        String count = field.getText().length() + " / " + LONGEST;
        Ui.small(context, textRenderer, count, x + WIDE - (int) (textRenderer.getWidth(count) * 0.75f), y - 8, field.getText().length() >= LONGEST ? Ui.ACCENT : Ui.FAINT, false);
        super.render(context, mouseX, mouseY, delta);
    }
}
