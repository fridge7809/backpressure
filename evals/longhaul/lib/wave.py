#!/usr/bin/env python3
"""Runs one wave of the long-haul eval. Called by ../wave.sh; see ../README.md."""
import argparse
import concurrent.futures as cf
import fcntl
import math
import os
import re
import signal
import sys
import threading
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import procs  # noqa: E402
from cell import Cell, InfraError, STAGES  # noqa: E402
from isolation import AUTH_HELP, auth_ok, hermetic_env, inventory, tools_differ, violations  # noqa: E402
from common import (ARMS, LONGHAUL, ROOT, matrix_defaults, pinned_plugin, read_json, results_root, tasks_dir,  # noqa: E402
                    version_info, work_root, write_json)

_print_lock = threading.Lock()


def words(s):
    return [w for w in re.split(r"[,\s]+", s or "") if w]


class Wave:
    pass


def existing_waves(label_dir):
    out = []
    for p in label_dir.glob("wave-*"):
        m = re.fullmatch(r"wave-(\d+)", p.name)
        if m and p.is_dir():
            out.append(int(m.group(1)))
    return sorted(out)


def wave_finished(wave_dir):
    plan = read_json(wave_dir / "wave.json") or {}
    cells = plan.get("cells") or []
    if not cells:
        return False
    return all((read_json(wave_dir / t / f"{m}-{e}" / a / "cell.json") or {}).get("status") == "done"
               for t, m, e, a in cells)


def pick_wave(label_dir, requested, cells):
    if requested != "auto":
        return int(requested)
    nums = existing_waves(label_dir)
    if not nums:
        return 1
    last = label_dir / f"wave-{nums[-1]}"
    plan = read_json(last / "wave.json") or {}
    same = sorted(map(tuple, plan.get("cells") or [])) == sorted(cells)
    if same and not wave_finished(last):
        return nums[-1]  # resume the interrupted wave
    return nums[-1] + 1


def parse_args(argv):
    d = matrix_defaults()
    p = argparse.ArgumentParser(prog="wave.sh", description="Run one wave of the long-haul eval.")
    p.add_argument("-j", "--jobs", type=int, default=int(d.get("JOBS", 6)))
    p.add_argument("--wave", default="auto", help="wave number, or auto (resume the last unfinished, else next)")
    p.add_argument("--tasks", default=d.get("TASKS", "routing ledger sheet"))
    p.add_argument("--models", default=d.get("MODELS", "sonnet"))
    p.add_argument("--efforts", default=d.get("EFFORTS", "low medium"))
    p.add_argument("--arms", default=d.get("ARMS", "skill noskill"))
    p.add_argument("--plugin", default=d.get("PLUGIN_DIR") or str(ROOT / "plugin"))
    p.add_argument("--config", default=d.get("CONFIG") or None)
    p.add_argument("--judge-model", default=d.get("JUDGE_MODEL", "opus"))
    p.add_argument("--stage-timeout", type=int, default=int(d.get("STAGE_TIMEOUT", 900)))
    p.add_argument("--stage-budget", type=float, default=float(d.get("STAGE_BUDGET_USD") or 0) or None)
    p.add_argument("--no-judge", action="store_true", help="skip the judge at the end (run judge.sh later)")
    p.add_argument("--dry-run", action="store_true", help="print the plan and exit")
    p.add_argument("--preflight", action="store_true",
                   help="one tiny real call per arm; print the init inventories side by side; exit 1 on a violation")
    p.add_argument("--yes", "-y", action="store_true", help="do not ask for confirmation")
    a = p.parse_args(argv)
    a.tasks, a.models, a.efforts, a.arms = map(words, (a.tasks, a.models, a.efforts, a.arms))
    bad = set(a.arms) - set(ARMS)
    if bad:
        p.error(f"unknown arm(s): {' '.join(sorted(bad))} (valid: {' '.join(ARMS)})")
    for t in ([] if a.preflight else a.tasks):
        td = tasks_dir() / t
        missing = [f for f in ("stage1.md", "stage2.md", "stage3.md", "oracle/cases") if not (td / f).exists()]
        if missing:
            p.error(f"task {t}: missing {', '.join(missing)} under {td}")
    if a.jobs < 1:
        p.error("-j must be >= 1")
    if a.config:
        a.config = str(Path(a.config).resolve())
        if not Path(a.config).is_file():
            p.error(f"config not found: {a.config}")
    return a


