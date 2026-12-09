package com.kokuhaku.screen;

import com.kokuhaku.KokuhakuClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.Identifier;

/** The 16x16 pictures of shopping, tickets, books and drinks in goods.png (painted by tools/job_art.py). */
public final class Goods {
    public static final Identifier SHEET = new Identifier(KokuhakuClient.MOD_ID, "textures/gui/goods.png");
    private static final int COLS = 8, ROWS = 4;
    public static final int MELON_BREAD = 0, ONIGIRI = 1, GREEN_TEA = 2, RAMEN = 3, MILK = 4, EGGS = 5, RICE = 6, CURRY = 7,
            POCKY = 8, TOFU = 9, NATTO = 10, SOY_SAUCE = 11, TICKET = 12, GUM = 13, NEWSPAPER = 14, COFFEE = 15,
            UMBRELLA = 16, BOOK = 17, BOOKS = 8, COLA = 25, TICKET_MINAMI = 26, TICKET_RETURN = 27;

    private Goods() {
    }

    /** One picture, {@code size} pixels square (16 times a whole number keeps it crisp). */
    public static void draw(DrawContext context, int picture, int x, int y, int size) {
        int u = picture % COLS * 16, v = picture / COLS * 16;
        context.drawTexture(SHEET, x, y, size, size, u, v, 16, 16, COLS * 16, ROWS * 16);
    }

    /** The same, at a size that needn't be whole pixels: for something sliding or settling. */
    public static void draw(DrawContext context, int picture, float x, float y, float scale) {
        var m = context.getMatrices();
        m.push();
        m.translate(x, y, 0);
        m.scale(scale, scale, 1f);
        draw(context, picture, 0, 0, 16);
        m.pop();
    }
}
