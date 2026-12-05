package backpressure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import backpressure.cli.Main;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Issue 08: --format json, --all, deterministic order, token budget per flag line (FR-3, FR-8, NFR-2, NFR-3). */
class OutputFormatTest {
    @TempDir Path dir;

    record Run(int exit, String out, String err) {}

    Run run(String... args) {
        var out = new ByteArrayOutputStream();
        var err = new ByteArrayOutputStream();
        int exit = Main.run(args, dir, new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8));
        return new Run(exit, out.toString(StandardCharsets.UTF_8), err.toString(StandardCharsets.UTF_8));
    }

    static final String MANY = """
            class Many {
                int quiet(int a) { return a; }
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
            """;

    void writeFixtures() throws Exception {
        Files.writeString(dir.resolve("Many.java"), MANY);
        Files.writeString(dir.resolve("Broken.java"), "class Broken { void x( }\n");
        Files.writeString(dir.resolve("A \"q\".java"), MANY.replace("class Many", "class Q"));
    }

    @Test
    void jsonListsFlagsWithBeforeAndAfterAsSeparateFields() throws Exception {
        writeFixtures();
        var r = run("check", "--format", "json", "Many.java");
        assertEquals("""
                [
                {"kind":"flag","file":"Many.java","method":"many","line":3,"metric":"nesting","before":null,"after":4,"rule":">3","flagged":true},
                {"kind":"flag","file":"Many.java","method":"many","line":3,"metric":"params","before":null,"after":8,"rule":">7","flagged":true}
                ]
                """, r.out());
        assertEquals(1, r.exit());
    }

    @Test
    void jsonWithNoFindingsIsAnEmptyArray() throws Exception {
        Files.writeString(dir.resolve("S.java"), "class S { int f() { return 1; } }\n");
        var r = run("check", "--format", "json", "S.java");
        assertEquals("[]\n", r.out());
        assertEquals(0, r.exit());
    }

    @Test
    void jsonEscapesStringsAndRepresentsSkippedFiles() throws Exception {
        writeFixtures();
        var r = run("check", "--format", "json", "Broken.java", "A \"q\".java");
        assertTrue(r.out().contains("{\"kind\":\"skipped\",\"file\":\"Broken.java\",\"reason\":\""), r.out());
        assertTrue(r.out().contains("\"file\":\"A \\\"q\\\".java\""), r.out());
        assertEquals(1, r.exit());
    }

    @Test
    void outputIsSortedByFileThenLineRegardlessOfArgumentOrder() throws Exception {
        writeFixtures();
        var a = run("check", "Many.java", "Broken.java", "A \"q\".java");
        var b = run("check", "A \"q\".java", "Broken.java", "Many.java");
        assertEquals(a.out(), b.out());
        var files = a.out().lines().skip(1).map(l -> l.split("\t")[0]).toList();
        var sorted = new ArrayList<>(files);
        sorted.sort(null);
        assertEquals(sorted, files);
    }

    @Test
    void twoRunsAreByteIdenticalInBothFormats() throws Exception {
        writeFixtures();
        for (var fmt : List.of("tsv", "json")) {
            for (var all : List.of(false, true)) {
                var args = new ArrayList<>(List.of("check", "--format", fmt));
                if (all) args.add("--all");
                args.addAll(List.of("Many.java", "Broken.java", "A \"q\".java"));
                var first = run(args.toArray(String[]::new));
                var second = run(args.toArray(String[]::new));
                assertEquals(1, first.exit(), first.toString());
                assertEquals(first, second, fmt + " all=" + all);
            }
        }
    }

    @Test
    void twoRunsInAGitRepoAreByteIdentical() throws Exception {
        git("init", "-q");
        Files.writeString(dir.resolve("Many.java"), MANY.replace("if (d > 0) return 1;", "return 1;"));
        Files.writeString(dir.resolve("Z.java"), MANY.replace("class Many", "class Z"));
        git("add", ".");
        git("-c", "user.name=t", "-c", "user.email=t@t", "commit", "-q", "-m", "base");
        Files.writeString(dir.resolve("Many.java"), MANY);
        Files.writeString(dir.resolve("Z.java"), MANY.replace("class Many", "class Z").replace("int quiet", "int quiet2"));
        Files.writeString(dir.resolve("New.java"), MANY.replace("class Many", "class New"));
        for (var fmt : List.of("tsv", "json")) {
            var first = run("check", "--format", fmt);
            assertEquals(1, first.exit(), first.toString());
            assertEquals(first, run("check", "--format", fmt));
        }
    }

    private void git(String... args) throws Exception {
        var cmd = new ArrayList<>(List.of("git"));
        cmd.addAll(List.of(args));
        var p = new ProcessBuilder(cmd).directory(dir.toFile()).redirectErrorStream(true).start();
        p.getInputStream().readAllBytes();
        assertEquals(0, p.waitFor());
    }

    private static final Pattern JSON_FLAG = Pattern.compile(
            "\\{\"kind\":\"flag\",\"file\":\"([^\"]*)\",\"method\":\"([^\"]*)\",\"line\":(\\d+),\"metric\":\"(\\w+)\","
                    + "\"before\":(null|\\d+),\"after\":(\\d+),\"rule\":\"([^\"]*)\",\"flagged\":true}");

    @Test
    void jsonAndTsvContainTheSameFlags() throws Exception {
        writeFixtures();
        Files.writeString(dir.resolve("Tangled.java"), Files.readString(Path.of("src/test/resources/fixtures/Tangled.java")));
        var paths = List.of("Many.java", "Tangled.java", "Broken.java");
        var tsvArgs = new ArrayList<>(List.of("check"));
        tsvArgs.addAll(paths);
        var jsonArgs = new ArrayList<>(List.of("check", "--format", "json"));
        jsonArgs.addAll(paths);
        var tsv = run(tsvArgs.toArray(String[]::new));
        var json = run(jsonArgs.toArray(String[]::new));
        assertEquals(tsv.exit(), json.exit());
        var fromTsv = tsv.out().lines().skip(1).filter(l -> !l.split("\t", -1)[1].isEmpty()).toList();
        var fromJson = new ArrayList<String>();
        var m = JSON_FLAG.matcher(json.out());
        while (m.find()) {
            var change = (m.group(5).equals("null") ? "" : m.group(5) + "→") + m.group(6);
            fromJson.add(String.join("\t", m.group(1), m.group(2), m.group(3), m.group(4), change, m.group(7)));
        }
        assertEquals(3, fromTsv.size(), tsv.out());
        assertEquals(fromTsv, fromJson);
        assertEquals(tsv.out().lines().filter(l -> l.contains("\tskipped\t")).count(),
                json.out().lines().filter(l -> l.contains("\"kind\":\"skipped\"")).count());
    }

    @Test
    void allShowsUnflaggedValuesAndDefaultNeverDoes() throws Exception {
        writeFixtures();
        var normal = run("check", "Many.java");
        assertFalse(normal.out().contains("quiet"), normal.out());
        var all = run("check", "--all", "Many.java");
        assertEquals("""
                file\tmethod\tline\tmetric\tchange\trule
                Many.java\tquiet\t2\tcognitive\t0\t(>15)
                Many.java\tquiet\t2\tcyclomatic\t1\t(>10)
                Many.java\tquiet\t2\tnesting\t0\t(>3)
                Many.java\tquiet\t2\texits\t1\t(>3)
                Many.java\tquiet\t2\tlength\t1\t(>30)
                Many.java\tquiet\t2\tparams\t1\t(>7)
                Many.java\tmany\t3\tcognitive\t10\t(>15)
                Many.java\tmany\t3\tcyclomatic\t5\t(>10)
                Many.java\tmany\t3\tnesting\t4\t>3
                Many.java\tmany\t3\texits\t2\t(>3)
                Many.java\tmany\t3\tlength\t6\t(>30)
                Many.java\tmany\t3\tparams\t8\t>7
                """, all.out());
        assertEquals(1, all.exit(), "exit code counts only fired rules");
        var json = run("check", "--all", "--format", "json", "Many.java");
        assertTrue(json.out().contains("\"method\":\"quiet\",\"line\":2,\"metric\":\"cognitive\",\"before\":null,"
                + "\"after\":0,\"rule\":\">15\",\"flagged\":false}"), json.out());
    }

    @Test
    void allOnQuietFileStillExitsZero() throws Exception {
        Files.writeString(dir.resolve("S.java"), "class S { int f() { return 1; } }\n");
        var r = run("check", "--all", "S.java");
        assertEquals(0, r.exit());
        assertTrue(r.out().contains("\tf\t"), r.out());
    }

    @Test
    void badFormatIsUsageError() {
        assertEquals(2, run("check", "--format", "xml").exit());
        assertEquals(2, run("check", "--format").exit());
    }

    /**
     * NFR-2: each TSV flag line is at most 40 tokens. No tokenizer offline, so this estimates ceil(code points / 3).
     * BPE tokenizers average about 4 characters per token on English and 3-4 on code and paths; 3 is the conservative
     * end. Each non-ASCII character ('→') counts as one code point here but may cost 1-2 tokens; one arrow per line
     * keeps that within the margin.
     */
    static int approxTokens(String line) {
        return (line.codePointCount(0, line.length()) + 2) / 3;
    }

    @Test
    void approxTokensRoundsUp() {
        assertEquals(1, approxTokens("a"));
        assertEquals(1, approxTokens("abc"));
        assertEquals(2, approxTokens("abc→"));
    }

    @Test
    void eachTsvFlagLineFitsFortyTokens() throws Exception {
        var pkg = dir.resolve("src/main/java/com/acme/billing");
        Files.createDirectories(pkg);
        var cls = "InvoiceReconciler";
        var src = MANY.replace("class Many", "class " + cls)
                .replace("int many(", "int reconcileOutstandingItems(")
                .replace("int quiet(", "int q(");
        Files.writeString(pkg.resolve(cls + ".java"), src);
        git("init", "-q");
        git("add", ".");
        git("-c", "user.name=t", "-c", "user.email=t@t", "commit", "-q", "-m", "base");
        // modified: the before→after change column is the longer form
        Files.writeString(pkg.resolve(cls + ".java"), src.replace("if (a > 0) {", "if (a > 0) { if (a > 1) { if (a > 2) a++; }")
                .replace("int h)", "int h, int i, int j)"));
        var r = run("check");
        var lines = r.out().lines().skip(1).toList();
        assertFalse(lines.isEmpty(), r.out());
        for (var l : lines) {
            assertTrue(l.startsWith("src/main/java/com/acme/billing/InvoiceReconciler.java\treconcileOutstandingItems"), l);
            assertTrue(l.contains("→"), l);
            assertTrue(approxTokens(l) <= 40, approxTokens(l) + " tokens: " + l);
        }
    }
}
