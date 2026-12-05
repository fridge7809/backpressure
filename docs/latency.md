# Latency of `check` (OQ-2, NFR-1, NFR-7)

Measured 2026-12-05. Result: plain `java -jar` meets NFR-1 (p95 1.13 s against a 1.5 s budget). The launcher now also uses a dynamic AppCDS archive, which cuts warm p95 by about 180 ms with no manual steps. No long-lived process or native-image is needed, so D-5 (CLI, not MCP) stands.

## Setup

- Machine: MacBook Pro, Intel Core i7-8850H @ 2.60 GHz (6 cores, 12 threads), 16 GB RAM, macOS 15 (Darwin 24.6.0). During the runs macOS reported `CPU_Speed_Limit` 72–74 (thermal throttling) and a load average of 3–4.6 from other work. The numbers are therefore pessimistic for an idle laptop.
- JDK: OpenJDK 21.0.2 (sdkman `21.0.2-open`), used both through `JAVA_HOME` and through `java` on `PATH`.
- Corpus: the internal repo is not on this machine. I used `apache/commons-lang` (shallow clone at `6586fbf`, 658 `.java` files, 219k lines) as a stand-in mid-size Java codebase.
- Change: 20 files under `src/main/java`, the first 20 by path that are larger than 20 KB (42.5k lines in total). Each file got one new 7-line method appended, left unstaged (`git diff --shortstat`: 20 files, 140 insertions). `check` therefore runs `git diff`, reads and parses all 20 files in full, and measures the 20 changed methods. Output is `ok`.
- Command: the real launcher, `plugin/skills/backpressure/scripts/backpressure check`, run from the repo root. The `--base HEAD` variant also resolves a base revision through git.

## Method

A Python harness ran 40 rounds. Each round ran every variant once, in a fixed order, timing the whole process with `time.perf_counter` (fork, launcher script, JVM start, git, parsing, output). Interleaving spreads thermal and load drift evenly across variants. Each run's exit code and stdout (`ok`) were checked. Two warm-up runs per variant came before the timed rounds. Percentiles are nearest-rank over the 40 samples.

Every run is a fresh JVM, so every "warm" number already includes full JVM startup. "Warm" refers to the OS page cache and, for AppCDS, to the archive already existing. "AppCDS cold" deletes the archive before each run, so each sample includes the JVM writing a new archive at exit. That is the cost of the first run after installing or upgrading the plugin or the JDK. A true cold OS page cache (after reboot) needs `sudo purge` and was not measured.

Earlier single-variant hyperfine runs (`hyperfine -N --warmup 3 --runs 40`) agreed: plain p50 818 ms, p95 951 ms; AppCDS warm p50 678 ms, p95 717 ms. They ran at a lower machine load, which explains the lower absolute numbers.

## Results (40 interleaved rounds, ms)

| Variant | p50 | p95 | max |
|---|---|---|---|
| Plain `java -jar`, `JAVA_HOME` | 934 | 1132 | 1385 |
| Plain `java -jar`, `PATH` java | 933 | 1108 | 1477 |
| Plain `java -jar`, `--base HEAD` | 940 | 1101 | 1315 |
| AppCDS warm, `JAVA_HOME` | 799 | 948 | 1029 |
| AppCDS warm, `PATH` java | 803 | 935 | 1083 |
| AppCDS warm, `--base HEAD` | 813 | 944 | 1190 |
| AppCDS warm + parallel parsing (experiment) | 639 | 817 | 912 |
| AppCDS cold (archive absent; writes it) | 1294 | 1641 | 1769 |

For scale, a run that fails at once in git (`--base nosuchref`) takes about 200 ms. So about 200 ms is JVM start and launcher, and the rest is loading javac and parsing.

## Decisions

1. **NFR-1 is met with plain `java -jar`.** p95 is 1.10–1.13 s on a throttled, loaded laptop. JAVA_HOME and PATH java do not differ.
2. **AppCDS is adopted through `-XX:+AutoCreateSharedArchive`, not a shipped archive.** It gives a clear gain (p50 −135 ms, p95 −185 ms) and needs no manual steps. A shipped `.jsa` only works with the exact JDK build that made it, so it would break across distributions and updates. The launcher instead passes `-XX:+AutoCreateSharedArchive -XX:SharedArchiveFile=<cache>/backpressure-<jdk key>-<jar key>.jsa`. The cache is `~/Library/Caches/backpressure` on macOS and `${XDG_CACHE_HOME:-~/.cache}/backpressure` elsewhere. The archive is about 10 MB.
   - JDK 21.0.2 does not rebuild the archive when the jar changes. It logs "timestamp has changed", then runs without CDS on every later run. The file name therefore carries a checksum of the jar and of the JDK path and `release` file. A new jar gets a new file, and the launcher deletes the stale archives for that JDK.
   - The launcher passes `-Xlog:disable -Xlog:all=error:stderr`. Without it, the JVM prints CDS warnings ("Skipping ... JFR event class") to stdout while it writes the archive, and they would corrupt the TSV report.
   - If the cache dir cannot be created or written, the launcher runs without the archive.
   - Cost: the first run after an install, a plugin update, or a JDK change writes the archive, which takes about 1.3 s (p95 1.64 s). That is one run per jar and JDK pair, so it does not count against the NFR-1 p95.
3. **Parallel parsing (NFR-7): gain measured, not adopted yet.** A prototype that parsed the 20 files in a `parallelStream` cut p50 by 160 ms and p95 by 130 ms, at about twice the CPU time. It is not in this change, because issue 03 (baseline deltas) is rewriting the same loop in `CheckCommand.run` in parallel and will also parse each file's base version, which doubles the parse work. Adopt parallel parsing after issue 03 lands and re-measure then. The ordering contract (findings sorted by file, stable within a file) already holds for an ordered parallel stream.
4. **No escalation.** A daemon, MCP server, or native-image is not needed.

## Caveats

- This measurement predates issue 03. Once `check` reads base file contents (`DiffScope.baseContents`, one `git cat-file --batch` call) and parses them, it adds one git process and up to 20 more parses. The `--base HEAD` row covers base-revision resolution but not base parsing. Re-run the harness after issue 03.
- The stand-in repo is commons-lang, not the internal repo. Latency depends on the size of the changed files and the cost of `git diff`, not on the total repo size, so the result should carry over unless the internal repo's `git status` is much slower (for example, a very large working tree).
- Harness: interleaved Python timer, 40 rounds. The scripts were throwaway and are not checked in. To reproduce, apply a similar 20-file change in a scratch clone and run `hyperfine -N --warmup 3 --runs 40 '<launcher> check'` from its root.
