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
    ADPF_EXPECTED_JNI_SYMBOLS,
    ADPF_EXPECTED_SOS,
    LAYOUT_COMPILER_DESCRIPTOR,
    LAYOUT_COMPILER_IMPL_CLASS,
    Page,
    _parse_classfile,
    archive,
    check_aar_native_libs,
    check_aar_proguard_rules,
    check_built,
    check_docs,
    check_elf32_binary,
    check_elf64_16kb_alignment,
    check_link,
    check_marker_pom,
    check_plugin_jar,
    check_plugin_pom,
    check_publication,
    check_resolved_archives,
    check_sources,
    public_pages_from_aar,
    public_pages_from_jar,
    published_dokka_bookmarks,
)


_DEFAULT_JNI_EXPORTS = (
    "Java_mobi_parchment_adpf_AdpfNativeBridge_nativeIsSupported",
    "Java_mobi_parchment_adpf_AdpfNativeBridge_nativeCreateSessionForCurrentThread",
    "Java_mobi_parchment_adpf_AdpfNativeBridge_nativeNotifyWorkloadIncrease",
    "Java_mobi_parchment_adpf_AdpfNativeBridge_nativeCloseSession",
)


def _align4(size):
    return (size + 3) & ~3


def _elf_note_bytes(name_bytes, desc_bytes, note_type):
    padded_name = name_bytes + b"\x00" * (_align4(len(name_bytes)) - len(name_bytes))
    padded_desc = desc_bytes + b"\x00" * (_align4(len(desc_bytes)) - len(desc_bytes))
    return struct.pack("<III", len(name_bytes), len(desc_bytes), note_type) + padded_name + padded_desc


def _build_elf_binary(
    *,
    is_elf64,
    ph_specs,
    magic=b"\x7fELF",
    ei_class=None,
    ei_data=1,
    e_phoff=None,
    e_phentsize=None,
    e_phnum=None,
    include_gnu_stack=True,
    gnu_stack_flags=6,
    include_gnu_relro=True,
    bind_now_mode="dt_flags_1",
    needed=("libdl.so", "libc.so"),
    exports=_DEFAULT_JNI_EXPORTS,
    export_type=2,
    extra_dynsym=(),
    include_sections=True,
    notes=((b"Android\x00", b"\x23\x00\x00\x00", 1),),
    note_section_name=".note.android.ident",
    include_pt_dynamic=True,
):
    """Build a synthetic little-endian ELF64 or ELF32 shared library with configurable security headers."""
    ehdr_size = 64 if is_elf64 else 52
    default_phent = 56 if is_elf64 else 32
    shent_size = 64 if is_elf64 else 40
    cls = (2 if is_elf64 else 1) if ei_class is None else ei_class
    phoff = ehdr_size if e_phoff is None else e_phoff
    phentsize = default_phent if e_phentsize is None else e_phentsize

    # String table (.dynstr)
    dynstr = bytearray(b"\x00")
    str_offsets = {}

    def add_dynstr(text):
        if text not in str_offsets:
            str_offsets[text] = len(dynstr)
            dynstr.extend(text.encode("utf-8") + b"\x00")
        return str_offsets[text]

    # Build .dynamic payload
    dyn_entries = []
    for lib in needed:
        dyn_entries.append((1, add_dynstr(lib)))  # DT_NEEDED
    if bind_now_mode == "dt_bind_now":
        dyn_entries.append((24, 0))  # DT_BIND_NOW
    elif bind_now_mode == "dt_flags":
        dyn_entries.append((30, 0x8))  # DT_FLAGS = DF_BIND_NOW
    elif bind_now_mode == "dt_flags_1":
        dyn_entries.append((0x6FFFFFFB, 0x1))  # DT_FLAGS_1 = DF_1_NOW
    elif bind_now_mode == "none":
        pass
    else:
        raise ValueError(f"Unknown bind_now_mode {bind_now_mode!r}")
    dyn_entries.append((0, 0))  # DT_NULL
    dyn_fmt = "<qQ" if is_elf64 else "<iI"
    dyn_bytes = b"".join(struct.pack(dyn_fmt, tag, val) for tag, val in dyn_entries)

    # Build .dynsym payload (entry 0 is STN_UNDEF, plus imported/local/exported entries)
    def pack_sym(name_idx, bind, sym_type, shndx):
        st_info = (bind << 4) | (sym_type & 0xF)
        if is_elf64:
            return struct.pack("<IBBHQQ", name_idx, st_info, 0, shndx, 0, 0)
        return struct.pack("<IIIBBH", name_idx, 0, 0, st_info, 0, shndx)

    dynsym = bytearray(pack_sym(0, 0, 0, 0))
    # Add realistic undefined imports and a local symbol so the parser must filter properly.
    dynsym.extend(pack_sym(add_dynstr("dlopen"), 1, 2, 0))
    dynsym.extend(pack_sym(add_dynstr("local_helper"), 0, 2, 1))
    for sym_name in exports:
        dynsym.extend(pack_sym(add_dynstr(sym_name), 1, export_type, 1))
    for sym_name, bind, sym_type, shndx in extra_dynsym:
        dynsym.extend(pack_sym(add_dynstr(sym_name), bind, sym_type, shndx))

    # Build note bytes
    note_bytes = b"".join(_elf_note_bytes(n, d, t) for n, d, t in notes)

    # Build .shstrtab
    shstr = bytearray(b"\x00")
    shstr_offsets = {}

    def add_shstr(text):
        if text not in shstr_offsets:
            shstr_offsets[text] = len(shstr)
            shstr.extend(text.encode("utf-8") + b"\x00")
        return shstr_offsets[text]

    name_dynstr = add_shstr(".dynstr")
    name_dynamic = add_shstr(".dynamic")
    name_dynsym = add_shstr(".dynsym")
    name_note = add_shstr(note_section_name) if note_bytes else 0
    name_shstrtab = add_shstr(".shstrtab")

    # Program headers list
    raw_phdrs = list(ph_specs)
    has_pt_dynamic = any(spec[0] == 2 for spec in raw_phdrs)
    if include_pt_dynamic and not has_pt_dynamic and raw_phdrs:
        raw_phdrs.append((2, 6, 0, 0, 0, 8 if is_elf64 else 4))
    if include_gnu_stack and raw_phdrs:
        raw_phdrs.append((0x6474E551, gnu_stack_flags, 0, 0, 0, 0))
    if include_gnu_relro and raw_phdrs:
        raw_phdrs.append((0x6474E552, 4, 0, 0, 0, 1))
    if note_bytes and raw_phdrs:
        raw_phdrs.append((4, 4, 0, 0, len(note_bytes), 4))

    phnum = len(raw_phdrs) if e_phnum is None else e_phnum
    payload_start = max(ehdr_size, phoff + phentsize * len(raw_phdrs))
    payload_start = (payload_start + 7) & ~7

    # Lay out sections after program headers
    cursor = payload_start
    dynstr_off = cursor
    cursor = (cursor + len(dynstr) + 7) & ~7
    dynamic_off = cursor
    cursor = (cursor + len(dyn_bytes) + 7) & ~7
    dynsym_off = cursor
    cursor = (cursor + len(dynsym) + 7) & ~7
    note_off = cursor
    if note_bytes:
        cursor = (cursor + len(note_bytes) + 7) & ~7
    shstr_off = cursor
    cursor = (cursor + len(shstr) + 7) & ~7
    shoff = cursor if include_sections else 0

    # Assemble section headers
    # 0: NULL, 1: .dynstr, 2: .dynamic, 3: .dynsym, [4: note], last: .shstrtab
    shdrs = [
        (0, 0, 0, 0, 0, 0, 0, 0, 0, 0),
        (name_dynstr, 3, 2, 0, dynstr_off, len(dynstr), 0, 0, 1, 0),
        (name_dynamic, 6, 3, 0, dynamic_off, len(dyn_bytes), 1, 0, 8 if is_elf64 else 4, 16 if is_elf64 else 8),
        (name_dynsym, 11, 2, 0, dynsym_off, len(dynsym), 1, 2, 8 if is_elf64 else 4, 24 if is_elf64 else 16),
    ]
    if note_bytes:
        shdrs.append((name_note, 7, 2, 0, note_off, len(note_bytes), 0, 0, 4, 0))
    shstrndx = len(shdrs)
    shdrs.append((name_shstrtab, 3, 0, 0, shstr_off, len(shstr), 0, 0, 1, 0))

    ident = magic + bytes([cls, ei_data, 1]) + b"\x00" * 9
    shnum = len(shdrs) if include_sections else 0
    if is_elf64:
        header = struct.pack(
            "<16sHHIQQQIHHHHHH",
            ident, 3, 183, 1, 0, phoff, shoff, 0, 64, phentsize, phnum, shent_size, shnum,
            shstrndx if include_sections else 0,
        )
    else:
        header = struct.pack(
            "<16sHHIIIIIHHHHHH",
            ident, 3, 40, 1, 0, phoff, shoff, 0, 52, phentsize, phnum, shent_size, shnum,
            shstrndx if include_sections else 0,
        )

    out = bytearray(header)
    if phoff > len(out):
        out.extend(b"\x00" * (phoff - len(out)))
    for p_type, p_flags, p_offset, p_vaddr, p_filesz, p_align in raw_phdrs:
        actual_off = p_offset
        actual_filesz = p_filesz
        if p_type == 2:
            actual_off, actual_filesz = dynamic_off, len(dyn_bytes)
        elif p_type == 4:
            actual_off, actual_filesz = note_off, len(note_bytes)
        if is_elf64:
            entry = struct.pack(
                "<IIQQQQQQ", p_type, p_flags, actual_off, p_vaddr, p_vaddr, actual_filesz, actual_filesz, p_align
            )
        else:
            entry = struct.pack(
                "<IIIIIIII", p_type, actual_off, p_vaddr, p_vaddr, actual_filesz, actual_filesz, p_flags, p_align
            )
        if phentsize > len(entry):
            entry += b"\x00" * (phentsize - len(entry))
        out.extend(entry[:phentsize])

    if e_phnum is not None and e_phnum > len(raw_phdrs):
        # Intentionally truncated program header table test case.
        return bytes(out)

    def write_at(offset, blob):
        if offset > len(out):
            out.extend(b"\x00" * (offset - len(out)))
        out[offset:offset + len(blob)] = blob

    if include_sections:
        write_at(dynstr_off, dynstr)
        write_at(dynamic_off, dyn_bytes)
        write_at(dynsym_off, dynsym)
        if note_bytes:
            write_at(note_off, note_bytes)
        write_at(shstr_off, shstr)
        sh_fmt = "<IIQQQQIIQQ" if is_elf64 else "<IIIIIIIIII"
        sh_blob = b"".join(struct.pack(sh_fmt, *sh) for sh in shdrs)
        write_at(shoff, sh_blob)
    elif note_bytes:
        write_at(note_off, note_bytes)
    return bytes(out)


