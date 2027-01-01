"""Check the upgrade gate independently of Gradle, network and device availability."""

import argparse
import gc
import hashlib
import io
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch
import warnings
from zipfile import ZipFile

HERE = str(Path(__file__).resolve().parent)
if HERE not in sys.path:
    sys.path.insert(0, HERE)

import check
import device


def expected_surfaces(phase):
    if phase in ("control-3.1.0", "binary-3.1.0", "source"):
        return ("core", "bridge", "adpf")
    return ("core", "bridge")


def staged_file(repo, artifact, version):
    suffix = "jar" if artifact == "parchment-layout-compiler" else "aar"
    return repo / "mobi/parchment" / artifact / version / f"{artifact}-{version}.{suffix}"


class InputTest(unittest.TestCase):
    def setUp(self):
        scratch = tempfile.TemporaryDirectory()
        self.addCleanup(scratch.cleanup)
        folder = Path(scratch.name)
        files = {}
        for name in ("parchment", "parchment-recyclerview", "core", "bridge"):
            files[name] = folder / f"{name}.aar"
            files[name].write_text(name, encoding="utf-8")
        hashes = {key: check.digest(path) for key, path in files.items()}
        self.library = ("trial", {key: hashes[key] for key in ("parchment", "parchment-recyclerview")}, folder)
        self.clients = {key: hashes[key] for key in ("core", "bridge")}
        records = []
        client_only_records = []
        for variant in ("DebugCompile", "ReleaseCompile", "DebugRuntime", "ReleaseRuntime"):
            for surface in ("core", "bridge"):
                key = f"{surface}{variant}Classpath"
                records.append(f"{key}\tfrozen\t{surface}\t{files[surface]}")
                row = f"{key}\tparchment\ttrial\t{files['parchment']}"
                records.append(row)
                client_only_records.append(row)
            bridge = files["parchment-recyclerview"]
            bridge_row = f"{key}\tparchment-recyclerview\ttrial\t{bridge}"
            records.append(bridge_row)
            client_only_records.append(bridge_row)
        self.records = "\n".join(records)
        self.client_only_records = "\n".join(client_only_records)

    def test_complete_graph(self):
        archive = check.verify_inputs(self.records, self.library, self.clients)
        self.assertEqual(archive, self.library[2] / "parchment.aar")

    def test_complete_graph_without_frozen_clients(self):
        check.verify_inputs(self.client_only_records, self.library, clients=None)

    def test_benchmark_controls_require_fresh_complete_reports_for_the_selected_track(self):
        activity = "mobi.parchment.benchmark.BenchmarkActivityDrainTest"
        cache = "mobi.parchment.benchmark.BenchmarkCacheReportTest"

        def report(name):
            methods = check.EXPECTED_BENCHMARK_SUITES[name]
            cases = "".join(f'<testcase classname="{name}" name="{case}"/>' for case in methods)
            return (
                f'<testsuite name="{name}" tests="{len(methods)}" skipped="0" errors="0" failures="0">'
                f'{cases}</testsuite>'
            )

        for version in check.BASELINE_BY_VERSION:
            with self.subTest(version=version), tempfile.TemporaryDirectory() as scratch:
                root = Path(scratch)
                core = root / f"parchment-{version}.aar"
                track = f"baseline-{version}"
                directory = root / "benchmark/build/upgrade" / track / "test-results/testDebugUnitTest"
                directory.mkdir(parents=True)
                outputs = {directory / f"TEST-{name}.xml": report(name) for name in (activity, cache)}

                def write_reports(*args, outputs=outputs):
                    for xml, text in outputs.items():
                        xml.write_text(text, encoding="utf-8")

                with patch("check.ROOT", root), patch("check.gradle") as gradle:
                    write_reports()
                    with self.assertRaisesRegex(ValueError, track):
                        check.verify_benchmark(version, core, True)
                    gradle.assert_called_once_with(
                        root, True, "-PbenchmarkUpgrade", f"-PbenchmarkTrack={track}", f"-PbenchmarkAar={core}",
                        ":benchmark:testDebugUnitTest", "--rerun", "--tests", activity, "--tests", cache,
                    )
                    gradle.side_effect = write_reports
                    with patch("sys.stdout", io.StringIO()):
                        check.verify_benchmark(version, core, True)
                    for xml, valid in list(outputs.items()):
                        for bad in (valid.replace("testsuite", "other"), valid.replace('skipped="0"', 'skipped="1"')):
                            outputs[xml] = bad
                            with self.assertRaisesRegex(ValueError, track):
                                check.verify_benchmark(version, core, True)
                        outputs[xml] = valid
                    outputs[directory / "TEST-extra.xml"] = report(cache)
                    with self.assertRaisesRegex(ValueError, track):
                        check.verify_benchmark(version, core, True)

    def test_adpf_surface_requires_exact_adpf_and_transitive_core_on_all_classpaths(self):
        version, hashes, folder = self.library
        adpf = folder / "parchment-adpf.aar"
        adpf.write_bytes(b"adpf")
        frozen = folder / "adpf.aar"
        frozen.write_bytes(b"adpf-client")
        hashes["parchment-adpf"] = check.digest(adpf)
        self.clients["adpf"] = check.digest(frozen)
        rows = []
        for variant in ("DebugCompile", "ReleaseCompile", "DebugRuntime", "ReleaseRuntime"):
            key = f"adpf{variant}Classpath"
            rows.extend((
                f"{key}\tparchment\t{version}\t{folder / 'parchment.aar'}",
                f"{key}\tparchment-adpf\t{version}\t{adpf}",
                f"{key}\tfrozen\tadpf\t{frozen}",
            ))
        records = "\n".join([self.records, *rows])
        check.verify_inputs(records, self.library, self.clients)
        bare = "\n".join(line for line in records.splitlines() if "\tfrozen\t" not in line)
        check.verify_inputs(bare, self.library)
        with self.assertRaisesRegex(ValueError, "Missing inputs"):
            check.verify_inputs(self.client_only_records, self.library)
        for row in rows:
            with self.subTest(row=row), self.assertRaisesRegex(ValueError, "Missing inputs"):
                check.verify_inputs(records.replace("\n" + row, ""), self.library, self.clients)
        adpf.write_bytes(b"substitute")
        with self.assertRaisesRegex(ValueError, "Unexpected artifact"):
            check.verify_inputs(records, self.library, self.clients)

    def test_project_routes_frozen_sink_probe_only_to_candidate_apps_with_a_31_or_rebuilt_client(self):
        for phase in check.PHASES:
            with self.subTest(phase=phase), tempfile.TemporaryDirectory() as scratch:
                root = Path(scratch)
                apps = expected_surfaces(phase)
                clients = {}
                for name in apps:
                    archive = root / f"{name}.aar"
                    archive.write_bytes(name.encode())
                    clients[name] = archive
                work = root / phase
                repo = None if phase.startswith("control-") else root / "staged"

                def record_inputs(directory, offline, *args, apps=apps):
                    self.assertTrue(offline)
                    tasks = [arg for arg in args if arg.startswith(":app:test")]
                    self.assertCountEqual(tasks, [f":app:test{name.capitalize()}DebugUnitTest" for name in apps])
                    output = directory / "app/build"
                    output.mkdir()
                    (output / "inputs.tsv").write_text("", encoding="utf-8")

                with (
                    patch("check.gradle", side_effect=record_inputs),
                    patch("check.verify_inputs", return_value=root / "published.aar"),
                    patch("check.verify_benchmark") as benchmark,
                    patch("sys.stdout", io.StringIO()),
                ):
                    check.project(work, "app", ("trial", {}, repo), True, clients)
                if phase.startswith("control-"):
                    benchmark.assert_called_once_with("trial", root / "published.aar", True)
                else:
                    benchmark.assert_not_called()
                properties = (work / "gradle.properties").read_text(encoding="utf-8").splitlines()
                self.assertEqual("withAdpf=true" in properties, "adpf" in apps)
                self.assertEqual("probeGpu=true" in properties, phase in ("binary-3.1.0", "source"))
                self.assertFalse((work / "app/compiler.gradle.kts").exists())

    def test_duplicate_row_rejected(self):
        first_line = self.records.splitlines()[0]
        with self.assertRaisesRegex(ValueError, "Unexpected artifact"):
            check.verify_inputs(self.records + "\n" + first_line, self.library, self.clients)

    def test_missing_compile_dependency(self):
        with self.assertRaisesRegex(ValueError, "Missing inputs"):
            check.verify_inputs(self.records.split("\n", 1)[1], self.library, self.clients)

    def test_wrong_version(self):
        records = self.records.replace("\ttrial\t", "\t2.4.0\t", 1)
        with self.assertRaisesRegex(ValueError, "Unexpected artifact"):
            check.verify_inputs(records, self.library, self.clients)

    def test_changed_frozen_client(self):
        with self.assertRaisesRegex(ValueError, "Unexpected artifact"):
            check.verify_inputs(self.records, self.library, dict(self.clients, core="stale"))

    def test_bridge_on_core_classpath(self):
        record = self.records.splitlines()[-1].replace("bridgeRelease", "coreRelease")
        with self.assertRaisesRegex(ValueError, "Unexpected artifact"):
            check.verify_inputs(self.records + "\n" + record, self.library, self.clients)


