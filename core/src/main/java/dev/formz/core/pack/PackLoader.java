package dev.formz.core.pack;

import com.google.gson.JsonObject;
import dev.formz.core.FormzException;
import dev.formz.core.content.ContentDefinition;
import dev.formz.core.content.DefinitionParser;
import dev.formz.core.io.Json;
import dev.formz.core.io.SafePaths;
import dev.formz.core.model.ModelLoader;
import dev.formz.core.texture.TextureInspector;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Discovers and validates packs. A pack with any error is rejected as a whole, so a world never
 * gets half a pack. Other packs keep loading.
 */
public final class PackLoader {
    public static final Version FORMZ_VERSION = new Version(0, 1, 0);
    public static final String MINECRAFT_VERSION = "26.3";

    public record Pack(PackMetadata metadata, Path root, List<ContentDefinition> content) {}

    /** Packs are listed with dependencies before the packs that need them. */
    public record Result(List<Pack> packs, List<String> errors, List<String> warnings) {}

    public Result load(Path packDirectory) {
        List<String> errors = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        Map<String, Pack> found = new LinkedHashMap<>();
        List<String> duplicated = new ArrayList<>();
        List<Path> folders;
        try (Stream<Path> stream = Files.list(packDirectory)) {
            folders = stream.filter(Files::isDirectory)
                    .filter(p -> !p.getFileName().toString().startsWith("."))
                    .sorted().toList();
        } catch (IOException e) {
            return new Result(List.of(), List.of("Cannot read " + packDirectory + ": " + e.getMessage()), List.of());
        }
        for (Path folder : folders) {
            Pack pack = read(folder, errors, warnings);
            if (pack == null) continue;
            String id = pack.metadata().id();
            if (found.putIfAbsent(id, pack) != null) {
                duplicated.add(id);
                errors.add(folder.getFileName() + ": duplicate pack ID \"" + id + "\"");
            }
        }
        // Neither copy wins: picking one would depend on folder names.
        duplicated.forEach(found::remove);
        Map<String, Pack> ordered = new LinkedHashMap<>();
        Map<String, Boolean> state = new LinkedHashMap<>();
        for (String id : found.keySet()) order(id, found, state, ordered, errors);
        return new Result(List.copyOf(ordered.values()), errors, warnings);
    }

    /** state: null = unvisited, FALSE = in progress or failed, TRUE = accepted. */
    private boolean order(String id, Map<String, Pack> found, Map<String, Boolean> state,
                          Map<String, Pack> ordered, List<String> errors) {
        Boolean known = state.get(id);
        if (known != null) return known;
        state.put(id, false);
        Pack pack = found.get(id);
        for (PackMetadata.Dependency d : pack.metadata().dependencies()) {
            Pack needed = found.get(d.id());
            if (needed == null) {
                errors.add(id + ": missing dependency \"" + d.id() + "\"");
                return false;
            }
            if (needed.metadata().version().compareTo(d.minimum()) < 0) {
                errors.add(id + ": needs \"" + d.id() + "\" " + d.minimum() + " or newer, found "
                        + needed.metadata().version());
                return false;
            }
            if (!order(d.id(), found, state, ordered, errors)) {
                errors.add(id + ": dependency \"" + d.id() + "\" could not load (failed or circular)");
                return false;
            }
        }
        state.put(id, true);
        ordered.put(id, pack);
        return true;
    }

    /** Reads one pack folder. Returns null and records why if it is invalid. */
    public Pack read(Path folder, List<String> errors, List<String> warnings) {
        String label = folder.getFileName().toString();
        PackMetadata metadata;
        try {
            Path file = SafePaths.resolve(folder, "pack.json");
            if (!Files.isRegularFile(file)) throw new FormzException("pack.json is missing");
            metadata = PackMetadata.parse(Json.readObject(file));
            if (!metadata.minecraft().equals(MINECRAFT_VERSION)) {
                throw new FormzException("made for Minecraft " + metadata.minecraft() + ", this is " + MINECRAFT_VERSION);
            }
            if (metadata.formz().compareTo(FORMZ_VERSION) > 0) {
                throw new FormzException("needs FormZ " + metadata.formz() + ", this is " + FORMZ_VERSION);
            }
        } catch (FormzException e) {
            errors.add(label + ": " + e.getMessage());
            return null;
        }
        int before = errors.size();
        Map<String, ContentDefinition> content = new LinkedHashMap<>();
        for (String kind : List.of("furniture", "blocks", "items")) {
            Path directory = folder.resolve(kind);
            if (!Files.isDirectory(directory)) continue;
            List<Path> files;
            try (Stream<Path> stream = Files.list(directory)) {
                files = stream.filter(p -> p.toString().endsWith(".json")).sorted().toList();
            } catch (IOException e) {
                errors.add(label + "/" + kind + ": " + e.getMessage());
                continue;
            }
            for (Path file : files) {
                String where = label + "/" + kind + "/" + file.getFileName();
                try {
                    JsonObject json = Json.readObject(SafePaths.resolve(folder, kind + "/" + file.getFileName()));
                    ContentDefinition definition = switch (kind) {
                        case "furniture" -> DefinitionParser.furniture(json);
                        case "blocks" -> DefinitionParser.block(json);
                        default -> DefinitionParser.item(json);
                    };
                    // One ID space per pack keeps packId:id unambiguous.
                    if (content.putIfAbsent(definition.id(), definition) != null) {
                        throw new FormzException("duplicate content ID \"" + definition.id() + "\"");
                    }
                    checkAssets(folder, definition, where, warnings);
                } catch (FormzException e) {
                    errors.add(where + ": " + e.getMessage());
                }
            }
        }
        return errors.size() > before ? null : new Pack(metadata, folder, List.copyOf(content.values()));
    }

    private void checkAssets(Path folder, ContentDefinition d, String where, List<String> warnings)
            throws FormzException {
        if (d.texture() != null) TextureInspector.inspect(SafePaths.resolve(folder, d.texture()));
        if (d.model() != null) {
            var mesh = ModelLoader.load(SafePaths.resolve(folder, d.model()), folder);
            mesh.warnings().forEach(w -> warnings.add(where + ": " + w));
        }
        if (d instanceof ContentDefinition.Furniture f && f.size().cells() > 1) {
            dev.formz.core.assets.ModelSlicer.check(SafePaths.resolve(folder, d.model()));
        }
    }
}
