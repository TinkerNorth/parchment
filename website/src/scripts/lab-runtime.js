// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

/**
 * Shared browser runtime utilities for Parchment Next interactive demos:
 * - Analytical critically-damped harmonic spring solver (zero overshoot)
 * - Coalesced single requestAnimationFrame scheduler (0% CPU when idle)
 * - Reduced-motion controller syncing matchMedia + #reduced-motion-toggle
 */

const POSITION_SETTLE_EPSILON = 0.25;
const VELOCITY_SETTLE_EPSILON = 2;
const DEFAULT_FRAME_DT_SEC = 1 / 60;
const MAX_FRAME_DT_SEC = 0.05;

/**
 * Advances a critically-damped spring state using the exact closed-form analytical solution:
 *   x(t) = (x0 + (v0 + ω·x0)·t) * e^(-ω·t)
 *   v(t) = (v0 - ω·(v0 + ω·x0)·t) * e^(-ω·t)
 * where ω = sqrt(stiffness), x = value - target.
 *
 * Guarantees zero overshoot from rest and instant settle when `state.reducedMotion` is true
 * or when `|x| < 0.25 && |v| < 2`.
 *
 * Mutates `state.value` and `state.velocity` in place.
 *
 * @param {{ value: number, target?: number, velocity?: number, reducedMotion?: boolean }} state
 * @param {number} dtSec Elapsed time step in seconds
 * @param {number} [stiffness=240] Spring stiffness k (ω = sqrt(k))
 * @returns {boolean} `true` while still moving, `false` once settled at `target`
 */
export function stepCriticallyDampedSpring(state, dtSec, stiffness = 240) {
    const target = Number.isFinite(state.target) ? state.target : 0;
    const value = Number.isFinite(state.value) ? state.value : target;
    const v0 = Number.isFinite(state.velocity) ? state.velocity : 0;

    if (state.reducedMotion || !Number.isFinite(stiffness) || stiffness <= 0) {
        state.value = target;
        state.velocity = 0;
        return false;
    }

    const x0 = value - target;
    if (Math.abs(x0) < POSITION_SETTLE_EPSILON && Math.abs(v0) < VELOCITY_SETTLE_EPSILON) {
        state.value = target;
        state.velocity = 0;
        return false;
    }

    if (!Number.isFinite(dtSec) || dtSec <= 0) {
        state.value = value;
        state.velocity = v0;
        return true;
    }

    const omega = Math.sqrt(stiffness);
    const exp = Math.exp(-omega * dtSec);
    const c2 = v0 + omega * x0;
    const nextX = (x0 + c2 * dtSec) * exp;
    const nextV = (v0 - omega * c2 * dtSec) * exp;

    if (Math.abs(nextX) < POSITION_SETTLE_EPSILON && Math.abs(nextV) < VELOCITY_SETTLE_EPSILON) {
        state.value = target;
        state.velocity = 0;
        return false;
    }

    state.value = target + nextX;
    state.velocity = nextV;
    return true;
}

/**
 * Creates a coalesced single-rAF scheduler for named animation tick callbacks.
 * Stops scheduling completely (0% CPU) whenever every active task returns `false`.
 *
 * @param {object} [env=globalThis] Optional environment providing requestAnimationFrame / cancelAnimationFrame
 */
