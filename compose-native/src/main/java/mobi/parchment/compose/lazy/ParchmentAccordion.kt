// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import mobi.parchment.compose.lazy.internal.core.ParchmentA11y
import java.util.Collections

private const val ACCORDION_STATE_EXPANDED = "Expanded"
private const val ACCORDION_STATE_COLLAPSED = "Collapsed"

/**
 * Saveable, snapshot-backed controller managing expanded and collapsed section keys for
 * expandable sections and single-expand accordion groups inside [LazyParchmentList].
 *
 * Reads of [expandedKeys] and [isExpanded] operate in O(1) time against an immutable snapshot-
 * observable set, invalidating only observers that read the changed expansion state.
 *
 * @param initialExpandedKeys initial set of expanded stable 64-bit section keys; when
 *   [singleExpand] is `true` and multiple keys are supplied, only the first key is retained
 * @param singleExpand whether expanding one section automatically collapses all other sections
 */
@Stable
public class ParchmentAccordionState(
    initialExpandedKeys: Set<Long> = emptySet(),
    public val singleExpand: Boolean = false,
) {
    private var expandedKeysState: Set<Long> by mutableStateOf(
        normalizeAccordionKeys(initialExpandedKeys, singleExpand),
    )

    /** Snapshot-backed unmodifiable set of currently expanded stable 64-bit section keys. */
    public val expandedKeys: Set<Long>
        get() = expandedKeysState

    /**
     * Returns whether the section identified by [sectionKey] is currently expanded.
     *
     * @param sectionKey stable 64-bit section identifier
     * @return `true` if [sectionKey] is expanded, `false` otherwise
     */
    public fun isExpanded(sectionKey: Long): Boolean = sectionKey in expandedKeysState

    /**
     * Toggles the expanded state of [sectionKey].
     *
     * When [singleExpand] is `true` and [sectionKey] transitions to expanded, every other expanded
     * section is collapsed in the same atomic snapshot update.
     *
     * @param sectionKey stable 64-bit section identifier to toggle
     * @return the new expanded state (`true` if now expanded, `false` if now collapsed)
     */
    public fun toggle(sectionKey: Long): Boolean {
        val willExpand = sectionKey !in expandedKeysState
        if (willExpand) {
            expand(sectionKey)
        } else {
            collapse(sectionKey)
        }
        return willExpand
    }

    /**
     * Expands the section identified by [sectionKey].
     *
     * When [singleExpand] is `true`, all other sections are collapsed simultaneously.
     *
     * @param sectionKey stable 64-bit section identifier to expand
     */
    public fun expand(sectionKey: Long) {
        val current = expandedKeysState
        if (singleExpand) {
            if (current.size != 1 || sectionKey !in current) {
                expandedKeysState = Collections.singleton(sectionKey)
            }
        } else if (sectionKey !in current) {
            expandedKeysState = Collections.unmodifiableSet(current + sectionKey)
        }
    }

    /**
     * Collapses the section identified by [sectionKey] if it is currently expanded.
     *
     * @param sectionKey stable 64-bit section identifier to collapse
     */
    public fun collapse(sectionKey: Long) {
        val current = expandedKeysState
        if (sectionKey in current) {
            expandedKeysState =
                if (current.size == 1) {
                    emptySet()
                } else {
                    Collections.unmodifiableSet(current - sectionKey)
                }
        }
    }

    /**
     * Expands every key in [sectionKeys], or only the first key when [singleExpand] is `true`.
     *
     * @param sectionKeys collection of stable 64-bit section identifiers to expand
     */
    public fun expandAll(sectionKeys: Collection<Long>) {
        if (sectionKeys.isEmpty()) return
        if (singleExpand) {
            expand(sectionKeys.first())
        } else {
            val current = expandedKeysState
            val combined = current + sectionKeys
            if (combined.size != current.size) {
                expandedKeysState = Collections.unmodifiableSet(combined)
            }
        }
    }

    /** Collapses every currently expanded section. */
    public fun collapseAll() {
        if (expandedKeysState.isNotEmpty()) {
            expandedKeysState = emptySet()
        }
    }

    public companion object {
        /** Saveable [Saver] preserving [singleExpand] mode and [expandedKeys] across recreation. */
        public val Saver: Saver<ParchmentAccordionState, Any> =
            listSaver(
                save = { state ->
                    val keys = state.expandedKeys.toList()
                    List<Any>(keys.size + 1) { index ->
                        if (index == 0) state.singleExpand else keys[index - 1]
                    }
                },
                restore = { saved -> restoreAccordionState(saved) },
            )
    }
}

/**
 * Remembers and saves a [ParchmentAccordionState] across configuration changes and process death.
 *
 * @param initialExpandedKeys initial set of expanded stable 64-bit section keys
 * @param singleExpand whether expanding one section automatically collapses all other sections
 * @return a remembered, saveable [ParchmentAccordionState]
 */
@Composable
public fun rememberParchmentAccordionState(
    initialExpandedKeys: Set<Long> = emptySet(),
    singleExpand: Boolean = false,
): ParchmentAccordionState =
    rememberSaveable(singleExpand, saver = ParchmentAccordionState.Saver) {
        ParchmentAccordionState(
            initialExpandedKeys = initialExpandedKeys,
            singleExpand = singleExpand,
        )
    }

