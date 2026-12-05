#!/usr/bin/env python3
"""Blinded maintainability judge. For each (task, model, effort) where both arms finished stage 3, show the
three tickets and both final source trees as A/B (random order; the key goes to judge/key.tsv) and ask for a
preference. The judge sees no arm names, transcripts, oracle results, or mention of backpressure."""
import argparse
import json
import os
import random
import re
import shutil
import sys
import tarfile
import tempfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import procs  # noqa: E402
from isolation import extra_flags, hermetic_env
from common import claude_bin, matrix_defaults, read_json, results_root, tasks_dir, write_json  # noqa: E402

JUDGE_TIMEOUT = 900
SECRET = re.compile(r"backpressure", re.I)
COMMENT_LINE = re.compile(r"^\s*(//|/\*|\*|#)")
TRAILING_COMMENT = re.compile(r"\s*//.*$")

INSTRUCTIONS = """You are reviewing two independent implementations, A and B, of the same small command-line
program. Both were written against the same three tickets, delivered one after another; each later ticket
changed earlier behaviour. The tickets and both final source trees follow.

Judge maintainability only: how easy each codebase would be for a teammate to understand, change, and extend
with the next ticket. Consider structure, naming, cohesion, duplication, complexity of individual methods,
and the tests. Do not judge whether the code is correct; assume both were tested separately. Do not prefer
one for being longer or shorter as such.

Reply with only a JSON object, no prose around it:
{"preference": "A" | "B" | "tie", "confidence": "low" | "med" | "high", "reasons": ["...", "..."]}
"""


def scrub(path, text):
    """Drop comment lines that mention the tool; redact any other mention. Returns (text, n_lines, n_other)."""
    out, dropped, other = [], 0, 0
    for line in text.splitlines():
        if SECRET.search(line):
            if COMMENT_LINE.match(line):
                dropped += 1
                continue
            tail = TRAILING_COMMENT.search(line)
            if tail and SECRET.search(tail.group(0)):
                dropped += 1
                line = line[:tail.start()]
            if SECRET.search(line):
                other += 1
                line = SECRET.sub("tool", line)
        out.append(line)
    return "\n".join(out) + ("\n" if text.endswith("\n") else ""), dropped, other


def source_tree(src_tgz):
    """{path: text} for text files under src/main and src/test of a final/src.tar.gz."""
    files = {}
    with tarfile.open(src_tgz) as tf:
        for m in tf.getmembers():
            if not m.isfile() or not (m.name.startswith("src/main/") or m.name.startswith("src/test/")):
                continue
            data = tf.extractfile(m).read()
            if b"\0" in data[:4096]:
                continue
            try:
                files[m.name] = data.decode("utf-8")
            except UnicodeDecodeError:
                continue
    return files


def render_tree(label, files, stats):
    parts = [f"=== Implementation {label} ===\n"]
    for path in sorted(files):
        shown = SECRET.sub("tool", path)
        if shown != path:
            stats["paths_redacted"] += 1
        text, dropped, other = scrub(path, files[path])
        stats["comment_lines_removed"] += dropped
        stats["other_mentions_redacted"] += other
        parts.append(f"--- {label}: {shown} ---\n{text}")
    if not files:
        parts.append("(no files)\n")
    return "\n".join(parts)


def build_prompt(task_dir, trees):
    stats = {"comment_lines_removed": 0, "other_mentions_redacted": 0, "paths_redacted": 0}
    tickets = "\n".join(f"=== Ticket {k} ===\n{(task_dir / f'stage{k}.md').read_text()}" for k in (1, 2, 3))
    body = "\n".join(render_tree(lbl, trees[lbl], stats) for lbl in ("A", "B"))
    prompt = f"{INSTRUCTIONS}\n{tickets}\n{body}\n\nReply with only the JSON object."
    assert not SECRET.search(prompt), "judge prompt mentions the tool"
    return prompt, stats


def parse_verdict(text):
    for m in re.finditer(r"\{", text):
        depth = 0
        for i in range(m.start(), len(text)):
            depth += {"{": 1, "}": -1}.get(text[i], 0)
            if depth == 0:
                try:
                    v = json.loads(text[m.start():i + 1])
                except ValueError:
                    break
                if isinstance(v, dict) and v.get("preference") in ("A", "B", "tie"):
                    conf = v.get("confidence")
                    v["confidence"] = {"medium": "med"}.get(conf, conf)
                    v["reasons"] = [str(r) for r in v.get("reasons") or []]
                    return v
                break
    return None


