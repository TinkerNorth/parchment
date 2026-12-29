// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.graphics.Rect
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReusableContent
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ComposeViewContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.view.allViews
import androidx.core.view.isNotEmpty
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import mobi.parchment.compose.library.R
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.ItemAspectRatios
import mobi.parchment.widget.adapterview.MaskedCarouselView
import mobi.parchment.widget.adapterview.ParallaxOptions
import mobi.parchment.widget.adapterview.ParallaxView
import mobi.parchment.widget.adapterview.PlaybackFocusConfig
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.SnapAlignment
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout
import mobi.parchment.widget.adapterview.listview.ListView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlin.math.abs

private const val STAGE_WIDTH = 480
private const val STAGE_HEIGHT = 360
private const val ITEM_COUNT = 32
private const val TIMEOUT_MS = 10_000L

@RunWith(AndroidJUnit4::class)
class ComposeBridgeTvFocusTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    private val harness by lazy { TvFocusHarness(activity) }

    @Test
    fun dpadEntryFromComposeHeaderLandsOnCardDescendantAcrossLinearHosts() {
        val horizontal = TvCards(1_000L, widthPx = 120, heightPx = ViewGroup.LayoutParams.MATCH_PARENT)
        val vertical = TvCards(2_000L, widthPx = ViewGroup.LayoutParams.MATCH_PARENT, heightPx = 72)
        val passive = TvCards(9_000L, ViewGroup.LayoutParams.MATCH_PARENT, 72, itemFocusable = false)
        val carouselStyle = CarouselStyle(MaskedCarouselView.Preset.MULTI_BROWSE, preferredCardWidthPx = 140)

        harness.verifyDpadEntry("ParchmentShelf", ParchmentShelfController(ShelfStateStore())) { c ->
            ParchmentShelf(1L, horizontal, c as ParchmentShelfController, Modifier.fillMaxSize())
        }
        harness.verifyDpadEntry("ParchmentShelf(nestedScroll)", ParchmentShelfController(ShelfStateStore())) { c ->
            ParchmentShelf(
                shelfId = 2L,
                adapter = horizontal,
                controller = c as ParchmentShelfController,
                modifier = Modifier.fillMaxSize(),
                nestedScroll = ParchmentNestedScroll.DRAG,
            )
        }
        harness.verifyDpadEntry("ParchmentList", ParchmentListController(ShelfStateStore())) { c ->
            ParchmentList(3L, vertical, c as ParchmentListController, Modifier.fillMaxSize())
        }
        harness.verifyDpadEntry("ParchmentList(nestedScroll)", ParchmentListController(ShelfStateStore())) { c ->
            ParchmentList(
                listId = 4L,
                adapter = vertical,
                controller = c as ParchmentListController,
                modifier = Modifier.fillMaxSize(),
                nestedScroll = ParchmentNestedScroll.DRAG,
            )
        }
        harness.verifyDpadEntry("ParchmentCarousel", ParchmentCarouselController(ShelfStateStore())) { c ->
            ParchmentCarousel(9L, horizontal, carouselStyle, c as ParchmentCarouselController, Modifier.fillMaxSize())
        }
        harness.verifyDpadEntry("ParchmentParallax", ParchmentParallaxController(ShelfStateStore())) { c ->
            val layers = remember { ParallaxLayers(passive, vertical, ParallaxOptions.DEFAULT, motionEnabled = false) }
            ParchmentParallax(10L, layers, c as ParchmentParallaxController, Modifier.fillMaxSize())
        }
    }

    @Test
    fun dpadEntryFromComposeHeaderLandsOnCardDescendantAcrossGridHosts() {
        val gridCards = TvCards(3_000L, widthPx = ViewGroup.LayoutParams.MATCH_PARENT, heightPx = 88)
        val pattern =
            SectionLayout.mosaic(
                GridPatternGroupDefinition(
                    true,
                    listOf(GridPatternItemDefinition(0, 0, 1, 1), GridPatternItemDefinition(1, 0, 1, 1)),
                ),
            )

        harness.verifyDpadEntry("ParchmentGrid", ParchmentGridController(ShelfStateStore())) { c ->
            ParchmentGrid(5L, gridCards, 2, c as ParchmentGridController, Modifier.fillMaxSize())
        }
        harness.verifyDpadEntry("ParchmentPatternGrid", ParchmentPatternGridController(ShelfStateStore())) { c ->
            ParchmentPatternGrid(6L, gridCards, pattern, c as ParchmentPatternGridController, Modifier.fillMaxSize())
        }
        harness.verifyDpadEntry("ParchmentMasonryGrid", ParchmentMasonryGridController(ShelfStateStore())) { c ->
            ParchmentMasonryGrid(7L, gridCards, 2, c as ParchmentMasonryGridController, Modifier.fillMaxSize())
        }
        harness.verifyDpadEntry("ParchmentJustifiedGrid", ParchmentJustifiedGridController(ShelfStateStore())) { c ->
            ParchmentJustifiedGrid(8L, gridCards, 96, c as ParchmentJustifiedGridController, Modifier.fillMaxSize())
        }
    }

    @Test
    fun focusAlignmentCenterAlignsFocusedCardAndResetsAcrossDetachAndRebind() {
        val cards = TvCards(10_000L, widthPx = 120, heightPx = ViewGroup.LayoutParams.MATCH_PARENT)
        val configured = ParchmentShelfController(ShelfStateStore()).apply { setFocusAlignment(SnapAlignment.CENTER) }
        val fresh = ParchmentShelfController(ShelfStateStore())
        val active = mutableStateOf(configured)
        val reuseKey = mutableIntStateOf(0)
        lateinit var host: ComposeView
        lateinit var shelf: ListView<*>

        harness.exitTouchMode()
        harness.onMain { screen ->
            host = ComposeView(screen)
            host.setContent {
                ReusableContent(reuseKey.intValue) {
                    ParchmentShelf(reuseKey.intValue + 1L, cards, active.value, Modifier.fillMaxSize())
                }
            }
            screen.setContentView(host, ViewGroup.LayoutParams(STAGE_WIDTH, 140))
            harness.awaitCondition("configured shelf attached") { configured.isAttached && readyShelf(host) != null }
            shelf = checkNotNull(readyShelf(host))
            assertTrue(configured.focusPosition(0))
            harness.awaitCondition("configured initial focus 0") { configured.focusedPosition == 0 }
        }

        harness.stepDpad(KeyEvent.KEYCODE_DPAD_RIGHT, 1..5, configured)
        harness.onMain {
            assertCenteredHorizontally(harness, shelf)
            active.value = fresh
            reuseKey.intValue = 1
            harness.awaitCondition("fresh shelf attached") { fresh.isAttached && !configured.isAttached }
            assertSame(shelf, host.findViewById(R.id.compose_shelf))
            assertTrue(fresh.focusPosition(0))
            harness.awaitCondition("fresh initial focus 0") { fresh.focusedPosition == 0 }
        }

        harness.stepDpad(KeyEvent.KEYCODE_DPAD_RIGHT, 1..2, fresh)
        harness.onMain {
            harness.awaitCondition("fresh unaligned card 2 at left=240") {
                !shelf.isLayoutRequested && shelf.findFocus()?.left == 240
            }
            active.value = configured
            reuseKey.intValue = 2
            harness.awaitCondition("configured shelf reattached") { configured.isAttached && !fresh.isAttached }
            assertTrue(configured.focusPosition(0))
            harness.awaitCondition("configured reattached focus 0") { configured.focusedPosition == 0 }
        }

        harness.stepDpad(KeyEvent.KEYCODE_DPAD_RIGHT, 1..5, configured)
        harness.onMain { screen ->
            assertCenteredHorizontally(harness, shelf)
            screen.setContentView(View(screen))
        }
    }

    @Test
    fun parallaxFocusAndSnapAlignmentForwardToForegroundAndResetOnDetach() {
        val background = TvCards(15_000L, ViewGroup.LayoutParams.MATCH_PARENT, 72, itemFocusable = false)
        val foreground = TvCards(16_000L, ViewGroup.LayoutParams.MATCH_PARENT, 72)
        val configured =
            ParchmentParallaxController(ShelfStateStore()).apply {
                setFocusAlignment(SnapAlignment.CENTER)
                setSnapAlignment(SnapAlignment.CENTER)
            }
        val fresh = ParchmentParallaxController(ShelfStateStore())
        val active = mutableStateOf(configured)
        val reuseKey = mutableIntStateOf(0)
        lateinit var host: ComposeView

        harness.exitTouchMode()
        harness.onMain { screen ->
            host = ComposeView(screen)
            host.setContent {
                ReusableContent(reuseKey.intValue) {
                    val layers = remember { ParallaxLayers(background, foreground, ParallaxOptions.DEFAULT, false) }
                    ParchmentParallax(reuseKey.intValue + 50L, layers, active.value, Modifier.fillMaxSize())
                }
            }
            screen.setContentView(host, ViewGroup.LayoutParams(STAGE_WIDTH, STAGE_HEIGHT))
            harness.awaitCondition("parallax foreground ready") {
                val fg = host.findViewById<ListView<*>>(R.id.parchment_compose_foreground)
                configured.isAttached && fg != null && fg.hasWindowFocus() && fg.isNotEmpty()
            }
            val stage = host.findViewById<ParallaxView>(R.id.parchment_compose_pair)
            val fg = host.findViewById<ListView<*>>(R.id.parchment_compose_foreground)
            assertEquals(ViewGroup.FOCUS_AFTER_DESCENDANTS, stage.descendantFocusability)
            assertEquals(ViewGroup.FOCUS_AFTER_DESCENDANTS, fg.descendantFocusability)
            assertTrue(configured.focusPosition(0))
            harness.awaitCondition("parallax initial focus 0") { configured.focusedPosition == 0 }
        }

        harness.stepDpad(KeyEvent.KEYCODE_DPAD_DOWN, 1..4, configured)
        harness.onMain { screen ->
            val fg = host.findViewById<ListView<*>>(R.id.parchment_compose_foreground)
            harness.awaitCondition("parallax row 4 centered") {
                val focusedRow = fg.findFocus()
                !fg.isLayoutRequested &&
                    focusedRow != null &&
                    abs((focusedRow.top + focusedRow.bottom) / 2 - fg.height / 2) <= 4
            }
            active.value = fresh
            reuseKey.intValue = 1
            harness.awaitCondition("parallax fresh controller attached") { fresh.isAttached && !configured.isAttached }
            assertEquals(AdapterView.INVALID_POSITION, configured.focusedPosition)
            screen.setContentView(View(screen))
        }
    }

    @Test
    fun focusedPositionSnapshotAndOnItemFocusedTrackDpadAndResetOnComposeExit() {
        val cards = TvCards(20_000L, widthPx = 120, heightPx = ViewGroup.LayoutParams.MATCH_PARENT)
        val controller = ParchmentShelfController(ShelfStateStore())
        val headerRequester = FocusRequester()
        var headerFocused = false
        val focusedEvents = mutableListOf<Pair<Int, Long>>()
        val snapshots = mutableListOf<Int>()
        val mounted = mutableStateOf(true)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        lateinit var host: ComposeView

        val job = scope.launch { snapshotFlow { controller.focusedPosition }.collect(snapshots::add) }
        try {
            harness.onMain { screen ->
                assertEquals(AdapterView.INVALID_POSITION, controller.focusedPosition)
                host = ComposeView(screen)
                host.setContent {
                    Column(Modifier.fillMaxSize()) {
                        HeaderBox(headerRequester) { headerFocused = it }
                        if (mounted.value) {
                            ParchmentShelf(
                                shelfId = 101L,
                                adapter = cards,
                                controller = controller,
                                modifier = Modifier.fillMaxWidth().weight(1f),
                                callbacks =
                                    ParchmentItemCallbacks(
                                        onItemFocused = { p, id -> focusedEvents.add(p to id) },
                                    ),
                            )
                        }
                    }
                }
                screen.setContentView(host, ViewGroup.LayoutParams(STAGE_WIDTH, STAGE_HEIGHT))
                harness.awaitCondition { controller.isAttached && readyShelf(host) != null }
                assertEquals(AdapterView.INVALID_POSITION, controller.focusedPosition)
            }

            harness.focusComposeHeader(host, headerRequester) { headerFocused }
            verifyShelfDpadRoundTrip(controller, focusedEvents, snapshots) { headerFocused }

            harness.onMain { screen ->
                mounted.value = false
                harness.awaitCondition { !controller.isAttached }
                assertEquals(AdapterView.INVALID_POSITION, controller.focusedPosition)
                screen.setContentView(View(screen))
            }
        } finally {
            job.cancel()
            scope.cancel()
        }
    }

    @Test
    fun focusPositionFocusesDrawnAndOffscreenItemsAndHandlesInvalidRequests() {
        val rows = TvCards(30_000L, widthPx = ViewGroup.LayoutParams.MATCH_PARENT, heightPx = 72)
        val controller = ParchmentListController(ShelfStateStore())
        val focusedEvents = mutableListOf<Pair<Int, Long>>()

        harness.onMain { screen ->
            assertFalse(controller.focusPosition(0))
            val host = ComposeView(screen)
            host.setContent {
                ParchmentList(
                    listId = 201L,
                    adapter = rows,
                    controller = controller,
                    modifier = Modifier.fillMaxSize(),
                    callbacks = ParchmentItemCallbacks(onItemFocused = { p, id -> focusedEvents.add(p to id) }),
                )
            }
            screen.setContentView(host, ViewGroup.LayoutParams(STAGE_WIDTH, STAGE_HEIGHT))
            harness.awaitCondition {
                val list = host.findViewById<ListView<*>>(R.id.parchment_compose_list)
                controller.isAttached && list != null && list.hasWindowFocus() && list.isNotEmpty()
            }

            assertFalse(controller.focusPosition(-1))
            assertFalse(controller.focusPosition(ITEM_COUNT))

            val list = host.findViewById<ListView<*>>(R.id.parchment_compose_list)
            assertTrue(controller.focusPosition(2))
            harness.awaitCondition { controller.focusedPosition == 2 }
            assertEquals(2, list.getPositionForView(checkNotNull(list.findFocus())))
            assertEquals(2 to 30_002L, focusedEvents.last())

            assertTrue(controller.focusPosition(20))
            harness.awaitCondition { controller.focusedPosition == 20 }
            assertEquals(20, list.getPositionForView(checkNotNull(list.findFocus())))
            assertEquals(20 to 30_020L, focusedEvents.last())
            screen.setContentView(View(screen))
        }
    }

    @Test
    fun shelfLogicalDirectionAndPlaybackFocusObservationWorkEndToEnd() {
        val cards = TvCards(40_000L, widthPx = 120, heightPx = ViewGroup.LayoutParams.MATCH_PARENT)
        val logical = ParchmentShelfController(ShelfStateStore()).apply { setUseLogicalDirection(true) }
        val reset = ParchmentShelfController(ShelfStateStore())
        val active = mutableStateOf(logical)
        val reuseKey = mutableIntStateOf(0)

        harness.onMain { screen ->
            assertNull(logical.observePlaybackFocus { _, _, _, _, _ -> })
            val host = ComposeView(screen)
            host.setContent {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    ReusableContent(reuseKey.intValue) {
                        ParchmentShelf(reuseKey.intValue + 300L, cards, active.value, Modifier.fillMaxSize())
                    }
                }
            }
            screen.setContentView(host, ViewGroup.LayoutParams(STAGE_WIDTH, 140))
            harness.awaitCondition {
                val shelf = readyShelf(host)
                logical.isAttached && shelf != null && shelf.childCount >= 2
            }

            val shelf = checkNotNull(readyShelf(host))
            assertTrue(findChildAtPosition(shelf, 0).left > findChildAtPosition(shelf, 1).left)
            verifyPlaybackFocusObservation(logical, expectedStartId = 40_000L)

            active.value = reset
            reuseKey.intValue = 1
            harness.awaitCondition("reset shelf physical order restored") {
                reset.isAttached &&
                    !logical.isAttached &&
                    !shelf.isLayoutRequested &&
                    shelf.childCount >= 2 &&
                    findChildAtPosition(shelf, 0).left < findChildAtPosition(shelf, 1).left
            }
            screen.setContentView(View(screen))
        }
    }

    @Test
    fun parchmentComposeRowRetainsDeterministicViewIdsAndRestoresNestedShelfFocus() {
        val listState = LazyListState()
        val store = ShelfStateStore()
        lateinit var host: ComposeView

        harness.onMain { screen ->
            verifyDeterministicComposeRowIds(screen)
            host = ComposeView(screen)
            val rowContext = ComposeViewContext(host)
            host.setContent {
                LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                    items(12, key = { 50_000L + it * 100L }) { index ->
                        val shelfKey = 50_000L + index * 100L
                        val adapter = remember(shelfKey) { ComposeRowCards(shelfKey, rowContext) }
                        ParchmentShelf(shelfKey, adapter, store, Modifier.fillParentMaxSize())
                    }
                }
            }
            screen.setContentView(host, ViewGroup.LayoutParams(STAGE_WIDTH, 140))
            harness.awaitCondition("compose row shelf 0 visible") { visibleShelf(host, 50_000L) != null }
            assertTrue(checkNotNull(visibleShelf(host, 50_000L)).getChildAt(0).requestFocusFromTouch())
        }

        harness.exitTouchMode()
        for (target in 1..3) {
            harness.sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
            harness.onMain {
                val shelf0 = checkNotNull(visibleShelf(host, 50_000L))
                harness.awaitCondition("compose row focus $target") {
                    shelf0.findFocus()?.let(shelf0::getPositionForView) == target
                }
            }
        }

        harness.onMain { screen ->
            val shelf0 = checkNotNull(visibleShelf(host, 50_000L))
            val focusedBefore = checkNotNull(shelf0.findFocus())
            assertEquals(3, shelf0.getPositionForView(focusedBefore))
            assertNotEquals(View.NO_ID, focusedBefore.id)

            var reused = false
            for (index in 1 until 12) {
                listState.scrollToItem(index)
                val targetId = 50_000L + index * 100L
                harness.awaitCondition { visibleShelf(host, targetId) != null }
                val next = checkNotNull(visibleShelf(host, targetId))
                if (index == 1) assertTrue(next.getChildAt(0).requestFocus())
                if (next === shelf0) reused = true
            }
            assertTrue(reused)

            listState.scrollToItem(0)
            harness.awaitCondition { visibleShelf(host, 50_000L) != null }
            val restored = checkNotNull(visibleShelf(host, 50_000L))
            assertTrue(restored.requestFocus(View.FOCUS_FORWARD))
            val restoredFocus = checkNotNull(restored.findFocus())
            assertEquals(3, restored.getPositionForView(restoredFocus))
            assertNotEquals(View.NO_ID, restoredFocus.id)
            screen.setContentView(View(screen))
        }
    }

    private fun verifyShelfDpadRoundTrip(
        controller: ParchmentShelfController,
        focusedEvents: List<Pair<Int, Long>>,
        snapshots: List<Int>,
        isHeaderFocused: () -> Boolean,
    ) {
        harness.sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        harness.onMain {
            harness.awaitCondition { controller.focusedPosition == 0 }
            assertEquals(listOf(0 to 20_000L), focusedEvents)
            assertTrue(0 in snapshots)
        }
        harness.sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        harness.onMain {
            harness.awaitCondition { controller.focusedPosition == 1 }
            assertEquals(1 to 20_001L, focusedEvents.last())
        }
        harness.sendKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        harness.onMain {
            harness.awaitCondition { controller.focusedPosition == 2 }
            assertEquals(2 to 20_002L, focusedEvents.last())
        }
        harness.sendKey(KeyEvent.KEYCODE_DPAD_UP)
        harness.onMain {
            harness.awaitCondition { isHeaderFocused() && controller.focusedPosition == AdapterView.INVALID_POSITION }
            assertEquals(AdapterView.INVALID_POSITION, snapshots.lastOrNull())
            assertEquals(3, focusedEvents.size)
        }
        harness.sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        harness.onMain {
            harness.awaitCondition { controller.focusedPosition == 2 }
            assertEquals(2 to 20_002L, focusedEvents.last())
        }
    }
}

