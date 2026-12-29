// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

/**
 * Marks a {@link android.database.DataSetObserver} whose registration with its owning {@link
 * AdapterViewManager} is multiplexed through a shared observer without creating a downward type
 * dependency on {@link LayoutManager}.
 */
interface SharedDataSetObserverHost {
    boolean ownsSharedObserver(AdapterViewManager manager);

    void setSharedObserverListening(boolean listening);
}
