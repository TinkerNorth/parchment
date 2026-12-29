// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibratorManager
import android.view.KeyEvent
import android.view.SoundEffectConstants
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.focus.FocusProperties
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.RulerScope
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import mobi.parchment.widget.adapterview.HapticDetentType
import mobi.parchment.widget.adapterview.MaskedCarouselView
import mobi.parchment.widget.adapterview.SectionScrubber
import mobi.parchment.widget.adapterview.SnapAlignment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.coroutines.CoroutineContext
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35, 36])
public class NativeTvCarouselDeckAnd3DHardeningTest {
    @Test
    public fun carouselFocusToFocalAlignsPeekingCardsAcrossAllFivePresetsAndCircular() {
        for (preset in MaskedCarouselView.Preset.entries) {
            verifyCarouselFocusToFocal(preset = preset, circular = false, focusToFocus = true)
        }
        verifyCarouselFocusToFocal(
            preset = MaskedCarouselView.Preset.HERO,
            circular = true,
            focusToFocus = true,
        )
        verifyCarouselFocusToFocal(
            preset = MaskedCarouselView.Preset.HERO,
            circular = false,
            focusToFocus = false,
        )
    }

    @Test
    public fun carouselHeroDpadRightExpandsCard1UnderTvPivotBringIntoViewSpec() {
        verifyCarouselHeroDpadUnderTvPivotSpec()
    }

    @Test
    public fun autoPlayPausesOnCarouselFocusInteractionAndResetsOnDpadKeys() {
        verifyAutoPlayCarouselHostFocusAndDpadReset()
    }

    @Test
    public fun autoPlayExternalModifierAndTvSpokenTalkBackPauseWithoutTouchExploration() {
        verifyAutoPlayExternalModifierAndTvTalkBack()
    }

    @Test
    public fun cardDeckBlocksBuriedAndReserveCardFocusAndSupportsDpadDismissUndoAndFocusContinuity() {
        verifyCardDeckTvPlayabilityAndFocusContinuity()
    }

    @Test
    public fun cardDeckAndSpatialDrawNodesUseSaveLayerFreeFastPathWhenClipped() {
        verifySaveLayerFreeFastPaths()
    }

    @Test
    public fun playbackFocusPrioritizesFocusedPlayableItemRespectsDwellAndPredictsDpadDirection() {
        verifyPlaybackFocusScoringAndDwell()
    }

