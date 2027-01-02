// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.perf

import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.StateObject
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ModifierInfo
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import mobi.parchment.compose.lazy.ALL_DECK_SWIPE_DIRECTIONS
import mobi.parchment.compose.lazy.DeckBoundsHolder
import mobi.parchment.compose.lazy.DeckCardSlotInfo
import mobi.parchment.compose.lazy.DeckLayoutMath
import mobi.parchment.compose.lazy.LazyParchmentCardDeck
import mobi.parchment.compose.lazy.ParchmentCardDeckState
import mobi.parchment.compose.lazy.ParchmentCardSwipeDirection
import mobi.parchment.compose.lazy.internal.motion.DeckGestureRuntime
import mobi.parchment.compose.lazy.items
import mobi.parchment.compose.lazy.motion.sendRobolectricMotion
import mobi.parchment.compose.lazy.testing.ComposeNativeHost
import mobi.parchment.compose.lazy.testing.FakeMonotonicFrameClock
import mobi.parchment.compose.lazy.testing.withComposeNativeHost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
public class CardDeckGpuLayersAndDragPerfTest {
    @Test
    public fun shapedDeckDragUpdatesScrimAlphaWithoutRecomposingOrRelayingOutBackgroundCards() {
        val state = ParchmentCardDeckState()
        val compositions = IntArray(5)
        val placements = IntArray(5)
        withComposeNativeHost(width = 360, height = 420, content = {
            LazyParchmentCardDeck(
                modifier = Modifier.fillMaxSize(),
                state = state,
                visibleDepth = 3,
                scaleStep = 0.05f,
                offsetStep = with(LocalDensity.current) { 24.toDp() },
                fanRotationDeg = 2.5f,
                cardShape = RoundedCornerShape(16.dp),
            ) {
                items(5, key = { it.toLong() + 1L }) { index ->
                    SideEffect { compositions[index]++ }
                    Box(Modifier.fillMaxSize().onPlaced { placements[index]++ })
                }
            }
        }) { host ->
            val beforeCompositions = compositions.copyOf()
            val beforePlacements = placements.copyOf()
            assertEquals("Reserve card (depth 3) stays unplaced at rest", 0, placements[3])

            val slotNodes = host.deckLayoutNode().childrenList()
            assertShapedSlotModifiers(slotNodes)

            state.beginInteraction()
            state.updateDrag(36f, 0f, 360f, 420f)
            host.stepFrames(2)
            assertEquals(1, placements[3])
            val afterRevealPlacements = placements.copyOf()

            for (step in 2..12) {
                state.updateDrag(step * 24f, step * 4f, 360f, 420f)
                host.stepFrames(1)
            }
            assertNoDragInvalidations(beforeCompositions, compositions, afterRevealPlacements, placements)
            assertEquals(beforePlacements[1], placements[1])
            assertEquals(beforePlacements[2], placements[2])
            assertBackgroundScrimAlphas(slotNodes, state)
        }
    }

    @Test
    public fun reserveCardKeepsOpaqueAlphaOneAndRevealsSmoothlyWithoutOffscreenFbo() {
        val state = ParchmentCardDeckState()
        var reserveSize = IntSize.Zero
        var reservePlaceCount = 0
        val shape: Shape = RoundedCornerShape(20.dp)
        withComposeNativeHost(width = 360, height = 360, content = {
            LazyParchmentCardDeck(
                modifier = Modifier.fillMaxSize(),
                state = state,
                visibleDepth = 3,
                scaleStep = 0.05f,
                offsetStep = with(LocalDensity.current) { 24.toDp() },
                fanRotationDeg = 2.5f,
                cardShape = shape,
            ) {
                items(5, key = { it.toLong() + 1L }) { index ->
                    val mod =
                        if (index == 3) {
                            Modifier
                                .fillMaxSize()
                                .onSizeChanged { reserveSize = it }
                                .onPlaced { reservePlaceCount++ }
                        } else {
                            Modifier.fillMaxSize()
                        }
                    Box(mod)
                }
            }
        }) { host ->
            assertEquals(IntSize(360, 312), reserveSize)
            assertEquals(0, reservePlaceCount)
            val slotNodes = host.deckLayoutNode().childrenList()
            val reserveBlock = requireNotNull(slotNodes[0].findOuterGraphicsLayerBlock())
            val depth2AtRest = GraphicsLayerScope().apply(requireNotNull(slotNodes[1].findOuterGraphicsLayerBlock()))
            assertEquals(1f, depth2AtRest.alpha, 0f)
            assertEquals(0.90f, depth2AtRest.scaleX, 1e-4f)
            verifyReserveOpaqueReveal(host, state, reserveBlock, depth2AtRest)
            assertEquals("Reserve card placed only once when drag starts", 1, reservePlaceCount)
        }
    }

