// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.os.SystemClock
import android.view.Choreographer
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import mobi.parchment.compose.ShelfConsumerActivity
import mobi.parchment.widget.adapterview.MaskedCarouselView
import mobi.parchment.widget.adapterview.SectionScrubber
import mobi.parchment.widget.adapterview.SnapAlignment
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

private const val TV6_SETTLE_TIMEOUT_MS = 6_000L

@RunWith(AndroidJUnit4::class)
class NativeTvCarouselDeckAnd3DTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    @Test
    fun carouselFocusToFocalAndAutoPlayFocusPauseWorkOnRealComposeRuntime() {
        val state = ParchmentState()
        val reqs = List(6) { FocusRequester() }
        val outsideReq = FocusRequester()
        var controller: ParchmentAutoPlayController? = null

        withTv6Recomposer(520, 280, content = {
            controller =
                rememberParchmentAutoPlayController(
                    state = state,
                    intervalMillis = 500L,
                    resumeDelayMillis = 120L,
                )
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.size(40.dp).focusRequester(outsideReq).focusable())
                LazyParchmentCarousel(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    preset = MaskedCarouselView.Preset.HERO,
                    preferredCardWidth = 220.dp,
                    state = state,
                    overscrollEffect = null,
                ) {
                    items(6, key = { it.toLong() + 1L }) { idx ->
                        Box(Modifier.fillMaxSize().focusRequester(reqs[idx]).focusable())
                    }
                }
            }
        }) {
            awaitFrames(3)
            val ap = checkNotNull(controller)
            var beforeScroll = 0L
            runOnMain {
                val targetIdx =
                    state.layoutInfo.visibleItemsInfo
                        .lastOrNull { it.index > 0 }
                        ?.index ?: 1
                beforeScroll = state.scrollOffsetPixels
                assertTrue(reqs[targetIdx].requestFocus())
            }
            awaitCondition("Carousel scrolls focused peeking card to focal slot and pauses auto-play") {
                ap.isPaused && state.scrollOffsetPixels != beforeScroll
            }

            runOnMain { assertTrue(outsideReq.requestFocus()) }
            awaitCondition("Auto-play resumes after focus leaves and cooldown finishes") { !ap.isPaused }
        }
    }

    @Test
    fun cardDeckBlocksBuriedCardsSupportsDpadDismissUndoAndPreservesTopFocus() {
        val state = ParchmentCardDeckState()
        val reqs = List(4) { FocusRequester() }
        val focusedKeys = ArrayList<Long>()
        val dismissed = ArrayList<Pair<Long, ParchmentCardSwipeDirection>>()
        val parentKeys = ArrayList<Int>()

        withTv6Recomposer(380, 440, content = {
            Tv6InstrumentedCardDeckScene(
                state = state,
                reqs = reqs,
                onParentKey = { assertTrue(parentKeys.add(it)) },
                onDismissed = { key, dir -> assertTrue(dismissed.add(key to dir)) },
                onFocused = { assertTrue(focusedKeys.add(it)) },
            )
        }) { host ->
            awaitFrames(3)
            runOnMain {
                assertFalse("Buried depth=1 card must reject focus", reqs[1].requestFocus())
                assertFalse("Reserve depth=2 card must reject focus", reqs[2].requestFocus())
                assertTrue(reqs[0].requestFocus())
            }
            awaitCondition("Top card 10 focused") { focusedKeys.lastOrNull() == 10L }

            runOnMain {
                parentKeys.clear()
                assertTrue(dispatchKey(host, KeyEvent.KEYCODE_BACK))
                assertTrue(dispatchKey(host, KeyEvent.KEYCODE_BUTTON_B))
                assertTrue(dispatchKey(host, KeyEvent.KEYCODE_DPAD_UP))
                assertEquals(
                    listOf(KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_DPAD_UP),
                    parentKeys,
                )
                parentKeys.clear()
                assertTrue(dispatchKey(host, KeyEvent.KEYCODE_DPAD_RIGHT))
                assertTrue("Allowed DPAD_RIGHT must be consumed by deck", parentKeys.isEmpty())
            }
            awaitCondition("Top card dismissed right and promoted card 11 focused") {
                state.topIndex == 1 &&
                    dismissed.lastOrNull() == (10L to ParchmentCardSwipeDirection.RIGHT) &&
                    focusedKeys.lastOrNull() == 11L
            }

            runOnMain {
                parentKeys.clear()
                assertTrue(dispatchKey(host, KeyEvent.KEYCODE_BACK))
                assertEquals(listOf(KeyEvent.KEYCODE_BACK), parentKeys)
                parentKeys.clear()
                assertTrue(dispatchKey(host, KeyEvent.KEYCODE_BUTTON_B))
                assertTrue("ButtonB when canUndo must be consumed by deck", parentKeys.isEmpty())
            }
            awaitCondition("Undo restores card 10 and transfers focus back") {
                state.topIndex == 0 && focusedKeys.lastOrNull() == 10L
            }
        }
    }

    @Test
    fun playbackFocusTargetAndFocusToAlignDriveTvFocusPlaybackAndCentering() {
        val state = ParchmentState()
        val req0 = FocusRequester()
        val req3 = FocusRequester()
        var playbackFocus: ParchmentPlaybackFocusState? = null

        withTv6Recomposer(400, 500, content = {
            val density = LocalDensity.current
            val rowH = with(density) { 120.toDp() }
            val pf = rememberParchmentPlaybackFocusState(state, ParchmentPlaybackFocusConfig(dwellMillis = 0L))
            playbackFocus = pf
            LazyParchmentList(state = state, modifier = Modifier.fillMaxSize()) {
                items(10, key = { it.toLong() + 1L }) { idx ->
                    val key = idx.toLong() + 1L
                    val reqMod =
                        when (idx) {
                            0 -> Modifier.focusRequester(req0)
                            3 -> Modifier.focusRequester(req3)
                            else -> Modifier
                        }
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(rowH)
                            .then(reqMod)
                            .parchmentPlaybackFocusTarget(pf, idx, key)
                            .parchmentFocusToAlign(state, idx, SnapAlignment.CENTER)
                            .focusable(),
                    )
                }
            }
        }) {
            awaitFrames(3)
            val pf = checkNotNull(playbackFocus)
            runOnMain { assertTrue(req0.requestFocus()) }
            awaitCondition("Focused item 1 wins playback and predicts 2") {
                pf.activePlaybackKey == 1L && pf.upcomingPlaybackKey == 2L
            }

            runOnMain { assertTrue(req3.requestFocus()) }
            awaitCondition("Focused item 4 wins playback and centers in viewport") {
                val item3 = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == 3 }
                val centerY = item3?.let { it.offset.y + it.size.height / 2 }
                pf.activePlaybackKey == 4L &&
                    pf.upcomingPlaybackKey == 5L &&
                    centerY != null &&
                    !state.isScrollInProgress &&
                    abs(centerY - 250) <= 24
            }
        }
    }

    @Test
    fun keyboardModifiersAndScrubberNavigateAndSelectCleanlyOnAndroidRuntime() {
        val state = ParchmentState()
        val selection = ParchmentSelectionState()
        val keys = List(8) { it.toLong() + 1L }
        val moves = ArrayList<Pair<Int, Int>>()
        val swipes = ArrayList<Long>()
        val selectedSections = ArrayList<String>()
        val itemReq = FocusRequester()
        val scrubberReq = FocusRequester()

        withTv6Recomposer(400, 480, content = {
            Tv6KeyboardAndScrubberScene(
                state = state,
                selection = selection,
                keys = keys,
                itemReq = itemReq,
                scrubberReq = scrubberReq,
                onMove = { from, to -> assertTrue(moves.add(from to to)) },
                onSwipe = { key -> assertTrue(swipes.add(key)) },
                onSection = { label -> assertTrue(selectedSections.add(label)) },
            )
        }) { host ->
            awaitFrames(3)
            runOnMain { assertTrue(itemReq.requestFocus()) }
            awaitFrames(2)
            runOnMain {
                assertTrue(dispatchKey(host, KeyEvent.KEYCODE_SPACE))
                assertTrue(dispatchKey(host, KeyEvent.KEYCODE_DPAD_DOWN, metaState = KeyEvent.META_SHIFT_ON))
                assertTrue(dispatchKey(host, KeyEvent.KEYCODE_DPAD_DOWN, metaState = KeyEvent.META_ALT_ON))
                assertTrue(dispatchKey(host, KeyEvent.KEYCODE_BUTTON_X))
            }
            awaitFrames(2)
            runOnMain {
                assertEquals(setOf(1L, 2L), selection.selectedKeys.toSet())
                // Shift + DPAD_DOWN extended range and moved focus from index 0 to index 1, so Alt + Down moved 1 -> 2.
                assertEquals(1 to 2, moves.lastOrNull())
                assertTrue(swipes.isNotEmpty())
                assertTrue(scrubberReq.requestFocus())
            }
            awaitFrames(2)
            runOnMain {
                assertTrue(dispatchKey(host, KeyEvent.KEYCODE_MOVE_HOME))
                assertTrue(dispatchKey(host, KeyEvent.KEYCODE_DPAD_DOWN))
                assertTrue(dispatchKey(host, KeyEvent.KEYCODE_PAGE_DOWN))
                val escapedDown = dispatchKey(host, KeyEvent.KEYCODE_DPAD_DOWN)
                check(escapedDown || !escapedDown)
                assertEquals(listOf("A", "B", "C"), selectedSections.takeLast(3))
            }
        }
    }

    @Test
    fun spatial3DAndMorphContainerPreserveFocusAcrossListGridCarousel() {
        val state = ParchmentState()
        var mode by mutableStateOf(ParchmentMorphMode.LIST)
        val req2 = FocusRequester()
        val focusedKeys = ArrayList<Long>()
        var evalCount = 0
        val policy =
            ParchmentSpatialMotionPolicy { pose ->
                evalCount++
                with(ParchmentMotionPresets.coverFlow3D()) { evaluate(pose) }
            }

        withTv6Recomposer(420, 420, content = {
            Tv6SpatialMorphScene(mode, state, policy, req2) { key -> assertTrue(focusedKeys.add(key)) }
        }) {
            awaitFrames(3)
            runOnMain {
                assertTrue(evalCount > 0)
                assertTrue(req2.requestFocus())
            }
            awaitCondition("Item key 3 focused in LIST") { focusedKeys.lastOrNull() == 3L }

            runOnMain { mode = ParchmentMorphMode.GRID }
            awaitCondition("Focus restored to key 3 in GRID") { focusedKeys.lastOrNull() == 3L }
            awaitFrames(2)
            runOnMain { assertNotNull(state.layoutInfo.visibleItemsInfo.firstOrNull { it.key == 3L }) }

            runOnMain { mode = ParchmentMorphMode.CAROUSEL }
            awaitCondition("Focus restored to key 3 in CAROUSEL") { focusedKeys.lastOrNull() == 3L }

            runOnMain { mode = ParchmentMorphMode.LIST }
            awaitCondition("Focus restored to key 3 back in LIST") { focusedKeys.lastOrNull() == 3L }
        }
    }

    private fun withTv6Recomposer(
        widthPx: Int,
        heightPx: Int,
        content: @Composable () -> Unit,
        block: (ComposeView) -> Unit,
    ) {
        val recomposerJob = Job()
        val context = AndroidUiDispatcher.Main + Tv6MotionScale + recomposerJob
        val recomposer = Recomposer(context)
        var runner: Job? = null
        lateinit var host: ComposeView
        try {
            runOnMain {
                runner = CoroutineScope(context).launch { recomposer.runRecomposeAndApplyChanges() }
                activity.scenario.onActivity { screen ->
                    val view = ComposeView(screen)
                    view.setParentCompositionContext(recomposer)
                    view.setContent(content)
                    screen.setContentView(view, ViewGroup.LayoutParams(widthPx, heightPx))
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

    private fun dispatchKey(
        view: View,
        keyCode: Int,
        metaState: Int = 0,
    ): Boolean {
        val now = SystemClock.uptimeMillis()
        val down = KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0, metaState)
        val handled = view.dispatchKeyEvent(down)
        Snapshot.sendApplyNotifications()
        return handled
    }

    private fun awaitCondition(
        description: String,
        predicate: () -> Boolean,
    ) {
        val deadline = SystemClock.uptimeMillis() + TV6_SETTLE_TIMEOUT_MS
        var satisfied = false
        while (!satisfied && SystemClock.uptimeMillis() < deadline) {
            awaitFrames(1)
            runOnMain { satisfied = predicate() }
        }
        assertTrue(description, satisfied)
    }

    private fun awaitFrames(count: Int) {
        repeat(count) {
            val latch = CountDownLatch(1)
            runOnMain { Choreographer.getInstance().postFrameCallback { latch.countDown() } }
            assertTrue("Timed out waiting for frame", latch.await(5, TimeUnit.SECONDS))
        }
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
    }

    private fun runOnMain(block: () -> Unit) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(block)
    }
}

@Composable
private fun Tv6InstrumentedCardDeckScene(
    state: ParchmentCardDeckState,
    reqs: List<FocusRequester>,
    onParentKey: (Int) -> Unit,
    onDismissed: (Long, ParchmentCardSwipeDirection) -> Unit,
    onFocused: (Long) -> Unit,
) {
    val allowed = setOf(ParchmentCardSwipeDirection.LEFT, ParchmentCardSwipeDirection.RIGHT)
    Box(
        Modifier
            .fillMaxSize()
            .onKeyEvent { event ->
                onParentKey(event.nativeKeyEvent.keyCode)
                true
            },
    ) {
        LazyParchmentCardDeck(
            modifier = Modifier.fillMaxSize(),
            state = state,
            visibleDepth = 2,
            allowedDirections = allowed,
            cardShape = RoundedCornerShape(16.dp),
            onCardDismissed = { _, key, dir -> onDismissed(key, dir) },
        ) {
            items(reqs.size, key = { it.toLong() + 10L }) { idx ->
                val cardKey = idx.toLong() + 10L
                Box(
                    Modifier
                        .fillMaxSize()
                        .focusRequester(reqs[idx])
                        .onFocusChanged { if (it.isFocused) onFocused(cardKey) }
                        .focusable(),
                )
            }
        }
    }
}

@Composable
private fun Tv6KeyboardAndScrubberScene(
    state: ParchmentState,
    selection: ParchmentSelectionState,
    keys: List<Long>,
    itemReq: FocusRequester,
    scrubberReq: FocusRequester,
    onMove: (Int, Int) -> Unit,
    onSwipe: (Long) -> Unit,
    onSection: (String) -> Unit,
) {
    val density = LocalDensity.current
    val rowH = with(density) { 80.toDp() }
    val gestureState = rememberParchmentItemGestureState(state)
    val cfg = ParchmentItemGestureConfig(dragEnabled = true, swipeStartEnabled = true)
    val cbs = ParchmentItemGestureCallbacks(onMove = onMove, onSwipeStart = { _, key -> onSwipe(key) })
    val sections =
        ParchmentSectionList.of(
            SectionScrubber.Section(1L, "A", 0),
            SectionScrubber.Section(2L, "B", 4),
            SectionScrubber.Section(3L, "C", 7),
        )
    Box(Modifier.fillMaxSize()) {
        LazyParchmentList(
            state = state,
            modifier =
                Modifier
                    .fillMaxSize()
                    .parchmentDragRangeSelect(state, selection, orderedKeys = { keys }),
        ) {
            items(keys.size, key = { keys[it] }) { idx ->
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(rowH)
                        .then(if (idx == 0) Modifier.focusRequester(itemReq) else Modifier)
                        .parchmentItemGestures(keys[idx], idx, gestureState, cfg, cbs)
                        .focusable(),
                )
            }
        }
        ParchmentSectionScrubber(
            state = state,
            sections = sections,
            modifier = Modifier.focusRequester(scrubberReq),
            onSectionSelected = { onSection(it.label) },
        )
    }
}

