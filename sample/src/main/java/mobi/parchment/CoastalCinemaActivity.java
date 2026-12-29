// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import android.app.ActionBar;
import android.app.Activity;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.Nullable;
import com.bumptech.glide.Glide;
import com.bumptech.glide.RequestManager;
import com.bumptech.glide.request.target.Target;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import mobi.parchment.adpf.AdpfWorkloadHintSink;
import mobi.parchment.generated.CinemaClipRowFactory;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.ActivePlaybackFocusController;
import mobi.parchment.widget.adapterview.AsyncPoolWarmer;
import mobi.parchment.widget.adapterview.HapticDetentConfig;
import mobi.parchment.widget.adapterview.MediaForecastSubscription;
import mobi.parchment.widget.adapterview.MediaTarget;
import mobi.parchment.widget.adapterview.OnActivePlaybackItemListener;
import mobi.parchment.widget.adapterview.OnScrollListener;
import mobi.parchment.widget.adapterview.OnTileExposureListener;
import mobi.parchment.widget.adapterview.OnUpcomingMediaListener;
import mobi.parchment.widget.adapterview.PlaybackEligibilityPredicate;
import mobi.parchment.widget.adapterview.PlaybackFocusConfig;
import mobi.parchment.widget.adapterview.ScrollState;
import mobi.parchment.widget.adapterview.SnapAlignment;
import mobi.parchment.widget.adapterview.TileExposure;
import mobi.parchment.widget.adapterview.TileExposureSubscription;
import mobi.parchment.widget.adapterview.listview.ListView;

public final class CoastalCinemaActivity extends Activity {
    private enum FeedState {
        READY,
        ERROR,
        EMPTY
    }

    private static final String STATE_FEED = "feedState";
    private static final String STATE_OFFLINE = "offlineCache";
    private static final String STATE_MANUALLY_PAUSED = "manuallyPaused";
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
    private static final long MILLIS_PER_SECOND = 1_000L;
    private static final long SECONDS_PER_MINUTE = 60L;
    private static final float FALLBACK_ART_WIDTH_DP = 96f;
    private static final float FALLBACK_ART_HEIGHT_DP = 88f;
    private static final long POSTER_DEBOUNCE_MS = 120L;
    private static final int MENU_CLEAR_PLAYLIST_ID = 1001;

    private final CinemaSeekCoalescer mSeekCoalescer = new CinemaSeekCoalescer();
    private final LinkedHashSet<Long> mImpressedIds = new LinkedHashSet<>();
    private final LinkedHashMap<MediaTarget, Target<Bitmap>> mPrefetchTargets =
            new LinkedHashMap<>();

    private FeedState mFeedState = FeedState.READY;
    private boolean mOfflineCache;
    private boolean mManuallyPaused;
    private int mLoadedPages = 1;
    private int mActivePosition = AdapterView.INVALID_POSITION;
    private int mNextCandidatePosition = AdapterView.INVALID_POSITION;
    private boolean mScrollingTooFast;
    private boolean mWasScrolling;
    private int mPrefetchCount;
    private int mFallbackArtWidthPx;
    private int mFallbackArtHeightPx;
    private boolean mPosterInitialized;
    private int mPendingPosterArtRes;
    private int mPendingPosterCrop = -1;
    private int mDisplayedPosterArtRes;
    private int mDisplayedPosterCrop = -1;
    private int mHandledKeyCode = KeyEvent.KEYCODE_UNKNOWN;

    private ListView<CinemaAdapter> mList;
    private CinemaAdapter mAdapter;
    private TextView mStatusView;
    private View mPlayerHeader;
    private CoastImage mPosterArt;
    private TextView mPosterTitle;
    private TextView mPosterBadge;
    private TextView mTimecodeView;
    private CheckBox mOfflineToggle;
    private View mErrorPanel;
    private View mEmptyPanel;
    private RequestManager mImageRequests;
    @Nullable private TvAudioFeedback mAudio;
    @Nullable private TvControllerHintBar mHintBar;
    private boolean mTvMode;
    private final Runnable mPosterArtRunnable = new PosterArtRunnable(this);

