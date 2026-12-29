# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Shared ZIP, SHA-256, DEX, ELF/16KB, POM/.module, lint.jar, and apkanalyzer verifiers."""

from __future__ import annotations

from collections.abc import Iterable, Sequence
from dataclasses import dataclass
import hashlib
import io
import json
from pathlib import Path
import re
import struct
import subprocess
import xml.etree.ElementTree as ET
from zipfile import BadZipFile, ZIP_STORED, ZipFile, ZipInfo

from .gradle_runner import find_apkanalyzer

# ---------------------------------------------------------------------------
# ZIP & SHA-256 primitives
# ---------------------------------------------------------------------------


def open_verified_zip(source: Path | bytes | io.BytesIO, label: str | None = None) -> ZipFile:
    """Open a ZIP/JAR/AAR/APK after rejecting duplicate entries and CRC corruption."""
    if label is None:
        if isinstance(source, Path):
            label = source.name
        else:
            label = str(getattr(source, "name", "<zip>"))
    try:
        zf = ZipFile(io.BytesIO(source)) if isinstance(source, bytes) else ZipFile(source)
    except BadZipFile as error:
        raise ValueError(f"{label} is not a valid zip archive") from error
    try:
        names = zf.namelist()
        if len(set(names)) != len(names):
            raise ValueError(f"Duplicate zip entry in {label}")
        bad_entry = zf.testzip()
        if bad_entry is not None:
            raise ValueError(f"{label} has corrupt zip entry {bad_entry!r}")
    except Exception:
        zf.close()
        raise
    return zf


def sha256_bytes(path: Path) -> bytes:
    return hashlib.sha256(Path(path).read_bytes()).digest()


def sha256_file(path: Path) -> str:
    return hashlib.sha256(Path(path).read_bytes()).hexdigest()


def verify_zip_entries(
    archive: ZipFile,
    expected: Iterable[str],
    optional: Iterable[str] = (),
) -> set[str]:
    """Assert exact set of required entries and allow only declared optional entries."""
    expected_set = set(expected)
    optional_set = set(optional)
    allowed = expected_set | optional_set
    files: set[str] = set()
    for item in archive.infolist():
        if item.is_dir() and not item.file_size and any(name.startswith(item.filename) for name in allowed):
            continue
        files.add(item.filename)
    missing = expected_set - files
    unexpected = files - allowed
    if missing or unexpected:
        raise ValueError(f"Unexpected or missing files in {archive.filename}: {sorted(missing | unexpected)}")
    return files & optional_set


# ---------------------------------------------------------------------------
# DEX header parser
# ---------------------------------------------------------------------------

DEX_HEADER_SIZE = 0x70
DEX_ENDIAN_CONSTANT = 0x12345678
MIN_DEX_VERSION = 35
MAX_DEX_VERSION = 41


@dataclass(frozen=True)
class DexStats:
    version: str
    string_ids_size: int
    type_ids_size: int
    proto_ids_size: int
    field_ids_size: int
    method_ids_size: int
    class_defs_size: int


def parse_dex_header(data: bytes, label: str = "classes.dex") -> DexStats:
    """Parse a little-endian DEX header (versions 035..041) in pure Python."""
    if len(data) < DEX_HEADER_SIZE:
        raise ValueError(f"{label} is too small to be a DEX file ({len(data)} bytes)")
    magic = data[:8]
    if magic[:4] != b"dex\n" or magic[7:8] != b"\x00":
        raise ValueError(f"{label} does not start with valid DEX magic: {magic!r}")
    version_bytes = magic[4:7]
    if not re.fullmatch(rb"[0-9]{3}", version_bytes):
        raise ValueError(f"{label} has invalid DEX version digits: {version_bytes!r}")
    version_num = int(version_bytes.decode("ascii"))
    if not MIN_DEX_VERSION <= version_num <= MAX_DEX_VERSION:
        raise ValueError(
            f"{label} has unsupported DEX version {version_num:03d}; "
            f"expected {MIN_DEX_VERSION:03d}..{MAX_DEX_VERSION:03d}"
        )
    file_size, header_size, endian_tag = struct.unpack_from("<III", data, 32)
    if header_size != DEX_HEADER_SIZE:
        raise ValueError(f"{label} has unexpected DEX header_size 0x{header_size:x}")
    if endian_tag != DEX_ENDIAN_CONSTANT:
        raise ValueError(f"{label} has unexpected DEX endian_tag 0x{endian_tag:x}")
    if file_size > len(data):
        raise ValueError(f"{label} DEX file_size ({file_size}) exceeds actual size ({len(data)})")

    (string_ids_size,) = struct.unpack_from("<I", data, 56)
    (type_ids_size,) = struct.unpack_from("<I", data, 64)
    (proto_ids_size,) = struct.unpack_from("<I", data, 72)
    (field_ids_size,) = struct.unpack_from("<I", data, 80)
    (method_ids_size,) = struct.unpack_from("<I", data, 88)
    (class_defs_size,) = struct.unpack_from("<I", data, 96)
    return DexStats(
        version=version_bytes.decode("ascii"),
        string_ids_size=string_ids_size,
        type_ids_size=type_ids_size,
        proto_ids_size=proto_ids_size,
        field_ids_size=field_ids_size,
        method_ids_size=method_ids_size,
        class_defs_size=class_defs_size,
    )


# ---------------------------------------------------------------------------
# ELF32 / ELF64 + 16 KB PT_LOAD alignment + security / GNU build-ID verifier
# ---------------------------------------------------------------------------

PAGE_ALIGNMENT_16KB = 16384
ELF_MAGIC = b"\x7fELF"
ELFCLASS32 = 1
ELFCLASS64 = 2
ELFDATA2LSB = 1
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

