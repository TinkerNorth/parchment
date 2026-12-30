// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

import { stepCriticallyDampedSpring } from "../lab-runtime.js";
import { clamp } from "../../lib/lab.mjs";
import { createChromeState, snapChromeTarget, stepChromeScroll } from "../../lib/modern-lab.mjs";

export default function mountCollapsingChrome(section, { scheduler, reducedMotionCtrl }) {
    const wrap = section.querySelector(".chrome-viewport-wrap");
    const hero = section.querySelector("[data-chrome-hero]");
    const heroImg = hero?.querySelector("img") || null;
    const viewport = section.querySelector("[data-chrome-viewport]");
    const fab = section.querySelector("[data-chrome-fab]");
    const snapBtn = section.querySelector("[data-chrome-snap]");
    const jumpBtns = [...section.querySelectorAll("[data-chrome-jump]")];
    const sectionBtns = [...section.querySelectorAll("[data-chrome-section]")];
    const groups = [...section.querySelectorAll("[data-chrome-group]")];
    const metricCollapse = section.querySelector('[data-chrome-metric="collapse"]');
    const metricFab = section.querySelector('[data-chrome-metric="fab"]');
    const metricSection = section.querySelector('[data-chrome-metric="section"]');
    const statusEl = section.querySelector("[data-chrome-status]");

    if (!wrap || !hero || !viewport) return;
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
            if (hidden && document.activeElement === fab) viewport.focus({ preventScroll: true });
            fab.dataset.hidden = String(hidden);
            fab.inert = hidden;
            if (hidden) fab.setAttribute("aria-hidden", "true");
            else fab.removeAttribute("aria-hidden");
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
            clearTimeout(snapTimer);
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

    reducedMotionCtrl.subscribe(renderChrome);
    chromeState = stepChromeScroll(chromeState, viewport.scrollTop);
    renderChrome();
}
