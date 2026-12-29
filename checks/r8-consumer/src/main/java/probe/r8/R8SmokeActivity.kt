// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package probe.r8

import android.graphics.Rect
import android.os.Bundle
import android.os.Parcel
import android.os.Parcelable
import android.util.Log
import android.util.SparseArray
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import mobi.parchment.adpf.AdpfWorkloadHintSink
import mobi.parchment.compose.CarouselStyle
import mobi.parchment.compose.ParallaxLayers
import mobi.parchment.compose.ParchmentCarousel
import mobi.parchment.compose.ParchmentComposeRow
import mobi.parchment.compose.ParchmentGrid
import mobi.parchment.compose.ParchmentJustifiedGrid
import mobi.parchment.compose.ParchmentList
import mobi.parchment.compose.ParchmentMasonryGrid
import mobi.parchment.compose.ParchmentParallax
import mobi.parchment.compose.ParchmentPatternGrid
import mobi.parchment.compose.ParchmentShelf
import mobi.parchment.compose.lazy.LazyParchmentCardDeck
import mobi.parchment.compose.lazy.LazyParchmentCarousel
import mobi.parchment.compose.lazy.LazyParchmentGrid
import mobi.parchment.compose.lazy.LazyParchmentList
import mobi.parchment.compose.lazy.LocalParchmentHingeBounds
import mobi.parchment.compose.lazy.ParchmentAccordionState
import mobi.parchment.compose.lazy.ParchmentAutoPlayLoopMode
import mobi.parchment.compose.lazy.ParchmentCarouselPreset
import mobi.parchment.compose.lazy.ParchmentChromeScrollState
import mobi.parchment.compose.lazy.ParchmentGridCells
import mobi.parchment.compose.lazy.ParchmentHapticDetentConfig
import mobi.parchment.compose.lazy.ParchmentHingeBounds
import mobi.parchment.compose.lazy.ParchmentIndicatorStyle
import mobi.parchment.compose.lazy.ParchmentKeySet
import mobi.parchment.compose.lazy.ParchmentMotionPresets
import mobi.parchment.compose.lazy.ParchmentPageIndicator
import mobi.parchment.compose.lazy.ParchmentPinchColumnTiers
import mobi.parchment.compose.lazy.ParchmentPrependAnchorPolicy
import mobi.parchment.compose.lazy.expandableSection
import mobi.parchment.compose.lazy.parchmentCollapsingHeader
import mobi.parchment.compose.lazy.parchmentHapticDetents
import mobi.parchment.compose.lazy.parchmentPinchToZoom
import mobi.parchment.compose.lazy.parchmentSpatialMotion
import mobi.parchment.compose.lazy.rememberParchmentAccordionState
import mobi.parchment.compose.lazy.rememberParchmentAutoPlayController
import mobi.parchment.compose.lazy.rememberParchmentCardDeckState
import mobi.parchment.compose.lazy.rememberParchmentChromeScrollState
import mobi.parchment.compose.lazy.rememberParchmentPinchZoomState
import mobi.parchment.compose.lazy.rememberParchmentPlaybackFocusState
import mobi.parchment.compose.lazy.rememberParchmentState
import mobi.parchment.compose.lazy.rememberParchmentViewabilityTracker
import mobi.parchment.compose.rememberShelfStateStore
import mobi.parchment.coroutines.awaitSmoothScrollToPosition
import mobi.parchment.coroutines.viewportStates
import mobi.parchment.recyclerview.PooledRowLayout
import mobi.parchment.widget.adapterview.ActivePlaybackFocusController
import mobi.parchment.widget.adapterview.CardDeckTouchController
import mobi.parchment.widget.adapterview.CardTransformPresets
import mobi.parchment.widget.adapterview.CarouselAutoPlayController
import mobi.parchment.widget.adapterview.CarouselIndicatorView
import mobi.parchment.widget.adapterview.CollapsingChromeTracker
import mobi.parchment.widget.adapterview.DepthBackdropLayer
import mobi.parchment.widget.adapterview.DepthBackdropRenderer
import mobi.parchment.widget.adapterview.DragRangeSelectController
import mobi.parchment.widget.adapterview.FoldHingeBounds
import mobi.parchment.widget.adapterview.GridPinchZoomController
import mobi.parchment.widget.adapterview.HapticDetentConfig
import mobi.parchment.widget.adapterview.HapticDetentController
import mobi.parchment.widget.adapterview.HapticDetentType
import mobi.parchment.widget.adapterview.ImageCropParallax
import mobi.parchment.widget.adapterview.ItemMotionPose
import mobi.parchment.widget.adapterview.MagneticSnapPolicy
import mobi.parchment.widget.adapterview.MaskedCarouselView
import mobi.parchment.widget.adapterview.MaskedCarouselView.Preset
import mobi.parchment.widget.adapterview.MotionTransform3D
import mobi.parchment.widget.adapterview.PlaybackFocusConfig
import mobi.parchment.widget.adapterview.PrependAnchorPolicy
import mobi.parchment.widget.adapterview.RecyclerParallaxView
import mobi.parchment.widget.adapterview.SectionAdapter
import mobi.parchment.widget.adapterview.SectionScrubber
import mobi.parchment.widget.adapterview.SnapAlignment
import mobi.parchment.widget.adapterview.WorkloadHintSink
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView
import mobi.parchment.widget.adapterview.gridpatternview.PatternLayoutManager
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout
import mobi.parchment.widget.adapterview.gridview.GridView
import mobi.parchment.widget.adapterview.listview.ListView
import mobi.parchment.widget.adapterview.masonrygridview.MasonryItemAspectRatios

