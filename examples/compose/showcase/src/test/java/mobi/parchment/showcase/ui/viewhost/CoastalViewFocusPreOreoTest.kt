// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.viewhost

import android.app.Activity
import android.provider.Settings
import android.view.View
import mobi.parchment.showcase.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [25])
internal class CoastalViewFocusPreOreoTest {
    @Test
    fun coastalViewFocusHonorsDisabledSystemAnimatorsOnPreOreoSdk() {
        Robolectric.buildActivity(Activity::class.java).setup().use { controller ->
            val activity = controller.get()
            Settings.Global.putFloat(activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
            val view = View(activity)
            activity.setContentView(view)
            installCoastalViewTvFocus(view, cornerDp = 8)
            val listener = requireNotNull(view.onFocusChangeListener)
            listener.onFocusChange(view, true)
            assertEquals(1f, view.scaleX, 0.001f)
            assertEquals(1f, view.scaleY, 0.001f)
            assertNull(view.getTag(R.id.showcase_focus_animator))
            assertTrue(view.translationZ > 0f)

            listener.onFocusChange(view, false)
            assertEquals(0f, view.translationZ, 0.001f)
            resetCoastalViewFocusVisual(view)
            assertEquals(1f, view.scaleX, 0.001f)
        }
    }
}
