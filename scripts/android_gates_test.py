import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest


RATE_LIMIT = """* What went wrong:
   > Could not GET 'https://repo.maven.apache.org/maven2/example.pom'.
      > Received status code 429 from server: Too Many Requests
* Try:"""


class AndroidGatesTest(unittest.TestCase):
    def run_gate(self, *args, outcomes=None):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            scripts = root / "scripts"
            scripts.mkdir()
            gate = scripts / "android-gates.sh"
            shutil.copy2(Path(__file__).with_name(gate.name), gate)
            shutil.copy2(Path(__file__).with_name("gradle-with-maven-retry.sh"), scripts)
            (scripts / "check_version_consistency.py").write_text(
                "import json\nwith open('python_calls', 'a') as log: print('check_version_consistency', file=log)\n",
                encoding="utf-8",
            )
            (scripts / "check_maven_archives.py").write_text(
                "import sys\nwith open('python_calls', 'a') as log: print('check_maven_archives ' + ' '.join(sys.argv[1:]), file=log)\n",
                encoding="utf-8",
            )
            (scripts / "verify_compose_consumer.py").write_text(
                "with open('python_calls', 'a') as log: print('verify_compose_consumer', file=log)\n",
                encoding="utf-8",
            )
            (scripts / "stub_test.py").write_text(
                "import unittest\nclass StubTest(unittest.TestCase):\n    def test_ok(self): pass\n",
                encoding="utf-8",
            )
            gradle = root / "gradlew"
            gradle.write_text(
                "#!/usr/bin/env python3\nimport json, sys\nfrom pathlib import Path\n"
                "calls = Path('calls')\n"
                "index = len(calls.read_text().splitlines()) if calls.exists() else 0\n"
                "with calls.open('a') as log: print(json.dumps(sys.argv[1:]), file=log)\n"
                "outcomes_path = Path('outcomes')\n"
                "if outcomes_path.exists():\n"
                "    items = json.loads(outcomes_path.read_text())\n"
                "    if index < len(items):\n"
                "        code, msg = items[index]\n"
                "        print(msg, file=sys.stderr)\n"
                "        sys.exit(code)\n",
                encoding="utf-8",
            )
            gradle.chmod(0o755)
            if outcomes is not None:
                (root / "outcomes").write_text(json.dumps(outcomes), encoding="utf-8")
            sleep = root / "sleep"
            sleep.write_text('#!/bin/sh\necho "$1" >> delays\n', encoding="utf-8")
            sleep.chmod(0o755)
            result = subprocess.run(
                ["bash", str(gate), *args],
                cwd=root,
                text=True,
                capture_output=True,
                env={**os.environ, "PATH": str(root) + os.pathsep + os.environ["PATH"]},
            )
            calls_file = root / "calls"
            calls = (
                [json.loads(line) for line in calls_file.read_text(encoding="utf-8").splitlines()]
                if calls_file.exists()
                else []
            )
            python_file = root / "python_calls"
            python_calls = python_file.read_text(encoding="utf-8").splitlines() if python_file.exists() else []
            delays_file = root / "delays"
            delays = delays_file.read_text(encoding="utf-8").splitlines() if delays_file.exists() else []
            return result.returncode, calls, python_calls, delays

    def test_build_gate_wraps_all_gradle_calls_and_preserves_javadoc_and_archive_checks(self):
        status, calls, python_calls, delays = self.run_gate(
            "build",
            outcomes=[(1, RATE_LIMIT), (0, "ok"), (1, RATE_LIMIT), (0, "ok")],
        )
        self.assertEqual(0, status)
        self.assertEqual(["30", "30"], delays)
        self.assertEqual(6, len(calls))
        self.assertEqual(
            ["--console=plain", "--no-configuration-cache", "resolveRuntimeDependencies"],
            calls[0],
        )
        self.assertEqual(calls[0], calls[1])
        self.assertNotIn("--refresh-dependencies", calls[1])
        self.assertIn(":library:releaseJavadocJar", calls[2])
        self.assertIn(":recyclerview:releaseJavadocJar", calls[2])
        self.assertIn(":adpf:lintDebug", calls[2])
        self.assertIn(":adpf:testDebugUnitTest", calls[2])
        self.assertIn(":adpf:assembleRelease", calls[2])
        self.assertIn(":adpf:releaseJavadocJar", calls[2])
        self.assertIn(":benchmark:lintRelease", calls[2])
        self.assertIn(":benchmark:testDebugUnitTest", calls[2])
        self.assertIn(":benchmark:assembleRelease", calls[2])
        self.assertIn("spotlessCheck", calls[2])
        self.assertIn(":layout-compiler:check", calls[2])
        self.assertIn(":layout-compiler:jar", calls[2])
        self.assertIn(":layout-compiler:sourcesJar", calls[2])
        self.assertIn(":layout-compiler:javadocJar", calls[2])
        self.assertEqual(calls[2], calls[3])
        self.assertNotIn("--refresh-dependencies", calls[3])
        self.assertEqual(
            [
                "--console=plain", "--warning-mode=fail", "--no-configuration-cache",
                "-p", "examples/compose", "-PcheckConsumerFixtures=true", "-PcheckPaging=true",
                "help", "ktlintCheck", "detekt",
            ],
            calls[4],
        )
        self.assertEqual(
            [
                "--console=plain", "-p", "examples/compose", "-PcheckPaging=true", "checkMosaicInputs", "lintDebug",
                "compileDebugAndroidTestKotlin", ":parchment-compose:assembleRelease",
                ":parchment-coroutines:testDebugUnitTest", ":parchment-coroutines:assembleRelease",
                ":paging-check:testDebugUnitTest",
            ],
            calls[5],
        )
        self.assertEqual(
            [
                "check_version_consistency",
                "check_maven_archives --built library",
                "check_maven_archives --built recyclerview",
                "check_maven_archives --built adpf",
                "check_maven_archives --built layout-compiler",
                "verify_compose_consumer",
            ],
            python_calls,
        )

    def test_compose_verification_failure_stops_the_host_build(self):
        for index, task in enumerate(("detekt", "lintDebug"), start=2):
            with self.subTest(task=task):
                status, calls, python_calls, delays = self.run_gate(
                    "build",
                    outcomes=[(0, "ok")] * index + [(1, "Kotlin check failed")],
                )
                self.assertEqual(1, status)
                self.assertIn(task, calls[-1])
                self.assertEqual(["check_version_consistency"], python_calls)
                self.assertEqual([], delays)

    def test_local_and_release_gates_still_run_both_complete_suites_with_retry(self):
        status, calls, _, delays = self.run_gate(
            "instrumented",
            outcomes=[(1, RATE_LIMIT), (0, "ok"), (0, "ok")],
        )
        self.assertEqual(0, status)
        self.assertEqual(["30"], delays)
        self.assertEqual(
            [
                ["--console=plain", ":library:connectedDebugAndroidTest"],
                ["--console=plain", ":library:connectedDebugAndroidTest"],
                ["--console=plain", "-p", "examples/compose", "connectedDebugAndroidTest"],
            ],
            calls,
        )

    def test_only_the_library_is_sharded_and_compose_runs_exactly_once(self):
        for index in (0, 1):
            with self.subTest(index=index):
                status, calls, _, _ = self.run_gate("shard", str(index))
                self.assertEqual(0, status)
                self.assertIn(":library:connectedDebugAndroidTest", calls[0])
                self.assertIn("-Pandroid.testInstrumentationRunnerArguments.numShards=2", calls[0])
                self.assertIn(f"-Pandroid.testInstrumentationRunnerArguments.shardIndex={index}", calls[0])
                self.assertEqual(2 - index, len(calls))
                if index == 0:
                    self.assertEqual(
                        ["--console=plain", "--stacktrace", "-p", "examples/compose", "connectedDebugAndroidTest"],
                        calls[1],
                    )

    def test_compose_packaging_failure_stops_the_shard_without_retry(self):
        failure = """* What went wrong:
Execution failed for task ':packageDebugAndroidTest'.
> A failure occurred while executing com.android.build.gradle.tasks.PackageAndroidArtifact$IncrementalSplitterRunnable
* Try:"""
        status, calls, _, delays = self.run_gate("shard", "0", outcomes=[(0, "ok"), (7, failure)])
        self.assertEqual(7, status)
        self.assertEqual(2, len(calls))
        self.assertEqual([], delays)

    def test_invalid_shard_never_runs_a_partial_gate(self):
        for args in ([], ["2"], ["-1"], ["1", "extra"]):
            with self.subTest(args=args):
                status, calls, _, _ = self.run_gate("shard", *args)
                self.assertEqual((2, []), (status, calls))


if __name__ == "__main__":
    unittest.main()
