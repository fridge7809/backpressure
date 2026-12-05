# Long-haul eval: orchestrator

Runs the three-stage tasks in `tasks/<id>/` against `claude -p`, with and without the backpressure plugin, and
aggregates the results. `CONTRACT.md` defines the tasks, the oracle format, and the results layout. This file
covers how to run it.

## Setup (once)

Every claude call runs with a fresh, empty `CLAUDE_CONFIG_DIR` inside the cell's temp work dir. This keeps out
your personal skills, plugins, hooks, settings, MCP servers, CLAUDE.md, memory, and sessions. An empty config
dir has no login, so give it a token:

    claude setup-token                          # once; uses your subscription
    export CLAUDE_CODE_OAUTH_TOKEN=<token>      # or set ANTHROPIC_API_KEY instead
    evals/longhaul/wave.sh --preflight          # one tiny real call per arm; check the inventories

`wave.sh` stops at once with a one-line hint when neither variable is set. `--preflight` makes one call per arm
("Reply with the word ok.", `--max-budget-usd 0.05`) with the exact flags and environment of a wave. It prints
each arm's tools, plugins, skills, slash commands, agents, and MCP servers side by side, and exits 1 on a
violation. Run it before each batch of waves. API-key users can set `BARE=1` in `matrix.env` to add `--bare`.
Do not set it with an OAuth token, because `--bare` ignores OAuth.

## Run a wave

    evals/longhaul/wave.sh                 # the default matrix, wave number picked automatically; asks to confirm
    evals/longhaul/wave.sh --dry-run       # print the plan only
    evals/longhaul/report.sh               # aggregate every wave of the current version

A wave runs every cell (task × model × effort × arm) once. The defaults come from `matrix.env`: tasks `routing
ledger sheet`, model `sonnet`, efforts `low medium`, arms `skill noskill`, judge `opus`, `STAGE_TIMEOUT=900`,
`STAGE_BUDGET_USD=5`, `JOBS=6`. An environment variable with the same name overrides the file, and a flag
overrides both:

    wave.sh [-j N] [--wave N|auto] [--tasks a,b] [--models m] [--efforts low,medium] [--arms skill,noskill]
            [--plugin <dir>] [--config <file>] [--judge-model M] [--stage-timeout S] [--stage-budget USD]
            [--no-judge] [--dry-run] [--yes]

`wave.sh` prints the plan (cells, stages left, an upper bound on wall time, the cost cap) and asks before it
starts, unless you pass `--yes`. At the end it runs the judge on every pair where both arms finished.

### More data, and usage limits

Each wave adds one paired observation per (task, model, effort). To get more data, run more waves. You can
run them on different days. `report.sh` pools every wave under the same version label.

Every wave can be resumed:

- Ctrl-C kills the running agents and leaves every finished stage in place. Run the same command again to
  continue. `--wave auto` (the default) resumes the last wave if it is unfinished and has the same matrix.
  Otherwise it starts a new wave.
- A stage counts as finished only when its `metrics.json` exists. An unfinished stage reruns from the tree
  saved after the previous stage, in a new session.
- If claude fails before the agent does any work, or reports a usage or rate limit, an auth error, or an
  overload, the wave stops with exit code 3. That stage stays unfinished. Rerun the wave after the limit
  resets.
- A stage that hits `STAGE_TIMEOUT` or the budget cap is finished, not retried. The cap is part of the
  treatment, and the report counts these stages.
- If one cell crashes in the orchestrator, the wave records the traceback in `cell.json` and runs the other
  cells. A rerun retries the crashed cell.
- Two runs of the same wave cannot overlap. A lock file prevents it.

To run a large matrix in parts, use `--tasks`/`--efforts` subsets with the same `--wave N`. Each part adds
cells to `wave.json`.

## What one cell does

Each stage is a brownfield handoff: a new `claude -p` session with no memory of earlier stages. The code is the
only record of earlier requirements. See CONTRACT.md, "Stages are brownfield handoffs".

1. The cell prepares the stage-k workspace in `$LONGHAUL_WORK/<label>/wave-<n>/<task>/<model>-<effort>/<arm>/repo`.
   `$LONGHAUL_WORK` defaults to `$TMPDIR/bp-longhaul`, which is outside the repo. The workspace holds:
   - the skeleton, or the tree saved after stage k-1
   - a fresh `.git` with commits `initial`, then one `update` per finished stage, all with a fixed author and
     date. The orchestrator builds this history from its own bare snapshot repo (`snap.git`, outside the
     workspace). No agent commit, message, branch, tag, reflog entry, or object carries over.
