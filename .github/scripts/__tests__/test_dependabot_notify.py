# /// script
# dependencies = ["PyYAML==6.0.3"]
# ///
"""Exercise the exact notification steps offline. Run with uv run --script <file>."""

import json
import os
from pathlib import Path
import subprocess
import tempfile
import unittest

import yaml

WORKFLOWS = Path(__file__).resolve().parents[2] / "workflows"
REPO = "example/repo"
SHA = "a" * 40


def workflow(name):
    return yaml.load((WORKFLOWS / name).read_text(), Loader=yaml.BaseLoader)


SOURCE = workflow("dependabot-pr.yml")
NOTIFIER = workflow("dependabot-discord-notify.yml")
IDENTIFY = SOURCE["jobs"]["identify"]["steps"][0]["run"]
CONFIRM, SEND = (step["run"] for step in NOTIFIER["jobs"]["notify"]["steps"])


class NotificationTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        self.pr = {
            "number": 9,
            "user": {"login": "dependabot[bot]"},
            "state": "open",
            "head": {"repo": {"full_name": REPO}, "sha": SHA},
            "base": {"repo": {"full_name": REPO}},
            "title": 'Bump "lib" $(touch injected) `touch injected`\n@everyone',
            "html_url": "https://example.invalid/pull/9",
        }
        self.run_event = {"workflow_run": {"head_sha": SHA, "pull_requests": [{"number": 9}]}}
        self.output = self.root / "output"
        self.delivery = self.root / "delivery"

    def step(self, script, event, **extra):
        event_file = self.root / "event"
        event_file.write_text(json.dumps(event))
        self.output.write_text("")
        # Replace both network commands. The subprocess inherits no credentials.
        stubs = """
gh() {
  [[ "$*" == "api repos/example/repo/pulls/9" ]] || return 8
  [[ -z ${API_FAILURE:-} ]] || return 9
  printf '%s' "$RESPONSE"
}
curl() {
  [[ -z ${POST_FAILURE:-} ]] || return 22
  [[ "${!#}" == "https://example.invalid/test" ]] || return 8
  while (( $# > 0 )); do
    if [[ $1 == --data-binary ]]; then printf '%s' "$2" >> delivery; return; fi
    shift
  done
  return 8
}
"""
        return subprocess.run(
            ["bash", "-c", stubs + script],
            cwd=self.root,
            env=dict(
                PATH=os.environ["PATH"],
                GITHUB_REPOSITORY=REPO,
                GITHUB_EVENT_PATH=str(event_file),
                GITHUB_OUTPUT=str(self.output),
                RESPONSE=json.dumps(self.pr),
                **extra,
            ),
            capture_output=True,
            text=True,
        )

    def test_workflow_boundaries(self):
        self.assertEqual(SOURCE["on"], {"pull_request": {"types": ["opened", "reopened"]}})
        self.assertEqual(SOURCE["permissions"], {})
        self.assertEqual(NOTIFIER["permissions"], {"pull-requests": "read"})
        self.assertEqual(NOTIFIER["on"]["workflow_run"]["workflows"], [SOURCE["name"]])
        self.assertEqual(NOTIFIER["on"]["workflow_run"]["types"], ["completed"])
        for expected in ("conclusion == 'success'", "event == 'pull_request'", "dependabot-pr.yml",
                         "head_repository.full_name == github.repository", "run_attempt == 1"):
            self.assertIn(expected, NOTIFIER["jobs"]["notify"]["if"])
        self.assertNotIn("secrets.", str(SOURCE))
        self.assertNotIn("uses", str([SOURCE, NOTIFIER]))
        self.assertEqual(NOTIFIER["jobs"]["notify"]["steps"][1]["if"], "steps.confirm.outputs.payload != ''")

    def test_pr_event(self):
        for action in ("opened", "reopened", "synchronize"):
            result = self.step(IDENTIFY, {"action": action, "pull_request": self.pr})
            self.assertEqual(result.returncode == 0, action != "synchronize")
        self.pr["head"]["repo"]["full_name"] = "fork/repo"
        self.assertNotEqual(self.step(IDENTIFY, {"action": "opened", "pull_request": self.pr}).returncode, 0)

    def test_payload_round_trip(self):
        self.step(CONFIRM, self.run_event).check_returncode()
        line, = self.output.read_text().splitlines()
        self.assertTrue(line.startswith("payload="))
        payload = line.removeprefix("payload=")
        self.step(SEND, {}, PAYLOAD=payload, DISCORD_WEBHOOK_URL="https://example.invalid/test").check_returncode()
        message = json.loads(self.delivery.read_text())
        self.assertEqual(message["embeds"][0]["title"], self.pr["title"])
        self.assertEqual(message["allowed_mentions"]["parse"], [])
        self.assertFalse((self.root / "injected").exists())

    def test_reject_unrelated_and_stale_prs(self):
        changes = [
            {"user": {"login": "contributor"}}, {"state": "closed"}, {"number": 8},
            {"base": {"repo": {"full_name": "fork/repo"}}},
            {"head": {"repo": {"full_name": "fork/repo"}, "sha": SHA}},
            {"head": {"repo": {"full_name": REPO}, "sha": "b" * 40}},
        ]
        original = self.pr
        for change in changes:
            self.pr = {**original, **change}
            self.step(CONFIRM, self.run_event).check_returncode()
            self.assertEqual(self.output.read_text(), "")

    def test_missing_or_ambiguous_number(self):
        for prs in ([], [{"number": 9}, {"number": 10}], [{"number": "../other"}]):
            self.run_event["workflow_run"]["pull_requests"] = prs
            self.step(CONFIRM, self.run_event, API_FAILURE="1").check_returncode()
            self.assertEqual(self.output.read_text(), "")

    def test_errors(self):
        self.assertNotEqual(self.step(CONFIRM, self.run_event, API_FAILURE="1").returncode, 0)
        self.step(SEND, {}, DISCORD_WEBHOOK_URL="").check_returncode()
        self.assertFalse(self.delivery.exists())
        result = self.step(SEND, {}, PAYLOAD="{}", DISCORD_WEBHOOK_URL="https://example.invalid/test", POST_FAILURE="1")
        self.assertEqual(result.returncode, 22)
        self.assertNotIn("example.invalid", result.stdout + result.stderr)


if __name__ == "__main__":
    unittest.main()
