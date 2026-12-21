// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package com.example.coast

import android.app.Activity
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.TextView
import java.time.Duration
import kotlin.math.abs
import mobi.parchment.widget.adapterview.ParallaxView
import mobi.parchment.widget.adapterview.ScrollCompletion
import mobi.parchment.widget.adapterview.ScrollCompletion.Outcome
import mobi.parchment.widget.adapterview.listview.ListView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-mdpi")
class MotionTest {
    @Test
    fun depthMovesBackgroundSlowerThanForegroundWithinBounds() {
        for (activity in listOf(DepthActivity::class.java, DepthJavaActivity::class.java)) {
            render(activity) { screen ->
                val pair = screen.findViewById<ParallaxView>(R.id.gallery)
                val background = prints(screen)
                val foreground = screen.findViewById<AdapterView<*>>(R.id.captions)

                assertEquals(1, background.count)
                assertEquals(3, foreground.count)
                val sheetBefore = background.getChildAt(0).top
                val secondNoteInitial = findLabel(foreground, "02   Kelp forest")
                assertNotNull("${activity.simpleName}: note 2 must be laid out initially", secondNoteInitial)
                val secondNoteBefore = secondNoteInitial!!.top
                assertEquals(240, secondNoteBefore)
                assertTrue(background.getChildAt(0).height > pair.height)
                assertTrue(foreground.getChildAt(0).height < pair.height)

                drag(foreground, dx = 0f, dy = -160f, steps = 10, durationMs = 600L)

                val sheetMid = background.getChildAt(0)
                val secondNoteMid = findLabel(foreground, "02   Kelp forest")
                assertNotNull("${activity.simpleName}: note 2 must stay attached after mid-drag", secondNoteMid)
                val bgDelta = sheetBefore - sheetMid.top
                val fgDelta = secondNoteBefore - secondNoteMid!!.top
                assertTrue("${activity.simpleName}: foreground must move upward (fgDelta=$fgDelta)", fgDelta > 100)
                assertTrue("${activity.simpleName}: background must move upward (bgDelta=$bgDelta)", bgDelta > 0)
                assertTrue(
                    "${activity.simpleName}: background ($bgDelta) must move slower than foreground ($fgDelta)",
                    bgDelta < fgDelta,
                )

                // Drag past the end of the 3-note list and verify exact finite bottom-edge clamping.
                repeat(3) {
                    drag(foreground, dx = 0f, dy = -260f, steps = 10, durationMs = 600L)
                }
                val lastNote = findLabel(foreground, "03   Rock shelf")
                assertNotNull("${activity.simpleName}: last note must be visible at bottom", lastNote)
                assertEquals(pair.height, lastNote!!.bottom)
                val sheetAtBottom = background.getChildAt(0)
                assertEquals(
                    "${activity.simpleName}: finite background must clamp flush at bottom edge",
                    pair.height,
                    sheetAtBottom.bottom,
                )
                assertEquals(
                    "${activity.simpleName}: clamped sheet top must equal viewport minus sheet height",
                    pair.height - sheetAtBottom.height,
                    sheetAtBottom.top,
                )

                // Pulling further past the end must remain clamped with zero gutter.
                drag(foreground, dx = 0f, dy = -120f, steps = 8, durationMs = 400L)
                val sheetAfterExtraPull = background.getChildAt(0)
                assertEquals(pair.height, sheetAfterExtraPull.bottom)
                assertEquals(pair.height - sheetAfterExtraPull.height, sheetAfterExtraPull.top)
            }
        }
    }

