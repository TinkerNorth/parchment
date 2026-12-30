// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

import { createIndicator } from "./carousel-indicator.js";
import { stepCriticallyDampedSpring } from "../lab-runtime.js";
import { artwork } from "../../lib/artwork.mjs";
import { PRINTS, clamp } from "../../lib/lab.mjs";
import {
    CAROUSEL_PRESET_META,
    INDICATOR_STYLE_META,
    createAutoPlayState,
    createCarouselGeometry,
    floorMod,
    stepAutoPlay,
} from "../../lib/carousel-math.mjs";

export default function mountM3Carousel(section, { scheduler, reducedMotionCtrl }) {
    const stage = section.querySelector("[data-carousel-stage]");
    const indicatorCanvas = section.querySelector("[data-carousel-indicator]");
    const presetBtns = [...section.querySelectorAll("[data-carousel-preset]")];
    const toggleBtns = [...section.querySelectorAll("[data-carousel-toggle]")];
    const indicatorBtns = [...section.querySelectorAll("[data-indicator-style]")];
    const parallaxInput = section.querySelector("#carousel-parallax");
    const parallaxOut = section.querySelector("#carousel-parallax-out");
    const scrubInput = section.querySelector("#carousel-scrub");
    const scrubOut = section.querySelector("#carousel-scrub-out");
    const overlayEl = section.querySelector("[data-carousel-overlay]");
    const statusEl = section.querySelector("[data-carousel-status]");
    const metricPreset = section.querySelector('[data-carousel-metric="preset"]');
    const metricActive = section.querySelector('[data-carousel-metric="active"]');
    const metricMask = section.querySelector('[data-carousel-metric="mask"]');
    const metricAutoPlay = section.querySelector('[data-carousel-metric="autoplay"]');

    if (!stage || !indicatorCanvas) return;
    stage.dataset.hydrated = "true";

    const cardPool = [...stage.querySelectorAll("[data-carousel-card]")].map((el) => ({
        el,
        img: el.querySelector("img"),
        focusButton: el.querySelector("[data-carousel-focus]"),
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

        const focusButton = document.createElement("button");
        focusButton.type = "button";
        focusButton.dataset.carouselFocus = "";
        focusButton.hidden = true;
        const caption = document.createElement("figcaption");
        caption.className = "m3-carousel-caption";
        const titleEl = document.createElement("strong");
        titleEl.textContent = print.title;
        const subEl = document.createElement("span");
        subEl.textContent = print.subtitle;
        caption.append(titleEl, subEl);
        figure.append(img, focusButton, caption);
        stage.append(figure);
        return {
            el: figure,
            img,
            focusButton,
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
    let dragging = false;
    let focusInside = stage.contains(document.activeElement);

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
            keepIndex !== null ? keepIndex : Math.max(0, geom.focalPosition(scrollSpring.value));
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

    const drawIndicator = createIndicator(section, indicatorCanvas, () => ({
        ind: geom.indicatorState(scrollSpring.value),
        indicatorStyle,
        segmentProgress: autoPlayEnabled ? autoPlay.progressFraction : 0,
        circular: geom.circular,
    }));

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
            const slot = slots[i];
            const preview = tapFocus && slot && slot.maskFraction < 0.99;
            if (
                entry.focusButton === document.activeElement &&
                (!preview || slot.adapterIndex !== entry.adapterIndex)
            ) {
                stage.focus({ preventScroll: true });
            }
            entry.focusButton.hidden = !preview;
            if (!slot) {
                if (entry.el.style.display === "none") continue;
                entry.el.style.display = "none";
                entry.adapterIndex = -1;
                delete entry.el.dataset.cardIndex;
                delete entry.el.dataset.cardId;
                delete entry.el.dataset.slot;
                delete entry.el.dataset.maskFraction;
                delete entry.el.dataset.active;
                continue;
            }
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
                entry.el.dataset.cardId = item.base.id;
                entry.focusButton.setAttribute("aria-label", `Center ${item.title}`);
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
                slot.maskFraction < 0.42 ? 0 : clamp((slot.maskFraction - 0.38) / 0.35, 0, 1);
            entry.caption.style.opacity = capAlpha.toFixed(3);
        }

        const lastIndicatorDrawnCount = drawIndicator();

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
                    const curSlot = Math.round(scrollSpring.target / Math.max(1, geom.stepPx));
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
        const width = stage.clientWidth || stageW;
        const height = stage.clientHeight || stageH;
        if (width === stageW && height === stageH) return;
        stageW = width;
        stageH = height;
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
                // The same index has a numbered title and caption only in the 100-item set.
                for (const entry of cardPool) entry.adapterIndex = -1;
                let switchedToDots = false;
                if (hundredItems && (indicatorStyle === "pill" || indicatorStyle === "worm")) {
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
                b.setAttribute("aria-pressed", String(b.dataset.indicatorStyle === indicatorStyle));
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
            lastTime: event.timeStamp,
            vel: 0,
            moved: false,
            hitCard,
        };
        if (event.isTrusted) stage.setPointerCapture(event.pointerId);
        renderCarousel();
    });

    stage.addEventListener("pointermove", (event) => {
        if (drag?.id !== event.pointerId) return;
        const pos = vertical ? event.clientY : event.clientX;
        const now = event.timeStamp;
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

    function centerPreview(card) {
        if (!tapFocus || !card || !(Number(card.dataset.maskFraction) < 0.99)) return false;
        const index = Number(card.dataset.cardIndex);
        const slot = Number(card.dataset.slot);
        if (!Number.isFinite(index) || !Number.isFinite(slot)) return false;
        if (card.contains(document.activeElement)) stage.focus({ preventScroll: true });
        scrollSpring.target = geom.circular ? slot * geom.stepPx : geom.focalScroll(index);
        scrollSpring.velocity = 0;
        autoPlay.currentPage = index;
        autoPlay.elapsedMs = 0;
        autoPlay.progressFraction = 0;
        scheduler.wake("carousel-spring");
        if (statusEl) statusEl.textContent = `Tap-to-focus: centered ${itemDataAt(index).title}.`;
        wakeAutoPlayIfActive();
        return true;
    }

    stage.addEventListener("click", (event) => {
        if (event.detail === 0 && event.target.closest("[data-carousel-focus]")) {
            centerPreview(event.target.closest("[data-carousel-card]"));
        }
    });

    function endCarouselDrag(event, cancelled = false) {
        if (drag?.id !== event.pointerId) return;
        const ptr = drag;
        drag = null;
        dragging = false;

        if (!cancelled && !ptr.moved && centerPreview(ptr.hitCard)) return;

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
    stage.addEventListener("lostpointercapture", (event) => endCarouselDrag(event, true));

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

    reducedMotionCtrl.subscribe((reduced) => {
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