    @Test
    public fun pointerInputSurvivesDepthPromotionAndUndoWithAccurateTapAndDragHitTesting() {
        val state = ParchmentCardDeckState()
        val cardClicks = IntArray(6)
        val dismissed = mutableListOf<Long>()
        withComposeNativeHost(width = 360, height = 360, motionScaleFactor = 0f, content = {
            val density = LocalDensity.current
            val buttonSize = with(density) { 120.toDp() }
            LazyParchmentCardDeck(
                modifier = Modifier.fillMaxSize(),
                state = state,
                visibleDepth = 3,
                scaleStep = 0.05f,
                offsetStep = with(density) { 24.toDp() },
                fanRotationDeg = 0f,
                cardShape = RoundedCornerShape(16.dp),
                onCardDismissed = { _, key, _ -> dismissed += key },
            ) {
                items(6, key = { it.toLong() + 10L }) { index ->
                    Box(Modifier.fillMaxSize()) {
                        Box(
                            Modifier
                                .align(Alignment.Center)
                                .size(buttonSize)
                                .clickable { cardClicks[index]++ },
                        )
                    }
                }
            }
        }) { host ->
            verifyPointerInputAcrossPromotionAndUndo(host, state, cardClicks, dismissed)
        }
    }

    @Test
    public fun packedDragStateRecordPreservesSnapshotIsolationAndSingleWritePerFrame() {
        val state = ParchmentCardDeckState()
        state.updateDrag(40f, -20f, 400f, 800f)
        verifyFrozenAndAbortedDragSnapshots(state)

        val hasProgressReads = mutableSetOf<Any>()
        val readProbe = Snapshot.takeSnapshot(readObserver = { hasProgressReads += it })
        try {
            readProbe.enter { assertTrue(state.hasSwipeProgress) }
        } finally {
            readProbe.dispose()
        }
        assertEquals(1, hasProgressReads.size)

        val written = mutableListOf<Any>()
        val dragSnapshot = Snapshot.takeMutableSnapshot(writeObserver = { written += it })
        try {
            dragSnapshot.enter {
                for (step in 1..50) {
                    state.updateDrag(200f + step * 2f, 100f + step, 400f, 800f)
                }
                state.updateDrag(300f, 150f, 400f, 800f)
            }
            dragSnapshot.apply().check()
        } finally {
            dragSnapshot.dispose()
        }
        assertEquals("Steady drag must emit exactly 1 write per frame", 50, written.size)
        assertEquals("All 4 drag floats must live in 1 packed StateObject", 1, written.distinct().size)
        assertTrue(written.first() is StateObject)
        assertFalse(
            "Steady drag updates must not write hasSwipeProgress StateObject",
            written.first() in hasProgressReads,
        )
    }

