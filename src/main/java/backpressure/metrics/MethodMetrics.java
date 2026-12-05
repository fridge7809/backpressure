package backpressure.metrics;

import backpressure.parse.MethodUnit;

public final class MethodMetrics {
    private MethodMetrics() {}

    public static Metrics compute(MethodUnit method) {
        return new Metrics(CognitiveComplexity.of(method.tree()));
    }
}
