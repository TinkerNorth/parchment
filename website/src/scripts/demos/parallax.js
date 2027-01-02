// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

import { clamp, parallaxOffsets } from "../../lib/lab.mjs";

export function mountParallax(root) {
    const parallaxSlider = document.querySelector("#parallax-scroll");
    if (!parallaxSlider) return;

    const onBg = document.querySelector("#parallax-on-bg");
    const onFg = document.querySelector("#parallax-on-fg");
    const offBg = document.querySelector("#parallax-off-bg");
    const offFg = document.querySelector("#parallax-off-fg");
    const fgOut = document.querySelector("#parallax-fg-px");
    const onOut = document.querySelector("#parallax-on-px");
    const offOut = document.querySelector("#parallax-off-px");
    const deltaOut = document.querySelector("#parallax-delta-px");
    const pctOut = document.querySelector("#parallax-pct");
    const onOverlay = document.querySelector("#parallax-on-overlay");
    const offOverlay = document.querySelector("#parallax-off-overlay");
    const offHeading = document.querySelector("#parallax-off-mode-label");

    let offMode = "static";

    function renderParallax() {
        const metrics = parallaxOffsets(Number(parallaxSlider.value), { offMode });
        const shift = (px) =>
            px === 0 ? "translate3d(0px, 0px, 0px)" : `translate3d(-${px}px, 0px, 0px)`;
        onFg.style.transform = shift(metrics.fgPx);
        offFg.style.transform = shift(metrics.fgPx);
        onBg.style.transform = shift(metrics.onBgPx);
        offBg.style.transform = shift(metrics.offBgPx);

        pctOut.textContent = `${metrics.pct}%`;
        fgOut.textContent = `Foreground: ${metrics.fgPx} px`;
        onOut.textContent = `Parallax ON bg: ${metrics.onBgPx} px (0.55×)`;
        offOut.textContent =
            offMode === "locked"
                ? `Parallax OFF bg: ${metrics.offBgPx} px (1.00× locked)`
                : `Parallax OFF bg: ${metrics.offBgPx} px (0.00× static)`;
        deltaOut.textContent = `BG travel delta: Δ ${metrics.deltaPx} px`;
        parallaxSlider.setAttribute(
            "aria-valuetext",
            `${metrics.pct}% scroll, foreground ${metrics.fgPx} pixels, parallax background ${metrics.onBgPx} pixels, delta ${metrics.deltaPx} pixels`,
        );
        if (offHeading) {
            offHeading.textContent =
                offMode === "locked" ? "1:1 locked (1.00×)" : "Static backdrop (0.00×)";
        }
        if (onOverlay) {
            onOverlay.textContent = `FG −${metrics.fgPx}px · BG −${metrics.onBgPx}px (0.55×)`;
        }
        if (offOverlay) {
            offOverlay.textContent =
                offMode === "locked"
                    ? `FG −${metrics.fgPx}px · BG −${metrics.offBgPx}px (Δ ${metrics.deltaPx}px)`
                    : `FG −${metrics.fgPx}px · BG 0px (Δ ${metrics.deltaPx}px)`;
        }
        for (const btn of root.querySelectorAll("[data-parallax-off]")) {
            btn.setAttribute("aria-pressed", String(btn.dataset.parallaxOff === offMode));
        }
    }

    parallaxSlider.oninput = renderParallax;
    for (const btn of root.querySelectorAll("[data-parallax-off]")) {
        btn.onclick = () => {
            offMode = btn.dataset.parallaxOff;
            renderParallax();
        };
    }
    for (const btn of root.querySelectorAll("[data-parallax-stop]")) {
        btn.onclick = () => {
            parallaxSlider.value = btn.dataset.parallaxStop;
            renderParallax();
        };
    }
    for (const stage of [
        document.querySelector("#parallax-on-stage"),
        document.querySelector("#parallax-off-stage"),
    ]) {
        if (!stage) continue;
        let drag = null;
        stage.onpointerdown = (event) => {
            if (!event.isPrimary || event.button !== 0) return;
            drag = {
                id: event.pointerId,
                startX: event.clientX,
                startVal: Number(parallaxSlider.value),
            };
            stage.setPointerCapture(event.pointerId);
        };
        stage.onpointermove = (event) => {
            if (drag?.id !== event.pointerId) return;
            const deltaPct = Math.round((drag.startX - event.clientX) / 2.6);
            parallaxSlider.value = String(clamp(drag.startVal + deltaPct, 0, 100));
            renderParallax();
        };
        stage.onpointerup = stage.onpointercancel = () => {
            drag = null;
        };
    }
    renderParallax();
}
