// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.shell

import androidx.activity.BackEventCompat
import mobi.parchment.showcase.ui.kit.ShowcaseBackInterceptor
import mobi.parchment.showcase.ui.kit.ShowcasePredictiveBackRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

internal class ShowcaseBackCoordinatorTest {
    private class StubInterceptor(
        override var isActive: Boolean = true,
        private val consumePress: Boolean = true,
    ) : ShowcaseBackInterceptor {
        val events = mutableListOf<String>()

        override fun onBackStarted() {
            events += "start"
        }

        override fun onBackProgressed(progress: Float) {
            events += "progress:$progress"
        }

        override fun onBackCancelled() {
            events += "cancel"
        }

        override fun onBackPressed(): Boolean {
            events += "press"
            return consumePress
        }
    }

    private class DefaultOnlyInterceptor : ShowcaseBackInterceptor {
        override val isActive: Boolean = true

        override fun onBackPressed(): Boolean = true
    }

    @Test
    fun callbackDispatchesPredictiveGestureAndEnforcesBackPriorityOrder() {
        val coordinator = ShowcaseBackCoordinator()
        val callback = ShowcaseBackPressedCallback(coordinator)
        val detail = StubInterceptor()
        var dismissed = 0
        var wentHome = 0
        coordinator.dismissControls = { dismissed++ }
        coordinator.navigateHome = { wentHome++ }

        assertFalse(coordinator.shouldIntercept())
        coordinator.isControlsOpen = true
        assertTrue(coordinator.shouldIntercept())
        coordinator.isControlsOpen = false
        coordinator.isOnHome = false
        assertTrue(coordinator.shouldIntercept())
        coordinator.isOnHome = true

        // Without an active detail interceptor, predictive callbacks fall through cleanly.
        val backEvent = BackEventCompat(0f, 0f, 0.4f, BackEventCompat.EDGE_LEFT)
        callback.handleOnBackStarted(backEvent)
        callback.handleOnBackProgressed(backEvent)
        callback.handleOnBackCancelled()

        // Active detail interceptor consumes started/progressed/cancelled and pressed first.
        coordinator.registry.register(detail)
        assertTrue(coordinator.shouldIntercept())
        callback.handleOnBackStarted(backEvent)
        callback.handleOnBackProgressed(backEvent)
        callback.handleOnBackCancelled()
        assertEquals(listOf("start", "progress:0.4", "cancel"), detail.events)

        coordinator.isControlsOpen = true
        coordinator.isOnHome = false
        callback.handleOnBackPressed()
        assertEquals(0, dismissed)
        assertEquals(0, wentHome)

        // Next priority: controls sheet dismissal.
        detail.isActive = false
        callback.handleOnBackPressed()
        assertEquals(1, dismissed)
        assertEquals(0, wentHome)

        // Next priority: navigate home from non-home stage.
        coordinator.isControlsOpen = false
        callback.handleOnBackPressed()
        assertEquals(1, wentHome)

        // On home with no controls and no active detail: disables callback.
        coordinator.isOnHome = true
        callback.isEnabled = true
        callback.handleOnBackPressed()
        assertFalse(callback.isEnabled)
    }

    @Test
    fun registryHandlesClampingNonFiniteProgressReplacementAndDeclinedCommit() {
        val registry = ShowcasePredictiveBackRegistry()
        val first = StubInterceptor(isActive = true, consumePress = false)
        val second = StubInterceptor(isActive = true, consumePress = true)

        assertFalse(registry.hasActiveInterceptor())
        registry.register(first)
        registry.register(first)
        assertTrue(registry.hasActiveInterceptor())

        // Starting while already started cancels the prior gesture first.
        assertTrue(registry.dispatchStarted())
        assertTrue(registry.dispatchProgressed(-0.5f))
        assertTrue(registry.dispatchProgressed(2.5f))
        assertTrue(registry.dispatchProgressed(Float.NaN))
        assertTrue(registry.dispatchProgressed(Float.POSITIVE_INFINITY))
        assertTrue(registry.dispatchStarted())

        // Declined onBackPressed falls back to onBackCancelled.
        assertTrue(registry.dispatchPressed())
        assertEquals(
            listOf("start", "progress:0.0", "progress:1.0", "cancel", "start", "press", "cancel"),
            first.events,
        )

        // Mid-progress deactivation retires the detail and keeps hasActiveInterceptor true until finished.
        first.events.clear()
        assertTrue(registry.dispatchStarted())
        first.isActive = false
        assertTrue(registry.dispatchProgressed(0.5f))
        assertTrue(registry.hasActiveInterceptor())
        assertTrue(registry.dispatchCancelled())
        assertFalse(registry.hasActiveInterceptor())

        // Unregistering a non-registered interceptor is a no-op; registering replacement retires active gesture.
        first.isActive = true
        registry.unregister(second)
        assertTrue(registry.dispatchStarted())
        registry.register(second)
        assertTrue(registry.hasActiveInterceptor())
        assertTrue(registry.dispatchPressed())
        assertTrue(second.events.isEmpty())

        // Inactive interceptor cannot start or handle press when idle.
        second.isActive = false
        assertFalse(registry.hasActiveInterceptor())
        assertFalse(registry.dispatchStarted())
        assertFalse(registry.dispatchPressed())
        registry.unregister(second)
        assertFalse(registry.hasActiveInterceptor())
    }

    @Test
    fun defaultInterceptorMethodsAcceptFiniteProgressAndRejectNonFinite() {
        val defaultInterceptor = DefaultOnlyInterceptor()
        defaultInterceptor.onBackStarted()
        defaultInterceptor.onBackProgressed(0.25f)
        defaultInterceptor.onBackCancelled()
        assertTrue(defaultInterceptor.onBackPressed())

        var threw = false
        try {
            defaultInterceptor.onBackProgressed(Float.NaN)
        } catch (_: IllegalStateException) {
            threw = true
        }
        assertTrue("Expected IllegalStateException for NaN progress", threw)
    }
}
