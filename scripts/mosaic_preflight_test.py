# SPDX-License-Identifier: Apache-2.0
"""Exercise preflight receipts with a synthetic recording. No service output parser."""

from pathlib import Path
import re
import shlex
import subprocess
import sys
import tempfile
import unittest

import check_mosaic_recording as reader
from check_mosaic_recording_test import DEVICE, SERIAL, Fixture, digest, line
from mosaic_snapshot import snapshot


class PreflightReceiptsTest(unittest.TestCase):
    def setUp(self):
        self.root = Path(self.enterContext(tempfile.TemporaryDirectory()))
        self.folder = self.root / "preflight"
        self.folder.mkdir()
        self.capture = Fixture(self.root)
        self.capture.write()
        self.opened = self.capture.journal[0]["ns"]
        self.device = snapshot((self.root / "test-00001.before").read_text()).device
        guide = Path(__file__).resolve().parents[1] / "checks/mosaic-trial/recording.md"
        self.guide = guide.read_text()
        commands = re.findall(r'^\| `([a-z]+)` \| `(adb [^`]+)` \|$', self.guide, re.M)
        self.assertEqual([name for name, _ in commands], [
            "device", "boot", "sdk", "display", "thermalservice", "battery",
        ])
        values = (DEVICE, self.device.boot_id, "35", "screen", "sensor\nreading", "source")
        self.rows = []
        for i, ((name, command), value) in enumerate(zip(commands, values, strict=True)):
            argv = shlex.split(command.replace("$SERIAL", SERIAL))
            self.rows.append(dict(name=name, argv=argv, begin=1001 + 2 * i, end=1002 + 2 * i, exit=0))
            self.output(i, (value + "\n").encode())
            (self.folder / (name + ".err")).write_bytes(b"")
        self.pin = self.save()

    def output(self, i, data):
        row = self.rows[i]
        (self.folder / row["name"]).write_bytes(data)
        row.update(bytes=len(data), sha256=digest(data))

    def save(self, raw=None, *, frozen="1000", binding=None):
        data = b"".join(map(line, self.rows)) if raw is None else raw
        (self.folder / "calls.jsonl").write_bytes(data)
        return digest(f"{binding or self.capture.frozen}\n{frozen}\n".encode() + data)

    def verify(self, pin):
        reader.check_preflight_receipts(
            self.folder, SERIAL, self.device, self.capture.frozen, self.opened, "1000", pin,
        )

    def cli(self, *extra, processes=True):
        args = [sys.executable, "-B", reader.__file__, "--session", "test", "--squares", "1",
                "--hz", "60", "--serial", SERIAL, "--sampler", self.capture.sampler,
                "--frozen-sha256", self.capture.frozen]
        if processes:
            args.extend(("--processes", DEVICE, self.root))
        result = subprocess.run([*args, *extra, self.root], capture_output=True, text=True, timeout=30)
        self.assertNotIn("Traceback", result.stderr)
        return result

    def test_documented_pin_matches_exact_bytes_and_refuses_overwrite(self):
        section = self.guide.split("## Check the preflight receipts offline")[1].split("\n## ")[0]
        command, = section.split("```sh\n")[1:]
        header, script = command.split("\nPY\n```")[0].split("\n", 1)
        self.assertEqual(shlex.split(header), [
            "python3", "-B", "-", "$PIN", "$FREEZE_NS", "$DIR", "$RECEIPT_PIN", "<<PY",
        ])
        private = Path(self.enterContext(tempfile.TemporaryDirectory(prefix="receipt pin ")))
        pin = private / "frozen"
        pin.write_text(self.capture.frozen + "\n")
        receipts = private / "receipts"
        args = [sys.executable, "-B", "-", pin, "1000", self.root, receipts]
        result = subprocess.run(args, input=script, capture_output=True, text=True, timeout=30)
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual(self.pin + "\n", receipts.read_text())
        args[4] = "999"
        result = subprocess.run(args, input=script, capture_output=True, text=True, timeout=30)
        self.assertNotEqual(0, result.returncode)
        self.assertEqual(self.pin + "\n", receipts.read_text())

    def test_receipts_match_without_deciding_what_the_dumps_mean(self):
        self.output(-2, b"IsStatusOverride: true\nThermal Status: 0\n")
        self.output(-1, b"UPDATES STOPPED\n")
        pin = self.save()
        before = {p: p.read_bytes() for p in self.root.rglob("*") if p.is_file()}
        result = self.cli("--preflight-receipts", "1000", pin)
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertIn("scheduled telemetry", result.stdout)
        self.assertIn("Matched six preflight receipts", result.stdout)
        self.assertIn("thermal and power conditions remain unverified", result.stdout)
        self.assertEqual(before, {p: p.read_bytes() for p in self.root.rglob("*") if p.is_file()})

    def test_receipts_require_the_complete_combined_recording(self):
        extra = ("--preflight-receipts", "1000", self.pin)
        result = self.cli(*extra, processes=False)
        self.assertEqual(2, result.returncode)
        self.assertIn("requires --processes", result.stderr)
        self.capture.rows.pop(self.capture.find("MosaicTelemetry:"))
        self.capture.update()
        self.capture.write()
        result = self.cli(*extra)
        self.assertEqual(2, result.returncode)
        self.assertIn("Activity check", result.stderr)
        self.assertEqual("", result.stdout)
        self.capture.journal[1] = dict(event="failure", reason="interrupted")
        self.capture.flush()
        self.capture.write()
        result = self.cli(*extra)
        self.assertEqual(2, result.returncode)
        self.assertIn("journal row 2: interrupted", result.stderr)

    def test_pin_covers_freeze_time_plan_and_every_receipt_byte(self):
        for pin in (self.pin.upper(), self.save(frozen="999"), self.save(binding="a" * 64)):
            with self.assertRaisesRegex(ValueError, "pin"):
                self.verify(pin)
        self.output(-1, b"changed\n")
        self.save()
        with self.assertRaisesRegex(ValueError, "pin"):
            self.verify(self.pin)
        result = self.cli("--preflight-receipts", "1000", self.pin)
        self.assertEqual(2, result.returncode)
        self.assertIn("pin", result.stderr)
        self.assertEqual(0, self.cli().returncode)
        for stamp in ("0", "1.0", "1001", "1002"):
            with self.subTest(stamp=stamp):
                result = self.cli("--preflight-receipts", stamp, self.save(frozen=stamp))
                self.assertEqual(2, result.returncode)
                self.assertIn("time", result.stderr)

    def test_receipt_count_shape_and_order_even_after_recomputing_the_pin(self):
        rows = list(map(line, self.rows))
        data = b"".join(rows)
        for raw in (data[:-1], data + rows[-1], data + b"\n", data.replace(rows[3], b""),
                    data.replace(rows[3], rows[4]), data.replace(b'{"argv"', b'{"exit": 0, "argv"', 1)):
            with self.subTest(size=len(raw)), self.assertRaises(ValueError):
                self.verify(self.save(raw))

    def test_each_command_requires_exact_arguments_success_and_monotonic_brackets(self):
        for i, row in enumerate(self.rows):
            for change in (dict(argv=row["argv"][:-1]), dict(argv=[*row["argv"][:2], "other", *row["argv"][3:]]),
                           dict(name="other"), dict(exit=False), dict(exit=1), dict(bytes=float(row["bytes"])),
                           dict(sha256="a" * 64), dict(extra=0), dict(begin=row["begin"] - 1),
                           dict(end=row["begin"]), dict(begin=float(row["begin"])), dict(end=True)):
                self.rows[i] = row | change
                with self.subTest(i=i, change=change), self.assertRaises(ValueError):
                    self.verify(self.save())
                self.rows[i] = row
        self.rows[-1]["end"] = self.opened
        with self.assertRaisesRegex(ValueError, "time"):
            self.verify(self.save())

    def test_limits_apply_even_if_the_reader_opened_later_than_all_six_commands(self):
        self.opened = 2**63
        with self.assertRaisesRegex(ValueError, "time"):
            self.verify(self.pin)
        self.opened -= 1
        self.rows[-1]["end"] = self.opened - 1
        self.verify(self.save())

    def test_exact_property_boot_and_sdk_even_with_matching_digests(self):
        for i, data in ((0, (SERIAL + "\n").encode()), (1, b"21111111-2222-4333-8444-555555555555\n"),
                        (2, b"36\n")):
            original = (self.folder / self.rows[i]["name"]).read_bytes()
            self.output(i, data)
            with self.subTest(i=i), self.assertRaisesRegex(ValueError, "identity"):
                self.verify(self.save())
            self.output(i, original)

    def test_explicit_expected_sdk_accepts_api_37_physical_device_and_rejects_mismatch(self):
        self.output(2, b"37\n")
        pin = self.save()
        result = self.cli("--preflight-receipts", "1000", pin, "--expected-sdk", "37")
        self.assertEqual(0, result.returncode, result.stderr)
        mismatch = self.cli("--preflight-receipts", "1000", pin, "--expected-sdk", "36")
        self.assertEqual(2, mismatch.returncode)
        self.assertIn("identity", mismatch.stderr)
        invalid = self.cli("--preflight-receipts", "1000", pin, "--expected-sdk", "0")
        self.assertEqual(2, invalid.returncode)
        self.assertIn("invalid expected SDK", invalid.stderr)

    def test_streams_must_be_original_nonempty_lf_text_with_empty_stderr(self):
        for data in (b"", b" \n", b"torn", b"x\r\n", b"x\x00\n", b"x\xff\n"):
            self.output(-2, data)
            with self.subTest(data=data), self.assertRaises(ValueError):
                self.verify(self.save())
        self.output(-2, b"sensor\nreading\n")
        self.assertEqual(self.pin, self.save())
        err = self.folder / "battery.err"
        err.write_bytes(b"warning")
        with self.assertRaisesRegex(ValueError, "stderr"):
            self.verify(self.pin)
        err.write_bytes(b"")
        other = self.folder / "extra"
        other.write_bytes(b"")
        with self.assertRaisesRegex(ValueError, "files"):
            self.verify(self.pin)
        other.rename(self.root / "empty")
        err.unlink()
        with self.assertRaises(ValueError):
            self.verify(self.pin)
        err.symlink_to(self.root / "empty")
        with self.assertRaisesRegex(ValueError, "original"):
            self.verify(self.pin)

    def test_receipts_must_match_the_boot_checked_across_all_launches(self):
        other_boot = "21111111-2222-4333-8444-555555555555"
        self.output(1, (other_boot + "\n").encode())
        first = self.root / "test-00001.before"
        replacement = first.read_text().replace(self.device.boot_id, other_boot)

        class ReplacedSnapshot(reader.ProcessArchive):
            def check_count(self, launches):
                super().check_count(launches)
                first.write_text(replacement)

        with self.assertRaisesRegex(ValueError, "preflight identity"):
            reader.check_recording(
                "test", 1, "60", SERIAL, self.root, self.capture.sampler, self.capture.frozen,
                processes=ReplacedSnapshot(DEVICE, self.root), preflight_receipts=("1000", self.save()),
            )

    def test_existing_process_abbreviations_still_check_launches(self):
        for flag in ("--p", "--pr", "--pro", "--proc", "--proce", "--proces", "--process", "--processe"):
            with self.subTest(flag=flag):
                result = self.cli(flag, DEVICE, self.root, processes=False)
                self.assertEqual(0, result.returncode, result.stderr)
                self.assertIn("scheduled telemetry", result.stdout)
                self.assertNotIn("preflight", result.stdout)

    def test_duplicate_receipt_options_fail_in_either_order(self):
        current = ("--preflight-receipts", "1000", self.pin)
        stale = ("--preflight-receipts", "1000", "a" * 64)
        short = ("--pre", "1000", self.pin)
        for options in (stale + current, current + stale, current + current, short + current):
            with self.subTest(options=options):
                result = self.cli(*options)
                self.assertEqual(2, result.returncode)
                self.assertEqual("", result.stdout)
                self.assertIn("--preflight-receipts may only be used once", result.stderr)
