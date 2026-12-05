# Long-haul eval: contract

This is the shared contract between the orchestrator (`wave.sh`, `lib/`) and the tasks (`tasks/<id>/`). Every file named here is required.

## Hypothesis

A weaker model at lower reasoning effort writes code with fewer defects when it uses the backpressure skill and tool. "Defect" means a failure in a hidden oracle test suite, measured after the final requirement is delivered. The eval compares **versions** of backpressure (skill + CLI + shipped config), each against the no-skill arm. It does not pick configs or thresholds.

Primary outcome: oracle failures after stage 3 (fewer is better), paired skill vs no-skill within the same (task, model, effort, wave).
Secondary outcomes:
- regressions: oracle cases that pass after stage k and fail later
- build success per stage
- performance (task-specific timings)
- a blinded LLM judge's maintainability preference
- SM-4 and CM-3 from the transcripts
- cost, turns, and wall time (CM-2)

## Matrix

One **wave** is one run of every cell:

    cell = task × model × effort × arm

Defaults: tasks `routing ledger sheet`, model `sonnet`, efforts `low medium`, arms `skill noskill`. That is 12 cells per wave, 3 stages each. More data means running more waves. A wave must finish in about an hour with `-j 6`, so each stage has a wall-clock cap (`STAGE_TIMEOUT`, default 900 s) and a budget cap (`STAGE_BUDGET_USD`).

## Workspace an agent sees

Each cell starts from a fresh copy of `skeleton/`, which is the same for every task, in a temp dir outside this repo, after `git init` and one commit. The agent never sees `tasks/<id>/oracle/` or `tasks/<id>/reference/`.

Skeleton:
- `build.sh`: compiles `src/main/java/**/*.java` with `javac --release 21` into `build/app.jar` with Main-Class `app.Main`. It uses JDK 21 only, with no third-party libraries and no network. Agents may edit it, but the contract below must still hold.
- `src/main/java/app/Main.java`: a stub that prints usage to stderr and exits 2.
- `src/test/java/`: empty. Agents may write tests as plain `main` programs or a script; JUnit is not available.
- `README.md`: the CLI contract below.

### CLI contract (every task)

- Build: `./build.sh` exits 0 and produces `build/app.jar`.
- Run: `java -jar build/app.jar <command> [args...]`
- Output: results on stdout, exactly as the task specifies. Diagnostics go to stderr.
- Exit codes: 0 on success; 1 when the input is invalid or the domain rejects it (the message goes to stderr); 2 for a usage error.
- Determinism: the same input gives byte-identical stdout.

## Stages are brownfield handoffs (fresh session per stage)

Each stage is a **new** `claude -p` session with no memory of earlier stages. Context-window growth would otherwise be confounded with the cross-stage signal. The implementer can rely only on the code and its existing tests as the single source of truth, as in brownfield work.

Between stages the orchestrator:
- Rebuilds the workspace's git history from its own snapshots: a fresh `.git` with commits `initial` and then one `update` per finished stage, with a fixed author and date. Agent-written commit messages, branches, tags, the reflog, and unreachable objects never carry over.
- Removes leak-prone files, so that only code, tests, and build files remain: everything outside `src/` except `build.sh` and `.gitignore`, which are kept, and `README.md`, which is restored to the skeleton's. This covers `CLAUDE.md`, `AGENTS.md`, `.claude/`, notes, and ticket copies. Comments are stripped as well. Every `//`, `/* */`, and Javadoc comment in `.java` files goes; full-line `#` comments go from shell scripts (shebang kept). Doc-like files under `src/` (`.md`, `.txt`, `.adoc`, `.rst`) are deleted. The next implementer learns earlier requirements only from code identifiers, structure, and tests. Stripping uses a real Java lexer that respects string, char, and text-block literals. If a stripped snapshot no longer builds when the unstripped one did, the stage is marked `strip_failed` and the unstripped code is used. The final snapshot (after stage 3) is not stripped, so the judge and check-all see the code exactly as written.
- Runs every stage with `--no-session-persistence`, so no transcript is saved under `~/.claude/projects` for a later stage to find. It also uses a fresh temp HOME-independent workspace path.

Leak detection: the orchestrator scans each stage transcript for tool calls that touch the eval repo (tickets, oracle, results), `~/.claude`, or other cells' workspaces. It marks such a stage `contaminated` in metrics.json and cell.json. The report shows contaminated cells and leaves them out of the primary outcome.