    @Test
    fun parallaxSynchronizesUnequalTracksAndEndsTogether() {
        for (activity in listOf(ParallaxActivity::class.java, ParallaxJavaActivity::class.java)) {
            render(activity) { screen ->
                val gallery = screen.findViewById<ParallaxView>(R.id.gallery)
                val background = prints(screen)
                val foreground = screen.findViewById<AdapterView<*>>(R.id.captions)

                assertEquals(5, background.count)
                assertEquals(5, foreground.count)
                assertTrue(background.getChildAt(0).width < foreground.getChildAt(0).width)
                assertTrue(background.childCount >= 2)
                assertEquals(0, background.getChildAt(0).left)
                assertEquals(0, foreground.getChildAt(0).left)

                val bgStart = background.getChildAt(0).left
                val fgStart = foreground.getChildAt(0).left
                drag(foreground, dx = -240f, dy = 0f, steps = 12, durationMs = 600L)
                val bgAfterMid = findLabel(background, "West")
                val fgAfterMid = findLabel(foreground, "Fog Arch")
                assertNotNull("${activity.simpleName}: West print still visible at mid-drag", bgAfterMid)
                assertNotNull("${activity.simpleName}: Fog Arch caption still visible at mid-drag", fgAfterMid)
                val bgDelta = bgStart - bgAfterMid!!.left
                val fgDelta = fgStart - fgAfterMid!!.left
                assertTrue("${activity.simpleName}: background must scroll left (bgDelta=$bgDelta)", bgDelta > 0)
                assertTrue(
                    "${activity.simpleName}: shorter background ($bgDelta) must move slower than captions ($fgDelta)",
                    bgDelta < fgDelta,
                )

                // Keep dragging until Old Wharf sits on the horizontal center line and assert East meets it there.
                val viewportCenter = gallery.width / 2
                dragUntilLabelCenteredHorizontally(foreground, "Old Wharf", viewportCenter)
                val eastPrint = findLabel(background, "East")
                val oldWharfCaption = findLabel(foreground, "Old Wharf")
                assertNotNull("${activity.simpleName}: East print must be visible at mid-strip", eastPrint)
                assertNotNull("${activity.simpleName}: Old Wharf caption must remain visible", oldWharfCaption)
                val eastCenter = (eastPrint!!.left + eastPrint.right) / 2
                val oldWharfCenter = (oldWharfCaption!!.left + oldWharfCaption.right) / 2
                assertTrue(
                    "${activity.simpleName}: Old Wharf ($oldWharfCenter) must sit at viewport center ($viewportCenter)",
                    abs(oldWharfCenter - viewportCenter) <= 1,
                )
                assertTrue(
                    "${activity.simpleName}: Alignment.CENTER must meet East ($eastCenter) and Old Wharf ($oldWharfCenter) at center",
                    abs(eastCenter - oldWharfCenter) <= 1,
                )
                val prematureLast = findLabel(foreground, "Tidal Reach")
                assertTrue(
                    "${activity.simpleName}: trailing end must not yet be reached at mid-strip",
                    prematureLast == null || prematureLast.right > gallery.width,
                )

                repeat(5) {
                    drag(foreground, dx = -260f, dy = 0f, steps = 10, durationMs = 600L)
                }
                val lastPrint = findLabel(background, "Estuary")
                val lastCaption = findLabel(foreground, "Tidal Reach")
                assertNotNull("${activity.simpleName}: last print Estuary must be visible at end", lastPrint)
                assertNotNull("${activity.simpleName}: last caption Tidal Reach must be visible at end", lastCaption)
                assertEquals(
                    "${activity.simpleName}: ENDS_TOGETHER must align trailing edges",
                    gallery.width,
                    lastCaption!!.right,
                )
                assertEquals(
                    "${activity.simpleName}: ENDS_TOGETHER must align background trailing edge",
                    gallery.width,
                    lastPrint!!.right,
                )

                // Resize viewport from 360dp to 480dp and assert tracks stay synchronized across resize.
                val root = screen.findViewById<ViewGroup>(android.R.id.content)
                root.measure(
                    View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
                )
                root.layout(0, 0, 480, 800)
                assertEquals(480, gallery.width)

                repeat(2) {
                    drag(foreground, dx = -200f, dy = 0f, steps = 10, durationMs = 500L)
                }
                val resizedLastPrint = findLabel(background, "Estuary")
                val resizedLastCaption = findLabel(foreground, "Tidal Reach")
                assertNotNull("${activity.simpleName}: Estuary must stay aligned after resize", resizedLastPrint)
                assertNotNull("${activity.simpleName}: Tidal Reach must stay aligned after resize", resizedLastCaption)
                assertEquals(480, resizedLastCaption!!.right)
                assertEquals(480, resizedLastPrint!!.right)

                // Scroll back to Old Wharf on the resized center line (240px) and assert East still meets it.
                val resizedCenter = gallery.width / 2
                dragUntilLabelCenteredHorizontally(foreground, "Old Wharf", resizedCenter, searchDirection = 1f)
                val resizedEast = findLabel(background, "East")
                val resizedOldWharf = findLabel(foreground, "Old Wharf")
                assertNotNull("${activity.simpleName}: East must be visible after resize", resizedEast)
                assertNotNull("${activity.simpleName}: Old Wharf must be visible after resize", resizedOldWharf)
                val resizedEastCenter = (resizedEast!!.left + resizedEast.right) / 2
                val resizedOldWharfCenter = (resizedOldWharf!!.left + resizedOldWharf.right) / 2
                assertTrue(
                    "${activity.simpleName}: Old Wharf ($resizedOldWharfCenter) must sit at resized center ($resizedCenter)",
                    abs(resizedOldWharfCenter - resizedCenter) <= 1,
                )
                assertTrue(
                    "${activity.simpleName}: tracks must stay synchronized at center after resize ($resizedEastCenter vs $resizedOldWharfCenter)",
                    abs(resizedEastCenter - resizedOldWharfCenter) <= 1,
                )
            }
        }
    }

