#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Unit tests for capture_baseline.py release evidence capture and attribution."""

from contextlib import redirect_stderr, redirect_stdout
from copy import deepcopy
import hashlib
import io
import json
from pathlib import Path
import struct
import sys
from tempfile import TemporaryDirectory
import unittest
from unittest import mock
from unittest.mock import patch
from zipfile import ZIP_DEFLATED, ZIP_STORED

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import capture_baseline as capture  # noqa: E402
import check_compose_metrics as ccm  # noqa: E402
import check_footprint_budgets as fp  # noqa: E402
import suite  # noqa: E402
from tests.test_helpers import make_host_record, zip_bytes  # noqa: E402
from verify_r8_consumers import ARTIFACTS, VERSION  # noqa: E402


def _fake_dex(map_id="a" * 64, method_ids=2, class_defs=2):
    header = bytearray(112)
    header[:8] = b"dex\n039\0"
    marker = f'~~R8{{"pg-map-id":"{map_id}"}}'.encode()
    struct.pack_into("<III", header, 32, 112 + len(marker), 112, 0x12345678)
    struct.pack_into("<I", header, 88, method_ids)
    struct.pack_into("<I", header, 96, class_defs)
    return bytes(header + marker)


class ConsumerArchivesTest(unittest.TestCase):
    def setUp(self):
        tmp = TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        config = Path("checks/budgets/footprint.json")
        (self.root / config).parent.mkdir(parents=True)
        (self.root / config).write_bytes((capture.ROOT / config).read_bytes())
        self.enterContext(patch.object(capture, "ROOT", self.root))
        self.consumer = self.root / "r8-consumer"
        self.repo = self.consumer / "consumer-maven/mobi/parchment"
        self.project = {}
        self.staged = {}
        budgets = capture.load_json(self.root / config)["modules"]
        for name, module in ARTIFACTS.items():
            local = self.project[module] = self.root / budgets[module]["archive"]
            staged = self.staged[module] = self.repo / name / VERSION / f"{name}-{VERSION}.aar"
            local.parent.mkdir(parents=True)
            staged.parent.mkdir(parents=True)
            (self.root / module / "consumer-rules.pro").write_bytes(b"rules")
            source = "Foo.kt" if module in ("compose", "compose-native", "coroutines") else "Foo.java"
            folder = self.root / module / "src/main/java"
            folder.mkdir(parents=True)
            (folder / source).write_bytes(b"class Foo {}")
            staged.with_name(staged.stem + "-sources.jar").write_bytes(zip_bytes({source: b"class Foo {}"}))
            local.write_bytes(self.aar(module, ZIP_DEFLATED))
            staged.write_bytes(self.aar(module))

    @staticmethod
    def aar(module, compression=ZIP_STORED, *, code=b"current", resource=b"current"):
        jar = zip_bytes({f"mobi/parchment/{module}/Foo.class": code}, compression)
        return zip_bytes({"res/": b"", "classes.jar": jar, "proguard.txt": b"rules", "R.txt": resource}, compression)

    def test_same_release_payload_accepts_repacked_aar_and_inner_jar(self):
        self.assertNotEqual(self.project["library"].read_bytes(), self.staged["library"].read_bytes())
        self.assertEqual(self.staged, capture.consumer_archives(self.consumer))

    def test_class_index_maps_classes_and_rejects_empty_or_duplicate_owners(self):
        idx = capture.class_index(self.staged)
        self.assertEqual(idx["mobi.parchment.library.Foo"], "library")

        with TemporaryDirectory() as tmp:
            empty_aar = Path(tmp) / "empty.aar"
            empty_aar.write_bytes(zip_bytes({"classes.jar": zip_bytes({"META-INF/MANIFEST.MF": b""})}))
            with self.assertRaisesRegex(ValueError, "No classes"):
                capture.class_index({"library": empty_aar})

            dup_a = Path(tmp) / "a.aar"
            dup_b = Path(tmp) / "b.aar"
            dup_a.write_bytes(zip_bytes({"classes.jar": zip_bytes({"com/Dup.class": b"1"})}))
            dup_b.write_bytes(zip_bytes({"classes.jar": zip_bytes({"com/Dup.class": b"2"})}))
            with self.assertRaisesRegex(ValueError, "Ambiguous AAR ownership"):
                capture.class_index({"a": dup_a, "b": dup_b})

    def test_consistently_wrong_or_mislabeled_or_ambiguous_or_stale_archives_rejected(self):
        # Wrong version
        for path in self.staged.values():
            path.parent.rename(path.parent.with_name("3.2.0"))
        with self.assertRaises(ValueError):
            capture.consumer_archives(self.consumer)
        for path in list(self.staged.values()):
            moved = path.parent.with_name("3.2.0")
            moved.rename(path.parent)

        # Mislabeled archive
        path = self.staged["library"]
        renamed = path.with_name("parchment-3.2.0.aar")
        path.rename(renamed)
        with self.assertRaises(ValueError):
            capture.consumer_archives(self.consumer)
        renamed.rename(path)

        # Ambiguous extra staged version
        extra = self.repo / "parchment/old/parchment-old.aar"
        extra.parent.mkdir()
        extra.write_bytes(self.aar("library"))
        with self.assertRaises(ValueError):
            capture.consumer_archives(self.consumer)
        extra.unlink()

        # Changed class body or resource
        for change in ({"code": b"old"}, {"resource": b"old"}):
            self.staged["compose-native"].write_bytes(self.aar("compose-native", **change))
            with self.subTest(change=change), self.assertRaisesRegex(ValueError, "compose-native"):
                capture.consumer_archives(self.consumer)
        self.staged["compose-native"].write_bytes(self.aar("compose-native"))

        # Checkout source edits after staging
        for source in ("library/src/main/java/Foo.java", "compose-native/src/main/java/Foo.kt"):
            src_path = self.root / source
            src_path.write_bytes(b"class Foo { }")
            with self.subTest(source=source), self.assertRaisesRegex(ValueError, src_path.name):
                capture.consumer_archives(self.consumer)
            src_path.write_bytes(b"class Foo {}")

        # Outdated consumer rules
        (self.root / "adpf/consumer-rules.pro").write_bytes(b"new rules")
        with self.assertRaisesRegex(ValueError, "adpf"):
            capture.consumer_archives(self.consumer)
        (self.root / "adpf/consumer-rules.pro").write_bytes(b"rules")

        # Missing sources jar and missing project output
        self.staged["adpf"].with_name(self.staged["adpf"].stem + "-sources.jar").unlink()
        with self.assertRaises((OSError, ValueError)):
            capture.consumer_archives(self.consumer)
        self.project["recyclerview"].unlink()
        with self.assertRaises((OSError, ValueError)):
            capture.consumer_archives(self.consumer)