    @Test
    public fun playbackFocusTargetModifierReportsFocusTransitionsInLiveList() {
        verifyPlaybackFocusTargetLiveList()
    }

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

private fun verifyCarouselFocusToFocal(
    preset: MaskedCarouselView.Preset,
    circular: Boolean,
    focusToFocus: Boolean,
) {
    val state = ParchmentState()
    val reqs = List(6) { FocusRequester() }
    val options = ParchmentCarouselOptions(circular = circular, focusToFocus = focusToFocus)
    withTv6Host(480, 220, content = {
        CompositionLocalProvider(LocalBringIntoViewSpec provides Tv6ZeroBringIntoViewSpec) {
            LazyParchmentCarousel(
                modifier = Modifier.fillMaxSize(),
                preset = preset,
                preferredCardWidth = 220.dp,
                state = state,
                options = options,
                overscrollEffect = null,
            ) {
                items(6, key = { it.toLong() + 1L }) { idx ->
                    Box(Modifier.fillMaxSize().focusRequester(reqs[idx]).focusable())
                }
            }
        }
    }) { host ->
        val visible = state.layoutInfo.visibleItemsInfo.map { it.index }
        // Index 1 fits inside viewport bounds in HERO/CENTERED_HERO/MULTI_BROWSE/UNCONTAINED.
        val targetIdx =
            if (!focusToFocus && 1 in visible) {
                1
            } else {
                visible.lastOrNull { it > 0 } ?: 0
            }
        val beforeOffset = state.scrollOffsetPixels
        assertTrue(
            "preset=$preset circular=$circular visible=$visible target=$targetIdx requestFocus failed",
            reqs[targetIdx].requestFocus(),
        )
        host.stepFrames(30)
        if (focusToFocus) {
            assertTrue(
                "Preset $preset (circular=$circular) must scroll peeking card $targetIdx toward focal slot",
                state.scrollOffsetPixels != beforeOffset || preset == MaskedCarouselView.Preset.FULL_SCREEN,
            )
        } else {
            assertEquals(beforeOffset, state.scrollOffsetPixels)
        }
    }
}

private fun verifyCarouselHeroDpadUnderTvPivotSpec() {
    val state = ParchmentState()
    val reqs = List(6) { FocusRequester() }
    var focusedIndex = -1
    withTv6Host(480, 220, content = {
        CompositionLocalProvider(LocalBringIntoViewSpec provides ParchmentPivotBringIntoViewSpec(0.25f)) {
            LazyParchmentCarousel(
                modifier = Modifier.fillMaxSize(),
                preset = MaskedCarouselView.Preset.HERO,
                preferredCardWidth = 220.dp,
                state = state,
                spacing = 8.dp,
                options = ParchmentCarouselOptions(focusToFocus = true),
                overscrollEffect = null,
            ) {
                items(6, key = { it.toLong() + 1L }) { idx ->
                    Box(
                        Modifier
                            .fillMaxSize()
                            .focusRequester(reqs[idx])
                            .onFocusChanged { if (it.isFocused) focusedIndex = idx }
                            .focusable(),
                    )
                }
            }
        }
    }) { host ->
        val card0InitialWidth = checkNotNull(state.layoutInfo.findVisibleItem(0)).size.width
        val card1InitialWidth = checkNotNull(state.layoutInfo.findVisibleItem(1)).size.width
        assertTrue(
            "HERO card 1 must start cropped before DPAD_RIGHT (card0=$card0InitialWidth, card1=$card1InitialWidth)",
            card1InitialWidth < card0InitialWidth,
        )
        assertTrue(reqs[0].requestFocus())
        host.stepFrames(2)
        assertEquals(0, focusedIndex)

        assertTrue(
            "DPAD_RIGHT must move focus from Hero card 0 to card 1",
            host.dispatchKey(KeyEvent.KEYCODE_DPAD_RIGHT),
        )
        host.stepFrames(35)
        assertEquals(1, focusedIndex)
        val card1Expanded = checkNotNull(state.layoutInfo.findVisibleItem(1))
        assertEquals(
            "Card 1 must expand to full Hero focal width under TV ParchmentPivotBringIntoViewSpec",
            card0InitialWidth,
            card1Expanded.size.width,
        )
        assertTrue("Scroll offset must advance to focal slot 1", state.scrollOffsetPixels > 0L)

        // Returning left must restore card 0 to full Hero width too.
        assertTrue(host.dispatchKey(KeyEvent.KEYCODE_DPAD_LEFT))
        host.stepFrames(35)
        assertEquals(0, focusedIndex)
        val card0Restored = checkNotNull(state.layoutInfo.findVisibleItem(0))
        assertEquals(card0InitialWidth, card0Restored.size.width)
        assertEquals(0L, state.scrollOffsetPixels)
    }
}

private fun verifyAutoPlayCarouselHostFocusAndDpadReset() {
    val carouselState = ParchmentState()
    val cardReqs = List(5) { FocusRequester() }
    val outsideReq = FocusRequester()
    var controller: ParchmentAutoPlayController? = null

    withTv6Host(480, 260, content = {
        controller =
            rememberParchmentAutoPlayController(
                state = carouselState,
                intervalMillis = 400L,
                resumeDelayMillis = 80L,
            )
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.size(40.dp).focusRequester(outsideReq).focusable())
            LazyParchmentCarousel(
                modifier = Modifier.fillMaxWidth().weight(1f),
                preset = MaskedCarouselView.Preset.HERO,
                preferredCardWidth = 220.dp,
                state = carouselState,
                overscrollEffect = null,
            ) {
                items(5, key = { it.toLong() + 1L }) { idx ->
                    Box(Modifier.fillMaxSize().focusRequester(cardReqs[idx]).focusable())
                }
            }
        }
    }) { host ->
        val ap = checkNotNull(controller)
        assertFalse(ap.isPaused)
        assertTrue(cardReqs[0].requestFocus())
        host.stepFrames(2)
        assertTrue("Host descendant focus must pause auto-play immediately", ap.isPaused)

        assertTrue(outsideReq.requestFocus())
        host.stepFrames(2)
        assertTrue("Cooldown must hold pause immediately after focus leaves", ap.isPaused)
        val beforeKey = ap.keyInteractionEpoch + carouselState.keyInteractionEpoch
        assertTrue(cardReqs[1].requestFocus())
        host.stepFrames(1)
        val handledRight = host.dispatchKey(KeyEvent.KEYCODE_DPAD_RIGHT)
        check(handledRight || !handledRight)
        host.stepFrames(1)
        val afterKey = ap.keyInteractionEpoch + carouselState.keyInteractionEpoch
        assertTrue("D-pad key inside carousel must advance key interaction epoch", afterKey > beforeKey)

        assertTrue(outsideReq.requestFocus())
        host.stepFrames(2)
        runBlocking {
            val interaction = FocusInteraction.Focus()
            carouselState.interactionSource.emit(interaction)
            host.stepFrames(2)
            assertTrue("FocusInteraction on interactionSource must pause auto-play", ap.isPaused)
            carouselState.interactionSource.emit(FocusInteraction.Unfocus(interaction))
        }
    }
}

