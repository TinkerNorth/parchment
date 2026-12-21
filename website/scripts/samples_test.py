"""Regression checks for the versioned sample catalog and promoted 3.1.0 showcase terms."""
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
    NEXT_WALK_TERMS,
    OUTPUT,
    PRESET_TERMS,
    STABLE,
    WALK_TERMS,
)


class SamplesCatalogTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.data = json.loads(OUTPUT.read_text(encoding="utf-8"))
        cls.stable = {row["title"]: row for row in cls.data["stable"]}
        cls.next = {row["title"]: row for row in cls.data["next"]}

    def test_both_tracks_have_45_entries_with_pinned_source_revisions(self):
        self.assertEqual(len(self.data["stable"]), 45)
        self.assertEqual(len(self.data["next"]), 45)
        self.assertEqual(set(self.stable), set(self.next))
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

    def test_promoted_term_maps_cover_all_showcases_and_leave_next_maps_empty(self):
        self.assertEqual(NEXT_PRESET_TERMS, {})
        self.assertEqual(NEXT_WALK_TERMS, {})
        self.assertEqual(NEXT_ACTIVITY_TERMS, {})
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
