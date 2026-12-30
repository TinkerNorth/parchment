import captureManifest from "../../capture/manifest.json" with { type: "json" };
import catalog from "../data/demos.json" with { type: "json" };

const { clips } = captureManifest;
if (!Array.isArray(catalog) || !catalog.length || catalog.length !== clips.length) {
    throw new Error("Expected one entry in demos.json per capture manifest clip");
}

const seenIds = new Set();
export const demos = catalog.map((demo, index) => {
    const capture = clips[index];
    if (demo.id !== capture.id || demo.sample !== capture.sample) {
        throw new Error(
            `demos.json entry ${index} must match capture ${capture.id} (${capture.sample})`,
        );
    }
    if (seenIds.has(demo.id)) throw new Error(`Duplicate demo id "${demo.id}"`);
    seenIds.add(demo.id);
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
