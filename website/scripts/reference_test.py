"""Regression checks for the committed API reference and binary extraction."""
import json
from pathlib import Path
import sys
import unittest

_SCRIPT_DIR = str(Path(__file__).resolve().parent)
if _SCRIPT_DIR not in sys.path:
    sys.path.insert(0, _SCRIPT_DIR)

from reference import MODULES, NEXT, OUTPUT, STABLE, WEBSITE, card, declarations, title, verified_source


class BinaryTest(unittest.TestCase):
    def test_jvm_bridge_and_synthetic_methods_are_not_documented(self):
        output = """Classfile jar:file:/fixtures/test.jar!/test/View.class
public class test.View
  flags: (0x0021) ACC_PUBLIC, ACC_SUPER
{
  public test.View();
    descriptor: ()V
    flags: (0x0001) ACC_PUBLIC
  public java.lang.String get();
    descriptor: ()Ljava/lang/String;
    flags: (0x0001) ACC_PUBLIC
  public java.lang.Object get();
    descriptor: ()Ljava/lang/Object;
    flags: (0x1041) ACC_PUBLIC, ACC_BRIDGE, ACC_SYNTHETIC
  public void access$100();
    descriptor: ()V
    flags: (0x1001) ACC_PUBLIC, ACC_SYNTHETIC
}
"""
        self.assertEqual(declarations(output), {"test.View": ["public View()", "public String get()"]})

    def test_nested_type_names_and_generic_arguments_survive(self):
        self.assertEqual(
            title("public void set(java.util.List<? super test.Section$Item>);"),
            "public void set(List<? super Section.Item>)",
        )

    def test_an_unrecognized_binary_is_not_silently_omitted(self):
        with self.assertRaises(ValueError):
            declarations("unexpected javap output")

    def test_ambiguous_signatures_are_rejected(self):
        member = "public void setMinLaneSize(int)"
        with self.assertRaises(ValueError):
            card("mobi.parchment.widget.adapterview.gridview.GridView", [member, member], "", NEXT, set())

    def test_source_link_is_to_the_declaring_file_of_a_nested_type(self):
        def load(path):
            self.assertEqual(path, "test/Section.java")
            return b"package test; public class Section { public enum Mode {} }"

        self.assertTrue(verified_source("test.Section$Mode", "library", STABLE, load)
                        .endswith("/src/main/java/test/Section.java"))
        with self.assertRaises(ValueError):
            verified_source("test.Section$Missing", "library", STABLE, load)


class PublishedDataTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.api = json.loads(OUTPUT.read_text(encoding="utf-8"))

    def test_curated_members_are_unique_and_every_contract_has_a_target(self):
        for channel, cards in self.api.items():
            names = [entry["name"] for entry in cards]
            self.assertEqual(len(names), len(set(names)), channel)
            for entry in cards:
                with self.subTest(channel=channel, name=entry["name"]):
                    methods = entry["members"]
                    self.assertTrue(methods)
                    self.assertTrue(entry["methodDescriptions"])
                    self.assertEqual(len(methods), len(set(methods)))
                    self.assertTrue(all(m.startswith(("public ", "protected ")) and "$" not in m for m in methods))
                    for method, description in entry["methodDescriptions"].items():
                        self.assertIn(method, methods)
                        self.assertTrue(description.strip())
                    path = entry["package"].replace(".", "/") + "/" + entry["name"].split(".")[0]
                    version = STABLE if channel == "stable" else NEXT
                    self.assertIn(f"/blob/{version}/", entry["source"])
                    self.assertTrue(entry["source"].endswith("/src/main/java/" + path + ".java"))

    def test_both_versions_document_exactly_the_supported_async_subclass_hooks(self):
        expected = {
            "protected AsyncListAdapter(Executor)",
            "protected abstract long getStableId(T)",
            "protected abstract boolean areContentsTheSame(T, T)",
            "protected Object getChangePayload(T, T)",
        }
        for channel, entries in self.api.items():
            with self.subTest(channel=channel):
                hooks = {(entry["name"], method) for entry in entries for method in entry["members"]
                         if method.startswith("protected ")}
                self.assertEqual(hooks, {("AsyncListAdapter", method) for method in expected})
                adapter = next(entry for entry in entries if entry["name"] == "AsyncListAdapter")
                for method in expected:
                    self.assertTrue(adapter["methodDescriptions"][method].strip())

    def test_candidate_features_are_not_offered_to_stable_consumers(self):
        def index(channel):
            return {item["name"]: item for item in self.api[channel]}

        stable, candidate = index("stable"), index("next")
        self.assertRegex(NEXT, r"^[a-f0-9]{40}$")
        self.assertRegex(STABLE, r"^\d+\.\d+\.\d+$")
        self.assertIn("ParallaxView", stable)
        self.assertNotIn("RecyclerParallaxView", stable)
        self.assertIn("RecyclerParallaxView", candidate)
        adaptive = "public void setMinLaneSize(int)"
        self.assertNotIn(adaptive, stable["GridView"]["members"])
        self.assertIn("pixel", candidate["GridView"]["methodDescriptions"][adaptive])
        self.assertNotIn("LayoutManager", candidate)
        self.assertNotIn("PatternLayoutManager.CommittedScenes", candidate)

    def test_snap_alignment_overloads_have_distinct_parameter_contracts(self):
        snap = next(e for e in self.api["next"] if e["name"] == "SnapAlignment")
        docs = snap["methodDescriptions"]
        self.assertIn("viewport", docs["public SnapAlignment(double, double)"])
        self.assertIn("offset", docs["public SnapAlignment(double, double, int)"])

    def test_versions_and_artifacts_come_from_the_unified_manifest(self):
        manifest = json.loads((WEBSITE / "versions.json").read_text(encoding="utf-8"))
        self.assertEqual(STABLE, manifest["stable"]["version"])
        self.assertEqual(NEXT, manifest["next"]["commit"])
        self.assertEqual(
            MODULES,
            (("library", manifest["artifacts"]["core"]), ("recyclerview", manifest["artifacts"]["bridge"])),
        )


if __name__ == "__main__":
    unittest.main()
