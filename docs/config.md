# Configuration

backpressure reads `java.util.Properties` files (FR-6). Config is machine-local and never committed (D-6).

## Layers

Each layer overrides the one below it, key by key:

1. `check --config <file>`. The file must exist. A relative path resolves against the working directory.
2. `<git-dir>/backpressure.properties`, for example `.git/backpressure.properties`. Applies to one repo only. `calibrate` writes here.
3. `~/.config/backpressure/backpressure.properties`. Applies to every repo on the machine.
4. Shipped defaults: `src/main/resources/backpressure/config/defaults.properties` in the jar.

Missing files in layers 2 and 3 are skipped.

## Keys

| Key | Value | Meaning |
|---|---|---|
| `<metric>.threshold` | integer ≥ 0 | A new method flags when its value is above this. |
| `<metric>.deadband` | integer ≥ 0 | A modified method flags only when it rose by at least this... |
| `<metric>.floor` | integer ≥ 0 | ...and its new value is at least this. When no layer sets it, the floor is half the effective threshold, rounded up. |
| `<metric>.enabled` | `true` or `false` | A disabled metric never flags. |
| `fragmentation.helpers` | integer ≥ 1 | N: new single-use private helpers under one caller that trigger a fragmentation flag. Default 5. |
| `fragmentation.maxCognitive` | integer ≥ 0 | k: a helper counts toward N only when its cognitive complexity is at most k. Default 3. |
| `path.<glob>.<metric>.<field>` | as above | Overrides a metric field for files matching the glob. |
| `path.<glob>.exclude` | `true` or `false` | An excluded file is not analyzed at all. |

`<metric>` is one of `cognitive`, `cyclomatic`, `nesting`, `exits`, `length`, `params` (see [metrics.md](metrics.md)).

Unknown keys are errors, so a typo cannot silently do nothing. A bad number, an unknown metric or field, a bad glob, a boolean other than `true` or `false`, or an unreadable file makes `check` exit 2 with a one-line message.

## Path overrides

Globs use `java.nio.file.PathMatcher` glob syntax and match the repo-relative path with `/` separators: `*` stays within one directory, `**` crosses directories, `{a,b}` is a choice. `legacy/**` matches `legacy/Foo.java` and `legacy/x/Foo.java`, but not `src/legacy/Foo.java`. Files outside any git repo get no path overrides.

To resolve a field for a file, backpressure takes the matching glob with the longest text that sets that field. Ties go to the glob that sorts first. When no matching glob sets the field, the global key applies. Each field resolves on its own, so `path.legacy/**.cognitive.threshold=40` changes the threshold and keeps the global dead band.

Layers merge before globs resolve. A global key in a higher layer does not override a path key from a lower layer: to change the test-source threshold, set `path.{,**/}src/test/**.cognitive.threshold`.

## Shipped defaults

| Metric | Threshold | Dead band | Floor | Test sources (`src/test/**`) |
|---|---|---|---|---|
| cognitive | 15 | 5 | 8 | threshold 25 |
| cyclomatic | 10 | 3 | 5 | threshold 15 |
| nesting | 3 | 1 | 2 | threshold 4 |
| exits | 3 | 2 | 2 | disabled |
| length | 30 statements | 5 | 15 | disabled |
| params | 7 | 2 | 4 | threshold 10 |

The test-source settings are an ordinary shipped path override on the glob `{,**/}src/test/**`, which matches the repo root and any module.

## Example

```properties
# .git/backpressure.properties

# This repo tolerates a little more branching.
cognitive.threshold=20
# Floor stays derived: (20 + 1) / 2 = 10.

# Never flag parameter counts.
params.enabled=false

# Fragmentation: flag at 4 tiny helpers instead of 5.
fragmentation.helpers=4

# Legacy code: more lenient, and one generated subtree skipped entirely.
path.legacy/**.cognitive.threshold=40
path.legacy/**.nesting.deadband=2
path.legacy/gen/**.exclude=true
# The longer glob wins inside legacy/core/.
path.legacy/core/**.cognitive.threshold=60
```

## For tools

`backpressure.config.Config` is the API. `Config.load(explicit, gitDir, home)` builds the layers, `ruleFor(path, metric)` and `excluded(path)` answer per file, and `fragmentationHelpers()` and `fragmentationMaxCognitive()` give N and k. `Config.writeThresholds(file, thresholds)` sets `<metric>.threshold` keys in a file, keeps every other key, and writes keys in sorted order. `Config.repoLocalFile(gitDir)` names the repo-local file.
