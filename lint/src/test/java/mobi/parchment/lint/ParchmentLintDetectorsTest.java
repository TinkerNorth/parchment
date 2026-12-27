// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.lint;

import static com.android.tools.lint.checks.infrastructure.TestFiles.java;
import static com.android.tools.lint.checks.infrastructure.TestFiles.kotlin;
import static com.android.tools.lint.checks.infrastructure.TestLintTask.lint;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import com.android.tools.lint.checks.infrastructure.TestFile;
import com.android.tools.lint.detector.api.ApiKt;
import org.junit.Test;

public final class ParchmentLintDetectorsTest {

    private static final TestFile COMPOSE_STUBS =
            kotlin(
                    "package androidx.compose.runtime\n"
                        + "annotation class Composable\n"
                        + "@Composable fun <T> remember(block: () -> T): T = block()\n"
                        + "@Composable fun DisposableEffect(key: Any?, effect: DisposableScope.()"
                        + " -> Unit) {}\n"
                        + "class DisposableScope { fun onDispose(block: () -> Unit) {} }\n");

    private static final TestFile LAYOUT_STUBS =
            kotlin(
                    "package androidx.compose.foundation.layout\n"
                        + "import androidx.compose.runtime.Composable\n"
                        + "@Composable fun Column(content: @Composable () -> Unit) { content() }\n"
                        + "@Composable fun Box(content: @Composable () -> Unit) { content() }\n");

    private static final TestFile SHELF_STORE_STUB =
            java(
                    ""
                            + "package mobi.parchment.widget.adapterview;\n"
                            + "public final class ShelfStateStore {}\n");

    private static final TestFile PARCHMENT_COMPOSE_STUBS =
            kotlin(
                    "package mobi.parchment.compose\n"
                        + "import android.widget.Adapter\n"
                        + "import androidx.compose.runtime.Composable\n"
                        + "import mobi.parchment.widget.adapterview.ShelfStateStore\n"
                        + "open class ParchmentHostController\n"
                        + "class ParchmentListController : ParchmentHostController()\n"
                        + "class ParallaxLayers(val bg: Adapter, val fg: Adapter)\n"
                        + "@Composable fun ParchmentList(listId: Long, adapter: Adapter, state:"
                        + " ShelfStateStore) {}\n"
                        + "@Composable fun ParchmentList(listId: Long, adapter: Adapter,"
                        + " controller: ParchmentListController) {}\n"
                        + "@Composable fun ParchmentShelf(shelfId: Long, adapter: Adapter, state:"
                        + " ShelfStateStore) {}\n"
                        + "@Composable fun ParchmentParallax(pairId: Long, layers: ParallaxLayers,"
                        + " state: ShelfStateStore) {}\n");

    private static final TestFile PARCHMENT_NATIVE_STUBS =
            kotlin(
                    ""
                            + "package mobi.parchment.compose.lazy\n"
                            + "import androidx.compose.runtime.Composable\n"
                            + "class ParchmentState\n"
                            + "@Composable fun LazyParchmentList(state: ParchmentState) {}\n"
                            + "@Composable fun LazyParchmentGrid(state: ParchmentState) {}\n");

    private static final TestFile ADAPTER_STUBS =
            java("" + "package android.widget;\n" + "public interface Adapter {}\n");

    private static final TestFile BASE_ADAPTER_STUBS =
            java(
                    ""
                            + "package android.widget;\n"
                            + "public abstract class BaseAdapter implements Adapter {}\n");

    private static final TestFile PATTERN_STUBS =
            java(
                    "package mobi.parchment.widget.adapterview.gridpatternview;\n"
                        + "public final class GridPatternGroupDefinition {\n"
                        + "    public GridPatternGroupDefinition add(Object item) { return this;"
                        + " }\n"
                        + "}\n");

    private static final TestFile PATTERN_VIEW_STUBS =
            java(
                    "package mobi.parchment.widget.adapterview.gridpatternview;\n"
                        + "public final class GridPatternView {\n"
                        + "    public void addGridPatternGroupDefinition(GridPatternGroupDefinition"
                        + " def) {}\n"
                        + "}\n");

