// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

/**
 * Pure 1:1 math port of Parchment's CarouselAutoPlayController.java.
 * Zero DOM dependencies.
 */

import { clampUnit } from "../math-utils.mjs";

/**
 * Creates a mutable auto-play timer state matching CarouselAutoPlayController.java.
 *
 * @param {object} [opts]
 * @param {number} [opts.intervalMs=4000]
 * @param {number} [opts.resumeDelayMs=1500]
 * @param {"wrap"|"pingPong"|"stop"} [opts.loopMode="wrap"]
 * @param {number} [opts.initialPage=0]
 */
export function createAutoPlayState({
    intervalMs = 4000,
    resumeDelayMs = 1500,
    loopMode = "wrap",
    initialPage = 0,
} = {}) {
    return {
        intervalMs: Number.isFinite(intervalMs) && intervalMs > 0 ? intervalMs : 4000,
        resumeDelayMs: Number.isFinite(resumeDelayMs) && resumeDelayMs >= 0 ? resumeDelayMs : 1500,
        loopMode,
        currentPage: Math.max(0, Math.trunc(initialPage)),
        direction: 1,
        elapsedMs: 0,
        resumeRemainingMs: 0,
        stoppedAtEnd: false,
        progressFraction: 0,
    };
}

function computeNextAutoPlayPage(state, pageCount) {
    const current = state.currentPage;
    switch (state.loopMode) {
        case "pingPong":
            if (state.direction >= 0) {
                if (current + 1 < pageCount) {
                    return current + 1;
                }
                state.direction = -1;
                return current - 1;
            }
            if (current - 1 >= 0) {
                return current - 1;
            }
            state.direction = 1;
            return current + 1;
        case "stop":
            return current + 1 < pageCount ? current + 1 : -1;
        case "wrap":
        default:
            return (current + 1) % pageCount;
    }
}

/**
 * Advances auto-play dwell timing by `dtMs`.
 * Freezes cleanly on `paused`, `reducedMotion`, or `touchPaused`, and honors `resumeDelayMs`.
 *
 * @returns {{ progressFraction: number, advanceTo: number | null, currentPage: number, running: boolean }}
 */
export function stepAutoPlay(
    state,
    dtMs,
    { paused = false, reducedMotion = false, pageCount = 0, touchPaused = false } = {},
) {
    const safeCount = Math.max(0, Number.isFinite(pageCount) ? Math.trunc(pageCount) : 0);
    if (safeCount <= 1) {
        state.elapsedMs = 0;
        state.progressFraction = 0;
        return {
            progressFraction: 0,
            advanceTo: null,
            currentPage: state.currentPage,
            running: false,
        };
    }

    state.currentPage = Math.max(0, Math.min(safeCount - 1, state.currentPage));

    if (touchPaused) {
        state.elapsedMs = 0;
        state.progressFraction = 0;
        state.resumeRemainingMs = state.resumeDelayMs;
        return {
            progressFraction: 0,
            advanceTo: null,
            currentPage: state.currentPage,
            running: false,
        };
    }

    if (paused || reducedMotion || state.stoppedAtEnd) {
        return {
            progressFraction: state.progressFraction,
            advanceTo: null,
            currentPage: state.currentPage,
            running: false,
        };
    }

    let dt = Number.isFinite(dtMs) && dtMs > 0 ? dtMs : 0;
    if (state.resumeRemainingMs > 0) {
        if (dt < state.resumeRemainingMs) {
            state.resumeRemainingMs -= dt;
            return {
                progressFraction: 0,
                advanceTo: null,
                currentPage: state.currentPage,
                running: false,
            };
        }
        dt -= state.resumeRemainingMs;
        state.resumeRemainingMs = 0;
    }

    state.elapsedMs += dt;
    if (state.elapsedMs >= state.intervalMs) {
        const next = computeNextAutoPlayPage(state, safeCount);
        if (next < 0) {
            state.stoppedAtEnd = true;
            state.elapsedMs = state.intervalMs;
            state.progressFraction = 1;
            return {
                progressFraction: 1,
                advanceTo: null,
                currentPage: state.currentPage,
                running: false,
            };
        }
        state.currentPage = next;
        state.elapsedMs = 0;
        state.progressFraction = 0;
        return {
            progressFraction: 0,
            advanceTo: next,
            currentPage: next,
            running: true,
        };
    }

    state.progressFraction = clampUnit(state.elapsedMs / state.intervalMs);
    return {
        progressFraction: state.progressFraction,
        advanceTo: null,
        currentPage: state.currentPage,
        running: true,
    };
}
