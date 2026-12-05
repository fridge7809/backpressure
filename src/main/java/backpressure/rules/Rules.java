package backpressure.rules;

import backpressure.metrics.Metric;

/** The rule for each metric in a file. {@code backpressure.config.Config} is the implementation (FR-6). */
@FunctionalInterface
public interface Rules {
    /** @param repoPath repo-relative path with '/' separators (or the path as given on the command line) */
    Rule ruleFor(String repoPath, Metric metric);
}
