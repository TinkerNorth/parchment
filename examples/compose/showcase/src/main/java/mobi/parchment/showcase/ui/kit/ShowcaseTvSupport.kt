// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.kit

import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.compose.foundation.focusGroup
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusRequesterModifierNode
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.requestFocus
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import mobi.parchment.showcase.R
import mobi.parchment.showcase.domain.FocusScopeFsm
import kotlin.math.roundToInt

internal const val TV_TEXT_SCALE: Float = 1.12f
internal const val TV_PIVOT_FRACTION: Float = 0.25f

@Immutable
internal data class ShowcaseTvConfig(
    val isTv: Boolean = false,
    val overscanHorizontalDp: Int = 0,
    val overscanVerticalDp: Int = 0,
    val textScale: Float = 1f,
) {
    companion object {
        val Phone: ShowcaseTvConfig =
            ShowcaseTvConfig(
                isTv = false,
                overscanHorizontalDp = 0,
                overscanVerticalDp = 0,
                textScale = 1f,
            )

        fun television(context: Context): ShowcaseTvConfig {
            val resources = context.resources
            val density = resources.displayMetrics.density
            return ShowcaseTvConfig(
                isTv = true,
                overscanHorizontalDp = (resources.getDimension(R.dimen.coastal_tv_overscan_h) / density).roundToInt(),
                overscanVerticalDp = (resources.getDimension(R.dimen.coastal_tv_overscan_v) / density).roundToInt(),
                textScale = TV_TEXT_SCALE,
            )
        }
    }
}

internal val LocalShowcaseTvConfig: ProvidableCompositionLocal<ShowcaseTvConfig> =
    staticCompositionLocalOf { ShowcaseTvConfig.Phone }

@Stable
internal class ShowcaseTvFocusHost {
    private var scope by mutableStateOf(FocusScopeFsm())

    val railControlsRequester: FocusRequester = FocusRequester()
    var railControlsAttached: Boolean = false

    val stageContentRequester: FocusRequester = FocusRequester()
    var stageContentAttached: Boolean = false

    val stagePrimaryRequester: FocusRequester = FocusRequester()
    var stagePrimaryAttached: Boolean = false

    val controlsOpenedFromTrigger: Boolean
        get() = scope.returnToTrigger

    fun armControls(fromTrigger: Boolean) {
        scope = scope.armControls(fromTrigger)
    }

    fun finishControls() {
        scope = scope.finishControls()
    }

    private var hasSavedStageFocus: Boolean = false
    private var lastFocusedStageNode: FocusRequesterModifierNode? = null
    private var savedControlsReturnNode: FocusRequesterModifierNode? = null

    val isModalActive: Boolean
        get() = scope.isModalActive

    fun pushModal() {
        scope = scope.pushModal()
    }

    fun popModal() {
        scope = scope.popModal()
    }

    fun onStageItemFocused(node: FocusRequesterModifierNode) {
        if (!isModalActive) {
            lastFocusedStageNode = node
        }
    }

    fun onStageItemDetached(node: FocusRequesterModifierNode) {
        if (lastFocusedStageNode === node) lastFocusedStageNode = null
        if (savedControlsReturnNode === node) savedControlsReturnNode = null
    }

    fun captureStageFocusBeforeControls() {
        savedControlsReturnNode = lastFocusedStageNode
        hasSavedStageFocus = stageContentAttached && stageContentRequester.saveFocusedChild()
    }

    fun restoreStageFocusAfterControls(): Boolean {
        val savedNode = savedControlsReturnNode
        savedControlsReturnNode = null
        val restoredNode = savedNode != null && savedNode.node.isAttached && savedNode.requestFocus()
        val restoredGroup =
            !restoredNode && hasSavedStageFocus && stageContentAttached && stageContentRequester.restoreFocusedChild()
        hasSavedStageFocus = false
        return if (restoredNode || restoredGroup) true else requestStageContentFocus()
    }

    fun requestRailControlsFocus(): Boolean = if (railControlsAttached) railControlsRequester.requestFocus() else false

    fun requestStageContentFocus(): Boolean =
        when {
            stagePrimaryAttached && stagePrimaryRequester.requestFocus() -> true
            stageContentAttached -> stageContentRequester.requestFocus()
            else -> false
        }
}

internal val LocalShowcaseTvFocusHost: ProvidableCompositionLocal<ShowcaseTvFocusHost> =
    staticCompositionLocalOf { ShowcaseTvFocusHost() }

internal fun resolveShowcaseTvConfig(
    context: Context,
    tvModeOverride: Boolean? = null,
): ShowcaseTvConfig {
    if (tvModeOverride != null) {
        return if (tvModeOverride) ShowcaseTvConfig.television(context) else ShowcaseTvConfig.Phone
    }
    val uiModeType = context.resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK
    val isTelevisionUi = uiModeType == Configuration.UI_MODE_TYPE_TELEVISION
    val hasLeanback = context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
    return if (isTelevisionUi || hasLeanback) ShowcaseTvConfig.television(context) else ShowcaseTvConfig.Phone
}

@Immutable
internal object ShowcaseTvKeys {
    fun isNextModeKey(key: Key): Boolean = key == Key.ButtonR1 || key == Key.ChannelUp

    fun isPrevModeKey(key: Key): Boolean = key == Key.ButtonL1 || key == Key.ChannelDown

    fun isMenuKey(key: Key): Boolean = key == Key.Menu || key == Key.ButtonStart

    fun isBackKey(key: Key): Boolean = key == Key.Escape || key == Key.ButtonB

    fun isConfirmKey(key: Key): Boolean =
        key == Key.DirectionCenter ||
            key == Key.Enter ||
            key == Key.NumPadEnter ||
            key == Key.ButtonA
}

internal fun FocusRequester.requestFocusIfAttached(attached: Boolean) {
    if (attached && !requestFocus()) {
        return
    }
}

internal fun Modifier.showcaseKeyDownHandler(onKeyDown: (Key) -> Boolean): Modifier =
    onKeyEvent { event ->
        if (event.type == KeyEventType.KeyDown) onKeyDown(event.key) else false
    }

internal fun Modifier.showcasePreviewKeyDownHandler(onKeyDown: (Key) -> Boolean): Modifier =
    onPreviewKeyEvent { event ->
        if (event.type == KeyEventType.KeyDown) onKeyDown(event.key) else false
    }

internal fun Modifier.tvFocusBlocked(blocked: Boolean): Modifier =
    if (blocked) {
        this
            .semantics { hideFromAccessibility() }
            .focusProperties {
                canFocus = false
                onEnter = { cancelFocusChange() }
            }.focusGroup()
    } else {
        this
    }

internal fun Modifier.tvFocusTrapGroup(): Modifier =
    this
        .focusProperties {
            onExit = { cancelFocusChange() }
        }.focusGroup()
