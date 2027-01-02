// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.focus

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.view.KeyEvent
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.lazy.DeckLayoutMath
import mobi.parchment.compose.lazy.LazyParchmentCardDeck
import mobi.parchment.compose.lazy.LazyParchmentCarousel
import mobi.parchment.compose.lazy.LazyParchmentList
import mobi.parchment.compose.lazy.LazyParchmentPager
import mobi.parchment.compose.lazy.ParchmentAutoPlayController
import mobi.parchment.compose.lazy.ParchmentCardDeckState
import mobi.parchment.compose.lazy.ParchmentCardSwipeDirection
import mobi.parchment.compose.lazy.ParchmentCardSwipeDirections
import mobi.parchment.compose.lazy.ParchmentCarouselOptions
import mobi.parchment.compose.lazy.ParchmentCarouselPreset
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentPivotBringIntoViewSpec
import mobi.parchment.compose.lazy.ParchmentPlaybackEligibility
import mobi.parchment.compose.lazy.ParchmentPlaybackFocusConfig
import mobi.parchment.compose.lazy.ParchmentPlaybackFocusState
import mobi.parchment.compose.lazy.ParchmentSpatialMotionPolicy
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.internal.core.NO_DEADLINE
import mobi.parchment.compose.lazy.internal.motion.CardSurfaceDrawNode
import mobi.parchment.compose.lazy.isSpokenAccessibilityActive
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.motion.createSingleItemSpatialState
import mobi.parchment.compose.lazy.parchmentAutoPlayFocusPause
import mobi.parchment.compose.lazy.parchmentPlaybackFocusTarget
import mobi.parchment.compose.lazy.rememberParchmentAutoPlayController
import mobi.parchment.compose.lazy.rememberParchmentPlaybackFocusState
import mobi.parchment.compose.lazy.testing.TestLayerRecorder
import mobi.parchment.compose.lazy.testing.withComposeNativeHost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
public class NativeTvCarouselDeckAndPlaybackTest {
    @Test
    public fun carouselFocusToFocalAlignsPeekingCardsAcrossAllFivePresetsAndCircular() {
        for (preset in ParchmentCarouselPreset.entries) {
            verifyCarouselFocusToFocal(preset = preset, circular = false, focusToFocus = true)
        }
        verifyCarouselFocusToFocal(preset = ParchmentCarouselPreset.HERO, circular = true, focusToFocus = true)
        verifyCarouselFocusToFocal(preset = ParchmentCarouselPreset.HERO, circular = false, focusToFocus = false)
    }

    @Test
    public fun carouselHeroDpadRightExpandsCard1UnderTvPivotBringIntoViewSpec() {
        verifyCarouselHeroDpadUnderTvPivotSpec()
    }

