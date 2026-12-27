// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.coroutines

import android.app.Activity
import android.content.Context
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Adapter
import android.widget.FrameLayout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mobi.parchment.widget.adapterview.IncrementalAdapter
import mobi.parchment.widget.adapterview.listview.ListView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-mdpi")
@LooperMode(LooperMode.Mode.PAUSED)
internal class CheckedItemsFlowTest {
    private lateinit var controller: ActivityController<Activity>
    private lateinit var host: TrackedCheckedList
    private val scope = CoroutineScope(Dispatchers.Main.immediate)
    private val worker = Executors.newSingleThreadExecutor().asCoroutineDispatcher()

    @Before
    fun setUp() {
        controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        host = TrackedCheckedList(activity)
        host.adapter = CheckedRows(20)
        val root = FrameLayout(activity)
        activity.setContentView(root)
        root.addView(host, 240, 240)
        val exact = View.MeasureSpec.makeMeasureSpec(240, View.MeasureSpec.EXACTLY)
        host.measure(exact, exact)
        host.layout(0, 0, 240, 240)
        drain()
    }

    @After
    fun tearDown() {
        scope.cancel()
        drain()
        worker.close()
        controller.close()
    }

    @Test
    fun checkedItemIdsEmitsInitialAndUpdatesAndClearsListenerOnCancel() {
        val emissions = mutableListOf<List<Long>>()
        val job = scope.launch { host.checkedItemIds().collect(emissions::add) }
        drain()

        assertNotNull(host.installedListener)
        assertEquals(listOf(emptyList<Long>()), emissions)

        host.isMultiSelectEnabled = true
        host.setItemChecked(1, true)
        host.setItemChecked(3, true)
        drain()
        assertEquals(listOf(emptyList(), listOf(101L), listOf(101L, 103L)), emissions)

        host.clearChoices()
        drain()
        assertEquals(emptyList<Long>(), emissions.last())

        host.restoreCheckedItemIds(longArrayOf(102L, 999L))
        drain()
        assertEquals(listOf(102L), emissions.last())

        host.isMultiSelectEnabled = false
        drain()
        assertEquals(emptyList<Long>(), emissions.last())

        job.cancel()
        drain()
        assertNull(host.installedListener)

        val countAfterCancel = emissions.size
        host.isMultiSelectEnabled = true
        host.setItemChecked(5, true)
        drain()
        assertEquals(countAfterCancel, emissions.size)

        val resumed = mutableListOf<List<Long>>()
        val resumedJob = scope.launch { host.checkedItemIds().collect(resumed::add) }
        drain()
        assertEquals(listOf(listOf(105L)), resumed)
        resumedJob.cancel()
        drain()
        assertNull(host.installedListener)
    }

    @Test
    fun concurrentCollectorsShareListenerUntilLastCancels() {
        val first = mutableListOf<List<Long>>()
        val second = mutableListOf<List<Long>>()
        val firstJob = scope.launch { host.checkedItemIds().collect(first::add) }
        val secondJob = scope.launch { host.checkedItemIds().collect(second::add) }
        drain()

        assertEquals(1, host.installCount)
        host.isMultiSelectEnabled = true
        host.setItemChecked(0, true)
        drain()
        assertEquals(listOf(emptyList(), listOf(100L)), first)
        assertEquals(first, second)

        firstJob.cancel()
        drain()
        assertNotNull(host.installedListener)

        host.setItemChecked(2, true)
        drain()
        assertEquals(2, first.size)
        assertEquals(listOf(emptyList(), listOf(100L), listOf(100L, 102L)), second)

        secondJob.cancel()
        drain()
        assertNull(host.installedListener)
    }

    @Test
    fun offMainCancellationBeforeDispatchNeverInstallsListener() {
        val job =
            runBlocking(worker) {
                val started =
                    scope.launch(worker, start = CoroutineStart.UNDISPATCHED) {
                        host.checkedItemIds().collect {}
                    }
                started.cancel()
                started
            }
        drain()
        runBlocking(worker) { withTimeout(5_000L) { job.join() } }
        assertEquals(0, host.installCount)
        assertNull(host.installedListener)
    }

    private fun drain() {
        shadowOf(Looper.getMainLooper()).idle()
    }
}

private class TrackedCheckedList(
    context: Context,
) : ListView<Adapter>(context) {
    var installedListener: OnCheckedItemsChangedListener? = null
        private set
    var installCount = 0
        private set

    override fun setOnCheckedItemsChangedListener(listener: OnCheckedItemsChangedListener?) {
        if (listener != null) installCount++
        installedListener = listener
        super.setOnCheckedItemsChangedListener(listener)
    }
}

private class CheckedRows(
    private val count: Int,
) : IncrementalAdapter() {
    override fun getCount(): Int = count

    override fun hasStableIds(): Boolean = true

    override fun getItem(position: Int): Long = 100L + position

    override fun getItemId(position: Int): Long = 100L + position

    override fun getView(
        position: Int,
        convertView: View?,
        parent: ViewGroup,
    ): View = convertView ?: View(parent.context).apply { layoutParams = ViewGroup.LayoutParams(240, 60) }
}
