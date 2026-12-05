package backpressure.scope;

import java.nio.file.Path;
import java.util.Optional;

/** The git repo containing a directory: its top level and its git dir (which holds the repo-local config). */
public record Repo(Path root, Path gitDir) {
    /** One git process. Empty when {@code cwd} is not inside a repo or git is unavailable. */
    public static Optional<Repo> find(Path cwd) {
        try {
            var r = new Git(cwd).tryRun(null, "rev-parse", "--show-toplevel", "--absolute-git-dir");
            if (r.exit() != 0) return Optional.empty();
            var lines = r.text().strip().split("\n");
            return Optional.of(new Repo(Path.of(lines[0].strip()), Path.of(lines[lines.length - 1].strip())));
        } catch (ScopeException e) {
            return Optional.empty();
        }
    }

    /** The repo-relative path with {@code /} separators, or empty when {@code file} is outside this repo. */
    public Optional<String> relativize(Path file) {
        try {
            var real = file.toRealPath();
            return real.startsWith(root) ? Optional.of(root.relativize(real).toString().replace('\\', '/')) : Optional.empty();
        } catch (java.io.IOException e) {
            return Optional.empty();
        }
    }
}
