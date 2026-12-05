#!/usr/bin/env python3
"""Aggregates every wave of one version label into report.txt and report.json, or compares two labels.
Called by ../report.sh; see ../README.md."""
import argparse
import json
import math
import statistics
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from common import ARMS, ROOT, matrix_defaults, read_json, results_root, version_info, write_json  # noqa: E402

STRUCT_METRICS = ("cognitive", "cyclomatic", "nesting", "exits", "length", "params")


# ---------------------------------------------------------------- statistics

def median(xs):
    xs = [x for x in xs if x is not None]
    return statistics.median(xs) if xs else None


def mean(xs):
    xs = [x for x in xs if x is not None]
    return sum(xs) / len(xs) if xs else None


def sign_test(diffs):
    """Two-sided exact sign test on paired differences (zeros dropped). Returns (p, n_nonzero, n_pos, n_neg)."""
    pos = sum(1 for d in diffs if d > 0)
    neg = sum(1 for d in diffs if d < 0)
    n = pos + neg
    if n == 0:
        return None, 0, 0, 0
    k = min(pos, neg)
    p = min(1.0, 2 * sum(math.comb(n, i) for i in range(k + 1)) / 2 ** n)
    return round(p, 4), n, pos, neg


def min_p(n):
    return min(1.0, 2 / 2 ** n) if n else None


# ---------------------------------------------------------------- loading

def structural(check_all_path):
    """Per-cell summary of check-all.json: method count, flagged rows, and per-metric median and max."""
    rows = read_json(check_all_path)
    if not isinstance(rows, list):
        return None
    by_metric = {m: [] for m in STRUCT_METRICS}
    methods, flagged = set(), 0
    for r in rows:
        if r.get("kind") != "flag":
            continue
        methods.add((r.get("file"), r.get("method"), r.get("line")))
        if r.get("flagged"):
            flagged += 1
        if r.get("metric") in by_metric and isinstance(r.get("after"), (int, float)):
            by_metric[r["metric"]].append(r["after"])
    out = {"methods": len(methods), "flagged": flagged}
    for m, xs in by_metric.items():
        out[f"{m}_median"] = median(xs)
        out[f"{m}_max"] = max(xs) if xs else None
    return out


def load(label):
    """Rows: one per finished-or-not cell, with its wave, plus judge verdicts mapped to arms."""
    base = results_root() / label
    cells, verdicts = [], []
    for wave_dir in sorted(base.glob("wave-*"), key=lambda p: int(p.name.split("-")[1])):
        wave = int(wave_dir.name.split("-")[1])
        for cj in sorted(wave_dir.glob("*/*/*/cell.json")):
            c = read_json(cj)
            if not c:
                continue
            c["wave"] = wave
            c["structural"] = structural(cj.parent / "final" / "check-all.json") if c.get("status") == "done" else None
            cells.append(c)
        key_path = wave_dir / "judge" / "key.tsv"
        if key_path.is_file():
            for line in key_path.read_text().splitlines()[1:]:
                t, me, a, b = line.split("\t")
                v = read_json(wave_dir / "judge" / t / me / "verdict.json") or {}
                pref = v.get("preference")
                if pref is None:
                    continue
                model, effort = me.rsplit("-", 1)
                winner = {"A": a, "B": b, "tie": "tie"}[pref]
                verdicts.append({"wave": wave, "task": t, "model": model, "effort": effort, "winner": winner,
                                 "confidence": v.get("confidence")})
    return base, cells, verdicts


# ---------------------------------------------------------------- aggregation

