package backpressure.rules;

import backpressure.metrics.Metric;
import java.util.EnumMap;
import java.util.Map;

/**
 * The rule for each metric in a file. Ticket 06 replaces {@link #DEFAULTS} with layered config and per-path overrides;
 * callers only see this interface.
 */
@FunctionalInterface
public interface Rules {
    /** @param repoPath repo-relative path with '/' separators (or the path as given on the command line) */
    Rule ruleFor(String repoPath, Metric metric);

    /** Shipped defaults, Sonar-like absolutes. See docs/metrics.md, "Default rules". */
    Map<Metric, Rule> DEFAULT_TABLE = defaultTable();

    Rules DEFAULTS = (path, metric) -> DEFAULT_TABLE.get(metric);

    private static Map<Metric, Rule> defaultTable() {
        var t = new EnumMap<Metric, Rule>(Metric.class);
        t.put(Metric.COGNITIVE, Rule.withDefaultFloor(15, 5)); // Sonar S3776
        t.put(Metric.CYCLOMATIC, Rule.withDefaultFloor(10, 3)); // Sonar S1541
        t.put(Metric.NESTING, Rule.withDefaultFloor(3, 1)); // Sonar S134
        t.put(Metric.EXITS, Rule.withDefaultFloor(3, 2)); // Sonar S1142
        t.put(Metric.LENGTH, Rule.withDefaultFloor(30, 5)); // statements, not lines (Sonar S138 counts 75 lines)
        t.put(Metric.PARAMS, Rule.withDefaultFloor(7, 2)); // Sonar S107; band 2 so one added parameter stays quiet
        for (var m : Metric.values()) {
            if (!t.containsKey(m)) throw new IllegalStateException("no default rule for " + m);
        }
        return java.util.Collections.unmodifiableMap(t);
    }
}
