package dev.formz.core.model;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.formz.core.FormzException;
import dev.formz.core.io.Json;

import java.util.ArrayList;
import java.util.List;

/** Cube models: Minecraft Java block/item JSON and Blockbench .bbmodel. Units are 1/16 block. */
final class CubeModelLoader {
    private CubeModelLoader() {}

    private static final String[] FACES = {"north", "south", "west", "east", "up", "down"};

    static Mesh javaJson(JsonObject root) throws FormzException {
        if (!root.has("elements")) {
            throw new FormzException(root.has("parent")
                    ? "Models that only reference a \"parent\" are not supported; export one with elements"
                    : "Model has no \"elements\"");
        }
        List<Mesh.Triangle> out = new ArrayList<>();
        for (JsonElement entry : Json.array(root, "elements")) {
            JsonObject e = asObject(entry);
            Matrix transform = Matrix.identity();
            if (e.has("rotation")) {
                JsonObject r = Json.object(e, "rotation");
                String axisName = Json.string(r, "axis");
                int axis = "xyz".indexOf(axisName);
                if (axisName.length() != 1 || axis < 0) throw new FormzException("Rotation axis must be x, y or z");
                if (Json.bool(r, "rescale", false)) throw new FormzException("Rotation \"rescale\" is not supported");
                transform = around(Json.vector(r.get("origin"), 3, "origin"),
                        Matrix.rotate(axis, Json.number(r, "angle", 0, -360, 360)));
            }
            cube(e, transform, 16, 16, out);
        }
        return new Mesh(out, List.of());
    }

    static Mesh blockbench(JsonObject root) throws FormzException {
        for (JsonElement group : Json.array(root, "outliner")) rejectRotatedGroups(group);
        for (JsonElement group : Json.array(root, "groups")) rejectRotatedGroups(group);
        JsonObject resolution = Json.object(root, "resolution");
        double width = Json.number(resolution, "width", 16, 1, 8192);
        double height = Json.number(resolution, "height", 16, 1, 8192);
        List<Mesh.Triangle> out = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        for (JsonElement entry : Json.array(root, "elements")) {
            JsonObject e = asObject(entry);
            String type = Json.string(e, "type", "cube");
            if (!type.equals("cube")) {
                warnings.add("Skipped unsupported Blockbench element of type " + type);
                continue;
            }
            Matrix transform = Matrix.identity();
            if (e.has("rotation")) {
                double[] r = Json.vector(e.get("rotation"), 3, "rotation");
                double[] origin = e.has("origin") ? Json.vector(e.get("origin"), 3, "origin") : new double[3];
                transform = around(origin, Matrix.rotate(2, r[2])
                        .times(Matrix.rotate(1, r[1])).times(Matrix.rotate(0, r[0])));
            }
            cube(e, transform, width, height, out);
        }
        if (root.has("animations")) warnings.add("Animations are not imported");
        return new Mesh(out, warnings);
    }

    private static void rejectRotatedGroups(JsonElement node) throws FormzException {
        if (!node.isJsonObject()) return;
        JsonObject group = node.getAsJsonObject();
        if (group.has("rotation")) {
            for (double angle : Json.vector(group.get("rotation"), 3, "rotation")) {
                if (angle != 0) throw new FormzException("Rotated Blockbench groups are not supported");
            }
        }
        for (JsonElement child : Json.array(group, "children")) rejectRotatedGroups(child);
    }

    private static Matrix around(double[] origin, Matrix rotation) {
        return Matrix.translate(origin[0] / 16, origin[1] / 16, origin[2] / 16).times(rotation)
                .times(Matrix.translate(-origin[0] / 16, -origin[1] / 16, -origin[2] / 16));
    }

    private static JsonObject asObject(JsonElement e) throws FormzException {
        if (!e.isJsonObject()) throw new FormzException("Model elements must be objects");
        return e.getAsJsonObject();
    }

    private static void cube(JsonObject e, Matrix transform, double uvWidth, double uvHeight,
                             List<Mesh.Triangle> out) throws FormzException {
        double[] f = Json.vector(e.get("from"), 3, "from");
        double[] t = Json.vector(e.get("to"), 3, "to");
        JsonObject faces = Json.object(e, "faces");
        for (String side : FACES) {
            if (!faces.has(side)) continue;
            JsonObject face = Json.object(faces, side);
            // Blockbench represents a disabled face with a null texture.
            if (face.has("texture") && face.get("texture").isJsonNull()) continue;
            double x0 = f[0], y0 = f[1], z0 = f[2], x1 = t[0], y1 = t[1], z1 = t[2];
            // Corners: top-left, bottom-left, bottom-right, top-right as seen from outside.
            double[][] c;
            double[] autoUv;
            switch (side) {
                case "north" -> {
                    c = new double[][]{{x1, y1, z0}, {x1, y0, z0}, {x0, y0, z0}, {x0, y1, z0}};
                    autoUv = new double[]{16 - x1, 16 - y1, 16 - x0, 16 - y0};
                }
                case "south" -> {
                    c = new double[][]{{x0, y1, z1}, {x0, y0, z1}, {x1, y0, z1}, {x1, y1, z1}};
                    autoUv = new double[]{x0, 16 - y1, x1, 16 - y0};
                }
                case "west" -> {
                    c = new double[][]{{x0, y1, z0}, {x0, y0, z0}, {x0, y0, z1}, {x0, y1, z1}};
                    autoUv = new double[]{z0, 16 - y1, z1, 16 - y0};
                }
                case "east" -> {
                    c = new double[][]{{x1, y1, z1}, {x1, y0, z1}, {x1, y0, z0}, {x1, y1, z0}};
                    autoUv = new double[]{16 - z1, 16 - y1, 16 - z0, 16 - y0};
                }
                case "up" -> {
                    c = new double[][]{{x0, y1, z0}, {x0, y1, z1}, {x1, y1, z1}, {x1, y1, z0}};
                    autoUv = new double[]{x0, z0, x1, z1};
                }
                default -> {
                    c = new double[][]{{x0, y0, z1}, {x0, y0, z0}, {x1, y0, z0}, {x1, y0, z1}};
                    autoUv = new double[]{x0, 16 - z1, x1, 16 - z0};
                }
            }
            double[] uv = face.has("uv") ? Json.vector(face.get("uv"), 4, "uv") : autoUv;
            double[][] corners = {{uv[0], uv[1]}, {uv[0], uv[3]}, {uv[2], uv[3]}, {uv[2], uv[1]}};
            int turns = Json.integer(face, "rotation", 0, 0, 270) / 90;
            Mesh.Vertex[] v = new Mesh.Vertex[4];
            for (int i = 0; i < 4; i++) {
                double[] tex = corners[(i + turns) % 4];
                v[i] = transform.apply(new Mesh.Vertex(c[i][0] / 16, c[i][1] / 16, c[i][2] / 16,
                        tex[0] / uvWidth, tex[1] / uvHeight));
            }
            String material = face.has("texture") && face.get("texture").isJsonPrimitive()
                    ? face.get("texture").getAsString() : "";
            out.add(new Mesh.Triangle(v[0], v[1], v[2], material));
            out.add(new Mesh.Triangle(v[0], v[2], v[3], material));
            if (out.size() > ModelLoader.MAX_TRIANGLES) throw new FormzException("Model has too many faces");
        }
    }
}
