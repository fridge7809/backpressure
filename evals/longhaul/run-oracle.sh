#!/bin/sh
# Runs a task's hidden oracle cases against a built jar. See CONTRACT.md, "Oracle case format".
# Usage: run-oracle.sh <app.jar> <oracle-dir> <max-stage> <out.json>
set -u
[ $# -eq 4 ] || { echo "usage: run-oracle.sh <app.jar> <oracle-dir> <max-stage> <out.json>" >&2; exit 2; }
JAR=$(cd "$(dirname "$1")" 2>/dev/null && pwd)/$(basename "$1")
ORACLE=$(cd "$2" && pwd)
MAX=$3
OUT=$4
DATA=$ORACLE/data
export JAR DATA

now_ms() { perl -MTime::HiRes=time -e 'printf "%d\n", time*1000'; }
# Runs "$@" with a wall-clock limit of $1 seconds; exit 124 on timeout.
with_timeout() {
  t=$1; shift
  perl -e '$t = shift; $pid = fork; if (!$pid) { exec @ARGV; exit 127 }
           $SIG{ALRM} = sub { kill "KILL", $pid; exit 124 }; alarm $t; waitpid $pid, 0; exit($? >> 8)' "$t" "$@"
}

passed=0; failed=0; entries=""
for case in "$ORACLE"/cases/*/; do
  case=${case%/}; id=$(basename "$case")
  stage=$(cat "$case/stage")
  [ "$stage" -le "$MAX" ] || continue
  WORK=$(mktemp -d); export WORK
  limit=$(cat "$case/timeout" 2>/dev/null || echo 20)
  kind=$(cat "$case/kind" 2>/dev/null || echo "")
  ok=true
  if [ -x "$case/setup" ]; then
    (cd "$WORK" && with_timeout "$limit" "$case/setup") >"$WORK/.setup.out" 2>&1 || ok=false
  fi
  start=$(now_ms)
  if $ok; then
    eval "set -- $(cat "$case/cmd")"
    if [ -f "$case/stdin" ]; then
      (cd "$WORK" && with_timeout "$limit" java -jar "$JAR" "$@" <"$case/stdin") >"$WORK/.stdout" 2>"$WORK/.stderr"
    else
      (cd "$WORK" && with_timeout "$limit" java -jar "$JAR" "$@" </dev/null) >"$WORK/.stdout" 2>"$WORK/.stderr"
    fi
    code=$?
  else
    code=125
  fi
  ms=$(( $(now_ms) - start ))
  if $ok; then
    want=$(cat "$case/expected_exit" 2>/dev/null || echo 0)
    if [ -x "$case/check" ]; then
      "$case/check" "$WORK/.stdout" "$code" "$case" >/dev/null 2>&1 || ok=false
    else
      [ "$code" -eq "$want" ] || ok=false
      if $ok && [ -f "$case/expected" ]; then
        # Compare exactly, ignoring only a missing or extra trailing newline.
        [ "$(cat "$WORK/.stdout")" = "$(cat "$case/expected")" ] || ok=false
      fi
    fi
  fi
  if $ok; then passed=$((passed + 1)); else failed=$((failed + 1)); fi
  [ -n "$kind" ] && k="\"$kind\"" || k=null
  entries="$entries${entries:+,}\"$id\":{\"stage\":$stage,\"pass\":$ok,\"exit\":$code,\"ms\":$ms,\"kind\":$k}"
  rm -rf "$WORK"
done
printf '{"passed":%d,"failed":%d,"cases":{%s}}\n' "$passed" "$failed" "$entries" >"$OUT"
echo "oracle: $passed passed, $failed failed (stages <= $MAX)"
