// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import mobi.parchment.showcase.data.COASTAL_CANVAS_HEX
import mobi.parchment.showcase.domain.FeedLoadState
import mobi.parchment.showcase.domain.ShowcaseEngine
import mobi.parchment.showcase.domain.ShowcaseScreen
import mobi.parchment.showcase.ui.shell.ShowcaseAppRoot

private const val LARGE_FONT_SCALE: Float = 2f

@Preview(name = "Coastal Home", showBackground = true, backgroundColor = COASTAL_CANVAS_HEX)
@Composable
internal fun ShowcaseHomePreview() {
    ShowcaseAppRoot(
        initialScreen = ShowcaseScreen.HOME,
        initialEngine = ShowcaseEngine.PARCHMENT_NATIVE,
        initialLoadState = FeedLoadState.READY,
    )
}

@Preview(name = "Showcase Controls Open", showBackground = true, backgroundColor = COASTAL_CANVAS_HEX)
@Composable
internal fun ShowcaseInitialPreview() {
    ShowcaseAppRoot(
        initialScreen = ShowcaseScreen.G1_SOCIAL,
        initialEngine = ShowcaseEngine.PARCHMENT_NATIVE,
        initialLoadState = FeedLoadState.READY,
        initialControlsOpen = true,
    )
}

@Preview(name = "Showcase Empty", showBackground = true, backgroundColor = COASTAL_CANVAS_HEX)
@Composable
internal fun ShowcaseEmptyPreview() {
    ShowcaseAppRoot(
        initialScreen = ShowcaseScreen.G2_PHOTOS,
        initialEngine = ShowcaseEngine.PARCHMENT_NATIVE,
        initialLoadState = FeedLoadState.EMPTY,
    )
}

@Preview(name = "Showcase Error", showBackground = true, backgroundColor = COASTAL_CANVAS_HEX)
@Composable
internal fun ShowcaseErrorPreview() {
    ShowcaseAppRoot(
        initialScreen = ShowcaseScreen.G5_MEDIA,
        initialEngine = ShowcaseEngine.PARCHMENT_NATIVE,
        initialLoadState = FeedLoadState.ERROR,
    )
}

@Preview(
    name = "Showcase Large Text",
    showBackground = true,
    backgroundColor = COASTAL_CANVAS_HEX,
    fontScale = LARGE_FONT_SCALE,
)
@Composable
internal fun ShowcaseLargeTextPreview() {
    ShowcaseAppRoot(
        initialScreen = ShowcaseScreen.HOME,
        initialEngine = ShowcaseEngine.PARCHMENT_NATIVE,
        initialLoadState = FeedLoadState.READY,
    )
}
