// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Parent participation in the touch-drag phase of nested scrolling with consumed-distance
 * reporting.
 *
 * <p>Mirrors AndroidX {@code NestedScrollingChild3} {@code TYPE_TOUCH} dispatch without adding any
 * runtime dependency to {@code :library}. Install via {@link
 * AbstractAdapterView#setNestedTouchConnection(NestedTouchConnection)} or implement alongside
 * {@link NestedFlingConnection} so overscroll edge effects pull cleanly whenever a nested scrolling
 * parent accepts the session but consumes zero pixels.
 */
public interface NestedTouchConnection {

    /**
     * Dispatches a touch-drag post-scroll step to the nested scrolling parent and adds the parent's
     * consumed pixels into {@code consumed} ({@code [dxConsumed, dyConsumed]}).
     *
     * @param dxConsumed horizontal pixels consumed by the child
     * @param dyConsumed vertical pixels consumed by the child
     * @param dxUnconsumed remaining horizontal pixels not consumed by the child
     * @param dyUnconsumed remaining vertical pixels not consumed by the child
     * @param offsetInWindow optional 2-element array receiving window offset deltas
     * @param consumed 2-element array receiving horizontal and vertical pixels consumed by the
     *     parent
     * @return {@code true} if the scroll step was dispatched to a nested scrolling parent
     */
    boolean dispatchNestedTouchScroll(
            int dxConsumed,
            int dyConsumed,
            int dxUnconsumed,
            int dyUnconsumed,
            @Nullable int[] offsetInWindow,
            @NonNull int[] consumed);
}
