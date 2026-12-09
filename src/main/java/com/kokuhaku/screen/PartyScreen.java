package com.kokuhaku.screen;

import com.kokuhaku.KokuhakuClient;
import com.kokuhaku.client.Party;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

/** Make an invite code for your friends, or type in one of theirs. */
public class PartyScreen extends Screen {
    private final Screen parent;
    private TextFieldWidget field;
    private String typed = "";
    private String shownCode = "";
    private boolean shownInviting = false;

    public PartyScreen(Screen parent) {
        super(KokuhakuClient.menuText("Party"));
        this.parent = parent;
    }

    /** With no code yet there's nothing to show under the invite button, so the join half moves up to meet it. */
    private int gap() {
        return Party.code.isEmpty() ? 18 : 0;
    }

    /** The top of the invite half, kept so the panel sits in the middle whichever size it is. */
    private int top() {
        return height / 2 - 66 + gap() / 2;
    }

    private int left() {
        return width / 2 - 130;
    }

    @Override
    protected void init() {
        shownCode = Party.code;
        shownInviting = Party.inviting;
        int x = left(), y = top(), j = y - gap();
        if (Party.code.isEmpty()) {
            addDrawableChild(new MenuButton(x, y + 14, 200, 16, KokuhakuClient.menuText(Party.inviting ? "..." : "Make an invite code"), b -> {
                Party.invite(client);
                clearAndInit();
            }));
        } else {
            addDrawableChild(new MenuButton(x, y + 36, 200, 16, KokuhakuClient.menuText("Copy it"), b -> client.keyboard.setClipboard(Party.code)));
        }

        field = new TextFieldWidget(textRenderer, x, j + 92, 260, 12, Text.empty());
        field.setDrawsBackground(false);
        field.setMaxLength(128);
        field.setText(typed);
        field.setChangedListener(text -> typed = text);
        addDrawableChild(field);
        addDrawableChild(new MenuButton(x, j + 110, 200, 16, KokuhakuClient.menuText("Join them"), b -> Party.join(client, typed)));
        addDrawableChild(new MenuButton(x, j + 144, 200, 16, KokuhakuClient.menuText("Back"), b -> close()));
    }

    @Override
    public void tick() {
        field.tick();
        if (!Party.code.equals(shownCode) || Party.inviting != shownInviting) clearAndInit();
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    @Override
    public void close() {
        client.setScreen(parent);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        Ui.backdrop(context, this);
        int x = left(), y = top(), j = y - gap();
        Ui.panel(context, x - 14, y - 36, x + 274, j + 166, 1f);
        Ui.heading(context, textRenderer, title, x + 130, y - 28, 1.2f, 1f);

        context.drawTextWithShadow(textRenderer, KokuhakuClient.menuText("Invite your friends"), x, y, 0xFF8C7C80);
        if (Party.code.isEmpty()) {
            Ui.small(context, textRenderer, "They type it in on their own Party screen to join your room.", x, y + 33, Ui.FAINT, false);
        } else {
            // The code on a dark strip of its own, so it reads as something to copy.
            Text code = Text.literal(Party.code);
            context.fill(x - 2, y + 16, x + Math.min(262, textRenderer.getWidth(code) + 8), y + 30, 0x50000000);
            context.fill(x - 2, y + 16, x - 1, y + 30, Ui.ACCENT);
            context.drawTextWithShadow(textRenderer, code, x + 3, y + 19, 0xFFF04458);
        }
        Ui.fadeLine(context, x, x + 260, j + 64, 0x28FFFFFF);
        context.drawTextWithShadow(textRenderer, KokuhakuClient.menuText("Or join theirs"), x, j + 74, 0xFF8C7C80);
        context.fill(x - 2, j + 88, x + 262, j + 105, 0x50000000);
        if (field.isFocused()) Ui.trailLine(context, x, x + 260, j + 104, Ui.ACCENT);
        else context.fill(x, j + 104, x + 260, j + 105, 0x60FFFFFF);
        if (field.getText().isEmpty() && !field.isFocused()) Ui.small(context, textRenderer, "Paste their code here", x + 2, j + 93, Ui.FAINT, false);
        if (!Party.error.isEmpty()) context.drawTextWithShadow(textRenderer, Text.literal(Party.error), x, j + 130, 0xFFD01C30);
        super.render(context, mouseX, mouseY, delta);
    }
}
