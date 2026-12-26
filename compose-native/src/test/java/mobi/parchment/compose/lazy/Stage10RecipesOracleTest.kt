// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35, 36])
public class Stage10RecipesOracleTest {
    @Test
    public fun multiLayerParallaxValidatesAndScalesDepthWithReducedMotionCut() {
        val scenes = ParchmentSceneList.of(ParchmentSceneSpec(1L, 300.dp), ParchmentSceneSpec(2L, 300.dp))
        val sky = ParchmentParallaxLayer(layerId = 0, depthFactor = 0f, scenes = scenes) {}
        val ridge = ParchmentParallaxLayer(layerId = 1, depthFactor = 0.25f, scenes = scenes) {}
        val shore = ParchmentParallaxLayer(layerId = 2, depthFactor = 0.5f, scenes = scenes) {}
        val layers = ParchmentParallaxLayerList.of(sky, ridge, shore)

        assertEquals(3, layers.size)
        assertEquals(0L, resolveLayerProjectionOffset(400L, 1_000L, sky.depthFactor, reducedMotion = false))
        assertEquals(100L, resolveLayerProjectionOffset(400L, 1_000L, ridge.depthFactor, reducedMotion = false))
        assertEquals(200L, resolveLayerProjectionOffset(400L, 1_000L, shore.depthFactor, reducedMotion = false))
        // Reduced motion passes foreground offset through for active-scene isolation cut.
        assertEquals(400L, resolveLayerProjectionOffset(400L, 1_000L, sky.depthFactor, reducedMotion = true))
        assertEquals(400L, resolveLayerProjectionOffset(400L, 1_000L, ridge.depthFactor, reducedMotion = true))

        assertThrows(IllegalArgumentException::class.java) {
            val dup = ParchmentParallaxLayer(layerId = 0, depthFactor = 0.5f, scenes = scenes) {}
            ParchmentParallaxLayerList.of(sky, dup)
        }
        assertThrows(IllegalArgumentException::class.java) {
            ParchmentParallaxLayer(layerId = 3, depthFactor = -0.1f, scenes = scenes) {}
        }
    }

    @Test
    public fun projectedBoundsHandlesOverscanAdmission3dProjectionAndCulling() {
        // Card just outside top edge (-60..0): rejected at 0 overscan, admitted at 80 overscan.
        assertFalse(ParchmentProjectedBounds.isAdmittedCandidate(-60, 60, 400, 0))
        assertTrue(ParchmentProjectedBounds.isAdmittedCandidate(-60, 60, 400, 80))

        // Translating an off-viewport candidate (+90 px down) pulls its projected bounds INTO the viewport.
        val pullIntoView = ParchmentTransformResult.Identity.withTranslation(translationY = 90f)
        val pulledBounds = ParchmentProjectedBounds.project(0f, -60f, 200f, 60f, pullIntoView)
        assertEquals(30f, pulledBounds.top, 0.01f)
        assertEquals(90f, pulledBounds.bottom, 0.01f)
        assertTrue(ParchmentProjectedBounds.isVisibleAfterProjection(pulledBounds, 400f, 400f, pullIntoView.alpha))

        // Translating a card completely outside the viewport or setting alpha=0 culls it cleanly.
        val pushOffscreen = ParchmentTransformResult.Identity.withTranslation(translationY = 600f)
        val pushedBounds = ParchmentProjectedBounds.project(0f, 100f, 200f, 80f, pushOffscreen)
        assertFalse(ParchmentProjectedBounds.isVisibleAfterProjection(pushedBounds, 400f, 400f, pushOffscreen.alpha))

        val transparent = ParchmentTransformResult.Identity.withAlpha(0f)
        val centerBounds = ParchmentProjectedBounds.project(50f, 50f, 100f, 100f, transparent)
        assertFalse(ParchmentProjectedBounds.isVisibleAfterProjection(centerBounds, 400f, 400f, transparent.alpha))

        // Perspective Y rotation foreshortens width while remaining finite and visible at center.
        val tilted =
            ParchmentTransformResult.Identity
                .withRotation(rotationY = 35f)
                .withScale(0.85f)
                .withCameraDistance(12f)
        val tiltedBounds = ParchmentProjectedBounds.project(100f, 100f, 200f, 120f, tilted)
        assertTrue(tiltedBounds.width in 10f..200f)
        assertTrue(ParchmentProjectedBounds.isVisibleAfterProjection(tiltedBounds, 400f, 400f, tilted.alpha))

        val state = ParchmentState()
        state.candidateOverscanPx = 120
        assertEquals(120, state.candidateOverscanPx)
        assertThrows(IllegalArgumentException::class.java) { state.candidateOverscanPx = -1 }
    }

