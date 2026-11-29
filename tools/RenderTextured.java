import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Read-only preview of a block model with its real material tiles painted on.
 *
 * <p>It exists to answer one question before a build: does the texture hold up
 * on this shape? Every face is painted with the whole tile, which is exactly
 * what the models ask for with their 0..16 UVs, so whatever stretching the
 * game will do is what the picture shows. Two views are rendered, one from each
 * side, because the door of the furnace lives on one of them.</p>
 *
 * <p>Run from the project root: {@code java tools/RenderTextured.java
 * models/block/firebox.json out.png}</p>
 */
public final class RenderTextured {

    private static final Path ASSETS = Path.of("src/main/resources/assets/samogon");
    private static final int TILE = 16;

    private static final Pattern VEC = Pattern.compile("\\[([^\\]]+)\\]");
    private static final Pattern FACE = Pattern.compile(
            "\"(north|south|east|west|up|down)\"\\s*:\\s*\\{([^}]*)}");
    private static final Pattern TEX = Pattern.compile("\"texture\"\\s*:\\s*\"#(\\w+)\"");
    private static final Pattern UV = Pattern.compile("\"uv\"\\s*:\\s*\\[([^\\]]+)\\]");
    private static final Pattern MATERIAL = Pattern.compile("\"(\\w+)\"\\s*:\\s*\"samogon:block/materials/(\\w+)\"");

    /** A face of a box: its tile and the rectangle of that tile it wears. */
    private record Face(String tile, double u0, double v0, double u1, double v1) {}

    private record Box(double x, double y, double z, double X, double Y, double Z,
                       Map<String, Face> faces) {}

    /** One painted quad: four corners and the tile rectangle that goes on it. */
    private record Quad(double[][] corners, Face face, double light) {}

