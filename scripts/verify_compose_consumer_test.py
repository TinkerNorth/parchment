"""Check that consumer verification catches missing, swapped, and stale artifacts."""

from copy import deepcopy
import hashlib
import io
import json
from pathlib import Path
import tempfile
import tomllib
import unittest
from unittest.mock import call, patch
from zipfile import ZipFile

from verify_compose_consumer import (
    VERSION, consume, consume_apk, main, stage, verify_compose_metadata, verify_coroutines, verify_inputs,
    verify_library, verify_reader, verify_sources,
)


class ComposeInputsTest(unittest.TestCase):
    def setUp(self):
        scratch = tempfile.TemporaryDirectory()
        self.addCleanup(scratch.cleanup)
        self.root = Path(scratch.name)
        self.staged = {}
        for module in ("parchment", "parchment-compose"):
            archive = self.root / (module + ".aar")
            archive.write_bytes(module.encode())
            self.staged[module] = archive
        self.lines = []
        for scope in ("releaseCompileClasspath", "releaseRuntimeClasspath"):
            for module, archive in self.staged.items():
                self.lines.append(f"{scope}\tmobi.parchment\t{module}\t{VERSION}\t{archive}")
            self.lines.append(f"{scope}\tandroidx.compose.ui\tui-android\t1\tunused")
            self.lines.append(f"{scope}\tandroidx.compose.runtime\truntime-android\t1\tunused")
        self.lines.append("releaseRuntimeClasspath\tandroidx.compose.runtime\truntime-saveable-android\t1\tunused")

    def test_fresh_inputs_resolve_both_staged_artifacts(self):
        verify_inputs(self.lines, self.staged)

    @patch.dict("os.environ", {"ORG_GRADLE_PROJECT_pomOnly": "false"})
    @patch("verify_compose_consumer.gradle", side_effect=InterruptedError)
    def test_readers_receive_only_the_requested_metadata_and_exact_aars(self, gradle):
        for archive in self.staged.values():
            for suffix in (".module", ".pom"):
                archive.with_suffix(suffix).write_bytes((archive.stem + suffix).encode())
        for mode, suffix in (("metadata", ".module"), ("pom", ".pom")):
            project = self.root / mode
            with self.subTest(mode=mode):
                with self.assertRaises(InterruptedError):
                    consume(project, self.staged, True, mode)
                gradle.assert_called_with(project, True, "recordInputs", "assembleRelease")
                for name, archive in self.staged.items():
                    directory = project / "consumer-maven/mobi/parchment" / name / VERSION
                    expected = (archive, archive.with_suffix(suffix))
                    self.assertEqual(
                        {p.name: p.read_bytes() for p in directory.glob("*")},
                        {p.name: p.read_bytes() for p in expected},
                    )

    @patch("verify_compose_consumer.gradle")
    def test_missing_metadata_cannot_fall_back_to_the_other_format(self, gradle):
        for mode, other in (("metadata", ".pom"), ("pom", ".module")):
            with self.subTest(mode=mode):
                for archive in self.staged.values():
                    archive.with_suffix(other).write_bytes(b"available")
                with self.assertRaisesRegex(FileNotFoundError, "parchment"):
                    consume(self.root / mode, self.staged, True, mode)
                for archive in self.staged.values():
                    archive.with_suffix(other).unlink()
        gradle.assert_not_called()

    @patch("verify_compose_consumer.gradle")
    def test_unknown_or_mismatched_reader_mode_cannot_run_gradle(self, gradle):
        for directory, mode in (("unknown", "unknown"), ("pom", "metadata"), ("metadata", "pom")):
            with self.subTest(directory=directory, mode=mode), self.assertRaisesRegex(ValueError, "mode"):
                consume(self.root / directory, self.staged, True, mode)
        gradle.assert_not_called()

    @patch("verify_compose_consumer.gradle", side_effect=InterruptedError)
    def test_coroutines_projects_only_see_the_requested_module_and_format(self, gradle):
        staged = {"parchment": self.staged["parchment"], "parchment-coroutines": self.root / "coroutines.aar"}
        for archive in staged.values():
            for suffix in (".aar", ".module", ".pom"):
                archive.with_suffix(suffix).write_bytes((archive.stem + suffix).encode())
        for compiler in ("bundled", "current"):
            for mode, suffix in (("metadata", ".module"), ("pom", ".pom")):
                project = self.root / compiler / mode
                with self.subTest(compiler=compiler, mode=mode), self.assertRaises(InterruptedError):
                    consume(project, staged, True, mode, compiler)
                gradle.assert_called_with(project, True, "recordInputs", "assembleRelease")
                repository = project / "consumer-maven/mobi/parchment"
                self.assertEqual({path.name for path in repository.iterdir()}, staged.keys())
                for name, archive in staged.items():
                    directory = repository / name / VERSION
                    self.assertEqual(
                        {p.name: p.read_bytes() for p in directory.iterdir()},
                        {p.name: p.read_bytes() for p in (archive, archive.with_suffix(suffix))},
                    )

    @patch("verify_compose_consumer.gradle")
    def test_wrong_compiler_directory_or_compose_artifact_fails_before_gradle(self, gradle):
        staged = {"parchment": self.staged["parchment"], "parchment-coroutines": self.root / "coroutines.aar"}
        for folder, compiler in (("bundled", "other"), ("bundled", "current")):
            with self.subTest(folder=folder, compiler=compiler), self.assertRaisesRegex(ValueError, "compiler"):
                consume(self.root / folder / "metadata", staged, True, "metadata", compiler)
        with self.assertRaisesRegex(ValueError, "artifacts"):
            consume(self.root / "current/metadata", self.staged, True, "metadata", "current")
        gradle.assert_not_called()

    def test_missing_duplicate_wrong_version_and_foreign_inputs_fail(self):
        for index, line in enumerate(self.lines):
            with self.subTest(missing=line), self.assertRaises(ValueError):
                verify_inputs(self.lines[:index] + self.lines[index + 1:], self.staged)
        first = self.lines[0]
        for bad in (first.replace(VERSION, "older"), first.replace("parchment\t", "other\t")):
            with self.subTest(changed=bad), self.assertRaises(ValueError):
                verify_inputs([bad] + self.lines[1:], self.staged)
        with self.assertRaises(ValueError):
            verify_inputs(self.lines + [first], self.staged)

    def test_unrequested_recycler_dependency_fails(self):
        for scope in ("releaseCompileClasspath", "releaseRuntimeClasspath"):
            row = f"{scope}\tandroidx.recyclerview\trecyclerview\t1\tunused"
            with self.subTest(scope=scope), self.assertRaisesRegex(ValueError, "RecyclerView"):
                verify_inputs(self.lines + [row], self.staged)

    def test_example_and_test_dependencies_fail_in_both_scopes(self):
        extras = (
            ("androidx.paging", "paging-common-android", "Paging"),
            ("androidx.compose.foundation", "foundation", "Foundation"),
            ("androidx.compose.foundation", "foundation-android", "Foundation"),
        )
        for scope in ("releaseCompileClasspath", "releaseRuntimeClasspath"):
            for group, name, label in extras:
                row = f"{scope}\t{group}\t{name}\t1\tunused"
                with self.subTest(scope=scope, name=name), self.assertRaisesRegex(ValueError, label):
                    verify_inputs(self.lines + [row], self.staged)

    def test_layout_primitives_do_not_imply_full_foundation(self):
        row = "releaseRuntimeClasspath\tandroidx.compose.foundation\tfoundation-layout-android\t1\tunused"
        verify_inputs(self.lines + [row], self.staged)

    def test_changed_bytes_fail_even_at_matching_coordinates(self):
        wrong = self.root / "wrong.aar"
        wrong.write_bytes(b"another release")
        first = self.lines[0].replace(str(self.staged["parchment"]), str(wrong))
        with self.assertRaisesRegex(ValueError, "bytes"):
            verify_inputs([first] + self.lines[1:], self.staged)


