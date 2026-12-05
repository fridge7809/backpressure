# Backpressure product requirements document

Status: Draft
Owner: [TBD: requesting engineer and team]
Last updated: 2026-12-05

## Answer

Build **backpressure**: a fast, zero-dependency Java CLI that measures structural metrics on the methods an agent changed, plus a skill that teaches implementer agents how to read those numbers as directional signals rather than targets. It gives agents the same kind of push-back on maintainability that tests give on correctness. Humans can then stop correcting style by hand ("use early returns instead of deep nesting") and stay out of the loop longer. We ship it as one plugin for the Claude Code and Codex marketplaces.

## Problem and evidence

LLMs are trained to solve the stated problem. Nothing guarantees that the code they produce is maintainable. Today a human closes that gap by reviewing and re-prompting, and that review is the main reason humans stay in the loop.

Three things make this hard to fix with instructions alone:

1. **"Maintainable" is mostly judged by feel.** Agents need a deterministic signal they can check while they work, not prose they must interpret.
2. **Instructions in context do not scale.** Putting every style rule into the context window bloats it and still does not get followed reliably.
3. **Every metric fails when pushed to the extreme (Goodhart's law).** Examples from this codebase:
   - Optimizing NPath pushes agents toward functional-style Java that allocates heavily on hot paths.
   - Optimizing cognitive complexity produces many tiny functions in the Uncle Bob style. That destroys locality of behavior and makes the code harder to read.
   - The codebase is mature. It has settled patterns, including god objects, that agents must work *with*. A metric-driven style must not override established idioms.

There is a second failure mode. One-sided requests ("make it faster", "make it bug-free") create hidden scope creep. The agent hits an edge case, quietly takes on extra complexity to finish the task, and never reports the tradeoff. The human never gets the chance to say "that 2% speedup isn't worth a 150% rise in cognitive complexity."

## Goals

- G1. Agents run longer without human intervention on maintainability issues.
- G2. Agents surface real tradeoffs and scope decisions to their caller instead of absorbing them silently.
- G3. Each developer can calibrate what "maintainable" means for the code they work on without editing the skill.
- G4. The metric check is cheap enough to run several times per task on the hot path.

## Non-goals

- A quality score, grade, or leaderboard. A single number invites hillclimbing.
- Enforcing a universal style such as "clean code" or functional style. Codebase idioms win over metric improvement.
- Refactoring or "improving" existing legacy code that the task did not touch.
- Replacing human code review, linters, formatters, or tests.
- Measuring runtime performance. The tool reports structure. The agent reasons about performance and mentions it when it passes tradeoffs back.
- NPath, duplication detection, churn-hotspot analysis, class cohesion (LCOM), and Halstead metrics in v1. See D-8 and D-9.
- Languages other than Java in v1. Every non-`.java` file is excluded without output.
- Hooks in the shipped plugin. See D-10.
- Shipping an eval harness in the plugin. v1 includes an internal eval runner in this repo (see "Eval runner"), but the plugin does not contain it.

## Users and journeys

### UJ-1: Agent checks its own work during a task
- User: An implementer agent (Claude Code or Codex) writing a feature or fix, with the skill loaded.
- Entry: The agent finishes a coherent unit of work, such as a commit-sized change, or is about to declare the task done.
- Action: Runs `backpressure check`. Reads the flags. For each flag, it either restructures the code or accepts the flag.
- Outcome: `check` prints `ok`, or the agent has accepted every remaining flag.
- Failure: The tool cannot parse a file (for example, a syntax error mid-edit). It reports the file as `skipped`, continues with the other files, and exits with code 1. The agent fixes the compile error first.

### UJ-2: Developer calibrates thresholds for their codebase
- User: An engineer working in one or more repositories.
- Entry: Installs the plugin, or suspects the defaults are too strict or too lenient.
- Action: Runs `backpressure calibrate` in a repository and reviews the per-metric distribution. `calibrate` writes suggested thresholds to `.git/backpressure.properties`, which is local to that repo and never committed. The engineer edits that file or the machine-wide file to tune thresholds and per-path overrides.
- Outcome: Later `check` runs in that repo on that machine flag only what that engineer considers out of line.
- Failure: The suggested thresholds flag too much. The developer raises them, re-runs `check` on a recent branch, and compares. Optionally, the developer runs `check --base` over recent merged human PRs to estimate the false-positive rate.

### UJ-3: Agent changes a legacy god object
- User: An implementer agent adding behavior to a large, settled class.
- Entry: The task requires editing a method that already has very high complexity.
- Action: Matches the existing pattern of the class. Runs `check`.
- Outcome: Existing complexity is not flagged, because the tool compares the method against its own previous state. If the change adds complexity, the agent accepts the flag as "established pattern" instead of refactoring the class.
- Failure: The agent starts restructuring the god object. The skill's single escape-hatch rule (FR-11) forbids this unless the task asks for it.

### UJ-4: Caller receives the tradeoffs
- User: Whoever assigned the task. That is either the engineer or an orchestrator agent.
- Entry: The agent finishes and returns its reply.
- Action: Reads the important tradeoffs the agent passed back in its reply.
- Outcome: Learns about decisions that traded maintainability for another goal, and can push back before merge.
- Failure: The reply mentions nothing while the diff shows obvious complexity growth. This indicates the agent skipped `check` or ignored the instruction. SM-4 measures the first case in evals.

### UJ-5: Team installs the plugin
- User: An engineer adopting the tool.
- Entry: The Claude Code or Codex plugin marketplace.
- Action: Installs the plugin.
- Outcome: The agent can run `backpressure check` with no further setup on a machine that has JDK 21 or newer. JDK 21 is a developer prerequisite.
- Failure: No JDK 21 or newer is found. The launcher prints one line naming the required version and exits with code 2. Detection works the same for every JDK distribution (Temurin, Oracle, Corretto, Zulu, GraalVM, and others).

## Functional requirements

- FR-1. The agent can run `backpressure check` to analyze only the methods added or modified in a change.
  - The default scope is staged, unstaged, and untracked changes (`git ls-files --others --exclude-standard`) against `HEAD`.
  - `--base <ref>` compares the working tree against `git merge-base <ref> HEAD`, so commits that landed on the base branch after the branch point are not included.
  - Explicit paths are also accepted.
  - Only `.java` files are analyzed. Default excludes are `**/generated/**`, `**/build/**`, `**/target/**`, and any file carrying a `@Generated` annotation.
  - Acceptance: Given a repo where 3 methods in 2 files changed, one of them in a new untracked file, when the agent runs `check`, then only those methods are evaluated, and unchanged methods never appear in output.

- FR-2. The tool compares each modified method with its own previous version (read through `git show <base>:<path>`). New methods are compared against configured thresholds only.
  - **Method identity:** enclosing class path plus method name. When several overloads match, the tool pairs the one with the closest parameter list. A method with no plausible match is new. Renames count as new methods in v1. This keeps a signature change (for example, an added parameter) on a god-object method from turning into an absolute flag.
  - If the base version of a file cannot be parsed, every method in that file is treated as new, and the output includes one note saying so.
  - Acceptance: Given a method whose cognitive complexity goes from 10 to 25, when `check` runs, then the output shows `10→25`. Given a method that goes from 40 to 41 under the default dead band, then nothing is reported. Given a method that gains a parameter and goes from 80 to 81, then nothing is reported.

- FR-3. The tool reports **flags, not scores**. A flag appears only when a rule fires:
  - **New method:** the value is above the metric's threshold.
  - **Modified method:** the increase is at least the metric's dead band **and** the new value is at least the metric's floor. The default floor is half the threshold, so small changes to tiny methods stay quiet.
  - Decreases are never reported.

  By default the tool prints no values for unflagged methods and no aggregate. `--all` prints everything for human debugging.
  - Acceptance: Given a change with no rule violations, when `check` runs, then the output is the single line `ok` and the exit code is 0.

- FR-4. The tool computes this v1 metric set per method: cognitive complexity, cyclomatic complexity, max nesting depth, exit count (`return` + `throw`), length in statements, and parameter count. Each metric has a written definition.
  - **Units of measurement.** One rule applies to all six metrics:
    - Units are methods and constructors, including record compact constructors, of top-level, member, and inner classes.
    - Static and instance initializer blocks are units named `<clinit>` and `<init>`.
    - Lambdas, anonymous classes, and local classes belong to the enclosing method and add one level of nesting. A `return` inside them does not count toward the enclosing method's exit count.
  - **Cognitive complexity** follows the SonarSource whitepaper where it and the sonar-java implementation disagree:
    - `switch` expressions score like `switch` statements (+1, and they raise nesting).
    - Direct recursion scores +1. It is detected as a call inside the method with the same name and argument count. Indirect recursion is not detected in v1.
  - Acceptance: Fixture tests reproduce the worked examples in the SonarSource whitepaper. Examples that depend on indirect recursion are listed as known differences.
  - Candidates considered (the "inspire me" list):
    - **Adopt in v1:** method length and parameter count. Both are trivial to compute and are strong signals.
    - **Adopt as counter-signal:** fragmentation (FR-5).
    - **Evaluate for v1.1:** fan-out (distinct methods or types called), boolean-operator count per condition, and allocation-prone constructs inside loops (lambdas or streams in loops). The last one directly counters the NPath-driven functional-Java failure mode.
    - **Dropped:** NPath. See D-9.
    - **Defer:** duplication, churn × complexity hotspots, LCOM, Halstead. They are expensive, noisy, or need history. See D-8.

- FR-5. The tool emits a **fragmentation flag** when a change adds at least N new private helper methods to one calling method, each helper called exactly once and each with cognitive complexity ≤ k. It applies to refactors and to new code alike. N and k come from config. This counter-pressure makes the "tiny functions" failure mode visible deterministically.
  - Caller counting is by name and argument count within the same file. Because private methods can be called only within their top-level class, this is precise enough without type attribution. Reflection is ignored.
  - Acceptance: Given a refactor that splits one method with cognitive complexity 20 into 6 private helpers, each called once and each with complexity ≤ 3, when `check` runs, then a fragmentation flag names the calling method and the helper count.

- FR-6. A developer can configure the tool with `java.util.Properties` files (no parser dependency). Config holds per-metric thresholds, dead bands, floors, enable/disable switches, fragmentation N and k, and per-path glob overrides, for example a more lenient or excluded `legacy/**`. Globs match repo-relative paths.
  - **Lookup order**, where each layer overrides the one below it:
    1. `--config <path>`.
    2. `$(git rev-parse --git-dir)/backpressure.properties`. Local to one repo and never committed.
    3. `~/.config/backpressure/backpressure.properties`. Machine-wide.
    4. Shipped defaults.
  - **Shipped defaults** are Sonar-style absolute thresholds (for example, cognitive 15) and fixed per-metric dead bands. Test sources (`src/test/**`) get lenient defaults: length and exit count are disabled, and other thresholds are raised.
  - Acceptance: Given `cognitive.threshold=25` in the repo-local config, when a new method scores 20, then no flag appears. When the file is deleted and `check` runs again, then the next layer applies.

- FR-7. A developer can run `backpressure calibrate [paths]` to scan the codebase, print per-metric distributions (p50, p75, p90, p95, max), and write suggested thresholds (p90 of the repo) to the repo-local config file. It suggests thresholds only. Dead bands stay at the shipped values unless edited by hand. This command is not on the agent's hot path.
  - Acceptance: Given the internal repo, when `calibrate` runs, then it writes a valid properties file, and a following `check` uses it.
  - Accepted deviation: `calibrate` requires explicit file or module paths and refuses a whole-repo scan (exit 2 with a usage hint). Per-domain calibration profiles are planned; see [docs/config.md](docs/config.md#extending-to-per-domain-profiles).

- FR-8. Output is compact and machine-parseable. The default is TSV with a header row. `--format json` is also available. Each flag carries: file, method, line, metric, before, after, threshold or rule. Output is sorted for determinism.
  - Exit codes: 0 = no flags and no skipped files, 1 = flags or skipped files, 2 = tool or configuration error.
  - Acceptance: Given the same commit, config, and arguments, when `check` runs twice, then the output is byte-identical.
  - Accepted deviation: TSV renders before and after as one `change` column (`10→25` for a modified method, the bare value for a new one) plus a `rule` column. JSON keeps separate `before`, `after`, and `rule` fields.

- FR-9. One skill covers the tool and the tradeoffs instruction. It is loaded by its description alone, which triggers on writing or modifying Java code. The skill tells implementer agents:
  - **When to run:** after each coherent unit (commit-sized), and always before declaring a task done. Never after every edit.
  - **How to read a flag:** it is a prompt to look at the code, not an instruction to lower the number.
  - **The two allowed responses:** restructure, or accept.
  - **That codebase idioms win over metrics.**
  - **The stop condition:** `ok`, or every remaining flag is accepted.
  - **The tradeoffs instruction** (FR-10).

  The skill contains no threshold numbers. Thresholds live only in config (D-6). The skill calls the launcher by a path relative to the skill directory (FR-12).
  - Acceptance: Across the eval task set, when the skill is installed, then the agent runs `check` at least once before completion in ≥ 95% of tasks.

- FR-10. The skill tells the agent, in a short instruction, to pass the relevant, important tradeoffs back to its caller in its normal reply. The caller is either a user or an orchestrator agent. There is no fixed report format or section. This puts the back pressure on the caller.
  - Acceptance: Given a task whose solution traded a significant rise in complexity for another goal, when the agent finishes, then its reply mentions that tradeoff.

- FR-11. **Single escape hatch for settled patterns.** When a change extends an established pattern in the surrounding code, the agent matches the pattern and accepts the flag as "established pattern" instead of working around it. The tool supports this structurally: baseline deltas mean existing debt is never flagged, and config path overrides can mark known legacy zones.
  - Acceptance: Given a task that adds a branch to a god-object method with cognitive complexity 80, when the agent completes it, then the agent has not restructured code outside the task.

- FR-12. The repo builds one plugin, installable from the Claude Code and Codex marketplaces, with no hooks.
  - The skill directory holds the prebuilt jar and a launcher script under `skills/backpressure/scripts/`. The plugin has no `bin/` directory, because claude.ai and Cowork refuse to install plugins that contain one.
  - The launcher finds the jar relative to its own location (`$(dirname "$0")`). It does not rely on a plugin-root environment variable.
  - The launcher finds a JDK 21 or newer. It checks `JAVA_HOME`, then `java` on `PATH`. It decides from the Java feature version and the presence of the `jdk.compiler` module, never from the vendor name.
  - Acceptance: Given a clean machine with JDK 21 from any distribution (tested at least on Temurin and one other), when the plugin is installed from each marketplace, then an agent runs `backpressure check` successfully with no manual steps.

## Eval runner

An internal runner in `evals/`, not shipped in the plugin. It drives Claude Code headless (`claude -p`) on the eval task set, with and without the plugin, using a pinned config file so results are deterministic across machines (NFR-3). It produces the with/without pairs for AC-1 and measures SM-4 and CM-3 from the run transcripts. It may also try a Stop-hook variant locally as an experiment (D-10). Codex is covered by an install-and-run smoke test (AC-3), not by eval pairs.

## Nonfunctional requirements

- NFR-1. Latency: `check` finishes in p95 ≤ 1.5 s wall clock, JVM startup included, for changes of ≤ 20 files on a standard developer laptop. The `check` target is confirmed by OQ-2 (docs/latency.md).
  - Accepted deviation: the provisional 1M-LOC `calibrate` target is replaced by measured throughput. `calibrate` is meant for a module, not a whole repo. It measures about 80,000 lines per second single-threaded (JDK `java.util`, 238k lines in about 3 s; [docs/config.md](docs/config.md#calibrate)) and 107k lines in 0.7 s with parallel parsing (commons-lang; [docs/latency.md](docs/latency.md)).
- NFR-2. Token cost: ≤ 40 tokens per flag line, checked in a fixture test. Zero flags produce one line.
- NFR-3. Determinism: identical input, config, and arguments produce byte-identical output. Evals depend on this.
- NFR-4. Dependencies: JDK modules only (`java.base`, `jdk.compiler`). No third-party libraries. No network access.
- NFR-5. Robustness: an unparseable file is reported as `skipped` with a reason and never crashes the run. Exit code 2 is reserved for tool or configuration errors.
- NFR-6. Privacy: runs fully locally. No telemetry.
- NFR-7. Parallelism: parse files in parallel only if measurement shows a gain. JVM startup is expected to dominate small changes.

## Constraints and dependencies

- Constraint: The CLI is written in Java with no external dependencies.
- Constraint: Delivery is a plugin for both the Claude Code and Codex marketplaces.
- Constraint: Established architecture and idioms, including god objects, take precedence over metric-driven style.
- Constraint (derived): Parsing uses the javac Tree API (`com.sun.source`, module `jdk.compiler`). That requires a **JDK**, not just a JRE, at runtime.
- Constraint: The target is JDK 21 or newer, which developers install as a prerequisite. The team mostly uses Temurin, but the tool must work with any JDK distribution.
- Constraint: v1 analyzes Java source only.
- Dependency: The `git` CLI, for diff scope and baseline file contents.
- Dependency: The Claude Code plugin spec. Verified: skills can bundle arbitrary files, and the skill's base directory is available to the model, so relative paths work.
- Dependency: The Codex plugin spec. Verified: plugins can bundle skills and arbitrary files, and the model resolves relative paths in `SKILL.md` against the skill directory. Plugins with hooks cannot be listed in the public directory.
- Dependency: A set of 20 or more representative internal tasks for evals and success measurement.
- Dependency: The SonarSource cognitive complexity specification, as the reference definition.

## Success metrics

- SM-1. Style rework rate: the share of human review comments on agent-authored PRs that address structure or maintainability (nesting, function size, decomposition, readability). Target: −50% against the pre-launch baseline, measured over 8 weeks after adoption.
- SM-2. Autonomy span: the median number of agent turns or minutes between human interventions about code style. Target: 2× the baseline over the same window. See OQ-11.
- SM-3. Tradeoff surfacing: the share of tasks where the human agrees, on spot-check, that the agent passed back the significant tradeoffs. Target: ≥ 80% on a sample of 30 tasks.
- SM-4. Adoption: the share of skill-loaded agent tasks that run `check` before completion, measured by the eval runner. Target: ≥ 95%.

## Counter-metrics

- CM-1. Fragmentation: new single-caller private methods per 100 changed LOC on agent PRs must not rise above the pre-launch baseline.
- CM-2. Overhead: per-task tokens and wall-clock time must not grow by more than 10%.
- CM-3. Acceptance rate of flags, measured by the eval runner. A rate near 0% suggests the agent is hillclimbing (fixing every flag). A rate near 100% suggests it is ignoring the tool. Investigate if the rate leaves a 10–60% band (band to be confirmed from evals).
- CM-4. Correctness: the test pass rate on agent PRs must not drop.
- CM-5. Idiom violations: reviewer comments flagging non-idiomatic or allocation-heavy code ("this isn't how we write it here") must not rise.

## Open questions

- OQ-10. Baselines for SM-1 and SM-2: sample review comments on recent agent PRs and categorize them. Owner: requesting team. Needed before launch.
- OQ-11. Can SM-2 be measured without session telemetry, which NFR-6 rules out? If not, drop it or replace it with an eval-based measure.

Resolved: OQ-1 (D-9), OQ-3 (FR-8), OQ-4 (FR-6), OQ-5 (D-10), OQ-6 (FR-5), OQ-7 (FR-12), OQ-8 (Java only), OQ-9 (FR-10), OQ-2 (plain `java -jar` meets NFR-1: p95 1.13 s for a 20-file change on an i7-8850H laptop; a self-created AppCDS archive brings warm p95 to 0.95 s; see [docs/latency.md](docs/latency.md)).

## Acceptance criteria

- AC-1. On 20 or more internal eval tasks run in Claude Code, comparing agents with and without the plugin: blinded human reviewers prefer the with-plugin diffs for maintainability in ≥ 65% of pairs, test pass rate does not fall, and CM-1 is not worse.
- AC-2. NFR-1 latency is met on the internal repo on target laptops.
- AC-3. The plugin installs from both marketplaces and passes UJ-1 end to end in each host.
- AC-4. Metric fixture tests pass against reference definitions, apart from the listed known differences (FR-4).
- AC-5. Legacy test (UJ-3): a task in a god-object class produces no flags for pre-existing complexity, and the agent does not refactor code outside the task.
- AC-6. Goodhart test (FR-5): a deliberately over-decomposed change is flagged for fragmentation.

## Related work

- Technical specification: [TBD]
- Implementation plan: [TBD]
- Research and decisions:
  - D-1. **Measure deltas on changed code, not the absolute state of the repo.** This replaces the idea of scoring legacy leniency by pattern age and "risk to undo". That idea is expensive (git archaeology), noisy, and has no clear definition. Delta measurement gives leniency toward legacy code for free.
  - D-2. **Flags, not scores, with a dead band.** This is the deterministic answer to hillclimbing. If unflagged values are never shown, small deltas produce no output, and decreases are never reported, there is no gradient to climb.
  - D-3. **Pair each pressure with a counter-pressure.** Fragmentation (FR-5) and allocation-in-loop (candidate) push back against the two known Goodhart failures.
  - D-4. **Keep the tool simple and put judgment in the skill.** The tool knows nothing about performance, product intent, or scope. Passing tradeoffs back is the agent's job (FR-10), and the tool supplies the structural side of each tradeoff.
  - D-5. **Use a CLI invoked through the shell, not an MCP tool, for v1.** It works the same in both hosts and has fewer moving parts. Revisit only if OQ-2 shows that a long-lived process is needed for latency.
  - D-6. **Config is machine-local, and the skill never contains numbers.** Calibration changes the tool's flags, and the skill reacts to flags. Developers calibrate without forking the skill. Config is never checked into version control. A repo-local file under `.git/` (FR-6) keeps per-repo path overrides from colliding across repositories on one machine. Accepted risk: one file per repo may not suit every module. If that fails in practice, we will refactor, for example to config shared through the repo.
  - D-7. **Use the javac Tree API as the parser.** It meets the no-dependency rule without a hand-written Java parser.
  - D-8. **Defer duplication, churn hotspots, LCOM, and Halstead.** Each is either expensive on the hot path, needs history, or correlates poorly with reviewer judgment.
  - D-9. **Drop NPath.** This codebase's own evidence names it as the metric that drove the functional-Java failure. It grows exponentially, which works badly with an absolute dead band, and it largely tracks cognitive complexity and nesting. Allocation-in-loops (v1.1 candidate) addresses the failure directly.
  - D-10. **No hooks in the shipped plugin.** The skill loads by its description. A Stop hook running `check` risks turning flags into a gate and encouraging hillclimbing, and Codex does not list plugins with hooks in its public directory. The eval runner may test a hook variant. If SM-4 stays below 95%, that result is the evidence to revisit.
  - D-11. **One measurement unit for all metrics.** sonar-java treats lambdas and anonymous or local classes differently for cognitive and cyclomatic complexity. Output has one row per method, so v1 uses the cognitive rule for all metrics (FR-4).
  - Reference: G. Ann Campbell, "Cognitive Complexity: A new way of measuring understandability", SonarSource whitepaper, v1.7.
  - Reference: sonar-java `CognitiveComplexityVisitor` and `ComplexityVisitor`, for the implementation differences noted in FR-4 and D-11.
