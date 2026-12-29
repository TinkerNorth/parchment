import {
    artifactGroup,
    bridgeArtifact,
    coreArtifact,
    localVersion,
    nextRef,
    sampleCheckout,
    stable,
} from "./paths.mjs";

const fields = {
    stable,
    nextRef,
    localVersion,
    group: artifactGroup,
    core: coreArtifact,
    bridge: bridgeArtifact,
    sampleCheckoutNext: sampleCheckout(true),
};

export const placeholderNames = Object.keys(fields);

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

export function renderTutorial(source) {
    return source.replace(/{{([^{}]+)}}/g, (_, key) => {
        if (!Object.hasOwn(fields, key)) throw Error("Unknown field " + key);
        return fields[key];
    });
}
