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
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** End to end: the fragmentation counter-signal (FR-5, AC-6, issue 07). */
class FragmentationTest {
    @TempDir Path repo;

    static final String HEADER = "file\tmethod\tline\tmetric\tchange\trule\n";

    /** A private helper with cognitive complexity {@code cc}: {@code cc} sequential ifs. */
    static String helper(String name, int cc) {
        var ifs = "        if (x > 0) x--;\n".repeat(cc);
        return "    private int " + name + "(int x) {\n" + ifs + "        return x + 1;\n    }\n";
    }

    /** {@code run} calls h1..hn once each, in one statement. */
    static String caller(int n) {
        var sum = IntStream.rangeClosed(1, n).mapToObj(i -> "h" + i + "(a)").collect(Collectors.joining(" + "));
        return "    int run(int a) {\n        return " + sum + ";\n    }\n";
    }

    static String helpers(int n, int cc) {
        return IntStream.rangeClosed(1, n).mapToObj(i -> helper("h" + i, cc)).collect(Collectors.joining());
    }

    static String cls(String... members) {
        return "class A {\n" + String.join("", members) + "}\n";
    }

    record Run(int exit, String out) {}

    Run check(String... args) {
        var out = new ByteArrayOutputStream();
        var all = new ArrayList<String>(List.of("check"));
        all.addAll(List.of(args));
        var ps = new PrintStream(out, true, StandardCharsets.UTF_8);
        int exit = Main.run(all.toArray(String[]::new), repo, ps, ps);
        return new Run(exit, out.toString(StandardCharsets.UTF_8));
    }

    void git(String... args) throws Exception {
        var cmd = new ArrayList<String>(List.of("git", "-c", "user.name=t", "-c", "user.email=t@t", "-c", "commit.gpgsign=false"));
        cmd.addAll(List.of(args));
        var p = new ProcessBuilder(cmd).directory(repo.toFile()).redirectErrorStream(true).start();
        var text = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (p.waitFor() != 0) throw new IllegalStateException(String.join(" ", args) + ": " + text);
    }

    /** Commits {@code base} as A.java (no A.java when null), then writes {@code current}. */
    void change(String base, String current) throws Exception {
        git("init", "-q", "-b", "main");
        Files.writeString(repo.resolve("README"), "x\n");
        if (base != null) Files.writeString(repo.resolve("A.java"), base);
        git("add", "-A");
        git("commit", "-q", "-m", "base");
        Files.writeString(repo.resolve("A.java"), current);
        if (base == null) git("add", "A.java");
    }

    /** The cognitive-20 original: 20 sequential ifs. */
    static final String ORIGINAL = cls("    int run(int a) {\n" + "        if (a > 0) a--;\n".repeat(20) + "        return a;\n    }\n");

    static final String DEFAULT_RULE = ">=5 helpers,cc<=3";

    static String flag(int n, String rule) {
        return "A.java\trun\t2\tfragmentation\t" + n + " helpers\t" + rule + "\n";
    }

    @Test
    void splittingCognitive20IntoSixHelpersIsFlagged() throws Exception {
        change(ORIGINAL, cls(caller(6), helpers(6, 3)));
        var r = check();
        assertEquals(HEADER + flag(6, DEFAULT_RULE), r.out());
        assertEquals(1, r.exit());
    }

    @Test
    void jsonRowNamesCallerAndCount() throws Exception {
        change(ORIGINAL, cls(caller(6), helpers(6, 0)));
        assertEquals("[\n{\"kind\":\"flag\",\"file\":\"A.java\",\"method\":\"run\",\"line\":2,\"metric\":\"fragmentation\","
                + "\"before\":null,\"after\":6,\"rule\":\">=5 helpers,cc<=3\",\"flagged\":true}\n]\n", check("--format", "json").out());
    }

    @Test
    void brandNewCodeIsFlagged() throws Exception {
        change(null, cls(caller(6), helpers(6, 1)));
        assertEquals(HEADER + flag(6, DEFAULT_RULE), check().out());
    }

    @Test
    void explicitPathOutsideGitIsFlagged() throws Exception {
        Files.writeString(repo.resolve("A.java"), cls(caller(5), helpers(5, 0)));
        assertEquals(HEADER + flag(5, DEFAULT_RULE), check("A.java").out());
    }

