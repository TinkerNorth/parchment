// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.content.res.Configuration
import android.os.Build
import androidx.compose.ui.FrameRateCategory
import androidx.compose.ui.Modifier
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.ObserverModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.observeReads
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.preferredFrameRate

/**
 * Resolves the Adaptive Refresh Rate (ARR) [FrameRateCategory] vote for [state]:
 * [FrameRateCategory.High] while [ParchmentState.isScrollInProgress] is active and [enabled] is
 * `true`, and [FrameRateCategory.Default] at rest or when disabled.
 *
 * @param state scroll state shared with the collection
 * @param enabled whether to request a higher frame rate while scrolling
 * @return the high category during an enabled scroll, otherwise the default category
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
 * recomposition on scroll start or stop. Fixed-rate televisions keep the default vote.
 *
 * @param state scroll state shared with the collection
 * @param enabled whether to request a higher frame rate while scrolling
 * @return a modifier that updates the frame-rate vote as scrolling starts and stops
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

internal class ParchmentFrameRateNode(
    private var state: ParchmentState,
) : DelegatingNode(),
    ObserverModifierNode,
    CompositionLocalConsumerModifierNode {
    private var configuration: Configuration? = null
    private var allowHighRate = true
    private var inactiveDelegate: Modifier.Node? = null
    var activeCategory: FrameRateCategory = FrameRateCategory.Default
        private set
    var activeDelegate: Modifier.Node? = null
        private set

    override fun onAttach() {
        syncObservedFrameRate()
    }

    override fun onDetach() {
        activeDelegate?.let { undelegate(it) }
        activeDelegate = null
        inactiveDelegate = null
        activeCategory = FrameRateCategory.Default
        configuration = null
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
            val config = currentValueOf(LocalConfiguration)
            if (configuration !== config) {
                configuration = config
                val mode = config.uiMode and Configuration.UI_MODE_TYPE_MASK
                val television = mode == Configuration.UI_MODE_TYPE_TELEVISION
                allowHighRate = !television || supportsAdaptiveRefresh()
            }
            resolved = resolveParchmentFrameRateCategory(state, enabled = allowHighRate)
        }
        applyCategory(resolved)
    }

    private fun supportsAdaptiveRefresh(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA) return false
        val display = currentValueOf(LocalView).display
        return try {
            display?.hasArrSupport() == true
        } catch (_: RuntimeException) {
            false
        }
    }

    private fun applyCategory(nextCategory: FrameRateCategory) {
        if (activeDelegate != null && activeCategory == nextCategory) return
        val existing = activeDelegate
        if (existing != null) undelegate(existing)
        val next = inactiveDelegate ?: createFrameRateDelegate(nextCategory)
        inactiveDelegate = existing
        activeDelegate = next?.let { delegate(it) }
        activeCategory = nextCategory
    }

    private fun createFrameRateDelegate(category: FrameRateCategory): Modifier.Node? {
        val element =
            Modifier.preferredFrameRate(category).foldIn<ModifierNodeElement<*>?>(null) { acc, item ->
                acc ?: (item as? ModifierNodeElement<*>)
            }
        return element?.create()
    }
}
