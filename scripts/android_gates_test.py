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
    def run_gate(self, *args, outcomes=None, trial_failure=None, showcase_failure=None, jvm_status=0):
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
            (scripts / "check_kotlin_kdoc.py").write_text(
                "import sys\nwith open('python_calls', 'a') as log: print('check_kotlin_kdoc ' + ' '.join(sys.argv[1:]), file=log)\n",
                encoding="utf-8",
            )
            (scripts / "check_compatibility_matrix.py").write_text(
                "with open('python_calls', 'a') as log: print('check_compatibility_matrix', file=log)\n",
                encoding="utf-8",
            )
            (scripts / "check_third_party.py").write_text(
                "with open('python_calls', 'a') as log: print('check_third_party', file=log)\n",
                encoding="utf-8",
            )
            (scripts / "check_test_hygiene.py").write_text(
                "import sys\nwith open('python_calls', 'a') as log: print('check_test_hygiene ' + ' '.join(sys.argv[1:]), file=log)\n",
                encoding="utf-8",
            )
            (scripts / "check_unused_bytecode.py").write_text(
                "import sys\nwith open('python_calls', 'a') as log: print('check_unused_bytecode ' + ' '.join(sys.argv[1:]), file=log)\n",
                encoding="utf-8",
            )
            (scripts / "compose_visibility_integration.py").write_text(
                "with open('python_calls', 'a') as log: print('compose_visibility', file=log)\n",
                encoding="utf-8",
            )
            (scripts / "check_aar_extras.py").write_text(
                "import sys\nwith open('python_calls', 'a') as log: print('check_aar_extras ' + ' '.join(sys.argv[1:]), file=log)\n",
                encoding="utf-8",
            )
            (scripts / "check_footprint_budgets.py").write_text(
                "import sys\nwith open('python_calls', 'a') as log: print('check_footprint_budgets ' + ' '.join(sys.argv[1:]), file=log)\n",
                encoding="utf-8",
            )
            (scripts / "check_16kb_alignment.py").write_text(
                "import sys\nwith open('python_calls', 'a') as log: print('check_16kb_alignment ' + ' '.join(sys.argv[1:]), file=log)\n",
                encoding="utf-8",
            )
            (scripts / "check_public_abi.py").write_text(
                "import sys\nwith open('python_calls', 'a') as log: print('check_public_abi ' + ' '.join(sys.argv[1:]), file=log)\n",
                encoding="utf-8",
            )
            (scripts / "check_compose_metrics.py").write_text(
                "import sys\nwith open('python_calls', 'a') as log: print('check_compose_metrics ' + ' '.join(sys.argv[1:]), file=log)\n",
                encoding="utf-8",
            )
            (scripts / "verify_bom_consumer.py").write_text(
                "with open('python_calls', 'a') as log: print('verify_bom_consumer', file=log)\n",
                encoding="utf-8",
            )
            (scripts / "verify_adpf_and_compiler_consumers.py").write_text(
                "with open('python_calls', 'a') as log: print('verify_adpf_and_compiler_consumers', file=log)\n",
                encoding="utf-8",
            )
            (scripts / "verify_r8_consumers.py").write_text(
                "with open('python_calls', 'a') as log: print('verify_r8_consumers', file=log)\n",
                encoding="utf-8",
            )
            (scripts / "verify_compose_native_consumer.py").write_text(
                "with open('python_calls', 'a') as log: print('verify_compose_native_consumer', file=log)\n",
                encoding="utf-8",
            )
            (scripts / "jvm_reports.py").write_text(
                "import sys\n"
                "assert sys.flags.dont_write_bytecode\n"
                "with open('python_calls', 'a') as log: print('jvm_reports ' + ' '.join(sys.argv[1:]), file=log)\n"
                f"sys.exit({jvm_status})\n",
                encoding="utf-8",
            )
            (scripts / "check_maven_archives.py").write_text(
                "import sys\nwith open('python_calls', 'a') as log: print('check_maven_archives ' + ' '.join(sys.argv[1:]), file=log)\n",
                encoding="utf-8",
            )
            (scripts / "verify_compose_consumer.py").write_text(
                "import os\nfrom pathlib import Path\n"
                "assert str(Path(os.environ['ANDROID_HOME']) / 'cmdline-tools/latest/bin') in os.get_exec_path()\n"
                "with open('python_calls', 'a') as log: print('verify_compose_consumer', file=log)\n",
                encoding="utf-8",
            )
            (scripts / "stub_test.py").write_text(
                "import sys, unittest\nclass StubTest(unittest.TestCase):\n"
                "    def test_ok(self): self.assertTrue(sys.flags.dont_write_bytecode)\n",
                encoding="utf-8",
            )
            allocation = root / "benchmark/allocation"
            allocation.mkdir(parents=True)
            (allocation / "gate_test.py").write_text(
                "import sys\nassert sys.flags.dont_write_bytecode\n"
                "with open('python_calls', 'a') as log: print('allocation_tests', file=log)\n",
                encoding="utf-8",
            )
            bench_scripts = root / "benchmark/scripts"
            bench_scripts.mkdir(parents=True)
            (bench_scripts / "bench_stub_test.py").write_text(
                "import sys, unittest\nclass BenchStubTest(unittest.TestCase):\n"
                "    def test_ok(self):\n"
                "        self.assertTrue(sys.flags.dont_write_bytecode)\n"
                "        with open('python_calls', 'a') as log: print('benchmark_scripts_tests', file=log)\n",
                encoding="utf-8",
            )
            trial = root / "checks/mosaic-trial"
            release = trial / "build/outputs/apk/release"
            release.mkdir(parents=True)
            (release / "mosaic-trial-release.apk").touch()
            (trial / "check_apk_test.py").write_text(
                "import unittest\nclass TrialTest(unittest.TestCase):\n"
                "    def test_checker(self):\n"
                "        with open('python_calls', 'a') as log: print('test_apk_checker', file=log)\n"
                f"        self.assertFalse({trial_failure == 'tests'})\n",
                encoding="utf-8",
            )
            (trial / "check_apk.py").write_text(
                "import os, sys\nfrom pathlib import Path\n"
                "with open('python_calls', 'a') as log: print('check_apk ' + ' '.join(sys.argv[1:]), file=log)\n"
                "assert str(Path(os.environ['ANDROID_HOME']) / 'cmdline-tools/latest/bin') in os.get_exec_path()\n"
                f"sys.exit({23 if trial_failure == 'apk' else 0})\n",
                encoding="utf-8",
            )
            (scripts / "check_showcase_apk.py").write_text(
                "import os, sys\nfrom pathlib import Path\n"
                "assert sys.flags.dont_write_bytecode\n"
                "assert str(Path(os.environ['ANDROID_HOME']) / 'cmdline-tools/latest/bin') in os.get_exec_path()\n"
                "with open('python_calls', 'a') as log: print('check_showcase_apk ' + ' '.join(sys.argv[1:]), file=log)\n"
                f"sys.exit({24 if showcase_failure == 'apk' else 0})\n",
                encoding="utf-8",
            )
            (scripts / "check_showcase_launch.py").write_text(
                "import os, sys\nfrom pathlib import Path\n"
                "assert sys.flags.dont_write_bytecode and sys.argv[1:] == ['--verify-process-death']\n"
                "assert str(Path(os.environ['ANDROID_HOME']) / 'cmdline-tools/latest/bin') in os.get_exec_path()\n"
                "with open('python_calls', 'a') as log: print('check_showcase_launch', os.environ['ANDROID_SERIAL'], file=log)\n"
                f"sys.exit({25 if showcase_failure == 'launch' else 0})\n",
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
                env={
                    **os.environ,
                    "ANDROID_HOME": str(root / "Android SDK"),
                    "ANDROID_SERIAL": "emulator-5554",
                    "PATH": str(root) + os.pathsep + os.environ["PATH"],
                },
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
        self.assertEqual(9, len(calls))
        self.assertEqual(
            [
                "--console=plain", "--no-configuration-cache", "-PparchmentCoverage=true",
                "resolveRuntimeDependencies",
            ],
            calls[0],
        )
        self.assertEqual(calls[0], calls[1])
        self.assertNotIn("--refresh-dependencies", calls[1])
        # Core coverage + unit test pass (with -PparchmentCoverage=true)
        self.assertIn("-PparchmentCoverage=true", calls[2])
        self.assertIn(":layout-compiler:check", calls[2])
        self.assertIn(":layout-compiler:jacocoTestReport", calls[2])
        self.assertIn(":lint:check", calls[2])
        self.assertIn(":lint:jacocoTestReport", calls[2])
        self.assertIn(":library:test", calls[2])
        self.assertIn(":library:testDebugAllocationLaws", calls[2])
        self.assertIn(":library:createDebugUnitTestCoverageReport", calls[2])
        self.assertIn(":recyclerview:createDebugUnitTestCoverageReport", calls[2])
        self.assertIn(":adpf:testDebugUnitTest", calls[2])
        self.assertIn(":adpf:createDebugUnitTestCoverageReport", calls[2])
        self.assertIn(":sample:createDebugUnitTestCoverageReport", calls[2])
        self.assertIn(":benchmark:testDebugUnitTest", calls[2])
        self.assertNotIn(":library:assembleRelease", calls[2])
        self.assertEqual(calls[2], calls[3])
        self.assertNotIn("--refresh-dependencies", calls[3])
        # Core release packaging pass (strictly WITHOUT -PparchmentCoverage=true!)
        self.assertNotIn("-PparchmentCoverage=true", calls[4])
        self.assertIn("spotlessCheck", calls[4])
        self.assertIn(":lint:jar", calls[4])
        self.assertIn(":library:assembleRelease", calls[4])
        self.assertIn(":library:releaseJavadocJar", calls[4])
        self.assertIn(":recyclerview:releaseJavadocJar", calls[4])
        self.assertIn(":sample:lintRelease", calls[4])
        self.assertIn(":sample:assembleRelease", calls[4])
        self.assertIn(":adpf:lintDebug", calls[4])
        self.assertIn(":adpf:assembleRelease", calls[4])
        self.assertIn(":adpf:releaseJavadocJar", calls[4])
        self.assertIn(":benchmark:lintRelease", calls[4])
        self.assertIn(":benchmark:assembleRelease", calls[4])
        self.assertIn(":layout-compiler:jar", calls[4])
        self.assertIn(":layout-compiler:sourcesJar", calls[4])
        self.assertIn(":layout-compiler:javadocJar", calls[4])
        # Compose ktlint + detekt
        self.assertEqual(
            [
                "--console=plain", "--warning-mode=fail", "--no-configuration-cache",
                "-p", "examples/compose", "-PcheckConsumerFixtures=true", "-PcheckPaging=true",
                "-PcheckMosaicTrial=true", "-PenableComposeBenchmark=true", "help", "ktlintCheck", "detekt",
            ],
            calls[5],
        )
        # Compose unit test + allocation laws + coverage pass (with -PparchmentCoverage=true)
        self.assertEqual(
            [
                "--console=plain", "-p", "examples/compose", "-PparchmentCoverage=true",
                "-PcheckPaging=true", "-PcheckMosaicTrial=true", "-PenableComposeBenchmark=true",
                "checkMosaicInputs", ":mosaic-trial:checkMosaicTrialInputs",
                ":parchment-compose:checkComposeInputs",
                ":testDebugUnitTest", "--rerun",
                ":parchment-compose:testDebugUnitTest", "--rerun",
                ":parchment-compose:createDebugUnitTestCoverageReport",
                ":parchment-compose-native:testDebugUnitTest", "--rerun",
                ":parchment-compose-native:testDebugAllocationLaws", "--rerun",
                ":parchment-compose-native:createDebugUnitTestCoverageReport",
                ":benchmark-compose:testDebugUnitTest", "--rerun",
                ":parchment-coroutines:testDebugUnitTest", "--rerun",
                ":parchment-coroutines:createDebugUnitTestCoverageReport",
                ":paging-check:testDebugUnitTest", "--rerun",
                ":mosaic-trial:testDebugUnitTest", "--rerun",
                ":showcase:testDebugUnitTest", "--rerun",
                ":showcase:createDebugUnitTestCoverageReport",
            ],
            calls[6],
        )
        # Compose release packaging + allocBenchmark pass (strictly WITHOUT -PparchmentCoverage=true!)
        self.assertEqual(
            [
                "--console=plain", "-p", "examples/compose",
                "-PcheckPaging=true", "-PcheckMosaicTrial=true", "-PenableComposeBenchmark=true",
                "lintDebug", "compileDebugAndroidTestKotlin",
                ":parchment-compose:assembleRelease",
                ":parchment-compose-native:allocBenchmark",
                ":benchmark-compose:lintRelease", ":benchmark-compose:assembleRelease",
                ":parchment-coroutines:assembleRelease",
                ":mosaic-trial:lintRelease", ":mosaic-trial:assembleRelease",
                ":showcase:lintDebug", ":showcase:lintRelease", ":showcase:assembleDebug",
            ],
            calls[7],
        )
        self.assertEqual(
            [
                "--console=plain", "-p", "examples/compose", "-PcheckPaging=true", "-PcheckMosaicTrial=true",
                "-PparchmentComposeMetrics=true",
                ":parchment-compose-native:compileReleaseKotlin", "--rerun", ":parchment-compose-native:assembleRelease",
                ":showcase:compileReleaseKotlin", "--rerun", ":showcase:assembleRelease",
            ],
            calls[8],
        )
        self.assertEqual(
            [
                "check_version_consistency",
                "check_kotlin_kdoc --strict --require-tags",
                "check_compatibility_matrix",
                "check_third_party",
                "check_test_hygiene --check --source-only",
                "benchmark_scripts_tests",
                "allocation_tests",
                "jvm_reports --core --coverage",
                "check_16kb_alignment --require-native adpf/build/outputs/aar/adpf-release.aar",
                "check_16kb_alignment sample/build/outputs/apk/release/sample-release-unsigned.apk",
                "check_maven_archives --built library",
                "check_maven_archives --built recyclerview",
                "check_maven_archives --built adpf",
                "check_maven_archives --built layout-compiler",
                "check_public_abi --check --compat --repo . --abi-dir checks/abi/3.1.0",
                "check_aar_extras --aar library/build/outputs/aar/library-release.aar --require-profile --require-lint",
                "check_aar_extras --aar recyclerview/build/outputs/aar/recyclerview-release.aar --require-profile --require-lint",
                "check_aar_extras --aar adpf/build/outputs/aar/adpf-release.aar --require-lint",
                "check_footprint_budgets --check --module library --module recyclerview --module adpf --module layout-compiler --module lint",
                "check_unused_bytecode --emit-index build/reports/bytecode/core-index.json.gz --scope core --require-all-modules",
                "jvm_reports --compose --coverage",
                "test_apk_checker",
                "check_apk checks/mosaic-trial/build/outputs/apk/release/mosaic-trial-release.apk",
                "check_showcase_apk examples/compose/showcase/build/outputs/apk/debug/showcase-debug.apk",
                "check_showcase_apk --release examples/compose/showcase/build/outputs/apk/release/showcase-release-unsigned.apk",
                "check_16kb_alignment examples/compose/showcase/build/outputs/apk/release/showcase-release-unsigned.apk",
                "compose_visibility",
                "check_aar_extras --aar compose/build/outputs/aar/parchment-compose-release.aar --require-profile --require-lint",
                "check_aar_extras --aar compose-native/build/outputs/aar/parchment-compose-native-release.aar --require-profile --require-lint",
                "check_aar_extras --aar coroutines/build/outputs/aar/parchment-coroutines-release.aar --require-profile --require-lint",
                "check_compose_metrics compose-native/build/compose-metrics --archive compose-native/build/outputs/aar/parchment-compose-native-release.aar --allowlist checks/compose-metrics/allowlist.txt --require-complete",
                "check_compose_metrics examples/compose/showcase/build/compose-metrics --include-non-public",
                "check_footprint_budgets --check --module compose --module compose-native --module coroutines",
                "check_unused_bytecode --emit-index build/reports/bytecode/compose-index.json.gz --scope compose --require-all-modules",
                "verify_compose_native_consumer",
                "verify_compose_consumer",
                "check_unused_bytecode --check --index build/reports/bytecode/core-index.json.gz --index build/reports/bytecode/compose-index.json.gz",
                "check_test_hygiene --check --require-bytecode --index build/reports/bytecode/core-index.json.gz --index build/reports/bytecode/compose-index.json.gz",
            ],
            python_calls,
        )

    def test_parallel_host_core_and_host_compose_subcommands_run_independently(self):
        status_core, calls_core, py_core, _ = self.run_gate("host-core")
        self.assertEqual(0, status_core)
        self.assertEqual(3, len(calls_core))
        self.assertIn("-PparchmentCoverage=true", calls_core[1])
        self.assertNotIn("-PparchmentCoverage=true", calls_core[2])
        self.assertIn("jvm_reports --core --coverage", py_core)
        self.assertNotIn("jvm_reports --compose --coverage", py_core)

        status_compose, calls_compose, py_compose, _ = self.run_gate("host-compose")
        self.assertEqual(0, status_compose)
        self.assertEqual(4, len(calls_compose))
        self.assertIn("-PparchmentCoverage=true", calls_compose[1])
        self.assertNotIn("-PparchmentCoverage=true", calls_compose[2])
        self.assertNotIn("-PparchmentCoverage=true", calls_compose[3])
        self.assertIn("jvm_reports --compose --coverage", py_compose)
        self.assertNotIn("jvm_reports --core --coverage", py_compose)

    def test_consumers_gate_runs_bom_adpf_compiler_and_r8_verifiers(self):
        status, calls, python_calls, delays = self.run_gate("consumers")
        self.assertEqual(0, status)
        self.assertEqual([], calls)
        self.assertEqual([], delays)
        self.assertEqual(
            [
                "verify_bom_consumer",
                "verify_adpf_and_compiler_consumers",
                "verify_r8_consumers",
            ],
            python_calls,
        )

    def test_jvm_report_failure_stops_after_core_tests_before_archive_or_compose_checks(self):
        status, calls, python_calls, delays = self.run_gate("build", jvm_status=27)
        self.assertEqual(27, status)
        self.assertIn(":library:testDebugAllocationLaws", calls[-1])
        self.assertEqual(
            [
                "check_version_consistency",
                "check_kotlin_kdoc --strict --require-tags",
                "check_compatibility_matrix",
                "check_third_party",
                "check_test_hygiene --check --source-only",
                "benchmark_scripts_tests",
                "allocation_tests",
                "jvm_reports --core --coverage",
            ],
            python_calls,
        )
        self.assertEqual([], delays)

    def test_trial_failures_stop_before_the_archive_and_reader_checks(self):
        for failure, expected in (("tests", 1), ("apk", 23)):
            with self.subTest(failure=failure):
                status, calls, python_calls, delays = self.run_gate("host-compose", trial_failure=failure)
                self.assertEqual(expected, status)
                self.assertIn(":mosaic-trial:assembleRelease", calls[-1])
                expected_calls = [
                    "jvm_reports --compose --coverage",
                    "test_apk_checker",
                ]
                if failure == "apk":
                    expected_calls.append(
                        "check_apk checks/mosaic-trial/build/outputs/apk/release/mosaic-trial-release.apk"
                    )
                self.assertEqual(expected_calls, python_calls)
                self.assertEqual([], delays)

    def test_showcase_apk_failure_stops_before_archive_and_reader_checks(self):
        status, calls, python_calls, delays = self.run_gate("host-compose", showcase_failure="apk")
        self.assertEqual(24, status)
        self.assertIn(":showcase:assembleDebug", calls[-1])
        self.assertEqual(
            "check_showcase_apk examples/compose/showcase/build/outputs/apk/debug/showcase-debug.apk",
            python_calls[-1],
        )
        self.assertEqual([], delays)

    def test_compose_verification_failure_stops_the_host_build(self):
        for index, task in ((0, "detekt"), (1, ":parchment-compose:checkComposeInputs"), (2, "lintDebug")):
            with self.subTest(task=task):
                status, calls, python_calls, delays = self.run_gate(
                    "host-compose",
                    outcomes=[(0, "ok")] * index + [(1, f"Execution failed for task '{task}'")],
                )
                self.assertEqual(1, status)
                self.assertIn(task, calls[-1])
                expected_py = ["jvm_reports --compose --coverage"] if index == 2 else []
                self.assertEqual(expected_py, python_calls)
                self.assertEqual([], delays)

    def test_local_and_release_gates_still_run_all_complete_suites_with_retry(self):
        status, calls, python_calls, delays = self.run_gate(
            "instrumented",
            outcomes=[(1, RATE_LIMIT), (0, "ok"), (0, "ok"), (0, "ok"), (0, "ok")],
        )
        self.assertEqual(0, status)
        self.assertEqual(["30"], delays)
        self.assertEqual([], python_calls)
        self.assertEqual(
            [
                ["--console=plain", ":library:connectedDebugAndroidTest"],
                ["--console=plain", ":library:connectedDebugAndroidTest"],
                ["--console=plain", ":adpf:connectedDebugAndroidTest"],
                ["--console=plain", ":sample:connectedDebugAndroidTest"],
                ["--console=plain", "-p", "examples/compose", "connectedDebugAndroidTest"],
            ],
            calls,
        )

    def test_six_shards_run_each_suite_on_its_assigned_emulators(self):
        expected_calls = {
            0: [
                [
                    "--console=plain", "--stacktrace", "-p", "examples/compose",
                    ":connectedDebugAndroidTest",
                    "-Pandroid.testInstrumentationRunnerArguments.numShards=2",
                    "-Pandroid.testInstrumentationRunnerArguments.shardIndex=0",
                ],
            ],
            1: [
                [
                    "--console=plain", ":library:connectedDebugAndroidTest",
                    "-Pandroid.testInstrumentationRunnerArguments.numShards=4",
                    "-Pandroid.testInstrumentationRunnerArguments.shardIndex=0",
                ],
                ["--console=plain", ":adpf:connectedDebugAndroidTest"],
            ],
            2: [
                [
                    "--console=plain", ":library:connectedDebugAndroidTest",
                    "-Pandroid.testInstrumentationRunnerArguments.numShards=4",
                    "-Pandroid.testInstrumentationRunnerArguments.shardIndex=1",
                ],
            ],
            3: [
                [
                    "--console=plain", ":library:connectedDebugAndroidTest",
                    "-Pandroid.testInstrumentationRunnerArguments.numShards=4",
                    "-Pandroid.testInstrumentationRunnerArguments.shardIndex=2",
                ],
            ],
            4: [
                [
                    "--console=plain", ":library:connectedDebugAndroidTest",
                    "-Pandroid.testInstrumentationRunnerArguments.numShards=4",
                    "-Pandroid.testInstrumentationRunnerArguments.shardIndex=3",
                ],
                ["--console=plain", ":sample:connectedDebugAndroidTest"],
            ],
            5: [
                [
                    "--console=plain", "--stacktrace", "-p", "examples/compose",
                    ":connectedDebugAndroidTest",
                    "-Pandroid.testInstrumentationRunnerArguments.numShards=2",
                    "-Pandroid.testInstrumentationRunnerArguments.shardIndex=1",
                ],
                [
                    "--console=plain", "--stacktrace", "-p", "examples/compose",
                    ":showcase:connectedDebugAndroidTest", ":showcase:assembleDebug",
                ],
            ],
        }
        for index in range(6):
            with self.subTest(index=index):
                status, calls, python_calls, _ = self.run_gate("shard", str(index))
                self.assertEqual(0, status)
                self.assertEqual(expected_calls[index], calls)
                self.assertEqual(["check_showcase_launch emulator-5554"] if index == 5 else [], python_calls)

    def test_sample_failure_fails_its_shard(self):
        status, calls, _, delays = self.run_gate("shard", "4", outcomes=[(0, "ok"), (11, "test failure")])
        self.assertEqual(11, status)
        self.assertIn(":sample:connectedDebugAndroidTest", calls[-1])
        self.assertEqual([], delays)

    def test_showcase_launch_failure_fails_shard_five_without_retry(self):
        status, calls, python_calls, delays = self.run_gate("shard", "5", showcase_failure="launch")
        self.assertEqual(25, status)
        self.assertIn(":showcase:assembleDebug", calls[-1])
        self.assertEqual(["check_showcase_launch emulator-5554"], python_calls)
        self.assertEqual([], delays)

    def test_compose_packaging_failure_stops_the_shard_without_retry(self):
        failure = """* What went wrong:
Execution failed for task ':packageDebugAndroidTest'.
> A failure occurred while executing com.android.build.gradle.tasks.PackageAndroidArtifact$IncrementalSplitterRunnable
* Try:"""
        status, calls, python_calls, delays = self.run_gate("shard", "0", outcomes=[(7, failure)])
        self.assertEqual(7, status)
        self.assertEqual(1, len(calls))
        self.assertEqual([], python_calls)
        self.assertEqual([], delays)

        status5, calls5, python_calls5, delays5 = self.run_gate("shard", "5", outcomes=[(7, failure)])
        self.assertEqual(7, status5)
        self.assertEqual(1, len(calls5))
        self.assertEqual([], python_calls5)
        self.assertEqual([], delays5)

    def test_invalid_shard_never_runs_a_partial_gate(self):
        for args in ([], ["6"], ["-1"], ["1", "extra"]):
            with self.subTest(args=args):
                status, calls, _, _ = self.run_gate("shard", *args)
                self.assertEqual((2, []), (status, calls))


if __name__ == "__main__":
    unittest.main()