def arm_stats(cs):
    done = [c for c in cs if c.get("status") == "done"]
    stages = sum(len(c.get("stages_done") or []) for c in cs)
    seen = sum(c.get("flags_seen") or 0 for c in done)
    perf = {}
    for c in done:
        for case, ms in (c.get("perf") or {}).items():
            perf.setdefault(case, []).append(ms)
    struct = [c["structural"] for c in done if c.get("structural")]
    return {
        "cells": len(cs), "done": len(done),
        "errors": sum(1 for c in cs if c.get("status") == "error"),
        "final_failed_mean": mean([c.get("final_failed") for c in done if not excluded(c)]),
        "final_failed_mean_incl_contaminated": mean([c.get("final_failed") for c in done]),
        "contaminated": sum(1 for c in cs if excluded(c)),
        "final_failed_total": sum(c.get("final_failed") or 0 for c in done),
        "regressions_mean": mean([c.get("regressions") for c in done]),
        "regressions_total": sum(c.get("regressions") or 0 for c in done),
        "build_failures": sum(c.get("build_failures") or 0 for c in cs),
        "stages": stages,
        "timeouts": sum(c.get("timeouts") or 0 for c in cs),
        "budget_stops": sum(c.get("budget_stops") or 0 for c in cs),
        "perf_median_ms": {k: median(v) for k, v in sorted(perf.items())},
        "perf_failed": sum(len(c.get("perf_failed") or []) for c in done),
        "sm4_stage_share": round(sum(c.get("sm4_stages") or 0 for c in cs) / stages, 3) if stages else None,
        "check_runs_median": median([c.get("check_runs") for c in done]),
        "cm3_pooled": round(sum(c.get("flags_final") or 0 for c in done) / seen, 3) if seen else None,
        "flags_seen": seen,
        "cost_usd_median": median([c.get("cost_usd") for c in done]),
        "cost_usd_total": round(sum(c.get("cost_usd") or 0 for c in cs), 2),
        "turns_median": median([c.get("turns") for c in done]),
        "minutes_median": (lambda s: round(s / 60, 1) if s is not None else None)(median([c.get("seconds") for c in done])),
        "structural_median": {k: median([s.get(k) for s in struct])
                              for k in (["methods", "flagged"] + [f"{m}_{q}" for m in STRUCT_METRICS
                                                                  for q in ("median", "max")])},
    }


def excluded(c):
    return bool(c.get("contaminated") or c.get("isolation_violation"))


def paired(cs, include_contaminated=False):
    """Per (task, model, effort, wave) with both arms done: skill minus noskill final failures. A pair with a
    contaminated cell is dropped unless include_contaminated."""
    idx = {}
    for c in cs:
        if excluded(c) and not include_contaminated:
            continue
        if c.get("status") == "done" and c.get("final_failed") is not None:
            idx[(c["task"], c["model"], c["effort"], c["wave"], c["arm"])] = c
    diffs = []
    for (t, m, e, w, arm), c in sorted(idx.items()):
        other = idx.get((t, m, e, w, "noskill"))
        if arm == "skill" and other:
            if not include_contaminated and c.get("tools") and other.get("tools") and c["tools"] != other["tools"]:
                continue  # the arms did not get the same built-in tools
            diffs.append(c["final_failed"] - other["final_failed"])
    p, n, pos, neg = sign_test(diffs)
    return {"n_pairs": len(diffs), "diffs": diffs, "mean_diff": mean(diffs), "median_diff": median(diffs),
            "skill_better": neg, "skill_worse": pos, "ties": len(diffs) - n, "sign_p": p}


def judge_stats(vs):
    w = {"skill": 0, "noskill": 0, "tie": 0}
    for v in vs:
        w[v["winner"]] = w.get(v["winner"], 0) + 1
    decided = w["skill"] + w["noskill"]
    return {**w, "n": sum(w.values()), "skill_win_rate": round(w["skill"] / decided, 3) if decided else None}


def aggregate(cells, verdicts):
    groups = sorted({(c["task"], c["model"], c["effort"]) for c in cells})

    def block(cs, vs):
        return {"arms": {arm: arm_stats([c for c in cs if c["arm"] == arm]) for arm in ARMS},
                "paired_final_failed": paired(cs),
                "paired_final_failed_incl_contaminated": paired(cs, include_contaminated=True), "judge": judge_stats(vs),
                "waves": sorted({c["wave"] for c in cs})}

    out = {"groups": [], "pooled": block(cells, verdicts),
           "contaminated_cells": [{"wave": c["wave"], "cell": f"{c['task']}/{c['model']}-{c['effort']}/{c['arm']}",
                                   "evidence": c.get("contamination") or []} for c in cells if c.get("contaminated")],
           "isolation_violations": [{"wave": c["wave"], "cell": f"{c['task']}/{c['model']}-{c['effort']}/{c['arm']}",
                                     "evidence": c.get("isolation_evidence") or []}
                                    for c in cells if c.get("isolation_violation")]}
    for g in groups:
        cs = [c for c in cells if (c["task"], c["model"], c["effort"]) == g]
        vs = [v for v in verdicts if (v["task"], v["model"], v["effort"]) == g]
        out["groups"].append({"task": g[0], "model": g[1], "effort": g[2], **block(cs, vs)})
    return out


# ---------------------------------------------------------------- text

def f(v, nd=1):
    if v is None:
        return "-"
    if isinstance(v, float):
        return f"{v:.{nd}f}" if not v.is_integer() or nd == 0 else f"{v:.{nd}f}"
    return str(v)


