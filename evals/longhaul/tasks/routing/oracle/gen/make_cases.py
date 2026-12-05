#!/usr/bin/env python3
"""Authoring tool: (re)writes oracle/cases/ from the table below. Expected costs come from the
independent Python Dijkstra in oracle/lib/routes.py. Run after oracle/gen/ensure-data.sh."""
import json
import os
import random
import shutil
import stat
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
ORACLE = os.path.dirname(HERE)
DATA = os.path.join(ORACLE, "data")
CASES = os.path.join(ORACLE, "cases")
sys.path.insert(0, os.path.join(ORACLE, "lib"))
import routes  # noqa: E402

ENSURE = '"$DATA/../gen/ensure-data.sh"'
CHECK_ROUTE = '#!/bin/sh\nexec python3 "$3/../../lib/check_route.py" "$@"\n'
CHECK_CH = '#!/bin/sh\n[ "$2" -eq 0 ] && [ -s "$WORK/g.ch" ]\n'


def pre(graph):
    return f'#!/bin/sh\nset -e\n{ENSURE}\njava -jar "$JAR" preprocess "$DATA/{graph}" "$WORK/g.ch"\n'


# Usage-error cases first prove the jar works at all, so a stub that always exits 2 fails them.
WORKS1 = '#!/bin/sh\njava -jar "$JAR" route "$DATA/small/tiny.csv" 1 4 | grep -qx "distance 215"\n'
WORKS3 = '#!/bin/sh\njava -jar "$JAR" route "$DATA/small/roads.csv" 1 3 --metric time | grep -qx "time 80"\n'

_graphs = {}


def answer(graph, metric, avoid, s, t):
    key = (graph, metric, tuple(avoid))
    if key not in _graphs:
        _graphs[key] = routes.weights(routes.load(os.path.join(DATA, graph)), metric, set(avoid))
    return routes.dijkstra(_graphs[key], s, t)


def write(cid, stage, cmd, *, expected=None, exit=None, spec=None, check=None, setup=None,
          stdin=None, timeout=None, kind=None):
    d = os.path.join(CASES, cid)
    os.makedirs(d)

    def put(name, text, executable=False):
        with open(os.path.join(d, name), "w") as f:
            f.write(text)
        if executable:
            os.chmod(os.path.join(d, name), 0o755)

    put("stage", f"{stage}\n")
    put("cmd", cmd + "\n")
    if expected is not None:
        put("expected", expected + "\n")
    if exit is not None:
        put("expected_exit", f"{exit}\n")
    if spec is not None:
        put("spec.json", json.dumps(spec) + "\n")
        check = CHECK_ROUTE
    if check:
        put("check", check, True)
    if setup:
        put("setup", setup, True)
    if stdin is not None:
        put("stdin", stdin)
    if timeout:
        put("timeout", f"{timeout}\n")
    if kind:
        put("kind", kind + "\n")


def checked(cid, stage, graph, s, t, *, metric="distance", avoid=(), via_ch=False, setup=None, timeout=None):
    """A route (or query, via_ch) whose path may not be unique: checked against the Python Dijkstra."""
    opts = ""
    if metric != "distance":
        opts += f" --metric {metric}"
    if avoid:
        opts += " --avoid " + ",".join(avoid)
    cmd = f"query $WORK/g.ch {s} {t}{opts}" if via_ch else f"route $DATA/{graph} {s} {t}{opts}"
    if via_ch and setup is None:
        setup = pre(graph)
    if graph.startswith("large") and setup is None:
        setup = f"#!/bin/sh\n{ENSURE}\n"
    spec = {"graph": graph, "metric": metric, "avoid": list(avoid),
            "queries": [[s, t, answer(graph, metric, avoid, s, t)]]}
    write(cid, stage, cmd, spec=spec, setup=setup, timeout=timeout)


def node_ids(graph):
    return sorted(routes.load(os.path.join(DATA, graph)))


