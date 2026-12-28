// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Choreographer
import android.view.InputDevice
import android.view.MotionEvent
import android.view.PixelCopy
import android.view.View
import android.view.ViewGroup
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import androidx.core.graphics.get
import androidx.core.view.drawToBitmap
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.lazy.LazyParchmentCardDeck
import mobi.parchment.compose.lazy.LazyParchmentCarousel
import mobi.parchment.compose.lazy.LazyParchmentPager
import mobi.parchment.compose.lazy.LazyParchmentShelf
import mobi.parchment.compose.lazy.ParchmentCardDeckState
import mobi.parchment.compose.lazy.ParchmentCarouselOptions
import mobi.parchment.compose.lazy.ParchmentMotionPresets
import mobi.parchment.compose.lazy.ParchmentSpatialMotionPolicy
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.parchmentSpatialMotion
import mobi.parchment.widget.adapterview.MaskedCarouselView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import android.graphics.Color as AndroidColor

private const val PAGER_W = 400
private const val PAGER_H = 300
private const val SHELF_W = 400
private const val SHELF_H = 220
private const val SHADING_W = 300
private const val SHADING_H = 240
private const val DECK_SHADING_H = 260
private const val CAROUSEL_W = 420
private const val CAROUSEL_H = 240
private const val DECK_TOUCH_SIZE = 360
private const val HARDENING_TIMEOUT_MS = 5_000L

private val DARK_BACKDROP = Color(0xFF101010)
private val GREEN_BACKDROP = Color(0xFF00FF00)
private val PAGE_RED = Color(0xFFE53935)
private val PAGE_BLUE = Color(0xFF1E88E5)
private val PAGE_GREEN = Color(0xFF43A047)
private val PAGE_AMBER = Color(0xFFFFB300)

@RunWith(AndroidJUnit4::class)
class ComposeSpatial3DAndCircularHardeningInstrumentedTest {
    @get:Rule
    val activityRule = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    @Test
    fun fullScreenPagerCardCubeAndBookFlipMidpointsRenderNonBlankOnHwui() {
        verifyCardCubePagerMidpoint()
        verifyBookFlipPagerMidpoints()
    }

    @Test
    fun circularShelfWithCenteredPaddingAndCylindricalWheelRendersWrappedCenterAndRight() {
        val shelfState = ParchmentState()
        val colors = listOf(PAGE_GREEN, PAGE_BLUE, PAGE_AMBER, PAGE_AMBER, PAGE_AMBER, PAGE_RED)
        withFullMotionRecomposer(SHELF_W, SHELF_H, content = {
            val density = LocalDensity.current
            val padHorizontal = with(density) { 120.toDp() }
            val spacing = with(density) { 12.toDp() }
            val cardW = with(density) { 160.toDp() }
            val wheel = ParchmentMotionPresets.cylindricalWheel()
            Box(Modifier.fillMaxSize().background(DARK_BACKDROP), contentAlignment = Alignment.Center) {
                LazyParchmentShelf(
                    modifier = Modifier.fillMaxSize(),
                    state = shelfState,
                    contentPadding = PaddingValues(horizontal = padHorizontal),
                    spacing = spacing,
                    circular = true,
                    overscrollEffect = null,
                ) {
                    items(count = colors.size, key = { it.toLong() + 1L }) { index ->
                        Box(
                            Modifier
                                .width(cardW)
                                .fillMaxHeight()
                                .parchmentSpatialMotion(shelfState, index, wheel)
                                .background(colors[index]),
                        )
                    }
                }
            }
        }) { host, activity ->
            awaitFrames(4)
            val visible = shelfState.layoutInfo.visibleItemsInfo
            val wrappedLeft = visible.firstOrNull { it.index == 5 }
            val centered = visible.firstOrNull { it.index == 0 }
            val right = visible.firstOrNull { it.index == 1 }
            assertTrue("Expected wrapped item N-1 (5) visible, got ${visible.map { it.index }}", wrappedLeft != null)
            assertTrue("Expected centered item 0 visible", centered != null)
            assertTrue("Expected right item 1 visible", right != null)
            assertTrue("Item 5 sits left of item 0", wrappedLeft!!.offset.x < centered!!.offset.x)
            assertTrue("Item 1 sits right of item 0", right!!.offset.x > centered.offset.x)
            val centerX = centered.offset.x + centered.size.width * 0.5f
            assertEquals("Item 0 is centered at viewport mid", SHELF_W * 0.5f, centerX, 2f)

            withCapturedBitmap(activity, host) { bitmap ->
                val redLeft = countRedDominantPixels(bitmap, 4..116, 60..160)
                val greenCenter = countGreenDominantPixels(bitmap, 140..260, 60..160)
                val blueRight = countBlueDominantPixels(bitmap, 284..396, 60..160)
                assertTrue("Wrapped left card (N-1) rendered on HWUI, red pixels=$redLeft", redLeft >= 20)
                assertTrue("Centered flat card (0) rendered on HWUI, green pixels=$greenCenter", greenCenter >= 40)
                assertTrue("Right card (1) rendered on HWUI, blue pixels=$blueRight", blueRight >= 20)
            }
        }
    }

