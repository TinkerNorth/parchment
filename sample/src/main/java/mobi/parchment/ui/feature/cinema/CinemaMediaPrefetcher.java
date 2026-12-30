// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.cinema;

import android.content.Context;
import android.graphics.Bitmap;
import android.view.View;
import com.bumptech.glide.Glide;
import com.bumptech.glide.RequestManager;
import com.bumptech.glide.request.target.Target;
import java.util.LinkedHashMap;
import mobi.parchment.widget.adapterview.MediaTarget;
import mobi.parchment.widget.adapterview.OnUpcomingMediaListener;

/** Owns only the upcoming-media loads, leaving visible row requests untouched on trim. */
public final class CinemaMediaPrefetcher implements OnUpcomingMediaListener {
    public interface Listener {
        void onPrefetched();
    }

    private static final float FALLBACK_ART_WIDTH_DP = 96f;
    private static final float FALLBACK_ART_HEIGHT_DP = 88f;

    private final Context mContext;
    private final RequestManager mImageRequests;
    private final CinemaAdapter mAdapter;
    private final Listener mListener;
    private final int mFallbackArtWidthPx;
    private final int mFallbackArtHeightPx;
    private final LinkedHashMap<MediaTarget, Target<Bitmap>> mPrefetchTargets =
            new LinkedHashMap<>();

    private boolean mClosed;

    public CinemaMediaPrefetcher(
            final View host, final CinemaAdapter adapter, final Listener listener) {
        mContext = host.getContext();
        mImageRequests = Glide.with(host);
        mAdapter = adapter;
        mListener = listener;
        final float density = Math.max(1f, host.getResources().getDisplayMetrics().density);
        mFallbackArtWidthPx = Math.round(FALLBACK_ART_WIDTH_DP * density);
        mFallbackArtHeightPx = Math.round(FALLBACK_ART_HEIGHT_DP * density);
    }

    @Override
    public void onMediaRequested(final MediaTarget target) {
        if (mClosed || mPrefetchTargets.containsKey(target)) {
            return;
        }
        final Target<Bitmap> load =
                mAdapter.preload(
                        mContext,
                        mImageRequests,
                        target,
                        mFallbackArtWidthPx,
                        mFallbackArtHeightPx);
        if (load != null) {
            mPrefetchTargets.put(target, load);
            mListener.onPrefetched();
        }
    }

    @Override
    public void onMediaCancelled(final MediaTarget target) {
        final Target<Bitmap> load = mPrefetchTargets.remove(target);
        if (load != null) {
            mImageRequests.clear(load);
        }
    }

    public int size() {
        return mPrefetchTargets.size();
    }

    public void clear() {
        for (final Target<Bitmap> target : mPrefetchTargets.values()) {
            mImageRequests.clear(target);
        }
        mPrefetchTargets.clear();
    }

    public void close() {
        mClosed = true;
        clear();
    }
}
