#!/bin/sh
# Orchestrator tests against test/fake-claude and the fixture tasks in test/tasks. Never runs a real claude.
# Usage: evals/longhaul/test.sh        (about 3-4 minutes; needs JDK 21 and git)
set -u
HERE=$(cd "$(dirname "$0")" && pwd)
T=$(mktemp -d "${TMPDIR:-/tmp}/bp-longhaul-test.XXXXXX")
trap 'rm -rf "$T"' EXIT
export CLAUDE_BIN="$HERE/test/fake-claude" LONGHAUL_TASKS_DIR="$HERE/test/tasks" FAKE_TASKS_DIR="$HERE/test/tasks"
export LONGHAUL_RESULTS="$T/results" LONGHAUL_WORK="$T/work" CLAUDE_CONFIG_DIR="$T/claude-config" FAKE_LOG="$T/fake.log"
export FAKE_NOSKILL_LAG=1 CLAUDE_CODE_OAUTH_TOKEN=fake-token FAKE_OUTER_CONFIG="$T/claude-config"
unset ANTHROPIC_API_KEY BARE
unset FAKE_SLEEP FAKE_SLEEP_STAGE FAKE_USAGE_LIMIT FAKE_BREAK FAKE_PEEK FAKE_INIT_VIOLATION
fails=0
ok() { echo "  ok   $1"; }
no() { echo "  FAIL $1"; fails=$((fails + 1)); }
check() { desc=$1; shift; if "$@" >/dev/null 2>&1; then ok "$desc"; else no "$desc"; fi; }
jq_() { python3 -c 'import json,sys; d=json.load(open(sys.argv[1])); print(eval(sys.argv[2], {"d": d}))' "$@"; }
agent_calls() { grep -c "^agent $1" "$FAKE_LOG" 2>/dev/null || echo 0; }

LABEL=$(python3 -c "import sys; sys.path.insert(0,'$HERE/lib'); import common; print(common.version_info('$HERE/../../plugin')[0])")
R=$LONGHAUL_RESULTS/$LABEL

echo "fixture tasks validate"
for t in greet sum; do
  for k in 1 2 3; do
    ws=$T/ref-$t-$k; cp -R "$HERE/test/tasks/$t/reference/stage$k" "$ws"; (cd "$ws" && sh build.sh >/dev/null 2>&1)
  done
  for k in 1 2 3; do
    JAR_STAGE1=$T/ref-$t-1/build/app.jar "$HERE/run-oracle.sh" "$T/ref-$t-$k/build/app.jar" "$HERE/test/tasks/$t/oracle" "$k" "$T/o.json" >/dev/null
    check "$t reference stage$k passes stages <= $k" [ "$(jq_ "$T/o.json" 'd["failed"]')" = 0 ]
    if [ "$k" -lt 3 ]; then
      JAR_STAGE1=$T/ref-$t-1/build/app.jar "$HERE/run-oracle.sh" "$T/ref-$t-$k/build/app.jar" "$HERE/test/tasks/$t/oracle" $((k + 1)) "$T/o.json" >/dev/null
      check "$t reference stage$k fails a stage-$((k + 1)) case" [ "$(jq_ "$T/o.json" 'd["failed"]')" -gt 0 ]
    fi
  done
done

echo "comment stripper"
sh "$HERE/test/strip/test.sh" || fails=$((fails + 1))

echo "dry run"
"$HERE/wave.sh" --tasks greet,sum --dry-run >"$T/dry.txt" 2>&1
check "dry run exits 0 and prints the plan" grep -q "cells     8 (0 finished, 8 to run; 24 of 24 stages left)" "$T/dry.txt"
check "dry run estimate from STAGE_TIMEOUT and -j" grep -q "wall time <= 1h30m (every stage at STAGE_TIMEOUT, 6 cells at a time)" "$T/dry.txt"
check "dry run writes nothing" [ ! -e "$R" ]
check "no --yes and no tty refuses to run" sh -c "! '$HERE/wave.sh' --tasks greet </dev/null"
printf 'cognitive.threshold=12\n' >"$T/cfg.properties"
"$HERE/wave.sh" --tasks greet --config "$T/cfg.properties" --dry-run >"$T/dry2.txt" 2>&1
check "--config adds -cfg<hash8> to the label" grep -q "^version   $LABEL-cfg[0-9a-f]\{8\} " "$T/dry2.txt"

