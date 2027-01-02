// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.motion

import android.app.Activity
import android.os.Build
import android.os.VibratorManager
import android.view.KeyEvent
import android.view.SoundEffectConstants
import android.view.View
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusProperties
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.LazyParchmentCarousel
import mobi.parchment.compose.lazy.LazyParchmentGrid
import mobi.parchment.compose.lazy.LazyParchmentList
import mobi.parchment.compose.lazy.LazyParchmentShelf
import mobi.parchment.compose.lazy.ParchmentGridCells
import mobi.parchment.compose.lazy.ParchmentHapticDetentConfig
import mobi.parchment.compose.lazy.ParchmentHapticDetentController
import mobi.parchment.compose.lazy.ParchmentHapticDetentType
import mobi.parchment.compose.lazy.ParchmentHapticDetentsNode
import mobi.parchment.compose.lazy.ParchmentItemGestureCallbacks
import mobi.parchment.compose.lazy.ParchmentItemGestureConfig
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentMorphContainer
import mobi.parchment.compose.lazy.ParchmentMorphMode
import mobi.parchment.compose.lazy.ParchmentMotionPresets
import mobi.parchment.compose.lazy.ParchmentSection
import mobi.parchment.compose.lazy.ParchmentSectionList
import mobi.parchment.compose.lazy.ParchmentSectionScrubber
import mobi.parchment.compose.lazy.ParchmentSelectionState
import mobi.parchment.compose.lazy.ParchmentSlotDecoration
import mobi.parchment.compose.lazy.ParchmentSlotDecorationScope
import mobi.parchment.compose.lazy.ParchmentSpatialMotionPolicy
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.internal.motion.CardSurfaceDrawNode
import mobi.parchment.compose.lazy.internal.motion.CardTransformNode
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.parchmentDragRangeSelect
import mobi.parchment.compose.lazy.parchmentFocusToAlign
import mobi.parchment.compose.lazy.parchmentItemGestures
import mobi.parchment.compose.lazy.parchmentSlotDecoration
import mobi.parchment.compose.lazy.rememberParchmentItemGestureState
import mobi.parchment.compose.lazy.resolveScrubberKeyTarget
import mobi.parchment.compose.lazy.testing.FakeMeasureScope
import mobi.parchment.compose.lazy.testing.FakePlaceable
import mobi.parchment.compose.lazy.testing.TestLayerRecorder
import mobi.parchment.compose.lazy.testing.fakeMeasurableFor
import mobi.parchment.compose.lazy.testing.withComposeNativeHost
import mobi.parchment.widget.adapterview.SnapAlignment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
public class NativeTvSpatialGesturesAndMorphTest {
    @Test
    public fun allSevenSpatialMotionPresetsEvaluateOncePerFrameAndSkipPlacementLayoutReads() {
        verifyAllSevenSpatialPresetsSingleEvalAndZeroPlacementReads()
    }

    @Test
    public fun cardTransformNodeBoostsFocusZOrderAndBlocksFocusWhenHidden() {
        verifyCardTransformFocusZOrderAndHiddenFocusBlock()
    }

    @Test
    public fun slotDecorationNodeReusesStateInstanceAcrossFramesWithZeroAllocations() {
        verifySlotDecorationZeroPerFrameAllocations()
    }

    @Test
    public fun hapticDetentsPlaysSoundFallbackOnVibratorlessTvAndShortCircuitsSilentTvObserver() {
        verifyHapticSoundFallbackAndSilentTvShortCircuit()
    }

    @Test
    public fun itemGesturesKeyboardReorderDragModeAndSwipeShortcutsRespectRtl() {
        verifyItemGesturesKeyboardRtlAndDragMode()
    }

    @Test
    public fun dragRangeSelectKeyboardToggleAndShiftDpadRangeExtendInList() {
        verifyDragRangeSelectKeyboardAndShiftExtend()
    }

    @Test
    public fun sectionScrubberFocusAndDpadPageNavigationWithBoundaryEscapeAndFocusToAlign() {
        verifySectionScrubberAndFocusToAlign()
    }

    @Test
    public fun morphContainerRestoresFocusAcrossListGridCarouselAndDoesNotStealWhenUnfocused() {
        verifyMorphContainerFocusRestoreAcrossModes()
    }
}

