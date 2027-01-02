"""Bridge, core AAR cross-check, and classfile parser tests for Maven archive checks."""

import hashlib
import json
import os
from pathlib import Path
import struct
import unittest
from unittest import mock
from zipfile import ZipFile

from check_maven_archives import (
    _parse_classfile,
    check_built,
    check_publication,
    check_resolved_archives,
    public_pages_from_aar,
)
from check_maven_archives_test import _MavenDocsFixtureMixin, _class_bytes, _utf8


class MavenArchivesBridgeTest(_MavenDocsFixtureMixin, unittest.TestCase):
    def test_bridge_publication_and_resolved_archives_fail_loudly_when_core_aar_missing(self):
        repo_root = self.root / "repo"
        java_dir = repo_root / "recyclerview/src/main/java/mobi/parchment/widget/adapterview"
        java_dir.mkdir(parents=True)
        bridge_src = "public class RecyclerParallaxView {}"
        (java_dir / "RecyclerParallaxView.java").write_text(bridge_src, encoding="utf-8")
        (repo_root / "recyclerview/consumer-rules.pro").write_text(
            "-keep class mobi.parchment.** { *; }\n", encoding="utf-8"
        )

        m2 = self.root / "m2"
        bridge_dir = m2 / "mobi/parchment/parchment-recyclerview/3.0.0"
        bridge_prefix = bridge_dir / "parchment-recyclerview-3.0.0"
        bridge_aar = self._write_aar(
            Path(f"{bridge_prefix}.aar"),
            {
                "mobi/parchment/widget/adapterview/RecyclerParallaxView.class": _class_bytes(
                    "mobi/parchment/widget/adapterview/RecyclerParallaxView", 0x0001
                )
            },
        )
        bridge_sources = Path(f"{bridge_prefix}-sources.jar")
        with ZipFile(bridge_sources, "w") as jar:
            jar.writestr("mobi/parchment/widget/adapterview/RecyclerParallaxView.java", bridge_src)

        bridge_docs = dict(self.documents)
        bridge_docs["index.html"] = bridge_docs["index.html"].replace(
            "Parchment 3.0.0 API", "Parchment RecyclerView 3.0.0 API"
        )
        bridge_docs[self.base + "RecyclerParallaxView.html"] = '<a href="ParallaxOptions.html"></a>'
        bridge_docs[self.base + "ParallaxOptions.html"] = ""
        bridge_docs[self.base + "gridpatternview/PatternLayoutManager.html"] = (
            '<span id="setPatternChapterStarts(kotlin.Array)"></span>'
        )
        bridge_javadoc = self._write_docs_zip(Path(f"{bridge_prefix}-javadoc.jar"), bridge_docs)

        module_json = {
            "variants": [
                {
                    "attributes": {"org.gradle.docstype": "sources"},
                    "files": [
                        {
                            "url": bridge_sources.name,
                            "sha256": hashlib.sha256(bridge_sources.read_bytes()).hexdigest(),
                        }
                    ],
                },
                {
                    "attributes": {"org.gradle.docstype": "javadoc"},
                    "files": [
                        {
                            "url": bridge_javadoc.name,
                            "sha256": hashlib.sha256(bridge_javadoc.read_bytes()).hexdigest(),
                        }
                    ],
                },
            ]
        }
        Path(f"{bridge_prefix}.module").write_text(json.dumps(module_json), encoding="utf-8")

        with mock.patch("check_maven_archives.published_dokka_bookmarks", return_value=[]):
            with self.assertRaisesRegex(ValueError, "Missing core AAR"):
                check_resolved_archives(
                    "recyclerview",
                    "3.0.0",
                    bridge_aar,
                    bridge_sources,
                    bridge_javadoc,
                    repo_root=repo_root,
                )
            cwd_check = Path.cwd()
            try:
                os.chdir(repo_root)
                with self.assertRaisesRegex(ValueError, "Missing core AAR"):
                    check_publication("recyclerview", bridge_prefix)
            finally:
                os.chdir(cwd_check)

    def test_parse_classfile_handles_jdk21_constant_pool_members_attributes_and_errors(self):
        slots = []

        def add_entry(raw, two_slot=False):
            slots.append(raw)
            idx = len(slots)
            if two_slot:
                slots.append(None)
            return idx

        def add_utf8(text):
            return add_entry(_utf8(text))

        def add_class(name):
            return add_entry(struct.pack(">BH", 7, add_utf8(name)))

        super_idx = add_class("java/lang/Object")
        iface_idx = add_class("java/io/Serializable")
        utf8_sample = add_utf8("sample")
        utf8_desc = add_utf8("()V")
        utf8_field = add_utf8("VALUE")
        utf8_int_desc = add_utf8("I")
        utf8_cv = add_utf8("ConstantValue")
        utf8_code = add_utf8("Code")
        utf8_source = add_utf8("SourceFile")
        utf8_source_val = add_utf8("Modern.java")
        int_idx = add_entry(struct.pack(">Bi", 3, 42))
        add_entry(struct.pack(">Bf", 4, 3.5))
        add_entry(struct.pack(">Bq", 5, 1234567890123), two_slot=True)
        add_entry(struct.pack(">Bd", 6, 2.718281828), two_slot=True)
        add_entry(struct.pack(">BH", 8, utf8_sample))
        nat_idx = add_entry(struct.pack(">BHH", 12, utf8_sample, utf8_desc))
        add_entry(struct.pack(">BHH", 9, super_idx, nat_idx))
        methodref_idx = add_entry(struct.pack(">BHH", 10, super_idx, nat_idx))
        add_entry(struct.pack(">BHH", 11, iface_idx, nat_idx))
        add_entry(struct.pack(">BBH", 15, 6, methodref_idx))
        add_entry(struct.pack(">BH", 16, utf8_desc))
        add_entry(struct.pack(">BHH", 17, 0, nat_idx))
        add_entry(struct.pack(">BHH", 18, 0, nat_idx))
        add_entry(struct.pack(">BH", 19, add_utf8("mobi.parchment")))
        add_entry(struct.pack(">BH", 20, add_utf8("mobi/parchment")))

        this_idx = add_class("mobi/parchment/Modern$Nested")
        outer_idx = add_class("mobi/parchment/Modern")
        inner_name_idx = add_utf8("Nested")
        inner_attr_name = add_utf8("InnerClasses")

        out = bytearray(struct.pack(">IHHH", 0xCAFEBABE, 0, 65, len(slots) + 1))
        for entry in slots:
            if entry is not None:
                out.extend(entry)
        out.extend(struct.pack(">HHHHH", 0x0001, this_idx, super_idx, 1, iface_idx))
        out.extend(struct.pack(">H", 1))
        out.extend(struct.pack(">HHHH", 0x0019, utf8_field, utf8_int_desc, 1))
        out.extend(struct.pack(">HIH", utf8_cv, 2, int_idx))
        out.extend(struct.pack(">H", 1))
        out.extend(struct.pack(">HHHH", 0x0001, utf8_sample, utf8_desc, 1))
        out.extend(struct.pack(">HI4s", utf8_code, 4, b"\x00\x00\x00\x00"))
        out.extend(struct.pack(">H", 2))
        out.extend(struct.pack(">HIH", utf8_source, 2, utf8_source_val))
        inner_payload = struct.pack(">HHHHH", 1, this_idx, outer_idx, inner_name_idx, 0x0009)
        out.extend(struct.pack(">HI", inner_attr_name, len(inner_payload)))
        out.extend(inner_payload)

        internal_name, access_flags, inners = _parse_classfile(bytes(out))
        self.assertEqual(internal_name, "mobi/parchment/Modern$Nested")
        self.assertEqual(access_flags, 0x0001)
        self.assertEqual(
            inners,
            [("mobi/parchment/Modern$Nested", "mobi/parchment/Modern", "Nested", 0x0009)],
        )

        pub = 0x0001
        synth = 0x1000
        aar = self._write_aar(
            self.root / "synth.aar",
            {
                "mobi/parchment/Modern.class": _class_bytes("mobi/parchment/Modern", pub),
                "mobi/parchment/Modern$Nested.class": bytes(out),
                "mobi/parchment/SynthTop.class": _class_bytes("mobi/parchment/SynthTop", pub | synth),
                "mobi/parchment/Modern$SynthNested.class": _class_bytes(
                    "mobi/parchment/Modern$SynthNested",
                    pub | synth,
                    [
                        (
                            "mobi/parchment/Modern$SynthNested",
                            "mobi/parchment/Modern",
                            "SynthNested",
                            pub | synth,
                        )
                    ],
                ),
            },
        )
        self.assertEqual(
            public_pages_from_aar(aar),
            {"mobi/parchment/Modern.html", "mobi/parchment/Modern.Nested.html"},
        )

        with self.assertRaisesRegex(ValueError, "Invalid Java classfile header"):
            _parse_classfile(struct.pack(">IHHH", 0xDEADBEEF, 0, 65, 1))

        with self.assertRaisesRegex(ValueError, "Unsupported constant pool tag 2"):
            _parse_classfile(struct.pack(">IHHHB", 0xCAFEBABE, 0, 65, 2, 2))

    def test_check_resolved_archives_and_check_built_end_to_end(self):
        repo_root = self.root / "workspace"
        (repo_root / "gradle.properties").parent.mkdir(parents=True)
        (repo_root / "gradle.properties").write_text("VERSION_NAME=3.0.0\n", encoding="utf-8")

        core_java_dir = repo_root / "library/src/main/java/mobi/parchment/widget/adapterview/justifiedgridview"
        core_java_dir.mkdir(parents=True)
        core_src = "public class JustifiedGridView {}"
        (core_java_dir / "JustifiedGridView.java").write_text(core_src, encoding="utf-8")

        bridge_java_dir = repo_root / "recyclerview/src/main/java/mobi/parchment/widget/adapterview"
        bridge_java_dir.mkdir(parents=True)
        bridge_src = "public class RecyclerParallaxView {}"
        (bridge_java_dir / "RecyclerParallaxView.java").write_text(bridge_src, encoding="utf-8")
        for mod in ("library", "recyclerview"):
            (repo_root / mod / "consumer-rules.pro").write_text(
                "-keep class mobi.parchment.** { *; }\n", encoding="utf-8"
            )

        core_classes = {
            "mobi/parchment/widget/adapterview/justifiedgridview/JustifiedGridView.class": _class_bytes(
                "mobi/parchment/widget/adapterview/justifiedgridview/JustifiedGridView", 0x0001
            ),
            "mobi/parchment/widget/adapterview/ParallaxOptions.class": _class_bytes(
                "mobi/parchment/widget/adapterview/ParallaxOptions", 0x0001
            ),
            "mobi/parchment/widget/adapterview/ParallaxOptions$Builder.class": _class_bytes(
                "mobi/parchment/widget/adapterview/ParallaxOptions$Builder",
                0x0001,
                [
                    (
                        "mobi/parchment/widget/adapterview/ParallaxOptions$Builder",
                        "mobi/parchment/widget/adapterview/ParallaxOptions",
                        "Builder",
                        0x0009,
                    )
                ],
            ),
        }
        bridge_classes = {
            "mobi/parchment/widget/adapterview/RecyclerParallaxView.class": _class_bytes(
                "mobi/parchment/widget/adapterview/RecyclerParallaxView", 0x0001
            ),
        }

        core_docs = dict(self.documents)
        core_docs[self.base + "ParallaxOptions.html"] = ""
        bridge_docs = dict(core_docs)
        bridge_docs["index.html"] = bridge_docs["index.html"].replace(
            "Parchment 3.0.0 API", "Parchment RecyclerView 3.0.0 API"
        )
        bridge_docs[self.base + "RecyclerParallaxView.html"] = '<a href="ParallaxOptions.html"></a>'
        bridge_docs[self.base + "gridpatternview/PatternLayoutManager.html"] = (
            '<span id="setPatternChapterStarts(kotlin.Array)"></span>'
        )

        self._write_aar(repo_root / "library/build/outputs/aar/library-release.aar", core_classes)
        self._write_docs_zip(repo_root / "library/build/libs/library-javadoc.jar", core_docs)
        self._write_aar(repo_root / "recyclerview/build/outputs/aar/recyclerview-release.aar", bridge_classes)
        self._write_docs_zip(repo_root / "recyclerview/build/libs/recyclerview-javadoc.jar", bridge_docs)

        m2 = self.root / "staged"
        core_aar = self._write_aar(m2 / "mobi/parchment/parchment/3.0.0/parchment-3.0.0.aar", core_classes)
        core_sources = m2 / "mobi/parchment/parchment/3.0.0/parchment-3.0.0-sources.jar"
        with ZipFile(core_sources, "w") as jar:
            jar.writestr(
                "mobi/parchment/widget/adapterview/justifiedgridview/JustifiedGridView.java", core_src
            )
        core_javadoc = self._write_docs_zip(
            m2 / "mobi/parchment/parchment/3.0.0/parchment-3.0.0-javadoc.jar", core_docs
        )

        bridge_aar = self._write_aar(
            m2 / "mobi/parchment/parchment-recyclerview/3.0.0/parchment-recyclerview-3.0.0.aar",
            bridge_classes,
        )
        bridge_sources = m2 / "mobi/parchment/parchment-recyclerview/3.0.0/parchment-recyclerview-3.0.0-sources.jar"
        with ZipFile(bridge_sources, "w") as jar:
            jar.writestr("mobi/parchment/widget/adapterview/RecyclerParallaxView.java", bridge_src)
        bridge_javadoc = self._write_docs_zip(
            m2 / "mobi/parchment/parchment-recyclerview/3.0.0/parchment-recyclerview-3.0.0-javadoc.jar",
            bridge_docs,
        )

        with mock.patch("check_maven_archives.published_dokka_bookmarks", return_value=[]):
            check_built("library", repo_root=repo_root)
            check_built("recyclerview", repo_root=repo_root)
            core_count = check_resolved_archives(
                "library", "3.0.0", core_aar, core_sources, core_javadoc, repo_root=repo_root
            )
            bridge_count = check_resolved_archives(
                "recyclerview", "3.0.0", bridge_aar, bridge_sources, bridge_javadoc, repo_root=repo_root
            )
            self.assertGreater(bridge_count, core_count)

            broken_bridge_docs = dict(bridge_docs)
            del broken_bridge_docs[self.base + "ParallaxOptions.Builder.html"]
            broken_javadoc = self._write_docs_zip(self.root / "broken-bridge-javadoc.jar", broken_bridge_docs)
            with self.assertRaisesRegex(ValueError, "ParallaxOptions.Builder.html"):
                check_resolved_archives(
                    "recyclerview", "3.0.0", bridge_aar, bridge_sources, broken_javadoc, repo_root=repo_root
                )

            (repo_root / "library/build/outputs/aar/library-release.aar").unlink()
            with self.assertRaisesRegex(ValueError, "Missing core AAR"):
                check_built("recyclerview", repo_root=repo_root)
