// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.cinema;

import mobi.parchment.adpf.AdpfWorkloadHintSink;
import mobi.parchment.generated.CinemaClipRowFactory;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.ActivePlaybackFocusController;
import mobi.parchment.widget.adapterview.AsyncPoolWarmer;
import mobi.parchment.widget.adapterview.HapticDetentConfig;
import mobi.parchment.widget.adapterview.MediaForecastSubscription;
import mobi.parchment.widget.adapterview.OnActivePlaybackItemListener;
import mobi.parchment.widget.adapterview.OnScrollListener;
import mobi.parchment.widget.adapterview.OnTileExposureListener;
import mobi.parchment.widget.adapterview.PlaybackEligibilityPredicate;
import mobi.parchment.widget.adapterview.PlaybackFocusConfig;
import mobi.parchment.widget.adapterview.ScrollState;
import mobi.parchment.widget.adapterview.TileExposure;
import mobi.parchment.widget.adapterview.TileExposureSubscription;
import mobi.parchment.widget.adapterview.listview.ListView;

final class CinemaPlaybackSession implements AutoCloseable {
    interface Listener {
        void onScrollStateChanged(ScrollState scrollState);

        void onPlaybackFocusChanged(
                int activePosition, int nextCandidatePosition, boolean scrollingTooFast);

        void onTileEntered(TileExposure tile);

        void onPrefetched();
    }

    private static final int WARM_ROW_COUNT = 6;
    private static final int VIEW_CACHE_SIZE = 4;
    private static final int ITEM_PREFETCH_COUNT = 2;
    private static final double EXPOSURE_MIN_FRACTION = 0.5;
    private static final long EXPOSURE_DWELL_MS = 600L;
    private static final float FOCUS_MIN_VISIBLE_FRACTION = 0.5f;

    private final ListView<CinemaAdapter> mList;
    private CinemaMediaPrefetcher mPrefetcher;
    private ActivePlaybackFocusController mPlaybackFocus;
    private TileExposureSubscription mTileExposure;
    private MediaForecastSubscription mMediaForecast;
    private AsyncPoolWarmer mCinemaWarmer;
    private AdpfWorkloadHintSink mAdpfSink;
    private OnScrollListener mScrollListener;

    CinemaPlaybackSession(
            final ListView<CinemaAdapter> list,
            final CinemaAdapter adapter,
            final AsyncPoolWarmer warmer,
            final Listener listener) {
        mList = list;
        mList.setHapticDetentConfig(HapticDetentConfig.defaults());
        mList.setItemViewCacheSize(VIEW_CACHE_SIZE);
        mList.setItemPrefetchEnabled(true);
        mList.setItemPrefetchCount(ITEM_PREFETCH_COUNT);
        mList.setTouchPredictionEnabled(true);
        mList.setFlingLayerCachingEnabled(true);

        mAdpfSink = AdpfWorkloadHintSink.create();
        mList.setWorkloadHintSink(mAdpfSink);
        mList.setGpuWorkloadHintsEnabled(true);
        mList.setAdapter(adapter);

        mCinemaWarmer = warmer;
        mCinemaWarmer.warm(mList, CinemaClipRowFactory.INSTANCE, 0, WARM_ROW_COUNT);

        mScrollListener = new CinemaScrollListener(listener);
        mList.addOnScrollListener(mScrollListener);

        final PlaybackFocusConfig focusConfig =
                new PlaybackFocusConfig.Builder()
                        .minVisibleFraction(FOCUS_MIN_VISIBLE_FRACTION)
                        .targetFocusFraction(PlaybackFocusConfig.DEFAULT_TARGET_FOCUS_FRACTION)
                        .maxScrollVelocityPxPerSec(
                                PlaybackFocusConfig.DEFAULT_MAX_SCROLL_VELOCITY_PX_PER_SEC)
                        .dwellMillis(PlaybackFocusConfig.DEFAULT_DWELL_MILLIS)
                        .hysteresisFraction(PlaybackFocusConfig.DEFAULT_HYSTERESIS_FRACTION)
                        .build();
        mPlaybackFocus =
                mList.observePlaybackFocus(
                        focusConfig,
                        new VideoOnlyEligibility(adapter),
                        new PlaybackFocusListener(listener));
        mTileExposure =
                mList.observeTileExposure(
                        EXPOSURE_MIN_FRACTION, EXPOSURE_DWELL_MS, new ExposureListener(listener));
        mPrefetcher = new CinemaMediaPrefetcher(mList, adapter, new PrefetchListener(listener));
        mMediaForecast = mList.observeUpcomingMedia(mPrefetcher);
    }

