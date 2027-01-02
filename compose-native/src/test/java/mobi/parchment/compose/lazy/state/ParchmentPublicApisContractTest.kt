// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.state

import android.content.Context
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.lazy.LazyParchmentCarousel
import mobi.parchment.compose.lazy.LocalParchmentCarouselItemInfo
import mobi.parchment.compose.lazy.ParchmentCarouselItemInfo
import mobi.parchment.compose.lazy.ParchmentCarouselItemScope
import mobi.parchment.compose.lazy.ParchmentCarouselPreset
import mobi.parchment.compose.lazy.ParchmentHapticDetentConfig
import mobi.parchment.compose.lazy.ParchmentHapticDetentController
import mobi.parchment.compose.lazy.ParchmentHapticDetentType
import mobi.parchment.compose.lazy.ParchmentItemGestureState
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.maskClipFade
import mobi.parchment.compose.lazy.rememberParchmentCarouselItemScope
import mobi.parchment.compose.lazy.rememberParchmentHapticDetentController
import mobi.parchment.compose.lazy.rememberParchmentItemGestureState
import mobi.parchment.compose.lazy.testing.withComposeNativeHost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
public class ParchmentPublicApisContractTest {
    @Test
    public fun rememberParchmentCarouselItemScopeDefaultsOutsideCarouselAndValidatesMaskFade() {
        var captured: ParchmentCarouselItemScope? = null
        withComposeNativeHost(200, 120, content = {
            val scope = rememberParchmentCarouselItemScope()
            SideEffect { captured = scope }
            Box(with(scope) { Modifier.fillMaxSize().maskClipFade(minAlpha = 0f, startMaskFraction = 1f) })
        }) {
            val scope = checkNotNull(captured)
            assertEquals(ParchmentCarouselItemInfo.Default, scope.carouselItemInfo.value)
            assertNotSame(Modifier, with(scope) { Modifier.animateItem() })
            assertNotSame(Modifier, with(scope) { Modifier.maskClipFade(minAlpha = 1f, startMaskFraction = 0f) })

            val invalidMinAlphas = floatArrayOf(-0.01f, 1.01f, Float.NaN, Float.POSITIVE_INFINITY)
            for (bad in invalidMinAlphas) {
                val err =
                    assertThrows(IllegalArgumentException::class.java) {
                        val unused = with(scope) { Modifier.maskClipFade(minAlpha = bad) }
                        assertNotSame(Modifier, unused)
                    }
                assertTrue(checkNotNull(err.message).contains("minAlpha"))
            }
            val invalidStarts = floatArrayOf(-0.01f, 1.01f, Float.NaN, Float.NEGATIVE_INFINITY)
            for (bad in invalidStarts) {
                val err =
                    assertThrows(IllegalArgumentException::class.java) {
                        val unused = with(scope) { Modifier.maskClipFade(startMaskFraction = bad) }
                        assertNotSame(Modifier, unused)
                    }
                assertTrue(checkNotNull(err.message).contains("startMaskFraction"))
            }
        }
    }

