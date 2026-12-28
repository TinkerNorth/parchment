// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.os.Bundle
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.Adapter
import android.widget.AdapterView
import android.widget.BaseAdapter
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.ViewConfigurationCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ActivityScenario.ActivityAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import mobi.parchment.compose.library.R
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.listview.ListView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

private const val LIFECYCLE_SHELF_ID = 1L
private const val INITIAL_PRINT_COUNT = 40
private const val PREPENDED_PRINT_COUNT = 41
private const val CARD_WIDTH_PX = 160
private const val TIMEOUT_SECONDS = 8L

@RunWith(AndroidJUnit4::class)
class StatefulShelfTest {
    @Test fun switchedAndRecreatedShelvesRetainTheirOwnSelectionAndPixel() {
        ActivityScenario.launch(ShelfConsumerActivity::class.java).use { scenario ->
            val initial = awaitFrame(scenario, 1000L, null)
            scenario.onActivity(::selectPrint)
            val reading = awaitFrame(scenario, 1000L, 1018L)
            assertEquals(1017L, reading.leadingId)
            assertEquals(-24, reading.left)

            scenario.onActivity(ShelfConsumerActivity::selectSecondShelf)
            val second = awaitFrame(scenario, 2000L, null)
            assertSame(initial.host, second.host)
            scenario.onActivity(::selectDifferentPrint)
            val secondReading = awaitFrame(scenario, 2000L, 2027L)
            assertEquals(2026L, secondReading.leadingId)
            assertEquals(-41, secondReading.left)

            scenario.onActivity(ShelfConsumerActivity::selectFirstShelf)
            val restored = awaitFrame(scenario, 1000L, 1018L)
            assertSame(reading.host, restored.host)
            assertEquals(reading.leadingId, restored.leadingId)
            assertEquals(reading.left, restored.left)

            scenario.recreate()
            val recreated = awaitFrame(scenario, 1000L, 1018L)
            assertNotSame(reading.host, recreated.host)
            assertEquals(reading.leadingId, recreated.leadingId)
            assertEquals(reading.left, recreated.left)

            scenario.onActivity(ShelfConsumerActivity::selectSecondShelf)
            val secondRestored = awaitFrame(scenario, 2000L, 2027L)
            assertEquals(secondReading.leadingId, secondRestored.leadingId)
            assertEquals(secondReading.left, secondRestored.left)
        }
    }

    @Test fun removingTheShelfReleasesTheAdapterAndRestoresItsHistoryOnReturn() {
        ActivityScenario.launch(ShelfConsumerActivity::class.java).use { scenario ->
            val first = awaitFrame(scenario, 1000L, null)
            scenario.onActivity(::selectPrint)
            val reading = awaitFrame(scenario, 1000L, 1018L)
            val removal = Removal(first.host)
            scenario.onActivity(removal)
            assertTrue(
                "Compose detached the removed Android view",
                removal.detached.await(TIMEOUT_SECONDS, TimeUnit.SECONDS),
            )
            scenario.onActivity(removal::verifyReleasedAndShowShelf)
            val returned = awaitFrame(scenario, 1000L, 1018L)
            assertNotSame(first.host, returned.host)
            assertEquals(reading.leadingId, returned.leadingId)
            assertEquals(reading.left, returned.left)
        }
    }

    @Test fun deactivatedShelfReusesTheViewAndRestoresItsReadingPosition() {
        ActivityScenario.launch(ShelfConsumerActivity::class.java).use { scenario ->
            val reading = deactivateWhileReading(scenario)
            scenario.onActivity(ShelfConsumerActivity::activateShelf)
            val resumed = awaitFrame(scenario, 1000L, 1018L)
            assertSame(reading.host, resumed.host)
            assertEquals(reading.leadingId, resumed.leadingId)
            assertEquals(reading.left, resumed.left)
        }
    }

