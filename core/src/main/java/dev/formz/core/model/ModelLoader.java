package dev.formz.core.model;

import dev.formz.core.FormzException;
import dev.formz.core.io.Json;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Entry point for every supported model format. */
public final class ModelLoader {
    static final int MAX_TRIANGLES = 100_000;
    static final long MAX_BYTES = 32L * 1024 * 1024;

    private ModelLoader() {}

    /** Geometry of an in-memory Java JSON model, for previews. */
    public static Mesh javaModel(com.google.gson.JsonObject model) throws FormzException {
        return CubeModelLoader.javaJson(model);
    }

    public static Mesh load(Path file, Path packRoot) throws FormzException {
        String name = file.getFileName().toString().toLowerCase();
        try {
            if (!Files.isRegularFile(file)) throw new FormzException("Missing model: " + file.getFileName());
            if (Files.size(file) > MAX_BYTES) throw new FormzException("Model file is larger than 32 MB");
            Mesh mesh;
            if (name.endsWith(".json")) mesh = CubeModelLoader.javaJson(Json.readObject(file));
            else if (name.endsWith(".bbmodel")) mesh = CubeModelLoader.blockbench(Json.readObject(file));
            else if (name.endsWith(".obj")) mesh = ObjLoader.load(Files.readString(file, StandardCharsets.UTF_8));
            else if (name.endsWith(".gltf") || name.endsWith(".glb")) mesh = GltfLoader.load(file, packRoot);
            else throw new FormzException("Unsupported model format: " + file.getFileName());
            if (mesh.triangles().isEmpty()) throw new FormzException("Model has no faces: " + file.getFileName());
            return mesh;
        } catch (IOException e) {
            throw new FormzException("Cannot read model " + file.getFileName() + ": " + e.getMessage(), e);
        } catch (RuntimeException e) {
            // Malformed input must produce a report, never crash the game.
            throw new FormzException("Invalid model " + file.getFileName() + ": " + e.getMessage(), e);
        }
    }
}
