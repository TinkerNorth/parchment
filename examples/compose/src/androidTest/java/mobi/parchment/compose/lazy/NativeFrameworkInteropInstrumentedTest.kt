// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import mobi.parchment.compose.lazy.interop.MaterialScrollCase
import mobi.parchment.compose.lazy.interop.verifyAppBarFling
import mobi.parchment.compose.lazy.interop.verifyBackReturn
import mobi.parchment.compose.lazy.interop.verifyPullToRefresh
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NativeFrameworkInteropInstrumentedTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun pullPastTheTopRefreshesOnlyOnce() {
        compose.verifyPullToRefresh(reverse = false)
    }

    @Test
    fun reversedListAtItsLogicalStartDoesNotRefresh() {
        compose.verifyPullToRefresh(reverse = true)
    }

    @Test
    fun listSnapReleasesVelocityIntoMaterialAppBar() {
        compose.verifyAppBarFling(MaterialScrollCase.LIST)
    }

    @Test
    fun carouselSnapReleasesVelocityIntoMaterialAppBar() {
        compose.verifyAppBarFling(MaterialScrollCase.CAROUSEL)
    }

    @Test
    fun predictiveBackScrubsCancelsAndRetriesInRootCoordinates() {
        compose.verifyBackReturn()
    }
}
