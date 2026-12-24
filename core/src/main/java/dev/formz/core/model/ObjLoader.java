package dev.formz.core.model;

import dev.formz.core.FormzException;

import java.util.ArrayList;
import java.util.List;

/** Wavefront OBJ geometry and UVs. One OBJ unit is one block; .mtl files are ignored. */
final class ObjLoader {
    private ObjLoader() {}

    static Mesh load(String text) throws FormzException {
        List<double[]> positions = new ArrayList<>();
        List<double[]> uvs = new ArrayList<>();
        List<Mesh.Triangle> out = new ArrayList<>();
        String material = "";
        int lineNumber = 0;
        for (String raw : (Iterable<String>) text.lines()::iterator) {
            lineNumber++;
            String[] p = raw.strip().split("\\s+");
            try {
                switch (p[0]) {
                    case "v" -> positions.add(new double[]{finite(p[1]), finite(p[2]), finite(p[3])});
                    case "vt" -> uvs.add(new double[]{finite(p[1]), finite(p[2])});
                    case "usemtl" -> material = p[1];
                    case "f" -> {
                        if (p.length < 4) throw new FormzException("OBJ line " + lineNumber + ": face needs 3 points");
                        Mesh.Vertex[] v = new Mesh.Vertex[p.length - 1];
                        for (int i = 1; i < p.length; i++) {
                            String[] ref = p[i].split("/");
                            double[] pos = positions.get(index(ref[0], positions.size()));
                            double[] uv = ref.length > 1 && !ref[1].isEmpty()
                                    ? uvs.get(index(ref[1], uvs.size())) : new double[]{0, 1};
                            // OBJ puts v = 0 at the bottom of the image.
                            v[i - 1] = new Mesh.Vertex(pos[0], pos[1], pos[2], uv[0], 1 - uv[1]);
                        }
                        for (int i = 1; i + 1 < v.length; i++) {
                            out.add(new Mesh.Triangle(v[0], v[i], v[i + 1], material));
                        }
                        if (out.size() > ModelLoader.MAX_TRIANGLES) throw new FormzException("Model has too many faces");
                    }
                    default -> { }
                }
            } catch (IndexOutOfBoundsException | NumberFormatException e) {
                throw new FormzException("OBJ line " + lineNumber + " is invalid: " + raw, e);
            }
        }
        return new Mesh(out, List.of());
    }

    private static double finite(String s) {
        double value = Double.parseDouble(s);
        if (!Double.isFinite(value)) throw new NumberFormatException(s);
        return value;
    }

    private static int index(String s, int size) {
        int i = Integer.parseInt(s);
        return i < 0 ? size + i : i - 1;
    }
}
