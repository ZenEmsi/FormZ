package dev.formz.core.content;

/** Axis-aligned box in block units, facing north before placement rotation. */
public record Box(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
    public static Box footprint(HeightMode mode) {
        return new Box(0, 0, 0, 1, mode.height(), 1);
    }

    /** The part of this box inside one cell, in that cell's own coordinates, or null. */
    public Box cell(int x, int y, int z) {
        double x0 = Math.max(minX - x, 0), y0 = Math.max(minY - y, 0), z0 = Math.max(minZ - z, 0);
        double x1 = Math.min(maxX - x, 1), y1 = Math.min(maxY - y, 1), z1 = Math.min(maxZ - z, 1);
        return x0 < x1 && y0 < y1 && z0 < z1 ? new Box(x0, y0, z0, x1, y1, z1) : null;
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
