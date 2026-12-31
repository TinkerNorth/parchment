// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.os.Bundle
import androidx.compose.foundation.MutatePriority
import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.ui.layout.Remeasurement
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.lazy.NavigationRestoreTest.Estimates
import mobi.parchment.compose.lazy.NavigationRestoreTest.Host
import mobi.parchment.compose.lazy.NavigationRestoreTest.Kind
import mobi.parchment.compose.lazy.internal.motion.ParallaxPlaneStrip
import mobi.parchment.compose.lazy.internal.motion.ParallaxSceneEntry
import mobi.parchment.compose.lazy.internal.motion.restoreParallaxScrollOffset
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
internal class DeferredJumpTest {
    private val ids = (100L until 140L).toList()
    private val layouts = listOf(Kind.LIST, Kind.SHELF, Kind.GRID)

    @Test
    fun aResumedHostChecksTheMeasuredEndBeforeAcceptingADrag() {
        for (kind in layouts) {
            Host(kind).use { host ->
                host.size = 120
                host.extent = 24
                host.load(ids)
                host.defer = true
                host.jump(38, 0)
                host.defer = false
                assertEquals(0f, host.state.dispatchRawDelta(5.25f), 0f)
                host.assertEdge(35, 0)
                host.assertEdge(39, -96)
            }
        }
    }

    @Test
    fun aFractionAfterADeferredJumpKeepsTheUnmeasuredTallRow() {
        for (kind in layouts) {
            for (size in listOf(120, 121)) {
                Host(kind).use { host ->
                    host.size = 120
                    host.extent = 144
                    host.load(ids)
                    host.defer = true
                    host.jump(12, 100)
                    assertEquals(0.25f, host.state.dispatchRawDelta(0.25f), 0f)
                    host.defer = false
                    host.size = size
                    host.measure()
                    host.assertEdge(12, 100)
                    assertEquals(0.25f, host.state.dispatchRawDelta(0.25f), 0f)
                    host.assertEdge(12, 101)
                }
            }
        }
    }

    @Test
    fun aDeferredDragAwayFromTheMeasuredEndAlsoSurvivesSaving() {
        for (kind in layouts) {
            Host(kind).use { host ->
                host.size = 120
                host.extent = 24
                host.load(ids)
                host.defer = true
                host.jump(ids.lastIndex, 0)
                assertEquals(-5.25f, host.state.dispatchRawDelta(-5.25f), 0f)
                val saved = roundTrip(host.state)
                host.defer = false
                host.measure()
                host.assertEdge(34, 19)
                host.assertEdge(39, -101)
                assertEquals(-0.25, host.state.scrollEngine.fraction, 0.0)
                Host(kind, saved).use { restored ->
                    restored.size = 120
                    restored.extent = 24
                    restored.load(ids)
                    restored.assertEdge(34, 19)
                    restored.assertEdge(39, -101)
                }
            }
        }
    }

    @Test
    fun aDragWaitsForTheDeferredTargetInANewProvider() {
        for (kind in layouts) {
            Host(kind).use { host ->
                host.load(ids.take(8))
                host.rows = ids
                host.defer = true
                host.jump(12, 7)
                assertEquals(0f, host.state.dispatchRawDelta(5f), 0f)
                host.defer = false
                assertEquals(5.25f, host.state.dispatchRawDelta(5.25f), 0f)
                host.assertEdge(12, 12)
                assertEquals(0.25, host.state.scrollEngine.fraction, 0.0)
            }
        }
    }

    @Test
    fun aDragAfterADeferredJumpKeepsItsDistanceAndFraction() {
        for (kind in layouts) {
            Host(kind).use { host ->
                host.load(ids)
                host.defer = true
                host.jump(12, 7)
                host.defer = false
                runBlocking {
                    host.state.scroll(MutatePriority.UserInput) {
                        assertEquals(5.25f, scrollBy(5.25f), 0f)
                        host.assertEdge(12, 12)
                        assertEquals(0.25, host.state.scrollEngine.fraction, 0.0)
                        assertEquals(0.75f, scrollBy(0.75f), 0f)
                    }
                }
                host.assertEdge(12, 13)
                host.measure()
                host.assertEdge(12, 13)
            }
        }
    }