private fun verifyAllSevenSpatialPresetsSingleEvalAndZeroPlacementReads() {
    val presets: List<ParchmentSpatialMotionPolicy> =
        listOf(
            ParchmentMotionPresets.coverFlow3D(),
            ParchmentMotionPresets.cylindricalWheel(),
            ParchmentMotionPresets.cardCube(),
            ParchmentMotionPresets.bookFlip(),
            ParchmentMotionPresets.accordionFold(),
            ParchmentMotionPresets.helixDepthWheel(),
            ParchmentMotionPresets.cardDeckStack(),
        )
    for (preset in presets) {
        var evalCount = 0
        val countingPolicy =
            ParchmentSpatialMotionPolicy { pose ->
                evalCount++
                with(preset) { evaluate(pose) }
            }
        val state = createSingleItemSpatialState()
        val cardNode = CardTransformNode(state, 0, countingPolicy, 0, cullOffscreen = false)
        val drawNode = CardSurfaceDrawNode(state, 0, countingPolicy, clipShape = RoundedCornerShape(12.dp))

        assertTrue(cardNode.resolveZIndex().isFinite())
        val placeable = FakePlaceable(200, 100)
        val scope = FakeMeasureScope(parentWidth = 400)
        val result = with(cardNode) { scope.measure(fakeMeasurableFor(placeable), Constraints()) }
        var layoutInfoReads = 0
        val snap = Snapshot.takeSnapshot(readObserver = { if (it === state.layoutInfo) layoutInfoReads++ })
        try {
            snap.enter { result.placeChildren() }
        } finally {
            snap.dispose()
        }
        assertEquals("Placement with cullOffscreen=false must make 0 layoutInfo reads", 0, layoutInfoReads)
        requireNotNull(placeable.layerBlock).invoke(GraphicsLayerScope())
        TestLayerRecorder().runDraw { with(drawNode) { draw() } }
        assertEquals("All 4 passes on the same frame must evaluate spatial policy ONCE", 1, evalCount)

        val nextInfo =
            ParchmentLayoutInfo(
                visibleItemsInfo = listOf(ParchmentItemInfo(0, 1L, IntOffset(120, 0), IntSize(200, 100))),
                viewportStartOffset = 20L,
                viewportEndOffset = 420L,
                totalItemsCount = 1,
                viewportSize = IntSize(400, 100),
                orientation = Orientation.Horizontal,
            )
        state.applyMeasureResult(nextInfo, firstIndex = 0, firstOffset = 20, nextAnchor = null)
        assertTrue(cardNode.resolveZIndex().isFinite())
        requireNotNull(placeable.layerBlock).invoke(GraphicsLayerScope())
        TestLayerRecorder().runDraw { with(drawNode) { draw() } }
        assertEquals(2, evalCount)
    }
}

private fun verifyCardTransformFocusZOrderAndHiddenFocusBlock() {
    val state = createSingleItemSpatialState()
    var visibleFlag = true
    val policy =
        ParchmentSpatialMotionPolicy {
            zIndex = 2f
            visible = visibleFlag
        }
    val node = CardTransformNode(state, 0, policy, 0, cullOffscreen = false)
    assertEquals(2f, node.resolveZIndex(), 1e-4f)

    node.onFocusEvent(TvFocusState(isFocused = true))
    assertEquals(52f, node.resolveZIndex(), 1e-4f)

    visibleFlag = false
    val frame2 =
        ParchmentLayoutInfo(
            visibleItemsInfo = listOf(ParchmentItemInfo(0, 1L, IntOffset(105, 0), IntSize(200, 100))),
            viewportStartOffset = 5L,
            viewportEndOffset = 405L,
            totalItemsCount = 1,
            viewportSize = IntSize(400, 100),
            orientation = Orientation.Horizontal,
        )
    state.applyMeasureResult(frame2, firstIndex = 0, firstOffset = 5, nextAnchor = null)
    assertEquals("Hidden card must not retain focus Z-order boost", 2f, node.resolveZIndex(), 1e-4f)

    val hiddenProps = TvFocusProperties()
    node.applyFocusProperties(hiddenProps)
    assertFalse("Hidden card must set focusProperties.canFocus = false", hiddenProps.canFocus)

    node.onFocusEvent(TvFocusState(isFocused = false))
    visibleFlag = true
    state.applyMeasureResult(createSingleItemSpatialState().layoutInfo, 0, 0, null)
    val visibleProps = TvFocusProperties()
    node.applyFocusProperties(visibleProps)
    assertTrue(visibleProps.canFocus)
}

