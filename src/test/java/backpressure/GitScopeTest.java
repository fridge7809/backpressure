package backpressure;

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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** End to end: real git repos in temp dirs, `check` with no paths uses the diff scope. */
class GitScopeTest {
    @TempDir Path repo;

    record Run(int exit, String out, String err) {}

    Run check(String... args) {
        var out = new ByteArrayOutputStream();
        var err = new ByteArrayOutputStream();
        var all = new ArrayList<String>(List.of("check"));
        all.addAll(List.of(args));
        int exit = Main.run(all.toArray(String[]::new), repo, new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8));
        return new Run(exit, out.toString(StandardCharsets.UTF_8), err.toString(StandardCharsets.UTF_8));
    }

    /**
     * A method with cognitive complexity 17 (over the threshold of 15), 21 lines long. Every other metric stays under
     * its default rule: cyclomatic 10, nesting 3, one exit, 11 statements, 2 parameters.
     */
    static String tangled(String name) {
        return "    int " + name + "(int[] xs, boolean f) {\n"
                + "        int n = 0;\n"
                + "        for (int x : xs) {\n"
                + "            if (x <= 0) continue;\n"
                + "            if (f && x > 10 || x == 7) {\n"
                + "                while (n < x) {\n"
                + "                    n++;\n"
                + "                }\n"
                + "            } else if (x == 5) {\n"
                + "                n--;\n"
                + "            } else {\n"
                + "                try {\n"
                + "                    n /= x;\n"
                + "                } catch (Exception e) {\n"
                + "                    n = 0;\n"
                + "                }\n"
                + "            }\n"
                + "        }\n"
                + "        int m = n;\n"
                + "        return f ? " + name + "(xs, false) : m;\n"
                + "    }\n";
    }

    /**
     * Same lines, cognitive complexity 17 -> 22: five direct recursive calls in the innermost statement. No other
     * metric changes.
     */
    static String harder(String tangled) {
        var name = tangled.substring(tangled.indexOf("int ") + 4, tangled.indexOf('('));
        var call = name + "(xs, false)";
        return tangled.replace("                    n++;\n",
                "                    n += " + String.join(" + ", java.util.Collections.nCopies(5, call)) + ";\n");
    }

    static String cls(String name, String... methods) {
        return "class " + name + " {\n" + String.join("\n", methods) + "}\n";
    }

    void git(String... args) throws Exception {
        var cmd = new ArrayList<String>(List.of("git", "-c", "user.name=t", "-c", "user.email=t@t", "-c", "commit.gpgsign=false"));
        cmd.addAll(List.of(args));
        var p = new ProcessBuilder(cmd).directory(repo.toFile()).redirectErrorStream(true).start();
        var text = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (p.waitFor() != 0) throw new IllegalStateException(String.join(" ", args) + ": " + text);
    }

    void write(String path, String content) throws IOException {
        var f = repo.resolve(path);
        Files.createDirectories(f.getParent());
        Files.writeString(f, content);
    }

    void init() throws Exception {
        git("init", "-q", "-b", "main");
    }

    void commit(String msg) throws Exception {
        git("add", "-A");
        git("commit", "-q", "-m", msg);
    }

    static String rows(String... rows) {
        return "file\tmethod\tline\tmetric\tchange\trule\n" + String.join("", rows);
    }

    @Test
    void onlyChangedMethodsAreEvaluatedIncludingUntrackedFiles() throws Exception {
        init();
        write("src/A.java", cls("A", tangled("a1"), tangled("a2"), tangled("a3")));
        write("src/B.java", cls("B", tangled("b1"), tangled("b2")));
        commit("base");
        // a1: unstaged edit; b2: staged edit; C.java untracked. a2, a3, b1 untouched.
        write("src/A.java", cls("A", harder(tangled("a1")), tangled("a2"), tangled("a3")));
        write("src/B.java", cls("B", tangled("b1"), harder(tangled("b2"))));
        git("add", "src/B.java");
        write("src/C.java", cls("C", tangled("c1")));
        var r = check();
        assertEquals(rows("src/A.java\ta1\t2\tcognitive\t17→22\t+5,>=8\n",
                "src/B.java\tb2\t24\tcognitive\t17→22\t+5,>=8\n",
                "src/C.java\tc1\t2\tcognitive\t17\t>15\n"), r.out(), r.err());
        assertEquals(1, r.exit());
    }

    @Test
    void noChangesPrintsOk() throws Exception {
        init();
        write("A.java", cls("A", tangled("a")));
        commit("base");
        var r = check();
        assertEquals("ok\n", r.out(), r.err());
        assertEquals(0, r.exit());
    }

    @Test
    void deletingLinesInsideAMethodCountsAsModified() throws Exception {
        init();
        write("A.java", cls("A", tangled("a").replace("        int m = n;\n", "        n++;\n        int m = n;\n"), tangled("b")));
        commit("base");
        write("A.java", cls("A", tangled("a"), tangled("b")));
        var a = backpressure.scope.DiffScope.resolve(repo, java.util.Optional.empty()).files().get(0);
        assertTrue(a.touches(2, 22), "a lost a line");
        assertTrue(!a.touches(24, 44), "b untouched");
    }

    @Test
    void baseRefIgnoresCommitsOnBaseAfterBranchPoint() throws Exception {
        init();
        write("A.java", cls("A", tangled("a")));
        write("B.java", cls("B", tangled("b")));
        commit("base");
        git("checkout", "-q", "-b", "feature");
        write("B.java", cls("B", harder(tangled("b"))));
        commit("feature edit");
        git("checkout", "-q", "main");
        write("A.java", cls("A", harder(tangled("a"))));
        commit("main moved on");
        git("checkout", "-q", "feature");
        var r = check("--base", "main");
        assertEquals(rows("B.java\tb\t2\tcognitive\t17→22\t+5,>=8\n"), r.out(), r.err());
        assertEquals("ok\n", check().out(), "default scope sees nothing: the feature edit is committed");
    }

    @Test
    void unknownBaseRefExitsTwo() throws Exception {
        init();
        write("A.java", cls("A", tangled("a")));
        commit("base");
        var r = check("--base", "nope");
        assertEquals(2, r.exit());
        assertEquals(1, r.err().lines().count(), r.err());
    }

    @Test
    void nonJavaFilesProduceNoOutput() throws Exception {
        init();
        write("A.kt", "fun a() = 1\n");
        commit("base");
        write("A.kt", "fun a() = 2 +\n");
        write("pom.xml", "<project/>\n");
        write("notes.txt", "hi\n");
        var r = check();
        assertEquals("ok\n", r.out(), r.err());
        assertEquals(0, r.exit());
    }

    @Test
    void excludedPathsAndGeneratedFilesAreNotAnalyzed() throws Exception {
        init();
        write("x/generated/G.java", cls("G", tangled("g")));
        write("build/B.java", cls("B", tangled("b")));
        write("m/target/T.java", cls("T", tangled("t")));
        write("Ann.java", "@javax.annotation.processing.Generated(\"x\")\n" + cls("Ann", tangled("a")));
        write("Ann2.java", "import lombok.Generated;\n@Generated\n" + cls("Ann2", tangled("a")));
        write("y/generated/X.java", "class {");
        var r = check();
        assertEquals("ok\n", r.out(), r.err());
    }

    @Test
    void syntaxErrorIsSkippedOthersStillAnalyzed() throws Exception {
        init();
        write("Bad.java", "class Bad { void x( }\n");
        write("Good.java", cls("Good", tangled("g")));
        var r = check();
        assertEquals(1, r.exit());
        assertTrue(r.out().startsWith(rows("Bad.java\t\t\tskipped\t")), r.out());
        assertTrue(r.out().endsWith("Good.java\tg\t2\tcognitive\t17\t>15\n"), r.out());
    }

    @Test
    void outsideGitRepoWithoutPathsExitsTwoWithOneLineError() {
        var r = check();
        assertEquals(2, r.exit());
        assertEquals("", r.out());
        assertEquals(1, r.err().lines().count(), r.err());
        assertTrue(r.err().contains("not a git repository"), r.err());
    }

    @Test
    void subdirectoryCwdReportsPathsRelativeToCwd() throws Exception {
        init();
        write("README", "x\n");
        commit("base");
        write("sub/A.java", cls("A", tangled("a")));
        write("other/O.java", cls("O", tangled("o")));
        repo = repo.resolve("sub");
        assertEquals(rows("../other/O.java\to\t2\tcognitive\t17\t>15\n", "A.java\ta\t2\tcognitive\t17\t>15\n"), check().out());
    }

    @Test
    void repoWithoutCommitsTreatsEverythingAsNew() throws Exception {
        init();
        write("A.java", cls("A", tangled("a")));
        assertEquals(rows("A.java\ta\t2\tcognitive\t17\t>15\n"), check().out());
    }

    @Test
    void scopeExposesBaseRevisionAndBaseContentsForDeltas() throws Exception {
        init();
        write("src/A.java", "class A {}\n");
        write("B.java", "class B {}\n");
        commit("base");
        write("src/A.java", "class A { int x; }\n");
        write("New.java", "class New {}\n");
        var scope = backpressure.scope.DiffScope.resolve(repo, java.util.Optional.empty());
        assertTrue(scope.baseRevision().isPresent());
        assertEquals(List.of("New.java", "src/A.java"), scope.files().stream().map(f -> f.repoPath()).toList());
        assertTrue(scope.files().get(0).isNew());
        assertEquals(List.of(new backpressure.scope.LineRange(1, 1)), scope.files().get(1).changedLines());
        var base = scope.baseContents(List.of("src/A.java", "New.java", "B.java"));
        assertEquals(java.util.Map.of("src/A.java", "class A {}\n", "B.java", "class B {}\n"), base);
    }

    @Test
    void explicitPathsAnalyzeWholeFileAgainstBase() throws Exception {
        init();
        write("A.java", cls("A", tangled("a")));
        commit("base");
        assertEquals("ok\n", check("A.java").out(), "unchanged against the base");
        write("A.java", cls("A", harder(tangled("a")), tangled("b")));
        assertEquals(rows("A.java\ta\t2\tcognitive\t17→22\t+5,>=8\n", "A.java\tb\t24\tcognitive\t17\t>15\n"),
                check("A.java").out(), "whole file: b is new, a is compared with its base");
    }
}
