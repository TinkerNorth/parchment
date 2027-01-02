# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Branch-coverage tests for verify_adpf_and_compiler_consumers and verify_r8_consumers."""

from __future__ import annotations

import io
from pathlib import Path
import struct
import tempfile
import unittest
from unittest.mock import patch
from zipfile import ZipFile

import verify_adpf_and_compiler_consumers as vac
import verify_r8_consumers as vr8


def _minimal_dex(payload: bytes = b"") -> bytes:
    body = bytearray(112 + len(payload))
    body[0:8] = b"dex\n039\x00"
    struct.pack_into("<I", body, 32, len(body))
    struct.pack_into("<I", body, 36, 112)
    struct.pack_into("<I", body, 40, 0x12345678)
    struct.pack_into("<I", body, 88, 10)
    struct.pack_into("<I", body, 96, 2)
    body[112:] = payload
    return bytes(body)


def _write_aar(path: Path, classes: dict[str, bytes], *, proguard: bytes | None = None) -> Path:
    jar_buf = io.BytesIO()
    with ZipFile(jar_buf, "w") as jar:
        for name, data in classes.items():
            jar.writestr(name, data)
    path.parent.mkdir(parents=True, exist_ok=True)
    with ZipFile(path, "w") as aar:
        aar.writestr("classes.jar", jar_buf.getvalue())
        if proguard is not None:
            aar.writestr("proguard.txt", proguard)
    return path


