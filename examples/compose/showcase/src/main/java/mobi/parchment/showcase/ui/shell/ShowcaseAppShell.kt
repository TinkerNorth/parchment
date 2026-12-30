// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.shell

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.LocalParchmentHingeBounds
import mobi.parchment.compose.lazy.ParchmentHingeBounds
import mobi.parchment.compose.lazy.ParchmentPivotBringIntoViewSpec
import mobi.parchment.showcase.data.CoastalArtworkCache
import mobi.parchment.showcase.data.HomeTopicList
import mobi.parchment.showcase.data.buildHomeTopics
import mobi.parchment.showcase.domain.FeedLoadState
import mobi.parchment.showcase.domain.ShowcaseEngine
import mobi.parchment.showcase.domain.ShowcaseFoldPosture
import mobi.parchment.showcase.domain.ShowcaseScreen
import mobi.parchment.showcase.ui.kit.CoastalFocusIndication
import mobi.parchment.showcase.ui.kit.LocalCoastalArtworkCache
import mobi.parchment.showcase.ui.kit.LocalShowcaseTvAudio
import mobi.parchment.showcase.ui.kit.LocalShowcaseTvConfig
import mobi.parchment.showcase.ui.kit.LocalShowcaseTvFocusHost
import mobi.parchment.showcase.ui.kit.ShowcaseAudioPort
import mobi.parchment.showcase.ui.kit.ShowcaseLaunchConfig
import mobi.parchment.showcase.ui.kit.ShowcaseOverlayHost
import mobi.parchment.showcase.ui.kit.ShowcasePredictiveBackRegistry
import mobi.parchment.showcase.ui.kit.ShowcaseStageChromeCallbacks
import mobi.parchment.showcase.ui.kit.ShowcaseStageChromeState
import mobi.parchment.showcase.ui.kit.ShowcaseTvConfig
import mobi.parchment.showcase.ui.kit.ShowcaseTvFocusHost
import mobi.parchment.showcase.ui.kit.ShowcaseTvKeys
import mobi.parchment.showcase.ui.kit.TV_PIVOT_FRACTION
import mobi.parchment.showcase.ui.stages.home.CoastalHomeScreen
import mobi.parchment.showcase.ui.stages.media.MediaBrowserScreen
import mobi.parchment.showcase.ui.stages.photos.PhotoLibraryScreen
import mobi.parchment.showcase.ui.stages.publication.PublicationIssueScreen
import mobi.parchment.showcase.ui.stages.social.SocialDiscoveryScreen
import mobi.parchment.showcase.ui.stages.spatial.SpatialGalleryScreen
import mobi.parchment.showcase.ui.stages.studio.CustomStudioScreen
import mobi.parchment.showcase.ui.stages.travel.TravelStoryScreen
import mobi.parchment.showcase.ui.theme.CoastalTokens
import mobi.parchment.showcase.ui.theme.LocalCoastalShapes
import mobi.parchment.showcase.ui.theme.LocalCoastalTokens
import mobi.parchment.showcase.ui.theme.LocalCoastalTypography
import mobi.parchment.showcase.ui.theme.rememberCoastalShapes
import mobi.parchment.showcase.ui.theme.rememberCoastalTokens
import mobi.parchment.showcase.ui.theme.rememberCoastalTypography

private const val HINGE_STRIP_DP: Int = 24
private const val HINGE_CREASE_DP: Float = 2f
private const val HINGE_BAND_ALPHA: Float = 0.14f
private const val HINGE_CREASE_ALPHA: Float = 0.45f
private const val DEFAULT_FOLD_WIDTH_DP: Int = 360
private const val DEFAULT_FOLD_HEIGHT_DP: Int = 640
private const val HALF: Float = 0.5f