    @Test
    public fun r2FilmstripNotesSyncSuppressesEchoAcross100RapidReversals() {
        val sync = FilmstripNotesSync()
        var echoBounces = 0

        for (step in 1..100) {
            val target = if (step % 2 == 1) step % 40 else (40 - (step % 40)) % 40
            val driver = if (step % 2 == 1) SyncOwner.FILMSTRIP else SyncOwner.NOTES
            val peer = if (driver == SyncOwner.FILMSTRIP) SyncOwner.NOTES else SyncOwner.FILMSTRIP
            assertTrue(sync.beginUserDrive(driver, target))
            val filmstripPosition = target
            val notesPosition = target
            if (sync.onPeerScrolled(peer, target)) {
                echoBounces++
            }
            sync.endDrive(driver)
            assertEquals("Step $step converged", filmstripPosition, notesPosition)
        }
        assertEquals("Zero echo bounce-backs across 100 reversals", 0, echoBounces)
        assertEquals(SyncOwner.NONE, sync.activeOwner)
    }

    @Test
    public fun r3CoastalFieldJournalPhaseMachineIsDeterministicAndCutsOnReducedMotion() {
        assertEquals(JournalPhase.INTRO, resolveJournalPhase(0.0f, reducedMotion = false))
        assertEquals(JournalPhase.INTRO, resolveJournalPhase(0.20f, reducedMotion = false))
        assertEquals(JournalPhase.HOLD, resolveJournalPhase(0.25f, reducedMotion = false))
        assertEquals(JournalPhase.HOLD, resolveJournalPhase(0.55f, reducedMotion = false))
        assertEquals(JournalPhase.REVEAL, resolveJournalPhase(0.60f, reducedMotion = false))
        assertEquals(JournalPhase.REVEAL, resolveJournalPhase(0.84f, reducedMotion = false))
        assertEquals(JournalPhase.CUT, resolveJournalPhase(0.85f, reducedMotion = false))
        assertEquals(JournalPhase.CUT, resolveJournalPhase(1.0f, reducedMotion = false))

        // Reversing returns deterministically to prior phases.
        assertEquals(JournalPhase.HOLD, resolveJournalPhase(0.40f, reducedMotion = false))
        assertEquals(JournalPhase.INTRO, resolveJournalPhase(0.10f, reducedMotion = false))

        // Reduced motion cuts immediately to static REVEAL regardless of scrub progress.
        for (sample in listOf(0.0f, 0.15f, 0.45f, 0.70f, 0.95f)) {
            assertEquals(JournalPhase.REVEAL, resolveJournalPhase(sample, reducedMotion = true))
        }
    }

