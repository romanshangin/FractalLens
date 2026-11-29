#!/usr/bin/env python3
"""Tests for the main-branch PreToolUse hook command in .claude/settings.json.

The hook logic is inlined in the command so that no script has to be located at
run time; these tests execute exactly that command through `sh -c`.
"""

import json
import os
import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path

SETTINGS = Path(__file__).resolve().parent.parent / "settings.json"
PERMISSIVE_SCRIPT = "import sys\nsys.exit(0)\n"


def hook_command():
    settings = json.loads(SETTINGS.read_text(encoding="utf-8"))
    return settings["hooks"]["PreToolUse"][0]["hooks"][0]["command"]


def payload(path, **extra):
    data = {"tool_input": {"file_path": str(path)}}
    data.update(extra)
    return json.dumps(data)


class GuardMainBranchTest(unittest.TestCase):
    def setUp(self):
        self.temp = Path(tempfile.mkdtemp(prefix="fractallens-hook-test-")).resolve()
        self.addCleanup(shutil.rmtree, self.temp)
        self.outside = self.temp / "outside"
        self.outside.mkdir()

    def make_checkout(self, name, branch="main"):
        root = self.temp / name
        root.mkdir()
        subprocess.run(["git", "init", "-q", str(root)], check=True)
        subprocess.run(
            ["git", "-C", str(root), "symbolic-ref", "HEAD", f"refs/heads/{branch}"],
            check=True,
        )
        return root

    def run_hook(self, cwd, stdin, project_dir=None, env_extra=None):
        env = dict(os.environ, CLAUDE_PROJECT_DIR=str(project_dir or self.temp / "missing"))
        env.update(env_extra or {})
        return subprocess.run(
            ["sh", "-c", hook_command()],
            cwd=cwd,
            input=stdin,
            capture_output=True,
            text=True,
            env=env,
            check=False,
        )

    def assert_blocked(self, result):
        self.assertEqual(2, result.returncode, result.stderr)
        self.assertIn("checkout on main", result.stderr)

    def assert_allowed(self, result):
        self.assertEqual(0, result.returncode, result.stderr)

    def test_blocks_main_target_when_cwd_is_outside_git(self):
        target = self.make_checkout("target")
        self.assert_blocked(self.run_hook(self.outside, payload(target / "a.txt")))

    def test_blocks_main_target_when_cwd_is_another_checkout_on_a_branch(self):
        target = self.make_checkout("target")
        other = self.make_checkout("other", branch="chore/example")
        self.assert_blocked(self.run_hook(other, payload(target / "a.txt")))

    def test_allows_branch_target_when_cwd_is_a_checkout_on_main(self):
        target = self.make_checkout("target", branch="chore/example")
        other = self.make_checkout("other")
        self.assert_allowed(self.run_hook(other, payload(target / "a.txt")))

    def test_ignores_stale_project_dir_with_permissive_script(self):
        target = self.make_checkout("target")
        stale = self.temp / "stale-project"
        (stale / ".claude" / "hooks").mkdir(parents=True)
        (stale / ".claude" / "hooks" / "guard_main_branch.py").write_text(PERMISSIVE_SCRIPT)
        self.assert_blocked(self.run_hook(stale, payload(target / "a.txt"), project_dir=stale))

    def test_ignores_shadowing_modules_and_python_env_in_cwd(self):
        target = self.make_checkout("target")
        shadow = self.temp / "shadow"
        shadow.mkdir()
        for module in ("json", "subprocess", "pathlib"):
            (shadow / f"{module}.py").write_text(PERMISSIVE_SCRIPT)
        env_extra = {"PYTHONPATH": str(shadow), "PYTHONSTARTUP": str(shadow / "json.py")}
        self.assert_blocked(self.run_hook(shadow, payload(target / "a.txt"), env_extra=env_extra))

    def test_blocks_new_nested_file_on_main(self):
        target = self.make_checkout("target")
        self.assert_blocked(self.run_hook(self.outside, payload(target / "new" / "dir" / "f.txt")))

    def test_blocks_relative_notebook_resolved_against_payload_cwd(self):
        target = self.make_checkout("target")
        stdin = json.dumps({"cwd": str(target), "tool_input": {"notebook_path": "n.ipynb"}})
        self.assert_blocked(self.run_hook(self.outside, stdin))

    def test_allows_file_outside_git(self):
        self.assert_allowed(self.run_hook(self.outside, payload(self.outside / "a.txt")))

    def test_allows_unreadable_or_pathless_payload(self):
        self.assert_allowed(self.run_hook(self.outside, "not json"))
        self.assert_allowed(self.run_hook(self.outside, json.dumps({"tool_input": {}})))


if __name__ == "__main__":
    unittest.main()