    @Test
    fun scenesSwitchesBackgroundAtMidpointHandoff() {
        for (activity in listOf(ScenesActivity::class.java, ScenesJavaActivity::class.java)) {
            render(activity) { screen ->
                val background = prints(screen)
                val foreground = screen.findViewById<AdapterView<*>>(R.id.captions)

                assertEquals(1, background.childCount)
                assertEquals("West", (background.getChildAt(0) as TextView).text.toString())

                // Drag less than 0.5 of the 312px stride (still before midpoint handoff).
                drag(foreground, dx = -80f, dy = 0f, steps = 10, durationMs = 600L)
                assertEquals(1, background.childCount)
                assertEquals(
                    "${activity.simpleName}: must stay on scene 0 before 0.5 handoff",
                    "West",
                    (background.getChildAt(0) as TextView).text.toString(),
                )

                // Drag past the 0.5 midpoint between caption 0 and caption 1.
                drag(foreground, dx = -200f, dy = 0f, steps = 12, durationMs = 600L)
                assertEquals(1, background.childCount)
                assertEquals(
                    "${activity.simpleName}: must switch to scene 1 after 0.5 handoff",
                    "North",
                    (background.getChildAt(0) as TextView).text.toString(),
                )
            }
        }
    }

    @Test
    fun loopWrapsCoveDirectlyBehindPierAcrossSeam() {
        for (activity in listOf(LoopActivity::class.java, LoopJavaActivity::class.java)) {
            render(activity) { screen ->
                val cards = prints(screen)
                assertEquals(6, cards.count)
                val first = cards.getChildAt(0) as TextView
                val second = cards.getChildAt(1)
                assertEquals("Cove", first.text.toString())
                assertEquals(first.right + 8, second.left)

                // Total strip width is 6 * (176 + 8) = 1104px. Drag left until Pier and wrapped Cove share viewport.
                repeat(4) {
                    drag(cards, dx = -230f, dy = 0f, steps = 10, durationMs = 600L)
                }
                val pier = findLabel(cards, "Pier")
                val wrappedCove = findLabel(cards, "Cove")
                assertNotNull("${activity.simpleName}: Pier must be visible near seam", pier)
                assertNotNull("${activity.simpleName}: Cove must wrap into view after Pier", wrappedCove)
                assertEquals(
                    "${activity.simpleName}: Cove must follow Pier directly across the circular seam",
                    pier!!.right + 8,
                    wrappedCove!!.left,
                )
                assertTrue(
                    "${activity.simpleName}: real adapter indices cross seam (first > last)",
                    cards.firstVisiblePosition > cards.lastVisiblePosition,
                )
            }
        }
    }

