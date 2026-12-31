// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.ui.feature.cinema;

import android.app.Activity;
import android.content.res.Resources;
import android.view.View;
import android.widget.AdapterView;
import android.widget.TextView;
import mobi.parchment.data.CinemaClip;
import mobi.parchment.domain.cinema.CinemaFeedState;
import mobi.parchment.domain.cinema.CinemaPlaybackSnapshot;
import mobi.parchment.domain.cinema.CinemaSeekCoalescer;
import mobi.parchment.sample.R;
import mobi.parchment.ui.widget.CoastImage;

public final class CinemaUiMapper {
    private static final long MILLIS_PER_SECOND = 1_000L;
    private static final long SECONDS_PER_MINUTE = 60L;
    private static final long POSTER_DEBOUNCE_MS = 120L;

    private final Resources mResources;
    private final CinemaSeekCoalescer mSeekCoalescer;
    private final Runnable mPosterArtRunnable = new PosterArtRunnable(this);
    private final TextView mStatusView;
    private final View mPlayerHeader;
    private final CoastImage mPosterArt;
    private final TextView mPosterTitle;
    private final TextView mPosterBadge;
    private final TextView mTimecodeView;
    private boolean mClosed;
    private boolean mPosterInitialized;
    private int mPendingPosterArtRes;
    private int mPendingPosterCrop = -1;
    private int mDisplayedPosterArtRes;
    private int mDisplayedPosterCrop = -1;

    public CinemaUiMapper(final Activity activity, final CinemaSeekCoalescer seekCoalescer) {
        mResources = activity.getResources();
        mSeekCoalescer = seekCoalescer;
        mStatusView = activity.findViewById(R.id.cinema_status);
        mPlayerHeader = activity.findViewById(R.id.cinema_player_header);
        mPosterArt = activity.findViewById(R.id.cinema_poster_art);
        mPosterTitle = activity.findViewById(R.id.cinema_poster_title);
        mPosterBadge = activity.findViewById(R.id.cinema_poster_badge);
        mTimecodeView = activity.findViewById(R.id.cinema_timecode);
    }

    public void renderPoster(final CinemaPlaybackSnapshot state, final CinemaAdapter adapter) {
        final boolean ready = state.mFeedState == CinemaFeedState.READY;
        final CinemaClip active = ready ? adapter.getClipOrNull(state.mActivePosition) : null;
        final CinemaClip poster = active != null ? active : adapter.getClipOrNull(0);
        if (poster != null) {
            schedulePosterArt(poster.getArtworkRes(), poster.getCrop());
        } else {
            schedulePosterArt(R.drawable.atlas_light, -1);
        }
        final boolean hasPoster = poster != null;
        final String titleText =
                ready && hasPoster
                        ? poster.getTitle()
                        : mResources.getString(R.string.cinema_poster_paused);
        final long durationMs = ready && hasPoster ? poster.getDurationMs() : 0L;
        final CinemaPlaybackSnapshot.Badge badge = state.badge(active != null, hasPoster);
        mPosterTitle.setText(titleText);
        final String badgeText = mResources.getString(badgeResource(badge));
        mPosterBadge.setText(badgeText);
        mPlayerHeader.setContentDescription(
                mResources.getString(R.string.cinema_poster_description, titleText, badgeText));
        mTimecodeView.setText(formatTimecode(durationMs));
    }

    static int badgeResource(final CinemaPlaybackSnapshot.Badge badge) {
        switch (badge) {
            case PLAYING:
                return R.string.cinema_badge_playing;
            case FAST_SCROLL:
                return R.string.cinema_badge_fast_scroll;
            case PAUSED:
            default:
                return R.string.cinema_badge_paused;
        }
    }

    private String formatTimecode(final long durationMs) {
        final long appliedSec = mSeekCoalescer.getAppliedPositionMs() / MILLIS_PER_SECOND;
        final long durationSec = durationMs / MILLIS_PER_SECOND;
        final int generation = mSeekCoalescer.getSourceGeneration();
        if (mSeekCoalescer.hasPendingSeek()) {
            final long pendingSec = mSeekCoalescer.getPendingPositionMs() / MILLIS_PER_SECOND;
            return mResources.getString(
                    R.string.cinema_timecode_pending,
                    appliedSec / SECONDS_PER_MINUTE,
                    appliedSec % SECONDS_PER_MINUTE,
                    pendingSec / SECONDS_PER_MINUTE,
                    pendingSec % SECONDS_PER_MINUTE,
                    durationSec / SECONDS_PER_MINUTE,
                    durationSec % SECONDS_PER_MINUTE,
                    generation);
        }
        return mResources.getString(
                R.string.cinema_timecode,
                appliedSec / SECONDS_PER_MINUTE,
                appliedSec % SECONDS_PER_MINUTE,
                durationSec / SECONDS_PER_MINUTE,
                durationSec % SECONDS_PER_MINUTE,
                generation);
    }

    public void renderStatus(final CinemaPlaybackSnapshot state) {
        if (state.mFeedState == CinemaFeedState.ERROR) {
            mStatusView.setText(R.string.cinema_status_error);
            return;
        }
        if (state.mFeedState == CinemaFeedState.EMPTY) {
            mStatusView.setText(R.string.cinema_status_empty);
            return;
        }
        final String focusLabel = positionLabel(state.mActivePosition);
        final String nextLabel = positionLabel(state.mNextCandidatePosition);
        if (state.mScrollingTooFast || state.mOfflineCache) {
            final int label =
                    state.mScrollingTooFast
                            ? R.string.cinema_status_fast_scroll
                            : R.string.cinema_status_offline;
            mStatusView.setText(
                    mResources.getString(
                            label,
                            focusLabel,
                            nextLabel,
                            state.mImpressions,
                            state.mPrefetchCount,
                            mSeekCoalescer.getSourceGeneration()));
        } else {
            mStatusView.setText(
                    mResources.getString(
                            R.string.cinema_status_ready,
                            focusLabel,
                            nextLabel,
                            state.mImpressions,
                            state.mPrefetchCount,
                            mSeekCoalescer.getAppliedCount(),
                            mSeekCoalescer.getDroppedCount(),
                            mSeekCoalescer.getSourceGeneration()));
        }
    }

    private String positionLabel(final int position) {
        return position == AdapterView.INVALID_POSITION
                ? mResources.getString(R.string.cinema_none)
                : mResources.getString(R.string.cinema_position_tag, position);
    }

    public void close() {
        mClosed = true;
        mPosterArt.removeCallbacks(mPosterArtRunnable);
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
        if (mClosed || mPendingPosterArtRes == 0) {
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

    private static final class PosterArtRunnable implements Runnable {
        private final CinemaUiMapper mMapper;

        private PosterArtRunnable(final CinemaUiMapper mapper) {
            mMapper = mapper;
        }

        @Override
        public void run() {
            mMapper.applyPendingPosterArt();
        }
    }
}
