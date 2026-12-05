package backpressure.metrics;

/** Per-method metric values. Ticket 05 adds cyclomatic, nesting, exits, length, params. */
public record Metrics(int cognitive) {}
