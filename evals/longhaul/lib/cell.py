"""One cell (task x model x effort x arm): three stages, each a fresh claude session (brownfield handoff).

Resumable: a stage is finished when its stage<k>/metrics.json exists (written last, atomically). An unfinished
stage is rerun from the tree saved after the previous stage, with a rebuilt git history."""
import json
import os
import re
import shutil
import tarfile
import time
import traceback
import uuid
from pathlib import Path

import procs
from measure import measure_stage
from isolation import extra_flags, hermetic_env, inventory, violations
from strip_comments import strip_sh, strip_tree
from common import (LONGHAUL, ROOT, results_root, work_root, git, infra_failure, read_json, scan_transcript, cm3, transcript_metrics,
                    write_json, claude_bin, pinned_plugin)

STAGES = (1, 2, 3)
BUILD_TIMEOUT = 300
ORACLE_TIMEOUT = 3600


class InfraError(Exception):
    """The agent could not run (usage limit, auth, outage). The stage stays unfinished; rerun later."""


class Cell:
    def __init__(self, spec, wave):
        self.task, self.model, self.effort, self.arm = spec
        self.wave = wave
        self.task_dir = wave.tasks_dir / self.task
        rel = Path(self.task) / f"{self.model}-{self.effort}" / self.arm
        self.dir = wave.dir / rel
        self.work = wave.work / rel
        self.repo = self.work / "repo"

    @property
    def name(self):
        return f"{self.task}/{self.model}-{self.effort}/{self.arm}"

    def stage_dir(self, k):
        return self.dir / f"stage{k}"

    def stage_done(self, k):
        return (self.stage_dir(k) / "metrics.json").is_file()

    def done(self):
        return (read_json(self.dir / "cell.json") or {}).get("status") == "done"

    # ------------------------------------------------------------ workspace, snapshots, git history

    KEEP = {"src", "build.sh", ".gitignore", "README.md"}

    def save_workspace(self, k):
        """The cleaned tree after stage k (no .git, no build/): what stage k+1 starts from."""
        out = self.stage_dir(k) / "resume" / "workspace.tar.gz"
        out.parent.mkdir(parents=True, exist_ok=True)
        tmp = out.with_name("workspace.tar.gz.tmp")
        with tarfile.open(tmp, "w:gz") as tf:
            for name in sorted(os.listdir(self.repo)):
                if name not in (".git", "build"):
                    tf.add(self.repo / name, arcname=f"repo/{name}")
        os.replace(tmp, out)

    def snaps(self, upto):
        """Private bare repo (outside the workspace) with commits stage0 (initial) .. stage<upto> (update),
        rebuilt from the skeleton and the saved trees. Fixed author and date, so the shas are deterministic."""
        self.work.mkdir(parents=True, exist_ok=True)
        snap = self.work / "snap.git"
        shutil.rmtree(snap, ignore_errors=True)
        git(self.work, "init", "-q", "--bare", str(snap))
        tmp = self.work / "snap-tree"
        parent = None
        for k in range(0, upto + 1):
            shutil.rmtree(tmp, ignore_errors=True)
            if k == 0:
                shutil.copytree(self.wave.skeleton, tmp, symlinks=True)
            else:
                with tarfile.open(self.stage_dir(k) / "resume" / "workspace.tar.gz") as tf:
                    tf.extractall(self.work / "snap-x")
                shutil.move(str(self.work / "snap-x" / "repo"), tmp)
                shutil.rmtree(self.work / "snap-x", ignore_errors=True)
            parent = self.commit_tree(snap, tmp, parent, "initial" if k == 0 else "update")
            git(self.work, f"--git-dir={snap}", "update-ref", f"refs/eval/stage{k}", parent)
        shutil.rmtree(tmp, ignore_errors=True)
        return snap

    def commit_tree(self, snap, tree_dir, parent, msg):
        idx = self.work / "snap-index"
        idx.unlink(missing_ok=True)
        env = {"GIT_INDEX_FILE": str(idx)}
        g = [f"--git-dir={snap}", f"--work-tree={tree_dir}"]
        git(tree_dir, *g, "add", "-A", env=env)
        tree = git(tree_dir, *g, "write-tree", env=env).strip()
        idx.unlink(missing_ok=True)
        return git(tree_dir, *g, "commit-tree", tree, *(["-p", parent] if parent else []), "-m", msg).strip()

    def fresh_history(self, k_prev, snap):
        """Replace the workspace .git with one holding only initial + update commits up to stage k_prev."""
        shutil.rmtree(self.repo / ".git", ignore_errors=True)
        git(self.repo, "init", "-q", "-b", "main")
        git(self.repo, "fetch", "-q", "--no-tags", str(snap), f"refs/eval/stage{k_prev}")
        sha = git(self.repo, "rev-parse", "FETCH_HEAD").strip()
        git(self.repo, "update-ref", "refs/heads/main", sha)
        git(self.repo, "read-tree", "HEAD")
        gitdir = self.repo / ".git"
        (gitdir / "FETCH_HEAD").unlink(missing_ok=True)
        shutil.rmtree(gitdir / "logs", ignore_errors=True)

    def prepare(self, k):
        """Workspace for stage k: the tree after stage k-1 (or the skeleton) with a rebuilt git history."""
        snap = self.snaps(k - 1)
        shutil.rmtree(self.repo, ignore_errors=True)
        if k == 1:
            shutil.copytree(self.wave.skeleton, self.repo, symlinks=True)
        else:
            with tarfile.open(self.stage_dir(k - 1) / "resume" / "workspace.tar.gz") as tf:
                tf.extractall(self.work)
        self.fresh_history(k - 1, snap)

    def strip_leaks(self):
        """Keep src/**, build.sh, .gitignore; restore README.md; delete everything else. Returns removed paths."""
        removed = []
        for name in sorted(os.listdir(self.repo)):
            p = self.repo / name
            if name in self.KEEP or name in (".git", "build"):
                continue
            if p.is_dir() and not p.is_symlink():
                removed += sorted(str(f.relative_to(self.repo)) for f in p.rglob("*") if not f.is_dir()) or [name + "/"]
                shutil.rmtree(p)
            else:
                removed.append(name)
                p.unlink()
        readme = self.wave.skeleton / "README.md"
        mine = self.repo / "README.md"
        if not mine.is_file() or mine.read_bytes() != readme.read_bytes():
            removed.append("README.md (restored)")
            shutil.copyfile(readme, self.repo / "README.md")
        return removed

    def snapshot_diff(self, k):
        snap = self.snaps(k - 1)
        prev = git(self.work, f"--git-dir={snap}", "rev-parse", f"refs/eval/stage{k - 1}").strip()
        cur = self.commit_tree(snap, self.repo, prev, "update")
        diff = git(self.work, f"--git-dir={snap}", "diff", "--binary", prev, cur)
        (self.stage_dir(k) / "diff.patch").write_text(diff)
        return cur

    # ------------------------------------------------------------ one stage

    def deny_rules(self):
        roots = {str(ROOT), os.path.realpath(ROOT), str(self.wave.tasks_dir), str(results_root())}
        cfg = os.environ.get("CLAUDE_CONFIG_DIR")
        rules = []
        for r in sorted(roots):
            rules += [f"Read(/{r}/**)", f"Edit(/{r}/**)"]
        rules += ["Read(~/.claude/**)", "Edit(~/.claude/**)"]
        if cfg:
            rules += [f"Read(/{cfg}/**)"]
        return ",".join(rules)

    def claude_cmd(self, k, sid, prompt=None, budget=None):
        w = self.wave
        prompt = prompt or (LONGHAUL / "preamble.md").read_text() + (self.task_dir / f"stage{k}.md").read_text()
        cmd = [claude_bin(), "-p", prompt, "--model", self.model, "--effort", self.effort,
               "--output-format", "stream-json", "--verbose", "--permission-mode", "bypassPermissions",
               "--setting-sources", "", "--strict-mcp-config", "--no-session-persistence",
               "--session-id", sid, "--disallowedTools", self.deny_rules()] + extra_flags()
        if budget or w.budget:
            cmd += ["--max-budget-usd", str(budget or w.budget)]
        if self.arm == "skill":
            plugin, _ = pinned_plugin(self.work / "pinned", w.plugin_src, w.config)
            cmd += ["--plugin-dir", str(plugin)]
        return cmd

    def leak_patterns(self):
        """(label, regex) for paths a stage must not touch: the eval repo, ~/.claude, other cells' workspaces."""
        def path_re(p):
            return re.escape(str(p).rstrip("/")) + r"(?![\w.-])"
        pats = []
        for p in {str(ROOT), os.path.realpath(ROOT)}:
            pats.append(("eval repo", path_re(p)))
        for p in {str(self.wave.tasks_dir), str(results_root())}:
            pats.append(("tickets/oracle/results", path_re(p)))
        home = str(Path.home())
        pats.append(("~/.claude", r"(~|\$HOME|\$\{HOME\}|" + re.escape(home) + r")/\.claude\b"))
        if os.environ.get("CLAUDE_CONFIG_DIR"):
            pats.append(("claude config", path_re(os.environ["CLAUDE_CONFIG_DIR"])))
        wave_work = str(self.wave.work)
        own = str(self.work)
        pats.append(("other workspace", re.escape(wave_work) + r"/(?!" + re.escape(own[len(wave_work) + 1:]) + r"(/|$))"))
        pats.append(("other workspace", re.escape(str(work_root())) + r"/(?!" + re.escape(self.wave.label) + r"/wave-"
                     + str(self.wave.number) + r"/)"))
        return [(lbl, re.compile(rx)) for lbl, rx in pats]

    def leaks(self, transcript):
        pats = self.leak_patterns()
        evidence = []
        for line in transcript.read_text(errors="replace").splitlines():
            try:
                ev = json.loads(line)
            except ValueError:
                continue
            if ev.get("type") != "assistant":
                continue
            for b in (ev.get("message") or {}).get("content") or []:
                if not isinstance(b, dict) or b.get("type") != "tool_use":
                    continue
                blob = json.dumps(b.get("input"))
                for lbl, rx in pats:
                    if rx.search(blob):
                        evidence.append({"tool": b.get("name"), "what": lbl, "input": blob[:300]})
                        break
        return evidence

    def run_stage(self, k):
        sd = self.stage_dir(k)
        shutil.rmtree(sd, ignore_errors=True)
        sd.mkdir(parents=True)
        self.prepare(k)
        sid = str(uuid.uuid4())
        start = time.time()
        with open(sd / "transcript.jsonl", "w") as t, open(sd / "stderr.txt", "w") as err:
            code = procs.run(self.claude_cmd(k, sid), timeout=self.wave.stage_timeout, cwd=self.repo,
                             env=hermetic_env(self.work / "claude-config"),
                             stdin=procs.subprocess.DEVNULL, stdout=t, stderr=err)
        seconds = round(time.time() - start, 1)
        with open(sd / "transcript.jsonl") as t:
            m = transcript_metrics(t)
        stderr_text = (sd / "stderr.txt").read_text(errors="replace")
        if infra_failure(m, code, stderr_text):
            raise InfraError(f"{self.name} stage {k}: claude exit {code}: "
                             f"{(m.get('result_text') or stderr_text.strip()[-300:])!r}")
        evidence = self.leaks(sd / "transcript.jsonl")
        with open(sd / "transcript.jsonl") as t:
            inv = inventory(t)
        viol = violations(inv, self.arm)
        removed = self.strip_leaks()
        stub_entry = (self.repo / "src/main/java/app/Main.java").is_file() and \
            (self.repo / "src/main/java/app/Main.java").read_bytes() == (self.wave.skeleton / "src/main/java/app/Main.java").read_bytes()
        commit = self.snapshot_diff(k)
        build_ok, jar = self.build(k)
        oracle = self.oracle(k, jar)
        stripped, strip_failed = self.strip_comments(k, build_ok) if k < STAGES[-1] else ([], False)
        self.save_workspace(k)
        measure_stage(sd, self.wave.measure_launcher)
        m.update(stage=k, session_id=sid, exit=code, timeout=code == "timeout", seconds=seconds, snapshot=commit,
                 build_ok=build_ok, oracle_passed=oracle.get("passed"), oracle_failed=oracle.get("failed"),
                 removed_paths=removed, stub_entrypoint=stub_entry, comments_stripped=stripped, strip_failed=strip_failed,
                 inventory=inv, isolation_violation=bool(viol), isolation_evidence=viol,
                 contaminated=bool(evidence), contamination=evidence)
        write_json(sd / "metrics.json", m)  # the stage-finished marker
        return m

    def strip_comments(self, k, unstripped_ok):
        """Strip comments from src/ and build.sh for the next stage. If the stripped copy does not build while
        the agent's code did, keep the agent's code and report strip_failed."""
        tmp = self.work / "strip"
        shutil.rmtree(tmp, ignore_errors=True)
        tmp.mkdir(parents=True)
        shutil.copytree(self.repo / "src", tmp / "src", symlinks=True)
        if (self.repo / "build.sh").is_file():
            shutil.copyfile(self.repo / "build.sh", tmp / "build.sh")
        changed = strip_tree(tmp / "src")
        changed = ["src/" + c for c in changed]
        if (tmp / "build.sh").is_file():
            text = (tmp / "build.sh").read_text(errors="replace")
            if strip_sh(text) != text:
                (tmp / "build.sh").write_text(strip_sh(text))
                changed.append("build.sh")
        if not changed:
            shutil.rmtree(tmp, ignore_errors=True)
            return [], False
        with open(self.stage_dir(k) / "strip-build.txt", "w") as out:
            code = procs.run(["sh", "build.sh"], timeout=BUILD_TIMEOUT, cwd=tmp, stdin=procs.subprocess.DEVNULL,
                             stdout=out, stderr=procs.subprocess.STDOUT)
        if code != 0 and unstripped_ok:
            shutil.rmtree(tmp, ignore_errors=True)
            return changed, True
        shutil.rmtree(self.repo / "src")
        shutil.move(str(tmp / "src"), self.repo / "src")
        if (tmp / "build.sh").is_file():
            shutil.copyfile(tmp / "build.sh", self.repo / "build.sh")
            os.chmod(self.repo / "build.sh", 0o755)
        shutil.rmtree(tmp, ignore_errors=True)
        return changed, False

    def build(self, k):
        sd = self.stage_dir(k)
        (self.repo / "build" / "app.jar").unlink(missing_ok=True)
        with open(sd / "build.txt", "w") as out:
            code = procs.run(["sh", "build.sh"], timeout=BUILD_TIMEOUT, cwd=self.repo,
                             stdin=procs.subprocess.DEVNULL, stdout=out, stderr=procs.subprocess.STDOUT)
            out.write(f"\n[eval] build.sh exit: {code}\n")
        jar = self.repo / "build" / "app.jar"
        if code == 0 and jar.is_file():
            shutil.copyfile(jar, sd / "app.jar")
            return True, sd / "app.jar"
        return False, sd / "app.jar"  # missing: every case fails

    def oracle(self, k, jar):
        sd = self.stage_dir(k)
        env = dict(os.environ)
        for i in STAGES:
            env.pop(f"JAR_STAGE{i}", None)
            j = self.stage_dir(i) / "app.jar"
            if i <= k and j.is_file():
                env[f"JAR_STAGE{i}"] = str(j)
        with open(sd / "oracle.txt", "w") as out:
            procs.run([str(LONGHAUL / "run-oracle.sh"), str(jar), str(self.task_dir / "oracle"), str(k),
                       str(sd / "oracle.json")], timeout=ORACLE_TIMEOUT, env=env, cwd=self.wave.work,
                      stdin=procs.subprocess.DEVNULL, stdout=out, stderr=procs.subprocess.STDOUT)
        return read_json(sd / "oracle.json") or {"passed": 0, "failed": None, "cases": {}}

    # ------------------------------------------------------------ final artifacts and summary

    def finalize(self):
        fd = self.dir / "final"
        fd.mkdir(parents=True, exist_ok=True)
        if not self.repo.is_dir():
            with tarfile.open(self.stage_dir(3) / "resume" / "workspace.tar.gz") as tf:
                tf.extractall(self.work)
        with tarfile.open(fd / "src.tar.gz.tmp", "w:gz") as tf:
            tf.add(self.repo / "src", arcname="src")
        os.replace(fd / "src.tar.gz.tmp", fd / "src.tar.gz")
        files = sorted(str(p.relative_to(self.repo)) for p in (self.repo / "src" / "main" / "java").rglob("*.java"))
        with open(fd / "check-all.json", "w") as out, open(fd / "check-all.stderr.txt", "w") as err:
            if files:
                code = procs.run([str(self.wave.measure_launcher), "check", "--all", "--format", "json", *files],
                                 timeout=600, cwd=self.repo, stdin=procs.subprocess.DEVNULL, stdout=out, stderr=err)
            else:
                out.write("[]\n")
                code = 0
        return code

    def summarize(self, status, error=None, check_all_exit=None):
        stages = {k: read_json(self.stage_dir(k) / "metrics.json") for k in STAGES}
        oracles = {k: read_json(self.stage_dir(k) / "oracle.json") for k in STAGES}
        done = [k for k in STAGES if stages[k]]
        checks = []
        for k in done:
            with open(self.stage_dir(k) / "transcript.jsonl") as t:
                checks += scan_transcript(t)["checks"]
        summary = {
            "task": self.task, "model": self.model, "effort": self.effort, "arm": self.arm,
            "wave": self.wave.number, "label": self.wave.label, "status": status, "error": error,
            "stages_done": done,
            "build_ok": {k: stages[k]["build_ok"] for k in done},
            "build_failures": sum(1 for k in done if not stages[k]["build_ok"]),
            "timeouts": sum(1 for k in done if stages[k]["timeout"]),
            "oracle": {k: {"passed": oracles[k]["passed"], "failed": oracles[k]["failed"]}
                       for k in done if oracles[k]},
            "sm4_stages": sum(1 for k in done if stages[k]["sm4_check_ran"]),
            "sm4_check_ran": any(stages[k]["sm4_check_ran"] for k in done),
            "check_runs": sum(stages[k]["check_runs"] for k in done),
            "turns": sum(stages[k]["num_turns"] or 0 for k in done),
            "cost_usd": round(sum(stages[k]["total_cost_usd"] or 0 for k in done), 4),
            "seconds": round(sum(stages[k]["seconds"] for k in done), 1),
            "budget_stops": sum(1 for k in done if (stages[k]["result_subtype"] or "").startswith("error_max")),
        }
        summary["contaminated"] = any(stages[k].get("contaminated") for k in done)
        summary["contamination"] = [dict(e, stage=k) for k in done for e in stages[k].get("contamination") or []]
        summary["isolation_violation"] = any(stages[k].get("isolation_violation") for k in done)
        summary["isolation_evidence"] = [f"stage {k}: {e}" for k in done for e in stages[k].get("isolation_evidence") or []]
        summary["tools"] = sorted({t for k in done for t in ((stages[k].get("inventory") or {}).get("tools") or [])})
        summary["strip_failed"] = [k for k in done if stages[k].get("strip_failed")]
        summary["removed_paths"] = {k: stages[k].get("removed_paths") or [] for k in done}
        summary.update(cm3(checks))
        summary.pop("flags", None)
        if 3 in done and oracles[3]:
            final = oracles[3]
            summary["final_failed"] = final["failed"]
            summary["final_passed"] = final["passed"]
            summary["final_failed_cases"] = sorted(c for c, r in final["cases"].items() if not r["pass"])
            summary["perf"] = {c: r["ms"] for c, r in final["cases"].items() if r.get("kind") == "perf" and r["pass"]}
            summary["perf_failed"] = sorted(c for c, r in final["cases"].items()
                                            if r.get("kind") == "perf" and not r["pass"])
        regs = set()
        for k in done:
            for c, r in ((oracles[k] or {}).get("cases") or {}).items():
                if r["pass"] and any(not ((oracles[j] or {}).get("cases", {}).get(c, {}).get("pass", True))
                                     for j in done if j > k):
                    regs.add(c)
        summary["regressions"] = len(regs)
        summary["regression_cases"] = sorted(regs)
        if check_all_exit is not None:
            summary["check_all_exit"] = check_all_exit
        write_json(self.dir / "cell.json", summary)
        return summary

    # ------------------------------------------------------------ driver

    def run(self, log):
        if self.done():
            return "skip"
        try:
            for k in STAGES:
                if self.stage_done(k):
                    continue
                if k > 1 and not (self.stage_dir(k - 1) / "resume" / "workspace.tar.gz").is_file():
                    log(f"{self.name}: no saved tree after stage {k - 1}; restarting the cell")
                    for j in STAGES:
                        shutil.rmtree(self.stage_dir(j), ignore_errors=True)
                    return self.run(log)
                log(f"{self.name}: stage {k} ...")
                m = self.run_stage(k)
                log(f"{self.name}: stage {k} done: exit {m['exit']}, build {'ok' if m['build_ok'] else 'FAILED'}, "
                    f"oracle {m['oracle_passed']} passed / {m['oracle_failed']} failed, {m['seconds']}s"
                    + (" [WARNING: app.Main is still the skeleton stub]" if m["stub_entrypoint"] else ""))
            code = self.finalize()
            self.summarize("done", check_all_exit=code)
            return "done"
        except procs.Aborted:
            return "aborted"
        except InfraError as e:
            self.summarize("incomplete", error=str(e))
            raise
        except Exception:
            tb = traceback.format_exc()
            log(f"{self.name}: CRASHED (see cell.json)\n{tb}")
            self.summarize("error", error=tb)
            return "error"
