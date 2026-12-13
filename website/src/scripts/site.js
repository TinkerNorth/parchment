import { stable } from "../lib/paths.mjs";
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
const toast = $("#toast");
let messageTimeout;
function announce(message) {
    clearTimeout(messageTimeout);
    toast.textContent = message;
    messageTimeout = setTimeout(() => toast.replaceChildren(), 2200);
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
const prints = ["light", "arch", "wharf", "spruce", "pool", "stacks"];
function print(name) {
    const img = new Image();
    img.className = "p-" + name;
    img.src = base + "assets/" + name + ".webp";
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
                print(prints[(i + offset) % prints.length]),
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
    tiles.replaceChildren(...prints.map(print));
    function resize() {
        const w = Number(width.value);
        const n = Math.max(1, Math.floor((w - 2 * 16 + 12) / (120 + 12)));
        $("#size").textContent = w + " dp";
        $("#count").textContent = n === 1 ? "1 column" : n + " columns";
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
    find = $("#find");
let results;
function node(tag, text) {
    const el = document.createElement(tag);
    if (text) el.textContent = text;
    return el;
}
function search() {
    if (!results) return;
    const term = input.value
        .trim()
        .toLowerCase()
        .replace(/[\s-]+/g, " ");
    const score = (r) =>
        r.aliases?.includes(term)
            ? 6
            : r.title.toLowerCase() === term
              ? 5
              : match(r.title, term)
                ? 4
                : r.kind === "API reference" && match(r.terms, term)
                  ? 3
                  : 2;
    const candidates = results
        .filter((r) =>
            term
                ? r.aliases?.includes(term) ||
                  match(r.title + " " + (r.group || "") + " " + r.terms, term)
                : r.path.match(/guides\/(start|grid|bridge|adaptive|adapters)\/$/),
        )
        .sort((a, b) => score(b) - score(a));
    let matches = candidates.filter((r) => r.version === version);
    const other = matches.length === 0;
    if (other) matches = candidates;
    const label = matches[0]?.version === "next" ? "Next · Source preview" : stable + " · Stable";
    hits.replaceChildren(
        node(
            "small",
            !matches.length
                ? "No matches. Try another keyword."
                : (other ? "Only available in " : "Results in ") + label,
        ),
    );
    for (const item of matches.slice(0, 18)) {
        const a = node("a");
        a.href = base + item.path;
        const body = node("div");
        body.append(node("strong", item.title), node("small", item.group || label));
        a.append(node("span", item.kind === "API reference" ? "API" : item.kind), body);
        hits.append(a);
    }
    hits.scrollTop = 0;
}
async function openSearch() {
    if (dialog.open) return;
    if (compact.matches && nav.contains(document.activeElement)) menu.focus();
    menuOpen(false);
    dialog.showModal();
    input.value = "";
    input.focus();
    if (!results) {
        hits.textContent = "Loading the search index…";
        try {
            const response = await fetch(base + "search.json");
            if (!response.ok) throw Error();
            results = await response.json();
        } catch {
            hits.textContent = "Search is unavailable. Browse the guides or try again.";
            return;
        }
    }
    search();
}
$("#find kbd").dataset.shortcut = /Mac|iPhone|iPad/.test(navigator.userAgent) ? "⌘ K" : "Ctrl K";
find.hidden = false;
find.onclick = openSearch;
input.oninput = search;
dialog.onkeydown = (ev) => {
    const items = [input, ...all("#hits a")],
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
        items[(idx + (ev.key === "ArrowDown" ? 1 : -1) + items.length) % items.length].focus();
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