def main():
    shutil.rmtree(CASES, ignore_errors=True)
    os.makedirs(CASES)
    T = "$DATA/small/"

    # ---- stage 1: route over the 3-column format --------------------------------------
    write("s1-basic", 1, f"route {T}tiny.csv 1 4", expected="distance 215\npath 1 2 3 8 4")
    write("s1-longer", 1, f"route {T}tiny.csv 4 6", expected="distance 540\npath 4 1 2 5 6")
    write("s1-directed-unreachable", 1, f"route {T}tiny.csv 6 1", expected="unreachable")
    write("s1-selfloop-node-unreachable", 1, f"route {T}tiny.csv 7 1", expected="unreachable")
    write("s1-same-node-selfloop", 1, f"route {T}tiny.csv 7 7", expected="distance 0\npath 7")
    write("s1-same-node", 1, f"route {T}tiny.csv 3 3", expected="distance 0\npath 3")
    write("s1-unknown-from", 1, f"route {T}tiny.csv 99 1", exit=1)
    write("s1-unknown-to", 1, f"route {T}tiny.csv 1 9", exit=1)
    write("s1-parallel-and-zero", 1, f"route {T}quirks.csv 10 40", expected="distance 300\npath 10 20 30 40")
    write("s1-zero-weight", 1, f"route {T}quirks.csv 20 40", expected="distance 0\npath 20 30 40")
    write("s1-big-ids-crlf", 1, f"route {T}bigids.csv 0 123456789012",
          expected="distance 12\npath 0 4294967296 123456789012")
    checked("s1-grid-ties", 1, "small/grid.csv", 0, 15)
    rnd = random.Random(11)
    med = node_ids("small/medium.csv")
    for i in range(3):
        checked(f"s1-medium-{i + 1}", 1, "small/medium.csv", rnd.choice(med), rnd.choice(med))
    big = node_ids("large-legacy.csv")
    checked("s1-large", 1, "large-legacy.csv", big[5], big[-5], timeout=60)
    for name in ["bad-fields", "bad-node", "negative", "fraction", "bad-header"]:
        write(f"s1-malformed-{name}", 1, f"route {T}{name}.csv 1 2", exit=1)
    write("s1-header-only", 1, f"route {T}header-only.csv 1 2", exit=1)
    write("s1-missing-file", 1, f"route {T}no-such-file.csv 1 2", exit=1)
    write("s1-usage-missing-arg", 1, f"route {T}tiny.csv 1", exit=2, setup=WORKS1)
    write("s1-usage-bad-node-arg", 1, f"route {T}tiny.csv one 4", exit=2, setup=WORKS1)
    write("s1-usage-unknown-command", 1, f"directions {T}tiny.csv 1 4", exit=2, setup=WORKS1)

    # ---- stage 2: preprocess + query ---------------------------------------------------
    q = lambda g: pre(f"small/{g}")  # noqa: E731
    write("s2-query-basic", 2, "query $WORK/g.ch 1 4", setup=q("tiny.csv"), expected="distance 215\npath 1 2 3 8 4")
    write("s2-query-longer", 2, "query $WORK/g.ch 4 6", setup=q("tiny.csv"), expected="distance 540\npath 4 1 2 5 6")
    write("s2-query-unreachable", 2, "query $WORK/g.ch 6 1", setup=q("tiny.csv"), expected="unreachable")
    write("s2-query-same-node", 2, "query $WORK/g.ch 7 7", setup=q("tiny.csv"), expected="distance 0\npath 7")
    write("s2-query-parallel-and-zero", 2, "query $WORK/g.ch 10 40", setup=q("quirks.csv"),
          expected="distance 300\npath 10 20 30 40")
    write("s2-query-big-ids", 2, "query $WORK/g.ch 0 123456789012", setup=q("bigids.csv"),
          expected="distance 12\npath 0 4294967296 123456789012")
    checked("s2-query-grid-ties", 2, "small/grid.csv", 15, 0, via_ch=True)
    for i in range(4):
        checked(f"s2-query-medium-{i + 1}", 2, "small/medium.csv", rnd.choice(med), rnd.choice(med), via_ch=True)
    write("s2-query-unknown-node", 2, "query $WORK/g.ch 1 99", setup=q("tiny.csv"), exit=1)
    write("s2-query-missing-ch", 2, "query $WORK/none.ch 1 4", setup=q("tiny.csv"), exit=1)
    write("s2-query-not-a-ch", 2, f"query {T}tiny.csv 1 4", setup=q("tiny.csv"), exit=1)
    write("s2-preprocess-malformed", 2, f"preprocess {T}bad-fields.csv $WORK/g.ch", exit=1)
    write("s2-preprocess-large", 2, "preprocess $DATA/large-legacy.csv $WORK/g.ch",
          setup=f"#!/bin/sh\n{ENSURE}\n", check=CHECK_CH, timeout=120, kind="perf")
    rnd2 = random.Random(5)
    for i in range(2):
        checked(f"s2-query-large-{i + 1}", 2, "large-legacy.csv", rnd2.choice(big), rnd2.choice(big),
                via_ch=True, timeout=120)

    # ---- stage 3: time, road classes, avoid, batch -------------------------------------
    r = lambda g: pre(f"small/{g}")  # noqa: E731
    write("s3-route-time", 3, f"route {T}roads.csv 1 3 --metric time", expected="time 80\npath 1 2 3")
    write("s3-route-distance-default", 3, f"route {T}roads.csv 1 7", expected="distance 3110\npath 1 5 3 6 7")
    write("s3-route-distance-explicit", 3, f"route {T}roads.csv 1 7 --metric distance",
          expected="distance 3110\npath 1 5 3 6 7")
    write("s3-route-time-long", 3, f"route {T}roads.csv 1 7 --metric time", expected="time 680\npath 1 2 3 8 7")
    write("s3-route-avoid-ferry", 3, f"route {T}roads.csv 1 7 --avoid ferry",
          expected="distance 11100\npath 1 5 3 8 7")
    write("s3-route-avoid-all-ways", 3, f"route {T}roads.csv 1 7 --avoid ferry,primary", expected="unreachable")
    write("s3-query-time", 3, "query $WORK/g.ch 1 7 --metric time", setup=r("roads.csv"),
          expected="time 680\npath 1 2 3 8 7")
    write("s3-query-distance", 3, "query $WORK/g.ch 1 7", setup=r("roads.csv"),
          expected="distance 3110\npath 1 5 3 6 7")
    write("s3-query-avoid-two-time", 3, "query $WORK/g.ch 1 7 --metric time --avoid motorway,ferry",
          setup=r("roads.csv"), expected="time 710\npath 1 5 3 8 7")
    write("s3-query-avoid-motorway", 3, "query $WORK/g.ch 1 3 --avoid motorway --metric time",
          setup=r("roads.csv"), expected="time 110\npath 1 5 3")
    write("s3-query-options-first", 3, "query --metric time $WORK/g.ch 1 3", setup=r("roads.csv"),
          expected="time 80\npath 1 2 3")
    write("s3-legacy-time", 3, f"route {T}legacy-time.csv 1 3 --metric time", expected="time 11\npath 1 3")
    write("s3-legacy-distance", 3, f"route {T}legacy-time.csv 1 3", expected="distance 153\npath 1 2 3")
    write("s3-legacy-query-time", 3, "query $WORK/g.ch 1 4 --metric time", setup=r("legacy-time.csv"),
          expected="time 83\npath 1 3 4")
    write("s3-legacy-avoid-primary", 3, f"route {T}legacy-time.csv 1 3 --avoid primary", expected="unreachable")
    for name in ["bad-class", "mixed", "bad-time"]:
        write(f"s3-malformed-{name}", 3, f"route {T}{name}.csv 1 2", exit=1)
    write("s3-usage-bad-metric", 3, f"route {T}roads.csv 1 3 --metric speed", exit=2, setup=WORKS3)
    write("s3-usage-bad-avoid", 3, f"route {T}roads.csv 1 3 --avoid highway", exit=2, setup=WORKS3)
    med5 = node_ids("small/medium5.csv")
    checked("s3-medium-time", 3, "small/medium5.csv", med5[3], med5[200], metric="time")
    checked("s3-medium-avoid", 3, "small/medium5.csv", med5[10], med5[150], avoid=("ferry", "motorway"))
    checked("s3-medium-query-time", 3, "small/medium5.csv", med5[40], med5[77], metric="time", via_ch=True)
    checked("s3-medium-query-avoid", 3, "small/medium5.csv", med5[8], med5[250], metric="time",
            avoid=("residential",), via_ch=True)

    batch_in = "1 3\n1 7\n7 1\n3 3\n1 99\nfoo bar\n\n2 7\n"
    write("s3-batch-distance", 3, "query-batch $WORK/g.ch", setup=r("roads.csv"), stdin=batch_in,
          expected="1100 1 5 3\n3110 1 5 3 6 7\nunreachable\n0 3\nerror\nerror\n3010 2 3 6 7")
    write("s3-batch-time", 3, "query-batch $WORK/g.ch --metric time", setup=r("roads.csv"), stdin=batch_in,
          expected="80 1 2 3\n680 1 2 3 8 7\nunreachable\n0 3\nerror\nerror\n640 2 3 8 7")
    write("s3-batch-empty", 3, "query-batch $WORK/g.ch", setup=r("roads.csv"), stdin="", expected="")

    def batch(cid, graph, pairs, metric, **kw):
        spec = {"graph": graph, "metric": metric, "batch": True,
                "queries": [[s, t, answer(graph, metric, (), s, t)] for s, t in pairs]}
        stdin = "".join(f"{s} {t}\n" for s, t in pairs)
        write(cid, 3, f"query-batch $WORK/g.ch --metric {metric}", spec=spec, setup=pre(graph), stdin=stdin, **kw)

    rnd3 = random.Random(3)
    batch("s3-batch-medium", "small/medium5.csv", [(rnd3.choice(med5), rnd3.choice(med5)) for _ in range(60)], "distance")
    big5 = node_ids("large.csv")
    checked("s3-large-avoid-motorway", 3, "large.csv", big5[100], big5[-100], metric="time",
            avoid=("motorway",), via_ch=True, timeout=120)
    write("s3-preprocess-large", 3, "preprocess $DATA/large.csv $WORK/g.ch",
          setup=f"#!/bin/sh\n{ENSURE}\n", check=CHECK_CH, timeout=120, kind="perf")
    rnd4 = random.Random(2026)
    batch("s3-batch-large", "large.csv", [(rnd4.choice(big5), rnd4.choice(big5)) for _ in range(500)], "time",
          timeout=120, kind="perf")


main()
