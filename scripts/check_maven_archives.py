"""Check the actual Maven source and Javadoc artifacts without network access."""
import argparse
from contextlib import contextmanager
import hashlib
from html.parser import HTMLParser
import importlib.util
import io
import json
from pathlib import Path
import posixpath
import re
import struct
import sys
from urllib.parse import unquote, urlsplit
import xml.etree.ElementTree as ET
from zipfile import BadZipFile, ZipFile


def _load_release_manifest():
    manifest_path = Path(__file__).resolve().with_name("release_manifest.py")
    for name in ("release_manifest", "scripts.release_manifest"):
        existing = sys.modules.get(name)
        if existing is not None and getattr(existing, "__file__", None):
            if Path(existing.__file__).resolve() == manifest_path:
                return existing
    spec = importlib.util.spec_from_file_location("release_manifest", manifest_path)
    if spec is None or spec.loader is None:
        raise RuntimeError(f"Unable to load {manifest_path}")
    module = importlib.util.module_from_spec(spec)
    sys.modules["release_manifest"] = module
    spec.loader.exec_module(module)
    return module


_MANIFEST = _load_release_manifest()
_PLUGIN_SPEC = _MANIFEST.default_plugin_artifact()
_PLUGIN_MARKER = _PLUGIN_SPEC.marker

ACC_PUBLIC = 0x0001
ACC_SYNTHETIC = 0x1000
BOOKMARKS_MANIFEST = Path(__file__).resolve().parent / "dokka_2_4_0_bookmarks.json"
MAVEN_GROUP_ID = _MANIFEST.MAVEN_GROUP_ID
PRODUCT_NAMES = _MANIFEST.product_names()
LAYOUT_COMPILER_ARTIFACT_ID = _PLUGIN_SPEC.artifact_id
LAYOUT_COMPILER_PLUGIN_ID = _PLUGIN_MARKER.plugin_id
LAYOUT_COMPILER_DESCRIPTOR = _PLUGIN_MARKER.descriptor
LAYOUT_COMPILER_IMPL_CLASS = _PLUGIN_MARKER.implementation_class
LAYOUT_COMPILER_MARKER_GROUP = _PLUGIN_MARKER.group_id
LAYOUT_COMPILER_MARKER_ARTIFACT = _PLUGIN_MARKER.artifact_id
ADPF_EXPECTED_SOS = (
    "jni/arm64-v8a/libparchment_adpf.so",
    "jni/x86_64/libparchment_adpf.so",
    "jni/armeabi-v7a/libparchment_adpf.so",
    "jni/x86/libparchment_adpf.so",
)
ADPF_ELF64_SOS = (
    "jni/arm64-v8a/libparchment_adpf.so",
    "jni/x86_64/libparchment_adpf.so",
)
ADPF_ELF32_SOS = (
    "jni/armeabi-v7a/libparchment_adpf.so",
    "jni/x86/libparchment_adpf.so",
)
ELF64_PAGE_ALIGNMENT = 0x4000
ELF_PT_LOAD = 1
ELF_PT_DYNAMIC = 2
ELF_PT_NOTE = 4
ELF_PT_GNU_STACK = 0x6474E551
ELF_PT_GNU_RELRO = 0x6474E552
ELF_PF_X = 0x1
ELF_SHT_STRTAB = 3
ELF_SHT_DYNAMIC = 6
ELF_SHT_NOTE = 7
ELF_SHT_DYNSYM = 11
ELF_DT_NULL = 0
ELF_DT_NEEDED = 1
ELF_DT_BIND_NOW = 24
ELF_DT_FLAGS = 30
ELF_DT_FLAGS_1 = 0x6FFFFFFB
ELF_DF_BIND_NOW = 0x8
ELF_DF_1_NOW = 0x1
ELF_STB_GLOBAL = 1
ELF_STB_WEAK = 2
ELF_STT_FUNC = 2
ELF_SHN_UNDEF = 0
ELF_NT_GNU_BUILD_ID = 3
ELF_GNU_NOTE_NAME = b"GNU\x00"
ADPF_ALLOWED_NEEDED = frozenset({"libc.so", "libdl.so"})
ADPF_EXPECTED_JNI_SYMBOLS = frozenset({
    "Java_mobi_parchment_adpf_AdpfNativeBridge_nativeIsSupported",
    "Java_mobi_parchment_adpf_AdpfNativeBridge_nativeCreateSessionForCurrentThread",
    "Java_mobi_parchment_adpf_AdpfNativeBridge_nativeNotifyWorkloadIncrease",
    "Java_mobi_parchment_adpf_AdpfNativeBridge_nativeCloseSession",
})


class Page(HTMLParser):
    def __init__(self, html):
        super().__init__()
        self.anchors = set()
        self.links = set()
        self.title = ""
        self.in_title = False
        self.feed(html)
        self.close()

    def handle_starttag(self, tag, attrs):
        data = dict(attrs)
        if tag == "base":
            raise ValueError("A base URL can redirect offline links outside the JAR")
        if tag == "title":
            self.in_title = True
        if data.get("id"):
            if data["id"] in self.anchors:
                raise ValueError(f"Duplicate id {data['id']}")
            self.anchors.add(data["id"])
        if tag == "a" and data.get("name"):
            self.anchors.add(data["name"])
        if tag in ("a", "area", "link") and "href" in data:
            self.links.add(data["href"] or "")
        if tag in ("script", "img", "iframe") and "src" in data:
            self.links.add(data["src"] or "")

    def handle_endtag(self, tag):
        if tag == "title":
            self.in_title = False

    def handle_data(self, data):
        if self.in_title:
            self.title += data


