// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import android.widget.Adapter
import mobi.parchment.widget.adapterview.ParallaxOptions

public class ParallaxLayers(
    public val background: Adapter,
    public val foreground: Adapter,
    public val options: ParallaxOptions = ParallaxOptions.DEFAULT,
    public val motionEnabled: Boolean = true,
    public val hardwareBackgroundPlane: Boolean = false,
)