class CompileAndRunTest(unittest.TestCase):
    @staticmethod
    def _write_aar(path, class_names):
        path.parent.mkdir(parents=True, exist_ok=True)
        jar_bytes = io.BytesIO()
        with ZipFile(jar_bytes, "w") as jar:
            for name in class_names:
                jar.writestr(f"test/parchment/upgrade/{name}.class", b"\xca\xfe\xba\xbe")
        with ZipFile(path, "w") as aar:
            aar.writestr("classes.jar", jar_bytes.getvalue())

    def test_compile_clients_accepts_complete_class_set(self):
        with tempfile.TemporaryDirectory() as scratch:
            build = Path(scratch) / "build"
            for surface, classes in check.CLIENT_CLASSES.items():
                self._write_aar(
                    build / f"outputs/aar/client-{surface}-release.aar",
                    classes,
                )
            with patch("check.project", return_value=build) as mock_project:
                clients = check.compile_clients(
                    Path(scratch), ("2.4.0", dict(check.BASELINES[0][2]), None), True
                )
            self.assertEqual(set(clients), {"core", "bridge"})
            self.assertEqual(mock_project.call_args.kwargs["api_level"], "2.4.0")

    def test_310_and_rebuilt_clients_require_surface_specific_kotlin_probes(self):
        probes = {
            "core": ("AdapterSwapKt", "AttachedInputs", "StandaloneInputs", "WorkingRangeOwnershipKt",
                     "LegacySink", "CompiledRowFactory", "RenderingProbe"),
            "bridge": ("HardwarePlaneKt",),
            "adpf": ("AdpfProbeKt",),
        }
        for api_level in ("3.1.0", "candidate"):
            for missing in (*probes["core"], *probes["bridge"], *probes["adpf"]):
                with (
                    self.subTest(api=api_level, missing=missing),
                    tempfile.TemporaryDirectory() as scratch,
                ):
                    build = Path(scratch) / "build"
                    for surface, classes in check.CLIENT_CLASSES.items():
                        included = tuple(name for name in probes[surface] if name != missing)
                        if api_level == "candidate":
                            included += check.PROBES_CANDIDATE[surface]
                        self._write_aar(
                            build / f"outputs/aar/client-{surface}-release.aar",
                            (*classes, *included),
                        )
                    with (
                        patch("check.project", return_value=build),
                        self.assertRaisesRegex(KeyError, missing),
                    ):
                        check.compile_clients(Path(scratch), ("trial", {}, None), True, api_level)

    def test_rebuilt_clients_require_candidate_callback_and_predictive_layout_probes(self):
        expected = {"core": "CandidateCallbacks", "bridge": "PredictiveProbe"}
        for removed in expected.values():
            with self.subTest(missing=removed), tempfile.TemporaryDirectory() as scratch:
                build = Path(scratch)
                for surface, classes in check.CLIENT_CLASSES.items():
                    additional = ["CandidateCallbacks"]
                    if surface == "bridge":
                        additional.append("PredictiveProbe")
                    self._write_aar(
                        build / f"outputs/aar/client-{surface}-release.aar",
                        (*classes, *check.PROBES_310[surface], *(n for n in additional if n != removed)),
                    )
                with patch("check.project", return_value=build), self.assertRaisesRegex(KeyError, removed):
                    check.compile_clients(build, ("trial", {}, None), True, "candidate")

    def test_compiler_swap_uses_only_frozen_classes_and_exact_staged_jar(self):
        with tempfile.TemporaryDirectory() as scratch:
            work = Path(scratch)
            jar = staged_file(work, "parchment-layout-compiler", "trial")
            jar.parent.mkdir(parents=True)
            jar.write_bytes(b"candidate")
            candidate = ("trial", {"parchment-layout-compiler": check.digest(jar)}, work)
            classes = work / "client/build/compiler/classes"
            frozen = classes / "test/parchment/compiler/CompileRow.class"
            frozen.parent.mkdir(parents=True)
            frozen.write_bytes(b"control")
            factory = work / "client/build/compiler/swapped/CompiledRowFactory.java"

            def run_compiler(command, *, check):
                self.assertTrue(check)
                self.assertEqual(command[1:4], ["-cp", f"{classes}{os.pathsep}{jar}", "test.parchment.compiler.CompileRow"])
                self.assertEqual(command[-1], factory)
                factory.parent.mkdir(parents=True)
                factory.write_text("generated", encoding="utf-8")

            with patch("check.subprocess.run", side_effect=run_compiler), patch("sys.stdout", io.StringIO()):
                check.verify_compiler_swap(work, candidate)

            def mutate_client(*_args, **_kwargs):
                frozen.write_bytes(b"changed")

            with patch("check.subprocess.run", side_effect=mutate_client):
                with self.assertRaisesRegex(ValueError, "changed compiler client"):
                    check.verify_compiler_swap(work, candidate)
            factory.unlink()
            with patch("check.subprocess.run"), self.assertRaisesRegex(ValueError, "Missing generated factory"):
                check.verify_compiler_swap(work, candidate)
            jar.write_bytes(b"replacement")
            with patch("check.subprocess.run") as run, self.assertRaisesRegex(ValueError, "JAR digest mismatch"):
                check.verify_compiler_swap(work, candidate)
            run.assert_not_called()

    def test_compile_clients_rejects_missing_class(self):
        with tempfile.TemporaryDirectory() as scratch:
            build = Path(scratch) / "build"
            self._write_aar(
                build / "outputs/aar/client-core-release.aar",
                ("Rows", "UpgradeActivity"),
            )
            self._write_aar(
                build / "outputs/aar/client-bridge-release.aar",
                ("Rows", "UpgradeActivity", "GalleryKt"),
            )
            with patch("check.project", return_value=build):
                with self.assertRaises(KeyError):
                    check.compile_clients(
                        Path(scratch), ("3.0.0", dict(check.BASELINES[1][2]), None), True, api_level="3.0.0"
                    )

    def _prepare_app_build(
        self, root, *, xml_attrs=None, suite_counts=None, mapping_text="a -> b\n"
    ):
        xml_attrs = xml_attrs or {"skipped": "0", "errors": "0", "failures": "0"}
        suite_counts = suite_counts or {"UpgradeTest": 6, "RecreationTrackerTest": 42}
        build = root / "build"
        clients = {}
        for surface in ("core", "bridge"):
            client_aar = root / f"{surface}.aar"
            client_aar.write_bytes(surface.encode("utf-8"))
            clients[surface] = client_aar
            task = f"test{surface.capitalize()}DebugUnitTest"
            for suite_name, testcase_count in suite_counts.items():
                xml_path = (
                    build / "test-results" / task / f"TEST-test.parchment.runner.{suite_name}.xml"
                )
                xml_path.parent.mkdir(parents=True, exist_ok=True)
                source = Path(HERE) / "app/src/test/java/test/parchment/runner" / f"{suite_name}.kt"
                kotlin = source.read_text(encoding="utf-8")
                # Robolectric omits the suffix for the last SDK in the fixture.
                self.assertIn("@Config(sdk=[24,35,37])", "".join(kotlin.split()))
                methods = re.findall(r"@Test\s+fun\s+(\w+)\(", kotlin)
                names = [method + suffix for suffix in ("[24]", "[35]", "") for method in methods]
                classname = f"test.parchment.runner.{suite_name}"
                cases = "".join(
                    f'<testcase name="{name}" classname="{classname}"/>' for name in names[:testcase_count]
                )
                xml = (
                    f'<testsuite name="{classname}" tests="{testcase_count}" '
                    f'skipped="{xml_attrs["skipped"]}" '
                    f'errors="{xml_attrs["errors"]}" '
                    f'failures="{xml_attrs["failures"]}">{cases}</testsuite>'
                )
                xml_path.write_text(xml, encoding="utf-8")
            for variant in check.TYPES:
                apk = build / "outputs/apk" / surface / variant.lower() / f"app-{surface}-{variant.lower()}.apk"
                apk.parent.mkdir(parents=True, exist_ok=True)
                apk.write_bytes(f"{surface}-{variant}".encode())
                if variant == "Release":
                    mapping = build / "outputs/mapping" / f"{surface}{variant}" / "mapping.txt"
                    mapping.parent.mkdir(parents=True, exist_ok=True)
                    mapping.write_text(mapping_text, encoding="utf-8")
        return build, clients

    def test_adpf_apk_must_retain_all_four_jni_binaries_from_resolved_runtime_aar(self):
        with tempfile.TemporaryDirectory() as scratch:
            root = Path(scratch)
            aar = root / "adpf.aar"
            apk = root / "adpf.apk"
            abis = ("arm64-v8a", "armeabi-v7a", "x86", "x86_64")
            with ZipFile(aar, "w") as archive:
                archive.writestr("jni/", b"")
                for abi in abis:
                    archive.writestr(f"jni/{abi}/", b"")
                    archive.writestr(f"jni/{abi}/libparchment_adpf.so", abi.encode())
            records = f"adpfReleaseRuntimeClasspath\tparchment-adpf\ttrial\t{aar}"
            for scenario in ("complete", "missing", "changed", "empty"):
                with self.subTest(scenario=scenario):
                    with ZipFile(apk, "w") as archive:
                        for abi in abis:
                            if abi == "x86" and scenario == "missing":
                                continue
                            data = abi.encode()
                            if abi == "x86_64" and scenario == "changed":
                                data = b"wrong-library"
                            if scenario == "empty":
                                data = b""
                            archive.writestr(f"lib/{abi}/libparchment_adpf.so", data)
                    if scenario == "complete":
                        check.verify_adpf_payload(apk, records, "adpfRelease")
                    else:
                        with self.assertRaisesRegex(ValueError, "ADPF native"):
                            check.verify_adpf_payload(apk, records, "adpfRelease")

    def test_adpf_rejects_extra_abis_libraries_and_duplicate_entries_in_either_archive(self):
        with tempfile.TemporaryDirectory() as scratch:
            aar, apk = Path(scratch) / "adpf.aar", Path(scratch) / "adpf.apk"
            records = f"adpfDebugRuntimeClasspath\tparchment-adpf\ttrial\t{aar}"
            for target in (aar, apk):
                for extra in ("riscv64/libparchment_adpf.so", "x86/libother.so", "x86/libparchment_adpf.so"):
                    with self.subTest(target=target.name, extra=extra):
                        for path, prefix in ((aar, "jni"), (apk, "lib")):
                            with ZipFile(path, "w") as archive:
                                for abi in ("arm64-v8a", "armeabi-v7a", "x86", "x86_64"):
                                    archive.writestr(f"{prefix}/{abi}/libparchment_adpf.so", abi.encode())
                                if path == target:
                                    with warnings.catch_warnings():
                                        warnings.filterwarnings("ignore", message="Duplicate name:")
                                        archive.writestr(f"{prefix}/{extra}", b"x86")
                        with self.assertRaisesRegex(ValueError, "ADPF native"):
                            check.verify_adpf_payload(apk, records, "adpfDebug")

    def test_adpf_phase_rejects_missing_frozen_adpf_client(self):
        args = argparse.Namespace(offline=True, output=None, serial=[])
        clients = {"core": Path("core.aar"), "bridge": Path("bridge.aar")}
        with patch("check.project") as project, self.assertRaisesRegex(ValueError, "Unexpected clients"):
            check.run_apps(Path("source"), ("trial", {}, None), clients, args)
        project.assert_not_called()

    def test_run_apps_rejects_empty_mapping(self):
        with tempfile.TemporaryDirectory() as scratch:
            root = Path(scratch)
            build, clients = self._prepare_app_build(root, mapping_text="")
            args = argparse.Namespace(offline=True, output=None, serial=[])
            with patch("check.project", return_value=build):
                with self.assertRaisesRegex(ValueError, "Missing R8 mapping"):
                    check.run_apps(
                        root / "control-2.4.0",
                        ("2.4.0", dict(check.BASELINES[0][2]), None),
                        clients,
                        args,
                    )

    def test_run_apps_requires_each_robolectric_method_and_sdk_once(self):
        with tempfile.TemporaryDirectory() as scratch:
            root = Path(scratch)
            build, clients = self._prepare_app_build(root)
            args = argparse.Namespace(offline=True, output=None, serial=[])
            library = ("2.4.0", dict(check.BASELINES[0][2]), None)
            with patch("check.project", return_value=build):
                check.run_apps(root / "control-2.4.0", library, clients, args)
                for suite, method in (
                    ("UpgradeTest", "layoutAndRestorationSurviveRecreation"),
                    ("RecreationTrackerTest", "tracksRealRobolectricRecreation"),
                ):
                    path = build / "test-results/testBridgeDebugUnitTest" / f"TEST-test.parchment.runner.{suite}.xml"
                    xml = path.read_text(encoding="utf-8")
                    for original, replacement in (
                        (method + "[24]", method + "[35]"),
                        (method + "[35]", method + "[36]"),
                        (method + '"', 'unexpectedMethod"'),
                        ('<testsuite name="', '<testsuite name="other.'),
                        ('classname="', 'classname="other.'),
                        ('tests="', 'tests="1'),
                        ("/>", "><skipped/></testcase>"),
                        ("/>", "><error/></testcase>"),
                        ("/>", "><failure/></testcase>"),
                    ):
                        with self.subTest(suite=suite, replacement=replacement):
                            self.assertIn(original, xml)
                            path.write_text(xml.replace(original, replacement, 1), encoding="utf-8")
                            with self.assertRaisesRegex(ValueError, "Incomplete API 24, 35, 37 suite"):
                                check.run_apps(root / "control-2.4.0", library, clients, args)
                    path.write_text(xml, encoding="utf-8")

    def test_run_apps_rejects_failed_xml_test_case(self):
        with tempfile.TemporaryDirectory() as scratch:
            root = Path(scratch)
            build, clients = self._prepare_app_build(
                root, xml_attrs={"skipped": "0", "errors": "0", "failures": "1"}
            )
            args = argparse.Namespace(offline=True, output=None, serial=[])
            with patch("check.project", return_value=build):
                with self.assertRaisesRegex(ValueError, "Incomplete API 24, 35, 37 suite"):
                    check.run_apps(
                        root / "control-2.4.0",
                        ("2.4.0", dict(check.BASELINES[0][2]), None),
                        clients,
                        args,
                    )

    def test_run_apps_rejects_incomplete_testcase_count(self):
        with tempfile.TemporaryDirectory() as scratch:
            root = Path(scratch)
            counts = {"UpgradeTest": 5, "RecreationTrackerTest": 42}
            build, clients = self._prepare_app_build(root, suite_counts=counts)
            args = argparse.Namespace(offline=True, output=None, serial=[])
            with patch("check.project", return_value=build):
                with self.assertRaisesRegex(ValueError, "Incomplete API 24, 35, 37 suite"):
                    check.run_apps(
                        root / "control-2.4.0",
                        ("2.4.0", dict(check.BASELINES[0][2]), None),
                        clients,
                        args,
                    )

    def test_run_apps_rejects_incomplete_recreation_tracker_suite(self):
        with tempfile.TemporaryDirectory() as scratch:
            root = Path(scratch)
            counts = {"UpgradeTest": 6, "RecreationTrackerTest": 41}
            build, clients = self._prepare_app_build(root, suite_counts=counts)
            args = argparse.Namespace(offline=True, output=None, serial=[])
            with patch("check.project", return_value=build):
                with self.assertRaisesRegex(ValueError, "Incomplete API 24, 35, 37 suite"):
                    check.run_apps(
                        root / "control-2.4.0",
                        ("2.4.0", dict(check.BASELINES[0][2]), None),
                        clients,
                        args,
                    )

    def test_run_apps_rejects_skipped_xml_test_case(self):
        with tempfile.TemporaryDirectory() as scratch:
            root = Path(scratch)
            build, clients = self._prepare_app_build(
                root, xml_attrs={"skipped": "1", "errors": "0", "failures": "0"}
            )
            args = argparse.Namespace(offline=True, output=None, serial=[])
            with patch("check.project", return_value=build):
                with self.assertRaisesRegex(ValueError, "Incomplete API 24, 35, 37 suite"):
                    check.run_apps(
                        root / "control-2.4.0",
                        ("2.4.0", dict(check.BASELINES[0][2]), None),
                        clients,
                        args,
                    )


