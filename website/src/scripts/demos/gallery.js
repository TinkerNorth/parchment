// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

import { artwork } from "../../lib/artwork.mjs";
import { GALLERY_PRINTS, computeJustifiedLayout, computeMasonryLayout } from "../../lib/lab.mjs";

export function mountGallery(root) {
    const gallerySlider = document.querySelector("#gallery-width");
    if (!gallerySlider) return;

    const masonryWrap = document.querySelector("#masonry-wrap");
    const masonryCanvas = document.querySelector("#masonry-canvas");
    const justifiedWrap = document.querySelector("#justified-wrap");
    const justifiedCanvas = document.querySelector("#justified-canvas");
    const widthOut = document.querySelector("#gallery-width-out");
    const masonryStats = document.querySelector("#masonry-stats");
    const justifiedStats = document.querySelector("#justified-stats");
    const masonryOverlay = document.querySelector("#masonry-overlay");
    const justifiedOverlay = document.querySelector("#justified-overlay");

    let masonryCols = 2;
    let justifiedTarget = 110;

    function buildTile(item, tagText, extraAttr, extraVal) {
        const figure = document.createElement("figure");
        figure.className = "gallery-tile";
        figure.dataset[extraAttr] = String(extraVal);
        figure.dataset.width = String(Math.round(item.width));
        figure.dataset.height = String(Math.round(item.height));
        figure.style.left = `${item.x}px`;
        figure.style.top = `${item.y}px`;
        figure.style.width = `${item.width}px`;
        figure.style.height = `${item.height}px`;

        const img = document.createElement("img");
        img.loading = "lazy";
        Object.assign(img, artwork(item.print, item.ratio < 1 ? "portrait" : "landscape"));
        img.alt = `${item.title} coastal print`;

        const cap = document.createElement("figcaption");
        cap.textContent = `${item.title} · ${tagText}`;
        figure.append(img, cap);
        return figure;
    }

    function renderGalleries() {
        const requested = Number(gallerySlider.value);
        const maxAvailable = Math.max(
            160,
            Math.floor(
                Math.min(
                    masonryWrap.clientWidth || requested,
                    justifiedWrap.clientWidth || requested,
                ) - 20,
            ),
        );
        const effectiveWidth = Math.min(requested, maxAvailable);
        widthOut.textContent = `${effectiveWidth} px`;

        const masonry = computeMasonryLayout(GALLERY_PRINTS, effectiveWidth, masonryCols, 8);
        masonryCanvas.style.width = `${effectiveWidth}px`;
        masonryCanvas.style.height = `${masonry.totalHeight}px`;
        masonryCanvas.replaceChildren(
            ...masonry.items.map((item) =>
                buildTile(item, `C${item.col + 1} · ${item.ratio.toFixed(2)}`, "col", item.col),
            ),
        );
        masonryStats.textContent = `${masonry.columns} cols · col ${masonry.colWidth}px · stagger Δ ${masonry.staggerDelta}px`;
        if (masonryOverlay) {
            masonryOverlay.textContent = `Col heights: ${masonry.columnHeights.join(" / ")} px`;
        }

        const justified = computeJustifiedLayout(
            GALLERY_PRINTS,
            effectiveWidth,
            justifiedTarget,
            8,
        );
        justifiedCanvas.style.width = `${effectiveWidth}px`;
        justifiedCanvas.style.height = `${justified.totalHeight}px`;
        justifiedCanvas.replaceChildren(
            ...justified.items.map((item) =>
                buildTile(item, `R${item.row + 1} · ${item.height}px`, "row", item.row),
            ),
        );
        const rowHeights = justified.rows.map((r) => `${r.height}px`).join(" / ");
        const completedCount = justified.rows.filter((r) => r.completed).length;
        justifiedStats.textContent = `${justified.rows.length} rows (${completedCount} flush) · heights ${rowHeights}`;
        if (justifiedOverlay) {
            justifiedOverlay.textContent = `Target ${justifiedTarget}px · flush width ${effectiveWidth}px`;
        }

        for (const btn of root.querySelectorAll("[data-masonry-cols]")) {
            btn.setAttribute(
                "aria-pressed",
                String(Number(btn.dataset.masonryCols) === masonryCols),
            );
        }
        for (const btn of root.querySelectorAll("[data-justified-target]")) {
            btn.setAttribute(
                "aria-pressed",
                String(Number(btn.dataset.justifiedTarget) === justifiedTarget),
            );
        }
    }

    gallerySlider.oninput = renderGalleries;
    for (const btn of root.querySelectorAll("[data-masonry-cols]")) {
        btn.onclick = () => {
            masonryCols = Number(btn.dataset.masonryCols);
            renderGalleries();
        };
    }
    for (const btn of root.querySelectorAll("[data-justified-target]")) {
        btn.onclick = () => {
            justifiedTarget = Number(btn.dataset.justifiedTarget);
            renderGalleries();
        };
    }
    new ResizeObserver(renderGalleries).observe(masonryWrap);
    renderGalleries();
}
