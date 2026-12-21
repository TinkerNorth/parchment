// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.layout.SubcomposeMeasureScope
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.unit.Constraints

internal class PairedStage(
    scenes: PairedScenes,
) {
    private var scenes = scenes
    private val movement = SpatialScroll(::constrain)
    val scroll = movement.state

    fun submit(next: PairedScenes) {
        val previous = scenes.foreground
        scenes = next.resized(previous.viewport())
        movement.update(scenes.foreground.sizes.restore(previous.sizes, movement.offset))
        movement.forceRemeasure()
    }

    private fun constrain(offset: Long): Long =
        if (scenes.foreground.viewport() == 0) 0L else offset.coerceIn(0L, scenes.foreground.maximum)

    @Composable
    fun Content(
        modifier: Modifier = Modifier,
        reducedMotion: Boolean = false,
        artwork: @Composable (Long) -> Unit,
        text: @Composable (Long) -> Unit,
    ) {
        SubcomposeLayout(modifier.spatialScroll(movement)) { bounds ->
            require(bounds.hasBoundedWidth && bounds.hasBoundedHeight) { "A scene needs a bounded viewport" }
            val height = bounds.maxHeight
            scenes = scenes.resized(if (bounds.maxWidth == 0) 0 else height)
            movement.update()
            val offset = movement.offset
            val layers = SceneWindow(bounds.maxWidth, height)
            val art = scenes.at(offset, reducedMotion)
            if (art != null) layers.measure(this, scenes.background, art, true, artwork)
            val reader = ScenePosition(0, -offset, 0.0, false)
            layers.measure(this, scenes.foreground, reader, false, text)
            layout(bounds.maxWidth, height) { layers.draw(this) }
        }
    }
}

private data class SceneSlot(
    val decorative: Boolean,
    val id: Long,
)

private data class SceneChild(
    val child: Placeable,
    val y: Int,
    val fraction: Float,
)

private class SceneWindow(
    private val width: Int,
    private val height: Int,
) {
    private val children = mutableListOf<SceneChild>()

    fun measure(
        scope: SubcomposeMeasureScope,
        strip: SceneStrip,
        pose: ScenePosition,
        decorative: Boolean,
        content: @Composable (Long) -> Unit,
    ) {
        if (strip.count() == 0 || height == 0 || width == 0) return
        val origin = strip.sizes.start(pose.index) - pose.top
        val leading = if (pose.fraction > 0) origin - 1 else origin
        val first = if (pose.isolated) pose.index else strip.sizes.indexAt(leading).coerceAtLeast(0)
        val stop = if (pose.isolated) first + 1 else strip.count()
        for (index in first until stop) {
            val top = strip.sizes.start(index) - origin
            if (top + pose.fraction >= height) break
            val size = strip.extent(index)
            if (top + size + pose.fraction > 0) {
                val slot = SceneSlot(decorative, strip.key(index))
                val cell = scope.subcompose(slot) { SceneContent(slot, content) }.single()
                val child = cell.measure(Constraints.fixed(width, size.toInt()))
                children += SceneChild(child, top.toInt(), pose.fraction.toFloat())
            }
        }
    }

    fun draw(scope: Placeable.PlacementScope) {
        with(scope) {
            for (item in children) {
                if (item.fraction == 0f) {
                    item.child.place(0, item.y)
                } else {
                    item.child.placeWithLayer(0, item.y) { translationY = item.fraction }
                }
            }
        }
    }
}

@Composable
private fun SceneContent(
    slot: SceneSlot,
    content: @Composable (Long) -> Unit,
) {
    val modifier =
        if (slot.decorative) {
            Modifier.focusProperties { canFocus = false }.clearAndSetSemantics { hideFromAccessibility() }
        } else {
            Modifier
        }
    Box(modifier, propagateMinConstraints = true) { content(slot.id) }
}
