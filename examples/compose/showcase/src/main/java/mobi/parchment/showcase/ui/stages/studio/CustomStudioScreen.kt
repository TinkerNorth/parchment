// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.stages.studio

import android.os.Bundle
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import mobi.parchment.showcase.data.CoastalPlateList
import mobi.parchment.showcase.data.buildCoastalPlates
import mobi.parchment.showcase.data.restoreStudioConfig
import mobi.parchment.showcase.data.toBundle
import mobi.parchment.showcase.domain.CustomStudioConfig
import mobi.parchment.showcase.domain.CustomStudioLayout
import mobi.parchment.showcase.domain.CustomStudioSnap
import mobi.parchment.showcase.domain.FeedLoadState
import mobi.parchment.showcase.domain.ShowcaseEngine
import mobi.parchment.showcase.domain.stages.initialStudioConfig
import mobi.parchment.showcase.domain.stages.nextColumns
import mobi.parchment.showcase.domain.stages.nextSpacing
import mobi.parchment.showcase.domain.stages.toggleOrientation
import mobi.parchment.showcase.domain.stages.toggleSnap
import mobi.parchment.showcase.ui.kit.CoastalEmptyState
import mobi.parchment.showcase.ui.kit.CoastalErrorState
import mobi.parchment.showcase.ui.kit.ShowcaseStageChromeCallbacks
import mobi.parchment.showcase.ui.kit.ShowcaseStageChromeState
import mobi.parchment.showcase.ui.kit.ShowcaseStageScaffold
import mobi.parchment.showcase.ui.kit.ShowcaseTvKeys
import mobi.parchment.showcase.ui.kit.StudioPresentation
import mobi.parchment.showcase.ui.kit.showcasePreviewKeyDownHandler
import mobi.parchment.showcase.ui.viewhost.StudioViewStage

private val studioConfigSaver =
    Saver<CustomStudioConfig, Bundle>(
        save = { it.toBundle() },
        restore = ::restoreStudioConfig,
    )

@Composable
internal fun CustomStudioScreen(
    chrome: ShowcaseStageChromeState,
    callbacks: ShowcaseStageChromeCallbacks,
) {
    var config by rememberSaveable(stateSaver = studioConfigSaver) { mutableStateOf(initialStudioConfig()) }
    val presentation = remember(config) { StudioPresentation(config) }
    val plates = remember { buildCoastalPlates() }
    val studioCallbacks =
        remember {
            StudioControlCallbacks(
                onSelectLayout = { config = config.copy(layout = it) },
                onToggleAxis = { config = config.toggleOrientation() },
                onToggleCircular = { config = config.copy(circular = !config.circular) },
                onToggleSnap = { config = config.toggleSnap(CustomStudioSnap.CENTER) },
                onSelectSnap = { config = config.toggleSnap(it) },
                onCycleColumns = { config = config.nextColumns() },
                onCycleSpacing = { config = config.nextSpacing() },
                onToggleReverse = { config = config.copy(reverseLayout = !config.reverseLayout) },
                onToggleDividers = { config = config.copy(showDividers = !config.showDividers) },
                onToggleReducedMotion = { config = config.copy(reducedMotion = !config.reducedMotion) },
            )
        }

    ShowcaseStageScaffold(
        chrome = chrome,
        callbacks = callbacks,
        statusTag = "custom:status",
        statusProvider = { studioStatus(chrome.engine, config) },
        controlsContent = { StudioControlsParts.ControlsContent(config = presentation, callbacks = studioCallbacks) },
    ) {
        StudioStageBody(
            chrome = chrome,
            config = presentation,
            plates = plates,
            onSelectLayout = studioCallbacks.onSelectLayout,
            onRestoreReady = { callbacks.onSelectLoadState(FeedLoadState.READY) },
        )
    }
}

@Composable
private fun StudioStageBody(
    chrome: ShowcaseStageChromeState,
    config: StudioPresentation,
    plates: CoastalPlateList,
    onSelectLayout: (CustomStudioLayout) -> Unit,
    onRestoreReady: () -> Unit,
) {
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .showcasePreviewKeyDownHandler { key ->
                    val forward = ShowcaseTvKeys.isNextModeKey(key)
                    if (forward || ShowcaseTvKeys.isPrevModeKey(key)) {
                        onSelectLayout(config.nextLayout(forward))
                        true
                    } else {
                        false
                    }
                },
    ) {
        if (!chrome.stageOnly) {
            StudioControlsParts.LayoutBar(
                activeLayout = config.layout,
                useCanonicalTags = !chrome.controlsOpen,
                onSelectLayout = onSelectLayout,
            )
            StudioControlsParts.ConfigSummaryStrip(config = config)
        }
        Box(
            modifier =
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .semantics { testTag = "custom:stage" },
        ) {
            val states = rememberSaveableStateHolder()
            val key = "${chrome.engine.code}:${config.layout.code}:${config.orientation.code}"
            states.SaveableStateProvider(key) {
                when {
                    chrome.loadState == FeedLoadState.ERROR -> {
                        CoastalErrorState(message = "Studio preview failed to load.", onRetry = onRestoreReady)
                    }
                    chrome.loadState == FeedLoadState.EMPTY || plates.isEmpty() -> {
                        CoastalEmptyState(message = "No plates to preview.", onRestore = onRestoreReady)
                    }
                    chrome.engine == ShowcaseEngine.PARCHMENT_NATIVE -> StudioNativeStage(config, plates)
                    chrome.engine == ShowcaseEngine.PARCHMENT_VIEW -> StudioViewStage(config, plates)
                    else -> StudioFoundationStage(config, plates)
                }
            }
        }
    }
}

private fun studioStatus(
    engine: ShowcaseEngine,
    config: CustomStudioConfig,
): String =
    "custom:${engine.code} layout=${config.layout.name.lowercase()} " +
        "axis=${config.orientation.name.lowercase()} circular=${config.circular} " +
        "snap=${config.snap.name.lowercase()} spacing=${config.spacingDp} " +
        "cols=${config.columns} rev=${config.reverseLayout} " +
        "div=${config.showDividers} reduced=${config.reducedMotion}"
