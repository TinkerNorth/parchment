// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

import { announce } from "./announce.js";
import {
    createFrameScheduler,
    createReducedMotionController,
    stepCriticallyDampedSpring,
} from "./lab-runtime.js";
import { artwork } from "../lib/artwork.mjs";
import {
    CAROUSEL_PRESET_META,
    INDICATOR_STYLE_META,
    computeIndicatorDrawModel,
    createAutoPlayState,
    createCarouselGeometry,
    floorMod,
    stepAutoPlay,
} from "../lib/carousel-math.mjs";
import { PRINTS, clamp } from "../lib/lab.mjs";
import {
    applyPinchScale,
    commitPinchTier,
    computeDepthLayers,
    computeEdgeAutoScrollSpeed,
    computeFocalAnchoredScrollTop,
    computeFoldableLayout,
    createChromeState,
    createExtentSumTree,
    createLassoState,
    createPinchZoomState,
    createPrependState,
    endLasso,
    prependItems,
    snapChromeTarget,
    startLasso,
    stepChromeScroll,
    updateLasso,
} from "../lib/modern-lab.mjs";
import {
    SPATIAL_PRESETS,
    SPATIAL_PRESET_META,
    bringCardToFront,
    createCardDeckState,
    dismissTopCard,
    evaluateDeckCard,
    evaluateSpatialPose,
    resetDeck,
    shouldCommitDismiss,
    togglePinCard,
    undoDismiss,
} from "../lib/spatial-math.mjs";

const CODE_TRACK_STORAGE_KEY = "parchment:code-track";

