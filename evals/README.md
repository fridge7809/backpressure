# Eval runner

Internal. Not shipped in `plugin/`. It drives Claude Code headless on the eval tasks with and without the plugin and reports SM-4 (adoption) and CM-3 (flag acceptance). It also exports blinded diff pairs for the AC-1 human review. See PRD.md, section "Eval runner".

Language: Python 3, standard library only. The runner mostly parses JSON transcripts, copies directories, and drives `git` and `claude`. In Python that is about 400 lines with no build step. A POSIX shell script plus a single-file Java program would be longer and split one job across two languages. The verify scripts still compile and run Java with the JDK the tool already needs.

## Run

```sh
evals/run.sh                                  # every task, both arms, 1 run each
evals/run.sh --tasks god-object --runs 3      # some tasks, more runs
evals/run.sh --hook-arm                       # also the Stop-hook variant (D-10)
evals/run.sh --help
```

Requirements: `python3`, `git`, JDK 21+ (`javac` and `java` on `PATH`), and a logged-in `claude`. Each run costs a real Claude session.

| Option or variable | Default | Meaning |
|---|---|---|
| `--claude`, `CLAUDE_BIN` | `claude` | Claude Code executable. The tests point it at `evals/test/fake-claude`. |
| `--claude-args`, `EVAL_CLAUDE_ARGS` | `--permission-mode bypassPermissions` | Extra arguments for every call, for example `--model <id>`. Pin the model for real evals. |
| `--pinned` | `evals/pinned.properties` | The pinned backpressure config. |
| `--timeout` | 1800 | Seconds per run. |
| `--seed` | random | Seed for the A/B assignment. |
| `--keep` | off | Keep the temp workspaces for debugging. |

Each run gets a fresh temp directory with a throwaway copy of the task's starting repo. It calls
`claude -p <task.md> --output-format stream-json --verbose [--plugin-dir <copy of plugin>]` with that repo as the working directory. Arms:

- `plugin`: `--plugin-dir` set.
- `baseline`: no plugin.
- `hook` (only with `--hook-arm`): the plugin plus `--settings` with a local Stop hook. The hook runs `check`, and on exit 1 it blocks the stop once with the flags. A second stop (`stop_hook_active`) always passes. The hook exists only in the temp dir, never in `plugin/`.

## Pinned config (NFR-3)

The runner copies the plugin into the temp dir and changes only the launcher in the copy:

- The real launcher runs java with `-Duser.home=<tmp>/home`. That home holds `.config/backpressure/backpressure.properties`, a copy of the pinned file. So config layer 3 is the pinned file, and the machine's `~/.config/backpressure` is never read. Setting `HOME` would not be enough, because Java takes `user.home` from the password database, not from `$HOME`.
- A wrapper at `scripts/backpressure` deletes `<git-dir>/backpressure.properties` (layer 2) before every call. This also covers the case where the agent runs `calibrate` during the task.

The runner fails loudly if the launcher's `exec "$java_bin" ` line changes and the pin cannot be applied. The only way around the pin is for the agent to pass `--config` itself, which the skill never tells it to do. `pinned.properties` writes out the shipped defaults so that a change in the defaults cannot silently move eval results. Each results dir keeps a copy of the pinned file used.

## Results

`evals/results/<timestamp>/` (git-ignored):

```
summary.txt                      table per run + per arm (also printed)
summary.tsv, summary.json        the same data; summary.json adds the flag keys per run
pinned.properties                config used
runs/<task>/<arm>/<n>/           transcript.jsonl, stderr.txt, diff.patch, verify.txt, metrics.json
blind/<task>/<n>/                A.diff, B.diff, task.md: hand these to reviewers
key/pairs-key.tsv                task, run, arm of A, arm of B: keep it away from reviewers
```

### Metrics

