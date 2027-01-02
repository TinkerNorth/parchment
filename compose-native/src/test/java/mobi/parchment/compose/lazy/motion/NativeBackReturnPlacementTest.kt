// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.motion

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import mobi.parchment.compose.lazy.ParchmentBackReturnState
import mobi.parchment.compose.lazy.parchmentBackReturnTransition
import mobi.parchment.compose.lazy.testing.withComposeNativeHost
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "mdpi")
public class NativeBackReturnPlacementTest {
    @Test
    public fun nestedReturnUsesRootTargetAcrossPlacementChangesWithoutFeedback() {
        val state = ParchmentBackReturnState()
        val target = Rect(170f, 190f, 270f, 310f)
        var origin by mutableStateOf(IntOffset(40, 60))
        lateinit var coordinates: LayoutCoordinates
        withComposeNativeHost(420, 480, content = {
            Box {
                Box(Modifier.offset { origin }.size(100.dp, 120.dp)) {
                    Box(
                        Modifier
                            .matchParentSize()
                            .parchmentBackReturnTransition(state, target)
                            .onGloballyPositioned { coordinates = it },
                    )
                }
            }
        }) { host ->
            fun assertCenter(
                x: Float,
                y: Float,
            ) {
                host.stepFrames(3)
                assertEquals(100, coordinates.size.width)
                assertEquals(120, coordinates.size.height)
                val actual = coordinates.localToRoot(Offset(50f, 60f))
                assertEquals(x, actual.x, 0.01f)
                assertEquals(y, actual.y, 0.01f)
            }
            assertCenter(90f, 120f)
            state.updateProgress(0.5f)
            assertCenter(155f, 185f)
            origin = IntOffset(60, 80)
            assertCenter(165f, 195f)
            state.commit()
            assertCenter(220f, 250f)
            state.cancel()
            assertCenter(110f, 140f)
        }
    }
}