def _parse_classfile(data):
    """Extract (internal_name, access_flags, inner_classes) from JVMS classfile bytes."""
    magic, _, _, cp_count = struct.unpack_from(">IHHH", data, 0)
    if magic != 0xCAFEBABE:
        raise ValueError("Invalid Java classfile header")
    pos = 10
    cp = [None] * cp_count
    index = 1
    while index < cp_count:
        tag = data[pos]
        pos += 1
        if tag == 1:  # CONSTANT_Utf8
            length, = struct.unpack_from(">H", data, pos)
            pos += 2
            cp[index] = ("Utf8", data[pos:pos + length].decode("utf-8", "replace"))
            pos += length
        elif tag in (3, 4):  # Integer, Float
            pos += 4
        elif tag in (5, 6):  # Long, Double (occupy two constant pool slots)
            pos += 8
            index += 1
        elif tag in (7, 8, 16, 19, 20):  # Class, String, MethodType, Module, Package
            ref, = struct.unpack_from(">H", data, pos)
            pos += 2
            cp[index] = (tag, ref)
        elif tag in (9, 10, 11, 12, 17, 18):  # Fieldref..InvokeDynamic
            pos += 4
        elif tag == 15:  # MethodHandle
            pos += 3
        else:
            raise ValueError(f"Unsupported constant pool tag {tag}")
        index += 1

    access_flags, this_class, _, iface_count = struct.unpack_from(">HHHH", data, pos)
    pos += 8 + 2 * iface_count
    for _ in range(2):  # fields, then methods
        member_count, = struct.unpack_from(">H", data, pos)
        pos += 2
        for _ in range(member_count):
            _, _, _, attr_count = struct.unpack_from(">HHHH", data, pos)
            pos += 8
            for _ in range(attr_count):
                _, attr_len = struct.unpack_from(">HI", data, pos)
                pos += 6 + attr_len

    attr_count, = struct.unpack_from(">H", data, pos)
    pos += 2
    inner_classes = []
    for _ in range(attr_count):
        name_idx, attr_len = struct.unpack_from(">HI", data, pos)
        pos += 6
        if cp[name_idx][1] == "InnerClasses":
            num, = struct.unpack_from(">H", data, pos)
            cursor = pos + 2
            for _ in range(num):
                inner_idx, outer_idx, inner_name_idx, inner_flags = struct.unpack_from(">HHHH", data, cursor)
                cursor += 8
                inner_cls = cp[cp[inner_idx][1]][1] if inner_idx else None
                outer_cls = cp[cp[outer_idx][1]][1] if outer_idx else None
                inner_name = cp[inner_name_idx][1] if inner_name_idx else None
                inner_classes.append((inner_cls, outer_cls, inner_name, inner_flags))
        pos += attr_len
    return cp[cp[this_class][1]][1], access_flags, inner_classes


def _public_pages_from_classes_zip(classes_jar):
    class_flags = {}
    inner_info = {}
    for name in classes_jar.namelist():
        if not name.endswith(".class"):
            continue
        base_name = posixpath.basename(name)
        if base_name in ("package-info.class", "module-info.class"):
            continue
        internal_name, flags, inners = _parse_classfile(classes_jar.read(name))
        class_flags[internal_name] = flags
        for inner_cls, outer_cls, inner_name, inner_flags in inners:
            if inner_cls == internal_name:
                inner_info[internal_name] = (outer_cls, inner_name, inner_flags)

    def is_public_api_type(cls):
        if cls.endswith("/R") or "/R$" in cls or cls.endswith("/BuildConfig"):
            return False
        flags = class_flags.get(cls, 0)
        if flags & ACC_SYNTHETIC:
            return False
        if cls in inner_info:
            outer_cls, inner_name, inner_flags = inner_info[cls]
            if not outer_cls or not inner_name or (inner_flags & ACC_SYNTHETIC):
                return False
            if not (inner_flags & ACC_PUBLIC):
                return False
            return is_public_api_type(outer_cls)
        return bool(flags & ACC_PUBLIC)

    return {cls.replace("$", ".") + ".html" for cls in class_flags if is_public_api_type(cls)}


def public_pages_from_aar(aar_path):
    """Return expected Javadoc HTML paths for all publicly accessible top-level and nested types."""
    with ZipFile(aar_path) as aar:
        classes_bytes = aar.read("classes.jar")
    with ZipFile(io.BytesIO(classes_bytes)) as classes_jar:
        return _public_pages_from_classes_zip(classes_jar)


def public_pages_from_jar(jar_path):
    """Return expected Javadoc HTML paths for all publicly accessible top-level and nested types in a JAR."""
    with _open_verified_zip(jar_path) as jar:
        return _public_pages_from_classes_zip(jar)


def published_dokka_bookmarks(module):
    """Return all published 2.4.0 Dokka pages and member bookmarks for the module."""
    manifest = json.loads(BOOKMARKS_MANIFEST.read_text(encoding="utf-8"))
    modules = ("library", "recyclerview") if module == "recyclerview" else ("library",)
    bookmarks = []
    for name in modules:
        section = manifest[name]
        bookmarks.extend(section["pages"])
        bookmarks.extend(section["anchors"])
    return bookmarks


def check_link(files, pages, source, href):
    if not href or not href.strip():
        raise ValueError(f"{source} contains a blank href")
    url = urlsplit(href)
    if url.scheme or url.netloc:
        return
    path = source
    if url.path:
        path = posixpath.join(posixpath.dirname(source), unquote(url.path))
        path = posixpath.normpath(path + ("index.html" if path.endswith("/") else ""))
    if path not in files:
        raise ValueError(f"{source} links to missing file {href}")
    if path in pages and url.fragment and url.fragment.lower() != "top":
        anchors = pages[path].anchors
        if url.fragment not in anchors and unquote(url.fragment) not in anchors:
            raise ValueError(f"{source} links to missing anchor {href}")


def css_targets(css):
    for match in re.finditer(r"""url\(\s*['"]?([^)'"]+)""", css):
        href = match.group(1).strip()
        if not href.startswith("data:"):
            yield href


