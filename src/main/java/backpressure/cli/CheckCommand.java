package backpressure.cli;

import backpressure.baseline.Baseline;
import backpressure.baseline.Fragmentation;
import backpressure.parse.JavaParser;
import backpressure.parse.MethodUnit;
import backpressure.parse.Parallel;
import backpressure.parse.UnparseableException;
import backpressure.report.Finding;
import backpressure.report.TsvReport;
import backpressure.config.Config;
import backpressure.rules.Rules;
import backpressure.scope.DiffScope;
import backpressure.scope.ScopeException;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import backpressure.report.JsonReport;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * `check [--base <ref>] [paths]`: with paths, measure every method in those files; without, measure only the methods
 * added or modified relative to the diff base. Each method is compared with its base version when there is one
 * (FR-2), and flagged by {@link Rules} (FR-3).
 */
final class CheckCommand {
    static final String BASE_UNPARSEABLE = "base unparseable, methods treated as new";

    private static final Pattern GENERATED = Pattern.compile("@(?:[\\w$]+\\.)*Generated\\b");

    enum Format { TSV, JSON }

    /** @param all print every metric of every method in scope, flagged or not (FR-3, for humans) */
    record Options(Optional<String> base, List<String> paths, Optional<String> config, Format format, boolean all) {
        static Options parse(String[] args) throws UsageException {
            var paths = new ArrayList<String>();
            Optional<String> base = Optional.empty();
            Optional<String> config = Optional.empty();
            var format = Format.TSV;
            boolean all = false;
            for (int i = 0; i < args.length; i++) {
                var a = args[i];
                if (a.equals("--base")) {
                    if (i + 1 == args.length) throw new UsageException("--base needs a ref\n" + Main.USAGE);
                    base = Optional.of(args[++i]);
                } else if (a.equals(ConfigOption.FLAG)) {
                    config = Optional.of(ConfigOption.value(args, i++));
                } else if (a.equals("--format")) {
                    var f = i + 1 == args.length ? "" : args[++i];
                    if (!f.equals("tsv") && !f.equals("json")) throw new UsageException("--format needs tsv or json\n" + Main.USAGE);
                    format = Format.valueOf(f.toUpperCase(java.util.Locale.ROOT));
                } else if (a.equals("--all")) {
                    all = true;
                } else if (a.startsWith("-")) {
                    throw new UsageException("unknown option: " + a + "\n" + Main.USAGE);
                } else {
                    paths.add(a);
                }
            }
            return new Options(base, List.copyOf(paths), config, format, all);
        }
    }

    /**
     * A file to measure, the name to show for it, which of its methods count, and its repo path when it is inside a
     * git repo (the key for base contents and, later, per-path config).
     */
    private record Target(String display, Path file, Predicate<MethodUnit> inScope, Optional<String> repoPath) {}

    private record Plan(List<Target> targets, Map<String, String> baseContents, Optional<Path> gitDir) {}

    private CheckCommand() {}

    /** @param home home directory for the machine-wide config layer; empty skips it */
    static int run(Options options, Path cwd, Optional<Path> home, PrintStream out) throws UsageException {
        var plan = plan(options, cwd);
        var rules = ConfigOption.load(options.config(), cwd, plan.gitDir(), home);
        var findings = new ArrayList<Finding>();
        for (var perFile : Parallel.map(plan.targets(), t -> measure(t, plan, rules, options))) findings.addAll(perFile);
        findings.sort(Finding.ORDER);
        switch (options.format()) {
            case TSV -> TsvReport.write(findings, out);
            case JSON -> JsonReport.write(findings, out);
        }
        return findings.stream().anyMatch(f -> f instanceof Finding.Skipped || f instanceof Finding.Fragmentation || f instanceof Finding.Flag x && x.fired()) ? 1 : 0;
    }

    /** Reads, parses, and measures one file. Runs on a pool thread, so it touches no shared mutable state. */
    private static List<Finding> measure(Target t, Plan plan, Config rules, Options options) throws UsageException {
        try {
            return measureFile(t, plan, rules, options);
        } catch (RuntimeException | StackOverflowError e) { // NFR-5: a parser or metric crash on one file loses only that file
            return List.of(new Finding.Skipped(t.display(), JavaParser.crashReason(e)));
        }
    }

