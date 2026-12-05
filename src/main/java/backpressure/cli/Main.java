package backpressure.cli;

import java.io.PrintStream;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Optional;

/** Entry point and subcommand dispatch. Exit codes: 0 ok, 1 findings, 2 tool error. */
public final class Main {
    static final String USAGE = "usage: backpressure check [--base <ref>] [--config <file>] [--format tsv|json] [--all] [<file.java>...]\n"
            + "       backpressure calibrate [--config <file>] <file.java|dir>...";

    private Main() {}

    public static void main(String[] args) {
        var home = Optional.ofNullable(System.getProperty("user.home")).map(Path::of);
        System.exit(run(args, Path.of("").toAbsolutePath(), home, System.out, System.err));
    }

    /** Runs in the current directory without the machine-wide config (~/.config); for tests and embedding. */
    public static int run(String[] args, PrintStream out, PrintStream err) {
        return run(args, Path.of("").toAbsolutePath(), out, err);
    }

    /** Runs with {@code cwd} as the working directory, without the machine-wide config; for tests and embedding. */
    public static int run(String[] args, Path cwd, PrintStream out, PrintStream err) {
        return run(args, cwd, Optional.empty(), out, err);
    }

    /** @param home the home directory holding {@code .config/backpressure/}; empty skips that layer */
    public static int run(String[] args, Path cwd, Optional<Path> home, PrintStream out, PrintStream err) {
        try {
            if (args.length == 0) throw new UsageException(USAGE);
            var rest = Arrays.copyOfRange(args, 1, args.length);
            return switch (args[0]) {
                case "check" -> CheckCommand.run(CheckCommand.Options.parse(rest), cwd, home, out);
                case "calibrate" -> CalibrateCommand.run(rest, cwd, home, out, err);
                default -> throw new UsageException("unknown command: " + args[0] + "\n" + USAGE);
            };
        } catch (UsageException e) {
            err.println("backpressure: " + e.getMessage());
            return 2;
        } catch (RuntimeException e) {
            err.println("backpressure: internal error: " + e);
            return 2;
        }
    }
}
