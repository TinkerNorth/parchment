import versions from "../../versions.json" with { type: "json" };

export const repo = "https://github.com/TinkerNorth/parchment";
export const stable = versions.stable.version;
export const releaseRef = versions.stable.commit;
export const publishedDate = versions.stable.published;
export const published = new Intl.DateTimeFormat("en-US", {
    dateStyle: "long",
    timeZone: "UTC",
}).format(new Date(versions.stable.published + "T00:00:00Z"));
export const nextRef = versions.next.commit;
export const localVersion = versions.next.localVersion;
export const artifactGroup = versions.artifacts.group;
export const coreArtifactId = versions.artifacts.core;
export const bridgeArtifactId = versions.artifacts.bridge;
export const adpfArtifactId = versions.artifacts.adpf;
export const coreArtifact = `${artifactGroup}:${coreArtifactId}`;
export const bridgeArtifact = `${artifactGroup}:${bridgeArtifactId}`;
export const adpfArtifact = `${artifactGroup}:${adpfArtifactId}`;
export const trackName = (next) => (next ? versions.next.label : stable);
export const trackLabel = (next) =>
    next
        ? `${versions.next.label} · ${versions.next.status}`
        : `${stable} · ${versions.stable.label}`;
export const eyebrowLabel = (next) => (next ? trackLabel(true) : "Parchment " + stable);
export const availabilityLabel = (preview) =>
    preview ? trackLabel(true) : "Available in " + stable;
export const sampleTrackLabel = (next) => (next ? versions.next.status.toLowerCase() : stable);
export const sampleCheckout = (next) => {
    const ref = next ? nextRef : stable;
    return [
        `git clone ${repo}.git`,
        "cd parchment",
        ...(next ? [`git fetch origin ${ref}`] : []),
        `git checkout --detach ${ref}`,
        "./gradlew :sample:installDebug",
    ].join("\n");
};
export const base = (import.meta.env?.BASE_URL || "/").replace(/\/$/, "");
export const to = (path = "") => base + "/" + path.replace(/^\//, "");
export const slug = (s) =>
    s
        .toLowerCase()
        .replace(/[’']/g, "")
        .replace(/[^a-z0-9]+/g, "-")
        .replace(/^-|-$/g, "");
export const funding = [
    {
        name: "GitHub Sponsors",
        url: "https://github.com/sponsors/TinkerNorth",
        description: "Sponsor ongoing maintenance and development on GitHub.",
    },
    {
        name: "Ko-fi",
        url: "https://ko-fi.com/tinkernorth",
        description: "Leave a tip for Tinker North through Ko-fi.",
    },
    {
        name: "Buy Me a Coffee",
        url: "https://buymeacoffee.com/tinkernorth",
        description: "Say thanks with a coffee and an optional note.",
    },
];
