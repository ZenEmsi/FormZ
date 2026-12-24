package dev.formz.core.io;

import dev.formz.core.FormzException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Resolves untrusted relative paths without ever leaving the given root. */
public final class SafePaths {
    private SafePaths() {}

    public static Path resolve(Path root, String relative) throws FormzException {
        if (relative == null || relative.isBlank()) {
            throw new FormzException("Empty path");
        }
        // Backslashes and colons behave differently per OS, so they are refused everywhere.
        if (relative.indexOf('\\') >= 0 || relative.indexOf(':') >= 0 || relative.indexOf('\0') >= 0
                || relative.startsWith("/")) {
            throw new FormzException("Unsafe path: " + relative);
        }
        for (String part : relative.split("/")) {
            if (part.equals("..") || part.equals(".")) {
                throw new FormzException("Unsafe path: " + relative);
            }
        }
        Path base = root.toAbsolutePath().normalize();
        Path result = base.resolve(relative).normalize();
        if (!result.startsWith(base)) {
            throw new FormzException("Path leaves the pack: " + relative);
        }
        try {
            // A symbolic link inside a pack must not point outside it.
            if (Files.exists(base)) {
                Path realBase = base.toRealPath();
                Path existing = result;
                while (!Files.exists(existing, java.nio.file.LinkOption.NOFOLLOW_LINKS) && !existing.equals(base))
                    existing = existing.getParent();
                if (!existing.toRealPath().startsWith(realBase))
                    throw new FormzException("Link leaves the pack: " + relative);
            }
        } catch (IOException e) {
            throw new FormzException("Cannot read path: " + relative, e);
        }
        return result;
    }
}
