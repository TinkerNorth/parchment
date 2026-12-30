// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.content.res.Configuration
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.FrameRateCategory
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.ObserverModifierNode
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
 * recomposition on scroll start or stop. On fixed-rate televisions this modifier adds
 * neither a frame-rate vote nor a graphics layer.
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
    return composed {
        if (allowsFrameRateVote()) withFrameRateVote(state) else this
    }
}

@Composable
private fun allowsFrameRateVote(): Boolean {
    val config = LocalConfiguration.current
    val television = (config.uiMode and Configuration.UI_MODE_TYPE_MASK) == Configuration.UI_MODE_TYPE_TELEVISION
    return when {
        !television -> true
        Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA -> false
        else -> {
            val display = LocalView.current.display
            remember(config, display) {
                try {
                    display?.hasArrSupport() == true
                } catch (_: RuntimeException) {
                    false
                }
            }
        }
    }
}

/**
 * Compose owns the layer and the vote. Keep every shared element in its original position so
 * the vote targets the same layer as [preferredFrameRate]. Only the elements that differ between
 * categories need to observe scrolling. Do not depend on Compose's private node names or order.
 */
private object FrameRateChain {
    val resting = elements(FrameRateCategory.Default)
    val scrolling = elements(FrameRateCategory.High)

    private fun elements(category: FrameRateCategory): List<Modifier.Element> =
        Modifier.preferredFrameRate(category).foldIn(mutableListOf<Modifier.Element>()) { elements, element ->
            elements.apply { add(element) }
        }
}

private fun Modifier.withFrameRateVote(state: ParchmentState): Modifier {
    val resting = FrameRateChain.resting
    val scrolling = FrameRateChain.scrolling
    // If another Compose version changes the chain shape, prefer its complete implementation.
    val chain = if (resting.size == scrolling.size) pairedFrameRateVotes(state) else null
    return chain ?: preferredFrameRate(resolveParchmentFrameRateCategory(state))
}

private fun Modifier.pairedFrameRateVotes(state: ParchmentState): Modifier? {
    var result = this
    for (index in FrameRateChain.resting.indices) {
        val idle = FrameRateChain.resting[index]
        val active = FrameRateChain.scrolling[index]
        val element =
            when {
                idle == active -> idle
                idle is ModifierNodeElement<*> && active is ModifierNodeElement<*> ->
                    ParchmentFrameRateElement(state, idle, active)
                else -> return null
            }
        result = result.then(element)
    }
    return result
}

private data class ParchmentFrameRateElement(
    val state: ParchmentState,
    val resting: ModifierNodeElement<*>,
    val scrolling: ModifierNodeElement<*>,
) : ModifierNodeElement<ParchmentFrameRateNode>() {
    override fun create(): ParchmentFrameRateNode = ParchmentFrameRateNode(this)

    override fun update(node: ParchmentFrameRateNode) {
        node.updateTarget(this)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "parchmentFrameRate"
        properties["state"] = state
    }
}

private class ParchmentFrameRateNode(
    private var target: ParchmentFrameRateElement,
) : DelegatingNode(),
    ObserverModifierNode {
    private var current: Modifier.Node? = null
    private var alternate: Modifier.Node? = null
    private var scrolling = false

    override fun onAttach() {
        syncVote()
    }

    override fun onDetach() {
        current?.let { undelegate(it) }
        current = null
        alternate = null
    }

    override fun onObservedReadsChanged() {
        if (isAttached) syncVote()
    }

    fun updateTarget(next: ParchmentFrameRateElement) {
        target = next
        if (isAttached) syncVote()
    }

    private fun syncVote() {
        var active = false
        observeReads { active = target.state.isScrollInProgress }
        val previous = current
        if (previous != null && scrolling == active) return
        if (previous != null) undelegate(previous)
        val element = if (active) target.scrolling else target.resting
        current = delegate(alternate ?: element.create())
        alternate = previous
        scrolling = active
    }
}
