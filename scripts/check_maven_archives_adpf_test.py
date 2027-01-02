"""ADPF native ELF64/ELF32 hardening, 16 KB alignment, and ProGuard rule tests."""

import hashlib
import json
import os
from pathlib import Path
import struct
import unittest
from unittest import mock
from zipfile import ZipFile

from check_maven_archives import (
    ADPF_EXPECTED_JNI_SYMBOLS,
    ADPF_EXPECTED_SOS,
    check_aar_native_libs,
    check_aar_proguard_rules,
    check_built,
    check_elf32_binary,
    check_elf64_16kb_alignment,
    check_publication,
    check_resolved_archives,
    published_dokka_bookmarks,
)
from check_maven_archives_test import _MavenDocsFixtureMixin, _class_bytes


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

    dynstr = bytearray(b"\x00")
    str_offsets = {}

    def add_dynstr(text):
        if text not in str_offsets:
            str_offsets[text] = len(dynstr)
            dynstr.extend(text.encode("utf-8") + b"\x00")
        return str_offsets[text]

    dyn_entries = [(1, add_dynstr(lib)) for lib in needed]
    if bind_now_mode == "dt_bind_now":
        dyn_entries.append((24, 0))
    elif bind_now_mode == "dt_flags":
        dyn_entries.append((30, 0x8))
    elif bind_now_mode == "dt_flags_1":
        dyn_entries.append((0x6FFFFFFB, 0x1))
    elif bind_now_mode != "none":
        raise ValueError(f"Unknown bind_now_mode {bind_now_mode!r}")
    dyn_entries.append((0, 0))
    dyn_fmt = "<qQ" if is_elf64 else "<iI"
    dyn_bytes = b"".join(struct.pack(dyn_fmt, tag, val) for tag, val in dyn_entries)

    def pack_sym(name_idx, bind, sym_type, shndx):
        st_info = (bind << 4) | (sym_type & 0xF)
        if is_elf64:
            return struct.pack("<IBBHQQ", name_idx, st_info, 0, shndx, 0, 0)
        return struct.pack("<IIIBBH", name_idx, 0, 0, st_info, 0, shndx)

    dynsym = bytearray(pack_sym(0, 0, 0, 0))
    dynsym.extend(pack_sym(add_dynstr("dlopen"), 1, 2, 0))
    dynsym.extend(pack_sym(add_dynstr("local_helper"), 0, 2, 1))
    for sym_name in exports:
        dynsym.extend(pack_sym(add_dynstr(sym_name), 1, export_type, 1))
    for sym_name, bind, sym_type, shndx in extra_dynsym:
        dynsym.extend(pack_sym(add_dynstr(sym_name), bind, sym_type, shndx))

    note_bytes = b"".join(_elf_note_bytes(n, d, t) for n, d, t in notes)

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
    payload_start = (max(ehdr_size, phoff + phentsize * len(raw_phdrs)) + 7) & ~7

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
        actual_off, actual_filesz = p_offset, p_filesz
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
        return bytes(out)

    def write_at(offset, blob):
        if offset > len(out):
            out.extend(b"\x00" * (offset - len(out)))
        out[offset : offset + len(blob)] = blob

    if include_sections:
        write_at(dynstr_off, dynstr)
        write_at(dynamic_off, dyn_bytes)
        write_at(dynsym_off, dynsym)
        if note_bytes:
            write_at(note_off, note_bytes)
        write_at(shstr_off, shstr)
        sh_fmt = "<IIQQQQIIQQ" if is_elf64 else "<IIIIIIIIII"
        write_at(shoff, b"".join(struct.pack(sh_fmt, *sh) for sh in shdrs))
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
    specs = []
    for seg in pt_loads:
        if len(seg) == 2:
            p_type, p_align = seg
            p_offset, p_vaddr = 0, 0
        else:
            p_type, p_align, p_offset, p_vaddr = seg
        specs.append((p_type, 5, p_offset, p_vaddr, 0x100, p_align))
    return _build_elf_binary(
        is_elf64=True, ph_specs=specs, magic=magic, ei_class=ei_class, ei_data=ei_data,
        e_phoff=e_phoff, e_phentsize=e_phentsize, e_phnum=e_phnum, **kwargs,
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
    specs = [(p_type, 5, 0, 0, 0x100, 0x1000) for p_type in pt_types]
    return _build_elf_binary(
        is_elf64=False, ph_specs=specs, magic=magic, ei_class=ei_class, ei_data=ei_data,
        e_phoff=e_phoff, e_phentsize=e_phentsize, e_phnum=e_phnum, **kwargs,
    )


class MavenArchivesAdpfTest(_MavenDocsFixtureMixin, unittest.TestCase):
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

        self._write_aar(repo_root / "library/build/outputs/aar/library-release.aar", core_classes)
        self._write_aar(
            repo_root / "adpf/build/outputs/aar/adpf-release.aar",
            adpf_classes,
            extra_entries=self._valid_adpf_native_entries(),
        )
        self._write_docs_zip(repo_root / "adpf/build/libs/adpf-javadoc.jar", adpf_docs)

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

            broken_nav_docs = dict(adpf_docs)
            broken_nav_docs["mobi/parchment/adpf/AdpfWorkloadHintSink.html"] = "<span>no link</span>"
            broken_nav_jar = self._write_docs_zip(self.root / "broken-adpf-nav.jar", broken_nav_docs)
            with self.assertRaisesRegex(ValueError, "Missing navigation.*AdpfWorkloadHintSink.html"):
                check_resolved_archives(
                    "adpf", "3.0.0", adpf_aar, adpf_sources, broken_nav_jar, repo_root=repo_root
                )

            missing_core_page_docs = dict(adpf_docs)
            del missing_core_page_docs[self.base + "WorkloadHintSink.Reason.html"]
            missing_core_jar = self._write_docs_zip(
                self.root / "missing-core-page.jar", missing_core_page_docs
            )
            with self.assertRaisesRegex(ValueError, "WorkloadHintSink.Reason.html"):
                check_resolved_archives(
                    "adpf", "3.0.0", adpf_aar, adpf_sources, missing_core_jar, repo_root=repo_root
                )

            (repo_root / "library/build/outputs/aar/library-release.aar").unlink()
            with self.assertRaisesRegex(ValueError, "Missing core AAR"):
                check_built("adpf", repo_root=repo_root)

    def test_pure_java_aars_reject_stray_native_shared_libraries(self):
        for module in ("library", "recyclerview"):
            with self.subTest(module=module):
                aar_path = self._write_aar(
                    self.root / f"{module}-with-so.aar",
                    {"mobi/parchment/Demo.class": _class_bytes("mobi/parchment/Demo", 0x0001)},
                    extra_entries={"jni/arm64-v8a/libstray.so": _elf64_bytes()},
                )
                with self.assertRaisesRegex(ValueError, r"must not contain native \.so"):
                    check_aar_native_libs(module, aar_path)

    def test_adpf_aar_rejects_libcxx_shared_unexpected_sos_and_missing_abis(self):
        adpf_cls = {
            "mobi/parchment/adpf/AdpfWorkloadHintSink.class": _class_bytes(
                "mobi/parchment/adpf/AdpfWorkloadHintSink", 0x0001
            )
        }
        with_libcxx = self._valid_adpf_native_entries()
        with_libcxx["jni/arm64-v8a/libc++_shared.so"] = _elf64_bytes()
        aar_libcxx = self._write_aar(self.root / "adpf-libcxx.aar", adpf_cls, extra_entries=with_libcxx)
        with self.assertRaisesRegex(ValueError, r"libc\+\+_shared\.so"):
            check_aar_native_libs("adpf", aar_libcxx)

        with_unexpected = self._valid_adpf_native_entries()
        with_unexpected["jni/arm64-v8a/libunexpected.so"] = _elf64_bytes()
        aar_unexpected = self._write_aar(
            self.root / "adpf-unexpected.aar", adpf_cls, extra_entries=with_unexpected
        )
        with self.assertRaisesRegex(ValueError, r"unexpected native libraries.*libunexpected\.so"):
            check_aar_native_libs("adpf", aar_unexpected)

        for missing_so in ADPF_EXPECTED_SOS:
            with self.subTest(missing=missing_so):
                entries = self._valid_adpf_native_entries()
                del entries[missing_so]
                aar_missing = self._write_aar(
                    self.root / f"adpf-missing-{Path(missing_so).parent.name}.aar",
                    adpf_cls,
                    extra_entries=entries,
                )
                with self.assertRaisesRegex(ValueError, "missing native libraries"):
                    check_aar_native_libs("adpf", aar_missing)

    def test_adpf_aar_rejects_4kb_aligned_non_pow2_incongruent_and_malformed_elf64_segments(self):
        adpf_cls = {
            "mobi/parchment/adpf/AdpfWorkloadHintSink.class": _class_bytes(
                "mobi/parchment/adpf/AdpfWorkloadHintSink", 0x0001
            )
        }
        for abi in ("arm64-v8a", "x86_64"):
            with self.subTest(abi=abi):
                entries = self._valid_adpf_native_entries()
                entries[f"jni/{abi}/libparchment_adpf.so"] = _elf64_bytes(((1, 0x4000), (1, 0x1000)))
                aar_4kb = self._write_aar(self.root / f"adpf-4kb-{abi}.aar", adpf_cls, extra_entries=entries)
                with self.assertRaisesRegex(ValueError, "p_align=0x1000"):
                    check_aar_native_libs("adpf", aar_4kb)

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
            ("incongruent-16kb", _elf64_bytes(((1, 0x4000, 0x1000, 0x2000),)), "mmap congruence"),
            ("incongruent-64kb", _elf64_bytes(((1, 0x10000, 0x4000, 0x8000),)), "mmap congruence"),
        ):
            with self.subTest(case=label), self.assertRaisesRegex(ValueError, pattern):
                check_elf64_16kb_alignment(payload, f"{label}.so")

    def test_adpf_aar_rejects_malformed_elf32_binaries(self):
        adpf_cls = {
            "mobi/parchment/adpf/AdpfWorkloadHintSink.class": _class_bytes(
                "mobi/parchment/adpf/AdpfWorkloadHintSink", 0x0001
            )
        }
        for abi in ("armeabi-v7a", "x86"):
            with self.subTest(abi=abi):
                entries = self._valid_adpf_native_entries()
                entries[f"jni/{abi}/libparchment_adpf.so"] = _elf32_bytes(pt_types=(2,))
                aar_bad_elf32 = self._write_aar(
                    self.root / f"adpf-bad-elf32-{abi}.aar", adpf_cls, extra_entries=entries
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
            with self.subTest(case=label), self.assertRaisesRegex(ValueError, pattern):
                check_elf32_binary(payload, f"{label}.so")

    def test_adpf_elf64_and_elf32_enforce_nx_full_relro_needed_symbols_and_no_build_id(self):
        self.assertEqual(ADPF_EXPECTED_JNI_SYMBOLS, frozenset(_DEFAULT_JNI_EXPORTS))
        for label, builder, checker in (
            ("elf64", _elf64_bytes, check_elf64_16kb_alignment),
            ("elf32", _elf32_bytes, check_elf32_binary),
        ):
            for mode in ("dt_bind_now", "dt_flags", "dt_flags_1"):
                with self.subTest(arch=label, bind_now=mode):
                    checker(builder(bind_now_mode=mode), f"{label}-{mode}.so")
            for libs in (("libc.so",), ("libdl.so", "libc.so")):
                with self.subTest(arch=label, needed=libs):
                    checker(builder(needed=libs), f"{label}-needed.so")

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
                ("leaked-global-object", dict(extra_dynsym=(("leaked_state", 1, 1, 1),)), "non-function|leaked_state"),
                ("missing-jni-symbol", dict(exports=_DEFAULT_JNI_EXPORTS[:-1]), "nativeCloseSession"),
                ("missing-sections", dict(include_sections=False), "section header"),
                (
                    "gnu-build-id-note",
                    dict(notes=((b"Android\x00", b"\x23\x00\x00\x00", 1), (b"GNU\x00", b"\xab" * 20, 3))),
                    "build-ID",
                ),
                ("gnu-build-id-section-name", dict(note_section_name=".note.gnu.build-id"), r"\.note\.gnu\.build-id"),
            )
            for case_name, kwargs, pattern in cases:
                with self.subTest(arch=label, case=case_name), self.assertRaisesRegex(ValueError, pattern):
                    checker(builder(**kwargs), f"{label}-{case_name}.so")

        adpf_cls = {
            "mobi/parchment/adpf/AdpfWorkloadHintSink.class": _class_bytes(
                "mobi/parchment/adpf/AdpfWorkloadHintSink", 0x0001
            )
        }
        for abi, bad_so, pattern in (
            ("arm64-v8a", _elf64_bytes(gnu_stack_flags=7), "executable PT_GNU_STACK"),
            ("x86_64", _elf64_bytes(bind_now_mode="none"), "BIND_NOW"),
            ("armeabi-v7a", _elf32_bytes(needed=("libc.so", "libandroid.so")), r"libandroid\.so"),
            ("x86", _elf32_bytes(exports=_DEFAULT_JNI_EXPORTS[:-1]), "nativeCloseSession"),
        ):
            with self.subTest(aar_abi=abi):
                entries = self._valid_adpf_native_entries()
                entries[f"jni/{abi}/libparchment_adpf.so"] = bad_so
                aar_bad = self._write_aar(self.root / f"adpf-hardening-{abi}.aar", adpf_cls, extra_entries=entries)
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
