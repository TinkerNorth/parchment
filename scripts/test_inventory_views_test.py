"""Keep class and case listings comparable across revisions and SDK variants."""

from io import StringIO
import unittest
from unittest.mock import patch

import test_inventory


class InventoryViewsTest(unittest.TestCase):
    def listing(self, *terms, **options):
        suites = [
            ("sample", "JVM", {"photos.Feed#restoresFocus"}),
            ("library", "JVM", {"home.Feed#focus", "photos.Feed#focus[24]", "photos.Feed#focus",
                                "photos.Feed#retry"}),
            ("library", "Android", {"photos.Feed#focus"}),
        ]
        result = StringIO()
        with patch.object(test_inventory, "suites", return_value=suites):
            test_inventory.render(None, terms, result, **options)
        return [line.split("\t") for line in result.getvalue().splitlines()]

    def test_classes_count_matching_variants_without_merging_projects_packages_or_layers(self):
        rows = self.listing("FoCus", classes=True)
        self.assertEqual([
            ["library", "Android", "photos.Feed", "1"],
            ["library", "JVM", "home.Feed", "1"],
            ["library", "JVM", "photos.Feed", "2"],
            ["sample", "JVM", "photos.Feed", "1"],
        ], rows[1:])
        self.assertEqual(1, len(self.listing("absent", classes=True)))

    def test_case_export_is_stable_and_complete_with_or_without_terms(self):
        rows = self.listing(cases=True)
        self.assertEqual(self.listing("Feed"), rows)
        self.assertEqual(6, len(rows))
        self.assertEqual(sorted(rows), rows)
        self.assertEqual([["library", "JVM", "photos.Feed#focus[24]"]],
                         self.listing("feed", "[24]", cases=True))
        self.assertEqual(6, sum(int(row[-1]) for row in self.listing(classes=True)[1:]))
