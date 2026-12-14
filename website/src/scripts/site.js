import { artwork, prints } from "../lib/artwork.mjs";
import { announce } from "./announce.js";
import { trackLabel as versionTrackLabel } from "../lib/paths.mjs";
import { createSearchIndex, searchGroups } from "../lib/search.mjs";
const $ = (selector) => document.querySelector(selector);
const all = (selector) => [...document.querySelectorAll(selector)];
const page = document.documentElement;
const { base, version } = page.dataset;
const match = (value, term) =>
    term
        .trim()
        .toLowerCase()
        .split(/[\s-]+/)
        .every((word) => value.toLowerCase().includes(word));
const menu = $("#menu");
const nav = $("#main-nav");
const inNav = (node) => node !== nav && nav.contains(node);
const versions = $(".version");
const compact = matchMedia("(max-width: 869px)");
let navFocused = false;
let menuFocused = false;
function menuOpen(open) {
    nav.classList.toggle("show", open);
    menu.setAttribute("aria-expanded", String(open));
    if (!open && compact.matches) navFocused = false;
}
function placeMenu() {
    const active = document.activeElement;
    const inside = inNav(active) || (navFocused && active === document.body);
    const onMenu = menu.contains(active) || (menuFocused && active === document.body);
    menuOpen(false);
    if (compact.matches) {
        nav.tabIndex = -1;
        if (menu.nextElementSibling !== nav) menu.after(nav);
        if (inside) menu.focus();
    } else {
        nav.removeAttribute("tabindex");
        const searchTrigger = $("#find");
        if (nav.nextElementSibling !== searchTrigger) searchTrigger.before(nav);
        if (inside && active instanceof HTMLElement && inNav(active)) {
            active.focus();
        } else if (!inside && onMenu) {
            nav.querySelector("a")?.focus();
        }
    }
    const current = document.activeElement;
    navFocused = inNav(current);
    menuFocused = menu.contains(current);
}
function closeOutside({ target }) {
    if (versions?.open && !versions.contains(target)) versions.open = false;
    if (nav.classList.contains("show") && !menu.contains(target) && !nav.contains(target))
        menuOpen(false);
}
menu.hidden = false;
menu.onclick = () => menuOpen(!nav.classList.contains("show"));
compact.addEventListener("change", placeMenu);
placeMenu();
document.addEventListener("click", (ev) => {
    if (!inNav(ev.target)) navFocused = false;
    if (!menu.contains(ev.target)) menuFocused = false;
    closeOutside(ev);
});
document.addEventListener("focusin", (ev) => {
    navFocused = inNav(ev.target);
    menuFocused = menu.contains(ev.target);
    closeOutside(ev);
});
nav.addEventListener("focusout", (ev) => {
    if (!compact.matches && !inNav(ev.relatedTarget)) navFocused = false;
});
menu.addEventListener("focusout", (ev) => {
    if (compact.matches && !menu.contains(ev.relatedTarget)) menuFocused = false;
});
const theme = $("#theme");
theme.hidden = false;
theme.onclick = () => {
    const dark = page.classList.toggle("night");
    try {
        localStorage.setItem("theme", dark ? "dark" : "light");
    } catch {}
};
const topics = $("aside details");
if (topics) {
    const wide = matchMedia("(min-width:870px)");
    function position() {
        topics.open = wide.matches;
        const a = $("aside a[aria-current]");
        if (a && wide.matches) $("aside").scrollTop = Math.max(0, a.offsetTop - 230);
    }
    wide.addEventListener("change", position);
    position();
}
for (const button of all(".copy")) {
    button.hidden = false;
    button.onclick = async () => {
        const pre = button.closest(".block").querySelector("pre");
        try {
            await navigator.clipboard.writeText(pre.textContent);
            announce("Code copied");
        } catch {
            getSelection()?.selectAllChildren(pre);
            announce("Code selected. Copy it with your device controls.");
        }
    };
}
const compactMedia = matchMedia("(max-width: 480px), (max-height: 480px)");
for (const figure of all(".sample-film")) {
    const video = figure.querySelector("video[data-film]");
    const play = figure.querySelector(".sample-play");
    if (!video || !play) continue;
    video.controls = false;
    video.querySelector("source")?.remove();
    if (video.hasAttribute("src")) {
        video.removeAttribute("src");
        video.load();
    }
    video.tabIndex = -1;
    play.hidden = false;
    let activated = false;
    let failed = false;
    let playGeneration = 0;

    function recover() {
        if (!activated) return;
        activated = false;
        failed = true;
        playGeneration += 1;
        const restoreFocus = document.activeElement === video;
        video.pause();
        video.removeAttribute("src");
        video.load();
        video.controls = false;
        video.tabIndex = -1;
        video.onclick = activate;
        play.hidden = false;
        if (restoreFocus) play.focus({ preventScroll: true });
        announce("Video unavailable. Try again or download the GIF.");
    }

    function activate() {
        if (activated) return;
        activated = true;
        if (failed) {
            failed = false;
            announce("");
        }
        const generation = ++playGeneration;
        const source =
            compactMedia.matches && video.dataset.compact
                ? video.dataset.compact
                : video.dataset.film;
        const returnFocus = document.activeElement === play;
        video.onclick = null;
        video.querySelector("source")?.remove();
        video.src = source;
        video.controls = true;
        video.removeAttribute("tabindex");
        play.hidden = true;
        if (returnFocus) video.focus({ preventScroll: true });
        video.play().catch((error) => {
            if (generation !== playGeneration) return;
            if (
                video.hasAttribute("src") &&
                (error?.name === "NotSupportedError" || Boolean(video.error))
            ) {
                recover();
            }
        });
    }

    video.onerror = () => {
        if (!video.error || !video.hasAttribute("src")) return;
        recover();
    };
    play.onclick = activate;
    video.onclick = activate;
}
function print(name, mode, index) {
    const img = new Image();
    img.className = "p-" + name;
    if (mode === "adaptive") img.loading = "lazy";
    Object.assign(img, artwork(name, mode, index));
    img.alt = "";
    return img;
}
const scene = $("#scene");
if (scene) {
    $(".controller").hidden = false;
    let mode = "mosaic",
        offset = 0;
    function draw() {
        scene.className = "scene " + mode;
        scene.setAttribute("aria-label", "Coastal illustrations in a " + mode);
        scene.replaceChildren(
            ...Array.from({ length: mode === "grid" ? 6 : 3 }, (_, i) =>
                print(prints[(i + offset) % prints.length], mode, i),
            ),
        );
        for (const b of all("[data-mode]")) b.setAttribute("aria-pressed", b.dataset.mode === mode);
    }
    for (const b of all("[data-mode]"))
        b.onclick = () => {
            mode = b.dataset.mode;
            draw();
        };
    for (const b of all("[data-shift]"))
        b.onclick = () => {
            offset = (offset + Number(b.dataset.shift) + prints.length) % prints.length;
            draw();
        };
}
const width = $("#width");
if (width) {
    $(".lab").hidden = false;
    const tiles = $("#tiles");
    tiles.replaceChildren(...prints.map((name) => print(name, "adaptive")));
    function resize() {
        const w = Number(width.value);
        const n = Math.max(1, Math.floor((w - 2 * 16 + 12) / (120 + 12)));
        const colW = ((w - 2 * 16 - (n - 1) * 12) / n).toFixed(1);
        $("#size").textContent = w + " dp";
        $("#count").textContent = n === 1 ? "1 column" : n + " columns";
        const colWidthEl = $("#col-width");
        if (colWidthEl) colWidthEl.textContent = colW + " dp per column";
        tiles.style.width = (100 * w) / 700 + "%";
        tiles.style.gridTemplateColumns = "repeat(" + n + ",minmax(0,1fr))";
        for (const b of all("[data-width]"))
            b.setAttribute("aria-pressed", Number(b.dataset.width) === w);
    }
    width.oninput = resize;
    for (const b of all("[data-width]"))
        b.onclick = () => {
            width.value = b.dataset.width;
            resize();
        };
    resize();
}
const filter = $("#filter");
if (filter) {
    $(".filters").hidden = false;
    const topic = $("#topic");
    function update() {
        let count = 0;
        for (const group of all("[data-group]")) {
            const visible = !topic.value || topic.value === group.dataset.group;
            let matches = 0;
            for (const a of group.querySelectorAll("[data-filter]")) {
                a.hidden =
                    !visible ||
                    !match(
                        a.textContent + " " + a.dataset.filter + " " + group.dataset.group,
                        filter.value,
                    );
                if (!a.hidden) matches++;
            }
            group.hidden = !matches;
            count += matches;
        }
        $("#results").textContent = count === 1 ? "1 result" : count + " results";
    }
    filter.oninput = update;
    topic.onchange = update;
    update();
}
const dialog = $("#finder"),
    input = $("#search"),
    hits = $("#hits"),
    status = $("#search-status"),
    find = $("#find");
