"""Core Javadoc, Dokka, sources, and Gradle metadata tests for Maven archive checks."""

import hashlib
import io
import json
from pathlib import Path
import struct
import tempfile
import unittest
from zipfile import ZipFile

from check_maven_archives import (
    Page,
    archive,
    check_docs,
    check_dokka_docs,
    check_link,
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
    out.extend(struct.pack(">HHHHHHH", access_flags, this_idx, super_idx, 0, 0, 0, attr_count))
    out.extend(attrs)
    return bytes(out)


class _MavenDocsFixtureMixin:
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
            self.base + "gridpatternview/SectionLayout.html": '<span id="mosaic(kotlin.Array)"></span>',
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

    def _write_aar(self, path, classes, extra_entries=None, proguard_rules="-keep class mobi.parchment.** { *; }\n"):
        classes_buf = io.BytesIO()
        with ZipFile(classes_buf, "w") as cj:
            for name, payload in classes.items():
                cj.writestr(name, payload)
        path.parent.mkdir(parents=True, exist_ok=True)
        with ZipFile(path, "w") as aar:
            aar.writestr("classes.jar", classes_buf.getvalue())
            if proguard_rules is not None:
                aar.writestr("proguard.txt", proguard_rules)
            if extra_entries:
                for name, payload in extra_entries.items():
                    aar.writestr(name, payload)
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


class MavenArchivesTest(_MavenDocsFixtureMixin, unittest.TestCase):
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
            (
                self.base + "ItemContentAdapter.html",
                "bindPreparedItem(int,android.view.View,android.view.ViewGroup,Object)",
            ),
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

    def test_kotlin_companion_bytes_and_offline_dokka_links(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            (root / "Demo.kt").write_text("public class Demo", encoding="utf-8")
            with ZipFile(root / "sources.jar", "w") as jar:
                jar.writestr("Demo.kt", "public class Demo")
            with ZipFile(root / "sources.jar") as jar:
                check_sources(jar, root, source_lang="kotlin")
                (root / "Demo.kt").write_text("class Stale", encoding="utf-8")
                with self.assertRaisesRegex(ValueError, "Stale source"):
                    check_sources(jar, root, source_lang="kotlin")
            location = "parchment-compose/mobi.parchment.compose/index.html"
            docs = {
                "index.html": (
                    '<title>parchment-compose</title><a href="navigation.html">Contents</a>'
                    '<div class="library-version" id="library-version"> 3.2.0 </div>'
                ),
                "navigation.html": f'<a href="{location}">Contents</a>',
                location: '<h1 id="demo">Demo</h1>',
                "scripts/pages.json": json.dumps([{"name": "Demo", "location": location + "#demo"}]),
            }

            def verify():
                with ZipFile(root / "docs.jar", "w") as jar:
                    for name, contents in docs.items():
                        jar.writestr(name, contents)
                with ZipFile(root / "docs.jar") as jar:
                    return check_dokka_docs(jar, "parchment-compose", "3.2.0")

            self.assertEqual(verify(), 3)
            index = docs["index.html"]
            for stale in ("3.1.0", "0.0.0-compose-test", ""):
                with self.subTest(version=stale), self.assertRaisesRegex(ValueError, "Dokka version"):
                    docs["index.html"] = index.replace("3.2.0", stale)
                    verify()
            docs["index.html"] = index
            docs["scripts/pages.json"] = json.dumps([{"name": "Demo", "location": location + "#broken"}])
            with self.assertRaisesRegex(ValueError, "missing anchor"):
                verify()
            docs["scripts/pages.json"] = "[]"
            with self.assertRaisesRegex(ValueError, "search index"):
                verify()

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
