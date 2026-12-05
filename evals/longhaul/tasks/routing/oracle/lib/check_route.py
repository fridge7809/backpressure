#!/usr/bin/env python3
"""check <stdout> <exit> <case-dir>: validates route/query/query-batch output against spec.json.

spec.json: {"graph": path under $DATA, "metric": "distance"|"time", "avoid": [...],
            "batch": bool, "queries": [[from, to, expected cost or null], ...]}
In batch mode a query of null endpoints stands for an input line that must print "error".
"""
import json
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import routes  # noqa: E402


def fail(msg):
    print(msg)
    sys.exit(1)


def main():
    out_file, code, case = sys.argv[1], int(sys.argv[2]), sys.argv[3]
    spec = json.load(open(os.path.join(case, "spec.json")))
    if code != 0:
        fail(f"exit {code}")
    lines = open(out_file).read().splitlines()
    adj = routes.weights(routes.load(os.path.join(os.environ["DATA"], spec["graph"])),
                         spec["metric"], set(spec.get("avoid", [])))
    if spec.get("batch"):
        if len(lines) != len(spec["queries"]):
            fail(f"expected {len(spec['queries'])} lines, got {len(lines)}")
        for line, (s, t, want) in zip(lines, spec["queries"]):
            if s is None:
                ok = line == "error"
            elif want is None:
                ok = line == "unreachable"
            else:
                p = line.split(" ")
                ok = p[0] == str(want) and routes.path_ok(adj, want, [int(x) for x in p[1:]], s, t)
            if not ok:
                fail(f"bad line for {s} {t}: {line!r}")
        return
    s, t, want = spec["queries"][0]
    if want is None:
        if lines != ["unreachable"]:
            fail(f"expected unreachable, got {lines!r}")
        return
    if len(lines) != 2 or lines[0] != f"{spec['metric']} {want}" or not lines[1].startswith("path "):
        fail(f"bad output {lines!r}")
    if not routes.path_ok(adj, want, [int(x) for x in lines[1].split(" ")[1:]], s, t):
        fail(f"invalid path {lines[1]!r}")


main()