ABI_64BIT = frozenset(("arm64-v8a", "x86_64"))
ABI_32BIT = frozenset(("armeabi-v7a", "x86"))
KNOWN_ABIS = ABI_64BIT | ABI_32BIT
ELF_MACHINE_FOR_ABI: dict[str, int] = {
    "arm64-v8a": 183,  # EM_AARCH64
    "x86_64": 62,  # EM_X86_64
    "armeabi-v7a": 40,  # EM_ARM
    "x86": 3,  # EM_386
}

ZIP_LOCAL_FILE_HEADER_SIG = 0x04034B50
ZIP_LOCAL_FILE_HEADER_SIZE = 30
ZIP_FLAG_UTF8 = 0x800


@dataclass(frozen=True)
class PtLoadSegment:
    index: int
    p_offset: int
    p_vaddr: int
    p_align: int


@dataclass(frozen=True)
class ElfAlignmentResult:
    label: str
    abi: str | None
    elf_class: int
    machine: int
    load_segments: tuple[PtLoadSegment, ...]
    min_p_align: int


@dataclass(frozen=True)
class ApkEntryResult:
    entry_name: str
    abi: str
    compress_type: int
    data_offset: int
    aligned_16kb: bool | None
    elf_result: ElfAlignmentResult


@dataclass(frozen=True)
class ArtifactCheckResult:
    path: Path
    kind: str
    entries: tuple[ApkEntryResult | ElfAlignmentResult, ...]


@dataclass(frozen=True)
class _ParsedElfHeader:
    elf_class: int
    machine: int
    e_phoff: int
    e_shoff: int
    e_phentsize: int
    e_phnum: int
    e_shentsize: int
    e_shnum: int
    e_shstrndx: int


def _parse_elf_header(
    data: bytes,
    label: str,
    *,
    expected_class: int | None = None,
    abi: str | None = None,
) -> _ParsedElfHeader:
    if len(data) < 52:
        raise ValueError(f"{label} is too small ({len(data)} bytes) to be a valid ELF binary")
    if data[:4] != ELF_MAGIC:
        raise ValueError(f"{label} has invalid ELF magic {data[:4]!r}")
    ei_class = data[4]
    ei_data = data[5]
    if expected_class is not None and ei_class != expected_class:
        kind = "ELF64" if expected_class == ELFCLASS64 else "ELF32"
        raise ValueError(f"{label} expected {kind} (EI_CLASS={expected_class}), got EI_CLASS={ei_class}")
    if ei_data != ELFDATA2LSB:
        raise ValueError(f"{label} expected little-endian ELF (EI_DATA=1), got EI_DATA={ei_data}")
    if ei_class not in (ELFCLASS32, ELFCLASS64):
        raise ValueError(f"{label} has unsupported ELF class {ei_class}")

    if abi in ABI_64BIT and ei_class != ELFCLASS64:
        raise ValueError(f"{label} under 64-bit ABI {abi!r} must be ELF64, got class {ei_class}")
    if abi in ABI_32BIT and ei_class != ELFCLASS32:
        raise ValueError(f"{label} under 32-bit ABI {abi!r} must be ELF32, got class {ei_class}")

    if ei_class == ELFCLASS64:
        if len(data) < 64:
            raise ValueError(f"{label} has truncated ELF64 header ({len(data)} bytes)")
        (
            _e_type,
            e_machine,
            _e_version,
            _e_entry,
            e_phoff,
            e_shoff,
            _e_flags,
            _e_ehsize,
            e_phentsize,
            e_phnum,
            e_shentsize,
            e_shnum,
            e_shstrndx,
        ) = struct.unpack_from("<HHIQQQIHHHHHH", data, 16)
        min_phentsize = 56
    else:
        (
            _e_type,
            e_machine,
            _e_version,
            _e_entry,
            e_phoff,
            e_shoff,
            _e_flags,
            _e_ehsize,
            e_phentsize,
            e_phnum,
            e_shentsize,
            e_shnum,
            e_shstrndx,
        ) = struct.unpack_from("<HHIIIIIHHHHHH", data, 16)
        min_phentsize = 32

    if abi in ELF_MACHINE_FOR_ABI and e_machine != ELF_MACHINE_FOR_ABI[abi]:
        raise ValueError(
            f"{label} ELF machine {e_machine} does not match ABI {abi!r} "
            f"(expected {ELF_MACHINE_FOR_ABI[abi]})"
        )
    if e_phoff == 0 or e_phnum == 0:
        raise ValueError(f"{label} contains no ELF program header table")
    if e_phentsize < min_phentsize:
        raise ValueError(
            f"{label} has invalid program header table entry size {e_phentsize} (min {min_phentsize})"
        )
    table_end = e_phoff + e_phnum * e_phentsize
    if table_end > len(data):
        raise ValueError(
            f"{label} program header table ({e_phoff}..{table_end}) extends past EOF (file size {len(data)})"
        )
    return _ParsedElfHeader(
        elf_class=ei_class,
        machine=e_machine,
        e_phoff=e_phoff,
        e_shoff=e_shoff,
        e_phentsize=e_phentsize,
        e_phnum=e_phnum,
        e_shentsize=e_shentsize,
        e_shnum=e_shnum,
        e_shstrndx=e_shstrndx,
    )


def _unpack_phdr(data: bytes, offset: int, is_elf64: bool) -> tuple[int, int, int, int, int, int]:
    """Return (p_type, p_flags, p_offset, p_vaddr, p_filesz, p_align)."""
    if is_elf64:
        p_type, p_flags, p_offset, p_vaddr, _p_paddr, p_filesz, _p_memsz, p_align = struct.unpack_from(
            "<IIQQQQQQ", data, offset
        )
    else:
        p_type, p_offset, p_vaddr, _p_paddr, p_filesz, _p_memsz, p_flags, p_align = struct.unpack_from(
            "<IIIIIIII", data, offset
        )
    return p_type, p_flags, p_offset, p_vaddr, p_filesz, p_align


