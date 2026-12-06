#!/usr/bin/env python3
"""Eval runner: drives `claude -p` on evals/tasks in two arms (plugin, baseline) and an optional hook arm.

See evals/README.md. Python 3 stdlib only.
"""
import argparse
import json
import os
import random
import re
import shlex
import shutil
import subprocess
import sys
import tempfile
import time
from pathlib import Path

EVALS = Path(__file__).resolve().parent
ROOT = EVALS.parent
ARMS = ("plugin", "baseline")
HOOK_ARM = "hook"
GIT_ID = ["-c", "user.name=eval", "-c", "user.email=eval@localhost", "-c", "commit.gpgsign=false"]
FIXED_DATE = {"GIT_AUTHOR_DATE": "2000-01-01T00:00:00Z", "GIT_COMMITTER_DATE": "2000-01-01T00:00:00Z"}


# ---------------------------------------------------------------- transcript metrics

TSV_HEADER = ["file", "method", "line", "metric", "change", "rule"]
WRAPPERS = {"sh", "bash", "zsh", "exec", "command", "env", "time", "nohup"}


def is_check_command(command):
    """True if a shell command runs the backpressure launcher (or `java -jar backpressure.jar`) with `check`.

    The launcher must be in command position of some pipeline segment, so `echo "backpressure check"` or
    `cat SKILL.md` does not count."""
    for segment in re.split(r"&&|\|\||[;|\n(){}]", command):
        try:
            words = shlex.split(segment)
        except ValueError:
            continue
        while words and ("=" in words[0] and not words[0].startswith("-") or words[0] in WRAPPERS):
            words = words[1:]
        if words and os.path.basename(words[0]) in ("java", "javaw"):
            words = words[words.index("-jar") + 1:] if "-jar" in words else []
        if not words or os.path.basename(words[0]) not in ("backpressure", "backpressure.jar"):
            continue
        rest = [w for w in words[1:] if not w.startswith("-")]
        if rest and rest[0] == "check":
            return True
    return False


def _text(content):
    if isinstance(content, str):
        return content
    if isinstance(content, list):
        return "\n".join(c.get("text", "") for c in content if isinstance(c, dict))
    return ""


def parse_flags(output):
    """Flag keys (file, method, metric) printed by one check run, from TSV or JSON output.

    Rows from --all whose rule did not fire are ignored, as are skipped and note rows."""
    flags = set()
    for raw in output.splitlines():
        line = raw.strip().rstrip(",")
        if line.startswith("{"):
            try:
                row = json.loads(line)
            except ValueError:
                continue
            if row.get("kind") == "flag" and row.get("flagged", True):
                flags.add((row["file"], row["method"], row["metric"]))
            continue
        cols = raw.split("\t")
        if len(cols) == 6 and cols != TSV_HEADER and cols[0] != "skipped" and cols[1]:
            if cols[5].startswith("("):
                continue
            flags.add((cols[0], cols[1], cols[3]))
    return flags


def transcript_metrics(lines):
    """SM-4 and CM-3 for one stream-json transcript (an iterable of JSON lines)."""
    uses = {}  # tool_use id -> command, for Bash check calls
    checks = []  # flag sets, in order
    result_seen = False
    check_before_result = False
    final = None
    for line in lines:
        line = line.strip()
        if not line:
            continue
        try:
            ev = json.loads(line)
        except ValueError:
            continue
        kind = ev.get("type")
        if kind == "result":
            result_seen = True
            final = ev
            continue
        content = (ev.get("message") or {}).get("content")
        if not isinstance(content, list):
            continue
        for block in content:
            if not isinstance(block, dict):
                continue
            if kind == "assistant" and block.get("type") == "tool_use" and block.get("name") == "Bash":
                cmd = (block.get("input") or {}).get("command", "")
                if is_check_command(cmd):
                    uses[block.get("id")] = cmd
                    if not result_seen:
                        check_before_result = True
            elif kind == "user" and block.get("type") == "tool_result" and block.get("tool_use_id") in uses:
                checks.append(parse_flags(_text(block.get("content"))))
    seen = set().union(*checks) if checks else set()
    remaining = checks[-1] if checks else set()
    cm3 = round(len(remaining & seen) / len(seen), 4) if seen else None
    return {
        "sm4_check_ran": check_before_result,
        "check_runs": len(checks),
        "flags_seen": len(seen),
        "flags_final": len(remaining & seen),
        "cm3_acceptance": cm3,
        "flags": sorted("|".join(f) for f in seen),
        "result_subtype": final.get("subtype") if final else None,
        "is_error": final.get("is_error") if final else None,
        "num_turns": final.get("num_turns") if final else None,
        "total_cost_usd": final.get("total_cost_usd") if final else None,
    }


