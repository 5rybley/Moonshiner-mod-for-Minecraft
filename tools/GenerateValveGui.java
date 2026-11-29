import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;

/**
 * Bakes the static page of the heat valve interface.
 *
 * <p>Same ledger sheet as {@code banya_panel.png} and {@code firebox_panel.png}:
 * an oak frame with brass brackets, slot wells, a thermometer housing and a
 * dial for the handwheel. What is specific here is the valve drawn across the
 * left half - an iron pipe cut open, a brass body with its bonnet and a wide
 * flange - so the two runs of pipe either side of the valve can be lit by the
 * heat arriving and the heat leaving, and the panel shows at a glance which
 * side is hot.</p>
 *
 * <p>The handwheel itself is not baked: {@code HeatValveScreen} draws it inside
 * the dial's recess and turns it with the target, because a wheel that does not
 * move is not a control.</p>
 *
 * <p>Run from the project root: {@code java tools/GenerateValveGui.java}</p>
 */
public final class GenerateValveGui {
    private static final int MARGIN = 4;
    private static final int CONTENT_W = 180;
    private static final int CONTENT_H = 214;
    private static final int W = CONTENT_W + MARGIN * 2;
    private static final int H = CONTENT_H + MARGIN * 2;

    private static final Path OUT =
            Path.of("src/main/resources/assets/samogon/textures/gui/valve_panel.png");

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

    private static final int IRON = 0xFF3A4247;
    private static final int IRON_HI = 0xFF5D686E;
    private static final int IRON_LO = 0xFF1C2226;
    private static final int BORE = 0xFF0D1114;

    private GenerateValveGui() {}

    public static void main(String[] args) throws Exception {
        BufferedImage image = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB);
        frame(image);
        paper(image);
        header(image);
        pipe(image);
        thermometer(image);
        dial(image);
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
     * The pipe across the left half, cut open so the heat inside can be painted:
     * an iron shell with brass bolt collars, a brass body straddling the pipe and
     * the handwheel on its stem. The two bore windows stay black for the screen.
     */
    private static void pipe(BufferedImage image) {
        // Iron shell, 22 px tall, from the panel edge to the thermometer.
        fill(image, 10, 52, 54, 22, IRON);
        fill(image, 10, 52, 54, 1, IRON_HI);
        fill(image, 10, 73, 54, 1, IRON_LO);

        // The bore, cut open: 18 px of it either side of the valve body.
        fill(image, 12, 56, 50, 12, BORE);
        fill(image, 12, 56, 50, 1, 0xFF000000);

        // Bolt collars on the shell, above and below the pipe.
        for (int x : new int[]{15, 55}) {
            fill(image, x, 48, 6, 4, BRASS);
            fill(image, x, 48, 6, 1, BRASS_HI);
            fill(image, x, 74, 6, 4, BRASS_DARK);
            fill(image, x, 74, 6, 1, BRASS);
        }

        // The valve body: a brass casting standing proud of the pipe.
        fill(image, 29, 46, 16, 34, BRASS);
        fill(image, 29, 46, 16, 1, BRASS_HI);
        fill(image, 29, 46, 1, 34, BRASS_HI);
        fill(image, 44, 46, 1, 34, FRAME_BLACK);
        fill(image, 29, 79, 16, 1, FRAME_BLACK);
        // A recessed slot down the middle of the casting.
        fill(image, 32, 50, 10, 26, BRASS_DARK);
        fill(image, 32, 50, 10, 1, FRAME_BROWN);
        fill(image, 34, 52, 6, 22, FRAME_BROWN);
        // Bolts at the four corners of the casting.
        for (int y : new int[]{48, 76}) {
            fill(image, 30, y, 1, 1, BRASS_HI);
            fill(image, 43, y, 1, 1, BRASS_HI);
        }

        // The stem and the bonnet. The handwheel itself is drawn by the screen
        // on the dial to the right, so the pipe carries only the stuffing box.
        fill(image, 36, 38, 2, 8, BRASS_DARK);
        fill(image, 32, 33, 12, 5, BRASS_DARK);
        fill(image, 33, 33, 10, 4, BRASS);
        fill(image, 33, 33, 10, 1, BRASS_HI);
        fill(image, 36, 30, 4, 3, BRASS_DARK);
        fill(image, 37, 30, 2, 1, BRASS_HI);
    }

    private static void thermometer(BufferedImage image) {
        fill(image, 70, 33, 22, 68, BRASS_DARK);
        fill(image, 70, 33, 22, 1, BRASS);
        fill(image, 70, 33, 1, 68, BRASS);
        fill(image, 91, 33, 1, 68, FRAME_BLACK);
        fill(image, 71, 34, 20, 66, FRAME_BROWN);

        fill(image, 72, 90, 18, 11, BRASS);
        fill(image, 72, 90, 18, 1, BRASS_HI);
        fill(image, 73, 91, 16, 9, FRAME_BROWN);

        fill(image, 74, 91, 14, 8, GLASS);
        fill(image, 74, 91, 1, 8, FRAME_BROWN);
        fill(image, 87, 91, 1, 8, FRAME_BROWN);
        fill(image, 74, 98, 14, 1, FRAME_BROWN);

        fill(image, 76, 36, 10, 55, GLASS);
        fill(image, 76, 36, 1, 55, FRAME_BROWN);
        fill(image, 85, 36, 1, 55, FRAME_BROWN);

        for (int step = 0; step <= 6; step++) {
            fill(image, 87, 85 - step * 8, 3, 1, TICK);
        }
    }

    /**
     * The dial the handwheel sits in: an iron-rimmed brass collar with a dark
     * recess, tick marks around the 270-degree sweep and a brass stop at each
     * end. The wheel itself is painted by the screen, so this is only the seat.
     */
    private static void dial(BufferedImage image) {
        disc(image, 132, 66, 28, FRAME_BLACK);
        disc(image, 132, 66, 27, BRASS_DARK);
        disc(image, 132, 66, 25, BRASS);
        disc(image, 132, 66, 23, BRASS_HI);
        disc(image, 132, 66, 21, FRAME_BROWN);
        disc(image, 132, 66, 20, 0xFF241710);

        // One tick every 45 degrees across the sweep, so the mark on the wheel
        // can be read against something.
        for (int i = 0; i <= 6; i++) {
            double rad = Math.toRadians(-135 + 45.0 * i);
            int tx = (int) Math.round(132 + Math.sin(rad) * 24);
            int ty = (int) Math.round(66 - Math.cos(rad) * 24);
            fill(image, tx, ty - 1, 1, 3, TICK);
        }
        // End stops, so empty and full look different.
        for (double angle : new double[]{-135, 135}) {
            double rad = Math.toRadians(angle);
            int tx = (int) Math.round(132 + Math.sin(rad) * 25);
            int ty = (int) Math.round(66 - Math.cos(rad) * 25);
            fill(image, tx - 1, ty - 1, 3, 3, BRASS);
        }
    }

    /** A filled circle, drawn a scanline at a time so it stays pixel-crisp. */
    private static void disc(BufferedImage image, int cx, int cy, int radius, int argb) {
        for (int dy = -radius; dy <= radius; dy++) {
            int half = (int) Math.sqrt(radius * radius - dy * dy);
            fill(image, cx - half, cy + dy, half * 2 + 1, 1, argb);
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

    private static void fill(BufferedImage image, int x, int y, int width, int height, int argb) {
        Graphics2D g = image.createGraphics();
        g.setColor(new Color(argb, true));
        g.fillRect(x + MARGIN, y + MARGIN, width, height);
        g.dispose();
    }
}