class R8SmokeActivity : ComponentActivity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val adapter = SmokeAdapter()
        val spi = R8EngineSpiProbe.verify()
        val adpfAvailable = AdpfWorkloadHintSink.isAvailable()
        AdpfWorkloadHintSink.create().use { sink ->
            sink.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.PROGRAMMATIC_JUMP)
        }
        val pooled = PooledRowLayout(this)
        val recyclerParallax = RecyclerParallaxView(this)
        val standalone = ListView<SmokeAdapter>(this)
        standalone.adapter = adapter
        val librarySummary = verifyLibraryStageApis(standalone, adapter)
        val xmlAndParcelSummary = verifyXmlInflationParcelAndBridges(adapter)
        val mode = intent.getIntExtra("mode", 0)
        val host = ComposeView(this)
        host.setContent { SmokeHosts(mode, adapter) }
        setContentView(host)
        scope.launch {
            val state = standalone.viewportStates().first()
            val outcome = standalone.awaitSmoothScrollToPosition(0)
            Log.i(
                TAG,
                "R8_SMOKE_OK R8_COMPOSE_NATIVE_OK spi=$spi adpf=$adpfAvailable " +
                    "pooled=${pooled.childCount} parallax=${recyclerParallax.childCount} " +
                    "viewport=${state.itemCount} outcome=$outcome stage=$librarySummary " +
                    "xml=$xmlAndParcelSummary",
            )
        }
    }

    private fun verifyXmlInflationParcelAndBridges(adapter: SmokeAdapter): Int {
        var score = 0
        val inflated = LayoutInflater.from(this).inflate(R.layout.r8_smoke_views, null, false)
        val xmlList = inflated.findViewById<ListView<SmokeAdapter>>(R.id.r8_list_view)
        val xmlPattern = inflated.findViewById<GridPatternView<SmokeAdapter>>(R.id.r8_grid_pattern_view)
        val xmlCarousel = inflated.findViewById<MaskedCarouselView<SmokeAdapter>>(R.id.r8_masked_carousel_view)
        val xmlIndicator = inflated.findViewById<CarouselIndicatorView>(R.id.r8_carousel_indicator_view)
        val xmlScrubber = inflated.findViewById<SectionScrubber>(R.id.r8_section_scrubber)

        xmlList.adapter = adapter
        xmlPattern.addGridPatternGroupDefinition(
            listOf(GridPatternItemDefinition(0, 0, 1, 1)),
        )
        xmlPattern.adapter = adapter
        xmlCarousel.adapter = adapter
        xmlIndicator.attachTo(xmlCarousel)
        xmlIndicator.setPageState(adapter.count, 0, 0f)
        score += xmlIndicator.pageCount
        xmlIndicator.detach()

        // Exercise Parcelable CREATOR save/restore round-trips across ListView, SectionScrubber,
        // and PatternLayoutManager.
        xmlList.isMultiSelectEnabled = true
        xmlList.setItemChecked(0, true)
        val savedHierarchy = SparseArray<Parcelable>()
        inflated.saveHierarchyState(savedHierarchy)
        val restoredHierarchy = SparseArray<Parcelable>(savedHierarchy.size())
        for (i in 0 until savedHierarchy.size()) {
            val id = savedHierarchy.keyAt(i)
            val savedState = savedHierarchy.valueAt(i)
            restoredHierarchy.put(id, roundTripParcelable(savedState))
        }
        inflated.restoreHierarchyState(restoredHierarchy)
        if (xmlList.isItemChecked(0)) {
            score += 1
        }
        if (xmlScrubber.id == R.id.r8_section_scrubber) {
            score += 1
        }

        val patternLm =
            PatternLayoutManager(
                RecyclerView.VERTICAL,
                4,
                1f,
                listOf(GridPatternGroupDefinition(true, listOf(GridPatternItemDefinition(0, 0, 1, 1)))),
            )
        val recycler = RecyclerView(this)
        recycler.layoutManager = patternLm
        patternLm.scrollToPositionWithOffset(2, 0)
        val restoredLmState = roundTripParcelable(checkNotNull(patternLm.onSaveInstanceState()))
        patternLm.onRestoreInstanceState(restoredLmState)
        if (recycler.layoutManager === patternLm) {
            score += 1
        }

        val composeRow = ParchmentComposeRow(this)
        composeRow.bindContent(1L) { Box(modifier = Modifier) }
        composeRow.onRowUnbound()
        composeRow.onRowReleased()
        if (!composeRow.hasComposition) {
            score += 1
        }
        return score
    }

    @Suppress("DEPRECATION")
    private fun roundTripParcelable(state: Parcelable): Parcelable {
        val parcel = Parcel.obtain()
        try {
            parcel.writeParcelable(state, 0)
            parcel.setDataPosition(0)
            return checkNotNull(parcel.readParcelable(javaClass.classLoader)) {
                "Parcelable round-trip returned null for ${state.javaClass.name}"
            }
        } finally {
            parcel.recycle()
        }
    }

    private fun verifyLibraryStageApis(
        standalone: ListView<SmokeAdapter>,
        adapter: SmokeAdapter,
    ): Int {
        var score = 0

        val magnetic = MagneticSnapPolicy(48, 900f)
        standalone.magneticSnapPolicy = magnetic
        score += magnetic.evaluateTarget(100, 120, 400f)

        val pose = ItemMotionPose(0, 36f, 0.25f, 0.9f, 360f, 120f, true, false)
        val out = MotionTransform3D()
        val spatialPolicies =
            listOf(
                CardTransformPresets.coverFlow3D(),
                CardTransformPresets.cylindricalWheel(),
                CardTransformPresets.cardCube(),
                CardTransformPresets.bookFlip(),
                CardTransformPresets.accordionFold(),
                CardTransformPresets.helixDepthWheel(),
                CardTransformPresets.cardDeckStack(),
            )
        for (policy in spatialPolicies) {
            policy.evaluate(pose, out)
            if (out.isVisible) {
                score += 1
            }
        }
        standalone.itemMotionPolicy = spatialPolicies.first()

        val deckController = CardDeckTouchController(8)
        deckController.setAllowedDirections(true, true, false, false)
        deckController.attach(standalone)
        if (deckController.isAttached) {
            score += 1
        }
        deckController.detach()

        val cropParallax = ImageCropParallax(0.8f, 24f)
        score += cropParallax.computeTranslationPx(pose).toInt()

        val backdrop =
            DepthBackdropRenderer(
                listOf(DepthBackdropLayer(0.25f, 120f, 0xFF102030.toInt(), 0xFF203040.toInt())),
            )
        score += backdrop.computeLayerPhasePx(0, 48L, false).toInt()

        val carousel = MaskedCarouselView<SmokeAdapter>(this)
        carousel.preset = Preset.CENTERED_HERO
        carousel.preset = Preset.UNCONTAINED
        carousel.preset = Preset.FULL_SCREEN
        carousel.preset = Preset.CENTERED_HERO
        carousel.adapter = adapter

        val autoPlay = CarouselAutoPlayController()
        autoPlay.loopMode = CarouselAutoPlayController.LoopMode.PING_PONG
        autoPlay.intervalMillis = 3_000L
        autoPlay.attach(carousel)
        if (autoPlay.isAttached) {
            score += 1
        }
        autoPlay.detach()

        val indicator = CarouselIndicatorView(this)
        indicator.style = CarouselIndicatorView.Style.SCROLLING_DOTS
        indicator.setPageState(adapter.count, 1, 0.25f)
        indicator.attachTo(carousel)
        score += indicator.pageCount
        indicator.detach()

        val grid = GridView<SmokeAdapter>(this)
        grid.setFixedLaneCount(2)
        grid.adapter = adapter
        GridPinchZoomController.attach(grid, intArrayOf(1, 2, 4), null).use { pinch ->
            val changed = pinch.setColumnCount(4)
            if (changed || pinch.currentColumnCount > 0) {
                score += pinch.currentColumnCount
            }
        }

        standalone.prependAnchorPolicy = PrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR
        if (standalone.prependAnchorPolicy == PrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR) {
            score += 1
        }

        val playback: ActivePlaybackFocusController =
            standalone.observePlaybackFocus(PlaybackFocusConfig.defaults()) { activePos, _, _, _, _ ->
                if (activePos >= 0) {
                    score += 1
                }
            }
        playback.use { controller ->
            controller.evaluateNow()
            score += if (controller.isScrollingTooFast) 1 else 0
        }

        val hapticConfig = HapticDetentConfig.defaults()
        standalone.hapticDetentConfig = hapticConfig
        val haptics = HapticDetentController(hapticConfig)
        if (haptics.trigger(standalone, HapticDetentType.SNAP_TICK, 100f)) {
            score += 1
        }

        standalone.isMultiSelectEnabled = true
        DragRangeSelectController.attach(standalone, checkNotNull(standalone.checkedItems), null).use { lasso ->
            if (!lasso.isActive) {
                score += 1
            }
        }

        val sections =
            SectionAdapter(
                2,
                SectionAdapter.StableIdMode.ISOLATED,
                SectionAdapter.ViewTypeMode.ISOLATED,
            )
        sections.insertSection(0, adapter, 1)
        sections.setSectionCollapseMode(1, SectionAdapter.CollapseMode.KEEP_FIRST_ROW_HEADER)
        sections.setSectionExpanded(1, false)
        val savedExpanded = sections.saveExpandedState()
        sections.restoreExpandedState(savedExpanded)
        score += sections.count

        CollapsingChromeTracker.attach(standalone, 160f, 24f, 16f, null).use { chrome ->
            if (chrome.isChromeVisible) {
                score += 1
            }
        }

        val hinge = FoldHingeBounds(Rect(176, 0, 184, 320), true, true)
        standalone.foldHingeBounds = hinge
        standalone.setSnapAlignment(SnapAlignment.CENTER)
        val hingeAlignment = SnapAlignment.forHinge(hinge, 360, 320)
        if (hingeAlignment.viewportFraction > 0.0) {
            score += 1
        }
        return score
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private companion object {
        const val TAG = "ParchmentR8Smoke"
    }
}