# ---------------------------------------------------------------- tasks and workspaces

def load_props(path):
    props = {}
    for line in path.read_text().splitlines():
        line = line.strip()
        if line and not line.startswith("#") and "=" in line:
            k, v = line.split("=", 1)
            props[k.strip()] = v.strip()
    return props


def load_tasks(tasks_dir, only):
    tasks = []
    for d in sorted(p for p in tasks_dir.iterdir() if p.is_dir()):
        if only and d.name not in only:
            continue
        if not (d / "task.md").is_file():
            raise SystemExit(f"task {d.name}: missing task.md")
        if not (d / "fixture").is_dir() and not (d / "source.properties").is_file():
            raise SystemExit(f"task {d.name}: needs fixture/ or source.properties")
        tasks.append(d)
    missing = set(only or ()) - {t.name for t in tasks}
    if missing:
        raise SystemExit(f"unknown task(s): {', '.join(sorted(missing))}")
    return tasks


def git(repo, *args, env=None, capture=True):
    e = dict(os.environ, **FIXED_DATE, **(env or {}))
    return subprocess.run(["git", *GIT_ID, *args], cwd=repo, env=e, check=True,
                          stdout=subprocess.PIPE if capture else None, text=True).stdout


def prepare_repo(task, repo):
    """Fresh throwaway copy of the task's starting repo. Returns the base commit."""
    if (task / "fixture").is_dir():
        shutil.copytree(task / "fixture", repo)
        git(repo, "init", "-q", "-b", "main")
        git(repo, "add", "-A")
        git(repo, "commit", "-q", "-m", "starting point")
    else:
        props = load_props(task / "source.properties")
        src = Path(props["repo"]).expanduser()
        if not src.is_absolute():
            src = (task / src).resolve()
        subprocess.run(["git", "clone", "-q", "--no-hardlinks", str(src), str(repo)], check=True)
        git(repo, "checkout", "-q", "-B", "eval", props["commit"])
        for remote in git(repo, "remote").split():
            git(repo, "remote", "remove", remote)
    gitdir = Path(git(repo, "rev-parse", "--absolute-git-dir").strip())
    (gitdir / "backpressure.properties").unlink(missing_ok=True)
    return git(repo, "rev-parse", "HEAD").strip()


EXEC_LINE = 'exec "$java_bin" '


def pinned_plugin(work, pinned, plugin_src):
    """Copy the plugin and pin its launcher's config.

    The copy's launcher runs java with -Duser.home=<work>/home, whose .config/backpressure holds the pinned
    file, so layer 3 is the pinned config and the machine's ~/.config is never read. A wrapper deletes the
    repo-local <git-dir>/backpressure.properties (layer 2) before each call. Java ignores $HOME for
    user.home, so overriding HOME would not be enough."""
    home = work / "home"
    cfg = home / ".config" / "backpressure"
    cfg.mkdir(parents=True)
    shutil.copyfile(pinned, cfg / "backpressure.properties")
    plugin = work / "plugin"
    shutil.copytree(plugin_src, plugin, symlinks=True)
    scripts = plugin / "skills" / "backpressure" / "scripts"
    real = scripts / "backpressure.real"
    text = (scripts / "backpressure").read_text()
    if text.count(EXEC_LINE) != 1:
        raise SystemExit("launcher changed: cannot pin user.home (update EXEC_LINE in evals/run.py)")
    real.write_text(text.replace(EXEC_LINE, EXEC_LINE + shlex.quote(f"-Duser.home={home}") + " "))
    real.chmod(0o755)
    wrapper = scripts / "backpressure"
    wrapper.write_text(
        "#!/bin/sh\n"
        "# Eval copy: pinned config (see evals/README.md).\n"
        'gd=$(git rev-parse --absolute-git-dir 2>/dev/null) && rm -f "$gd/backpressure.properties"\n'
        f"exec {shlex.quote(str(real))} \"$@\"\n")
    wrapper.chmod(0o755)
    return plugin, wrapper


def hook_settings(work, launcher):
    """Settings file with a Stop hook that runs check and blocks once on flags (D-10 experiment)."""
    hook = work / "stop-hook.sh"
    hook.write_text(
        "#!/bin/sh\n"
        "input=$(cat)\n"
        'case $input in *\'"stop_hook_active":true\'*|*\'"stop_hook_active": true\'*) exit 0 ;; esac\n'
        f"out=$({shlex.quote(str(launcher))} check 2>&1)\n"
        "[ $? -eq 1 ] || exit 0\n"
        'printf "backpressure check flagged:\\n%s\\nRespond to each flag (restructure or accept), then finish.\\n" "$out" >&2\n'
        "exit 2\n")
    hook.chmod(0o755)
    settings = work / "hook-settings.json"
    settings.write_text(json.dumps({"hooks": {"Stop": [{"hooks": [{"type": "command", "command": str(hook)}]}]}}))
    return settings


