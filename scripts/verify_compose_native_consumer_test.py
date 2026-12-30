# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

"""Check that compose-native consumer verification catches drift, leaks, and missing calls."""

from __future__ import annotations

from copy import deepcopy
import io
from pathlib import Path
import sys
import tempfile
import tomllib
import unittest
from unittest.mock import call, patch
import xml.etree.ElementTree as ET
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo

_SCRIPTS_DIR = str(Path(__file__).resolve().parent)
if _SCRIPTS_DIR not in sys.path:
    sys.path.insert(0, _SCRIPTS_DIR)

from check_companion_payloads import REQUIRED_PUBLIC_CLASSES  # noqa: E402
from check_companion_payloads_test import _class_bytes_with_methods  # noqa: E402
from check_maven_archives_test import _class_bytes  # noqa: E402
from verify_compose_consumer_test import KotlinMetadataFixture  # noqa: E402
from verify_compose_native_consumer import (  # noqa: E402
    COMPANION,
    CORE,
    REQUIRED_READER_CALLS,
    VERSION,
    consume,
    expected_graph,
    stage,
    verify_compose_native_metadata,
    verify_inputs,
    verify_payload,
    verify_reader,
    verify_repackaging,
    verify_sibling_zero_foundation,
    verify_sources,
)


ROOT = Path(__file__).resolve().parents[1]
PROPERTIES = "META-INF/com/android/build/gradle/aar-metadata.properties"
AAR_SETTINGS = """aarFormatVersion=1.0
aarMetadataVersion=1.0
minCompileSdk=37
minCompileMinorSdk=1
minCompileSdkExtension=0
minAndroidGradlePluginVersion=1.0.0
coreLibraryDesugaringEnabled=false
"""
MANIFEST = """<manifest xmlns:android="http://schemas.android.com/apk/res/android"
    package="mobi.parchment.compose.lazy.library">
    <uses-sdk android:minSdkVersion="24" />
</manifest>"""


def make_zip(entries: dict[str, bytes | str]) -> bytes:
    output = io.BytesIO()
    with ZipFile(output, "w") as archive:
        for name, data in entries.items():
            archive.writestr(name, data)
    return output.getvalue()


def synthetic_classes() -> dict[str, bytes]:
    names = [f"{owner}.class" for owner in sorted(REQUIRED_PUBLIC_CLASSES["compose-native"])]
    entries = {name: _class_bytes_with_methods(name.removesuffix(".class"), 0x21) for name in names}
    entries[f"META-INF/{COMPANION}.kotlin_module"] = b"metadata"
    return entries


def synthetic_payload() -> dict[str, bytes | str]:
    strings_xml = ROOT / "compose-native/src/main/res/values/strings.xml"
    r_lines: list[str] = []
    if strings_xml.is_file():
        root = ET.fromstring(strings_xml.read_bytes())
        for child in root:
            r_lines.append(f"int {child.tag} {child.attrib['name']} 0x0")
    payload: dict[str, bytes | str] = {
        "AndroidManifest.xml": MANIFEST,
        "R.txt": "".join(f"{line}\n" for line in sorted(r_lines)),
        PROPERTIES: AAR_SETTINGS,
        "classes.jar": make_zip(synthetic_classes()),
    }
    if strings_xml.is_file():
        payload["res/values/values.xml"] = strings_xml.read_bytes()
    consumer_rules = ROOT / "compose-native/consumer-rules.pro"
    if consumer_rules.is_file():
        payload["proguard.txt"] = consumer_rules.read_bytes()
    return payload


