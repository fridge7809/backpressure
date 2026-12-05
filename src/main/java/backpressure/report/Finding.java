package backpressure.report;

import backpressure.metrics.Metric;
import java.util.Comparator;
import java.util.OptionalInt;

/** One output row: a metric value on a method, a fragmentation flag, a skipped file, or a note about a file. */
public sealed interface Finding {
    String file();

    /**
     * The one output order (NFR-3): file (by UTF-16 code units, locale-independent), line, method, metric ordinal, then
     * kind (skipped, note, flag, fragmentation), then text. Skipped and note rows sort as line 0, before the file's
     * methods; a fragmentation row sorts after its method's metric rows.
     */
    Comparator<Finding> ORDER = Comparator.comparing(Finding::file)
            .thenComparingLong(f -> switch (f) {
                case Flag x -> x.line();
                case Fragmentation x -> x.line();
                default -> 0L;
            })
            .thenComparing(f -> switch (f) {
                case Flag x -> x.method();
                case Fragmentation x -> x.method();
                default -> "";
            })
            .thenComparingInt(f -> switch (f) {
                case Flag x -> x.metric().ordinal();
                case Fragmentation x -> Metric.values().length;
                default -> -1;
            })
            .thenComparingInt(f -> switch (f) {
                case Skipped s -> 0;
                case Note n -> 1;
                case Flag x -> 2;
                case Fragmentation x -> 3;
            })
            .thenComparing(f -> switch (f) {
                case Skipped s -> s.reason();
                case Note n -> n.text();
                case Flag x -> "";
                case Fragmentation x -> "";
            });

    /**
     * @param before value in the paired base method; empty for a new method
     * @param rule the rule for this metric, as {@link backpressure.rules.Rule#describe} renders it
     * @param fired whether the rule fired; false only for {@code --all} rows
     */
    record Flag(String file, String method, long line, Metric metric, OptionalInt before, int after, String rule,
            boolean fired) implements Finding {}

    /**
     * FR-5: {@code method} is the root caller of {@code helpers} new single-use private helpers. Always fired. Not a
     * {@link Metric}: it describes a caller and its helpers, not one method's body.
     *
     * @param rule {@code >=N helpers,cc<=k}
     */
    record Fragmentation(String file, String method, long line, int helpers, String rule) implements Finding {
        public static final String METRIC = "fragmentation";
    }

    record Skipped(String file, String reason) implements Finding {}

    /** Informational, e.g. the base version could not be parsed. Does not change the exit code. */
    record Note(String file, String text) implements Finding {}
}