    @Test
    fun aJumpSavedBeforeLayoutIncludesSubsequentAcceptedMovement() {
        for (kind in layouts) {
            Host(kind).use { host ->
                host.load(ids)
                host.defer = true
                host.jump(12, 7)
                assertEquals(24f, host.state.dispatchRawDelta(24f), 0f)
                assertEquals(-5f, host.state.dispatchRawDelta(-5f), 0f)
                val saved = roundTrip(host.state)
                Host(kind, saved).use { restored ->
                    restored.load(ids)
                    restored.assertEdge(12, 26)
                }
                host.defer = false
                host.measure()
                host.assertEdge(12, 26)
            }
        }
    }

    @Test
    fun legacyJumpWithoutDragMetadataSurvivesAnotherSaveWhileLoading() {
        val legacy =
            Bundle().apply {
                putInt("index", 12)
                putInt("offset", -7)
                putLong("scroll_pixels", 0L)
                putBoolean("has_anchor", false)
            }
        for (kind in layouts) {
            val saved = requireNotNull(ParchmentState.Saver.restore(legacy))
            Host(kind, saved).use { it.load(emptyList()) }
            Host(kind, roundTrip(saved)).use { restored ->
                restored.load(ids)
                restored.assertEdge(12, -7)
            }
        }
    }

    @Test
    fun dragAwayFromTheStartSurvivesSavingWhenItCancelsTheSignedOffset() {
        checkFirstRowDrag(-5)
    }

    @Test
    fun savingTheDefaultPositionKeepsAnAcceptedDragBeforeLayout() {
        checkFirstRowDrag(0)
    }

    private fun checkFirstRowDrag(offset: Int) {
        for (kind in layouts) {
            Host(kind).use { host ->
                host.load(ids)
                host.defer = true
                host.jump(0, offset)
                assertEquals(5f, host.state.dispatchRawDelta(5f), 0f)
                val saved = roundTrip(host.state)
                Host(kind, saved).use { it.load(emptyList()) }
                Host(kind, roundTrip(saved)).use { restored ->
                    restored.load(ids)
                    restored.assertEdge(0, 5)
                    restored.measure()
                    restored.assertEdge(0, 5)
                }
                host.defer = false
                host.size++
                host.measure()
                host.assertEdge(0, 5)
            }
        }
    }

    @Test
    fun aDeferredPagerJumpKeepsTheDragAfterClampingOrWrappingTheStart() {
        for (ring in listOf(false, true)) {
            Host(Kind.PAGER).use { host ->
                host.circular = ring
                host.load(ids)
                host.defer = true
                val cycles = if (ring) 100_000 else 0
                host.jump(0, -7 - cycles * ids.size * host.size)
                assertEquals(12.25f, host.state.dispatchRawDelta(12.25f), 0f)
                assertEquals(-4f, host.state.dispatchRawDelta(-4f), 0f)
                val saved = roundTrip(host.state)
                val expected = if (ring) 1 else 8
                host.defer = false
                host.size = 144
                host.measure()
                host.assertEdge(0, expected)
                assertEquals(0.25, host.state.scrollEngine.fraction, 0.0)
                Host(Kind.PAGER, roundTrip(saved)).use { restored ->
                    restored.circular = ring
                    restored.size = 144
                    restored.load(ids)
                    restored.assertEdge(0, expected)
                }
            }
        }
    }

    @Test
    fun aPagerWaitsForAnUnresolvedJumpBeforeAcceptingInput() {
        Host(Kind.PAGER).use { host ->
            host.load(ids)
            host.defer = true
            host.jump(ids.size, 0)
            assertEquals(0f, host.state.dispatchRawDelta(5f), 0f)
            host.defer = false
            assertEquals(-5f, host.state.dispatchRawDelta(-5f), 0f)
            host.assertEdge(ids.lastIndex, -5)
        }
    }

    @Test
    fun aSmallerPageClipsTheDeferredDragAndItsFractionTogether() {
        Host(Kind.PAGER).use { host ->
            host.load(ids)
            host.defer = true
            host.jump(38, 140)
            assertEquals(5.75f, host.state.dispatchRawDelta(5.75f), 0f)
            host.defer = false
            host.size = 144
            host.measure()
            host.assertEdge(39, 0)
            assertEquals(0.0, host.state.scrollEngine.fraction, 0.0)
        }
    }

