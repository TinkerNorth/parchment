// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.kit

import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.flow.collectLatest
import mobi.parchment.showcase.data.CoastalArtworkCache
import mobi.parchment.showcase.data.CoastalPlates
import mobi.parchment.showcase.domain.CoastFraming
import mobi.parchment.showcase.domain.computeCoastalCropRect
import mobi.parchment.showcase.domain.sampleFor
import mobi.parchment.showcase.ui.theme.LocalCoastalTokens

private const val INITIAL_PEEK_SAMPLE = 16

internal val LocalCoastalArtworkCache: ProvidableCompositionLocal<CoastalArtworkCache?> =
    staticCompositionLocalOf { null }

@Composable
internal fun CoastalArtworkCanvas(
    resId: Int,
    framing: CoastFraming,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
) {
    val meta = CoastalPlates.metaFor(resId)
    val density = LocalDensity.current.density
    var measured by remember { mutableStateOf(IntSize.Zero) }
    val targetSample by remember(meta, framing, density) {
        derivedStateOf {
            val size = measured
            if (size.width > 0 && size.height > 0) {
                meta.sampleFor(framing, size.width, size.height, density)
            } else {
                0
            }
        }
    }
    val plate = rememberCoastalPlate(resId, targetSample)
    val placeholder = LocalCoastalTokens.current.colors.semantic.placeholderBrush
    val semanticsModifier =
        if (contentDescription != null) {
            Modifier.semantics {
                this.contentDescription = contentDescription
                role = Role.Image
            }
        } else {
            Modifier
        }
    Spacer(
        modifier =
            modifier
                .then(semanticsModifier)
                .onSizeChanged { measured = it }
                .coastalArtworkDraw(plate, framing, placeholder),
    )
}

@Composable
internal fun rememberCoastalPlate(
    resId: Int,
    targetSample: Int,
): State<ImageBitmap?> {
    val cache = if (LocalInspectionMode.current) null else LocalCoastalArtworkCache.current
    val peekSample = if (targetSample > 0) targetSample else INITIAL_PEEK_SAMPLE
    val plate =
        remember(cache, resId, targetSample) {
            mutableStateOf(cache?.peek(resId, peekSample)?.asImageBitmap())
        }
    LaunchedEffect(cache, resId, targetSample) {
        cache?.cacheEpoch?.collectLatest { epoch ->
            plate.value = cache.peek(resId, peekSample)?.asImageBitmap()
            if (targetSample > 0 && plate.value == null) {
                val decoded = cache.load(resId, targetSample)
                if (epoch == cache.cacheEpoch.value) plate.value = decoded?.asImageBitmap()
            }
        }
    }
    return plate
}

private fun Modifier.coastalArtworkDraw(
    plate: State<ImageBitmap?>,
    framing: CoastFraming,
    placeholderBrush: Brush,
): Modifier =
    drawWithCache {
        // Cache only the matrix. A paused composition can outlive the window's cached pixels.
        val geometry =
            plate.value?.let { image ->
                computeCoastalCropRect(
                    srcWidth = image.width.toFloat(),
                    srcHeight = image.height.toFloat(),
                    dstWidth = size.width,
                    dstHeight = size.height,
                    framing = framing,
                )
            }
        onDrawBehind {
            val activePlate = plate.value
            if (activePlate != null && geometry != null && geometry.scale > 0f) {
                clipRect {
                    translate(left = geometry.offsetX, top = geometry.offsetY) {
                        scale(scaleX = geometry.scale, scaleY = geometry.scale, pivot = Offset.Zero) {
                            drawImage(image = activePlate, filterQuality = FilterQuality.Low)
                        }
                    }
                }
            } else {
                drawRect(brush = placeholderBrush)
            }
        }
    }
