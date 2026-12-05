package backpressure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import backpressure.config.Config;
import backpressure.config.ConfigException;
import backpressure.metrics.Metric;
import backpressure.rules.Rule;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Layered properties config (FR-6). Never reads the real home directory. */
class ConfigTest {
    @TempDir Path tmp;

    Path file(String name, String body) throws IOException {
        var p = tmp.resolve(name);
        Files.createDirectories(p.getParent());
        Files.writeString(p, body);
        return p;
    }

    Config load(Optional<Path> explicit) throws ConfigException {
        return Config.load(explicit, Optional.of(tmp.resolve("git")), Optional.of(tmp.resolve("home")));
    }

    @Test
    void shippedDefaultsAreTheSonarAbsolutes() {
        var c = Config.shipped();
        assertEquals(new Rule(15, 5, 8), c.ruleFor("A.java", Metric.COGNITIVE));
        assertEquals(new Rule(10, 3, 5), c.ruleFor("A.java", Metric.CYCLOMATIC));
        assertEquals(new Rule(3, 1, 2), c.ruleFor("A.java", Metric.NESTING));
        assertEquals(new Rule(3, 2, 2), c.ruleFor("A.java", Metric.EXITS));
        assertEquals(new Rule(30, 5, 15), c.ruleFor("A.java", Metric.LENGTH));
        assertEquals(new Rule(7, 2, 4), c.ruleFor("A.java", Metric.PARAMS));
        assertEquals(5, c.fragmentationHelpers());
        assertEquals(3, c.fragmentationMaxCognitive());
    }

    @Test
    void layersOverrideInOrderAndMergePerKey() throws Exception {
        file("home/.config/backpressure/backpressure.properties", "cognitive.threshold=20\nnesting.threshold=5\nparams.threshold=9\n");
        file("git/backpressure.properties", "cognitive.threshold=25\nnesting.threshold=6\n");
        var explicit = file("x.properties", "cognitive.threshold=30\n");
        var c = load(Optional.of(explicit));
        assertEquals(30, c.ruleFor("A.java", Metric.COGNITIVE).threshold());
        assertEquals(6, c.ruleFor("A.java", Metric.NESTING).threshold());
        assertEquals(9, c.ruleFor("A.java", Metric.PARAMS).threshold());
        assertEquals(10, c.ruleFor("A.java", Metric.CYCLOMATIC).threshold());
        assertEquals(25, load(Optional.empty()).ruleFor("A.java", Metric.COGNITIVE).threshold());
    }

    @Test
    void floorFollowsAnOverriddenThresholdUnlessSet() throws Exception {
        file("git/backpressure.properties", "cognitive.threshold=25\ncyclomatic.floor=2\n");
        var c = load(Optional.empty());
        assertEquals(13, c.ruleFor("A.java", Metric.COGNITIVE).floor());
        assertEquals(2, c.ruleFor("A.java", Metric.CYCLOMATIC).floor());
    }

    @Test
    void disabledMetricNeverFires() throws Exception {
        file("git/backpressure.properties", "nesting.enabled=false\n");
        var r = load(Optional.empty()).ruleFor("A.java", Metric.NESTING);
        assertFalse(r.fires(OptionalInt.empty(), 99));
        assertFalse(r.fires(OptionalInt.of(0), 99));
    }

    @Test
    void testSourcesGetLenientShippedOverride() {
        var c = Config.shipped();
        assertFalse(c.ruleFor("src/test/java/FooTest.java", Metric.LENGTH).enabled());
        assertFalse(c.ruleFor("src/test/java/FooTest.java", Metric.EXITS).enabled());
        assertTrue(c.ruleFor("src/test/java/FooTest.java", Metric.COGNITIVE).threshold() > 15);
        assertFalse(c.ruleFor("mod/src/test/java/FooTest.java", Metric.LENGTH).enabled(), "nested modules too");
        assertTrue(c.ruleFor("src/main/java/Foo.java", Metric.LENGTH).enabled());
    }

    @Test
    void pathOverridesAndExcludes() throws Exception {
        file("git/backpressure.properties", """
                path.legacy/**.cognitive.threshold=40
                path.legacy/core/**.cognitive.threshold=60
                path.legacy/gen/**.exclude=true
                """);
        var c = load(Optional.empty());
        assertEquals(40, c.ruleFor("legacy/a/B.java", Metric.COGNITIVE).threshold());
        assertEquals(60, c.ruleFor("legacy/core/B.java", Metric.COGNITIVE).threshold(), "longer glob wins");
        assertEquals(15, c.ruleFor("src/legacy/B.java", Metric.COGNITIVE).threshold(), "globs match repo-relative paths");
        assertTrue(c.excluded("legacy/gen/X.java"));
        assertFalse(c.excluded("legacy/a/X.java"));
    }

    @Test
    void malformedConfigIsAnError() throws Exception {
        for (var bad : new String[] {"cognitive.threshold=abc", "bogus.threshold=3", "cognitive.color=3",
                "path.[x.exclude=true", "path.a/**.exclude=maybe", "nesting.enabled=yes", "cognitive.threshold=-1",
                "whatever=1", "fragmentation.helpers=0"}) {
            var f = file("bad.properties", bad + "\n");
            var e = assertThrows(ConfigException.class, () -> load(Optional.of(f)), bad);
            assertFalse(e.getMessage().contains("\n"), e.getMessage());
        }
        assertThrows(ConfigException.class, () -> load(Optional.of(tmp.resolve("missing.properties"))));
    }

    @Test
    void writerUpdatesThresholdsAndKeepsOtherKeys() throws Exception {
        var f = file("git/backpressure.properties", "path.legacy/**.exclude=true\ncognitive.threshold=99\n");
        Config.writeThresholds(f, Map.of(Metric.COGNITIVE, 22, Metric.LENGTH, 40));
        var c = load(Optional.empty());
        assertEquals(22, c.ruleFor("A.java", Metric.COGNITIVE).threshold());
        assertEquals(40, c.ruleFor("A.java", Metric.LENGTH).threshold());
        assertTrue(c.excluded("legacy/X.java"));
        var fresh = tmp.resolve("git2/new.properties");
        Config.writeThresholds(fresh, Map.of(Metric.PARAMS, 5));
        assertTrue(Files.readString(fresh).contains("params.threshold=5"));
    }
}
