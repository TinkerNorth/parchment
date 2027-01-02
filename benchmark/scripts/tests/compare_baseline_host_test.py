#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Host-side regression and input-integrity tests for compare_baseline.py."""

from copy import deepcopy
import hashlib
import json
from pathlib import Path
import sys
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import compare_baseline as gate  # noqa: E402
from tests.test_helpers import BASELINE_PATH  # noqa: E402


class CompareBaselineHostTest(unittest.TestCase):
    def setUp(self):
        self.before = json.loads(BASELINE_PATH.read_text(encoding="utf-8"))
        self.after = deepcopy(self.before)
        self.native = self.after["compose_compiler_metrics"]["parchment_compose_native"]
        self.native["check_compose_metrics_exit_code"] = 0
        self.host = self.after["host_jvm_release_suite"]
        self.probes = self.after["pure_jvm_allocation_probes"]["benchmarks"]
        for probe in self.probes:
            if probe["name"] in gate.ZERO_MEDIAN_PROBES:
                probe.update(min_bytes_per_op=0, median_bytes_per_op=0, max_bytes_per_op=0)

    def compare(self, *android):
        return gate.compare(self.before, self.after, *android)

    def test_pinned_reference_replay_retains_compose_failure_and_uses_current_budgets(self):
        self.assertEqual(
            "5549802df9d3f966aa5e6d1c397d91177532537f9fa76bb3f0c3395ebf03706e",
            hashlib.sha256(BASELINE_PATH.read_bytes()).hexdigest(),
        )
        replay = gate.compare(self.before, self.before)
        self.assertEqual("FAIL", replay["status"])
        failures = {(r["subject"], r["metric"]) for r in replay["rows"] if r["status"] == "FAIL"}
        expected = {(name, metric) for name in gate.ZERO_MEDIAN_PROBES
                    for metric in ("median_bytes_per_op", "max_bytes_per_op")}
        expected.add(("parchment_compose_native", "check_compose_metrics_exit_code"))
        self.assertEqual(expected, failures)
        self.probes.reverse()
        report = self.compare()
        self.assertEqual("PASS", report["status"])
        self.assertEqual("NOT_CAPTURED", report["android"])
        self.assertIn("NOT_CAPTURED", gate.render_markdown(report))

    def test_comparison_discloses_dirty_checkout_and_missing_historical_git_status(self):
        self.after["capture_metadata"]["git_dirty"] = True
        report = self.compare()
        self.assertIsNone(report["baseline"]["git_dirty"])
        self.assertIs(report["candidate"]["git_dirty"], True)
        self.assertIn("dirty", gate.render_markdown(report))
        self.after["capture_metadata"]["git_dirty"] = False
        self.assertIn("clean", gate.render_markdown(self.compare()))
        for value in ("false", 0, None):
            self.after["capture_metadata"]["git_dirty"] = value
            with self.assertRaises(ValueError):
                self.compare()

    def test_gate_all_host_work_counters_in_both_tracks_even_one_outlier(self):
        warm = self.host["environments"]["host-jvm"]["warm"]
        for track in ("candidate", "recycler-control"):
            for metric in ("creates", "binds", "measures", "layouts", "invalidations"):
                with self.subTest(track=track, metric=metric):
                    values = warm["drag-reversal|variable-text|rtl|1.0"][track][metric]
                    values["max"] += 1
                    self.assertEqual("FAIL", self.compare()["status"])
                    values["max"] -= 1

    def test_host_allocated_bytes_and_time_are_diagnostics_with_quartiles(self):
        cold = self.host["environments"]["host-jvm"]["cold"]
        stats = cold["drag-reversal|fixed|ltr|1.0"]["candidate"]["allocatedBytes"]
        for key in ("min", "q1", "median", "q3", "max"):
            stats[key] *= 2
        stats["iqr"] *= 2
        report = self.compare()
        self.assertEqual("PASS", report["status"])
        row = next(r for r in report["rows"] if r["metric"] == "allocatedBytes" and r["delta"])
        self.assertEqual(100, row["percent"])
        self.assertFalse(row["iqr_overlap"])

    def test_invalid_or_unpaired_host_sample_is_rejected(self):
        rows = self.host["environments"]["host-jvm"]["warm"]
        entry = rows["variable-height-jump|fixed|ltr|1.0"]
        for fields, key, value in (
            (self.host["validation"], "valid", False),
            (self.host["validation"], "recordCount", 1),
            (self.host["hardwareSlots"]["host-jvm"], "status", "PENDING"),
            (self.host["hardwareSlots"]["physical-hardware-60hz"], "samples", 1),
            (entry["candidate"], "orderIndices", [False, True]),
            (self.host["environmentMetadata"]["host-jvm"], "sdkInts", [31]),
            (self.host["environmentMetadata"]["host-jvm"], "animationScales", [0]),
            (entry["candidate"], "settled", False),
            (entry["candidate"], "samples", 4),
            (entry["candidate"]["creates"], "median", True),
            (entry["candidate"]["allocatedBytes"], "count", 0),
            (entry, "recycler-control", None),
        ):
            with self.subTest(key=key):
                original = fields[key]
                fields[key] = value
                with self.assertRaises(ValueError):
                    self.compare()
                fields[key] = original
        del rows["drag-reversal|variable-text|rtl|1.0"]
        with self.assertRaises(ValueError):
            self.compare()

    def test_shorter_host_scroll_cannot_win_the_work_comparison(self):
        rows = self.host["environments"]["host-jvm"]["warm"]
        distance = rows["variable-height-jump|fixed|ltr|1.0"]["candidate"]["scrollDistancePx"]
        for field in ("min", "q1", "median", "q3", "max"):
            distance[field] = 0
        with self.assertRaisesRegex(ValueError, "scroll"):
            self.compare()

    def test_allocation_probes_zero_medians_raw_trials_and_jvm_options(self):
        self.probes[0]["max_bytes_per_op"] = 0.01
        self.assertEqual("FAIL", self.compare()["status"])
        self.probes[0]["max_bytes_per_op"] = 0

        self.probes[0].update(allocated_bytes_by_trial=[0, 360, 0, 0, 0], max_bytes_per_op=0.036)
        self.assertEqual("FAIL", self.compare()["status"])

        for counts in (None, "00000", [0] * 4, [0] * 6, [False, 0, 0, 0, 0],
                       [0.0, 0, 0, 0, 0], [0, 0, -1, 0, 0], [0, 0, 0, 0, 2**63]):
            self.probes[0]["allocated_bytes_by_trial"] = counts
            with self.subTest(counts=counts), self.assertRaisesRegex(ValueError, "allocated_bytes_by_trial"):
                self.compare()

        probe = self.probes[0]
        probe.update(allocated_bytes_by_trial=[3, 10, 1, 4, 2], min_bytes_per_op=0.0001,
                     median_bytes_per_op=0.0003, max_bytes_per_op=0.001)
        for key, value in (("min_bytes_per_op", 0), ("median_bytes_per_op", 0.0002),
                           ("max_bytes_per_op", 0.0009)):
            original = probe[key]
            probe[key] = value
            with self.subTest(key=key), self.assertRaisesRegex(ValueError, key):
                self.compare()
            probe[key] = original
        del probe["allocated_bytes_by_trial"]
        probe.update(min_bytes_per_op=0, median_bytes_per_op=0, max_bytes_per_op=0)

        # Positive alloc baseline warns through 16 B/op
        pos_probe = self.probes[-1]
        for value, expected in ((0, "PASS"), (24, "PASS"), (40, "WARN"), (40.01, "FAIL")):
            for key in ("min_bytes_per_op", "median_bytes_per_op", "max_bytes_per_op"):
                pos_probe[key] = value
            self.assertEqual(expected, self.compare()["status"])

    def test_newly_zero_medians_maxima_noise_and_probe_inventory_checks(self):
        section = "pure_jvm_allocation_probes"
        reference = gate.probes(self.before[section])
        capture = json.loads(BASELINE_PATH.with_name("overhaul_host.json").read_text(encoding="utf-8"))
        measured = gate.probes(capture[section])
        optimized = {name for name, probe in measured.items()
                     if reference[name]["median_bytes_per_op"] > 0 and probe["median_bytes_per_op"] == 0}
        self.assertEqual(6, len(optimized))
        self.assertEqual(optimized, gate.ZERO_MEDIAN_PROBES)
        measured_rows = gate.allocations(self.before[section], capture[section])
        self.assertEqual(["PASS"] * 28, [r["status"] for r in measured_rows if r["metric"] != "median_ns_per_op"])

        name = "compose_native.playback_focus_12items_same_window"
        probe = next(p for p in self.probes if p["name"] == name)
        for peak, expected in ((0.0896, "PASS"), (1, "PASS"), (1.0002, "WARN"),
                               (16, "WARN"), (16.0002, "FAIL")):
            with self.subTest(peak=peak):
                probe["max_bytes_per_op"] = peak
                self.assertEqual(expected, self.compare()["status"])
        probe["max_bytes_per_op"] = 0

        for p in self.probes:
            if p["name"] in optimized:
                for key in ("min_bytes_per_op", "median_bytes_per_op", "max_bytes_per_op"):
                    p[key] = 1 / p["iters"]
        failures = [r for r in self.compare()["rows"] if r["status"] == "FAIL"]
        self.assertCountEqual(optimized, [r["subject"] for r in failures])
        for p in self.probes:
            if p["name"] in optimized:
                for key in ("min_bytes_per_op", "median_bytes_per_op", "max_bytes_per_op"):
                    p[key] = 0

        # Stricter reference limit overrides 16 B/op ceiling.
        reference[name].update(min_bytes_per_op=0, median_bytes_per_op=0, max_bytes_per_op=0.0896)
        probe["max_bytes_per_op"] = 0.0898
        self.assertEqual("FAIL", self.compare()["status"])
        probe["max_bytes_per_op"] = 0

        # JVM flags & java_version matching
        self.after[section]["java_version"] = "25.0.4.1"
        self.assertEqual("PASS", self.compare()["status"])
        self.after[section]["java_version"] = "21"
        with self.assertRaisesRegex(ValueError, "JVM"):
            self.compare()
        self.after[section]["java_version"] = "25.0.4.1"

        self.after[section]["jvm_flags"].append("-Xbatch")
        with self.assertRaisesRegex(ValueError, "JVM flags mismatch"):
            self.compare()
        rows = list(gate.allocations(self.before[section], self.after[section]))
        self.assertEqual(28, sum(row["status"] == "PASS" for row in rows))
        self.after[section]["jvm_flags"].pop()

        for replacement in (self.probes[1:], self.probes + [self.probes[0]]):
            self.after[section]["benchmarks"] = replacement
            with self.assertRaises(ValueError):
                self.compare()
        self.after[section]["benchmarks"] = self.probes

        for field, value in (("trials", 1), ("iters", 0), ("median_bytes_per_op", float("nan")),
                             ("min_bytes_per_op", -1), ("max_bytes_per_op", float("inf"))):
            original = self.probes[0][field]
            self.probes[0][field] = value
            with self.assertRaises(ValueError):
                self.compare()
            self.probes[0][field] = original

        self.after[section]["jvm_flags"] = []
        with self.assertRaises(ValueError):
            self.compare()

        # Renaming optimized probe across both inventories still fails.
        self.after[section]["jvm_flags"] = list(self.before[section]["jvm_flags"])
        for cap in (self.before, self.after):
            gate.probes(cap[section])["compose_native.projected_bounds_12cards"]["name"] = "replacement"
        with self.assertRaisesRegex(ValueError, "Missing allocation probes"):
            self.compare()

    def test_footprints_r8_apks_compose_junit_and_missing_sections(self):
        adpf = self.after["module_footprints"]["adpf"]
        for key in ("archive_bytes", "dex_methods", "runtime_deps"):
            original = adpf[key]
            adpf["max_" + key] = 10000000
            adpf[key] = 9000000
            self.assertEqual("FAIL", self.compare()["status"])
            adpf[key] = original
        abi = next(iter(adpf["so_bytes_per_abi"]))
        orig_so = adpf["so_bytes_per_abi"][abi]
        adpf["so_bytes_per_abi"][abi] = 16385
        self.assertEqual("FAIL", self.compare()["status"])
        del adpf["so_bytes_per_abi"][abi]
        with self.assertRaises(ValueError):
            self.compare()
        adpf["so_bytes_per_abi"][abi] = orig_so

        for row in self.after["r8_release_apks"].values():
            original = row["parchment_library_dex_bytes"]
            owner = row["by_module"]["library"]
            for growth, expected in ((1.02, "PASS"), (1.05, "WARN"), (1.051, "FAIL")):
                change = int(original * growth) - original
                row["parchment_library_dex_bytes"] += change
                row["parchment_namespace_dex_bytes"] += change
                owner["dex_bytes"] += change
                self.assertEqual(expected, self.compare()["status"])
                row["parchment_library_dex_bytes"] -= change
                row["parchment_namespace_dex_bytes"] -= change
                owner["dex_bytes"] -= change

        for change in (
            lambda row: row["by_module"].pop("library"),
            lambda row: row["by_module"]["library"].update(is_parchment_library=False),
            lambda row: row["by_module"]["library"].update(dex_bytes=1),
            lambda row: row.update(parchment_library_dex_bytes=1),
            lambda row: row.update(parchment_library_defined_methods=1),
            lambda row: row.update(apk_defined_classes=1),
            lambda row: row.update(total_dex_bytes=9000000),
            lambda row: row["dex_files"].pop(),
        ):
            self.after["r8_release_apks"] = deepcopy(self.before["r8_release_apks"])
            change(self.after["r8_release_apks"]["sample_release"])
            with self.assertRaises(ValueError):
                self.compare()
        self.after["r8_release_apks"] = deepcopy(self.before["r8_release_apks"])

        for key, value in (("public_api_classes_unstable", 1), ("public_api_classes_runtime", 1),
                           ("named_composables_restartable_non_skippable", ["Regressed"])):
            original = self.native[key]
            self.native[key] = value
            self.assertEqual("FAIL", self.compare()["status"])
            self.native[key] = original
        tests = self.after["junit_verification"]["benchmark_debug_unit_tests"]
        first_test = next(iter(tests.values()))
        first_test["skipped"] = 1
        self.assertEqual("FAIL", self.compare()["status"])
        first_test["skipped"] = 0

        for key in ("module_footprints", "r8_release_apks", "compose_compiler_metrics",
                    "junit_verification", "capture_metadata", "pure_jvm_allocation_probes"):
            data = self.after.pop(key)
            with self.assertRaises(ValueError):
                self.compare()
            self.after[key] = data
        for key in ("module_footprints", "r8_release_apks", "compose_compiler_metrics", "junit_verification"):
            name, value = self.after[key].popitem()
            with self.assertRaises(ValueError):
                self.compare()
            self.after[key][name] = value

        for version in (2, True, None):
            self.after["schema_version"] = version
            with self.assertRaises(ValueError):
                self.compare()
        self.after["schema_version"] = 1
        for key in ("host_os", "java_version"):
            meta = self.after["capture_metadata"]
            original = meta[key]
            meta[key] = "changed"
            with self.assertRaises(ValueError):
                self.compare()
            meta[key] = original


if __name__ == "__main__":
    unittest.main()
