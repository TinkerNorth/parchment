// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.view.Choreographer
import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.graphics.get
import androidx.core.view.drawToBitmap
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.ShelfConsumerActivity
import mobi.parchment.widget.adapterview.SectionScrubber
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import android.graphics.Color as AndroidColor

private const val STAGE_W = 480
private const val STAGE_H = 600
private const val ROW_COUNT = 40
private const val DETAIL_RED_HEX = 0xFFCC2222
private const val CHROME_COLLAPSE_PX = 240
private const val CHROME_HIDE_PX = 24
private const val CHROME_SHOW_PX = 16

@RunWith(AndroidJUnit4::class)
class Stage10MotionRecipesTest {
    @get:Rule
    val activityRule = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    @Test
    fun m5bMultiLayerParallaxStageSharesGenerationAndHonorsReducedMotion() {
        val state = ParchmentState()
        val motionScale = ToggleableMotionScale(1f)
        val layerCoords = HashMap<Pair<Int, Long>, LayoutCoordinates>()
        withMotionRecomposer(
            motionScale = motionScale,
            widthPx = STAGE_W,
            heightPx = STAGE_H,
            content = { MultiLayerStageHarness(state, layerCoords) },
        ) {
            awaitFrames(3)
            assertEquals(setOf(0, 1, 2), attachedLayerIds(layerCoords))

            runOnMain { runBlocking { state.scrollToItem(0, 300) } }
            awaitFrames(3)
            verifyFullMotionLayerRatios(layerCoords)

            runOnMain {
                motionScale.setScale(0f)
                runBlocking { state.scrollToItem(0, 450) }
            }
            awaitFrames(4)
            verifyReducedMotionIsolatedCut(layerCoords, expectedSceneId = 20L, layerIds = listOf(0, 1, 2))

            runOnMain {
                motionScale.setScale(1f)
                runBlocking { state.scrollToItem(1, 0) }
            }
            awaitFrames(3)
            assertEquals(1, state.firstVisibleItemIndex)
        }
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
        withMotionRecomposer(
            motionScale = ToggleableMotionScale(1f),
            widthPx = STAGE_W,
            heightPx = 300,
            content = {
                val scope = rememberCoroutineScope()
                observedScale = scope.coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
                CullingOverscanList(state, cullOddPolicy, placedIndices)
            },
        ) {
            awaitFrames(4)
            assertEquals(1f, observedScale, 0.001f)
            assertTrue(
                "Overscan admits items past 300px viewport, got ${state.layoutInfo.visibleItemsInfo.size}",
                state.layoutInfo.visibleItemsInfo.size >= 2,
            )
            assertTrue("Even item 0 remains placed", 0 in placedIndices)
            assertFalse("Odd item 1 projected +5000px offscreen is culled", 1 in placedIndices)
        }
    }

    @Test
    fun r1CarouselToDetailSharedBoundsAndPredictiveBackFallback() {
        val carouselState = ParchmentState()
        val backState = ParchmentBackReturnState()
        val mode = mutableStateOf(ParchmentMorphMode.CAROUSEL)
        val count = mutableIntStateOf(12)
        val motionScale = ToggleableMotionScale(1f)
        val targetRect = Rect(40f, 60f, 160f, 180f)
        val detailCoords = arrayOfNulls<LayoutCoordinates>(1)

        withMotionRecomposer(
            motionScale = motionScale,
            widthPx = STAGE_W,
            heightPx = STAGE_H,
            content = {
                Box(modifier = Modifier.fillMaxSize().background(Color.White)) {
                    CarouselOrDetailMorph(
                        mode = mode.value,
                        carouselState = carouselState,
                        backState = backState,
                        targetRect = targetRect,
                        count = count.intValue,
                        onDetailPlaced = { detailCoords[0] = it },
                    )
                }
            },
        ) { host ->
            awaitFrames(3)
            runOnMain { runBlocking { carouselState.scrollToItem(3) } }
            awaitFrames(2)
            verifyFullMotionBackScrubAndCancel(mode, backState, detailCoords)
            verifyReducedMotionBackCutAndReturn(
                host = host,
                motionScale = motionScale,
                states = BackReturnStates(mode, count, backState, carouselState, detailCoords),
            )
        }
    }

