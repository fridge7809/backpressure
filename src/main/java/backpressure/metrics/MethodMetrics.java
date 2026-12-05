package backpressure.metrics;

import backpressure.parse.MethodUnit;
import java.util.Map;

public final class MethodMetrics {
    private MethodMetrics() {}

    public static Metrics compute(MethodUnit method) {
        return new Metrics(Map.of(Metric.COGNITIVE, CognitiveComplexity.of(method)));
    }
}
