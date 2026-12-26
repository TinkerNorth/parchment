// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import mobi.parchment.compose.ShelfConsumerActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NativeMotionAndMorphTest {
    @get:Rule
    val activity = ActivityScenarioRule(ShelfConsumerActivity::class.java)

    @Test
    fun circularPagerDepthBackdropCoverFlowAndMorphContainerRenderAndSwitchModes() {
        activity.scenario.onActivity { screen ->
            val pagerState = ParchmentState()
            val morphState = ParchmentState()
            val modeState = mutableStateOf(ParchmentMorphMode.LIST)
            val backState = ParchmentBackReturnState()
            val host =
                mountCompose(screen, 320, 480) {
                    StageTenShowcase(
                        pagerState = pagerState,
                        morphState = morphState,
                        mode = modeState.value,
                        backState = backState,
                    )
                }

            val root = findRootForTest(host).semanticsOwner.unmergedRootSemanticsNode
            val pagerNode = findNodeByTag(root, "pager")
            val collection = pagerNode.config[SemanticsProperties.CollectionInfo]
            assertEquals(5, collection.columnCount)
            assertEquals(5, pagerState.layoutInfo.totalItemsCount)
            assertTrue(pagerState.layoutInfo.visibleItemsInfo.isNotEmpty())

            modeState.value = ParchmentMorphMode.GRID
            host.measure(
                MeasureSpec.makeMeasureSpec(320, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(480, MeasureSpec.EXACTLY),
            )
            host.layout(0, 0, 320, 480)
            assertTrue(morphState.layoutInfo.visibleItemsInfo.isNotEmpty())
        }
    }

    @Test
    fun stageTenSurfacesRenderSafelyInPreviewInspectionMode() {
        activity.scenario.onActivity { screen ->
            val view = ComposeView(screen)
            view.setContent {
                CompositionLocalProvider(LocalInspectionMode provides true) {
                    val pagerState = rememberParchmentState()
                    val morphState = rememberParchmentState()
                    val backState = rememberParchmentBackReturnState()
                    StageTenShowcase(
                        pagerState = pagerState,
                        morphState = morphState,
                        mode = ParchmentMorphMode.LIST,
                        backState = backState,
                    )
                }
            }
            screen.setContentView(view, ViewGroup.LayoutParams(320, 480))
            view.measure(
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
            )
            view.layout(0, 0, view.measuredWidth, view.measuredHeight)
            assertTrue(view.measuredWidth > 0)
            assertTrue(view.measuredHeight > 0)
        }
    }

    @Composable
    private fun StageTenShowcase(
        pagerState: ParchmentState,
        morphState: ParchmentState,
        mode: ParchmentMorphMode,
        backState: ParchmentBackReturnState,
    ) {
        val targetRect = Rect(20f, 20f, 120f, 120f)
        Column(Modifier.fillMaxSize().parchmentBackReturnTransition(backState, targetRect)) {
            PagerBackdropShowcase(pagerState)
            MorphModeShowcase(mode, morphState)
        }
    }

    @Composable
    private fun PagerBackdropShowcase(pagerState: ParchmentState) {
        val layers =
            ParchmentDepthLayerList.of(
                ParchmentDepthLayer(0f),
                ParchmentDepthLayer(0.25f),
                ParchmentDepthLayer(0.5f),
            )
        val coverFlow = ParchmentMotionPresets.coverFlow()
        Box(Modifier.fillMaxWidth().height(180.dp)) {
            ParchmentDepthBackdrop(
                state = pagerState,
                layers = layers,
                modifier = Modifier.fillMaxSize(),
            ) { _ ->
                Box(Modifier.fillMaxSize())
            }
            LazyParchmentPager(
                modifier = Modifier.fillMaxSize().testTag("pager"),
                state = pagerState,
                circular = true,
            ) {
                items(5, key = { it.toLong() + 1L }) { index ->
                    Box(
                        Modifier
                            .fillMaxSize()
                            .parchmentCardTransform(pagerState, index, coverFlow)
                            .parchmentImageParallax(pagerState, index),
                    )
                }
            }
        }
    }

    @Composable
    private fun MorphModeShowcase(
        mode: ParchmentMorphMode,
        morphState: ParchmentState,
    ) {
        ParchmentMorphContainer(
            mode = mode,
            state = morphState,
            modifier = Modifier.fillMaxWidth().height(200.dp),
        ) { activeMode ->
            if (activeMode == ParchmentMorphMode.LIST) {
                LazyParchmentList(
                    modifier = Modifier.fillMaxSize(),
                    state = morphState,
                    overscrollEffect = null,
                ) {
                    items(10, key = { it.toLong() + 100L }) { _ ->
                        Box(Modifier.fillMaxWidth().height(40.dp).animateMorphBounds())
                    }
                }
            } else {
                LazyParchmentGrid(
                    columns = ParchmentGridCells.Fixed(2),
                    modifier = Modifier.fillMaxSize(),
                    state = morphState,
                    overscrollEffect = null,
                ) {
                    items(10, key = { it.toLong() + 100L }) { _ ->
                        Box(Modifier.fillMaxWidth().height(40.dp).animateMorphBounds())
                    }
                }
            }
        }
    }

    private fun mountCompose(
        screen: ShelfConsumerActivity,
        width: Int,
        height: Int,
        content: @Composable () -> Unit,
    ): ComposeView {
        val view = ComposeView(screen)
        view.setContent(content)
        screen.setContentView(view, ViewGroup.LayoutParams(width, height))
        view.measure(
            MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, width, height)
        return view
    }

    private fun findRootForTest(view: View): RootForTest {
        if (view is RootForTest) return view
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                val child = view.getChildAt(index)
                val found = runCatching { findRootForTest(child) }.getOrNull()
                if (found != null) return found
            }
        }
        error("No RootForTest found under $view")
    }

    private fun findNodeByTag(
        node: SemanticsNode,
        tag: String,
    ): SemanticsNode {
        if (node.config.contains(SemanticsProperties.TestTag) &&
            node.config[SemanticsProperties.TestTag] == tag
        ) {
            return node
        }
        for (child in node.children) {
            val found = runCatching { findNodeByTag(child, tag) }.getOrNull()
            if (found != null) return found
        }
        error("No semantics node with tag $tag")
    }
}
