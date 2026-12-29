// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase.ui.kit

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import mobi.parchment.showcase.R
import mobi.parchment.showcase.data.CoastalArtworkCache
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
internal class CoastalArtworkCanvasTest {
    @Test
    fun hiddenCompositionReleasesItsLoadedPlateAndReloadsWithoutARebind() {
        Robolectric.buildActivity(ComponentActivity::class.java).setup().use { controller ->
            val host = controller.get()
            val cache = CoastalArtworkCache(host, host.lifecycleScope, Dispatchers.Unconfined)
            val resId = R.drawable.atlas_light
            val looper = shadowOf(Looper.getMainLooper())
            val compose = ComposeView(host)
            lateinit var state: State<ImageBitmap?>
            host.setContentView(compose)
            compose.setContent {
                CompositionLocalProvider(LocalCoastalArtworkCache provides cache) {
                    state = rememberCoastalPlate(resId, 4)
                }
            }
            looper.idle()
            val first = requireNotNull(state.value)
            cache.onTrimMemory(20)
            looper.idle()
            assertNull(state.value)
            assertNull(cache.peek(resId, 4))
            assertFalse(first.asAndroidBitmap().isRecycled)
            cache.resume()
            looper.idle()
            val second = requireNotNull(state.value)
            assertNotSame(first.asAndroidBitmap(), second.asAndroidBitmap())
            assertSame(cache.peek(resId, 4), second.asAndroidBitmap())
            cache.close()
            looper.idle()
            assertNull(state.value)
        }
    }
}
