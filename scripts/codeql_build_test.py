import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest


SCRIPT = Path(__file__).with_name("codeql-build.sh").resolve()
RATE_LIMIT = """* What went wrong:
   > Could not GET 'https://repo.maven.apache.org/maven2/example.pom'.
      > Received status code 429 from server: Too Many Requests
* Try:"""
COMPILE_ERROR = "* What went wrong:\nExecution failed for task ':sample:compileDebugJavaWithJavac'."


class CodeQLBuildTest(unittest.TestCase):
    def test_workflow_traces_the_shared_build_between_init_and_analysis(self):
        workflow = SCRIPT.parents[1] / ".github/workflows/codeql.yml"
        lines = [line.strip() for line in workflow.read_text(encoding="utf-8").splitlines()]
        steps = [
            line.split("@", 1)[0] for line in lines
            if line.startswith(("uses: github/codeql-action/", "run:"))
        ]
        precompile_step = (
            "run: bash scripts/gradle-with-maven-retry.sh "
            "--console=plain --no-daemon -p build-logic jar"
        )
        self.assertEqual(steps, [
            precompile_step,
            "uses: github/codeql-action/init",
            "run: bash scripts/codeql-build.sh",
            "uses: github/codeql-action/analyze",
            "run: python3 -I scripts/check_codeql_sarif.py sarif-results",
            "uses: github/codeql-action/init",
            "run: bash scripts/codeql-cpp-build.sh",
            "uses: github/codeql-action/analyze",
            "run: python3 -I scripts/check_codeql_sarif.py sarif-results",
            "run: |",
        ])
        init_index = steps.index("uses: github/codeql-action/init")
        analyze_index = steps.index("uses: github/codeql-action/analyze")
        self.assertLess(steps.index(precompile_step), init_index)
        self.assertNotIn(precompile_step, steps[init_index:analyze_index + 1])

    def test_cpp_codeql_build_script_traces_clean_adpf_native_build_with_retry(self):
        with tempfile.TemporaryDirectory() as temp:
            work = Path(temp)
            scripts = work / "scripts"
            scripts.mkdir()
            cpp_script = SCRIPT.with_name("codeql-cpp-build.sh")
            shutil.copy2(cpp_script, scripts)
            shutil.copy2(SCRIPT.with_name("gradle-with-maven-retry.sh"), scripts)
            gradle = work / "gradlew"
            gradle.write_text(
                "#!/usr/bin/env python3\nimport json, sys\nfrom pathlib import Path\n"
                "calls = Path('calls')\n"
                "index = len(calls.read_text().splitlines()) if calls.exists() else 0\n"
                "with calls.open('a') as log: print(json.dumps(sys.argv[1:]), file=log)\n"
                "code, message = json.loads(Path('outcomes').read_text())[index]\n"
                "print(message, file=sys.stderr)\nsys.exit(code)\n"
            )
            gradle.chmod(0o755)
            (work / "outcomes").write_text(json.dumps([(9, RATE_LIMIT), (0, "NATIVE OK")]))
            sleep = work / "sleep"
            sleep.write_text('#!/bin/sh\necho "$1" >> delays\n')
            sleep.chmod(0o755)
            proc = subprocess.run(
                ["bash", str(scripts / "codeql-cpp-build.sh")],
                cwd=work,
                text=True,
                capture_output=True,
                env={**os.environ, "PATH": temp + os.pathsep + os.environ["PATH"]},
            )
            self.assertEqual(0, proc.returncode, proc.stderr)
            expected_args = [
                "--console=plain",
                "--no-daemon",
                "--no-configuration-cache",
                "--no-build-cache",
                ":adpf:clean",
                ":adpf:externalNativeBuildDebug",
            ]
            recorded = [json.loads(line) for line in (work / "calls").read_text().splitlines()]
            self.assertEqual([expected_args, expected_args], recorded)
            self.assertEqual(["30"], (work / "delays").read_text().splitlines())

    def run_build(self, outcomes, *, stage_release=False):
        with tempfile.TemporaryDirectory() as temp:
            work = Path(temp)
            scripts = work / "scripts"
            scripts.mkdir()
            entrypoint = SCRIPT.with_name("stage-release.sh") if stage_release else SCRIPT
            shutil.copy2(entrypoint, scripts)
            shutil.copy2(SCRIPT.with_name("gradle-with-maven-retry.sh"), scripts)
            if stage_release:
                shutil.copy2(SCRIPT.with_name("release_manifest.py"), scripts)
                shutil.copytree(SCRIPT.with_name("parchment_verify"), scripts / "parchment_verify")
            gradle = work / "gradlew"
            gradle.write_text(
                "#!/usr/bin/env python3\nimport json, sys\nfrom pathlib import Path\n"
                "calls = Path('calls')\n"
                "index = len(calls.read_text().splitlines()) if calls.exists() else 0\n"
                "with calls.open('a') as log: print(' '.join(sys.argv[1:]), file=log)\n"
                "code, message = json.loads(Path('outcomes').read_text())[index]\n"
                "print(message, file=sys.stderr)\nsys.exit(code)\n"
            )
            gradle.chmod(0o755)
            (work / "outcomes").write_text(json.dumps(outcomes))
            sleep = work / "sleep"
            sleep.write_text('#!/bin/sh\necho "$1" >> delays\n')
            sleep.chmod(0o755)
            flags = ["--max-workers=2"] if stage_release else []
            proc = subprocess.run(["bash", scripts / entrypoint.name, *flags], cwd=work, text=True, capture_output=True,
                                  env={**os.environ, "PATH": temp + os.pathsep + os.environ["PATH"]})
            self.assertTrue((work / "calls").exists(), proc.stderr)
            calls = (work / "calls").read_text().splitlines()
            if stage_release:
                required = [
                    "--max-workers=2",
                    ":library:publishToMavenLocal",
                    ":recyclerview:publishToMavenLocal",
                    ":adpf:publishToMavenLocal",
                    ":layout-compiler:publishToMavenLocal",
                    ":bom:publishToMavenLocal",
                ]
                repositories = {arg for call in calls for arg in call.split() if arg.startswith("-Dmaven.repo.local=")}
                self.assertEqual(len(repositories), 1)
                for call in calls:
                    for arg in required:
                        self.assertIn(arg, call.split())
            else:
                plugin_call = [
                    "--console=plain",
                    "--no-daemon",
                    "--no-configuration-cache",
                    "--no-build-cache",
                    "-p",
                    "layout-compiler",
                    "clean",
                    "compileJava",
                ]
                lint_call = [
                    "--console=plain",
                    "--no-daemon",
                    "--no-configuration-cache",
                    "--no-build-cache",
                    "-p",
                    "lint",
                    "clean",
                    "compileJava",
                ]
                android_call = [
                    "--console=plain",
                    "--no-daemon",
                    "--no-configuration-cache",
                    "--no-build-cache",
                    "clean",
                    ":recyclerview:resolveRuntimeDependencies",
                    ":library:assembleDebug",
                    ":recyclerview:assembleDebug",
                    ":adpf:assembleDebug",
                    ":sample:assembleDebug",
                    ":benchmark:compileDebugJavaWithJavac",
                ]
                kotlin_call = [
                    "--console=plain",
                    "--no-daemon",
                    "--no-configuration-cache",
                    "--no-build-cache",
                    "-p",
                    "examples/compose",
                    "-PcheckPaging=true",
                    "-PcheckMosaicTrial=true",
                    "clean",
                    ":checkAnalysisSources",
                ]
                phases = (plugin_call, lint_call, android_call, kotlin_call)
                phase = 0
                for index, call in enumerate(calls):
                    self.assertLess(phase, len(phases), calls)
                    self.assertEqual(phases[phase], call.split())
                    if outcomes[index][0] == 0:
                        phase += 1
                if proc.returncode == 0:
                    self.assertEqual(len(phases), phase, calls)
            delays = (work / "delays").read_text().splitlines() if (work / "delays").exists() else []
            return proc, len(calls), delays

    def test_rate_limit_retries_the_clean_traced_build_and_preserves_output(self):
        proc, count, delays = self.run_build(
            [
                (9, RATE_LIMIT),
                (0, "PLUGIN BUILT"),
                (9, RATE_LIMIT),
                (0, "LINT BUILT"),
                (9, RATE_LIMIT),
                (0, "ANDROID BUILT"),
                (9, RATE_LIMIT),
                (0, "BUILD SUCCESSFUL"),
            ]
        )
        self.assertEqual((proc.returncode, count, delays), (0, 8, ["30", "30", "30", "30"]))
        self.assertIn(RATE_LIMIT, proc.stdout)
        self.assertIn("PLUGIN BUILT", proc.stdout)
        self.assertIn("LINT BUILT", proc.stdout)
        self.assertIn("BUILD SUCCESSFUL", proc.stdout)

    def test_repeated_rate_limits_return_the_final_failure(self):
        for label, outcomes, expected_count in (
            ("plugin", [(8, RATE_LIMIT), (9, RATE_LIMIT), (11, RATE_LIMIT)], 3),
            ("lint", [(0, "plugin ok"), (8, RATE_LIMIT), (9, RATE_LIMIT), (11, RATE_LIMIT)], 4),
            ("android", [(0, "plugin ok"), (0, "lint ok"), (8, RATE_LIMIT), (9, RATE_LIMIT), (11, RATE_LIMIT)], 5),
            (
                "kotlin",
                [(0, "plugin ok"), (0, "lint ok"), (0, "android ok"), (8, RATE_LIMIT), (9, RATE_LIMIT), (11, RATE_LIMIT)],
                6,
            ),
        ):
            with self.subTest(phase=label):
                proc, count, delays = self.run_build(outcomes)
                self.assertEqual((proc.returncode, count, delays), (11, expected_count, ["30", "60"]))

    def test_unrelated_failure_stops_immediately_even_after_an_earlier_rate_limit(self):
        for phase, prefix in (
            ("plugin", []),
            ("lint", [(0, "plugin ok")]),
            ("android", [(0, "plugin ok"), (0, "lint ok")]),
            ("kotlin", [(0, "plugin ok"), (0, "lint ok"), (0, "android ok")]),
        ):
            for previous in ([], [(9, RATE_LIMIT)]):
                with self.subTest(phase=phase, previous=bool(previous)):
                    proc, count, delays = self.run_build([*prefix, *previous, (4, COMPILE_ERROR)])
                    self.assertEqual((proc.returncode, count), (4, len(prefix) + 1 + len(previous)))
                    self.assertEqual(len(delays), len(previous))

    def test_only_the_current_maven_central_download_failure_is_retried(self):
        for message in (RATE_LIMIT.replace("429", "403"), RATE_LIMIT.replace("repo.maven.apache.org", "other.test"),
                        RATE_LIMIT.splitlines()[2] + "\n" + COMPILE_ERROR, RATE_LIMIT + "\n" + COMPILE_ERROR):
            with self.subTest(message=message):
                proc, count, delays = self.run_build([(13, message)])
                self.assertEqual((proc.returncode, count, delays), (13, 1, []))

    def test_mixed_download_errors_build_failures_and_interrupts_are_not_retried(self):
        timeout_then_429 = """* What went wrong:
   > Could not GET 'https://repo.maven.apache.org/maven2/first.pom'.
      > Read timed out
   > Could not GET 'https://repo.maven.apache.org/maven2/second.pom'.
      > Received status code 429 from server: Too Many Requests
* Try:"""
        rate_limit_then_timeout = """* What went wrong:
   > Could not GET 'https://repo.maven.apache.org/maven2/first.pom'.
      > Received status code 429 from server: Too Many Requests
   > Could not GET 'https://repo.maven.apache.org/maven2/second.pom'.
      > Read timed out
* Try:"""
        for code, failure in (
            (10, timeout_then_429),
            (10, rate_limit_then_timeout),
            (11, RATE_LIMIT.replace("* Try:", "   > Received status code 403 from server: Forbidden\n* Try:")),
            (12, RATE_LIMIT.replace("* Try:", "   > Could not HEAD 'https://elsewhere.example/artifact'.\n* Try:")),
            (13, RATE_LIMIT.replace("* Try:", "   > There were failing tests.\n* Try:")),
            (14, RATE_LIMIT.replace("* Try:", "   > Compilation failed; see the compiler error output for details.\n* Try:")),
            (130, RATE_LIMIT),
        ):
            with self.subTest(code=code, failure=failure):
                proc, count, delays = self.run_build([(code, failure), (0, "unexpected retry")])
                self.assertEqual((proc.returncode, count, delays), (code, 1, []))

    def test_multiple_pure_maven_429_failures_in_one_build_still_retry(self):
        double_429 = """* What went wrong:
   > Could not GET 'https://repo.maven.apache.org/maven2/first.pom'.
      > Received status code 429 from server: Too Many Requests
   > Could not HEAD 'https://repo.maven.apache.org/maven2/second.pom'.
      > Received status code 429 from server: Too Many Requests
* Try:"""
        proc, count, delays = self.run_build(
            [
                (7, double_429),
                (0, "PLUGIN OK"),
                (0, "LINT OK"),
                (7, double_429),
                (0, "ANDROID OK"),
                (0, "BUILD SUCCESSFUL"),
            ]
        )
        self.assertEqual((proc.returncode, count, delays), (0, 6, ["30", "30"]))

    def test_retries_identify_the_attempt_and_follow_a_head_request(self):
        proc, count, delays = self.run_build(
            [(7, RATE_LIMIT.replace("GET", "HEAD")), (0, "plugin ok"), (0, "lint ok"), (0, "android ok"), (0, "kotlin ok")]
        )
        self.assertEqual((proc.returncode, count, delays), (0, 5, ["30"]))
        self.assertIn("attempt 2 of 3", proc.stderr)

    def test_retries_preserve_caller_arguments_verbatim_without_injecting_refresh_dependencies(self):
        with tempfile.TemporaryDirectory() as temp:
            work = Path(temp)
            scripts = work / "scripts"
            scripts.mkdir()
            shutil.copy2(SCRIPT.with_name("gradle-with-maven-retry.sh"), scripts)
            gradle = work / "gradlew"
            gradle.write_text(
                "#!/usr/bin/env python3\nimport json, sys\nfrom pathlib import Path\n"
                "calls = Path('calls')\n"
                "index = len(calls.read_text().splitlines()) if calls.exists() else 0\n"
                "with calls.open('a') as log: print(json.dumps(sys.argv[1:]), file=log)\n"
                "code, message = json.loads(Path('outcomes').read_text())[index]\n"
                "print(message, file=sys.stderr)\nsys.exit(code)\n"
            )
            gradle.chmod(0o755)
            sleep = work / "sleep"
            sleep.write_text('#!/bin/sh\necho "$1" >> delays\n')
            sleep.chmod(0o755)
            env = {**os.environ, "PATH": temp + os.pathsep + os.environ["PATH"]}

            (work / "outcomes").write_text(json.dumps([(9, RATE_LIMIT), (9, RATE_LIMIT), (0, "ok")]))
            proc = subprocess.run(
                ["bash", str(scripts / "gradle-with-maven-retry.sh"), "--no-daemon", "assembleDebug"],
                cwd=work,
                text=True,
                capture_output=True,
                env=env,
            )
            self.assertEqual(0, proc.returncode, proc.stderr)
            recorded = [json.loads(line) for line in (work / "calls").read_text().splitlines()]
            self.assertEqual(
                [
                    ["--no-daemon", "assembleDebug"],
                    ["--no-daemon", "assembleDebug"],
                    ["--no-daemon", "assembleDebug"],
                ],
                recorded,
            )
            self.assertEqual(["30", "60"], (work / "delays").read_text().splitlines())

            (work / "calls").unlink()
            (work / "delays").unlink()
            (work / "outcomes").write_text(json.dumps([(9, RATE_LIMIT), (0, "ok")]))
            offline_proc = subprocess.run(
                ["bash", str(scripts / "gradle-with-maven-retry.sh"), "--offline", "assembleDebug"],
                cwd=work,
                text=True,
                capture_output=True,
                env=env,
            )
            self.assertEqual(0, offline_proc.returncode, offline_proc.stderr)
            offline_recorded = [json.loads(line) for line in (work / "calls").read_text().splitlines()]
            self.assertEqual(
                [
                    ["--offline", "assembleDebug"],
                    ["--offline", "assembleDebug"],
                ],
                offline_recorded,
            )
            self.assertEqual(["30"], (work / "delays").read_text().splitlines())

            (work / "calls").unlink()
            (work / "delays").unlink()
            (work / "outcomes").write_text(json.dumps([(9, RATE_LIMIT), (0, "ok")]))
            refresh_proc = subprocess.run(
                [
                    "bash",
                    str(scripts / "gradle-with-maven-retry.sh"),
                    "--refresh-dependencies",
                    "--no-daemon",
                    "assembleDebug",
                ],
                cwd=work,
                text=True,
                capture_output=True,
                env=env,
            )
            self.assertEqual(0, refresh_proc.returncode, refresh_proc.stderr)
            refresh_recorded = [json.loads(line) for line in (work / "calls").read_text().splitlines()]
            self.assertEqual(
                [
                    ["--refresh-dependencies", "--no-daemon", "assembleDebug"],
                    ["--refresh-dependencies", "--no-daemon", "assembleDebug"],
                ],
                refresh_recorded,
            )
            self.assertEqual(["30"], (work / "delays").read_text().splitlines())

    def test_retries_preserve_zero_whitespace_and_empty_arguments_across_shells(self):
        with tempfile.TemporaryDirectory() as temp:
            work = Path(temp)
            scripts = work / "scripts"
            scripts.mkdir()
            shutil.copy2(SCRIPT.with_name("gradle-with-maven-retry.sh"), scripts)
            gradle = work / "gradlew"
            gradle.write_text(
                "#!/usr/bin/env python3\nimport json, sys\nfrom pathlib import Path\n"
                "calls = Path('calls')\n"
                "index = len(calls.read_text().splitlines()) if calls.exists() else 0\n"
                "with calls.open('a') as log: print(json.dumps(sys.argv[1:]), file=log)\n"
                "code, message = json.loads(Path('outcomes').read_text())[index]\n"
                "print(message, file=sys.stderr)\nsys.exit(code)\n"
            )
            gradle.chmod(0o755)
            sleep = work / "sleep"
            sleep.write_text('#!/bin/sh\necho "$1" >> delays\n')
            sleep.chmod(0o755)
            env = {**os.environ, "PATH": temp + os.pathsep + os.environ["PATH"]}

            for shell in ("bash", "/bin/bash"):
                for argv in (
                    [],
                    ["-Pmsg=hello world", "assembleDebug"],
                    [""],
                    ["-Pmsg=hello world", ""],
                ):
                    with self.subTest(shell=shell, argv=argv):
                        for path in (work / "calls", work / "delays"):
                            if path.exists():
                                path.unlink()
                        (work / "outcomes").write_text(json.dumps([(9, RATE_LIMIT), (0, "ok")]))
                        proc = subprocess.run(
                            [shell, str(scripts / "gradle-with-maven-retry.sh"), *argv],
                            cwd=work,
                            text=True,
                            capture_output=True,
                            env=env,
                        )
                        self.assertEqual(0, proc.returncode, proc.stderr)
                        recorded = [json.loads(line) for line in (work / "calls").read_text().splitlines()]
                        self.assertEqual([argv, argv], recorded)
                        self.assertEqual(["30"], (work / "delays").read_text().splitlines())

    def test_retry_script_uses_repo_gradlew_when_invoked_from_external_cwd(self):
        with tempfile.TemporaryDirectory() as temp:
            work = Path(temp)
            repo = work / "repo"
            scripts = repo / "scripts"
            scripts.mkdir(parents=True)
            shutil.copy2(SCRIPT.with_name("gradle-with-maven-retry.sh"), scripts)
            external = work / "consumer"
            external.mkdir()
            calls = work / "calls"
            outcomes = work / "outcomes"
            outcomes.write_text(json.dumps([(9, RATE_LIMIT), (0, "BUILD SUCCESSFUL")]))
            gradlew = repo / "gradlew"
            gradlew.write_text(
                "#!/usr/bin/env python3\nimport json, os, sys\nfrom pathlib import Path\n"
                f"calls = Path({str(calls)!r})\n"
                "index = len(calls.read_text().splitlines()) if calls.exists() else 0\n"
                "with calls.open('a') as log: print(json.dumps([os.getcwd(), sys.argv[1:]]), file=log)\n"
                f"code, message = json.loads(Path({str(outcomes)!r}).read_text())[index]\n"
                "print(message, file=sys.stderr)\nsys.exit(code)\n"
            )
            gradlew.chmod(0o755)
            sleep = work / "sleep"
            sleep.write_text(f'#!/bin/sh\necho "$1" >> {work / "delays"}\n')
            sleep.chmod(0o755)
            proc = subprocess.run(
                ["bash", str(scripts / "gradle-with-maven-retry.sh"), "--no-daemon", "-p", str(external), "assembleDebug"],
                cwd=external,
                text=True,
                capture_output=True,
                env={**os.environ, "PATH": str(work) + os.pathsep + os.environ["PATH"]},
            )
            self.assertEqual(0, proc.returncode, proc.stderr)
            recorded = [json.loads(line) for line in calls.read_text().splitlines()]
            self.assertEqual(
                [
                    [str(external.resolve()), ["--no-daemon", "-p", str(external), "assembleDebug"]],
                    [str(external.resolve()), ["--no-daemon", "-p", str(external), "assembleDebug"]],
                ],
                recorded,
            )

    def test_retry_script_prefers_cwd_gradlew_when_present(self):
        with tempfile.TemporaryDirectory() as temp:
            work = Path(temp)
            repo = work / "repo"
            scripts = repo / "scripts"
            scripts.mkdir(parents=True)
            shutil.copy2(SCRIPT.with_name("gradle-with-maven-retry.sh"), scripts)
            (repo / "gradlew").write_text("#!/bin/sh\necho repo-wrapper >&2\nexit 99\n")
            (repo / "gradlew").chmod(0o755)
            archive = work / "archive"
            archive.mkdir()
            (archive / "gradlew").write_text("#!/bin/sh\necho archive-wrapper\n")
            (archive / "gradlew").chmod(0o755)
            proc = subprocess.run(
                ["bash", str(scripts / "gradle-with-maven-retry.sh"), ":library:assembleRelease"],
                cwd=archive,
                text=True,
                capture_output=True,
            )
            self.assertEqual(0, proc.returncode, proc.stderr)
            self.assertIn("archive-wrapper", proc.stdout)

    def test_release_staging_retries_a_dokka_throttle_and_propagates_the_next_failure(self):
        dokka = RATE_LIMIT.replace("example.pom", "org/jetbrains/dokka/dokka-core/2.2.0/dokka-core-2.2.0.pom")
        proc, count, delays = self.run_build([(1, dokka), (7, COMPILE_ERROR)], stage_release=True)
        self.assertEqual((proc.returncode, count, delays), (7, 2, ["30"]))
        self.assertIn(dokka, proc.stdout)
        self.assertIn(COMPILE_ERROR, proc.stdout)

    def test_release_staging_verifies_and_stages_all_eight_artifacts_and_inventories(self):
        with tempfile.TemporaryDirectory() as temp:
            work = Path(temp)
            scripts = work / "scripts"
            scripts.mkdir()
            shutil.copy2(SCRIPT.with_name("stage-release.sh"), scripts)
            shutil.copy2(SCRIPT.with_name("gradle-with-maven-retry.sh"), scripts)
            shutil.copy2(SCRIPT.with_name("release_manifest.py"), scripts)
            shutil.copytree(SCRIPT.with_name("parchment_verify"), scripts / "parchment_verify")
            (work / "gradle.properties").write_text("VERSION_NAME=2.9.0\n", encoding="utf-8")
            for module in ("library", "recyclerview", "adpf", "layout-compiler", "compose", "compose-native", "coroutines"):
                (work / module).mkdir()
                (work / module / "gradle.lockfile").write_text("empty=\n", encoding="utf-8")
            stale_dir = work / "build/release-inputs"
            stale_dir.mkdir(parents=True)
            for stale in (
                "parchment-2.0.0.aar", "mobi.parchment.layout-compiler.gradle.plugin-2.0.0.pom",
                "parchment-compose-native-2.0.0-sources.jar", "parchment-bom-2.0.0.module",
                "parchment-coroutines-2.0.0-javadoc.jar",
            ):
                (stale_dir / stale).write_text("stale", encoding="utf-8")
            gradle = work / "gradlew"
            gradle.write_text(
                "#!/usr/bin/env python3\nimport sys\nfrom pathlib import Path\n"
                "repo = next(a.split('=', 1)[1] for a in sys.argv[1:] if a.startswith('-Dmaven.repo.local='))\n"
                "compose = '-p' in sys.argv and sys.argv[sys.argv.index('-p')+1] == 'examples/compose'\n"
                "assert '--offline' in sys.argv and '-PVERSION_NAME=3.0.0' in sys.argv\n"
                "assert sys.argv.count(':stageComposeBomPom') == int(compose)\n"
                "kotlin = ('parchment-compose', 'parchment-compose-native', 'parchment-coroutines')\n"
                "assert all((':' + a + ':publishToMavenLocal' in sys.argv) == compose for a in kotlin)\n"
                "assert (':bom:publishToMavenLocal' in sys.argv) != compose\n"
                "for artifact in kotlin if compose else ('parchment', 'parchment-recyclerview', 'parchment-adpf'):\n"
                "    d = Path(repo) / 'mobi' / 'parchment' / artifact / '3.0.0'\n"
                "    d.mkdir(parents=True, exist_ok=True)\n"
                "    for suffix in ('.aar', '.pom', '.module', '-sources.jar', '-javadoc.jar'):\n"
                "        (d / f'{artifact}-3.0.0{suffix}').write_text(f'{artifact}{suffix}', encoding='utf-8')\n"
                "if compose:\n"
                "    inputs = Path(repo) / 'consumer-inputs'\n"
                "    inputs.mkdir()\n"
                "    (inputs / 'compose-bom-1.0.pom').write_bytes(b'compose platform')\n"
                "    sys.exit(0)\n"
                "bom = Path(repo) / 'mobi' / 'parchment' / 'parchment-bom' / '3.0.0'\n"
                "bom.mkdir(parents=True, exist_ok=True)\n"
                "for suffix in ('.pom', '.module'): (bom / f'parchment-bom-3.0.0{suffix}').write_text('platform')\n"
                "plugin_dir = Path(repo) / 'mobi' / 'parchment' / 'parchment-layout-compiler' / '3.0.0'\n"
                "plugin_dir.mkdir(parents=True, exist_ok=True)\n"
                "for suffix in ('.jar', '.pom', '.module', '-sources.jar', '-javadoc.jar'):\n"
                "    (plugin_dir / f'parchment-layout-compiler-3.0.0{suffix}').write_text(\n"
                "        f'plugin{suffix}', encoding='utf-8'\n"
                "    )\n"
                "marker_dir = (\n"
                "    Path(repo) / 'mobi' / 'parchment' / 'layout-compiler'\n"
                "    / 'mobi.parchment.layout-compiler.gradle.plugin' / '3.0.0'\n"
                ")\n"
                "marker_dir.mkdir(parents=True, exist_ok=True)\n"
                "(marker_dir / 'mobi.parchment.layout-compiler.gradle.plugin-3.0.0.pom').write_text(\n"
                "    'marker', encoding='utf-8'\n"
                ")\n",
                encoding="utf-8",
            )
            gradle.chmod(0o755)
            (scripts / "check_maven_archives.py").write_text(
                "import json, sys\nwith open('archive_checks', 'a') as f: print(json.dumps(sys.argv[1:]), file=f)\n",
                encoding="utf-8",
            )
            (scripts / "verify_consumer_archives.py").write_text(
                "import sys\nfrom pathlib import Path\n"
                "pom = Path(sys.argv[1]) / 'consumer-inputs' / 'compose-bom-1.0.pom'\n"
                "assert pom.read_bytes() == b'compose platform'\n"
                "with open('consumer_check', 'w') as f: print(sys.argv[2], file=f)\n",
                encoding="utf-8",
            )
            (scripts / "maven_inventory.py").write_text(
                "import json, sys\n"
                "marker = sys.argv[sys.argv.index('--marker-pom') + 1] if '--marker-pom' in sys.argv else None\n"
                "print(json.dumps({'pom': sys.argv[1], 'artifact': sys.argv[2], 'lock': sys.argv[3] if len(sys.argv) > 3 else None, 'marker': marker}))\n",
                encoding="utf-8",
            )
            proc = subprocess.run(
                ["bash", str(scripts / "stage-release.sh"), "--offline", "-PVERSION_NAME=3.0.0"],
                cwd=work,
                text=True,
                capture_output=True,
            )
            self.assertEqual(0, proc.returncode, proc.stdout + proc.stderr)
            archive_calls = [
                json.loads(line)
                for line in (work / "archive_checks").read_text(encoding="utf-8").splitlines()
            ]
            self.assertEqual(
                ["library", "recyclerview", "adpf", "layout-compiler", "compose", "compose-native", "coroutines"],
                [call[0] for call in archive_calls],
            )
            self.assertEqual("--marker-pom", archive_calls[3][2])
            self.assertTrue(
                archive_calls[3][3].endswith(
                    "/mobi/parchment/layout-compiler/mobi.parchment.layout-compiler.gradle.plugin/3.0.0/"
                    "mobi.parchment.layout-compiler.gradle.plugin-3.0.0.pom"
                )
            )
            self.assertEqual("3.0.0", (work / "consumer_check").read_text(encoding="utf-8").strip())
            staged = sorted(p.name for p in (work / "build/release-inputs").iterdir())
            self.assertNotIn("compose-bom-1.0.pom", staged)
            expected = sorted(
                [
                    f"{artifact}-3.0.0{suffix}"
                    for artifact in ("parchment", "parchment-recyclerview", "parchment-adpf",
                                     "parchment-compose", "parchment-compose-native", "parchment-coroutines")
                    for suffix in (".aar", ".pom", ".module", "-sources.jar", "-javadoc.jar")
                ]
                + [
                    f"parchment-layout-compiler-3.0.0{suffix}"
                    for suffix in (".jar", ".pom", ".module", "-sources.jar", "-javadoc.jar")
                ]
                + [
                    "mobi.parchment.layout-compiler.gradle.plugin-3.0.0.pom",
                    "parchment-bom-3.0.0.pom", "parchment-bom-3.0.0.module",
                    "parchment-bom-components.cdx.json",
                    "parchment-compose-components.cdx.json",
                    "parchment-compose-native-components.cdx.json",
                    "parchment-coroutines-components.cdx.json",
                    "parchment-adpf-components.cdx.json",
                    "parchment-components.cdx.json",
                    "parchment-layout-compiler-components.cdx.json",
                    "parchment-recyclerview-components.cdx.json",
                ]
            )
            self.assertEqual(expected, staged)
            for module, artifact, suffix in (
                ("library", "parchment", ".aar"),
                ("recyclerview", "parchment-recyclerview", ".aar"),
                ("adpf", "parchment-adpf", ".aar"),
                ("layout-compiler", "parchment-layout-compiler", ".jar"),
                ("compose", "parchment-compose", ".aar"),
                ("compose-native", "parchment-compose-native", ".aar"),
                ("coroutines", "parchment-coroutines", ".aar"),
                ("bom", "parchment-bom", ".pom"),
            ):
                with self.subTest(module=module):
                    path = stale_dir / f"{artifact}-components.cdx.json"
                    inventory = json.loads(path.read_text(encoding="utf-8"))
                    self.assertTrue(inventory["pom"].endswith(f"/{artifact}/3.0.0/{artifact}-3.0.0.pom"))
                    self.assertEqual(inventory["artifact"], inventory["pom"].removesuffix(".pom") + suffix)
                    self.assertEqual(inventory["lock"], None if module == "bom" else f"{module}/gradle.lockfile")
                    self.assertEqual(inventory["marker"], archive_calls[3][3] if module == "layout-compiler" else None)

    def test_success_needs_no_retry(self):
        proc, count, delays = self.run_build(
            [(0, "PLUGIN OK"), (0, "LINT OK"), (0, "ANDROID OK"), (0, "BUILD SUCCESSFUL")]
        )
        self.assertEqual((proc.returncode, count, delays), (0, 4, []))