    @Test
    fun roundedAndTransparentMarginCardsHaveZeroDarkSquareEarsWithShadingAndDeckDim() {
        val shadingPolicy =
            ParchmentSpatialMotionPolicy {
                dimAlpha = 0.4f
                specularIntensity = 0.35f
                visible = true
            }
        verifySpatialShadingOnRoundedCard(shadingPolicy)
        verifySpatialShadingOnTransparentMarginCard(shadingPolicy)
        verifyRoundedCardDeckBackgroundDim()
        verifyTransparentMarginCardDeckBackgroundDim()
    }

    @Test
    fun clickableButtonsInCoverFlow3DCarouselAndCardDeckPlusBackgroundDeckTapWorkOnDevice() {
        verifyCoverFlow3DRotatedCardButtonClick()
        verifyCarouselNonFocalButtonAndEmptySurfaceTapToFocus()
        verifyCardDeckTopButtonAndBackgroundPeekingTap()
    }

    private fun verifyCardCubePagerMidpoint() {
        val pagerState = ParchmentState()
        val colors = listOf(PAGE_RED, PAGE_BLUE, PAGE_GREEN, PAGE_AMBER)
        withFullMotionRecomposer(PAGER_W, PAGER_H, content = {
            val cube = ParchmentMotionPresets.cardCube()
            Box(Modifier.fillMaxSize().background(DARK_BACKDROP)) {
                LazyParchmentPager(modifier = Modifier.fillMaxSize(), state = pagerState, overscrollEffect = null) {
                    items(count = colors.size, key = { it.toLong() + 1L }) { index ->
                        Box(
                            Modifier
                                .fillMaxSize()
                                .parchmentSpatialMotion(pagerState, index, cube)
                                .background(colors[index]),
                        )
                    }
                }
            }
        }) { host, activity ->
            awaitFrames(3)
            runOnMain { runBlocking { pagerState.scrollToItem(0, scrollOffset = PAGER_W / 2) } }
            awaitFrames(4)
            withCapturedBitmap(activity, host) { bitmap ->
                val redLeft = countRedDominantPixels(bitmap, 20..184, 60..240)
                val blueRight = countBlueDominantPixels(bitmap, 216..380, 60..240)
                assertTrue("CardCube left face must render at 50% midpoint, red pixels=$redLeft", redLeft >= 40)
                assertTrue("CardCube right face must render at 50% midpoint, blue pixels=$blueRight", blueRight >= 40)
            }
        }
    }

