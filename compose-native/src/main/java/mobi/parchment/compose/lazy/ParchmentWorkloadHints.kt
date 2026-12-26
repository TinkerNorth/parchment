// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.os.SystemClock
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import mobi.parchment.widget.adapterview.WorkloadHintSink
import kotlin.math.abs

private const val MILLIS_PER_SECOND = 1_000f

/**
 * Bridges [ParchmentState] scroll bursts (post-idle touch down, fast scroll/fling, programmatic
 * jumps) to Parchment's zero-native [WorkloadHintSink] SPI with idle-dwell and cooldown gating.
 */
public fun Modifier.parchmentWorkloadHints(
    state: ParchmentState,
    sink: WorkloadHintSink?,
    flingVelocityThresholdPxPerSec: Float = DEFAULT_FLING_VELOCITY_THRESHOLD_PX_PER_SEC,
): Modifier {
    require(flingVelocityThresholdPxPerSec > 0f && flingVelocityThresholdPxPerSec.isFinite()) {
        "flingVelocityThresholdPxPerSec must be finite and positive."
    }
    return if (sink == null) {
        this
    } else {
        this.then(WorkloadHintsElement(state, sink, flingVelocityThresholdPxPerSec))
    }
}

private data class WorkloadHintsElement(
    val state: ParchmentState,
    val sink: WorkloadHintSink,
    val flingVelocityThresholdPxPerSec: Float,
) : ModifierNodeElement<WorkloadHintsNode>() {
    override fun create(): WorkloadHintsNode = WorkloadHintsNode(state, sink, flingVelocityThresholdPxPerSec)

    override fun update(node: WorkloadHintsNode) {
        node.updateTarget(state, sink, flingVelocityThresholdPxPerSec)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "parchmentWorkloadHints"
        properties["flingVelocityThresholdPxPerSec"] = flingVelocityThresholdPxPerSec
    }
}

private class WorkloadHintsNode(
    private var state: ParchmentState,
    private var sink: WorkloadHintSink,
    private var flingVelocityThresholdPxPerSec: Float,
) : Modifier.Node() {
    private var dragJob: Job? = null
    private var scrollJob: Job? = null
    private var dispatchedCount: Int = 0

    override fun onAttach() {
        restartObservers()
    }

    override fun onDetach() {
        dragJob?.cancel()
        scrollJob?.cancel()
        dragJob = null
        scrollJob = null
    }

    fun updateTarget(
        nextState: ParchmentState,
        nextSink: WorkloadHintSink,
        nextThreshold: Float,
    ) {
        val changed =
            state !== nextState ||
                sink !== nextSink ||
                flingVelocityThresholdPxPerSec != nextThreshold
        state = nextState
        sink = nextSink
        flingVelocityThresholdPxPerSec = nextThreshold
        if (changed && isAttached) {
            restartObservers()
        }
    }

    private fun restartObservers() {
        dragJob?.cancel()
        scrollJob?.cancel()
        val tracker = WorkloadHintTracker(sink, flingVelocityThresholdPxPerSec)
        val observedState = state
        dragJob =
            coroutineScope.launch {
                observedState.interactionSource.interactions.collect { interaction ->
                    if (interaction is DragInteraction.Start) {
                        if (tracker.onTouchDown()) dispatchedCount++
                    } else if (interaction is DragInteraction.Stop || interaction is DragInteraction.Cancel) {
                        if (!observedState.isScrollInProgress) tracker.onIdle()
                    }
                }
            }
        scrollJob =
            coroutineScope.launch {
                var lastOffset = observedState.scrollOffsetPixels
                var lastTimeMs = SystemClock.uptimeMillis()
                snapshotFlow { observedState.isScrollInProgress to observedState.scrollOffsetPixels }
                    .collect { (scrolling, offset) ->
                        val nowMs = SystemClock.uptimeMillis()
                        val delta = offset - lastOffset
                        val elapsedMs = (nowMs - lastTimeMs).coerceAtLeast(1L)
                        lastOffset = offset
                        lastTimeMs = nowMs
                        if (!scrolling && delta != 0L) {
                            if (tracker.onProgrammaticJump(delta)) dispatchedCount++
                        } else if (scrolling && delta != 0L) {
                            val velocity = abs(delta.toFloat()) * MILLIS_PER_SECOND / elapsedMs.toFloat()
                            if (tracker.onScrollVelocity(velocity)) dispatchedCount++
                        } else if (!scrolling) {
                            tracker.onIdle()
                        }
                    }
            }
    }
}
