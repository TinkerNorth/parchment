// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.internal.focus

import android.graphics.Rect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusEnterExitScope
import androidx.compose.ui.focus.FocusProperties
import androidx.compose.ui.focus.FocusPropertiesModifierNode
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusRequesterModifierNode
import androidx.compose.ui.focus.FocusTargetModifierNode
import androidx.compose.ui.focus.Focusability
import androidx.compose.ui.focus.requestFocus
import androidx.compose.ui.focus.restoreFocusedChild
import androidx.compose.ui.focus.saveFocusedChild
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.relocation.bringIntoView
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import mobi.parchment.compose.lazy.ParchmentLayoutInfo
import mobi.parchment.compose.lazy.ParchmentState

/** One bounded, layout-local pin. Pinning a nested shelf's parent would retain every visited row. */
internal class ParchmentFocusMemory {
    private var target: ItemNode? = null

    @JvmField internal var focused: ItemNode? = null
    private var morphTarget: ItemNode? = null

    @JvmField var focusedKey: Any? = null

    @JvmField var pendingMorphHandoff: Any? = null

    @JvmField var pendingHeader: Long? = null

    @JvmField var restorationKey: Any? = null
    private var before = 0L
    private var after = 0
    private var reveal: Job? = null
    private var enabled = false
    private var pinned = FocusNav.EMPTY_PINNED_INDICES
    var key: Any? by mutableStateOf(null)
        private set

    val hasActivePlacementWatch: Boolean
        get() = pendingHeader != null || pendingMorphHandoff != null || restorationKey != null

    fun pin(index: Int): IntArray {
        if (pinned.isEmpty() || pinned[0] != index) pinned = intArrayOf(index)
        return pinned
    }

    fun setRestorationEnabled(value: Boolean) {
        enabled = value
        val nextKey = if (value) focusedKey else null
        restorationKey = nextKey
        key = nextKey
        target = if (value) focused else null
    }

    fun onFocusChanged(
        itemKey: Any,
        node: ItemNode,
        hasFocus: Boolean,
    ) {
        if (hasFocus) {
            pendingHeader = null
            cancelMorphHandoff()
            focusedKey = itemKey
            focused = node
            if (enabled) {
                restorationKey = itemKey
                key = itemKey
                target = node
            }
        } else if (focused === node) {
            clearFocusedItem()
        }
    }

    private fun clearFocusedItem() {
        focusedKey = null
        focused = null
        reveal?.cancel()
        reveal = null
    }

    // Padding-only IME changes do not shrink Compose's scrollable node, so it issues no new request.
    fun updateInsets(info: ParchmentLayoutInfo) {
        val leading = info.beforeContentPadding.toLong() + info.viewportOriginPx
        val shrank = leading > before || info.afterContentPadding > after
        before = leading
        after = info.afterContentPadding
        val item = focused ?: return
        if (!shrank || !item.isAttached || reveal?.isActive == true) return
        reveal =
            item.coroutineScope.launch {
                withFrameNanos {}
                if (!item.isAttached || focused !== item) return@launch
                // The IME can grow mid-scroll. Reuse scratch geometry while rechecking the
                // field and caret against the latest insets on each request.
                val bounds = Rect()
                val transform = Matrix()
                item.bringIntoView {
                    if (item.isAttached && focused === item) item.focusedBounds(bounds, transform) else null
                }
            }
    }

    fun onPlaced(
        itemKey: Any,
        node: ItemNode,
    ) {
        val header = pendingHeader
        if (header != null && itemKey == header) {
            node.coroutineScope.launch {
                if (node.isAttached && itemKey == pendingHeader) {
                    pendingHeader = null
                    if (!node.requestFocus()) return@launch
                }
            }
        }
        val morph = pendingMorphHandoff
        if (morph != null && itemKey == morph) morphTarget = node
        val restore = restorationKey
        if (restore != null && itemKey == restore) target = node
    }

    fun cancelMorphHandoff() {
        pendingMorphHandoff = null
        morphTarget = null
    }

    fun finishMorphHandoff(): Boolean {
        val item = morphTarget ?: return false
        cancelMorphHandoff()
        return item.isAttached && item.requestFocus()
    }

    fun detach(node: ItemNode) {
        if (morphTarget === node) morphTarget = null
        if (target === node) target = null
        if (focused === node) {
            node.onFocusedItemRemoved()
            clearFocusedItem()
        }
    }

    fun restore(): Boolean {
        val item = target
        return item != null && item.isAttached && item.requestFocus()
    }
}

/** Replace the standalone group with restoration on the scrollable's own non-focusable target. */
internal fun Modifier.retargetTvFocusGroup(state: ParchmentState): Modifier {
    if (!any { it is TvFocusGroupElement }) return this
    var fallback: FocusRequester? = null
    val stripped =
        foldIn<Modifier>(Modifier) { chain, element ->
            if (element is TvFocusGroupElement) {
                if (fallback == null) fallback = element.fallback
                chain
            } else {
                chain.then(element)
            }
        }
    return stripped.then(TvFocusGroupElement(checkNotNull(fallback), state))
}

internal class TvFocusGroupElement(
    @JvmField val fallback: FocusRequester,
    @JvmField val state: ParchmentState? = null,
) : ModifierNodeElement<ParchmentScrollFocusRestorerNode>() {
    override fun create(): ParchmentScrollFocusRestorerNode = ParchmentScrollFocusRestorerNode(this)

    override fun update(node: ParchmentScrollFocusRestorerNode) {
        node.update(this)
    }

    override fun equals(other: Any?): Boolean {
        if (other !is TvFocusGroupElement) return false
        return state === other.state && fallback === other.fallback
    }

    override fun hashCode(): Int = fallback.hashCode() xor state.hashCode()

    override fun InspectorInfo.inspectableProperties() {
        name = "parchmentTvFocusGroup"
    }
}

internal class ParchmentScrollFocusRestorerNode(
    private var group: TvFocusGroupElement,
) : DelegatingNode(),
    FocusPropertiesModifierNode,
    FocusRequesterModifierNode {
    private var boundary: FocusTargetModifierNode? = null

    init {
        updateBoundary()
    }

    fun update(next: TvFocusGroupElement) {
        val previous = group.state
        group = next
        if (previous !== next.state) {
            previous?.focusMemory?.setRestorationEnabled(false)
            updateBoundary()
            if (isAttached) next.state?.focusMemory?.setRestorationEnabled(true)
        }
    }

    // A plain container (for example, a navigation column) needs its own focus boundary.
    private fun updateBoundary() {
        if (group.state == null) {
            boundary = delegate(FocusTargetModifierNode(Focusability.Never))
        } else {
            boundary?.let { undelegate(it) }
            boundary = null
        }
    }

    override fun onAttach() {
        group.state?.focusMemory?.setRestorationEnabled(true)
    }

    override fun onDetach() {
        group.state?.focusMemory?.setRestorationEnabled(false)
    }

    override fun applyFocusProperties(focusProperties: FocusProperties) {
        if (group.state == null) {
            focusProperties.onExit = onExit@{
                if (!saveFocusedChild()) return@onExit
            }
        }
        focusProperties.onEnter = {
            val state = group.state
            if (state?.suppressOffscreenPinned != true) {
                val restored = state?.focusMemory?.restore() ?: restoreFocusedChild()
                if (!restored) useFallback(group.fallback)
            }
        }
    }
}

internal fun FocusEnterExitScope.useFallback(fallback: FocusRequester) {
    when (fallback) {
        FocusRequester.Default -> Unit
        FocusRequester.Cancel -> cancelFocusChange()
        else -> if (!fallback.requestFocus()) return
    }
}
