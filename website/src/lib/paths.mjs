export const repo = "https://github.com/TinkerNorth/parchment";
export const stable = "2.4.0";
export const previewVersion = "2.5.0-local";
export const nextRef = "0ef323559b2a89351eee2abadfde0d6f7b04f76c";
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
