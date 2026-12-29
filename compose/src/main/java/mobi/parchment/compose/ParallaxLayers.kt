// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.widget.Adapter
import androidx.compose.runtime.Immutable
import mobi.parchment.widget.adapterview.ParallaxOptions

private const val HASH_MULTIPLIER = 31

/**
 * Immutable adapter and motion configuration for a paired [ParchmentParallax] host.
 *
 * Equality compares adapter instances by reference identity alongside [options], [motionEnabled],
 * and [hardwareBackgroundPlane].
 *
 * @property background passive background scene adapter
 * @property foreground interactive foreground adapter driving scroll and accessibility
 * @property options parallax projection options
 * @property motionEnabled whether relative parallax motion is active
 * @property hardwareBackgroundPlane whether hardware-layered background compositing is requested
 */
@Immutable
public class ParallaxLayers(
    public val background: Adapter,
    public val foreground: Adapter,
    public val options: ParallaxOptions = ParallaxOptions.DEFAULT,
    public val motionEnabled: Boolean = true,
    public val hardwareBackgroundPlane: Boolean = false,
) {
    public override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParallaxLayers) return false
        return background === other.background &&
            foreground === other.foreground &&
            options == other.options &&
            motionEnabled == other.motionEnabled &&
            hardwareBackgroundPlane == other.hardwareBackgroundPlane
    }

    public override fun hashCode(): Int {
        var result = System.identityHashCode(background)
        result = HASH_MULTIPLIER * result + System.identityHashCode(foreground)
        result = HASH_MULTIPLIER * result + options.hashCode()
        result = HASH_MULTIPLIER * result + motionEnabled.hashCode()
        result = HASH_MULTIPLIER * result + hardwareBackgroundPlane.hashCode()
        return result
    }

    public override fun toString(): String =
        "ParallaxLayers(background=$background, foreground=$foreground, options=$options, " +
            "motionEnabled=$motionEnabled, hardwareBackgroundPlane=$hardwareBackgroundPlane)"
}
