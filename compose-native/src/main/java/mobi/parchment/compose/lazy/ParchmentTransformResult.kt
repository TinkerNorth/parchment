// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.runtime.Immutable
import androidx.compose.ui.util.packFloats
import androidx.compose.ui.util.unpackFloat1
import androidx.compose.ui.util.unpackFloat2

private const val HASH_MULTIPLIER = 31
private const val DEFAULT_CAMERA_DISTANCE = 8f
private const val MIN_CAMERA_DISTANCE = 1f

/**
 * Immutable bounded 2D/3D graphics-layer transform emitted by a [ParchmentCardTransformPolicy].
 */
@Immutable
public class ParchmentTransformResult private constructor(
    scalePacked: Long,
    alphaZPacked: Long,
    translationPacked: Long,
    rotationXYPacked: Long,
    rotationZCameraPacked: Long,
) {
    /** Horizontal scale factor (`>= 0f`). */
    public val scaleX: Float = unpackFloat1(scalePacked)

    /** Vertical scale factor (`>= 0f`). */
    public val scaleY: Float = unpackFloat2(scalePacked)

    /** Clamped opacity in `[0f, 1f]`. */
    public val alpha: Float = unpackFloat1(alphaZPacked)

    /** Drawing z-order index relative to sibling items. */
    public val zIndex: Float = unpackFloat2(alphaZPacked)

    /** Horizontal layer translation in pixels. */
    public val translationX: Float = unpackFloat1(translationPacked)

    /** Vertical layer translation in pixels. */
    public val translationY: Float = unpackFloat2(translationPacked)

    /** Rotation around the X axis in degrees. */
    public val rotationX: Float = unpackFloat1(rotationXYPacked)

    /** Rotation around the Y axis in degrees. */
    public val rotationY: Float = unpackFloat2(rotationXYPacked)

    /** Rotation around the Z axis in degrees. */
    public val rotationZ: Float = unpackFloat1(rotationZCameraPacked)

    /** Perspective camera distance multiplier (`>= 1f`). */
    public val cameraDistance: Float = unpackFloat2(rotationZCameraPacked)

    /** Returns a copy with nonnegative [scaleX] and [scaleY]. */
    public fun withScale(
        scaleX: Float,
        scaleY: Float = scaleX,
    ): ParchmentTransformResult =
        ParchmentTransformResult(
            packFloats(scaleX.coerceAtLeast(0f), scaleY.coerceAtLeast(0f)),
            packFloats(alpha, zIndex),
            packFloats(translationX, translationY),
            packFloats(rotationX, rotationY),
            packFloats(rotationZ, cameraDistance),
        )

    /** Returns a copy with [alpha] clamped to `[0f, 1f]`. */
    public fun withAlpha(alpha: Float): ParchmentTransformResult =
        ParchmentTransformResult(
            packFloats(scaleX, scaleY),
            packFloats(alpha.coerceIn(0f, 1f), zIndex),
            packFloats(translationX, translationY),
            packFloats(rotationX, rotationY),
            packFloats(rotationZ, cameraDistance),
        )

    /** Returns a copy with updated drawing [zIndex]. */
    public fun withZIndex(zIndex: Float): ParchmentTransformResult =
        ParchmentTransformResult(
            packFloats(scaleX, scaleY),
            packFloats(alpha, zIndex),
            packFloats(translationX, translationY),
            packFloats(rotationX, rotationY),
            packFloats(rotationZ, cameraDistance),
        )

    /** Returns a copy with updated [translationX] and [translationY] in pixels. */
    public fun withTranslation(
        translationX: Float = this.translationX,
        translationY: Float = this.translationY,
    ): ParchmentTransformResult =
        ParchmentTransformResult(
            packFloats(scaleX, scaleY),
            packFloats(alpha, zIndex),
            packFloats(translationX, translationY),
            packFloats(rotationX, rotationY),
            packFloats(rotationZ, cameraDistance),
        )

    /** Returns a copy with updated [rotationX], [rotationY], and [rotationZ] in degrees. */
    public fun withRotation(
        rotationX: Float = this.rotationX,
        rotationY: Float = this.rotationY,
        rotationZ: Float = this.rotationZ,
    ): ParchmentTransformResult =
        ParchmentTransformResult(
            packFloats(scaleX, scaleY),
            packFloats(alpha, zIndex),
            packFloats(translationX, translationY),
            packFloats(rotationX, rotationY),
            packFloats(rotationZ, cameraDistance),
        )

    /** Returns a copy with updated [cameraDistance] clamped to at least `1f`. */
    public fun withCameraDistance(cameraDistance: Float): ParchmentTransformResult =
        ParchmentTransformResult(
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
            cameraDistance == other.cameraDistance
    }

    override fun hashCode(): Int {
        var result = scaleX.hashCode()
        result = HASH_MULTIPLIER * result + scaleY.hashCode()
        result = HASH_MULTIPLIER * result + alpha.hashCode()
        result = HASH_MULTIPLIER * result + zIndex.hashCode()
        result = HASH_MULTIPLIER * result + translationX.hashCode()
        result = HASH_MULTIPLIER * result + translationY.hashCode()
        result = HASH_MULTIPLIER * result + rotationX.hashCode()
        result = HASH_MULTIPLIER * result + rotationY.hashCode()
        result = HASH_MULTIPLIER * result + rotationZ.hashCode()
        result = HASH_MULTIPLIER * result + cameraDistance.hashCode()
        return result
    }

    override fun toString(): String =
        "ParchmentTransformResult(scale=($scaleX,$scaleY), alpha=$alpha, " +
            "translation=($translationX,$translationY), rotation=($rotationX,$rotationY,$rotationZ), " +
            "cameraDistance=$cameraDistance, zIndex=$zIndex)"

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
    public fun evaluate(pose: ParchmentMotionPose): ParchmentTransformResult
}
