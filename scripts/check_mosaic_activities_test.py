# SPDX-License-Identifier: Apache-2.0
"""Join Android Activity events to every scheduled mosaic launch."""

import unittest

from check_mosaic_activities import check_activities
from check_mosaic_launches_test import launch
from mosaic_schedule import schedule
from mosaic_schedule_capture_test import encode, observations, timed_rows
from mosaic_start_test import start_record


SERIAL = "emulator-5578"
PACKAGE = "mobi.parchment.measurement.mosaic"
ACTIVITY = PACKAGE + ".MosaicTrialActivity"
STAMP = "12-22 04:12:58.339"


def interval(slot, row, index, nonce):
    shell = 2000 + 2 * index
    marker = f"{slot['id']}-{nonce}"
    pid, uid = row["pid"], row["uid"]
    token = 70001 + index
    target = f"0,{token},{100 + index},{PACKAGE}/.MosaicTrialActivity"
    app = f"{STAMP} {uid}  {pid}  {pid} I "
    system = f"{STAMP}  1000   587"
    yield f"{STAMP} shell {shell} {shell} I ParchmentCheck: begin-{marker}"
    yield f"{system}  1808 I wm_create_activity: [{target},NULL,NULL,NULL,268435456]"
    if slot["forceStop"]:
        yield (f"{system}   651 I am_proc_start: "
               f"[0,{pid},{uid},{PACKAGE},next-top-activity,{{{PACKAGE}/{ACTIVITY}}}]")
        yield f"{system}  1930 I am_proc_bound: [0,{pid},{PACKAGE}]"
    first, *rest = launch(row, timed_rows(row, index))
    yield first
    yield f"{app}wm_on_create_called: [{token},{ACTIVITY},performCreate,3]"
    yield from rest
    yield f"{system}  1852 I wm_finish_activity: [{target},app-request]"
    yield f"{app}wm_on_destroy_called: [{token},{ACTIVITY},performDestroy,0]"
    yield f"{STAMP} shell {shell + 1} {shell + 1} I ParchmentCheck: end-{marker}"


def activity_inputs(session="test", squares=1, hz="60", serial=SERIAL):
    slots = list(schedule(session, squares, hz))
    rows = observations(slots)
    starts, events = [], []
    for index, (slot, row) in enumerate(zip(slots, rows, strict=True)):
        nonce = f"{index + 1:032x}"
        starts.append(start_record(serial, slot, nonce))
        events.extend(interval(slot, row, index, nonce))
    sources = encode(slots), encode(rows), encode(starts), events
    return tuple([line + "\n" for line in lines] for lines in sources)


