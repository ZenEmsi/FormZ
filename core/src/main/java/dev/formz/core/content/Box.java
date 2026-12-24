package dev.formz.core.content;

/** Axis-aligned box in block units, facing north before placement rotation. */
public record Box(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
    public static Box footprint(HeightMode mode) {
        return new Box(0, 0, 0, 1, mode.height(), 1);
    }

    /** Rotates clockwise (seen from above) around the block centre in 90 degree steps. */
    public Box rotate(int quarterTurns) {
        Box box = this;
        for (int i = 0; i < Math.floorMod(quarterTurns, 4); i++) {
            box = new Box(1 - box.maxZ, box.minY, box.minX, 1 - box.minZ, box.maxY, box.maxX);
        }
        return box;
    }
}
