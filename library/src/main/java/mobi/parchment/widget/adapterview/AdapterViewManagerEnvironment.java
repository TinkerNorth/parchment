// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.view.View;
import android.view.ViewGroup;

/**
 * Default {@link RecyclerEnvironment} bridge forwarding Layer-2 callbacks to an owning {@link
 * AdapterViewManager}.
 */
final class AdapterViewManagerEnvironment implements RecyclerEnvironment {
    private final AdapterViewManager mOwner;

    AdapterViewManagerEnvironment(final AdapterViewManager owner) {
        mOwner = owner;
    }

    @Override
    public View takePoolContent(final View row) {
        return mOwner.takePoolContent(row);
    }

    @Override
    public View adapterContent(final View view) {
        return mOwner.adapterContent(view);
    }

    @Override
    public View bindView(
            final int position,
            final View convert,
            final ViewGroup parent,
            final int widthSpec,
            final int heightSpec,
            final AdapterViewManager.BindingGeneration generation,
            final AdapterViewManager.BindingMode mode,
            final Object prepared) {
        return mOwner.bindView(
                position, convert, parent, widthSpec, heightSpec, generation, mode, prepared);
    }

    @Override
    public boolean tracksLayoutDirection() {
        return mOwner.tracksLayoutDirection();
    }

    @Override
    public long nanoTime() {
        return mOwner.nanoTime();
    }

    @Override
    public boolean exactItemDimensions() {
        return AdapterViewManager.usesExactItemDimensions(mOwner);
    }

    @Override
    public void installStrategy(final AdapterBindingStrategy strategy) {
        mOwner.installStrategy(strategy);
    }
}