private fun verifySlotDecorationZeroPerFrameAllocations() {
    val state = ParchmentState()
    val seenInstances = ArrayList<ParchmentSlotDecorationScope>()
    val seenProgress = ArrayList<Float>()
    val decoration =
        ParchmentSlotDecoration { decState ->
            assertTrue(seenInstances.add(decState))
            assertTrue(seenProgress.add(decState.progress))
        }

    withComposeNativeHost(400, 120, content = {
        val density = LocalDensity.current
        val cardW = with(density) { 160.toDp() }
        LazyParchmentShelf(state = state, modifier = Modifier.fillMaxSize(), overscrollEffect = null) {
            items(6, key = { it.toLong() + 1L }) { idx ->
                val decMod = if (idx == 0) Modifier.parchmentSlotDecoration(state, 0, 1L, decoration) else Modifier
                Box(Modifier.size(cardW, 100.dp).then(decMod))
            }
        }
    }) { host ->
        host.drawFrame()
        val before = seenInstances.size
        assertTrue(before > 0)
        assertTrue(state.dispatchRawDelta(60f) > 0f)
        host.stepFrames(2)
        host.drawFrame()
        assertTrue(seenInstances.size > before)
        val first = seenInstances.first()
        for (i in 1 until seenInstances.size) {
            assertSame("SlotDecorationNode must reuse the exact same draw scope", first, seenInstances[i])
        }
        assertTrue(abs(seenProgress.first() - seenProgress.last()) > 0.05f)
    }
}

private fun verifyHapticSoundFallbackAndSilentTvShortCircuit() {
    val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val vibManager = activity.getSystemService(VibratorManager::class.java)
        if (vibManager != null) {
            shadowOf(vibManager.defaultVibrator).setHasVibrator(false)
        }
    }
    val playedSounds = ArrayList<Int>()
    val view =
        object : View(activity) {
            override fun performHapticFeedback(feedbackConstant: Int): Boolean = false

            override fun playSoundEffect(soundConstant: Int) {
                assertTrue(playedSounds.add(soundConstant))
            }
        }.apply {
            isHapticFeedbackEnabled = true
            isSoundEffectsEnabled = true
        }

    val fallbackConfig = ParchmentHapticDetentConfig(minIntervalMillis = 0L, soundFallbackEnabled = true)
    val fallbackController = ParchmentHapticDetentController(fallbackConfig)
    assertFalse(fallbackController.resolveHasVibrator(activity))
    assertTrue(fallbackController.hasActiveOutput(activity))
    assertTrue(fallbackController.trigger(view, ParchmentHapticDetentType.SNAP_TICK, velocityPxPerSec = 0f))
    assertEquals(listOf(SoundEffectConstants.NAVIGATION_DOWN), playedSounds)
    assertTrue(fallbackController.trigger(view, ParchmentHapticDetentType.REJECT, velocityPxPerSec = 0f))
    assertEquals(SoundEffectConstants.NAVIGATION_UP, playedSounds.last())
    assertTrue(fallbackController.trigger(view, ParchmentHapticDetentType.CONFIRM, velocityPxPerSec = 0f))
    assertEquals(SoundEffectConstants.CLICK, playedSounds.last())

    val silentConfig = ParchmentHapticDetentConfig(soundFallbackEnabled = false)
    val silentController = ParchmentHapticDetentController(silentConfig)
    assertFalse(silentController.hasActiveOutput(activity))
    val node = ParchmentHapticDetentsNode(ParchmentState(), silentConfig)
    assertFalse(node.isObserving)
}