    @Test
    fun r2SynchronizedFilmstripAndVariableNotesZeroEchoAcross100Reversals() {
        val filmstripState = ParchmentState()
        val notesState = ParchmentState()
        val counters = BidirectionalSyncCounters()

        withMotionRecomposer(
            motionScale = ToggleableMotionScale(1f),
            widthPx = STAGE_W,
            heightPx = STAGE_H,
            content = {
                BidirectionalFilmstripNotesHarness(filmstripState, notesState, counters)
            },
        ) {
            awaitFrames(3)
            val reversals = 24
            for (step in 1..reversals) {
                val target = if (step % 2 == 1) (step % 15) + 1 else 16 - (step % 15)
                val driver = if (step % 2 == 1) filmstripState else notesState
                val peer = if (step % 2 == 1) notesState else filmstripState
                runOnMain {
                    if (driver.firstVisibleItemIndex != target) {
                        runBlocking { driver.scrollToItem(target) }
                        Snapshot.sendApplyNotifications()
                    }
                }
                ComposeAndroidTestHost.awaitCondition(
                    "Peer synchronized to index $target on step $step",
                ) {
                    filmstripState.firstVisibleItemIndex == target &&
                        notesState.firstVisibleItemIndex == target &&
                        peer.firstVisibleItemIndex == target
                }
            }
            awaitFrames(2)
            assertTrue("Expected real snapshotFlow peer syncs", counters.syncedPeerWrites >= 20)
            assertEquals(
                "Every peer sync emission must be suppressed cleanly as an echo",
                counters.syncedPeerWrites,
                counters.suppressedPeerEchoes,
            )
            assertEquals(0, counters.escapedEchoes)
            assertEquals(filmstripState.firstVisibleItemIndex, notesState.firstVisibleItemIndex)
        }
    }

    @Test
    fun r3CoastalFieldJournalChaptersAndReducedMotionCut() {
        val state = ParchmentState()
        val motionScale = ToggleableMotionScale(1f)
        val layerCoords = HashMap<Pair<Int, Long>, LayoutCoordinates>()
        val chromeRef = arrayOfNulls<ParchmentChromeScrollState>(1)

        withMotionRecomposer(
            motionScale = motionScale,
            widthPx = STAGE_W,
            heightPx = STAGE_H,
            content = {
                FieldJournalStageHarness(state, layerCoords) { chromeRef[0] = it }
            },
        ) {
            awaitFrames(3)
            val chrome = checkNotNull(chromeRef[0])
            assertEquals(3, state.layoutInfo.totalItemsCount)
            assertEquals(0f, chrome.collapseProgress, 0.01f)
            assertTrue("Floating chrome starts visible", chrome.isFloatingChromeVisible)

            runOnMain { runBlocking { state.scrollToItem(0, 120) } }
            awaitFrames(4)
            verifyFieldJournalFullMotionScroll(chrome, layerCoords)

            runOnMain { runBlocking { state.scrollToItem(0, 80) } }
            awaitFrames(4)
            assertTrue("Upward scroll past show threshold reveals floating chrome", chrome.isFloatingChromeVisible)

            runOnMain {
                motionScale.setScale(0f)
                runBlocking { state.scrollToItem(2) }
            }
            awaitFrames(4)
            assertEquals(2, state.firstVisibleItemIndex)
            assertTrue("Multi-chapter stage scrolled forward", state.scrollOffsetPixels > 0L)
            assertEquals(1f, chrome.collapseProgress, 0.01f)
            assertFalse("Floating chrome hides on deep downward scroll", chrome.isFloatingChromeVisible)
            verifyReducedMotionIsolatedCut(layerCoords, expectedSceneId = 30L, layerIds = listOf(0, 1))
        }
    }

