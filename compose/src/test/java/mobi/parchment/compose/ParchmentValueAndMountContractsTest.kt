// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose

import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.runBlocking
import mobi.parchment.compose.internal.ControllerScrollReceipt
import mobi.parchment.compose.internal.HostMountController
import mobi.parchment.widget.adapterview.MaskedCarouselView
import mobi.parchment.widget.adapterview.ScrollCompletion.Outcome
import mobi.parchment.widget.adapterview.ShelfStateStore
import mobi.parchment.widget.adapterview.WorkingRangeSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

internal class ParchmentValueAndMountContractsTest {
    @Test
    fun densityCarouselStyleConvertsDpValuesClampsSubPixelWidthAndValidatesInputs() {
        val defaultStyle = Density(2f).carouselStyle(MaskedCarouselView.Preset.HERO, 140.dp)
        assertEquals(MaskedCarouselView.Preset.HERO, defaultStyle.preset)
        assertEquals(280, defaultStyle.preferredCardWidthPx)
        assertEquals(0f, defaultStyle.cornerRadiusPx, 0.0001f)
        assertTrue(defaultStyle.hardwareShaderMasking)
        assertFalse(defaultStyle.isVertical)
        assertFalse(defaultStyle.isCircular)
        assertEquals(0.5f, defaultStyle.itemMaskParallaxFactor, 0.0001f)
        assertFalse(defaultStyle.tapToFocus)
        assertFalse(defaultStyle.focalSnap)

        val explicit =
            Density(2.5f).carouselStyle(
                preset = MaskedCarouselView.Preset.CENTERED_HERO,
                preferredCardWidth = 100.dp,
                cornerRadius = 12.dp,
                hardwareShaderMasking = false,
                isVertical = true,
                isCircular = true,
                itemMaskParallaxFactor = 0.25f,
                tapToFocus = true,
                focalSnap = true,
            )
        assertEquals(250, explicit.preferredCardWidthPx)
        assertEquals(30f, explicit.cornerRadiusPx, 0.0001f)
        assertFalse(explicit.hardwareShaderMasking)
        assertTrue(explicit.isVertical)
        assertTrue(explicit.isCircular)
        assertEquals(0.25f, explicit.itemMaskParallaxFactor, 0.0001f)
        assertTrue(explicit.tapToFocus)
        assertTrue(explicit.focalSnap)

        val subPixel = Density(0.25f).carouselStyle(MaskedCarouselView.Preset.MULTI_BROWSE, 0.5.dp)
        assertEquals(1, subPixel.preferredCardWidthPx)

        val density = Density(2f)
        val invalidWidths =
            listOf(0.dp, (-1).dp, Float.NaN.dp, Float.POSITIVE_INFINITY.dp, Float.NEGATIVE_INFINITY.dp)
        for (invalidWidth in invalidWidths) {
            assertNotNull(
                assertThrows(IllegalArgumentException::class.java) {
                    assertNotNull(density.carouselStyle(MaskedCarouselView.Preset.HERO, invalidWidth))
                },
            )
        }
        val invalidRadii =
            listOf((-0.5f).dp, Float.NaN.dp, Float.POSITIVE_INFINITY.dp, Float.NEGATIVE_INFINITY.dp)
        for (invalidRadius in invalidRadii) {
            assertNotNull(
                assertThrows(IllegalArgumentException::class.java) {
                    assertNotNull(
                        density.carouselStyle(
                            MaskedCarouselView.Preset.HERO,
                            120.dp,
                            cornerRadius = invalidRadius,
                        ),
                    )
                },
            )
        }
    }

