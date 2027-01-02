// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.motion

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.Remeasurement
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import mobi.parchment.compose.lazy.DEFAULT_DECK_DISMISS_THRESHOLD_FRACTION
import mobi.parchment.compose.lazy.DeckReleaseSample
import mobi.parchment.compose.lazy.FLAG_DRAG_PAUSED
import mobi.parchment.compose.lazy.FLAG_LIFECYCLE_ACTIVE
import mobi.parchment.compose.lazy.ParchmentAnchor
import mobi.parchment.compose.lazy.ParchmentAutoPlayController
import mobi.parchment.compose.lazy.ParchmentAutoPlayLoopMode
import mobi.parchment.compose.lazy.ParchmentAxisConfig
import mobi.parchment.compose.lazy.ParchmentBackReturnState
import mobi.parchment.compose.lazy.ParchmentCardDeckState
import mobi.parchment.compose.lazy.ParchmentCardSwipeDirection
import mobi.parchment.compose.lazy.ParchmentCardSwipeDirections
import mobi.parchment.compose.lazy.ParchmentChromeScrollState
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentParallaxLayer
import mobi.parchment.compose.lazy.ParchmentParallaxLayerList
import mobi.parchment.compose.lazy.ParchmentProjectedBounds
import mobi.parchment.compose.lazy.ParchmentSceneList
import mobi.parchment.compose.lazy.ParchmentSceneSpec
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.ParchmentTransformResult
import mobi.parchment.compose.lazy.computeBackReturnGeometry
import mobi.parchment.compose.lazy.internal.core.ListExtentSurface
import mobi.parchment.compose.lazy.internal.core.ScrollTargetResolver
import mobi.parchment.compose.lazy.internal.motion.MultiLayerParallaxCache
import mobi.parchment.compose.lazy.internal.motion.ParallaxSceneEntry
import mobi.parchment.compose.lazy.internal.motion.ParallaxSurface
import mobi.parchment.compose.lazy.internal.motion.PreparedParallaxLayer
import mobi.parchment.compose.lazy.internal.motion.resolveLayerProjectionOffset
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.resolveDeckCommitDirection
import mobi.parchment.compose.lazy.testing.AlwaysAllowSaverScope
import mobi.parchment.compose.lazy.testing.FakeMonotonicFrameClock
import mobi.parchment.widget.adapterview.ParallaxOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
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
    public fun linkedParchmentStatesSynchronizeBidirectionallyWithEchoSuppression() {
        runBlocking {
            val filmstrip = LinkedParchmentSurface(itemCount = 50, itemExtentPx = 100, viewportExtent = 400)
            val notes = LinkedParchmentSurface(itemCount = 50, itemExtentPx = 240, viewportExtent = 600)
            val syncScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
            val tracker = LinkedSyncTracker()
            val jobs = launchLinkedSyncCollectors(syncScope, filmstrip.state, notes.state, tracker)

            try {
                for (step in 1..100) {
                    val target = if (step % 2 == 1) (step % 39) + 1 else 40 - (step % 39)
                    val driver = if (step % 2 == 1) filmstrip else notes
                    val peer = if (step % 2 == 1) notes else filmstrip
                    if (driver.state.firstVisibleItemIndex == target) continue

                    val driverGenBefore = driver.state.scrollCommandGeneration
                    val peerGenBefore = peer.state.scrollCommandGeneration
                    driver.state.scrollToItem(target)
                    Snapshot.sendApplyNotifications()
                    yield()
                    yield()

                    assertEquals(driverGenBefore + 1, driver.state.scrollCommandGeneration)
                    assertEquals(peerGenBefore + 1, peer.state.scrollCommandGeneration)
                    assertEquals(filmstrip.state.firstVisibleItemIndex, notes.state.firstVisibleItemIndex)
                    assertEquals(filmstrip.expectedOffsetFor(target), filmstrip.state.scrollOffsetPixels)
                    assertEquals(notes.expectedOffsetFor(target), notes.state.scrollOffsetPixels)
                }

                assertTrue("Expected real bidirectional snapshotFlow peer syncs", tracker.syncedPeerWrites >= 90)
                assertEquals(
                    "Every peer sync emission must be suppressed as an echo",
                    tracker.syncedPeerWrites,
                    tracker.suppressedEchoes,
                )
                assertEquals("Zero echo bounce-backs across reversals", 0, tracker.escapedEchoes)
                assertEquals(-1, tracker.pendingEchoForNotes)
                assertEquals(-1, tracker.pendingEchoForFilmstrip)
                assertNotNull(assertThrows(IllegalStateException::class.java) { filmstrip.state.attach(notes, notes) })
            } finally {
                jobs.forEach { it.cancel() }
                syncScope.cancel()
                filmstrip.detach()
                notes.detach()
            }
        }
    }

    private class LinkedSyncTracker {
        var pendingEchoForNotes: Int = -1
        var pendingEchoForFilmstrip: Int = -1
        var syncedPeerWrites: Int = 0
        var suppressedEchoes: Int = 0
        var escapedEchoes: Int = 0
    }

    private fun launchLinkedSyncCollectors(
        scope: CoroutineScope,
        filmstrip: ParchmentState,
        notes: ParchmentState,
        tracker: LinkedSyncTracker,
    ): List<kotlinx.coroutines.Job> =
        listOf(
            scope.launch {
                snapshotFlow { filmstrip.firstVisibleItemIndex }
                    .distinctUntilChanged()
                    .drop(1)
                    .collect { index ->
                        if (tracker.pendingEchoForFilmstrip == index) {
                            tracker.pendingEchoForFilmstrip = -1
                            tracker.suppressedEchoes++
                        } else if (notes.firstVisibleItemIndex != index) {
                            tracker.pendingEchoForNotes = index
                            tracker.syncedPeerWrites++
                            notes.scrollToItem(index)
                            Snapshot.sendApplyNotifications()
                        } else {
                            tracker.escapedEchoes++
                        }
                    }
            },
            scope.launch {
                snapshotFlow { notes.firstVisibleItemIndex }
                    .distinctUntilChanged()
                    .drop(1)
                    .collect { index ->
                        if (tracker.pendingEchoForNotes == index) {
                            tracker.pendingEchoForNotes = -1
                            tracker.suppressedEchoes++
                        } else if (filmstrip.firstVisibleItemIndex != index) {
                            tracker.pendingEchoForFilmstrip = index
                            tracker.syncedPeerWrites++
                            filmstrip.scrollToItem(index)
                            Snapshot.sendApplyNotifications()
                        } else {
                            tracker.escapedEchoes++
                        }
                    }
            },
        )

    @Test
    public fun multiLayerParallaxAndChromeScrollStateResolvePhasesAndCutOnReducedMotion() {
        val fgEntries = List(4) { idx -> ParallaxSceneEntry(101L + idx, 400) }
        val skyEntries = List(4) { idx -> ParallaxSceneEntry(101L + idx, 250) }
        val ridgeEntries = List(4) { idx -> ParallaxSceneEntry(101L + idx, 320) }
        val shoreEntries = List(4) { idx -> ParallaxSceneEntry(101L + idx, 380) }
        val layers =
            ParchmentParallaxLayerList.of(
                ParchmentParallaxLayer(0, 0.0f, sceneSpecs(101L, 4)) {},
                ParchmentParallaxLayer(1, 0.35f, sceneSpecs(101L, 4)) {},
                ParchmentParallaxLayer(2, 0.70f, sceneSpecs(101L, 4)) {},
            )

        val cache = MultiLayerParallaxCache()
        val viewport = IntSize(300, 400)
        val fgStrip = cache.foregroundCache.resolve(viewport, gapPx = 0, entries = fgEntries)
        val skySurface =
            cache.resolveLayerSurface(
                0,
                fgStrip,
                viewport,
                PreparedParallaxLayer(0, 0.0f, skyEntries, 0) {},
                ParallaxOptions.DEFAULT,
            )
        val ridgeSurface =
            cache.resolveLayerSurface(
                1,
                fgStrip,
                viewport,
                PreparedParallaxLayer(1, 0.35f, ridgeEntries, 0) {},
                ParallaxOptions.DEFAULT,
            )
        val shoreSurface =
            cache.resolveLayerSurface(
                2,
                fgStrip,
                viewport,
                PreparedParallaxLayer(2, 0.70f, shoreEntries, 0) {},
                ParallaxOptions.DEFAULT,
            )
        assertEquals(3, cache.cachedLayerCount)

        verifyChromeScrollPhases(fgStrip.maximumScroll)
        verifyMultiLayerDepthAndReducedMotion(
            layers = layers,
            maxScroll = fgStrip.maximumScroll,
            skySurface = skySurface,
            ridgeSurface = ridgeSurface,
            shoreSurface = shoreSurface,
        )
        cache.pruneInactive(setOf(0, 2))
        assertEquals(2, cache.cachedLayerCount)
    }

    @Test
    public fun backReturnDeckAndAutoPlaySupersedeInFlightSeeksAndRespectPauseGates() {
        verifyBackReturnLifecycle()
        verifyCardDeckLifecycle()
        verifyAutoPlaySupersedingAndPauseGates()
    }

    private fun verifyChromeScrollPhases(maxScroll: Long) {
        val state = ParchmentState()
        state.scrollEngine.updateBounds(maxScroll)
        val chrome = ParchmentChromeScrollState(state, collapseRangePx = 400f, hideThresholdPx = 120f, 80f)
        assertEquals(0f, chrome.collapseProgress, 0.0001f)
        assertEquals(0f, chrome.headerOffsetPx, 0.0001f)
        assertTrue(chrome.isFloatingChromeVisible)

        state.scrollEngine.setOffsetSilently(100L)
        chrome.updateFromScrollOffset(state.scrollOffsetPixels)
        assertEquals(0.25f, chrome.collapseProgress, 0.0001f)
        assertEquals(-100f, chrome.headerOffsetPx, 0.0001f)
        assertTrue(chrome.isFloatingChromeVisible)

        state.scrollEngine.setOffsetSilently(200L)
        chrome.updateFromScrollOffset(state.scrollOffsetPixels)
        assertEquals(0.50f, chrome.collapseProgress, 0.0001f)
        assertFalse(chrome.isFloatingChromeVisible)

        state.scrollEngine.setOffsetSilently(800L)
        chrome.updateFromScrollOffset(state.scrollOffsetPixels)
        assertEquals(1.0f, chrome.collapseProgress, 0.0001f)
        assertEquals(-400f, chrome.headerOffsetPx, 0.0001f)

        state.scrollEngine.setOffsetSilently(760L)
        chrome.updateFromScrollOffset(state.scrollOffsetPixels)
        assertFalse(chrome.isFloatingChromeVisible)
        state.scrollEngine.setOffsetSilently(680L)
        chrome.updateFromScrollOffset(state.scrollOffsetPixels)
        assertTrue(chrome.isFloatingChromeVisible)

        state.scrollEngine.setOffsetSilently(160L)
        chrome.updateFromScrollOffset(state.scrollOffsetPixels)
        assertEquals(0f, chrome.snapToNearestEdge(), 0.0001f)
        state.scrollEngine.setOffsetSilently(240L)
        chrome.updateFromScrollOffset(state.scrollOffsetPixels)
        assertEquals(1f, chrome.snapToNearestEdge(), 0.0001f)
        chrome.reset()
        assertEquals(0f, chrome.collapseProgress, 0.0001f)
        assertTrue(chrome.isFloatingChromeVisible)
    }

    private fun verifyMultiLayerDepthAndReducedMotion(
        layers: ParchmentParallaxLayerList,
        maxScroll: Long,
        skySurface: ParallaxSurface,
        ridgeSurface: ParallaxSurface,
        shoreSurface: ParallaxSurface,
    ) {
        val skyOffset = resolveLayerProjectionOffset(800L, maxScroll, layers[0].depthFactor, reducedMotion = false)
        val ridgeOffset = resolveLayerProjectionOffset(800L, maxScroll, layers[1].depthFactor, reducedMotion = false)
        val shoreOffset = resolveLayerProjectionOffset(800L, maxScroll, layers[2].depthFactor, reducedMotion = false)
        assertEquals(0L, skyOffset)
        assertEquals(280L, ridgeOffset)
        assertEquals(560L, shoreOffset)
        assertTrue(skySurface.resolve(skyOffset, reducedMotion = false))
        assertFalse(skySurface.poseIsolated)
        assertTrue(ridgeSurface.resolve(ridgeOffset, reducedMotion = false))
        assertFalse(ridgeSurface.poseIsolated)
        assertTrue(shoreSurface.resolve(shoreOffset, reducedMotion = false))
        assertFalse(shoreSurface.poseIsolated)

        for (layer in layers.layers) {
            assertEquals(800L, resolveLayerProjectionOffset(800L, maxScroll, layer.depthFactor, reducedMotion = true))
        }
        assertTrue(skySurface.resolve(800L, reducedMotion = true))
        assertTrue(skySurface.poseIsolated)
        assertTrue(ridgeSurface.resolve(800L, reducedMotion = true))
        assertTrue(ridgeSurface.poseIsolated)
        assertTrue(shoreSurface.resolve(800L, reducedMotion = true))
        assertTrue(shoreSurface.poseIsolated)
    }

    private fun verifyBackReturnLifecycle() {
        val backState = ParchmentBackReturnState()
        assertFalse(backState.isActive)
        assertFalse(backState.isCommitted)
        assertEquals(0f, backState.progress, 0.0001f)

        backState.start()
        assertTrue(backState.isActive)
        backState.updateProgress(-0.25f)
        assertEquals(0f, backState.progress, 0.0001f)
        backState.updateProgress(0.45f)
        assertEquals(0.45f, backState.progress, 0.0001f)
        assertNotNull(assertThrows(IllegalArgumentException::class.java) { backState.updateProgress(Float.NaN) })
        assertNotNull(
            assertThrows(IllegalArgumentException::class.java) {
                backState.updateProgress(Float.POSITIVE_INFINITY)
            },
        )

        val targetRect = Rect(left = 24f, top = 48f, right = 144f, bottom = 168f)
        val midGeom = computeBackReturnGeometry(backState.progress, IntSize(400, 800), targetRect, 24f, false)
        assertTrue(midGeom.scaleX in 0.3f..0.99f)
        assertEquals(1f, midGeom.alpha, 0.0001f)

        backState.cancel()
        assertFalse(backState.isActive)
        assertFalse(backState.isCommitted)
        assertEquals(0f, backState.progress, 0.0001f)

        backState.start()
        backState.updateProgress(1.5f)
        assertEquals(1f, backState.progress, 0.0001f)
        backState.commit()
        assertFalse(backState.isActive)
        assertTrue(backState.isCommitted)
        val reducedCommit = computeBackReturnGeometry(backState.progress, IntSize(400, 800), targetRect, 24f, true)
        assertEquals(0f, reducedCommit.alpha, 0.0001f)
        backState.reset()
        assertFalse(backState.isCommitted)
        assertEquals(0f, backState.progress, 0.0001f)
    }

    private fun verifyCardDeckLifecycle() {
        val deck = ParchmentCardDeckState()
        deck.syncItemCount(5)
        deck.updateDrag(offsetX = 180f, offsetY = 10f, deckWidthPx = 300f, deckHeightPx = 400f)
        assertEquals(ParchmentCardSwipeDirection.RIGHT, deck.activeSwipeDirection)
        val release = DeckReleaseSample(180f, 10f, velocityX = 400f, velocityY = 0f, 300f, 400f)
        val horizontal =
            ParchmentCardSwipeDirections(
                ParchmentCardSwipeDirection.LEFT,
                ParchmentCardSwipeDirection.RIGHT,
            )
        assertEquals(
            ParchmentCardSwipeDirection.RIGHT,
            resolveDeckCommitDirection(release, DEFAULT_DECK_DISMISS_THRESHOLD_FRACTION, horizontal),
        )
        deck.dismiss(ParchmentCardSwipeDirection.RIGHT)
        deck.dismiss(ParchmentCardSwipeDirection.LEFT)
        assertEquals(2, deck.topIndex)
        assertEquals(2, deck.dismissedCount)
        assertTrue(deck.canUndo)

        val savedDeck = with(ParchmentCardDeckState.Saver) { AlwaysAllowSaverScope.save(deck) }
        assertNotNull(savedDeck)
        val restoredDeck = ParchmentCardDeckState.Saver.restore(savedDeck!!)
        assertEquals(2, restoredDeck?.topIndex)
        assertEquals(2, restoredDeck?.dismissedCount)
        assertTrue(restoredDeck!!.undo())
        assertEquals(1, restoredDeck.topIndex)
        restoredDeck.bringToFront(4)
        assertEquals(4, restoredDeck.topIndex)
        restoredDeck.reset()
        assertEquals(0, restoredDeck.topIndex)
        assertFalse(restoredDeck.canUndo)
    }

    private fun verifyAutoPlaySupersedingAndPauseGates() {
        val host = LinkedParchmentSurface(itemCount = 6, itemExtentPx = 200, viewportExtent = 200)
        val clock = FakeMonotonicFrameClock(manualStepping = true)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined + clock)
        try {
            val autoPlay =
                ParchmentAutoPlayController(
                    state = host.state,
                    intervalMillis = 1_000L,
                    enabled = true,
                    loopMode = ParchmentAutoPlayLoopMode.WRAP,
                    resumeDelayMillis = 500L,
                )
            autoPlay.bindScope(scope)

            // Burst 5 rapid advanceNow() seeks while earlier animateScrollToItem jobs are suspended on the clock.
            val genBefore = host.state.scrollCommandGeneration
            repeat(5) { autoPlay.advanceNow() }
            assertEquals(5, autoPlay.advanceEpoch)
            assertEquals(0f, autoPlay.progress, 0.0001f)
            assertEquals(genBefore + 5, host.state.scrollCommandGeneration)

            // Jump to page 3 and fire one final advanceNow() to verify latest seek supersedes earlier in-flight target.
            runBlocking { host.state.scrollToItem(3) }
            autoPlay.advanceNow()
            clock.advanceFrames(count = 120, deltaNanos = 16_000_000L)
            assertEquals(4, host.state.firstVisibleItemIndex)
            assertEquals(800L, host.state.scrollOffsetPixels)

            autoPlay.setFlag(FLAG_DRAG_PAUSED, active = true, cancelJob = true, resetProgress = true)
            assertTrue(autoPlay.isPaused)
            autoPlay.setFlag(FLAG_DRAG_PAUSED, active = false, cancelJob = false)
            autoPlay.setFlag(FLAG_LIFECYCLE_ACTIVE, active = false, cancelJob = true)
            assertTrue(autoPlay.isPaused)
            autoPlay.setFlag(FLAG_LIFECYCLE_ACTIVE, active = true, cancelJob = false)
            autoPlay.syncConfig(1_000L, true, ParchmentAutoPlayLoopMode.STOP, 500L, reducedMotion = true)
            assertTrue(autoPlay.isPaused)
            autoPlay.syncConfig(1_000L, true, ParchmentAutoPlayLoopMode.STOP, 500L, reducedMotion = false)
            assertFalse(autoPlay.isPaused)

            runBlocking { host.state.scrollToItem(5) }
            autoPlay.advanceNow()
            assertTrue("STOP mode pauses cleanly at terminal page", autoPlay.isPaused)
            assertEquals(1f, autoPlay.progress, 0.0001f)
            autoPlay.togglePaused()
            assertFalse("togglePaused resumes out of stoppedAtEnd", autoPlay.isPaused)
            autoPlay.bindScope(null)
        } finally {
            scope.cancel()
            host.detach()
        }
    }

    private fun sceneSpecs(
        firstId: Long,
        count: Int,
    ): ParchmentSceneList = ParchmentSceneList(List(count) { idx -> ParchmentSceneSpec(firstId + idx, 400.dp) })
}