def search_targets(jar):
    # JDK 21 writes JSON assignments. Parse only the data, never execute the JavaScript.
    for kind in ("package", "type", "member", "tag"):
        script = jar.read(f"{kind}-search-index.js").decode("utf-8")
        entries, _ = json.JSONDecoder().raw_decode(script.partition("=")[2].lstrip())
        if not entries and kind != "tag":
            raise ValueError(f"Empty {kind} index")
        for entry in entries:
            label = entry["l"]
            if kind == "member":
                page = entry["p"].replace(".", "/") + "/" + entry["c"] + ".html"
                yield page + "#" + entry.get("u", label)
            elif "u" in entry:
                yield entry["u"]
            elif kind == "package":
                yield label.replace(".", "/") + "/package-summary.html"
            else:
                yield entry["p"].replace(".", "/") + "/" + label + ".html"


def check_sources(jar, root):
    sources = {file.relative_to(root).as_posix(): file for file in root.rglob("*.java")}
    archived = {file for file in jar.namelist() if file.endswith(".java")}
    if not sources or archived != sources.keys():
        raise ValueError(f"Source file list mismatch {sorted(archived ^ sources.keys())}")
    public_pages = set()
    for name, file in sources.items():
        contents = file.read_bytes()
        if jar.read(name) != contents:
            raise ValueError(f"Stale source {name}")
        if posixpath.basename(name) != "package-info.java" and re.search(rb"^public\s", contents, flags=re.MULTILINE):
            public_pages.add(name.removesuffix(".java") + ".html")
    return public_pages


def _open_verified_zip(path):
    jar = ZipFile(path)
    try:
        if len(set(jar.namelist())) != len(jar.namelist()) or jar.testzip() is not None:
            raise ValueError(f"Duplicate or corrupt entries in {path.name}")
    except Exception:
        jar.close()
        raise
    return jar


def _align4(size):
    return (size + 3) & ~3


def _read_elf_cstr(data, tab_off, tab_size, idx, label):
    if idx >= tab_size:
        raise ValueError(f"{label} ELF string offset {idx} out of bounds (table size {tab_size})")
    start = tab_off + idx
    end = tab_off + tab_size
    nul = data.find(b"\x00", start, end)
    if nul == -1:
        raise ValueError(f"{label} contains unterminated ELF string at offset {idx}")
    try:
        return data[start:nul].decode("utf-8")
    except UnicodeDecodeError as error:
        raise ValueError(f"{label} contains non-UTF-8 ELF string at offset {idx}") from error


def _check_no_gnu_build_id_note(data, offset, size, label):
    if offset > len(data) or size > len(data) - offset:
        raise ValueError(f"{label} ELF note range extends past EOF")
    cursor = offset
    end = offset + size
    while cursor + 12 <= end:
        namesz, descsz, note_type = struct.unpack_from("<III", data, cursor)
        name_start = cursor + 12
        name_end = name_start + namesz
        desc_start = name_start + _align4(namesz)
        desc_end = desc_start + descsz
        if name_end > end or desc_end > end:
            raise ValueError(f"{label} contains truncated ELF note entry")
        if data[name_start:name_end] == ELF_GNU_NOTE_NAME and note_type == ELF_NT_GNU_BUILD_ID:
            raise ValueError(
                f"{label} contains a non-deterministic GNU build-ID note (expected -Wl,--build-id=none)"
            )
        cursor = desc_start + _align4(descsz)


