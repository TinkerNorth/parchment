import { existsSync, readFileSync } from "node:fs";

const manifestSource = existsSync("capture/manifest.json")
    ? "capture/manifest.json"
    : new URL("../../capture/manifest.json", import.meta.url);
const captureManifest = JSON.parse(readFileSync(manifestSource, "utf8"));
const captureById = new Map(captureManifest.clips.map((clip) => [clip.id, clip]));

const rawDemos = [
    {
        id: "depth",
        label: "Parallax",
        title: "One print, three depths",
        description:
            "The field notes slide past faster than the kelp. Pair a long story with a single illustration so each note reveals a different part of the scene.",
        sample: "tide-pool-descent",
        guide: "paired-parallax",
    },
    {
        id: "carousel",
        label: "Carousel",
        title: "A peek at the next print",
        description:
            "A sliver of coastline opens into a full card as it moves to the front. The mask changes width while the artwork keeps its proportions.",
        sample: "coastal-carousel",
        guide: "masked-photo-carousels",
    },
    {
        id: "stretch",
        label: "Edge stretch",
        title: "Feel the end of the grid",
        description:
            "Follow the bottom row as you pull past the first print. The grid stretches, then springs back on release. This is Android’s native edge response on Android 12 and later.",
        sample: "motion-and-edges",
        guide: "finite-edges-and-fling-friction",
    },
    {
        id: "loop",
        label: "Loop",
        title: "A strip with no last stop",
        description:
            "After the tide pool, the lighthouse slides back into view. Circular scrolling lets people keep browsing in the same direction without a jump to the start.",
        sample: "circular-scroll",
        guide: "snapping",
    },
    {
        id: "parallax",
        label: "Layers",
        title: "Two tracks, one gesture",
        description:
            "The captions travel farther than the coastline. Pair two strips of different widths so the right label meets each landmark, even when the cards change size.",
        sample: "headland-passage",
        guide: "paired-parallax",
    },
    {
        id: "mosaic",
        label: "Mosaic",
        title: "A changing rhythm of tiles",
        description:
            "Tall prints give way to pairs and clusters as the gallery slides sideways. Repeat a sequence of tile groups to give featured images more room in one scrolling view.",
        sample: "pattern-grid",
        guide: "grid",
    },
    {
        id: "snap",
        label: "Snap",
        title: "Bring a card into focus",
        description:
            "Release a card between positions and the strip settles on the center line. The neighboring prints stay visible so readers know there’s more to explore.",
        sample: "center-snap",
        guide: "snapping",
    },
    {
        id: "paging",
        label: "Paging",
        title: "One swipe, one print",
        description:
            "Each vertical flick advances a single card, even with the next one already in view. Set the page interval in items for a guided tour.",
        sample: "paging",
        guide: "paging",
    },
    {
        id: "pinned",
        label: "Headers",
        title: "Keep the chapter in sight",
        description:
            "The title stays at the top as photos pass underneath. When the next chapter arrives, its heading pushes the previous one out of the way.",
        sample: "pinned-gallery-titles",
        guide: "pin-a-section-heading",
    },
    {
        id: "scenes",
        label: "Scenes",
        title: "Cut from scene to scene",
        description:
            "As a new caption reaches the reading line, the entire contact sheet behind it changes. Use a scene handoff to switch several pictures with one gesture.",
        sample: "contact-sheets",
        guide: "paired-parallax",
    },
    {
        id: "coverflow",
        preview: true,
        label: "CoverFlow 3D",
        title: "Tilt prints in 3D depth",
        description:
            "Side prints angle inward with perspective tilt, depth dimming, and a focal highlight as the centered card rises in front on a horizontal ListView.",
        sample: "spatial-3d-gallery",
        guide: "spatial-3d-motion-and-card-transforms",
    },
    {
        id: "deck",
        preview: true,
        label: "Card Deck",
        title: "Peel, dismiss, and undo",
        description:
            "Drag the front card off the stack with rotational torque while the next card scales up underneath, then pop it back with O(1) undo.",
        sample: "spatial-3d-gallery",
        guide: "interactive-card-decks",
    },
    {
        id: "cube",
        preview: true,
        label: "3D Cube",
        title: "Turn prints around a seam",
        description:
            "Neighboring prints pivot 90 degrees around their shared edge with density-invariant camera distance and shape-clipped depth shading.",
        sample: "spatial-3d-gallery",
        guide: "spatial-3d-motion-and-card-transforms",
    },
    {
        id: "carousel-m3",
        preview: true,
        label: "M3 Carousel",
        title: "Centered hero with live dots",
        description:
            "Material 3 Centered Hero frames the active card between symmetric previews with circular wraparound, mask parallax, and an expanding pill indicator.",
        sample: "coastal-carousel",
        guide: "masked-photo-carousels",
    },
    {
        id: "tv-browse",
        preview: true,
        label: "Google TV",
        title: "Browse rails on a 10-foot screen",
        description:
            "Step across nested horizontal rails with a D-pad or gamepad: the hero artwork crossfades, focus aligns cleanly, and ShelfStateStore remembers each rail’s active card.",
        sample: "coastal-shelves",
        guide: "android-tv",
    },
];

if (captureManifest.clips.length !== rawDemos.length || captureById.size !== rawDemos.length) {
    throw new Error(
        `Capture manifest clip count (${captureManifest.clips.length} total, ${captureById.size} unique) does not match motion catalog (${rawDemos.length})`,
    );
}

export const demos = rawDemos.map((demo) => {
    const capture = captureById.get(demo.id);
    if (!capture) throw new Error(`Missing capture manifest entry for demo "${demo.id}"`);
    return {
        ...demo,
        captureKind: capture.captureKind,
        captureLabel: capture.captureLabel,
    };
});

export function demosForTrack(next) {
    if (!next) return demos.filter((demo) => !demo.preview);
    return [...demos.filter((demo) => demo.preview), ...demos.filter((demo) => !demo.preview)];
}

export function motionGuide(demo, next) {
    return next && demo.nextGuide ? demo.nextGuide : demo.guide;
}