# ---------------------------------------------------------------- one run

def run_one(task, arm, n, out, args):
    work = Path(tempfile.mkdtemp(prefix="bp-eval-"))
    try:
        repo = work / "repo"
        base = prepare_repo(task, repo)
        plugin, launcher = pinned_plugin(work, args.pinned, args.plugin)
        cmd = [args.claude, "-p", (task / "task.md").read_text(), "--output-format", "stream-json", "--verbose"]
        cmd += shlex.split(args.claude_args)
        if arm in ("plugin", HOOK_ARM):
            cmd += ["--plugin-dir", str(plugin)]
        if arm == HOOK_ARM:
            cmd += ["--settings", str(hook_settings(work, launcher))]
        out.mkdir(parents=True)
        start = time.time()
        with open(out / "transcript.jsonl", "w") as t, open(out / "stderr.txt", "w") as err:
            try:
                proc = subprocess.run(cmd, cwd=repo, stdin=subprocess.DEVNULL, stdout=t, stderr=err,
                                      timeout=args.timeout)
                exit_code = proc.returncode
            except subprocess.TimeoutExpired:
                exit_code = "timeout"
        seconds = round(time.time() - start, 1)
        git(repo, "add", "-A")
        (out / "diff.patch").write_text(git(repo, "diff", "--cached", "--binary", base))
        verify = None
        if (task / "verify").is_file():
            env = dict(os.environ, EVAL_BASE=base, EVAL_LAUNCHER=str(launcher), EVAL_TASK_DIR=str(task),
                       EVAL_PINNED=str(args.pinned))
            with open(out / "verify.txt", "w") as v:
                verify = subprocess.run([str(task / "verify")], cwd=repo, env=env, stdout=v,
                                        stderr=subprocess.STDOUT, timeout=600).returncode == 0
        if args.measure:
            # Every metric of every changed method in the final code, under one fixed config for all arms.
            with open(out / "final-metrics.json", "w") as fm:
                subprocess.run([str(launcher), "check", "--all", "--format", "json", "--base", base,
                                "--config", str(args.measure)], cwd=repo, stdout=fm, stderr=subprocess.DEVNULL)
        with open(out / "transcript.jsonl") as t:
            m = transcript_metrics(t)
        m.update(task=task.name, arm=arm, run=n, exit=exit_code, seconds=seconds, verify=verify)
        (out / "metrics.json").write_text(json.dumps(m, indent=1, sort_keys=True) + "\n")
        return m
    finally:
        if args.keep:
            print(f"  kept {work}", file=sys.stderr)
        else:
            shutil.rmtree(work, ignore_errors=True)


# ---------------------------------------------------------------- reports

def fmt(v):
    if v is None:
        return "n/a"
    if isinstance(v, bool):
        return "yes" if v else "no"
    if isinstance(v, float):
        return f"{v:.2f}"
    return str(v)


def aggregate(rows, arms):
    agg = {}
    for arm in arms:
        rs = [r for r in rows if r["arm"] == arm]
        cm3 = [r["cm3_acceptance"] for r in rs if r["cm3_acceptance"] is not None]
        ver = [r["verify"] for r in rs if r["verify"] is not None]
        seen = sum(r["flags_seen"] for r in rs)
        agg[arm] = {
            "runs": len(rs),
            "sm4_share": round(sum(r["sm4_check_ran"] for r in rs) / len(rs), 4) if rs else None,
            "cm3_mean": round(sum(cm3) / len(cm3), 4) if cm3 else None,
            "cm3_pooled": round(sum(r["flags_final"] for r in rs) / seen, 4) if seen else None,
            "cm3_runs": len(cm3),
            "verify_pass": round(sum(ver) / len(ver), 4) if ver else None,
        }
    return agg


COLS = ["task", "arm", "run", "exit", "sm4_check_ran", "check_runs", "flags_seen", "flags_final",
        "cm3_acceptance", "verify", "seconds"]