    private fun verifyBookFlipPagerMidpoints() {
        val pagerState = ParchmentState()
        val colors = listOf(PAGE_RED, PAGE_BLUE, PAGE_GREEN, PAGE_AMBER)
        withFullMotionRecomposer(PAGER_W, PAGER_H, content = {
            val flip = ParchmentMotionPresets.bookFlip()
            Box(Modifier.fillMaxSize().background(DARK_BACKDROP)) {
                LazyParchmentPager(modifier = Modifier.fillMaxSize(), state = pagerState, overscrollEffect = null) {
                    items(count = colors.size, key = { it.toLong() + 1L }) { index ->
                        Box(
                            Modifier
                                .fillMaxSize()
                                .parchmentSpatialMotion(pagerState, index, flip)
                                .background(colors[index]),
                        )
                    }
                }
            }
        }) { host, activity ->
            awaitFrames(3)
            runOnMain { runBlocking { pagerState.scrollToItem(0, scrollOffset = PAGER_W / 4) } }
            awaitFrames(4)
            withCapturedBitmap(activity, host) { bitmap ->
                val coloredQuarter = countNonBackdropColoredPixels(bitmap, 40..360, 60..240)
                assertTrue("BookFlip at 25% must be non-blank, colored=$coloredQuarter", coloredQuarter >= 80)
            }

            runOnMain { runBlocking { pagerState.scrollToItem(0, scrollOffset = PAGER_W / 2) } }
            awaitFrames(4)
            withCapturedBitmap(activity, host) { bitmap ->
                val blueHalf = countBlueDominantPixels(bitmap, 40..360, 60..240)
                assertTrue("BookFlip at 50% midpoint must render underlying page 1, blue=$blueHalf", blueHalf >= 80)
            }
        }
    }

    private fun verifySpatialShadingOnRoundedCard(policy: ParchmentSpatialMotionPolicy) {
        val state = ParchmentState()
        withFullMotionRecomposer(SHADING_W, SHADING_H, content = {
            val density = LocalDensity.current
            val padH = with(density) { 30.toDp() }
            val padV = with(density) { 20.toDp() }
            val cardW = with(density) { 240.toDp() }
            val cardH = with(density) { 200.toDp() }
            Box(Modifier.fillMaxSize().background(GREEN_BACKDROP)) {
                LazyParchmentShelf(
                    modifier = Modifier.fillMaxSize(),
                    state = state,
                    contentPadding = PaddingValues(horizontal = padH, vertical = padV),
                    overscrollEffect = null,
                ) {
                    items(count = 1, key = { 1L }) { index ->
                        Box(
                            Modifier
                                .width(cardW)
                                .height(cardH)
                                .parchmentSpatialMotion(state, index, policy)
                                .clip(RoundedCornerShape(24.dp))
                                .background(Color.White),
                        )
                    }
                }
            }
        }) { host, activity ->
            awaitFrames(4)
            withCapturedBitmap(activity, host) { bitmap ->
                assertPureGreenBackdrop(bitmap[33, 23], "Rounded card top-left corner")
                assertPureGreenBackdrop(bitmap[266, 23], "Rounded card top-right corner")
                assertPureGreenBackdrop(bitmap[33, 216], "Rounded card bottom-left corner")
                assertPureGreenBackdrop(bitmap[266, 216], "Rounded card bottom-right corner")
                assertDimmedNeutralWhite(bitmap[220, 120], "Rounded card dimmed interior", maxChannel = 210)
            }
        }
    }

    private fun verifySpatialShadingOnTransparentMarginCard(policy: ParchmentSpatialMotionPolicy) {
        val state = ParchmentState()
        withFullMotionRecomposer(SHADING_W, SHADING_H, content = {
            val density = LocalDensity.current
            val padH = with(density) { 30.toDp() }
            val padV = with(density) { 20.toDp() }
            val cardW = with(density) { 240.toDp() }
            val cardH = with(density) { 200.toDp() }
            val innerMargin = with(density) { 32.toDp() }
            Box(Modifier.fillMaxSize().background(GREEN_BACKDROP)) {
                LazyParchmentShelf(
                    modifier = Modifier.fillMaxSize(),
                    state = state,
                    contentPadding = PaddingValues(horizontal = padH, vertical = padV),
                    overscrollEffect = null,
                ) {
                    items(count = 1, key = { 1L }) { index ->
                        Box(
                            Modifier
                                .width(cardW)
                                .height(cardH)
                                .parchmentSpatialMotion(state, index, policy),
                        ) {
                            Box(Modifier.fillMaxSize().padding(innerMargin).background(Color.White))
                        }
                    }
                }
            }
        }) { host, activity ->
            awaitFrames(4)
            withCapturedBitmap(activity, host) { bitmap ->
                assertPureGreenBackdrop(bitmap[40, 30], "Transparent-margin top-left")
                assertPureGreenBackdrop(bitmap[90, 30], "Transparent-margin inside specular X band")
                assertPureGreenBackdrop(bitmap[260, 210], "Transparent-margin bottom-right")
                assertDimmedNeutralWhite(bitmap[210, 120], "Transparent-margin card interior", maxChannel = 210)
            }
        }
    }