def _validate_elf64_load_segment(label: str, index: int, p_offset: int, p_vaddr: int, p_align: int) -> None:
    is_pow2 = p_align > 0 and (p_align & (p_align - 1)) == 0
    if not is_pow2 or p_align < PAGE_ALIGNMENT_16KB or (p_align % PAGE_ALIGNMENT_16KB) != 0:
        raise ValueError(
            f"{label} PT_LOAD segment {index} has p_align=0x{p_align:x}; "
            f"expected a power-of-two multiple of 16 KB (>= 0x{PAGE_ALIGNMENT_16KB:x})"
        )
    if (p_offset % PAGE_ALIGNMENT_16KB) != (p_vaddr % PAGE_ALIGNMENT_16KB):
        raise ValueError(
            f"{label} PT_LOAD segment {index} violates 16 KB mmap congruence "
            f"(p_offset=0x{p_offset:x}, p_vaddr=0x{p_vaddr:x})"
        )
    if (p_vaddr % p_align) != (p_offset % p_align):
        raise ValueError(
            f"{label} PT_LOAD segment {index} violates mmap congruence "
            f"(p_vaddr=0x{p_vaddr:x}, p_offset=0x{p_offset:x}, p_align=0x{p_align:x})"
        )


def check_elf_bytes(
    data: bytes,
    label: str,
    *,
    abi: str | None = None,
) -> ElfAlignmentResult:
    """Validate an ELF64/ELF32 binary's headers and enforce 16 KB PT_LOAD alignment on ELF64."""
    hdr = _parse_elf_header(data, label, abi=abi)
    is_elf64 = hdr.elf_class == ELFCLASS64
    segments: list[PtLoadSegment] = []
    for index in range(hdr.e_phnum):
        offset = hdr.e_phoff + index * hdr.e_phentsize
        p_type, _p_flags, p_offset, p_vaddr, _p_filesz, p_align = _unpack_phdr(data, offset, is_elf64)
        if p_type != ELF_PT_LOAD:
            continue
        if is_elf64:
            _validate_elf64_load_segment(label, index, p_offset, p_vaddr, p_align)
        segments.append(PtLoadSegment(index=index, p_offset=p_offset, p_vaddr=p_vaddr, p_align=p_align))

    if not segments:
        raise ValueError(f"{label} contains no PT_LOAD segments")
    return ElfAlignmentResult(
        label=label,
        abi=abi,
        elf_class=hdr.elf_class,
        machine=hdr.machine,
        load_segments=tuple(segments),
        min_p_align=min(seg.p_align for seg in segments),
    )


def _align4(size: int) -> int:
    return (size + 3) & ~3


def _read_elf_cstr(data: bytes, tab_off: int, tab_size: int, idx: int, label: str) -> str:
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


def check_no_gnu_build_id_note(data: bytes, offset: int, size: int, label: str) -> None:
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