    private static final TestFile SECTION_LAYOUT_STUBS =
            java(
                    "package mobi.parchment.widget.adapterview.gridpatternview;\n"
                        + "public final class SectionLayout {\n"
                        + "    public static Object mosaic(GridPatternGroupDefinition... defs) {"
                        + " return null; }\n"
                        + "}\n");

    private static final TestFile ADPF_STUBS =
            java(
                    "package mobi.parchment.adpf;\n"
                        + "public final class AdpfWorkloadHintSink implements AutoCloseable {\n"
                        + "    public static AdpfWorkloadHintSink create(Object view) { return new"
                        + " AdpfWorkloadHintSink(); }\n"
                        + "    @Override public void close() {}\n"
                        + "}\n");

    @Test
    public void registryExposesAllFiveIssuesAndVendorMetadata() {
        final ParchmentIssueRegistry registry = new ParchmentIssueRegistry();
        assertEquals(5, registry.getIssues().size());
        assertEquals(ApiKt.CURRENT_API, registry.getApi());
        assertNotNull(registry.getVendor());
        assertEquals("Parchment", registry.getVendor().getVendorName());
    }

    @Test
    public void unrememberedAdapterFlagsInlineAndLocalAllocationsInComposable() {
        lint().files(
                        ADAPTER_STUBS,
                        BASE_ADAPTER_STUBS,
                        COMPOSE_STUBS,
                        SHELF_STORE_STUB,
                        PARCHMENT_COMPOSE_STUBS,
                        kotlin(
                                "package sample\n"
                                        + "import android.widget.BaseAdapter\n"
                                        + "import androidx.compose.runtime.Composable\n"
                                        + "import mobi.parchment.compose.ParallaxLayers\n"
                                        + "import mobi.parchment.compose.ParchmentList\n"
                                        + "import mobi.parchment.compose.ParchmentParallax\n"
                                        + "import"
                                        + " mobi.parchment.widget.adapterview.ShelfStateStore\n"
                                        + "class DemoAdapter : BaseAdapter()\n"
                                        + "@Composable\n"
                                        + "fun BadScreen(store: ShelfStateStore) {\n"
                                        + "    val localAdapter = DemoAdapter()\n"
                                        + "    ParchmentList(1L, DemoAdapter(), store)\n"
                                        + "    ParchmentList(2L, localAdapter, store)\n"
                                        + "    ParchmentParallax(3L, ParallaxLayers(localAdapter,"
                                        + " localAdapter), store)\n"
                                        + "}\n"))
                .issues(ParchmentUnrememberedAdapterDetector.ISSUE)
                .allowMissingSdk()
                .run()
                .expectWarningCount(3);
    }

    @Test
    public void unrememberedAdapterAllowsRememberedAndHoistedAdapters() {
        lint().files(
                        ADAPTER_STUBS,
                        BASE_ADAPTER_STUBS,
                        COMPOSE_STUBS,
                        SHELF_STORE_STUB,
                        PARCHMENT_COMPOSE_STUBS,
                        kotlin(
                                "package sample\n"
                                    + "import android.widget.Adapter\n"
                                    + "import android.widget.BaseAdapter\n"
                                    + "import androidx.compose.runtime.Composable\n"
                                    + "import androidx.compose.runtime.remember\n"
                                    + "import mobi.parchment.compose.ParchmentList\n"
                                    + "import mobi.parchment.widget.adapterview.ShelfStateStore\n"
                                    + "class DemoAdapter : BaseAdapter()\n"
                                    + "fun setContent(body: @Composable () -> Unit) {}\n"
                                    + "fun mountHost(store: ShelfStateStore) {\n"
                                    + "    val hoistedOutside = DemoAdapter()\n"
                                    + "    setContent { ParchmentList(3L, hoistedOutside, store)"
                                    + " }\n"
                                    + "}\n"
                                    + "@Composable\n"
                                    + "fun GoodScreen(hoisted: Adapter, store: ShelfStateStore) {\n"
                                    + "    val remembered = remember { DemoAdapter() }\n"
                                    + "    ParchmentList(1L, remembered, store)\n"
                                    + "    ParchmentList(2L, hoisted, store)\n"
                                    + "}\n"))
                .issues(ParchmentUnrememberedAdapterDetector.ISSUE)
                .allowMissingSdk()
                .run()
                .expectClean();
    }