    private fun verifyRoundedCardDeckBackgroundDim() {
        val roundedDeckState = ParchmentCardDeckState()
        withFullMotionRecomposer(SHADING_W, DECK_SHADING_H, content = {
            val density = LocalDensity.current
            val offsetStep = with(density) { 36.toDp() }
            Box(Modifier.fillMaxSize().background(GREEN_BACKDROP)) {
                LazyParchmentCardDeck(
                    modifier = Modifier.fillMaxSize(),
                    state = roundedDeckState,
                    visibleDepth = 2,
                    scaleStep = 0f,
                    offsetStep = offsetStep,
                    fanRotationDeg = 0f,
                ) {
                    items(2, key = { it.toLong() + 1L }) {
                        Box(Modifier.fillMaxSize().clip(RoundedCornerShape(24.dp)).background(Color.White))
                    }
                }
            }
        }) { host, activity ->
            awaitFrames(4)
            withCapturedBitmap(activity, host) { bitmap ->
                assertPureGreenBackdrop(bitmap[3, 256], "Rounded deck background card bottom-left corner")
                assertPureGreenBackdrop(bitmap[296, 256], "Rounded deck background card bottom-right corner")
                assertDimmedNeutralWhite(bitmap[150, 244], "Rounded deck background peeking interior", maxChannel = 244)
            }
        }
    }

    private fun verifyTransparentMarginCardDeckBackgroundDim() {
        val transparentDeckState = ParchmentCardDeckState()
        withFullMotionRecomposer(SHADING_W, DECK_SHADING_H, content = {
            val density = LocalDensity.current
            val offsetStep = with(density) { 36.toDp() }
            val sideMargin = with(density) { 40.toDp() }
            Box(Modifier.fillMaxSize().background(GREEN_BACKDROP)) {
                LazyParchmentCardDeck(
                    modifier = Modifier.fillMaxSize(),
                    state = transparentDeckState,
                    visibleDepth = 2,
                    scaleStep = 0f,
                    offsetStep = offsetStep,
                    fanRotationDeg = 0f,
                ) {
                    items(2, key = { it.toLong() + 10L }) {
                        Box(Modifier.fillMaxSize().padding(horizontal = sideMargin).background(Color.White))
                    }
                }
            }
        }) { host, activity ->
            awaitFrames(4)
            withCapturedBitmap(activity, host) { bitmap ->
                assertPureGreenBackdrop(bitmap[16, 244], "Transparent-margin deck background left margin")
                assertPureGreenBackdrop(bitmap[284, 244], "Transparent-margin deck background right margin")
                assertDimmedNeutralWhite(bitmap[150, 244], "Transparent-margin deck peeking interior", maxChannel = 244)
            }
        }
    }

    private fun verifyCoverFlow3DRotatedCardButtonClick() {
        val shelfState = ParchmentState()
        val clicks = IntArray(5)
        val coordsMap = HashMap<Int, LayoutCoordinates>()
        withFullMotionRecomposer(SHELF_W, SHELF_H, content = {
            val density = LocalDensity.current
            val cardW = with(density) { 140.toDp() }
            val cardH = with(density) { 180.toDp() }
            val buttonSize = with(density) { 80.toDp() }
            val spacing = with(density) { 12.toDp() }
            val coverFlow = ParchmentMotionPresets.coverFlow3D()
            LazyParchmentShelf(
                modifier = Modifier.fillMaxSize(),
                state = shelfState,
                spacing = spacing,
                overscrollEffect = null,
            ) {
                items(5, key = { it.toLong() + 1L }) { index ->
                    Box(
                        Modifier
                            .width(cardW)
                            .height(cardH)
                            .parchmentSpatialMotion(shelfState, index, coverFlow),
                    ) {
                        Box(
                            Modifier
                                .align(Alignment.Center)
                                .size(buttonSize)
                                .clickable { clicks[index]++ }
                                .onPlaced { coordsMap[index] = it },
                        )
                    }
                }
            }
        }) { host, _ ->
            awaitFrames(4)
            var tapPoint = Offset.Zero
            runOnMain {
                val card0ButtonCoords = checkNotNull(coordsMap[0])
                val w = card0ButtonCoords.size.width.toFloat()
                val h = card0ButtonCoords.size.height.toFloat()
                tapPoint = card0ButtonCoords.localToRoot(Offset(w * 0.5f, h * 0.5f))
            }
            dispatchDeviceTap(host, tapPoint)
            awaitFrames(3)
            assertEquals("Button inside 3D-rotated coverFlow3D card must receive tap", 1, clicks[0])
        }
    }

