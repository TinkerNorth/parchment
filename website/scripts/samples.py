"""Refresh the Android sample index, or verify it without writing using --check.

Both the release tag and gallery commit must be present in the local Git repository.
Android sources supply titles and actions. Additional search keywords live here.
"""
import argparse
from collections import Counter
from functools import lru_cache
import json
from pathlib import Path
import re
import subprocess
from typing import NamedTuple
import xml.etree.ElementTree as ET


WEBSITE = Path(__file__).resolve().parents[1]
VERSIONS = json.loads((WEBSITE / "versions.json").read_text(encoding="utf-8"))
OUTPUT = WEBSITE / "src/data/samples.json"
STABLE = VERSIONS["stable"]["version"]
NEXT = VERSIONS["next"]["commit"]
BLOB = "https://github.com/TinkerNorth/parchment/blob"
APP = "sample/src/main"
PRESET = "playground/Preset"

PRESET_TERMS = {
    "listView": "orientation start snap",
    "gridView": "GridView vertical two columns",
    "adaptiveGrid": "GridView setMinLaneSize parchment_minLaneSize resize adaptive columns",
    "gridPatternView": "GridPatternGroupDefinition GridPatternItemDefinition 4 2 3 mosaic",
    "featuredPrints": "setSpanSizeLookup featured tiles heading",
    "masonryPrints": "MasonryGridView MasonryItemAspectRatios TileExposure observeTileExposure",
    "justifiedPrints": "JustifiedGridView ItemAspectRatios observeUpcomingMedia MediaTarget",
    "coastalCarousel": (
        "MaskedCarouselView multiBrowse preview "
        "parchment_cardCornerRadius setCardCornerRadius "
        "setHardwareShaderMaskingEnabled AGSL SDF mask"
    ),
    "gallerySections": "runtime SectionLayout contact sheet",
    "chapterMosaics": "setPatternChapterStarts stable key winter",
    "pinnedGalleryTitles": "withPinnedHeader section header previous next accessibility",
    "coastalShelves": "ShelfStateStore SharedRowPool setFocusAlignment",
    "snapping": "quarter line",
    "viewPager": "ViewPager page interval ScrollItemState",
    "circularScroll": "parchment_alignCircularItems seam wrap",
    "pixelControls": "scrollByPixels scrollToPositionWithOffset getScrollOffsetPixels stopScroll",
    "scrollListener": "OnScrollListener ScrollCompletion OnViewportChangedListener addOnScrollListener",
    "editableFieldNotes": "draft restoration stable IDs",
    "selection": "selectWhileScrolling selectOnSnap",
    "dividers": "divider color spacing border",
}
NEXT_PRESET_TERMS = {
    "coastalShelves": (
        "Android TV Google TV 10-foot Leanback TvBrowseHome browse rails D-pad gamepad "
        "SnapAlignment.keyline sound effects"
    ),
    "coastalCarousel": (
        "Android TV Google TV 10-foot D-pad focal open CarouselAutoPlayController setPauseOnFocus"
    ),
}
DEMO_FILES = {
    "featuredPrints": "FeaturedPrints",
    "masonryPrints": "ViewedPrints",
    "justifiedPrints": "UpcomingPrints",
    "coastalCarousel": "CoastalCarousel",
    "gallerySections": "GallerySections",
    "chapterMosaics": "ChapterPrints",
    "pinnedGalleryTitles": "GalleryChapters",
    "chapterFieldGuide": "GalleryChapters",
    "coastalShelves": "CoastalShelves",
    "editableFieldNotes": "FieldNotes",
    "pixelControls": "PixelScrollControls",
    "scrollListener": "VisiblePrintRange",
}
SETUP_TERMS = {
    "GRID": "column row adaptive fixed 120dp",
    "MOSAIC": "Pinwheel sparse holes leading space partial groups pattern",
    "PAGING": "snap ViewPager interval viewport fling",
    "DIRECTION": "RTL LTR reverse stackFromEnd setUseLogicalDirection",
    "SELECTION": "select while scrolling snap",
}
HWC_WALK_TERMS = "setHardwareBackgroundPlaneEnabled HWC DPU hardware background plane"
WALK_TERMS = {
    "PASSAGE": f"continuous strip center horizontal unequal widths {HWC_WALK_TERMS}",
    "FIELD_CARDS": f"vertical start align ends pattern {HWC_WALK_TERMS}",
    "CONTACT_SHEETS": f"snap one scene collage cut {HWC_WALK_TERMS}",
    "SOUNDINGS": f"oversized pan single scene depth {HWC_WALK_TERMS}",
    "FIELD_LOG": f"RecyclerParallaxView RecyclerView scene mapping AndroidX bridge {HWC_WALK_TERMS}",
}
NEXT_WALK_TERMS = {}
ACTIVITY_TERMS = {
    "MotionActivity": (
        "setTouchPredictionEnabled 240Hz drag prediction "
        "WorkloadHintSink AdpfWorkloadHintSink ADPF API 36"
    ),
    "RecyclingActivity": (
        "setFlingLayerCachingEnabled RenderNode fling layer cache "
        "WorkingRange RecyclingCardFactory layout compiler codegen TypedViewFactory"
    ),
    "ArchivePrintsActivity": (
        "ArchivePrintRowFactory layout compiler codegen TypedViewFactory"
    ),
    "PrintSelectionActivity": (
        "PrintSelectionTileFactory layout compiler codegen TypedViewFactory"
    ),
}
NEXT_ACTIVITY_TERMS = {
    "SpatialGalleryActivity": (
        "3D spatial coverflow 3d cylinder cube book flip accordion fold helix "
        "card deck undo pin SpatialMotionPolicy CardTransformPresets CardDeckTouchController "
        "Android TV Google TV 10-foot D-pad gamepad setKeyboardControlEnabled"
    ),
    "EditorialIssueActivity": (
        "collapsible accordions collapsing header chrome section scrubber "
        "million rows 1m survey CollapsingChromeTracker GridPinchZoomController FoldHingeBounds "
        "Android TV Google TV 10-foot D-pad"
    ),
    "CoastalCinemaActivity": (
        "active playback focus media prefetch video autoplay dwell "
        "PlaybackFocusConfig observePlaybackFocus "
        "Android TV Google TV 10-foot D-pad gamepad preferFocusedItem"
    ),
}
STABLE_TOPIC_COUNTS = [12, 5, 6, 8, 5, 4, 5]
NEXT_TOPIC_COUNTS = [12, 6, 6, 9, 5, 5, 5]
WALK_DETAIL = {
    "PASSAGE": "Swipe sideways and compare the speed of the captions and the prints.",
    "FIELD_CARDS": "Swipe up through the patterned notes and watch the background reach the same end.",
    "CONTACT_SHEETS": "Swipe up one caption at a time to switch the collage behind it.",
    "SOUNDINGS": "Swipe up through the notes to pan down one oversized print.",
    "FIELD_LOG": "Open a note in the RecyclerView foreground and follow the matching background print.",
}
GUIDE_TERMS = {
    "COMPOSE": "AndroidView shelf reuse Android 24",
    "PAGING": "PagingDataAdapter PatternLayoutManager PagingBridgeTest unloaded tiles",
    "FRAGMENTS": "ViewPager2 FragmentStateAdapter stable keys restoration",
    "TESTS": "ParchmentActions PatternActions awaitSettled androidTest",
    "BUILD": "Gradle Maven Central SDK requirements sample installDebug Java",
}
GUIDE_SOURCES = {
    "COMPOSE": ("examples/compose/src/main/java/mobi/parchment/compose/ParchmentShelf.kt", None),
    "PAGING": (
        "recyclerview/src/test/java/mobi/parchment/recyclerview/PagingBridgeTest.java",
        None,
    ),
    "FRAGMENTS": (
        "library/src/main/java/mobi/parchment/widget/adapterview/AbstractAdapterView.java",
        r"protected Parcelable onSaveInstanceState\(\)",
    ),
    "TESTS": ("library/src/androidTest/java/mobi/parchment/testing/ParchmentActions.java", None),
    "BUILD": ("sample/build.gradle.kts", None),
}


