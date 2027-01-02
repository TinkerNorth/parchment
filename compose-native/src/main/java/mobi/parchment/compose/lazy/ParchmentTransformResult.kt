// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.util.packFloats
import androidx.compose.ui.util.unpackFloat1
import androidx.compose.ui.util.unpackFloat2
import mobi.parchment.compose.lazy.internal.core.numericHash

private const val HASH_MULTIPLIER = 31
private const val DEFAULT_CAMERA_DISTANCE = 8f
private const val MIN_CAMERA_DISTANCE = 1f
internal const val TRANSFORM_FLAG_CLIP: Int = 1
internal const val TRANSFORM_FLAG_VISIBLE: Int = 2

/**
 * Immutable bounded 2D/3D graphics-layer transform emitted by a [ParchmentCardTransformPolicy].
 */
@Immutable
public class ParchmentTransformResult {
    /** Horizontal scale factor (`>= 0f`). */
    public val scaleX: Float

    /** Vertical scale factor (`>= 0f`). */
    public val scaleY: Float

    /** Clamped opacity in `[0f, 1f]`. */
    public val alpha: Float

    /** Drawing z-order index relative to sibling items. */
    public val zIndex: Float

    /** Horizontal layer translation in pixels. */
    public val translationX: Float

    /** Vertical layer translation in pixels. */
    public val translationY: Float

    /** Rotation around the X axis in degrees. */
    public val rotationX: Float

    /** Rotation around the Y axis in degrees. */
    public val rotationY: Float

    /** Rotation around the Z axis in degrees. */
    public val rotationZ: Float

    /** Perspective camera distance multiplier (`>= 1f`). */
    public val cameraDistance: Float

    /** Pivot origin around which scale and 3D rotation are applied. */
    public val transformOrigin: TransformOrigin

    /** Nonnegative layer shadow elevation in pixels. */
    public val shadowElevation: Float

    /** Whether content is clipped to the transformed layer bounds. */
    public val clip: Boolean

    /** Clamped depth-dimming scrim opacity in `[0f, 1f]`. */
    public val dimAlpha: Float

    /** Clamped focal specular highlight intensity in `[0f, 1f]`. */
    public val specularIntensity: Float

    /** Whether the card content should draw (`false` enables back-face culling). */
    public val visible: Boolean

    private constructor(
        scalePacked: Long,
        alphaZPacked: Long,
        translationPacked: Long,
        rotationXYPacked: Long,
        rotationZCameraPacked: Long,
    ) {
        scaleX = unpackFloat1(scalePacked)
        scaleY = unpackFloat2(scalePacked)
        alpha = unpackFloat1(alphaZPacked)
        zIndex = unpackFloat2(alphaZPacked)
        translationX = unpackFloat1(translationPacked)
        translationY = unpackFloat2(translationPacked)
        rotationX = unpackFloat1(rotationXYPacked)
        rotationY = unpackFloat2(rotationXYPacked)
        rotationZ = unpackFloat1(rotationZCameraPacked)
        cameraDistance = unpackFloat2(rotationZCameraPacked)
        transformOrigin = TransformOrigin.Center
        shadowElevation = 0f
        clip = false
        dimAlpha = 0f
        specularIntensity = 0f
        visible = true
    }

    private constructor(
        base: ParchmentTransformResult,
        scalePacked: Long,
        alphaZPacked: Long,
        translationPacked: Long,
        rotationXYPacked: Long,
        rotationZCameraPacked: Long,
    ) {
        scaleX = unpackFloat1(scalePacked)
        scaleY = unpackFloat2(scalePacked)
        alpha = unpackFloat1(alphaZPacked)
        zIndex = unpackFloat2(alphaZPacked)
        translationX = unpackFloat1(translationPacked)
        translationY = unpackFloat2(translationPacked)
        rotationX = unpackFloat1(rotationXYPacked)
        rotationY = unpackFloat2(rotationXYPacked)
        rotationZ = unpackFloat1(rotationZCameraPacked)
        cameraDistance = unpackFloat2(rotationZCameraPacked)
        transformOrigin = base.transformOrigin
        shadowElevation = base.shadowElevation
        clip = base.clip
        dimAlpha = base.dimAlpha
        specularIntensity = base.specularIntensity
        visible = base.visible
    }

    internal constructor(
        base: ParchmentTransformResult,
        transformOrigin: TransformOrigin,
        shadowElevation: Float,
        dimSpecularPacked: Long,
        flags: Int,
    ) {
        scaleX = base.scaleX
        scaleY = base.scaleY
        alpha = base.alpha
        zIndex = base.zIndex
        translationX = base.translationX
        translationY = base.translationY
        rotationX = base.rotationX
        rotationY = base.rotationY
        rotationZ = base.rotationZ
        cameraDistance = base.cameraDistance
        this.transformOrigin = transformOrigin
        this.shadowElevation = if (shadowElevation.isFinite()) shadowElevation.coerceAtLeast(0f) else 0f
        clip = (flags and TRANSFORM_FLAG_CLIP) != 0
        val rawDim = unpackFloat1(dimSpecularPacked)
        val rawSpec = unpackFloat2(dimSpecularPacked)
        dimAlpha = if (rawDim.isFinite()) rawDim.coerceIn(0f, 1f) else 0f
        specularIntensity = if (rawSpec.isFinite()) rawSpec.coerceIn(0f, 1f) else 0f
        visible = (flags and TRANSFORM_FLAG_VISIBLE) != 0
    }

