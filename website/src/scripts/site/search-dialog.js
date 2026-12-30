import { $, all } from "./dom.js";
import { trackLabel as versionTrackLabel } from "../../lib/paths.mjs";
import { createSearchIndex, searchGroups } from "../../lib/search.mjs";
import { closeMenuForDialog } from "./navigation.js";
const page = document.documentElement;
const { base, version } = page.dataset;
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
    closeMenuForDialog();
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
});