    @Test
    fun snapCentersReleasedCardBetweenNeighbors() {
        for (activity in listOf(SnapActivity::class.java, SnapJavaActivity::class.java)) {
            render(activity) { screen ->
                val cards = prints(screen)
                val viewportCenter = cards.width / 2
                val initialCove = findLabel(cards, "Cove")
                assertNotNull(initialCove)
                val initialCenter = (initialCove!!.left + initialCove.right) / 2
                assertTrue(
                    "${activity.simpleName}: initial card must rest on center line",
                    abs(initialCenter - viewportCenter) <= 1,
                )

                // Drag past halfway between card 0 (Cove) and card 1 (Fog Arch), then release to settle.
                drag(cards, dx = -120f, dy = 0f, steps = 12, durationMs = 600L)
                settle()

                val fogArch = findLabel(cards, "Fog Arch")
                assertNotNull("${activity.simpleName}: Fog Arch must be visible after snap", fogArch)
                val settledCenter = (fogArch!!.left + fogArch.right) / 2
                assertTrue(
                    "${activity.simpleName}: Fog Arch must snap to center ($settledCenter vs $viewportCenter)",
                    abs(settledCenter - viewportCenter) <= 1,
                )
                assertNotNull("${activity.simpleName}: leading neighbor Cove stays visible", findLabel(cards, "Cove"))
                assertNotNull("${activity.simpleName}: trailing neighbor Haven stays visible", findLabel(cards, "Haven"))
            }
        }
    }

    @Test
    fun replacingThenStoppingAScrollFinishesEachRequestOnce() {
        for (activity in listOf(SnapActivity::class.java, SnapJavaActivity::class.java)) {
            render(activity) { screen ->
                val cards = screen.findViewById<ListView<*>>(R.id.prints)
                val original = ScrollReceipt()
                val replacement = ScrollReceipt()
                assertTrue(cards.smoothScrollToPosition(cards.count - 1, original))
                assertTrue(cards.smoothScrollToPosition(cards.count / 2, replacement))
                cards.stopScroll()

                Shadows.shadowOf(Looper.getMainLooper()).idle()
                assertEquals(activity.simpleName, listOf(Outcome.REPLACED), original.outcomes)
                assertEquals(activity.simpleName, listOf(Outcome.INTERRUPTED), replacement.outcomes)

                settle()
                assertEquals(activity.simpleName, 1, original.outcomes.size)
                assertEquals(activity.simpleName, 1, replacement.outcomes.size)
            }
        }
    }

    @Test
    fun pagingAdvancesExactlyOneCardPerFling() {
        for (activity in listOf(PagingActivity::class.java, PagingJavaActivity::class.java)) {
            render(activity) { screen ->
                val cards = prints(screen)
                val cove = findLabel(cards, "Cove")
                val fogInitial = findLabel(cards, "Fog Arch")
                assertNotNull(cove)
                assertNotNull(fogInitial)
                assertEquals(0, cove!!.top)
                assertEquals(cove.bottom + 8, fogInitial!!.top)

                // Fast upward fling that would jump several cards without viewPagerInterval=1.
                fling(cards, dx = 0f, dy = -200f, durationMs = 40L)
                settle()

                val fogSettled = findLabel(cards, "Fog Arch")
                assertNotNull("${activity.simpleName}: Fog Arch must be visible after first page", fogSettled)
                assertEquals(
                    "${activity.simpleName}: first page must settle Fog Arch at top edge",
                    0,
                    fogSettled!!.top,
                )

                fling(cards, dx = 0f, dy = -200f, durationMs = 40L)
                settle()

                val havenSettled = findLabel(cards, "Haven")
                assertNotNull("${activity.simpleName}: Haven must be visible after second page", havenSettled)
                assertEquals(
                    "${activity.simpleName}: second page must settle Haven at top edge",
                    0,
                    havenSettled!!.top,
                )
            }
        }
    }