class MainOrchestrationTest(unittest.TestCase):
    def test_phases_and_baselines_align_between_check_and_device(self):
        self.assertEqual(
            check.PHASES,
            (
                "control-2.4.0", "binary-2.4.0",
                "control-3.0.0", "binary-3.0.0",
                "control-3.1.0", "binary-3.1.0",
                "source",
            ),
        )
        self.assertEqual(check.PHASES, device.PHASES)
        self.assertEqual([version for version, _, _ in check.BASELINES], ["2.4.0", "3.0.0", "3.1.0"])
        for version, api_level, digests in check.BASELINES:
            self.assertEqual(api_level, version)
            expected = {"parchment", "parchment-recyclerview"}
            if version == "3.1.0":
                expected.update(("parchment-adpf", "parchment-layout-compiler"))
                self.assertEqual(digests["parchment-adpf"], "1f9eaa9aeb26de457d54385c3d0bd5d1c161b4674c5e57951af8348ec75e9a25")
                self.assertEqual(digests["parchment-layout-compiler"], "db3d69dc10845539ae70d92be639e46a24ab32758a0ae250850dfd0d262af5ae")
            self.assertEqual(set(digests), expected)
            for sha in digests.values():
                self.assertEqual(len(sha), 64)
                int(sha, 16)

    @patch("check.verify_compiler_swap")
    def test_main_runs_seven_phases_in_order_and_writes_manifest(self, swap):
        candidate = (
            "0.0.0-upgrade",
            {"parchment": "cand-core", "parchment-recyclerview": "cand-bridge"},
            Path("/tmp/staged"),
        )
        compile_calls = []
        run_calls = []

        def fake_compile(work, library, offline, api_level="2.4.0"):
            compile_calls.append((work.name, library, offline, api_level))
            return {
                "core": Path(f"/tmp/{work.name}-core.aar"),
                "bridge": Path(f"/tmp/{work.name}-bridge.aar"),
            }

        def fake_run_apps(work, library, clients, args):
            run_calls.append((work.name, library, dict(clients)))
            return {
                "versions": library[1],
                "clients": {surface: str(path) for surface, path in clients.items()},
            }

        with tempfile.TemporaryDirectory() as scratch:
            output = Path(scratch) / "bundle"
            stdout = io.StringIO()
            with (
                patch("check.HERE", Path(scratch)),
                patch("check.stage", return_value=candidate),
                patch("check.compile_clients", side_effect=fake_compile),
                patch("check.run_apps", side_effect=fake_run_apps),
                patch("check.verify_nullability") as nullability,
                patch("sys.stdout", stdout),
            ):
                check.main(["--offline", "--output", str(output)])

            swap.assert_called_once()
            self.assertEqual(swap.call_args.args[0].name, "published-clients-3.1.0")
            self.assertEqual(swap.call_args.args[1], candidate)
            nullability.assert_called_once()
            work, repo, version, offline = nullability.call_args.args
            self.assertEqual(work.name, "rebuilt-clients")
            self.assertEqual((repo, version, offline), (candidate[2], candidate[0], True))
            self.assertEqual(
                [(name, lib[0], offline, api) for name, lib, offline, api in compile_calls],
                [
                    ("published-clients-2.4.0", "2.4.0", True, "2.4.0"),
                    ("published-clients-3.0.0", "3.0.0", True, "3.0.0"),
                    ("published-clients-3.1.0", "3.1.0", True, "3.1.0"),
                    ("rebuilt-clients", "0.0.0-upgrade", True, "candidate"),
                ],
            )
            self.assertEqual([name for name, _, _ in run_calls], list(check.PHASES))
            self.assertEqual(
                [lib[0] for _, lib, _ in run_calls],
                [
                    "2.4.0", "0.0.0-upgrade",
                    "3.0.0", "0.0.0-upgrade",
                    "3.1.0", "0.0.0-upgrade",
                    "0.0.0-upgrade",
                ],
            )
            self.assertEqual(run_calls[0][2], run_calls[1][2])
            self.assertEqual(run_calls[2][2], run_calls[3][2])
            self.assertEqual(run_calls[4][2], run_calls[5][2])
            self.assertNotEqual(run_calls[0][2], run_calls[2][2])
            self.assertNotEqual(run_calls[2][2], run_calls[4][2])
            self.assertNotEqual(run_calls[4][2], run_calls[6][2])

            manifest = json.loads((output / "results.json").read_text(encoding="utf-8"))
            self.assertEqual(set(manifest.keys()), set(device.PHASES))
            self.assertIn(
                "Verified 2.4.0, 3.0.0, and 3.1.0 published, binary-swap, and recompiled clients.",
                stdout.getvalue(),
            )

    @patch("check.verify_compiler_swap")
    def test_main_rejects_client_digest_mismatch_for_each_baseline(self, swap):
        candidate = (
            "0.0.0-upgrade",
            {"parchment": "cand-core", "parchment-recyclerview": "cand-bridge"},
            Path("/tmp/staged"),
        )
        for bad_version in ("2.4.0", "3.0.0", "3.1.0"):
            with self.subTest(bad_version=bad_version):

                def fake_compile(work, library, offline, api_level="2.4.0"):
                    return {
                        "core": Path(f"/tmp/{work.name}-core.aar"),
                        "bridge": Path(f"/tmp/{work.name}-bridge.aar"),
                    }

                def fake_run_apps(work, library, clients, args, bad_version=bad_version):
                    client_digests = {surface: str(path) for surface, path in clients.items()}
                    if work.name == f"binary-{bad_version}":
                        client_digests["core"] = "mutated"
                    return {"versions": library[1], "clients": client_digests}

                with tempfile.TemporaryDirectory() as scratch:
                    with (
                        patch("check.HERE", Path(scratch)),
                        patch("check.stage", return_value=candidate),
                        patch("check.compile_clients", side_effect=fake_compile),
                        patch("check.run_apps", side_effect=fake_run_apps),
                    ):
                        with self.assertRaisesRegex(
                            ValueError, f"The {bad_version} client changed during the runtime swap"
                        ):
                            check.main(["--offline"])