def _check_elf_adpf_binary(data, label, *, expected_class):
    """Validate ELF64/ELF32 layout, 16 KB alignment (ELF64), NX, full RELRO, DT_NEEDED, .dynsym, and no build-ID."""
    is_elf64 = expected_class == 2
    kind = "ELF64" if is_elf64 else "ELF32"
    min_ehdr = 64 if is_elf64 else 52
    min_phent = 56 if is_elf64 else 32
    min_shent = 64 if is_elf64 else 40

    if len(data) < min_ehdr:
        raise ValueError(f"{label} is too small to be an {kind} binary ({len(data)} bytes)")
    if data[:4] != b"\x7fELF":
        raise ValueError(f"{label} does not start with ELF magic")
    ei_class, ei_data = data[4], data[5]
    if ei_class != expected_class:
        raise ValueError(f"{label} expected {kind} (EI_CLASS={expected_class}), got EI_CLASS={ei_class}")
    if ei_data != 1:
        raise ValueError(f"{label} expected little-endian {kind} (EI_DATA=1), got EI_DATA={ei_data}")

    if is_elf64:
        (
            e_phoff, e_shoff, _, _, e_phentsize, e_phnum, e_shentsize, e_shnum, e_shstrndx
        ) = struct.unpack_from("<QQIHHHHHH", data, 32)
    else:
        (
            e_phoff, e_shoff, _, _, e_phentsize, e_phnum, e_shentsize, e_shnum, e_shstrndx
        ) = struct.unpack_from("<IIIHHHHHH", data, 28)

    if e_phoff < min_ehdr or e_phentsize < min_phent or e_phnum == 0:
        raise ValueError(
            f"{label} has invalid {kind} program header table "
            f"(e_phoff={e_phoff}, e_phentsize={e_phentsize}, e_phnum={e_phnum})"
        )
    table_end = e_phoff + e_phentsize * e_phnum
    if table_end > len(data):
        raise ValueError(
            f"{label} {kind} program header table extends past EOF ({table_end} > {len(data)})"
        )

    pt_load_count = 0
    pt_dynamic_count = 0
    gnu_stack_flags = []
    pt_gnu_relro_count = 0
    pt_notes = []
    for index in range(e_phnum):
        offset = e_phoff + index * e_phentsize
        if is_elf64:
            p_type, p_flags, p_offset, p_vaddr, _, p_filesz, _, p_align = struct.unpack_from(
                "<IIQQQQQQ", data, offset
            )
        else:
            p_type, p_offset, p_vaddr, _, p_filesz, _, p_flags, p_align = struct.unpack_from(
                "<IIIIIIII", data, offset
            )
        if p_type == ELF_PT_LOAD:
            pt_load_count += 1
            if is_elf64:
                if (
                    p_align < ELF64_PAGE_ALIGNMENT
                    or (p_align & (p_align - 1)) != 0
                    or (p_align % ELF64_PAGE_ALIGNMENT) != 0
                ):
                    raise ValueError(
                        f"{label} PT_LOAD segment {index} has p_align=0x{p_align:x}; "
                        f"expected a power-of-two 16 KB multiple (>= 0x{ELF64_PAGE_ALIGNMENT:x})"
                    )
                if (p_vaddr % p_align) != (p_offset % p_align):
                    raise ValueError(
                        f"{label} PT_LOAD segment {index} violates mmap congruence "
                        f"(p_vaddr=0x{p_vaddr:x}, p_offset=0x{p_offset:x}, p_align=0x{p_align:x})"
                    )
        elif p_type == ELF_PT_DYNAMIC:
            pt_dynamic_count += 1
            if p_offset > len(data) or p_filesz > len(data) - p_offset:
                raise ValueError(f"{label} PT_DYNAMIC segment extends past EOF")
        elif p_type == ELF_PT_GNU_STACK:
            gnu_stack_flags.append(p_flags)
        elif p_type == ELF_PT_GNU_RELRO:
            pt_gnu_relro_count += 1
        elif p_type == ELF_PT_NOTE:
            pt_notes.append((p_offset, p_filesz))

    if pt_load_count == 0:
        raise ValueError(f"{label} contains no PT_LOAD segments")
    if not gnu_stack_flags:
        raise ValueError(f"{label} is missing PT_GNU_STACK (non-executable stack)")
    if any((flags & ELF_PF_X) != 0 for flags in gnu_stack_flags):
        raise ValueError(f"{label} has executable PT_GNU_STACK (p_flags={gnu_stack_flags})")
    if pt_gnu_relro_count == 0:
        raise ValueError(f"{label} is missing PT_GNU_RELRO")
    for note_off, note_size in pt_notes:
        _check_no_gnu_build_id_note(data, note_off, note_size, label)

    if e_shoff < min_ehdr or e_shentsize < min_shent or e_shnum == 0:
        raise ValueError(
            f"{label} is missing valid {kind} section header table "
            f"(e_shoff={e_shoff}, e_shentsize={e_shentsize}, e_shnum={e_shnum})"
        )
    sh_end = e_shoff + e_shentsize * e_shnum
    if sh_end > len(data):
        raise ValueError(
            f"{label} {kind} section header table extends past EOF ({sh_end} > {len(data)})"
        )

    sh_fmt = "<IIQQQQIIQQ" if is_elf64 else "<IIIIIIIIII"
    shdrs = [
        struct.unpack_from(sh_fmt, data, e_shoff + index * e_shentsize)
        for index in range(e_shnum)
    ]

    shstr_bounds = None
    if 0 < e_shstrndx < e_shnum:
        shstr = shdrs[e_shstrndx]
        if shstr[1] == ELF_SHT_STRTAB and shstr[4] <= len(data) and shstr[5] <= len(data) - shstr[4]:
            shstr_bounds = (shstr[4], shstr[5])

    dynamic_sections = []
    dynsym_sections = []
    for sh_name, sh_type, _, _, sh_offset, sh_size, sh_link, _, _, sh_entsize in shdrs:
        if shstr_bounds is not None:
            section_name = _read_elf_cstr(data, shstr_bounds[0], shstr_bounds[1], sh_name, label)
            if section_name == ".note.gnu.build-id":
                raise ValueError(
                    f"{label} contains .note.gnu.build-id section (expected -Wl,--build-id=none)"
                )
        if sh_type == ELF_SHT_NOTE:
            _check_no_gnu_build_id_note(data, sh_offset, sh_size, label)
        elif sh_type == ELF_SHT_DYNAMIC:
            dynamic_sections.append((sh_offset, sh_size, sh_link, sh_entsize))
        elif sh_type == ELF_SHT_DYNSYM:
            dynsym_sections.append((sh_offset, sh_size, sh_link, sh_entsize))

    if pt_dynamic_count == 0 or len(dynamic_sections) != 1:
        raise ValueError(f"{label} expected exactly one .dynamic section and PT_DYNAMIC segment")
    if len(dynsym_sections) != 1:
        raise ValueError(f"{label} expected exactly one .dynsym section")

    def linked_strtab(sh_link, owner):
        if sh_link >= e_shnum:
            raise ValueError(f"{label} {owner} sh_link {sh_link} out of bounds")
        strtab = shdrs[sh_link]
        if strtab[1] != ELF_SHT_STRTAB or strtab[4] > len(data) or strtab[5] > len(data) - strtab[4]:
            raise ValueError(f"{label} {owner} does not link to a valid SHT_STRTAB section")
        return strtab[4], strtab[5]

    dyn_off, dyn_size, dyn_link, dyn_entsize = dynamic_sections[0]
    min_dyn_ent = 16 if is_elf64 else 8
    dyn_step = dyn_entsize or min_dyn_ent
    if dyn_off > len(data) or dyn_size > len(data) - dyn_off or dyn_step < min_dyn_ent or dyn_size % dyn_step != 0:
        raise ValueError(f"{label} has malformed .dynamic section")
    dynstr_off, dynstr_size = linked_strtab(dyn_link, ".dynamic")
    dyn_fmt = "<qQ" if is_elf64 else "<iI"
    needed = []
    bind_now = False
    for pos in range(dyn_off, dyn_off + dyn_size, dyn_step):
        d_tag, d_val = struct.unpack_from(dyn_fmt, data, pos)
        if d_tag == ELF_DT_NULL:
            break
        if d_tag == ELF_DT_NEEDED:
            needed.append(_read_elf_cstr(data, dynstr_off, dynstr_size, d_val, label))
        elif d_tag == ELF_DT_BIND_NOW:
            bind_now = True
        elif d_tag == ELF_DT_FLAGS and (d_val & ELF_DF_BIND_NOW):
            bind_now = True
        elif d_tag == ELF_DT_FLAGS_1 and (d_val & ELF_DF_1_NOW):
            bind_now = True

    if not bind_now:
        raise ValueError(f"{label} lacks full RELRO BIND_NOW dynamic flag")
    if not needed:
        raise ValueError(f"{label} declares no DT_NEEDED shared libraries")
    forbidden_needed = sorted(set(needed) - ADPF_ALLOWED_NEEDED)
    if forbidden_needed:
        raise ValueError(f"{label} links forbidden DT_NEEDED libraries: {forbidden_needed}")

    sym_off, sym_size, sym_link, sym_entsize = dynsym_sections[0]
    min_sym_ent = 24 if is_elf64 else 16
    sym_step = sym_entsize or min_sym_ent
    if sym_off > len(data) or sym_size > len(data) - sym_off or sym_step < min_sym_ent or sym_size % sym_step != 0:
        raise ValueError(f"{label} has malformed .dynsym section")
    symstr_off, symstr_size = linked_strtab(sym_link, ".dynsym")
    exported_funcs = set()
    non_func_exports = set()
    for pos in range(sym_off, sym_off + sym_size, sym_step):
        if is_elf64:
            st_name, st_info, _, st_shndx, _, _ = struct.unpack_from("<IBBHQQ", data, pos)
        else:
            st_name, _, _, st_info, _, st_shndx = struct.unpack_from("<IIIBBH", data, pos)
        bind = st_info >> 4
        sym_type = st_info & 0xF
        if st_shndx != ELF_SHN_UNDEF and bind in (ELF_STB_GLOBAL, ELF_STB_WEAK):
            sym_name = _read_elf_cstr(data, symstr_off, symstr_size, st_name, label)
            if sym_type == ELF_STT_FUNC:
                exported_funcs.add(sym_name)
            else:
                non_func_exports.add(sym_name)

    if non_func_exports:
        raise ValueError(f"{label} exports non-function .dynsym symbols: {sorted(non_func_exports)}")
    if exported_funcs != ADPF_EXPECTED_JNI_SYMBOLS:
        missing = sorted(ADPF_EXPECTED_JNI_SYMBOLS - exported_funcs)
        unexpected = sorted(exported_funcs - ADPF_EXPECTED_JNI_SYMBOLS)
        raise ValueError(
            f"{label} exported .dynsym symbols mismatch (missing={missing}, unexpected={unexpected})"
        )