@Composable
internal fun ShowcaseAppRoot(
    initialScreen: ShowcaseScreen = ShowcaseScreen.HOME,
    initialEngine: ShowcaseEngine = ShowcaseEngine.PARCHMENT_NATIVE,
    initialLoadState: FeedLoadState = FeedLoadState.READY,
    initialFoldPosture: ShowcaseFoldPosture = ShowcaseFoldPosture.FLAT,
    initialControlsOpen: Boolean = false,
    launchConfig: ShowcaseLaunchConfig = ShowcaseLaunchConfig(),
    artworkCache: CoastalArtworkCache? = null,
    backBridge: ShowcaseBackBridge? = null,
    tvConfigOverride: ShowcaseTvConfig? = null,
    audio: ShowcaseAudioPort? = null,
) {
    var screenCode by rememberSaveable { mutableStateOf(initialScreen.code) }
    var engineCode by rememberSaveable { mutableStateOf(initialEngine.code) }
    var loadCode by rememberSaveable { mutableStateOf(initialLoadState.code) }
    var foldCode by rememberSaveable { mutableStateOf(initialFoldPosture.code) }
    var controlsOpen by rememberSaveable { mutableStateOf(initialControlsOpen) }
    val stageOnly by rememberSaveable { mutableStateOf(launchConfig.stageOnly) }

    val activeScreen = ShowcaseScreen.fromCode(screenCode)
    val activeEngine = ShowcaseEngine.fromCode(engineCode)
    val activeLoad = FeedLoadState.fromCode(loadCode)
    val activeFold = ShowcaseFoldPosture.fromCode(foldCode)
    val effectiveTvConfig = tvConfigOverride ?: LocalShowcaseTvConfig.current
    val fallbackBackRegistry = remember { ShowcasePredictiveBackRegistry() }
    val backRegistry = backBridge?.coordinator?.registry ?: fallbackBackRegistry
    val navigateHome: () -> Unit = {
        controlsOpen = false
        screenCode = ShowcaseScreen.HOME.code
        loadCode = FeedLoadState.READY.code
    }
    ShowcaseBackSyncEffect(
        backBridge = backBridge,
        controlsOpen = controlsOpen,
        isOnHome = activeScreen == ShowcaseScreen.HOME,
        onDismissControls = { controlsOpen = false },
        onNavigateHome = navigateHome,
    )
    val chrome =
        ShowcaseStageChromeState(
            screen = activeScreen,
            engine = activeEngine,
            loadState = activeLoad,
            foldPosture = activeFold,
            controlsOpen = controlsOpen,
            stageOnly = stageOnly,
        )
    val callbacks =
        ShowcaseStageChromeCallbacks(
            onBackToHome = navigateHome,
            onSelectEngine = { engine -> engineCode = engine.code },
            onCycleFold = { foldCode = activeFold.next().code },
            onSelectLoadState = { nextLoad -> loadCode = nextLoad.code },
            onToggleControls = { open -> controlsOpen = open },
        )
    ShowcaseRootSurface(
        chrome = chrome,
        callbacks = callbacks,
        tvConfig = effectiveTvConfig,
        audio = audio,
        launchConfig = launchConfig,
        artworkCache = artworkCache,
        backRegistry = backRegistry,
        onOpenScreen = { next ->
            controlsOpen = false
            loadCode = FeedLoadState.READY.code
            screenCode = next.code
        },
        onCycleEngine = { engineCode = activeEngine.next().code },
    )
}