    @Test
    public fun carouselRetainsScrollingAndFocusAlignmentAfterOptionsAndMaskChange() {
        val state = ParchmentState()
        val cards = List(6) { FocusRequester() }
        var align by mutableStateOf(false)
        var radius by mutableStateOf(0.dp)
        withComposeNativeHost(480, 220, content = {
            LazyParchmentCarousel(
                modifier = Modifier.fillMaxSize(),
                state = state,
                preferredCardWidth = 220.dp,
                options = ParchmentCarouselOptions(focusToFocus = align),
                cornerRadius = radius,
                overscrollEffect = null,
            ) {
                items(cards.size) { index ->
                    Box(Modifier.fillMaxSize().focusRequester(cards[index]).focusable())
                }
            }
        }) { host ->
            val full = checkNotNull(state.layoutInfo.findVisibleItem(0)).size.width
            assertTrue(checkNotNull(state.layoutInfo.findVisibleItem(1)).size.width < full)
            align = true
            host.stepFrames(2)
            assertTrue(state.canScrollForward)
            radius = 12.dp
            host.stepFrames(2)
            assertTrue(state.canScrollForward)
            assertTrue(cards[1].requestFocus())
            host.stepFrames(35)
            assertEquals(full, checkNotNull(state.layoutInfo.findVisibleItem(1)).size.width)
            assertTrue(state.canScrollBackward)
        }
        assertNull(state.scrollEngine.host)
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
    public fun cardDeckAndSpatialShadingRequireAnExplicitShapeForSrcOver() {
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
}

private fun verifyCarouselFocusToFocal(
    preset: ParchmentCarouselPreset,
    circular: Boolean,
    focusToFocus: Boolean,
) {
    val state = ParchmentState()
    val reqs = List(6) { FocusRequester() }
    val options = ParchmentCarouselOptions(circular = circular, focusToFocus = focusToFocus)
    withComposeNativeHost(480, 220, content = {
        CompositionLocalProvider(LocalBringIntoViewSpec provides TvZeroBringIntoViewSpec) {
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
                state.scrollOffsetPixels != beforeOffset || preset == ParchmentCarouselPreset.FULL_SCREEN,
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
    withComposeNativeHost(480, 220, content = {
        CompositionLocalProvider(LocalBringIntoViewSpec provides ParchmentPivotBringIntoViewSpec(0.25f)) {
            LazyParchmentCarousel(
                modifier = Modifier.fillMaxSize(),
                preset = ParchmentCarouselPreset.HERO,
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

    withComposeNativeHost(480, 260, content = {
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
                preset = ParchmentCarouselPreset.HERO,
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
        assertTrue("DPAD_RIGHT inside carousel must be handled by focus/scroll", handledRight)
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

    withComposeNativeHost(360, 240, content = {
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

    withComposeNativeHost(360, 420, content = {
        TvCardDeckHarness(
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
private fun TvCardDeckHarness(
    state: ParchmentCardDeckState,
    cardReqs: List<FocusRequester>,
    onParentKey: (Int) -> Unit,
    onDismissed: (Long, ParchmentCardSwipeDirection) -> Unit,
    onFocused: (Long) -> Unit,
) {
    val allowed =
        ParchmentCardSwipeDirections(
            ParchmentCardSwipeDirection.LEFT,
            ParchmentCardSwipeDirection.RIGHT,
        )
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
    val deckRecorder = TestLayerRecorder()
    val layerPaint = Paint()
    deckRecorder.runDraw {
        with(DeckLayoutMath) {
            drawDeckCardDim(0.20f, RoundedCornerShape(16.dp), layerPaint, Rect(0f, 0f, size.width, size.height))
        }
    }
    assertEquals(0, deckRecorder.saveLayerCount)
    assertTrue(deckRecorder.rectBlendModes.isNotEmpty())
    assertTrue(deckRecorder.rectBlendModes.all { it == BlendMode.SrcOver })

    val unclippedDeckRecorder = TestLayerRecorder()
    unclippedDeckRecorder.runDraw {
        with(DeckLayoutMath) { drawDeckCardDim(0.20f, null, layerPaint, Rect(0f, 0f, size.width, size.height)) }
    }
    assertEquals(1, unclippedDeckRecorder.saveLayerCount)
    assertTrue(unclippedDeckRecorder.rectBlendModes.isNotEmpty())
    assertTrue(unclippedDeckRecorder.rectBlendModes.all { it == BlendMode.SrcAtop })

    val state = createSingleItemSpatialState()
    val clippedPolicy =
        ParchmentSpatialMotionPolicy {
            dimAlpha = 0.25f
            specularIntensity = 0.15f
            clip = true
            visible = true
        }
    val clippedRec = TestLayerRecorder()
    clippedRec.runDraw { with(CardSurfaceDrawNode(state, 0, clippedPolicy, clipShape = null)) { draw() } }
    assertEquals(1, clippedRec.saveLayerCount)
    assertTrue(clippedRec.rectBlendModes.isNotEmpty())
    assertTrue(clippedRec.rectBlendModes.all { it == BlendMode.SrcAtop })

    val shapedPolicy =
        ParchmentSpatialMotionPolicy {
            dimAlpha = 0.25f
            specularIntensity = 0.15f
            clip = false
            visible = true
        }
    val shapedRec = TestLayerRecorder()
    val shapedNode = CardSurfaceDrawNode(state, 0, shapedPolicy, clipShape = RoundedCornerShape(12.dp))
    shapedRec.runDraw { with(shapedNode) { draw() } }
    assertEquals(0, shapedRec.saveLayerCount)
    assertTrue(shapedRec.rectBlendModes.isNotEmpty())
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
    val playable = ParchmentPlaybackEligibility { idx, _ -> idx != 3 }

    focusState.reportFocusedItem(index = 0, key = 100L)
    assertEquals(200L, focusState.evaluate(info, 0f, 1, nowMillis = 1_000L, isPlayable = playable))
    assertNull("Rapid D-pad hold must wait for dwellMillis before activating", focusState.activePlaybackKey)
    assertEquals(NO_DEADLINE, focusState.evaluate(info, 0f, 1, nowMillis = 1_210L, isPlayable = playable))
    assertEquals(100L, focusState.activePlaybackKey)
    assertEquals(101L, focusState.upcomingPlaybackKey)

    focusState.reportFocusedItem(index = 4, key = 104L)
    assertEquals(200L, focusState.evaluate(info, 0f, 1, nowMillis = 1_300L, isPlayable = playable))
    assertEquals(NO_DEADLINE, focusState.evaluate(info, 0f, 1, nowMillis = 1_510L, isPlayable = playable))
    assertEquals(104L, focusState.activePlaybackKey)

    focusState.reportFocusedItem(index = 2, key = 102L)
    assertEquals(200L, focusState.evaluate(info, 0f, 1, nowMillis = 1_600L, isPlayable = playable))
    assertEquals(NO_DEADLINE, focusState.evaluate(info, 0f, 1, nowMillis = 1_810L, isPlayable = playable))
    assertEquals(102L, focusState.activePlaybackKey)
    assertEquals("Reverse D-pad travel predicts previous playable item", 101L, focusState.upcomingPlaybackKey)

    focusState.reportFocusedItem(index = 3, key = 103L)
    assertEquals(NO_DEADLINE, focusState.evaluate(info, 0f, 1, nowMillis = 2_100L, isPlayable = playable))
    assertEquals(102L, focusState.activePlaybackKey)

    focusState.clearFocusedItem(103L)
    val disabledCfg = ParchmentPlaybackFocusConfig(dwellMillis = 0L, preferFocusedItem = false)
    val disabled = ParchmentPlaybackFocusState(disabledCfg)
    disabled.reportFocusedItem(index = 0, key = 100L)
    assertEquals(NO_DEADLINE, disabled.evaluate(info, 0f, 1, nowMillis = 2_200L, isPlayable = playable))
    assertEquals(102L, disabled.activePlaybackKey)
}

private fun verifyPlaybackFocusTargetLiveList() {
    val state = ParchmentState()
    val req0 = FocusRequester()
    val req1 = FocusRequester()
    var playbackFocus: ParchmentPlaybackFocusState? = null

    withComposeNativeHost(360, 600, content = {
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

private object TvZeroBringIntoViewSpec : BringIntoViewSpec {
    override fun calculateScrollDistance(
        offset: Float,
        size: Float,
        containerSize: Float,
    ): Float = 0f
}
