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

## Calibrate

`backpressure calibrate [--config <file>] <file.java|dir>...` measures every unit in the named files and directories (walked recursively for `.java` files), prints each metric's distribution, and writes suggested thresholds to the repo-local file (`<git-dir>/backpressure.properties`).

```
metric           n   p50   p75   p90   p95   max  threshold
cognitive    10452     0     2     7    13   172  7
...
10452 units, 238182 lines; skipped 0 unparseable files
wrote 6 thresholds to /path/to/repo/.git/backpressure.properties
```

- **Paths are required.** Calibrate against a handful of representative files or one module, not the whole repo. With no paths, `calibrate` exits 2 with a one-line usage error. It never scans the repo silently.
- **What is sampled.** The same files `check` would analyze. Default excludes (`generated/`, `build/` and `target/` directories, plus dot-directories in a walk), files marked `@Generated`, and `path.<glob>.exclude=true` are skipped. A unit counts toward a metric only where that metric is enabled for its path, so with the shipped defaults test sources add no `length` or `exits` samples.
- **Suggestion.** The threshold is the p90 of the samples, so about 10% of comparable new methods would flag. Percentiles use the nearest-rank method: the p-th percentile is the sorted sample at 1-based rank ⌈p/100 · n⌉, always an observed value.
- **What is written.** Only global `<metric>.threshold` keys. Other keys in the file stay. Dead bands, floors and path overrides are never written. Floors stay derived from the new threshold unless set by hand.
- **Skipped metrics.** A metric with fewer than 20 samples shows "too few samples" and is not written. A metric disabled globally (`<metric>.enabled=false`) shows as disabled and is not written.
- **Errors.** Unparseable files are skipped and counted. A missing path or bad config exits 2. Outside a git repo there is no repo-local file: the table prints, then a one-line error, exit 2.

### Extending to per-domain profiles

Calibration is four separate steps in `backpressure.calibrate`: `Samples.collect` (each unit's metrics with its path and unit name), `Samples.distributions(include)` (one `Distribution` per metric over the samples a filter accepts), `Calibration.suggest` (p90, minimum samples, disabled metrics), and a `Calibration.Target` (where suggestions go). A profile for one kind of code, such as parsers or controllers, would be a sample filter plus a target that writes `path.<glob>.<metric>.threshold` (or a named profile section) instead of the global key. The sampling and percentile code would not change.

### Performance

Measured on the JDK 21 `java.base/java/util` sources (369 files, 238,182 lines, 10,452 units) on an Apple Silicon laptop, through the launcher: 2.8 to 3.2 s wall time including JVM startup, about 80,000 lines per second, single-threaded. At that rate 1M lines would take about 12 s, but calibrate is meant for a module, not a whole repo.

## For tools

`backpressure.config.Config` is the API. `Config.load(explicit, gitDir, home)` builds the layers, `ruleFor(path, metric)` and `excluded(path)` answer per file, and `fragmentationHelpers()` and `fragmentationMaxCognitive()` give N and k. `Config.writeThresholds(file, thresholds)` sets `<metric>.threshold` keys in a file, keeps every other key, and writes keys in sorted order. `Config.repoLocalFile(gitDir)` names the repo-local file.
