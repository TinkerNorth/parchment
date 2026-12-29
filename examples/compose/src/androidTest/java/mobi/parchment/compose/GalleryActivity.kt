// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.AdapterView
import android.widget.CheckBox
import android.widget.CompoundButton
import android.widget.RadioGroup
import android.widget.Spinner
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.test.R
import mobi.parchment.widget.adapterview.AdaptiveMasonry
import mobi.parchment.widget.adapterview.LazyJustifiedGrid
import mobi.parchment.widget.adapterview.MaskedCarouselView.Preset
import mobi.parchment.widget.adapterview.NativeCarousel
import mobi.parchment.widget.adapterview.PairedScenes
import mobi.parchment.widget.adapterview.PairedStage
import mobi.parchment.widget.adapterview.SceneCell
import mobi.parchment.widget.adapterview.SceneStrip
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition
import mobi.parchment.widget.adapterview.gridpatternview.MosaicPattern
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout
import mobi.parchment.widget.adapterview.gridpatternview.VerticalMosaic
import mobi.parchment.widget.adapterview.gridpatternview.centerFittedPattern

private const val GALLERY_LINK = "parchment://gallery/"
private const val SCENE = "scene"
private const val REDUCED_MOTION = "reduced_motion"
private const val STATE_LAYOUT = "gallery_layout"
private const val STATE_COMPOSE = "gallery_compose"
private const val STATE_SAMPLE = "gallery_sample"
private const val STATE_REDUCED_MOTION = "gallery_reduced_motion"

private val SCENES =
    mapOf(
        "pattern-views" to (GalleryLayout.PATTERN to R.id.gallery_views),
        "pattern-compose" to (GalleryLayout.PATTERN to R.id.gallery_compose),
        "masonry-views" to (GalleryLayout.MASONRY to R.id.gallery_views),
        "masonry-compose" to (GalleryLayout.MASONRY to R.id.gallery_compose),
        "justified-views" to (GalleryLayout.JUSTIFIED to R.id.gallery_views),
        "justified-compose" to (GalleryLayout.JUSTIFIED to R.id.gallery_compose),
        "carousel-views" to (GalleryLayout.CAROUSEL to R.id.gallery_views),
        "carousel-compose" to (GalleryLayout.CAROUSEL to R.id.gallery_compose),
        "parallax-views" to (GalleryLayout.PARALLAX to R.id.gallery_views),
        "parallax-compose" to (GalleryLayout.PARALLAX to R.id.gallery_compose),
    )

private fun Intent.galleryScene(): String? {
    val link = dataString ?: return getStringExtra(SCENE)
    val valid = action == Intent.ACTION_VIEW && !hasExtra(SCENE) && link.startsWith(GALLERY_LINK)
    return if (valid) link.removePrefix(GALLERY_LINK) else null
}

internal enum class GalleryLayout {
    PATTERN,
    LIST,
    SHELF,
    FIXED,
    MASONRY,
    JUSTIFIED,
    CAROUSEL,
    PARALLAX,
}