class StagedArchivesTest(unittest.TestCase):
    def test_each_staged_companion_must_match_the_release_output(self):
        root = Path(self.enterContext(tempfile.TemporaryDirectory()))
        self.enterContext(patch("verify_compose_consumer.ROOT", root))
        mocks = {}
        for function in (
            "gradle", "verify_payload", "verify_library", "verify_compose_metadata",
            "verify_coroutines", "verify_coroutines_metadata",
        ):
            mocks[function] = self.enterContext(patch(f"verify_compose_consumer.{function}"))
        repository = root / "repository"
        for module in ("compose", "coroutines"):
            name = f"parchment-{module}"
            output = root / module / "build/outputs/aar" / f"{name}-release.aar"
            staged = repository / "mobi/parchment" / name / VERSION / f"{name}-{VERSION}.aar"
            for path in (output, staged):
                path.parent.mkdir(parents=True)
                path.write_bytes(name.encode())
        artifacts = stage(repository, True)
        flags = (f"-Dmaven.repo.local={repository}", f"-PVERSION_NAME={VERSION}")
        self.assertEqual(mocks["gradle"].call_args_list, [
            call(root, True, *flags, ":library:publishToMavenLocal"),
            call(root / "examples/compose", True, *flags,
                 ":parchment-compose:publishToMavenLocal", ":parchment-coroutines:publishToMavenLocal"),
        ])
        mocks["verify_compose_metadata"].assert_called_once_with(artifacts["parchment-compose"])
        mocks["verify_coroutines_metadata"].assert_called_once_with(artifacts["parchment-coroutines"])
        for module in ("compose", "coroutines"):
            name = f"parchment-{module}"
            artifacts[name].write_bytes(b"wrong release")
            with self.subTest(module=module), self.assertRaisesRegex(ValueError, module):
                stage(repository, True)
            artifacts[name].write_bytes(name.encode())


class ArchiveFixture(unittest.TestCase):
    def setUp(self):
        scratch = tempfile.TemporaryDirectory()
        self.addCleanup(scratch.cleanup)
        self.root = Path(scratch.name)
        self.library = self.root / "test.aar"
        self.layouts = set()

    def write_aar(self, names, omit_layout=None):
        output = io.BytesIO()
        with ZipFile(output, "w") as jar:
            for name in names:
                jar.writestr(name, b"fixture")
        with ZipFile(self.library, "w") as aar:
            aar.writestr("classes.jar", output.getvalue())
            for layout in self.layouts - {omit_layout}:
                aar.writestr(layout, b"layout")

    def write_sources(self, entries, manifest=b"Manifest-Version: 1.0\n"):
        with ZipFile(self.root / "test-sources.jar", "w") as jar:
            jar.writestr("META-INF/MANIFEST.MF", manifest)
            for name, content in entries:
                jar.writestr(name, content)


class CompanionSourcesTest(ArchiveFixture):
    modules = ("compose", "coroutines")

    def setUp(self):
        super().setUp()
        self.enterContext(patch("verify_compose_consumer.ROOT", self.root))
        self.archive = self.root / "test-sources.jar"
        self.source = ("pkg/Host.kt", b"package pkg\n")
        for module in self.modules:
            path = self.root / module / "src/main/kotlin" / self.source[0]
            path.parent.mkdir(parents=True)
            path.write_bytes(self.source[1])

    def test_gradle_manifest_and_empty_directories_are_allowed(self):
        self.write_sources([self.source, ("META-INF/", b""), ("pkg/", b"")], b"Manifest-Version: 1.0\r\n\r\n")
        for module in self.modules:
            with self.subTest(module=module):
                verify_sources(self.archive, module)

    def test_extra_files_and_nonempty_directories_fail(self):
        for name in ("pkg/Host.class", "pkg/Test.java", "META-INF/services/demo", "extra.jar", "pkg/"):
            self.write_sources([self.source, (name, b"binary")])
            for module in self.modules:
                with self.subTest(module=module, name=name), self.assertRaises(ValueError):
                    verify_sources(self.archive, module)

    def test_malformed_directory_names_fail_even_when_empty(self):
        for name in ("/pkg/", "./pkg/", "pkg/../", "pkg//", "pkg\\other/", "C:/pkg/"):
            self.write_sources([self.source, (name, b"")])
            for module in self.modules:
                with self.subTest(module=module, name=name), self.assertRaises(ValueError):
                    verify_sources(self.archive, module)

    def test_manifest_cannot_hide_extra_content(self):
        self.write_sources([self.source], b"Manifest-Version: 1.0\r\n\r\nPK\x03\x04")
        for module in self.modules:
            with self.subTest(module=module), self.assertRaises(ValueError):
                verify_sources(self.archive, module)

    def test_duplicate_directory_or_manifest_fails(self):
        for name in ("pkg/", "META-INF/MANIFEST.MF"):
            with self.assertWarnsRegex(UserWarning, "Duplicate name"):
                self.write_sources([self.source, ("pkg/", b""), (name, b"")])
            for module in self.modules:
                with self.subTest(module=module, name=name), self.assertRaisesRegex(ValueError, "Duplicate"):
                    verify_sources(self.archive, module)


