// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

import { artwork } from "../../lib/artwork.mjs";
import { NESTED_SHELVES, PRINTS, clamp } from "../../lib/lab.mjs";

export function mountNestedShelves() {
    const nestedFeed = document.querySelector("#nested-feed");
    if (!nestedFeed) return;

    const shelfAOut = document.querySelector("#shelf-a-readout");
    const shelfBOut = document.querySelector("#shelf-b-readout");
    const storeOut = document.querySelector("#shelf-store-readout");
    const overlayOut = document.querySelector("#nested-overlay");
    const storeToggle = document.querySelector("#shelf-store-toggle");
    const topBtn = document.querySelector("#nested-top");
    const bottomBtn = document.querySelector("#nested-bottom");
    const resetBtn = document.querySelector("#nested-reset");

    const shelfStore = new Map();
    const mounted = new Map();
    let storeEnabled = true;
    let recycledCount = 0;
    let restoredCount = 0;

    for (const shelf of NESTED_SHELVES) {
        shelfStore.set(shelf.key, { scrollLeft: 0, cardIndex: 0 });
    }

    function buildShelfCards(shelf) {
        const track = document.createElement("div");
        track.className = "shelf-track";
        track.tabIndex = 0;
        track.setAttribute("role", "group");
        track.dataset.shelfKey = String(shelf.key);
        track.setAttribute("aria-label", `Shelf ${shelf.code}: ${shelf.title} horizontal strip`);

        for (let i = 0; i < 12; i++) {
            const print = PRINTS[(i + shelf.offsetSeed) % PRINTS.length];
            const card = document.createElement("div");
            card.className = "shelf-card";
            const img = document.createElement("img");
            img.loading = "lazy";
            Object.assign(img, artwork(print.print, "adaptive"));
            img.alt = "";
            const label = document.createElement("span");
            label.textContent = `${shelf.code}${i + 1} · ${print.title}`;
            card.append(img, label);
            track.append(card);
        }
        track.onscroll = () => {
            const left = Math.round(track.scrollLeft);
            const cardIndex = Math.round(left / 166);
            shelfStore.set(shelf.key, { scrollLeft: left, cardIndex });
            updateShelfHeader(shelf.key);
            updateShelfMetrics();
        };
        return track;
    }

    function updateShelfHeader(key) {
        const row = nestedFeed.querySelector(`[data-shelf-row="${key}"]`);
        if (!row) return;
        const saved = shelfStore.get(key) || { scrollLeft: 0, cardIndex: 0 };
        const badge = row.querySelector("[data-shelf-offset]");
        const state = row.dataset.recycled === "true" ? "SAVED & RECYCLED" : "LIVE";
        if (badge) {
            badge.textContent = `${state} · ${saved.scrollLeft}px (Card ${saved.cardIndex + 1})`;
        }
    }

    function updateShelfMetrics() {
        const a = shelfStore.get(10) || { scrollLeft: 0, cardIndex: 0 };
        const b = shelfStore.get(20) || { scrollLeft: 0, cardIndex: 0 };
        shelfAOut.textContent = `Shelf A offset: ${a.scrollLeft} px (Card ${a.cardIndex + 1})`;
        shelfBOut.textContent = `Shelf B offset: ${b.scrollLeft} px (Card ${b.cardIndex + 1})`;
        storeOut.textContent = `Recycled: ${recycledCount} · Restored: ${restoredCount}`;
        if (overlayOut) {
            overlayOut.textContent = `ShelfStateStore ${storeEnabled ? "ON" : "OFF"} · A:${a.scrollLeft}px B:${b.scrollLeft}px`;
        }
    }

    function mountShelf(shelf, row) {
        const slot = row.querySelector("[data-shelf-slot]");
        const track = buildShelfCards(shelf);
        slot.replaceChildren(track);
        const saved = shelfStore.get(shelf.key) || { scrollLeft: 0, cardIndex: 0 };
        const restorePx = storeEnabled ? saved.scrollLeft : 0;
        if (!storeEnabled) {
            shelfStore.set(shelf.key, { scrollLeft: 0, cardIndex: 0 });
        }
        track.scrollLeft = restorePx;
        if (row.dataset.wasRecycled === "true" && storeEnabled && restorePx > 0) {
            restoredCount += 1;
        }
        row.dataset.recycled = "false";
        row.dataset.wasRecycled = "false";
        mounted.set(shelf.key, track);
        updateShelfHeader(shelf.key);
    }

    function recycleShelf(shelf, row) {
        const track = mounted.get(shelf.key);
        if (track) {
            const left = Math.round(track.scrollLeft);
            shelfStore.set(shelf.key, { scrollLeft: left, cardIndex: Math.round(left / 166) });
        }
        mounted.delete(shelf.key);
        row.dataset.recycled = "true";
        row.dataset.wasRecycled = "true";
        recycledCount += 1;
        const slot = row.querySelector("[data-shelf-slot]");
        const note = document.createElement("div");
        note.className = "shelf-recycled-note";
        const saved = shelfStore.get(shelf.key);
        note.textContent = storeEnabled
            ? `Row recycled offscreen · ShelfStateStore holds key ${shelf.key} at ${saved.scrollLeft} px`
            : `Row recycled offscreen · Unmanaged row will reset to 0 px on return`;
        slot.replaceChildren(note);
        updateShelfHeader(shelf.key);
    }

    function syncVirtualization() {
        const viewTop = nestedFeed.scrollTop;
        const viewBottom = viewTop + nestedFeed.clientHeight;
        for (const shelf of NESTED_SHELVES) {
            const row = nestedFeed.querySelector(`[data-shelf-row="${shelf.key}"]`);
            if (!row) continue;
            const rowTop = row.offsetTop;
            const rowBottom = rowTop + row.offsetHeight;
            const visible = rowBottom > viewTop - 16 && rowTop < viewBottom + 16;
            const isMounted = mounted.has(shelf.key);
            if (visible && !isMounted) mountShelf(shelf, row);
            else if (!visible && isMounted) recycleShelf(shelf, row);
        }
        updateShelfMetrics();
    }

    // Build outer feed rows
    nestedFeed.replaceChildren();
    for (const shelf of NESTED_SHELVES) {
        const row = document.createElement("section");
        row.className = "nested-shelf";
        row.dataset.shelfRow = String(shelf.key);
        row.dataset.recycled = "false";

        const head = document.createElement("div");
        head.className = "nested-shelf-head";
        const h3 = document.createElement("h3");
        h3.textContent = `Shelf ${shelf.code} · ${shelf.title}`;

        const meta = document.createElement("div");
        meta.className = "nested-shelf-meta";
        const offsetBadge = document.createElement("span");
        offsetBadge.dataset.shelfOffset = "true";

        const prevBtn = document.createElement("button");
        prevBtn.type = "button";
        prevBtn.className = "lab-btn";
        prevBtn.dataset.shelfStep = "-160";
        prevBtn.setAttribute("aria-label", `Scroll Shelf ${shelf.code} left`);
        prevBtn.textContent = "◀";

        const nextBtn = document.createElement("button");
        nextBtn.type = "button";
        nextBtn.className = "lab-btn";
        nextBtn.dataset.shelfStep = "160";
        nextBtn.setAttribute("aria-label", `Scroll Shelf ${shelf.code} right`);
        nextBtn.textContent = "▶";

        for (const btn of [prevBtn, nextBtn]) {
            btn.onclick = () => {
                const track = mounted.get(shelf.key);
                if (!track) return;
                const maxScroll = Math.max(0, track.scrollWidth - track.clientWidth);
                const nextLeft = clamp(
                    Math.round(track.scrollLeft) + Number(btn.dataset.shelfStep),
                    0,
                    maxScroll,
                );
                track.scrollLeft = nextLeft;
                shelfStore.set(shelf.key, {
                    scrollLeft: nextLeft,
                    cardIndex: Math.round(nextLeft / 166),
                });
                updateShelfHeader(shelf.key);
                updateShelfMetrics();
            };
        }

        meta.append(offsetBadge, prevBtn, nextBtn);
        head.append(h3, meta);

        const slot = document.createElement("div");
        slot.dataset.shelfSlot = "true";
        row.append(head, slot);
        nestedFeed.append(row);
    }

    nestedFeed.onscroll = syncVirtualization;

    storeToggle.onclick = () => {
        storeEnabled = !storeEnabled;
        storeToggle.setAttribute("aria-pressed", String(storeEnabled));
        storeToggle.textContent = storeEnabled
            ? "ShelfStateStore: ON (retain)"
            : "ShelfStateStore: OFF (reset)";
        updateShelfMetrics();
    };
    topBtn.onclick = () => {
        nestedFeed.scrollTop = 0;
        syncVirtualization();
    };
    bottomBtn.onclick = () => {
        nestedFeed.scrollTop = nestedFeed.scrollHeight;
        syncVirtualization();
    };
    resetBtn.onclick = () => {
        for (const shelf of NESTED_SHELVES) {
            shelfStore.set(shelf.key, { scrollLeft: 0, cardIndex: 0 });
            const track = mounted.get(shelf.key);
            if (track) track.scrollLeft = 0;
        }
        nestedFeed.scrollTop = 0;
        syncVirtualization();
        recycledCount = 0;
        restoredCount = 0;
        for (const shelf of NESTED_SHELVES) updateShelfHeader(shelf.key);
        updateShelfMetrics();
    };
    syncVirtualization();
}
