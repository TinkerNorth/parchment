// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.View;

/** Callback notified when the collection's selected child view changes. */
public interface OnSelectedListener {
    /**
     * Called when a child view becomes the selected item.
     *
     * @param view newly selected child view, or {@code null}
     */
    public void onSelected(final View view);
}