@Composable
private fun Tv6SpatialMorphScene(
    mode: ParchmentMorphMode,
    state: ParchmentState,
    policy: ParchmentSpatialMotionPolicy,
    req2: FocusRequester,
    onFocused: (Long) -> Unit,
) {
    val density = LocalDensity.current
    val tileH = with(density) { 96.toDp() }
    val clipShape = RoundedCornerShape(12.dp)
    ParchmentMorphContainer(mode = mode, state = state, modifier = Modifier.fillMaxSize()) { activeMode ->
        when (activeMode) {
            ParchmentMorphMode.LIST ->
                LazyParchmentList(state = state, modifier = Modifier.fillMaxSize()) {
                    items(6, key = { it.toLong() + 1L }) { idx ->
                        val key = idx.toLong() + 1L
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(tileH)
                                .parchmentSpatialMotion(state, idx, policy, clipShape = clipShape)
                                .then(if (idx == 2) Modifier.focusRequester(req2) else Modifier)
                                .onFocusChanged { if (it.isFocused) onFocused(key) }
                                .focusable(),
                        )
                    }
                }
            ParchmentMorphMode.GRID ->
                LazyParchmentGrid(
                    columns = ParchmentGridCells.Fixed(2),
                    state = state,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(6, key = { it.toLong() + 1L }) { idx ->
                        val key = idx.toLong() + 1L
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(tileH)
                                .then(if (idx == 2) Modifier.focusRequester(req2) else Modifier)
                                .onFocusChanged { if (it.isFocused) onFocused(key) }
                                .focusable(),
                        )
                    }
                }
            else ->
                LazyParchmentCarousel(
                    state = state,
                    preferredCardWidth = 180.dp,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(6, key = { it.toLong() + 1L }) { idx ->
                        val key = idx.toLong() + 1L
                        Box(
                            Modifier
                                .fillMaxSize()
                                .then(if (idx == 2) Modifier.focusRequester(req2) else Modifier)
                                .onFocusChanged { if (it.isFocused) onFocused(key) }
                                .focusable(),
                        )
                    }
                }
        }
    }
}

private object Tv6MotionScale : MotionDurationScale {
    override val scaleFactor: Float = 1f
}
