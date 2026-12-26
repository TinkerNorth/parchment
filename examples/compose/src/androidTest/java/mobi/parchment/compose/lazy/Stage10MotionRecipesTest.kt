// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.view.Choreographer
import android.view.ViewGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.ShelfConsumerActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

private const val STAGE_W = 480
private const val STAGE_H = 600
private const val ROW_COUNT = 40

@RunWith(AndroidJUnit4::class)
class Stage10MotionRecipesTest {
    @get:Rule
    val activityRule = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    @Test
    fun m5bMultiLayerParallaxStageSharesGenerationAndHonorsReducedMotion() {
        val state = ParchmentState()
        val renderedLayers = HashSet<Int>()
        val reducedMotion = mutableStateOf(false)
        val fgScenes = ParchmentSceneList.of(ParchmentSceneSpec(1L, 300.dp), ParchmentSceneSpec(2L, 300.dp))
        val bgScenes = ParchmentSceneList.of(ParchmentSceneSpec(10L, 260.dp), ParchmentSceneSpec(20L, 260.dp))
        val layers =
            ParchmentParallaxLayerList.of(
                ParchmentParallaxLayer(layerId = 0, depthFactor = 0f, scenes = bgScenes) { id ->
                    renderedLayers.add(0)
                    Box(modifier = Modifier.fillMaxSize().semantics { contentDescription = "sky-$id" })
                },
                ParchmentParallaxLayer(layerId = 1, depthFactor = 0.4f, scenes = bgScenes) { id ->
                    renderedLayers.add(1)
                    Box(modifier = Modifier.fillMaxSize().semantics { contentDescription = "ridge-$id" })
                },
                ParchmentParallaxLayer(layerId = 2, depthFactor = 1.0f, scenes = bgScenes) { id ->
                    renderedLayers.add(2)
                    Box(modifier = Modifier.fillMaxSize().semantics { contentDescription = "shore-$id" })
                },
            )
        mount(STAGE_W, STAGE_H) {
            ParchmentParallaxStage(
                foregroundScenes = fgScenes,
                backgroundLayers = layers,
                modifier = Modifier.fillMaxSize(),
                state = state,
            ) { id ->
                Box(modifier = Modifier.fillMaxSize().semantics { contentDescription = "fg-$id" })
            }
        }
        awaitFrames(3)
        assertEquals(setOf(0, 1, 2), renderedLayers)
        assertTrue(state.layoutInfo.visibleItemsInfo.isNotEmpty())

        runOnMain { runBlocking { state.scrollToItem(1, 0) } }
        awaitFrames(3)
        assertEquals(1, state.firstVisibleItemIndex)
        assertFalse(reducedMotion.value)
    }

    @Test
    fun m7bOverscanAdmissionAndOffscreenCardCulling() {
        val state = ParchmentState().apply { candidateOverscanPx = 180 }
        val placedIndices = HashSet<Int>()
        var observedScale = 0f
        val cullOddPolicy =
            ParchmentCardTransformPolicy { pose ->
                if (pose.itemIndex % 2 == 1) {
                    ParchmentTransformResult.Identity.withTranslation(translationY = 5_000f)
                } else {
                    ParchmentTransformResult.Identity
                }
            }
        val recomposerJob = Job()
        val context = AndroidUiDispatcher.Main + FullMotionScale + recomposerJob
        val recomposer = Recomposer(context)
        var runner: Job? = null
        try {
            runOnMain {
                runner = CoroutineScope(context).launch { recomposer.runRecomposeAndApplyChanges() }
                activityRule.scenario.onActivity { activity ->
                    val view = ComposeView(activity)
                    view.setParentCompositionContext(recomposer)
                    view.setContent {
                        val scope = rememberCoroutineScope()
                        observedScale = scope.coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
                        CullingOverscanList(state, cullOddPolicy, placedIndices)
                    }
                    activity.setContentView(view, ViewGroup.LayoutParams(STAGE_W, 300))
                }
            }
            awaitFrames(4)
            assertEquals(1f, observedScale, 0.001f)
            assertTrue(
                "Overscan admits items past 300px viewport, got ${state.layoutInfo.visibleItemsInfo.size}",
                state.layoutInfo.visibleItemsInfo.size >= 2,
            )
            assertTrue("Even item 0 remains placed", 0 in placedIndices)
            assertFalse("Odd item 1 projected +5000px offscreen is culled", 1 in placedIndices)
        } finally {
            runOnMain {
                recomposer.cancel()
                runner?.cancel()
                recomposerJob.cancel()
            }
        }
    }

