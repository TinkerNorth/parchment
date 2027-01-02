# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""In-process CLI branch tests for scripts/check_16kb_alignment.py."""

from __future__ import annotations

import io
from pathlib import Path
import struct
import tempfile
import unittest
from unittest.mock import patch

import check_16kb_alignment


def _minimal_elf64_16kb() -> bytes:
    ident = b"\x7fELF" + bytes([2, 1, 1]) + b"\x00" * 9
    ehdr = struct.pack("<16sHHIQQQIHHHHHH", ident, 3, 183, 1, 0, 64, 0, 0, 64, 56, 1, 0, 0, 0)
    phdr = struct.pack("<IIQQQQQQ", 1, 5, 0, 0, 0, 0x100, 0x100, 0x4000)
    return ehdr + phdr + b"\x00" * 0x100


class Check16KbAlignmentCliTest(unittest.TestCase):
    def test_main_verifies_valid_so_and_reports_errors(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            so_dir = Path(tmp) / "arm64-v8a"
            so_dir.mkdir()
            so_path = so_dir / "libdemo.so"
            so_path.write_bytes(_minimal_elf64_16kb())

            stdout = io.StringIO()
            with patch("sys.stdout", stdout):
                code = check_16kb_alignment.main([str(so_path), "--abi", "arm64-v8a"])
            self.assertEqual(code, 0)
            self.assertIn("Verified 16 KB readiness", stdout.getvalue())

            stderr = io.StringIO()
            with patch("sys.stderr", stderr):
                bad_code = check_16kb_alignment.main([str(Path(tmp) / "missing.so")])
            self.assertEqual(bad_code, 1)
            self.assertIn("16 KB page-size alignment check failed", stderr.getvalue())