    @Test
    fun deferredDragCanTakeASignedJumpPastTheIntLimit() {
        val rows = List(65_570) { it.toLong() }
        val extent = 32_768

        fun list(state: ParchmentState): Host =
            Host(Kind.LIST, state).also { host ->
                host.extent = extent
                host.estimates = Estimates().apply { value = extent }
                host.load(rows)
            }

        for (delta in listOf(-5, 5)) {
            list(ParchmentState()).use { host ->
                host.defer = true
                val index = if (delta > 0) 1 else 65_560
                val offset = if (delta > 0) Int.MAX_VALUE else Int.MIN_VALUE
                host.jump(index, offset)
                assertEquals(delta.toFloat(), host.state.dispatchRawDelta(delta.toFloat()), 0f)
                val expected = index.toLong() * extent + offset + delta
                assertEquals(expected, host.state.scrollOffsetPixels)
                list(roundTrip(host.state)).use { restored ->
                    assertEquals(expected, restored.state.scrollOffsetPixels)
                }
                host.defer = false
                host.measure()
                assertEquals(expected, host.state.scrollOffsetPixels)
            }
        }
    }

    @Test
    fun patternedAndSpatialLayoutsRestoreMovementAcceptedAfterAJump() {
        for (kind in listOf(Kind.PATTERN, Kind.MASONRY, Kind.JUSTIFIED)) {
            checkRestoredEdge(kind, circular = false)
        }
    }

    @Test
    fun circularListsShelvesAndPatternsRestoreTheSameEdgeAfterADrag() {
        for (kind in listOf(Kind.LIST, Kind.SHELF, Kind.PATTERN)) {
            checkRestoredEdge(kind, circular = true)
        }
    }

    @Test
    fun aSavedCircularJumpWrapsLargeSignedOffsetsBeforeApplyingTheDrag() {
        for (kind in listOf(Kind.LIST, Kind.SHELF, Kind.PATTERN)) {
            checkWrappedJump(kind, Int.MAX_VALUE)
            checkWrappedJump(kind, Int.MIN_VALUE)
        }
    }

    private fun checkWrappedJump(
        kind: Kind,
        offset: Int,
    ) {
        Host(kind).use { host ->
            host.circular = true
            host.load(ids)
            host.defer = true
            host.jump(12, offset)
            assertEquals(5f, host.state.dispatchRawDelta(5f), 0f)
            val period = ids.size * 96L
            val expected = Math.floorMod(12 * 96L + offset + 5L, period)
            assertEquals(expected, host.state.scrollOffsetPixels % period)
            Host(kind, roundTrip(host.state)).use { restored ->
                restored.circular = true
                restored.load(ids)
                assertEquals(kind.name, expected, restored.state.scrollOffsetPixels % period)
                restored.assertEdge((expected / 96).toInt(), (expected % 96).toInt())
            }
        }
    }

    private fun checkRestoredEdge(
        kind: Kind,
        circular: Boolean,
    ) {
        Host(kind).use { host ->
            host.circular = circular
            host.load(ids)
            host.defer = true
            host.jump(12, 7)
            assertEquals(5.25f, host.state.dispatchRawDelta(5.25f), 0f)
            Host(kind, roundTrip(host.state)).use { restored ->
                restored.circular = circular
                restored.load(ids)
                restored.assertEdge(12, 12)
                restored.measure()
                restored.assertEdge(12, 12)
            }
            host.defer = false
            host.measure()
            host.assertEdge(12, 12)
            assertEquals(0.25, host.state.scrollEngine.fraction, 0.0)
        }
    }

    @Test
    fun parallaxRestoresTheDragFromTheReachableEndOfTheForeground() {
        val scenes = listOf(ParallaxSceneEntry(100L, 500), ParallaxSceneEntry(200L, 500))
        val strip = ParallaxPlaneStrip(viewportPx = 400, gapPx = 0, scenes = scenes)
        val state = ParchmentState()
        state.prepareForMeasure()
        state.scrollEngine.updateBounds(strip.maximumScroll)
        state.scrollEngine.onRemeasurementAvailable(
            object : Remeasurement {
                override fun forceRemeasure() = Unit
            },
        )
        state.applyScrollRequest(1, 200, strip.maximumScroll, animate = false)
        assertEquals(-5f, state.dispatchRawDelta(-5f), 0f)
        val restored = roundTrip(state)
        restored.prepareForMeasure()
        restored.scrollEngine.updateBounds(strip.maximumScroll)
        restoreParallaxScrollOffset(restored, strip, geometryChanged = true)
        assertEquals(595L, restored.scrollOffsetPixels)
    }

    private fun roundTrip(state: ParchmentState): ParchmentState {
        val bundle = with(ParchmentState.Saver) { SaverScope { true }.save(state) }
        return requireNotNull(ParchmentState.Saver.restore(requireNotNull(bundle)))
    }
}