private fun verifyItemGesturesKeyboardRtlAndDragMode() {
    val state = ParchmentState()
    val moves = ArrayList<Pair<Int, Int>>()
    val startSwipes = ArrayList<Pair<Int, Long>>()
    val endSwipes = ArrayList<Pair<Int, Long>>()
    val req1 = FocusRequester()

    withComposeNativeHost(360, 400, content = {
        val density = LocalDensity.current
        val rowH = with(density) { 80.toDp() }
        val gestureState = rememberParchmentItemGestureState(state)
        val cfg = ParchmentItemGestureConfig(dragEnabled = true, swipeStartEnabled = true, swipeEndEnabled = true)
        val cbs =
            ParchmentItemGestureCallbacks(
                onMove = { from, to -> assertTrue(moves.add(from to to)) },
                onSwipeStart = { idx, key -> assertTrue(startSwipes.add(idx to key)) },
                onSwipeEnd = { idx, key -> assertTrue(endSwipes.add(idx to key)) },
            )
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            LazyParchmentList(state = state, modifier = Modifier.fillMaxSize()) {
                items(5, key = { it.toLong() + 1L }) { idx ->
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(rowH)
                            .then(if (idx == 1) Modifier.focusRequester(req1) else Modifier)
                            .parchmentItemGestures(idx.toLong() + 1L, idx, gestureState, cfg, cbs)
                            .focusable(),
                    )
                }
            }
        }
    }) { host ->
        assertTrue(req1.requestFocus())
        host.stepFrames(2)

        assertTrue(host.dispatchKey(KeyEvent.KEYCODE_DPAD_DOWN, metaState = KeyEvent.META_ALT_ON))
        assertEquals(1 to 2, moves.last())
        assertTrue(host.dispatchKey(KeyEvent.KEYCODE_DPAD_RIGHT, metaState = KeyEvent.META_ALT_ON))
        assertEquals(1 to 2L, startSwipes.last())
        assertTrue(host.dispatchKey(KeyEvent.KEYCODE_DPAD_LEFT, metaState = KeyEvent.META_ALT_ON))
        assertEquals(1 to 2L, endSwipes.last())

        assertTrue(host.dispatchKey(KeyEvent.KEYCODE_BUTTON_Y))
        assertTrue(host.dispatchKey(KeyEvent.KEYCODE_DPAD_UP))
        assertEquals(1 to 0, moves.last())
        assertTrue(host.dispatchKey(KeyEvent.KEYCODE_ENTER))
        assertTrue(host.dispatchKey(KeyEvent.KEYCODE_FORWARD_DEL))
        assertEquals(2, startSwipes.size)
    }
}

private fun verifyDragRangeSelectKeyboardAndShiftExtend() {
    val state = ParchmentState()
    val selection = ParchmentSelectionState()
    val keys = List(6) { it.toLong() + 1L }
    val req0 = FocusRequester()

    withComposeNativeHost(360, 480, content = {
        val density = LocalDensity.current
        val rowH = with(density) { 80.toDp() }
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
                        .then(if (idx == 0) Modifier.focusRequester(req0) else Modifier)
                        .focusable(),
                )
            }
        }
    }) { host ->
        assertTrue(req0.requestFocus())
        host.stepFrames(2)

        assertTrue(host.dispatchKey(KeyEvent.KEYCODE_SPACE))
        assertEquals(listOf(1L), selection.selectedKeys)
        assertTrue(host.dispatchKey(KeyEvent.KEYCODE_DPAD_DOWN, metaState = KeyEvent.META_SHIFT_ON))
        assertEquals(setOf(1L, 2L), selection.selectedKeys.toSet())
        assertTrue(host.dispatchKey(KeyEvent.KEYCODE_DPAD_DOWN, metaState = KeyEvent.META_SHIFT_ON))
        assertEquals(setOf(1L, 2L, 3L), selection.selectedKeys.toSet())
        assertTrue(host.dispatchKey(KeyEvent.KEYCODE_DPAD_UP, metaState = KeyEvent.META_SHIFT_ON))
        assertEquals(setOf(1L, 2L), selection.selectedKeys.toSet())
        val handledBare = host.dispatchKey(KeyEvent.KEYCODE_DPAD_DOWN)
        assertTrue("Bare DPAD_DOWN must pass through to focus traversal", handledBare)
        assertEquals(setOf(1L, 2L), selection.selectedKeys.toSet())
    }
}