class ReleasePackagingTest(unittest.TestCase):
    def setUp(self) -> None:
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.original = Path(directory.name) / "original.aar"
        self.release = self.original.with_name("release.aar")
        self.entries = {"META-INF/MANIFEST.MF": b"manifest", "A.class": b"bytecode", "data": b"data"}
        self.write_aar(self.original, self.entries, compress=True)

    @staticmethod
    def write_aar(path, entries, *, compress=False, profile=b"profile", mode=0o644):
        jar = io.BytesIO()
        with ZipFile(jar, "w") as archive:
            for name, data in entries.items():
                entry = ZipInfo(name)
                entry.external_attr = mode << 16
                if compress:
                    entry.compress_type = ZIP_DEFLATED
                archive.writestr(entry, data)
        with ZipFile(path, "w") as archive:
            archive.writestr(ZipInfo("classes.jar"), jar.getvalue())
            archive.writestr(ZipInfo("baseline-prof.txt"), profile)

    def test_inner_compression_can_change(self) -> None:
        self.write_aar(self.release, self.entries)
        self.assertNotEqual(self.original.read_bytes(), self.release.read_bytes())
        verify_repackaging(self.original, self.release)

    def test_changed_class_resource_or_profile_fails(self) -> None:
        for name in self.entries:
            with self.subTest(name=name):
                self.write_aar(self.release, {**self.entries, name: b"other"})
                with self.assertRaisesRegex(ValueError, "classes.jar payload"):
                    verify_repackaging(self.original, self.release)
        self.write_aar(self.release, self.entries, profile=b"other")
        with self.assertRaisesRegex(ValueError, "AAR payload"):
            verify_repackaging(self.original, self.release)

    def test_lost_manifest_added_entry_or_reordering_fails(self) -> None:
        items = list(self.entries.items())
        for entries in (dict(items[1:]), {**self.entries, "extra": b""}, dict(reversed(items))):
            with self.subTest(entries=entries):
                self.write_aar(self.release, entries)
                with self.assertRaisesRegex(ValueError, "entries or order"):
                    verify_repackaging(self.original, self.release)

    def test_changed_permissions_fail(self) -> None:
        self.write_aar(self.release, self.entries, mode=0o600)
        with self.assertRaisesRegex(ValueError, "metadata changed"):
            verify_repackaging(self.original, self.release)


class ComposeNativeMetadataTest(KotlinMetadataFixture):
    def setUp(self) -> None:
        versions = tomllib.loads((ROOT / "gradle/libs.versions.toml").read_text(encoding="utf-8"))["versions"]
        self.version = "3.2.0"
        self.write_publication(
            COMPANION, "Parchment Compose Native",
            [
                ("mobi.parchment", CORE, self.version),
                ("androidx.compose.runtime", "runtime", None),
                ("androidx.compose.ui", "ui", None),
                ("androidx.compose.foundation", "foundation", None),
                ("org.jetbrains.kotlin", "kotlin-stdlib", versions["kotlin"]),
            ],
            [
                ("androidx.compose.runtime", "runtime-saveable", None),
                ("androidx.compose.animation", "animation", None),
            ],
            bom=versions["composeBom"], version=self.version,
        )

    def test_native_publication_uses_requested_version_and_foundation_api(self) -> None:
        verify_compose_native_metadata(self.library, self.version)
        with self.assertRaises(ValueError):
            verify_compose_native_metadata(self.library)
        for old, new in (
            ("<name>Parchment Compose Native</name>", ""),
            ("<artifactId>foundation</artifactId>", "<artifactId>foundation-layout</artifactId>"),
            ("animation</artifactId><scope>runtime", "animation</artifactId><scope>compile"),
            ("<version>3.2.0</version><scope>compile", "<version>3.1.0</version><scope>compile"),
            ("<scope>import</scope>", "<scope>compile</scope>"),
        ):
            with self.subTest(field=old), self.assertRaises(ValueError):
                self.assertIn(old, self.xml)
                self.pom.write_text(self.xml.replace(old, new, 1), encoding="utf-8")
                verify_compose_native_metadata(self.library, self.version)

    def test_native_variants_require_their_dependencies_and_file_digests(self) -> None:
        for index, variant in enumerate(self.variants):
            with self.subTest(variant=index), self.assertRaises(ValueError):
                variants = deepcopy(self.variants)
                if "dependencies" in variant:
                    variants[index]["dependencies"] = [
                        dep for dep in variant["dependencies"] if dep["group"] != "androidx.compose.foundation"
                    ]
                else:
                    variants[index]["files"][0]["sha256"] = "0" * 64
                self.write_module(variants)
                verify_compose_native_metadata(self.library, self.version)


