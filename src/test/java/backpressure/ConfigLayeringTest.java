package backpressure;

import static backpressure.GitScopeTest.cls;
import static backpressure.GitScopeTest.rows;
import static backpressure.GitScopeTest.tangled;
import static org.junit.jupiter.api.Assertions.assertEquals;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** End to end: `check` in a real repo with config layers (FR-6). The home directory is a temp dir. */
class ConfigLayeringTest {
    @TempDir Path repo;
    @TempDir Path home;
    @TempDir Path other;

    record Run(int exit, String out, String err) {}

    Run check(String... args) {
        var out = new ByteArrayOutputStream();
        var err = new ByteArrayOutputStream();
        var all = new ArrayList<String>(List.of("check"));
        all.addAll(List.of(args));
        int exit = Main.run(all.toArray(String[]::new), repo, Optional.of(home),
                new PrintStream(out, true, StandardCharsets.UTF_8), new PrintStream(err, true, StandardCharsets.UTF_8));
        return new Run(exit, out.toString(StandardCharsets.UTF_8), err.toString(StandardCharsets.UTF_8));
    }

    void git(Path dir, String... args) throws Exception {
        var cmd = new ArrayList<String>(List.of("git", "-c", "user.name=t", "-c", "user.email=t@t", "-c", "commit.gpgsign=false"));
        cmd.addAll(List.of(args));
        var p = new ProcessBuilder(cmd).directory(dir.toFile()).redirectErrorStream(true).start();
        var text = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (p.waitFor() != 0) throw new IllegalStateException(String.join(" ", args) + ": " + text);
    }

    static void write(Path f, String content) throws IOException {
        Files.createDirectories(f.getParent());
        Files.writeString(f, content);
    }

    Path repoLocal() {
        return repo.resolve(".git/backpressure.properties");
    }

    Path machine() {
        return home.resolve(".config/backpressure/backpressure.properties");
    }

    static final String FLAGGED = rows("src/A.java\ta1\t2\tcognitive\t17\t>15\n");

    @BeforeEach
    void newMethodScoring17() throws Exception {
        git(repo, "init", "-q", "-b", "main");
        write(repo.resolve("README"), "x\n");
        git(repo, "add", "-A");
        git(repo, "commit", "-q", "-m", "base");
        write(repo.resolve("src/A.java"), cls("A", tangled("a1")));
    }

    @Test
    void repoLocalThresholdSilencesAndDeletingItRestoresTheNextLayer() throws Exception {
        assertEquals(FLAGGED, check().out());
        write(repoLocal(), "cognitive.threshold=25\n");
        assertEquals("ok\n", check().out());
        write(machine(), "cognitive.threshold=16\n");
        Files.delete(repoLocal());
        assertEquals(rows("src/A.java\ta1\t2\tcognitive\t17\t>16\n"), check().out());
    }

    @Test
    void explicitConfigBeatsRepoLocalWhichBeatsMachine() throws Exception {
        write(machine(), "cognitive.threshold=25\n");
        write(repoLocal(), "cognitive.threshold=16\n");
        assertEquals(rows("src/A.java\ta1\t2\tcognitive\t17\t>16\n"), check().out());
        write(repo.resolve("strict.properties"), "cognitive.threshold=10\n");
        assertEquals(rows("src/A.java\ta1\t2\tcognitive\t17\t>10\n"), check("--config", "strict.properties").out());
    }

    @Test
    void disabledMetricNeverFlags() throws Exception {
        write(repoLocal(), "cognitive.enabled=false\n");
        assertEquals("ok\n", check().out());
    }

    @Test
    void excludedPathIsNotAnalyzed() throws Exception {
        write(repo.resolve("legacy/Broken.java"), "class {");
        write(repoLocal(), "path.legacy/**.exclude=true\npath.src/**.cognitive.threshold=40\n");
        assertEquals("ok\n", check().out());
        assertEquals("ok\n", check("legacy/Broken.java").out(), "explicit paths respect excludes too");
    }

    @Test
    void pathOverridesApplyOnlyToTheirOwnRepo() throws Exception {
        write(repoLocal(), "path.src/**.cognitive.threshold=40\n");
        git(other, "init", "-q", "-b", "main");
        write(other.resolve("src/A.java"), cls("A", tangled("a1")));
        var out = new ByteArrayOutputStream();
        Main.run(new String[] {"check"}, other, Optional.of(home), new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8));
        assertEquals(FLAGGED, out.toString(StandardCharsets.UTF_8));
        assertEquals("ok\n", check().out());
    }

    @Test
    void testSourcesGetLenientDefaults() throws Exception {
        write(repo.resolve("src/test/java/ATest.java"), cls("ATest", tangled("a1")));
        assertEquals(FLAGGED, check().out(), "cognitive 17 is under the test-source threshold of 25");
    }

    @Test
    void malformedConfigExitsTwoWithOneLine() throws Exception {
        write(repoLocal(), "cognitive.threshold=lots\n");
        var r = check();
        assertEquals(2, r.exit());
        assertEquals("", r.out());
        assertEquals(1, r.err().lines().count(), r.err());
        assertTrue(r.err().contains("cognitive.threshold"), r.err());
        assertEquals(2, check("--config", "missing.properties").exit());
        assertEquals(2, check("--config").exit());
    }
}