    private ActivePlaybackFocusController mPlaybackFocus;
    private TileExposureSubscription mTileExposure;
    private MediaForecastSubscription mMediaForecast;
    private AsyncPoolWarmer mPoolWarmer;
    private AdpfWorkloadHintSink mAdpfSink;
    private OnScrollListener mScrollListener;

    @Override
    protected void onCreate(final Bundle savedState) {
        super.onCreate(savedState);
        setContentView(R.layout.activity_coastal_cinema);
        setTitle(R.string.coastal_cinema_title);
        mTvMode = TvMode.isTelevision(this);
        final ActionBar actionBar = getActionBar();
        if (actionBar != null) {
            if (mTvMode) {
                actionBar.hide();
            } else {
                actionBar.setDisplayHomeAsUpEnabled(true);
            }
        }
        mAudio = mTvMode ? new TvAudioFeedback(this) : null;

        final float density = Math.max(1f, getResources().getDisplayMetrics().density);
        mFallbackArtWidthPx = Math.round(FALLBACK_ART_WIDTH_DP * density);
        mFallbackArtHeightPx = Math.round(FALLBACK_ART_HEIGHT_DP * density);

        restoreSavedState(savedState);

        mStatusView = findViewById(R.id.cinema_status);
        mPlayerHeader = findViewById(R.id.cinema_player_header);
        mPosterArt = findViewById(R.id.cinema_poster_art);
        mPosterTitle = findViewById(R.id.cinema_poster_title);
        mPosterBadge = findViewById(R.id.cinema_poster_badge);
        mTimecodeView = findViewById(R.id.cinema_timecode);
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
            if (mTvMode) {
                clearButton.setVisibility(View.VISIBLE);
            }
        }
        if (mTvMode) {
            final View root = findViewById(R.id.cinema_root);
            TvFocusHelper.disableClippingForFocus(mList);
            mList.setFocusAlignment(SnapAlignment.keyline(0.25, 0));
            if (mAudio != null) {
                mAudio.manageNavigationAudio(mList);
            }
            final View cinemaContent = findViewById(R.id.cinema_content);
            final TvControllerHintBar existingBar = findViewById(R.id.tv_hint_bar);
            if (existingBar != null) {
                existingBar.setVisibility(View.VISIBLE);
                existingBar.setHintText(R.string.tv_hint_cinema);
                existingBar.bindAudioFeedback(mAudio);
                mHintBar = existingBar;
                if (cinemaContent != null) {
                    TvMode.applyTopAndHorizontalOverscanPadding(cinemaContent);
                } else if (root != null) {
                    TvMode.applyTopAndHorizontalOverscanPadding(root);
                    existingBar.setPadding(
                            0, existingBar.getPaddingTop(), 0, existingBar.getPaddingBottom());
                }
            } else if (root instanceof LinearLayout) {
                TvMode.applyTopAndHorizontalOverscanPadding(root);
                mHintBar =
                        TvControllerHintBar.attachIfTv(
                                (LinearLayout) root, R.string.tv_hint_cinema, mAudio);
            }
            if (cinemaContent != null) {
                applyTvCompactControlHeights();
            }
        }

        mOfflineToggle.setChecked(mOfflineCache);
        mOfflineToggle.setOnCheckedChangeListener(new OfflineToggleListener(this));

        mAdapter = new CinemaAdapter(getResources(), CinemaClipRowFactory.INSTANCE);
        populateAdapterForCurrentState();
        mAdapter.updatePlaybackFocus(
                null, mActivePosition, mNextCandidatePosition, mScrollingTooFast, mManuallyPaused);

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

        mPoolWarmer = new AsyncPoolWarmer(this);
        mPoolWarmer.warm(mList, CinemaClipRowFactory.INSTANCE, 0, WARM_ROW_COUNT);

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
        mImageRequests = Glide.with(mList);
        mMediaForecast = mList.observeUpcomingMedia(new PrefetchListener(this));

