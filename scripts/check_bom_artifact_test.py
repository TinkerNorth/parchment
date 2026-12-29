# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Tests for the standalone parchment-bom publication verifier."""

from __future__ import annotations

import copy
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parent))

from check_bom_artifact import (
    DEFAULT_REQUIRED_ARTIFACTS,
    BomVerificationResult,
    check_bom_directory,
    main,
)


REPO_ROOT = Path(__file__).resolve().parents[1]


def _make_pom(
    version: str = "3.1.0",
    *,
    packaging: str = "pom",
    constraints: tuple[tuple[str, str, str], ...] | None = None,
    direct_deps: tuple[tuple[str, str, str], ...] = (),
    omit_section: str | None = None,
) -> str:
    if constraints is None:
        constraints = tuple(("mobi.parchment", a, version) for a in DEFAULT_REQUIRED_ARTIFACTS)
    sections = {
        "name": "  <name>Parchment BOM</name>",
        "description": "  <description>Bill of Materials aligning published Parchment artifacts to a single release version</description>",
        "url": "  <url>https://github.com/TinkerNorth/parchment</url>",
        "licenses": (
            "  <licenses>\n"
            "    <license>\n"
            "      <name>The Apache Software License, Version 2.0</name>\n"
            "      <url>https://www.apache.org/licenses/LICENSE-2.0.txt</url>\n"
            "      <distribution>repo</distribution>\n"
            "    </license>\n"
            "  </licenses>"
        ),
        "developers": (
            "  <developers>\n"
            "    <developer>\n"
            "      <id>emir-hasanbegovic</id>\n"
            "      <name>Emir Hasanbegovic</name>\n"
            "      <url>https://github.com/emir-hasanbegovic</url>\n"
            "    </developer>\n"
            "  </developers>"
        ),
        "scm": (
            "  <scm>\n"
            "    <connection>scm:git:git://github.com/TinkerNorth/parchment.git</connection>\n"
            "    <developerConnection>scm:git:ssh://git@github.com/TinkerNorth/parchment.git</developerConnection>\n"
            "    <url>https://github.com/TinkerNorth/parchment</url>\n"
            "  </scm>"
        ),
    }
    meta_xml = "\n".join(v for k, v in sections.items() if k != omit_section)
    dep_mgmt_entries = "\n".join(
        "      <dependency>\n"
        f"        <groupId>{g}</groupId>\n"
        f"        <artifactId>{a}</artifactId>\n"
        f"        <version>{v}</version>\n"
        "      </dependency>"
        for g, a, v in constraints
    )
    direct_xml = ""
    if direct_deps:
        direct_items = "\n".join(
            "    <dependency>\n"
            f"      <groupId>{g}</groupId>\n"
            f"      <artifactId>{a}</artifactId>\n"
            f"      <version>{v}</version>\n"
            "    </dependency>"
            for g, a, v in direct_deps
        )
        direct_xml = f"\n  <dependencies>\n{direct_items}\n  </dependencies>"
    return (
        '<?xml version="1.0" encoding="UTF-8"?>\n'
        '<project xmlns="http://maven.apache.org/POM/4.0.0">\n'
        "  <modelVersion>4.0.0</modelVersion>\n"
        "  <groupId>mobi.parchment</groupId>\n"
        "  <artifactId>parchment-bom</artifactId>\n"
        f"  <version>{version}</version>\n"
        f"  <packaging>{packaging}</packaging>\n"
        f"{meta_xml}\n"
        "  <dependencyManagement>\n"
        "    <dependencies>\n"
        f"{dep_mgmt_entries}\n"
        "    </dependencies>\n"
        "  </dependencyManagement>"
        f"{direct_xml}\n"
        "</project>\n"
    )


def _make_module(
    version: str = "3.1.0",
    *,
    constraints: tuple[tuple[str, str, str], ...] | None = None,
) -> dict[str, object]:
    if constraints is None:
        constraints = tuple(("mobi.parchment", a, version) for a in DEFAULT_REQUIRED_ARTIFACTS)
    entries = [
        {"group": g, "module": a, "version": {"requires": v}}
        for g, a, v in constraints
    ]
    return {
        "formatVersion": "1.1",
        "component": {
            "group": "mobi.parchment",
            "module": "parchment-bom",
            "version": version,
            "attributes": {"org.gradle.status": "release"},
        },
        "createdBy": {"gradle": {"version": "9.9.4"}},
        "variants": [
            {
                "name": "apiElements",
                "attributes": {
                    "org.gradle.category": "platform",
                    "org.gradle.usage": "java-api",
                },
                "dependencyConstraints": copy.deepcopy(entries),
            },
            {
                "name": "runtimeElements",
                "attributes": {
                    "org.gradle.category": "platform",
                    "org.gradle.usage": "java-runtime",
                },
                "dependencyConstraints": copy.deepcopy(entries),
            },
        ],
    }


