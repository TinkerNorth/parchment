// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.Adapter
import android.widget.FrameLayout
import androidx.annotation.MainThread
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.OneShotPreDrawListener
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.Orientation
import mobi.parchment.widget.adapterview.ParallaxOptions
import mobi.parchment.widget.adapterview.ParallaxView
import mobi.parchment.widget.adapterview.ScrollCompletion.Outcome
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.SnapAlignment
import mobi.parchment.widget.adapterview.SnapPosition
import mobi.parchment.widget.adapterview.listview.ListView
import java.util.WeakHashMap

private class ParallaxPlanes(
    val back: ListView<Adapter>,
    val front: ListView<Adapter>,
)

private val parallaxPlanes = WeakHashMap<ParallaxView, ParallaxPlanes>()

/**
 * Hosts a paired Parchment [ParallaxView] coordinating a passive background plane with an
 * interactive foreground list backed by [state].
 *
 * @param pairId stable state key for reading position restoration
 * @param layers paired foreground/background adapters and motion configuration
 * @param state state store persisting the foreground reading anchor
 * @param modifier layout modifier applied to the host
 */
@Composable
public fun ParchmentParallax(
    pairId: Long,
    layers: ParallaxLayers,
    state: ShelfStateStore,
    modifier: Modifier = Modifier,
) {
    if (LocalInspectionMode.current) {
        ParchmentPreviewPlaceholder(modifier)
        return
    }
    val update =
        remember(pairId, layers, state) {
            { stage: ParallaxView -> applyParallaxLayers(stage, pairId, layers, state) }
        }
    AndroidView(
        factory = ::createPair,
        modifier = modifier,
        onReset = ::releasePair,
        onRelease = ::releasePair,
        update = update,
    )
}

/**
 * Hosts a controller-managed paired Parchment [ParallaxView] keeping the background plane passive
 * while routing scroll, selection, and item callbacks strictly to the foreground plane.
 *
 * @param pairId stable state key for reading position restoration
 * @param layers paired foreground/background adapters and motion configuration
 * @param controller single-owner controller attached to this parallax stage
 * @param modifier layout modifier applied to the host
 * @param callbacks optional foreground item click, long-click, and multi-select callbacks
 */
@Composable
public fun ParchmentParallax(
    pairId: Long,
    layers: ParallaxLayers,
    controller: ParchmentParallaxController,
    modifier: Modifier = Modifier,
    callbacks: ParchmentItemCallbacks = ParchmentItemCallbacks.None,
) {
    if (LocalInspectionMode.current) {
        ParchmentPreviewPlaceholder(modifier)
        return
    }
    val mount =
        remember {
            HostMountController<ParallaxView, ParallaxLayers, ParchmentParallaxController>(
                detachFromHost = { boundController, stage -> boundController.detachStage(stage) },
                releaseHostView = ::releasePair,
            )
        }
    DisposableEffect(controller) {
        onDispose { mount.onControllerDisposed(controller) }
    }
    val state = controller.state
    val update =
        remember(pairId, layers, state, controller, callbacks) {
            { stage: ParallaxView ->
                if (mount.needsBind(stage, controller, pairId, layers.foreground, layers)) {
                    mount.prepareBind(stage, controller)
                    applyControlledParallaxBind(stage, pairId, layers, controller, callbacks)
                    mount.markBound(pairId, layers.foreground, state, layers)
                } else {
                    controller.bridge.updateCallbacks(callbacks)
                }
            }
        }
    val cleanup =
        remember(controller) {
            { stage: ParallaxView -> mount.onHostReleased(stage, controller) }
        }
    AndroidView(
        factory = ::createPair,
        modifier = modifier,
        onReset = cleanup,
        onRelease = cleanup,
        update = update,
    )
}

/**
 * Single-owner controller for [ParchmentParallax] attaching scroll and selection commands to the
 * interactive foreground plane while exposing snapshot-backed background hardware-layer status.
 *
 * @param state reading-position state store owned or shared by this controller
 */
