package dev.formz.core.content;

import java.util.List;

/** Seat positions are block-local; rotation is a yaw offset from the furniture's facing. */
public record SittingConfig(boolean enabled, List<Position> positions, double rotation) {
    public record Position(double x, double y, double z) {}

    public static final SittingConfig DISABLED = new SittingConfig(false, List.of(), 0);

    public SittingConfig {
        positions = List.copyOf(positions);
    }

    public int maxOccupants() {
        return enabled ? positions.size() : 0;
    }
}