class MavenRetryTest(unittest.TestCase):
    CENTRAL_429 = (
        "* What went wrong:\n"
        "Could not resolve all files for configuration ':client:coreReleaseCompileClasspath'.\n"
        "> Could not GET 'https://repo.maven.apache.org/maven2/mobi/parchment/parchment/2.4.0/parchment-2.4.0.pom'. "
        "Received status code 429 from server: Too Many Requests\n"
        "* Try:\n"
        "> Run with --stacktrace option.\n"
    )
    CENTRAL_300_429 = (
        "* What went wrong:\n"
        "Could not resolve all files for configuration ':client:bridgeReleaseCompileClasspath'.\n"
        "> Could not GET 'https://repo.maven.apache.org/maven2/mobi/parchment/parchment-recyclerview/3.0.0/parchment-recyclerview-3.0.0.aar'. "
        "Received status code 429 from server: Too Many Requests\n"
        "* Try:\n"
        "> Run with --stacktrace option.\n"
    )
    MULTILINE_429 = (
        "* What went wrong:\n"
        "   > Could not HEAD 'https://repo.maven.apache.org/maven2/example.pom'.\n"
        "      > Received status code 429 from server: Too Many Requests\n"
        "* Try:\n"
    )

    def test_detects_single_and_parallel_pure_maven_central_429s(self):
        self.assertTrue(check.is_maven_central_rate_limit(self.CENTRAL_429))
        self.assertTrue(check.is_maven_central_rate_limit(self.CENTRAL_300_429))
        self.assertTrue(check.is_maven_central_rate_limit(self.MULTILINE_429))
        self.assertTrue(check.is_maven_central_rate_limit(self.CENTRAL_429 + "\n" + self.CENTRAL_300_429))
        self.assertTrue(check.is_maven_central_rate_limit(self.CENTRAL_429 + "\n" + self.MULTILINE_429))
        double_in_one = (
            "* What went wrong:\n"
            "   > Could not GET 'https://repo.maven.apache.org/maven2/first.pom'.\n"
            "      > Received status code 429 from server: Too Many Requests\n"
            "   > Could not HEAD 'https://repo.maven.apache.org/maven2/second.pom'.\n"
            "      > Received status code 429 from server: Too Many Requests\n"
            "* Try:\n"
        )
        self.assertTrue(check.is_maven_central_rate_limit(double_in_one))

    def test_ignores_non_central_mixed_and_unrelated_failures(self):
        other_host = self.CENTRAL_429.replace("repo.maven.apache.org/maven2/", "dl.google.com/dl/android/maven2/")
        compile_failure = "* What went wrong:\nExecution failed for task ':client:compileJava'.\n* Try:\n"
        timeout_then_429 = (
            "* What went wrong:\n"
            "   > Could not GET 'https://repo.maven.apache.org/maven2/first.pom'.\n"
            "      > Read timed out\n"
            "   > Could not GET 'https://repo.maven.apache.org/maven2/second.pom'.\n"
            "      > Received status code 429 from server: Too Many Requests\n"
            "* Try:\n"
        )
        rate_limit_then_timeout = (
            "* What went wrong:\n"
            "   > Could not GET 'https://repo.maven.apache.org/maven2/first.pom'.\n"
            "      > Received status code 429 from server: Too Many Requests\n"
            "   > Could not GET 'https://repo.maven.apache.org/maven2/second.pom'.\n"
            "      > Read timed out\n"
            "* Try:\n"
        )
        cases = (
            other_host,
            self.CENTRAL_429.replace("429", "403"),
            self.CENTRAL_429 + "\n" + compile_failure,
            self.CENTRAL_429 + "\n" + other_host,
            "* What went wrong:\nCompilation failed\n* Try:\n",
            timeout_then_429,
            rate_limit_then_timeout,
            self.MULTILINE_429.replace("* Try:", "   > Received status code 403 from server: Forbidden\n* Try:"),
            self.MULTILINE_429.replace("* Try:", "   > Could not HEAD 'https://elsewhere.example/a'.\n* Try:"),
            self.MULTILINE_429.replace("* Try:", "   > There were failing tests.\n* Try:"),
            self.MULTILINE_429.replace("* Try:", "   > Compilation failed; see output.\n* Try:"),
            "Received status code 429 from server: Too Many Requests\n",
        )
        for sample in cases:
            with self.subTest(sample=sample):
                self.assertFalse(check.is_maven_central_rate_limit(sample))

    @patch("check.time.sleep")
    @patch("check._run_gradle_once")
    def test_retries_central_429_until_success(self, run_once, sleep):
        for payload in (self.CENTRAL_429, self.CENTRAL_300_429):
            with self.subTest(payload=payload):
                run_once.reset_mock()
                sleep.reset_mock()
                run_once.side_effect = [(1, payload), (0, "BUILD SUCCESSFUL\n")]
                stderr = io.StringIO()
                with patch("check.sys.stderr", stderr):
                    check.gradle(Path("."), False, ":client:assembleRelease")
                self.assertEqual(run_once.call_count, 2)
                sleep.assert_called_once_with(30)
                self.assertIn("attempt 2 of 5 in 30s", stderr.getvalue())

    @patch("check.time.sleep")
    @patch("check._run_gradle_once")
    def test_parallel_throttles_do_not_mask_a_subsequent_compile_failure(self, run_once, sleep):
        throttled = self.CENTRAL_429 + "\n" + self.CENTRAL_429
        failure = "* What went wrong:\nCompilation failed\n* Try:\n"
        run_once.side_effect = [(1, throttled), (7, failure)]
        with patch("check.sys.stderr", io.StringIO()), self.assertRaises(subprocess.CalledProcessError) as error:
            check.gradle(Path("."), False, ":client:assembleRelease")
        self.assertEqual(error.exception.returncode, 7)
        self.assertEqual(error.exception.output, failure)
        first, second = run_once.call_args_list
        self.assertEqual(first, second)
        sleep.assert_called_once_with(30)

    @patch("check.time.sleep")
    @patch("check._run_gradle_once")
    def test_stops_after_max_attempts_on_repeated_429(self, run_once, sleep):
        run_once.side_effect = [(1, self.CENTRAL_429)] * check.MAX_GRADLE_ATTEMPTS
        stderr = io.StringIO()
        with patch("check.sys.stderr", stderr):
            with self.assertRaises(subprocess.CalledProcessError):
                check.gradle(Path("."), False, ":client:assembleRelease")
        self.assertEqual(run_once.call_count, 5)
        self.assertEqual([call.args[0] for call in sleep.call_args_list], [30, 60, 60, 60])

    @patch("check.time.sleep")
    @patch("check._run_gradle_once")
    def test_does_not_retry_offline_signal_or_compile_error(self, run_once, sleep):
        run_once.return_value = (1, "* What went wrong:\nCompilation failed\n* Try:\n")
        with self.assertRaises(subprocess.CalledProcessError):
            check.gradle(Path("."), False, ":client:assembleRelease")
        self.assertEqual(run_once.call_count, 1)
        sleep.assert_not_called()

        for signal_code in (130, 143, -2):
            run_once.reset_mock()
            run_once.return_value = (signal_code, self.CENTRAL_429)
            with self.assertRaises(subprocess.CalledProcessError):
                check.gradle(Path("."), False, ":client:assembleRelease")
            self.assertEqual(run_once.call_count, 1)
            sleep.assert_not_called()

        run_once.reset_mock()
        run_once.return_value = (1, self.CENTRAL_429)
        with self.assertRaises(subprocess.CalledProcessError):
            check.gradle(Path("."), True, ":client:assembleRelease")
        self.assertEqual(run_once.call_count, 1)
        sleep.assert_not_called()

    def test_run_gradle_once_closes_stdout_pipe_cleanly(self):
        captured = io.StringIO()
        with warnings.catch_warnings(record=True) as recorded:
            warnings.simplefilter("always", ResourceWarning)
            with patch("check.sys.stdout", captured):
                code, output = check._run_gradle_once([sys.executable, "-c", "print('ok')"], Path("."))
            gc.collect()
        self.assertEqual(code, 0)
        self.assertEqual(output, "ok\n")
        self.assertEqual(captured.getvalue(), "ok\n")
        self.assertEqual(recorded, [])


