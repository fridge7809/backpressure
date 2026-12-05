package backpressure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import backpressure.cli.Main;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * NFR-5: a file the parser or a metric crashes on is reported as skipped and never loses the run. Deeply nested
 * parentheses make javac overflow its stack, which it rethrows as an IllegalStateException.
 */
class RobustnessTest {
    @TempDir Path dir;
    @TempDir Path home;

    record Run(int exit, String out, String err) {}

    Run run(String... args) {
        var out = new ByteArrayOutputStream();
        var err = new ByteArrayOutputStream();
        int exit = Main.run(args, dir, Optional.of(home), new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8));
        return new Run(exit, out.toString(StandardCharsets.UTF_8), err.toString(StandardCharsets.UTF_8));
    }

    void writeCrasher(String name) throws Exception {
        int depth = 50_000;
        Files.writeString(dir.resolve(name + ".java"),
                "class " + name + " { int f() { return " + "(".repeat(depth) + "1" + ")".repeat(depth) + "; } }\n");
    }

    void writeFine(String name) throws Exception {
        Files.writeString(dir.resolve(name + ".java"), "class " + name + " { void ok() {} }\n");
    }

    @Test
    void checkReportsCrashingFileAsSkippedAndExitsOne() throws Exception {
        writeCrasher("Crash");
        var r = run("check", "Crash.java");
        assertEquals(1, r.exit(), r.err());
        assertTrue(r.out().startsWith("file\tmethod\tline\tmetric\tchange\trule\nCrash.java\t\t\tskipped\t"), r.out());
        assertEquals("", r.err());
    }

    @Test
    void parallelCheckSkipsOnlyTheCrashingFile() throws Exception {
        var args = new ArrayList<>(List.of("check", "--all"));
        for (int i = 0; i < 6; i++) {
            if (i == 2) writeCrasher("F" + i); else writeFine("F" + i);
            args.add("F" + i + ".java");
        }
        var r = run(args.toArray(String[]::new));
        assertEquals(1, r.exit(), r.err());
        assertTrue(r.out().contains("F2.java\t\t\tskipped\t"), r.out());
        assertTrue(r.out().contains("F5.java\tok\t"), r.out());
    }

    @Test
    void calibrateCountsCrashingFileAsSkipped() throws Exception {
        writeCrasher("Crash");
        writeFine("Fine");
        var r = run("calibrate", ".");
        assertTrue(r.out().contains("skipped 1 unparseable files"), r.out() + r.err());
    }

    @Test
    void explicitMissingPathIsUsageError() {
        var r = run("check", "Missing.java");
        assertEquals(2, r.exit());
        assertTrue(r.err().contains("Missing.java"), r.err());
    }
}
