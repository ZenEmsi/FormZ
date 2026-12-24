package dev.formz.core.model;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.formz.core.FormzException;
import dev.formz.core.io.Json;
import dev.formz.core.io.SafePaths;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;

/** Static triangle meshes from glTF 2.0 and GLB. One glTF unit is one block. */
final class GltfLoader {
    private final JsonObject root;
    private final List<ByteBuffer> buffers = new ArrayList<>();
    private final List<Mesh.Triangle> out = new ArrayList<>();
    private final List<String> warnings = new ArrayList<>();
    private int visited;

    private GltfLoader(JsonObject root) {
        this.root = root;
    }

    static Mesh load(Path file, Path packRoot) throws FormzException, IOException {
        byte[] data = Files.readAllBytes(file);
        byte[] binary = null;
        String text;
        if (file.getFileName().toString().toLowerCase().endsWith(".glb")) {
            ByteBuffer glb = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
            if (data.length < 20 || glb.getInt(0) != 0x46546C67 || glb.getInt(4) != 2) {
                throw new FormzException("Not a GLB version 2 file");
            }
            int jsonLength = glb.getInt(12);
            if (jsonLength < 0 || jsonLength > data.length - 20 || glb.getInt(16) != 0x4E4F534A) {
                throw new FormzException("Broken GLB JSON chunk");
            }
            text = new String(data, 20, jsonLength, StandardCharsets.UTF_8);
            int next = 20 + jsonLength;
            if (next + 8 <= data.length) {
                int length = glb.getInt(next);
                if (length < 0 || length > data.length - next - 8) throw new FormzException("Broken GLB binary chunk");
                binary = Arrays.copyOfRange(data, next + 8, next + 8 + length);
            }
        } else {
            text = new String(data, StandardCharsets.UTF_8);
        }
        GltfLoader loader = new GltfLoader(Json.parseObject(text, file.getFileName().toString()));
        loader.readBuffers(file, packRoot, binary);
        loader.readScene();
        return new Mesh(loader.out, loader.warnings);
    }

