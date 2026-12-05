package backpressure.cli;

import java.io.PrintStream;
import java.nio.file.Path;
import java.util.Arrays;

/** Entry point and subcommand dispatch. Exit codes: 0 ok, 1 findings, 2 tool error. */
public final class Main {
    static final String USAGE = "usage: backpressure check [--base <ref>] [--format tsv|json] [--all] [<file.java>...]";

    private Main() {}

    public static void main(String[] args) {
        System.exit(run(args, System.out, System.err));
    }

    public static int run(String[] args, PrintStream out, PrintStream err) {
        return run(args, Path.of("").toAbsolutePath(), out, err);
    }

    /** Runs with {@code cwd} as the working directory for relative paths and git. */
    public static int run(String[] args, Path cwd, PrintStream out, PrintStream err) {
        try {
            if (args.length == 0) throw new UsageException(USAGE);
            var rest = Arrays.copyOfRange(args, 1, args.length);
            return switch (args[0]) {
                case "check" -> CheckCommand.run(CheckCommand.Options.parse(rest), cwd, out);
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