def p_text(pd):
    if not pd["n_pairs"]:
        return "no complete pairs"
    nn = pd["skill_better"] + pd["skill_worse"]
    s = (f"paired skill-noskill: mean {f(pd['mean_diff'], 2)}, median {f(pd['median_diff'])} over n={pd['n_pairs']} "
         f"wave pairs (skill fewer {pd['skill_better']}, more {pd['skill_worse']}, equal {pd['ties']}); "
         f"sign test p={f(pd['sign_p'], 3)}")
    if nn < 6:
        s += f"  [small n: with {nn} non-tied pairs the smallest possible p is {f(min_p(nn), 3)}]"
    return s


def render_block(title, b):
    a = {arm: b["arms"][arm] for arm in ARMS}
    rows = [
        ("cells done / run", lambda s: f"{s['done']}/{s['cells']}" + (f" ({s['errors']} crashed)" if s["errors"] else "")),
        ("final oracle failures, mean", lambda s: f(s["final_failed_mean"], 2)),
        ("  incl. excluded cells", lambda s: f"{f(s['final_failed_mean_incl_contaminated'], 2)} ({s['contaminated']})"),
        ("regressions, mean per cell", lambda s: f(s["regressions_mean"], 2)),
        ("build failures (stages)", lambda s: f"{s['build_failures']}/{s['stages']}"),
        ("timeouts / budget stops", lambda s: f"{s['timeouts']} / {s['budget_stops']}"),
        ("SM-4 (stages with a check)", lambda s: f(s["sm4_stage_share"], 2)),
        ("CM-3 pooled (flags seen)", lambda s: f"{f(s['cm3_pooled'], 2)} ({s['flags_seen']})"),
        ("cost USD, median per cell", lambda s: f(s["cost_usd_median"], 2)),
        ("turns, median per cell", lambda s: f(s["turns_median"], 0)),
        ("minutes, median per cell", lambda s: f(s["minutes_median"])),
        ("methods / flagged, median", lambda s: f"{f(s['structural_median']['methods'], 0)} / "
                                                 f"{f(s['structural_median']['flagged'], 0)}"),
    ]
    for m in ("cognitive", "cyclomatic", "nesting", "length"):
        rows.append((f"{m} median / max, median", lambda s, m=m: f"{f(s['structural_median'][m + '_median'])} / "
                                                                f"{f(s['structural_median'][m + '_max'])}"))
    perf_cases = sorted(set(a["skill"]["perf_median_ms"]) | set(a["noskill"]["perf_median_ms"]))
    for pc in perf_cases:
        rows.append((f"perf {pc} median ms", lambda s, pc=pc: f(s["perf_median_ms"].get(pc), 0)))
    w = max(len(r[0]) for r in rows)
    lines = [title, f"  {'':<{w}}  {'skill':>14}  {'noskill':>14}"]
    for name, fn in rows:
        lines.append(f"  {name:<{w}}  {fn(a['skill']):>14}  {fn(a['noskill']):>14}")
    lines.append("  " + p_text(b["paired_final_failed"]))
    if b["paired_final_failed_incl_contaminated"]["n_pairs"] != b["paired_final_failed"]["n_pairs"]:
        lines.append("  incl. excluded cells: " + p_text(b["paired_final_failed_incl_contaminated"]))
    j = b["judge"]
    if j["n"]:
        lines.append(f"  judge: skill {j['skill']}, noskill {j['noskill']}, tie {j['tie']} "
                     f"(skill win rate {f(j['skill_win_rate'], 2)} of decided, n={j['n']})")
    else:
        lines.append("  judge: no verdicts")
    return "\n".join(lines)


def render(label, agg):
    waves = agg["pooled"]["waves"]
    out = [f"long-haul report: {label}", f"waves: {', '.join(map(str, waves)) or 'none'} (n={len(waves)})",
           "Primary outcome: oracle failures after stage 3, lower is better; paired within (task, model, effort, wave).",
           "Negative skill-noskill differences favour the skill arm.", ""]
    if len(waves) < 6:
        out += [f"NOTE: {len(waves)} wave(s). Per-row sign tests need at least 6 non-tied pairs to reach p<0.05;",
                "treat every per-row number here as descriptive, not as evidence.", ""]
    bad = agg.get("contaminated_cells") or []
    out.append(f"contaminated cells (excluded from the primary outcome): {len(bad)}")
    for c in bad:
        out.append(f"  wave-{c['wave']} {c['cell']}: " + "; ".join(f"stage {e['stage']} {e['tool']} {e['what']}"
                                                                for e in c["evidence"][:3]))
    iv = agg.get("isolation_violations") or []
    out.append(f"isolation violations (excluded from the primary outcome): {len(iv)}")
    for c in iv:
        out.append(f"  wave-{c['wave']} {c['cell']}: " + "; ".join(c["evidence"][:3]))
    out.append("Pairs whose arms saw different built-in tools are excluded too.")
    out.append("")
    for g in agg["groups"]:
        out.append(render_block(f"{g['task']}  {g['model']}  effort={g['effort']}", g))
        out.append("")
    out.append(render_block("POOLED (all tasks, models, efforts)", agg["pooled"]))
    out.append("")
    return "\n".join(out)


