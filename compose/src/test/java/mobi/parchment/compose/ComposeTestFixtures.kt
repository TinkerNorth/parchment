// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Recomposer
import androidx.compose.ui.platform.ComposeView
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import mobi.parchment.widget.adapterview.IncrementalAdapter
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import java.util.concurrent.TimeUnit

internal fun withComposeActivity(block: (ComponentActivity, ComposeView) -> Unit) {
    val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    val composeView = ComposeView(controller.get())
    try {
        controller.get().setContentView(composeView)
        block(controller.get(), composeView)
    } finally {
        composeView.disposeComposition()
        controller.close()
        shadowOf(Looper.getMainLooper()).idle()
    }
}

internal fun assertComposableThrowsIllegalArgument(content: @Composable () -> Unit) {
    val job = SupervisorJob()
    val recomposer = Recomposer(job + Dispatchers.Main.immediate)
    val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    val composeView = ComposeView(controller.get())
    try {
        composeView.setParentCompositionContext(recomposer)
        controller.get().setContentView(composeView)
        assertNotNull(
            assertThrows(IllegalArgumentException::class.java) {
                composeView.setContent(content)
                layoutAndPump(composeView)
            },
        )
    } finally {
        composeView.disposeComposition()
        recomposer.cancel()
        job.cancel()
        controller.close()
        shadowOf(Looper.getMainLooper()).idle()
    }
}

internal fun layoutAndPump(
    view: View,
    width: Int = 360,
    height: Int = 480,
) {
    val widthSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY)
    val heightSpec = View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
    view.measure(widthSpec, heightSpec)
    view.layout(0, 0, width, height)
    repeat(2) {
        shadowOf(Looper.getMainLooper()).idleFor(16L, TimeUnit.MILLISECONDS)
        view.draw(Canvas())
    }
    shadowOf(Looper.getMainLooper()).idle()
}

internal fun pumpUntilCompleted(
    deferred: Deferred<*>,
    maxSteps: Int = 200,
) {
    var step = 0
    while (!deferred.isCompleted && step < maxSteps) {
        shadowOf(Looper.getMainLooper()).idleFor(16L, TimeUnit.MILLISECONDS)
        step++
    }
    shadowOf(Looper.getMainLooper()).idle()
}

internal fun sampleMosaicLayout(columns: Int = 2): SectionLayout {
    val items =
        (0 until columns).map { column ->
            GridPatternItemDefinition(column, 0, 1, 1)
        }
    return SectionLayout.mosaic(GridPatternGroupDefinition(true, items))
}

internal class MutableBridgeAdapter(
    initialCount: Int,
    private val itemWidth: Int = 240,
    private val itemHeight: Int = 120,
    private val stableIds: Boolean = true,
    private val itemsFocusable: Boolean = false,
    private val itemsFocusableInTouchMode: Boolean = false,
) : IncrementalAdapter() {
    var itemCountValue: Int = initialCount
    var idBase: Long = 1_000L

    fun updateItems(
        nextCount: Int,
        nextIdBase: Long = idBase,
    ) {
        itemCountValue = nextCount
        idBase = nextIdBase
        notifyDataSetChanged()
    }

    override fun getCount(): Int = itemCountValue

    override fun hasStableIds(): Boolean = stableIds

    override fun getItem(position: Int): Long = getItemId(position)

    override fun getItemId(position: Int): Long = idBase + position

    override fun getView(
        position: Int,
        convertView: View?,
        parent: ViewGroup,
    ): View {
        val view =
            convertView
                ?: View(parent.context).apply {
                    layoutParams = ViewGroup.LayoutParams(itemWidth, itemHeight)
                    isFocusable = itemsFocusable
                    isFocusableInTouchMode = itemsFocusableInTouchMode
                }
        view.tag = getItemId(position)
        return view
    }
}
