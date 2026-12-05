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
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** NFR-3 under NFR-7: files are measured in parallel, but output and errors match a sequential run byte for byte. */
class ParallelCheckTest {
    @TempDir Path dir;

    record Run(int exit, String out, String err) {}

    Run run(List<String> args) {
        var out = new ByteArrayOutputStream();
        var err = new ByteArrayOutputStream();
        int exit = Main.run(args.toArray(String[]::new), dir, new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8));
        return new Run(exit, out.toString(StandardCharsets.UTF_8), err.toString(StandardCharsets.UTF_8));
    }

    /** Files of very different sizes, so pool threads finish out of input order. */
    List<String> writeFiles(int n) throws Exception {
        var names = new ArrayList<String>();
        for (int i = 0; i < n; i++) {
            var name = "F" + i + ".java";
            var src = new StringBuilder("class F" + i + " {\n");
            if (i % 7 == 3) {
                src.append("  void broken( }\n");
            }
            int methods = 1 + (i * 37) % 60; // 1..60 methods
            for (int m = 0; m < methods; m++) {
                src.append("  int m").append(m).append("(int a, int b, int c, int d, int e) {\n")
                        .append("    if (a > 0) { if (b > 0) { if (c > 0) { if (d > ").append(m).append(") return 1; } } }\n")
                        .append("    return e;\n  }\n");
            }
            Files.writeString(dir.resolve(name), src.append("}\n").toString());
            names.add(name);
        }
        return names;
    }

    @Test
    void manyFilesGiveByteIdenticalOutputOnEveryRunAndInAnyArgumentOrder() throws Exception {
        var files = writeFiles(40);
        for (var format : List.of("tsv", "json")) {
            var args = new ArrayList<>(List.of("check", "--all", "--format", format));
            args.addAll(files);
            var first = run(args);
            assertEquals(1, first.exit(), first.err());
            assertTrue(first.out().contains("F3.java"), first.out()); // the broken file is reported as skipped
            for (int i = 0; i < 20; i++) assertEquals(first, run(args));

            var reversed = new ArrayList<>(files);
            Collections.reverse(reversed);
            var rargs = new ArrayList<>(List.of("check", "--all", "--format", format));
            rargs.addAll(reversed);
            assertEquals(first, run(rargs));
        }
    }

    @Test
    void anUnreadableFileFailsWithTheFirstOneInInputOrder() throws Exception {
        var files = new ArrayList<>(writeFiles(20));
        files.add(5, "Missing1.java");
        files.add(15, "Missing2.java");
        var args = new ArrayList<>(List.of("check"));
        args.addAll(files);
        for (int i = 0; i < 10; i++) {
            var r = run(args);
            assertEquals(2, r.exit());
            assertEquals("", r.out());
            assertTrue(r.err().contains("cannot read Missing1.java"), r.err());
        }
    }
}
