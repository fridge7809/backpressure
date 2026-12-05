package backpressure;

import static backpressure.GitScopeTest.cls;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import backpressure.cli.Main;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** End to end: `calibrate <paths>` in a temp git repo (FR-7, UJ-2). */
class CalibrateTest {
    @TempDir Path repo;
    @TempDir Path home;
    @TempDir Path outside;

    record Run(int exit, String out, String err) {}

    Run run(Path cwd, String... args) {
        var out = new ByteArrayOutputStream();
        var err = new ByteArrayOutputStream();
        int exit = Main.run(args, cwd, Optional.of(home), new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8));
        return new Run(exit, out.toString(StandardCharsets.UTF_8), err.toString(StandardCharsets.UTF_8));
    }

    void git(String... args) throws Exception {
        var cmd = new ArrayList<String>(List.of("git", "-c", "user.name=t", "-c", "user.email=t@t", "-c", "commit.gpgsign=false"));
        cmd.addAll(List.of(args));
        var p = new ProcessBuilder(cmd).directory(repo.toFile()).redirectErrorStream(true).start();
        p.getInputStream().readAllBytes();
        if (p.waitFor() != 0) throw new IllegalStateException(String.join(" ", args));
    }

    static void write(Path f, String content) throws IOException {
        Files.createDirectories(f.getParent());
        Files.writeString(f, content);
    }

    /** An empty method with {@code k} parameters. */
    static String withParams(String name, int k) {
        var ps = IntStream.range(0, k).mapToObj(i -> "int p" + i).collect(Collectors.joining(", "));
        return "    void " + name + "(" + ps + ") {}\n";
    }

    static String twentyMethods(String cls) {
        return cls(cls, IntStream.rangeClosed(1, 20).mapToObj(i -> withParams("m" + i, i)).toArray(String[]::new));
    }

    Properties repoLocal() throws IOException {
        var p = new Properties();
        try (var r = Files.newBufferedReader(repo.resolve(".git/backpressure.properties"))) {
            p.load(r);
        }
        return p;
    }

    @BeforeEach
    void repoWithTwentyMethods() throws Exception {
        git("init", "-q", "-b", "main");
        // params 1..20: the nearest-rank p90 of 20 samples is the 18th, so 18
        write(repo.resolve("mod/src/A.java"), twentyMethods("A"));
    }

    @Test
    void printsAllSixMetricsAndWritesP90Thresholds() throws Exception {
        var r = run(repo, "calibrate", "mod");
        assertEquals(0, r.exit(), r.err());
        for (var m : List.of("cognitive", "cyclomatic", "nesting", "exits", "length", "params")) {
            assertTrue(r.out().lines().anyMatch(l -> l.startsWith(m)), m + " row missing:\n" + r.out());
        }
        assertTrue(r.out().contains("p50") && r.out().contains("p95") && r.out().contains("max"), r.out());
        assertTrue(r.out().contains(".git/backpressure.properties"), "names the written file:\n" + r.out());
        var props = repoLocal();
        assertEquals("18", props.getProperty("params.threshold"));
        assertEquals("1", props.getProperty("cyclomatic.threshold"));
        assertTrue(props.stringPropertyNames().stream().noneMatch(k -> k.contains("deadband")), props.toString());
    }

    @Test
    void laterCheckUsesCalibratedThresholds() throws Exception {
        write(repo.resolve("other/B.java"), cls("B", withParams("b", 19)));
        assertTrue(run(repo, "check", "other/B.java").out().contains("params\t19\t>7"));
        assertEquals(0, run(repo, "calibrate", "mod").exit());
        assertTrue(run(repo, "check", "other/B.java").out().contains("params\t19\t>18"));
        write(repo.resolve("other/B.java"), cls("B", withParams("b", 18)));
        var out = run(repo, "check", "other/B.java").out();
        assertFalse(out.contains("params"), out);
    }

    @Test
    void keepsOtherKeysInTheRepoLocalFile() throws Exception {
        write(repo.resolve(".git/backpressure.properties"), "cognitive.deadband=9\npath.legacy/**.exclude=true\n");
        assertEquals(0, run(repo, "calibrate", "mod").exit());
        var props = repoLocal();
        assertEquals("9", props.getProperty("cognitive.deadband"));
        assertEquals("true", props.getProperty("path.legacy/**.exclude"));
        assertEquals("18", props.getProperty("params.threshold"));
    }

    @Test
    void defaultExcludesGeneratedAnnotationAndPathOverridesAreSkipped() throws Exception {
        var huge = cls("G", IntStream.rangeClosed(1, 30).mapToObj(i -> withParams("g" + i, 50)).toArray(String[]::new));
        write(repo.resolve("mod/generated/G.java"), huge);
        write(repo.resolve("mod/build/G.java"), huge);
        write(repo.resolve("mod/target/G.java"), huge);
        write(repo.resolve("mod/legacy/G.java"), huge);
        write(repo.resolve("mod/src/Gen.java"), "@javax.annotation.processing.Generated(\"x\")\n" + huge.replace("class G", "class Gen"));
        write(repo.resolve("mod/src/Broken.java"), "class {");
        write(repo.resolve(".git/backpressure.properties"), "path.mod/legacy/**.exclude=true\n");
        var r = run(repo, "calibrate", "mod");
        assertEquals(0, r.exit(), r.err());
        assertEquals("18", repoLocal().getProperty("params.threshold"), r.out());
        assertTrue(r.out().contains("skipped 1 unparseable"), r.out());
    }

    @Test
    void disabledMetricIsNotSampledOrWritten() throws Exception {
        write(repo.resolve(".git/backpressure.properties"), "params.enabled=false\n");
        var r = run(repo, "calibrate", "mod");
        assertEquals(0, r.exit(), r.err());
        assertFalse(repoLocal().containsKey("params.threshold"));
        assertTrue(r.out().lines().anyMatch(l -> l.startsWith("params") && l.contains("disabled")), r.out());
    }

    @Test
    void tooFewSamplesAreShownButNotWritten() throws Exception {
        write(repo.resolve("small/S.java"), cls("S", withParams("s", 3)));
        var r = run(repo, "calibrate", "small");
        assertEquals(0, r.exit(), r.err());
        assertTrue(r.out().contains("too few samples"), r.out());
        assertFalse(Files.exists(repo.resolve(".git/backpressure.properties")));
    }

    @Test
    void noPathsIsAUsageError() {
        var r = run(repo, "calibrate");
        assertEquals(2, r.exit());
        assertEquals(1, r.err().lines().count(), r.err());
        assertTrue(r.err().contains("calibrate"), r.err());
    }

    @Test
    void outsideARepoPrintsTheTableAndExitsTwo() throws Exception {
        write(outside.resolve("A.java"), twentyMethods("A"));
        var r = run(outside, "calibrate", "A.java");
        assertEquals(2, r.exit());
        assertTrue(r.out().lines().anyMatch(l -> l.startsWith("params")), r.out());
        assertTrue(r.err().contains("not a git repository"), r.err());
    }

    @Test
    void missingPathIsAUsageError() {
        assertEquals(2, run(repo, "calibrate", "nope").exit());
    }
}