private class TvFocusHarness(
    private val activity: ActivityScenarioRule<ShelfConsumerActivity>,
) {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    fun verifyDpadEntry(
        label: String,
        controller: ParchmentHostController,
        content: @Composable (ParchmentHostController) -> Unit,
    ) {
        val headerRequester = FocusRequester()
        var headerFocused = false
        lateinit var host: ComposeView

        onMain { screen ->
            host = ComposeView(screen)
            host.setContent {
                Column(Modifier.fillMaxSize()) {
                    HeaderBox(headerRequester) { headerFocused = it }
                    Box(Modifier.fillMaxWidth().weight(1f)) { content(controller) }
                }
            }
            screen.setContentView(host, ViewGroup.LayoutParams(STAGE_WIDTH, STAGE_HEIGHT))
            awaitCondition {
                val adapterView = findInteractiveAdapterView(host)
                controller.isAttached && adapterView != null && adapterView.hasWindowFocus() && adapterView.isNotEmpty()
            }
            val adapterView = checkNotNull(findInteractiveAdapterView(host))
            assertEquals(
                "$label descendantFocusability",
                ViewGroup.FOCUS_AFTER_DESCENDANTS,
                adapterView.descendantFocusability,
            )
            if (label.contains("nestedScroll")) {
                val nestedHost = checkNotNull(adapterView.parent as? ViewGroup)
                assertEquals("$label nested host", ViewGroup.FOCUS_AFTER_DESCENDANTS, nestedHost.descendantFocusability)
            }
        }

        focusComposeHeader(host, headerRequester) { headerFocused }
        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)

        onMain { screen ->
            val adapterView = checkNotNull(findInteractiveAdapterView(host))
            awaitCondition { adapterView.hasFocus() }
            val focused = checkNotNull(adapterView.findFocus())
            assertFalse("$label trapped focus on container", adapterView.isFocused)
            assertNotEquals(AdapterView.INVALID_POSITION, adapterView.getPositionForView(focused))
            assertTrue("$label controller.focusedPosition >= 0", controller.focusedPosition >= 0)
            screen.setContentView(View(screen))
        }
    }

    fun focusComposeHeader(
        host: ComposeView,
        headerRequester: FocusRequester,
        isHeaderFocused: () -> Boolean,
    ) {
        instrumentation.setInTouchMode(false)
        onMain {
            assertTrue(headerRequester.requestFocus())
            awaitCondition("compose header focused", isHeaderFocused)
        }
        if (host.isInTouchMode) {
            sendKey(KeyEvent.KEYCODE_DPAD_UP)
            onMain {
                if (!isHeaderFocused()) assertTrue(headerRequester.requestFocus())
                awaitCondition { !host.isInTouchMode && isHeaderFocused() }
            }
        }
    }

    fun exitTouchMode() {
        instrumentation.setInTouchMode(false)
    }

    fun stepDpad(
        keyCode: Int,
        targets: IntRange,
        controller: ParchmentHostController,
    ) {
        instrumentation.setInTouchMode(false)
        for (target in targets) {
            sendKey(keyCode)
            onMain {
                awaitCondition("stepDpad -> $target (current=${controller.focusedPosition})") {
                    controller.focusedPosition == target
                }
            }
        }
    }

    fun sendKey(keyCode: Int) {
        instrumentation.sendKeyDownUpSync(keyCode)
        instrumentation.waitForIdleSync()
    }

    fun onMain(block: suspend (ShelfConsumerActivity) -> Unit) {
        val screen =
            runBlocking {
                suspendCoroutine<ShelfConsumerActivity> { activity.scenario.onActivity(it::resume) }
            }
        runBlocking {
            withContext(Dispatchers.Main) {
                withTimeout(TIMEOUT_MS) { block(screen) }
            }
        }
    }

    suspend fun awaitCondition(
        description: String = "condition",
        predicate: () -> Boolean,
    ) {
        try {
            withTimeout(TIMEOUT_MS) {
                while (!predicate()) awaitFrame()
            }
        } catch (error: TimeoutCancellationException) {
            throw AssertionError("Timed out waiting for $description", error)
        }
    }
}