2. The cell runs one session:

       CLAUDE_CONFIG_DIR=<cell>/claude-config  (fresh and empty for every stage)
       claude -p "$(cat tasks/<t>/stage<k>.md)" --model M --effort E --output-format stream-json --verbose \
         --permission-mode bypassPermissions --setting-sources "" --strict-mcp-config --no-session-persistence \
         --session-id <new uuid> --disallowedTools "Read(//<eval repo>/**),Edit(...),Read(~/.claude/**),..." \
         --max-budget-usd $STAGE_BUDGET_USD [--plugin-dir <pinned plugin copy>] [--bare]

   - `--setting-sources ""` loads no user, project, or local settings. In claude 2.1.311 the parser maps `""`
     to an empty list.
   - The deny rules only lower the chance of a leak. Leak detection decides contamination.
   - The only difference between the arms is `--plugin-dir`.
3. After each stage, the cell:
   - scans the transcript. Contamination is any tool call whose input names the eval repo, the tickets,
     oracle, or results, `~/.claude`, or another cell's workspace. Isolation is checked against the
     `system/init` inventory: the noskill arm may have no plugin, MCP server, namespaced or personal skill;
     the skill arm may have only the backpressure plugin and its skill.
   - removes leak-prone files. It keeps `src/**`, `build.sh`, and `.gitignore`, restores `README.md` from the
     skeleton, and deletes everything else (CLAUDE.md, AGENTS.md, `.claude/`, notes). The removed paths go
     in `metrics.json`.
   - writes `diff.patch` from the snapshots, not from the agent's git.
   - runs `./build.sh` (`build.txt`), copies the jar to `stage<k>/app.jar`, and runs `run-oracle.sh` on the
     agent's code as written, with `JAR_STAGE1..k` exported.
   - after stages 1 and 2 only, strips comments for the next stage (`lib/strip_comments.py`). This removes
     `//`, `/* */`, and Javadoc from `.java` under `src/` with a lexer that respects strings, chars, escapes,
     and text blocks. It also removes full-line `#` comments from `*.sh` and `build.sh` (keeping the
     shebang), and deletes `.md`, `.txt`, `.adoc`, and `.rst` files under `src/`. If the stripped copy fails
     to build where the original built, the stage is marked `strip_failed` and the original code carries on.
   - writes `metrics.json`: SM-4, CM-3, check runs, flags, turns, cost, seconds, timeout, build and oracle
     totals, `inventory`, `isolation_violation`, `contaminated` with evidence, `removed_paths`, and
     `comments_stripped`.
4. After stage 3, the cell writes `final/src.tar.gz` (stage-3 code with comments, as written),
   `final/check-all.json`, and `cell.json`. `check-all.json` comes from `check --all --format json` with every
   `src/main/java/**/*.java` path given explicitly. It always uses shipped defaults, even when `--config` is
   set, so structural numbers stay comparable across configs.

### Pinned plugin copy

The skill arm loads a copy of the plugin, made the same way as in `evals/run.py`. The copy's launcher runs
java with `-Duser.home=<cell>/pinned/home`. That home has no config, so the shipped defaults apply.
`--config <file>` places that file there instead. A wrapper deletes the repo-local
`<git-dir>/backpressure.properties` before each call. The machine's `~/.config/backpressure` is never read.

## The judge

For every (task, model, effort) where both arms finished stage 3, `lib/judge.py` builds a single prompt. The
prompt has:

- the three stage tickets
- both final trees: every text file under `src/main` and `src/test`, with paths, labelled A and B in random
  order

It sends the prompt on stdin to `claude -p --model $JUDGE_MODEL --tools "" --setting-sources ""
--strict-mcp-config --no-session-persistence` from an empty temp cwd, with its own empty `CLAUDE_CONFIG_DIR`, and asks for
`{"preference":"A|B|tie","confidence":"low|med|high","reasons":[...]}`.

- `judge/key.tsv` maps A and B to the arms. The judge never sees the key.
- The judge never sees arm names, transcripts, or oracle results. Comment lines that mention backpressure
  are removed. Any other mention is replaced with `tool`. `verdict.json` records the counts under `scrub`.
- `judge.sh [--wave N|all] [--label L] [--redo]` reruns the judge alone. It judges only pairs that have no
  verdict yet. `--redo` discards the verdicts but keeps the key.

## Results layout

    results/<label>/version.json
    results/<label>/wave-<n>/wave.json, wave.log
    results/<label>/wave-<n>/<task>/<model>-<effort>/<arm>/
        stage<k>/transcript.jsonl stderr.txt build.txt app.jar oracle.json oracle.txt diff.patch metrics.json
        stage<k>/strip-build.txt                            # build of the comment-stripped copy (stages 1-2)
        stage<k>/resume/workspace.tar.gz                    # cleaned tree the next stage starts from
        final/src.tar.gz check-all.json
        cell.json                                           # status: done | error | incomplete
    results/<label>/wave-<n>/judge/key.tsv
    results/<label>/wave-<n>/judge/<task>/<model>-<effort>/prompt.txt verdict.json judge-raw-*.txt
    results/<label>/report.txt report.json
    results/compare-<A>-vs-<B>/report.txt report.json

