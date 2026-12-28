// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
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

internal enum class ShowcaseFoldPosture(
    val code: String,
    val label: String,
) {
    FLAT("flat", "Fold: Flat"),
    BOOK("book", "Fold: Book"),
    TABLETOP("tabletop", "Fold: Tabletop"),
    ;

    fun next(): ShowcaseFoldPosture =
        when (this) {
            FLAT -> BOOK
            BOOK -> TABLETOP
            TABLETOP -> FLAT
        }

    companion object {
        fun fromCode(raw: String?): ShowcaseFoldPosture = entries.firstOrNull { it.code == raw } ?: FLAT
    }
}

/**
 * Interactive offline showcase hosting Parchment's six adoption cases (`G1`–`G6`) with a live
 * engine switcher comparing `:parchment-compose-native`, `:parchment-compose`, and Compose
 * Foundation baselines.
 */
class ShowcaseActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val initialScreen = ShowcaseScreen.fromCode(intent?.getStringExtra(EXTRA_SCREEN))
        val initialEngine = ShowcaseEngine.fromCode(intent?.getStringExtra(EXTRA_ENGINE))
        val initialLoadState = FeedLoadState.fromCode(intent?.getStringExtra(EXTRA_LOAD_STATE))
        val root =
            ComposeView(this).apply {
                id = R.id.showcase_compose_root
                setContent {
                    ShowcaseAppRoot(
                        initialScreen = initialScreen,
                        initialEngine = initialEngine,
                        initialLoadState = initialLoadState,
                    )
                }
            }
        setContentView(root)
    }

    companion object {
        const val EXTRA_SCREEN: String = "showcase_screen"
        const val EXTRA_ENGINE: String = "showcase_engine"
        const val EXTRA_LOAD_STATE: String = "showcase_load_state"
    }
}

@Composable
internal fun ShowcaseAppRoot(
    initialScreen: ShowcaseScreen = ShowcaseScreen.G1_SOCIAL,
    initialEngine: ShowcaseEngine = ShowcaseEngine.PARCHMENT_NATIVE,
    initialLoadState: FeedLoadState = FeedLoadState.READY,
    initialFoldPosture: ShowcaseFoldPosture = ShowcaseFoldPosture.FLAT,
) {
    var screenCode by rememberSaveable { mutableStateOf(initialScreen.code) }
    var engineCode by rememberSaveable { mutableStateOf(initialEngine.code) }
    var loadCode by rememberSaveable { mutableStateOf(initialLoadState.code) }
    var foldCode by rememberSaveable { mutableStateOf(initialFoldPosture.code) }
    var contentSize by remember { mutableStateOf(IntSize.Zero) }

    val activeScreen = ShowcaseScreen.fromCode(screenCode)
    val activeEngine = ShowcaseEngine.fromCode(engineCode)
    val activeLoad = FeedLoadState.fromCode(loadCode)
    val activeFold = ShowcaseFoldPosture.fromCode(foldCode)
    val simulatedHinge = rememberSimulatedHinge(activeFold, contentSize)
    val coastalTokens = rememberCoastalTokens()

    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .semantics { testTagsAsResourceId = true }
                .background(Color(COLOR_BG))
                .safeDrawingPadding()
                .padding(SHOWCASE_GAP_SM_DP.dp),
        verticalArrangement = Arrangement.spacedBy(SHOWCASE_GAP_SM_DP.dp),
    ) {
        ShowcaseScreenBar(active = activeScreen) { screen ->
            screenCode = screen.code
            loadCode = FeedLoadState.READY.code
        }
        ShowcaseEngineBar(
            active = activeEngine,
            foldPosture = activeFold,
            onSelect = { engine -> engineCode = engine.code },
            onCycleFold = { foldCode = activeFold.next().code },
        )
        Box(
            modifier =
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clipToBounds()
                    .onSizeChanged { contentSize = it },
        ) {
            CompositionLocalProvider(
                LocalParchmentHingeBounds provides simulatedHinge,
                LocalCoastalTokens provides coastalTokens,
            ) {
                ShowcaseActiveContent(activeScreen, activeEngine, activeLoad) { nextLoad ->
                    loadCode = nextLoad.code
                }
            }
            if (activeFold != ShowcaseFoldPosture.FLAT && !simulatedHinge.isEmpty) {
                SimulatedHingeOverlay(simulatedHinge, Modifier.matchParentSize())
            }
        }
    }
}

@Composable
private fun ShowcaseActiveContent(
    screen: ShowcaseScreen,
    engine: ShowcaseEngine,
    loadState: FeedLoadState,
    onLoadStateChange: (FeedLoadState) -> Unit,
) {
    when (screen) {
        ShowcaseScreen.G1_SOCIAL -> SocialDiscoveryScreen(engine, loadState, onLoadStateChange)
        ShowcaseScreen.G2_PHOTOS -> PhotoLibraryScreen(engine, loadState, onLoadStateChange)
        ShowcaseScreen.G3_PUBLICATION -> PublicationIssueScreen(engine, loadState, onLoadStateChange)
        ShowcaseScreen.G4_TRAVEL -> TravelStoryScreen(engine, loadState, onLoadStateChange)
        ShowcaseScreen.G5_MEDIA -> MediaBrowserScreen(engine, loadState, onLoadStateChange)
        ShowcaseScreen.SPATIAL_GALLERY -> SpatialGalleryScreen(engine, loadState, onLoadStateChange)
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
    val bandColor = Color(COLOR_ACCENT).copy(alpha = HINGE_BAND_ALPHA)
    val creaseColor = Color(COLOR_ACCENT).copy(alpha = HINGE_CREASE_ALPHA)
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
