// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

import { stepCriticallyDampedSpring } from "../lab-runtime.js";
import { clamp } from "../../lib/lab.mjs";
import {
    applyPinchScale,
    commitPinchTier,
    computeFocalAnchoredScrollTop,
    createPinchZoomState,
} from "../../lib/modern-lab.mjs";

export default function mountPinchZoom(section, { scheduler, reducedMotionCtrl }) {
    const viewport = section.querySelector(".pinch-viewport");
    const grid = section.querySelector("[data-pinch-grid]");
    const tiles = [...section.querySelectorAll("[data-pinch-tile]")];
    const colBtns = [...section.querySelectorAll("[data-zoom-cols]")];
    const inBtn = section.querySelector('[data-zoom-action="in"]');
    const outBtn = section.querySelector('[data-zoom-action="out"]');
    const slider = section.querySelector("#pinch-zoom-slider");
    const sliderOut = section.querySelector("#pinch-zoom-out");
    const metricCols = section.querySelector('[data-pinch-metric="cols"]');
    const metricAnchor = section.querySelector('[data-pinch-metric="anchor"]');
    const metricDelta = section.querySelector('[data-pinch-metric="delta"]');
    const statusEl = section.querySelector("[data-pinch-status]");

    if (!viewport || !grid || !tiles.length) return;
    let pinchState = createPinchZoomState([1, 2, 3, 4], 3);
    let focalIndex = 4;
    let lastDeltaY = 0;
    // Scale spring in milli-scale (1.000x = 1000) so stepCriticallyDampedSpring settles crisply
    const PINCH_SCALE_UNIT = 1000;
    const scaleSpring = {
        value: PINCH_SCALE_UNIT,
        target: PINCH_SCALE_UNIT,
        velocity: 0,
        reducedMotion: reducedMotionCtrl.isReduced(),
    };

    function focalTileLabel(idx) {
        const tile = tiles[idx];
        const raw = tile?.querySelector("span")?.firstChild?.textContent?.trim();
        return raw || `Tile #${idx + 1}`;
    }

    function syncPinchMetrics() {
        const cols = pinchState.cols;
        const scale = scaleSpring.value / PINCH_SCALE_UNIT;
        for (const btn of colBtns) {
            btn.setAttribute("aria-pressed", String(Number(btn.dataset.zoomCols) === cols));
        }
        if (inBtn) inBtn.disabled = cols <= pinchState.tiers[0];
        if (outBtn) outBtn.disabled = cols >= pinchState.tiers[pinchState.tiers.length - 1];
        if (sliderOut) {
            sliderOut.textContent = `${cols} ${cols === 1 ? "column" : "columns"} (${scale.toFixed(2)}×)`;
        }
        if (metricCols) metricCols.textContent = `Columns: ${cols}`;
        if (metricAnchor) {
            metricAnchor.textContent = `Focal anchor: ${focalTileLabel(focalIndex)} (#${focalIndex + 1})`;
        }
        if (metricDelta) {
            metricDelta.textContent = `Δ focal Y: ${lastDeltaY} px`;
        }
    }

    function applyTierWithFocalAnchor(oldCols, newCols) {
        const focalTile = tiles[focalIndex];
        if (!focalTile || oldCols === newCols) {
            grid.dataset.cols = String(newCols);
            lastDeltaY = 0;
            return;
        }
        const gridTop = grid.offsetTop;
        const rowHeightOld = focalTile.offsetHeight || 104;
        const beforeVisualY = focalTile.offsetTop - gridTop - viewport.scrollTop;

        grid.dataset.cols = String(newCols);

        const rowHeightNew = focalTile.offsetHeight || rowHeightOld;
        const targetScrollTop = computeFocalAnchoredScrollTop({
            oldCols,
            newCols,
            focalIndex,
            focalViewportOffsetY: beforeVisualY,
            rowHeightOld,
            rowHeightNew,
            spacingPx: 10,
        });
        viewport.scrollTop = targetScrollTop;
        let afterVisualY = focalTile.offsetTop - gridTop - viewport.scrollTop;
        if (Math.abs(afterVisualY - beforeVisualY) > 1) {
            const exactScroll = Math.max(0, focalTile.offsetTop - gridTop - beforeVisualY);
            viewport.scrollTop = exactScroll;
            afterVisualY = focalTile.offsetTop - gridTop - viewport.scrollTop;
        }
        lastDeltaY = Math.round(afterVisualY - beforeVisualY);
        if (Math.abs(lastDeltaY) <= 1) lastDeltaY = 0;
    }

    function applyVisualScale(scale) {
        scaleSpring.value = scale * PINCH_SCALE_UNIT;
        grid.style.transform = Math.abs(scale - 1) < 0.002 ? "" : `scale(${scale.toFixed(4)})`;
    }

    function settlePinchVisual() {
        pinchState = commitPinchTier(pinchState);
        if (slider) {
            slider.value = String((pinchState.tierIndex + 1) * 100);
        }
        scaleSpring.target = PINCH_SCALE_UNIT;
        scaleSpring.reducedMotion = reducedMotionCtrl.isReduced();
        if (scaleSpring.reducedMotion) {
            applyVisualScale(1);
            syncPinchMetrics();
        } else {
            scheduler.wake("pinch-settle");
        }
    }

    scheduler.register(
        "pinch-settle",
        (dtSec) => {
            scaleSpring.reducedMotion = reducedMotionCtrl.isReduced();
            const moving = stepCriticallyDampedSpring(scaleSpring, dtSec, 260);
            applyVisualScale(scaleSpring.value / PINCH_SCALE_UNIT);
            syncPinchMetrics();
            return moving;
        },
        { start: false },
    );

    function jumpToCols(nextCols) {
        const oldCols = pinchState.cols;
        pinchState = commitPinchTier(pinchState, nextCols);
        applyTierWithFocalAnchor(oldCols, pinchState.cols);
        applyVisualScale(1);
        if (slider) slider.value = String((pinchState.tierIndex + 1) * 100);
        syncPinchMetrics();
        if (statusEl) {
            statusEl.textContent = `Switched to ${pinchState.cols} ${pinchState.cols === 1 ? "column" : "columns"} anchored on ${focalTileLabel(focalIndex)} (Δ focal Y: ${lastDeltaY} px).`;
        }
    }

    for (const btn of colBtns) {
        btn.addEventListener("click", () => jumpToCols(Number(btn.dataset.zoomCols)));
    }
    if (inBtn) {
        inBtn.addEventListener("click", () => {
            const prevTier = Math.max(0, pinchState.tierIndex - 1);
            jumpToCols(pinchState.tiers[prevTier]);
        });
    }
    if (outBtn) {
        outBtn.addEventListener("click", () => {
            const nextTier = Math.min(pinchState.tiers.length - 1, pinchState.tierIndex + 1);
            jumpToCols(pinchState.tiers[nextTier]);
        });
    }

    if (slider) {
        slider.addEventListener("input", () => {
            const targetProgress = clamp((Number(slider.value) - 100) / 100, 0, 3);
            const oldCols = pinchState.cols;
            const factor = Math.pow(1.4, pinchState.zoomProgress - targetProgress);
            pinchState = applyPinchScale(pinchState, factor, {
                reducedMotion: reducedMotionCtrl.isReduced(),
            });
            if (pinchState.tierChanged) {
                applyTierWithFocalAnchor(oldCols, pinchState.cols);
            }
            applyVisualScale(pinchState.visualScale);
            syncPinchMetrics();
        });
        slider.addEventListener("change", settlePinchVisual);
    }

    // Ctrl+Wheel pinch
    let wheelSettleTimer = null;
    viewport.addEventListener(
        "wheel",
        (event) => {
            if (!event.ctrlKey) return;
            event.preventDefault();
            const oldCols = pinchState.cols;
            const factor = Math.exp(-event.deltaY * 0.008);
            pinchState = applyPinchScale(pinchState, factor, {
                reducedMotion: reducedMotionCtrl.isReduced(),
            });
            if (pinchState.tierChanged) {
                applyTierWithFocalAnchor(oldCols, pinchState.cols);
            }
            if (slider) {
                slider.value = String(Math.round((pinchState.zoomProgress + 1) * 100));
            }
            applyVisualScale(pinchState.visualScale);
            syncPinchMetrics();
            clearTimeout(wheelSettleTimer);
            wheelSettleTimer = setTimeout(settlePinchVisual, 180);
        },
        { passive: false },
    );

    // Real 2-finger PointerEvent pinch
    const pointers = new Map();
    let lastPinchDist = null;
    viewport.addEventListener("pointerdown", (event) => {
        pointers.set(event.pointerId, { x: event.clientX, y: event.clientY });
        if (pointers.size === 2) {
            const [a, b] = [...pointers.values()];
            lastPinchDist = Math.hypot(b.x - a.x, b.y - a.y);
        }
    });
    viewport.addEventListener("pointermove", (event) => {
        if (!pointers.has(event.pointerId)) return;
        pointers.set(event.pointerId, { x: event.clientX, y: event.clientY });
        if (pointers.size === 2) {
            const [a, b] = [...pointers.values()];
            const dist = Math.hypot(b.x - a.x, b.y - a.y);
            if (lastPinchDist && lastPinchDist > 8 && dist > 8) {
                const oldCols = pinchState.cols;
                pinchState = applyPinchScale(pinchState, dist / lastPinchDist, {
                    reducedMotion: reducedMotionCtrl.isReduced(),
                });
                if (pinchState.tierChanged) {
                    applyTierWithFocalAnchor(oldCols, pinchState.cols);
                }
                if (slider) {
                    slider.value = String(Math.round((pinchState.zoomProgress + 1) * 100));
                }
                applyVisualScale(pinchState.visualScale);
                syncPinchMetrics();
            }
            lastPinchDist = dist;
        }
    });
    function releasePinchPointer(event) {
        const hadTwo = pointers.size >= 2;
        pointers.delete(event.pointerId);
        if (pointers.size < 2) {
            lastPinchDist = null;
            if (hadTwo) settlePinchVisual();
        }
    }
    viewport.addEventListener("pointerup", releasePinchPointer);
    viewport.addEventListener("pointercancel", releasePinchPointer);

    // Click / keyboard select any tile as focal anchor
    tiles.forEach((tile, idx) => {
        tile.addEventListener("click", () => {
            focalIndex = idx;
            tiles.forEach((t, i) => {
                t.dataset.focal = String(i === focalIndex);
                t.setAttribute("aria-pressed", t.dataset.focal);
            });
            lastDeltaY = 0;
            syncPinchMetrics();
            if (statusEl) {
                statusEl.textContent = `Focal anchor moved to ${focalTileLabel(focalIndex)} (#${focalIndex + 1}).`;
            }
        });
    });

    reducedMotionCtrl.subscribe((reduced) => {
        scaleSpring.reducedMotion = reduced;
        if (reduced) {
            clearTimeout(wheelSettleTimer);
            settlePinchVisual();
        }
    });

    syncPinchMetrics();
}
