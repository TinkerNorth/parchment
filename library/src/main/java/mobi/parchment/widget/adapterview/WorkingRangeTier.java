// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

/**
 * Concentric speculative preparation tiers surrounding the currently visible viewport.
 *
 * <p>Speculative tiers are scaled automatically under thermal pressure and cleared when the device
 * reaches severe thermal throttling.
 */
public enum WorkingRangeTier {
    /**
     * Outer leading speculative tier for background data fetching and worker-only preparation ahead
     * of display warmup.
     */
    PRELOAD,

    /**
     * Inner leading speculative tier for imminent items requiring display-ready preparation before
     * entering the viewport.
     */
    DISPLAY,

    /**
     * Trailing hysteresis tier behind the viewport that retains recently visible resources briefly
     * to absorb scroll reversals without thrashing.
     */
    TRAILING
}