/**
 * Declares an expandable or collapsible section inside [ParchmentListScope].
 *
 * Emits the section header with stable key [sectionKey] (as a pinned [ParchmentListScope.stickyHeader]
 * when [stickyHeader] is `true`, or a regular [ParchmentPatternScope.item] otherwise) wrapped with
 * button role and `"Expanded"` / `"Collapsed"` accessibility state descriptions for TalkBack. When
 * [expanded] is `true`, invokes [content] to emit the section body items with stable keys.
 *
 * @param sectionKey unique stable 64-bit key assigned to the section header
 * @param expanded whether the section body [content] is currently expanded and emitted
 * @param stickyHeader whether the section header participates in sticky pinning
 * @param header composable rendering the section header with its current expanded flag
 * @param content lazy scope builder emitting items when [expanded] is `true`
 */
public fun ParchmentListScope.expandableSection(
    sectionKey: Long,
    expanded: Boolean,
    stickyHeader: Boolean = false,
    header: @Composable ParchmentItemScope.(isExpanded: Boolean) -> Unit,
    content: ParchmentListScope.() -> Unit,
) {
    val collector = this as? ListCollectorScope
    val tracker = collector?.accordionTracker
    val headerContent: @Composable ParchmentItemScope.() -> Unit = {
        AccordionHeaderSlot(
            sectionKey = sectionKey,
            expanded = expanded,
            tracker = tracker,
            itemScope = this,
            header = header,
        )
    }
    if (stickyHeader) {
        stickyHeader(key = sectionKey) { _ -> headerContent() }
    } else {
        item(key = sectionKey) { headerContent() }
    }
    if (expanded) {
        val startChildIndex = collector?.currentItemCount ?: -1
        content()
        if (collector != null && startChildIndex >= 0) {
            collector.recordExpandedSection(sectionKey, startChildIndex)
        }
    }
}

@Composable
private fun AccordionHeaderSlot(
    sectionKey: Long,
    expanded: Boolean,
    tracker: mobi.parchment.compose.lazy.internal.layout.StickyPinTracker?,
    itemScope: ParchmentItemScope,
    header: @Composable ParchmentItemScope.(isExpanded: Boolean) -> Unit,
) {
    val focusRequester = remember(sectionKey) { FocusRequester() }
    if (tracker != null && !expanded) {
        val view = LocalView.current
        SideEffect {
            if (tracker.isPendingHeaderFocus(sectionKey)) {
                val focused = runCatching { focusRequester.requestFocus() }.getOrDefault(false)
                if (focused) {
                    tracker.clearPendingHeaderFocus(sectionKey)
                } else {
                    view.post {
                        if (tracker.isPendingHeaderFocus(sectionKey)) {
                            val posted = runCatching { focusRequester.requestFocus() }.getOrDefault(false)
                            if (posted || !tracker.isPendingHeaderFocus(sectionKey)) {
                                tracker.clearPendingHeaderFocus(sectionKey)
                            }
                        }
                    }
                }
            }
        }
    }
    val resources = LocalResources.current
    val stateLabel =
        if (expanded) {
            ParchmentA11y.string(resources, R.string.parchment_compose_accordion_expanded, ACCORDION_STATE_EXPANDED)
        } else {
            ParchmentA11y.string(resources, R.string.parchment_compose_accordion_collapsed, ACCORDION_STATE_COLLAPSED)
        }
    Box(
        modifier =
            Modifier
                .focusRequester(focusRequester)
                .semantics {
                    role = Role.Button
                    stateDescription = stateLabel
                },
        propagateMinConstraints = true,
    ) {
        itemScope.header(expanded)
    }
}

/**
 * Declares an expandable or collapsible section inside [ParchmentListScope] bound directly to
 * [accordionState].
 *
 * @param sectionKey unique stable 64-bit key identifying this section in [accordionState]
 * @param accordionState hoisted [ParchmentAccordionState] controlling expansion state
 * @param stickyHeader whether the section header participates in sticky pinning
 * @param header composable rendering the section header with its current expanded flag
 * @param content lazy scope builder emitting items while [sectionKey] is expanded
 */
public fun ParchmentListScope.expandableSection(
    sectionKey: Long,
    accordionState: ParchmentAccordionState,
    stickyHeader: Boolean = false,
    header: @Composable ParchmentItemScope.(isExpanded: Boolean) -> Unit,
    content: ParchmentListScope.() -> Unit,
) {
    expandableSection(
        sectionKey = sectionKey,
        expanded = accordionState.isExpanded(sectionKey),
        stickyHeader = stickyHeader,
        header = header,
        content = content,
    )
}

private fun normalizeAccordionKeys(
    initialExpandedKeys: Set<Long>,
    singleExpand: Boolean,
): Set<Long> =
    when {
        initialExpandedKeys.isEmpty() -> emptySet()
        singleExpand -> Collections.singleton(initialExpandedKeys.first())
        else -> Collections.unmodifiableSet(LinkedHashSet(initialExpandedKeys))
    }

private fun restoreAccordionState(saved: List<Any>): ParchmentAccordionState? {
    val singleExpand = saved.firstOrNull() as? Boolean ?: return null
    val keys = LinkedHashSet<Long>((saved.size - 1).coerceAtLeast(0))
    var valid = true
    for (index in 1 until saved.size) {
        val entry = saved[index]
        if (entry is Long) {
            keys += entry
        } else {
            valid = false
            break
        }
    }
    return if (valid) ParchmentAccordionState(initialExpandedKeys = keys, singleExpand = singleExpand) else null
}
