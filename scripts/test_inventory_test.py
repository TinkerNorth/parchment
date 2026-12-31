"""Exercise source discovery and module, class and method searches without building an APK."""

import io
import os
from pathlib import Path
import re
import tempfile
import unittest
from unittest.mock import patch

import test_inventory
from android_reports import ANNOTATION_ALIAS_RE, PACKAGE_RE, TEST_ANNOTATION_RE
from parchment_verify.source_lex import strip_comments_and_strings

LINK = re.compile(r"\[([^\]]+)\]\(([^)]+)\)")


def source_code(path):
    return strip_comments_and_strings(path.read_text(encoding="utf-8"), is_kotlin=path.suffix == ".kt")


class InventoryTest(unittest.TestCase):
    def setUp(self):
        self.root = Path(self.enterContext(tempfile.TemporaryDirectory()))
        self.enterContext(patch.object(test_inventory, "JVM", ("library",)))
        self.enterContext(patch.object(test_inventory, "FIXTURES", ()))
        self.enterContext(patch.object(test_inventory, "DEVICE", {"library": ("library", (1, 2))}))
        self.source("test", "@Test public void shiftedKey() {} @Test public void removal() {}")
        self.source("androidTest", "@Test public void shiftedKeyRestoresFocus() {}")

    def source(self, layer, methods):
        source = self.root / "library" / "src" / layer / "java/demo/FeedTest.java"
        source.parent.mkdir(parents=True, exist_ok=True)
        source.write_text("package demo;\npublic class FeedTest { " + methods + " }", encoding="utf-8")

    def render(self, *terms):
        output = io.StringIO()
        test_inventory.render(self.root, terms, output)
        return output.getvalue().splitlines()

    def test_same_class_in_both_layers_counts_separately(self):
        rows = [line.split() for line in self.render()]
        self.assertIn(["library", "JVM", "1", "2"], rows)
        self.assertIn(["library", "Android", "1", "1"], rows)

    def test_isolated_consumer_has_its_own_layer(self):
        with patch.object(test_inventory, "FIXTURES", ("library",)):
            self.assertEqual(
                ["library", "Consumer", "demo.FeedTest#shiftedKey"],
                self.render("consumer", "ShiftedKey")[0].split(),
            )

    def test_intersection_is_case_insensitive_and_preserves_test_identity(self):
        self.assertEqual(
            [["library", "Android", "demo.FeedTest#shiftedKeyRestoresFocus"]],
            [line.split() for line in self.render("SHIFTED", "focus", "FeedTest")],
        )
        self.assertEqual(2, len(self.render("library", "ShiftedKey")))
        self.assertEqual([], self.render("unrelated"))

    def test_ignored_device_cases_are_not_reported_as_active(self):
        self.source("androidTest", "@Ignore @Test public void hidden() {} @Test public void active() {}")
        self.assertEqual([], self.render("hidden"))
        self.assertEqual(1, len(self.render("android", "active")))

    def test_a_broken_declaration_is_not_an_empty_search_result(self):
        self.source("androidTest", "@RunWith(Suite.class) @Test public void hidden() {}")
        with self.assertRaises(ValueError):
            self.render("missing")