class ComposeNativeInputsTest(unittest.TestCase):
    def setUp(self) -> None:
        scratch = tempfile.TemporaryDirectory()
        self.addCleanup(scratch.cleanup)
        self.root = Path(scratch.name)
        self.staged: dict[str, Path] = {}
        for module in (CORE, COMPANION):
            archive = self.root / f"{module}.aar"
            archive.write_bytes(module.encode())
            self.staged[module] = archive
        self.lines: list[str] = []
        for scope in ("releaseCompileClasspath", "releaseRuntimeClasspath"):
            for module, archive in self.staged.items():
                self.lines.append(f"{scope}\tmobi.parchment\t{module}\t{VERSION}\t{archive}")
            self.lines.append(f"{scope}\tandroidx.compose.ui\tui-android\t1.13.1\tunused")
            self.lines.append(f"{scope}\tandroidx.compose.runtime\truntime-android\t1.13.1\tunused")
            self.lines.append(f"{scope}\tandroidx.compose.foundation\tfoundation-android\t1.13.1\tunused")
            self.lines.append(f"{scope}\tandroidx.compose.foundation\tfoundation-layout-android\t1.13.1\tunused")
        self.lines.append("releaseRuntimeClasspath\tandroidx.compose.runtime\truntime-saveable-android\t1.13.1\tunused")

    def test_fresh_inputs_require_staged_aars_and_foundation(self) -> None:
        verify_inputs(self.lines, self.staged)
        without_foundation = [line for line in self.lines if "foundation-android" not in line]
        with self.assertRaisesRegex(ValueError, "Missing"):
            verify_inputs(without_foundation, self.staged)

    def test_forbidden_dependencies_fail_in_both_scopes(self) -> None:
        forbidden = (
            ("androidx.recyclerview", "recyclerview", "RecyclerView"),
            ("androidx.paging", "paging-common-android", "Paging"),
            ("mobi.parchment", "parchment-adpf", "Parchment"),
            ("mobi.parchment", "parchment-recyclerview", "Parchment"),
            ("mobi.parchment", "parchment-compose", "Parchment"),
        )
        for scope in ("releaseCompileClasspath", "releaseRuntimeClasspath"):
            for group, module, label in forbidden:
                row = f"{scope}\t{group}\t{module}\t{VERSION}\tunused"
                with self.subTest(scope=scope, module=module), self.assertRaisesRegex(ValueError, label):
                    verify_inputs(self.lines + [row], self.staged)

    def test_changed_bytes_fail_even_with_matching_coordinates(self) -> None:
        wrong = self.root / "wrong.aar"
        wrong.write_bytes(b"different-bytes")
        mutated = [self.lines[0].replace(str(self.staged[CORE]), str(wrong))] + self.lines[1:]
        with self.assertRaisesRegex(ValueError, "bytes"):
            verify_inputs(mutated, self.staged)

    @patch("verify_compose_native_consumer.gradle", side_effect=InterruptedError)
    def test_consume_supplies_only_requested_metadata_format(self, gradle_mock) -> None:
        for archive in self.staged.values():
            for suffix in (".module", ".pom"):
                archive.with_suffix(suffix).write_bytes((archive.stem + suffix).encode())
        for mode, suffix in (("metadata", ".module"), ("pom", ".pom")):
            project = self.root / mode
            with self.subTest(mode=mode):
                with self.assertRaises(InterruptedError):
                    consume(project, self.staged, True, mode)
                gradle_mock.assert_called_with(project, True, "recordInputs", "assembleRelease")
                for name, archive in self.staged.items():
                    directory = project / "consumer-maven/mobi/parchment" / name / VERSION
                    self.assertEqual(
                        {p.name: p.read_bytes() for p in directory.iterdir()},
                        {p.name: p.read_bytes() for p in (archive, archive.with_suffix(suffix))},
                    )

    @patch("verify_compose_native_consumer.gradle")
    def test_consume_rejects_missing_metadata_and_invalid_modes(self, gradle_mock) -> None:
        for mode, other in (("metadata", ".pom"), ("pom", ".module")):
            for archive in self.staged.values():
                archive.with_suffix(other).write_bytes(b"other")
            with self.subTest(mode=mode), self.assertRaises(FileNotFoundError):
                consume(self.root / mode, self.staged, True, mode)
            for archive in self.staged.values():
                archive.with_suffix(other).unlink()
        for folder, mode in (("unknown", "unknown"), ("pom", "metadata"), ("metadata", "pom")):
            with self.subTest(folder=folder, mode=mode), self.assertRaisesRegex(ValueError, "mode"):
                consume(self.root / folder, self.staged, True, mode)
        with self.assertRaisesRegex(ValueError, "artifacts"):
            consume(self.root / "metadata", {CORE: self.staged[CORE]}, True, "metadata")
        gradle_mock.assert_not_called()


