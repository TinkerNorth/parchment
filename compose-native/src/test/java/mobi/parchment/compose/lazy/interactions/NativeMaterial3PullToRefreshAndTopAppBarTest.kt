// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy.interactions

import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.v2.createComposeRule
import mobi.parchment.compose.lazy.interop.MaterialScrollCase
import mobi.parchment.compose.lazy.interop.verifyAppBarFling
import mobi.parchment.compose.lazy.interop.verifyPullToRefresh
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35, 36])
public class NativeMaterial3PullToRefreshAndTopAppBarTest {
    @get:Rule
    public val compose: ComposeContentTestRule = createComposeRule()

    @Test
    public fun pullingPastTheLeadingEdgeRefreshesOnlyOnce() {
        compose.verifyPullToRefresh(reverse = false)
    }

    @Test
    public fun reverseListConsumesDownwardTravelAtItsLogicalStart() {
        compose.verifyPullToRefresh(reverse = true)
    }

    @Test
    public fun listSnapHandsImpactVelocityToExitUntilCollapsed() {
        compose.verifyAppBarFling(MaterialScrollCase.LIST)
    }

    @Test
    public fun gridDefaultFlingExpandsEnterAlways() {
        compose.verifyAppBarFling(MaterialScrollCase.GRID)
    }

    @Test
    public fun patternSnapHandsImpactVelocityToExitUntilCollapsed() {
        compose.verifyAppBarFling(MaterialScrollCase.PATTERN)
    }

    @Test
    public fun verticalCarouselFocalSnapHandsImpactVelocityToExitUntilCollapsed() {
        compose.verifyAppBarFling(MaterialScrollCase.CAROUSEL)
    }
}
