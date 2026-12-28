import { announce } from "./announce.js";
import { connectPlayer, headerBottom } from "./demo-player.js";
import { prepareGallery } from "./gallery-assets.js";

const changeClearMs = 1500;
const pauseHandoffKey = "parchment:demo-pause-handoff";

function currentHistoryState() {
    return history.state && typeof history.state === "object" ? history.state : {};
}

function readSavedPause() {
    return Boolean(history.state?.demoPaused);
}

function savePauseState(paused) {
    history.replaceState({ ...currentHistoryState(), demoPaused: paused }, "");
    if (!paused) writePauseHandoff("", false);
}

function writePauseHandoff(pathname, paused) {
    try {
        if (paused) {
            sessionStorage.setItem(
                pauseHandoffKey,
                JSON.stringify({ path: pathname, paused: true }),
            );
        } else {
            sessionStorage.removeItem(pauseHandoffKey);
        }
    } catch {}
}

function consumePauseHandoff(pathname) {
    try {
        const raw = sessionStorage.getItem(pauseHandoffKey);
        if (!raw) return false;
        sessionStorage.removeItem(pauseHandoffKey);
        const data = JSON.parse(raw);
        return data?.path === pathname && data?.paused === true;
    } catch {
        return false;
    }
}

function connectSwipe(film, toggle, step) {
    let drag;
    let moved = false;
    film.onpointerdown = (event) => {
        moved = false;
        if (!event.isPrimary || event.button !== 0) return;
        drag = { id: event.pointerId, x: event.clientX, y: event.clientY };
        film.setPointerCapture(event.pointerId);
    };
    film.onpointercancel = () => {
        drag = null;
    };
    film.onpointerup = (event) => {
        if (drag?.id !== event.pointerId) return;
        const dx = event.clientX - drag.x;
        const dy = event.clientY - drag.y;
        drag = null;
        moved = Math.hypot(dx, dy) > 8;
        const swiped = Math.abs(dx) > 45 && Math.abs(dx) > Math.abs(dy) * 1.5;
        if (swiped) step(dx < 0 ? 1 : -1);
    };
    film.onclick = () => {
        const wasMoved = moved;
        moved = false;
        if (!wasMoved) toggle();
    };
}