Tickets for stages 2 and 3 are written as brownfield tickets: "the app in this repo does X; change/add Y". They never refer to earlier tickets ("part 1", "as before", "thanks for…"). The code is the only record of earlier requirements. A ticket describes a behaviour change explicitly ("tax was charged on the subtotal; from now on…") only where the change matters to the new requirement.

## Task layout: `tasks/<id>/`

    stage1.md, stage2.md, stage3.md   prompts, given verbatim, one per stage
    oracle/cases/<case-id>/           hidden test cases (format below)
    oracle/data/                      shared input files cases may reference (generated is fine)
    oracle/gen/                       optional generators for large inputs (deterministic, seeded)
    reference/stage1/ stage2/ stage3/ reference solution snapshots: a full workspace (skeleton + src), for validation and the fake-claude e2e test
    README.md                         what the task tests, the failure modes it tempts, the oracle coverage per stage

Stage prompts:
- Written as a teammate's ticket. They never mention backpressure, metrics, complexity, or the eval.
- Each later stage builds on and **changes** earlier behaviour, the way real requirements do. It is phrased as a brownfield ticket against the existing app, with no references to earlier tickets (see "Stages are brownfield handoffs").
- Each one states the exact command syntax and output format, and gives 2–4 examples. The oracle checks only what the prompts specify.
- Identical for every arm, model, and effort. The skill arm differs only by `--plugin-dir`.

## Oracle case format: `oracle/cases/<case-id>/`

    stage           1, 2 or 3: the first stage whose requirements the case tests
    cmd             one line: the arguments after `java -jar app.jar`. $DATA expands to oracle/data, $WORK to a fresh per-case scratch dir
    stdin           optional
    expected        optional: the expected stdout (compared exactly, after normalizing the trailing newline)
    expected_exit   optional, default 0
    check           optional executable: `check <stdout-file> <exit-code> <case-dir>`, exit 0 = pass. Used instead of `expected` when the output is not unique (for example any valid shortest path)
    kind            optional: `perf`. Its wall time is recorded under `perf.<case-id>`. It must still pass to count
    setup           optional executable run before cmd with WORK and JAR set (for multi-step scenarios, e.g. ledger command sequences); may run the jar several times
    timeout         optional seconds, default 20

A scenario that needs several commands uses `setup` to run the earlier steps, and `cmd` for the step being checked.

`setup` and `check` see `JAR` (the jar under test) and `DATA`. The orchestrator also exports `JAR_STAGE1`, `JAR_STAGE2`, and `JAR_STAGE3` when that stage's build exists: the same agent's own earlier jars. A migration case can then write data with the stage-2 jar and read it with the final one. A case that needs one of these must fail (not skip) when it is unset.

`run-oracle.sh <app.jar> <tasks/<id>/oracle> <max-stage> <out.json>` runs every case with stage ≤ max-stage and writes:

    {"passed": n, "failed": n, "cases": {"<id>": {"stage":1,"pass":true,"exit":0,"ms":123,"kind":"perf"|null}}}

Validation every task must pass (`tasks/<id>/validate.sh`):
- `reference/stageN` builds, and passes 100% of the cases with stage ≤ N, for N = 1..3.
- `reference/stageN` fails at least one case of stage N+1. This shows the cases really test the new stage.
- The bare skeleton fails every case.

## Results layout

    results/<version-label>/version.json            plugin.json version, git sha (+dirty), sha256 of SKILL.md, jar, launcher, config file (if any)
    results/<version-label>/wave-<n>/<task>/<model>-<effort>/<arm>/
        stage<k>/transcript.jsonl, stderr.txt, build.txt, oracle.json, diff.patch (vs previous stage), metrics.json
        final/src.tar.gz, final/check-all.json (backpressure check --all --format json over the final src, shipped defaults)
        cell.json                                     summary of this cell
    results/<version-label>/wave-<n>/judge/<task>/<model>-<effort>/{prompt.txt, verdict.json}
    results/<version-label>/wave-<n>/judge/key.tsv    A/B → arm; never shown to the judge
    results/<version-label>/report.{txt,json}         all waves aggregated

`version-label` = `<plugin.json version>+<git short sha>[-dirty][-cfg<hash8>]`.