    @Test
    fun mosaicGroup2StacksTwoUnitTilesAndRepeatsHero() {
        for (activity in listOf(MosaicActivity::class.java, MosaicJavaActivity::class.java)) {
            render(activity) { screen ->
                val tiles = prints(screen)
                assertEquals(12, tiles.count)

                val cove = findLabel(tiles, "Cove")
                val fogArch = findLabel(tiles, "Fog Arch")
                val haven = findLabel(tiles, "Haven")
                assertNotNull(cove)
                assertNotNull(fogArch)
                assertNotNull(haven)
                val heroWidth = cove!!.width
                val heroHeight = cove.height
                val unitWidth = fogArch!!.width
                val unitHeight = fogArch.height
                assertEquals(288, heroHeight)
                assertEquals(288, heroWidth)
                assertEquals(140, unitWidth)
                assertEquals(140, unitHeight)
                assertEquals(cove.top, fogArch.top)
                assertEquals(cove.right + 8, fogArch.left)
                assertEquals(cove.bottom, haven!!.bottom)
                assertEquals(fogArch.left, haven.left)

                // Scroll horizontally into Group 2 (Moss Bay + Ledge).
                repeat(2) {
                    drag(tiles, dx = -220f, dy = 0f, steps = 10, durationMs = 600L)
                }
                val mossBay = findLabel(tiles, "Moss Bay")
                val ledge = findLabel(tiles, "Ledge")
                assertNotNull("${activity.simpleName}: Moss Bay must enter viewport", mossBay)
                assertNotNull("${activity.simpleName}: Ledge must enter viewport", ledge)
                assertTrue(
                    "${activity.simpleName}: Group 2 tile width (${mossBay!!.width}) must match 1x1 unit (<=144)",
                    mossBay.width <= 144,
                )
                assertTrue(
                    "${activity.simpleName}: Group 2 tile height (${mossBay.height}) must match 1x1 unit (<=144)",
                    mossBay.height <= 144,
                )
                assertEquals(unitWidth, mossBay.width)
                assertEquals(unitHeight, mossBay.height)
                assertEquals(unitWidth, ledge!!.width)
                assertEquals(unitHeight, ledge.height)
                assertEquals(
                    "${activity.simpleName}: Group 2 pair must stack vertically in same column",
                    mossBay.left,
                    ledge.left,
                )
                assertEquals(
                    "${activity.simpleName}: Ledge must sit directly below Moss Bay",
                    mossBay.bottom + 8,
                    ledge.top,
                )

                // Scroll further into Group 3 repeat (Pier hero).
                repeat(2) {
                    drag(tiles, dx = -200f, dy = 0f, steps = 10, durationMs = 600L)
                }
                val pier = findLabel(tiles, "Pier")
                assertNotNull("${activity.simpleName}: Group 3 hero Pier must repeat into view", pier)
                assertEquals(
                    "${activity.simpleName}: Group 3 hero must repeat Group 1 hero width",
                    heroWidth,
                    pier!!.width,
                )
                assertEquals(
                    "${activity.simpleName}: Group 3 hero must repeat Group 1 hero height",
                    heroHeight,
                    pier.height,
                )
            }
        }
    }
}

private class ScrollReceipt : ScrollCompletion {
    val outcomes = mutableListOf<Outcome>()

    override fun onFinished(outcome: Outcome) {
        assertSame(Looper.getMainLooper(), Looper.myLooper())
        outcomes.add(outcome)
    }
}

private var nextEventTimeMs = 1000L

internal fun prints(activity: Activity): AdapterView<*> = activity.findViewById(R.id.prints)

internal fun findLabel(group: ViewGroup, label: String): TextView? {
    for (i in 0 until group.childCount) {
        val child = group.getChildAt(i)
        if (child is TextView && child.text.toString() == label) return child
    }
    return null
}