    internal constructor(scope: ParchmentMotionTransformScope) {
        scaleX = scope.scaleX.coerceAtLeast(0f)
        scaleY = scope.scaleY.coerceAtLeast(0f)
        alpha = scope.alpha.coerceIn(0f, 1f)
        zIndex = scope.zIndex
        translationX = scope.translationX
        translationY = scope.translationY
        rotationX = scope.rotationX
        rotationY = scope.rotationY
        rotationZ = scope.rotationZ
        cameraDistance = scope.cameraDistance.coerceAtLeast(MIN_CAMERA_DISTANCE)
        transformOrigin = scope.transformOrigin
        shadowElevation = if (scope.shadowElevation.isFinite()) scope.shadowElevation.coerceAtLeast(0f) else 0f
        clip = scope.clip
        dimAlpha = if (scope.dimAlpha.isFinite()) scope.dimAlpha.coerceIn(0f, 1f) else 0f
        specularIntensity = if (scope.specularIntensity.isFinite()) scope.specularIntensity.coerceIn(0f, 1f) else 0f
        visible = scope.visible
    }

    /**
     * Returns a copy with nonnegative [scaleX] and [scaleY].
     *
     * @param scaleX horizontal scale factor
     * @param scaleY vertical scale factor, matching the horizontal factor by default
     * @return a copy with nonnegative scale factors
     */
    public fun withScale(
        scaleX: Float,
        scaleY: Float = scaleX,
    ): ParchmentTransformResult =
        ParchmentTransformResult(
            this,
            packFloats(scaleX.coerceAtLeast(0f), scaleY.coerceAtLeast(0f)),
            packFloats(alpha, zIndex),
            packFloats(translationX, translationY),
            packFloats(rotationX, rotationY),
            packFloats(rotationZ, cameraDistance),
        )

    /**
     * Returns a copy with [alpha] clamped to `[0f, 1f]`.
     *
     * @param alpha layer opacity
     * @return a copy with opacity clamped to the unit interval
     */
    public fun withAlpha(alpha: Float): ParchmentTransformResult =
        ParchmentTransformResult(
            this,
            packFloats(scaleX, scaleY),
            packFloats(alpha.coerceIn(0f, 1f), zIndex),
            packFloats(translationX, translationY),
            packFloats(rotationX, rotationY),
            packFloats(rotationZ, cameraDistance),
        )

    /**
     * Returns a copy with updated drawing [zIndex].
     *
     * @param zIndex drawing priority relative to siblings
     * @return a copy with the requested sibling drawing order
     */
    public fun withZIndex(zIndex: Float): ParchmentTransformResult =
        ParchmentTransformResult(
            this,
            packFloats(scaleX, scaleY),
            packFloats(alpha, zIndex),
            packFloats(translationX, translationY),
            packFloats(rotationX, rotationY),
            packFloats(rotationZ, cameraDistance),
        )

    /**
     * Returns a copy with updated [translationX] and [translationY] in pixels.
     *
     * @param translationX horizontal displacement in pixels
     * @param translationY vertical displacement in pixels
     * @return a copy with the new layer displacement
     */
    public fun withTranslation(
        translationX: Float = this.translationX,
        translationY: Float = this.translationY,
    ): ParchmentTransformResult =
        ParchmentTransformResult(
            this,
            packFloats(scaleX, scaleY),
            packFloats(alpha, zIndex),
            packFloats(translationX, translationY),
            packFloats(rotationX, rotationY),
            packFloats(rotationZ, cameraDistance),
        )

    /**
     * Returns a copy with updated [rotationX], [rotationY], and [rotationZ] in degrees.
     *
     * @param rotationX rotation about the horizontal axis in degrees
     * @param rotationY rotation about the vertical axis in degrees
     * @param rotationZ in-plane rotation in degrees
     * @return a copy with the requested rotation around each axis
     */
    public fun withRotation(
        rotationX: Float = this.rotationX,
        rotationY: Float = this.rotationY,
        rotationZ: Float = this.rotationZ,
    ): ParchmentTransformResult =
        ParchmentTransformResult(
            this,
            packFloats(scaleX, scaleY),
            packFloats(alpha, zIndex),
            packFloats(translationX, translationY),
            packFloats(rotationX, rotationY),
            packFloats(rotationZ, cameraDistance),
        )