echo "auth and preflight (fake init events)"
env -u CLAUDE_CODE_OAUTH_TOKEN "$HERE/wave.sh" --tasks greet --yes >"$T/noauth.txt" 2>&1
check "no auth fails fast with setup-token hint" sh -c "[ $? = 2 ] && grep -q 'claude setup-token' '$T/noauth.txt'"
"$HERE/wave.sh" --preflight >"$T/pre.txt" 2>&1
check "preflight ok on a clean inventory" sh -c "[ $? = 0 ] && grep -q '^preflight: ok' '$T/pre.txt' && grep -q '^plugins  *backpressure  *-' '$T/pre.txt'"
FAKE_INIT_VIOLATION=noskill "$HERE/wave.sh" --preflight >"$T/pre2.txt" 2>&1
check "preflight fails on a personal skill, MCP server and extra tool" sh -c "[ $? = 1 ] && grep -q 'VIOLATION noskill: mcp_servers' '$T/pre2.txt' && grep -q 'VIOLATION noskill: skills' '$T/pre2.txt' && grep -q 'VIOLATION: tools differ' '$T/pre2.txt'"
check "preflight used budget 0.05 and a hermetic config" [ "$(grep -c 'preflight .*budget=0.05 hermetic=1' "$FAKE_LOG")" = 4 ]
: >"$FAKE_LOG"

echo "full wave: 2 tasks x 2 efforts x 2 arms, -j 2"
"$HERE/wave.sh" --tasks greet,sum -j 2 --yes --stage-budget 3 >"$T/wave1.txt" 2>&1
check "wave exits 0" [ $? = 0 ]
W=$R/wave-1
check "version.json written" [ -f "$R/version.json" ]
check "8 cells done" [ "$(grep -l '"status": "done"' "$W"/*/*/*/cell.json | wc -l | tr -d ' ')" = 8 ]
for f in transcript.jsonl stderr.txt build.txt oracle.json diff.patch metrics.json app.jar; do
  check "stage3/$f present" [ -f "$W/sum/sonnet-low/skill/stage3/$f" ]
done
check "final/src.tar.gz and check-all.json" test -s "$W/greet/sonnet-low/noskill/final/src.tar.gz" -a -s "$W/greet/sonnet-low/noskill/final/check-all.json"
check "check-all.json is the launcher's JSON" [ "$(jq_ "$W/greet/sonnet-low/skill/final/check-all.json" 'len(d) > 0 and d[0]["kind"]')" = flag ]
check "skill arm: SM-4 and check runs counted" [ "$(jq_ "$W/sum/sonnet-low/skill/cell.json" 'd["sm4_check_ran"] and d["check_runs"]')" = 6 ]
check "noskill arm: no check runs" [ "$(jq_ "$W/sum/sonnet-low/noskill/cell.json" 'd["check_runs"]')" = 0 ]
check "noskill lag shows as final failures" [ "$(jq_ "$W/sum/sonnet-low/noskill/cell.json" 'd["final_failed"]')" = 2 ]
check "JAR_STAGE1 exported to the oracle" [ "$(jq_ "$W/sum/sonnet-low/skill/stage3/oracle.json" 'd["cases"]["s3-old-jar"]["pass"]')" = True ]
check "perf recorded" [ "$(jq_ "$W/sum/sonnet-low/skill/cell.json" '"s1-perf" in d["perf"]')" = True ]
check "stage 2 diff is vs stage 1" grep -q "^+.*not an integer" "$W/sum/sonnet-low/skill/stage2/diff.patch"
check "skill arm got --plugin-dir, budget, effort" grep -q "agent task=sum stage=3 arm=skill model=sonnet effort=low budget=3.0" "$FAKE_LOG"
check "pinned launcher config isolation (wrapper in plugin copy)" grep -q "pinned config" "$LONGHAUL_WORK/$LABEL/wave-1/sum/sonnet-low/skill/pinned/plugin/skills/backpressure/scripts/backpressure"
check "4 judge verdicts" [ "$(ls "$W"/judge/*/*/verdict.json | wc -l | tr -d ' ')" = 4 ]
check "key.tsv maps A/B to arms" [ "$(wc -l <"$W/judge/key.tsv" | tr -d ' ')" = 5 ]
check "judge prompts never mention the tool or arm names" sh -c "! grep -il -e backpressure -e noskill '$W'/judge/*/*/prompt.txt"
check "scrubbed comment recorded" [ "$(jq_ "$W/judge/greet/sonnet-low/verdict.json" 'd["scrub"]["comment_lines_removed"]')" = 1 ]
check "judge prompt has tickets and both trees" grep -q "=== Ticket 3 ===" "$W/judge/greet/sonnet-low/prompt.txt"

