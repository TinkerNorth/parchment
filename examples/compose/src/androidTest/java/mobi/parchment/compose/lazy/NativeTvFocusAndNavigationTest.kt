// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.os.SystemClock
import android.view.Choreographer
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import mobi.parchment.compose.ShelfConsumerActivity
import mobi.parchment.compose.lazy.ParchmentCarouselPreset
import mobi.parchment.widget.adapterview.ItemAspectRatios
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs

private const val TV_SETTLE_TIMEOUT_MS = 6_000L

@RunWith(AndroidJUnit4::class)
class NativeTvFocusAndNavigationTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    @Test
    fun smoothBringIntoViewWithTvPivotAlignsFocusedItemAndPinsOffscreenFocus() {
        val state = ParchmentState()
        val req0 = FocusRequester()
        var fm: FocusManager? = null
        val composed = HashSet<Int>()
        val tops = HashMap<Int, Float>()
        var focused = -1
        var sawScrollInProgress = false

        withTvRecomposer(400, 500, content = {
            fm = LocalFocusManager.current
            TvInstrumentedPivotList(state, req0, composed, tops, { focused = it }) { sawScrollInProgress = true }
        }) {
            awaitFrames(3)
            runOnMain { assertTrue(req0.requestFocus()) }
            awaitCondition("Item 0 receives focus") { focused == 0 }

            runOnMain {
                val scrolled = state.dispatchRawDelta(1_400f)
                assertTrue(scrolled > 0f)
            }
            awaitFrames(4)
            runOnMain {
                assertTrue("Focused item 0 must stay composed off-screen", 0 in composed)
                assertTrue(state.layoutInfo.visibleItemsInfo.none { it.index == 0 })
                val returned = state.dispatchRawDelta(-1_400f)
                assertTrue(returned < 0f)
            }
            awaitFrames(3)
            runOnMain { assertTrue(req0.requestFocus()) }
            awaitCondition("Focus returned to item 0") { focused == 0 }

            repeat(7) { step ->
                runOnMain { assertTrue(checkNotNull(fm).moveFocus(FocusDirection.Down)) }
                awaitCondition("Focus reached item ${step + 1}") { focused == step + 1 }
            }
            awaitCondition("Smooth BringIntoView settles near 30% TV pivot") {
                val top7 = tops[7]
                !state.isScrollInProgress && top7 != null && abs(top7 - 150f) <= 18f
            }
            assertTrue("Expected smooth BringIntoView to report isScrollInProgress=true", sawScrollInProgress)
        }
    }

    @Test
    fun dpadUpPreventsStickyHeaderOcclusionBelowParentAndNestedHeaders() {
        val state = ParchmentState()
        val req4 = FocusRequester()
        var fm: FocusManager? = null
        val tops = HashMap<Int, Float>()
        var focused = -1

        withTvRecomposer(320, 400, content = {
            fm = LocalFocusManager.current
            val density = LocalDensity.current
            val headerH = with(density) { 60.toDp() }
            val rowH = with(density) { 80.toDp() }
            LazyParchmentList(state = state, modifier = Modifier.fillMaxSize()) {
                stickyHeader(key = 1_000L) { Box(Modifier.fillMaxWidth().height(headerH)) }
                nestedStickyHeader(key = 1_001L) { Box(Modifier.fillMaxWidth().height(headerH)) }
                items(12, key = { it.toLong() + 1L }) { idx ->
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(rowH)
                            .then(if (idx == 4) Modifier.focusRequester(req4) else Modifier)
                            .onGloballyPositioned { tops[idx] = it.positionInRoot().y }
                            .onFocusChanged { if (it.isFocused) focused = idx }
                            .focusable(),
                    )
                }
            }
        }) {
            awaitFrames(3)
            runOnMain { assertTrue(state.dispatchRawDelta(360f) > 0f) }
            awaitFrames(4)
            runOnMain { assertTrue(req4.requestFocus()) }
            awaitCondition("Item 4 focused") { focused == 4 }

            repeat(3) { step ->
                val expected = 3 - step
                runOnMain { assertTrue(checkNotNull(fm).moveFocus(FocusDirection.Up)) }
                awaitCondition("Item $expected focused below 120px pinned headers") {
                    val y = tops[expected]
                    focused == expected && !state.isScrollInProgress && y != null && y >= 116f
                }
            }
        }
    }

    @Test
    fun nestedBrowseShelvesRestoreLastFocusedCardOnVerticalReturn() {
        val outerState = ParchmentState()
        val shelfStates = List(3) { ParchmentState() }
        val startReq = FocusRequester()
        var fm: FocusManager? = null
        var focusedPair: Pair<Int, Int> = -1 to -1

        withTvRecomposer(500, 600, content = {
            fm = LocalFocusManager.current
            val density = LocalDensity.current
            val rowH = with(density) { 180.toDp() }
            val cardW = with(density) { 120.toDp() }
            LazyParchmentList(state = outerState, modifier = Modifier.fillMaxSize()) {
                items(3, key = { it.toLong() + 1L }) { shelfIdx ->
                    LazyParchmentShelf(state = shelfStates[shelfIdx], modifier = Modifier.fillMaxWidth().height(rowH)) {
                        items(6, key = { shelfIdx * 100L + it + 1L }) { cardIdx ->
                            val reqMod =
                                if (shelfIdx == 0 && cardIdx == 0) Modifier.focusRequester(startReq) else Modifier
                            Box(
                                Modifier
                                    .width(cardW)
                                    .fillMaxHeight()
                                    .then(reqMod)
                                    .onFocusChanged { if (it.isFocused) focusedPair = shelfIdx to cardIdx }
                                    .focusable(),
                            )
                        }
                    }
                }
            }
        }) {
            awaitFrames(3)
            runOnMain { assertTrue(startReq.requestFocus()) }
            awaitCondition("Focused on (0, 0)") { focusedPair == 0 to 0 }

            runOnMain { assertTrue(checkNotNull(fm).moveFocus(FocusDirection.Right)) }
            awaitCondition("Focused on (0, 1)") { focusedPair == 0 to 1 }
            runOnMain { assertTrue(checkNotNull(fm).moveFocus(FocusDirection.Right)) }
            awaitCondition("Focused on (0, 2)") { focusedPair == 0 to 2 }

            runOnMain { assertTrue(checkNotNull(fm).moveFocus(FocusDirection.Down)) }
            awaitCondition("Moved down to Shelf 1") { focusedPair.first == 1 }
            while (focusedPair.second > 0) {
                val target = focusedPair.second - 1
                runOnMain { assertTrue(checkNotNull(fm).moveFocus(FocusDirection.Left)) }
                awaitCondition("Moved left on Shelf 1 to $target") { focusedPair == 1 to target }
            }

            runOnMain { assertTrue(checkNotNull(fm).moveFocus(FocusDirection.Up)) }
            awaitCondition("Returning to Shelf 0 restores card 2") { focusedPair == 0 to 2 }
        }
    }

    @Test
    fun circularFocusWrapWorksAcrossShelfAndPattern() {
        runCircularShelfWrapScenario()
        runCircularPatternWrapScenario()
    }

    @Test
    fun circularFocusWrapWorksAcrossCarouselAndPager() {
        runCircularCarouselWrapScenario()
        runCircularPagerWrapScenario()
    }

    @Test
    fun masonryGridLocksDpadNavigationInVisualColumn() {
        val state = ParchmentState()
        val req1 = FocusRequester()
        var fm: FocusManager? = null
        var focused = -1
        val itemX = HashMap<Int, Float>()

        withTvRecomposer(300, 200, content = {
            fm = LocalFocusManager.current
            LazyParchmentMasonryGrid(
                columns = ParchmentGridCells.Fixed(3),
                aspectRatios = ItemAspectRatios { 1f },
                state = state,
                modifier = Modifier.fillMaxSize(),
            ) {
                items(18, key = { it.toLong() + 1L }) { idx ->
                    Box(
                        Modifier
                            .fillMaxSize()
                            .then(if (idx == 1) Modifier.focusRequester(req1) else Modifier)
                            .onGloballyPositioned { itemX[idx] = it.positionInRoot().x }
                            .onFocusChanged { if (it.isFocused) focused = idx }
                            .focusable(),
                    )
                }
            }
        }) {
            awaitFrames(3)
            runOnMain { assertTrue(req1.requestFocus()) }
            awaitCondition("Column 1 item 1 focused") { focused == 1 && itemX[1] != null }
            val startX = checkNotNull(itemX[1])

            repeat(4) { step ->
                val expected = 1 + (step + 1) * 3
                runOnMain { assertTrue(checkNotNull(fm).moveFocus(FocusDirection.Down)) }
                awaitCondition("Masonry D-pad Down locked in column 1 at item $expected") {
                    focused == expected && !state.isScrollInProgress
                }
                assertEquals(startX, checkNotNull(itemX[expected]), 2f)
            }
        }
    }

    @Test
    fun expandableSectionCollapseTransfersFocusToSectionHeader() {
        val state = ParchmentState()
        val accordion = ParchmentAccordionState(initialExpandedKeys = ParchmentKeySet(10L))
        val childReq = FocusRequester()
        var focusedLabel = ""
        var headerFocused = false

        withTvRecomposer(320, 400, content = {
            val rowH = with(LocalDensity.current) { 64.toDp() }
            LazyParchmentList(state = state, modifier = Modifier.fillMaxSize()) {
                expandableSection(
                    sectionKey = 10L,
                    accordionState = accordion,
                    header = { _, headerModifier ->
                        Box(
                            headerModifier
                                .fillMaxWidth()
                                .height(rowH)
                                .onFocusChanged { headerFocused = it.isFocused }
                                .focusable(),
                        )
                    },
                ) {
                    items(2, key = { 100L + it }) { idx ->
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(rowH)
                                .then(if (idx == 0) Modifier.focusRequester(childReq) else Modifier)
                                .onFocusChanged { if (it.isFocused) focusedLabel = "child-10-$idx" }
                                .focusable(),
                        )
                    }
                }
            }
        }) {
            awaitFrames(3)
            runOnMain { assertTrue(childReq.requestFocus()) }
            awaitCondition("Child 10-0 focused") { focusedLabel == "child-10-0" }

            runOnMain { accordion.collapse(10L) }
            awaitCondition("Focus transfers cleanly to header-10 on collapse") {
                state.layoutInfo.totalItemsCount == 1 && headerFocused
            }
        }
    }

    @Test
    fun tvRemoteAndGamepadKeysScrollAndRetainFocusInsideViewport() {
        val state = ParchmentState()
        val req0 = FocusRequester()
        var focused = -1

        withTvRecomposer(320, 400, content = {
            val rowH = with(LocalDensity.current) { 100.toDp() }
            LazyParchmentList(state = state, modifier = Modifier.fillMaxSize()) {
                items(30, key = { it.toLong() + 1L }) { idx ->
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(rowH)
                            .then(if (idx == 0) Modifier.focusRequester(req0) else Modifier)
                            .onFocusChanged { if (it.isFocused) focused = idx }
                            .focusable(),
                    )
                }
            }
        }) { host ->
            awaitFrames(3)
            runOnMain { assertTrue(req0.requestFocus()) }
            awaitCondition("Item 0 focused") { focused == 0 }

            val baseTime = SystemClock.uptimeMillis() + 500L
            runOnMain { assertTrue(dispatchKey(host, KeyEvent.KEYCODE_CHANNEL_DOWN, baseTime)) }
            awaitCondition("ChannelDown scrolls forward and retains focus in viewport") {
                state.scrollOffsetPixels >= 300L && focused >= 3
            }
            val afterChannelDown = state.scrollOffsetPixels

            runOnMain { assertTrue(dispatchKey(host, KeyEvent.KEYCODE_BUTTON_R1, baseTime + 250L)) }
            awaitCondition("ButtonR1 scrolls further forward and updates focus") {
                state.scrollOffsetPixels > afterChannelDown && focused >= 7
            }

            runOnMain { assertTrue(dispatchKey(host, KeyEvent.KEYCODE_MOVE_END, baseTime + 500L)) }
            awaitCondition("MoveEnd jumps to tail and focuses tail viewport") { focused >= 25 }

            runOnMain { assertTrue(dispatchKey(host, KeyEvent.KEYCODE_MOVE_HOME, baseTime + 750L)) }
            awaitCondition("MoveHome returns to start and focuses leading viewport") {
                state.scrollOffsetPixels == 0L && focused in 0..3
            }
        }
    }

    private fun runCircularShelfWrapScenario() {
        val state = ParchmentState()
        val lastReq = FocusRequester()
        var fm: FocusManager? = null
        var focused = -1

        withTvRecomposer(320, 160, content = {
            fm = LocalFocusManager.current
            val cardW = with(LocalDensity.current) { 160.toDp() }
            LazyParchmentShelf(state = state, circular = true, modifier = Modifier.fillMaxSize()) {
                items(5, key = { it.toLong() + 1L }) { idx ->
                    Box(
                        Modifier
                            .width(cardW)
                            .fillMaxHeight()
                            .then(if (idx == 4) Modifier.focusRequester(lastReq) else Modifier)
                            .onFocusChanged { if (it.isFocused) focused = idx }
                            .focusable(),
                    )
                }
            }
        }) {
            awaitFrames(3)
            runOnMain { assertTrue(state.dispatchRawDelta(480f) > 0f) }
            awaitFrames(4)
            runOnMain { assertTrue(lastReq.requestFocus()) }
            awaitCondition("Item 4 focused") { focused == 4 }

            val beforeFwd = state.scrollOffsetPixels
            runOnMain { assertTrue(checkNotNull(fm).moveFocus(FocusDirection.Right)) }
            awaitCondition("Circular shelf wraps 4->0 forward") {
                focused == 0 && !state.isScrollInProgress && state.scrollOffsetPixels > beforeFwd
            }

            runOnMain { assertTrue(state.dispatchRawDelta(160f) > 0f) }
            awaitFrames(4)
            val beforeBwd = state.scrollOffsetPixels
            runOnMain { assertTrue(checkNotNull(fm).moveFocus(FocusDirection.Left)) }
            awaitCondition("Circular shelf wraps 0->4 backward") {
                focused == 4 && !state.isScrollInProgress && state.scrollOffsetPixels < beforeBwd
            }
        }
    }

    private fun runCircularPatternWrapScenario() {
        val state = ParchmentState()
        val req0 = FocusRequester()
        var fm: FocusManager? = null
        var focused = -1
        val pattern =
            ParchmentPattern.vertical(
                listOf(GridPatternItemDefinition(0, 0, 1, 1), GridPatternItemDefinition(0, 1, 1, 1)),
            )

        withTvRecomposer(300, 300, content = {
            fm = LocalFocusManager.current
            LazyParchmentPattern(pattern = pattern, state = state, circular = true, modifier = Modifier.fillMaxSize()) {
                items(6, key = { it.toLong() + 1L }) { idx ->
                    Box(
                        Modifier
                            .fillMaxSize()
                            .then(if (idx == 0) Modifier.focusRequester(req0) else Modifier)
                            .onFocusChanged { if (it.isFocused) focused = idx }
                            .focusable(),
                    )
                }
            }
        }) {
            awaitFrames(3)
            runOnMain { assertTrue(req0.requestFocus()) }
            awaitCondition("Pattern tile 0 focused") { focused == 0 }
            runOnMain { assertTrue(checkNotNull(fm).moveFocus(FocusDirection.Up)) }
            awaitCondition("Circular pattern wraps upward to tail row") { focused in 4..5 && !state.isScrollInProgress }
        }
    }

    private fun runCircularCarouselWrapScenario() {
        val state = ParchmentState()
        val req0 = FocusRequester()
        var fm: FocusManager? = null
        var focused = -1

        withTvRecomposer(600, 240, content = {
            fm = LocalFocusManager.current
            val cardW = with(LocalDensity.current) { 300.toDp() }
            LazyParchmentCarousel(
                preset = ParchmentCarouselPreset.CENTERED_HERO,
                preferredCardWidth = cardW,
                state = state,
                options = ParchmentCarouselOptions(circular = true),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(3, key = { it.toLong() + 1L }) { idx ->
                    Box(
                        Modifier
                            .fillMaxSize()
                            .then(if (idx == 0) Modifier.focusRequester(req0) else Modifier)
                            .onFocusChanged { if (it.isFocused) focused = idx }
                            .focusable(),
                    )
                }
            }
        }) {
            awaitFrames(3)
            runOnMain { assertTrue(req0.requestFocus()) }
            awaitCondition("Carousel card 0 focused") { focused == 0 }
            for (expected in listOf(1, 2, 0, 1)) {
                runOnMain { assertTrue(checkNotNull(fm).moveFocus(FocusDirection.Right)) }
                awaitCondition("3-card circular carousel advances to card $expected") {
                    focused == expected && !state.isScrollInProgress
                }
            }
        }
    }

    private fun runCircularPagerWrapScenario() {
        val state = ParchmentState()
        val req0 = FocusRequester()
        var fm: FocusManager? = null
        var focused = -1

        withTvRecomposer(400, 200, content = {
            fm = LocalFocusManager.current
            val pad = with(LocalDensity.current) { 40.toDp() }
            LazyParchmentPager(
                state = state,
                circular = true,
                contentPadding = PaddingValues(horizontal = pad),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(2, key = { it.toLong() + 1L }) { idx ->
                    Box(
                        Modifier
                            .fillMaxSize()
                            .then(if (idx == 0) Modifier.focusRequester(req0) else Modifier)
                            .onFocusChanged { if (it.isFocused) focused = idx }
                            .focusable(),
                    )
                }
            }
        }) {
            awaitFrames(3)
            runOnMain { assertTrue(req0.requestFocus()) }
            awaitCondition("Pager page 0 focused") { focused == 0 }
            runOnMain { assertTrue(checkNotNull(fm).moveFocus(FocusDirection.Right)) }
            awaitCondition("Pager page 1 focused") { focused == 1 && !state.isScrollInProgress }
            val beforeWrap = state.scrollOffsetPixels
            runOnMain { assertTrue(checkNotNull(fm).moveFocus(FocusDirection.Right)) }
            awaitCondition("2-page circular pager wraps 1->0 forward") {
                focused == 0 && !state.isScrollInProgress && state.scrollOffsetPixels > beforeWrap
            }
        }
    }

    private fun withTvRecomposer(
        widthPx: Int,
        heightPx: Int,
        content: @Composable () -> Unit,
        block: (ComposeView) -> Unit,
    ) {
        val recomposerJob = Job()
        val context = AndroidUiDispatcher.Main + TvActiveMotionScale + recomposerJob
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
        eventTime: Long,
        repeat: Int = 0,
    ): Boolean {
        val down = KeyEvent(eventTime, eventTime, KeyEvent.ACTION_DOWN, keyCode, repeat)
        val handled = view.dispatchKeyEvent(down)
        Snapshot.sendApplyNotifications()
        return handled
    }

    private fun awaitCondition(
        description: String,
        predicate: () -> Boolean,
    ) {
        val deadline = SystemClock.uptimeMillis() + TV_SETTLE_TIMEOUT_MS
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

private object TvActiveMotionScale : MotionDurationScale {
    override val scaleFactor: Float = 1f
}

@Composable
private fun TvInstrumentedPivotList(
    state: ParchmentState,
    req0: FocusRequester,
    composed: MutableSet<Int>,
    tops: MutableMap<Int, Float>,
    onFocused: (Int) -> Unit,
    onScrollInProgress: () -> Unit,
) {
    LaunchedEffect(state) {
        snapshotFlow { state.isScrollInProgress }.collect { active ->
            if (active) onScrollInProgress()
        }
    }
    val rowH = with(LocalDensity.current) { 100.toDp() }
    CompositionLocalProvider(LocalBringIntoViewSpec provides ParchmentPivotBringIntoViewSpec(0.3f, 0f)) {
        LazyParchmentList(state = state, modifier = Modifier.fillMaxSize()) {
            items(30, key = { it.toLong() + 1L }) { idx ->
                DisposableEffect(idx) {
                    composed.add(idx)
                    onDispose { composed.remove(idx) }
                }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(rowH)
                        .then(if (idx == 0) Modifier.focusRequester(req0) else Modifier)
                        .onGloballyPositioned { tops[idx] = it.positionInRoot().y }
                        .onFocusChanged { if (it.isFocused) onFocused(idx) }
                        .focusable(),
                )
            }
        }
    }
}
