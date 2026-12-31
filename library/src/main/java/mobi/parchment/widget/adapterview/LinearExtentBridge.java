// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import androidx.annotation.RestrictTo;

/** Lets the built-in list read extent metadata after a prepend has reached the host. */
@RestrictTo(RestrictTo.Scope.LIBRARY)
public final class LinearExtentBridge {
    private LinearExtentBridge() {}

    /**
     * Defers extent callbacks until the current row update has committed.
     *
     * @param layout built-in linear layout
     * @param count number of inserted rows
     * @return whether the active observer will repeat the geometry hook after dispatch
     */
    public static boolean deferPrepend(final LayoutManager<?> layout, final int count) {
        return !layout.isPassive() && layout.sharedObserver().deferPrepend(count);
    }
}