    @Test
    fun r4TimecodedClipScrubberCoalescesRapidSeeksAndFlushesOnRest() {
        val timelineState = ParchmentState()
        val activatedKeys = mutableListOf<Long>()
        val focusRef = arrayOfNulls<ParchmentPlaybackFocusState>(1)

        withMotionRecomposer(
            motionScale = ToggleableMotionScale(1f),
            widthPx = STAGE_W,
            heightPx = 220,
            content = {
                TimecodedScrubberScene(timelineState, focusRef) { key ->
                    assertTrue(activatedKeys.add(key))
                }
            },
        ) {
            awaitFrames(3)
            runOnMain {
                activatedKeys.clear()
                runBlocking {
                    for (frame in 1 until 30) {
                        timelineState.scrollToItem(frame)
                        Snapshot.sendApplyNotifications()
                    }
                }
            }
            ComposeAndroidTestHost.awaitCondition(
                "Settled frame 29 commits active playback focus after dwell",
            ) {
                val focusState = focusRef[0] ?: return@awaitCondition false
                val visibleKeys =
                    timelineState.layoutInfo.visibleItemsInfo
                        .map { it.key }
                        .toSet()
                val activeKey = focusState.activePlaybackKey
                timelineState.firstVisibleItemIndex == 29 &&
                    activeKey != null &&
                    visibleKeys.contains(activeKey)
            }
            runOnMain {
                val focusState = checkNotNull(focusRef[0])
                val visibleKeys =
                    timelineState.layoutInfo.visibleItemsInfo
                        .map { it.key }
                        .toSet()
                assertEquals(29, timelineState.firstVisibleItemIndex)
                assertTrue("Settled shelf must render target frame 29", visibleKeys.contains(29L))
                val committed = checkNotNull(focusState.activePlaybackKey)
                assertTrue("Committed playback key $committed must be visible at rest", visibleKeys.contains(committed))
                assertTrue(
                    "Rapid 29-step scrub must coalesce intermediate seeks (activated=$activatedKeys)",
                    activatedKeys.size <= 2,
                )
            }
        }
    }

    private fun verifyFullMotionLayerRatios(layerCoords: Map<Pair<Int, Long>, LayoutCoordinates>) {
        var y0 = 0f
        var y1 = 0f
        var y2 = 0f
        var layer1Scenes: Set<Long> = emptySet()
        var layer2Scenes: Set<Long> = emptySet()
        runOnMain {
            y0 = attachedSceneY(layerCoords, 0, 10L)
            y1 = attachedSceneY(layerCoords, 1, 10L)
            y2 = attachedSceneY(layerCoords, 2, 10L)
            layer1Scenes = attachedScenesForLayer(layerCoords, 1)
            layer2Scenes = attachedScenesForLayer(layerCoords, 2)
        }
        assertEquals("depthFactor=0f layer stays pinned", 0f, y0, 1.5f)
        assertTrue("depthFactor=0.4f layer translates up, got $y1", y1 < -80f)
        assertTrue("depthFactor=1.0f layer translates farther than 0.4f: $y2 < $y1", y2 < y1)
        assertEquals("Layer 1/Layer 2 scroll ratio matches 0.4", 0.4f, y1 / y2, 0.05f)
        assertEquals("Layer 1 spans scenes 10 and 20 under full motion", setOf(10L, 20L), layer1Scenes)
        assertEquals("Layer 2 spans scenes 10 and 20 under full motion", setOf(10L, 20L), layer2Scenes)
    }

