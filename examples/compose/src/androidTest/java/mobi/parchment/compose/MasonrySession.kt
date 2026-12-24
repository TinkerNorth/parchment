// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.view.allViews
import androidx.core.view.isNotEmpty
import androidx.core.view.updateLayoutParams
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.withTimeout
import mobi.parchment.widget.adapterview.AdaptiveMasonry
import mobi.parchment.widget.adapterview.masonrygridview.MasonryGridView
import org.junit.Assert.assertEquals

internal suspend fun mountMasonry(
    screen: ShelfConsumerActivity,
    width: Int,
    height: Int,
    direction: LayoutDirection,
    compose: Boolean,
): MasonrySession {
    val resolved = if (direction == LayoutDirection.Rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
    val host = ComposeView(screen)
    host.layoutDirection = resolved
    val session = MasonrySession(host, compose)
    val cards = GalleryCards(GalleryLayout.MASONRY, itemCount = 48)
    host.setContent { MasonryPrints(cards, compose, session::onReady) }
    screen.setContentView(host, ViewGroup.LayoutParams(width, height))
    session.awaitLayout()
    assertEquals(resolved, host.layoutDirection)
    assertEquals(width, host.width)
    assertEquals(height, host.height)
    return session
}

internal class MasonrySession(
    val host: ComposeView,
    private val compose: Boolean,
) {
    private lateinit var native: AdaptiveMasonry
    private val views get() = host.allViews.filterIsInstance<MasonryGridView<*>>()
    val offset: Long get() = if (compose) native.scroll.offset else views.single().scrollOffsetPixels
    val isScrolling: Boolean get() = compose && native.scroll.state.isScrollInProgress

    fun onReady(grid: AdaptiveMasonry) {
        native = grid
    }

    suspend fun awaitLayout() = host.awaitPhotoLayout(compose, ::ready)

    private fun ready(): Boolean =
        if (compose) {
            ::native.isInitialized && native.scroll.host != null
        } else {
            val grid = views.singleOrNull()
            val hasArea = host.width > 0 && host.height > 0
            grid != null && grid.isNotEmpty() == hasArea && !grid.isLayoutRequested
        }

    suspend fun resize(
        width: Int,
        height: Int,
    ) {
        host.updateLayoutParams {
            this.width = width
            this.height = height
        }
        awaitLayout()
        assertEquals(width, host.width)
        assertEquals(height, host.height)
    }

    suspend fun move(delta: Int) {
        if (compose) {
            assertEquals(delta.toFloat(), native.scroll.state.scrollBy(delta.toFloat()), 0f)
        } else {
            assertEquals(delta, views.single().scrollByPixels(delta))
        }
        awaitLayout()
    }

    suspend fun jump(
        index: Int,
        edge: Int,
    ) {
        if (compose) native.jump(index, edge) else views.single().scrollToPositionWithOffset(index, edge)
        awaitLayout()
    }

    fun prints(): Map<Long, GalleryPrint> = if (compose) galleryCompose(host) else galleryViews(host, views.single())
}

internal suspend fun ComposeView.awaitPhotoLayout(
    compose: Boolean,
    ready: () -> Boolean,
) {
    withTimeout(8_000) {
        do {
            awaitFrame()
        } while (!isLaidOut || isLayoutRequested || !ready())
    }
    if (compose) {
        Snapshot.sendApplyNotifications()
        (getChildAt(0) as RootForTest).measureAndLayoutForTest()
    }
}