def _elf64_bytes(
    pt_loads=((1, 0x4000),),
    *,
    magic=b"\x7fELF",
    ei_class=2,
    ei_data=1,
    e_phoff=64,
    e_phentsize=56,
    e_phnum=None,
    **kwargs,
):
    """Build a synthetic ELF64 binary with (p_type, p_align[, p_offset, p_vaddr]) program headers."""
    specs = []
    for seg in pt_loads:
        if len(seg) == 2:
            p_type, p_align = seg
            p_offset, p_vaddr = 0, 0
        else:
            p_type, p_align, p_offset, p_vaddr = seg
        specs.append((p_type, 5, p_offset, p_vaddr, 0x100, p_align))
    return _build_elf_binary(
        is_elf64=True,
        ph_specs=specs,
        magic=magic,
        ei_class=ei_class,
        ei_data=ei_data,
        e_phoff=e_phoff,
        e_phentsize=e_phentsize,
        e_phnum=e_phnum,
        **kwargs,
    )


def _elf32_bytes(
    pt_types=(1,),
    *,
    magic=b"\x7fELF",
    ei_class=1,
    ei_data=1,
    e_phoff=52,
    e_phentsize=32,
    e_phnum=None,
    **kwargs,
):
    """Build a synthetic ELF32 binary with the specified program header p_type values."""
    specs = [(p_type, 5, 0, 0, 0x100, 0x1000) for p_type in pt_types]
    return _build_elf_binary(
        is_elf64=False,
        ph_specs=specs,
        magic=magic,
        ei_class=ei_class,
        ei_data=ei_data,
        e_phoff=e_phoff,
        e_phentsize=e_phentsize,
        e_phnum=e_phnum,
        **kwargs,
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

    def test_kotlin_companion_bytes_and_offline_dokka_links(self):
        from check_maven_archives import check_dokka_docs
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
            docs["scripts/pages.json"] = '[]'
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

    def _valid_adpf_native_entries(self):
        return {
            "jni/arm64-v8a/libparchment_adpf.so": _elf64_bytes(
                ((1, 0x4000, 0x1234, 0x15234), (1, 0x10000, 0x2000, 0x12000), (2, 8))
            ),
            "jni/x86_64/libparchment_adpf.so": _elf64_bytes(((1, 0x4000),)),
            "jni/armeabi-v7a/libparchment_adpf.so": _elf32_bytes((1, 2)),
            "jni/x86/libparchment_adpf.so": _elf32_bytes((1,)),
        }

    def test_adpf_archives_verify_end_to_end_and_merge_core_pages_and_bookmarks(self):
        self.assertEqual(published_dokka_bookmarks("adpf"), published_dokka_bookmarks("library"))

        repo_root = self.root / "adpf-workspace"
        (repo_root / "gradle.properties").parent.mkdir(parents=True)
        (repo_root / "gradle.properties").write_text("VERSION_NAME=3.0.0\n", encoding="utf-8")

        adpf_java_dir = repo_root / "adpf/src/main/java/mobi/parchment/adpf"
        adpf_java_dir.mkdir(parents=True)
        adpf_src = "public final class AdpfWorkloadHintSink {}"
        (adpf_java_dir / "AdpfWorkloadHintSink.java").write_text(adpf_src, encoding="utf-8")
        (repo_root / "adpf/consumer-rules.pro").write_text(
            "-keep class mobi.parchment.** { *; }\n", encoding="utf-8"
        )

        core_classes = {
            "mobi/parchment/widget/adapterview/justifiedgridview/JustifiedGridView.class": _class_bytes(
                "mobi/parchment/widget/adapterview/justifiedgridview/JustifiedGridView", 0x0001
            ),
            "mobi/parchment/widget/adapterview/WorkloadHintSink.class": _class_bytes(
                "mobi/parchment/widget/adapterview/WorkloadHintSink", 0x0001
            ),
            "mobi/parchment/widget/adapterview/WorkloadHintSink$Reason.class": _class_bytes(
                "mobi/parchment/widget/adapterview/WorkloadHintSink$Reason",
                0x0001,
                [
                    (
                        "mobi/parchment/widget/adapterview/WorkloadHintSink$Reason",
                        "mobi/parchment/widget/adapterview/WorkloadHintSink",
                        "Reason",
                        0x0009,
                    )
                ],
            ),
        }
        adpf_classes = {
            "mobi/parchment/adpf/AdpfWorkloadHintSink.class": _class_bytes(
                "mobi/parchment/adpf/AdpfWorkloadHintSink", 0x0001
            ),
        }

        adpf_docs = dict(self.documents)
        adpf_docs["index.html"] = adpf_docs["index.html"].replace(
            "Parchment 3.0.0 API", "Parchment ADPF 3.0.0 API"
        )
        adpf_docs[self.base + "WorkloadHintSink.html"] = ""
        adpf_docs[self.base + "WorkloadHintSink.Reason.html"] = ""
        adpf_docs["mobi/parchment/adpf/AdpfWorkloadHintSink.html"] = (
            '<a href="../widget/adapterview/WorkloadHintSink.html">WorkloadHintSink</a>'
        )

        # check_built("adpf")
        self._write_aar(repo_root / "library/build/outputs/aar/library-release.aar", core_classes)
        self._write_aar(
            repo_root / "adpf/build/outputs/aar/adpf-release.aar",
            adpf_classes,
            extra_entries=self._valid_adpf_native_entries(),
        )
        self._write_docs_zip(repo_root / "adpf/build/libs/adpf-javadoc.jar", adpf_docs)

        # check_resolved_archives("adpf", ...) & check_publication("adpf", ...)
        m2 = self.root / "m2-adpf"
        self._write_aar(m2 / "mobi/parchment/parchment/3.0.0/parchment-3.0.0.aar", core_classes)
        adpf_prefix = m2 / "mobi/parchment/parchment-adpf/3.0.0/parchment-adpf-3.0.0"
        adpf_aar = self._write_aar(
            Path(f"{adpf_prefix}.aar"),
            adpf_classes,
            extra_entries=self._valid_adpf_native_entries(),
        )
        adpf_sources = Path(f"{adpf_prefix}-sources.jar")
        with ZipFile(adpf_sources, "w") as jar:
            jar.writestr("mobi/parchment/adpf/AdpfWorkloadHintSink.java", adpf_src)
        adpf_javadoc = self._write_docs_zip(Path(f"{adpf_prefix}-javadoc.jar"), adpf_docs)
        module_json = {
            "variants": [
                {
                    "attributes": {"org.gradle.docstype": "sources"},
                    "files": [
                        {
                            "url": adpf_sources.name,
                            "sha256": hashlib.sha256(adpf_sources.read_bytes()).hexdigest(),
                        }
                    ],
                },
                {
                    "attributes": {"org.gradle.docstype": "javadoc"},
                    "files": [
                        {
                            "url": adpf_javadoc.name,
                            "sha256": hashlib.sha256(adpf_javadoc.read_bytes()).hexdigest(),
                        }
                    ],
                },
            ]
        }
        Path(f"{adpf_prefix}.module").write_text(json.dumps(module_json), encoding="utf-8")

        with mock.patch("check_maven_archives.published_dokka_bookmarks", return_value=[]):
            check_built("adpf", repo_root=repo_root)
            page_count = check_resolved_archives(
                "adpf", "3.0.0", adpf_aar, adpf_sources, adpf_javadoc, repo_root=repo_root
            )
            self.assertGreater(page_count, 0)
            cwd_check = Path.cwd()
            try:
                os.chdir(repo_root)
                check_publication("adpf", adpf_prefix)
            finally:
                os.chdir(cwd_check)

            # Missing link from AdpfWorkloadHintSink.html to WorkloadHintSink.html must fail.
            broken_nav_docs = dict(adpf_docs)
            broken_nav_docs["mobi/parchment/adpf/AdpfWorkloadHintSink.html"] = "<span>no link</span>"
            broken_nav_jar = self._write_docs_zip(self.root / "broken-adpf-nav.jar", broken_nav_docs)
            with self.assertRaisesRegex(ValueError, "Missing navigation.*AdpfWorkloadHintSink.html"):
                check_resolved_archives(
                    "adpf", "3.0.0", adpf_aar, adpf_sources, broken_nav_jar, repo_root=repo_root
                )

            # Missing core AAR nested WorkloadHintSink.Reason.html must fail.
            missing_core_page_docs = dict(adpf_docs)
            del missing_core_page_docs[self.base + "WorkloadHintSink.Reason.html"]
            missing_core_jar = self._write_docs_zip(
                self.root / "missing-core-page.jar", missing_core_page_docs
            )
            with self.assertRaisesRegex(ValueError, "WorkloadHintSink.Reason.html"):
                check_resolved_archives(
                    "adpf", "3.0.0", adpf_aar, adpf_sources, missing_core_jar, repo_root=repo_root
                )

            # Missing core AAR itself must fail check_built("adpf") loudly.
            (repo_root / "library/build/outputs/aar/library-release.aar").unlink()
            with self.assertRaisesRegex(ValueError, "Missing core AAR"):
                check_built("adpf", repo_root=repo_root)

    def test_pure_java_aars_reject_stray_native_shared_libraries(self):
        for module in ("library", "recyclerview"):
            with self.subTest(module=module):
                aar_path = self._write_aar(
                    self.root / f"{module}-with-so.aar",
                    {
                        "mobi/parchment/Demo.class": _class_bytes("mobi/parchment/Demo", 0x0001),
                    },
                    extra_entries={"jni/arm64-v8a/libstray.so": _elf64_bytes()},
                )
                with self.assertRaisesRegex(ValueError, r"must not contain native \.so"):
                    check_aar_native_libs(module, aar_path)

    def test_adpf_aar_rejects_libcxx_shared_unexpected_sos_and_missing_abis(self):
        with_libcxx = self._valid_adpf_native_entries()
        with_libcxx["jni/arm64-v8a/libc++_shared.so"] = _elf64_bytes()
        aar_libcxx = self._write_aar(
            self.root / "adpf-libcxx.aar",
            {"mobi/parchment/adpf/AdpfWorkloadHintSink.class": _class_bytes("mobi/parchment/adpf/AdpfWorkloadHintSink", 0x0001)},
            extra_entries=with_libcxx,
        )
        with self.assertRaisesRegex(ValueError, r"libc\+\+_shared\.so"):
            check_aar_native_libs("adpf", aar_libcxx)

        with_unexpected = self._valid_adpf_native_entries()
        with_unexpected["jni/arm64-v8a/libunexpected.so"] = _elf64_bytes()
        aar_unexpected = self._write_aar(
            self.root / "adpf-unexpected.aar",
            {"mobi/parchment/adpf/AdpfWorkloadHintSink.class": _class_bytes("mobi/parchment/adpf/AdpfWorkloadHintSink", 0x0001)},
            extra_entries=with_unexpected,
        )
        with self.assertRaisesRegex(ValueError, r"unexpected native libraries.*libunexpected\.so"):
            check_aar_native_libs("adpf", aar_unexpected)

        for missing_so in ADPF_EXPECTED_SOS:
            with self.subTest(missing=missing_so):
                entries = self._valid_adpf_native_entries()
                del entries[missing_so]
                aar_missing = self._write_aar(
                    self.root / f"adpf-missing-{Path(missing_so).parent.name}.aar",
                    {"mobi/parchment/adpf/AdpfWorkloadHintSink.class": _class_bytes("mobi/parchment/adpf/AdpfWorkloadHintSink", 0x0001)},
                    extra_entries=entries,
                )
                with self.assertRaisesRegex(ValueError, "missing native libraries"):
                    check_aar_native_libs("adpf", aar_missing)

    def test_adpf_aar_rejects_4kb_aligned_non_pow2_incongruent_and_malformed_elf64_segments(self):
        for abi in ("arm64-v8a", "x86_64"):
            with self.subTest(abi=abi):
                entries = self._valid_adpf_native_entries()
                entries[f"jni/{abi}/libparchment_adpf.so"] = _elf64_bytes(((1, 0x4000), (1, 0x1000)))
                aar_4kb = self._write_aar(
                    self.root / f"adpf-4kb-{abi}.aar",
                    {"mobi/parchment/adpf/AdpfWorkloadHintSink.class": _class_bytes("mobi/parchment/adpf/AdpfWorkloadHintSink", 0x0001)},
                    extra_entries=entries,
                )
                with self.assertRaisesRegex(ValueError, "p_align=0x1000"):
                    check_aar_native_libs("adpf", aar_4kb)

        # Direct ELF64 header, alignment, power-of-two, and mmap congruence edge cases
        check_elf64_16kb_alignment(
            _elf64_bytes(((1, 0x4000, 0x1234, 0x15234), (1, 0x10000, 0x4000, 0x24000))),
            "valid.so",
        )
        for label, payload, pattern in (
            ("short", b"\x7fELF", "too small"),
            ("bad-magic", _elf64_bytes(magic=b"NOPE"), "ELF magic"),
            ("elf32", _elf64_bytes(ei_class=1), "EI_CLASS=1"),
            ("big-endian", _elf64_bytes(ei_data=2), "EI_DATA=2"),
            ("bad-phoff", _elf64_bytes(e_phoff=0), "program header table"),
            ("bad-phentsize", _elf64_bytes(e_phentsize=32), "program header table"),
            ("zero-phnum", _elf64_bytes(pt_loads=()), "program header table"),
            ("truncated-phdr", _elf64_bytes(e_phnum=9), "extends past EOF"),
            ("no-pt-load", _elf64_bytes(((2, 8), (6, 8))), "no PT_LOAD"),
            ("non-multiple-align", _elf64_bytes(((1, 0x5000),)), "p_align=0x5000"),
            ("non-pow2-align", _elf64_bytes(((1, 0xC000),)), "p_align=0xc000"),
            ("zero-align", _elf64_bytes(((1, 0),)), "p_align=0x0"),
            (
                "incongruent-16kb",
                _elf64_bytes(((1, 0x4000, 0x1000, 0x2000),)),
                "mmap congruence",
            ),
            (
                "incongruent-64kb",
                _elf64_bytes(((1, 0x10000, 0x4000, 0x8000),)),
                "mmap congruence",
            ),
        ):
            with self.subTest(case=label):
                with self.assertRaisesRegex(ValueError, pattern):
                    check_elf64_16kb_alignment(payload, f"{label}.so")

    def test_adpf_aar_rejects_malformed_elf32_binaries(self):
        for abi in ("armeabi-v7a", "x86"):
            with self.subTest(abi=abi):
                entries = self._valid_adpf_native_entries()
                entries[f"jni/{abi}/libparchment_adpf.so"] = _elf32_bytes(pt_types=(2,))
                aar_bad_elf32 = self._write_aar(
                    self.root / f"adpf-bad-elf32-{abi}.aar",
                    {"mobi/parchment/adpf/AdpfWorkloadHintSink.class": _class_bytes("mobi/parchment/adpf/AdpfWorkloadHintSink", 0x0001)},
                    extra_entries=entries,
                )
                with self.assertRaisesRegex(ValueError, "no PT_LOAD"):
                    check_aar_native_libs("adpf", aar_bad_elf32)

        check_elf32_binary(_elf32_bytes((1, 2)), "valid32.so")
        for label, payload, pattern in (
            ("short", b"\x7fELF", "too small"),
            ("bad-magic", _elf32_bytes(magic=b"NOPE"), "ELF magic"),
            ("elf64", _elf32_bytes(ei_class=2), "EI_CLASS=2"),
            ("big-endian", _elf32_bytes(ei_data=2), "EI_DATA=2"),
            ("bad-phoff", _elf32_bytes(e_phoff=0), "program header table"),
            ("bad-phentsize", _elf32_bytes(e_phentsize=16), "program header table"),
            ("zero-phnum", _elf32_bytes(pt_types=()), "program header table"),
            ("truncated-phdr", _elf32_bytes(e_phnum=9), "extends past EOF"),
            ("no-pt-load", _elf32_bytes((2, 6)), "no PT_LOAD"),
        ):
            with self.subTest(case=label):
                with self.assertRaisesRegex(ValueError, pattern):
                    check_elf32_binary(payload, f"{label}.so")

    def test_adpf_elf64_and_elf32_enforce_nx_full_relro_needed_symbols_and_no_build_id(self):
        self.assertEqual(ADPF_EXPECTED_JNI_SYMBOLS, frozenset(_DEFAULT_JNI_EXPORTS))
        for label, builder, checker in (
            ("elf64", _elf64_bytes, check_elf64_16kb_alignment),
            ("elf32", _elf32_bytes, check_elf32_binary),
        ):
            # Passing controls: all 3 BIND_NOW encodings, allowed DT_NEEDED subsets, Android note without build-ID.
            for mode in ("dt_bind_now", "dt_flags", "dt_flags_1"):
                with self.subTest(arch=label, bind_now=mode):
                    checker(builder(bind_now_mode=mode), f"{label}-{mode}.so")
            for libs in (("libc.so",), ("libdl.so", "libc.so")):
                with self.subTest(arch=label, needed=libs):
                    checker(builder(needed=libs), f"{label}-needed.so")

            # Negative controls for hardening, linkage, symbol surface, and build-ID.
            cases = (
                ("exec-stack", dict(gnu_stack_flags=7), "executable PT_GNU_STACK"),
                ("missing-gnu-stack", dict(include_gnu_stack=False), "missing PT_GNU_STACK"),
                ("missing-gnu-relro", dict(include_gnu_relro=False), "missing PT_GNU_RELRO"),
                ("missing-bind-now", dict(bind_now_mode="none"), "BIND_NOW"),
                ("forbidden-libandroid", dict(needed=("libc.so", "libdl.so", "libandroid.so")), r"libandroid\.so"),
                ("forbidden-liblog", dict(needed=("libc.so", "liblog.so")), r"liblog\.so"),
                ("forbidden-libcxx", dict(needed=("libc.so", "libc++_shared.so")), r"libc\+\+_shared\.so"),
                ("empty-needed", dict(needed=()), "DT_NEEDED"),
                ("leaked-extra-func", dict(exports=(*_DEFAULT_JNI_EXPORTS, "leaked_helper")), "leaked_helper"),
                (
                    "leaked-global-object",
                    dict(extra_dynsym=(("leaked_state", 1, 1, 1),)),  # STB_GLOBAL, STT_OBJECT, defined
                    "non-function|leaked_state",
                ),
                ("missing-jni-symbol", dict(exports=_DEFAULT_JNI_EXPORTS[:-1]), "nativeCloseSession"),
                ("missing-sections", dict(include_sections=False), "section header"),
                (
                    "gnu-build-id-note",
                    dict(
                        notes=(
                            (b"Android\x00", b"\x23\x00\x00\x00", 1),
                            (b"GNU\x00", b"\xab" * 20, 3),
                        ),
                    ),
                    "build-ID",
                ),
                (
                    "gnu-build-id-section-name",
                    dict(note_section_name=".note.gnu.build-id"),
                    r"\.note\.gnu\.build-id",
                ),
            )
            for case_name, kwargs, pattern in cases:
                with self.subTest(arch=label, case=case_name):
                    with self.assertRaisesRegex(ValueError, pattern):
                        checker(builder(**kwargs), f"{label}-{case_name}.so")

        # Also verify check_aar_native_libs rejects hardened/linkage/symbol violations inside an ADPF AAR.
        for abi, bad_so, pattern in (
            ("arm64-v8a", _elf64_bytes(gnu_stack_flags=7), "executable PT_GNU_STACK"),
            ("x86_64", _elf64_bytes(bind_now_mode="none"), "BIND_NOW"),
            ("armeabi-v7a", _elf32_bytes(needed=("libc.so", "libandroid.so")), r"libandroid\.so"),
            ("x86", _elf32_bytes(exports=_DEFAULT_JNI_EXPORTS[:-1]), "nativeCloseSession"),
        ):
            with self.subTest(aar_abi=abi):
                entries = self._valid_adpf_native_entries()
                entries[f"jni/{abi}/libparchment_adpf.so"] = bad_so
                aar_bad = self._write_aar(
                    self.root / f"adpf-hardening-{abi}.aar",
                    {"mobi/parchment/adpf/AdpfWorkloadHintSink.class": _class_bytes("mobi/parchment/adpf/AdpfWorkloadHintSink", 0x0001)},
                    extra_entries=entries,
                )
                with self.assertRaisesRegex(ValueError, pattern):
                    check_aar_native_libs("adpf", aar_bad)

    def test_aar_proguard_rules_must_exist_be_non_empty_and_match_consumer_rules(self):
        repo_root = self.root / "proguard-repo"
        rules_text = "-keepclasseswithmembernames class mobi.parchment.Demo {\n    native <methods>;\n}\n"
        for module in ("library", "recyclerview", "adpf"):
            rules_path = repo_root / module / "consumer-rules.pro"
            rules_path.parent.mkdir(parents=True, exist_ok=True)
            rules_path.write_text(rules_text, encoding="utf-8")

            valid_aar = self._write_aar(
                self.root / f"{module}-valid-pro.aar",
                {"mobi/parchment/Demo.class": _class_bytes("mobi/parchment/Demo", 0x0001)},
                proguard_rules=rules_text,
            )
            check_aar_proguard_rules(module, valid_aar)
            check_aar_proguard_rules(module, valid_aar, repo_root=repo_root)

            # CRLF line endings normalize cleanly against LF consumer-rules.pro.
            crlf_aar = self._write_aar(
                self.root / f"{module}-crlf-pro.aar",
                {"mobi/parchment/Demo.class": _class_bytes("mobi/parchment/Demo", 0x0001)},
                proguard_rules=rules_text.replace("\n", "\r\n"),
            )
            check_aar_proguard_rules(module, crlf_aar, repo_root=repo_root)

            missing_aar = self._write_aar(
                self.root / f"{module}-missing-pro.aar",
                {"mobi/parchment/Demo.class": _class_bytes("mobi/parchment/Demo", 0x0001)},
                proguard_rules=None,
            )
            with self.assertRaisesRegex(ValueError, r"missing proguard\.txt"):
                check_aar_proguard_rules(module, missing_aar, repo_root=repo_root)

            empty_aar = self._write_aar(
                self.root / f"{module}-empty-pro.aar",
                {"mobi/parchment/Demo.class": _class_bytes("mobi/parchment/Demo", 0x0001)},
                proguard_rules="   \n\t\n",
            )
            with self.assertRaisesRegex(ValueError, r"proguard\.txt.*empty"):
                check_aar_proguard_rules(module, empty_aar, repo_root=repo_root)

            stale_aar = self._write_aar(
                self.root / f"{module}-stale-pro.aar",
                {"mobi/parchment/Demo.class": _class_bytes("mobi/parchment/Demo", 0x0001)},
                proguard_rules="-dontwarn other.**\n",
            )
            with self.assertRaisesRegex(ValueError, r"proguard\.txt differs"):
                check_aar_proguard_rules(module, stale_aar, repo_root=repo_root)

            rules_path.unlink()
            with self.assertRaisesRegex(ValueError, "Missing consumer rules"):
                check_aar_proguard_rules(module, valid_aar, repo_root=repo_root)

    def _central_portal_metadata_xml(self, omit=None):
        sections = {
            "name": "<name>Parchment Layout Compiler</name>",
            "description": "<description>Gradle plugin compiling Android XML layouts</description>",
            "url": "<url>https://github.com/TinkerNorth/parchment</url>",
            "licenses": (
                "<licenses><license>"
                "<name>The Apache Software License, Version 2.0</name>"
                "<url>https://www.apache.org/licenses/LICENSE-2.0.txt</url>"
                "</license></licenses>"
            ),
            "developers": (
                "<developers><developer>"
                "<id>emir-hasanbegovic</id><name>Emir Hasanbegovic</name>"
                "</developer></developers>"
            ),
            "scm": (
                "<scm>"
                "<url>https://github.com/TinkerNorth/parchment</url>"
                "<connection>scm:git:git://github.com/TinkerNorth/parchment.git</connection>"
                "<developerConnection>scm:git:ssh://git@github.com/TinkerNorth/parchment.git</developerConnection>"
                "</scm>"
            ),
        }
        return "".join(value for key, value in sections.items() if key != omit)

    def _plugin_pom_xml(
        self,
        *,
        group="mobi.parchment",
        artifact="parchment-layout-compiler",
        version="3.0.0",
        packaging=None,
        deps=(),
        omit_metadata=None,
    ):
        pkg_xml = f"<packaging>{packaging}</packaging>" if packaging is not None else ""
        dep_xml = ""
        if deps:
            items = "".join(
                f"<dependency><groupId>{g}</groupId><artifactId>{a}</artifactId><version>{v}</version></dependency>"
                for g, a, v in deps
            )
            dep_xml = f"<dependencies>{items}</dependencies>"
        return (
            '<project xmlns="http://maven.apache.org/POM/4.0.0">'
            f"<groupId>{group}</groupId><artifactId>{artifact}</artifactId><version>{version}</version>"
            f"{pkg_xml}{self._central_portal_metadata_xml(omit=omit_metadata)}{dep_xml}</project>"
        )

    def _marker_pom_xml(
        self,
        *,
        group="mobi.parchment.layout-compiler",
        artifact="mobi.parchment.layout-compiler.gradle.plugin",
        version="3.0.0",
        packaging="pom",
        deps=(("mobi.parchment", "parchment-layout-compiler", "3.0.0"),),
        omit_metadata=None,
    ):
        pkg_xml = f"<packaging>{packaging}</packaging>" if packaging is not None else ""
        items = "".join(
            f"<dependency><groupId>{g}</groupId><artifactId>{a}</artifactId><version>{v}</version></dependency>"
            for g, a, v in deps
        )
        return (
            '<project xmlns="http://maven.apache.org/POM/4.0.0">'
            f"<groupId>{group}</groupId><artifactId>{artifact}</artifactId><version>{version}</version>"
            f"{pkg_xml}{self._central_portal_metadata_xml(omit=omit_metadata)}"
            f"<dependencies>{items}</dependencies></project>"
        )

    def _write_plugin_jar(self, path, entries):
        path.parent.mkdir(parents=True, exist_ok=True)
        with ZipFile(path, "w") as jar:
            for name, payload in entries.items():
                jar.writestr(name, payload)
        return path

    def _write_standalone_docs_zip(self, path, documents, indices=None):
        path.parent.mkdir(parents=True, exist_ok=True)
        docs = dict(documents)
        pkg = "mobi.parchment.layoutcompiler"
        default_indices = {
            "package": [{"l": pkg}],
            "type": [{"p": pkg, "l": "ParchmentLayoutCompilerPlugin"}],
            "member": [{"p": pkg, "c": "ParchmentLayoutCompilerPlugin", "l": "apply(org.gradle.api.Project)"}],
            "tag": [],
        }
        for kind, entries in (default_indices if indices is None else indices).items():
            docs[f"{kind}-search-index.js"] = f"{kind}SearchIndex = {json.dumps(entries)};update();"
        with ZipFile(path, "w") as jar:
            for name, contents in docs.items():
                jar.writestr(name, contents)
        return path

    def test_public_pages_from_jar_excludes_package_info_module_info_and_non_public_classes(self):
        pub = 0x0001
        priv = 0x0002
        synth = 0x1000
        jar_path = self._write_plugin_jar(
            self.root / "plugin-classes.jar",
            {
                "mobi/parchment/layoutcompiler/package-info.class": _class_bytes(
                    "mobi/parchment/layoutcompiler/package-info", 0x1600
                ),
                "module-info.class": _class_bytes("module-info", 0x8000),
                "mobi/parchment/layoutcompiler/ParchmentLayoutCompilerPlugin.class": _class_bytes(
                    "mobi/parchment/layoutcompiler/ParchmentLayoutCompilerPlugin", pub
                ),
                "mobi/parchment/layoutcompiler/ParchmentLayoutCompilerPlugin$Option.class": _class_bytes(
                    "mobi/parchment/layoutcompiler/ParchmentLayoutCompilerPlugin$Option",
                    pub,
                    [
                        (
                            "mobi/parchment/layoutcompiler/ParchmentLayoutCompilerPlugin$Option",
                            "mobi/parchment/layoutcompiler/ParchmentLayoutCompilerPlugin",
                            "Option",
                            pub | 0x0008,
                        )
                    ],
                ),
                "mobi/parchment/layoutcompiler/ParchmentLayoutCompilerPlugin$Secret.class": _class_bytes(
                    "mobi/parchment/layoutcompiler/ParchmentLayoutCompilerPlugin$Secret",
                    0,
                    [
                        (
                            "mobi/parchment/layoutcompiler/ParchmentLayoutCompilerPlugin$Secret",
                            "mobi/parchment/layoutcompiler/ParchmentLayoutCompilerPlugin",
                            "Secret",
                            priv | 0x0008,
                        )
                    ],
                ),
                "mobi/parchment/layoutcompiler/Identifiers.class": _class_bytes(
                    "mobi/parchment/layoutcompiler/Identifiers", 0
                ),
                "mobi/parchment/layoutcompiler/Synth.class": _class_bytes(
                    "mobi/parchment/layoutcompiler/Synth", pub | synth
                ),
            },
        )
        self.assertEqual(
            public_pages_from_jar(jar_path),
            {
                "mobi/parchment/layoutcompiler/ParchmentLayoutCompilerPlugin.html",
                "mobi/parchment/layoutcompiler/ParchmentLayoutCompilerPlugin.Option.html",
            },
        )

    def test_check_plugin_jar_enforces_descriptor_impl_class_and_pure_java_invariants(self):
        base_entries = {
            LAYOUT_COMPILER_DESCRIPTOR: f"implementation-class={LAYOUT_COMPILER_IMPL_CLASS}\n",
            "mobi/parchment/layoutcompiler/ParchmentLayoutCompilerPlugin.class": _class_bytes(
                "mobi/parchment/layoutcompiler/ParchmentLayoutCompilerPlugin", 0x0001
            ),
        }
        valid = self._write_plugin_jar(self.root / "valid-plugin.jar", base_entries)
        check_plugin_jar(valid)

        missing_desc = dict(base_entries)
        del missing_desc[LAYOUT_COMPILER_DESCRIPTOR]
        with self.assertRaisesRegex(ValueError, "missing plugin descriptor"):
            check_plugin_jar(self._write_plugin_jar(self.root / "missing-desc.jar", missing_desc))

        bad_impl = dict(base_entries)
        bad_impl[LAYOUT_COMPILER_DESCRIPTOR] = "implementation-class=mobi.parchment.WrongPlugin\n"
        with self.assertRaisesRegex(ValueError, "implementation-class"):
            check_plugin_jar(self._write_plugin_jar(self.root / "bad-impl.jar", bad_impl))

        missing_class = {LAYOUT_COMPILER_DESCRIPTOR: base_entries[LAYOUT_COMPILER_DESCRIPTOR]}
        with self.assertRaisesRegex(ValueError, "missing implementation class"):
            check_plugin_jar(self._write_plugin_jar(self.root / "missing-class.jar", missing_class))

        with_so = dict(base_entries, **{"jni/arm64-v8a/libstray.so": _elf64_bytes()})
        with self.assertRaisesRegex(ValueError, r"native \.so"):
            check_plugin_jar(self._write_plugin_jar(self.root / "with-so.jar", with_so))

        with_kotlin = dict(base_entries, **{"kotlin/Unit.class": _class_bytes("kotlin/Unit", 0x0001)})
        with self.assertRaisesRegex(ValueError, "Kotlin stdlib"):
            check_plugin_jar(self._write_plugin_jar(self.root / "with-kotlin.jar", with_kotlin))

    def test_check_plugin_and_marker_poms_enforce_coordinates_dependencies_and_central_metadata(self):
        plugin_pom = self.root / "plugin.pom"
        plugin_pom.write_text(self._plugin_pom_xml(), encoding="utf-8")
        check_plugin_pom(plugin_pom, "3.0.0")
        plugin_pom.write_text(self._plugin_pom_xml(packaging="jar"), encoding="utf-8")
        check_plugin_pom(plugin_pom, "3.0.0")

        for label, kwargs, pattern in (
            ("unwanted-dep", dict(deps=(("org.example", "extra", "1.0"),)), "zero dependencies"),
            ("wrong-artifact", dict(artifact="parchment"), "coordinates"),
            ("wrong-version", dict(version="2.9.0"), "coordinates"),
            ("wrong-packaging", dict(packaging="aar"), "jar packaging"),
            ("missing-name", dict(omit_metadata="name"), "<name>"),
            ("missing-description", dict(omit_metadata="description"), "<description>"),
            ("missing-url", dict(omit_metadata="url"), "<url>"),
            ("missing-licenses", dict(omit_metadata="licenses"), "<licenses>"),
            ("missing-developers", dict(omit_metadata="developers"), "<developers>"),
            ("missing-scm", dict(omit_metadata="scm"), "<scm>"),
        ):
            with self.subTest(plugin_case=label):
                bad = self.root / f"bad-plugin-{label}.pom"
                bad.write_text(self._plugin_pom_xml(**kwargs), encoding="utf-8")
                with self.assertRaisesRegex(ValueError, pattern):
                    check_plugin_pom(bad, "3.0.0")

        marker_pom = self.root / "marker.pom"
        marker_pom.write_text(self._marker_pom_xml(), encoding="utf-8")
        check_marker_pom(marker_pom, "3.0.0")

        for label, kwargs, pattern in (
            ("wrong-packaging", dict(packaging="jar"), "packaging"),
            ("wrong-group", dict(group="mobi.parchment"), "coordinates"),
            ("wrong-artifact", dict(artifact="wrong.gradle.plugin"), "coordinates"),
            ("wrong-version", dict(version="3.0.1"), "coordinates"),
            ("zero-deps", dict(deps=()), "exactly 1 dependency"),
            (
                "two-deps",
                dict(
                    deps=(
                        ("mobi.parchment", "parchment-layout-compiler", "3.0.0"),
                        ("org.example", "extra", "1.0"),
                    )
                ),
                "exactly 1 dependency",
            ),
            (
                "wrong-dep-version",
                dict(deps=(("mobi.parchment", "parchment-layout-compiler", "2.9.9"),)),
                "does not match",
            ),
            ("missing-scm", dict(omit_metadata="scm"), "<scm>"),
            ("missing-developers", dict(omit_metadata="developers"), "<developers>"),
        ):
            with self.subTest(marker_case=label):
                bad = self.root / f"bad-marker-{label}.pom"
                bad.write_text(self._marker_pom_xml(**kwargs), encoding="utf-8")
                with self.assertRaisesRegex(ValueError, pattern):
                    check_marker_pom(bad, "3.0.0")

    def test_layout_compiler_built_resolved_and_staged_publications_verify_end_to_end(self):
        repo_root = self.root / "lc-workspace"
        (repo_root / "gradle.properties").parent.mkdir(parents=True)
        (repo_root / "gradle.properties").write_text("VERSION_NAME=3.0.0\n", encoding="utf-8")

        pkg_dir = repo_root / "layout-compiler/src/main/java/mobi/parchment/layoutcompiler"
        pkg_dir.mkdir(parents=True)
        plugin_src = "package mobi.parchment.layoutcompiler;\npublic final class ParchmentLayoutCompilerPlugin {}\n"
        pkg_info_src = "/** Layout compiler docs. */\npackage mobi.parchment.layoutcompiler;\n"
        (pkg_dir / "ParchmentLayoutCompilerPlugin.java").write_text(plugin_src, encoding="utf-8")
        (pkg_dir / "package-info.java").write_text(pkg_info_src, encoding="utf-8")

        jar_entries = {
            LAYOUT_COMPILER_DESCRIPTOR: f"implementation-class={LAYOUT_COMPILER_IMPL_CLASS}\n",
            "mobi/parchment/layoutcompiler/package-info.class": _class_bytes(
                "mobi/parchment/layoutcompiler/package-info", 0x1600
            ),
            "mobi/parchment/layoutcompiler/ParchmentLayoutCompilerPlugin.class": _class_bytes(
                "mobi/parchment/layoutcompiler/ParchmentLayoutCompilerPlugin", 0x0001
            ),
        }
        source_entries = {
            "mobi/parchment/layoutcompiler/ParchmentLayoutCompilerPlugin.java": plugin_src,
            "mobi/parchment/layoutcompiler/package-info.java": pkg_info_src,
        }
        # Single-package JDK 17 Javadoc: index.html redirects to package-summary.html, no deprecated.html/search.html
        standalone_docs = {
            "index.html": (
                '<title>Parchment Layout Compiler 3.0.0 API</title>'
                '<a href="mobi/parchment/layoutcompiler/package-summary.html"></a>'
            ),
            "allclasses.html": "",
            "overview-tree.html": "",
            "index-files/index-1.html": "",
            "mobi/parchment/layoutcompiler/package-summary.html": (
                '<a href="package-tree.html"></a>'
                '<a href="../../../index-files/index-1.html"></a>'
                '<a href="ParchmentLayoutCompilerPlugin.html"></a>'
            ),
            "mobi/parchment/layoutcompiler/package-tree.html": "",
            "mobi/parchment/layoutcompiler/ParchmentLayoutCompilerPlugin.html": (
                '<section id="apply(org.gradle.api.Project)"></section>'
            ),
            "stylesheet.css": "body { font-family: sans-serif; }",
        }

        # 1. check_built("layout-compiler")
        built_libs = repo_root / "layout-compiler/build/libs"
        self._write_plugin_jar(built_libs / "parchment-layout-compiler-3.0.0.jar", jar_entries)
        self._write_plugin_jar(built_libs / "parchment-layout-compiler-3.0.0-sources.jar", source_entries)
        self._write_standalone_docs_zip(
            built_libs / "parchment-layout-compiler-3.0.0-javadoc.jar", standalone_docs
        )
        check_built("layout-compiler", repo_root=repo_root)

        # 2. Staged publication + marker POM + resolved archives
        m2 = self.root / "m2-lc"
        prefix = m2 / "mobi/parchment/parchment-layout-compiler/3.0.0/parchment-layout-compiler-3.0.0"
        staged_jar = self._write_plugin_jar(Path(f"{prefix}.jar"), jar_entries)
        staged_sources = self._write_plugin_jar(Path(f"{prefix}-sources.jar"), source_entries)
        staged_javadoc = self._write_standalone_docs_zip(Path(f"{prefix}-javadoc.jar"), standalone_docs)
        Path(f"{prefix}.pom").write_text(self._plugin_pom_xml(), encoding="utf-8")
        marker_pom = (
            m2
            / "mobi/parchment/layout-compiler/mobi.parchment.layout-compiler.gradle.plugin/3.0.0"
            / "mobi.parchment.layout-compiler.gradle.plugin-3.0.0.pom"
        )
        marker_pom.parent.mkdir(parents=True, exist_ok=True)
        marker_pom.write_text(self._marker_pom_xml(), encoding="utf-8")

        module_json = {
            "variants": [
                {
                    "attributes": {"org.gradle.docstype": "sources"},
                    "files": [
                        {
                            "url": staged_sources.name,
                            "sha256": hashlib.sha256(staged_sources.read_bytes()).hexdigest(),
                        }
                    ],
                },
                {
                    "attributes": {"org.gradle.docstype": "javadoc"},
                    "files": [
                        {
                            "url": staged_javadoc.name,
                            "sha256": hashlib.sha256(staged_javadoc.read_bytes()).hexdigest(),
                        }
                    ],
                },
            ]
        }
        Path(f"{prefix}.module").write_text(json.dumps(module_json), encoding="utf-8")

        page_count = check_resolved_archives(
            "layout-compiler", "3.0.0", staged_jar, staged_sources, staged_javadoc, repo_root=repo_root
        )
        self.assertEqual(page_count, 7)
        check_publication("layout-compiler", prefix, marker_pom=marker_pom, repo_root=repo_root)

        # Missing --marker-pom must fail staged layout-compiler publication check.
        with self.assertRaisesRegex(ValueError, "--marker-pom"):
            check_publication("layout-compiler", prefix, repo_root=repo_root)

        # Bad .module digest must fail staged check.
        bad_module = json.loads(json.dumps(module_json))
        bad_module["variants"][1]["files"][0]["sha256"] = "0" * 64
        Path(f"{prefix}.module").write_text(json.dumps(bad_module), encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "Gradle metadata"):
            check_publication("layout-compiler", prefix, marker_pom=marker_pom, repo_root=repo_root)
        Path(f"{prefix}.module").write_text(json.dumps(module_json), encoding="utf-8")

        # CSS pointing to missing font file in standalone docs must fail.
        bad_css_docs = dict(standalone_docs, **{"stylesheet.css": "@import url('resources/fonts/dejavu.css');"})
        bad_css_jar = self._write_standalone_docs_zip(self.root / "bad-css-lc.jar", bad_css_docs)
        with self.assertRaisesRegex(ValueError, "dejavu.css"):
            check_resolved_archives(
                "layout-compiler", "3.0.0", staged_jar, staged_sources, bad_css_jar, repo_root=repo_root
            )

        # If deprecated-list.html is present, deprecated.html alias must also exist.
        dep_only_docs = dict(standalone_docs, **{"deprecated-list.html": ""})
        dep_only_jar = self._write_standalone_docs_zip(self.root / "dep-only-lc.jar", dep_only_docs)
        with self.assertRaisesRegex(ValueError, "deprecated.html"):
            check_resolved_archives(
                "layout-compiler", "3.0.0", staged_jar, staged_sources, dep_only_jar, repo_root=repo_root
            )

    def test_standalone_javadoc_constant_values_anchor_handling(self):
        repo_root = self.root / "lc-const-workspace"
        (repo_root / "gradle.properties").parent.mkdir(parents=True)
        (repo_root / "gradle.properties").write_text("VERSION_NAME=3.0.0\n", encoding="utf-8")

        pkg_dir = repo_root / "layout-compiler/src/main/java/mobi/parchment/layoutcompiler"
        pkg_dir.mkdir(parents=True)
        plugin_src = "package mobi.parchment.layoutcompiler;\npublic final class ParchmentLayoutCompilerPlugin {}\n"
        (pkg_dir / "ParchmentLayoutCompilerPlugin.java").write_text(plugin_src, encoding="utf-8")

        jar_entries = {
            LAYOUT_COMPILER_DESCRIPTOR: f"implementation-class={LAYOUT_COMPILER_IMPL_CLASS}\n",
            "mobi/parchment/layoutcompiler/ParchmentLayoutCompilerPlugin.class": _class_bytes(
                "mobi/parchment/layoutcompiler/ParchmentLayoutCompilerPlugin", 0x0001
            ),
        }
        source_entries = {
            "mobi/parchment/layoutcompiler/ParchmentLayoutCompilerPlugin.java": plugin_src,
        }
        base_docs = {
            "index.html": (
                '<title>Parchment Layout Compiler 3.0.0 API</title>'
                '<a href="mobi/parchment/layoutcompiler/package-summary.html"></a>'
            ),
            "allclasses.html": "",
            "overview-tree.html": "",
            "index-files/index-1.html": "",
            "mobi/parchment/layoutcompiler/package-summary.html": (
                '<a href="package-tree.html"></a>'
                '<a href="../../../index-files/index-1.html"></a>'
                '<a href="../../../constant-values.html"></a>'
                '<a href="ParchmentLayoutCompilerPlugin.html"></a>'
            ),
            "mobi/parchment/layoutcompiler/package-tree.html": "",
            "mobi/parchment/layoutcompiler/ParchmentLayoutCompilerPlugin.html": (
                '<section id="apply(org.gradle.api.Project)"></section>'
            ),
            "stylesheet.css": "body { font-family: sans-serif; }",
        }

        staged_jar = self._write_plugin_jar(self.root / "lc-const.jar", jar_entries)
        staged_sources = self._write_plugin_jar(self.root / "lc-const-sources.jar", source_entries)

        # 1. Broken JDK 17 constant-values.html (#mobi.parchment TOC link vs full package section id)
        broken_docs = dict(
            base_docs,
            **{
                "constant-values.html": (
                    '<a href="#mobi.parchment">mobi.parchment.*</a>'
                    '<section class="constants-summary" id="mobi.parchment.layoutcompiler"></section>'
                )
            },
        )
        broken_jar = self._write_standalone_docs_zip(self.root / "lc-const-broken.jar", broken_docs)
        with self.assertRaisesRegex(ValueError, r"constant-values\.html.*#mobi\.parchment"):
            check_resolved_archives(
                "layout-compiler", "3.0.0", staged_jar, staged_sources, broken_jar, repo_root=repo_root
            )

        # 2. Patched JDK 17 constant-values.html (<span id="mobi.parchment"></span> anchor injected)
        patched_docs = dict(
            base_docs,
            **{
                "constant-values.html": (
                    '<a href="#mobi.parchment">mobi.parchment.*</a>'
                    '<section class="constants-summary" id="mobi.parchment.layoutcompiler">'
                    '<span id="mobi.parchment"></span></section>'
                )
            },
        )
        patched_jar = self._write_standalone_docs_zip(self.root / "lc-const-patched.jar", patched_docs)
        check_resolved_archives(
            "layout-compiler", "3.0.0", staged_jar, staged_sources, patched_jar, repo_root=repo_root
        )

        # 3. JDK 21 constant-values.html (section id already uses two-segment prefix id="mobi.parchment")
        jdk21_docs = dict(
            base_docs,
            **{
                "constant-values.html": (
                    '<a href="#mobi.parchment">mobi.parchment.*</a>'
                    '<section class="constants-summary" id="mobi.parchment"></section>'
                )
            },
        )
        jdk21_jar = self._write_standalone_docs_zip(self.root / "lc-const-jdk21.jar", jdk21_docs)
        check_resolved_archives(
            "layout-compiler", "3.0.0", staged_jar, staged_sources, jdk21_jar, repo_root=repo_root
        )
