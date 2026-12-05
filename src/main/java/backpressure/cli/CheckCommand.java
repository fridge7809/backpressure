package backpressure.cli;

import backpressure.metrics.MethodMetrics;
import backpressure.parse.JavaParser;
import backpressure.parse.UnparseableException;
import backpressure.report.Finding;
import backpressure.report.TsvReport;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** `check <paths>`: measure every method in the given files and flag those over threshold. */
final class CheckCommand {
    /** Hard-coded until ticket 06 adds config layering. */
    static final int COGNITIVE_THRESHOLD = 15;

    record Options(List<String> paths) {
        static Options parse(String[] args) throws UsageException {
            var paths = new ArrayList<String>();
            for (var a : args) {
                if (a.startsWith("-")) throw new UsageException("unknown option: " + a + "\n" + Main.USAGE);
                paths.add(a);
            }
            if (paths.isEmpty()) throw new UsageException("check needs at least one file\n" + Main.USAGE);
            return new Options(List.copyOf(paths));
        }
    }

    private CheckCommand() {}

    static int run(Options options, PrintStream out) throws UsageException {
        var findings = new ArrayList<Finding>();
        for (var path : options.paths()) {
            String source;
            try {
                source = Files.readString(Path.of(path));
            } catch (IOException e) {
                throw new UsageException("cannot read " + path + ": " + e.getMessage());
            }
            try {
                for (var m : JavaParser.parse(path, source).methods()) {
                    int cognitive = MethodMetrics.compute(m).cognitive();
                    if (cognitive > COGNITIVE_THRESHOLD) {
                        findings.add(new Finding.Flag(path, m.name(), m.line(), "cognitive", cognitive, COGNITIVE_THRESHOLD));
                    }
                }
            } catch (UnparseableException e) {
                findings.add(new Finding.Skipped(path, e.getMessage()));
            }
        }
        findings.sort(Comparator.comparing(Finding::file)); // stable: keeps source order within a file
        TsvReport.write(findings, out);
        return findings.isEmpty() ? 0 : 1;
    }
}