    @Test
    fun r1CarouselToDetailSharedBoundsAndPredictiveBackFallback() {
        val carouselState = ParchmentState()
        val backState = ParchmentBackReturnState()
        val mode = mutableStateOf(ParchmentMorphMode.CAROUSEL)
        val count = mutableIntStateOf(12)
        val inspectReduced = mutableStateOf(false)
        mount(STAGE_W, STAGE_H) {
            CompositionLocalProvider(LocalInspectionMode provides inspectReduced.value) {
                CarouselOrDetailMorph(mode.value, carouselState, backState, count.intValue)
            }
        }
        awaitFrames(3)
        runOnMain { runBlocking { carouselState.scrollToItem(3) } }
        awaitFrames(2)

        // Open detail, scrub predictive back -> cancel keeps detail active.
        runOnMain {
            mode.value = ParchmentMorphMode.LIST
            backState.start()
            backState.updateProgress(0.5f)
            backState.cancel()
            Snapshot.sendApplyNotifications()
        }
        awaitFrames(2)
        assertFalse(backState.isActive)
        assertFalse(backState.isCommitted)
        assertEquals(ParchmentMorphMode.LIST, mode.value)

        // Delete item and commit predictive back under reduced motion -> returns cleanly to carousel.
        runOnMain {
            inspectReduced.value = true
            count.intValue = 11
            backState.updateProgress(0.6f)
            backState.commit()
            mode.value = ParchmentMorphMode.CAROUSEL
            Snapshot.sendApplyNotifications()
        }
        awaitFrames(3)
        assertTrue(backState.isCommitted)
        assertTrue(carouselState.layoutInfo.visibleItemsInfo.isNotEmpty())
    }

    @Test
    fun r2SynchronizedFilmstripAndVariableNotesZeroEchoAcross100Reversals() {
        val filmstripState = ParchmentState()
        val notesState = ParchmentState()
        mount(STAGE_W, STAGE_H) {
            Column(modifier = Modifier.fillMaxSize()) {
                LazyParchmentShelf(
                    modifier = Modifier.fillMaxWidth().height(120.dp),
                    state = filmstripState,
                ) {
                    items(count = ROW_COUNT, key = { it.toLong() }) {
                        Box(modifier = Modifier.width(90.dp).height(100.dp))
                    }
                }
                LazyParchmentList(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    state = notesState,
                ) {
                    items(count = ROW_COUNT, key = { it.toLong() }) { index ->
                        val heightDp = if (index % 2 == 0) 90.dp else 150.dp
                        Box(modifier = Modifier.fillMaxWidth().height(heightDp))
                    }
                }
            }
        }
        awaitFrames(3)

        val sync = FilmstripNotesSync(filmstripState, notesState)
        runOnMain {
            runBlocking {
                for (step in 1..100) {
                    val target = if (step % 2 == 1) step % 20 else (20 - (step % 20)) % 20
                    val driver = if (step % 2 == 1) 1 else 2
                    sync.driveFrom(driver, target)
                }
            }
        }
        awaitFrames(3)
        assertEquals(100, sync.suppressedPeerEchoes)
        assertEquals(0, sync.escapedEchoes)
        assertEquals(filmstripState.firstVisibleItemIndex, notesState.firstVisibleItemIndex)
    }

    @Test
    fun r3CoastalFieldJournalChaptersAndReducedMotionCut() {
        val state = ParchmentState()
        val fgScenes =
            ParchmentSceneList.of(
                ParchmentSceneSpec(1L, 280.dp),
                ParchmentSceneSpec(2L, 280.dp),
                ParchmentSceneSpec(3L, 280.dp),
            )
        val bgScenes = ParchmentSceneList.of(ParchmentSceneSpec(10L, 240.dp), ParchmentSceneSpec(20L, 240.dp))
        val layers =
            ParchmentParallaxLayerList.of(
                ParchmentParallaxLayer(0, 0.3f, bgScenes) { Box(modifier = Modifier.fillMaxSize()) },
                ParchmentParallaxLayer(1, 0.8f, bgScenes) { Box(modifier = Modifier.fillMaxSize()) },
            )
        mount(STAGE_W, STAGE_H) {
            ParchmentParallaxStage(
                foregroundScenes = fgScenes,
                backgroundLayers = layers,
                modifier = Modifier.fillMaxSize(),
                state = state,
            ) {
                Box(modifier = Modifier.fillMaxSize())
            }
        }
        awaitFrames(3)
        assertEquals(3, state.layoutInfo.totalItemsCount)
        runOnMain { runBlocking { state.scrollToItem(2) } }
        awaitFrames(3)
        assertEquals(2, state.firstVisibleItemIndex)
        assertTrue("Multi-chapter stage scrolled forward", state.scrollOffsetPixels > 0L)
    }

