// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ComposeViewContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
internal class ParchmentComposeRowTest {
    @Test
    fun unboundAndReleasedRowsDoNotEagerlyCreateCompositionOnComposeViewContext() {
        withRowHost { activity, host ->
            val ctxA = ComposeViewContext(host)
            val ctxB = ComposeViewContext(host)
            val row = ParchmentComposeRow(activity)
            var disposals = 0
            var rendered = -1L

            // Fresh row before bindContent stores context without creating a composition.
            row.setComposeViewContext(ctxA)
            assertFalse(row.hasComposition)

            row.bindContent(1L) {
                DisposableEffect(Unit) { onDispose { disposals++ } }
                SideEffect { rendered = 1L }
            }
            pumpComposeFrames()
            assertTrue(row.hasComposition)
            assertEquals(1L, rendered)

            // onRowUnbound clears boundSlot while keeping the outer composition warm.
            row.onRowUnbound()
            pumpComposeFrames()
            assertTrue(row.hasComposition)
            assertEquals(1, disposals)

            // Bug #5 regression: swapping ComposeViewContext while unbound disposes stale composition
            // and MUST NOT eagerly create a new empty composition.
            row.setComposeViewContext(ctxB)
            pumpComposeFrames()
            assertFalse("Unbound row must not create an empty composition on context swap", row.hasComposition)

            // Rebinding creates a fresh composition backed by ctxB.
            row.bindContent(2L) {
                DisposableEffect(Unit) { onDispose { disposals++ } }
                SideEffect { rendered = 2L }
            }
            pumpComposeFrames()
            assertTrue(row.hasComposition)
            assertEquals(2L, rendered)

            // After onRowReleased, supplying a new context must also defer composition until bindContent.
            row.onRowReleased()
            assertFalse(row.hasComposition)
            assertEquals(2, disposals)

            row.setComposeViewContext(ctxA)
            assertFalse("Released unbound row must not create an empty composition", row.hasComposition)

            row.bindContent(3L) {
                SideEffect { rendered = 3L }
            }
            pumpComposeFrames()
            assertTrue(row.hasComposition)
            assertEquals(3L, rendered)
            row.onRowReleased()
        }
    }

    @Test
    fun boundRowHandlesContextSwapSameContextNullContextAndWindowAttachment() {
        withRowHost { activity, host ->
            val ctxA = ComposeViewContext(host)
            val ctxB = ComposeViewContext(host)
            val row = ParchmentComposeRow(activity)
            val rememberedValues = mutableListOf<Long>()
            var disposals = 0
            val firstContent: @androidx.compose.runtime.Composable () -> Unit = {
                val remembered = remember { 10L }
                DisposableEffect(Unit) { onDispose { disposals++ } }
                SideEffect { rememberedValues.add(remembered) }
            }

            // Detached row without ComposeViewContext installs content without creating composition.
            row.bindContent(10L, firstContent)
            assertFalse(row.hasComposition)

            // Attaching creates composition; releasing and rebinding while attached exercises null-context recreate.
            host.addView(row, 160, 160)
            pumpComposeFrames()
            assertTrue(row.hasComposition)
            row.onRowReleased()
            assertFalse(row.hasComposition)
            assertEquals(1, disposals)

            row.bindContent(10L, firstContent)
            pumpComposeFrames()
            assertTrue(row.hasComposition)
            assertEquals(10L, rememberedValues.last())

            // Rebinding with a new itemKey isolates remembered state inside the same composition.
            row.bindContent(20L) {
                val remembered = remember { 20L }
                DisposableEffect(Unit) { onDispose { disposals++ } }
                SideEffect { rememberedValues.add(remembered) }
            }
            pumpComposeFrames()
            assertTrue(row.hasComposition)
            assertEquals(20L, rememberedValues.last())
            assertEquals(2, disposals)

            // Swapping to ctxA disposes prior window composition and recreates on ctxA; same ctxA keeps it.
            row.setComposeViewContext(ctxA)
            pumpComposeFrames()
            assertTrue(row.hasComposition)
            assertEquals(3, disposals)
            row.setComposeViewContext(ctxA)
            assertTrue(row.hasComposition)
            assertEquals(3, disposals)

            // Swapping ctxA -> ctxB -> null (while bound & attached) disposes and recreates each time.
            row.setComposeViewContext(ctxB)
            pumpComposeFrames()
            assertTrue(row.hasComposition)
            assertEquals(4, disposals)
            row.setComposeViewContext(null)
            pumpComposeFrames()
            assertTrue(row.hasComposition)
            assertEquals(5, disposals)
            host.removeView(row)
            row.onRowReleased()
        }
    }

