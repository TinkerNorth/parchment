// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.util.packFloats
import mobi.parchment.compose.lazy.internal.motion.CardSurfaceDrawElement
import mobi.parchment.compose.lazy.internal.motion.CardTransformElement

private const val DEFAULT_SPATIAL_CAMERA_DISTANCE = 8f

/**
 * Policy writing a 2D/3D graphics-layer transform, sibling z-order, depth dimming,
 * focal specular sheen, and back-face visibility into a reusable [ParchmentMotionTransformScope].
 */
@Immutable
public fun interface ParchmentSpatialMotionPolicy {
    /** Evaluates this spatial policy for [pose], writing outputs into the receiver scope. */
    public fun ParchmentMotionTransformScope.evaluate(pose: ParchmentMotionPose)
}

/**
 * Reusable mutable 2D/3D graphics-layer transform receiver. Built-in presets reuse the input pose.
 * A custom [ParchmentSpatialMotionPolicy] receives an immutable pose at each evaluation.
 */
@Stable
public class ParchmentMotionTransformScope {
    /** Horizontal layer translation in pixels. */
    public var translationX: Float = 0f

    /** Vertical layer translation in pixels. */
    public var translationY: Float = 0f

    /** Horizontal scale factor (`>= 0f`). */
    public var scaleX: Float = 1f

    /** Vertical scale factor (`>= 0f`). */
    public var scaleY: Float = 1f

    /** Rotation around the X axis in degrees. */
    public var rotationX: Float = 0f

    /** Rotation around the Y axis in degrees. */
    public var rotationY: Float = 0f

    /** Rotation around the Z axis in degrees. */
    public var rotationZ: Float = 0f

    /** Pivot origin around which scale and 3D rotation are applied. */
    public var transformOrigin: TransformOrigin = TransformOrigin.Center

    /** Opacity in `[0f, 1f]`. */
    public var alpha: Float = 1f

    /** Drawing and hit-test z-order index propagated to the parent lazy layout. */
    public var zIndex: Float = 0f

    /** Perspective camera distance multiplier (`>= 1f`). */
    public var cameraDistance: Float = DEFAULT_SPATIAL_CAMERA_DISTANCE

    /** Nonnegative layer shadow elevation in pixels. */
    public var shadowElevation: Float = 0f

    /** Whether content is clipped to the transformed layer bounds. */
    public var clip: Boolean = false

    /** Depth-dimming dark scrim opacity in `[0f, 1f]` drawn over item content. */
    public var dimAlpha: Float = 0f

    /** Subtle focal specular sheen intensity in `[0f, 1f]` drawn over item content. */
    public var specularIntensity: Float = 0f

    /** Whether item content should draw (`false` enables back-face culling). */
    public var visible: Boolean = true

    /** Resets all transform, depth-shading, and visibility fields to neutral identity values. */
    public fun reset() {
        translationX = 0f
        translationY = 0f
        scaleX = 1f
        scaleY = 1f
        rotationX = 0f
        rotationY = 0f
        rotationZ = 0f
        transformOrigin = TransformOrigin.Center
        alpha = 1f
        zIndex = 0f
        cameraDistance = DEFAULT_SPATIAL_CAMERA_DISTANCE
        shadowElevation = 0f
        clip = false
        dimAlpha = 0f
        specularIntensity = 0f
        visible = true
    }
}

internal class MutableSpatialPose {
    @JvmField var itemIndex: Int = 0

    @JvmField var centerDistancePx: Float = 0f

    @JvmField var normalizedProgress: Float = 0f

    @JvmField var visibleFraction: Float = 1f

    @JvmField var viewportExtentPx: Int = 1

    @JvmField var reducedMotion: Boolean = false

    @JvmField var orientation: Orientation = Orientation.Vertical

    @JvmField var itemExtentPx: Int = 0

    @JvmField var scrollVelocityPxPerSecond: Float = 0f

    @JvmField var isRtl: Boolean = false

    @JvmField var reverseLayout: Boolean = false

    @JvmField var density: Float = 1f
}

internal interface DirectSpatialMotionPolicy :
    ParchmentSpatialMotionPolicy,
    DirectMotionPolicy

internal interface DirectMotionPolicy {
    fun ParchmentMotionTransformScope.evaluateDirect(pose: MutableSpatialPose)
}

/**
 * Applies a 3D [ParchmentSpatialMotionPolicy] to an item, propagating live sibling
 * [ParchmentMotionTransformScope.zIndex] to the parent lazy layout while rendering optional depth
 * dimming, focal specular sheen, and back-face culling without recomposing items.
 *
 * Cuts cleanly to neutral identity when `MotionDurationScale == 0f`. Supplying a non-null
 * [clipShape] (such as a rounded rectangle) clips the card layer to that shape and enables the
 * `saveLayer`-free `BlendMode.SrcOver` shading fast path for GPU-constrained TV hardware.
 *
 * @param state hoisted [ParchmentState] owning scroll and viewport layout info
 * @param itemIndex zero-based item index within the layout
 * @param policy [ParchmentSpatialMotionPolicy] computing 3D transforms and shading
 * @param cullOffscreen whether projected offscreen or back-face culled cards skip placement
 * @param clipShape optional clipping [Shape] enabling `saveLayer`-free `BlendMode.SrcOver` shading
 * @return modified [Modifier] applying 3D transforms, focus z-order boost, and surface shading
 */