@Composable
private fun ShowcaseRootSurface(
    chrome: ShowcaseStageChromeState,
    callbacks: ShowcaseStageChromeCallbacks,
    tvConfig: ShowcaseTvConfig,
    audio: ShowcaseAudioPort?,
    launchConfig: ShowcaseLaunchConfig,
    artworkCache: CoastalArtworkCache?,
    backRegistry: ShowcasePredictiveBackRegistry,
    onOpenScreen: (ShowcaseScreen) -> Unit,
    onCycleEngine: () -> Unit,
) {
    var contentSize by remember { mutableStateOf(IntSize.Zero) }
    val simulatedHinge = rememberSimulatedHinge(chrome.foldPosture, contentSize)
    val coastalTokens = rememberCoastalTokens()
    val coastalTypography = rememberCoastalTypography(coastalTokens, tvConfig.textScale)
    val coastalShapes = rememberCoastalShapes(coastalTokens)
    val focusIndication = ShowcaseRootParts.rememberFocusIndication(coastalTokens)
    val tvAudio = audio ?: remember { ShowcaseAudioHost() }
    val tvFocusHost = remember { ShowcaseTvFocusHost() }
    val overscanMod = with(ShowcaseRootParts) { Modifier.tvOverscanPadding(tvConfig, chrome.stageOnly) }
    val innerMod = with(ShowcaseRootParts) { Modifier.fillMaxSize().overscanRootSemantics(tvConfig, chrome.stageOnly) }

    val stageStates = rememberSaveableStateHolder()
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .semantics { testTagsAsResourceId = true }
                .background(coastalTokens.colors.surfaces.canvas)
                .safeDrawingPadding()
                .then(overscanMod)
                .clipToBounds()
                .onSizeChanged { contentSize = it }
                .onKeyEvent { event ->
                    event.type == KeyEventType.KeyDown &&
                        ShowcaseRootParts.handleShortcutKey(event, chrome, callbacks, backRegistry, tvFocusHost)
                },
    ) {
        Box(modifier = innerMod) {
            CompositionLocalProvider(
                LocalCoastalTokens provides coastalTokens,
                LocalCoastalTypography provides coastalTypography,
                LocalCoastalShapes provides coastalShapes,
                LocalCoastalArtworkCache provides artworkCache,
                LocalParchmentHingeBounds provides simulatedHinge,
                LocalIndication provides focusIndication,
                LocalShowcaseTvConfig provides tvConfig,
                LocalShowcaseTvAudio provides tvAudio,
                LocalShowcaseTvFocusHost provides tvFocusHost,
                LocalBringIntoViewSpec provides ShowcaseRootParts.bringIntoViewSpec(tvConfig),
            ) {
                stageStates.SaveableStateProvider(chrome.screen.code) {
                    ShowcaseOverlayHost {
                        ShowcaseRootParts.Content(
                            chrome = chrome,
                            callbacks = callbacks,
                            tvConfig = tvConfig,
                            launchConfig = launchConfig,
                            backRegistry = backRegistry,
                            onOpenScreen = onOpenScreen,
                            onCycleEngine = onCycleEngine,
                        )
                        ShowcaseRootParts.Hinge()
                    }
                }
            }
        }
    }
}

@Immutable
private object ShowcaseRootParts {
    fun Modifier.tvOverscanPadding(
        tvConfig: ShowcaseTvConfig,
        stageOnly: Boolean,
    ): Modifier =
        if (tvConfig.isTv && !stageOnly) {
            this.padding(horizontal = tvConfig.overscanHorizontalDp.dp, vertical = tvConfig.overscanVerticalDp.dp)
        } else {
            this
        }

    fun Modifier.overscanRootSemantics(
        tvConfig: ShowcaseTvConfig,
        stageOnly: Boolean,
    ): Modifier = if (tvConfig.isTv && !stageOnly) this.semantics { testTag = "tv:overscan_root" } else this

    @Composable
    fun rememberFocusIndication(tokens: CoastalTokens): CoastalFocusIndication =
        remember(tokens) {
            CoastalFocusIndication(
                haloColor = tokens.colors.ink.accent,
                pressedHaloColor = tokens.colors.ink.gold,
                focusWashColor = tokens.colors.surfaces.focus,
                cornerRadius = tokens.spacing.cardRadius,
            )
        }

    @Composable
    fun bringIntoViewSpec(tvConfig: ShowcaseTvConfig) =
        if (tvConfig.isTv) {
            remember { ParchmentPivotBringIntoViewSpec(pivotFraction = TV_PIVOT_FRACTION) }
        } else {
            LocalBringIntoViewSpec.current
        }

    @Composable
    fun Hinge() {
        val hinge = LocalParchmentHingeBounds.current
        if (!hinge.isEmpty) {
            SimulatedHingeOverlay(hinge, Modifier.fillMaxSize())
        }
    }

    @Composable
    fun Content(
        chrome: ShowcaseStageChromeState,
        callbacks: ShowcaseStageChromeCallbacks,
        tvConfig: ShowcaseTvConfig,
        launchConfig: ShowcaseLaunchConfig,
        backRegistry: ShowcasePredictiveBackRegistry,
        onOpenScreen: (ShowcaseScreen) -> Unit,
        onCycleEngine: () -> Unit,
    ) {
        val homeTopics = remember { buildHomeTopics() }
        when {
            tvConfig.isTv && !chrome.stageOnly ->
                TvAppShell(chrome, callbacks, launchConfig, backRegistry, homeTopics, onOpenScreen, onCycleEngine)
            chrome.screen == ShowcaseScreen.HOME ->
                CoastalHomeScreen(chrome.engine, homeTopics, onOpenScreen, onCycleEngine)
            else ->
                ShowcaseActiveStage(chrome, callbacks, launchConfig, backRegistry)
        }
    }

