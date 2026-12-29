// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.os.SystemClock
import android.view.Choreographer
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.unit.IntSize
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import mobi.parchment.compose.ShelfConsumerActivity
import org.junit.Assert.assertTrue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

private const val DEFAULT_FRAME_LATCH_SECONDS = 5L
private const val DEFAULT_CONDITION_TIMEOUT_MS = 6_000L

/** Mutable [MotionDurationScale] supporting live reduced-motion toggles inside instrumented tests. */
internal class SharedSwitchableMotionScale(
    initialScale: Float = 1f,
) : MotionDurationScale {
    private val scaleState = mutableFloatStateOf(initialScale)

    override val scaleFactor: Float
        get() = scaleState.floatValue

    fun setScale(value: Float) {
        scaleState.floatValue = value
        Snapshot.sendApplyNotifications()
    }
}

/**
 * Shared instrumented Compose host utilities eliminating copy-pasted Recomposer lifecycle, frame
 * synchronization, input dispatch, and semantics tree lookup helpers across `compose/lazy` suites.
 */
internal object ComposeAndroidTestHost {
    fun withRecomposer(
        activity: ActivityScenarioRule<ShelfConsumerActivity>,
        size: IntSize,
        motionScale: MotionDurationScale = SharedSwitchableMotionScale(1f),
        content: @Composable () -> Unit,
        block: (ComposeView) -> Unit,
    ) {
        val recomposerJob = Job()
        val context = AndroidUiDispatcher.Main + motionScale + recomposerJob
        val recomposer = Recomposer(context)
        var runner: Job? = null
        lateinit var host: ComposeView
        try {
            runOnMain {
                runner = CoroutineScope(context).launch { recomposer.runRecomposeAndApplyChanges() }
                activity.scenario.onActivity { screen ->
                    val view = ComposeView(screen)
                    view.setParentCompositionContext(recomposer)
                    view.setContent(content)
                    screen.setContentView(view, ViewGroup.LayoutParams(size.width, size.height))
                    host = view
                }
            }
            block(host)
        } finally {
            runOnMain {
                recomposer.cancel()
                runner?.cancel()
                recomposerJob.cancel()
            }
        }
    }

    fun runOnMain(block: () -> Unit) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(block)
    }

    fun awaitFrames(count: Int) {
        repeat(count) {
            val latch = CountDownLatch(1)
            runOnMain { Choreographer.getInstance().postFrameCallback { latch.countDown() } }
            val drew = latch.await(DEFAULT_FRAME_LATCH_SECONDS, TimeUnit.SECONDS)
            assertTrue("Timed out waiting for Choreographer frame", drew)
        }
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
    }

    fun awaitCondition(
        description: String,
        timeoutMs: Long = DEFAULT_CONDITION_TIMEOUT_MS,
        predicate: () -> Boolean,
    ) {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        var satisfied = false
        while (!satisfied && SystemClock.uptimeMillis() < deadline) {
            awaitFrames(1)
            runOnMain { satisfied = predicate() }
        }
        assertTrue(description, satisfied)
    }

    fun dispatchKey(
        view: View,
        keyCode: Int,
        metaState: Int = 0,
    ): Boolean {
        val now = SystemClock.uptimeMillis()
        val down = KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0, metaState)
        val handled = view.dispatchKeyEvent(down)
        Snapshot.sendApplyNotifications()
        return handled
    }

    fun dispatchTouchSwipe(
        view: View,
        start: Offset,
        end: Offset,
        steps: Int,
        stepMs: Long,
    ) {
        runOnMain {
            val downTime = SystemClock.uptimeMillis()
            sendTouch(view, downTime, downTime, MotionEvent.ACTION_DOWN, start)
            for (step in 1..steps) {
                val frac = step.toFloat() / steps.toFloat()
                val pt = Offset(start.x + (end.x - start.x) * frac, start.y + (end.y - start.y) * frac)
                sendTouch(view, downTime, downTime + step * stepMs, MotionEvent.ACTION_MOVE, pt)
            }
            sendTouch(view, downTime, downTime + (steps + 1) * stepMs, MotionEvent.ACTION_UP, end)
            Snapshot.sendApplyNotifications()
        }
    }

    fun findRootForTest(view: View): RootForTest {
        if (view is RootForTest) return view
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                val child = view.getChildAt(index)
                val found = runCatching { findRootForTest(child) }.getOrNull()
                if (found != null) return found
            }
        }
        error("No RootForTest found under $view")
    }

    fun findNodeByTag(
        node: SemanticsNode,
        tag: String,
    ): SemanticsNode {
        if (node.config.contains(SemanticsProperties.TestTag) &&
            node.config[SemanticsProperties.TestTag] == tag
        ) {
            return node
        }
        for (child in node.children) {
            val found = runCatching { findNodeByTag(child, tag) }.getOrNull()
            if (found != null) return found
        }
        error("No semantics node with tag $tag")
    }

    private fun sendTouch(
        view: View,
        downTime: Long,
        eventTime: Long,
        action: Int,
        point: Offset,
    ) {
        val event = MotionEvent.obtain(downTime, eventTime, action, point.x, point.y, 0)
        try {
            view.dispatchTouchEvent(event)
        } finally {
            event.recycle()
        }
    }
}
