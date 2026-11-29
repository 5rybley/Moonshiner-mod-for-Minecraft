import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Read-only reference renderer for the 2x2x2 stone furnace.
 *
 * <p>Like {@link RenderBarrel} it parses the shipped block models instead of
 * authoring geometry, so the picture doubles as a check that the eight blocks
 * really click together: the lower storey is one hearth and three casings, the
 * upper storey is four hood quarters whose flue quadrants meet over the middle
 * of the cube. Each quarter is drawn once and turned by the same y rotation the
 * blockstate uses.</p>
 */
public final class RenderFirebox {

    record Box(double x, double y, double z, double X, double Y, double Z, String material) {}

    static final Map<String, Integer> MATERIALS = new LinkedHashMap<>();

    static {
        MATERIALS.put("stone", 0x948a79);
        MATERIALS.put("stone_dark", 0x6e675c);
        MATERIALS.put("stone_light", 0xaca290);
        MATERIALS.put("iron", 0x9caeb1);
        MATERIALS.put("iron_dark", 0x3c4c51);
        MATERIALS.put("brass", 0xc9a24a);
        MATERIALS.put("oak", 0x8d6036);
        MATERIALS.put("amber", 0xa36520);
        MATERIALS.put("fire", 0xa36520);
    }

    private static final Path ASSETS = Path.of("src/main/resources/assets/samogon");
    private static final Pattern ELEMENT = Pattern.compile(
            "\"from\"\\s*:\\s*\\[([^\\]]+)\\]\\s*,\\s*\"to\"\\s*:\\s*\\[([^\\]]+)\\]"
                    + "\\s*,\\s*\"faces\"\\s*:\\s*\\{[^}]*?\"texture\"\\s*:\\s*\"#([a-z_]+)\"",
            Pattern.DOTALL);

    public static void main(String[] args) throws Exception {
        List<Box> base = parse("models/block/firebox_shell.json");
        List<Box> hearth = parse("models/block/firebox_formed.json");
        List<Box> hood = parse("models/block/firebox_hood.json");
        List<Box> small = parse("models/block/firebox.json");

        for (int facing = 0; facing < 4; facing++) {
            List<Box> cube = cube(base, hearth, hood, facing * 90);
            System.out.println("facing " + (facing * 90) + "deg: " + cube.size() + " boxes " + bounds(cube));
        }

        Path out = Path.of(args.length > 0 ? args[0] : "previews/firebox_reference.png");
        Files.createDirectories(out.getParent());
        writeSheet(out, base, hearth, hood, small);
        System.out.println("Rendered " + out.toAbsolutePath());
    }

    // === MODEL IO ===

    private static List<Box> parse(String relative) throws Exception {
        String json = Files.readString(ASSETS.resolve(relative), StandardCharsets.UTF_8);
        List<Box> boxes = new ArrayList<>();
        Matcher m = ELEMENT.matcher(json);
        while (m.find()) {
            double[] from = vec(m.group(1));
            double[] to = vec(m.group(2));
            boxes.add(new Box(Math.min(from[0], to[0]), Math.min(from[1], to[1]), Math.min(from[2], to[2]),
                    Math.max(from[0], to[0]), Math.max(from[1], to[1]), Math.max(from[2], to[2]), m.group(3)));
        }
        return boxes;
    }

    private static double[] vec(String text) {
        String[] parts = text.split(",");
        double[] out = new double[3];
        for (int i = 0; i < 3; i++) out[i] = Double.parseDouble(parts[i].trim());
        return out;
    }

