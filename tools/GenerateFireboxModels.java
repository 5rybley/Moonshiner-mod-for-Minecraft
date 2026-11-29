import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Authors the four firebox models and the firebox blockstate.
 *
 * <p>The block is a stone outdoor furnace. Standing alone it is a small furnace:
 * one arched hearth with a grate and its own flue. Eight of them stacked 2x2x2
 * form the large one, and then the eight blocks take different parts of the same
 * masonry body, which is why the model comes in four pieces:</p>
 *
 * <ul>
 *   <li>{@code firebox_shell} - the plain casing of the lower storey (three of
 *       the four bottom blocks);</li>
 *   <li>{@code firebox_formed} - the hearth, drawn by the block that owns the
 *       fire: the arched opening, its stepped shoulders, the grate, logs and
 *       fire, with the same plinth as the casing so the courses line up;</li>
 *   <li>{@code firebox_hood} - one quarter of the upper storey: a stepped stone
 *       hood with a quarter of the metal flue in the corner that meets the
 *       middle of the cube. The blockstate turns the four quarters by 0/90/180/
 *       270 degrees so the four quadrants close into one pipe;</li>
 *   <li>{@code firebox} - the single small furnace, hearth plus a centred
 *       flue.</li>
 * </ul>
 *
 * <p>Every element sits on a whole or half pixel and shares no coplanar
 * same-facing face with another element, so nothing z-fights once eight blocks
 * are stacked: faces that touch are always back to back and hidden.</p>
 */
public final class GenerateFireboxModels {

    record Box(double x, double y, double z, double X, double Y, double Z, String material) {}

    private static final Path ASSETS = Path.of("src/main/resources/assets/samogon");

    /** Course line of the plinth, shared by every part of the shell. */
    private static final double PLINTH = 1;

    public static void main(String[] args) throws Exception {
        write("models/block/firebox_shell.json", casing(), textures("stone", "stone_dark", "stone"),
                "furnace casing");
        write("models/block/firebox_formed.json", hearth(), textures("stone", "stone_dark", "stone",
                "iron_dark", "oak", "amber"), "furnace hearth");
        write("models/block/firebox_hood.json", hood(), textures("stone", "stone_light", "iron",
                "iron_dark"), "furnace hood and flue");
        write("models/block/firebox.json", smallFurnace(), textures("stone", "stone_dark", "iron",
                "iron_dark", "oak", "amber"), "firebox");
        blockstate();
        System.out.println("wrote firebox_shell, firebox_formed, firebox_hood, firebox and the blockstate");
    }

    // === GEOMETRY ===

    /** The plain lower-storey casing: a plinth course under a stone body. */
    private static List<Box> casing() {
        List<Box> m = new ArrayList<>();
        plinth(m);
        box(m, 0, PLINTH, 0, 16, 16, 16, "stone");
        return m;
    }

    /** The hearth: arched opening, stepped shoulders, grate, logs and fire. */
    private static List<Box> hearth() {
        List<Box> m = new ArrayList<>();
        plinth(m);
        box(m, 0, PLINTH, 0, 2, 16, 16, "stone");      // west pier
        box(m, 14, PLINTH, 0, 16, 16, 16, "stone");     // east pier
        box(m, 2, PLINTH, 0, 14, 3, 16, "stone_dark");  // hearth floor
        box(m, 2, 3, 3, 14, 12, 16, "stone");           // back of the firebox
        box(m, 2, 12, 0, 14, 16, 16, "stone");          // lintel over the arch
        // Stepped shoulders, three courses, only in the front two stone-thicknesses.
        box(m, 2, 9, 0, 3, 10, 3, "stone");
        box(m, 13, 9, 0, 14, 10, 3, "stone");
        box(m, 2, 10, 0, 4, 11, 3, "stone");
        box(m, 12, 10, 0, 14, 11, 3, "stone");
        box(m, 2, 11, 0, 5, 12, 3, "stone");
        box(m, 11, 11, 0, 14, 12, 3, "stone");
        // Fire and its log, sunk behind the grate.
        box(m, 3, 3, 1.5, 13, 10.5, 3, "amber");
        box(m, 3, 3, 0.5, 13, 4.5, 1.5, "oak");
        // Grate: two rails and four bars, a hair in front of the fire.
        box(m, 2.5, 3, 0, 13.5, 3.8, 0.7, "iron_dark");
        box(m, 4, 9.6, 0, 12, 10.4, 0.7, "iron_dark");
        for (double x = 4.5; x <= 10.5; x += 2) {
            box(m, x, 3.8, 0.1, x + 1, 9.6, 0.6, "iron_dark");
        }
        return m;
    }

    /**
     * One quarter of the hood. Drawn with the flue quadrant in the block's
     * north-west corner, so the blockstate's y rotation moves the quadrant onto
     * whichever corner meets the middle of the cube; the two outer sides step in
     * as the hood rises.
     */
    private static List<Box> hood() {
        List<Box> m = new ArrayList<>();
        box(m, 0, 0, 0, 16, 2, 16, "stone_light");   // cornice, flush with the storey below
        box(m, 0, 2, 0, 14, 6, 14, "stone");
        box(m, 0, 6, 0, 12, 10, 12, "stone");
        box(m, 0, 10, 0, 10, 14, 10, "stone");
        box(m, 0, 14, 0, 6, 16, 6, "stone_light");   // cap the flue stands on
        // Quarter of the metal flue: the four quarters meet over the middle.
        box(m, 0, 16, 0, 4, 28, 4, "iron");
        box(m, 0, 28, 0, 5, 29, 5, "iron_dark");
        box(m, 0, 29, 0, 4, 30, 4, "iron");
        return m;
    }

