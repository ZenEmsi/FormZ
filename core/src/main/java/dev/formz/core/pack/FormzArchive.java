package dev.formz.core.pack;

import dev.formz.core.FormzException;
import dev.formz.core.io.Json;
import dev.formz.core.io.SafePaths;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/** The .formz format: a ZIP with pack.json at its root. */
public final class FormzArchive {
    private static final int MAX_ENTRIES = 4096;
    private static final long MAX_FILE = 32L * 1024 * 1024;
    private static final long MAX_TOTAL = 256L * 1024 * 1024;

    private FormzArchive() {}

    public static void export(Path packFolder, Path target) throws FormzException {
        if (!Files.isRegularFile(packFolder.resolve("pack.json"))) throw new FormzException("pack.json is missing");
        if (target.toAbsolutePath().normalize().startsWith(packFolder.toAbsolutePath().normalize())) {
            throw new FormzException("Export the archive outside the pack folder");
        }
        try {
            List<Path> files;
            try (Stream<Path> walk = Files.walk(packFolder)) {
                // Links are left out so an export can never pick up files from elsewhere.
                files = walk.filter(p -> !Files.isSymbolicLink(p) && Files.isRegularFile(p)).sorted().toList();
            }
            try (OutputStream out = Files.newOutputStream(target); ZipOutputStream zip = new ZipOutputStream(out)) {
                for (Path file : files) {
                    ZipEntry entry = new ZipEntry(packFolder.relativize(file).toString().replace('\\', '/'));
                    entry.setTime(0);
                    zip.putNextEntry(entry);
                    Files.copy(file, zip);
                    zip.closeEntry();
                }
            }
        } catch (IOException e) {
            throw new FormzException("Export failed: " + e.getMessage(), e);
        }
    }

    /** Extracts into a new folder named after the pack ID. Never overwrites an installed pack. */
    public static Path install(Path archive, Path packDirectory) throws FormzException {
        Path staging = null;
        try {
            Files.createDirectories(packDirectory);
            // The dot prefix keeps a half-written pack invisible to the loader.
            staging = Files.createTempDirectory(packDirectory, ".import-");
            extract(archive, staging);
            Path metadata = staging.resolve("pack.json");
            if (!Files.isRegularFile(metadata)) throw new FormzException("Archive has no pack.json at its root");
            String id = PackMetadata.parse(Json.readObject(metadata)).id();
            Path target = packDirectory.resolve(id);
            if (Files.exists(target)) throw new FormzException("A pack folder named \"" + id + "\" already exists");
            Files.move(staging, target, StandardCopyOption.ATOMIC_MOVE);
            staging = null;
            return target;
        } catch (IOException e) {
            throw new FormzException("Import failed: " + e.getMessage(), e);
        } finally {
            if (staging != null) deleteTree(staging);
        }
    }

    private static void extract(Path archive, Path destination) throws IOException, FormzException {
        Set<String> seen = new HashSet<>();
        long total = 0;
        int entries = 0;
        byte[] buffer = new byte[16384];
        try (InputStream in = Files.newInputStream(archive); ZipInputStream zip = new ZipInputStream(in)) {
            for (ZipEntry entry; (entry = zip.getNextEntry()) != null; ) {
                if (++entries > MAX_ENTRIES) throw new FormzException("Archive has too many entries");
                String name = entry.getName();
                Path target = SafePaths.resolve(destination,
                        entry.isDirectory() ? name.substring(0, name.length() - 1) : name);
                if (entry.isDirectory()) {
                    Files.createDirectories(target);
                    continue;
                }
                if (!seen.add(name.toLowerCase(Locale.ROOT))) {
                    throw new FormzException("Archive contains the same file twice: " + name);
                }
                Files.createDirectories(target.getParent());
                long size = 0;
                try (OutputStream out = Files.newOutputStream(target)) {
                    for (int n; (n = zip.read(buffer)) > 0; ) {
                        // Count real bytes: the sizes declared in a ZIP can lie.
                        size += n;
                        total += n;
                        if (size > MAX_FILE || total > MAX_TOTAL) throw new FormzException("Archive is too large");
                        out.write(buffer, 0, n);
                    }
                }
            }
        }
    }

    private static void deleteTree(Path root) {
        try {
            Files.walkFileTree(root, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                    Files.delete(file);
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult postVisitDirectory(Path dir, IOException error) throws IOException {
                    Files.delete(dir);
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException ignored) {
            // A leftover staging folder is hidden and harmless.
        }
    }
}