def check_elf_adpf_binary(
    data: bytes,
    label: str,
    *,
    expected_class: int,
    allowed_needed: frozenset[str],
    expected_jni_symbols: frozenset[str],
) -> None:
    """Validate ELF64/ELF32 layout, 16 KB alignment (ELF64), NX, full RELRO, DT_NEEDED, .dynsym, and no build-ID."""
    is_elf64 = expected_class == ELFCLASS64
    kind = "ELF64" if is_elf64 else "ELF32"
    min_ehdr = 64 if is_elf64 else 52
    min_shent = 64 if is_elf64 else 40

    hdr = _parse_elf_header(data, label, expected_class=expected_class)
    if hdr.e_phoff < min_ehdr:
        raise ValueError(
            f"{label} has invalid {kind} program header table "
            f"(e_phoff={hdr.e_phoff}, e_phentsize={hdr.e_phentsize}, e_phnum={hdr.e_phnum})"
        )

    pt_load_count = 0
    pt_dynamic_count = 0
    gnu_stack_flags: list[int] = []
    pt_gnu_relro_count = 0
    pt_notes: list[tuple[int, int]] = []
    for index in range(hdr.e_phnum):
        offset = hdr.e_phoff + index * hdr.e_phentsize
        p_type, p_flags, p_offset, p_vaddr, p_filesz, p_align = _unpack_phdr(data, offset, is_elf64)
        if p_type == ELF_PT_LOAD:
            pt_load_count += 1
            if is_elf64:
                _validate_elf64_load_segment(label, index, p_offset, p_vaddr, p_align)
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
        check_no_gnu_build_id_note(data, note_off, note_size, label)

    if hdr.e_shoff < min_ehdr or hdr.e_shentsize < min_shent or hdr.e_shnum == 0:
        raise ValueError(
            f"{label} is missing valid {kind} section header table "
            f"(e_shoff={hdr.e_shoff}, e_shentsize={hdr.e_shentsize}, e_shnum={hdr.e_shnum})"
        )
    sh_end = hdr.e_shoff + hdr.e_shentsize * hdr.e_shnum
    if sh_end > len(data):
        raise ValueError(
            f"{label} {kind} section header table extends past EOF ({sh_end} > {len(data)})"
        )

    sh_fmt = "<IIQQQQIIQQ" if is_elf64 else "<IIIIIIIIII"
    shdrs = [
        struct.unpack_from(sh_fmt, data, hdr.e_shoff + index * hdr.e_shentsize)
        for index in range(hdr.e_shnum)
    ]

    shstr_bounds: tuple[int, int] | None = None
    if 0 < hdr.e_shstrndx < hdr.e_shnum:
        shstr = shdrs[hdr.e_shstrndx]
        if shstr[1] == ELF_SHT_STRTAB and shstr[4] <= len(data) and shstr[5] <= len(data) - shstr[4]:
            shstr_bounds = (shstr[4], shstr[5])

    dynamic_sections: list[tuple[int, int, int, int]] = []
    dynsym_sections: list[tuple[int, int, int, int]] = []
    for sh_name, sh_type, _, _, sh_offset, sh_size, sh_link, _, _, sh_entsize in shdrs:
        if shstr_bounds is not None:
            section_name = _read_elf_cstr(data, shstr_bounds[0], shstr_bounds[1], sh_name, label)
            if section_name == ".note.gnu.build-id":
                raise ValueError(
                    f"{label} contains .note.gnu.build-id section (expected -Wl,--build-id=none)"
                )
        if sh_type == ELF_SHT_NOTE:
            check_no_gnu_build_id_note(data, sh_offset, sh_size, label)
        elif sh_type == ELF_SHT_DYNAMIC:
            dynamic_sections.append((sh_offset, sh_size, sh_link, sh_entsize))
        elif sh_type == ELF_SHT_DYNSYM:
            dynsym_sections.append((sh_offset, sh_size, sh_link, sh_entsize))

    if pt_dynamic_count == 0 or len(dynamic_sections) != 1:
        raise ValueError(f"{label} expected exactly one .dynamic section and PT_DYNAMIC segment")
    if len(dynsym_sections) != 1:
        raise ValueError(f"{label} expected exactly one .dynsym section")

    def linked_strtab(sh_link: int, owner: str) -> tuple[int, int]:
        if sh_link >= hdr.e_shnum:
            raise ValueError(f"{label} {owner} sh_link {sh_link} out of bounds")
        strtab = shdrs[sh_link]
        if strtab[1] != ELF_SHT_STRTAB or strtab[4] > len(data) or strtab[5] > len(data) - strtab[4]:
            raise ValueError(f"{label} {owner} does not link to a valid SHT_STRTAB section")
        return strtab[4], strtab[5]

    dyn_off, dyn_size, dyn_link, dyn_entsize = dynamic_sections[0]
    min_dyn_ent = 16 if is_elf64 else 8
    dyn_step = dyn_entsize or min_dyn_ent
    if (
        dyn_off > len(data)
        or dyn_size > len(data) - dyn_off
        or dyn_step < min_dyn_ent
        or dyn_size % dyn_step != 0
    ):
        raise ValueError(f"{label} has malformed .dynamic section")
    dynstr_off, dynstr_size = linked_strtab(dyn_link, ".dynamic")
    dyn_fmt = "<qQ" if is_elf64 else "<iI"
    needed: list[str] = []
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
    forbidden_needed = sorted(set(needed) - allowed_needed)
    if forbidden_needed:
        raise ValueError(f"{label} links forbidden DT_NEEDED libraries: {forbidden_needed}")

    sym_off, sym_size, sym_link, sym_entsize = dynsym_sections[0]
    min_sym_ent = 24 if is_elf64 else 16
    sym_step = sym_entsize or min_sym_ent
    if (
        sym_off > len(data)
        or sym_size > len(data) - sym_off
        or sym_step < min_sym_ent
        or sym_size % sym_step != 0
    ):
        raise ValueError(f"{label} has malformed .dynsym section")
    symstr_off, symstr_size = linked_strtab(sym_link, ".dynsym")
    exported_funcs: set[str] = set()
    non_func_exports: set[str] = set()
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
    if exported_funcs != expected_jni_symbols:
        missing = sorted(expected_jni_symbols - exported_funcs)
        unexpected = sorted(exported_funcs - expected_jni_symbols)
        raise ValueError(
            f"{label} exported .dynsym symbols mismatch (missing={missing}, unexpected={unexpected})"
        )


def _compute_zip_entry_data_offset(apk_path: Path, info: ZipInfo, file_size: int) -> int:
    header_offset = info.header_offset
    if header_offset < 0 or header_offset + ZIP_LOCAL_FILE_HEADER_SIZE > file_size:
        raise ValueError(
            f"{apk_path.name}!{info.filename}: invalid local file header offset {header_offset}"
        )
    with apk_path.open("rb") as stream:
        stream.seek(header_offset)
        local_header = stream.read(ZIP_LOCAL_FILE_HEADER_SIZE)
        if len(local_header) != ZIP_LOCAL_FILE_HEADER_SIZE:
            raise ValueError(f"{apk_path.name}!{info.filename}: truncated local file header")
        sig, _ver, flags, _method, _time, _date, _crc, _csize, _usize, name_len, extra_len = (
            struct.unpack("<IHHHHHIIIHH", local_header)
        )
        if sig != ZIP_LOCAL_FILE_HEADER_SIG:
            raise ValueError(
                f"{apk_path.name}!{info.filename}: bad local file header signature 0x{sig:08x}"
            )
        local_name_bytes = stream.read(name_len)
        if len(local_name_bytes) != name_len:
            raise ValueError(f"{apk_path.name}!{info.filename}: truncated local header filename")
        encoding = "utf-8" if (flags & ZIP_FLAG_UTF8) else "cp437"
        try:
            local_name = local_name_bytes.decode(encoding)
        except UnicodeDecodeError as error:
            raise ValueError(
                f"{apk_path.name}!{info.filename}: undecodable local header filename"
            ) from error
        if local_name != info.filename:
            raise ValueError(
                f"{apk_path.name}!{info.filename}: local header filename {local_name!r} "
                f"does not match central directory entry"
            )
        data_offset = header_offset + ZIP_LOCAL_FILE_HEADER_SIZE + name_len + extra_len
        if data_offset + info.compress_size > file_size:
            raise ValueError(
                f"{apk_path.name}!{info.filename}: payload end {data_offset + info.compress_size} "
                f"exceeds APK size {file_size}"
            )
        return data_offset


