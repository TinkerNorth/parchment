// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.runtime.Immutable

private const val HASH_MULTIPLIER = 31
private const val DEFAULT_CAMERA_DISTANCE = 8f
private const val MIN_CAMERA_DISTANCE = 1f

@Immutable
private class ScaleAndOpacity(
    val scaleX: Float,
    val scaleY: Float,
    val alpha: Float,
    val zIndex: Float,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ScaleAndOpacity) return false
        return scaleX == other.scaleX &&
            scaleY == other.scaleY &&
            alpha == other.alpha &&
            zIndex == other.zIndex
    }

    override fun hashCode(): Int {
        var result = scaleX.hashCode()
        result = HASH_MULTIPLIER * result + scaleY.hashCode()
        result = HASH_MULTIPLIER * result + alpha.hashCode()
        result = HASH_MULTIPLIER * result + zIndex.hashCode()
        return result
    }
}

@Immutable
private class SpatialPoseTransform(
    val translationX: Float,
    val translationY: Float,
    val rotationX: Float,
    val rotationY: Float,
    val rotationZ: Float,
    val cameraDistance: Float,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SpatialPoseTransform) return false
        return translationX == other.translationX &&
            translationY == other.translationY &&
            rotationX == other.rotationX &&
            rotationY == other.rotationY &&
            rotationZ == other.rotationZ &&
            cameraDistance == other.cameraDistance
    }

    override fun hashCode(): Int {
        var result = translationX.hashCode()
        result = HASH_MULTIPLIER * result + translationY.hashCode()
        result = HASH_MULTIPLIER * result + rotationX.hashCode()
        result = HASH_MULTIPLIER * result + rotationY.hashCode()
        result = HASH_MULTIPLIER * result + rotationZ.hashCode()
        result = HASH_MULTIPLIER * result + cameraDistance.hashCode()
        return result
    }
}

/**
 * Immutable bounded 2D/3D graphics-layer transform emitted by a [ParchmentCardTransformPolicy].
 */
@Immutable
public class ParchmentTransformResult private constructor(
    private val scaleAndOpacity: ScaleAndOpacity,
    private val spatial: SpatialPoseTransform,
) {
    /** Horizontal scale factor (`>= 0f`). */
    public val scaleX: Float
        get() = scaleAndOpacity.scaleX

    /** Vertical scale factor (`>= 0f`). */
    public val scaleY: Float
        get() = scaleAndOpacity.scaleY

    /** Clamped opacity in `[0f, 1f]`. */
    public val alpha: Float
        get() = scaleAndOpacity.alpha

    /** Drawing z-order index relative to sibling items. */
    public val zIndex: Float
        get() = scaleAndOpacity.zIndex

    /** Horizontal layer translation in pixels. */
    public val translationX: Float
        get() = spatial.translationX

    /** Vertical layer translation in pixels. */
    public val translationY: Float
        get() = spatial.translationY

    /** Rotation around the X axis in degrees. */
    public val rotationX: Float
        get() = spatial.rotationX

    /** Rotation around the Y axis in degrees. */
    public val rotationY: Float
        get() = spatial.rotationY

    /** Rotation around the Z axis in degrees. */
    public val rotationZ: Float
        get() = spatial.rotationZ

    /** Perspective camera distance multiplier (`>= 1f`). */
    public val cameraDistance: Float
        get() = spatial.cameraDistance

    /** Returns a copy with nonnegative [scaleX] and [scaleY]. */
    public fun withScale(
        scaleX: Float,
        scaleY: Float = scaleX,
    ): ParchmentTransformResult =
        ParchmentTransformResult(
            ScaleAndOpacity(scaleX.coerceAtLeast(0f), scaleY.coerceAtLeast(0f), alpha, zIndex),
            spatial,
        )

    /** Returns a copy with [alpha] clamped to `[0f, 1f]`. */
    public fun withAlpha(alpha: Float): ParchmentTransformResult =
        ParchmentTransformResult(
            ScaleAndOpacity(scaleX, scaleY, alpha.coerceIn(0f, 1f), zIndex),
            spatial,
        )

    /** Returns a copy with updated drawing [zIndex]. */
    public fun withZIndex(zIndex: Float): ParchmentTransformResult =
        ParchmentTransformResult(
            ScaleAndOpacity(scaleX, scaleY, alpha, zIndex),
            spatial,
        )

    /** Returns a copy with updated [translationX] and [translationY] in pixels. */
    public fun withTranslation(
        translationX: Float = this.translationX,
        translationY: Float = this.translationY,
    ): ParchmentTransformResult =
        ParchmentTransformResult(
            scaleAndOpacity,
            SpatialPoseTransform(translationX, translationY, rotationX, rotationY, rotationZ, cameraDistance),
        )

    /** Returns a copy with updated [rotationX], [rotationY], and [rotationZ] in degrees. */
    public fun withRotation(
        rotationX: Float = this.rotationX,
        rotationY: Float = this.rotationY,
        rotationZ: Float = this.rotationZ,
    ): ParchmentTransformResult =
        ParchmentTransformResult(
            scaleAndOpacity,
            SpatialPoseTransform(translationX, translationY, rotationX, rotationY, rotationZ, cameraDistance),
        )

    /** Returns a copy with updated [cameraDistance] clamped to at least `1f`. */
    public fun withCameraDistance(cameraDistance: Float): ParchmentTransformResult =
        ParchmentTransformResult(
            scaleAndOpacity,
            SpatialPoseTransform(
                translationX,
                translationY,
                rotationX,
                rotationY,
                rotationZ,
                cameraDistance.coerceAtLeast(MIN_CAMERA_DISTANCE),
            ),
        )

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParchmentTransformResult) return false
        return scaleAndOpacity == other.scaleAndOpacity && spatial == other.spatial
    }

    override fun hashCode(): Int = HASH_MULTIPLIER * scaleAndOpacity.hashCode() + spatial.hashCode()

    override fun toString(): String =
        "ParchmentTransformResult(scale=($scaleX,$scaleY), alpha=$alpha, " +
            "translation=($translationX,$translationY), rotation=($rotationX,$rotationY,$rotationZ), " +
            "cameraDistance=$cameraDistance, zIndex=$zIndex)"

    public companion object {
        /** Neutral identity transform applying no scale, translation, rotation, or alpha attenuation. */
        public val Identity: ParchmentTransformResult =
            ParchmentTransformResult(
                ScaleAndOpacity(1f, 1f, 1f, 0f),
                SpatialPoseTransform(0f, 0f, 0f, 0f, 0f, DEFAULT_CAMERA_DISTANCE),
            )
    }
}

/**
 * Policy mapping a per-item [ParchmentMotionPose] into a bounded [ParchmentTransformResult].
 */
@Immutable
public fun interface ParchmentCardTransformPolicy {
    public fun evaluate(pose: ParchmentMotionPose): ParchmentTransformResult
}
