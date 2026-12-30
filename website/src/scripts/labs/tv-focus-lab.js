// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

import { clamp } from "../../lib/lab.mjs";

const keyline = 0.16;
const directions = new Map([
    ["ArrowLeft", "left"],
    ["ArrowRight", "right"],
    ["ArrowUp", "up"],
    ["ArrowDown", "down"],
    ["Home", "home"],
    ["End", "end"],
]);

export default function mountTvFocus(section, { reducedMotionCtrl }) {
    const doc = section.ownerDocument;
    const status = section.querySelector("[data-tv-status]");
    const railMetric = section.querySelector('[data-tv-metric="rail"]');
    const cardMetric = section.querySelector('[data-tv-metric="card"]');
    const rails = [...section.querySelectorAll("[data-tv-rail]")]
        .map((rail) => ({
            rail,
            cards: [...rail.querySelectorAll("[data-tv-card]")],
            index: 0,
        }))
        .filter(({ cards }) => cards.length);
    if (!rails.length) return;

    let current = 0;
    function align({ rail, cards, index }, animate) {
        // The focus halo scales the visual bounds, so measure layout offsets.
        const left = cards[index].offsetLeft - rail.clientWidth * keyline;
        rail.scrollTo({
            left: clamp(left, 0, Math.max(0, rail.scrollWidth - rail.clientWidth)),
            behavior: animate && !reducedMotionCtrl.isReduced() ? "smooth" : "instant",
        });
    }

    function mark(row, col, animate) {
        const entry = rails[row];
        current = row;
        entry.index = col;
        const target = entry.cards[col];
        for (const { cards } of rails) {
            for (const button of cards) {
                button.tabIndex = button === target ? 0 : -1;
                if (button === target) button.setAttribute("aria-current", "true");
                else button.removeAttribute("aria-current");
            }
        }
        align(entry, animate);
        const label = entry.rail.getAttribute("aria-label");
        const title = target.getAttribute("aria-label");
        if (railMetric) railMetric.textContent = `Rail: ${label}`;
        if (cardMetric)
            cardMetric.textContent = `Card: ${col + 1} / ${entry.cards.length} · ${title}`;
    }

    function move(direction) {
        const delta = direction === "up" ? -1 : direction === "down" ? 1 : 0;
        const row = clamp(current + delta, 0, rails.length - 1);
        const { cards, index } = rails[row];
        let column = index;
        if (direction === "left") column--;
        if (direction === "right") column++;
        if (direction === "home") column = 0;
        if (direction === "end") column = cards.length - 1;
        cards[clamp(column, 0, cards.length - 1)].focus({ preventScroll: true });
    }

    const resize = new doc.defaultView.ResizeObserver(() => {
        for (const entry of rails) align(entry, false);
    });
    rails.forEach(({ rail, cards }, row) => {
        resize.observe(rail);
        cards.forEach((button, col) => {
            if (doc.activeElement === button) {
                current = row;
                rails[row].index = col;
            }
            // Recentring on mouse-down could slide the card away before the click arrives.
            // Let the click focus it once the pointer has been released.
            button.addEventListener("mousedown", (event) => {
                if (event.button === 0) event.preventDefault();
            });
            button.addEventListener("focus", () => mark(row, col, true));
            button.addEventListener("click", () => {
                button.focus({ preventScroll: true });
                if (status) {
                    status.textContent = `Selected ${button.getAttribute("aria-label")} on ${rail.getAttribute("aria-label")}.`;
                }
            });
            button.addEventListener("keydown", (event) => {
                if (event.metaKey || event.ctrlKey || event.altKey) return;
                const direction = directions.get(event.key);
                if (!direction) return;
                event.preventDefault();
                move(direction);
            });
        });
    });
    for (const button of section.querySelectorAll("[data-tv-direction]")) {
        button.addEventListener("click", () => move(button.dataset.tvDirection));
    }
    reducedMotionCtrl.subscribe((reduced) => {
        if (reduced) align(rails[current], false);
    });
    mark(current, rails[current].index, false);
}