class ReleaseApkTest(unittest.TestCase):
    def setUp(self):
        tmp = TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.project = Path(tmp.name)
        output = self.project / "build/outputs"
        self.mapping = output / "mapping/release/mapping.txt"
        self.apk = output / "apk/release/r8-consumer-release.apk"
        self.mapping.parent.mkdir(parents=True)
        self.apk.parent.mkdir(parents=True)
        self.map_id = "a" * 64
        self.body = ("mobi.parchment.engine.Table -> a:\n"
                     "probe.r8.Activity$$ExternalSyntheticLambda0 -> b:\n"
                     "mobi.parchment.engine.Index -> c:\nandroidx.other.Kt -> d:\n")
        self.write_mapping(self.body)
        self.write_apk(self.map_id)
        self.kotlin = (self.project
                       / "build/intermediates/built_in_kotlinc/release/compileReleaseKotlin/classes")
        (self.kotlin / "probe/r8").mkdir(parents=True)
        (self.kotlin / "probe/r8/Activity.class").touch()
        dump = ("P d 4 4 150 <TOTAL>\nC d 1 1 50 a\nC d 1 1 30 b\nC d 1 1 40 c\nC d 1 1 30 d")
        self.enterContext(patch("parchment_verify.gradle_runner.find_apkanalyzer", return_value="analyzer"))
        self.enterContext(patch.object(capture, "run", return_value=dump))

    def write_mapping(self, body):
        digest = hashlib.sha256(body.encode()).hexdigest()
        self.mapping.write_text(f"# pg_map_id: {self.map_id}\n# pg_map_hash: SHA-256 {digest}\n{body}")

    def write_apk(self, second_id):
        self.apk.write_bytes(zip_bytes({
            "AndroidManifest.xml": b"manifest",
            "classes.dex": _fake_dex(self.map_id),
            "classes2.dex": _fake_dex(second_id),
        }))

    def report(self):
        return capture.apk_report(self.project, {"mobi.parchment.engine.Table": "library",
                                                 "mobi.parchment.engine.Index": "library"}, "r8_consumer_app")

    def test_apk_mapping_hash_ownership_and_engine_probe_checks(self):
        self.assertEqual(90, self.report()["parchment_library_dex_bytes"])
        self.write_apk("b" * 64)
        with self.assertRaises(ValueError):
            self.report()
        self.write_apk(self.map_id)

        self.mapping.write_text(self.mapping.read_text().replace("androidx.other", "androidx.stale"))
        with self.assertRaises(ValueError):
            self.report()

        first, rest = self.body.split("\n", 1)
        self.write_mapping(rest)
        self.mapping.write_text(first + "\n" + self.mapping.read_text())
        with self.assertRaises(ValueError):
            self.report()

        self.write_mapping(self.body)
        mapping = self.mapping.read_text()
        header = mapping.splitlines(keepends=True)[0]
        for bad in (self.body, mapping.removeprefix(header), header + mapping):
            self.mapping.write_text(bad)
            with self.subTest(bad=bad), self.assertRaises(ValueError):
                self.report()

        for old, new in (("engine.Index", "engine.OldIndex"), ("r8.Activity", "r8.OldActivity")):
            self.write_mapping(self.body.replace(old, new))
            with self.subTest(new=new), self.assertRaisesRegex(ValueError, new):
                self.report()

        activity = "probe.r8.Activity$$ExternalSyntheticLambda0"
        self.write_mapping(self.body.replace(activity, "mobi.parchment.R"))
        with self.assertRaises(ValueError):
            self.report()

        java = self.project / "build/intermediates/javac/release/compileReleaseJavaWithJavac/classes"
        (java / "mobi/parchment/engine").mkdir(parents=True)
        (java / "mobi/parchment/engine/R8GeometrySpiProbe.class").touch()
        self.write_mapping(self.body.replace("androidx.other.Kt", "mobi.parchment.engine.R8GeometrySpiProbe"))
        self.assertEqual(120, self.report()["parchment_library_dex_bytes"])

        (self.kotlin / "probe/r8/Activity.class").unlink()
        (java / "mobi/parchment/engine/R8GeometrySpiProbe.class").unlink()
        with self.assertRaises(ValueError):
            self.report()