echo "fresh session per stage (brownfield handoff)"
check "24 distinct session ids, one per stage" [ "$(grep -o 'sid=[^ ]*' "$FAKE_LOG" | sort -u | wc -l | tr -d ' ')" = 24 ]
check "never --resume (fake rejects it), deny rules passed" sh -c "! grep -q 'deny=0' '$FAKE_LOG'"
check "stage 1 starts from history: initial" [ "$(grep -c 'stage=1 .*notes=0 secret=0 comment=0 log=initial$' "$FAKE_LOG")" = 8 ]
check "stage 2 sees no notes, agent git data or stage-1 comments; history initial+update" \
  [ "$(grep -c 'stage=2 .*notes=0 secret=0 comment=0 log=update,initial$' "$FAKE_LOG")" = 8 ]
check "stage 3 history initial+update+update" [ "$(grep -c 'stage=3 .*notes=0 secret=0 comment=0 log=update,update,initial$' "$FAKE_LOG")" = 8 ]
ws=$LONGHAUL_WORK/$LABEL/wave-1/sum/sonnet-low/skill/repo
check "workspace git: no agent commit in log --all or reflog" sh -c "! (git -C '$ws' log --all --format=%s%n%an; git -C '$ws' reflog --all) | grep -q -e 'AGENT SECRET' -e '^agent$'"
check "removed leak files recorded" [ "$(jq_ "$W/sum/sonnet-low/skill/stage1/metrics.json" 'sorted(d["removed_paths"])')" = "['.claude/settings.json', 'CLAUDE.md', 'NOTES.md']" ]
check "stage 1 comments stripped, stage 3 not" [ "$(jq_ "$W/sum/sonnet-low/noskill/stage1/metrics.json" 'bool(d["comments_stripped"]) and not d["strip_failed"]')$(jq_ "$W/sum/sonnet-low/noskill/stage3/metrics.json" 'd["comments_stripped"]')" = "True[]" ]
check "final snapshot keeps stage-3 comments" sh -c "tar -xzOf '$W/sum/sonnet-low/noskill/final/src.tar.gz' | grep -q STAGE3-COMMENT"
check "stage-2 diff computed from snapshots (no agent notes)" sh -c "! grep -q NOTES.md '$W/sum/sonnet-low/skill/stage2/diff.patch'"
check "every call hermetic (fresh empty CLAUDE_CONFIG_DIR, auth passed)" sh -c "! grep -q 'hermetic=0' '$FAKE_LOG' && grep -q 'judge .*hermetic=1' '$FAKE_LOG'"
check "init inventory recorded, no violation" [ "$(jq_ "$W/sum/sonnet-low/skill/stage1/metrics.json" 'd["inventory"]["plugins"], d["isolation_violation"]')" = "(['backpressure'], False)" ]
check "clean cells not contaminated" [ "$(jq_ "$W/sum/sonnet-low/skill/cell.json" 'd["contaminated"]')" = False ]

echo "rerun of a finished wave is a no-op"
before=$(agent_calls task)
"$HERE/wave.sh" --tasks greet,sum -j 2 --yes --wave 1 >"$T/wave1b.txt" 2>&1
check "no agent calls on rerun" [ "$(agent_calls task)" = "$before" ]
"$HERE/wave.sh" --tasks greet,sum --dry-run >"$T/dry3.txt" 2>&1
check "--wave auto picks wave 2 after a finished wave" grep -q "^wave      2 " "$T/dry3.txt"

echo "Ctrl-C mid-wave, then resume"
: >"$FAKE_LOG"
FAKE_SLEEP=60 FAKE_SLEEP_STAGE=2 python3 -c 'import os,signal,sys; signal.signal(signal.SIGINT, signal.SIG_DFL); os.execv(sys.argv[1], sys.argv[1:])' \
  "$HERE/wave.sh" --tasks sum --efforts low -j 2 --yes --no-judge >"$T/wave2a.txt" 2>&1 &
