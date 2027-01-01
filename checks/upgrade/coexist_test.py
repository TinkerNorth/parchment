# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Adversarial tests for the frozen-client Kotlin coexistence gate."""

import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import call, patch

import check
import coexist


VERSION = check.rehearsal_version()
LIBRARIES = ("parchment", "parchment-compose", "parchment-compose-native", "parchment-coroutines")
BOM = "parchment-bom"


class CoexistenceTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.work = Path(folder.name).resolve()
        self.repo = self.work / "repo"
        self.client = self.work / "client.aar"
        self.client.write_bytes(b"frozen 3.1")
        self.files = {}
        for name in (*LIBRARIES, BOM):
            folder = self.repo / "mobi/parchment" / name / VERSION
            folder.mkdir(parents=True)
            for suffix in ("pom", "module", "aar"):
                file = folder / f"{name}-{VERSION}.{suffix}"
                file.write_text(file.name)
                self.files[name, suffix] = file
        self.hashes = {name: check.digest(self.files[name, "aar"]) for name in LIBRARIES}
        self.hashes["frozen"] = check.digest(self.client)

    def test_projects_do_not_include_other_metadata_or_unrequested_modules_or_client_sources(self):
        for mode, folder in (("pom", "pom"), ("module", "metadata")):
            with self.subTest(mode=mode):
                project = coexist.prepare(self.work, self.repo, VERSION, mode, self.client)
                self.assertEqual(self.work / folder, project)
                actual = {p.name for p in (project / "consumer-maven").rglob("*") if p.is_file()}
                expected = {f"{name}-{VERSION}.{mode}" for name in (*LIBRARIES, BOM)}
                expected.update(f"{name}-{VERSION}.aar" for name in LIBRARIES)
                self.assertEqual(expected, actual)
                self.assertEqual(check.digest(self.client), check.digest(project / "frozen/core.aar"))
                self.assertFalse(list(project.rglob("UpgradeActivity.kt")))
                self.assertEqual(
                    (check.ROOT / "checks/consumers/settings.gradle.kts").read_bytes(),
                    (project / "settings.gradle.kts").read_bytes(),
                )

    def test_missing_module_must_fail_even_with_a_valid_pom_path(self):
        self.files["parchment-compose-native", "module"].unlink()
        with self.assertRaises(FileNotFoundError):
            coexist.prepare(self.work, self.repo, VERSION, "module", self.client)

    def records(self):
        lines = []
        for variant in ("debug", "release"):
            for scope in ("Compile", "Runtime"):
                name = f"{variant}{scope}Classpath"
                lines.append(f"{name}\t{BOM}\t{VERSION}\t-")
                for module in LIBRARIES:
                    lines.append(f"{name}\t{module}\t{VERSION}\t{self.files[module, 'aar']}")
                lines.append(f"{name}\tfrozen\t3.1.0\t{self.client}")
        return lines

    def test_every_selected_input_is_required_once_on_both_classpaths_of_both_build_types(self):
        records = self.records()
        coexist.verify_inputs("\n".join(reversed(records)), VERSION, self.hashes)
        for index, record in enumerate(records):
            with self.subTest(record=record):
                with self.assertRaises(ValueError):
                    coexist.verify_inputs("\n".join(records[:index] + records[index + 1:]), VERSION, self.hashes)
                with self.assertRaises(ValueError):
                    coexist.verify_inputs("\n".join(records + [record]), VERSION, self.hashes)

    def test_rejects_wrong_coordinates_platform_artifacts_and_wrong_frozen_or_staged_bytes(self):
        records = "\n".join(self.records())
        for corrupted in (
            records.replace(VERSION, "3.1.0", 1),
            records.replace("parchment-compose\t", "parchment-adpf\t", 1),
            records.replace("\t-\n", f"\t{self.client}\n", 1),
            records.replace(str(self.client), str(self.files["parchment", "aar"]), 1),
            records.replace(str(self.files["parchment", "aar"]), str(self.client), 1),
        ):
            with self.assertRaises(ValueError):
                coexist.verify_inputs(corrupted, VERSION, self.hashes)

    def test_host_reports_must_prove_every_sdk_passed_once(self):
        report = self.work / "TEST.xml"
        cases = ['<testcase name="frozenClientAndCompanions' + sdk + '"/>' for sdk in ("[24]", "[35]", "")]
        valid = '<testsuite tests="3" skipped="0" failures="0" errors="0">' + "".join(cases) + '</testsuite>'
        report.write_text(valid)
        coexist.verify_host(report)
        for bad in (
            valid.replace(cases[0], ""),
            valid.replace(cases[1], cases[0]),
            valid.replace('skipped="0"', 'skipped="1"'),
            valid.replace('/>', '><skipped/></testcase>', 1),
        ):
            report.write_text(bad)
            with self.assertRaises(ValueError):
                coexist.verify_host(report)

    def bundle(self):
        apks = {}
        for mode in ("pom", "module"):
            for variant in ("Debug", "Release"):
                name = f"{mode}-{variant}.apk"
                apk = self.work / name
                apk.write_bytes(name.encode())
                apks[name] = {"sha256": check.digest(apk), "bytes": apk.stat().st_size}
        report = {"version": VERSION, "inputs": self.hashes, "apks": apks}
        (self.work / "results.json").write_text(json.dumps(report))
        return report

    @patch("coexist.device.verify")
    def test_replays_both_metadata_modes_and_build_types(self, verify):
        report = self.bundle()
        coexist.check_bundle(self.work, "emulator-5554", 35)
        self.assertCountEqual(
            [call("emulator-5554", self.work / name, "coexist", 35) for name in report["apks"]],
            verify.call_args_list,
        )

    @patch("coexist.device.verify")
    def test_rejects_incomplete_or_tampered_matrix_before_first_install(self, verify):
        for key, value in (("version", "3.1.0"), ("inputs", {}), ("apks", {}), ("extra", True)):
            report = self.bundle()
            report[key] = value
            (self.work / "results.json").write_text(json.dumps(report))
            with self.assertRaises(ValueError):
                coexist.check_bundle(self.work, "device", 35)
        self.bundle()
        with self.assertRaises(ValueError):
            coexist.check_bundle(self.work, "device", 23)
        (self.work / "module-Release.apk").write_bytes(b"x" * len("module-Release.apk"))
        with self.assertRaises(ValueError):
            coexist.check_bundle(self.work, "device", 35)
        verify.assert_not_called()

    @patch("coexist.check.gradle")
    @patch("coexist.check.load_staged")
    def test_supplements_only_the_verified_staged_repo_with_bom_and_kotlin_artifacts(self, load, gradle):
        load.return_value = VERSION, self.hashes, self.repo
        target = self.work / "private"
        self.assertEqual(target, coexist.supplement(self.work, target, True))
        self.assertEqual(
            {f"parchment-{VERSION}.{suffix}" for suffix in ("aar", "pom", "module")},
            {p.name for p in target.rglob("*") if p.is_file()},
        )
        self.assertEqual(2, gradle.call_count)
        first, second = gradle.call_args_list
        self.assertEqual(check.ROOT, first.args[0])
        self.assertEqual(check.ROOT / "examples/compose", second.args[0])
        for invocation in (first, second):
            self.assertIs(invocation.args[1], True)
            self.assertIn(f"-Dmaven.repo.local={target}", invocation.args)
            self.assertIn(f"-PVERSION_NAME={VERSION}", invocation.args)
        self.assertIn(":bom:publishToMavenLocal", first.args)
        for name in LIBRARIES[1:]:
            self.assertIn(f":{name}:publishToMavenLocal", second.args)

    @patch("coexist.check.gradle")
    @patch("coexist.check.load_staged")
    def test_staged_baseline_cannot_be_mistaken_for_candidate(self, load, gradle):
        load.return_value = "3.1.0", {}, self.repo
        with self.assertRaises(ValueError):
            coexist.supplement(self.work, self.work / "private", True)
        gradle.assert_not_called()

    @patch("coexist.check.compile_clients")
    @patch("coexist.verify_bom_module")
    @patch("coexist.verify_bom_pom")
    @patch("coexist.run_project")
    def test_one_pinned_frozen_client_and_one_exact_bom_per_matrix(self, run_project, pom, module, compile_clients):
        compile_clients.return_value = {"core": self.client}
        output = self.work / "out"
        output.mkdir()
        for name in self.bundle()["apks"]:
            (self.work / name).rename(output / name)
        coexist.build(self.work, self.repo, VERSION, output, True)
        compile_clients.assert_called_once_with(
            self.work / "frozen", ("3.1.0", check.BASELINE_BY_VERSION["3.1.0"][2], None), True, "3.1.0"
        )
        constraints = {*LIBRARIES, "parchment-recyclerview", "parchment-adpf", "parchment-layout-compiler"}
        self.assertEqual(constraints, set(pom.call_args.args[2]))
        self.assertTrue(pom.call_args.kwargs["exact_artifacts"])
        module.assert_called_once_with(self.files[BOM, "module"], VERSION, pom.return_value)
        self.assertEqual(2, run_project.call_count)
        for invocation, name in zip(run_project.call_args_list, ("pom", "metadata"), strict=True):
            self.assertEqual((self.work / name, VERSION, self.hashes, output, True), invocation.args)
        report = json.loads((output / "results.json").read_text())
        self.assertEqual(self.hashes, report["inputs"])

    @patch("coexist.check.compile_clients")
    def test_bad_bom_stops_before_compilation(self, compile_clients):
        with self.assertRaises(ValueError):
            coexist.build(self.work, self.repo, VERSION, self.work, True)
        compile_clients.assert_not_called()

    @patch("coexist.check_bundle")
    @patch("coexist.build")
    @patch("coexist.supplement")
    def test_workflow_invocations_build_then_replay(self, supplement, build, replay):
        output = self.work / "out"
        supplement.return_value = self.repo
        coexist.main(["--staged-repo", str(self.work), "--output", str(output), "--offline"])
        supplement.assert_called_once_with(self.work, build.call_args.args[0] / "staged", True)
        self.assertEqual((self.repo, VERSION, output, True), build.call_args.args[1:])
        replay.assert_not_called()
        coexist.main(["--bundle", str(output), "--api", "37", "--serial", "emulator-5554"])
        replay.assert_called_once_with(output, "emulator-5554", 37)
        self.assertEqual(1, build.call_count)
        self.assertEqual(1, supplement.call_count)

    @patch("coexist.build")
    @patch("coexist.supplement")
    def test_prepared_release_repository_requires_no_staging(self, supplement, build):
        output = self.work / "out"
        coexist.main(["--repo", str(self.repo), "--version", VERSION, "--output", str(output)])
        self.assertEqual((self.repo, VERSION, output, False), build.call_args.args[1:])
        supplement.assert_not_called()

    @patch("sys.stderr")
    def test_cli_rejects_ambiguous_and_incomplete_staging_or_replay(self, stderr):
        for options in (
            [],
            ["--repo", "r"],
            ["--staged-repo", "s", "--repo", "r", "--output", "o"],
            ["--staged-repo", "s", "--version", VERSION, "--output", "o"],
            ["--repo", "r", "--version", "3.1.0", "--output", "o"],
            ["--bundle", "b"],
            ["--bundle", "b", "--serial", "device", "--api", "24", "--offline"],
            ["--repo", "r", "--output", "o", "--api", "35"],
        ):
            with self.subTest(options=options), self.assertRaises(SystemExit):
                coexist.main(options)

    @patch("coexist.check.gradle")
    @patch("coexist.verify_host")
    def test_requires_mapping_and_both_real_apk_outputs_before_bundle_assembly(self, verify_host, gradle):
        for mode, folder in (("pom", "pom"), ("module", "metadata")):
            project = self.work / folder
            outputs = project / "build/outputs"
            mapping = outputs / "mapping/release/mapping.txt"
            mapping.parent.mkdir(parents=True)
            mapping.touch()
            (project / "build/inputs.tsv").write_text("\n".join(self.records()))
            with self.assertRaisesRegex(ValueError, "R8 mapping"):
                coexist.run_project(project, VERSION, self.hashes, self.work, True)
            mapping.write_text("a -> b")
            with self.assertRaises(ValueError):
                coexist.run_project(project, VERSION, self.hashes, self.work, True)
            for variant in ("debug", "release"):
                apk = outputs / "apk" / variant / "reader.apk"
                apk.parent.mkdir(parents=True)
                apk.write_text(f"{mode}-{variant}")
            coexist.run_project(project, VERSION, self.hashes, self.work, True)
            for variant in ("debug", "release"):
                apk = self.work / f"{mode}-{variant.capitalize()}.apk"
                self.assertEqual(f"{mode}-{variant}", apk.read_text())
            gradle.assert_called_with(project, True, f"-PparchmentVersion={VERSION}",
                                      "recordInputs", "testDebugUnitTest", "assembleDebug", "assembleRelease")
            verify_host.assert_called_with(
                project / "build/test-results/testDebugUnitTest/TEST-test.parchment.runner.CoexistenceTest.xml"
            )

    @patch("coexist.device.verify")
    def test_duplicate_keys_cannot_hide_manifest_tampering(self, verify):
        report = self.bundle()
        text = json.dumps(report).replace('{"version":', '{"version": "3.1.0", "version":')
        (self.work / "results.json").write_text(text)
        with self.assertRaises(ValueError):
            coexist.check_bundle(self.work, "device", 35)
        verify.assert_not_called()

    @patch("coexist.device.verify")
    def test_unexpected_empty_and_missing_apks_stop_replay(self, verify):
        self.bundle()
        extra = self.work / "extra.apk"
        extra.write_bytes(b"unexpected")
        with self.assertRaises(ValueError):
            coexist.check_bundle(self.work, "device", 35)
        extra.unlink()
        apk = self.work / "module-Release.apk"
        apk.unlink()
        with self.assertRaises(ValueError):
            coexist.check_bundle(self.work, "device", 35)
        apk.touch()
        with self.assertRaises(ValueError):
            coexist.apk_record(apk)
        verify.assert_not_called()

    @patch("coexist.check.gradle")
    @patch("coexist.check.load_staged")
    def test_fails_if_supplementing_changes_the_original_core(self, load, gradle):
        load.return_value = VERSION, self.hashes, self.repo
        target = self.work / "private"

        def overwrite_core(*args):
            (target / self.files["parchment", "aar"].relative_to(self.repo)).write_bytes(b"other")

        gradle.side_effect = overwrite_core
        with self.assertRaisesRegex(ValueError, "core"):
            coexist.supplement(self.work, target, True)
