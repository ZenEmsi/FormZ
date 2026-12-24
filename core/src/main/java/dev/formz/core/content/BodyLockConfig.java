package dev.formz.core.content;

/** Look limits in degrees, measured from the seat's forward direction. */
public record BodyLockConfig(boolean enabled, double leftLimit, double rightLimit, double verticalLimit,
                             boolean lockBody, boolean allowHeadRotation, boolean smoothCamera,
                             boolean allowBackLook) {
    public static final BodyLockConfig DEFAULT = new BodyLockConfig(true, 90, 90, 45, true, true, true, false);
}
