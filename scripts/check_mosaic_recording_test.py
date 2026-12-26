# SPDX-License-Identifier: Apache-2.0
"""Replay synthetic UTC streams and reader journals entirely offline."""

import hashlib
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

from check_mosaic_activities import check_activities
from check_mosaic_processes import ProcessArchive
from check_mosaic_processes_test import DEVICE, SERIAL
from mosaic_clock_test import archive, shift_readings
from mosaic_start import PACKAGE

import check_mosaic_recording as reader


MAIN = b"--------- beginning of main\n"
EVENTS = b"--------- beginning of events\n"
ARGV = [
    "adb", "-s", SERIAL, "logcat", "-b", "main", "-b", "events", "-T", "1",
    "-v", "threadtime", "-v", "uid", "-v", "UTC", "ParchmentCheck:I", "MosaicRun:I",
    "MosaicTrial:I", "MosaicPixels:I", "MosaicTelemetry:I", "MosaicTrialError:E",
    "AndroidRuntime:E", "am_proc_start:I", "am_proc_bound:I", "am_proc_died:I", "am_kill:I",
    "wm_create_activity:I", "wm_finish_activity:I", "wm_on_create_called:I",
    "wm_on_destroy_called:I", "*:S",
]


def digest(data):
    return hashlib.sha256(data).hexdigest()


def encoded(row):
    return json.dumps(row, sort_keys=True).encode()


def line(row):
    return encoded(row) + b"\n"


def unrelated(stamp):
    return stamp + b" 1000 587 601 I am_proc_bound: [0,8787,com.example.other]\n"


class Fixture:
    def __init__(self, folder, hz="60", events_first=False):
        self.folder = folder
        self.hz = hz
        sources, self.sampler, commands = archive(folder, hz)
        plan, expected, starts, events = sources
        self.slots = list(map(json.loads, plan))
        self.starts = list(map(json.loads, starts))
        self.clocks = commands
        self.nonces = [start["nonce"] for start in self.starts]
        self.rows = [event.encode() for event in events]
        self.rows.insert(1, EVENTS)
        self.rows.insert(0, MAIN)
        if events_first:
            self.rows.pop(2)
            self.rows[:0] = [EVENTS, unrelated(self.rows[1][:24])]
        self.stop = dict(exit=-15, reason="collector termination", dispatches=len(plan), stderrBytes=0)
        self.files = {
            "plan.jsonl": "".join(plan).encode(),
            "expected.jsonl": "".join(expected).encode(),
            "nonces.json": encoded(self.nonces),
            "reader.json": encoded(ARGV),
            "reader.stderr": b"",
            "stop.json": encoded(self.stop),
        }
        self.frozen = digest(encoded({
            name: digest(self.files[name]) for name in ("plan.jsonl", "nonces.json", "reader.json")
        }))
        self.gap = next(i for i, slot in enumerate(self.slots) if not slot["forceStop"])
        self.gap_index = self.find("begin-" + self.slots[self.gap]["id"])
        self.update()

    def find(self, label):
        return next(i for i, row in enumerate(self.rows) if label.encode() in row)

    def update(self):
        self.files["clocks.jsonl"] = b"".join(map(line, self.clocks))
        self.files["starts.jsonl"] = b"".join(map(line, self.starts))
        self.files["raw.log"] = b"".join(self.rows)
        first = self.find("begin-test-00001")
        stop = self.find("end-" + self.slots[-1]["id"]) + 1
        self.files["events.log"] = b"".join(self.rows[first:stop])
        self.files["bounds.json"] = encoded([first, stop])
        self.journal = []
        self.add("open", frozen=self.frozen, argv=ARGV)
        for i, start in enumerate(self.starts):
            self.challenge(self.clocks[2 * i + 1])
            self.command(start)
            self.challenge(self.clocks[2 * i + 2])
        self.add("terminate", reason="final marker acknowledged")
        self.add("closed", exit=-15, sha256=digest(self.files["raw.log"]), stderrBytes=0)
        self.flush()

    def add(self, event, exit=None, **fields):
        row = dict(event=event, pid=901, ns=1234 + len(self.journal), exit=exit, **fields)
        self.journal.append(row)

    def challenge(self, sample):
        self.command(sample)
        label = sample["argv"][-1]
        index = self.find(label)
        self.add("ack", label=label, offset=len(b"".join(self.rows[:index + 1])))

    def command(self, record):
        self.add("invoke", argv=record["argv"])
        self.add("result", sha256=digest(line(record)))

    def flush(self):
        self.files["reader.jsonl"] = b"".join(map(line, self.journal))

    def write(self):
        for name, data in self.files.items():
            (self.folder / name).write_bytes(data)

    def check(self):
        self.write()
        return reader.check_recording("test", 1, self.hz, SERIAL, self.folder, self.sampler, self.frozen)


