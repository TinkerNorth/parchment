// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.ui.Modifier
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.ObserverModifierNode
import androidx.compose.ui.node.observeReads
import androidx.compose.ui.platform.InspectorInfo
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import mobi.parchment.compose.lazy.internal.core.DEFAULT_FLING_VELOCITY_THRESHOLD_PX_PER_SEC
import mobi.parchment.compose.lazy.internal.core.WorkloadHintTracker
import mobi.parchment.widget.adapterview.WorkloadHintSink

/**
 * Bridges [ParchmentState] scroll bursts (post-idle touch down, fast scroll/fling, programmatic
 * jumps) to Parchment's zero-native [WorkloadHintSink] SPI with idle-dwell and cooldown gating.
 *
 * @param state scroll state shared with the collection
 * @param sink recipient of scroll workload hints
 * @param flingVelocityThresholdPxPerSec minimum speed in pixels per second for a fling hint
 * @return a modifier that reports changes in scrolling workload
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

private const val HASH_MULTIPLIER = 31
private const val NANOS_PER_MS = 1_000_000L

private class WorkloadHintsElement(
    private val state: ParchmentState,
    private val sink: WorkloadHintSink,
    private val flingVelocityThresholdPxPerSec: Float,
) : ModifierNodeElement<WorkloadHintsNode>() {
    override fun create(): WorkloadHintsNode = WorkloadHintsNode(state, sink, flingVelocityThresholdPxPerSec)

    override fun update(node: WorkloadHintsNode) {
        node.updateTarget(state, sink, flingVelocityThresholdPxPerSec)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "parchmentWorkloadHints"
        properties["flingVelocityThresholdPxPerSec"] = flingVelocityThresholdPxPerSec
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        return other is WorkloadHintsElement &&
            state == other.state &&
            sink == other.sink &&
            flingVelocityThresholdPxPerSec == other.flingVelocityThresholdPxPerSec
    }

    override fun hashCode(): Int {
        var result = state.hashCode()
        result = HASH_MULTIPLIER * result + sink.hashCode()
        return HASH_MULTIPLIER * result + flingVelocityThresholdPxPerSec.hashCode()
    }
}

private class WorkloadHintsNode(
    private var state: ParchmentState,
    private var sink: WorkloadHintSink,
    private var flingVelocityThresholdPxPerSec: Float,
) : Modifier.Node(),
    ObserverModifierNode {
    private var dragJob: Job? = null
    private var tracker: WorkloadHintTracker? = null
    private var wasScrolling = false
    private var lastCommandGeneration: Int = 0

    override fun onAttach() {
        restartObservers()
    }

    override fun onDetach() {
        dragJob?.cancel()
        dragJob = null
        tracker = null
    }

    override fun onObservedReadsChanged() {
        if (!isAttached) return
        observeScrollState(dispatch = true)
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

    private fun nowNanos(): Long = state.scrollEngine.velocityClockNanos?.invoke() ?: System.nanoTime()

    private fun restartObservers() {
        dragJob?.cancel()
        val activeTracker = WorkloadHintTracker(sink, flingVelocityThresholdPxPerSec) { nowNanos() / NANOS_PER_MS }
        tracker = activeTracker
        val observedState = state
        dragJob =
            coroutineScope.launch {
                observedState.interactionSource.interactions.collect { interaction ->
                    if (interaction is DragInteraction.Start) {
                        activeTracker.recordTouchDown()
                    } else if (interaction is DragInteraction.Stop || interaction is DragInteraction.Cancel) {
                        if (!observedState.isScrollInProgress) {
                            // Stop can arrive before the snapshot containing the last drag movement.
                            onObservedReadsChanged()
                        }
                    }
                }
            }
        observeScrollState(dispatch = false)
    }

    private fun observeScrollState(dispatch: Boolean) {
        var scrolling = false
        var offset = 0L
        var commandGeneration = 0
        observeReads {
            scrolling = state.isScrollInProgress
            offset = state.scrollOffsetPixels
            commandGeneration = state.scrollCommandGeneration
        }
        val commandChanged = commandGeneration != lastCommandGeneration
        val sample = scrolling || wasScrolling
        wasScrolling = scrolling
        lastCommandGeneration = commandGeneration
        if (!dispatch) return
        val activeTracker = tracker ?: return
        // A final movement and the transition to idle may share a snapshot. Only a command
        // identifies a jump. Raw input and layout corrections also change the idle offset.
        if (commandChanged) {
            activeTracker.recordProgrammaticJump()
        } else if (sample) {
            activeTracker.recordScrollSample(offset, nowNanos())
        }
        if (!scrolling) activeTracker.onIdle()
    }
}
