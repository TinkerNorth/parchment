// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ComposeViewContext
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.customview.poolingcontainer.callPoolingContainerOnRelease
import androidx.customview.poolingcontainer.isPoolingContainer
import mobi.parchment.widget.adapterview.RowLifecycle

/**
 * Pooled Compose adapter row implementing [RowLifecycle] and AndroidX pooling-container disposal.
 *
 * Rebinding with [bindContent] updates a single [ComposeView] composition and isolates remembered
 * state per `itemKey` via [key] without repeated `ComposeView.setContent` calls.
 */
public class ParchmentComposeRow
    @JvmOverloads
    constructor(
        context: Context,
        attrs: AttributeSet? = null,
        defStyleAttr: Int = 0,
    ) : FrameLayout(context, attrs, defStyleAttr),
        RowLifecycle {
        private val composeView = ComposeView(context)
        private val hierarchyObserver = RowHierarchyObserver(this)
        private var viewContext: ComposeViewContext? = null
        private var contentInstalled = false
        private var boundSlot by mutableStateOf<BoundRowSlot?>(null)

        init {
            isPoolingContainer = true
            super.setOnHierarchyChangeListener(hierarchyObserver)
            composeView.setViewCompositionStrategy(
                ViewCompositionStrategy.DisposeOnDetachedFromWindowOrReleasedFromPool,
            )
            addView(composeView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        }

        /** Whether the internal [ComposeView] currently holds an active composition. */
        public val hasComposition: Boolean
            get() = composeView.hasComposition

        override fun setOnHierarchyChangeListener(listener: OnHierarchyChangeListener?) {
            hierarchyObserver.delegate = listener
        }

        /**
         * Supplies an attached [ComposeViewContext] so detached measurement and prefetch can create
         * the row's composition before window attachment.
         */
        public fun setComposeViewContext(context: ComposeViewContext?) {
            if (viewContext != context && composeView.hasComposition) {
                composeView.disposeComposition()
            }
            viewContext = context
            if (context != null && contentInstalled && !composeView.hasComposition) {
                composeView.createComposition(context)
            }
        }

        /**
         * Binds [content] for [itemKey] on the single internal composition, isolating `remember` state
         * across distinct keys.
         */
        public fun bindContent(
            itemKey: Any,
            content: @Composable () -> Unit,
        ) {
            boundSlot = BoundRowSlot(itemKey, content)
            if (!contentInstalled) {
                contentInstalled = true
                composeView.setContent {
                    val slot = boundSlot
                    if (slot != null) {
                        key(slot.itemKey) {
                            slot.content()
                        }
                    }
                }
            }
            if (!composeView.hasComposition) {
                val hostContext = viewContext
                if (hostContext != null) {
                    composeView.createComposition(hostContext)
                } else if (composeView.isAttachedToWindow) {
                    composeView.createComposition()
                }
            }
        }

        override fun onRowUnbound() {
            boundSlot = null
        }

        override fun onRowReleased() {
            boundSlot = null
            viewContext = null
            callPoolingContainerOnRelease()
        }

        private fun handleChildRemoved(child: View) {
            if (child === composeView) {
                boundSlot = null
            }
            child.callPoolingContainerOnRelease()
        }

        private class RowHierarchyObserver(
            private val owner: ParchmentComposeRow,
        ) : OnHierarchyChangeListener {
            var delegate: OnHierarchyChangeListener? = null

            override fun onChildViewAdded(
                parent: View,
                child: View,
            ) {
                delegate?.onChildViewAdded(parent, child)
            }

            override fun onChildViewRemoved(
                parent: View,
                child: View,
            ) {
                owner.handleChildRemoved(child)
                delegate?.onChildViewRemoved(parent, child)
            }
        }
    }

private data class BoundRowSlot(
    val itemKey: Any,
    val content: @Composable () -> Unit,
)
