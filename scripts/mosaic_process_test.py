# SPDX-License-Identifier: Apache-2.0
"""Controls for the API 35 process dump and kernel birth tick join."""

import unittest

from mosaic_process import ProcessIdentity, process_identity


PACKAGE = "mobi.parchment.measurement.mosaic"


def identity_inputs(uid, pid, handle, sequence, ticks):
    record = f"ProcessRecord{{{handle} {pid}:{PACKAGE}/u0a{uid - 10000}}}"
    dump = (
        "ACTIVITY MANAGER RUNNING PROCESSES (dumpsys activity processes)\n"
        "  All known processes:\n"
        f"  *APP* UID {uid} {record}\n"
        f"    user #0 uid={uid} gids={{50209, 20209, 9997}}\n"
        f"    packageList={{{PACKAGE}}}\n"
        f"    pid={pid}\n"
        "    lastActivityTime=-820ms    startUpTime=-901ms    startElapsedTime=-901ms\n"
        f"    startSeq={sequence}\n\n"
        "    cached=true empty=false\n\n"
        "  mHomeProcess: ProcessRecord{6e1fcb2 1287:com.example.launcher/u0a177}\n"
        "  PID mappings:\n"
        f"    PID #{pid}: {record}\n"
    )
    stat = (
        f"{pid} (surement.mosaic) S 397 397 0 0 -1 4194624 9676 0 2 0 7 16 0 0 20 0 22 0 "
        f"{ticks} 17096523776 35880 18446744073709551615 1 1 0 0 0 0 4612 1 1073775864 0 0 0 "
        "17 5 0 0 0 0 0 0 0 0 0 0 0 0 0\n"
    )
    return dump, stat


class MosaicProcessTest(unittest.TestCase):
    def setUp(self):
        self.dump, self.stat = identity_inputs(10209, 3971, "8d5ad9c", 69, 4695)

    def test_scoped_process_and_birth_ticks_ignore_ages_and_command_name(self):
        for uid, handle in ((10000, "abcdef"), (19999, "8d5ad9c")):
            dump, stat = identity_inputs(uid, 3971, handle, 69, 4695)
            dump = dump.replace("-901ms", "-2s123ms").replace("    pid=", "\n    pid=")
            stat = stat.replace("surement.mosaic", "a (task) name)").rstrip()
            self.assertEqual(ProcessIdentity(handle, 69, 4695), process_identity(dump, stat, uid, 3971))

    def test_accepts_api_37_trailing_pid_space_and_lru_seq_on_start_seq(self):
        dump, stat = identity_inputs(10686, 21247, "dc4374f", 13566, 108702918)
        dump = dump.replace("    pid=21247\n", "    pid=21247 \n")
        dump = dump.replace("    startSeq=13566\n", "    startSeq=13566 lruSeq=912941 \n")
        self.assertEqual(ProcessIdentity("dc4374f", 13566, 108702918), process_identity(dump, stat, 10686, 21247))

    def test_missing_duplicate_or_contradictory_identity(self):
        for line in self.dump.splitlines():
            if not line.strip().startswith(("*APP*", "user #", "packageList=", "pid=", "startSeq=", "PID #")):
                continue
            for replacement in ("", line + "\n" + line):
                with self.subTest(line=line, replacement=replacement), self.assertRaises(ValueError):
                    process_identity(self.dump.replace(line, replacement), self.stat, 10209, 3971)
        for old, new in (
            ("UID 10209", "UID 10210"), ("user #0", "user #1"), ("uid=10209", "uid=10210"),
            ("packageList={" + PACKAGE, "packageList={another.app"), ("pid=3971", "pid=3972"),
            ("3971:", "3972:"), (PACKAGE + "/", PACKAGE + ".other/"), ("u0a209", "u1a209"),
            ("8d5ad9c", "8d5ad9d"), ("PID #3971", "PID #3972"),
            ("PID #3971: ProcessRecord{8d5ad9c", "PID #3971: ProcessRecord{abcdef"),
            ("startSeq=69", "startSeq=0"), ("startSeq=69", "startSeq=１２"), ("startSeq=69", f"startSeq={2**63}"),
            ("    startSeq=", "  Other section:\n    startSeq="),
        ):
            with self.subTest(field=old, change=new), self.assertRaises(ValueError):
                process_identity(self.dump.replace(old, new, 1), self.stat, 10209, 3971)

    def test_matching_records_must_be_well_formed_and_in_the_right_sections(self):
        for old, new in (("8d5ad9c", "G1234"), ("u0a209", "u0a210"), ("3971:", "3972:"),
                         ("All known processes:", "Other:"), ("PID mappings:", "PID mappings: extra")):
            with self.subTest(field=old), self.assertRaises(ValueError):
                process_identity(self.dump.replace(old, new), self.stat, 10209, 3971)

    def test_stat_requires_one_complete_record_for_the_expected_process(self):
        for bad in (None, "", self.stat * 2, self.stat.replace("3971", "3972"),
                    self.stat.replace(") S ", " S "), self.stat.replace(" 397 ", " ", 1),
                    *(self.stat.replace("4695", value) for value in ("0", "-1", "1.2", "１２", str(2**64)))):
            with self.subTest(stat=bad), self.assertRaises(ValueError):
                process_identity(self.dump, bad, 10209, 3971)

    def test_stat_only_accepts_a_running_or_waiting_task(self):
        for state in "RSD":
            self.assertEqual(4695, process_identity(self.dump, self.stat.replace(") S ", f") {state} "),
                                                    10209, 3971).ticks)
        for state in ("X", "Z", "Q", "x", "T", "t"):
            with self.subTest(state=state), self.assertRaises(ValueError):
                process_identity(self.dump, self.stat.replace(") S ", f") {state} "), 10209, 3971)
