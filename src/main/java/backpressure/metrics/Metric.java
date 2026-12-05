package backpressure.metrics;

/** The v1 metric set (docs/metrics.md). {@code key} is the name used in output and config. */
public enum Metric {
    COGNITIVE("cognitive"),
    CYCLOMATIC("cyclomatic"),
    NESTING("nesting"),
    EXITS("exits"),
    LENGTH("length"),
    PARAMS("params");

    public final String key;

    Metric(String key) {
        this.key = key;
    }
}
