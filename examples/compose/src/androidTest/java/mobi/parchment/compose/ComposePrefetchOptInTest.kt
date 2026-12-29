// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.allViews
import androidx.core.view.isNotEmpty
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.WorkingRangeSpec
import mobi.parchment.widget.adapterview.listview.ListView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

@RunWith(AndroidJUnit4::class)
class ComposePrefetchOptInTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    @Test
    fun prefetchConfigValidationAndValueEquality() {
        assertEquals(0, ParchmentHostPrefetchConfig.Disabled.itemPrefetchCount)
        assertEquals(WorkingRangeSpec.DEFAULT, ParchmentHostPrefetchConfig.Disabled.workingRangeSpec)
        val spec = WorkingRangeSpec.Builder().preloadLeadingScreens(1.5f).build()
        val first = ParchmentHostPrefetchConfig(itemPrefetchCount = 1, workingRangeSpec = spec)
        val second = ParchmentHostPrefetchConfig(itemPrefetchCount = 1, workingRangeSpec = spec)
        assertEquals(first, second)
        assertEquals(first.hashCode(), second.hashCode())
        assertThrows(IllegalArgumentException::class.java) { ParchmentHostPrefetchConfig(itemPrefetchCount = -1) }
        assertThrows(IllegalArgumentException::class.java) { ParchmentHostPrefetchConfig(itemPrefetchCount = 3) }
    }

    @Test
    fun defaultDisabledOptInPreparesAheadAndDisablingOrDisposingCleansUp() =
        onMainScreen { screen ->
            val mounted = mutableStateOf(true)
            val controller = ParchmentListController(ShelfStateStore())
            val adapter = PrefetchTrackingRows(60)
            val host = ComposeView(screen)
            host.setContent {
                if (mounted.value) {
                    ParchmentList(1L, adapter, controller, Modifier.fillMaxSize())
                }
            }
            screen.setContentView(host, ViewGroup.LayoutParams(360, 240))
            awaitCondition { controller.isAttached && host.listOrNull()?.isNotEmpty() == true }

            val list = checkNotNull(host.listOrNull())
            assertNull(controller.prefetchConfig)
            assertEquals(WorkingRangeSpec.DEFAULT, list.workingRangeSpec)

            // Opt in to 1-item adjacent prefetch + custom WorkingRangeSpec and scroll to trigger ahead prep.
            val customSpec =
                WorkingRangeSpec
                    .Builder()
                    .preloadLeadingScreens(1.5f)
                    .displayLeadingScreens(0.5f)
                    .trailingScreens(0.25f)
                    .build()
            controller.prefetchConfig =
                ParchmentHostPrefetchConfig(itemPrefetchCount = 1, workingRangeSpec = customSpec)
            assertEquals(customSpec, list.workingRangeSpec)

            val createdBeforeScroll = adapter.createdPositions.toSet()
            assertEquals(120, controller.scrollByPixels(120))
            repeat(5) { awaitFrame() }
            assertTrue(
                "Opt-in prefetch + scroll must prepare positions beyond initial visible set",
                adapter.createdPositions.size > createdBeforeScroll.size,
            )

            // Disabling prefetch resets WorkingRangeSpec immediately.
            controller.prefetchConfig = null
            assertNull(controller.prefetchConfig)
            assertEquals(WorkingRangeSpec.DEFAULT, list.workingRangeSpec)

            // Re-enable and dispose host: detach/release resets WorkingRangeSpec & clears adapter cleanly.
            controller.prefetchConfig =
                ParchmentHostPrefetchConfig(itemPrefetchCount = 2, workingRangeSpec = customSpec)
            assertEquals(customSpec, list.workingRangeSpec)
            mounted.value = false
            awaitCondition { !controller.isAttached }
            assertEquals(WorkingRangeSpec.DEFAULT, list.workingRangeSpec)
            assertNull(list.adapter)
        }

    private fun onMainScreen(block: suspend (ShelfConsumerActivity) -> Unit) {
        val screen =
            runBlocking {
                suspendCoroutine<ShelfConsumerActivity> { activity.scenario.onActivity(it::resume) }
            }
        runBlocking(Dispatchers.Main) { block(screen) }
    }

    private fun ComposeView.listOrNull(): ListView<*>? = allViews.filterIsInstance<ListView<*>>().singleOrNull()

    private suspend fun awaitCondition(predicate: () -> Boolean) {
        withTimeout(8_000) {
            while (!predicate()) awaitFrame()
        }
    }
}

private class PrefetchTrackingRows(
    private val count: Int,
) : BaseAdapter() {
    val createdPositions = mutableListOf<Int>()

    override fun getCount(): Int = count

    override fun hasStableIds(): Boolean = true

    override fun getItem(position: Int): Long = position.toLong()

    override fun getItemId(position: Int): Long = position.toLong()

    override fun getView(
        position: Int,
        convertView: View?,
        parent: ViewGroup,
    ): View {
        createdPositions += position
        return convertView ?: View(parent.context).apply { layoutParams = ViewGroup.LayoutParams(360, 80) }
    }
}