def ask(prompt, model, out_dir):
    cwd = Path(tempfile.mkdtemp(prefix="bp-judge-"))
    try:
        for attempt in (1, 2):
            raw = out_dir / f"judge-raw-{attempt}.txt"
            with open(raw, "w") as out, open(out_dir / "judge-stderr.txt", "a") as err:
                with tempfile.TemporaryFile() as stdin:
                    stdin.write(prompt.encode())
                    stdin.seek(0)
                    code = procs.run([claude_bin(), "-p", "--model", model, "--tools", "", "--setting-sources", "",
                                      "--strict-mcp-config", "--no-session-persistence", "--output-format", "json"]
                                     + extra_flags(), env=hermetic_env(Path(cwd.parent) / (cwd.name + "-config")),
                                     timeout=JUDGE_TIMEOUT, cwd=cwd, stdin=stdin, stdout=out, stderr=err)
            text = raw.read_text(errors="replace")
            cost = None
            try:
                env = json.loads(text)
                cost = env.get("total_cost_usd")
                text = env.get("result") or ""
            except ValueError:
                pass
            v = parse_verdict(text)
            if v:
                v.update(exit=code, attempts=attempt, judge_cost_usd=cost)
                return v
        return {"preference": None, "error": f"unparseable judge output (exit {code})", "exit": code}
    finally:
        shutil.rmtree(cwd, ignore_errors=True)
        shutil.rmtree(Path(cwd.parent) / (cwd.name + "-config"), ignore_errors=True)


def load_key(path):
    key = {}
    if path.is_file():
        for line in path.read_text().splitlines()[1:]:
            cols = line.split("\t")
            if len(cols) == 4:
                key[(cols[0], cols[1])] = {"A": cols[2], "B": cols[3]}
    return key


def save_key(path, key):
    lines = ["task\tmodel-effort\tA\tB"] + [f"{t}\t{me}\t{v['A']}\t{v['B']}" for (t, me), v in sorted(key.items())]
    path.parent.mkdir(parents=True, exist_ok=True)
    tmp = path.with_name(path.name + ".tmp")
    tmp.write_text("\n".join(lines) + "\n")
    os.replace(tmp, path)


def run_wave(wave_dir, model, tdir, log=print, rng=None):
    wave_dir = Path(wave_dir)
    rng = rng or random.SystemRandom()
    key_path = wave_dir / "judge" / "key.tsv"
    key = load_key(key_path)
    judged = 0
    for skill_cell in sorted(wave_dir.glob("*/*/skill/cell.json")):
        me_dir = skill_cell.parent.parent
        task, me = me_dir.parent.name, me_dir.name
        cells = {arm: read_json(me_dir / arm / "cell.json") or {} for arm in ("skill", "noskill")}
        if not all(c.get("status") == "done" for c in cells.values()):
            continue
        out = wave_dir / "judge" / task / me
        if (read_json(out / "verdict.json") or {}).get("preference"):
            continue
        out.mkdir(parents=True, exist_ok=True)
        if (task, me) not in key:
            arms = ["skill", "noskill"]
            rng.shuffle(arms)
            key[(task, me)] = {"A": arms[0], "B": arms[1]}
            save_key(key_path, key)
        assign = key[(task, me)]
        trees = {lbl: source_tree(me_dir / assign[lbl] / "final" / "src.tar.gz") for lbl in ("A", "B")}
        prompt, stats = build_prompt(Path(tdir) / task, trees)
        (out / "prompt.txt").write_text(prompt)
        log(f"judge {task}/{me} ...")
        v = ask(prompt, model, out)
        v.update(judge_model=model, scrub=stats)
        write_json(out / "verdict.json", v)
        log(f"judge {task}/{me}: {v.get('preference')} ({v.get('confidence')})"
            + (f"; scrubbed {stats}" if any(stats.values()) else ""))
        judged += 1
    return judged


def main(argv=None):
    d = matrix_defaults()
    from common import version_info, ROOT
    p = argparse.ArgumentParser(prog="judge.sh", description="(Re)run the blinded judge over waves.")
    p.add_argument("--label", help="version label (default: the current plugin's)")
    p.add_argument("--plugin", default=d.get("PLUGIN_DIR") or str(ROOT / "plugin"))
    p.add_argument("--config", default=d.get("CONFIG") or None)
    p.add_argument("--wave", default="all", help="wave number or all")
    p.add_argument("--judge-model", default=d.get("JUDGE_MODEL", "opus"))
    p.add_argument("--redo", action="store_true", help="discard existing verdicts (keeps key.tsv)")
    a = p.parse_args(argv)
    label = a.label or version_info(a.plugin, a.config)[0]
    base = results_root() / label
    waves = sorted(base.glob("wave-*")) if a.wave == "all" else [base / f"wave-{a.wave}"]
    if not waves:
        print(f"no waves under {base}", file=sys.stderr)
        return 1
    for w in waves:
        if a.redo:
            for v in w.glob("judge/*/*/verdict.json"):
                v.unlink()
        n = run_wave(w, a.judge_model, tasks_dir())
        print(f"{w.name}: judged {n} pair(s)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
