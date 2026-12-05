package backpressure;

import static org.junit.jupiter.api.Assertions.assertEquals;

import backpressure.cli.Main;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** End to end: modified methods are compared with their base version (FR-2, issue 03). */
class BaselineTest {
    @TempDir Path repo;

    static final String HEADER = "file\tmethod\tline\tmetric\tchange\trule\n";

    /**
     * A method whose cognitive complexity is exactly {@code k}: one statement with k direct recursive calls. Every
     * other metric stays at its minimum (cyclomatic 1, nesting 0, one exit, 3 statements), so only cognitive can flag.
     */
    static String calls(String signature, int k) {
        var name = signature.substring(0, signature.indexOf('('));
        var params = signature.substring(signature.indexOf('(') + 1, signature.length() - 1);
        var args = params.isBlank() ? List.<String>of()
                : java.util.Arrays.stream(params.split(",")).map(p -> p.trim().split(" ")[1]).toList();
        var call = name + "(" + String.join(", ", args) + ")";
        var sum = k == 0 ? "0" : String.join(" + ", java.util.Collections.nCopies(k, call));
        return "    int " + signature + " {\n        int n = 0;\n        n += " + sum + ";\n        return n;\n    }\n";
    }

    static String cls(String... methods) {
        return "class A {\n" + String.join("\n", methods) + "}\n";
    }

    record Run(int exit, String out) {}

    Run check(String... args) {
        var out = new ByteArrayOutputStream();
        var err = new ByteArrayOutputStream();
        var all = new ArrayList<String>(List.of("check"));
        all.addAll(List.of(args));
        int exit = Main.run(all.toArray(String[]::new), repo, new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8));
        return new Run(exit, out.toString(StandardCharsets.UTF_8) + err.toString(StandardCharsets.UTF_8));
    }

    void git(String... args) throws Exception {
        var cmd = new ArrayList<String>(List.of("git", "-c", "user.name=t", "-c", "user.email=t@t", "-c", "commit.gpgsign=false"));
        cmd.addAll(List.of(args));
        var p = new ProcessBuilder(cmd).directory(repo.toFile()).redirectErrorStream(true).start();
        var text = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (p.waitFor() != 0) throw new IllegalStateException(String.join(" ", args) + ": " + text);
    }

    /** Commits {@code base} as A.java, then writes {@code current} to the working tree. */
    void change(String base, String current) throws Exception {
        git("init", "-q", "-b", "main");
        Files.writeString(repo.resolve("A.java"), base);
        git("add", "-A");
        git("commit", "-q", "-m", "base");
        Files.writeString(repo.resolve("A.java"), current);
    }

    @Test
    void riseFrom10To25IsFlaggedWithBeforeAndAfter() throws Exception {
        change(cls(calls("m()", 10)), cls(calls("m()", 25)));
        var r = check();
        assertEquals(HEADER + "A.java\tm\t2\tcognitive\t10→25\t+5,>=8\n", r.out());
        assertEquals(1, r.exit());
    }

    @Test
    void riseUnderDeadBandIsQuiet() throws Exception {
        change(cls(calls("m()", 40)), cls(calls("m()", 41)));
        assertEquals(new Run(0, "ok\n"), check());
    }

    @Test
    void godMethodGainingAParameterIsPairedAndQuiet() throws Exception {
        change(cls(calls("m(int a)", 80)), cls(calls("m(int a, String b)", 81)));
        assertEquals(new Run(0, "ok\n"), check());
    }

    @Test
    void tinyMethodRiseStaysUnderFloor() throws Exception {
        change(cls(calls("m()", 1)), cls(calls("m()", 7)));
        assertEquals(new Run(0, "ok\n"), check());
    }

    @Test
    void decreaseNeverAppears() throws Exception {
        change(cls(calls("m()", 40)), cls(calls("m()", 20)));
        assertEquals(new Run(0, "ok\n"), check());
    }

    @Test
    void changedOverloadIsPairedWithItsOwnBaseVersion() throws Exception {
        // base: m(int) at 18, m(String) at 2. Only m(String) changes, 2 -> 16.
        // Paired by type: +14, flagged as 2→16. Paired with m(int) it would be a decrease and stay quiet.
        var mInt = calls("m(int a)", 18);
        change(cls(mInt, calls("m(String s)", 2)), cls(mInt, calls("m(String s)", 16)));
        var r = check();
        assertEquals(HEADER + "A.java\tm\t" + (mInt.lines().count() + 3) + "\tcognitive\t2→16\t+5,>=8\n", r.out());
    }

    @Test
    void renamedMethodIsNew() throws Exception {
        change(cls(calls("old()", 16)), cls(calls("renamed()", 17)));
        assertEquals(HEADER + "A.java\trenamed\t2\tcognitive\t17\t>15\n", check().out());
    }

    @Test
    void unparseableBaseTreatsMethodsAsNewWithOneNote() throws Exception {
        change("class A { void x( }\n", cls(calls("m()", 16), calls("q()", 17)));
        var r = check();
        assertEquals(HEADER
                + "A.java\t\t\tnote\tbase unparseable, methods treated as new\t\n"
                + "A.java\tm\t2\tcognitive\t16\t>15\n"
                + "A.java\tq\t" + (calls("m()", 16).lines().count() + 3) + "\tcognitive\t17\t>15\n", r.out());
        assertEquals(1, r.exit());
    }

    @Test
    void unparseableBaseWithNothingFlaggedStillPrintsNoteButExitsZero() throws Exception {
        change("class A { void x( }\n", cls(calls("m()", 3)));
        assertEquals(new Run(0, HEADER + "A.java\t\t\tnote\tbase unparseable, methods treated as new\t\n"), check());
    }

    @Test
    void explicitPathsWithoutGitTreatEveryMethodAsNew() throws Exception {
        Files.writeString(repo.resolve("A.java"), cls(calls("m()", 16), calls("q()", 3)));
        assertEquals(HEADER + "A.java\tm\t2\tcognitive\t16\t>15\n", check("A.java").out());
    }
}
