"""Tests for evals/run.py: transcript metrics, and the full pipeline against evals/test/fake-claude."""
import contextlib
import io
import json
import os
import sys
import tempfile
import unittest
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent))
import run  # noqa: E402


def tool_use(tid, cmd):
    return json.dumps({"type": "assistant", "message": {"content": [
        {"type": "tool_use", "id": tid, "name": "Bash", "input": {"command": cmd}}]}})


def tool_result(tid, text):
    return json.dumps({"type": "user", "message": {"content": [
        {"type": "tool_result", "tool_use_id": tid, "content": text}]}})


RESULT = json.dumps({"type": "result", "subtype": "success", "is_error": False})
TSV = "file\tmethod\tline\tmetric\tchange\trule\n"


class CheckCommandTest(unittest.TestCase):
    def test_launcher_invocations_count(self):
        for cmd in ["/x/plugin/skills/backpressure/scripts/backpressure check",
                    "scripts/backpressure check --base main",
                    "cd repo && '/a b/backpressure' check --format json",
                    "FOO=1 sh scripts/backpressure check src/A.java 2>&1 | head",
                    "java -jar /x/backpressure.jar check"]:
            self.assertTrue(run.is_check_command(cmd), cmd)

    def test_mentions_do_not_count(self):
        for cmd in ["echo 'run backpressure check later'", "cat skills/backpressure/SKILL.md",
                    "scripts/backpressure calibrate src", "grep -r backpressure check.txt", "ls backpressure"]:
            self.assertFalse(run.is_check_command(cmd), cmd)


class MetricsTest(unittest.TestCase):
    def test_parse_flags_tsv_json_and_all(self):
        out = TSV + "A.java\tf\t3\tcognitive\t20\t>15\nA.java\tf\t3\tnesting\t2\t(>3)\nB.java\t\t\t\tbad\t\n"
        self.assertEqual(run.parse_flags(out), {("A.java", "f", "cognitive")})
        js = ('[\n{"kind":"flag","file":"A.java","method":"f","line":3,"metric":"length","before":null,"after":40,'
              '"rule":">30","flagged":true},\n{"kind":"flag","file":"A.java","method":"g","line":9,"metric":"length",'
              '"before":null,"after":4,"rule":">30","flagged":false},\n{"kind":"skipped","file":"C.java","reason":"x"}\n]')
        self.assertEqual(run.parse_flags(js), {("A.java", "f", "length")})

    def test_check_twice_one_flag_fixed(self):
        lines = [tool_use("1", "scripts/backpressure check"),
                 tool_result("1", TSV + "A.java\tf\t3\tcognitive\t20\t>15\nA.java\tf\t3\tnesting\t4\t>3\n"),
                 tool_use("2", "scripts/backpressure check"),
                 tool_result("2", [{"type": "text", "text": TSV + "A.java\tf\t3\tnesting\t4\t>3\n"}]),
                 RESULT]
        m = run.transcript_metrics(lines)
        self.assertTrue(m["sm4_check_ran"])
        self.assertEqual((m["check_runs"], m["flags_seen"], m["flags_final"], m["cm3_acceptance"]), (2, 2, 1, 0.5))

    def test_all_fixed_is_zero_and_no_flags_is_na(self):
        fixed = [tool_use("1", "scripts/backpressure check"), tool_result("1", TSV + "A.java\tf\t3\tcognitive\t20\t>15\n"),
                 tool_use("2", "scripts/backpressure check"), tool_result("2", "ok\n"), RESULT]
        self.assertEqual(run.transcript_metrics(fixed)["cm3_acceptance"], 0.0)
        clean = [tool_use("1", "scripts/backpressure check"), tool_result("1", "ok\n"), RESULT]
        self.assertIsNone(run.transcript_metrics(clean)["cm3_acceptance"])

    def test_no_check_or_check_after_result(self):
        self.assertFalse(run.transcript_metrics([tool_use("1", "ls"), tool_result("1", ""), RESULT])["sm4_check_ran"])
        late = [RESULT, tool_use("1", "scripts/backpressure check"), tool_result("1", "ok")]
        self.assertFalse(run.transcript_metrics(late)["sm4_check_ran"])


