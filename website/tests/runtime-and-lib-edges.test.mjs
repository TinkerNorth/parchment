// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

import assert from "node:assert/strict";
import { describe, it } from "node:test";

import { artwork, prints } from "../src/lib/artwork.mjs";
import { descriptionFor, summaryFor, titleFor } from "../src/lib/content.mjs";
import { fontStyles } from "../src/lib/fonts.mjs";
import {
    adaptiveMetrics,
    computeJustifiedLayout,
    computeMasonryLayout,
    parallaxOffsets,
    removeItemWithSnapshot,
    reorderItem,
    restoreRemovedItem,
    settlePaging,
    settleSnap,
} from "../src/lib/lab.mjs";
import {
    createFrameScheduler,
    createReducedMotionController,
    stepCriticallyDampedSpring,
} from "../src/scripts/lab-runtime.js";
import { observeLabs } from "../src/scripts/labs/lazy.js";
import mountTvFocus from "../src/scripts/labs/tv-focus-lab.js";

describe("artwork.mjs, fonts.mjs, and content.mjs helpers", () => {
    it("emits responsive artwork descriptors for mosaic and explicit crop shapes", () => {
        assert.ok(prints.length >= 6);
        const heroLead = artwork("light", "mosaic", 0);
        assert.ok(heroLead.height > heroLead.width);
        assert.match(heroLead.src, /\/assets\/light-portrait-/);
        assert.ok(heroLead.srcset.includes("w"));

        const heroSide = artwork("arch", "mosaic", 1);
        assert.ok(heroSide.width > heroSide.height);
        assert.match(heroSide.src, /\/assets\/arch-landscape-/);

        const adaptive = artwork("wharf", "adaptive");
        assert.match(adaptive.src, /\/assets\/wharf-adaptive-/);
    });

    it("emits @font-face declarations for Inter and Mono families", () => {
        assert.match(fontStyles, /font-family:Inter/);
        assert.match(fontStyles, /font-family:Mono/);
        assert.match(fontStyles, /Inter Fallback/);
    });

    it("maps page kinds to track-aware titles, summaries, and descriptions", () => {
        assert.equal(titleFor("demos"), "Motion lab");
        assert.equal(titleFor("guides"), "Guides");
        assert.match(summaryFor({ kind: "demos", next: false }), /Compare Parchment snap/);
        assert.match(summaryFor({ kind: "demos", next: true }), /Explore 3D spatial motion/);
        assert.equal(summaryFor({ kind: "guides", description: "Custom" }), "Custom");
        assert.match(summaryFor({ kind: "unknown" }), /Use Parchment/);
        assert.match(descriptionFor({ kind: "demos", next: true }), /preview\./);
        assert.doesNotMatch(descriptionFor({ kind: "demos", next: false }), /preview\./);
    });
});

describe("lab.mjs edge cases", () => {
    it("handles empty counts, non-finite inputs, wide single justified items, and invalid list mutations", () => {
        assert.equal(settleSnap(2, 1, 0), 0);
        assert.equal(settlePaging(2, 1, 0), 0);
        assert.equal(parallaxOffsets(NaN).fgPx, 0);
        assert.equal(adaptiveMetrics(NaN).width, 416);

        const emptyMasonry = computeMasonryLayout([], 400, 2, 8);
        assert.equal(emptyMasonry.totalHeight, 0);
        assert.deepEqual(emptyMasonry.items, []);

        // Wide single item where nextHeight <= target on first item in row,
        // plus pair where adding second item makes height further from target (prevDiff < nextDiff)
        const justified = computeJustifiedLayout(
            [
                { id: "pano", ratio: 5 },
                { id: "mid", ratio: 2.8 },
                { id: "wide", ratio: 5 },
            ],
            320,
            100,
            8,
        );
        assert.equal(justified.rows[0].items.length, 1);
        assert.equal(justified.rows[0].completed, true);
        assert.equal(justified.rows.length, 3);
        assert.equal(justified.rows[1].items.length, 1);
        assert.equal(justified.rows[2].items.length, 1);

        const list = [{ id: 1 }, { id: 2 }];
        assert.deepEqual(reorderItem(list, -1, 1), list);
        assert.deepEqual(reorderItem(list, 1, 1), list);
        assert.deepEqual(removeItemWithSnapshot(list, 5), { items: list, removed: null });
        assert.deepEqual(restoreRemovedItem(list, null), { items: list, index: -1 });
    });
});

