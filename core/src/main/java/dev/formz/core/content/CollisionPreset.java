package dev.formz.core.content;

import java.util.List;

/** The beginner friendly, block-local collision shapes exposed by the editor. */
public enum CollisionPreset {
    STAIR,
    SLAB,
    FULL_BLOCK;

    /** Position 1 is the lower shape, Position 2 the upper shape. */
    public List<Box> boxes(int position) {
        int p = position == 2 ? 2 : 1;
        return switch (this) {
            case FULL_BLOCK -> List.of(new Box(0, 0, 0, 1, 1, 1));
            case SLAB -> p == 1
                    ? List.of(new Box(0, 0, 0, 1, .5, 1))
                    : List.of(new Box(0, .5, 0, 1, 1, 1));
            case STAIR -> p == 1
                    ? List.of(new Box(0, 0, 0, 1, .5, 1), new Box(0, .5, .5, 1, 1, 1))
                    : List.of(new Box(0, .5, 0, 1, 1, 1), new Box(0, 0, 0, 1, .5, .5));
        };
    }

    public static CollisionPreset parse(String value) {
        try { return value == null ? null : valueOf(value); }
        catch (IllegalArgumentException ignored) { return null; }
    }
}
