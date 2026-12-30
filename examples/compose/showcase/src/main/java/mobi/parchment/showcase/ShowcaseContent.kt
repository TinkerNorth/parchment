// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.lifecycleScope
import mobi.parchment.showcase.ShowcaseActivity.EXTRA_CAROUSEL_AUTOPLAY
import mobi.parchment.showcase.ShowcaseActivity.EXTRA_CAROUSEL_CIRCULAR
import mobi.parchment.showcase.ShowcaseActivity.EXTRA_CAROUSEL_PRESET
import mobi.parchment.showcase.ShowcaseActivity.EXTRA_CAROUSEL_VERTICAL
import mobi.parchment.showcase.ShowcaseActivity.EXTRA_ENGINE
import mobi.parchment.showcase.ShowcaseActivity.EXTRA_FOLD_POSTURE
import mobi.parchment.showcase.ShowcaseActivity.EXTRA_LOAD_STATE
import mobi.parchment.showcase.ShowcaseActivity.EXTRA_PHOTO_MODE
import mobi.parchment.showcase.ShowcaseActivity.EXTRA_SCREEN
import mobi.parchment.showcase.ShowcaseActivity.EXTRA_SPATIAL_MODE
import mobi.parchment.showcase.ShowcaseActivity.EXTRA_STAGE_ONLY
import mobi.parchment.showcase.ShowcaseActivity.EXTRA_TV_MODE
import mobi.parchment.showcase.data.CoastalArtworkCache
import mobi.parchment.showcase.data.prewarmHomePlates
import mobi.parchment.showcase.domain.FeedLoadState
import mobi.parchment.showcase.domain.ShowcaseEngine
import mobi.parchment.showcase.domain.ShowcaseFoldPosture
import mobi.parchment.showcase.domain.ShowcaseScreen
import mobi.parchment.showcase.domain.SpatialGalleryMode
import mobi.parchment.showcase.domain.stages.PhotoCarouselPreset
import mobi.parchment.showcase.ui.kit.ShowcaseLaunchConfig
import mobi.parchment.showcase.ui.kit.parsePhotoMorphMode
import mobi.parchment.showcase.ui.kit.resolveShowcaseTvConfig
import mobi.parchment.showcase.ui.shell.ShowcaseAppRoot
import mobi.parchment.showcase.ui.shell.ShowcaseAudioHost
import mobi.parchment.showcase.ui.shell.ShowcaseBackBridge
import mobi.parchment.showcase.ui.shell.ShowcaseBackCoordinator
import mobi.parchment.showcase.ui.shell.ShowcaseBackPressedCallback

/** Installs the Android and Compose content once. No platform host escapes as a composable parameter. */
internal object ShowcaseContent {
    @JvmStatic
    fun install(activity: ShowcaseActivity): CoastalArtworkCache =
        with(activity) {
            val artworkCache = CoastalArtworkCache(applicationContext, lifecycleScope)
            val audio = ShowcaseAudioHost()
            window.decorView.setTag(R.id.showcase_artwork_cache, artworkCache)
            window.decorView.setTag(R.id.showcase_audio, audio)
            artworkCache.prewarmHomePlates(resources.displayMetrics.density)
            val backCoordinator = ShowcaseBackCoordinator()
            val backCallback = ShowcaseBackPressedCallback(backCoordinator)
            onBackPressedDispatcher.addCallback(this, backCallback)
            val backBridge = ShowcaseBackBridge(backCoordinator, backCallback)

            val initialScreen = ShowcaseScreen.fromCode(intent?.getStringExtra(EXTRA_SCREEN))
            val initialEngine = ShowcaseEngine.fromCode(intent?.getStringExtra(EXTRA_ENGINE))
            val initialLoadState = FeedLoadState.fromCode(intent?.getStringExtra(EXTRA_LOAD_STATE))
            val initialFoldPosture = ShowcaseFoldPosture.fromCode(intent?.getStringExtra(EXTRA_FOLD_POSTURE))
            val tvModeOverride =
                if (intent?.hasExtra(EXTRA_TV_MODE) == true) {
                    intent.getBooleanExtra(EXTRA_TV_MODE, false)
                } else {
                    null
                }
            val detectedTvConfig = resolveShowcaseTvConfig(this, tvModeOverride)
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
                            audio = audio,
                            tvConfigOverride = detectedTvConfig,
                        )
                    }
                }
            installRoot(root)
            artworkCache
        }
}