class Definition(NamedTuple):
    group: str
    title: str
    detail: str
    layout: str


def git(*args):
    result = subprocess.run(
        ["git", *args], cwd=WEBSITE.parent, capture_output=True, encoding="utf-8"
    )
    if result.returncode:
        raise ValueError(result.stderr.strip())
    return result.stdout


@lru_cache(maxsize=None)
def read(ref, path):
    return git("show", f"{ref}:{path}")


def strings(ref):
    values = {}
    files = git("ls-tree", "-r", "--name-only", ref, f"{APP}/res/values/")
    for path in files.splitlines():
        if path.endswith(".xml"):
            for node in ET.fromstring(read(ref, path)).findall("string"):
                values[node.attrib["name"]] = " ".join("".join(node.itertext()).split())
    return values


def source(ref, path):
    file, _, anchor = path.partition("#")
    if file.lower().endswith(".md"):
        raise ValueError(f"Sample code link must not target Markdown: {ref}/{path}")
    if git("cat-file", "-t", f"{ref}:{file}").strip() != "blob":
        raise ValueError(f"Sample code link is not a blob: {ref}/{path}")
    content = read(ref, file)
    if re.fullmatch(r"L\d+", anchor):
        if not 1 <= int(anchor[1:]) <= len(content.splitlines()):
            raise ValueError(f"Missing source line in {ref}/{path}")
    elif anchor:
        raise ValueError(f"Unexpected non-line anchor in code link: {ref}/{path}")
    return f"{BLOB}/{ref}/{path}"