        renderAll();
        if (mTvMode && mFeedState == FeedState.READY) {
            TvFocusHelper.requestInitialContentFocus(mList);
        }
    }

    private void applyTvCompactControlHeights() {
        final int buttonMinHeight = TvMode.dpPx(this, 38);
        final int[] buttonIds = {
            R.id.cinema_next_page,
            R.id.cinema_simulate_error,
            R.id.cinema_clear_playlist,
            R.id.cinema_seek_15,
            R.id.cinema_seek_30,
            R.id.cinema_flush_seek,
            R.id.cinema_replace_src
        };
        for (int index = 0; index < buttonIds.length; index++) {
            final View button = findViewById(buttonIds[index]);
            if (button instanceof Button) {
                ((Button) button).setMinHeight(buttonMinHeight);
                button.setMinimumHeight(buttonMinHeight);
            }
        }
        final int checkMinHeight = TvMode.dpPx(this, 36);
        mOfflineToggle.setMinHeight(checkMinHeight);
        mOfflineToggle.setMinimumHeight(checkMinHeight);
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
        return UpIsBack.handles(this, item) || super.onOptionsItemSelected(item);
    }

    @Override
    protected void onSaveInstanceState(final Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(STATE_FEED, mFeedState.name());
        outState.putBoolean(STATE_OFFLINE, mOfflineCache);
        outState.putBoolean(STATE_MANUALLY_PAUSED, mManuallyPaused);
        outState.putInt(STATE_PAGES, mLoadedPages);
        outState.putInt(STATE_PREFETCH_COUNT, mPrefetchCount);
        outState.putBundle(STATE_SEEK, mSeekCoalescer.saveState());
        final long[] impressions = new long[mImpressedIds.size()];
        int index = 0;
        for (final Long id : mImpressedIds) {
            impressions[index++] = id.longValue();
        }
        outState.putLongArray(STATE_IMPRESSIONS, impressions);
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (mAudio != null) {
            mAudio.onStart();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (mAudio != null) {
            mAudio.onResume();
        }
        if (mHintBar != null) {
            mHintBar.refreshSoundChip();
        }
    }

    @Override
    protected void onStop() {
        if (mAudio != null) {
            mAudio.onStop();
        }
        super.onStop();
    }

    @Override
    public void onTrimMemory(final int level) {
        super.onTrimMemory(level);
        Glide.get(this).trimMemory(level);
        if (level >= TRIM_MEMORY_UI_HIDDEN) {
            clearPrefetchTargets();
            if (mPoolWarmer != null) {
                mPoolWarmer.close();
                mPoolWarmer = null;
            }
        }
    }

    @Override
    public void onLowMemory() {
        super.onLowMemory();
        Glide.get(this).clearMemory();
        clearPrefetchTargets();
    }

    @Override
    public boolean dispatchKeyEvent(final KeyEvent event) {
        final int keyCode = event.getKeyCode();
        final int action = event.getAction();
        if (action == KeyEvent.ACTION_UP && mHandledKeyCode == keyCode) {
            mHandledKeyCode = KeyEvent.KEYCODE_UNKNOWN;
            return true;
        }
        if (action == KeyEvent.ACTION_DOWN && event.hasNoModifiers()) {
            if (handleCinemaKeyDown(keyCode, event)) {
                mHandledKeyCode = keyCode;
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    private boolean handleCinemaKeyDown(final int keyCode, final KeyEvent event) {
        final boolean repeating = event.getRepeatCount() > 0;
        if (keyCode == KeyEvent.KEYCODE_M) {
            if (!mTvMode || TvMode.isEditingText(this)) {
                return false;
            }
            if (!repeating && mAudio != null) {
                final boolean on = mAudio.toggleUserEnabled();
                if (mHintBar != null) {
                    mHintBar.refreshSoundChip();
                }
                if (on) {
                    mAudio.playSelectChime();
                }
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                || keyCode == KeyEvent.KEYCODE_MEDIA_PLAY
                || keyCode == KeyEvent.KEYCODE_MEDIA_PAUSE) {
            if (!repeating) {
                togglePlayPause(keyCode);
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_BUTTON_A) {
            final View focused = TvMode.findCurrentFocus(this);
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
                if (mAudio != null) {
                    mAudio.playFocusTick();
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
                if (mAudio != null) {
                    mAudio.playFocusTick();
                }
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_BUTTON_X) {
            if (!repeating) {
                appendNextPage();
                if (mAudio != null) {
                    mAudio.playSelectChime();
                }
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_BUTTON_Y) {
            if (!repeating) {
                mOfflineToggle.setChecked(!mOfflineCache);
                if (mAudio != null) {
                    mAudio.playSelectChime();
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
        mAdapter.updatePlaybackFocus(
                mList, mActivePosition, mNextCandidatePosition, mScrollingTooFast, mManuallyPaused);
        renderPosterAndStatus();
        if (mAudio != null) {
            mAudio.playSelectChime();
        }
    }

    private void clearPrefetchTargets() {
        if (mImageRequests != null) {
            for (final Target<Bitmap> target : mPrefetchTargets.values()) {
                mImageRequests.clear(target);
            }
        }
        mPrefetchTargets.clear();
    }

    @Override
    protected void onDestroy() {
        if (mPosterArt != null) {
            mPosterArt.removeCallbacks(mPosterArtRunnable);
        }
        if (mAudio != null) {
            mAudio.release();
            mAudio = null;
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
        if (mPoolWarmer != null) {
            mPoolWarmer.close();
            mPoolWarmer = null;
        }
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
        clearPrefetchTargets();
        super.onDestroy();
    }

    private void restoreSavedState(final Bundle savedState) {
        if (savedState == null) {
            return;
        }
        mFeedState = FeedState.valueOf(savedState.getString(STATE_FEED, FeedState.READY.name()));
        mOfflineCache = savedState.getBoolean(STATE_OFFLINE, false);
        mManuallyPaused = savedState.getBoolean(STATE_MANUALLY_PAUSED, false);
        mLoadedPages = Math.max(1, savedState.getInt(STATE_PAGES, 1));
        mPrefetchCount = Math.max(0, savedState.getInt(STATE_PREFETCH_COUNT, 0));
        mSeekCoalescer.restoreState(savedState.getBundle(STATE_SEEK));
        final long[] impressions = savedState.getLongArray(STATE_IMPRESSIONS);
        if (impressions != null) {
            for (final long id : impressions) {
                mImpressedIds.add(Long.valueOf(id));
            }
        }
    }

    private void populateAdapterForCurrentState() {
        if (mFeedState == FeedState.EMPTY) {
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
        if (mOfflineCache && mFeedState == FeedState.ERROR) {
            mFeedState = FeedState.READY;
            if (mAdapter.getCount() == 0) {
                populateAdapterForCurrentState();
            }
        }
        renderAll();
        if (mFeedState == FeedState.READY && mPlaybackFocus != null) {
            mPlaybackFocus.evaluateNow();
        }
    }

    private void appendNextPage() {
        if (mFeedState == FeedState.ERROR && !mOfflineCache) {
            return;
        }
        if (mFeedState == FeedState.EMPTY) {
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
        mFeedState = FeedState.ERROR;
        mActivePosition = AdapterView.INVALID_POSITION;
        mNextCandidatePosition = AdapterView.INVALID_POSITION;
        mScrollingTooFast = false;
        mAdapter.updatePlaybackFocus(
                mList, mActivePosition, mNextCandidatePosition, false, mManuallyPaused);
        renderAll();
    }

    private void retryStream() {
        mFeedState = FeedState.READY;
        if (mAdapter.getCount() == 0) {
            populateAdapterForCurrentState();
        }
        renderAll();
        if (mPlaybackFocus != null) {
            mPlaybackFocus.evaluateNow();
        }
    }

    void enterEmptyState() {
        mFeedState = FeedState.EMPTY;
        mActivePosition = AdapterView.INVALID_POSITION;
        mNextCandidatePosition = AdapterView.INVALID_POSITION;
        mScrollingTooFast = false;
        mAdapter.clearClips();
        renderAll();
    }

    private void restorePlaylist() {
        mLoadedPages = 1;
        mFeedState = FeedState.READY;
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
        if (mFeedState != FeedState.READY) {
            return;
        }
        mActivePosition = activePosition;
        mNextCandidatePosition = nextCandidatePosition;
        mScrollingTooFast = scrollingTooFast;
        mAdapter.updatePlaybackFocus(
                mList, activePosition, nextCandidatePosition, scrollingTooFast, mManuallyPaused);
        renderPosterAndStatus();
    }

    private void onTileEntered(final TileExposure tile) {
        final Long id = tile.getStableId();
        final long key = id != null ? id.longValue() : (long) tile.getPosition();
        if (mImpressedIds.add(Long.valueOf(key))) {
            renderStatus();
        }
    }

    private void onMediaRequested(final MediaTarget target) {
        if (mImageRequests == null || isDestroyed()) {
            return;
        }
        final Target<Bitmap> load =
                mAdapter.preload(
                        this, mImageRequests, target, mFallbackArtWidthPx, mFallbackArtHeightPx);
        if (load != null) {
            mPrefetchTargets.put(target, load);
            mPrefetchCount++;
            renderStatus();
        }
    }

    private void onMediaCancelled(final MediaTarget target) {
        final Target<Bitmap> load = mPrefetchTargets.remove(target);
        if (load != null && mImageRequests != null) {
            mImageRequests.clear(load);
        }
    }

    private void renderAll() {
        final boolean ready = mFeedState == FeedState.READY;
        mList.setVisibility(ready ? View.VISIBLE : View.GONE);
        mErrorPanel.setVisibility(mFeedState == FeedState.ERROR ? View.VISIBLE : View.GONE);
        mEmptyPanel.setVisibility(mFeedState == FeedState.EMPTY ? View.VISIBLE : View.GONE);
        renderPosterAndStatus();
    }

    private void renderPosterAndStatus() {
        renderPoster();
        renderStatus();
    }

    private void renderPoster() {
        final CinemaClip active =
                mFeedState == FeedState.READY ? mAdapter.getClipOrNull(mActivePosition) : null;
        final CinemaClip posterClip = active != null ? active : mAdapter.getClipOrNull(0);
        if (posterClip != null) {
            schedulePosterArt(posterClip.getArtworkRes(), posterClip.getCrop());
        } else {
            schedulePosterArt(R.drawable.atlas_light, -1);
        }

        final String titleText;
        final int badgeRes;
        final long durationMs;
        if (mFeedState != FeedState.READY) {
            titleText = getString(R.string.cinema_poster_paused);
            badgeRes = R.string.cinema_badge_paused;
            durationMs = 0L;
        } else if (active != null) {
            titleText = active.getTitle();
            if (mManuallyPaused) {
                badgeRes = R.string.cinema_badge_paused;
            } else {
                badgeRes =
                        mScrollingTooFast
                                ? R.string.cinema_badge_fast_scroll
                                : R.string.cinema_badge_playing;
            }
            durationMs = active.getDurationMs();
        } else if (posterClip != null) {
            titleText = posterClip.getTitle();
            badgeRes =
                    mScrollingTooFast
                            ? R.string.cinema_badge_fast_scroll
                            : R.string.cinema_badge_paused;
            durationMs = posterClip.getDurationMs();
        } else {
            titleText = getString(R.string.cinema_poster_paused);
            badgeRes = R.string.cinema_badge_paused;
            durationMs = 0L;
        }
        mPosterTitle.setText(titleText);
        mPosterBadge.setText(badgeRes);
        mPlayerHeader.setContentDescription(
                getString(R.string.cinema_poster_description, titleText));
        mTimecodeView.setText(formatTimecode(durationMs));
    }

    private String formatTimecode(final long durationMs) {
        final long appliedSec = mSeekCoalescer.getAppliedPositionMs() / MILLIS_PER_SECOND;
        final long durationSec = durationMs / MILLIS_PER_SECOND;
        final int generation = mSeekCoalescer.getSourceGeneration();
        if (mSeekCoalescer.hasPendingSeek()) {
            final long pendingSec = mSeekCoalescer.getPendingPositionMs() / MILLIS_PER_SECOND;
            return getString(
                    R.string.cinema_timecode_pending,
                    appliedSec / SECONDS_PER_MINUTE,
                    appliedSec % SECONDS_PER_MINUTE,
                    pendingSec / SECONDS_PER_MINUTE,
                    pendingSec % SECONDS_PER_MINUTE,
                    durationSec / SECONDS_PER_MINUTE,
                    durationSec % SECONDS_PER_MINUTE,
                    generation);
        }
        return getString(
                R.string.cinema_timecode,
                appliedSec / SECONDS_PER_MINUTE,
                appliedSec % SECONDS_PER_MINUTE,
                durationSec / SECONDS_PER_MINUTE,
                durationSec % SECONDS_PER_MINUTE,
                generation);
    }

    private void renderStatus() {
        if (mFeedState == FeedState.ERROR) {
            mStatusView.setText(R.string.cinema_status_error);
            return;
        }
        if (mFeedState == FeedState.EMPTY) {
            mStatusView.setText(R.string.cinema_status_empty);
            return;
        }
        final String none = getString(R.string.cinema_none);
        final String focusLabel =
                mActivePosition == AdapterView.INVALID_POSITION
                        ? none
                        : getString(R.string.cinema_position_tag, mActivePosition);
        final String nextLabel =
                mNextCandidatePosition == AdapterView.INVALID_POSITION
                        ? none
                        : getString(R.string.cinema_position_tag, mNextCandidatePosition);
        if (mScrollingTooFast) {
            mStatusView.setText(
                    getString(
                            R.string.cinema_status_fast_scroll,
                            focusLabel,
                            nextLabel,
                            mImpressedIds.size(),
                            mPrefetchCount,
                            mSeekCoalescer.getSourceGeneration()));
        } else if (mOfflineCache) {
            mStatusView.setText(
                    getString(
                            R.string.cinema_status_offline,
                            focusLabel,
                            nextLabel,
                            mImpressedIds.size(),
                            mPrefetchCount,
                            mSeekCoalescer.getSourceGeneration()));
        } else {
            mStatusView.setText(
                    getString(
                            R.string.cinema_status_ready,
                            focusLabel,
                            nextLabel,
                            mImpressedIds.size(),
                            mPrefetchCount,
                            mSeekCoalescer.getAppliedCount(),
                            mSeekCoalescer.getDroppedCount(),
                            mSeekCoalescer.getSourceGeneration()));
        }
    }

    private void schedulePosterArt(final int artworkRes, final int crop) {
        if (!mPosterInitialized) {
            mPosterInitialized = true;
            applyPosterArtNow(artworkRes, crop);
            return;
        }
        if (mDisplayedPosterArtRes == artworkRes && mDisplayedPosterCrop == crop) {
            mPosterArt.removeCallbacks(mPosterArtRunnable);
            return;
        }
        mPendingPosterArtRes = artworkRes;
        mPendingPosterCrop = crop;
        mPosterArt.removeCallbacks(mPosterArtRunnable);
        mPosterArt.postDelayed(mPosterArtRunnable, POSTER_DEBOUNCE_MS);
    }

    private void applyPendingPosterArt() {
        if (isDestroyed() || mPosterArt == null || mPendingPosterArtRes == 0) {
            return;
        }
        applyPosterArtNow(mPendingPosterArtRes, mPendingPosterCrop);
    }

    private void applyPosterArtNow(final int artworkRes, final int crop) {
        mDisplayedPosterArtRes = artworkRes;
        mDisplayedPosterCrop = crop;
        if (crop >= 0) {
            mPosterArt.show(artworkRes, crop);
        } else {
            mPosterArt.showCentered(artworkRes);
        }
    }

    @Nullable
    TvAudioFeedback audioForTest() {
        return mAudio;
    }

    boolean isManuallyPausedForTest() {
        return mManuallyPaused;
    }

    int prefetchTargetCountForTest() {
        return mPrefetchTargets.size();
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
                && mPoolWarmer == null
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

    private static final class PrefetchListener implements OnUpcomingMediaListener {
        private final CoastalCinemaActivity mActivity;

        private PrefetchListener(final CoastalCinemaActivity activity) {
            mActivity = activity;
        }

        @Override
        public void onMediaRequested(final MediaTarget target) {
            mActivity.onMediaRequested(target);
        }

        @Override
        public void onMediaCancelled(final MediaTarget target) {
            mActivity.onMediaCancelled(target);
        }
    }

    private static final class PosterArtRunnable implements Runnable {
        private final CoastalCinemaActivity mActivity;

        private PosterArtRunnable(final CoastalCinemaActivity activity) {
            mActivity = activity;
        }

        @Override
        public void run() {
            mActivity.applyPendingPosterArt();
        }
    }
}
