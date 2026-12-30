// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

const dragSurfaces =
    "[data-carousel-stage], [data-lasso-grid], [data-depth-stage], [data-million-viewport], .pinch-viewport";

function handlesKey(event) {
    const { target, key } = event;
    if (event.altKey || event.ctrlKey || event.metaKey) return false;
    if (target.id === "million-jump-input") return key === "Enter";
    if (target.closest("[data-lasso-tile]")) return key.startsWith("Arrow");
    if (target.closest("[data-million-viewport]")) {
        return ["ArrowUp", "ArrowDown", "Home", "End", "PageUp", "PageDown"].includes(key);
    }
    if (target.closest("[data-tv-card]"))
        return key.startsWith("Arrow") || key === "Home" || key === "End";
    const carousel = target.closest("[data-carousel-stage]");
    if (!carousel) return false;
    const arrows =
        carousel.dataset.axis === "vertical"
            ? ["ArrowDown", "ArrowUp"]
            : ["ArrowLeft", "ArrowRight"];
    return arrows.includes(key) || key === "Home" || key === "End";
}

function handlesWheel(event) {
    const { target, deltaX, deltaY, ctrlKey, shiftKey } = event;
    if (target.closest(".pinch-viewport")) return ctrlKey;
    if (target.closest("[data-million-viewport]")) return deltaY !== 0;
    return (
        target.closest("[data-depth-stage]") && (shiftKey || Math.abs(deltaX) >= Math.abs(deltaY))
    );
}

// An import can finish after the first action, even with a generous observer margin.
// Retain only lab events. Native button activation already produces one click.
function waitForController(section, activate, signal) {
    const pending = [];
    const pointers = new Set();
    function capture(event) {
        const { type, target, pointerId } = event;
        if (target.closest("[data-twin-tabs], a, summary, .copy")) return;
        if (type === "click" && !target.closest("button")) return;
        if (type === "keydown" || type === "wheel") {
            if (!(type === "keydown" ? handlesKey(event) : handlesWheel(event))) return;
            event.preventDefault();
        }
        if (type === "pointerdown") {
            const surface = target.closest(dragSurfaces);
            if (!surface || event.button !== 0) return;
            pointers.add(pointerId);
            if (event.isTrusted && !surface.matches(".pinch-viewport")) {
                surface.setPointerCapture(pointerId);
            }
        } else if (type.startsWith("pointer")) {
            if (!pointers.has(pointerId)) return;
            if (type !== "pointermove") pointers.delete(pointerId);
        }
        const last = pending.at(-1);
        if (
            (type === "pointermove" || type === "input") &&
            last?.event.type === type &&
            last.target === target &&
            last.event.pointerId === pointerId
        ) {
            pending.pop();
        }
        pending.push({ event, target, value: target.value });
        activate();
    }
    section.addEventListener("focusin", activate, { signal });
    section.addEventListener("scroll", activate, { signal, capture: true });
    for (const type of [
        "click",
        "keydown",
        "input",
        "change",
        "pointerdown",
        "pointermove",
        "pointerup",
        "pointercancel",
        "wheel",
    ]) {
        section.addEventListener(type, capture, { signal, capture: true });
    }
    return () => {
        for (const { event, target, value } of pending) {
            if (!section.contains(target)) continue;
            if (event.type === "input" || event.type === "change") target.value = value;
            target.dispatchEvent(event);
        }
    };
}

export function observeLabs(root, loaders, runtime, env = window) {
    const waiting = new Map();
    const observer = env.IntersectionObserver
        ? new env.IntersectionObserver(
              (entries) => {
                  for (const entry of entries) {
                      if (entry.isIntersecting) waiting.get(entry.target)?.();
                  }
              },
              { rootMargin: "400px" },
          )
        : null;

    function followFragment() {
        let id = env.location.hash.slice(1);
        if (!id) return;
        try {
            id = decodeURIComponent(id);
        } catch {
            return;
        }
        const target = env.document.getElementById(id);
        for (const [section, activate] of waiting) {
            if (
                section.contains(target) ||
                (id === "lab-modern-interactions" && section.id === "lab-pinch-zoom")
            ) {
                activate();
            }
        }
    }

    for (const [id, load] of Object.entries(loaders)) {
        const section = root.querySelector("#" + id);
        if (!section) continue;
        const listeners = new AbortController();
        const replay = waitForController(section, activate, listeners.signal);

        async function activate() {
            if (!waiting.delete(section)) return;
            observer?.unobserve(section);
            let mount;
            try {
                mount = await load();
            } catch {
                const status = section.querySelector('[role="status"]');
                if (status)
                    status.textContent = "Could not load this lab. Reload the page to try again.";
                return;
            } finally {
                listeners.abort();
                if (!waiting.size) env.removeEventListener("hashchange", followFragment);
            }
            mount(section, runtime);
            section.dataset.labReady = "true";
            replay();
        }
        waiting.set(section, activate);
        if (!observer || section.contains(env.document.activeElement)) activate();
        else observer.observe(section);
    }
    if (waiting.size) {
        env.addEventListener("hashchange", followFragment);
        followFragment();
    }
}