    @Test
    public fun deckGestureRuntimeReusesScrollPhysicsEnginesAcrossRepeatedSettlesAndCancellations() {
        val state = ParchmentCardDeckState(initialTopIndex = 0)
        state.syncItemCount(8)
        val dismissed = mutableListOf<Pair<Int, ParchmentCardSwipeDirection>>()
        var hookOnFrame: ((Int) -> Unit)? = null
        val clock =
            FakeMonotonicFrameClock(
                stepNanos = 16_000_000L,
                initialNanos = 100_000_000L,
                advanceBeforeFrame = true,
            ) { frame -> hookOnFrame?.invoke(frame) }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined + clock)
        try {
            val runtime =
                DeckGestureRuntime(
                    allowedDirections = ALL_DECK_SWIPE_DIRECTIONS,
                    onDismissed = mutableStateOf({ idx, _, dir -> dismissed += idx to dir }),
                    coroutineScope = scope,
                    densityDpi = 160f,
                    reducedMotion = false,
                    bounds = DeckBoundsHolder(400f, 600f, 552f, 24f),
                )
            val springX = runtime.springX
            val springY = runtime.springY

            state.updateDrag(80f, -30f, 400f, 600f)
            runtime.settle(DeckCardSlotInfo(0, 1L, 0, 4), state, direction = null, velocityX = 120f, velocityY = -80f)
            assertFalse(state.isDragging)
            assertEquals(0f, state.dragOffsetX, 0f)
            assertEquals(0f, state.dragOffsetY, 0f)

            clock.resetCounter()
            hookOnFrame = { frame -> if (frame == 2) state.cancelActiveInteraction() }
            state.updateDrag(160f, 0f, 400f, 600f)
            runtime.settle(DeckCardSlotInfo(0, 1L, 0, 4), state, ParchmentCardSwipeDirection.RIGHT, velocityX = 800f)
            assertEquals(0, state.topIndex)
            assertTrue(dismissed.isEmpty())

            hookOnFrame = null
            state.updateDrag(-180f, 20f, 400f, 600f)
            runtime.settle(DeckCardSlotInfo(0, 1L, 0, 4), state, ParchmentCardSwipeDirection.LEFT, velocityX = -900f)
            assertEquals(1, state.topIndex)
            assertEquals(listOf(0 to ParchmentCardSwipeDirection.LEFT), dismissed)

            runBackToBackSettleInterruption(clock, runtime, state, dismissed) { hookOnFrame = it }
            assertSame(springX, runtime.springX)
            assertSame(springY, runtime.springY)
        } finally {
            scope.cancel()
        }
    }

    @Test
    public fun unshapedDeckKeepsSrcAtopDimParityWithZeroOffsetAndLiveRotatedDragAccuracy() {
        val state = ParchmentCardDeckState()
        val dismissed = mutableListOf<Long>()
        withComposeNativeHost(width = 360, height = 360, motionScaleFactor = 1f, content = {
            LazyParchmentCardDeck(
                modifier = Modifier.fillMaxSize(),
                state = state,
                visibleDepth = 3,
                offsetStep = with(LocalDensity.current) { 24.toDp() },
                cardShape = null,
                onCardDismissed = { _, key, _ -> dismissed += key },
            ) {
                items(5, key = { it.toLong() + 100L }) { Box(Modifier.fillMaxSize()) }
            }
        }) { host ->
            assertUnshapedDeckModifiersAndOpaqueReserve(host, state)
            dispatchCardDeckTap(host.view, x = 180f, y = 324f)
            host.stepFrames(2)
            assertEquals(1, state.topIndex)

            val down = SystemClock.uptimeMillis()
            sendRobolectricMotion(host.view, down, down, MotionEvent.ACTION_DOWN, Offset(40f, 160f))
            for (step in 1..6) {
                val x = 40f + step * 40f
                sendRobolectricMotion(host.view, down, down + step * 16L, MotionEvent.ACTION_MOVE, Offset(x, 160f))
                host.stepFrames(1)
            }
            assertEquals(240f / 360f, state.swipeProgressX, 0.01f)
            assertEquals(0f, state.swipeProgressY, 0.01f)
            sendRobolectricMotion(host.view, down, down + 112L, MotionEvent.ACTION_UP, Offset(280f, 160f))
            host.stepFrames(50)
            assertEquals(listOf(101L), dismissed)
            assertEquals(2, state.topIndex)
        }
    }
}

