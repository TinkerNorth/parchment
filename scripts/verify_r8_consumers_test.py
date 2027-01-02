# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

"""Unit tests for scripts/verify_r8_consumers.py."""

from __future__ import annotations

from pathlib import Path
import struct
import sys
import tempfile
import unittest
from unittest.mock import call, patch
import zipfile

_SCRIPTS_DIR = str(Path(__file__).resolve().parent)
if _SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, _SCRIPTS_DIR)

from verify_r8_consumers import (  # noqa: E402
    ARTIFACTS,
    DEFAULT_MAX_SHRUNK_DEX_BYTES,
    DEFAULT_MAX_SHRUNK_DEX_METHODS,
    REQUIRED_DEX_MARKERS,
    REQUIRED_MAPPING_KEEPS,
    R8DexReport,
    VERSION,
    main,
    stage_all,
    verify_aar_proguard,
    verify_r8_outputs,
)


def _make_dex_with_markers(
    markers: tuple[bytes, ...] = REQUIRED_DEX_MARKERS,
    *,
    method_ids_size: int = 12_000,
    class_defs_size: int = 1_500,
    extra_padding: int = 0,
) -> bytes:
    payload = b"\x00".join(markers) + (b"\x00" * extra_padding)
    total_size = 0x70 + len(payload)
    header = bytearray(0x70)
    header[0:8] = b"dex\n037\x00"
    struct.pack_into("<I", header, 32, total_size)
    struct.pack_into("<I", header, 36, 0x70)
    struct.pack_into("<I", header, 40, 0x12345678)
    struct.pack_into("<I", header, 56, 1000)
    struct.pack_into("<I", header, 64, 500)
    struct.pack_into("<I", header, 72, 400)
    struct.pack_into("<I", header, 80, 300)
    struct.pack_into("<I", header, 88, method_ids_size)
    struct.pack_into("<I", header, 96, class_defs_size)
    return bytes(header) + payload


