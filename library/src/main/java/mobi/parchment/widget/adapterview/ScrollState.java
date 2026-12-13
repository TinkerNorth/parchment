// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

/** High-level scroll motion state of a Parchment collection. */
public enum ScrollState {
    /** Collection is stationary. */
    idle,
    /** User is actively dragging the collection. */
    dragging,
    /** Collection is coasting, snapping, or animating to a target. */
    settling;

    /**
     * Maps an internal animator state to its public {@link ScrollState}.
     *
     * @param state animator state
     * @return corresponding public scroll state
     */
    public static ScrollState from(final AdapterAnimator.State state) {
        switch (state) {
            case scrolling:
                return dragging;
            case flinging:
            case snapingTo:
            case animatingTo:
            case jumpingTo:
            case seekingTo:
                return settling;
            case notMoving:
            default:
                return idle;
        }
    }
}
