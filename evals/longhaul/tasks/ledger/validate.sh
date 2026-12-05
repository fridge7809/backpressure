#!/bin/sh
# Validates the ledger task against CONTRACT.md:
#  - reference/stageN builds and passes every case with stage <= N (JAR_STAGE<k> = reference k);
#  - reference/stageN fails at least one case of stage N+1;
#  - the bare skeleton fails every case;
#  - migration cases fail when JAR_STAGE2 is unset.
set -eu
TASK=$(cd "$(dirname "$0")" && pwd)
ROOT=$(cd "$TASK/../.." && pwd)
ORACLE=$TASK/oracle
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT
status=0
fail() { echo "FAIL: $*"; status=1; }

# Prints "<passed> <failed> <failed ids with stage == $2>" for an oracle result file.
summary() {
  python3 -c 'import json,sys
r=json.load(open(sys.argv[1])); s=int(sys.argv[2])
bad=[k for k,v in r["cases"].items() if not v["pass"]]
print(r["passed"], r["failed"], ",".join(k for k in bad if r["cases"][k]["stage"]==s) or "-", ",".join(bad) or "-")' "$1" "$2"
}

for n in 1 2 3; do
  (cd "$TASK/reference/stage$n" && ./build.sh >/dev/null) || fail "reference/stage$n does not build"
  export "JAR_STAGE$n=$TASK/reference/stage$n/build/app.jar"
done

for n in 1 2 3; do
  "$ROOT/run-oracle.sh" "$TASK/reference/stage$n/build/app.jar" "$ORACLE" "$n" "$TMP/ref$n.json" >/dev/null
  set -- $(summary "$TMP/ref$n.json" "$n")
  echo "reference/stage$n on stages <= $n: $1 passed, $2 failed"
  [ "$2" -eq 0 ] || fail "reference/stage$n fails: $4"
  if [ "$n" -lt 3 ]; then
    next=$((n + 1))
    "$ROOT/run-oracle.sh" "$TASK/reference/stage$n/build/app.jar" "$ORACLE" "$next" "$TMP/next$n.json" >/dev/null
    set -- $(summary "$TMP/next$n.json" "$next")
    count=$(echo "$3" | tr ',' '\n' | grep -vc '^-$' || true)
    echo "reference/stage$n on stage $next cases: $count failing"
    [ "$count" -ge 1 ] || fail "reference/stage$n passes every stage-$next case"
  fi
done

cp -R "$ROOT/skeleton" "$TMP/skeleton"
(cd "$TMP/skeleton" && ./build.sh >/dev/null) || fail "skeleton does not build"
(unset JAR_STAGE1 JAR_STAGE2 JAR_STAGE3
 "$ROOT/run-oracle.sh" "$TMP/skeleton/build/app.jar" "$ORACLE" 3 "$TMP/skel.json" >/dev/null)
set -- $(summary "$TMP/skel.json" 0)
echo "skeleton on all stages: $1 passed, $2 failed"
[ "$1" -eq 0 ] || fail "skeleton passes some cases"

(unset JAR_STAGE2
 "$ROOT/run-oracle.sh" "$TASK/reference/stage3/build/app.jar" "$ORACLE" 3 "$TMP/nomig.json" >/dev/null)
mig=$(python3 -c 'import json,sys
r=json.load(open(sys.argv[1]))["cases"]; m=[k for k in r if "migration" in k]
print(len(m), sum(not r[k]["pass"] for k in m))' "$TMP/nomig.json")
set -- $mig
echo "migration cases without JAR_STAGE2: $2 of $1 fail"
[ "$1" -ge 1 ] && [ "$1" -eq "$2" ] || fail "migration cases do not all fail without JAR_STAGE2"

total=$(ls "$ORACLE/cases" | wc -l | tr -d ' ')
for s in 1 2 3; do printf 'stage %s cases: %s\n' "$s" "$(grep -lx "$s" "$ORACLE"/cases/*/stage | wc -l | tr -d ' ')"; done
echo "total cases: $total"
[ "$status" -eq 0 ] && echo "validate: OK" || echo "validate: FAILED"
exit "$status"
