// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.coroutines

import android.app.Activity
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Adapter
import android.widget.FrameLayout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mobi.parchment.widget.adapterview.IncrementalAdapter
import mobi.parchment.widget.adapterview.ScrollCompletion.Outcome
import mobi.parchment.widget.adapterview.SnapAlignment
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView
import mobi.parchment.widget.adapterview.gridview.GridView
import mobi.parchment.widget.adapterview.listview.ListView
import mobi.parchment.widget.adapterview.masonrygridview.MasonryGridView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-mdpi")
@LooperMode(LooperMode.Mode.PAUSED)
internal class ScrollAwaitExtensionsTest {
    private lateinit var controller: ActivityController<Activity>
    private lateinit var root: FrameLayout
    private val scope = CoroutineScope(Dispatchers.Main.immediate)
    private val worker = Executors.newSingleThreadExecutor().asCoroutineDispatcher()

    @Before
    fun setUp() {
        controller = Robolectric.buildActivity(Activity::class.java).setup()
        root = FrameLayout(controller.get())
        controller.get().setContentView(root)
        shadowOf(Looper.getMainLooper()).idle()
    }

    @After
    fun tearDown() {
        scope.cancel()
        worker.close()
        controller.close()
    }

    @Test
    fun detachedListWithLaidOutCellsReturnsNullImmediatelyWithoutHanging() {
        val list = ListView<Adapter>(controller.get())
        val rows = StableRows(80)
        list.adapter = rows
        root.addView(list, 320, 320)
        layoutView(list)
        assertTrue(list.childCount > 0)

        root.removeView(list)
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(list.isAttachedToWindow)

        val positionRequest = scope.async { list.awaitSmoothScrollToPosition(40) }
        val itemRequest = scope.async { list.awaitSmoothScrollToItemId(rows.getItemId(40)) }
        assertTrue(positionRequest.isCompleted)
        assertTrue(itemRequest.isCompleted)
        assertNull(positionRequest.awaitWithTimeout())
        assertNull(itemRequest.awaitWithTimeout())
    }

    @Test
    fun listViewAwaitSmoothScrollToItemIdCompletesRejectsMissingAndCancelsCleanly() {
        val list = ListView<Adapter>(controller.get())
        val rows = StableRows(80)
        list.adapter = rows
        root.addView(list, 320, 320)
        layoutView(list)

        val completed = scope.async { list.awaitSmoothScrollToItemId(rows.getItemId(35), SnapAlignment(0.0, 0.0)) }
        finishAnimations()
        assertEquals(Outcome.COMPLETED, completed.awaitWithTimeout())

        val missing = scope.async { list.awaitSmoothScrollToItemId(-999L) }
        assertTrue(missing.isCompleted)
        assertNull(missing.awaitWithTimeout())

        val cancelledBeforeDispatch =
            runBlocking(worker) {
                val job =
                    scope.async(worker, start = CoroutineStart.UNDISPATCHED) {
                        list.awaitSmoothScrollToItemId(rows.getItemId(10))
                    }
                job.cancel()
                job
            }
        finishAnimations()
        runBlocking(worker) { withTimeout(5_000L) { cancelledBeforeDispatch.join() } }
        assertTrue(cancelledBeforeDispatch.isCancelled)

        val cancelledInFlight = scope.async { list.awaitSmoothScrollToItemId(rows.getItemId(60)) }
        assertFalse(cancelledInFlight.isCompleted)
        cancelledInFlight.cancel()
        assertTrue(cancelledInFlight.isCancelled)
        finishAnimations()
    }

    @Test
    fun gridViewAwaitSmoothScrollToItemIdCompletesAndRejectsDetachedOrMissing() {
        val grid = GridView<Adapter>(controller.get())
        val rows = StableRows(80)
        grid.setFixedLaneCount(2)
        grid.adapter = rows
        root.addView(grid, 320, 320)
        layoutView(grid)

        val completed = scope.async { grid.awaitSmoothScrollToItemId(rows.getItemId(30), SnapAlignment(0.0, 0.0)) }
        finishAnimations()
        assertEquals(Outcome.COMPLETED, completed.awaitWithTimeout())

        val missing = scope.async { grid.awaitSmoothScrollToItemId(-1L) }
        assertTrue(missing.isCompleted)
        assertNull(missing.awaitWithTimeout())

        root.removeView(grid)
        shadowOf(Looper.getMainLooper()).idle()
        val detached = scope.async { grid.awaitSmoothScrollToItemId(rows.getItemId(10)) }
        assertTrue(detached.isCompleted)
        assertNull(detached.awaitWithTimeout())
    }

