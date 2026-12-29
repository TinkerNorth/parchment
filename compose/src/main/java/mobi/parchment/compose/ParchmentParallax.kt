// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.content.Context
import android.view.View
import android.widget.Adapter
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
import mobi.parchment.compose.library.R
import mobi.parchment.widget.adapterview.AbstractAdapterView
import mobi.parchment.widget.adapterview.ParallaxOptions
import mobi.parchment.widget.adapterview.ParallaxView
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.SnapAlignment
import mobi.parchment.widget.adapterview.listview.ListView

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
    val hostRef = remember { AttachedParallaxRef() }
    val state = controller.state
    val update =
        remember(pairId, layers, state, controller, callbacks) {
            { stage: ParallaxView ->
                if (hostRef.needsBind(stage, controller, pairId, layers, state)) {
                    hostRef.bind(stage, pairId, layers, controller, callbacks)
                    hostRef.markBound(pairId, layers, state)
                } else {
                    controller.bridge.updateCallbacks(callbacks)
                }
            }
        }
    val cleanup =
        remember(controller) {
            { stage: ParallaxView ->
                controller.detachStage(stage)
                hostRef.clear(stage)
                releasePair(stage)
            }
        }
    DisposableEffect(controller) {
        onDispose {
            val bound = hostRef.stage
            if (bound != null) {
                controller.detachStage(bound)
                hostRef.clearController(controller)
            }
        }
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
    private var snapAlignment: SnapAlignment? = null
    private var hardwareBackgroundPlaneActiveState: Boolean by mutableStateOf(false)
    private var pendingStagePreDrawSync: OneShotPreDrawListener? = null
    private val stageObserver = ParallaxStageObserver(this)

    private val attachedForeground: ListView<*>?
        get() = attachedView as? ListView<*>

    /** Snapshot-backed status indicating whether the passive background plane is composited on a hardware layer. */
    public val isHardwareBackgroundPlaneActive: Boolean
        get() = hardwareBackgroundPlaneActiveState

    /**
     * Sets or clears snap alignment on the attached foreground list and retains [alignment] across
     * reattachments.
     *
     * @param alignment snap alignment rule, or `null` to disable snapping
     */
    @MainThread
    public fun setSnapAlignment(alignment: SnapAlignment?) {
        snapAlignment = alignment
        attachedForeground?.setSnapAlignment(alignment)
    }

    internal fun applyParallaxSettings(view: AbstractAdapterView<*, *>) {
        val foreground = view as? ListView<*> ?: return
        foreground.setSnapAlignment(snapAlignment)
    }

    override fun resetViewSettings(view: AbstractAdapterView<*, *>) {
        val foreground = view as? ListView<*> ?: return
        foreground.setSnapAlignment(null)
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

private class AttachedParallaxRef {
    var stage: ParallaxView? = null
    var controller: ParchmentParallaxController? = null
    private var hasBound: Boolean = false
    private var boundPairId: Long = 0L
    private var boundLayers: ParallaxLayers? = null
    private var boundState: ShelfStateStore? = null

    fun needsBind(
        nextStage: ParallaxView,
        nextController: ParchmentParallaxController,
        pairId: Long,
        layers: ParallaxLayers,
        state: ShelfStateStore,
    ): Boolean =
        !hasBound ||
            stage !== nextStage ||
            controller !== nextController ||
            boundPairId != pairId ||
            boundLayers != layers ||
            boundState !== state

    fun bind(
        nextStage: ParallaxView,
        pairId: Long,
        layers: ParallaxLayers,
        nextController: ParchmentParallaxController,
        callbacks: ParchmentItemCallbacks,
    ) {
        val previousController = controller
        val previousStage = stage
        if (previousController != null && previousStage != null) {
            if (previousController !== nextController || previousStage !== nextStage) {
                previousController.detachStage(previousStage)
            }
        }
        stage = nextStage
        controller = nextController
        val front = nextStage.front
        if (!callbacks.multiSelectEnabled &&
            front.isMultiSelectEnabled &&
            !layers.foreground.hasStableIds()
        ) {
            front.isMultiSelectEnabled = false
            nextController.bridge.syncCheckedState(front)
        }
        applyParallaxLayers(nextStage, pairId, layers, nextController.state)
        if (nextController.attachedView !== front) {
            nextController.attachStage(nextStage, callbacks)
        } else {
            nextController.applySettings(front)
            nextController.bridge.updateCallbacks(callbacks)
            nextController.syncStageState(nextStage)
            nextController.scheduleStagePostLayoutSync(nextStage)
        }
    }

    fun markBound(
        pairId: Long,
        layers: ParallaxLayers,
        state: ShelfStateStore,
    ) {
        hasBound = true
        boundPairId = pairId
        boundLayers = layers
        boundState = state
    }

    fun clear(target: ParallaxView) {
        if (stage === target) {
            stage = null
            controller = null
            clearBound()
        }
    }

    fun clearController(target: ParchmentParallaxController) {
        if (controller === target) {
            controller = null
            clearBound()
        }
    }

    private fun clearBound() {
        hasBound = false
        boundLayers = null
        boundState = null
    }
}

private fun createPair(context: Context): ParallaxView =
    View.inflate(context, R.layout.parchment_compose_pair, null).findViewById(R.id.parchment_compose_pair)

private fun releasePair(stage: ParallaxView) {
    stage.isHardwareBackgroundPlaneEnabled = false
    stage.setMotionEnabled(true)
    stage.front.setSnapAlignment(null)
    releaseCollection(stage.front)
    stage.back.adapter = null
    stage.options = ParallaxOptions.DEFAULT
}

private val ParallaxView.front: ListView<Adapter>
    get() = findViewById(R.id.parchment_compose_foreground)

private val ParallaxView.back: ListView<Adapter>
    get() = findViewById(R.id.parchment_compose_background)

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