    @Test
    void fourHelpersAreUnderDefaultN() throws Exception {
        change(ORIGINAL, cls(caller(4), helpers(4, 0)));
        assertEquals(new Run(0, "ok\n"), check());
    }

    @Test
    void helperWithCognitiveAboveKDoesNotCount() throws Exception {
        change(ORIGINAL, cls(caller(5), helpers(4, 0), helper("h5", 4)));
        assertEquals(new Run(0, "ok\n"), check());
    }

    @Test
    void helperCalledTwiceDoesNotCount() throws Exception {
        var twice = "    int run(int a) {\n        return h1(a) + h1(a) + h2(a) + h3(a) + h4(a) + h5(a);\n    }\n";
        change(ORIGINAL, cls(twice, helpers(5, 0)));
        assertEquals(new Run(0, "ok\n"), check());
    }

    @Test
    void helperAlsoCalledFromAnotherMethodDoesNotCount() throws Exception {
        change(ORIGINAL, cls(caller(5), helpers(5, 0), "    int other() {\n        return h5(1);\n    }\n"));
        assertEquals(new Run(0, "ok\n"), check());
    }

    @Test
    void helperPassedAsMethodReferenceDoesNotCount() throws Exception {
        var ref = "    java.util.function.IntUnaryOperator other() {\n        return this::h5;\n    }\n";
        change(ORIGINAL, cls(caller(5), helpers(5, 0), ref));
        assertEquals(new Run(0, "ok\n"), check());
    }

    @Test
    void overloadWithDifferentArgumentCountIsNotACaller() throws Exception {
        // other() calls h5(), a different method: h5(int) still has exactly one caller
        var overload = "    private int h5() {\n        return 0;\n    }\n";
        var other = "    int other() {\n        return h5();\n    }\n";
        change(ORIGINAL, cls(caller(5), helpers(5, 0), overload, other));
        assertEquals(HEADER + flag(5, DEFAULT_RULE), check().out());
    }

    @Test
    void callFromLambdaInsideCallerCounts() throws Exception {
        var lambda = "    int run(int a) {\n        java.util.function.IntSupplier s = () -> h5(a);\n"
                + "        return h1(a) + h2(a) + h3(a) + h4(a) + s.getAsInt();\n    }\n";
        change(ORIGINAL, cls(lambda, helpers(5, 0)));
        assertEquals(HEADER + flag(5, DEFAULT_RULE), check().out());
    }

    @Test
    void existingHelpersAndNonPrivateMethodsDoNotCount() throws Exception {
        // h1 existed before; h5 is package-private: only h2..h4 are new private helpers
        var pkgPrivate = "    int h5(int x) {\n        return x;\n    }\n";
        change(cls(caller(1), helper("h1", 0)), cls(caller(5), helpers(4, 0), pkgPrivate));
        assertEquals(new Run(0, "ok\n"), check());
    }

    @Test
    void chainedHelpersAttributeToTopCaller() throws Exception {
        // run -> h1 -> h2 -> h3 and run -> h4 -> h5: all five belong to run
        var chain = cls("    int run(int a) {\n        return h1(a) + h4(a);\n    }\n",
                "    private int h1(int x) {\n        return h2(x);\n    }\n",
                "    private int h2(int x) {\n        return h3(x);\n    }\n",
                helper("h3", 0),
                "    private int h4(int x) {\n        return h5(x);\n    }\n",
                helper("h5", 0));
        change(ORIGINAL, chain);
        assertEquals(HEADER + flag(5, DEFAULT_RULE), check().out());
    }

    @Test
    void configNAndKChangeWhenItFires() throws Exception {
        change(ORIGINAL, cls(caller(4), helpers(4, 4)));
        assertEquals(new Run(0, "ok\n"), check());
        Files.writeString(repo.resolve("bp.properties"), "fragmentation.helpers=4\nfragmentation.maxCognitive=4\n");
        assertEquals(HEADER + flag(4, ">=4 helpers,cc<=4"), check("--config", "bp.properties").out());
        Files.writeString(repo.resolve("bp.properties"), "fragmentation.helpers=4\n");
        assertEquals(new Run(0, "ok\n"), check("--config", "bp.properties"));
    }
}
