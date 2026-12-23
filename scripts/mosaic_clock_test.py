# SPDX-License-Identifier: Apache-2.0
"""Independent clock controls for Android mosaic sessions. No device or APK required."""

from dataclasses import replace
from datetime import datetime, timezone
import hashlib
import json
from pathlib import Path
import shlex
import subprocess
import sys
import tempfile
import unittest

from check_mosaic_activities import check_activities, host_marker, records
from check_mosaic_processes import ProcessArchive, check_process
from check_mosaic_processes_test import DEVICE, SERIAL, STAMP, inputs, process_archive
from mosaic_clock import Sample, check_elapsed
from mosaic_schedule_capture_test import encode, timed_rows
from mosaic_snapshot_test import snapshot_text


SECOND = 1_000_000_000
MILLISECOND = 1_000_000
EPOCH = 1_700_000_000 * SECOND
REMOTE = "/data/local/tmp/parchment-clock-test"
BEGIN = -15_000_000
END = 1_100_000_000


def command(argv, stdout):
    return dict(argv=["adb", "-s", SERIAL, "shell", *argv], returncode=0, stdout=stdout, stderr="")


def stamp(ns):
    date = datetime.fromtimestamp(ns // SECOND, timezone.utc)
    return date.strftime("%m-%d %H:%M:%S.") + f"{ns // 1_000_000 % 1000:03d}"


def archive(folder, hz="60", *, monotonic_origin=40 * SECOND):
    paths = process_archive(folder, hz)
    plan, expected, starts, events = [path.read_text().splitlines(keepends=True) for path in paths]
    sampler = folder / "sampler"
    sampler.write_bytes(b"synthetic clock fixture")
    digest = hashlib.sha256(sampler.read_bytes()).hexdigest()
    commands = [command(["sha256sum", REMOTE], f"{digest}  {REMOTE}\n")]
    index = -1
    for number, event in enumerate(events):
        if "ParchmentCheck: begin-" in event:
            index += 1
            row = json.loads(expected[index])
            ns = 2 * index * SECOND
            start = monotonic_origin + ns + 100_000_000
            telemetry = iter(timed_rows(row, index, (9, 10, 20, 39, 40, 55), start=start)[4:])
            # Kernel birth precedes the app's reported start by one 100 Hz tick.
            stat = folder / (row["runId"] + ".stat")
            fields = stat.read_text().split()
            fields[21] = str(row["processStartElapsedMs"] // 10 - 1)
            stat.write_text(" ".join(fields) + "\n")
        delta = 500_000_000
        if "ParchmentCheck:" in event:
            label = event.split()[-1]
            delta = BEGIN if label.startswith("begin-") else END
            m, b, r = (origin + ns + delta for origin in (monotonic_origin, 60 * SECOND, EPOCH))
            pid = int(event.split()[3])
            out = f"{label} {pid} 100 {m} {b} {r} {r + 100} {b + 200} {m + 300}\n"
            commands.append(command([REMOTE, label], out))
        if "MosaicTelemetry:" in event:
            event = event.partition(": ")[0] + ": " + json.dumps(next(telemetry)) + "\n"
        events[number] = event.replace(STAMP, stamp(EPOCH + ns + delta) + " +0000", 1)
    return (plan, expected, starts, events), sampler, commands


def legacy_events(events):
    return [line.replace(" +0000 ", " ", 1) for line in events]


def shift(events, index, delta):
    changed = events.copy()
    start = next(i for i, event in enumerate(events) if f"begin-test-{index + 1:05d}-" in event)
    for number in range(start, len(events)):
        line = events[number]
        if "ParchmentCheck: end-" in line:
            break
        if "MosaicTelemetry:" in line:
            prefix, _, message = line.partition(": ")
            row = json.loads(message)
            if "markersNs" in row:
                row["markersNs"] = {key: value + delta for key, value in row["markersNs"].items()}
            else:
                row["vsyncNs"] += delta
                row["intendedVsyncNs"] += delta
            changed[number] = prefix + ": " + json.dumps(row) + "\n"
    return changed


def shift_drain(events, index, delta):
    # A retained frame can arrive well after the navigation end marker.
    changed = events.copy()
    begin = next(i for i, row in enumerate(events) if f"begin-test-{index + 1:05d}-" in row)
    last = next(i for i in range(begin, len(events)) if '"markersNs"' in events[i]) - 1
    prefix, _, message = events[last].partition(": ")
    row = json.loads(message)
    row["vsyncNs"] += delta
    row["intendedVsyncNs"] += delta
    changed[last] = prefix + ": " + json.dumps(row) + "\n"
    return changed


def shift_readings(commands, index, **deltas):
    labels = ("label", "pid", "ticks", "m0", "b0", "r0", "r1", "b1", "m1")
    original = commands[index]
    values = original["stdout"].removesuffix("\n").split(" ")
    for label, delta in deltas.items():
        position = labels.index(label)
        values[position] = str(int(values[position]) + delta)
    changed = commands.copy()
    changed[index] = original | {"stdout": " ".join(values) + "\n"}
    return changed


class UtcThreadtimeTest(unittest.TestCase):
    def test_documented_clock_check_uses_both_archives_and_the_same_session(self):
        guide = Path(__file__).resolve().parents[1] / "checks/mosaic-trial/README.md"
        text = guide.read_text(encoding="utf-8")
        heading = "## Check device clocks against shell markers"
        self.assertEqual(text.count(heading), 1)
        section = text.split(heading)[1].split("\n## ")[0]
        command, = section.split("```sh\n")[1:]
        args = shlex.split(command.split("\n```")[0].replace("\\\n", " "))
        self.assertEqual(args, [
            "python3", "-B", "scripts/check_mosaic_activities.py", "--serial", "$SERIAL",
            "--session", "$SESSION", "--squares", "1", "--hz", "both",
            "--processes", "$DEVICE_ID", "$DIR", "--clocks", "$SAMPLER", "$DIR/clocks.jsonl",
            "$DIR/plan.jsonl", "$DIR/expected.jsonl", "$DIR/starts.jsonl", "$DIR/events.log",
        ])

    def test_api_37_shell_markers_keep_the_exact_logcat_lines(self):
        begin = "begin-trial1-" + "a" * 32
        end = "end-trial1-" + "a" * 32
        lines = [
            f"12-23 04:20:39.627 +0000 shell  1234  1234 I ParchmentCheck: {begin}\n",
            f"12-23 04:20:39.663 +0000 shell  1235  1235 I ParchmentCheck: {end}\n",
        ]
        first, last = records(lines, utc=True)
        host_marker(first, begin)
        host_marker(last, end)
        self.assertEqual([first.raw, last.raw], lines)
        self.assertEqual((1234, 1235), (first.pid, last.pid))
        self.assertEqual(627000, first.time.microsecond)
        with self.assertRaisesRegex(ValueError, "line 1"):
            list(records(lines))


class MosaicClockTest(unittest.TestCase):
    def setUp(self):
        self.folder = Path(self.enterContext(tempfile.TemporaryDirectory()))
        self.sources, self.sampler, self.commands = archive(self.folder)
        self.events = self.sources[-1]
        self.processes = ProcessArchive(DEVICE, self.folder)

    def check(self, *, events=None, commands=None, legacy=False):
        options = dict(processes=self.processes)
        events = self.events if events is None else events
        if not legacy:
            options["clocks"] = self.sampler, iter(encode(self.commands if commands is None else commands))
        return check_activities("test", 1, "60", SERIAL, *self.sources[:3], events, **options)

    def test_unzoned_records_require_the_legacy_invocation_even_when_dates_match(self):
        unzoned = legacy_events(self.events)
        self.assertIsNone(self.check(events=unzoned, legacy=True))
        with self.assertRaisesRegex(ValueError, "line 1: .*UTC"):
            self.check(events=unzoned)
        with self.assertRaisesRegex(ValueError, "line 1: .*threadtime"):
            self.check(legacy=True)

    def test_utc_offset_must_match_android_threadtime_exactly(self):
        for zone in ("+0100", "-0700", "-0000", "UTC", "Z", "+00:00", "+000", "+００００", "+0000 +0000"):
            changed = [line.replace("+0000", zone, 1) for line in self.events]
            with self.subTest(zone=zone), self.assertRaisesRegex(ValueError, "line 1: .*UTC"):
                self.check(events=changed)

    def test_mixed_zone_fails_at_the_changed_marker_activity_process_or_app_record(self):
        for tag in ("begin-test-00002", "am_kill", "wm_create_activity", "am_proc_start", "am_proc_bound",
                    "MosaicRun:", "wm_on_create_called", "MosaicTrial:", "MosaicTelemetry:", '"event": "end"',
                    "wm_finish_activity", "wm_on_destroy_called", "end-test-00048"):
            index = next(i for i, line in enumerate(self.events) if tag in line)
            for zone in ("", " +0300"):
                changed = self.events.copy()
                changed[index] = changed[index].replace(" +0000", zone, 1)
                with self.subTest(tag=tag, zone=zone), self.assertRaisesRegex(ValueError, f"line {index+1}: .*UTC"):
                    self.check(events=changed)

    def test_utc_preserves_the_events_banner_and_unmodified_payload_records(self):
        banner = "--------- beginning of events\n"
        events = self.events[:1] + [banner] + self.events[1:]
        self.assertIsNone(self.check(events=events))
        parsed = list(records(events, utc=True))
        self.assertEqual(self.events, [event.raw for event in parsed])
        self.assertEqual(3, parsed[1].number)
        with self.assertRaisesRegex(ValueError, "line 1: "):
            self.check(events=["--------- beginning of main\n", *events])
        with self.assertRaisesRegex(ValueError, "line 3: "):
            self.check(events=events[:2] + [banner] + events[2:])

    def test_zoned_app_records_still_require_exact_tags_and_main_thread_identity(self):
        index = next(i for i, line in enumerate(self.events) if "MosaicTrial:" in line)
        for old, new in (("MosaicTrial:", "MosaicTrial :"), ("10209 ", "10210 "),
                         ("4100  4100", "4101  4100"), ("4100  4100", "4100  4101")):
            changed = self.events.copy()
            self.assertIn(old, changed[index])
            changed[index] = changed[index].replace(old, new, 1)
            with self.subTest(field=new), self.assertRaisesRegex(ValueError, f"line {index+1}: "):
                self.check(events=changed)

    def test_inside_interval_including_setup_and_drain_to_one_nanosecond(self):
        for i in (0, 1, 47):
            # Keep the post-destroy snapshot in the end sample's uptime bucket.
            after = self.folder / f"test-{i + 1:05d}.after"
            pid = json.loads(self.sources[1][i])["pid"]
            end_cs = 6110 + 200 * i
            end_epoch = EPOCH + 2 * SECOND * i + END
            after.write_text(snapshot_text(pid, end_cs, end_epoch, end_cs))
            for edge, shift_ns in (("begin", BEGIN + 300 - (100_000_000 - 1)),
                                   ("end", END - (100_000_000 + 45))):
                sign = 1 if edge == "begin" else -1
                for margin in (-1000, 0, 1):
                    move = shift if edge == "begin" else shift_drain
                    changed = move(self.events, i, shift_ns + sign * margin)
                    with self.subTest(index=i, edge=edge, margin=margin):
                        self.assertIsNone(self.check(events=legacy_events(changed), legacy=True))
                        if margin == 1:
                            self.assertIsNone(self.check(events=changed))
                        else:
                            with self.assertRaisesRegex(ValueError, f"^test-{i+1:05d}: .*monotonic"):
                                self.check(events=changed)

    def test_drain_cannot_follow_the_post_destroy_uptime_bucket(self):
        # Elapsed at the last frame is at least MONOTONIC + 20 s - 100 ns.
        # The post-destroy snapshot gives a strict upper bound at the next centisecond.
        last_frame = 100_000_045
        edge = SECOND + 10 * MILLISECOND + 100 - last_frame
        for index in (0, 1, 47):
            for margin in (-1, 0, 1):
                events = shift_drain(self.events, index, edge + margin)
                with self.subTest(index=index, margin=margin):
                    self.assertIsNone(self.check(events=legacy_events(events), legacy=True))
                    if margin < 0:
                        self.assertIsNone(self.check(events=events))
                    else:
                        with self.assertRaisesRegex(ValueError, f"^test-{index + 1:05d}: .*post-destroy"):
                            self.check(events=events)

    def test_wait_time_fits_uptime_milliseconds_between_the_inner_sampler_reads(self):
        # The span is just under 1115 ms but crosses exactly 1115 whole milliseconds.
        # Move m1 one millisecond later or m0 one nanosecond earlier to remove one.
        for i in (0, 1, 47):
            # Use the preceding bucket. Suspend may be 100 ns below 20 s.
            after = self.folder / f"test-{i + 1:05d}.after"
            pid = json.loads(self.sources[1][i])["pid"]
            end_cs = 6109 + 200 * i
            after.write_text(snapshot_text(pid, end_cs, EPOCH + 2 * SECOND * i + END, end_cs))
            original = self.sources[2][i]
            for command, deltas, limit in ((2 * i + 1, {}, 1115),
                                           (2 * i + 1, {"m1": MILLISECOND}, 1114),
                                           (2 * i + 2, {"m0": -1}, 1114)):
                commands = shift_readings(self.commands, command, **deltas)
                for value in (limit, limit + 1):
                    with self.subTest(index=i, deltas=deltas, wait=value):
                        self.sources[2][i] = original.replace("WaitTime: 104", f"WaitTime: {value}")
                        self.assertIsNone(self.check(events=legacy_events(self.events), legacy=True))
                        if value == limit:
                            self.assertIsNone(self.check(commands=commands))
                        else:
                            with self.assertRaisesRegex(ValueError, f"^test-{i + 1:05d}: .*WaitTime"):
                                self.check(commands=commands)
            self.sources[2][i] = original

    def test_an_oversized_reply_still_identifies_the_launch_and_wait_field(self):
        self.sources[2][0] = self.sources[2][0].replace("WaitTime: 104", "WaitTime: " + "9" * 5000)
        with self.assertRaisesRegex(ValueError, "^test-00001: .*WaitTime"):
            self.check()

    def test_wait_time_must_fit_before_the_first_post_destroy_uptime_bucket_expires(self):
        # The first snapshot bucket ends at 61.010 s. With exactly 20 s of
        # suspend the last possible uptime millisecond is 41009. One ns
        # less required suspend allows 41010. The sampler alone allows 41100.
        for i in (0, 1, 47):
            original = self.sources[2][i]
            self.sources[2][i] = original.replace("WaitTime: 104", "WaitTime: 1025")
            with self.subTest(index=i):
                earlier = shift_readings(self.commands, 2 * i + 1, m0=-5 * MILLISECOND)
                self.assertIsNone(self.check(commands=shift_readings(earlier, 2 * i + 1, m0=1)))
                with self.assertRaisesRegex(ValueError, f"^test-{i + 1:05d}: .*WaitTime.*post-destroy"):
                    self.check(commands=earlier)
            self.sources[2][i] = original

    def test_drain_must_fit_by_the_first_end_sampler_read_even_in_the_same_uptime_bucket(self):
        # Earliest dispatch at 135.100 seconds exactly. The later frame may lie
        # inside the drain. One nanosecond less in m0 rules the delay out.
        after = self.folder / "test-00048.after"
        pid = json.loads(self.sources[1][-1])["pid"]
        after.write_text(snapshot_text(pid, 15510, EPOCH + 94 * SECOND + END, 15510))
        events = shift(self.events, 47, END - 160 * MILLISECOND - 100_000_040)
        self.assertIsNone(self.check(events=events))
        with self.assertRaisesRegex(ValueError, "^test-00048: .*drain"):
            self.check(events=events, commands=shift_readings(self.commands, -1, m0=-1))

    def test_first_post_destroy_read_limits_the_last_marker_even_without_a_drain_frame(self):
        self.sources, _, self.commands = archive(self.folder, monotonic_origin=60 * SECOND)
        after = self.folder / "test-00001.after"
        after.write_text(snapshot_text(4100, 6100, EPOCH + SECOND, 6101))
        events = list(self.sources[-1])
        index = next(i for i, event in enumerate(events) if "MosaicTelemetry:" in event)
        row = json.loads(self.sources[1][0])
        # Handler posts using truncated uptime milliseconds. An end marker
        # just before 60.850 s allows dispatch at 61.009 s, inside the bucket.
        start = 61 * SECOND + 10 * MILLISECOND - 160 * MILLISECOND - 40
        body = timed_rows(row, 0, (9, 10, 20, 39), start=start)
        prefix = events[index].partition(": ")[0]
        events[index:index + 7] = [prefix + ": " + json.dumps(record) + "\n" for record in body[4:]]
        self.assertIsNone(self.check(events=shift(events, 0, -1)))
        with self.assertRaisesRegex(ValueError, "^test-00001: .*drain.*post-destroy"):
            self.check(events=events)

    def test_previous_suspend_bound_survives_a_slow_begin_read(self):
        # Delay the warm begin sampler's last monotonic read by 1 ms.
        delayed = shift_readings(self.commands, 3, m1=MILLISECOND)
        events = shift_drain(self.events, 1, SECOND + 10 * MILLISECOND + 100 - 100_000_045)
        self.assertIsNone(self.check(commands=delayed))
        with self.assertRaisesRegex(ValueError, "^test-00002: .*post-destroy"):
            self.check(events=events, commands=delayed)

    def test_suspend_at_the_end_sampler_need_not_apply_to_the_earlier_drain(self):
        delayed = shift_readings(self.commands, -1, b1=MILLISECOND)
        events = shift_drain(self.events, 47, SECOND + 10 * MILLISECOND + 99 - 100_000_045)
        self.assertIsNone(self.check(events=events, commands=delayed))

    def test_a_strictly_later_process_epoch_can_still_belong_to_the_preceding_launch(self):
        path = self.folder / "test-00023.before"
        before = path.read_text().splitlines()
        after = (self.folder / "test-00022.after").read_text().splitlines()
        before[7] = str(int(after[7]) + 1)
        path.write_text("\n".join(before) + "\n")
        self.assertIsNone(self.check(events=legacy_events(self.events), legacy=True))
        with self.assertRaisesRegex(ValueError, "^test-00023: .*previous"):
            self.check()

    def test_command_checks_each_rate_and_preserves_every_record(self):
        for hz in ("60", "120", "both"):
            with self.subTest(hz=hz), tempfile.TemporaryDirectory() as root:
                folder = Path(root)
                sources, sampler, commands = archive(folder, hz)
                self.assertEqual(96 if hz == "both" else 48, len(sources[0]))
                files = [folder / name for name in ("plan", "expected", "starts", "events")]
                for path, lines in zip(files, sources, strict=True):
                    path.write_text("".join(lines))
                clock_log = folder / "clocks"
                clock_log.write_text("\n".join(encode(commands)) + "\n")
                cli = [sys.executable, "-B", Path(__file__).with_name("check_mosaic_activities.py"),
                       "--serial", SERIAL, "--session", "test", "--squares", "1", "--hz", hz,
                       "--clocks", sampler, clock_log, *files]
                for valid in (False, True):
                    args = ["--processes", DEVICE, folder] if valid else []
                    before = {path: path.read_bytes() for path in folder.iterdir()}
                    result = subprocess.run(cli + args, capture_output=True, text=True)
                    self.assertEqual(0 if valid else 2, result.returncode, result.stderr)
                    self.assertNotIn("Traceback", result.stderr)
                    self.assertEqual(before, {path: path.read_bytes() for path in folder.iterdir()})
                    if valid:
                        self.assertIn("clock", result.stdout)
                    else:
                        self.assertIn("--processes", result.stderr)

    def test_mismatched_legacy_clocks_cannot_substitute_for_a_coherent_session(self):
        with tempfile.TemporaryDirectory() as root:
            paths = process_archive(Path(root))
            legacy = paths[-1].read_text().splitlines(keepends=True)
        self.assertIsNone(self.check(events=legacy, legacy=True))
        zoned = [line.replace(STAMP, STAMP + " +0000", 1) for line in legacy]
        with self.assertRaisesRegex(ValueError, "^test-00001: .*UTC date"):
            self.check(events=zoned)
        dated = [line.replace(STAMP, current[:len(STAMP)]) for line, current in zip(zoned, self.events, strict=True)]
        with self.assertRaisesRegex(ValueError, "^test-00001: .*monotonic"):
            self.check(events=dated)
        for tag, delta, reason in (("begin-test-00001", BEGIN - 1, "UTC"),
                                   ("end-test-00001", END + 1_000_000, "UTC"),
                                   ("wm_on_destroy_called", END - 1, "destroy")):
            events = self.events.copy()
            i = next(i for i, line in enumerate(events) if tag in line)
            events[i] = stamp(EPOCH + delta) + events[i][len(STAMP):]
            with self.subTest(tag=tag), self.assertRaisesRegex(ValueError, f"^test-00001: .*{reason}"):
                self.check(events=events)

    def test_install_and_each_marker_require_the_selected_command_and_exact_result(self):
        for i in range(3):
            row = self.commands[i]
            for key, value in (("returncode", False), ("returncode", 0.0), ("returncode", 1),
                               ("stderr", "\n"), ("stdout", row["stdout"].rstrip()),
                               ("stdout", row["stdout"].replace("\n", "\r\n")),
                               ("stdout", row["stdout"].replace("\n", " \n")),
                               ("stdout", row["stdout"] + " "), ("stderr", " "),
                               ("stdout", row["stdout"] * 2), ("stdout", None), ("extra", ""),
                               ("argv", row["argv"][:2] + [DEVICE, *row["argv"][3:]]),
                               ("argv", row["argv"][:4] + ["another", row["argv"][-1]]),
                               ("argv", row["argv"][:-1] + [row["argv"][-1] + "0"])):
                changed = self.commands.copy()
                changed[i] = row | {key: value}
                with self.subTest(row=i, field=key, value=value), self.assertRaises(ValueError):
                    self.check(commands=changed)
        for changed in (self.commands[1:], self.commands[:-1], self.commands + self.commands[-1:],
                        [self.commands[0], self.commands[2], self.commands[1], *self.commands[3:]]):
            with self.subTest(count=len(changed)), self.assertRaises(ValueError):
                self.check(commands=changed)
        self.sampler.write_bytes(b"wrong bytes")
        with self.assertRaisesRegex(ValueError, "sampler"):
            self.check()

    def test_clock_fields_are_strict_and_bound_to_the_exact_shell_marker(self):
        for index in (1, 2):
            row = self.commands[index]
            parts = row["stdout"].split()
            for i, original in enumerate(parts):
                invalid = (original + "-",) if i == 0 else ("0", "+1", "01", "９", "-1", str(2**63))
                for replacement in invalid + (str(int(original) + 1) if i in (1, 2) else "",):
                    fields = parts.copy()
                    fields[i] = replacement
                    changed = self.commands.copy()
                    changed[index] = row | dict(stdout=" ".join(fields) + "\n")
                    with self.subTest(index=index, field=i, value=replacement), self.assertRaises(ValueError):
                        self.check(commands=changed)
            for i in (3, 4, 5):
                fields = parts.copy()
                fields[11 - i] = str(int(parts[i]) - 1)
                changed = self.commands.copy()
                changed[index] = row | dict(stdout=" ".join(fields) + "\n")
                with self.subTest(index=index, field=i), self.assertRaises(ValueError):
                    self.check(commands=changed)
        for first, last in ((1, 3), (2, 4)):
            for fields in ((3, 8), (4, 7), (5, 6), (2,)):
                changed = self.commands.copy()
                parts = changed[last]["stdout"].split()
                for i in fields:
                    parts[i] = "99" if i == 2 else changed[first]["stdout"].split()[i]
                changed[last] = changed[last] | dict(stdout=" ".join(parts) + "\n")
                with self.subTest(row=last, fields=fields), self.assertRaises(ValueError):
                    self.check(commands=changed)

    def test_process_bounds_use_elapsed_time_and_birth_ticks_only_for_fresh_launches(self):
        for suffix, old, new in (("before", "59.98 ", "59.99 "), ("after", "61.00 ", "61.11 "),
                                 ("stat", " 5999 ", " 5997 "), ("stat", " 5999 ", " 6001 ")):
            path = self.folder / ("test-00001." + suffix)
            original = path.read_text()
            self.assertIn(old, original)
            path.write_text(original.replace(old, new))
            with self.subTest(field=suffix, value=new), self.assertRaisesRegex(ValueError, "^test-00001: "):
                self.check()
            path.write_text(original)

    def test_unrelated_activity_after_the_snapshot_does_not_redefine_trial_destroy(self):
        extra = (f"{stamp(EPOCH + END - 1)} +0000 10177 1260 1260 I wm_on_destroy_called: "
                 "[27919000,com.android.launcher.Home,performDestroy,5]\n")
        at = next(i for i, line in enumerate(self.events) if "end-test-00001" in line)
        events = self.events[:at] + [extra] + self.events[at:]
        self.assertIsNone(self.check(events=legacy_events(events), legacy=True))
        self.assertIsNone(self.check(events=events))
        events[at] = extra.replace(" +0000", "")
        with self.assertRaisesRegex(ValueError, f"line {at+1}: .*UTC"):
            self.check(events=events)

    def test_local_time_and_ambiguous_date_boundaries_require_a_new_capture(self):
        for shifted in (self.events[0][:6] + "17", self.events[0][:6] + "23"):
            events = [shifted + line[8:] for line in self.events]
            with self.subTest(hour=shifted), self.assertRaisesRegex(ValueError, "UTC"):
                self.check(events=events)
        # A leap forward by an entire calendar year preserves every yearless log stamp.
        year = 366 * 86400 * SECOND
        for path in self.folder.iterdir():
            if path.suffix in (".before", ".after") and path.stem != "test-00001":
                lines = path.read_text().splitlines()
                lines[7] = str(int(lines[7]) + year)
                path.write_text("\n".join(lines) + "\n")
        commands = [row.copy() for row in self.commands]
        for row in commands[3:]:
            fields = row["stdout"].split()
            for field in (5, 6):
                fields[field] = str(int(fields[field]) + year)
            row["stdout"] = " ".join(fields) + "\n"
        with self.subTest(edge="between"), self.assertRaisesRegex(ValueError, "^test-00002: .*UTC"):
            self.check(commands=commands)
        # The last sample of the first slot can also straddle the two candidate dates.
        fields = commands[2]["stdout"].split()
        fields[6] = str(int(fields[6]) + year)
        commands[2]["stdout"] = " ".join(fields) + "\n"
        with self.subTest(edge="during"), self.assertRaisesRegex(ValueError, "^test-00001: .*UTC"):
            self.check(commands=commands)

    def test_boottime_cannot_regress_inside_a_centisecond_rounding_bucket(self):
        # Slot 2 reuses the first process. Make the post-launch samples tie the end reading.
        commands = [row.copy() for row in self.commands]
        for index, delta in ((3, 2), (4, 1)):
            fields = commands[index]["stdout"].split()
            fields[4] = fields[7] = str(63 * SECOND + delta)
            commands[index]["stdout"] = " ".join(fields) + "\n"
        with self.assertRaisesRegex(ValueError, "^test-00002: .*elapsed"):
            self.check(commands=commands)

    def check_last_read(self, index, limit_ns, reason):
        # The first sample establishes at least 20 seconds less 100 ns of suspend.
        minimum_suspend = 20 * SECOND - 100
        current = int(self.commands[index]["stdout"].split()[-1])
        delay = limit_ns - minimum_suspend - current
        self.assertGreater(delay, 0)
        self.assertIsNone(self.check(commands=shift_readings(self.commands, index, m1=delay - 1)))
        for extra in (0, 1):
            with self.subTest(extra=extra), self.assertRaisesRegex(ValueError, reason):
                self.check(commands=shift_readings(self.commands, index, m1=delay + extra))

    def test_end_sample_must_finish_before_the_next_uptime_bucket_expires(self):
        self.check_last_read(2, 61_980 * MILLISECOND, "^test-00002: .*previous")

    def test_begin_sample_must_finish_before_the_kernel_birth_tick_expires(self):
        self.check_last_read(5, 64 * SECOND, "^test-00003: .*kernel birth")

    def test_begin_sample_must_finish_before_the_reported_start_millisecond_expires(self):
        stat = self.folder / "test-00048.stat"
        fields = stat.read_text().split()
        self.assertEqual("15399", fields[21])
        fields[21] = "15400"
        stat.write_text(" ".join(fields) + "\n")
        self.check_last_read(95, 154_001 * MILLISECOND, "^test-00048: .*reported start")

    def test_fresh_start_cannot_follow_the_end_sample_in_the_same_uptime_bucket(self):
        after = self.folder / "test-00048.after"
        raw = after.read_bytes()
        self.assertEqual(2, raw.count(b"155.00 "))
        after.write_bytes(raw.replace(b"155.00 ", b"155.10 "))
        expected = self.sources[1][-1]
        original = '"processStartElapsedMs": 154000'
        for start in (155100, 155101, 155109):
            replacement = f'"processStartElapsedMs": {start}'
            self.sources[1][-1] = expected.replace(original, replacement)
            events = [line.replace(original, replacement) for line in self.events]
            with self.subTest(start=start):
                self.assertIsNone(self.check(events=legacy_events(events), legacy=True))
                if start == 155100:
                    # Tying the end reading passes the start bound but leaves no time for the app.
                    with self.assertRaisesRegex(ValueError, "^test-00048: .*process.*drain"):
                        self.check(events=events)
                else:
                    with self.assertRaisesRegex(ValueError, "^test-00048: .*start"):
                        self.check(events=events)

    def test_end_monotonic_cannot_exceed_the_following_boottime_read(self):
        delta = 500 * SECOND - (40 * SECOND + 94 * SECOND + END)
        commands = shift_readings(self.commands, -1, m0=delta, m1=delta)
        with self.assertRaisesRegex(ValueError, "^test-00048: .*suspend"):
            self.check(commands=commands)

    def test_first_sample_allows_zero_suspend_but_not_negative_suspend(self):
        sources, _, commands = archive(self.folder, monotonic_origin=60 * SECOND)
        self.assertIsNone(self.check(events=sources[-1], commands=commands))
        changed = shift_readings(commands, 1, m0=1)
        with self.assertRaisesRegex(ValueError, "^test-00001: .*suspend"):
            self.check(events=sources[-1], commands=changed)

    def test_suspend_lower_bound_allows_sequential_reads_and_exact_ties(self):
        # The fixture reads m1 100 ns after b1, so the next m0 can be 100 ns later.
        for delta in (100, 101, MILLISECOND):
            commands = shift_readings(self.commands, 2, m0=delta, m1=delta)
            with self.subTest(delta=delta):
                if delta == 100:
                    self.assertIsNone(self.check(commands=commands))
                else:
                    with self.assertRaisesRegex(ValueError, "^test-00001: .*suspend"):
                        self.check(commands=commands)

    def test_delayed_last_read_cannot_erase_an_earlier_suspend_lower_bound(self):
        delayed = shift_readings(self.commands, 2, m1=MILLISECOND)
        self.assertIsNone(self.check(commands=delayed))
        changed = shift_readings(delayed, 3, m0=101, m1=101)
        with self.assertRaisesRegex(ValueError, "^test-00002: .*suspend"):
            self.check(commands=changed)

    def test_last_uptime_before_either_sampler_limits_its_first_monotonic_read(self):
        # Each next sampler allows at most 20 s of accumulated suspend. The last
        # uptime before each m0 establishes at least 59.98 s and 61.01 s elapsed.
        after = self.folder / "test-00001.after"
        after.write_text(snapshot_text(4100, 6100, EPOCH + SECOND, 6101))
        for index, delta in ((1, -5 * MILLISECOND), (2, -90 * MILLISECOND)):
            for margin in (-1, 0, 1):
                changed = shift_readings(self.commands, index, m0=delta + margin)
                with self.subTest(index=index, margin=margin):
                    if margin < 0:
                        with self.assertRaisesRegex(ValueError, f"^test-{index:05d}: .*suspend"):
                            self.check(commands=changed)
                    else:
                        self.assertIsNone(self.check(commands=changed))

    def test_suspend_required_by_the_before_snapshot_also_limits_the_drain(self):
        # The before snapshot and m0 require 20 s even though b1 - m1 is 100 ns less.
        changed = shift_readings(self.commands, 1, m0=-5 * MILLISECOND)
        events = shift_drain(self.events, 0, SECOND + 10 * MILLISECOND - 100_000_045)
        self.assertIsNone(self.check(events=shift_drain(events, 0, -1), commands=changed))
        with self.assertRaisesRegex(ValueError, "^test-00001: .*post-destroy"):
            self.check(events=events, commands=changed)

    def test_process_start_and_birth_can_tighten_the_after_snapshot_in_the_same_centisecond(self):
        # Isolate the sampler calculation. A process starting in this bucket
        # cannot also complete the app's delay before the snapshot.
        begin, end = (Sample(*map(int, row["stdout"].split()[2:])) for row in self.commands[1:3])
        process = check_process(None, **inputs(0, 4100, None, 0))
        for rate, ticks, floor in ((100, 5999, 61_001_000_000), (1500, 91502, 61_001_333_334)):
            with self.subTest(rate=rate):
                current = replace(process, start_ms=61001, identity=replace(process.identity, ticks=ticks))
                first = replace(begin, ticks_per_second=rate)
                last = replace(end, ticks_per_second=rate)
                self.assertEqual(floor, check_elapsed(first, last, current, True, first.minimum_suspend_ns(0)))

    def test_process_must_allow_the_delay_even_when_the_end_marker_is_early(self):
        original = '"processStartElapsedMs": 60000'
        expected = self.sources[1][:2]
        for start, allowed in ((60850, True), (60851, False), (61009, False)):
            later = f'"processStartElapsedMs": {start}'
            self.sources[1][:2] = [row.replace(original, later) for row in expected]
            events = [line.replace(original, later) for line in self.events]
            with self.subTest(start=start):
                self.assertIsNone(self.check(events=legacy_events(events), legacy=True))
                if allowed:
                    self.assertIsNone(self.check(events=events))
                    # Fixing the suspend offset at exactly 20 s rules out the
                    # last fractional millisecond available in this bucket.
                    fixed = shift_readings(self.commands, 1, m0=-5 * MILLISECOND)
                    with self.assertRaisesRegex(ValueError, "^test-00001: .*process.*drain"):
                        self.check(events=events, commands=fixed)
                else:
                    # Allow up to 20.002 s of suspend. At 60.851 s even a
                    # 159 ms and 1 ns delay exceeds the elapsed bucket.
                    wider = shift_readings(self.commands, 2, m0=-2 * MILLISECOND)
                    with self.assertRaisesRegex(ValueError, "^test-00001: .*process.*drain"):
                        self.check(events=events, commands=wider)

    def test_suspend_needed_to_fit_the_process_delay_cannot_disappear_at_the_next_launch(self):
        old = '"processStartElapsedMs": 60000'
        new = '"processStartElapsedMs": 60850'
        self.sources[1][:2] = [row.replace(old, new) for row in self.sources[1][:2]]
        events = [line.replace(old, new) for line in self.events]
        # 41.010 s allows a post at 40.850 s. One ns earlier, a post by
        # 40.849999999 s requires more than the 20 s the next sampler allows.
        tied = shift_readings(self.commands, 2, m0=-90 * MILLISECOND)
        self.assertIsNone(self.check(events=events, commands=tied))
        with self.assertRaisesRegex(ValueError, "^test-00002: .*suspend"):
            self.check(events=events, commands=shift_readings(tied, 2, m0=-1))

    def test_suspend_needed_by_the_post_also_limits_the_snapshot(self):
        old = '"processStartElapsedMs": 154000'
        new = '"processStartElapsedMs": 154850'
        self.sources[1][-1] = self.sources[1][-1].replace(old, new)
        events = [line.replace(old, new) for line in self.events]
        # The begin requires 20 s of suspend. Posting by 134.849999999 s
        # needs one ns more. The last retained frame must still fit before
        # 155.010 s elapsed, so its uptime must be below 135.009999999 s.
        commands = shift_readings(self.commands, -2, m0=-5 * MILLISECOND)
        commands = shift_readings(commands, -1, b0=1)
        edge = SECOND + 10 * MILLISECOND - 1 - 100_000_045
        self.assertIsNone(self.check(events=shift_drain(events, 47, edge - 1), commands=commands))
        with self.assertRaisesRegex(ValueError, "^test-00048: .*post-destroy"):
            self.check(events=shift_drain(events, 47, edge), commands=commands)

    def test_end_sampler_bounds_process_delay_with_a_fractional_suspend_offset(self):
        # At most 20 s of suspend implies the process could only post at
        # 134.941 s or later. One extra ns permits posting at 134.940999999 s.
        after = self.folder / "test-00048.after"
        pid = json.loads(self.sources[1][-1])["pid"]
        after.write_text(snapshot_text(pid, 15510, EPOCH + 94 * SECOND + END, 15510))
        old = '"processStartElapsedMs": 154000'
        new = '"processStartElapsedMs": 154941'
        self.sources[1][-1] = self.sources[1][-1].replace(old, new)
        events = [line.replace(old, new) for line in self.events]
        with self.assertRaisesRegex(ValueError, "^test-00048: .*process.*drain"):
            self.check(events=events)
        self.assertIsNone(self.check(events=events, commands=shift_readings(self.commands, -1, b0=1)))

    def test_suspend_can_increase_between_boottime_reads_but_cannot_disappear(self):
        increased = shift_readings(self.commands, 2, b1=MILLISECOND)
        with self.assertRaisesRegex(ValueError, "^test-00002: .*suspend"):
            self.check(commands=increased)
        sustained = shift_readings(self.commands, -1, b1=MILLISECOND)
        self.assertIsNone(self.check(commands=sustained))

    def test_first_trial_event_must_follow_begin_even_with_unrelated_earlier_callbacks(self):
        delay = 2 * MILLISECOND
        for slot, tag in ((1, "wm_create_activity"), (2, "wm_create_activity"), (3, "am_kill")):
            label = f"begin-test-{slot:05d}-"
            index = next(i for i, line in enumerate(self.events) if label in line) + 1
            self.assertIn(tag, self.events[index])
            commands = shift_readings(self.commands, 2 * slot - 1, r1=delay, b1=delay, m1=delay)
            begin = EPOCH + (slot - 1) * 2 * SECOND + BEGIN
            extra = (f"{stamp(begin)} +0000 10177 1260 1260 I wm_on_create_called: "
                     "[27919000,com.android.launcher.Home,performCreate,5]\n")
            for delta in (delay, delay - MILLISECOND):
                events = self.events.copy()
                events[index] = stamp(begin + delta) + events[index][len(STAMP):]
                events.insert(index, extra)
                with self.subTest(slot=slot, tag=tag, delta=delta):
                    self.assertIsNone(self.check(events=legacy_events(events), legacy=True))
                    if delta == delay:
                        self.assertIsNone(self.check(events=events, commands=commands))
                    else:
                        with self.assertRaisesRegex(ValueError, f"^test-{slot:05d}: .*{tag}"):
                            self.check(events=events, commands=commands)
