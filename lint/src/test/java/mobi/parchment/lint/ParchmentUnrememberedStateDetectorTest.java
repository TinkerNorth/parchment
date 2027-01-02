// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.lint;

import static com.android.tools.lint.checks.infrastructure.TestFiles.kotlin;

import org.junit.Test;

/** Detector tests for {@link ParchmentUnrememberedStateDetector} across Kotlin 1.9 and 2.0. */
public final class ParchmentUnrememberedStateDetectorTest {

    @Test
    public void unrememberedStateFlagsDirectStatePatternAndControllerAllocations() {
        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                LintTestStubs.COMPOSE_STUBS,
                                LintTestStubs.UI_STUBS,
                                LintTestStubs.LAYOUT_STUBS,
                                LintTestStubs.SHELF_STORE_STUB,
                                LintTestStubs.PARCHMENT_COMPOSE_STUBS,
                                LintTestStubs.PARCHMENT_NATIVE_STUBS,
                                kotlin(
                                        "package sample\n"
                                                + "import androidx.compose.foundation.layout"
                                                + ".Column\n"
                                                + "import androidx.compose.runtime.Composable\n"
                                                + "import mobi.parchment.compose"
                                                + ".ParchmentListController\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".ParchmentPattern\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".ParchmentSelectionState\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".ParchmentState\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".parchmentPattern\n"
                                                + "import mobi.parchment.widget.adapterview"
                                                + ".ShelfStateStore\n"
                                                + "@Composable\n"
                                                + "fun BadStates() {\n"
                                                + "    val state = ParchmentState()\n"
                                                + "    val store = ShelfStateStore()\n"
                                                + "    val selection ="
                                                + " ParchmentSelectionState()\n"
                                                + "    val controller ="
                                                + " ParchmentListController(store)\n"
                                                + "    Column {\n"
                                                + "        val p1 ="
                                                + " ParchmentPattern(emptyList())\n"
                                                + "        val p2 ="
                                                + " ParchmentPattern.vertical(emptyList())\n"
                                                + "        val p3 = parchmentPattern {}\n"
                                                + "    }\n"
                                                + "}\n"))
                        .issues(ParchmentUnrememberedStateDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectWarningCount(7));
    }

    @Test
    public void unrememberedStateAllowsRememberedHoistedAndNonComposableLambdas() {
        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                LintTestStubs.COMPOSE_STUBS,
                                LintTestStubs.UI_STUBS,
                                LintTestStubs.LAYOUT_STUBS,
                                LintTestStubs.SHELF_STORE_STUB,
                                LintTestStubs.PARCHMENT_COMPOSE_STUBS,
                                LintTestStubs.PARCHMENT_NATIVE_STUBS,
                                kotlin(
                                        "package sample\n"
                                                + "import androidx.compose.foundation.layout"
                                                + ".Button\n"
                                                + "import androidx.compose.runtime.Composable\n"
                                                + "import androidx.compose.runtime"
                                                + ".DisposableEffect\n"
                                                + "import androidx.compose.runtime"
                                                + ".LaunchedEffect\n"
                                                + "import androidx.compose.runtime.remember\n"
                                                + "import androidx.compose.runtime"
                                                + ".rememberSaveable\n"
                                                + "import mobi.parchment.compose"
                                                + ".ParchmentListController\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".ParchmentPattern\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".ParchmentSelectionState\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".ParchmentState\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".parchmentPattern\n"
                                                + "import mobi.parchment.widget.adapterview"
                                                + ".ShelfStateStore\n"
                                                + "fun outsideHelper(): ParchmentState ="
                                                + " ParchmentState()\n"
                                                + "@Composable\n"
                                                + "fun GoodStates(cache: MutableMap<Long,"
                                                + " ParchmentState>) {\n"
                                                + "    val state = rememberSaveable {"
                                                + " ParchmentState() }\n"
                                                + "    val store = rememberSaveable {"
                                                + " ShelfStateStore() }\n"
                                                + "    val sel = remember {"
                                                + " ParchmentSelectionState() }\n"
                                                + "    val ctrl = remember(store) {"
                                                + " ParchmentListController(store) }\n"
                                                + "    val pat = remember { parchmentPattern {}"
                                                + " }\n"
                                                + "    val cached = cache.getOrPut(1L) {"
                                                + " ParchmentState() }\n"
                                                + "    LaunchedEffect(Unit) { ParchmentState()"
                                                + " }\n"
                                                + "    DisposableEffect(Unit) {\n"
                                                + "        ShelfStateStore()\n"
                                                + "        onDispose {}\n"
                                                + "    }\n"
                                                + "    Button(onClick = {"
                                                + " ParchmentPattern(emptyList()) }) {}\n"
                                                + "}\n"))
                        .issues(ParchmentUnrememberedStateDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectClean());
    }

    @Test
    public void unrememberedStateFlagsAllComposeNativeStatesTrackersControllersAndContainers() {
        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                LintTestStubs.COMPOSE_STUBS,
                                LintTestStubs.UI_STUBS,
                                LintTestStubs.LAYOUT_STUBS,
                                LintTestStubs.PARCHMENT_NATIVE_STUBS,
                                kotlin(
                                        "package sample\n"
                                                + "import androidx.compose.runtime.Composable\n"
                                                + "import androidx.compose.runtime.remember\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".ParchmentAccordionState\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".ParchmentAutoPlayController\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".ParchmentBackReturnState\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".ParchmentCardDeckState\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".ParchmentChromeScrollState\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".ParchmentCrossCollectionDragState\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".ParchmentDepthBackdrop\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".ParchmentDragHost\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".ParchmentHapticDetentController\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".ParchmentItemGestureState\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".ParchmentMorphContainer\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".ParchmentPinchZoomState\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".ParchmentPlaybackFocusState\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".ParchmentViewabilityTracker\n"
                                                + "@Composable\n"
                                                + "fun BadComposeNativeStates() {\n"
                                                + "    val deck = ParchmentCardDeckState()\n"
                                                + "    val accordion ="
                                                + " ParchmentAccordionState()\n"
                                                + "    val backReturn ="
                                                + " ParchmentBackReturnState()\n"
                                                + "    val chrome ="
                                                + " ParchmentChromeScrollState()\n"
                                                + "    val drag ="
                                                + " ParchmentCrossCollectionDragState()\n"
                                                + "    ParchmentMorphContainer {\n"
                                                + "        val gesture ="
                                                + " ParchmentItemGestureState()\n"
                                                + "        val zoom ="
                                                + " ParchmentPinchZoomState()\n"
                                                + "    }\n"
                                                + "    ParchmentDepthBackdrop {\n"
                                                + "        val playback ="
                                                + " ParchmentPlaybackFocusState()\n"
                                                + "        val viewability ="
                                                + " ParchmentViewabilityTracker()\n"
                                                + "    }\n"
                                                + "    ParchmentDragHost {\n"
                                                + "        val autoPlay ="
                                                + " ParchmentAutoPlayController()\n"
                                                + "        val haptic ="
                                                + " ParchmentHapticDetentController()\n"
                                                + "    }\n"
                                                + "}\n"
                                                + "@Composable\n"
                                                + "fun GoodComposeNativeStates() {\n"
                                                + "    val deck = remember {"
                                                + " ParchmentCardDeckState() }\n"
                                                + "    val accordion = remember {"
                                                + " ParchmentAccordionState() }\n"
                                                + "    val backReturn = remember {"
                                                + " ParchmentBackReturnState() }\n"
                                                + "    val chrome = remember {"
                                                + " ParchmentChromeScrollState() }\n"
                                                + "    val drag = remember {"
                                                + " ParchmentCrossCollectionDragState() }\n"
                                                + "    val gesture = remember {"
                                                + " ParchmentItemGestureState() }\n"
                                                + "    val zoom = remember {"
                                                + " ParchmentPinchZoomState() }\n"
                                                + "    val playback = remember {"
                                                + " ParchmentPlaybackFocusState() }\n"
                                                + "    val viewability = remember {"
                                                + " ParchmentViewabilityTracker() }\n"
                                                + "    val autoPlay = remember {"
                                                + " ParchmentAutoPlayController() }\n"
                                                + "    val haptic = remember {"
                                                + " ParchmentHapticDetentController() }\n"
                                                + "}\n"))
                        .issues(ParchmentUnrememberedStateDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectWarningCount(11));
    }

    @Test
    public void unrememberedStateCoversStickyHeaderState() {
        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                LintTestStubs.COMPOSE_STUBS,
                                LintTestStubs.UI_STUBS,
                                LintTestStubs.LAYOUT_STUBS,
                                LintTestStubs.PARCHMENT_NATIVE_STUBS,
                                kotlin(
                                        "package sample\n"
                                                + "import androidx.compose.runtime.Composable\n"
                                                + "import androidx.compose.runtime.remember\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".StickyHeaderState\n"
                                                + "@Composable\n"
                                                + "fun BadStickyState() {\n"
                                                + "    val sticky = StickyHeaderState(1L, 0,"
                                                + " 0f)\n"
                                                + "    sticky.hashCode()\n"
                                                + "}\n"
                                                + "@Composable\n"
                                                + "fun GoodStickyState() {\n"
                                                + "    val sticky = remember {"
                                                + " StickyHeaderState(1L, 0, 0f) }\n"
                                                + "    sticky.hashCode()\n"
                                                + "}\n"))
                        .issues(ParchmentUnrememberedStateDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectWarningCount(1));
    }
}
