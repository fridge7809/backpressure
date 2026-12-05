package backpressure.cli;

import backpressure.metrics.Metric;
import backpressure.metrics.MethodMetrics;
import backpressure.parse.JavaParser;
import backpressure.parse.MethodUnit;
import backpressure.parse.UnparseableException;
import backpressure.report.Finding;
import backpressure.report.TsvReport;
import backpressure.scope.ChangedFile;
import backpressure.scope.DiffScope;
import backpressure.scope.ScopeException;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * `check [--base <ref>] [paths]`: with paths, measure every method in those files; without, measure only the methods
 * added or modified relative to the diff base. Flags those over threshold.
 */
final class CheckCommand {
    /** Hard-coded until ticket 06 adds config layering. */
    static final int COGNITIVE_THRESHOLD = 15;

    private static final Pattern GENERATED = Pattern.compile("@(?:[\\w$]+\\.)*Generated\\b");

    record Options(Optional<String> base, List<String> paths) {
        static Options parse(String[] args) throws UsageException {
            var paths = new ArrayList<String>();
            Optional<String> base = Optional.empty();
            for (int i = 0; i < args.length; i++) {
                var a = args[i];
                if (a.equals("--base")) {
                    if (i + 1 == args.length) throw new UsageException("--base needs a ref\n" + Main.USAGE);
                    base = Optional.of(args[++i]);
                } else if (a.startsWith("-")) {
                    throw new UsageException("unknown option: " + a + "\n" + Main.USAGE);
                } else {
                    paths.add(a);
                }
            }
            return new Options(base, List.copyOf(paths));
        }
    }

    /** A file to measure, the name to show for it, and which of its methods count. */
    private record Target(String display, Path file, Predicate<MethodUnit> inScope) {}

    private CheckCommand() {}

    static int run(Options options, Path cwd, PrintStream out) throws UsageException {
        var findings = new ArrayList<Finding>();
        for (var t : targets(options, cwd)) {
            String source;
            try {
                source = Files.readString(t.file());
            } catch (IOException e) {
                throw new UsageException("cannot read " + t.display() + ": " + e.getMessage());
            }
            if (options.paths().isEmpty() && GENERATED.matcher(source).find()) continue;
            try {
                for (var m : JavaParser.parse(t.display(), source).methods()) {
                    if (!t.inScope().test(m)) continue;
                    int cognitive = MethodMetrics.compute(m).get(Metric.COGNITIVE);
                    if (cognitive > COGNITIVE_THRESHOLD) {
                        findings.add(new Finding.Flag(t.display(), m.name(), m.line(), "cognitive", cognitive, COGNITIVE_THRESHOLD));
                    }
                }
            } catch (UnparseableException e) {
                findings.add(new Finding.Skipped(t.display(), e.getMessage()));
            }
        }
        findings.sort(Comparator.comparing(Finding::file)); // stable: keeps source order within a file
        TsvReport.write(findings, out);
        return findings.isEmpty() ? 0 : 1;
    }

    private static List<Target> targets(Options options, Path cwd) throws UsageException {
        if (!options.paths().isEmpty()) {
            return options.paths().stream().map(p -> new Target(p, cwd.resolve(p), m -> true)).toList();
        }
        DiffScope scope;
        try {
            scope = DiffScope.resolve(cwd, options.base());
        } catch (ScopeException e) {
            throw new UsageException(e.getMessage());
        }
        Path base;
        try {
            base = cwd.toRealPath(); // the root git reports is resolved (macOS: /var -> /private/var)
        } catch (IOException e) {
            throw new UsageException("cannot resolve " + cwd + ": " + e.getMessage());
        }
        return scope.files().stream().map((ChangedFile f) -> new Target(
                base.relativize(f.file()).toString().replace('\\', '/'), f.file(),
                m -> f.touches(m.line(), m.endLine()))).toList();
    }
}
