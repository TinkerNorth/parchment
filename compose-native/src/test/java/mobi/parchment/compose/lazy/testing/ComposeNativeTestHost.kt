// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.testing

import android.app.Activity
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.Remeasurement
import androidx.compose.ui.layout.RulerScope
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.graphics.createBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.Assert.assertTrue
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import kotlin.coroutines.CoroutineContext

private const val DEFAULT_FRAME_STEP_NANOS = 16_000_000L

/** Reusable no-op [Remeasurement] counting remeasure triggers without an attached host. */
internal class TestNoopRemeasurement : Remeasurement {
    var remeasureCount: Int = 0
        private set

    override fun forceRemeasure() {
        remeasureCount++
    }
}

/** Deterministic monotonic [MonotonicFrameClock] stepping by fixed nanosecond intervals. */
internal class TestStepFrameClock(
    private val stepNanos: Long = DEFAULT_FRAME_STEP_NANOS,
) : MonotonicFrameClock {
    private var nowNanos: Long = 0L

    override suspend fun <R> withFrameNanos(onFrame: (frameTimeNanos: Long) -> R): R {
        nowNanos += stepNanos
        return onFrame(nowNanos)
    }
}

/** Lightweight recording [Placeable] for pure controller measure tests. */
internal class TestFixedPlaceable(
    width: Int,
    height: Int,
) : Placeable() {
    var placedPosition: IntOffset? = null
        private set

    init {
        measuredSize = IntSize(width, height)
    }

    override fun get(alignmentLine: AlignmentLine): Int = AlignmentLine.Unspecified

    override fun placeAt(
        position: IntOffset,
        zIndex: Float,
        layerBlock: (GraphicsLayerScope.() -> Unit)?,
    ) {
        placedPosition = position
    }
}

/** Lightweight [MeasureScope] backed by a no-op [Placeable.PlacementScope]. */
internal class TestMeasureScope(
    override val layoutDirection: LayoutDirection = LayoutDirection.Ltr,
    override val density: Float = 1f,
    override val fontScale: Float = 1f,
) : MeasureScope {
    override fun layout(
        width: Int,
        height: Int,
        alignmentLines: Map<AlignmentLine, Int>,
        rulers: (RulerScope.() -> Unit)?,
        placementBlock: Placeable.PlacementScope.() -> Unit,
    ): MeasureResult =
        object : MeasureResult {
            override val width: Int = width
            override val height: Int = height
            override val alignmentLines: Map<AlignmentLine, Int> = alignmentLines

            override fun placeChildren() {
                TestPlacementScope.placementBlock()
            }
        }
}

private object TestPlacementScope : Placeable.PlacementScope() {
    override val parentWidth: Int = 0
    override val parentLayoutDirection: LayoutDirection = LayoutDirection.Ltr
}

/** Recording [Canvas] tracking `saveLayer` calls and rectangle blend modes. */
internal class TestRecordingCanvas(
    private val delegate: Canvas,
) : Canvas by delegate {
    var saveLayerCount: Int = 0
        private set
    val rectBlendModes: MutableList<BlendMode> = ArrayList()

    override fun saveLayer(
        bounds: Rect,
        paint: Paint,
    ) {
        saveLayerCount++
        delegate.saveLayer(bounds, paint)
    }

    override fun drawRect(
        rect: Rect,
        paint: Paint,
    ) {
        drawRect(rect.left, rect.top, rect.right, rect.bottom, paint)
    }

    override fun drawRect(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        paint: Paint,
    ) {
        assertTrue(rectBlendModes.add(paint.blendMode))
        delegate.drawRect(left, top, right, bottom, paint)
    }
}

/** Shared [ContentDrawScope] harness for saveLayer-free draw fast-path verification. */
internal class TestLayerRecorder(
    private val widthPx: Int = 200,
    private val heightPx: Int = 100,
) {
    private val bitmap: Bitmap = createBitmap(widthPx, heightPx)
    private val recordingCanvas: TestRecordingCanvas = TestRecordingCanvas(Canvas(bitmap.asImageBitmap()))
    private val drawScope: CanvasDrawScope = CanvasDrawScope()

    val saveLayerCount: Int
        get() = recordingCanvas.saveLayerCount

    val rectBlendModes: List<BlendMode>
        get() = recordingCanvas.rectBlendModes

    fun runDraw(block: ContentDrawScope.() -> Unit) {
        val size = Size(widthPx.toFloat(), heightPx.toFloat())
        drawScope.draw(Density(1f), LayoutDirection.Ltr, recordingCanvas, size) {
            val contentScope =
                object : ContentDrawScope, DrawScope by this {
                    override fun drawContent() {
                        // Recorded content pass.
                    }
                }
            contentScope.block()
        }
    }
}

