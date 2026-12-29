// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.ui.FrameRateCategory
import androidx.compose.ui.Modifier
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.ObserverModifierNode
import androidx.compose.ui.node.observeReads
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.preferredFrameRate

/**
 * Resolves the Adaptive Refresh Rate (ARR) [FrameRateCategory] vote for [state]:
 * [FrameRateCategory.High] while [ParchmentState.isScrollInProgress] is active and [enabled] is
 * `true`, and [FrameRateCategory.Default] at rest or when disabled.
 */
public fun resolveParchmentFrameRateCategory(
    state: ParchmentState,
    enabled: Boolean = true,
): FrameRateCategory =
    if (enabled && state.isScrollInProgress) {
        FrameRateCategory.High
    } else {
        FrameRateCategory.Default
    }

/**
 * Opt-in Adaptive Refresh Rate (ARR) frame-rate voting modifier backed by Compose UI's
 * [preferredFrameRate] API. Votes [FrameRateCategory.High] only while [state] is actively
 * scrolling and returns to [FrameRateCategory.Default] at rest without triggering caller
 * recomposition on scroll start or stop.
 */
public fun Modifier.parchmentFrameRate(
    state: ParchmentState,
    enabled: Boolean = true,
): Modifier {
    if (!enabled) return this
    return this.then(ParchmentFrameRateElement(state))
}

private class ParchmentFrameRateElement(
    private val state: ParchmentState,
) : ModifierNodeElement<ParchmentFrameRateNode>() {
    override fun create(): ParchmentFrameRateNode = ParchmentFrameRateNode(state)

    override fun update(node: ParchmentFrameRateNode) {
        node.updateTarget(state)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "parchmentFrameRate"
        properties["state"] = state
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        return other is ParchmentFrameRateElement && state == other.state
    }

    override fun hashCode(): Int = state.hashCode()
}

private class ParchmentFrameRateNode(
    private var state: ParchmentState,
) : DelegatingNode(),
    ObserverModifierNode {
    private var hasActiveVote: Boolean = false
    private var activeCategory: FrameRateCategory = FrameRateCategory.Default
    private var activeDelegate: Modifier.Node? = null

    override fun onAttach() {
        syncObservedFrameRate()
    }

    override fun onObservedReadsChanged() {
        if (!isAttached) return
        syncObservedFrameRate()
    }

    fun updateTarget(nextState: ParchmentState) {
        if (state === nextState) return
        state = nextState
        if (isAttached) {
            syncObservedFrameRate()
        }
    }

    private fun syncObservedFrameRate() {
        var resolved = FrameRateCategory.Default
        observeReads {
            resolved = resolveParchmentFrameRateCategory(state, enabled = true)
        }
        applyCategory(resolved)
    }

    private fun applyCategory(nextCategory: FrameRateCategory) {
        if (hasActiveVote && activeCategory == nextCategory) return
        val existing = activeDelegate
        if (existing != null) {
            undelegate(existing)
            activeDelegate = null
        }
        val delegateNode = createFrameRateDelegate(nextCategory)
        if (delegateNode != null) {
            activeDelegate = delegate(delegateNode)
        }
        activeCategory = nextCategory
        hasActiveVote = true
    }

    private fun createFrameRateDelegate(category: FrameRateCategory): Modifier.Node? {
        val element =
            Modifier.preferredFrameRate(category).foldIn<ModifierNodeElement<*>?>(null) { acc, item ->
                acc ?: (item as? ModifierNodeElement<*>)
            }
        return element?.create()
    }
}