def check_elf64_16kb_alignment(data, label):
    """Validate ELF64 16 KB alignment, NX, full RELRO, DT_NEEDED allowlist, JNI exports, and no build-ID."""
    _check_elf_adpf_binary(data, label, expected_class=2)


def check_elf32_binary(data, label):
    """Validate ELF32 layout, NX, full RELRO, DT_NEEDED allowlist, JNI exports, and no build-ID."""
    _check_elf_adpf_binary(data, label, expected_class=1)


def check_aar_proguard_rules(module, aar_path, repo_root=None):
    """Verify AAR proguard.txt exists, is non-empty, and matches module consumer-rules.pro when available."""
    if module not in ("library", "recyclerview", "adpf"):
        return
    with _open_verified_zip(aar_path) as aar:
        if "proguard.txt" not in aar.namelist():
            raise ValueError(f"{aar_path.name} is missing proguard.txt")
        raw_actual = aar.read("proguard.txt")
    try:
        actual_text = raw_actual.decode("utf-8")
    except UnicodeDecodeError as error:
        raise ValueError(f"{aar_path.name} proguard.txt is not valid UTF-8") from error
    normalized_actual = actual_text.replace("\r\n", "\n").strip()
    if not normalized_actual:
        raise ValueError(f"{aar_path.name} proguard.txt must not be empty")
    if repo_root is not None:
        expected_path = Path(repo_root) / module / "consumer-rules.pro"
        if not expected_path.is_file():
            raise ValueError(f"Missing consumer rules source {expected_path}")
        expected_text = expected_path.read_text(encoding="utf-8").replace("\r\n", "\n").strip()
        if normalized_actual != expected_text:
            raise ValueError(
                f"{aar_path.name} proguard.txt differs from {module}/consumer-rules.pro"
            )


def check_aar_native_libs(module, aar_path):
    """Enforce pure-Java (library/recyclerview) and ELF64 16 KB / ELF32 / no-stray-so (adpf) invariants."""
    with _open_verified_zip(aar_path) as aar:
        names = aar.namelist()
        if module in ("library", "recyclerview"):
            stray_sos = sorted(name for name in names if name.endswith(".so"))
            if stray_sos:
                raise ValueError(
                    f"{aar_path.name} must not contain native .so libraries: {stray_sos}"
                )
            return
        if module == "adpf":
            libcxx = sorted(
                name for name in names if posixpath.basename(name) == "libc++_shared.so"
            )
            if libcxx:
                raise ValueError(f"{aar_path.name} must not bundle libc++_shared.so: {libcxx}")
            expected_set = set(ADPF_EXPECTED_SOS)
            actual_sos = [name for name in names if name.endswith(".so")]
            unexpected = sorted(so for so in actual_sos if so not in expected_set)
            if unexpected:
                raise ValueError(
                    f"{aar_path.name} contains unexpected native libraries: {unexpected}"
                )
            name_set = set(names)
            missing = [expected for expected in ADPF_EXPECTED_SOS if expected not in name_set]
            if missing:
                raise ValueError(f"{aar_path.name} is missing native libraries: {missing}")
            for so_name in ADPF_ELF64_SOS:
                check_elf64_16kb_alignment(aar.read(so_name), f"{aar_path.name}:{so_name}")
            for so_name in ADPF_ELF32_SOS:
                check_elf32_binary(aar.read(so_name), f"{aar_path.name}:{so_name}")