    @Test fun releasingADeactivatedShelfNeedsNoInterveningBind() {
        ActivityScenario.launch(ShelfConsumerActivity::class.java).use { scenario ->
            val reading = deactivateWhileReading(scenario)
            val removal = Removal(reading.host)
            scenario.onActivity(removal::discard)
            assertTrue("Compose removed the inactive shelf", removal.hidden.await(TIMEOUT_SECONDS, TimeUnit.SECONDS))
            scenario.onActivity(removal::verifyReleasedAndShowShelf)
            val returned = awaitFrame(scenario, 1000L, 1018L)
            assertNotSame(reading.host, returned.host)
            assertEquals(reading.leadingId, returned.leadingId)
            assertEquals(reading.left, returned.left)
        }
    }

    @Test fun prependingShiftsStableIdsAndSurvivesActivityRecreation() {
        ActivityScenario.launch(StatefulShelfLifecycleActivity::class.java).use { scenario ->
            val edited = prependWhileReading(scenario)
            scenario.recreate()
            val restored = awaitLifecycleFrame(scenario, PREPENDED_PRINT_COUNT, 18L, 19L)
            scenario.onActivity(edited::verifyReleased)
            assertNotSame(edited.host, restored.host)
            edited.verifyRestored(restored)

            scenario.onActivity { screen ->
                val shelf = requireNotNull(screen.shelf())
                assertSame(restored.host, shelf)
                shelf.scrollToPosition(0)
            }
            val start = awaitLifecycleFrame(scenario, PREPENDED_PRINT_COUNT, 0L, null)
            assertEquals(Card(0, 0L), start.leading)
        }
    }

    @Test fun hidingAndRecreatingWhileHiddenPreservesScrollOffsetAndSelection() {
        ActivityScenario.launch(StatefulShelfLifecycleActivity::class.java).use { scenario ->
            val edited = prependWhileReading(scenario)
            hideLifecycleShelf(scenario, edited)

            scenario.onActivity(StatefulShelfLifecycleActivity::showShelf)
            val shown = awaitLifecycleFrame(scenario, PREPENDED_PRINT_COUNT, 18L, 19L)
            assertSame(edited.adapter, shown.adapter)
            edited.verifyRestored(shown)

            hideLifecycleShelf(scenario, shown)
            scenario.recreate()
            awaitLifecycleState(scenario, StatefulShelfLifecycleActivity::isHidden, "hidden after recreation")

            scenario.onActivity(StatefulShelfLifecycleActivity::showShelf)
            val restored = awaitLifecycleFrame(scenario, PREPENDED_PRINT_COUNT, 18L, 19L)
            assertNotSame(shown.host, restored.host)
            edited.verifyRestored(restored)
        }
    }

    @Test fun forgettingShelfAndRecreatingResetsToFreshState() {
        ActivityScenario.launch(StatefulShelfLifecycleActivity::class.java).use { scenario ->
            val edited = prependWhileReading(scenario)
            hideLifecycleShelf(scenario, edited)

            scenario.onActivity(StatefulShelfLifecycleActivity::forgetAndRemoveShelf)
            awaitLifecycleState(scenario, StatefulShelfLifecycleActivity::isRemoved, "removed before recreation")
            scenario.recreate()
            awaitLifecycleState(scenario, StatefulShelfLifecycleActivity::isRemoved, "removed after recreation")

            scenario.onActivity(StatefulShelfLifecycleActivity::showShelf)
            val fresh = awaitLifecycleFrame(scenario, INITIAL_PRINT_COUNT, 1L, null)
            assertNotSame(edited.host, fresh.host)
            assertNotSame(edited.adapter, fresh.adapter)
            assertEquals(INITIAL_PRINT_COUNT, fresh.count)
            assertEquals(Card(0, 1L), fresh.leading)
            assertEquals(0, fresh.left)
            assertEquals(Card(AdapterView.INVALID_POSITION, AdapterView.INVALID_ROW_ID), fresh.selected)
        }
    }

