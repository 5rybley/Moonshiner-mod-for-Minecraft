import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;

/**
 * Bakes the static page of the firebox interface.
 *
 * <p>Like {@code banya_panel.png}, the page is a cooper's ledger sheet: a dark
 * oak frame with brass corner brackets, slot wells, a stone hearth with its
 * arched firehole, a grate and an ember bed, a brass thermometer housing and a
 * damper rail. Only the live parts are painted by the screen: the fire, the
 * mercury column, the two risk marks, the lever knob and every number.</p>
 *
 * <p>The hearth is drawn to match the block model: a plinth course, piers, a
 * stepped arch and a bar grate, so the panel and the furnace read as the same
 * object. Run from the project root: {@code java tools/GenerateFireboxGui.java}</p>
 */
public final class GenerateFireboxGui {
    private static final int MARGIN = 4;
    private static final int CONTENT_W = 180;
    private static final int CONTENT_H = 214;
    private static final int W = CONTENT_W + MARGIN * 2;
    private static final int H = CONTENT_H + MARGIN * 2;

    private static final Path OUT =
            Path.of("src/main/resources/assets/samogon/textures/gui/firebox_panel.png");

    private static final int SHADOW_A = 0x50000000;
    private static final int SHADOW_B = 0x71000000;
    private static final int FRAME_BLACK = 0xFF1E110A;
    private static final int FRAME_BROWN = 0xFF3A2417;
    private static final int FRAME_LIGHT = 0xFF5A3A24;
    private static final int BRASS_DARK = 0xFF7A582A;
    private static final int BRASS = 0xFFC09246;
    private static final int BRASS_HI = 0xFFE0BE72;
    private static final int PAGE_HI = 0xFFE2D0AA;
    private static final int PAGE = 0xFFE9D7B0;
    private static final int PAGE_SHADE = 0xFFE4D0A8;
    private static final int PAGE_LIGHT = 0xFFECDAB5;
    private static final int RULE = 0xFFB49468;
    private static final int RULE_HI = 0xFFF2E5C5;
    private static final int WELL_EDGE = 0xFF8A6A48;
    private static final int WELL_INNER_HI = 0xFFBBA680;
    private static final int WELL_INNER_LO = 0xFFC9AE85;
    private static final int WELL_FILL = 0xFFD8BF94;
    private static final int GLASS = 0xFF15100C;
    private static final int TICK = 0xFF6E675C;

    // The hearth, straight off the block's own palette.
    private static final int STONE = 0xFF948A79;
    private static final int STONE_DARK = 0xFF6E675C;
    private static final int STONE_LIGHT = 0xFFACA290;
    /** The pale voussoir traced along the shoulders of the arch. */
    private static final int STONE_PALE = 0xFFC4BAA6;
    private static final int SOOT = 0xFF120C09;
    private static final int SOOT_HI = 0xFF241710;
    private static final int IRON = 0xFF3A4247;
    private static final int IRON_HI = 0xFF5D686E;
    private static final int IRON_LO = 0xFF1C2226;
    private static final int EMBER = 0xFF5A2A10;
    private static final int EMBER_HI = 0xFF8E4A18;

    private GenerateFireboxGui() {}

    public static void main(String[] args) throws Exception {
        BufferedImage image = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB);
        frame(image);
        paper(image);
        header(image);
        hearth(image);
        thermometer(image);
        damper(image);
        inventory(image);

