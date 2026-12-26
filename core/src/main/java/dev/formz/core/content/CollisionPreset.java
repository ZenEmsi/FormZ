package dev.formz.core.content;

import java.util.List;

/** The beginner friendly, block-local collision shapes exposed by the editor. */
public enum CollisionPreset {
    BOX,
    STAIR,
    SLAB,
    FULL_BLOCK;

    /** Position 1 is the lower shape, Position 2 the upper shape. */
    public List<Box> boxes(int position) {
        int p = position == 2 ? 2 : 1;
        return switch (this) {
            case BOX -> List.of(new Box(0, 0, 0, 1, 1, 1));
            case FULL_BLOCK -> List.of(new Box(0, 0, 0, 1, 1, 1));
            case SLAB -> p == 1
                    ? List.of(new Box(0, 0, 0, 1, .5, 1))
                    : List.of(new Box(0, .5, 0, 1, 1, 1));
            case STAIR -> p == 1
                    ? List.of(new Box(0, 0, 0, 1, .5, 1), new Box(0, .5, .5, 1, 1, 1))
                    : List.of(new Box(0, .5, 0, 1, 1, 1), new Box(0, 0, 0, 1, .5, .5));
        };
    }

    /** Scales a preset to whole-block units and offsets it to an integer block position. */
    public List<Box> boxes(int[] position,int[] size) {
        if(position.length!=3||size.length!=3)throw new IllegalArgumentException("Position and size need three axes.");
        return boxes(1).stream().map(b->new Box(
                position[0]+b.minX()*size[0],position[1]+b.minY()*size[1],position[2]+b.minZ()*size[2],
                position[0]+b.maxX()*size[0],position[1]+b.maxY()*size[1],position[2]+b.maxZ()*size[2])).toList();
    }

    public static CollisionPreset parse(String value) {
        try { return value == null ? null : valueOf(value); }
        catch (IllegalArgumentException ignored) { return null; }
    }
}
