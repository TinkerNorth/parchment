// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

import { announce } from "../announce.js";
import { stepCriticallyDampedSpring } from "../lab-runtime.js";
import { PRINTS, clamp } from "../../lib/lab.mjs";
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
} from "../../lib/spatial-math.mjs";

export default function mountSpatial3D(section, { scheduler, reducedMotionCtrl }) {
    const stage = section.querySelector("[data-spatial-stage]");
    const cards = [...section.querySelectorAll("[data-spatial-card]")];
    const presetBtns = [...section.querySelectorAll("[data-spatial-preset]")];
    const toggleBtns = [...section.querySelectorAll("[data-spatial-toggle]")];
    const scrubWrap = section.querySelector("[data-spatial-scrub-wrap]");
    const scrubInput = section.querySelector("#spatial-scrub");
    const scrubOut = section.querySelector("#spatial-scrub-out");
    const deckControls = section.querySelector("[data-deck-controls]");
    const deckNopeBtn = section.querySelector('[data-deck-action="nope"]');
    const deckLikeBtn = section.querySelector('[data-deck-action="like"]');
    const deckUndoBtn = section.querySelector('[data-deck-action="undo"]');
    const deckResetBtn = section.querySelector('[data-deck-action="reset"]');
    const overlayEl = section.querySelector("[data-spatial-overlay]");
    const statusEl = section.querySelector("[data-spatial-status]");
    const metricPreset = section.querySelector('[data-spatial-metric="preset"]');
    const metricPose = section.querySelector('[data-spatial-metric="pose"]');
    const metricShading = section.querySelector('[data-spatial-metric="shading"]');
    const metricPins = section.querySelector('[data-spatial-metric="pins"]');

    if (!stage || !cards.length) return;
    stage.dataset.hydrated = "true";

    const cardCount = cards.length;
    function wrapCard(position) {
        return ((position % cardCount) + cardCount) % cardCount;
    }
    const stampById = new Map();
    const pinBtnById = new Map();
    const peekById = new Map();

    for (const card of cards) {
        const id = card.dataset.cardId;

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

        peekById.set(id, card.querySelector("[data-spatial-peek]"));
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
    ro.observe(cards[0]);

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

    function shading() {
        if (!surface.scrim) return "Shading off";
        if (surface.unclipped) return "Unclipped bug (SRC_OVER)";
        return surface.transparent ? "SRC_ATOP masked" : "SRC_OVER clipped";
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
        if (metricShading) {
            metricShading.textContent = `Shading: ${shading()} · ${shapeLabel}`;
        }
    }

    function syncPinButtons() {
        const pinned = deckState.pinnedIds;
        for (const [id, btn] of pinBtnById.entries()) {
            const isPinned = pinned.has(id);
            btn.setAttribute("aria-pressed", String(isPinned));
            const label = isPinned ? "Pinned" : "Pin";
            btn.textContent = "★ " + label;
            btn.setAttribute(
                "aria-label",
                label + " " + PRINTS.find((print) => print.id === id).title,
            );
        }
        if (metricPins) {
            metricPins.textContent = `Pinned: ${pinned.size}`;
        }
    }

    function syncDeckButtons() {
        const undoCount = deckState.undoStack.length;
        if (deckUndoBtn) {
            if (!undoCount && document.activeElement === deckUndoBtn)
                stage.focus({ preventScroll: true });
            deckUndoBtn.disabled = undoCount === 0;
            undoLabelSpan.textContent = undoCount > 0 ? `Undo (${undoCount})` : "Undo";
        }
        const empty = deckState.cards.length === 0;
        if (
            empty &&
            (document.activeElement === deckNopeBtn || document.activeElement === deckLikeBtn)
        ) {
            deckUndoBtn?.focus({ preventScroll: true });
        }
        if (deckNopeBtn) deckNopeBtn.disabled = empty;
        if (deckLikeBtn) deckLikeBtn.disabled = empty;
    }

    function syncCardControls(card, visible, active, peeking = false) {
        const id = card.dataset.cardId;
        const pin = pinBtnById.get(id);
        const peek = peekById.get(id);
        const focus = document.activeElement;
        if (
            (!visible && card.contains(focus)) ||
            (!active && focus === pin) ||
            (!peeking && focus === peek)
        ) {
            stage.focus({ preventScroll: true });
        }
        card.inert = !visible;
        if (pin) pin.inert = !active || !visible;
        if (peek) peek.hidden = !peeking || !visible;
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
                ? wrapCard(Math.round(pos))
                : clamp(Math.round(pos), 0, cardCount - 1);

        let activePose = null;
        for (let i = 0; i < cardCount; i++) {
            const card = cards[i];
            const id = card.dataset.cardId;
            let diff = i - pos;
            if (preset === "cylinder") {
                diff = wrapCard(diff + halfN) - halfN;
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
            syncCardControls(card, pose.visible, isActive);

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
                ? wrapCard(pos) * (500 / (cardCount - 1))
                : clamp(pos, 0, cardCount - 1) * (500 / (cardCount - 1));
        if (scrubInput && document.activeElement !== scrubInput) {
            scrubInput.value = String(Math.round(clamp(normalizedScrub, 0, 500)));
        }
        const displayPos = preset === "cylinder" ? wrapCard(pos) : clamp(pos, 0, cardCount - 1);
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
            overlayEl.textContent = `${meta.label} · ${reduced ? "Reduced motion" : `perspective ${meta.perspectivePx}px`} · ${shading()}`;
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

            const evalCard =
                depth < 0
                    ? null
                    : evaluateDeckCard(depth, i, {
                          dragX: deckSpringX.value,
                          dragY: deckSpringY.value,
                          cardW,
                          cardH,
                          visibleDepth: deckState.config.visibleDepth,
                          reducedMotion: reduced,
                      });

            card.dataset.active = String(depth === 0);
            card.dataset.deckDepth = String(depth);

            syncCardControls(card, Boolean(evalCard?.visible), depth === 0, depth > 0);
            if (!evalCard?.visible) {
                card.style.visibility = "hidden";
                card.style.opacity = "0";
                card.style.pointerEvents = "none";
                card.style.zIndex = "0";
                if (stamp) {
                    stamp.style.opacity = "0";
                    stamp.textContent = "";
                    stamp.dataset.stamp = "";
                }
                continue;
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
                dir === "LEFT" ? "Nope (left)" : dir === "RIGHT" ? "Like (right)" : "Super (up)";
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
        const targetY = direction === "UP" ? -(stageH + cardH * 0.8) : deckSpringY.value * 1.1;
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
        clearTimeout(spatialWheelTimer);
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
                wrapCard(Math.round(spatialSpring.value / SPATIAL_SCALE)),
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
                deckSpringX.value = prevDir === "LEFT" ? -170 : prevDir === "RIGHT" ? 170 : 0;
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
            const nextPos = preset === "cylinder" ? rawPos : clamp(rawPos, -0.35, cardCount - 0.65);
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
                const dist = Math.hypot(event.clientX - ptr.startX, event.clientY - ptr.startY);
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

    stage.addEventListener("lostpointercapture", (event) => endStagePointer(event, true));

    for (const [id, peek] of peekById) {
        peek?.addEventListener("click", (event) => {
            // Captured pointer taps already promote on release after the drag check.
            if (event.detail === 0 && preset === "deck" && !peek.hidden) {
                promotePeekCard(id, { restoreFocus: true });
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

    reducedMotionCtrl.subscribe((reduced) => {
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