    private fun verifyCarouselNonFocalButtonAndEmptySurfaceTapToFocus() {
        val carouselState = ParchmentState()
        val buttonClicks = IntArray(6)
        withFullMotionRecomposer(CAROUSEL_W, CAROUSEL_H, content = {
            val density = LocalDensity.current
            val preferredWidth = with(density) { 220.toDp() }
            val topHalfHeight = with(density) { 100.toDp() }
            LazyParchmentCarousel(
                modifier = Modifier.fillMaxSize(),
                preset = MaskedCarouselView.Preset.CENTERED_HERO,
                preferredCardWidth = preferredWidth,
                state = carouselState,
                focalSnap = true,
                overscrollEffect = null,
                options = ParchmentCarouselOptions(tapToFocus = true, itemMaskParallaxFactor = 0f),
            ) {
                items(6, key = { it.toLong() + 1L }) { index ->
                    Column(Modifier.fillMaxSize()) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(topHalfHeight)
                                .clickable { buttonClicks[index]++ },
                        )
                        Box(Modifier.fillMaxWidth().weight(1f))
                    }
                }
            }
        }) { host, _ ->
            awaitFrames(4)
            val visible = carouselState.layoutInfo.visibleItemsInfo
            val maxW = visible.maxOf { it.size.width }
            val preview = visible.first { it.index > 0 && it.size.width < maxW }
            val previewCenterX = preview.offset.x + preview.size.width * 0.5f

            dispatchDeviceTap(host, Offset(previewCenterX, 50f))
            awaitFrames(4)
            assertEquals("Button inside non-focal carousel card must fire", 1, buttonClicks[preview.index])
            assertEquals(
                "Tap on child button must not trigger carousel focus scroll",
                0L,
                carouselState.scrollOffsetPixels,
            )

            dispatchDeviceTap(host, Offset(previewCenterX, 180f))
            awaitCondition("Tap on empty surface of non-focal carousel card focuses it") {
                !carouselState.isScrollInProgress && carouselState.scrollOffsetPixels > 0L
            }
            assertEquals("Empty-surface tap must not re-click button", 1, buttonClicks[preview.index])
        }
    }

    private fun verifyCardDeckTopButtonAndBackgroundPeekingTap() {
        val deckState = ParchmentCardDeckState()
        val buttonClicks = IntArray(5)
        withFullMotionRecomposer(DECK_TOUCH_SIZE, DECK_TOUCH_SIZE, content = {
            val density = LocalDensity.current
            val offsetStep = with(density) { 24.toDp() }
            val buttonSize = with(density) { 120.toDp() }
            LazyParchmentCardDeck(
                modifier = Modifier.fillMaxSize(),
                state = deckState,
                visibleDepth = 3,
                scaleStep = 0.05f,
                offsetStep = offsetStep,
                fanRotationDeg = 0f,
            ) {
                items(5, key = { it.toLong() + 1L }) { index ->
                    Box(Modifier.fillMaxSize()) {
                        Box(
                            Modifier
                                .align(Alignment.Center)
                                .size(buttonSize)
                                .clickable { buttonClicks[index]++ },
                        )
                    }
                }
            }
        }) { host, _ ->
            awaitFrames(4)
            // Card height is 360 - (24 * 2) = 312px; top button sits at center (180, 156).
            dispatchDeviceTap(host, Offset(180f, 156f))
            awaitFrames(3)
            assertEquals("Button inside top card deck receives tap cleanly", 1, buttonClicks[0])
            assertEquals(0, deckState.topIndex)

            // Peeking bottom strip of background card depth=1 spans (312..336].
            dispatchDeviceTap(host, Offset(180f, 324f))
            awaitCondition("Tapping peeking background deck card brings card 1 to front") {
                deckState.topIndex == 1
            }
            assertEquals(0, buttonClicks[1])

            // Newly focused card 1 button is now interactive on top.
            dispatchDeviceTap(host, Offset(180f, 156f))
            awaitFrames(3)
            assertEquals(1, buttonClicks[1])
        }
    }

    private fun withFullMotionRecomposer(
        widthPx: Int,
        heightPx: Int,
        content: @Composable () -> Unit,
        block: (ComposeView, ShelfConsumerActivity) -> Unit,
    ) {
        val recomposerJob = Job()
        val context = AndroidUiDispatcher.Main + FullMotionScale + recomposerJob
        val recomposer = Recomposer(context)
        var runner: Job? = null
        lateinit var host: ComposeView
        lateinit var activityRef: ShelfConsumerActivity
        try {
            runOnMain {
                runner = CoroutineScope(context).launch { recomposer.runRecomposeAndApplyChanges() }
                activityRule.scenario.onActivity { screen ->
                    val view = ComposeView(screen)
                    view.setParentCompositionContext(recomposer)
                    view.setContent(content)
                    screen.setContentView(view, ViewGroup.LayoutParams(widthPx, heightPx))
                    host = view
                    activityRef = screen
                }
            }
            block(host, activityRef)
        } finally {
            runOnMain {
                recomposer.cancel()
                runner?.cancel()
                recomposerJob.cancel()
            }
        }
    }
}

