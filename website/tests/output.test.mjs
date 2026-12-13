import assert from "node:assert/strict";
import { readFileSync, readdirSync, statSync } from "node:fs";
import { join, sep } from "node:path";
import { test } from "node:test";
import { fileURLToPath } from "node:url";
import { demos } from "../src/lib/motion.mjs";
import MarkdownIt from "markdown-it";
import { nextRef, stable } from "../src/lib/paths.mjs";

const site = new URL(process.env.SITE_URL || "https://parchment.tinkernorth.com/");
if (!site.pathname.endsWith("/")) site.pathname += "/";
const dist = fileURLToPath(new URL("../dist/", import.meta.url));
const files = new Set(
    readdirSync(dist, { recursive: true })
        .filter((name) => statSync(join(dist, name)).isFile())
        .map((name) => name.split(sep).join("/")),
);
const read = (name) => readFileSync(join(dist, name), "utf8");
const { unescapeAll } = new MarkdownIt().utils;

function inspect(html) {
    const ids = new Set();
    const duplicateIds = [];
    const links = new Set();
    const references = new Set();
    const canonicals = [];
    const elements = [];
    const elementsById = new Map();
    const sources = [];
    let noIndex = false;
    const markup = html.replace(/<!--[\s\S]*?-->|(<(script|style)\b[^>]*>)[\s\S]*?<\/\2>/gi, "$1");
    for (const [tag, name] of markup.matchAll(/<([a-z][\w:-]*)(?:[^<>"']|"[^"]*"|'[^']*')*>/gi)) {
        const attrs = {};
        const body = tag.slice(name.length + 1, tag.endsWith("/>") ? -2 : -1);
        for (const [, key, double, single, bare] of body.matchAll(
            /\s+([\w:-]+)(?:\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+)))?/g,
        )) {
            attrs[key] = unescapeAll(double ?? single ?? bare ?? "");
        }
        elements.push({ name, attrs });
        if (attrs.id) {
            if (ids.has(attrs.id)) duplicateIds.push(attrs.id);
            ids.add(attrs.id);
            elementsById.set(attrs.id, { name, attrs });
        }
        if (name === "source") sources.push(attrs);
        if (name === "a" && attrs.href) links.add(attrs.href);
        if (name === "meta" && attrs.name === "robots" && /\bnoindex\b/i.test(attrs.content))
            noIndex = true;
        if (name === "link" && attrs.rel === "canonical") canonicals.push(attrs.href);
        if (attrs.href !== undefined) references.add(attrs.href);
        for (const key of ["src", "poster", "data-film", "data-poster"]) {
            if (attrs[key] !== undefined) references.add(attrs[key]);
        }
    }
    return {
        html,
        ids,
        duplicateIds,
        links,
        references,
        canonicals,
        elements,
        elementsById,
        sources,
        noIndex,
    };
}

const pages = new Map();
for (const name of files) {
    if (name.endsWith(".html"))
        pages.set(name.replace(/(^|\/)index\.html$/, "$1"), inspect(read(name)));
}

test("the main routes exist on both tracks", () => {
    for (const prefix of ["", "next/"]) {
        for (const path of [
            "",
            "guides/",
            "guides/start/",
            "guides/bridge/",
            "api/",
            "samples/",
            "releases/",
        ]) {
            assert.ok(pages.has(prefix + path), `Missing /${prefix}${path}`);
        }
    }
    for (const path of ["donate/", "guides/grid/", "guides/adapters/", "next/guides/adaptive/"]) {
        assert.ok(pages.has(path), `Missing /${path}`);
    }
});

test("each page has exactly one canonical URL on its deployment path", () => {
    assert.equal(site.protocol, "https:");
    for (const [path, page] of pages) {
        if (path === "404.html") continue;
        assert.deepEqual(page.canonicals, [new URL(path, site).href], `Canonical on /${path}`);
    }
});

test("only published pages are indexable and listed in the sitemap", () => {
    assert.ok(pages.has("404.html"));
    const expected = [];
    for (const [path, page] of pages) {
        const excluded = path === "404.html" || path.startsWith("next/");
        assert.equal(page.noIndex, excluded, `Robots directive on /${path}`);
        if (!excluded) expected.push(new URL(path, site).href);
    }
    const locations = [...read("sitemap.xml").matchAll(/<loc>([^<]+)<\/loc>/g)].map(([, url]) =>
        unescapeAll(url),
    );
    assert.deepEqual(locations.sort(), expected.sort());
    assert.ok(read("robots.txt").includes(`Sitemap: ${new URL("sitemap.xml", site).href}`));
});

test("search covers each non-home content page in its own version", () => {
    const entries = JSON.parse(read("search.json"));
    const expected = [...pages.keys()].filter((path) => !["", "next/", "404.html"].includes(path));
    const paths = entries.map((item) => item.path);
    assert.deepEqual(paths.filter((path) => !path.includes("#")).sort(), expected.sort());
    assert.equal(new Set(paths).size, paths.length, "Search destinations must be unique");
    for (const { path, title, version } of entries) {
        const [route, id] = path.split("#");
        if (id) assert.ok(pages.get(route)?.ids.has(id), `Missing target /${path}`);
        assert.ok(title.trim(), `Missing title for /${path}`);
        assert.equal(
            version,
            path === "donate/" ? "shared" : path.startsWith("next/") ? "next" : "stable",
            path,
        );
    }
});

test("all demos and API declarations have search links and older member numbers still work", () => {
    const entries = JSON.parse(read("search.json"));
    const api = JSON.parse(readFileSync(new URL("../src/data/api.json", import.meta.url), "utf8"));
    for (const [version, prefix] of [
        ["stable", ""],
        ["next", "next/"],
    ]) {
        const links = entries.filter((entry) => entry.version === version);
        assert.deepEqual(
            links.filter((entry) => entry.kind === "Demo").map((entry) => entry.path),
            demos
                .filter((demo) => prefix || !demo.preview)
                .map((demo) => prefix + "#demo-" + demo.id),
        );
        for (const { name, members } of api[version]) {
            const path = prefix + "api/" + name + "/";
            const declarations = links.filter((entry) => entry.path.startsWith(path + "#"));
            assert.equal(declarations.length, members.length, path);
            for (const [i, entry] of declarations.entries()) {
                assert.ok(members[i].endsWith(entry.title), entry.path);
                assert.equal(entry.group, name);
                assert.ok(pages.get(path).ids.has("member-" + i), path);
                assert.ok(pages.get(path).links.has(entry.path.slice(path.length)), entry.path);
            }
        }
    }
});

test("every built HTML page has unique id attributes", () => {
    for (const [path, page] of pages) {
        assert.deepEqual(page.duplicateIds, [], `Duplicate IDs on /${path}`);
    }
});

test("internal links, assets and fragment targets resolve under the configured base", () => {
    for (const [path, page] of pages) {
        for (const ref of page.references) {
            const context = `/${path} → ${ref}`;
            assert.ok(ref.trim(), `Empty URL on /${path}`);
            const url = new URL(ref, new URL(path, site));
            if (url.origin !== site.origin) continue;
            assert.ok(
                url.pathname.startsWith(site.pathname),
                `Outside deployment path: ${context}`,
            );
            const target = decodeURIComponent(url.pathname.slice(site.pathname.length));
            const destination = pages.get(target);
            if (!destination) {
                assert.ok(
                    files.has(target) && !target.endsWith(".html"),
                    `Missing target: ${context}`,
                );
                continue;
            }
            const id = decodeURIComponent(url.hash.slice(1));
            if (id && id.toLowerCase() !== "top") {
                assert.ok(destination.ids.has(id), `Missing fragment: ${context}`);
            }
        }
    }
});

test("public output contains no workstation or CI checkout paths", () => {
    for (const name of files) {
        if (!/\.(html|css|m?js|json|xml|svg|txt|map)$/.test(name)) continue;
        const leak = read(name).match(
            /file:\/\/\/|\/Users\/[^/]+\/|\/home\/runner\/work\/|\/private\/(tmp|var\/folders)\/|[A-Z]:\\Users\\/i,
        );
        assert.equal(leak?.[0], undefined, name);
    }
});

test("installation coordinates distinguish published artifacts from the local source build", () => {
    const coordinates = (html) =>
        new Set(html.match(/mobi\.parchment:parchment(?:-recyclerview)?:[\w.+-]+/g));
    const core = "mobi.parchment:parchment:";
    const bridge = "mobi.parchment:parchment-recyclerview:";
    assert.deepEqual(coordinates(pages.get("guides/start/").html), new Set([core + stable]));
    assert.deepEqual(coordinates(pages.get("guides/bridge/").html), new Set([bridge + stable]));
    const preview = pages.get("next/guides/start/").html;
    assert.ok(preview.includes(nextRef), "Checkout command must pin the documented revision");
    assert.ok(preview.includes("-Dmaven.repo.local="));
    assert.ok(
        pages.get("next/guides/bridge/").html.includes("start/#test-a-feature-from-your-own-app"),
    );
    for (const [path, page] of pages) {
        if (path !== "next/guides/start/")
            assert.doesNotMatch(page.html, /publishToMavenLocal/, path);
    }
    const local = preview.match(/-PVERSION_NAME=(\d+\.\d+\.\d+-local)\b/)?.[1];
    assert.ok(local, "Next needs a distinct local staging version");
    assert.deepEqual(coordinates(preview), new Set([core + local, bridge + local]));
    for (const [path, page] of pages) {
        for (const coordinate of coordinates(page.html)) {
            const version = path.startsWith("next/") ? local : stable;
            assert.ok(
                [core + version, bridge + version].includes(coordinate),
                `/${path} shows ${coordinate}`,
            );
        }
    }
});

test("donation links match the repository funding accounts", () => {
    const yaml = readFileSync(new URL("../../.github/FUNDING.yml", import.meta.url), "utf8");
    const providers = {
        github: "https://github.com/sponsors/",
        ko_fi: "https://ko-fi.com/",
        buy_me_a_coffee: "https://buymeacoffee.com/",
    };
    const links = [...pages.get("donate/").links];
    for (const [provider, prefix] of Object.entries(providers)) {
        const handle = yaml.match(new RegExp(`^${provider}:\\s*\\[?([\\w-]+)\\]?\\s*$`, "m"))?.[1];
        assert.ok(handle, `Missing funding account for ${provider}`);
        assert.deepEqual(
            links.filter((url) => url.startsWith(prefix)),
            [prefix + handle],
        );
    }
});

test("every Android demo has a downloadable animated loop and one media source", () => {
    const paths = (extension) =>
        [...files]
            .filter((path) => path.endsWith(extension) && /^(motion|gifs)\//.test(path))
            .sort();
    assert.deepEqual(paths(".mp4"), demos.map((d) => "motion/" + d.id + ".mp4").sort());
    assert.deepEqual(paths(".gif"), demos.map((d) => "gifs/" + d.id + ".gif").sort());
    for (const { id, sample, preview } of demos) {
        const gif = readFileSync(join(dist, "gifs", id + ".gif"));
        assert.equal(gif.toString("ascii", 0, 6), "GIF89a", id);
        assert.equal(gif.readUInt16LE(6), 390, id);
        assert.equal(gif.readUInt16LE(8), 260, id);
        assert.ok(gif.includes(Buffer.from("NETSCAPE2.0\x03\x01\x00\x00")), id);
        assert.ok(gif.toString("latin1").split("\x21\xf9\x04").length > 30, id);
        for (const prefix of preview ? ["next/"] : ["", "next/"]) {
            const page = pages.get(prefix + "samples/" + sample + "/");
            assert.ok(page.html.includes("motion/" + id + ".mp4"), sample);
            assert.ok(page.html.includes("gifs/" + id + ".gif"), sample);
        }
    }
});

test("every showcase demo exposes a positive manifest duration and defers video loading via media source", () => {
    for (const route of ["", "next/"]) {
        const page = pages.get(route);
        assert.ok(page, `Missing showcase page /${route}`);
        const film = page.elementsById.get("film");
        assert.ok(film && film.name === "video", `Missing #film video on /${route}`);
        assert.equal(
            film.attrs.src,
            undefined,
            `#film must not carry a raw src attribute on /${route}`,
        );
        const expectedSrc = new URL("motion/" + demos[0].id + ".mp4", site).pathname;
        const noScriptSource = page.sources.find(
            (source) =>
                source.media === "not (scripting: enabled)" &&
                source.type === "video/mp4" &&
                source.src === expectedSrc,
        );
        assert.ok(noScriptSource, `Missing no-script <source> fallback on /${route}`);
        for (const { id } of demos) {
            const panel = page.elementsById.get("story-" + id);
            assert.ok(panel, `Missing panel story-${id} on /${route}`);
            const duration = Number(panel.attrs["data-duration"]);
            assert.ok(
                Number.isFinite(duration) && duration > 0,
                `Expected positive data-duration for story-${id} on /${route}, got ${panel.attrs["data-duration"]}`,
            );
        }
    }
});

test("showcase static HTML preserves downloadable thumbnails and hides copy controls without scripting", () => {
    for (const route of ["", "next/"]) {
        const page = pages.get(route);
        assert.ok(page, `Missing showcase page /${route}`);
        for (const { id } of demos) {
            const thumb = page.elementsById.get("demo-" + id);
            assert.ok(
                thumb && thumb.name === "a",
                `Missing thumbnail anchor #demo-${id} on /${route}`,
            );
            assert.equal(
                thumb.attrs.href,
                new URL("gifs/" + id + ".gif", site).pathname,
                `Thumbnail #demo-${id} href on /${route}`,
            );
            assert.equal(
                thumb.attrs.download,
                "parchment-" + id + ".gif",
                `Thumbnail #demo-${id} download attribute on /${route}`,
            );
        }
        const copyButtons = page.elements.filter(
            (el) => el.name === "button" && /\bcopy-link\b/.test(el.attrs.class || ""),
        );
        assert.equal(copyButtons.length, demos.length, `Copy link button count on /${route}`);
        for (const button of copyButtons) {
            assert.equal(button.attrs.type, "button", `Copy link type on /${route}`);
            assert.notEqual(
                button.attrs.hidden,
                undefined,
                `Copy link button must carry hidden attribute on /${route}`,
            );
        }
        const manualInputs = page.elements.filter(
            (el) => el.name === "input" && /\bmanual-link\b/.test(el.attrs.class || ""),
        );
        assert.equal(manualInputs.length, demos.length, `Manual link input count on /${route}`);
        for (const input of manualInputs) {
            assert.equal(input.attrs.type, "text", `Manual link type on /${route}`);
            assert.equal(
                input.attrs["aria-label"],
                "Demo link",
                `Manual link aria-label on /${route}`,
            );
            assert.notEqual(
                input.attrs.readonly,
                undefined,
                `Manual link must be readonly on /${route}`,
            );
            assert.notEqual(
                input.attrs.hidden,
                undefined,
                `Manual link must carry hidden attribute on /${route}`,
            );
        }
    }
});
