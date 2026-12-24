package dev.formz.core.sitting;

import dev.formz.core.content.SittingConfig;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

/** Selects an available seat without changing any existing rider's assignment. */
public final class SeatSelector {
    private SeatSelector() {}
    public static int select(List<SittingConfig.SeatPoint> points, int clicked,
                             Map<Integer, Integer> occupants, java.util.function.IntPredicate inRange) {
        return IntStream.range(0, points.size()).boxed()
                .filter(i -> points.get(i).enabled() && inRange.test(i)
                        && occupants.getOrDefault(i, 0) < points.get(i).occupancyLimit())
                .min(Comparator.<Integer>comparingInt(i -> i == clicked ? 0 : 1)
                        .thenComparingInt(i -> points.get(i).defaultSeat() ? 0 : 1)
                        .thenComparing(Comparator.<Integer>comparingInt(i -> points.get(i).priority()).reversed())
                        .thenComparingInt(i -> i))
                .orElse(-1);
    }
}
