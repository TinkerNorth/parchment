// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { test } from "node:test";

test("Next loads the spatial stage and twin tabs up front and groups the other controllers into two imports", async () => {
    const script = readFileSync(new URL("../src/scripts/demos-next.js", import.meta.url), "utf8");
    const lazy = [...script.matchAll(/import\("(.+?)"\)/g)].map((match) => match[1]);
    assert.deepEqual(lazy.sort(), ["./labs/m3-carousel-lab.js", "./labs/modern.js"]);
    assert.match(script, /from "\.\/labs\/spatial-3d-lab\.js"/);
    assert.match(script, /from "\.\/labs\/twin-tabs\.js"/);
    const modern = await import("../src/scripts/labs/modern.js");
    for (const lab of [
        "spatial-3d",
        "m3-carousel",
        "pinch-zoom",
        "drag-lasso",
        "foldable-hinge",
        "prepend-anchor",
        "collapsing-chrome",
        "million-rows",
        "depth-parallax",
        "tv-focus",
    ]) {
        const source = readFileSync(
            new URL(`../src/scripts/labs/${lab}-lab.js`, import.meta.url),
            "utf8",
        );
        assert.match(source, /export default function mount/, lab);
        assert.doesNotMatch(source, /\b(?:tile|fab|card)\.tabIndex\s*=/, lab);
        assert.ok(script.includes(`"lab-${lab}"`), lab);
        if (lab !== "spatial-3d" && lab !== "m3-carousel") {
            const controller = await import(`../src/scripts/labs/${lab}-lab.js`);
            assert.ok(Object.values(modern).includes(controller.default), lab);
        }
    }
});

function labFixture({ hash = "", observer = true, focused = false } = {}) {
    const section = Object.assign(new EventTarget(), {
        dataset: {},
        id: "lab-example",
        closest: (selector) => (selector.includes("button") ? section : null),
        contains: (node) => node === section,
    });
    const env = Object.assign(new EventTarget(), {
        location: { hash },
        document: {
            activeElement: focused ? section : null,
            getElementById: (id) => (id === section.id ? section : null),
        },
    });
    const root = { querySelector: (selector) => (selector === "#lab-example" ? section : null) };
    const observed = new Set();
    let onIntersect;
    if (observer) {
        env.IntersectionObserver = class {
            constructor(callback) {
                onIntersect = callback;
            }
            observe(node) {
                observed.add(node);
            }
            unobserve(node) {
                observed.delete(node);
            }
        };
    }
    return {
        root,
        env,
        section,
        observed,
        intersect: (isIntersecting) => onIntersect([{ target: section, isIntersecting }]),
    };
}

test("Intersection, focus and rapid input share one in-flight import and deliver each action once", async () => {
    const { observeLabs } = await import("../src/scripts/labs/lazy.js");
    const { root, section, observed, intersect, env } = labFixture();
    const module = Promise.withResolvers();
    const ready = Promise.withResolvers();
    const calls = [];
    observeLabs(
        root,
        {
            "lab-example": () => {
                calls.push("load");
                return module.promise;
            },
        },
        {},
        env,
    );
    intersect(false);
    assert.ok(observed.has(section));
    assert.deepEqual(calls, []);
    section.dispatchEvent(new Event("focusin"));
    intersect(true);
    section.dispatchEvent(new Event("click"));
    section.value = "42";
    section.dispatchEvent(new Event("input"));
    assert.deepEqual(calls, ["load"]);
    module.resolve((element) => {
        calls.push("mount");
        element.value = "0";
        element.addEventListener("click", () => calls.push("click"));
        element.addEventListener("input", () => {
            calls.push(element.value);
            ready.resolve();
        });
    });
    await ready.promise;
    assert.equal(section.dataset.labReady, "true");
    assert.equal(observed.size, 0);
    section.dispatchEvent(new Event("click"));
    intersect(true);
    assert.deepEqual(calls, ["load", "mount", "click", "42", "click"]);
});

test("A matching fragment, restored focus, or missing observer loads a lab without waiting for scroll", async () => {
    const { observeLabs } = await import("../src/scripts/labs/lazy.js");
    for (const options of [{ hash: "#lab-example" }, { focused: true }, { observer: false }]) {
        const { root, section, env } = labFixture(options);
        const mounts = [];
        observeLabs(root, { "lab-example": async () => (el) => mounts.push(el) }, {}, env);
        await Promise.resolve();
        assert.deepEqual(mounts, [section]);
    }
});

test("Changing the fragment or scrolling into the viewport hydrates only once", async () => {
    const { observeLabs } = await import("../src/scripts/labs/lazy.js");
    for (const action of ["fragment", "intersection"]) {
        const { root, env, intersect } = labFixture({ hash: "#unrelated" });
        let mounted = 0;
        observeLabs(root, { "lab-example": async () => () => mounted++ }, {}, env);
        await Promise.resolve();
        assert.equal(mounted, 0);
        if (action === "fragment") {
            env.location.hash = "#lab-example";
            env.dispatchEvent(new Event("hashchange"));
        } else {
            intersect(true);
        }
        await Promise.resolve();
        assert.equal(mounted, 1);
        env.location.hash = "#lab-example";
        env.dispatchEvent(new Event("hashchange"));
        intersect(true);
        await Promise.resolve();
        assert.equal(mounted, 1);
    }
});