def check_plugin_jar(jar_path):
    """Enforce Gradle plugin descriptor, pure-Java, zero-.so, and zero-Kotlin-stdlib invariants."""
    with _open_verified_zip(jar_path) as jar:
        names = jar.namelist()
        name_set = set(names)
        stray_sos = sorted(name for name in names if name.endswith(".so"))
        if stray_sos:
            raise ValueError(f"{jar_path.name} must not contain native .so libraries: {stray_sos}")
        kotlin_entries = sorted(
            name
            for name in names
            if (name.startswith("kotlin/") and name.endswith(".class"))
            or name.startswith("META-INF/kotlin-stdlib")
        )
        if kotlin_entries:
            raise ValueError(
                f"{jar_path.name} must not bundle Kotlin stdlib classes: {kotlin_entries[:5]}"
            )
        if LAYOUT_COMPILER_DESCRIPTOR not in name_set:
            raise ValueError(
                f"{jar_path.name} is missing plugin descriptor {LAYOUT_COMPILER_DESCRIPTOR}"
            )
        descriptor_text = jar.read(LAYOUT_COMPILER_DESCRIPTOR).decode("utf-8")
        props = {}
        for raw_line in descriptor_text.splitlines():
            line = raw_line.strip()
            if not line or line.startswith(("#", "!")):
                continue
            key, sep, value = line.partition("=")
            if not sep:
                raise ValueError(
                    f"Malformed property line in {LAYOUT_COMPILER_DESCRIPTOR}: {raw_line}"
                )
            props[key.strip()] = value.strip()
        impl = props.get("implementation-class")
        if impl != LAYOUT_COMPILER_IMPL_CLASS:
            raise ValueError(
                f"{jar_path.name} {LAYOUT_COMPILER_DESCRIPTOR} expected "
                f"implementation-class={LAYOUT_COMPILER_IMPL_CLASS}, got {impl!r}"
            )
        impl_entry = LAYOUT_COMPILER_IMPL_CLASS.replace(".", "/") + ".class"
        if impl_entry not in name_set:
            raise ValueError(f"{jar_path.name} is missing implementation class {impl_entry}")


def _pom_text(element, field, label):
    node = element.find(f"{{*}}{field}")
    value = node.text.strip() if node is not None and node.text else ""
    if not value:
        raise ValueError(f"{label} is missing <{field}>")
    return value


def _check_central_portal_metadata(root, label):
    for field in ("name", "description", "url"):
        _pom_text(root, field, label)
    licenses = root.findall("{*}licenses/{*}license")
    if not licenses:
        raise ValueError(f"{label} is missing <licenses>")
    for lic in licenses:
        _pom_text(lic, "name", label)
        _pom_text(lic, "url", label)
    developers = root.findall("{*}developers/{*}developer")
    if not developers:
        raise ValueError(f"{label} is missing <developers>")
    for dev in developers:
        _pom_text(dev, "id", label)
        _pom_text(dev, "name", label)
    scm = root.find("{*}scm")
    if scm is None:
        raise ValueError(f"{label} is missing <scm>")
    for field in ("url", "connection", "developerConnection"):
        _pom_text(scm, field, label)


def check_plugin_pom(pom_path, expected_version):
    label = pom_path.name
    root = ET.parse(pom_path).getroot()
    packaging_node = root.find("{*}packaging")
    packaging = packaging_node.text.strip() if packaging_node is not None and packaging_node.text else None
    if packaging not in (None, "jar"):
        raise ValueError(f"{label} expected jar packaging, got {packaging!r}")
    actual_coords = tuple(_pom_text(root, field, label) for field in ("groupId", "artifactId", "version"))
    expected_coords = (MAVEN_GROUP_ID, LAYOUT_COMPILER_ARTIFACT_ID, expected_version)
    if actual_coords != expected_coords:
        raise ValueError(f"{label} coordinates {actual_coords} do not match expected {expected_coords}")
    deps = root.findall("{*}dependencies/{*}dependency")
    if deps:
        raise ValueError(f"{label} must declare zero dependencies, found {len(deps)}")
    _check_central_portal_metadata(root, label)


def check_marker_pom(marker_pom_path, expected_version):
    label = marker_pom_path.name
    root = ET.parse(marker_pom_path).getroot()
    packaging = _pom_text(root, "packaging", label)
    if packaging != "pom":
        raise ValueError(f"{label} must use <packaging>pom</packaging>, got {packaging!r}")
    actual_coords = tuple(_pom_text(root, field, label) for field in ("groupId", "artifactId", "version"))
    expected_coords = (LAYOUT_COMPILER_MARKER_GROUP, LAYOUT_COMPILER_MARKER_ARTIFACT, expected_version)
    if actual_coords != expected_coords:
        raise ValueError(f"{label} coordinates {actual_coords} do not match expected {expected_coords}")
    deps = root.findall("{*}dependencies/{*}dependency")
    if len(deps) != 1:
        raise ValueError(f"{label} must declare exactly 1 dependency, found {len(deps)}")
    actual_dep = tuple(_pom_text(deps[0], field, label) for field in ("groupId", "artifactId", "version"))
    expected_dep = (MAVEN_GROUP_ID, LAYOUT_COMPILER_ARTIFACT_ID, expected_version)
    if actual_dep != expected_dep:
        raise ValueError(f"{label} dependency {actual_dep} does not match expected {expected_dep}")
    _check_central_portal_metadata(root, label)


def _resolved_local_targets(source, links):
    source_dir = posixpath.dirname(source)
    targets = set()
    for href in links:
        parsed = urlsplit(href)
        if not parsed.scheme and not parsed.netloc and parsed.path:
            targets.add(posixpath.normpath(posixpath.join(source_dir, unquote(parsed.path))))
    return targets


