package app;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Integer-cent rounding. */
final class Money {
    private Money() {}

    /** numerator / denominator rounded to the nearest integer, halves to the even neighbour. */
    static long halfEven(long numerator, long denominator) {
        return BigDecimal.valueOf(numerator)
                .divide(BigDecimal.valueOf(denominator), 0, RoundingMode.HALF_EVEN)
                .longValueExact();
    }
}