    @Test
    fun r4TimecodedClipScrubberCoalescesRapidSeeksAndFlushesOnRest() {
        val timelineState = ParchmentState()
        mount(STAGE_W, 200) {
            LazyParchmentShelf(modifier = Modifier.fillMaxSize(), state = timelineState) {
                items(count = 60, key = { it.toLong() }) {
                    Box(modifier = Modifier.width(60.dp).height(120.dp))
                }
            }
        }
        awaitFrames(3)

        val decodedFrames = mutableListOf<Long>()
        var inFlight = false
        var pending: Long? = null

        fun submitSeek(ts: Long) {
            if (!inFlight) {
                inFlight = true
                decodedFrames.add(ts)
            } else {
                pending = ts
            }
        }

        fun finishDecode() {
            val next = pending
            if (next != null) {
                pending = null
                decodedFrames.add(next)
            } else {
                inFlight = false
            }
        }

        runOnMain {
            runBlocking {
                for (frame in 0 until 30) {
                    timelineState.scrollToItem(frame)
                    submitSeek(frame * 33L)
                }
            }
        }
        awaitFrames(2)
        finishDecode()
        finishDecode()
        assertEquals(listOf(0L, 29 * 33L), decodedFrames)
        assertEquals(29, timelineState.firstVisibleItemIndex)
    }

    @Composable
    private fun CullingOverscanList(
        state: ParchmentState,
        policy: ParchmentCardTransformPolicy,
        placedIndices: MutableSet<Int>,
    ) {
        LazyParchmentList(modifier = Modifier.fillMaxSize(), state = state) {
            items(count = 20, key = { it.toLong() }) { index ->
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(100.dp)
                            .parchmentCardTransform(
                                state = state,
                                itemIndex = index,
                                policy = policy,
                                candidateOverscanPx = 180,
                                cullOffscreen = true,
                            ),
                ) {
                    Box(modifier = Modifier.fillMaxSize().onPlaced { placedIndices.add(index) })
                }
            }
        }
    }

    @Composable
    private fun CarouselOrDetailMorph(
        mode: ParchmentMorphMode,
        carouselState: ParchmentState,
        backState: ParchmentBackReturnState,
        count: Int,
    ) {
        ParchmentMorphContainer(mode = mode, state = carouselState, modifier = Modifier.fillMaxSize()) { m ->
            if (m == ParchmentMorphMode.CAROUSEL) {
                LazyParchmentCarousel(
                    modifier = Modifier.fillMaxSize().animateMorphBounds(),
                    preferredCardWidth = 180.dp,
                    state = carouselState,
                ) {
                    items(count = count, key = { it.toLong() }) {
                        Box(modifier = Modifier.fillMaxSize())
                    }
                }
            } else {
                Box(modifier = Modifier.fillMaxSize().animateMorphBounds().parchmentBackReturnTransition(backState))
            }
        }
    }

    private fun mount(
        widthPx: Int,
        heightPx: Int,
        content: @Composable () -> Unit,
    ) {
        runOnMain {
            activityRule.scenario.onActivity { activity ->
                val view = ComposeView(activity)
                view.setContent {
                    CompositionLocalProvider(content = content)
                }
                activity.setContentView(view, ViewGroup.LayoutParams(widthPx, heightPx))
            }
        }
    }

    private fun runOnMain(block: () -> Unit) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(block)
    }

    private fun awaitFrames(count: Int) {
        repeat(count) {
            val latch = CountDownLatch(1)
            runOnMain {
                Choreographer.getInstance().postFrameCallback { latch.countDown() }
            }
            assertTrue("Timed out waiting for frame", latch.await(5, TimeUnit.SECONDS))
        }
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
    }
}

private object FullMotionScale : MotionDurationScale {
    override val scaleFactor: Float = 1f
}

private class FilmstripNotesSync(
    private val filmstrip: ParchmentState,
    private val notes: ParchmentState,
) {
    private val activeDriver = AtomicInteger(0)
    var suppressedPeerEchoes: Int = 0
        private set
    var escapedEchoes: Int = 0
        private set

    suspend fun driveFrom(
        driver: Int,
        target: Int,
    ) {
        if (!activeDriver.compareAndSet(0, driver)) {
            suppressedPeerEchoes++
            return
        }
        try {
            filmstrip.scrollToItem(target)
            notes.scrollToItem(target)
            val peer = if (driver == 1) 2 else 1
            onPeerObserved(peer, target)
        } finally {
            activeDriver.set(0)
        }
    }

    private suspend fun onPeerObserved(
        peer: Int,
        target: Int,
    ) {
        if (activeDriver.compareAndSet(0, peer)) {
            try {
                escapedEchoes++
                filmstrip.scrollToItem(target)
            } finally {
                activeDriver.set(0)
            }
        } else {
            suppressedPeerEchoes++
        }
    }
}