def _synthetic_reader_classfile(
    invokestatic_targets,
    *,
    decoy_strings=(),
):
    """Build a valid JVMS v61 classfile whose Code attribute invokes each (owner, name, desc) via invokestatic."""
    import struct as _struct

    pool = []

    def add_utf8(text):
        raw = text.encode("utf-8")
        pool.append(_struct.pack(">BH", 1, len(raw)) + raw)
        return len(pool)

    def add_class(internal_name):
        idx = add_utf8(internal_name)
        pool.append(_struct.pack(">BH", 7, idx))
        return len(pool)

    def add_nat(name, desc):
        n_idx = add_utf8(name)
        d_idx = add_utf8(desc)
        pool.append(_struct.pack(">BHH", 12, n_idx, d_idx))
        return len(pool)

    def add_methodref(owner, name, desc):
        c_idx = add_class(owner)
        nt_idx = add_nat(name, desc)
        pool.append(_struct.pack(">BHH", 10, c_idx, nt_idx))
        return len(pool)

    def add_string(text):
        u_idx = add_utf8(text)
        pool.append(_struct.pack(">BH", 8, u_idx))
        return len(pool)

    this_cls = add_class("probe/shelf/ReaderKt")
    super_cls = add_class("java/lang/Object")
    code_attr_name = add_utf8("Code")
    m_name = add_utf8("Reader")
    m_desc = add_utf8("()V")

    bytecode = bytearray()
    for owner, name, desc in invokestatic_targets:
        ref = add_methodref(owner, name, desc)
        bytecode.append(0xB8)  # invokestatic
        bytecode.extend(_struct.pack(">H", ref))
    for decoy in decoy_strings:
        s_ref = add_string(decoy)
        bytecode.append(0x13)  # ldc_w
        bytecode.extend(_struct.pack(">H", s_ref))
        bytecode.append(0x57)  # pop
    # Include a sipush with 0xB8 payload and a return to ensure non-instruction bytes cannot spoof invokestatic.
    bytecode.extend(b"\x11\xb8\x01\x57\xb1")

    code_payload = (
        _struct.pack(">HHI", 4, 1, len(bytecode))
        + bytes(bytecode)
        + _struct.pack(">HH", 0, 0)
    )
    method_bytes = (
        _struct.pack(">HHHH", 0x0009, m_name, m_desc, 1)
        + _struct.pack(">HI", code_attr_name, len(code_payload))
        + code_payload
    )

    out = bytearray(_struct.pack(">IHHH", 0xCAFEBABE, 0, 61, len(pool) + 1))
    for entry in pool:
        out.extend(entry)
    out.extend(_struct.pack(">HHHH", 0x0031, this_cls, super_cls, 0))  # flags, this, super, 0 ifaces
    out.extend(_struct.pack(">H", 0))  # 0 fields
    out.extend(_struct.pack(">H", 1))  # 1 method
    out.extend(method_bytes)
    out.extend(_struct.pack(">H", 0))  # 0 class attributes
    return bytes(out)


