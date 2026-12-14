// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.View;
import android.view.ViewGroup.LayoutParams;

/** Host callbacks allowing a layout manager to attach, detach, and inspect child views. */
public interface AdapterViewHandler {

    /**
     * Adds a child view during layout without triggering an extra layout pass.
     *
     * @param view child view to add
     * @param index insertion child index, or {@code -1} to append
     * @param layoutParams layout parameters for the child
     * @return {@code true} if the view was added
     */
    public boolean addViewInAdapterView(
            final View view, final int index, final LayoutParams layoutParams);

    /**
     * Removes a child view during layout.
     *
     * @param view child view to remove
     */
    public void removeViewInAdapterView(final View view);

    /**
     * Returns the host view's top padding in pixels.
     *
     * @return top padding in pixels
     */
    public int getPaddingTop();

    /**
     * Returns the host view's bottom padding in pixels.
     *
     * @return bottom padding in pixels
     */
    public int getPaddingBottom();

    /**
     * Returns the host view's left padding in pixels.
     *
     * @return left padding in pixels
     */
    public int getPaddingLeft();

    /**
     * Returns the host view's right padding in pixels.
     *
     * @return right padding in pixels
     */
    public int getPaddingRight();
}