    fun handleShortcutKey(
        event: KeyEvent,
        chrome: ShowcaseStageChromeState,
        callbacks: ShowcaseStageChromeCallbacks,
        backRegistry: ShowcasePredictiveBackRegistry,
        focusHost: ShowcaseTvFocusHost,
    ): Boolean =
        when {
            ShowcaseTvKeys.isMenuKey(event.key) && chrome.screen != ShowcaseScreen.HOME && !chrome.stageOnly -> {
                if (event.nativeKeyEvent.repeatCount == 0 && !backRegistry.hasActiveInterceptor()) {
                    toggleControls(chrome, callbacks, focusHost)
                }
                true
            }
            ShowcaseTvKeys.isBackKey(event.key) -> {
                when {
                    backRegistry.dispatchPressed() -> true
                    chrome.controlsOpen -> {
                        callbacks.onToggleControls(false)
                        true
                    }
                    chrome.screen != ShowcaseScreen.HOME -> {
                        callbacks.onBackToHome()
                        true
                    }
                    else -> false
                }
            }
            else -> false
        }

    private fun toggleControls(
        chrome: ShowcaseStageChromeState,
        callbacks: ShowcaseStageChromeCallbacks,
        focusHost: ShowcaseTvFocusHost,
    ) {
        when {
            chrome.controlsOpen -> callbacks.onToggleControls(false)
            !focusHost.isModalActive -> {
                focusHost.armControls(fromTrigger = false)
                focusHost.captureStageFocusBeforeControls()
                callbacks.onToggleControls(true)
            }
        }
    }

    @Composable
    private fun TvAppShell(
        chrome: ShowcaseStageChromeState,
        callbacks: ShowcaseStageChromeCallbacks,
        launchConfig: ShowcaseLaunchConfig,
        backRegistry: ShowcasePredictiveBackRegistry,
        homeTopics: HomeTopicList,
        onOpenScreen: (ShowcaseScreen) -> Unit,
        onCycleEngine: () -> Unit,
    ) {
        val tokens = LocalCoastalTokens.current
        val hints = remember(chrome.screen) { tvHintsForScreen(chrome.screen) }

        Box(modifier = Modifier.fillMaxSize()) {
            val maxWidth =
                with(LocalDensity.current) {
                    LocalWindowInfo.current.containerSize.width
                        .toDp()
                }
            val railWidth =
                if (maxWidth >= TV_RAIL_BREAKPOINT_DP.dp) {
                    TV_RAIL_WIDE_WIDTH_DP.dp
                } else {
                    TV_RAIL_COMPACT_WIDTH_DP.dp
                }
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(tokens.spacing.md),
            ) {
                ShowcaseTvNavigationRail(
                    chrome = chrome,
                    railWidth = railWidth,
                    onSelectScreen = onOpenScreen,
                    onSelectEngine = callbacks.onSelectEngine,
                    onToggleControls = callbacks.onToggleControls,
                )
                Column(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(tokens.spacing.sm),
                ) {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        if (chrome.screen == ShowcaseScreen.HOME) {
                            CoastalHomeScreen(chrome.engine, homeTopics, onOpenScreen, onCycleEngine)
                        } else {
                            ShowcaseActiveStage(chrome, callbacks, launchConfig, backRegistry)
                        }
                    }
                    ShowcaseTvHintBar(
                        hints = hints,
                    )
                }
            }
        }
    }
}

