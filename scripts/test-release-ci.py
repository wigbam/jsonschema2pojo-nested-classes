#!/usr/bin/env python3
"""Verify dispatch-only remains independent of blocking release gates."""
import importlib.util
from pathlib import Path
import subprocess
import unittest
from unittest.mock import patch

spec = importlib.util.spec_from_file_location(
    "release_ci", Path(__file__).with_name("release-ci.py"))
ci = importlib.util.module_from_spec(spec)
spec.loader.exec_module(ci)


class ReleaseCITest(unittest.TestCase):
    def test_dispatch_only_never_polls(self):
        with patch.object(ci, "gh") as gh, \
                patch.object(ci, "runs") as runs, \
                patch.object(ci.time, "sleep") as sleep:
            ci.dispatch_only("owner/repo", "sha", "main")
        self.assertEqual(gh.call_count, len(ci.WORKFLOWS))
        for workflow in ci.WORKFLOWS:
            gh.assert_any_call("workflow", "run", workflow, "--repo", "owner/repo", "--ref", "main")
        runs.assert_not_called()
        sleep.assert_not_called()

    def test_dispatch_only_attempts_all_workflows_after_failure(self):
        with patch.object(ci, "gh", side_effect=[
                subprocess.CalledProcessError(1, ["gh"]), *[""] * (len(ci.WORKFLOWS) - 1)]) as gh, \
                patch.object(ci, "runs") as runs:
            with self.assertRaisesRegex(RuntimeError, ci.WORKFLOWS[0]):
                ci.dispatch_only("owner/repo", "sha", "main")
        self.assertEqual(gh.call_count, len(ci.WORKFLOWS))
        runs.assert_not_called()

    def test_blocking_dispatch_rejects_failed_candidate(self):
        failed = {"id": 1, "event": "workflow_dispatch", "status": "completed",
                  "conclusion": "failure", "html_url": "https://example.invalid/run"}
        with patch.object(ci, "gh"), \
                patch.object(ci, "runs", side_effect=[[]] * len(ci.WORKFLOWS) + [[failed]]):
            with self.assertRaisesRegex(ValueError, "failure"):
                ci.dispatch_and_wait("owner/repo", "sha", "candidate", 10)


if __name__ == "__main__":
    unittest.main()
