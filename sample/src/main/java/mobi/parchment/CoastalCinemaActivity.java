// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.os.Bundle;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import mobi.parchment.adpf.AdpfWorkloadHintSink;
import mobi.parchment.data.CinemaClip;
import mobi.parchment.data.SampleBundleCodecs;
import mobi.parchment.domain.cinema.CinemaFeedState;
import mobi.parchment.domain.cinema.CinemaPlaybackSnapshot;
import mobi.parchment.domain.cinema.CinemaSeekCoalescer;
import mobi.parchment.generated.CinemaClipRowFactory;
import mobi.parchment.host.BaseSampleActivity;
import mobi.parchment.host.TvMode;
import mobi.parchment.sample.R;
import mobi.parchment.ui.feature.cinema.CinemaAdapter;
import mobi.parchment.ui.feature.cinema.CinemaMediaPrefetcher;
import mobi.parchment.ui.feature.cinema.CinemaUiMapper;
import mobi.parchment.ui.widget.TvFocusHelper;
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
import mobi.parchment.widget.adapterview.SnapAlignment;
import mobi.parchment.widget.adapterview.TileExposure;
import mobi.parchment.widget.adapterview.TileExposureSubscription;
import mobi.parchment.widget.adapterview.listview.ListView;

public final class CoastalCinemaActivity extends BaseSampleActivity {
    private static final String STATE_FEED = "feedState";
    private static final String STATE_MANUAL_PAUSE = "manuallyPaused";
    private static final String STATE_OFFLINE = "offlineCache";
    private static final String STATE_PAGES = "loadedPages";
    private static final String STATE_IMPRESSIONS = "impressions";
    private static final String STATE_PREFETCH_COUNT = "prefetchCount";
    private static final String STATE_SEEK = "seekCoalescer";

    private static final int WARM_ROW_COUNT = 6;
    private static final int VIEW_CACHE_SIZE = 4;
    private static final int ITEM_PREFETCH_COUNT = 2;
    private static final double EXPOSURE_MIN_FRACTION = 0.5;
    private static final long EXPOSURE_DWELL_MS = 600L;
    private static final float FOCUS_MIN_VISIBLE_FRACTION = 0.5f;
    private static final long SEEK_SHORT_MS = 15_000L;
    private static final long SEEK_LONG_MS = 30_000L;
    private static final int MENU_CLEAR_PLAYLIST_ID = 1001;

    private final CinemaSeekCoalescer mSeekCoalescer = new CinemaSeekCoalescer();
    private final LinkedHashSet<Long> mImpressedIds = new LinkedHashSet<>();

    private CinemaFeedState mFeedState = CinemaFeedState.READY;
    private boolean mOfflineCache;
    private boolean mManuallyPaused;
    private int mLoadedPages = 1;
    private int mActivePosition = AdapterView.INVALID_POSITION;
    private int mNextCandidatePosition = AdapterView.INVALID_POSITION;
    private boolean mScrollingTooFast;
    private boolean mWasScrolling;
    private int mPrefetchCount;

    private ListView<CinemaAdapter> mList;
    private CinemaAdapter mAdapter;
    private CinemaUiMapper mUi;
    private CinemaMediaPrefetcher mPrefetcher;
    private CheckBox mOfflineToggle;
    private View mErrorPanel;
    private View mEmptyPanel;

    private ActivePlaybackFocusController mPlaybackFocus;
    private TileExposureSubscription mTileExposure;
    private MediaForecastSubscription mMediaForecast;
    private AsyncPoolWarmer mCinemaWarmer;
    private AdpfWorkloadHintSink mAdpfSink;
    private OnScrollListener mScrollListener;