class ReaderDescriptorTest(unittest.TestCase):
    def setUp(self):
        scratch = tempfile.TemporaryDirectory()
        self.addCleanup(scratch.cleanup)
        self.root = Path(scratch.name)

    def _write_reader_aar(self, classfile_bytes):
        jar_buf = io.BytesIO()
        with ZipFile(jar_buf, "w") as jar:
            jar.writestr("probe/shelf/ReaderKt.class", classfile_bytes)
        aar_path = self.root / "reader.aar"
        with ZipFile(aar_path, "w") as aar:
            aar.writestr("classes.jar", jar_buf.getvalue())
        return aar_path

    def test_extract_invokestatic_calls_handles_real_javac_bytecode_and_default_bridges(self):
        import os as _os
        import shutil as _shutil
        import subprocess as _subprocess
        from verify_compose_consumer import extract_invokestatic_calls, verify_expected_calls

        javac = None
        if _os.environ.get("JAVA_HOME"):
            candidate = Path(_os.environ["JAVA_HOME"]) / "bin" / "javac"
            if candidate.is_file():
                javac = str(candidate)
        if javac is None:
            javac = _shutil.which("javac")
        self.assertIsNotNone(javac, "javac is required to compile bytecode fixture")

        src_dir = self.root / "src"
        out_dir = self.root / "out"
        (src_dir / "mobi/parchment/compose").mkdir(parents=True)
        (src_dir / "probe/shelf").mkdir(parents=True)
        out_dir.mkdir()
        (src_dir / "mobi/parchment/compose/SampleKt.java").write_text(
            "package mobi.parchment.compose;\n"
            "public final class SampleKt {\n"
            "    public static int compute(long id, String label) { return label.length() + (int) id; }\n"
            "    public static void helper$default(int a, int b, int mask, Object unused) {}\n"
            "}\n",
            encoding="utf-8",
        )
        (src_dir / "probe/shelf/Caller.java").write_text(
            "package probe.shelf;\n"
            "import mobi.parchment.compose.SampleKt;\n"
            "public final class Caller {\n"
            "    public static int run(int mode) {\n"
            "        String decoy = \"invokestatic mobi/parchment/compose/FakeKt.fake:()V\";\n"
            "        int acc = decoy.length();\n"
            "        acc += 300;\n"
            "        switch (mode) {\n"
            "            case 0: acc += 1; break;\n"
            "            case 1: acc += SampleKt.compute(1L, \"a\"); break;\n"
            "            case 2: acc += 2; break;\n"
            "            default: break;\n"
            "        }\n"
            "        switch (mode) {\n"
            "            case 0: acc += 3; break;\n"
            "            case 100: SampleKt.helper$default(1, 0, 2, null); break;\n"
            "            default: break;\n"
            "        }\n"
            "        return acc;\n"
            "    }\n"
            "}\n",
            encoding="utf-8",
        )
        _subprocess.run(
            [
                javac,
                "-d",
                str(out_dir),
                str(src_dir / "mobi/parchment/compose/SampleKt.java"),
                str(src_dir / "probe/shelf/Caller.java"),
            ],
            check=True,
            capture_output=True,
            text=True,
        )
        calls = extract_invokestatic_calls((out_dir / "probe/shelf/Caller.class").read_bytes())
        expected = {
            "SampleKt.compute": "(JLjava/lang/String;)I",
            "SampleKt.helper$default": "(IIILjava/lang/Object;)V",
        }
        verify_expected_calls(calls, expected, owner_prefix="mobi/parchment/compose/", label="javac-test")
        self.assertNotIn("mobi/parchment/compose/FakeKt.fake:()V", calls)

        # Mutated parameter or return descriptor fails with clear mismatch diagnostic.
        with self.assertRaisesRegex(ValueError, "descriptor mismatch.*SampleKt.compute"):
            verify_expected_calls(
                calls,
                {"SampleKt.compute": "(ILjava/lang/String;)I"},
                owner_prefix="mobi/parchment/compose/",
                label="javac-test",
            )
        with self.assertRaisesRegex(ValueError, "descriptor mismatch.*SampleKt.helper\\$default"):
            verify_expected_calls(
                calls,
                {"SampleKt.helper$default": "(IILjava/lang/Object;)V"},
                owner_prefix="mobi/parchment/compose/",
                label="javac-test",
            )
        with self.assertRaisesRegex(ValueError, "lacks calls.*SampleKt.missing"):
            verify_expected_calls(
                calls,
                {"SampleKt.missing": "()V"},
                owner_prefix="mobi/parchment/compose/",
                label="javac-test",
            )

    def test_corrupt_or_truncated_classfile_raises_value_error(self):
        from verify_compose_consumer import extract_invokestatic_calls

        for bad in (b"", b"\xca\xfe\xba\xbe", b"not-a-classfile", _synthetic_reader_classfile([])[:-5]):
            with self.subTest(size=len(bad)), self.assertRaises(ValueError):
                extract_invokestatic_calls(bad)

    def test_verify_reader_enforces_exact_descriptors_and_allows_additive_c08_overloads(self):
        from check_companion_payloads import HOST_LAYOUTS
        from verify_compose_consumer import COMPOSE_READER_CALLS

        self.assertEqual(
            set(COMPOSE_READER_CALLS),
            {f"{name}Kt.{name}" for name in HOST_LAYOUTS} | {"ShelfStateKt.rememberShelfStateStore"},
        )

        all_targets = [
            (f"mobi/parchment/compose/{sym.split('.')[0]}", sym.split(".")[1], desc)
            for sym, desc in COMPOSE_READER_CALLS.items()
        ]
        # Include an additive C08 controller overload call to ensure forward compatibility.
        with_c08_extra = [
            *all_targets,
            (
                "mobi/parchment/compose/ParchmentListKt",
                "ParchmentList",
                "(JLandroid/widget/Adapter;Lmobi/parchment/compose/ParchmentListController;"
                "Landroidx/compose/ui/Modifier;Lmobi/parchment/compose/ParchmentItemCallbacks;"
                "Landroidx/compose/runtime/Composer;II)V",
            ),
        ]
        aar_ok = self._write_reader_aar(_synthetic_reader_classfile(with_c08_extra))
        verify_reader(aar_ok, "metadata")

        # Mutating ANY single Compose host descriptor (while keeping identical method name) fails!
        for index, (owner, name, desc) in enumerate(all_targets):
            mutated_desc = desc.replace("II)V", "I)V") if desc.endswith("II)V") else desc.replace("I)", "J)")
            mutated = list(all_targets)
            mutated[index] = (owner, name, mutated_desc)
            with self.subTest(mutated=f"{owner}.{name}"):
                aar_bad = self._write_reader_aar(_synthetic_reader_classfile(mutated))
                with self.assertRaisesRegex(ValueError, f"descriptor mismatch.*{name}"):
                    verify_reader(aar_bad, "metadata")


class CoroutinesArchiveTest(ArchiveFixture):
    def setUp(self):
        super().setUp()
        self.enterContext(patch("verify_compose_consumer.ROOT", self.root))
        self.filenames = {
            "mobi/parchment/coroutines/AsyncListAdapterAwaitKt.class",
            "mobi/parchment/coroutines/CheckedItemsFlowKt.class",
            "mobi/parchment/coroutines/ScrollAwaitKt.class",
            "mobi/parchment/coroutines/ViewportFlowKt.class",
            "mobi/parchment/coroutines/WorkingRangeEvent.class",
            "mobi/parchment/coroutines/WorkingRangeFlowKt.class",
            "META-INF/test.kotlin_module",
        }
        self.entries = {}
        for folder, file in (("java", "ScrollAwait.kt"), ("kotlin", "ViewportFlow.kt")):
            name = f"mobi/parchment/coroutines/{file}"
            source = self.root / "coroutines/src/main" / folder / name
            source.parent.mkdir(parents=True)
            source.write_bytes(name.encode())
            self.entries[name] = source.read_bytes()

    def test_coroutines_archive_needs_no_compose_layouts(self):
        self.write_aar(self.filenames)
        self.write_sources(self.entries.items())
        verify_coroutines(self.library)

    def test_missing_function_class_or_kotlin_metadata_fails(self):
        self.write_sources(self.entries.items())
        for missing in self.filenames:
            self.write_aar(self.filenames - {missing})
            with self.subTest(missing=missing), self.assertRaises(ValueError):
                verify_coroutines(self.library)

    def test_sources_match_both_kotlin_source_roots_exactly(self):
        self.write_aar(self.filenames)
        for name in self.entries:
            self.write_sources((key, data) for key, data in self.entries.items() if key != name)
            with self.subTest(missing=name), self.assertRaisesRegex(ValueError, "source"):
                verify_coroutines(self.library)
            self.write_sources((self.entries | {name: b"old"}).items())
            with self.subTest(stale=name), self.assertRaisesRegex(ValueError, "source"):
                verify_coroutines(self.library)
        self.write_sources((self.entries | {"Unexpected.kt": b"extra"}).items())
        with self.assertRaisesRegex(ValueError, "Unexpected.kt"):
            verify_coroutines(self.library)


