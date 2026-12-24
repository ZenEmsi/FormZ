package dev.formz.core.editor;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.formz.core.FormzException;
import dev.formz.core.content.DefinitionParser;
import dev.formz.core.content.Size;
import dev.formz.core.io.Json;
import dev.formz.core.io.SafePaths;
import dev.formz.core.model.Mesh;
import dev.formz.core.model.ModelLoader;
import dev.formz.core.pack.PackLoader;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.stream.Stream;

/**
 * One piece of furniture being built in the in-game editor. It does not depend on Minecraft.
 * Coordinates are model units, 16 to a block, and north is the front.
 */
public final class FurnitureDraft {
    /** The pack the editor saves into. */
    public static final String PACK_ID = "my_furniture";
    public static final int MAX_CUBES = 32;

    public enum Template { CHAIR, TABLE, SOFA, STOOL, BLOCK }

    public enum Material {
        OAK(0xA9824E), DARK_WOOD(0x5B3F26), WHITE(0xDCDCD6), STONE(0x808086),
        RED(0xA23B32), BLUE(0x3F6C96), GREEN(0x4F7D3F), BLACK(0x2B2B2F);

        public final int rgb;

        Material(int rgb) {
            this.rgb = rgb;
        }
    }

    private record Snapshot(List<JsonObject> cubes, int selected, boolean geometryChanged, int[] size,
                            List<double[]> seats, Set<Integer> off, String id) {}

    private final Deque<Snapshot> undo = new ArrayDeque<>();
    private List<JsonObject> cubes = new ArrayList<>();
    private JsonObject definition = new JsonObject();
    private JsonObject model = new JsonObject();
    private int selected;
    private boolean geometryChanged = true;
    private String name = "Kursi Saya";
    /** Null keeps the texture of the loaded furniture. */
    private Material material = Material.OAK;
    private boolean sitting = true;
    private int[] size = {1, 1, 1};
    private List<double[]> seats = new ArrayList<>(List.of(new double[]{0.5, 0.5625, 0.5}));
    private Set<Integer> off = new HashSet<>();
    private int seat;
    /** Null until first saved. */
    private String id;
    private int revision;

    private FurnitureDraft() {}

    public static FurnitureDraft create() {
        FurnitureDraft draft = new FurnitureDraft();
        draft.cubes = template(Template.CHAIR);
        return draft;
    }

    public int count() { return cubes.size(); }
    public int selected() { return selected; }
    public String name() { return name; }
    public String id() { return id; }
    public Material material() { return material; }
    public boolean sitting() { return sitting; }
    public int size3(int axis) { return size[axis]; }
    public int seatCount() { return seats.size(); }
    public int selectedSeat() { return seat; }
    public double seat(int axis) { return seats.get(seat)[axis]; }
    public boolean seatEnabled() { return !off.contains(seat); }
    public boolean canUndo() { return !undo.isEmpty(); }
    /** Changes whenever the preview needs redrawing. */
    public int revision() { return revision; }

    public void name(String value) { name = value; }

    public double from(int axis) { return number("from", axis); }
    public double size(int axis) { return number("to", axis) - number("from", axis); }

    private double number(String key, int axis) {
        return cubes.get(selected).getAsJsonArray(key).get(axis).getAsDouble();
    }

    public void select(int step) {
        selected = Math.floorMod(selected + step, cubes.size());
        revision++;
    }

    /** Fills the current size with a shape, with one seat for each block of width. */
    public void apply(Template template) {
        remember();
        cubes = template(template);
        for (JsonObject cube : cubes) {
            for (String key : new String[]{"from", "to"}) {
                JsonArray corner = cube.getAsJsonArray(key);
                for (int axis = 0; axis < 3; axis++) set(corner, axis, corner.get(axis).getAsDouble() * size[axis]);
            }
        }
        selected = 0;
        sitting = template == Template.CHAIR || template == Template.SOFA || template == Template.STOOL;
        double height = (template == Template.SOFA ? 0.4375 : 0.5625) * size[1];
        seats = new ArrayList<>();
        for (int x = 0; x < size[0]; x++) seats.add(new double[]{x + 0.5, height, size[2] / 2.0});
        off = new HashSet<>();
        seat = 0;
        changed();
    }

