"""Archive, sources, and bytecode descriptor tests for Compose & Coroutines consumer verification."""

from __future__ import annotations

import io
import os
from pathlib import Path
import shutil
import struct
import subprocess
import tempfile
import unittest
from unittest.mock import patch
from zipfile import ZipFile

from check_companion_payloads import HOST_LAYOUTS
from verify_compose_consumer import (
    COMPOSE_READER_CALLS,
    extract_invokestatic_calls,
    verify_coroutines,
    verify_expected_calls,
    verify_library,
    verify_reader,
    verify_sources,
)
from verify_compose_consumer_test import ArchiveFixture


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


def _synthetic_reader_classfile(invokestatic_targets, *, decoy_strings=()):
    """Build a valid JVMS v61 classfile whose Code attribute invokes each (owner, name, desc) via invokestatic."""
    pool = []

    def add_utf8(text):
        raw = text.encode("utf-8")
        pool.append(struct.pack(">BH", 1, len(raw)) + raw)
        return len(pool)

    def add_class(internal_name):
        idx = add_utf8(internal_name)
        pool.append(struct.pack(">BH", 7, idx))
        return len(pool)

    def add_nat(name, desc):
        n_idx = add_utf8(name)
        d_idx = add_utf8(desc)
        pool.append(struct.pack(">BHH", 12, n_idx, d_idx))
        return len(pool)

    def add_methodref(owner, name, desc):
        c_idx = add_class(owner)
        nt_idx = add_nat(name, desc)
        pool.append(struct.pack(">BHH", 10, c_idx, nt_idx))
        return len(pool)

    def add_string(text):
        u_idx = add_utf8(text)
        pool.append(struct.pack(">BH", 8, u_idx))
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
        bytecode.extend(struct.pack(">H", ref))
    for decoy in decoy_strings:
        s_ref = add_string(decoy)
        bytecode.append(0x13)  # ldc_w
        bytecode.extend(struct.pack(">H", s_ref))
        bytecode.append(0x57)  # pop
    bytecode.extend(b"\x11\xb8\x01\x57\xb1")

    code_payload = (
        struct.pack(">HHI", 4, 1, len(bytecode))
        + bytes(bytecode)
        + struct.pack(">HH", 0, 0)
    )
    method_bytes = (
        struct.pack(">HHHH", 0x0009, m_name, m_desc, 1)
        + struct.pack(">HI", code_attr_name, len(code_payload))
        + code_payload
    )

    out = bytearray(struct.pack(">IHHH", 0xCAFEBABE, 0, 61, len(pool) + 1))
    for entry in pool:
        out.extend(entry)
    out.extend(struct.pack(">HHHH", 0x0031, this_cls, super_cls, 0))
    out.extend(struct.pack(">H", 0))
    out.extend(struct.pack(">H", 1))
    out.extend(method_bytes)
    out.extend(struct.pack(">H", 0))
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
        javac = None
        if os.environ.get("JAVA_HOME"):
            candidate = Path(os.environ["JAVA_HOME"]) / "bin" / "javac"
            if candidate.is_file():
                javac = str(candidate)
        if javac is None:
            javac = shutil.which("javac")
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
        subprocess.run(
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
        for bad in (b"", b"\xca\xfe\xba\xbe", b"not-a-classfile", _synthetic_reader_classfile([])[:-5]):
            with self.subTest(size=len(bad)), self.assertRaises(ValueError):
                extract_invokestatic_calls(bad)

    def test_verify_reader_enforces_exact_descriptors_and_allows_additive_c08_overloads(self):
        self.assertEqual(
            set(COMPOSE_READER_CALLS),
            {f"{name}Kt.{name}" for name in HOST_LAYOUTS} | {"ShelfStateKt.rememberShelfStateStore"},
        )

        all_targets = [
            (f"mobi/parchment/compose/{sym.split('.')[0]}", sym.split(".")[1], desc)
            for sym, desc in COMPOSE_READER_CALLS.items()
        ]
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
        calls = set(COMPOSE_READER_CALLS)
        for missing in [None, *sorted(calls)]:
            targets = [
                (f"mobi/parchment/compose/{sym.split('.')[0]}", sym.split(".")[1], COMPOSE_READER_CALLS[sym])
                for sym in sorted(calls - {missing})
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
