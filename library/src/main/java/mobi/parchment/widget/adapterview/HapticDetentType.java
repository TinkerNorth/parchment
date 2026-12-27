// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

/** Semantic categories of tactile haptic detents emitted by Parchment interactions. */
public enum HapticDetentType {
    /** Discrete tick emitted when crossing a snap reading line or item boundary. */
    SNAP_TICK,
    /** Frequent tick emitted when scrubbing across chapter or section boundaries. */
    SCRUB_TICK,
    /** Tactile cue emitted when a drag-to-reorder or lasso selection gesture begins. */
    DRAG_START,
    /** Tactile cue emitted when a swipe gesture crosses its activation threshold. */
    SWIPE_THRESHOLD,
    /** Positive confirmation detent emitted when a gesture or action commits. */
    CONFIRM,
    /** Negative rejection detent emitted when an action is blocked or cancelled. */
    REJECT
}
