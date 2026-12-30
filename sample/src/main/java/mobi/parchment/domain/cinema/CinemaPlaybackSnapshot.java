// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.domain.cinema;

/** One playback update shared by the poster and the status line. */
public final class CinemaPlaybackSnapshot {
    public enum Badge {
        PLAYING,
        PAUSED,
        FAST_SCROLL
    }

    public final CinemaFeedState mFeedState;
    public final boolean mOfflineCache;
    public final boolean mScrollingTooFast;
    public final int mActivePosition;
    public final int mNextCandidatePosition;
    public final int mImpressions;
    public final int mPrefetchCount;
    private final boolean mManuallyPaused;

    public CinemaPlaybackSnapshot(
            final CinemaFeedState feedState,
            final boolean offlineCache,
            final boolean manuallyPaused,
            final boolean scrollingTooFast,
            final int activePosition,
            final int nextCandidatePosition,
            final int impressions,
            final int prefetchCount) {
        mFeedState = feedState;
        mOfflineCache = offlineCache;
        mManuallyPaused = manuallyPaused;
        mScrollingTooFast = scrollingTooFast;
        mActivePosition = activePosition;
        mNextCandidatePosition = nextCandidatePosition;
        mImpressions = impressions;
        mPrefetchCount = prefetchCount;
    }

    public Badge badge(final boolean active, final boolean hasPoster) {
        if (mFeedState != CinemaFeedState.READY || !hasPoster || (active && mManuallyPaused)) {
            return Badge.PAUSED;
        }
        if (mScrollingTooFast) {
            return Badge.FAST_SCROLL;
        }
        return active ? Badge.PLAYING : Badge.PAUSED;
    }
}
