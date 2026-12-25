package dev.formz.core.content;

import dev.formz.core.FormzException;

/** Fits a collision box to model bounds while expanding only the horizontal structure footprint. */
public final class ModelCollisionFit {
    public record Result(StructureSize size, Box collision) {}

    private ModelCollisionFit() {}

    public static Result fit(double[] bounds, StructureSize current, HeightMode height) throws FormzException {
        if (bounds == null || bounds.length != 6) throw new FormzException("Model bounds must contain six coordinates");
        for (double value : bounds) if (!Double.isFinite(value)) throw new FormzException("Model bounds must be finite");
        for (int axis = 0; axis < 3; axis++) {
            if (bounds[axis] >= bounds[axis + 3]) throw new FormzException("Model bounds must have positive size");
        }

        double[] min = new double[3], max = new double[3];
        int[] dimensions = {current.width(), current.height(), current.depth()};
        for (int axis = 0; axis < 3; axis++) {
            double shift = bounds[axis] < -1e-7 ? -bounds[axis] : 0;
            min[axis] = bounds[axis] + shift;
            max[axis] = bounds[axis + 3] + shift;
            if (axis != 1) {
                int inferred = Math.max(1, Math.min(6, (int) Math.ceil(max[axis] - 1e-7)));
                dimensions[axis] = Math.max(dimensions[axis], inferred);
            }
        }

        double[] limits = {dimensions[0], dimensions[1] * height.height(), dimensions[2]};
        double[] box = new double[6];
        for (int axis = 0; axis < 3; axis++) {
            box[axis] = Math.max(0, Math.min(limits[axis], min[axis]));
            box[axis + 3] = Math.max(0, Math.min(limits[axis], max[axis]));
            if (box[axis] >= box[axis + 3]) throw new FormzException("Model bounds do not overlap the content dimensions");
        }
        return new Result(new StructureSize(dimensions[0], current.height(), dimensions[2]),
                new Box(box[0], box[1], box[2], box[3], box[4], box[5]));
    }
}
