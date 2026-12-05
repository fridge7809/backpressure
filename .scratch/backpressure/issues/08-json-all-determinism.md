# 08: JSON output, `--all`, determinism

**What to build:** `--format json` produces the same flag set as the TSV default, with the same fields: file, method, line, metric, before, after, and threshold or rule. `--all` prints every metric for every analyzed method, for human debugging. All output is sorted so that identical input, config, and arguments give byte-identical output.

**Blocked by:** 03

**Status:** done

- [x] Running `check` twice on the same commit, config, and arguments gives byte-identical output, in both formats
- [x] The JSON and TSV outputs contain the same flags
- [x] `--all` shows the values of unflagged methods, and the default output never does
- [x] A fixture test asserts that each TSV flag line is ≤ 40 tokens
