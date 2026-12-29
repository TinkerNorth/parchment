// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.shell

import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedCallback
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import mobi.parchment.showcase.ui.kit.ShowcasePredictiveBackRegistry

@Stable
internal class ShowcaseBackCoordinator(
    val registry: ShowcasePredictiveBackRegistry = ShowcasePredictiveBackRegistry(),
) {
    var isControlsOpen: Boolean by mutableStateOf(false)
    var isOnHome: Boolean by mutableStateOf(true)
    var dismissControls: () -> Unit = {}
    var navigateHome: () -> Unit = {}

    fun shouldIntercept(): Boolean = registry.hasActiveInterceptor() || isControlsOpen || !isOnHome
}

@Stable
internal class ShowcaseBackBridge(
    val coordinator: ShowcaseBackCoordinator,
    val callback: OnBackPressedCallback,
)

@Stable
internal class ShowcaseBackPressedCallback(
    private val coordinator: ShowcaseBackCoordinator,
) : OnBackPressedCallback(false) {
    override fun handleOnBackStarted(backEvent: BackEventCompat) {
        val handled = coordinator.registry.dispatchStarted()
        if (!handled) {
            super.handleOnBackStarted(backEvent)
        }
    }

    override fun handleOnBackProgressed(backEvent: BackEventCompat) {
        val handled = coordinator.registry.dispatchProgressed(backEvent.progress)
        if (!handled) {
            super.handleOnBackProgressed(backEvent)
        }
    }

    override fun handleOnBackCancelled() {
        val handled = coordinator.registry.dispatchCancelled()
        if (!handled) {
            super.handleOnBackCancelled()
        }
    }

    override fun handleOnBackPressed() {
        when {
            coordinator.registry.dispatchPressed() -> Unit
            coordinator.isControlsOpen -> coordinator.dismissControls()
            !coordinator.isOnHome -> coordinator.navigateHome()
            else -> isEnabled = false
        }
    }
}

@Composable
internal fun ShowcaseBackSyncEffect(
    backBridge: ShowcaseBackBridge?,
    controlsOpen: Boolean,
    isOnHome: Boolean,
    onDismissControls: () -> Unit,
    onNavigateHome: () -> Unit,
) {
    if (backBridge == null) return
    SideEffect {
        backBridge.coordinator.isControlsOpen = controlsOpen
        backBridge.coordinator.isOnHome = isOnHome
        backBridge.coordinator.dismissControls = onDismissControls
        backBridge.coordinator.navigateHome = onNavigateHome
        backBridge.callback.isEnabled = backBridge.coordinator.shouldIntercept()
    }
    LaunchedEffect(backBridge) {
        snapshotFlow { backBridge.coordinator.shouldIntercept() }.collect { enabled ->
            backBridge.callback.isEnabled = enabled
        }
    }
}