internal class TestLifecycleOwner :
    LifecycleOwner,
    SavedStateRegistryOwner {
    private val registry: LifecycleRegistry = LifecycleRegistry(this)
    private val savedController: SavedStateRegistryController = SavedStateRegistryController.create(this)

    init {
        savedController.performRestore(null)
        registry.currentState = Lifecycle.State.RESUMED
    }

    override val lifecycle: Lifecycle
        get() = registry

    override val savedStateRegistry: SavedStateRegistry
        get() = savedController.savedStateRegistry

    fun destroy() {
        registry.currentState = Lifecycle.State.DESTROYED
    }
}

/** Mounted Robolectric [ComposeView] host with deterministic frame stepping and key dispatch. */
internal class ComposeNativeHost(
    val activity: Activity,
    val view: ComposeView,
    private val size: IntSize,
    private val frameClock: BroadcastFrameClock,
    private val uncaughtProvider: () -> Throwable?,
) {
    private var frameTimeNanos: Long = 0L

    fun stepFrames(count: Int) {
        repeat(count) {
            uncaughtProvider()?.let { throw AssertionError("Uncaught recomposer exception", it) }
            Snapshot.sendApplyNotifications()
            shadowOf(Looper.getMainLooper()).idle()
            frameTimeNanos += DEFAULT_FRAME_STEP_NANOS
            frameClock.sendFrame(frameTimeNanos)
            shadowOf(Looper.getMainLooper()).idle()
            view.forceLayout()
            view.measure(
                View.MeasureSpec.makeMeasureSpec(size.width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(size.height, View.MeasureSpec.EXACTLY),
            )
            view.layout(0, 0, size.width, size.height)
            view.draw(android.graphics.Canvas())
            shadowOf(Looper.getMainLooper()).idle()
            uncaughtProvider()?.let { throw AssertionError("Uncaught recomposer exception", it) }
        }
    }

    fun drawFrame() {
        view.draw(android.graphics.Canvas())
        shadowOf(Looper.getMainLooper()).idle()
    }

    fun dispatchKey(
        keyCode: Int,
        metaState: Int = 0,
    ): Boolean {
        val now = SystemClock.uptimeMillis()
        val down = KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0, metaState)
        val handled = view.dispatchKeyEvent(down)
        shadowOf(Looper.getMainLooper()).idle()
        return handled
    }
}

private class TestMainLooperDispatcher : CoroutineDispatcher() {
    private val handler: Handler = Handler(Looper.getMainLooper())

    override fun dispatch(
        context: CoroutineContext,
        block: Runnable,
    ) {
        handler.post(block)
    }
}

/**
 * Mounts [content] inside a Robolectric [Activity] + [Recomposer] host, runs [block], and
 * unconditionally disposes composition, cancels the recomposer, and closes the activity controller.
 */
internal fun withComposeNativeHost(
    width: Int,
    height: Int,
    motionScaleFactor: Float = 1f,
    content: @Composable () -> Unit,
    block: (ComposeNativeHost) -> Unit,
) {
    val controller = Robolectric.buildActivity(Activity::class.java).setup()
    val activity = controller.get()
    val composeView = ComposeView(activity)
    val owner = TestLifecycleOwner()
    val frameClock = BroadcastFrameClock()
    val motionScale =
        object : MotionDurationScale {
            override val scaleFactor: Float = motionScaleFactor
        }
    val hostContext = TestMainLooperDispatcher() + frameClock + motionScale
    val recomposer = Recomposer(hostContext)
    var uncaught: Throwable? = null
    val handler = CoroutineExceptionHandler { _, err -> uncaught = err }
    val scope = CoroutineScope(SupervisorJob() + hostContext + handler)
    val recomposeJob = scope.launch { recomposer.runRecomposeAndApplyChanges() }
    try {
        val decor = activity.window.decorView
        decor.setViewTreeLifecycleOwner(owner)
        decor.setViewTreeSavedStateRegistryOwner(owner)
        composeView.setParentCompositionContext(recomposer)
        activity.setContentView(composeView, ViewGroup.LayoutParams(width, height))
        composeView.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                content()
            }
        }
        val host = ComposeNativeHost(activity, composeView, IntSize(width, height), frameClock) { uncaught }
        host.stepFrames(2)
        block(host)
        uncaught?.let { throw AssertionError("Uncaught recomposer exception", it) }
    } finally {
        composeView.disposeComposition()
        recomposer.cancel()
        recomposeJob.cancel()
        scope.cancel()
        owner.destroy()
        controller.close()
        shadowOf(Looper.getMainLooper()).idle()
    }
}