@Composable
private fun HeaderBox(
    requester: FocusRequester,
    onFocusChanged: (Boolean) -> Unit,
) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(48.dp)
            .focusRequester(requester)
            .onFocusChanged { onFocusChanged(it.isFocused) }
            .focusable(),
    )
}

private suspend fun assertCenteredHorizontally(
    harness: TvFocusHarness,
    shelf: ListView<*>,
) {
    harness.awaitCondition("card horizontally centered in shelf") {
        val focusedCard = shelf.findFocus()
        !shelf.isLayoutRequested &&
            focusedCard != null &&
            abs((focusedCard.left + focusedCard.right) / 2 - shelf.width / 2) <= 4
    }
}

private fun verifyPlaybackFocusObservation(
    controller: ParchmentHostController,
    expectedStartId: Long,
) {
    val observed = mutableListOf<Pair<Int, Long>>()
    val playback =
        checkNotNull(
            controller.observePlaybackFocus(
                config = PlaybackFocusConfig.Builder().dwellMillis(0L).build(),
                eligibility = { position, _ -> position % 2 == 0 },
            ) { activePos, activeId, _, _, _ ->
                observed.add(activePos to activeId)
            },
        )
    try {
        playback.evaluateNow()
        assertTrue(playback.activePosition >= 0 && playback.activePosition % 2 == 0)
        assertEquals(expectedStartId + playback.activePosition, playback.activeStableId)
        assertTrue(observed.any { (pos, _) -> pos == playback.activePosition })
    } finally {
        playback.close()
    }
    assertEquals(AdapterView.INVALID_POSITION, playback.activePosition)
}