    private fun deactivateWhileReading(scenario: ActivityScenario<ShelfConsumerActivity>): Reading {
        val first = awaitFrame(scenario, 1000L, null)
        scenario.onActivity(::selectPrint)
        val reading = awaitFrame(scenario, 1000L, 1018L)
        val removal = Removal(first.host, ShelfConsumerActivity::deactivateShelf)
        scenario.onActivity(removal)
        assertTrue("Compose detached the inactive shelf", removal.detached.await(TIMEOUT_SECONDS, TimeUnit.SECONDS))
        scenario.onActivity(removal::verifyReset)
        return reading
    }

    private fun prependWhileReading(scenario: ActivityScenario<StatefulShelfLifecycleActivity>): LifecycleReading {
        val initial = awaitLifecycleFrame(scenario, INITIAL_PRINT_COUNT, 1L, null)
        assertEquals(Card(0, 1L), initial.leading)
        assertEquals(0, initial.left)
        assertEquals(Card(AdapterView.INVALID_POSITION, AdapterView.INVALID_ROW_ID), initial.selected)

        scenario.onActivity { screen ->
            val shelf = requireNotNull(screen.shelf())
            assertSame(initial.host, shelf)
            assertTrue(shelf.adapter.hasStableIds())
            val width = shelf.getChildAt(0).width
            val distance = 17 * width + 24
            assertEquals(distance, shelf.scrollByPixels(distance))
            shelf.setSelection(18)
        }
        val reading = awaitLifecycleFrame(scenario, INITIAL_PRINT_COUNT, 18L, 19L)
        assertEquals(Card(17, 18L), reading.leading)
        assertEquals(-24, reading.left)
        assertEquals(Card(18, 19L), reading.selected)

        scenario.onActivity(StatefulShelfLifecycleActivity::prependItem)
        val edited = awaitLifecycleFrame(scenario, PREPENDED_PRINT_COUNT, 18L, 19L)
        assertSame(reading.adapter, edited.adapter)
        assertEquals(Card(18, 18L), edited.leading)
        assertEquals(-24, edited.left)
        assertEquals(Card(19, 19L), edited.selected)
        return edited
    }

    private fun hideLifecycleShelf(
        scenario: ActivityScenario<StatefulShelfLifecycleActivity>,
        reading: LifecycleReading,
    ) {
        val removal = LifecycleHide(reading.host)
        scenario.onActivity(removal)
        assertTrue("Compose detached the hidden shelf", removal.detached.await(TIMEOUT_SECONDS, TimeUnit.SECONDS))
        scenario.onActivity(reading::verifyReleased)
    }

    private fun awaitLifecycleFrame(
        scenario: ActivityScenario<StatefulShelfLifecycleActivity>,
        expectedCount: Int,
        expectedLeadingId: Long,
        expectedSelectionId: Long?,
    ): LifecycleReading {
        val frame = LifecycleFrame(expectedCount, expectedLeadingId, expectedSelectionId)
        scenario.onActivity(frame)
        val placed = frame.drawn.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        assertTrue(
            "Expected count=$expectedCount leading=$expectedLeadingId selection=$expectedSelectionId. " +
                "Last pre-draw ${frame.observed}",
            placed,
        )
        return requireNotNull(frame.reading)
    }

    private fun awaitLifecycleState(
        scenario: ActivityScenario<StatefulShelfLifecycleActivity>,
        predicate: (StatefulShelfLifecycleActivity) -> Boolean,
        description: String,
    ) {
        val waiter = LifecycleStateWaiter(predicate)
        scenario.onActivity(waiter)
        assertTrue("Expected shelf $description", waiter.ready.await(TIMEOUT_SECONDS, TimeUnit.SECONDS))
    }

