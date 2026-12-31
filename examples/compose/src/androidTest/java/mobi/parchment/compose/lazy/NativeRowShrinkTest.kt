// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NativeRowShrinkTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun listPlacesTheNewLeadingRowInTheShrinkFrame() = checkShrink(shelf = false, drag = 41.25f, hidden = 17)

    @Test
    fun rtlShelfPlacesBothExposedItemsInTheShrinkFrame() = checkShrink(shelf = true, drag = 93.25f, hidden = 21)

    private fun checkShrink(
        shelf: Boolean,
        drag: Float,
        hidden: Int,
    ) {
        val state = ParchmentState().apply { prefetchConfig = ParchmentPrefetchConfig.Disabled }
        val estimates = ParchmentItemExtentProvider { _, _ -> 72 }
        val small = mutableStateOf(false)
        var firstPlacement: ParchmentLayoutInfo? = null
        val rows: ParchmentPatternScope.() -> Unit = {
            items(100, key = { it.toLong() }) { index ->
                Box(
                    Modifier.layout { measurable, _ ->
                        val resized = small.value
                        val length =
                            when {
                                !resized -> 72
                                index == 42 -> 48
                                else -> 24
                            }
                        val bounds = if (shelf) Constraints.fixed(length, 360) else Constraints.fixed(360, length)
                        val child = measurable.measure(bounds)
                        layout(child.width, child.height) {
                            // Record the first placement before an idle measurement could repair a gap.
                            if (resized && index == 42 && firstPlacement == null) {
                                firstPlacement = Snapshot.withoutReadObservation { state.layoutInfo }
                            }
                            child.place(0, 0)
                        }
                    },
                )
            }
        }
        compose.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalLayoutDirection provides LayoutDirection.Rtl,
            ) {
                val size = Modifier.requiredSize(360.dp)
                if (shelf) {
                    LazyParchmentShelf(size, state, extentProvider = estimates, content = rows)
                } else {
                    LazyParchmentList(size, state, extentProvider = estimates, content = rows)
                }
            }
        }
        compose.runOnIdle {
            runBlocking { state.scrollToItem(40) }
            assertEquals(drag, state.dispatchRawDelta(drag), 0f)
            small.value = true
        }
        compose.runOnIdle {
            val first = checkNotNull(firstPlacement)
            val row = first.visibleItemsInfo.first()
            assertEquals(39, row.index)
            assertEquals(-hidden, if (shelf) 360 - row.offset.x - row.size.width else row.offset.y)
            assertEquals(first, state.layoutInfo)
            assertEquals(0.375f, state.dispatchRawDelta(0.375f), 0f)
            assertEquals(hidden + 1, state.firstVisibleItemScrollOffset)
        }
    }
}