class MosaicActivitiesTest(unittest.TestCase):
    def setUp(self):
        self.plan, self.expected, self.starts, self.events = activity_inputs()

    def find(self, text):
        return next(i for i, line in enumerate(self.events) if text in line)

    def check(self, events, starts=None):
        return check_activities("test", 1, "60", SERIAL, iter(self.plan), iter(self.expected),
                                iter(self.starts if starts is None else starts), iter(events))

    def reject(self, events, starts=None):
        with self.assertRaises(ValueError):
            self.check(events, starts)

    def test_new_activity_per_launch_including_warm_reuse_and_unrelated_launcher_callbacks(self):
        self.assertIsNone(self.check(self.events))
        launcher = "com.google.android.apps.nexuslauncher.NexusLauncherActivity"
        unrelated = [
            f"{STAMP} 10177 1260 1260 I wm_on_destroy_called: [27919000,{launcher},performDestroy,5]\n",
            f"{STAMP} 10177 1260 1260 I wm_on_create_called: [27919000,{launcher},performCreate,82]\n",
        ]
        for index in range(1, self.find("end-test-00001") + 1):
            with self.subTest(index=index):
                self.assertIsNone(self.check(self.events[:index] + unrelated + self.events[index:]))
        for old, new in (("10177", str(2**31)), ("27919000", str(2**31)), (launcher, "."),
                         ("27919000", "70001"), ("1260", "587")):
            for index in (1, self.find("MosaicTrial:")):
                with self.subTest(field=old, value=new, index=index):
                    malformed = unrelated[0].replace(old, new)
                    self.reject(self.events[:index] + [malformed] + self.events[index:])

    def test_only_one_events_buffer_banner_can_follow_the_first_host_marker(self):
        banner = "--------- beginning of events\n"
        self.assertIsNone(self.check(self.events[:1] + [banner] + self.events[1:]))
        self.reject(self.events[:1] + [banner, banner] + self.events[1:])
        for index in (0, 2, self.find("begin-test-00002") + 1):
            self.reject(self.events[:index] + [banner] + self.events[index:])

    def test_settings_restart_is_separate_from_a_trial_process_change(self):
        system = f"{STAMP} 1000 587 646 I "
        settings = "com.android.settings"
        provider = f"{settings}.slices.SettingsSliceProvider"
        records = [
            f"am_kill : [0,1027,{settings},905,Sync transaction while frozen,172496]",
            f"am_proc_died: [0,1027,{settings},905,8]",
            f"am_proc_start: [0,5883,1000,{settings},content provider,{{{settings}/{provider}}}]",
            f"am_proc_start: [0,5884,10186,{settings},bound-service,{{{settings}/{provider}}}]",
            f"am_proc_bound: [0,5883,{settings}]",
        ]
        at = self.find("wm_on_destroy_called:")
        events = [system + record + "\n" for record in records]
        self.assertIsNone(self.check(self.events[:at] + events + self.events[at:]))
        for event in events:
            for old, new in ((settings, PACKAGE), ("587 ", "588 "), ("[0,", "[1,"), ("[0,", "[0,4100,x,")):
                with self.subTest(record=event, field=old):
                    self.reject(self.events[:at] + [event.replace(old, new)] + self.events[at:])
            pid = event.split("[0,")[1].split(",")[0]
            for bad in ("4100", "587", str(2**31)):
                self.reject(self.events[:at] + [event.replace(pid, bad)] + self.events[at:])
        self.reject(self.events[:at] + [events[2].replace(",1000,", ",10209,")] + self.events[at:])

    def test_capture_time_cannot_move_backward_inside_or_between_launches(self):
        for index in (self.find("MosaicTrial:"), self.find("begin-test-00002"), self.find("end-test-00001")):
            for stamp in ("12-22 04:12:58.338", "02-30 04:12:58.339", "12-22 04:12:58.33"):
                with self.subTest(index=index, stamp=stamp):
                    changed = self.events.copy()
                    changed[index] = changed[index].replace(STAMP, stamp)
                    self.reject(changed)

    def test_matching_app_uid_must_belong_to_a_user_zero_application(self):
        for uid in (1000, 2000, 9999, 10000, 19999, 20000, 110209):
            expected = [line.replace("10209", str(uid)) for line in self.expected]
            events = [line.replace("10209", str(uid), 1) for line in self.events]
            inputs = ("test", 1, "60", SERIAL, self.plan, expected, self.starts, events)
            with self.subTest(uid=uid):
                if uid in (10000, 19999):
                    self.assertIsNone(check_activities(*inputs))
                else:
                    with self.assertRaises(ValueError):
                        check_activities(*inputs)

    def test_system_server_cannot_share_the_app_or_marker_process(self):
        for pid in (4100, 2000, 2001):
            with self.subTest(pid=pid):
                self.reject([line.replace("1000   587 ", f"1000   {pid} ") for line in self.events])

    def test_optional_force_stop_kill_requires_valid_victim_and_caller_pids(self):
        kill = (f"{STAMP}  1000   587  1929 I am_kill : [0,4211,{PACKAGE},900,"
                f"stop {PACKAGE} due to from pid 7033,143812]\n")
        index = self.find("wm_create_activity:")
        self.assertIsNone(self.check(self.events[:index] + [kill] + self.events[index:]))
        self.reject(self.events[:index] + [kill.replace("7033", "4211")] + self.events[index:])
        for pid in ("4211", "7033"):
            for value in ("587", str(2**31)):
                with self.subTest(pid=pid, value=value):
                    bad = kill.replace(pid, value)
                    self.reject(self.events[:index] + [bad] + self.events[index:])

    def test_unrelated_records_cannot_take_over_a_live_victim_before_its_kill(self):
        index = self.find("wm_create_activity:")
        kill = (f"{STAMP} 1000 587 1929 I am_kill : [0,4211,{PACKAGE},900,"
                f"stop {PACKAGE} due to from pid 7033,143812]\n")
        for other in (
            f"{STAMP} 1000 587 1929 I am_proc_died: [0,4211,com.android.settings,905,8]\n",
            f"{STAMP} 10177 4211 4211 I wm_on_create_called: [421,com.example.Home,performCreate,3]\n",
        ):
            with self.subTest(event=other):
                self.reject(self.events[:index] + [other, kill] + self.events[index:])
                self.assertIsNone(self.check(self.events[:index] + [other.replace("4211", "4212"), kill]
                                             + self.events[index:]))
        self.reject(self.events[:index] + [kill.replace("4211", "2000")] + self.events[index:])

    def test_shell_markers_cannot_use_the_live_trial_pid(self):
        for marker, pid in (("begin-test-00002", "2002"), ("end-test-00002", "2003")):
            with self.subTest(marker=marker):
                events = self.events.copy()
                i = self.find(marker)
                events[i] = events[i].replace(pid, "4100")
                self.reject(events)

    def test_each_required_event_must_appear_once_and_in_order(self):
        for tag in ("begin-test-00001", "wm_create_activity:", "am_proc_start:", "am_proc_bound:",
                    "MosaicRun:", "wm_on_create_called:", "MosaicTrial:", "MosaicTelemetry:",
                    '"event": "end"', "wm_finish_activity:", "wm_on_destroy_called:", "end-test-00001"):
            index = self.find(tag)
            before, after = self.events[:index], self.events[index + 1:]
            line = self.events[index]
            with self.subTest(tag=tag):
                self.reject(before + after)
                self.reject(before + [line, line] + after)
                self.reject(before + [after[0], line] + after[1:])

    def test_target_identity_thread_and_callback_must_agree(self):
        for tag, old, new in (
            ("begin-test-00001", "shell", "10209"), ("end-test-00001", "00001-", "00002-"),
            ("begin-test-00001", f"{1:032x}", f"{3:032x}"), ("end-test-00001", " I ", " E "),
            ("wm_create_activity:", "1000 ", "1001 "), ("wm_create_activity:", "[0,", "[1,"),
            ("wm_finish_activity:", "70001", "170001"), ("wm_finish_activity:", ",100,", ",101,"),
            ("wm_finish_activity:", "app-request", "crash"), ("wm_finish_activity:", "587", "588"),
            ("wm_on_create_called:", "10209", "10210"), ("wm_on_destroy_called:", "4100 I", "4101 I"),
            ("wm_on_destroy_called:", "performDestroy", "performCreate"),
            ("wm_on_create_called:", ACTIVITY, ACTIVITY + "Other"),
            ("wm_on_create_called:", "[70001,", "[70002,"),
            ("am_proc_start:", "10209", "10210"), ("am_proc_bound:", ",4100,", ",4101,"),
            ("frameDataComplete", '"frameDataComplete": true', '"frameDataComplete": false'),
        ):
            events = self.events.copy()
            index = self.find(tag)
            with self.subTest(tag=tag, field=old):
                self.assertIn(old, events[index])
                events[index] = events[index].replace(old, new)
                self.reject(events)

    def test_matching_reused_token_or_host_nonce_cannot_identify_a_second_activity(self):
        self.reject([line.replace("70002,", "70001,") for line in self.events])
        old, new = f"{2:032x}", f"{1:032x}"
        self.reject([line.replace(old, new) for line in self.events],
                    [line.replace(old, new) for line in self.starts])
        index = self.find("begin-test-00002") + 2
        process = self.find("am_proc_start:")
        self.reject(self.events[:index] + self.events[process:process + 2] + self.events[index:])

    def test_unmatched_rows_and_orphans_cannot_be_ignored(self):
        gap = self.find("begin-test-00002")
        orphan = self.events[self.find("wm_on_destroy_called:")]
        for index in (0, gap, len(self.events)):
            for extra in ("\n", orphan, self.events[self.find("MosaicTrial:")]):
                with self.subTest(index=index, extra=extra):
                    self.reject(self.events[:index] + [extra] + self.events[index:])

    def test_all_inputs_must_match_the_frozen_schedule_and_end_together(self):
        inputs = [self.plan, self.expected, self.starts, self.events]
        for i, rows in enumerate(inputs):
            for change in (rows[:-1], [*rows, rows[-1]], [rows[1], rows[0], *rows[2:]]):
                damaged = inputs.copy()
                damaged[i] = change
                with self.subTest(source=i, count=len(change)), self.assertRaises(ValueError):
                    check_activities("test", 1, "60", SERIAL, *damaged)
        with self.assertRaises(ValueError):
            check_activities("test", 1, "120", SERIAL, *inputs)

    def test_warm_body_replay_inside_fresh_activity_still_fails_schedule(self):
        start = self.find("MosaicTrial:")
        end = self.find("wm_finish_activity:") - 1
        warm = next(i for i in range(end, len(self.events)) if "MosaicTrial:" in self.events[i])
        self.reject(self.events[:warm] + self.events[start:end] + self.events[warm + end - start:])

    def test_return_runs_requires_both_processes_and_clocks(self):
        with self.assertRaisesRegex(ValueError, "return_runs"):
            check_activities(
                "test", 1, "60", SERIAL, iter(self.plan), iter(self.expected),
                iter(self.starts), iter(self.events), return_runs=True,
            )
