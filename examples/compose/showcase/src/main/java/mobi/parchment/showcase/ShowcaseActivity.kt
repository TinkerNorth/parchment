// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import android.os.Bundle
import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.LocalParchmentHingeBounds
import mobi.parchment.compose.lazy.ParchmentHingeBounds

private const val HINGE_STRIP_DP: Int = 24
private const val HINGE_CREASE_DP: Float = 2f
private const val HINGE_BAND_ALPHA: Float = 0.14f
private const val HINGE_CREASE_ALPHA: Float = 0.45f
private const val DEFAULT_FOLD_WIDTH_DP: Int = 360
private const val DEFAULT_FOLD_HEIGHT_DP: Int = 640
private const val HALF: Float = 0.5f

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
private class ShowcaseBackPressedCallback(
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

/**
 * Interactive offline Coastal Editorial showcase hosting Parchment's Home gallery and seven
 * adoption stages (`G1`–`G7`) with a live engine switcher comparing `:parchment-compose-native`,
 * `:parchment-compose`, and Compose Foundation baselines.
 */
@Stable
class ShowcaseActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val artworkCache = resolveSharedArtworkCache(applicationContext)
        artworkCache.prewarmHomePlates(resources.displayMetrics.density)
        val backCoordinator = ShowcaseBackCoordinator()
        val backCallback = ShowcaseBackPressedCallback(backCoordinator)
        onBackPressedDispatcher.addCallback(this, backCallback)
        val backBridge = ShowcaseBackBridge(backCoordinator, backCallback)

        val initialScreen = ShowcaseScreen.fromCode(intent?.getStringExtra(EXTRA_SCREEN))
        val initialEngine = ShowcaseEngine.fromCode(intent?.getStringExtra(EXTRA_ENGINE))
        val initialLoadState = FeedLoadState.fromCode(intent?.getStringExtra(EXTRA_LOAD_STATE))
        val initialFoldPosture = ShowcaseFoldPosture.fromCode(intent?.getStringExtra(EXTRA_FOLD_POSTURE))
        val launchConfig =
            ShowcaseLaunchConfig(
                spatialMode = SpatialGalleryMode.fromCode(intent?.getStringExtra(EXTRA_SPATIAL_MODE)),
                photoMode = parsePhotoMorphMode(intent?.getStringExtra(EXTRA_PHOTO_MODE)),
                carouselPreset = PhotoCarouselPreset.fromCode(intent?.getStringExtra(EXTRA_CAROUSEL_PRESET)),
                carouselVertical = intent?.getBooleanExtra(EXTRA_CAROUSEL_VERTICAL, false) == true,
                carouselCircular = intent?.getBooleanExtra(EXTRA_CAROUSEL_CIRCULAR, false) == true,
                carouselAutoPlay = intent?.getBooleanExtra(EXTRA_CAROUSEL_AUTOPLAY, false) == true,
                stageOnly = intent?.getBooleanExtra(EXTRA_STAGE_ONLY, false) == true,
            )
        val root =
            ComposeView(this).apply {
                id = R.id.showcase_compose_root
                setContent {
                    ShowcaseAppRoot(
                        initialScreen = initialScreen,
                        initialEngine = initialEngine,
                        initialLoadState = initialLoadState,
                        initialFoldPosture = initialFoldPosture,
                        launchConfig = launchConfig,
                        artworkCache = artworkCache,
                        backBridge = backBridge,
                    )
                }
            }
        setContentView(root)
    }

    companion object {
        const val EXTRA_SCREEN: String = "showcase_screen"
        const val EXTRA_ENGINE: String = "showcase_engine"
        const val EXTRA_LOAD_STATE: String = "showcase_load_state"
        const val EXTRA_SPATIAL_MODE: String = "showcase_spatial_mode"
        const val EXTRA_PHOTO_MODE: String = "showcase_photo_mode"
        const val EXTRA_CAROUSEL_PRESET: String = "showcase_carousel_preset"
        const val EXTRA_CAROUSEL_VERTICAL: String = "showcase_carousel_vertical"
        const val EXTRA_CAROUSEL_CIRCULAR: String = "showcase_carousel_circular"
        const val EXTRA_CAROUSEL_AUTOPLAY: String = "showcase_carousel_autoplay"
        const val EXTRA_FOLD_POSTURE: String = "showcase_fold_posture"
        const val EXTRA_STAGE_ONLY: String = "showcase_stage_only"
    }
}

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
    launchConfig: ShowcaseLaunchConfig,
    artworkCache: CoastalArtworkCache?,
    backRegistry: ShowcasePredictiveBackRegistry,
    onOpenScreen: (ShowcaseScreen) -> Unit,
    onCycleEngine: () -> Unit,
) {
    var contentSize by remember { mutableStateOf(IntSize.Zero) }
    val simulatedHinge = rememberSimulatedHinge(chrome.foldPosture, contentSize)
    val coastalTokens = rememberCoastalTokens()
    val coastalTypography = rememberCoastalTypography(coastalTokens)
    val coastalShapes = rememberCoastalShapes(coastalTokens)
    val homeTopics = remember { buildHomeTopics() }

    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .semantics { testTagsAsResourceId = true }
                .background(coastalTokens.colors.surfaces.canvas)
                .safeDrawingPadding()
                .clipToBounds()
                .onSizeChanged { contentSize = it },
    ) {
        CompositionLocalProvider(
            LocalCoastalTokens provides coastalTokens,
            LocalCoastalTypography provides coastalTypography,
            LocalCoastalShapes provides coastalShapes,
            LocalCoastalArtworkCache provides artworkCache,
            LocalParchmentHingeBounds provides simulatedHinge,
        ) {
            if (chrome.screen == ShowcaseScreen.HOME) {
                CoastalHomeScreen(chrome.engine, homeTopics, onOpenScreen, onCycleEngine)
            } else {
                ShowcaseActiveStage(chrome, callbacks, launchConfig, backRegistry)
            }
        }
        if (chrome.foldPosture != ShowcaseFoldPosture.FLAT && !simulatedHinge.isEmpty) {
            SimulatedHingeOverlay(simulatedHinge, Modifier.matchParentSize())
        }
    }
}

@Composable
private fun ShowcaseBackSyncEffect(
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
