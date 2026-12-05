# backpressure

Java CLI that measures structural metrics on methods, shipped as a Claude Code plugin. See `PRD.md`.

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
```

Without paths, only `.java` files are considered, and methods count when a diff hunk touches their lines. Paths under `generated/`, `build/`, or `target/` and files with a `@Generated` annotation are skipped. Outside a git repo, give explicit paths.

Output is `ok` (exit 0), or a TSV with header `file method line metric after threshold` (exit 1). Unparseable files appear as `skipped` rows (exit 1). Exit 2 means a tool error, including "no JDK 21+ found".

The launcher looks at `$JAVA_HOME`, then `java` on `PATH`. It accepts a JDK whose feature version is 21+ and that has the `jdk.compiler` module, read from the JDK's `release` file (or `java --list-modules` when there is none).

## Layout

```
.claude-plugin/marketplace.json      local marketplace pointing at ./plugin
plugin/.claude-plugin/plugin.json
plugin/skills/backpressure/SKILL.md  stub skill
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
