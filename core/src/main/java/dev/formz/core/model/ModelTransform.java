package dev.formz.core.model;

import java.util.ArrayList;
import java.util.List;

/** Editor transform: scale, then rotate x, y, z around the pivot, then offset. */
public record ModelTransform(double[] scale, double[] rotation, double[] offset, double[] pivot) {
    public Mesh apply(Mesh mesh) {
        Matrix m = Matrix.translate(offset[0] + pivot[0], offset[1] + pivot[1], offset[2] + pivot[2])
                .times(Matrix.rotate(2, rotation[2]))
                .times(Matrix.rotate(1, rotation[1]))
                .times(Matrix.rotate(0, rotation[0]))
                .times(Matrix.scale(scale[0], scale[1], scale[2]))
                .times(Matrix.translate(-pivot[0], -pivot[1], -pivot[2]));
        List<Mesh.Triangle> out = new ArrayList<>(mesh.triangles().size());
        for (Mesh.Triangle t : mesh.triangles()) {
            Mesh.Vertex a = m.apply(t.a());
            Mesh.Vertex b = m.apply(t.b());
            Mesh.Vertex c = m.apply(t.c());
            out.add(m.mirrors() ? new Mesh.Triangle(a, c, b, t.material()) : new Mesh.Triangle(a, b, c, t.material()));
        }
        return new Mesh(out, mesh.warnings());
    }
}
