import hashlib
import io
import json
import os
from pathlib import Path
import struct
import tempfile
import unittest
from unittest import mock
from zipfile import ZipFile

from check_maven_archives import (
    Page,
    _parse_classfile,
    archive,
    check_built,
    check_docs,
    check_link,
    check_publication,
    check_resolved_archives,
    check_sources,
    public_pages_from_aar,
    published_dokka_bookmarks,
)


def _utf8(text):
    raw = text.encode("utf-8")
    return struct.pack(">BH", 1, len(raw)) + raw


def _class_bytes(internal_name, access_flags, inner_entries=()):
    """Build a minimal valid JVMS classfile with optional InnerClasses attribute."""
    pool = []

    def add_utf8(value):
        pool.append(_utf8(value))
        return len(pool)

    def add_class(name):
        name_idx = add_utf8(name)
        pool.append(struct.pack(">BH", 7, name_idx))
        return len(pool)

    this_idx = add_class(internal_name)
    super_idx = add_class("java/lang/Object")
    attrs = bytearray()
    attr_count = 0
    if inner_entries:
        attr_name = add_utf8("InnerClasses")
        inner_buf = bytearray(struct.pack(">H", len(inner_entries)))
        for inner_cls, outer_cls, inner_name, inner_flags in inner_entries:
            inner_idx = add_class(inner_cls) if inner_cls else 0
            outer_idx = add_class(outer_cls) if outer_cls else 0
            name_idx = add_utf8(inner_name) if inner_name else 0
            inner_buf.extend(struct.pack(">HHHH", inner_idx, outer_idx, name_idx, inner_flags))
        attrs.extend(struct.pack(">HI", attr_name, len(inner_buf)))
        attrs.extend(inner_buf)
        attr_count = 1

    out = bytearray(struct.pack(">IHHH", 0xCAFEBABE, 0, 52, len(pool) + 1))
    for entry in pool:
        out.extend(entry)
    # access_flags, this_class, super_class, interfaces=0, fields=0, methods=0, attrs=attr_count
    out.extend(struct.pack(">HHHHHHH", access_flags, this_idx, super_idx, 0, 0, 0, attr_count))
    out.extend(attrs)
    return bytes(out)


