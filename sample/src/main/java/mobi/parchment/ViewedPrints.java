// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.view.View;
import android.widget.TextView;
import java.util.LinkedHashSet;
import java.util.Set;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.OnTileExposureListener;
import mobi.parchment.widget.adapterview.TileExposure;
import mobi.parchment.widget.adapterview.TileExposureSubscription;

/** Distinct coastal prints viewed at least halfway for 600 continuous milliseconds. */
final class ViewedPrints implements OnTileExposureListener {
    private final TextView mCount;
    private final Set<Long> mSeen = new LinkedHashSet<>();
    private final TileExposureSubscription mObservation;

    ViewedPrints(
            final AbstractAdapterView<?, ?> gallery, final TextView count, final long[] previous) {
        mCount = count;
        if (previous != null) for (final long id : previous) mSeen.add(id);
        mCount.setVisibility(View.VISIBLE);
        render();
        mObservation = gallery.observeTileExposure(.5, 600, this);
    }

    @Override
    public void onTileEntered(final TileExposure tile) {
        if (mSeen.add(tile.getStableId())) render();
    }

    @Override
    public void onTileExited(final TileExposure tile) {}

    private void render() {
        final int count = mSeen.size();
        mCount.setText(
                mCount.getResources()
                        .getQuantityString(R.plurals.viewed_coastal_prints, count, count));
    }

    long[] save() {
        final long[] result = new long[mSeen.size()];
        int index = 0;
        for (final long id : mSeen) result[index++] = id;
        return result;
    }

    void close() {
        mObservation.close();
    }
}
