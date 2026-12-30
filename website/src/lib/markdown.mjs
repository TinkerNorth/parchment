import MarkdownIt from "markdown-it";
import { gitType, source } from "./git-source.mjs";
import { textOf } from "./guides.mjs";
import { repo, slug, stable, to } from "./paths.mjs";

const md = new MarkdownIt({ html: false });
const carouselScreen = "/screens/compose-carousel-focus.png";
const masonryScreen = "/screens/compose-masonry.png";
const galleryScreens = new Map([
    [carouselScreen, [904, 1400]],
    [masonryScreen, [904, 1400]],
    ["/screens/spatial-3d.png", [1080, 2400]],
    ["/screens/card-deck.png", [1080, 2400]],
    ["/screens/compose-showcase-3d.png", [1080, 2400]],
    ["/screens/compose-showcase-carousel.png", [1080, 2400]],
    ["/screens/compose-showcase-deck.png", [1080, 2400]],
    ["/screens/tv-browse-views.png", [1920, 1080]],
    ["/screens/tv-spatial-3d.png", [1920, 1080]],
    ["/screens/tv-card-deck.png", [1920, 1080]],
    ["/screens/tv-browse-compose.png", [1920, 1080]],
    ["/screens/tv-browse-compose-carousel.png", [1920, 1080]],
]);
const escape = md.utils.escapeHtml;
const code = (language, example) =>
    `<div class="block"><div><span>${escape(language || "Code")}</span><button type="button" class="copy" hidden>Copy</button></div><pre tabindex="0"><code>${escape(example.trimEnd())}</code></pre></div>`;