private class LinkedParchmentSurface(
    override val itemCount: Int,
    private val itemExtentPx: Int,
    override val viewportExtent: Int,
) : ScrollTargetResolver,
    Remeasurement {
    val state: ParchmentState = ParchmentState()
    private val surface: ListExtentSurface =
        ListExtentSurface(
            itemCount = itemCount,
            spacingPx = 0,
            provider = null,
            vertical = true,
            defaultExtentPx = itemExtentPx,
        )

    init {
        state.scrollEngine.onRemeasurementAvailable(this)
        state.scrollEngine.updateBounds((surface.totalContentExtent() - viewportExtent).coerceAtLeast(0L))
        state.attach(this, this)
        publishAtCurrentOffset()
    }

    fun expectedOffsetFor(index: Int): Long {
        val raw = surface.startOf(index.coerceIn(0, itemCount - 1))
        return raw.coerceIn(0L, state.scrollEngine.maximum)
    }

    override fun scrollOffsetForItem(
        index: Int,
        edgeFromPadding: Int,
    ): Long {
        val target = surface.startOf(index.coerceIn(0, itemCount - 1)) + edgeFromPadding.toLong()
        return target.coerceIn(0L, state.scrollEngine.maximum)
    }

    override fun forceRemeasure() {
        publishAtCurrentOffset()
    }

    fun detach() {
        state.detach(this)
    }

    private fun publishAtCurrentOffset() {
        val offset = state.scrollOffsetPixels
        val first = surface.firstIndexAt(offset)
        val last = surface.firstIndexAt((offset + viewportExtent.toLong() - 1L).coerceAtLeast(offset))
        val items =
            (first..last).map { idx ->
                val y = (surface.startOf(idx) - offset).toInt()
                ParchmentItemInfo(idx, idx.toLong(), IntOffset(0, y), IntSize(200, itemExtentPx))
            }
        val firstEdge = (surface.startOf(first) - offset).toInt()
        val info =
            ParchmentLayoutInfo(
                visibleItemsInfo = items,
                viewportStartOffset = offset,
                viewportEndOffset = offset + viewportExtent.toLong(),
                totalItemsCount = itemCount,
                viewportSize = IntSize(200, viewportExtent),
                axisConfig = ParchmentAxisConfig(Orientation.Vertical),
            )
        state.applyMeasureResult(
            info = info,
            firstIndex = first,
            firstOffset = (-firstEdge).coerceAtLeast(0),
            nextAnchor = ParchmentAnchor(first.toLong(), first, firstEdge),
        )
    }
}
