"""Shared helpers for the long-haul eval: paths, matrix defaults, version labels, the pinned launcher, and
transcript metrics. Python 3 stdlib only. See ../CONTRACT.md and ../README.md."""
import hashlib
import json
import os
import re
import shlex
import shutil
import subprocess
from pathlib import Path

HERE = Path(__file__).resolve().parent
LONGHAUL = HERE.parent
ROOT = LONGHAUL.parent.parent
ARMS = ("skill", "noskill")
GIT_ID = ["-c", "user.name=eval", "-c", "user.email=eval@localhost", "-c", "commit.gpgsign=false"]
FIXED_DATE = {"GIT_AUTHOR_DATE": "2000-01-01T00:00:00Z", "GIT_COMMITTER_DATE": "2000-01-01T00:00:00Z"}


# ---------------------------------------------------------------- paths and defaults

def tasks_dir():
    return Path(os.environ.get("LONGHAUL_TASKS_DIR", LONGHAUL / "tasks")).resolve()


def results_root():
    return Path(os.environ.get("LONGHAUL_RESULTS", LONGHAUL / "results")).resolve()


def work_root():
    """Workspaces live outside the repo, at a stable path so `claude --resume` (keyed by cwd) works on rerun."""
    base = os.environ.get("LONGHAUL_WORK") or os.path.join(os.environ.get("TMPDIR", "/tmp"), "bp-longhaul")
    p = Path(os.path.realpath(base))
    if p == ROOT or ROOT in p.parents:
        raise SystemExit(f"LONGHAUL_WORK must be outside the repo: {p}")
    return p


def claude_bin():
    return os.environ.get("CLAUDE_BIN", "claude")


def load_env_file(path):
    """KEY=value lines (shell syntax subset: comments, optional quotes)."""
    out = {}
    if not Path(path).is_file():
        return out
    for line in Path(path).read_text().splitlines():
        line = line.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        k, v = line.split("=", 1)
        k = k.strip().removeprefix("export ").strip()
        try:
            words = shlex.split(v)
        except ValueError:
            words = [v]
        out[k] = " ".join(words)
    return out


def matrix_defaults():
    """matrix.env values, overridden by same-named environment variables."""
    env = load_env_file(LONGHAUL / "matrix.env")
    for k in list(env) + ["TASKS", "MODELS", "EFFORTS", "ARMS", "JUDGE_MODEL", "STAGE_TIMEOUT",
                          "STAGE_BUDGET_USD", "JOBS", "PLUGIN_DIR", "CONFIG"]:
        if os.environ.get(k):
            env[k] = os.environ[k]
    return env


def write_json(path, obj):
    """Atomic write, so an interrupted run never leaves a half-written marker file."""
    path = Path(path)
    path.parent.mkdir(parents=True, exist_ok=True)
    tmp = path.with_name(path.name + ".tmp")
    tmp.write_text(json.dumps(obj, indent=1, sort_keys=True) + "\n")
    os.replace(tmp, path)


def read_json(path, default=None):
    try:
        return json.loads(Path(path).read_text())
    except (OSError, ValueError):
        return default


def git(repo, *args, env=None, check=True):
    e = dict(os.environ, **FIXED_DATE, **(env or {}))
    return subprocess.run(["git", *GIT_ID, *args], cwd=repo, env=e, check=check,
                          stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True).stdout


def sha256(path):
    p = Path(path)
    return hashlib.sha256(p.read_bytes()).hexdigest() if p.is_file() else None


# ---------------------------------------------------------------- version label

LAUNCHER_REL = Path("skills/backpressure/scripts/backpressure")


def version_info(plugin_dir, config=None):
    """version.json content and the label `<plugin.json version>+<sha>[-dirty][-cfg<hash8>]`.

    sha and dirty are scoped to the plugin directory: dirty means uncommitted changes under it."""
    plugin_dir = Path(plugin_dir).resolve()
    manifest = read_json(plugin_dir / ".claude-plugin" / "plugin.json")
    if not manifest or "version" not in manifest:
        raise SystemExit(f"not a plugin dir (no .claude-plugin/plugin.json with a version): {plugin_dir}")
    try:
        sha = git(plugin_dir, "rev-parse", "--short", "HEAD").strip()
        dirty = bool(git(plugin_dir, "status", "--porcelain", "--", ".").strip())
    except (subprocess.CalledProcessError, OSError):
        sha, dirty = "nogit", True
    cfg_hash = sha256(config) if config else None
    label = f"{manifest['version']}+{sha}" + ("-dirty" if dirty else "") + (f"-cfg{cfg_hash[:8]}" if cfg_hash else "")
    skill = plugin_dir / "skills" / "backpressure"
    info = {
        "label": label,
        "plugin_dir": str(plugin_dir),
        "plugin_version": manifest["version"],
        "git_sha": sha,
        "dirty": dirty,
        "sha256": {
            "SKILL.md": sha256(skill / "SKILL.md"),
            "backpressure.jar": sha256(skill / "scripts" / "backpressure.jar"),
            "launcher": sha256(plugin_dir / LAUNCHER_REL),
            "config": cfg_hash,
            "preamble.md": sha256(LONGHAUL / "preamble.md"),
        },
        "config_file": str(Path(config).resolve()) if config else None,
    }
    return label, info


# ---------------------------------------------------------------- pinned launcher (from evals/run.py)