private fun verifySectionScrubberAndFocusToAlign() {
    val state = ParchmentState()
    val scrubberReq = FocusRequester()
    val alignReq = FocusRequester()
    val selectedLabels = ArrayList<String>()
    var scrubberFocused = false

    withComposeNativeHost(400, 400, content = {
        TvScrubberAlignHarness(
            state = state,
            scrubberReq = scrubberReq,
            alignReq = alignReq,
            onScrubberFocused = { scrubberFocused = it },
            onSectionSelected = { assertTrue(selectedLabels.add(it)) },
        )
    }) { host ->
        assertTrue(alignReq.requestFocus())
        host.stepFrames(25)
        val centeredItem = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == 3 }
        assertNotNull(centeredItem)
        val centerY = checkNotNull(centeredItem).offset.y + centeredItem.size.height / 2
        assertTrue("Expected item 3 centered near 200px, got $centerY", abs(centerY - 200) <= 24)

        assertTrue(scrubberReq.requestFocus())
        host.stepFrames(2)
        assertTrue(scrubberFocused)
        assertFalse(host.dispatchKey(KeyEvent.KEYCODE_MOVE_HOME))
        assertTrue(selectedLabels.isEmpty())
        assertTrue(host.dispatchKey(KeyEvent.KEYCODE_MOVE_END))
        assertEquals("C", selectedLabels.last())
        assertTrue(host.dispatchKey(KeyEvent.KEYCODE_MOVE_HOME))
        assertEquals("A", selectedLabels.last())
        assertEquals(
            -1,
            resolveScrubberKeyTarget(Key.DirectionUp, KeyEventType.KeyDown, activeIndex = 0, sectionCount = 3, false),
        )
        assertTrue(host.dispatchKey(KeyEvent.KEYCODE_DPAD_DOWN))
        assertEquals("B", selectedLabels.last())
        assertTrue(host.dispatchKey(KeyEvent.KEYCODE_PAGE_DOWN))
        assertEquals("C", selectedLabels.last())
        assertEquals(
            -1,
            resolveScrubberKeyTarget(Key.DirectionDown, KeyEventType.KeyDown, activeIndex = 2, sectionCount = 3, false),
        )
        val labelsBeforeEdge = selectedLabels.size
        val escapedDown = host.dispatchKey(KeyEvent.KEYCODE_DPAD_DOWN)
        assertTrue(
            "Edge DPAD_DOWN must escape scrubber (either unhandled or focus leaves scrubber)",
            !escapedDown || !scrubberFocused,
        )
        assertEquals("Edge DPAD_DOWN must not re-fire section selection", labelsBeforeEdge, selectedLabels.size)
        assertEquals("C", selectedLabels.last())
    }
}

@Composable
private fun TvScrubberAlignHarness(
    state: ParchmentState,
    scrubberReq: FocusRequester,
    alignReq: FocusRequester,
    onScrubberFocused: (Boolean) -> Unit,
    onSectionSelected: (String) -> Unit,
) {
    val sections =
        ParchmentSectionList.of(
            ParchmentSection(1L, "A", 0),
            ParchmentSection(2L, "B", 4),
            ParchmentSection(3L, "C", 8),
        )
    val density = LocalDensity.current
    val rowH = with(density) { 100.toDp() }
    Box(Modifier.fillMaxSize()) {
        LazyParchmentList(state = state, modifier = Modifier.fillMaxSize()) {
            items(12, key = { it.toLong() + 1L }) { idx ->
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(rowH)
                        .then(if (idx == 3) Modifier.focusRequester(alignReq) else Modifier)
                        .parchmentFocusToAlign(state, idx, SnapAlignment.CENTER)
                        .focusable(),
                )
            }
        }
        ParchmentSectionScrubber(
            state = state,
            sections = sections,
            modifier = Modifier.onFocusChanged { onScrubberFocused(it.isFocused) }.focusRequester(scrubberReq),
            onSectionSelected = { onSectionSelected(it.label) },
        )
    }
}

private const val NO_FOCUSED_KEY: Long = -1L

