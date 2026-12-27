// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.showcase

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview

private const val LARGE_FONT_SCALE: Float = 2f

@Preview(name = "Showcase Initial", showBackground = true)
@Composable
internal fun ShowcaseInitialPreview() {
    ShowcaseAppRoot(
        initialScreen = ShowcaseScreen.G1_SOCIAL,
        initialEngine = ShowcaseEngine.PARCHMENT_NATIVE,
        initialLoadState = FeedLoadState.READY,
    )
}

@Preview(name = "Showcase Empty", showBackground = true)
@Composable
internal fun ShowcaseEmptyPreview() {
    ShowcaseAppRoot(
        initialScreen = ShowcaseScreen.G2_PHOTOS,
        initialEngine = ShowcaseEngine.PARCHMENT_NATIVE,
        initialLoadState = FeedLoadState.EMPTY,
    )
}

@Preview(name = "Showcase Error", showBackground = true)
@Composable
internal fun ShowcaseErrorPreview() {
    ShowcaseAppRoot(
        initialScreen = ShowcaseScreen.G5_MEDIA,
        initialEngine = ShowcaseEngine.PARCHMENT_NATIVE,
        initialLoadState = FeedLoadState.ERROR,
    )
}

@Preview(name = "Showcase Large Text", showBackground = true, fontScale = LARGE_FONT_SCALE)
@Composable
internal fun ShowcaseLargeTextPreview() {
    ShowcaseAppRoot(
        initialScreen = ShowcaseScreen.G3_PUBLICATION,
        initialEngine = ShowcaseEngine.PARCHMENT_NATIVE,
        initialLoadState = FeedLoadState.READY,
    )
}
