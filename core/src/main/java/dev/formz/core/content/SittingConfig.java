package dev.formz.core.content;

import java.util.List;

/** Seat positions are block-local; rotation is a yaw offset from the furniture's facing. */
public record SittingConfig(boolean enabled, List<Position> positions, double rotation, List<SeatPoint> points) {
    public record Position(double x, double y, double z) {}
    public record SeatPoint(String id, String name, Position position, Box interactionBox,
                            double rotation, double range, boolean enabled, int occupancyLimit,
                            int priority, boolean defaultSeat, Boolean lockBody) {
        public SeatPoint(String id, String name, Position position, Box interactionBox,
                         double rotation, double range, boolean enabled, int occupancyLimit,
                         int priority, boolean defaultSeat) {
            this(id,name,position,interactionBox,rotation,range,enabled,occupancyLimit,priority,defaultSeat,null);
        }
    }

    public SittingConfig(boolean enabled, List<Position> positions, double rotation) {
        this(enabled, positions, rotation, java.util.stream.IntStream.range(0, positions.size())
                .mapToObj(i -> {
                    Position p = positions.get(i);
                    return new SeatPoint("seat_" + i, "Seat " + (i + 1), p,
                            new Box(p.x()-.25,p.y()-.25,p.z()-.25,p.x()+.25,p.y()+.25,p.z()+.25),
                            rotation, 3, true, 1, -i, i == 0,null);
                }).toList());
    }

    public static final SittingConfig DISABLED = new SittingConfig(false, List.of(), 0);

    public SittingConfig {
        positions = List.copyOf(positions);
        points = List.copyOf(points);
    }

    public int maxOccupants() {
        return enabled ? positions.size() : 0;
    }
}
