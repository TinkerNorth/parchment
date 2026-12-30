// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import mobi.parchment.showcase.ui.kit.ShowcaseBackInterceptor
import mobi.parchment.showcase.ui.kit.ShowcasePredictiveBackRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShowcaseBackOwnershipTest {
    private class Owner : ShowcaseBackInterceptor {
        override var isActive = true
        val calls = mutableListOf<String>()

        override fun onBackStarted() {
            calls.add("start")
        }

        override fun onBackProgressed(progress: Float) {
            calls.add("progress")
        }

        override fun onBackCancelled() {
            calls.add("cancel")
        }

        override fun onBackPressed(): Boolean {
            calls.add("press")
            return isActive
        }
    }

    private val registry = ShowcasePredictiveBackRegistry()
    private val detail = Owner()

    @Test
    fun dismissingTheDetailDuringScrubCannotAlsoPopTheStage() {
        registry.register(detail)
        assertTrue(registry.dispatchStarted())
        assertTrue(registry.dispatchProgressed(0.3f))
        detail.isActive = false
        assertTrue(registry.dispatchPressed())
        assertEquals(listOf("start", "progress", "cancel"), detail.calls)
        assertFalse(registry.dispatchPressed())
    }

    @Test
    fun cancellationReachesOriginalOwnerEvenWhenInactive() {
        registry.register(detail)
        registry.dispatchStarted()
        detail.isActive = false
        assertTrue(registry.dispatchCancelled())
        assertFalse(registry.dispatchCancelled())
        assertEquals(listOf("start", "cancel"), detail.calls)
    }

    @Test
    fun disposalCancelsOnceAndConsumesTheTerminalEventWithoutTouchingReplacement() {
        val replacement = Owner()
        registry.register(detail)
        registry.dispatchStarted()
        registry.unregister(detail)
        registry.register(replacement)
        assertTrue(registry.dispatchProgressed(0.7f))
        assertTrue(registry.dispatchPressed())
        assertEquals(listOf("start", "cancel"), detail.calls)
        assertTrue(replacement.calls.isEmpty())
        assertTrue(registry.dispatchPressed())
        assertEquals(listOf("press"), replacement.calls)
    }

    @Test
    fun registrationDuringAParentGestureCannotStealItsCommit() {
        assertFalse(registry.dispatchStarted())
        registry.register(detail)
        assertFalse(registry.dispatchProgressed(0.5f))
        assertFalse(registry.dispatchPressed())
        assertTrue(detail.calls.isEmpty())
        assertTrue(registry.dispatchPressed())
    }
}
