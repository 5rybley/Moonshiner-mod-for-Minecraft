import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;

/**
 * Paints the stone the large furnace is built from.
 *
 * <p>Three 16x16 tiles: the wall itself, a darker copy for the plinth and a
 * lighter one for the cornice and the cap. All three share the same joint
 * layout, so eight of them stacked 2x2x2 read as one masonry body: the courses
 * are four pixels tall with a one pixel mortar bed, the bricks are eight wide
 * with the bond broken by four on every other course, and the joints run to the
 * tile edge so the pattern wraps without a seam where two blocks meet.</p>
 */
public final class GenerateStone {
    private static final Path OUT =
            Path.of("src/main/resources/assets/samogon/textures/block/materials");

    private GenerateStone() {
    }

    public static void main(String[] args) throws Exception {
        Files.createDirectories(OUT);
        ImageIO.write(masonry(0xFF948A79, 0xFF5C5549, 0xFFAEA392, 0xFF726A5C, 7L), "png",
                OUT.resolve("stone.png").toFile());
        ImageIO.write(masonry(0xFF6E675C, 0xFF403B34, 0xFF867E70, 0xFF524C43, 11L), "png",
                OUT.resolve("stone_dark.png").toFile());
        ImageIO.write(masonry(0xFFACA290, 0xFF6F6858, 0xFFC6BCA8, 0xFF8A8271, 13L), "png",
                OUT.resolve("stone_light.png").toFile());
        System.out.println("wrote stone, stone_dark and stone_light");
    }

    /**
     * Four courses of rubble stone. Each course is three pixels of face over a
     * one pixel mortar bed; the face is bevelled with a highlight along its top
     * and a shadow above the bed, then the vertical joints are cut in over the
     * full face so they read as continuous mortar lines.
     */
    private static BufferedImage masonry(int base, int mortar, int light, int dark, long seed) {
        BufferedImage image = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        Random random = new Random(seed);

        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                image.setRGB(x, y, tint(base, random));
            }
        }
        for (int course = 0; course < 4; course++) {
            int top = course * 4;
            for (int x = 0; x < 16; x++) {
                image.setRGB(x, top, tint(light, random));
                image.setRGB(x, top + 2, tint(dark, random));
            }
            for (int x = 0; x < 16; x++) {
                image.setRGB(x, top + 3, tint(mortar, random));
            }
            int joint = course % 2 == 0 ? 0 : 4;
            for (int x : new int[]{joint, joint + 8}) {
                for (int y = top; y < top + 3; y++) {
                    image.setRGB(x & 15, y, tint(mortar, random));
                }
            }
        }
        return image;
    }

    /** One stone pixel, nudged a touch lighter or darker so the face is not flat. */
    private static int tint(int argb, Random random) {
        int roll = random.nextInt(100);
        int delta = roll < 14 ? 11 : roll < 28 ? -11 : roll < 44 ? 5 : 0;
        int a = (argb >>> 24) & 0xFF;
        int r = clamp(((argb >> 16) & 0xFF) + delta);
        int g = clamp(((argb >> 8) & 0xFF) + delta);
        int b = clamp((argb & 0xFF) + delta);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private static int clamp(int value) {
        return Math.max(0, Math.min(255, value));
    }
}
