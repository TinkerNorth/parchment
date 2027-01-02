// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

import { PRINTS, adaptiveMetrics } from "../../lib/lab.mjs";

export function mountAdaptive(root) {
    const adaptiveSlider = document.querySelector("#adaptive-width");
    if (!adaptiveSlider) return;

    const win = document.querySelector("#adaptive-window");
    const sizeOut = document.querySelector("#adaptive-size");
    const lanesOut = document.querySelector("#adaptive-lanes");
    const colOut = document.querySelector("#adaptive-col-width");
    const anchorOut = document.querySelector("#adaptive-anchor");
    const overlayOut = document.querySelector("#adaptive-overlay");
    const tiles = [...root.querySelectorAll(".adaptive-tile")];

    let anchorIndex = 2; // Red Wharf

    function renderAdaptive() {
        const m = adaptiveMetrics(Number(adaptiveSlider.value), { anchorIndex });
        win.style.width = `${(100 * m.width) / 700}%`;
        win.style.gridTemplateColumns = `repeat(${m.lanes}, minmax(0, 1fr))`;

        sizeOut.textContent = `${m.width} dp`;
        lanesOut.textContent = `${m.lanes} ${m.lanes === 1 ? "lane" : "lanes"}`;
        colOut.textContent = `Column width: ${m.colWidthDp.toFixed(1)} dp`;
        const anchorPrint = PRINTS[anchorIndex];
        anchorOut.textContent = `Anchor: ${anchorPrint.title} · Row ${m.anchorRow}, Col ${m.anchorCol}`;
        if (overlayOut) {
            const sign = m.thresholdDelta >= 0 ? "+" : "";
            overlayOut.textContent = `3-lane threshold 416 dp (${sign}${m.thresholdDelta} dp) · pad 16dp · gap 12dp`;
        }
        adaptiveSlider.setAttribute(
            "aria-valuetext",
            `${m.width} dp, ${m.lanes} ${m.lanes === 1 ? "lane" : "lanes"}, column width ${m.colWidthDp.toFixed(1)} dp, ${anchorPrint.title} at row ${m.anchorRow} column ${m.anchorCol}`,
        );

        tiles.forEach((tile, i) => {
            tile.setAttribute("aria-pressed", String(i === anchorIndex));
            const coord = tile.querySelector("small");
            if (coord) {
                coord.textContent = `R${Math.floor(i / m.lanes) + 1}·C${(i % m.lanes) + 1}`;
            }
        });
        for (const btn of root.querySelectorAll("[data-adaptive-width]")) {
            btn.setAttribute("aria-pressed", String(Number(btn.dataset.adaptiveWidth) === m.width));
        }
    }

    adaptiveSlider.oninput = renderAdaptive;
    for (const btn of root.querySelectorAll("[data-adaptive-width]")) {
        btn.onclick = () => {
            adaptiveSlider.value = btn.dataset.adaptiveWidth;
            renderAdaptive();
        };
    }
    tiles.forEach((tile, i) => {
        tile.disabled = false;
        tile.onclick = () => {
            anchorIndex = i;
            renderAdaptive();
        };
    });
    renderAdaptive();
}