def _extract_abi(entry_name: str, root_prefix: str) -> str | None:
    if not entry_name.startswith(root_prefix) or not entry_name.endswith(".so"):
        return None
    parts = entry_name.split("/")
    if len(parts) < 3 or not parts[1]:
        return None
    return parts[1]


def check_apk_16kb(
    apk_path: Path,
    *,
    require_uncompressed: bool = False,
    require_native: bool = False,
) -> ArtifactCheckResult:
    """Verify Android 16 KB page-size readiness for all lib/<abi>/*.so entries in an APK."""
    path = Path(apk_path)
    if not path.is_file() or path.stat().st_size == 0:
        raise ValueError(f"APK file does not exist or is empty: {path}")
    file_size = path.stat().st_size

    results: list[ApkEntryResult] = []
    with open_verified_zip(path, path.name) as apk:
        for info in apk.infolist():
            abi = _extract_abi(info.filename, "lib/")
            if abi is None:
                continue
            label = f"{path.name}!{info.filename}"
            data_offset = _compute_zip_entry_data_offset(path, info, file_size)
            elf_result = check_elf_bytes(apk.read(info.filename), label, abi=abi)

            if info.compress_type == ZIP_STORED:
                is_aligned = (data_offset % PAGE_ALIGNMENT_16KB) == 0
                if abi in ABI_64BIT and not is_aligned:
                    raise ValueError(
                        f"{label} is uncompressed (ZIP_STORED) at byte offset {data_offset} "
                        f"(offset % {PAGE_ALIGNMENT_16KB} = {data_offset % PAGE_ALIGNMENT_16KB}); "
                        f"expected 16 KB alignment ({PAGE_ALIGNMENT_16KB} bytes)"
                    )
                aligned_16kb: bool | None = is_aligned
            else:
                if require_uncompressed:
                    raise ValueError(
                        f"{label} is compressed (method={info.compress_type}), "
                        f"which violates --require-uncompressed"
                    )
                aligned_16kb = None

            results.append(
                ApkEntryResult(
                    entry_name=info.filename,
                    abi=abi,
                    compress_type=info.compress_type,
                    data_offset=data_offset,
                    aligned_16kb=aligned_16kb,
                    elf_result=elf_result,
                )
            )

    if require_native and not results:
        raise ValueError(f"{path.name} contains no native lib/<abi>/*.so libraries")
    return ArtifactCheckResult(path=path, kind="apk", entries=tuple(results))


def check_aar_16kb(aar_path: Path, *, require_native: bool = False) -> ArtifactCheckResult:
    """Verify Android 16 KB ELF64 PT_LOAD readiness for all jni/<abi>/*.so entries in an AAR."""
    path = Path(aar_path)
    if not path.is_file() or path.stat().st_size == 0:
        raise ValueError(f"AAR file does not exist or is empty: {path}")

    results: list[ElfAlignmentResult] = []
    with open_verified_zip(path, path.name) as aar:
        for entry_name in aar.namelist():
            abi = _extract_abi(entry_name, "jni/")
            if abi is None:
                continue
            label = f"{path.name}!{entry_name}"
            results.append(check_elf_bytes(aar.read(entry_name), label, abi=abi))

    if require_native and not results:
        raise ValueError(f"{path.name} contains no native jni/<abi>/*.so libraries")
    return ArtifactCheckResult(path=path, kind="aar", entries=tuple(results))


def check_so_16kb(so_path: Path, *, abi: str | None = None) -> ElfAlignmentResult:
    """Verify Android 16 KB ELF64 PT_LOAD readiness for a standalone .so shared library."""
    path = Path(so_path)
    if not path.is_file() or path.stat().st_size == 0:
        raise ValueError(f"Shared library does not exist or is empty: {path}")
    inferred_abi = abi
    if inferred_abi is None and path.parent.name in KNOWN_ABIS:
        inferred_abi = path.parent.name
    return check_elf_bytes(path.read_bytes(), path.name, abi=inferred_abi)


def check_path_16kb(
    target: Path,
    *,
    require_uncompressed: bool = False,
    require_native: bool = False,
    abi: str | None = None,
) -> ArtifactCheckResult:
    path = Path(target)
    suffix = path.suffix.lower()
    if suffix == ".apk":
        return check_apk_16kb(
            path,
            require_uncompressed=require_uncompressed,
            require_native=require_native,
        )
    if suffix == ".aar":
        return check_aar_16kb(path, require_native=require_native)
    if suffix == ".so":
        return ArtifactCheckResult(
            path=path,
            kind="so",
            entries=(check_so_16kb(path, abi=abi),),
        )
    raise ValueError(f"Unsupported artifact extension for 16 KB check: {path.name}")


# ---------------------------------------------------------------------------
# POM, Gradle .module, and Central Portal metadata validators
# ---------------------------------------------------------------------------

POM_NS = "{http://maven.apache.org/POM/4.0.0}"
_BOM_EXPECTED_VARIANTS: dict[str, str] = {
    "apiElements": "java-api",
    "runtimeElements": "java-runtime",
}


def pom_child_text(parent: ET.Element, tag: str, label: str, *, namespace: str = "{*}") -> str:
    elem = parent.find(f"{namespace}{tag}")
    if elem is None or elem.text is None or not elem.text.strip():
        raise ValueError(f"Missing or empty <{tag}> in {label}")
    return elem.text.strip()


