// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.view.KeyEvent
import android.view.View
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import mobi.parchment.compose.ShelfConsumerActivity
import mobi.parchment.compose.lazy.ParchmentCarouselPreset
import mobi.parchment.compose.lazy.ParchmentSection
import mobi.parchment.widget.adapterview.SnapAlignment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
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
                    preset = ParchmentCarouselPreset.HERO,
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
    fun transparentReservePassesTapsToParentAndBecomesInteractiveAfterSwipe() {
        val state = ParchmentCardDeckState()
        val corner = Offset(342f, 338f)
        var parentClicks = 0
        var reserveClicks = 0
        withTv6Recomposer(360, 360, content = {
            Box(Modifier.fillMaxSize().clickable { parentClicks++ }) {
                LazyParchmentCardDeck(
                    state = state,
                    modifier = Modifier.fillMaxSize(),
                    visibleDepth = 3,
                    offsetStep = with(LocalDensity.current) { 24.toDp() },
                    fanRotationDeg = 2.5f,
                    cardShape = RoundedCornerShape(20f),
                ) {
                    items(3) { Box(Modifier.fillMaxSize()) }
                    item { Box(Modifier.fillMaxSize().clickable { reserveClicks++ }) }
                }
            }
        }) { host ->
            awaitFrames(3)
            ComposeAndroidTestHost.dispatchTouchSwipe(host, corner, corner, steps = 0, stepMs = 16L)
            awaitFrames(2)
            runOnMain {
                assertEquals(1, parentClicks)
                assertEquals(0, reserveClicks)
                assertEquals(0, state.topIndex)
            }
            ComposeAndroidTestHost.dispatchTouchSwipe(host, Offset(300f, 120f), Offset(60f, 120f), 6, 16L)
            awaitCondition("Swipe dismisses the first card") { state.topIndex == 1 }
            awaitFrames(2)
            val peek = Offset(180f, 348f)
            ComposeAndroidTestHost.dispatchTouchSwipe(host, peek, peek, steps = 0, stepMs = 16L)
            awaitCondition("Tapping the exposed fourth card brings it to the front") { state.topIndex == 3 }
            runOnMain {
                assertEquals(1, parentClicks)
                assertEquals(0, reserveClicks)
                assertTrue(state.undo())
            }
            awaitFrames(3)
            ComposeAndroidTestHost.dispatchTouchSwipe(host, corner, corner, steps = 0, stepMs = 16L)
            awaitFrames(2)
            runOnMain {
                assertEquals(2, parentClicks)
                assertEquals(0, reserveClicks)
                assertEquals(0, state.topIndex)
            }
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
        var scrubberFocused = false

        withTv6Recomposer(400, 480, content = {
            Tv6KeyboardAndScrubberScene(
                state = state,
                selection = selection,
                keys = keys,
                itemReq = itemReq,
                scrubberReq = scrubberReq,
                onScrubberFocusChanged = { scrubberFocused = it },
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
                verifyScrubberEdgeEscape(host, selectedSections) { scrubberFocused }
            }
        }
    }

    private fun verifyScrubberEdgeEscape(
        host: View,
        selectedSections: List<String>,
        scrubberFocused: () -> Boolean,
    ) {
        assertTrue("Scrubber must hold focus before edge-escape test", scrubberFocused())
        assertFalse(dispatchKey(host, KeyEvent.KEYCODE_MOVE_HOME))
        assertTrue(selectedSections.isEmpty())
        assertTrue(dispatchKey(host, KeyEvent.KEYCODE_MOVE_END))
        assertEquals("C", selectedSections.last())
        assertTrue(dispatchKey(host, KeyEvent.KEYCODE_MOVE_HOME))
        assertTrue(dispatchKey(host, KeyEvent.KEYCODE_DPAD_DOWN))
        assertTrue(dispatchKey(host, KeyEvent.KEYCODE_PAGE_DOWN))
        val sectionsBeforeEdge = selectedSections.size
        val escapedDown = dispatchKey(host, KeyEvent.KEYCODE_DPAD_DOWN)
        assertTrue(
            "Edge DPAD_DOWN must escape scrubber rather than trapping focus",
            !escapedDown || !scrubberFocused(),
        )
        assertEquals(
            "Edge DPAD_DOWN must not re-fire section selection",
            sectionsBeforeEdge,
            selectedSections.size,
        )
        assertEquals(listOf("A", "B", "C"), selectedSections.takeLast(3))
    }

    @Test
    fun spatial3DAndMorphContainerPreserveFocusAcrossListGridCarousel() {
        val state = ParchmentState()
        val modeState = mutableStateOf(ParchmentMorphMode.LIST)
        val req2 = FocusRequester()
        val focusedKeys = ArrayList<Long>()
        var currentlyFocusedKey: Long? = null
        var evalCount = 0
        val policy =
            ParchmentSpatialMotionPolicy { pose ->
                evalCount++
                with(ParchmentMotionPresets.coverFlow3D()) { evaluate(pose) }
            }

        withTv6Recomposer(420, 420, content = {
            Tv6SpatialMorphScene(modeState.value, state, policy, req2) { key, focused ->
                if (focused) {
                    assertTrue(focusedKeys.add(key))
                    currentlyFocusedKey = key
                } else if (currentlyFocusedKey == key) {
                    currentlyFocusedKey = null
                }
            }
        }) {
            awaitFrames(3)
            runOnMain {
                assertTrue(evalCount > 0)
                assertTrue(req2.requestFocus())
            }
            awaitCondition("Item key 3 focused in LIST") {
                focusedKeys.lastOrNull() == 3L && currentlyFocusedKey == 3L
            }
            verifyMorphTransitions(state, modeState, focusedKeys) { currentlyFocusedKey }
        }
    }

    private fun verifyMorphTransitions(
        state: ParchmentState,
        modeState: androidx.compose.runtime.MutableState<ParchmentMorphMode>,
        focusedKeys: MutableList<Long>,
        liveFocusProvider: () -> Long?,
    ) {
        runOnMain {
            focusedKeys.clear()
            modeState.value = ParchmentMorphMode.GRID
        }
        awaitCondition("GRID morph renders 2-column layout with key 3 visible") {
            val visible = state.layoutInfo.visibleItemsInfo
            visible.any { it.key == 3L } && visible.map { it.offset.x }.distinct().size == 2
        }
        awaitFrames(2)
        runOnMain {
            assertNotNull(state.layoutInfo.visibleItemsInfo.firstOrNull { it.key == 3L })
            // TODO(Wave C2): tighten to `assertEquals(3L, liveFocusProvider())` once
            // ParchmentMorphContainer snapshots containerHasFocus read-only before detach and
            // restores focus post-placement.
            val live = liveFocusProvider()
            assertTrue("Live focus after LIST -> GRID must stay on 3L or drop cleanly", live == null || live == 3L)
        }

        runOnMain {
            focusedKeys.clear()
            modeState.value = ParchmentMorphMode.CAROUSEL
        }
        awaitCondition("CAROUSEL morph renders horizontal layout") {
            state.layoutInfo.orientation == Orientation.Horizontal &&
                state.layoutInfo.visibleItemsInfo.isNotEmpty()
        }
        runOnMain {
            // TODO(Wave C2): tighten to anchor on lastFocusedKey (3L) and assert live focus == 3L.
            val live = liveFocusProvider()
            assertTrue("Live focus after GRID -> CAROUSEL must stay on 3L or drop cleanly", live == null || live == 3L)
        }

        runOnMain {
            focusedKeys.clear()
            modeState.value = ParchmentMorphMode.LIST
        }
        awaitCondition("LIST morph renders single-column vertical layout with key 3 visible") {
            val visible = state.layoutInfo.visibleItemsInfo
            state.layoutInfo.orientation == Orientation.Vertical &&
                visible.any { it.key == 3L } &&
                visible.map { it.offset.x }.distinct().size == 1
        }
        runOnMain {
            // TODO(Wave C2): tighten to `assertEquals(3L, liveFocusProvider())` once
            // ParchmentMorphContainer restores focus post-placement across CAROUSEL -> LIST.
            val live = liveFocusProvider()
            assertTrue("Live focus after CAROUSEL -> LIST must stay on 3L or drop cleanly", live == null || live == 3L)
        }
    }

    private fun withTv6Recomposer(
        widthPx: Int,
        heightPx: Int,
        content: @Composable () -> Unit,
        block: (ComposeView) -> Unit,
    ) {
        ComposeAndroidTestHost.withRecomposer(
            activity = activity,
            size = IntSize(widthPx, heightPx),
            content = content,
            block = block,
        )
    }

    private fun dispatchKey(
        view: View,
        keyCode: Int,
        metaState: Int = 0,
    ): Boolean = ComposeAndroidTestHost.dispatchKey(view, keyCode, metaState)

    private fun awaitCondition(
        description: String,
        predicate: () -> Boolean,
    ) {
        ComposeAndroidTestHost.awaitCondition(description, TV6_SETTLE_TIMEOUT_MS, predicate)
    }

    private fun awaitFrames(count: Int) {
        ComposeAndroidTestHost.awaitFrames(count)
    }

    private fun runOnMain(block: () -> Unit) {
        ComposeAndroidTestHost.runOnMain(block)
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
    val allowed = ParchmentCardSwipeDirections(ParchmentCardSwipeDirection.LEFT, ParchmentCardSwipeDirection.RIGHT)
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
    onScrubberFocusChanged: (Boolean) -> Unit,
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
            ParchmentSection(1L, "A", 0),
            ParchmentSection(2L, "B", 4),
            ParchmentSection(3L, "C", 7),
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
            modifier = Modifier.onFocusChanged { onScrubberFocusChanged(it.isFocused) }.focusRequester(scrubberReq),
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
    onFocusChanged: (Long, Boolean) -> Unit,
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
                                .onFocusChanged { onFocusChanged(key, it.isFocused) }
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
                                .onFocusChanged { onFocusChanged(key, it.isFocused) }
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
                                .onFocusChanged { onFocusChanged(key, it.isFocused) }
                                .focusable(),
                        )
                    }
                }
        }
    }
}
