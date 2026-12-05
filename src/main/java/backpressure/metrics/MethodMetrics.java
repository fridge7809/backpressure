package backpressure.metrics;

import backpressure.parse.MethodUnit;
import java.util.Map;

/** All six metrics for one unit: two walks of its body (cognitive, then the structural four). */
public final class MethodMetrics {
    private MethodMetrics() {}

    public static Metrics compute(MethodUnit method) {
        var s = StructuralMetrics.of(method);
        return new Metrics(Map.of(
                Metric.COGNITIVE, CognitiveComplexity.of(method),
                Metric.CYCLOMATIC, s.cyclomatic,
                Metric.NESTING, s.maxNesting,
                Metric.EXITS, s.exits,
                Metric.LENGTH, s.length,
                Metric.PARAMS, method.parameterCount()));
    }
}