class DeviceTest(unittest.TestCase):
    def test_success_marker_and_completion_required(self):
        marker = "INSTRUMENTATION_RESULT: upgrade=passed"
        ok = "INSTRUMENTATION_CODE: -1"
        self.assertTrue(device.passed(marker + "\n" + ok))
        self.assertFalse(device.passed(marker))
        self.assertFalse(device.passed(ok))
        self.assertFalse(device.passed(marker + "\nINSTRUMENTATION_CODE: 0"))
        self.assertFalse(device.passed(marker + "\n" + ok + "\nINSTRUMENTATION_FAILED"))

    @patch("device.shutil.which", return_value="adb")
    @patch("device.subprocess.run")
    def test_never_replaces_an_existing_package(self, run, which):
        run.return_value.stdout = "package:test.parchment.runner.core"
        with self.assertRaisesRegex(RuntimeError, "already installed"):
            device.verify("emulator-5554", Path("core.apk"), "core")
        self.assertEqual(run.call_count, 1)
        self.assertEqual(run.call_args.args[0][:3], ["adb", "-s", "emulator-5554"])

    @patch("device.shutil.which", return_value="adb")
    @patch("device.subprocess.run")
    def test_rejects_non_numeric_sdk(self, run, which):
        replies = ["", "unknown"]
        run.side_effect = [device.subprocess.CompletedProcess([], 0, line) for line in replies]
        with self.assertRaisesRegex(RuntimeError, "Could not determine Android SDK"):
            device.verify("emulator-5554", Path("core.apk"), "core", 35)

    @patch("device.shutil.which", return_value="adb")
    @patch("device.subprocess.run")
    def test_rejects_api_mismatch(self, run, which):
        replies = ["", "34"]
        run.side_effect = [device.subprocess.CompletedProcess([], 0, line) for line in replies]
        with self.assertRaisesRegex(RuntimeError, "Expected API 35 on emulator-5554, got 34"):
            device.verify("emulator-5554", Path("core.apk"), "core", 35)

    @patch("device.shutil.which", return_value="adb")
    @patch("device.subprocess.run")
    def test_rejects_install_failure(self, run, which):
        replies = ["", "35", "Failure [INSTALL_FAILED_OLDER_SDK]"]
        run.side_effect = [device.subprocess.CompletedProcess([], 0, line) for line in replies]
        with self.assertRaisesRegex(RuntimeError, "Install failed"):
            device.verify("emulator-5554", Path("core.apk"), "core", 35)

    @patch("device.shutil.which", return_value="adb")
    @patch("device.subprocess.run")
    def test_verify_clears_logcat_before_instrument_and_skips_dump_on_pass(self, run, which):
        replies = [
            "",
            "21",
            "Success",
            "",
            "INSTRUMENTATION_RESULT: upgrade=passed\nINSTRUMENTATION_CODE: -1",
            "Success",
        ]
        run.side_effect = [device.subprocess.CompletedProcess([], 0, line) for line in replies]
        with patch("sys.stdout", io.StringIO()):
            api = device.verify("emulator-5554", Path("core.apk"), "core", 21)
        self.assertEqual(api, 21)
        commands = [call.args[0] for call in run.call_args_list]
        self.assertEqual(
            commands,
            [
                ["adb", "-s", "emulator-5554", "shell", "pm", "list", "packages", "test.parchment.runner.core"],
                ["adb", "-s", "emulator-5554", "shell", "getprop", "ro.build.version.sdk"],
                ["adb", "-s", "emulator-5554", "install", "--no-streaming", Path("core.apk")],
                ["adb", "-s", "emulator-5554", "logcat", "-c"],
                [
                    "adb",
                    "-s",
                    "emulator-5554",
                    "shell",
                    "am",
                    "instrument",
                    "-w",
                    "test.parchment.runner.core/test.parchment.runner.UpgradeInstrumentation",
                ],
                ["adb", "-s", "emulator-5554", "uninstall", "test.parchment.runner.core"],
            ],
        )

    @patch("device.shutil.which", return_value="adb")
    @patch("device.subprocess.run")
    def test_uninstalls_after_failed_probe_and_captures_crash_logcat(self, run, which):
        crash_log = "\n".join(
            [
                "12-14 03:50:58.100  1000  1001 D NoiseTag: unrelated chatter",
                "12-14 03:50:58.200  1234  1256 F libc    : Fatal signal 11 (SIGSEGV), code 1, fault addr 0x0",
                "12-14 03:50:58.210   500   500 F DEBUG   : *** *** *** *** *** *** *** ***",
                "12-14 03:50:58.220   500   500 F DEBUG   : backtrace:",
                "12-14 03:50:58.230   500   500 F DEBUG   :     #00 pc 00001234 /system/lib/libandroid_runtime.so",
                "12-14 03:50:58.240   700   701 W ActivityManager: Error in test.parchment.runner.core",
            ]
        )
        replies = [
            "",
            "21",
            "Success",
            "",
            "INSTRUMENTATION_RESULT: shortMsg=Native crash\nINSTRUMENTATION_CODE: 0",
            crash_log,
            "Success",
        ]
        run.side_effect = [device.subprocess.CompletedProcess([], 0, line) for line in replies]
        with self.assertRaises(RuntimeError) as ctx:
            device.verify("emulator-5554", Path("core.apk"), "core", 21)
        message = str(ctx.exception)
        self.assertIn("Probe failed on emulator-5554, API 21", message)
        self.assertIn("--- device logcat ---", message)
        self.assertIn("Fatal signal 11 (SIGSEGV)", message)
        self.assertIn("libandroid_runtime.so", message)
        self.assertNotIn("unrelated chatter", message)
        self.assertEqual(run.call_args.args[0][-2:], ["uninstall", "test.parchment.runner.core"])

    @patch("device.shutil.which", return_value="adb")
    @patch("device.subprocess.run")
    def test_failed_probe_falls_back_to_tail_and_handles_logcat_errors(self, run, which):
        generic_log = "\n".join(f"12-14 03:50:58.{i:03d}  100  100 I AppTag : line-{i}" for i in range(80))
        run.side_effect = [
            device.subprocess.CompletedProcess([], 0, ""),
            device.subprocess.CompletedProcess([], 0, "23"),
            device.subprocess.CompletedProcess([], 0, "Success"),
            subprocess.TimeoutExpired(["adb", "logcat", "-c"], 15),
            device.subprocess.CompletedProcess([], 0, "INSTRUMENTATION_CODE: 0"),
            device.subprocess.CompletedProcess([], 0, generic_log),
            device.subprocess.CompletedProcess([], 0, "Success"),
        ]
        with self.assertRaises(RuntimeError) as ctx:
            device.verify("emulator-5554", Path("core.apk"), "core", 23)
        message = str(ctx.exception)
        self.assertIn("--- device logcat ---", message)
        self.assertIn("line-79", message)
        self.assertNotIn("line-0\n", message)

        run.reset_mock()
        run.side_effect = [
            device.subprocess.CompletedProcess([], 0, ""),
            device.subprocess.CompletedProcess([], 0, "23"),
            device.subprocess.CompletedProcess([], 0, "Success"),
            device.subprocess.CompletedProcess([], 1, "clear unsupported"),
            device.subprocess.CompletedProcess([], 0, "INSTRUMENTATION_CODE: 0"),
            subprocess.TimeoutExpired(["adb", "logcat", "-d"], 15),
            device.subprocess.CompletedProcess([], 0, "Success"),
        ]
        with self.assertRaises(RuntimeError) as ctx:
            device.verify("emulator-5554", Path("core.apk"), "core", 23)
        self.assertIn("<logcat unavailable:", str(ctx.exception))
        self.assertEqual(run.call_args.args[0][-2:], ["uninstall", "test.parchment.runner.core"])

        run.reset_mock()
        run.side_effect = [
            device.subprocess.CompletedProcess([], 0, ""),
            device.subprocess.CompletedProcess([], 0, "23"),
            device.subprocess.CompletedProcess([], 0, "Success"),
            device.subprocess.CompletedProcess([], 0, ""),
            device.subprocess.CompletedProcess([], 0, "INSTRUMENTATION_CODE: 0"),
            device.subprocess.CompletedProcess([], 1, "logd unreachable"),
            device.subprocess.CompletedProcess([], 0, "Success"),
        ]
        with self.assertRaises(RuntimeError) as ctx:
            device.verify("emulator-5554", Path("core.apk"), "core", 23)
        self.assertIn("<logcat exited 1: logd unreachable>", str(ctx.exception))
        self.assertEqual(run.call_args.args[0][-2:], ["uninstall", "test.parchment.runner.core"])

    def test_extract_crash_logcat_caps_matching_lines(self):
        lines = [f"12-14 03:50:58.000   500   500 F DEBUG   : frame #{i}" for i in range(200)]
        extracted = device._extract_crash_logcat("\n".join(lines), max_lines=120)
        out_lines = extracted.splitlines()
        self.assertEqual(len(out_lines), 120)
        self.assertIn("frame #80", out_lines[0])
        self.assertIn("frame #199", out_lines[-1])
        self.assertEqual(device._extract_crash_logcat("   \n\n"), "")

    def test_extract_crash_logcat_matches_all_signals_fatal_tags_and_markers(self):
        samples = [
            "12-14 03:50:58.100  1234  1256 E AndroidRuntime: FATAL EXCEPTION: main",
            "12-14 03:50:58.101  1234  1256 F libc    : Fatal signal 6 (SIGABRT)",
            "12-14 03:50:58.102  1234  1256 F libc    : Fatal signal 7 (SIGBUS)",
            "12-14 03:50:58.103  1234  1256 F libc    : Fatal signal 8 (SIGFPE)",
            "12-14 03:50:58.104  1234  1256 F libc    : Fatal signal 4 (SIGILL)",
            "12-14 03:50:58.105  1234  1256 I App     : art/runtime/runtime.cc:500 abort",
            "12-14 03:50:58.106  1234  1256 I App     : FORTIFY: pthread_mutex_lock called on destroyed mutex",
            "12-14 03:50:58.107  1234  1256 I App     : JNI DETECTED ERROR IN APPLICATION",
            "12-14 03:50:58.108  1234  1256 I App     : Runtime aborting...",
            "12-14 03:50:58.109  1234  1256 I App     : java.lang.IllegalStateException: Check failed.",
            "12-14 03:50:58.110  1234  1256 I App     : ANR in test.app",
            "12-14 03:50:58.111   180   180 I DEBUG   : *** *** *** *** *** *** *** ***",
            "12-14 03:50:58.112  4321  4321 F t.runner.bridge: runtime.cc:669] Check failed: x != nullptr",
            "F/t.runner.bridge( 4321): abrupt fatal line",
            "12-14 03:50:58.113  1234  1256 I ActivityManager: Process test.parchment.runner.bridge (pid 4321) has died",
            "12-14 03:50:58.114  1234  1256 W art     : Verification failed for class Foo",
            "12-14 03:50:58.115  1234  1256 E dex2oat : Compilation error",
            "12-14 03:50:58.116   500   500 I debuggerd64: dumping tombstone",
            "12-14 03:50:58.117   500   500 I crash_dump32: obtaining output fd",
        ]
        noise = [
            "12-14 03:50:58.001  1234  1240 I art     : Background sticky concurrent mark sweep GC freed 12KB",
            "12-14 03:50:58.002   700   701 I ActivityManager: Start proc 4321:com.example.other",
            "12-14 03:50:58.003   700   701 I ActivityManager: Displayed com.example.other/.Main: +120ms",
            "12-14 03:50:58.004  1234  1240 I libc    : routine info message",
            "12-14 03:50:58.005  1234  1240 I dex2oat : dex2oat took 42ms",
            "12-14 03:50:58.006  1234  1240 I AppTag  : score F is not a fatal priority",
        ]
        extracted = device._extract_crash_logcat("\n".join(noise + samples)).splitlines()
        self.assertEqual(extracted, samples)

    def test_routine_art_and_activity_manager_info_do_not_suppress_tail_fallback(self):
        lines = [
            "12-14 03:50:58.000  1234  1240 I art     : Background sticky concurrent mark sweep GC",
            "12-14 03:50:58.001   700   701 I ActivityManager: Start proc 1234:com.android.systemui",
        ] + [f"12-14 03:50:58.{i:03d}  100  100 I AppTag  : tail-{i}" for i in range(80)]
        extracted = device._extract_crash_logcat("\n".join(lines), fallback_lines=60).splitlines()
        self.assertEqual(len(extracted), 60)
        self.assertIn("tail-20", extracted[0])
        self.assertIn("tail-79", extracted[-1])
        self.assertFalse(any("Background sticky" in line for line in extracted))

    @patch("device.shutil.which", return_value="adb")
    @patch("device.subprocess.run")
    def test_instrument_subprocess_errors_preserve_cause_and_handle_empty_or_failing_logcat(
        self, run, which
    ):
        instrument_error = subprocess.CalledProcessError(1, ["adb", "shell", "am", "instrument"])
        run.side_effect = [
            device.subprocess.CompletedProcess([], 0, ""),
            device.subprocess.CompletedProcess([], 0, "21"),
            device.subprocess.CompletedProcess([], 0, "Success"),
            device.subprocess.CompletedProcess([], 0, ""),
            instrument_error,
            subprocess.TimeoutExpired(["adb", "logcat", "-d"], 15),
            device.subprocess.CompletedProcess([], 0, "Success"),
        ]
        with self.assertRaises(RuntimeError) as ctx:
            device.verify("emulator-5554", Path("core.apk"), "core", 21)
        self.assertIs(ctx.exception.__cause__, instrument_error)
        self.assertIn("<logcat unavailable:", str(ctx.exception))
        self.assertEqual(run.call_args.args[0][-2:], ["uninstall", "test.parchment.runner.core"])

        run.reset_mock()
        run.side_effect = [
            device.subprocess.CompletedProcess([], 0, ""),
            device.subprocess.CompletedProcess([], 0, "21"),
            device.subprocess.CompletedProcess([], 0, "Success"),
            device.subprocess.CompletedProcess([], 0, ""),
            device.subprocess.CompletedProcess([], 0, "INSTRUMENTATION_CODE: 0"),
            device.subprocess.CompletedProcess([], 1, ""),
            device.subprocess.CompletedProcess([], 0, "Success"),
        ]
        with self.assertRaises(RuntimeError) as ctx:
            device.verify("emulator-5554", Path("core.apk"), "core", 21)
        self.assertIn("--- device logcat ---\n<logcat exited 1>", str(ctx.exception))
        self.assertNotIn("<logcat exited 1:", str(ctx.exception))
        self.assertEqual(run.call_args.args[0][-2:], ["uninstall", "test.parchment.runner.core"])

        run.reset_mock()
        run.side_effect = [
            device.subprocess.CompletedProcess([], 0, ""),
            device.subprocess.CompletedProcess([], 0, "21"),
            device.subprocess.CompletedProcess([], 0, "Success"),
            device.subprocess.CompletedProcess([], 0, ""),
            device.subprocess.CompletedProcess([], 0, "INSTRUMENTATION_CODE: 0"),
            device.subprocess.CompletedProcess([], 0, "   \n"),
            device.subprocess.CompletedProcess([], 0, "Success"),
        ]
        with self.assertRaises(RuntimeError) as ctx:
            device.verify("emulator-5554", Path("core.apk"), "core", 21)
        self.assertNotIn("--- device logcat ---", str(ctx.exception))
        self.assertEqual(run.call_args.args[0][-2:], ["uninstall", "test.parchment.runner.core"])

    @patch("device.shutil.which", return_value="adb")
    @patch("device.subprocess.run")
    def test_instrument_timeout_captures_logcat_and_uninstalls(self, run, which):
        run.side_effect = [
            device.subprocess.CompletedProcess([], 0, ""),
            device.subprocess.CompletedProcess([], 0, "21"),
            device.subprocess.CompletedProcess([], 0, "Success"),
            device.subprocess.CompletedProcess([], 0, ""),
            subprocess.TimeoutExpired(["adb", "shell", "am", "instrument"], 120),
            device.subprocess.CompletedProcess(
                [], 0, "12-14 03:50:58.000  1234  1256 F libc    : Fatal signal 11 (SIGSEGV)"
            ),
            device.subprocess.CompletedProcess([], 0, "Success"),
        ]
        with self.assertRaises(RuntimeError) as ctx:
            device.verify("emulator-5554", Path("core.apk"), "core", 21)
        message = str(ctx.exception)
        self.assertIn("Probe failed on emulator-5554, API 21", message)
        self.assertIn("Fatal signal 11 (SIGSEGV)", message)
        self.assertEqual(run.call_args.args[0][-2:], ["uninstall", "test.parchment.runner.core"])

    @staticmethod
    def _write_bundle(bundle, phases=device.PHASES):
        results = {}
        for phase in phases:
            results[phase] = {}
            for surface in expected_surfaces(phase):
                for variant in ("Debug", "Release"):
                    key = surface + variant
                    apk = bundle / f"{phase}-{key}.apk"
                    apk.write_bytes(f"{phase}-{key}".encode())
                    results[phase][key] = {"sha256": check.digest(apk)}
        (bundle / "results.json").write_text(json.dumps(results), encoding="utf-8")
        return results

    @patch("device.prepare_device")
    @patch("device.verify")
    def test_check_bundle_verifies_all_apks(self, verify, prepare_device):
        with tempfile.TemporaryDirectory() as scratch:
            bundle = Path(scratch)
            self._write_bundle(bundle)
            device.check_bundle(bundle, "emulator-5554", 35)
            prepare_device.assert_called_once_with("emulator-5554", 35)
            self.assertEqual(verify.call_count, 34)
            verified = [(call.args[1].name, call.args[2], call.args[3]) for call in verify.call_args_list]
            expected = [
                (f"{phase}-{surface}{variant}.apk", surface, 35)
                for phase in device.PHASES
                for surface in expected_surfaces(phase)
                for variant in ("Debug", "Release")
            ]
            self.assertEqual(verified, expected)

    @patch("device.prepare_device")
    @patch("device.verify")
    def test_check_bundle_rejects_digest_mismatch(self, verify, prepare_device):
        with tempfile.TemporaryDirectory() as scratch:
            bundle = Path(scratch)
            self._write_bundle(bundle)
            (bundle / "binary-3.1.0-bridgeRelease.apk").write_bytes(b"tampered")
            with self.assertRaisesRegex(ValueError, "Unexpected digest"):
                device.check_bundle(bundle, "emulator-5554", 35)
            prepare_device.assert_called_once_with("emulator-5554", 35)
            self.assertEqual(verify.call_count, 25)

    @patch("device.prepare_device")
    @patch("device.verify")
    def test_check_bundle_rejects_missing_unexpected_or_non_dict_phases(self, verify, prepare_device):
        for label, payload in (
            ("missing", {phase: {} for phase in device.PHASES[:-1]}),
            ("unexpected", {**{phase: {} for phase in device.PHASES}, "extra": {}}),
            ("legacy", {"control": {}, "binary": {}, "source": {}}),
            ("non_dict", list(device.PHASES)),
        ):
            with self.subTest(label=label):
                prepare_device.reset_mock()
                verify.reset_mock()
                with tempfile.TemporaryDirectory() as scratch:
                    bundle = Path(scratch)
                    (bundle / "results.json").write_text(json.dumps(payload), encoding="utf-8")
                    with self.assertRaisesRegex(ValueError, "Unexpected phases"):
                        device.check_bundle(bundle, "emulator-5554", 35)
                    prepare_device.assert_not_called()
                    verify.assert_not_called()

    @patch("device.shutil.which", return_value="adb")
    @patch("device.subprocess.run")
    def test_prepare_device_uses_keycode_menu_below_api_26_and_dismiss_keyguard_from_api_26(
        self, run, which
    ):
        for sdk in (21, 23):
            run.reset_mock()
            run.return_value = device.subprocess.CompletedProcess([], 0, "")
            with patch("sys.stdout", io.StringIO()):
                device.prepare_device("emulator-5554", sdk)
            commands = [call.args[0] for call in run.call_args_list]
            self.assertEqual(
                commands,
                [
                    ["adb", "-s", "emulator-5554", "shell", "input", "keyevent", "KEYCODE_WAKEUP"],
                    ["adb", "-s", "emulator-5554", "shell", "input", "keyevent", "KEYCODE_MENU"],
                    ["adb", "-s", "emulator-5554", "shell", "svc", "power", "stayon", "true"],
                ],
            )
        for sdk in (26, 35, 37):
            run.reset_mock()
            run.return_value = device.subprocess.CompletedProcess([], 0, "")
            with patch("sys.stdout", io.StringIO()):
                device.prepare_device("emulator-5554", sdk)
            commands = [call.args[0] for call in run.call_args_list]
            self.assertEqual(
                commands,
                [
                    ["adb", "-s", "emulator-5554", "shell", "input", "keyevent", "KEYCODE_WAKEUP"],
                    ["adb", "-s", "emulator-5554", "shell", "wm", "dismiss-keyguard"],
                    ["adb", "-s", "emulator-5554", "shell", "svc", "power", "stayon", "true"],
                ],
            )

    @patch("device.shutil.which", return_value="adb")
    @patch("device.subprocess.run")
    def test_prepare_device_ignores_non_zero_exit_and_logs(self, run, which):
        run.side_effect = [
            device.subprocess.CompletedProcess([], 0, ""),
            device.subprocess.CompletedProcess([], 0, ""),
            device.subprocess.CompletedProcess([], 1, "stayon unsupported"),
        ]
        captured = io.StringIO()
        with patch("sys.stdout", captured):
            device.prepare_device("emulator-5554", 23)
        self.assertIn("Ignored non-zero exit (1)", captured.getvalue())
        self.assertIn("stayon unsupported", captured.getvalue())

    def test_parse_megabytes_handles_all_units_and_invalid_values(self):
        self.assertEqual(device._parse_megabytes("4096"), 4096)
        self.assertEqual(device._parse_megabytes("4096M"), 4096)
        self.assertEqual(device._parse_megabytes("512m"), 512)
        self.assertEqual(device._parse_megabytes("512MB"), 512)
        self.assertEqual(device._parse_megabytes("2G"), 2048)
        self.assertEqual(device._parse_megabytes("2GB"), 2048)
        self.assertEqual(device._parse_megabytes("2097152K"), 2048)
        self.assertEqual(device._parse_megabytes("512KB"), 0)
        self.assertEqual(device._parse_megabytes("4096B"), 0)
        self.assertEqual(device._parse_megabytes("4194304b"), 4)
        self.assertIsNone(device._parse_megabytes(""))
        self.assertIsNone(device._parse_megabytes("invalid"))
        self.assertIsNone(device._parse_megabytes("-512M"))
        self.assertIsNone(device._parse_megabytes("512T"))

    def test_resolve_avd_base_precedence_and_explicit_paths(self):
        with patch.dict(
            os.environ,
            {
                "ANDROID_AVD_HOME": "/custom/avds",
                "ANDROID_EMULATOR_HOME": "/emu/home",
                "ANDROID_USER_HOME": "/user/home",
                "ANDROID_SDK_HOME": "/sdk/home",
            },
            clear=True,
        ):
            self.assertEqual(device.resolve_avd_base("test"), Path("/custom/avds/test"))
            self.assertEqual(device.resolve_avd_base("/explicit/path/test"), Path("/explicit/path/test"))
        with patch.dict(
            os.environ,
            {
                "ANDROID_AVD_HOME": "  ",
                "ANDROID_EMULATOR_HOME": "/emu/home",
                "ANDROID_USER_HOME": "/user/home",
                "ANDROID_SDK_HOME": "/sdk/home",
            },
            clear=True,
        ):
            self.assertEqual(device.resolve_avd_base("test"), Path("/emu/home/avd/test"))
        with patch.dict(
            os.environ,
            {
                "ANDROID_USER_HOME": "/user/home",
                "ANDROID_SDK_HOME": "/sdk/home",
            },
            clear=True,
        ):
            self.assertEqual(device.resolve_avd_base("test"), Path("/user/home/avd/test"))
        with patch.dict(
            os.environ,
            {"ANDROID_AVD_HOME": "  ", "ANDROID_SDK_HOME": "/sdk/home"},
            clear=True,
        ):
            self.assertEqual(device.resolve_avd_base("test"), Path("/sdk/home/.android/avd/test"))
        with patch.dict(os.environ, {}, clear=True):
            self.assertEqual(device.resolve_avd_base("test"), Path.home() / ".android" / "avd" / "test")
        for blank in ("", "   "):
            with self.assertRaises(ValueError):
                device.resolve_avd_base(blank)

    def test_prepare_avd_repairs_broken_target_and_enforces_ram_and_heap_floors(self):
        with tempfile.TemporaryDirectory() as scratch:
            avd_home = Path(scratch)
            ini_path = avd_home / "test.ini"
            avd_dir = avd_home / "test.avd"
            avd_dir.mkdir()
            config_path = avd_dir / "config.ini"
            ini_path.write_text(
                f"avd.ini.encoding = UTF-8\npath = {avd_dir}\ntarget = android-0\n",
                encoding="utf-8",
            )
            config_path.write_text(
                "# emulator config\n"
                "abi.type = x86_64\n"
                "hw.ramSize = 2G\n"
                "hw.ramSize = 1536M\n"
                "vm.heapSize = 32M\n"
                "target = android-0\n"
                "hw.lcd.width = 1080\n"
                "image.sysdir.1 = system-images/android-37.0/google_apis/x86_64/\n",
                encoding="utf-8",
            )
            captured = io.StringIO()
            with patch.dict(os.environ, {"ANDROID_AVD_HOME": str(avd_home)}, clear=False):
                with patch("sys.stdout", captured):
                    device.main(
                        [
                            "--prepare-avd",
                            "test",
                            "--image",
                            "37.0",
                            "--min-ram-mb",
                            "4096",
                            "--min-heap-mb",
                            "576",
                        ]
                    )
            ini_text = ini_path.read_text(encoding="utf-8")
            config_lines = config_path.read_text(encoding="utf-8").splitlines()
            self.assertIn("target=android-37.0\n", ini_text)
            self.assertNotIn("android-0", ini_text)
            self.assertEqual(device._ini_values(config_lines, "hw.ramSize"), ["4096"])
            self.assertEqual(device._ini_values(config_lines, "vm.heapSize"), ["576"])
            self.assertEqual(device._ini_values(config_lines, "target"), ["android-37.0"])
            self.assertIn("hw.lcd.width=1080", captured.getvalue())
            self.assertIn("Prepared AVD", captured.getvalue())

    def test_prepare_avd_preserves_valid_short_target_deduplicates_and_does_not_insert_config_target(
        self,
    ):
        with tempfile.TemporaryDirectory() as scratch:
            avd_home = Path(scratch)
            avd_base = avd_home / "test"
            ini_path = avd_home / "test.ini"
            avd_dir = avd_home / "test.avd"
            avd_dir.mkdir()
            config_path = avd_dir / "config.ini"
            ini_path.write_text(
                f"path={avd_dir}\ntarget = android-37\n",
                encoding="utf-8",
            )
            config_path.write_text(
                "hw.ramSize = 2G\n"
                "hw.ramSize = 8G\n"
                "vm.heapSize = 256M\n"
                "vm.heapSize = 1024M\n",
                encoding="utf-8",
            )
            with patch("sys.stdout", io.StringIO()):
                device.prepare_avd(avd_base, "37.0", min_ram_mb=4096, min_heap_mb=576)
            # Valid android-37 preserved verbatim for 37.0 image.
            self.assertEqual(
                ini_path.read_text(encoding="utf-8"),
                f"path={avd_dir}\ntarget = android-37\n",
            )
            config_lines = config_path.read_text(encoding="utf-8").splitlines()
            # config.ini without target= must not gain one; duplicate keys deduplicated keeping last valid value.
            self.assertEqual(device._ini_values(config_lines, "target"), [])
            self.assertEqual(device._ini_values(config_lines, "hw.ramSize"), ["8G"])
            self.assertEqual(device._ini_values(config_lines, "vm.heapSize"), ["1024M"])

    def test_prepare_avd_deduplicates_valid_targets_and_replaces_byte_ram_below_floor(self):
        with tempfile.TemporaryDirectory() as scratch:
            avd_home = Path(scratch)
            avd_base = avd_home / "test"
            ini_path = avd_home / "test.ini"
            avd_dir = avd_home / "test.avd"
            avd_dir.mkdir()
            config_path = avd_dir / "config.ini"
            ini_path.write_text(
                f"path={avd_dir}\ntarget=android-0\ntarget = android-37\n",
                encoding="utf-8",
            )
            config_path.write_text(
                "target=android-0\n"
                "target = android-37\n"
                "hw.ramSize=4096B\n"
                "vm.heapSize=4096B\n",
                encoding="utf-8",
            )
            with patch("sys.stdout", io.StringIO()):
                device.prepare_avd(avd_base, "37.0", min_ram_mb=4096, min_heap_mb=576)
            self.assertEqual(
                device._ini_values(ini_path.read_text(encoding="utf-8").splitlines(), "target"),
                ["android-37"],
            )
            config_lines = config_path.read_text(encoding="utf-8").splitlines()
            self.assertEqual(device._ini_values(config_lines, "target"), ["android-37"])
            self.assertEqual(device._ini_values(config_lines, "hw.ramSize"), ["4096"])
            self.assertEqual(device._ini_values(config_lines, "vm.heapSize"), ["576"])

    def test_prepare_avd_leaves_config_untouched_when_floors_are_zero_and_adds_missing_ini_target(
        self,
    ):
        with tempfile.TemporaryDirectory() as scratch:
            avd_home = Path(scratch)
            avd_base = avd_home / "test"
            ini_path = avd_home / "test.ini"
            avd_dir = avd_home / "test.avd"
            avd_dir.mkdir()
            config_path = avd_dir / "config.ini"
            ini_path.write_text(f"path={avd_dir}\n", encoding="utf-8")
            original_config = "hw.ramSize = 1024M\nvm.heapSize = 256M\n"
            config_path.write_text(original_config, encoding="utf-8")
            with patch("sys.stdout", io.StringIO()):
                device.prepare_avd(avd_base, "21", min_ram_mb=0, min_heap_mb=0)
            self.assertEqual(
                device._ini_values(ini_path.read_text(encoding="utf-8").splitlines(), "target"),
                ["android-21"],
            )
            self.assertEqual(config_path.read_text(encoding="utf-8"), original_config)

    def test_prepare_avd_rejects_missing_files_and_invalid_arguments(self):
        with tempfile.TemporaryDirectory() as scratch:
            avd_home = Path(scratch)
            avd_base = avd_home / "test"
            with self.assertRaises(FileNotFoundError):
                device.prepare_avd(avd_base, "37.0")
            (avd_home / "test.ini").write_text("target=android-37.0\n", encoding="utf-8")
            with self.assertRaises(FileNotFoundError):
                device.prepare_avd(avd_base, "37.0")
            for bad_image in ("", "37.0-bad", "abc", "37..0"):
                with self.assertRaises(ValueError):
                    device.prepare_avd(avd_base, bad_image)
            with self.assertRaises(ValueError):
                device.prepare_avd(avd_base, "37.0", min_ram_mb=-1)
            with self.assertRaises(ValueError):
                device.prepare_avd(avd_base, "37.0", min_heap_mb=-1)

    def test_device_cli_parser_errors(self):
        for argv in (
            ["--prepare-avd", "", "--image", "37.0"],
            ["--prepare-avd", "   ", "--image", "37.0"],
            ["--prepare-avd", "test"],
            ["--prepare-avd", "test", "--image", "bad-image"],
            ["--prepare-avd", "test", "--image", "37.0", "--min-ram-mb", "-1"],
            ["--prepare-avd", "test", "--image", "37.0", "--min-heap-mb", "-1"],
            [],
            ["bundle-dir"],
            ["bundle-dir", "--serial", "emulator-5554"],
        ):
            with patch("sys.stderr", io.StringIO()):
                with self.assertRaises(SystemExit) as ctx:
                    device.main(argv)
            self.assertEqual(ctx.exception.code, 2)


