# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Checks that the after-R8 report attributes only measured, mapped classes."""
from contextlib import redirect_stderr
from copy import deepcopy
import hashlib
import io
from pathlib import Path
import struct
from tempfile import TemporaryDirectory
import sys
import unittest
from unittest.mock import patch
from zipfile import ZIP_DEFLATED, ZIP_STORED, ZipFile

sys.path.insert(0, str(Path(__file__).resolve().parent))
import capture_baseline as capture  # noqa: E402
from verify_r8_consumers import ARTIFACTS, VERSION  # noqa: E402


def zip_bytes(entries, compression=ZIP_STORED):
    data = io.BytesIO()
    with ZipFile(data, "w", compression) as archive:
        for name, content in entries.items():
            archive.writestr(name, content)
    return data.getvalue()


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
        return zip_bytes({"classes.jar": jar, "proguard.txt": b"rules", "R.txt": resource}, compression)

    def test_same_release_payload_accepts_repacked_aar_and_inner_jar(self):
        self.assertNotEqual(self.project["library"].read_bytes(), self.staged["library"].read_bytes())
        self.assertEqual(self.staged, capture.consumer_archives(self.consumer))

    def test_consistently_wrong_fixture_version_is_rejected(self):
        for path in self.staged.values():
            path.parent.rename(path.parent.with_name("3.2.0"))
        with self.assertRaises(ValueError):
            capture.consumer_archives(self.consumer)

    def test_mislabeled_archive_is_rejected(self):
        path = self.staged["library"]
        path.rename(path.with_name("parchment-3.2.0.aar"))
        with self.assertRaises(ValueError):
            capture.consumer_archives(self.consumer)

    def test_two_staged_versions_are_ambiguous(self):
        extra = self.repo / "parchment/old/parchment-old.aar"
        extra.parent.mkdir()
        extra.write_bytes(self.aar("library"))
        with self.assertRaises(ValueError):
            capture.consumer_archives(self.consumer)

    def test_changed_class_body_or_resource_with_unchanged_class_inventory_is_rejected(self):
        for change in ({"code": b"old"}, {"resource": b"old"}):
            self.staged["compose-native"].write_bytes(self.aar("compose-native", **change))
            with self.subTest(change=change), self.assertRaisesRegex(ValueError, "compose-native"):
                capture.consumer_archives(self.consumer)

    def test_missing_project_output_is_rejected(self):
        self.project["recyclerview"].unlink()
        with self.assertRaises((OSError, ValueError)):
            capture.consumer_archives(self.consumer)

    def test_outdated_consumer_rules_are_rejected_even_if_both_archives_match(self):
        (self.root / "adpf/consumer-rules.pro").write_bytes(b"new rules")
        with self.assertRaisesRegex(ValueError, "adpf"):
            capture.consumer_archives(self.consumer)

    def test_checkout_edits_after_staging_cannot_relabel_stale_release_archives(self):
        for source in ("library/src/main/java/Foo.java", "compose-native/src/main/java/Foo.kt"):
            path = self.root / source
            path.write_bytes(b"class Foo { }")
            with self.subTest(source=source), self.assertRaisesRegex(ValueError, path.name):
                capture.consumer_archives(self.consumer)
            path.write_bytes(b"class Foo {}")

    def test_missing_staged_source_jar_is_rejected(self):
        staged = self.staged["adpf"]
        staged.with_name(staged.stem + "-sources.jar").unlink()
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
        def dex(map_id):
            header = bytearray(112)
            header[:8] = b"dex\n039\0"
            marker = f'~~R8{{"pg-map-id":"{map_id}"}}'.encode()
            struct.pack_into("<III", header, 32, 112 + len(marker), 112, 0x12345678)
            struct.pack_into("<I", header, 88, 2)
            struct.pack_into("<I", header, 96, 2)
            return header + marker

        self.apk.write_bytes(zip_bytes({"classes.dex": dex(self.map_id), "classes2.dex": dex(second_id)}))

    def report(self):
        return capture.apk_report(self.project, {"mobi.parchment.engine.Table": "library",
                                                 "mobi.parchment.engine.Index": "library"}, "r8_consumer_app")

    def test_every_dex_must_match_mapping_id(self):
        self.assertEqual(90, self.report()["parchment_library_dex_bytes"])
        self.write_apk("b" * 64)
        with self.assertRaises(ValueError):
            self.report()

    def test_mapping_contents_must_match_hash(self):
        self.mapping.write_text(self.mapping.read_text().replace("androidx.other", "androidx.stale"))
        with self.assertRaises(ValueError):
            self.report()

    def test_mapping_outside_hashed_body_cannot_supply_an_apk_owner(self):
        first, rest = self.body.split("\n", 1)
        self.write_mapping(rest)
        self.mapping.write_text(first + "\n" + self.mapping.read_text())
        with self.assertRaises(ValueError):
            self.report()

    def test_missing_or_duplicated_mapping_identity_is_rejected(self):
        mapping = self.mapping.read_text()
        header = mapping.splitlines(keepends=True)[0]
        for bad in (self.body, mapping.removeprefix(header), header + mapping):
            self.mapping.write_text(bad)
            with self.subTest(bad=bad), self.assertRaises(ValueError):
                self.report()

    def test_unknown_library_or_application_sources_cannot_hide_among_third_parties(self):
        for old, new in (("engine.Index", "engine.OldIndex"), ("r8.Activity", "r8.OldActivity")):
            self.write_mapping(self.body.replace(old, new))
            with self.subTest(new=new), self.assertRaisesRegex(ValueError, new):
                self.report()

    def test_missing_release_application_classes_are_rejected(self):
        (self.kotlin / "probe/r8/Activity.class").unlink()
        with self.assertRaises(ValueError):
            self.report()

    def test_a_generated_resource_cannot_substitute_for_the_application(self):
        activity = "probe.r8.Activity$$ExternalSyntheticLambda0"
        self.write_mapping(self.body.replace(activity, "mobi.parchment.R"))
        with self.assertRaises(ValueError):
            self.report()

    def test_java_and_kotlin_release_inputs_include_historical_engine_probe(self):
        java = self.project / "build/intermediates/javac/release/compileReleaseJavaWithJavac/classes"
        (java / "mobi/parchment/engine").mkdir(parents=True)
        (java / "mobi/parchment/engine/R8GeometrySpiProbe.class").touch()
        self.write_mapping(self.body.replace("androidx.other.Kt", "mobi.parchment.engine.R8GeometrySpiProbe"))
        self.assertEqual(120, self.report()["parchment_library_dex_bytes"])