        Files.createDirectories(OUT.getParent());
        ImageIO.write(image, "png", OUT.toFile());
        System.out.println("wrote " + OUT + " (" + W + "x" + H + ")");
    }

    private static void frame(BufferedImage image) {
        ring(image, 0, 2, SHADOW_A);
        ring(image, 2, 2, SHADOW_B);
        ring(image, 4, 1, FRAME_BLACK);
        ring(image, 5, 1, FRAME_BROWN);
        ring(image, 6, 1, FRAME_LIGHT);
        ring(image, 7, 2, FRAME_BLACK);
        ring(image, 9, 1, BRASS_DARK);
        ring(image, 10, 1, BRASS);
        ring(image, 11, 1, PAGE_HI);
    }

    private static void ring(BufferedImage image, int inset, int thickness, int argb) {
        Graphics2D g = image.createGraphics();
        g.setColor(new Color(argb, true));
        g.fillRect(inset, inset, W - inset * 2, thickness);
        g.fillRect(inset, H - inset - thickness, W - inset * 2, thickness);
        g.fillRect(inset, inset, thickness, H - inset * 2);
        g.fillRect(W - inset - thickness, inset, thickness, H - inset * 2);
        g.dispose();
    }

    private static void paper(BufferedImage image) {
        Random random = new Random(11L);
        for (int y = 8; y < CONTENT_H - 8; y++) {
            for (int x = 8; x < CONTENT_W - 8; x++) {
                int roll = random.nextInt(100);
                int argb = roll < 7 ? PAGE_SHADE : roll < 14 ? PAGE_LIGHT : PAGE;
                image.setRGB(x + MARGIN, y + MARGIN, argb);
            }
        }
        corner(image, 8, 8, 1, 1);
        corner(image, CONTENT_W - 9, 8, -1, 1);
        corner(image, 8, CONTENT_H - 9, 1, -1);
        corner(image, CONTENT_W - 9, CONTENT_H - 9, -1, -1);
    }

    private static void corner(BufferedImage image, int x, int y, int dx, int dy) {
        fill(image, dx > 0 ? x : x - 7, y, 8, 2, BRASS);
        fill(image, x, dy > 0 ? y : y - 7, 2, 8, BRASS);
        fill(image, dx > 0 ? x : x - 5, dy > 0 ? y : y - 5, 2, 2, BRASS_HI);
    }

    private static void header(BufferedImage image) {
        well(image, 9, 8);
        fill(image, 8, 29, CONTENT_W - 16, 1, RULE);
        fill(image, 8, 30, CONTENT_W - 16, 1, RULE_HI);
        fill(image, 8, 28, 2, 2, BRASS);
        fill(image, CONTENT_W - 10, 28, 2, 2, BRASS);
    }

    /**
     * The stone hearth: mortar courses, piers, a stepped arch and the grate.
     * The arched firehole itself stays black so the flame can be painted over
     * it, and a slot well sits in the middle of the fire.
     *
     * <p>The arch is four courses deep, each inset a little more than the one
     * below, with a pale voussoir traced along every shoulder, so it reads as
     * masonry and not as a doorway.</p>
     */
    private static void hearth(BufferedImage image) {
        // Masonry body, with a plinth course along the bottom.
        fill(image, 10, 33, 54, 68, STONE);
        fill(image, 10, 33, 54, 1, STONE_LIGHT);
        fill(image, 10, 33, 1, 68, STONE_LIGHT);
        fill(image, 63, 33, 1, 68, STONE_DARK);
        fill(image, 10, 100, 54, 1, STONE_DARK);
        // Mortar lines so the block reads as courses of stone.
        for (int row = 1; row < 8; row++) {
            int y = 33 + row * 8;
            fill(image, 11, y, 52, 1, STONE_DARK);
            fill(image, 11, y + 1, 52, 1, STONE_LIGHT);
        }
        fill(image, 10, 97, 54, 4, STONE_DARK);
        fill(image, 10, 97, 54, 1, STONE_LIGHT);

        // The arched firehole: courses stepping in towards the top, centred on
        // x = 37. {x, y, width, height}, bottom course first. It is wide and
        // low, like the arch on the block itself, so the stone above it reads
        // as a lintel and not as a frame.
        int[][] arch = {
                {14, 66, 46, 31},
                {16, 61, 42, 5},
                {19, 57, 36, 4},
                {23, 54, 28, 3},
                {28, 51, 18, 3},
        };
        for (int[] course : arch) {
            fill(image, course[0], course[1], course[2], course[3], SOOT);
        }
        // A pale voussoir along the exposed shoulder of every course: a two-pixel
        // band standing proud of the soot, so the steps still read at GUI scale.
        for (int i = 1; i < arch.length; i++) {
            int[] lower = arch[i - 1];
            int[] upper = arch[i];
            int left = upper[0] - lower[0];
            int right = (lower[0] + lower[2]) - (upper[0] + upper[2]);
            fill(image, lower[0], upper[1] - 2, left, 2, STONE_PALE);
            fill(image, upper[0] - 2, upper[1] - 2, 2, upper[3] + 2, STONE_PALE);
            fill(image, upper[0] + upper[2], upper[1] - 2, right, 2, STONE_PALE);
            fill(image, upper[0] + upper[2], upper[1] - 2, 2, upper[3] + 2, STONE_PALE);
        }

        // The soot that has stained the stone over the years, kept inside the
        // opening so it never looks like scratches on the masonry.
        Random random = new Random(7L);
        for (int streak = 0; streak < 8; streak++) {
            int x = 20 + random.nextInt(34);
            int top = 58 + random.nextInt(10);
            fill(image, x, top, 1, Math.min(6 + random.nextInt(14), 93 - top), SOOT_HI);
        }

        // Ember bed and the bar grate in front of the fire.
        fill(image, 16, 94, 42, 3, EMBER);
        for (int spark = 0; spark < 14; spark++) {
            fill(image, 17 + random.nextInt(40), 94 + random.nextInt(3), 1, 1,
                    spark % 3 == 0 ? 0xFFA0501F : EMBER_HI);
        }
        fill(image, 16, 86, 42, 1, IRON_HI);
        fill(image, 16, 87, 42, 1, IRON);
        for (int bar = 0; bar < 5; bar++) {
            int x = 18 + bar * 8;
            fill(image, x, 88, 2, 9, IRON);
            fill(image, x, 88, 1, 9, IRON_HI);
            fill(image, x + 1, 88, 1, 9, IRON_LO);
        }

        // The fuel well sits in the middle of the fire. It is sooty and dark,
        // unlike the inventory wells: a bright tile floating in the black arch
        // would read as a picture frame, not as a hole in the hearth.
        fireWell(image, 28, 68);
    }

    private static void thermometer(BufferedImage image) {
        fill(image, 70, 33, 22, 68, BRASS_DARK);
        fill(image, 70, 33, 22, 1, BRASS);
        fill(image, 70, 33, 1, 68, BRASS);
        fill(image, 91, 33, 1, 68, FRAME_BLACK);
        fill(image, 71, 34, 20, 66, FRAME_BROWN);

        // Brass cup that carries the bulb, centred on the glass.
        fill(image, 72, 90, 18, 11, BRASS);
        fill(image, 72, 90, 18, 1, BRASS_HI);
        fill(image, 73, 91, 16, 9, FRAME_BROWN);

        // Bulb: dark border on both sides and the bottom, so the well is
        // exactly centred under the tube instead of leaning one pixel aside.
        fill(image, 74, 91, 14, 8, GLASS);
        fill(image, 74, 91, 1, 8, FRAME_BROWN);
        fill(image, 87, 91, 1, 8, FRAME_BROWN);
        fill(image, 74, 98, 14, 1, FRAME_BROWN);

        // Tube: 8 px of glass between two dark borders.
        fill(image, 76, 36, 10, 55, GLASS);
        fill(image, 76, 36, 1, 55, FRAME_BROWN);
        fill(image, 85, 36, 1, 55, FRAME_BROWN);

        for (int step = 0; step <= 6; step++) {
            fill(image, 87, 85 - step * 8, 3, 1, TICK);
        }
    }

    private static void damper(BufferedImage image) {
        fill(image, 96, 60, 72, 12, BRASS_DARK);
        fill(image, 96, 60, 72, 1, BRASS);
        fill(image, 97, 61, 70, 1, BRASS_HI);
        fill(image, 96, 71, 72, 1, FRAME_BLACK);
        fill(image, 98, 62, 68, 8, 0xFF241710);
        fill(image, 96, 61, 2, 10, BRASS);
        fill(image, 166, 61, 2, 10, BRASS);
        // Five notch marks along the travel of the handle.
        for (int step = 0; step <= 4; step++) {
            int x = 96 + 5 + 62 * step / 4;
            fill(image, x, 64, 1, 4, TICK);
        }
    }

    private static void inventory(BufferedImage image) {
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 9; column++) {
                well(image, 9 + column * 18, 130 + row * 18);
            }
        }
        for (int column = 0; column < 9; column++) {
            well(image, 9 + column * 18, 184);
        }
    }

    /** A sunken slot well, exactly the one the item slots are drawn into. */
    private static void well(BufferedImage image, int x, int y) {
        fill(image, x - 1, y - 1, 18, 18, WELL_EDGE);
        fill(image, x, y, 16, 16, WELL_FILL);
        fill(image, x, y, 16, 1, WELL_INNER_HI);
        fill(image, x, y, 1, 16, WELL_INNER_HI);
        fill(image, x, y + 15, 16, 1, WELL_INNER_LO);
        fill(image, x + 15, y, 1, 16, WELL_INNER_LO);
    }

    /**
     * The fuel well: the same recess, burnt black by the fire behind it. Its rim
     * is iron so the slot still has an edge to read against the soot.
     */
    private static void fireWell(BufferedImage image, int x, int y) {
        fill(image, x - 1, y - 1, 18, 18, IRON_LO);
        fill(image, x, y, 16, 16, 0xFF2C1D13);
        fill(image, x, y, 16, 1, 0xFF4A3423);
        fill(image, x, y, 1, 16, 0xFF4A3423);
        fill(image, x, y + 15, 16, 1, 0xFF120C09);
        fill(image, x + 15, y, 1, 16, 0xFF120C09);
    }

    private static void fill(BufferedImage image, int x, int y, int width, int height, int argb) {
        Graphics2D g = image.createGraphics();
        g.setColor(new Color(argb, true));
        g.fillRect(x + MARGIN, y + MARGIN, width, height);
        g.dispose();
    }
}
