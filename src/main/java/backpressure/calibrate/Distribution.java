package backpressure.calibrate;

import java.util.List;

/**
 * The sorted values of one metric. Percentiles use the nearest-rank method: the p-th percentile is the sample at
 * 1-based rank ceil(p/100 * n), so it is always an observed value.
 */
public record Distribution(int[] sorted) {
    public static Distribution of(List<Integer> samples) {
        return new Distribution(samples.stream().mapToInt(Integer::intValue).sorted().toArray());
    }

    public int n() {
        return sorted.length;
    }

    /** @param p in 1..100; requires n > 0 */
    public int percentile(int p) {
        int rank = (int) Math.ceil(p / 100.0 * sorted.length);
        return sorted[Math.max(rank, 1) - 1];
    }

    public int max() {
        return sorted[sorted.length - 1];
    }
}