class ComposeArchiveTest(ArchiveFixture):
    def setUp(self):
        super().setUp()
        self.filenames = [
            "mobi/parchment/compose/ShelfStateKt.class",
            "mobi/parchment/compose/ParchmentShelfKt.class",
            "mobi/parchment/compose/ParchmentListKt.class",
            "mobi/parchment/compose/ParchmentGridKt.class",
            "mobi/parchment/compose/ParchmentPatternGridKt.class",
            "mobi/parchment/compose/ParchmentMasonryGridKt.class",
            "mobi/parchment/compose/ParchmentJustifiedGridKt.class",
            "mobi/parchment/compose/ParchmentCarouselKt.class",
            "mobi/parchment/compose/ParchmentParallaxKt.class",
            "mobi/parchment/compose/CarouselStyle.class",
            "mobi/parchment/compose/ParallaxLayers.class",
            "META-INF/test.kotlin_module",
        ]
        self.layouts = set()

    def test_missing_bytecode_or_kotlin_metadata_fails(self):
        self.write_sources(self.checkout_sources().items())
        for missing in self.filenames:
            self.write_aar(set(self.filenames) - {missing})
            with self.subTest(missing=missing), self.assertRaisesRegex(ValueError, "Compose AAR"):
                verify_library(self.library)

    def test_duplicate_entries_in_either_archive_fail(self):
        self.write_sources(self.checkout_sources().items())
        for name in ("classes.jar", *self.layouts):
            with self.subTest(name=name):
                self.write_aar(self.filenames)
                with ZipFile(self.library, "a") as archive, self.assertWarnsRegex(UserWarning, "Duplicate name"):
                    archive.writestr(name, archive.read(name))
                with self.assertRaisesRegex(ValueError, "Duplicate"):
                    verify_library(self.library)
        with self.assertWarnsRegex(UserWarning, "Duplicate name"):
            self.write_aar([*self.filenames, self.filenames[0]])
        with self.assertRaisesRegex(ValueError, "Duplicate.*classes.jar"):
            verify_library(self.library)

    def test_corrupt_unused_entry_fails_before_resolution(self):
        self.write_sources(self.checkout_sources().items())
        with ZipFile(self.library, "a") as archive:
            archive.writestr("extra", b"original-payload")
        self.library.write_bytes(self.library.read_bytes().replace(b"original-payload", b"modified-payload"))
        with self.assertRaisesRegex(ValueError, "corrupt"):
            verify_library(self.library)

    @patch("verify_compose_consumer.subprocess.check_output", return_value="")
    def test_duplicate_reader_fails_before_javap(self, javap):
        with self.assertWarnsRegex(UserWarning, "Duplicate name"):
            self.write_aar(["probe/shelf/ReaderKt.class"] * 2)
        with self.assertRaisesRegex(ValueError, "Duplicate.*classes.jar"):
            verify_reader(self.library, "metadata")
        javap.assert_not_called()

    def test_programmatic_hosts_require_zero_xml_layouts(self):
        self.write_sources(self.checkout_sources().items())
        self.write_aar(self.filenames)
        verify_library(self.library)

    def checkout_sources(self):
        self.enterContext(patch("verify_compose_consumer.ROOT", self.root))
        self.write_aar(self.filenames)
        checkout = self.root / "compose/src"
        entries = {}
        for folder, name in (
            ("main/java", "mobi/parchment/compose/ShelfState.kt"),
            ("main/java", "mobi/parchment/compose/ParchmentShelf.kt"),
            ("main/kotlin", "other/NewHost.kt"),
            ("release/kotlin", "other/ReleaseOnly.kt"),
            ("release/java", "other/ReleaseHost.kt"),
            ("test/java", "other/UnitTest.kt"),
        ):
            source = checkout / folder / name
            source.parent.mkdir(parents=True, exist_ok=True)
            source.write_bytes(name.encode())
            if not folder.startswith("test/"):
                entries[name] = source.read_bytes()

        return entries

    def test_release_sources_have_exact_paths_and_bytes(self):
        entries = self.checkout_sources()
        self.write_sources(entries.items())
        verify_library(self.library)
        for name in entries:
            with self.subTest(stale=name):
                self.write_sources((entries | {name: b"old"}).items())
                with self.assertRaisesRegex(ValueError, "source"):
                    verify_library(self.library)
            with self.subTest(missing=name):
                self.write_sources((key, data) for key, data in entries.items() if key != name)
                with self.assertRaisesRegex(ValueError, "source"):
                    verify_library(self.library)

    def test_extra_or_duplicate_source_jar_entry_fails(self):
        entries = self.checkout_sources()
        self.write_sources((entries | {"Unexpected.kt": b"extra"}).items())
        with self.subTest(extra=True), self.assertRaisesRegex(ValueError, "Unexpected.kt"):
            verify_library(self.library)
        with self.assertWarnsRegex(UserWarning, "Duplicate name"):
            self.write_sources([*entries.items(), ("other/NewHost.kt", entries["other/NewHost.kt"])])
        with self.assertRaisesRegex(ValueError, "Duplicate"):
            verify_library(self.library)

    def test_checkout_collision_fails_even_when_jar_contains_one_copy(self):
        entries = self.checkout_sources()
        self.write_sources(entries.items())
        source = self.root / "compose/src/main/java/other/NewHost.kt"
        source.parent.mkdir(parents=True)
        source.write_bytes(b"another file")
        with self.assertRaisesRegex(ValueError, "Duplicate"):
            verify_library(self.library)

    def test_empty_source_tree_and_empty_jar_do_not_pass(self):
        self.write_aar(self.filenames)
        self.write_sources([])
        with patch("verify_compose_consumer.ROOT", self.root), self.assertRaisesRegex(ValueError, "source"):
            verify_library(self.library)

    def test_empty_android_project_does_not_count_as_a_consumer(self):
        self.write_aar([])
        with self.assertRaisesRegex(ValueError, "compiled"):
            verify_reader(self.library, "metadata")

    def test_compiled_reader_must_call_every_host_and_saver(self):
        from verify_compose_consumer import COMPOSE_READER_CALLS

        calls = set(COMPOSE_READER_CALLS)
        for missing in [None, *sorted(calls)]:
            targets = [
                (f"mobi/parchment/compose/{call.split('.')[0]}", call.split(".")[1], COMPOSE_READER_CALLS[call])
                for call in sorted(calls - {missing})
            ]
            decoys = (
                [f"invokestatic #17 // Method mobi/parchment/compose/{missing}:{COMPOSE_READER_CALLS[missing]}"]
                if missing is not None
                else []
            )
            class_bytes = _synthetic_reader_classfile(targets, decoy_strings=decoys)
            output = io.BytesIO()
            with ZipFile(output, "w") as jar:
                jar.writestr("probe/shelf/ReaderKt.class", class_bytes)
            with ZipFile(self.library, "w") as aar:
                aar.writestr("classes.jar", output.getvalue())
            for mode in ("metadata", "pom"):
                with self.subTest(mode=mode, missing=missing):
                    if missing is None:
                        verify_reader(self.library, mode)
                    else:
                        with self.assertRaisesRegex(ValueError, missing):
                            verify_reader(self.library, mode)