    @Override
    protected void onCreate(final Bundle savedState) {
        super.onCreate(savedState);
        setContentView(R.layout.activity_coastal_cinema);
        setTitle(R.string.coastal_cinema_title);
        final boolean tvMode = isTv();

        restoreSavedState(savedState);

        mUi = new CinemaUiMapper(this, mSeekCoalescer);
        mOfflineToggle = findViewById(R.id.cinema_offline);
        mErrorPanel = findViewById(R.id.cinema_error_panel);
        mEmptyPanel = findViewById(R.id.cinema_empty_panel);
        mList = findViewById(R.id.parchment_view);

        final ActionClickListener clicks = new ActionClickListener(this);
        findViewById(R.id.cinema_next_page).setOnClickListener(clicks);
        findViewById(R.id.cinema_seek_15).setOnClickListener(clicks);
        findViewById(R.id.cinema_seek_30).setOnClickListener(clicks);
        findViewById(R.id.cinema_flush_seek).setOnClickListener(clicks);
        findViewById(R.id.cinema_replace_src).setOnClickListener(clicks);
        findViewById(R.id.cinema_simulate_error).setOnClickListener(clicks);
        findViewById(R.id.cinema_retry).setOnClickListener(clicks);
        findViewById(R.id.cinema_restore).setOnClickListener(clicks);
        final View clearButton = findViewById(R.id.cinema_clear_playlist);
        if (clearButton != null) {
            clearButton.setOnClickListener(clicks);
            if (tvMode) {
                clearButton.setVisibility(View.VISIBLE);
            }
        }
        if (tvMode) {
            final View root = findViewById(R.id.cinema_root);
            TvFocusHelper.disableClippingForFocus(mList);
            mList.setFocusAlignment(SnapAlignment.keyline(0.25, 0));
            setTvHint(R.string.tv_hint_cinema);
            TvMode.applyTopAndHorizontalOverscanPadding(root);
        }

        mOfflineToggle.setChecked(mOfflineCache);
        mOfflineToggle.setOnCheckedChangeListener(new OfflineToggleListener(this));

        mAdapter = new CinemaAdapter(getResources(), CinemaClipRowFactory.INSTANCE);
        populateAdapterForCurrentState();

        mList.setHapticDetentConfig(HapticDetentConfig.defaults());
        mList.setItemViewCacheSize(VIEW_CACHE_SIZE);
        mList.setItemPrefetchEnabled(true);
        mList.setItemPrefetchCount(ITEM_PREFETCH_COUNT);
        mList.setTouchPredictionEnabled(true);
        mList.setFlingLayerCachingEnabled(true);

        mAdpfSink = AdpfWorkloadHintSink.create();
        mList.setWorkloadHintSink(mAdpfSink);
        mList.setGpuWorkloadHintsEnabled(true);
        mList.setAdapter(mAdapter);

        mCinemaWarmer = poolWarmer();
        mCinemaWarmer.warm(mList, CinemaClipRowFactory.INSTANCE, 0, WARM_ROW_COUNT);

        mScrollListener = new CinemaScrollListener(this);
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
                        new VideoOnlyEligibility(mAdapter),
                        new PlaybackFocusListener(this));
        mTileExposure =
                mList.observeTileExposure(
                        EXPOSURE_MIN_FRACTION, EXPOSURE_DWELL_MS, new ExposureListener(this));
        mPrefetcher = new CinemaMediaPrefetcher(mList, mAdapter, new PrefetchListener(this));
        mMediaForecast = mList.observeUpcomingMedia(mPrefetcher);