@lru_cache(maxsize=None)
def java_files(ref):
    return git(
        "ls-tree", "-r", "--name-only", ref, "--", f"{APP}/java/mobi/parchment/"
    ).splitlines()


def java(ref, name):
    paths = [path for path in java_files(ref) if path.endswith(f"/{name}.java")]
    if len(paths) != 1:
        raise ValueError(f"Expected one {name}.java at {ref}, found {paths}")
    return paths[0]


def symbol_line(ref, file, pattern):
    for line, text in enumerate(read(ref, file).splitlines(), start=1):
        if re.search(pattern, text):
            return f"{file}#L{line}"
    raise ValueError(f"Missing symbol {pattern!r} in {ref}/{file}")


def declaration(ref, name, key):
    file = java(ref, name)
    for line, text in enumerate(read(ref, file).splitlines(), start=1):
        if text.startswith(f"    {key}("):
            return f"{file}#L{line}"
    raise ValueError(f"Missing {name}.{key} at {ref}")


def definitions(ref, name):
    pattern = (
        r"^    (\w+)\(\s*(?:Group\.(\w+),\s*)?"
        r"R\.string\.(\w+),\s*R\.string\.(\w+),\s*(?:R\.layout\.(\w+),)?"
    )
    matches = re.findall(pattern, read(ref, java(ref, name)), re.MULTILINE)
    return {key: Definition(*fields) for key, *fields in matches}


def argument(spec, pattern):
    match = re.search(pattern, spec)
    if not match:
        raise ValueError(f"Unrecognized catalog entry {spec}")
    return match[1]


def catalog_activity(ref, spec):
    """Follow the catalog's direct activity or its screen through the pinned navigator."""
    direct = re.search(r"(\w+Activity)(?:\.intentFor|\.class)", spec)
    if direct:
        return direct[1], spec[direct.end():]
    target = re.search(r"SampleDestination\.(\w+)", spec)
    if not target:
        raise ValueError(f"Unrecognized catalog destination {spec}")
    definitions = read(ref, java(ref, "SampleDestination"))
    screens = set(re.findall(
        rf"public static (?:final )?SampleDestination {target[1]}"
        r"(?:\s*=\s*|\([^)]*\)\s*\{\s*return\s+)"
        r"(?:new SampleDestination|configured)\(\s*Screen\.(\w+),",
        definitions,
    ))
    if len(screens) != 1:
        raise ValueError(f"Expected one screen for {target[1]} at {ref}, found {screens}")
    screen = screens.pop()
    navigator = read(ref, java(ref, "SampleNavigator"))
    cases = re.findall(
        rf"\bcase {screen}:(.*?)(?=\b(?:case \w+|default):)", navigator, re.S
    )
    activities = set(re.findall(r"new Intent\(context,\s*(\w+Activity)\.class\)", " ".join(cases)))
    if len(activities) != 1:
        raise ValueError(f"Expected one activity for {screen} at {ref}, found {activities}")
    return activities.pop(), spec[target.end():]


