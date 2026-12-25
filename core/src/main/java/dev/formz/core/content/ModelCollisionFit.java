package dev.formz.core.content;

import dev.formz.core.FormzException;

/** Fits a collision box to the model exactly where it is drawn, without changing the structure. */
public final class ModelCollisionFit {
    /** {@code clipped} means the model reaches too far sideways for the box to cover all of it. */
    public record Result(Box collision, boolean clipped) {}

    private ModelCollisionFit() {}

    public static Result fit(double[] bounds, StructureSize size, HeightMode height) throws FormzException {
        if (bounds == null || bounds.length != 6) throw new FormzException("Model bounds must contain six coordinates");
        for (double value : bounds) if (!Double.isFinite(value)) throw new FormzException("Model bounds must be finite");
        for (int axis = 0; axis < 3; axis++) {
            if (bounds[axis] >= bounds[axis + 3]) throw new FormzException("Model bounds must have positive size");
        }

        double side = StructureSize.OVERHANG;
        double[] low = {-side, 0, -side};
        double[] high = {size.width() + side, size.height() * height.height(), size.depth() + side};
        double[] box = new double[6];
        boolean clipped = false;
        for (int axis = 0; axis < 3; axis++) {
            box[axis] = Math.max(low[axis], Math.min(high[axis], bounds[axis]));
            box[axis + 3] = Math.max(low[axis], Math.min(high[axis], bounds[axis + 3]));
            if (box[axis] >= box[axis + 3]) throw new FormzException("Model bounds do not overlap the content dimensions");
            if (axis != 1 && (bounds[axis] < low[axis] - 1e-7 || bounds[axis + 3] > high[axis] + 1e-7)) clipped = true;
        }
        return new Result(new Box(box[0], box[1], box[2], box[3], box[4], box[5]), clipped);
    }
}
