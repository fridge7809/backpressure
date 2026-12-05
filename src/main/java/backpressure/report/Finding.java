package backpressure.report;

/** One output row: a metric flag on a method, or a skipped file. */
public sealed interface Finding {
    String file();

    record Flag(String file, String method, long line, String metric, int after, int threshold) implements Finding {}

    record Skipped(String file, String reason) implements Finding {}
}
