// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.interop

import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import mobi.parchment.compose.lazy.ParchmentBackReturnState
import mobi.parchment.compose.lazy.parchmentBackReturnTransition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue

internal typealias BackRule = AndroidComposeTestRule<*, ComponentActivity>

internal fun BackRule.verifyBackReturn() {
    val back = ParchmentBackReturnState()
    val target = Rect(10f, 20f, 80f, 90f)
    lateinit var child: LayoutCoordinates
    setContent {
        PredictiveBackHandler { events ->
            back.start()
            try {
                events.collect { back.updateProgress(it.progress) }
                back.commit()
            } catch (cancellation: CancellationException) {
                back.cancel()
                throw cancellation
            }
        }
        Box(Modifier.offset { IntOffset(37, 53) }.size(100.dp).parchmentBackReturnTransition(back, target)) {
            Box(Modifier.fillMaxSize().onGloballyPositioned { child = it })
        }
    }
    val source = runOnIdle { child.boundsInRoot() }
    assertEquals(37f, source.left, 0.01f)
    assertEquals(53f, source.top, 0.01f)
    startBack()
    runOnIdle {
        assertTrue(back.isActive)
        assertEquals(0.5f, back.progress, 0f)
        assertEquals((source.center.x + target.center.x) / 2f, child.boundsInRoot().center.x, 1f)
        assertEquals((source.center.y + target.center.y) / 2f, child.boundsInRoot().center.y, 1f)
        activity.onBackPressedDispatcher.dispatchOnBackCancelled()
    }
    runOnIdle {
        assertFalse(back.isActive)
        assertFalse(back.isCommitted)
        assertEquals(source, child.boundsInRoot())
    }
    startBack()
    runOnIdle { activity.onBackPressedDispatcher.onBackPressed() }
    runOnIdle {
        assertTrue(back.isCommitted)
        assertFalse(back.isActive)
        assertEquals(target.center.x, child.boundsInRoot().center.x, 1f)
        assertEquals(target.center.y, child.boundsInRoot().center.y, 1f)
    }
}

internal fun BackRule.startBack() {
    runOnUiThread {
        val dispatcher = activity.onBackPressedDispatcher
        dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 64f, 0f, BackEventCompat.EDGE_LEFT))
        dispatcher.dispatchOnBackProgressed(BackEventCompat(48f, 64f, 0.5f, BackEventCompat.EDGE_LEFT))
    }
}
