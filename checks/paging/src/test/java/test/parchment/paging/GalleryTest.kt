// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package test.parchment.paging

import android.graphics.Canvas
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.allViews
import mobi.parchment.widget.adapterview.listview.ListView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-mdpi")
@LooperMode(LooperMode.Mode.PAUSED)
internal class GalleryTest {
    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val view = ComposeView(controller.get())
    private val surface = Canvas()
    private val visible = mutableStateOf(true)
    private val list: ListView<*>? get() = view.allViews.filterIsInstance<ListView<*>>().firstOrNull()

    @After
    fun close() {
        view.disposeComposition()
        controller.close()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun retryFillsThePlaceholderAndRefreshChangesWhichPhotoOpensThere() {
        val gallery = Gallery()
        val attached = gallery.retryInitialLoad()
        val control = top(attached) / 2f
        gallery.await(Action.RETRY_APPEND) { fourthPhoto() != null }
        assertEquals(6, attached.count)
        val placeholder = requireNotNull(fourthPhoto())
        val slot = top(placeholder) + placeholder.height / 2f
        assertNull(placeholder.photo)
        assertFalse(placeholder.isEnabled || placeholder.isClickable || placeholder.isFocusable)
        tap(slot)
        assertNull(placeholder.opened)
        assertFalse(placeholder.performClick())

        tap(control)
        gallery.await(Action.REFRESH) { fourthPhoto()?.photo == 3L }
        assertEquals(1, gallery.generations.get())
        tap(slot)
        gallery.await(Action.REFRESH) { fourthPhoto()?.opened == 3L }

        tap(control)
        gallery.await(Action.RETRY_REFRESH) { gallery.generations.get() == 2 }
        assertEquals(3L, fourthPhoto()?.photo)
        tap(control)
        gallery.await(Action.REFRESH) { fourthPhoto()?.photo == 99L }
        assertSame(attached, list)
        assertEquals(3L, (attached.getChildAt(0) as PhotoButton).photo)
        tap(slot)
        gallery.await(Action.REFRESH) { fourthPhoto()?.opened == 99L }

        tap(control)
        gallery.await(Action.LOADING) { gallery.blocked.isCompleted }
        visible.value = false
        gallery.await(Action.LOADING) { gallery.cancelled.isCompleted && attached.adapter == null }
    }

    @Test
    fun retryLoadsTheMissingFirstPageWithoutChangingTheLastPage() {
        val gallery = Gallery(startAtEnd = true)
        val attached = gallery.retryInitialLoad()
        val control = top(attached) / 2f
        gallery.await(Action.RETRY_PREPEND) { fourthPhoto()?.photo == 3L }
        assertEquals(6, attached.count)
        val first = attached.getChildAt(0) as PhotoButton
        val slot = top(first) + first.height / 2f
        assertNull(first.photo)
        assertFalse(first.isEnabled || first.isClickable || first.isFocusable)
        tap(slot)
        assertNull(first.opened)

        tap(control)
        gallery.await(Action.LOADING) { gallery.prepending.isCompleted }
        assertNull((attached.getChildAt(0) as PhotoButton).photo)
        assertEquals(3L, fourthPhoto()?.photo)
        gallery.allowPrepend.complete(Unit)
        gallery.await(Action.REFRESH) { (attached.getChildAt(0) as? PhotoButton)?.photo == 0L }
        assertEquals(1, gallery.generations.get())
        assertEquals(6, attached.count)
        assertEquals(3L, fourthPhoto()?.photo)
        tap(slot)
        gallery.await(Action.REFRESH) { (attached.getChildAt(0) as? PhotoButton)?.opened == 0L }
    }

    private fun Gallery.retryInitialLoad(): ListView<*> {
        controller.get().setContentView(view)
        view.setContent { if (visible.value) GalleryScreen(this) }
        await(Action.LOADING) { started.isCompleted && list != null }
        val attached = requireNotNull(list)
        assertSame(rows, attached.adapter)
        assertFalse(rows.hasStableIds())

        allowFailure.complete(Unit)
        await(Action.RETRY_REFRESH)
        assertEquals(0, attached.count)
        tap(top(attached) / 2f)
        return attached
    }

    private fun fourthPhoto(): PhotoButton? = list?.getChildAt(3) as? PhotoButton

    private fun top(target: View): Int {
        val location = IntArray(2)
        view.getLocationInWindow(location)
        val origin = location[1]
        target.getLocationInWindow(location)
        return location[1] - origin
    }

    private fun frame() {
        shadowOf(Looper.getMainLooper()).idleFor(20L, TimeUnit.MILLISECONDS)
        // Compose measures pending AndroidView layout requests during dispatchDraw.
        view.draw(surface)
    }

    private fun Gallery.await(
        action: Action,
        condition: () -> Boolean = { true },
    ) {
        val limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(8)
        while (System.nanoTime() < limit) {
            frame()
            if (rendered == action && condition()) return
            Thread.sleep(8L)
        }
        fail(
            "Waiting for $action. Rendered $rendered, started ${started.isCompleted}, " +
                "list ${list != null}, states ${rows.pages.loadStateFlow.value}",
        )
    }

    private fun tap(y: Float) {
        val now = SystemClock.uptimeMillis()
        val x = view.width / 2f
        val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0)
        val up = MotionEvent.obtain(now, now + 10L, MotionEvent.ACTION_UP, x, y, 0)
        try {
            view.dispatchTouchEvent(down)
            view.dispatchTouchEvent(up)
            frame()
        } finally {
            down.recycle()
            up.recycle()
        }
    }
}
