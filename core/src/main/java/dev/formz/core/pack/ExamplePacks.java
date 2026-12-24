package dev.formz.core.pack;

import dev.formz.core.FormzException;
import dev.formz.core.io.Json;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Installs the bundled example packs once, without touching packs the player already has. An older
 * copy of an example is replaced by a newer one, and the old folder is kept beside it.
 */
public final class ExamplePacks {
    public static final List<String> IDS = List.of("modern_furniture", "fantasy_items", "decoration_blocks");

    /** Opens the bundled archive for a pack ID, or returns null if it is not there. */
    public interface Source {
        InputStream open(String id) throws IOException;
    }

    private ExamplePacks() {}

    /**
     * Returns the IDs installed or upgraded by this call. The marker file is written once every example
     * has been handled, so examples the player deletes later stay deleted.
     */
    public static List<String> installOnce(Source source, Path packDirectory, Path marker) throws FormzException {
        List<String> installed = new ArrayList<>();
        boolean first = !Files.exists(marker);
        try {
            Set<String> present = presentIds(packDirectory);
            for (String id : IDS) {
                Path existing = packDirectory.resolve(id);
                boolean upgradable = Files.isRegularFile(existing.resolve("pack.json"));
                if (!upgradable && (!first || present.contains(id) || Files.exists(existing))) continue;
                Path archive = Files.createTempFile("formz-example-", ".formz");
                try (InputStream in = source.open(id)) {
                    if (in == null) throw new FormzException("Bundled example is missing: " + id);
                    Files.copy(in, archive, StandardCopyOption.REPLACE_EXISTING);
                    if (!upgradable) {
                        FormzArchive.install(archive, packDirectory);
                        installed.add(id);
                    } else if (upgrade(archive, packDirectory, id)) {
                        installed.add(id);
                    }
                } finally {
                    Files.deleteIfExists(archive);
                }
            }
            if (first) Files.writeString(marker, "Example packs were installed. Delete this file to restore missing ones.\n");
            return installed;
        } catch (IOException e) {
            throw new FormzException("Cannot install the example packs: " + e.getMessage(), e);
        }
    }

    /** Returns false if the installed copy is as new as the bundled one, or is not ours to replace. */
    private static boolean upgrade(Path archive, Path packDirectory, String id) throws IOException, FormzException {
        // Unpack into a hidden folder first, so a failure leaves the installed pack alone.
        Path staging = Files.createTempDirectory(packDirectory, ".upgrade-");
        try {
            Path fresh = FormzArchive.install(archive, staging);
            Path existing = packDirectory.resolve(id);
            PackMetadata old;
            try {
                old = PackMetadata.parse(Json.readObject(existing.resolve("pack.json")));
            } catch (FormzException e) {
                return false;
            }
            PackMetadata bundled = PackMetadata.parse(Json.readObject(fresh.resolve("pack.json")));
            if (!old.id().equals(id) || !old.author().equals(bundled.author())
                    || old.version().compareTo(bundled.version()) >= 0) return false;
            Path backup = packDirectory.resolve(".backup-" + id + "-" + old.version());
            if (Files.exists(backup)) return false;
            Files.move(existing, backup);
            Files.move(fresh, existing);
            return true;
        } finally {
            try (Stream<Path> walk = Files.walk(staging)) {
                for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) Files.delete(p);
            }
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