@Composable
private fun SmokeHosts(
    mode: Int,
    adapter: SmokeAdapter,
) {
    val state = rememberShelfStateStore()
    when (mode) {
        0 -> ParchmentList(1L, adapter, state, Modifier)
        1 -> ParchmentShelf(2L, adapter, state, Modifier)
        2 -> ParchmentGrid(3L, adapter, 2, state, Modifier)
        3 -> {
            val layout = SectionLayout.mosaic(GridPatternGroupDefinition(true, listOf(GridPatternItemDefinition(0, 0, 1, 1))))
            ParchmentPatternGrid(4L, adapter, layout, state, Modifier)
        }
        4 -> ParchmentMasonryGrid(5L, adapter, 2, state, Modifier)
        5 -> ParchmentJustifiedGrid(6L, adapter, 120, state, Modifier)
        6 -> ParchmentCarousel(7L, adapter, CarouselStyle(Preset.MULTI_BROWSE, 180), state, Modifier)
        7 -> ParchmentParallax(8L, ParallaxLayers(adapter, adapter), state, Modifier)
        8 -> ComposeNativeFeedSmokeHost(adapter.count)
        else -> ComposeNativeCarouselAndDeckSmokeHost(adapter.count)
    }
}

@Composable
private fun ComposeNativeFeedSmokeHost(count: Int) {
    val listState = rememberParchmentState()
    val gridState = rememberParchmentState()
    val zoomState = rememberParchmentPinchZoomState(columnTiers = ParchmentPinchColumnTiers(1, 2, 4), initialColumns = 2)
    val accordionState: ParchmentAccordionState =
        rememberParchmentAccordionState(initialExpandedKeys = ParchmentKeySet(100L))
    val chromeState: ParchmentChromeScrollState = rememberParchmentChromeScrollState(state = listState)
    val playbackState = rememberParchmentPlaybackFocusState(state = listState)
    val viewability = rememberParchmentViewabilityTracker(state = listState) { _ -> }
    val hinge = ParchmentHingeBounds(176, 0, 184, 320, isVerticalHinge = true, isSeparating = true)

    CompositionLocalProvider(LocalParchmentHingeBounds provides hinge) {
        Column {
            Box(modifier = Modifier.parchmentCollapsingHeader(chromeState))
            LazyParchmentList(
                modifier = Modifier.parchmentHapticDetents(listState, ParchmentHapticDetentConfig.Default),
                state = listState,
                prependAnchorPolicy = ParchmentPrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR,
                onPrepend = { _ -> },
            ) {
                expandableSection(
                    sectionKey = 100L,
                    accordionState = accordionState,
                    stickyHeader = true,
                    header = { _, headerModifier -> Box(modifier = headerModifier) },
                ) {
                    items(count = count, key = { index -> index.toLong() }) { index ->
                        val active = playbackState.isActive(index.toLong())
                        val seen = index.toLong() in viewability.visibleKeys
                        Box(
                            modifier =
                                Modifier.parchmentSpatialMotion(
                                    state = listState,
                                    itemIndex = index,
                                    policy = ParchmentMotionPresets.coverFlow3D(),
                                ),
                        ) {
                            if (active || seen) {
                                Box(modifier = Modifier)
                            }
                        }
                    }
                }
            }
            LazyParchmentGrid(
                columns = ParchmentGridCells.Fixed(zoomState.columnCount),
                modifier = Modifier.parchmentPinchToZoom(state = gridState, zoomState = zoomState),
                state = gridState,
            ) {
                items(count = count, key = { index -> index.toLong() }) {
                    Box(modifier = Modifier)
                }
            }
        }
    }
}

