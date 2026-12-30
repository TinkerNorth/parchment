// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.demo;

import android.view.View;
import android.widget.TextView;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.OnTileExposureListener;
import mobi.parchment.widget.adapterview.TileExposure;
import mobi.parchment.widget.adapterview.TileExposureSubscription;

/** Distinct coastal prints viewed at least halfway for 600 continuous milliseconds. */
public final class ViewedPrints implements OnTileExposureListener {
    private final TextView mCount;
    private final Set<Long> mSeen = new LinkedHashSet<>();
    private final Set<Long> mInView = new HashSet<>();
    private final TileExposureSubscription mObservation;

    public ViewedPrints(
            final AbstractAdapterView<?, ?> gallery, final TextView count, final long[] previous) {
        mCount = count;
        if (previous != null) for (final long id : previous) mSeen.add(id);
        mCount.setVisibility(View.VISIBLE);
        render();
        mObservation = gallery.observeTileExposure(.5, 600, this);
    }

    @Override
    public void onTileEntered(final TileExposure tile) {
        final Long id = tile.getStableId();
        mSeen.add(id);
        if (mInView.add(id)) render();
    }

    @Override
    public void onTileExited(final TileExposure tile) {
        if (mInView.remove(tile.getStableId())) render();
    }

    private void render() {
        final int count = mSeen.size();
        final String viewed =
                mCount.getResources()
                        .getQuantityString(R.plurals.viewed_coastal_prints, count, count);
        mCount.setText(
                mCount.getResources()
                        .getString(R.string.viewed_prints_status, viewed, mInView.size()));
    }

    public long[] save() {
        final long[] result = new long[mSeen.size()];
        int index = 0;
        for (final long id : mSeen) result[index++] = id;
        return result;
    }

    public void close() {
        mObservation.close();
    }
}