private fun assertShapedSlotModifiers(slotNodes: List<Any>) {
    assertEquals(4, slotNodes.size)
    for (slotNode in slotNodes) {
        val allNames = slotNode.collectSubtreeModifierNames()
        assertFalse(
            "Cards must not use Modifier.offset (folded into graphicsLayer): $allNames",
            allNames.any { it.contains("OffsetPx") || it.contains("OffsetElement") },
        )
        assertFalse(
            "Shaped deck cards must not attach drawWithCache dim on card content: $allNames",
            allNames.any { it.contains("DrawWithCache") || it.contains("CacheDrawModifier") },
        )
    }
}

private fun assertNoDragInvalidations(
    beforeCompositions: IntArray,
    compositions: IntArray,
    afterRevealPlacements: IntArray,
    placements: IntArray,
) {
    for (i in 0 until 4) {
        assertEquals("Card $i must not recompose during drag", beforeCompositions[i], compositions[i])
        assertEquals("Card $i must not re-run placement during drag", afterRevealPlacements[i], placements[i])
    }
}

private fun assertBackgroundScrimAlphas(
    slotNodes: List<Any>,
    state: ParchmentCardDeckState,
) {
    state.updateDrag(180f, 0f, 360f, 420f)
    for (childIndex in 0..2) {
        val depth = 3 - childIndex
        val scrimBlock = slotNodes[childIndex].findScrimGraphicsLayerBlock()
        assertNotNull("Background depth $depth must have a separate scrim graphicsLayer", scrimBlock)
        val scrimScope = GraphicsLayerScope().apply(requireNotNull(scrimBlock))
        assertEquals(CompositingStrategy.ModulateAlpha, scrimScope.compositingStrategy)
        assertEquals(
            DeckLayoutMath.computeBackgroundDimAlpha(depth, state, visibleDepth = 3),
            scrimScope.alpha,
            1e-5f,
        )
    }
    assertEquals(null, slotNodes[3].findScrimGraphicsLayerBlock())
}

private fun verifyReserveOpaqueReveal(
    host: ComposeNativeHost,
    state: ParchmentCardDeckState,
    reserveBlock: GraphicsLayerScope.() -> Unit,
    depth2AtRest: GraphicsLayerScope,
) {
    state.beginInteraction()
    var previousScale = 0f
    var previousTranslationY = -1f
    var previousAbsRot = -1f
    for (fraction in floatArrayOf(0.05f, 0.25f, 0.5f, 0.75f, 1.0f)) {
        state.updateDrag(360f * fraction, 0f, 360f, 360f)
        host.stepFrames(1)
        val reserveLayer = GraphicsLayerScope().apply(reserveBlock)
        assertEquals("Depth-3 reserve must keep alpha=1f (zero offscreen FBO)", 1f, reserveLayer.alpha, 0f)
        assertTrue("Reserve scale must increase monotonically", reserveLayer.scaleX > previousScale)
        assertTrue(
            "Reserve translationY must slide smoothly downward into depth-2 pose",
            reserveLayer.translationY > previousTranslationY,
        )
        assertTrue(
            "Reserve fan rotation must ramp smoothly from 0",
            abs(reserveLayer.rotationZ) > previousAbsRot,
        )
        previousScale = reserveLayer.scaleX
        previousTranslationY = reserveLayer.translationY
        previousAbsRot = abs(reserveLayer.rotationZ)
    }
    assertEquals(depth2AtRest.scaleX, previousScale, 1e-4f)
    assertEquals(depth2AtRest.translationY, previousTranslationY, 1e-3f)
    assertEquals(abs(depth2AtRest.rotationZ), previousAbsRot, 1e-4f)
}

