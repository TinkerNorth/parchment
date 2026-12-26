# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Tests for the pure-Python Android 16 KB page-size alignment verifier."""
from __future__ import annotations

from dataclasses import FrozenInstanceError
from pathlib import Path
import struct
import subprocess
import sys
import tempfile
import unittest
from zipfile import ZIP_DEFLATED, ZIP_STORED, ZipFile, ZipInfo
import zlib

from check_16kb_alignment import (
    PAGE_ALIGNMENT_16KB,
    check_aar_16kb,
    check_apk_16kb,
    check_elf_bytes,
    check_so_16kb,
)

SCRIPT_PATH = Path(__file__).resolve().with_name("check_16kb_alignment.py")

EM_386 = 3
EM_ARM = 40
EM_X86_64 = 62
EM_AARCH64 = 183


def _build_elf64(
    *,
    machine: int = EM_AARCH64,
    pt_loads: tuple[tuple[int, int, int], ...] = (
        (0x0000, 0x0000, 0x4000),
        (0x4000, 0x4000, 0x4000),
    ),
) -> bytes:
    """Build a minimal valid little-endian ELF64 binary with specified (p_offset, p_vaddr, p_align) PT_LOADs."""
    e_ident = b"\x7fELF" + bytes((2, 1, 1, 0)) + b"\x00" * 8
    e_phoff = 64
    e_phentsize = 56
    e_phnum = len(pt_loads)
    header = e_ident + struct.pack(
        "<HHIQQQIHHHHHH",
        3,  # ET_DYN
        machine,
        1,  # EV_CURRENT
        0,  # e_entry
        e_phoff,
        0,  # e_shoff
        0,  # e_flags
        64,  # e_ehsize
        e_phentsize,
        e_phnum,
        0,  # e_shentsize
        0,  # e_shnum
        0,  # e_shstrndx
    )
    phdrs = bytearray()
    for p_offset, p_vaddr, p_align in pt_loads:
        phdrs.extend(
            struct.pack(
                "<IIQQQQQQ",
                1,  # PT_LOAD
                5,  # PF_R | PF_X
                p_offset,
                p_vaddr,
                p_vaddr,
                0x100,
                0x100,
                p_align,
            )
        )
    return header + bytes(phdrs)


def _build_elf32(
    *,
    machine: int = EM_ARM,
    pt_loads: tuple[tuple[int, int, int], ...] = ((0x0000, 0x0000, 0x1000),),
) -> bytes:
    """Build a minimal valid little-endian ELF32 binary."""
    e_ident = b"\x7fELF" + bytes((1, 1, 1, 0)) + b"\x00" * 8
    e_phoff = 52
    e_phentsize = 32
    e_phnum = len(pt_loads)
    header = e_ident + struct.pack(
        "<HHIIIIIHHHHHH",
        3,  # ET_DYN
        machine,
        1,
        0,
        e_phoff,
        0,
        0,
        52,
        e_phentsize,
        e_phnum,
        0,
        0,
        0,
    )
    phdrs = bytearray()
    for p_offset, p_vaddr, p_align in pt_loads:
        phdrs.extend(
            struct.pack(
                "<IIIIIIII",
                1,  # PT_LOAD
                p_offset,
                p_vaddr,
                p_vaddr,
                0x100,
                0x100,
                5,
                p_align,
            )
        )
    return header + bytes(phdrs)


