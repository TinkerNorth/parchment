// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.os.Looper
import android.view.View
import android.widget.Adapter
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.OnActivePlaybackItemListener
import mobi.parchment.widget.adapterview.Orientation
import mobi.parchment.widget.adapterview.ParallaxView
import mobi.parchment.widget.adapterview.PlaybackFocusConfig
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.SnapPosition
import mobi.parchment.widget.adapterview.listview.ListView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35, 36])
internal class ComposeHostLifecycleTest {
    @Test
    fun releasingParallaxClearsAdaptersWithoutRetainingTheStageInAStaticRegistry() {
        withComposition { root ->
            val controller = ParchmentParallaxController(ShelfStateStore())
            val layers = ParallaxLayers(BridgeTestAdapter(3), BridgeTestAdapter(6))
            root.setContent { ParchmentParallax(1L, layers, controller, Modifier.fillMaxSize()) }
            layout(root)
            val front = requireNotNull(controller.attachedView)
            val stage = front.parent as ParallaxView
            val back = stage.getChildAt(0) as ListView<*>
            assertSame(layers.foreground, front.adapter)
            assertSame(layers.background, back.adapter)

            root.disposeComposition()
            assertFalse(controller.isAttached)
            assertNull(front.adapter)
            assertNull(back.adapter)
            // Each child retains its parent, even after disposal. Check the actual retention path
            // directly, without depending on the timing of GC or Robolectric's activity teardown.
            val owner = Class.forName("mobi.parchment.compose.ParchmentParallaxKt")
            for (field in owner.declaredFields) {
                if (Map::class.java.isAssignableFrom(field.type)) {
                    field.isAccessible = true
                    val registry = field.get(null) as Map<*, *>
                    assertFalse("Static ${field.name} retains the released stage", registry.containsKey(stage))
                }
            }
        }
    }

    @Test
    fun directHostDisablesSelectionBeforeSwappingToAnAdapterWithoutStableIds() {
        verifySelectionAndAdapterChange(ParchmentNestedScroll.NONE)
    }

    @Test
    fun nestedHostDisablesSelectionBeforeSwappingToAnAdapterWithoutStableIds() {
        verifySelectionAndAdapterChange(ParchmentNestedScroll.DRAG_AND_FLING)
    }

    private fun verifySelectionAndAdapterChange(mode: ParchmentNestedScroll) {
        withComposition { root ->
            val controller = ParchmentListController(ShelfStateStore())
            val stable = BridgeTestAdapter(10)
            val positional = BridgeTestAdapter(6, stableIds = false)
            val selecting = mutableStateOf(true)
            root.setContent {
                ParchmentList(
                    listId = 7L,
                    adapter = if (selecting.value) stable else positional,
                    controller = controller,
                    modifier = Modifier.fillMaxSize(),
                    callbacks = ParchmentItemCallbacks(multiSelectEnabled = selecting.value),
                    nestedScroll = mode,
                )
            }
            layout(root)
            val host = requireNotNull(controller.attachedView)
            controller.setItemChecked(1, true)
            assertEquals(listOf(stable.getItemId(1)), controller.checkedItemIds)

            selecting.value = false
            layout(root)
            assertSame(host, controller.attachedView)
            assertSame(positional, host.adapter)
            assertFalse(host.isMultiSelectEnabled)
            assertTrue(controller.checkedItemIds.isEmpty())

            selecting.value = true
            layout(root)
            assertSame(stable, host.adapter)
            assertTrue(host.isMultiSelectEnabled)
            assertTrue(controller.checkedItemIds.isEmpty())
        }
    }

    @Test
    fun finalPauseMayCloseItsOwnHandleWithoutSkippingOtherObservers() {
        withPlaybackHost { controller, host ->
            val listener = CloseOnPause()
            val first = controller.observePlaybackFocus(immediate, listener = listener)
            listener.handle = first
            val second = controller.observePlaybackFocus(immediate, listener = noOpListener)
            first.evaluateNow()
            second.evaluateNow()
            assertTrue(first.activePosition >= 0)
            assertTrue(second.activePosition >= 0)

            controller.bridge.detach(host)
            assertTrue(first.isClosed)
            assertEquals(AbstractAdapterView.INVALID_POSITION, second.activePosition)
            controller.bridge.attach(host)
            second.evaluateNow()
            assertTrue(second.activePosition >= 0)
            second.close()
        }
    }

    @Test
    fun observerRegisteredDuringFinalPauseWaitsForTheNextAttachment() {
        withPlaybackHost { controller, host ->
            lateinit var next: ParchmentPlaybackFocusHandle
            val first =
                controller.observePlaybackFocus(immediate) { position, _, _, _, _ ->
                    if (position == AbstractAdapterView.INVALID_POSITION) {
                        next = controller.observePlaybackFocus(immediate, listener = noOpListener)
                    }
                }
            first.evaluateNow()
            assertTrue(first.activePosition >= 0)

            controller.bridge.detach(host)
            next.evaluateNow()
            assertEquals(AbstractAdapterView.INVALID_POSITION, next.activePosition)
            first.close()
            controller.bridge.attach(host)
            next.evaluateNow()
            assertTrue(next.activePosition >= 0)
            next.close()
        }
    }

    private val immediate = PlaybackFocusConfig.Builder().dwellMillis(0L).build()
    private val noOpListener = OnActivePlaybackItemListener { _, _, _, _, _ -> }

    private class CloseOnPause : OnActivePlaybackItemListener {
        var handle: ParchmentPlaybackFocusHandle? = null

        override fun onActivePlaybackItemChanged(
            activePosition: Int,
            activeStableId: Long,
            nextCandidatePosition: Int,
            nextCandidateStableId: Long,
            scrollingTooFast: Boolean,
        ) {
            if (activePosition == AbstractAdapterView.INVALID_POSITION) handle?.close()
        }
    }

    private fun withPlaybackHost(test: (ParchmentListController, ListView<Adapter>) -> Unit) {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val controller = ParchmentListController(ShelfStateStore())
        val host = ListView<Adapter>(activity.get(), Orientation.vertical, SnapPosition.onScreen)
        try {
            host.adapter = BridgeTestAdapter(10)
            activity.get().setContentView(host)
            layout(host)
            // Robolectric can leave an attached window invisible to the playback evaluator.
            val attachInfo = requireNotNull(ReflectionHelpers.getField<Any?>(host, "mAttachInfo"))
            ReflectionHelpers.setField(attachInfo, "mWindowVisibility", View.VISIBLE)
            controller.bridge.attach(host)
            test(controller, host)
        } finally {
            controller.bridge.detach(host)
            activity.close()
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    private fun withComposition(test: (ComposeView) -> Unit) {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val root = ComposeView(activity.get())
        try {
            activity.get().setContentView(root)
            test(root)
        } finally {
            root.disposeComposition()
            activity.close()
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    private fun layout(view: View) {
        val width = View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY)
        val height = View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY)
        view.measure(width, height)
        view.layout(0, 0, 360, 480)
        shadowOf(Looper.getMainLooper()).idle()
    }
}