private fun verifyMorphContainerFocusRestoreAcrossModes() {
    val state = ParchmentState()
    var mode by mutableStateOf(ParchmentMorphMode.LIST)
    val outsideReq = FocusRequester()
    val focusedKeys = ArrayList<Long>()
    val liveFocusedKey = AtomicLong(NO_FOCUSED_KEY)
    val targetReq = FocusRequester()

    withComposeNativeHost(400, 400, content = {
        MorphTestHarness(mode, state, outsideReq, targetReq) { key, focused ->
            if (focused) {
                assertTrue(focusedKeys.add(key))
                liveFocusedKey.set(key)
            } else {
                liveFocusedKey.compareAndSet(key, NO_FOCUSED_KEY)
            }
        }
    }) { host ->
        assertTrue(outsideReq.requestFocus())
        host.stepFrames(2)
        val beforeUnfocused = focusedKeys.size
        mode = ParchmentMorphMode.GRID
        host.stepFrames(5)
        assertEquals("Unfocused morph must not steal focus", beforeUnfocused, focusedKeys.size)
        assertEquals(
            "Unfocused morph must leave live focus outside morph container",
            NO_FOCUSED_KEY,
            liveFocusedKey.get(),
        )

        val visibleGrid = state.layoutInfo.visibleItemsInfo.map { it.index to it.key }
        assertTrue("GRID visible=$visibleGrid mode=$mode targetReq failed", targetReq.requestFocus())
        host.stepFrames(2)
        assertEquals(3L, focusedKeys.lastOrNull())
        assertEquals(3L, liveFocusedKey.get())

        focusedKeys.clear()
        mode = ParchmentMorphMode.CAROUSEL
        host.stepFrames(6)
        assertTrue("CAROUSEL morph must lay out visible items", state.layoutInfo.visibleItemsInfo.isNotEmpty())
        assertEquals(Orientation.Horizontal, state.layoutInfo.orientation)
        assertEquals("GRID -> CAROUSEL must restore focus to the same key", 3L, liveFocusedKey.get())

        focusedKeys.clear()
        mode = ParchmentMorphMode.LIST
        host.stepFrames(6)
        assertTrue(
            "LIST morph must lay out visible items with key 3L",
            state.layoutInfo.visibleItemsInfo.isNotEmpty() &&
                state.layoutInfo.visibleItemsInfo.any { it.key == 3L },
        )
        assertEquals(Orientation.Vertical, state.layoutInfo.orientation)
        assertEquals("CAROUSEL -> LIST must restore focus to the same key", 3L, liveFocusedKey.get())
    }
}

@Composable
private fun MorphTestHarness(
    mode: ParchmentMorphMode,
    state: ParchmentState,
    outsideReq: FocusRequester,
    targetReq: FocusRequester,
    onFocusChanged: (Long, Boolean) -> Unit,
) {
    val density = LocalDensity.current
    val tileH = with(density) { 90.toDp() }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.size(32.dp).focusRequester(outsideReq).focusable())
        ParchmentMorphContainer(
            mode = mode,
            state = state,
            modifier = Modifier.fillMaxWidth().weight(1f),
        ) { active ->
            when (active) {
                ParchmentMorphMode.LIST ->
                    LazyParchmentList(state = state, modifier = Modifier.fillMaxSize()) {
                        items(8, key = { it.toLong() + 1L }) { idx ->
                            MorphFocusableCell(idx, tileH, targetReq, onFocusChanged)
                        }
                    }
                ParchmentMorphMode.GRID ->
                    LazyParchmentGrid(
                        columns = ParchmentGridCells.Fixed(2),
                        state = state,
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(8, key = { it.toLong() + 1L }) { idx ->
                            MorphFocusableCell(idx, tileH, targetReq, onFocusChanged)
                        }
                    }
                else ->
                    LazyParchmentCarousel(
                        state = state,
                        preferredCardWidth = 180.dp,
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(8, key = { it.toLong() + 1L }) { idx ->
                            MorphFocusableCell(idx, tileH, targetReq, onFocusChanged)
                        }
                    }
            }
        }
    }
}

@Composable
private fun MorphFocusableCell(
    idx: Int,
    height: Dp,
    targetReq: FocusRequester,
    onFocusChanged: (Long, Boolean) -> Unit,
) {
    val key = idx.toLong() + 1L
    Box(
        Modifier
            .fillMaxWidth()
            .height(height)
            .then(if (idx == 2) Modifier.focusRequester(targetReq) else Modifier)
            .onFocusChanged { onFocusChanged(key, it.isFocused) }
            .focusable(),
    )
}

internal fun createSingleItemSpatialState(): ParchmentState {
    val state = ParchmentState()
    val info =
        ParchmentLayoutInfo(
            visibleItemsInfo = listOf(ParchmentItemInfo(0, 1L, IntOffset(100, 0), IntSize(200, 100))),
            viewportStartOffset = 0L,
            viewportEndOffset = 400L,
            totalItemsCount = 1,
            viewportSize = IntSize(400, 100),
            orientation = Orientation.Horizontal,
        )
    state.applyMeasureResult(info, firstIndex = 0, firstOffset = 0, nextAnchor = null)
    return state
}

private class TvFocusState(
    override val isFocused: Boolean,
    override val hasFocus: Boolean = isFocused,
    override val isCaptured: Boolean = false,
) : FocusState

private class TvFocusProperties : FocusProperties {
    override var canFocus: Boolean = true
}
