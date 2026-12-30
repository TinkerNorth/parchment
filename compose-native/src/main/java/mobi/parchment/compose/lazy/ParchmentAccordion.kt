// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.collection.mutableLongSetOf
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import mobi.parchment.compose.lazy.internal.core.ParchmentA11y
import mobi.parchment.compose.lazy.library.R as NativeR

private const val MAX_SAVED_KEYS = 64
private val NO_KEYS = ParchmentKeySet()
private const val ACCORDION_STATE_EXPANDED = "Expanded"
private const val ACCORDION_STATE_COLLAPSED = "Collapsed"

/**
 * Saveable, snapshot-backed controller managing expanded and collapsed section keys for
 * expandable sections and single-expand accordion groups inside [LazyParchmentList].
 *
 * Reads of [expandedKeys] and [isExpanded] use an immutable snapshot. The saver preserves
 * the first 64 expanded keys in insertion order. Live expansion has no such limit.
 *
 * @param initialExpandedKeys initial set of expanded stable 64-bit section keys; when
 *   [singleExpand] is `true` and multiple keys are supplied, only the first key is retained
 * @param singleExpand whether expanding one section automatically collapses all other sections
 */
@Stable
public class ParchmentAccordionState(
    initialExpandedKeys: ParchmentKeySet = NO_KEYS,
    public val singleExpand: Boolean = false,
) {
    private var expandedKeysState by mutableStateOf(
        if (singleExpand && initialExpandedKeys.size > 1) {
            ParchmentKeySet(initialExpandedKeys.first())
        } else {
            initialExpandedKeys
        },
    )

    /** Snapshot-backed unmodifiable set of currently expanded stable 64-bit section keys. */
    public val expandedKeys: ParchmentKeySet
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
        if (sectionKey !in current) {
            expandedKeysState = if (singleExpand) ParchmentKeySet(sectionKey) else current.append(1) { sectionKey }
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
            expandedKeysState = if (current.size == 1) NO_KEYS else current.excluding(mutableLongSetOf(sectionKey))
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
            val keys = sectionKeys.iterator()
            expandedKeysState = current.append(sectionKeys.size) { keys.next() }
        }
    }

    /** Collapses every currently expanded section. */
    public fun collapseAll() {
        expandedKeysState = NO_KEYS
    }

    public companion object {
        /** Saves [singleExpand] and up to 64 expanded section keys in insertion order. */
        public val Saver: Saver<ParchmentAccordionState, Any> =
            Saver(
                save = { state ->
                    val keys = state.expandedKeys
                    val saved = LongArray(minOf(MAX_SAVED_KEYS, keys.size)) { keys.ordered[it] }
                    arrayListOf(state.singleExpand, saved)
                },
                restore = { saved -> restoreAccordionState(saved) },
            )
    }
}

private fun restoreAccordionState(saved: Any): ParchmentAccordionState? {
    if (saved !is List<*> || saved.size != 2) return null
    val single = saved[0]
    val keys = saved[1]
    return if (single is Boolean && keys is LongArray && keys.size <= MAX_SAVED_KEYS) {
        ParchmentAccordionState(ParchmentKeySet.from(keys), single)
    } else {
        null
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
    initialExpandedKeys: ParchmentKeySet = NO_KEYS,
    singleExpand: Boolean = false,
): ParchmentAccordionState =
    rememberSaveable(singleExpand, saver = ParchmentAccordionState.Saver) {
        ParchmentAccordionState(
            initialExpandedKeys = initialExpandedKeys,
            singleExpand = singleExpand,
        )
    }

@Composable
internal fun Modifier.accordionHeaderSemantics(expanded: Boolean): Modifier {
    val resources = LocalResources.current
    val stateLabel =
        if (expanded) {
            ParchmentA11y.string(
                resources,
                NativeR.string.parchment_compose_accordion_expanded,
                ACCORDION_STATE_EXPANDED,
            )
        } else {
            ParchmentA11y.string(
                resources,
                NativeR.string.parchment_compose_accordion_collapsed,
                ACCORDION_STATE_COLLAPSED,
            )
        }
    return semantics(mergeDescendants = true) {
        role = Role.Button
        stateDescription = stateLabel
    }
}

/**
 * Declares an expandable or collapsible section inside [ParchmentListScope] bound directly to
 * [accordionState].
 *
 * @param sectionKey unique stable 64-bit key identifying this section in [accordionState]
 * @param accordionState hoisted [ParchmentAccordionState] controlling expansion state
 * @param stickyHeader whether the section header participates in sticky pinning
 * @param header Render the expanded flag and apply the supplied modifier to the clickable header.
 * @param content lazy scope builder emitting items while [sectionKey] is expanded
 */
public fun ParchmentListScope.expandableSection(
    sectionKey: Long,
    accordionState: ParchmentAccordionState,
    stickyHeader: Boolean = false,
    header: @Composable ParchmentItemScope.(isExpanded: Boolean, headerModifier: Modifier) -> Unit,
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
