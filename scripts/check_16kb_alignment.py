# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Pure-Python verifier for Android 15/16 16 KB page-size alignment on APKs, AARs, and .so files."""
from __future__ import annotations

import argparse
from dataclasses import dataclass
from pathlib import Path
import struct
import sys
from zipfile import BadZipFile, ZIP_STORED, ZipFile, ZipInfo

PAGE_ALIGNMENT_16KB = 16384
ELF_MAGIC = b"\x7fELF"
ELFCLASS32 = 1
ELFCLASS64 = 2
ELFDATA2LSB = 1
ELF_PT_LOAD = 1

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


def _open_verified_zip(path: Path) -> ZipFile:
    try:
        zf = ZipFile(path)
    except BadZipFile as error:
        raise ValueError(f"{path.name} is not a valid zip archive") from error
    try:
        names = zf.namelist()
        if len(set(names)) != len(names):
            raise ValueError(f"{path.name} contains duplicate zip entries")
        bad_entry = zf.testzip()
        if bad_entry is not None:
            raise ValueError(f"{path.name} has corrupt zip entry {bad_entry!r}")
    except Exception:
        zf.close()
        raise
    return zf


def check_elf_bytes(
    data: bytes,
    label: str,
    *,
    abi: str | None = None,
) -> ElfAlignmentResult:
    """Validate an ELF64/ELF32 binary's headers and enforce 16 KB PT_LOAD alignment on ELF64."""
    if len(data) < 52 or data[:4] != ELF_MAGIC:
        raise ValueError(f"{label} is not a valid ELF binary")
    ei_class = data[4]
    ei_data = data[5]
    if ei_data != ELFDATA2LSB:
        raise ValueError(f"{label} expected little-endian ELF (EI_DATA=1), got {ei_data}")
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
            _e_shoff,
            _e_flags,
            _e_ehsize,
            e_phentsize,
            e_phnum,
            _e_shentsize,
            _e_shnum,
            _e_shstrndx,
        ) = struct.unpack_from("<HHIQQQIHHHHHH", data, 16)
        min_phentsize = 56
    else:
        (
            _e_type,
            e_machine,
            _e_version,
            _e_entry,
            e_phoff,
            _e_shoff,
            _e_flags,
            _e_ehsize,
            e_phentsize,
            e_phnum,
            _e_shentsize,
            _e_shnum,
            _e_shstrndx,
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
            f"{label} has invalid program header entry size {e_phentsize} (min {min_phentsize})"
        )
    table_end = e_phoff + e_phnum * e_phentsize
    if table_end > len(data):
        raise ValueError(
            f"{label} program header table ({e_phoff}..{table_end}) exceeds file size {len(data)}"
        )

    segments: list[PtLoadSegment] = []
    for index in range(e_phnum):
        offset = e_phoff + index * e_phentsize
        if ei_class == ELFCLASS64:
            (
                p_type,
                _p_flags,
                p_offset,
                p_vaddr,
                _p_paddr,
                _p_filesz,
                _p_memsz,
                p_align,
            ) = struct.unpack_from("<IIQQQQQQ", data, offset)
        else:
            (
                p_type,
                p_offset,
                p_vaddr,
                _p_paddr,
                _p_filesz,
                _p_memsz,
                _p_flags,
                p_align,
            ) = struct.unpack_from("<IIIIIIII", data, offset)

        if p_type != ELF_PT_LOAD:
            continue

        if ei_class == ELFCLASS64:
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

        segments.append(
            PtLoadSegment(index=index, p_offset=p_offset, p_vaddr=p_vaddr, p_align=p_align)
        )

    if not segments:
        raise ValueError(f"{label} contains no PT_LOAD segments")

    min_align = min(seg.p_align for seg in segments)
    return ElfAlignmentResult(
        label=label,
        abi=abi,
        elf_class=ei_class,
        machine=e_machine,
        load_segments=tuple(segments),
        min_p_align=min_align,
    )


def _compute_zip_entry_data_offset(
    apk_path: Path,
    info: ZipInfo,
    file_size: int,
) -> int:
    """Compute exact payload byte offset from the ZIP Local File Header (not Central Directory)."""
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
    with _open_verified_zip(path) as apk:
        for info in apk.infolist():
            abi = _extract_abi(info.filename, "lib/")
            if abi is None:
                continue
            label = f"{path.name}!{info.filename}"
            data_offset = _compute_zip_entry_data_offset(path, info, file_size)
            elf_bytes = apk.read(info.filename)
            elf_result = check_elf_bytes(elf_bytes, label, abi=abi)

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


def check_aar_16kb(
    aar_path: Path,
    *,
    require_native: bool = False,
) -> ArtifactCheckResult:
    """Verify Android 16 KB ELF64 PT_LOAD readiness for all jni/<abi>/*.so entries in an AAR."""
    path = Path(aar_path)
    if not path.is_file() or path.stat().st_size == 0:
        raise ValueError(f"AAR file does not exist or is empty: {path}")

    results: list[ElfAlignmentResult] = []
    with _open_verified_zip(path) as aar:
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


def check_path(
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


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "paths",
        nargs="+",
        type=Path,
        help="One or more .apk, .aar, or .so files to verify for 16 KB page-size readiness",
    )
    parser.add_argument(
        "--require-uncompressed",
        action="store_true",
        help="Reject compressed (.so not ZIP_STORED) native libraries inside APKs",
    )
    parser.add_argument(
        "--require-native",
        action="store_true",
        help="Fail if an APK or AAR contains zero native .so libraries",
    )
    parser.add_argument(
        "--abi",
        choices=sorted(KNOWN_ABIS),
        default=None,
        help="Explicit ABI for standalone .so files (inferred from parent directory if omitted)",
    )
    args = parser.parse_args(argv)
    try:
        for target in args.paths:
            result = check_path(
                target,
                require_uncompressed=args.require_uncompressed,
                require_native=args.require_native,
                abi=args.abi,
            )
            print(
                f"Verified 16 KB readiness for {result.path.name} "
                f"({result.kind}, {len(result.entries)} native libraries)"
            )
    except (OSError, ValueError) as error:
        print(f"16 KB page-size alignment check failed: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
