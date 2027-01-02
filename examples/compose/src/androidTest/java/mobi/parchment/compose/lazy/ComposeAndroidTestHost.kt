// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.os.Looper
import android.os.SystemClock
import android.view.Choreographer
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.view.ViewTreeObserver
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.IntSize
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertTrue
import java.io.Closeable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

private const val DEFAULT_FRAME_LATCH_SECONDS = 5L
private const val DEFAULT_PREDRAW_TIMEOUT_SECONDS = 8L

/** Constant [MotionDurationScale] with normal full-speed motion (`scaleFactor = 1f`). */
internal object FullMotionScale : MotionDurationScale {
    override val scaleFactor: Float = 1f
}

/** Constant [MotionDurationScale] with reduced/zero motion (`scaleFactor = 0f`). */
internal object ZeroMotionScale : MotionDurationScale {
    override val scaleFactor: Float = 0f
}

/** Mutable [MotionDurationScale] supporting live reduced-motion toggles inside instrumented tests. */
internal class SwitchableMotionScale(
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
 * Active [Recomposer]-backed [ComposeView] session mounted onto an activity window.
 *
 * Closing this session cancels the recomposer, its frame runner, and its parent [Job] on the main
 * thread.
 */
internal class ComposeHostSession<A : ComponentActivity> internal constructor(
    val host: ComposeView,
    val activity: A,
    val coroutineContext: CoroutineContext,
    private val recomposer: Recomposer,
    private val runner: Job,
    private val recomposerJob: Job,
) : Closeable {
    override fun close() {
        ComposeAndroidTestHost.runOnMainIfNeeded {
            recomposer.cancel()
            runner.cancel()
            recomposerJob.cancel()
        }
    }
}

/**
 * Shared instrumented Compose host utilities eliminating copy-pasted Recomposer lifecycle, frame
 * synchronization, main-thread activity access, exact view measurement, and semantics tree lookup
 * helpers across `examples/compose/src/androidTest` suites.
 */
internal object ComposeAndroidTestHost {
    const val DEFAULT_CONDITION_TIMEOUT_MS = 6_000L
    const val DEFAULT_MAIN_CONDITION_TIMEOUT_MS = 8_000L

    fun <A : ComponentActivity> mountComposeContent(
        activity: ActivityScenarioRule<A>,
        size: IntSize,
        motionScale: MotionDurationScale = FullMotionScale,
        content: @Composable () -> Unit,
    ): ComposeHostSession<A> =
        mountSession(motionScale) { recomposer ->
            lateinit var pair: Pair<ComposeView, A>
            activity.scenario.onActivity { screen ->
                pair = attachContent(screen, recomposer, size, content) to screen
            }
            pair
        }

    fun <A : ComponentActivity> mountComposeContent(
        activity: A,
        size: IntSize,
        motionScale: MotionDurationScale = FullMotionScale,
        content: @Composable () -> Unit,
    ): ComposeHostSession<A> =
        mountSession(motionScale) { recomposer ->
            attachContent(activity, recomposer, size, content) to activity
        }

    private fun <A : ComponentActivity> mountSession(
        motionScale: MotionDurationScale,
        mount: (Recomposer) -> Pair<ComposeView, A>,
    ): ComposeHostSession<A> {
        val recomposerJob = Job()
        val context = AndroidUiDispatcher.Main + motionScale + recomposerJob
        val recomposer = Recomposer(context)
        var runner: Job? = null
        lateinit var mounted: Pair<ComposeView, A>
        try {
            runOnMainIfNeeded {
                runner = CoroutineScope(context).launch { recomposer.runRecomposeAndApplyChanges() }
                mounted = mount(recomposer)
            }
        } catch (error: Throwable) {
            runOnMainIfNeeded {
                recomposer.cancel()
                runner?.cancel()
                recomposerJob.cancel()
            }
            throw error
        }
        return ComposeHostSession(
            mounted.first,
            mounted.second,
            context,
            recomposer,
            checkNotNull(runner),
            recomposerJob,
        )
    }

    private fun attachContent(
        screen: ComponentActivity,
        recomposer: Recomposer,
        size: IntSize,
        content: @Composable () -> Unit,
    ): ComposeView =
        ComposeView(screen).apply {
            setParentCompositionContext(recomposer)
            setContent(content)
            screen.setContentView(this, ViewGroup.LayoutParams(size.width, size.height))
        }

    fun <A : ComponentActivity> withRecomposer(
        activity: ActivityScenarioRule<A>,
        size: IntSize,
        motionScale: MotionDurationScale = FullMotionScale,
        content: @Composable () -> Unit,
        block: (ComposeView) -> Unit,
    ) = mountComposeContent(activity, size, motionScale, content).use { block(it.host) }

    fun <A : ComponentActivity> withRecomposerSession(
        activity: ActivityScenarioRule<A>,
        size: IntSize,
        motionScale: MotionDurationScale = FullMotionScale,
        content: @Composable () -> Unit,
        block: (ComposeHostSession<A>) -> Unit,
    ) = mountComposeContent(activity, size, motionScale, content).use(block)

    fun mountMeasuredCompose(
        screen: ComponentActivity,
        size: IntSize,
        content: @Composable () -> Unit,
    ): ComposeView =
        ComposeView(screen).apply {
            setContent(content)
            screen.setContentView(this, ViewGroup.LayoutParams(size.width, size.height))
            measureAndLayoutExact(this, size)
        }

    fun measureAndLayoutExact(
        view: View,
        size: IntSize,
    ) {
        view.measure(
            MeasureSpec.makeMeasureSpec(size.width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(size.height, MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, size.width, size.height)
    }

    fun <A : ComponentActivity> settleAndRelayout(
        activity: ActivityScenarioRule<A>,
        view: View,
        size: IntSize,
    ) {
        activity.scenario.onActivity { Snapshot.sendApplyNotifications() }
        awaitFrames(2)
        activity.scenario.onActivity { measureAndLayoutExact(view, size) }
    }

    fun runOnMain(block: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(block)

    fun runOnMainIfNeeded(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else runOnMain(block)
    }

    suspend fun <A : ComponentActivity> awaitActivity(scenario: ActivityScenario<A>): A =
        suspendCoroutine { scenario.onActivity(it::resume) }

    suspend fun <A : ComponentActivity> awaitActivity(rule: ActivityScenarioRule<A>): A = awaitActivity(rule.scenario)

    fun <A : ComponentActivity> onMainScreen(
        activity: ActivityScenarioRule<A>,
        timeoutMs: Long? = null,
        block: suspend (A) -> Unit,
    ) {
        val screen = runBlocking { awaitActivity(activity) }
        runBlocking(Dispatchers.Main) {
            if (timeoutMs != null) withTimeout(timeoutMs) { block(screen) } else block(screen)
        }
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

    suspend fun awaitComposeFrames(count: Int) = repeat(count) { awaitFrame() }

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

    suspend fun awaitMainCondition(
        timeoutMs: Long = DEFAULT_MAIN_CONDITION_TIMEOUT_MS,
        description: (() -> String)? = null,
        predicate: () -> Boolean,
    ) {
        if (description == null) {
            withTimeout(timeoutMs) {
                while (!predicate()) awaitFrame()
            }
        } else {
            val completed =
                withTimeoutOrNull(timeoutMs) {
                    while (!predicate()) awaitFrame()
                    true
                }
            assertTrue("Timed out waiting for ${description()}", completed == true)
        }
    }

    fun <A : ComponentActivity> awaitPreDrawCondition(
        activity: ActivityScenarioRule<A>,
        view: View,
        timeoutSeconds: Long = DEFAULT_PREDRAW_TIMEOUT_SECONDS,
        predicate: () -> Boolean,
    ): Boolean {
        val matched = CountDownLatch(1)
        activity.scenario.onActivity {
            if (predicate() && !view.isLayoutRequested) {
                matched.countDown()
                return@onActivity
            }
            val watcher =
                object : ViewTreeObserver.OnPreDrawListener {
                    override fun onPreDraw(): Boolean {
                        if (predicate() && !view.isLayoutRequested) {
                            view.viewTreeObserver.removeOnPreDrawListener(this)
                            matched.countDown()
                        } else {
                            view.postInvalidateOnAnimation()
                        }
                        return true
                    }
                }
            view.viewTreeObserver.addOnPreDrawListener(watcher)
            view.invalidate()
        }
        return matched.await(timeoutSeconds, TimeUnit.SECONDS)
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
        if (node.config.getOrNull(SemanticsProperties.TestTag) == tag) return node
        for (child in node.children) {
            val found = runCatching { findNodeByTag(child, tag) }.getOrNull()
            if (found != null) return found
        }
        error("No semantics node with tag $tag")
    }
}