describe("lab-runtime.js edge cases", () => {
    it("handles spring invalid inputs, timeout scheduler fallback, and reduced-motion lifecycle", async () => {
        const sBad = { value: NaN, target: NaN, velocity: NaN };
        assert.equal(stepCriticallyDampedSpring(sBad, 0.016, 0), false);
        assert.equal(sBad.value, 0);

        const sZeroDt = { value: 100, target: 0, velocity: 0 };
        assert.equal(stepCriticallyDampedSpring(sZeroDt, 0, 240), true);
        assert.equal(stepCriticallyDampedSpring(sZeroDt, -0.01, 240), true);

        // Fallback setTimeout/clearTimeout when requestAnimationFrame is unavailable
        const sched = createFrameScheduler({});
        let ticks = 0;
        const unreg = sched.register("fallback", () => {
            ticks++;
            return false;
        });
        assert.equal(sched.isRunning(), true);
        sched.stop();
        assert.equal(sched.isRunning(), false);
        unreg();

        // Scheduler with manual rAF covering wake(), unregister(), and self-unregistering task
        const pending = new Map();
        let nextId = 1;
        const env = {
            requestAnimationFrame(cb) {
                const id = nextId++;
                pending.set(id, cb);
                return id;
            },
            cancelAnimationFrame(id) {
                pending.delete(id);
            },
        };
        const rafSched = createFrameScheduler(env);
        let ran = 0;
        rafSched.register(
            "a",
            () => {
                ran++;
                rafSched.unregister("b");
                return false;
            },
            { start: false },
        );
        rafSched.register(
            "b",
            () => {
                ran += 10;
                return false;
            },
            { start: false },
        );
        // wake unknown name is a safe no-op
        rafSched.wake("missing");
        assert.equal(rafSched.isRunning(), false);
        // wake() with no args wakes all registered tasks
        rafSched.wake();
        assert.equal(rafSched.activeCount(), 2);
        const [[firstId, firstCb]] = [...pending.entries()];
        pending.delete(firstId);
        firstCb(NaN);
        assert.equal(ran, 1);
        assert.equal(rafSched.activeCount(), 0);
        // unregister last active task cancels queued rAF
        rafSched.register("c", () => true);
        assert.equal(rafSched.isRunning(), true);
        rafSched.unregister("c");
        assert.equal(rafSched.isRunning(), false);
        assert.equal(pending.size, 0);

        // Reduced-motion controller with legacy MediaQueryList (addListener/removeListener) & setAttribute root
        const attrs = new Map();
        const rootEl = { setAttribute: (k, v) => attrs.set(k, v) };
        const toggleBtn = Object.assign(new EventTarget(), {
            setAttribute: (k, v) => attrs.set("btn:" + k, v),
        });
        let legacyListener = null;
        const mql = {
            matches: false,
            addListener(fn) {
                legacyListener = fn;
            },
            removeListener(fn) {
                if (legacyListener === fn) legacyListener = null;
            },
        };
        const ctrl = createReducedMotionController(rootEl, toggleBtn, {
            matchMedia: () => mql,
        });
        assert.equal(attrs.get("data-reduced-motion"), "false");
        assert.equal(ctrl.toggle(), true);
        assert.equal(attrs.get("btn:aria-pressed"), "true");
        toggleBtn.dispatchEvent(new Event("click"));
        assert.equal(ctrl.isReduced(), false);
        legacyListener({ matches: true });
        assert.equal(ctrl.isReduced(), true);
        ctrl.destroy();
        assert.equal(legacyListener, null);
    });
});

