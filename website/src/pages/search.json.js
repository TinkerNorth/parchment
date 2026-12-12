import { pages, titleFor } from "../lib/content.mjs";
const aliases = {
    "guides/start/": [
        "getting started",
        "quick start",
        "quickstart",
        "install",
        "install parchment",
        "installation",
        "setup",
        "set up your app",
        "gradle dependency",
        "add parchment",
    ],
    "guides/bridge/": [
        "recyclerview",
        "recyclerview bridge",
        "use recyclerview",
        "androidx bridge",
        "recycler view",
    ],
    "releases/": ["changelog", "change log", "release notes", "releases"],
    "donate/": ["donate", "donations", "sponsor", "support"],
};
export function GET() {
    return Response.json(
        pages
            .filter((p) => p.kind)
            .map((p) => ({
                title: p.title,
                aliases: aliases[p.path.slice(p.prefix.length)],
                kind: titleFor(p.kind),
                group: p.group,
                path: p.path,
                version: p.next ? "next" : "stable",
                terms: (p.terms || "") + " " + (p.description || ""),
            })),
    );
}
