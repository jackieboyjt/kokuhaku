package com.kokuhaku.client.insane;

import com.kokuhaku.game.SetPieces;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.MutableText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.MathHelper;

import java.util.ArrayList;
import java.util.List;

/**
 * Lines in the corner, exactly where and how Minecraft's own chat draws them: the dark strip, the grey bar down the
 * side, ten seconds and then fading. The game has no chat at all (ChatHudMixin swallows it), so these are only ever
 * the ones the server sends for a set piece (game/FakeJoin).
 */
public final class FakeChat {
    private record Line(Text text, long addedTick) {
    }

    /** Minecraft's own: a line stays ten seconds, there are at most ten, and they're 320 wide. */
    private static final int LIFE_TICKS = 200, MOST = 10, WIDTH = 320;
    private static final List<Line> lines = new ArrayList<>();
    private static long ticks = 0;

    private FakeChat() {
    }

    static void clear() {
        lines.clear();
    }

    static void add(MinecraftClient client, int style, String name, String text) {
        Text who = name.isEmpty() ? Text.literal("xxxxxx").formatted(Formatting.OBFUSCATED) : Text.literal(name);
        MutableText line = switch (style) {
            case SetPieces.JOINED -> Text.translatable("multiplayer.player.joined", who).formatted(Formatting.YELLOW);
            case SetPieces.LEFT -> Text.translatable("multiplayer.player.left", who).formatted(Formatting.YELLOW);
            case SetPieces.WHISPER -> Text.translatable("commands.message.display.incoming", who, Text.literal(text)).formatted(Formatting.GRAY, Formatting.ITALIC);
            default -> Text.translatable("chat.type.text", who, Text.literal(text));
        };
        lines.add(0, new Line(line, now(client)));
        while (lines.size() > MOST) lines.remove(lines.size() - 1);
    }

    private static long now(MinecraftClient client) {
        return client.inGameHud == null ? 0 : client.inGameHud.getTicks();
    }

    /** Drawn the way ChatHud draws an unfocused chat, with the player's own chat settings. */
    static void render(DrawContext context, float tickDelta) {
        if (lines.isEmpty()) return;
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.options.hudHidden) return;
        long now = now(client);
        lines.removeIf(l -> now - l.addedTick() >= LIFE_TICKS || l.addedTick() > now);
        if (lines.isEmpty()) return;
        double scale = client.options.getChatScale().getValue();
        double textOpacity = client.options.getChatOpacity().getValue() * 0.9 + 0.1;
        double backOpacity = client.options.getTextBackgroundOpacity().getValue();
        double spacing = client.options.getChatLineSpacing().getValue();
        int lineHeight = (int) (9.0 * (spacing + 1.0));
        int textOffset = (int) Math.round(-8.0 * (spacing + 1.0) + 4.0 * spacing);
        int width = MathHelper.ceil(WIDTH / scale);
        var m = context.getMatrices();
        m.push();
        m.scale((float) scale, (float) scale, 1f);
        m.translate(4f, 0f, 50f);
        int bottom = MathHelper.floor((context.getScaledWindowHeight() - 40) / scale);
        for (int i = 0; i < lines.size(); i++) {
            Line l = lines.get(i);
            double age = now - l.addedTick() + tickDelta;
            double fade = MathHelper.clamp((1.0 - age / LIFE_TICKS) * 10.0, 0.0, 1.0);
            fade *= fade;
            int text = (int) (255 * fade * textOpacity), back = (int) (255 * fade * backOpacity);
            if (text <= 3) continue;
            int y = bottom - i * lineHeight;
            context.fill(-4, y - lineHeight, width + 8, y, back << 24);
            // The grey bar Minecraft puts beside a line from the game itself.
            context.fill(-4, y - lineHeight, -2, y, text << 24 | 0xD0D0D0);
            context.drawTextWithShadow(client.textRenderer, l.text(), 0, y + textOffset, 0xFFFFFF | text << 24);
        }
        m.pop();
    }
}