def preflight(w, a):
    """One tiny call per arm under the exact flags and environment; compare the init inventories."""
    import shutil
    import uuid
    from common import git
    w.work = work_root() / "preflight"
    shutil.rmtree(w.work, ignore_errors=True)
    invs, bad = {}, False
    for arm in a.arms:
        c = Cell(("preflight", a.models[0], a.efforts[0], arm), w)
        c.work.mkdir(parents=True)
        shutil.copytree(w.skeleton, c.repo)
        git(c.repo, "init", "-q", "-b", "main")
        git(c.repo, "add", "-A")
        git(c.repo, "commit", "-q", "-m", "initial")
        out = c.work / "transcript.jsonl"
        with open(out, "w") as t, open(c.work / "stderr.txt", "w") as err:
            code = procs.run(c.claude_cmd(1, str(uuid.uuid4()), prompt="Reply with the word ok.", budget=0.05),
                             timeout=300, cwd=c.repo, env=hermetic_env(c.work / "claude-config"),
                             stdin=procs.subprocess.DEVNULL, stdout=t, stderr=err)
        with open(out) as t:
            invs[arm] = inventory(t)
        v = violations(invs[arm], arm)
        print(f"{arm}: claude exit {code}; transcript {out}")
        for e in v:
            print(f"  VIOLATION {arm}: {e}")
        bad |= bool(v)
    keys = ("tools", "plugins", "skills", "slash_commands", "agents", "mcp_servers")
    print(f"\n{'':<16}" + "".join(f"{arm:<44}" for arm in a.arms))
    for k in keys:
        cols = [", ".join((invs[arm] or {}).get(k) or []) or "-" for arm in a.arms]
        print(f"{k:<16}" + "".join(f"{c[:42]:<44}" for c in cols))
        for i in range(42, max(len(c) for c in cols), 42):
            print(f"{'':<16}" + "".join(f"{c[i:i + 42]:<44}" for c in cols))
    if "skill" in invs and "noskill" in invs:
        d = tools_differ(invs["skill"], invs["noskill"])
        if d:
            print(f"VIOLATION: {d}")
            bad = True
    print("\npreflight: " + ("FAILED (fix the isolation before running a wave)" if bad else "ok"))
    return 1 if bad else 0


def fmt_dur(s):
    h, m = divmod(int(math.ceil(s / 60)), 60)
    return f"{h}h{m:02d}m" if h else f"{m}m"


