// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.content.Context
import android.view.View
import android.widget.Adapter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.viewinterop.AndroidView
import mobi.parchment.compose.library.R
import mobi.parchment.widget.adapterview.ParallaxOptions
import mobi.parchment.widget.adapterview.ParallaxView
import mobi.parchment.widget.adapterview.ShelfStateStore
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
    hostRef.callbacks = callbacks
    val state = controller.state
    val update =
        remember(pairId, layers, state, controller) {
            { stage: ParallaxView -> hostRef.bind(stage, pairId, layers, controller) }
        }
    val cleanup =
        remember(controller) {
            { stage: ParallaxView ->
                controller.detachStage(stage)
                if (hostRef.stage === stage) {
                    hostRef.stage = null
                    hostRef.controller = null
                }
                releasePair(stage)
            }
        }
    SideEffect { controller.bridge.updateCallbacks(callbacks) }
    DisposableEffect(controller) {
        onDispose {
            val bound = hostRef.stage
            if (bound != null) {
                controller.detachStage(bound)
                if (hostRef.controller === controller) hostRef.controller = null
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
 * interactive foreground plane while exposing background hardware-layer status.
 *
 * @param state reading-position state store owned or shared by this controller
 */
@Stable
public class ParchmentParallaxController(
    state: ShelfStateStore,
) : ParchmentHostController(state) {
    private var attachedStage: ParallaxView? = null

    /** Whether the passive background plane is currently composited on a hardware layer. */
    public val isHardwareBackgroundPlaneActive: Boolean
        get() = attachedStage?.isHardwareBackgroundPlaneActive ?: false

    internal fun attachStage(stage: ParallaxView) {
        val current = attachedStage
        check(current == null || current === stage) {
            "ParchmentParallaxController is already attached to another parallax stage."
        }
        if (current === stage) return
        bridge.attach(stage.front)
        attachedStage = stage
    }

    internal fun detachStage(stage: ParallaxView) {
        if (attachedStage !== stage) return
        bridge.detach(stage.front)
        attachedStage = null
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
    var callbacks: ParchmentItemCallbacks = ParchmentItemCallbacks.None

    fun bind(
        nextStage: ParallaxView,
        pairId: Long,
        layers: ParallaxLayers,
        nextController: ParchmentParallaxController,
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
        val pendingCallbacks = callbacks
        val front = nextStage.front
        if (!pendingCallbacks.multiSelectEnabled &&
            front.isMultiSelectEnabled &&
            !layers.foreground.hasStableIds()
        ) {
            front.isMultiSelectEnabled = false
        }
        applyParallaxLayers(nextStage, pairId, layers, nextController.state)
        nextController.attachStage(nextStage)
        nextController.bridge.updateCallbacks(pendingCallbacks)
    }
}

private fun createPair(context: Context): ParallaxView =
    View.inflate(context, R.layout.parchment_compose_pair, null).findViewById(R.id.parchment_compose_pair)

private fun releasePair(stage: ParallaxView) {
    stage.isHardwareBackgroundPlaneEnabled = false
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
