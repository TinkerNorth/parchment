// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.stages.photos

import android.os.Bundle
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue
import mobi.parchment.compose.lazy.ParchmentBackReturnState
import mobi.parchment.compose.lazy.ParchmentIndicatorStyle
import mobi.parchment.compose.lazy.ParchmentMorphMode
import mobi.parchment.compose.lazy.ParchmentPinchZoomState
import mobi.parchment.compose.lazy.ParchmentSelectionState
import mobi.parchment.showcase.data.CoastalDatasetStyle
import mobi.parchment.showcase.data.PhotoAlbumList
import mobi.parchment.showcase.data.PhotoEntry
import mobi.parchment.showcase.data.buildPhotoAlbum
import mobi.parchment.showcase.data.coastalPlateForIndex
import mobi.parchment.showcase.domain.ShowcaseEngine
import mobi.parchment.showcase.domain.stages.PhotoCarouselPreset
import mobi.parchment.showcase.ui.kit.PhotoCarouselConfig
import mobi.parchment.showcase.ui.kit.ShowcaseLaunchConfig
import mobi.parchment.showcase.ui.kit.parsePhotoMorphMode

@Stable
internal class PhotoLibraryUiState(
    initialPhotos: PhotoAlbumList,
    initialMode: ParchmentMorphMode = ParchmentMorphMode.GRID,
    initialCarousel: PhotoCarouselConfig = PhotoCarouselConfig(),
) {
    var photos: PhotoAlbumList by mutableStateOf(initialPhotos)
    var mode: ParchmentMorphMode by mutableStateOf(initialMode)
    var carousel: PhotoCarouselConfig by mutableStateOf(initialCarousel)
    var selectedId: Long? by mutableStateOf(initialPhotos.items.firstOrNull()?.id)
    var detailOpen: Boolean by mutableStateOf(false)
    var prependCount: Int by mutableIntStateOf(0)

    fun saveToBundle(): Bundle =
        Bundle().apply {
            putString(KEY_PHOTO_MODE, mode.name)
            putString(KEY_PHOTO_PRESET, carousel.preset.code)
            putBoolean(KEY_PHOTO_AUTOPLAY, carousel.autoPlayEnabled)
            putBoolean(KEY_PHOTO_VERTICAL, carousel.vertical)
            putBoolean(KEY_PHOTO_CIRCULAR, carousel.circular)
            putString(KEY_PHOTO_INDICATOR, carousel.indicatorStyle.name)
            putLong(KEY_PHOTO_SELECTED_ID, selectedId ?: NO_PHOTO_SELECTED_ID)
            putBoolean(KEY_PHOTO_DETAIL_OPEN, detailOpen)
            putInt(KEY_PHOTO_PREPEND_COUNT, prependCount)
            putLongArray(KEY_PHOTO_IDS, photos.items.map { it.id }.toLongArray())
        }

    fun restoreFromBundle(
        bundle: Bundle,
        basePhotos: PhotoAlbumList,
    ) {
        mode = parsePhotoMorphMode(bundle.getString(KEY_PHOTO_MODE))
        val savedIndicator =
            ParchmentIndicatorStyle.entries.firstOrNull { it.name == bundle.getString(KEY_PHOTO_INDICATOR) }
                ?: ParchmentIndicatorStyle.SCROLLING_DOTS
        carousel =
            PhotoCarouselConfig(
                preset = PhotoCarouselPreset.fromCode(bundle.getString(KEY_PHOTO_PRESET)),
                autoPlayEnabled = bundle.getBoolean(KEY_PHOTO_AUTOPLAY, false),
                vertical = bundle.getBoolean(KEY_PHOTO_VERTICAL, false),
                circular = bundle.getBoolean(KEY_PHOTO_CIRCULAR, false),
                indicatorStyle = savedIndicator,
            )
        prependCount = bundle.getInt(KEY_PHOTO_PREPEND_COUNT, 0).coerceAtLeast(0)
        val savedIds = bundle.getLongArray(KEY_PHOTO_IDS)
        if (savedIds != null) {
            val baseById = basePhotos.items.associateBy { it.id }
            val restored =
                savedIds.distinct().mapNotNull { id ->
                    baseById[id]
                        ?: if (id > PHOTO_PREPEND_ID_BASE && id <= PHOTO_PREPEND_ID_BASE + prependCount) {
                            PhotoLibraryStateParts.buildPrependedPhoto((id - PHOTO_PREPEND_ID_BASE).toInt())
                        } else {
                            null
                        }
                }
            photos = PhotoAlbumList(restored)
        }
        val rawSelected = bundle.getLong(KEY_PHOTO_SELECTED_ID, NO_PHOTO_SELECTED_ID)
        selectedId =
            if (rawSelected == NO_PHOTO_SELECTED_ID) {
                null
            } else {
                photos.items.firstOrNull { it.id == rawSelected }?.id ?: photos.items.firstOrNull()?.id
            }
        detailOpen = bundle.getBoolean(KEY_PHOTO_DETAIL_OPEN, false) && selectedId != null
    }

    fun formatStatus(
        engine: ShowcaseEngine,
        backState: ParchmentBackReturnState,
        zoomState: ParchmentPinchZoomState,
        selectionState: ParchmentSelectionState,
    ): String {
        val selected = photos.items.firstOrNull { it.id == selectedId }
        val carouselSuffix =
            if (mode == ParchmentMorphMode.CAROUSEL) {
                " preset=${carousel.preset.code} autoplay=${carousel.autoPlayEnabled} " +
                    "vertical=${carousel.vertical} circular=${carousel.circular}"
            } else {
                ""
            }
        return "g2:${engine.code} mode=${mode.name.lowercase()} count=${photos.size} " +
            "sel=${selected?.id ?: 0L} detail=${if (detailOpen) "open" else "closed"} " +
            "back=${backState.isCommitted}$carouselSuffix cols=${zoomState.columnCount} " +
            "selCount=${selectionState.selectedKeys.size}"
    }

    fun prependNewPhoto() {
        prependCount++
        photos = PhotoAlbumList(listOf(PhotoLibraryStateParts.buildPrependedPhoto(prependCount)) + photos.items)
    }

    fun dropSelected(selectionState: ParchmentSelectionState) {
        val id = selectedId ?: return
        photos = PhotoAlbumList(photos.items.filterNot { it.id == id })
        selectionState.setSelected(id, false)
        selectedId = photos.items.firstOrNull()?.id
        detailOpen = false
    }

    fun resetAlbum(selectionState: ParchmentSelectionState) {
        photos = buildPhotoAlbum()
        prependCount = 0
        selectedId = photos.items.firstOrNull()?.id
        selectionState.clear()
    }

    fun controlsState(lassoActive: Boolean): PhotoControlsState =
        PhotoControlsState(
            mode = mode,
            carousel = carousel,
            lassoActive = lassoActive,
        )

    fun openDetail(backState: ParchmentBackReturnState) {
        if (photos.items.any { it.id == selectedId }) {
            backState.reset()
            detailOpen = true
        }
    }

    fun finishBack(
        backState: ParchmentBackReturnState,
        commit: Boolean,
    ) {
        if (!detailOpen) return
        backState.updateProgress(BACK_SCRUB_MID)
        if (commit) {
            backState.commit()
            detailOpen = false
        } else {
            backState.cancel()
        }
    }
}