@Stable
public class ParchmentParallaxController(
    state: ShelfStateStore,
) : ParchmentHostController(state) {
    private var attachedStage: ParallaxView? = null
    private var snapAlignmentValue: SnapAlignment? = null
    private var useLogicalDirectionValue: Boolean = false
    private var hardwareBackgroundPlaneActiveState: Boolean by mutableStateOf(false)
    private var pendingStagePreDrawSync: OneShotPreDrawListener? = null
    private val stageObserver = ParallaxStageObserver(this)

    private val attachedForeground: ListView<*>?
        get() = attachedView as? ListView<*>

    /** Snapshot-backed status indicating whether the passive background plane is composited on a hardware layer. */
    public val isHardwareBackgroundPlaneActive: Boolean
        get() = hardwareBackgroundPlaneActiveState

    /**
     * Reading-line snap alignment applied to the attached foreground list and retained across
     * reattachments, or `null` to restore the default snap rule.
     */
    @set:MainThread
    public var snapAlignment: SnapAlignment?
        get() = snapAlignmentValue
        set(value) {
            snapAlignmentValue = value
            attachedForeground?.setSnapAlignment(value)
        }

    /**
     * Whether horizontal progression and reading lines mirror in RTL layouts on the foreground
     * plane, retained across reattachments.
     */
    @set:MainThread
    public var useLogicalDirection: Boolean
        get() = useLogicalDirectionValue
        set(value) {
            useLogicalDirectionValue = value
            attachedForeground?.setUseLogicalDirection(value)
        }

    /**
     * Starts an animated scroll on the foreground plane to stable [itemId] using [alignment] (or
     * the configured snap rule when `null`) on the main looper and awaits its terminal [Outcome].
     * Returns `null` when detached or when the foreground list rejects the request.
     *
     * Cancellation before main-thread dispatch skips the request. After submission, cancellation
     * stops only this wait.
     *
     * @param itemId stable adapter item ID
     * @param alignment optional snap alignment overriding the configured rule for this scroll
     * @return terminal scroll [Outcome], or `null` when detached or rejected
     */
    public suspend fun smoothScrollToItemId(
        itemId: Long,
        alignment: SnapAlignment? = null,
    ): Outcome? =
        bridge.awaitScroll { receipt ->
            attachedForeground?.smoothScrollToItemId(itemId, alignment, receipt) == true
        }

    override fun applyViewSettings(view: AbstractAdapterView<*, *>) {
        val foreground = view as? ListView<*> ?: return
        foreground.setSnapAlignment(snapAlignmentValue)
        foreground.setUseLogicalDirection(useLogicalDirectionValue)
    }

    override fun resetViewSettings(view: AbstractAdapterView<*, *>) {
        val foreground = view as? ListView<*> ?: return
        foreground.setSnapAlignment(null)
        foreground.setUseLogicalDirection(false)
    }

    internal fun attachStage(
        stage: ParallaxView,
        initialCallbacks: ParchmentItemCallbacks = ParchmentItemCallbacks.None,
    ) {
        val current = attachedStage
        check(current == null || current === stage) {
            "ParchmentParallaxController is already attached to another parallax stage."
        }
        if (current === stage) return
        var completed = false
        try {
            attachedStage = stage
            stage.addOnLayoutChangeListener(stageObserver)
            stage.addOnAttachStateChangeListener(stageObserver)
            bridge.attach(stage.front, initialCallbacks)
            syncStageState(stage)
            scheduleStagePostLayoutSync(stage)
            completed = true
        } finally {
            if (!completed) {
                detachStage(stage)
            }
        }
    }

    internal fun detachStage(stage: ParallaxView) {
        if (attachedStage !== stage) return
        clearStagePreDrawSync()
        stage.removeOnLayoutChangeListener(stageObserver)
        stage.removeOnAttachStateChangeListener(stageObserver)
        bridge.detach(stage.front)
        attachedStage = null
        hardwareBackgroundPlaneActiveState = false
    }

    internal fun syncStageState(stage: ParallaxView) {
        if (attachedStage === stage) {
            hardwareBackgroundPlaneActiveState = stage.isHardwareBackgroundPlaneActive
        }
    }

    internal fun scheduleStagePostLayoutSync(stage: ParallaxView) {
        if (attachedStage !== stage || pendingStagePreDrawSync != null) return
        pendingStagePreDrawSync =
            OneShotPreDrawListener.add(stage) {
                pendingStagePreDrawSync = null
                syncStageState(stage)
            }
    }

    internal fun clearStagePreDrawSync() {
        pendingStagePreDrawSync?.removeListener()
        pendingStagePreDrawSync = null
    }

    override fun syncViewState(view: AbstractAdapterView<*, *>) {
        attachedStage?.let(::syncStageState)
    }

    override fun clearViewState() {
        hardwareBackgroundPlaneActiveState = false
    }
}