class CaptureAttributionAndHelpersTest(unittest.TestCase):
    def test_run_helper_returns_stdout_and_raises_on_nonzero(self):
        with patch.object(capture.subprocess, "run", return_value=mock.Mock(returncode=0, stdout="ok", stderr="")):
            self.assertEqual(capture.run("echo", "ok"), "ok")
        with patch.object(capture.subprocess, "run", return_value=mock.Mock(returncode=3, stdout="", stderr="boom")):
            with self.assertRaisesRegex(ValueError, "exited 3: boom"):
                capture.run("false")

    def test_attribute_dex_covers_retained_classes_probes_and_failure_modes(self):
        index = {"mobi.parchment.engine.Index": "library", "mobi.parchment.compose.Item": "compose"}
        mapping = (
            "mobi.parchment.engine.Index -> obf.a:\n"
            "    1:1:int index(int):1:1 -> x\n"
            "mobi.parchment.compose.Item$$ExternalSyntheticLambda0 -> obf.b:\n"
            "mobi.parchment.sample.FeedActivity -> obf.c:\n"
        )
        packages = (
            "P d 25 28 600 <TOTAL>\nP d 25 28 600 obf\nC d 9 12 150 obf.a\n"
            "M d 1 1 40 obf.a int x(int)\nC d 4 4 50 obf.b\nC d 7 7 300 obf.c\nC d 5 5 100 androidx.other.Kt\n"
        )
        actual = capture.attribute_dex(packages, mapping, index)
        self.assertEqual(200, actual["parchment_library_dex_bytes"])
        self.assertEqual(13, actual["parchment_library_defined_methods"])
        self.assertEqual(2, actual["parchment_library_defined_classes"])

        for owner in ("mobi.parchment.widget.adapterview.R8GeometrySpiProbe", "mobi.parchment.engine.R8PatternSpiProbe"):
            res = capture.attribute_dex(
                "C d 2 3 70 a\nC d 1 2 90 b",
                f"{owner}$Ratios -> a:\nmobi.parchment.widget.adapterview.Card -> b:",
                {"mobi.parchment.widget.adapterview.Card": "library"},
            )
            self.assertEqual(160, res["by_module"]["library"]["dex_bytes"])

        # Compiled app owners & near-name exclusion
        sample_res = capture.attribute_dex(
            "P d 5 5 180 <TOTAL>\nC d 2 2 30 a\nC d 1 1 40 b\nC d 1 1 50 c\nC d 1 1 60 d",
            "mobi.parchment.engine.Index -> a:\nmobi.parchment.MenuActivity -> b:\n"
            "mobi.parchment.ui.Row$$ExternalSyntheticLambda0 -> c:\nmobi.parchment.R$styleable -> d:",
            {"mobi.parchment.engine.Index": "library"},
            app="sample_app",
            app_classes={"mobi.parchment.MenuActivity", "mobi.parchment.ui.Row"},
        )
        self.assertEqual(150, sample_res["by_module"]["sample_app"]["dex_bytes"])

        near = capture.attribute_dex(
            "C d 2 2 30 a\nC d 1 1 40 b\nC d 1 1 50 c\nC d 1 1 60 d",
            "mobi.parchment.engine.Index -> a:\nmobi.parchment.engine.Index$Unrelated -> b:\n"
            "mobi.parchment.engine.R8PatternSpiProbeOther -> c:\nmobi.parchment.sample.FeedActivity -> d:",
            {"mobi.parchment.engine.Index": "library"},
        )
        self.assertEqual(30, near["parchment_library_dex_bytes"])

        for mapped, sizes in [
            ("", "C d 4 4 44 obf.a"),
            ("mobi.parchment.view.V -> obf.a:", "C d 4 4 44 obf.b"),
            ("mobi.parchment.view.V -> obf.a:", "P d 4 4 44 <TOTAL>"),
            ("mobi.parchment.view.V -> obf.a:", "C d 4 4 44 obf.a\nC d 4 4 44 obf.a"),
            ("mobi.parchment.view.V -> a:\nandroidx.other.Kt -> a:\n", "C d 2 3 70 a"),
            ("mobi.parchment.view.V -> a:\n", "C d 2 3 70 a\nC d 1 1 10 b"),
            ("mobi.parchment.view.V -> a:\n", "C d 2 3 70 a\nC d 1 1"),
            ("mobi.parchment.view.V -> a:\n", "P d 4 4 80 <TOTAL>\nC d 2 3 70 a"),
            ("mobi.parchment.view.V -> a:\n", "C d 1 1 -10 a"),
        ]:
            with self.subTest(mapped=mapped, sizes=sizes), self.assertRaises(ValueError):
                capture.attribute_dex(sizes, mapped, {"mobi.parchment.view.V": "library"})

        dump = "P d 3 3 120 <TOTAL>\nC d 1 1 50 a\nC d 1 1 30 b\nC d 1 1 40 c"
        m2 = "mobi.parchment.engine.Table -> a:\nmobi.parchment.R$styleable -> b:\nprobe.r8.Activity -> c:"
        self.assertEqual(70, capture.attribute_dex(dump, m2, {"mobi.parchment.engine.Table": "library"}, "r8_consumer_app")["by_module"]["r8_consumer_app"]["dex_bytes"])
        for bad in (dump.split("\n", 1)[1], dump.replace("40 c", "40 other.unmapped.Kt")):
            with self.assertRaises(ValueError):
                capture.attribute_dex(bad, m2, {"mobi.parchment.engine.Table": "library"}, "r8_consumer_app")

    def test_dex_totals_aar_dex_and_footprints(self):
        self.assertIsNone(capture.dex_totals([])["dex_methods"])
        self.assertIsNone(capture.dex_totals([])["dex_bytes"])
        totals = capture.dex_totals([capture.dex_info("classes.dex", _fake_dex(method_ids=5, class_defs=3))])
        self.assertEqual(totals["dex_file_count"], 1)
        self.assertEqual(totals["dex_methods"], 5)

        with TemporaryDirectory() as tmp:
            root = Path(tmp)
            aar = root / "lib.aar"
            aar.write_bytes(zip_bytes({"classes.jar": zip_bytes({"A.class": b"1"})}))
            jar = root / "compiler-1.0.0.jar"
            jar.write_bytes(zip_bytes({"A.class": b"1", "B.class": b"2"}))

            def fake_d8(*args):
                out_dir = Path(args[args.index("--output") + 1])
                (out_dir / "classes.dex").write_bytes(_fake_dex(method_ids=7, class_defs=2))
                return ""

            with patch.object(capture, "run", side_effect=fake_d8):
                dex = capture.aar_dex(aar, Path("/sdk/d8"))
            self.assertEqual(dex["dex_methods"], 7)

            budgets = (
                fp.ModuleBudget("library", "lib.aar", "lib.lock", "runtime", 10000, 100, 2, 0),
                fp.ModuleBudget("layout-compiler", "compiler-{version}.jar", "comp.lock", "runtime", 10000, None, 2, 0),
            )
            with patch.object(capture, "ROOT", root), \
                    patch.object(fp, "find_d8", return_value=Path("/sdk/d8")), \
                    patch.object(fp, "load_budgets", return_value=budgets), \
                    patch.object(capture, "run", side_effect=fake_d8), \
                    patch.object(fp, "measure_archive_footprint", return_value=(1200, {})), \
                    patch.object(fp, "count_locked_dependencies", return_value=("dep1",)):
                res = capture.footprints({"library": aar}, "1.0.0")
            self.assertEqual(res["library"]["dex_methods"], 7)
            self.assertEqual(res["library"]["dex_methods_headroom"], 93)
            self.assertEqual(res["layout-compiler"]["jar_class_count"], 2)
            self.assertIsNone(res["layout-compiler"]["dex_methods_headroom"])

    def test_compose_metrics_and_compiler_module(self):
        with TemporaryDirectory() as tmp:
            root = Path(tmp)
            metrics_dir = root / "build/compose-metrics"
            (metrics_dir / "release").mkdir(parents=True)
            module = metrics_dir / "release/showcase-module.json"
            classes_file = metrics_dir / "showcase-classes.txt"
            composables_file = metrics_dir / "showcase-composables.txt"
            module.write_text('{"totalClasses":3,"totalComposables":2}')

            self.assertEqual(1, capture.compiler_module(metrics_dir, (classes_file,), (composables_file,), 3, 2)["totalClasses"] - 2)
            for files, count in [((metrics_dir / "test-classes.txt",), 3), ((classes_file,), 2),
                                 ((classes_file, metrics_dir / "test-classes.txt"), 3)]:
                with self.assertRaises(ValueError):
                    capture.compiler_module(metrics_dir, files, (composables_file,), count, 2)

            cls_stable = ccm.ClassMetric("StableC", "stable", "public", ("stable val a: Int",), None, "f")
            cls_runtime = ccm.ClassMetric("RuntimeC", "runtime", "public", ("runtime val b: Any",), "Runtime", "f")
            cls_unstable = ccm.ClassMetric("UnstableC", "unstable", "public", ("unstable var c: Int",), None, "f")
            comp_ok = ccm.ComposableMetric("Good", "public", True, True, False, False, None, (ccm.ComposableParam("x", "Int", "stable", False, "x"),), None, "f")
            comp_bad = ccm.ComposableMetric("Bad", "public", True, False, False, False, None, (ccm.ComposableParam("y", "Any", "unstable", False, "y"),), None, "f")
            report = ccm.ComposeMetricsReport((classes_file,), (composables_file,), (cls_stable, cls_runtime, cls_unstable), (comp_ok, comp_bad))
            check_res = ccm.ComposeMetricsCheckResult(
                public_classes=(cls_stable, cls_runtime, cls_unstable),
                unstable_classes=(cls_unstable,),
                public_composables=(comp_ok, comp_bad),
                restartable_public_composables=(comp_ok, comp_bad),
                skippable_restartable_public_composables=(comp_ok,),
                violations=("UnstableC is unstable",),
            )
            with patch.object(ccm, "discover_reports", return_value=report), \
                    patch.object(ccm, "check_metrics", return_value=check_res), \
                    patch.object(ccm, "load_public_api_from_archive", return_value=(frozenset({"StableC"}), frozenset({"Good"}))), \
                    patch.object(ccm, "load_allowlist", return_value=frozenset()):
                with_arch = capture.compose_metrics(root, archive=root / "mod.aar")
                no_arch = capture.compose_metrics(root)
            self.assertEqual(with_arch["check_compose_metrics_exit_code"], 1)
            self.assertEqual(with_arch["named_composables_restartable_non_skippable"], ["Bad"])
            self.assertEqual(len(no_arch["composables_with_non_stable_params"]), 1)
            self.assertEqual(len(no_arch["runtime_classes"]), 1)

            module.replace(metrics_dir / "showcase-module.json")
            with self.assertRaises(ValueError):
                capture.compiler_module(metrics_dir, (classes_file,), (composables_file,), 3, 2)

    def test_junit_host_suite_allocation_metadata_capture_and_main(self):
        # JUnit group & junit_verification
        with TemporaryDirectory() as tmp:
            root = Path(tmp)
            xml = ('<testsuite name="perf.Test" tests="1" failures="0" errors="0" skipped="0" '
                   'time="0.5"><testcase name="work" classname="perf.Test"/></testsuite>')
            for project in ("benchmark", "library", "compose-native"):
                folder = root / project / "build/test-results/testDebugUnitTest"
                folder.mkdir(parents=True)
                (folder / "TEST-perf.Test.xml").write_text(xml)
            with patch.object(capture, "ROOT", root):
                verified = capture.junit_verification({
                    "benchmark_debug_unit_tests": {"perf.Test": {}},
                    "library_targeted_perf_tests": {"perf.Test": {}},
                    "compose_native_targeted_perf_tests": {"perf.Test": {}},
                })
            self.assertEqual(verified["benchmark_debug_unit_tests"]["perf.Test"]["tests"], 1)

            report = root / "benchmark/build/test-results/testDebugUnitTest/TEST-perf.Test.xml"
            with self.assertRaises(ValueError):
                capture.junit_group(report.parent, {"perf.Unknown"})
            for bad in (xml.replace('tests="1"', 'tests="2"'),
                        xml.replace('/></testsuite>', '><failure/></testcase></testsuite>'),
                        xml.replace('time="0.5"', 'time="NaN"')):
                report.write_text(bad)
                with self.assertRaises(ValueError):
                    capture.junit_group(report.parent, {"perf.Test"})

        # validate_plan & host_suite (270 valid rows)
        plan = suite.build_execution_plan(
            tracks=("candidate", "recycler-control"), workloads=suite.WORKLOADS,
            iterations=5, include_release_axes=True,
        )
        host_rows = [
            make_host_record(
                workload=s["workload"], artifact_track=s["track"],
                engine="parchment" if s["track"] == "candidate" else "recycler",
                run_kind=s["runKind"], iteration=s["iteration"], order_index=s["orderIndex"],
                content_profile=s["contentProfile"], layout_direction=s["layoutDirection"],
                font_scale=s["fontScale"],
            )
            for s in plan
        ]
        with TemporaryDirectory() as tmp:
            host_path = Path(tmp) / "host.jsonl"
            host_path.write_text("\n".join(json.dumps(r) for r in host_rows) + "\n", encoding="utf-8")
            host_summary = capture.host_suite(host_path)
            self.assertTrue(host_summary["validation"]["valid"])
            self.assertEqual(host_summary["validation"]["recordCount"], 270)

        dup_plan = [dict(r) for r in host_rows]
        dup_plan[4:6] = dup_plan[:2]
        with self.assertRaises(ValueError):
            capture.validate_plan(dup_plan)

        # validate_allocation
        reference = capture.load_json(capture.BASELINE)["pure_jvm_allocation_probes"]
        data = dict(reference, java_version="25.0.4.1")
        version = 'openjdk version "25.0.4.1" 2026-08-18'
        capture.validate_allocation(data, reference, version)
        for key, value in (("name", "other"), ("trials", 4), ("iters", 10)):
            invalid = deepcopy(data)
            invalid["benchmarks"][0][key] = value
            with self.assertRaises(ValueError):
                capture.validate_allocation(invalid, reference, version)
        with self.assertRaises(ValueError):
            capture.validate_allocation(data, reference, 'openjdk version "21"')

        # metadata()
        with patch.object(capture, "run", side_effect=["a" * 40 + "\n", " M foo.py\n"]), \
                patch.object(capture.subprocess, "run", return_value=mock.Mock(stdout='openjdk version "25.0.4.1"\n')), \
                patch("parchment_verify.gradle_runner.read_version_name", return_value="3.2.0"):
            meta = capture.metadata()
        self.assertEqual(meta["git_short"], "aaaaaaaa")
        self.assertTrue(meta["git_dirty"])
        self.assertEqual(meta["version_name"], "3.2.0")

        # capture() orchestrator (both matching and differing host/java warning branches) + main() happy & error paths.
        ref_full = capture.load_json(capture.BASELINE)
        with TemporaryDirectory() as tmp:
            root = Path(tmp)
            alloc_path = root / "alloc.json"
            alloc_path.write_text(json.dumps(dict(ref_full["pure_jvm_allocation_probes"], java_version="25.0.4.1")))
            host_file = root / "host.jsonl"
            host_file.write_text("placeholder")
            out_file = root / "captured.json"

            fake_meta = dict(ref_full["capture_metadata"], git_dirty=False)
            for host_os in (ref_full["capture_metadata"]["host_os"], "DifferentOS 1.0 (x86_64)"):
                fake_meta["host_os"] = host_os
                err = io.StringIO()
                with patch.object(capture, "metadata", return_value=dict(fake_meta)), \
                        patch.object(capture, "host_suite", return_value=ref_full["host_jvm_release_suite"]), \
                        patch.object(capture, "junit_verification", return_value=ref_full["junit_verification"]), \
                        patch.object(capture, "consumer_archives", return_value={"compose-native": root / "cn.aar"}), \
                        patch.object(capture, "class_index", return_value={}), \
                        patch.object(capture, "compose_metrics", side_effect=[
                            ref_full["compose_compiler_metrics"]["parchment_compose_native"],
                            ref_full["compose_compiler_metrics"]["showcase"],
                        ]), \
                        patch.object(capture, "apk_report", side_effect=[
                            ref_full["r8_release_apks"]["r8_consumer_release"],
                            ref_full["r8_release_apks"]["sample_release"],
                            ref_full["r8_release_apks"]["showcase_release"],
                        ]), \
                        patch.object(capture, "footprints", return_value=ref_full["module_footprints"]), \
                        redirect_stderr(err):
                    captured = capture.capture(root, alloc_path, host_file)
                self.assertEqual(captured["schema_version"], 1)
                if host_os != ref_full["capture_metadata"]["host_os"]:
                    self.assertIn("Warning: host_os differs", err.getvalue())

            # main() happy path writes atomically and prints summary.
            stdout = io.StringIO()
            with patch.object(capture, "capture", return_value=captured), redirect_stdout(stdout):
                rc = capture.main(["--consumer", str(root), "--allocation", str(alloc_path),
                                   "--host-suite", str(host_file), "--output", str(out_file)])
            self.assertEqual(rc, 0)
            self.assertTrue(out_file.is_file())
            self.assertIn("Captured", stdout.getvalue())

            # Bad inputs do not overwrite existing output.
            old = root / "old.json"
            old.write_text("previous capture")
            with redirect_stderr(io.StringIO()):
                for out in (old, root / "new.json", alloc_path):
                    self.assertEqual(2, capture.main([
                        "--consumer", str(root), "--host-suite", str(root / "missing.jsonl"),
                        "--allocation", str(alloc_path), "--output", str(out),
                    ]))
            self.assertEqual("previous capture", old.read_text())


if __name__ == "__main__":
    unittest.main()
