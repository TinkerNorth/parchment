// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.testing

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import mobi.parchment.compose.lazy.ParchmentItemInfo
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentMotionPose
import mobi.parchment.compose.lazy.ParchmentMotionPresets
import mobi.parchment.compose.lazy.ParchmentMotionTransformScope
import mobi.parchment.compose.lazy.ParchmentPlaybackEligibility
import mobi.parchment.compose.lazy.ParchmentPlaybackFocusState
import mobi.parchment.compose.lazy.ParchmentPrefetchConfig
import mobi.parchment.compose.lazy.ParchmentProjectedBounds
import mobi.parchment.compose.lazy.ParchmentTransformResult
import mobi.parchment.compose.lazy.ParchmentViewabilityEvent
import mobi.parchment.compose.lazy.ParchmentViewabilityTracker
import mobi.parchment.compose.lazy.internal.core.ListExtentSurface
import mobi.parchment.compose.lazy.internal.core.ParchmentPrefetcher
import mobi.parchment.compose.lazy.internal.core.PrefetchWindow
import mobi.parchment.compose.lazy.items
import mobi.parchment.engine.CarouselEngine
import mobi.parchment.engine.SpatialIndexEngine
import mobi.parchment.widget.adapterview.CardTransformPresets
import mobi.parchment.widget.adapterview.ItemMotionPose
import mobi.parchment.widget.adapterview.MotionTransform3D

private const val ITEM_COUNT = 10_000
private const val VISIBLE = 12
private const val WINDOWS = 64
private const val WIDTH = 1080
private const val HEIGHT = 1920

/** Primitive SAMs keep iteration numbers and consumed results unboxed with escape analysis off. */
internal fun interface AllocationFrame {
    fun run(iteration: Int): Long
}

internal fun interface AllocationRunner {
    fun measure(
        name: String,
        iterations: Int,
        frame: AllocationFrame,
    )
}

/** The fourteen a97c02cb workloads, using the same inputs on the current scrolling paths. */
internal class AllocationWorkloads {
    fun run(runner: AllocationRunner) {
        runner.views()
        val ratios = floatArrayOf(0.75f, 1f, 1.33f, 0.67f, 1.5f, 0.8f, 1.25f)
        val lookup = SpatialIndexEngine.AspectRatioLookup { ratios[it % ratios.size] }
        runner.spatial("masonry", SpatialIndexEngine.masonry(lookup, WIDTH, 3, 12, 12))
        runner.spatial("justified", SpatialIndexEngine.justified(lookup, WIDTH, 220, 12))
        runner.extents()
        runner.carousel()
        runner.coverFlow()
        val layouts = Array(WINDOWS, ::layout)
        runner.projection(layouts[0])
        runner.viewability("same", layouts, 0, 1L)
        runner.viewability("sliding", layouts, WINDOWS - 1, 16L)
        runner.playback(layouts)
        runner.prefetch()
    }

    private fun progress(index: Int) = -1f + 2f * index / (VISIBLE - 1)

    private fun AllocationRunner.views() {
        val poses =
            Array(VISIBLE) { index ->
                val p = progress(index)
                ItemMotionPose(index, p * 540f, p, 1f, WIDTH.toFloat(), 1200f, false, false)
            }
        val out = MotionTransform3D()
        val cover = CardTransformPresets.coverFlow3D()
        val wheel = CardTransformPresets.cylindricalWheel()
        val deck = CardTransformPresets.cardDeckStack()
        measure("views.spatial_coverFlow3D_12cards", 10_000) {
            var sum = 0L
            for (pose in poses) {
                cover.evaluate(pose, out)
                sum += out.rotationY.toRawBits()
            }
            sum
        }
        measure("views.spatial_cylindricalWheel_12cards", 10_000) {
            var sum = 0L
            for (pose in poses) {
                wheel.evaluate(pose, out)
                sum += out.translationX.toRawBits()
            }
            sum
        }
        measure("views.spatial_cardDeckStack_5cards", 10_000) {
            var sum = 0L
            repeat(5) { i ->
                deck.evaluate(poses[i], out)
                sum += out.scaleX.toRawBits()
            }
            sum
        }
    }

    private fun AllocationRunner.spatial(
        kind: String,
        surface: SpatialIndexEngine,
    ) {
        surface.ensureThrough(500_000L, ITEM_COUNT)
        val range = maxOf(2000L, surface.totalExtent() - 2000L)
        measure("spatial.${kind}_10k_visible_window_query", 5000) { iteration ->
            val offset = iteration * 137L % range
            surface.queryVisible(offset, offset + HEIGHT, ITEM_COUNT).toLong()
        }
    }

    private fun AllocationRunner.extents() {
        val surface = ListExtentSurface(ITEM_COUNT, 8, null, true, 160)
        val measuredExtents = intArrayOf(120, 140, 160, 180, 200, 220, 240)
        for (i in 0 until ITEM_COUNT step 3) {
            surface.observeMeasured(i, measuredExtents[i % measuredExtents.size])
        }
        val range = maxOf(2000L, surface.totalContentExtent() - 2000L)
        measure("compose_native.list_extent_10k_frame_lookup", 10_000) { iteration ->
            val first = surface.firstIndexAt(iteration * 97L % range)
            var sum = 0L
            for (position in first until minOf(first + VISIBLE, ITEM_COUNT)) {
                sum += surface.startOf(position) + surface.extentOf(position)
            }
            sum
        }
    }