class GalleryActivity :
    ComponentActivity(),
    AdapterView.OnItemSelectedListener,
    RadioGroup.OnCheckedChangeListener,
    CompoundButton.OnCheckedChangeListener {
    private val selected = mutableStateOf(GalleryLayout.PATTERN)
    private val compose = mutableStateOf(false)
    private val sample = mutableStateOf(false)
    private val reducedMotion = mutableStateOf(false)

    internal val isReducedMotionEnabled: Boolean
        get() = reducedMotion.value

    internal var renderedScenario: Triple<GalleryLayout, Boolean, Boolean>? = null
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.gallery_screen)
        findViewById<Spinner>(R.id.gallery_picker).onItemSelectedListener = this
        findViewById<RadioGroup>(R.id.gallery_renderer).setOnCheckedChangeListener(this)
        findViewById<CheckBox>(R.id.gallery_sample).setOnCheckedChangeListener(this)
        reducedMotion.value =
            savedInstanceState?.getBoolean(STATE_REDUCED_MOTION)
                ?: intent.getBooleanExtra(REDUCED_MOTION, false)
        if (savedInstanceState != null) {
            val savedLayoutOrdinal = savedInstanceState.getInt(STATE_LAYOUT, GalleryLayout.PATTERN.ordinal)
            selected.value = GalleryLayout.entries.getOrElse(savedLayoutOrdinal) { GalleryLayout.PATTERN }
            compose.value = savedInstanceState.getBoolean(STATE_COMPOSE, false)
            sample.value = savedInstanceState.getBoolean(STATE_SAMPLE, false)
            updateHint()
        } else {
            openScene()
        }
        findViewById<ComposeView>(R.id.gallery_content).setContent {
            val currentLayout = selected.value
            val currentCompose = compose.value
            val currentSample = sample.value
            Gallery(currentLayout, currentCompose, currentSample, reducedMotion.value)
            SideEffect {
                renderedScenario = Triple(currentLayout, currentCompose, currentSample)
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_LAYOUT, selected.value.ordinal)
        outState.putBoolean(STATE_COMPOSE, compose.value)
        outState.putBoolean(STATE_SAMPLE, sample.value)
        outState.putBoolean(STATE_REDUCED_MOTION, reducedMotion.value)
    }

    private fun openScene() {
        val (layout, renderer) = SCENES[intent.galleryScene()] ?: return
        selected.value = layout
        findViewById<Spinner>(R.id.gallery_picker).setSelection(layout.ordinal)
        findViewById<RadioGroup>(R.id.gallery_renderer).check(renderer)
        updateHint()
    }

    override fun onCheckedChanged(
        group: RadioGroup,
        checkedId: Int,
    ) {
        compose.value = checkedId == R.id.gallery_compose
    }

    override fun onCheckedChanged(
        button: CompoundButton,
        checked: Boolean,
    ) {
        sample.value = checked
        updateHint()
    }

    override fun onItemSelected(
        parent: AdapterView<*>,
        view: View?,
        position: Int,
        id: Long,
    ) {
        selected.value = GalleryLayout.entries[position]
        updateHint()
    }

    private fun updateHint() {
        val prompt =
            when (selected.value) {
                GalleryLayout.SHELF, GalleryLayout.CAROUSEL -> R.string.gallery_horizontal
                GalleryLayout.PARALLAX -> R.string.gallery_layers
                else -> if (sample.value) R.string.gallery_preview else R.string.gallery_vertical
            }
        findViewById<TextView>(R.id.gallery_hint).setText(prompt)
    }

    override fun onNothingSelected(parent: AdapterView<*>) = Unit
}

@Composable
private fun Gallery(
    layout: GalleryLayout,
    compose: Boolean,
    sample: Boolean,
    reducedMotion: Boolean,
) {
    val count = if (sample) 5 else 48
    val strip = Modifier.fillMaxWidth().height(240.dp)
    key(layout, compose, count, reducedMotion) {
        val cards = remember { GalleryCards(layout, itemCount = count) }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            when (layout) {
                GalleryLayout.PATTERN -> PatternPrints(cards, compose)
                GalleryLayout.LIST -> ListPrints(cards, compose)
                GalleryLayout.SHELF -> ShelfPrints(cards, compose, strip)
                GalleryLayout.FIXED -> GridPrints(cards, compose)
                GalleryLayout.MASONRY -> MasonryPrints(cards, compose)
                GalleryLayout.JUSTIFIED -> JustifiedPrints(cards, compose)
                GalleryLayout.CAROUSEL -> CarouselPrints(cards, compose, strip)
                GalleryLayout.PARALLAX -> LayeredPrints(cards, compose, reducedMotion)
            }
        }
    }
}

private val tiles =
    listOf(
        GridPatternItemDefinition(0, 0, 2, 2),
        GridPatternItemDefinition(0, 2, 1, 1),
        GridPatternItemDefinition(1, 2, 1, 1),
    )

@Composable
internal fun PatternPrints(
    cards: GalleryCards,
    compose: Boolean,
    onReady: ((VerticalMosaic) -> Unit)? = null,
) {
    if (compose) {
        val pattern = remember { LazyMosaic(MosaicPattern(true, tiles), 0, 1f) }
        val frame = remember(cards) { Modifier.centerFittedPattern(pattern, cards.itemCount) }
        val mosaic = remember(cards) { VerticalMosaic(pattern, cards) }
        mosaic.Content(frame)
        if (onReady != null) SideEffect { onReady(mosaic) }
    } else {
        val layout = remember { SectionLayout.mosaic(GridPatternGroupDefinition(true, tiles)) }
        ParchmentPatternGrid(0L, cards, layout, rememberShelfStateStore(), Modifier.fillMaxSize())
    }
}