    @Test
    public void constantShelfIdFlagsLoopAndItemsLambdaLiterals() {
        lint().files(
                        ADAPTER_STUBS,
                        COMPOSE_STUBS,
                        SHELF_STORE_STUB,
                        PARCHMENT_COMPOSE_STUBS,
                        kotlin(
                                "package sample\n"
                                    + "import android.widget.Adapter\n"
                                    + "import androidx.compose.runtime.Composable\n"
                                    + "import mobi.parchment.compose.ParchmentList\n"
                                    + "import mobi.parchment.compose.ParchmentShelf\n"
                                    + "import mobi.parchment.widget.adapterview.ShelfStateStore\n"
                                    + "fun items(count: Int, body: (Int) -> Unit) {}\n"
                                    + "@Composable\n"
                                    + "fun BadLoops(adapter: Adapter, store: ShelfStateStore) {\n"
                                    + "    for (i in 0..3) {\n"
                                    + "        ParchmentShelf(42L, adapter, store)\n"
                                    + "    }\n"
                                    + "    items(4) { _ ->\n"
                                    + "        ParchmentList(listId = 7L, adapter = adapter, state"
                                    + " = store)\n"
                                    + "    }\n"
                                    + "}\n"))
                .issues(ParchmentConstantShelfIdDetector.ISSUE)
                .allowMissingSdk()
                .run()
                .expectErrorCount(2);
    }

    @Test
    public void constantShelfIdAllowsDynamicLoopIdsAndTopLevelLiterals() {
        lint().files(
                        ADAPTER_STUBS,
                        COMPOSE_STUBS,
                        SHELF_STORE_STUB,
                        PARCHMENT_COMPOSE_STUBS,
                        kotlin(
                                "package sample\n"
                                    + "import android.widget.Adapter\n"
                                    + "import androidx.compose.runtime.Composable\n"
                                    + "import mobi.parchment.compose.ParchmentList\n"
                                    + "import mobi.parchment.compose.ParchmentShelf\n"
                                    + "import mobi.parchment.widget.adapterview.ShelfStateStore\n"
                                    + "fun items(count: Int, body: (Int) -> Unit) {}\n"
                                    + "@Composable\n"
                                    + "fun GoodLoops(adapter: Adapter, store: ShelfStateStore) {\n"
                                    + "    ParchmentList(1L, adapter, store)\n"
                                    + "    for (i in 0..3) {\n"
                                    + "        ParchmentShelf(i.toLong(), adapter, store)\n"
                                    + "    }\n"
                                    + "    items(4) { index ->\n"
                                    + "        ParchmentList(listId = index.toLong(), adapter ="
                                    + " adapter, state = store)\n"
                                    + "    }\n"
                                    + "}\n"))
                .issues(ParchmentConstantShelfIdDetector.ISSUE)
                .allowMissingSdk()
                .run()
                .expectClean();
    }

    @Test
    public void mutatedPatternDefinitionFlagsAddAfterRegistrationInJavaAndKotlin() {
        lint().files(
                        PATTERN_STUBS,
                        PATTERN_VIEW_STUBS,
                        SECTION_LAYOUT_STUBS,
                        java(
                                "package sample;\n"
                                    + "import"
                                    + " mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition;\n"
                                    + "import"
                                    + " mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;\n"
                                    + "public final class BadJavaPattern {\n"
                                    + "    public void configure(final GridPatternView view) {\n"
                                    + "        final GridPatternGroupDefinition group = new"
                                    + " GridPatternGroupDefinition();\n"
                                    + "        group.add(\"before\");\n"
                                    + "        view.addGridPatternGroupDefinition(group);\n"
                                    + "        group.add(\"after\");\n"
                                    + "    }\n"
                                    + "}\n"),
                        kotlin(
                                "package sample\n"
                                    + "import"
                                    + " mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition\n"
                                    + "import"
                                    + " mobi.parchment.widget.adapterview.gridpatternview.SectionLayout\n"
                                    + "fun badKotlinPattern() {\n"
                                    + "    val group = GridPatternGroupDefinition()\n"
                                    + "    SectionLayout.mosaic(group)\n"
                                    + "    group.add(\"late\")\n"
                                    + "}\n"))
                .issues(ParchmentMutatedPatternDefinitionDetector.ISSUE)
                .allowMissingSdk()
                .run()
                .expectWarningCount(2);
    }