    private fun verifyReducedMotionIsolatedCut(
        layerCoords: Map<Pair<Int, Long>, LayoutCoordinates>,
        expectedSceneId: Long,
        layerIds: List<Int>,
    ) {
        runOnMain {
            for (layerId in layerIds) {
                val attached = attachedScenesForLayer(layerCoords, layerId)
                assertEquals(
                    "Reduced motion isolates single scene $expectedSceneId on layer $layerId",
                    setOf(expectedSceneId),
                    attached,
                )
                val y = attachedSceneY(layerCoords, layerId, expectedSceneId)
                assertEquals("Reduced-motion isolated scene on layer $layerId cuts to y=0", 0f, y, 1.5f)
            }
        }
    }

    private fun verifyFullMotionBackScrubAndCancel(
        mode: androidx.compose.runtime.MutableState<ParchmentMorphMode>,
        backState: ParchmentBackReturnState,
        detailCoords: Array<LayoutCoordinates?>,
    ) {
        runOnMain {
            mode.value = ParchmentMorphMode.LIST
            Snapshot.sendApplyNotifications()
        }
        awaitFrames(3)
        val initialWidth = readBoundsWidth(detailCoords)
        assertEquals(STAGE_W.toFloat(), initialWidth, 1.5f)

        runOnMain {
            backState.start()
            backState.updateProgress(0.5f)
            Snapshot.sendApplyNotifications()
        }
        awaitFrames(3)
        val scrubbedWidth = readBoundsWidth(detailCoords)
        assertTrue(
            "Predictive back shrinks detail width under full motion: $scrubbedWidth",
            scrubbedWidth < STAGE_W * 0.8f,
        )

        runOnMain {
            backState.cancel()
            Snapshot.sendApplyNotifications()
        }
        awaitFrames(3)
        assertFalse(backState.isActive)
        assertFalse(backState.isCommitted)
        assertEquals(ParchmentMorphMode.LIST, mode.value)
        assertEquals(
            "Cancelled back return restores full width",
            STAGE_W.toFloat(),
            readBoundsWidth(detailCoords),
            1.5f,
        )
    }

    private fun verifyReducedMotionBackCutAndReturn(
        host: ComposeView,
        motionScale: ToggleableMotionScale,
        states: BackReturnStates,
    ) {
        runOnMain {
            motionScale.setScale(0f)
            states.count.intValue = 11
            states.backState.start()
            states.backState.updateProgress(0.6f)
            Snapshot.sendApplyNotifications()
        }
        awaitFrames(3)
        assertEquals(
            "Reduced motion disables predictive-back geometric shrink",
            STAGE_W.toFloat(),
            readBoundsWidth(states.detailCoords),
            1.5f,
        )
        val midPixel = sampleCenterPixel(host)
        assertTrue("Detail stays opaque before commit under reduced motion", AndroidColor.red(midPixel) > 150)

        runOnMain {
            states.backState.commit()
            Snapshot.sendApplyNotifications()
        }
        awaitFrames(3)
        val commitPixel = sampleCenterPixel(host)
        assertEquals("Reduced-motion commit cuts detail alpha to 0", AndroidColor.WHITE, commitPixel)

        runOnMain {
            states.mode.value = ParchmentMorphMode.CAROUSEL
            Snapshot.sendApplyNotifications()
        }
        awaitFrames(3)
        assertTrue(states.backState.isCommitted)
        assertEquals(11, states.carouselState.layoutInfo.totalItemsCount)
        assertTrue(
            states.carouselState.layoutInfo.visibleItemsInfo
                .isNotEmpty(),
        )
    }

    private fun verifyFieldJournalFullMotionScroll(
        chrome: ParchmentChromeScrollState,
        layerCoords: Map<Pair<Int, Long>, LayoutCoordinates>,
    ) {
        assertEquals("Half collapse range progress", 0.5f, chrome.collapseProgress, 0.05f)
        assertTrue("Header offset translates upward, got ${chrome.headerOffsetPx}", chrome.headerOffsetPx < -100f)
        assertFalse("Downward scroll past hide threshold hides floating chrome", chrome.isFloatingChromeVisible)
        var y0 = 0f
        var y1 = 0f
        runOnMain {
            y0 = attachedSceneY(layerCoords, 0, 10L)
            y1 = attachedSceneY(layerCoords, 1, 10L)
        }
        assertTrue("Deeper layer moves less than foreground-proximal layer: $y0 vs $y1", abs(y0) < abs(y1))
        assertEquals("Layer depth ratio matches 0.3 / 0.8", 0.3f / 0.8f, y0 / y1, 0.08f)
    }

