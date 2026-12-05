# backpressure

Java CLI that measures structural metrics on methods, shipped as a Claude Code plugin. See `PRD.md`.

## Install

Install from the Claude Code or Codex marketplace: see [docs/install.md](docs/install.md). Requires JDK 21+.

## Build

Requires JDK 21+ and Maven 3.9.

```sh
mvn package              # runs tests, writes plugin/skills/backpressure/scripts/backpressure.jar
test/launcher-test.sh    # shell tests for the launcher (needs the built jar)
```

The jar is committed so the plugin works without a build step. Rebuild and commit it when the Java source changes.

## Run

```sh
plugin/skills/backpressure/scripts/backpressure check                 # changed methods vs HEAD (staged, unstaged, untracked)
plugin/skills/backpressure/scripts/backpressure check --base main     # changed methods vs git merge-base main HEAD
plugin/skills/backpressure/scripts/backpressure check path/to/A.java  # every method in the given files
plugin/skills/backpressure/scripts/backpressure check --format json   # same findings as JSON
plugin/skills/backpressure/scripts/backpressure check --all           # every metric of every method in scope (debugging)
plugin/skills/backpressure/scripts/backpressure calibrate src/main/java # p50..max per metric; writes p90 thresholds to the repo-local config
```

Without paths, only `.java` files are considered, and methods count when a diff hunk touches their lines. Paths under `generated/`, `build/`, or `target/` and files with a `@Generated` annotation are skipped. Outside a git repo, give explicit paths.

Each method is compared with its own version at the base revision (`HEAD`, or the merge base with `--base`), matched by class path and name, and among overloads by the closest parameter types. A method with no match, including a renamed one, is new. A new method flags when a metric is above its threshold. A modified method flags when the metric rose by at least the dead band and is at least the floor. Decreases never flag. Explicit paths are also compared with the base when they are in a git repo; outside one, every method is new. Default rules are in [docs/metrics.md](docs/metrics.md#default-rules); tune them with properties files ([docs/config.md](docs/config.md)).

Output is `ok` (exit 0), or a TSV with header `file method line metric change rule` (exit 1). `change` is `before→after` for a modified method (`10→25`) and the bare value for a new one. `rule` is `>15` (new: above threshold 15) or `+5,>=8` (modified: rose by at least 5 and is at least 8). Unparseable files appear as `skipped` rows (exit 1). When a file's base version can't be parsed, a `note` row says so and its methods are treated as new; a note alone does not change the exit code. Skipped and note rows leave `method`, `line`, and `rule` empty and put their text in `change`.

`--format json` prints an array, one object per line, with fixed key order, or `[]` when there is nothing to report:
`{"kind":"flag","file","method","line","metric","before","after","rule","flagged"}` (`before` is `null` for a new method), `{"kind":"skipped","file","reason"}`, and `{"kind":"note","file","text"}`.

`--all` adds a row for every metric of every method in scope. Rows whose rule did not fire show the rule in parentheses in TSV (`(>15)`) and `"flagged":false` in JSON. They do not affect the exit code. Without `--all`, unflagged values are never printed.

Rows are sorted by file, line, method, metric (in the order above: cognitive, cyclomatic, nesting, exits, length, params), then kind, so the same commit, config, and arguments give byte-identical output.

Exit 2 means a tool error, including "no JDK 21+ found". A file the parser or a metric crashes on, or a changed file that vanishes or becomes unreadable mid-run, is a `skipped` row (exit 1), never exit 2. An explicit path that does not exist or cannot be read is a usage error (exit 2): it is your input, not the repo's.

The launcher looks at `$JAVA_HOME`, then `java` on `PATH`. It accepts a JDK whose feature version is 21+ and that has the `jdk.compiler` module, read from the JDK's `release` file (or `java --list-modules` when there is none).

## Layout

```
.claude-plugin/marketplace.json      local marketplace pointing at ./plugin
plugin/.claude-plugin/plugin.json
plugin/.codex-plugin/plugin.json
.agents/plugins/marketplace.json     Codex marketplace pointing at ./plugin
plugin/skills/backpressure/SKILL.md  the skill
plugin/skills/backpressure/scripts/  launcher (POSIX sh) + backpressure.jar
src/main/java/backpressure/
  scope/    git diff scope: changed files, line ranges, base revision and contents
  cli/      argument parsing, subcommand dispatch, exit codes
  parse/    javac Tree API parsing into MethodUnits
  metrics/  per-method metric computation
  report/   findings and TSV output
test/launcher-test.sh
```

Runtime modules: `java.base`, `jdk.compiler` only (`jdeps --print-module-deps`).

## Try the plugin locally

```sh
claude --plugin-dir ./plugin                  # one session, no install
claude plugin validate .                      # check manifests
```