    /** Steps one side from 1 to 6 and round again, staying within the block limit. */
    public void cycleSize(int axis) {
        remember();
        size = size.clone();
        size[axis] = size[axis] % Size.MAX_SIDE + 1;
        if (size[0] * size[1] * size[2] > Size.MAX_CELLS) size[axis] = 1;
        for (JsonObject cube : cubes) {
            JsonArray from = cube.getAsJsonArray("from"), to = cube.getAsJsonArray("to");
            double a = from.get(axis).getAsDouble(), b = to.get(axis).getAsDouble(), limit = 16 * size[axis];
            if (b > limit) {
                double length = Math.min(b - a, limit);
                set(to, axis, limit);
                set(from, axis, Math.min(a, limit - length));
            }
        }
        for (double[] p : seats) p[axis] = Math.min(p[axis], axis == 1 ? size[1] + 0.5 : size[axis]);
        // Pieces already placed in a world were built for the old size, so this saves as a new one.
        id = null;
        changed();
    }

    public void selectSeat(int step) {
        seat = Math.floorMod(seat + step, seats.size());
        revision++;
    }

    public void addSeat() {
        if (seats.size() >= Size.MAX_CELLS) return;
        remember();
        double[] last = seats.get(seats.size() - 1);
        double x = last[0] + 1 <= size[0] ? last[0] + 1 : Math.max(0, last[0] - 0.5);
        seats.add(new double[]{x, last[1], last[2]});
        seat = seats.size() - 1;
        revision++;
    }

    public void removeSeat() {
        if (seats.size() < 2) return;
        remember();
        seats.remove(seat);
        Set<Integer> moved = new HashSet<>();
        for (int i : off) if (i != seat) moved.add(i > seat ? i - 1 : i);
        off = moved.size() >= seats.size() ? new HashSet<>() : moved;
        seat = Math.min(seat, seats.size() - 1);
        revision++;
    }

    public void moveSeat(int axis, double delta) {
        remember();
        double max = axis == 1 ? size[1] + 0.5 : size[axis];
        seats.get(seat)[axis] = Math.max(0, Math.min(max, seats.get(seat)[axis] + delta));
        revision++;
    }

    /** Turns the selected seat on or off. The last one that is on stays on. */
    public void toggleSeat() {
        remember();
        if (!off.remove(seat) && off.size() < seats.size() - 1) off.add(seat);
        revision++;
    }

    public void addCube() {
        if (cubes.size() >= MAX_CUBES) return;
        remember();
        cubes.add(cube(4, 0, 4, 12, 8, 12));
        selected = cubes.size() - 1;
        changed();
    }

    /** Copies the selected cube, one unit higher, which is the quickest way to make legs and slats. */
    public void duplicateCube() {
        if (cubes.size() >= MAX_CUBES) return;
        remember();
        cubes.add(selected + 1, cubes.get(selected).deepCopy());
        selected++;
        shift(1, 1);
        changed();
    }

    public void removeCube() {
        if (cubes.size() < 2) return;
        remember();
        cubes.remove(selected);
        selected = Math.min(selected, cubes.size() - 1);
        changed();
    }

    public void move(int axis, double delta) {
        remember();
        shift(axis, delta);
        changed();
    }

    private void shift(int axis, double delta) {
        JsonObject cube = cubes.get(selected);
        double from = number("from", axis), to = number("to", axis);
        // A cube already outside the block (from another editor) is never pushed further out.
        double step = delta < 0 ? Math.max(delta, Math.min(0, -from)) : Math.min(delta, Math.max(0, 16 * size[axis] - to));
        set(cube.getAsJsonArray("from"), axis, from + step);
        set(cube.getAsJsonArray("to"), axis, to + step);
        if (cube.has("rotation") && cube.getAsJsonObject("rotation").has("origin")) {
            JsonArray origin = cube.getAsJsonObject("rotation").getAsJsonArray("origin");
            set(origin, axis, origin.get(axis).getAsDouble() + step);
        }
    }