private fun withCapturedBitmap(
    activity: ShelfConsumerActivity,
    host: ComposeView,
    block: (Bitmap) -> Unit,
) {
    val bitmap = captureHostBitmap(activity, host)
    try {
        block(bitmap)
    } finally {
        bitmap.recycle()
    }
}

private fun captureHostBitmap(
    activity: ShelfConsumerActivity,
    host: ComposeView,
): Bitmap {
    awaitFrameCommit(activity, host)
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        captureViaPixelCopy(activity, host)
    } else {
        lateinit var softwareBitmap: Bitmap
        runOnMain { softwareBitmap = host.drawToBitmap() }
        softwareBitmap
    }
}

@RequiresApi(Build.VERSION_CODES.O)
private fun captureViaPixelCopy(
    activity: ShelfConsumerActivity,
    host: ComposeView,
): Bitmap {
    val resultCode = AtomicInteger(PixelCopy.ERROR_UNKNOWN)
    var bitmap: Bitmap? = null
    var attempt = 0
    while (attempt < 3 && resultCode.get() != PixelCopy.SUCCESS) {
        bitmap?.recycle()
        var width = 1
        var height = 1
        val origin = IntArray(2)
        runOnMain {
            width = host.width.coerceAtLeast(1)
            height = host.height.coerceAtLeast(1)
            host.getLocationInWindow(origin)
        }
        val candidate = createBitmap(width, height)
        val rect = Rect(origin[0], origin[1], origin[0] + width, origin[1] + height)
        val latch = CountDownLatch(1)
        runOnMain {
            PixelCopy.request(
                activity.window,
                rect,
                candidate,
                { code ->
                    resultCode.set(code)
                    latch.countDown()
                },
                Handler(Looper.getMainLooper()),
            )
        }
        assertTrue("PixelCopy timed out", latch.await(5, TimeUnit.SECONDS))
        bitmap = candidate
        if (resultCode.get() != PixelCopy.SUCCESS) {
            awaitFrames(2)
        }
        attempt++
    }
    val finalCode = resultCode.get()
    assertEquals("PixelCopy failed with code $finalCode", PixelCopy.SUCCESS, finalCode)
    return checkNotNull(bitmap)
}

private fun awaitFrameCommit(
    activity: ShelfConsumerActivity,
    host: ComposeView,
) {
    awaitFrames(2)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val latch = CountDownLatch(1)
        runOnMain {
            val decor = activity.window.decorView
            decor.viewTreeObserver.registerFrameCommitCallback { latch.countDown() }
            host.invalidate()
            decor.invalidate()
        }
        assertTrue("Timed out waiting for HWUI frame commit", latch.await(5, TimeUnit.SECONDS))
    }
}

