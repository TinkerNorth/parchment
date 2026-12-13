"""Check the upgrade gate independently of Gradle, network and device availability."""

import argparse
import gc
import io
import json
from pathlib import Path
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
        self.library = ("trial", {key: hashes[key] for key in check.PUBLISHED}, folder)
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
        check.verify_inputs(self.records, self.library, self.clients)

    def test_complete_graph_without_frozen_clients(self):
        check.verify_inputs(self.client_only_records, self.library, clients=None)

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
            with patch("check.project", return_value=build):
                clients = check.compile_clients(
                    Path(scratch), ("2.4.0", check.PUBLISHED, None), True
                )
            self.assertEqual(set(clients), set(check.SURFACES))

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
                    check.compile_clients(Path(scratch), ("2.4.0", check.PUBLISHED, None), True)

    def _prepare_app_build(
        self, root, *, xml_attrs=None, testcase_count=check.EXPECTED_HOST_TESTS, mapping_text="a -> b\n"
    ):
        xml_attrs = xml_attrs or {"skipped": "0", "errors": "0", "failures": "0"}
        build = root / "build"
        clients = {}
        for surface in check.SURFACES:
            client_aar = root / f"{surface}.aar"
            client_aar.write_bytes(surface.encode("utf-8"))
            clients[surface] = client_aar
            task = f"test{surface.capitalize()}DebugUnitTest"
            xml_path = build / "test-results" / task / "TEST-test.parchment.runner.UpgradeTest.xml"
            xml_path.parent.mkdir(parents=True, exist_ok=True)
            cases = "".join(f'<testcase name="t{i}"/>' for i in range(testcase_count))
            xml = (
                f'<testsuite tests="{testcase_count}" '
                f'skipped="{xml_attrs["skipped"]}" '
                f'errors="{xml_attrs["errors"]}" '
                f'failures="{xml_attrs["failures"]}">{cases}</testsuite>'
            )
            xml_path.write_text(xml, encoding="utf-8")
            for variant in check.TYPES:
                apk = build / "outputs/apk" / surface / variant.lower() / f"app-{surface}-{variant.lower()}.apk"
                apk.parent.mkdir(parents=True, exist_ok=True)
                apk.write_bytes(f"{surface}-{variant}".encode("utf-8"))
                if variant == "Release":
                    mapping = build / "outputs/mapping" / f"{surface}{variant}" / "mapping.txt"
                    mapping.parent.mkdir(parents=True, exist_ok=True)
                    mapping.write_text(mapping_text, encoding="utf-8")
        return build, clients

    def test_run_apps_rejects_empty_mapping(self):
        with tempfile.TemporaryDirectory() as scratch:
            root = Path(scratch)
            build, clients = self._prepare_app_build(root, mapping_text="")
            args = argparse.Namespace(offline=True, output=None, serial=[])
            with patch("check.project", return_value=build):
                with self.assertRaisesRegex(ValueError, "Missing R8 mapping"):
                    check.run_apps(root / "control", ("2.4.0", check.PUBLISHED, None), clients, args)

    def test_run_apps_rejects_failed_xml_test_case(self):
        with tempfile.TemporaryDirectory() as scratch:
            root = Path(scratch)
            build, clients = self._prepare_app_build(
                root, xml_attrs={"skipped": "0", "errors": "0", "failures": "1"}
            )
            args = argparse.Namespace(offline=True, output=None, serial=[])
            with patch("check.project", return_value=build):
                with self.assertRaisesRegex(ValueError, "Incomplete API 24, 35, 37 suite"):
                    check.run_apps(root / "control", ("2.4.0", check.PUBLISHED, None), clients, args)

    def test_run_apps_rejects_incomplete_testcase_count(self):
        with tempfile.TemporaryDirectory() as scratch:
            root = Path(scratch)
            build, clients = self._prepare_app_build(root, testcase_count=check.EXPECTED_HOST_TESTS - 1)
            args = argparse.Namespace(offline=True, output=None, serial=[])
            with patch("check.project", return_value=build):
                with self.assertRaisesRegex(ValueError, "Incomplete API 24, 35, 37 suite"):
                    check.run_apps(root / "control", ("2.4.0", check.PUBLISHED, None), clients, args)

    def test_run_apps_rejects_skipped_xml_test_case(self):
        with tempfile.TemporaryDirectory() as scratch:
            root = Path(scratch)
            build, clients = self._prepare_app_build(
                root, xml_attrs={"skipped": "1", "errors": "0", "failures": "0"}
            )
            args = argparse.Namespace(offline=True, output=None, serial=[])
            with patch("check.project", return_value=build):
                with self.assertRaisesRegex(ValueError, "Incomplete API 24, 35, 37 suite"):
                    check.run_apps(root / "control", ("2.4.0", check.PUBLISHED, None), clients, args)