    /** Assembles the eight blocks, each drawn for its own facing/part rotation. */
    private static List<Box> cube(List<Box> base, List<Box> hearth, List<Box> hood, int facing) {
        int hx = facing == 90 ? 1 : 0;
        int hz = facing == 180 ? 1 : 0;
        List<Box> full = new ArrayList<>();
        for (int dx = 0; dx <= 1; dx++) {
            for (int dy = 0; dy <= 1; dy++) {
                for (int dz = 0; dz <= 1; dz++) {
                    boolean lower = dy == 0;
                    boolean isHearth = lower && dx == hx && dz == hz;
                    List<Box> model = lower ? (isHearth ? hearth : base) : hood;
                    int rot = lower ? facing : hoodTurn(dx, dz);
                    full.addAll(place(model, dx * 16.0, dy * 16.0, dz * 16.0, rot));
                }
            }
        }
        return full;
    }

    /** The y rotation the blockstate gives each hood quarter so the flue meets in the middle. */
    private static int hoodTurn(int dx, int dz) {
        if (dx == 1 && dz == 1) return 0;
        if (dx == 0 && dz == 1) return 90;
        if (dx == 0 && dz == 0) return 180;
        return 270;
    }

    private static List<Box> place(List<Box> boxes, double ox, double oy, double oz, int rot) {
        List<Box> out = new ArrayList<>(boxes.size());
        for (Box b : boxes) {
            double[] a = turn(b.x, b.z, rot);
            double[] c = turn(b.X, b.Z, rot);
            out.add(new Box(Math.min(a[0], c[0]) + ox, b.y + oy, Math.min(a[1], c[1]) + oz,
                    Math.max(a[0], c[0]) + ox, b.Y + oy, Math.max(a[1], c[1]) + oz, b.material));
        }
        return out;
    }

    /** y rotation inside one block, about the block centre (8,8). */
    private static double[] turn(double x, double z, int rot) {
        return switch (rot) {
            case 90 -> new double[]{16 - z, x};
            case 180 -> new double[]{16 - x, 16 - z};
            case 270 -> new double[]{z, 16 - x};
            default -> new double[]{x, z};
        };
    }

    private static String bounds(List<Box> boxes) {
        double x0 = 1e9, y0 = 1e9, z0 = 1e9, x1 = -1e9, y1 = -1e9, z1 = -1e9;
        for (Box b : boxes) {
            x0 = Math.min(x0, b.x); y0 = Math.min(y0, b.y); z0 = Math.min(z0, b.z);
            x1 = Math.max(x1, b.X); y1 = Math.max(y1, b.Y); z1 = Math.max(z1, b.Z);
        }
        return String.format(Locale.ROOT, "x[%.2f..%.2f] y[%.2f..%.2f] z[%.2f..%.2f]", x0, x1, y0, y1, z0, z1);
    }

    // === COMPOSITION ===

