import com.kokuhaku.game.Traits.Hair;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;

/**
 * The year colours on the uniforms, and the first and third years' faces. Run after SkinGen (it uses its make()):
 *   javac -cp build/classes/java/main -d build/tools tools/SkinGen.java tools/YearSkins.java
 *   java -cp "build/classes/java/main;build/tools" YearSkins
 *
 * Every year has its own colour of ribbon (girls) and tie (boys), the way Japanese schools do: green for the first
 * years, blue for the second (you and your class), red for the third. The second years' own skins, and yours, get
 * theirs painted over the black one SkinGen gives them; then twenty new students, ten to each of the other years
 * (Years.java), are made the same way as the class, with their year's colour. Their hair is only ever black or brown,
 * so nobody from another year can be taken for a girl in yours.
 */
public class YearSkins {
    static final String OUT = SkinGen.OUT;
    /** Base, light and dark, for each year from the first. */
    static final int[][] COLOURS = {{0x228B4A, 0x46B464, 0x145A30}, {0x2454B0, 0x4678D6, 0x163478}, {0xB2222E, 0xDA464A, 0x76141E}};
    /** Years.FIRST_SKIN: after the students, the townsfolk, the teachers and the cook. */
    static final int FIRST = 74, EACH_YEAR = 10;

    public static void main(String[] args) throws Exception {
        for (int i = 0; i < 52; i++) recolour(OUT + String.format("student_%02d.png", i), 2, i < 26);
        for (String you : new String[]{"you.png", "you_1.png", "you_2.png"}) recolour(OUT + you, 2, false);

        BufferedImage girl = SkinGen.withFace(ImageIO.read(new File("tools/skins/girl.png")), ImageIO.read(new File("tools/skins/face_girl.png")));
        BufferedImage boy = SkinGen.withFace(ImageIO.read(new File("tools/skins/boy.png")), ImageIO.read(new File("tools/skins/face_boy.png")));
        Hair[] girls = {Hair.BLACK, Hair.BROWN, Hair.BLACK, Hair.BLACK, Hair.BROWN};
        Hair[] boys = {Hair.BLACK, Hair.BLACK, Hair.BROWN, Hair.BLACK, Hair.BROWN};
        boolean[] shortHair = {false, true, true, false, true};
        for (int k = 0; k < 2 * EACH_YEAR; k++) {
            int year = k < EACH_YEAR ? 1 : 3, i = k % EACH_YEAR;
            boolean female = i % 2 == 0;
            int j = (i / 2 + (year == 3 ? 2 : 0)) % 5;
            BufferedImage skin = SkinGen.make(female ? girl : boy, female ? girls[j] : boys[j], female && shortHair[j], SkinGen.EYES[(k * 3 + 1) % SkinGen.EYES.length]);
            tie(skin, year, female);
            ImageIO.write(skin, "png", new File(OUT + String.format("student_%02d.png", FIRST + k)));
        }
        System.out.println("Second years' ties recoloured; wrote " + 2 * EACH_YEAR + " first and third year skins from student_" + FIRST);
    }

    static void recolour(String path, int year, boolean female) throws Exception {
        File f = new File(path);
        BufferedImage skin = ImageIO.read(f);
        BufferedImage out = new BufferedImage(skin.getWidth(), skin.getHeight(), BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < skin.getHeight(); y++) for (int x = 0; x < skin.getWidth(); x++) out.setRGB(x, y, skin.getRGB(x, y));
        tie(out, year, female);
        ImageIO.write(out, "png", f);
    }

    /** The ribbon or tie at the collar, on the body and on its outer layer alike so it's the same whichever shows. */
    static void tie(BufferedImage skin, int year, boolean female) {
        int[] c = COLOURS[year - 1];
        int base = c[0], light = c[1], dark = c[2];
        int[][] cells = female
                // A bow: the knot, the two loops out over the collar, and the two tails.
                ? new int[][]{{23, 22, base}, {24, 22, base}, {22, 23, dark}, {23, 23, light}, {24, 23, light}, {25, 23, dark}, {23, 24, base}, {24, 24, dark}}
                // A tie: the knot and the blade down the shirt to the jacket.
                : new int[][]{{23, 22, base}, {24, 22, base}, {23, 23, light}, {24, 23, base}, {23, 24, base}, {24, 24, dark}};
        for (int[] cell : cells) {
            skin.setRGB(cell[0], cell[1], 0xFF000000 | cell[2]);
            skin.setRGB(cell[0], cell[1] + 16, 0xFF000000 | cell[2]);
        }
    }
}
