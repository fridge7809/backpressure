package backpressure;

import static org.junit.jupiter.api.Assertions.assertEquals;

import backpressure.calibrate.Distribution;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/** Nearest-rank percentiles: the smallest sample with at least p% of samples at or below it. */
class DistributionTest {
    @Test
    void nearestRankOnOneToHundred() {
        var d = Distribution.of(IntStream.rangeClosed(1, 100).boxed().toList());
        assertEquals(100, d.n());
        assertEquals(50, d.percentile(50));
        assertEquals(90, d.percentile(90));
        assertEquals(100, d.max());
    }

    @Test
    void nearestRankRoundsTheRankUp() {
        // 5 samples: p50 -> rank ceil(2.5) = 3rd, p90 -> rank ceil(4.5) = 5th
        var d = Distribution.of(List.of(7, 1, 3, 9, 5));
        assertEquals(5, d.percentile(50));
        assertEquals(9, d.percentile(90));
        assertEquals(1, d.percentile(1));
    }
}
