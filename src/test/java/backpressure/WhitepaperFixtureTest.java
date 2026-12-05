package backpressure;

import static org.junit.jupiter.api.Assertions.assertEquals;

import backpressure.metrics.MethodMetrics;
import backpressure.metrics.Metrics;
import backpressure.parse.JavaParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.ToIntFunction;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Each fixture lists its units in source order as {@code // expect <metric> <unit> <value>} lines.
 * The parsed units must match that list exactly: no missing units, no extra units (so lambda and
 * inner-class code never shows up on its own), and the same values.
 */
class WhitepaperFixtureTest {
    static final Path DIR = Path.of("src/test/resources/fixtures/whitepaper");

    static Stream<Path> fixtures() throws Exception {
        return Files.list(DIR).filter(p -> p.toString().endsWith(".java")).sorted();
    }

    static ToIntFunction<Metrics> metric(String name) {
        var metric = java.util.Arrays.stream(backpressure.metrics.Metric.values())
                .filter(m -> m.key.equals(name)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("unknown metric " + name));
        return ms -> ms.get(metric);
    }

    @ParameterizedTest
    @MethodSource("fixtures")
    void fixtureMatchesExpectations(Path file) throws Exception {
        var source = Files.readString(file);
        var expectLines = source.lines().filter(l -> l.startsWith("// expect ")).map(l -> l.substring(10).split(" ")).toList();
        var metrics = expectLines.stream().map(p -> p[0]).distinct().toList();
        for (var metric : metrics) {
            var expected = expectLines.stream().filter(p -> p[0].equals(metric)).map(p -> p[1] + "=" + p[2]).toList();
            var extract = metric(metric);
            List<String> actual = JavaParser.parse(file.toString(), source).methods().stream()
                    .map(m -> m.name() + "=" + extract.applyAsInt(MethodMetrics.compute(m)))
                    .toList();
            assertEquals(expected, actual, file.getFileName() + " " + metric);
        }
    }
}