private fun verifyDeterministicComposeRowIds(screen: ShelfConsumerActivity) {
    val parent = screen.findViewById<ViewGroup>(android.R.id.content)
    val rowA = ParchmentComposeRow(screen)
    val rowB = ParchmentComposeRow(screen)
    val composeViewA = rowA.getChildAt(0) as ComposeView
    val composeViewB = rowB.getChildAt(0) as ComposeView
    assertNotEquals(View.NO_ID, composeViewA.id)
    assertEquals(composeViewA.id, composeViewB.id)
    assertEquals(ViewGroup.FOCUS_AFTER_DESCENDANTS, rowA.descendantFocusability)
    assertSame(composeViewA, rowA.findViewById(composeViewA.id))

    val hostContext = ComposeViewContext(parent)
    rowA.setComposeViewContext(hostContext)
    rowB.setComposeViewContext(hostContext)
    rowA.bindContent(1L) { Box(Modifier.fillMaxSize().focusable()) }
    rowB.bindContent(2L) { Box(Modifier.fillMaxSize().focusable()) }
    val innerA = composeViewA.getChildAt(0)
    val innerB = composeViewB.getChildAt(0)
    assertNotNull(innerA)
    assertNotNull(innerB)
    assertNotEquals(View.NO_ID, innerA.id)
    assertEquals(innerA.id, innerB.id)
    assertSame(innerA, rowA.findViewById(innerA.id))
    rowA.onRowReleased()
    rowB.onRowReleased()
}

