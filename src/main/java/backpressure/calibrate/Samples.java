package backpressure.calibrate;

import backpressure.config.Config;
import backpressure.metrics.Metric;
import backpressure.metrics.MethodMetrics;
import backpressure.metrics.Metrics;
import backpressure.parse.JavaParser;
import backpressure.parse.Parallel;
import backpressure.parse.UnparseableException;
import backpressure.scope.DiffScope;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Step 1 of calibration: every unit's metrics in a set of Java sources. Each sample keeps its path and unit name, so a
 * later per-domain profile can partition samples (by glob, by construct) before computing distributions.
 *
 * @param units one entry per measured unit
 * @param skipped files that did not parse, could not be read, or crashed the parser or a metric
 * @param lines source lines read from the measured files, for throughput reporting
 */
public record Samples(List<Sample> units, int skipped, long lines) {
    /** @param path the repo path, or the path as walked when outside a repo; config path overrides match it */
    public record Sample(String path, String unit, Metrics metrics) {}

    private static final Pattern GENERATED = Pattern.compile("@(?:[\\w$]+\\.)*Generated\\b");

    /** A .java file to measure and the path config globs and default excludes match against. */
    public record Source(Path file, String path) {}

    /**
     * Expands files and directories (walked recursively) into .java sources, dropping default excludes. Directory
     * walks also skip dot-directories such as {@code .git}.
     *
     * @param pathOf maps a file to its repo path (or display path)
     */
    public static List<Source> expand(List<Path> roots, java.util.function.Function<Path, String> pathOf) throws IOException {
        var out = new ArrayList<Source>();
        for (var root : roots) {
            if (Files.isRegularFile(root)) {
                out.add(new Source(root, pathOf.apply(root)));
                continue;
            }
            try (Stream<Path> walk = Files.walk(root)) {
                walk.filter(f -> f.toString().endsWith(".java") && Files.isRegularFile(f))
                        .filter(f -> !hidden(root.relativize(f)))
                        .sorted()
                        .forEach(f -> out.add(new Source(f, pathOf.apply(f))));
            }
        }
        out.removeIf(s -> DiffScope.defaultExcluded(s.path()));
        return out;
    }

    private static boolean hidden(Path rel) {
        for (var part : rel) if (part.toString().startsWith(".")) return true;
        return false;
    }

    /** One file's contribution: its samples, or {@code parsed == false} when it did not parse. */
    private record FileSamples(List<Sample> units, boolean parsed, long lines) {
        static final FileSamples NONE = new FileSamples(List.of(), true, 0);
    }

    /**
     * Parses and measures each source not excluded by config and not marked {@code @Generated}. Files run in
     * parallel; samples keep input order.
     */
    public static Samples collect(List<Source> sources, Config config) {
        var units = new ArrayList<Sample>();
        int skipped = 0;
        long lines = 0;
        for (var f : Parallel.map(sources, s -> measure(s, config))) {
            units.addAll(f.units());
            if (!f.parsed()) skipped++;
            lines += f.lines();
        }
        return new Samples(List.copyOf(units), skipped, lines);
    }

    private static FileSamples measure(Source s, Config config) {
        if (config.excluded(s.path())) return FileSamples.NONE;
        String text;
        try {
            text = Files.readString(s.file());
        } catch (IOException e) { // vanished or unreadable mid-run: counted as skipped
            return new FileSamples(List.of(), false, 0);
        }
        if (GENERATED.matcher(text).find()) return FileSamples.NONE;
        try {
            var units = new ArrayList<Sample>();
            for (var m : JavaParser.parse(s.path(), text).methods()) {
                units.add(new Sample(s.path(), m.name(), MethodMetrics.compute(m)));
            }
            return new FileSamples(units, true, text.lines().count());
        } catch (UnparseableException | RuntimeException | StackOverflowError e) { // NFR-5: crashes skip the file
            return new FileSamples(List.of(), false, 0);
        }
    }

    /**
     * Step 2: one distribution per metric over the samples that {@code include} accepts for that metric. Calibrate
     * passes "the metric is enabled at this path"; a profile would add its own glob or construct filter.
     */
    public Map<Metric, Distribution> distributions(Include include) {
        var out = new EnumMap<Metric, Distribution>(Metric.class);
        for (var metric : Metric.values()) {
            out.put(metric, Distribution.of(units.stream().filter(u -> include.test(u, metric)).map(u -> u.metrics().get(metric)).toList()));
        }
        return out;
    }

    @FunctionalInterface
    public interface Include {
        boolean test(Sample sample, Metric metric);

        static Include all() {
            return (s, m) -> true;
        }
    }
}
