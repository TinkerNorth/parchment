// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

/** Optional main-thread callbacks for a View returned by an adapter. */
public interface RowLifecycle {
    /**
     * The row has lost its item binding. Cancel work and clear references specific to that item. A
     * detached row kept for the same item retains its binding and receives no callback.
     */
    default void onRowUnbound() {}

    /**
     * Parchment has finished using this row, including its time in typed scrap or a removal
     * animation. Release resources owned by the view. An adapter that later returns the same
     * instance starts a new lifecycle.
     */
    default void onRowReleased() {}
}