const androidNotice = "Parchment runs on Android. This demo shows Android’s native edge response.";
let results;
let pendingIndex;
let openGeneration = 0;
function node(tag, text) {
    const el = document.createElement(tag);
    if (text) el.textContent = text;
    return el;
}
function trackLabel(track) {
    if (track === "shared") return "All versions";
    return versionTrackLabel(track === "next");
}
function statusCount({ version: track, items }) {
    const noun = items.length === 1 ? " result" : " results";
    if (track === "next") return items.length + " preview" + noun;
    if (track === "shared") return items.length + " shared" + noun;
    return items.length + " stable" + noun;
}
function searchLink(item, label, describeStretch) {
    const a = node("a");
    a.href = base + item.path;
    if (describeStretch && item.path.endsWith("#demo-stretch")) {
        a.setAttribute("aria-describedby", "search-note");
    }
    const body = node("div");
    body.append(
        node("strong", item.title),
        node("small", item.group ? item.group + " · " + label : label),
    );
    a.append(node("span", item.kind === "API reference" ? "API" : item.kind), body);
    return a;
}
function searchSection(group, only, describeStretch) {
    const { version: track, items } = group;
    const label = trackLabel(track);
    const title = node("h2", (only ? "Only available in " : "") + label);
    title.id = "results-" + track;
    const section = node("section");
    section.setAttribute("aria-labelledby", title.id);
    section.append(title);
    const limit = 6;
    for (const item of items.slice(0, limit))
        section.append(searchLink(item, label, describeStretch));
    if (items.length > limit) {
        const more = node("button", "Show " + (items.length - limit) + " more in " + label);
        more.type = "button";
        more.onclick = () => {
            const links = items
                .slice(limit)
                .map((item) => searchLink(item, label, describeStretch));
            more.replaceWith(...links);
            links[0].focus();
        };
        section.append(more);
    }
    return section;
}
function search() {
    if (!results) return;
    const groups = searchGroups(results, input.value, version);
    const showAndroidNotice =
        /(?:^|[^a-z0-9])(ios|iphone)(?:$|[^a-z0-9])/i.test(input.value) &&
        groups.some((group) => group.items.some((item) => item.path.endsWith("#demo-stretch")));
    if (!groups.length) {
        status.textContent = "No matches. Try another keyword.";
    } else if (showAndroidNotice) {
        const note = node("small", androidNotice);
        note.id = "search-note";
        note.setAttribute("role", "note");
        status.replaceChildren(groups.map(statusCount).join(" · ") + ". ", note);
    } else {
        status.textContent = groups.map(statusCount).join(" · ");
    }
    hits.replaceChildren();
    for (const group of groups) {
        const only = groups.length === 1 && group.version !== "shared" && group.version !== version;
        hits.append(searchSection(group, only, showAndroidNotice));
    }
    hits.scrollTop = 0;
}
async function loadIndex() {
    if (results) return results;
    if (!pendingIndex) {
        pendingIndex = fetch(base + "search.json")
            .then((response) => {
                if (!response.ok) throw Error();
                return response.json();
            })
            .then((entries) => {
                results = createSearchIndex(entries);
                pendingIndex = null;
                return results;
            })
            .catch((error) => {
                pendingIndex = null;
                throw error;
            });
    }
    return pendingIndex;
}
async function openSearch() {
    if (dialog.open) return;
    const generation = ++openGeneration;
    if (compact.matches && nav.contains(document.activeElement)) menu.focus();
    menuOpen(false);
    dialog.showModal();
    input.value = "";
    input.focus();
    if (!results) {
        status.textContent = "Loading the search index…";
        hits.replaceChildren();
        try {
            await loadIndex();
        } catch {
            if (dialog.open && generation === openGeneration && !results) {
                status.textContent = "Search is unavailable. Browse the guides or try again.";
            }
            return;
        }
        if (!dialog.open || generation !== openGeneration) return;
    }
    search();
}
$("#find kbd").dataset.shortcut = /Mac|iPhone|iPad/.test(navigator.userAgent) ? "⌘ K" : "Ctrl K";
find.hidden = false;
find.onclick = openSearch;
input.oninput = search;
hits.onclick = (event) => {
    if (
        event.target.closest("a") &&
        !event.ctrlKey &&
        !event.metaKey &&
        !event.shiftKey &&
        !event.altKey
    )
        dialog.close();
};
dialog.onkeydown = (ev) => {
    const items = [input, ...all("#hits a, #hits button")],
        idx = items.indexOf(document.activeElement);
    if (ev.key === "Escape") {
        ev.preventDefault();
        dialog.close();
        return;
    }
    if (ev.key === "Enter" && idx === 0) {
        ev.preventDefault();
        items[1]?.click();
    }
    if (ev.key === "ArrowDown" || ev.key === "ArrowUp") {
        ev.preventDefault();
        const next =
            idx === -1
                ? ev.key === "ArrowDown"
                    ? 0
                    : items.length - 1
                : (idx + (ev.key === "ArrowDown" ? 1 : -1) + items.length) % items.length;
        items[next].focus();
    }
};
document.addEventListener("keydown", (ev) => {
    if (
        ((ev.metaKey || ev.ctrlKey) && ev.key.toLowerCase() === "k") ||
        (ev.key === "/" && !/INPUT|SELECT|TEXTAREA/.test(ev.target.tagName))
    ) {
        ev.preventDefault();
        openSearch();
    }
    if (ev.key === "Escape") {
        if (versions?.open) {
            versions.open = false;
            versions.querySelector("summary").focus();
        }
        if (nav.classList.contains("show")) {
            menuOpen(false);
            menu.focus();
        }
    }
});
