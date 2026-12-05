#!/bin/sh
# Validates the sheet task (CONTRACT.md, "Validation every task must pass"):
#   reference/stageN passes every case with stage <= N, and fails at least one stage N+1 case;
#   the bare skeleton fails every case.
set -u
HERE=$(cd "$(dirname "$0")" && pwd)
ROOT=$(cd "$HERE/../.." && pwd)
ORACLE=$HERE/oracle
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT
status=0
fail() { echo "FAIL: $*"; status=1; }

build() { # <source-dir> <name>: builds a copy, prints the jar path
  cp -R "$1" "$TMP/$2"
  (cd "$TMP/$2" && ./build.sh) >"$TMP/$2.build.log" 2>&1 || { fail "$2 does not build"; cat "$TMP/$2.build.log"; return 1; }
  echo "$TMP/$2/build/app.jar"
}

# Fields of the run-oracle.sh JSON: prints "<id> <stage> <pass>" per case.
cases() { python3 -c 'import json,sys
for k,v in json.load(open(sys.argv[1]))["cases"].items(): print(k, v["stage"], str(v["pass"]).lower(), v["ms"], v["kind"] or "")' "$1"; }

for n in 1 2 3; do
  jar=$(build "$HERE/reference/stage$n" "stage$n") || continue
  max=$((n < 3 ? n + 1 : 3))
  "$ROOT/run-oracle.sh" "$jar" "$ORACLE" "$max" "$TMP/ref$n.json" >/dev/null
  bad=$(cases "$TMP/ref$n.json" | awk -v n="$n" '$2 <= n && $3 != "true" {print $1}')
  [ -z "$bad" ] || fail "reference/stage$n fails stage<=$n cases: $(echo $bad)"
  total=$(cases "$TMP/ref$n.json" | awk -v n="$n" '$2 <= n' | wc -l | tr -d ' ')
  echo "reference/stage$n: passes $((total - $(echo "$bad" | grep -c .)))/$total cases with stage <= $n"
  cases "$TMP/ref$n.json" | awk -v n="$n" '$2 <= n && $5 == "perf" {printf "  perf %s: %d ms\n", $1, $4}'
  if [ "$n" -lt 3 ]; then
    newfail=$(cases "$TMP/ref$n.json" | awk -v m="$max" '$2 == m && $3 != "true"' | wc -l | tr -d ' ')
    [ "$newfail" -ge 1 ] || fail "reference/stage$n passes every stage $max case"
    echo "reference/stage$n: fails $newfail stage $max cases"
  fi
done

jar=$(build "$ROOT/skeleton" skeleton) && {
  "$ROOT/run-oracle.sh" "$jar" "$ORACLE" 3 "$TMP/skel.json" >/dev/null
  passed=$(cases "$TMP/skel.json" | awk '$3 == "true"' | wc -l | tr -d ' ')
  [ "$passed" -eq 0 ] || fail "skeleton passes $passed cases"
  echo "skeleton: passes $passed of $(cases "$TMP/skel.json" | wc -l | tr -d ' ') cases"
}

[ "$status" -eq 0 ] && echo "validate: OK" || echo "validate: FAILED"
exit "$status"
