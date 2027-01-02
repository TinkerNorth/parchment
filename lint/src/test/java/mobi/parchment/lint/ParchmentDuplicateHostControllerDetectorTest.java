// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.lint;

import static com.android.tools.lint.checks.infrastructure.TestFiles.java;
import static com.android.tools.lint.checks.infrastructure.TestFiles.kotlin;

import org.junit.Test;

/**
 * Detector tests for {@link ParchmentDuplicateHostControllerDetector} across Kotlin 1.9 and 2.0.
 */
public final class ParchmentDuplicateHostControllerDetectorTest {

    @Test
    public void
            duplicateHostControllerFlagsSharedControllerAcrossComposableContainersAndBranches() {
        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                LintTestStubs.ADAPTER_STUBS,
                                LintTestStubs.COMPOSE_STUBS,
                                LintTestStubs.UI_STUBS,
                                LintTestStubs.LAYOUT_STUBS,
                                LintTestStubs.SHELF_STORE_STUB,
                                LintTestStubs.PARCHMENT_COMPOSE_STUBS,
                                LintTestStubs.PARCHMENT_NATIVE_STUBS,
                                kotlin(
                                        "package sample\n"
                                                + "import android.widget.Adapter\n"
                                                + "import androidx.compose.foundation.layout"
                                                + ".Box\n"
                                                + "import androidx.compose.foundation.layout"
                                                + ".BoxWithConstraints\n"
                                                + "import androidx.compose.foundation.layout"
                                                + ".Card\n"
                                                + "import androidx.compose.foundation.layout"
                                                + ".Column\n"
                                                + "import androidx.compose.foundation.layout"
                                                + ".Scaffold\n"
                                                + "import androidx.compose.foundation.layout"
                                                + ".Surface\n"
                                                + "import androidx.compose.runtime.Composable\n"
                                                + "import androidx.compose.runtime"
                                                + ".CompositionLocalProvider\n"
                                                + "import mobi.parchment.compose"
                                                + ".ParchmentList\n"
                                                + "import mobi.parchment.compose"
                                                + ".ParchmentListController\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".LazyParchmentGrid\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".LazyParchmentList\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".ParchmentState\n"
                                                + "@Composable\n"
                                                + "fun CustomPane(content: @Composable () ->"
                                                + " Unit) { content() }\n"
                                                + "@Composable\n"
                                                + "fun BadSharing(\n"
                                                + "    adapter: Adapter,\n"
                                                + "    c1: ParchmentListController,\n"
                                                + "    c2: ParchmentListController,\n"
                                                + "    c3: ParchmentListController,\n"
                                                + "    state: ParchmentState,\n"
                                                + "    show: Boolean,\n"
                                                + ") {\n"
                                                + "    Column {\n"
                                                + "        Surface { ParchmentList(1L,"
                                                + " adapter, c1) }\n"
                                                + "        Card { CustomPane { ParchmentList("
                                                + "2L, adapter, c1) } }\n"
                                                + "        Scaffold {\n"
                                                + "            CompositionLocalProvider(Unit)"
                                                + " {\n"
                                                + "                BoxWithConstraints {\n"
                                                + "                    ParchmentList(3L,"
                                                + " adapter, c2)\n"
                                                + "                }\n"
                                                + "            }\n"
                                                + "            Box { ParchmentList(4L, adapter,"
                                                + " c2) }\n"
                                                + "        }\n"
                                                + "        ParchmentList(5L, adapter, c3)\n"
                                                + "        if (show) {\n"
                                                + "            ParchmentList(6L, adapter,"
                                                + " c3)\n"
                                                + "        }\n"
                                                + "        LazyParchmentList(state = state)\n"
                                                + "        LazyParchmentGrid(state = state)\n"
                                                + "    }\n"
                                                + "}\n"))
                        .issues(ParchmentDuplicateHostControllerDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectErrorCount(4));
    }

    @Test
    public void
            duplicateHostControllerAllowsDistinctExclusiveBranchesShelfStoreAndAdapterNamedController() {
        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                LintTestStubs.ADAPTER_STUBS,
                                LintTestStubs.BASE_ADAPTER_STUBS,
                                LintTestStubs.COMPOSE_STUBS,
                                LintTestStubs.UI_STUBS,
                                LintTestStubs.LAYOUT_STUBS,
                                LintTestStubs.SHELF_STORE_STUB,
                                LintTestStubs.PARCHMENT_COMPOSE_STUBS,
                                LintTestStubs.PARCHMENT_NATIVE_STUBS,
                                kotlin(
                                        "package sample\n"
                                                + "import android.widget.BaseAdapter\n"
                                                + "import androidx.compose.foundation.layout"
                                                + ".Column\n"
                                                + "import androidx.compose.runtime.Composable\n"
                                                + "import mobi.parchment.compose"
                                                + ".ParchmentList\n"
                                                + "import mobi.parchment.compose"
                                                + ".ParchmentListController\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".LazyParchmentGrid\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".LazyParchmentList\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".ParchmentState\n"
                                                + "import mobi.parchment.widget.adapterview"
                                                + ".ShelfStateStore\n"
                                                + "class FeedController : BaseAdapter()\n"
                                                + "@Composable\n"
                                                + "fun GoodSharing(\n"
                                                + "    feedController: FeedController,\n"
                                                + "    store: ShelfStateStore,\n"
                                                + "    first: ParchmentListController,\n"
                                                + "    second: ParchmentListController,\n"
                                                + "    state: ParchmentState,\n"
                                                + "    asGrid: Boolean,\n"
                                                + ") {\n"
                                                + "    Column {\n"
                                                + "        ParchmentList(1L, feedController,"
                                                + " store)\n"
                                                + "        ParchmentList(2L, feedController,"
                                                + " store)\n"
                                                + "        ParchmentList(3L, feedController,"
                                                + " first)\n"
                                                + "        ParchmentList(4L, feedController,"
                                                + " second)\n"
                                                + "        if (asGrid) {\n"
                                                + "            LazyParchmentGrid(state ="
                                                + " state)\n"
                                                + "        } else {\n"
                                                + "            LazyParchmentList(state ="
                                                + " state)\n"
                                                + "        }\n"
                                                + "    }\n"
                                                + "}\n"
                                                + "fun setContent(body: @Composable () -> Unit)"
                                                + " {}\n"
                                                + "fun goodSequentialCompositions(state:"
                                                + " ParchmentState) {\n"
                                                + "    setContent { LazyParchmentList(state ="
                                                + " state) }\n"
                                                + "    setContent { LazyParchmentGrid(state ="
                                                + " state) }\n"
                                                + "}\n"))
                        .issues(ParchmentDuplicateHostControllerDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectClean());
    }

    @Test
    public void duplicateHostControllerCoversLazyParchmentCardDeckAndNewContainers() {
        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                LintTestStubs.COMPOSE_STUBS,
                                LintTestStubs.UI_STUBS,
                                LintTestStubs.LAYOUT_STUBS,
                                LintTestStubs.PARCHMENT_NATIVE_STUBS,
                                kotlin(
                                        "package sample\n"
                                                + "import androidx.compose.runtime.Composable\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".LazyParchmentCardDeck\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".ParchmentCardDeckState\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".ParchmentDepthBackdrop\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".ParchmentDragHost\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".ParchmentMorphContainer\n"
                                                + "@Composable\n"
                                                + "fun BadDeckSharing(deck:"
                                                + " ParchmentCardDeckState) {\n"
                                                + "    ParchmentMorphContainer {\n"
                                                + "        ParchmentDepthBackdrop {\n"
                                                + "            LazyParchmentCardDeck(state ="
                                                + " deck)\n"
                                                + "        }\n"
                                                + "        ParchmentDragHost {\n"
                                                + "            LazyParchmentCardDeck(state ="
                                                + " deck)\n"
                                                + "        }\n"
                                                + "    }\n"
                                                + "}\n"
                                                + "@Composable\n"
                                                + "fun GoodDeckBranches(deck:"
                                                + " ParchmentCardDeckState, flip: Boolean) {\n"
                                                + "    if (flip) {\n"
                                                + "        LazyParchmentCardDeck(state ="
                                                + " deck)\n"
                                                + "    } else {\n"
                                                + "        LazyParchmentCardDeck(state ="
                                                + " deck)\n"
                                                + "    }\n"
                                                + "}\n"))
                        .issues(ParchmentDuplicateHostControllerDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectErrorCount(1));
    }

    @Test
    public void duplicateHostControllerFlagsHoistedControllerReusedInForAndWhileLoops() {
        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                LintTestStubs.ADAPTER_STUBS,
                                LintTestStubs.COMPOSE_STUBS,
                                LintTestStubs.UI_STUBS,
                                LintTestStubs.LAYOUT_STUBS,
                                LintTestStubs.SHELF_STORE_STUB,
                                LintTestStubs.PARCHMENT_COMPOSE_STUBS,
                                LintTestStubs.PARCHMENT_NATIVE_STUBS,
                                kotlin(
                                        "package sample\n"
                                                + "import android.widget.Adapter\n"
                                                + "import androidx.compose.runtime.Composable\n"
                                                + "import androidx.compose.runtime.remember\n"
                                                + "import mobi.parchment.compose"
                                                + ".ParchmentList\n"
                                                + "import mobi.parchment.compose"
                                                + ".ParchmentListController\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".LazyParchmentList\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".ParchmentState\n"
                                                + "import mobi.parchment.widget.adapterview"
                                                + ".ShelfStateStore\n"
                                                + "class FeedItem(val id: Long, val state:"
                                                + " ParchmentState, val selected: Boolean)\n"
                                                + "@Composable\n"
                                                + "fun BadLoops(\n"
                                                + "    adapter: Adapter,\n"
                                                + "    hoistedController:"
                                                + " ParchmentListController,\n"
                                                + "    hoistedState: ParchmentState,\n"
                                                + ") {\n"
                                                + "    for (i in 0..2) {\n"
                                                + "        ParchmentList(i.toLong(), adapter,"
                                                + " hoistedController)\n"
                                                + "    }\n"
                                                + "    var idx = 0\n"
                                                + "    while (idx < 3) {\n"
                                                + "        LazyParchmentList(state ="
                                                + " hoistedState)\n"
                                                + "        idx++\n"
                                                + "    }\n"
                                                + "}\n"
                                                + "@Composable\n"
                                                + "fun GoodLoops(\n"
                                                + "    adapter: Adapter,\n"
                                                + "    store: ShelfStateStore,\n"
                                                + "    feeds: List<FeedItem>,\n"
                                                + "    singleSelectedState: ParchmentState,\n"
                                                + ") {\n"
                                                + "    for (feed in feeds) {\n"
                                                + "        LazyParchmentList(state ="
                                                + " feed.state)\n"
                                                + "    }\n"
                                                + "    for (i in 0..2) {\n"
                                                + "        val localState = remember {"
                                                + " ParchmentState() }\n"
                                                + "        LazyParchmentList(state ="
                                                + " localState)\n"
                                                + "        ParchmentList(i.toLong(), adapter,"
                                                + " store)\n"
                                                + "    }\n"
                                                + "    for (feed in feeds) {\n"
                                                + "        if (feed.selected) {\n"
                                                + "            LazyParchmentList(state ="
                                                + " singleSelectedState)\n"
                                                + "            break\n"
                                                + "        }\n"
                                                + "    }\n"
                                                + "}\n"))
                        .issues(ParchmentDuplicateHostControllerDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectErrorCount(2));
    }

    @Test
    public void duplicateHostControllerCoversDoWhileJavaForWhenBranchesAndUnresolvedArgs() {
        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                LintTestStubs.ADAPTER_STUBS,
                                LintTestStubs.COMPOSE_STUBS,
                                LintTestStubs.UI_STUBS,
                                LintTestStubs.LAYOUT_STUBS,
                                LintTestStubs.SHELF_STORE_STUB,
                                LintTestStubs.PARCHMENT_COMPOSE_STUBS,
                                LintTestStubs.PARCHMENT_NATIVE_STUBS,
                                kotlin(
                                        "package sample\n"
                                                + "import android.widget.Adapter\n"
                                                + "import androidx.compose.foundation.layout"
                                                + ".Button\n"
                                                + "import androidx.compose.runtime.Composable\n"
                                                + "import androidx.compose.runtime.remember\n"
                                                + "import mobi.parchment.compose.ParchmentList\n"
                                                + "import mobi.parchment.compose"
                                                + ".ParchmentListController\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".LazyParchmentGrid\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".LazyParchmentList\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".ParchmentState\n"
                                                + "class Holder(val controller:"
                                                + " ParchmentListController)\n"
                                                + "class Screen(private val ctrl:"
                                                + " ParchmentListController) {\n"
                                                + "    @Composable\n"
                                                + "    fun BadAndGood(\n"
                                                + "        adapter: Adapter,\n"
                                                + "        holder: Holder,\n"
                                                + "        s1: ParchmentState,\n"
                                                + "        s2: ParchmentState,\n"
                                                + "        s3: ParchmentState,\n"
                                                + "        mode: Int,\n"
                                                + "    ) {\n"
                                                + "        // do-while hoisted state -> flag\n"
                                                + "        var n = 0\n"
                                                + "        do {\n"
                                                + "            LazyParchmentList(state = s1)\n"
                                                + "            n++\n"
                                                + "        } while (n < 2)\n"
                                                + "        // nested loops: outer local reused in"
                                                + " inner loop -> flag\n"
                                                + "        for (i in 0..1) {\n"
                                                + "            val outer = remember {"
                                                + " ParchmentState() }\n"
                                                + "            for (j in 0..1) {\n"
                                                + "                LazyParchmentList(state ="
                                                + " outer)\n"
                                                + "            }\n"
                                                + "        }\n"
                                                + "        // when exclusive vs post-when reuse\n"
                                                + "        when (mode) {\n"
                                                + "            0 -> LazyParchmentList(state = s2)\n"
                                                + "            else -> LazyParchmentGrid(state ="
                                                + " s2)\n"
                                                + "        }\n"
                                                + "        when {\n"
                                                + "            mode == 1 ->"
                                                + " LazyParchmentList(state = s3)\n"
                                                + "        }\n"
                                                + "        LazyParchmentGrid(state = s3)\n"
                                                + "        // this.ctrl + holder.controller\n"
                                                + "        ParchmentList(1L, adapter, this.ctrl)\n"
                                                + "        ParchmentList(2L, adapter, ctrl)\n"
                                                + "        ParchmentList(3L, adapter,"
                                                + " holder.controller)\n"
                                                + "        // Non-composable lambda + local class"
                                                + " skipped cleanly\n"
                                                + "        Button(onClick = {\n"
                                                + "            ParchmentList(9L, adapter,"
                                                + " holder.controller)\n"
                                                + "        }) {}\n"
                                                + "        class Local {\n"
                                                + "            fun noop() {}\n"
                                                + "        }\n"
                                                + "        // Repeating lambda scanned"
                                                + " independently\n"
                                                + "        LazyParchmentList(state = remember {"
                                                + " ParchmentState() }) {\n"
                                                + "            items(3) { _ ->\n"
                                                + "                val inner = remember {"
                                                + " ParchmentState() }\n"
                                                + "                LazyParchmentList(state ="
                                                + " inner)\n"
                                                + "                LazyParchmentGrid(state ="
                                                + " inner)\n"
                                                + "            }\n"
                                                + "        }\n"
                                                + "    }\n"
                                                + "}\n"),
                                java(
                                        "package sample;\n"
                                                + "import androidx.compose.runtime.Composable;\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".ParchmentState;\n"
                                                + "public abstract class JavaForLoopHost {\n"
                                                + "    @Composable public abstract void"
                                                + " abstractNoBody();\n"
                                                + "    private void LazyParchmentList(final"
                                                + " ParchmentState state) {}\n"
                                                + "    @Composable\n"
                                                + "    public void render(\n"
                                                + "            final ParchmentState hoisted,\n"
                                                + "            final boolean cond) {\n"
                                                + "        for (int i = 0; i < 3; i++) {\n"
                                                + "            LazyParchmentList(hoisted);\n"
                                                + "        }\n"
                                                + "        for (; cond;) {\n"
                                                + "            final ParchmentState local = new"
                                                + " ParchmentState();\n"
                                                + "            LazyParchmentList(local);\n"
                                                + "            break;\n"
                                                + "        }\n"
                                                + "    }\n"
                                                + "}\n"))
                        .issues(ParchmentDuplicateHostControllerDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectErrorCount(6));

        // Unresolved named controller / state parameter fallback without host stubs.
        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                LintTestStubs.COMPOSE_STUBS,
                                kotlin(
                                        "package sample\n"
                                                + "import androidx.compose.runtime.Composable\n"
                                                + "@Composable\n"
                                                + "fun UnresolvedHostArgs(a: Any, c: Any, s: Any,"
                                                + " p: Any, store: Any) {\n"
                                                + "    ParchmentList(1L, a, controller = c)\n"
                                                + "    ParchmentList(2L, a, controller = c)\n"
                                                + "    ParchmentParallaxStage(state = p)\n"
                                                + "    ParchmentParallaxStage(state = p)\n"
                                                + "    LazyParchmentList(state = s)\n"
                                                + "    LazyParchmentGrid(state = s)\n"
                                                + "    ParchmentList(3L, a, state = store)\n"
                                                + "    ParchmentList(4L, a, state = store)\n"
                                                + "}\n"))
                        .issues(ParchmentDuplicateHostControllerDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectErrorCount(3));
    }
}
