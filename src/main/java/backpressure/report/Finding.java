package backpressure.report;

import backpressure.metrics.Metric;
import java.util.Comparator;
import java.util.OptionalInt;

/** One output row: a metric value on a method, a skipped file, or a note about a file. */
public sealed interface Finding {
    String file();

    /**
     * The one output order (NFR-3): file (by UTF-16 code units, locale-independent), line, method, metric ordinal, then
     * kind (skipped, note, flag), then text. Skipped and note rows sort as line 0, before the file's methods.
     */
    Comparator<Finding> ORDER = Comparator.comparing(Finding::file)
            .thenComparingLong(f -> f instanceof Flag x ? x.line() : 0)
            .thenComparing(f -> f instanceof Flag x ? x.method() : "")
            .thenComparingInt(f -> f instanceof Flag x ? x.metric().ordinal() : -1)
            .thenComparingInt(f -> switch (f) {
                case Skipped s -> 0;
                case Note n -> 1;
                case Flag x -> 2;
            })
            .thenComparing(f -> switch (f) {
                case Skipped s -> s.reason();
                case Note n -> n.text();
                case Flag x -> "";
            });

    /**
     * @param before value in the paired base method; empty for a new method
     * @param rule the rule for this metric, as {@link backpressure.rules.Rule#describe} renders it
     * @param fired whether the rule fired; false only for {@code --all} rows
     */
    record Flag(String file, String method, long line, Metric metric, OptionalInt before, int after, String rule,
            boolean fired) implements Finding {}

    record Skipped(String file, String reason) implements Finding {}

    /** Informational, e.g. the base version could not be parsed. Does not change the exit code. */
    record Note(String file, String text) implements Finding {}
}
