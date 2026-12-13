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

export function renderTutorial(source) {
    return source.replace(/{{([^{}]+)}}/g, (_, key) => {
        if (!Object.hasOwn(fields, key)) throw Error("Unknown field " + key);
        return fields[key];
    });
}