    private static void writeSheet(Path path, List<Box> base, List<Box> hearth, List<Box> hood, List<Box> small)
            throws Exception {
        int w = 1500;
        int h = 1180;
        BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setPaint(new GradientPaint(0, 0, new Color(0x1b1a17), 0, h, new Color(0x0e0d0c)));
        g.fillRect(0, 0, w, h);

        g.setFont(new Font("Segoe UI", Font.BOLD, 38));
        g.setColor(new Color(0xd9c9a8));
        g.drawString("SAMOGON  /  STONE FURNACE  \u2014  2\u00d72\u00d72", 52, 62);
        g.setFont(new Font("Segoe UI", Font.PLAIN, 17));
        g.setColor(new Color(0x9a9384));
        g.drawString("hearth + three casings below, four hood quarters above, one flue meeting over the middle", 54, 94);

        // Hero: facing=north, large.
        panel(g, 32, 116, 700, 700, "facing=north", "front arch, stepped hood, flue");
        render(g, cube(base, hearth, hood, 0), 40, 150, 684, 620, 700 / 2.0, 360, 13.0);

        // Front elevation so the arch and grate read exactly.
        panel(g, 748, 116, 720, 330, "FRONT ELEVATION  (looking at the north face)",
                "arch: 10 wide, 8 tall, stepped shoulders, four bars, logs and fire behind");
        elevation(g, cube(base, hearth, hood, 0), 764, 152, 690, 270, 32.0);

        // The other three facings.
        int cardW = 232;
        for (int i = 1; i < 4; i++) {
            int x = 748 + (i - 1) * (cardW + 10);
            panel(g, x, 460, cardW, 356, "facing=" + new String[]{"north", "east", "south", "west"}[i],
                    "y=" + (i * 90));
            render(g, cube(base, hearth, hood, i * 90), x + 4, 486, cardW - 8, 300, cardW / 2.0, 150, 5.2);
        }

        // The standalone single-block furnace and the item view.
        panel(g, 32, 832, 700, 316, "single firebox  /  inventory item",
                "the same block standing alone: one small stone furnace with its own flue");
        render(g, small, 48, 866, 330, 268, 160, 150, 7.2);
        renderFlat(g, small, 396, 866, 300, 268, 32.0);

        g.setFont(new Font("Segoe UI", Font.PLAIN, 14));
        g.setColor(new Color(0x8b8478));
        g.drawString("lower storey: hearth (master, arch) + casing x3   \u00b7   upper storey: hood x4, flue quadrant in the inner corner", 750, 948);
        g.drawString("the plinth and the cornice line up across all eight blocks, so the cube reads as one masonry body", 750, 974);
        g.drawString("hood quarters turn by y = 0 / 90 / 180 / 270 so the four flue quadrants form one pipe", 750, 1000);
        g.drawString("the arch only ever faces out of the shell: the master is the lowest block whose facing leaves the cube", 750, 1026);
        g.drawString("re-run: java tools/RenderFirebox.java", 750, 1080);

        g.dispose();
        ImageIO.write(image, "PNG", path.toFile());
    }

    private static void panel(Graphics2D g, int x, int y, int w, int h, String title, String note) {
        g.setColor(new Color(0x24221d));
        g.fillRoundRect(x, y, w, h, 20, 20);
        g.setColor(new Color(0x36322a));
        g.drawRoundRect(x, y, w, h, 20, 20);
        g.setFont(new Font("Segoe UI", Font.BOLD, 18));
        g.setColor(new Color(0xcdbc98));
        g.drawString(title, x + 18, y + 30);
        g.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        g.setColor(new Color(0x8b8478));
        g.drawString(note, x + 18, y + 50);
    }

    /** Flat orthographic front view (looking along +Z) so the arch is unambiguous. */
    static void elevation(Graphics2D g, List<Box> boxes, int x, int y, int width, int height, double units) {
        double scale = Math.min(width / units, height / units);
        double ox = x + (width - units * scale) / 2.0;
        double oy = y + (height - units * scale) / 2.0;
        List<Box> sorted = new ArrayList<>(boxes);
        sorted.sort((a, b) -> Double.compare(b.z, a.z));
        for (Box b : sorted) {
            Color base = new Color(MATERIALS.getOrDefault(b.material, 0xff00ff));
            double shade = 0.62 + 0.38 * (1.0 - Math.min(1.0, b.z / 32.0));
            int rgb = new Color(clamp((int) (base.getRed() * shade)),
                    clamp((int) (base.getGreen() * shade)),
                    clamp((int) (base.getBlue() * shade))).getRGB();
            int x0 = (int) Math.round(ox + b.x * scale);
            int x1 = (int) Math.round(ox + b.X * scale);
            int y0 = (int) Math.round(oy + (units - b.Y) * scale);
            int y1 = (int) Math.round(oy + (units - b.y) * scale);
            g.setColor(new Color(rgb));
            g.fillRect(x0, y0, Math.max(1, x1 - x0), Math.max(1, y1 - y0));
        }
    }

    static void renderFlat(Graphics2D g, List<Box> boxes, int x, int y, int width, int height, double units) {
        elevation(g, boxes, x, y, width, height, units);
    }

    // === SOFTWARE RASTERISER (top / north / west visible) ===

    record Face(double[][] vertices, String material, double light) {}