md.renderer.rules.fence = (tokens, i) => code(tokens[i].info, tokens[i].content);
md.renderer.rules.table_open = () => '<div class="tablewrap" tabindex="0"><table>';
md.renderer.rules.table_close = () => "</table></div>";
const documentGuides = new Map([
    ["docs/ADAPTER_UPDATES.md", "update-data"],
    ["recyclerview/README.md", "bridge"],
    ["examples/compose/README.md", "compose"],
    ["docs/TESTING.md", "testing"],
]);
const nextDocumentGuides = new Map([
    ["compose-native/README.md", "compose-native"],
    ["coroutines/README.md", "coroutines"],
]);
export const archiveChecks = {
    file: "docs/COMPATIBILITY_MATRIX.md",
    anchor: "archive-checks-in-the-source-preview",
    guide: "adapter-updates-and-reuse",
};
const setupAnchor = "try-the-preview-in-another-app";
const integrationGuides = new Map([
    ["docs/guides/jetpack.md", setupAnchor],
    ["docs/guides/paging3.md", "paging-3"],
]);
export function guideLink(url, file, ref) {
    if (url.startsWith("/")) return to(url);
    if (url.startsWith("#") && !file) return url;
    const rootUrl = new URL(repo + "/blob/" + ref + "/");
    const target = new URL(url, new URL(file, rootUrl));
    if (target.origin !== rootUrl.origin || !target.pathname.startsWith(rootUrl.pathname))
        return target.href;
    const path = decodeURIComponent(target.pathname.slice(rootUrl.pathname.length));
    const anchor = target.hash.slice(1);
    const prefix = ref === stable ? "" : "next/";
    if (path === "docs/USAGE.md") return to(prefix + "guides/" + (anchor ? anchor + "/" : ""));
    if (ref !== stable && path === archiveChecks.file && anchor === archiveChecks.anchor)
        return to(prefix + "guides/" + archiveChecks.guide + "/#" + anchor);
    if (ref !== stable && integrationGuides.has(path)) {
        if (gitType(ref, path) !== "blob") throw Error("Missing guide " + path);
        if (anchor) {
            const headings = sections(source(ref, path), ["h2"]);
            if (headings.filter(({ title }) => slug(title) === anchor).length !== 1)
                throw Error("Expected one guide section for #" + anchor + " in " + path);
        }
        const id = anchor || integrationGuides.get(path);
        const page = id === setupAnchor ? "start" : "compose";
        return to(prefix + "guides/" + page + "/#" + id);
    }
    const topic =
        documentGuides.get(path) || (ref !== stable ? nextDocumentGuides.get(path) : undefined);
    if (
        anchor &&
        (topic === "compose" ||
            topic === "compose-native" ||
            topic === "coroutines" ||
            path === "compose/README.md" ||
            path === "checks/mosaic-trial/README.md")
    ) {
        const headings = [...source(ref, path).matchAll(/^#{1,6} (.+)$/gm)];
        if (headings.filter(([, name]) => slug(textOf(name)) === anchor).length !== 1) {
            throw Error("Expected one README section for #" + anchor + " in " + path);
        }
    }
    if (topic && !(anchor && topic === "compose")) {
        return to(prefix + "guides/" + topic + "/" + (anchor ? "#" + anchor : ""));
    }
    if (path === "CHANGELOG.md") return to(prefix + "releases/");
    if (path.endsWith("/README.md")) {
        const dir = path.slice(0, -"/README.md".length);
        if (
            dir &&
            !dir.endsWith("/") &&
            gitType(ref, path) === "blob" &&
            gitType(ref, dir) === "tree"
        ) {
            return repo + "/tree/" + ref + "/" + dir + (anchor ? "#" + anchor : "");
        }
    }
    if (gitType(ref, path) === "tree") return repo + "/tree/" + ref + "/" + path.replace(/\/$/, "");
    return target.href;
}
export function render(raw, file, ref) {
    const parsed = md.parse(raw, {});
    const seen = new Set();
    const outline = [];
    parsed.forEach((token, i) => {
        if (token.type === "heading_open") {
            const name = textOf(parsed[i + 1].content);
            const key = slug(name);
            let id = key;
            for (let n = 2; seen.has(id); n++) id = key + "-" + n;
            token.attrSet("id", id);
            if (token.tag === "h2") outline.push({ name, id });
            seen.add(id);
        }
        for (const child of token.children || []) {
            const screenDims =
                child.type === "image" ? galleryScreens.get(child.attrGet("src")) : null;
            if (screenDims) {
                child.attrSet("src", to(child.attrGet("src")));
                child.attrSet(
                    "class",
                    screenDims[0] > screenDims[1]
                        ? "gallery-screen gallery-screen-tv"
                        : "gallery-screen",
                );
                child.attrSet("width", String(screenDims[0]));
                child.attrSet("height", String(screenDims[1]));
                child.attrSet("loading", "lazy");
                child.attrSet("decoding", "async");
            }
            const url = child.attrGet("href");
            if (
                !url ||
                url.startsWith("https:") ||
                url.startsWith("http:") ||
                url.startsWith("mailto:")
            )
                continue;
            child.attrSet("href", guideLink(url, file, ref));
        }
    });
    return {
        html: md.renderer.render(parsed, md.options, {}),
        snippets: parsed
            .filter((token) => token.type === "fence" || token.type === "code_block")
            .map((token) => ({
                language: token.info.trim(),
                source: token.content.trimEnd(),
            })),
        outline,
        terms: textOf(raw).replace(/\s+/g, " "),
    };
}

// Source positions come from the parser so fenced examples and nested lists
// cannot accidentally become pages or receive headings.
export function sections(raw, levels) {
    const lines = raw.split("\n");
    const tokens = md.parse(raw, {});
    const headers = [];
    for (const [index, token] of tokens.entries()) {
        if (token.type === "heading_open" && token.level === 0 && levels.includes(token.tag)) {
            headers.push({
                title: tokens[index + 1].content,
                start: token.map[0],
                end: token.map[1],
            });
        }
    }
    return headers.map(({ title, end }, index) => ({
        title,
        body: lines
            .slice(end, headers[index + 1]?.start)
            .join("\n")
            .trim(),
    }));
}

export function editParagraphs(raw, edits) {
    const lines = raw.split("\n");
    const paragraphs = md
        .parse(raw, {})
        .filter((token) => token.type === "paragraph_open" && token.level === 0);
    const changes = edits.map(([marker, apply]) => {
        const matches = paragraphs.filter(({ map: [start] }) => lines[start].startsWith(marker));
        if (matches.length !== 1) throw Error("Expected one guide paragraph beginning " + marker);
        const [start, end] = matches[0].map;
        return { start, end, value: apply(lines.slice(start, end).join("\n")) };
    });
    for (const { start, end, value } of changes.sort((a, b) => b.start - a.start)) {
        lines.splice(start, end - start, value);
    }
    return lines.join("\n");
}