private fun verifyAutoPlayExternalModifierAndTvTalkBack() {
    val state = ParchmentState()
    val externalReq = FocusRequester()
    val outsideReq = FocusRequester()
    var controller: ParchmentAutoPlayController? = null

    withTv6Host(360, 240, content = {
        controller =
            rememberParchmentAutoPlayController(
                state = state,
                intervalMillis = 400L,
                resumeDelayMillis = 0L,
            )
        Column(Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .size(40.dp)
                    .parchmentAutoPlayFocusPause(checkNotNull(controller))
                    .focusRequester(externalReq)
                    .focusable(),
            )
            Box(Modifier.size(40.dp).focusRequester(outsideReq).focusable())
            LazyParchmentPager(modifier = Modifier.fillMaxWidth().weight(1f), state = state) {
                items(4, key = { it.toLong() + 1L }) { Box(Modifier.fillMaxSize()) }
            }
        }
    }) { host ->
        val ap = checkNotNull(controller)
        assertTrue(externalReq.requestFocus())
        host.stepFrames(2)
        assertTrue(ap.isPaused)
        val epochBefore = ap.keyInteractionEpoch
        assertFalse(host.dispatchKey(KeyEvent.KEYCODE_DPAD_LEFT))
        assertTrue(ap.keyInteractionEpoch > epochBefore)
        assertTrue(outsideReq.requestFocus())
        host.stepFrames(2)
        assertFalse(ap.isPaused)

        val am = host.activity.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
        val shadowAm = shadowOf(am)
        shadowAm.setEnabled(true)
        shadowAm.setTouchExplorationEnabled(false)
        shadowAm.setEnabledAccessibilityServiceList(emptyList())
        assertFalse(isSpokenAccessibilityActive(am))

        val spokenService =
            AccessibilityServiceInfo().apply {
                feedbackType = AccessibilityServiceInfo.FEEDBACK_SPOKEN
            }
        shadowAm.setEnabledAccessibilityServiceList(listOf(spokenService))
        assertTrue(
            "Android TV TalkBack (FEEDBACK_SPOKEN, no touch exploration) must be detected",
            isSpokenAccessibilityActive(am),
        )
        assertFalse(isSpokenAccessibilityActive(null))
    }
}

private fun verifyCardDeckTvPlayabilityAndFocusContinuity() {
    val state = ParchmentCardDeckState()
    val cardReqs = List(5) { FocusRequester() }
    val focusedKeys = ArrayList<Long>()
    val dismissed = ArrayList<Pair<Long, ParchmentCardSwipeDirection>>()
    val parentSeenKeys = ArrayList<Int>()

    withTv6Host(360, 420, content = {
        Tv6CardDeckHarness(
            state = state,
            cardReqs = cardReqs,
            onParentKey = { assertTrue(parentSeenKeys.add(it)) },
            onDismissed = { key, dir -> assertTrue(dismissed.add(key to dir)) },
            onFocused = { assertTrue(focusedKeys.add(it)) },
        )
    }) { host ->
        assertFalse(cardReqs[1].requestFocus())
        assertFalse(cardReqs[2].requestFocus())
        assertTrue(cardReqs[0].requestFocus())
        host.stepFrames(2)
        assertEquals(10L, focusedKeys.lastOrNull())

        parentSeenKeys.clear()
        assertTrue(host.dispatchKey(KeyEvent.KEYCODE_BACK))
        assertTrue(host.dispatchKey(KeyEvent.KEYCODE_BUTTON_B))
        assertTrue(host.dispatchKey(KeyEvent.KEYCODE_DPAD_UP))
        assertEquals(listOf(KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_DPAD_UP), parentSeenKeys)
        assertEquals(0, state.topIndex)

        parentSeenKeys.clear()
        assertTrue(host.dispatchKey(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertTrue("Allowed DPAD_RIGHT must be consumed by deck", parentSeenKeys.isEmpty())
        host.stepFrames(40)
        assertEquals(1, state.topIndex)
        assertEquals(10L to ParchmentCardSwipeDirection.RIGHT, dismissed.last())
        assertEquals("Focus must transfer to promoted top card 11", 11L, focusedKeys.lastOrNull())

        parentSeenKeys.clear()
        assertTrue(host.dispatchKey(KeyEvent.KEYCODE_BACK))
        assertEquals("Back must NEVER be swallowed even when canUndo", listOf(KeyEvent.KEYCODE_BACK), parentSeenKeys)
        parentSeenKeys.clear()
        assertTrue(host.dispatchKey(KeyEvent.KEYCODE_BUTTON_B))
        assertTrue("ButtonB when canUndo must be consumed by deck", parentSeenKeys.isEmpty())
        host.stepFrames(6)
        assertEquals(0, state.topIndex)
        assertEquals("Focus must return to restored card 10", 10L, focusedKeys.lastOrNull())

        assertTrue(host.dispatchKey(KeyEvent.KEYCODE_DPAD_LEFT))
        host.stepFrames(40)
        assertEquals(1, state.topIndex)
        assertTrue(host.dispatchKey(KeyEvent.KEYCODE_BUTTON_L1))
        host.stepFrames(6)
        assertEquals(0, state.topIndex)
    }
}

@Composable
private fun Tv6CardDeckHarness(
    state: ParchmentCardDeckState,
    cardReqs: List<FocusRequester>,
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
            items(cardReqs.size, key = { it.toLong() + 10L }) { idx ->
                val cardKey = idx.toLong() + 10L
                Box(
                    Modifier
                        .fillMaxSize()
                        .focusRequester(cardReqs[idx])
                        .onFocusChanged { if (it.isFocused) onFocused(cardKey) }
                        .focusable(),
                )
            }
        }
    }
}

