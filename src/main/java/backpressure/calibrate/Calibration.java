package backpressure.calibrate;

import backpressure.config.Config;
import backpressure.config.ConfigException;
import backpressure.metrics.Metric;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.Map;
import java.util.Set;

/**
 * Steps 3 and 4 of calibration: suggest a threshold per metric from its distribution, then write the suggestions to a
 * {@link Target}. Dead bands are never suggested.
 */
public final class Calibration {
    /** The suggested threshold is this percentile: about 10% of the sampled units would flag as new code. */
    public static final int PERCENTILE = 90;
    /** Below this many samples a percentile is noise, so the metric keeps its current threshold. */
    public static final int MIN_SAMPLES = 20;

    private Calibration() {}

    public sealed interface Suggestion {
        record Threshold(int value) implements Suggestion {}
        record TooFew() implements Suggestion {}
        record Disabled() implements Suggestion {}
    }

    public static Map<Metric, Suggestion> suggest(Map<Metric, Distribution> distributions, Set<Metric> disabled) {
        var out = new EnumMap<Metric, Suggestion>(Metric.class);
        distributions.forEach((m, d) -> out.put(m, disabled.contains(m) ? new Suggestion.Disabled()
                : d.n() < MIN_SAMPLES ? new Suggestion.TooFew() : new Suggestion.Threshold(d.percentile(PERCENTILE))));
        return out;
    }

    public static Map<Metric, Integer> thresholds(Map<Metric, Suggestion> suggestions) {
        var out = new EnumMap<Metric, Integer>(Metric.class);
        suggestions.forEach((m, s) -> {
            if (s instanceof Suggestion.Threshold t) out.put(m, t.value());
        });
        return out;
    }

    /**
     * Where suggestions go. Today only the repo-local file's global {@code <metric>.threshold} keys; a per-domain
     * profile would be another implementation, e.g. writing {@code path.<glob>.<metric>.threshold}.
     */
    public interface Target {
        Path file();

        void write(Map<Metric, Integer> thresholds) throws ConfigException;

        static Target repoLocal(Path gitDir) {
            var file = Config.repoLocalFile(gitDir);
            return new Target() {
                @Override
                public Path file() {
                    return file;
                }

                @Override
                public void write(Map<Metric, Integer> thresholds) throws ConfigException {
                    Config.writeThresholds(file, thresholds);
                }
            };
        }
    }
}