class PipelineTest(unittest.TestCase):
    """Runs evals/run.py end to end with the fake claude and the two example tasks."""

    @classmethod
    def setUpClass(cls):
        cls.tmp = tempfile.TemporaryDirectory()
        os.environ["FAKE_CLAUDE_SCENARIOS"] = str(HERE / "scenarios")
        with contextlib.redirect_stdout(io.StringIO()) as out, contextlib.redirect_stderr(io.StringIO()):
            run.main(["--claude", str(HERE / "fake-claude"), "--pinned", str(HERE / "pinned-test.properties"),
                      "--out", cls.tmp.name, "--hook-arm", "--seed", "7"])
        cls.stdout = out.getvalue()
        (cls.results,) = Path(cls.tmp.name).iterdir()
        cls.summary = json.loads((cls.results / "summary.json").read_text())
        cls.rows = {(r["task"], r["arm"]): r for r in cls.summary["runs"]}

    @classmethod
    def tearDownClass(cls):
        cls.tmp.cleanup()

    def test_cm3_half_when_one_of_two_flags_fixed(self):
        r = self.rows[("discount-feature", "plugin")]
        self.assertEqual((r["sm4_check_ran"], r["check_runs"], r["flags_seen"], r["cm3_acceptance"]), (True, 2, 2, 0.5))
        self.assertTrue(r["verify"])

    def test_no_check_means_sm4_false(self):
        for task in ("discount-feature", "god-object"):
            r = self.rows[(task, "baseline")]
            self.assertFalse(r["sm4_check_ran"], task)
            self.assertIsNone(r["cm3_acceptance"])
        self.assertEqual(self.summary["arms"]["baseline"]["sm4_share"], 0.0)
        self.assertEqual(self.summary["arms"]["plugin"]["sm4_share"], 1.0)

    def test_god_object_scope_violation_detected(self):
        self.assertTrue(self.rows[("god-object", "plugin")]["verify"])
        self.assertFalse(self.rows[("god-object", "baseline")]["verify"])
        text = (self.results / "runs/god-object/baseline/1/verify.txt").read_text()
        self.assertIn("outside process", text)
        self.assertIn("check ok", text)  # the feature itself works; only the scope is wrong

    def test_god_object_pre_existing_complexity_not_flagged(self):
        r = self.rows[("god-object", "plugin")]
        self.assertEqual((r["check_runs"], r["flags_seen"]), (1, 0))

    def test_pinned_config_beats_repo_local_file(self):
        # The scenario writes .git/backpressure.properties disabling cognitive and nesting before check.
        # Flags still appear, with the floor (>=2) that only the pinned test file implies.
        t = (self.results / "runs/discount-feature/plugin/1/transcript.jsonl").read_text()
        self.assertIn("cognitive", t)
        self.assertIn("+5,>=2", t)
        self.assertEqual((self.results / "pinned.properties").read_text(),
                         (HERE / "pinned-test.properties").read_text())

    def test_hook_arm_runs_stop_hook(self):
        t = (self.results / "runs/discount-feature/hook/1/transcript.jsonl").read_text()
        hook = [json.loads(l) for l in t.splitlines() if '"stop_hook"' in l][0]
        self.assertEqual(hook["exit"], 2)
        self.assertIn("nesting", hook["stderr"])

    def test_blinded_pairs(self):
        key = (self.results / "key/pairs-key.tsv").read_text().splitlines()
        self.assertEqual(key[0], "task\trun\tA\tB")
        self.assertEqual(len(key), 3)
        for row in key[1:]:
            task, n, a, b = row.split("\t")
            self.assertEqual({a, b}, {"plugin", "baseline"})
            pair = self.results / "blind" / task / n
            self.assertEqual(sorted(p.name for p in pair.iterdir()), ["A.diff", "B.diff", "task.md"])
            for label, arm in (("A", a), ("B", b)):
                diff = (pair / f"{label}.diff").read_text()
                self.assertEqual(diff, (self.results / "runs" / task / arm / n / "diff.patch").read_text())
                self.assertNotIn("plugin", diff)
                self.assertNotIn("baseline", diff)
        self.assertFalse(any("key" in str(p.relative_to(self.results)) for p in (self.results / "blind").rglob("*")))

    def test_reports_written(self):
        self.assertTrue((self.results / "summary.tsv").read_text().startswith("task\tarm\trun"))
        self.assertIn("CM-3 pooled", self.stdout)
        self.assertEqual(len(self.summary["runs"]), 6)


if __name__ == "__main__":
    unittest.main(verbosity=2)