    void evaluatePlaybackNow() {
        if (mPlaybackFocus != null) {
            mPlaybackFocus.evaluateNow();
        }
    }

    void clearPrefetch() {
        if (mPrefetcher != null) {
            mPrefetcher.clear();
        }
    }

    int prefetchTargetCount() {
        return mPrefetcher == null ? 0 : mPrefetcher.size();
    }

    ActivePlaybackFocusController playbackFocus() {
        return mPlaybackFocus;
    }

    boolean isTornDown() {
        return mPlaybackFocus == null
                && mTileExposure == null
                && mMediaForecast == null
                && mPrefetcher == null
                && mCinemaWarmer == null
                && mAdpfSink == null;
    }

    @Override
    public void close() {
        if (mPlaybackFocus != null) {
            mPlaybackFocus.close();
            mPlaybackFocus = null;
        }
        if (mTileExposure != null) {
            mTileExposure.close();
            mTileExposure = null;
        }
        if (mMediaForecast != null) {
            mMediaForecast.close();
            mMediaForecast = null;
        }
        mCinemaWarmer = null;
        if (mScrollListener != null) {
            mList.removeOnScrollListener(mScrollListener);
            mScrollListener = null;
        }
        mList.setWorkloadHintSink(null);
        mList.setAdapter(null);
        if (mAdpfSink != null) {
            mAdpfSink.close();
            mAdpfSink = null;
        }
        if (mPrefetcher != null) {
            mPrefetcher.close();
            mPrefetcher = null;
        }
    }

    private static final class CinemaScrollListener implements OnScrollListener {
        private final Listener mListener;

        private CinemaScrollListener(final Listener listener) {
            mListener = listener;
        }

        @Override
        public void onScrolled(final AbstractAdapterView<?, ?> view, final int displacement) {}

        @Override
        public void onScrollStateChanged(
                final AbstractAdapterView<?, ?> view, final ScrollState scrollState) {
            mListener.onScrollStateChanged(scrollState);
        }
    }

    private static final class VideoOnlyEligibility implements PlaybackEligibilityPredicate {
        private final CinemaAdapter mAdapter;

        private VideoOnlyEligibility(final CinemaAdapter adapter) {
            mAdapter = adapter;
        }

        @Override
        public boolean isEligibleForPlayback(final int position, final long stableId) {
            return mAdapter.isEligibleForPlayback(position);
        }
    }

    private static final class PlaybackFocusListener implements OnActivePlaybackItemListener {
        private final Listener mListener;

        private PlaybackFocusListener(final Listener listener) {
            mListener = listener;
        }

        @Override
        public void onActivePlaybackItemChanged(
                final int activePosition,
                final long activeStableId,
                final int nextCandidatePosition,
                final long nextCandidateStableId,
                final boolean scrollingTooFast) {
            mListener.onPlaybackFocusChanged(
                    activePosition, nextCandidatePosition, scrollingTooFast);
        }
    }

    private static final class ExposureListener implements OnTileExposureListener {
        private final Listener mListener;

        private ExposureListener(final Listener listener) {
            mListener = listener;
        }

        @Override
        public void onTileEntered(final TileExposure tile) {
            mListener.onTileEntered(tile);
        }

        @Override
        public void onTileExited(final TileExposure tile) {}
    }

    private static final class PrefetchListener implements CinemaMediaPrefetcher.Listener {
        private final Listener mListener;

        private PrefetchListener(final Listener listener) {
            mListener = listener;
        }

        @Override
        public void onPrefetched() {
            mListener.onPrefetched();
        }
    }
}