@Composable
internal fun MasonryPrints(
    cards: GalleryCards,
    compose: Boolean,
    onReady: ((AdaptiveMasonry) -> Unit)? = null,
) {
    val minimum = with(LocalDensity.current) { 160.dp.roundToPx() }
    if (compose) {
        val grid = remember(cards, minimum) { AdaptiveMasonry(minimum, 0, cards, placeFromLeft = true) }
        grid.Content()
        if (onReady != null) SideEffect { onReady(grid) }
    } else {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val columns = (constraints.maxWidth / minimum).coerceAtLeast(1)
            ParchmentMasonryGrid(0L, cards, columns, rememberShelfStateStore(), Modifier.fillMaxSize())
        }
    }
}

@Composable
internal fun JustifiedPrints(
    cards: GalleryCards,
    compose: Boolean,
    onReady: ((LazyJustifiedGrid) -> Unit)? = null,
) {
    val height = with(LocalDensity.current) { 128.dp.roundToPx() }
    if (compose) {
        val grid = remember(cards, height) { LazyJustifiedGrid(cards, height, 0) }
        grid.Content()
        if (onReady != null) SideEffect { onReady(grid) }
    } else {
        ParchmentJustifiedGrid(0L, cards, height, rememberShelfStateStore(), Modifier.fillMaxSize())
    }
}

@Composable
internal fun CarouselPrints(
    cards: GalleryCards,
    compose: Boolean,
    modifier: Modifier,
    onReady: ((NativeCarousel) -> Unit)? = null,
) {
    val style = with(LocalDensity.current) { CarouselStyle(Preset.MULTI_BROWSE, 180.dp.roundToPx(), 12.dp.toPx()) }
    if (compose) {
        val carousel =
            remember(cards, style) {
                NativeCarousel(cards.itemCount, style, 0L, 0) { index ->
                    cards.Item(index, cards.getItemId(index))
                }
            }
        carousel.Content(modifier)
        if (onReady != null) SideEffect { onReady(carousel) }
    } else {
        ParchmentCarousel(0L, cards, style, rememberShelfStateStore(), modifier)
    }
}

@Composable
internal fun LayeredPrints(
    cards: GalleryCards,
    compose: Boolean,
    reducedMotion: Boolean = false,
    onReady: ((PairedStage) -> Unit)? = null,
) {
    val backdrop =
        remember(cards) {
            GalleryCards(GalleryLayout.PARALLAX, backdrop = true, itemCount = cards.itemCount)
        }
    val frame = Modifier.fillMaxWidth().heightIn(max = (cards.sceneHeight * cards.itemCount).dp)
    if (compose) {
        val density = LocalDensity.current
        val stage =
            remember(cards, density) {
                val reader = cards.scenes(density)
                val art = backdrop.scenes(density)
                PairedStage(PairedScenes(reader, art))
            }
        val motion = rememberCoroutineScope().coroutineContext[MotionDurationScale]
        stage.Content(
            modifier = frame,
            reducedMotion = reducedMotion || motion?.scaleFactor == 0f,
            artwork = { backdrop.Item(it.toInt(), it) },
            text = { cards.Item(it.toInt(), it) },
        )
        if (onReady != null) SideEffect { onReady(stage) }
    } else {
        val layers =
            remember(backdrop, cards, reducedMotion) {
                ParallaxLayers(backdrop, cards, motionEnabled = !reducedMotion)
            }
        ParchmentParallax(0L, layers, rememberShelfStateStore(), frame)
    }
}

private fun GalleryCards.scenes(density: Density): SceneStrip {
    val height = with(density) { sceneHeight.dp.roundToPx() }
    val scenes = List(itemCount) { index -> SceneCell(idAt(index), height) }
    return SceneStrip(0, 0, scenes)
}