def _build_aligned_apk(
    apk_path: Path,
    entries: list[tuple[str, bytes, int, int | None]],
    *,
    central_extra_empty: bool = True,
) -> Path:
    """Build a valid ZIP/APK where each entry is (name, data, compress_type, target_alignment).

    When target_alignment is an int (e.g. 16384 or 4096) and compress_type == ZIP_STORED,
    pads the Local File Header extra field (like Android zipalign) so the raw payload begins
    at an exact multiple of target_alignment, while optionally leaving the Central Directory
    extra field empty (matching real zipalign behavior).
    """
    out = bytearray()
    central_records = bytearray()
    for name, payload, compress_type, alignment in entries:
        name_bytes = name.encode("utf-8")
        crc = zlib.crc32(payload) & 0xFFFFFFFF
        if compress_type == ZIP_STORED:
            comp_bytes = payload
        elif compress_type == ZIP_DEFLATED:
            compressor = zlib.compressobj(level=6, method=zlib.DEFLATED, wbits=-zlib.MAX_WBITS)
            comp_bytes = compressor.compress(payload) + compressor.flush()
        else:
            raise ValueError(f"Unsupported compress_type {compress_type}")

        header_offset = len(out)
        local_extra = b""
        if alignment is not None and compress_type == ZIP_STORED:
            base_data_offset = header_offset + 30 + len(name_bytes)
            rem = base_data_offset % alignment
            pad = (alignment - rem) % alignment
            # Keep local extra realistic and non-zero when needed.
            local_extra = b"\x00" * pad

        local_header = struct.pack(
            "<IHHHHHIIIHH",
            0x04034B50,
            20,
            0,
            compress_type,
            0,
            0,
            crc,
            len(comp_bytes),
            len(payload),
            len(name_bytes),
            len(local_extra),
        )
        out.extend(local_header)
        out.extend(name_bytes)
        out.extend(local_extra)
        out.extend(comp_bytes)

        cd_extra = b"" if central_extra_empty else local_extra
        central_records.extend(
            struct.pack(
                "<IHHHHHHIIIHHHHHII",
                0x02014B50,
                20,
                20,
                0,
                compress_type,
                0,
                0,
                crc,
                len(comp_bytes),
                len(payload),
                len(name_bytes),
                len(cd_extra),
                0,
                0,
                0,
                0,
                header_offset,
            )
        )
        central_records.extend(name_bytes)
        central_records.extend(cd_extra)

    cd_offset = len(out)
    out.extend(central_records)
    eocd = struct.pack(
        "<IHHHHIIH",
        0x06054B50,
        0,
        0,
        len(entries),
        len(entries),
        len(central_records),
        cd_offset,
        0,
    )
    out.extend(eocd)
    apk_path.write_bytes(bytes(out))
    return apk_path