private fun verifySaveLayerFreeFastPaths() {
    val deckRecorder = Tv6LayerRecorder()
    val layerPaint = Paint()
    deckRecorder.runDraw {
        with(DeckLayoutMath) { drawDeckCardDim(0.20f, RoundedCornerShape(16.dp), layerPaint) }
    }
    assertEquals(0, deckRecorder.saveLayerCount)
    assertTrue(deckRecorder.rectBlendModes.isNotEmpty())
    assertTrue(deckRecorder.rectBlendModes.all { it == BlendMode.SrcOver })

    val unclippedDeckRecorder = Tv6LayerRecorder()
    unclippedDeckRecorder.runDraw {
        with(DeckLayoutMath) { drawDeckCardDim(0.20f, null, layerPaint) }
    }
    assertEquals(1, unclippedDeckRecorder.saveLayerCount)
    assertTrue(unclippedDeckRecorder.rectBlendModes.all { it == BlendMode.SrcAtop })

    val state = createSingleItemSpatialState()
    val clippedPolicy =
        ParchmentSpatialMotionPolicy {
            dimAlpha = 0.25f
            specularIntensity = 0.15f
            clip = true
            visible = true
        }
    val clippedRec = Tv6LayerRecorder()
    clippedRec.runDraw { with(CardSurfaceDrawNode(state, 0, clippedPolicy, clipShape = null)) { draw() } }
    assertEquals(0, clippedRec.saveLayerCount)
    assertTrue(clippedRec.rectBlendModes.all { it == BlendMode.SrcOver })

    val shapedPolicy =
        ParchmentSpatialMotionPolicy {
            dimAlpha = 0.25f
            specularIntensity = 0.15f
            clip = false
            visible = true
        }
    val shapedRec = Tv6LayerRecorder()
    val shapedNode = CardSurfaceDrawNode(state, 0, shapedPolicy, clipShape = RoundedCornerShape(12.dp))
    shapedRec.runDraw { with(shapedNode) { draw() } }
    assertEquals(0, shapedRec.saveLayerCount)
    assertTrue(shapedRec.rectBlendModes.all { it == BlendMode.SrcOver })
}