def verify_central_portal_metadata(
    project: ET.Element,
    label: str,
    *,
    namespace: str = "{*}",
    require_https_url: bool = False,
) -> None:
    """Validate Maven Central Portal required POM metadata (<name>, <description>, <url>, <licenses>, <developers>, <scm>)."""
    pom_child_text(project, "name", label, namespace=namespace)
    pom_child_text(project, "description", label, namespace=namespace)
    url = pom_child_text(project, "url", label, namespace=namespace)
    if require_https_url and not url.startswith("https://"):
        raise ValueError(f"POM <url> must use https:// in {label}: {url!r}")

    licenses = project.findall(f"{namespace}licenses/{namespace}license")
    if not licenses:
        raise ValueError(f"Missing <licenses>/<license> in {label}")
    for lic in licenses:
        pom_child_text(lic, "name", f"{label} <license>", namespace=namespace)
        pom_child_text(lic, "url", f"{label} <license>", namespace=namespace)

    developers = project.findall(f"{namespace}developers/{namespace}developer")
    if not developers:
        raise ValueError(f"Missing <developers>/<developer> in {label}")
    for dev in developers:
        pom_child_text(dev, "id", f"{label} <developer>", namespace=namespace)
        pom_child_text(dev, "name", f"{label} <developer>", namespace=namespace)

    scm = project.find(f"{namespace}scm")
    if scm is None:
        raise ValueError(f"Missing <scm> metadata in {label}")
    for field in ("connection", "developerConnection", "url"):
        pom_child_text(scm, field, f"{label} <scm>", namespace=namespace)


def verify_bom_pom(
    pom_path: Path,
    version: str,
    required_artifacts: Sequence[str],
    *,
    group_id: str = "mobi.parchment",
    artifact_id: str = "parchment-bom",
    require_central_portal: bool = True,
    exact_artifacts: bool = False,
) -> tuple[tuple[str, str, str], ...]:
    """Validate a constraints-only BOM .pom file and return sorted (group, artifact, version) constraints."""
    try:
        project = ET.parse(pom_path).getroot()
    except ET.ParseError as error:
        raise ValueError(f"Invalid XML in {pom_path.name}: {error}") from error

    if project.tag != f"{POM_NS}project":
        raise ValueError(f"Unexpected root tag {project.tag!r} in {pom_path.name}")
    if pom_child_text(project, "modelVersion", pom_path.name, namespace=POM_NS) != "4.0.0":
        raise ValueError(f"Expected <modelVersion>4.0.0</modelVersion> in {pom_path.name}")

    actual_group = pom_child_text(project, "groupId", pom_path.name, namespace=POM_NS)
    actual_art = pom_child_text(project, "artifactId", pom_path.name, namespace=POM_NS)
    actual_ver = pom_child_text(project, "version", pom_path.name, namespace=POM_NS)
    packaging = pom_child_text(project, "packaging", pom_path.name, namespace=POM_NS)
    if (actual_group, actual_art, actual_ver) != (group_id, artifact_id, version):
        raise ValueError(
            f"Wrong coordinates in {pom_path.name}: got {actual_group}:{actual_art}:{actual_ver}, "
            f"expected '{version}' ({group_id}:{artifact_id}:{version})"
        )
    if packaging != "pom":
        raise ValueError(f"Expected <packaging>pom</packaging> in {pom_path.name}, got {packaging!r}")

    if require_central_portal:
        verify_central_portal_metadata(project, pom_path.name, namespace=POM_NS, require_https_url=True)

    direct_deps = project.findall(f"{POM_NS}dependencies/{POM_NS}dependency")
    if project.find(f"{POM_NS}dependencies") is not None and (require_central_portal or direct_deps):
        raise ValueError(
            f"BOM {pom_path.name} must not declare direct <dependencies> outside <dependencyManagement>"
        )

    dep_mgmt = project.find(f"{POM_NS}dependencyManagement")
    if dep_mgmt is None:
        raise ValueError(f"Missing <dependencyManagement> in {pom_path.name}")
    managed_deps = dep_mgmt.findall(f"{POM_NS}dependencies/{POM_NS}dependency")
    if not managed_deps:
        raise ValueError(f"<dependencyManagement> contains zero constraints in {pom_path.name}")

    constraints: list[tuple[str, str, str]] = []
    seen_coords: set[tuple[str, str]] = set()
    for dep in managed_deps:
        fields = [child.tag.removeprefix(POM_NS) for child in dep]
        if sorted(fields) != ["artifactId", "groupId", "version"]:
            raise ValueError(f"Unexpected managed constraint fields in {pom_path.name}: {fields}")
        dep_group = pom_child_text(dep, "groupId", f"{pom_path.name} managed dependency", namespace=POM_NS)
        dep_art = pom_child_text(dep, "artifactId", f"{pom_path.name} managed dependency", namespace=POM_NS)
        dep_ver = pom_child_text(dep, "version", f"{pom_path.name} managed dependency", namespace=POM_NS)
        if dep_group != group_id:
            raise ValueError(
                f"Unexpected external group {dep_group!r} in {pom_path.name} managed dependency {dep_art!r}"
            )
        if dep_ver != version:
            raise ValueError(
                f"Version mismatch for {dep_group}:{dep_art} in {pom_path.name}: "
                f"got {dep_ver!r}, expected {version!r}"
            )
        if (dep_group, dep_art) in seen_coords:
            raise ValueError(f"Duplicate managed constraint {dep_group}:{dep_art} in {pom_path.name}")
        seen_coords.add((dep_group, dep_art))
        constraints.append((dep_group, dep_art, dep_ver))

    present = {art for _, art, _ in constraints}
    required_set = set(required_artifacts)
    if exact_artifacts:
        if present != required_set:
            missing = sorted(required_set - present)
            extra = sorted(present - required_set)
            raise ValueError(f"BOM POM constraint mismatch: missing={missing}, extra={extra}")
    else:
        missing_required = [art for art in required_artifacts if art not in present]
        if missing_required:
            raise ValueError(
                f"{pom_path.name} <dependencyManagement> is missing required artifacts: {missing_required}"
            )
    return tuple(sorted(constraints))


