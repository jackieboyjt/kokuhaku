package com.kokuhaku.client;

import com.kokuhaku.KokuhakuClient;
import com.kokuhaku.game.Festival;
import com.kokuhaku.game.Roster;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;

import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

/**
 * Festival day: everyone who came up to the field in a yukata. Made from their own skin the way OutfitSkins makes
 * clothes, so faces and hair (and everything anyone might remember her by) stay as they are; only the cloth below
 * the neck changes, into a cotton robe with a pattern on it, a wide obi round the middle, and geta on their feet.
 * Teachers come in what they always wear.
 */
public final class Yukata {
    /** Students and townsfolk; the teachers and the cook come after them. */
    private static final int LAST_SKIN = Roster.TOTAL + 12;
    /** Cloth, pattern and obi, as RGB: indigo with white, pinks, a summer red, pale blue, navy with yellow. */
    private static final int[][] CLOTH = {
            {0x24346A, 0xE8ECF4, 0xD8B040}, {0xF2A8C0, 0xFFFFFF, 0xB0283C}, {0xB8202C, 0xF4E0C0, 0x1E1E28},
            {0xA8D4EC, 0x3060A0, 0xF0E070}, {0x1A2440, 0xF0D050, 0xC03040}, {0xF4F0E8, 0x4878B8, 0x283C70},
            {0x6A3C88, 0xF0C8E0, 0xE8D0A0}, {0x2E6048, 0xF4ECD0, 0xE09030}};
    private static final Map<String, Identifier> made = new HashMap<>();

    private Yukata() {
    }

    /** The skin to draw: their own, or their own in a yukata if it's the festival. */
    public static Identifier dress(int skin, Identifier base) {
        if (!ClientRun.active || ClientRun.day != Festival.DAY || skin < 0 || skin >= LAST_SKIN && !com.kokuhaku.game.Years.isOne(skin)) return base;
        String key = base.toString();
        Identifier id = made.get(key);
        if (id != null) return id;
        id = make(base, CLOTH[Math.floorMod(skin * 5 + 3, CLOTH.length)], skin);
        made.put(key, id == null ? base : id);
        return id == null ? base : id;
    }

    private static Identifier make(Identifier base, int[] colours, int skin) {
        MinecraftClient client = MinecraftClient.getInstance();
        try (InputStream in = client.getResourceManager().getResource(base).orElseThrow().getInputStream()) {
            NativeImage img = NativeImage.read(in);
            boolean dots = skin % 2 == 0;
            for (int y = 16; y < img.getHeight(); y++) {
                for (int x = 0; x < img.getWidth(); x++) {
                    int abgr = img.getColor(x, y);
                    int a = abgr >>> 24 & 255;
                    if (a == 0) continue;
                    int r = abgr & 255, g = abgr >> 8 & 255, b = abgr >> 16 & 255;
                    if (isSkin(r, g, b) && !leg(x, y)) continue;
                    int rgb = colours[0];
                    int row = y % 16;
                    boolean foot = leg(x, y) && row >= 14;
                    if (foot) {
                        // Bare ankle, then the geta.
                        rgb = row == 14 ? 0xE8C4A0 : 0x6A4428;
                    } else if (obi(x, y)) {
                        rgb = colours[2];
                    } else if (dots ? (x * 3 + y * 5) % 11 == 0 : (x + y) % 6 == 0 && (x - y) % 4 == 0) {
                        // Little flowers or a scatter of dots, the same on everyone in that colour.
                        rgb = colours[1];
                    }
                    // Keep the folds of the old cloth, a little.
                    float k = foot ? 1f : Math.max(0.7f, Math.min(1.15f, 0.75f + (0.299f * r + 0.587f * g + 0.114f * b) / 255f * 0.5f));
                    int nr = Math.min(255, (int) ((rgb >> 16 & 255) * k)), ng = Math.min(255, (int) ((rgb >> 8 & 255) * k)), nb = Math.min(255, (int) ((rgb & 255) * k));
                    img.setColor(x, y, a << 24 | nb << 16 | ng << 8 | nr);
                }
            }
            Identifier id = new Identifier(KokuhakuClient.MOD_ID, "yukata/" + base.getPath().replaceAll("[^a-z0-9_]", "_"));
            client.getTextureManager().registerTexture(id, new NativeImageBackedTexture(img));
            return id;
        } catch (Exception e) {
            return null;
        }
    }

    /** Warm and light: a hand or a neck, not cloth. */
    private static boolean isSkin(int r, int g, int b) {
        return r > 180 && r >= g && g >= b && r - b >= 8;
    }

    /** Both legs and their overlays, in the 64 by 64 skin layout. */
    private static boolean leg(int x, int y) {
        if (x < 16 && y >= 16 && y < 48) return true;
        return y >= 48 && x < 32;
    }

    /** The middle of the body, all the way round, and its overlay: where the sash goes. */
    private static boolean obi(int x, int y) {
        boolean body = x >= 16 && x < 40 && (y >= 20 && y < 32 || y >= 36 && y < 48);
        int row = y < 32 ? y - 20 : y - 36;
        return body && row >= 6 && row <= 8;
    }
}
