// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.domain

import kotlin.math.ceil

private const val FRAMING_HALF: Float = 0.5f
private const val FRAMING_STANDARD_PRIMARY_DOWN: Float = 0.4f
private const val FRAMING_STANDARD_ZOOM: Float = 1.65f
private const val FRAMING_STANDARD_UPPER_DOWN: Float = 0.17f
private const val FRAMING_STANDARD_LOWER_DOWN: Float = 0.75f
private const val FRAMING_CLOSEUP_ZOOM: Float = 2.75f

private const val CLOSEUP_LIGHT_A_X: Float = 0.10f
private const val CLOSEUP_LIGHT_A_Y: Float = 0.26f
private const val CLOSEUP_LIGHT_B_X: Float = 0.87f
private const val CLOSEUP_LIGHT_B_Y: Float = 0.63f
private const val CLOSEUP_ARCH_A_X: Float = 0.04f
private const val CLOSEUP_ARCH_A_Y: Float = 0.43f
private const val CLOSEUP_ARCH_B_X: Float = 0.77f
private const val CLOSEUP_ARCH_B_Y: Float = 0.93f
private const val CLOSEUP_SPRUCE_A_X: Float = 0.10f
private const val CLOSEUP_SPRUCE_A_Y: Float = 0.44f
private const val CLOSEUP_SPRUCE_B_X: Float = 0.65f
private const val CLOSEUP_SPRUCE_B_Y: Float = 0.95f
private const val CLOSEUP_WHARF_A_X: Float = 0.10f
private const val CLOSEUP_WHARF_A_Y: Float = 0.56f
private const val CLOSEUP_WHARF_B_X: Float = 0.78f
private const val CLOSEUP_WHARF_B_Y: Float = 0.74f
private const val CLOSEUP_STACKS_A_X: Float = 0f
private const val CLOSEUP_STACKS_A_Y: Float = 0.66f
private const val CLOSEUP_STACKS_B_X: Float = 0.84f
private const val CLOSEUP_STACKS_B_Y: Float = 0.50f

private const val ULTRA_HD_DENSITY_THRESHOLD: Float = 3f
private const val ULTRA_HD_MAX_DECODE_DIM_PX: Int = 1080

internal data class CoastalPlateMeta(
    val resId: Int,
    val widthPx: Int,
    val heightPx: Int,
    val title: String,
    val caption: String,
) {
    val aspectRatio: Float
        get() = widthPx.toFloat() / heightPx.toFloat()
}

internal enum class CoastFraming(
    val zoom: Float,
    val across: Float,
    val down: Float,
) {
    Center(1f, FRAMING_HALF, FRAMING_HALF),
    Top(1f, FRAMING_HALF, 0f),
    StandardPrimary(1f, FRAMING_HALF, FRAMING_STANDARD_PRIMARY_DOWN),
    StandardUpper(FRAMING_STANDARD_ZOOM, FRAMING_HALF, FRAMING_STANDARD_UPPER_DOWN),
    StandardLower(FRAMING_STANDARD_ZOOM, FRAMING_HALF, FRAMING_STANDARD_LOWER_DOWN),
    LightA(FRAMING_CLOSEUP_ZOOM, CLOSEUP_LIGHT_A_X, CLOSEUP_LIGHT_A_Y),
    LightB(FRAMING_CLOSEUP_ZOOM, CLOSEUP_LIGHT_B_X, CLOSEUP_LIGHT_B_Y),
    ArchA(FRAMING_CLOSEUP_ZOOM, CLOSEUP_ARCH_A_X, CLOSEUP_ARCH_A_Y),
    ArchB(FRAMING_CLOSEUP_ZOOM, CLOSEUP_ARCH_B_X, CLOSEUP_ARCH_B_Y),
    SpruceA(FRAMING_CLOSEUP_ZOOM, CLOSEUP_SPRUCE_A_X, CLOSEUP_SPRUCE_A_Y),
    SpruceB(FRAMING_CLOSEUP_ZOOM, CLOSEUP_SPRUCE_B_X, CLOSEUP_SPRUCE_B_Y),
    WharfA(FRAMING_CLOSEUP_ZOOM, CLOSEUP_WHARF_A_X, CLOSEUP_WHARF_A_Y),
    WharfB(FRAMING_CLOSEUP_ZOOM, CLOSEUP_WHARF_B_X, CLOSEUP_WHARF_B_Y),
    StacksA(FRAMING_CLOSEUP_ZOOM, CLOSEUP_STACKS_A_X, CLOSEUP_STACKS_A_Y),
    StacksB(FRAMING_CLOSEUP_ZOOM, CLOSEUP_STACKS_B_X, CLOSEUP_STACKS_B_Y),
    ;

    companion object {
        val Standard: List<CoastFraming> = listOf(StandardPrimary, StandardUpper, StandardLower)
        val Closeups: List<List<CoastFraming>> =
            listOf(
                listOf(LightA, LightB),
                listOf(ArchA, ArchB),
                listOf(SpruceA, SpruceB),
                listOf(WharfA, WharfB),
                listOf(StacksA, StacksB),
            )

        fun standardAt(cropIndex: Int): CoastFraming = Standard[cropIndex.mod(Standard.size)]

        fun sceneMember(
            sceneIndex: Int,
            memberIndex: Int,
        ): CoastFraming =
            if (memberIndex < Standard.size) {
                Standard[memberIndex.coerceAtLeast(0)]
            } else {
                val scene = Closeups[sceneIndex.mod(Closeups.size)]
                scene[(memberIndex - Standard.size).mod(scene.size)]
            }
    }
}

