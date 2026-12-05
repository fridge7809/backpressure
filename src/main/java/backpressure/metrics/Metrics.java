package backpressure.metrics;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;

/** Per-method metric values. A metric not yet computed is absent. */
public record Metrics(Map<Metric, Integer> values) {
    public Metrics {
        values = Collections.unmodifiableMap(new EnumMap<>(values));
    }

    public int get(Metric metric) {
        return values.get(metric);
    }
}