        renderAll();
        if (tvMode && mFeedState == CinemaFeedState.READY) {
            TvFocusHelper.requestInitialContentFocus(mList);
        }
    }

    @Override
    public boolean onCreateOptionsMenu(final Menu menu) {
        menu.add(Menu.NONE, MENU_CLEAR_PLAYLIST_ID, Menu.NONE, R.string.cinema_clear_playlist)
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(final MenuItem item) {
        if (item.getItemId() == MENU_CLEAR_PLAYLIST_ID) {
            enterEmptyState();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    @Override
    protected void onSaveInstanceState(final Bundle outState) {
        super.onSaveInstanceState(outState);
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

    @Override
    protected boolean onSampleKeyDown(final int keyCode, final KeyEvent event) {
        final boolean repeating = event.getRepeatCount() > 0;
        if (keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                || keyCode == KeyEvent.KEYCODE_MEDIA_PLAY
                || keyCode == KeyEvent.KEYCODE_MEDIA_PAUSE) {
            if (!repeating) {
                togglePlayPause(keyCode);
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_BUTTON_A) {
            final View focused = getCurrentFocus();
            if (focused instanceof Button) {
                return false;
            }
            if (!repeating) {
                togglePlayPause(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD
                || keyCode == KeyEvent.KEYCODE_BUTTON_R1) {
            if (!repeating) {
                final long baseMs =
                        mSeekCoalescer.hasPendingSeek()
                                ? mSeekCoalescer.getPendingPositionMs()
                                : mSeekCoalescer.getAppliedPositionMs();
                mSeekCoalescer.requestSeek(baseMs + SEEK_LONG_MS);
                renderPosterAndStatus();
                if (tvAudio() != null) {
                    tvAudio().playFocusTick();
                }
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_MEDIA_REWIND || keyCode == KeyEvent.KEYCODE_BUTTON_L1) {
            if (!repeating) {
                if (!mSeekCoalescer.flushAtRest()) {
                    mSeekCoalescer.replaceSource();
                }
                renderPosterAndStatus();
                if (tvAudio() != null) {
                    tvAudio().playFocusTick();
                }
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_BUTTON_X) {
            if (!repeating) {
                appendNextPage();
                if (tvAudio() != null) {
                    tvAudio().playSelectChime();
                }
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_BUTTON_Y) {
            if (!repeating) {
                mOfflineToggle.setChecked(!mOfflineCache);
                if (tvAudio() != null) {
                    tvAudio().playSelectChime();
                }
            }
            return true;
        }
        return false;
    }

    private void togglePlayPause(final int keyCode) {
        if (keyCode == KeyEvent.KEYCODE_MEDIA_PLAY) {
            mManuallyPaused = false;
        } else if (keyCode == KeyEvent.KEYCODE_MEDIA_PAUSE) {
            mManuallyPaused = true;
        } else {
            mManuallyPaused = !mManuallyPaused;
        }
        renderPosterAndStatus();
        if (tvAudio() != null) {
            tvAudio().playSelectChime();
        }
    }

    @Override
    protected void onSampleMemoryPressure() {
        if (mPrefetcher != null) {
            mPrefetcher.clear();
        }
    }

    @Override
    protected void onDestroy() {
        if (mUi != null) {
            mUi.close();
        }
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
        if (mList != null) {
            if (mScrollListener != null) {
                mList.removeOnScrollListener(mScrollListener);
                mScrollListener = null;
            }
            mList.setWorkloadHintSink(null);
            mList.setAdapter(null);
        }
        if (mAdpfSink != null) {
            mAdpfSink.close();
            mAdpfSink = null;
        }
        if (mPrefetcher != null) {
            mPrefetcher.close();
            mPrefetcher = null;
        }
        super.onDestroy();
    }

    private void restoreSavedState(final Bundle savedState) {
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
            clips.addAll(CinemaClip.createPage(getResources(), page, nextId, size));
            nextId += size;
        }
        mAdapter.setClips(clips);
    }

    private void handleActionClick(final int viewId) {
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

    private void handleOfflineToggled(final boolean checked) {
        mOfflineCache = checked;
        if (mOfflineCache && mFeedState == CinemaFeedState.ERROR) {
            mFeedState = CinemaFeedState.READY;
            if (mAdapter.getCount() == 0) {
                populateAdapterForCurrentState();
            }
        }
        renderAll();
        if (mFeedState == CinemaFeedState.READY && mPlaybackFocus != null) {
            mPlaybackFocus.evaluateNow();
        }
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
                        getResources(), mLoadedPages, startId, CinemaClip.NEXT_PAGE_SIZE);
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
        if (mPlaybackFocus != null) {
            mPlaybackFocus.evaluateNow();
        }
    }

    void enterEmptyState() {
        mFeedState = CinemaFeedState.EMPTY;
        mActivePosition = AdapterView.INVALID_POSITION;
        mNextCandidatePosition = AdapterView.INVALID_POSITION;
        mScrollingTooFast = false;
        mAdapter.clearClips();
        renderAll();
    }

    private void restorePlaylist() {
        mLoadedPages = 1;
        mFeedState = CinemaFeedState.READY;
        populateAdapterForCurrentState();
        renderAll();
        if (mPlaybackFocus != null) {
            mPlaybackFocus.evaluateNow();
        }
    }

    private void onScrollStateChanged(final ScrollState scrollState) {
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

    private void onPlaybackFocusChanged(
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

    private void onTileEntered(final TileExposure tile) {
        final Long id = tile.getStableId();
        final long key = id != null ? id.longValue() : (long) tile.getPosition();
        if (mImpressedIds.add(Long.valueOf(key))) {
            renderStatus();
        }
    }

    private void renderAll() {
        final boolean ready = mFeedState == CinemaFeedState.READY;
        mList.setVisibility(ready ? View.VISIBLE : View.GONE);
        mErrorPanel.setVisibility(mFeedState == CinemaFeedState.ERROR ? View.VISIBLE : View.GONE);
        mEmptyPanel.setVisibility(mFeedState == CinemaFeedState.EMPTY ? View.VISIBLE : View.GONE);
        renderPosterAndStatus();
    }

    private void renderPosterAndStatus() {
        final CinemaPlaybackSnapshot state = snapshot();
        mAdapter.updatePlaybackFocus(mList, state);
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

    boolean isManuallyPausedForTest() {
        return mManuallyPaused;
    }

    int prefetchTargetCountForTest() {
        return mPrefetcher == null ? 0 : mPrefetcher.size();
    }

    ActivePlaybackFocusController playbackFocusForTest() {
        return mPlaybackFocus;
    }

    CinemaSeekCoalescer seekCoalescerForTest() {
        return mSeekCoalescer;
    }

    CinemaAdapter adapterForTest() {
        return mAdapter;
    }

    int impressionCountForTest() {
        return mImpressedIds.size();
    }

    int prefetchCountForTest() {
        return mPrefetchCount;
    }

    boolean isTornDownForTest() {
        return mPlaybackFocus == null
                && mTileExposure == null
                && mMediaForecast == null
                && mPrefetcher == null
                && mCinemaWarmer == null
                && mAdpfSink == null;
    }

    private static final class ActionClickListener implements View.OnClickListener {
        private final CoastalCinemaActivity mActivity;

        private ActionClickListener(final CoastalCinemaActivity activity) {
            mActivity = activity;
        }

        @Override
        public void onClick(final View view) {
            mActivity.handleActionClick(view.getId());
        }
    }

    private static final class OfflineToggleListener
            implements CompoundButton.OnCheckedChangeListener {
        private final CoastalCinemaActivity mActivity;

        private OfflineToggleListener(final CoastalCinemaActivity activity) {
            mActivity = activity;
        }

        @Override
        public void onCheckedChanged(final CompoundButton buttonView, final boolean isChecked) {
            mActivity.handleOfflineToggled(isChecked);
        }
    }

    private static final class CinemaScrollListener implements OnScrollListener {
        private final CoastalCinemaActivity mActivity;

        private CinemaScrollListener(final CoastalCinemaActivity activity) {
            mActivity = activity;
        }

        @Override
        public void onScrolled(final AbstractAdapterView<?, ?> view, final int displacement) {}

        @Override
        public void onScrollStateChanged(
                final AbstractAdapterView<?, ?> view, final ScrollState scrollState) {
            mActivity.onScrollStateChanged(scrollState);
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
        private final CoastalCinemaActivity mActivity;

        private PlaybackFocusListener(final CoastalCinemaActivity activity) {
            mActivity = activity;
        }

        @Override
        public void onActivePlaybackItemChanged(
                final int activePosition,
                final long activeStableId,
                final int nextCandidatePosition,
                final long nextCandidateStableId,
                final boolean scrollingTooFast) {
            mActivity.onPlaybackFocusChanged(
                    activePosition, nextCandidatePosition, scrollingTooFast);
        }
    }

    private static final class ExposureListener implements OnTileExposureListener {
        private final CoastalCinemaActivity mActivity;

        private ExposureListener(final CoastalCinemaActivity activity) {
            mActivity = activity;
        }

        @Override
        public void onTileEntered(final TileExposure tile) {
            mActivity.onTileEntered(tile);
        }

        @Override
        public void onTileExited(final TileExposure tile) {}
    }

    private static final class PrefetchListener implements CinemaMediaPrefetcher.Listener {
        private final CoastalCinemaActivity mActivity;

        private PrefetchListener(final CoastalCinemaActivity activity) {
            mActivity = activity;
        }

        @Override
        public void onPrefetched() {
            mActivity.mPrefetchCount++;
            mActivity.renderStatus();
        }
    }
}
