package backpressure.rules;

import java.util.OptionalInt;

/**
 * When one metric flags (FR-3). A new method flags when its value is above {@code threshold}. A modified method flags
 * when it rose by at least {@code deadBand} and its new value is at least {@code floor}. Decreases never flag.
 */
public record Rule(int threshold, int deadBand, int floor) {
    /** The default floor is half the threshold, rounded up. */
    public static Rule withDefaultFloor(int threshold, int deadBand) {
        return new Rule(threshold, deadBand, (threshold + 1) / 2);
    }

    /** @param before the value in the paired base method; empty for a new method */
    public boolean fires(OptionalInt before, int after) {
        if (before.isEmpty()) return after > threshold;
        return after - before.getAsInt() >= deadBand && after >= floor;
    }

    /** The rule column: {@code >15} for a new method, {@code +5,>=8} (rise, floor) for a modified one. */
    public String describe(OptionalInt before) {
        return before.isEmpty() ? ">" + threshold : "+" + deadBand + ",>=" + floor;
    }
}