def pom_dependency(group, artifact, version, scope):
    version_tag = "" if version is None else f"<version>{version}</version>"
    return (
        f"<dependency><groupId>{group}</groupId><artifactId>{artifact}</artifactId>"
        f"{version_tag}<scope>{scope}</scope></dependency>"
    )


class KotlinMetadataFixture(unittest.TestCase):
    def write_publication(self, artifact, name, api, runtime, *, bom=None, version=VERSION):
        root = Path(self.enterContext(tempfile.TemporaryDirectory()))
        self.library = root / f"{artifact}-{version}.aar"
        self.sources = root / f"{artifact}-{version}-sources.jar"
        self.javadoc = root / f"{artifact}-{version}-javadoc.jar"
        self.library.write_bytes(b"compiled")
        self.sources.write_bytes(b"sources")
        with ZipFile(self.javadoc, "w") as docs:
            docs.writestr("index.html", f"<html><title>{artifact}</title></html>")
        self.pom = self.library.with_suffix(".pom")
        self.module = self.library.with_suffix(".module")
        self.component = {
            "group": "mobi.parchment", "module": artifact, "version": version,
            "attributes": {"org.gradle.status": "release"},
        }
        compile_deps = "".join(pom_dependency(*dep, "compile") for dep in api)
        runtime_deps = "".join(pom_dependency(*dep, "runtime") for dep in runtime)
        management = "" if bom is None else (
            '<dependencyManagement><dependencies><dependency>'
            '<groupId>androidx.compose</groupId><artifactId>compose-bom</artifactId>'
            f'<version>{bom}</version><type>pom</type><scope>import</scope>'
            '</dependency></dependencies></dependencyManagement>'
        )
        self.xml = (
            '<project xmlns="http://maven.apache.org/POM/4.0.0">'
            '<!-- do_not_remove: published-with-gradle-metadata -->'
            '<modelVersion>4.0.0</modelVersion>'
            f'<groupId>mobi.parchment</groupId><artifactId>{artifact}</artifactId>'
            f'<version>{version}</version><packaging>aar</packaging>'
            f'<name>{name}</name><description>{name} for Android</description>'
            '<url>https://github.com/TinkerNorth/parchment</url><inceptionYear>2014</inceptionYear>'
            '<licenses><license><name>The Apache Software License, Version 2.0</name>'
            '<url>https://www.apache.org/licenses/LICENSE-2.0.txt</url>'
            '<distribution>repo</distribution></license></licenses>'
            '<developers><developer><id>emir-hasanbegovic</id><name>Emir Hasanbegovic</name>'
            '<url>https://github.com/emir-hasanbegovic</url></developer></developers>'
            '<scm><connection>scm:git:git://github.com/TinkerNorth/parchment.git</connection>'
            '<developerConnection>scm:git:ssh://git@github.com/TinkerNorth/parchment.git</developerConnection>'
            '<url>https://github.com/TinkerNorth/parchment</url></scm>'
            f'{management}<dependencies>{compile_deps}{runtime_deps}</dependencies></project>'
        )
        self.pom.write_text(self.xml, encoding="utf-8")

        def entry(group, module, required):
            result = {"group": group, "module": module}
            if required is not None:
                result["version"] = {"requires": required}
            return result

        api_entries = [entry(*dep) for dep in api]
        if bom is not None:
            api_entries.insert(1, {
                "group": "androidx.compose", "module": "compose-bom", "version": {"requires": bom},
                "attributes": {"org.gradle.category": "platform"},
            })
        runtime_entries = [entry(*dep) for dep in runtime] + api_entries
        self.variants = [
            self._variant("Api", "java-api", self.library, api_entries),
            self._variant("Runtime", "java-runtime", self.library, runtime_entries),
            self._variant("Source", "java-runtime", self.sources),
            self._variant("Javadoc", "java-runtime", self.javadoc),
        ]
        self.write_module(self.variants)

    def _variant(self, kind, usage, artifact, dependencies=()):
        attributes = {"org.gradle.usage": usage, "org.gradle.dependency.bundling": "external"}
        if kind in ("Source", "Javadoc"):
            attributes.update({
                "org.gradle.category": "documentation",
                "org.gradle.docstype": "sources" if kind == "Source" else "javadoc",
            })
        else:
            attributes.update({"org.gradle.category": "library", "org.gradle.libraryelements": "aar"})
        entry = {
            "name": "releaseJavadocElements" if kind == "Javadoc" else f"releaseVariantRelease{kind}Publication",
            "attributes": attributes,
            "files": [{
                "name": artifact.name,
                "url": artifact.name,
                "size": artifact.stat().st_size,
                "sha256": hashlib.sha256(artifact.read_bytes()).hexdigest(),
                "sha512": hashlib.sha512(artifact.read_bytes()).hexdigest(),
            }],
        }
        if dependencies:
            entry["dependencies"] = deepcopy(dependencies)
        return entry

    def write_module(self, variants, component=None, version="1.1"):
        data = {
            "formatVersion": version,
            "component": self.component if component is None else component,
            "variants": variants,
        }
        self.module.write_text(json.dumps(data), encoding="utf-8")