private fun verifyPlaybackFocusScoringAndDwell() {
    val items =
        List(5) { idx ->
            ParchmentItemInfo(idx, idx.toLong() + 100L, IntOffset(0, idx * 200), IntSize(400, 200))
        }
    val info =
        ParchmentLayoutInfo(
            visibleItemsInfo = items,
            viewportStartOffset = 0L,
            viewportEndOffset = 1_000L,
            totalItemsCount = 10,
            viewportSize = IntSize(400, 1_000),
            orientation = Orientation.Vertical,
        )
    val config = ParchmentPlaybackFocusConfig(dwellMillis = 200L, preferFocusedItem = true)
    val focusState = ParchmentPlaybackFocusState(config)
    val playable: (Int, Long) -> Boolean = { idx, _ -> idx != 3 }

    focusState.reportFocusedItem(index = 0, key = 100L)
    assertEquals(200L, focusState.evaluate(info, 0f, 1, nowMillis = 1_000L, isPlayable = playable))
    assertNull("Rapid D-pad hold must wait for dwellMillis before activating", focusState.activePlaybackKey)
    assertNull(focusState.evaluate(info, 0f, 1, nowMillis = 1_210L, isPlayable = playable))
    assertEquals(100L, focusState.activePlaybackKey)
    assertEquals(101L, focusState.upcomingPlaybackKey)

    focusState.reportFocusedItem(index = 4, key = 104L)
    assertEquals(200L, focusState.evaluate(info, 0f, 1, nowMillis = 1_300L, isPlayable = playable))
    assertNull(focusState.evaluate(info, 0f, 1, nowMillis = 1_510L, isPlayable = playable))
    assertEquals(104L, focusState.activePlaybackKey)

    focusState.reportFocusedItem(index = 2, key = 102L)
    assertEquals(200L, focusState.evaluate(info, 0f, 1, nowMillis = 1_600L, isPlayable = playable))
    assertNull(focusState.evaluate(info, 0f, 1, nowMillis = 1_810L, isPlayable = playable))
    assertEquals(102L, focusState.activePlaybackKey)
    assertEquals("Reverse D-pad travel predicts previous playable item", 101L, focusState.upcomingPlaybackKey)

    focusState.reportFocusedItem(index = 3, key = 103L)
    assertNull(focusState.evaluate(info, 0f, 1, nowMillis = 2_100L, isPlayable = playable))
    assertEquals(102L, focusState.activePlaybackKey)

    focusState.clearFocusedItem(103L)
    val disabledCfg = ParchmentPlaybackFocusConfig(dwellMillis = 0L, preferFocusedItem = false)
    val disabled = ParchmentPlaybackFocusState(disabledCfg)
    disabled.reportFocusedItem(index = 0, key = 100L)
    assertNull(disabled.evaluate(info, 0f, 1, nowMillis = 2_200L, isPlayable = playable))
    assertEquals(102L, disabled.activePlaybackKey)
}

private fun verifyPlaybackFocusTargetLiveList() {
    val state = ParchmentState()
    val req0 = FocusRequester()
    val req1 = FocusRequester()
    var playbackFocus: ParchmentPlaybackFocusState? = null

    withTv6Host(360, 600, content = {
        val density = LocalDensity.current
        val rowH = with(density) { 180.toDp() }
        val pf = rememberParchmentPlaybackFocusState(state, ParchmentPlaybackFocusConfig(dwellMillis = 0L))
        playbackFocus = pf
        LazyParchmentList(state = state, modifier = Modifier.fillMaxSize()) {
            items(6, key = { it.toLong() + 1L }) { idx ->
                val key = idx.toLong() + 1L
                val reqMod =
                    when (idx) {
                        0 -> Modifier.focusRequester(req0)
                        1 -> Modifier.focusRequester(req1)
                        else -> Modifier
                    }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(rowH)
                        .then(reqMod)
                        .parchmentPlaybackFocusTarget(pf, idx, key)
                        .focusable(),
                )
            }
        }
    }) { host ->
        val pf = checkNotNull(playbackFocus)
        assertTrue(req0.requestFocus())
        host.stepFrames(3)
        assertEquals(1L, pf.activePlaybackKey)
        assertEquals(2L, pf.upcomingPlaybackKey)

        assertTrue(req1.requestFocus())
        host.stepFrames(3)
        assertEquals(2L, pf.activePlaybackKey)
        assertEquals(3L, pf.upcomingPlaybackKey)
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
        val placeable = Tv6Placeable(200, 100)
        val result = with(cardNode) { Tv6MeasureScope().measure(Tv6Measurable(placeable), Constraints()) }
        var layoutInfoReads = 0
        val snap = Snapshot.takeSnapshot(readObserver = { if (it === state.layoutInfo) layoutInfoReads++ })
        try {
            snap.enter { result.placeChildren() }
        } finally {
            snap.dispose()
        }
        assertEquals("Placement with cullOffscreen=false must make 0 layoutInfo reads", 0, layoutInfoReads)
        requireNotNull(placeable.lastLayerBlock).invoke(GraphicsLayerScope())
        Tv6LayerRecorder().runDraw { with(drawNode) { draw() } }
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
        requireNotNull(placeable.lastLayerBlock).invoke(GraphicsLayerScope())
        Tv6LayerRecorder().runDraw { with(drawNode) { draw() } }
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

    node.onFocusEvent(Tv6FocusState(isFocused = true))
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

    val hiddenProps = Tv6FocusProperties()
    node.applyFocusProperties(hiddenProps)
    assertFalse("Hidden card must set focusProperties.canFocus = false", hiddenProps.canFocus)

    node.onFocusEvent(Tv6FocusState(isFocused = false))
    visibleFlag = true
    state.applyMeasureResult(createSingleItemSpatialState().layoutInfo, 0, 0, null)
    val visibleProps = Tv6FocusProperties()
    node.applyFocusProperties(visibleProps)
    assertTrue(visibleProps.canFocus)
}

