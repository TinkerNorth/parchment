"""Regression checks for the versioned sample catalog, shipped 3.1.0 terms, and Next additions."""
from collections import Counter
import json
from pathlib import Path
import sys
import unittest
from unittest.mock import patch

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


class SampleSourceTest(unittest.TestCase):
    def test_java_path_is_unique_within_the_selected_revision(self):
        self.addCleanup(samples.java_files.cache_clear)
        root = f"{samples.APP}/java/mobi/parchment"
        old = f"{root}/AtlasWalk.java"
        new = f"{root}/data/AtlasWalk.java"
        with patch.object(samples, "git", side_effect=[old, new, "", f"{old}\n{new}"]):
            self.assertEqual(samples.java("flat", "AtlasWalk"), old)
            self.assertEqual(samples.java("split", "AtlasWalk"), new)
            for ref in ("missing", "ambiguous"):
                with self.assertRaisesRegex(ValueError, "AtlasWalk"):
                    samples.java(ref, "AtlasWalk")

    def test_catalog_resolves_both_legacy_and_named_destinations(self):
        for direct in ("MapActivity.class", "MapActivity.intentFor(context)"):
            activity, terms = samples.catalog_activity("old", f'R.string.detail, {direct}, "map"')
            self.assertEqual(activity, "MapActivity")
            self.assertIn('"map"', terms)
            self.assertNotIn("R.string.detail", terms)
        destinations = """
            public static final SampleDestination LAND = new SampleDestination(Screen.MAP, null);
            public static SampleDestination map(final Options options) {
                return new SampleDestination(Screen.MAP, null, -1, options, null);
            }
            public static SampleDestination atlasSetup(final Options options) {
                return configured(Screen.MAP, options);
            }
            public static SampleDestination route(final Options options) {
                return new SampleDestination(
                        Screen.MAP, null, -1, options, null);
            }
            public static SampleDestination route(final String name) {
                return configured(Screen.OTHER, name);
            }
        """
        navigator = """
            case MAP:
                return named(new Intent(context, MapActivity.class), "key", value);
            case OTHER:
                return new Intent(context, OtherActivity.class);
            default:
                throw new AssertionError();
        """
        with patch.object(samples, "java", side_effect=lambda ref, name: name), patch.object(
            samples, "read", side_effect=lambda ref, name: (
                destinations if name == "SampleDestination" else navigator
            ),
        ):
            for entry in ("LAND", "map(options)", "atlasSetup(options)"):
                spec = f'R.string.detail, SampleDestination.{entry}, "map"'
                activity, terms = samples.catalog_activity("split", spec)
                self.assertEqual(activity, "MapActivity")
                self.assertIn('"map"', terms)
                self.assertNotIn("R.string.detail", terms)
            with self.assertRaisesRegex(ValueError, "Expected one screen for route"):
                samples.catalog_activity("split", "SampleDestination.route(options)")
            with self.assertRaisesRegex(ValueError, "UNKNOWN"):
                samples.catalog_activity("split", "SampleDestination.UNKNOWN")
            for body in (
                "break;",
                "new Intent(context, OtherActivity.class); new Intent(context, MapActivity.class);",
            ):
                navigator = f"case MAP: {body} default: break;"
                with self.subTest(body=body), self.assertRaisesRegex(ValueError, "MAP"):
                    samples.catalog_activity("split", "SampleDestination.LAND")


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
