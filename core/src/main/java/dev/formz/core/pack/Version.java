package dev.formz.core.pack;

import dev.formz.core.FormzException;

/** Numeric major.minor.patch version. */
public record Version(int major, int minor, int patch) implements Comparable<Version> {
    public static Version parse(String text) throws FormzException {
        if (!text.matches("\\d{1,6}(\\.\\d{1,6}){0,2}")) throw new FormzException("Invalid version: " + text);
        String[] p = text.split("\\.");
        return new Version(Integer.parseInt(p[0]), p.length > 1 ? Integer.parseInt(p[1]) : 0,
                p.length > 2 ? Integer.parseInt(p[2]) : 0);
    }

    @Override
    public int compareTo(Version o) {
        if (major != o.major) return Integer.compare(major, o.major);
        if (minor != o.minor) return Integer.compare(minor, o.minor);
        return Integer.compare(patch, o.patch);
    }

    @Override
    public String toString() {
        return major + "." + minor + "." + patch;
    }
}
