// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

/** Schedules the next animation frame callback for an active scroll or fling. */
public interface AnimationFrameScheduler {
    /** Requests that the host invoke the next animation frame step. */
    public void requestAnimationFrame();
}