const gallery = document.querySelector("#motion");
if (gallery) {
    const film = gallery.querySelector("video");
    const reel = gallery.querySelector(".reel");
    const frame = gallery.querySelector(".player");
    const tabs = [...reel.querySelectorAll("a")];
    const panels = [...gallery.querySelectorAll("[data-film]")];
    const galleryAssets = prepareGallery(film, reel, panels);
    const version = document.querySelector(".version a");
    const versionHref = version?.getAttribute("href")?.split("#")[0];
    const counter = gallery.querySelector("#position");
    const change = gallery.querySelector(".demo-change");
    let active;
    let changeTimer;
    let copyGeneration = 0;

    function share(panel, tab) {
        const copy = panel.querySelector(".copy-link");
        const manual = panel.querySelector(".manual-link");
        copy.hidden = false;
        copy.onclick = async () => {
            const generation = ++copyGeneration;
            const url = location.origin + location.pathname + "#" + tab.id;
            try {
                await navigator.clipboard.writeText(url);
                if (generation !== copyGeneration || tab.getAttribute("aria-selected") !== "true")
                    return;
                manual.hidden = true;
                announce("Link copied");
            } catch {
                if (generation !== copyGeneration || tab.getAttribute("aria-selected") !== "true")
                    return;
                manual.value = url;
                manual.hidden = false;
                manual.focus();
                manual.select();
                manual.setSelectionRange(0, url.length);
                announce("Link selected. Copy it with your device controls.");
            }
        };
    }

    function isShowcaseHash(hash) {
        return hash === "#motion" || tabs.some((tab) => hash === "#" + tab.id);
    }

    function syncVersion() {
        if (!version || !versionHref) return;
        const previewOnly = panels[active]?.dataset.preview === "true";
        const targetIsStable = !versionHref.endsWith("/next/");
        if (previewOnly && targetIsStable) {
            version.setAttribute(
                "href",
                versionHref + (isShowcaseHash(location.hash) ? "#motion" : ""),
            );
            return;
        }
        version.setAttribute(
            "href",
            versionHref + (isShowcaseHash(location.hash) ? location.hash : ""),
        );
    }

    function reveal(anchor = reel) {
        const topBound = headerBottom() + 4;
        const bottomBound = innerHeight - 4;
        const frameRect = frame.getBoundingClientRect();
        const frameMinDelta = frameRect.bottom - bottomBound;
        const frameMaxDelta = frameRect.top - topBound;
        let delta;
        if (frameMinDelta > frameMaxDelta) {
            delta = frameMaxDelta;
        } else {
            const anchorRect = anchor.getBoundingClientRect();
            const anchorMinDelta = anchorRect.bottom - bottomBound;
            const anchorMaxDelta = anchorRect.top - topBound;
            let desired = 0;
            if (anchorMaxDelta < 0) desired = anchorMaxDelta;
            else if (anchorMinDelta > 0) desired = anchorMinDelta;
            delta = Math.min(frameMaxDelta, Math.max(frameMinDelta, desired));
        }
        if (Math.abs(delta) >= 1) window.scrollBy(0, Math.round(delta));
    }

    function announceDemo(title) {
        clearTimeout(changeTimer);
        change.textContent = title;
        changeTimer = setTimeout(() => {
            change.textContent = "";
        }, changeClearMs);
    }

    const player = connectPlayer(gallery, {
        onReveal: () => {
            galleryAssets.revealAll(panels[active]);
            reveal(frame);
        },
        onPauseChange: savePauseState,
    });

    function select(index, { focus = false, anchor = null, fromLocation = false } = {}) {
        const previous = active;
        active = (index + tabs.length) % tabs.length;
        const selected = tabs[active];
        const panel = panels[active];
        tabs.forEach((tab, i) => {
            tab.tabIndex = i === active ? 0 : -1;
            tab.setAttribute("aria-selected", String(i === active));
            panels[i].setAttribute("aria-hidden", String(i !== active));
            if (i !== active) panels[i].querySelector(".manual-link").hidden = true;
        });
        if (focus) selected.focus({ preventScroll: true });
        const center = selected.offsetLeft + (selected.offsetWidth - reel.clientWidth) / 2;
        reel.scrollLeft = center;
        counter.textContent = String(active + 1).padStart(2, "0");
        if (!fromLocation) {
            const hash = "#" + selected.id;
            if (location.hash !== hash) history.replaceState(history.state, "", hash);
            if (anchor) reveal(anchor);
        }
        syncVersion();
        if (previous !== undefined && previous !== active) {
            copyGeneration += 1;
            announceDemo(panel.querySelector("h3").textContent);
        }
        const preservePreview = fromLocation && active === 0 && !isShowcaseHash(location.hash);
        if (fromLocation) player.show(panel, readSavedPause(), { preservePreview });
        else player.show(panel);
        if (!preservePreview) galleryAssets.revealAll(panel);
    }

    function restore() {
        const index = tabs.findIndex((tab) => location.hash === "#" + tab.id);
        if (
            index >= 0 ||
            active === undefined ||
            location.hash === "" ||
            location.hash === "#motion"
        ) {
            select(Math.max(0, index), { fromLocation: true });
        } else {
            syncVersion();
        }
    }

    reel.tabIndex = -1;
    reel.setAttribute("role", "tablist");
    tabs.forEach((tab, i) => {
        tab.setAttribute("role", "tab");
        tab.setAttribute("aria-controls", panels[i].id);
        tab.removeAttribute("download");
        tab.removeAttribute("href");
        panels[i].setAttribute("role", "tabpanel");
        panels[i].setAttribute("aria-labelledby", tab.id);
        share(panels[i], tab);
        tab.onclick = () => select(i, { anchor: reel });
        tab.onkeydown = (event) => {
            const keys = {
                ArrowRight: i + 1,
                ArrowLeft: i - 1,
                Home: 0,
                End: tabs.length - 1,
                " ": i,
                Enter: i,
            };
            if (Object.hasOwn(keys, event.key)) {
                event.preventDefault();
                select(keys[event.key], { focus: true, anchor: reel });
            }
        };
    });
    gallery.querySelector(".show-nav").hidden = false;
    for (const button of gallery.querySelectorAll("[data-step]"))
        button.onclick = () => select(active + Number(button.dataset.step), { anchor: button });
    connectSwipe(film, player.toggle, (offset) => select(active + offset, { anchor: frame }));
    if (version) {
        version.addEventListener("click", (event) => {
            if (
                event.defaultPrevented ||
                event.button !== 0 ||
                event.metaKey ||
                event.ctrlKey ||
                event.shiftKey ||
                event.altKey
            )
                return;
            const target = new URL(version.href, location.href);
            if (target.origin !== location.origin) return;
            writePauseHandoff(target.pathname, player.isPaused());
        });
    }
    window.addEventListener("hashchange", restore);
    window.addEventListener("popstate", restore);
    if (consumePauseHandoff(location.pathname)) savePauseState(true);
    restore();
}
