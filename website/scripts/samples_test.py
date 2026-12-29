"""Regression checks for the versioned sample catalog, shipped 3.1.0 terms, and Next additions."""
from collections import Counter
import json
from pathlib import Path
import sys
import unittest

_SCRIPT_DIR = str(Path(__file__).resolve().parent)
if _SCRIPT_DIR not in sys.path:
    sys.path.insert(0, _SCRIPT_DIR)

import samples
from samples import (
    ACTIVITY_TERMS,
    NEXT,
    NEXT_ACTIVITY_TERMS,
    NEXT_PRESET_TERMS,
    NEXT_TOPIC_COUNTS,
    NEXT_WALK_TERMS,
    OUTPUT,
    PRESET_TERMS,
    STABLE,
    STABLE_TOPIC_COUNTS,
    WALK_TERMS,
)


class SamplesCatalogTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.data = json.loads(OUTPUT.read_text(encoding="utf-8"))
        cls.stable = {row["title"]: row for row in cls.data["stable"]}
        cls.next = {row["title"]: row for row in cls.data["next"]}

    def test_tracks_have_expected_counts_and_pinned_source_revisions(self):
        self.assertEqual(len(self.data["stable"]), 45)
        self.assertEqual(len(self.data["next"]), 48)
        self.assertEqual(
            list(Counter(row["topic"] for row in self.data["stable"]).values()),
            STABLE_TOPIC_COUNTS,
        )
        self.assertEqual(
            list(Counter(row["topic"] for row in self.data["next"]).values()),
            NEXT_TOPIC_COUNTS,
        )
        self.assertTrue(set(self.stable).issubset(set(self.next)))
        self.assertEqual(
            set(self.next) - set(self.stable),
            {
                "Editorial issue & 1M survey",
                "Spatial 3D gallery",
                "Shoreline cinema",
            },
        )
        for row in self.data["stable"]:
            self.assertIn(f"/blob/{STABLE}/", row["source"])
        for row in self.data["next"]:
            self.assertIn(f"/blob/{NEXT}/", row["source"])

    def test_phase_14_and_15_showcase_terms_ship_on_both_tracks(self):
        shipped_cases = {
            "Coastal carousel": (
                "parchment_cardCornerRadius",
                "setCardCornerRadius",
                "setHardwareShaderMaskingEnabled",
                "AGSL",
                "SDF",
            ),
            "Headland passage": (
                "setHardwareBackgroundPlaneEnabled",
                "HWC",
                "DPU",
                "hardware background plane",
            ),
            "Collector’s notes": (
                "setHardwareBackgroundPlaneEnabled",
                "HWC",
                "DPU",
                "hardware background plane",
            ),
            "Contact sheets": (
                "setHardwareBackgroundPlaneEnabled",
                "HWC",
                "DPU",
                "hardware background plane",
            ),
            "Tide pool descent": (
                "setHardwareBackgroundPlaneEnabled",
                "HWC",
                "DPU",
                "hardware background plane",
            ),
            "Shoreline field log": (
                "setHardwareBackgroundPlaneEnabled",
                "HWC",
                "DPU",
                "hardware background plane",
            ),
            "Motion and edges": (
                "setTouchPredictionEnabled",
                "240Hz",
                "drag prediction",
                "WorkloadHintSink",
                "AdpfWorkloadHintSink",
                "ADPF",
                "API 36",
            ),
            "Row recycling": (
                "setFlingLayerCachingEnabled",
                "RenderNode",
                "fling layer cache",
                "WorkingRange",
                "RecyclingCardFactory",
                "layout compiler",
                "codegen",
                "TypedViewFactory",
            ),
            "Archive prints": (
                "ArchivePrintRowFactory",
                "layout compiler",
                "codegen",
                "TypedViewFactory",
            ),
            "Print selection": (
                "PrintSelectionTileFactory",
                "layout compiler",
                "codegen",
                "TypedViewFactory",
            ),
        }
        for title, terms in shipped_cases.items():
            with self.subTest(title=title):
                for term in terms:
                    self.assertIn(term, self.stable[title]["terms"], ("stable", title, term))
                    self.assertIn(term, self.next[title]["terms"], ("next", title, term))

    def test_next_only_activities_expose_expected_metadata_and_search_terms(self):
        next_cases = {
            "Spatial 3D gallery": (
                "Scrolling & paging",
                "SpatialGalleryActivity.java",
                (
                    "3D spatial",
                    "coverflow 3d",
                    "cylinder",
                    "cube",
                    "book flip",
                    "accordion fold",
                    "helix",
                    "card deck",
                    "undo",
                    "pin",
                ),
            ),
            "Editorial issue & 1M survey": (
                "Sections & shelves",
                "EditorialIssueActivity.java",
                (
                    "collapsible accordions",
                    "collapsing header chrome",
                    "section scrubber",
                    "million rows",
                    "1m survey",
                ),
            ),
            "Shoreline cinema": (
                "Data & recycling",
                "CoastalCinemaActivity.java",
                (
                    "active playback focus",
                    "media prefetch",
                    "video autoplay",
                    "dwell",
                ),
            ),
        }
        for title, (topic, source_file, terms) in next_cases.items():
            with self.subTest(title=title):
                self.assertNotIn(title, self.stable)
                row = self.next[title]
                self.assertEqual(row["topic"], topic)
                self.assertTrue(row["source"].endswith(f"/{source_file}"), row["source"])
                for term in terms:
                    self.assertIn(term, row["terms"], (title, term))

    def test_promoted_term_maps_cover_all_showcases_and_next_activities(self):
        self.assertEqual(set(NEXT_PRESET_TERMS), {"coastalShelves", "coastalCarousel"})
        self.assertIn("TvBrowseHome", self.next["Coastal shelves"]["terms"])
        self.assertNotIn("TvBrowseHome", self.stable["Coastal shelves"]["terms"])
        self.assertIn("setPauseOnFocus", self.next["Coastal carousel"]["terms"])
        self.assertNotIn("setPauseOnFocus", self.stable["Coastal carousel"]["terms"])
        self.assertEqual(NEXT_WALK_TERMS, {})
        self.assertEqual(
            set(NEXT_ACTIVITY_TERMS),
            {
                "SpatialGalleryActivity",
                "EditorialIssueActivity",
                "CoastalCinemaActivity",
            },
        )
        self.assertIn("parchment_cardCornerRadius", PRESET_TERMS["coastalCarousel"])
        for walk_key, walk_terms in WALK_TERMS.items():
            self.assertIn("setHardwareBackgroundPlaneEnabled", walk_terms, walk_key)
        self.assertEqual(
            set(ACTIVITY_TERMS),
            {
                "MotionActivity",
                "RecyclingActivity",
                "ArchivePrintsActivity",
                "PrintSelectionActivity",
            },
        )
        self.assertNotEqual(STABLE, NEXT)
        self.assertEqual(samples.Gallery(STABLE).catalog(), self.data["stable"])
        self.assertEqual(samples.Gallery(NEXT).catalog(), self.data["next"])


if __name__ == "__main__":
    unittest.main()
