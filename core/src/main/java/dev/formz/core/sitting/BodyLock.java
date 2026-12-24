package dev.formz.core.sitting;

import dev.formz.core.content.BodyLockConfig;

/**
 * Camera limiting. Yaw follows Minecraft: degrees, unbounded, increasing when turning right.
 * The client applies this to mouse input; the server applies it again to what it receives.
 */
public final class BodyLock {
    private BodyLock() {}

    /** Wraps into [-180, 180). */
    public static double wrap(double degrees) {
        double d = degrees % 360;
        if (d >= 180) d -= 360;
        if (d < -180) d += 360;
        return d;
    }

    /**
     * Returns the permitted yaw closest to the requested one. Movement is measured from the previous
     * yaw, so pushing past a limit can never flip the camera to the opposite limit. The result is on
     * the same turn as {@code previousYaw}, which keeps interpolation free of 360 degree jumps.
     */
    public static double clampYaw(BodyLockConfig config, double seatYaw, double previousYaw, double requestedYaw) {
        double moved = previousYaw + wrap(requestedYaw - previousYaw);
        if (!config.enabled()) return moved;
        double left = config.leftLimit();
        double right = config.rightLimit();
        if (config.allowBackLook() && left >= 180 && right >= 180) return moved;
        if (!config.allowBackLook()) {
            left = Math.min(left, 179);
            right = Math.min(right, 179);
        }
        double previousOffset = wrap(previousYaw - seatYaw);
        double offset = previousOffset + wrap(requestedYaw - previousYaw);
        offset = Math.max(-left, Math.min(right, offset));
        return previousYaw + (offset - previousOffset);
    }

    public static double clampPitch(BodyLockConfig config, double pitch) {
        double limit = config.enabled() ? config.verticalLimit() : 90;
        return Math.max(-limit, Math.min(limit, pitch));
    }
}
