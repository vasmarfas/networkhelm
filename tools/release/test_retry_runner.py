import os
import sys
import unittest
from unittest.mock import mock_open, patch

import retry_runner as retry


class RetryRunnerTest(unittest.TestCase):
    def setUp(self):
        self.release = dict(id=45, run_attempt=1, status="completed", conclusion="failure", path=retry.RELEASE,
                            head_branch="master", workflow_id=7)
        self.ios = dict(id=12, name="Build iOS / IPA", conclusion="cancelled", runner_id=0, runner_name="",
                        steps=[], check_run_url="checks/12")
        self.gate = dict(id=13, name="Builds ready", conclusion="failure", runner_id=9, check_run_url="checks/13")
        self.jobs = [self.ios, self.gate, dict(conclusion="success"), dict(conclusion="skipped")]
        self.messages = {
            12: [retry.NOT_ACQUIRED],
            13: ["Process completed with exit code 1.", "nothing is published, not done: ios abandoned"],
        }
        self.latest = 45
        self.enterContext(patch.object(retry, "api", self.api))

    def api(self, path):
        if path == "actions/runs/45":
            return self.release
        if path.startswith("actions/workflows/7/runs?"):
            return {"workflow_runs": [{"id": self.latest}]}
        if path.startswith("actions/runs/45/attempts/"):
            return {"total_count": len(self.jobs), "jobs": self.jobs}
        if path.startswith("check-runs/"):
            return [dict(message=text, annotation_level="failure") for text in self.messages[int(path.split("/")[1])]]
        self.fail(path)

    def test_release_gate_only_reports_the_missing_runner(self):
        self.assertEqual(retry.retry_path(self.release, 1), "actions/jobs/12/rerun")
        self.messages[13].append("signature check failed")
        self.assertIsNone(retry.retry_path(self.release, 1))
        self.messages[13] = ["nothing is published, not done: android abandoned"]
        self.assertIsNone(retry.retry_path(self.release, 1))

    def test_ci_only_retries_the_unassigned_job(self):
        self.release["path"] = retry.CI
        self.jobs.remove(self.gate)
        self.assertEqual(retry.retry_path(self.release, 1), "actions/jobs/12/rerun")
        self.jobs.append(dict(self.ios, id=23, check_run_url="checks/23"))
        self.messages[23] = [retry.NOT_ACQUIRED]
        self.assertEqual(retry.retry_path(self.release, 1), "actions/runs/45/rerun-failed-jobs")
        self.messages[23] = ["The operation was canceled."]
        self.assertIsNone(retry.retry_path(self.release, 1))

    def test_no_retry_for_unrelated_failures_or_started_jobs(self):
        for change in (dict(runner_id=1), dict(runner_name="host"), dict(steps=["Set up job"]), dict(conclusion="timed_out")):
            with self.subTest(change=change), patch.dict(self.ios, change):
                self.assertIsNone(retry.retry_path(self.release, 1))
        for messages in ([], ["The operation was canceled."], [retry.NOT_ACQUIRED, "Compilation failed"]):
            self.messages[12] = messages
            self.assertIsNone(retry.retry_path(self.release, 1))

    def test_seven_attempts_including_the_first(self):
        for attempt in range(1, 9):
            self.release["run_attempt"] = attempt
            self.assertEqual(bool(retry.retry_path(self.release, attempt)), attempt < 7)
            self.assertIsNone(retry.retry_path(self.release, attempt - 1))

    def test_request_and_notification_flag(self):
        with (patch.object(sys, "argv", ["retry_runner.py", "45", "1", "--retry"]),
              patch.dict(os.environ, GITHUB_REPOSITORY="owner/repo", GITHUB_OUTPUT="output"),
              patch("builtins.open", mock_open()) as output, patch.object(retry.subprocess, "run") as post):
            retry.main()
            post.assert_called_once_with(["gh", "api", "--method", "POST", "repos/owner/repo/actions/jobs/12/rerun"], check=True)
            output().write.assert_any_call("retried=true")

    def test_stale_or_cancelled_run_cannot_restart(self):
        with patch.object(sys, "argv", ["retry_runner.py", "45", "1", "--retry"]), patch.object(retry.subprocess, "run") as post:
            self.latest = 46
            retry.main()
            self.latest = 45
            self.release["conclusion"] = "cancelled"
            retry.main()
            post.assert_not_called()


if __name__ == "__main__":
    unittest.main()
