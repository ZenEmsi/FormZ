package dev.formz.core.model;

/** Minimal immutable row-major affine transform. */
public final class Matrix {
    private final double[] m;

    private Matrix(double[] m) {
        this.m = m;
    }

    public static Matrix identity() {
        return scale(1, 1, 1);
    }

    public static Matrix scale(double x, double y, double z) {
        return new Matrix(new double[]{x, 0, 0, 0, 0, y, 0, 0, 0, 0, z, 0, 0, 0, 0, 1});
    }

    public static Matrix translate(double x, double y, double z) {
        return new Matrix(new double[]{1, 0, 0, x, 0, 1, 0, y, 0, 0, 1, z, 0, 0, 0, 1});
    }

    /** Right-handed rotation; axis 0 = x, 1 = y, 2 = z. */
    public static Matrix rotate(int axis, double degrees) {
        double c = Math.cos(Math.toRadians(degrees));
        double s = Math.sin(Math.toRadians(degrees));
        return switch (axis) {
            case 0 -> new Matrix(new double[]{1, 0, 0, 0, 0, c, -s, 0, 0, s, c, 0, 0, 0, 0, 1});
            case 1 -> new Matrix(new double[]{c, 0, s, 0, 0, 1, 0, 0, -s, 0, c, 0, 0, 0, 0, 1});
            default -> new Matrix(new double[]{c, -s, 0, 0, s, c, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1});
        };
    }

    /** Unit quaternion, as used by glTF. */
    public static Matrix quaternion(double x, double y, double z, double w) {
        return new Matrix(new double[]{
                1 - 2 * (y * y + z * z), 2 * (x * y - z * w), 2 * (x * z + y * w), 0,
                2 * (x * y + z * w), 1 - 2 * (x * x + z * z), 2 * (y * z - x * w), 0,
                2 * (x * z - y * w), 2 * (y * z + x * w), 1 - 2 * (x * x + y * y), 0,
                0, 0, 0, 1});
    }

    /** glTF stores matrices column by column. */
    public static Matrix columnMajor(double[] c) {
        double[] r = new double[16];
        for (int i = 0; i < 16; i++) r[i] = c[(i % 4) * 4 + i / 4];
        return new Matrix(r);
    }

    /** Returns this * other, so {@code other} is applied to points first. */
    public Matrix times(Matrix other) {
        double[] r = new double[16];
        for (int row = 0; row < 4; row++) {
            for (int col = 0; col < 4; col++) {
                for (int k = 0; k < 4; k++) r[row * 4 + col] += m[row * 4 + k] * other.m[k * 4 + col];
            }
        }
        return new Matrix(r);
    }

    public Mesh.Vertex apply(Mesh.Vertex p) {
        return new Mesh.Vertex(
                m[0] * p.x() + m[1] * p.y() + m[2] * p.z() + m[3],
                m[4] * p.x() + m[5] * p.y() + m[6] * p.z() + m[7],
                m[8] * p.x() + m[9] * p.y() + m[10] * p.z() + m[11],
                p.u(), p.v());
    }

    /** True if this mirrors geometry, which reverses triangle winding. */
    public boolean mirrors() {
        return m[0] * (m[5] * m[10] - m[6] * m[9]) - m[1] * (m[4] * m[10] - m[6] * m[8])
                + m[2] * (m[4] * m[9] - m[5] * m[8]) < 0;
    }
}