def verify_bom_module(
    module_path: Path,
    version: str,
    expected_constraints: tuple[tuple[str, str, str], ...],
    *,
    group_id: str = "mobi.parchment",
    artifact_id: str = "parchment-bom",
    require_all_variants: bool = True,
    allow_enforced_platform: bool = False,
) -> tuple[str, ...]:
    """Validate Gradle Module Metadata (.module) for a constraints-only BOM."""
    try:
        data = json.loads(module_path.read_text(encoding="utf-8"))
    except json.JSONDecodeError as error:
        raise ValueError(f"Invalid JSON in {module_path.name}: {error}") from error

    if not isinstance(data, dict):
        raise ValueError(f"Root JSON value in {module_path.name} must be an object")
    if data.get("formatVersion") != "1.1":
        raise ValueError(
            f"Expected Gradle module metadata formatVersion '1.1' in {module_path.name}, "
            f"got {data.get('formatVersion')!r}"
        )

    component = data.get("component")
    if not isinstance(component, dict):
        raise ValueError(f"Missing component object in {module_path.name}")
    actual_comp = (component.get("group"), component.get("module"), component.get("version"))
    if actual_comp != (group_id, artifact_id, version):
        raise ValueError(
            f"Wrong component coordinates in {module_path.name}: got {actual_comp}, "
            f"expected {(group_id, artifact_id, version)}"
        )

    variants = data.get("variants")
    if not isinstance(variants, list) or not variants:
        raise ValueError(f"Missing variants list in {module_path.name}")

    seen_variants: set[str] = set()
    matched_platform_variants = 0
    for variant in variants:
        if not isinstance(variant, dict):
            raise ValueError(f"Malformed variant entry in {module_path.name}")
        name = variant.get("name")
        if require_all_variants and (name not in _BOM_EXPECTED_VARIANTS or name in seen_variants):
            raise ValueError(f"Unexpected or duplicate variant {name!r} in {module_path.name}")
        if isinstance(name, str):
            seen_variants.add(name)

        attrs = variant.get("attributes")
        if not isinstance(attrs, dict):
            raise ValueError(f"Missing attributes on variant {name!r} in {module_path.name}")
        category = attrs.get("org.gradle.category")
        allowed_categories = {"platform", "enforced-platform"} if allow_enforced_platform else {"platform"}
        if category not in allowed_categories:
            raise ValueError(
                f"Variant {name!r} in {module_path.name} has unexpected org.gradle.category={category!r}"
            )
        if require_all_variants and isinstance(name, str):
            expected_usage = _BOM_EXPECTED_VARIANTS[name]
            if attrs.get("org.gradle.usage") != expected_usage:
                raise ValueError(
                    f"Variant {name!r} in {module_path.name} must have org.gradle.usage={expected_usage!r}, "
                    f"got {attrs.get('org.gradle.usage')!r}"
                )

        if variant.get("files"):
            raise ValueError(f"Platform BOM variant {name!r} in {module_path.name} must not publish files")
        if variant.get("dependencies"):
            raise ValueError(
                f"Platform BOM variant {name!r} in {module_path.name} must not declare direct dependencies"
            )

        if category == "platform":
            matched_platform_variants += 1
            raw_constraints = variant.get("dependencyConstraints")
            if not isinstance(raw_constraints, list) or not raw_constraints:
                raise ValueError(
                    f"Variant {name!r} in {module_path.name} has empty or missing dependencyConstraints"
                )
            parsed_constraints: list[tuple[str, str, str]] = []
            seen_pairs: set[tuple[str, str]] = set()
            for entry in raw_constraints:
                if not isinstance(entry, dict):
                    raise ValueError(f"Malformed constraint in variant {name!r} of {module_path.name}")
                c_group = entry.get("group")
                c_mod = entry.get("module")
                c_ver_obj = entry.get("version")
                c_ver = c_ver_obj.get("requires") if isinstance(c_ver_obj, dict) else None
                if not all(isinstance(v, str) and v for v in (c_group, c_mod, c_ver)):
                    raise ValueError(
                        f"Incomplete constraint {entry!r} in variant {name!r} of {module_path.name}"
                    )
                if c_ver_obj != {"requires": version}:
                    raise ValueError(
                        f"Constraint version mismatch in variant {name!r} of {module_path.name}: "
                        f"{c_group}:{c_mod} has {c_ver_obj!r}, expected only requires {version!r}"
                    )
                pair = (str(c_group), str(c_mod))
                if pair in seen_pairs:
                    raise ValueError(
                        f"Duplicate constraint {c_group}:{c_mod} in variant {name!r} of {module_path.name}"
                    )
                seen_pairs.add(pair)
                parsed_constraints.append((str(c_group), str(c_mod), str(c_ver)))

            if tuple(sorted(parsed_constraints)) != tuple(sorted(expected_constraints)):
                raise ValueError(
                    f"POM / Gradle module constraint parity mismatch in variant {name!r} of {module_path.name}: "
                    f"module={sorted(parsed_constraints)}, expected={sorted(expected_constraints)}"
                )

    if matched_platform_variants == 0:
        raise ValueError(f"BOM module {module_path.name} has no 'platform' variants")
    if require_all_variants:
        missing_variants = sorted(set(_BOM_EXPECTED_VARIANTS) - seen_variants)
        if missing_variants:
            raise ValueError(f"Missing expected platform variants in {module_path.name}: {missing_variants}")
    return tuple(sorted(seen_variants))