EXEC_LINE = 'exec "$java_bin" '


def pinned_plugin(dest, plugin_src, config=None):
    """Copy the plugin into dest/plugin and pin its launcher's config.

    The copy's launcher runs java with -Duser.home=dest/home. That home has no config (shipped defaults), or
    `config` as .config/backpressure/backpressure.properties. A wrapper deletes the repo-local
    <git-dir>/backpressure.properties before each call. Java ignores $HOME for user.home, so overriding HOME
    would not be enough. Idempotent: an existing complete copy is reused. Returns (plugin dir, launcher)."""
    dest = Path(dest)
    plugin = dest / "plugin"
    wrapper = plugin / LAUNCHER_REL
    if (dest / ".pinned-ok").is_file():
        return plugin, wrapper
    shutil.rmtree(dest, ignore_errors=True)
    home = dest / "home"
    cfg = home / ".config" / "backpressure"
    cfg.mkdir(parents=True)
    if config:
        shutil.copyfile(config, cfg / "backpressure.properties")
    shutil.copytree(plugin_src, plugin, symlinks=True)
    real = wrapper.with_name("backpressure.real")
    text = wrapper.read_text()
    if text.count(EXEC_LINE) != 1:
        raise SystemExit("launcher changed: cannot pin user.home (update EXEC_LINE in evals/longhaul/lib/common.py)")
    real.write_text(text.replace(EXEC_LINE, EXEC_LINE + shlex.quote(f"-Duser.home={home}") + " "))
    real.chmod(0o755)
    wrapper.write_text(
        "#!/bin/sh\n"
        "# Eval copy: pinned config (see evals/longhaul/README.md).\n"
        'gd=$(git rev-parse --absolute-git-dir 2>/dev/null) && rm -f "$gd/backpressure.properties"\n'
        f"exec {shlex.quote(str(real))} \"$@\"\n")
    wrapper.chmod(0o755)
    (dest / ".pinned-ok").write_text("")
    return plugin, wrapper


# ---------------------------------------------------------------- transcript metrics (from evals/run.py)

TSV_HEADER = ["file", "method", "line", "metric", "change", "rule"]
WRAPPERS = {"sh", "bash", "zsh", "exec", "command", "env", "time", "nohup"}


def is_check_command(command):
    """True if a shell command runs the backpressure launcher (or `java -jar backpressure.jar`) with `check`,
    in command position of some pipeline segment."""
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
    """Flag keys (file, method, metric) printed by one check run, from TSV or JSON output."""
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


def scan_transcript(lines):
    """Raw events of one stream-json transcript: check runs (flag sets, in order) and the final result."""
    uses, checks, final, assistant_msgs = {}, [], None, 0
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
            final = ev
            continue
        if kind == "assistant":
            assistant_msgs += 1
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
            elif kind == "user" and block.get("type") == "tool_result" and block.get("tool_use_id") in uses:
                checks.append(parse_flags(_text(block.get("content"))))
    return {"checks": checks, "final": final, "assistant_msgs": assistant_msgs}


def cm3(checks):
    """CM-3 acceptance: share of the flags ever seen that are still flagged by the last check run."""
    seen = set().union(*checks) if checks else set()
    remaining = (checks[-1] if checks else set()) & seen
    return {
        "flags_seen": len(seen),
        "flags_final": len(remaining),
        "cm3_acceptance": round(len(remaining) / len(seen), 4) if seen else None,
        "flags": sorted("|".join(f) for f in seen),
    }


def transcript_metrics(lines):
    """Per-stage metrics: SM-4 (a check ran), CM-3, check runs, flags, turns, cost."""
    s = scan_transcript(lines)
    final = s["final"] or {}
    m = {
        "sm4_check_ran": bool(s["checks"]),
        "check_runs": len(s["checks"]),
        "assistant_messages": s["assistant_msgs"],
        "result_subtype": final.get("subtype"),
        "is_error": final.get("is_error"),
        "num_turns": final.get("num_turns"),
        "total_cost_usd": final.get("total_cost_usd"),
        "result_text": (final.get("result") or "")[:500] if isinstance(final.get("result"), str) else None,
    }
    m.update(cm3(s["checks"]))
    return m


INFRA_PATTERNS = re.compile(r"usage limit|rate.?limit|hit your limit|limit reached|overloaded|"
                            r"authentication|invalid api key|please run /login|credit balance", re.I)


def infra_failure(metrics, exit_code, stderr_text):
    """True when a stage failed for reasons outside the agent (usage limit, auth, API outage): the stage is
    then not counted as finished, so a rerun repeats it."""
    if exit_code in ("timeout", 0) and metrics.get("result_subtype") == "success":
        return False
    if exit_code == "timeout":
        return False
    if metrics.get("result_subtype") and metrics["result_subtype"].startswith("error_max"):
        return False
    if isinstance(exit_code, int) and (exit_code < 0 or exit_code in (137, 143)) and not metrics.get("result_subtype"):
        return True  # killed from outside (SIGTERM/SIGKILL, e.g. another agent's pkill), not finished on its own
    blob = " ".join(str(x) for x in (metrics.get("result_text"), stderr_text[-4000:]) if x)
    if metrics.get("is_error") or exit_code != 0:
        if INFRA_PATTERNS.search(blob):
            return True
        if not metrics.get("assistant_messages"):
            return True
    return False