    public void resize(int axis, double delta) {
        remember();
        double from = number("from", axis), to = number("to", axis);
        double next = Math.max(from + Math.min(1, to - from), Math.min(to + delta, Math.max(16 * size[axis], to)));
        set(cubes.get(selected).getAsJsonArray("to"), axis, next);
        changed();
    }

    public void undo() {
        Snapshot s = undo.poll();
        if (s == null) return;
        cubes = s.cubes();
        selected = s.selected();
        geometryChanged = s.geometryChanged();
        size = s.size();
        seats = s.seats();
        off = s.off();
        id = s.id();
        seat = Math.min(seat, seats.size() - 1);
        revision++;
    }

    public void nextMaterial() {
        material = material == null ? Material.OAK
                : Material.values()[(material.ordinal() + 1) % Material.values().length];
        revision++;
    }

    public void toggleSitting() {
        sitting = !sitting;
        revision++;
    }

    private void remember() {
        undo.push(new Snapshot(cubes.stream().map(JsonObject::deepCopy).collect(java.util.stream.Collectors.toList()),
                selected, geometryChanged, size.clone(),
                seats.stream().map(double[]::clone).collect(java.util.stream.Collectors.toList()),
                new HashSet<>(off), id));
        if (undo.size() > 100) undo.removeLast();
    }

    private void changed() {
        geometryChanged = true;
        revision++;
    }

    private static void set(JsonArray array, int index, double value) {
        // Whole numbers are written without ".0".
        if (value == Math.rint(value)) array.set(index, new com.google.gson.JsonPrimitive((int) value));
        else array.set(index, new com.google.gson.JsonPrimitive(value));
    }

    private static List<JsonObject> template(Template template) {
        List<JsonObject> out = new ArrayList<>();
        switch (template) {
            case CHAIR -> {
                legs(out, 7);
                out.add(cube(2, 7, 2, 14, 9, 14));
                out.add(cube(2, 9, 12, 14, 16, 14));
            }
            case TABLE -> {
                legs(out, 14);
                out.add(cube(0, 14, 0, 16, 16, 16));
            }
            case SOFA -> {
                out.add(cube(0, 0, 1, 16, 7, 15));
                out.add(cube(0, 7, 11, 16, 16, 15));
                out.add(cube(0, 7, 1, 2, 11, 11));
                out.add(cube(14, 7, 1, 16, 11, 11));
            }
            case STOOL -> {
                legs(out, 7);
                out.add(cube(2, 7, 2, 14, 9, 14));
            }
            case BLOCK -> out.add(cube(0, 0, 0, 16, 16, 16));
        }
        return out;
    }

    private static void legs(List<JsonObject> out, int height) {
        for (int x : new int[]{2, 12}) {
            for (int z : new int[]{2, 12}) out.add(cube(x, 0, z, x + 2, height, z + 2));
        }
    }

    private static JsonObject cube(int x0, int y0, int z0, int x1, int y1, int z1) {
        JsonObject faces = new JsonObject();
        for (String side : new String[]{"north", "south", "west", "east", "up", "down"}) {
            JsonObject face = new JsonObject();
            face.addProperty("texture", "#0");
            faces.add(side, face);
        }
        JsonObject cube = new JsonObject();
        cube.add("from", list(x0, y0, z0));
        cube.add("to", list(x1, y1, z1));
        cube.add("faces", faces);
        return cube;
    }

    private static JsonArray list(Number... values) {
        JsonArray array = new JsonArray();
        for (Number value : values) array.add(value);
        return array;
    }

    private JsonObject model(List<JsonObject> elements) {
        JsonObject out = model.deepCopy();
        if (!out.has("textures")) {
            JsonObject textures = new JsonObject();
            textures.addProperty("0", "texture");
            out.add("textures", textures);
        }
        JsonArray array = new JsonArray();
        elements.forEach(e -> array.add(e.deepCopy()));
        out.add("elements", array);
        return out;
    }

