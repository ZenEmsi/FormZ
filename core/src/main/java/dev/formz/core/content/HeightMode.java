package dev.formz.core.content;

/** The only two logical heights furniture and blocks may have. */
public enum HeightMode {
    FULL_BLOCK(1.0),
    HALF_BLOCK(0.5);

    private final double height;

    HeightMode(double height) {
        this.height = height;
    }

    public double height() {
        return height;
    }
}
