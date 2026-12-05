package backpressure.report;

import java.util.OptionalInt;

/** One output row: a metric flag on a method, a skipped file, or a note about a file. */
public sealed interface Finding {
    String file();

    /**
     * @param before value in the paired base method; empty for a new method
     * @param rule the rule that fired, as {@link backpressure.rules.Rule#describe} renders it
     */
    record Flag(String file, String method, long line, String metric, OptionalInt before, int after, String rule)
            implements Finding {}

    record Skipped(String file, String reason) implements Finding {}

    /** Informational, e.g. the base version could not be parsed. Does not change the exit code. */
    record Note(String file, String text) implements Finding {}
}