    // ---- saving and loading ----

    /** Writes the furniture into {@code packDirectory/my_furniture} and returns its content ID. */
    public String save(Path packDirectory) throws FormzException {
        if (name.isBlank()) throw new FormzException("Give the furniture a name first");
        Path folder = packDirectory.resolve(PACK_ID);
        try {
            Files.createDirectories(folder);
            Path pack = folder.resolve("pack.json");
            if (!Files.exists(pack)) {
                JsonObject o = new JsonObject();
                o.addProperty("id", PACK_ID);
                o.addProperty("name", "My Furniture");
                o.addProperty("author", "FormZ Editor");
                o.addProperty("version", "1.0.0");
                o.addProperty("minecraft", PackLoader.MINECRAFT_VERSION);
                o.addProperty("formz", PackLoader.FORMZ_VERSION.toString());
                write(pack, o);
            }
            PackLoader.Pack before = check(folder);
            if (!before.metadata().id().equals(PACK_ID)) {
                throw new FormzException("The folder " + PACK_ID + " holds another pack");
            }
            String target = id;
            if (target == null) {
                String base = slug(name);
                target = base;
                for (int i = 2; taken(before, folder, target); i++) target = base + "_" + i;
            }
            Path file = id == null ? folder.resolve("furniture/" + target + ".json") : find(folder, target);
            Path modelFile = SafePaths.resolve(folder, "models/" + target + ".json");
            Path textureFile = SafePaths.resolve(folder, "textures/" + target + ".png");

            JsonObject d = definition.deepCopy();
            d.addProperty("id", target);
            d.addProperty("name", name.trim());
            d.addProperty("model", "models/" + target + ".json");
            if (material != null) d.addProperty("texture", "textures/" + target + ".png");
            JsonObject sit = d.has("sitting") ? d.getAsJsonObject("sitting") : new JsonObject();
            sit.addProperty("enabled", sitting);
            if (sitting) writeSeats(sit);
            d.add("sitting", sit);
            boolean big = size[0] * size[1] * size[2] > 1;
            if (big) d.add("size", list(size[0], size[1], size[2]));
            else d.remove("size");
            if (geometryChanged) {
                JsonArray box = bounds();
                JsonArray collision = new JsonArray();
                // Big furniture collides cube by cube, so arches and tables can be walked under.
                if (big) {
                    for (JsonObject cube : cubes) {
                        JsonArray solid = new JsonArray();
                        for (String key : new String[]{"from", "to"}) {
                            for (JsonElement v : cube.getAsJsonArray(key)) solid.add(v.getAsDouble() / 16);
                        }
                        collision.add(solid);
                    }
                } else collision.add(box);
                d.add("hitbox", box.deepCopy());
                d.add("collision", collision);
                d.remove("height");
            }
            DefinitionParser.furniture(d);

            Map<Path, byte[]> writes = new LinkedHashMap<>();
            writes.put(modelFile, bytes(model(cubes)));
            if (material != null) writes.put(textureFile, texture(material));
            writes.put(file, bytes(d));
            Map<Path, byte[]> old = new LinkedHashMap<>();
            for (Path p : writes.keySet()) old.put(p, Files.exists(p) ? Files.readAllBytes(p) : null);
            try {
                for (Map.Entry<Path, byte[]> w : writes.entrySet()) {
                    Files.createDirectories(w.getKey().getParent());
                    Files.write(w.getKey(), w.getValue());
                }
                check(folder);
            } catch (FormzException | IOException e) {
                // One bad file would make FormZ reject the whole pack, so put everything back.
                for (Map.Entry<Path, byte[]> o : old.entrySet()) {
                    if (o.getValue() == null) Files.deleteIfExists(o.getKey());
                    else Files.write(o.getKey(), o.getValue());
                }
                throw e;
            }
            id = target;
            definition = d;
            geometryChanged = false;
            return target;
        } catch (IOException e) {
            throw new FormzException("Cannot save: " + e.getMessage(), e);
        }
    }