    private class Removal(
        private val shelf: ListView<Adapter>,
        private val remove: (ShelfConsumerActivity) -> Unit = ShelfConsumerActivity::hideShelf,
    ) : ActivityAction<ShelfConsumerActivity>,
        View.OnAttachStateChangeListener {
        val detached = CountDownLatch(1)
        lateinit var hidden: CountDownLatch

        override fun perform(activity: ShelfConsumerActivity) {
            shelf.addOnAttachStateChangeListener(this)
            remove(activity)
        }

        override fun onViewAttachedToWindow(view: View) = Unit

        override fun onViewDetachedFromWindow(view: View) {
            view.removeOnAttachStateChangeListener(this)
            detached.countDown()
        }

        fun verifyReset(activity: ShelfConsumerActivity) {
            assertNull(activity.findViewById<View>(R.id.compose_shelf))
            assertNull(shelf.adapter)
        }

        fun discard(activity: ShelfConsumerActivity) {
            hidden = activity.hidden
            activity.hideShelf()
        }

        fun verifyReleasedAndShowShelf(activity: ShelfConsumerActivity) {
            assertNull(shelf.adapter)
            activity.activateShelf()
            activity.showShelf()
        }
    }

    private class LifecycleHide(
        private val shelf: ListView<Adapter>,
    ) : ActivityAction<StatefulShelfLifecycleActivity>,
        View.OnAttachStateChangeListener {
        val detached = CountDownLatch(1)

        override fun perform(activity: StatefulShelfLifecycleActivity) {
            shelf.addOnAttachStateChangeListener(this)
            activity.hideShelf()
        }

        override fun onViewAttachedToWindow(view: View) = Unit

        override fun onViewDetachedFromWindow(view: View) {
            view.removeOnAttachStateChangeListener(this)
            detached.countDown()
        }
    }

    private class LifecycleStateWaiter(
        private val predicate: (StatefulShelfLifecycleActivity) -> Boolean,
    ) : ActivityAction<StatefulShelfLifecycleActivity>,
        ViewTreeObserver.OnPreDrawListener {
        val ready = CountDownLatch(1)
        private lateinit var screen: StatefulShelfLifecycleActivity
        private lateinit var root: View

        override fun perform(activity: StatefulShelfLifecycleActivity) {
            screen = activity
            root = activity.window.decorView
            if (predicate(activity)) {
                ready.countDown()
            } else {
                root.viewTreeObserver.addOnPreDrawListener(this)
                root.invalidate()
            }
        }

        override fun onPreDraw(): Boolean {
            if (predicate(screen)) {
                root.viewTreeObserver.removeOnPreDrawListener(this)
                ready.countDown()
            } else {
                root.postInvalidateOnAnimation()
            }
            return true
        }
    }

    private fun selectPrint(screen: ShelfConsumerActivity) = readCard(screen, 18, 24)

    private fun selectDifferentPrint(screen: ShelfConsumerActivity) = readCard(screen, 27, 41)

    private fun readCard(
        screen: ShelfConsumerActivity,
        position: Int,
        inset: Int,
    ) {
        val shelf = screen.shelf()
        val distance = (position - 1) * shelf.getChildAt(0).width + inset
        val factor =
            ViewConfigurationCompat.getScaledHorizontalScrollFactor(
                ViewConfiguration.get(screen),
                screen,
            )
        val properties = MotionEvent.PointerProperties()
        properties.id = 0
        properties.toolType = MotionEvent.TOOL_TYPE_MOUSE
        val coords = MotionEvent.PointerCoords()
        coords.setAxisValue(MotionEvent.AXIS_HSCROLL, (distance + 0.5f) / factor)
        val time = SystemClock.uptimeMillis()
        val event =
            MotionEvent.obtain(
                time,
                time,
                MotionEvent.ACTION_SCROLL,
                1,
                arrayOf(properties),
                arrayOf(coords),
                0,
                0,
                1f,
                1f,
                1,
                0,
                InputDevice.SOURCE_MOUSE,
                0,
            )
        try {
            assertTrue(shelf.dispatchGenericMotionEvent(event))
            shelf.setSelection(position)
        } finally {
            event.recycle()
        }
    }

