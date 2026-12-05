package backpressure.scope;

import java.nio.file.Path;
import java.util.List;

/**
 * A changed .java file in the working tree.
 *
 * @param repoPath path relative to the repo root with '/' separators; the key for {@link DiffScope#baseContents}
 * @param file absolute path of the working-tree file
 * @param isNew absent at the base revision (untracked, or added since base): every method counts as changed
 * @param changedLines new-side line ranges touched by the diff; a pure deletion after line n is recorded as [n, n+1]
 */
public record ChangedFile(String repoPath, Path file, boolean isNew, List<LineRange> changedLines) {
    /** Whether a declaration spanning lines [start, end] (1-based, inclusive) was added or modified. */
    public boolean touches(long start, long end) {
        if (isNew) return true;
        for (var r : changedLines) {
            if (r.start() <= end && start <= r.end()) return true;
        }
        return false;
    }
}
