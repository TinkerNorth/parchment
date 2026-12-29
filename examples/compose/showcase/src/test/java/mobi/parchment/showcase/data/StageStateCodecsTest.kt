// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.data

import mobi.parchment.showcase.domain.CustomStudioLayout
import mobi.parchment.showcase.domain.CustomStudioOrientation
import mobi.parchment.showcase.domain.CustomStudioSnap
import mobi.parchment.showcase.domain.stages.MediaBrowserState
import mobi.parchment.showcase.domain.stages.MediaPages
import mobi.parchment.showcase.domain.stages.MediaSeekState
import mobi.parchment.showcase.domain.stages.initialStudioConfig
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
internal class StageStateCodecsTest {
    @Test
    fun pauseSelectionSeenIdsAndPendingSeekSurviveRestoration() {
        val state =
            MediaBrowserState(5001L)
                .recordImpression(5002L)
                .select(5003L)
                .copy(
                    playbackPaused = true,
                    offlineCache = true,
                    pages = MediaPages().previous(),
                    seek = MediaSeekState().request(15_000L).request(30_000L),
                )
        val restored = restoreMediaState(state.toBundle(), 5001L)
        assertEquals(state, restored)
        assertEquals(1, restored.recordImpression(5002L).impressions)
        assertEquals(30_000L, restored.seek.flush().appliedPositionMs)
    }

    @Test
    fun allCatalogIdsAreContiguousAndFitInTheSavedImpressionWord() {
        val initial = MediaBrowserState(buildMediaPage(0)[0].id)
        var seen = initial
        var ordinal = 0
        for (page in 0 until MediaPages.TOTAL_PAGES) {
            for (clip in buildMediaPage(page).items) {
                assertEquals(initial.firstClipId + ordinal, clip.id)
                seen = seen.recordImpression(clip.id)
                ordinal++
            }
        }
        assertEquals(ordinal, restoreMediaState(seen.toBundle(), initial.firstClipId).impressions)
    }

    @Test
    fun studioLayoutAxisAndOptionsRestoreTogether() {
        val state =
            initialStudioConfig().copy(
                layout = CustomStudioLayout.PAGER,
                orientation = CustomStudioOrientation.HORIZONTAL,
                snap = CustomStudioSnap.END,
                columns = 4,
                spacingDp = 0,
                circular = true,
                reverseLayout = true,
                showDividers = true,
                reducedMotion = true,
            )
        assertEquals(state, restoreStudioConfig(state.toBundle()))
    }
}