export function createFrameScheduler(env = globalThis) {
    const tasks = new Map();
    const active = new Set();
    let rafId = null;
    let lastTimeMs = null;

    function requestFrame(cb) {
        if (typeof env?.requestAnimationFrame === "function") {
            return env.requestAnimationFrame(cb);
        }
        return setTimeout(() => cb(Date.now()), 16);
    }

    function cancelFrame(id) {
        if (typeof env?.cancelAnimationFrame === "function") {
            env.cancelAnimationFrame(id);
        } else {
            clearTimeout(id);
        }
    }

    function scheduleIfNeeded() {
        if (rafId !== null || active.size === 0) {
            return;
        }
        rafId = requestFrame(onFrame);
    }

    function onFrame(nowMs) {
        rafId = null;
        const safeNow = Number.isFinite(nowMs) ? nowMs : 0;
        const dtSec =
            lastTimeMs === null
                ? DEFAULT_FRAME_DT_SEC
                : Math.max(0, Math.min(MAX_FRAME_DT_SEC, (safeNow - lastTimeMs) / 1000));
        lastTimeMs = safeNow;

        const snapshot = Array.from(active);
        for (const name of snapshot) {
            if (!active.has(name)) {
                continue;
            }
            const fn = tasks.get(name);
            if (!fn) {
                active.delete(name);
                continue;
            }
            const keepGoing = Boolean(fn(dtSec, safeNow));
            if (!keepGoing) {
                active.delete(name);
            }
        }

        if (active.size > 0) {
            scheduleIfNeeded();
        } else {
            lastTimeMs = null;
        }
    }

    function register(name, callback, { start = true } = {}) {
        tasks.set(name, callback);
        if (start) {
            active.add(name);
            scheduleIfNeeded();
        }
        return () => unregister(name);
    }

    function wake(name) {
        if (name !== undefined) {
            if (tasks.has(name)) {
                active.add(name);
                scheduleIfNeeded();
            }
            return;
        }
        for (const key of tasks.keys()) {
            active.add(key);
        }
        scheduleIfNeeded();
    }

    function unregister(name) {
        tasks.delete(name);
        active.delete(name);
        if (active.size === 0 && rafId !== null) {
            cancelFrame(rafId);
            rafId = null;
            lastTimeMs = null;
        }
    }

    function stop() {
        active.clear();
        if (rafId !== null) {
            cancelFrame(rafId);
            rafId = null;
        }
        lastTimeMs = null;
    }

    return {
        register,
        wake,
        unregister,
        stop,
        isRunning: () => rafId !== null,
        activeCount: () => active.size,
    };
}

/**
 * Syncs `matchMedia("(prefers-reduced-motion: reduce)")` and `#reduced-motion-toggle`
 * (`aria-pressed`, `rootEl.dataset.reducedMotion`), notifying registered listeners cleanly.
 *
 * @param {HTMLElement | null} rootEl Root element receiving `dataset.reducedMotion`
 * @param {HTMLElement | null} toggleBtn Toggle button receiving `aria-pressed` and click handler
 * @param {object} [env=globalThis] Optional environment providing `matchMedia`
 */
export function createReducedMotionController(rootEl, toggleBtn, env = globalThis) {
    const mql =
        typeof env?.matchMedia === "function"
            ? env.matchMedia("(prefers-reduced-motion: reduce)")
            : null;
    let systemPrefers = Boolean(mql?.matches);
    let userOverride = null;
    const listeners = new Set();

    function isReduced() {
        return userOverride !== null ? userOverride : systemPrefers;
    }

    let lastNotified = isReduced();

    function syncDom(reduced) {
        const value = reduced ? "true" : "false";
        if (rootEl) {
            if (rootEl.dataset) {
                rootEl.dataset.reducedMotion = value;
            } else if (typeof rootEl.setAttribute === "function") {
                rootEl.setAttribute("data-reduced-motion", value);
            }
        }
        if (toggleBtn && typeof toggleBtn.setAttribute === "function") {
            toggleBtn.setAttribute("aria-pressed", value);
        }
    }

    function notifyIfChanged() {
        const reduced = isReduced();
        syncDom(reduced);
        if (reduced !== lastNotified) {
            lastNotified = reduced;
            for (const listener of listeners) {
                listener(reduced);
            }
        }
    }

    function setReduced(value) {
        userOverride = Boolean(value);
        notifyIfChanged();
        return isReduced();
    }

    function toggle() {
        return setReduced(!isReduced());
    }

    function onClick() {
        toggle();
    }

    function onMediaChange(event) {
        systemPrefers = Boolean(event?.matches);
        userOverride = null;
        notifyIfChanged();
    }

    syncDom(lastNotified);

    if (toggleBtn && typeof toggleBtn.addEventListener === "function") {
        toggleBtn.addEventListener("click", onClick);
    }
    if (mql) {
        if (typeof mql.addEventListener === "function") {
            mql.addEventListener("change", onMediaChange);
        } else if (typeof mql.addListener === "function") {
            mql.addListener(onMediaChange);
        }
    }

    function subscribe(listener) {
        listeners.add(listener);
        return () => listeners.delete(listener);
    }

    function destroy() {
        if (toggleBtn && typeof toggleBtn.removeEventListener === "function") {
            toggleBtn.removeEventListener("click", onClick);
        }
        if (mql) {
            if (typeof mql.removeEventListener === "function") {
                mql.removeEventListener("change", onMediaChange);
            } else if (typeof mql.removeListener === "function") {
                mql.removeListener(onMediaChange);
            }
        }
        listeners.clear();
    }

    return {
        isReduced,
        setReduced,
        setReducedMotion: setReduced,
        toggle,
        subscribe,
        destroy,
    };
}