class MavenArchivesTest(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.root = Path(temporary.name)
        self.prefix = self.root / "parchment-3.0.0"
        self.base = "mobi/parchment/widget/adapterview/"
        self.grid = self.base + "justifiedgridview/JustifiedGridView.html"
        self.documents = {
            "index.html": '<title>Parchment 3.0.0 API</title><a href="overview-tree.html"></a>'
                          '<a href="index-files/index-1.html"></a><a href="search.html"></a>',
            "allclasses.html": "",
            "deprecated.html": "",
            "overview-tree.html": "",
            "index-files/index-1.html": "",
            "search.html": "",
            self.base + "package-summary.html": "",
            self.grid: '<a href="../AbstractAdapterView.html#setMultiSelectEnabled(boolean)"></a>'
                       '<span id="JustifiedGridView(android.content.Context)"></span>',
            self.base + "AbstractAdapterView.html": '<section id="setMultiSelectEnabled(boolean)"></section>',
            self.base + "AsyncListAdapter.html": (
                '<section class="detail" id="getStableId(T)">'
                '<h3 id="getStableId(java.lang.Object)">getStableId</h3>'
                '<span id="getStableId(Object)"></span></section>'
                '<section class="detail" id="areContentsTheSame(T,T)">'
                '<h3 id="areContentsTheSame(java.lang.Object,java.lang.Object)">areContentsTheSame</h3>'
                '<span id="areContentsTheSame(Object,Object)"></span></section>'
                '<section class="detail" id="getChangePayload(T,T)">'
                '<h3 id="getChangePayload(java.lang.Object,java.lang.Object)">getChangePayload</h3>'
                '<span id="getChangePayload(Object,Object)"></span></section>'
            ),
            self.base + "ItemContentAdapter.html": (
                '<section class="detail" id="prepareItemContent(K,android.os.CancellationSignal)">'
                '<h3 id="prepareItemContent(java.lang.Object,android.os.CancellationSignal)">prepareItemContent</h3>'
                '<span id="prepareItemContent(Object,android.os.CancellationSignal)"></span></section>'
                '<section class="detail" id="bindPreparedItem(int,android.view.View,android.view.ViewGroup,V)">'
                '<h3 id="bindPreparedItem(int,android.view.View,android.view.ViewGroup,java.lang.Object)">bindPreparedItem</h3>'
                '<span id="bindPreparedItem(int,android.view.View,android.view.ViewGroup,Object)"></span></section>'
            ),
            self.base + "ParallaxOptions.Builder.html": '<span id="ParallaxOptions.Builder()"></span>',
            self.base + "ParallaxSceneMap.html": (
                '<span id="ParallaxSceneMap(kotlin.Array,kotlin.Array)"></span>'
                '<span id="byPosition(kotlin.Array)"></span>'
            ),
            self.base + "IncrementalAdapter.html": (
                '<span id="notifyItemRangeChanged(int,int,Object)"></span>'
                '<span id="getView(int,android.view.View,android.view.ViewGroup,Object)"></span>'
            ),
            self.base + "SectionAdapter.html": (
                '<span id="getView(int,android.view.View,android.view.ViewGroup,Object)"></span>'
            ),
            self.base + "ScrollItemState.html": '<span id="equals(Object)"></span>',
            self.base + "ViewportState.html": '<span id="equals(Object)"></span>',
            self.base + "SectionScrubber.Section.html": (
                '<span id="SectionScrubber.Section(long,java.lang.String,int)"></span>'
            ),
            self.base + "gridpatternview/GridPatternView.html": (
                '<span id="setPatternChapterStarts(kotlin.Array)"></span>'
            ),
            self.base + "gridpatternview/SectionLayout.html": (
                '<span id="mosaic(kotlin.Array)"></span>'
            ),
        }
        package = self.base.rstrip("/").replace("/", ".")
        self.indices = {
            "package": [{"l": package}],
            "type": [{"p": package, "l": "AbstractAdapterView"}],
            "member": [{"p": package, "c": "AbstractAdapterView", "l": "setMultiSelectEnabled(boolean)"}],
            "tag": [],
        }

    def write_jar(self, kind, files):
        path = Path(f"{self.prefix}-{kind}.jar")
        with ZipFile(path, "w") as jar:
            for name, contents in files.items():
                jar.writestr(name, contents)
        return path

    def verify_docs(self, bridge=False, public_pages=None, extra_bookmarks=()):
        for kind, entries in self.indices.items():
            self.documents[f"{kind}-search-index.js"] = f"{kind}SearchIndex = {json.dumps(entries)};update();"
        with ZipFile(self.write_jar("javadoc", self.documents)) as jar:
            check_docs(
                jar,
                "Parchment 3.0.0 API",
                {self.grid} if public_pages is None else public_pages,
                bridge,
                extra_bookmarks=extra_bookmarks,
            )

    def test_named_anchors_entities_percent_encoding_nested_paths_and_external_links(self):
        pages = {"a/b.html": Page('<a name="legacy"></a><h2 id="a&amp;b"></h2><b id="&lt;init&gt;()"></b>')}
        for href in ["../a/b.html?view=1#legacy", "#a&b", "#%3Cinit%3E()", "#TOP", "https://example.com/"]:
            check_link(pages, pages, "a/b.html", href)
        with self.assertRaisesRegex(ValueError, "Duplicate"):
            Page('<i id="x"></i><i id="x"></i>')

    def test_rejects_blank_href_links(self):
        pages = {"a/b.html": Page('<a href=""></a><a href></a>')}
        for blank in ("", "   ", "\t\n", None):
            with self.assertRaisesRegex(ValueError, "[Bb]lank|[Ee]mpty"):
                check_link(pages, pages, "a/b.html", blank)
        self.documents["search.html"] = '<a href="index.html"></a><a href=""></a>'
        with self.assertRaisesRegex(ValueError, "[Bb]lank|[Ee]mpty"):
            self.verify_docs()
        self.documents["search.html"] = '<a href="index.html"></a><a href></a>'
        with self.assertRaisesRegex(ValueError, "[Bb]lank|[Ee]mpty"):
            self.verify_docs()

    def test_requires_erased_h3_legacy_bookmarks(self):
        self.verify_docs()
        erased = [
            (self.base + "AsyncListAdapter.html", "getStableId(Object)"),
            (self.base + "AsyncListAdapter.html", "areContentsTheSame(Object,Object)"),
            (self.base + "AsyncListAdapter.html", "getChangePayload(Object,Object)"),
            (self.base + "ItemContentAdapter.html", "prepareItemContent(Object,android.os.CancellationSignal)"),
            (self.base + "ItemContentAdapter.html", "bindPreparedItem(int,android.view.View,android.view.ViewGroup,Object)"),
        ]
        for page_path, anchor in erased:
            original = self.documents[page_path]
            self.documents[page_path] = original.replace(f'id="{anchor}"', 'id="removed"')
            try:
                with self.assertRaisesRegex(ValueError, "missing anchor"):
                    self.verify_docs()
            finally:
                self.documents[page_path] = original

    def test_extracts_public_top_level_and_nested_types_from_aar_classes_jar(self):
        pub = 0x0001
        priv = 0x0002
        pkg = 0x0000
        classes = {
            "mobi/parchment/Demo.class": _class_bytes("mobi/parchment/Demo", pub),
            "mobi/parchment/Demo$Nested.class": _class_bytes(
                "mobi/parchment/Demo$Nested",
                pub,
                [("mobi/parchment/Demo$Nested", "mobi/parchment/Demo", "Nested", pub | 0x0008)],
            ),
            "mobi/parchment/Demo$Secret.class": _class_bytes(
                "mobi/parchment/Demo$Secret",
                0,
                [("mobi/parchment/Demo$Secret", "mobi/parchment/Demo", "Secret", priv | 0x0008)],
            ),
            "mobi/parchment/Demo$1.class": _class_bytes(
                "mobi/parchment/Demo$1",
                0,
                [("mobi/parchment/Demo$1", None, None, 0)],
            ),
            "mobi/parchment/Hidden.class": _class_bytes("mobi/parchment/Hidden", pkg),
            "mobi/parchment/Hidden$Inner.class": _class_bytes(
                "mobi/parchment/Hidden$Inner",
                pub,
                [("mobi/parchment/Hidden$Inner", "mobi/parchment/Hidden", "Inner", pub | 0x0008)],
            ),
            "mobi/parchment/R.class": _class_bytes("mobi/parchment/R", pub),
            "mobi/parchment/R$attr.class": _class_bytes(
                "mobi/parchment/R$attr",
                pub,
                [("mobi/parchment/R$attr", "mobi/parchment/R", "attr", pub | 0x0008)],
            ),
            "mobi/parchment/BuildConfig.class": _class_bytes("mobi/parchment/BuildConfig", pub),
        }
        classes_buf = io.BytesIO()
        with ZipFile(classes_buf, "w") as cj:
            for name, payload in classes.items():
                cj.writestr(name, payload)
        aar_path = self.root / "demo.aar"
        with ZipFile(aar_path, "w") as aar:
            aar.writestr("classes.jar", classes_buf.getvalue())

        expected = {"mobi/parchment/Demo.html", "mobi/parchment/Demo.Nested.html"}
        self.assertEqual(public_pages_from_aar(aar_path), expected)
        self.documents["mobi/parchment/Demo.html"] = ""
        with self.assertRaisesRegex(ValueError, "Demo.Nested.html"):
            self.verify_docs(public_pages={self.grid} | expected)
        self.documents["mobi/parchment/Demo.Nested.html"] = ""
        self.verify_docs(public_pages={self.grid} | expected)

    def test_verifies_published_2_4_0_dokka_bookmarks(self):
        core_bookmarks = published_dokka_bookmarks("library")
        bridge_bookmarks = published_dokka_bookmarks("recyclerview")
        self.assertEqual(len(core_bookmarks), 94 + 639)
        self.assertEqual(len(bridge_bookmarks), 100 + 680)
        self.verify_docs(extra_bookmarks=[self.base + "AbstractAdapterView.html#setMultiSelectEnabled(boolean)"])
        with self.assertRaisesRegex(ValueError, "missing anchor"):
            self.verify_docs(extra_bookmarks=[self.base + "AbstractAdapterView.html#deletedInRegression()"])

    def test_checks_every_offline_page_and_search_target(self):
        self.verify_docs()
        self.indices["member"][0]["u"] = "missing()"
        with self.assertRaisesRegex(ValueError, "missing anchor"):
            self.verify_docs()

    def test_requires_tree_and_inherited_link_to_declaration(self):
        with self.assertRaisesRegex(ValueError, "Missing navigation"):
            self.documents[self.grid] = self.documents[self.grid].replace("href=", "data-href=")
            self.verify_docs()
        del self.documents["overview-tree.html"]
        with self.assertRaisesRegex(ValueError, "missing file"):
            self.verify_docs()

    def test_requires_legacy_bookmarks_and_cross_module_navigation(self):
        bridge = self.base + "RecyclerParallaxView.html"
        self.documents[bridge] = ""
        with self.assertRaisesRegex(ValueError, "Missing navigation"):
            self.verify_docs(bridge=True)
        self.documents[self.base + "ParallaxSceneMap.html"] = ""
        with self.assertRaisesRegex(ValueError, "missing anchor"):
            self.verify_docs()

    def test_checks_archive_title_and_page_for_each_public_type(self):
        self.documents["index.html"] = "<title>unspecified</title>"
        with self.assertRaisesRegex(ValueError, "title"):
            self.verify_docs()
        del self.documents[self.grid]
        with self.assertRaisesRegex(ValueError, "Missing Javadoc pages"):
            self.verify_docs()

    def test_finds_missing_script_and_css_dependencies(self):
        self.documents["search.html"] = '<script src="search.js"></script>'
        with self.assertRaisesRegex(ValueError, "search.js"):
            self.verify_docs()
        self.documents["search.js"] = ""
        self.documents["stylesheet.css"] = "@import url('resources/fonts/dejavu.css');"
        with self.assertRaisesRegex(ValueError, "dejavu.css"):
            self.verify_docs()

    def test_sources_must_match_the_checkout_and_its_file_list(self):
        code = "public class Demo {}"
        (self.root / "Demo.java").write_text(code)
        with ZipFile(self.write_jar("sources", {"Demo.java": code})) as jar:
            self.assertEqual(check_sources(jar, self.root), {"Demo.html"})
            (self.root / "Demo.java").write_text("public class Demo { int a; }")
            with self.assertRaisesRegex(ValueError, "Stale source"):
                check_sources(jar, self.root)
            (self.root / "Other.java").touch()
            with self.assertRaisesRegex(ValueError, "file list"):
                check_sources(jar, self.root)

    def test_requires_the_resolvable_gradle_variant_and_matching_digest(self):
        path = self.write_jar("sources", {"Demo.java": "public class Demo {}"})
        metadata = {"sources": [{"url": path.name, "sha256": hashlib.sha256(path.read_bytes()).hexdigest()}]}
        with archive(self.prefix, metadata, "sources") as jar:
            self.assertIn("Demo.java", jar.namelist())
        for variants in ({}, {"sources": [{"url": path.name, "sha256": "wrong"}]}):
            with self.assertRaisesRegex(ValueError, "Gradle metadata"):
                with archive(self.prefix, variants, "sources"):
                    self.fail("Opened a mismatched artifact")

    def _write_aar(self, path, classes):
        classes_buf = io.BytesIO()
        with ZipFile(classes_buf, "w") as cj:
            for name, payload in classes.items():
                cj.writestr(name, payload)
        path.parent.mkdir(parents=True, exist_ok=True)
        with ZipFile(path, "w") as aar:
            aar.writestr("classes.jar", classes_buf.getvalue())
        return path

    def _write_docs_zip(self, path, documents):
        path.parent.mkdir(parents=True, exist_ok=True)
        docs = dict(documents)
        for kind, entries in self.indices.items():
            docs[f"{kind}-search-index.js"] = f"{kind}SearchIndex = {json.dumps(entries)};update();"
        with ZipFile(path, "w") as jar:
            for name, contents in docs.items():
                jar.writestr(name, contents)
        return path

    def test_bridge_publication_and_resolved_archives_fail_loudly_when_core_aar_missing(self):
        repo_root = self.root / "repo"
        java_dir = repo_root / "recyclerview/src/main/java/mobi/parchment/widget/adapterview"
        java_dir.mkdir(parents=True)
        bridge_src = "public class RecyclerParallaxView {}"
        (java_dir / "RecyclerParallaxView.java").write_text(bridge_src, encoding="utf-8")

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
        # Build a v65 (JDK 21) classfile exercising every JVMS constant pool tag, 2-slot Long/Double,
        # interfaces, fields with attributes, methods with attributes, and non-InnerClasses class attrs.
        slots = []  # None placeholders track 2-slot CP entries (Long=5, Double=6)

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
        # Exercise tags 3, 4, 5 (2-slot), 6 (2-slot), 8, 9, 10, 11, 12, 15, 16, 17, 18, 19, 20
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

        # Put this_class and InnerClasses AFTER all 2-slot / exotic CP entries so any slot/byte bug fails.
        this_idx = add_class("mobi/parchment/Modern$Nested")
        outer_idx = add_class("mobi/parchment/Modern")
        inner_name_idx = add_utf8("Nested")
        inner_attr_name = add_utf8("InnerClasses")

        out = bytearray(struct.pack(">IHHH", 0xCAFEBABE, 0, 65, len(slots) + 1))
        for entry in slots:
            if entry is not None:
                out.extend(entry)
        # access_flags, this_class, super_class, interfaces_count=1, interfaces=[iface_idx]
        out.extend(struct.pack(">HHHHH", 0x0001, this_idx, super_idx, 1, iface_idx))
        # fields_count=1, 1 field with ConstantValue attribute (2 bytes payload)
        out.extend(struct.pack(">H", 1))
        out.extend(struct.pack(">HHHH", 0x0019, utf8_field, utf8_int_desc, 1))
        out.extend(struct.pack(">HIH", utf8_cv, 2, int_idx))
        # methods_count=1, 1 method with Code attribute (4 bytes payload)
        out.extend(struct.pack(">H", 1))
        out.extend(struct.pack(">HHHH", 0x0001, utf8_sample, utf8_desc, 1))
        out.extend(struct.pack(">HI4s", utf8_code, 4, b"\x00\x00\x00\x00"))
        # class attributes_count=2: SourceFile first, then InnerClasses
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

        # Synthetic top-level and nested classes must be excluded by public_pages_from_aar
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

        # Invalid magic header
        with self.assertRaisesRegex(ValueError, "Invalid Java classfile header"):
            _parse_classfile(struct.pack(">IHHH", 0xDEADBEEF, 0, 65, 1))

        # Unsupported constant pool tag (tag 2 is unassigned in JVMS)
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

        # 1. check_built for both library and recyclerview
        self._write_aar(repo_root / "library/build/outputs/aar/library-release.aar", core_classes)
        self._write_docs_zip(repo_root / "library/build/libs/library-javadoc.jar", core_docs)
        self._write_aar(repo_root / "recyclerview/build/outputs/aar/recyclerview-release.aar", bridge_classes)
        self._write_docs_zip(repo_root / "recyclerview/build/libs/recyclerview-javadoc.jar", bridge_docs)

        # 2. check_resolved_archives for both library and recyclerview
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

            # Removing a core nested HTML page from bridge javadoc must fail check_resolved_archives
            # (proves bridge genuinely cross-checks core_aar nested types).
            broken_bridge_docs = dict(bridge_docs)
            del broken_bridge_docs[self.base + "ParallaxOptions.Builder.html"]
            broken_javadoc = self._write_docs_zip(self.root / "broken-bridge-javadoc.jar", broken_bridge_docs)
            with self.assertRaisesRegex(ValueError, "ParallaxOptions.Builder.html"):
                check_resolved_archives(
                    "recyclerview", "3.0.0", bridge_aar, bridge_sources, broken_javadoc, repo_root=repo_root
                )

            # Removing library-release.aar must fail check_built("recyclerview") loudly.
            (repo_root / "library/build/outputs/aar/library-release.aar").unlink()
            with self.assertRaisesRegex(ValueError, "Missing core AAR"):
                check_built("recyclerview", repo_root=repo_root)