class RecordingTest(unittest.TestCase):
    def setUp(self):
        self.folder = Path(self.enterContext(tempfile.TemporaryDirectory()))
        self.capture = Fixture(self.folder)

    def test_both_banner_orders_keep_the_extract_and_replay_all_intervals(self):
        for hz in ("60", "120", "both"):
            for events_first in (False, True):
                with self.subTest(hz=hz, events_first=events_first):
                    with tempfile.TemporaryDirectory() as path:
                        sample = Fixture(Path(path), hz, events_first)
                        result = sample.check()
                        self.assertEqual(96 if hz == "both" else 48, len(result.spans))
                        self.assertEqual(result.extract, sample.files["events.log"])
                        self.assertEqual(result.gap_count, int(events_first))
                        records = [sample.files[key].decode().splitlines(True)
                                   for key in ("plan.jsonl", "expected.jsonl", "starts.jsonl")]
                        self.assertIsNone(check_activities(
                            "test", 1, hz, SERIAL, *records, result.activity_lines,
                            processes=ProcessArchive(DEVICE, Path(path)),
                            clocks=(sample.sampler, sample.files["clocks.jsonl"].decode().splitlines(True)),
                        ))

    def reject(self, reason):
        with self.assertRaisesRegex(ValueError, reason):
            self.capture.check()

    def test_preserve_unrelated_events_on_either_side_of_the_extract_and_in_warm_gap(self):
        sample = self.capture
        sample.rows.insert(sample.gap_index, unrelated(sample.rows[sample.gap_index][:24]))
        sample.rows.append(unrelated(sample.rows[-1][:24]))
        sample.update()
        result = sample.check()
        self.assertEqual(2, result.gap_count)
        self.assertIn(b"com.example.other", result.extract)
        self.assertFalse(any("com.example.other" in row for row in result.activity_lines))

    def test_primer_death_is_rejected_with_or_without_a_matching_extract(self):
        sample = self.capture
        victim = json.loads(sample.files["expected.jsonl"].splitlines()[sample.gap])["pid"]
        death = f" 1000 587 601 I am_proc_died: [0,{victim},{PACKAGE},905,8]\n".encode()
        original = sample.files["events.log"]
        sample.rows.insert(sample.gap_index, sample.rows[sample.gap_index][:24] + death)
        sample.update()
        self.reject("gap")
        sample.files["events.log"] = original
        self.reject("extract")

    def test_gap_rejects_unattributable_processes_extra_launches_and_target_records(self):
        sample = self.capture
        stamp = sample.rows[sample.gap_index][:24]
        pid = json.loads(sample.files["expected.jsonl"].splitlines()[sample.gap])["pid"]
        for event in (b" 1000 587 601 I am_proc_bound: [0,12," + PACKAGE.encode() + b"]\n",
                      f" 1000 587 601 I am_proc_bound: [0,{pid},com.example.other]\n".encode(),
                      b" 1000 588 601 I am_proc_bound: [0,12,com.example.other]\n",
                      b" 1000 587 601 I wm_create_activity: [0,1,2,extra]\n",
                      b" 1000 587 601 I MosaicTrial: {}\n"):
            with self.subTest(event=event):
                sample.rows.insert(sample.gap_index, stamp + event)
                sample.update()
                self.reject("gap")
                sample.rows.pop(sample.gap_index)

    def test_service_start_in_primer_gap_is_rejected_even_when_bound_inside_warm_launch(self):
        sample = self.capture
        index = sample.gap_index
        system = sample.rows[index][:24] + b" 1000 587 601 I "
        start = system + b"am_proc_start: [0,8787,10403,com.example.other"
        bound = system + b"am_proc_bound: [0,8787,com.example.other"
        sample.rows.insert(index, start + b",content provider,{com.example.other/com.example.other.Storage}]\n")
        sample.rows.insert(index + 2, bound + b"]\n")
        sample.update()
        sample.write()
        result = self.cli("--processes", DEVICE, self.folder)
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertIn("retained 1 gap", result.stdout)

        sample.rows[index] = start + b":sync,service,{com.example.other/com.example.other.SyncService}]\n"
        sample.rows[index + 2] = bound + b":sync]\n"
        sample.update()
        sample.write()
        for extra in ((), ("--processes", DEVICE, self.folder)):
            with self.subTest(extra=extra):
                result = self.cli(*extra)
                self.assertEqual(2, result.returncode)
                self.assertIn(f"recording gap: line {index + 1}: unrecognized process event", result.stderr)

    def test_dropped_lines_reader_restart_or_ambiguous_banners_fail(self):
        sample = self.capture
        for position, replacement in (
            (0, b""), (0, EVENTS), (2, b""), (2, MAIN), (2, EVENTS * 2),
            (4, MAIN), (4, EVENTS), (4, b"--------- beginning of system\n"),
            (5, b"logcat: Unexpected EOF!\n"),
        ):
            with self.subTest(position=position, replacement=replacement):
                original = sample.rows[position]
                sample.rows[position] = replacement
                sample.update()
                self.reject("banner|threadtime")
                sample.rows[position] = original

    def test_each_endpoint_acknowledgement_is_exactly_once_from_the_shell(self):
        sample = self.capture
        for index in (1, sample.gap_index, len(sample.rows) - 1):
            raw = sample.rows[index]
            for bad in (b"", raw * 2, raw.replace(b"shell", b"2000"), raw[:-1] + b"-extra\n",
                        raw.replace(b"ParchmentCheck", b"MosaicTrial")):
                with self.subTest(index=index, change=bad):
                    sample.files["raw.log"] = b"".join(sample.rows[:index] + [bad] + sample.rows[index+1:])
                    self.reject("marker|endpoint|gap|banner|ParchmentCheck")

    def test_ack_requires_the_exact_marker_suffix_observed_by_the_collector(self):
        sample = self.capture
        for index in (1, sample.gap_index, len(sample.rows) - 1):
            with self.subTest(index=index):
                original = sample.rows[index]
                sample.rows[index] = original.replace(b" I ParchmentCheck:", b" I ParchmentCheck :")
                self.assertNotEqual(original, sample.rows[index])
                # Keep all offsets, the extract and the closing digest consistent.
                sample.update()
                self.reject("marker")
                sample.rows[index] = original

    def test_embedded_nul_in_a_gap_is_not_an_unrelated_kill_reason(self):
        sample = self.capture
        stamp = sample.rows[sample.gap_index][:24]
        message = b" 1000 587 601 I am_kill : [0,8787,com.example.other,905,frozen,1234]\n"
        sample.rows.insert(sample.gap_index, stamp + message)
        sample.update()
        self.assertEqual(1, sample.check().gap_count)
        sample.rows[sample.gap_index] = stamp + message.replace(b"frozen", b"fro\x00en")
        sample.update()
        self.reject("NUL")

    def test_partial_trailing_record_crlf_or_unknown_raw_bytes_cannot_be_normalized(self):
        sample = self.capture
        for key in ("raw.log", "events.log", "reader.jsonl", "plan.jsonl", "expected.jsonl",
                    "starts.jsonl", "clocks.jsonl"):
            original = sample.files[key]
            for changed in (original[:-1], original.replace(b"\n", b"\r\n", 1), original + b"\xff\n"):
                with self.subTest(key=key):
                    sample.files[key] = changed
                    self.reject("UTF-8|LF|extract|plan|frozen")
                    sample.files[key] = original

    def test_originals_are_required_and_symlinks_are_rejected(self):
        sample = self.capture
        sample.write()
        for name in list(sample.files):
            with self.subTest(name=name):
                data = sample.files.pop(name)
                path = self.folder / name
                moved = path.with_suffix(path.suffix + ".original")
                path.rename(moved)
                self.reject(name)
                path.symlink_to(moved)
                self.reject(name)
                path.unlink()
                moved.rename(path)
                sample.files[name] = data

    def test_reader_arguments_must_be_the_full_serial_scoped_live_command(self):
        sample = self.capture
        for args in (ARGV[3:], ARGV + ["-d"], ARGV[:-1], ARGV + ["-s", SERIAL],
                     ARGV[:2] + ["other"] + ARGV[3:], [a for a in ARGV if a != "UTC"],
                     [a for a in ARGV if a != "events"], [a for a in ARGV if a != "am_proc_died:I"]):
            with self.subTest(args=args):
                sample.files["reader.json"] = encoded(args)
                sample.journal[0]["argv"] = args
                sample.flush()
                self.reject("reader command")

    def test_changed_frozen_plan_or_nonce_and_changed_command_or_result_fail_separately(self):
        sample = self.capture
        sample.files["plan.jsonl"] = sample.files["plan.jsonl"].replace(b"00001", b"00002", 1)
        self.reject("frozen plan")
        sample.files["plan.jsonl"] = b"".join(map(line, sample.slots))
        for nonces in (sample.nonces[1:], sample.nonces + [sample.nonces[0]],
                       [sample.nonces[1], *sample.nonces[1:]], ["A" * 32, *sample.nonces[1:]],
                       ["b" * 32, *sample.nonces[1:]]):
            with self.subTest(count=len(nonces)):
                sample.files["nonces.json"] = encoded(nonces)
                self.reject("nonce|frozen")
        sample.files["nonces.json"] = encoded(sample.nonces)
        for field, value in (("nonce", "b" * 32), ("argv", ["adb"]), ("returncode", False),
                             ("stderr", "failed"), ("stdout", "truncated")):
            original = sample.starts[0]
            sample.starts[0] = original | {field: value}
            sample.update()
            self.reject("nonce|adb|reply")
            sample.starts[0] = original

    def test_incomplete_extra_or_failed_command_and_wrong_sampler_process(self):
        sample = self.capture
        for key in ("plan.jsonl", "expected.jsonl", "starts.jsonl", "clocks.jsonl"):
            original = sample.files[key]
            for bad in (original.rsplit(b"\n", 2)[0] + b"\n", original + original.splitlines(True)[-1]):
                with self.subTest(key=key):
                    sample.files[key] = bad
                    self.reject("count|missing|unexpected|frozen")
                    sample.files[key] = original
        clock = sample.clocks[1]
        wrong_pid = clock["stdout"].split()
        wrong_pid[1] = "9987"
        for field, value in (("argv", ["adb"]), ("returncode", -1), ("stderr", "error"),
                             ("stdout", " ".join(wrong_pid) + "\n")):
            sample.files["clocks.jsonl"] = sample.files["clocks.jsonl"].replace(
                line(clock), line(clock | {field: value}))
            self.reject("sampler")
            sample.update()

    def test_reject_extract_deletion_reordering_and_inexact_bounds(self):
        sample = self.capture
        raw = sample.files["events.log"]
        for altered in (raw + b"\n", raw[1:], raw.replace(b"  ", b" ", 1), raw[::-1]):
            sample.files["events.log"] = altered
            self.reject("extract")
        sample.files["events.log"] = raw
        for bounds in ([True, len(sample.rows)], [2, len(sample.rows)], [1, len(sample.rows) - 1], []):
            sample.files["bounds.json"] = encoded(bounds)
            self.reject("bounds")

    def test_one_live_reader_for_all_commands_and_ordered_complete_acknowledgements(self):
        sample = self.capture
        for index, change in (
            (0, dict(pid=0)), (0, dict(frozen="0" * 64)), (0, dict(argv=ARGV[:-1])),
            (1, dict(pid=902)), (1, dict(ns=1234)), (1, dict(exit=0)), (1, dict(argv=ARGV)),
            (2, dict(sha256="0" * 64)), (3, dict(offset=1)), (3, dict(label="wrong")),
            (4, dict(event="failure", reason="timeout")), (4, dict(exit=False)),
            (-3, dict(event="interrupted")), (-2, dict(reason="timeout")),
            (-1, dict(exit=0)), (-1, dict(stderrBytes=False)), (-1, dict(sha256="0" * 64)),
        ):
            with self.subTest(index=index, change=change):
                original = sample.journal[index]
                sample.journal[index] = original | change
                sample.flush()
                self.reject("journal")
                sample.journal[index] = original
        for index in (0, 1, 3, 4, -3, -2, -1):
            for replacement in ([], [sample.journal[0] | {"pid": 902}], [sample.journal[index]] * 2):
                with self.subTest(index=index, count=len(replacement)):
                    rows = sample.journal.copy()
                    rows[index:index+1 if index != -1 else None] = replacement
                    sample.files["reader.jsonl"] = b"".join(map(line, rows))
                    self.reject("journal")

    def test_stderr_early_exit_interruptions_and_incomplete_dispatches_are_failures(self):
        sample = self.capture
        sample.files["reader.stderr"] = b"\n"
        self.reject("stderr")
        sample.files["reader.stderr"] = b""
        for change in (dict(exit=0), dict(exit=-9), dict(reason="interrupted"),
                       dict(stderrBytes=False), dict(stderrBytes=1), dict(dispatches=47), dict(failure="timeout")):
            sample.files["stop.json"] = encoded(sample.stop | change)
            self.reject("stop")

    def test_journal_preserves_failure_reason_without_echoing_arbitrary_device_output(self):
        sample = self.capture
        for reason in ("interrupted", "reader EOF", "timeout", "command failed"):
            with self.subTest(reason=reason):
                sample.journal[3] = dict(event="failure", pid=901, ns=1237, exit=None, reason=reason)
                sample.flush()
                self.reject("journal row 4: " + reason)
        sample.journal = sample.journal[:4]
        sample.files["starts.jsonl"] = b""
        sample.files["stop.json"] = encoded(sample.stop | {"dispatches": 0})
        sample.flush()
        self.reject("journal row 4: command failed")
        sample.journal[3]["reason"] = "sensitive data"
        sample.flush()
        self.reject("journal row 4: unrecognized failure")

    def test_truncated_close_does_not_hide_a_complete_failure_record(self):
        sample = self.capture
        sample.journal = sample.journal[:3]
        sample.add("failure", reason="interrupted")
        sample.flush()
        prefix = sample.files["reader.jsonl"]
        sample.files["stop.json"] = b""
        for tail in (b'{"event":"clo', b'\xff\n', b'{}\r\n'):
            with self.subTest(tail=tail):
                sample.files["reader.jsonl"] = prefix + tail
                self.reject("journal row 4: interrupted")

    def test_raw_tail_has_no_authority_to_declare_its_own_completion(self):
        sample = self.capture
        stamp = sample.rows[-1][:24]
        sample.files["raw.log"] += unrelated(stamp)
        self.reject("journal.*closed")
        sample.files["raw.log"] += stamp + b" 1000 587 602 I MosaicRun: {}\n"
        self.reject("gap")

    def test_unrelated_callback_in_a_gap_must_be_independent_of_both_neighbors(self):
        sample = self.capture
        index = sample.gap_index
        stamp = sample.rows[index][:24]
        callback = b" 10403 3201 3201 I wm_on_create_called: [80001,com.example.Home,performCreate,3]\n"
        sample.rows.insert(index, stamp + callback)
        sample.update()
        self.assertEqual(1, sample.check().gap_count)
        for prior in (sample.gap - 1, sample.gap):
            token = str(70001 + prior).encode()
            sample.rows[index] = stamp + callback.replace(b"80001", token)
            sample.update()
            self.reject("gap")

    def test_reject_changed_server_and_malformed_or_unexpected_tag_in_raw(self):
        sample = self.capture
        for old, new, reason in ((b"wm_create_activity", b"unexpected_tag", "reader tag"),
                                 (b" +0000 ", b" +1000 ", "UTC"),
                                 (b"1000   587", b"1000   589", "server")):
            with self.subTest(field=old):
                sample.files["raw.log"] = b"".join(sample.rows).replace(old, new, 1)
                self.reject(reason)

    def test_out_of_order_valid_endpoints_and_coordinated_rebinding_are_rejected(self):
        sample = self.capture
        marker = sample.rows[1]
        a, b = sample.nonces[:2]
        sample.files["raw.log"] = b"".join(sample.rows).replace(marker, marker.replace(a.encode(), b.encode()))
        self.reject("ParchmentCheck")
        sample.files["nonces.json"] = encoded([b, a, *sample.nonces[2:]])
        sample.frozen = digest(encoded({
            name: digest(sample.files[name]) for name in ("plan.jsonl", "nonces.json", "reader.json")
        }))
        self.reject("frozen nonce")

    def cli(self, *extra):
        sample = self.capture
        cli = [sys.executable, "-B", Path(reader.__file__), "--session", "test", "--squares", "1",
               "--hz", "60", "--serial", SERIAL, "--sampler", sample.sampler, "--frozen-sha256",
               sample.frozen, *extra, self.folder]
        before = {path: path.read_bytes() for path in self.folder.iterdir()}
        result = subprocess.run(cli, capture_output=True, text=True, timeout=30)
        self.assertNotIn("Traceback", result.stderr)
        self.assertEqual(before, {path: path.read_bytes() for path in self.folder.iterdir()})
        return result

    def test_combined_command_uses_verified_intervals_without_discarding_gap_evidence(self):
        sample = self.capture
        sample.rows.insert(sample.gap_index, unrelated(sample.rows[sample.gap_index][:24]))
        sample.update()
        sample.write()
        result = self.cli("--processes", DEVICE, self.folder)
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertIn("retained 1 gap", result.stdout)
        self.assertIn("scheduled telemetry", result.stdout)
        self.assertIn("Performance remains unverified", result.stdout)
        self.assertIn(b"com.example.other", (self.folder / "events.log").read_bytes())

    def test_combined_check_requires_utc_overlap_with_the_sampler_on_both_sides_of_a_gap(self):
        sample = self.capture
        index = sample.gap_index
        sample.rows.insert(index, unrelated(sample.rows[index][:24]))
        original = sample.clocks
        # Each synthetic REALTIME bracket starts on a millisecond and spans 100 ns.
        # Leave one possible nanosecond in the logged millisecond, then remove it.
        for command, marker, inside, outside in (
            (2 * sample.gap, index - 1, -100, -101),
            (2 * sample.gap + 1, index + 1, 999_999, 1_000_000),
        ):
            with self.subTest(marker=marker):
                sample.clocks = shift_readings(original, command, r0=inside, r1=inside)
                sample.update()
                sample.write()
                result = self.cli("--processes", DEVICE, self.folder)
                self.assertEqual(0, result.returncode, result.stderr)
                self.assertIn("retained 1 gap", result.stdout)

                sample.clocks = shift_readings(original, command, r0=outside, r1=outside)
                sample.update()
                sample.write()
                result = self.cli("--processes", DEVICE, self.folder)
                self.assertEqual(2, result.returncode)
                self.assertIn(f"line {marker + 1}: UTC shell timestamp outside realtime sample", result.stderr)

    def test_valid_journal_does_not_replace_a_missing_frame(self):
        sample = self.capture
        sample.rows.pop(sample.find("MosaicTelemetry:"))
        sample.update()
        sample.write()
        self.assertEqual(0, self.cli().returncode)
        result = self.cli("--processes", DEVICE, self.folder)
        self.assertEqual(2, result.returncode)
        self.assertEqual("", result.stdout)
        self.assertIn("Activity check", result.stderr)
        self.assertIn("retainedReports", result.stderr)
        self.assertIn("test-00001: telemetry line 10: ", result.stderr)

    def test_malformed_record_after_both_banners_reports_its_raw_line(self):
        sample = self.capture
        index = sample.find("MosaicTrial:")
        sample.rows[index] = sample.rows[index].replace(b" I MosaicTrial:", b" E MosaicTrial:")
        sample.update()
        self.reject(f"line {index + 1}: expected an INFO")

    def test_wrong_app_uid_after_a_gap_reports_its_raw_line(self):
        sample = self.capture
        sample.rows.insert(sample.gap_index, unrelated(sample.rows[sample.gap_index][:24]))
        index = next(i for i, row in enumerate(sample.rows) if i > sample.gap_index and b"MosaicTrial:" in row)
        sample.rows[index] = sample.rows[index].replace(b" 10209 ", b" 10210 ")
        sample.update()
        sample.write()
        result = self.cli("--processes", DEVICE, self.folder)
        self.assertEqual(2, result.returncode)
        self.assertIn(f"line {index + 1}: unexpected UID", result.stderr)

    def test_combined_command_rejects_a_link_to_the_process_directory(self):
        self.capture.write()
        with tempfile.TemporaryDirectory() as root:
            alias = Path(root) / "processes"
            alias.symlink_to(self.folder, target_is_directory=True)
            result = self.cli("--processes", DEVICE, alias)
        self.assertEqual(2, result.returncode)
        self.assertEqual("", result.stdout)
        self.assertIn("original process", result.stderr)

    def test_combined_command_requires_valid_ownership_and_live_reader(self):
        sample = self.capture
        sample.write()
        bad_device = self.cli("--processes", "different", self.folder)
        self.assertEqual(2, bad_device.returncode)
        self.assertIn("selected device", bad_device.stderr)
        sample.files["reader.jsonl"] = b""
        sample.write()
        bad_reader = self.cli("--processes", DEVICE, self.folder)
        self.assertEqual(2, bad_reader.returncode)
        self.assertIn("reader.jsonl", bad_reader.stderr)
        self.assertNotIn("Activity check", bad_reader.stderr)

    def test_cli_keeps_every_original_byte_and_reports_no_performance_result(self):
        self.capture.write()
        for valid in (True, False):
            if not valid:
                (self.folder / "reader.jsonl").write_bytes(b"")
            result = self.cli()
            self.assertEqual(0 if valid else 2, result.returncode, result.stderr)
            if valid:
                self.assertIn("48", result.stdout)
                self.assertIn("unverified", result.stdout)
            else:
                self.assertEqual("", result.stdout)

    def test_recording_exposes_validated_runs_only_when_full_process_and_clock_checks_pass(self):
        unvalidated = self.capture.check()
        self.assertIsNone(unvalidated.validated_runs)
        self.assertFalse(reader.is_verified_recording(unvalidated))

        validated = reader.check_recording(
            "test", 1, "60", SERIAL, self.folder, self.capture.sampler, self.capture.frozen,
            processes=ProcessArchive(DEVICE, self.folder),
        )
        self.assertTrue(reader.is_verified_recording(validated))
        self.assertEqual(48, len(validated.validated_runs))
        self.assertEqual("test", validated.session)
        self.assertEqual(1, validated.squares)
        self.assertEqual("60", validated.hz)
        self.assertEqual(DEVICE, validated.device.serial)
        self.assertEqual(16, sum(run.phase == "primer" for run in validated.validated_runs))
        self.assertEqual(32, sum(run.phase == "measure" for run in validated.validated_runs))
