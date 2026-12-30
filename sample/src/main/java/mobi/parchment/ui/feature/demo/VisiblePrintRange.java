// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.demo;

import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.OnViewportChangedListener;
import mobi.parchment.widget.adapterview.ViewportState;

public final class VisiblePrintRange implements View.OnClickListener, OnViewportChangedListener {
    private final AbstractAdapterView<?, ?> mGallery;
    private final TextView mRange;
    private final Button mToggle;
    private boolean mListening;

    public VisiblePrintRange(
            final AbstractAdapterView<?, ?> gallery, final TextView range, final Button toggle) {
        mGallery = gallery;
        mRange = range;
        mToggle = toggle;
        toggle.setVisibility(View.VISIBLE);
        toggle.setOnClickListener(this);
        listen(true);
    }

    @Override
    public void onClick(final View view) {
        listen(!mListening);
    }

    private void listen(final boolean listening) {
        mListening = listening;
        if (listening) mGallery.addOnViewportChangedListener(this);
        else mGallery.removeOnViewportChangedListener(this);
        mToggle.setText(listening ? R.string.pause_range : R.string.resume_range);
    }

    @Override
    public void onViewportChanged(final View host, final ViewportState state) {
        if (state.getFirstVisiblePosition() < 0) {
            mRange.setVisibility(View.GONE);
            return;
        }
        mRange.setVisibility(View.VISIBLE);
        mRange.setText(
                host.getResources()
                        .getString(
                                R.string.visible_range,
                                state.getFirstVisiblePosition(),
                                state.getLastVisiblePosition(),
                                state.getWidthPixels()));
    }
}
