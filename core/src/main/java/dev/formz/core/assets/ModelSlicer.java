package dev.formz.core.assets;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.formz.core.FormzException;
import dev.formz.core.content.Size;
import dev.formz.core.io.Json;

import java.nio.file.Path;

/** Minecraft limits how big one block model may be, so big furniture is cut into one model per block. */
public final class ModelSlicer {
    private ModelSlicer() {}

    public static void check(Path model) throws FormzException {
        String name = model.getFileName().toString();
        if (!name.toLowerCase().endsWith(".json")) {
            throw new FormzException("Furniture bigger than one block needs a Java JSON model: " + name);
        }
        for (JsonElement e : Json.array(Json.readObject(model), "elements")) {
            if (e.getAsJsonObject().has("rotation")) {
                throw new FormzException("Furniture bigger than one block cannot have rotated cubes: " + name);
            }
        }
    }

    /** The cubes, or parts of cubes, inside one cell. Cut surfaces get no face. */
    static JsonArray slice(JsonArray elements, Size size, int cell) throws FormzException {
        double[] corner = {16 * size.x(cell), 16 * size.y(cell), 16 * size.z(cell)};
        String[][] sides = {{"west", "east"}, {"down", "up"}, {"north", "south"}};
        JsonArray out = new JsonArray();
        for (JsonElement element : elements) {
            JsonObject source = element.getAsJsonObject();
            double[] from = Json.vector(source.get("from"), 3, "from");
            double[] to = Json.vector(source.get("to"), 3, "to");
            JsonObject faces = Json.object(source, "faces").deepCopy();
            JsonArray low = new JsonArray(), high = new JsonArray();
            boolean inside = true;
            for (int axis = 0; axis < 3; axis++) {
                double a = Math.max(from[axis] - corner[axis], 0), b = Math.min(to[axis] - corner[axis], 16);
                if (a >= b) inside = false;
                if (from[axis] - corner[axis] < 0) faces.remove(sides[axis][0]);
                if (to[axis] - corner[axis] > 16) faces.remove(sides[axis][1]);
                low.add(a);
                high.add(b);
            }
            if (!inside || faces.isEmpty()) continue;
            // Without explicit UVs the texture repeats once per block, with no stretching at the cuts.
            for (String side : faces.keySet()) {
                faces.getAsJsonObject(side).remove("uv");
                faces.getAsJsonObject(side).remove("rotation");
            }
            JsonObject piece = new JsonObject();
            piece.add("from", low);
            piece.add("to", high);
            piece.add("faces", faces);
            out.add(piece);
        }
        return out;
    }

    /** The whole model shrunk into one block, for the inventory icon. */
    static JsonArray shrink(JsonArray elements, Size size) throws FormzException {
        int[] sides = {size.width(), size.height(), size.depth()};
        double scale = 1.0 / Math.max(sides[0], Math.max(sides[1], sides[2]));
        JsonArray out = new JsonArray();
        for (JsonElement element : elements) {
            JsonObject piece = element.getAsJsonObject().deepCopy();
            for (String key : new String[]{"from", "to"}) {
                double[] v = Json.vector(piece.get(key), 3, key);
                JsonArray scaled = new JsonArray();
                for (int axis = 0; axis < 3; axis++) scaled.add((v[axis] - 8 * sides[axis]) * scale + 8);
                piece.add(key, scaled);
            }
            for (String side : Json.object(piece, "faces").keySet()) {
                piece.getAsJsonObject("faces").getAsJsonObject(side).remove("uv");
            }
            out.add(piece);
        }
        return out;
    }
}