    private fun awaitFrame(
        scenario: ActivityScenario<ShelfConsumerActivity>,
        firstId: Long,
        selection: Long?,
    ): Reading {
        val frame = Frame(firstId, selection)
        scenario.onActivity(frame)
        val placed = frame.drawn.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        assertTrue("Expected shelf $firstId selection $selection. Last pre-draw ${frame.observed}", placed)
        return requireNotNull(frame.reading)
    }

    private data class Reading(
        val host: ListView<Adapter>,
        val leadingId: Long,
        val left: Int,
    )

    private data class Card(
        val position: Int,
        val id: Long,
    )

    private class LifecycleReading(
        val host: ListView<Adapter>,
        val count: Int,
        val leading: Card,
        val left: Int,
        val selected: Card,
    ) {
        val adapter: Adapter = requireNotNull(host.adapter)

        fun verifyRestored(restored: LifecycleReading) {
            assertEquals(count, restored.count)
            assertEquals(leading, restored.leading)
            assertEquals(left, restored.left)
            assertEquals(selected, restored.selected)
        }

        fun verifyReleased(screen: StatefulShelfLifecycleActivity) {
            assertNotSame(host, screen.shelf())
            assertFalse(host.isAttachedToWindow)
            assertNull(host.adapter)
        }
    }

    private class Frame(
        private val firstId: Long,
        private val selection: Long?,
    ) : ActivityAction<ShelfConsumerActivity>,
        ViewTreeObserver.OnPreDrawListener {
        val drawn = CountDownLatch(1)
        var reading: Reading? = null

        @Volatile var observed: String = "none"
        private lateinit var root: View

        override fun perform(activity: ShelfConsumerActivity) {
            root = activity.window.decorView
            root.viewTreeObserver.addOnPreDrawListener(this)
            root.invalidate()
        }

        override fun onPreDraw(): Boolean {
            val shelf = root.findViewById<ListView<Adapter>>(R.id.compose_shelf) ?: return true
            val shelfId = shelf.adapter?.getItemId(0)
            val selectedId = shelf.selectedItemId
            observed = "shelf=$shelfId selected=$selectedId " +
                "children=${shelf.childCount} size=${shelf.width}x${shelf.height}"
            val expectedShelf = shelfId == firstId
            val expectedSelection = selection == null || selectedId == selection
            if (expectedShelf && expectedSelection) recordFirstVisibleCard(shelf)
            return true
        }

        private fun recordFirstVisibleCard(shelf: ListView<Adapter>) {
            for (index in 0 until shelf.childCount) {
                val card = shelf.getChildAt(index)
                if (card.right > 0 && card.left < shelf.width) {
                    val position = shelf.getPositionForView(card)
                    reading = Reading(shelf, shelf.getItemIdAtPosition(position), card.left)
                    root.viewTreeObserver.removeOnPreDrawListener(this)
                    drawn.countDown()
                    return
                }
            }
        }
    }

    private class LifecycleFrame(
        private val expectedCount: Int,
        private val expectedLeadingId: Long,
        private val expectedSelectionId: Long?,
    ) : ActivityAction<StatefulShelfLifecycleActivity>,
        ViewTreeObserver.OnPreDrawListener {
        val drawn = CountDownLatch(1)
        var reading: LifecycleReading? = null

        @Volatile var observed: String = "none"
        private lateinit var root: View

        override fun perform(activity: StatefulShelfLifecycleActivity) {
            root = activity.window.decorView
            root.viewTreeObserver.addOnPreDrawListener(this)
            root.invalidate()
        }

        override fun onPreDraw(): Boolean {
            val shelf = root.findViewById<ListView<Adapter>>(R.id.compose_shelf)
            if (shelf != null && shelf.isShown && !shelf.isLayoutRequested) {
                val count = shelf.count
                val selectedId = shelf.selectedItemId
                observed = "count=$count selected=$selectedId children=${shelf.childCount}"
                val selectionMatches = expectedSelectionId == null || selectedId == expectedSelectionId
                if (count == expectedCount && selectionMatches) {
                    recordFirstVisibleCard(shelf)
                }
            }
            if (reading == null) {
                root.postInvalidateOnAnimation()
            }
            return true
        }

        private fun recordFirstVisibleCard(shelf: ListView<Adapter>) {
            for (index in 0 until shelf.childCount) {
                val card = shelf.getChildAt(index)
                if (card.right > 0 && card.left < shelf.width) {
                    val position = shelf.getPositionForView(card)
                    val leadingId = shelf.getItemIdAtPosition(position)
                    observed = "count=${shelf.count} leading=$leadingId selected=${shelf.selectedItemId}"
                    if (leadingId == expectedLeadingId) {
                        reading =
                            LifecycleReading(
                                host = shelf,
                                count = shelf.count,
                                leading = Card(position, leadingId),
                                left = card.left,
                                selected = Card(shelf.selectedItemPosition, shelf.selectedItemId),
                            )
                        root.viewTreeObserver.removeOnPreDrawListener(this)
                        drawn.countDown()
                    }
                    return
                }
            }
        }
    }
}