private fun readyShelf(host: ComposeView): ListView<*>? {
    val shelf = host.findViewById<ListView<*>>(R.id.compose_shelf) ?: return null
    return if (shelf.hasWindowFocus() && shelf.isNotEmpty()) shelf else null
}

private fun findInteractiveAdapterView(root: View): AbstractAdapterView<*, *>? {
    val foreground = root.findViewById<AbstractAdapterView<*, *>>(R.id.parchment_compose_foreground)
    return foreground ?: root.allViews.filterIsInstance<AbstractAdapterView<*, *>>().firstOrNull()
}

private fun visibleShelf(
    host: ComposeView,
    firstItemId: Long,
): ListView<*>? =
    host.allViews.filterIsInstance<ListView<*>>().singleOrNull { shelf ->
        shelf.hasWindowFocus() &&
            shelf.getGlobalVisibleRect(Rect()) &&
            shelf.isNotEmpty() &&
            shelf.adapter?.getItemId(0) == firstItemId
    }

private fun findChildAtPosition(
    host: AbstractAdapterView<*, *>,
    position: Int,
): View {
    for (index in 0 until host.childCount) {
        val child = host.getChildAt(index)
        if (host.getPositionForView(child) == position) return child
    }
    throw AssertionError("Position $position is not drawn in host")
}