class AdpfCompilerAndR8BranchesTest(unittest.TestCase):
    def setUp(self) -> None:
        scratch = tempfile.TemporaryDirectory()
        self.addCleanup(scratch.cleanup)
        self.root = Path(scratch.name)

    def test_verify_adpf_and_compiler_consumers_orchestration_and_errors(self) -> None:
        # Missing marker POM and missing classes.jar / missing class in disassemble_aar_class
        with self.assertRaisesRegex(ValueError, "Missing Gradle plugin marker"):
            vac.verify_plugin_marker(self.root / "empty-repo")
        with self.assertRaisesRegex(ValueError, "Unexpected ADPF staged"):
            vac.verify_adpf_inputs([], {"parchment": self.root / "x"})

        no_classes = self.root / "noclasses.aar"
        with ZipFile(no_classes, "w") as zf:
            zf.writestr("AndroidManifest.xml", b"<m/>")
        with self.assertRaisesRegex(ValueError, "Missing classes.jar"):
            vac.verify_compiler_aar_classes(no_classes)

        aar = _write_aar(self.root / "sample.aar", {"a/B.class": b"bytes"})
        with self.assertRaisesRegex(ValueError, "Missing class"):
            vac.disassemble_aar_class(aar, "missing/C.class")
        with patch("verify_adpf_and_compiler_consumers.find_javap", return_value="javap"), patch(
            "verify_adpf_and_compiler_consumers.subprocess.check_output", return_value="disassembled"
        ):
            self.assertEqual(vac.disassemble_aar_class(aar, "a/B.class"), "disassembled")

        # Full mocked main() covering stage_artifacts, verify_adpf_consumer, verify_layout_compiler_consumer
        repo = self.root / "repo"
        (repo / "checks/adpf-consumer/src").mkdir(parents=True)
        (repo / "checks/adpf-consumer/build.gradle.kts").write_text("", encoding="utf-8")
        (repo / "checks/layout-compiler-consumer").mkdir(parents=True)
        (repo / "checks/consumers").mkdir(parents=True)
        for name in ("settings.gradle.kts", "record-inputs.gradle.kts", "gradle.properties"):
            (repo / "checks/consumers" / name).write_text("", encoding="utf-8")
        (repo / "gradle").mkdir(parents=True)
        (repo / "gradle/libs.versions.toml").write_text("[versions]\n", encoding="utf-8")

        def fake_run_gradle(_root, project, tasks, **_kwargs):
            task_str = " ".join(tasks)
            if "publishToMavenLocal" in task_str:
                repo_arg = next(t.split("=", 1)[1] for t in tasks if t.startswith("-Dmaven.repo.local="))
                m2 = Path(repo_arg)
                if ":library:publishToMavenLocal" in tasks:
                    for art in ("parchment", "parchment-adpf"):
                        _write_aar(m2 / "mobi/parchment" / art / vac.VERSION / f"{art}-{vac.VERSION}.aar", {"A.class": b"1"})
                else:
                    marker = (
                        m2 / "mobi/parchment/layout-compiler/mobi.parchment.layout-compiler.gradle.plugin"
                        / vac.VERSION / f"mobi.parchment.layout-compiler.gradle.plugin-{vac.VERSION}.pom"
                    )
                    marker.parent.mkdir(parents=True, exist_ok=True)
                    marker.write_text(
                        '<project><dependencies><dependency>'
                        '<groupId>mobi.parchment</groupId><artifactId>parchment-layout-compiler</artifactId>'
                        f'<version>{vac.VERSION}</version></dependency></dependencies></project>',
                        encoding="utf-8",
                    )
            elif "recordInputs" in tasks:
                staged_p = project / "consumer-maven/mobi/parchment/parchment" / vac.VERSION / f"parchment-{vac.VERSION}.aar"
                staged_a = project / "consumer-maven/mobi/parchment/parchment-adpf" / vac.VERSION / f"parchment-adpf-{vac.VERSION}.aar"
                rows = [
                    f"{scope}\tmobi.parchment\tparchment\t{vac.VERSION}\t{staged_p}"
                    for scope in vac.SCOPES
                ] + [
                    f"{scope}\tmobi.parchment\tparchment-adpf\t{vac.VERSION}\t{staged_a}"
                    for scope in vac.SCOPES
                ]
                (project / "build").mkdir(parents=True, exist_ok=True)
                (project / "build/inputs.tsv").write_text("\n".join(rows), encoding="utf-8")
                _write_aar(project / "build/outputs/aar/reader-release.aar", {"probe/adpf/AdpfReaderKt.class": b"1"})
            else:
                _write_aar(
                    project / "build/outputs/aar/layout-compiler-consumer-release.aar",
                    {cls: b"1" for cls in vac.COMPILER_REQUIRED_CLASSES},
                )

        javap_out = "\n".join((*vac.ADPF_REQUIRED_BYTECODE, *vac.COMPILER_REQUIRED_BYTECODE))
        with patch.object(vac, "ROOT", repo), patch(
            "verify_adpf_and_compiler_consumers.run_gradle", side_effect=fake_run_gradle
        ), patch("verify_adpf_and_compiler_consumers.find_javap", return_value="javap"), patch(
            "verify_adpf_and_compiler_consumers.subprocess.check_output", return_value=javap_out
        ), patch("sys.stdout", io.StringIO()):
            self.assertEqual(vac.main(["--offline"]), 0)

        # Missing staged AAR raises ValueError inside stage_artifacts
        with patch.object(vac, "ROOT", repo), patch("verify_adpf_and_compiler_consumers.run_gradle"), patch(
            "verify_adpf_and_compiler_consumers.verify_plugin_marker"
        ), self.assertRaisesRegex(ValueError, "Missing staged AAR"):
            vac.stage_artifacts(self.root / "empty-stage", True)

    def test_verify_r8_consumers_build_device_smoke_and_main(self) -> None:
        repo = self.root / "r8-repo"
        for mod in vr8.ARTIFACTS.values():
            (repo / mod).mkdir(parents=True)
            (repo / mod / "consumer-rules.pro").write_text("-keep class demo.**\n", encoding="utf-8")
        (repo / "checks/r8-consumer").mkdir(parents=True)
        (repo / "gradle").mkdir(parents=True)
        (repo / "gradle/libs.versions.toml").write_text("[versions]\n", encoding="utf-8")

        # verify_r8_outputs missing mapping / missing APK / no DEX / missing_rules comment-only
        empty_map = self.root / "empty-map"
        empty_map.mkdir()
        (empty_map / "missing_rules.txt").write_text("# comment only\n", encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "Missing R8 mapping"):
            vr8.verify_r8_outputs(empty_map, self.root / "no.apk")
        (empty_map / "mapping.txt").write_text(
            "com.example.A -> obf.a:\n" + vr8.REQUIRED_MAPPING_KEEPS[0] + "\n", encoding="utf-8"
        )
        with self.assertRaisesRegex(ValueError, "Missing minified APK"):
            vr8.verify_r8_outputs(empty_map, self.root / "no.apk")
        empty_apk = self.root / "empty.apk"
        with ZipFile(empty_apk, "w") as zf:
            zf.writestr("AndroidManifest.xml", b"<m/>")
        with self.assertRaisesRegex(ValueError, "No DEX files"):
            vr8.verify_r8_outputs(empty_map, empty_apk)

        orig_root = vr8.ROOT

        def fake_r8_gradle(_root, project, tasks, **_kwargs):
            if any("publishToMavenLocal" in t for t in tasks):
                m2 = Path(next(t.split("=", 1)[1] for t in tasks if t.startswith("-Dmaven.repo.local=")))
                for art, mod in vr8.ARTIFACTS.items():
                    _write_aar(
                        m2 / "mobi/parchment" / art / vr8.VERSION / f"{art}-{vr8.VERSION}.aar",
                        {"A.class": b"1"},
                        proguard=(orig_root / mod / "consumer-rules.pro").read_bytes(),
                    )
            else:
                mdir = project / "build/outputs/mapping/release"
                mdir.mkdir(parents=True, exist_ok=True)
                (mdir / "mapping.txt").write_text(
                    "com.example.A -> obf.a:\n" + vr8.REQUIRED_MAPPING_KEEPS[0] + "\n", encoding="utf-8"
                )
                apk_path = project / "build/outputs/apk/release/r8-consumer-release.apk"
                apk_path.parent.mkdir(parents=True, exist_ok=True)
                with ZipFile(apk_path, "w") as zf:
                    zf.writestr("classes.dex", _minimal_dex(b" ".join(vr8.REQUIRED_DEX_MARKERS)))

        out_dir = self.root / "r8-keep-out"
        with patch.object(vr8, "ROOT", repo), patch(
            "verify_r8_consumers.run_gradle", side_effect=fake_r8_gradle
        ), patch("verify_r8_consumers.find_adb", return_value="adb"), patch(
            "verify_r8_consumers.subprocess.run"
        ), patch(
            "verify_r8_consumers.subprocess.check_output", return_value="I ParchmentR8Smoke: R8_SMOKE_OK\n"
        ), patch("sys.stdout", io.StringIO()):
            self.assertEqual(vr8.main(["--offline", "--output", str(out_dir), "--device", "--serial", "emu-1"]), 0)

        # smoke_on_device crash & timeout paths (mocked; no device touched)
        dummy_apk = self.root / "dummy.apk"
        dummy_apk.write_bytes(b"apk")
        with patch("verify_r8_consumers.find_adb", return_value="adb"), patch(
            "verify_r8_consumers.subprocess.run"
        ), patch(
            "verify_r8_consumers.subprocess.check_output", return_value="E AndroidRuntime: FATAL EXCEPTION: main\n"
        ), self.assertRaisesRegex(RuntimeError, "crashed in mode 0"):
            vr8.smoke_on_device(dummy_apk, None)

        with patch("verify_r8_consumers.find_adb", return_value="adb"), patch(
            "verify_r8_consumers.subprocess.run"
        ), patch("verify_r8_consumers.subprocess.check_output", return_value="waiting...\n"), patch(
            "verify_r8_consumers.time.monotonic", side_effect=[0.0, 0.5, 20.0]
        ), patch("verify_r8_consumers.time.sleep"), self.assertRaisesRegex(RuntimeError, "Timed out"):
            vr8.smoke_on_device(dummy_apk, None)
