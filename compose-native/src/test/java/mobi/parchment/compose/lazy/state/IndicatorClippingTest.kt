// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.state

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.lazy.LazyParchmentCarousel
import mobi.parchment.compose.lazy.ParchmentCarouselPreset
import mobi.parchment.compose.lazy.ParchmentIndicatorDimensions
import mobi.parchment.compose.lazy.ParchmentIndicatorStyle
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentPageIndicator
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.testing.ComposeNativeHost
import mobi.parchment.compose.lazy.testing.withComposeNativeHost
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val WIDTH = 1080
private const val HEIGHT = 16

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
internal class IndicatorClippingTest {
    private val state = ParchmentState()
    private val style = mutableStateOf(ParchmentIndicatorStyle.WORM)
    private val direction = mutableStateOf(LayoutDirection.Ltr)

    @Test
    fun finiteTailUpdatesTheMountedIndicatorDescriptionAtTheFocalMidpoint() {
        withComposeNativeHost(1000, 100, content = {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalLayoutDirection provides LayoutDirection.Rtl,
            ) {
                Box {
                    LazyParchmentCarousel(
                        modifier = Modifier.fillMaxSize(),
                        preset = ParchmentCarouselPreset.UNCONTAINED,
                        preferredCardWidth = 500.dp,
                        spacing = 20.dp,
                        state = state,
                        overscrollEffect = null,
                    ) {
                        items(2) { Box(Modifier.fillMaxSize()) }
                    }
                    ParchmentPageIndicator(state)
                }
            }
        }) { host ->
            val root = host.view.getChildAt(0) as RootForTest
            for (offset in listOf(9, 10, 20)) {
                runBlocking { state.scrollToItem(0, offset) }
                host.stepFrames(2)
                val nodes = root.semanticsOwner.unmergedRootSemanticsNode.children
                val indicator = nodes.single { it.config.contains(SemanticsProperties.ContentDescription) }
                val page = if (offset < 10) 1 else 2
                assertEquals("Page $page of 2", indicator.config[SemanticsProperties.ContentDescription].single())
            }
        }
    }

    @Test
    fun aBoundedCanvasSkipsOffscreenPagesWithoutChangingVisibleShapes() {
        withComposeNativeHost(WIDTH, HEIGHT, content = {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalLayoutDirection provides direction.value,
            ) {
                ParchmentPageIndicator(state, Modifier.fillMaxSize(), style.value, autoPlayProgress = { 0.5f })
            }
        }) { host ->
            for (count in listOf(18_725, 100_000)) {
                for (layout in LayoutDirection.entries) {
                    direction.value = layout
                    publish(count, layout)
                    for (mode in ParchmentIndicatorStyle.entries) {
                        style.value = mode
                        host.stepFrames(2)
                        checkDraw(host, count)
                    }
                }
            }
        }
    }

    @Test
    fun fractionalPitchAndBothSidesOfACircularSeamPreservePixels() {
        val count = 1025
        val dimensions = ParchmentIndicatorDimensions(dotSize = 8.3.dp, spacing = 5.27.dp)
        withComposeNativeHost(WIDTH, HEIGHT, content = {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalLayoutDirection provides direction.value,
            ) {
                ParchmentPageIndicator(
                    state,
                    Modifier.fillMaxSize(),
                    style.value,
                    circular = true,
                    dimensions = dimensions,
                )
            }
        }) { host ->
            for (layout in LayoutDirection.entries) {
                direction.value = layout
                for (index in listOf(0, count / 2, count - 1)) {
                    publish(count, layout, index)
                    for (mode in listOf(ParchmentIndicatorStyle.WORM, ParchmentIndicatorStyle.EXPANDING_PILL)) {
                        style.value = mode
                        host.stepFrames(2)
                        checkDraw(host, count, index)
                    }
                }
            }
        }
    }

    private fun publish(
        count: Int,
        layout: LayoutDirection,
        index: Int = count / 2,
    ) {
        val x = if (layout == LayoutDirection.Rtl) 25 else -25
        val item = ParchmentItemInfo(index, index.toLong(), IntOffset(x, 0), IntSize(100, HEIGHT))
        val info = ParchmentLayoutInfo(listOf(item), 0L, 100L, count, IntSize(100, HEIGHT), Orientation.Horizontal)
        state.applyMeasureResult(info, index, 25, null)
    }

    private fun checkDraw(
        host: ComposeNativeHost,
        count: Int,
        index: Int = count / 2,
    ) {
        val root = host.view.getChildAt(0) as RootForTest
        val node =
            root.semanticsOwner.unmergedRootSemanticsNode.children
                .single()
        assertEquals("Page ${index + 1} of $count", node.config[SemanticsProperties.ContentDescription].single())
        val clipped = ClippedCanvas()
        host.view.draw(clipped)
        val context = "${style.value} ${direction.value} count=$count operations=${clipped.calls}"
        assertTrue(context, clipped.calls in 1..312)
        val reference = ClippedCanvas(showAll = true)
        host.view.draw(reference)
        assertTrue(context, reference.calls >= count || style.value == ParchmentIndicatorStyle.SCROLLING_DOTS)
        assertTrue(context, reference.visible.isNotEmpty())
        assertTrue(context, clipped.calls <= clipped.visible.size + 2)
        assertEquals(context, reference.visible, clipped.visible)
        val expected = reference.readPixels()
        assertTrue(context, expected.any { it != 0 })
        assertArrayEquals(context, expected, clipped.readPixels())
    }
}

private class ClippedCanvas(
    private val pixels: Bitmap = createBitmap(WIDTH, HEIGHT),
    private val showAll: Boolean = false,
) : Canvas(pixels) {
    val visible = mutableListOf<Triple<Float, Float, Int>>()
    var calls = 0

    init {
        check(clipRect(11, 0, WIDTH - 1, HEIGHT))
    }

    fun readPixels(): IntArray {
        val result = IntArray(WIDTH * HEIGHT)
        pixels.getPixels(result, 0, WIDTH, 0, 0, WIDTH, HEIGHT)
        return result
    }

    override fun getClipBounds(bounds: Rect): Boolean {
        if (!showAll) return super.getClipBounds(bounds)
        bounds.set(-2_000_000, 0, 2_000_000, HEIGHT)
        return true
    }

    override fun drawCircle(
        cx: Float,
        cy: Float,
        radius: Float,
        paint: Paint,
    ) {
        if (record(cx - radius, cx + radius, paint)) super.drawCircle(cx, cy, radius, paint)
    }

    override fun drawRoundRect(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        rx: Float,
        ry: Float,
        paint: Paint,
    ) {
        if (record(left, right, paint)) super.drawRoundRect(left, top, right, bottom, rx, ry, paint)
    }

    private fun record(
        left: Float,
        right: Float,
        paint: Paint,
    ): Boolean {
        calls++
        if (left >= WIDTH - 1 || right <= 11) return false
        return visible.add(Triple(left, right, paint.color))
    }
}