class Gallery:
    def __init__(self, ref):
        self.ref = ref
        self.labels = strings(ref)
        self.presets = definitions(ref, PRESET)
        self.walks = definitions(ref, "AtlasWalk")
        self.rows = []

    def add(self, topic, title, detail, terms, path):
        if not all((self.labels[title], topic, detail, terms)):
            raise ValueError(f"Missing sample metadata for {title}")
        self.rows.append({
            "title": self.labels[title],
            "topic": topic,
            "detail": detail,
            "terms": terms,
            "source": source(self.ref, path),
        })

    def terms(self, spec):
        words = re.findall(r'"([^"]+)"', spec)
        words.extend(self.labels[key] for key in re.findall(r"R\.string\.(\w+)", spec))
        return " ".join(" ".join(words).split())

    def demo(self, topic, key, terms):
        preset = self.presets[key]
        if key in DEMO_FILES:
            path = java(self.ref, DEMO_FILES[key])
        else:
            path = declaration(self.ref, PRESET, key)
        self.add(topic, preset.title, self.labels[preset.detail], terms, path)

    def walk(self, topic, key, terms):
        walk = self.walks[key]
        path = (
            java(self.ref, "AtlasFieldLog")
            if key == "FIELD_LOG" else f"{APP}/res/layout/{walk.layout}.xml"
        )
        extra = NEXT_WALK_TERMS.get(key, "") if self.ref == NEXT else ""
        keywords = f"Tidal atlas ParallaxView {WALK_TERMS[key]} {terms}"
        if extra:
            keywords = f"{keywords} {extra}"
        self.add(topic, walk.title, WALK_DETAIL[key], keywords, path)

    def catalog(self):
        topics = definitions(self.ref, "Topic")
        pages = definitions(self.ref, "SetupPage")
        catalog = read(self.ref, java(self.ref, "Catalog"))
        for key, item in topics.items():
            topic = self.labels[item.title]
            if key == "GUIDES":
                self.guides(topic)
                continue
            body = argument(catalog, rf"(?s)private void {key.lower()}\(\) {{(.*?)\n    }}")
            calls = re.findall(r"^        (configure|example|walk|add)\((.*?)\);", body, re.S | re.M)
            for kind, spec in calls:
                if kind == "example":
                    name = argument(spec, r"Preset\.(\w+)")
                    extra = NEXT_PRESET_TERMS.get(name, "") if self.ref == NEXT else ""
                    terms = " ".join(
                        part for part in (self.terms(spec), PRESET_TERMS.get(name, ""), extra) if part
                    )
                    self.demo(topic, name, terms)
                elif kind == "configure":
                    name = argument(spec, r"SetupPage\.(\w+)")
                    page = pages[name]
                    self.add(
                        topic, page.title, self.labels[page.detail],
                        f"configure settings {SETUP_TERMS[name]}",
                        declaration(self.ref, "SetupPage", name),
                    )
                elif kind == "walk":
                    self.walk(topic, argument(spec, r"AtlasWalk\.(\w+)"), self.terms(spec))
                else:
                    title, detail = re.findall(r"R\.string\.(\w+)", spec)[:2]
                    activity, actions = catalog_activity(self.ref, spec)
                    base_extra = ACTIVITY_TERMS.get(activity, "")
                    next_extra = NEXT_ACTIVITY_TERMS.get(activity, "") if self.ref == NEXT else ""
                    terms = " ".join(
                        part
                        for part in (self.terms(actions), base_extra, next_extra)
                        if part
                    )
                    self.add(topic, title, self.labels[detail], terms, java(self.ref, activity))
        expected = NEXT_TOPIC_COUNTS if self.ref == NEXT else STABLE_TOPIC_COUNTS
        return self.checked(expected)

    def guides(self, topic):
        pattern = (
            r"^    (\w+)\(\s*R\.string\.(\w+),\s*R\.string\.(\w+),"
            r'\s*R\.string\.\w+,\s*"([^"]+)"'
        )
        guide = read(self.ref, java(self.ref, "Guide"))
        for name, title, detail, _ in re.findall(pattern, guide, re.MULTILINE):
            file, symbol = GUIDE_SOURCES[name]
            if name == "COMPOSE":
                library = file.removeprefix("examples/")
                if git("ls-tree", "--name-only", self.ref, "--", library).strip():
                    file = library
            path = symbol_line(self.ref, file, symbol) if symbol else file
            self.add(topic, title, self.labels[detail], GUIDE_TERMS[name], path)

    def checked(self, expected):
        counts = Counter(row["topic"] for row in self.rows)
        if list(counts.values()) != expected:
            raise ValueError(f"Unexpected topic sizes at {self.ref}: {counts}")
        if len({row["title"] for row in self.rows}) != len(self.rows):
            raise ValueError(f"Duplicate sample titles at {self.ref}")
        return self.rows


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true", help="Fail on drift without rewriting JSON")
    args = parser.parse_args()
    try:
        data = {"next": Gallery(NEXT).catalog(), "stable": Gallery(STABLE).catalog()}
    except (KeyError, ValueError, ET.ParseError) as error:
        parser.error(f"Cannot build sample index. {error}")
    content = json.dumps(data, ensure_ascii=False, indent=2) + "\n"
    if args.check:
        if not OUTPUT.is_file() or OUTPUT.read_text(encoding="utf-8") != content:
            parser.error("Sample index is stale. Run python3 website/scripts/samples.py")
    else:
        OUTPUT.write_text(content, encoding="utf-8")
    print(f"Sample index includes {len(data['stable'])} published and {len(data['next'])} gallery entries.")


if __name__ == "__main__":
    main()