class VerifyR8ConsumersTest(unittest.TestCase):
    def setUp(self) -> None:
        self.root = Path(self.enterContext(tempfile.TemporaryDirectory()))

    @patch("verify_r8_consumers.build_minified_consumer")
    @patch("verify_r8_consumers.stage_all")
    def test_optional_capture_keeps_a_new_directory_and_never_reuses_stale_work(self, stage, build):
        with tempfile.TemporaryDirectory() as scratch:
            target = Path(scratch).resolve() / "capture"
            options = ["--offline", "--output", str(target)]
            self.assertEqual(0, main(options))
            self.assertTrue(target.is_dir())
            with self.assertRaises(FileExistsError):
                main(options)
            stage.assert_called_once_with(target / "producer-maven", True)
            build.assert_called_once_with(
                target, target / "producer-maven", True,
                max_dex_methods=DEFAULT_MAX_SHRUNK_DEX_METHODS,
                max_dex_bytes=DEFAULT_MAX_SHRUNK_DEX_BYTES,
            )

    @patch("verify_r8_consumers.build_minified_consumer")
    @patch("verify_r8_consumers.stage_all")
    def test_default_capture_is_still_disposable(self, stage, build):
        self.assertEqual(0, main(["--offline"]))
        self.assertFalse(build.call_args.args[0].exists())

    def test_all_six_aars_use_the_same_local_publication_and_version(self) -> None:
        with (
            patch("verify_r8_consumers.ROOT", self.root),
            patch("verify_r8_consumers.gradle") as gradle,
            patch("verify_r8_consumers.verify_aar_proguard") as verify_rules,
        ):
            repo = self.root / "producer-maven"
            staged = stage_all(repo, True)
        flags = (f"-Dmaven.repo.local={repo}", f"-PVERSION_NAME={VERSION}")
        self.assertEqual(gradle.call_args_list, [
            call(self.root, True, *flags, ":library:publishToMavenLocal",
                 ":recyclerview:publishToMavenLocal", ":adpf:publishToMavenLocal"),
            call(self.root / "examples/compose", True, *flags, ":parchment-compose:publishToMavenLocal",
                 ":parchment-compose-native:publishToMavenLocal", ":parchment-coroutines:publishToMavenLocal"),
        ])
        self.assertEqual(staged.keys(), ARTIFACTS.keys())
        for name, module in ARTIFACTS.items():
            aar = repo / "mobi/parchment" / name / VERSION / f"{name}-{VERSION}.aar"
            verify_rules.assert_any_call(aar, module)

    def _write_valid_outputs(
        self,
        *,
        method_ids_size: int = 12_000,
        extra_padding: int = 0,
        markers: tuple[bytes, ...] = REQUIRED_DEX_MARKERS,
    ) -> tuple[Path, Path]:
        mapping_dir = self.root / "mapping"
        mapping_dir.mkdir(exist_ok=True)
        mapping_lines = [
            "probe.r8.Helper -> obf.a:",
            *REQUIRED_MAPPING_KEEPS,
        ]
        (mapping_dir / "mapping.txt").write_text("\n".join(mapping_lines) + "\n", encoding="utf-8")
        (mapping_dir / "missing_rules.txt").write_text("# No missing rules\n", encoding="utf-8")
        apk = self.root / "app-release.apk"
        dex = _make_dex_with_markers(
            markers,
            method_ids_size=method_ids_size,
            extra_padding=extra_padding,
        )
        with zipfile.ZipFile(apk, "w") as archive:
            archive.writestr("classes.dex", dex)
        return mapping_dir, apk

    def test_valid_r8_outputs_pass_and_return_dex_report(self) -> None:
        mapping_dir, apk = self._write_valid_outputs(method_ids_size=14_500)
        report = verify_r8_outputs(mapping_dir, apk)
        self.assertIsInstance(report, R8DexReport)
        self.assertEqual(report.dex_files, ("classes.dex",))
        self.assertEqual(report.total_dex_methods, 14_500)
        self.assertEqual(report.total_dex_classes, 1_500)
        self.assertLessEqual(report.total_dex_methods, DEFAULT_MAX_SHRUNK_DEX_METHODS)
        self.assertLessEqual(report.total_dex_bytes, DEFAULT_MAX_SHRUNK_DEX_BYTES)

    def test_rejects_post_r8_shrunk_dex_method_and_byte_budget_breaches(self) -> None:
        mapping_dir, apk = self._write_valid_outputs(method_ids_size=DEFAULT_MAX_SHRUNK_DEX_METHODS + 1)
        with self.assertRaisesRegex(ValueError, "shrunk DEX method count"):
            verify_r8_outputs(mapping_dir, apk)

        mapping_dir, apk = self._write_valid_outputs(method_ids_size=500, extra_padding=2048)
        with self.assertRaisesRegex(ValueError, "shrunk DEX size"):
            verify_r8_outputs(mapping_dir, apk, max_dex_bytes=512)

    def test_multidex_counts_every_shard_and_applies_budgets_to_the_combined_output(self) -> None:
        mapping_dir, apk = self._write_valid_outputs()
        primary = _make_dex_with_markers(REQUIRED_DEX_MARKERS[:1], method_ids_size=7000, class_defs_size=800)
        secondary = _make_dex_with_markers(REQUIRED_DEX_MARKERS[1:], method_ids_size=4000, class_defs_size=500)
        with zipfile.ZipFile(apk, "w") as archive:
            archive.writestr("classes2.dex", secondary)
            archive.writestr("classes.dex", primary)
            archive.writestr("assets/classes.dex", b"not executable")
        size = len(primary) + len(secondary)
        report = verify_r8_outputs(mapping_dir, apk, max_dex_methods=11000, max_dex_bytes=size)
        self.assertEqual(report, R8DexReport(("classes.dex", "classes2.dex"), size, 11000, 1300))
        with self.assertRaisesRegex(ValueError, "shrunk DEX method count"):
            verify_r8_outputs(mapping_dir, apk, max_dex_methods=10999)
        with self.assertRaisesRegex(ValueError, "shrunk DEX size"):
            verify_r8_outputs(mapping_dir, apk, max_dex_bytes=size - 1)

    def test_secondary_dex_requires_a_valid_header_even_when_all_markers_are_in_the_primary(self) -> None:
        mapping_dir, apk = self._write_valid_outputs()
        with zipfile.ZipFile(apk, "a") as archive:
            archive.writestr("classes2.dex", _make_dex_with_markers()[:-1])
        with self.assertRaisesRegex(ValueError, r"classes2\.dex.*exceeds actual size"):
            verify_r8_outputs(mapping_dir, apk)

    def test_rejects_corrupt_dex_header(self) -> None:
        mapping_dir, apk = self._write_valid_outputs()
        with zipfile.ZipFile(apk, "w") as archive:
            archive.writestr("classes.dex", b"BAD!" + (b"\x00" * 0x70) + b"\x00".join(REQUIRED_DEX_MARKERS))
        with self.assertRaisesRegex(ValueError, "DEX magic"):
            verify_r8_consumers_out = verify_r8_outputs(mapping_dir, apk)
            self.assertIsNone(verify_r8_consumers_out)

    def test_rejects_non_empty_missing_rules(self) -> None:
        mapping_dir, apk = self._write_valid_outputs()
        (mapping_dir / "missing_rules.txt").write_text("-dontwarn com.missing.Foo\n", encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "missing rules"):
            verify_r8_outputs(mapping_dir, apk)

    def test_rejects_mapping_without_repackageclasses(self) -> None:
        mapping_dir, apk = self._write_valid_outputs()
        (mapping_dir / "mapping.txt").write_text("\n".join(REQUIRED_MAPPING_KEEPS) + "\n", encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "repackageclasses"):
            verify_r8_outputs(mapping_dir, apk)

    def test_rejects_mapping_missing_spi_keep(self) -> None:
        mapping_dir, apk = self._write_valid_outputs()
        lines = ["probe.r8.Helper -> obf.a:", *REQUIRED_MAPPING_KEEPS[:-1]]
        (mapping_dir / "mapping.txt").write_text("\n".join(lines) + "\n", encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "required keep contracts"):
            verify_r8_outputs(mapping_dir, apk)

    def test_rejects_dex_missing_live_marker(self) -> None:
        mapping_dir, apk = self._write_valid_outputs(markers=REQUIRED_DEX_MARKERS[:-1])
        with self.assertRaisesRegex(ValueError, "stripped required live markers"):
            verify_r8_outputs(mapping_dir, apk)

    def test_compose_rules_cover_api_packages_without_pinning_internal_names(self) -> None:
        root = Path(__file__).resolve().parents[1]
        for module, package in (
            ("compose", "mobi.parchment.compose"),
            ("compose-native", "mobi.parchment.compose.lazy"),
        ):
            with self.subTest(module=module):
                base = root / module
                rules = (base / "consumer-rules.pro").read_text(encoding="utf-8")
                directives = [s.strip() for s in rules.splitlines() if s.strip() and not s.strip().startswith("#")]
                self.assertEqual(
                    [s for s in directives if s.startswith("-keep")],
                    [f"-keepclassmembers,allowshrinking,allowoptimization class {package}.* {{"],
                )
                self.assertIn("public static <methods>;", directives)
                self.assertIn("public <init>(...);", directives)
                # Adding a new API package requires reviewing the member name rules.
                packages = {
                    line.split()[1].removesuffix(";")
                    for source in (base / "src" / "main").rglob("*")
                    if source.suffix in {".kt", ".java"}
                    for line in source.read_text(encoding="utf-8").splitlines()
                    if line.startswith("package ")
                }
                self.assertIn(package, packages)
                self.assertEqual({p for p in packages if "internal" not in p.split(".")}, {package})

    def test_verify_aar_proguard_requires_exact_match(self) -> None:
        (self.root / "compose").mkdir()
        rules = b"# exact rules\n-dontwarn androidx.annotation.**\n"
        (self.root / "compose/consumer-rules.pro").write_bytes(rules)
        aar = self.root / "parchment-compose.aar"
        with zipfile.ZipFile(aar, "w") as archive:
            archive.writestr("proguard.txt", rules)
        verify_aar_proguard(aar, "compose", self.root)

        with zipfile.ZipFile(aar, "w") as archive:
            archive.writestr("proguard.txt", rules + b"# extra\n")
        with self.assertRaisesRegex(ValueError, "differs"):
            verify_aar_proguard(aar, "compose", self.root)

        with zipfile.ZipFile(aar, "w") as archive:
            archive.writestr("classes.jar", b"")
        with self.assertRaisesRegex(ValueError, "Missing proguard.txt"):
            verify_aar_proguard(aar, "compose", self.root)

    def test_artifacts_cover_all_six_parchment_aars_including_compose_native(self) -> None:
        self.assertEqual(
            ARTIFACTS,
            {
                "parchment": "library",
                "parchment-recyclerview": "recyclerview",
                "parchment-adpf": "adpf",
                "parchment-coroutines": "coroutines",
                "parchment-compose": "compose",
                "parchment-compose-native": "compose-native",
            },
        )
        (self.root / "compose-native").mkdir()
        rules = b"# compose-native rules\n-dontwarn androidx.annotation.**\n"
        (self.root / "compose-native/consumer-rules.pro").write_bytes(rules)
        aar = self.root / "parchment-compose-native.aar"
        with zipfile.ZipFile(aar, "w") as archive:
            archive.writestr("proguard.txt", rules)
        verify_aar_proguard(aar, "compose-native", self.root)


if __name__ == "__main__":
    unittest.main()
