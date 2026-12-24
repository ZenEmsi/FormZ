package dev.formz.core.content;

/**
 * How many blocks a piece of furniture covers. Cells are numbered x first, then y, then z; cell 0 is
 * the block the player places. Coordinates are those of a north-facing model.
 */
public record Size(int width, int height, int depth) {
    public static final int MAX_SIDE = 6;
    public static final int MAX_CELLS = 36;
    public static final Size ONE = new Size(1, 1, 1);

    public int cells() {
        return width * height * depth;
    }

    public int x(int cell) { return cell % width; }
    public int y(int cell) { return cell / width % height; }
    public int z(int cell) { return cell / (width * height); }

    /** World offset {x, y, z} of a cell from cell 0, after clockwise quarter turns. */
    public int[] offset(int cell, int quarterTurns) {
        int x = x(cell), z = z(cell);
        return switch (Math.floorMod(quarterTurns, 4)) {
            case 1 -> new int[]{-z, y(cell), x};
            case 2 -> new int[]{-x, y(cell), -z};
            case 3 -> new int[]{z, y(cell), -x};
            default -> new int[]{x, y(cell), z};
        };
    }
}