class ComposeMetadataTest(KotlinMetadataFixture):
    def setUp(self):
        catalog = Path(__file__).resolve().parents[1] / "gradle/libs.versions.toml"
        self.versions = tomllib.loads(catalog.read_text(encoding="utf-8"))["versions"]
        self.write_publication(
            "parchment-compose", "Parchment Compose",
            [
                ("mobi.parchment", "parchment", VERSION),
                ("androidx.compose.runtime", "runtime", None),
                ("androidx.compose.ui", "ui", None),
                ("org.jetbrains.kotlin", "kotlin-stdlib", self.versions["kotlin"]),
            ],
            [
                ("androidx.compose.runtime", "runtime-saveable", None),
                ("androidx.core", "core", self.versions["androidxCore"]),
                ("androidx.customview", "customview-poolingcontainer", self.versions["poolingContainer"]),
            ],
            bom=self.versions["composeBom"],
        )

    def reject_variants(self, variants, pattern=None):
        self.write_module(variants)
        if pattern is None:
            with self.assertRaises(ValueError):
                verify_compose_metadata(self.library)
        else:
            with self.assertRaisesRegex(ValueError, pattern):
                verify_compose_metadata(self.library)

    def test_valid_compose_metadata_passes(self):
        verify_compose_metadata(self.library)

    def test_all_publication_files_are_required(self):
        for path in (self.pom, self.module, self.library, self.sources, self.javadoc):
            with self.subTest(file=path.name):
                original = path.read_bytes()
                path.unlink()
                try:
                    with self.assertRaises(FileNotFoundError):
                        verify_compose_metadata(self.library)
                finally:
                    path.write_bytes(original)

    def test_central_pom_fields_and_gradle_marker_are_required(self):
        for old, new in (
            ("<!-- do_not_remove: published-with-gradle-metadata -->", ""),
            ("<modelVersion>4.0.0", "<modelVersion>4.0.1"),
            ("<name>Parchment Compose", "<name>Parchment Coroutines"),
            ("<description>Parchment Compose for Android</description>", "<description/>"),
            ("</description>", "<other/></description>"),
            ("https://github.com/TinkerNorth/parchment", "https://example.org"),
            ("<inceptionYear>2014</inceptionYear>", ""),
            ("The Apache Software License, Version 2.0", "wrong license"),
            ("<distribution>repo</distribution>", ""),
            ("<id>emir-hasanbegovic</id>", "<id/>"),
            ("<name>Emir Hasanbegovic</name>", "<name/>"),
            ("<url>https://github.com/emir-hasanbegovic</url>", ""),
            ("<developerConnection>", "<url>extra</url><developerConnection>"),
            ("scm:git:ssh:", "scm:wrong:"),
            ("</project>", "<profiles/></project>"),
        ):
            with self.subTest(old=old), self.assertRaises(ValueError):
                self.assertIn(old, self.xml)
                self.pom.write_text(self.xml.replace(old, new, 1), encoding="utf-8")
                verify_compose_metadata(self.library)

    def test_javadoc_requires_real_html_even_when_the_metadata_digest_matches(self):
        for content in (b"", b"<html><title>parchment-coroutines</title></html>"):
            with self.subTest(content=content):
                with ZipFile(self.javadoc, "w") as docs:
                    docs.writestr("index.html", content)
                self.variants[3] = self._variant("Javadoc", "java-runtime", self.javadoc)
                self.reject_variants(self.variants, "index.html")

    def test_rejects_ambiguous_or_redirected_module_metadata(self):
        for field in ("available-at", "dependencyConstraints", "capabilities"):
            with self.subTest(field=field):
                variants = deepcopy(self.variants)
                variants[0][field] = [{"group": "elsewhere"}]
                self.reject_variants(variants)
        self.write_module(self.variants)
        with self.assertRaises(ValueError):
            self.module.write_text(
                self.module.read_text(encoding="utf-8").replace(
                    '"formatVersion":', '"formatVersion": "invalid", "formatVersion":', 1,
                ),
                encoding="utf-8",
            )
            verify_compose_metadata(self.library)

    def test_pom_coordinates_packaging_bom_and_dependency_scopes(self):
        saveable = (
            '<dependency><groupId>androidx.compose.runtime</groupId>'
            '<artifactId>runtime-saveable</artifactId><scope>runtime</scope></dependency>'
        )
        runtime_dep = (
            '<dependency><groupId>androidx.compose.runtime</groupId>'
            '<artifactId>runtime</artifactId><scope>compile</scope></dependency>'
        )
        for old, new in (
            ("mobi.parchment", "wrong.group"),
            ("parchment-compose", "other"),
            (f"<version>{VERSION}</version><packaging>", "<version>9.9.9</version><packaging>"),
            ("<packaging>aar</packaging>", "<packaging>jar</packaging>"),
            (self.versions["composeBom"], "2020.01.00"),
            ("<type>pom</type><scope>import</scope>", "<type>jar</type><scope>import</scope>"),
            (saveable, saveable.replace("runtime</scope>", "compile</scope>")),
            (runtime_dep, runtime_dep.replace("compile</scope>", "runtime</scope>")),
            (saveable, ""),
            (runtime_dep, runtime_dep.replace("</dependency>", "<optional>true</optional></dependency>")),
        ):
            with self.subTest(old=old, new=new):
                self.pom.write_text(self.xml.replace(old, new, 1), encoding="utf-8")
                with self.assertRaises(ValueError):
                    verify_compose_metadata(self.library)

    def test_pom_and_module_reject_foundation_recyclerview_and_paging_dependencies(self):
        forbidden = (
            ("androidx.compose.foundation", "foundation", "Foundation"),
            ("androidx.compose.foundation", "foundation-android", "Foundation"),
            ("androidx.recyclerview", "recyclerview", "RecyclerView"),
            ("androidx.paging", "paging-common-android", "Paging"),
        )
        for group, artifact, label in forbidden:
            dep_xml = (
                f"<dependency><groupId>{group}</groupId><artifactId>{artifact}</artifactId>"
                "<version>1.0.0</version><scope>runtime</scope></dependency>"
            )
            with self.subTest(target="pom", dep=f"{group}:{artifact}"):
                self.pom.write_text(
                    self.xml.replace("</dependencies></project>", dep_xml + "</dependencies></project>", 1),
                    encoding="utf-8",
                )
                with self.assertRaisesRegex(ValueError, label):
                    verify_compose_metadata(self.library)
            self.pom.write_text(self.xml, encoding="utf-8")

            for variant_index in (0, 1):
                with self.subTest(target="module", variant=variant_index, dep=f"{group}:{artifact}"):
                    variants = deepcopy(self.variants)
                    variants[variant_index]["dependencies"].append(
                        {"group": group, "module": artifact, "version": {"requires": "1.0.0"}}
                    )
                    self.reject_variants(variants, label)

    def test_module_variants_attributes_scopes_and_digests(self):
        # Wrong component identity or formatVersion
        for key in self.component:
            with self.subTest(component_key=key), self.assertRaises(ValueError):
                self.write_module(self.variants, self.component | {key: "wrong"})
                verify_compose_metadata(self.library)
        with self.subTest(formatVersion="2.0"), self.assertRaises(ValueError):
            self.write_module(self.variants, version="2.0")
            verify_compose_metadata(self.library)

        # Missing or duplicate variants, wrong attributes, and mismatched file hashes
        for index, entry in enumerate(self.variants):
            with self.subTest(missing_variant=index):
                self.reject_variants(self.variants[:index] + self.variants[index + 1:])
            with self.subTest(duplicate_variant=index):
                self.reject_variants([*self.variants, entry])
            kind = "org.gradle.docstype" if index >= 2 else "org.gradle.libraryelements"
            for attr in ("org.gradle.category", "org.gradle.usage", "org.gradle.dependency.bundling", kind):
                with self.subTest(variant=index, attr=attr):
                    variants = deepcopy(self.variants)
                    variants[index]["attributes"][attr] = "wrong"
                    self.reject_variants(variants)
            for key, value in (
                ("name", "wrong"), ("url", "wrong"), ("size", 0), ("sha256", "0" * 64), ("sha512", "0" * 128),
            ):
                with self.subTest(variant=index, file_key=key):
                    variants = deepcopy(self.variants)
                    variants[index]["files"][0][key] = value
                    self.reject_variants(variants)

        # runtime-saveable leaking onto java-api compile variant fails
        with self.subTest(scope="saveable on java-api"):
            variants = deepcopy(self.variants)
            variants[0]["dependencies"].append({"group": "androidx.compose.runtime", "module": "runtime-saveable"})
            self.reject_variants(variants)

        # Missing platform attribute on compose-bom fails
        with self.subTest(bom="missing platform attribute"):
            variants = deepcopy(self.variants)
            del variants[0]["dependencies"][1]["attributes"]
            self.reject_variants(variants)