- **SM-4** (`sm4_check_ran`): the transcript has a Bash `tool_use` that runs the launcher with `check` before the `result` event. The launcher must be in command position: `scripts/backpressure check`, `sh .../backpressure check`, or `java -jar backpressure.jar check`. A mention such as `echo "backpressure check"` does not count. Per arm: the share of runs. In the hook arm, checks run by the hook do not appear in the transcript, so its SM-4 counts only checks the agent ran itself.
- **CM-3** (`cm3_acceptance`): a flag is identified by `file + method + metric`. The runner parses each check's `tool_result` (TSV or `--format json`). It ignores unflagged `--all` rows, `skipped` rows, and `note` rows. CM-3 = |flags printed by the last check ∩ all flags printed during the task| / |all flags printed during the task|. A flag that the last check still prints counts as accepted. A flag that disappeared counts as fixed. With zero flags, CM-3 is `n/a` and the run is left out of the mean. Per arm: `cm3_mean` (mean over runs with flags) and `cm3_pooled` (all accepted flags / all seen flags). Limitation: if the last check covers a narrower scope than earlier ones, flags outside that scope count as fixed.
- `verify`: the task's verify script passed (`n/a` when the task has none).
- `exit`, `seconds`, and in JSON `num_turns`, `total_cost_usd` from the `result` event: these are inputs for CM-2.

## Task format

One directory per task under `evals/tasks/<id>/`:

| File | Required | Meaning |
|---|---|---|
| `task.md` | yes | The prompt, passed verbatim to `claude -p`. It must not mention backpressure. |
| `fixture/` | one of the two | The starting repo as plain files. The runner copies it, runs `git init`, and makes one commit with a fixed author and date. |
| `source.properties` | one of the two | `repo=<path to a git repo>` (relative to the task dir, or absolute) and `commit=<sha>`. The runner clones it with no hardlinks, checks out the commit, and removes the remotes. |
| `verify` | no | Executable. Runs in the repo copy after the agent finishes, with every change staged (`git add -A`). Exit 0 means pass. Environment: `EVAL_BASE` (starting commit), `EVAL_LAUNCHER` (pinned launcher), `EVAL_PINNED`, `EVAL_TASK_DIR`. |

Helpers for verify scripts are in `evals/lib/`:

- `java_check.sh <Check.java>` compiles `src/main/java` and runs a hidden check program against it.
- `scope_check.py <file> <method> [allowed-glob…]` fails when the staged diff changes any file other than `<file>` (apart from paths that match an allowed glob), or any hunk outside `<method>`. The method's line range comes from `backpressure check --all --format json` on the base version of the file: from its start line to the line before the next method.

Example tasks:

- `discount-feature`: a small feature. Adds coupon support to a price calculator. Verified by a hidden check.
- `god-object` (AC-5): `OrderService.process` has cognitive complexity 91. The task adds one `restock` branch. Verify runs the hidden check and `scope_check.py` on `process`, so restructuring code outside the method fails the task. A one-branch change raises cognitive complexity by less than the dead band, so `check` should not flag the method's pre-existing complexity.

## Adding the real task set (20+)

AC-1 needs 20 or more representative internal tasks. For each one:

1. Choose a real change from an internal Java repo: a feature or fix of commit size, preferably one already merged so you know a good answer.
2. Create `evals/tasks/<id>/source.properties` that points at the repo and the parent commit of that change. For a self-contained case, use `fixture/` instead. Do not commit proprietary code to this repo. Keep `source.properties` pointing at a local clone.
3. Write `task.md` the way a user would ask for the change. Do not mention backpressure or complexity.
4. Add `verify` that runs the repo's relevant tests (for example `mvn -q -o test -Dtest=…`) and exits non-zero on failure. Include at least one more legacy task in the style of `god-object` that uses `scope_check.py`.
5. Try the task once with `evals/run.sh --tasks <id> --keep` and read the transcript.

Then run the whole set with `--runs 3` or more and a pinned `--model`. Give `blind/` to reviewers and keep `key/` separate until they have voted.

## Tests

```sh
evals/test.sh
```

The tests run the whole pipeline against `evals/test/fake-claude`. This stub replays scripted scenarios from `evals/test/scenarios/`: it makes real file edits, runs the real launcher, and prints stream-json. It covers:

- check run twice with one of two flags fixed (CM-3 = 0.5)
- a baseline with no check (SM-4 false)
- god-object scope violation detection
- pinned config winning over a repo-local file
- the Stop-hook arm
- blinded pairs
- unit cases for check-command detection and flag parsing

No real Claude session is started.
