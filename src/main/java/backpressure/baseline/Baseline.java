package backpressure.baseline;

import backpressure.metrics.MethodMetrics;
import backpressure.metrics.Metrics;
import backpressure.parse.MethodUnit;
import backpressure.report.Finding;
import backpressure.rules.Rules;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;

/** Flags for one file: each method in scope against its paired base version, or as new (FR-2, FR-3). */
public final class Baseline {
    private Baseline() {}

    /**
     * @param inScope current methods to evaluate, in source order
     * @param all also return metrics whose rule did not fire ({@code --all}), with {@code fired} false
     * @param base every method of the base version of the file; empty when the file is new or its base is unparseable
     */
    public static List<Finding.Flag> flags(String path, List<MethodUnit> inScope, List<MethodUnit> base, Rules rules,
            boolean all) {
        var pairs = MethodMatcher.match(inScope, base);
        var out = new ArrayList<Finding.Flag>();
        for (var m : inScope) {
            var after = MethodMetrics.compute(m);
            var b = pairs.get(m);
            Metrics before = b == null ? null : MethodMetrics.compute(b);
            for (var e : after.values().entrySet()) { // every metric computed, in enum order
                var metric = e.getKey();
                var prior = before == null || !before.values().containsKey(metric)
                        ? OptionalInt.empty() : OptionalInt.of(before.get(metric));
                var rule = rules.ruleFor(path, metric);
                boolean fired = rule.fires(prior, e.getValue());
                if (fired || all) {
                    out.add(new Finding.Flag(path, m.name(), m.line(), metric, prior, e.getValue(), rule.describe(prior), fired));
                }
            }
        }
        return out;
    }
}