    @Test
    public fun rememberParchmentCarouselItemScopeMemoizesPerStateWithoutRecomposingOnInfoUpdates() {
        val firstInfo = mutableStateOf(ParchmentCarouselItemInfo.fromExtents(exposedExtentPx = 200, fullExtentPx = 200))
        val secondInfo = mutableStateOf(ParchmentCarouselItemInfo.fromExtents(exposedExtentPx = 50, fullExtentPx = 200))
        var providedState: MutableState<ParchmentCarouselItemInfo> by mutableStateOf(firstInfo)
        var recomposeTick by mutableIntStateOf(0)
        var childCompositions = 0
        var latestScope: ParchmentCarouselItemScope? = null

        withComposeNativeHost(240, 120, content = {
            CompositionLocalProvider(LocalParchmentCarouselItemInfo provides providedState) {
                CarouselScopeReader(
                    tick = recomposeTick,
                    onComposed = { scope ->
                        childCompositions++
                        latestScope = scope
                    },
                )
            }
        }) { host ->
            val initialScope = checkNotNull(latestScope)
            val initialCompositions = childCompositions
            assertSame(firstInfo, initialScope.carouselItemInfo)
            assertEquals(0f, initialScope.carouselItemInfo.value.maskFraction, 0.001f)

            // Updating the State value propagates without recomposing the consumer.
            firstInfo.value = ParchmentCarouselItemInfo.fromExtents(exposedExtentPx = 60, fullExtentPx = 200)
            host.stepFrames(2)
            assertEquals(initialCompositions, childCompositions)
            assertEquals(0.7f, initialScope.carouselItemInfo.value.maskFraction, 0.001f)

            // Unrelated recomposition preserves the remembered ParchmentCarouselItemScope instance.
            recomposeTick++
            host.stepFrames(2)
            assertEquals(initialCompositions + 1, childCompositions)
            assertSame(initialScope, latestScope)

            // Providing a different State instance creates a new ParchmentCarouselItemScope bound to it.
            providedState = secondInfo
            host.stepFrames(2)
            val replacedScope = checkNotNull(latestScope)
            assertNotSame(initialScope, replacedScope)
            assertSame(secondInfo, replacedScope.carouselItemInfo)
            assertEquals(0.75f, replacedScope.carouselItemInfo.value.maskFraction, 0.001f)
        }
    }

    @Test
    public fun rememberParchmentCarouselItemScopeTracksLiveMaskingInsideLazyParchmentCarousel() {
        val state = ParchmentState()
        val scopesByIndex = mutableMapOf<Int, ParchmentCarouselItemScope>()
        val compositionsByIndex = mutableMapOf<Int, Int>()

        withComposeNativeHost(400, 200, content = {
            LazyParchmentCarousel(
                modifier = Modifier.fillMaxSize(),
                preset = ParchmentCarouselPreset.HERO,
                state = state,
                spacing = 8.dp,
                overscrollEffect = null,
            ) {
                items(6) { index ->
                    NestedCarouselCardChild(
                        onComposed = { scope ->
                            scopesByIndex[index] = scope
                            compositionsByIndex[index] = (compositionsByIndex[index] ?: 0) + 1
                        },
                    )
                }
            }
        }) { host ->
            val card0Scope = checkNotNull(scopesByIndex[0])
            val card1Scope = checkNotNull(scopesByIndex[1])
            assertEquals(1f, card0Scope.carouselItemInfo.value.focalFraction, 0.001f)
            assertEquals(0f, card0Scope.carouselItemInfo.value.maskFraction, 0.001f)
            val card1Info = card1Scope.carouselItemInfo.value
            assertTrue(card1Info.maskFraction > 0f)
            assertTrue(card1Info.exposedExtentPx < card1Info.fullExtentPx)

            val card1CompositionsBefore = checkNotNull(compositionsByIndex[1])
            runBlocking { state.scrollToItem(1) }
            host.stepFrames(3)

            assertEquals(card1CompositionsBefore, compositionsByIndex[1])
            assertEquals(1f, card1Scope.carouselItemInfo.value.focalFraction, 0.001f)
            assertEquals(0f, card1Scope.carouselItemInfo.value.maskFraction, 0.001f)
        }
    }

    @Test
    public fun rememberParchmentHapticDetentControllerDefaultsAndPreservesCooldownAcrossEqualConfigs() {
        val view = RecordingHapticView(RuntimeEnvironment.getApplication())
        var defaultController: ParchmentHapticDetentController? = null
        var activeConfig by mutableStateOf(
            ParchmentHapticDetentConfig(
                minIntervalMillis = 40L,
                maxVelocityPxPerSec = 1_500f,
                scrubTickEnabled = false,
            ),
        )
        var tick by mutableIntStateOf(0)
        var configuredController: ParchmentHapticDetentController? = null

        withComposeNativeHost(200, 120, content = {
            val fallback = rememberParchmentHapticDetentController()
            val custom = rememberParchmentHapticDetentController(activeConfig)
            val observedTick = tick
            SideEffect {
                assertTrue(observedTick >= 0)
                defaultController = fallback
                configuredController = custom
            }
        }) { host ->
            assertEquals(ParchmentHapticDetentConfig.Default, checkNotNull(defaultController).config)
            val first = checkNotNull(configuredController)
            assertTrue(first.trigger(view, ParchmentHapticDetentType.SNAP_TICK, velocityPxPerSec = 500f))
            assertFalse(first.trigger(view, ParchmentHapticDetentType.SNAP_TICK, velocityPxPerSec = 500f))

            // Recompose with a distinct but structurally equal ParchmentHapticDetentConfig instance.
            activeConfig =
                ParchmentHapticDetentConfig(
                    minIntervalMillis = 40L,
                    maxVelocityPxPerSec = 1_500f,
                    scrubTickEnabled = false,
                )
            tick++
            host.stepFrames(2)
            assertSame(first, configuredController)
            // Cooldown state survived recomposition because the controller was memoized.
            assertFalse(first.trigger(view, ParchmentHapticDetentType.SNAP_TICK, velocityPxPerSec = 500f))

            ShadowSystemClock.advanceBy(45L, TimeUnit.MILLISECONDS)
            assertTrue(first.trigger(view, ParchmentHapticDetentType.SNAP_TICK, velocityPxPerSec = 500f))
            assertEquals(2, view.feedbackConstants.size)
        }
    }

