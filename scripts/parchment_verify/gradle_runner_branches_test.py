# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Branch-coverage tests for parchment_verify.gradle_runner SDK discovery and retry logic."""

from __future__ import annotations

import io
from pathlib import Path
import random
import subprocess
import tempfile
import unittest
from unittest.mock import patch

from parchment_verify import gradle_runner as gr


class GradleRunnerBranchesTest(unittest.TestCase):
    def setUp(self) -> None:
        scratch = tempfile.TemporaryDirectory()
        self.addCleanup(scratch.cleanup)
        self.root = Path(scratch.name)

    def test_properties_catalog_and_sdk_root_discovery(self) -> None:
        with self.assertRaises(FileNotFoundError):
            gr.read_gradle_property(self.root, "VERSION_NAME")
        (self.root / "gradle.properties").write_text("OTHER=1\n", encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "VERSION_NAME not found"):
            gr.read_version_name(self.root)

        (self.root / "gradle").mkdir()
        (self.root / "gradle/libs.versions.toml").write_text('[versions]\nkotlin = "2.1.0"\n', encoding="utf-8")
        self.assertEqual(gr.read_kotlin_versions(self.root), {"kotlin": "2.1.0"})
        (self.root / "examples/compose/gradle").mkdir(parents=True)
        (self.root / "examples/compose/gradle/libs.versions.toml").write_text(
            '[versions]\nkotlin = "2.2.0"\n', encoding="utf-8"
        )
        self.assertEqual(gr.read_kotlin_versions(self.root), {"kotlin": "2.2.0"})

        self.assertIsNone(gr.read_sdk_dir_from_local_properties(None))
        self.assertIsNone(gr.read_sdk_dir_from_local_properties(self.root))
        (self.root / "local.properties").write_text("# comment\n! bang\nother=1\n", encoding="utf-8")
        self.assertIsNone(gr.read_sdk_dir_from_local_properties(self.root))
        (self.root / "local.properties").write_text("sdk.dir=C\\:\\\\Android\\\\Sdk\n", encoding="utf-8")
        self.assertEqual(gr.read_sdk_dir_from_local_properties(self.root), Path("C:\\Android\\Sdk"))

        with patch.dict("os.environ", {"ANDROID_HOME": "/sdk/a", "ANDROID_SDK_ROOT": "/sdk/b"}, clear=True):
            roots = gr.sdk_roots(self.root, include_defaults=True)
            self.assertEqual(roots[:3], (Path("/sdk/a"), Path("/sdk/b"), Path("C:\\Android\\Sdk")))

    def test_tool_finders_cover_explicit_path_sdk_and_missing_branches(self) -> None:
        sdk = self.root / "sdk"
        d8_old = sdk / "build-tools/34.0.0/d8"
        d8_new = sdk / "build-tools/36.1.0/d8"
        apk_an = sdk / "cmdline-tools/latest/bin/apkanalyzer"
        adb = sdk / "platform-tools/adb"
        jar_35 = sdk / "platforms/android-35/android.jar"
        jar_ext = sdk / "platforms/android-36.1/android.jar"
        jar_prev = sdk / "platforms/android-Baklava/android.jar"
        java_home = self.root / "jdk"
        javap = java_home / "bin/javap"
        javac = java_home / "bin/javac"
        for p in (d8_old, d8_new, apk_an, adb, jar_35, jar_ext, jar_prev, javap, javac):
            p.parent.mkdir(parents=True, exist_ok=True)
            p.write_text("", encoding="utf-8")

        # Explicit valid & missing paths
        self.assertEqual(gr.find_d8(d8_old), d8_old)
        with self.assertRaises(FileNotFoundError):
            gr.find_d8(self.root / "no-d8")
        self.assertEqual(gr.find_apkanalyzer(apk_an), str(apk_an))
        with self.assertRaises(ValueError):
            gr.find_apkanalyzer(self.root / "no-aa")
        self.assertEqual(gr.find_adb(adb), str(adb))
        with self.assertRaises(ValueError):
            gr.find_adb(self.root / "no-adb")
        self.assertEqual(gr.find_javap(javap), str(javap))
        with self.assertRaises(ValueError):
            gr.find_javap(self.root / "no-javap")
        self.assertEqual(gr.find_javac(javac), str(javac))
        with self.assertRaises(ValueError):
            gr.find_javac(self.root / "no-javac")

        # PATH hit vs SDK discovery vs not found
        with patch("shutil.which", return_value="/usr/bin/tool"):
            self.assertEqual(gr.find_d8(), Path("/usr/bin/tool"))
            self.assertEqual(gr.find_apkanalyzer(), "/usr/bin/tool")
            self.assertEqual(gr.find_adb(), "/usr/bin/tool")
        with patch("shutil.which", return_value=None), patch.dict(
            "os.environ", {"ANDROID_HOME": str(sdk), "JAVA_HOME": str(java_home)}, clear=True
        ), patch("pathlib.Path.home", return_value=self.root):
            self.assertEqual(gr.find_d8(), d8_new)
            self.assertEqual(gr.find_apkanalyzer(), str(apk_an))
            self.assertEqual(gr.find_adb(), str(adb))
            self.assertEqual(gr.find_javap(), str(javap))
            self.assertEqual(gr.find_javac(), str(javac))
            self.assertEqual(gr.find_android_jar(), jar_ext)

        empty_sdk = self.root / "empty-sdk"
        empty_sdk.mkdir()
        with patch("shutil.which", return_value=None), patch.dict(
            "os.environ", {"ANDROID_HOME": str(empty_sdk)}, clear=True
        ), patch("parchment_verify.gradle_runner.sdk_roots", return_value=(empty_sdk,)):
            self.assertIsNone(gr.find_d8())
            self.assertIsNone(gr.find_android_jar())
            self.assertEqual(gr.find_javap(), "javap")
            with self.assertRaises(ValueError):
                gr.find_apkanalyzer()
            with self.assertRaises(ValueError):
                gr.find_adb()
            with self.assertRaises(ValueError):
                gr.find_javac()

        with patch("shutil.which", return_value="/usr/bin/j"), patch.dict("os.environ", {}, clear=True):
            self.assertEqual(gr.find_javap(), "/usr/bin/j")
            self.assertEqual(gr.find_javac(), "/usr/bin/j")

    def test_retry_classifier_backoff_and_run_gradle_stream_forwarding(self) -> None:
        # Unrelated failure, two sequential Maven downloads without status, non-Maven download, 404 status
        unrelated = "* What went wrong:\nThere were failing tests\n* Try:\n"
        self.assertFalse(gr.is_maven_central_retryable_failure(unrelated))
        chained = (
            "* What went wrong:\n"
            "Could not GET 'https://repo.maven.apache.org/maven2/a'\n"
            "Could not GET 'https://repo.maven.apache.org/maven2/b'\n"
            "Received status code 503 from server: Unavailable\n* Try:\n"
        )
        self.assertFalse(gr.is_maven_central_retryable_failure(chained))
        other_host = (
            "* What went wrong:\n"
            "Could not GET 'https://dl.google.com/a'\n"
            "Received status code 503 from server: Unavailable\n* Try:\n"
        )
        self.assertFalse(gr.is_maven_central_retryable_failure(other_host))

        with self.assertRaises(ValueError):
            gr.jittered_backoff_seconds(0)
        self.assertEqual(gr.jittered_backoff_seconds(1, base_delay=10.0, jitter_ratio=0.0), 10.0)
        self.assertGreaterEqual(gr.jittered_backoff_seconds(2, rng=random.Random(1)), 0.0)

        with self.assertRaises(ValueError):
            gr.run_gradle(self.root, self.root, ("help",), max_attempts=0)

        ok = subprocess.CompletedProcess(["./gradlew"], 0, stdout="BUILD OK\n", stderr="warn\n")
        stdout, stderr = io.StringIO(), io.StringIO()
        with patch("parchment_verify.gradle_runner.subprocess.run", return_value=ok), patch(
            "sys.stdout", stdout
        ), patch("sys.stderr", stderr):
            res = gr.run_gradle(self.root, self.root, ("help",), offline=True, capture_output=False)
        self.assertEqual(res.returncode, 0)
        self.assertIn("BUILD OK", stdout.getvalue())
        self.assertIn("warn", stderr.getvalue())