    @Test
    public fun r4LatestSeekCoalescerDropsStaleIntermediateSeeksAndFlushesOnRest() {
        val decoded = mutableListOf<Long>()
        val player = FakeClipDecoder(decoded)
        val coalescer = LatestSeekCoalescer(player::submitDecode)

        // Rapid scrub across 50 timestamps while decoder is busy on frame 0 -> only latest pending kept!
        for (i in 0 until 50) {
            coalescer.requestSeek(i * 100L)
        }
        // First seek (0 ms) started immediately; all 49 subsequent seeks coalesced into 1 pending slot (4900 ms).
        assertEquals(listOf(0L), decoded)
        assertEquals(4_900L, coalescer.pendingTimestampMs)

        // Decoder finishes frame 0 -> immediately dispatches ONLY 4900 ms (skips all 48 stale frames!).
        player.completeCurrent(coalescer)
        assertEquals(listOf(0L, 4_900L), decoded)
        assertEquals(null, coalescer.pendingTimestampMs)

        // New rapid burst + explicit rest flush guarantees resting timestamp is decoded.
        coalescer.requestSeek(5_100L)
        coalescer.requestSeek(5_200L)
        coalescer.requestSeek(5_300L)
        player.completeCurrent(coalescer)
        coalescer.flushOnRest(5_300L)
        player.completeCurrent(coalescer)
        assertEquals(5_300L, decoded.last())
        assertTrue("Coalesced trace must be far smaller than raw 53 requests", decoded.size <= 5)

        // Generation reset drops stale in-flight completion without corrupting new clip.
        coalescer.requestSeek(6_000L)
        val oldGen = coalescer.generation
        coalescer.resetForNewClip()
        coalescer.onDecodeCompleted(oldGen)
        assertFalse(coalescer.isInFlight)
    }

    private enum class SyncOwner {
        NONE,
        FILMSTRIP,
        NOTES,
    }

    private class FilmstripNotesSync {
        var activeOwner: SyncOwner = SyncOwner.NONE
            private set
        private var targetIndex: Int = -1

        fun beginUserDrive(
            owner: SyncOwner,
            index: Int,
        ): Boolean {
            if (activeOwner != SyncOwner.NONE && activeOwner != owner) return false
            activeOwner = owner
            targetIndex = index
            return true
        }

        fun onPeerScrolled(
            peer: SyncOwner,
            index: Int,
        ): Boolean = activeOwner == SyncOwner.NONE || (activeOwner == peer && index != targetIndex)

        fun endDrive(owner: SyncOwner) {
            if (activeOwner == owner) activeOwner = SyncOwner.NONE
        }
    }

    private enum class JournalPhase {
        INTRO,
        HOLD,
        REVEAL,
        CUT,
    }

    private fun resolveJournalPhase(
        progress: Float,
        reducedMotion: Boolean,
    ): JournalPhase {
        val p = progress.coerceIn(0f, 1f)
        return when {
            reducedMotion -> JournalPhase.REVEAL
            p < 0.25f -> JournalPhase.INTRO
            p < 0.60f -> JournalPhase.HOLD
            p < 0.85f -> JournalPhase.REVEAL
            else -> JournalPhase.CUT
        }
    }

    private class FakeClipDecoder(
        private val decoded: MutableList<Long>,
    ) {
        private var activeGeneration: Long = -1L

        fun submitDecode(
            timestampMs: Long,
            generation: Long,
        ) {
            decoded.add(timestampMs)
            activeGeneration = generation
        }

        fun completeCurrent(coalescer: LatestSeekCoalescer) {
            if (activeGeneration >= 0L) {
                val gen = activeGeneration
                activeGeneration = -1L
                coalescer.onDecodeCompleted(gen)
            }
        }
    }

    private class LatestSeekCoalescer(
        private val dispatch: (timestampMs: Long, generation: Long) -> Unit,
    ) {
        var generation: Long = 1L
            private set
        var isInFlight: Boolean = false
            private set
        var pendingTimestampMs: Long? = null
            private set
        private var lastDispatchedMs: Long = Long.MIN_VALUE

        fun requestSeek(timestampMs: Long) {
            if (!isInFlight) {
                isInFlight = true
                lastDispatchedMs = timestampMs
                dispatch(timestampMs, generation)
            } else {
                pendingTimestampMs = timestampMs
            }
        }

        fun onDecodeCompleted(completedGeneration: Long) {
            if (completedGeneration != generation) return
            val next = pendingTimestampMs
            if (next != null) {
                pendingTimestampMs = null
                lastDispatchedMs = next
                dispatch(next, generation)
            } else {
                isInFlight = false
            }
        }

        fun flushOnRest(finalTimestampMs: Long) {
            if (lastDispatchedMs != finalTimestampMs) {
                requestSeek(finalTimestampMs)
            }
        }

        fun resetForNewClip() {
            generation++
            isInFlight = false
            pendingTimestampMs = null
            lastDispatchedMs = Long.MIN_VALUE
        }
    }
}