    private static List<Finding> measureFile(Target t, Plan plan, Config rules, Options options) throws UsageException {
        var findings = new ArrayList<Finding>();
        if (rules.excluded(t.repoPath().orElse(Config.NO_REPO_PATH))) return findings;
        String source;
        try {
            source = Files.readString(t.file());
        } catch (IOException e) {
            // An explicit path is the user's input: a usage error. A diff-scope file that vanished or became
            // unreadable mid-run is just one file the run could not measure.
            if (!options.paths().isEmpty()) throw new UsageException("cannot read " + t.display() + ": " + e.getMessage());
            findings.add(new Finding.Skipped(t.display(), "cannot read: " + e.getMessage()));
            return findings;
        }
        if (options.paths().isEmpty() && GENERATED.matcher(source).find()) return findings;
        List<MethodUnit> current;
        List<MethodUnit> inScope;
        try {
            current = JavaParser.parse(t.display(), source).methods();
            inScope = current.stream().filter(t.inScope()).toList();
        } catch (UnparseableException e) {
            findings.add(new Finding.Skipped(t.display(), e.getMessage()));
            return findings;
        }
        List<MethodUnit> base = List.of();
        var baseSource = t.repoPath().map(plan.baseContents()::get);
        if (baseSource.isPresent() && !inScope.isEmpty()) {
            try {
                base = JavaParser.parse(t.display(), baseSource.get()).methods();
            } catch (UnparseableException e) {
                findings.add(new Finding.Note(t.display(), BASE_UNPARSEABLE));
            }
        }
        findings.addAll(Baseline.flags(t.display(), inScope, base, (p, m) -> rules.ruleFor(t.repoPath().orElse(Config.NO_REPO_PATH), m),
                options.all()));
        if (!inScope.isEmpty()) { // a file with no changed method has no new helpers
            findings.addAll(Fragmentation.flags(t.display(), current, base, rules.fragmentationHelpers(),
                    rules.fragmentationMaxCognitive()));
        }
        return findings;
    }

    private static Plan plan(Options options, Path cwd) throws UsageException {
        Optional<DiffScope> scope;
        try {
            scope = Optional.of(DiffScope.resolve(cwd, options.base()));
        } catch (ScopeException e) {
            // Explicit paths outside a repo have no base: every method is new.
            if (options.paths().isEmpty() || options.base().isPresent()) throw new UsageException(e.getMessage());
            scope = Optional.empty();
        }
        List<Target> targets;
        if (!options.paths().isEmpty()) {
            var root = scope.map(DiffScope::root);
            targets = options.paths().stream().map(p -> new Target(p, cwd.resolve(p), m -> true, root.flatMap(r -> repoPath(r, cwd.resolve(p))))).toList();
        } else {
            Path base = realPath(cwd); // the root git reports is resolved (macOS: /var -> /private/var)
            targets = scope.orElseThrow().files().stream().map(f -> new Target(
                    base.relativize(f.file()).toString().replace('\\', '/'), f.file(),
                    (Predicate<MethodUnit>) m -> f.touches(m.line(), m.endLine()), Optional.of(f.repoPath()))).toList();
        }
        if (scope.isEmpty()) return new Plan(targets, Map.of(), Optional.empty());
        try {
            return new Plan(targets, scope.get().baseContents(targets.stream().flatMap(t -> t.repoPath().stream()).toList()),
                    Optional.of(scope.get().gitDir()));
        } catch (ScopeException e) {
            throw new UsageException(e.getMessage());
        }
    }

    private static Optional<String> repoPath(Path root, Path file) {
        try {
            var real = file.toRealPath();
            return real.startsWith(root) ? Optional.of(root.relativize(real).toString().replace('\\', '/')) : Optional.empty();
        } catch (IOException e) {
            return Optional.empty(); // unreadable: reported when the file is read
        }
    }

    private static Path realPath(Path p) throws UsageException {
        try {
            return p.toRealPath();
        } catch (IOException e) {
            throw new UsageException("cannot resolve " + p + ": " + e.getMessage());
        }
    }
}