@Composable
private fun ComposeNativeCarouselAndDeckSmokeHost(count: Int) {
    val carouselState = rememberParchmentState()
    val autoPlay =
        rememberParchmentAutoPlayController(
            state = carouselState,
            intervalMillis = 3_000L,
            loopMode = ParchmentAutoPlayLoopMode.PING_PONG,
        )
    val deckState = rememberParchmentCardDeckState()
    Column {
        LazyParchmentCarousel(
            preset = ParchmentCarouselPreset.CENTERED_HERO,
            preferredCardWidth = 180.dp,
            state = carouselState,
        ) {
            items(count = count, key = { index -> index.toLong() }) {
                Box(modifier = Modifier)
            }
        }
        ParchmentPageIndicator(
            state = carouselState,
            style = ParchmentIndicatorStyle.SEGMENTED_BAR,
            autoPlayProgress = { autoPlay.progress },
        )
        LazyParchmentCardDeck(state = deckState) {
            items(count = count, key = { index -> index.toLong() }) {
                Box(modifier = Modifier)
            }
        }
    }
}

private class SmokeAdapter :
    BaseAdapter(),
    MasonryItemAspectRatios {
    override fun getCount(): Int = 8

    override fun hasStableIds(): Boolean = true

    override fun getItem(position: Int): Long = position.toLong()

    override fun getItemId(position: Int): Long = position.toLong()

    override fun getItemAspectRatio(position: Int): Float = if (position % 2 == 0) 1.0f else 1.4f

    override fun getView(
        position: Int,
        convertView: View?,
        parent: ViewGroup,
    ): View {
        val row = (convertView as? PooledRowLayout) ?: PooledRowLayout(parent.context)
        val label =
            (row.getChildAt(0) as? TextView) ?: TextView(parent.context).also {
                row.addView(it, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 96))
            }
        label.text = "Item $position"
        return row
    }
}
