// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.activity.ComponentActivity
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NativeNestedSnapTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun parentTakingOverMidSpringSharesOneFlingWithTheList() = swipe(192, 1f)

    @Test
    fun parentTakingMostOfEveryStepSharesOneFlingWithTheList() = swipe(0, 0.9f)

    private fun swipe(
        threshold: Int,
        share: Float,
    ) {
        val state = ParchmentState(40)
        val snap = ParchmentSnapFlingBehavior(state, maxCellsPerFling = 6, densityDpi = 420f)
        var release = -1L
        var parent = 0.0
        var impact = Float.NaN
        val behavior =
            object : FlingBehavior {
                override suspend fun ScrollScope.performFling(initialVelocity: Float): Float {
                    assertTrue(initialVelocity > 0f)
                    release = state.scrollOffsetPixels
                    // Use the real nested scope with a fixed projection across device densities.
                    impact = withContext(ActiveMotion) { with(snap) { performFling(2250f) } }
                    return impact
                }
            }
        val connection =
            object : NestedScrollConnection {
                override fun onPreScroll(
                    available: Offset,
                    source: NestedScrollSource,
                ): Offset {
                    val ready = release >= 0L && state.scrollOffsetPixels - release >= threshold
                    if (!ready || source != NestedScrollSource.SideEffect) return Offset.Zero
                    assertTrue(available.y <= 0f)
                    val taken = available.y * share
                    parent -= taken
                    return Offset(0f, taken)
                }
            }
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                Box(Modifier.requiredSize(360.dp).nestedScroll(connection)) {
                    LazyParchmentList(
                        Modifier.fillMaxSize().testTag("list"),
                        state,
                        flingBehavior = behavior,
                        overscrollEffect = null,
                        extentProvider = { _, _ -> 72 },
                    ) {
                        items(100, key = { it.toLong() }) { Box(Modifier.fillMaxWidth().height(72.dp)) }
                    }
                }
            }
        }
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("list").performTouchInput {
            down(Offset(120f, 320f))
            repeat(8) { moveBy(Offset(0f, -18f), 8L) }
            up()
        }
        compose.mainClock.advanceTimeBy(2_000)
        compose.runOnIdle {
            assertEquals(0f, impact, 0f)
            assertFalse(state.isScrollInProgress)
            assertTrue(parent > 100.0)
            // The 390 px projection lands nearest this center, allowing for device touch slop.
            val expected = ((release + 390 + 36) / 72) * 72 - release
            val child = state.scrollOffsetPixels - release
            assertTrue(child >= threshold)
            assertEquals(expected.toDouble(), parent + child, 1.0)
            assertEquals(-1.25f, state.dispatchRawDelta(-1.25f), 0f)
        }
    }

    private object ActiveMotion : MotionDurationScale {
        override val scaleFactor = 1f
    }
}