    public static void main(String[] args) throws Exception {
        Path model = Path.of(args.length > 0 ? args[0] : "models/block/firebox.json");
        Path out = Path.of(args.length > 1 ? args[1] : "previews/firebox_textured.png");

        String json = Files.readString(ASSETS.resolve(model), StandardCharsets.UTF_8);
        Map<String, String> materials = materials(json);
        List<Box> boxes = elements(json);

        Map<String, BufferedImage> tiles = new HashMap<>();
        for (String tile : materials.values()) {
            BufferedImage image = ImageIO.read(ASSETS.resolve("textures/block/materials/" + tile + ".png").toFile());
            tiles.put(tile, image);
        }

        List<Quad> quads = new ArrayList<>();
        for (Box box : boxes) {
            for (Map.Entry<String, Face> face : box.faces.entrySet()) {
                Face worn = face.getValue();
                quads.add(quad(box, face.getKey(),
                        new Face(materials.getOrDefault(worn.tile(), "stone"),
                                worn.u0(), worn.v0(), worn.u1(), worn.v1())));
            }
        }

        int cell = 420;
        BufferedImage sheet = new BufferedImage(cell * 2 + 24, cell + 46, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = sheet.createGraphics();
        g.setColor(new Color(0x0f0e0c));
        g.fillRect(0, 0, sheet.getWidth(), sheet.getHeight());

        render(g, quads, tiles, 12, 0, cell, cell, false, 9.0);
        render(g, quads, tiles, cell + 24, 0, cell, cell, true, 9.0);

        g.setFont(new Font("Segoe UI", Font.BOLD, 16));
        g.setColor(new Color(0xd9c9a8));
        g.drawString(model.getFileName() + "  /  materials: " + materials.values(), 16, cell + 26);
        g.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        g.setColor(new Color(0x8b8478));
        g.drawString("left: south-east-top   right: north-west-top", 16, cell + 42);
        g.dispose();

        Files.createDirectories(out.getParent());
        ImageIO.write(sheet, "PNG", out.toFile());
        System.out.println("Rendered " + out.toAbsolutePath() + " from " + boxes.size() + " elements");
    }

    // === MODEL ===

    private static List<Box> elements(String json) {
        List<Box> boxes = new ArrayList<>();
        Matcher from = Pattern.compile("\"from\"\\s*:\\s*(\\[[^\\]]+])").matcher(json);
        List<int[]> spans = new ArrayList<>();
        List<double[]> corners = new ArrayList<>();
        while (from.find()) {
            spans.add(new int[]{from.start(), from.end()});
            corners.add(vec(from.group(1)));
        }
        for (int i = 0; i < spans.size(); i++) {
            double[] a = corners.get(i);
            int end = i + 1 < spans.size() ? spans.get(i + 1)[0] : json.length();
            String chunk = json.substring(spans.get(i)[1], end);
            Matcher to = Pattern.compile("^\\s*,\\s*\"to\"\\s*:\\s*(\\[[^\\]]+])").matcher(chunk);
            if (!to.find()) {
                continue;
            }
            double[] b = vec(to.group(1));
            Map<String, Face> faces = new LinkedHashMap<>();
            Matcher face = FACE.matcher(chunk);
            while (face.find()) {
                String body = face.group(2);
                Matcher tex = TEX.matcher(body);
                if (!tex.find()) {
                    continue;
                }
                double u0 = 0;
                double v0 = 0;
                double u1 = TILE;
                double v1 = TILE;
                Matcher uv = UV.matcher(body);
                if (uv.find()) {
                    double[] rect = parse(uv.group(1));
                    u0 = rect[0];
                    v0 = rect[1];
                    u1 = rect[2];
                    v1 = rect[3];
                }
                faces.put(face.group(1), new Face(tex.group(1), u0, v0, u1, v1));
            }
            boxes.add(new Box(Math.min(a[0], b[0]), Math.min(a[1], b[1]), Math.min(a[2], b[2]),
                    Math.max(a[0], b[0]), Math.max(a[1], b[1]), Math.max(a[2], b[2]), faces));
        }
        return boxes;
    }

    private static Map<String, String> materials(String json) {
        Map<String, String> out = new LinkedHashMap<>();
        int start = json.indexOf("\"textures\"");
        if (start < 0) {
            return out;
        }
        Matcher m = MATERIAL.matcher(json.substring(start));
        while (m.find()) {
            out.put(m.group(1), m.group(2));
        }
        return out;
    }

    /** Four numbers of a uv rectangle: u0, v0, u1, v1 in tile pixels. */
    private static double[] parse(String body) {
        String[] parts = body.split(",");
        double[] out = new double[4];
        for (int i = 0; i < 4; i++) {
            out[i] = Double.parseDouble(parts[i].trim());
        }
        return out;
    }

    private static double[] vec(String text) {
        Matcher m = VEC.matcher(text.trim());
        String body = m.matches() ? m.group(1) : text;
        String[] parts = body.split(",");
        double[] out = new double[3];
        for (int i = 0; i < 3; i++) {
            out[i] = Double.parseDouble(parts[i].trim());
        }
        return out;
    }

    /** Corners of one face, in the order (s, t) = (0,1) (1,1) (1,0) (0,0). */
    private static Quad quad(Box b, String dir, Face face) {
        return switch (dir) {
            case "north" -> new Quad(new double[][]{
                    {b.x, b.Y, b.z}, {b.X, b.Y, b.z}, {b.X, b.y, b.z}, {b.x, b.y, b.z}}, face, 0.72);
            case "south" -> new Quad(new double[][]{
                    {b.X, b.Y, b.Z}, {b.x, b.Y, b.Z}, {b.x, b.y, b.Z}, {b.X, b.y, b.Z}}, face, 0.86);
            case "east" -> new Quad(new double[][]{
                    {b.X, b.Y, b.z}, {b.X, b.Y, b.Z}, {b.X, b.y, b.Z}, {b.X, b.y, b.z}}, face, 0.9);
            case "west" -> new Quad(new double[][]{
                    {b.x, b.Y, b.Z}, {b.x, b.Y, b.z}, {b.x, b.y, b.z}, {b.x, b.y, b.Z}}, face, 0.68);
            case "up" -> new Quad(new double[][]{
                    {b.x, b.Y, b.z}, {b.x, b.Y, b.Z}, {b.X, b.Y, b.Z}, {b.X, b.Y, b.z}}, face, 1.0);
            default -> new Quad(new double[][]{
                    {b.x, b.y, b.Z}, {b.x, b.y, b.z}, {b.X, b.y, b.z}, {b.X, b.y, b.Z}}, face, 0.5);
        };
    }

    // === RENDER ===

    private static void render(Graphics2D g, List<Quad> quads, Map<String, BufferedImage> tiles,
                               int x, int y, int width, int height, boolean mirror, double scale) {
        int w = width;
        int h = height;
        BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        float[] depth = new float[w * h];
        Arrays.fill(depth, Float.NEGATIVE_INFINITY);

        double cx = w / 2.0;
        double cy = h / 2.0 + 8 * scale * 0.5;

        for (Quad quad : quads) {
            double[][] projected = new double[4][3];
            double[] s = new double[4];
            double[] t = new double[4];
            for (int i = 0; i < 4; i++) {
                double vx = quad.corners[i][0];
                double vy = quad.corners[i][1];
                double vz = quad.corners[i][2];
                if (mirror) {
                    vz = 16 - vz;
                }
                projected[i][0] = cx + (vx - vz) * 0.866 * scale;
                projected[i][1] = cy + ((vx + vz) * 0.5 - vy) * scale;
                projected[i][2] = vx + vy + vz;
                s[i] = i == 0 || i == 3 ? 0 : 1;
                t[i] = i < 2 ? 1 : 0;
            }
            BufferedImage tile = tiles.get(quad.face.tile());
            if (tile == null) {
                continue;
            }
            for (int triangle = 0; triangle < 2; triangle++) {
                int a = 0;
                int b = triangle + 1;
                int c = triangle + 2;
                raster(image, depth, w, h, projected, s, t, tile, quad.face, quad.light, a, b, c);
            }
        }
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        g.drawImage(image, x, y, null);
    }

    private static void raster(BufferedImage image, float[] depth, int w, int h,
                               double[][] p, double[] s, double[] t,
                               BufferedImage tile, Face face, double light, int ia, int ib, int ic) {
        double[] a = p[ia];
        double[] b = p[ib];
        double[] c = p[ic];
        int minX = (int) Math.max(0, Math.floor(Math.min(a[0], Math.min(b[0], c[0]))));
        int maxX = (int) Math.min(w - 1, Math.ceil(Math.max(a[0], Math.max(b[0], c[0]))));
        int minY = (int) Math.max(0, Math.floor(Math.min(a[1], Math.min(b[1], c[1]))));
        int maxY = (int) Math.min(h - 1, Math.ceil(Math.max(a[1], Math.max(b[1], c[1]))));
        double denom = (b[1] - c[1]) * (a[0] - c[0]) + (c[0] - b[0]) * (a[1] - c[1]);
        if (Math.abs(denom) < 1e-9) {
            return;
        }
        for (int py = minY; py <= maxY; py++) {
            double sy = py + 0.5;
            for (int px = minX; px <= maxX; px++) {
                double sx = px + 0.5;
                double wa = ((b[1] - c[1]) * (sx - c[0]) + (c[0] - b[0]) * (sy - c[1])) / denom;
                double wb = ((c[1] - a[1]) * (sx - c[0]) + (a[0] - c[0]) * (sy - c[1])) / denom;
                double wc = 1.0 - wa - wb;
                if (wa < -1e-6 || wb < -1e-6 || wc < -1e-6) {
                    continue;
                }
                int index = py * w + px;
                double d = wa * a[2] + wb * b[2] + wc * c[2];
                if (d <= depth[index] + 1e-6) {
                    continue;
                }
                double u = wa * s[ia] + wb * s[ib] + wc * s[ic];
                double v = wa * t[ia] + wb * t[ib] + wc * t[ic];
                // The face's own rectangle of the tile: u across, v downward
                // from the top of the face, the way the model file writes it.
                double txPos = face.u0 + u * (face.u1 - face.u0);
                double tyPos = face.v0 + (1.0 - v) * (face.v1 - face.v0);
                int tx = (int) Math.floor(txPos);
                int ty = (int) Math.floor(tyPos);
                Color color = new Color(tile.getRGB(Math.max(0, Math.min(TILE - 1, tx)),
                        Math.max(0, Math.min(TILE - 1, ty))));
                image.setRGB(px, py, new Color(clamp(color.getRed() * light),
                        clamp(color.getGreen() * light), clamp(color.getBlue() * light)).getRGB());
                depth[index] = (float) d;
            }
        }
    }

    private static int clamp(double value) {
        return (int) Math.max(0, Math.min(255, Math.round(value)));
    }

    private RenderTextured() {}
}