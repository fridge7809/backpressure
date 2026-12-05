package app;

/** Integer-cent rounding. */
final class Money {
    private Money() {}

    /** numerator / denominator rounded to the nearest integer, halves away from zero; both non-negative. */
    static long halfUp(long numerator, long denominator) {
        return (2 * numerator + denominator) / (2 * denominator);
    }
}