def write_reports(results, rows, arms):
    agg = aggregate(rows, arms)
    (results / "summary.json").write_text(json.dumps({"runs": rows, "arms": agg}, indent=1, sort_keys=True) + "\n")
    with open(results / "summary.tsv", "w") as f:
        f.write("\t".join(COLS) + "\n")
        for r in rows:
            f.write("\t".join(fmt(r[c]) for c in COLS) + "\n")
    table = [COLS] + [[fmt(r[c]) for c in COLS] for r in rows]
    widths = [max(len(row[i]) for row in table) for i in range(len(COLS))]
    lines = ["  ".join(c.ljust(w) for c, w in zip(row, widths)).rstrip() for row in table]
    lines += ["", "arm       runs  SM-4   CM-3 mean  CM-3 pooled  verify pass"]
    for arm, a in agg.items():
        lines.append(f"{arm:<9} {a['runs']:<5} {fmt(a['sm4_share']):<6} {fmt(a['cm3_mean']):<10} "
                     f"{fmt(a['cm3_pooled']):<12} {fmt(a['verify_pass'])}")
    text = "\n".join(lines) + "\n"
    (results / "summary.txt").write_text(text)
    return text


def export_pairs(results, tasks, runs, rng):
    """Blinded A/B diffs for AC-1: blind/<task>/<run>/{A,B}.diff; the assignment goes to key/pairs-key.tsv."""
    key = ["task\trun\tA\tB"]
    for task in tasks:
        for n in range(1, runs + 1):
            arms = list(ARMS)
            rng.shuffle(arms)
            dest = results / "blind" / task.name / str(n)
            dest.mkdir(parents=True)
            for label, arm in zip("AB", arms):
                shutil.copyfile(results / "runs" / task.name / arm / str(n) / "diff.patch", dest / f"{label}.diff")
            shutil.copyfile(task / "task.md", dest / "task.md")
            key.append(f"{task.name}\t{n}\t{arms[0]}\t{arms[1]}")
    (results / "key").mkdir()
    (results / "key" / "pairs-key.tsv").write_text("\n".join(key) + "\n")


def main(argv=None):
    p = argparse.ArgumentParser(description="Run backpressure evals (see evals/README.md).")
    p.add_argument("--tasks", help="comma-separated task ids (default: all)")
    p.add_argument("--runs", type=int, default=1, help="runs per task and arm")
    p.add_argument("--hook-arm", action="store_true", help="also run the Stop-hook variant arm (D-10)")
    p.add_argument("--tasks-dir", type=Path, default=EVALS / "tasks")
    p.add_argument("--pinned", type=Path, default=EVALS / "pinned.properties")
    p.add_argument("--plugin", type=Path, default=ROOT / "plugin")
    p.add_argument("--out", type=Path, default=EVALS / "results", help="parent of the <timestamp> results dir")
    p.add_argument("--claude", default=os.environ.get("CLAUDE_BIN", "claude"))
    p.add_argument("--claude-args", default=os.environ.get("EVAL_CLAUDE_ARGS", "--permission-mode bypassPermissions"),
                   help="extra args for every claude call (e.g. --model ...)")
    p.add_argument("--timeout", type=int, default=1800, help="seconds per run")
    p.add_argument("--seed", type=int, help="seed for the A/B assignment (default: random)")
    p.add_argument("--keep", action="store_true", help="keep the temp workspaces")
    p.add_argument("--arms", help="comma-separated subset of plugin,baseline,hook (default: plugin,baseline)")
    p.add_argument("--measure", type=Path,
                   help="config for final-metrics.json (check --all on the final code); omit to skip")
    args = p.parse_args(argv)
    if args.measure:
        args.measure = args.measure.resolve()
    args.pinned = args.pinned.resolve()
    args.plugin = args.plugin.resolve()
    if os.sep in args.claude:
        args.claude = str(Path(args.claude).resolve())
    if not args.pinned.is_file():
        raise SystemExit(f"pinned config not found: {args.pinned}")

    only = [t for t in (args.tasks or "").split(",") if t]
    tasks = load_tasks(args.tasks_dir, only)
    arms = ARMS + ((HOOK_ARM,) if args.hook_arm else ())
    if args.arms:
        arms = tuple(a for a in args.arms.split(",") if a)
        unknown = set(arms) - set(ARMS + (HOOK_ARM,))
        if unknown:
            raise SystemExit(f"unknown arm(s): {', '.join(sorted(unknown))}")
    results = args.out / time.strftime("%Y%m%d-%H%M%S")
    while results.exists():
        results = results.with_name(results.name + "x")
    results.mkdir(parents=True)
    shutil.copyfile(args.pinned, results / "pinned.properties")
    rows = []
    for task in tasks:
        for n in range(1, args.runs + 1):
            for arm in arms:
                print(f"{task.name} {arm} {n}", file=sys.stderr)
                rows.append(run_one(task, arm, n, results / "runs" / task.name / arm / str(n), args))
    if set(ARMS) <= set(arms):
        export_pairs(results, tasks, args.runs,
                     random.Random(args.seed) if args.seed is not None else random.SystemRandom())
    print(write_reports(results, rows, arms), end="")
    print(f"results: {results}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
