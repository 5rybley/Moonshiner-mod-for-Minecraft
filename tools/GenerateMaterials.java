import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Random;

/**
 * Bakes the shared material tiles the block models are built from.
 *
 * <p>Every block model in the mod maps whole tiles onto its elements with a
 * plain 0..16 UV, so a tile ends up stretched over faces of very different
 * sizes. Anything with a strong pattern or a hard band - brick courses, a
 * highlight stripe across the middle - therefore repeats at every scale and
 * the machine reads as a heap of little bricks. These tiles are instead
 * quiet: a flat base with a little grime, a shade of brushed streaks for the
 * metals and a few cracks and pits for the plaster. Laid over the stepped
 * shapes of the furnace they merge into one mass, which is what the shape is
 * for, and the eye lands on the door and the fire instead of the joints.</p>
 *
 * <p>All of it is original art drawn from these four pixel values per tile.
 * Nothing is lifted from Create: its textures are all rights reserved.</p>
 *
 * <p>Run from the project root: {@code java tools/GenerateMaterials.java}</p>
 */
public final class GenerateMaterials {

    private static final File OUT = new File(
            "src/main/resources/assets/samogon/textures/block/materials");

    private static final int SIZE = 16;

    private GenerateMaterials() {}

    public static void main(String[] args) throws Exception {
        if (!OUT.isDirectory()) {
            throw new IllegalStateException("Run this from the project root: " + OUT.getAbsolutePath());
        }

        // Whitewashed fireclay: the furnace body, its hood and its sooty base.
        // These three tiles are used by the firebox models and nothing else.
        plaster("stone", 0xDAD3C4, 0xD0C8B7, 0xE4DED0, 0xC1B9A7, 3);
        plaster("stone_light", 0xE8E2D4, 0xDED7C8, 0xF2EDDF, 0xD1C9B8, 2);
        plaster("stone_dark", 0x9B9385, 0x91897B, 0xA69E90, 0x857D70, 3);

        // Metals. The four copper tones and the brass are one family, so they
        // are drawn with the same hand: brushed streaks, a couple of scuffs and
        // one bright glint where the light catches the plate.
        // Heat pipe copper: a rolled sheet bent into a tube, so it is shaded
        // across the tile like a cylinder and broken up by vertical streaks.
        pipe("copper_pipe", 0);
        pipe("copper_pipe_dark", -2);

        // Cast copper, in the pipe's family: the valve body and its wheel are
        // one casting, so they wear a flat plate instead of the tube ramp,
        // which would repeat with every voxel row of the wheel.
        metal("copper_cast", 0xC65A1E, 0xD96D28, 0xB04C17, 0x9A4113, 0xF2A05A, 2);
        metal("copper_cast_dark", 0x9E4315, 0xB0501A, 0x8A3A11, 0x742F0C, 0xD07C3A, 1);

        metal("copper", 0xB96B39, 0xC97B45, 0xA95E30, 0x96522A, 0xE3A873, 2);
        metal("copper_dark", 0x8C4C26, 0x9A5729, 0x7E4321, 0x6D391B, 0xC08450, 1);
        metal("copper_light", 0xCE7F4A, 0xDD9059, 0xBE713F, 0xAC6335, 0xF0BE8C, 2);
        metal("brass", 0xC29A44, 0xD2AC55, 0xB28A3A, 0x9E7930, 0xEFD183, 1);

        // Iron is used for frames and doors all over the mod, so it keeps its
        // cool grey but loses the stripe that used to sit across every face.
        metal("iron", 0x8A9297, 0x99A1A6, 0x7E868B, 0x6F777C, 0xB3BBC0, 1);
        metal("iron_dark", 0x39434A, 0x424D55, 0x323B42, 0x2A3238, 0x55626B, 1);
    }

    // === PLASTER ===

