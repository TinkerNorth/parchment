// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview

import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.Remeasurement
import androidx.compose.ui.layout.RemeasurementModifier
import androidx.compose.ui.platform.LocalLayoutDirection
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToLong

/** A spatial index constrains logical offsets, even while its length is still being discovered. */
internal class SpatialScroll(
    private val constrain: (Long) -> Long,
) : RemeasurementModifier {
    private var fraction by mutableDoubleStateOf(0.0)
    private var hasNext by mutableStateOf(false)
    var host by mutableStateOf<Remeasurement?>(null)
        private set
    var offset by mutableLongStateOf(0L)
        private set

    val state: ScrollableState =
        object : ScrollableState by ScrollableState(::consume) {
            override val canScrollForward: Boolean
                get() = host != null && (hasNext || fraction < 0)

            override val canScrollBackward: Boolean
                get() = host != null && (offset > 0 || fraction > 0)
        }

    override fun onRemeasurementAvailable(remeasurement: Remeasurement) {
        host = remeasurement
    }

    fun detach() {
        host = null
    }

    fun forceRemeasure() {
        host?.forceRemeasure()
    }

    fun update(to: Long = offset) {
        val next = constrain(to)
        hasNext = next < Long.MAX_VALUE && constrain(next + 1) > next
        if (next != offset || (!hasNext && fraction > 0)) fraction = 0.0
        offset = next
    }

    fun jump(to: Long) {
        val attached = checkNotNull(host)
        fraction = 0.0
        offset = constrain(to)
        attached.forceRemeasure()
    }

    private fun consume(delta: Float): Float {
        val attached = host ?: return 0f
        val movement = fraction + delta
        val outward = if (movement > 0) ceil(movement) else floor(movement)
        val probe = outward.toLong().coerceIn(-offset, Long.MAX_VALUE - offset)
        val allowed = constrain(offset + probe) - offset
        val distance = if (movement > 0) minOf(movement, allowed.toDouble()) else maxOf(movement, allowed.toDouble())
        val consumed = distance - fraction
        val pixels = distance.roundToLong()
        fraction = distance - pixels
        if (pixels != 0L) {
            offset += pixels
            attached.forceRemeasure()
        }
        return consumed.toFloat()
    }
}

@Composable
internal fun Modifier.spatialScroll(
    scroll: SpatialScroll,
    orientation: Orientation = Orientation.Vertical,
    bringIntoViewSpec: BringIntoViewSpec? = null,
): Modifier {
    DisposableEffect(scroll) {
        onDispose { scroll.detach() }
    }
    val reverse = ScrollableDefaults.reverseDirection(LocalLayoutDirection.current, orientation, false)
    return clipToBounds()
        .then(scroll)
        .scrollable(
            scroll.state,
            orientation,
            overscrollEffect = null,
            reverseDirection = reverse,
            bringIntoViewSpec = bringIntoViewSpec,
        )
}
