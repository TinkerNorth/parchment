# SPDX-License-Identifier: Apache-2.0
"""Controls for the two device snapshots around an API 35 mosaic launch."""

from dataclasses import FrozenInstanceError
import unittest

from mosaic_snapshot import Device, Snapshot, snapshot


def snapshot_text(pid, first_cs, epoch_ns, last_cs):
    def uptime(cs):
        return f"{cs // 100}.{cs % 100:02d} 152.32"

    app = "absent" if pid is None else str(pid)
    return (
        "UNIT012345\n11111111-2222-4333-8444-555555555555\n4\n"
        "package:mobi.parchment.measurement.mosaic uid:10209\n"
        f"{app}\n587\n{uptime(first_cs)}\n{epoch_ns}\n{uptime(last_cs)}\n"
    )


class MosaicSnapshotTest(unittest.TestCase):
    def setUp(self):
        self.raw = snapshot_text(4096, 29, 1700000000000000001, 30)

    def test_device_and_clock_readings_preserve_the_exact_recorded_units(self):
        result = snapshot(self.raw)
        device = Device("UNIT012345", "11111111-2222-4333-8444-555555555555", 4, 10209, 587)
        self.assertEqual(Snapshot(device, 4096, 29, 1700000000000000001, 30), result)
        with self.assertRaises(FrozenInstanceError):
            result.pid = None
        with self.assertRaises(FrozenInstanceError):
            result.device.uid = 10000

    def test_absent_process_and_equal_centiseconds_are_valid(self):
        result = snapshot(snapshot_text(None, 101, 1, 101))
        self.assertIsNone(result.pid)
        self.assertEqual((101, 101), (result.first_cs, result.last_cs))

    def test_application_uid_process_and_boot_count_boundaries(self):
        for uid, pid, count in ((10000, 1, 0), (19999, 2**31 - 1, 2**31 - 1)):
            raw = snapshot_text(pid, 0, 2**63 - 1, 1)
            result = snapshot(raw.replace("uid:10209", f"uid:{uid}").replace("\n4\n", f"\n{count}\n"))
            self.assertEqual((uid, pid, count), (result.device.uid, result.pid, result.device.boot_count))

    def test_exactly_nine_ordered_lf_terminated_lines_are_required(self):
        raw = self.raw
        rows = raw.splitlines(keepends=True)
        for i, row in enumerate(rows):
            for replacement in ([], [row, row], [row.rstrip() + " \n"]):
                with self.subTest(line=i+1, replacement=replacement), self.assertRaises(ValueError):
                    snapshot("".join(rows[:i] + replacement + rows[i+1:]))
        for bad in (None, raw.encode(), raw[:-1], raw + "\n", raw.replace("\n", "\r\n"),
                    "".join(rows[:6] + rows[7:8] + rows[6:7] + rows[8:])):
            with self.assertRaises(ValueError):
                snapshot(bad)

    def test_device_and_process_fields_reject_ambiguous_or_out_of_range_values(self):
        for old, values in (
            ("UNIT012345", ("", "a b", "x/y", "Ｆoo", "-s")),
            ("11111111-2222-4333-8444-555555555555", (
                "11111111-2222-4333-8444-55555555555", "11111111-2222-4333-8444-55555555555F",
                "11111111-2222-1333-8444-555555555555", "11111111-2222-4333-0444-555555555555",
            )),
            ("\n4\n", ("\n-1\n", "\n04\n", "\n2147483648\n")),
            ("measurement.mosaic", ("measurementXmosaic", "measurement.mosaic.dev")),
            ("uid:10209", ("uid:9999", "uid:20000", "uid:010209", "uid:１２３４５")),
            ("4096", ("0", "01", "-1", "587", "2147483648", "4096 4097", "unknown")),
            ("587", ("0", "01", "-1", "4096", "2147483648", "absent")),
        ):
            for value in values:
                with self.subTest(field=old, value=value), self.assertRaises(ValueError):
                    snapshot(self.raw.replace(old, value))

    def test_sample_order_and_clock_formats_are_strict(self):
        for old, values in (
            ("0.29", ("0.31", "00.29", "0.2", "0.290", ".29", "0e-2", "-0.01", "0.２９")),
            ("152.32", ("", "not-a-time", "-1.23", "152.3", "152.32 3.20")),
            ("1700000000000000001", ("0", "01", "-1", "1.0", "１２３", str(2**63))),
        ):
            for value in values:
                with self.subTest(field=old, value=value), self.assertRaises(ValueError):
                    snapshot(self.raw.replace(old, value))