internal fun dragUntilLabelCenteredHorizontally(
    view: ViewGroup,
    label: String,
    targetCenter: Int,
    searchDirection: Float = -1f,
) {
    val startX = view.width / 2f
    val startY = view.height / 2f
    val downTime = nextEventTimeMs
    var currentX = startX
    var currentTime = downTime
    dispatch(view, downTime, currentTime, MotionEvent.ACTION_DOWN, startX, startY)
    for (step in 1..600) {
        val target = findLabel(view, label)
        if (target != null) {
            val center = (target.left + target.right) / 2
            val delta = targetCenter - center
            if (abs(delta) <= 1) break
            val move = if (abs(delta) > 16) (if (delta < 0) -16f else 16f) else delta.toFloat()
            currentX += move
        } else {
            currentX += 16f * searchDirection
        }
        currentTime += 16L
        dispatch(view, downTime, currentTime, MotionEvent.ACTION_MOVE, currentX, startY)
    }
    // Hold stationary across the velocity tracker window so release does not fling.
    repeat(5) {
        currentTime += 50L
        dispatch(view, downTime, currentTime, MotionEvent.ACTION_MOVE, currentX, startY)
    }
    currentTime += 16L
    dispatch(view, downTime, currentTime, MotionEvent.ACTION_UP, currentX, startY)
    nextEventTimeMs = currentTime + 100L
    Shadows.shadowOf(Looper.getMainLooper()).idle()
}

internal fun drag(
    view: View,
    dx: Float,
    dy: Float,
    steps: Int = 10,
    durationMs: Long = 500L,
) {
    val startX = view.width / 2f
    val startY = view.height / 2f
    val downTime = nextEventTimeMs
    val stepMs = (durationMs / steps).coerceAtLeast(16L)

    dispatch(view, downTime, downTime, MotionEvent.ACTION_DOWN, startX, startY)
    var currentTime = downTime
    for (step in 1..steps) {
        currentTime += stepMs
        val fraction = step.toFloat() / steps
        dispatch(
            view,
            downTime,
            currentTime,
            MotionEvent.ACTION_MOVE,
            startX + dx * fraction,
            startY + dy * fraction,
        )
    }
    // Hold stationary across the velocity tracker window so drag does not fling on release.
    repeat(5) {
        currentTime += 50L
        dispatch(view, downTime, currentTime, MotionEvent.ACTION_MOVE, startX + dx, startY + dy)
    }
    currentTime += 16L
    dispatch(view, downTime, currentTime, MotionEvent.ACTION_UP, startX + dx, startY + dy)
    nextEventTimeMs = currentTime + 100L
    Shadows.shadowOf(Looper.getMainLooper()).idle()
}

internal fun fling(view: View, dx: Float, dy: Float, durationMs: Long = 40L) {
    val startX = view.width / 2f
    val startY = view.height / 2f
    val downTime = nextEventTimeMs
    val steps = 4
    val stepMs = (durationMs / steps).coerceAtLeast(8L)
    dispatch(view, downTime, downTime, MotionEvent.ACTION_DOWN, startX, startY)
    var currentTime = downTime
    for (step in 1..steps) {
        currentTime += stepMs
        val fraction = step.toFloat() / steps
        dispatch(
            view,
            downTime,
            currentTime,
            MotionEvent.ACTION_MOVE,
            startX + dx * fraction,
            startY + dy * fraction,
        )
    }
    dispatch(view, downTime, currentTime, MotionEvent.ACTION_UP, startX + dx, startY + dy)
    nextEventTimeMs = currentTime + 100L
    Shadows.shadowOf(Looper.getMainLooper()).idle()
}

internal fun settle(frames: Int = 80, frameMs: Long = 16L) {
    val looper = Shadows.shadowOf(Looper.getMainLooper())
    repeat(frames) {
        looper.idleFor(Duration.ofMillis(frameMs))
    }
}

private fun dispatch(view: View, downTime: Long, eventTime: Long, action: Int, x: Float, y: Float) {
    val event = MotionEvent.obtain(downTime, eventTime, action, x, y, 0)
    try {
        view.dispatchTouchEvent(event)
    } finally {
        event.recycle()
    }
}

internal fun render(activity: Class<out Activity>, check: (Activity) -> Unit) {
    Robolectric.buildActivity(activity).use { controller ->
        val screen = controller.setup().get()
        val root = screen.findViewById<ViewGroup>(android.R.id.content)
        root.measure(
            View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
        )
        root.layout(0, 0, 360, 800)
        assertTrue(activity.name, prints(screen).childCount > 0)
        check(screen)
    }
}
