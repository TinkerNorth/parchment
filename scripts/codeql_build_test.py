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
    def run_build(self, outcomes, *, stage_release=False):
        with tempfile.TemporaryDirectory() as temp:
            work = Path(temp)
            scripts = work / "scripts"
            scripts.mkdir()
            entrypoint = SCRIPT.with_name("stage-release.sh") if stage_release else SCRIPT
            shutil.copy2(entrypoint, scripts)
            shutil.copy2(SCRIPT.with_name("gradle-with-maven-retry.sh"), scripts)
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
                required = ["--max-workers=2", ":library:publishToMavenLocal", ":recyclerview:publishToMavenLocal"]
                repositories = {arg for call in calls for arg in call.split() if arg.startswith("-Dmaven.repo.local=")}
                self.assertEqual(len(repositories), 1)
            else:
                required = ["clean", ":recyclerview:resolveRuntimeDependencies", "--no-build-cache",
                            "--no-configuration-cache", ":library:assembleDebug", ":recyclerview:assembleDebug",
                            ":sample:assembleDebug"]
            for call in calls:
                for arg in required:
                    self.assertIn(arg, call.split())
            delays = (work / "delays").read_text().splitlines() if (work / "delays").exists() else []
            return proc, len(calls), delays

    def test_rate_limit_retries_the_clean_traced_build_and_preserves_output(self):
        proc, count, delays = self.run_build([(9, RATE_LIMIT), (0, "BUILD SUCCESSFUL")])
        self.assertEqual((proc.returncode, count, delays), (0, 2, ["30"]))
        self.assertIn(RATE_LIMIT, proc.stdout)
        self.assertIn("BUILD SUCCESSFUL", proc.stdout)

    def test_repeated_rate_limits_return_the_final_failure(self):
        proc, count, delays = self.run_build([(8, RATE_LIMIT), (9, RATE_LIMIT), (11, RATE_LIMIT)])
        self.assertEqual((proc.returncode, count, delays), (11, 3, ["30", "60"]))

    def test_unrelated_failure_stops_immediately_even_after_an_earlier_rate_limit(self):
        for previous in ([], [(9, RATE_LIMIT)]):
            with self.subTest(previous=bool(previous)):
                proc, count, delays = self.run_build([*previous, (4, COMPILE_ERROR)])
                self.assertEqual((proc.returncode, count), (4, 1 + len(previous)))
                self.assertEqual(len(delays), len(previous))

    def test_only_the_current_maven_central_download_failure_is_retried(self):
        for message in (RATE_LIMIT.replace("429", "403"), RATE_LIMIT.replace("repo.maven.apache.org", "other.test"),
                        RATE_LIMIT.splitlines()[2] + "\n" + COMPILE_ERROR, RATE_LIMIT + "\n" + COMPILE_ERROR):
            with self.subTest(message=message):
                proc, count, delays = self.run_build([(13, message)])
                self.assertEqual((proc.returncode, count, delays), (13, 1, []))

    def test_release_staging_retries_a_dokka_throttle_and_propagates_the_next_failure(self):
        dokka = RATE_LIMIT.replace("example.pom", "org/jetbrains/dokka/dokka-core/2.2.0/dokka-core-2.2.0.pom")
        proc, count, delays = self.run_build([(1, dokka), (7, COMPILE_ERROR)], stage_release=True)
        self.assertEqual((proc.returncode, count, delays), (7, 2, ["30"]))
        self.assertIn(dokka, proc.stdout)
        self.assertIn(COMPILE_ERROR, proc.stdout)

    def test_success_needs_no_retry(self):
        proc, count, delays = self.run_build([(0, "BUILD SUCCESSFUL")])
        self.assertEqual((proc.returncode, count, delays), (0, 1, []))