private fun verifyPointerInputAcrossPromotionAndUndo(
    host: ComposeNativeHost,
    state: ParchmentCardDeckState,
    cardClicks: IntArray,
    dismissed: List<Long>,
) {
    val deckNode = host.deckLayoutNode()
    val card1PointerBefore = requireNotNull(deckNode.childrenList()[2].findPointerInputNode())
    val card2PointerBefore = requireNotNull(deckNode.childrenList()[1].findPointerInputNode())

    dispatchCardDeckTap(host.view, x = 180f, y = 324f)
    val card1JobDuringPromote = requireNotNull(card1PointerBefore.pointerInputJob())
    assertTrue(card1JobDuringPromote.isActive)
    host.stepFrames(2)
    assertEquals(1, state.topIndex)
    assertEquals(0, cardClicks[1])

    val promotedSlots = deckNode.childrenList()
    val card1PointerAfter = requireNotNull(promotedSlots[3].findPointerInputNode())
    val card2PointerAfter = requireNotNull(promotedSlots[2].findPointerInputNode())
    assertSame("Card 1 pointerInput node must not restart on depth 1 -> 0", card1PointerBefore, card1PointerAfter)
    assertSame(
        "Card 1 coroutine Job must stay alive across depth 1 -> 0",
        card1JobDuringPromote,
        card1PointerAfter.pointerInputJob(),
    )
    assertSame("Card 2 pointerInput node must not restart on depth 2 -> 1", card2PointerBefore, card2PointerAfter)

    dispatchCardDeckTap(host.view, x = 180f, y = 180f)
    host.stepFrames(2)
    assertEquals(1, cardClicks[1])
    assertSame(card1JobDuringPromote, card1PointerAfter.pointerInputJob())

    dispatchCardDeckDrag(host.view, start = Offset(40f, 160f), end = Offset(300f, 160f))
    host.stepFrames(4)
    assertEquals(listOf(11L), dismissed)
    assertEquals(2, state.topIndex)

    val card2PointerAtTop = requireNotNull(deckNode.childrenList()[3].findPointerInputNode())
    assertSame(card2PointerBefore, card2PointerAtTop)
    dispatchCardDeckTap(host.view, x = 180f, y = 180f)
    val card2JobAtTop = requireNotNull(card2PointerAtTop.pointerInputJob())
    assertTrue(card2JobAtTop.isActive)
    assertEquals(1, cardClicks[2])

    assertTrue(state.undo())
    host.stepFrames(2)
    assertEquals(1, state.topIndex)
    val card2PointerAfterUndo = requireNotNull(deckNode.childrenList()[2].findPointerInputNode())
    assertSame(card2PointerBefore, card2PointerAfterUndo)
    assertSame(card2JobAtTop, card2PointerAfterUndo.pointerInputJob())
    assertTrue(card2JobAtTop.isActive)

    dispatchCardDeckTap(host.view, x = 180f, y = 324f)
    host.stepFrames(2)
    assertEquals(2, state.topIndex)
    assertSame(card2JobAtTop, card2PointerAfterUndo.pointerInputJob())
}

private fun verifyFrozenAndAbortedDragSnapshots(state: ParchmentCardDeckState) {
    val frozen = Snapshot.takeSnapshot()
    try {
        state.updateDrag(200f, 100f, 400f, 800f)
        frozen.enter {
            assertEquals(40f, state.dragOffsetX, 0f)
            assertEquals(-20f, state.dragOffsetY, 0f)
            assertEquals(0.1f, state.swipeProgressX, 1e-5f)
            assertEquals(-0.025f, state.swipeProgressY, 1e-5f)
        }
        assertEquals(200f, state.dragOffsetX, 0f)
        assertEquals(100f, state.dragOffsetY, 0f)
        assertEquals(0.5f, state.swipeProgressX, 1e-5f)
        assertEquals(0.125f, state.swipeProgressY, 1e-5f)
    } finally {
        frozen.dispose()
    }

    val aborted = Snapshot.takeMutableSnapshot()
    try {
        aborted.enter {
            state.updateDrag(-120f, 80f, 400f, 800f)
            assertEquals(-120f, state.dragOffsetX, 0f)
            assertEquals(-0.3f, state.swipeProgressX, 1e-5f)
        }
    } finally {
        aborted.dispose()
    }
    assertEquals(200f, state.dragOffsetX, 0f)
    assertEquals(0.5f, state.swipeProgressX, 1e-5f)
}