    @Test
    fun nullContextDisposesDetachedAndUnboundRowsWithoutRecreating() {
        withRowHost { activity, host ->
            val ctx = ComposeViewContext(host)
            val row = ParchmentComposeRow(activity)
            row.setComposeViewContext(ctx)
            row.bindContent(30L) {}
            pumpComposeFrames()
            assertTrue(row.hasComposition)

            // Clearing context to null while bound & detached disposes without recreating.
            row.setComposeViewContext(null)
            assertFalse(row.hasComposition)

            // Clearing context to null while unbound & attached does not recreate.
            host.addView(row, 160, 160)
            row.setComposeViewContext(ctx)
            row.onRowUnbound()
            row.setComposeViewContext(null)
            assertFalse(row.hasComposition)
            host.removeView(row)
            row.onRowReleased()
        }
    }

    @Test
    fun focusSearchDelegatesToVisibleComposeViewAndFallsBackWhenHiddenOrRemoved() {
        withRowHost { activity, host ->
            val row = ParchmentComposeRow(activity)
            val composeChild = row.getChildAt(0) as ComposeView
            composeChild.isFocusable = true
            composeChild.isFocusableInTouchMode = true
            host.addView(row, 200, 120)
            layoutAndPump(row, 200, 120)

            assertTrue(row.requestFocus(View.FOCUS_DOWN))
            assertTrue(composeChild.isFocused)
            composeChild.clearFocus()

            // When ComposeView is hidden, fallback delegates to sibling focusable child.
            val fallbackSibling =
                View(activity).apply {
                    isFocusable = true
                    isFocusableInTouchMode = true
                }
            row.addView(fallbackSibling, 100, 100)
            composeChild.visibility = View.GONE
            assertTrue(row.requestFocus(View.FOCUS_DOWN))
            assertTrue(fallbackSibling.isFocused)

            // When no descendant is focusable, focus request returns false cleanly.
            fallbackSibling.clearFocus()
            fallbackSibling.isFocusable = false
            fallbackSibling.isFocusableInTouchMode = false
            assertFalse(row.requestFocus(View.FOCUS_DOWN))

            // After removing composeChild, focus search falls back cleanly.
            row.removeView(composeChild)
            fallbackSibling.isFocusable = true
            fallbackSibling.isFocusableInTouchMode = true
            assertTrue(row.requestFocus(View.FOCUS_DOWN))
            assertTrue(fallbackSibling.isFocused)
            host.removeView(row)
        }
    }

    @Test
    fun hierarchyObserverForwardsDelegateAndGuardsRemovedComposeView() {
        withRowHost { activity, host ->
            val row = ParchmentComposeRow(activity)
            val composeChild = row.getChildAt(0) as ComposeView
            val added = mutableListOf<View>()
            val removed = mutableListOf<View>()
            row.setOnHierarchyChangeListener(
                object : ViewGroup.OnHierarchyChangeListener {
                    override fun onChildViewAdded(
                        parent: View,
                        child: View,
                    ) {
                        added.add(child)
                    }

                    override fun onChildViewRemoved(
                        parent: View,
                        child: View,
                    ) {
                        removed.add(child)
                    }
                },
            )

            row.setComposeViewContext(ComposeViewContext(host))
            row.bindContent(99L) {}
            assertTrue(row.hasComposition)

            // Adding and removing an unrelated extra child forwards to delegate without unbinding.
            val extra = View(activity)
            row.addView(extra)
            row.removeView(extra)
            assertEquals(listOf(extra), added)
            assertEquals(listOf(extra), removed)
            assertTrue(row.hasComposition)

            // Removing the internal ComposeView releases its composition and disables further binds.
            row.removeView(composeChild)
            assertEquals(listOf(extra, composeChild), removed)
            assertFalse(row.hasComposition)

            row.setComposeViewContext(ComposeViewContext(host))
            row.bindContent(100L) {}
            assertFalse(row.hasComposition)

            // Clearing the delegate exercises the null-delegate paths cleanly.
            row.setOnHierarchyChangeListener(null)
            row.addView(extra)
            row.removeView(extra)
        }
    }

    private fun pumpComposeFrames() {
        repeat(3) {
            shadowOf(Looper.getMainLooper()).idleFor(16L, TimeUnit.MILLISECONDS)
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun withRowHost(block: (ComponentActivity, FrameLayout) -> Unit) {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        val host = FrameLayout(activity)
        try {
            activity.setContentView(host, ViewGroup.LayoutParams(360, 480))
            layoutAndPump(host, 360, 480)
            block(activity, host)
        } finally {
            controller.close()
            shadowOf(Looper.getMainLooper()).idle()
        }
    }
}
