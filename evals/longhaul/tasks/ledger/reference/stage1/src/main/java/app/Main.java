package app;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.Arrays;

public final class Main {
    public static void main(String[] args) {
        try {
            System.out.print(run(args));
            System.out.flush();
            System.exit(0);
        } catch (UsageException e) {
            System.err.println("usage error: " + e.getMessage());
            System.exit(2);
        } catch (LedgerException e) {
            System.err.println("error: " + e.getMessage());
            System.exit(1);
        } catch (UncheckedIOException e) {
            System.err.println("io error: " + e.getMessage());
            System.exit(1);
        }
    }

    private static String run(String[] argv) {
        if (argv.length < 2) throw new UsageException("expected <entity> <action> [options]");
        String command = argv[0] + " " + argv[1];
        String[] rest = Arrays.copyOfRange(argv, 2, argv.length);
        Commands.Spec spec = Commands.spec(command);
        Args args = Args.parse(rest, spec.options());
        Db db = Db.open(Path.of(args.required("db")));
        String out = spec.handler().apply(new Ledger(db), args);
        if (spec.mutates()) db.save();
        return out;
    }
}