class MavenRetryTest(unittest.TestCase):
    CENTRAL_429 = (
        "* What went wrong:\n"
        "Could not resolve all files for configuration ':client:coreReleaseCompileClasspath'.\n"
        "> Could not GET 'https://repo.maven.apache.org/maven2/mobi/parchment/parchment/2.4.0/parchment-2.4.0.pom'. "
        "Received status code 429 from server: Too Many Requests\n"
        "* Try:\n"
        "> Run with --stacktrace option.\n"
    )

    def test_detects_single_maven_central_429(self):
        self.assertTrue(check.is_maven_central_rate_limit(self.CENTRAL_429))

    def test_ignores_non_central_or_multiple_failures(self):
        other_host = self.CENTRAL_429.replace("repo.maven.apache.org/maven2/", "dl.google.com/dl/android/maven2/")
        self.assertFalse(check.is_maven_central_rate_limit(other_host))
        self.assertFalse(check.is_maven_central_rate_limit(self.CENTRAL_429 + "\n" + self.CENTRAL_429))
        self.assertFalse(check.is_maven_central_rate_limit("* What went wrong:\nCompilation failed\n* Try:\n"))

    @patch("check.time.sleep")
    @patch("check._run_gradle_once")
    def test_retries_central_429_until_success(self, run_once, sleep):
        run_once.side_effect = [(1, self.CENTRAL_429), (0, "BUILD SUCCESSFUL\n")]
        check.gradle(Path("."), False, ":client:assembleRelease")
        self.assertEqual(run_once.call_count, 2)
        sleep.assert_called_once_with(30)

    @patch("check.time.sleep")
    @patch("check._run_gradle_once")
    def test_stops_after_max_attempts_on_repeated_429(self, run_once, sleep):
        run_once.side_effect = [(1, self.CENTRAL_429)] * 3
        with self.assertRaises(subprocess.CalledProcessError):
            check.gradle(Path("."), False, ":client:assembleRelease")
        self.assertEqual(run_once.call_count, 3)
        self.assertEqual([call.args[0] for call in sleep.call_args_list], [30, 60])

    @patch("check.time.sleep")
    @patch("check._run_gradle_once")
    def test_does_not_retry_offline_or_compile_error(self, run_once, sleep):
        run_once.return_value = (1, "* What went wrong:\nCompilation failed\n* Try:\n")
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
    def test_uninstalls_after_failed_probe(self, run, which):
        replies = ["", "21", "Success", "INSTRUMENTATION_CODE: 0", "Success"]
        run.side_effect = [device.subprocess.CompletedProcess([], 0, line) for line in replies]
        with self.assertRaisesRegex(RuntimeError, "Probe failed"):
            device.verify("emulator-5554", Path("core.apk"), "core", 21)
        self.assertEqual(run.call_args.args[0][-2:], ["uninstall", "test.parchment.runner.core"])

    @patch("device.verify")
    def test_check_bundle_verifies_all_twelve_apks(self, verify):
        with tempfile.TemporaryDirectory() as scratch:
            bundle = Path(scratch)
            results = {}
            for phase in ("control", "binary", "source"):
                results[phase] = {}
                for surface in ("core", "bridge"):
                    for variant in ("Debug", "Release"):
                        key = surface + variant
                        apk = bundle / f"{phase}-{key}.apk"
                        apk.write_bytes(f"{phase}-{key}".encode("utf-8"))
                        results[phase][key] = {"sha256": check.digest(apk)}
            (bundle / "results.json").write_text(json.dumps(results), encoding="utf-8")
            device.check_bundle(bundle, "emulator-5554", 35)
            self.assertEqual(verify.call_count, 12)

    @patch("device.verify")
    def test_check_bundle_rejects_digest_mismatch(self, verify):
        with tempfile.TemporaryDirectory() as scratch:
            bundle = Path(scratch)
            results = {}
            for phase in ("control", "binary", "source"):
                results[phase] = {}
                for surface in ("core", "bridge"):
                    for variant in ("Debug", "Release"):
                        key = surface + variant
                        apk = bundle / f"{phase}-{key}.apk"
                        apk.write_bytes(f"{phase}-{key}".encode("utf-8"))
                        results[phase][key] = {"sha256": check.digest(apk)}
            (bundle / "results.json").write_text(json.dumps(results), encoding="utf-8")
            (bundle / "binary-bridgeRelease.apk").write_bytes(b"tampered")
            with self.assertRaisesRegex(ValueError, "Unexpected digest"):
                device.check_bundle(bundle, "emulator-5554", 35)
            self.assertEqual(verify.call_count, 7)
