// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.state

import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import mobi.parchment.compose.lazy.ListItemProvider
import mobi.parchment.compose.lazy.ParchmentAccordionState
import mobi.parchment.compose.lazy.ParchmentChromeScrollState
import mobi.parchment.compose.lazy.ParchmentKeySet
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.expandableSection
import mobi.parchment.compose.lazy.internal.layout.StickyPinTracker
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.parchmentCollapsingHeader
import mobi.parchment.compose.lazy.testing.AlwaysAllowSaverScope
import mobi.parchment.compose.lazy.testing.FakeMeasureScope
import mobi.parchment.compose.lazy.testing.FakePlaceable
import mobi.parchment.compose.lazy.testing.fakeMeasurableFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

public class NativeAccordionAndChromeTest {
    @Test
    public fun accordionStateMultiExpandSupportsToggleExpandCollapseAndSaver() {
        val multi = ParchmentAccordionState(initialExpandedKeys = ParchmentKeySet(10L, 20L), singleExpand = false)
        assertFalse(multi.singleExpand)
        assertEquals(setOf(10L, 20L), multi.expandedKeys)
        assertTrue(multi.isExpanded(10L))
        assertTrue(multi.isExpanded(20L))
        assertFalse(multi.isExpanded(30L))

        assertTrue(multi.toggle(30L))
        assertEquals(setOf(10L, 20L, 30L), multi.expandedKeys)
        assertFalse(multi.toggle(20L))
        assertEquals(setOf(10L, 30L), multi.expandedKeys)

        multi.expand(40L)
        multi.expand(40L)
        multi.collapse(10L)
        multi.collapse(999L)
        multi.expandAll(listOf(50L, 60L))
        assertEquals(setOf(30L, 40L, 50L, 60L), multi.expandedKeys)

        val saved = with(ParchmentAccordionState.Saver) { AlwaysAllowSaverScope.save(multi) }
        assertNotNull(saved)
        val restored = ParchmentAccordionState.Saver.restore(saved!!)
        assertNotNull(restored)
        assertFalse(restored!!.singleExpand)
        assertEquals(setOf(30L, 40L, 50L, 60L), restored.expandedKeys)

        multi.collapseAll()
        assertTrue(multi.expandedKeys.isEmpty())
    }

    @Test
    public fun accordionStateSingleExpandCollapsesSiblingsAndRejectsInvalidPayloads() {
        val single = ParchmentAccordionState(initialExpandedKeys = ParchmentKeySet(100L, 200L), singleExpand = true)
        assertTrue(single.singleExpand)
        assertEquals(setOf(100L), single.expandedKeys)

        assertTrue(single.toggle(200L))
        assertEquals(setOf(200L), single.expandedKeys)
        assertFalse(single.isExpanded(100L))
        assertTrue(single.isExpanded(200L))

        assertFalse(single.toggle(200L))
        assertTrue(single.expandedKeys.isEmpty())

        single.expandAll(listOf(300L, 400L, 500L))
        assertEquals(setOf(300L), single.expandedKeys)

        val saved = with(ParchmentAccordionState.Saver) { AlwaysAllowSaverScope.save(single) }
        assertNotNull(saved)
        val restored = ParchmentAccordionState.Saver.restore(saved!!)
        assertNotNull(restored)
        assertTrue(restored!!.singleExpand)
        assertEquals(setOf(300L), restored.expandedKeys)

        assertNull(ParchmentAccordionState.Saver.restore(emptyList<Any>()))
        assertNull(ParchmentAccordionState.Saver.restore(listOf("bad-flag")))
        assertNull(ParchmentAccordionState.Saver.restore(listOf(true, "not-a-long")))
    }

    @Test
    public fun expandableSectionDslEmitsHeadersStickyFlagsAndBodyItemsConditionally() {
        val accordion = ParchmentAccordionState(initialExpandedKeys = ParchmentKeySet(1L), singleExpand = true)
        val tracker = StickyPinTracker()

        fun collectProvider(): ListItemProvider =
            ListItemProvider.collect(tracker) {
                expandableSection(
                    sectionKey = 1L,
                    accordionState = accordion,
                    stickyHeader = true,
                    header = { _, _ -> },
                ) {
                    items(count = 2, key = { 100L + it.toLong() }) { _ -> }
                }
                expandableSection(
                    sectionKey = 2L,
                    accordionState = accordion,
                    stickyHeader = false,
                    header = { _, _ -> },
                ) {
                    items(count = 3, key = { 200L + it.toLong() }) { _ -> }
                }
            }

        val initial = collectProvider()
        assertEquals(4, initial.itemCount)
        assertEquals(listOf(1L, 100L, 101L, 2L), (0 until initial.itemCount).map { initial.idAt(it) })
        assertEquals(1, initial.stickyEntries.size)
        assertEquals(0, initial.stickyEntries[0].position)

        assertTrue(accordion.toggle(2L))
        val switched = collectProvider()
        assertEquals(5, switched.itemCount)
        assertEquals(listOf(1L, 2L, 200L, 201L, 202L), (0 until switched.itemCount).map { switched.idAt(it) })

        accordion.collapseAll()
        val collapsed = collectProvider()
        assertEquals(2, collapsed.itemCount)
        assertEquals(listOf(1L, 2L), (0 until collapsed.itemCount).map { collapsed.idAt(it) })
    }

