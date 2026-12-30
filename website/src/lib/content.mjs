import { trimDescription } from "./guides.mjs";
import { trackName } from "./paths.mjs";

export { guideLink } from "./markdown.mjs";
export { guides } from "./guide-catalog.mjs";
export { allPages, pagesFor, otherTrackPath } from "./page-graph.mjs";

export const titleFor = (kind) =>
    ({
        demos: "Motion lab",
        guides: "Guides",
        api: "API reference",
        samples: "Samples",
        releases: "Releases",
        donate: "Support",
    })[kind];
export const summaryFor = (p) =>
    p.description ||
    {
        demos: p.next
            ? "Explore 3D spatial motion, swipeable card deck, Material 3 carousels, and modern interactions alongside paired comparisons."
            : "Compare Parchment snap vs paging, paired parallax, scrubbing, 416 dp reflow, masonry vs justified, undo, nested shelves, and chapters.",
        guides: "Set up Parchment in your Android app with Gradle, XML, Kotlin and Java examples.",
        api: "Browse Android collection views, adapters, layouts and the optional RecyclerView bridge.",
        samples:
            "Try Parchment on Android with local examples and follow the code behind each layout.",
        releases: "What changed in Parchment for Android.",
        donate: "Support Tinker North’s work on Parchment, a free open-source Android library.",
    }[p.kind] ||
    "Use Parchment to add snapping lists, adaptive grids, mosaics, photo galleries, carousels, and paired scrolling to an Android app.";
export const descriptionFor = (p) =>
    trimDescription((p.next ? `Parchment ${trackName(true)} preview. ` : "") + summaryFor(p));