    /**
     * A trowelled wall: flat, a little uneven, with a few darker patches,
     * hairline cracks and pits. Kept low contrast on purpose - this is the
     * texture that has to survive being stretched over a dozen step faces.
     */
    private static void plaster(String name, int base, int light, int shade, int deep, int cracks)
            throws Exception {
        base |= 0xFF000000; light |= 0xFF000000; shade |= 0xFF000000; deep |= 0xFF000000;
        Random random = new Random(name.hashCode() * 31L + 11L);
        BufferedImage image = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                image.setRGB(x, y, base);
            }
        }
        // Broad unevenness: trowelled patches that wrap, so the tile repeats
        // cleanly. No single-pixel speckle: that reads as noise at 16 px.
        for (int i = 0; i < 6; i++) {
            blob(image, random, random.nextInt(SIZE), random.nextInt(SIZE),
                    2 + random.nextInt(2), i < 3 ? shade : light, 55);
        }
        for (int i = 0; i < cracks; i++) {
            crack(image, random, base, deep, light);
        }
        for (int i = 0; i < 3; i++) {
            image.setRGB(random.nextInt(SIZE), random.nextInt(SIZE), deep);
        }
        write(name, image);
    }

    /**
     * An uneven patch of one tone, a few pixels across, wrapped at the edges.
     * The density leaves holes, so the patch has a soft edge.
     */
    private static void blob(BufferedImage image, Random random, int cx, int cy, int radius,
                             int color, int density) {
        for (int dy = -radius; dy <= radius; dy++) {
            for (int dx = -radius; dx <= radius; dx++) {
                if (dx * dx + dy * dy > radius * radius) {
                    continue;
                }
                if (random.nextInt(100) >= density) {
                    continue;
                }
                image.setRGB(Math.floorMod(cx + dx, SIZE), Math.floorMod(cy + dy, SIZE), color);
            }
        }
    }

    /** A hairline crack, a shade darker than the wall with a lit lip beside it. */
    private static void crack(BufferedImage image, Random random, int base, int deep, int light) {
        int x = random.nextInt(SIZE);
        int y = random.nextInt(SIZE);
        int length = 4 + random.nextInt(4);
        int dx = random.nextBoolean() ? 1 : -1;
        for (int step = 0; step < length; step++) {
            int px = Math.floorMod(x, SIZE);
            int py = Math.floorMod(y, SIZE);
            image.setRGB(px, py, deep);
            if (step == 0) {
                image.setRGB(Math.floorMod(px + 1, SIZE), py, light);
            }
            if (random.nextInt(3) == 0) {
                y += 1;
            }
            x += dx;
        }
    }

    // === PIPE COPPER ===

    /** Seven tones of heat-pipe copper, deepest first. */
    private static final int[] PIPE_TONES = {
            0x8A3510, 0xA0400F, 0xB44A12, 0xC75816, 0xD8681C, 0xE87D27, 0xF59B4C};

    /**
     * How bright each column of the tile is. The peak sits left of centre and
     * both edges fall away, the right one further than the left, which is what
     * a lit tube looks like. The model maps the whole tile onto each face, so
     * the tube is shaded across its width without a single extra polygon.
     */
    private static final int[] PIPE_RAMP = {2, 2, 3, 4, 5, 6, 6, 5, 5, 4, 4, 3, 3, 3, 2, 2};

    /**
     * Rolled copper tubing: a cylinder ramp, vertical bands of the sheet, two
     * glints on the lit side and pits in the shaded one. Used by the heat pipe
     * only, so the flat plates of the stills keep their own tile.
     */
    private static void pipe(String name, int offset) throws Exception {
        Random random = new Random(name.hashCode() * 53L + 7L);
        BufferedImage image = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_ARGB);
        // Bands are three pixels wide, the way the sheet was rolled, and each
        // band gets one shift of tone for its whole height.
        int[] column = new int[SIZE];
        for (int x = 0; x < SIZE; x += 3) {
            int tone = PIPE_RAMP[x] + offset;
            if (random.nextInt(4) == 0) {
                tone += random.nextBoolean() ? 1 : -1;
            }
            for (int i = 0; i < 3 && x + i < SIZE; i++) {
                column[x + i] = tone;
            }
        }
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                int roll = random.nextInt(100);
                int tone = column[x] + (roll < 10 ? -1 : roll < 16 ? 1 : 0);
                image.setRGB(x, y, pipeTone(tone));
            }
        }
        // One or two darker runs where the roll overlaps itself, kept short so
        // the tile does not turn into wood grain.
        for (int i = 0; i < 2; i++) {
            int x = 1 + random.nextInt(SIZE - 2);
            int y0 = random.nextInt(SIZE);
            int length = 3 + random.nextInt(3);
            for (int step = 0; step < length; step++) {
                image.setRGB(x, Math.floorMod(y0 + step, SIZE), pipeTone(column[x] - 1));
            }
        }
        // The polished band: a vertical specular streak on the lit side, the
        // one thing wood never has.
        int sx = 4 + random.nextInt(3);
        int sy = random.nextInt(SIZE - 4);
        for (int step = 0; step < 3; step++) {
            image.setRGB(sx, sy + step, pipeTone(6));
        }
        image.setRGB(sx, sy + 3, pipeTone(5));
        // Two glints on the lit side, two pits in the shaded one.
        for (int i = 0; i < 2; i++) {
            int x = 3 + random.nextInt(4);
            int y = random.nextInt(SIZE);
            image.setRGB(x, y, pipeTone(6));
            image.setRGB(x, Math.floorMod(y + 1, SIZE), pipeTone(5));
        }
        for (int i = 0; i < 2; i++) {
            image.setRGB(random.nextInt(SIZE), random.nextInt(SIZE), pipeTone(offset));
        }
        write(name, image);
    }

    private static int pipeTone(int tone) {
        int index = Math.max(0, Math.min(PIPE_TONES.length - 1, tone));
        return PIPE_TONES[index] | 0xFF000000;
    }

    // === METAL ===

    /**
     * Brushed plate: a flat tone with a handful of long, faint streaks, a few
     * scuffs and one glint. No band across the face, because a band repeats
     * with every element the model is built from.
     */
    private static void metal(String name, int base, int light, int shade, int deep, int sheen, int scuffs)
            throws Exception {
        base |= 0xFF000000; light |= 0xFF000000; shade |= 0xFF000000; deep |= 0xFF000000;
        sheen |= 0xFF000000;
        Random random = new Random(name.hashCode() * 17L + 5L);
        BufferedImage image = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                image.setRGB(x, y, base);
            }
        }
        // Grain: five streaks of one tone, each a few pixels long.
        for (int i = 0; i < 5; i++) {
            int x = random.nextInt(SIZE);
            int y = random.nextInt(SIZE);
            int length = 3 + random.nextInt(6);
            int color = random.nextBoolean() ? light : shade;
            for (int step = 0; step < length; step++) {
                image.setRGB(x, Math.floorMod(y + step, SIZE), color);
            }
        }
        // Sparse speckle, one pixel in twelve.
        for (int i = 0; i < 12; i++) {
            image.setRGB(random.nextInt(SIZE), random.nextInt(SIZE),
                    random.nextBoolean() ? light : shade);
        }
        // Scuffs: short faint scratches that run with the grain.
        for (int i = 0; i < scuffs; i++) {
            int x = random.nextInt(SIZE);
            int y = random.nextInt(SIZE);
            int length = 2 + random.nextInt(3);
            for (int step = 0; step < length; step++) {
                image.setRGB(Math.floorMod(x, SIZE), Math.floorMod(y + step, SIZE), shade);
            }
        }
        // One glint and one dull spot, so the plate catches the light once.
        int gx = random.nextInt(SIZE);
        int gy = random.nextInt(SIZE);
        image.setRGB(gx, gy, sheen);
        image.setRGB(Math.floorMod(gx + 1, SIZE), gy, light);
        int dx = random.nextInt(SIZE);
        int dy = random.nextInt(SIZE);
        image.setRGB(dx, dy, deep);
        image.setRGB(dx, Math.floorMod(dy + 1, SIZE), shade);
        write(name, image);
    }

    private static void write(String name, BufferedImage image) throws Exception {
        File file = new File(OUT, name + ".png");
        ImageIO.write(image, "PNG", file);
        System.out.println("wrote " + file + " (" + image.getWidth() + "x" + image.getHeight() + ")");
    }
}