private fun assertPureGreenBackdrop(
    pixel: Int,
    label: String,
) {
    val r = AndroidColor.red(pixel)
    val g = AndroidColor.green(pixel)
    val b = AndroidColor.blue(pixel)
    val msg = "$label expected pure green backdrop (0,255,0) with zero dark/specular ears, got ($r,$g,$b)"
    assertTrue(msg, r <= 10 && g >= 245 && b <= 10)
}

private fun assertDimmedNeutralWhite(
    pixel: Int,
    label: String,
    maxChannel: Int,
) {
    val r = AndroidColor.red(pixel)
    val g = AndroidColor.green(pixel)
    val b = AndroidColor.blue(pixel)
    val neutral = abs(r - g) <= 12 && abs(g - b) <= 12
    val inDimRange = r in 100..maxChannel && g in 100..maxChannel && b in 100..maxChannel
    assertTrue("$label expected dimmed white in [100..$maxChannel], got ($r,$g,$b)", neutral && inDimRange)
}

private fun countRedDominantPixels(
    bitmap: Bitmap,
    xRange: IntRange,
    yRange: IntRange,
): Int = countMatchingPixels(bitmap, xRange, yRange) { r, g, b -> r > 90 && r > g + 35 && r > b + 35 }

private fun countGreenDominantPixels(
    bitmap: Bitmap,
    xRange: IntRange,
    yRange: IntRange,
): Int = countMatchingPixels(bitmap, xRange, yRange) { r, g, b -> g > 90 && g > r + 35 && g > b + 35 }

private fun countBlueDominantPixels(
    bitmap: Bitmap,
    xRange: IntRange,
    yRange: IntRange,
): Int = countMatchingPixels(bitmap, xRange, yRange) { r, g, b -> b > 90 && b > r + 35 && b > g + 35 }

private fun countNonBackdropColoredPixels(
    bitmap: Bitmap,
    xRange: IntRange,
    yRange: IntRange,
): Int = countMatchingPixels(bitmap, xRange, yRange) { r, g, b -> maxOf(r, g, b) > 80 }

private fun countMatchingPixels(
    bitmap: Bitmap,
    xRange: IntRange,
    yRange: IntRange,
    predicate: (Int, Int, Int) -> Boolean,
): Int {
    val safeXEnd = minOf(xRange.last, bitmap.width - 1)
    val safeYEnd = minOf(yRange.last, bitmap.height - 1)
    var matches = 0
    var y = yRange.first.coerceAtLeast(0)
    while (y <= safeYEnd) {
        var x = xRange.first.coerceAtLeast(0)
        while (x <= safeXEnd) {
            val px = bitmap[x, y]
            if (predicate(AndroidColor.red(px), AndroidColor.green(px), AndroidColor.blue(px))) {
                matches++
            }
            x += 4
        }
        y += 8
    }
    return matches
}

private fun dispatchDeviceTap(
    view: View,
    point: Offset,
) {
    runOnMain {
        val downTime = SystemClock.uptimeMillis()
        sendDeviceTouch(view, downTime, downTime, MotionEvent.ACTION_DOWN, point)
        sendDeviceTouch(view, downTime, downTime + 24L, MotionEvent.ACTION_UP, point)
        Snapshot.sendApplyNotifications()
    }
}

private fun sendDeviceTouch(
    view: View,
    downTime: Long,
    eventTime: Long,
    action: Int,
    point: Offset,
) {
    val event = MotionEvent.obtain(downTime, eventTime, action, point.x, point.y, 0)
    event.source = InputDevice.SOURCE_TOUCHSCREEN
    try {
        view.dispatchTouchEvent(event)
    } finally {
        event.recycle()
    }
}

private fun awaitCondition(
    description: String,
    predicate: () -> Boolean,
) {
    val deadline = SystemClock.uptimeMillis() + HARDENING_TIMEOUT_MS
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

private object FullMotionScale : MotionDurationScale {
    override val scaleFactor: Float = 1f
}
