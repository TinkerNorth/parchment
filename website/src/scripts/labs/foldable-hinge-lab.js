// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

import { computeFoldableLayout } from "../../lib/modern-lab.mjs";

export default function mountFoldableHinge(section) {
    const stage = section.querySelector("[data-hinge-stage]");
    const crease = section.querySelector("[data-hinge-crease]");
    const primaryPane = section.querySelector('[data-hinge-pane="primary"]');
    const secondaryPane = section.querySelector('[data-hinge-pane="secondary"]');
    const postureBtns = [...section.querySelectorAll("[data-hinge-posture]")];
    const spanBtns = [...section.querySelectorAll("[data-hinge-span]")];
    const metricPosture = section.querySelector('[data-hinge-metric="posture"]');
    const metricSplit = section.querySelector('[data-hinge-metric="split"]');
    const metricOccluded = section.querySelector('[data-hinge-metric="occluded"]');
    const statusEl = section.querySelector("[data-hinge-status]");

    if (!stage) return;
    let posture = "book";
    let span = "across";
    let stageW = stage.clientWidth || 640;
    let stageH = stage.clientHeight || 320;

    function renderHinge() {
        const layout = computeFoldableLayout(posture, {
            widthPx: stageW,
            heightPx: stageH,
            hingeWidthPx: 24,
            totalLanes: 4,
            spanPolicy: span,
        });

        stage.dataset.posture = layout.posture;
        stage.dataset.span = span;

        for (const btn of postureBtns) {
            btn.setAttribute("aria-pressed", String(btn.dataset.hingePosture === posture));
        }
        for (const btn of spanBtns) {
            btn.setAttribute("aria-pressed", String(btn.dataset.hingeSpan === span));
        }

        if (crease) {
            const creaseLabel = crease.querySelector("span");
            if (creaseLabel) {
                creaseLabel.textContent =
                    posture === "tabletop"
                        ? `Hinge ${layout.hingeRect.height}px`
                        : `Hinge ${layout.hingeRect.width}px`;
            }
        }
        if (primaryPane) {
            primaryPane.dataset.lanes = String(layout.leftLanes);
        }
        if (secondaryPane) {
            secondaryPane.dataset.lanes = String(layout.rightLanes);
        }

        if (metricPosture) {
            if (posture === "flat") {
                metricPosture.textContent = "Posture: Flat (unfolded · 0px hinge)";
            } else if (posture === "book") {
                metricPosture.textContent = `Posture: Book (vertical hinge ${layout.hingeRect.width}px)`;
            } else {
                metricPosture.textContent = `Posture: Tabletop (horizontal hinge ${layout.hingeRect.height}px)`;
            }
        }

        if (metricSplit) {
            if (posture === "flat") {
                metricSplit.textContent = `Layout: Unified grid (${layout.leftLanes} cols)`;
            } else if (posture === "tabletop") {
                const paneDesc =
                    span === "left"
                        ? "Top pane focus"
                        : span === "right"
                          ? "Bottom pane focus"
                          : `Top (${Math.round(layout.topPane.height)}px) + Bottom (${Math.round(layout.bottomPane.height)}px)`;
                metricSplit.textContent = `Layout: ${paneDesc}`;
            } else {
                const spanDesc =
                    span === "left"
                        ? `Left pane (${layout.leftLanes} cols · ${Math.round(layout.bannerRect.width)}px)`
                        : span === "right"
                          ? `Right pane (${layout.rightLanes} cols · ${Math.round(layout.bannerRect.width)}px)`
                          : `Split across hinge (${layout.leftLanes} + ${layout.rightLanes} cols)`;
                metricSplit.textContent = `Layout: ${spanDesc}`;
            }
        }

        if (metricOccluded) {
            metricOccluded.textContent = "Occluded cards: 0";
        }
    }

    const ro = new ResizeObserver(() => {
        stageW = stage.clientWidth || stageW;
        stageH = stage.clientHeight || stageH;
        renderHinge();
    });
    ro.observe(stage);

    for (const btn of postureBtns) {
        btn.addEventListener("click", () => {
            posture = btn.dataset.hingePosture;
            renderHinge();
            if (statusEl) {
                statusEl.textContent = `Foldable posture set to ${posture} with zero cards crossing the crease.`;
            }
        });
    }
    for (const btn of spanBtns) {
        btn.addEventListener("click", () => {
            span = btn.dataset.hingeSpan;
            renderHinge();
            if (statusEl) {
                statusEl.textContent =
                    posture === "flat"
                        ? `Flat posture renders a unified grid; ${btn.textContent.trim()} applies in Book or Tabletop posture.`
                        : `Hinge span policy set to ${btn.textContent.trim()}.`;
            }
        });
    }

    renderHinge();
}
