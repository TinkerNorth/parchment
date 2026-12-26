# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

"""Unit tests for scripts/verify_adpf_and_compiler_consumers.py."""

from __future__ import annotations

import io
from pathlib import Path
import tempfile
import unittest
import zipfile

from verify_adpf_and_compiler_consumers import (
    ADPF_REQUIRED_BYTECODE,
    COMPILER_REQUIRED_BYTECODE,
    COMPILER_REQUIRED_CLASSES,
    SCOPES,
    VERSION,
    parse_args,
    verify_adpf_bytecode,
    verify_adpf_inputs,
    verify_compiler_aar_classes,
    verify_compiler_bytecode,
    verify_plugin_marker,
)


def _zip_bytes(entries: dict[str, bytes]) -> bytes:
    buf = io.BytesIO()
    with zipfile.ZipFile(buf, "w") as archive:
        for name, data in entries.items():
            archive.writestr(name, data)
    return buf.getvalue()


class VerifyAdpfAndCompilerConsumersTest(unittest.TestCase):
    def setUp(self) -> None:
        self.root = Path(self.enterContext(tempfile.TemporaryDirectory()))

    def test_parse_args_accepts_valid_and_rejects_invalid_only(self) -> None:
        args = parse_args(["--offline", "--only", "adpf"])
        self.assertTrue(args.offline)
        self.assertEqual(args.only, "adpf")
        with self.assertRaises(SystemExit):
            parse_args(["--only", "unknown"])

    def test_adpf_inputs_accept_clean_graph_and_reject_swapped_or_bloated_inputs(self) -> None:
        core = self.root / "parchment.aar"
        adpf = self.root / "parchment-adpf.aar"
        stdlib = self.root / "kotlin-stdlib.jar"
        core.write_bytes(b"core-bytes")
        adpf.write_bytes(b"adpf-bytes")
        stdlib.write_bytes(b"stdlib-bytes")
        staged = {"parchment": core, "parchment-adpf": adpf}
        clean = [
            f"{scope}\tmobi.parchment\tparchment\t{VERSION}\t{core}" for scope in SCOPES
        ] + [
            f"{scope}\tmobi.parchment\tparchment-adpf\t{VERSION}\t{adpf}" for scope in SCOPES
        ] + [
            f"{scope}\torg.jetbrains.kotlin\tkotlin-stdlib\t2.4.21\t{stdlib}" for scope in SCOPES
        ]
        verify_adpf_inputs(clean, staged)

        swapped = self.root / "tampered.aar"
        swapped.write_bytes(b"wrong-bytes")
        tampered = [line.replace(str(adpf), str(swapped), 1) for line in clean]
        with self.assertRaisesRegex(ValueError, "Swapped or corrupted"):
            verify_adpf_inputs(tampered, staged)

        bloated = [*clean, f"releaseRuntimeClasspath\tandroidx.recyclerview\trecyclerview\t1.4.0\t{stdlib}"]
        with self.assertRaisesRegex(ValueError, "Unexpected transitive dependency"):
            verify_adpf_inputs(bloated, staged)

        missing = [line for line in clean if "parchment-adpf" not in line]
        with self.assertRaisesRegex(ValueError, "Missing required Parchment inputs"):
            verify_adpf_inputs(missing, staged)

    def test_adpf_bytecode_rejects_missing_calls(self) -> None:
        complete = "\n".join(ADPF_REQUIRED_BYTECODE)
        verify_adpf_bytecode(complete)
        incomplete = "\n".join(ADPF_REQUIRED_BYTECODE[:-1])
        with self.assertRaisesRegex(ValueError, "missing calls"):
            verify_adpf_bytecode(incomplete)

    def test_plugin_marker_validation(self) -> None:
        marker_dir = (
            self.root
            / "mobi/parchment/layout-compiler"
            / "mobi.parchment.layout-compiler.gradle.plugin"
            / VERSION
        )
        marker_dir.mkdir(parents=True)
        pom = marker_dir / f"mobi.parchment.layout-compiler.gradle.plugin-{VERSION}.pom"
        pom.write_text(
            f"""<project xmlns="http://maven.apache.org/POM/4.0.0">
  <dependencies>
    <dependency>
      <groupId>mobi.parchment</groupId>
      <artifactId>parchment-layout-compiler</artifactId>
      <version>{VERSION}</version>
    </dependency>
  </dependencies>
</project>
""",
            encoding="utf-8",
        )
        verify_plugin_marker(self.root, VERSION)

        pom.write_text(
            pom.read_text(encoding="utf-8").replace("parchment-layout-compiler", "wrong-artifact"),
            encoding="utf-8",
        )
        with self.assertRaisesRegex(ValueError, "Unexpected plugin marker"):
            verify_plugin_marker(self.root, VERSION)

    def test_compiler_aar_classes_and_bytecode_validation(self) -> None:
        aar = self.root / "compiler.aar"
        classes_jar = _zip_bytes({name: b"class" for name in COMPILER_REQUIRED_CLASSES})
        aar.write_bytes(_zip_bytes({"classes.jar": classes_jar}))
        verify_compiler_aar_classes(aar)

        incomplete_jar = _zip_bytes({name: b"class" for name in COMPILER_REQUIRED_CLASSES[1:]})
        aar.write_bytes(_zip_bytes({"classes.jar": incomplete_jar}))
        with self.assertRaisesRegex(ValueError, "missing classes"):
            verify_compiler_aar_classes(aar)

        verify_compiler_bytecode("\n".join(COMPILER_REQUIRED_BYTECODE))
        with self.assertRaisesRegex(ValueError, "missing references"):
            verify_compiler_bytecode(COMPILER_REQUIRED_BYTECODE[0])


if __name__ == "__main__":
    unittest.main()
