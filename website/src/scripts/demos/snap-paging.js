// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

import { PRINTS, clamp, settlePaging, settleSnap } from "../../lib/lab.mjs";

export function mountSnapPaging(root) {
    const snapStage = document.querySelector("#snap-stage");
    const pagingStage = document.querySelector("#paging-stage");
    if (!snapStage || !pagingStage) return;

    const snapTrack = document.querySelector("#snap-track");
    const pagingTrack = document.querySelector("#paging-track");
    const snapOut = document.querySelector("#snap-settled");
    const pagingOut = document.querySelector("#paging-settled");
    const deltaOut = document.querySelector("#snap-paging-delta");
    const statusOut = document.querySelector("#sp-status");
    const snapOverlay = document.querySelector("#snap-overlay");
    const pagingOverlay = document.querySelector("#paging-overlay");
    const gestureSlider = document.querySelector("#sp-gesture-slider");
    const gestureLabel = document.querySelector("#sp-gesture-label");
    const releaseBtn = document.querySelector("#sp-release-btn");

    let snapIndex = 0;
    let pagingIndex = 0;
    let previewCards = 0;

    function strideOf(track) {
        const card = track.querySelector(".strip-card");
        return (card?.offsetWidth || 180) + 12;
    }

    function cardWidthOf(track) {
        return track.querySelector(".strip-card")?.offsetWidth || 180;
    }

    function renderTracks(liveCards = 0) {
        const snapStride = strideOf(snapTrack);
        const snapW = cardWidthOf(snapTrack);
        const pagingStride = strideOf(pagingTrack);
        const pagingW = cardWidthOf(pagingTrack);

        const snapPos = clamp(snapIndex + liveCards, -0.45, PRINTS.length - 0.55);
        const pagingPos = clamp(pagingIndex + liveCards, -0.45, PRINTS.length - 0.55);

        const snapOffset = snapStage.clientWidth / 2 - (snapPos * snapStride + snapW / 2);
        const pagingOffset = pagingStage.clientWidth / 2 - (pagingPos * pagingStride + pagingW / 2);

        snapTrack.style.transform = `translate3d(${Math.round(snapOffset)}px, 0, 0)`;
        pagingTrack.style.transform = `translate3d(${Math.round(pagingOffset)}px, 0, 0)`;

        snapTrack.querySelectorAll(".strip-card").forEach((card, i) => {
            card.dataset.active = String(i === snapIndex);
        });
        pagingTrack.querySelectorAll(".strip-card").forEach((card, i) => {
            card.dataset.active = String(i === pagingIndex);
        });

        const snapPrint = PRINTS[snapIndex];
        const pagingPrint = PRINTS[pagingIndex];
        snapOut.textContent = `Snap: Card ${snapIndex + 1} of ${PRINTS.length} (${snapPrint.title})`;
        pagingOut.textContent = `Paging: Card ${pagingIndex + 1} of ${PRINTS.length} (${pagingPrint.title})`;
        const gap = Math.abs(snapIndex - pagingIndex);
        deltaOut.textContent =
            gap === 0
                ? "Aligned on same card"
                : `Divergence: ${gap} ${gap === 1 ? "card" : "cards"} apart`;

        const signed = liveCards === 0 ? "0.00" : (liveCards > 0 ? "+" : "") + liveCards.toFixed(2);
        if (snapOverlay) {
            snapOverlay.textContent = `Center line 50% · Δ ${signed} cards → nearest #${settleSnap(snapIndex, liveCards, PRINTS.length) + 1}`;
        }
        if (pagingOverlay) {
            pagingOverlay.textContent = `Clamp ±1 page · Δ ${signed} cards → #${settlePaging(pagingIndex, liveCards, PRINTS.length) + 1}`;
        }
    }

    function applyGesture(dragCards, label) {
        const prevSnap = snapIndex;
        const prevPaging = pagingIndex;
        snapIndex = settleSnap(snapIndex, dragCards, PRINTS.length);
        pagingIndex = settlePaging(pagingIndex, dragCards, PRINTS.length);
        previewCards = 0;
        if (gestureSlider) {
            gestureSlider.value = "0";
            gestureLabel.textContent = "0.00 cards (ready)";
            gestureSlider.setAttribute("aria-valuetext", "0.00 cards (ready)");
        }
        snapStage.classList.remove("dragging");
        pagingStage.classList.remove("dragging");
        renderTracks(0);
        statusOut.textContent = `${label}: Snap ${prevSnap + 1} → ${snapIndex + 1} (${PRINTS[snapIndex].title}); Paging ${prevPaging + 1} → ${pagingIndex + 1} (${PRINTS[pagingIndex].title}).`;
    }

    for (const button of root.querySelectorAll("[data-sp-gesture]")) {
        button.onclick = () => {
            const kind = button.dataset.spGesture;
            if (kind === "short") {
                applyGesture(0.35, "Short swipe (+0.35 card)");
            } else if (kind === "fling") {
                applyGesture(2.6, "Strong fling (+2.6 cards)");
            } else if (kind === "reverse") {
                applyGesture(-2.6, "Reverse fling (−2.6 cards)");
            } else if (kind === "reset") {
                snapIndex = 0;
                pagingIndex = 0;
                previewCards = 0;
                if (gestureSlider) {
                    gestureSlider.value = "0";
                    gestureLabel.textContent = "0.00 cards (ready)";
                    gestureSlider.setAttribute("aria-valuetext", "0.00 cards (ready)");
                }
                snapStage.classList.remove("dragging");
                pagingStage.classList.remove("dragging");
                renderTracks(0);
                statusOut.textContent = "Reset both tracks to Card 1 (Signal Point).";
            }
        };
    }

    if (gestureSlider) {
        gestureSlider.oninput = () => {
            previewCards = Number(gestureSlider.value) / 100;
            const sign = previewCards > 0 ? "+" : "";
            gestureLabel.textContent = `${sign}${previewCards.toFixed(2)} cards (holding)`;
            gestureSlider.setAttribute(
                "aria-valuetext",
                `${sign}${previewCards.toFixed(2)} cards before release`,
            );
            snapStage.classList.add("dragging");
            pagingStage.classList.add("dragging");
            renderTracks(previewCards);
        };
        gestureSlider.onkeydown = (event) => {
            if (event.key === "Enter" && previewCards !== 0) {
                event.preventDefault();
                const sign = previewCards > 0 ? "+" : "";
                applyGesture(previewCards, `Released ${sign}${previewCards.toFixed(2)} card drag`);
            }
        };
    }
    if (releaseBtn) {
        releaseBtn.onclick = () => {
            const amount = previewCards === 0 ? 0.35 : previewCards;
            const sign = amount > 0 ? "+" : "";
            applyGesture(amount, `Released ${sign}${amount.toFixed(2)} card drag`);
        };
    }

    function wireStripDrag(stage) {
        let drag = null;
        stage.onpointerdown = (event) => {
            if (!event.isPrimary || event.button !== 0) return;
            drag = {
                id: event.pointerId,
                startX: event.clientX,
                lastX: event.clientX,
                lastTime: performance.now(),
                velocity: 0,
            };
            stage.setPointerCapture(event.pointerId);
            snapStage.classList.add("dragging");
            pagingStage.classList.add("dragging");
        };
        stage.onpointermove = (event) => {
            if (drag?.id !== event.pointerId) return;
            const now = performance.now();
            const dt = Math.max(1, now - drag.lastTime);
            drag.velocity = (event.clientX - drag.lastX) / dt;
            drag.lastX = event.clientX;
            drag.lastTime = now;
            const dx = event.clientX - drag.startX;
            const cards = -dx / strideOf(snapTrack);
            renderTracks(cards);
        };
        function endDrag(event) {
            if (drag?.id !== event.pointerId) return;
            const dx = event.clientX - drag.startX;
            const stride = strideOf(snapTrack);
            const projectedCards = -(dx + drag.velocity * 180) / stride;
            drag = null;
            snapStage.classList.remove("dragging");
            pagingStage.classList.remove("dragging");
            if (Math.abs(dx) < 6) {
                renderTracks(0);
                return;
            }
            const sign = projectedCards > 0 ? "+" : "";
            applyGesture(
                projectedCards,
                `Pointer drag (${sign}${projectedCards.toFixed(2)} cards)`,
            );
        }
        stage.onpointerup = endDrag;
        stage.onpointercancel = () => {
            drag = null;
            snapStage.classList.remove("dragging");
            pagingStage.classList.remove("dragging");
            renderTracks(0);
        };
    }
    wireStripDrag(snapStage);
    wireStripDrag(pagingStage);
    new ResizeObserver(() => renderTracks(previewCards)).observe(snapStage);
    renderTracks(0);
}