    @Test
    public fun chromeScrollStateValidatesInputsAndTracks64BitProgressAndHysteresis() {
        val scrollState = ParchmentState()
        assertThrowsIllegalArgument { ParchmentChromeScrollState(scrollState, 0f, 24f, 16f) }
        assertThrowsIllegalArgument { ParchmentChromeScrollState(scrollState, Float.NaN, 24f, 16f) }
        assertThrowsIllegalArgument { ParchmentChromeScrollState(scrollState, Float.POSITIVE_INFINITY, 24f, 16f) }
        assertThrowsIllegalArgument { ParchmentChromeScrollState(scrollState, 160f, -1f, 16f) }
        assertThrowsIllegalArgument { ParchmentChromeScrollState(scrollState, 160f, 24f, -0.5f) }

        val chrome = ParchmentChromeScrollState(scrollState, 160f, hideThresholdPx = 24f, showThresholdPx = 16f)
        assertEquals(0f, chrome.collapseProgress, 0.0001f)
        assertEquals(0f, chrome.headerOffsetPx, 0.0001f)
        assertTrue(chrome.isFloatingChromeVisible)

        chrome.updateFromScrollOffset(10L)
        assertEquals(10f / 160f, chrome.collapseProgress, 0.0001f)
        assertEquals(-10f, chrome.headerOffsetPx, 0.0001f)
        assertTrue(chrome.isFloatingChromeVisible)

        chrome.updateFromScrollOffset(24L)
        assertFalse(chrome.isFloatingChromeVisible)

        chrome.updateFromScrollOffset(10_000_000_000L)
        assertEquals(1f, chrome.collapseProgress, 0.0001f)
        assertEquals(-160f, chrome.headerOffsetPx, 0.0001f)
        assertFalse(chrome.isFloatingChromeVisible)

        chrome.updateFromScrollOffset(9_999_999_990L)
        assertFalse(chrome.isFloatingChromeVisible)

        chrome.updateFromScrollOffset(9_999_999_984L)
        assertTrue(chrome.isFloatingChromeVisible)
    }

    @Test
    public fun chromeScrollStateRevealsAtTopSnapsToNearestEdgeAndResets() {
        val chrome = ParchmentChromeScrollState(ParchmentState(), 160f, hideThresholdPx = 24f, showThresholdPx = 16f)
        chrome.updateFromScrollOffset(30L)
        assertFalse(chrome.isFloatingChromeVisible)

        chrome.updateFromScrollOffset(20L)
        assertFalse(chrome.isFloatingChromeVisible)

        chrome.updateFromScrollOffset(0L)
        assertTrue(chrome.isFloatingChromeVisible)
        assertEquals(0f, chrome.collapseProgress, 0.0001f)
        assertEquals(0f, chrome.headerOffsetPx, 0.0001f)

        chrome.updateFromScrollOffset(79L)
        assertEquals(0f, chrome.snapToNearestEdge(), 0.0001f)
        assertEquals(0f, chrome.collapseProgress, 0.0001f)

        chrome.updateFromScrollOffset(80L)
        assertEquals(1f, chrome.snapToNearestEdge(), 0.0001f)
        assertEquals(1f, chrome.collapseProgress, 0.0001f)
        assertEquals(-160f, chrome.headerOffsetPx, 0.0001f)

        chrome.reset()
        assertEquals(0f, chrome.collapseProgress, 0.0001f)
        assertEquals(0f, chrome.headerOffsetPx, 0.0001f)
        assertTrue(chrome.isFloatingChromeVisible)
    }

    @Test
    public fun collapsingHeaderModifierAppliesTranslationAndAlphaInLayerPhase() {
        val chrome = ParchmentChromeScrollState(ParchmentState(), 200f, hideThresholdPx = 24f, showThresholdPx = 16f)
        assertThrowsIllegalArgument {
            Modifier.parchmentCollapsingHeader(chrome, parallaxFactor = Float.NaN)
        }
        chrome.updateFromScrollOffset(100L)

        val fadingLayer = evaluateCollapsingHeaderLayer(Modifier.parchmentCollapsingHeader(chrome, 0.5f, true))
        assertEquals(-50f, fadingLayer.translationY, 0.0001f)
        assertEquals(0.5f, fadingLayer.alpha, 0.0001f)

        val opaqueLayer = evaluateCollapsingHeaderLayer(Modifier.parchmentCollapsingHeader(chrome, 0.75f, false))
        assertEquals(-75f, opaqueLayer.translationY, 0.0001f)
        assertEquals(1f, opaqueLayer.alpha, 0.0001f)
    }
}

private fun assertThrowsIllegalArgument(block: () -> Unit) {
    try {
        block()
        fail("Expected IllegalArgumentException")
    } catch (expected: IllegalArgumentException) {
        assertTrue(expected.message.orEmpty().isNotEmpty())
    }
}

private fun evaluateCollapsingHeaderLayer(modifier: Modifier): GraphicsLayerScope {
    val element = modifier as ModifierNodeElement<*>
    val node = element.create() as LayoutModifierNode
    val layerScope = GraphicsLayerScope()
    val recordingPlaceable =
        FakePlaceable(200, 160) { _, _, layerBlock ->
            layerBlock?.invoke(layerScope)
        }
    val measurable = fakeMeasurableFor(recordingPlaceable)
    val measureScope = FakeMeasureScope(layoutDirection = LayoutDirection.Ltr, parentWidth = 1000)
    val result = with(node) { measureScope.measure(measurable, Constraints.fixed(200, 160)) }
    result.placeChildren()
    return layerScope
}