private fun runBackToBackSettleInterruption(
    clock: FakeMonotonicFrameClock,
    runtime: DeckGestureRuntime,
    state: ParchmentCardDeckState,
    dismissed: List<Pair<Int, ParchmentCardSwipeDirection>>,
    setHook: (((Int) -> Unit)?) -> Unit,
) {
    clock.resetCounter()
    var interrupted = false
    setHook { frame ->
        if (frame == 2 && !interrupted) {
            interrupted = true
            setHook(null)
            runtime.settle(
                DeckCardSlotInfo(1, 2L, 0, 4),
                state,
                ParchmentCardSwipeDirection.UP,
                velocityY = -1_100f,
            )
        }
    }
    state.updateDrag(100f, 0f, 400f, 600f)
    runtime.settle(DeckCardSlotInfo(1, 2L, 0, 4), state, ParchmentCardSwipeDirection.RIGHT, velocityX = 600f)
    assertEquals(2, state.topIndex)
    assertEquals(listOf(0 to ParchmentCardSwipeDirection.LEFT, 1 to ParchmentCardSwipeDirection.UP), dismissed)
}

private fun assertUnshapedDeckModifiersAndOpaqueReserve(
    host: ComposeNativeHost,
    state: ParchmentCardDeckState,
) {
    val slotNodes = host.deckLayoutNode().childrenList()
    assertEquals(4, slotNodes.size)
    for (childIndex in 0..2) {
        val names = slotNodes[childIndex].collectSubtreeModifierNames()
        assertFalse("Unshaped deck must not use Modifier.offset", names.any { it.contains("OffsetPx") })
        assertTrue(
            "Unshaped background card must retain drawWithCache SrcAtop dimming",
            names.any { it.contains("DrawWithCache") || it.contains("CacheDrawModifier") },
        )
        assertEquals(null, slotNodes[childIndex].findScrimGraphicsLayerBlock())
    }
    val topNames = slotNodes[3].collectSubtreeModifierNames()
    assertFalse(
        "Top card must not attach drawWithCache dimming",
        topNames.any { it.contains("DrawWithCache") || it.contains("CacheDrawModifier") },
    )
    val reserveBlock = requireNotNull(slotNodes[0].findOuterGraphicsLayerBlock())
    state.beginInteraction()
    state.updateDrag(180f, 0f, 360f, 360f)
    host.stepFrames(2)
    assertEquals(1f, GraphicsLayerScope().apply(reserveBlock).alpha, 0f)
    state.cancelActiveInteraction()
    host.stepFrames(2)
}

private fun dispatchCardDeckTap(
    view: View,
    x: Float,
    y: Float,
) {
    val down = SystemClock.uptimeMillis()
    sendRobolectricMotion(view, down, down, MotionEvent.ACTION_DOWN, Offset(x, y))
    sendRobolectricMotion(view, down, down + 24L, MotionEvent.ACTION_UP, Offset(x, y))
}

private fun dispatchCardDeckDrag(
    view: View,
    start: Offset,
    end: Offset,
) {
    val down = SystemClock.uptimeMillis()
    sendRobolectricMotion(view, down, down, MotionEvent.ACTION_DOWN, start)
    for (i in 1..6) {
        val t = i / 6f
        val pt = Offset(start.x + (end.x - start.x) * t, start.y + (end.y - start.y) * t)
        sendRobolectricMotion(view, down, down + i * 16L, MotionEvent.ACTION_MOVE, pt)
    }
    sendRobolectricMotion(view, down, down + 112L, MotionEvent.ACTION_UP, end)
}