@Composable
private fun ShowcaseActiveStage(
    chrome: ShowcaseStageChromeState,
    callbacks: ShowcaseStageChromeCallbacks,
    launchConfig: ShowcaseLaunchConfig,
    backRegistry: ShowcasePredictiveBackRegistry,
) {
    when (chrome.screen) {
        ShowcaseScreen.HOME -> Unit
        ShowcaseScreen.G1_SOCIAL -> SocialDiscoveryScreen(chrome, callbacks)
        ShowcaseScreen.G2_PHOTOS -> PhotoLibraryScreen(chrome, callbacks, backRegistry, launchConfig)
        ShowcaseScreen.G3_PUBLICATION -> PublicationIssueScreen(chrome, callbacks)
        ShowcaseScreen.G4_TRAVEL -> TravelStoryScreen(chrome, callbacks)
        ShowcaseScreen.G5_MEDIA -> MediaBrowserScreen(chrome, callbacks)
        ShowcaseScreen.SPATIAL_GALLERY -> SpatialGalleryScreen(chrome, callbacks, launchConfig.spatialMode)
        ShowcaseScreen.CUSTOM_STUDIO -> CustomStudioScreen(chrome, callbacks)
    }
}

@Composable
private fun rememberSimulatedHinge(
    posture: ShowcaseFoldPosture,
    contentSize: IntSize,
): ParchmentHingeBounds {
    val density = LocalDensity.current
    val hingePx = with(density) { HINGE_STRIP_DP.dp.roundToPx() }
    val fallbackSize =
        remember(density) {
            with(density) { IntSize(DEFAULT_FOLD_WIDTH_DP.dp.roundToPx(), DEFAULT_FOLD_HEIGHT_DP.dp.roundToPx()) }
        }
    return remember(posture, contentSize, fallbackSize, hingePx) {
        computeSimulatedHinge(posture, contentSize, fallbackSize, hingePx)
    }
}

private fun computeSimulatedHinge(
    posture: ShowcaseFoldPosture,
    contentSize: IntSize,
    fallbackSize: IntSize,
    thicknessPx: Int,
): ParchmentHingeBounds {
    val width = if (contentSize.width > 0) contentSize.width else fallbackSize.width
    val height = if (contentSize.height > 0) contentSize.height else fallbackSize.height
    val half = thicknessPx / 2
    return when (posture) {
        ShowcaseFoldPosture.FLAT -> ParchmentHingeBounds.None
        ShowcaseFoldPosture.BOOK -> {
            val left = (width / 2 - half).coerceAtLeast(0)
            val right = (left + thicknessPx).coerceAtMost(width)
            ParchmentHingeBounds(
                leftPx = left,
                topPx = 0,
                rightPx = right,
                bottomPx = height,
                isVerticalHinge = true,
                isSeparating = true,
            )
        }
        ShowcaseFoldPosture.TABLETOP -> {
            val top = (height / 2 - half).coerceAtLeast(0)
            val bottom = (top + thicknessPx).coerceAtMost(height)
            ParchmentHingeBounds(
                leftPx = 0,
                topPx = top,
                rightPx = width,
                bottomPx = bottom,
                isVerticalHinge = false,
                isSeparating = true,
            )
        }
    }
}

@Composable
private fun SimulatedHingeOverlay(
    hinge: ParchmentHingeBounds,
    modifier: Modifier = Modifier,
) {
    val accent = LocalCoastalTokens.current.colors.ink.accent
    val bandColor = accent.copy(alpha = HINGE_BAND_ALPHA)
    val creaseColor = accent.copy(alpha = HINGE_CREASE_ALPHA)
    Spacer(
        modifier =
            modifier.drawBehind {
                val creasePx = HINGE_CREASE_DP.dp.toPx()
                if (hinge.isVerticalHinge) {
                    val left = hinge.leftPx.toFloat()
                    val bandWidth = hinge.widthPx.toFloat()
                    val cx = left + bandWidth * HALF
                    drawRect(bandColor, Offset(left, 0f), Size(bandWidth, size.height))
                    drawRect(creaseColor, Offset(cx - creasePx * HALF, 0f), Size(creasePx, size.height))
                } else {
                    val top = hinge.topPx.toFloat()
                    val bandHeight = hinge.heightPx.toFloat()
                    val cy = top + bandHeight * HALF
                    drawRect(bandColor, Offset(0f, top), Size(size.width, bandHeight))
                    drawRect(creaseColor, Offset(0f, cy - creasePx * HALF), Size(size.width, creasePx))
                }
            },
    )
}
