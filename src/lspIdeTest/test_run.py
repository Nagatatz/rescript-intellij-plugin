"""Regression tests for the real-IDE controller's evidence checks."""

import tempfile
import unittest
from pathlib import Path

from run import collect, verify_trace


class EvidenceTest(unittest.TestCase):
    events = [
        "opened", "broken", "syntax error", "restored", "cleared", "prefix",
        "completion", "definition", "library opened", "annotation",
    ]

    def test_rejects_every_missing_event(self):
        verify_trace(self.events)
        for index, event in enumerate(self.events):
            with self.subTest(index=index, event=event), self.assertRaises(RuntimeError):
                verify_trace(self.events[:index] + self.events[index + 1:])

    def test_initial_clear_does_not_count_as_recovery(self):
        with self.assertRaises(RuntimeError):
            verify_trace(["opened", "cleared", "broken", "syntax error", "restored", *self.events[5:]])

    def test_unrelated_edit_and_late_clear_cannot_stand_in_for_restoring_main(self):
        with self.assertRaises(RuntimeError):
            verify_trace([*self.events[:3], "unexpected edit", "cleared", *self.events[5:]])
        with self.assertRaises(RuntimeError):
            verify_trace([*self.events[:4], "unexpected edit", *self.events[4:]])

    def test_collect_limits_and_redacts_idea_diagnostics(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / "log").mkdir()
            (root / "log/idea.log").write_text(
                "other data\nStarting ReScript Language Server from: /private\n"
                + "java.lang.AssertionError: private message\n" * 200
            )
            collect(root, root)
            lines = (root / "idea.log").read_text().splitlines()
            self.assertEqual(lines, ["java.lang.AssertionError"] * 100)


if __name__ == "__main__":
    unittest.main()