def check_docs(jar, title, public_pages, bridge, extra_bookmarks=(), adpf=False, standalone=False):
    files = set(jar.namelist())
    pages = {}
    for path in sorted(files):
        if path.endswith(".html"):
            try:
                pages[path] = Page(jar.read(path).decode("utf-8"))
            except ValueError as error:
                raise ValueError(f"{path} {error}") from error
    if standalone:
        required = public_pages | {"index.html", "allclasses.html", "overview-tree.html", "index-files/index-1.html"}
        if "deprecated-list.html" in files:
            required.add("deprecated.html")
    else:
        required = public_pages | {"index.html", "allclasses.html", "deprecated.html"}
    if required - pages.keys():
        raise ValueError(f"Missing Javadoc pages {sorted(required - pages.keys())}")
    if title not in pages["index.html"].title:
        raise ValueError(f"Expected title containing {title}")
    for path, page in pages.items():
        for href in sorted(page.links):
            check_link(files, pages, path, href)
    for path in sorted(files):
        if path.endswith(".css"):
            for href in css_targets(jar.read(path).decode("utf-8")):
                check_link(files, pages, path, href)
    search_origin = "index.html" if standalone else "search.html"
    for href in search_targets(jar):
        check_link(files, pages, search_origin, href)

    if standalone:
        index_targets = _resolved_local_targets("index.html", pages["index.html"].links)
        package_summaries = sorted(
            target for target in index_targets if posixpath.basename(target) == "package-summary.html"
        )
        if package_summaries:
            summary_page = package_summaries[0]
            summary_targets = _resolved_local_targets(summary_page, pages[summary_page].links)
            expected_tree = posixpath.join(posixpath.dirname(summary_page), "package-tree.html")
            expected_nav = {expected_tree, "index-files/index-1.html"}
            if expected_nav - summary_targets:
                raise ValueError(
                    f"Missing navigation on {summary_page} to {sorted(expected_nav - summary_targets)}"
                )
        else:
            expected_nav = {"overview-tree.html", "index-files/index-1.html"}
            if expected_nav - index_targets:
                raise ValueError(
                    f"Missing navigation on index.html to {sorted(expected_nav - index_targets)}"
                )
        return len(pages)

    base = "mobi/parchment/widget/adapterview/"
    grid = base + "justifiedgridview/JustifiedGridView.html"
    navigation = {
        "index.html": {"overview-tree.html", "index-files/index-1.html", "search.html"},
        grid: {"../AbstractAdapterView.html#setMultiSelectEnabled(boolean)"},
    }
    if bridge:
        navigation[base + "RecyclerParallaxView.html"] = {"ParallaxOptions.html"}
    for path, links in navigation.items():
        if links - pages[path].links:
            raise ValueError(f"Missing navigation on {path} to {sorted(links - pages[path].links)}")
    if adpf:
        adpf_page = "mobi/parchment/adpf/AdpfWorkloadHintSink.html"
        if adpf_page not in pages:
            raise ValueError(f"Missing Javadoc pages ['{adpf_page}']")
        target = base + "WorkloadHintSink.html"
        resolved_targets = _resolved_local_targets(adpf_page, pages[adpf_page].links)
        if target not in resolved_targets:
            raise ValueError(
                f"Missing navigation on {adpf_page} to ['../widget/adapterview/WorkloadHintSink.html']"
            )

    bookmarks = [
        grid + "#JustifiedGridView(android.content.Context)",
        base + "AsyncListAdapter.html#getStableId(Object)",
        base + "AsyncListAdapter.html#areContentsTheSame(Object,Object)",
        base + "AsyncListAdapter.html#getChangePayload(Object,Object)",
        base + "ItemContentAdapter.html#prepareItemContent(Object,android.os.CancellationSignal)",
        base + "ItemContentAdapter.html#bindPreparedItem(int,android.view.View,android.view.ViewGroup,Object)",
        base + "ParallaxOptions.Builder.html#ParallaxOptions.Builder()",
        base + "ParallaxSceneMap.html#ParallaxSceneMap(kotlin.Array,kotlin.Array)",
        base + "ParallaxSceneMap.html#byPosition(kotlin.Array)",
        base + "IncrementalAdapter.html#notifyItemRangeChanged(int,int,Object)",
        base + "IncrementalAdapter.html#getView(int,android.view.View,android.view.ViewGroup,Object)",
        base + "SectionAdapter.html#getView(int,android.view.View,android.view.ViewGroup,Object)",
        base + "ScrollItemState.html#equals(Object)",
        base + "ViewportState.html#equals(Object)",
        base + "SectionScrubber.Section.html#SectionScrubber.Section(long,java.lang.String,int)",
        base + "gridpatternview/GridPatternView.html#setPatternChapterStarts(kotlin.Array)",
        base + "gridpatternview/SectionLayout.html#mosaic(kotlin.Array)",
    ]
    if bridge:
        bookmarks.append(base + "gridpatternview/PatternLayoutManager.html#setPatternChapterStarts(kotlin.Array)")
    for href in bookmarks:
        check_link(files, pages, "index.html", href)
    for href in extra_bookmarks:
        check_link(files, pages, "index.html", href)
    return len(pages)


@contextmanager
def archive(prefix, variants, kind):
    path = Path(f"{prefix}-{kind}.jar")
    digest = hashlib.sha256(path.read_bytes()).hexdigest()
    files = variants.get(kind, [])
    if not any(file["url"] == path.name and file["sha256"] == digest for file in files):
        raise ValueError(f"Missing or mismatched {kind} variant in Gradle metadata")
    with _open_verified_zip(path) as jar:
        yield jar


def check_resolved_archives(module, version, aar_path, sources_jar, javadoc_jar, repo_root=Path(".")):
    product = PRODUCT_NAMES[module]
    with _open_verified_zip(sources_jar) as jar:
        public_pages = check_sources(jar, repo_root / module / "src/main/java")
    if module == "layout-compiler":
        check_plugin_jar(aar_path)
        public_pages |= public_pages_from_jar(aar_path)
        with _open_verified_zip(javadoc_jar) as jar:
            return check_docs(jar, f"{product} {version} API", public_pages, False, standalone=True)
    bridge = module == "recyclerview"
    adpf = module == "adpf"
    check_aar_native_libs(module, aar_path)
    check_aar_proguard_rules(module, aar_path, repo_root=repo_root)
    public_pages |= public_pages_from_aar(aar_path)
    if module != "library":
        core_aar = aar_path.parent.parent.parent / "parchment" / version / f"parchment-{version}.aar"
        if not core_aar.is_file():
            raise ValueError(f"Missing core AAR {core_aar}")
        public_pages |= public_pages_from_aar(core_aar)
    with _open_verified_zip(javadoc_jar) as jar:
        return check_docs(
            jar,
            f"{product} {version} API",
            public_pages,
            bridge,
            extra_bookmarks=published_dokka_bookmarks(module),
            adpf=adpf,
        )