    @Test
    fun carouselStyleEqualsDistinguishesEveryPropertyAndNonStyleInstances() {
        val base =
            CarouselStyle(
                preset = MaskedCarouselView.Preset.HERO,
                preferredCardWidthPx = 200,
                cornerRadiusPx = 12f,
                hardwareShaderMasking = true,
                isVertical = false,
                isCircular = false,
                itemMaskParallaxFactor = 0.5f,
                tapToFocus = false,
                focalSnap = false,
            )
        assertReflexiveEquals(base)
        assertFalse(base.equals("style"))

        val variants =
            listOf(
                base.copy(preset = MaskedCarouselView.Preset.MULTI_BROWSE),
                base.copy(preferredCardWidthPx = 240),
                base.copy(cornerRadiusPx = 16f),
                base.copy(hardwareShaderMasking = false),
                base.copy(isVertical = true),
                base.copy(isCircular = true),
                base.copy(itemMaskParallaxFactor = 0.75f),
                base.copy(tapToFocus = true),
                base.copy(focalSnap = true),
            )
        for (variant in variants) {
            assertNotEquals(base, variant)
        }
    }

    @Test
    fun itemCallbacksEqualsHashCodeAndToStringCoverAllCallbackCombinations() {
        val clickA: (Int, Long) -> Unit = { _, _ -> }
        val clickB: (Int, Long) -> Unit = { _, _ -> }
        val longA: (Int, Long) -> Boolean = { _, _ -> true }
        val longB: (Int, Long) -> Boolean = { _, _ -> false }
        val checkedA: (LongArray) -> Unit = { _ -> }
        val checkedB: (LongArray) -> Unit = { _ -> }
        val focusA: (Int, Long) -> Unit = { _, _ -> }
        val focusB: (Int, Long) -> Unit = { _, _ -> }

        val full = ParchmentItemCallbacks(clickA, longA, multiSelectEnabled = true, checkedA, focusA)
        val same = ParchmentItemCallbacks(clickA, longA, multiSelectEnabled = true, checkedA, focusA)
        assertReflexiveEquals(full)
        assertEquals(full, same)
        assertEquals(full.hashCode(), same.hashCode())
        assertFalse(full.equals("callbacks"))

        assertNotEquals(full, ParchmentItemCallbacks(clickB, longA, true, checkedA, focusA))
        assertNotEquals(full, ParchmentItemCallbacks(clickA, longB, true, checkedA, focusA))
        assertNotEquals(full, ParchmentItemCallbacks(clickA, longA, false, checkedA, focusA))
        assertNotEquals(full, ParchmentItemCallbacks(clickA, longA, true, checkedB, focusA))
        assertNotEquals(full, ParchmentItemCallbacks(clickA, longA, true, checkedA, focusB))

        val none = ParchmentItemCallbacks.None
        assertEquals(none.hashCode(), ParchmentItemCallbacks().hashCode())
        assertTrue(none.toString().contains("hasClick=false"))
        assertTrue(none.toString().contains("hasLongClick=false"))
        assertTrue(none.toString().contains("hasCheckedListener=false"))
        assertTrue(none.toString().contains("hasFocusListener=false"))
        assertTrue(full.toString().contains("hasClick=true"))
        assertTrue(full.toString().contains("hasLongClick=true"))
        assertTrue(full.toString().contains("hasCheckedListener=true"))
        assertTrue(full.toString().contains("hasFocusListener=true"))
    }

    @Test
    fun prefetchConfigAndParallaxLayersCoverIdentityAndWrongTypeEquality() {
        val spec = WorkingRangeSpec.Builder().preloadLeadingScreens(1.5f).build()
        val configA = ParchmentHostPrefetchConfig(itemPrefetchCount = 1, workingRangeSpec = spec)
        assertReflexiveEquals(configA)
        assertFalse(configA.equals("prefetch"))
        assertNotEquals(configA, ParchmentHostPrefetchConfig(itemPrefetchCount = 2, workingRangeSpec = spec))
        assertNotEquals(configA, ParchmentHostPrefetchConfig(itemPrefetchCount = 1))

        val bg = BridgeTestAdapter(2)
        val fg = BridgeTestAdapter(4)
        val layers = ParallaxLayers(bg, fg)
        assertReflexiveEquals(layers)
        assertFalse(layers.equals("layers"))
    }

