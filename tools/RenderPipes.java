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
 * Read-only reference renderer for the heat pipes and the valve.
 *
 * <p>It parses the shipped models, assembles a run - straight sections, a
 * branch, an elbow and a valve - and renders both an isometric view and a flat
 * elevation. The elevation is there to check the one thing that is easy to get
 * wrong: the arm has to reach the core, or a ring of background shows through
 * the pipe at every block boundary.</p>
 *
 * <p>Run from the project root: {@code java tools/RenderPipes.java [out.png]}</p>
 */
public final class RenderPipes {

    record Box(double x, double y, double z, double X, double Y, double Z, String material) {}

    static final Map<String, Integer> MATERIALS = new LinkedHashMap<>();

    static {
        MATERIALS.put("copper", 0xc06a3e);
        MATERIALS.put("copper_dark", 0x7a4024);
        MATERIALS.put("brass", 0xc9a24a);
        MATERIALS.put("iron", 0x9caeb1);
        MATERIALS.put("iron_dark", 0x3c4c51);
    }

    private static final Path ASSETS = Path.of("src/main/resources/assets/samogon");
    private static final Pattern ELEMENT = Pattern.compile(
            "\"from\"\\s*:\\s*\\[([^\\]]+)\\]\\s*,\\s*\"to\"\\s*:\\s*\\[([^\\]]+)\\]"
                    + "\\s*,\\s*\"faces\"\\s*:\\s*\\{[^}]*?\"texture\"\\s*:\\s*\"#([a-z_]+)\"",
            Pattern.DOTALL);

