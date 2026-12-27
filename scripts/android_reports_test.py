from pathlib import Path
import tempfile
import unittest
import xml.etree.ElementTree as ET

from android_reports import (
    _annotation_chains,
    _class_scopes,
    discover_tests,
    expected_tests,
    merge_reports,
    strip_comments_and_strings,
)


class DeviceReportTest(unittest.TestCase):
    def setUp(self):
        work = tempfile.TemporaryDirectory()
        self.addCleanup(work.cleanup)
        self.root = Path(work.name)
        self.setup_source(
            "library",
            "One.java",
            """
            // @Test public void commentedOutLine() {}
            /* @Test public void commentedOutBlock() {} */
            private static final String FAKE = "@Test public void inString() {}";
            private static final String BLOCK = \"\"\"
                @Test public void inTextBlock() {}
            \"\"\";
            @Test
            @SdkSuppress(minSdkVersion = 35)
            public void
                    firstTest() {}
            @Test public final void secondTest() {}
            @Test public void thirdTest() {}
            @Test public void fourthTest() {}
            """,
        )
        self.setup_source(
            "adpf",
            "AdpfInstrumentedTest.java",
            "@Test public void adpfApiContract() {}",
        )
        self.setup_source(
            "examples/compose",
            "Shelf.kt",
            """
            /* outer /* @Test fun `nested comment`() {} */ still comment */
            private val fake = "@Test fun `in string`() {}"
            private val raw = \"\"\"@Test fun `in raw`() {}\"\"\"
            @Test fun reattach() {}
            @Test fun `restores checked items`() {}
            """,
        )
        self.setup_source(
            "examples/compose/starter",
            "StarterActivityTest.kt",
            "@Test fun restoresSelection() {}",
        )
        self.setup_source(
            "examples/compose/showcase",
            "ShowcaseScreensTest.kt",
            "@Test fun g1SocialMoveDeleteReactAndEngineSwitch() {}",
        )
        self.first = self.setup_report(1, "library", "One", [("firstTest", False)], wrapper="testsuite")
        self.second = self.setup_report(2, "library", "One", [("secondTest", False)], wrapper="testsuites")
        self.third = self.setup_report(3, "library", "One", [("thirdTest", False)], wrapper="testsuite")
        self.fourth = self.setup_report(4, "library", "One", [("fourthTest", False)], wrapper="testsuite")
        self.adpf = self.setup_report(1, "adpf", "AdpfInstrumentedTest", [("adpfApiContract", False)])
        self.compose_zero = self.setup_report(
            0,
            "compose",
            "Shelf",
            [("reattach", False)],
            wrapper="testsuite",
        )
        self.compose_five = self.setup_report(
            5,
            "compose",
            "Shelf",
            [("restores checked items", False)],
            wrapper="testsuite",
        )
        self.starter = self.setup_report(0, "starter", "StarterActivityTest", [("restoresSelection", False)])
        self.showcase = self.setup_report(
            5, "showcase", "ShowcaseScreensTest", [("g1SocialMoveDeleteReactAndEngineSwitch", False)]
        )

    def setup_source(self, project, filename, body, *, class_annotations=""):
        path = self.root / project / "src/androidTest/java" / filename
        path.parent.mkdir(parents=True, exist_ok=True)
        semicolon = ";" if path.suffix == ".java" else ""
        path.write_text(
            f"package demo{semicolon}\n{class_annotations}\nclass {path.stem} {{\n{body}\n}}\n",
            encoding="utf-8",
        )
        return path

    def setup_report(self, shard, project, name, cases, *, wrapper="testsuite", filename="TEST-emulator.xml"):
        path = self.root / "reports" / f"device-xml-{shard}" / project / filename
        path.parent.mkdir(parents=True, exist_ok=True)
        total = len(cases)
        skipped = sum(1 for _, is_skipped in cases if is_skipped)
        counts = f'tests="{total}" failures="0" errors="0" skipped="{skipped}"'
        case_lines = []
        for method, is_skipped in cases:
            if is_skipped:
                case_lines.append(
                    f'  <testcase name="{method}" classname="demo.{name}"><skipped /></testcase>'
                )
            else:
                case_lines.append(f'  <testcase name="{method}" classname="demo.{name}" />')
        suite_xml = f'<testsuite name="demo.{name}" {counts}>\n' + "\n".join(case_lines) + "\n</testsuite>"
        if wrapper == "testsuites":
            content = f"<testsuites {counts}>\n{suite_xml}\n</testsuites>\n"
        else:
            content = f'<?xml version="1.0" encoding="UTF-8"?>\n{suite_xml}\n'
        path.write_text(content, encoding="utf-8")
        return path

    def merge(self):
        return merge_reports(self.root, self.root / "reports")

    def test_accepts_both_testsuite_and_testsuites_roots_and_kotlin_backticks(self):
        result = self.merge()
        self.assertEqual("9", result.get("tests"))
        self.assertEqual("0", result.get("skipped"))
        self.assertEqual("0", result.get("failures"))
        self.assertEqual("0", result.get("errors"))
        self.assertEqual(
            [
                "firstTest",
                "secondTest",
                "thirdTest",
                "fourthTest",
                "adpfApiContract",
                "reattach",
                "restores checked items",
                "restoresSelection",
                "g1SocialMoveDeleteReactAndEngineSwitch",
            ],
            [case.get("name") for case in result.iter("testcase")],
        )

    def test_testsuites_without_root_summary_attributes_still_validates_inner_suites(self):
        self.second.write_text(
            '<testsuites><testsuite name="demo.One" tests="1" failures="0" errors="0" skipped="0">'
            '<testcase name="secondTest" classname="demo.One" /></testsuite></testsuites>',
            encoding="utf-8",
        )
        result = self.merge()
        self.assertEqual("9", result.get("tests"))

    def test_comments_and_string_literals_are_stripped_before_discovery(self):
        stripped_java = strip_comments_and_strings(
            'String a = "@Test \\"escaped\\""; // @Test\n/* @Test */\nchar c = \'@\';\n@Test public void real() {}',
            is_kotlin=False,
        )
        self.assertEqual(1, stripped_java.count("@Test"))
        stripped_kt = strip_comments_and_strings(
            '/* outer /* @Test */ @Test */\nval s = """@Test"""\n@Test fun `real name`() {}',
            is_kotlin=True,
        )
        self.assertEqual(1, stripped_kt.count("@Test"))
        self.assertIn("`real name`", stripped_kt)

    def test_ignore_annotations_are_tracked_honestly_across_method_and_class_levels(self):
        self.setup_source(
            "library",
            "IgnoredCases.java",
            """
            @Ignore("tracked bug (see #42)")
            @Test
            public void ignoredBefore() {}

            @Test
            @org.junit.Ignore
            public void ignoredAfter() {}

            @Test
            public void activeNeighbor() {}
            """,
        )
        self.setup_source(
            "library",
            "IgnoredSuite.java",
            "@Test public void classIgnoredMethod() {}",
            class_annotations='@Ignore("whole suite disabled")',
        )
        spec = discover_tests(self.root / "library")
        self.assertEqual(
            {
                "demo.One#firstTest",
                "demo.One#secondTest",
                "demo.One#thirdTest",
                "demo.One#fourthTest",
                "demo.IgnoredCases#activeNeighbor",
            },
            spec.active,
        )
        self.assertEqual(
            {
                "demo.IgnoredCases#ignoredBefore",
                "demo.IgnoredCases#ignoredAfter",
                "demo.IgnoredSuite#classIgnoredMethod",
            },
            spec.ignored,
        )

        self.setup_report(
            1,
            "library",
            "IgnoredCases",
            [("ignoredBefore", True), ("ignoredAfter", True), ("activeNeighbor", False)],
            wrapper="testsuite",
            filename="TEST-ignored-cases.xml",
        )
        self.setup_report(
            1,
            "library",
            "IgnoredSuite",
            [("classIgnoredMethod", True)],
            wrapper="testsuites",
            filename="TEST-ignored-suite.xml",
        )
        result = self.merge()
        self.assertEqual("13", result.get("tests"))
        self.assertEqual("3", result.get("skipped"))

        # Omitting an @Ignore test from XML is fatal.
        (self.root / "reports/device-xml-1/library/TEST-ignored-suite.xml").unlink()
        with self.assertRaisesRegex(ValueError, "classIgnoredMethod"):
            self.merge()

        # Reporting an @Ignore test as passed instead of skipped is fatal.
        self.setup_report(
            1,
            "library",
            "IgnoredSuite",
            [("classIgnoredMethod", False)],
            wrapper="testsuite",
            filename="TEST-ignored-suite.xml",
        )
        with self.assertRaisesRegex(ValueError, "classIgnoredMethod"):
            self.merge()

    def test_missing_shard_or_missing_consumer_report_is_fatal(self):
        for file in (self.first, self.second, self.third, self.fourth, self.adpf, self.compose_zero, self.compose_five):
            with self.subTest(file=file):
                content = file.read_bytes()
                file.unlink()
                with self.assertRaises(ValueError):
                    self.merge()
                file.write_bytes(content)

    def test_compose_reports_require_both_shards_zero_and_five_without_duplicates_or_misplacement(self):
        self.compose_five.unlink()
        with self.assertRaisesRegex(ValueError, "Missing reports under .*device-xml-5/compose"):
            self.merge()

        # Putting both compose cases on shard 0 cannot satisfy shard 5.
        self.setup_report(0, "compose", "Shelf", [("reattach", False), ("restores checked items", False)])
        with self.assertRaisesRegex(ValueError, "Missing reports under .*device-xml-5/compose"):
            self.merge()

        # Restoring shard 5 with duplicate case fails.
        self.compose_five = self.setup_report(5, "compose", "Shelf", [("restores checked items", False)])
        with self.assertRaisesRegex(ValueError, "Duplicate result for demo.Shelf#restores checked items"):
            self.merge()

        # Clean shard 0 + shard 5 passes, but stray shard 2 compose fails.
        self.compose_zero = self.setup_report(0, "compose", "Shelf", [("reattach", False)])
        self.merge()
        stray = self.setup_report(2, "compose", "Shelf", [("reattach", False)])
        with self.assertRaisesRegex(ValueError, "Unexpected XML"):
            self.merge()
        stray.unlink()

    def test_library_on_shard_zero_or_five_is_rejected_as_stray(self):
        for bad_shard in (0, 5):
            with self.subTest(bad_shard=bad_shard):
                stray = self.setup_report(bad_shard, "library", "One", [("firstTest", False)])
                with self.assertRaisesRegex(ValueError, "Unexpected XML"):
                    self.merge()
                stray.unlink()

    def test_adpf_report_is_required_on_shard_one_and_cannot_move_duplicate_or_skip(self):
        self.adpf.unlink()
        with self.assertRaisesRegex(ValueError, "Missing reports under .*device-xml-1/adpf"):
            self.merge()

        # Putting the ADPF XML on shard 0 cannot satisfy shard 1.
        shard0_adpf = self.setup_report(0, "adpf", "AdpfInstrumentedTest", [("adpfApiContract", False)])
        with self.assertRaisesRegex(ValueError, "Missing reports under .*device-xml-1/adpf"):
            self.merge()
        shard0_adpf.unlink()

        # Restoring shard 1 while keeping an extra shard 0 report fails.
        self.adpf = self.setup_report(1, "adpf", "AdpfInstrumentedTest", [("adpfApiContract", False)])
        shard0_extra = self.setup_report(0, "adpf", "AdpfInstrumentedTest", [("adpfApiContract", False)])
        with self.assertRaisesRegex(ValueError, "Unexpected XML"):
            self.merge()
        shard0_extra.unlink()

        # Skipped ADPF test does not count as a pass.
        self.setup_report(1, "adpf", "AdpfInstrumentedTest", [("adpfApiContract", True)])
        with self.assertRaisesRegex(ValueError, "adpf active mismatch: missing .*adpfApiContract"):
            self.merge()

    def test_count_only_comparisons_cannot_mask_duplicates_or_omissions(self):
        original = self.second.read_text(encoding="utf-8")
        for method in ("firstTest", "renamed"):
            with self.subTest(method=method), self.assertRaises(ValueError):
                self.second.write_text(original.replace("secondTest", method), encoding="utf-8")
                self.merge()

    def test_starter_report_is_required_on_shard_zero(self):
        self.starter.unlink()
        with self.assertRaisesRegex(ValueError, "Missing reports under .*device-xml-0/starter"):
            self.merge()

    def test_starter_report_on_shard_one_cannot_substitute_for_shard_zero(self):
        self.starter.unlink()
        self.setup_report(1, "starter", "StarterActivityTest", [("restoresSelection", False)])
        with self.assertRaisesRegex(ValueError, "Missing reports under .*device-xml-0/starter"):
            self.merge()

    def test_extra_starter_report_on_shard_one_fails_verification(self):
        self.setup_report(1, "starter", "StarterActivityTest", [("restoresSelection", False)])
        with self.assertRaisesRegex(ValueError, "Unexpected XML"):
            self.merge()

    def test_duplicate_starter_case_fails_verification(self):
        self.setup_report(
            0, "starter", "StarterActivityTest", [("restoresSelection", False)], filename="TEST-other.xml"
        )
        with self.assertRaisesRegex(ValueError, "Duplicate result for demo.StarterActivityTest#restoresSelection"):
            self.merge()

    def test_skipped_starter_case_does_not_count_as_a_pass(self):
        self.setup_report(0, "starter", "StarterActivityTest", [("restoresSelection", True)])
        with self.assertRaisesRegex(ValueError, "starter active mismatch: missing .*restoresSelection"):
            self.merge()

    def test_stale_starter_case_does_not_cover_a_new_declaration(self):
        self.setup_report(0, "starter", "StarterActivityTest", [("oldName", False)])
        with self.assertRaisesRegex(ValueError, "starter active mismatch: missing .*restoresSelection.*extra .*oldName"):
            self.merge()

    def test_showcase_report_is_required_on_shard_five_and_cannot_move_duplicate_or_skip(self):
        self.showcase.unlink()
        with self.assertRaisesRegex(ValueError, "Missing reports under .*device-xml-5/showcase"):
            self.merge()

        # Putting the showcase XML on shard 0 cannot satisfy shard 5.
        shard0_showcase = self.setup_report(
            0, "showcase", "ShowcaseScreensTest", [("g1SocialMoveDeleteReactAndEngineSwitch", False)]
        )
        with self.assertRaisesRegex(ValueError, "Missing reports under .*device-xml-5/showcase"):
            self.merge()
        shard0_showcase.unlink()

        # Restoring shard 5 while keeping an extra shard 0 report fails.
        self.showcase = self.setup_report(
            5, "showcase", "ShowcaseScreensTest", [("g1SocialMoveDeleteReactAndEngineSwitch", False)]
        )
        shard0_extra = self.setup_report(
            0, "showcase", "ShowcaseScreensTest", [("g1SocialMoveDeleteReactAndEngineSwitch", False)]
        )
        with self.assertRaisesRegex(ValueError, "Unexpected XML"):
            self.merge()
        shard0_extra.unlink()

        # Duplicate showcase case fails.
        dup = self.setup_report(
            5,
            "showcase",
            "ShowcaseScreensTest",
            [("g1SocialMoveDeleteReactAndEngineSwitch", False)],
            filename="TEST-other.xml",
        )
        with self.assertRaisesRegex(
            ValueError, "Duplicate result for demo.ShowcaseScreensTest#g1SocialMoveDeleteReactAndEngineSwitch"
        ):
            self.merge()
        dup.unlink()

        # Skipped showcase case does not count as a pass.
        self.setup_report(
            5, "showcase", "ShowcaseScreensTest", [("g1SocialMoveDeleteReactAndEngineSwitch", True)]
        )
        with self.assertRaisesRegex(
            ValueError, "showcase active mismatch: missing .*g1SocialMoveDeleteReactAndEngineSwitch"
        ):
            self.merge()

        # Stale showcase case does not cover a declared method.
        self.setup_report(5, "showcase", "ShowcaseScreensTest", [("oldShowcaseTest", False)])
        with self.assertRaisesRegex(
            ValueError,
            "showcase active mismatch: missing .*g1SocialMoveDeleteReactAndEngineSwitch.*extra .*oldShowcaseTest",
        ):
            self.merge()

    def test_inconsistent_skipped_failed_empty_or_malformed_reports_are_fatal(self):
        original = self.first.read_text(encoding="utf-8")
        for invalid in (
            "",
            "<other/>",
            "<testsuites/>",
            '<testsuites tests="0" failures="0" errors="0" skipped="0" />',
            '<testsuite name="demo.One" tests="0" failures="0" errors="0" skipped="0" />',
            original.replace('tests="1"', 'tests="0"', 1),
            original.replace('errors="0"', 'errors="1"'),
            original.replace('skipped="0"', 'skipped="1"'),
            original.replace('failures="0"', 'failures="1"'),
            original.replace('skipped="0"', ""),
            original.replace(" />", "><skipped /></testcase>"),
            original.replace('skipped="0"', 'skipped="1"').replace(" />", "><skipped /></testcase>"),
            *(
                original.replace(" />", f"><{element}/></testcase>")
                for element in ("error", "failure")
            ),
        ):
            with self.subTest(report=invalid), self.assertRaises((ValueError, ET.ParseError)):
                self.first.write_text(invalid, encoding="utf-8")
                self.merge()

    def test_stray_xml_outside_configured_shards_is_fatal(self):
        stray = self.root / "reports/device-xml-6/library/TEST-stray.xml"
        stray.parent.mkdir(parents=True, exist_ok=True)
        stray.write_text("<testsuite/>", encoding="utf-8")
        with self.assertRaisesRegex(ValueError, "Unexpected XML"):
            self.merge()

    def test_source_changes_and_unsupported_declarations_are_not_silently_ignored(self):
        self.setup_source("library", "New.java", "@Test public void omitted() {}")
        with self.assertRaisesRegex(ValueError, "omitted"):
            self.merge()

        new_java = self.setup_source("library", "New.java", "@Test protected Object unsupported() {}")
        with self.assertRaisesRegex(ValueError, "New.java"):
            expected_tests(self.root / "library")
        new_java.unlink()

        self.setup_source("library", "PrivateKt.kt", "@Test private fun hidden() {}")
        with self.assertRaisesRegex(ValueError, "PrivateKt.kt"):
            expected_tests(self.root / "library")

    def test_lexer_handles_kotlin_backtick_apostrophe_raw_string_quotes_and_block_comments(self):
        kt_source = (
            'val quoted = """say "hi""""\n'
            "@Test fun `doesn't crash`() {}\n"
            'val after = "@Test fun `fake`() {}"\n'
        )
        kt_file = self.setup_source("library", "LexerKt.kt", kt_source)
        self.addCleanup(kt_file.unlink)
        java_file = self.setup_source(
            "library",
            "CommentToken.java",
            "@Test/*note*/public void adjacentBlockComment() {}",
        )
        self.addCleanup(java_file.unlink)
        discovered = expected_tests(self.root / "library")
        self.assertIn("demo.LexerKt#doesn't crash", discovered)
        self.assertNotIn("demo.LexerKt#fake", discovered)
        self.assertIn("demo.CommentToken#adjacentBlockComment", discovered)

    def test_fail_closed_on_unsupported_runners_abstract_nested_and_sdk_suppress(self):
        cases = [
            (
                "ParamTest.java",
                "@Test public void one() {}",
                "@RunWith(Parameterized.class)",
                "Parameterized",
            ),
            (
                "EnclosedTest.java",
                "@Test public void one() {}",
                "@RunWith(Enclosed.class)",
                "Enclosed",
            ),
            (
                "AbstractBase.java",
                "abstract class AbstractBase { @Test public void baseCase() {} }",
                None,
                "abstract",
            ),
            (
                "OuterWithNested.java",
                "public static class Nested { @Test public void innerCase() {} }",
                "",
                "OuterWithNested",
            ),
            (
                "TopLevelKt.kt",
                "package demo\n@Test fun orphan() {}\n",
                None,
                "TopLevelKt",
            ),
            (
                "FutureSdk.java",
                "@SdkSuppress(minSdkVersion = 36) @Test public void futureOnly() {}",
                "",
                "SdkSuppress",
            ),
            (
                "OldSdk.java",
                "@SdkSuppress(maxSdkVersion = 34) @Test public void oldOnly() {}",
                "",
                "SdkSuppress",
            ),
            (
                "ClassFutureSdk.java",
                "@Test public void blockedByClassSdk() {}",
                "@SdkSuppress(minSdkVersion = 36)",
                "SdkSuppress",
            ),
        ]
        for filename, body, class_annotations, pattern in cases:
            with self.subTest(filename=filename):
                if class_annotations is None:
                    path = self.root / "library/src/androidTest/java" / filename
                    path.parent.mkdir(parents=True, exist_ok=True)
                    prefix = "package demo;\n" if filename.endswith(".java") else ""
                    path.write_text(prefix + body, encoding="utf-8")
                else:
                    path = self.setup_source(
                        "library", filename, body, class_annotations=class_annotations
                    )
                try:
                    with self.assertRaisesRegex(ValueError, pattern):
                        discover_tests(self.root / "library")
                finally:
                    path.unlink()

    def test_bodyless_kotlin_data_classes_never_steal_following_class_bodies(self):
        before_path = self.root / "library/src/androidTest/java/BeforeTestClass.kt"
        before_path.parent.mkdir(parents=True, exist_ok=True)
        before_path.write_text(
            "package demo\n"
            "private data class Fixture(val id: Int)\n"
            "class BeforeTestClass {\n"
            "    @Test fun discoversTestAfterBodylessDataClass() {}\n"
            "}\n",
            encoding="utf-8",
        )
        self.addCleanup(before_path.unlink)
        discovered = expected_tests(self.root / "library")
        self.assertIn("demo.BeforeTestClass#discoversTestAfterBodylessDataClass", discovered)

        nested_source = (
            "package demo\n"
            "class ShelfLikeTest {\n"
            "    @Test fun works() {}\n"
            "    private data class Reading(val id: Int)\n"
            "    private class Frame(val id: Int) {\n"
            "        fun draw() {}\n"
            "    }\n"
            "    private data class Tail(val id: Int)\n"
            "}\n"
            "class FollowingClass {}\n"
        )
        stripped = strip_comments_and_strings(nested_source, is_kotlin=True)
        chains = _annotation_chains(stripped, is_kotlin=True)
        scopes = _class_scopes(stripped, chains, is_kotlin=True)
        by_name = {scope.name: scope for scope in scopes}
        self.assertEqual(["ShelfLikeTest", "Frame", "FollowingClass"], [s.name for s in scopes])
        self.assertNotIn("Reading", by_name)
        self.assertNotIn("Tail", by_name)
        frame_body = stripped[by_name["Frame"].body_start : by_name["Frame"].body_end + 1]
        self.assertIn("fun draw()", frame_body)
        self.assertNotIn("FollowingClass", frame_body)

    def test_current_repository_declarations_are_discoverable(self):
        repo_root = Path(__file__).resolve().parents[1]
        library_spec = discover_tests(repo_root / "library")
        adpf_spec = discover_tests(repo_root / "adpf")
        compose_spec = discover_tests(repo_root / "examples/compose")
        starter_spec = discover_tests(repo_root / "examples/compose/starter")
        showcase_spec = discover_tests(repo_root / "examples/compose/showcase")
        self.assertGreaterEqual(len(library_spec.active), 607)
        self.assertGreaterEqual(len(adpf_spec.active), 1)
        self.assertIn(
            "mobi.parchment.adpf.AdpfInstrumentedTest#adpfWorkloadHintSinkMatchesDeviceApiContract",
            adpf_spec.active,
        )
        self.assertGreaterEqual(len(compose_spec.active), 2)
        self.assertGreaterEqual(len(starter_spec.active), 1)
        self.assertGreaterEqual(len(showcase_spec.active), 6)
        self.assertEqual(set(), library_spec.ignored)
        self.assertEqual(set(), adpf_spec.ignored)
        self.assertEqual(set(), compose_spec.ignored)
        self.assertEqual(set(), starter_spec.ignored)
        self.assertEqual(set(), showcase_spec.ignored)


if __name__ == "__main__":
    unittest.main()