test("TV arrow keys remember the last card per rail and align unscaled bounds without motion", async () => {
    const { default: mountTv } = await import("../src/scripts/labs/tv-focus-lab.js");
    const { createReducedMotionController } = await import("../src/scripts/lab-runtime.js");
    const reducedMotionCtrl = createReducedMotionController(null, null);
    reducedMotionCtrl.setReduced(true);
    const doc = { activeElement: null };
    function button(name, offsetLeft) {
        const attrs = new Map([["aria-label", name]]);
        const element = Object.assign(new EventTarget(), {
            offsetLeft,
            focus() {
                doc.activeElement = element;
                element.dispatchEvent(new Event("focus"));
            },
            getAttribute: (key) => attrs.get(key),
            setAttribute: (key, value) => attrs.set(key, value),
            removeAttribute: (key) => attrs.delete(key),
        });
        return element;
    }
    function rail(name) {
        const cards = [button("First", 0), button("Middle", 200), button("Last", 400)];
        return {
            cards,
            clientWidth: 300,
            scrollWidth: 600,
            getAttribute: () => name,
            querySelectorAll: () => cards,
            scrollTo(opts) {
                this.scroll = opts;
            },
        };
    }
    const rails = [rail("A"), rail("B")];
    const direction = Object.assign(new EventTarget(), { dataset: { tvDirection: "up" } });
    const status = {};
    let resize;
    doc.defaultView = {
        ResizeObserver: class {
            constructor(callback) {
                resize = callback;
            }
            observe() {}
        },
    };
    const section = {
        ownerDocument: doc,
        querySelectorAll: (selector) => (selector === "[data-tv-rail]" ? rails : [direction]),
        querySelector: (selector) => (selector === "[data-tv-status]" ? status : null),
    };
    mountTv(section, { reducedMotionCtrl });
    const [first, middle, last] = rails[0].cards;
    first.focus();
    function press(key, modifiers = {}) {
        const event = Object.assign(new Event("keydown", { cancelable: true }), {
            key,
            ...modifiers,
        });
        doc.activeElement.dispatchEvent(event);
        return event.defaultPrevented;
    }
    assert.ok(!press("ArrowRight", { metaKey: true }));
    assert.ok(!press("Tab"));
    assert.ok(press("ArrowRight"));
    assert.equal(doc.activeElement, middle);
    assert.deepEqual(rails[0].scroll, { left: 152, behavior: "instant" });
    assert.equal(first.tabIndex, -1);
    assert.equal(middle.tabIndex, 0);
    assert.equal(middle.getAttribute("aria-current"), "true");
    press("ArrowDown");
    assert.equal(doc.activeElement, rails[1].cards[0]);
    press("End");
    assert.equal(doc.activeElement, rails[1].cards[2]);
    assert.equal(rails[1].scroll.left, 300);
    direction.dispatchEvent(new Event("click"));
    assert.equal(doc.activeElement, middle);
    rails[0].clientWidth = 400;
    resize();
    assert.equal(rails[0].scroll.left, 136);
    reducedMotionCtrl.setReduced(false);
    press("ArrowRight");
    assert.equal(doc.activeElement, last);
    assert.equal(rails[0].scroll.behavior, "smooth");
    press("ArrowRight");
    assert.equal(doc.activeElement, last);
    press("ArrowDown");
    assert.equal(doc.activeElement, rails[1].cards[2]);
    press("Home");
    assert.equal(doc.activeElement, rails[1].cards[0]);
    first.dispatchEvent(new Event("click"));
    assert.equal(doc.activeElement, first);
    assert.match(status.textContent, /First/);
    const tabStops = rails.flatMap((r) => r.cards).filter((el) => el.tabIndex === 0);
    assert.deepEqual(tabStops, [first]);
});

test("Only lab navigation keys and custom scrolling are intercepted while loading", async () => {
    const { observeLabs } = await import("../src/scripts/labs/lazy.js");
    const { root, section, env } = labFixture();
    section.closest = (selector) => (selector.includes("[data-million-viewport]") ? section : null);
    const calls = [];
    const module = Promise.withResolvers();
    observeLabs(root, { "lab-example": () => module.promise }, {}, env);
    function send(type, options) {
        const event = Object.assign(new Event(type, { cancelable: true }), options);
        section.dispatchEvent(event);
        return event.defaultPrevented;
    }
    assert.ok(!send("keydown", { key: "Tab" }));
    assert.ok(!send("keydown", { key: "ArrowUp", altKey: true }));
    assert.ok(!send("wheel", { deltaY: 0 }));
    assert.ok(send("keydown", { key: "PageDown" }));
    assert.ok(send("wheel", { deltaY: 60 }));
    module.resolve((el) => {
        el.addEventListener("keydown", (event) => calls.push(event.key));
        el.addEventListener("wheel", (event) => calls.push(event.deltaY));
    });
    await module.promise;
    assert.deepEqual(calls, ["PageDown", 60]);
});