    @Test
    public fun rememberParchmentHapticDetentControllerRecreatesOnConfigChangeAndWiresIntoGestureState() {
        val view = RecordingHapticView(RuntimeEnvironment.getApplication())
        val state = ParchmentState()
        var activeConfig by mutableStateOf(ParchmentHapticDetentConfig(minIntervalMillis = 100L))
        var latestController: ParchmentHapticDetentController? = null
        var latestGestureState: ParchmentItemGestureState? = null

        withComposeNativeHost(200, 120, content = {
            val controller = rememberParchmentHapticDetentController(activeConfig)
            val gestures = rememberParchmentItemGestureState(state = state, hapticController = controller)
            SideEffect {
                latestController = controller
                latestGestureState = gestures
            }
        }) { host ->
            val first = checkNotNull(latestController)
            val gestures = checkNotNull(latestGestureState)
            assertSame(first, gestures.hapticController)
            assertTrue(first.trigger(view, ParchmentHapticDetentType.DRAG_START))
            assertFalse(first.trigger(view, ParchmentHapticDetentType.CONFIRM))

            // Changing config recreates the controller with fresh cooldown state and updates gestureState.
            activeConfig = ParchmentHapticDetentConfig(minIntervalMillis = 10L, soundFallbackEnabled = true)
            host.stepFrames(2)
            val second = checkNotNull(latestController)
            assertNotSame(first, second)
            assertSame(second, gestures.hapticController)
            assertEquals(activeConfig, second.config)
            assertTrue(second.trigger(view, ParchmentHapticDetentType.CONFIRM))

            // Switching to Disabled recreates a silent controller that suppresses triggers.
            activeConfig = ParchmentHapticDetentConfig.Disabled
            host.stepFrames(2)
            val disabled = checkNotNull(latestController)
            assertNotSame(second, disabled)
            assertSame(disabled, gestures.hapticController)
            assertFalse(disabled.trigger(view, ParchmentHapticDetentType.DRAG_START))
        }
    }

    @Composable
    private fun CarouselScopeReader(
        tick: Int,
        onComposed: (ParchmentCarouselItemScope) -> Unit,
    ) {
        val scope = rememberParchmentCarouselItemScope()
        SideEffect {
            assertTrue(tick >= 0)
            onComposed(scope)
        }
        Box(with(scope) { Modifier.fillMaxSize().maskClipFade(minAlpha = 0.2f, startMaskFraction = 0.4f) })
    }

    @Composable
    private fun NestedCarouselCardChild(onComposed: (ParchmentCarouselItemScope) -> Unit) {
        val scope = rememberParchmentCarouselItemScope()
        SideEffect { onComposed(scope) }
        Box(with(scope) { Modifier.fillMaxSize().maskClipFade(minAlpha = 0.2f, startMaskFraction = 0.3f) })
    }

    private class RecordingHapticView(
        context: Context,
    ) : View(context) {
        val feedbackConstants: MutableList<Int> = mutableListOf()

        override fun performHapticFeedback(feedbackConstant: Int): Boolean {
            feedbackConstants.add(feedbackConstant)
            return true
        }
    }
}
