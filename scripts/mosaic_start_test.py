# SPDX-License-Identifier: Apache-2.0
"""Controls for the adb command and Activity Manager reply for a scheduled mosaic launch."""

import json
from pathlib import Path
import unittest

from mosaic_schedule import schedule
from mosaic_start import check_start


SERIAL = "emulator-5554"
NONCE = "0123456789abcdef" * 2


def start_record(serial, slot, nonce):
    argv = ["adb", "-s", serial, "shell", "am", "start", "-W", "-n",
            "mobi.parchment.measurement.mosaic/.MosaicTrialActivity",
            "--es", "renderer", slot["renderer"], "--es", "runId", slot["id"], "--ez", "telemetry", "true"]
    reply = [
        "Starting: Intent { cmp=mobi.parchment.measurement.mosaic/.MosaicTrialActivity (has extras) }",
        "Status: ok",
        "LaunchState: WARM",
        "Activity: mobi.parchment.measurement.mosaic/.MosaicTrialActivity",
        "TotalTime: 101",
        "WaitTime: 104",
        "Complete",
    ]
    if slot["forceStop"]:
        argv.insert(6, "-S")
        reply[2] = "LaunchState: COLD"
        reply.insert(0, "Stopping: mobi.parchment.measurement.mosaic")
    return dict(nonce=nonce, argv=argv, returncode=0, stdout="\n".join(reply), stderr="")


class MosaicStartTest(unittest.TestCase):
    def setUp(self):
        self.slots = list(schedule("pilot", 1, "60"))
        self.primer = next(slot for slot in self.slots if slot["phase"] == "primer")
        self.warm = next(slot for slot in self.slots if not slot["forceStop"])

    def test_documented_command_and_reply_match_the_first_planned_primer(self):
        guide = Path(__file__).resolve().parents[1] / "checks/mosaic-trial/README.md"
        section = guide.read_text(encoding="utf-8").split("## Verify a fresh Activity per launch")[1]
        example = section.split("```json\n")[1].split("\n```")[0]
        record = json.loads(example)
        slot = next(schedule("d01-pilot", 1, "both"))
        self.assertEqual("primer", slot["phase"])
        self.assertEqual(record["nonce"], check_start("emulator-5578", slot, record))

    def test_cold_measurements_and_primers_stop_the_app_and_warm_measurements_do_not(self):
        for i, slot in enumerate(self.slots):
            nonce = f"{i:032x}"
            record = start_record(SERIAL, slot, nonce)
            with self.subTest(slot=slot["id"]):
                self.assertEqual(nonce, check_start(SERIAL, slot, record))
                record["stdout"] += "\n"
                self.assertEqual(nonce, check_start(SERIAL, slot, record))

    def test_serial_must_be_explicit_and_match_even_when_the_command_looks_valid(self):
        for serial in ("ABC123", "192.0.2.1:5555", "adb-phone._adb-tls-connect._tcp"):
            record = start_record(serial, self.primer, NONCE)
            self.assertEqual(NONCE, check_start(serial, self.primer, record))
            with self.assertRaises(ValueError):
                check_start(SERIAL, self.primer, record)
        for serial in (None, 123, "", "-d", "a b", "a\n", "a/b"):
            with self.subTest(serial=serial), self.assertRaises(ValueError):
                check_start(serial, self.primer, start_record(serial, self.primer, NONCE))

    def test_only_exact_success_records_with_lowercase_hex_nonces_are_accepted(self):
        row = start_record(SERIAL, self.primer, NONCE)
        for bad in (None, [], row | {"extra": 1}, *({k: v for k, v in row.items() if k != name} for name in row)):
            with self.assertRaises(ValueError):
                check_start(SERIAL, self.primer, bad)
        for key, values in (
            ("nonce", (None, 1, NONCE[:-1], NONCE + "0", NONCE.upper(), NONCE + "\n", "g" * 32)),
            ("returncode", (False, 0.0, "0", 1, -1, None)),
            ("stderr", ("warning", "\n", None)),
            ("stdout", ("", None, [])),
            ("argv", (None, [], " ".join(row["argv"]))),
        ):
            for value in values:
                with self.subTest(field=key, value=value), self.assertRaises(ValueError):
                    check_start(SERIAL, self.primer, row | {key: value})

    def test_command_and_reply_are_exact_and_ordered_for_both_launch_states(self):
        for slot in (self.primer, self.warm):
            row = start_record(SERIAL, slot, NONCE)
            for key, parts in (("argv", row["argv"]), ("stdout", row["stdout"].splitlines())):
                for i, part in enumerate(parts):
                    for replacement in ([], [part, part], [part + "x"]):
                        changed = parts[:i] + replacement + parts[i + 1:]
                        value = changed if key == "argv" else "\n".join(changed)
                        case = self.subTest(field=key, part=part, replacement=replacement)
                        with case, self.assertRaises(ValueError):
                            check_start(SERIAL, slot, row | {key: value})

    def test_wrong_modes_extra_flags_and_redelivered_activities_fail(self):
        row = start_record(SERIAL, self.warm, NONCE)
        argv, reply = row["argv"], row["stdout"]
        for changed in (argv[:-2] + ["verifyPixels", "true"], argv[:-1] + ["false"],
                        argv + ["--es", "runId", "other"], argv[:6] + ["-S"] + argv[6:]):
            with self.assertRaises(ValueError):
                check_start(SERIAL, self.warm, row | {"argv": changed})
        for bad in (
            start_record(SERIAL, self.primer, NONCE)["stdout"], reply.replace("WARM", "HOT"),
            reply.replace("Status: ok", "Status: timeout"), reply.replace(" (has extras)", ""),
            "Warning: intent delivered to running instance\n" + reply, reply + "\n\n",
            reply.replace("101", "-1"), reply.replace("104", "1.0"), reply.replace("104", "１２３"),
            reply.replace("TotalTime: 101\nWaitTime: 104", "WaitTime: 104\nTotalTime: 101"),
        ):
            with self.subTest(reply=bad), self.assertRaises(ValueError):
                check_start(SERIAL, self.warm, row | {"stdout": bad})
