// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package test.parchment.upgrade

import android.app.Activity
import mobi.parchment.widget.adapterview.RecyclerParallaxView

internal fun Activity.verify310Surface() {
    val stage = RecyclerParallaxView(this)
    check(!stage.isHardwareBackgroundPlaneEnabled)
    stage.isHardwareBackgroundPlaneEnabled = true
    check(stage.isHardwareBackgroundPlaneEnabled)
    check(!stage.isHardwareBackgroundPlaneActive)
    stage.isHardwareBackgroundPlaneEnabled = false
    check(!stage.isHardwareBackgroundPlaneEnabled)
    check(!stage.isHardwareBackgroundPlaneActive)
}
