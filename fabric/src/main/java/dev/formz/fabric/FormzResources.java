package dev.formz.fabric;

import java.nio.file.Path;

/** Where the generated assets are, for the client to load. */
public final class FormzResources {
    private static volatile Path directory;

    private FormzResources() {}

    static void set(Path path) {
        directory = path;
    }

    /** Null until assets have been generated. */
    public static Path directory() {
        return directory;
    }
}