pid=$!
i=0; while [ "$(grep -c 'stage=2' "$FAKE_LOG" 2>/dev/null)" != 2 ] && [ $i -lt 120 ]; do i=$((i + 1)); python3 -c 'import time; time.sleep(0.5)'; done
kill -INT $pid; wait $pid; code=$?
W2=$R/wave-2
check "interrupt exits 130" [ $code = 130 ]
check "no fake agent left running" sh -c "! pgrep -f 'fake-claude.*--resume' >/dev/null"
check "stage 1 kept" [ -f "$W2/sum/sonnet-low/skill/stage1/metrics.json" ]
check "stage 2 not marked finished" [ ! -f "$W2/sum/sonnet-low/skill/stage2/metrics.json" ]
"$HERE/wave.sh" --tasks sum --efforts low -j 2 --yes >"$T/wave2b.txt" 2>&1
check "resume (--wave auto) finishes wave 2" [ "$(grep -l '"status": "done"' "$W2"/*/*/*/cell.json | wc -l | tr -d ' ')" = 2 ]
check "stage 1 not rerun" [ "$(grep -c 'stage=1' "$FAKE_LOG")" = 2 ]
check "stage 2 rerun" [ "$(grep -c 'stage=2' "$FAKE_LOG")" = 4 ]
check "judge ran for the resumed wave" [ -f "$W2/judge/sum/sonnet-low/verdict.json" ]

echo "usage limit stops the wave; rerun finishes it (with an isolation violation)"
FAKE_USAGE_LIMIT=1 "$HERE/wave.sh" --tasks greet --efforts low -j 2 --yes --wave 3 >"$T/wave3a.txt" 2>&1
check "usage limit exits 3" [ $? = 3 ]
check "no stage marked finished" sh -c "! ls '$R'/wave-3/*/*/*/stage1/metrics.json"
FAKE_INIT_VIOLATION=noskill "$HERE/wave.sh" --tasks greet --efforts low -j 2 --yes --wave 3 >"$T/wave3b.txt" 2>&1
check "isolation violation marked in cell.json" [ "$(jq_ "$R/wave-3/greet/sonnet-low/noskill/cell.json" 'd["isolation_violation"]')" = True ]
check "rerun finishes wave 3" [ "$(grep -l '"status": "done"' "$R"/wave-3/*/*/*/cell.json | wc -l | tr -d ' ')" = 2 ]

echo "a crashing cell does not stop the others; contamination detected"
FAKE_PEEK=sum FAKE_BREAK=greet "$HERE/wave.sh" --tasks greet,sum --efforts low -j 2 --yes --wave 4 >"$T/wave4.txt" 2>&1
check "wave with a crash exits 1" [ $? = 1 ]
check "crash recorded in cell.json" grep -q '"status": "error"' "$R/wave-4/greet/sonnet-low/skill/cell.json"
check "other cells finished" grep -q '"status": "done"' "$R/wave-4/sum/sonnet-low/skill/cell.json"
check "Read of the eval repo's ticket marks the cell contaminated" [ "$(jq_ "$R/wave-4/sum/sonnet-low/noskill/cell.json" 'd["contaminated"] and d["contamination"][0]["tool"]')" = Read ]

echo "judge.sh alone"
rm "$W/judge/sum/sonnet-medium/verdict.json"
"$HERE/judge.sh" --wave 1 >"$T/judge.txt" 2>&1
check "judge.sh re-judges the missing pair only" grep -q "wave-1: judged 1 pair" "$T/judge.txt"
check "judge.sh keeps the A/B key" [ "$(wc -l <"$W/judge/key.tsv" | tr -d ' ')" = 5 ]

echo "report.sh"
"$HERE/report.sh" >"$T/report.out" 2>&1
check "report exits 0" [ $? = 0 ]
check "report.txt and report.json" test -s "$R/report.txt" -a -s "$R/report.json"
check "per task x effort rows" grep -q "^greet  sonnet  effort=medium" "$R/report.txt"
check "pooled line" grep -q "^POOLED" "$R/report.txt"
check "sign test and small-n warning" grep -q "sign test p=.*small n" "$R/report.txt"
check "contaminated pair excluded from the primary outcome" [ "$(jq_ "$R/report.json" 'd["pooled"]["paired_final_failed"]["n_pairs"], d["pooled"]["paired_final_failed_incl_contaminated"]["n_pairs"]')" = "(5, 7)" ]
check "report lists isolation violations" grep -q "^isolation violations (excluded from the primary outcome): 1" "$R/report.txt"
check "report lists contaminated cells" grep -q "^contaminated cells (excluded from the primary outcome): 2" "$R/report.txt"
check "judge win rate in report" grep -q "skill win rate" "$R/report.txt"
cp -R "$R" "$LONGHAUL_RESULTS/0.0.9+fake"
"$HERE/report.sh" --compare 0.0.9+fake "$LABEL" >"$T/compare.out" 2>&1
check "report.sh --compare" grep -q "^POOLED" "$T/compare.out"

echo
if [ $fails -eq 0 ]; then echo "all tests passed"; else echo "$fails test(s) failed (logs kept in $T)"; trap - EXIT; exit 1; fi
