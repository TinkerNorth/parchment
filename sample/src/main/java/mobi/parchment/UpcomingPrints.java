// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.graphics.Bitmap;
import android.view.View;
import android.widget.TextView;
import com.bumptech.glide.Glide;
import com.bumptech.glide.RequestManager;
import com.bumptech.glide.request.target.Target;
import java.util.LinkedHashMap;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.MediaForecastSubscription;
import mobi.parchment.widget.adapterview.MediaTarget;
import mobi.parchment.widget.adapterview.OnUpcomingMediaListener;

final class UpcomingPrints implements OnUpcomingMediaListener {
    private final CoastAdapter mPrints;
    private final TextView mStatus;
    private final RequestManager mImages;
    private final LinkedHashMap<MediaTarget, Target<Bitmap>> mLoads = new LinkedHashMap<>();
    private final MediaForecastSubscription mForecast;

    UpcomingPrints(
            final AbstractAdapterView<?, ?> host,
            final CoastAdapter prints,
            final TextView status) {
        mPrints = prints;
        mStatus = status;
        mImages = Glide.with(host);
        status.setVisibility(View.VISIBLE);
        render();
        mForecast = host.observeUpcomingMedia(this);
    }

    @Override
    public void onMediaRequested(final MediaTarget target) {
        if (target.getWidthPixels() <= 0 || target.getHeightPixels() <= 0) return;
        mLoads.put(target, mPrints.preload(mStatus.getContext(), mImages, target));
        render();
    }

    @Override
    public void onMediaCancelled(final MediaTarget target) {
        final Target<Bitmap> load = mLoads.remove(target);
        if (load != null) mImages.clear(load);
        render();
    }

    private void render() {
        if (mLoads.isEmpty()) {
            mStatus.setText(R.string.media_no_next);
            return;
        }
        final MediaTarget next = mLoads.keySet().iterator().next();
        mStatus.setText(
                mStatus.getResources()
                        .getString(
                                R.string.media_next_print,
                                next.getPosition(),
                                next.getWidthPixels(),
                                next.getHeightPixels()));
    }

    void close() {
        mForecast.close();
        for (final Target<Bitmap> load : mLoads.values()) {
            mImages.clear(load);
        }
        mLoads.clear();
    }
}
