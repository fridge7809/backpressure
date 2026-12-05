# 02: Git diff scope

**What to build:** By default, `check` analyzes only the methods added or modified in the working tree against `HEAD`, counting staged, unstaged, and untracked changes. `--base <ref>` compares the working tree against `git merge-base <ref> HEAD`. Explicit paths still work. Only `.java` files are considered. Every other file type is excluded with no output, and so are `**/generated/**`, `**/build/**`, `**/target/**`, and files carrying a `@Generated` annotation. A changed file that fails to parse is reported as `skipped` with a reason. The run continues with the other files and exits 1.

**Blocked by:** 01

**Status:** ready-for-agent

- [ ] Given 3 changed methods in 2 files, one of them a new untracked file, only those 3 methods are evaluated
- [ ] Unchanged methods in changed files never appear in output
- [ ] `--base main` on a branch ignores commits that landed on `main` after the branch point
- [ ] Changed `.kt`, `.xml`, and other non-Java files produce no output
- [ ] Files under the default excluded paths, or annotated `@Generated`, are not analyzed
- [ ] A file with a syntax error produces a `skipped` line, other files are still analyzed, and the exit code is 1
- [ ] Running outside a git repo, with no explicit paths, exits 2 with a one-line error