    /** Opens furniture that is already in the editor's pack. */
    public static FurnitureDraft load(Path packDirectory, String id) throws FormzException {
        DefinitionParser.requireId(id);
        Path folder = packDirectory.resolve(PACK_ID);
        JsonObject d = Json.readObject(find(folder, id));
        DefinitionParser.furniture(d);
        String modelPath = Json.string(d, "model");
        if (!modelPath.toLowerCase(Locale.ROOT).endsWith(".json")) {
            throw new FormzException("Only Java JSON models can be edited here");
        }
        FurnitureDraft draft = new FurnitureDraft();
        draft.model = Json.readObject(SafePaths.resolve(folder, modelPath));
        ModelLoader.javaModel(draft.model);
        for (JsonElement e : Json.array(draft.model, "elements")) draft.cubes.add(e.getAsJsonObject().deepCopy());
        if (draft.cubes.isEmpty()) throw new FormzException("The model has no cubes");
        draft.definition = d;
        draft.id = id;
        draft.name = Json.string(d, "name");
        draft.material = null;
        draft.geometryChanged = false;
        if (d.has("size")) {
            JsonArray a = d.getAsJsonArray("size");
            for (int i = 0; i < 3; i++) draft.size[i] = a.get(i).getAsInt();
        }
        JsonObject sit = Json.object(d, "sitting");
        draft.sitting = Json.bool(sit, "enabled", false);
        List<JsonElement> positions = new ArrayList<>();
        if (sit.has("positions")) sit.getAsJsonArray("positions").forEach(positions::add);
        else if (sit.has("position")) positions.add(sit.get("position"));
        if (positions.isEmpty()) {
            draft.seats.get(0)[1] = Json.number(sit, "height", 0.5, 0, 1.5);
        } else {
            draft.seats.clear();
            for (JsonElement p : positions) draft.seats.add(Json.vector(p, 3, "position"));
        }
        for (JsonElement e : Json.array(sit, "disabled_seats")) draft.off.add(e.getAsInt());
        return draft;
    }

    private void writeSeats(JsonObject sit) {
        JsonArray positions = new JsonArray();
        for (double[] p : seats) {
            JsonArray position = list(p[0], p[1], p[2]);
            positions.add(position);
        }
        sit.add("positions", positions);
        JsonArray disabled = new JsonArray();
        off.stream().sorted().forEach(disabled::add);
        sit.add("disabled_seats", disabled);
        sit.remove("position");
        sit.remove("height");
        sit.remove("max_occupants");
    }

    private JsonArray bounds() throws FormzException {
        double[] b = ModelLoader.javaModel(model(cubes)).bounds();
        for (int i = 0; i < 6; i++) b[i] = Math.max(0, Math.min(size[i % 3], b[i]));
        for (int i = 0; i < 3; i++) {
            if (b[i + 3] - b[i] < 0.0625) {
                b[i] = Math.min(b[i], size[i] - 0.0625);
                b[i + 3] = b[i] + 0.0625;
            }
        }
        return list(b[0], b[1], b[2], b[3], b[4], b[5]);
    }

    private static PackLoader.Pack check(Path folder) throws FormzException {
        List<String> errors = new ArrayList<>();
        PackLoader.Pack pack = new PackLoader().read(folder, errors, new ArrayList<>());
        if (pack == null) throw new FormzException(errors.get(0));
        return pack;
    }

    private static boolean taken(PackLoader.Pack pack, Path folder, String id) {
        return pack.content().stream().anyMatch(c -> c.id().equals(id))
                || Files.exists(folder.resolve("furniture/" + id + ".json"))
                || Files.exists(folder.resolve("models/" + id + ".json"))
                || Files.exists(folder.resolve("textures/" + id + ".png"));
    }

    private static Path find(Path folder, String id) throws FormzException {
        try (Stream<Path> files = Files.list(folder.resolve("furniture"))) {
            for (Path file : files.filter(p -> p.toString().endsWith(".json")).sorted().toList()) {
                if (id.equals(Json.string(Json.readObject(file), "id", null))) return file;
            }
        } catch (IOException e) {
            throw new FormzException("Cannot read the furniture folder: " + e.getMessage(), e);
        }
        throw new FormzException("No furniture \"" + id + "\" in " + PACK_ID);
    }