    private void readBuffers(Path file, Path packRoot, byte[] binary) throws FormzException, IOException {
        long total = 0;
        for (JsonElement element : Json.array(root, "buffers")) {
            String uri = Json.string(element.getAsJsonObject(), "uri", null);
            byte[] bytes;
            if (uri == null) {
                if (binary == null) throw new FormzException("glTF buffer has no data");
                bytes = binary;
            } else if (uri.startsWith("data:")) {
                bytes = Base64.getDecoder().decode(uri.substring(uri.indexOf(',') + 1));
            } else {
                Path parent = file.toAbsolutePath().normalize().getParent();
                String relative = packRoot.toAbsolutePath().normalize().relativize(parent)
                        .toString().replace('\\', '/');
                Path target = SafePaths.resolve(packRoot, relative.isEmpty() ? uri : relative + "/" + uri);
                if (!Files.isRegularFile(target)) throw new FormzException("Missing glTF buffer: " + uri);
                if (Files.size(target) > ModelLoader.MAX_BYTES) throw new FormzException("glTF buffer too large");
                bytes = Files.readAllBytes(target);
            }
            total += bytes.length;
            if (total > ModelLoader.MAX_BYTES) throw new FormzException("glTF buffers are too large");
            buffers.add(ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN));
        }
    }

    private void readScene() throws FormzException {
        if (root.has("animations")) warnings.add("Animations are not imported");
        if (root.has("skins")) warnings.add("Skinning is not imported");
        var scenes = Json.array(root, "scenes");
        if (scenes.isEmpty()) throw new FormzException("glTF has no scene");
        JsonObject scene = scenes.get(Json.integer(root, "scene", 0, 0, scenes.size() - 1)).getAsJsonObject();
        for (JsonElement node : Json.array(scene, "nodes")) node(node.getAsInt(), Matrix.identity(), 0);
    }

    private void node(int index, Matrix parent, int depth) throws FormzException {
        if (depth > 32 || ++visited > 10_000) throw new FormzException("glTF node tree is too large or cyclic");
        JsonObject node = item("nodes", index);
        Matrix local = Matrix.identity();
        if (node.has("matrix")) {
            local = Matrix.columnMajor(Json.vector(node.get("matrix"), 16, "matrix"));
        } else {
            double[] t = node.has("translation") ? Json.vector(node.get("translation"), 3, "translation") : new double[3];
            double[] r = node.has("rotation") ? Json.vector(node.get("rotation"), 4, "rotation") : new double[]{0, 0, 0, 1};
            double[] s = node.has("scale") ? Json.vector(node.get("scale"), 3, "scale") : new double[]{1, 1, 1};
            local = Matrix.translate(t[0], t[1], t[2]).times(Matrix.quaternion(r[0], r[1], r[2], r[3]))
                    .times(Matrix.scale(s[0], s[1], s[2]));
        }
        Matrix world = parent.times(local);
        if (node.has("mesh")) {
            for (JsonElement p : Json.array(item("meshes", node.get("mesh").getAsInt()), "primitives")) {
                primitive(p.getAsJsonObject(), world);
            }
        }
        for (JsonElement child : Json.array(node, "children")) node(child.getAsInt(), world, depth + 1);
    }

    private void primitive(JsonObject p, Matrix world) throws FormzException {
        if (Json.integer(p, "mode", 4, 0, 6) != 4) {
            warnings.add("Skipped a primitive that is not a triangle list");
            return;
        }
        JsonObject attributes = Json.object(p, "attributes");
        if (!attributes.has("POSITION")) return;
        double[][] pos = accessor(attributes.get("POSITION").getAsInt(), 3);
        double[][] uv = attributes.has("TEXCOORD_0") ? accessor(attributes.get("TEXCOORD_0").getAsInt(), 2) : null;
        double[][] indices = p.has("indices") ? accessor(p.get("indices").getAsInt(), 1) : null;
        int count = indices == null ? pos.length : indices.length;
        String material = p.has("material") ? "material" + p.get("material").getAsInt() : "";
        for (int i = 0; i + 2 < count; i += 3) {
            Mesh.Vertex[] v = new Mesh.Vertex[3];
            for (int k = 0; k < 3; k++) {
                int n = indices == null ? i + k : (int) indices[i + k][0];
                if (n < 0 || n >= pos.length || (uv != null && n >= uv.length)) {
                    throw new FormzException("glTF index out of range");
                }
                v[k] = world.apply(new Mesh.Vertex(pos[n][0], pos[n][1], pos[n][2],
                        uv == null ? 0 : uv[n][0], uv == null ? 0 : uv[n][1]));
            }
            out.add(world.mirrors() ? new Mesh.Triangle(v[0], v[2], v[1], material)
                    : new Mesh.Triangle(v[0], v[1], v[2], material));
            if (out.size() > ModelLoader.MAX_TRIANGLES) throw new FormzException("Model has too many faces");
        }
    }

    private JsonObject item(String array, int index) throws FormzException {
        var items = Json.array(root, array);
        if (index < 0 || index >= items.size() || !items.get(index).isJsonObject()) {
            throw new FormzException("glTF " + array + " index out of range: " + index);
        }
        return items.get(index).getAsJsonObject();
    }

    private double[][] accessor(int index, int components) throws FormzException {
        JsonObject a = item("accessors", index);
        if (a.has("sparse") || !a.has("bufferView")) throw new FormzException("Sparse glTF accessors are not supported");
        String type = components == 1 ? "SCALAR" : "VEC" + components;
        if (!type.equals(Json.string(a, "type"))) throw new FormzException("glTF accessor should be " + type);
        int componentType = Json.integer(a, "componentType", 0, 5120, 5126);
        int size = switch (componentType) {
            case 5121 -> 1;
            case 5123 -> 2;
            case 5125, 5126 -> 4;
            default -> throw new FormzException("Unsupported glTF component type " + componentType);
        };
        boolean normalized = Json.bool(a, "normalized", false);
        int count = Json.integer(a, "count", 0, 0, ModelLoader.MAX_TRIANGLES * 3);
        JsonObject view = item("bufferViews", a.get("bufferView").getAsInt());
        int buffer = Json.integer(view, "buffer", 0, 0, Math.max(0, buffers.size() - 1));
        if (buffers.isEmpty()) throw new FormzException("glTF has no buffers");
        int stride = Json.integer(view, "byteStride", size * components, size * components, 252);
        long start = (long) Json.integer(view, "byteOffset", 0, 0, Integer.MAX_VALUE)
                + Json.integer(a, "byteOffset", 0, 0, Integer.MAX_VALUE);
        ByteBuffer data = buffers.get(buffer);
        if (count > 0 && start + (long) stride * (count - 1) + (long) size * components > data.limit()) {
            throw new FormzException("glTF accessor reads past its buffer");
        }
        double[][] values = new double[count][components];
        for (int i = 0; i < count; i++) {
            for (int c = 0; c < components; c++) {
                int at = (int) (start + (long) stride * i + (long) size * c);
                double value = switch (componentType) {
                    case 5121 -> (data.get(at) & 0xFF) / (normalized ? 255.0 : 1.0);
                    case 5123 -> (data.getShort(at) & 0xFFFF) / (normalized ? 65535.0 : 1.0);
                    case 5125 -> data.getInt(at) & 0xFFFFFFFFL;
                    default -> data.getFloat(at);
                };
                if (!Double.isFinite(value)) throw new FormzException("glTF contains a non-finite number");
                values[i][c] = value;
            }
        }
        return values;
    }
}
