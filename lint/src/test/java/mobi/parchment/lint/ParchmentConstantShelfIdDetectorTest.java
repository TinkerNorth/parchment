// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.lint;

import static com.android.tools.lint.checks.infrastructure.TestFiles.java;
import static com.android.tools.lint.checks.infrastructure.TestFiles.kotlin;

import com.android.tools.lint.checks.infrastructure.TestFile;
import org.junit.Test;

/** Detector tests for {@link ParchmentConstantShelfIdDetector} across Kotlin 1.9 and 2.0. */
public final class ParchmentConstantShelfIdDetectorTest {

    @Test
    public void constantShelfIdFlagsLoopItemsPagersAndAdapterBindMethods() {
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
                                                + ".HorizontalPager\n"
                                                + "import androidx.compose.foundation.layout"
                                                + ".VerticalPager\n"
                                                + "import androidx.compose.runtime.Composable\n"
                                                + "import mobi.parchment.compose"
                                                + ".ParchmentList\n"
                                                + "import mobi.parchment.compose"
                                                + ".ParchmentShelf\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".LazyParchmentPager\n"
                                                + "import mobi.parchment.compose.lazy"
                                                + ".ParchmentState\n"
                                                + "import mobi.parchment.widget.adapterview"
                                                + ".ShelfStateStore\n"
                                                + "fun items(count: Int, body: (Int) -> Unit)"
                                                + " {}\n"
                                                + "@Composable\n"
                                                + "fun BadLoops(adapter: Adapter, store:"
                                                + " ShelfStateStore, pagerState:"
                                                + " ParchmentState) {\n"
                                                + "    for (i in 0..3) {\n"
                                                + "        ParchmentShelf(42L, adapter, store)\n"
                                                + "    }\n"
                                                + "    items(4) { _ ->\n"
                                                + "        ParchmentList(listId = 7L, adapter ="
                                                + " adapter, state = store)\n"
                                                + "    }\n"
                                                + "    HorizontalPager(3) { _ ->\n"
                                                + "        ParchmentShelf(9L, adapter, store)\n"
                                                + "    }\n"
                                                + "    VerticalPager(3) { _ ->\n"
                                                + "        ParchmentList(listId = 10L, adapter"
                                                + " = adapter, state = store)\n"
                                                + "    }\n"
                                                + "    LazyParchmentPager(pagerState) {\n"
                                                + "        items(3) { _ ->\n"
                                                + "            ParchmentShelf(11L, adapter,"
                                                + " store)\n"
                                                + "        }\n"
                                                + "    }\n"
                                                + "}\n"),
                                java(
                                        "package sample;\n"
                                                + "import android.widget.Adapter;\n"
                                                + "import mobi.parchment.widget.adapterview"
                                                + ".ShelfStateStore;\n"
                                                + "public final class BadViewBind {\n"
                                                + "    private final ShelfStateStore mStore ="
                                                + " new ShelfStateStore();\n"
                                                + "    public Object getView(int pos, Object"
                                                + " shelf, Adapter rowAdapter) {\n"
                                                + "        mStore.bind(1L, shelf,"
                                                + " rowAdapter);\n"
                                                + "        return shelf;\n"
                                                + "    }\n"
                                                + "    public void onBindViewHolder(Object"
                                                + " shelf, Adapter rowAdapter, int pos) {\n"
                                                + "        mStore.bind(2L, shelf,"
                                                + " rowAdapter);\n"
                                                + "    }\n"
                                                + "}\n"))
                        .issues(ParchmentConstantShelfIdDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectErrorCount(7));
    }

    @Test
    public void constantShelfIdAllowsDynamicIdsTopLevelLiteralsAndNonIdOverloads() {
        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                LintTestStubs.ADAPTER_STUBS,
                                LintTestStubs.COMPOSE_STUBS,
                                LintTestStubs.UI_STUBS,
                                LintTestStubs.LAYOUT_STUBS,
                                LintTestStubs.SHELF_STORE_STUB,
                                LintTestStubs.PARCHMENT_COMPOSE_STUBS,
                                kotlin(
                                        "package sample\n"
                                                + "import android.widget.Adapter\n"
                                                + "import androidx.compose.foundation.layout"
                                                + ".HorizontalPager\n"
                                                + "import androidx.compose.runtime.Composable\n"
                                                + "import mobi.parchment.compose"
                                                + ".ParchmentList\n"
                                                + "import mobi.parchment.compose"
                                                + ".ParchmentShelf\n"
                                                + "import mobi.parchment.widget.adapterview"
                                                + ".ShelfStateStore\n"
                                                + "fun items(count: Int, body: (Int) -> Unit)"
                                                + " {}\n"
                                                + "@Composable\n"
                                                + "fun GoodLoops(adapter: Adapter, store:"
                                                + " ShelfStateStore) {\n"
                                                + "    ParchmentList(1L, adapter, store)\n"
                                                + "    for (i in 0..3) {\n"
                                                + "        ParchmentShelf(i.toLong(), adapter,"
                                                + " store)\n"
                                                + "    }\n"
                                                + "    items(4) { index ->\n"
                                                + "        ParchmentList(listId ="
                                                + " index.toLong(), adapter = adapter, state ="
                                                + " store)\n"
                                                + "    }\n"
                                                + "    HorizontalPager(4) { page ->\n"
                                                + "        ParchmentShelf(page.toLong(),"
                                                + " adapter, store)\n"
                                                + "        ParchmentList(adapter = adapter,"
                                                + " listId = page.toLong(), state = store)\n"
                                                + "    }\n"
                                                + "}\n"
                                                + "@Composable fun ParchmentShelf(maxItems:"
                                                + " Int, adapter: Adapter) {}\n"
                                                + "@Composable\n"
                                                + "fun GoodNonIdOverload(adapter: Adapter) {\n"
                                                + "    for (i in 0..3) {\n"
                                                + "        ParchmentShelf(42, adapter)\n"
                                                + "        ParchmentShelf(maxItems = 42,"
                                                + " adapter = adapter)\n"
                                                + "    }\n"
                                                + "}\n"),
                                java(
                                        "package sample;\n"
                                                + "import android.widget.Adapter;\n"
                                                + "import mobi.parchment.widget.adapterview"
                                                + ".ShelfStateStore;\n"
                                                + "public final class GoodViewBind {\n"
                                                + "    private final ShelfStateStore mStore ="
                                                + " new ShelfStateStore();\n"
                                                + "    public void setupOnce(Object shelf,"
                                                + " Adapter adapter) {\n"
                                                + "        mStore.bind(1L, shelf, adapter);\n"
                                                + "    }\n"
                                                + "    public Object getView(int pos, Object"
                                                + " shelf, Adapter rowAdapter) {\n"
                                                + "        mStore.bind(pos, shelf,"
                                                + " rowAdapter);\n"
                                                + "        return shelf;\n"
                                                + "    }\n"
                                                + "    public void onBindViewHolder(Object"
                                                + " shelf, Adapter rowAdapter, long itemId) {\n"
                                                + "        mStore.bind(itemId, shelf,"
                                                + " rowAdapter);\n"
                                                + "    }\n"
                                                + "}\n"))
                        .issues(ParchmentConstantShelfIdDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectClean());
    }

    @Test
    public void constantShelfIdFlagsOnBindRowViewHolderAndTvMaterial3CarouselOnly() {
        final TestFile tvMaterial3Stubs =
                kotlin(
                        "package androidx.tv.material3\n"
                                + "import androidx.compose.runtime.Composable\n"
                                + "@Composable fun Carousel(\n"
                                + "    itemCount: Int,\n"
                                + "    content: @Composable (Int) -> Unit,\n"
                                + ") {}\n");
        final TestFile customCarouselStub =
                kotlin(
                        "package com.example.ui\n"
                                + "import androidx.compose.runtime.Composable\n"
                                + "@Composable fun Carousel(content: @Composable () -> Unit) {"
                                + " content() }\n");

        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                LintTestStubs.ADAPTER_STUBS,
                                LintTestStubs.COMPOSE_STUBS,
                                LintTestStubs.SHELF_STORE_STUB,
                                LintTestStubs.PARCHMENT_COMPOSE_STUBS,
                                tvMaterial3Stubs,
                                customCarouselStub,
                                java(
                                        "package sample;\n"
                                                + "import android.widget.Adapter;\n"
                                                + "import mobi.parchment.widget.adapterview"
                                                + ".ShelfStateStore;\n"
                                                + "public final class LeanbackRowPresenter {\n"
                                                + "    private final ShelfStateStore mStore ="
                                                + " new ShelfStateStore();\n"
                                                + "    public void onBindRowViewHolder(\n"
                                                + "            final Object holder,\n"
                                                + "            final Object shelf,\n"
                                                + "            final Adapter adapter,\n"
                                                + "            final long rowId) {\n"
                                                + "        mStore.bind(42L, shelf, adapter);\n"
                                                + "        mStore.bind(rowId, shelf,"
                                                + " adapter);\n"
                                                + "    }\n"
                                                + "}\n"),
                                kotlin(
                                        "package sample\n"
                                                + "import android.widget.Adapter\n"
                                                + "import androidx.compose.runtime.Composable\n"
                                                + "import mobi.parchment.compose"
                                                + ".ParchmentShelf\n"
                                                + "import mobi.parchment.widget.adapterview"
                                                + ".ShelfStateStore\n"
                                                + "@Composable\n"
                                                + "fun TvHeroCarousel(\n"
                                                + "    adapter: Adapter,\n"
                                                + "    store: ShelfStateStore,\n"
                                                + ") {\n"
                                                + "    androidx.tv.material3.Carousel("
                                                + "itemCount = 5) { idx ->\n"
                                                + "        ParchmentShelf(shelfId = 100L,"
                                                + " adapter = adapter, state = store)\n"
                                                + "        ParchmentShelf(shelfId ="
                                                + " idx.toLong(), adapter = adapter, state ="
                                                + " store)\n"
                                                + "    }\n"
                                                + "    com.example.ui.Carousel {\n"
                                                + "        ParchmentShelf(shelfId = 200L,"
                                                + " adapter = adapter, state = store)\n"
                                                + "    }\n"
                                                + "}\n"))
                        .issues(ParchmentConstantShelfIdDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectErrorCount(2));
    }

    @Test
    public void constantShelfIdHandlesCompiledAarMixedPositionalAndNamedArgs() {
        LintTestStubs.runAcrossKotlinModes(lint ->
                lint.files(
                                LintTestStubs.COMPILED_COMPOSE_HOST_JAR,
                                kotlin(
                                        "package sample\n"
                                                + "import mobi.parchment.compose"
                                                + ".CompiledAdapter\n"
                                                + "import mobi.parchment.compose"
                                                + ".CompiledModifier\n"
                                                + "import mobi.parchment.compose"
                                                + ".CompiledShelfStore\n"
                                                + "import mobi.parchment.compose"
                                                + ".ParchmentShelf\n"
                                                + "fun mixedCompiledCalls(\n"
                                                + "    adapter: CompiledAdapter,\n"
                                                + "    store: CompiledShelfStore,\n"
                                                + ") {\n"
                                                + "    for (i in 0..3) {\n"
                                                + "        // Mixed positional ID + trailing"
                                                + " named arg: MUST flag!\n"
                                                + "        ParchmentShelf(1L, adapter, store,"
                                                + " modifier = CompiledModifier)\n"
                                                + "        // All named with constant ID: MUST"
                                                + " flag!\n"
                                                + "        ParchmentShelf(\n"
                                                + "            shelfId = 2L,\n"
                                                + "            adapter = adapter,\n"
                                                + "            state = store,\n"
                                                + "            modifier = CompiledModifier,\n"
                                                + "        )\n"
                                                + "        // Mixed positional dynamic ID +"
                                                + " named arg: CLEAN\n"
                                                + "        ParchmentShelf(i.toLong(), adapter,"
                                                + " store, modifier = CompiledModifier)\n"
                                                + "        // Compiled non-ID Int overload"
                                                + " with named arg: CLEAN\n"
                                                + "        ParchmentShelf(42, adapter,"
                                                + " modifier = CompiledModifier)\n"
                                                + "    }\n"
                                                + "}\n"))
                        .issues(ParchmentConstantShelfIdDetector.ISSUE)
                        .allowMissingSdk()
                        .run()
                        .expectErrorCount(2));
    }
}
