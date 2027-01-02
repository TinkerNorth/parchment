// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.graphics.Rect
import android.os.Looper
import android.view.View
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotStateObserver
import mobi.parchment.widget.adapterview.ItemMotionPolicy
import mobi.parchment.widget.adapterview.ItemMotionPose
import mobi.parchment.widget.adapterview.PrependAnchorPolicy
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.SnapAlignment
import mobi.parchment.widget.adapterview.gridview.GridSpanSizeLookup
import mobi.parchment.widget.foldable.FoldHingeBounds
import mobi.parchment.widget.haptics.HapticDetentConfig
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.reflect.KMutableProperty0

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35, 36])
internal class HostControllerObservationTest {
    @After
    fun drainMainLooper() {
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun sharedSettingsNotifySnapshotReadersWhileDetached() {
        val host: ParchmentHostController = ParchmentListController(ShelfStateStore())
        assertObserved(host::prefetchConfig, ParchmentHostPrefetchConfig(itemPrefetchCount = 1))
        assertObserved(host::itemMotionPolicy, TestPolicy(1))
        assertObserved(host::hapticDetentConfig, HapticDetentConfig.defaults())
        assertObserved(host::prependAnchorPolicy, PrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR)
        assertObserved(host::foldHingeBounds, FoldHingeBounds(Rect(100, 0, 120, 480), true, false))
        assertObserved(host::focusAlignment, SnapAlignment.CENTER)
    }

    @Test
    fun listAndShelfSettingsNotifySnapshotReaders() {
        val list = ParchmentListController(ShelfStateStore())
        assertObserved(list::followTailThresholdPx, 0, invalid = -1)
        assertObserved(list::snapAlignment, SnapAlignment.CENTER)
        assertObserved(list::useLogicalDirection, true)

        val shelf = ParchmentShelfController(ShelfStateStore())
        assertObserved(shelf::followTailThresholdPx, 0, invalid = -1)
        assertObserved(shelf::snapAlignment, SnapAlignment.CENTER)
        assertObserved(shelf::useLogicalDirection, true)
    }

    @Test
    fun gridPatternAndParallaxSettingsNotifySnapshotReaders() {
        val grid = ParchmentGridController(ShelfStateStore())
        assertObserved(grid::minLaneSizePx, 160, invalid = 0)
        assertObserved(grid::spanSizeLookup, TestPolicy(2))
        assertObserved(grid::snapAlignment, SnapAlignment.CENTER)
        assertObserved(grid::useLogicalDirection, true)

        val pattern = ParchmentPatternGridController(ShelfStateStore())
        assertObserved(pattern::snapAlignment, SnapAlignment.CENTER)
        assertObserved(pattern::useLogicalDirection, true)

        val parallax = ParchmentParallaxController(ShelfStateStore())
        assertObserved(parallax::snapAlignment, SnapAlignment.CENTER)
        assertObserved(parallax::useLogicalDirection, true)
    }

    @Test
    fun equalButDistinctMotionPoliciesAndSpanLookupsAreObservableReplacements() {
        val grid = ParchmentGridController(ShelfStateStore())
        val original = TestPolicy(1)
        grid.itemMotionPolicy = original
        grid.spanSizeLookup = original
        assertObserved(grid::itemMotionPolicy, original.copy())
        assertObserved(grid::spanSizeLookup, original.copy())
        assertSame(original, grid.itemMotionPolicy)
        assertSame(original, grid.spanSizeLookup)
    }

    private fun <T> assertObserved(
        property: KMutableProperty0<T>,
        value: T,
        invalid: T? = null,
    ) {
        val initial = property.get()
        var invalidations = 0
        val observer = SnapshotStateObserver { it() }
        Snapshot.sendApplyNotifications()
        observer.start()
        try {
            observer.observeReads(property.name, { invalidations++ }) {
                assertEquals(initial, property.get())
            }
            property.set(value)
            Snapshot.sendApplyNotifications()
            assertEquals(property.name, 1, invalidations)
            assertEquals(property.name, value, property.get())
            if (value is TestPolicy) assertSame(property.name, value, property.get())

            property.set(value)
            if (invalid != null) {
                assertThrows(IllegalArgumentException::class.java) { property.set(invalid) }
            }
            Snapshot.sendApplyNotifications()
            assertEquals(property.name, 1, invalidations)
            assertEquals(property.name, value, property.get())

            property.set(initial)
            Snapshot.sendApplyNotifications()
            assertEquals(property.name, 2, invalidations)
            assertEquals(property.name, initial, property.get())
        } finally {
            observer.stop()
        }
    }

    private data class TestPolicy(
        val span: Int,
    ) : ItemMotionPolicy,
        GridSpanSizeLookup {
        override fun getSpanSize(
            position: Int,
            laneCount: Int,
        ): Int = span.coerceAtMost(laneCount)

        override fun apply(
            itemView: View,
            pose: ItemMotionPose,
        ) = Unit

        override fun reset(itemView: View) = Unit
    }
}