# ---------------------------------------------------------------------------
# Embedded lint.jar verifier
# ---------------------------------------------------------------------------

ISSUE_REGISTRY_SERVICE = "META-INF/services/com.android.tools.lint.client.api.IssueRegistry"
DEFAULT_FORBIDDEN_LINT_PREFIXES: tuple[str, ...] = (
    "kotlin/",
    "kotlinx/",
    "com/android/tools/lint/",
    "org/jetbrains/uast/",
    "com/intellij/",
)
FORBIDDEN_LINT_PREFIXES = DEFAULT_FORBIDDEN_LINT_PREFIXES
_FQCN_RE = re.compile(r"^[A-Za-z_$][A-Za-z0-9_$]*(?:\.[A-Za-z_$][A-Za-z0-9_$]*)*$")


@dataclass(frozen=True)
class EmbeddedLintResult:
    present: bool
    service_classes: tuple[str, ...]
    class_count: int


def _parse_service_loader_classes(text: str, label: str) -> tuple[str, ...]:
    classes: list[str] = []
    for line_no, raw_line in enumerate(text.splitlines(), start=1):
        line = raw_line.split("#", 1)[0].strip()
        if not line:
            continue
        if not _FQCN_RE.fullmatch(line):
            raise ValueError(f"{label}:{line_no}: Invalid IssueRegistry class name {line!r}")
        classes.append(line)
    if not classes:
        raise ValueError(f"{label} declares no IssueRegistry implementation")
    return tuple(classes)


def verify_lint_jar_bytes(
    lint_bytes: bytes,
    label: str,
    *,
    forbidden_prefixes: tuple[str, ...] = DEFAULT_FORBIDDEN_LINT_PREFIXES,
) -> EmbeddedLintResult:
    """Validate an embedded lint.jar archive payload for service registration, bytecode magic, and shading purity."""
    with open_verified_zip(lint_bytes, label) as lint_jar:
        names = lint_jar.namelist()
        name_set = set(names)
        if ISSUE_REGISTRY_SERVICE not in name_set:
            raise ValueError(f"{label} is missing {ISSUE_REGISTRY_SERVICE}")

        try:
            service_text = lint_jar.read(ISSUE_REGISTRY_SERVICE).decode("utf-8")
        except UnicodeDecodeError as error:
            raise ValueError(f"{label} IssueRegistry service is not valid UTF-8") from error
        service_classes = _parse_service_loader_classes(
            service_text, f"{label}!{ISSUE_REGISTRY_SERVICE}"
        )

        class_entries = [entry for entry in names if entry.endswith(".class")]
        if not class_entries:
            raise ValueError(f"{label} contains zero compiled .class entries")

        for entry in names:
            for prefix in forbidden_prefixes:
                if entry.startswith(prefix):
                    raise ValueError(
                        f"{label} bundles forbidden shaded class {entry!r} (prefix {prefix!r})"
                    )
        for entry in class_entries:
            data = lint_jar.read(entry)
            if len(data) < 10 or data[:4] != b"\xca\xfe\xba\xbe":
                raise ValueError(f"{label}!{entry} does not have a valid 0xCAFEBABE class header")

        for fqcn in service_classes:
            expected_entry = fqcn.replace(".", "/") + ".class"
            if expected_entry not in name_set:
                raise ValueError(
                    f"{label} service {fqcn!r} points to missing class {expected_entry!r}"
                )

    return EmbeddedLintResult(
        present=True,
        service_classes=service_classes,
        class_count=len(class_entries),
    )


def check_embedded_lint_jar(
    aar_path: Path,
    *,
    require_present: bool = False,
    forbidden_prefixes: tuple[str, ...] = DEFAULT_FORBIDDEN_LINT_PREFIXES,
) -> EmbeddedLintResult:
    """Validate optional/required lint.jar embedded inside an Android AAR."""
    path = Path(aar_path)
    if not path.is_file() or path.stat().st_size == 0:
        raise ValueError(f"AAR file does not exist or is empty: {path}")

    with open_verified_zip(path, path.name) as aar:
        if "lint.jar" not in aar.namelist():
            if require_present:
                raise ValueError(f"{path.name} is missing required lint.jar")
            return EmbeddedLintResult(present=False, service_classes=(), class_count=0)
        lint_bytes = aar.read("lint.jar")

    return verify_lint_jar_bytes(
        lint_bytes,
        f"{path.name}!lint.jar",
        forbidden_prefixes=forbidden_prefixes,
    )


# ---------------------------------------------------------------------------
# APK manifest & DEX policy reader (apkanalyzer)
# ---------------------------------------------------------------------------


def read_apk_manifest_and_classes(
    apk_path: Path,
    *,
    analyzer: str | None = None,
) -> tuple[str, set[str]]:
    """Return (printed_manifest_xml, set_of_defined_dex_class_names) via apkanalyzer."""
    tool = analyzer if analyzer is not None else find_apkanalyzer()
    manifest = subprocess.check_output([tool, "manifest", "print", str(apk_path)], text=True)
    packages = subprocess.check_output([tool, "dex", "packages", "--defined-only", str(apk_path)], text=True)
    classes = {row.split()[-1] for row in packages.splitlines() if row.startswith("C ")}
    return manifest, classes


def verify_apk_classes(
    classes: Iterable[str],
    required_classes: Iterable[str],
    forbidden_prefixes: tuple[str, ...],
    *,
    label: str = "APK",
) -> None:
    """Verify every required class is present and no class starts with a forbidden prefix."""
    class_set = set(classes)
    missing = set(required_classes) - class_set
    if missing:
        raise ValueError(f"Missing {label} classes {sorted(missing)}")
    for name in sorted(class_set):
        if name.startswith(forbidden_prefixes):
            raise ValueError(f"Unexpected {label} class {name}")
