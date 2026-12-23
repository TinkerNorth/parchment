# SPDX-License-Identifier: Apache-2.0
"""Process continuity in an API 35 mosaic session."""

from dataclasses import FrozenInstanceError, replace
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

from check_mosaic_activities_test import PACKAGE, SERIAL, STAMP, activity_inputs
from check_mosaic_launches import Launch
from check_mosaic_processes import check_process
from mosaic_process_test import identity_inputs
from mosaic_snapshot import snapshot
from mosaic_snapshot_test import snapshot_text


DEVICE = "UNIT012345"


def inputs(index, pid, prior, birth):
    cs = 6000 + index * 200
    epoch = 1700000000000000000 + index * 2000000000
    fresh = index == birth
    dump, stat = identity_inputs(10209, pid, f"{pid:x}", 51 + 2 * birth, 5980 + 200 * birth)
    return dict(
        slot={"forceStop": fresh},
        actual=Launch(f"test-{index + 1:05d}", "items", "telemetry", pid, 60000 + birth * 2000, 10209),
        server=587, killed_pid=prior if fresh else None, device_id=DEVICE,
        before=snapshot_text(prior, cs - 3, epoch - 30000000, cs - 2),
        after=snapshot_text(pid, cs + 100, epoch + 1000000000, cs + 100),
        dump=dump, stat=stat,
    )


class MosaicProcessesTest(unittest.TestCase):
    def setUp(self):
        self.first = inputs(0, 4100, None, 0)
        self.primer = check_process(None, **self.first)
        self.warm = inputs(1, 4100, 4100, 0)
        self.reused = check_process(self.primer, **self.warm)
        self.fresh = inputs(2, 4100, 4100, 2)

    def reject(self, prior, data, **change):
        with self.subTest(run=data["actual"].run_id, fields=tuple(change)), self.assertRaises(ValueError):
            check_process(prior, **(data | change))

    def test_pid_reuse_and_gaps_between_new_processes_need_distinct_births(self):
        later = check_process(self.reused, **self.fresh)
        with self.assertRaises(FrozenInstanceError):
            later.start_ms = 1
        for sequence, ticks in ((51, 6380), (50, 6380), (55, 5980), (55, 5979)):
            dump, stat = identity_inputs(10209, 4100, "1004", sequence, ticks)
            self.reject(self.reused, self.fresh, dump=dump, stat=stat)
        self.reject(self.reused, self.fresh, killed_pid=None)
        self.reject(self.reused, self.fresh, killed_pid=4290)
        self.reject(self.reused, inputs(2, 4100, None, 2))
        self.reject(self.reused, inputs(2, 4100, 4290, 2))

    def test_first_force_stop_kills_only_an_observed_process(self):
        self.reject(None, self.first, killed_pid=4201)
        existing = inputs(0, 4100, 4201, 0)
        self.assertEqual(replace(self.primer, before=snapshot(existing["before"])), check_process(None, **existing))
        self.reject(None, existing, killed_pid=None)

    def test_warm_reuse_checks_identity_independently_of_process_number(self):
        self.reject(None, self.warm)
        self.reject(self.primer, self.warm, killed_pid=4100)
        self.reject(self.primer, inputs(1, 4290, 4100, 0))
        self.reject(self.primer, self.warm, actual=replace(self.warm["actual"], process_start_ms=60001))
        for handle, sequence, ticks in (("1005", 51, 5980), ("1004", 52, 5980), ("1004", 51, 5981)):
            dump, stat = identity_inputs(10209, 4100, handle, sequence, ticks)
            self.reject(self.primer, self.warm, dump=dump, stat=stat)

    def test_start_bracket_uses_inner_samples_and_centisecond_rounding(self):
        for ms in (59980, 61009):
            check_process(None, **(self.first | dict(actual=replace(self.first["actual"], process_start_ms=ms))))
        for ms in (59979, 61010):
            self.reject(None, self.first, actual=replace(self.first["actual"], process_start_ms=ms))

    def test_device_boot_server_and_app_identity_must_span_the_entire_session(self):
        self.reject(None, self.first, device_id=SERIAL)
        self.reject(None, self.first, server=588)
        self.reject(None, self.first, actual=replace(self.first["actual"], uid=10210))
        self.reject(None, self.first, after=self.first["after"].replace("4100", "4101"))
        for old, new in ((DEVICE, DEVICE + "Z"), ("11111111-", "21111111-"), ("\n4\n", "\n5\n"),
                         ("uid:10209", "uid:10210"), ("\n587\n", "\n588\n")):
            before = self.warm["before"].replace(old, new)
            after = self.warm["after"].replace(old, new)
            self.reject(self.primer, self.warm, before=before)
            self.reject(self.primer, self.warm, after=after)
            self.reject(self.primer, self.warm, before=before, after=after)

    def test_coarse_samples_can_tie_but_wall_times_must_advance(self):
        epoch = self.primer.after.epoch_ns
        for cs, ns in ((6099, epoch + 1), (6100, epoch), (6100, epoch - 1), (6100, epoch + 2000000000)):
            self.reject(self.primer, self.warm, before=snapshot_text(4100, cs, ns, 6198))
        self.reject(self.primer, self.warm, after=snapshot_text(4100, 6197, epoch + 2000000000, 6300))
        data = self.warm | dict(before=snapshot_text(4100, 6100, epoch + 1, 6198))
        self.assertEqual(replace(self.reused, before=snapshot(data["before"])), check_process(self.primer, **data))