    static void render(Graphics2D g, List<Box> boxes, int x, int y, int width, int height,
                       double cx, double cy, double scale) {
        int ss = 2;
        int w = width * ss, h = height * ss;
        BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        float[] depthBuffer = new float[w * h];
        Arrays.fill(depthBuffer, Float.POSITIVE_INFINITY);
        List<Face> faces = new ArrayList<>();
        for (Box b : boxes) {
            face(faces, b.material, 1.12, new double[][]{
                    {b.x, b.Y, b.z}, {b.X, b.Y, b.z}, {b.X, b.Y, b.Z}, {b.x, b.Y, b.Z}});
            face(faces, b.material, 0.86, new double[][]{
                    {b.x, b.y, b.z}, {b.X, b.y, b.z}, {b.X, b.Y, b.z}, {b.x, b.Y, b.z}});
            face(faces, b.material, 0.66, new double[][]{
                    {b.x, b.y, b.Z}, {b.x, b.y, b.z}, {b.x, b.Y, b.z}, {b.x, b.Y, b.Z}});
        }
        for (Face f : faces) {
            double[][] p = new double[4][3];
            for (int i = 0; i < 4; i++) {
                double[] v = f.vertices[i];
                p[i][0] = (cx + (v[0] - v[2]) * scale * 0.866) * ss;
                p[i][1] = (cy + ((v[0] + v[2]) * 0.5 - v[1]) * scale) * ss;
                p[i][2] = v[0] - v[1] + v[2];
            }
            Integer packed = MATERIALS.get(f.material);
            Color base = new Color(packed == null ? 0xff00ff : packed);
            int rgb = new Color(clamp((int) (base.getRed() * f.light)),
                    clamp((int) (base.getGreen() * f.light)),
                    clamp((int) (base.getBlue() * f.light))).getRGB();
            triangle(image, depthBuffer, w, h, p[0], p[1], p[2], rgb);
            triangle(image, depthBuffer, w, h, p[0], p[2], p[3], rgb);
        }
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(image, x, y, width, height, null);
    }

    static void triangle(BufferedImage image, float[] zbuf, int w, int h,
                         double[] a, double[] b, double[] c, int rgb) {
        double minX = Math.max(0, Math.floor(Math.min(a[0], Math.min(b[0], c[0]))));
        double maxX = Math.min(w - 1, Math.ceil(Math.max(a[0], Math.max(b[0], c[0]))));
        double minY = Math.max(0, Math.floor(Math.min(a[1], Math.min(b[1], c[1]))));
        double maxY = Math.min(h - 1, Math.ceil(Math.max(a[1], Math.max(b[1], c[1]))));
        double denom = (b[1] - c[1]) * (a[0] - c[0]) + (c[0] - b[0]) * (a[1] - c[1]);
        if (Math.abs(denom) < 1e-9) return;
        for (int py = (int) minY; py <= (int) maxY; py++) {
            double sy = py + 0.5;
            for (int px = (int) minX; px <= (int) maxX; px++) {
                double sx = px + 0.5;
                double w0 = ((b[1] - c[1]) * (sx - c[0]) + (c[0] - b[0]) * (sy - c[1])) / denom;
                double w1 = ((c[1] - a[1]) * (sx - c[0]) + (a[0] - c[0]) * (sy - c[1])) / denom;
                double w2 = 1.0 - w0 - w1;
                if (w0 < -1e-6 || w1 < -1e-6 || w2 < -1e-6) continue;
                double depth = w0 * a[2] + w1 * b[2] + w2 * c[2];
                int index = py * w + px;
                if (depth < zbuf[index]) {
                    zbuf[index] = (float) depth;
                    image.setRGB(px, py, rgb);
                }
            }
        }
    }

    static void face(List<Face> faces, String material, double light, double[][] vertices) {
        faces.add(new Face(vertices, material, light));
    }

    static int clamp(int value) { return Math.max(0, Math.min(255, value)); }

    private RenderFirebox() {}
}