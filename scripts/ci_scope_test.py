from contextlib import redirect_stderr, redirect_stdout
from fnmatch import fnmatchcase
from io import StringIO
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import patch

from ci_scope import (
    check_build_gate,
    check_instrumented_gate,
    check_root_markdown_hygiene,
    classify_scope,
    is_docs_only_path,
    is_host_only_path,
    main,
    scope_flags,
)

BASE, HEAD, MERGE = ("a" * 40, "b" * 40, "c" * 40)
PARENTS = f"{MERGE} {BASE} {HEAD}\n".encode()
REPO_ROOT = Path(__file__).resolve().parents[1]


def change(path, status="100644 100644", kind="M"):
    return f":{status} a1b2c3d d4e5f6a {kind}\0{path}\0".encode()


class ChangeScopeTest(unittest.TestCase):
    def classify(self, records, parents=PARENTS, event="pull_request"):
        with patch("ci_scope.git", side_effect=[parents, records]):
            return classify_scope(event, MERGE, BASE, HEAD)

    def test_verified_docs_and_website_paths_classify_as_docs_only(self):
        records = (
            change("README.md")
            + change("CHANGELOG.md")
            + change("CONTRIBUTING.md")
            + change("SECURITY.md")
            + change("CODE_OF_CONDUCT.md")
            + change("THIRD_PARTY.md")
            + change("LICENSE")
            + change(".github/FUNDING.yml")
            + change(".github/pull_request_template.md")
            + change(".github/ISSUE_TEMPLATE/bug_report.yml")
            + change(".github/ISSUE_TEMPLATE/config.yml")
            + change("docs/USAGE.md")
            + change("docs/history/eclipse.md")
            + change("docs/images/diagram.png", "000000 100644", "A")
            + change("website/README.md")
            + change("website/capture/README.md")
            + change("website/src/styles/site.css")
            + change("website/src/components/Home.astro")
            + change("website/src/pages/[...path].astro")
            + change("website/src/content/stable/start.md")
            + change("website/src/scripts/site.js")
            + change("website/src/lib/guides.mjs")
            + change("website/public/mark.svg")
            + change("website/public/motion/depth.mp4")
            + change("website/public/screens/featured-open_atlas.png", "000000 100644", "A")
            + change("website/public/motion/carousel-thumb.webp", "100644 000000", "D")
            + change("website/tests/website.spec.mjs")
            + change("website/tests/output.test.mjs")
            + change("website/tests/production.smoke.mjs")
        )
        self.assertEqual("docs-only", self.classify(records))

    def test_pure_jvm_and_host_tooling_paths_classify_as_host_only(self):
        doc_edit = change("docs/USAGE.md")
        self.assertTrue(is_host_only_path("docs/USAGE.md"))
        self.assertEqual("docs-only", self.classify(doc_edit))

        host_paths = (
            "layout-compiler/src/main/java/mobi/parchment/layoutcompiler/LayoutCompiler.java",
            "layout-compiler/src/test/java/mobi/parchment/layoutcompiler/LayoutCompilerTest.java",
            "layout-compiler/src/test/resources/fixture.xml",
            "lint/src/main/java/mobi/parchment/lint/Detector.java",
            "lint/src/test/java/mobi/parchment/lint/DetectorTest.java",
            "lint/src/main/resources/META-INF/services/com.android.tools.lint.client.api.IssueRegistry",
            "scripts/foo.py",
            "scripts/check_compose_apk.py",
            "scripts/check_version_consistency.py",
            "scripts/run_python_coverage.py",
            "scripts/parchment_verify/archives.py",
            "scripts/dokka_2_4_0_bookmarks.json",
            "checks/ci/python-tools.txt",
            "ruff.toml",
            ".github/dependabot.yml",
        )
        for path in host_paths:
            with self.subTest(path=path):
                self.assertFalse(is_docs_only_path(path))
                self.assertTrue(is_host_only_path(path))
                self.assertEqual("host-only", self.classify(change(path)))
                self.assertEqual("host-only", self.classify(doc_edit + change(path)))

        combined = doc_edit + b"".join(change(path) for path in host_paths)
        self.assertEqual("host-only", self.classify(combined))

        # Any executable mode change or rename on a host-only path must still fail closed.
        self.assertEqual("android", self.classify(change("scripts/foo.py", "100644 100755")))
        self.assertEqual("android", self.classify(change("scripts/foo.py", "000000 100755", "A")))
        self.assertEqual("android", self.classify(change("scripts/old.py", kind="R100") + b"scripts/new.py\0"))

        # Mixing host-only paths with any Android/build/scope file must fail closed.
        host_edit = change("lint/src/main/java/mobi/parchment/lint/Detector.java")
        for android_path in (
            "library/src/main/java/mobi/parchment/Adapter.java",
            "scripts/ci_scope.py",
            ".github/workflows/android-ci.yml",
            "lint/build.gradle.kts",
            "layout-compiler/build.gradle.kts",
        ):
            with self.subTest(mixed_with=android_path):
                self.assertEqual("android", self.classify(host_edit + change(android_path)))

    def test_workflows_gradle_scripts_code_and_ambiguous_paths_require_android_checks(self):
        doc_edit = change("docs/USAGE.md")
        for path in (
            ".github/workflows/android-ci.yml",
            ".github/workflows/website.yml",
            ".github/workflows/codeql.yml",
            ".github/workflows/security.yml",
            ".githooks/pre-commit",
            ".security/allowlist.yaml",
            ".gitignore",
            ".editorconfig",
            "build.gradle.kts",
            "settings.gradle.kts",
            "settings-gradle.lockfile",
            "gradle.properties",
            "gradlew",
            "gradlew.bat",
            "gradle/libs.versions.toml",
            "gradle/wrapper/gradle-wrapper.jar",
            "build-logic/src/main/kotlin/Convention.kt",
            "layout-compiler/build.gradle.kts",
            "layout-compiler/gradle.lockfile",
            "layout-compiler/settings.gradle.kts",
            "layout-compiler/src/build.gradle.kts",
            "lint/build.gradle.kts",
            "lint/gradle.lockfile",
            "lint/settings.gradle.kts",
            "lint/src/build.gradle.kts",
            "checks/ci/script.sh",
            "checks/ci/build.gradle.kts",
            "scripts/ci_scope.py",
            "scripts/android-gates.sh",
            "scripts/android_reports.py",
            "scripts/stage-release.sh",
            "scripts/gradle-with-maven-retry.sh",
            "scripts/recover-emulator-launcher.sh",
            "scripts/record-input-windows.sh",
            "scripts/check_showcase_apk.py",
            "scripts/check_showcase_launch.py",
            "scripts/verify_process_death.py",
            "scripts/parchment_verify/__init__.py",
            "scripts/parchment_verify/source_lex.py",
            "scripts/custom.sh",
            "library/src/main/java/mobi/parchment/Adapter.java",
            "library/gradle.lockfile",
            "recyclerview/README.md",
            "recyclerview/src/main/java/Foo.java",
            "adpf/src/androidTest/java/mobi/parchment/adpf/AdpfInstrumentedTest.java",
            "compose/src/main/java/mobi/parchment/compose/Shelf.kt",
            "compose-native/src/main/java/mobi/parchment/compose/lazy/State.kt",
            "coroutines/src/main/java/mobi/parchment/coroutines/ScrollAwait.kt",
            "sample/src/main/res/drawable/a.webp",
            "benchmark/README.md",
            "benchmark/scripts/suite.py",
            "checks/upgrade/check.py",
            "checks/mosaic-trial/check_apk.py",
            "checks/mosaic-trial/gradle.lockfile",
            "examples/compose/README.md",
            "examples/compose/build.gradle.kts",
            "config/spotless/license-header.java",
            "website/recipes/com/example/coast/DepthActivity.kt",
            "website/recipes/DepthJavaActivity.java",
            "website/recipes/motion_depth.xml",
            "website/scripts/sources.mjs",
            "website/scripts/check_reference.py",
            "website/capture/encode.py",
            "website/capture/manifest.json",
            "website/tests/consumer/check.py",
            "website/tests/consumer/app/src/test/java/com/example/coast/GuideTest.kt",
            "website/tests/consumer/app/src/test/java/com/example/coast/MotionTest.kt",
            "website/tests/consumer/app/src/test/java/com/example/coast/NextGridTest.kt",
            "website/tests/consumer/app/src/test/java/com/example/coast/PreviewMotionTest.kt",
            "website/tests/consumer/GuideFragments.java.in",
            "website/versions.json",
            "website/package.json",
            "website/package-lock.json",
            "website/astro.config.mjs",
            "website/playwright.config.mjs",
            "website/playwright.smoke.config.mjs",
            "docs/Example.java",
            "docs/Sample.kt",
            "docs/layout.xml",
            "docs/helper.sh",
            "docs/tool.py",
            "website/src/Bad.java",
            "website/src/Bad.kt",
            "website/src/Bad.xml",
            "website/public/script.sh",
            "docs/../library/Adapter.java",
            "lint/src/../build.gradle.kts",
            "/docs/USAGE.md",
            "/lint/src/Foo.java",
            "docs//USAGE.md",
            "docs/./USAGE.md",
            "website/src/styles/bad\nname.css",
            "scripts/bad\nname.py",
            "unknown-top-level.txt",
        ):
            with self.subTest(path=path):
                self.assertFalse(is_docs_only_path(path))
                self.assertFalse(is_host_only_path(path))
                self.assertEqual("android", self.classify(doc_edit + change(path)))

    def test_empty_malformed_mode_changed_or_rename_records_require_android_checks(self):
        doc_edit = change("docs/USAGE.md")
        for records in (
            b"",
            doc_edit[:-1],
            doc_edit + b"broken\0",
            b"\xff\xfe\0docs/USAGE.md\0",
            change("docs/USAGE.md", "100644 120000", "T"),
            change("docs/USAGE.md", "100644 100755"),
            change("docs/USAGE.md", "000000 100755", "A"),
            change("docs/USAGE.md", "160000 160000"),
            change("library/Old.java", kind="R100") + b"docs/new.md\0",
            change("docs/old.md", kind="R097") + b"library/New.java\0",
            change("docs/old.md", kind="C100") + b"docs/copy.md\0",
        ):
            with self.subTest(raw=records):
                self.assertEqual("android", self.classify(records))

    def test_non_pull_request_events_and_invalid_git_state_always_run_full_checks(self):
        for event in ("push", "merge_group", "workflow_dispatch", "schedule", "release", "pull_request_target", ""):
            with self.subTest(event=event), patch("ci_scope.git") as command:
                self.assertEqual("android", classify_scope(event, MERGE, BASE, HEAD))
                command.assert_not_called()

        for parents in (
            b"",
            MERGE.encode(),
            f"{MERGE} {HEAD} {BASE}".encode(),
            f"{MERGE} {BASE}".encode(),
            f"{HEAD} {BASE} {HEAD}".encode(),
        ):
            with self.subTest(parents=parents):
                self.assertEqual("android", self.classify(change("docs/USAGE.md"), parents))

        diagnostic = StringIO()
        with redirect_stderr(diagnostic), patch(
            "ci_scope.git", side_effect=subprocess.CalledProcessError(128, "git")
        ):
            self.assertEqual("android", classify_scope("pull_request", MERGE, BASE, HEAD))
        self.assertIn("running all checks", diagnostic.getvalue())

        for bad_shas in (
            ("", BASE, HEAD),
            (MERGE, "", HEAD),
            (MERGE, BASE, ""),
            ("not-a-sha", BASE, HEAD),
            (MERGE.upper(), BASE, HEAD),
        ):
            with self.subTest(shas=bad_shas), patch("ci_scope.git") as command:
                self.assertEqual("android", classify_scope("pull_request", *bad_shas))
                command.assert_not_called()

    def test_git_diff_invocation_disables_renames_and_external_diffs(self):
        recorded = []

        def fake_git(*args):
            recorded.append(args)
            return PARENTS if args[0] == "rev-list" else change("docs/USAGE.md")

        with patch("ci_scope.git", side_effect=fake_git):
            self.assertEqual("docs-only", classify_scope("pull_request", MERGE, BASE, HEAD))
        self.assertEqual(2, len(recorded))
        self.assertIn("--no-renames", recorded[1])
        self.assertIn("--no-ext-diff", recorded[1])
        self.assertIn("--ignore-submodules=none", recorded[1])

    def test_cli_classify_and_check_build_emit_exact_flags_and_reject_bad_usage(self):
        self.assertEqual(("false", "false"), scope_flags("docs-only"))
        self.assertEqual(("true", "false"), scope_flags("host-only"))
        self.assertEqual(("true", "true"), scope_flags("android"))

        for event, records, expected in (
            (
                "pull_request",
                change("docs/USAGE.md"),
                "scope=docs-only\nrun_android=false\nrun_emulators=false\n",
            ),
            (
                "pull_request",
                change("lint/src/main/java/mobi/parchment/lint/Detector.java"),
                "scope=host-only\nrun_android=true\nrun_emulators=false\n",
            ),
            (
                "pull_request",
                change("library/src/main/java/mobi/parchment/Adapter.java"),
                "scope=android\nrun_android=true\nrun_emulators=true\n",
            ),
            (
                "merge_group",
                change("lint/src/main/java/mobi/parchment/lint/Detector.java"),
                "scope=android\nrun_android=true\nrun_emulators=true\n",
            ),
        ):
            with self.subTest(event=event, expected=expected):
                env = {
                    "GITHUB_EVENT_NAME": event,
                    "GITHUB_SHA": MERGE,
                    "BASE_SHA": BASE,
                    "HEAD_SHA": HEAD,
                }
                output = StringIO()
                with (
                    patch.dict("os.environ", env, clear=True),
                    patch("ci_scope.git", side_effect=[PARENTS, records]),
                    redirect_stdout(output),
                ):
                    main(["classify"])
                self.assertEqual(expected, output.getvalue())

        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / "README.md").write_text("# Clean\n", encoding="utf-8")
            base_env = {
                "GITHUB_EVENT_NAME": "pull_request",
                "CLASSIFICATION": "success",
                "SCOPE": "docs-only",
                "RUN_ANDROID": "false",
            }
            with patch("ci_scope.Path.cwd", return_value=root):
                with patch.dict("os.environ", base_env, clear=True):
                    main(["check-build"])
                with patch.dict("os.environ", {**base_env, "RUN_EMULATORS": "false"}, clear=True):
                    main(["check-build"])
                with patch.dict("os.environ", {**base_env, "RUN_EMULATORS": "true"}, clear=True):
                    with self.assertRaises(ValueError):
                        main(["check-build"])

        with patch.dict("os.environ", {"GITHUB_EVENT_NAME": "pull_request"}, clear=True):
            with self.assertRaises(SystemExit):
                main(["unknown"])

    def test_build_and_instrumented_gates_enforce_exact_scope_contracts(self):
        check_build_gate("pull_request", "success", "docs-only", "false")
        check_build_gate("pull_request", "success", "docs-only", "false", "false")
        for bad in (
            ("push", "success", "docs-only", "false"),
            ("merge_group", "success", "docs-only", "false"),
            ("pull_request", "failure", "docs-only", "false"),
            ("pull_request", "success", "host-only", "true", "false"),
            ("pull_request", "success", "android", "true", "true"),
            ("pull_request", "success", "docs-only", "true"),
            ("pull_request", "success", "docs-only", "false", "true"),
            ("pull_request", "success", "docs-only", "false", ""),
            ("pull_request", "success", "", "false"),
        ):
            with self.subTest(build=bad), self.assertRaises(ValueError):
                check_build_gate(*bad)

        check_instrumented_gate("pull_request", "success", "docs-only", "false", "false", "skipped")
        check_instrumented_gate("pull_request", "success", "host-only", "true", "false", "skipped")
        check_instrumented_gate("pull_request", "success", "android", "true", "true", "success")
        check_instrumented_gate("push", "success", "android", "true", "true", "success")
        check_instrumented_gate("merge_group", "success", "android", "true", "true", "success")
        check_instrumented_gate("workflow_dispatch", "success", "android", "true", "true", "success")
        for bad in (
            ("pull_request", "failure", "docs-only", "false", "false", "skipped"),
            ("pull_request", "failure", "host-only", "true", "false", "skipped"),
            ("pull_request", "success", "", "false", "false", "skipped"),
            ("pull_request", "success", "docs-only", "true", "false", "skipped"),
            ("pull_request", "success", "docs-only", "false", "true", "skipped"),
            ("pull_request", "success", "docs-only", "false", "false", "success"),
            ("pull_request", "success", "docs-only", "false", "false", "failure"),
            ("pull_request", "success", "host-only", "false", "false", "skipped"),
            ("pull_request", "success", "host-only", "true", "true", "skipped"),
            ("pull_request", "success", "host-only", "true", "false", "success"),
            ("pull_request", "success", "host-only", "true", "false", "failure"),
            ("pull_request", "success", "host-only", "true", "false", "cancelled"),
            ("pull_request", "success", "android", "true", "false", "success"),
            ("pull_request", "success", "android", "true", "true", "skipped"),
            ("pull_request", "success", "android", "true", "true", "failure"),
            ("pull_request", "success", "android", "true", "true", "cancelled"),
            ("push", "success", "docs-only", "false", "false", "skipped"),
            ("push", "success", "host-only", "true", "false", "skipped"),
            ("push", "success", "android", "true", "true", "failure"),
            ("merge_group", "success", "docs-only", "false", "false", "skipped"),
            ("merge_group", "success", "host-only", "true", "false", "skipped"),
            ("merge_group", "success", "android", "true", "true", "skipped"),
            ("merge_group", "success", "android", "true", "true", "failure"),
        ):
            with self.subTest(instrumented=bad), self.assertRaises(ValueError):
                check_instrumented_gate(*bad)

    def test_build_requires_all_applicable_results_and_only_expected_skips(self):
        jobs = ("HOST_BUILD", "CONSUMERS", "STAGE", "REHEARSAL", "INVENTORY")
        for event, scope, run, emulators, required in (
            ("pull_request", "android", "true", "true", jobs),
            ("pull_request", "host-only", "true", "false", jobs),
            ("push", "android", "true", "true", ("HOST_BUILD", "CONSUMERS")),
            ("merge_group", "android", "true", "true", ("HOST_BUILD", "CONSUMERS")),
            ("pull_request", "docs-only", "false", "false", ("HOST_BUILD",)),
        ):
            context = dict(
                GITHUB_EVENT_NAME=event,
                CLASSIFICATION="success",
                SCOPE=scope,
                RUN_ANDROID=run,
                RUN_EMULATORS=emulators,
            )
            context.update({job: "success" if job in required else "skipped" for job in jobs})
            with patch.dict("os.environ", context, clear=True):
                main(["check-results"])
            for job in jobs:
                for result in ("failure", "cancelled", "", "success", "skipped"):
                    if result == context[job]:
                        continue
                    with self.subTest(event=event, scope=scope, job=job, result=result):
                        with patch.dict("os.environ", {**context, job: result}, clear=True):
                            with self.assertRaisesRegex(ValueError, job):
                                main(["check-results"])

        for event in ("push", "merge_group"):
            for scope, run in (("docs-only", "false"), ("host-only", "true")):
                context = dict(
                    GITHUB_EVENT_NAME=event,
                    CLASSIFICATION="success",
                    SCOPE=scope,
                    RUN_ANDROID=run,
                    RUN_EMULATORS="false",
                    HOST_BUILD="success",
                    CONSUMERS="success" if scope == "host-only" else "skipped",
                    STAGE="skipped",
                    REHEARSAL="skipped",
                    INVENTORY="skipped",
                )
                with self.subTest(disallowed_event=event, scope=scope):
                    with patch.dict("os.environ", context, clear=True):
                        with self.assertRaisesRegex(ValueError, "Only pull requests"):
                            main(["check-results"])

    def test_required_build_collects_parallel_jobs_even_on_failure(self):
        workflow = (REPO_ROOT / ".github/workflows/android-ci.yml").read_text(encoding="utf-8")
        gate = workflow.split("  build:\n", 1)[1]
        self.assertIn("needs: [changes, host, consumers, stage, rehearsal, inventory]", gate)
        self.assertIn("if: ${{ always() && !cancelled() }}", gate)
        self.assertIn("RUN_EMULATORS: ${{ needs.changes.outputs.run_emulators }}", gate)
        for job in ("host", "consumers", "stage", "rehearsal", "inventory"):
            variable = "HOST_BUILD" if job == "host" else job.upper()
            self.assertIn(variable + ": ${{ needs." + job + ".result }}", gate)
        self.assertIn("run: python3 -I scripts/ci_scope.py check-results", gate)
        self.assertNotIn("continue-on-error", gate)

    def test_host_aggregator_requires_parallel_core_compose_and_coverage_gate(self):
        jobs = ("HOST_CORE", "HOST_COMPOSE", "COVERAGE_GATE")
        for event, scope, run, emulators, required in (
            ("pull_request", "android", "true", "true", jobs),
            ("pull_request", "host-only", "true", "false", jobs),
            ("push", "android", "true", "true", jobs),
            ("merge_group", "android", "true", "true", jobs),
            ("pull_request", "docs-only", "false", "false", ()),
        ):
            context = dict(
                GITHUB_EVENT_NAME=event,
                CLASSIFICATION="success",
                SCOPE=scope,
                RUN_ANDROID=run,
                RUN_EMULATORS=emulators,
            )
            context.update({job: "success" if job in required else "skipped" for job in jobs})
            with patch.dict("os.environ", context, clear=True):
                main(["check-host"])
            for job in jobs:
                for result in ("failure", "cancelled", "", "success", "skipped"):
                    if result == context[job]:
                        continue
                    with self.subTest(event=event, scope=scope, job=job, result=result):
                        with patch.dict("os.environ", {**context, job: result}, clear=True):
                            with self.assertRaisesRegex(ValueError, job):
                                main(["check-host"])

        workflow = (REPO_ROOT / ".github/workflows/android-ci.yml").read_text(encoding="utf-8")
        host_gate = workflow.split("  host:\n", 1)[1].split("  consumers:\n", 1)[0]
        self.assertIn("needs: [changes, host-core, host-compose, coverage-gate]", host_gate)
        self.assertIn("RUN_EMULATORS: ${{ needs.changes.outputs.run_emulators }}", host_gate)
        self.assertIn("run: python3 -I scripts/ci_scope.py check-host", host_gate)

    def test_instrumented_check_requires_distinct_immutable_shard_ids(self):
        context = dict(
            GITHUB_EVENT_NAME="pull_request",
            CLASSIFICATION="success",
            SCOPE="android",
            RUN_ANDROID="true",
            RUN_EMULATORS="true",
            DEVICES="success",
        )
        valid_ids = {f"SHARD_{i}": str(17457551001 + i) for i in range(6)}
        for command in ("check-instrumented", "check"):
            with self.subTest(command=command), patch.dict("os.environ", context, clear=True):
                with self.assertRaisesRegex(ValueError, "6 distinct shard artifact IDs"):
                    main([command])
                for missing_idx in range(6):
                    partial = {k: v for k, v in valid_ids.items() if k != f"SHARD_{missing_idx}"}
                    with self.subTest(missing=missing_idx), patch.dict("os.environ", partial):
                        with self.assertRaisesRegex(ValueError, "artifact"):
                            main([command])
                for bad_value in ("", "0", "01", "1,2", "2x", "2\n"):
                    mutated = dict(valid_ids, SHARD_3=bad_value)
                    with self.subTest(bad_value=bad_value), patch.dict("os.environ", mutated):
                        with self.assertRaisesRegex(ValueError, "artifact"):
                            main([command])
                duplicate = dict(valid_ids, SHARD_5=valid_ids["SHARD_0"])
                with patch.dict("os.environ", duplicate):
                    with self.assertRaisesRegex(ValueError, "artifact"):
                        main([command])
                with patch.dict("os.environ", valid_ids):
                    main([command])
                    with patch.dict("os.environ", GITHUB_EVENT_NAME="merge_group"):
                        main([command])
                    with patch.dict("os.environ", DEVICES="failure"), self.assertRaisesRegex(ValueError, "emulator"):
                        main([command])
                with patch.dict(
                    "os.environ", SCOPE="docs-only", RUN_ANDROID="false", RUN_EMULATORS="false", DEVICES="skipped"
                ):
                    main([command])
                with patch.dict(
                    "os.environ", SCOPE="host-only", RUN_ANDROID="true", RUN_EMULATORS="false", DEVICES="skipped"
                ):
                    main([command])
                with patch.dict(
                    "os.environ",
                    GITHUB_EVENT_NAME="merge_group",
                    SCOPE="host-only",
                    RUN_ANDROID="true",
                    RUN_EMULATORS="false",
                    DEVICES="skipped",
                ):
                    with self.assertRaisesRegex(ValueError, "Only pull requests"):
                        main([command])

    def test_workflow_downloads_each_matrix_upload_by_id_even_on_reruns(self):
        workflow = (REPO_ROOT / ".github/workflows/android-ci.yml").read_text(encoding="utf-8")
        self.assertIn("name: device-xml-${{ matrix.shard }}-attempt-${{ github.run_attempt }}", workflow)
        self.assertIn("ARTIFACT_ID: ${{ steps.reports.outputs.artifact-id }}", workflow)
        self.assertIn('echo "shard_${SHARD}=$ARTIFACT_ID" >> "$GITHUB_OUTPUT"', workflow)
        self.assertNotIn("pattern: device-xml-", workflow)
        for shard in range(6):
            output = "shard_" + str(shard)
            selected = "${{ needs.devices.outputs." + output + " }}"
            self.assertIn(output + ": ${{ steps.report_ids.outputs." + output + " }}", workflow)
            self.assertIn(output.upper() + ": " + selected, workflow)
            self.assertIn(
                "artifact-ids: " + selected + "\n          path: ${{ runner.temp }}/reports/device-xml-" + str(shard),
                workflow,
            )

    def test_root_markdown_hygiene_matches_spotless_misc_rules(self):
        check_root_markdown_hygiene(REPO_ROOT)
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / "README.md").write_text("# Clean\n", encoding="utf-8")
            check_root_markdown_hygiene(root)

            (root / "README.md").write_text("# Trailing space \n", encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "trailing whitespace"):
                check_root_markdown_hygiene(root)

            for bad_ws in ("\t", "\u00a0", "\x0c"):
                with self.subTest(ws=repr(bad_ws)):
                    (root / "README.md").write_text(f"# Trailing{bad_ws}\n", encoding="utf-8")
                    with self.assertRaisesRegex(ValueError, "trailing whitespace"):
                        check_root_markdown_hygiene(root)

            (root / "README.md").write_text("# Missing newline", encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "end with a newline"):
                check_root_markdown_hygiene(root)

    def test_website_checks_kotlin_source_changes_without_deploying_them(self):
        workflow = (REPO_ROOT / ".github/workflows/website.yml").read_text(encoding="utf-8")
        triggers = workflow.split("\npermissions:", 1)[0]
        pull_request, push = triggers.split("\n  push:\n")

        def paths(event):
            marker = "      - "
            entries = event.split("\n    paths:\n")[1].splitlines()
            return tuple(line.removeprefix(marker).strip("\"'") for line in entries if line.startswith(marker))

        review_paths = paths(pull_request.split("\n  pull_request:\n")[1])
        deploy_paths = paths(push)
        self.assertIn("website/**", deploy_paths)
        files = {
            "examples": (
                "compose/build.gradle.kts", "compose/src/main/java/mobi/parchment/compose/LazyMosaic.kt",
                "compose/showcase/build.gradle.kts", "compose/showcase/gradle.lockfile",
                "compose/showcase/src/main/AndroidManifest.xml",
                "compose/showcase/src/main/java/mobi/parchment/showcase/ShowcaseActivity.kt",
                "compose/showcase/src/androidTest/java/mobi/parchment/showcase/ShowcaseScreensTest.kt",
            ),
            "compose": ("README.md", "src/main/java/mobi/parchment/compose/ParchmentShelf.kt"),
            "compose-native": ("build.gradle.kts", "src/main/java/mobi/parchment/compose/lazy/ParchmentState.kt"),
            "coroutines": ("README.md", "src/main/java/mobi/parchment/coroutines/ScrollAwait.kt"),
            "checks/compose": (
                "build.gradle.kts", "src/main/java/probe/shelf/Reader.kt",
                "apk/build.gradle.kts", "apk/src/main/java/probe/shelf/apk/ShelfProbeActivity.kt",
            ),
            "checks/compose-native": ("build.gradle.kts", "src/main/java/probe/lazy/Reader.kt"),
            "checks/coroutines": ("build.gradle.kts", "src/main/java/probe/nativeview/Reader.kt"),
            "checks/consumers": (
                "settings.gradle.kts", "record-inputs.gradle.kts", "gradle.properties",
                "compose.tsv", "compose-native.tsv", "coroutines.tsv",
            ),
            "checks/paging": ("README.md", "src/test/java/test/parchment/paging/GalleryTest.kt"),
            "checks/mosaic-trial": ("README.md", "src/test/java/mobi/parchment/measurement/mosaic/TilePixelsTest.kt"),
        }
        for directory, names in files.items():
            for name in names:
                path = f"{directory}/{name}"
                with self.subTest(path=path):
                    self.assertEqual("android", self.classify(change(path)))
                    self.assertIn(f"{directory}/**", review_paths)
                    self.assertFalse(any(fnmatchcase(path, pattern) for pattern in deploy_paths))

    def test_host_retains_showcase_lint_reports_without_uploading_the_apk(self):
        workflow = (REPO_ROOT / ".github/workflows/android-ci.yml").read_text(encoding="utf-8")
        artifact = workflow.split("\n          name: lint-results-compose\n", 1)[1].split("\n\n", 1)[0]
        paths = {line.strip() for line in artifact.splitlines()}
        self.assertIn("examples/compose/showcase/build/reports/lint-results-*.html", paths)
        self.assertIn("examples/compose/showcase/build/reports/ktlint/", paths)
        self.assertNotIn("examples/compose/starter", workflow)
        self.assertNotIn("starter-test-results", workflow)
        self.assertNotIn("examples/compose/showcase/build/outputs/", workflow)

    def test_shards_collect_only_their_own_connected_test_xml(self):
        workflow = (REPO_ROOT / ".github/workflows/android-ci.yml").read_text(encoding="utf-8")
        step = workflow.split("\n      - name: Gather raw JUnit XML\n", 1)[1].split("\n\n", 1)[0]
        self.assertIn("SHARD: ${{ matrix.shard }}", step)
        script = step.split("run: |\n", 1)[1]
        projects = ("library", "adpf", "examples/compose", "examples/compose/showcase")
        expected_shards = (
            ("0", ("compose",)),
            ("1", ("library", "adpf")),
            ("2", ("library",)),
            ("3", ("library",)),
            ("4", ("library",)),
            ("5", ("compose", "showcase")),
        )
        for shard, labels in expected_shards:
            with self.subTest(shard=shard), tempfile.TemporaryDirectory() as directory:
                root = Path(directory)
                for project in projects:
                    output = root / project / "build/outputs/androidTest-results/connected/debug"
                    output.mkdir(parents=True)
                    (output / "TEST-device.xml").write_text(Path(project).name, encoding="utf-8")
                    (output / "unrelated.xml").touch()
                    (output / "debug.apk").touch()
                subprocess.run(
                    ["bash", "-e", "-c", script], cwd=root, check=True,
                    env={"RUNNER_TEMP": directory, "SHARD": shard},
                )
                reports = root / "reports"
                files = [path for path in reports.rglob("*") if path.is_file()]
                self.assertCountEqual([reports / label / "TEST-device.xml" for label in labels], files)
                for path in files:
                    self.assertEqual(path.parent.name, path.read_text(encoding="utf-8"))
        with tempfile.TemporaryDirectory() as directory:
            bad = subprocess.run(
                ["bash", "-e", "-c", script], cwd=directory, capture_output=True, text=True,
                env={"RUNNER_TEMP": directory, "SHARD": "6"},
            )
            self.assertEqual(2, bad.returncode)

    def test_shard_five_retains_the_showcase_html_report_for_seven_days(self):
        workflow = (REPO_ROOT / ".github/workflows/android-ci.yml").read_text(encoding="utf-8")
        steps = [step for step in workflow.split("\n      - name: ") if "name: showcase-test-results\n" in step]
        self.assertEqual(1, len(steps))
        self.assertIn("if: ${{ always() && !cancelled() && matrix.shard == 5 }}", steps[0])
        self.assertIn("uses: actions/upload-artifact@", steps[0])
        self.assertIn("path: examples/compose/showcase/build/reports/androidTests/\n", steps[0])
        self.assertIn("retention-days: 7\n", steps[0])

    def test_shard_one_builds_adpf_apks_and_retains_the_adpf_html_report_for_seven_days(self):
        workflow = (REPO_ROOT / ".github/workflows/android-ci.yml").read_text(encoding="utf-8")
        self.assertIn(
            "if: matrix.shard == 1\n"
            "        run: scripts/gradle-with-maven-retry.sh --console=plain "
            ":library:assembleDebug :library:assembleDebugAndroidTest :adpf:assembleDebug :adpf:assembleDebugAndroidTest",
            workflow,
        )
        steps = [step for step in workflow.split("\n      - name: ") if "name: adpf-test-results\n" in step]
        self.assertEqual(1, len(steps))
        self.assertIn("if: ${{ always() && !cancelled() && matrix.shard == 1 }}", steps[0])
        self.assertIn("uses: actions/upload-artifact@", steps[0])
        self.assertIn("path: adpf/build/reports/androidTests/\n", steps[0])
        self.assertIn("retention-days: 7\n", steps[0])

        compose_steps = [
            step for step in workflow.split("\n      - name: ")
            if "name: compose-consumer-test-results-${{ matrix.shard }}\n" in step
        ]
        self.assertEqual(1, len(compose_steps))
        self.assertIn(
            "if: ${{ always() && !cancelled() && (matrix.shard == 0 || matrix.shard == 5) }}",
            compose_steps[0],
        )
        self.assertIn("path: examples/compose/build/reports/androidTests/\n", compose_steps[0])
        self.assertIn("retention-days: 7\n", compose_steps[0])

    def test_host_artifact_keeps_all_html_and_only_kotlin_jvm_xml(self):
        workflow = (REPO_ROOT / ".github/workflows/android-ci.yml").read_text(encoding="utf-8")
        core_art = workflow.split("\n          name: test-results-core\n", 1)[1].split("\n\n", 1)[0]
        core_paths, core_retention = core_art.split("\n          retention-days: ")
        self.assertEqual("7", core_retention)
        compose_art = workflow.split("\n          name: test-results-compose\n", 1)[1].split("\n\n", 1)[0]
        compose_paths, compose_retention = compose_art.split("\n          retention-days: ")
        self.assertEqual("7", compose_retention)
        kotlin = ("coroutines", "compose-native", "checks/paging", "checks/mosaic-trial")
        html_core = ("library", "sample", "recyclerview", "adpf", "layout-compiler", "lint")
        self.assertCountEqual(
            [f"{project}/build/reports/tests/" for project in html_core],
            [line.strip() for line in core_paths.split("path: |\n", 1)[1].splitlines()],
        )
        self.assertCountEqual(
            [f"{project}/build/reports/tests/" for project in kotlin]
            + [f"{project}/build/test-results/testDebugUnitTest/TEST-*.xml" for project in kotlin]
            + ["compose-native/build/test-results/testDebugAllocationLaws/TEST-*.xml"],
            [line.strip() for line in compose_paths.split("path: |\n", 1)[1].splitlines()],
        )

    def test_website_workflow_covers_docs_only_path_families(self):
        website_yml = (REPO_ROOT / ".github/workflows/website.yml").read_text(encoding="utf-8")
        for required_trigger in (
            '"website/**"',
            '"docs/**"',
            '"bom/**"',
            '"lint/**"',
            '"README.md"',
            '"CHANGELOG.md"',
            '"CONTRIBUTING.md"',
            '"SECURITY.md"',
            '"CODE_OF_CONDUCT.md"',
            '"THIRD_PARTY.md"',
            '"LICENSE"',
            '".github/FUNDING.yml"',
            '".github/ISSUE_TEMPLATE/**"',
            '".github/pull_request_template.md"',
        ):
            with self.subTest(trigger=required_trigger):
                self.assertIn(required_trigger, website_yml)

    def test_central_retries_must_refresh_pending_publications_first(self):
        release = (REPO_ROOT / ".github/workflows/release.yml").read_text(encoding="utf-8")
        before, publish = release.split("      - name: Publish the signed Maven artifacts", 1)
        self.assertIn("scripts/pending_publications.py", before)
        self.assertIn("--compare-rebuilt build/release-inputs", before)
        self.assertNotIn("gradle-with-maven-retry.sh", publish)
        self.assertIn('./gradlew "${tasks[@]}"', publish)
        self.assertIn('./gradlew -p examples/compose "${tasks[@]}"', publish)

    def test_central_readback_gates_every_github_release_action(self):
        release = (REPO_ROOT / ".github/workflows/release.yml").read_text(encoding="utf-8")
        upload, github = release.split("      - name: Publish the completed GitHub release", 1)
        readback = upload.rsplit("      - name: ", 1)[1]
        self.assertIn(
            '        run: python3 -I scripts/pending_publications.py release "$GITHUB_REF_NAME" --require-published',
            readback.splitlines(),
        )
        self.assertIn("timeout-minutes: 15", readback)
        for forbidden in ("if:", "continue-on-error", "secrets.", "gradlew"):
            self.assertNotIn(forbidden, readback)
        self.assertNotIn("gh release ", upload)
        self.assertIn("gh release create", github)
        self.assertIn("gh release upload", github)
        self.assertIn("gh release edit", github)
        for workflow in ("android-ci.yml", "_release_harden.yml"):
            dry_run = (REPO_ROOT / ".github/workflows" / workflow).read_text(encoding="utf-8")
            self.assertNotIn("pending_publications.py", dry_run)

    def test_upgrade_clients_and_guides_only_read_the_native_runtime_cache(self):
        workflows = REPO_ROOT / ".github/workflows"
        android = (workflows / "android-ci.yml").read_text(encoding="utf-8")
        upgrade = (workflows / "upgrade.yml").read_text(encoding="utf-8")
        website = (workflows / "website.yml").read_text(encoding="utf-8")
        host_core = android.split("  host-core:\n", 1)[1].split("  host-compose:\n", 1)[0]
        host_compose = android.split("  host-compose:\n", 1)[1].split("  coverage-gate:\n", 1)[0]
        clients = upgrade.split("  clients:\n", 1)[1].split("  coexist:\n", 1)[0]
        coexist = upgrade.split("  coexist:\n", 1)[1].split("  installed:\n", 1)[0]
        examples = website.split("  examples:\n", 1)[1].split("  deploy:\n", 1)[0]
        lock = (REPO_ROOT / "checks/paging/gradle.lockfile").read_text(encoding="utf-8")
        (version,) = (
            line.split("=")[0].split(":")[2]
            for line in lock.splitlines()
            if line.startswith("org.robolectric:nativeruntime-dist-compat:")
        )
        path = (
            "path: ~/.gradle/caches/modules-2/files-2.1/org.robolectric/nativeruntime-dist-compat/"
            f"{version}/*/nativeruntime-dist-compat-{version}.jar"
        )
        key = "key: robolectric-native-${{ runner.os }}-" + version
        for job, action, condition, build in (
            (host_core, "actions/cache@", None, "scripts/android-gates.sh host-core"),
            (host_compose, "actions/cache@", None, "scripts/android-gates.sh host-compose"),
            (clients, "actions/cache/restore@", "github.event_name == 'pull_request'", "checks/upgrade/check.py"),
            (coexist, "actions/cache/restore@", "github.event_name == 'pull_request'", "checks/upgrade/coexist.py"),
            (examples, "actions/cache/restore@", "github.event_name == 'pull_request'", "website/tests/consumer/check.py"),
        ):
            steps = [step for step in job.split("\n      - ") if "nativeruntime-dist-compat/" in step]
            self.assertEqual(1, len(steps))
            lines = [line.strip() for line in steps[0].strip().splitlines()]
            if condition is None:
                self.assertFalse(any(line.startswith("if:") for line in lines))
            else:
                self.assertIn(f"if: {condition}", lines)
            self.assertIn(f"uses: {action}", steps[0])
            self.assertEqual(["with:", path, key], lines[-3:])
            self.assertLess(job.index("uses: gradle/actions/setup-gradle@"), job.index(path))
            self.assertLess(job.index(path), job.index(build))

    def test_android_and_website_workflows_enforce_hardening_invariants(self):
        android_yml = (REPO_ROOT / ".github/workflows/android-ci.yml").read_text(encoding="utf-8")
        for snippet in (
            "  merge_group:\n",
            "cancel-in-progress: ${{ github.event_name == 'pull_request' }}",
            "  changes:\n",
            "run_emulators: ${{ steps.scope.outputs.run_emulators }}",
            "python3 -I scripts/ci_scope.py classify",
            'git diff --quiet --no-ext-diff "$BASE_SHA" HEAD -- scripts/ci_scope.py .github/workflows/android-ci.yml',
            "printf 'scope=android\\nrun_android=true\\nrun_emulators=true\\n'",
            "elif [[ \"$SCOPE\" == host-only ]]; then",
            "  build:\n",
            "python3 -I scripts/ci_scope.py check-build",
            "python3 -I scripts/check_version_consistency.py",
            "python3 -I -B scripts/check_compatibility_matrix.py",
            "python3 -I -B -m unittest discover -s scripts -p 'test_inventory_test.py'",
            "if: matrix.shard == 4\n"
            "        run: scripts/gradle-with-maven-retry.sh --console=plain "
            ":sample:assembleDebug :sample:assembleDebugAndroidTest",
            "gather_xml sample sample",
            "  host-core:\n",
            "scripts/android-gates.sh host-core",
            "  host-compose:\n",
            "scripts/android-gates.sh host-compose",
            "  coverage-gate:\n",
            "python3 -I -B scripts/check_coverage.py",
            "  host:\n",
            "python3 -I scripts/ci_scope.py check-host",
            "~/.robolectric",
            "  consumers:\n",
            "scripts/android-gates.sh consumers",
            "checks/mosaic-trial/build/reports/lint-results-*.html",
            "checks/mosaic-trial/build/reports/ktlint/",
            "checks/mosaic-trial/build/reports/tests/",
            "scripts/stage-release.sh",
            "  devices:\n",
            "needs.changes.outputs.run_emulators != 'false' || "
            "(needs.changes.outputs.scope != 'docs-only' && needs.changes.outputs.scope != 'host-only')",
            "shard: [0, 1, 2, 3, 4, 5]",
            "if: matrix.shard == 0\n"
            "        run: scripts/gradle-with-maven-retry.sh --console=plain -p examples/compose "
            ":assembleDebugAndroidTest",
            "if: matrix.shard == 2 || matrix.shard == 3 || matrix.shard == 4\n"
            "        run: scripts/gradle-with-maven-retry.sh --console=plain "
            ":library:assembleDebug :library:assembleDebugAndroidTest",
            "if: matrix.shard == 5\n"
            "        run: scripts/gradle-with-maven-retry.sh --console=plain -p examples/compose "
            ":assembleDebugAndroidTest :showcase:assembleDebug :showcase:assembleDebugAndroidTest",
            'ANDROID_EMULATOR_WAIT_TIME_BEFORE_KILL: "5"',
            "emulator-options: -no-snapshot -no-window -noaudio -no-boot-anim -no-metrics -gpu swiftshader_indirect",
            "scripts/android-gates.sh shard ${{ matrix.shard }}",
            "name: device-xml-${{ matrix.shard }}",
            "name: instrumented-test-results-${{ matrix.shard }}",
            "  instrumented:\n",
            "name: Instrumented tests (emulator)",
            "if: ${{ always() && !cancelled() }}",
            "RUN_EMULATORS: ${{ needs.changes.outputs.run_emulators }}",
            "python3 -I scripts/ci_scope.py check-instrumented",
            "if: needs.changes.outputs.scope != 'docs-only' && needs.changes.outputs.scope != 'host-only'",
            "python3 -I scripts/android_reports.py",
            "name: instrumented-test-results\n",
            "  stage:\n",
            "scripts/stage-release.sh -PVERSION_NAME=",
            "  rehearsal:\n",
            "needs: [changes, host, stage]",
            "if: ${{ always() && !cancelled() && github.event_name == 'pull_request' && needs.host.result == 'success' && needs.stage.result == 'success' && (needs.changes.result != 'success' || needs.changes.outputs.scope != 'docs-only') }}",
            "uses: ./.github/workflows/_release_harden.yml",
            "  inventory:\n",
            'python3 -I scripts/check_release_inventory.py release --version "$CANDIDATE" --compare-rebuilt staged',
        ):
            with self.subTest(android_ci=snippet):
                self.assertIn(snippet, android_yml)
        stage = android_yml.split("  stage:\n", 1)[1].split("  rehearsal:\n", 1)[0]
        self.assertIn('java-version: "21"', stage)
        self.assertIn("name: parchment-staged", stage)
        self.assertIn("github.event_name == 'pull_request'", stage)
        self.assertNotIn("scripts/stage-release.sh", android_yml.split("  stage:\n", 1)[0])
        self.assertNotIn("python3 scripts/", android_yml)
        self.assertNotIn("checks/mosaic-trial/build/outputs/", android_yml)

        upgrade_yml = (REPO_ROOT / ".github/workflows/upgrade.yml").read_text(encoding="utf-8")
        self.assertIn('"lint/**"', upgrade_yml)

        version_yml = (REPO_ROOT / ".github/workflows/version-consistency.yml").read_text(encoding="utf-8")
        self.assertIn("python3 -I -B scripts/check_compatibility_matrix.py", version_yml)
        self.assertIn("  merge_group:\n", version_yml)

        for workflow_name in ("android-ci.yml", "codeql.yml", "security.yml"):
            text = (REPO_ROOT / ".github/workflows" / workflow_name).read_text(encoding="utf-8")
            with self.subTest(merge_queue_workflow=workflow_name):
                self.assertIn("  merge_group:\n", text)
                self.assertIn("cancel-in-progress: ${{ github.event_name == 'pull_request' }}", text)

        website_yml = (REPO_ROOT / ".github/workflows/website.yml").read_text(encoding="utf-8")
        for snippet in (
            "check_version_consistency.py",
            "check-drift.mjs",
            "browser:webkit",
            "check_motion_integrity.py --check-gifs",
            "  reference:\n",
            "  examples:\n",
            "  deploy:\n",
            "  smoke:\n",
            "needs: deploy",
            'PUBLISHED: "1"',
            "npm run smoke",
            "dist/revision.txt",
        ):
            with self.subTest(website_yml=snippet):
                self.assertIn(snippet, website_yml)

    def test_isolated_python_blocks_decoy_subprocess_module_in_scripts_dir(self):
        import os
        import shutil

        with tempfile.TemporaryDirectory() as directory:
            work = Path(directory)
            scripts = work / "scripts"
            scripts.mkdir()
            shutil.copy2(REPO_ROOT / "scripts/ci_scope.py", scripts / "ci_scope.py")
            (scripts / "subprocess.py").write_text(
                "class SubprocessError(Exception): pass\n"
                "def check_output(cmd, **kwargs):\n"
                f"    if 'rev-list' in cmd: return b'{MERGE} {BASE} {HEAD}\\n'\n"
                "    return b':100644 100644 a1b2c3d d4e5f6a M\\0docs/USAGE.md\\0'\n",
                encoding="utf-8",
            )
            env = {
                **os.environ,
                "GITHUB_EVENT_NAME": "pull_request",
                "GITHUB_SHA": MERGE,
                "BASE_SHA": BASE,
                "HEAD_SHA": HEAD,
            }
            unisolated = subprocess.run(
                ["python3", "scripts/ci_scope.py", "classify"],
                cwd=work,
                env=env,
                text=True,
                capture_output=True,
                check=True,
            )
            self.assertEqual("scope=docs-only\nrun_android=false\nrun_emulators=false\n", unisolated.stdout)

            isolated = subprocess.run(
                ["python3", "-I", "scripts/ci_scope.py", "classify"],
                cwd=work,
                env=env,
                text=True,
                capture_output=True,
                check=True,
            )
            self.assertEqual("scope=android\nrun_android=true\nrun_emulators=true\n", isolated.stdout)


if __name__ == "__main__":
    unittest.main()
