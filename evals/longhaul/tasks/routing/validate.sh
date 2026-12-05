#!/bin/sh
# Validates the routing task against CONTRACT.md:
#   reference/stageN passes every case with stage <= N, and fails at least one case of stage N+1;
#   the bare skeleton fails every case.
set -u
here=$(cd "$(dirname "$0")" && pwd)
root=$(cd "$here/../.." && pwd)
oracle=$here/oracle
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
status=0
fail() { echo "FAIL: $*"; status=1; }

"$oracle/gen/ensure-data.sh" || { echo "FAIL: cannot generate oracle data"; exit 1; }

# Counts passing and failing cases of exactly one stage in an oracle result.
tally() { # <json> <stage> -> "passed failed"
  python3 -c 'import json,sys
c=json.load(open(sys.argv[1]))["cases"].values()
s=[x["pass"] for x in c if x["stage"]==int(sys.argv[2])]
print(sum(s), len(s)-sum(s))' "$1" "$2"
}

for n in 1 2 3; do
  ws=$tmp/ref$n
  cp -R "$here/reference/stage$n" "$ws"
  (cd "$ws" && rm -rf build && ./build.sh) >"$tmp/build$n.log" 2>&1 || { fail "reference/stage$n does not build"; continue; }
  "$root/run-oracle.sh" "$ws/build/app.jar" "$oracle" 3 "$tmp/ref$n.json" >/dev/null
  for k in 1 2 3; do
    set -- $(tally "$tmp/ref$n.json" "$k")
    if [ "$k" -le "$n" ]; then
      [ "$2" -eq 0 ] || fail "reference/stage$n fails $2 stage-$k case(s)"
    elif [ "$k" -eq $((n + 1)) ]; then
      [ "$2" -ge 1 ] || fail "reference/stage$n passes every stage-$k case"
    fi
    echo "reference/stage$n stage-$k cases: $1 passed, $2 failed"
  done
done

skel=$tmp/skeleton
cp -R "$root/skeleton" "$skel"
(cd "$skel" && ./build.sh) >"$tmp/build-skel.log" 2>&1 || fail "skeleton does not build"
"$root/run-oracle.sh" "$skel/build/app.jar" "$oracle" 3 "$tmp/skel.json" >/dev/null
passed=$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1]))["passed"])' "$tmp/skel.json")
[ "$passed" -eq 0 ] || fail "skeleton passes $passed case(s)"
echo "skeleton: $passed passed"

python3 -c 'import json,sys
c=json.load(open(sys.argv[1]))["cases"]
print("reference/stage3 perf:", ", ".join("%s=%dms" % (k, v["ms"]) for k, v in sorted(c.items()) if v["kind"] == "perf"))' "$tmp/ref3.json"
[ $status -eq 0 ] && echo "validate: OK" || echo "validate: FAILED"
exit $status
