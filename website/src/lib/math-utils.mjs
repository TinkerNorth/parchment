// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

/**
 * Shared finite-safe numeric helpers for Parchment interactive math modules.
 * Zero DOM dependencies.
 */

export function normalizeZero(value) {
    return value === 0 ? 0 : value;
}

export function clamp(value, min, max) {
    if (!Number.isFinite(value)) {
        return min;
    }
    return Math.max(min, Math.min(max, value));
}

export function clampUnit(value) {
    if (!Number.isFinite(value) || value <= 0) {
        return 0;
    }
    return value >= 1 ? 1 : value;
}

export function clampProgress(value) {
    if (!Number.isFinite(value)) {
        return 0;
    }
    return Math.max(-1, Math.min(1, value));
}