internal data class CoastalDecodeKey(
    val resId: Int,
    val sampleSize: Int,
)

internal data class CoastalCropGeometry(
    val scale: Float,
    val offsetX: Float,
    val offsetY: Float,
    val srcLeft: Float,
    val srcTop: Float,
    val srcWidth: Float,
    val srcHeight: Float,
)

internal fun computeInSampleSize(
    srcWidth: Int,
    srcHeight: Int,
    framing: CoastFraming,
    targetWidthPx: Int,
    targetHeightPx: Int,
): Int {
    val hasSource = srcWidth > 0 && srcHeight > 0
    val hasTarget = targetWidthPx > 0 && targetHeightPx > 0
    if (!hasSource || !hasTarget) {
        return 1
    }
    val zoom = framing.zoom.coerceAtLeast(1f)
    val reqWidth = ceil((targetWidthPx * zoom).toDouble()).toInt().coerceAtLeast(1)
    val reqHeight = ceil((targetHeightPx * zoom).toDouble()).toInt().coerceAtLeast(1)
    val fit = minOf(srcWidth / reqWidth, srcHeight / reqHeight)
    return maxOf(1, Integer.highestOneBit(fit))
}

internal fun computeCoastalCropRect(
    srcWidth: Float,
    srcHeight: Float,
    dstWidth: Float,
    dstHeight: Float,
    framing: CoastFraming,
): CoastalCropGeometry {
    val hasSource = srcWidth > 0f && srcHeight > 0f
    val hasTarget = dstWidth > 0f && dstHeight > 0f
    if (!hasSource || !hasTarget) {
        return CoastalCropGeometry(0f, 0f, 0f, 0f, 0f, 0f, 0f)
    }
    val cover = maxOf(dstWidth / srcWidth, dstHeight / srcHeight)
    val scale = cover * framing.zoom.coerceAtLeast(1f)
    val offsetX = (dstWidth - srcWidth * scale) * framing.across.coerceIn(0f, 1f)
    val offsetY = (dstHeight - srcHeight * scale) * framing.down.coerceIn(0f, 1f)
    val srcLeft = (-offsetX / scale).coerceIn(0f, srcWidth)
    val srcTop = (-offsetY / scale).coerceIn(0f, srcHeight)
    val cropW = (dstWidth / scale).coerceIn(0f, srcWidth - srcLeft)
    val cropH = (dstHeight / scale).coerceIn(0f, srcHeight - srcTop)
    return CoastalCropGeometry(
        scale = scale,
        offsetX = offsetX,
        offsetY = offsetY,
        srcLeft = srcLeft,
        srcTop = srcTop,
        srcWidth = cropW,
        srcHeight = cropH,
    )
}

internal fun capDecodeExtentForDensity(
    extentPx: Int,
    density: Float,
): Int = if (density >= ULTRA_HD_DENSITY_THRESHOLD) minOf(extentPx, ULTRA_HD_MAX_DECODE_DIM_PX) else extentPx

internal fun normalizeSampleSize(sample: Int): Int = if (sample <= 1) 1 else Integer.highestOneBit(sample)

internal fun CoastalPlateMeta.sampleFor(
    framing: CoastFraming,
    targetWidthPx: Int,
    targetHeightPx: Int,
    density: Float,
): Int {
    val cappedW = capDecodeExtentForDensity(targetWidthPx, density)
    val cappedH = capDecodeExtentForDensity(targetHeightPx, density)
    return computeInSampleSize(widthPx, heightPx, framing, cappedW, cappedH)
}