    @Test
    fun controllerScrollReceiptCompletesOnceAcrossFinishedAndRunnablePaths() {
        val finishedFirst = ControllerScrollReceipt()
        finishedFirst.onFinished(Outcome.COMPLETED)
        finishedFirst.run()
        assertTrue(finishedFirst.result.isCompleted)
        assertEquals(Outcome.COMPLETED, runBlocking { finishedFirst.result.await() })

        val interruptedFirst = ControllerScrollReceipt()
        interruptedFirst.run()
        interruptedFirst.onFinished(Outcome.COMPLETED)
        assertEquals(Outcome.INTERRUPTED, runBlocking { interruptedFirst.result.await() })
    }

    @Test
    fun hostMountControllerCoordinatesBindTransitionsDisposeAndRelease() {
        val detached = mutableListOf<Pair<ParchmentHostController, String>>()
        val released = mutableListOf<String>()
        val mount =
            HostMountController<String, Int, ParchmentListController>(
                detachFromHost = { controller, host -> detached.add(controller to host) },
                releaseHostView = { host -> released.add(host) },
            )
        val storeA = ShelfStateStore()
        val storeB = ShelfStateStore()
        val controllerA = ParchmentListController(storeA)
        val controllerB = ParchmentListController(storeB)
        val adapterA = Any()
        val adapterB = Any()

        assertTrue(mount.needsBind("host1", controllerA, 1L, adapterA, 2))
        mount.prepareBind("host1", controllerA)
        mount.markBound(1L, adapterA, storeA, 2)
        assertFalse(mount.needsBind("host1", controllerA, 1L, adapterA, 2))

        // Each bind-key dimension independently triggers rebind.
        assertTrue(mount.needsBind("host2", controllerA, 1L, adapterA, 2))
        assertTrue(mount.needsBind("host1", controllerB, 1L, adapterA, 2))
        assertTrue(mount.needsBind("host1", controllerA, 2L, adapterA, 2))
        assertTrue(mount.needsBind("host1", controllerA, 1L, adapterB, 2))
        assertTrue(mount.needsBind("host1", controllerA, 1L, adapterA, 3))

        // Same host & same controller prepareBind does not detach.
        mount.prepareBind("host1", controllerA)
        assertTrue(detached.isEmpty())

        // Swapping host detaches prior host before tracking new host.
        mount.prepareBind("host2", controllerA)
        assertEquals(listOf(controllerA to "host1"), detached)

        // Swapping controller on same host detaches prior controller.
        mount.prepareBind("host2", controllerB)
        assertEquals(listOf(controllerA to "host1", controllerA to "host2"), detached)

        // Disposing an unmounted controller no-ops; disposing mounted controller detaches it.
        mount.onControllerDisposed(controllerA)
        assertEquals(2, detached.size)
        mount.onControllerDisposed(controllerB)
        assertEquals(3, detached.size)
        assertTrue(mount.needsBind("host2", controllerB, 1L, adapterA, 2))

        // Releasing a host after controller already disposed enters the mismatching branch and clears mountedHost.
        mount.onHostReleased("host2", controllerB)
        assertEquals(4, detached.size)
        assertEquals(listOf("host2"), released)

        // Releasing an unrelated host does not disturb a newly mounted host.
        mount.prepareBind("host3", controllerA)
        mount.markBound(1L, adapterA, storeA, 2)
        mount.onHostReleased("staleHost", controllerB)
        assertFalse(mount.needsBind("host3", controllerA, 1L, adapterA, 2))
        assertEquals(listOf("host2", "staleHost"), released)

        // Releasing the active host+controller detaches, clears, and releases.
        mount.onHostReleased("host3", controllerA)
        assertTrue(mount.needsBind("host3", controllerA, 1L, adapterA, 2))
        assertEquals(listOf("host2", "staleHost", "host3"), released)
    }

    private fun assertReflexiveEquals(value: Any) {
        val alias: Any = value
        assertTrue(value == alias)
    }
}