class BomArtifactGateTest(unittest.TestCase):
    def test_bom_aligns_all_seven_candidate_artifacts(self) -> None:
        self.assertCountEqual(
            DEFAULT_REQUIRED_ARTIFACTS,
            (
                "parchment",
                "parchment-recyclerview",
                "parchment-adpf",
                "parchment-layout-compiler",
                "parchment-compose",
                "parchment-compose-native",
                "parchment-coroutines",
            ),
        )

    def setUp(self) -> None:
        scratch = tempfile.TemporaryDirectory()
        self.addCleanup(scratch.cleanup)
        self.root = Path(scratch.name)
        self.version = "3.1.0"

    def _stage_bom(
        self,
        *,
        version: str | None = None,
        pom_text: str | None = None,
        module_data: dict[str, object] | None = None,
        extra_files: dict[str, bytes] | None = None,
    ) -> Path:
        ver = version or self.version
        bom_dir = self.root / "m2/mobi/parchment/parchment-bom" / ver
        bom_dir.mkdir(parents=True, exist_ok=True)
        (bom_dir / f"parchment-bom-{ver}.pom").write_text(
            _make_pom(ver) if pom_text is None else pom_text,
            encoding="utf-8",
        )
        (bom_dir / f"parchment-bom-{ver}.module").write_text(
            json.dumps(_make_module(ver) if module_data is None else module_data, indent=2) + "\n",
            encoding="utf-8",
        )
        if extra_files:
            for name, content in extra_files.items():
                (bom_dir / name).write_bytes(content)
        return bom_dir

    def test_valid_bom_pom_and_module_with_checksums_pass(self) -> None:
        bom_dir = self._stage_bom(
            extra_files={
                "parchment-bom-3.1.0.pom.sha256": b"abc",
                "parchment-bom-3.1.0.pom.asc": b"sig",
                "parchment-bom-3.1.0.module.sha512": b"def",
            }
        )
        result = check_bom_directory(bom_dir, self.version)
        self.assertIsInstance(result, BomVerificationResult)
        self.assertEqual(result.version, "3.1.0")
        self.assertEqual(
            set(result.constraints),
            {("mobi.parchment", a, "3.1.0") for a in DEFAULT_REQUIRED_ARTIFACTS},
        )

    def test_unexpected_jar_aar_sources_or_javadoc_files_fail(self) -> None:
        for bad_file in (
            "parchment-bom-3.1.0.jar",
            "parchment-bom-3.1.0.aar",
            "parchment-bom-3.1.0-sources.jar",
            "parchment-bom-3.1.0-javadoc.jar",
            "unexpected.txt",
        ):
            with self.subTest(bad_file=bad_file):
                scratch = tempfile.TemporaryDirectory()
                self.addCleanup(scratch.cleanup)
                self.root = Path(scratch.name)
                bom_dir = self._stage_bom(extra_files={bad_file: b"forbidden"})
                with self.assertRaisesRegex(ValueError, "Unexpected|forbidden"):
                    check_bom_directory(bom_dir, self.version)

    def test_mismatched_version_between_pom_and_module_fails(self) -> None:
        drifted = _make_module(self.version)
        drifted["variants"][1]["dependencyConstraints"][0]["version"]["requires"] = "3.0.0"  # type: ignore[index]
        bom_dir = self._stage_bom(module_data=drifted)
        with self.assertRaisesRegex(ValueError, "version|parity|constraint"):
            check_bom_directory(bom_dir, self.version)

    def test_module_constraint_set_mismatch_against_pom_fails(self) -> None:
        extra_constraints = tuple(
            ("mobi.parchment", a, self.version)
            for a in (*DEFAULT_REQUIRED_ARTIFACTS, "parchment-unexpected")
        )
        bom_dir = self._stage_bom(module_data=_make_module(self.version, constraints=extra_constraints))
        with self.assertRaisesRegex(ValueError, "parity|mismatch"):
            check_bom_directory(bom_dir, self.version)

    def test_matching_metadata_with_extra_or_missing_constraints_fails(self) -> None:
        for artifacts in ((*DEFAULT_REQUIRED_ARTIFACTS, "parchment-other"), ("parchment",)):
            with self.subTest(artifacts=artifacts):
                constraints = tuple(("mobi.parchment", a, self.version) for a in artifacts)
                bom_dir = self._stage_bom(
                    pom_text=_make_pom(constraints=constraints),
                    module_data=_make_module(constraints=constraints),
                )
                with self.assertRaisesRegex(ValueError, "constraint mismatch"):
                    check_bom_directory(bom_dir, self.version, required_artifacts=("parchment",))

    def test_explicit_requirements_can_only_assert_manifest_members(self) -> None:
        bom_dir = self._stage_bom()
        result = check_bom_directory(bom_dir, self.version, required_artifacts=("parchment-compose",))
        self.assertEqual(len(result.constraints), 7)
        with self.assertRaisesRegex(ValueError, "outside the release manifest"):
            check_bom_directory(bom_dir, self.version, required_artifacts=("parchment-other",))

    def test_module_constraints_with_stricter_versions_than_pom_fail(self) -> None:
        data = _make_module()
        data["variants"][0]["dependencyConstraints"][0]["version"]["strictly"] = self.version
        bom_dir = self._stage_bom(module_data=data)
        with self.assertRaisesRegex(ValueError, "version"):
            check_bom_directory(bom_dir, self.version)

    def test_non_default_managed_dependency_scope_fails(self) -> None:
        pom = _make_pom().replace("</dependency>", "<scope>test</scope></dependency>", 1)
        with self.assertRaisesRegex(ValueError, "scope"):
            check_bom_directory(self._stage_bom(pom_text=pom), self.version)

    def test_direct_non_managed_dependency_in_pom_or_module_fails(self) -> None:
        bom_pom_leak = self._stage_bom(
            pom_text=_make_pom(
                self.version,
                direct_deps=(("mobi.parchment", "parchment", self.version),),
            )
        )
        with self.assertRaisesRegex(ValueError, "direct <dependencies>"):
            check_bom_directory(bom_pom_leak, self.version)

        scratch = tempfile.TemporaryDirectory()
        self.addCleanup(scratch.cleanup)
        self.root = Path(scratch.name)
        mod_leak = _make_module(self.version)
        mod_leak["variants"][1]["dependencies"] = [  # type: ignore[index]
            {"group": "mobi.parchment", "module": "parchment", "version": {"requires": self.version}}
        ]
        bom_mod_leak = self._stage_bom(module_data=mod_leak)
        with self.assertRaisesRegex(ValueError, "runtime dependencies|dependencies"):
            check_bom_directory(bom_mod_leak, self.version)

    def test_missing_central_portal_metadata_fails(self) -> None:
        for section in ("name", "description", "url", "licenses", "developers", "scm"):
            with self.subTest(omit=section):
                scratch = tempfile.TemporaryDirectory()
                self.addCleanup(scratch.cleanup)
                self.root = Path(scratch.name)
                bom_dir = self._stage_bom(pom_text=_make_pom(self.version, omit_section=section))
                with self.assertRaisesRegex(ValueError, section):
                    check_bom_directory(bom_dir, self.version)

    def test_wrong_packaging_or_missing_required_artifact_fails(self) -> None:
        bom_bad_pkg = self._stage_bom(pom_text=_make_pom(self.version, packaging="jar"))
        with self.assertRaisesRegex(ValueError, "packaging"):
            check_bom_directory(bom_bad_pkg, self.version)

        scratch = tempfile.TemporaryDirectory()
        self.addCleanup(scratch.cleanup)
        self.root = Path(scratch.name)
        partial = (("mobi.parchment", "parchment", self.version),)
        bom_partial = self._stage_bom(
            pom_text=_make_pom(self.version, constraints=partial),
            module_data=_make_module(self.version, constraints=partial),
        )
        with self.assertRaisesRegex(ValueError, "parchment-adpf"):
            check_bom_directory(bom_partial, self.version)

    def test_isolated_cli_supports_repo_and_bom_dir_modes(self) -> None:
        bom_dir = self._stage_bom()
        m2_root = self.root / "m2"
        script = REPO_ROOT / "scripts/check_bom_artifact.py"

        ok_repo = subprocess.run(
            [
                sys.executable,
                "-I",
                "-B",
                str(script),
                "--repo",
                str(m2_root),
                "--version",
                self.version,
            ],
            capture_output=True,
            text=True,
            timeout=30,
        )
        self.assertEqual(0, ok_repo.returncode, ok_repo.stderr)
        self.assertIn("Verified parchment-bom 3.1.0", ok_repo.stdout)

        ok_dir = subprocess.run(
            [
                sys.executable,
                "-I",
                "-B",
                str(script),
                "--bom-dir",
                str(bom_dir),
                "--version",
                self.version,
            ],
            capture_output=True,
            text=True,
            timeout=30,
        )
        self.assertEqual(0, ok_dir.returncode, ok_dir.stderr)

        # Drop an unexpected JAR into bom_dir and verify exit code 1.
        (bom_dir / f"parchment-bom-{self.version}.jar").write_bytes(b"bad")
        bad_proc = subprocess.run(
            [
                sys.executable,
                "-I",
                "-B",
                str(script),
                "--bom-dir",
                str(bom_dir),
                "--version",
                self.version,
            ],
            capture_output=True,
            text=True,
            timeout=30,
        )
        self.assertEqual(1, bad_proc.returncode, bad_proc.stdout)
        self.assertIn("parchment-bom-3.1.0.jar", bad_proc.stderr)

    def test_in_process_main_validates_arguments(self) -> None:
        with self.assertRaises(SystemExit) as ctx:
            main(["--version", "3.1.0"])
        self.assertEqual(ctx.exception.code, 2)


if __name__ == "__main__":
    unittest.main()
