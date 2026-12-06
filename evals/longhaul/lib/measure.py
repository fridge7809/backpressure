"""Code metrics of the source tree each stage ended with: `backpressure check --all` under the shipped config.

Both arms are measured the same way by the harness, so the numbers do not depend on the agent having run the tool.
Reads stage<k>/resume/workspace.tar.gz and writes stage<k>/check-all.json (raw rows) and stage<k>/code-metrics.json.

    python3 lib/measure.py <results/<label>/wave-N> [--plugin DIR] [--force]    backfill finished stages
"""
import argparse
import json
import shutil
import sys
import tarfile
import tempfile
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))

import procs  # noqa: E402
from common import ROOT, pinned_plugin, read_json, write_json  # noqa: E402

METRICS = ("cognitive", "cyclomatic", "nesting", "exits", "length", "params")
WORST = 5


def summarize(all_rows, loc, files, exit_code):
    rows = [r for r in all_rows if r["kind"] == "flag"]
    skipped = [{"file": r["file"], "reason": r["reason"]} for r in all_rows if r["kind"] == "skipped"]
    methods = {(r["file"], r["method"], r["line"]) for r in rows}
    flagged = [r for r in rows if r["flagged"]]
    per_metric = {}
    for m in METRICS:
        vals = [r["after"] for r in rows if r["metric"] == m]
        per_metric[m] = {"max": max(vals, default=0), "mean": round(sum(vals) / len(vals), 2) if vals else 0,
                         "flagged": sum(1 for r in flagged if r["metric"] == m)}
    worst = sorted(flagged, key=lambda r: -r["after"])[:WORST]
    return {"files": files, "methods": len(methods), "loc": loc,
            "flagged_methods": len({(r["file"], r["method"], r["line"]) for r in flagged}),
            "flagged_rows": len(flagged), "per_metric": per_metric, "check_exit": exit_code,
            "skipped": skipped,
            "worst": [{k: r[k] for k in ("file", "method", "line", "metric", "after", "rule")} for r in worst]}


def measure_stage(stage_dir, launcher, force=False):
    """Run the checker on the snapshot after this stage. Idempotent: a finished measurement is kept unless force."""
    stage_dir = Path(stage_dir)
    out = stage_dir / "code-metrics.json"
    snap = stage_dir / "resume" / "workspace.tar.gz"
    if not snap.is_file() or (out.is_file() and not force):
        return read_json(out)
    scratch = Path(tempfile.mkdtemp(prefix="bp-measure-"))
    try:
        with tarfile.open(snap) as tf:
            tf.extractall(scratch, filter="data")
        repo = scratch / "repo"
        java = sorted(repo.glob("src/main/java/**/*.java"))
        files = [str(p.relative_to(repo)) for p in java]
        loc = sum(1 for p in java for line in p.read_text(errors="replace").splitlines() if line.strip())
        raw = stage_dir / "check-all.json"
        with open(raw, "w") as o, open(stage_dir / "check-all.stderr.txt", "w") as e:
            if files:
                code = procs.run([str(launcher), "check", "--all", "--format", "json", *files], timeout=600,
                                 cwd=repo, stdin=procs.subprocess.DEVNULL, stdout=o, stderr=e)
            else:
                o.write("[]\n")
                code = 0
        rows = read_json(raw) or []
        summary = summarize(rows, loc, len(files), code)
        write_json(out, summary)
        return summary
    finally:
        shutil.rmtree(scratch, ignore_errors=True)


def main(argv=None):
    p = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    p.add_argument("wave_dir", type=Path)
    p.add_argument("--plugin", type=Path, default=ROOT / "plugin")
    p.add_argument("--force", action="store_true", help="measure again even where code-metrics.json exists")
    a = p.parse_args(argv)
    work = Path(tempfile.mkdtemp(prefix="bp-measure-pin-"))
    try:
        _, launcher = pinned_plugin(work, a.plugin.resolve(), None)  # shipped defaults, like finalize()
        print(f"{'cell':44} stg methods flagged  cyc.max cog.max   loc  skipped")
        for m in sorted(a.wave_dir.glob("*/*/*/stage*/metrics.json")):
            sd = m.parent
            s = measure_stage(sd, launcher, a.force)
            cell = "/".join(sd.relative_to(a.wave_dir).parts[:3])
            if not s:
                print(f"{cell:44} {sd.name[-1]}   no saved workspace")
                continue
            pm = s["per_metric"]
            print(f"{cell:44} {sd.name[-1]:>3} {s['methods']:>7} {s['flagged_methods']:>7} "
                  f"{pm['cyclomatic']['max']:>8} {pm['cognitive']['max']:>7} {s['loc']:>5}  "
                  f"{len(s['skipped']) or ''}")
    finally:
        shutil.rmtree(work, ignore_errors=True)
    return 0


if __name__ == "__main__":
    sys.exit(main())
