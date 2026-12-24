package dev.formz.core.model;

import java.util.List;

/**
 * Internal model representation: triangles in block units (1.0 = one block), y up.
 * UVs are 0..1 with v = 0 at the top of the image.
 */
public record Mesh(List<Triangle> triangles, List<String> warnings) {
    public record Vertex(double x, double y, double z, double u, double v) {}

    public record Triangle(Vertex a, Vertex b, Vertex c, String material) {}

    public Mesh {
        triangles = List.copyOf(triangles);
        warnings = List.copyOf(warnings);
    }

    /** Returns {minX, minY, minZ, maxX, maxY, maxZ}. */
    public double[] bounds() {
        double[] b = {Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE,
                -Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
        for (Triangle t : triangles) {
            for (Vertex p : List.of(t.a(), t.b(), t.c())) {
                double[] c = {p.x(), p.y(), p.z()};
                for (int i = 0; i < 3; i++) {
                    b[i] = Math.min(b[i], c[i]);
                    b[i + 3] = Math.max(b[i + 3], c[i]);
                }
            }
        }
        return b;
    }
}