public fun Modifier.parchmentSpatialMotion(
    state: ParchmentState,
    itemIndex: Int,
    policy: ParchmentSpatialMotionPolicy,
    cullOffscreen: Boolean = false,
    clipShape: Shape? = null,
): Modifier =
    this
        .then(
            CardTransformElement(
                state = state,
                itemIndex = itemIndex,
                policy = policy,
                candidateOverscanPx = 0,
                cullOffscreen = cullOffscreen,
                clipShape = clipShape,
            ),
        ).then(CardSurfaceDrawElement(state, itemIndex, policy, clipShape))

/**
 * Returns a copy of this transform with updated [transformOrigin].
 *
 * @param transformOrigin fractional pivot for rotation and scaling
 * @return a copy with the requested pivot
 */
public fun ParchmentTransformResult.withTransformOrigin(transformOrigin: TransformOrigin): ParchmentTransformResult =
    ParchmentTransformResult(
        base = this,
        transformOrigin = transformOrigin,
        shadowElevation = shadowElevation,
        dimSpecularPacked = packFloats(dimAlpha, specularIntensity),
        flags = (if (clip) TRANSFORM_FLAG_CLIP else 0) or (if (visible) TRANSFORM_FLAG_VISIBLE else 0),
    )

/**
 * Returns a copy of this transform with nonnegative [shadowElevation] in pixels.
 *
 * @param shadowElevation elevation above the underlying surface in pixels
 * @return a copy with nonnegative shadow elevation
 */
public fun ParchmentTransformResult.withShadowElevation(shadowElevation: Float): ParchmentTransformResult =
    ParchmentTransformResult(
        base = this,
        transformOrigin = transformOrigin,
        shadowElevation = shadowElevation,
        dimSpecularPacked = packFloats(dimAlpha, specularIntensity),
        flags = (if (clip) TRANSFORM_FLAG_CLIP else 0) or (if (visible) TRANSFORM_FLAG_VISIBLE else 0),
    )

/**
 * Returns a copy of this transform with updated layer [clip] flag.
 *
 * @param clip whether the layer clips content to its bounds
 * @return a copy with the updated layer clip setting
 */
public fun ParchmentTransformResult.withClip(clip: Boolean): ParchmentTransformResult =
    ParchmentTransformResult(
        base = this,
        transformOrigin = transformOrigin,
        shadowElevation = shadowElevation,
        dimSpecularPacked = packFloats(dimAlpha, specularIntensity),
        flags = (if (clip) TRANSFORM_FLAG_CLIP else 0) or (if (visible) TRANSFORM_FLAG_VISIBLE else 0),
    )

/**
 * Returns a copy of this transform with depth-dimming [dimAlpha] clamped to `[0f, 1f]`.
 *
 * @param dimAlpha black overlay opacity between zero and one
 * @return a copy with the bounded dimming opacity
 */
public fun ParchmentTransformResult.withDimAlpha(dimAlpha: Float): ParchmentTransformResult =
    ParchmentTransformResult(
        base = this,
        transformOrigin = transformOrigin,
        shadowElevation = shadowElevation,
        dimSpecularPacked = packFloats(dimAlpha, specularIntensity),
        flags = (if (clip) TRANSFORM_FLAG_CLIP else 0) or (if (visible) TRANSFORM_FLAG_VISIBLE else 0),
    )

/**
 * Returns a copy of this transform with focal [specularIntensity] clamped to `[0f, 1f]`.
 *
 * @param specularIntensity strength of the reflected light between zero and one
 * @return a copy with the bounded highlight intensity
 */
public fun ParchmentTransformResult.withSpecularIntensity(specularIntensity: Float): ParchmentTransformResult =
    ParchmentTransformResult(
        base = this,
        transformOrigin = transformOrigin,
        shadowElevation = shadowElevation,
        dimSpecularPacked = packFloats(dimAlpha, specularIntensity),
        flags = (if (clip) TRANSFORM_FLAG_CLIP else 0) or (if (visible) TRANSFORM_FLAG_VISIBLE else 0),
    )

/**
 * Returns a copy of this transform with updated back-face culling [visible] flag.
 *
 * @param visible whether the transformed item should draw
 * @return a copy with the requested front-face visibility
 */
public fun ParchmentTransformResult.withVisible(visible: Boolean): ParchmentTransformResult =
    ParchmentTransformResult(
        base = this,
        transformOrigin = transformOrigin,
        shadowElevation = shadowElevation,
        dimSpecularPacked = packFloats(dimAlpha, specularIntensity),
        flags = (if (clip) TRANSFORM_FLAG_CLIP else 0) or (if (visible) TRANSFORM_FLAG_VISIBLE else 0),
    )

internal fun transformSurfaceEquals(
    first: ParchmentTransformResult,
    second: ParchmentTransformResult,
): Boolean =
    first.transformOrigin == second.transformOrigin &&
        first.shadowElevation == second.shadowElevation &&
        first.clip == second.clip &&
        first.dimAlpha == second.dimAlpha &&
        first.specularIntensity == second.specularIntensity &&
        first.visible == second.visible
