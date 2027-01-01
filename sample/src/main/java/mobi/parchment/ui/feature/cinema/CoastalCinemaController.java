// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.cinema;

import android.app.Activity;
import android.os.Bundle;
import android.view.KeyEvent;
import android.widget.AdapterView;
import androidx.annotation.Nullable;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import mobi.parchment.data.CinemaClip;
import mobi.parchment.data.SampleBundleCodecs;
import mobi.parchment.domain.cinema.CinemaFeedState;
import mobi.parchment.domain.cinema.CinemaPlaybackSnapshot;
import mobi.parchment.domain.cinema.CinemaSeekCoalescer;
import mobi.parchment.generated.CinemaClipRowFactory;
import mobi.parchment.host.TvAudioEngine;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.ActivePlaybackFocusController;
import mobi.parchment.widget.adapterview.AsyncPoolWarmer;
import mobi.parchment.widget.adapterview.ScrollState;
import mobi.parchment.widget.adapterview.TileExposure;

public final class CoastalCinemaController
        implements CinemaControlsBinder.Callbacks, CinemaPlaybackSession.Listener, AutoCloseable {
    private static final String STATE_FEED = "feedState";
    private static final String STATE_MANUAL_PAUSE = "manuallyPaused";
    private static final String STATE_OFFLINE = "offlineCache";
    private static final String STATE_PAGES = "loadedPages";
    private static final String STATE_IMPRESSIONS = "impressions";
    private static final String STATE_PREFETCH_COUNT = "prefetchCount";
    private static final String STATE_SEEK = "seekCoalescer";
    private static final long SEEK_SHORT_MS = 15_000L;
    private static final long SEEK_LONG_MS = 30_000L;

    private final Activity mActivity;
    @Nullable private final TvAudioEngine mAudio;
    private final CinemaSeekCoalescer mSeekCoalescer = new CinemaSeekCoalescer();
    private final LinkedHashSet<Long> mImpressedIds = new LinkedHashSet<>();
    private final CinemaKeyHandler mKeyHandler;
    private final CinemaUiMapper mUi;
    private final CinemaControlsBinder mControls;
    private final CinemaAdapter mAdapter;
    private final CinemaPlaybackSession mSession;

    private CinemaFeedState mFeedState = CinemaFeedState.READY;
    private boolean mOfflineCache;
    private boolean mManuallyPaused;
    private int mLoadedPages = 1;
    private int mActivePosition = AdapterView.INVALID_POSITION;
    private int mNextCandidatePosition = AdapterView.INVALID_POSITION;
    private boolean mScrollingTooFast;
    private boolean mWasScrolling;
    private int mPrefetchCount;

    public CoastalCinemaController(
            final Activity activity,
            final AsyncPoolWarmer warmer,
            final boolean tvMode,
            @Nullable final TvAudioEngine audio,
            @Nullable final Bundle savedState) {
        mActivity = activity;
        mAudio = audio;
        mKeyHandler = new CinemaKeyHandler(activity, this);
        restoreSavedState(savedState);

        mUi = new CinemaUiMapper(activity, mSeekCoalescer);
        mControls = new CinemaControlsBinder(activity, tvMode, mOfflineCache, this);
        mAdapter = new CinemaAdapter(activity.getResources(), CinemaClipRowFactory.INSTANCE);
        populateAdapterForCurrentState();
        mSession = new CinemaPlaybackSession(mControls.listView(), mAdapter, warmer, this);

        renderAll();
        if (tvMode && mFeedState == CinemaFeedState.READY) {
            mControls.requestInitialFocus();
        }
    }

    public void saveState(final Bundle outState) {
        outState.putString(STATE_FEED, mFeedState.name());
        outState.putBoolean(STATE_OFFLINE, mOfflineCache);
        outState.putBoolean(STATE_MANUAL_PAUSE, mManuallyPaused);
        outState.putInt(STATE_PAGES, mLoadedPages);
        outState.putInt(STATE_PREFETCH_COUNT, mPrefetchCount);
        outState.putBundle(STATE_SEEK, SampleBundleCodecs.saveSeek(mSeekCoalescer));
        final long[] impressions = new long[mImpressedIds.size()];
        int index = 0;
        for (final Long id : mImpressedIds) {
            impressions[index++] = id.longValue();
        }
        outState.putLongArray(STATE_IMPRESSIONS, impressions);
    }

    public boolean handleKeyDown(final int keyCode, final KeyEvent event) {
        return mKeyHandler.handleKeyDown(keyCode, event);
    }

    public void onMemoryPressure() {
        mSession.clearPrefetch();
    }

    @Override
    public void close() {
        mUi.close();
        mSession.close();
    }

    public void enterEmptyState() {
        mFeedState = CinemaFeedState.EMPTY;
        mActivePosition = AdapterView.INVALID_POSITION;
        mNextCandidatePosition = AdapterView.INVALID_POSITION;
        mScrollingTooFast = false;
        mAdapter.clearClips();
        renderAll();
    }

    public boolean isManuallyPaused() {
        return mManuallyPaused;
    }

    public int prefetchTargetCount() {
        return mSession.prefetchTargetCount();
    }

    public ActivePlaybackFocusController playbackFocus() {
        return mSession.playbackFocus();
    }

    public CinemaSeekCoalescer seekCoalescer() {
        return mSeekCoalescer;
    }

    public CinemaAdapter adapter() {
        return mAdapter;
    }

    public int impressionCount() {
        return mImpressedIds.size();
    }

    public int prefetchCount() {
        return mPrefetchCount;
    }

    public boolean isTornDown() {
        return mSession.isTornDown();
    }

    void togglePlayPause(final int keyCode) {
        if (keyCode == KeyEvent.KEYCODE_MEDIA_PLAY) {
            mManuallyPaused = false;
        } else if (keyCode == KeyEvent.KEYCODE_MEDIA_PAUSE) {
            mManuallyPaused = true;
        } else {
            mManuallyPaused = !mManuallyPaused;
        }
        renderPosterAndStatus();
        if (mAudio != null) {
            mAudio.playSelectChime();
        }
    }

    void fastForwardLong() {
        final long baseMs =
                mSeekCoalescer.hasPendingSeek()
                        ? mSeekCoalescer.getPendingPositionMs()
                        : mSeekCoalescer.getAppliedPositionMs();
        mSeekCoalescer.requestSeek(baseMs + SEEK_LONG_MS);
        renderPosterAndStatus();
        if (mAudio != null) {
            mAudio.playFocusTick();
        }
    }

    void flushOrReplaceSeek() {
        if (!mSeekCoalescer.flushAtRest()) {
            mSeekCoalescer.replaceSource();
        }
        renderPosterAndStatus();
        if (mAudio != null) {
            mAudio.playFocusTick();
        }
    }

    void appendNextPageWithSound() {
        appendNextPage();
        if (mAudio != null) {
            mAudio.playSelectChime();
        }
    }

    void toggleOfflineWithSound() {
        mControls.setOfflineChecked(!mOfflineCache);
        if (mAudio != null) {
            mAudio.playSelectChime();
        }
    }

    @Override
    public void onActionClick(final int viewId) {
        if (viewId == R.id.cinema_next_page) {
            appendNextPage();
        } else if (viewId == R.id.cinema_seek_15) {
            mSeekCoalescer.requestSeek(SEEK_SHORT_MS);
            renderPosterAndStatus();
        } else if (viewId == R.id.cinema_seek_30) {
            mSeekCoalescer.requestSeek(SEEK_LONG_MS);
            renderPosterAndStatus();
        } else if (viewId == R.id.cinema_flush_seek) {
            mSeekCoalescer.flushAtRest();
            renderPosterAndStatus();
        } else if (viewId == R.id.cinema_replace_src) {
            mSeekCoalescer.replaceSource();
            renderPosterAndStatus();
        } else if (viewId == R.id.cinema_simulate_error) {
            simulateError();
        } else if (viewId == R.id.cinema_retry) {
            retryStream();
        } else if (viewId == R.id.cinema_restore) {
            restorePlaylist();
        } else if (viewId == R.id.cinema_clear_playlist) {
            enterEmptyState();
        }
    }

    @Override
    public void onOfflineToggled(final boolean checked) {
        mOfflineCache = checked;
        if (mOfflineCache && mFeedState == CinemaFeedState.ERROR) {
            mFeedState = CinemaFeedState.READY;
            if (mAdapter.getCount() == 0) {
                populateAdapterForCurrentState();
            }
        }
        renderAll();
        if (mFeedState == CinemaFeedState.READY) {
            mSession.evaluatePlaybackNow();
        }
    }

    @Override
    public void onScrollStateChanged(final ScrollState scrollState) {
        if (scrollState != ScrollState.idle) {
            mWasScrolling = true;
            return;
        }
        if (mWasScrolling) {
            mWasScrolling = false;
            if (mSeekCoalescer.flushAtRest()) {
                renderPosterAndStatus();
            }
        }
    }

    @Override
    public void onPlaybackFocusChanged(
            final int activePosition,
            final int nextCandidatePosition,
            final boolean scrollingTooFast) {
        if (mFeedState != CinemaFeedState.READY) {
            return;
        }
        mActivePosition = activePosition;
        mNextCandidatePosition = nextCandidatePosition;
        mScrollingTooFast = scrollingTooFast;
        renderPosterAndStatus();
    }

    @Override
    public void onTileEntered(final TileExposure tile) {
        final Long id = tile.getStableId();
        final long key = id != null ? id.longValue() : (long) tile.getPosition();
        if (mImpressedIds.add(Long.valueOf(key))) {
            renderStatus();
        }
    }

    @Override
    public void onPrefetched() {
        mPrefetchCount++;
        renderStatus();
    }

    private void restoreSavedState(@Nullable final Bundle savedState) {
        if (savedState == null) {
            return;
        }
        mFeedState =
                CinemaFeedState.valueOf(
                        savedState.getString(STATE_FEED, CinemaFeedState.READY.name()));
        mOfflineCache = savedState.getBoolean(STATE_OFFLINE, false);
        mManuallyPaused = savedState.getBoolean(STATE_MANUAL_PAUSE, false);
        mLoadedPages = Math.max(1, savedState.getInt(STATE_PAGES, 1));
        mPrefetchCount = Math.max(0, savedState.getInt(STATE_PREFETCH_COUNT, 0));
        SampleBundleCodecs.restoreSeek(mSeekCoalescer, savedState.getBundle(STATE_SEEK));
        final long[] impressions = savedState.getLongArray(STATE_IMPRESSIONS);
        if (impressions != null) {
            for (final long id : impressions) {
                mImpressedIds.add(Long.valueOf(id));
            }
        }
    }

    private void populateAdapterForCurrentState() {
        if (mFeedState == CinemaFeedState.EMPTY) {
            mAdapter.clearClips();
            return;
        }
        final List<CinemaClip> clips = new ArrayList<>();
        long nextId = 1L;
        for (int page = 1; page <= mLoadedPages; page++) {
            final int size = page == 1 ? CinemaClip.INITIAL_PAGE_SIZE : CinemaClip.NEXT_PAGE_SIZE;
            clips.addAll(CinemaClip.createPage(mActivity.getResources(), page, nextId, size));
            nextId += size;
        }
        mAdapter.setClips(clips);
    }

    private void appendNextPage() {
        if (mFeedState == CinemaFeedState.ERROR && !mOfflineCache) {
            return;
        }
        if (mFeedState == CinemaFeedState.EMPTY) {
            restorePlaylist();
            return;
        }
        mLoadedPages++;
        final long startId = mAdapter.getCount() + 1L;
        final List<CinemaClip> more =
                CinemaClip.createPage(
                        mActivity.getResources(), mLoadedPages, startId, CinemaClip.NEXT_PAGE_SIZE);
        mAdapter.appendClips(more);
        renderPosterAndStatus();
    }

    private void simulateError() {
        if (mOfflineCache) {
            renderPosterAndStatus();
            return;
        }
        mFeedState = CinemaFeedState.ERROR;
        mActivePosition = AdapterView.INVALID_POSITION;
        mNextCandidatePosition = AdapterView.INVALID_POSITION;
        mScrollingTooFast = false;
        renderAll();
    }

    private void retryStream() {
        mFeedState = CinemaFeedState.READY;
        if (mAdapter.getCount() == 0) {
            populateAdapterForCurrentState();
        }
        renderAll();
        mSession.evaluatePlaybackNow();
    }

    private void restorePlaylist() {
        mLoadedPages = 1;
        mFeedState = CinemaFeedState.READY;
        populateAdapterForCurrentState();
        renderAll();
        mSession.evaluatePlaybackNow();
    }

    private void renderAll() {
        mControls.updatePanels(
                mFeedState == CinemaFeedState.READY,
                mFeedState == CinemaFeedState.ERROR,
                mFeedState == CinemaFeedState.EMPTY);
        renderPosterAndStatus();
    }

    private void renderPosterAndStatus() {
        final CinemaPlaybackSnapshot state = snapshot();
        mAdapter.updatePlaybackFocus(mControls.listView(), state);
        mUi.renderPoster(state, mAdapter);
        mUi.renderStatus(state);
    }

    private void renderStatus() {
        mUi.renderStatus(snapshot());
    }

    private CinemaPlaybackSnapshot snapshot() {
        return new CinemaPlaybackSnapshot(
                mFeedState,
                mOfflineCache,
                mManuallyPaused,
                mScrollingTooFast,
                mActivePosition,
                mNextCandidatePosition,
                mImpressedIds.size(),
                mPrefetchCount);
    }
}
