"""Verify that the staged Kotlin negative control fails only as intended."""

import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

HERE = str(Path(__file__).resolve().parent)
if HERE not in sys.path:
    sys.path.insert(0, HERE)

import check


class NullabilityTest(unittest.TestCase):
    def setUp(self):
        scratch = tempfile.TemporaryDirectory()
        self.addCleanup(scratch.cleanup)
        self.project = Path(scratch.name)
        self.source = self.project / "client/src/core/java/InvalidNulls.kt"
        self.source.parent.mkdir(parents=True)
        self.sink = (
            f"e: {self.source.as_uri()}:10:5 [RETURN_TYPE_MISMATCH] "
            "Return type mismatch: expected 'WorkloadHintSink', actual 'WorkloadHintSink?'."
        )
        self.spec = (
            f"e: {self.source.as_uri()}:13:30 [NULL_FOR_NONNULL_TYPE] "
            "Null cannot be a value of a non-null type 'WorkingRangeSpec'."
        )

    FAILURE = "\n* What went wrong:\nExecution failed for task ':client:compileCoreReleaseKotlin'.\n"

    def run_compilation(self, diagnostics, code=1, failure=FAILURE):
        error = subprocess.CalledProcessError(code, "gradle", output=diagnostics + failure)
        with patch("check.gradle", side_effect=error) as gradle:
            check.verify_nullability(self.project, self.project / "repo", "trial", True)
        gradle.assert_called_once_with(
            self.project, True, "-PparchmentVersion=trial", "-PparchmentApi=candidate",
            f"-Pstaged={(self.project / 'repo').as_uri()}", ":client:compileCoreReleaseKotlin",
        )

    def test_accepts_both_expected_diagnostics_in_either_order(self):
        for first, second in ((self.sink, self.spec), (self.spec, self.sink)):
            with self.subTest(first=first):
                self.run_compilation(f"> Task :client:compileCoreReleaseKotlin FAILED\n{first}\n{second}")
        fixture = check.HERE / "contracts/test/parchment/upgrade/InvalidNulls.kt"
        self.assertEqual(self.source.read_bytes(), fixture.read_bytes())

    def test_rejects_accidentally_accepted_nulls(self):
        with patch("check.gradle"), self.assertRaisesRegex(ValueError, "accepted"):
            check.verify_nullability(self.project, self.project / "repo", "trial", False)

    def test_propagates_incomplete_or_unrelated_failures(self):
        both = self.sink + "\n" + self.spec
        for output in (
            "", self.sink, self.spec, both + "\ne: Unrelated error",
            both + "\n" + self.sink, both.replace("10:5", "12:5"),
            both.replace("13:30", "13:29"),
            both.replace("RETURN_TYPE_MISMATCH", "UNRESOLVED_REFERENCE"),
            both.replace("InvalidNulls.kt", "Other.kt"),
            both.replace("WorkloadHintSink?", "String?"),
            both.replace("WorkingRangeSpec", "Int"),
        ):
            with self.subTest(output=output), self.assertRaises(subprocess.CalledProcessError):
                self.run_compilation(output)

    def test_propagates_extra_gradle_failures_and_incomplete_logs(self):
        for failure in ("", self.FAILURE * 2, self.FAILURE.replace("compileCoreReleaseKotlin", "dex")):
            with self.subTest(failure=failure), self.assertRaises(subprocess.CalledProcessError):
                self.run_compilation(self.sink + "\n" + self.spec, failure=failure)

    def test_propagates_process_termination_even_after_expected_diagnostics(self):
        with self.assertRaises(subprocess.CalledProcessError):
            self.run_compilation(self.sink + "\n" + self.spec, -9)
