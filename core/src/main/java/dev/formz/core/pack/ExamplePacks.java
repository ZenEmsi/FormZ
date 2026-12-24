package dev.formz.core.pack;

import dev.formz.core.FormzException;
import dev.formz.core.io.Json;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/** Installs the bundled example packs once, without touching packs the player already has. */
public final class ExamplePacks {
    public static final List<String> IDS = List.of("modern_furniture", "fantasy_items", "decoration_blocks");

    /** Opens the bundled archive for a pack ID, or returns null if it is not there. */
    public interface Source {
        InputStream open(String id) throws IOException;
    }

    private ExamplePacks() {}

    /**
     * Returns the IDs installed by this call. The marker file is written once every example has been
     * handled, so examples the player deletes later stay deleted.
     */
    public static List<String> installOnce(Source source, Path packDirectory, Path marker) throws FormzException {
        List<String> installed = new ArrayList<>();
        if (Files.exists(marker)) return installed;
        try {
            Set<String> present = presentIds(packDirectory);
            for (String id : IDS) {
                if (present.contains(id) || Files.exists(packDirectory.resolve(id))) continue;
                Path archive = Files.createTempFile("formz-example-", ".formz");
                try (InputStream in = source.open(id)) {
                    if (in == null) throw new FormzException("Bundled example is missing: " + id);
                    Files.copy(in, archive, StandardCopyOption.REPLACE_EXISTING);
                    FormzArchive.install(archive, packDirectory);
                    installed.add(id);
                } finally {
                    Files.deleteIfExists(archive);
                }
            }
            Files.writeString(marker, "Example packs were installed. Delete this file to restore missing ones.\n");
            return installed;
        } catch (IOException e) {
            throw new FormzException("Cannot install the example packs: " + e.getMessage(), e);
        }
    }

    /** A second copy under another folder name would make the loader reject both. */
    private static Set<String> presentIds(Path packDirectory) throws IOException {
        Set<String> ids = new HashSet<>();
        if (!Files.isDirectory(packDirectory)) return ids;
        try (Stream<Path> folders = Files.list(packDirectory)) {
            for (Path folder : folders.filter(Files::isDirectory).toList()) {
                if (folder.getFileName().toString().startsWith(".")) continue;
                Path metadata = folder.resolve("pack.json");
                if (!Files.isRegularFile(metadata)) continue;
                try {
                    ids.add(PackMetadata.parse(Json.readObject(metadata)).id());
                } catch (FormzException ignored) {
                    // The loader reports broken packs itself.
                }
            }
        }
        return ids;
    }
}
