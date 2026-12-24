package dev.formz.core.content;

import java.util.List;
import java.util.Set;

/**
 * Seat positions are relative to cell 0; rotation is a yaw offset from the furniture's facing.
 * A disabled seat is never sat on: clicking next to it uses the first free enabled seat.
 */
public record SittingConfig(boolean enabled, List<Position> positions, Set<Integer> disabled, double rotation) {
    public record Position(double x, double y, double z) {}

    public static final SittingConfig DISABLED = new SittingConfig(false, List.of(), Set.of(), 0);

    public SittingConfig {
        positions = List.copyOf(positions);
        disabled = Set.copyOf(disabled);
    }

    public int maxOccupants() {
        return enabled ? positions.size() - disabled.size() : 0;
    }

    /**
     * The seat for a click at this point: the nearest one if it is enabled and free, otherwise the first
     * enabled free seat. Returns -1 if there is none.
     */
    public int seatFor(double x, double y, double z, Set<Integer> taken) {
        if (!enabled) return -1;
        int nearest = -1;
        double best = Double.MAX_VALUE;
        for (int i = 0; i < positions.size(); i++) {
            Position p = positions.get(i);
            double d = (p.x() - x) * (p.x() - x) + (p.y() - y) * (p.y() - y) + (p.z() - z) * (p.z() - z);
            if (d < best) {
                best = d;
                nearest = i;
            }
        }
        if (nearest >= 0 && !disabled.contains(nearest) && !taken.contains(nearest)) return nearest;
        for (int i = 0; i < positions.size(); i++) {
            if (!disabled.contains(i) && !taken.contains(i)) return i;
        }
        return -1;
    }
}
