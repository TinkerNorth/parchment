# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Unit tests for parchment_verify.archives shared archive/ELF/POM/APK helpers."""

from __future__ import annotations

import io
from pathlib import Path
import struct
import tempfile
import unittest
from zipfile import ZipFile

from parchment_verify.archives import (
    ELFCLASS64,
    PAGE_ALIGNMENT_16KB,
    check_elf_bytes,
    open_verified_zip,
    parse_dex_header,
    sha256_bytes,
    sha256_file,
    verify_apk_classes,
    verify_lint_jar_bytes,
    verify_zip_entries,
)


def _make_zip(entries: list[tuple[str, bytes]]) -> bytes:
    buf = io.BytesIO()
    with ZipFile(buf, "w") as zf:
        for name, data in entries:
            zf.writestr(name, data)
    return buf.getvalue()


def _make_minimal_elf64(*, p_align: int = PAGE_ALIGNMENT_16KB, p_offset: int = 0x4000, p_vaddr: int = 0x4000) -> bytes:
    ehdr = bytearray(64)
    ehdr[0:4] = b"\x7fELF"
    ehdr[4] = ELFCLASS64
    ehdr[5] = 1  # little-endian
    ehdr[6] = 1
    struct.pack_into("<HHIQQQIHHHHHH", ehdr, 16, 3, 183, 1, 0, 64, 0, 0, 64, 56, 1, 64, 0, 0)
    phdr = struct.pack("<IIQQQQQQ", 1, 5, p_offset, p_vaddr, p_vaddr, 0x100, 0x100, p_align)
    return bytes(ehdr) + phdr


class ArchivesTest(unittest.TestCase):
    def test_open_verified_zip_rejects_duplicates_corrupt_and_non_zip(self) -> None:
        good = _make_zip([("a.txt", b"hello")])
        with open_verified_zip(good, "good.zip") as zf:
            self.assertEqual(zf.read("a.txt"), b"hello")

        with self.assertWarnsRegex(UserWarning, "Duplicate name"):
            dup = _make_zip([("a.txt", b"1"), ("a.txt", b"2")])
        with self.assertRaisesRegex(ValueError, "Duplicate zip entry"):
            open_verified_zip(dup, "dup.zip")

        corrupt = good.replace(b"hello", b"HELLO", 1)
        with self.assertRaisesRegex(ValueError, "corrupt"):
            open_verified_zip(corrupt, "corrupt.zip")

        with self.assertRaisesRegex(ValueError, "not a valid zip"):
            open_verified_zip(b"not-a-zip", "bad.zip")

    def test_verify_zip_entries_and_sha256(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "sample.zip"
            path.write_bytes(_make_zip([("a.txt", b"1"), ("opt.txt", b"2")]))
            self.assertEqual(len(sha256_bytes(path)), 32)
            self.assertEqual(sha256_file(path), sha256_bytes(path).hex())
            with open_verified_zip(path) as zf:
                present = verify_zip_entries(zf, {"a.txt"}, optional={"opt.txt", "unused.txt"})
                self.assertEqual(present, {"opt.txt"})
                with self.assertRaisesRegex(ValueError, "Unexpected or missing"):
                    verify_zip_entries(zf, {"a.txt"})

    def test_check_elf_bytes_enforces_16kb_alignment_and_congruence(self) -> None:
        res = check_elf_bytes(_make_minimal_elf64(), "libok.so", abi="arm64-v8a")
        self.assertEqual(res.min_p_align, PAGE_ALIGNMENT_16KB)
        with self.assertRaisesRegex(ValueError, "16 KB"):
            check_elf_bytes(_make_minimal_elf64(p_align=4096), "lib4k.so", abi="arm64-v8a")
        with self.assertRaisesRegex(ValueError, "congruence"):
            check_elf_bytes(_make_minimal_elf64(p_offset=0x1000, p_vaddr=0x2000), "libbad.so", abi="arm64-v8a")

    def test_parse_dex_header_reads_counts(self) -> None:
        hdr = bytearray(0x70)
        hdr[0:8] = b"dex\n037\x00"
        struct.pack_into("<III", hdr, 32, 0x70, 0x70, 0x12345678)
        struct.pack_into("<I", hdr, 88, 4321)
        struct.pack_into("<I", hdr, 96, 123)
        stats = parse_dex_header(bytes(hdr), "classes.dex")
        self.assertEqual(stats.version, "037")
        self.assertEqual(stats.method_ids_size, 4321)
        self.assertEqual(stats.class_defs_size, 123)

    def test_verify_lint_jar_bytes_enforces_registry_and_no_shaded_deps(self) -> None:
        service = "META-INF/services/com.android.tools.lint.client.api.IssueRegistry"
        valid = _make_zip(
            [
                (service, b"mobi.parchment.lint.Reg\n"),
                ("mobi/parchment/lint/Reg.class", b"\xca\xfe\xba\xbe" + b"\x00" * 16),
            ]
        )
        result = verify_lint_jar_bytes(valid, "lint.jar")
        self.assertTrue(result.present)
        self.assertEqual(result.service_classes, ("mobi.parchment.lint.Reg",))
        self.assertEqual(result.class_count, 1)

        shaded = _make_zip(
            [
                (service, b"mobi.parchment.lint.Reg\n"),
                ("mobi/parchment/lint/Reg.class", b"\xca\xfe\xba\xbe" + b"\x00" * 16),
                ("kotlin/Unit.class", b"\xca\xfe\xba\xbe" + b"\x00" * 16),
            ]
        )
        with self.assertRaisesRegex(ValueError, "shaded"):
            verify_lint_jar_bytes(shaded, "lint.jar")

    def test_verify_apk_classes(self) -> None:
        verify_apk_classes({"a.B", "c.D"}, {"a.B"}, ("org.junit.",))
        with self.assertRaisesRegex(ValueError, "Missing"):
            verify_apk_classes({"c.D"}, {"a.B"}, ())
        with self.assertRaisesRegex(ValueError, "Unexpected"):
            verify_apk_classes({"a.B", "org.junit.Assert"}, {"a.B"}, ("org.junit.",))


if __name__ == "__main__":
    unittest.main()
