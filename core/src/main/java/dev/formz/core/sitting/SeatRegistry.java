package dev.formz.core.sitting;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.UUID;

/** Server-side seat occupancy. Call from the server thread only. */
public final class SeatRegistry {
    public record FurniturePos(String dimension, int x, int y, int z) {}

    public record Seat(FurniturePos furniture, int index) {}

    private final Map<Seat, UUID> bySeat = new HashMap<>();
    private final Map<UUID, Seat> byPlayer = new HashMap<>();

    /** Takes the lowest free seat, or returns empty if the player is already seated or none is free. */
    public OptionalInt sit(UUID player, FurniturePos furniture, int seatCount) {
        if (byPlayer.containsKey(player)) return OptionalInt.empty();
        for (int i = 0; i < seatCount; i++) {
            Seat seat = new Seat(furniture, i);
            if (bySeat.putIfAbsent(seat, player) == null) {
                byPlayer.put(player, seat);
                return OptionalInt.of(i);
            }
        }
        return OptionalInt.empty();
    }

    /** Use for standing up, disconnecting and dying. */
    public boolean release(UUID player) {
        Seat seat = byPlayer.remove(player);
        if (seat == null) return false;
        bySeat.remove(seat);
        return true;
    }

    /** Use when furniture is destroyed. Returns the players that must be stood up. */
    public List<UUID> releaseFurniture(FurniturePos furniture) {
        List<UUID> players = new ArrayList<>();
        for (var entry : byPlayer.entrySet()) {
            if (entry.getValue().furniture().equals(furniture)) players.add(entry.getKey());
        }
        players.forEach(this::release);
        return players;
    }

    public Seat seatOf(UUID player) {
        return byPlayer.get(player);
    }
}
