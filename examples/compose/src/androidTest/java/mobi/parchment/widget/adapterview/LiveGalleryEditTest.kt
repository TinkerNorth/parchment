// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview

import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.compose.ui.unit.roundToIntRect
import androidx.core.graphics.get
import androidx.core.view.drawToBitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import mobi.parchment.compose.lazy.LazyParchmentCarousel
import mobi.parchment.compose.lazy.ParchmentCarouselOptions
import mobi.parchment.compose.lazy.ParchmentCarouselPreset
import mobi.parchment.compose.lazy.ParchmentState
import mobi.parchment.compose.lazy.items
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val FIRST_PRINT = 4_294_967_296L

@RunWith(AndroidJUnit4::class)
class LiveGalleryEditTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var host: View

    @Test
    fun aSemanticJumpAfterReorderingKeepsTheNewCardWhenTheCarouselShrinks() {
        val state = ParchmentState(initialFirstVisibleItemIndex = 6)
        var cards by mutableStateOf((0L..9L).toList())
        var width by mutableIntStateOf(288)
        compose.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalLayoutDirection provides LayoutDirection.Ltr,
            ) {
                LazyParchmentCarousel(
                    modifier = Modifier.requiredSize(width.dp, 96.dp).testTag("carousel"),
                    preset = ParchmentCarouselPreset.FULL_SCREEN,
                    state = state,
                    options = ParchmentCarouselOptions(itemMaskParallaxFactor = 0f),
                    overscrollEffect = null,
                ) {
                    items(cards, key = { it }) { Box(Modifier.fillMaxSize().testTag("card-$it")) }
                }
            }
        }
        assertCard(6, 288)
        val matcher = SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollToIndex)
        val strip = compose.onNode(matcher, useUnmergedTree = true).fetchSemanticsNode()
        val jump = checkNotNull(strip.config[SemanticsActions.ScrollToIndex].action)
        compose.runOnIdle {
            // Issue the command before the next frame can measure the reordered content.
            cards = cards.reversed()
            assertTrue(jump(7))
        }
        assertCard(2, 288)
        compose.runOnIdle {
            assertEquals(7 * 288L, state.scrollOffsetPixels)
            width = 96
        }
        assertCard(2, 96)
        compose.runOnIdle {
            assertEquals(7, state.firstVisibleItemIndex)
            assertEquals(7 * 96L, state.scrollOffsetPixels)
        }
    }

    private fun assertCard(
        id: Int,
        width: Int,
    ) {
        val strip = compose.onNodeWithTag("carousel", useUnmergedTree = true).fetchSemanticsNode()
        val card = compose.onNodeWithTag("card-$id", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
        assertEquals(IntSize(width, 96), card.size)
        assertEquals(strip.positionInRoot.round(), card.positionInRoot.round())
    }

    @Test
    fun replacingRatiosKeepsTheClippedPrintAndRevealsTheUpdatedNeighbor() {
        val original = Album(Photo("A", 1f, Color.Red), Photo("B", 2f, Color.Blue))
        val edited = Album(Photo("X", 0.5f, Color.Green), Photo("Y", 1f, Color.Magenta))
        val grid = AdaptiveMasonry(192, 4, original)
        compose.setContent {
            host = LocalView.current
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                grid.Content(Modifier.requiredSize(192.dp, 256.dp).testTag("album"))
            }
        }
        compose.runOnIdle { grid.jump(0, -16) }
        assertOriginal()
        compose.runOnIdle { grid.submit(edited, 0) }
        assertPrint(FIRST_PRINT, "X", -16, 368, Color.Green)
        compose.runOnIdle {
            assertEquals(16L, grid.scroll.offset)
            grid.jump(1, -16)
        }
        assertPrint(FIRST_PRINT + 1, "Y", -16, 176, Color.Magenta)
        assertPrint(FIRST_PRINT + 2, "C", 180, 372, Color.Yellow)
        compose.runOnIdle {
            assertEquals(404L, grid.scroll.offset)
            grid.jump(0, -16)
        }
        assertPrint(FIRST_PRINT, "X", -16, 368, Color.Green)
        compose.runOnIdle { grid.submit(original, 0) }
        assertOriginal()
    }

    private fun assertOriginal() {
        assertPrint(FIRST_PRINT, "A", -16, 176, Color.Red)
        assertPrint(FIRST_PRINT + 1, "B", 180, 276, Color.Blue)
    }

    private fun assertPrint(
        key: Long,
        caption: String,
        top: Int,
        bottom: Int,
        color: Color,
    ) {
        val album = compose.onNodeWithTag("album").fetchSemanticsNode()
        val origin = album.positionInRoot.round()
        val card = compose.onNodeWithTag(key.toString()).assertTextEquals(caption).fetchSemanticsNode()
        val artwork = IntRect(0, top, 192, bottom).translate(origin)
        val clip = artwork.intersect(IntRect(origin, IntSize(192, 256)))
        assertEquals(caption, artwork, IntRect(card.positionInRoot.round(), card.size))
        assertEquals(caption, clip, card.boundsInRoot.roundToIntRect())
        compose.runOnIdle {
            val image = host.drawToBitmap()
            assertEquals(caption, color.toArgb(), image[clip.left + 8, clip.top])
            assertEquals(caption, color.toArgb(), image[clip.left + 8, clip.bottom - 1])
        }
    }

    private data class Photo(
        val caption: String,
        val ratio: Float,
        val fill: Color,
    )

    private class Album(
        first: Photo,
        second: Photo,
    ) : MasonryItems {
        private val photos = listOf(first, second, Photo("C", 1f, Color.Yellow))
        override val itemCount = photos.size

        override fun idAt(position: Int) = FIRST_PRINT + position

        override fun positionForStableId(id: Long) = photos.indices.indexOfFirst { idAt(it) == id }

        override fun getItemAspectRatio(position: Int) = photos[position].ratio

        @Composable
        override fun Item(
            index: Int,
            key: Any,
        ) {
            val photo = photos[index]
            val card =
                Modifier
                    .semantics(mergeDescendants = true) { testTag = key.toString() }
                    .fillMaxSize()
                    .background(photo.fill)
            Box(card, contentAlignment = Alignment.Center) { BasicText(photo.caption) }
        }
    }
}