@Immutable
internal object PhotoLibraryStateParts {
    fun buildPrependedPhoto(ordinal: Int): PhotoEntry {
        val plate = coastalPlateForIndex(ordinal)
        return PhotoEntry(
            id = PHOTO_PREPEND_ID_BASE + ordinal,
            title = "New #$ordinal · ${plate.title}",
            aspectRatio = CoastalDatasetStyle.aspectRatioForIndex(ordinal),
            tint = CoastalDatasetStyle.tintForIndex(ordinal),
            note = plate.note,
            artworkRes = plate.artworkRes,
            framing = plate.framing,
        )
    }

    fun carouselFromLaunch(launchConfig: ShowcaseLaunchConfig): PhotoCarouselConfig =
        PhotoCarouselConfig(
            preset = launchConfig.carouselPreset,
            autoPlayEnabled = launchConfig.carouselAutoPlay,
            vertical = launchConfig.carouselVertical,
            circular = launchConfig.carouselCircular,
            indicatorStyle =
                if (launchConfig.carouselAutoPlay) {
                    ParchmentIndicatorStyle.SEGMENTED_BAR
                } else {
                    ParchmentIndicatorStyle.SCROLLING_DOTS
                },
        )

    fun uiStateSaver(basePhotos: PhotoAlbumList): Saver<PhotoLibraryUiState, Bundle> =
        Saver(
            save = { it.saveToBundle() },
            restore = { bundle -> PhotoLibraryUiState(basePhotos).apply { restoreFromBundle(bundle, basePhotos) } },
        )
}
