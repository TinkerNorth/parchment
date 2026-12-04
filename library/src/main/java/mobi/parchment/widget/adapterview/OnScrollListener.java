// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

/** Receives movement and state changes from the collection supplied to each callback. */
public interface OnScrollListener {

    public void onScrolled(final AbstractAdapterView<?, ?> view, final int displacement);

    public void onScrollStateChanged(
            final AbstractAdapterView<?, ?> view, final ScrollState scrollState);
}