class ComposeApkConsumerTest(unittest.TestCase):
    def setUp(self):
        scratch = tempfile.TemporaryDirectory()
        self.addCleanup(scratch.cleanup)
        self.root = Path(scratch.name)
        self.staged = {}
        for module in ("parchment", "parchment-compose"):
            archive = self.root / f"{module}-{VERSION}.aar"
            archive.write_bytes(module.encode())
            archive.with_suffix(".module").write_bytes(f"{module}.module".encode())
            archive.with_suffix(".pom").write_bytes(f"{module}.pom".encode())
            self.staged[module] = archive

    @patch("verify_compose_consumer.check_compose_apk.verify_apk")
    @patch("verify_compose_consumer.gradle")
    def test_consume_apk_copies_fixture_builds_debug_apk_and_verifies_purity(self, gradle, verify_apk):
        project = self.root / "compose-apk/metadata"
        with patch("builtins.print"):
            consume_apk(project, self.staged, True, "metadata")

        gradle.assert_called_once_with(project, True, "assembleDebug")
        verify_apk.assert_called_once_with(project / "build/outputs/apk/debug/reader-debug.apk")
        self.assertTrue((project / "build.gradle.kts").is_file())
        self.assertTrue((project / "settings.gradle.kts").is_file())
        self.assertTrue((project / "gradle.properties").is_file())
        self.assertTrue((project / "gradle/libs.versions.toml").is_file())
        self.assertFalse((project / "gradle/compose.versions.toml").exists())
        self.assertTrue((project / "src/main/AndroidManifest.xml").is_file())
        self.assertTrue((project / "src/main/java/probe/shelf/apk/ShelfProbeActivity.kt").is_file())
        self.assertFalse((project / "record-inputs.gradle.kts").exists())
        for name, archive in self.staged.items():
            directory = project / "consumer-maven/mobi/parchment" / name / VERSION
            self.assertEqual(
                {p.name: p.read_bytes() for p in directory.iterdir()},
                {p.name: p.read_bytes() for p in (archive, archive.with_suffix(".module"))},
            )

    @patch("verify_compose_consumer.check_compose_apk.verify_apk")
    @patch("verify_compose_consumer.gradle")
    def test_consume_apk_rejects_bad_mode_artifacts_or_missing_metadata(self, gradle, verify_apk):
        for directory, mode in (("unknown", "unknown"), ("pom", "metadata"), ("metadata", "pom")):
            with self.subTest(directory=directory, mode=mode), self.assertRaisesRegex(ValueError, "mode"):
                consume_apk(self.root / directory, self.staged, True, mode)

        wrong = {"parchment": self.staged["parchment"], "parchment-coroutines": self.root / "coroutines.aar"}
        with self.assertRaisesRegex(ValueError, "artifacts"):
            consume_apk(self.root / "bad-artifacts/metadata", wrong, True, "metadata")

        self.staged["parchment"].with_suffix(".module").unlink()
        with self.assertRaises(FileNotFoundError):
            consume_apk(self.root / "missing-module/metadata", self.staged, True, "metadata")

        gradle.assert_not_called()
        verify_apk.assert_not_called()

    def test_main_runs_compose_apk_consumer_after_library_consumers(self):
        staged = {
            "parchment": self.root / "parchment.aar",
            "parchment-compose": self.root / "parchment-compose.aar",
            "parchment-coroutines": self.root / "parchment-coroutines.aar",
        }
        with patch("verify_compose_consumer.stage", return_value=staged) as mock_stage, patch(
            "verify_compose_consumer.consume"
        ) as mock_consume, patch("verify_compose_consumer.consume_apk") as mock_consume_apk:
            main(["--offline"])

        mock_stage.assert_called_once()
        self.assertEqual(mock_consume.call_count, 6)
        mock_consume_apk.assert_called_once()
        apk_project, apk_staged, apk_offline, apk_mode = mock_consume_apk.call_args.args
        self.assertEqual((apk_project.parent.name, apk_project.name), ("compose-apk", "metadata"))
        self.assertEqual(apk_staged, {"parchment": staged["parchment"], "parchment-compose": staged["parchment-compose"]})
        self.assertTrue(apk_offline)
        self.assertEqual(apk_mode, "metadata")