    private fun AllocationRunner.carousel() {
        val surface = CarouselEngine.create(WIDTH, 12, 480, 96, CarouselEngine.Preset.CENTERED_HERO, 60, false)
        val range = maxOf(100L, surface.maxScroll())
        measure("compose_native.carousel_centered_hero_frame", 10_000) { iteration ->
            val offset = iteration * 17L % range
            var sum = 0L
            for (slot in surface.firstSlot(offset) until surface.endExclusiveSlot(offset)) {
                sum += surface.slotBounds(slot, offset)
            }
            sum
        }
    }

    private fun AllocationRunner.coverFlow() {
        val poses =
            Array(VISIBLE) { index ->
                val p = progress(index)
                ParchmentMotionPose(index, p * 540f, p, 1f, WIDTH, reducedMotion = false)
            }
        val policy = ParchmentMotionPresets.coverFlow3D(42f, 0.8f, 0.55f, 0.35f, 12f)
        val scope = ParchmentMotionTransformScope()
        measure("compose_native.spatial_coverFlow3D_12cards", 10_000) {
            var sum = 0L
            for (pose in poses) {
                with(policy) { scope.evaluate(pose) }
                sum += scope.rotationY.toRawBits()
            }
            sum
        }
    }

    private fun AllocationRunner.projection(info: ParchmentLayoutInfo) {
        val transform =
            ParchmentTransformResult.Identity
                .withScale(0.85f, 0.85f)
                .withRotation(10f, -35f, 5f)
                .withTranslation(24f, -12f)
                .withCameraDistance(12f)
        val scope = ParchmentMotionTransformScope()
        scope.scaleX = transform.scaleX
        scope.scaleY = transform.scaleY
        scope.rotationX = transform.rotationX
        scope.rotationY = transform.rotationY
        scope.rotationZ = transform.rotationZ
        scope.translationX = transform.translationX
        scope.translationY = transform.translationY
        scope.cameraDistance = transform.cameraDistance
        val size = Size(240f, 360f)

        fun visible(left: Float): Boolean {
            val origin = Offset(left, 40f)
            return ParchmentProjectedBounds.isScopeVisibleAfterProjection(origin, size, scope, 1f, info)
        }

        // SpatialMotionModifier now projects straight into the clip test. Check it against the
        // allocating public API before timing the same twelve sets of corners.
        repeat(VISIBLE) { index ->
            val left = index * 100f
            val bounds = ParchmentProjectedBounds.project(left, 40f, size.width, size.height, transform)
            // Include the actual corners on failure without introducing a cold message literal.
            check(visible(left) == bounds.intersectsViewport(WIDTH.toFloat(), HEIGHT.toFloat())) { bounds }
        }
        measure("compose_native.projected_bounds_12cards", 10_000) {
            var count = 0L
            repeat(VISIBLE) { index -> if (visible(index * 100f)) count++ }
            count
        }
    }

    private fun layout(first: Int): ParchmentLayoutInfo {
        val items =
            List(VISIBLE) { slot ->
                val index = first + slot
                ParchmentItemInfo(index, 1000L + index, IntOffset(0, slot * 160), IntSize(WIDTH, 160))
            }
        val start = first * 160L
        val viewport = IntSize(WIDTH, HEIGHT)
        return ParchmentLayoutInfo(items, start, start + HEIGHT, ITEM_COUNT, viewport, Orientation.Vertical)
    }

    private fun AllocationRunner.viewability(
        kind: String,
        layouts: Array<ParchmentLayoutInfo>,
        mask: Int,
        stepMillis: Long,
    ) {
        val tracker = ParchmentViewabilityTracker()
        var events = 0L
        val consume: (ParchmentViewabilityEvent) -> Unit = { events += it.index }
        measure("compose_native.viewability_12items_${kind}_window", 5000) { iteration ->
            events = 0L
            val layout = layouts[iteration and mask]
            val next = tracker.evaluateLayoutInfo(layout, 10_000L + iteration * stepMillis, consume)
            events + next
        }
    }

    private fun AllocationRunner.playback(layouts: Array<ParchmentLayoutInfo>) {
        val playback = ParchmentPlaybackFocusState()
        playback.syncContext(LayoutDirection.Ltr, null)
        val playable = ParchmentPlaybackEligibility { _, _ -> true }
        measure("compose_native.playback_focus_12items_same_window", 5000) { iteration ->
            playback.evaluate(layouts[0], 400f, 1, 10_000L + iteration * 16L, playable)
        }
        measure("compose_native.playback_focus_12items_sliding_window", 5000) { iteration ->
            val layout = layouts[iteration and (WINDOWS - 1)]
            playback.evaluate(layout, 400f, 1, 10_000L + iteration * 16L, playable)
        }
    }

    private fun AllocationRunner.prefetch() {
        val prefetcher = ParchmentPrefetcher()
        val config = ParchmentPrefetchConfig(3)
        val windows = Array(WINDOWS) { PrefetchWindow(16L, it, it + VISIBLE - 1, ITEM_COUNT) }
        val constraints: (Int) -> Constraints? = { null }
        measure("compose_native.prefetcher_sliding_window", 5000) { iteration ->
            prefetcher.update(windows[iteration and (WINDOWS - 1)], config, constraints)
            prefetcher.activeHandleCount.toLong()
        }
    }
}
