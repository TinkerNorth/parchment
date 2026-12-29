# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Unit tests for deterministic Android TV earcon WAV synthesis."""

from __future__ import annotations

import pathlib
import struct
import tempfile
import unittest
import wave

import generate_tv_earcons


class GenerateTvEarconsTest(unittest.TestCase):
    def test_generates_six_deterministic_48khz_pop_free_wavs_within_budget(self) -> None:
        with tempfile.TemporaryDirectory() as tmp_a, tempfile.TemporaryDirectory() as tmp_b:
            dir_a = pathlib.Path(tmp_a)
            dir_b = pathlib.Path(tmp_b)
            sizes_a = generate_tv_earcons.generate_all(dir_a)
            sizes_b = generate_tv_earcons.generate_all(dir_b)

            self.assertEqual(len(sizes_a), 6)
            self.assertEqual(sizes_a, sizes_b)
            self.assertLessEqual(sum(sizes_a.values()), 45 * 1024)

            for name in sizes_a:
                bytes_a = (dir_a / name).read_bytes()
                bytes_b = (dir_b / name).read_bytes()
                self.assertEqual(bytes_a, bytes_b, f"{name} must be byte-identical")

                with wave.open(str(dir_a / name), "rb") as wav_file:
                    self.assertEqual(wav_file.getnchannels(), 1)
                    self.assertEqual(wav_file.getsampwidth(), 2)
                    self.assertEqual(wav_file.getframerate(), 48_000)
                    frames = wav_file.readframes(wav_file.getnframes())
                    samples = struct.unpack(f"<{wav_file.getnframes()}h", frames)

                self.assertGreater(len(samples), 400)
                self.assertEqual(samples[0], 0, f"{name} must start at zero")
                self.assertEqual(samples[-1], 0, f"{name} must end at zero")
                mean = sum(samples) / len(samples)
                self.assertLess(abs(mean), 4.0, f"{name} DC offset too high: {mean}")
                self.assertGreater(max(abs(s) for s in samples), 5_000)

    def test_checked_in_raw_earcons_match_generator(self) -> None:
        repo_root = pathlib.Path(__file__).resolve().parent.parent
        raw_dir = repo_root / "sample" / "src" / "main" / "res" / "raw"
        with tempfile.TemporaryDirectory() as tmp:
            tmp_dir = pathlib.Path(tmp)
            sizes = generate_tv_earcons.generate_all(tmp_dir)
            for name in sizes:
                checked_in = raw_dir / name
                self.assertTrue(checked_in.is_file(), f"Missing generated asset {checked_in}")
                self.assertEqual(
                    checked_in.read_bytes(),
                    (tmp_dir / name).read_bytes(),
                    f"Checked-in {name} drifted from scripts/generate_tv_earcons.py",
                )


if __name__ == "__main__":
    unittest.main()