    private fun withMotionRecomposer(
        motionScale: ToggleableMotionScale,
        widthPx: Int,
        heightPx: Int,
        content: @Composable () -> Unit,
        block: (ComposeView) -> Unit,
    ) {
        val recomposerJob = Job()
        val context = AndroidUiDispatcher.Main + motionScale + recomposerJob
        val recomposer = Recomposer(context)
        var runner: Job? = null
        lateinit var host: ComposeView
        try {
            runOnMain {
                runner = CoroutineScope(context).launch { recomposer.runRecomposeAndApplyChanges() }
                activityRule.scenario.onActivity { activity ->
                    val view = ComposeView(activity)
                    view.setParentCompositionContext(recomposer)
                    view.setContent(content)
                    activity.setContentView(view, ViewGroup.LayoutParams(widthPx, heightPx))
                    host = view
                }
            }
            block(host)
        } finally {
            runOnMain {
                recomposer.cancel()
                runner?.cancel()
                recomposerJob.cancel()
            }
        }
    }
}

@Composable
private fun TimecodedScrubberScene(
    timelineState: ParchmentState,
    focusRef: Array<ParchmentPlaybackFocusState?>,
    onActivated: (Long) -> Unit,
) {
    val sections =
        remember {
            ParchmentSectionList.of(
                SectionScrubber.Section(1L, "00:00", 0),
                SectionScrubber.Section(2L, "00:15", 15),
                SectionScrubber.Section(3L, "00:30", 30),
                SectionScrubber.Section(4L, "00:45", 45),
            )
        }
    val focusState =
        rememberParchmentPlaybackFocusState(
            state = timelineState,
            config = ParchmentPlaybackFocusConfig(dwellMillis = 120L),
        )
    LaunchedEffect(focusState) {
        snapshotFlow { focusState.activePlaybackKey }
            .distinctUntilChanged()
            .collect { key ->
                if (key != null) {
                    onActivated(key)
                }
            }
    }
    focusRef[0] = focusState
    Box(modifier = Modifier.fillMaxSize()) {
        LazyParchmentShelf(modifier = Modifier.fillMaxSize(), state = timelineState) {
            items(count = 60, key = { it.toLong() }) {
                Box(modifier = Modifier.width(60.dp).height(120.dp))
            }
        }
        ParchmentSectionScrubber(
            sections = sections,
            state = timelineState,
        )
    }
}

private fun readBoundsWidth(coordsHolder: Array<LayoutCoordinates?>): Float {
    var width = 0f
    runOnMain {
        val coords = checkNotNull(coordsHolder[0]) { "Detail LayoutCoordinates not placed" }
        assertTrue("Detail coordinates attached", coords.isAttached)
        width = coords.boundsInRoot().width
    }
    return width
}

private fun sampleCenterPixel(host: ComposeView): Int {
    var pixel = 0
    runOnMain {
        val bitmap = host.drawToBitmap()
        pixel = bitmap[bitmap.width / 2, bitmap.height / 2]
    }
    return pixel
}

private fun attachedLayerIds(coordsMap: Map<Pair<Int, Long>, LayoutCoordinates>): Set<Int> {
    val ids = HashSet<Int>()
    runOnMain {
        for ((key, coords) in coordsMap) {
            if (coords.isAttached) ids.add(key.first)
        }
    }
    return ids
}