describe("lazy.js and tv-focus-lab.js edge branches", () => {
    it("handles key/wheel filters, pointer capture/coalescing, hash decoding, and load failure", async () => {
        const status = { textContent: "" };
        let captured = [];
        const carousel = {
            dataset: { axis: "vertical" },
            matches: () => false,
            setPointerCapture: (id) => captured.push(id),
        };
        const depth = {
            matches: () => false,
            setPointerCapture: (id) => captured.push(id),
        };
        const pinch = {
            matches: (sel) => sel === ".pinch-viewport",
            setPointerCapture: (id) => captured.push(id),
        };

        function makeSection(id, closestMap) {
            return Object.assign(new EventTarget(), {
                id,
                dataset: {},
                value: "",
                closest: (sel) => closestMap(sel),
                contains: (node) => (node === null || node === undefined ? false : node.id === id),
                querySelector: (sel) => (sel === '[role="status"]' ? status : null),
            });
        }

        const s1 = makeSection("lab-pinch-zoom", (sel) => {
            if (sel.includes("[data-carousel-stage]")) return carousel;
            if (sel.includes("[data-depth-stage]")) return depth;
            if (sel.includes(".pinch-viewport")) return pinch;
            if (sel.includes("[data-lasso-tile]")) return s1;
            if (sel.includes("[data-tv-card]")) return s1;
            return null;
        });
        const sFail = makeSection("lab-fail", () => null);
        const env = Object.assign(new EventTarget(), {
            location: { hash: "#%E0%A4%A" }, // malformed percent-encoding ignored cleanly
            document: {
                activeElement: null,
                getElementById: () => null,
            },
            IntersectionObserver: class {
                observe() {}
                unobserve() {}
            },
        });
        const root = {
            querySelector: (sel) =>
                sel === "#lab-pinch-zoom" ? s1 : sel === "#lab-fail" ? sFail : null,
        };

        const d1 = Promise.withResolvers();
        observeLabs(
            root,
            {
                "lab-missing": async () => () => {},
                "lab-pinch-zoom": () => d1.promise,
                "lab-fail": async () => {
                    throw new Error("network boom");
                },
            },
            {},
            env,
        );

        // Ignored elements (links/tabs) and non-button click
        const ignoredTarget = Object.assign(new EventTarget(), {
            closest: (sel) => (sel.includes("a") ? {} : null),
        });
        const nonBtnClick = new Event("click", { cancelable: true });
        Object.defineProperty(nonBtnClick, "target", { value: ignoredTarget });
        s1.dispatchEvent(nonBtnClick);

        // Key filtering across lasso, tv-card, million-jump-input, vertical & horizontal carousel
        function dispatchTo(section, type, props, targetOverride) {
            const ev = Object.assign(new Event(type, { cancelable: true }), props);
            if (targetOverride) {
                Object.defineProperty(ev, "target", { value: targetOverride });
            }
            section.dispatchEvent(ev);
            return ev.defaultPrevented;
        }

        const jumpTarget = {
            id: "million-jump-input",
            closest: () => null,
            dispatchEvent: () => {},
        };
        assert.equal(dispatchTo(s1, "keydown", { key: "Enter" }, jumpTarget), true);
        assert.equal(dispatchTo(s1, "keydown", { key: "a" }, jumpTarget), false);

        const tvTarget = {
            closest: (sel) => (sel.includes("[data-tv-card]") ? {} : null),
            dispatchEvent: () => {},
        };
        assert.equal(dispatchTo(s1, "keydown", { key: "Home" }, tvTarget), true);

        const vCarTarget = {
            closest: (sel) => (sel.includes("[data-carousel-stage]") ? carousel : null),
            dispatchEvent: () => {},
        };
        assert.equal(dispatchTo(s1, "keydown", { key: "ArrowDown" }, vCarTarget), true);
        carousel.dataset.axis = "horizontal";
        assert.equal(dispatchTo(s1, "keydown", { key: "ArrowRight" }, vCarTarget), true);

        // Wheel filtering for pinch-viewport and depth-stage
        const pinchTarget = {
            closest: (sel) => (sel.includes(".pinch-viewport") ? pinch : null),
            dispatchEvent: () => {},
        };
        assert.equal(dispatchTo(s1, "wheel", { ctrlKey: true, deltaY: 10 }, pinchTarget), true);
        const depthTarget = {
            closest: (sel) => (sel.includes("[data-depth-stage]") ? depth : null),
            dispatchEvent: () => {},
        };
        assert.equal(
            dispatchTo(s1, "wheel", { shiftKey: true, deltaX: 0, deltaY: 10 }, depthTarget),
            true,
        );

        // Pointer lifecycle: non-primary button ignored, primary pointerdown + coalesced pointermove + pointerup
        const dragTarget = {
            closest: (sel) => (sel.includes("[data-depth-stage]") ? depth : null),
            dispatchEvent: () => {},
        };
        dispatchTo(s1, "pointerdown", { button: 2, pointerId: 1 }, dragTarget);
        dispatchTo(s1, "pointermove", { pointerId: 99 }, dragTarget); // untracked pointer ignored
        dispatchTo(s1, "pointerdown", { button: 0, pointerId: 7 }, dragTarget);
        dispatchTo(s1, "pointermove", { pointerId: 7 }, dragTarget);
        dispatchTo(s1, "pointermove", { pointerId: 7 }, dragTarget); // coalesced
        dispatchTo(s1, "pointerup", { pointerId: 7 }, dragTarget);

        // #lab-modern-interactions hash triggers #lab-pinch-zoom
        env.location.hash = "#lab-modern-interactions";
        env.dispatchEvent(new Event("hashchange"));

        // Trigger load failure on lab-fail via focusin
        sFail.dispatchEvent(new Event("focusin"));
        d1.resolve(() => {});
        await Promise.resolve();
        await Promise.resolve();
        assert.match(status.textContent, /Could not load this lab/);
    });

    it("covers tv-focus-lab empty rails, pre-focused card, metrics, mousedown, and ArrowLeft", () => {
        const reducedMotionCtrl = createReducedMotionController(null, null);
        // Empty rails exits cleanly
        mountTvFocus(
            {
                ownerDocument: { activeElement: null },
                querySelector: () => null,
                querySelectorAll: () => [],
            },
            { reducedMotionCtrl },
        );

        const doc = { activeElement: null };
        function makeCard(label, offsetLeft) {
            const attrs = new Map([["aria-label", label]]);
            const el = Object.assign(new EventTarget(), {
                offsetLeft,
                focus() {
                    doc.activeElement = el;
                    el.dispatchEvent(new Event("focus"));
                },
                getAttribute: (k) => attrs.get(k),
                setAttribute: (k, v) => attrs.set(k, v),
                removeAttribute: (k) => attrs.delete(k),
            });
            return el;
        }
        const cards = [makeCard("One", 0), makeCard("Two", 200)];
        doc.activeElement = cards[1];
        const rail = {
            clientWidth: 300,
            scrollWidth: 600,
            getAttribute: () => "Shelf",
            querySelectorAll: () => cards,
            scrollTo(opts) {
                this.lastScroll = opts;
            },
        };
        const railMetric = { textContent: "" };
        const cardMetric = { textContent: "" };
        doc.defaultView = {
            ResizeObserver: class {
                observe() {}
            },
        };
        mountTvFocus(
            {
                ownerDocument: doc,
                querySelectorAll: (sel) => (sel === "[data-tv-rail]" ? [rail] : []),
                querySelector: (sel) =>
                    sel === '[data-tv-metric="rail"]'
                        ? railMetric
                        : sel === '[data-tv-metric="card"]'
                          ? cardMetric
                          : null,
            },
            { reducedMotionCtrl },
        );
        assert.match(railMetric.textContent, /Shelf/);
        assert.match(cardMetric.textContent, /2 \/ 2/);

        const md0 = Object.assign(new Event("mousedown", { cancelable: true }), { button: 0 });
        cards[0].dispatchEvent(md0);
        assert.equal(md0.defaultPrevented, true);
        const md2 = Object.assign(new Event("mousedown", { cancelable: true }), { button: 2 });
        cards[0].dispatchEvent(md2);
        assert.equal(md2.defaultPrevented, false);

        const leftEv = Object.assign(new Event("keydown", { cancelable: true }), {
            key: "ArrowLeft",
        });
        cards[1].dispatchEvent(leftEv);
        assert.equal(doc.activeElement, cards[0]);
        assert.match(cardMetric.textContent, /1 \/ 2/);
    });
});
