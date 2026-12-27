// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp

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
) {
    var screenCode by rememberSaveable { mutableStateOf(initialScreen.code) }
    var engineCode by rememberSaveable { mutableStateOf(initialEngine.code) }
    var loadCode by rememberSaveable { mutableStateOf(initialLoadState.code) }

    val activeScreen = ShowcaseScreen.fromCode(screenCode)
    val activeEngine = ShowcaseEngine.fromCode(engineCode)
    val activeLoad = FeedLoadState.fromCode(loadCode)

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
        ShowcaseEngineBar(active = activeEngine) { engine ->
            engineCode = engine.code
        }
        Box(modifier = Modifier.weight(1f)) {
            ShowcaseActiveContent(activeScreen, activeEngine, activeLoad) { nextLoad ->
                loadCode = nextLoad.code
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
