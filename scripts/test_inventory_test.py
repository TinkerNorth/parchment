"""Exercise source discovery and module, class and method searches without building an APK."""

import io
import os
from pathlib import Path
import re
import tempfile
import unittest
from unittest.mock import patch

import test_inventory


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
            children.clear()
        self.assertEqual(expected, found)

    def test_each_example_points_to_a_real_suite_in_the_reported_source_sets(self):
        root = Path(__file__).resolve().parents[1]
        guide = root / "docs/testing/TEST_MAP.md"
        links = re.findall(r"\[([^\]]+)\]\(([^)]+)\)", guide.read_text(encoding="utf-8"))
        self.assertTrue(links)
        layers = set()
        for label, target in links:
            with self.subTest(link=target):
                path = (guide.parent / target.split("#")[0]).resolve()
                self.assertTrue(path.exists())
                if path.suffix not in (".kt", ".java"):
                    continue
                self.assertEqual(label, path.stem)
                project, source = path.relative_to(root).as_posix().split("/src/", 1)
                layer = source.split("/")[0]
                layers.add(layer)
                if layer == "androidTest":
                    self.assertIn(project, [name for name, _ in test_inventory.DEVICE.values()])
                else:
                    self.assertEqual("test", layer)
                    self.assertIn(project, test_inventory.JVM)
        self.assertEqual({"androidTest", "test"}, layers)
