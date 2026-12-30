import {
    artifactGroup,
    bridgeArtifact,
    coreArtifact,
    localVersion,
    nextRef,
    sampleCheckout,
    stable,
} from "./paths.mjs";

const publishedFields = {
    stable,
    group: artifactGroup,
    core: coreArtifact,
    bridge: bridgeArtifact,
};

const fields = {
    ...publishedFields,
    nextRef,
    localVersion,
    get sampleCheckoutNext() {
        return sampleCheckout(true);
    },
};

const composeFields = ["nextLabel", "showcase", "jetpack", "agp", "kotlin", "coroutinesStdlib"];
export const placeholderNames = [...Object.keys(fields), ...composeFields];

export const stableTutorials = ["start", "grid", "bridge", "adapters"];

export const nextTutorials = [
    "start",
    "grid",
    "spatial-3d",
    "card-deck",
    "m3-carousel",
    "android-tv",
    "compose-native-start",
];

function interpolate(source, values, additions = {}) {
    return source.replace(/{{([^{}]+)}}/g, (_, key) => {
        if (Object.hasOwn(additions, key)) return additions[key];
        if (!Object.hasOwn(values, key)) throw Error("Unknown field " + key);
        return values[key];
    });
}

export const renderStableTutorial = (source) => interpolate(source, publishedFields);
export const renderTutorial = (source, additions) => interpolate(source, fields, additions);

// A working-tree drift check can validate the template contract before the
// pinned checkout is available. Only the Next Compose partial receives source data.
export function checkPartial(raw, track, name) {
    const expected = track === "next" && name === "compose-choices.md" ? composeFields : [];
    const values = track === "next" ? fields : publishedFields;
    const seen = new Set();
    for (const [, key] of raw.matchAll(/{{([^{}]+)}}/g)) {
        if (!Object.hasOwn(values, key) && !expected.includes(key))
            throw Error("Unknown field " + key + " in " + name);
        seen.add(key);
    }
    for (const key of expected) {
        if (!seen.has(key)) throw Error("Missing field " + key + " in " + name);
    }
}