def process_archive(folder, hz="60"):
    plan, expected, starts, events = activity_inputs(hz=hz)
    result = []
    prior = None
    number = 0
    for event in events:
        if " I wm_create_activity:" in event:
            slot = json.loads(plan[number])
            pid = json.loads(expected[number])["pid"]
            if slot["forceStop"]:
                birth = number
                if prior is not None:
                    result.append(f"{STAMP}  1000   587  1929 I am_kill : "
                                  f"[0,{prior},{PACKAGE},900,stop {PACKAGE} due to from pid 7033,143812]\n")
            data = inputs(number, pid, prior, birth)
            for suffix in ("before", "after", "identity", "stat"):
                raw = data["dump" if suffix == "identity" else suffix]
                (folder / f"{slot['id']}.{suffix}").write_bytes(raw.encode())
            number += 1
            prior = pid
        result.append(event)
    paths = [folder / name for name in ("plan", "expected", "starts", "events")]
    for path, lines in zip(paths, (plan, expected, starts, result), strict=True):
        path.write_bytes("".join(lines).encode())
    return paths


class MosaicProcessCommandTest(unittest.TestCase):
    def test_only_the_complete_plan_with_the_actual_force_stop_victim_passes(self):
        with tempfile.TemporaryDirectory() as root:
            folder = Path(root)
            paths = process_archive(folder)
            command = [sys.executable, "-B", Path(__file__).with_name("check_mosaic_activities.py"),
                       "--serial", SERIAL, "--session", "test", "--squares", "1", "--hz", "60",
                       "--processes", DEVICE, folder, *paths]

            def check(valid):
                result = subprocess.run(command, capture_output=True, text=True)
                self.assertEqual(0 if valid else 2, result.returncode, result.stderr)
                self.assertNotIn("Traceback", result.stderr)
                if valid:
                    self.assertIn("process", result.stdout)
                else:
                    self.assertEqual("", result.stdout)

            check(True)
            events = paths[-1].read_bytes()
            paths[-1].write_bytes(events.replace(b"am_kill : [0,4100,", b"am_kill : [0,4901,", 1))
            self.assertNotEqual(events, paths[-1].read_bytes())
            check(False)
            paths[-1].write_bytes(events)
            for suffix in ("before", "after", "identity", "stat"):
                with self.subTest(suffix=suffix):
                    last = folder / f"test-00048.{suffix}"
                    extra = folder / f"other.{suffix}"
                    data = last.read_bytes()
                    last.unlink()
                    check(False)
                    backing = folder / "backing"
                    backing.write_bytes(data)
                    last.symlink_to(backing)
                    check(False)
                    last.unlink()
                    last.write_bytes(data)
                    extra.write_bytes(data)
                    check(False)
                    extra.unlink()
            check(True)


if __name__ == "__main__":
    unittest.main()