    /** The single-block furnace: the hearth with a centred flue on top. */
    private static List<Box> smallFurnace() {
        List<Box> m = hearth();
        box(m, 6, 16, 6, 10, 26, 10, "iron");
        box(m, 5.5, 26, 5.5, 10.5, 27, 10.5, "iron_dark");
        box(m, 6, 27, 6, 10, 28, 10, "iron");
        return m;
    }

    private static void plinth(List<Box> m) {
        box(m, 0, 0, 0, 16, PLINTH, 16, "stone_dark");
    }

    private static void box(List<Box> m, double x, double y, double z,
                            double X, double Y, double Z, String material) {
        m.add(new Box(x, y, z, X, Y, Z, material));
    }

    // === MODEL WRITING ===

    private static Map<String, String> textures(String... keys) {
        Map<String, String> out = new LinkedHashMap<>();
        for (String key : keys) {
            out.put(key, "samogon:block/materials/" + key);
        }
        out.put("particle", "samogon:block/materials/stone");
        return out;
    }

    private static void write(String relative, List<Box> boxes, Map<String, String> textures, String what)
            throws Exception {
        StringBuilder json = new StringBuilder();
        json.append("{\n");
        json.append("\t\"format_version\": \"26.3\",\n");
        json.append("\t\"credit\": \"Original voxel geometry and pixel textures for Moonshiner; ")
                .append(what).append(" by Moonshiner\",\n");
        json.append("\t\"parent\": \"minecraft:block/block\",\n");
        json.append("\t\"ambientocclusion\": false,\n");
        json.append("\t\"textures\": {\n");
        int t = 0;
        for (Map.Entry<String, String> entry : textures.entrySet()) {
            json.append("\t\t\"").append(entry.getKey()).append("\": \"").append(entry.getValue()).append("\"")
                    .append(++t < textures.size() ? ",\n" : "\n");
        }
        json.append("\t},\n");
        json.append("\t\"elements\": [\n");
        for (int i = 0; i < boxes.size(); i++) {
            Box b = boxes.get(i);
            json.append("\t\t{\n");
            json.append("\t\t\t\"from\": ").append(vec(b.x, b.y, b.z)).append(",\n");
            json.append("\t\t\t\"to\": ").append(vec(b.X, b.Y, b.Z)).append(",\n");
            json.append("\t\t\t\"faces\": {\n");
            String[] faces = {"north", "east", "south", "west", "up", "down"};
            for (int f = 0; f < faces.length; f++) {
                json.append("\t\t\t\t\"").append(faces[f])
                        .append("\": {\"uv\": [0, 0, 16, 16], \"texture\": \"#")
                        .append(b.material).append("\"}").append(f + 1 < faces.length ? ",\n" : "\n");
            }
            json.append("\t\t\t}\n");
            json.append("\t\t}").append(i + 1 < boxes.size() ? ",\n" : "\n");
        }
        json.append("\t],\n");
        json.append("\t\"gui_light\": \"front\"\n");
        json.append("}\n");

        Path out = ASSETS.resolve(relative);
        Files.createDirectories(out.getParent());
        Files.writeString(out, json.toString(), StandardCharsets.UTF_8);
        System.out.println("wrote " + out + " (" + boxes.size() + " elements)");
    }

    private static String vec(double x, double y, double z) {
        return String.format(Locale.ROOT, "[%s, %s, %s]", num(x), num(y), num(z));
    }

    private static String num(double value) {
        return value == Math.rint(value)
                ? String.valueOf((long) value)
                : String.format(Locale.ROOT, "%.1f", value);
    }

    // === BLOCKSTATE ===

    /**
     * The eight blocks of a formed furnace render four different pieces. The
     * casing and the hearth turn with the facing; the hood quarters turn by the
     * corner that meets the middle of the cube, which the part value carries.
     */
    private static void blockstate() throws Exception {
        String[] facings = {"north", "east", "south", "west"};
        StringBuilder json = new StringBuilder();
        json.append("{\n  \"variants\": {\n");
        List<String> lines = new ArrayList<>();
        for (int i = 0; i < facings.length; i++) {
            lines.add("    \"formed=false,facing=" + facings[i] + "\": { \"model\": \"samogon:block/firebox\""
                    + turn(i * 90) + " }");
        }
        for (String part : new String[]{"base", "hearth"}) {
            String model = part.equals("base") ? "firebox_shell" : "firebox_formed";
            for (int i = 0; i < facings.length; i++) {
                lines.add("    \"formed=true,part=" + part + ",facing=" + facings[i]
                        + "\": { \"model\": \"samogon:block/" + model + "\"" + turn(i * 90) + " }");
            }
        }
        String[][] hoods = {{"hood_nw", "0"}, {"hood_ne", "90"}, {"hood_se", "180"}, {"hood_sw", "270"}};
        for (String[] hood : hoods) {
            lines.add("    \"formed=true,part=" + hood[0] + "\": { \"model\": \"samogon:block/firebox_hood\""
                    + turn(Integer.parseInt(hood[1])) + " }");
        }
        for (int i = 0; i < lines.size(); i++) {
            json.append(lines.get(i)).append(i + 1 < lines.size() ? ",\n" : "\n");
        }
        json.append("  }\n}\n");
        Path out = ASSETS.resolve("blockstates/firebox.json");
        Files.writeString(out, json.toString(), StandardCharsets.UTF_8);
        System.out.println("wrote " + out + " (" + lines.size() + " variants)");
    }

    private static String turn(int degrees) {
        return degrees == 0 ? "" : ", \"y\": " + degrees;
    }

    private GenerateFireboxModels() {
    }
}