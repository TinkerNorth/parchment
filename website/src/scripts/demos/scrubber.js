// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

import { PRINTS, clamp, scrubState } from "../../lib/lab.mjs";

export function mountScrubber(root) {
    const syncSlider = document.querySelector("#sync-scrubber");
    if (!syncSlider) return;

    const bgStrip = document.querySelector("#scrub-bg-strip");
    const fgStrip = document.querySelector("#scrub-fg-strip");
    const needle = document.querySelector("#scrub-needle");
    const frameOut = document.querySelector("#scrub-frame");
    const fgOut = document.querySelector("#scrub-fg-px");
    const bgOut = document.querySelector("#scrub-bg-px");
    const sceneOut = document.querySelector("#scrub-scene");
    const overlayOut = document.querySelector("#scrub-overlay");
    const sceneTitles = PRINTS.slice(0, 4).map((p) => p.title);

    let presentation = "strip";

    function renderScrubber() {
        const state = scrubState(Number(syncSlider.value), presentation, 4);
        fgStrip.style.transform = `translate3d(-${state.fgPx}px, 0, 0)`;
        bgStrip.dataset.presentation = presentation;
        bgStrip.style.transform =
            presentation === "one-scene" ? "none" : `translate3d(-${state.bgPx}px, 0, 0)`;
        if (needle) needle.style.left = `${state.pct}%`;
        bgStrip.querySelectorAll(".scrubber-scene-tile").forEach((tile, i) => {
            tile.dataset.active = String(i === state.activeScene);
        });

        const sceneName = sceneTitles[state.activeScene];
        frameOut.textContent = `Frame ${state.frame} / 100`;
        fgOut.textContent = `FG: ${state.fgPx} px`;
        bgOut.textContent = `BG: ${state.bgPx} px`;
        sceneOut.textContent = `Scene ${state.activeScene + 1} of 4 · ${sceneName}`;
        if (overlayOut) {
            overlayOut.textContent =
                presentation === "one-scene"
                    ? `ONE_SCENE handoff(0.5) · local ${state.localFraction.toFixed(2)} · Scene ${state.activeScene + 1}`
                    : `STRIP · 0.60× sync · Frame ${state.frame}`;
        }
        syncSlider.setAttribute(
            "aria-valuetext",
            `Frame ${state.frame} of 100, Scene ${state.activeScene + 1} ${sceneName}, foreground ${state.fgPx} pixels, background ${state.bgPx} pixels`,
        );
        for (const btn of root.querySelectorAll("[data-scrub-mode]")) {
            btn.setAttribute("aria-pressed", String(btn.dataset.scrubMode === presentation));
        }
    }

    syncSlider.oninput = renderScrubber;
    syncSlider.onkeydown = (event) => {
        if (event.altKey || event.ctrlKey || event.metaKey) return;
        if (event.key === "Home") {
            event.preventDefault();
            syncSlider.value = "0";
            renderScrubber();
        } else if (event.key === "End") {
            event.preventDefault();
            syncSlider.value = "100";
            renderScrubber();
        }
    };
    for (const btn of root.querySelectorAll("[data-scrub-mode]")) {
        btn.onclick = () => {
            presentation = btn.dataset.scrubMode;
            renderScrubber();
        };
    }
    for (const btn of root.querySelectorAll("[data-scrub-step]")) {
        btn.onclick = () => {
            const delta = Number(btn.dataset.scrubStep);
            syncSlider.value = String(clamp(Number(syncSlider.value) + delta, 0, 100));
            renderScrubber();
        };
    }
    renderScrubber();
}
