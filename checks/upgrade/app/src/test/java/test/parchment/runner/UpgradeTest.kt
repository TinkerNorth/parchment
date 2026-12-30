// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package test.parchment.runner

import android.content.Context
import android.content.res.Configuration
import android.view.View
import android.view.accessibility.AccessibilityManager
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import org.robolectric.util.ReflectionHelpers
import test.parchment.upgrade.UpgradeActivity
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [24, 35, 37])
class UpgradeTest {
    private fun enableAccessibility(context: Context) {
        val manager = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
        val shadow = shadowOf(manager)
        shadow.setEnabled(true)
        shadow.setTouchExplorationEnabled(true)
    }

    private fun exposeRecreatedWindow(activity: UpgradeActivity) {
        // Robolectric leaves the recreated window hidden in AttachInfo even after visible().
        val decor = activity.window.decorView
        check(decor.isAttachedToWindow)
        val attachInfo = ReflectionHelpers.getField<Any>(decor, "mAttachInfo")
        ReflectionHelpers.setField(attachInfo, "mWindowVisibility", View.VISIBLE)
    }

    @Test
    fun layoutAndRestorationSurviveRecreation() {
        val controller = Robolectric.buildActivity(UpgradeActivity::class.java)
        try {
            val activity = controller.setup().get()
            enableAccessibility(activity)
            val anchor = activity.prepare()
            val recreated = controller.recreate().get()
            exposeRecreatedWindow(recreated)
            recreated.verifyRestoration(anchor)
            verifyGpuDispatch()
            ShadowLooper.idleMainLooper(5_000L, TimeUnit.MILLISECONDS)
            recreated.finishAsyncVerification()
        } finally {
            controller.close()
        }
    }

    @Test
    fun configurationRotationPreservesVisibleAnchor() {
        val controller = Robolectric.buildActivity(UpgradeActivity::class.java)
        try {
            val activity = controller.setup().get()
            enableAccessibility(activity)
            val anchor = activity.prepare()
            val rotated = Configuration(activity.resources.configuration)
            rotated.orientation =
                if (rotated.orientation == Configuration.ORIENTATION_LANDSCAPE) {
                    Configuration.ORIENTATION_PORTRAIT
                } else {
                    Configuration.ORIENTATION_LANDSCAPE
                }
            val oldWidth = rotated.screenWidthDp
            rotated.screenWidthDp = rotated.screenHeightDp
            rotated.screenHeightDp = oldWidth
            controller.configurationChange(rotated)
            controller.get().verifyRotatedAnchor(anchor)
        } finally {
            controller.close()
        }
    }
}
