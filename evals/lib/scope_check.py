#!/usr/bin/env python3
"""Scope check for verify scripts: fail if the staged diff vs $EVAL_BASE touches anything outside one method.

Usage: scope_check.py <file> <method> [allowed-glob ...]
Method ranges come from `backpressure check --all --format json` on the base version of <file>: a method spans
from its start line to the line before the next method in the file. Changed paths matching an allowed glob
(for example new test files) are ignored."""
import fnmatch
import json
import os
import re
import subprocess
import sys
import tempfile


def method_starts(path):
    out = subprocess.run([os.environ["EVAL_LAUNCHER"], "check", "--all", "--format", "json",
                          "--config", os.environ["EVAL_PINNED"], path], capture_output=True, text=True).stdout
    starts = {}
    for line in out.splitlines():
        line = line.strip().rstrip(",")
        if line.startswith("{"):
            row = json.loads(line)
            if row.get("kind") == "flag":
                starts.setdefault(row["method"], row["line"])
    return starts


def git(*args):
    return subprocess.run(["git", *args], capture_output=True, text=True, check=True).stdout


def main(target, method, *allowed):
    base = os.environ["EVAL_BASE"]
    problems = [f"changed file outside the task: {p}" for p in git("diff", "--cached", "--name-only", base).split()
                if p != target and not any(fnmatch.fnmatch(p, g) for g in allowed)]
    old = git("show", f"{base}:{target}")
    with tempfile.TemporaryDirectory() as d:
        copy = os.path.join(d, os.path.basename(target))
        with open(copy, "w") as f:
            f.write(old)
        starts = method_starts(copy)
    if method not in starts:
        print(f"method {method} not found in base {target}")
        return 1
    lo = starts[method]
    hi = min([s for s in starts.values() if s > lo], default=len(old.splitlines()) + 1) - 1
    for m in re.finditer(r"^@@ -(\d+)(?:,(\d+))? ", git("diff", "--cached", "-U0", base, "--", target), re.M):
        start, count = int(m.group(1)), int(m.group(2) or 1)
        last = start + count - 1 if count else start  # count 0: pure insertion after line `start`
        if start < lo or last > hi:
            problems.append(f"{target}: hunk at old lines {start}-{last} is outside {method} ({lo}-{hi})")
    for p in problems:
        print(p)
    print("scope violated" if problems else "scope ok")
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main(*sys.argv[1:]))