`LONGHAUL_RESULTS`, `LONGHAUL_WORK`, `LONGHAUL_TASKS_DIR`, and `CLAUDE_BIN` override the locations. The tests
use them.

## Report

`report.sh [--label L]` writes `report.txt` and `report.json` for one version label. The default label is the
current plugin's. The report has a block for each task × model × effort, and a pooled block. Each block shows
skill against noskill for these rows:

- final oracle failures (the primary outcome): the mean per cell, the paired skill−noskill difference for each
  wave, and an exact two-sided sign test with its n
- regressions: cases that pass after stage k and fail at a later stage
- build failures, timeouts, and budget stops
- the median time of each perf case
- the judge's win rate, counting only decided verdicts
- SM-4: the share of stages that ran `check`
- CM-3: pooled, with the number of flags seen
- the medians of cost, turns, and minutes for each cell (CM-2)
- structural medians from `check-all.json`

The report lists contaminated cells and cells with isolation violations, and leaves them out of the primary
outcome. Pairs whose arms saw different built-in tools are left out as well. A separate line shows the result
with all of them included.

With fewer than 6 non-tied pairs, a sign test cannot reach p < 0.05. The report says so on every row where
this applies. Read those rows as descriptive.

`report.sh --compare <labelA> <labelB>` puts the paired skill−noskill difference for each version side by side
and shows the delta (B−A). `report.sh --list` shows which labels have results.

## Evaluate another backpressure version

The version label is `<plugin.json version>+<short sha>[-dirty][-cfg<hash8>]`. The sha and the dirty flag
apply to the plugin directory only. `version.json` records the sha256 of `SKILL.md`, the jar, the launcher,
and the config. A later run under the same label that finds different hashes refuses to run, because one
label must always mean the same bits.

    git worktree add /tmp/bp-old <commit> && (cd /tmp/bp-old && <build the jar into plugin/>)
    evals/longhaul/wave.sh --plugin /tmp/bp-old/plugin          # results under results/<old label>/
    evals/longhaul/wave.sh --config my.properties               # same plugin, different pinned config
    evals/longhaul/report.sh --compare <old label> <new label>

Each version has its own no-skill arm. This keeps the comparison paired within a version, even when the model
drifts between runs.

## Cost and time

These numbers are rough. Measure them on your first wave.

- **Wall time.** The upper bound is ⌈cells / -j⌉ × 3 × `STAGE_TIMEOUT`. For the default 12 cells at `-j 6`,
  that is 2 × 3 × 15 min = 90 min. Most stages finish well under the cap, so a wave usually takes 30–60
  minutes. Each cell's stages run one after another.
- **Agent cost.** The cap is stages × `STAGE_BUDGET_USD`: 36 × $5 = $180 for each default wave. Expect much
  less. A sonnet stage at low or medium effort usually costs $0.3–2, which puts a wave at about $15–60.
- **Judge cost.** The judge runs once per pair, so 6 pairs for each default wave. Each prompt holds two source
  trees. On opus, expect roughly $0.5–2 per pair.

Run real waves on an otherwise idle machine. Perf cases record wall time, and other load on the machine
skews them.

To fit a wave into a usage window, lower `-j`, or split it with `--tasks` or `--efforts`. If you hit the limit,
rerun the wave later.

## Tests

    evals/longhaul/test.sh

The tests take about 3 minutes and use `test/fake-claude`. They never start a real claude. The fixture tasks in
`test/tasks/` (`greet`, `sum`) have 2–3 oracle cases per stage. `sum` also has a perf case and a `JAR_STAGE1`
case.

The tests cover:

- the comment stripper on a hostile fixture (`test/strip/`)
- the auth fail-fast and `--preflight` with clean and violating fake init events
- a full wave: both arms, 2 tasks, `-j 2`
- one fresh session per stage, the rebuilt git history, leak-file removal, and comment stripping
- a rerun of the finished wave, which does nothing
- Ctrl-C during stage 2, then a resume
- an isolation violation and a contaminated cell, both excluded by the report
- a usage-limit stop, then a rerun
- a crashing cell
- `judge.sh` and `report.sh`, including `--compare`

The fake copies `reference/stage<k>/src` into the workspace. In the skill arm, it also runs the pinned
launcher's `check` for real.