class Check16KbAlignmentTest(unittest.TestCase):
    def setUp(self) -> None:
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)

    def test_elf64_passing_arm64_and_x86_64_and_failing_4kb_or_incongruent(self) -> None:
        arm64_ok = _build_elf64(machine=EM_AARCH64)
        res_arm64 = check_elf_bytes(arm64_ok, "libparchment_adpf.so", abi="arm64-v8a")
        self.assertEqual(res_arm64.elf_class, 2)
        self.assertEqual(res_arm64.min_p_align, PAGE_ALIGNMENT_16KB)
        with self.assertRaises(FrozenInstanceError):
            res_arm64.min_p_align = 0  # type: ignore[misc]

        x86_64_ok = _build_elf64(
            machine=EM_X86_64,
            pt_loads=((0x0000, 0x0000, 0x10000), (0x4000, 0x4000, 0x4000)),
        )
        res_x86_64 = check_elf_bytes(x86_64_ok, "libparchment_adpf.so", abi="x86_64")
        self.assertEqual(res_x86_64.min_p_align, PAGE_ALIGNMENT_16KB)

        # 4 KB aligned ELF64 PT_LOAD fails.
        elf_4kb = _build_elf64(machine=EM_AARCH64, pt_loads=((0x0000, 0x0000, 0x1000),))
        with self.assertRaisesRegex(ValueError, "0x1000"):
            check_elf_bytes(elf_4kb, "bad4k.so", abi="arm64-v8a")

        # Non-power-of-two p_align (e.g. 3 * 16384 = 49152) fails.
        elf_non_pow2 = _build_elf64(machine=EM_AARCH64, pt_loads=((0x0000, 0x0000, 0xC000),))
        with self.assertRaisesRegex(ValueError, "power-of-two"):
            check_elf_bytes(elf_non_pow2, "badpow2.so", abi="arm64-v8a")

        # Incongruent p_offset % 16384 != p_vaddr % 16384 fails.
        elf_incongruent = _build_elf64(machine=EM_AARCH64, pt_loads=((0x1000, 0x2000, 0x4000),))
        with self.assertRaisesRegex(ValueError, "congruence"):
            check_elf_bytes(elf_incongruent, "incongruent.so", abi="arm64-v8a")

        # Wrong architecture packed under arm64-v8a fails.
        with self.assertRaisesRegex(ValueError, "machine"):
            check_elf_bytes(x86_64_ok, "swapped.so", abi="arm64-v8a")

    def test_elf32_arm_and_x86_pass_without_16kb_requirement(self) -> None:
        arm32 = _build_elf32(machine=EM_ARM, pt_loads=((0x0000, 0x0000, 0x1000),))
        x86 = _build_elf32(machine=EM_386, pt_loads=((0x0000, 0x0000, 0x1000),))
        self.assertEqual(check_elf_bytes(arm32, "arm32.so", abi="armeabi-v7a").elf_class, 1)
        self.assertEqual(check_elf_bytes(x86, "x86.so", abi="x86").elf_class, 1)

        # ELF32 placed in arm64-v8a directory fails.
        with self.assertRaisesRegex(ValueError, "ELF64"):
            check_elf_bytes(arm32, "wrong_class.so", abi="arm64-v8a")

    def test_rejects_truncated_and_non_elf_junk(self) -> None:
        for label, payload in (
            ("empty", b""),
            ("junk", b"NOT_AN_ELF_FILE_AT_ALL" * 4),
            ("truncated-header", b"\x7fELF\x02\x01\x01\x00" + b"\x00" * 16),
            ("zero-phnum", _build_elf64(pt_loads=())),
            ("truncated-phdr", _build_elf64()[:80]),
        ):
            with self.subTest(case=label):
                with self.assertRaises(ValueError):
                    check_elf_bytes(payload, f"{label}.so", abi="arm64-v8a")

    def test_apk_uncompressed_16kb_aligned_passes_even_with_empty_central_extra(self) -> None:
        apk = _build_aligned_apk(
            self.root / "aligned16k.apk",
            [
                ("AndroidManifest.xml", b"<manifest/>", ZIP_DEFLATED, None),
                ("lib/arm64-v8a/libparchment_adpf.so", _build_elf64(machine=EM_AARCH64), ZIP_STORED, 16384),
                ("lib/x86_64/libparchment_adpf.so", _build_elf64(machine=EM_X86_64), ZIP_STORED, 16384),
                ("lib/armeabi-v7a/libparchment_adpf.so", _build_elf32(machine=EM_ARM), ZIP_STORED, 4096),
                ("lib/x86/libparchment_adpf.so", _build_elf32(machine=EM_386), ZIP_STORED, 4096),
            ],
            central_extra_empty=True,
        )
        result = check_apk_16kb(apk, require_uncompressed=True, require_native=True)
        self.assertEqual(result.kind, "apk")
        self.assertEqual(len(result.entries), 4)
        for entry in result.entries:
            if entry.abi in ("arm64-v8a", "x86_64"):
                self.assertEqual(entry.data_offset % PAGE_ALIGNMENT_16KB, 0)
                self.assertTrue(entry.aligned_16kb)

    def test_apk_with_zip64_extra_header_computes_exact_local_data_offset(self) -> None:
        # Build a valid ZIP with an explicit ZIP64 Extended Information extra field (header ID 0x0001)
        # padded to an exact 16 KB boundary in the Local File Header while Central Directory omits padding.
        apk_path = self.root / "zip64-aligned.apk"
        payload = _build_elf64(machine=EM_AARCH64)
        name_bytes = b"lib/arm64-v8a/libparchment_adpf.so"
        crc = zlib.crc32(payload) & 0xFFFFFFFF
        zip64_extra = struct.pack("<HHQQ", 0x0001, 16, len(payload), len(payload))
        base_after_zip64 = 30 + len(name_bytes) + len(zip64_extra)
        pad_len = (PAGE_ALIGNMENT_16KB - (base_after_zip64 % PAGE_ALIGNMENT_16KB)) % PAGE_ALIGNMENT_16KB
        local_extra = zip64_extra + (b"\x00" * pad_len)
        self.assertEqual((30 + len(name_bytes) + len(local_extra)) % PAGE_ALIGNMENT_16KB, 0)

        out = bytearray()
        out.extend(
            struct.pack(
                "<IHHHHHIIIHH",
                0x04034B50,
                45,
                0x0800,
                ZIP_STORED,
                0,
                0,
                crc,
                0xFFFFFFFF,
                0xFFFFFFFF,
                len(name_bytes),
                len(local_extra),
            )
        )
        out.extend(name_bytes)
        out.extend(local_extra)
        out.extend(payload)

        cd_offset = len(out)
        cd = bytearray()
        cd.extend(
            struct.pack(
                "<IHHHHHHIIIHHHHHII",
                0x02014B50,
                45,
                45,
                0x0800,
                ZIP_STORED,
                0,
                0,
                crc,
                0xFFFFFFFF,
                0xFFFFFFFF,
                len(name_bytes),
                len(zip64_extra),
                0,
                0,
                0,
                0,
                0,
            )
        )
        cd.extend(name_bytes)
        cd.extend(zip64_extra)
        out.extend(cd)
        out.extend(
            struct.pack(
                "<IHHHHIIH",
                0x06054B50,
                0,
                0,
                1,
                1,
                len(cd),
                cd_offset,
                0,
            )
        )
        apk_path.write_bytes(bytes(out))

        result = check_apk_16kb(apk_path, require_uncompressed=True, require_native=True)
        self.assertEqual(len(result.entries), 1)
        self.assertEqual(result.entries[0].data_offset, PAGE_ALIGNMENT_16KB)
        self.assertTrue(result.entries[0].aligned_16kb)

    def test_apk_uncompressed_only_4kb_aligned_fails(self) -> None:
        # Place a 4096-byte-aligned entry that is NOT 16384-aligned (data_offset == 4096).
        apk = _build_aligned_apk(
            self.root / "misaligned4k.apk",
            [
                ("AndroidManifest.xml", b"X" * 100, ZIP_STORED, None),
                ("lib/arm64-v8a/libparchment_adpf.so", _build_elf64(machine=EM_AARCH64), ZIP_STORED, 4096),
            ],
            central_extra_empty=True,
        )
        with self.assertRaisesRegex(ValueError, "16384"):
            check_apk_16kb(apk, require_native=True)

    def test_apk_compressed_so_passes_when_optional_and_fails_with_require_uncompressed(self) -> None:
        apk = _build_aligned_apk(
            self.root / "compressed.apk",
            [
                ("AndroidManifest.xml", b"<manifest/>", ZIP_DEFLATED, None),
                ("lib/arm64-v8a/libparchment_adpf.so", _build_elf64(machine=EM_AARCH64), ZIP_DEFLATED, None),
            ],
        )
        result = check_apk_16kb(apk, require_uncompressed=False, require_native=True)
        self.assertEqual(len(result.entries), 1)
        self.assertEqual(result.entries[0].compress_type, ZIP_DEFLATED)
        self.assertIsNone(result.entries[0].aligned_16kb)

        with self.assertRaisesRegex(ValueError, "compressed"):
            check_apk_16kb(apk, require_uncompressed=True, require_native=True)

        # Compressed .so with 4 KB ELF64 PT_LOAD still fails even without --require-uncompressed.
        bad_elf_apk = _build_aligned_apk(
            self.root / "compressed-bad-elf.apk",
            [
                (
                    "lib/arm64-v8a/libparchment_adpf.so",
                    _build_elf64(machine=EM_AARCH64, pt_loads=((0, 0, 0x1000),)),
                    ZIP_DEFLATED,
                    None,
                ),
            ],
        )
        with self.assertRaisesRegex(ValueError, "0x1000"):
            check_apk_16kb(bad_elf_apk, require_uncompressed=False)

    def test_aar_and_standalone_so_checks_and_cli_exit_codes(self) -> None:
        aar = self.root / "parchment-adpf-release.aar"
        with ZipFile(aar, "w") as zf:
            zf.writestr("jni/arm64-v8a/libparchment_adpf.so", _build_elf64(machine=EM_AARCH64))
            zf.writestr("jni/x86_64/libparchment_adpf.so", _build_elf64(machine=EM_X86_64))
            zf.writestr("jni/armeabi-v7a/libparchment_adpf.so", _build_elf32(machine=EM_ARM))
            zf.writestr("jni/x86/libparchment_adpf.so", _build_elf32(machine=EM_386))
        aar_res = check_aar_16kb(aar, require_native=True)
        self.assertEqual(aar_res.kind, "aar")
        self.assertEqual(len(aar_res.entries), 4)

        so_dir = self.root / "arm64-v8a"
        so_dir.mkdir()
        so_path = so_dir / "libparchment_adpf.so"
        so_path.write_bytes(_build_elf64(machine=EM_AARCH64))
        so_res = check_so_16kb(so_path)
        self.assertEqual(so_res.abi, "arm64-v8a")

        # Pure-Java AAR fails when --require-native is set, passes otherwise.
        pure_aar = self.root / "pure.aar"
        with ZipFile(pure_aar, "w") as zf:
            info = ZipInfo("classes.jar")
            zf.writestr(info, b"PK\x05\x06" + b"\x00" * 18)
        self.assertEqual(len(check_aar_16kb(pure_aar, require_native=False).entries), 0)
        with self.assertRaisesRegex(ValueError, "no native"):
            check_aar_16kb(pure_aar, require_native=True)

        # CLI under isolated python3 -I -B.
        ok_proc = subprocess.run(
            [sys.executable, "-I", "-B", str(SCRIPT_PATH), "--require-native", str(aar), str(so_path)],
            text=True,
            capture_output=True,
        )
        self.assertEqual(ok_proc.returncode, 0, ok_proc.stderr)
        self.assertIn("parchment-adpf-release.aar", ok_proc.stdout)

        bad_so = self.root / "arm64-v8a" / "bad4k.so"
        bad_so.write_bytes(_build_elf64(machine=EM_AARCH64, pt_loads=((0, 0, 0x1000),)))
        fail_proc = subprocess.run(
            [sys.executable, "-I", "-B", str(SCRIPT_PATH), str(bad_so)],
            text=True,
            capture_output=True,
        )
        self.assertNotEqual(fail_proc.returncode, 0)
        self.assertIn("0x1000", fail_proc.stderr)
