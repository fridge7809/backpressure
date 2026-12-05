package backpressure;

import static org.junit.jupiter.api.Assertions.assertEquals;

import backpressure.cli.Main;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class CheckCommandTest {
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
        var r = run("check", DIR + "Tangled.java");
        assertEquals("file\tmethod\tline\tmetric\tafter\tthreshold\n"
                + DIR + "Tangled.java\ttangled\t4\tcognitive\t17\t15\n", r.out());
        assertEquals(1, r.exit());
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
        assertEquals(2, run("check").exit());
    }
}