    @Test
    public void mutatedPatternDefinitionAllowsAddBeforeRegistration() {
        lint().files(
                        PATTERN_STUBS,
                        PATTERN_VIEW_STUBS,
                        SECTION_LAYOUT_STUBS,
                        java(
                                "package sample;\n"
                                    + "import"
                                    + " mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition;\n"
                                    + "import"
                                    + " mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;\n"
                                    + "public final class GoodJavaPattern {\n"
                                    + "    public void configure(final GridPatternView view) {\n"
                                    + "        final GridPatternGroupDefinition group = new"
                                    + " GridPatternGroupDefinition();\n"
                                    + "        group.add(\"first\");\n"
                                    + "        group.add(\"second\");\n"
                                    + "        view.addGridPatternGroupDefinition(group);\n"
                                    + "    }\n"
                                    + "}\n"))
                .issues(ParchmentMutatedPatternDefinitionDetector.ISSUE)
                .allowMissingSdk()
                .run()
                .expectClean();
    }

    @Test
    public void unclosedAdpfSinkFlagsMissingCloseInJavaAndKotlin() {
        lint().files(
                        ADPF_STUBS,
                        COMPOSE_STUBS,
                        java(
                                ""
                                        + "package sample;\n"
                                        + "import mobi.parchment.adpf.AdpfWorkloadHintSink;\n"
                                        + "public final class BadAdpfJava {\n"
                                        + "    private AdpfWorkloadHintSink mSink;\n"
                                        + "    public void attach(final Object view) {\n"
                                        + "        mSink = AdpfWorkloadHintSink.create(view);\n"
                                        + "    }\n"
                                        + "}\n"),
                        kotlin(
                                "package sample\n"
                                    + "import androidx.compose.runtime.Composable\n"
                                    + "import androidx.compose.runtime.remember\n"
                                    + "import mobi.parchment.adpf.AdpfWorkloadHintSink\n"
                                    + "@Composable\n"
                                    + "fun BadAdpfKotlin(view: Any) {\n"
                                    + "    val sink = remember { AdpfWorkloadHintSink.create(view)"
                                    + " }\n"
                                    + "}\n"))
                .issues(ParchmentUnclosedAdpfSinkDetector.ISSUE)
                .allowMissingSdk()
                .run()
                .expectWarningCount(2);
    }

    @Test
    public void unclosedAdpfSinkAllowsClosedFieldMethodAndDisposableEffect() {
        lint().files(
                        ADPF_STUBS,
                        COMPOSE_STUBS,
                        java(
                                "package sample;\n"
                                        + "import mobi.parchment.adpf.AdpfWorkloadHintSink;\n"
                                        + "public final class GoodAdpfJava {\n"
                                        + "    private AdpfWorkloadHintSink mSink;\n"
                                        + "    public void attach(final Object view) {\n"
                                        + "        mSink = AdpfWorkloadHintSink.create(view);\n"
                                        + "    }\n"
                                        + "    public void detach() {\n"
                                        + "        if (mSink != null) { mSink.close(); }\n"
                                        + "    }\n"
                                        + "    public void scoped(final Object view) {\n"
                                        + "        try (AdpfWorkloadHintSink temp ="
                                        + " AdpfWorkloadHintSink.create(view)) {}\n"
                                        + "    }\n"
                                        + "}\n"),
                        kotlin(
                                "package sample\n"
                                    + "import androidx.compose.runtime.Composable\n"
                                    + "import androidx.compose.runtime.DisposableEffect\n"
                                    + "import androidx.compose.runtime.remember\n"
                                    + "import mobi.parchment.adpf.AdpfWorkloadHintSink\n"
                                    + "@Composable\n"
                                    + "fun GoodAdpfKotlin(view: Any) {\n"
                                    + "    val sink = remember { AdpfWorkloadHintSink.create(view)"
                                    + " }\n"
                                    + "    DisposableEffect(sink) { onDispose { sink.close() } }\n"
                                    + "}\n"))
                .issues(ParchmentUnclosedAdpfSinkDetector.ISSUE)
                .allowMissingSdk()
                .run()
                .expectClean();
    }