def check_publication(module, prefix, marker_pom=None, repo_root=Path(".")):
    metadata = json.loads(Path(f"{prefix}.module").read_text(encoding="utf-8"))
    variants = {variant["attributes"]["org.gradle.docstype"]: variant["files"]
                for variant in metadata["variants"] if "org.gradle.docstype" in variant["attributes"]}
    product = PRODUCT_NAMES[module]
    version = prefix.parent.name
    if module == "layout-compiler":
        if marker_pom is None:
            raise ValueError("layout-compiler publication verification requires --marker-pom")
        jar_path = Path(f"{prefix}.jar")
        pom_path = Path(f"{prefix}.pom")
        with archive(prefix, variants, "sources") as jar:
            public_pages = check_sources(jar, repo_root / module / "src/main/java")
        check_plugin_jar(jar_path)
        check_plugin_pom(pom_path, version)
        check_marker_pom(marker_pom, version)
        public_pages |= public_pages_from_jar(jar_path)
        with archive(prefix, variants, "javadoc") as jar:
            page_count = check_docs(jar, f"{product} {version} API", public_pages, False, standalone=True)
        print(f"Verified {prefix.name} sources and {page_count} Javadoc pages")
        return

    if marker_pom is not None:
        raise ValueError(f"--marker-pom is only supported for layout-compiler, not {module}")
    bridge = module == "recyclerview"
    adpf = module == "adpf"
    aar_path = Path(f"{prefix}.aar")
    with archive(prefix, variants, "sources") as jar:
        public_pages = check_sources(jar, repo_root / module / "src/main/java")
    check_aar_native_libs(module, aar_path)
    check_aar_proguard_rules(module, aar_path, repo_root=repo_root)
    public_pages |= public_pages_from_aar(aar_path)
    if module != "library":
        core_aar = prefix.parent.parent.parent / "parchment" / version / f"parchment-{version}.aar"
        if not core_aar.is_file():
            raise ValueError(f"Missing core AAR {core_aar}")
        public_pages |= public_pages_from_aar(core_aar)
    with archive(prefix, variants, "javadoc") as jar:
        page_count = check_docs(
            jar,
            f"{product} {version} API",
            public_pages,
            bridge,
            extra_bookmarks=published_dokka_bookmarks(module),
            adpf=adpf,
        )
    print(f"Verified {prefix.name} sources and {page_count} Javadoc pages")


def check_built(module, repo_root=Path(".")):
    version = next(
        line.split("=", 1)[1].strip()
        for line in (repo_root / "gradle.properties").read_text(encoding="utf-8").splitlines()
        if line.startswith("VERSION_NAME=")
    )
    product = PRODUCT_NAMES[module]
    if module == "layout-compiler":
        jar_path = repo_root / module / f"build/libs/{LAYOUT_COMPILER_ARTIFACT_ID}-{version}.jar"
        sources_path = repo_root / module / f"build/libs/{LAYOUT_COMPILER_ARTIFACT_ID}-{version}-sources.jar"
        javadoc_path = repo_root / module / f"build/libs/{LAYOUT_COMPILER_ARTIFACT_ID}-{version}-javadoc.jar"
        check_plugin_jar(jar_path)
        with _open_verified_zip(sources_path) as jar:
            public_pages = check_sources(jar, repo_root / module / "src/main/java")
        public_pages |= public_pages_from_jar(jar_path)
        with _open_verified_zip(javadoc_path) as jar:
            page_count = check_docs(jar, f"{product} {version} API", public_pages, False, standalone=True)
        print(f"Verified built {module} {version} ({len(public_pages)} public types, {page_count} Javadoc pages)")
        return

    bridge = module == "recyclerview"
    adpf = module == "adpf"
    aar_path = repo_root / module / f"build/outputs/aar/{module}-release.aar"
    javadoc_path = repo_root / module / f"build/libs/{module}-javadoc.jar"
    check_aar_native_libs(module, aar_path)
    check_aar_proguard_rules(module, aar_path, repo_root=repo_root)
    public_pages = public_pages_from_aar(aar_path)
    if module != "library":
        core_aar = repo_root / "library/build/outputs/aar/library-release.aar"
        if not core_aar.is_file():
            raise ValueError(f"Missing core AAR {core_aar}")
        public_pages |= public_pages_from_aar(core_aar)
    with _open_verified_zip(javadoc_path) as jar:
        page_count = check_docs(
            jar,
            f"{product} {version} API",
            public_pages,
            bridge,
            extra_bookmarks=published_dokka_bookmarks(module),
            adpf=adpf,
        )
    print(f"Verified built {module} {version} ({len(public_pages)} public types, {page_count} Javadoc pages)")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--built", action="store_true", help="Verify module build outputs directly")
    parser.add_argument("--marker-pom", type=Path, help="Staged Gradle plugin marker POM (layout-compiler)")
    parser.add_argument("module", choices=list(_MANIFEST.module_names()))
    parser.add_argument("prefix", nargs="?", type=Path)
    args = parser.parse_args()
    try:
        if args.built:
            if args.marker_pom is not None:
                parser.error("--marker-pom cannot be used with --built")
            check_built(args.module)
        else:
            if args.prefix is None:
                parser.error("prefix is required unless --built is specified")
            check_publication(args.module, args.prefix, marker_pom=args.marker_pom)
    except (BadZipFile, ET.ParseError, KeyError, OSError, ValueError) as error:
        parser.exit(1, f"{args.module} archives failed verification. {error}\n")