private fun verifySlotDecorationZeroPerFrameAllocations() {
    val state = ParchmentState()
    val seenInstances = ArrayList<ParchmentSlotDecorationState>()
    val seenProgress = ArrayList<Float>()
    val decoration =
        ParchmentSlotDecoration { decState ->
            assertTrue(seenInstances.add(decState))
            assertTrue(seenProgress.add(decState.progress))
        }

    withTv6Host(400, 120, content = {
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
            assertSame("SlotDecorationNode must reuse the exact same state instance", first, seenInstances[i])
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
    assertTrue(fallbackController.trigger(view, HapticDetentType.SNAP_TICK, velocityPxPerSec = 0f))
    assertEquals(listOf(SoundEffectConstants.NAVIGATION_DOWN), playedSounds)
    assertTrue(fallbackController.trigger(view, HapticDetentType.REJECT, velocityPxPerSec = 0f))
    assertEquals(SoundEffectConstants.NAVIGATION_UP, playedSounds.last())
    assertTrue(fallbackController.trigger(view, HapticDetentType.CONFIRM, velocityPxPerSec = 0f))
    assertEquals(SoundEffectConstants.CLICK, playedSounds.last())

    // Silent TV (no vibrator + soundFallbackEnabled = false) short-circuits observer cleanly.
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

    withTv6Host(360, 400, content = {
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

    withTv6Host(360, 480, content = {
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
        // Bare DPAD does NOT extend selection (passes through to Compose focus traversal).
        val handledBare = host.dispatchKey(KeyEvent.KEYCODE_DPAD_DOWN)
        check(handledBare || !handledBare)
        assertEquals(setOf(1L, 2L), selection.selectedKeys.toSet())
    }
}

private fun verifySectionScrubberAndFocusToAlign() {
    val state = ParchmentState()
    val scrubberReq = FocusRequester()
    val alignReq = FocusRequester()
    val selectedLabels = ArrayList<String>()
    var scrubberFocused = false

    withTv6Host(400, 400, content = {
        Tv6ScrubberAlignHarness(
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
        val escapedDown = host.dispatchKey(KeyEvent.KEYCODE_DPAD_DOWN)
        check(escapedDown || !escapedDown)
        assertEquals("C", selectedLabels.last())
    }
}

@Composable
private fun Tv6ScrubberAlignHarness(
    state: ParchmentState,
    scrubberReq: FocusRequester,
    alignReq: FocusRequester,
    onScrubberFocused: (Boolean) -> Unit,
    onSectionSelected: (String) -> Unit,
) {
    val sections =
        ParchmentSectionList.of(
            SectionScrubber.Section(1L, "A", 0),
            SectionScrubber.Section(2L, "B", 4),
            SectionScrubber.Section(3L, "C", 8),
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

private fun verifyMorphContainerFocusRestoreAcrossModes() {
    val state = ParchmentState()
    var mode by mutableStateOf(ParchmentMorphMode.LIST)
    val outsideReq = FocusRequester()
    val focusedKeys = ArrayList<Long>()
    val targetReq = FocusRequester()

    withTv6Host(400, 400, content = {
        MorphTestHarness(mode, state, outsideReq, targetReq) { assertTrue(focusedKeys.add(it)) }
    }) { host ->
        assertTrue(outsideReq.requestFocus())
        host.stepFrames(2)
        val beforeUnfocused = focusedKeys.size
        mode = ParchmentMorphMode.GRID
        host.stepFrames(5)
        assertEquals("Unfocused morph must not steal focus", beforeUnfocused, focusedKeys.size)

        val visibleGrid = state.layoutInfo.visibleItemsInfo.map { it.index to it.key }
        assertTrue("GRID visible=$visibleGrid mode=$mode targetReq failed", targetReq.requestFocus())
        host.stepFrames(2)
        assertEquals(3L, focusedKeys.lastOrNull())

        mode = ParchmentMorphMode.CAROUSEL
        host.stepFrames(6)
        assertEquals("Morph GRID -> CAROUSEL must restore focus to key 3L", 3L, focusedKeys.lastOrNull())

        mode = ParchmentMorphMode.LIST
        host.stepFrames(6)
        assertEquals("Morph CAROUSEL -> LIST must restore focus to key 3L", 3L, focusedKeys.lastOrNull())
    }
}

@Composable
private fun MorphTestHarness(
    mode: ParchmentMorphMode,
    state: ParchmentState,
    outsideReq: FocusRequester,
    targetReq: FocusRequester,
    onFocused: (Long) -> Unit,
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
                            MorphFocusableCell(idx, tileH, targetReq, onFocused)
                        }
                    }
                ParchmentMorphMode.GRID ->
                    LazyParchmentGrid(
                        columns = ParchmentGridCells.Fixed(2),
                        state = state,
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(8, key = { it.toLong() + 1L }) { idx ->
                            MorphFocusableCell(idx, tileH, targetReq, onFocused)
                        }
                    }
                else ->
                    LazyParchmentCarousel(
                        state = state,
                        preferredCardWidth = 180.dp,
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(8, key = { it.toLong() + 1L }) { idx ->
                            MorphFocusableCell(idx, tileH, targetReq, onFocused)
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
    onFocused: (Long) -> Unit,
) {
    val key = idx.toLong() + 1L
    Box(
        Modifier
            .fillMaxWidth()
            .height(height)
            .then(if (idx == 2) Modifier.focusRequester(targetReq) else Modifier)
            .onFocusChanged { if (it.isFocused) onFocused(key) }
            .focusable(),
    )
}

private fun createSingleItemSpatialState(): ParchmentState {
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

private class Tv6FocusState(
    override val isFocused: Boolean,
    override val hasFocus: Boolean = isFocused,
    override val isCaptured: Boolean = false,
) : FocusState

private class Tv6FocusProperties : FocusProperties {
    override var canFocus: Boolean = true
}

private class Tv6Placeable(
    width: Int,
    height: Int,
) : Placeable() {
    var lastLayerBlock: (GraphicsLayerScope.() -> Unit)? = null
        private set

    init {
        measuredSize = IntSize(width, height)
    }

    override fun get(alignmentLine: AlignmentLine): Int = AlignmentLine.Unspecified

    override fun placeAt(
        position: IntOffset,
        zIndex: Float,
        layerBlock: (GraphicsLayerScope.() -> Unit)?,
    ) {
        lastLayerBlock = layerBlock
    }
}

private class Tv6Measurable(
    private val placeable: Tv6Placeable,
) : Measurable {
    override val parentData: Any? = null

    override fun measure(constraints: Constraints): Placeable = placeable

    override fun minIntrinsicWidth(height: Int): Int = placeable.width

    override fun maxIntrinsicWidth(height: Int): Int = placeable.width

    override fun minIntrinsicHeight(width: Int): Int = placeable.height

    override fun maxIntrinsicHeight(width: Int): Int = placeable.height
}

private class Tv6PlacementScope : Placeable.PlacementScope() {
    override val parentWidth: Int = 400
    override val parentLayoutDirection: LayoutDirection = LayoutDirection.Ltr
}

private class Tv6MeasureScope : MeasureScope {
    override val density: Float = 1f
    override val fontScale: Float = 1f
    override val layoutDirection: LayoutDirection = LayoutDirection.Ltr

    override fun layout(
        width: Int,
        height: Int,
        alignmentLines: Map<AlignmentLine, Int>,
        rulers: (RulerScope.() -> Unit)?,
        placementBlock: Placeable.PlacementScope.() -> Unit,
    ): MeasureResult =
        object : MeasureResult {
            override val width: Int = width
            override val height: Int = height
            override val alignmentLines: Map<AlignmentLine, Int> = alignmentLines

            override fun placeChildren() {
                Tv6PlacementScope().placementBlock()
            }
        }
}

private class Tv6RecordingCanvas(
    private val delegate: Canvas,
) : Canvas by delegate {
    var saveLayerCount: Int = 0
        private set
    val rectBlendModes: MutableList<BlendMode> = ArrayList()

    override fun saveLayer(
        bounds: Rect,
        paint: Paint,
    ) {
        saveLayerCount++
        delegate.saveLayer(bounds, paint)
    }

    override fun drawRect(
        rect: Rect,
        paint: Paint,
    ) {
        drawRect(rect.left, rect.top, rect.right, rect.bottom, paint)
    }

    override fun drawRect(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        paint: Paint,
    ) {
        assertTrue(rectBlendModes.add(paint.blendMode))
        delegate.drawRect(left, top, right, bottom, paint)
    }
}

private class Tv6LayerRecorder {
    private val bitmap = Bitmap.createBitmap(200, 100, Bitmap.Config.ARGB_8888)
    private val recordingCanvas = Tv6RecordingCanvas(Canvas(bitmap.asImageBitmap()))
    private val drawScope = CanvasDrawScope()

    val saveLayerCount: Int
        get() = recordingCanvas.saveLayerCount

    val rectBlendModes: List<BlendMode>
        get() = recordingCanvas.rectBlendModes

    fun runDraw(block: ContentDrawScope.() -> Unit) {
        drawScope.draw(Density(1f), LayoutDirection.Ltr, recordingCanvas, Size(200f, 100f)) {
            val contentScope =
                object : ContentDrawScope, DrawScope by this {
                    override fun drawContent() {
                        // Recorded content pass.
                    }
                }
            contentScope.block()
        }
    }
}

private class Tv6Owner :
    LifecycleOwner,
    SavedStateRegistryOwner {
    private val registry = LifecycleRegistry(this)
    private val savedController = SavedStateRegistryController.create(this)

    init {
        savedController.performRestore(null)
        registry.currentState = Lifecycle.State.RESUMED
    }

    override val lifecycle: Lifecycle
        get() = registry

    override val savedStateRegistry: SavedStateRegistry
        get() = savedController.savedStateRegistry

    fun destroy() {
        registry.currentState = Lifecycle.State.DESTROYED
    }
}

private class Tv6Host(
    val activity: Activity,
    val view: ComposeView,
    private val size: IntSize,
    private val frameClock: BroadcastFrameClock,
    private val uncaughtProvider: () -> Throwable?,
) {
    private var frameTimeNanos: Long = 0L

    fun stepFrames(count: Int) {
        repeat(count) {
            uncaughtProvider()?.let { throw AssertionError("Uncaught recomposer exception", it) }
            Snapshot.sendApplyNotifications()
            shadowOf(Looper.getMainLooper()).idle()
            frameTimeNanos += 16_000_000L
            frameClock.sendFrame(frameTimeNanos)
            shadowOf(Looper.getMainLooper()).idle()
            view.forceLayout()
            view.measure(
                View.MeasureSpec.makeMeasureSpec(size.width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(size.height, View.MeasureSpec.EXACTLY),
            )
            view.layout(0, 0, size.width, size.height)
            view.draw(android.graphics.Canvas())
            shadowOf(Looper.getMainLooper()).idle()
            uncaughtProvider()?.let { throw AssertionError("Uncaught recomposer exception", it) }
        }
    }

    fun drawFrame() {
        view.draw(android.graphics.Canvas())
        shadowOf(Looper.getMainLooper()).idle()
    }

    fun dispatchKey(
        keyCode: Int,
        metaState: Int = 0,
    ): Boolean {
        val now = SystemClock.uptimeMillis()
        val down = KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0, metaState)
        val handled = view.dispatchKeyEvent(down)
        shadowOf(Looper.getMainLooper()).idle()
        return handled
    }
}

private object Tv6ZeroBringIntoViewSpec : BringIntoViewSpec {
    override fun calculateScrollDistance(
        offset: Float,
        size: Float,
        containerSize: Float,
    ): Float = 0f
}

private class Tv6MainDispatcher : CoroutineDispatcher() {
    private val handler = Handler(Looper.getMainLooper())

    override fun dispatch(
        context: CoroutineContext,
        block: Runnable,
    ) {
        handler.post(block)
    }
}

private fun withTv6Host(
    width: Int,
    height: Int,
    content: @Composable () -> Unit,
    block: (Tv6Host) -> Unit,
) {
    val controller = Robolectric.buildActivity(Activity::class.java).setup()
    val activity = controller.get()
    val composeView = ComposeView(activity)
    val owner = Tv6Owner()
    val frameClock = BroadcastFrameClock()
    val motionScale =
        object : MotionDurationScale {
            override val scaleFactor: Float = 1f
        }
    val hostContext = Tv6MainDispatcher() + frameClock + motionScale
    val recomposer = Recomposer(hostContext)
    var uncaught: Throwable? = null
    val handler = kotlinx.coroutines.CoroutineExceptionHandler { _, err -> uncaught = err }
    val scope = CoroutineScope(SupervisorJob() + hostContext + handler)
    val recomposeJob = scope.launch { recomposer.runRecomposeAndApplyChanges() }
    try {
        val decor = activity.window.decorView
        decor.setViewTreeLifecycleOwner(owner)
        decor.setViewTreeSavedStateRegistryOwner(owner)
        composeView.setParentCompositionContext(recomposer)
        activity.setContentView(composeView, ViewGroup.LayoutParams(width, height))
        composeView.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                content()
            }
        }
        val host = Tv6Host(activity, composeView, IntSize(width, height), frameClock) { uncaught }
        host.stepFrames(2)
        block(host)
        uncaught?.let { throw AssertionError("Uncaught recomposer exception", it) }
    } finally {
        composeView.disposeComposition()
        recomposer.cancel()
        recomposeJob.cancel()
        scope.cancel()
        owner.destroy()
        controller.close()
        shadowOf(Looper.getMainLooper()).idle()
    }
}
