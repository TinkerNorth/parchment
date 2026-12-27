# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

"""Unit tests for scripts/verify_r8_consumers.py."""

from __future__ import annotations

from pathlib import Path
import sys
import tempfile
import unittest
import zipfile

_SCRIPTS_DIR = str(Path(__file__).resolve().parent)
if _SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, _SCRIPTS_DIR)

from verify_r8_consumers import (  # noqa: E402
    ARTIFACTS,
    REQUIRED_DEX_MARKERS,
    REQUIRED_MAPPING_KEEPS,
    verify_aar_proguard,
    verify_r8_outputs,
)


class VerifyR8ConsumersTest(unittest.TestCase):
    def setUp(self) -> None:
        self.root = Path(self.enterContext(tempfile.TemporaryDirectory()))

    def _write_valid_outputs(self) -> tuple[Path, Path]:
        mapping_dir = self.root / "mapping"
        mapping_dir.mkdir()
        mapping_lines = [
            "probe.r8.Helper -> obf.a:",
            *REQUIRED_MAPPING_KEEPS,
        ]
        (mapping_dir / "mapping.txt").write_text("\n".join(mapping_lines) + "\n", encoding="utf-8")
        (mapping_dir / "missing_rules.txt").write_text("# No missing rules\n", encoding="utf-8")
        apk = self.root / "app-release.apk"
        with zipfile.ZipFile(apk, "w") as archive:
            archive.writestr("classes.dex", b"\x00".join(REQUIRED_DEX_MARKERS))
        return mapping_dir, apk

    def test_valid_r8_outputs_pass(self) -> None:
        mapping_dir, apk = self._write_valid_outputs()
        verify_r8_outputs(mapping_dir, apk)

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
        mapping_dir, apk = self._write_valid_outputs()
        with zipfile.ZipFile(apk, "w") as archive:
            archive.writestr("classes.dex", b"\x00".join(REQUIRED_DEX_MARKERS[:-1]))
        with self.assertRaisesRegex(ValueError, "stripped required live markers"):
            verify_r8_outputs(mapping_dir, apk)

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