    @Test
    fun gridPatternViewAwaitSmoothScrollToItemIdCompletesAndRejectsDetachedOrMissing() {
        val pattern = GridPatternView<Adapter>(controller.get())
        val rows = StableRows(80)
        pattern.add(
            listOf(
                GridPatternItemDefinition(0, 0, 1, 1),
                GridPatternItemDefinition(0, 1, 1, 1),
            ),
        )
        pattern.adapter = rows
        root.addView(pattern, 320, 320)
        layoutView(pattern)

        val completed = scope.async { pattern.awaitSmoothScrollToItemId(rows.getItemId(24), SnapAlignment(0.0, 0.0)) }
        finishAnimations()
        assertEquals(Outcome.COMPLETED, completed.awaitWithTimeout())

        val missing = scope.async { pattern.awaitSmoothScrollToItemId(-1L) }
        assertTrue(missing.isCompleted)
        assertNull(missing.awaitWithTimeout())

        root.removeView(pattern)
        shadowOf(Looper.getMainLooper()).idle()
        val detached = scope.async { pattern.awaitSmoothScrollToItemId(rows.getItemId(5)) }
        assertTrue(detached.isCompleted)
        assertNull(detached.awaitWithTimeout())
    }

    @Test
    fun awaitSmoothScrollToPositionWithAlignmentSupportsListGridPatternAndNullFallback() {
        val list = ListView<Adapter>(controller.get())
        list.adapter = StableRows(80)
        root.addView(list, 320, 320)
        layoutView(list)

        val listAligned = scope.async { list.awaitSmoothScrollToPosition(35, SnapAlignment.START) }
        finishAnimations()
        assertEquals(Outcome.COMPLETED, listAligned.awaitWithTimeout())

        val listNullAlign = scope.async { list.awaitSmoothScrollToPosition(10, null) }
        finishAnimations()
        assertEquals(Outcome.COMPLETED, listNullAlign.awaitWithTimeout())

        val unstableList = ListView<Adapter>(controller.get())
        unstableList.adapter = UnstableRows(40)
        root.addView(unstableList, 320, 320)
        layoutView(unstableList)

        val unstableAligned = scope.async { unstableList.awaitSmoothScrollToPosition(15, SnapAlignment.CENTER) }
        assertTrue(unstableAligned.isCompleted)
        assertNull(unstableAligned.awaitWithTimeout())

        val unstableUnaligned = scope.async { unstableList.awaitSmoothScrollToPosition(15, null) }
        finishAnimations()
        assertEquals(Outcome.COMPLETED, unstableUnaligned.awaitWithTimeout())

        val grid = GridView<Adapter>(controller.get())
        grid.setFixedLaneCount(2)
        grid.adapter = StableRows(80)
        root.addView(grid, 320, 320)
        layoutView(grid)
        val gridAligned = scope.async { grid.awaitSmoothScrollToPosition(30, SnapAlignment.START) }
        finishAnimations()
        assertEquals(Outcome.COMPLETED, gridAligned.awaitWithTimeout())

        val pattern = GridPatternView<Adapter>(controller.get())
        pattern.add(
            listOf(
                GridPatternItemDefinition(0, 0, 1, 1),
                GridPatternItemDefinition(0, 1, 1, 1),
            ),
        )
        pattern.adapter = StableRows(80)
        root.addView(pattern, 320, 320)
        layoutView(pattern)
        val patternAligned = scope.async { pattern.awaitSmoothScrollToPosition(24, SnapAlignment.START) }
        finishAnimations()
        assertEquals(Outcome.COMPLETED, patternAligned.awaitWithTimeout())

        val masonry = MasonryGridView<Adapter>(controller.get())
        masonry.setFixedLaneCount(2)
        masonry.adapter = StableRows(40)
        root.addView(masonry, 320, 320)
        layoutView(masonry)
        val masonryAligned = scope.async { masonry.awaitSmoothScrollToPosition(10, SnapAlignment.START) }
        assertTrue(masonryAligned.isCompleted)
        assertNull(masonryAligned.awaitWithTimeout())
        val masonryNullAlign = scope.async { masonry.awaitSmoothScrollToPosition(10, null) }
        finishAnimations()
        assertEquals(Outcome.COMPLETED, masonryNullAlign.awaitWithTimeout())
    }

    private fun layoutView(view: View) {
        val exact = View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY)
        view.measure(exact, exact)
        view.layout(0, 0, 320, 320)
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun finishAnimations() {
        shadowOf(Looper.getMainLooper()).idleFor(4L, TimeUnit.SECONDS)
    }

    private fun Deferred<Outcome?>.awaitWithTimeout(): Outcome? =
        runBlocking(worker) {
            withTimeout(5_000L) { await() }
        }
}

private class StableRows(
    private val count: Int,
) : IncrementalAdapter() {
    override fun getCount(): Int = count

    override fun hasStableIds(): Boolean = true

    override fun getItem(position: Int): Long = 1_000L + position

    override fun getItemId(position: Int): Long = 1_000L + position

    override fun getView(
        position: Int,
        convertView: View?,
        parent: ViewGroup,
    ): View = convertView ?: View(parent.context).apply { layoutParams = ViewGroup.LayoutParams(100, 100) }
}

private class UnstableRows(
    private val count: Int,
) : IncrementalAdapter() {
    override fun getCount(): Int = count

    override fun hasStableIds(): Boolean = false

    override fun getItem(position: Int): Int = position

    override fun getItemId(position: Int): Long = position.toLong()

    override fun getView(
        position: Int,
        convertView: View?,
        parent: ViewGroup,
    ): View = convertView ?: View(parent.context).apply { layoutParams = ViewGroup.LayoutParams(100, 100) }
}