    static String slug(String text) {
        String s = text.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "_").replaceAll("^_+|_+$", "");
        if (s.length() > 48) s = s.substring(0, 48);
        return s.isEmpty() ? "furniture" : s;
    }

    private static byte[] bytes(JsonObject o) {
        return (new GsonBuilder().setPrettyPrinting().create().toJson(o) + "\n").getBytes(StandardCharsets.UTF_8);
    }

    private static void write(Path file, JsonObject o) throws IOException {
        Files.write(file, bytes(o));
    }

    private static byte[] texture(Material material) throws IOException {
        BufferedImage image = new BufferedImage(16, 16, BufferedImage.TYPE_INT_RGB);
        Random random = new Random(material.ordinal());
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                image.setRGB(x, y, shade(material.rgb, random.nextInt(21) - 10 - (y % 8 == 0 ? 16 : 0)) & 0xFFFFFF);
            }
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    private static int shade(int rgb, int add) {
        int out = 0xFF000000;
        for (int shift = 0; shift <= 16; shift += 8) {
            out |= Math.max(0, Math.min(255, ((rgb >> shift) & 255) + add)) << shift;
        }
        return out;
    }

    // ---- preview ----

    /** A horizontal line of one colour. */
    public record Run(int x, int y, int length, int argb) {}

    /**
     * Draws the draft as seen from {@code yaw} degrees (0 looks at the front) slightly from above.
     * The selected cube is green, the seat is a blue mark and the floor tile is grey.
     */
    public List<Run> preview(int width, int height, double yaw) {
        double pitch = Math.toRadians(30);
        double sy = Math.sin(Math.toRadians(yaw)), cy = Math.cos(Math.toRadians(yaw));
        double sp = Math.sin(pitch), cp = Math.cos(pitch);
        int largest = Math.max(size[0], Math.max(size[1], size[2]));
        double scale = Math.min(width, height) * 0.56 / largest;
        int[] pixels = new int[width * height];
        int[] faces = new int[width * height];
        double[] depth = new double[width * height];
        java.util.Arrays.fill(depth, Double.MAX_VALUE);

        List<Mesh.Triangle> floor = List.of(
                new Mesh.Triangle(vertex(0, 0, 0), vertex(0, 0, size[2]), vertex(size[0], 0, size[2]), ""),
                new Mesh.Triangle(vertex(0, 0, 0), vertex(size[0], 0, size[2]), vertex(size[0], 0, 0), ""));
        int face = 1;
        for (int index = -1; index < cubes.size() + (sitting ? seats.size() : 0); index++) {
            List<Mesh.Triangle> triangles;
            int rgb;
            if (index < 0) {
                triangles = floor;
                rgb = 0x6E6E6E;
            } else {
                JsonObject element = index < cubes.size() ? cubes.get(index) : null;
                if (element == null) {
                    // Seats: blue, yellow when selected, red when switched off.
                    int s = index - cubes.size();
                    double[] p = seats.get(s);
                    element = cube(0, 0, 0, 0, 0, 0);
                    for (int axis = 0; axis < 3; axis++) {
                        double centre = p[axis] * 16 + (axis == 1 ? 1 : 0);
                        set(element.getAsJsonArray("from"), axis, centre - largest);
                        set(element.getAsJsonArray("to"), axis, centre + largest);
                    }
                    rgb = off.contains(s) ? 0xD9402F : s == seat ? 0xFFD21F : 0x2F80FF;
                } else {
                    rgb = index == selected ? 0x35D08A : material == null ? 0xB0A590 : material.rgb;
                }
                JsonObject one = new JsonObject();
                JsonArray array = new JsonArray();
                array.add(element);
                one.add("elements", array);
                try {
                    triangles = ModelLoader.javaModel(one).triangles();
                } catch (FormzException e) {
                    continue;
                }
            }
            for (int t = 0; t < triangles.size(); t++) {
                Mesh.Triangle tri = triangles.get(t);
                double[][] p = new double[3][];
                Mesh.Vertex[] v = {tri.a(), tri.b(), tri.c()};
                for (int i = 0; i < 3; i++) {
                    double x = v[i].x() - size[0] / 2.0, y = v[i].y() - size[1] / 2.0, z = v[i].z() - size[2] / 2.0;
                    double rx = -(x * cy + z * sy), rz = -x * sy + z * cy;
                    p[i] = new double[]{width / 2.0 + rx * scale, height / 2.0 - (y * cp + rz * sp) * scale,
                            rz * cp - y * sp};
                }
                // Two triangles make one face, and they share an ID so no line is drawn between them.
                if (t % 2 == 0) face++;
                // The seat mark stays visible through the cubes around it.
                raster(p, shade(rgb, light(v)), face, index >= cubes.size() ? -100 : 0, width, height,
                        pixels, faces, depth);
            }
        }
        List<Run> runs = new ArrayList<>();
        for (int y = 0; y < height; y++) {
            int start = 0, colour = 0;
            for (int x = 0; x <= width; x++) {
                int here = 0;
                if (x < width) {
                    int i = y * width + x;
                    here = pixels[i];
                    boolean edge = here != 0 && (x + 1 < width && faces[i + 1] != faces[i]
                            || y + 1 < height && faces[i + width] != faces[i]);
                    if (edge) here = shade(here & 0xFFFFFF, -45);
                }
                if (here != colour) {
                    if (colour != 0) runs.add(new Run(start, y, x - start, colour));
                    start = x;
                    colour = here;
                }
            }
        }
        return runs;
    }

    private static Mesh.Vertex vertex(double x, double y, double z) {
        return new Mesh.Vertex(x, y, z, 0, 0);
    }

    /** Fixed light per direction, like Minecraft's: top bright, sides darker. */
    private static int light(Mesh.Vertex[] v) {
        double ax = v[1].x() - v[0].x(), ay = v[1].y() - v[0].y(), az = v[1].z() - v[0].z();
        double bx = v[2].x() - v[0].x(), by = v[2].y() - v[0].y(), bz = v[2].z() - v[0].z();
        double nx = Math.abs(ay * bz - az * by), ny = Math.abs(az * bx - ax * bz), nz = Math.abs(ax * by - ay * bx);
        return ny >= nx && ny >= nz ? 18 : nz >= nx ? -8 : -30;
    }

    private static void raster(double[][] p, int colour, int face, double bias, int width, int height,
                               int[] pixels, int[] faces, double[] depth) {
        double[] a = p[0], b = p[1], c = p[2];
        double area = (b[0] - a[0]) * (c[1] - a[1]) - (c[0] - a[0]) * (b[1] - a[1]);
        if (Math.abs(area) < 1e-6) return;
        int x0 = Math.max(0, (int) Math.floor(Math.min(a[0], Math.min(b[0], c[0]))));
        int x1 = Math.min(width - 1, (int) Math.ceil(Math.max(a[0], Math.max(b[0], c[0]))));
        int y0 = Math.max(0, (int) Math.floor(Math.min(a[1], Math.min(b[1], c[1]))));
        int y1 = Math.min(height - 1, (int) Math.ceil(Math.max(a[1], Math.max(b[1], c[1]))));
        for (int y = y0; y <= y1; y++) {
            for (int x = x0; x <= x1; x++) {
                double px = x + 0.5, py = y + 0.5;
                double u = ((b[0] - px) * (c[1] - py) - (c[0] - px) * (b[1] - py)) / area;
                double v = ((c[0] - px) * (a[1] - py) - (a[0] - px) * (c[1] - py)) / area;
                double w = 1 - u - v;
                if (u < -1e-6 || v < -1e-6 || w < -1e-6) continue;
                double z = u * a[2] + v * b[2] + w * c[2] + bias;
                int i = y * width + x;
                if (z >= depth[i] - 1e-9) continue;
                depth[i] = z;
                pixels[i] = colour;
                faces[i] = face;
            }
        }
    }
}
