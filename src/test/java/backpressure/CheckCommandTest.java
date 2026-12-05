package backpressure;

import static org.junit.jupiter.api.Assertions.assertEquals;

import backpressure.cli.Main;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class CheckCommandTest {
    @org.junit.jupiter.api.io.TempDir java.nio.file.Path outside;

    record Run(int exit, String out, String err) {}

    static Run run(String... args) {
        var out = new ByteArrayOutputStream();
        var err = new ByteArrayOutputStream();
        int exit = Main.run(args, new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8));
        return new Run(exit, out.toString(StandardCharsets.UTF_8), err.toString(StandardCharsets.UTF_8));
    }

    static final String DIR = "src/test/resources/fixtures/";

    @Test
    void fileWithNoFlagsPrintsOkAndExitsZero() {
        var r = run("check", DIR + "Simple.java");
        assertEquals("ok\n", r.out());
        assertEquals(0, r.exit());
    }

    @Test
    void methodAboveThresholdPrintsTsvRowAndExitsOne() {
        // Run from a directory with no repo: the fixture is committed, so from inside the repo it would be compared
        // with its unchanged base version and print ok.
        var fixture = java.nio.file.Path.of(DIR + "Tangled.java").toAbsolutePath().toString();
        var out = new ByteArrayOutputStream();
        int exit = Main.run(new String[] {"check", fixture}, outside, new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8));
        var r = new Run(exit, out.toString(StandardCharsets.UTF_8), "");
        assertEquals("file\tmethod\tline\tmetric\tchange\trule\n"
                + fixture + "\ttangled\t4\tcognitive\t17\t>15\n", r.out());
        assertEquals(1, r.exit());
    }

    @Test
    void methodOverSeveralRulesGetsOneRowPerMetric() throws Exception {
        // Issue 05: nesting 4 (>3) and 8 parameters (>7); cognitive 1+2+3+4 = 10 and cyclomatic 5 stay under.
        var file = outside.resolve("Many.java");
        java.nio.file.Files.writeString(file, """
                class Many {
                    int many(int a, int b, int c, int d, int e, int f, int g, int h) {
                        if (a > 0) {
                            if (b > 0) {
                                if (c > 0) {
                                    if (d > 0) return 1;
                                }
                            }
                        }
                        return 0;
                    }
                }
                """);
        var out = new ByteArrayOutputStream();
        int exit = Main.run(new String[] {"check", "Many.java"}, outside, new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8));
        assertEquals("file\tmethod\tline\tmetric\tchange\trule\n"
                + "Many.java\tmany\t2\tnesting\t4\t>3\n"
                + "Many.java\tmany\t2\tparams\t8\t>7\n", out.toString(StandardCharsets.UTF_8));
        assertEquals(1, exit);
    }

    @Test
    void unparseableFileIsSkippedAndExitsOne() {
        var r = run("check", DIR + "Broken.java", DIR + "Simple.java");
        assertEquals(1, r.exit());
        assertEquals(true, r.out().startsWith("file\tmethod"), r.out());
        assertEquals(true, r.out().contains(DIR + "Broken.java\t\t\tskipped\t"), r.out());
    }

    @Test
    void missingFileIsToolErrorExitTwo() {
        var r = run("check", DIR + "Nope.java");
        assertEquals(2, r.exit());
    }

    @Test
    void unknownSubcommandExitsTwo() {
        assertEquals(2, run("frobnicate").exit());
        assertEquals(2, run().exit());
    }
}