class ComposeNativePayloadAndGraphTest(unittest.TestCase):
    def setUp(self) -> None:
        scratch = tempfile.TemporaryDirectory()
        self.addCleanup(scratch.cleanup)
        self.root = Path(scratch.name)

    def check_payload(self, entries: dict[str, bytes | str]) -> None:
        library = self.root / f"{COMPANION}-release.aar"
        library.write_bytes(make_zip(entries))
        verify_payload(library)

    def test_valid_payload_passes_and_mutations_fail(self) -> None:
        entries = synthetic_payload()
        self.check_payload(entries)
        with self.assertRaisesRegex(ValueError, "resource"):
            self.check_payload(entries | {"R.txt": "int id extra 0x0\n"})
        with self.assertRaisesRegex(ValueError, "metadata"):
            self.check_payload(entries | {PROPERTIES: AAR_SETTINGS.replace("MinorSdk=1", "MinorSdk=0")})
        with self.assertRaisesRegex(ValueError, "SDK requirements"):
            self.check_payload(entries | {"AndroidManifest.xml": MANIFEST.replace("24", "21")})
        with self.assertRaisesRegex(ValueError, "manifest"):
            self.check_payload(entries | {"AndroidManifest.xml": MANIFEST.replace("lazy", "other")})
        with self.assertRaisesRegex(ValueError, "manifest"):
            self.check_payload(entries | {"AndroidManifest.xml": MANIFEST.replace(".library", "")})
        jar = synthetic_classes()
        for bad_owner in (
            "mobi/parchment/compose/lazy/UnexpectedProbe",
            "mobi/parchment/widget/adapterview/SplitPackageLeak",
            "other/ForeignLeak",
            "mobi/parchment/compose/GalleryKt",
        ):
            bad_jar = jar | {bad_owner + ".class": _class_bytes(bad_owner, 0x21)}
            with self.subTest(bad_owner=bad_owner), self.assertRaises(ValueError):
                self.check_payload(entries | {"classes.jar": make_zip(bad_jar)})
        empty_meta = synthetic_classes() | {f"META-INF/{COMPANION}.kotlin_module": b""}
        with self.assertRaisesRegex(ValueError, "Empty Kotlin metadata"):
            self.check_payload(entries | {"classes.jar": make_zip(empty_meta)})

    def test_optional_baseline_profile_proguard_and_lint_jar_are_validated(self) -> None:
        sample_class = sorted(REQUIRED_PUBLIC_CLASSES["compose-native"])[0]
        lint_registry = "mobi.parchment.lint.ParchmentIssueRegistry"
        valid_lint = make_zip(
            {
                "META-INF/services/com.android.tools.lint.client.api.IssueRegistry": f"{lint_registry}\n",
                f"{lint_registry.replace('.', '/')}.class": _class_bytes(lint_registry.replace(".", "/"), 0x21),
            }
        )
        entries = synthetic_payload()
        self.check_payload(
            entries
            | {
                "baseline-prof.txt": f"# Baseline rules\nL{sample_class};\nHSPLmobi/parchment/compose/lazy/**;->*(**)V\n",
                "startup-prof.txt": f"L{sample_class};\n",
                "lint.jar": valid_lint,
            }
        )

        for bad_profile in (
            b"",
            b"not-valid-hrf\n",
            b"Landroidx/compose/foundation/Lazy;\n",
            b"Lmobi/parchment/compose/lazy/DeletedClassKt;\n",
            f"HSPL{sample_class};->nonExistentMethod()V\n".encode(),
        ):
            with self.subTest(bad_profile=bad_profile), self.assertRaises(ValueError):
                self.check_payload(entries | {"baseline-prof.txt": bad_profile})

        with self.assertRaises(ValueError):
            self.check_payload(entries | {"proguard.txt": b""})
        with self.assertRaises(ValueError):
            self.check_payload(entries | {"lint.jar": b"not-a-zip"})
        with self.assertRaises(ValueError):
            self.check_payload(entries | {"stray.txt": b"unexpected"})

    def test_sibling_zero_foundation_boundary_detects_leaks(self) -> None:
        verify_sibling_zero_foundation()
        consumers = self.root / "checks/consumers"
        consumers.mkdir(parents=True)
        (consumers / "compose.tsv").write_text("api\tandroidx.compose.ui:ui-android:1.13.1\tui.aar\n", encoding="utf-8")
        (consumers / "coroutines.tsv").write_text("api\tmobi.parchment:parchment:0.0.0\tp.aar\n", encoding="utf-8")
        with patch("verify_compose_native_consumer.ROOT", self.root):
            verify_sibling_zero_foundation()
            (consumers / "compose.tsv").write_text(
                "api\tandroidx.compose.foundation:foundation-android:1.13.1\tfoundation.aar\n",
                encoding="utf-8",
            )
            with self.assertRaisesRegex(ValueError, "Foundation leak"):
                verify_sibling_zero_foundation()

    def test_expected_graph_handles_compile_api_runtime_and_metadata_only(self) -> None:
        meta = expected_graph("metadata")
        pom = expected_graph("pom")
        self.assertIn(("releaseCompileClasspath", "androidx.compose", "compose-bom", "2026.12.00"), meta["components"])
        self.assertNotIn(("releaseCompileClasspath", "androidx.compose", "compose-bom", "2026.12.00"), pom["components"])
        self.assertIn(("releaseCompileClasspath", "androidx.annotation", "annotation-jvm", "1.9.1"), meta["components"])
        self.assertNotIn(("releaseRuntimeClasspath", "androidx.annotation", "annotation-jvm", "1.9.1"), meta["components"])
        self.assertIn(("releaseRuntimeClasspath", "androidx.annotation", "annotation-jvm", "1.10.0"), meta["components"])
        with self.assertRaisesRegex(ValueError, "mode"):
            expected_graph("invalid")

    def test_stage_rejects_mismatched_release_aar_bytes(self) -> None:
        with (
            patch("verify_compose_native_consumer.ROOT", self.root),
            patch("verify_compose_native_consumer.gradle") as gradle,
            patch("verify_compose_native_consumer.verify_compose_native_metadata") as metadata,
            patch("verify_compose_native_consumer.verify_payload"),
            patch("verify_compose_native_consumer.verify_sources"),
            patch("verify_compose_native_consumer.verify_sibling_zero_foundation"),
        ):
            repo = self.root / "repo"
            staged = repo / "mobi/parchment" / COMPANION / VERSION / f"{COMPANION}-{VERSION}.aar"
            release = self.root / "compose-native/build/outputs/aar" / f"{COMPANION}-release.aar"
            original = self.root / "compose-native/build/intermediates/aar/release/bundleReleaseAar" / release.name
            for path in (staged, release, original):
                path.parent.mkdir(parents=True)
                ReleasePackagingTest.write_aar(path, {"A.class": b"bytecode"}, compress=path == original)
            stage(repo, True)
            flags = (f"-Dmaven.repo.local={repo}", f"-PVERSION_NAME={VERSION}")
            self.assertEqual(gradle.call_args_list, [
                call(self.root, True, *flags, ":library:publishToMavenLocal"),
                call(self.root / "examples/compose", True, *flags, ":parchment-compose-native:publishToMavenLocal"),
            ])
            metadata.assert_called_once_with(staged)
            staged.write_bytes(b"stale-bytes")
            with self.assertRaisesRegex(ValueError, "differs"):
                stage(repo, True)

    def test_verify_sources_requires_exact_kotlin_sources(self) -> None:
        source_dir = self.root / "compose-native/src/main/java/mobi/parchment/compose/lazy"
        source_dir.mkdir(parents=True)
        source_file = source_dir / "Sample.kt"
        source_file.write_bytes(b"package mobi.parchment.compose.lazy\n")
        archive = self.root / "sources.jar"
        rel = "mobi/parchment/compose/lazy/Sample.kt"
        archive.write_bytes(make_zip({"META-INF/MANIFEST.MF": b"Manifest-Version: 1.0\n", rel: source_file.read_bytes()}))
        with patch("verify_compose_native_consumer.ROOT", self.root):
            verify_sources(archive)
            archive.write_bytes(make_zip({"META-INF/MANIFEST.MF": b"Manifest-Version: 1.0\n", rel: b"mutated"}))
            with self.assertRaisesRegex(ValueError, "differs"):
                verify_sources(archive)

    def test_verify_reader_matches_mangled_and_unmangled_invocations(self) -> None:
        lines = []
        for idx, (owner, fn) in enumerate(sorted(REQUIRED_READER_CALLS)):
            if fn.startswith("Lazy") or fn == "ParchmentParallaxStage":
                symbol = f'{owner}."{fn}-aB1_c2D":()V'
            else:
                symbol = f"{owner}.{fn}:()V"
            lines.append(f"  {idx * 4}: invokestatic  #{idx + 1} // Method mobi/parchment/compose/lazy/{symbol}")
        full_disasm = "\n".join(lines)
        dummy = self.root / "reader.aar"
        with patch("verify_compose_native_consumer.disassemble", return_value=full_disasm):
            verify_reader(dummy, "metadata")
        for drop_idx in range(len(lines)):
            truncated = "\n".join(lines[:drop_idx] + lines[drop_idx + 1 :])
            with (
                self.subTest(dropped=lines[drop_idx]),
                patch("verify_compose_native_consumer.disassemble", return_value=truncated),
                self.assertRaisesRegex(ValueError, "lacks calls"),
            ):
                verify_reader(dummy, "metadata")


if __name__ == "__main__":
    unittest.main()