    @Test
    public void duplicateHostControllerFlagsSharedControllerAndStateOnSiblings() {
        lint().files(
                        ADAPTER_STUBS,
                        COMPOSE_STUBS,
                        LAYOUT_STUBS,
                        SHELF_STORE_STUB,
                        PARCHMENT_COMPOSE_STUBS,
                        PARCHMENT_NATIVE_STUBS,
                        kotlin(
                                "package sample\n"
                                        + "import android.widget.Adapter\n"
                                        + "import androidx.compose.foundation.layout.Box\n"
                                        + "import androidx.compose.foundation.layout.Column\n"
                                        + "import androidx.compose.runtime.Composable\n"
                                        + "import mobi.parchment.compose.ParchmentList\n"
                                        + "import mobi.parchment.compose.ParchmentListController\n"
                                        + "import mobi.parchment.compose.lazy.LazyParchmentGrid\n"
                                        + "import mobi.parchment.compose.lazy.LazyParchmentList\n"
                                        + "import mobi.parchment.compose.lazy.ParchmentState\n"
                                        + "@Composable\n"
                                        + "fun BadSharing(adapter: Adapter, controller:"
                                        + " ParchmentListController, state: ParchmentState) {\n"
                                        + "    Column {\n"
                                        + "        Box { ParchmentList(1L, adapter, controller) }\n"
                                        + "        Box { ParchmentList(2L, adapter, controller) }\n"
                                        + "        LazyParchmentList(state = state)\n"
                                        + "        LazyParchmentGrid(state = state)\n"
                                        + "    }\n"
                                        + "}\n"))
                .issues(ParchmentDuplicateHostControllerDetector.ISSUE)
                .allowMissingSdk()
                .run()
                .expectErrorCount(2);
    }

    @Test
    public void
            duplicateHostControllerAllowsDistinctControllersMutuallyExclusiveBranchesAndShelfStateStore() {
        lint().files(
                        ADAPTER_STUBS,
                        COMPOSE_STUBS,
                        LAYOUT_STUBS,
                        SHELF_STORE_STUB,
                        PARCHMENT_COMPOSE_STUBS,
                        PARCHMENT_NATIVE_STUBS,
                        kotlin(
                                ""
                                        + "package sample\n"
                                        + "import android.widget.Adapter\n"
                                        + "import androidx.compose.foundation.layout.Column\n"
                                        + "import androidx.compose.runtime.Composable\n"
                                        + "import mobi.parchment.compose.ParchmentList\n"
                                        + "import mobi.parchment.compose.ParchmentListController\n"
                                        + "import"
                                        + " mobi.parchment.widget.adapterview.ShelfStateStore\n"
                                        + "import mobi.parchment.compose.lazy.LazyParchmentGrid\n"
                                        + "import mobi.parchment.compose.lazy.LazyParchmentList\n"
                                        + "import mobi.parchment.compose.lazy.ParchmentState\n"
                                        + "@Composable\n"
                                        + "fun GoodSharing(\n"
                                        + "    adapter: Adapter,\n"
                                        + "    store: ShelfStateStore,\n"
                                        + "    first: ParchmentListController,\n"
                                        + "    second: ParchmentListController,\n"
                                        + "    state: ParchmentState,\n"
                                        + "    asGrid: Boolean,\n"
                                        + ") {\n"
                                        + "    Column {\n"
                                        + "        ParchmentList(1L, adapter, store)\n"
                                        + "        ParchmentList(2L, adapter, store)\n"
                                        + "        ParchmentList(3L, adapter, first)\n"
                                        + "        ParchmentList(4L, adapter, second)\n"
                                        + "        if (asGrid) {\n"
                                        + "            LazyParchmentGrid(state = state)\n"
                                        + "        } else {\n"
                                        + "            LazyParchmentList(state = state)\n"
                                        + "        }\n"
                                        + "    }\n"
                                        + "}\n"))
                .issues(ParchmentDuplicateHostControllerDetector.ISSUE)
                .allowMissingSdk()
                .run()
                .expectClean();
    }
}
