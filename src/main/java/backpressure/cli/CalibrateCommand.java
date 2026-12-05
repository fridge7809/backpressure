package backpressure.cli;

import backpressure.calibrate.Calibration;
import backpressure.calibrate.Calibration.Suggestion;
import backpressure.calibrate.Distribution;
import backpressure.calibrate.Samples;
import backpressure.config.Config;
import backpressure.config.ConfigException;
import backpressure.metrics.Metric;
import backpressure.scope.Repo;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.Map;
import java.util.Optional;

/**
 * `calibrate <paths...>` (FR-7): measure every unit in the named files and directories, print each metric's
 * distribution, and write the p90 of each as its threshold to the repo-local config. Paths are required: calibrating a
 * whole large repo is slow, and a module is the intended sample.
 */
final class CalibrateCommand {
    static final String NO_PATHS = "calibrate needs files or a module directory to sample, e.g. `backpressure calibrate src/main/java`";

    private CalibrateCommand() {}

    static int run(String[] args, Path cwd, Optional<Path> home, PrintStream out, PrintStream err) throws UsageException {
        var config = Optional.<String>empty();
        var paths = new ArrayList<Path>();
        for (int i = 0; i < args.length; i++) {
            if (args[i].equals("--config")) {
                if (i + 1 == args.length) throw new UsageException("--config needs a file\n" + Main.USAGE);
                config = Optional.of(args[++i]);
            } else if (args[i].startsWith("-")) {
                throw new UsageException("unknown option: " + args[i] + "\n" + Main.USAGE);
            } else {
                var p = cwd.resolve(args[i]);
                if (!Files.exists(p)) throw new UsageException("no such file or directory: " + args[i]);
                paths.add(p);
            }
        }
        if (paths.isEmpty()) throw new UsageException(NO_PATHS);

        var repo = Repo.find(cwd);
        Config rules;
        try {
            rules = Config.load(config.map(cwd::resolve), repo.map(Repo::gitDir), home);
        } catch (ConfigException e) {
            throw new UsageException(e.getMessage());
        }
        Samples samples;
        try {
            var sources = Samples.expand(paths, f -> repo.flatMap(r -> r.relativize(f))
                    .orElse(cwd.relativize(f.toAbsolutePath().normalize()).toString().replace('\\', '/')));
            samples = Samples.collect(sources, rules);
        } catch (IOException e) {
            throw new UsageException("cannot read sources: " + e.getMessage());
        }

        var disabled = EnumSet.noneOf(Metric.class);
        for (var m : Metric.values()) if (!rules.ruleFor(Config.NO_REPO_PATH, m).enabled()) disabled.add(m);
        // A unit counts toward a metric only where that metric is enabled (e.g. not length in test sources).
        var distributions = samples.distributions((s, m) -> rules.ruleFor(s.path(), m).enabled());
        var suggestions = Calibration.suggest(distributions, disabled);
        printTable(distributions, suggestions, out);
        out.printf("%d units, %d lines; skipped %d unparseable files%n", samples.units().size(), samples.lines(), samples.skipped());

        if (repo.isEmpty()) {
            err.println("backpressure: not a git repository, so there is no repo-local config to write: " + cwd);
            return 2;
        }
        var thresholds = Calibration.thresholds(suggestions);
        var target = Calibration.Target.repoLocal(repo.get().gitDir());
        if (thresholds.isEmpty()) {
            out.println("nothing written: no metric has enough samples");
            return 0;
        }
        try {
            target.write(thresholds);
        } catch (ConfigException e) {
            throw new UsageException(e.getMessage());
        }
        out.println("wrote " + thresholds.size() + " thresholds to " + target.file());
        return 0;
    }

    private static void printTable(Map<Metric, Distribution> dists, Map<Metric, Suggestion> suggestions, PrintStream out) {
        out.printf("%-11s %6s %5s %5s %5s %5s %5s  %s%n", "metric", "n", "p50", "p75", "p90", "p95", "max", "threshold");
        for (var m : Metric.values()) {
            var d = dists.get(m);
            var s = suggestions.get(m);
            if (s instanceof Suggestion.Disabled) {
                out.printf("%-11s disabled, not calibrated%n", m.key);
            } else if (d.n() == 0) {
                out.printf("%-11s %6d  too few samples (< %d), not written%n", m.key, 0, Calibration.MIN_SAMPLES);
            } else {
                var tail = s instanceof Suggestion.Threshold t ? Integer.toString(t.value())
                        : "too few samples (< " + Calibration.MIN_SAMPLES + "), not written";
                out.printf("%-11s %6d %5d %5d %5d %5d %5d  %s%n", m.key, d.n(), d.percentile(50), d.percentile(75),
                        d.percentile(90), d.percentile(95), d.max(), tail);
            }
        }
    }
}