class TestMapLinksTest(unittest.TestCase):
    def test_every_isolated_consumer_suite_has_discoverable_tests(self):
        root = Path(__file__).resolve().parents[1]
        for project in test_inventory.FIXTURES:
            with self.subTest(project=project):
                self.assertTrue(test_inventory.jvm_cases(root / project))

    def test_every_java_or_kotlin_test_source_set_has_a_suite(self):
        root = Path(__file__).resolve().parents[1]
        expected = {root / project / "src/test" for project in (*test_inventory.JVM, *test_inventory.FIXTURES)}
        expected.add(root / "benchmark/src/phase14Test")
        expected.update(root / project / "src/androidTest" for project, _ in test_inventory.DEVICE.values())
        found = set()
        for folder, children, _ in os.walk(root):
            children[:] = [item for item in children if not item.startswith(".")
                           and item not in {"build", "planning", "node_modules"}]
            if Path(folder).name != "src":
                continue
            for name in children:
                source = Path(folder) / name
                if "test" in name.lower() and any(p.suffix in (".kt", ".java") for p in source.rglob("*")):
                    found.add(source)
                elif "fixture" in name.lower():
                    # Shared roots such as pagingFixture compile into multiple suites.
                    # Keep tests in the owning test or androidTest tree so they are counted.
                    for path in source.rglob("*"):
                        if path.suffix in (".kt", ".java"):
                            code = source_code(path)
                            self.assertIsNone(TEST_ANNOTATION_RE.search(code), f"Test in shared fixture {path}")
                            if path.suffix == ".kt":
                                self.assertIsNone(ANNOTATION_ALIAS_RE.search(code), f"Test alias in shared fixture {path}")
            children.clear()
        self.assertEqual(expected, found)

    @classmethod
    def setUpClass(cls):
        cls.root = Path(__file__).resolve().parents[1]
        cls.guides = cls.root / "docs/testing"
        cls.active = {}
        for project, layer, cases in test_inventory.suites(cls.root):
            for case in cases:
                owner, method = case.split("#", 1)
                cls.active.setdefault((project, layer, owner), set()).add(method.partition("[")[0])

    def check_link(self, label, target, *, source_set=None):
        path = (self.guides / target.split("#")[0]).resolve()
        self.assertTrue(path.exists(), f"Missing {target}")
        if source_set is None and path.suffix not in (".kt", ".java"):
            return None
        self.assertIn(path.suffix, (".kt", ".java"))
        project, source = path.relative_to(self.root).as_posix().split("/src/", 1)
        actual = source.split("/")[0]
        # The candidate benchmark adds phase14Test to its host test source set.
        if (project, actual) == ("benchmark", "phase14Test"):
            actual = "test"
        if source_set is not None:
            self.assertEqual(source_set, actual)
        if actual == "main":
            self.assertEqual(path.stem, label)
            return actual
        self.assertIn(actual, ("test", "androidTest"))
        owner, _, method = label.partition("#")
        self.assertEqual(path.stem, owner)
        code = source_code(path)
        self.assertIsNotNone(TEST_ANNOTATION_RE.search(code), f"No @Test declaration in {path}")
        package = PACKAGE_RE.search(code)
        self.assertIsNotNone(package)
        if actual == "androidTest":
            layer = "Android"
        else:
            layer = "Consumer" if project in test_inventory.FIXTURES else "JVM"
        methods = self.active.get((project, layer, f"{package[1]}.{owner}"))
        self.assertTrue(methods, f"No active test in {path}")
        if method or source_set:
            self.assertIn(method, methods, f"No active {label} in {path}")
        return actual

    def test_each_example_points_to_a_real_suite_in_the_reported_source_sets(self):
        guide = self.guides / "TEST_MAP.md"
        layers = set()
        for label, target in LINK.findall(guide.read_text(encoding="utf-8")):
            with self.subTest(link=target):
                layer = self.check_link(label, target)
                if layer:
                    layers.add(layer)
        self.assertEqual({"androidTest", "test"}, layers)

    def test_each_regression_links_its_implementation_to_active_host_and_device_methods(self):
        guide = self.guides / "REGRESSION_PATHS.md"
        rows = [line for line in guide.read_text(encoding="utf-8").splitlines() if line.startswith("|")]
        self.assertTrue(rows)
        checked = 0
        for line in rows:
            with self.subTest(row=line):
                cells = [cell.strip() for cell in line.strip("|").split("|")]
                self.assertEqual(4, len(cells))
                if all(re.fullmatch(r":?-+:?", cell) for cell in cells) or cells[0] == "Behavior":
                    continue
                self.assertTrue(cells[0])
                for cell, source in zip(cells[1:], ("main", "test", "androidTest"), strict=True):
                    link = LINK.fullmatch(cell)
                    self.assertIsNotNone(link, cell)
                    self.check_link(*link.groups(), source_set=source)
                checked += 1
        self.assertGreater(checked, 0)
