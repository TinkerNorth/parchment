import { announce } from "./announce.js";
import { artwork } from "../lib/artwork.mjs";
import {
    AUTUMN_INSERT_PRINT,
    CHAPTERS,
    GALLERY_PRINTS,
    NESTED_SHELVES,
    PRINTS,
    adaptiveMetrics,
    clamp,
    computeJustifiedLayout,
    computeMasonryLayout,
    parallaxOffsets,
    removeItemWithSnapshot,
    reorderItem,
    restoreRemovedItem,
    scrubState,
    settlePaging,
    settleSnap,
} from "../lib/lab.mjs";

const root = document.querySelector(".motion-lab");
if (root) {
    for (const panel of root.querySelectorAll("[data-lab-interactive]")) {
        panel.hidden = false;
    }

    // Global opt-in gesture & metric overlay toggle (default off)
    const overlayToggle = document.querySelector("#overlay-toggle");
    if (overlayToggle) {
        overlayToggle.hidden = false;
        overlayToggle.onclick = () => {
            const next = overlayToggle.getAttribute("aria-pressed") !== "true";
            overlayToggle.setAttribute("aria-pressed", String(next));
            root.dataset.overlays = next ? "on" : "off";
            announce(
                next ? "Gesture and metric overlays shown" : "Gesture and metric overlays hidden",
            );
        };
    }

    // 1. Paired Snap vs Paging
    const snapStage = document.querySelector("#snap-stage");
    const pagingStage = document.querySelector("#paging-stage");
    if (snapStage && pagingStage) {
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
            const pagingOffset =
                pagingStage.clientWidth / 2 - (pagingPos * pagingStride + pagingW / 2);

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

            const signed =
                liveCards === 0 ? "0.00" : (liveCards > 0 ? "+" : "") + liveCards.toFixed(2);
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
                    applyGesture(
                        previewCards,
                        `Released ${sign}${previewCards.toFixed(2)} card drag`,
                    );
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

    // 2. Paired Parallax On vs Off
    const parallaxSlider = document.querySelector("#parallax-scroll");
    if (parallaxSlider) {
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

    // 3. Synchronized Scrubber
    const syncSlider = document.querySelector("#sync-scrubber");
    if (syncSlider) {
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

    // 4. Adaptive Reflow crossing 415 dp <-> 416 dp
    const adaptiveSlider = document.querySelector("#adaptive-width");
    if (adaptiveSlider) {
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
                btn.setAttribute(
                    "aria-pressed",
                    String(Number(btn.dataset.adaptiveWidth) === m.width),
                );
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

    // 5. Matched Masonry vs Justified Gallery
    const gallerySlider = document.querySelector("#gallery-width");
    if (gallerySlider) {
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

    // 6. Reorder, Swipe-to-Dismiss & Undo
    const gestureList = document.querySelector("#gesture-list");
    if (gestureList) {
        const undoBar = document.querySelector("#gesture-undo-bar");
        const undoText = document.querySelector("#gesture-undo-text");
        const undoBtn = document.querySelector("#gesture-undo-btn");
        const liveOut = document.querySelector("#gesture-live");
        const logOut = document.querySelector("#gesture-log");
        const resetBtn = document.querySelector("#gesture-reset");

        let items = PRINTS.slice(0, 5).map((p) => ({ ...p }));
        let lastRemoved = null;
        let lastCallback = "Idle · Ready for drag, Alt+Arrow reorder, or swipe dismiss";

        function setLive(message) {
            liveOut.textContent = message;
        }

        function renderGestureList(focusSelector = null) {
            gestureList.replaceChildren();
            items.forEach((item, index) => {
                const li = document.createElement("li");
                li.className = "gesture-row";
                li.dataset.itemId = String(item.stableId);
                li.dataset.index = String(index);

                const grip = document.createElement("button");
                grip.type = "button";
                grip.className = "row-grip";
                grip.setAttribute(
                    "aria-label",
                    `Drag ${item.title} to reorder, position ${index + 1} of ${items.length}. Press Alt with Up or Down arrows to move.`,
                );
                grip.textContent = "⋮⋮";

                const thumb = document.createElement("img");
                thumb.className = "gesture-thumb";
                thumb.loading = "lazy";
                Object.assign(thumb, artwork(item.print, "adaptive"));
                thumb.alt = "";

                const info = document.createElement("div");
                info.className = "gesture-info";
                const title = document.createElement("strong");
                title.textContent = item.title;
                const meta = document.createElement("small");
                meta.textContent = `pos ${index} · stableId ${item.stableId}`;
                info.append(title, meta);

                const actions = document.createElement("div");
                actions.className = "gesture-actions";

                const upBtn = document.createElement("button");
                upBtn.type = "button";
                upBtn.className = "lab-btn";
                upBtn.dataset.move = "-1";
                upBtn.disabled = index === 0;
                upBtn.setAttribute("aria-label", `Move up: ${item.title}`);
                upBtn.textContent = "Move up";

                const downBtn = document.createElement("button");
                downBtn.type = "button";
                downBtn.className = "lab-btn";
                downBtn.dataset.move = "1";
                downBtn.disabled = index === items.length - 1;
                downBtn.setAttribute("aria-label", `Move down: ${item.title}`);
                downBtn.textContent = "Move down";

                const dismissBtn = document.createElement("button");
                dismissBtn.type = "button";
                dismissBtn.className = "lab-btn gesture-dismiss";
                dismissBtn.dataset.dismiss = "true";
                dismissBtn.setAttribute("aria-label", `Archive ${item.title}`);
                dismissBtn.textContent = "Archive";

                actions.append(upBtn, downBtn, dismissBtn);
                li.append(grip, thumb, info, actions);

                upBtn.onclick = () =>
                    moveRow(
                        index,
                        index - 1,
                        `li[data-item-id="${item.stableId}"] [data-move="-1"]`,
                    );
                downBtn.onclick = () =>
                    moveRow(
                        index,
                        index + 1,
                        `li[data-item-id="${item.stableId}"] [data-move="1"]`,
                    );
                dismissBtn.onclick = () => dismissRow(index);

                li.onkeydown = (event) => {
                    if (event.altKey && event.key === "ArrowUp" && index > 0) {
                        event.preventDefault();
                        moveRow(index, index - 1, `li[data-item-id="${item.stableId}"] .row-grip`);
                    } else if (
                        event.altKey &&
                        event.key === "ArrowDown" &&
                        index < items.length - 1
                    ) {
                        event.preventDefault();
                        moveRow(index, index + 1, `li[data-item-id="${item.stableId}"] .row-grip`);
                    }
                };

                // Pointer drag on grip handle -> reorder with onDrawDropTarget edge indicator
                grip.onpointerdown = (event) => {
                    if (!event.isPrimary || event.button !== 0) return;
                    event.stopPropagation();
                    const startY = event.clientY;
                    let targetIndex = index;
                    li.classList.add("is-dragging");
                    grip.setPointerCapture(event.pointerId);

                    grip.onpointermove = (moveEv) => {
                        const dy = moveEv.clientY - startY;
                        li.style.transform = `translateY(${dy}px)`;
                        const rows = [...gestureList.querySelectorAll(".gesture-row")];
                        rows.forEach((r) => r.classList.remove("drop-before", "drop-after"));
                        targetIndex = index;
                        for (let r = 0; r < rows.length; r++) {
                            if (r === index) continue;
                            const rect = rows[r].getBoundingClientRect();
                            if (moveEv.clientY >= rect.top && moveEv.clientY <= rect.bottom) {
                                targetIndex = r;
                                rows[r].classList.add(r < index ? "drop-before" : "drop-after");
                                break;
                            }
                        }
                    };
                    const finishDrag = (commit) => {
                        grip.onpointermove = null;
                        grip.onpointerup = null;
                        grip.onpointercancel = null;
                        li.classList.remove("is-dragging");
                        li.style.transform = "";
                        gestureList
                            .querySelectorAll(".gesture-row")
                            .forEach((r) => r.classList.remove("drop-before", "drop-after"));
                        if (commit && targetIndex !== index) {
                            moveRow(
                                index,
                                targetIndex,
                                `li[data-item-id="${item.stableId}"] .row-grip`,
                            );
                        }
                    };
                    grip.onpointerup = () => finishDrag(true);
                    grip.onpointercancel = () => finishDrag(false);
                };

                // Horizontal pointer swipe on row -> dismiss past 35% width
                li.onpointerdown = (event) => {
                    if (!event.isPrimary || event.button !== 0) return;
                    if (event.target.closest("button")) return;
                    const startX = event.clientX;
                    const startY = event.clientY;
                    let swiping = false;
                    li.setPointerCapture(event.pointerId);
                    li.onpointermove = (moveEv) => {
                        const dx = moveEv.clientX - startX;
                        const dy = moveEv.clientY - startY;
                        if (!swiping && Math.abs(dx) > 10 && Math.abs(dx) > Math.abs(dy)) {
                            swiping = true;
                        }
                        if (swiping) {
                            li.style.transform = `translateX(${clamp(dx, -220, 220)}px)`;
                        }
                    };
                    const finishSwipe = (upEv) => {
                        li.onpointermove = null;
                        li.onpointerup = null;
                        li.onpointercancel = null;
                        const dx = upEv ? upEv.clientX - startX : 0;
                        li.style.transform = "";
                        if (swiping && Math.abs(dx) >= li.clientWidth * 0.35) {
                            dismissRow(index, dx < 0 ? "FOCUS_LEFT" : "FOCUS_RIGHT");
                        }
                    };
                    li.onpointerup = finishSwipe;
                    li.onpointercancel = () => finishSwipe(null);
                };

                gestureList.append(li);
            });

            if (lastRemoved) {
                undoBar.hidden = false;
                undoText.textContent = `Archived ${lastRemoved.item.title} from position ${lastRemoved.index + 1}.`;
            } else {
                undoBar.hidden = true;
            }
            logOut.textContent = lastCallback;

            if (focusSelector) {
                const target =
                    gestureList.querySelector(focusSelector) ||
                    gestureList.querySelector(".row-grip");
                if (target && !target.disabled) target.focus();
                else if (target?.closest("li")) {
                    target.closest("li").querySelector(".row-grip")?.focus();
                }
            }
        }

        function moveRow(from, to, focusSelector) {
            if (from === to || to < 0 || to >= items.length) return;
            const moved = items[from];
            items = reorderItem(items, from, to);
            lastCallback = `onMove(${from}, ${to}) → notifyItemRangeMoved(${from}, ${to}, 1)`;
            renderGestureList(focusSelector);
            setLive(`Moved ${moved.title} to position ${to + 1} of ${items.length}.`);
        }

        function dismissRow(index, direction = "FOCUS_LEFT") {
            const { items: nextItems, removed } = removeItemWithSnapshot(items, index);
            if (!removed) return;
            items = nextItems;
            lastRemoved = removed;
            lastCallback = `onSwipe(${index}, ${direction}) → notifyItemRangeRemoved(${index}, 1)`;
            renderGestureList();
            setLive(
                `Archived ${removed.item.title} from position ${removed.index + 1}. Undo available.`,
            );
            undoBtn.focus();
        }

        undoBtn.onclick = () => {
            if (!lastRemoved) return;
            const snapshot = lastRemoved;
            const { items: restored, index } = restoreRemovedItem(items, snapshot);
            items = restored;
            lastRemoved = null;
            lastCallback = `Undo → notifyItemRangeInserted(${index}, 1) (restored stableId ${snapshot.item.stableId})`;
            renderGestureList(`li[data-item-id="${snapshot.item.stableId}"] .row-grip`);
            setLive(`Restored ${snapshot.item.title} to position ${index + 1} of ${items.length}.`);
        };

        resetBtn.onclick = () => {
            items = PRINTS.slice(0, 5).map((p) => ({ ...p }));
            lastRemoved = null;
            lastCallback = "Reset list · 5 coastal prints in original order";
            renderGestureList();
            setLive("Reset list to original 5 prints.");
        };

        renderGestureList();
    }

    // 7. Independent Nested Shelves Retaining Scroll Position
    const nestedFeed = document.querySelector("#nested-feed");
    if (nestedFeed) {
        const shelfAOut = document.querySelector("#shelf-a-readout");
        const shelfBOut = document.querySelector("#shelf-b-readout");
        const storeOut = document.querySelector("#shelf-store-readout");
        const overlayOut = document.querySelector("#nested-overlay");
        const storeToggle = document.querySelector("#shelf-store-toggle");
        const topBtn = document.querySelector("#nested-top");
        const bottomBtn = document.querySelector("#nested-bottom");
        const resetBtn = document.querySelector("#nested-reset");

        const shelfStore = new Map();
        const mounted = new Map();
        let storeEnabled = true;
        let recycledCount = 0;
        let restoredCount = 0;

        for (const shelf of NESTED_SHELVES) {
            shelfStore.set(shelf.key, { scrollLeft: 0, cardIndex: 0 });
        }

        function buildShelfCards(shelf) {
            const track = document.createElement("div");
            track.className = "shelf-track";
            track.tabIndex = 0;
            track.setAttribute("role", "group");
            track.dataset.shelfKey = String(shelf.key);
            track.setAttribute(
                "aria-label",
                `Shelf ${shelf.code}: ${shelf.title} horizontal strip`,
            );

            for (let i = 0; i < 12; i++) {
                const print = PRINTS[(i + shelf.offsetSeed) % PRINTS.length];
                const card = document.createElement("div");
                card.className = "shelf-card";
                const img = document.createElement("img");
                img.loading = "lazy";
                Object.assign(img, artwork(print.print, "adaptive"));
                img.alt = "";
                const label = document.createElement("span");
                label.textContent = `${shelf.code}${i + 1} · ${print.title}`;
                card.append(img, label);
                track.append(card);
            }
            track.onscroll = () => {
                const left = Math.round(track.scrollLeft);
                const cardIndex = Math.round(left / 166);
                shelfStore.set(shelf.key, { scrollLeft: left, cardIndex });
                updateShelfHeader(shelf.key);
                updateShelfMetrics();
            };
            return track;
        }

        function updateShelfHeader(key) {
            const row = nestedFeed.querySelector(`[data-shelf-row="${key}"]`);
            if (!row) return;
            const saved = shelfStore.get(key) || { scrollLeft: 0, cardIndex: 0 };
            const badge = row.querySelector("[data-shelf-offset]");
            const state = row.dataset.recycled === "true" ? "SAVED & RECYCLED" : "LIVE";
            if (badge) {
                badge.textContent = `${state} · ${saved.scrollLeft}px (Card ${saved.cardIndex + 1})`;
            }
        }

        function updateShelfMetrics() {
            const a = shelfStore.get(10) || { scrollLeft: 0, cardIndex: 0 };
            const b = shelfStore.get(20) || { scrollLeft: 0, cardIndex: 0 };
            shelfAOut.textContent = `Shelf A offset: ${a.scrollLeft} px (Card ${a.cardIndex + 1})`;
            shelfBOut.textContent = `Shelf B offset: ${b.scrollLeft} px (Card ${b.cardIndex + 1})`;
            storeOut.textContent = `Recycled: ${recycledCount} · Restored: ${restoredCount}`;
            if (overlayOut) {
                overlayOut.textContent = `ShelfStateStore ${storeEnabled ? "ON" : "OFF"} · A:${a.scrollLeft}px B:${b.scrollLeft}px`;
            }
        }

        function mountShelf(shelf, row) {
            const slot = row.querySelector("[data-shelf-slot]");
            const track = buildShelfCards(shelf);
            slot.replaceChildren(track);
            const saved = shelfStore.get(shelf.key) || { scrollLeft: 0, cardIndex: 0 };
            const restorePx = storeEnabled ? saved.scrollLeft : 0;
            if (!storeEnabled) {
                shelfStore.set(shelf.key, { scrollLeft: 0, cardIndex: 0 });
            }
            track.scrollLeft = restorePx;
            if (row.dataset.wasRecycled === "true" && storeEnabled && restorePx > 0) {
                restoredCount += 1;
            }
            row.dataset.recycled = "false";
            row.dataset.wasRecycled = "false";
            mounted.set(shelf.key, track);
            updateShelfHeader(shelf.key);
        }

        function recycleShelf(shelf, row) {
            const track = mounted.get(shelf.key);
            if (track) {
                const left = Math.round(track.scrollLeft);
                shelfStore.set(shelf.key, { scrollLeft: left, cardIndex: Math.round(left / 166) });
            }
            mounted.delete(shelf.key);
            row.dataset.recycled = "true";
            row.dataset.wasRecycled = "true";
            recycledCount += 1;
            const slot = row.querySelector("[data-shelf-slot]");
            const note = document.createElement("div");
            note.className = "shelf-recycled-note";
            const saved = shelfStore.get(shelf.key);
            note.textContent = storeEnabled
                ? `Row recycled offscreen · ShelfStateStore holds key ${shelf.key} at ${saved.scrollLeft} px`
                : `Row recycled offscreen · Unmanaged row will reset to 0 px on return`;
            slot.replaceChildren(note);
            updateShelfHeader(shelf.key);
        }

        function syncVirtualization() {
            const viewTop = nestedFeed.scrollTop;
            const viewBottom = viewTop + nestedFeed.clientHeight;
            for (const shelf of NESTED_SHELVES) {
                const row = nestedFeed.querySelector(`[data-shelf-row="${shelf.key}"]`);
                if (!row) continue;
                const rowTop = row.offsetTop;
                const rowBottom = rowTop + row.offsetHeight;
                const visible = rowBottom > viewTop - 16 && rowTop < viewBottom + 16;
                const isMounted = mounted.has(shelf.key);
                if (visible && !isMounted) mountShelf(shelf, row);
                else if (!visible && isMounted) recycleShelf(shelf, row);
            }
            updateShelfMetrics();
        }

        // Build outer feed rows
        nestedFeed.replaceChildren();
        for (const shelf of NESTED_SHELVES) {
            const row = document.createElement("section");
            row.className = "nested-shelf";
            row.dataset.shelfRow = String(shelf.key);
            row.dataset.recycled = "false";

            const head = document.createElement("div");
            head.className = "nested-shelf-head";
            const h3 = document.createElement("h3");
            h3.textContent = `Shelf ${shelf.code} · ${shelf.title}`;

            const meta = document.createElement("div");
            meta.className = "nested-shelf-meta";
            const offsetBadge = document.createElement("span");
            offsetBadge.dataset.shelfOffset = "true";

            const prevBtn = document.createElement("button");
            prevBtn.type = "button";
            prevBtn.className = "lab-btn";
            prevBtn.dataset.shelfStep = "-160";
            prevBtn.setAttribute("aria-label", `Scroll Shelf ${shelf.code} left`);
            prevBtn.textContent = "◀";

            const nextBtn = document.createElement("button");
            nextBtn.type = "button";
            nextBtn.className = "lab-btn";
            nextBtn.dataset.shelfStep = "160";
            nextBtn.setAttribute("aria-label", `Scroll Shelf ${shelf.code} right`);
            nextBtn.textContent = "▶";

            for (const btn of [prevBtn, nextBtn]) {
                btn.onclick = () => {
                    const track = mounted.get(shelf.key);
                    if (!track) return;
                    const maxScroll = Math.max(0, track.scrollWidth - track.clientWidth);
                    const nextLeft = clamp(
                        Math.round(track.scrollLeft) + Number(btn.dataset.shelfStep),
                        0,
                        maxScroll,
                    );
                    track.scrollLeft = nextLeft;
                    shelfStore.set(shelf.key, {
                        scrollLeft: nextLeft,
                        cardIndex: Math.round(nextLeft / 166),
                    });
                    updateShelfHeader(shelf.key);
                    updateShelfMetrics();
                };
            }

            meta.append(offsetBadge, prevBtn, nextBtn);
            head.append(h3, meta);

            const slot = document.createElement("div");
            slot.dataset.shelfSlot = "true";
            row.append(head, slot);
            nestedFeed.append(row);
        }

        nestedFeed.onscroll = syncVirtualization;

        storeToggle.onclick = () => {
            storeEnabled = !storeEnabled;
            storeToggle.setAttribute("aria-pressed", String(storeEnabled));
            storeToggle.textContent = storeEnabled
                ? "ShelfStateStore: ON (retain)"
                : "ShelfStateStore: OFF (reset)";
            updateShelfMetrics();
        };
        topBtn.onclick = () => {
            nestedFeed.scrollTop = 0;
            syncVirtualization();
        };
        bottomBtn.onclick = () => {
            nestedFeed.scrollTop = nestedFeed.scrollHeight;
            syncVirtualization();
        };
        resetBtn.onclick = () => {
            for (const shelf of NESTED_SHELVES) {
                shelfStore.set(shelf.key, { scrollLeft: 0, cardIndex: 0 });
                const track = mounted.get(shelf.key);
                if (track) track.scrollLeft = 0;
            }
            nestedFeed.scrollTop = 0;
            syncVirtualization();
            recycledCount = 0;
            restoredCount = 0;
            for (const shelf of NESTED_SHELVES) updateShelfHeader(shelf.key);
            updateShelfMetrics();
        };
        syncVirtualization();
    }

    // 8. Chapter Scrubber & Stable-ID Jump
    const chapterViewport = document.querySelector("#chapter-viewport");
    if (chapterViewport) {
        const railButtonsWrap = document.querySelector("#chapter-rail-buttons");
        const chapterRange = document.querySelector("#chapter-range");
        const activeOut = document.querySelector("#scrubber-active-chapter");
        const jumpOut = document.querySelector("#scrubber-jump-status");
        const overlayOut = document.querySelector("#scrubber-overlay");
        const insertAutumnBtn = document.querySelector("#chapter-insert-autumn");
        const jump401Btn = document.querySelector("#chapter-jump-401");
        const jump301Btn = document.querySelector("#chapter-jump-301");
        const resetBtn = document.querySelector("#chapter-reset");

        let chaptersState = CHAPTERS.map((c) => ({
            ...c,
            items: c.items.map((item) => ({ ...item })),
        }));
        let activeChapterIndex = 0;
        let highlightedStableId = 101;
        let autumnInserted = false;
        let scrollGuardGen = 0;

        function computeChapterStarts() {
            let offset = 0;
            return chaptersState.map((chapter) => {
                const start = offset;
                offset += chapter.items.length;
                return { ...chapter, firstPosition: start };
            });
        }

        function updateActiveChapterDisplay() {
            const starts = computeChapterStarts();
            const current = starts[activeChapterIndex] || starts[0];
            railButtonsWrap.querySelectorAll("button").forEach((btn, i) => {
                if (i === activeChapterIndex) btn.setAttribute("aria-current", "true");
                else btn.removeAttribute("aria-current");
            });
            chapterRange.value = String(activeChapterIndex);
            chapterRange.setAttribute(
                "aria-valuetext",
                `${current.name}, starts at position ${current.firstPosition}`,
            );
            activeOut.textContent = `Active chapter: ${current.name} (key ${current.key} · pos ${current.firstPosition})`;
            if (overlayOut) {
                overlayOut.textContent = starts
                    .map((c) => `${c.name}:pos ${c.firstPosition}`)
                    .join(" · ");
            }
        }

        function renderChapters() {
            const starts = computeChapterStarts();
            chapterViewport.replaceChildren();

            let globalPos = 0;
            starts.forEach((chapter, cIdx) => {
                const group = document.createElement("section");
                group.className = "chapter-group";
                group.dataset.chapterKey = String(chapter.key);
                group.dataset.chapterIndex = String(cIdx);

                const heading = document.createElement("h3");
                const nameSpan = document.createElement("span");
                nameSpan.textContent = chapter.name;
                const posSpan = document.createElement("span");
                posSpan.textContent = `starts pos ${chapter.firstPosition}`;
                heading.append(nameSpan, posSpan);
                group.append(heading);

                for (const item of chapter.items) {
                    const pos = globalPos++;
                    const row = document.createElement("div");
                    row.className = "chapter-item";
                    row.dataset.stableId = String(item.stableId);
                    row.dataset.pos = String(pos);
                    row.dataset.chapterIndex = String(cIdx);
                    row.dataset.highlighted = String(item.stableId === highlightedStableId);

                    const img = document.createElement("img");
                    img.loading = "lazy";
                    Object.assign(img, artwork(item.print, "adaptive"));
                    img.alt = "";
                    const body = document.createElement("div");
                    const title = document.createElement("strong");
                    title.textContent = item.title;
                    const meta = document.createElement("small");
                    meta.textContent = `pos ${pos} · stableId ${item.stableId} · ${item.note}`;
                    body.append(title, meta);
                    row.append(img, body);
                    group.append(row);
                }
                chapterViewport.append(group);
            });

            railButtonsWrap.replaceChildren();
            starts.forEach((chapter, cIdx) => {
                const btn = document.createElement("button");
                btn.type = "button";
                btn.dataset.chapterKey = String(chapter.key);
                if (cIdx === activeChapterIndex) btn.setAttribute("aria-current", "true");
                const label = document.createElement("span");
                label.textContent = chapter.name;
                const pos = document.createElement("small");
                pos.textContent = `#${chapter.firstPosition}`;
                btn.append(label, pos);
                btn.onclick = () => scrubToChapter(cIdx);
                railButtonsWrap.append(btn);
            });

            insertAutumnBtn.disabled = autumnInserted;
            updateActiveChapterDisplay();
        }

        function scrollProgrammatically(top) {
            const gen = ++scrollGuardGen;
            chapterViewport.scrollTo({ top, behavior: "auto" });
            requestAnimationFrame(() => {
                requestAnimationFrame(() => {
                    if (gen === scrollGuardGen) scrollGuardGen = 0;
                });
            });
        }

        function scrollElementToReadingLine(el, fraction = 0.25) {
            const targetTop = Math.max(
                0,
                el.offsetTop - Math.round(chapterViewport.clientHeight * fraction),
            );
            scrollProgrammatically(targetTop);
        }

        function scrubToChapter(cIdx) {
            activeChapterIndex = clamp(cIdx, 0, chaptersState.length - 1);
            const starts = computeChapterStarts();
            const chapter = starts[activeChapterIndex];
            const firstItem = chapter.items[0];
            highlightedStableId = firstItem.stableId;
            renderChapters();
            const group = chapterViewport.querySelector(
                `[data-chapter-index="${activeChapterIndex}"]`,
            );
            if (group) scrollElementToReadingLine(group, 0);
            jumpOut.textContent = `scrubToKey(${chapter.key}) → ${chapter.name} (pos ${chapter.firstPosition} · ${firstItem.title})`;
        }

        function jumpToStableId(stableId) {
            const starts = computeChapterStarts();
            let foundPos = -1;
            let foundChapterIdx = 0;
            let foundItem = null;
            let cursor = 0;
            for (let c = 0; c < starts.length; c++) {
                for (const item of starts[c].items) {
                    if (item.stableId === stableId) {
                        foundPos = cursor;
                        foundChapterIdx = c;
                        foundItem = item;
                    }
                    cursor++;
                }
            }
            if (!foundItem) return;
            activeChapterIndex = foundChapterIdx;
            highlightedStableId = stableId;
            renderChapters();
            const el = chapterViewport.querySelector(`[data-stable-id="${stableId}"]`);
            if (el) scrollElementToReadingLine(el, 0.25);
            jumpOut.textContent = `smoothScrollToItemId(${stableId}, SnapAlignment(0.25, 0)) → ${foundItem.title} at pos ${foundPos} (${starts[foundChapterIdx].name})`;
        }

        chapterRange.oninput = () => scrubToChapter(Number(chapterRange.value));

        chapterViewport.onscroll = () => {
            if (scrollGuardGen !== 0) return;
            const groups = [...chapterViewport.querySelectorAll(".chapter-group")];
            if (!groups.length) return;
            const atBottom =
                chapterViewport.scrollTop + chapterViewport.clientHeight >=
                chapterViewport.scrollHeight - 2;
            let best = 0;
            if (atBottom) {
                best = groups.length - 1;
            } else {
                const readingLine =
                    chapterViewport.scrollTop + Math.round(chapterViewport.clientHeight * 0.25);
                for (let i = 0; i < groups.length; i++) {
                    if (groups[i].offsetTop <= readingLine) best = i;
                }
            }
            if (best !== activeChapterIndex) {
                activeChapterIndex = best;
                updateActiveChapterDisplay();
            }
        };

        insertAutumnBtn.onclick = () => {
            if (autumnInserted) return;
            autumnInserted = true;
            chaptersState[2].items.push({ ...AUTUMN_INSERT_PRINT });
            renderChapters();
            jumpOut.textContent =
                "Inserted Autumn Squall (ID 399) into Autumn · Winter now starts at pos 10 (Spruce Reach ID 401 shifted 9 → 10).";
        };

        jump401Btn.onclick = () => jumpToStableId(401);
        jump301Btn.onclick = () => jumpToStableId(301);

        resetBtn.onclick = () => {
            chaptersState = CHAPTERS.map((c) => ({
                ...c,
                items: c.items.map((item) => ({ ...item })),
            }));
            autumnInserted = false;
            activeChapterIndex = 0;
            highlightedStableId = 101;
            renderChapters();
            scrollProgrammatically(0);
            jumpOut.textContent =
                "Reset chapters to 12 prints across Spring, Summer, Autumn, and Winter.";
        };

        renderChapters();
        jumpOut.textContent = "Ready · Scrub a chapter or jump directly by stable ID.";
    }
}
