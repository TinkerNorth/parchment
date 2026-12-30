// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

import { clamp } from "../../lib/lab.mjs";
import {
    computeEdgeAutoScrollSpeed,
    createLassoState,
    endLasso,
    startLasso,
    updateLasso,
} from "../../lib/modern-lab.mjs";

function formatIndexRanges(indices) {
    if (!indices.length) return "none";
    const sorted = [...indices].sort((a, b) => a - b);
    const parts = [];
    let start = sorted[0];
    let prev = sorted[0];
    const code = (idx) => `#${String(idx + 1).padStart(2, "0")}`;
    for (let i = 1; i <= sorted.length; i++) {
        const cur = sorted[i];
        if (cur === prev + 1) {
            prev = cur;
            continue;
        }
        parts.push(start === prev ? code(start) : `${code(start)}–${code(prev)}`);
        start = cur;
        prev = cur;
    }
    return parts.join(", ");
}

export default function mountDragLasso(section, { scheduler }) {
    const grid = section.querySelector("[data-lasso-grid]");
    const tiles = [...section.querySelectorAll("[data-lasso-tile]")];
    const sampleBtn = section.querySelector("[data-lasso-sample]");
    const clearBtn = section.querySelector("[data-lasso-clear]");
    const metricCount = section.querySelector('[data-lasso-metric="count"]');
    const metricRange = section.querySelector('[data-lasso-metric="range"]');
    const statusEl = section.querySelector("[data-lasso-status]");

    if (!grid || !tiles.length) return;
    let lassoState = createLassoState([1, 2]);
    let keyboardAnchor = 1;
    let suppressNextClick = false;
    let suppressClickTimer = null;
    let activeDrag = null;

    function renderLasso() {
        const checked = lassoState.checked;
        tiles.forEach((tile, idx) => {
            tile.setAttribute("aria-pressed", String(checked.has(idx)));
        });
        const indices = [...checked];
        if (metricCount) metricCount.textContent = `Selected: ${indices.length} / ${tiles.length}`;
        if (metricRange) metricRange.textContent = `Range: ${formatIndexRanges(indices)}`;
    }

    function hitIndexFromCachedRect(clientX, clientY, rect) {
        const cols = 4;
        const rows = Math.ceil(tiles.length / cols);
        const pad = 10;
        const innerW = Math.max(1, rect.width - pad * 2);
        const innerH = Math.max(1, rect.height - pad * 2);
        const relX = clamp((clientX - rect.left - pad) / innerW, 0, 0.9999);
        const relY = clamp((clientY - rect.top - pad) / innerH, 0, 0.9999);
        const col = Math.floor(relX * cols);
        const row = Math.floor(relY * rows);
        return clamp(row * cols + col, 0, tiles.length - 1);
    }

    scheduler.register(
        "lasso-autoscroll",
        (dtSec) => {
            if (!activeDrag) return false;
            const speed = computeEdgeAutoScrollSpeed(
                activeDrag.lastClientY - activeDrag.rect.top,
                activeDrag.rect.height,
                40,
                480,
            );
            if (speed === 0) return false;
            const before = grid.scrollTop;
            grid.scrollTop += speed * dtSec;
            return grid.scrollTop !== before;
        },
        { start: false },
    );

    grid.addEventListener("pointerdown", (event) => {
        if (!event.isPrimary || event.button !== 0) return;
        const tile = event.target.closest("[data-lasso-tile]");
        if (!tile) return;
        const idx = Number(tile.dataset.lassoTile);
        const rect = grid.getBoundingClientRect();
        activeDrag = {
            id: event.pointerId,
            rect,
            lastClientY: event.clientY,
        };
        keyboardAnchor = idx;
        clearTimeout(suppressClickTimer);
        suppressNextClick = true;
        if (event.isTrusted) grid.setPointerCapture(event.pointerId);
        lassoState = startLasso(lassoState, idx);
        renderLasso();
    });

    grid.addEventListener("pointermove", (event) => {
        if (activeDrag?.id !== event.pointerId) return;
        activeDrag.lastClientY = event.clientY;
        const idx = hitIndexFromCachedRect(event.clientX, event.clientY, activeDrag.rect);
        if (idx !== lassoState.currentIndex) {
            lassoState = updateLasso(lassoState, idx);
            renderLasso();
        }
        const speed = computeEdgeAutoScrollSpeed(
            event.clientY - activeDrag.rect.top,
            activeDrag.rect.height,
            40,
            480,
        );
        if (speed !== 0 && grid.scrollHeight > grid.clientHeight) {
            scheduler.wake("lasso-autoscroll");
        }
    });

    function finishLassoPointer(event) {
        if (activeDrag?.id !== event.pointerId) return;
        activeDrag = null;
        clearTimeout(suppressClickTimer);
        suppressClickTimer = setTimeout(() => {
            suppressNextClick = false;
        }, 0);
        lassoState = endLasso(lassoState);
        renderLasso();
        if (statusEl) {
            statusEl.textContent = `Selected ${lassoState.checked.size} of ${tiles.length} tiles (${formatIndexRanges([...lassoState.checked])}).`;
        }
    }

    grid.addEventListener("pointerup", finishLassoPointer);
    grid.addEventListener("pointercancel", finishLassoPointer);
    grid.addEventListener("lostpointercapture", finishLassoPointer);

    tiles.forEach((tile, idx) => {
        tile.addEventListener("click", (event) => {
            if (suppressNextClick && event.detail !== 0) {
                suppressNextClick = false;
                clearTimeout(suppressClickTimer);
                return;
            }
            suppressNextClick = false;
            clearTimeout(suppressClickTimer);
            if (event.shiftKey) {
                lassoState = endLasso(updateLasso(startLasso(lassoState, keyboardAnchor), idx));
            } else {
                lassoState = endLasso(startLasso(lassoState, idx));
                keyboardAnchor = idx;
            }
            renderLasso();
            if (statusEl) {
                statusEl.textContent = `Selected ${lassoState.checked.size} of ${tiles.length} tiles (${formatIndexRanges([...lassoState.checked])}).`;
            }
        });

        tile.addEventListener("keydown", (event) => {
            if (event.altKey || event.ctrlKey || event.metaKey) return;
            let delta = 0;
            if (event.key === "ArrowRight") delta = 1;
            else if (event.key === "ArrowLeft") delta = -1;
            else if (event.key === "ArrowDown") delta = 4;
            else if (event.key === "ArrowUp") delta = -4;
            else if (event.key === " ") {
                event.preventDefault();
                lassoState = endLasso(startLasso(lassoState, idx));
                keyboardAnchor = idx;
                renderLasso();
                if (statusEl) {
                    statusEl.textContent = `Toggled tile #${String(idx + 1).padStart(2, "0")} (${lassoState.checked.size} selected).`;
                }
                return;
            } else {
                return;
            }

            const nextIdx = clamp(idx + delta, 0, tiles.length - 1);
            if (nextIdx === idx) return;
            event.preventDefault();
            tiles[nextIdx]?.focus();
            if (event.shiftKey) {
                if (!lassoState.active) {
                    lassoState = startLasso(lassoState, keyboardAnchor);
                }
                lassoState = updateLasso(lassoState, nextIdx);
                renderLasso();
                if (statusEl) {
                    statusEl.textContent = `Keyboard range sweep: ${formatIndexRanges([...lassoState.checked])}.`;
                }
            } else {
                if (lassoState.active) lassoState = endLasso(lassoState);
                keyboardAnchor = nextIdx;
            }
        });

        tile.addEventListener("keyup", (event) => {
            if (event.key === "Shift" && lassoState.active) {
                lassoState = endLasso(lassoState);
            }
        });
    });

    if (sampleBtn) {
        sampleBtn.addEventListener("click", () => {
            lassoState = endLasso(updateLasso(startLasso(createLassoState([]), 2), 9));
            keyboardAnchor = 2;
            renderLasso();
            if (statusEl) {
                statusEl.textContent = "Selected demo range #03–#10 (8 tiles).";
            }
        });
    }
    if (clearBtn) {
        clearBtn.addEventListener("click", () => {
            lassoState = createLassoState([]);
            renderLasso();
            if (statusEl) {
                statusEl.textContent = "Cleared lasso selection.";
            }
        });
    }

    renderLasso();
}