class StatefulShelfLifecycleActivity : ComponentActivity() {
    private var store: ShelfStateStore? = null
    private var visibleState: MutableState<Boolean>? = null
    private var prependedState: MutableState<Boolean>? = null
    private var removedState: MutableState<Boolean>? = null
    private var adapter: PrependableShelfAdapter? = null
    private var isComposed: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val host = ComposeView(this)
        host.id = android.R.id.widget_frame
        host.setContent { LifecycleShelf() }
        setContentView(host)
    }

    @Composable
    private fun LifecycleShelf() {
        val shelfStore = rememberShelfStateStore()
        val visible = rememberSaveable { mutableStateOf(true) }
        val prepended = rememberSaveable { mutableStateOf(false) }
        val removed = rememberSaveable { mutableStateOf(false) }
        val cards =
            remember(removed.value) {
                if (removed.value) null else PrependableShelfAdapter(prepended.value)
            }
        SideEffect {
            store = shelfStore
            visibleState = visible
            prependedState = prepended
            removedState = removed
            adapter = cards
            isComposed = true
        }
        if (visible.value && cards != null) {
            ParchmentShelf(shelfId = LIFECYCLE_SHELF_ID, adapter = cards, state = shelfStore)
        }
    }

    fun prependItem() {
        requireNotNull(prependedState).value = true
        requireNotNull(adapter).prepend()
    }

    fun hideShelf() {
        requireNotNull(visibleState).value = false
    }

    fun showShelf() {
        requireNotNull(removedState).value = false
        requireNotNull(visibleState).value = true
    }

    fun forgetAndRemoveShelf() {
        requireNotNull(store).forget(LIFECYCLE_SHELF_ID)
        requireNotNull(prependedState).value = false
        requireNotNull(visibleState).value = false
        requireNotNull(removedState).value = true
    }

    fun isHidden(): Boolean = isComposed && visibleState?.value == false && shelf() == null

    fun isRemoved(): Boolean = isHidden() && removedState?.value == true && adapter == null

    fun shelf(): ListView<Adapter>? = findViewById(R.id.compose_shelf)
}

private class PrependableShelfAdapter(
    prepended: Boolean,
) : BaseAdapter() {
    private var start: Int = if (prepended) 0 else 1

    fun prepend() {
        start = 0
        notifyDataSetChanged()
    }

    override fun getCount(): Int = PREPENDED_PRINT_COUNT - start

    override fun hasStableIds(): Boolean = true

    override fun getItemId(position: Int): Long = (start + position).toLong()

    override fun getItem(position: Int): Long = getItemId(position)

    override fun getView(
        position: Int,
        convertView: View?,
        parent: ViewGroup,
    ): View {
        val card = convertView as? TextView ?: TextView(parent.context)
        card.layoutParams = ViewGroup.LayoutParams(CARD_WIDTH_PX, ViewGroup.LayoutParams.MATCH_PARENT)
        card.text = String.format(Locale.getDefault(), "%d", getItemId(position))
        return card
    }
}
