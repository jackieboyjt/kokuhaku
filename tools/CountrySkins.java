import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;

/**
 * Builds the skins of the people who live out in the hamlets (Countryside), from the townsfolk skins SkinGen made:
 * work clothes top and bottom, grey hair for the old, a shaved head for the priest, and a straw hat, a headscarf or a
 * towel tied round the head where they'd wear one. Faces and eyes are left as they are.
 *   java tools/CountrySkins.java
 */
public class CountrySkins {
    static final String DIR = "src/main/resources/assets/kokuhaku/textures/entity/student/";

    enum Head { NONE, STRAW, SCARF, TOWEL, SHAVED }

    /** Which townsfolk skin it starts from, the top and bottom colours, the shoes, the hair (-1 as it is), what's on their head. */
    record Look(String who, int base, int top, int bottom, int shoes, int hair, Head head) {
    }

    static final Look[] LOOKS = {
            new Look("farmer", 59, 0x2E3D5C, 0x26314A, 0x2A2622, 0x2A2624, Head.STRAW),
            new Look("farmer's wife", 58, 0xA8706A, 0x2E3448, 0x3A3030, -1, Head.SCARF),
            new Look("old woman", 60, 0x5E4050, 0x4A3442, 0x262222, 0xB8B8BC, Head.NONE),
            new Look("fisherman, boat", 55, 0x22304A, 0x2C2C2E, 0x1C1C1E, -1, Head.TOWEL),
            new Look("fisherman, nets", 61, 0x4C5A42, 0xC0922A, 0x22201C, -1, Head.TOWEL),
            new Look("fisherman, walker", 53, 0x6E6E6C, 0x2A3348, 0x26221E, 0x3A3634, Head.NONE),
            new Look("priest", 55, 0x1C1C20, 0x1C1C20, 0xE8E4D8, -1, Head.SHAVED),
            new Look("shrine keeper", 55, 0xECEAE2, 0x7C9CCC, 0xE8E4D8, -1, Head.NONE),
            new Look("woman at the graves", 54, 0x1E1E22, 0x1E1E22, 0x1A1A1A, 0xA8A8AE, Head.NONE),
            new Look("old man", 59, 0x5C4A36, 0x3A3A3C, 0x262220, 0x9C9CA0, Head.NONE),
            new Look("guest, yukata", 53, 0x2B3E6E, 0x2B3E6E, 0xC8A878, -1, Head.NONE),
            new Look("guest, pale yukata", 58, 0xD8D4E8, 0xD8D4E8, 0xC8A878, -1, Head.NONE),
            new Look("guest, red yukata", 54, 0x9C3A4A, 0x9C3A4A, 0xC8A878, -1, Head.NONE),
            new Look("innkeeper", 61, 0x2A2E3A, 0x2A2A2C, 0x1E1E1E, -1, Head.TOWEL),
            new Look("shop woman", 58, 0xC86A4A, 0x3A3A44, 0x2A2626, -1, Head.SCARF),
            new Look("lighthouse keeper", 59, 0x22304A, 0x3A3A3C, 0x262220, 0x8A8A8E, Head.NONE),
            new Look("shrine attendant", 54, 0xF0EEE8, 0xB0262A, 0xF0EEE8, 0x1A1A1A, Head.NONE)};

    public static void main(String[] args) throws Exception {
        for (int i = 0; i < LOOKS.length; i++) {
            Look l = LOOKS[i];
            BufferedImage skin = ImageIO.read(new File(DIR + String.format("student_%02d.png", l.base())));
            BufferedImage out = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
            int tone = faceTone(skin);
            for (int y = 0; y < 64; y++) {
                for (int x = 0; x < 64; x++) {
                    int p = skin.getRGB(x, y);
                    out.setRGB(x, y, (p >>> 24) == 0 ? 0 : recolour(l, x, y, p, tone));
                }
            }
            hat(out, l.head());
            ImageIO.write(out, "png", new File(DIR + String.format("country_%02d.png", i)));
            System.out.println("country_" + String.format("%02d", i) + ": " + l.who());
        }
    }

    static int light(int p) {
        return Math.max((p >> 16) & 255, Math.max((p >> 8) & 255, p & 255));
    }

    static boolean isSkin(int p) {
        return ((p >> 16) & 255) - (p & 255) > 40 && light(p) > 150;
    }

    static boolean inEyes(int x, int y) {
        return x >= 8 && x < 16 && y >= 12 && y <= 14;
    }

    /** A cheek: the face's own colour, for a shaved head. */
    static int faceTone(BufferedImage skin) {
        for (int y = 15; y >= 8; y--) for (int x = 8; x < 16; x++) if (isSkin(skin.getRGB(x, y))) return skin.getRGB(x, y);
        return 0xFFE8C0A0;
    }

    static boolean leg(int x, int y) {
        return x < 16 && y >= 16 && y < 48 || x < 32 && y >= 48;
    }

    /** The bottom few rows of each leg: feet. */
    static boolean foot(int x, int y) {
        return leg(x, y) && Math.floorMod(y, 16) >= 13 && Math.floorMod(y, 16) != 0;
    }

    static int shade(int colour, double v) {
        int r = (int) Math.min(255, ((colour >> 16) & 255) * v), g = (int) Math.min(255, ((colour >> 8) & 255) * v), b = (int) Math.min(255, (colour & 255) * v);
        return 0xFF000000 | r << 16 | g << 8 | b;
    }

    static int recolour(Look l, int x, int y, int p, int tone) {
        if (y < 16) {
            // Only the face itself is skin: up here, anything else is hair.
            boolean face = x >= 8 && x < 16 && y >= 8;
            if (face && (isSkin(p) || inEyes(x, y))) return p;
            // Hair: base layer and the layer over it.
            if (l.head() == Head.SHAVED) return x >= 32 ? 0 : shade(tone, 0.86 + light(p) / 255.0 * 0.2);
            if (l.hair() < 0) return p;
            return shade(l.hair(), 0.62 + light(p) / 255.0 * 0.6);
        }
        if (isSkin(p)) return p;
        double v = 0.5 + light(p) / 255.0 * 0.7;
        if (foot(x, y)) return shade(l.shoes(), v);
        return shade(leg(x, y) ? l.bottom() : l.top(), v);
    }

    static void fill(BufferedImage img, int x0, int y0, int x1, int y1, int colour) {
        for (int y = y0; y < y1; y++) for (int x = x0; x < x1; x++) img.setRGB(x, y, colour);
    }

    /** What's worn on the head, drawn on the layer over it: the top, and a band of rows round the sides. */
    static void hat(BufferedImage img, Head head) {
        switch (head) {
            case STRAW -> {
                fill(img, 40, 0, 48, 8, 0xFFC8A860);
                fill(img, 32, 8, 64, 10, 0xFFC0A058);
                fill(img, 32, 10, 64, 11, 0xFF6A3A2A);
                for (int x = 40; x < 48; x += 2) img.setRGB(x, 3, 0xFFB09048);
            }
            case SCARF -> {
                fill(img, 40, 0, 48, 8, 0xFFEEEEE8);
                fill(img, 32, 8, 64, 11, 0xFFE8E8E2);
                fill(img, 56, 11, 64, 15, 0xFFE2E2DC);
                for (int x = 33; x < 64; x += 5) img.setRGB(x, 9, 0xFF6C7CA8);
            }
            case TOWEL -> {
                fill(img, 32, 9, 64, 11, 0xFFF0F0EA);
                for (int x = 34; x < 64; x += 4) img.setRGB(x, 10, 0xFF4A6AA0);
            }
            default -> {
            }
        }
    }
}