private class TvCards(
    private val startId: Long,
    private val widthPx: Int,
    private val heightPx: Int,
    private val itemFocusable: Boolean = true,
) : BaseAdapter(),
    ItemAspectRatios {
    override fun getCount(): Int = ITEM_COUNT

    override fun hasStableIds(): Boolean = true

    override fun getItem(position: Int): Long = startId + position

    override fun getItemId(position: Int): Long = startId + position

    override fun getItemAspectRatio(position: Int): Float = if (position % 2 == 0) 1.25f else 0.85f

    override fun getView(
        position: Int,
        convertView: View?,
        parent: ViewGroup,
    ): View {
        val card =
            convertView as? TextView
                ?: TextView(parent.context).apply {
                    layoutParams = ViewGroup.LayoutParams(widthPx, heightPx)
                    gravity = Gravity.CENTER
                    isFocusable = itemFocusable
                    isFocusableInTouchMode = false
                }
        card.text = String.format(Locale.getDefault(), "Card %02d", position)
        return card
    }
}

private class ComposeRowCards(
    private val startId: Long,
    private val hostContext: ComposeViewContext,
) : BaseAdapter() {
    override fun getCount(): Int = 16

    override fun hasStableIds(): Boolean = true

    override fun getItem(position: Int): Long = startId + position

    override fun getItemId(position: Int): Long = startId + position

    override fun getView(
        position: Int,
        convertView: View?,
        parent: ViewGroup,
    ): View {
        val row =
            convertView as? ParchmentComposeRow
                ?: ParchmentComposeRow(parent.context).apply {
                    layoutParams = FrameLayout.LayoutParams(120, ViewGroup.LayoutParams.MATCH_PARENT)
                    setComposeViewContext(hostContext)
                }
        val itemId = getItemId(position)
        row.bindContent(itemId) { Box(Modifier.fillMaxSize().focusable()) }
        return row
    }
}
