"""Compare JVM test declarations with Gradle's per-class JVM reports."""

from pathlib import Path
import tempfile
import unittest
import xml.etree.ElementTree as ET

from jvm_reports import (
    ALLOCATION_LAW_TASK,
    COMPOSE_PROJECTS,
    CORE_PROJECTS,
    selected_projects,
    verify_project,
)


BODY = "@Test fun first() {}\n    @Test fun second() {}"
RUNNER = "@RunWith(RobolectricTestRunner::class)\n"
MOSAIC = RUNNER + """@Config(sdk = [35, 36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)"""


class JvmReportsTest(unittest.TestCase):
    def setUp(self):
        self.project = Path(self.enterContext(tempfile.TemporaryDirectory()))
        self.reports = self.project / "build/test-results/testDebugUnitTest"

    def source(self, name="NameTest", body=BODY, annotations="", root="java"):
        path = self.project / f"src/test/{root}/demo/{name}.kt"
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(
            f"package demo\n\nimport org.junit.Test\n\n{annotations}\ninternal class {name} {{\n    {body}\n}}\n",
            encoding="utf-8",
        )
        return path

    def report(self, *methods, name="NameTest", status=None, **counts):
        self.reports.mkdir(parents=True, exist_ok=True)
        path = self.reports / f"TEST-demo.{name}.xml"
        summary = dict(tests=str(len(methods)), skipped="0", errors="0", failures="0")
        suite = ET.Element("testsuite", name=f"demo.{name}", **(summary | counts))
        ET.SubElement(suite, "properties")
        for index, method in enumerate(methods):
            case = ET.SubElement(suite, "testcase", name=method, classname=f"demo.{name}", time="0.001")
            if status and index == 0:
                ET.SubElement(case, status)
        ET.SubElement(suite, "system-out")
        ET.SubElement(suite, "system-err")
        ET.ElementTree(suite).write(path, encoding="utf-8", xml_declaration=True)
        return path

    def reject(self):
        with self.assertRaises(ValueError):
            verify_project(self.project)

    def test_both_kotlin_source_roots_are_counted(self):
        self.source()
        self.source("OtherTest", "@Test fun third() {}", root="kotlin")
        self.report("second", "first")
        self.report("third", name="OtherTest")
        self.assertEqual(3, verify_project(self.project))

    def test_no_source_empty_file_or_no_test_declarations_fail(self):
        self.reports.mkdir(parents=True)
        self.reject()
        path = self.source()
        path.write_text("", encoding="utf-8")
        self.reject()
        self.source(body='// @Test fun comment() {}\n    val fake = "@Test fun literal() {}"')
        self.reject()

    def test_missing_reports_or_one_missing_class_fail(self):
        self.source()
        self.reject()
        self.reports.mkdir(parents=True)
        self.reject()
        self.source("OtherTest", root="kotlin")
        self.report("first", "second")
        self.reject()

    def test_empty_missing_duplicate_extra_or_renamed_cases_fail(self):
        self.source()
        for cases in ((), ("first",), ("first", "first"), ("first", "second", "third"), ("first", "renamed")):
            with self.subTest(cases=cases):
                self.report(*cases)
                self.reject()

    def test_ignored_declarations_cannot_disappear_from_the_inventory(self):
        self.report("first")
        self.source(body="@Test fun first() {}\n    @Ignore @Test fun hidden() {}")
        self.reject()
        self.source(body="@Test fun first() {}")
        self.source("OtherTest", annotations="@org.junit.Ignore")
        self.reject()

    def test_aliased_test_import_cannot_hide_a_missing_case(self):
        self.source()
        alias = self.source("OtherTest", body="@Check fun hidden() {}")
        text = alias.read_text(encoding="utf-8").replace("import org.junit.Test", "import org.junit.Test as Check")
        alias.write_text(text, encoding="utf-8")
        self.report("first", "second")
        self.reject()

    def test_test_typealias_cannot_hide_a_missing_case(self):
        self.report("first", "second")
        for target in ("org.junit.Test", "Test"):
            with self.subTest(target=target):
                self.source(
                    annotations=f"private typealias ExtraTest = {target}",
                    body=BODY + "\n    @ExtraTest fun hidden() {}",
                )
                self.reject()

    def test_config_import_alias_cannot_hide_a_method_sdk_override(self):
        self.report("first", "second")
        self.source(
            annotations="import org.robolectric.annotation.Config as Device\n"
            + RUNNER + "@org.robolectric.annotation.Config(sdk = [36])",
            body="@Device(sdk = [35])\n    " + BODY,
        )
        self.reject()

    def test_skipped_failed_and_errored_cases_fail_even_with_zero_totals(self):
        self.source()
        for status, counter in (("skipped", "skipped"), ("failure", "failures"), ("error", "errors")):
            for count in ("1", "0"):
                with self.subTest(status=status, count=count):
                    self.report("first", "second", status=status, **{counter: count})
                    self.reject()

    def test_counts_must_be_valid_and_match_all_cases(self):
        self.source()
        for counts in (dict(tests="three"), dict(tests="3"), dict(skipped="-1"), dict(errors="1"), dict(failures="1")):
            with self.subTest(counts=counts):
                self.report("first", "second", **counts)
                self.reject()

    def test_suite_case_class_and_filename_must_agree(self):
        self.source()
        for attr in ("name", "classname"):
            with self.subTest(attr=attr):
                path = self.report("first", "second")
                text = path.read_text(encoding="utf-8")
                changed = text.replace(f'{attr}="demo.NameTest"', f'{attr}="demo.OtherTest"', 1)
                path.write_text(changed, encoding="utf-8")
                self.reject()
        self.report("first", "second").rename(self.reports / "TEST-demo.OtherTest.xml")
        self.reject()

    def test_unexpected_suite_or_unrelated_xml_cannot_be_ignored(self):
        self.source()
        self.report("first", "second")
        stale = self.report("old", name="RemovedTest")
        self.reject()
        stale.unlink()
        (self.reports / "unexpected.xml").write_text("<unexpected/>", encoding="utf-8")
        self.reject()

    def test_nested_cases_or_suites_cannot_hide_duplicate_results(self):
        self.source()
        for tag in ("testcase", "testsuite"):
            with self.subTest(tag=tag):
                path = self.report("first", "second")
                tree = ET.parse(path)
                nested = tree.find("testcase") if tag == "testcase" else ET.SubElement(tree.getroot(), tag)
                ET.SubElement(nested, "testcase", classname="demo.NameTest", name="first")
                tree.write(path)
                self.reject()

    def test_single_robolectric_sdk_uses_unsuffixed_names(self):
        self.source(annotations=RUNNER + '@Config(sdk = [36], qualifiers = "w360dp-h800dp-mdpi")')
        self.report("first", "second")
        self.assertEqual(2, verify_project(self.project))

    def test_mosaic_requires_each_method_on_both_sdks_with_only_35_suffixed(self):
        self.source(annotations=MOSAIC)
        self.report("first[35]", "second[35]", "first", "second")
        self.assertEqual(4, verify_project(self.project))
        for cases in (
            ("first", "second"), ("first[34]", "second[35]", "first", "second"),
            ("first[35]", "second[35]", "first[36]", "second[36]"),
        ):
            with self.subTest(cases=cases):
                self.report(*cases)
                self.reject()

    def test_highest_of_three_ordered_sdk_levels_is_unsuffixed(self):
        self.source(annotations=RUNNER + "@Config(sdk = [31, 33, 34])", body="@Test fun first() {}")
        self.report("first[31]", "first[33]", "first")
        self.assertEqual(3, verify_project(self.project))

    def test_missing_or_unsupported_robolectric_sdk_lists_fail(self):
        self.report("first", "second")
        for config in (
            "", '@Config(qualifiers = "mdpi")', "@Config(sdk = [])", "@Config(sdk = [0])", "@Config(sdk = [CURRENT])",
        ):
            with self.subTest(config=config):
                self.source(annotations=RUNNER + config)
                self.reject()

    def test_matching_reports_cannot_mask_duplicate_or_descending_sdk_lists(self):
        self.report("first[36]", "second[36]", "first", "second")
        for last in (36, 35):
            with self.subTest(last=last):
                self.source(annotations=RUNNER + f"@Config(sdk = [36, {last}])")
                self.reject()

    def test_method_screen_qualifier_preserves_all_class_sdks(self):
        self.source(
            annotations=MOSAIC,
            body='@Test @Config(qualifiers = "w360dp-h960dp") fun first() {}\n    @Test fun second() {}',
        )
        self.report("first[35]", "second[35]", "first", "second")
        self.assertEqual(4, verify_project(self.project))
        self.report("second[35]", "first", "second")
        self.reject()

    def test_method_level_robolectric_sdk_change_fails(self):
        self.source(annotations=RUNNER + "@Config(sdk = [36])", body="@Config(sdk = [35])\n    " + BODY)
        self.report("first", "second")
        self.reject()

    def java_source(self, annotations="", first="", second="", name="NameTest"):
        path = self.project / f"src/test/java/mobi/parchment/lint/{name}.java"
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(
            f"package demo;\n{annotations}\npublic final class {name} {{\n"
            f"  {first} @Test public void first() {{}}\n  {second} @Test public void second() {{}}\n}}",
            encoding="utf-8",
        )
        return path

    def test_java_methods_inherit_the_class_sdk_list_unless_they_replace_it(self):
        self.java_source(
            "@RunWith(RobolectricTestRunner.class) @Config(sdk = {24, 36})",
            '@Config(qualifiers = "mdpi")',
            "@Config(sdk = 35)",
        )
        self.report("first[24]", "first", "second")
        self.assertEqual(3, verify_project(self.project))
        self.report("first", "second")
        self.reject()
        self.report("first[24]", "first", "second[24]", "second")
        self.reject()

    def test_qualified_java_annotations_allow_comments_and_whitespace_between_tokens(self):
        path = self.java_source()
        path.write_text(
            "package demo;\npublic class NameTest {"
            "@org.junit. /* marker */ Test public void first() {}"
            "@ org . junit . Test public void second() {}"
            "}"
        )
        self.report("first", "second")
        self.assertEqual(2, verify_project(self.project))
        path.write_text(path.read_text().replace("@org.junit.", "@org.junit. Ignore @org.junit."))
        self.reject()

    def test_java_sdk_arrays_allow_one_trailing_comma(self):
        self.java_source("@RunWith(RobolectricTestRunner.class) @Config(sdk = {24, 36, })")
        self.report("first[24]", "first", "second[24]", "second")
        self.assertEqual(4, verify_project(self.project))
        self.java_source("@RunWith(RobolectricTestRunner.class) @Config(sdk = {24, 36,, })")
        self.reject()

    def test_default_java_runner_and_named_api_levels_match_gradle(self):
        self.java_source(
            "@RunWith(RobolectricTestRunner.class)",
            "@Config(sdk = {Build.VERSION_CODES.N, Build.VERSION_CODES.N_MR1, Build.VERSION_CODES.BAKLAVA})",
        )
        self.report("first[24]", "first[25]", "first", "second")
        self.assertEqual(4, verify_project(self.project))
        self.report("first[24]", "first[36]", "first", "second")
        self.reject()

    def test_unresolved_or_ambiguous_java_sdk_configuration_fails_closed(self):
        self.report("first", "second")
        for sdk in ("sdk = UNKNOWN", "sdk = {24, 24}", "sdk = {36, 24}", "minSdk = 23", "sdk = 35, sdk = 36"):
            with self.subTest(sdk=sdk):
                self.java_source("@RunWith(RobolectricTestRunner.class)", f"@Config({sdk})")
                self.reject()

    def test_local_compiler_reports_only_count_in_the_jvm_test_directory(self):
        self.java_source()
        self.report("first", "second")
        with self.assertRaises(ValueError):
            verify_project(self.project, task="test")
        self.reports.rename(self.reports.parent / "test")
        self.assertEqual(2, verify_project(self.project, task="test"))

    def test_only_the_lint_detector_suite_can_report_kotlin_language_parameters(self):
        self.java_source("@RunWith(Parameterized.class)", name="ParchmentLintDetectorsTest")
        for cases in (
            ("first", "second"),
            ("first[kotlin=1.9]", "second[kotlin=2.0]"),
        ):
            self.report(*cases, name="ParchmentLintDetectorsTest")
            with self.assertRaises(ValueError):
                verify_project(self.project, lint=True)
        self.report(
            "first[kotlin=1.9]", "second[kotlin=1.9]", "first[kotlin=2.0]", "second[kotlin=2.0]",
            name="ParchmentLintDetectorsTest",
        )
        self.reject()
        self.assertEqual(4, verify_project(self.project, lint=True))
        self.java_source("@RunWith(Parameterized.class)")
        with self.assertRaisesRegex(ValueError, "Unsupported"):
            verify_project(self.project, lint=True)

    def test_benchmark_scene_sdk_override_and_qualifier_inheritance_are_explicit_opt_ins(self):
        self.source(
            annotations=RUNNER + "@Config(sdk = [35, 36])",
            body='@Config(sdk = [35]) @Test fun first() {}\n    @Config(qualifiers = "mdpi") @Test fun second() {}',
        )
        self.report("first", "second[35]", "second")
        self.reject()
        self.assertEqual(3, verify_project(self.project, benchmark=True))
        self.report("first", "second")
        with self.assertRaises(ValueError):
            verify_project(self.project, benchmark=True)

    def test_host_benchmark_requires_phase14_and_excludes_only_the_opt_in_export(self):
        self.java_source()
        self.report("first", "second")
        extra = self.project / "src/phase14Test/java/demo/Extra.java"
        extra.parent.mkdir(parents=True)
        extra.write_text("package demo;\npublic class Extra { @Test public void devicePlan() {} }")
        exporter = self.project / "src/test/java/ReleaseSuiteExportTest.java"
        source = (
            "package mobi.parchment.benchmark;\npublic class ReleaseSuiteExportTest {"
            "@Test public void exportHostJvmComparativeSuiteWhenOutputPathIsProvided() {}"
        )
        exporter.write_text(source + "}")
        with self.assertRaisesRegex(ValueError, "Extra"):
            verify_project(self.project, phase14=True)
        self.report("devicePlan", name="Extra")
        self.assertEqual(3, verify_project(self.project, phase14=True))
        exporter.write_text(source + " @Test public void alsoRequired() {} }")
        with self.assertRaisesRegex(ValueError, "ReleaseSuiteExportTest"):
            verify_project(self.project, phase14=True)
        exporter.write_text(source + "}")
        extra.write_text("package demo;\npublic class Extra { @Ignore @Test public void devicePlan() {} }")
        with self.assertRaisesRegex(ValueError, "Ignored"):
            verify_project(self.project, phase14=True)

    def report_in(self, task_name, *methods, name="NameTest"):
        target = self.project / "build/test-results" / task_name
        target.mkdir(parents=True, exist_ok=True)
        path = target / f"TEST-demo.{name}.xml"
        suite = ET.Element("testsuite", name=f"demo.{name}", tests=str(len(methods)), skipped="0", errors="0", failures="0")
        ET.SubElement(suite, "properties")
        for method in methods:
            ET.SubElement(suite, "testcase", name=method, classname=f"demo.{name}", time="0.001")
        ET.ElementTree(suite).write(path, encoding="utf-8", xml_declaration=True)
        return path

    def test_disjoint_union_with_allocation_laws_requires_exact_partition(self):
        self.source("UnitTest", "@Test fun one() {}\n    @Test fun two() {}")
        self.source("AllocTest", "@Test fun zeroAlloc() {}\n    @Test fun canary() {}")
        self.report_in("testDebugUnitTest", "one", "two", name="UnitTest")
        # Missing allocation laws task reports fails.
        with self.assertRaisesRegex(ValueError, "Missing JVM test reports"):
            verify_project(self.project, extra_tasks=(ALLOCATION_LAW_TASK,))
        # Valid disjoint partition passes.
        alloc_report = self.report_in(ALLOCATION_LAW_TASK, "zeroAlloc", "canary", name="AllocTest")
        self.assertEqual(4, verify_project(self.project, extra_tasks=(ALLOCATION_LAW_TASK,)))
        # Duplicating a class in both tasks fails closed.
        dup = self.report_in("testDebugUnitTest", "zeroAlloc", "canary", name="AllocTest")
        with self.assertRaisesRegex(ValueError, "Duplicate JVM test suite"):
            verify_project(self.project, extra_tasks=(ALLOCATION_LAW_TASK,))
        dup.unlink()
        # Removing a case from the isolated suite fails closed.
        alloc_report.unlink()
        self.report_in(ALLOCATION_LAW_TASK, "zeroAlloc", name="AllocTest")
        with self.assertRaisesRegex(ValueError, "mismatch"):
            verify_project(self.project, extra_tasks=(ALLOCATION_LAW_TASK,))

    def test_selected_projects_partitions_core_and_compose_cleanly(self):
        self.assertEqual(CORE_PROJECTS, selected_projects(core=True))
        self.assertEqual(COMPOSE_PROJECTS, selected_projects(compose=True))
        self.assertEqual(set(CORE_PROJECTS) | set(COMPOSE_PROJECTS), set(selected_projects(host=True)))
        self.assertEqual(set(), set(CORE_PROJECTS) & set(COMPOSE_PROJECTS))
