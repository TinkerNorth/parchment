import json
import os
from pathlib import Path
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
    def run_build(self, outcomes):
        with tempfile.TemporaryDirectory() as temp:
            work = Path(temp)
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
            proc = subprocess.run(["bash", SCRIPT], cwd=work, text=True, capture_output=True,
                                  env={**os.environ, "PATH": temp + os.pathsep + os.environ["PATH"]})
            self.assertTrue((work / "calls").exists(), proc.stderr)
            calls = (work / "calls").read_text().splitlines()
            for call in calls:
                for arg in ("clean", ":recyclerview:resolveRuntimeDependencies", "--no-build-cache", "--no-configuration-cache",
                            ":library:assembleDebug", ":recyclerview:assembleDebug", ":sample:assembleDebug"):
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

    def test_success_needs_no_retry(self):
        proc, count, delays = self.run_build([(0, "BUILD SUCCESSFUL")])
        self.assertEqual((proc.returncode, count, delays), (0, 1, []))