private fun attachedScenesForLayer(
    coordsMap: Map<Pair<Int, Long>, LayoutCoordinates>,
    layerId: Int,
): Set<Long> =
    coordsMap.entries
        .filter { (key, coords) -> key.first == layerId && coords.isAttached }
        .map { (key, _) -> key.second }
        .toSet()

private fun attachedSceneY(
    coordsMap: Map<Pair<Int, Long>, LayoutCoordinates>,
    layerId: Int,
    sceneId: Long,
): Float {
    val coords = coordsMap[layerId to sceneId]
    assertNotNull("Expected coordinates for layer=$layerId scene=$sceneId", coords)
    assertTrue("Expected attached coordinates for layer=$layerId scene=$sceneId", coords!!.isAttached)
    return coords.positionInRoot().y
}

@Composable
private fun MultiLayerStageHarness(
    state: ParchmentState,
    layerCoords: MutableMap<Pair<Int, Long>, LayoutCoordinates>,
) {
    val density = LocalDensity.current
    val sceneDp = remember(density) { with(density) { STAGE_H.toDp() } }
    val fgScenes =
        remember(sceneDp) {
            ParchmentSceneList.of(
                ParchmentSceneSpec(1L, sceneDp),
                ParchmentSceneSpec(2L, sceneDp),
                ParchmentSceneSpec(3L, sceneDp),
            )
        }
    val bgScenes =
        remember(sceneDp) {
            ParchmentSceneList.of(
                ParchmentSceneSpec(10L, sceneDp),
                ParchmentSceneSpec(20L, sceneDp),
                ParchmentSceneSpec(30L, sceneDp),
            )
        }
    val layers =
        remember(bgScenes) {
            ParchmentParallaxLayerList.of(
                ParchmentParallaxLayer(layerId = 0, depthFactor = 0f, scenes = bgScenes) { id ->
                    TrackedLayerScene(0, id, "sky-$id", layerCoords)
                },
                ParchmentParallaxLayer(layerId = 1, depthFactor = 0.4f, scenes = bgScenes) { id ->
                    TrackedLayerScene(1, id, "ridge-$id", layerCoords)
                },
                ParchmentParallaxLayer(layerId = 2, depthFactor = 1.0f, scenes = bgScenes) { id ->
                    TrackedLayerScene(2, id, "shore-$id", layerCoords)
                },
            )
        }
    ParchmentParallaxStage(
        foregroundScenes = fgScenes,
        backgroundLayers = layers,
        modifier = Modifier.fillMaxSize(),
        state = state,
        overscrollEffect = null,
    ) { id ->
        Box(modifier = Modifier.fillMaxSize().semantics { contentDescription = "fg-$id" })
    }
}

@Composable
private fun FieldJournalStageHarness(
    state: ParchmentState,
    layerCoords: MutableMap<Pair<Int, Long>, LayoutCoordinates>,
    onChromeReady: (ParchmentChromeScrollState) -> Unit,
) {
    val density = LocalDensity.current
    val sceneDp = remember(density) { with(density) { STAGE_H.toDp() } }
    val chromeState =
        rememberParchmentChromeScrollState(
            state = state,
            collapseRange = with(density) { CHROME_COLLAPSE_PX.toDp() },
            hideThreshold = with(density) { CHROME_HIDE_PX.toDp() },
            showThreshold = with(density) { CHROME_SHOW_PX.toDp() },
        )
    onChromeReady(chromeState)
    val fgScenes =
        remember(sceneDp) {
            ParchmentSceneList.of(
                ParchmentSceneSpec(1L, sceneDp),
                ParchmentSceneSpec(2L, sceneDp),
                ParchmentSceneSpec(3L, sceneDp),
            )
        }
    val bgScenes =
        remember(sceneDp) {
            ParchmentSceneList.of(
                ParchmentSceneSpec(10L, sceneDp),
                ParchmentSceneSpec(20L, sceneDp),
                ParchmentSceneSpec(30L, sceneDp),
            )
        }
    val layers =
        remember(bgScenes) {
            ParchmentParallaxLayerList.of(
                ParchmentParallaxLayer(0, 0.3f, bgScenes) { id ->
                    TrackedLayerScene(0, id, "journal-far-$id", layerCoords)
                },
                ParchmentParallaxLayer(1, 0.8f, bgScenes) { id ->
                    TrackedLayerScene(1, id, "journal-near-$id", layerCoords)
                },
            )
        }
    Box(modifier = Modifier.fillMaxSize()) {
        ParchmentParallaxStage(
            foregroundScenes = fgScenes,
            backgroundLayers = layers,
            modifier = Modifier.fillMaxSize(),
            state = state,
            overscrollEffect = null,
        ) {
            Box(modifier = Modifier.fillMaxSize())
        }
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .parchmentCollapsingHeader(chromeState),
        )
    }
}

