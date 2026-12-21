// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.coast;

import static org.junit.Assert.assertSame;

import android.view.View;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.widget.adapterview.OnViewportChangedListener;
import mobi.parchment.widget.adapterview.ViewportState;
import mobi.parchment.widget.adapterview.listview.ListView;

final class JavaViewportReader implements OnViewportChangedListener {
    private final ListView<?> mGallery;
    private final List<ViewportState> mStates = new ArrayList<>();

    JavaViewportReader(final ListView<?> gallery) {
        mGallery = gallery;
    }

    public void startObserving() {
        mGallery.addOnViewportChangedListener(this);
    }

    public void stopObserving() {
        mGallery.removeOnViewportChangedListener(this);
    }

    @Override
    public void onViewportChanged(final View host, final ViewportState state) {
        assertSame(mGallery, host);
        mStates.add(state);
    }

    List<ViewportState> getStates() {
        return mStates;
    }
}