function parseColorRgb(colorStr, fallback) {
    const raw = (colorStr || "").trim();
    if (/^#[0-9a-f]{6}$/i.test(raw)) {
        return [
            parseInt(raw.slice(1, 3), 16),
            parseInt(raw.slice(3, 5), 16),
            parseInt(raw.slice(5, 7), 16),
        ];
    }
    if (/^#[0-9a-f]{3}$/i.test(raw)) {
        return [
            parseInt(raw[1] + raw[1], 16),
            parseInt(raw[2] + raw[2], 16),
            parseInt(raw[3] + raw[3], 16),
        ];
    }
    const rgbMatch = raw.match(/rgba?\(\s*(\d+)\s*,\s*(\d+)\s*,\s*(\d+)/i);
    if (rgbMatch) {
        return [Number(rgbMatch[1]), Number(rgbMatch[2]), Number(rgbMatch[3])];
    }
    return fallback;
}

function mixRgb(a, b, t, alpha = 1) {
    const k = clamp(t, 0, 1);
    const r = Math.round(a[0] + (b[0] - a[0]) * k);
    const g = Math.round(a[1] + (b[1] - a[1]) * k);
    const bl = Math.round(a[2] + (b[2] - a[2]) * k);
    return alpha >= 0.999
        ? `rgb(${r}, ${g}, ${bl})`
        : `rgba(${r}, ${g}, ${bl}, ${alpha.toFixed(3)})`;
}

function drawRoundedRect(ctx, x, y, w, h, radius) {
    const r = Math.max(0, Math.min(radius, w * 0.5, h * 0.5));
    ctx.beginPath();
    if (typeof ctx.roundRect === "function") {
        ctx.roundRect(x, y, w, h, r);
    } else {
        ctx.moveTo(x + r, y);
        ctx.lineTo(x + w - r, y);
        ctx.quadraticCurveTo(x + w, y, x + w, y + r);
        ctx.lineTo(x + w, y + h - r);
        ctx.quadraticCurveTo(x + w, y + h, x + w - r, y + h);
        ctx.lineTo(x + r, y + h);
        ctx.quadraticCurveTo(x, y + h, x, y + h - r);
        ctx.lineTo(x, y + r);
        ctx.quadraticCurveTo(x, y, x + r, y);
        ctx.closePath();
    }
    ctx.fill();
}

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

const root = document.querySelector(".motion-lab");
if (root) {
    for (const panel of root.querySelectorAll(".next-lab-card [data-lab-interactive]")) {
        panel.hidden = false;
    }

    const scheduler = createFrameScheduler();
    const reducedMotionCallbacks = [];

    // -----------------------------------------------------------------------
    // Reduced Motion Controller
    // -----------------------------------------------------------------------
    const reducedMotionToggle = document.querySelector("#reduced-motion-toggle");
    if (reducedMotionToggle) {
        reducedMotionToggle.hidden = false;
    }
    const reducedMotionCtrl = createReducedMotionController(root, reducedMotionToggle);
    reducedMotionCtrl.subscribe((reduced) => {
        for (const fn of reducedMotionCallbacks) {
            fn(reduced);
        }
        announce(
            reduced
                ? "Reduced motion enabled: 3D transforms flattened, auto-play paused, backdrops locked"
                : "Reduced motion disabled: full 3D and parallax motion active",
        );
    });

    // -----------------------------------------------------------------------
    // Synced TwinCodeTabs Hydration (all 9 instances)
    // -----------------------------------------------------------------------
    const twinContainers = [...root.querySelectorAll("[data-twin-tabs]")];
    if (twinContainers.length > 0) {
        let activeTrack = "views";
        try {
            const saved = localStorage.getItem(CODE_TRACK_STORAGE_KEY);
            if (saved === "views" || saved === "compose") {
                activeTrack = saved;
            }
        } catch {}

        const hydratedTabs = twinContainers.map((container) => {
            container.dataset.hydrated = "true";
            const tablist = container.querySelector("[data-twin-tablist]");
            if (tablist) tablist.hidden = false;
            const viewsTab = container.querySelector('[data-twin-tab="views"]');
            const composeTab = container.querySelector('[data-twin-tab="compose"]');
            const viewsPanel = container.querySelector('[data-twin-panel="views"]');
            const composePanel = container.querySelector('[data-twin-panel="compose"]');
            if (viewsPanel && viewsTab) {
                viewsPanel.setAttribute("role", "tabpanel");
                viewsPanel.setAttribute("aria-labelledby", viewsTab.id);
            }
            if (composePanel && composeTab) {
                composePanel.setAttribute("role", "tabpanel");
                composePanel.setAttribute("aria-labelledby", composeTab.id);
            }
            return { container, tablist, viewsTab, composeTab, viewsPanel, composePanel };
        });

        function applyTwinTrack(
            nextTrack,
            { persist = true, focusEntry = null, notify = false } = {},
        ) {
            activeTrack = nextTrack === "compose" ? "compose" : "views";
            if (persist) {
                try {
                    localStorage.setItem(CODE_TRACK_STORAGE_KEY, activeTrack);
                } catch {}
            }
            for (const entry of hydratedTabs) {
                const isCompose = activeTrack === "compose";
                if (entry.viewsTab) {
                    entry.viewsTab.setAttribute("aria-selected", String(!isCompose));
                    entry.viewsTab.tabIndex = isCompose ? -1 : 0;
                }
                if (entry.composeTab) {
                    entry.composeTab.setAttribute("aria-selected", String(isCompose));
                    entry.composeTab.tabIndex = isCompose ? 0 : -1;
                }
                if (entry.viewsPanel) entry.viewsPanel.hidden = isCompose;
                if (entry.composePanel) entry.composePanel.hidden = !isCompose;
            }
            if (focusEntry) {
                const targetTab =
                    activeTrack === "compose" ? focusEntry.composeTab : focusEntry.viewsTab;
                targetTab?.focus();
            }
            if (notify) {
                announce(
                    activeTrack === "compose"
                        ? "Code tabs switched to Jetpack Compose"
                        : "Code tabs switched to Views / XML",
                );
            }
        }

        for (const entry of hydratedTabs) {
            const tabs = [entry.viewsTab, entry.composeTab].filter(Boolean);
            for (const tab of tabs) {
                tab.addEventListener("click", () => {
                    applyTwinTrack(tab.dataset.twinTab, { notify: true });
                });
                tab.addEventListener("keydown", (event) => {
                    if (event.altKey || event.ctrlKey || event.metaKey) return;
                    if (event.key === "ArrowRight" || event.key === "ArrowLeft") {
                        event.preventDefault();
                        const next = activeTrack === "views" ? "compose" : "views";
                        applyTwinTrack(next, { focusEntry: entry, notify: true });
                    } else if (event.key === "Home") {
                        event.preventDefault();
                        applyTwinTrack("views", { focusEntry: entry, notify: true });
                    } else if (event.key === "End") {
                        event.preventDefault();
                        applyTwinTrack("compose", { focusEntry: entry, notify: true });
                    }
                });
            }
        }

        applyTwinTrack(activeTrack, { persist: false });
    }

    // -----------------------------------------------------------------------
    // Section 1: Spatial 3D Stage & Swipe Card Deck (#lab-spatial-3d)
    // -----------------------------------------------------------------------
    const spatialSection = document.querySelector("#lab-spatial-3d");
    if (spatialSection) {
        const stage = spatialSection.querySelector("[data-spatial-stage]");
        const cards = [...spatialSection.querySelectorAll("[data-spatial-card]")];
        const presetBtns = [...spatialSection.querySelectorAll("[data-spatial-preset]")];
        const toggleBtns = [...spatialSection.querySelectorAll("[data-spatial-toggle]")];
        const scrubWrap = spatialSection.querySelector("[data-spatial-scrub-wrap]");
        const scrubInput = spatialSection.querySelector("#spatial-scrub");
        const scrubOut = spatialSection.querySelector("#spatial-scrub-out");
        const deckControls = spatialSection.querySelector("[data-deck-controls]");
        const deckNopeBtn = spatialSection.querySelector('[data-deck-action="nope"]');
        const deckLikeBtn = spatialSection.querySelector('[data-deck-action="like"]');
        const deckUndoBtn = spatialSection.querySelector('[data-deck-action="undo"]');
        const deckResetBtn = spatialSection.querySelector('[data-deck-action="reset"]');
        const overlayEl = spatialSection.querySelector("[data-spatial-overlay]");
        const statusEl = spatialSection.querySelector("[data-spatial-status]");
        const metricPreset = spatialSection.querySelector('[data-spatial-metric="preset"]');
        const metricPose = spatialSection.querySelector('[data-spatial-metric="pose"]');
        const metricShading = spatialSection.querySelector('[data-spatial-metric="shading"]');
        const metricPins = spatialSection.querySelector('[data-spatial-metric="pins"]');

        if (stage && cards.length > 0) {
            stage.dataset.hydrated = "true";

            const cardCount = cards.length;
            const cardById = new Map();
            const stampById = new Map();
            const pinBtnById = new Map();

            for (const card of cards) {
                const id = card.dataset.cardId;
                cardById.set(id, card);
                const surface = card.querySelector(".spatial-card-surface");
                let stamp = card.querySelector("[data-spatial-stamp]");
                if (!stamp && surface) {
                    stamp = document.createElement("div");
                    stamp.className = "spatial-card-stamp";
                    stamp.dataset.spatialStamp = "";
                    stamp.setAttribute("aria-hidden", "true");
                    surface.append(stamp);
                }
                if (stamp) stampById.set(id, stamp);

                const pinBtn = card.querySelector("[data-spatial-pin]");
                if (pinBtn) {
                    pinBtnById.set(id, pinBtn);
                }
            }

            // Centered empty-deck prompt (hidden unless all cards are dismissed in deck mode)
            const emptyBanner = document.createElement("div");
            emptyBanner.className = "spatial-deck-empty";
            emptyBanner.hidden = true;
            emptyBanner.innerHTML =
                "<strong>All 6 coastal cards swiped</strong><span>Use Undo to bring back the last card or Reset deck to start over.</span>";
            stage.append(emptyBanner);

            // Preserve Undo icon while updating Undo (N) label cleanly
            const undoIcon = deckUndoBtn?.querySelector("svg") || null;
            const undoLabelSpan = document.createElement("span");
            if (deckUndoBtn) {
                deckUndoBtn.textContent = "";
                if (undoIcon) deckUndoBtn.append(undoIcon, " ");
                undoLabelSpan.textContent = "Undo";
                deckUndoBtn.append(undoLabelSpan);
            }

            let preset = "coverflow";
            const surface = {
                rounded: true,
                transparent: false,
                scrim: true,
                unclipped: false,
            };

            let stageW = stage.clientWidth || 640;
            let stageH = stage.clientHeight || 360;
            let cardW = cards[0]?.offsetWidth || 214;
            let cardH = cards[0]?.offsetHeight || 288;

            // Spatial scroll spring scaled in centi-cards (1 card = 100 units)
            // so stepCriticallyDampedSpring's 0.25 epsilon settles to 0.0025 cards (~0.5 px).
            const SPATIAL_SCALE = 100;
            const spatialSpring = {
                value: 0,
                target: 0,
                velocity: 0,
                reducedMotion: reducedMotionCtrl.isReduced(),
            };

            let deckState = createCardDeckState(PRINTS, { visibleDepth: 3 });
            const deckSpringX = {
                value: 0,
                target: 0,
                velocity: 0,
                reducedMotion: reducedMotionCtrl.isReduced(),
            };
            const deckSpringY = {
                value: 0,
                target: 0,
                velocity: 0,
                reducedMotion: reducedMotionCtrl.isReduced(),
            };
            let deckFlyingOut = null; // { direction: "LEFT"|"RIGHT"|"UP" }
            let deckDragging = false;
            let spatialDragging = false;

            const ro = new ResizeObserver(() => {
                stageW = stage.clientWidth || stageW;
                stageH = stage.clientHeight || stageH;
                cardW = cards[0]?.offsetWidth || cardW;
                cardH = cards[0]?.offsetHeight || cardH;
                renderSpatial();
            });
            ro.observe(stage);

            function presetStride(name) {
                switch (name) {
                    case "cube":
                    case "book":
                    case "accordion":
                        return cardW;
                    case "cylinder":
                        return cardW + 14;
                    case "helix":
                        return cardW + 18;
                    case "coverflow":
                    default:
                        return cardW + 16;
                }
            }

            function syncSurfaceDom() {
                stage.dataset.rounded = String(surface.rounded);
                stage.dataset.transparent = String(surface.transparent);
                stage.dataset.scrim = String(surface.scrim);
                stage.dataset.unclipped = String(surface.unclipped);
                for (const btn of toggleBtns) {
                    const key = btn.dataset.spatialToggle;
                    if (key in surface) {
                        btn.setAttribute("aria-pressed", String(surface[key]));
                    }
                }
                const shapeLabel = surface.transparent
                    ? "Transparent arch"
                    : surface.rounded
                      ? "Rounded 16px"
                      : "Square 2px";
                const shadeLabel = !surface.scrim
                    ? "Shading off"
                    : surface.unclipped
                      ? "Unclipped bug (SRC_OVER)"
                      : "SRC_ATOP clipped";
                if (metricShading) {
                    metricShading.textContent = `Shading: ${shadeLabel} · ${shapeLabel}`;
                }
            }

            function syncPinButtons() {
                const pinned = deckState.pinnedIds;
                for (const [id, btn] of pinBtnById.entries()) {
                    const isPinned = pinned.has(id);
                    const print = PRINTS.find((p) => p.id === id);
                    const title = print ? print.title : id;
                    btn.setAttribute("aria-pressed", String(isPinned));
                    btn.textContent = isPinned ? "★ Pinned" : "★ Pin";
                    btn.setAttribute("aria-label", isPinned ? `Pinned ${title}` : `Pin ${title}`);
                }
                if (metricPins) {
                    metricPins.textContent = `Pinned: ${pinned.size}`;
                }
            }

            function syncDeckButtons() {
                const undoCount = deckState.undoStack.length;
                if (deckUndoBtn) {
                    deckUndoBtn.disabled = undoCount === 0;
                    undoLabelSpan.textContent = undoCount > 0 ? `Undo (${undoCount})` : "Undo";
                }
                const empty = deckState.cards.length === 0;
                if (deckNopeBtn) deckNopeBtn.disabled = empty;
                if (deckLikeBtn) deckLikeBtn.disabled = empty;
            }

            function renderSpatial3D() {
                const reduced = reducedMotionCtrl.isReduced();
                const meta = SPATIAL_PRESET_META[preset];
                const stride = presetStride(preset);
                const halfN = cardCount / 2;
                stage.style.perspective = reduced ? "none" : `${meta.perspectivePx}px`;
                emptyBanner.hidden = true;

                const pos = spatialSpring.value / SPATIAL_SCALE;
                const activeIndex =
                    preset === "cylinder"
                        ? floorMod(Math.round(pos), cardCount)
                        : clamp(Math.round(pos), 0, cardCount - 1);

                let activePose = null;
                for (let i = 0; i < cardCount; i++) {
                    const card = cards[i];
                    const id = card.dataset.cardId;
                    let diff = i - pos;
                    if (preset === "cylinder") {
                        diff = ((((diff + halfN) % cardCount) + cardCount) % cardCount) - halfN;
                    }
                    const centerDistPx = diff * stride;
                    const viewportExtentPx = preset === "cube" ? cardW : stageW;
                    const pose = evaluateSpatialPose(preset, {
                        index: i,
                        centerDistPx,
                        viewportExtentPx,
                        itemExtentPx: cardW,
                        vertical: false,
                        rtl: false,
                        reducedMotion: reduced,
                        density: 1,
                    });

                    const isActive = i === activeIndex;
                    if (isActive) activePose = pose;
                    card.dataset.active = String(isActive);
                    card.dataset.deckDepth = "";
                    card.removeAttribute("tabindex");
                    card.removeAttribute("aria-label");

                    const stamp = stampById.get(id);
                    if (stamp) {
                        stamp.style.opacity = "0";
                        stamp.textContent = "";
                        stamp.dataset.stamp = "";
                    }

                    if (!pose.visible) {
                        card.style.visibility = "hidden";
                        card.style.opacity = "0";
                        card.style.pointerEvents = "none";
                        card.style.zIndex = "0";
                        continue;
                    }

                    const baseOffset = reduced ? diff * (cardW + 14) : centerDistPx;
                    const x = baseOffset + pose.tx;
                    const y = pose.ty;

                    card.style.visibility = "visible";
                    card.style.pointerEvents = "auto";
                    card.style.opacity = pose.alpha.toFixed(3);
                    card.style.zIndex = String(Math.round(pose.zOrder * 100) + 10);
                    card.style.transformOrigin = `${(pose.originX * 100).toFixed(1)}% ${(pose.originY * 100).toFixed(1)}%`;
                    card.style.transform = `translate3d(${x.toFixed(2)}px, ${y.toFixed(2)}px, 0px) rotateX(${pose.rx.toFixed(2)}deg) rotateY(${pose.ry.toFixed(2)}deg) rotateZ(${pose.rz.toFixed(2)}deg) scale3d(${pose.sx.toFixed(4)}, ${pose.sy.toFixed(4)}, 1)`;
                    card.style.setProperty("--card-dim", pose.dimAlpha.toFixed(3));
                    card.style.setProperty("--card-spec", pose.specular.toFixed(3));
                }

                const normalizedScrub =
                    preset === "cylinder"
                        ? floorMod(pos, cardCount) * (500 / (cardCount - 1))
                        : clamp(pos, 0, cardCount - 1) * (500 / (cardCount - 1));
                if (scrubInput && document.activeElement !== scrubInput) {
                    scrubInput.value = String(Math.round(clamp(normalizedScrub, 0, 500)));
                }
                const displayPos =
                    preset === "cylinder" ? floorMod(pos, cardCount) : clamp(pos, 0, cardCount - 1);
                if (scrubOut) {
                    scrubOut.textContent = `Card ${activeIndex + 1} / ${cardCount} (${displayPos.toFixed(2)})`;
                }

                const activePrint = PRINTS[activeIndex] || PRINTS[0];
                if (metricPreset) metricPreset.textContent = `Preset: ${meta.label}`;
                if (metricPose && activePose) {
                    metricPose.textContent = reduced
                        ? `Focus: ${activePrint.title} · Reduced motion (flat)`
                        : `Focus: ${activePrint.title} · rotY ${Math.round(activePose.ry)}° · scale ${activePose.sx.toFixed(2)}`;
                }
                if (overlayEl) {
                    const shadeTag = !surface.scrim
                        ? "shading off"
                        : surface.unclipped
                          ? "unclipped bug"
                          : "SRC_ATOP clipped";
                    overlayEl.textContent = `${meta.label} · ${reduced ? "Reduced motion" : `perspective ${meta.perspectivePx}px`} · ${shadeTag}`;
                }
            }

            function renderDeck() {
                const reduced = reducedMotionCtrl.isReduced();
                stage.style.perspective = reduced ? "none" : "1200px";

                const visibleMap = new Map();
                deckState.cards.forEach((item, depth) => {
                    visibleMap.set(item.id, depth);
                });

                emptyBanner.hidden = deckState.cards.length > 0;

                for (let i = 0; i < cardCount; i++) {
                    const card = cards[i];
                    const id = card.dataset.cardId;
                    const stamp = stampById.get(id);
                    const depth = visibleMap.has(id) ? visibleMap.get(id) : -1;

                    if (depth < 0) {
                        card.style.visibility = "hidden";
                        card.style.opacity = "0";
                        card.style.pointerEvents = "none";
                        card.style.zIndex = "0";
                        card.dataset.active = "false";
                        card.dataset.deckDepth = "-1";
                        card.removeAttribute("tabindex");
                        card.removeAttribute("aria-label");
                        if (stamp) {
                            stamp.style.opacity = "0";
                            stamp.textContent = "";
                            stamp.dataset.stamp = "";
                        }
                        continue;
                    }

                    const evalCard = evaluateDeckCard(depth, i, {
                        dragX: deckSpringX.value,
                        dragY: deckSpringY.value,
                        cardW,
                        cardH,
                        visibleDepth: deckState.config.visibleDepth,
                        reducedMotion: reduced,
                    });

                    card.dataset.active = String(depth === 0);
                    card.dataset.deckDepth = String(depth);

                    if (!evalCard.visible) {
                        card.style.visibility = "hidden";
                        card.style.opacity = "0";
                        card.style.pointerEvents = "none";
                        card.style.zIndex = "0";
                        card.removeAttribute("tabindex");
                        card.removeAttribute("aria-label");
                        if (stamp) {
                            stamp.style.opacity = "0";
                            stamp.textContent = "";
                            stamp.dataset.stamp = "";
                        }
                        continue;
                    }

                    if (depth >= 1) {
                        const printTitle = deckState.cards[depth]?.title || PRINTS[i]?.title || id;
                        card.tabIndex = 0;
                        card.setAttribute("aria-label", `Bring ${printTitle} to front`);
                    } else {
                        card.removeAttribute("tabindex");
                        card.removeAttribute("aria-label");
                    }

                    card.style.visibility = "visible";
                    card.style.pointerEvents = "auto";
                    card.style.opacity = evalCard.alpha.toFixed(3);
                    card.style.zIndex = String(Math.round(evalCard.zOrder * 100) + 10);
                    card.style.transformOrigin = "50% 50%";
                    const deckY = evalCard.ty - 14;
                    card.style.transform = `translate3d(${evalCard.tx.toFixed(2)}px, ${deckY.toFixed(2)}px, 0px) rotateZ(${evalCard.rz.toFixed(2)}deg) scale3d(${evalCard.scale.toFixed(4)}, ${evalCard.scale.toFixed(4)}, 1)`;
                    card.style.setProperty("--card-dim", evalCard.dimAlpha.toFixed(3));
                    card.style.setProperty("--card-spec", "0");

                    if (stamp) {
                        const dir = evalCard.stamp.direction;
                        if (depth === 0 && dir && evalCard.stamp.alpha > 0.04) {
                            stamp.textContent =
                                dir === "LEFT" ? "NOPE" : dir === "RIGHT" ? "LIKE" : "SUPER";
                            stamp.dataset.stamp =
                                dir === "LEFT" ? "nope" : dir === "RIGHT" ? "like" : "super";
                            stamp.style.opacity = evalCard.stamp.alpha.toFixed(3);
                        } else {
                            stamp.style.opacity = "0";
                            stamp.textContent = "";
                            stamp.dataset.stamp = "";
                        }
                    }
                }

                syncDeckButtons();

                const topCard = deckState.cards[0];
                if (metricPreset) metricPreset.textContent = "Preset: Swipe Card Deck";
                if (metricPose) {
                    metricPose.textContent = topCard
                        ? `Top: ${topCard.title} · ${deckState.cards.length} left · ${deckState.dismissedCount} swiped`
                        : `Deck empty · ${deckState.dismissedCount} swiped · Undo or Reset`;
                }
                if (overlayEl) {
                    overlayEl.textContent = `Card Deck · ${deckState.cards.length} remaining · undo stack ${deckState.undoStack.length}`;
                }
            }

            function renderSpatial() {
                syncSurfaceDom();
                syncPinButtons();
                if (preset === "deck") {
                    renderDeck();
                } else {
                    renderSpatial3D();
                }
            }

            function finalizeDeckFlyout() {
                if (!deckFlyingOut) return;
                const dir = deckFlyingOut.direction;
                deckFlyingOut = null;
                const dismissed = deckState.cards[0];
                deckState = dismissTopCard(deckState, dir);
                deckSpringX.value = 0;
                deckSpringX.target = 0;
                deckSpringX.velocity = 0;
                deckSpringY.value = 0;
                deckSpringY.target = 0;
                deckSpringY.velocity = 0;
                renderDeck();
                if (dismissed && statusEl) {
                    const verb =
                        dir === "LEFT"
                            ? "Nope (left)"
                            : dir === "RIGHT"
                              ? "Like (right)"
                              : "Super (up)";
                    statusEl.textContent = `Swiped ${dismissed.title} · ${verb}. ${deckState.cards.length} remaining in deck.`;
                }
            }

            function triggerDeckDismiss(direction) {
                if (deckFlyingOut) {
                    finalizeDeckFlyout();
                }
                if (deckState.cards.length === 0) return;
                const reduced = reducedMotionCtrl.isReduced();
                deckFlyingOut = { direction };
                if (reduced) {
                    finalizeDeckFlyout();
                    return;
                }
                const targetX =
                    direction === "LEFT"
                        ? -(stageW * 0.65 + cardW)
                        : direction === "RIGHT"
                          ? stageW * 0.65 + cardW
                          : deckSpringX.value * 1.4;
                const targetY =
                    direction === "UP" ? -(stageH + cardH * 0.8) : deckSpringY.value * 1.1;
                deckSpringX.target = targetX;
                deckSpringY.target = targetY;
                deckSpringX.reducedMotion = false;
                deckSpringY.reducedMotion = false;
                scheduler.wake("deck-anim");
            }

            scheduler.register(
                "spatial-spring",
                (dtSec) => {
                    if (preset === "deck" || spatialDragging) return false;
                    spatialSpring.reducedMotion = reducedMotionCtrl.isReduced();
                    const moving = stepCriticallyDampedSpring(spatialSpring, dtSec, 220);
                    renderSpatial3D();
                    return moving;
                },
                { start: false },
            );

            scheduler.register(
                "deck-anim",
                (dtSec) => {
                    if (preset !== "deck" || deckDragging) return false;
                    const reduced = reducedMotionCtrl.isReduced();
                    deckSpringX.reducedMotion = reduced;
                    deckSpringY.reducedMotion = reduced;
                    const stiffness = deckFlyingOut ? 170 : 260;
                    const moveX = stepCriticallyDampedSpring(deckSpringX, dtSec, stiffness);
                    const moveY = stepCriticallyDampedSpring(deckSpringY, dtSec, stiffness);
                    if (deckFlyingOut) {
                        const clearedX = Math.abs(deckSpringX.value) >= stageW * 0.45 + cardW * 0.4;
                        const clearedY = -deckSpringY.value >= stageH * 0.55 + cardH * 0.3;
                        if ((!moveX && !moveY) || clearedX || clearedY) {
                            finalizeDeckFlyout();
                            return false;
                        }
                    }
                    renderDeck();
                    return moveX || moveY;
                },
                { start: false },
            );

            function setPreset(nextPreset) {
                if (!SPATIAL_PRESETS.includes(nextPreset)) return;
                if (deckFlyingOut) finalizeDeckFlyout();
                preset = nextPreset;
                stage.dataset.preset = preset;
                for (const btn of presetBtns) {
                    btn.setAttribute("aria-pressed", String(btn.dataset.spatialPreset === preset));
                }
                const isDeck = preset === "deck";
                if (scrubWrap) scrubWrap.hidden = isDeck;
                if (deckControls) deckControls.hidden = !isDeck;
                if (!isDeck && preset !== "cylinder") {
                    const snappedPos = clamp(
                        floorMod(Math.round(spatialSpring.value / SPATIAL_SCALE), cardCount),
                        0,
                        cardCount - 1,
                    );
                    spatialSpring.value = snappedPos * SPATIAL_SCALE;
                    spatialSpring.target = spatialSpring.value;
                    spatialSpring.velocity = 0;
                }
                renderSpatial();
                if (statusEl) {
                    const meta = SPATIAL_PRESET_META[preset];
                    statusEl.textContent = isDeck
                        ? "Swipe Card Deck active: drag top card left/right/up, tap peeking cards to bring forward, or press ★ Pin."
                        : `${meta.label} active: ${meta.summary}`;
                }
            }

            for (const btn of presetBtns) {
                btn.addEventListener("click", () => setPreset(btn.dataset.spatialPreset));
            }

            for (const btn of toggleBtns) {
                btn.addEventListener("click", () => {
                    const key = btn.dataset.spatialToggle;
                    if (!(key in surface)) return;
                    surface[key] = !surface[key];
                    renderSpatial();
                    if (statusEl) {
                        statusEl.textContent = `${btn.textContent.trim()}: ${surface[key] ? "on" : "off"}.`;
                    }
                });
            }

            // In-card ★ Pin buttons (work in BOTH 3D modes and Card Deck without starting drag!)
            for (const [id, pinBtn] of pinBtnById.entries()) {
                pinBtn.addEventListener("pointerdown", (event) => {
                    event.stopPropagation();
                });
                pinBtn.addEventListener("click", (event) => {
                    event.stopPropagation();
                    deckState = togglePinCard(deckState, id);
                    syncPinButtons();
                    const print = PRINTS.find((p) => p.id === id);
                    const pinnedNow = deckState.pinnedIds.has(id);
                    if (statusEl && print) {
                        statusEl.textContent = `${pinnedNow ? "Pinned" : "Unpinned"} ${print.title} (${deckState.pinnedIds.size} pinned).`;
                    }
                });
            }

            // Range scrub slider (3D modes)
            if (scrubInput) {
                scrubInput.addEventListener("input", () => {
                    if (preset === "deck") return;
                    const targetIdx = (Number(scrubInput.value) / 500) * (cardCount - 1);
                    spatialSpring.value = targetIdx * SPATIAL_SCALE;
                    spatialSpring.target = spatialSpring.value;
                    spatialSpring.velocity = 0;
                    renderSpatial3D();
                });
            }

            // Deck action buttons
            if (deckNopeBtn) {
                deckNopeBtn.addEventListener("click", () => triggerDeckDismiss("LEFT"));
            }
            if (deckLikeBtn) {
                deckLikeBtn.addEventListener("click", () => triggerDeckDismiss("RIGHT"));
            }
            if (deckUndoBtn) {
                deckUndoBtn.addEventListener("click", () => {
                    if (deckFlyingOut) finalizeDeckFlyout();
                    if (deckState.undoStack.length === 0) return;
                    deckState = undoDismiss(deckState);
                    const restored = deckState.lastAction;
                    if (reducedMotionCtrl.isReduced()) {
                        deckSpringX.value = 0;
                        deckSpringY.value = 0;
                    } else {
                        const prevDir = restored?.previousDirection;
                        deckSpringX.value =
                            prevDir === "LEFT" ? -170 : prevDir === "RIGHT" ? 170 : 0;
                        deckSpringY.value = prevDir === "UP" ? -140 : 0;
                        deckSpringX.target = 0;
                        deckSpringY.target = 0;
                        deckSpringX.velocity = 0;
                        deckSpringY.velocity = 0;
                        scheduler.wake("deck-anim");
                    }
                    renderDeck();
                    if (statusEl && restored?.card) {
                        statusEl.textContent = `Restored ${restored.card.title} to top of deck.`;
                    }
                });
            }
            if (deckResetBtn) {
                deckResetBtn.addEventListener("click", () => {
                    deckFlyingOut = null;
                    deckState = resetDeck(deckState, PRINTS);
                    deckSpringX.value = 0;
                    deckSpringX.target = 0;
                    deckSpringX.velocity = 0;
                    deckSpringY.value = 0;
                    deckSpringY.target = 0;
                    deckSpringY.velocity = 0;
                    renderSpatial();
                    if (statusEl) {
                        statusEl.textContent = "Deck reset to all 6 coastal prints.";
                    }
                });
            }

            function promotePeekCard(cardId, { restoreFocus = false } = {}) {
                const focused = deckState.cards.find((c) => c.id === cardId);
                if (!focused) return;
                deckState = bringCardToFront(deckState, cardId);
                deckSpringX.value = 0;
                deckSpringX.target = 0;
                deckSpringX.velocity = 0;
                deckSpringY.value = 0;
                deckSpringY.target = 0;
                deckSpringY.velocity = 0;
                renderDeck();
                if (restoreFocus) {
                    stage.focus({ preventScroll: true });
                }
                const msg = `Focused ${focused.title} to top of deck`;
                if (statusEl) statusEl.textContent = msg;
                announce(msg);
            }

            // Pointer interactions on stage (3D drag + Deck 2D swipe + peeking card tap-to-focus)
            let spatialPtr = null;
            let deckPtr = null;

            stage.addEventListener("pointerdown", (event) => {
                if (!event.isPrimary || event.button !== 0) return;
                if (event.target.closest("[data-spatial-pin]")) return;

                if (preset === "deck") {
                    if (deckFlyingOut) finalizeDeckFlyout();
                    const hitCard = event.target.closest("[data-spatial-card]");
                    const hitDepth = hitCard ? Number(hitCard.dataset.deckDepth) : -1;
                    if (hitCard && hitDepth >= 1) {
                        try {
                            stage.setPointerCapture(event.pointerId);
                        } catch {}
                        deckPtr = {
                            id: event.pointerId,
                            mode: "peek",
                            cardId: hitCard.dataset.cardId,
                            startX: event.clientX,
                            startY: event.clientY,
                        };
                        return;
                    }
                    if (deckState.cards.length === 0) return;
                    deckDragging = true;
                    stage.classList.add("is-dragging");
                    stage.setPointerCapture(event.pointerId);
                    deckPtr = {
                        id: event.pointerId,
                        mode: "swipe",
                        startX: event.clientX,
                        startY: event.clientY,
                        lastX: event.clientX,
                        lastY: event.clientY,
                        lastTime: performance.now(),
                        vx: 0,
                        vy: 0,
                    };
                    return;
                }

                // 3D mode horizontal drag
                spatialDragging = true;
                stage.classList.add("is-dragging");
                stage.setPointerCapture(event.pointerId);
                spatialPtr = {
                    id: event.pointerId,
                    startX: event.clientX,
                    startPos: spatialSpring.value / SPATIAL_SCALE,
                    lastX: event.clientX,
                    lastTime: performance.now(),
                    vx: 0,
                };
            });

            stage.addEventListener("pointermove", (event) => {
                if (deckPtr?.id === event.pointerId && deckPtr.mode === "swipe") {
                    const now = performance.now();
                    const dt = Math.max(1, now - deckPtr.lastTime) / 1000;
                    deckPtr.vx = (event.clientX - deckPtr.lastX) / dt;
                    deckPtr.vy = (event.clientY - deckPtr.lastY) / dt;
                    deckPtr.lastX = event.clientX;
                    deckPtr.lastY = event.clientY;
                    deckPtr.lastTime = now;
                    deckSpringX.value = event.clientX - deckPtr.startX;
                    deckSpringY.value = event.clientY - deckPtr.startY;
                    renderDeck();
                    return;
                }

                if (spatialPtr?.id === event.pointerId) {
                    const now = performance.now();
                    const dt = Math.max(1, now - spatialPtr.lastTime) / 1000;
                    spatialPtr.vx = (event.clientX - spatialPtr.lastX) / dt;
                    spatialPtr.lastX = event.clientX;
                    spatialPtr.lastTime = now;
                    const stride = Math.max(120, presetStride(preset));
                    const deltaCards = -(event.clientX - spatialPtr.startX) / stride;
                    const rawPos = spatialPtr.startPos + deltaCards;
                    const nextPos =
                        preset === "cylinder" ? rawPos : clamp(rawPos, -0.35, cardCount - 0.65);
                    spatialSpring.value = nextPos * SPATIAL_SCALE;
                    spatialSpring.target = spatialSpring.value;
                    renderSpatial3D();
                }
            });

            function endStagePointer(event, cancelled = false) {
                if (stage.hasPointerCapture?.(event.pointerId)) {
                    try {
                        stage.releasePointerCapture(event.pointerId);
                    } catch {}
                }
                if (deckPtr?.id === event.pointerId) {
                    const ptr = deckPtr;
                    deckPtr = null;
                    if (ptr.mode === "peek") {
                        const dist = Math.hypot(
                            event.clientX - ptr.startX,
                            event.clientY - ptr.startY,
                        );
                        if (!cancelled && dist < 10) {
                            promotePeekCard(ptr.cardId);
                        }
                        return;
                    }

                    deckDragging = false;
                    stage.classList.remove("is-dragging");
                    if (cancelled) {
                        deckSpringX.target = 0;
                        deckSpringY.target = 0;
                        scheduler.wake("deck-anim");
                        return;
                    }
                    const commitDir = shouldCommitDismiss(
                        deckSpringX.value,
                        deckSpringY.value,
                        ptr.vx,
                        ptr.vy,
                        cardW,
                        cardH,
                    );
                    if (commitDir) {
                        deckSpringX.velocity = ptr.vx * 0.4;
                        deckSpringY.velocity = ptr.vy * 0.4;
                        triggerDeckDismiss(commitDir);
                    } else {
                        deckSpringX.target = 0;
                        deckSpringY.target = 0;
                        deckSpringX.velocity = ptr.vx * 0.2;
                        deckSpringY.velocity = ptr.vy * 0.2;
                        scheduler.wake("deck-anim");
                    }
                    return;
                }

                if (spatialPtr?.id === event.pointerId) {
                    const ptr = spatialPtr;
                    spatialPtr = null;
                    spatialDragging = false;
                    stage.classList.remove("is-dragging");
                    const stride = Math.max(120, presetStride(preset));
                    const velCards = -ptr.vx / stride;
                    const currentPos = spatialSpring.value / SPATIAL_SCALE;
                    const projected = currentPos + (cancelled ? 0 : velCards * 0.16);
                    const snapped =
                        preset === "cylinder"
                            ? Math.round(projected)
                            : clamp(Math.round(projected), 0, cardCount - 1);
                    spatialSpring.target = snapped * SPATIAL_SCALE;
                    spatialSpring.velocity = cancelled ? 0 : velCards * 0.35 * SPATIAL_SCALE;
                    scheduler.wake("spatial-spring");
                }
            }

            stage.addEventListener("pointerup", (event) => endStagePointer(event, false));
            stage.addEventListener("pointercancel", (event) => endStagePointer(event, true));

            // Support keyboard activation (Enter / Space) on peeking cards in deck mode
            for (const card of cards) {
                card.addEventListener("keydown", (event) => {
                    if (preset !== "deck") return;
                    if (event.target !== card) return;
                    if (event.key !== "Enter" && event.key !== " ") return;
                    if (Number(card.dataset.deckDepth) < 1) return;
                    event.preventDefault();
                    event.stopPropagation();
                    promotePeekCard(card.dataset.cardId, { restoreFocus: true });
                });
                card.addEventListener("click", (event) => {
                    if (preset !== "deck") return;
                    if (event.target.closest("[data-spatial-pin]")) return;
                    if (Number(card.dataset.deckDepth) >= 1 && event.detail === 0) {
                        promotePeekCard(card.dataset.cardId, { restoreFocus: true });
                    }
                });
            }

            // Horizontal wheel scrubbing in 3D modes
            let spatialWheelTimer = null;
            stage.addEventListener(
                "wheel",
                (event) => {
                    if (preset === "deck") return;
                    const dominantDelta =
                        Math.abs(event.deltaX) >= Math.abs(event.deltaY)
                            ? event.deltaX
                            : event.shiftKey
                              ? event.deltaY
                              : 0;
                    if (dominantDelta === 0) return;
                    event.preventDefault();
                    const stride = Math.max(120, presetStride(preset));
                    const next = spatialSpring.value / SPATIAL_SCALE + dominantDelta / stride;
                    const clamped = preset === "cylinder" ? next : clamp(next, 0, cardCount - 1);
                    spatialSpring.value = clamped * SPATIAL_SCALE;
                    spatialSpring.target = spatialSpring.value;
                    spatialSpring.velocity = 0;
                    renderSpatial3D();
                    clearTimeout(spatialWheelTimer);
                    spatialWheelTimer = setTimeout(() => {
                        const pos = spatialSpring.value / SPATIAL_SCALE;
                        const snapped =
                            preset === "cylinder"
                                ? Math.round(pos)
                                : clamp(Math.round(pos), 0, cardCount - 1);
                        spatialSpring.target = snapped * SPATIAL_SCALE;
                        scheduler.wake("spatial-spring");
                    }, 120);
                },
                { passive: false },
            );

            // Keyboard navigation on stage
            stage.addEventListener("keydown", (event) => {
                if (event.altKey || event.ctrlKey || event.metaKey) return;
                if (preset === "deck") {
                    if (event.key === "ArrowLeft") {
                        event.preventDefault();
                        triggerDeckDismiss("LEFT");
                    } else if (event.key === "ArrowRight") {
                        event.preventDefault();
                        triggerDeckDismiss("RIGHT");
                    } else if (event.key === "ArrowUp") {
                        event.preventDefault();
                        triggerDeckDismiss("UP");
                    } else if (event.key === "Backspace" || event.key.toLowerCase() === "z") {
                        if (deckUndoBtn && !deckUndoBtn.disabled) {
                            event.preventDefault();
                            deckUndoBtn.click();
                        }
                    }
                    return;
                }

                if (event.key === "ArrowRight") {
                    event.preventDefault();
                    const cur = Math.round(spatialSpring.target / SPATIAL_SCALE);
                    const next = preset === "cylinder" ? cur + 1 : clamp(cur + 1, 0, cardCount - 1);
                    spatialSpring.target = next * SPATIAL_SCALE;
                    scheduler.wake("spatial-spring");
                } else if (event.key === "ArrowLeft") {
                    event.preventDefault();
                    const cur = Math.round(spatialSpring.target / SPATIAL_SCALE);
                    const next = preset === "cylinder" ? cur - 1 : clamp(cur - 1, 0, cardCount - 1);
                    spatialSpring.target = next * SPATIAL_SCALE;
                    scheduler.wake("spatial-spring");
                } else if (event.key === "Home") {
                    event.preventDefault();
                    spatialSpring.target = 0;
                    scheduler.wake("spatial-spring");
                } else if (event.key === "End") {
                    event.preventDefault();
                    spatialSpring.target = (cardCount - 1) * SPATIAL_SCALE;
                    scheduler.wake("spatial-spring");
                }
            });

            reducedMotionCallbacks.push((reduced) => {
                spatialSpring.reducedMotion = reduced;
                deckSpringX.reducedMotion = reduced;
                deckSpringY.reducedMotion = reduced;
                if (reduced) {
                    if (deckFlyingOut) {
                        finalizeDeckFlyout();
                    }
                    spatialSpring.value = spatialSpring.target;
                    spatialSpring.velocity = 0;
                    deckSpringX.value = 0;
                    deckSpringX.target = 0;
                    deckSpringY.value = 0;
                    deckSpringY.target = 0;
                }
                renderSpatial();
            });

            renderSpatial();
        }
    }

    // -----------------------------------------------------------------------
    // Section 2: Material 3 Carousel Lab (#lab-m3-carousel)
    // -----------------------------------------------------------------------
    const carouselSection = document.querySelector("#lab-m3-carousel");
    if (carouselSection) {
        const stage = carouselSection.querySelector("[data-carousel-stage]");
        const indicatorCanvas = carouselSection.querySelector("[data-carousel-indicator]");
        const indicatorBar = indicatorCanvas?.parentElement || null;
        const presetBtns = [...carouselSection.querySelectorAll("[data-carousel-preset]")];
        const toggleBtns = [...carouselSection.querySelectorAll("[data-carousel-toggle]")];
        const indicatorBtns = [...carouselSection.querySelectorAll("[data-indicator-style]")];
        const parallaxInput = carouselSection.querySelector("#carousel-parallax");
        const parallaxOut = carouselSection.querySelector("#carousel-parallax-out");
        const scrubInput = carouselSection.querySelector("#carousel-scrub");
        const scrubOut = carouselSection.querySelector("#carousel-scrub-out");
        const overlayEl = carouselSection.querySelector("[data-carousel-overlay]");
        const statusEl = carouselSection.querySelector("[data-carousel-status]");
        const metricPreset = carouselSection.querySelector('[data-carousel-metric="preset"]');
        const metricActive = carouselSection.querySelector('[data-carousel-metric="active"]');
        const metricMask = carouselSection.querySelector('[data-carousel-metric="mask"]');
        const metricAutoPlay = carouselSection.querySelector('[data-carousel-metric="autoplay"]');

        if (stage && indicatorCanvas) {
            stage.dataset.hydrated = "true";

            const cardPool = [...stage.querySelectorAll("[data-carousel-card]")].map((el) => ({
                el,
                img: el.querySelector("img"),
                caption: el.querySelector(".m3-carousel-caption"),
                titleEl: el.querySelector(".m3-carousel-caption strong"),
                subEl: el.querySelector(".m3-carousel-caption span"),
                printKey: el.dataset.cardId || "",
                adapterIndex: -1,
            }));

            const landscapeArtCache = PRINTS.map((p) => artwork(p.print, "landscape"));

            function createPoolCard(print) {
                const figure = document.createElement("figure");
                figure.className = "m3-carousel-card";
                figure.dataset.carouselCard = "";

                const img = document.createElement("img");
                img.loading = "lazy";
                Object.assign(img, artwork(print.print, "landscape"));
                img.alt = print.title;

                const caption = document.createElement("figcaption");
                caption.className = "m3-carousel-caption";
                const titleEl = document.createElement("strong");
                titleEl.textContent = print.title;
                const subEl = document.createElement("span");
                subEl.textContent = print.subtitle;
                caption.append(titleEl, subEl);
                figure.append(img, caption);
                stage.append(figure);
                return {
                    el: figure,
                    img,
                    caption,
                    titleEl,
                    subEl,
                    printKey: print.print,
                    adapterIndex: -1,
                };
            }

            let preset = "hero";
            let vertical = false;
            let circular = false;
            let autoPlayEnabled = false;
            let tapFocus = true;
            let hundredItems = false;
            let indicatorStyle = "pill";
            let parallaxFactor = 0.5;

            let stageW = stage.clientWidth || 640;
            let stageH = stage.clientHeight || 248;
            let indicatorAvailW = indicatorBar?.clientWidth || 320;
            let dragging = false;
            let focusInside = false;

            const scrollSpring = {
                value: 0,
                target: 0,
                velocity: 0,
                reducedMotion: reducedMotionCtrl.isReduced(),
            };
            const autoPlay = createAutoPlayState({
                intervalMs: 3200,
                resumeDelayMs: 1500,
                loopMode: "wrap",
                initialPage: 0,
            });

            // Cache resolved indicator theme colors (no getComputedStyle inside rAF!)
            let activeRgb = [145, 212, 189];
            let inactiveRgb = [183, 210, 204];
            function refreshThemeColors() {
                const cs = getComputedStyle(root);
                activeRgb = parseColorRgb(cs.getPropertyValue("--overlay-accent"), [145, 212, 189]);
                inactiveRgb = parseColorRgb(cs.getPropertyValue("--stage-muted"), [183, 210, 204]);
            }
            refreshThemeColors();
            const themeObserver = new MutationObserver(() => {
                refreshThemeColors();
                drawIndicator();
            });
            themeObserver.observe(document.documentElement, {
                attributes: true,
                attributeFilter: ["class"],
            });

            function currentItemCount() {
                return hundredItems ? 100 : PRINTS.length;
            }

            function itemDataAt(adapterIndex) {
                const base = PRINTS[floorMod(adapterIndex, PRINTS.length)];
                if (!hundredItems) {
                    return {
                        base,
                        artIndex: floorMod(adapterIndex, PRINTS.length),
                        title: base.title,
                        subtitle: base.subtitle,
                    };
                }
                return {
                    base,
                    artIndex: floorMod(adapterIndex, PRINTS.length),
                    title: `${base.title} #${adapterIndex + 1}`,
                    subtitle: `Plate ${adapterIndex + 1} · ${base.subtitle}`,
                };
            }

            function buildGeometry() {
                const extent = vertical ? stageH : stageW;
                const spacingPx = 10;
                const previewPx = Math.round(clamp(extent * 0.14, 40, 68));
                const preferredCardPx = vertical
                    ? Math.round(clamp(stageH * 0.62, 140, 210))
                    : Math.round(clamp(stageW * 0.34, 160, 240));
                return createCarouselGeometry({
                    preset,
                    viewportExtentPx: extent,
                    preferredCardPx,
                    previewPx,
                    spacingPx,
                    itemCount: currentItemCount(),
                    circular,
                });
            }

            let geom = buildGeometry();

            function rebuildGeometry({ keepIndex = null } = {}) {
                const prevFocus =
                    keepIndex !== null
                        ? keepIndex
                        : Math.max(0, geom.focalPosition(scrollSpring.value));
                geom = buildGeometry();
                const anchored = geom.focalScroll(clamp(prevFocus, 0, currentItemCount() - 1));
                scrollSpring.value = anchored;
                scrollSpring.target = anchored;
                scrollSpring.velocity = 0;
                autoPlay.currentPage = clamp(prevFocus, 0, currentItemCount() - 1);
                autoPlay.elapsedMs = 0;
                autoPlay.progressFraction = 0;
                renderCarousel();
            }

            let lastIndicatorDrawnCount = 0;

            function drawIndicator() {
                const ctx = indicatorCanvas.getContext("2d");
                if (!ctx) return;

                const ind = geom.indicatorState(scrollSpring.value);
                const maxBarW = Math.max(160, Math.min(indicatorAvailW, 420));
                const segWidth = indicatorStyle === "segmented" ? Math.min(maxBarW, 340) : 0;
                const model = computeIndicatorDrawModel({
                    style: indicatorStyle,
                    pageCount: ind.pageCount,
                    currentPage: ind.currentPage,
                    pageOffsetFraction: ind.pageOffsetFraction,
                    segmentProgress: autoPlayEnabled ? autoPlay.progressFraction : 0,
                    circular: geom.circular,
                    maxVisibleDots: 7,
                    dotDiameterPx: 8,
                    dotSpacingPx: 8,
                    pillWidthMultiplier: 2.6,
                    totalWidthPx: segWidth,
                });
                lastIndicatorDrawnCount = model.drawnCount;

                const cssH = 28;
                const cssW = Math.max(
                    160,
                    Math.min(maxBarW, Math.ceil(Math.max(model.totalWidthPx + 16, 200))),
                );
                const dpr = Math.min(3, window.devicePixelRatio || 1);
                const targetW = Math.round(cssW * dpr);
                const targetH = Math.round(cssH * dpr);
                if (indicatorCanvas.width !== targetW || indicatorCanvas.height !== targetH) {
                    indicatorCanvas.width = targetW;
                    indicatorCanvas.height = targetH;
                    indicatorCanvas.style.width = `${cssW}px`;
                    indicatorCanvas.style.height = `${cssH}px`;
                }

                ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
                ctx.clearRect(0, 0, cssW, cssH);

                if (model.pageCount === 0) return;

                const availDrawW = Math.max(24, cssW - 16);
                const scaleX =
                    model.totalWidthPx > availDrawW ? availDrawW / model.totalWidthPx : 1;
                const offsetX = (cssW - model.totalWidthPx * scaleX) * 0.5;
                const cy = cssH * 0.5;
                const r = 4 * Math.min(1, Math.max(0.55, scaleX));
                const inactiveFill = mixRgb(inactiveRgb, inactiveRgb, 0, 0.36);
                const activeFill = mixRgb(activeRgb, activeRgb, 1, 1);

                ctx.save();
                ctx.translate(offsetX, 0);

                if (model.style === "worm") {
                    ctx.fillStyle = inactiveFill;
                    for (const d of model.dots) {
                        ctx.beginPath();
                        ctx.arc(
                            d.cx * scaleX,
                            cy,
                            Math.max(1.5, d.radius * scaleX),
                            0,
                            Math.PI * 2,
                        );
                        ctx.fill();
                    }
                    ctx.fillStyle = activeFill;
                    if (model.worm?.splitWrap) {
                        for (const c of model.worm.circles) {
                            ctx.beginPath();
                            ctx.arc(
                                c.cx * scaleX,
                                cy,
                                Math.max(1, c.radius * scaleX),
                                0,
                                Math.PI * 2,
                            );
                            ctx.fill();
                        }
                    } else if (model.worm) {
                        const x = model.worm.startPx * scaleX;
                        const w = Math.max(r * 2, model.worm.widthPx * scaleX);
                        drawRoundedRect(ctx, x, cy - r, w, r * 2, r);
                    }
                } else if (model.style === "pill") {
                    for (const p of model.pills) {
                        ctx.fillStyle = mixRgb(
                            inactiveRgb,
                            activeRgb,
                            p.colorMix,
                            0.36 + 0.64 * p.colorMix,
                        );
                        drawRoundedRect(
                            ctx,
                            p.x * scaleX,
                            cy - r,
                            Math.max(2, p.widthPx * scaleX),
                            r * 2,
                            r,
                        );
                    }
                } else if (model.style === "dots") {
                    for (const d of model.dots) {
                        ctx.fillStyle = mixRgb(
                            inactiveRgb,
                            activeRgb,
                            d.colorMix,
                            0.38 + 0.62 * d.colorMix,
                        );
                        ctx.beginPath();
                        ctx.arc(
                            d.cx * scaleX,
                            cy,
                            Math.max(1.2, d.radius * scaleX),
                            0,
                            Math.PI * 2,
                        );
                        ctx.fill();
                    }
                } else if (model.style === "segmented") {
                    const barH = 5;
                    for (const seg of model.segments) {
                        const sx = seg.x * scaleX;
                        const sw = Math.max(1.5, seg.widthPx * scaleX);
                        ctx.fillStyle = inactiveFill;
                        drawRoundedRect(ctx, sx, cy - barH * 0.5, sw, barH, barH * 0.5);
                        if (seg.fillWidthPx > 0.25) {
                            ctx.fillStyle = activeFill;
                            drawRoundedRect(
                                ctx,
                                sx,
                                cy - barH * 0.5,
                                Math.max(2, seg.fillWidthPx * scaleX),
                                barH,
                                barH * 0.5,
                            );
                        }
                    }
                }

                ctx.restore();

                indicatorCanvas.setAttribute(
                    "aria-label",
                    `Carousel page ${ind.currentPage + 1} of ${ind.pageCount}, ${INDICATOR_STYLE_META[indicatorStyle].label} style`,
                );
            }

            function renderCarousel() {
                const slots = geom.visibleSlots(scrollSpring.value, parallaxFactor);
                const count = currentItemCount();
                const focalIdx = Math.max(0, geom.focalPosition(scrollSpring.value));

                while (cardPool.length < slots.length) {
                    const nextPrint = PRINTS[cardPool.length % PRINTS.length];
                    cardPool.push(createPoolCard(nextPrint));
                }

                for (let i = 0; i < cardPool.length; i++) {
                    const entry = cardPool[i];
                    if (i >= slots.length) {
                        entry.el.style.display = "none";
                        continue;
                    }
                    const slot = slots[i];
                    const item = itemDataAt(slot.adapterIndex);

                    if (entry.printKey !== item.base.print) {
                        const art = landscapeArtCache[item.artIndex];
                        entry.img.width = art.width;
                        entry.img.height = art.height;
                        entry.img.sizes = art.sizes;
                        entry.img.srcset = art.srcset;
                        entry.img.src = art.src;
                        entry.printKey = item.base.print;
                    }
                    if (entry.adapterIndex !== slot.adapterIndex) {
                        entry.img.alt = item.title;
                        entry.titleEl.textContent = item.title;
                        entry.subEl.textContent = item.subtitle;
                        entry.adapterIndex = slot.adapterIndex;
                    }

                    const winExtent = Math.max(0, slot.endPx - slot.startPx);
                    const fullExtent = Math.max(1, slot.fullPx);

                    entry.el.style.display = "";
                    entry.el.dataset.active = String(slot.adapterIndex === focalIdx);
                    entry.el.dataset.cardIndex = String(slot.adapterIndex);
                    entry.el.dataset.slot = String(slot.slot);
                    entry.el.dataset.maskFraction = slot.maskFraction.toFixed(3);
                    entry.el.style.cursor = tapFocus && slot.maskFraction < 0.99 ? "pointer" : "";

                    if (vertical) {
                        entry.el.style.width = "100%";
                        entry.el.style.height = `${winExtent.toFixed(2)}px`;
                        entry.el.style.transform = `translate3d(0px, ${slot.startPx.toFixed(2)}px, 0px)`;
                        entry.img.style.width = "100%";
                        entry.img.style.height = `${fullExtent.toFixed(2)}px`;
                        entry.img.style.transform = `translate3d(0px, ${slot.innerOffsetPx.toFixed(2)}px, 0px)`;
                    } else {
                        entry.el.style.width = `${winExtent.toFixed(2)}px`;
                        entry.el.style.height = "100%";
                        entry.el.style.transform = `translate3d(${slot.startPx.toFixed(2)}px, 0px, 0px)`;
                        entry.img.style.width = `${fullExtent.toFixed(2)}px`;
                        entry.img.style.height = "100%";
                        entry.img.style.transform = `translate3d(${slot.innerOffsetPx.toFixed(2)}px, 0px, 0px)`;
                    }

                    const capAlpha =
                        slot.maskFraction < 0.42
                            ? 0
                            : clamp((slot.maskFraction - 0.38) / 0.35, 0, 1);
                    entry.caption.style.opacity = capAlpha.toFixed(3);
                }

                drawIndicator();

                // Update scrub slider & outputs
                const maxScrubPx = geom.circular
                    ? Math.max(1, (count - 1) * geom.stepPx)
                    : Math.max(1, geom.maxScroll);
                const normScroll = geom.circular
                    ? floorMod(scrollSpring.value, Math.max(1, geom.cycleLength))
                    : clamp(scrollSpring.value, 0, geom.maxScroll);
                const sliderVal = Math.round(clamp((normScroll / maxScrubPx) * 500, 0, 500));
                if (scrubInput && document.activeElement !== scrubInput) {
                    scrubInput.value = String(sliderVal);
                }
                const ind = geom.indicatorState(scrollSpring.value);
                const fractionalPos = ind.currentPage + ind.pageOffsetFraction;
                if (scrubOut) {
                    scrubOut.textContent = `Item ${focalIdx + 1} / ${count} (${fractionalPos.toFixed(2)})`;
                }

                const presetLabel = CAROUSEL_PRESET_META[preset].label;
                const axisLabel = vertical ? "Vertical" : "Horizontal";
                const indLabel = INDICATOR_STYLE_META[indicatorStyle].label;
                const activeItem = itemDataAt(focalIdx);
                if (metricPreset) {
                    metricPreset.textContent = `Preset: ${presetLabel} · ${axisLabel}${circular ? " · Circular" : ""}`;
                }
                if (metricActive) {
                    metricActive.textContent = `Active: ${focalIdx + 1} / ${count} · ${activeItem.title}`;
                }
                if (metricMask) {
                    const dotNote =
                        indicatorStyle === "dots" && hundredItems
                            ? ` (${lastIndicatorDrawnCount} drawn / 100)`
                            : "";
                    metricMask.textContent = `Mask parallax: ${parallaxFactor.toFixed(2)} · ${indLabel}${dotNote}`;
                }
                if (metricAutoPlay) {
                    let apText = "Off";
                    if (autoPlayEnabled) {
                        if (reducedMotionCtrl.isReduced()) apText = "Paused (Reduced motion)";
                        else if (document.hidden) apText = "Paused (Hidden tab)";
                        else if (dragging) apText = "Paused (Dragging)";
                        else if (focusInside) apText = "Paused (Focused)";
                        else apText = "Playing";
                    }
                    metricAutoPlay.textContent = `Auto-play: ${apText}`;
                }
                if (overlayEl) {
                    overlayEl.textContent = `${presetLabel} · ${axisLabel} · parallax ${parallaxFactor.toFixed(2)} · ${indLabel}`;
                }
            }

            function stepCarouselBy(delta) {
                const count = currentItemCount();
                if (count <= 1 || geom.stepPx <= 0) return;
                if (geom.circular) {
                    const currentSlot = Math.round(scrollSpring.target / geom.stepPx);
                    scrollSpring.target = (currentSlot + delta) * geom.stepPx;
                } else {
                    const curIdx = geom.focalPosition(scrollSpring.target);
                    const nextIdx = clamp(curIdx + delta, 0, geom.maxFocalIndex());
                    scrollSpring.target = geom.focalScroll(nextIdx);
                }
                autoPlay.currentPage = geom.focalPosition(scrollSpring.target);
                autoPlay.elapsedMs = 0;
                autoPlay.progressFraction = 0;
                scheduler.wake("carousel-spring");
            }

            scheduler.register(
                "carousel-spring",
                (dtSec) => {
                    if (dragging) return false;
                    scrollSpring.reducedMotion = reducedMotionCtrl.isReduced();
                    const moving = stepCriticallyDampedSpring(scrollSpring, dtSec, 220);
                    renderCarousel();
                    return moving;
                },
                { start: false },
            );

            function canRunAutoPlay() {
                return (
                    autoPlayEnabled &&
                    !reducedMotionCtrl.isReduced() &&
                    !document.hidden &&
                    !focusInside &&
                    !dragging &&
                    !autoPlay.stoppedAtEnd
                );
            }

            function wakeAutoPlayIfActive() {
                if (canRunAutoPlay()) {
                    scheduler.wake("carousel-autoplay");
                }
            }

            scheduler.register(
                "carousel-autoplay",
                (dtSec) => {
                    if (!canRunAutoPlay()) {
                        renderCarousel();
                        return false;
                    }
                    const prevProgress = autoPlay.progressFraction;
                    const step = stepAutoPlay(autoPlay, dtSec * 1000, {
                        paused: focusInside,
                        reducedMotion: reducedMotionCtrl.isReduced(),
                        pageCount: currentItemCount(),
                        touchPaused: dragging,
                    });
                    if (step.advanceTo !== null) {
                        if (geom.circular) {
                            const curSlot = Math.round(
                                scrollSpring.target / Math.max(1, geom.stepPx),
                            );
                            scrollSpring.target = (curSlot + 1) * geom.stepPx;
                        } else {
                            scrollSpring.target = geom.focalScroll(step.advanceTo);
                        }
                        scheduler.wake("carousel-spring");
                    }
                    if (
                        step.advanceTo !== null ||
                        (indicatorStyle === "segmented" && step.progressFraction !== prevProgress)
                    ) {
                        drawIndicator();
                    }
                    return canRunAutoPlay();
                },
                { start: false },
            );

            const stageRo = new ResizeObserver(() => {
                stageW = stage.clientWidth || stageW;
                stageH = stage.clientHeight || stageH;
                if (indicatorBar) indicatorAvailW = indicatorBar.clientWidth || indicatorAvailW;
                rebuildGeometry();
            });
            stageRo.observe(stage);

            for (const btn of presetBtns) {
                btn.addEventListener("click", () => {
                    preset = btn.dataset.carouselPreset;
                    stage.dataset.preset = preset;
                    for (const b of presetBtns) {
                        b.setAttribute("aria-pressed", String(b.dataset.carouselPreset === preset));
                    }
                    rebuildGeometry();
                    if (statusEl) {
                        const meta = CAROUSEL_PRESET_META[preset];
                        statusEl.textContent = `${meta.label}: ${meta.summary}`;
                    }
                });
            }

            for (const btn of toggleBtns) {
                btn.addEventListener("click", () => {
                    const key = btn.dataset.carouselToggle;
                    let pressed = false;
                    if (key === "vertical") {
                        vertical = !vertical;
                        pressed = vertical;
                        stage.dataset.axis = vertical ? "vertical" : "horizontal";
                        stageW = stage.clientWidth || stageW;
                        stageH = stage.clientHeight || stageH;
                        rebuildGeometry();
                    } else if (key === "circular") {
                        circular = !circular;
                        pressed = circular;
                        rebuildGeometry();
                    } else if (key === "autoplay") {
                        autoPlayEnabled = !autoPlayEnabled;
                        pressed = autoPlayEnabled;
                        autoPlay.currentPage = Math.max(0, geom.focalPosition(scrollSpring.value));
                        autoPlay.elapsedMs = 0;
                        autoPlay.progressFraction = 0;
                        autoPlay.resumeRemainingMs = 0;
                        autoPlay.stoppedAtEnd = false;
                        wakeAutoPlayIfActive();
                        renderCarousel();
                    } else if (key === "tapFocus") {
                        tapFocus = !tapFocus;
                        pressed = tapFocus;
                        renderCarousel();
                    } else if (key === "hundredItems") {
                        hundredItems = !hundredItems;
                        pressed = hundredItems;
                        let switchedToDots = false;
                        if (
                            hundredItems &&
                            (indicatorStyle === "pill" || indicatorStyle === "worm")
                        ) {
                            indicatorStyle = "dots";
                            switchedToDots = true;
                            for (const b of indicatorBtns) {
                                b.setAttribute(
                                    "aria-pressed",
                                    String(b.dataset.indicatorStyle === indicatorStyle),
                                );
                            }
                        }
                        rebuildGeometry({ keepIndex: 0 });
                        btn.setAttribute("aria-pressed", String(pressed));
                        if (statusEl) {
                            statusEl.textContent = switchedToDots
                                ? "100 items enabled — switched indicator to Scrolling Dots (O(1) 7-dot window) for legibility."
                                : `${btn.textContent.trim()}: ${pressed ? "enabled" : "disabled"}.`;
                        }
                        return;
                    }
                    btn.setAttribute("aria-pressed", String(pressed));
                    if (statusEl) {
                        statusEl.textContent = `${btn.textContent.trim()}: ${pressed ? "enabled" : "disabled"}.`;
                    }
                });
            }

            for (const btn of indicatorBtns) {
                btn.addEventListener("click", () => {
                    indicatorStyle = btn.dataset.indicatorStyle;
                    for (const b of indicatorBtns) {
                        b.setAttribute(
                            "aria-pressed",
                            String(b.dataset.indicatorStyle === indicatorStyle),
                        );
                    }
                    renderCarousel();
                    if (statusEl) {
                        const label = INDICATOR_STYLE_META[indicatorStyle].label;
                        const hint =
                            hundredItems && (indicatorStyle === "pill" || indicatorStyle === "worm")
                                ? " (Tip: Scrolling Dots keeps 100 items legible with an O(1) 7-dot window.)"
                                : "";
                        statusEl.textContent = `Indicator style: ${label}.${hint}`;
                    }
                });
            }

            if (parallaxInput) {
                parallaxInput.addEventListener("input", () => {
                    parallaxFactor = clamp(Number(parallaxInput.value) / 100, 0, 1);
                    if (parallaxOut) {
                        const hint =
                            parallaxFactor <= 0.05
                                ? "leading edge"
                                : parallaxFactor >= 0.95
                                  ? "trailing edge"
                                  : Math.abs(parallaxFactor - 0.5) < 0.05
                                    ? "centered crop"
                                    : "masked shift";
                        parallaxOut.textContent = `${parallaxFactor.toFixed(2)} (${hint})`;
                    }
                    renderCarousel();
                });
            }

            if (scrubInput) {
                scrubInput.addEventListener("input", () => {
                    const count = currentItemCount();
                    const maxScrubPx = geom.circular
                        ? Math.max(1, (count - 1) * geom.stepPx)
                        : Math.max(1, geom.maxScroll);
                    const nextScroll = (Number(scrubInput.value) / 500) * maxScrubPx;
                    scrollSpring.value = geom.clampScroll(nextScroll);
                    scrollSpring.target = scrollSpring.value;
                    scrollSpring.velocity = 0;
                    autoPlay.currentPage = Math.max(0, geom.focalPosition(scrollSpring.value));
                    autoPlay.elapsedMs = 0;
                    autoPlay.progressFraction = 0;
                    renderCarousel();
                });
            }

            // Pointer drag & tap-to-focus on carousel stage
            let drag = null;
            stage.addEventListener("pointerdown", (event) => {
                if (!event.isPrimary || event.button !== 0) return;
                const pos = vertical ? event.clientY : event.clientX;
                const hitCard = event.target.closest("[data-carousel-card]");
                dragging = true;
                autoPlay.elapsedMs = 0;
                autoPlay.progressFraction = 0;
                autoPlay.resumeRemainingMs = autoPlay.resumeDelayMs;
                drag = {
                    id: event.pointerId,
                    startPos: pos,
                    startScroll: scrollSpring.value,
                    lastPos: pos,
                    lastTime: performance.now(),
                    vel: 0,
                    moved: false,
                    hitCard,
                };
                stage.setPointerCapture(event.pointerId);
                renderCarousel();
            });

            stage.addEventListener("pointermove", (event) => {
                if (drag?.id !== event.pointerId) return;
                const pos = vertical ? event.clientY : event.clientX;
                const now = performance.now();
                const dt = Math.max(1, now - drag.lastTime) / 1000;
                drag.vel = (pos - drag.lastPos) / dt;
                drag.lastPos = pos;
                drag.lastTime = now;
                const delta = pos - drag.startPos;
                if (Math.abs(delta) > 6) {
                    drag.moved = true;
                }
                scrollSpring.value = geom.clampScroll(drag.startScroll - delta);
                scrollSpring.target = scrollSpring.value;
                scrollSpring.velocity = 0;
                renderCarousel();
            });

            function endCarouselDrag(event, cancelled = false) {
                if (drag?.id !== event.pointerId) return;
                const ptr = drag;
                drag = null;
                dragging = false;

                if (!cancelled && !ptr.moved && tapFocus && ptr.hitCard) {
                    const maskFrac = Number(ptr.hitCard.dataset.maskFraction);
                    const adapterIndex = Number(ptr.hitCard.dataset.cardIndex);
                    const slotNum = Number(ptr.hitCard.dataset.slot);
                    if (
                        Number.isFinite(maskFrac) &&
                        maskFrac < 0.99 &&
                        Number.isFinite(adapterIndex)
                    ) {
                        const targetScroll =
                            geom.circular && Number.isFinite(slotNum)
                                ? slotNum * geom.stepPx
                                : geom.focalScroll(adapterIndex);
                        scrollSpring.target = targetScroll;
                        scrollSpring.velocity = 0;
                        autoPlay.currentPage = adapterIndex;
                        autoPlay.elapsedMs = 0;
                        autoPlay.progressFraction = 0;
                        scheduler.wake("carousel-spring");
                        const item = itemDataAt(adapterIndex);
                        if (statusEl) {
                            statusEl.textContent = `Tap-to-focus: centered ${item.title}.`;
                        }
                        wakeAutoPlayIfActive();
                        return;
                    }
                }

                if (geom.stepPx > 0) {
                    const projected = geom.clampScroll(
                        scrollSpring.value - (cancelled ? 0 : ptr.vel * 0.14),
                    );
                    if (geom.circular) {
                        scrollSpring.target = Math.round(projected / geom.stepPx) * geom.stepPx;
                    } else {
                        const idx = geom.focalPosition(projected);
                        scrollSpring.target = geom.focalScroll(idx);
                    }
                    scrollSpring.velocity = cancelled ? 0 : -ptr.vel * 0.3;
                    autoPlay.currentPage = Math.max(0, geom.focalPosition(scrollSpring.target));
                    autoPlay.elapsedMs = 0;
                    autoPlay.progressFraction = 0;
                    autoPlay.resumeRemainingMs = autoPlay.resumeDelayMs;
                    scheduler.wake("carousel-spring");
                }
                wakeAutoPlayIfActive();
                renderCarousel();
            }

            stage.addEventListener("pointerup", (event) => endCarouselDrag(event, false));
            stage.addEventListener("pointercancel", (event) => endCarouselDrag(event, true));

            stage.addEventListener("focusin", () => {
                focusInside = true;
                renderCarousel();
            });
            stage.addEventListener("focusout", (event) => {
                if (!stage.contains(event.relatedTarget)) {
                    focusInside = false;
                    wakeAutoPlayIfActive();
                    renderCarousel();
                }
            });

            document.addEventListener("visibilitychange", () => {
                wakeAutoPlayIfActive();
                renderCarousel();
            });

            stage.addEventListener("keydown", (event) => {
                if (event.altKey || event.ctrlKey || event.metaKey) return;
                if (!vertical && event.key === "ArrowRight") {
                    event.preventDefault();
                    stepCarouselBy(1);
                } else if (!vertical && event.key === "ArrowLeft") {
                    event.preventDefault();
                    stepCarouselBy(-1);
                } else if (vertical && event.key === "ArrowDown") {
                    event.preventDefault();
                    stepCarouselBy(1);
                } else if (vertical && event.key === "ArrowUp") {
                    event.preventDefault();
                    stepCarouselBy(-1);
                } else if (event.key === "Home") {
                    event.preventDefault();
                    scrollSpring.target = geom.focalScroll(0);
                    scheduler.wake("carousel-spring");
                } else if (event.key === "End") {
                    event.preventDefault();
                    scrollSpring.target = geom.focalScroll(geom.maxFocalIndex());
                    scheduler.wake("carousel-spring");
                }
            });

            reducedMotionCallbacks.push((reduced) => {
                scrollSpring.reducedMotion = reduced;
                if (reduced) {
                    scrollSpring.value = scrollSpring.target;
                    scrollSpring.velocity = 0;
                } else {
                    wakeAutoPlayIfActive();
                }
                renderCarousel();
            });

            renderCarousel();
        }
    }

    // -----------------------------------------------------------------------
    // Section 3.1: Pinch/Zoom Column Tier Morph (#lab-pinch-zoom)
    // -----------------------------------------------------------------------
    const pinchSection = document.querySelector("#lab-pinch-zoom");
    if (pinchSection) {
        const viewport = pinchSection.querySelector(".pinch-viewport");
        const grid = pinchSection.querySelector("[data-pinch-grid]");
        const tiles = [...pinchSection.querySelectorAll("[data-pinch-tile]")];
        const colBtns = [...pinchSection.querySelectorAll("[data-zoom-cols]")];
        const inBtn = pinchSection.querySelector('[data-zoom-action="in"]');
        const outBtn = pinchSection.querySelector('[data-zoom-action="out"]');
        const slider = pinchSection.querySelector("#pinch-zoom-slider");
        const sliderOut = pinchSection.querySelector("#pinch-zoom-out");
        const metricCols = pinchSection.querySelector('[data-pinch-metric="cols"]');
        const metricAnchor = pinchSection.querySelector('[data-pinch-metric="anchor"]');
        const metricDelta = pinchSection.querySelector('[data-pinch-metric="delta"]');
        const statusEl = pinchSection.querySelector("[data-pinch-status]");

        if (viewport && grid && tiles.length > 0) {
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
                grid.style.transform =
                    Math.abs(scale - 1) < 0.002 ? "" : `scale(${scale.toFixed(4)})`;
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
                    const nextTier = Math.min(
                        pinchState.tiers.length - 1,
                        pinchState.tierIndex + 1,
                    );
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
                tile.tabIndex = 0;
                const selectFocal = () => {
                    focalIndex = idx;
                    tiles.forEach((t, i) => {
                        t.dataset.focal = String(i === focalIndex);
                    });
                    lastDeltaY = 0;
                    syncPinchMetrics();
                    if (statusEl) {
                        statusEl.textContent = `Focal anchor moved to ${focalTileLabel(focalIndex)} (#${focalIndex + 1}).`;
                    }
                };
                tile.addEventListener("click", selectFocal);
                tile.addEventListener("keydown", (event) => {
                    if (event.key === "Enter" || event.key === " ") {
                        event.preventDefault();
                        selectFocal();
                    }
                });
            });

            reducedMotionCallbacks.push((reduced) => {
                scaleSpring.reducedMotion = reduced;
                if (reduced) {
                    pinchState = commitPinchTier(pinchState);
                    applyVisualScale(1);
                    syncPinchMetrics();
                }
            });

            syncPinchMetrics();
        }
    }

    // -----------------------------------------------------------------------
    // Section 3.2: 2D Drag Lasso Range Selection (#lab-drag-lasso)
    // -----------------------------------------------------------------------
    const lassoSection = document.querySelector("#lab-drag-lasso");
    if (lassoSection) {
        const grid = lassoSection.querySelector("[data-lasso-grid]");
        const tiles = [...lassoSection.querySelectorAll("[data-lasso-tile]")];
        const sampleBtn = lassoSection.querySelector("[data-lasso-sample]");
        const clearBtn = lassoSection.querySelector("[data-lasso-clear]");
        const metricCount = lassoSection.querySelector('[data-lasso-metric="count"]');
        const metricRange = lassoSection.querySelector('[data-lasso-metric="range"]');
        const statusEl = lassoSection.querySelector("[data-lasso-status]");

        if (grid && tiles.length > 0) {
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
                if (metricCount)
                    metricCount.textContent = `Selected: ${indices.length} / ${tiles.length}`;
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
                    if (grid.scrollHeight > grid.clientHeight) {
                        grid.scrollTop += speed * dtSec;
                    }
                    return Boolean(activeDrag);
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
                grid.setPointerCapture(event.pointerId);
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
                        lassoState = endLasso(
                            updateLasso(startLasso(lassoState, keyboardAnchor), idx),
                        );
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
    }

    // -----------------------------------------------------------------------
    // Section 3.3: Foldable Hinge Split (#lab-foldable-hinge)
    // -----------------------------------------------------------------------
    const hingeSection = document.querySelector("#lab-foldable-hinge");
    if (hingeSection) {
        const stage = hingeSection.querySelector("[data-hinge-stage]");
        const crease = hingeSection.querySelector("[data-hinge-crease]");
        const primaryPane = hingeSection.querySelector('[data-hinge-pane="primary"]');
        const secondaryPane = hingeSection.querySelector('[data-hinge-pane="secondary"]');
        const postureBtns = [...hingeSection.querySelectorAll("[data-hinge-posture]")];
        const spanBtns = [...hingeSection.querySelectorAll("[data-hinge-span]")];
        const metricPosture = hingeSection.querySelector('[data-hinge-metric="posture"]');
        const metricSplit = hingeSection.querySelector('[data-hinge-metric="split"]');
        const metricOccluded = hingeSection.querySelector('[data-hinge-metric="occluded"]');
        const statusEl = hingeSection.querySelector("[data-hinge-status]");

        if (stage) {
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
    }

    // -----------------------------------------------------------------------
    // Section 3.4: Zero-Jump Prepend Anchor (#lab-prepend-anchor)
    // -----------------------------------------------------------------------
    const prependSection = document.querySelector("#lab-prepend-anchor");
    if (prependSection) {
        const viewport = prependSection.querySelector("[data-prepend-viewport]");
        const pill = prependSection.querySelector("[data-prepend-pill]");
        const policyBtns = [...prependSection.querySelectorAll("[data-prepend-policy]")];
        const addBtn = prependSection.querySelector("[data-prepend-add]");
        const midBtn = prependSection.querySelector("[data-prepend-scroll-mid]");
        const resetBtn = prependSection.querySelector("[data-prepend-reset]");
        const metricPolicy = prependSection.querySelector('[data-prepend-metric="policy"]');
        const metricAnchor = prependSection.querySelector('[data-prepend-metric="anchor"]');
        const metricTotal = prependSection.querySelector('[data-prepend-metric="total"]');
        const statusEl = prependSection.querySelector("[data-prepend-status]");

        if (viewport) {
            const initialItems = [...viewport.querySelectorAll(".prepend-row")].map((row) => ({
                id: Number(row.dataset.dispatchId),
                title: row.querySelector("strong")?.textContent || "",
                detail: row.querySelector("small")?.textContent || "",
                isNew: false,
            }));

            let policy = "maintain";
            let nextDispatchNum = initialItems.length + 1;
            let lastDriftPx = 0;
            let prependState = createPrependState(initialItems, {
                scrollTopPx: 0,
                defaultItemHeightPx: 54,
                spacingPx: 7,
            });

            function buildRowNode(item) {
                const div = document.createElement("div");
                div.className = "prepend-row";
                div.dataset.dispatchId = String(item.id);
                if (item.isNew) div.dataset.new = "true";
                const strong = document.createElement("strong");
                strong.textContent = item.title;
                const small = document.createElement("small");
                small.textContent = item.detail;
                div.append(strong, small);
                return div;
            }

            function findTopVisibleRow() {
                const rows = viewport.querySelectorAll(".prepend-row");
                const topEdge = viewport.scrollTop + 4;
                for (const row of rows) {
                    if (row.offsetTop + row.offsetHeight > topEdge) {
                        return row;
                    }
                }
                return rows[0] || null;
            }

            function syncPrependMetrics() {
                const topRow = findTopVisibleRow();
                const topId = topRow?.dataset.dispatchId || "1";
                for (const btn of policyBtns) {
                    btn.setAttribute("aria-pressed", String(btn.dataset.prependPolicy === policy));
                }
                if (metricPolicy) {
                    metricPolicy.textContent = `Policy: ${policy === "maintain" ? "MAINTAIN_VIEWPORT_ANCHOR" : "PIN_TOP_IF_AT_TOP"}`;
                }
                if (metricAnchor) {
                    metricAnchor.textContent = `Top visible: Dispatch #${topId} · Δ jump: ${lastDriftPx} px`;
                }
                if (metricTotal) {
                    metricTotal.textContent = `Total dispatches: ${prependState.items.length}`;
                }
                if (pill) {
                    pill.hidden = !prependState.showPill || prependState.newAboveCount <= 0;
                    pill.textContent = `↑ ${prependState.newAboveCount} new`;
                }
            }

            for (const btn of policyBtns) {
                btn.addEventListener("click", () => {
                    policy = btn.dataset.prependPolicy;
                    lastDriftPx = 0;
                    syncPrependMetrics();
                    if (statusEl) {
                        statusEl.textContent = `Prepend policy switched to ${policy === "maintain" ? "MAINTAIN_VIEWPORT_ANCHOR" : "PIN_TOP_IF_AT_TOP"}.`;
                    }
                });
            }

            if (addBtn) {
                addBtn.addEventListener("click", () => {
                    const anchorRow = findTopVisibleRow();
                    const beforeOffset = anchorRow ? anchorRow.offsetTop - viewport.scrollTop : 0;
                    const rowH = anchorRow?.offsetHeight || 54;
                    prependState.defaultItemHeightPx = rowH;
                    prependState.spacingPx = 7;
                    prependState.scrollTopPx = viewport.scrollTop;

                    const incoming = Array.from({ length: 5 }, () => {
                        const num = nextDispatchNum++;
                        const p = PRINTS[(num - 1) % PRINTS.length];
                        return {
                            id: num,
                            title: `New Dispatch #${num} · ${p.title}`,
                            detail: `Live coastal report · ${p.subtitle}`,
                            isNew: true,
                            heightPx: rowH,
                        };
                    });

                    const wasAtTop = viewport.scrollTop <= 0;
                    prependState = prependItems(prependState, incoming, policy);

                    const frag = document.createDocumentFragment();
                    for (const item of incoming) {
                        frag.append(buildRowNode(item));
                    }
                    viewport.prepend(frag);

                    if (policy === "pinTop" && wasAtTop) {
                        viewport.scrollTop = 0;
                        lastDriftPx = Math.round(prependState.anchorDriftPx);
                    } else if (anchorRow) {
                        viewport.scrollTop = Math.max(0, anchorRow.offsetTop - beforeOffset);
                        const afterOffset = anchorRow.offsetTop - viewport.scrollTop;
                        lastDriftPx = Math.round(afterOffset - beforeOffset);
                        if (Math.abs(lastDriftPx) <= 1) lastDriftPx = 0;
                    } else {
                        viewport.scrollTop = prependState.scrollTopPx;
                        lastDriftPx = Math.round(prependState.anchorDriftPx);
                    }

                    prependState.scrollTopPx = viewport.scrollTop;
                    syncPrependMetrics();
                    if (statusEl) {
                        statusEl.textContent =
                            lastDriftPx === 0
                                ? `Prepended 5 dispatches with 0 px viewport drift (${prependState.newAboveCount} new above).`
                                : `Prepended 5 dispatches at top (PIN_TOP_IF_AT_TOP shifted previous row by ${lastDriftPx} px).`;
                    }
                });
            }

            if (midBtn) {
                midBtn.addEventListener("click", () => {
                    const target =
                        viewport.querySelector('[data-dispatch-id="10"]') ||
                        viewport.querySelectorAll(".prepend-row")[9];
                    if (target) {
                        viewport.scrollTop = Math.max(0, target.offsetTop - 10);
                        prependState.scrollTopPx = viewport.scrollTop;
                        lastDriftPx = 0;
                        syncPrependMetrics();
                        if (statusEl) {
                            statusEl.textContent =
                                "Scrolled to Dispatch #10. Now click +5 new dispatches to test zero-jump anchoring.";
                        }
                    }
                });
            }

            if (resetBtn) {
                resetBtn.addEventListener("click", () => {
                    nextDispatchNum = initialItems.length + 1;
                    lastDriftPx = 0;
                    prependState = createPrependState(initialItems, {
                        scrollTopPx: 0,
                        defaultItemHeightPx: 54,
                        spacingPx: 7,
                    });
                    viewport.replaceChildren(...initialItems.map(buildRowNode));
                    viewport.scrollTop = 0;
                    syncPrependMetrics();
                    if (statusEl) {
                        statusEl.textContent = "Feed reset to initial 18 coastal dispatches.";
                    }
                });
            }

            if (pill) {
                pill.addEventListener("click", () => {
                    viewport.scrollTo({
                        top: 0,
                        behavior: reducedMotionCtrl.isReduced() ? "auto" : "smooth",
                    });
                    prependState.newAboveCount = 0;
                    prependState.showPill = false;
                    lastDriftPx = 0;
                    syncPrependMetrics();
                    if (statusEl) {
                        statusEl.textContent =
                            "Jumped to top of feed to inspect newest dispatches.";
                    }
                });
            }

            viewport.addEventListener(
                "scroll",
                () => {
                    prependState.scrollTopPx = viewport.scrollTop;
                    if (viewport.scrollTop <= 8 && prependState.newAboveCount > 0) {
                        prependState.newAboveCount = 0;
                        prependState.showPill = false;
                    }
                    syncPrependMetrics();
                },
                { passive: true },
            );

            syncPrependMetrics();
        }
    }

    // -----------------------------------------------------------------------
    // Section 3.5: Collapsing Hero Chrome & Section Scrubber (#lab-collapsing-chrome)
    // -----------------------------------------------------------------------
    const chromeSection = document.querySelector("#lab-collapsing-chrome");
    if (chromeSection) {
        const wrap = chromeSection.querySelector(".chrome-viewport-wrap");
        const hero = chromeSection.querySelector("[data-chrome-hero]");
        const heroImg = hero?.querySelector("img") || null;
        const viewport = chromeSection.querySelector("[data-chrome-viewport]");
        const fab = chromeSection.querySelector("[data-chrome-fab]");
        const snapBtn = chromeSection.querySelector("[data-chrome-snap]");
        const jumpBtns = [...chromeSection.querySelectorAll("[data-chrome-jump]")];
        const sectionBtns = [...chromeSection.querySelectorAll("[data-chrome-section]")];
        const groups = [...chromeSection.querySelectorAll("[data-chrome-group]")];
        const metricCollapse = chromeSection.querySelector('[data-chrome-metric="collapse"]');
        const metricFab = chromeSection.querySelector('[data-chrome-metric="fab"]');
        const metricSection = chromeSection.querySelector('[data-chrome-metric="section"]');
        const statusEl = chromeSection.querySelector("[data-chrome-status]");

        if (wrap && hero && viewport) {
            wrap.dataset.hydrated = "true";

            let chromeState = createChromeState({
                collapseRangePx: 160,
                hideThresholdPx: 24,
                showThresholdPx: 16,
            });
            let snapEnabled = true;
            let snapTimer = null;
            const snapSpring = {
                value: 0,
                target: 0,
                velocity: 0,
                reducedMotion: reducedMotionCtrl.isReduced(),
            };
            let programmaticScroll = false;

            const heroTravelPx = 72;

            function activeGroupIndex() {
                const topLine = viewport.scrollTop + 68;
                let active = 0;
                for (let i = 0; i < groups.length; i++) {
                    if (groups[i].offsetTop <= topLine) {
                        active = i;
                    }
                }
                return active;
            }

            function renderChrome() {
                const p = chromeState.collapseProgress;
                const reduced = reducedMotionCtrl.isReduced();
                hero.style.transform = `translate3d(0px, ${(-p * heroTravelPx).toFixed(2)}px, 0px)`;
                if (heroImg) {
                    const imgShift = reduced ? 0 : p * heroTravelPx * 0.5;
                    heroImg.style.transform = `translate3d(0px, ${imgShift.toFixed(2)}px, 0px)`;
                    heroImg.style.opacity = (0.72 * (1 - p * 0.45)).toFixed(3);
                }

                if (fab) {
                    const hidden = !chromeState.chromeVisible;
                    fab.dataset.hidden = String(hidden);
                    fab.tabIndex = hidden ? -1 : 0;
                    if (hidden) {
                        fab.setAttribute("aria-hidden", "true");
                        if (document.activeElement === fab) {
                            viewport.focus({ preventScroll: true });
                        }
                    } else {
                        fab.removeAttribute("aria-hidden");
                    }
                }

                const secIdx = activeGroupIndex();
                sectionBtns.forEach((btn, idx) => {
                    if (idx === secIdx) btn.setAttribute("aria-current", "true");
                    else btn.removeAttribute("aria-current");
                });
                const secName = sectionBtns[secIdx]?.textContent?.trim() || "Headland";

                if (metricCollapse) {
                    metricCollapse.textContent = `Collapse progress: ${Math.round(p * 100)}%`;
                }
                if (metricFab) {
                    metricFab.textContent = `Floating chrome: ${chromeState.chromeVisible ? "Visible" : "Hidden"}`;
                }
                if (metricSection) {
                    metricSection.textContent = `Active section: ${secName}`;
                }
            }

            scheduler.register(
                "chrome-snap",
                (dtSec) => {
                    snapSpring.reducedMotion = reducedMotionCtrl.isReduced();
                    const moving = stepCriticallyDampedSpring(snapSpring, dtSec, 360);
                    programmaticScroll = true;
                    viewport.scrollTop = snapSpring.value;
                    chromeState = stepChromeScroll(chromeState, viewport.scrollTop);
                    renderChrome();
                    programmaticScroll = false;
                    return moving;
                },
                { start: false },
            );

            function animateChromeScrollTo(targetY) {
                clearTimeout(snapTimer);
                const maxScroll = Math.max(0, viewport.scrollHeight - viewport.clientHeight);
                const clamped = clamp(targetY, 0, maxScroll);
                if (reducedMotionCtrl.isReduced()) {
                    programmaticScroll = true;
                    viewport.scrollTop = clamped;
                    chromeState = stepChromeScroll(chromeState, viewport.scrollTop);
                    renderChrome();
                    programmaticScroll = false;
                    return;
                }
                snapSpring.value = viewport.scrollTop;
                snapSpring.target = clamped;
                snapSpring.velocity = 0;
                scheduler.wake("chrome-snap");
            }

            viewport.addEventListener(
                "scroll",
                () => {
                    if (programmaticScroll) return;
                    chromeState = stepChromeScroll(chromeState, viewport.scrollTop);
                    renderChrome();
                    clearTimeout(snapTimer);
                    if (
                        snapEnabled &&
                        chromeState.collapseProgress > 0.02 &&
                        chromeState.collapseProgress < 0.98
                    ) {
                        snapTimer = setTimeout(() => {
                            const target = snapChromeTarget(chromeState);
                            animateChromeScrollTo(target);
                        }, 160);
                    }
                },
                { passive: true },
            );

            if (snapBtn) {
                snapBtn.addEventListener("click", () => {
                    snapEnabled = !snapEnabled;
                    snapBtn.setAttribute("aria-pressed", String(snapEnabled));
                    if (statusEl) {
                        statusEl.textContent = `Hero edge snapping: ${snapEnabled ? "enabled" : "disabled"}.`;
                    }
                });
            }

            for (const btn of jumpBtns) {
                btn.addEventListener("click", () => {
                    const target = Number(btn.dataset.chromeJump) || 0;
                    animateChromeScrollTo(target);
                    if (statusEl) {
                        statusEl.textContent = `Scrolled to ${target} px (${btn.textContent.trim()}).`;
                    }
                });
            }

            sectionBtns.forEach((btn, idx) => {
                btn.addEventListener("click", () => {
                    const group = groups[idx];
                    if (!group) return;
                    const target = idx === 0 ? 0 : Math.max(0, group.offsetTop - 56);
                    animateChromeScrollTo(target);
                    if (statusEl) {
                        statusEl.textContent = `Scrubbed to ${btn.textContent.trim()} section.`;
                    }
                });
            });

            if (fab) {
                fab.addEventListener("click", () => {
                    animateChromeScrollTo(0);
                    if (statusEl) {
                        statusEl.textContent = "Returned to expanded hero at top.";
                    }
                });
            }

            renderChrome();
        }
    }

    // -----------------------------------------------------------------------
    // Section 3.6: 1,000,000-Row Instant O(log K) Jump (#lab-million-rows)
    // -----------------------------------------------------------------------
    const millionSection = document.querySelector("#lab-million-rows");
    if (millionSection) {
        const viewport = millionSection.querySelector("[data-million-viewport]");
        const jumpBtns = [...millionSection.querySelectorAll("[data-million-jump]")];
        const jumpInput = millionSection.querySelector("#million-jump-input");
        const goBtn = millionSection.querySelector("[data-million-go]");
        const patchBtn = millionSection.querySelector("[data-million-patch]");
        const metricRow = millionSection.querySelector('[data-million-metric="row"]');
        const metricOffset = millionSection.querySelector('[data-million-metric="offset"]');
        const metricDeltas = millionSection.querySelector('[data-million-metric="deltas"]');
        const metricTime = millionSection.querySelector('[data-million-metric="time"]');
        const statusEl = millionSection.querySelector("[data-million-status]");

        if (viewport) {
            viewport.dataset.hydrated = "true";

            const POOL_SIZE = 12;
            const ROW_GAP = 6;
            const sumTree = createExtentSumTree(1_000_000, 5000, [64, 78, 96]);
            let virtualScrollPx = 0;
            let activeTargetIndex = 0;
            let patchCount = 0;
            let lastLookupMs = 0;
            let lastHops = 1;
            let viewportH = viewport.clientHeight || 304;

            // Build fixed 12-row recycled DOM pool from SSR rows
            const existingRows = [...viewport.querySelectorAll(".million-row")];
            const rowPool = [];
            for (let i = 0; i < POOL_SIZE; i++) {
                let rowEl = existingRows[i];
                if (!rowEl) {
                    rowEl = document.createElement("div");
                    rowEl.className = "million-row";
                    rowEl.append(
                        document.createElement("strong"),
                        document.createElement("span"),
                        document.createElement("small"),
                    );
                    viewport.append(rowEl);
                }
                rowPool.push({
                    el: rowEl,
                    strong: rowEl.querySelector("strong"),
                    span: rowEl.querySelector("span"),
                    small: rowEl.querySelector("small"),
                });
            }

            const ro = new ResizeObserver(() => {
                viewportH = viewport.clientHeight || viewportH;
                renderMillionRows();
            });
            ro.observe(viewport);

            function maxVirtualScroll() {
                return Math.max(0, sumTree.totalExtentPx() - viewportH);
            }

            function renderMillionRows() {
                const maxScroll = maxVirtualScroll();
                virtualScrollPx = clamp(virtualScrollPx, 0, maxScroll);

                const win = sumTree.visibleWindow(virtualScrollPx, viewportH, 2);
                const items = win.items.slice(0, POOL_SIZE);

                for (let i = 0; i < POOL_SIZE; i++) {
                    const slot = rowPool[i];
                    const item = items[i];
                    if (!item) {
                        slot.el.style.display = "none";
                        continue;
                    }
                    const y = item.topPx - virtualScrollPx;
                    const print = PRINTS[item.index % PRINTS.length];
                    const isPatched = item.index === 499_999 && patchCount > 0;
                    slot.el.style.display = "";
                    slot.el.dataset.rowIndex = String(item.index);
                    slot.el.dataset.target = String(item.index === activeTargetIndex);
                    slot.el.dataset.patched = String(isPatched);
                    slot.el.style.height = `${Math.max(36, item.heightPx - ROW_GAP)}px`;
                    slot.el.style.transform = `translate3d(0px, ${(y + 6).toFixed(1)}px, 0px)`;
                    slot.strong.textContent = `Row #${item.index.toLocaleString("en-US")}`;
                    slot.span.textContent = `${print.title} · Sector ${item.sector + 1}${isPatched ? " (+patched)" : ""}`;
                    slot.small.textContent = `y = ${item.topPx.toLocaleString("en-US")} px · h = ${item.heightPx} px`;
                }

                const headHit = sumTree.indexAtOffset(virtualScrollPx);
                const displayRow =
                    activeTargetIndex >= win.firstIndex && activeTargetIndex <= win.lastIndex
                        ? activeTargetIndex
                        : Math.max(0, headHit.index);
                const offRes = sumTree.offsetOf(displayRow);

                for (const btn of jumpBtns) {
                    btn.setAttribute(
                        "aria-pressed",
                        String(Number(btn.dataset.millionJump) === activeTargetIndex),
                    );
                }
                if (jumpInput && document.activeElement !== jumpInput) {
                    jumpInput.value = String(displayRow);
                }
                if (metricRow) {
                    metricRow.textContent = `Row: #${displayRow.toLocaleString("en-US")} / 1,000,000 (${POOL_SIZE} / 1,000,000 DOM)`;
                }
                if (metricOffset) {
                    metricOffset.textContent = `64-bit offset: ${offRes.offsetPx.toLocaleString("en-US")} px`;
                }
                if (metricDeltas) {
                    metricDeltas.textContent = `Sparse deltas K: ${sumTree.residualCount}${patchCount > 0 ? ` (+${patchCount * 40} px at #499,999)` : ""}`;
                }
                if (metricTime) {
                    const msLabel = lastLookupMs < 0.1 ? "< 0.1" : lastLookupMs.toFixed(2);
                    metricTime.textContent = `Lookup: ${msLabel} ms · ${lastHops} B+ hops`;
                }
            }

            function jumpToRow(index) {
                const clamped = clamp(Math.trunc(Number(index) || 0), 0, sumTree.rowCount - 1);
                const t0 = performance.now();
                const res = sumTree.offsetOf(clamped);
                lastLookupMs = performance.now() - t0;
                lastHops = res.hops;
                activeTargetIndex = clamped;
                virtualScrollPx = clamp(res.offsetPx, 0, maxVirtualScroll());
                renderMillionRows();
                if (statusEl) {
                    statusEl.textContent = `Jumped to row #${clamped.toLocaleString("en-US")} at y = ${res.offsetPx.toLocaleString("en-US")} px in ${res.hops} B+ tree hops (12 recycled DOM rows).`;
                }
            }

            for (const btn of jumpBtns) {
                btn.addEventListener("click", () => jumpToRow(Number(btn.dataset.millionJump)));
            }

            if (goBtn && jumpInput) {
                goBtn.addEventListener("click", () => jumpToRow(jumpInput.value));
                jumpInput.addEventListener("keydown", (event) => {
                    if (event.key === "Enter") {
                        event.preventDefault();
                        jumpToRow(jumpInput.value);
                    }
                });
            }

            if (patchBtn) {
                patchBtn.addEventListener("click", () => {
                    const t0 = performance.now();
                    sumTree.patchRowDelta(499_999, 40);
                    patchCount += 1;
                    const res = sumTree.offsetOf(activeTargetIndex);
                    lastLookupMs = performance.now() - t0;
                    lastHops = res.hops;
                    if (activeTargetIndex > 499_999) {
                        virtualScrollPx = clamp(res.offsetPx, 0, maxVirtualScroll());
                    }
                    renderMillionRows();
                    if (statusEl) {
                        statusEl.textContent = `Patched row #499,999 by +40 px (total +${patchCount * 40} px, K = ${sumTree.residualCount}). Downstream offsets updated in O(log K).`;
                    }
                });
            }

            // Virtual wheel scrolling
            viewport.addEventListener(
                "wheel",
                (event) => {
                    if (event.deltaY === 0) return;
                    event.preventDefault();
                    const t0 = performance.now();
                    virtualScrollPx = clamp(
                        virtualScrollPx + event.deltaY * 1.4,
                        0,
                        maxVirtualScroll(),
                    );
                    const hit = sumTree.indexAtOffset(virtualScrollPx);
                    lastLookupMs = performance.now() - t0;
                    lastHops = hit.hops;
                    activeTargetIndex = Math.max(0, hit.index);
                    renderMillionRows();
                },
                { passive: false },
            );

            // Virtual vertical pointer drag
            let drag = null;
            viewport.addEventListener("pointerdown", (event) => {
                if (!event.isPrimary || event.button !== 0) return;
                drag = {
                    id: event.pointerId,
                    startY: event.clientY,
                    startScroll: virtualScrollPx,
                };
                viewport.setPointerCapture(event.pointerId);
            });
            viewport.addEventListener("pointermove", (event) => {
                if (drag?.id !== event.pointerId) return;
                const dy = event.clientY - drag.startY;
                const t0 = performance.now();
                virtualScrollPx = clamp(drag.startScroll - dy * 2.2, 0, maxVirtualScroll());
                const hit = sumTree.indexAtOffset(virtualScrollPx);
                lastLookupMs = performance.now() - t0;
                lastHops = hit.hops;
                activeTargetIndex = Math.max(0, hit.index);
                renderMillionRows();
            });
            viewport.addEventListener("pointerup", () => {
                drag = null;
            });
            viewport.addEventListener("pointercancel", () => {
                drag = null;
            });

            viewport.addEventListener("keydown", (event) => {
                if (event.altKey || event.ctrlKey || event.metaKey) return;
                if (event.key === "ArrowDown") {
                    event.preventDefault();
                    jumpToRow(activeTargetIndex + 1);
                } else if (event.key === "ArrowUp") {
                    event.preventDefault();
                    jumpToRow(activeTargetIndex - 1);
                } else if (event.key === "PageDown") {
                    event.preventDefault();
                    jumpToRow(activeTargetIndex + 5000);
                } else if (event.key === "PageUp") {
                    event.preventDefault();
                    jumpToRow(activeTargetIndex - 5000);
                } else if (event.key === "Home") {
                    event.preventDefault();
                    jumpToRow(0);
                } else if (event.key === "End") {
                    event.preventDefault();
                    jumpToRow(sumTree.rowCount - 1);
                }
            });

            renderMillionRows();
        }
    }

    // -----------------------------------------------------------------------
    // Section 3.7: 3-Layer Paired Parallax Depth (#lab-depth-parallax)
    // -----------------------------------------------------------------------
    const depthSection = document.querySelector("#lab-depth-parallax");
    if (depthSection) {
        const slider = depthSection.querySelector("#depth-parallax-slider");
        const sliderOut = depthSection.querySelector("#depth-parallax-out");
        const stage = depthSection.querySelector("[data-depth-stage]");
        const overlayEl = depthSection.querySelector("[data-depth-overlay]");
        const farLayer = depthSection.querySelector('[data-depth-layer="far"]');
        const midLayer = depthSection.querySelector('[data-depth-layer="mid"]');
        const foreLayer = depthSection.querySelector('[data-depth-layer="fore"]');
        const metricFar = depthSection.querySelector('[data-depth-metric="far"]');
        const metricMid = depthSection.querySelector('[data-depth-metric="mid"]');
        const metricFore = depthSection.querySelector('[data-depth-metric="fore"]');
        const metricMotion = depthSection.querySelector('[data-depth-metric="motion"]');
        const statusEl = depthSection.querySelector("[data-depth-status]");

        if (slider && stage && farLayer && midLayer && foreLayer) {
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
                stage.setPointerCapture(event.pointerId);
            });
            stage.addEventListener("pointermove", (event) => {
                if (drag?.id !== event.pointerId) return;
                const deltaPct = (drag.startX - event.clientX) / 2.8;
                slider.value = String(Math.round(clamp(drag.startPct + deltaPct, 0, 100)));
                renderDepth();
            });
            function endDepthDrag() {
                drag = null;
                stage.classList.remove("is-dragging");
            }
            stage.addEventListener("pointerup", endDepthDrag);
            stage.addEventListener("pointercancel", endDepthDrag);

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

            reducedMotionCallbacks.push((reduced) => {
                renderDepth();
                if (statusEl) {
                    statusEl.textContent = reduced
                        ? "Reduced motion active: far (0.25×) and mid (0.55×) backdrop planes locked at 0 px."
                        : "Full parallax motion active across all three depth planes.";
                }
            });

            renderDepth();
        }
    }
}
