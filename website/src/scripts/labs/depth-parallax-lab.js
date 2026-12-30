// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

import { clamp } from "../../lib/lab.mjs";
import { computeDepthLayers } from "../../lib/modern-lab.mjs";

export default function mountDepthParallax(section, { reducedMotionCtrl }) {
    const slider = section.querySelector("#depth-parallax-slider");
    const sliderOut = section.querySelector("#depth-parallax-out");
    const stage = section.querySelector("[data-depth-stage]");
    const overlayEl = section.querySelector("[data-depth-overlay]");
    const farLayer = section.querySelector('[data-depth-layer="far"]');
    const midLayer = section.querySelector('[data-depth-layer="mid"]');
    const foreLayer = section.querySelector('[data-depth-layer="fore"]');
    const metricFar = section.querySelector('[data-depth-metric="far"]');
    const metricMid = section.querySelector('[data-depth-metric="mid"]');
    const metricFore = section.querySelector('[data-depth-metric="fore"]');
    const metricMotion = section.querySelector('[data-depth-metric="motion"]');
    const statusEl = section.querySelector("[data-depth-status]");

    if (!slider || !stage || !farLayer || !midLayer || !foreLayer) return;
    const MAX_SCROLL_PX = 400;

    function renderDepth() {
        const pct = clamp(Number(slider.value) || 0, 0, 100);
        const scrollPx = (pct / 100) * MAX_SCROLL_PX;
        const reduced = reducedMotionCtrl.isReduced();
        const layers = computeDepthLayers(scrollPx, reduced);

        const farPx = Math.round(layers.far);
        const midPx = Math.round(layers.mid);
        const forePx = Math.round(layers.fore);

        farLayer.style.transform = `translate3d(${farPx === 0 ? 0 : -farPx}px, 0px, 0px)`;
        midLayer.style.transform = `translate3d(${midPx === 0 ? 0 : -midPx}px, 0px, 0px)`;
        foreLayer.style.transform = `translate3d(${forePx === 0 ? 0 : -forePx}px, 0px, 0px)`;

        const fmt = (px) => (px === 0 ? "0 px" : `−${px} px`);
        if (sliderOut) {
            sliderOut.textContent = reduced
                ? `${Math.round(pct)}% · reduced motion (far & mid locked at 0 px)`
                : `${Math.round(pct)}% · far 0.25× · mid 0.55× · fore 1.00×`;
        }
        if (overlayEl) {
            overlayEl.textContent = reduced
                ? `Reduced motion · far 0px · mid 0px · fore ${fmt(forePx)}`
                : `far ${fmt(farPx)} (0.25×) · mid ${fmt(midPx)} (0.55×) · fore ${fmt(forePx)} (1.00×)`;
        }
        if (metricFar) {
            metricFar.textContent = `Far (0.25×): ${fmt(farPx)}${reduced ? " (locked)" : ""}`;
        }
        if (metricMid) {
            metricMid.textContent = `Mid (0.55×): ${fmt(midPx)}${reduced ? " (locked)" : ""}`;
        }
        if (metricFore) {
            metricFore.textContent = `Fore (1.00×): ${fmt(forePx)}`;
        }
        if (metricMotion) {
            metricMotion.textContent = reduced
                ? "Motion: Reduced (backdrops locked)"
                : "Motion: Active";
        }
    }

    slider.addEventListener("input", renderDepth);

    let drag = null;
    stage.addEventListener("pointerdown", (event) => {
        if (!event.isPrimary || event.button !== 0) return;
        drag = {
            id: event.pointerId,
            startX: event.clientX,
            startPct: Number(slider.value) || 0,
        };
        stage.classList.add("is-dragging");
        if (event.isTrusted) stage.setPointerCapture(event.pointerId);
    });
    stage.addEventListener("pointermove", (event) => {
        if (drag?.id !== event.pointerId) return;
        const deltaPct = (drag.startX - event.clientX) / 2.8;
        slider.value = String(Math.round(clamp(drag.startPct + deltaPct, 0, 100)));
        renderDepth();
    });
    function endDepthDrag(event) {
        if (drag?.id !== event.pointerId) return;
        drag = null;
        stage.classList.remove("is-dragging");
    }
    stage.addEventListener("pointerup", endDepthDrag);
    stage.addEventListener("pointercancel", endDepthDrag);
    stage.addEventListener("lostpointercapture", endDepthDrag);

    stage.addEventListener(
        "wheel",
        (event) => {
            const delta =
                Math.abs(event.deltaX) >= Math.abs(event.deltaY)
                    ? event.deltaX
                    : event.shiftKey
                      ? event.deltaY
                      : 0;
            if (delta === 0) return;
            event.preventDefault();
            const next = clamp((Number(slider.value) || 0) + delta * 0.12, 0, 100);
            slider.value = String(Math.round(next));
            renderDepth();
        },
        { passive: false },
    );

    reducedMotionCtrl.subscribe((reduced) => {
        renderDepth();
        if (statusEl) {
            statusEl.textContent = reduced
                ? "Reduced motion active: far (0.25×) and mid (0.55×) backdrop planes locked at 0 px."
                : "Full parallax motion active across all three depth planes.";
        }
    });

    renderDepth();
}