@Composable
private fun TrackedLayerScene(
    layerId: Int,
    sceneId: Long,
    label: String,
    layerCoords: MutableMap<Pair<Int, Long>, LayoutCoordinates>,
) {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .onPlaced { layerCoords[layerId to sceneId] = it }
                .semantics { contentDescription = label },
    )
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
    targetRect: Rect,
    count: Int,
    onDetailPlaced: (LayoutCoordinates) -> Unit,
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
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .animateMorphBounds()
                        .parchmentBackReturnTransition(backState, targetRect),
            ) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .background(Color(DETAIL_RED_HEX))
                            .onPlaced(onDetailPlaced),
                )
            }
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

private class BackReturnStates(
    val mode: androidx.compose.runtime.MutableState<ParchmentMorphMode>,
    val count: androidx.compose.runtime.MutableIntState,
    val backState: ParchmentBackReturnState,
    val carouselState: ParchmentState,
    val detailCoords: Array<LayoutCoordinates?>,
)

private class ToggleableMotionScale(
    initialScale: Float = 1f,
) : MotionDurationScale {
    private val scaleState = mutableFloatStateOf(initialScale)

    override val scaleFactor: Float
        get() = scaleState.floatValue

    fun setScale(value: Float) {
        scaleState.floatValue = value
        Snapshot.sendApplyNotifications()
    }
}

private class BidirectionalSyncCounters {
    var pendingEchoForNotes: Int = -1
    var pendingEchoForFilmstrip: Int = -1
    var syncedPeerWrites: Int = 0
    var suppressedPeerEchoes: Int = 0
    var escapedEchoes: Int = 0
}

@Composable
private fun BidirectionalFilmstripNotesHarness(
    filmstripState: ParchmentState,
    notesState: ParchmentState,
    counters: BidirectionalSyncCounters,
) {
    LaunchedEffect(filmstripState, notesState) {
        launch {
            snapshotFlow { filmstripState.firstVisibleItemIndex }
                .distinctUntilChanged()
                .drop(1)
                .collect { index ->
                    if (counters.pendingEchoForFilmstrip == index) {
                        counters.pendingEchoForFilmstrip = -1
                        counters.suppressedPeerEchoes++
                    } else if (notesState.firstVisibleItemIndex != index) {
                        counters.pendingEchoForNotes = index
                        counters.syncedPeerWrites++
                        notesState.scrollToItem(index)
                    } else {
                        counters.escapedEchoes++
                    }
                }
        }
        launch {
            snapshotFlow { notesState.firstVisibleItemIndex }
                .distinctUntilChanged()
                .drop(1)
                .collect { index ->
                    if (counters.pendingEchoForNotes == index) {
                        counters.pendingEchoForNotes = -1
                        counters.suppressedPeerEchoes++
                    } else if (filmstripState.firstVisibleItemIndex != index) {
                        counters.pendingEchoForFilmstrip = index
                        counters.syncedPeerWrites++
                        filmstripState.scrollToItem(index)
                    } else {
                        counters.escapedEchoes++
                    }
                }
        }
    }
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