class ShardedUpgradeTest(unittest.TestCase):
    @staticmethod
    def _create_staged_dir(root, version=None):
        if version is None:
            version = check.rehearsal_version()
        staged_dir = root / "staged-out"
        repo = staged_dir / "repo"
        hashes = {}
        for artifact in check.ARTIFACTS:
            aar = staged_file(repo, artifact, version)
            aar.parent.mkdir(parents=True, exist_ok=True)
            aar.write_bytes(f"staged-{artifact}-{version}".encode())
            hashes[artifact] = check.digest(aar)
        (staged_dir / "staged.json").write_text(
            json.dumps({"version": version, "hashes": hashes}, indent=2, sort_keys=True) + "\n",
            encoding="utf-8",
        )
        return staged_dir, version, hashes, repo

    @staticmethod
    def _populate_part_dir(parts_root, group, version, candidate_hashes):
        part_dir = parts_root / group
        part_dir.mkdir(parents=True, exist_ok=True)
        phases = {}
        for phase in check.EXPECTED_GROUP_PHASES[group]:
            if phase.startswith("control-"):
                ver = phase.removeprefix("control-")
                versions_map = dict(check.BASELINE_BY_VERSION[ver][2])
            else:
                versions_map = dict(candidate_hashes)
            phase_entry = {
                "versions": versions_map,
                "clients": {
                    name: hashlib.sha256(f"{group}-{name}".encode()).hexdigest()
                    for name in expected_surfaces(phase)
                },
            }
            for surface in expected_surfaces(phase):
                for variant in check.TYPES:
                    key = surface + variant
                    apk = part_dir / f"{phase}-{key}.apk"
                    apk.write_bytes(f"apk-{phase}-{key}".encode())
                    phase_entry[key] = {
                        "bytes": apk.stat().st_size,
                        "device_apis": [],
                        "sha256": check.digest(apk),
                    }
            phases[phase] = phase_entry
        payload = {
            "group": group,
            "candidate": {"version": version, "hashes": dict(candidate_hashes)},
            "phases": phases,
        }
        (part_dir / "part.json").write_text(
            json.dumps(payload, indent=2, sort_keys=True) + "\n", encoding="utf-8"
        )
        return part_dir, payload

    def test_gradle_uses_four_workers_without_daemon_or_configuration_cache(self):
        with patch("check._run_gradle_once", return_value=(0, "ok")) as run_once:
            check.gradle(Path("."), True, ":library:assembleRelease")
        cmd = run_once.call_args.args[0]
        self.assertIn("--no-daemon", cmd)
        self.assertIn("--max-workers=4", cmd)
        self.assertIn("--console=plain", cmd)
        self.assertIn("--no-configuration-cache", cmd)
        self.assertIn("--offline", cmd)

    def test_upgrade_uses_the_release_candidate_and_checks_the_release_tag(self):
        self.assertEqual("3.2.0", check.candidate_version("3.2.0-local"))
        self.assertEqual("3.2.0", check.candidate_version("3.2.0-local", "3.2.0"))
        for invalid in ("3.2.0", "3x2x0-local", "3.2.0-local-local", "../3.2.0-local",
                        "3.2.0-local\n", "3.1.0-local", "2.4.0-local", "0.0.0-local", None):
            with self.subTest(invalid=invalid), self.assertRaises(ValueError):
                check.candidate_version(invalid)
        for tag in ("3.1.0", "3.2.1", "v3.2.0", ""):
            with self.subTest(tag=tag), self.assertRaises(ValueError):
                check.candidate_version("3.2.0-local", tag)

    def test_stage_only_and_load_staged_round_trip_and_reject_tampering(self):
        with tempfile.TemporaryDirectory() as scratch:
            root = Path(scratch)
            output = root / "staged-bundle"

            def fake_gradle(directory, offline, *args):
                repo_arg = next(a for a in args if a.startswith("-Dmaven.repo.local="))
                ver_arg = next(a for a in args if a.startswith("-PVERSION_NAME="))
                repo = Path(repo_arg.split("=", 1)[1])
                version = ver_arg.split("=", 1)[1]
                for artifact in check.ARTIFACTS:
                    aar = staged_file(repo, artifact, version)
                    aar.parent.mkdir(parents=True, exist_ok=True)
                    aar.write_bytes(f"built-{artifact}".encode())

            with patch("check.gradle", side_effect=fake_gradle), patch("sys.stdout", io.StringIO()):
                check.main(["--stage-only", "--offline", "--output", str(output)])

            version, hashes, repo = check.load_staged(output)
            self.assertEqual(check.rehearsal_version(), version)
            self.assertEqual(repo, (output / "repo").resolve())
            self.assertEqual(set(hashes), set(check.ARTIFACTS))

            self.assertEqual(set(hashes), {"parchment", "parchment-recyclerview", "parchment-adpf", "parchment-layout-compiler"})
            compiler = staged_file(repo, "parchment-layout-compiler", version)
            original_jar = compiler.read_bytes()
            compiler.write_bytes(b"tampered")
            with self.assertRaisesRegex(ValueError, "Staged JAR digest mismatch"):
                check.load_staged(output)
            compiler.write_bytes(original_jar)
            # Tampering with a staged AAR fails closed on re-hash.
            target_aar = staged_file(repo, "parchment", version)
            original_bytes = target_aar.read_bytes()
            target_aar.write_bytes(b"tampered")
            with self.assertRaisesRegex(ValueError, "Staged AAR digest mismatch"):
                check.load_staged(output)
            target_aar.write_bytes(original_bytes)

            # Removing a staged AAR fails closed.
            target_aar.unlink()
            with self.assertRaisesRegex(ValueError, "Missing staged AAR"):
                check.load_staged(output)
            target_aar.write_bytes(original_bytes)

            # Malformed staged.json fails closed.
            manifest_path = output / "staged.json"
            original_manifest = manifest_path.read_text(encoding="utf-8")
            for bad_payload, pattern in (
                ({"version": "../escape", "hashes": hashes}, "Invalid staged version"),
                ({"version": version, "hashes": {"parchment": hashes["parchment"]}}, "Unexpected staged artifacts"),
                ({"version": version, "hashes": {**hashes, "parchment": "not-hex"}}, "Invalid SHA-256"),
                ({"version": version, "hashes": hashes, "extra": 1}, "Malformed staged manifest"),
            ):
                with self.subTest(pattern=pattern):
                    manifest_path.write_text(json.dumps(bad_payload), encoding="utf-8")
                    with self.assertRaisesRegex(ValueError, pattern):
                        check.load_staged(output)
            manifest_path.write_text(original_manifest, encoding="utf-8")

    @patch("check.verify_compiler_swap")
    def test_sharded_groups_then_merge_parts_matches_device_bundle_schema(self, swap):
        with tempfile.TemporaryDirectory() as scratch:
            root = Path(scratch)
            staged_dir, version, hashes, _ = self._create_staged_dir(root)
            parts_dir = root / "parts"

            def fake_compile(work, library, offline, api_level="2.4.0"):
                phase = "source" if api_level == "candidate" else f"control-{api_level}"
                return {name: Path(f"/tmp/{work.name}-{name}.aar") for name in expected_surfaces(phase)}

            def fake_run_apps(work, library, clients, args):
                phase_entry = {
                    "versions": dict(library[1]),
                    "clients": {
                        name: hashlib.sha256(str(path).encode()).hexdigest() for name, path in clients.items()
                    },
                }
                for surface in expected_surfaces(work.name):
                    for variant in check.TYPES:
                        key = surface + variant
                        apk_bytes = f"{work.name}-{key}".encode()
                        apk_path = args.output / f"{work.name}-{key}.apk"
                        apk_path.write_bytes(apk_bytes)
                        phase_entry[key] = {
                            "bytes": len(apk_bytes),
                            "device_apis": [],
                            "sha256": check.digest(apk_path),
                        }
                return phase_entry

            for group in check.GROUPS:
                part_out = parts_dir / group
                with (
                    patch("check.HERE", root),
                    patch("check.compile_clients", side_effect=fake_compile) as mock_compile,
                    patch("check.run_apps", side_effect=fake_run_apps) as mock_run_apps,
                    patch("check.verify_nullability") as mock_nullability,
                    patch("sys.stdout", io.StringIO()),
                ):
                    check.main(
                        [
                            "--offline",
                            "--staged-repo",
                            str(staged_dir),
                            "--group",
                            group,
                            "--output",
                            str(part_out),
                        ]
                    )
                mock_compile.assert_called_once()
                self.assertEqual(mock_run_apps.call_count, len(check.EXPECTED_GROUP_PHASES[group]))
                if group == "source":
                    mock_nullability.assert_called_once()
                else:
                    mock_nullability.assert_not_called()

            merged_dir = root / "merged-bundle"
            with patch("sys.stdout", io.StringIO()):
                check.main(["--merge-parts", str(parts_dir), "--output", str(merged_dir)])

            manifest = json.loads((merged_dir / "results.json").read_text(encoding="utf-8"))
            self.assertEqual(tuple(manifest.keys()), tuple(sorted(check.PHASES)))
            with patch("device.prepare_device") as prep, patch("device.verify") as verify:
                device.check_bundle(merged_dir, "emulator-5554", 35)
            prep.assert_called_once_with("emulator-5554", 35)
            self.assertEqual(verify.call_count, 34)

    def test_merge_rejects_matching_parts_for_a_stale_candidate(self):
        hashes = {name: "1" * 64 for name in check.ARTIFACTS}
        with tempfile.TemporaryDirectory() as scratch:
            root = Path(scratch)
            parts = root / "parts"
            for group in check.GROUPS:
                self._populate_part_dir(parts, group, "3.1.0", hashes)
            out = root / "out"
            out.mkdir()
            with self.assertRaisesRegex(ValueError, "Unexpected candidate version"):
                check.merge_parts(parts, out)
            self.assertEqual([], list(out.iterdir()))

    def test_merge_rejects_rebuilt_adpf_without_its_client_digest(self):
        hashes = {name: "1" * 64 for name in check.ARTIFACTS}
        with tempfile.TemporaryDirectory() as scratch:
            root = Path(scratch)
            parts = root / "parts"
            for group in check.GROUPS:
                self._populate_part_dir(parts, group, check.rehearsal_version(), hashes)
            path = parts / "source/part.json"
            data = json.loads(path.read_text(encoding="utf-8"))
            clients = data["phases"]["source"]["clients"]
            for malformed in (None, {}, {**clients, "adpf": "malformed"}, {"core": clients["core"], "bridge": clients["bridge"]}):
                with self.subTest(value=malformed):
                    data["phases"]["source"]["clients"] = malformed
                    path.write_text(json.dumps(data), encoding="utf-8")
                    out = root / "out"
                    out.mkdir(exist_ok=True)
                    with self.assertRaisesRegex(ValueError, "Unexpected clients"):
                        check.merge_parts(parts, out)

    def test_merge_parts_rejects_missing_extra_mismatched_and_tampered_parts(self):
        cand_hashes = {
            "parchment": "a" * 64,
            "parchment-recyclerview": "b" * 64,
            "parchment-adpf": "c" * 64,
            "parchment-layout-compiler": "d" * 64,
        }

        def make_valid_parts(root):
            parts = root / "parts"
            for group in check.GROUPS:
                self._populate_part_dir(parts, group, check.rehearsal_version(), cand_hashes)
            return parts

        # 1. Missing group directory
        with tempfile.TemporaryDirectory() as scratch:
            root = Path(scratch)
            parts = make_valid_parts(root)
            for child in (parts / "3.1.0").iterdir():
                child.unlink()
            (parts / "3.1.0").rmdir()
            out = root / "out"
            out.mkdir()
            with self.assertRaisesRegex(ValueError, "Unexpected or missing group"):
                check.merge_parts(parts, out)

        # 2. Stray file at parts root
        with tempfile.TemporaryDirectory() as scratch:
            root = Path(scratch)
            parts = make_valid_parts(root)
            (parts / "stray.json").write_text("{}", encoding="utf-8")
            out = root / "out"
            out.mkdir()
            with self.assertRaisesRegex(ValueError, "Unexpected or missing group"):
                check.merge_parts(parts, out)

        # 3. Candidate digest mismatch across parts
        with tempfile.TemporaryDirectory() as scratch:
            root = Path(scratch)
            parts = make_valid_parts(root)
            self._populate_part_dir(
                parts,
                "source",
                check.rehearsal_version(),
                {**cand_hashes, "parchment-layout-compiler": "a" * 64},
            )
            out = root / "out"
            out.mkdir()
            with self.assertRaisesRegex(ValueError, "Candidate mismatch"):
                check.merge_parts(parts, out)

        # 4. Stray APK inside a part directory
        with tempfile.TemporaryDirectory() as scratch:
            root = Path(scratch)
            parts = make_valid_parts(root)
            (parts / "2.4.0/stray.apk").write_bytes(b"stray")
            out = root / "out"
            out.mkdir()
            with self.assertRaisesRegex(ValueError, "Unexpected or missing files"):
                check.merge_parts(parts, out)

        # 5. Tampered APK bytes fail SHA-256 verification
        with tempfile.TemporaryDirectory() as scratch:
            root = Path(scratch)
            parts = make_valid_parts(root)
            (parts / "3.0.0/binary-3.0.0-bridgeRelease.apk").write_bytes(b"corrupted")
            out = root / "out"
            out.mkdir()
            with self.assertRaisesRegex(ValueError, "APK digest mismatch"):
                check.merge_parts(parts, out)

        # 6. Wrong baseline digest in control phase
        with tempfile.TemporaryDirectory() as scratch:
            root = Path(scratch)
            parts = make_valid_parts(root)
            part_path = parts / "2.4.0/part.json"
            data = json.loads(part_path.read_text(encoding="utf-8"))
            data["phases"]["control-2.4.0"]["versions"]["parchment"] = "f" * 64
            part_path.write_text(json.dumps(data), encoding="utf-8")
            out = root / "out"
            out.mkdir()
            with self.assertRaisesRegex(ValueError, "Unexpected artifact digests"):
                check.merge_parts(parts, out)

        # 7. Binary client changed from control client
        with tempfile.TemporaryDirectory() as scratch:
            root = Path(scratch)
            parts = make_valid_parts(root)
            part_path = parts / "3.1.0/part.json"
            data = json.loads(part_path.read_text(encoding="utf-8"))
            data["phases"]["binary-3.1.0"]["clients"]["core"] = "f" * 64
            part_path.write_text(json.dumps(data), encoding="utf-8")
            out = root / "out"
            out.mkdir()
            with self.assertRaisesRegex(ValueError, "client changed during the runtime swap"):
                check.merge_parts(parts, out)

        # 8. Group label mismatch inside part.json
        with tempfile.TemporaryDirectory() as scratch:
            root = Path(scratch)
            parts = make_valid_parts(root)
            part_path = parts / "source/part.json"
            data = json.loads(part_path.read_text(encoding="utf-8"))
            data["group"] = "3.1.0"
            part_path.write_text(json.dumps(data), encoding="utf-8")
            out = root / "out"
            out.mkdir()
            with self.assertRaisesRegex(ValueError, "Mismatched group"):
                check.merge_parts(parts, out)

    def test_cli_rejects_invalid_sharded_flag_combinations(self):
        invalid_invocations = (
            ["--stage-only"],
            ["--stage-only", "--output", "/tmp/x", "--serial", "emulator-5554"],
            ["--group", "2.4.0"],
            ["--staged-repo", "/tmp/staged"],
            ["--merge-parts", "/tmp/parts"],
            ["--merge-parts", "/tmp/parts", "--output", "/tmp/out", "--offline"],
            ["--merge-parts", "/tmp/parts", "--output", "/tmp/out", "--serial", "emulator-5554"],
            ["--stage-only", "--merge-parts", "/tmp/parts", "--output", "/tmp/out"],
            ["--stage-only", "--staged-repo", "/tmp/s", "--group", "source", "--output", "/tmp/out"],
            ["--staged-repo", "/tmp/s", "--group", "source", "--merge-parts", "/tmp/p", "--output", "/tmp/out"],
        )
        for argv in invalid_invocations:
            with self.subTest(argv=argv), patch("sys.stderr", io.StringIO()):
                with self.assertRaises(SystemExit) as ctx:
                    check.main(argv)
                self.assertEqual(ctx.exception.code, 2)

    def test_upgrade_workflow_enforces_stage_once_four_way_clients_and_verified_merge(self):
        upgrade_yml = (check.ROOT / ".github/workflows/upgrade.yml").read_text(encoding="utf-8")
        for snippet in (
            "workflow_call:",
            '"adpf/**"', '"layout-compiler/**"', '"compose/**"', '"compose-native/**"',
            '"benchmark/src/**"', '"benchmark/build.gradle.kts"', '"benchmark/gradle.lockfile"',
            '"coroutines/**"', '"bom/**"', '"examples/compose/**"', '"build-logic/**"',
            "  stage:\n",
            "python3 -B -m unittest discover -s checks/upgrade -p '*_test.py'",
            "python3 -Bu checks/upgrade/check.py --stage-only --output build/upgrade-staged",
            "name: consumer-upgrade-staged",
            "  clients:\n",
            "needs: stage",
            'group: ["2.4.0", "3.0.0", "3.1.0", "source"]',
            "python3 -Bu checks/upgrade/check.py --staged-repo build/upgrade-staged --group ${{ matrix.group }} --output build/upgrade-apks-${{ matrix.group }}",
            "name: consumer-upgrade-apks-${{ matrix.group }}",
            "  installed:\n",
            "needs: [clients, coexist]",
            '"checks/consumers/**"', '"scripts/parchment_verify/**"', '"scripts/verify_bom_consumer.py"',
            "  coexist:\n",
            "python3 -Bu checks/upgrade/coexist.py --staged-repo build/upgrade-staged --output build/upgrade-coexist",
            "name: consumer-upgrade-coexist",
            "if: matrix.sdk >= 24",
            'if [ "${{ matrix.sdk }}" -ge 24 ]; then python3 -B checks/upgrade/coexist.py --bundle build/upgrade-coexist --serial emulator-5554 --api ${{ matrix.sdk }}; fi',
            "name: consumer-upgrade-apks-2.4.0",
            "name: consumer-upgrade-apks-3.0.0",
            "name: consumer-upgrade-apks-3.1.0",
            "name: consumer-upgrade-apks-source",
            "python3 -Bu checks/upgrade/check.py --merge-parts build/upgrade-apks-parts --output build/upgrade-apks",
            'ANDROID_EMULATOR_WAIT_TIME_BEFORE_KILL: "5"',
        ):
            with self.subTest(snippet=snippet):
                self.assertIn(snippet, upgrade_yml)

    def test_load_staged_rejects_validly_hashed_artifacts_for_other_candidates(self):
        major, minor, patch_number = check.rehearsal_version().split(".")
        future = f"{major}.{minor}.{int(patch_number) + 1}"
        for candidate in ("0.0.0-upgrade", "3.1.0", future):
            with self.subTest(candidate=candidate), tempfile.TemporaryDirectory() as scratch:
                stage, _, _, _ = self._create_staged_dir(Path(scratch), candidate)
                with self.assertRaisesRegex(ValueError, "Unexpected staged candidate"):
                    check.load_staged(stage)

    def test_load_staged_resolves_relative_staged_dir_for_file_uri_usage(self):
        with tempfile.TemporaryDirectory() as scratch:
            root = Path(scratch)
            staged = root / "build/upgrade-staged"
            repo = staged / "repo"
            hashes = {}
            for artifact in check.ARTIFACTS:
                aar = staged_file(repo, artifact, check.rehearsal_version())
                aar.parent.mkdir(parents=True, exist_ok=True)
                aar.write_bytes(f"bytes-{artifact}".encode())
                hashes[artifact] = check.digest(aar)
            (staged / "staged.json").write_text(
                json.dumps({"version": check.rehearsal_version(), "hashes": hashes}),
                encoding="utf-8",
            )
            previous_cwd = Path.cwd()
            try:
                os.chdir(root)
                version, verified, resolved_repo = check.load_staged(Path("build/upgrade-staged"))
            finally:
                os.chdir(previous_cwd)
            self.assertEqual(check.rehearsal_version(), version)
            self.assertEqual(verified, hashes)
            self.assertTrue(resolved_repo.is_absolute())
            self.assertTrue(resolved_repo.as_uri().startswith("file://"))
