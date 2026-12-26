// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview

/**
 * Thin bridge over package-private [ScrollPhysics] and [SnapAlignment.start].
 */
internal class ScrollPhysicsSurface {
    private val physics = ScrollPhysics()

    fun chooseSnapOmega(
        distancePx: Double,
        initialVelocityPxPerSec: Double,
        densityDpi: Float,
    ): Double = ScrollPhysics.chooseSnapOmega(distancePx, initialVelocityPxPerSec, densityDpi)

    fun startFling(
        initialVelocityPxPerSec: Double,
        friction: Double,
        densityDpi: Float,
        startNanos: Long,
    ) {
        physics.startFling(initialVelocityPxPerSec, friction, densityDpi, startNanos)
    }

    fun startCriticalSpring(
        startOffset: Double,
        targetOffset: Double,
        initialVelocityPxPerSec: Double,
        angularFrequencyRadPerSec: Double,
        startNanos: Long,
    ) {
        physics.startCriticalSpring(
            startOffset,
            targetOffset,
            initialVelocityPxPerSec,
            angularFrequencyRadPerSec,
            startNanos,
        )
    }

    fun step(nowNanos: Long): Boolean = physics.step(nowNanos)

    fun currentOffset(): Double = physics.currentOffset()

    fun currentVelocity(): Double = physics.currentVelocity()

    fun targetOffset(): Double = physics.targetOffset()

    fun isFinished(): Boolean = physics.isFinished()

    companion object {
        fun alignedStart(
            alignment: SnapAlignment,
            viewportExtent: Int,
            itemExtent: Long,
        ): Long = alignment.start(viewportExtent, itemExtent)
    }
}