class CaptureTest(unittest.TestCase):
    def test_retained_class_sizes_are_not_package_rollups_or_reference_counts(self):
        index = {"mobi.parchment.engine.Index": "library", "mobi.parchment.compose.Item": "compose"}
        mapping = """
mobi.parchment.engine.Index -> obf.a:
    1:1:int index(int):1:1 -> x
mobi.parchment.compose.Item$$ExternalSyntheticLambda0 -> obf.b:
mobi.parchment.sample.FeedActivity -> obf.c:
"""
        packages = """
P d 25 28 600 <TOTAL>
P d 25 28 600 obf
C d 9 12 150 obf.a
M d 1 1 40 obf.a int x(int)
C d 4 4 50 obf.b
C d 7 7 300 obf.c
C d 5 5 100 androidx.other.Kt
"""
        actual = capture.attribute_dex(packages, mapping, index)
        self.assertEqual(200, actual["parchment_library_dex_bytes"])
        self.assertEqual(13, actual["parchment_library_defined_methods"])
        self.assertEqual(2, actual["parchment_library_defined_classes"])
        self.assertEqual(4, actual["apk_defined_classes"])
        self.assertEqual(25, actual["apk_defined_methods"])

    def test_missing_mapping_and_incomplete_class_dump_fail_closed(self):
        for mapped, sizes in [
            ("", "C d 4 4 44 obf.a"),
            ("mobi.parchment.view.V -> obf.a:", "C d 4 4 44 obf.b"),
            ("mobi.parchment.view.V -> obf.a:", "P d 4 4 44 <TOTAL>"),
            ("mobi.parchment.view.V -> obf.a:", "C d 4 4 44 obf.a\nC d 4 4 44 obf.a"),
        ]:
            with self.subTest(mapped=mapped, sizes=sizes), self.assertRaises(ValueError):
                capture.attribute_dex(sizes, mapped, {"mobi.parchment.view.V": "library"})

    def test_old_and_moved_engine_probes_use_the_same_attribution(self):
        for owner in ("mobi.parchment.widget.adapterview.R8GeometrySpiProbe",
                      "mobi.parchment.engine.R8PatternSpiProbe"):
            result = capture.attribute_dex(
                "C d 2 3 70 a\nC d 1 2 90 b",
                f"{owner}$Ratios -> a:\nmobi.parchment.widget.adapterview.Card -> b:",
                {"mobi.parchment.widget.adapterview.Card": "library"},
            )
            self.assertEqual(160, result["by_module"]["library"]["dex_bytes"])

    def test_jar_metrics_preserve_unavailable_dex(self):
        self.assertIsNone(capture.dex_totals([])["dex_methods"])
        self.assertIsNone(capture.dex_totals([])["dex_bytes"])

    def test_ambiguous_malformed_or_partial_dex_cannot_reduce_attribution(self):
        mapping = "mobi.parchment.engine.Index -> a:\n"
        index = {"mobi.parchment.engine.Index": "library"}
        valid = "C d 2 3 70 a"
        for sizes, mapped in [
            (valid, mapping + "androidx.other.Kt -> a:\n"),
            (valid + "\nC d 1 1 10 b", mapping),
            (valid + "\nC d 1 1", mapping),
            ("P d 4 4 80 <TOTAL>\n" + valid, mapping),
            ("C d 1 1 -10 a", mapping),
        ]:
            with self.subTest(sizes=sizes, mapped=mapped), self.assertRaises(ValueError):
                capture.attribute_dex(sizes, mapped, index)

    def test_sample_uses_compiled_class_owners_even_outside_the_application_id(self):
        result = capture.attribute_dex(
            "P d 5 5 180 <TOTAL>\n"
            "C d 2 2 30 a\nC d 1 1 40 b\nC d 1 1 50 c\nC d 1 1 60 d",
            "mobi.parchment.engine.Index -> a:\n"
            "mobi.parchment.MenuActivity -> b:\n"
            "mobi.parchment.ui.Row$$ExternalSyntheticLambda0 -> c:\n"
            "mobi.parchment.R$styleable -> d:",
            {"mobi.parchment.engine.Index": "library"},
            app="sample_app",
            app_classes={"mobi.parchment.MenuActivity", "mobi.parchment.ui.Row"},
        )
        self.assertEqual(30, result["parchment_library_dex_bytes"])
        self.assertEqual(150, result["by_module"]["sample_app"]["dex_bytes"])
        self.assertEqual(180, result["parchment_namespace_dex_bytes"])

    def test_near_name_and_app_classes_are_not_charged_to_library(self):
        result = capture.attribute_dex(
            "C d 2 2 30 a\nC d 1 1 40 b\nC d 1 1 50 c\nC d 1 1 60 d",
            "mobi.parchment.engine.Index -> a:\n"
            "mobi.parchment.engine.Index$Unrelated -> b:\n"
            "mobi.parchment.engine.R8PatternSpiProbeOther -> c:\n"
            "mobi.parchment.sample.FeedActivity -> d:",
            {"mobi.parchment.engine.Index": "library"},
        )
        self.assertEqual(30, result["parchment_library_dex_bytes"])
        self.assertEqual(180, result["parchment_namespace_dex_bytes"])
        self.assertFalse(result["by_module"]["sample_app"]["is_parchment_library"])

    def test_allocation_java_and_probe_inventory_must_match(self):
        reference = capture.load_json(capture.BASELINE)["pure_jvm_allocation_probes"]
        data = dict(reference, java_version="25.0.4.1")
        version = 'openjdk version "25.0.4.1" 2026-08-18'
        capture.validate_allocation(data, reference, version)
        for key, value in (("name", "other"), ("trials", 4), ("iters", 10)):
            invalid = deepcopy(data)
            invalid["benchmarks"][0][key] = value
            with self.subTest(key=key), self.assertRaises(ValueError):
                capture.validate_allocation(invalid, reference, version)
        with self.assertRaises(ValueError):
            capture.validate_allocation(data, reference, 'openjdk version "21"')

    def test_duplicate_host_pair_is_rejected_even_if_counts_match(self):
        import suite
        plan = suite.build_execution_plan(
            tracks=("candidate", "recycler-control"), workloads=suite.WORKLOADS,
            iterations=5, include_release_axes=True)
        for row in plan:
            row["artifactTrack"] = row.pop("track")
        capture.validate_plan(plan)
        plan[4:6] = plan[:2]
        with self.assertRaises(ValueError):
            capture.validate_plan(plan)

    def test_junit_must_include_real_cases_and_consistent_counts(self):
        with TemporaryDirectory() as tmp:
            folder = Path(tmp)
            report = folder / "TEST-perf.Test.xml"
            xml = ('<testsuite name="perf.Test" tests="1" failures="0" errors="0" skipped="0" '
                   'time="0.5"><testcase name="work" classname="perf.Test"/></testsuite>')
            report.write_text(xml)
            self.assertEqual(1, capture.junit_group(folder, {"perf.Test"})["perf.Test"]["tests"])
            with self.assertRaises(ValueError):
                capture.junit_group(folder, {"perf.Unknown"})
            for bad in (xml.replace('tests="1"', 'tests="2"'),
                        xml.replace('/></testsuite>', '><failure/></testcase></testsuite>'),
                        xml.replace('time="0.5"', 'time="NaN"')):
                report.write_text(bad)
                with self.assertRaises(ValueError):
                    capture.junit_group(folder, {"perf.Test"})

    def test_release_apk_requires_complete_totals_mapping_and_module_ownership(self):
        dump = ("P d 3 3 120 <TOTAL>\nC d 1 1 50 a\nC d 1 1 30 b\nC d 1 1 40 c")
        mapping = ("mobi.parchment.engine.Table -> a:\n"
                   "mobi.parchment.R$styleable -> b:\nprobe.r8.Activity -> c:")
        index = {"mobi.parchment.engine.Table": "library"}
        result = capture.attribute_dex(dump, mapping, index, "r8_consumer_app")
        self.assertEqual(50, result["parchment_library_dex_bytes"])
        self.assertEqual(80, result["parchment_namespace_dex_bytes"])
        self.assertEqual(70, result["by_module"]["r8_consumer_app"]["dex_bytes"])
        for bad in (dump.split("\n", 1)[1], dump.replace("40 c", "40 other.unmapped.Kt")):
            with self.assertRaises(ValueError):
                capture.attribute_dex(bad, mapping, index, "r8_consumer_app")

    def test_mixed_compose_reports_cannot_claim_release_coverage(self):
        with TemporaryDirectory() as tmp:
            root = Path(tmp)
            (root / "release").mkdir()
            module = root / "release/showcase-module.json"
            classes, composables = root / "showcase-classes.txt", root / "showcase-composables.txt"
            module.write_text('{"totalClasses":1,"totalComposables":2}')
            self.assertEqual(1, capture.compiler_module(root, (classes,), (composables,),
                                                        1, 2)["totalClasses"])
            for files, count in [((root / "test-classes.txt",), 1), ((classes,), 2),
                                 ((classes, root / "test-classes.txt"), 1)]:
                with self.subTest(files=files, count=count), self.assertRaises(ValueError):
                    capture.compiler_module(root, files, (composables,), count, 2)
            module.replace(root / "showcase-module.json")
            with self.assertRaises(ValueError):
                capture.compiler_module(root, (classes,), (composables,), 1, 2)

    def test_bad_inputs_do_not_overwrite_reference_or_partial_report(self):
        with TemporaryDirectory() as tmp, redirect_stderr(io.StringIO()):
            root = Path(tmp)
            old = root / "old.json"
            old.write_text("previous capture")
            for out in (old, root / "new.json", root / "input.json"):
                self.assertEqual(2, capture.main([
                    "--consumer", str(root), "--host-suite", str(root / "suite.jsonl"),
                    "--allocation", str(root / "input.json"), "--output", str(out)]))
            self.assertEqual("previous capture", old.read_text())
            self.assertEqual([old], list(root.iterdir()))


if __name__ == "__main__":
    unittest.main()