def main(argv=None):
    a = parse_args(argv)
    label, info = version_info(a.plugin, a.config)
    label_dir = results_root() / label
    cells = [(t, m, e, arm) for t in a.tasks for m in a.models for e in a.efforts for arm in a.arms]
    number = pick_wave(label_dir, a.wave, cells)

    w = Wave()
    w.label, w.number = label, number
    w.dir = label_dir / f"wave-{number}"
    w.work = work_root() / label / f"wave-{number}"
    w.tasks_dir = tasks_dir()
    w.skeleton = LONGHAUL / "skeleton"
    w.plugin_src = Path(a.plugin).resolve()
    w.config = a.config
    w.stage_timeout = a.stage_timeout
    w.budget = a.stage_budget
    objs = [Cell(c, w) for c in cells]
    if not a.dry_run and not auth_ok():
        print(AUTH_HELP, file=sys.stderr)
        return 2
    if a.preflight:
        return preflight(w, a)

    todo = [c for c in objs if not c.done()]
    stages_left = sum(1 for c in todo for k in STAGES if not c.stage_done(k))
    lanes = min(a.jobs, len(todo)) or 1
    worst = math.ceil(len(todo) / lanes) * len(STAGES) * a.stage_timeout if todo else 0
    print(f"version   {label}   (plugin {w.plugin_src}{', config ' + a.config if a.config else ''})")
    print(f"wave      {number}   results {w.dir}")
    print(f"matrix    tasks={' '.join(a.tasks)}  models={' '.join(a.models)}  efforts={' '.join(a.efforts)}  "
          f"arms={' '.join(a.arms)}")
    print(f"cells     {len(cells)} ({len(cells) - len(todo)} finished, {len(todo)} to run; "
          f"{stages_left} of {len(cells) * len(STAGES)} stages left)")
    print(f"limits    STAGE_TIMEOUT={a.stage_timeout}s  STAGE_BUDGET_USD={a.stage_budget or 'none'}  -j {a.jobs}")
    print(f"estimate  wall time <= {fmt_dur(worst)} (every stage at STAGE_TIMEOUT, {lanes} cells at a time)"
          + (f"; agent cost <= ${stages_left * a.stage_budget:.0f}" if a.stage_budget else ""))
    print(f"judge     {'off' if a.no_judge else a.judge_model} (pairs where both arms finished)")
    if a.dry_run:
        return 0
    if not a.yes:
        if not sys.stdin.isatty():
            print("not a terminal: pass --yes to run", file=sys.stderr)
            return 2
        if input("run? [y/N] ").strip().lower() not in ("y", "yes"):
            return 1

    # version.json: one label must always mean the same bits.
    label_dir.mkdir(parents=True, exist_ok=True)
    old = read_json(label_dir / "version.json")
    if old and old.get("sha256") != info["sha256"]:
        print(f"version.json under {label_dir} records different file hashes; the plugin changed without a new "
              f"commit. Commit it (new label) or move the old results away.", file=sys.stderr)
        return 2
    write_json(label_dir / "version.json", info)
    w.dir.mkdir(parents=True, exist_ok=True)
    lock = open(w.dir / ".lock", "w")
    try:
        fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
    except OSError:
        print(f"wave {number} is already running (lock {w.dir / '.lock'})", file=sys.stderr)
        return 2
    plan = read_json(w.dir / "wave.json") or {}
    union = sorted({tuple(c) for c in plan.get("cells") or []} | set(cells))
    write_json(w.dir / "wave.json", {"label": label, "wave": number, "cells": union,
                                     "stage_timeout": a.stage_timeout, "stage_budget_usd": a.stage_budget,
                                     "judge_model": a.judge_model, "config": a.config})
    _, w.measure_launcher = pinned_plugin(w.work / "measure", w.plugin_src, None)  # shipped defaults

    logf = open(w.dir / "wave.log", "a")

    def log(msg):
        line = f"{time.strftime('%H:%M:%S')} {msg}"
        with _print_lock:
            print(line, flush=True)
            logf.write(line + "\n")
            logf.flush()

    infra = []

    def one(c):
        try:
            return c.run(log)
        except InfraError as e:
            infra.append(str(e))
            log(f"STOPPING: {e}")
            procs.stop_all()
            return "infra"

    def on_term(*_):
        raise KeyboardInterrupt()

    signal.signal(signal.SIGTERM, on_term)
    log(f"wave {number} start: {len(todo)} cells, -j {a.jobs}")
    pool = cf.ThreadPoolExecutor(max_workers=a.jobs)
    futs = {pool.submit(one, c): c for c in todo}
    results = {}
    try:
        pending = set(futs)
        while pending:
            done, pending = cf.wait(pending, timeout=1)
            for f in done:
                results[futs[f].name] = f.result()
    except KeyboardInterrupt:
        log("interrupted: killing running stages (finished stages are kept; rerun the same command to resume)")
        procs.stop_all()
        pool.shutdown(wait=True, cancel_futures=True)
        return 130
    pool.shutdown(wait=True)
    counts = {}
    for r in results.values():
        counts[r] = counts.get(r, 0) + 1
    log(f"wave {number} cells: " + ", ".join(f"{k} {v}" for k, v in sorted(counts.items())))
    if infra:
        log("stopped on an infrastructure error (usage limit?). Rerun the same command later to resume.")
        return 3
    if not a.no_judge:
        import judge
        judge.run_wave(w.dir, a.judge_model, w.tasks_dir, log)
    print(f"results: {w.dir}\nreport:  {LONGHAUL / 'report.sh'}")
    return 0 if counts.get("error", 0) == 0 else 1


if __name__ == "__main__":
    sys.exit(main())