private fun ComposeNativeHost.deckLayoutNode(): Any {
    val root = (view.getChildAt(0) as RootForTest).semanticsOwner.unmergedRootSemanticsNode
    return findDeckLayoutNodeDfs(root.layoutInfo)
        ?: error("Unable to locate LazyParchmentCardDeck LayoutNode")
}

private fun findDeckLayoutNodeDfs(node: Any): Any? {
    val children = node.childrenList()
    return if (children.size == 4 && children.all { it.findPointerInputNode() != null }) {
        node
    } else {
        children.firstNotNullOfOrNull { findDeckLayoutNodeDfs(it) }
    }
}

@Suppress("UNCHECKED_CAST")
private fun Any.childrenList(): List<Any> {
    val method = javaClass.methods.first { it.name == "getChildrenInfo" }
    return method.invoke(this) as List<Any>
}

private fun Any.pointerInputJob(): Job? {
    val field = javaClass.getDeclaredField("pointerInputJob").apply { isAccessible = true }
    return field.get(this) as? Job
}

private fun Any.modifierInfos(): List<ModifierInfo> {
    val method = javaClass.methods.first { it.name == "getModifierInfo" }
    @Suppress("UNCHECKED_CAST")
    return method.invoke(this) as List<ModifierInfo>
}

private fun Any.collectSubtreeModifierNames(): List<String> {
    val out = ArrayList<String>()

    fun walk(node: Any) {
        for (info in node.modifierInfos()) {
            out += info.modifier.javaClass.name
        }
        for (child in node.childrenList()) {
            walk(child)
        }
    }
    walk(this)
    return out
}

@Suppress("UNCHECKED_CAST")
private fun Any.findOuterGraphicsLayerBlock(): (GraphicsLayerScope.() -> Unit)? {
    val mod =
        modifierInfos()
            .firstOrNull {
                val name = it.modifier.javaClass.simpleName
                name.contains("BlockGraphicsLayer")
            }?.modifier
    return mod?.let {
        val field = it.javaClass.getDeclaredField("block").apply { isAccessible = true }
        field.get(it) as (GraphicsLayerScope.() -> Unit)
    }
}

private fun Any.findScrimGraphicsLayerBlock(): (GraphicsLayerScope.() -> Unit)? {
    val infos = modifierInfos()
    val hasBg =
        infos.any {
            val name = it.modifier.javaClass.simpleName
            name.contains("Background")
        }
    val localBlock = if (hasBg) findOuterGraphicsLayerBlock() else null
    return localBlock
        ?: childrenList().firstNotNullOfOrNull { it.findScrimGraphicsLayerBlock() }
}

private fun Any.findPointerInputNode(): Any? =
    findPointerInputNodeInChain() ?: childrenList().firstNotNullOfOrNull { it.findPointerInputNode() }

private fun Any.findPointerInputNodeInChain(): Any? {
    val nodesField =
        generateSequence<Class<*>>(javaClass) { it.superclass }
            .mapNotNull { runCatching { it.getDeclaredField("nodes") }.getOrNull() }
            .firstOrNull()
    var found: Any? = null
    if (nodesField != null) {
        nodesField.isAccessible = true
        val chain = nodesField.get(this)
        val headField = chain.javaClass.getDeclaredField("head").apply { isAccessible = true }
        var cursor = headField.get(chain)
        while (cursor != null && found == null) {
            if (cursor.javaClass.simpleName.contains("SuspendingPointerInputModifierNode")) {
                found = cursor
            } else {
                val childField =
                    generateSequence<Class<*>>(cursor.javaClass) { it.superclass }
                        .mapNotNull { runCatching { it.getDeclaredField("child") }.getOrNull() }
                        .firstOrNull()
                childField?.isAccessible = true
                cursor = childField?.get(cursor)
            }
        }
    }
    return found
}