private class ParallaxStageObserver(
    private val owner: ParchmentParallaxController,
) : View.OnLayoutChangeListener,
    View.OnAttachStateChangeListener {
    override fun onLayoutChange(
        v: View,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        oldLeft: Int,
        oldTop: Int,
        oldRight: Int,
        oldBottom: Int,
    ) {
        val stage = v as? ParallaxView ?: return
        owner.syncStageState(stage)
    }

    override fun onViewAttachedToWindow(v: View) {
        val stage = v as? ParallaxView ?: return
        owner.syncStageState(stage)
        owner.scheduleStagePostLayoutSync(stage)
    }

    override fun onViewDetachedFromWindow(v: View) {
        val stage = v as? ParallaxView ?: return
        owner.clearStagePreDrawSync()
        owner.syncStageState(stage)
    }
}

/**
 * Remembers a [ParchmentParallaxController] backed by a saveable [ShelfStateStore].
 *
 * @return remembered [ParchmentParallaxController]
 */
@Composable
public fun rememberParchmentParallaxController(): ParchmentParallaxController {
    val state = rememberShelfStateStore()
    return rememberParchmentParallaxController(state)
}

/**
 * Remembers a [ParchmentParallaxController] bound to an existing [state] store.
 *
 * @param state shared or hoisted [ShelfStateStore]
 * @return remembered [ParchmentParallaxController]
 */
@Composable
public fun rememberParchmentParallaxController(state: ShelfStateStore): ParchmentParallaxController {
    val controller = remember(state) { ParchmentParallaxController(state) }
    return controller
}

private fun applyControlledParallaxBind(
    stage: ParallaxView,
    pairId: Long,
    layers: ParallaxLayers,
    controller: ParchmentParallaxController,
    callbacks: ParchmentItemCallbacks,
) {
    val front = stage.front
    disableStaleMultiSelectIfNeeded(front, layers.foreground, callbacks, controller)
    applyParallaxLayers(stage, pairId, layers, controller.state)
    if (controller.attachedView !== front) {
        controller.attachStage(stage, callbacks)
    } else {
        controller.applyAllSettings(front)
        controller.bridge.updateCallbacks(callbacks)
        controller.bridge.focus.syncFocusState(front)
        controller.syncStageState(stage)
        controller.scheduleStagePostLayoutSync(stage)
    }
}

private fun createPair(context: Context): ParallaxView {
    val background =
        ListView<Adapter>(context, Orientation.vertical, SnapPosition.onScreen).apply {
            isSaveEnabled = false
        }
    val foreground =
        ListView<Adapter>(context, Orientation.vertical, SnapPosition.onScreen).apply {
            isSaveEnabled = false
            descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
        }
    val stage =
        ParallaxView(context).apply {
            isSaveEnabled = false
            descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
            addView(
                background,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
            addView(
                foreground,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
        }
    parallaxPlanes[stage] = ParallaxPlanes(background, foreground)
    return stage
}

private fun releasePair(stage: ParallaxView) {
    stage.isHardwareBackgroundPlaneEnabled = false
    stage.setMotionEnabled(true)
    val planes = stage.planes
    planes.front.setSnapAlignment(null)
    planes.front.setUseLogicalDirection(false)
    releaseCollection(planes.front)
    planes.back.adapter = null
    stage.options = ParallaxOptions.DEFAULT
}

private val ParallaxView.planes: ParallaxPlanes
    get() = parallaxPlanes[this] ?: error("ParallaxView was not created by ParchmentParallax.")

private val ParallaxView.back: ListView<Adapter>
    get() = planes.back

private val ParallaxView.front: ListView<Adapter>
    get() = planes.front

private fun applyParallaxLayers(
    stage: ParallaxView,
    pairId: Long,
    layers: ParallaxLayers,
    state: ShelfStateStore,
) {
    stage.options = layers.options
    stage.setMotionEnabled(layers.motionEnabled)
    stage.isHardwareBackgroundPlaneEnabled = layers.hardwareBackgroundPlane
    val back = stage.back
    if (back.adapter !== layers.background) back.adapter = layers.background
    state.bind(pairId, stage.front, layers.foreground)
    if (stage.isAttachedToWindow && stage.isLayoutRequested) {
        stage.postOnAnimation(stage::requestLayout)
    }
}