    public static void main(String[] args) throws Exception {
        List<Box> core = parse("models/block/heat_pipe_core.json");
        List<Box> arm = parse("models/block/heat_pipe_arm.json");
        List<Box> valve = parse("models/block/heat_valve.json");

        Path out = Path.of(args.length > 0 ? args[0] : "previews/pipe_reference.png");
        Files.createDirectories(out.getParent());
        writeSheet(out, core, arm, valve);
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

    // === SCENES ===

    /** How a pipe at one cell is plumbed: which arms the blockstate would draw. */
    private record Pipe(double x, double y, double z, boolean north, boolean east, boolean south,
                        boolean west, boolean up, boolean down, boolean valve) {}

    private static List<Box> scene(List<Box> core, List<Box> arm, List<Box> valve, List<Pipe> pipes) {
        List<Box> full = new ArrayList<>();
        for (Pipe p : pipes) {
            double ox = p.x * 16.0;
            double oy = p.y * 16.0;
            double oz = p.z * 16.0;
            full.addAll(place(p.valve ? valve : core, ox, oy, oz, 0, 0));
            if (p.north) full.addAll(place(arm, ox, oy, oz, 0, 0));
            if (p.east) full.addAll(place(arm, ox, oy, oz, 90, 0));
            if (p.south) full.addAll(place(arm, ox, oy, oz, 180, 0));
            if (p.west) full.addAll(place(arm, ox, oy, oz, 270, 0));
            if (p.up) full.addAll(place(arm, ox, oy, oz, 0, 270));
            if (p.down) full.addAll(place(arm, ox, oy, oz, 0, 90));
        }
        return full;
    }

    private static List<Box> place(List<Box> boxes, double ox, double oy, double oz, int yRot, int xRot) {
        List<Box> out = new ArrayList<>(boxes.size());
        for (Box b : boxes) {
            double[] a = rotate(b.x, b.y, b.z, yRot, xRot);
            double[] c = rotate(b.X, b.Y, b.Z, yRot, xRot);
            out.add(new Box(Math.min(a[0], c[0]) + ox, Math.min(a[1], c[1]) + oy, Math.min(a[2], c[2]) + oz,
                    Math.max(a[0], c[0]) + ox, Math.max(a[1], c[1]) + oy, Math.max(a[2], c[2]) + oz,
                    b.material));
        }
        return out;
    }

    /** Model-space rotation about the block centre: y first, then x, as the blockstate does. */
    private static double[] rotate(double x, double y, double z, int yRot, int xRot) {
        double[] p = turnY(x, z, yRot);
        x = p[0];
        z = p[1];
        if (xRot != 0) {
            double[] r = turnX(y, z, xRot);
            y = r[0];
            z = r[1];
        }
        return new double[]{x, y, z};
    }

    private static double[] turnY(double x, double z, int rot) {
        return switch (rot) {
            case 90 -> new double[]{16 - z, x};
            case 180 -> new double[]{16 - x, 16 - z};
            case 270 -> new double[]{z, 16 - x};
            default -> new double[]{x, z};
        };
    }

    private static double[] turnX(double y, double z, int rot) {
        return switch (rot) {
            case 90 -> new double[]{16 - z, y};
            case 180 -> new double[]{16 - y, 16 - z};
            case 270 -> new double[]{z, 16 - y};
            default -> new double[]{y, z};
        };
    }

    // === COMPOSITION ===

    private static List<Pipe> straightRun() {
        // A run west to east with a north branch off the middle cell, an elbow
        // rising at the far east, and the valve in the line.
        return List.of(
                new Pipe(0, 0, 0, false, true, false, true, false, false, false),
                new Pipe(1, 0, 0, true, true, false, true, false, false, false),
                new Pipe(1, 0, -1, false, false, true, false, false, false, false),
                new Pipe(2, 0, 0, false, true, false, true, true, false, true),
                new Pipe(2, 1, 0, false, false, false, false, false, true, false));
    }

    private static void writeSheet(Path path, List<Box> core, List<Box> arm, List<Box> valve)
            throws Exception {
        int w = 1280;
        int h = 760;
        BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setPaint(new GradientPaint(0, 0, new Color(0x1b1a17), 0, h, new Color(0x0e0d0c)));
        g.fillRect(0, 0, w, h);

        g.setFont(new Font("Segoe UI", Font.BOLD, 36));
        g.setColor(new Color(0xd9c9a8));
        g.drawString("SAMOGON  /  HEAT PIPE AND VALVE", 46, 58);
        g.setFont(new Font("Segoe UI", Font.PLAIN, 16));
        g.setColor(new Color(0x9a9384));
        g.drawString("one continuous tube: core + arm reaching the core, dark flange at every joint, valve in the line", 48, 88);

        List<Box> run = scene(core, arm, valve, straightRun());

        panel(g, 28, 112, 700, 610, "run: straight, branch, elbow, valve", "flange pairs at the block boundaries");
        render(g, run, 40, 146, 676, 556, 338, 290, 9.0);

        panel(g, 748, 112, 504, 610, "elevation (no z-buffer)", "a slit would show as a hole between flange and core");
        elevation(g, run, 764, 152, 472, 540, 64.0);

        g.setFont(new Font("Segoe UI", Font.PLAIN, 14));
        g.setColor(new Color(0x8b8478));
        g.drawString("tube: 8 px square, core 4..12, arm 4..12 from z=2 to the core", 764, 700);
        g.drawString("flange: 10 px square, z=0..2, copper_dark", 764, 722);
        g.drawString("re-run: java tools/RenderPipes.java", 764, 744);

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

    /** Flat orthographic front view (looking along +Z). */
    static void elevation(Graphics2D g, List<Box> boxes, int x, int y, int width, int height, double units) {
        double minX = 1e9, maxX = -1e9, minY = 1e9, maxY = -1e9;
        for (Box b : boxes) {
            minX = Math.min(minX, b.x);
            maxX = Math.max(maxX, b.X);
            minY = Math.min(minY, b.y);
            maxY = Math.max(maxY, b.Y);
        }
        double scale = Math.min(width / (maxX - minX + 8), height / (maxY - minY + 8));
        double ox = x + (width - (maxX - minX) * scale) / 2.0 - minX * scale;
        double oy = y + (height - (maxY - minY) * scale) / 2.0 - minY * scale;
        List<Box> sorted = new ArrayList<>(boxes);
        sorted.sort((a, b) -> Double.compare(b.z, a.z));
        for (Box b : sorted) {
            Color base = new Color(MATERIALS.getOrDefault(b.material, 0xff00ff));
            double shade = 0.62 + 0.38 * (1.0 - Math.min(1.0, (b.z + 8) / 24.0));
            int rgb = new Color(clamp((int) (base.getRed() * shade)),
                    clamp((int) (base.getGreen() * shade)),
                    clamp((int) (base.getBlue() * shade))).getRGB();
            int x0 = (int) Math.round(ox + b.x * scale);
            int x1 = (int) Math.round(ox + b.X * scale);
            int y0 = (int) Math.round(oy + (maxY - b.Y) * scale);
            int y1 = (int) Math.round(oy + (maxY - b.y) * scale);
            g.setColor(new Color(rgb));
            g.fillRect(x0, y0, Math.max(1, x1 - x0), Math.max(1, y1 - y0));
        }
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
            Color base = new Color(MATERIALS.getOrDefault(f.material, 0xff00ff));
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

    private RenderPipes() {}
}