    /**
     * Returns a copy with updated [cameraDistance] clamped to at least `1f`.
     *
     * @param cameraDistance positive perspective distance multiplier, scaled for density and card size
     * @return a copy with a camera distance of at least one
     */
    public fun withCameraDistance(cameraDistance: Float): ParchmentTransformResult =
        ParchmentTransformResult(
            this,
            packFloats(scaleX, scaleY),
            packFloats(alpha, zIndex),
            packFloats(translationX, translationY),
            packFloats(rotationX, rotationY),
            packFloats(rotationZ, cameraDistance.coerceAtLeast(MIN_CAMERA_DISTANCE)),
        )

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        return other is ParchmentTransformResult &&
            scaleX == other.scaleX &&
            scaleY == other.scaleY &&
            alpha == other.alpha &&
            zIndex == other.zIndex &&
            translationX == other.translationX &&
            translationY == other.translationY &&
            rotationX == other.rotationX &&
            rotationY == other.rotationY &&
            rotationZ == other.rotationZ &&
            cameraDistance == other.cameraDistance &&
            transformSurfaceEquals(this, other)
    }

    override fun hashCode(): Int {
        var result = scaleX.numericHash()
        result = HASH_MULTIPLIER * result + scaleY.numericHash()
        result = HASH_MULTIPLIER * result + alpha.numericHash()
        result = HASH_MULTIPLIER * result + zIndex.numericHash()
        result = HASH_MULTIPLIER * result + translationX.numericHash()
        result = HASH_MULTIPLIER * result + translationY.numericHash()
        result = HASH_MULTIPLIER * result + rotationX.numericHash()
        result = HASH_MULTIPLIER * result + rotationY.numericHash()
        result = HASH_MULTIPLIER * result + rotationZ.numericHash()
        result = HASH_MULTIPLIER * result + cameraDistance.hashCode()
        result = HASH_MULTIPLIER * result + transformOrigin.hashCode()
        result = HASH_MULTIPLIER * result + shadowElevation.numericHash()
        result = HASH_MULTIPLIER * result + clip.hashCode()
        result = HASH_MULTIPLIER * result + dimAlpha.numericHash()
        result = HASH_MULTIPLIER * result + specularIntensity.numericHash()
        result = HASH_MULTIPLIER * result + visible.hashCode()
        return result
    }

    override fun toString(): String =
        "ParchmentTransformResult(scale=($scaleX,$scaleY), alpha=$alpha, " +
            "translation=($translationX,$translationY), rotation=($rotationX,$rotationY,$rotationZ), " +
            "cameraDistance=$cameraDistance, zIndex=$zIndex, origin=$transformOrigin, " +
            "shadow=$shadowElevation, clip=$clip, dim=$dimAlpha, specular=$specularIntensity, visible=$visible)"

    public companion object {
        private val IDENTITY_SCALE: Long = packFloats(1f, 1f)
        private val IDENTITY_ALPHA_Z: Long = packFloats(1f, 0f)
        private val IDENTITY_TRANSLATION: Long = packFloats(0f, 0f)
        private val IDENTITY_ROTATION_XY: Long = packFloats(0f, 0f)
        private val IDENTITY_ROTATION_Z_CAMERA: Long = packFloats(0f, DEFAULT_CAMERA_DISTANCE)

        /** Neutral identity transform applying no scale, translation, rotation, or alpha attenuation. */
        public val Identity: ParchmentTransformResult =
            ParchmentTransformResult(
                IDENTITY_SCALE,
                IDENTITY_ALPHA_Z,
                IDENTITY_TRANSLATION,
                IDENTITY_ROTATION_XY,
                IDENTITY_ROTATION_Z_CAMERA,
            )

        internal fun ofPacked(
            scalePacked: Long = IDENTITY_SCALE,
            alphaZPacked: Long = IDENTITY_ALPHA_Z,
            translationPacked: Long = IDENTITY_TRANSLATION,
            rotationXYPacked: Long = IDENTITY_ROTATION_XY,
            rotationZCameraPacked: Long = IDENTITY_ROTATION_Z_CAMERA,
        ): ParchmentTransformResult =
            ParchmentTransformResult(
                scalePacked =
                    packFloats(
                        unpackFloat1(scalePacked).coerceAtLeast(0f),
                        unpackFloat2(scalePacked).coerceAtLeast(0f),
                    ),
                alphaZPacked =
                    packFloats(
                        unpackFloat1(alphaZPacked).coerceIn(0f, 1f),
                        unpackFloat2(alphaZPacked),
                    ),
                translationPacked = translationPacked,
                rotationXYPacked = rotationXYPacked,
                rotationZCameraPacked =
                    packFloats(
                        unpackFloat1(rotationZCameraPacked),
                        unpackFloat2(rotationZCameraPacked).coerceAtLeast(MIN_CAMERA_DISTANCE),
                    ),
            )
    }
}

/**
 * Policy mapping a per-item [ParchmentMotionPose] into a bounded [ParchmentTransformResult].
 */
@Immutable
public fun interface ParchmentCardTransformPolicy {
    /**
     * Evaluates one item at its current viewport position.
     *
     * @param pose geometry and motion of the item relative to its host
     * @return the transform to apply to this item's graphics layer
     */
    public fun evaluate(pose: ParchmentMotionPose): ParchmentTransformResult
}
