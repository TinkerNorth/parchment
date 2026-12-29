# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Unit tests for parchment_verify.gradle_runner retries and SDK discovery."""

from __future__ import annotations

from pathlib import Path
import random
import subprocess
import tempfile
import unittest
from unittest.mock import patch

from parchment_verify.gradle_runner import (
    find_apkanalyzer,
    find_d8,
    is_maven_central_retryable_failure,
    jittered_backoff_seconds,
    read_gradle_property,
    read_version_name,
    run_gradle,
)


MAVEN_429 = """* What went wrong:
   > Could not GET 'https://repo.maven.apache.org/maven2/foo/bar/1.0/bar-1.0.pom'.
      > Received status code 429 from server: Too Many Requests
* Try:"""

MAVEN_503 = """* What went wrong:
   > Could not HEAD 'https://repo.maven.apache.org/maven2/foo/bar/1.0/bar-1.0.pom'.
      > Received status code 503 from server: Service Unavailable
* Try:"""

COMPILE_FAIL = "* What went wrong:\nExecution failed for task ':library:compileDebugJavaWithJavac'.\n* Try:"


class GradleRunnerTest(unittest.TestCase):
    def test_retryable_failure_classification_is_strict(self) -> None:
        self.assertTrue(is_maven_central_retryable_failure(MAVEN_429))
        self.assertTrue(is_maven_central_retryable_failure(MAVEN_503))
        self.assertFalse(is_maven_central_retryable_failure(COMPILE_FAIL))
        self.assertFalse(is_maven_central_retryable_failure(MAVEN_429.replace("429", "403")))
        self.assertFalse(is_maven_central_retryable_failure(MAVEN_429.replace("repo.maven.apache.org", "evil.example")))
        self.assertFalse(
            is_maven_central_retryable_failure(MAVEN_429.replace("* Try:", "   > There were failing tests.\n* Try:"))
        )

    def test_jittered_backoff_is_bounded_and_exponential(self) -> None:
        rng = random.Random(42)
        d1 = jittered_backoff_seconds(1, base_delay=20.0, max_delay=100.0, jitter_ratio=0.25, rng=rng)
        d2 = jittered_backoff_seconds(2, base_delay=20.0, max_delay=100.0, jitter_ratio=0.25, rng=rng)
        d5 = jittered_backoff_seconds(5, base_delay=20.0, max_delay=100.0, jitter_ratio=0.25, rng=rng)
        self.assertGreaterEqual(d1, 15.0)
        self.assertLessEqual(d1, 25.0)
        self.assertGreaterEqual(d2, 30.0)
        self.assertLessEqual(d2, 50.0)
        self.assertGreaterEqual(d5, 75.0)
        self.assertLessEqual(d5, 125.0)

    def test_run_gradle_retries_on_429_and_5xx_and_fails_fast_on_compile_error(self) -> None:
        sleeps: list[float] = []
        outcomes = [
            subprocess.CompletedProcess(["./gradlew"], 1, "", MAVEN_429),
            subprocess.CompletedProcess(["./gradlew"], 1, "", MAVEN_503),
            subprocess.CompletedProcess(["./gradlew"], 0, "BUILD SUCCESSFUL\n", ""),
        ]
        with patch("parchment_verify.gradle_runner.subprocess.run", side_effect=outcomes) as mock_run:
            res = run_gradle(
                Path("/repo"),
                Path("/repo"),
                [":bom:publishToMavenLocal"],
                capture_output=True,
                max_attempts=3,
                base_delay=10.0,
                sleep=sleeps.append,
                rng=random.Random(7),
            )
        self.assertEqual(res.returncode, 0)
        self.assertEqual(mock_run.call_count, 3)
        self.assertEqual(len(sleeps), 2)

        # Non-transient compile failure must NOT retry.
        sleeps.clear()
        with (
            patch(
                "parchment_verify.gradle_runner.subprocess.run",
                side_effect=[subprocess.CompletedProcess(["./gradlew"], 1, "", COMPILE_FAIL)],
            ) as mock_run,
            self.assertRaises(subprocess.CalledProcessError),
        ):
            run_gradle(
                Path("/repo"),
                Path("/repo"),
                ["assembleRelease"],
                capture_output=True,
                max_attempts=3,
                sleep=sleeps.append,
            )
        self.assertEqual(mock_run.call_count, 1)
        self.assertEqual(sleeps, [])

    def test_gradle_properties_and_sdk_discovery(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            (root / "gradle.properties").write_text("GROUP=mobi.parchment\nVERSION_NAME=3.1.0\n", encoding="utf-8")
            self.assertEqual(read_version_name(root), "3.1.0")
            self.assertEqual(read_gradle_property(root, "GROUP"), "mobi.parchment")

            sdk = root / "sdk"
            tool = sdk / "cmdline-tools/latest/bin/apkanalyzer"
            tool.parent.mkdir(parents=True)
            tool.write_text("#!/bin/sh\n", encoding="utf-8")
            d8_old = sdk / "build-tools/34.0.0/d8"
            d8_new = sdk / "build-tools/36.0.0/d8"
            for p in (d8_old, d8_new):
                p.parent.mkdir(parents=True)
                p.write_text("#!/bin/sh\n", encoding="utf-8")
            with (
                patch("parchment_verify.gradle_runner.shutil.which", return_value=None),
                patch("parchment_verify.gradle_runner.Path.home", return_value=root),
                patch.dict("os.environ", {"ANDROID_HOME": str(sdk)}, clear=True),
            ):
                self.assertEqual(find_apkanalyzer(), str(tool))
                self.assertEqual(find_d8(), d8_new)


if __name__ == "__main__":
    unittest.main()
