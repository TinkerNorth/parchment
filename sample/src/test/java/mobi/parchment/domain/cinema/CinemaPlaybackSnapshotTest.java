// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.domain.cinema;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.Test;

public final class CinemaPlaybackSnapshotTest {

    @Test
    public void missingFeedOrMissingPosterAlwaysPausesTheBadge() {
        final CinemaPlaybackSnapshot unavailable = snapshot(CinemaFeedState.ERROR, false, true);
        assertThat(unavailable.badge(true, true)).isEqualTo(CinemaPlaybackSnapshot.Badge.PAUSED);
        final CinemaPlaybackSnapshot ready = snapshot(CinemaFeedState.READY, false, true);
        assertThat(ready.badge(false, false)).isEqualTo(CinemaPlaybackSnapshot.Badge.PAUSED);
        assertThat(ready.badge(false, true)).isEqualTo(CinemaPlaybackSnapshot.Badge.FAST_SCROLL);
    }

    @Test
    public void explicitPauseWinsOverScrollSpeedForAnActiveClip() {
        final CinemaPlaybackSnapshot paused = snapshot(CinemaFeedState.READY, true, true);
        assertThat(paused.badge(true, true)).isEqualTo(CinemaPlaybackSnapshot.Badge.PAUSED);
        final CinemaPlaybackSnapshot ready = snapshot(CinemaFeedState.READY, false, false);
        assertThat(ready.badge(true, true)).isEqualTo(CinemaPlaybackSnapshot.Badge.PLAYING);
        assertThat(ready.badge(false, true)).isEqualTo(CinemaPlaybackSnapshot.Badge.PAUSED);
    }

    private static CinemaPlaybackSnapshot snapshot(
            final CinemaFeedState feed, final boolean paused, final boolean fast) {
        return new CinemaPlaybackSnapshot(feed, false, paused, fast, 4, 5, 8, 12);
    }
}
