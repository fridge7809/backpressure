package backpressure.scope;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * The .java files and line ranges changed in the working tree (staged, unstaged and untracked) relative to a base
 * revision. Resolving costs four git processes whatever the number of files.
 *
 * @param root repo top-level directory
 * @param gitDir the repo's git dir, which holds the repo-local config
 * @param baseRevision commit the working tree is compared against; empty when the repo has no commits yet
 * @param files changed files in repo-path order, default excludes already removed
 */
public record DiffScope(Path root, Path gitDir, Optional<String> baseRevision, List<ChangedFile> files) {
    private static final String EMPTY_TREE = "4b825dc642cb6eb9a060e54bf8d69288fbee4904";
    private static final Pattern EXCLUDED = Pattern.compile("(^|/)(generated|build|target)/");
    private static final Pattern HUNK = Pattern.compile("^@@ -\\S+ \\+(\\d+)(?:,(\\d+))? @@");

    /** Default excludes: any {@code generated/}, {@code build/} or {@code target/} directory in the path. */
    public static boolean defaultExcluded(String path) {
        return EXCLUDED.matcher(path).find();
    }

    /**
     * Resolves the scope for the repo containing {@code cwd}. With {@code baseRef} the base is
     * {@code git merge-base <baseRef> HEAD}, otherwise HEAD.
     */
    public static DiffScope resolve(Path cwd, Optional<String> baseRef) throws ScopeException {
        var top = new Git(cwd).tryRun(null, "rev-parse", "--show-toplevel", "--absolute-git-dir");
        if (top.exit() != 0) throw new ScopeException("not a git repository (pass file paths to check files directly): " + cwd);
        var lines = top.text().strip().split("\n");
        var root = Path.of(lines[0].strip());
        var gitDir = Path.of(lines[lines.length - 1].strip());
        var git = new Git(root);

        Optional<String> base;
        if (baseRef.isPresent()) {
            base = Optional.of(git.run("merge-base", baseRef.get(), "HEAD").strip());
        } else {
            var head = git.tryRun(null, "rev-parse", "--verify", "-q", "HEAD");
            base = head.exit() == 0 ? Optional.of(head.text().strip()) : Optional.empty();
        }

        var diff = git.run("diff", "-U0", "--no-color", "--no-ext-diff", "--no-renames", "--diff-filter=d",
                base.orElse(EMPTY_TREE), "--", "*.java");
        var byPath = new LinkedHashMap<String, ChangedFile>();
        parseDiff(root, diff, byPath);
        for (var p : git.run("ls-files", "--others", "--exclude-standard", "-z", "--", "*.java").split("\0")) {
            if (!p.isEmpty()) byPath.put(p, new ChangedFile(p, root.resolve(p), true, List.of()));
        }
        var files = byPath.values().stream()
                .filter(f -> f.repoPath().endsWith(".java") && !EXCLUDED.matcher(f.repoPath()).find())
                .sorted(java.util.Comparator.comparing(ChangedFile::repoPath))
                .toList();
        return new DiffScope(root, gitDir, base, files);
    }

    private static void parseDiff(Path root, String diff, Map<String, ChangedFile> out) {
        String path = null;
        boolean isNew = false;
        List<LineRange> ranges = null;
        for (var line : diff.split("\n")) {
            if (line.startsWith("diff --git ")) {
                path = null;
                isNew = false;
            } else if (line.startsWith("--- ")) {
                isNew = line.equals("--- /dev/null");
            } else if (line.startsWith("+++ b/")) {
                path = line.substring(6);
                ranges = new ArrayList<>();
                out.put(path, new ChangedFile(path, root.resolve(path), isNew, ranges));
            } else if (path != null && line.startsWith("@@")) {
                var m = HUNK.matcher(line);
                if (!m.find()) continue;
                long start = Long.parseLong(m.group(1));
                long count = m.group(2) == null ? 1 : Long.parseLong(m.group(2));
                ranges.add(count == 0 ? new LineRange(start, start + 1) : new LineRange(start, start + count - 1));
            }
        }
        out.replaceAll((k, f) -> new ChangedFile(f.repoPath(), f.file(), f.isNew(), List.copyOf(f.changedLines())));
    }

    /**
     * Contents of the given repo paths at {@link #baseRevision}, in one {@code git cat-file --batch} call. Paths absent
     * at the base (or all paths, when there is no base) are missing from the result.
     */
    public Map<String, String> baseContents(Collection<String> repoPaths) throws ScopeException {
        var result = new HashMap<String, String>();
        if (baseRevision.isEmpty() || repoPaths.isEmpty()) return result;
        var paths = List.copyOf(repoPaths);
        var request = new StringBuilder();
        for (var p : paths) request.append(baseRevision.get()).append(':').append(p).append('\n');
        var out = new Git(root).runWithInput(request.toString().getBytes(StandardCharsets.UTF_8), "cat-file", "--batch").out();
        int pos = 0;
        for (var p : paths) {
            int nl = indexOf(out, (byte) '\n', pos);
            var header = new String(out, pos, nl - pos, StandardCharsets.UTF_8).split(" ");
            pos = nl + 1;
            if (header.length == 3 && header[1].equals("blob")) {
                int size = Integer.parseInt(header[2]);
                result.put(p, new String(out, pos, size, StandardCharsets.UTF_8));
                pos += size + 1;
            } else if (header.length == 3) {
                pos += Integer.parseInt(header[2]) + 1; // not a blob (e.g. submodule): skip it
            }
        }
        return result;
    }

    private static int indexOf(byte[] a, byte b, int from) {
        for (int i = from; i < a.length; i++) if (a[i] == b) return i;
        return a.length;
    }
}
