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

    /** A method whose cognitive complexity is exactly {@code k}: k sequential top-level ifs. */
    static String ifs(String signature, int k) {
        var sb = new StringBuilder("    int " + signature + " {\n        int n = 0;\n");
        for (int i = 0; i < k; i++) sb.append("        if (n == ").append(i).append(") n++;\n");
        return sb.append("        return n;\n    }\n").toString();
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
        change(cls(ifs("m()", 10)), cls(ifs("m()", 25)));
        var r = check();
        assertEquals(HEADER + "A.java\tm\t2\tcognitive\t10→25\t+5,>=8\n", r.out());
        assertEquals(1, r.exit());
    }

    @Test
    void riseUnderDeadBandIsQuiet() throws Exception {
        change(cls(ifs("m()", 40)), cls(ifs("m()", 41)));
        assertEquals(new Run(0, "ok\n"), check());
    }

    @Test
    void godMethodGainingAParameterIsPairedAndQuiet() throws Exception {
        change(cls(ifs("m(int a)", 80)), cls(ifs("m(int a, String b)", 81)));
        assertEquals(new Run(0, "ok\n"), check());
    }

    @Test
    void tinyMethodRiseStaysUnderFloor() throws Exception {
        change(cls(ifs("m()", 1)), cls(ifs("m()", 7)));
        assertEquals(new Run(0, "ok\n"), check());
    }

    @Test
    void decreaseNeverAppears() throws Exception {
        change(cls(ifs("m()", 40)), cls(ifs("m()", 20)));
        assertEquals(new Run(0, "ok\n"), check());
    }

    @Test
    void changedOverloadIsPairedWithItsOwnBaseVersion() throws Exception {
        // base: m(int) at 18, m(String) at 2. Only m(String) changes, 2 -> 16.
        // Paired by type: +14, flagged as 2→16. Paired with m(int) it would be a decrease and stay quiet.
        var mInt = ifs("m(int a)", 18);
        change(cls(mInt, ifs("m(String s)", 2)), cls(mInt, ifs("m(String s)", 16)));
        var r = check();
        assertEquals(HEADER + "A.java\tm\t" + (mInt.lines().count() + 3) + "\tcognitive\t2→16\t+5,>=8\n", r.out());
    }

    @Test
    void renamedMethodIsNew() throws Exception {
        change(cls(ifs("old()", 16)), cls(ifs("renamed()", 17)));
        assertEquals(HEADER + "A.java\trenamed\t2\tcognitive\t17\t>15\n", check().out());
    }

    @Test
    void unparseableBaseTreatsMethodsAsNewWithOneNote() throws Exception {
        change("class A { void x( }\n", cls(ifs("m()", 16), ifs("q()", 17)));
        var r = check();
        assertEquals(HEADER
                + "A.java\t\t\tnote\tbase unparseable, methods treated as new\t\n"
                + "A.java\tm\t2\tcognitive\t16\t>15\n"
                + "A.java\tq\t" + (ifs("m()", 16).lines().count() + 3) + "\tcognitive\t17\t>15\n", r.out());
        assertEquals(1, r.exit());
    }

    @Test
    void unparseableBaseWithNothingFlaggedStillPrintsNoteButExitsZero() throws Exception {
        change("class A { void x( }\n", cls(ifs("m()", 3)));
        assertEquals(new Run(0, HEADER + "A.java\t\t\tnote\tbase unparseable, methods treated as new\t\n"), check());
    }

    @Test
    void explicitPathsWithoutGitTreatEveryMethodAsNew() throws Exception {
        Files.writeString(repo.resolve("A.java"), cls(ifs("m()", 16), ifs("q()", 3)));
        assertEquals(HEADER + "A.java\tm\t2\tcognitive\t16\t>15\n", check("A.java").out());
    }
}