def compare(la, lb):
    aggs = {}
    for lbl in (la, lb):
        _, cells, verdicts = load(lbl)
        if not cells:
            raise SystemExit(f"no cells under {results_root() / lbl}")
        aggs[lbl] = aggregate(cells, verdicts)

    def key(g):
        return (g["task"], g["model"], g["effort"])

    ga = {key(g): g for g in aggs[la]["groups"]}
    gb = {key(g): g for g in aggs[lb]["groups"]}
    rows, data = [], []
    hdr = (f"{'task/model/effort':<28} {'A skill':>8} {'A noskl':>8} {'A diff':>7} {'A n':>4}   "
           f"{'B skill':>8} {'B noskl':>8} {'B diff':>7} {'B n':>4}   {'B-A diff':>8}")
    for k in sorted(set(ga) | set(gb)) + [("POOLED", "", "")]:
        ba = aggs[la]["pooled"] if k[0] == "POOLED" else ga.get(k)
        bb = aggs[lb]["pooled"] if k[0] == "POOLED" else gb.get(k)

        def cols(b):
            if not b:
                return None, None, None, 0
            pd = b["paired_final_failed"]
            return (b["arms"]["skill"]["final_failed_mean"], b["arms"]["noskill"]["final_failed_mean"],
                    pd["mean_diff"], pd["n_pairs"])
        ca, cb = cols(ba), cols(bb)
        delta = cb[2] - ca[2] if ca[2] is not None and cb[2] is not None else None
        name = "/".join(x for x in k if x)
        rows.append(f"{name:<28} {f(ca[0], 2):>8} {f(ca[1], 2):>8} {f(ca[2], 2):>7} {ca[3]:>4}   "
                    f"{f(cb[0], 2):>8} {f(cb[1], 2):>8} {f(cb[2], 2):>7} {cb[3]:>4}   {f(delta, 2):>8}")
        data.append({"group": name, "a": dict(zip(("skill", "noskill", "diff", "n"), ca)),
                     "b": dict(zip(("skill", "noskill", "diff", "n"), cb)), "delta_diff": delta})
    text = "\n".join([f"compare A={la}  B={lb}",
                      "Final oracle failures, mean per cell; diff = paired skill-noskill (negative favours skill).",
                      "B-A diff < 0: version B's skill arm gains more over no-skill than version A's does.",
                      "Each version's no-skill arm is its own control; the delta is descriptive, no test is run.",
                      "", hdr] + rows) + "\n"
    return text, {"a": la, "b": lb, "rows": data, "a_report": aggs[la], "b_report": aggs[lb]}


def main(argv=None):
    d = matrix_defaults()
    p = argparse.ArgumentParser(prog="report.sh", description="Aggregate long-haul waves.")
    p.add_argument("--label", help="version label (default: the current plugin's)")
    p.add_argument("--plugin", default=d.get("PLUGIN_DIR") or str(ROOT / "plugin"))
    p.add_argument("--config", default=d.get("CONFIG") or None)
    p.add_argument("--compare", nargs=2, metavar=("LABEL_A", "LABEL_B"))
    p.add_argument("--list", action="store_true", help="list version labels with results")
    a = p.parse_args(argv)
    if a.list:
        for lbl in sorted(results_root().glob("*/version.json")):
            print(lbl.parent.name, len(list(lbl.parent.glob("wave-*"))), "wave(s)")
        return 0
    if a.compare:
        text, data = compare(*a.compare)
        out = results_root() / f"compare-{a.compare[0]}-vs-{a.compare[1]}"
        out.mkdir(parents=True, exist_ok=True)
        (out / "report.txt").write_text(text)
        write_json(out / "report.json", data)
        print(text, end="")
        print(f"written: {out}/report.{{txt,json}}")
        return 0
    label = a.label or version_info(a.plugin, a.config)[0]
    base, cells, verdicts = load(label)
    if not cells:
        print(f"no cells under {base}", file=sys.stderr)
        return 1
    agg = aggregate(cells, verdicts)
    agg["label"] = label
    agg["version"] = read_json(base / "version.json")
    text = render(label, agg)
    (base / "report.txt").write_text(text)
    write_json(base / "report.json", agg)
    print(text, end="")
    print(f"written: {base}/report.{{txt,json}}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
